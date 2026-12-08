#!/usr/bin/env python3
"""phone-care: back up and tidy the phones that run Dune, from the L14.

  phone-care                 every phone plugged in by USB that has Dune 2: back up to Google Drive, then tidy
  phone-care --dry-run       say what would be copied and set aside; change nothing
  phone-care --no-tidy       back up only
  phone-care --serial S      only this phone (see: adb devices)
  phone-care status          when each phone was last backed up
  phone-care undo            put everything in the phone's _to_delete folder back where it came from
  phone-care authorise       let a plugged-in phone's Termux log into the L14 (adds its public ssh key, after asking)
  phone-care --push-vault    also put the vault on the phone even though the phone's copy was changed there
  phone-care need NAME       } the Termux half (l14/termux/phone-care) calls these over ssh,
  phone-care upload NAME     } so a phone can be backed up over Tailscale with no cable
  phone-care ingest NAME     }

Backup: the phone's photos, videos, downloads, documents, recordings, QField projects and WhatsApp media
are copied to <Drive>/99 Backups/phones/<phone>/, keeping the phone's folder layout. Only files that are
new or changed are copied. Nothing is ever removed from the backup: a file deleted on the phone stays there.
Dune's own tracks, map layers and settings live inside the app, so they travel in Dune's backup zip
(Download/Dune) – Dune's "Phone care" makes one before each run.

Tidy: files are only ever MOVED, into /sdcard/_to_delete/<date>/ on the phone, and only once the backup
holds a copy of the same size. Photos, videos and recordings are never touched. Candidates:
  * .apk files in Download older than 14 days
  * "name (1).ext" copies beside an identical-size "name.ext" in Download and Documents
  * half-finished downloads (.crdownload, .part, .tmp) older than 7 days
  * anything else in Download not touched for 180 days (not Download/Dune)
  * Dune's automatic backup zips (Dune-auto-*.zip) beyond the newest three
Look through _to_delete on the phone and delete it there when you're happy, or run: phone-care undo

Keys (each run, USB or Tailscale):
  * Vault: with "vault" set in the settings, the KeePass vault on Drive is copied to Documents/Vault on the phone
    whenever Drive's copy has changed. A copy that was changed ON the phone is never overwritten: it is in the
    backup, so merge it in KeePassXC (Database > Merge from database), then run phone-care --push-vault.
  * Dune's saved keys: Dune's Phone care can save them as Download/Dune/Dune-keys-<time>.zip, sealed with your
    backup password. The newest one from another phone is put in this phone's Download/Dune as
    Dune-keys-from-<phone>-<time>.zip; Dune > Settings > Phone care > "Take saved keys from a file" reads it.
  * ssh: private keys never leave a phone. Termux leaves its PUBLIC key in Download/Dune/termux-<phone>.pub and
    `phone-care authorise` adds it to ~/.ssh/authorized_keys once you say yes to its fingerprint.

Where things go on the L14: the log in ~/logs/YYYY-MM/, the last result per phone in
~/.local/state/phone-care/ (l14-status shows it to Dune), work files in ~/.cache/phone-care/ (emptied as it goes).
Settings (all optional), ~/.config/phone-care/config.json:
  {"dest": "gdrive:99 Backups/phones", "vault": "<folder on Drive>/<name>.kdbx", "stale_days": 180, "apk_days": 14,
   "keep_auto_backups": 3, "folders": [...]}
Without "dest" it uses the rclone remote mounted at ~/Drive. Needs adb and rclone. Holds no secrets.
"""
import datetime as dt
import json
import os
import re
import shutil
import subprocess
import sys
import time

HOME = os.path.expanduser("~")
DUNE_PKG = "uk.newbroman.dune2"
CACHE = os.path.join(os.environ.get("XDG_CACHE_HOME") or os.path.join(HOME, ".cache"), "phone-care")
STATE = os.path.join(os.environ.get("XDG_STATE_HOME") or os.path.join(HOME, ".local", "state"), "phone-care")
CONFIG = os.path.join(os.environ.get("XDG_CONFIG_HOME") or os.path.join(HOME, ".config"), "phone-care", "config.json")
LOGS = os.environ.get("PHONE_CARE_LOGS") or os.path.join(HOME, "logs")
SDCARD = "/sdcard"
TRASH = "_to_delete"
BATCH_BYTES = 1 << 30
BATCH_FILES = 400

FOLDERS = [
    "DCIM", "Pictures", "Movies", "Download", "Documents", "Recordings", "Music/Dune",
    "QField", "Android/data/ch.opengis.qfield/files",
    "Android/media/com.whatsapp/WhatsApp/Media",
]
VAULT_DIR = "Documents/Vault"
KEYS_DIR = "Download/Dune"
DEFAULTS = {"dest": "", "vault": "", "stale_days": 180, "apk_days": 14, "partial_days": 7, "keep_auto_backups": 3, "folders": FOLDERS}


# ------------------------------------------------------------------------------ pure logic (unit-tested)
def safe_name(model):
    """A phone's folder name from its model: 'Armor 29 Ultra' -> 'Armor_29_Ultra'. Dune's PhoneCare.name matches."""
    return re.sub(r"[^A-Za-z0-9]+", "_", model or "").strip("_") or "phone"


