#!/usr/bin/env python3
"""Tests for phone-care.py and l14/termux/phone-care:  python3 l14/test_phone_care.py

The rules (what to copy, what may be set aside) are tested directly. The two whole runs use a pretend
phone – a folder standing in for /sdcard, a stand-in `adb` that runs the same shell lines against it,
a stand-in `ssh` that runs the L14 half in another folder – with the real rclone and rsync, and a
plain folder as the "Drive". They need rclone, rsync and bash; without them those tests are skipped.
"""
import datetime as dt
import importlib.util
import json
import os
import shutil
import stat
import subprocess
import sys
import tempfile
import time
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(HERE, "phone-care.py")
TERMUX = os.path.join(HERE, "termux", "phone-care")
spec = importlib.util.spec_from_file_location("phone_care", SCRIPT)
pc = importlib.util.module_from_spec(spec)
spec.loader.exec_module(pc)

DAY = 86400
NOW = 1_800_000_000


class Rules(unittest.TestCase):
    def test_name(self):
        self.assertEqual(pc.safe_name("Armor 29 Ultra"), "Armor_29_Ultra")
        self.assertEqual(pc.safe_name(" V31GT\n"), "V31GT")
        self.assertEqual(pc.safe_name("../x"), "x")
        self.assertEqual(pc.safe_name(""), "phone")

    def test_manifest(self):
        m = pc.parse_manifest("12/1700000000/DCIM/Camera/a b.jpg\r\n5/1700000001/Download/x/y(1).pdf\njunk\n3/4/../etc/passwd\n7/8//abs\n")
        self.assertEqual(m, {"DCIM/Camera/a b.jpg": (12, 1700000000), "Download/x/y(1).pdf": (5, 1700000001)})

    def test_need(self):
        m = {"a": (1, 0), "b": (2, 0), "c": (3, 0)}
        self.assertEqual(pc.need(m, {"a": 1, "b": 9}), ["b", "c"])

    def test_batches(self):
        m = {"a": (5, 0), "b": (5, 0), "c": (50, 0), "d": (1, 0)}
        self.assertEqual(list(pc.batches(["a", "b", "c", "d"], m, max_bytes=10, max_files=10)), [["a", "b"], ["c"], ["d"]])
        self.assertEqual(list(pc.batches(["a", "b", "d"], m, max_bytes=100, max_files=2)), [["a", "b"], ["d"]])

    def plan(self, manifest, dest=None, **cfg):
        dest = {p: s for p, (s, _) in manifest.items()} if dest is None else dest
        return dict(pc.tidy_plan(manifest, dest, NOW, cfg))

    def test_tidy_candidates(self):
        m = {
            "Download/old.apk": (10, NOW - 30 * DAY),
            "Download/new.apk": (10, NOW - 2 * DAY),
            "Download/doc.pdf": (77, NOW - DAY),
            "Download/doc (1).pdf": (77, NOW - DAY),
            "Download/other (1).pdf": (77, NOW - DAY),          # no "other.pdf" beside it
            "Download/size (2).pdf": (5, NOW - DAY), "Download/size.pdf": (6, NOW - DAY),
            "Download/half.crdownload": (3, NOW - 9 * DAY),
            "Download/ancient.txt": (4, NOW - 300 * DAY),
            "Download/Dune/Dune-backup-20250101-1200.zip": (9, NOW - 500 * DAY),   # made by hand: never touched
            "Documents/notes.txt": (8, NOW - 900 * DAY),
            "Documents/notes (1).txt": (8, NOW - 900 * DAY),
            "DCIM/Camera/IMG.jpg": (100, NOW - 900 * DAY), "DCIM/Camera/IMG (1).jpg": (100, NOW - 900 * DAY),
            "Pictures/old.apk": (10, NOW - 900 * DAY),
        }
        p = self.plan(m)
        self.assertEqual(sorted(p), ["Documents/notes (1).txt", "Download/ancient.txt", "Download/doc (1).pdf",
                                     "Download/half.crdownload", "Download/old.apk"])
        self.assertIn("copy of doc.pdf", p["Download/doc (1).pdf"])

    def test_tidy_only_what_is_backed_up(self):
        m = {"Download/old.apk": (10, NOW - 30 * DAY), "Download/ancient.txt": (4, NOW - 300 * DAY)}
        self.assertEqual(self.plan(m, dest={}), {})
        self.assertEqual(sorted(self.plan(m, dest={"Download/old.apk": 11, "Download/ancient.txt": 4})), ["Download/ancient.txt"])

    def test_tidy_copy_needs_its_original_backed_up(self):
        m = {"Download/doc.pdf": (77, NOW), "Download/doc (1).pdf": (77, NOW)}
        self.assertEqual(self.plan(m, dest={"Download/doc (1).pdf": 77}), {})

    def test_tidy_auto_backups_keep_newest(self):
        m = {f"Download/Dune/Dune-auto-2026120{i}-0900.zip": (9, NOW - (9 - i) * DAY) for i in range(1, 6)}
        self.assertEqual(sorted(self.plan(m)), ["Download/Dune/Dune-auto-20261201-0900.zip", "Download/Dune/Dune-auto-20261202-0900.zip"])
        self.assertEqual(len(self.plan(m, keep_auto_backups=5)), 0)

    def test_tidy_stale_can_be_switched_off(self):
        m = {"Download/ancient.txt": (4, NOW - 300 * DAY)}
        self.assertEqual(self.plan(m, stale_days=0), {})

    def test_freshness(self):
        s = {"when": NOW - 2 * DAY, "ok": True, "files": 10, "bytes": 5 << 20, "free": 9 << 30, "total": 100 << 30, "moved": 3}
        level, detail = pc.freshness(s, NOW)
        self.assertEqual(level, "ok")
        self.assertIn("2 days ago", detail)
        self.assertIn("3 set aside", detail)
        self.assertEqual(pc.freshness(dict(s, when=NOW - 20 * DAY), NOW)[0], "warn")
        self.assertEqual(pc.freshness(dict(s, ok=False, missing=2), NOW)[0], "fail")


