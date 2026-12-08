package tv.dumbtv.home;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.TimeZone;

/**
 * Host-side checks for the Christmas garland's date rule, without a device or a test
 * framework. The TV's own timezone is never involved: every case pins one.
 *
 * Run from the repository root:
 *   javac -d /tmp/host -cp <android.jar> tcl/glass/src/tv/dumbtv/home/glass/Season.java \
 *     tcl/glass/tests/SeasonTest.java && java -cp /tmp/host tv.dumbtv.home.SeasonTest
 */
public final class SeasonTest {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
    }

    /** Midday on a date, in a zone, so no timezone offset can move it into the day before. */
    private static Calendar at(int year, int month, int day) {
        Calendar c = new GregorianCalendar(TimeZone.getTimeZone("Europe/Berlin"));
        c.clear();
        c.set(year, month, day, 12, 0, 0);
        return c;
    }

    public static void main(String[] args) {
        Calendar dec25 = at(2025, Calendar.DECEMBER, 25);

        // The season, stated at both ends.
        check(!Season.inSeason(at(2025, Calendar.NOVEMBER, 30)), "30 November is out");
        check(Season.inSeason(at(2025, Calendar.DECEMBER, 1)), "1 December is in");
        check(Season.inSeason(dec25), "25 December is in");
        check(Season.inSeason(at(2025, Calendar.DECEMBER, 31)), "31 December is in");

        // The year rolls over inside one season: December and the January that follows it are
        // the same season, which is why the rule is two ends and not a start plus a length.
        check(Season.inSeason(at(2026, Calendar.JANUARY, 1)), "1 January is still the same season");
        check(Season.inSeason(at(2026, Calendar.JANUARY, 10)), "10 January is the last day");

        // The cut-off the whole feature exists for.
        check(!Season.inSeason(at(2026, Calendar.JANUARY, 11)), "11 January is off");
        check(!Season.inSeason(at(2026, Calendar.JANUARY, 12)), "12 January is off");
        check(!Season.inSeason(at(2026, Calendar.JANUARY, 31)), "31 January is off");
        check(!Season.inSeason(at(2026, Calendar.FEBRUARY, 1)), "February is off");
        check(!Season.inSeason(at(2026, Calendar.JUNE, 15)), "June is off");
        check(!Season.inSeason(at(2026, Calendar.JULY, 4)), "July is off");

        // The setting cannot keep it on past 10 January, and cannot force it on before December.
        check(Season.shows("on", dec25), "on in season shows");
        check(!Season.shows("off", dec25), "off in season does not show");
        check(Season.shows("on", at(2026, Calendar.JANUARY, 10)), "on on 10 January still shows");
        check(!Season.shows("on", at(2026, Calendar.JANUARY, 11)), "on on 11 January does not show");
        check(!Season.shows("on", at(2026, Calendar.NOVEMBER, 15)), "on in November does not show");

        // An unset setting behaves as the default: Config.GARLAND falls back to "on".
        check(Season.shows("on", dec25), "the default shows in season");
        check(!Season.shows("off", dec25), "an explicit off is respected in season");
        check(!Season.shows("", at(2026, Calendar.JANUARY, 11)), "nothing shows after 10 January");

        // Leap day is not in the season, and must not throw.
        check(!Season.inSeason(at(2028, Calendar.FEBRUARY, 29)), "29 February is off");

        // The same instant is a different local date on either side of the dateline: the rule
        // must follow the TV's zone, not UTC.
        long newYearUtc = 1767225600000L; // 2026-01-01 00:00 UTC
        check(Season.inSeason(newYearUtc, TimeZone.getTimeZone("UTC")), "1 January in UTC is in");
        check(Season.inSeason(newYearUtc, TimeZone.getTimeZone("Pacific/Kiritimati")),
                "1 January is in further east");
        check(!Season.inSeason(1768089600000L, TimeZone.getTimeZone("UTC")),
                "11 January 2026 in UTC is off");

        // A clock that jumps from December to the far side of the cut-off, as a manual change
        // would, is evaluated on the new date alone: nothing is cached.
        check(Season.inSeason(dec25), "before the change, in");
        check(!Season.inSeason(at(2026, Calendar.FEBRUARY, 2)), "after the change, off");

        System.out.println("SeasonTest: all checks passed");
    }
}
