package tv.dumbtv.home.glass;

import android.accessibilityservice.AccessibilityService;
import android.app.ActivityOptions;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

/**
 * Fire OS keeps HOME bound to Amazon's protected launcher and handles the HOME key before any
 * accessibility filter sees it, so this service waits for Amazon's home window and replaces it.
 * TCL's Google TV firmware does the same with Google's launcher: it resolves HOME to
 * {@code launcherx} whatever the Android HOME role says, so the same wait applies.
 *
 * A plain startActivity right after a HOME press is held back by Android's five-second
 * app-switch delay. An alarm-fired PendingIntent is sent by system_server, which is exempt,
 * so {@link #home} launches through an alarm. That alarm only fires at once with
 * {@code min_futurity=0}, which install.sh sets: in the global {@code alarm_manager_constants}
 * up to Android 11, in DeviceConfig {@code alarm_manager} from Android 12.
 *
 * The stock home is covered with a plain overlay until ours has drawn, so it never shows.
 *
 * Android 11 refuses an activity start from an app with no visible window, even one sent
 * through system_server by an alarm ("Background activity start ... callingUidHasAnyVisibleWindow:
 * false"). The cover is such a window, so the launch waits until the cover has reached the
 * window manager: {@link #launchWhenCovered} fires it from the cover's first draw pass.
 *
 * Waking from standby resumes whatever was on screen without a new window event. If the last
 * window was the stock home screen, ours is brought up at once. The stock launcher's other
 * screens, such as its settings grid, are left alone, as is a wake before any window was seen.
 *
 * The service deliberately does not ask for {@code flagRequestFilterKeyEvents}. On TCL firmware
 * (Android 11 and 14 G08/G10 builds) merely binding a key-filtering accessibility service makes a
 * held Volume key step once instead of ramping, and a tap can move two steps; the ramp returns as
 * soon as key filtering is off. HOME is caught from the stock launcher's window event instead.
 */
public final class Guard extends AccessibilityService {
    /** Amazon's launcher: Options hands HOME back to it on Fire OS. */
    static final String AMAZON = "com.amazon.tv.launcher";
    /**
     * The stock homes this replaces, each with the one activity of it that is the home screen.
     * A stock launcher's other windows, such as Google TV's profile picker, are left alone.
     */
    private static final String[][] STOCK_HOMES = {
            {AMAZON, "com.amazon.tv.launcher.ui.HomeActivity_vNext"},
            {"com.google.android.apps.tv.launcherx",
                    "com.google.android.apps.tv.launcherx.home.VanillaModeHomeActivity"},
            {"com.google.android.apps.tv.launcherx",
                    "com.google.android.apps.tv.launcherx.home.HomeActivity"},
    };
    private static final long COVER_MAX_MS = 1500;
    private static final long REPEAT_MS = 1000;
    private static final long LAUNCH_FALLBACK_MS = 150;
    /**
     * How long the alarm fallback waits before firing. It must be longer than a working direct
     * start takes to reach Home.onResume (about 200 ms here), so arrived() cancels it first.
     * Arming it for "now" made it fire ~150 ms after the direct start, which launched a second
     * time and left the cover up until the extra relaunch drew.
     */
    private static final long ALARM_FALLBACK_MS = 450;

