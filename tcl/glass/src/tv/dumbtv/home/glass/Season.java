package tv.dumbtv.home.glass;

import java.util.Calendar;
import java.util.TimeZone;

/**
 * When the Christmas decoration is up.
 *
 * It is on from 1 December until 10 January and off the rest of the year. The season spans
 * the new year, so the rule is stated as two ends rather than a start plus a length: a season
 * that began in December is still the same season on 3 January.
 *
 * 10 January is the last day it shows; from 11 January it is off until the next December.
 * Nothing here is cached across calls: the date is read fresh every time, so a clock or
 * timezone change, or a TV that was asleep through midnight on 10 January, is picked up the
 * next time it is asked.
 */
final class Season {
    /** 1 December: the first day it shows. */
    static final int FIRST_MONTH = Calendar.DECEMBER;
    static final int FIRST_DAY = 1;
    /** 10 January: the last day it shows. 11 January is off. */
    static final int LAST_MONTH = Calendar.JANUARY;
    static final int LAST_DAY = 10;

    private Season() {}

    /**
     * True on the dates the decoration belongs to. {@code month} is a {@link Calendar} month
     * constant, so the caller cannot mix up 0-based and 1-based months.
     */
    static boolean inSeason(int month, int dayOfMonth) {
        if (month == LAST_MONTH) return dayOfMonth >= 1 && dayOfMonth <= LAST_DAY;
        if (month == FIRST_MONTH) return dayOfMonth >= FIRST_DAY && dayOfMonth <= 31;
        return false;
    }

    /** The date on the TV, in its own timezone. */
    static boolean inSeason(Calendar now) {
        return inSeason(now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH));
    }

    /** The date at {@code millis} in {@code zone}; the tests use this to pin a timezone. */
    static boolean inSeason(long millis, TimeZone zone) {
        Calendar c = Calendar.getInstance(zone);
        c.setTimeInMillis(millis);
        return inSeason(c);
    }

    /** The date now, on this TV. */
    static boolean inSeason() {
        return inSeason(Calendar.getInstance());
    }

    /**
     * Whether to draw it: the setting says it is wanted, and the date says it is in season.
     * After 10 January the setting cannot keep it on, which is the point: nobody has to
     * remember to turn it off in the new year.
     */
    static boolean shows(String setting) {
        return shows(setting, Calendar.getInstance());
    }

    static boolean shows(String setting, Calendar now) {
        return !"off".equals(setting) && inSeason(now);
    }
}