def parse_manifest(text):
    """Lines of size/mtime/path (from stat -c '%s/%Y/%n') -> {path: (size, mtime)}. Bad lines are skipped."""
    out = {}
    for line in text.splitlines():
        line = line.rstrip("\r")
        parts = line.split("/", 2)
        if len(parts) != 3 or not parts[0].isdigit() or not parts[1].isdigit():
            continue
        path = parts[2]
        if path.startswith("./"):
            path = path[2:]
        if not path or path.startswith("/") or ".." in path.split("/"):
            continue
        out[path] = (int(parts[0]), int(parts[1]))
    return out


def need(manifest, dest):
    """Paths on the phone the backup lacks or holds at another size, in a steady order."""
    return sorted(p for p, (size, _) in manifest.items() if dest.get(p) != size)


def batches(paths, manifest, max_bytes=BATCH_BYTES, max_files=BATCH_FILES):
    """Split [paths] into runs of at most [max_files] files and about [max_bytes] (a big file gets a run to itself)."""
    run, total = [], 0
    for p in paths:
        size = manifest[p][0]
        if run and (total + size > max_bytes or len(run) >= max_files):
            yield run
            run, total = [], 0
        run.append(p)
        total += size
    if run:
        yield run


_COPY = re.compile(r"^(?P<stem>.*?) ?\((?P<n>\d+)\)(?P<ext>\.[^./]*)?$")


def tidy_plan(manifest, dest, now, cfg=None):
    """What may be set aside on the phone: [(path, why)]. Only files the backup holds at the same size."""
    c = dict(DEFAULTS, **(cfg or {}))
    day = 86400
    plan = {}

    def backed(p):
        return dest.get(p) == manifest[p][0]

    def add(p, why):
        if p not in plan and backed(p):
            plan[p] = why

    autos = sorted((p for p in manifest if re.fullmatch(r"Download/Dune/Dune-auto-[^/]*\.zip", p)),
                   key=lambda p: (manifest[p][1], p), reverse=True)
    for p in autos[max(0, int(c["keep_auto_backups"])):]:
        add(p, "older automatic Dune backup")
    for pattern, keep, why in ((r"Dune-keys-\d{8}-\d{4}\.zip", 2, "older saved-keys file"),
                               (r"Dune-keys-from-[^/]*\.zip", 1, "older saved-keys file from another phone")):
        found = sorted((p for p in manifest if re.fullmatch(KEYS_DIR + "/" + pattern, p)), key=lambda p: (manifest[p][1], p), reverse=True)
        for p in found[keep:]:
            add(p, why)
    for p, (size, mtime) in sorted(manifest.items()):
        top = p.split("/", 1)[0]
        age = (now - mtime) / day
        name = p.rsplit("/", 1)[-1]
        low = name.lower()
        if top in ("Download", "Documents"):
            m = _COPY.match(name)
            if m and size > 0:
                original = p[: len(p) - len(name)] + m.group("stem") + (m.group("ext") or "")
                if original != p and original in manifest and manifest[original][0] == size and backed(original):
                    add(p, "copy of " + original.rsplit("/", 1)[-1])
        if top != "Download" or p.startswith("Download/Dune/"):
            continue
        if low.endswith(".apk") and age > c["apk_days"]:
            add(p, f"installer, {int(age)} days old")
        elif low.endswith((".crdownload", ".part", ".tmp")) and age > c["partial_days"]:
            add(p, f"unfinished download, {int(age)} days old")
        elif c["stale_days"] and age > c["stale_days"]:
            add(p, f"download not touched for {int(age)} days")
    return sorted(plan.items())


def rfc3339(text):
    """rclone's ModTime ("2026-12-01T10:00:00.123456789Z") as seconds since 1970; 0 if unreadable."""
    m = re.fullmatch(r"(\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d)(\.\d+)?(Z|[+-]\d\d:\d\d)?", text or "")
    if not m:
        return 0
    zone = "+00:00" if m.group(3) in (None, "Z") else m.group(3)
    return int(dt.datetime.fromisoformat(m.group(1) + zone).timestamp())


def vault_action(phone, drive, last, force=False):
    """What to do about the vault copy on a phone: "push", "same", "phone-changed" or "none".
    phone: (size, mtime) of the phone's copy or None; drive: (size, mtime) of Drive's or None;
    last: what was recorded at the last push {"size", "mtime", "at"} or None."""
    if drive is None:
        return "none"
    if phone is None or force:
        return "push"
    if not last:
        return "same" if phone[0] == drive[0] else "phone-changed"
    # a push leaves the phone's copy dated either as Drive's or as the moment of the push, never later
    if phone[0] != last.get("size") or phone[1] > last.get("at", 0) + 300:
        return "phone-changed"
    return "same" if (drive[0], drive[1]) == (last.get("size"), last.get("mtime")) else "push"


_KEYS = re.compile(r"([^/]+)/" + re.escape(KEYS_DIR) + r"/Dune-keys-(\d{8}-\d{4})\.zip")


