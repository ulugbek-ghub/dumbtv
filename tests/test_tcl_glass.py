"""Static checks for the TCL Glass build.

The Guard must not ask Android to filter keys. On TCL firmware a key-filtering
accessibility service costs the volume ramp: a held Volume key moves one step
instead of repeating, and a tap can move two steps. The phone-remote packages
must stay on both the link script's list and the apply script's exclusion list
so a phone can discover and pair again. The home row must keep its glide
scroller and the bundled 4K wallpaper must ship.

Run: python3 -m unittest discover -s tests -v
"""
from pathlib import Path
import re
import subprocess
import unittest
import xml.etree.ElementTree as ET


ROOT = Path(__file__).resolve().parents[1]
ANDROID = "{http://schemas.android.com/apk/res/android}"
GLASS = ROOT / "tcl" / "glass"

# Every package that lets the TCL Home app or Google's phone remote find, pair
# with and key this TV. They must never be disabled again.
LINK_PACKAGES = (
    "com.google.android.tv.remote.service",
    "com.tcl.autopair",
    "com.tcl.globalkeyoverlay",
    "com.tcl.magiconnectfree",
    "com.tcl.smartlink.core",
    "com.tcl.tv.tclhome_passive",
    "com.tcl.usercenter",
)


def strip_java_comments(source: str) -> str:
    """Remove block and line comments, so a comment explaining a flag is not code."""
    source = re.sub(r"/\*.*?\*/", "", source, flags=re.S)
    return re.sub(r"//[^\n]*", "", source)


class GuardTest(unittest.TestCase):
    def setUp(self):
        self.guard = ET.parse(GLASS / "res" / "xml" / "guard.xml").getroot()
        self.guard_java = (GLASS / "src" / "tv" / "dumbtv" / "home" / "glass"
                           / "Guard.java").read_text()

    def test_guard_does_not_request_key_filtering(self):
        flags = self.guard.get(ANDROID + "accessibilityFlags", "")
        self.assertNotIn("flagRequestFilterKeyEvents", flags)
        self.assertNotEqual(self.guard.get(ANDROID + "canRequestFilterKeyEvents"), "true")

    def test_guard_code_does_not_enable_key_filtering(self):
        code = strip_java_comments(self.guard_java)
        self.assertNotIn("flagRequestFilterKeyEvents", code)
        self.assertNotIn("canRequestFilterKeyEvents", code)


class LinkTest(unittest.TestCase):
    def setUp(self):
        self.link = (ROOT / "tcl" / "link.sh").read_text()
        self.apply = (ROOT / "tcl" / "apply.sh").read_text()

    def test_link_script_relinks_every_package(self):
        for package in LINK_PACKAGES:
            with self.subTest(package=package):
                self.assertIn(package, self.link)

    def test_apply_script_keeps_every_package_enabled(self):
        # apply.sh's EXCLUDE list wins over its disable plan.
        for package in LINK_PACKAGES:
            with self.subTest(package=package):
                self.assertIn(package, self.apply)


class GlideTest(unittest.TestCase):
    def setUp(self):
        self.home = (GLASS / "src" / "tv" / "dumbtv" / "home" / "glass"
                     / "Home.java").read_text()
        self.tile = (GLASS / "src" / "tv" / "dumbtv" / "home" / "glass"
                     / "Tile.java").read_text()

    def test_horizontal_row_glides_with_retargetable_animator(self):
        self.assertIn("class GlideScroll extends HorizontalScrollView", self.home)
        self.assertIn("private static final class Glide", self.home)
        self.assertIn("void glideBy(", self.home)
        self.assertIn("KEYCODE_DPAD_LEFT", self.home)
        self.assertIn("KEYCODE_DPAD_RIGHT", self.home)

    def test_tile_focus_ring_fades_instead_of_popping(self):
        self.assertIn("focusProgress", self.tile)
        self.assertIn("animateFocus", self.tile)


