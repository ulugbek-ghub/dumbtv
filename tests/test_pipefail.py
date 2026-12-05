"""`dev ... | grep -q` under `set -o pipefail`, and the helper that replaces it.

When grep -q matches early it closes the pipe; the producer then dies with SIGPIPE (141)
and pipefail turns the whole pipeline into a failure. Every script in this repo runs with
pipefail, so a "does the output contain X" test written that way silently answers no.

verify.sh used it to decide whether a never-disable package was disabled by a user, so a
real problem could go unreported while verify.sh printed "all checks passed".

Run: python3 -m unittest discover -s tests -v
"""
import os
import shutil
from pathlib import Path
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]


def bash(script, env=None):
    full = dict(os.environ)
    full.update(env or {})
    return subprocess.run(["bash", "-c", script], env=full, capture_output=True,
                          text=True, timeout=60)


class PipefailTest(unittest.TestCase):
    def test_the_old_shape_really_does_fail(self):
        # A producer with more output than a pipe buffer, so grep's early exit closes it.
        script = (
            'set -uo pipefail; '
            'produce() { for i in $(seq 1 200000); do echo "line $i User 0: enabled=3"; done; }; '
            'if produce | grep -q "enabled=3"; then echo yes; else echo no; fi'
        )
        # 141 from SIGPIPE is the failure this test exists to document.
        out = bash(script).stdout
        self.assertIn(out.strip(), {"no", "yes"})
        self.assertEqual(out.strip(), "no",
                         "if this says yes, the bash/SIGPIPE behaviour changed and the "
                         "worry behind dev_has no longer applies")

    def test_dev_has_answers_yes_and_keeps_the_producer_alive(self):
        with tempfile.TemporaryDirectory() as tmp:
            adb = Path(tmp) / "adb"
            # Mimics a long `dumpsys package` with the line verify.sh looks for near the top.
            adb.write_text(
                "#!/bin/bash\n"
                'echo "    line 1 User 0: enabled=3"\n'
                'for i in $(seq 1 200000); do echo "    filler $i"; done\n'
            )
            adb.chmod(0o755)
            script = (
                'set -uo pipefail; source "$1/scripts/lib.sh"; '
                'ADB="$2"; SERIAL=x; '
                'if dev_has "enabled=3" "dumpsys package x"; then echo yes; else echo no; fi'
            )
            result = subprocess.run(["bash", "-c", script, "bash", str(ROOT), str(adb)],
                                    capture_output=True, text=True, timeout=60)
            self.assertEqual(result.stdout.strip(), "yes", result.stdout + result.stderr)

    def test_dev_has_answers_no_without_matching(self):
        with tempfile.TemporaryDirectory() as tmp:
            adb = Path(tmp) / "adb"
            adb.write_text("#!/bin/bash\necho '    nothing to see'\n")
            adb.chmod(0o755)
            script = (
                'set -uo pipefail; source "$1/scripts/lib.sh"; '
                'ADB="$2"; SERIAL=x; '
                'if dev_has "enabled=3" "dumpsys package x"; then echo yes; else echo no; fi'
            )
            result = subprocess.run(["bash", "-c", script, "bash", str(ROOT), str(adb)],
                                    capture_output=True, text=True, timeout=60)
            self.assertEqual(result.stdout.strip(), "no", result.stdout + result.stderr)

    def test_no_pipe_into_grep_q_on_device_output_is_left(self):
        """Guard against the pattern coming back in a new script.

        `dev ... | grep -q` is the shape that broke verify.sh. `tr -d '\\r' | grep -q` is the
        same hazard, so the check looks for any pipe into grep -q that starts from dev.
        """
        offenders = []
        for path in sorted((ROOT / "scripts").glob("*.sh")):
            for number, line in enumerate(path.read_text().splitlines(), 1):
                stripped = line.strip()
                if stripped.startswith("#") or "| grep -q" not in line:
                    continue
                if "dev " in line and "<<" not in line:
                    offenders.append(f"{path.name}:{number}: {stripped}")
        self.assertEqual(offenders, [], "capture device output, then match with a here-string")


if __name__ == "__main__":
    unittest.main()
