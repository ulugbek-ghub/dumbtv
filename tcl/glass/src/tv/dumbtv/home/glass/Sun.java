package tv.dumbtv.home.glass;

/**
 * Where the day is, for the wallpaper's light: day, the warm hour around sunrise and sunset, or
 * night. On its own so the arithmetic can be tested without a network or a TV.
 *
 * Open-Meteo answers with {@code is_day} and the day's {@code sunrise}/{@code sunset} as local
 * wall-clock timestamps ({@code 2026-12-14T07:41}). The timestamps are parsed into minutes after
 * midnight, which is all this needs: the sunset in Tashkent in December is 17:03, and the twenty
 * minutes either side of it are the ones that should look warm.
 *
 * The window is deliberately wide. A sunrise that is one minute away and a sunset that is forty
 * minutes away look much the same, and a hard switch at the exact minute reads as a glitch.
 */
final class Sun {
    static final int DAY = 0;
    /** The warm light around sunrise and sunset. */
    static final int GOLDEN = 1;
    static final int NIGHT = 2;

    /** How far either side of sunrise and sunset the warm light lasts. */
    static final int GOLDEN_MINUTES = 45;

    private Sun() {}

    /**
     * The phase at {@code nowMinutes} after midnight.
     *
     * @param isDay Open-Meteo's own answer, which is what decides when the timestamps are
     *     missing or unparseable. Without it, a failed parse would leave the wallpaper in
     *     daylight all night.
     */
    static int phase(boolean isDay, int nowMinutes, int sunriseMinutes, int sunsetMinutes) {
        if (sunriseMinutes >= 0 && within(nowMinutes, sunriseMinutes)) return GOLDEN;
        if (sunsetMinutes >= 0 && within(nowMinutes, sunsetMinutes)) return GOLDEN;
        return isDay ? DAY : NIGHT;
    }

    /** True when {@code now} is inside the warm window around {@code at}. */
    private static boolean within(int now, int at) {
        int gap = Math.abs(now - at);
        // Midnight is the seam: 23:50 is ten minutes before 00:00, not 1430.
        gap = Math.min(gap, 1440 - gap);
        return gap <= GOLDEN_MINUTES;
    }

    /** Minutes after midnight from {@code 2026-12-14T07:41}, or -1 when it is not that shape. */
    static int minutes(String isoTimestamp) {
        if (isoTimestamp == null) return -1;
        int t = isoTimestamp.indexOf('T');
        // A date before the T, so "T07:41" is not mistaken for a timestamp: every value
        // Open-Meteo sends is at least YYYY-MM-DDTHH:MM.
        if (t < 8 || isoTimestamp.length() < t + 6) return -1;
        try {
            int hour = Integer.parseInt(isoTimestamp.substring(t + 1, t + 3));
            int minute = Integer.parseInt(isoTimestamp.substring(t + 4, t + 6));
            if (hour < 0 || hour > 23 || minute < 0 || minute > 59) return -1;
            return hour * 60 + minute;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** The wash to lay over the wallpaper for this phase, as ARGB; 0 means none. */
    static int wash(int phase) {
        switch (phase) {
            case GOLDEN: return 0xFFFF9A4D;   // late sun: warm and a little pink
            case NIGHT:  return 0xFF2E4C8A;   // moonlight: cool, never blue-black
            default:     return 0;
        }
    }

    /** How strong that wash is, out of 255. Low on purpose: it is a tint, not a filter. */
    static int washAlpha(int phase) {
        switch (phase) {
            case GOLDEN: return 34;
            case NIGHT:  return 26;
            default:     return 0;
        }
    }
}
