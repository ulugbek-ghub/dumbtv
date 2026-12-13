"""androidtv.sh against a pretend Android TV: what it disables, what it refuses, and undo.

The Fire OS scripts have their own lists; Android TV has no single vendor, so this pass is
built to fail safely: only a package that is both listed and on the device, never one the
never-disable lists name, and every change recorded so --restore undoes exactly that.

Run: python3 -m unittest discover -s tests -v
"""
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / "data" / "androidtv"


def entries(path):
    out = []
    for line in path.read_text().splitlines():
        line = line.split("#", 1)[0].strip()
        if line:
            out.append(line.split()[0])
    return out


ADVERTISING = ["com.android.adservices.api", "com.android.ondevicepersonalization.services",
               "com.google.android.partnersetup", "com.google.android.feedback"]
# What the lists say a TV needs; a plan that touches one of these is visible here.
NEEDED = ["com.google.android.tvlauncher", "com.android.tv.settings", "com.tcl.tv",
          "com.tcl.usercenter", "com.android.systemui"]


class AndroidTvTest(unittest.TestCase):
    def run_pass(self, *flags, manufacturer="TCL", brand="TCL", extra=None, absent=(),
                 conf="", tv=True, workdir=None):
        packages = {p: {"system": True, "enabled": True} for p in ADVERTISING}
        if tv:
            for p in NEEDED:
                packages[p] = {"system": True, "enabled": True}
        packages["com.netflix.ninja"] = {"system": False, "enabled": True}
        for p in absent:
            packages.pop(p, None)
        for p, state in (extra or {}).items():
            packages[p] = state

        tmp = Path(workdir) if workdir else Path(tempfile.mkdtemp())
        state = tmp / "state.json"
        state.write_text(json.dumps({
            "packages": packages, "sdk": 34, "manufacturer": manufacturer,
            "props": {"ro.product.brand": brand, "ro.build.version.release": "14"},
        }))
        log = tmp / "commands.log"
        log.write_text("")
        (tmp / "dumbtv.conf").write_text(conf)
        env = dict(os.environ, ADB=str(ROOT / "tests" / "fake_tv.py"), ADB_SERIAL="test-tv",
                   FAKE_TV_STATE=str(state), FAKE_TV_LOG=str(log),
                   CONF=str(tmp / "dumbtv.conf"), REPORT=str(tmp / "report"),
                   WAIT_SCALE="0")
        for leak in ("KEEP_APPS", "REMOVE_EXTRA", "ALEXA"):
            env.pop(leak, None)
        result = subprocess.run(
            ["bash", str(ROOT / "scripts" / "androidtv.sh"), *flags],
            env=env, capture_output=True, text=True, stdin=subprocess.DEVNULL,
        )
        commands = log.read_text().splitlines()
        record = tmp / "report" / "androidtv-disabled.txt"
        self.recorded = record.read_text().splitlines() if record.exists() else []
        self.before = packages
        disabled = {c.split()[-1] for c in commands if c.startswith("pm disable-user")}
        enabled = {c.split()[-1] for c in commands if c.startswith("pm enable")}
        self.commands = commands
        self.output = result.stdout + result.stderr
        self.workdir = tmp
        return result, disabled, enabled

    # --- it refuses what it cannot handle ------------------------------------
    def test_refuses_a_fire_tv_and_says_which_script_to_use(self):
        result, disabled, _ = self.run_pass("-y", manufacturer="Amazon", brand="Amazon")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("Fire OS", self.output)
        self.assertIn("./scripts/all.sh", self.output)
        self.assertEqual(disabled, set())

    def test_refuses_something_that_is_not_a_tv(self):
        result, disabled, _ = self.run_pass("-y", tv=False, manufacturer="Sony", brand="Sony")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("does not look like an Android TV", self.output)
        self.assertEqual(disabled, set())

    # --- dry run ------------------------------------------------------------
    def test_dry_run_changes_nothing(self):
        result, disabled, enabled = self.run_pass("--dry-run")
        self.assertEqual(result.returncode, 0, self.output)
        self.assertEqual(disabled, set())
        self.assertEqual(enabled, set())
        self.assertIn("nothing was changed", self.output)
        self.assertIn("com.android.adservices.api", self.output)

    # --- the pass -----------------------------------------------------------
    def test_disables_the_advertising_packages_and_records_them(self):
        result, disabled, _ = self.run_pass("-y")
        self.assertEqual(result.returncode, 0, self.output)
        self.assertEqual(disabled, set(ADVERTISING))
        self.assertEqual(sorted(self.recorded), sorted(ADVERTISING))

    def test_what_the_tv_needs_is_never_disabled(self):
        _, disabled, _ = self.run_pass("-y")
        for p in NEEDED:
            self.assertNotIn(p, disabled)

    def test_a_brand_list_keeps_the_brands_own_packages(self):
        # com.tcl.usercenter is only on never-disable-tcl.txt, and the phone app broke when
        # an earlier session disabled it.
        _, disabled, _ = self.run_pass("-y")
        self.assertIn("brand list", self.output)
        self.assertNotIn("com.tcl.usercenter", disabled)

    def test_nothing_is_ever_uninstalled(self):
        self.run_pass("-y")
        self.assertFalse([c for c in self.commands if "uninstall" in c])

    def test_a_package_missing_from_this_tv_is_absent_not_disabled(self):
        result, disabled, _ = self.run_pass("-y", absent=["com.google.android.feedback"])
        self.assertNotIn("com.google.android.feedback", disabled)
        self.assertIn("com.google.android.feedback  absent", self.output)

    def test_a_user_app_is_not_touched(self):
        _, disabled, _ = self.run_pass("-y")
        self.assertNotIn("com.netflix.ninja", disabled)

    def test_keep_list_wins(self):
        _, disabled, _ = self.run_pass("-y", conf='KEEP_APPS="com.android.adservices.api"\n')
        self.assertNotIn("com.android.adservices.api", disabled)
        self.assertIn("SKIP (keep list)", self.output)

    def test_a_needed_package_that_is_off_is_enabled_again(self):
        _, _, enabled = self.run_pass("-y", extra={
            "com.android.tv.settings": {"system": True, "enabled": False}})
        self.assertIn("com.android.tv.settings", enabled)
        self.assertIn("enabled again", self.output)

    def test_a_protected_package_is_reported_and_the_pass_continues(self):
        # The vendor refuses at run time ("Cannot disable a protected package"). The attempt
        # is fine; what matters is that it is not recorded as done, and the rest still runs.
        result, _, _ = self.run_pass("-y", extra={
            "com.google.android.partnersetup": {"system": True, "enabled": True,
                                                "protected": True}})
        self.assertEqual(result.returncode, 0, self.output)
        self.assertNotIn("com.google.android.partnersetup", self.recorded)
        self.assertIn("PROTECTED", self.output)
        self.assertIn("com.android.adservices.api", self.recorded)

    # --- undo ---------------------------------------------------------------
    def test_restore_enables_exactly_what_the_pass_disabled(self):
        tmp = Path(tempfile.mkdtemp())
        _, disabled, _ = self.run_pass("-y", workdir=tmp)
        self.assertEqual(disabled, set(ADVERTISING))
        result, disabled_again, enabled = self.run_pass("--restore", "-y", workdir=tmp)
        self.assertEqual(result.returncode, 0, self.output)
        self.assertEqual(disabled_again, set())
        self.assertEqual(enabled, set(ADVERTISING))

    def test_restore_with_no_record_changes_nothing(self):
        result, disabled, enabled = self.run_pass("--restore", "-y")
        self.assertEqual(result.returncode, 0, self.output)
        self.assertEqual(disabled | enabled, set())
        self.assertIn("nothing to undo", self.output)


if __name__ == "__main__":
    unittest.main()
