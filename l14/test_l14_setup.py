#!/usr/bin/env python3
"""Runs l14/termux/l14-setup.sh in a pretend Termux: a failed package update must never pass unnoticed.

python3 l14/test_l14_setup.py
"""
import os
import subprocess
import tempfile
import unittest

SCRIPT = os.environ.get("L14_SETUP") or os.path.join(os.path.dirname(os.path.abspath(__file__)), "termux", "l14-setup.sh")

# Pretend commands. Each notes that it ran in $T/calls; files in $T decide what fails:
#   update_fails / upgrade_fails   how many more times that step fails
#   ssh_ok                         ssh and ssh-keygen find their libraries (a good upgrade makes this true)
FAKES = {
    "pkg": 'echo "pkg $*" >>"$T/calls"; [ "$1" != update ] || [ "$(cat "$T/update_fails")" = 0 ]',
    "apt-get": '''echo "apt-get $*" >>"$T/calls"
take() { local n; n=$(cat "$T/$1"); [ "$n" -gt 0 ] && echo $((n - 1)) >"$T/$1"; }
case "$*" in
  *dist-upgrade*)
    if take upgrade_fails; then echo "E: Could not get lock" >&2; exit 100; fi
    touch "$T/ssh_ok" ;;
  *update*)
    if take update_fails; then
      echo "W: Failed to fetch https://mirror.example/InRelease"
      case "$*" in *Error-Mode=any*) exit 100 ;; esac   # like apt: without this a failed download is a success
    fi ;;
esac''',
    "ssh": '[ -f "$T/ssh_ok" ] || { echo "library libcrypto.so.3 not found" >&2; exit 1; }',
    "ssh-keygen": '''[ -f "$T/ssh_ok" ] && [ ! -f "$T/keygen_broken" ] || { echo "library libcrypto.so.3 not found" >&2; exit 1; }
while [ $# -gt 0 ]; do [ "$1" = -f ] && echo key >"$2"; shift; done''',
    "ssh-copy-id": "exit 0",
    "termux-reload-settings": "exit 0",
    "timeout": "exit 1",  # the L14 never answers here
}


class Setup(unittest.TestCase):
    def run_setup(self, update_fails=0, upgrade_fails=0, flags=(), key=False):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        t = tmp.name
        home, bins = os.path.join(t, "home"), os.path.join(t, "com.termux", "bin")
        os.makedirs(os.path.join(home, "bin"))
        os.makedirs(os.path.join(home, ".ssh"))
        os.makedirs(bins)
        for name, body in FAKES.items():
            path = os.path.join(bins, name)
            with open(path, "w") as f:
                f.write("#!/bin/bash\n" + body + "\n")
            os.chmod(path, 0o755)
        for name, n in (("update_fails", update_fails), ("upgrade_fails", upgrade_fails)):
            with open(os.path.join(t, name), "w") as f:
                f.write(str(n))
        for name in flags:
            open(os.path.join(t, name), "w").close()
        open(os.path.join(home, "bin", "l14"), "w").close()
        self.key = os.path.join(home, ".ssh", "id_ed25519")
        if key:
            with open(self.key, "w") as f:
                f.write("old key")
        env = {"PATH": bins + ":/usr/bin:/bin", "HOME": home, "T": t, "PREFIX": os.path.dirname(bins),
               "L14_HOST": "l14.example", "L14_LOCAL": "1", "L14_RETRY_WAIT": "0"}
        r = subprocess.run(["bash", SCRIPT], env=env, stdin=subprocess.DEVNULL,
                           stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, timeout=60)
        with open(os.path.join(t, "calls")) as f:
            self.calls = f.read()
        return r.returncode, r.stdout

    def test_all_well(self):
        code, out = self.run_setup()
        self.assertEqual(code, 0, out)
        self.assertTrue(os.path.exists(self.key))
        self.assertIn("== done", out)
        self.assertNotIn("trying again", out)

    def test_first_update_fails_then_works(self):
        code, out = self.run_setup(update_fails=1)
        self.assertEqual(code, 0, out)
        self.assertIn("Failed to fetch", out)
        self.assertIn("2 of 3", out)
        self.assertTrue(os.path.exists(self.key))

    def test_first_upgrade_fails_then_works(self):
        code, out = self.run_setup(upgrade_fails=1)
        self.assertEqual(code, 0, out)
        self.assertTrue(os.path.exists(self.key))

    def test_update_keeps_failing_stops(self):
        code, out = self.run_setup(update_fails=99)
        self.assertEqual(code, 1, out)
        self.assertIn("STOPPED", out)
        self.assertIn("Failed to fetch", out)
        self.assertNotIn("== done", out)
        self.assertNotIn("dist-upgrade", self.calls)

    def test_upgrade_keeps_failing_stops(self):
        code, out = self.run_setup(upgrade_fails=99)
        self.assertEqual(code, 1, out)
        self.assertIn("STOPPED", out)
        self.assertNotIn("== done", out)

    def test_rerun_offline_on_a_working_phone_carries_on(self):
        code, out = self.run_setup(update_fails=99, flags=["ssh_ok"], key=True)
        self.assertEqual(code, 0, out)
        self.assertIn("not updated", out)
        with open(self.key) as f:
            self.assertEqual(f.read(), "old key")

    def test_key_cannot_be_made_stops(self):
        code, out = self.run_setup(flags=["keygen_broken"])
        self.assertEqual(code, 1, out)
        self.assertIn("libcrypto", out)
        self.assertIn("the ssh key couldn't be made", out)
        self.assertNotIn("== done", out)


if __name__ == "__main__":
    unittest.main()