def keys_to_deliver(everything, name, manifest):
    """The newest saved-keys file another phone has put in the backup, if this phone hasn't had it and has
    nothing newer of its own: (path under the backup root, path on this phone), else None."""
    best = None
    for path in everything:
        m = _KEYS.fullmatch(path)
        if m and m.group(1) != name and (best is None or m.group(2) > best[1]):
            best = (path, m.group(2), m.group(1))
    if not best:
        return None
    target = f"{KEYS_DIR}/Dune-keys-from-{best[2]}-{best[1]}.zip"
    if target in manifest:
        return None
    for p in manifest:
        own = re.fullmatch(KEYS_DIR + r"/Dune-keys-(?:from-[^/]*-)?(\d{8}-\d{4})\.zip", p)
        if own and own.group(1) >= best[1]:
            return None
    return best[0], target


_PUB = re.compile(r"(ssh-ed25519|ssh-rsa|ecdsa-sha2-nistp\d+|sk-ssh-ed25519@openssh\.com|sk-ecdsa-sha2-nistp256@openssh\.com) ([A-Za-z0-9+/]{40,}={0,3})(?: .*)?")


def parse_pubkeys(text):
    """[(type, blob)] for each well-formed public key line; anything else (options, comments, junk) is ignored."""
    out = []
    for line in text.splitlines():
        m = _PUB.fullmatch(line.strip())
        if m and (m.group(1), m.group(2)) not in out:
            out.append((m.group(1), m.group(2)))
    return out


def new_keys(offered, authorized_text):
    """Those of [offered] that authorized_keys doesn't already hold."""
    have = set()
    for line in authorized_text.splitlines():
        for m in _PUB.finditer(line):
            have.add((m.group(1), m.group(2)))
    return [k for k in offered if k not in have]


def human(n):
    n = float(n)
    for unit in ("B", "KB", "MB", "GB"):
        if n < 1024 or unit == "GB":
            return f"{n:.0f} {unit}" if unit in ("B", "KB") else f"{n:.1f} {unit}"
        n /= 1024


def report(manifest, plan, missing, free=None, total=None, trash=None, notes=()):
    """The plain-text summary printed at the end of a run."""
    lines = []
    tops = {}
    for p, (size, _) in manifest.items():
        parts = p.split("/")
        top = "WhatsApp media" if "com.whatsapp" in p else "QField" if "qfield" in p.lower() else parts[0]
        n, b = tops.get(top, (0, 0))
        tops[top] = (n + 1, b + size)
    lines.append("What is on the phone (backed-up folders):")
    for top, (n, b) in sorted(tops.items(), key=lambda kv: -kv[1][1]):
        lines.append(f"  {top:<16} {n:>7} files  {human(b):>9}")
    if free is not None and total:
        lines.append(f"Storage: {human(free)} free of {human(total)} ({100 * (total - free) // total}% full)")
    if trash:
        lines.append(f"In {TRASH} on the phone, waiting for you to delete: {trash[0]} files, {human(trash[1])}")
    big = sorted(manifest.items(), key=lambda kv: -kv[1][0])[:12]
    if big:
        lines.append("Biggest files:")
        lines += [f"  {human(size):>9}  {p}" for p, (size, _) in big]
    if plan:
        lines.append(f"Set aside in {TRASH} ({len(plan)} files, {human(sum(manifest[p][0] for p, _ in plan))}):")
        lines += [f"  {p}  – {why}" for p, why in plan[:40]]
        if len(plan) > 40:
            lines.append(f"  … and {len(plan) - 40} more (all in the log)")
    if missing:
        lines.append(f"NOT in the backup yet ({len(missing)}):")
        lines += [f"  {p}" for p in missing[:20]]
    lines += list(notes)
    return "\n".join(lines)


def freshness(state, now):
    """(level, detail) for l14-status from a saved state: ok under 8 days, warn after, fail if the run failed."""
    when = state.get("when", 0)
    days = (now - when) / 86400
    ago = "today" if days < 1 else "yesterday" if days < 2 else f"{int(days)} days ago"
    bits = [f"backed up {ago}", f"{state.get('files', 0)} files, {human(state.get('bytes', 0))} on Drive"]
    if state.get("free") is not None and state.get("total"):
        bits.append(f"phone {human(state['free'])} free")
    if state.get("missing"):
        bits.append(f"{state['missing']} files not copied")
    if state.get("moved"):
        bits.append(f"{state['moved']} set aside in {TRASH}")
    level = "fail" if not state.get("ok", False) else "warn" if days > 8 else "ok"
    return level, " · ".join(bits)


# ------------------------------------------------------------------------------ plumbing
class Log:
    def __init__(self, name, quiet=False):
        now = dt.datetime.now()
        d = os.path.join(LOGS, now.strftime("%Y-%m"))
        os.makedirs(d, exist_ok=True)
        self.path = os.path.join(d, f"phone-care-{name}-{now:%Y%m%d-%H%M%S}.log")
        self.fh = open(self.path, "a", encoding="utf-8", errors="replace")
        self.quiet = quiet  # the Termux half reads our stdout as data, so chatter goes to stderr

    def __call__(self, msg=""):
        for line in str(msg).splitlines() or [""]:
            self.fh.write(f"[{dt.datetime.now():%Y-%m-%d %H:%M:%S}] {line}\n")
        self.fh.flush()
        print(msg, file=sys.stderr if self.quiet else sys.stdout, flush=True)


