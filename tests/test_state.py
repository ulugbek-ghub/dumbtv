"""tcl/state.sh --set and --diff against a pretend Android TV.

The point of --set is that a typo is refused on the computer instead of being written to
the TV, and that every write leaves the previous copy behind. Both are checked here, along
with the two files on the TV (the media copy and the app's own copy) and the repo copy all
ending up the same.

Run: python3 -m unittest discover -s tests -v
"""
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
PKG = "tv.dumbtv.home.glass"
CONF = """# home.conf
tiles=large
layout=rows
labels=focus
dim=40
apps.order=com.google.android.youtube.tv,uz.telecom.telecomtv,com.tcl.tv,com.vk.tv
apps.pinned=com.google.android.youtube.tv,uz.telecom.telecomtv,com.tcl.tv
"""


class FakeTV(unittest.TestCase):
    """A miniature repo plus a pretend TV, shared by the state.sh and check.sh tests."""

    def setUp(self):
        self.holder = tempfile.TemporaryDirectory()
        self.addCleanup(self.holder.cleanup)
        self.tmp = Path(self.holder.name)

        # A miniature repo: state.sh finds its own root, choices.py walks up to Config.java.
        self.repo = self.tmp / "repo"
        shutil.copytree(ROOT / "tcl" / "glass" / "src", self.repo / "tcl" / "glass" / "src")
        for name in ("state.sh", "check.sh"):
            shutil.copy(ROOT / "tcl" / name, self.repo / "tcl" / name)
        shutil.copy(ROOT / "tcl" / "glass" / "version.env",
                    self.repo / "tcl" / "glass" / "version.env")
        (self.repo / "tcl" / "state").mkdir(parents=True)
        (self.repo / "tcl" / "state" / "home.conf").write_text(CONF)
        for name in ("choices.py", "confdiff.py"):
            shutil.copy(ROOT / "tcl" / "glass" / name, self.repo / "tcl" / "glass" / name)

        # The fake /sdcard: the media copy is the live one.
        self.tv = self.tmp / "sdcard"
        media = self.tv / "Android" / "media" / PKG
        media.mkdir(parents=True)
        (media / "home.conf").write_text(CONF)
        self.media_conf = media / "home.conf"
        self.data_conf = self.tv / "Android" / "data" / PKG / "files" / "home.conf"

        # adb, on PATH ahead of any real one.
        self.bin = self.tmp / "bin"
        self.bin.mkdir()
        shim = self.bin / "adb"
        shutil.copy(ROOT / "tests" / "fake_state_adb.py", shim)
        shim.chmod(0o755)
        self.log = self.tmp / "adb.log"
        self.log.touch()

    def run_script(self, script, *args, state=None):
        env = dict(os.environ)
        env["PATH"] = f"{self.bin}{os.pathsep}{env['PATH']}"
        env["FAKE_TV_ROOT"] = str(self.tv)
        env["FAKE_TV_LOG"] = str(self.log)
        env.pop("ADB_SERIAL", None)
        if state is not None:
            path = self.tmp / "tv.json"
            path.write_text(json.dumps(state))
            env["FAKE_TV_STATE"] = str(path)
        return subprocess.run(
            ["bash", str(self.repo / "tcl" / script), *args],
            cwd=self.repo, env=env, capture_output=True, text=True, timeout=120)

    def run_state(self, *args):
        return self.run_script("state.sh", *args)

    def run_check(self, state=None):
        return self.run_script("check.sh", state=state)

    def commands(self):
        return self.log.read_text().splitlines()



class StateSetTest(FakeTV):
    """`--set` and `--diff`: a typo is refused here, not on the TV."""

    def test_set_changes_the_tv_and_says_what_it_was(self):
        done = self.run_state("--set", "dim=60")
        self.assertEqual(done.returncode, 0, done.stderr + done.stdout)
        self.assertIn("Image dim: 40% -> 60%", done.stdout)
        self.assertIn("dim=60", self.media_conf.read_text())
        # Both copies, because the app reads its own first and merges the media one once.
        self.assertIn("dim=60", self.data_conf.read_text())
        self.assertIn("dim=60", (self.repo / "tcl" / "state" / "home.conf").read_text())
        # A warm restart, never a force stop: that would wipe the accessibility setting.
        self.assertTrue(any(c.startswith("am start") for c in self.commands()))
        self.assertFalse(any("force-stop" in c for c in self.commands()))

    def test_set_keeps_the_previous_copy_on_both_ends(self):
        self.run_state("--set", "dim=60")
        backups = list((self.repo / "tcl" / "state" / "backups").glob("home.conf.*"))
        self.assertEqual(len(backups), 1, backups)
        self.assertIn("dim=40", backups[0].read_text())
        on_tv = list((self.tv / "Android" / "media" / PKG).glob("home.conf.bak.*"))
        self.assertEqual(len(on_tv), 1, on_tv)
        self.assertIn("dim=40", on_tv[0].read_text())

    def test_a_value_this_build_does_not_know_is_refused_before_any_write(self):
        before = self.media_conf.read_text()
        done = self.run_state("--set", "dim=45")
        self.assertEqual(done.returncode, 2)
        self.assertIn("not a value this build knows", done.stdout + done.stderr)
        self.assertEqual(self.media_conf.read_text(), before)
        self.assertFalse(any(c.startswith("push") for c in self.commands()))

    def test_an_unknown_key_is_refused(self):
        done = self.run_state("--set", "dimm=60")
        self.assertEqual(done.returncode, 2)
        self.assertIn("not a setting", done.stdout)

    def test_setting_the_value_that_is_already_there_writes_nothing(self):
        done = self.run_state("--set", "dim=40")
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertIn("nothing written", done.stdout)
        self.assertFalse(any(c.startswith("push") for c in self.commands()))

    def test_a_setting_that_is_not_in_the_file_is_added(self):
        done = self.run_state("--set", "wobble=on")
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertIn("wobble=on", self.media_conf.read_text())
        self.assertIn("Wallpaper movement", done.stdout)

    def test_setting_back_to_the_default_keeps_the_line(self):
        self.run_state("--set", "dim=60")
        done = self.run_state("--set", "dim=")
        self.assertEqual(done.returncode, 0, done.stderr)
        text = self.media_conf.read_text()
        self.assertIn("dim=", text)
        self.assertNotIn("dim=40\n", text)

    def test_diff_names_the_setting_in_words(self):
        self.media_conf.write_text(CONF.replace("dim=40", "dim=60").replace(
            "labels=focus", "labels=always"))
        done = self.run_state("--diff")
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertIn("labels: the TV shows Always, the file says On focus", done.stdout)
        self.assertIn("dim: the TV shows 60%, the file says 40%", done.stdout)

    def test_diff_on_a_matching_tv_says_so(self):
        done = self.run_state("--diff")
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertIn("agree on every setting", done.stdout)

    def test_check_reports_the_guard_without_changing_anything(self):
        done = self.run_state("--check")
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertIn("is the bound service", done.stdout)
        self.assertFalse(any(c.startswith("push") for c in self.commands()))

    def test_check_warns_about_the_duplicate_launcher(self):
        done = self.run_state("--check")
        self.assertIn("duplicate launcher tv.dumbtv.home is enabled", done.stdout)


