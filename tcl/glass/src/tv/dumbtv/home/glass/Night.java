package tv.dumbtv.home.glass;

/**
 * The night dim's clock rule, on its own so it can be tested without a TV.
 *
 * The setting is a window written the way a person says it: {@code 22-07} means "from ten at
 * night until seven in the morning". A window that crosses midnight is the normal case, not an
 * edge case, so the rule is stated as two ends and the comparison wraps.
 *
 * Nothing is cached: the hour is read on every tick, so a TV left on through 07:00 brightens by
 * itself and one left on through 22:00 dims, with no alarm and nothing to wake the device for.
 */
final class Night {
    /** Extra darkness at night, in percent, added on top of the Image dim setting. */
    static final int EXTRA_DIM = 22;
    /** The most the image dim can be pushed to, so a dark panel does not go fully black. */
    static final int MAX_DIM = 80;
    /**
     * The whole-screen veil at night, out of 255: about 15%. It is what dims the clock and the
     * tiles as well, which a background dim cannot do when Background is Black.
     */
    static final int VEIL_ALPHA = 38;

    private Night() {}

    /** True when {@code setting} (one of {@code off}, {@code 22-07}, …) covers {@code hour}. */
    static boolean on(String setting, int hour) {
        int[] window = window(setting);
        if (window == null) return false;
        int from = window[0], to = window[1];
        if (hour < 0 || hour > 23) return false;
        if (from == to) return false;
        // A window that crosses midnight is the usual case: 22-07 covers 22, 23, 0…6.
        return from < to ? hour >= from && hour < to : hour >= from || hour < to;
    }

    /** {@code {from, to}} in hours, or null for {@code off} and for anything malformed. */
    static int[] window(String setting) {
        if (setting == null) return null;
        int dash = setting.indexOf('-');
        if (dash <= 0 || dash == setting.length() - 1) return null;
        try {
            int from = Integer.parseInt(setting.substring(0, dash).trim());
            int to = Integer.parseInt(setting.substring(dash + 1).trim());
            if (from < 0 || from > 23 || to < 0 || to > 24) return null;
            return new int[] {from, to % 24};
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