def run(cmd, log=None, timeout=None, stdin=None):
    """Run a command; (exit code, stdout as text). stderr goes to the log. Never raises."""
    try:
        p = subprocess.run(cmd, capture_output=True, timeout=timeout, input=stdin)
        out = p.stdout.decode("utf-8", "surrogateescape")
        if p.returncode != 0 and log:
            log(f"  ({cmd[0]} exit {p.returncode}) " + p.stderr.decode("utf-8", "replace").strip()[-400:])
        return p.returncode, out
    except FileNotFoundError:
        return 127, ""
    except subprocess.TimeoutExpired:
        if log:
            log(f"  ({cmd[0]} timed out)")
        return 124, ""


def config():
    c = dict(DEFAULTS)
    try:
        with open(CONFIG) as f:
            c.update(json.load(f))
    except FileNotFoundError:
        pass
    except Exception as e:
        sys.exit(f"phone-care: {CONFIG} isn't readable JSON: {e}")
    if os.environ.get("PHONE_CARE_DEST"):
        c["dest"] = os.environ["PHONE_CARE_DEST"]
    return c


def drive_root():
    """The rclone remote mounted at ~/Drive, ending ":" or "/" ("gdrive:"), or None."""
    rc, out = run(["findmnt", "-n", "-o", "SOURCE,FSTYPE", "--target", os.path.join(HOME, "Drive")])
    parts = out.split()
    if rc == 0 and len(parts) >= 2 and parts[-1] == "fuse.rclone" and ":" in out:
        src = out.rsplit(None, 1)[0].strip()
        return src if src.endswith(":") else src.rstrip("/") + "/"
    return None


def vault_remote(c):
    """The vault as an rclone path, or None if no vault is set (or Drive can't be found for a relative one)."""
    v = c.get("vault") or ""
    if not v:
        return None
    if ":" in v or v.startswith("/"):
        return v
    root = drive_root()
    return root + v if root else None


def vault_on_drive(c, log):
    """(rclone path, (size, mtime)) of the vault, or (None, None)."""
    remote = vault_remote(c)
    if not remote:
        return None, None
    rc, out = run(["rclone", "lsjson", remote], log, timeout=300)
    try:
        e = json.loads(out)[0] if rc == 0 else None
    except Exception:
        e = None
    if not e or e.get("IsDir"):
        log(f"Vault: couldn't find {remote} – check \"vault\" in {CONFIG}")
        return None, None
    return remote, (e.get("Size", -1), rfc3339(e.get("ModTime", "")))


def load_state(name):
    try:
        with open(os.path.join(STATE, name + ".json")) as f:
            return json.load(f)
    except Exception:
        return {}


def stage_deliveries(name, manifest, c, dest_root, log, force_vault, into):
    """Fetch what should be put ON the phone into the folder [into], laid out as on the phone.
    Returns (paths to put on the phone, notes for the report, what to record about the vault)."""
    notes, paths, vault_rec = [], [], None
    remote, drive = vault_on_drive(c, log)
    if remote:
        rel = f"{VAULT_DIR}/{remote.replace(':', '/').rsplit('/', 1)[-1]}"
        last = load_state(name).get("vault")
        act = vault_action(manifest.get(rel), drive, last, force_vault)
        if act == "push":
            if run(["rclone", "copyto", remote, os.path.join(into, rel)], log, timeout=600)[0] == 0:
                paths.append(rel)
                vault_rec = {"size": drive[0], "mtime": drive[1], "at": int(time.time())}
                notes.append(f"Vault: the newest copy from Drive is now on the phone at {rel}")
            else:
                notes.append("Vault: couldn't fetch it from Drive")
        elif act == "phone-changed":
            vault_rec = last
            notes.append(f"Vault: the copy on this phone was changed on the phone, so it was NOT overwritten. It is in the backup at "
                         f"{dest_root}/{name}/{rel} – in KeePassXC: Database > Merge from database, then run: phone-care --push-vault")
        else:
            vault_rec = last or {"size": drive[0], "mtime": drive[1], "at": int(time.time())}
            notes.append("Vault: the phone's copy is up to date")
    rc, out = run(["rclone", "lsf", "-R", "--files-only", "--include", f"/*/{KEYS_DIR}/Dune-keys-*.zip", dest_root], timeout=600)
    pick = keys_to_deliver(out.splitlines(), name, manifest) if rc == 0 else None
    if pick:
        if run(["rclone", "copyto", f"{dest_root}/{pick[0]}", os.path.join(into, pick[1])], log, timeout=300)[0] == 0:
            paths.append(pick[1])
            notes.append(f"Dune keys: a newer saved-keys file from {pick[0].split('/')[0]} is now on this phone: {pick[1]} – "
                         "in Dune: Settings > Phone care > Take saved keys from a file")
    return paths, notes, vault_rec