class CheckTest(FakeTV):
    """./tcl/check.sh: one pass/fail table, and it must not change anything."""

    def test_a_healthy_tv_passes_and_says_so(self):
        done = self.run_check()
        self.assertEqual(done.returncode, 0, done.stderr + done.stdout)
        self.assertIn("all checks passed", done.stdout)
        self.assertIn("HOME opens dumbtv home", done.stdout)
        self.assertIn("the old launcher is switched off", done.stdout)
        self.assertIn("it may repair its own HOME setting", done.stdout)
        self.assertIn("no crash has been recorded", done.stdout)
        self.assertNotIn("FAIL", done.stdout)
        # Read-only: no push, no force stop, no settings write.
        self.assertFalse(any(c.startswith("push") for c in self.commands()))
        self.assertFalse(any("force-stop" in c or "settings put" in c for c in self.commands()))

    def test_a_wiped_guard_fails_with_the_command_that_fixes_it(self):
        done = self.run_check({"services": "null"})
        self.assertEqual(done.returncode, 1, done.stdout)
        self.assertIn("FAIL  HOME is not taken over", done.stdout)
        self.assertIn("./tcl/glass/install.sh", done.stdout)
        self.assertIn("1 failed", done.stdout)

    def test_a_missing_grant_fails_because_it_cannot_heal_itself(self):
        done = self.run_check({"grant": False})
        self.assertEqual(done.returncode, 1, done.stdout)
        self.assertIn("FAIL  it cannot repair HOME by itself", done.stdout)

    def test_a_missing_alarm_only_warns(self):
        done = self.run_check({"alarm": False})
        self.assertEqual(done.returncode, 0, done.stdout)
        self.assertIn("warn  the six-hour self-check is not armed", done.stdout)

    def test_a_crash_note_is_shown_with_its_time(self):
        crash = ("=== 2026-12-13 21:04:11  v1.7.0  thread=main\n"
                 "java.lang.NullPointerException: wallpaper\n")
        done = self.run_check({"crash": crash})
        self.assertEqual(done.returncode, 0, done.stdout)
        self.assertIn("warn  the home screen crashed", done.stdout)
        self.assertIn("2026-12-13 21:04:11", done.stdout)
        self.assertIn("java.lang.NullPointerException", done.stdout)

    def test_a_changed_setting_is_named_not_just_counted(self):
        self.media_conf.write_text(CONF.replace("labels=focus", "labels=always"))
        done = self.run_check()
        self.assertEqual(done.returncode, 0, done.stdout)
        self.assertIn("warn  the TV's settings differ from the repo", done.stdout)
        self.assertIn("labels: the TV shows Always, the file says On focus", done.stdout)


class CaptureTest(FakeTV):
    """A plain capture: the prose in STATE.md has to render, and DECISIONS.md has to reach
    the TV, or the next agent reading /sdcard/dumbtv/ gets half the story."""

    def test_capture_renders_state_and_copies_the_reasons(self):
        reasons = self.repo / "tcl" / "state" / "DECISIONS.md"
        reasons.write_text("# Why\n\ndim is 40 because the panel is bright.\n")
        done = self.run_state()
        self.assertEqual(done.returncode, 0, done.stderr + done.stdout)
        state = (self.repo / "tcl" / "state" / "STATE.md").read_text()
        self.assertIn("Pinned, always first in this order", state)
        self.assertIn("./tcl/check.sh", state)
        self.assertIn("DECISIONS.md", state)
        # Both folders: the repo copy and the one readable on the TV.
        self.assertTrue((self.tv / "dumbtv" / "STATE.md").is_file())
        self.assertTrue((self.tv / "dumbtv" / "DECISIONS.md").is_file())
        self.assertIn("the panel is bright",
                      (self.tv / "dumbtv" / "DECISIONS.md").read_text())


if __name__ == "__main__":
    unittest.main()
