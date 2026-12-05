package tv.dumbtv.home;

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
import android.os.Build;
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
 * Android 14 counts the cover only once the window manager has shown its surface, a frame or
 * more after that draw, so there the alarm is set {@link #SHOWN_DELAY_MS} later (issue #57).
 *
 * Going to standby, Fire OS 7 brings the stock home to the front with the screen already off.
 * The launch alarm is a wakeup alarm because Android holds back other alarms for minutes while
 * the screen is off, so ours came back up to three minutes into standby, or not before the wake.
 * Waking resumes whatever was on screen without a new window event. If the last window was the
 * stock home screen, ours is brought up at once. The stock launcher's other screens, such as
 * its settings grid, are left alone, as is a wake before any window was seen.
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
    private static final long LAUNCH_FALLBACK_MS = 150;
    private static final long SHOWN_DELAY_MS = Build.VERSION.SDK_INT >= 34 ? 300 : 0;

    private static volatile boolean paused;
    private static Guard running;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable uncover = this::uncover;
    private final Runnable launch = () -> home(this);
    private final HomeRetry homeRetry = new HomeRetry();
    private final Runnable retry = this::retryHome;
    private View cover;
    private boolean onStockHome;
    private ViewTreeObserver.OnPreDrawListener beforeDraw;
    private final BroadcastReceiver screenOn = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (!paused && onStockHome && !Home.inFront) launchWhenCovered();
        }
    };

    /** Lets the stock home stay on screen until the user leaves it. */
    static void pause() {
        paused = true;
        if (running != null) running.cancelRetry();
        Keeper.pause();
    }

    static void home(Context c) {
        home(c, 0);
    }

    private static void home(Context c, long delayMs) {
        AlarmManager alarms = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        alarms.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + delayMs,
                launch(c));
    }

    /** Drops a queued launch, so it cannot pull the user back after they opened an app. */
    static void arrived(Context c) {
        AlarmManager alarms = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        alarms.cancel(launch(c));
        if (running != null) running.cancelRetry();
        // The launcher is back in front, so a pause that was to keep the stock home on screen is
        // over. Clearing it here as well as in onAccessibilityEvent covers a rebind that happens
        // without a window change: `paused` outlived the service and left HOME dead.
        paused = false;
    }

    /** Called once our home window is on screen. */
    static void shown() {
        if (running != null) running.uncover();
    }

    private static PendingIntent launch(Context c) {
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .setClass(c, Home.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        return PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT,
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
        super.onServiceConnected();
        // Android rebinds a service that was killed, and in some builds delivers the connect
        // callback more than once. Adding a second cover put two full-screen windows over the
        // TV: the first one's uncover() hid only one of them, so the screen stayed covered until
        // the service was destroyed.
        if (cover != null) return;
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
        registerReceiver(screenOn, new IntentFilter(Intent.ACTION_SCREEN_ON));
        Filter.watch(this);
    }

    @Override
    public void onDestroy() {
        cancelRetry();
        handler.removeCallbacks(uncover);
        handler.removeCallbacks(launch);
        try {
            unregisterReceiver(screenOn);
        } catch (IllegalArgumentException ignored) {
        }
        if (cover != null) {
            if (beforeDraw != null) {
                cover.getViewTreeObserver().removeOnPreDrawListener(beforeDraw);
                beforeDraw = null;
            }
            ((WindowManager) getSystemService(WINDOW_SERVICE)).removeView(cover);
            cover = null;
        }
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
            boolean own = getPackageName().contentEquals(pkg);
            if (own && !OwnWindow.showsWhatIsInFront(cls, View.class.getName(),
                    Home.class.getName(), Home.inFront)) return;
            cancelRetry();
            onStockHome = false;
            paused = false;
            if (!own) arrived(this);
            return;
        }
        onStockHome = isHomeScreen(pkg, cls);
        if (paused || !onStockHome) {
            cancelRetry();
            return;
        }
        homeRetry.request();
        retryHome();
    }

    /** Retain a throttled HOME event: the firmware may leave the stock home on top after a burst. */
    private void retryHome() {
        handler.removeCallbacks(retry);
        if (running != this || paused || !onStockHome || Home.inFront) {
            homeRetry.cancel();
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (homeRetry.take(now)) launchWhenCovered();
        long delay = homeRetry.delay(now);
        if (delay >= 0) handler.postAtTime(retry, now + delay);
    }

    private void cancelRetry() {
        handler.removeCallbacks(retry);
        homeRetry.cancel();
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
        // One listener at a time: a second HOME press while the cover is waiting would otherwise
        // add another to the same ViewTreeObserver, and a listener left on a detached view is a
        // leak that also keeps this service alive.
        if (beforeDraw != null) {
            cover.getViewTreeObserver().removeOnPreDrawListener(beforeDraw);
            beforeDraw = null;
        }
        beforeDraw = new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (beforeDraw != this) return true;
                beforeDraw = null;
                cover.getViewTreeObserver().removeOnPreDrawListener(this);
                handler.removeCallbacks(launch);
                home(Guard.this, SHOWN_DELAY_MS);
                return true;
            }
        };
        cover.getViewTreeObserver().addOnPreDrawListener(beforeDraw);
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