def find_dest(c):
    """The rclone destination for phone backups: the config's, else the remote mounted at ~/Drive."""
    if c["dest"]:
        return c["dest"].rstrip("/")
    root = drive_root()
    if root:
        return root + "99 Backups/phones"
    sys.exit("phone-care: Google Drive isn't mounted at ~/Drive, so I don't know where to put the backup.\n"
             f"Mount it, or set the destination in {CONFIG}:  {{\"dest\": \"<rclone remote>:99 Backups/phones\"}}")


def dest_listing(dest, log):
    """{path: size} of what the backup already holds. A destination that doesn't exist yet is empty."""
    rc, out = run(["rclone", "lsjson", "-R", "--files-only", "--no-modtime", "--no-mimetype", dest], timeout=1800)
    if rc == 127:
        sys.exit("phone-care: rclone isn't installed (sudo apt install rclone)")
    if rc in (3, 4):
        return {}
    if rc != 0:
        log(f"Couldn't list {dest} (rclone exit {rc}).")
        return None
    return {e["Path"]: e.get("Size", -1) for e in json.loads(out or "[]")}


def rclone_send(src, dest, log, move=False):
    cmd = ["rclone", "move" if move else "copy", src, dest, "--transfers", "4", "--retries", "3",
           "--low-level-retries", "10", "--stats", "30s", "--stats-one-line"]
    if move:
        cmd.append("--delete-empty-src-dirs")
    try:
        p = subprocess.Popen(cmd, stderr=subprocess.PIPE, stdout=subprocess.DEVNULL)
    except FileNotFoundError:
        sys.exit("phone-care: rclone isn't installed (sudo apt install rclone)")
    for raw in p.stderr:
        line = raw.decode("utf-8", "replace").rstrip()
        if line:
            log("  " + line[-160:])
    return p.wait()


def save_state(name, state):
    os.makedirs(STATE, exist_ok=True)
    tmp = os.path.join(STATE, name + ".json.tmp")
    with open(tmp, "w") as f:
        json.dump(state, f, indent=1)
    os.replace(tmp, os.path.join(STATE, name + ".json"))


def states():
    out = []
    try:
        names = sorted(os.listdir(STATE))
    except FileNotFoundError:
        names = []
    for n in names:
        if n.endswith(".json"):
            try:
                with open(os.path.join(STATE, n)) as f:
                    out.append(json.load(f))
            except Exception:
                pass
    return out


def sq(s):
    return "'" + s.replace("'", "'\\''") + "'"


# ------------------------------------------------------------------------------ the phone, over adb
class Phone:
    def __init__(self, serial, log):
        self.serial, self.log = serial, log

    def sh(self, script, timeout=600):
        rc, out = run(["adb", "-s", self.serial, "shell", script], self.log, timeout=timeout)
        return rc, out.replace("\r\n", "\n")

    def manifest(self, folders, root=""):
        each = " ".join(sq(f) for f in folders)
        script = (f"cd {SDCARD}/{root} 2>/dev/null || exit 0; for d in {each}; do [ -d \"$d\" ] && "
                  "find \"$d\" -type f ! -path '*/.thumbnails/*' ! -name '.trashed-*' ! -name '.pending-*' "
                  "-exec stat -c '%s/%Y/%n' {} + ; done 2>/dev/null; true")
        rc, out = self.sh(script, timeout=1800)
        return parse_manifest(out)

    def space(self):
        rc, out = self.sh(f"df -k {SDCARD} | tail -1")
        nums = [int(x) for x in out.split() if x.isdigit()]
        return (nums[2] * 1024, nums[0] * 1024) if len(nums) >= 3 else (None, None)

    def pull(self, path, to):
        os.makedirs(os.path.dirname(to), exist_ok=True)
        rc, _ = run(["adb", "-s", self.serial, "pull", "-a", f"{SDCARD}/{path}", to], self.log, timeout=7200)
        return rc == 0 and os.path.exists(to)

    def push(self, local, path):
        self.sh(f"mkdir -p {sq(SDCARD + '/' + os.path.dirname(path))}")
        rc, _ = run(["adb", "-s", self.serial, "push", local, f"{SDCARD}/{path}"], self.log, timeout=1800)
        return rc == 0

    def pubkeys(self):
        rc, out = self.sh(f"cat {SDCARD}/{KEYS_DIR}/termux-*.pub 2>/dev/null; true")
        return parse_pubkeys(out)

    def move_aside(self, paths, stamp):
        """Move [paths] into _to_delete/<stamp>/ keeping their folders; returns the ones that moved."""
        if not paths:
            return []
        local = os.path.join(CACHE, f"moves-{self.serial}.txt")
        os.makedirs(CACHE, exist_ok=True)
        with open(local, "w", encoding="utf-8", errors="surrogateescape") as f:
            f.write("\n".join(paths) + "\n")
        remote = "/data/local/tmp/phone-care-moves.txt"
        rc, _ = run(["adb", "-s", self.serial, "push", local, remote], self.log)
        os.remove(local)
        if rc != 0:
            return []
        script = (f"cd {SDCARD} || exit 1; mkdir -p {TRASH} && touch {TRASH}/.nomedia; "
                  f"while IFS= read -r p; do [ -f \"$p\" ] || continue; d=\"{TRASH}/{stamp}/${{p%/*}}\"; "
                  f"mkdir -p \"$d\" && mv -n \"$p\" \"$d/\" && [ ! -e \"$p\" ] && echo \"moved/$p\"; done < {remote}; rm -f {remote}")
        rc, out = self.sh(script)
        return [l[6:] for l in out.splitlines() if l.startswith("moved/")]

    def undo(self):
        script = (f"cd {SDCARD}/{TRASH} 2>/dev/null || {{ echo none; exit 0; }}; "
                  "find . -type f ! -name .nomedia | while IFS= read -r f; do f=${f#./}; p=${f#*/}; "
                  f"case \"$p\" in */*) mkdir -p \"{SDCARD}/${{p%/*}}\";; esac; "
                  f"if [ -e \"{SDCARD}/$p\" ]; then echo \"kept/$p\"; else mv -n \"$f\" \"{SDCARD}/$p\" && echo \"back/$p\"; fi; done; "
                  "find . -depth -type d -empty -delete 2>/dev/null; true")
        rc, out = self.sh(script)
        return out.splitlines()


