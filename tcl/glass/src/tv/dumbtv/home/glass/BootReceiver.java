package tv.dumbtv.home.glass;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

/**
 * Puts the home keeper back after a reboot or an update, and re-arms the HOME takeover when the
 * accessibility setting has been wiped.
 *
 * On this firmware the Guard is the only thing that puts dumbtv home in front of Google's
 * launcher: the package manager still resolves HOME to {@code launcherx} whatever the HOME role
 * says. `adb shell am force-stop tv.dumbtv.home.glass` — or a force stop from Settings — clears
 * {@code enabled_accessibility_services} to null, so HOME falls back to the stock launcher and
 * stays there, because the app that would have to fix it is stopped. It was, twice, and both
 * times it looked like "dumbtv home lost every fix".
 *
 * The repair is one setting, written back only when it is wrong. Writing it needs
 * WRITE_SECURE_SETTINGS, a development permission that `pm grant` can give a sideloaded app;
 * install.sh grants it on every run. Without the grant this does nothing and says nothing —
 * HOME still works, it just cannot heal by itself.
 */
public final class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        rearm(context);
        Keeper.start(context);
    }

    /**
     * Makes sure the Guard is the bound accessibility service and that accessibility is on.
     *
     * Other enabled services are kept: an owner may have turned something else on, and this is
     * not the place to overrule that. Only this package's own stale entries are replaced.
     *
     * @return true when the settings already matched or were written; false when the permission
     *     is missing, so callers can stay quiet about it.
     */
    static boolean rearm(Context context) {
        String self = context.getPackageName();
        String guard = self + "/" + self + ".Guard";
        try {
            boolean wantsOn = Settings.Secure.getInt(context.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_ENABLED, 0) != 1;
            String current = Settings.Secure.getString(context.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            String next = withGuard(current, self, guard);
            if (next.equals(current) && !wantsOn) return true;

            // Write the service list first: turning accessibility on with an empty list is the
            // state that leaves the TV with no service at all.
            Settings.Secure.putString(context.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, next);
            if (wantsOn) {
                Settings.Secure.putInt(context.getContentResolver(),
                        Settings.Secure.ACCESSIBILITY_ENABLED, 1);
            }
            return true;
        } catch (SecurityException e) {
            // No WRITE_SECURE_SETTINGS: expected when the installer has not run yet.
            return false;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** {@code current} with every entry of this package dropped and the Guard appended. */
    private static String withGuard(String current, String self, String guard) {
        StringBuilder out = new StringBuilder();
        if (current != null) {
            for (String entry : current.split(":")) {
                String name = entry.trim();
                if (name.isEmpty() || name.equals(guard) || name.startsWith(self + "/")) continue;
                if (out.length() > 0) out.append(':');
                out.append(name);
            }
        }
        if (out.length() > 0) out.append(':');
        return out.append(guard).toString();
    }
}
