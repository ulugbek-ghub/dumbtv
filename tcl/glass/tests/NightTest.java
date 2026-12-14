package tv.dumbtv.home;

/**
 * Host-side checks for the night dim's clock rule, without a device or a framework.
 *
 * Run from the repository root:
 *   javac -d /tmp/host -cp <android.jar> tcl/glass/src/tv/dumbtv/home/glass/Night.java \
 *     tcl/glass/tests/NightTest.java && java -cp /tmp/host tv.dumbtv.home.NightTest
 *
 * The case that matters is the one that crosses midnight: 22-07 covers four hours of one
 * day and seven of the next, and a rule that subtracted the ends would dim from 07:00 to
 * 22:00 instead. Every boundary is stated at both sides of the line.
 */
public final class NightTest {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
    }

    private static void covers(String setting, int from, int to, boolean expected) {
        check(Night.on(setting, from) == expected,
                setting + " at " + from + " should be " + expected);
    }

    public static void main(String[] args) {
        // A window that crosses midnight: the usual case, not an edge case.
        check(Night.on("22-07", 22), "22:00 is in");
        check(Night.on("22-07", 23), "23:00 is in");
        check(Night.on("22-07", 0), "midnight is in");
        check(Night.on("22-07", 3), "03:00 is in");
        check(Night.on("22-07", 6), "06:59 is in");
        check(!Night.on("22-07", 7), "07:00 is out");
        check(!Night.on("22-07", 12), "midday is out");
        check(!Night.on("22-07", 21), "21:59 is out");

        // A window that does not cross midnight still works, so the rule is not hard-coded.
        for (int h = 9; h < 17; h++) covers("09-17", h, 9, true);
        covers("09-17", 8, 0, false);
        covers("09-17", 17, 0, false);

        // Off, unset and malformed all mean "never dim", never "always dim". A TV that dims
        // because of a typo is worse than one that does not dim.
        for (String bad : new String[] {"off", "", null, "22", "22-", "-07", "aa-bb",
                "22:00-07:00", "24-06", "-1-07", "22-25", "  ", "22 - 07-08"}) {
            check(!Night.on(bad, 22), "malformed '" + bad + "' must not dim at 22:00");
            check(!Night.on(bad, 3), "malformed '" + bad + "' must not dim at 03:00");
        }

        // An hour outside a day is not silently wrapped.
        check(!Night.on("22-07", 24), "hour 24 is not a time");
        check(!Night.on("22-07", -1), "hour -1 is not a time");

        // The ends, as numbers: what applyNight compares against.
        int[] window = Night.window("22-07");
        check(window != null && window[0] == 22 && window[1] == 7, "22-07 is {22, 7}");
        window = Night.window("21-06");
        check(window != null && window[0] == 21 && window[1] == 6, "21-06 is {21, 6}");
        window = Night.window("23-08");
        check(window != null && window[0] == 23 && window[1] == 8, "23-08 is {23, 8}");
        // 24 is accepted as the end of the day and means 00:00, which is how a person says
        // "until midnight".
        window = Night.window("22-24");
        check(window != null && window[0] == 22 && window[1] == 0, "22-24 ends at 00:00");
        check(Night.on("22-24", 23), "22-24 covers 23:00");
        check(!Night.on("22-24", 0), "22-24 ends at midnight, so 00:00 is out");
        check(!Night.on("22-24", 1), "22-24 does not cover 01:00");

        // A zero-length window is off, not all day.
        check(!Night.on("07-07", 7), "07-07 is empty");

        // The constants the drawing uses: a night that is darker but never black.
        check(Night.EXTRA_DIM > 0, "night is darker than day");
        check(Night.MAX_DIM <= 100, "the image cannot go fully black");
        check(Night.EXTRA_DIM < Night.MAX_DIM, "the added dim fits under the cap");
        check(Night.VEIL_ALPHA > 0 && Night.VEIL_ALPHA < 128, "the veil is a tint, not a blackout");

        System.out.println("NightTest: all checks passed");
    }
}