FAKE_ADB = r'''#!/bin/bash
# a stand-in adb: one phone, whose /sdcard is $FAKE_PHONE/sdcard
R=$FAKE_PHONE
if [ "$1" = devices ]; then printf 'List of devices attached\nSER1234\tdevice\nOTHER99\tunauthorized\n'; exit 0; fi
[ "$1" = -s ] && shift 2
case "$1" in
  shell) shift
    case "$1" in pm) echo "package:uk.newbroman.dune2"; exit 0 ;; getprop) echo "Armor 29 Ultra"; exit 0 ;; esac
    s=${1//\/sdcard/$R/sdcard}; s=${s//\/data\/local\/tmp/$R/tmp}
    sh -c "$s" ;;
  pull) shift; [ "$1" = -a ] && shift; cp -p "${1/\/sdcard/$R/sdcard}" "$2" ;;
  push) cp "$2" "${3/\/data\/local\/tmp/$R/tmp}" ;;
esac
'''

FAKE_SSH = r'''#!/bin/bash
# a stand-in ssh: "the L14" is this machine with HOME=$FAKE_L14
while [ $# -gt 0 ]; do case "$1" in -o) shift 2 ;; -*) shift ;; *) break ;; esac; done
shift  # the host
cd "$FAKE_L14" && HOME="$FAKE_L14" XDG_CACHE_HOME= XDG_STATE_HOME= XDG_CONFIG_HOME= sh -c "$*"
'''


def have(*tools):
    return all(shutil.which(t) for t in tools)