def phones(only=None):
    rc, out = run(["adb", "devices"])
    if rc == 127:
        sys.exit("phone-care: adb isn't installed (sudo apt install adb)")
    found, notes = [], []
    for line in out.splitlines()[1:]:
        parts = line.split()
        if len(parts) < 2 or (only and parts[0] != only):
            continue
        if parts[1] != "device":
            notes.append(f"{parts[0]}: {parts[1]} – unlock the phone and allow USB debugging")
            continue
        rc, pk = run(["adb", "-s", parts[0], "shell", "pm", "list", "packages", DUNE_PKG])
        if f"package:{DUNE_PKG}" not in pk.split():
            notes.append(f"{parts[0]}: Dune 2 isn't installed – skipped")
            continue
        rc, model = run(["adb", "-s", parts[0], "shell", "getprop", "ro.product.model"])
        found.append((parts[0], model.strip()))
    names = [safe_name(m) for _, m in found]
    out = []
    for (serial, model), name in zip(found, names):
        if names.count(name) > 1:
            name += "-" + re.sub(r"[^A-Za-z0-9]", "", serial)[-4:]
        out.append((serial, model, name))
    return out, notes


def authorized_path():
    return os.path.join(HOME, ".ssh", "authorized_keys")


def authorized_text():
    try:
        with open(authorized_path()) as f:
            return f.read()
    except FileNotFoundError:
        return ""


def fingerprint(key):
    rc, out = run(["ssh-keygen", "-lf", "-"], stdin=f"{key[0]} {key[1]}\n".encode())
    return out.split()[1] if rc == 0 and len(out.split()) > 1 else key[1][:24] + "…"


def authorise(found, yes):
    """Add each plugged-in phone's Termux public key to authorized_keys, asking first."""
    for serial, model, name in found:
        log = Log(name)
        offered = Phone(serial, log).pubkeys()
        if not offered:
            log(f"{model}: no public key found in {KEYS_DIR}. In Termux on the phone run  phone-care  (or Dune > L14 > set up Termux) once, then try again.")
            continue
        fresh = new_keys(offered, authorized_text())
        if not fresh:
            log(f"{model}: its Termux key is already allowed on the L14.")
            continue
        for key in fresh:
            log(f"{model}: Termux public key {key[0]} {fingerprint(key)}")
            log("  (compare with the phone: in Termux,  ssh-keygen -lf ~/.ssh/id_ed25519.pub)")
            if not yes:
                try:
                    answer = input("  Let this key log into the L14? [y/N] ").strip().lower()
                except EOFError:
                    answer = ""
                if answer not in ("y", "yes"):
                    log("  not added")
                    continue
            os.makedirs(os.path.dirname(authorized_path()), mode=0o700, exist_ok=True)
            text = authorized_text()
            with open(authorized_path(), "a") as f:
                f.write(("" if not text or text.endswith("\n") else "\n") + f"{key[0]} {key[1]} termux-{name}\n")
            os.chmod(authorized_path(), 0o600)
            log(f"  added as termux-{name}. On the phone, Dune > L14 > Connect should now log in.")
    return 0


