#!/usr/bin/env python3
"""phone-care: back up and tidy the phones that run Dune, from the L14.

  phone-care                 every phone plugged in by USB that has Dune 2: back up to Google Drive, then tidy
  phone-care --dry-run       say what would be copied and set aside; change nothing
  phone-care --no-tidy       back up only
  phone-care --serial S      only this phone (see: adb devices)
  phone-care status          when each phone was last backed up
  phone-care undo            put everything in the phone's _to_delete folder back where it came from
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

Where things go on the L14: the log in ~/logs/YYYY-MM/, the last result per phone in
~/.local/state/phone-care/ (l14-status shows it to Dune), work files in ~/.cache/phone-care/ (emptied as it goes).
Settings (all optional), ~/.config/phone-care/config.json:
  {"dest": "gdrive:99 Backups/phones", "stale_days": 180, "apk_days": 14, "keep_auto_backups": 3, "folders": [...]}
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
DEFAULTS = {"dest": "", "stale_days": 180, "apk_days": 14, "partial_days": 7, "keep_auto_backups": 3, "folders": FOLDERS}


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


def human(n):
    n = float(n)
    for unit in ("B", "KB", "MB", "GB"):
        if n < 1024 or unit == "GB":
            return f"{n:.0f} {unit}" if unit in ("B", "KB") else f"{n:.1f} {unit}"
        n /= 1024


def report(manifest, plan, missing, free=None, total=None, trash=None):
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


def find_dest(c):
    """The rclone destination for phone backups: the config's, else the remote mounted at ~/Drive."""
    if c["dest"]:
        return c["dest"].rstrip("/")
    drive = os.path.join(HOME, "Drive")
    rc, out = run(["findmnt", "-n", "-o", "SOURCE,FSTYPE", "--target", drive])
    parts = out.split()
    if rc == 0 and len(parts) >= 2 and parts[-1] == "fuse.rclone" and ":" in out:
        src = out.rsplit(None, 1)[0].strip()
        return (src if src.endswith(":") else src.rstrip("/") + "/") + "99 Backups/phones"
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


def care_usb(serial, model, name, c, dest_root, tidy, dry):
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
    log(report(manifest, plan, missing, free, total, (len(trash), sum(s for s, _ in trash.values())) if trash else None))
    ok = not missing and not failed
    gone = set(missing)
    if not dry:
        save_state(name, {"name": name, "model": model, "when": int(time.time()), "via": "usb", "ok": ok,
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
                      "files": len(manifest) - len(missing), "bytes": sum(s for p, (s, _) in manifest.items() if p not in gone),
                      "missing": len(missing), "moved": len(plan), "free": free, "total": total, "log": log.path})
    log(("OK" if ok else "FINISHED WITH PROBLEMS") + f" – log on the L14: {log.path}")
    sys.stdout.buffer.write("".join(p + "\n" for p, _ in plan).encode("utf-8", "surrogateescape"))
    return 0 if ok else 1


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
    if cmd != "run":
        sys.exit(f"phone-care: don't know '{cmd}' (try --help)")
    dest_root = find_dest(c)
    ok = True
    for s, model, name in found:
        ok = care_usb(s, model, name, c, dest_root, "--no-tidy" not in flags, "--dry-run" in flags) and ok
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