class WallpaperTest(unittest.TestCase):
    def test_bundled_4k_wallpaper_is_present(self):
        wall = GLASS / "res" / "drawable-nodpi" / "wallpaper.webp"
        self.assertTrue(wall.is_file(), f"missing {wall}")
        self.assertGreater(wall.stat().st_size, 100_000)
        header = wall.read_bytes()[:12]
        self.assertEqual(header[:4], b"RIFF")
        self.assertEqual(header[8:12], b"WEBP")


class GuardLabelTest(unittest.TestCase):
    """The two launchers are separate apps and may both be installed on one TV.

    scripts/accessibility.sh recognises the HOME service by its label, so two apps
    sharing "dumbtv home button" makes the health check ambiguous: the first match
    wins, and a broken Guard could pass on the other app's service.
    """

    def label(self, app):
        strings = ET.parse(app / "res" / "values" / "strings.xml").getroot()
        for s in strings.iter("string"):
            if s.get("name") == "guard_label":
                return s.text
        return None

    def test_the_two_launchers_do_not_share_a_label(self):
        main = self.label(ROOT / "launcher")
        glass = self.label(GLASS)
        self.assertIsNotNone(main)
        self.assertIsNotNone(glass)
        self.assertNotEqual(main, glass)

    def test_the_glasses_label_names_the_glasses_package(self):
        # A label that does not say which app it belongs to is the same trap again.
        self.assertEqual(self.label(GLASS), "dumbtv home button (glass)")

    def test_the_shipped_label_is_the_one_the_health_check_looks_for(self):
        # The main launcher's label is the parser's default (guard_bound "$user" with no
        # label argument), which is what verify.sh relies on.
        script = (ROOT / "scripts" / "accessibility.sh").read_text()
        default = re.search(r'local label=\$\{2:-([^}]*)\}', script)
        self.assertIsNotNone(default, "guard_bound no longer has a default label")
        self.assertEqual(default.group(1), self.label(ROOT / "launcher"))

    def run_guard_bound(self, dump, *args):
        """guard_bound is awk inside a bash function: run it the way dumpsys feeds it."""
        result = subprocess.run(
            ["bash", "-c", 'source "$1"; shift; guard_bound "$@"',
             "_", str(ROOT / "scripts" / "accessibility.sh"), *args],
            input=dump, capture_output=True, text=True,
        )
        return result.returncode

    def dump(self, label):
        # The shape dumpsys prints, for the current user's section.
        return (f'  User state[attributes:{{id=0}}]'
                f'\n     Bound services:{{'
                f'\n        Service[label={label}, feedbackType[FEEDBACK_GENERIC]], '
                f'id=1, info=ServiceInfo{{tv.dumbtv.home.glass/.Guard}}'
                f'\n     }}'
                f'\n     Enabled services:{{}}'
                f'\n  }}')

    def test_each_launchers_installer_finds_its_own_bound_service(self):
        # This is the bug the first real deployment hit: the parser was hardcoded to the
        # published label, so the glass installer's check could never match, and on the
        # "failure" it cleared accessibility_enabled — turning a working guard off.
        cases = [
            (self.label(ROOT / "launcher"), self.label(ROOT / "launcher")),
            (self.label(GLASS), self.label(GLASS)),
        ]
        for label, wanted in cases:
            with self.subTest(label=label):
                self.assertEqual(self.run_guard_bound(self.dump(label), "0", wanted), 0)

    def test_a_near_miss_label_does_not_count_as_bound(self):
        # "(glass)" must not satisfy a check for the bare label, or the ambiguity is back.
        main = self.label(ROOT / "launcher")
        glass = self.label(GLASS)
        self.assertEqual(self.run_guard_bound(self.dump(glass), "0", main), 1)
        self.assertEqual(self.run_guard_bound(self.dump(main), "0", glass), 1)

    def test_an_empty_bound_services_section_reports_unbound_not_unknown(self):
        dump = ('  User state[attributes:{id=0}]'
                '\n     Bound services:{}'
                '\n     Enabled services:{}'
                '\n  }')
        self.assertEqual(self.run_guard_bound(dump, "0", self.label(GLASS)), 1)


if __name__ == "__main__":
    unittest.main()