def care_usb(serial, model, name, c, dest_root, tidy, dry, force_vault=False):
    log = Log(name)
    dest = f"{dest_root}/{name}"
    log(f"== {model} ({name}) → {dest}" + ("   [dry run: nothing is changed]" if dry else ""))
    ph = Phone(serial, log)
    manifest = ph.manifest(c["folders"])
    if not manifest:
        log("The phone listed no files. Unlock it, set USB to \"File transfer\" if it asks, and run again.")
        return False
    held = dest_listing(dest, log)
    if held is None:
        return False
    todo = need(manifest, held)
    todo_bytes = sum(manifest[p][0] for p in todo)
    log(f"{len(manifest)} files on the phone, {len(held)} in the backup; {len(todo)} to copy ({human(todo_bytes)})")
    failed = []
    stage = os.path.join(CACHE, "stage", name)
    if todo and not dry:
        done = 0
        for batch in batches(todo, manifest):
            shutil.rmtree(stage, ignore_errors=True)
            os.makedirs(stage, exist_ok=True)
            room = shutil.disk_usage(stage).free
            for p in batch:
                if manifest[p][0] + (2 << 30) > room:
                    log(f"  skipped (the L14 is short of disk space for it): {p}")
                    failed.append(p)
                    continue
                if not ph.pull(p, os.path.join(stage, p)):
                    failed.append(p)
            if rclone_send(stage, dest, log) != 0:
                log("  rclone reported errors for this batch; the check at the end says what is missing")
            done += len(batch)
            log(f"  {done}/{len(todo)} files sent")
        shutil.rmtree(stage, ignore_errors=True)
        held = dest_listing(dest, log) or held
    missing = need(manifest, held) if not dry else []
    plan = tidy_plan(manifest, held, time.time(), c) if tidy else []
    moved = []
    if plan and not dry:
        moved = ph.move_aside([p for p, _ in plan], dt.date.today().isoformat())
        did = set(moved)
        plan = [(p, why) for p, why in plan if p in did]
    for p, why in plan:
        log.fh.write(f"    set aside: {p} – {why}\n")
    free, total = ph.space()
    trash = {p: v for p, v in ph.manifest([TRASH]).items() if not p.endswith("/.nomedia")}
    notes, vault_rec = [], load_state(name).get("vault")
    if not dry:
        out = os.path.join(CACHE, "outbox", name)
        shutil.rmtree(out, ignore_errors=True)
        paths, notes, vault_rec = stage_deliveries(name, manifest, c, dest_root, log, force_vault, out)
        for rel in paths:
            if not ph.push(os.path.join(out, rel), rel):
                notes.append(f"Couldn't put {rel} on the phone")
                if rel.startswith(VAULT_DIR):
                    vault_rec = load_state(name).get("vault")
        shutil.rmtree(out, ignore_errors=True)
        if new_keys(ph.pubkeys(), authorized_text()):
            notes.append("ssh: this phone's Termux key isn't allowed on the L14 yet. To allow it, run: phone-care authorise")
    log(report(manifest, plan, missing, free, total, (len(trash), sum(s for s, _ in trash.values())) if trash else None, notes))
    ok = not missing and not failed
    gone = set(missing)
    if not dry:
        save_state(name, {"name": name, "model": model, "when": int(time.time()), "via": "usb", "ok": ok, "vault": vault_rec,
                          "files": len(manifest) - len(missing), "bytes": sum(s for p, (s, _) in manifest.items() if p not in gone),
                          "copied": len(todo) - len(missing), "missing": len(missing), "moved": len(moved),
                          "free": free, "total": total, "log": log.path})
    log(("OK" if ok else "FINISHED WITH PROBLEMS") + f" – log: {log.path}")
    return ok


# ------------------------------------------------------------------------------ the Termux half's three calls
def inbox(name):
    return os.path.join(CACHE, "inbox", name)


def cmd_need(name, c):
    """stdin: the phone's manifest. stdout: size/path for each file the backup lacks. Keeps the manifest for ingest."""
    log = Log(name, quiet=True)
    text = sys.stdin.buffer.read().decode("utf-8", "surrogateescape")
    manifest = parse_manifest(text)
    os.makedirs(CACHE, exist_ok=True)
    with open(os.path.join(CACHE, f"manifest-{name}.txt"), "w", encoding="utf-8", errors="surrogateescape") as f:
        f.write(text)
    dest = f"{find_dest(c)}/{name}"
    held = dest_listing(dest, log)
    if held is None:
        return 1
    todo = need(manifest, held)
    log(f"== {name} over Tailscale → {dest}: {len(manifest)} files on the phone, {len(todo)} to copy")
    os.makedirs(inbox(name), exist_ok=True)
    sys.stdout.buffer.write("".join(f"{manifest[p][0]}/{p}\n" for p in todo).encode("utf-8", "surrogateescape"))
    return 0


def cmd_upload(name, c):
    """Send what the phone has put in the inbox on to Drive and empty the inbox."""
    log = Log(name, quiet=True)
    if not os.path.isdir(inbox(name)):
        return 0
    rc = rclone_send(inbox(name), f"{find_dest(c)}/{name}", log, move=True)
    return 0 if rc == 0 else 1


def cmd_ingest(name, c, tidy, free, total):
    """After the last upload: check the backup against the phone's manifest, record the result, print what to set aside."""
    log = Log(name, quiet=True)
    cmd_upload(name, c)
    try:
        with open(os.path.join(CACHE, f"manifest-{name}.txt"), encoding="utf-8", errors="surrogateescape") as f:
            manifest = parse_manifest(f.read())
    except FileNotFoundError:
        log("No manifest for this phone – run the Termux phone-care from the start.")
        return 1
    held = dest_listing(f"{find_dest(c)}/{name}", log)
    if held is None:
        return 1
    missing = need(manifest, held)
    plan = tidy_plan(manifest, held, time.time(), c) if tidy else []
    for p, why in plan:
        log.fh.write(f"    set aside: {p} – {why}\n")
    log(report(manifest, plan, missing, free, total))
    ok = not missing
    gone = set(missing)
    save_state(name, {"name": name, "model": name.replace("_", " "), "when": int(time.time()), "via": "tailscale", "ok": ok,
                      "vault": load_state(name).get("vault"),
                      "files": len(manifest) - len(missing), "bytes": sum(s for p, (s, _) in manifest.items() if p not in gone),
                      "missing": len(missing), "moved": len(plan), "free": free, "total": total, "log": log.path})
    log(("OK" if ok else "FINISHED WITH PROBLEMS") + f" – log on the L14: {log.path}")
    sys.stdout.buffer.write("".join(p + "\n" for p, _ in plan).encode("utf-8", "surrogateescape"))
    return 0 if ok else 1


