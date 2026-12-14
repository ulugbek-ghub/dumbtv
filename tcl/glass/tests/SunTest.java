package tv.dumbtv.home;

/**
 * Host-side checks for the wallpaper's light: where the day is, from Open-Meteo's own
 * timestamps. No network, no device, no framework.
 *
 * Run from the repository root:
 *   javac -d /tmp/host -cp <android.jar> tcl/glass/src/tv/dumbtv/home/glass/Sun.java \
 *     tcl/glass/tests/SunTest.java && java -cp /tmp/host tv.dumbtv.home.SunTest
 *
 * The seam at midnight is the case that is easy to get wrong: 23:55 is five minutes before
 * 00:00 and 1425 minutes before 00:10, and only one of those should count.
 */
public final class SunTest {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
    }

    public static void main(String[] args) {
        // Parsing: what Open-Meteo sends for this household in December.
        check(Sun.minutes("2026-12-14T07:41") == 7 * 60 + 41, "07:41 is 461 minutes");
        check(Sun.minutes("2026-12-14T17:03") == 17 * 60 + 3, "17:03 is 1023 minutes");
        check(Sun.minutes("2026-12-14T00:00") == 0, "midnight is 0");
        check(Sun.minutes("2026-12-14T23:59") == 1439, "23:59 is 1439");

        // Anything that is not that shape is unknown, not midnight and not midday. A parse
        // that failed into 0 would put the warm light at 00:00 for the whole evening.
        for (String bad : new String[] {null, "", "2026-12-14", "garbage", "2026-12-14T",
                "2026-12-14T07", "2026-12-14T07:", "2026-12-14T24:00", "2026-12-14T12:60",
                "2026-12-14Taa:bb", "T07:41"}) {
            check(Sun.minutes(bad) == -1, "unparseable '" + bad + "' must be -1");
        }

        // The three phases around a real day: sunrise 07:41, sunset 17:03.
        int rise = 461, set = 1023;
        check(Sun.phase(true, 12 * 60, rise, set) == Sun.DAY, "midday is day");
        check(Sun.phase(true, rise, rise, set) == Sun.GOLDEN, "sunrise itself is golden");
        check(Sun.phase(true, set, rise, set) == Sun.GOLDEN, "sunset itself is golden");
        check(Sun.phase(true, rise - Sun.GOLDEN_MINUTES, rise, set) == Sun.GOLDEN,
                "45 minutes before sunrise is still golden");
        check(Sun.phase(true, rise - Sun.GOLDEN_MINUTES - 1, rise, set) == Sun.DAY,
                "46 minutes before sunrise is day");
        check(Sun.phase(true, set + Sun.GOLDEN_MINUTES, rise, set) == Sun.GOLDEN,
                "45 minutes after sunset is still golden");
        check(Sun.phase(true, set + Sun.GOLDEN_MINUTES + 1, rise, set) == Sun.DAY,
                "46 minutes after sunset is day, on the flag's word");
        check(Sun.phase(false, 21 * 60, rise, set) == Sun.NIGHT, "21:00 is night");
        check(Sun.phase(false, 3 * 60, rise, set) == Sun.NIGHT, "03:00 is night");

        // The flag decides only when the timestamps are missing. Without it, a failed parse
        // would leave the wallpaper in daylight all night.
        check(Sun.phase(true, 12 * 60, -1, -1) == Sun.DAY, "no times, flag says day");
        check(Sun.phase(false, 12 * 60, -1, -1) == Sun.NIGHT, "no times, flag says night");

        // Midnight is a seam, not a wall: 23:55 is five minutes before 00:00.
        check(Sun.phase(true, 1435, 10, set) == Sun.GOLDEN,
                "23:55 is inside the window around a 00:10 sunrise");
        check(Sun.phase(true, 1435, 120, set) == Sun.DAY,
                "23:55 is not inside the window around a 02:00 sunrise");
        check(Sun.phase(true, 30, 1435, set) == Sun.GOLDEN,
                "00:30 is inside the window around a 23:55 sunrise");

        // The colour and its strength. A phase with no wash must have no alpha, or it would
        // lay an invisible-but-present view over the picture.
        check(Sun.washAlpha(Sun.DAY) == 0, "day has no wash");
        check(Sun.washAlpha(Sun.GOLDEN) > 0, "golden hour has a wash");
        check(Sun.washAlpha(Sun.NIGHT) > 0, "night has a wash");
        check(Sun.washAlpha(Sun.GOLDEN) < 128 && Sun.washAlpha(Sun.NIGHT) < 128,
                "the wash is a tint, not a filter");
        check(Sun.wash(Sun.GOLDEN) != Sun.wash(Sun.NIGHT), "warm and cool are different");
        check((Sun.wash(Sun.GOLDEN) >>> 16 & 0xFF) > (Sun.wash(Sun.GOLDEN) & 0xFF),
                "the golden wash is warm: more red than blue");
        check((Sun.wash(Sun.NIGHT) & 0xFF) > (Sun.wash(Sun.NIGHT) >>> 16 & 0xFF),
                "the night wash is cool: more blue than red");

        System.out.println("SunTest: all checks passed");
    }
}
