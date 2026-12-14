package tv.dumbtv.home.glass;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;

/**
 * Puts the home keeper back after a reboot or an update, re-arms the HOME takeover when the
 * accessibility setting has been wiped, and keeps a slow watch on both.
 *
 * On this firmware the Guard is the only thing that puts dumbtv home in front of Google's
 * launcher: the package manager still resolves HOME to {@code launcherx} whatever the HOME role
 * says. `adb shell am force-stop tv.dumbtv.home.glass` — or a force stop from Settings — clears
 * {@code enabled_accessibility_services} to null, so HOME falls back to the stock launcher and
 * stays there, because the app that would have to fix it is stopped. It was, twice, and both
 * times it looked like "dumbtv home lost every fix".
 *
 * There are three repairs, at increasing cost, and between them they mean nobody has to plug a
 * laptop in:
 *   1. on this process starting, from {@link Home#onCreate} and {@link Home#onResume}
 *   2. on every boot and every update, from the BOOT_COMPLETED and MY_PACKAGE_REPLACED filters
 *   3. every six hours, from an inexact alarm, for the case where the process died but the TV
 *      was not restarted. It only does anything when the Guard is actually missing, so it cannot
 *      steal the screen from something that is playing.
 *
 * Writing the setting needs WRITE_SECURE_SETTINGS, a development permission that `pm grant` can
 * give a sideloaded app; install.sh grants it on every run. Without the grant this does nothing
 * and says nothing — HOME still works, it just cannot heal by itself.
 */
public final class BootReceiver extends BroadcastReceiver {
    /** The six-hourly check. Only this receiver sends it. */
    static final String ACTION_CHECK = "tv.dumbtv.home.glass.CHECK";
    private static final long CHECK_MS = 6L * 60 * 60 * 1000;
    private static final int ALARM_ID = 2;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (ACTION_CHECK.equals(intent.getAction())) {
            check(context);
            return;
        }
        rearm(context);
        Keeper.start(context);
        schedule(context);
    }

    /** The app's own guard, without writing anything: is the service in the enabled list? */
    static boolean guardListed(Context context) {
        String guard = context.getPackageName() + "/" + context.getPackageName() + ".Guard";
        try {
            String current = Settings.Secure.getString(context.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (current == null) return false;
            for (String entry : current.split(":")) {
                if (entry.trim().equals(guard)) return true;
            }
            return false;
        } catch (RuntimeException e) {
            // Cannot read it: treat it as fine rather than start the home screen for no reason.
            return true;
        }
    }

    /**
     * The six-hourly pass. Nothing happens unless the Guard is missing, and if writing it back
     * worked the home screen is brought up once so the service binds again: an accessibility
     * service is bound when the app runs, and after a wipe nothing may start it.
     */
    static void check(Context context) {
        if (guardListed(context)) return;
        if (rearm(context) && guardListed(context)) Guard.home(context);
    }

    /** Asks for one check every six hours. Inexact on purpose: it must not wake the TV. */
    static void schedule(Context context) {
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        PendingIntent check = pending(context);
        try {
            alarms.setInexactRepeating(AlarmManager.ELAPSED_REALTIME,
                    SystemClock.elapsedRealtime() + CHECK_MS, CHECK_MS, check);
        } catch (RuntimeException ignored) {
            // An alarm this app cannot set is not a reason to fail a start.
        }
    }

    private static PendingIntent pending(Context context) {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(context, ALARM_ID,
                new Intent(context, BootReceiver.class).setAction(ACTION_CHECK), flags);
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