def cmd_outbox(name, c, force_vault):
    """Stage what should go ON the phone (vault, another phone's saved keys); stdout: the folder to fetch, if any."""
    log = Log(name, quiet=True)
    try:
        with open(os.path.join(CACHE, f"manifest-{name}.txt"), encoding="utf-8", errors="surrogateescape") as f:
            manifest = parse_manifest(f.read())
    except FileNotFoundError:
        return 1
    out = os.path.join(CACHE, "outbox", name)
    shutil.rmtree(out, ignore_errors=True)
    paths, notes, vault_rec = stage_deliveries(name, manifest, c, find_dest(c), log, force_vault, out)
    for n in notes:
        log(n)
    with open(os.path.join(CACHE, f"outbox-{name}.json"), "w") as f:
        json.dump({"vault": vault_rec, "sent_vault": any(p.startswith(VAULT_DIR) for p in paths)}, f)
    if paths:
        print(out + "/")
    return 0


def cmd_delivered(name, ok):
    """The phone has fetched its outbox (or failed to): record the vault push and clear up."""
    shutil.rmtree(os.path.join(CACHE, "outbox", name), ignore_errors=True)
    note = os.path.join(CACHE, f"outbox-{name}.json")
    try:
        with open(note) as f:
            rec = json.load(f)
        os.remove(note)
    except Exception:
        return 0
    if ok or not rec.get("sent_vault"):
        st = load_state(name)
        if st:
            st["vault"] = rec.get("vault")
            save_state(name, st)
    return 0


# ------------------------------------------------------------------------------ main
def main(argv):
    args = [a for a in argv if not a.startswith("--")]
    flags = {a for a in argv if a.startswith("--")}
    serial = None
    if "--serial" in flags:
        i = argv.index("--serial")
        serial = argv[i + 1] if i + 1 < len(argv) else sys.exit("phone-care: --serial needs a serial number")
        args.remove(serial)
    if flags & {"--help", "-h"} or (args and args[0] == "help"):
        print(__doc__)
        return 0
    cmd = args[0] if args else "run"
    c = config()
    if cmd == "status":
        ss = states()
        if not ss:
            print("No phone has been backed up yet.")
        for s in ss:
            level, detail = freshness(s, time.time())
            print(f"{s.get('name', '?'):<24} [{level}] {detail}")
        return 0
    if cmd == "folders":
        print("\n".join(c["folders"]))
        return 0
    if cmd == "inbox":
        if len(args) < 2:
            sys.exit("phone-care inbox: which phone?")
        os.makedirs(inbox(safe_name(args[1])), exist_ok=True)
        print(inbox(safe_name(args[1])))
        return 0
    if cmd in ("outbox", "delivered"):
        if len(args) < 2:
            sys.exit(f"phone-care {cmd}: which phone?")
        if cmd == "outbox":
            return cmd_outbox(safe_name(args[1]), c, "--push-vault" in flags)
        return cmd_delivered(safe_name(args[1]), "--failed" not in flags)
    if cmd in ("need", "upload", "ingest"):
        if len(args) < 2:
            sys.exit(f"phone-care {cmd}: which phone?")
        name = safe_name(args[1])
        if cmd == "need":
            return cmd_need(name, c)
        if cmd == "upload":
            return cmd_upload(name, c)
        nums = [int(a) for a in args[2:4] if a.isdigit()]
        return cmd_ingest(name, c, "--no-tidy" not in flags, *(nums if len(nums) == 2 else (None, None)))
    found, notes = phones(serial)
    for n in notes:
        print(n)
    if not found:
        print("No phone with Dune 2 is plugged in. Plug one in by USB with USB debugging on, unlock it, then run this again.")
        return 2
    if cmd == "undo":
        for s, model, name in found:
            log = Log(name)
            lines = Phone(s, log).undo()
            back = [l for l in lines if l.startswith("back/")]
            kept = [l for l in lines if l.startswith("kept/")]
            log(f"{model}: {len(back)} files put back" + (f"; {len(kept)} left in {TRASH} because a file of that name exists again" if kept else ""))
        return 0
    if cmd in ("authorise", "authorize"):
        return authorise(found, "--yes" in flags)
    if cmd != "run":
        sys.exit(f"phone-care: don't know '{cmd}' (try --help)")
    dest_root = find_dest(c)
    ok = True
    for s, model, name in found:
        ok = care_usb(s, model, name, c, dest_root, "--no-tidy" not in flags, "--dry-run" in flags, "--push-vault" in flags) and ok
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