class WholeRun(unittest.TestCase):
    def setUp(self):
        self.t = tempfile.mkdtemp(prefix="phone-care-test-")
        self.sd = os.path.join(self.t, "phone", "sdcard")
        self.l14 = os.path.join(self.t, "l14home")
        self.drive = os.path.join(self.t, "drive", "phones")
        self.bin = os.path.join(self.t, "bin")
        for d in (self.sd, self.l14, self.bin, os.path.join(self.t, "phone", "tmp")):
            os.makedirs(d)
        for name, body in (("adb", FAKE_ADB), ("fakessh", FAKE_SSH), ("ssh", FAKE_SSH), ("getprop", "#!/bin/sh\necho 'Armor 29 Ultra'\n")):
            p = os.path.join(self.bin, name)
            with open(p, "w") as f:
                f.write(body)
            os.chmod(p, os.stat(p).st_mode | stat.S_IEXEC)
        now = time.time()
        self.files = {
            "DCIM/Camera/IMG_1.jpg": (b"p" * 3000, 400), "DCIM/.thumbnails/t.jpg": (b"t", 1),
            "Pictures/Dune/we ird 'name é.jpg": (b"q" * 10, 3),
            "Recordings/Dune/r.m4a": (b"r" * 20, 3),
            "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/w.jpg": (b"w" * 30, 3),
            "Download/old.apk": (b"a" * 40, 30), "Download/new.apk": (b"a" * 41, 1),
            "Download/doc.pdf": (b"d" * 50, 1), "Download/doc (1).pdf": (b"d" * 50, 1),
            "Download/ancient.txt": (b"x" * 5, 300),
            "Download/Dune/Dune-backup-20250101-1200.zip": (b"z" * 9, 500),
            **{f"Download/Dune/Dune-auto-2026120{i}-0900.zip": (b"z" * 9, 9 - i) for i in range(1, 6)},
        }
        for rel, (data, days) in self.files.items():
            p = os.path.join(self.sd, rel)
            os.makedirs(os.path.dirname(p), exist_ok=True)
            with open(p, "wb") as f:
                f.write(data)
            os.utime(p, (now - days * DAY, now - days * DAY))
        self.env = dict(os.environ, PATH=self.bin + os.pathsep + os.environ["PATH"], HOME=self.l14, FAKE_PHONE=os.path.join(self.t, "phone"),
                        FAKE_L14=self.l14, PHONE_CARE_DEST=self.drive, PHONE_CARE_LOGS=os.path.join(self.l14, "logs"),
                        XDG_CACHE_HOME="", XDG_STATE_HOME="", XDG_CONFIG_HOME="")
        self.today = dt.date.today().isoformat()
        self.expect_moved = ["Download/old.apk", "Download/doc (1).pdf", "Download/ancient.txt",
                             "Download/Dune/Dune-auto-20261201-0900.zip", "Download/Dune/Dune-auto-20261202-0900.zip"]

    def tearDown(self):
        shutil.rmtree(self.t, ignore_errors=True)

    def l14_run(self, *args):
        return subprocess.run([sys.executable, SCRIPT, *args], env=self.env, capture_output=True, text=True)

    def backed(self, rel):
        return os.path.exists(os.path.join(self.drive, "Armor_29_Ultra", rel))

    def check_after(self):
        for rel in self.files:
            self.assertEqual(self.backed(rel), ".thumbnails" not in rel, rel)
        for rel in self.files:
            moved = rel in self.expect_moved
            self.assertEqual(os.path.exists(os.path.join(self.sd, rel)), not moved, rel)
            self.assertEqual(os.path.exists(os.path.join(self.sd, "_to_delete", self.today, rel)), moved, rel)
        with open(os.path.join(self.l14, ".local/state/phone-care/Armor_29_Ultra.json")) as f:
            s = json.load(f)
        self.assertTrue(s["ok"])
        self.assertEqual(s["missing"], 0)
        self.assertEqual(s["moved"], len(self.expect_moved))
        return s

    @unittest.skipUnless(have("rclone", "bash"), "needs rclone and bash")
    def test_usb(self):
        dry = self.l14_run("--dry-run")
        self.assertEqual(dry.returncode, 0, dry.stdout + dry.stderr)
        self.assertFalse(os.path.exists(self.drive))
        self.assertFalse(os.path.exists(os.path.join(self.sd, "_to_delete")))
        r = self.l14_run()
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertIn("unauthorized", r.stdout)
        s = self.check_after()
        self.assertEqual(s["via"], "usb")
        self.assertEqual(os.listdir(os.path.join(self.l14, ".cache/phone-care")), ["stage"])
        self.assertEqual(os.listdir(os.path.join(self.l14, ".cache/phone-care/stage")), [])
        logs = os.listdir(os.path.join(self.l14, "logs", dt.date.today().strftime("%Y-%m")))
        self.assertTrue(any(l.startswith("phone-care-Armor_29_Ultra-") for l in logs))
        again = self.l14_run()
        self.assertEqual(again.returncode, 0, again.stdout + again.stderr)
        self.assertIn("0 to copy", again.stdout)
        self.assertIn("waiting for you to delete: 5 files", again.stdout)
        self.assertIn("[ok]", self.l14_run("status").stdout)
        u = self.l14_run("undo")
        self.assertIn("5 files put back", u.stdout)
        for rel in self.files:
            self.assertTrue(os.path.exists(os.path.join(self.sd, rel)), rel)

    @unittest.skipUnless(have("rclone", "rsync", "bash"), "needs rclone, rsync and bash")
    def test_termux(self):
        home = os.path.join(self.t, "termuxhome")
        os.makedirs(os.path.join(home, ".ssh"))
        os.makedirs(os.path.join(home, "bin"))
        for rel in (".ssh/id_ed25519", "bin/l14"):
            with open(os.path.join(home, rel), "w") as f:
                f.write("x")
        env = dict(self.env, HOME=home, PHONE_CARE_TEST="1", PHONE_CARE_SD=self.sd, PHONE_CARE_SSH=os.path.join(self.bin, "fakessh"),
                   PHONE_CARE_REMOTE=f"{sys.executable} {SCRIPT}", PHONE_CARE_BATCH="60", PREFIX="")
        r = subprocess.run(["bash", TERMUX], env=env, capture_output=True, text=True)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        s = self.check_after()
        self.assertEqual(s["via"], "tailscale")
        self.assertIn("5 files moved to _to_delete", r.stdout)
        tar = os.path.join(self.drive, "Armor_29_Ultra", "Termux", "termux-home.tar.gz")
        names = subprocess.run(["tar", "-tzf", tar], capture_output=True, text=True).stdout
        self.assertIn("./bin/l14", names)
        self.assertNotIn(".ssh", names)
        self.assertEqual(os.listdir(os.path.join(self.l14, ".cache/phone-care/inbox/Armor_29_Ultra")), [])
        again = subprocess.run(["bash", TERMUX, "--no-tidy"], env=env, capture_output=True, text=True)
        self.assertEqual(again.returncode, 0, again.stdout + again.stderr)
        self.assertIn("== 0 files to send", again.stdout)

    def test_termux_refuses_to_run_on_a_computer(self):
        r = subprocess.run(["bash", TERMUX], env=dict(os.environ, PREFIX="/usr", PHONE_CARE_TEST=""), capture_output=True, text=True)
        self.assertEqual(r.returncode, 1)
        self.assertIn("for Termux on the phone", r.stdout)


if __name__ == "__main__":
    unittest.main()