    private static volatile boolean paused;
    private static Guard running;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable uncover = this::uncover;
    private final Runnable launch = () -> home(this);
    /** A HOME press that arrived inside {@link #REPEAT_MS} of the last launch, run after it. */
    private final Runnable again = () -> {
        lastLaunch = SystemClock.uptimeMillis();
        launchWhenCovered();
    };
    private View cover;
    private long lastLaunch;
    private boolean onStockHome;
    private final BroadcastReceiver screenOn = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (!paused && onStockHome) launchWhenCovered();
        }
    };

    /** Lets Amazon's home stay on screen until the user leaves it. */
    static void pause() {
        paused = true;
        if (running != null) running.handler.removeCallbacks(running.again);
        Keeper.pause();
    }

    /**
     * Brings our home to the front as soon as the cover is visible.
     *
     * A direct start is allowed at once: the cover is a window the app owns, and TCL also
     * grants SYSTEM_ALERT_WINDOW, so the "background activity start" check passes. Waiting on
     * the alarm only ever worked while {@code alarm_manager min_futurity} was 0, and firmware
     * updates or some reboots reset it to the 5 s default, which left the stock launcher on
     * screen for seconds after HOME. The alarm is always armed as a fallback; Home.onResume
     * calls {@link #arrived} and cancels it, so a working direct launch never fires twice.
     */
    static void home(Context c) {
        Intent i = homeIntent(c);
        try {
            // No transition animation: the cover already hides the stock launcher, so the default
            // TV app transition only delays focus by ~300 ms. The alarm path uses the same.
            c.startActivity(i, ActivityOptions.makeCustomAnimation(c, 0, 0).toBundle());
        } catch (RuntimeException ignored) {
        }
        // Arm the alarm as a delayed fallback: if the direct start worked, Home resumes first
        // and arrived() cancels this before it fires, so there is no second launch. If the
        // direct start was silently refused, this still brings Home up half a second later.
        AlarmManager alarms = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        alarms.setExact(AlarmManager.ELAPSED_REALTIME,
                SystemClock.elapsedRealtime() + ALARM_FALLBACK_MS, launch(c));
    }

    /** Drops a queued launch, so it cannot pull the user back after they opened an app. */
    static void arrived(Context c) {
        AlarmManager alarms = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        alarms.cancel(launch(c));
        if (running != null) running.handler.removeCallbacks(running.again);
    }

    /** Called once our home window is on screen. */
    static void shown() {
        if (running != null) running.uncover();
    }

    /** The intent a HOME press would send, marked as a home intent so Home focuses a tile. */
    private static Intent homeIntent(Context c) {
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .setClass(c, Home.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
    }

    private static PendingIntent launch(Context c) {
        return PendingIntent.getActivity(c, 0, homeIntent(c), PendingIntent.FLAG_CANCEL_CURRENT,
                ActivityOptions.makeCustomAnimation(c, 0, 0).toBundle());
    }

    static void amazon(Context c) {
        pause();
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .setPackage(AMAZON).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(i);
        } catch (ActivityNotFoundException e) {
            paused = false;
        }
    }

    @Override
    protected void onServiceConnected() {
        running = this;
        View view = new View(this);
        view.setVisibility(View.GONE);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.OPAQUE);
        lp.windowAnimations = 0;
        ((WindowManager) getSystemService(WINDOW_SERVICE)).addView(view, lp);
        cover = view;
        // Pre-empt the stock launcher at cold boot: cover immediately and launch
        // DumbTV before the stock HOME screen can draw.
        cover();
        launchWhenCovered();
        registerReceiver(screenOn, new IntentFilter(Intent.ACTION_SCREEN_ON));
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(uncover);
        handler.removeCallbacks(launch);
        handler.removeCallbacks(again);
        try {
            unregisterReceiver(screenOn);
        } catch (IllegalArgumentException ignored) {
        }
        if (cover != null) ((WindowManager) getSystemService(WINDOW_SERVICE)).removeView(cover);
        if (running == this) running = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence pkg = e.getPackageName(), cls = e.getClassName();
        if (pkg == null) return;
        if (!stockLauncher(pkg)) {
            if ("com.android.systemui".contentEquals(pkg) || "android".contentEquals(pkg)) return;
            onStockHome = false;
            paused = false;
            if (!getPackageName().contentEquals(pkg)) arrived(this);
            return;
        }
        onStockHome = isHomeScreen(pkg, cls);
        if (paused || !onStockHome) return;
        long now = SystemClock.uptimeMillis();
        long wait = REPEAT_MS - (now - lastLaunch);
        if (wait > 0) {
            // Another HOME press can beat the last launch; dropping it would leave the stock
            // home on screen until the next press, so it is kept and run when the gap is up.
            handler.removeCallbacks(again);
            handler.postDelayed(again, wait);
            return;
        }
        lastLaunch = now;
        launchWhenCovered();
    }

    /** True for a package that has a home screen in {@link #STOCK_HOMES}. */
    private static boolean stockLauncher(CharSequence pkg) {
        for (String[] home : STOCK_HOMES) {
            if (home[0].contentEquals(pkg)) return true;
        }
        return false;
    }

    /** True when {@code pkg}/{@code cls} is one of the home screens, not another of its windows. */
    private static boolean isHomeScreen(CharSequence pkg, CharSequence cls) {
        if (cls == null) return false;
        for (String[] home : STOCK_HOMES) {
            if (home[0].contentEquals(pkg) && home[1].contentEquals(cls)) return true;
        }
        return false;
    }

    /**
     * Shows the cover, then starts the launch once that window is visible to the window manager.
     * A cover that is already on screen (a repeat within {@link #COVER_MAX_MS}) gets no new draw
     * pass, so the launch goes out at once; otherwise it waits for the first pre-draw, which runs
     * after the window's relayout. A short fallback covers a window that never draws.
     */
    private void launchWhenCovered() {
        handler.removeCallbacks(launch);
        handler.removeCallbacks(again);
        if (cover == null) {
            home(this);
            return;
        }
        boolean shown = cover.getVisibility() == View.VISIBLE;
        cover();
        if (shown) {
            home(this);
            return;
        }
        final ViewTreeObserver observer = cover.getViewTreeObserver();
        observer.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                cover.getViewTreeObserver().removeOnPreDrawListener(this);
                handler.removeCallbacks(launch);
                home(Guard.this);
                return true;
            }
        });
        handler.postDelayed(launch, LAUNCH_FALLBACK_MS);
    }

    /** The overlay window exists from service start; a GONE root keeps its surface hidden. */
    private void cover() {
        if (cover == null) return;
        cover.setBackgroundColor(Config.get(this).background());
        cover.setVisibility(View.VISIBLE);
        handler.removeCallbacks(uncover);
        handler.postDelayed(uncover, COVER_MAX_MS);
    }

    private void uncover() {
        handler.removeCallbacks(uncover);
        if (cover != null) cover.setVisibility(View.GONE);
    }

    @Override
    public void onInterrupt() {}
}
