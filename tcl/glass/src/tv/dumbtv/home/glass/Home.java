package tv.dumbtv.home.glass;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.format.DateFormat;
import android.text.style.RelativeSizeSpan;
import android.view.FocusFinder;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public final class Home extends Activity {
    /** How long Menu is held to open Options while the child lock is on. */
    static final long UNLOCK_MS = 3000;
    /** How long BACK is held to open the test pattern. */
    static final long PATTERN_MS = 2500;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    /** The longest a cold start holds the UI thread for the app list and the first tiles. */
    private static final long FIRST_FRAME_MS = 350;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    /**
     * Where the page starts from the top edge. The clock used to start at 48dp, which with the
     * garland's clearance put it a third of the way down a 1080p screen and left the app row
     * low with a band of empty wallpaper under it. Both the starting value and padTop() read
     * this, so the two cannot drift apart.
     */
    private static final int PAGE_TOP_DP = 24;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService colorIo = Executors.newSingleThreadExecutor();
    private final List<ImageView> chips = new ArrayList<>();
    private Config cfg;
    private TvInputManager tv;
    private int applied = -1, appsGeneration;
    private boolean resumed, landed, unlockOpened;
    /** A HOME press is waiting for the drawn screen, so the first app gets the focus. */
    private boolean home;
    private FrameLayout root;
    private ImageView wall;
    private Scrim scrim;
    private View shade;
    /** The warm or cool wash the weather puts over the picture; transparent by day. */
    private View wash;
    private View tint;
    /** The night dim, above everything: it dims the screen, not just the photograph. */
    private View night;
    private TextView clock, date;
    private static final long WEATHER_UPDATE_MS = 1800_000; // 30 min
    private TextView weather;
    private double weatherTemp, weatherHigh = Double.NaN, weatherLow = Double.NaN;
    private int weatherCode = -1;
    /** Open-Meteo's own day flag and the day's sunrise and sunset, in minutes after midnight. */
    private boolean weatherDay = true;
    private int sunriseMin = -1, sunsetMin = -1;
    private int weatherPhase = -1;
    private Runnable weatherRunner;
    private Meter meter;
    /** The scrolling column of the page: the head and the app rows. */
    private LinearLayout column;
    private Row apps, inputs;
    private Map<String, Long> recent = new HashMap<>();
    private Tile moving;
    /** The app tile a trip up to Options or Settings comes back to. */
    private String lastAppId;
    /** The Christmas garland over the top edge; hidden outside the season. */
    private Garland garland;
    private int lastAppIndex = -1;
    private String wallKey;
    private String backgroundMode;
    private ValueAnimator colorAnimation;
    private int displayedColor, targetColor;
    private boolean tintWallpaper;
    /** Where BACK was pressed, so a hold opens the test pattern and a tap still goes home. */
    private long backDownAt;
    private boolean patternOpened;
    /** Text size and wallpaper movement, read on every apply: both are Options settings. */
    private float textScale = 1f;
    /** What the veil is doing now, so a tick that changes nothing touches no view. */
    private boolean nightOn;
    /** Fires while BACK is held; a tap never reaches it. */
    private final Runnable patternHold = new Runnable() {
        @Override
        public void run() {
            patternOpened = true;
            startActivity(new Intent(Home.this, Pattern.class));
        }
    };

    private final BroadcastReceiver packages = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            Uri data = i.getData();
            loadApps(data == null ? null : data.getSchemeSpecificPart());
        }
    };

    private final BroadcastReceiver time = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            tick();
        }
    };

    private final BroadcastReceiver localeChange = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            tick();
        }
    };

    private final TvInputManager.TvInputCallback inputWatch = new TvInputManager.TvInputCallback() {
        @Override
        public void onInputStateChanged(String id, int state) {
            loadInputs();
        }

        @Override
        public void onInputAdded(String id) {
            loadInputs();
        }

        @Override
        public void onInputRemoved(String id) {
            loadInputs();
        }

        @Override
        public void onInputUpdated(String id) {
            loadInputs();
        }
    };

    private final class Row {
        final String kind;
        final LinearLayout head;
        final TextView title;
        final GlideScroll scroll;
        final LinearLayout strip;
        final Grid grid;
        List<Item> all = new ArrayList<>();

        Row(String kind, String name, LinearLayout parent) {
            this.kind = kind;
            int edge = dp(60), bleed = dp(14);
            head = new LinearLayout(Home.this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.setClipChildren(false);
            head.setClipToPadding(false);
            title = Ui.text(Home.this, 11, Ui.FAINT, Ui.MEDIUM);
            title.setText(name.toUpperCase(Locale.ROOT));
            title.setLetterSpacing(0.18f);
            title.setPadding(edge, dp(22), edge, dp(2));
            strip = new LinearLayout(Home.this);
            strip.setClipChildren(false);
            strip.setClipToPadding(false);
            strip.setPadding(bleed, dp(10), bleed, dp(8));
            scroll = new GlideScroll();
            scroll.setFocusable(false);
            scroll.setHorizontalScrollBarEnabled(false);
            scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            scroll.setClipChildren(false);
            scroll.setClipToPadding(false);
            scroll.setPadding(edge - bleed, 0, edge - bleed, 0);
            scroll.addView(strip, new FrameLayout.LayoutParams(WRAP, WRAP));
            grid = new Grid(Home.this);
            grid.setPadding(edge, dp(12), edge, dp(8));
            // The label follows the centred grid, so "APPS" sits on the first column's edge
            // instead of at the raw margin.
            grid.setOnLeft(x -> title.setPadding(x, dp(22), edge, dp(2)));
            head.addView(title, new LinearLayout.LayoutParams(0, WRAP, 1f));
            parent.addView(head, new LinearLayout.LayoutParams(MATCH, WRAP));
            parent.addView(scroll, new LinearLayout.LayoutParams(MATCH, WRAP));
            parent.addView(grid, new LinearLayout.LayoutParams(MATCH, WRAP));
        }

        /** Puts a quick action at the right end of this row's title line, aligned with Settings. */
        void addAction(View action) {
            // A spacer keeps the action on the right even when the title is gone (Inputs hidden).
            LinearLayout.LayoutParams spacer = new LinearLayout.LayoutParams(0, 0, 1f);
            head.addView(new View(Home.this), spacer);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
            lp.leftMargin = dp(12);
            lp.rightMargin = dp(60);
            head.addView(action, lp);
        }

        /** The row's small caps label, sized by Options › Text size. */
        void textScale(float scale) {
            title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11 * scale);
        }

        /** Whichever container currently holds the tiles, following Options › Layout. */
        ViewGroup tiles() {
            return "grid".equals(cfg.get(Config.LAYOUT)) ? grid : strip;
        }

        void setVisible(boolean on) {
            boolean gridMode = "grid".equals(cfg.get(Config.LAYOUT));
            if (!on || gridMode) scroll.cancelGlide();
            title.setVisibility(on ? View.VISIBLE : View.GONE);
            scroll.setVisibility(on && !gridMode ? View.VISIBLE : View.GONE);
            grid.setVisibility(on && gridMode ? View.VISIBLE : View.GONE);
        }
    }

    /**
     * One view's scroll position, animated with the row glide curve. A new target
     * cancels the old animator and starts from wherever the view is now, which is
     * what keeps a held direction smooth: the repeats retarget one continuous slide
     * instead of restarting a scroll from rest.
     */
    private static final class Glide {
        private final View view;
        private ValueAnimator animator;

        Glide(View view) {
            this.view = view;
        }

        void to(int x, int y) {
            cancel();
            final int fromX = view.getScrollX(), fromY = view.getScrollY();
            if (x == fromX && y == fromY) return;
            if (Settings.Global.getFloat(view.getContext().getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f) {
                view.scrollTo(x, y);
                return;
            }
            int distance = Math.abs(x - fromX) + Math.abs(y - fromY);
            ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
            a.setDuration(Math.min(Ui.GLIDE_MAX_MS, Ui.GLIDE_MIN_MS + distance / 4L));
            a.setInterpolator(Ui.glide());
            a.addUpdateListener(animation -> {
                float t = (Float) animation.getAnimatedValue();
                view.scrollTo(Math.round(fromX + (x - fromX) * t),
                        Math.round(fromY + (y - fromY) * t));
            });
            a.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (animator == animation) animator = null;
                }
            });
            animator = a;
            a.start();
        }

        void jump(int x, int y) {
            cancel();
            view.scrollTo(x, y);
        }

        void cancel() {
            if (animator != null) {
                animator.cancel();
                animator = null;
            }
        }
    }

    /**
     * A horizontal row whose focus scroll glides. HorizontalScrollView moves focus
     * itself and then calls scrollBy() to reveal the focused child; that call is
     * immediate, so on a TV the row jumps a whole card per press. Here every reveal
     * is retargeted into the glide animator instead, and a held direction retargets
     * it again on each repeat, so the strip follows the focus continuously.
     */
    private final class GlideScroll extends HorizontalScrollView {
        private final Glide glide = new Glide(this);

        GlideScroll() {
            super(Home.this);
        }

        /** Keeps the focused tile centered, except near either end of the row. */
        @Override
        protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) {
            if (getChildCount() == 0) return 0;
            int target = Math.max(0, Math.min(maxScroll(), r.centerX() - getWidth() / 2));
            return target - getScrollX();
        }

        @Override
        public boolean requestChildRectangleOnScreen(View child, Rect rectangle, boolean immediate) {
            rectangle.offset(child.getLeft() - child.getScrollX(),
                    child.getTop() - child.getScrollY());
            int delta = computeScrollDeltaToGetChildRectOnScreen(rectangle);
            if (delta == 0) return false;
            glideBy(delta);
            return true;
        }

        /** requestChildFocus reveals the focused tile through scrollBy; glide it instead. */
        @Override
        public void scrollBy(int x, int y) {
            if (y != 0 || x == 0) {
                super.scrollBy(x, y);
                return;
            }
            glideBy(x);
        }

        /**
         * Left and right move the focus and let requestChildFocus start the glide.
         * The default arrowScroll would also start its own smoothScrollBy, and the
         * two scrollers fighting is what made a held direction stutter.
         */
        @Override
        public boolean executeKeyEvent(KeyEvent event) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                int direction = 0;
                switch (event.getKeyCode()) {
                    case KeyEvent.KEYCODE_DPAD_LEFT:
                        direction = View.FOCUS_LEFT;
                        break;
                    case KeyEvent.KEYCODE_DPAD_RIGHT:
                        direction = View.FOCUS_RIGHT;
                        break;
                    default:
                        break;
                }
                if (direction != 0) {
                    View current = findFocus();
                    if (current == this) current = null;
                    View next = FocusFinder.getInstance().findNextFocus(this, current, direction);
                    if (next != null && next != this && next.requestFocus(direction)) return true;
                    return false;
                }
            }
            return super.executeKeyEvent(event);
        }

        int maxScroll() {
            if (getChildCount() == 0) return 0;
            return Math.max(0, getChildAt(0).getWidth()
                    - (getWidth() - getPaddingLeft() - getPaddingRight()));
        }

        void glideBy(int dx) {
            glide.to(Math.max(0, Math.min(maxScroll(), getScrollX() + dx)), 0);
        }

        void jumpTo(int x) {
            glide.jump(x, 0);
        }

        void cancelGlide() {
            glide.cancel();
        }

        @Override
        protected void onDetachedFromWindow() {
            glide.cancel();
            super.onDetachedFromWindow();
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        home = isHome(getIntent());
        Ui.init(this);
        Future<List<Item>> catalog = io.submit(() -> Catalog.apps(this));
        cfg = Config.get(this);
        Future<Map<String, Long>> times = recentFor(Catalog.APPS) == null ? null
                : io.submit(() -> Recent.times(this));
        tv = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
        setContentView(build());

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(packages, f);
        Keeper.start(this);
        // Cheap and idempotent: if a force stop wiped the accessibility setting, starting the
        // app by hand is enough to give HOME back. See BootReceiver.rearm.
        BootReceiver.rearm(this);
        // One inexact alarm, six hours out: the only thing that repairs a Guard wiped while the
        // TV stayed on. It does nothing unless the setting is actually missing.
        BootReceiver.schedule(this);
        if (tv != null) tv.registerCallback(inputWatch, ui);
        firstApps(catalog, times);
        // The last reading first, so a TV that boots without a network still shows the weather
        // it had; then the fetch, which reschedules itself every 30 min.
        restoreWeather();
        weatherRunner = () -> { fetchWeather(); ui.postDelayed(weatherRunner, WEATHER_UPDATE_MS); };
        ui.post(weatherRunner);
        loadInputs();
    }

    /**
     * Waits for the app list and loads the art of the tiles that fit on screen, so the first
     * frame is complete. After a cold start that frame is what people see first: loading in the
     * background drew the Inputs row alone, focused HDMI 1 for ~0.3 s, then popped the apps and
     * their banners in.
     *
     * The wait is bounded: this runs inside onCreate, so an unbounded Future.get() held a black
     * screen for as long as the package manager took on a TV with many apps. Past
     * {@link #FIRST_FRAME_MS} the frame is drawn from what is ready and the list arrives through
     * {@link #loadApps} like any later change.
     */
    private void firstApps(Future<List<Item>> catalog, Future<Map<String, Long>> times) {
        // Waited for separately: a recents read that times out must not throw away a list that
        // has already arrived and send the first frame back to the empty hand-off.
        try {
            apps.all = catalog.get(FIRST_FRAME_MS, TimeUnit.MILLISECONDS);
        } catch (ExecutionException | TimeoutException e) {
            loadApps(null);
            return;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            loadApps(null);
            return;
        }
        if (times != null) {
            try {
                recent = times.get(FIRST_FRAME_MS, TimeUnit.MILLISECONDS);
            } catch (ExecutionException | TimeoutException e) {
                // Keep the default order for this frame; the tiles below still get their art.
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        int fit = getResources().getDisplayMetrics().widthPixels / (cardSize()[0] + dp(20)) + 1;
        for (Item it : Catalog.visible(cfg, Catalog.APPS, apps.all, recentFor(Catalog.APPS))) {
            if (fit-- <= 0) break;
            Catalog.art(getPackageManager(), it);
            it.artRequested = true;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        // Coming back from the test pattern: the BACK release that opened it went to the
        // pattern, so clearing this here stops the next tap being swallowed by mistake.
        patternOpened = false;
        ui.removeCallbacks(patternHold);
        // Not only in onCreate: an app that is alive but was force stopped before this build
        // kept the setting wiped until the next cold start. This is one setting read, and it
        // does nothing unless the Guard is actually missing. See BootReceiver.rearm.
        BootReceiver.rearm(this);
        Guard.arrived(this);
        cfg.refresh();
        cfg.visited();
        if (cfg.version() != applied) apply();
        else background();
        refreshRecent();
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(time, f);
        registerReceiver(localeChange, new IntentFilter(Intent.ACTION_LOCALE_CHANGED));
        tick();
        if (home) focusHome();
    }

    @Override
    public void onEnterAnimationComplete() {
        Guard.shown();
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(patternHold);
        resumed = false;
        if (garland != null) garland.stop();
        stopColorAnimation();
        targetColor = 0;
        unregisterReceiver(time);
        unregisterReceiver(localeChange);
        if (moving != null) stopMoving();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(weatherRunner);
        unregisterReceiver(packages);
        if (tv != null) tv.unregisterCallback(inputWatch);
        io.shutdownNow();
        colorIo.shutdownNow();
        super.onDestroy();
    }

    /**
     * Android 9 keeps a hidden window's GPU context (about 35 MB on this TV) unless memory is
     * critical. Dropping it while an app plays costs one context rebuild on the way back.
     */
    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level < TRIM_MEMORY_UI_HIDDEN || level >= TRIM_MEMORY_COMPLETE) return;
        try {
            Class<?> wmg = Class.forName("android.view.WindowManagerGlobal");
            Object global = wmg.getMethod("getInstance").invoke(null);
            wmg.getMethod("trimMemory", int.class).invoke(global, TRIM_MEMORY_COMPLETE);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // not reachable on this build: the context simply stays
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (moving != null) stopMoving();
        // A warm Home is already drawn, so the Guard's relaunch has no enter animation and
        // onEnterAnimationComplete never fires; drop the cover here so a HOME press does not
        // sit on a blank screen until the Guard's COVER_MAX_MS fallback.
        Guard.shown();
        // A warm relaunch may not run onResume (the activity was never paused), so cancel the
        // Guard's fallback alarm here as well; otherwise it fires and relaunches a second time.
        Guard.arrived(this);
        // A warm relaunch may not run onResume at all, so a settings file that was just pushed
        // would otherwise wait for the next time the viewer leaves and comes back. This is how
        // `tcl/state.sh --set` makes a change visible now rather than at some later point.
        cfg.refresh();
        if (cfg.version() != applied) apply();
        if (resumed) focusFirst();
        else if (isHome(intent)) home = true;
    }

    @Override
    public void onBackPressed() {
        focusFirst();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (moving == null) return super.dispatchKeyEvent(e);
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            switch (e.getKeyCode()) {
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    shift(-1);
                    break;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    shift(1);
                    break;
                case KeyEvent.KEYCODE_DPAD_UP:
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    // In a grid, up and down move the tile a whole line; a strip has no lines.
                    if (moving.getParent() instanceof Grid) {
                        int cols = ((Grid) moving.getParent()).columns();
                        shift(e.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP ? -cols : cols);
                    }
                    break;
                default:
                    stopMoving();
            }
        }
        return true;
    }

    @Override
    public boolean onKeyUp(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_BACK) {
            ui.removeCallbacks(patternHold);
            // The pattern is already up: this release is the one that opened it, so it must not
            // also run onBackPressed and move the focus behind it.
            if (patternOpened) {
                patternOpened = false;
                return true;
            }
        }
        return super.onKeyUp(code, e);
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        // A held BACK opens the test pattern; a tap still goes home, through onBackPressed.
        if (code == KeyEvent.KEYCODE_BACK) {
            if (e.getRepeatCount() == 0) ui.postDelayed(patternHold, PATTERN_MS);
            return super.onKeyDown(code, e);
        }
        // The remote's TV button. It only reaches this screen: Android gives the key to the app
        // in front, and taking it globally would need root.
        if (code == KeyEvent.KEYCODE_TV) {
            openLiveTv();
            return true;
        }
        // Left and right across the four round buttons. The default focus search leaves the row
        // after the first button on this set — it answers Right from Wi-Fi with a tile from the
        // app row, so Bluetooth, Options and Settings could not be reached with the D-pad.
        if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            int at = chips.indexOf(getCurrentFocus());
            if (at >= 0) {
                int step = code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1;
                for (int to = at + step; to >= 0 && to < chips.size(); to += step) {
                    if (chips.get(to).getVisibility() != View.VISIBLE) continue;
                    chips.get(to).requestFocus();
                    break;
                }
                return true;
            }
        }
        // Down from Options or Settings goes back to the tile the viewer left, not to whichever
        // tile happens to sit under the chip: focus search would pick by geometry, and a tile
        // in another column would steal the focus.
        if (code == KeyEvent.KEYCODE_DPAD_DOWN && chips.contains(getCurrentFocus())
                && restoreAppFocus()) {
            return true;
        }
        if (code == KeyEvent.KEYCODE_MENU && locked()) {
            // Repeats keep arriving while the button is held; the first one past the hold opens it.
            if (e.getRepeatCount() == 0) {
                unlockOpened = false;
            } else if (!unlockOpened && e.getEventTime() - e.getDownTime() >= UNLOCK_MS) {
                unlockOpened = true;
                startActivity(new Intent(this, Options.class));
            }
            return true;
        }
        if (code == KeyEvent.KEYCODE_MENU) {
            View f = getCurrentFocus();
            if (f instanceof Tile) menu((Tile) f);
            else startActivity(new Intent(this, Options.class));
            return true;
        }
        return super.onKeyDown(code, e);
    }

    /**
     * The scroll position for a focused rect {@code r}: the earliest of the top, the apps row or
     * the inputs row that still shows the row holding {@code r} whole.
     */
    private int rowTarget(ScrollView page, Rect r) {
        View content = page.getChildAt(0);
        List<int[]> rows = rowBlocks(content);
        int[] at = null;
        for (int[] b : rows) {
            if (r.centerY() >= b[0]) at = b;
        }
        if (at == null) return 0;
        int range = Math.max(0, content.getHeight() - page.getHeight());
        return Math.max(0, Math.min(range, stopFor(at, rows, page.getHeight())));
    }

    /**
     * Title top and strip bottom of each visible row, in {@code content}'s coordinates. In grid
     * mode every line of tiles is its own block (the first one starting at the row title), so
     * a grid taller than the screen still scrolls a whole line at a time.
     */
    private List<int[]> rowBlocks(View content) {
        List<int[]> rows = new ArrayList<>();
        for (Row row : new Row[] {apps}) {
            if (row.scroll.getVisibility() == View.VISIBLE) {
                rows.add(new int[] {topIn(row.title, content), topIn(row.scroll, content) + row.scroll.getHeight()});
            } else if (row.grid.getVisibility() == View.VISIBLE) {
                int gridTop = topIn(row.grid, content), lastTop = Integer.MIN_VALUE;
                for (int i = 0; i < row.grid.getChildCount(); i++) {
                    View t = row.grid.getChildAt(i);
                    if (t.getTop() == lastTop) continue;
                    int start = lastTop == Integer.MIN_VALUE ? topIn(row.title, content) : gridTop + t.getTop() - dp(12);
                    lastTop = t.getTop();
                    rows.add(new int[] {start, gridTop + t.getBottom() + dp(8)});
                }
            }
        }
        return rows;
    }

    /** The earliest of the top or a row title that shows the whole of {@code at}. */
    private static int stopFor(int[] at, List<int[]> rows, int height) {
        if (height >= at[1]) return 0;
        for (int[] b : rows) {
            if (b[0] <= at[0] && b[0] + height >= at[1]) return b[0];
        }
        return at[0];
    }

    /**
     * When the page is taller than the screen, pads its bottom just enough that every row's stop
     * is reachable. Otherwise the last stop is clamped and the clock above it shows half cut.
     */
    private void fitBottom(ScrollView page) {
        View content = page.getChildAt(0);
        if (content == null || page.getHeight() == 0) return;
        int base = dp(32), height = page.getHeight();
        int natural = content.getHeight() - content.getPaddingBottom() + base;
        int want = base;
        if (natural > height) {
            int last = 0;
            List<int[]> rows = rowBlocks(content);
            for (int[] b : rows) last = Math.max(last, stopFor(b, rows, height));
            want = base + Math.max(0, last + height - natural);
        }
        if (content.getPaddingBottom() != want) {
            content.setPadding(content.getPaddingLeft(), content.getPaddingTop(), content.getPaddingRight(), want);
        }
    }

    /** {@code v}'s top edge in {@code content}'s coordinates. */
    private static int topIn(View v, View content) {
        int y = 0;
        while (v != null && v != content) {
            y += v.getTop();
            v = (View) v.getParent();
        }
        return y;
    }

    /** A hard clipping viewport: unclipped grid rows must not paint over the pinned bar. */
    private View clip(View child) {
        FrameLayout box = new FrameLayout(this);
        box.setClipChildren(true);
        box.setClipToPadding(true);
        box.addView(child, new FrameLayout.LayoutParams(MATCH, MATCH));
        return box;
    }

    private View build() {
        root = new FrameLayout(this);
        wall = new ImageView(this);
        wall.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(wall, new FrameLayout.LayoutParams(MATCH, MATCH));
        // Scrims, not a flat dim: the top goes dark so the clock reads against a bright sky,
        // the bottom goes darker still so the pinned bar sits in shadow, and the left edge
        // darkens just enough for the row titles. The middle keeps the photograph's colour,
        // which is what a plain dim destroys.
        scrim = new Scrim(this);
        root.addView(scrim, new FrameLayout.LayoutParams(MATCH, MATCH));
        shade = new View(this);
        root.addView(shade, new FrameLayout.LayoutParams(MATCH, MATCH));
        // The weather's light sits over the dim and under the tiles, so a warm evening does not
        // wash out the text. One solid colour, changed at most once a minute.
        wash = new View(this);
        root.addView(wash, new FrameLayout.LayoutParams(MATCH, MATCH));
        tint = new View(this);
        root.addView(tint, new FrameLayout.LayoutParams(MATCH, MATCH));

        ScrollView scroll = new ScrollView(this) {
            private final Glide glide = new Glide(this);

            /** Scrolls in whole rows: the focused row shows complete, and a row starts at the top edge. */
            @Override
            protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) {
                return rowTarget(this, r) - getScrollY();
            }

            /** Focus reveals the row through scrollBy; glide the whole-row step instead. */
            @Override
            public void scrollBy(int x, int y) {
                if (x != 0 || y == 0 || getChildCount() == 0) {
                    super.scrollBy(x, y);
                    return;
                }
                int range = Math.max(0, getChildAt(0).getHeight()
                        - (getHeight() - getPaddingTop() - getPaddingBottom()));
                glide.to(0, Math.max(0, Math.min(range, getScrollY() + y)));
            }

            @Override
            protected void onDetachedFromWindow() {
                glide.cancel();
                super.onDetachedFromWindow();
            }

            @Override
            protected void onLayout(boolean changed, int l, int t, int r, int b) {
                super.onLayout(changed, l, t, r, b);
                fitBottom(this);
            }

            /**
             * Up and down only move the focus; scrolling follows it. Left to ScrollView, a press
             * with nothing focusable that way scrolls half a screen and leaves rows cut.
             */
            @Override
            public boolean executeKeyEvent(KeyEvent e) {
                switch (e.getKeyCode()) {
                    case KeyEvent.KEYCODE_DPAD_UP:
                    case KeyEvent.KEYCODE_DPAD_DOWN:
                    case KeyEvent.KEYCODE_PAGE_UP:
                    case KeyEvent.KEYCODE_PAGE_DOWN:
                    case KeyEvent.KEYCODE_SPACE:
                        return false;
                    default:
                        return super.executeKeyEvent(e);
                }
            }
        };
        scroll.setFocusable(false);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        // Must clip: the pinned Inputs bar sits below, and unclipped grid rows painted over it.
        scroll.setClipChildren(true);
        scroll.setClipToPadding(true);

        // The apps column scrolls inside the page; the Inputs row is pinned below it.
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setClipChildren(false);
        page.setClipToPadding(false);
        page.addView(clip(scroll), new LinearLayout.LayoutParams(MATCH, 0, 1f));

        column = new LinearLayout(this) {
            @Override
            public View focusSearch(View focused, int direction) {
                if (direction == View.FOCUS_DOWN && chips.contains(focused)) {
                    View below = nearest(apps.tiles(), focused);
                    if (below != null) return below;
                }
                return super.focusSearch(focused, direction);
            }
        };
        column.setOrientation(LinearLayout.VERTICAL);
        column.setClipChildren(false);
        column.setClipToPadding(false);
        column.setPadding(0, dp(PAGE_TOP_DP), 0, dp(28));
        scroll.addView(column, new FrameLayout.LayoutParams(MATCH, WRAP));

        LinearLayout head = new LinearLayout(this);
        head.setClipChildren(false);
        head.setClipToPadding(false);
        head.setGravity(Gravity.TOP);
        head.setPadding(dp(60), 0, dp(60), dp(14));
        LinearLayout when = new LinearLayout(this);
        when.setOrientation(LinearLayout.VERTICAL);
        clock = Ui.text(this, 58, Ui.TEXT, Ui.MEDIUM);
        clock.setLetterSpacing(-0.03f);
        date = Ui.text(this, 17, Ui.MUTED, Ui.MEDIUM);
        date.setLetterSpacing(0.014f);
        date.setPadding(dp(2), dp(10), 0, 0);
        when.addView(clock);
        when.addView(date);
        weather = Ui.text(this, 15, Ui.TEXT, Ui.MEDIUM);
        weather.setPadding(dp(2), dp(8), 0, 0);
        weather.setLetterSpacing(0.012f);
        weather.setVisibility(View.GONE);
        when.addView(weather);
        meter = new Meter(this);
        meter.setVisibility(View.GONE);
        LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(WRAP, WRAP);
        under.topMargin = dp(14);
        under.leftMargin = dp(2);
        when.addView(meter, under);
        head.addView(when, new LinearLayout.LayoutParams(0, WRAP, 1f));
        // Order, left to right: connections first, then the two menus. The two that reach the
        // TV's own settings sit together, and Options reads as "more" next to the gear rather
        // than as a second settings mark.
        head.addView(chip("Wi-Fi", R.drawable.chip_wifi,
                v -> openTvSettings(Settings.ACTION_WIFI_SETTINGS)));
        head.addView(chip("Bluetooth", R.drawable.chip_bluetooth,
                v -> openBluetooth()));
        head.addView(chip("Options", R.drawable.chip_options,
                v -> startActivity(new Intent(this, Options.class))));
        head.addView(chip("Settings", R.drawable.chip_settings, v -> openSettings()));
        column.addView(head, new LinearLayout.LayoutParams(MATCH, WRAP));

        apps = new Row(Catalog.APPS, "Ilovalar", column);

        // Pinned Inputs bar: a glass strip across the bottom of the screen, gradient from
        // transparent at the top edge to dark at the bottom, with a subtle top highlight line.
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setClipChildren(false);
        bar.setClipToPadding(false);
        GradientDrawable barBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {0x00000000, 0x8C000000});
        barBg.setShape(GradientDrawable.RECTANGLE);
        bar.setBackground(barBg);
        View barTop = new View(this);
        barTop.setBackgroundColor(0x24FFFFFF);
        bar.addView(barTop, new LinearLayout.LayoutParams(MATCH, dp(1)));
        bar.setPadding(0, dp(4), 0, dp(12));
        inputs = new Row(Catalog.INPUTS, "Inputs", bar);
        page.addView(bar, new LinearLayout.LayoutParams(MATCH, WRAP));

        root.addView(page, new FrameLayout.LayoutParams(MATCH, MATCH));

        // The garland is the last child, so it paints over the page, and it never takes the
        // focus: the remote must keep moving through the tiles with it up.
        garland = new Garland(this);
        root.addView(garland, new FrameLayout.LayoutParams(MATCH, dp(Garland.HEIGHT_DP)));
        // Last child, so it dims the garland and the tiles as well as the picture: a night dim
        // that left the white text at full brightness would not be dimming the screen.
        night = new View(this);
        night.setBackgroundColor(Color.TRANSPARENT);
        root.addView(night, new FrameLayout.LayoutParams(MATCH, MATCH));
        return root;
    }

    /**
     * The child of {@code strip} horizontally closest to {@code from}, restricted to its top
     * visual row so a wrapped grid does not match a tile several rows further down.
     */
    private static View nearest(ViewGroup strip, View from) {
        int n = strip.getChildCount();
        if (n == 0) return null;
        int[] at = new int[2];
        from.getLocationOnScreen(at);
        int x = at[0] + from.getWidth() / 2;
        int[] ys = new int[n];
        int topY = Integer.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            strip.getChildAt(i).getLocationOnScreen(at);
            ys[i] = at[1];
            topY = Math.min(topY, at[1]);
        }
        View best = null;
        int bestGap = Integer.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            if (ys[i] != topY) continue;
            View c = strip.getChildAt(i);
            c.getLocationOnScreen(at);
            int gap = Math.abs(at[0] + c.getWidth() / 2 - x);
            if (gap < bestGap) {
                bestGap = gap;
                best = c;
            }
        }
        return best;
    }

    private boolean locked() {
        return "on".equals(cfg.get(Config.LOCK));
    }

    /**
     * One top-bar button: a round, icon-only mark. The label lives in the content description,
     * which is what a screen reader announces, because the circle is too small to hold text.
     */
    private ImageView chip(String label, int icon, View.OnClickListener click) {
        // An ImageView, not a TextView with a compound drawable. On this TV a text view with no
        // text never laid its compound drawable out, so the button took the focus and stayed
        // blank; an ImageView is the right view for a mark with no label anyway.
        ImageView v = new ImageView(this);
        v.setScaleType(ImageView.ScaleType.CENTER);
        v.setImageResource(icon);
        v.setImageTintList(Ui.chipTint());
        v.setContentDescription(label);
        // A round button: 24dp glyph in a 48dp circle, so the focused disc hugs the mark with
        // just enough air that it never looks clipped.
        v.setPadding(dp(12), dp(12), dp(12), dp(12));
        v.setFocusable(true);
        v.setClickable(true);
        v.setDefaultFocusHighlightEnabled(false);
        v.setOnClickListener(click);
        v.setOnFocusChangeListener((view, has) -> {
            // The disc itself is instant — focus has to be readable the moment the remote
            // moves. Only the lift eases, and it starts from the current scale so a fast D-pad
            // re-triggers smoothly instead of snapping back first.
            view.animate().scaleX(has ? 1.06f : 1f).scaleY(has ? 1.06f : 1f)
                    .setDuration(has ? 150 : 210).setInterpolator(Ui.ease()).start();
            if (has) focusBackground(null);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(48), dp(48));
        lp.leftMargin = dp(6);
        lp.topMargin = dp(2);
        v.setLayoutParams(lp);
        chips.add(v);
        return v;
    }

    /**
     * Shows the garland only when the setting and the date agree, and runs the animation only
     * while the screen is actually up. Called from apply() and from every tick, so a TV left
     * on across midnight on 10 January puts it away by itself.
     */
    private void showGarland() {
        if (garland == null) return;
        boolean show = Season.shows(cfg.get(Config.GARLAND));
        if ((garland.getVisibility() == View.VISIBLE) != show) {
            garland.setVisibility(show ? View.VISIBLE : View.GONE);
            padTop();
        }
        if (show && resumed) garland.start();
        else garland.stop();
    }

    private boolean garlandShown() {
        return garland != null && garland.getVisibility() == View.VISIBLE;
    }

    /**
     * The page's top padding, plus the garland's clearance while it shows. Kept in one place
     * so the head and the rows never drift out from under the decoration.
     */
    private void padTop() {
        if (column == null) return;
        int top = dp(PAGE_TOP_DP) + (garlandShown() ? dp(Garland.CLEARANCE_DP) : 0);
        if (column.getPaddingTop() != top) {
            column.setPadding(0, top, 0, column.getPaddingBottom());
        }
    }

    /** 1, 1.18 or 1.4 from Options › Text size. Applies to text, never to the tile sizes. */
    private float textScale() {
        switch (cfg.get(Config.TEXT)) {
            case "large": return 1.18f;
            case "xlarge": return 1.4f;
            default: return 1f;
        }
    }

    /**
     * Sizes every text run from one place. The clock is the one that matters: at Extra large it
     * is legible from the far end of a room, which is what the setting is for. The rows re-render
     * separately because their tiles carry their own paint.
     */
    private void applyText() {
        clock.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 58 * textScale);
        date.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 17 * textScale);
        weather.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15 * textScale);
        apps.textScale(textScale);
        inputs.textScale(textScale);
    }

    /**
     * Darkens the whole screen inside the evening window, and clears it again in the morning.
     * It runs on every tick, so it only touches the view when the answer changed: setting a
     * background allocates a drawable, and this screen is open for hours.
     */
    private void applyNight() {
        if (night == null) return;
        boolean on = Night.on(cfg.get(Config.NIGHT),
                Calendar.getInstance().get(Calendar.HOUR_OF_DAY));
        if (on == nightOn && night.getBackground() != null) return;
        nightOn = on;
        night.setBackgroundColor(on
                ? Color.argb(Night.VEIL_ALPHA, 0, 0, 0) : Color.TRANSPARENT);
    }

    /**
     * A hair of parallax on the wallpaper, following the focus. The picture is scaled up a
     * little first, so the offset can never show an edge. Off unless Options › Wallpaper
     * movement is on, and skipped when the system animations are off.
     */
    private void applyWobble() {
        if (wall == null) return;
        boolean on = "on".equals(cfg.get(Config.WOBBLE));
        float scale = on ? 1.03f : 1f;
        if (wall.getScaleX() == scale && wall.getScaleY() == scale) return;
        wall.setScaleX(scale);
        wall.setScaleY(scale);
        if (!on) {
            wall.setTranslationX(0);
            wall.setTranslationY(0);
        }
    }

    private void wobbleTo(View focused) {
        if (wall == null || !"on".equals(cfg.get(Config.WOBBLE)) || focused == null) return;
        if (Settings.Global.getFloat(getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f) return;
        int[] at = new int[2];
        focused.getLocationOnScreen(at);
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
        if (screenW <= 0 || screenH <= 0) return;
        // The picture moves against the focus, which is what reads as depth: the tiles are in
        // front, so they travel further than the photograph behind them.
        float dx = -((at[0] + focused.getWidth() / 2f) / screenW - 0.5f) * dp(10);
        float dy = -((at[1] + focused.getHeight() / 2f) / screenH - 0.5f) * dp(6);
        wall.animate().translationX(dx).translationY(dy)
                .setDuration(600).setInterpolator(Ui.ease()).start();
    }

    private void apply() {
        applied = cfg.version();
        int accent = cfg.accent();
        textScale = textScale();
        applyText();
        applyNight();
        applyWobble();
        for (ImageView c : chips) {
            Ui.discStyle(c, this);
            c.setVisibility(locked() ? View.GONE : View.VISIBLE);
        }
        meter.setVisibility("on".equals(cfg.get(Config.MEMORY)) ? View.VISIBLE : View.GONE);
        meter.setAccent(accent);
        showGarland();
        render(apps);
        render(inputs);
        background();
        tick();
        // A change to Weather or its coordinates should show at once, not on the next 30-min tick.
        if (weatherRunner != null) {
            ui.removeCallbacks(weatherRunner);
            ui.post(weatherRunner);
        }
    }

    /** Rebuilds the app list, keeping loaded art for every package except {@code changed}. */
    private void loadApps(String changed) {
        int generation = ++appsGeneration;
        io.execute(() -> {
            List<Item> list = Catalog.apps(this);
            ui.post(() -> {
                if (generation != appsGeneration || isDestroyed()) return;
                for (Item fresh : list) {
                    for (Item old : apps.all) {
                        if (old.id.equals(fresh.id) && !old.id.equals(changed) && old.artRequested) {
                            fresh.banner = old.banner;
                            fresh.icon = old.icon;
                            fresh.artRequested = true;
                            fresh.backgroundColor = old.backgroundColor;
                        }
                    }
                }
                apps.all = list;
                render(apps);
            });
        });
    }

    private void loadInputs() {
        inputs.all = Catalog.inputs(this, tv);
        render(inputs);
    }

    /** The last-used times to sort {@code kind} by, or null when it keeps the user's order. */
    private Map<String, Long> recentFor(String kind) {
        return Catalog.APPS.equals(kind) && "recent".equals(cfg.get(Config.ORDER)) ? recent : null;
    }

    /** With App order › Recently used, re-sorts the apps row on the way back home. */
    private void refreshRecent() {
        if (recentFor(Catalog.APPS) == null) return;
        io.execute(() -> {
            Map<String, Long> times = Recent.times(this);
            ui.post(() -> {
                if (isDestroyed() || recentFor(Catalog.APPS) == null) return;
                List<Item> before = Catalog.visible(cfg, Catalog.APPS, apps.all, recent);
                recent = times;
                if (!before.equals(Catalog.visible(cfg, Catalog.APPS, apps.all, recent))) render(apps);
            });
        });
    }

    /**
     * One focused surface per screen: every tile except the focused one steps back to
     * {@link Ui#DIM_ALPHA}, across both the app grid and the pinned Inputs bar. With the focus
     * on Options or Settings nothing is dimmed, so the grid comes back to full strength.
     * The same pass applies the depth offsets, so dimming and movement stay in one frame.
     */
    private void syncDim() {
        ui.post(() -> {
            List<View> tiles = new ArrayList<>();
            View focused = null;
            for (Row row : new Row[] {apps, inputs}) {
                ViewGroup group = row.tiles();
                for (int i = 0; i < group.getChildCount(); i++) {
                    View v = group.getChildAt(i);
                    tiles.add(v);
                    if (v.isFocused()) focused = v;
                }
            }
            for (View v : tiles) {
                Tile.fade(v, v == focused || focused == null ? 1f : Ui.DIM_ALPHA);
            }
        });
    }

    private void render(Row row) {
        if (moving != null && moving.kind.equals(row.kind)) stopMoving();
        View focused = getCurrentFocus();
        String keep = focused instanceof Tile && ((Tile) focused).kind.equals(row.kind)
                ? ((Tile) focused).item.id : null;
        boolean gridMode = "grid".equals(cfg.get(Config.LAYOUT));
        ViewGroup target = gridMode ? row.grid : row.strip;
        row.strip.removeAllViews();
        row.grid.removeAllViews();

        boolean enabled = !Catalog.INPUTS.equals(row.kind) || "on".equals(cfg.get(Config.INPUTS));
        List<Item> shown = enabled ? Catalog.visible(cfg, row.kind, row.all, recentFor(row.kind))
                : new ArrayList<>();
        int[] size = cardSize();
        int w = size[0], h = Catalog.APPS.equals(row.kind) ? size[1] : Math.round(size[1] * 0.62f);
        // The Inputs row spans the app grid exactly. Three inputs under four columns of apps
        // otherwise look left-shifted, with an empty column on the right.
        if (gridMode && Catalog.INPUTS.equals(row.kind) && !shown.isEmpty()) {
            int edge = dp(60), gap = dp(20);
            int avail = Math.max(0, getResources().getDisplayMetrics().widthPixels - edge * 2);
            int cols = Math.max(1, (avail + gap) / (w + gap));
            if (shown.size() <= cols) {
                int rowWidth = cols * w + (cols - 1) * gap;
                w = Math.max(1, (rowWidth - (shown.size() - 1) * gap) / shown.size());
            }
        }
        int accent = cfg.accent();
        int index = 0, restore = -1;
        for (Item it : shown) {
            Tile t = new Tile(this, it, row.kind, Catalog.label(cfg, it), w, h, accent,
                    textScale, cfg.get(Config.LABELS));
            t.setOnClickListener(v -> open((Tile) v));
            t.setOnFocusChangeListener((v, has) -> {
                if (has) {
                    focusBackground(((Tile) v).item);
                    wobbleTo(v);
                    if (Catalog.APPS.equals(row.kind)) remember((Tile) v);
                }
                syncDim();
            });
            t.setOnLongClickListener(v -> {
                if (!locked()) menu((Tile) v);
                return true;
            });
            if (gridMode) {
                target.addView(t, new ViewGroup.LayoutParams(WRAP, WRAP));
            } else {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
                lp.rightMargin = dp(20);
                target.addView(t, lp);
            }
            if (it.id.equals(keep)) restore = index;
            index++;
            if (Catalog.APPS.equals(row.kind) && !it.artRequested) loadArt(it);
        }
        row.setVisible(!shown.isEmpty());
        if (home) {
            // A HOME press wins over the restored tile: the first app is the point of it.
            focusFirst();
        } else if (restore >= 0) {
            target.getChildAt(restore).requestFocus();
        } else if (keep != null && target.getChildCount() > 0) {
            target.getChildAt(0).requestFocus();
        } else if (getCurrentFocus() == null || !landed) {
            focusFirst();
        }
    }

    private void loadArt(Item it) {
        it.artRequested = true;
        io.execute(() -> {
            Catalog.art(getPackageManager(), it);
            ui.post(() -> {
                ViewGroup tiles = apps.tiles();
                for (int i = 0; i < tiles.getChildCount(); i++) tiles.getChildAt(i).invalidate();
                if (focusedItem() == it) focusBackground(it);
            });
        });
    }

    private Item focusedItem() {
        View focused = getCurrentFocus();
        return focused instanceof Tile ? ((Tile) focused).item : null;
    }

    private void focusBackground(Item it) {
        String mode = cfg.get(Config.BACKGROUND);
        if (!resumed || !"adaptive".equals(mode) && !"adaptive-tint".equals(mode)) return;
        if ("adaptive-tint".equals(mode) && !tintWallpaper) return;
        if (it != null && it.info != null && it.backgroundColor == 0 && !it.colorRequested
                && (it.banner != null || it.icon != null)) {
            it.colorRequested = true;
            colorIo.execute(() -> {
                int color = FocusColor.from(it.banner != null ? it.banner : it.icon);
                ui.post(() -> {
                    it.backgroundColor = color;
                    if (focusedItem() == it) focusBackground(it);
                });
            });
        }
        int color = it == null || it.backgroundColor == 0 ? FocusColor.FALLBACK : it.backgroundColor;
        if ("adaptive-tint".equals(mode)) color = FocusColor.tint(color);
        if (color == targetColor) return;
        targetColor = color;
        stopColorAnimation();
        if (Settings.Global.getFloat(getContentResolver(), "animator_duration_scale", 1f) == 0f) {
            setAdaptiveColor(color);
            return;
        }
        colorAnimation = ValueAnimator.ofArgb(displayedColor, color);
        colorAnimation.setDuration(250);
        colorAnimation.addUpdateListener(a -> setAdaptiveColor((Integer) a.getAnimatedValue()));
        colorAnimation.start();
    }

    private void setAdaptiveColor(int color) {
        displayedColor = color;
        if ("adaptive-tint".equals(backgroundMode)) tint.setBackgroundColor(color);
        else root.setBackgroundColor(color);
    }

    private void stopColorAnimation() {
        if (colorAnimation != null) {
            colorAnimation.cancel();
            colorAnimation = null;
        }
    }

    private int[] cardSize() {
        switch (cfg.get(Config.TILES)) {
            case "small":
                return new int[] {dp(152), dp(86)};
            case "large":
                return new int[] {dp(232), dp(131)};
            case "xlarge":
                return new int[] {dp(268), dp(151)};
            default:
                return new int[] {dp(190), dp(107)};
        }
    }

    /** Keeps the app tile the focus should come back to after a trip to the top bar. */
    private void remember(Tile t) {
        lastAppId = t.item.id;
        lastAppIndex = apps.tiles().indexOfChild(t);
    }

    /**
     * Focus search from a chip would land on the tile nearest that chip's column. The viewer
     * expects the tile they left, so it is found by package id; the index is only a fallback
     * for when the app list changed and that package is no longer on screen.
     */
    private boolean restoreAppFocus() {
        ViewGroup tiles = apps.tiles();
        if (tiles.getVisibility() != View.VISIBLE || tiles.getChildCount() == 0) return false;
        View target = null;
        if (lastAppId != null) {
            for (int i = 0; i < tiles.getChildCount(); i++) {
                View v = tiles.getChildAt(i);
                if (v instanceof Tile && lastAppId.equals(((Tile) v).item.id)) {
                    target = v;
                    break;
                }
            }
        }
        if (target == null && lastAppIndex >= 0 && lastAppIndex < tiles.getChildCount()) {
            target = tiles.getChildAt(lastAppIndex);
        }
        return target != null && target.requestFocus();
    }

    private void focusFirst() {
        apps.scroll.jumpTo(0);
        inputs.scroll.jumpTo(0);
        View first = apps.tiles().getChildAt(0);
        if (first == null) first = inputs.tiles().getChildAt(0);
        landed = apps.tiles().getChildCount() > 0;
        // The chips are GONE under the child lock: focusing one left nothing focused, so the
        // first key press did nothing until the focus moved on its own.
        if (first == null) {
            for (ImageView chip : chips) {
                if (chip.getVisibility() == View.VISIBLE) {
                    first = chip;
                    break;
                }
            }
        }
        if (first != null) first.requestFocus();
    }

    /** True for the intent a HOME press and the Guard's takeover arrive with. */
    private static boolean isHome(Intent i) {
        return i != null && Intent.ACTION_MAIN.equals(i.getAction())
                && i.hasCategory(Intent.CATEGORY_HOME);
    }

    /**
     * Puts the focus on the first app once the screen has been drawn. onResume runs before the
     * window is attached and the tiles are measured, so a request there is lost on a cold start;
     * a render that lands later has {@link #home} to go by instead.
     */
    private void focusHome() {
        root.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                root.getViewTreeObserver().removeOnPreDrawListener(this);
                home = false;
                if (resumed) focusFirst();
                return true;
            }
        });
    }

    private void tick() {
        String mode = cfg.get(Config.CLOCK);
        boolean h24 = "24h".equals(mode) || "auto".equals(mode) && DateFormat.is24HourFormat(this);
        Date now = new Date();
        if (h24) {
            clock.setText(DateFormat.format("HH:mm", now));
        } else {
            SpannableString half = new SpannableString(" " + DateFormat.format("a", now));
            half.setSpan(new RelativeSizeSpan(0.36f), 0, half.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            clock.setText(DateFormat.format("h:mm", now));
            clock.append(half);
        }
        Locale locale = Locale.getDefault();
        CharSequence raw = DateFormat.format(
                DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), now);
        date.setText(capitalize(raw, locale));
        if (meter.getVisibility() == View.VISIBLE) {
            meter.update((android.app.ActivityManager) getSystemService(Context.ACTIVITY_SERVICE));
        }
        // The date decides whether the garland is up, and it can change while the screen
        // stays on; so can the clock. Both are cheap and only act on a change.
        showGarland();
        // hourly and time-of-day rotations change while the screen stays open; a no-op otherwise
        background();
        // 22:00 arrives while the TV is on, and so does sunset. Both are a stored value that is
        // only written when it differs, so this costs one comparison a minute.
        applyNight();
        applyWeatherLight();
    }

    /** Capitalises the first letter of each word in {@code text}, respecting {@code locale}. */
    private static CharSequence capitalize(CharSequence text, Locale locale) {
        if (text == null || text.length() == 0) return text;
        StringBuilder sb = new StringBuilder(text.length());
        boolean nextUpper = true;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c) || c == ',' || c == '.' || c == '-' || c == '/' || c == '(' || c == ')') {
                nextUpper = true;
                sb.append(c);
            } else if (nextUpper) {
                sb.append(Character.toUpperCase(c));
                nextUpper = false;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** Fetches weather from Open-Meteo in a background thread and updates the UI. */
    private void fetchWeather() {
        final String url = weatherUrl();
        if (url == null) {
            ui.post(() -> weather.setVisibility(View.GONE));
            return;
        }
        io.execute(() -> {
            try {
                java.net.HttpURLConnection conn =
                        (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                java.io.BufferedReader rd = new java.io.BufferedReader(
                        new java.io.InputStreamReader(conn.getInputStream()));
                StringBuilder response = new StringBuilder();
                String line;
                while ((line = rd.readLine()) != null) response.append(line);
                rd.close();
                conn.disconnect();
                org.json.JSONObject body = new org.json.JSONObject(response.toString());
                org.json.JSONObject current = body.getJSONObject("current");
                double temp = current.getDouble("temperature_2m");
                int code = current.getInt("weather_code");
                // is_day is what decides the tint when the timestamps are missing; it is
                // optional in the response, so an old server keeps working.
                boolean day = current.optInt("is_day", 1) == 1;
                double high = Double.NaN, low = Double.NaN;
                int sunrise = -1, sunset = -1;
                org.json.JSONObject daily = body.optJSONObject("daily");
                if (daily != null) {
                    high = first(daily.optJSONArray("temperature_2m_max"));
                    low = first(daily.optJSONArray("temperature_2m_min"));
                    sunrise = Sun.minutes(firstText(daily.optJSONArray("sunrise")));
                    sunset = Sun.minutes(firstText(daily.optJSONArray("sunset")));
                }
                final double h = high, l = low;
                final int rise = sunrise, set = sunset;
                ui.post(() -> updateWeather(temp, code, day, h, l, rise, set));
            } catch (Exception e) {
                // Network or parse error – keep the last reading, or the cached one from the
                // last time the TV had a network; on a first run with neither, show nothing.
                if (weatherCode < 0) ui.post(() -> weather.setVisibility(View.GONE));
            }
        });
    }

    /** The first number of a one-element daily array, or NaN when it is absent. */
    private static double first(org.json.JSONArray a) {
        return a == null || a.length() == 0 || a.isNull(0) ? Double.NaN : a.optDouble(0);
    }

    private static String firstText(org.json.JSONArray a) {
        return a == null || a.length() == 0 || a.isNull(0) ? null : a.optString(0, null);
    }

    /**
     * The Open-Meteo URL for the household's coordinates, or null when weather is off or the
     * location is unset. The coordinates live in the settings file ({@code weather.lat} and
     * {@code weather.lon}), so no location is compiled into the app.
     */
    private String weatherUrl() {
        if (!"on".equals(cfg.get(Config.WEATHER))) return null;
        String lat = cfg.get("weather.lat", ""), lon = cfg.get("weather.lon", "");
        if (lat.isEmpty() || lon.isEmpty()) return null;
        return "https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon
                + "&current=temperature_2m,weather_code,is_day"
                + "&daily=sunrise,sunset,temperature_2m_max,temperature_2m_min"
                + "&timezone=auto&temperature_unit=celsius";
    }

    private static final String[][] WEATHER_MAP = {
        // {weather code range end (exclusive), emoji, description in Uzbek}
        {"1",  "☀️",  "Ochiq"},
        {"2",  "🌤️",  "Asosan ochiq"},
        {"3",  "⛅",  "Qisman bulutli"},
        {"4",  "☁️",  "Bulutli"},
        {"49", "🌫️",  "Tuman"},
        {"56", "🌦️",  "Mayda yomg'ir"},
        {"66", "🌧️",  "Yomg'ir"},
        {"78", "❄️",  "Qor"},
        {"83", "🌧️",  "Yomg'ir"},
        {"95", "🌦️",  "Yomg'ir"},
        {"100","⛈️",  "Momaqaldiroq"},
    };
    private static int weatherCodeToIndex(int code) {
        for (int i = 0; i < WEATHER_MAP.length; i++) {
            if (code < Integer.parseInt(WEATHER_MAP[i][0])) return i;
        }
        return 0;
    }

    private void updateWeather(double temp, int code, boolean day, double high, double low,
            int sunrise, int sunset) {
        weatherTemp = temp;
        weatherCode = code;
        weatherDay = day;
        weatherHigh = high;
        weatherLow = low;
        sunriseMin = sunrise;
        sunsetMin = sunset;
        showWeather();
        saveWeather();
        applyWeatherLight();
        // Reschedule the next update
        ui.removeCallbacks(weatherRunner);
        if (weatherRunner != null) ui.postDelayed(weatherRunner, WEATHER_UPDATE_MS);
    }

    /** One line: what it is now, what it is called, and the day's range when it is known. */
    private void showWeather() {
        if (weatherCode < 0) {
            weather.setVisibility(View.GONE);
            return;
        }
        int idx = weatherCodeToIndex(weatherCode);
        StringBuilder line = new StringBuilder();
        line.append(WEATHER_MAP[idx][1]).append("  ").append(Math.round(weatherTemp)).append("°  ")
                .append(WEATHER_MAP[idx][2]);
        if (!Double.isNaN(weatherHigh) && !Double.isNaN(weatherLow)) {
            line.append(" · ").append(Math.round(weatherLow)).append("° / ")
                    .append(Math.round(weatherHigh)).append('°');
        }
        weather.setVisibility(View.VISIBLE);
        weather.setText(line);
    }

    /**
     * The reading survives a reboot. A TV that comes on before its Wi-Fi does used to show an
     * empty line for however long the fetch took, or for ever on a network that never answers;
     * now the last successful reading is on screen from the first frame.
     */
    private void saveWeather() {
        cfg.setWeatherCache("1;" + weatherTemp + ";" + weatherCode + ";" + (weatherDay ? "1" : "0")
                + ";" + weatherHigh + ";" + weatherLow + ";" + sunriseMin + ";" + sunsetMin);
    }

    private void restoreWeather() {
        String line = cfg.weatherCache();
        if (line.isEmpty()) return;
        String[] f = line.split(";");
        if (f.length < 8) return;
        try {
            weatherTemp = Double.parseDouble(f[1]);
            weatherCode = Integer.parseInt(f[2]);
            weatherDay = "1".equals(f[3]);
            weatherHigh = Double.parseDouble(f[4]);
            weatherLow = Double.parseDouble(f[5]);
            sunriseMin = Integer.parseInt(f[6]);
            sunsetMin = Integer.parseInt(f[7]);
        } catch (NumberFormatException e) {
            return;
        }
        showWeather();
        applyWeatherLight();
    }

    /**
     * The light on the wallpaper: warm around sunrise and sunset, cool at night, nothing by day.
     * Read from the same weather call, so it costs no extra network and no extra timer.
     */
    private void applyWeatherLight() {
        if (wash == null) return;
        int phase = weatherPhase();
        if (phase == weatherPhase) return;
        weatherPhase = phase;
        int color = Sun.wash(phase), alpha = Sun.washAlpha(phase);
        wash.setBackgroundColor(alpha == 0 ? Color.TRANSPARENT
                : (color & 0x00FFFFFF) | (alpha << 24));
    }

    private int weatherPhase() {
        if (!"on".equals(cfg.get(Config.WEATHER))) return Sun.DAY;
        // Without a reading there is no sunrise to go by; the clock alone still gives day and
        // night, which is the useful half of it.
        if (sunriseMin < 0 && sunsetMin < 0 && weatherCode < 0) {
            int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
            return h >= 7 && h < 19 ? Sun.DAY : Sun.NIGHT;
        }
        Calendar now = Calendar.getInstance();
        int minutes = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        return Sun.phase(weatherDay, minutes, sunriseMin, sunsetMin);
    }

    private void background() {
        String mode = cfg.get(Config.BACKGROUND);
        boolean image = "image".equals(mode) || "adaptive-tint".equals(mode);
        File file = image ? cfg.wallpaper() : null;
        // Nothing pushed yet: the picture shipped inside the APK is the default, so the home
        // screen looks finished on a fresh install instead of showing a black field.
        boolean bundled = "image".equals(mode) && file == null;
        tintWallpaper = "adaptive-tint".equals(mode) && file != null;
        if ("adaptive".equals(mode)) {
            if (!mode.equals(backgroundMode)) {
                stopColorAnimation();
                targetColor = 0;
                root.setBackgroundColor(FocusColor.FALLBACK);
                displayedColor = FocusColor.FALLBACK;
                tint.setBackgroundColor(Color.TRANSPARENT);
            }
            backgroundMode = mode;
            focusBackground(focusedItem());
        } else if ("adaptive-tint".equals(mode)) {
            root.setBackgroundColor(file == null ? cfg.background() : Color.BLACK);
            if (!mode.equals(backgroundMode) || file == null) {
                stopColorAnimation();
                targetColor = 0;
                tint.setBackgroundColor(Color.TRANSPARENT);
                displayedColor = Color.TRANSPARENT;
            }
            backgroundMode = mode;
            if (tintWallpaper) focusBackground(focusedItem());
        } else {
            stopColorAnimation();
            targetColor = 0;
            backgroundMode = mode;
            tint.setBackgroundColor(Color.TRANSPARENT);
            root.setBackgroundColor(cfg.background());
        }
        int dim = Integer.parseInt(cfg.get(Config.DIM));
        // The evening window pushes the picture darker rather than a separate dim, so the
        // setting the owner chose is the floor and night is a step below it.
        if (Night.on(cfg.get(Config.NIGHT), Calendar.getInstance().get(Calendar.HOUR_OF_DAY))) {
            dim = Math.min(Night.MAX_DIM, dim + Night.EXTRA_DIM);
        }
        boolean picture = file != null || bundled;
        shade.setBackgroundColor(picture ? Color.argb(dim * 255 / 100, 0, 0, 0) : Color.TRANSPARENT);
        scrim.setVisibility(picture ? View.VISIBLE : View.GONE);
        final String key = file != null ? file.getPath() + ":" + file.lastModified()
                : bundled ? "bundled" : null;
        if (key == null ? wallKey == null : key.equals(wallKey)) return;
        wallKey = key;
        if (key == null) {
            wall.setImageDrawable(null);
            return;
        }
        final File from = file;
        io.execute(() -> {
            int w = getResources().getDisplayMetrics().widthPixels;
            int h = getResources().getDisplayMetrics().heightPixels;
            Bitmap b = from != null ? decode(from, w, h) : bundled(w, h);
            ui.post(() -> {
                if (key.equals(wallKey)) wall.setImageBitmap(b);
            });
        });
    }

    /**
     * The 3840x2160 wallpaper shipped in the APK. It is decoded at the screen's own resolution:
     * 4K stays 4K on a 4K panel, and a 1080p TV decodes half-size instead of carrying a 33 MB
     * bitmap it cannot show. The glass comes from the tile fill, not from blurring the picture.
     */
    private Bitmap bundled(int w, int h) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeResource(getResources(), R.drawable.wallpaper, o);
        o.inSampleSize = 1;
        while (o.outWidth / (o.inSampleSize * 2) >= w && o.outHeight / (o.inSampleSize * 2) >= h) {
            o.inSampleSize *= 2;
        }
        o.inJustDecodeBounds = false;
        return BitmapFactory.decodeResource(getResources(), R.drawable.wallpaper, o);
    }

    private static Bitmap decode(File f, int w, int h) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        o.inSampleSize = 1;
        while (o.outWidth / (o.inSampleSize * 2) >= w && o.outHeight / (o.inSampleSize * 2) >= h) {
            o.inSampleSize *= 2;
        }
        o.inJustDecodeBounds = false;
        return BitmapFactory.decodeFile(f.getPath(), o);
    }

    /**
     * TCL's own live TV screen, on the input it last used — the tuner, once channels are
     * scanned. Its shell answers a dedicated action; the component covers a build that does
     * not export it.
     */
    private void openLiveTv() {
        Intent live = new Intent("tcl.sys.intent.action.TV");
        if (live.resolveActivity(getPackageManager()) == null) {
            live = new Intent().setComponent(
                    new ComponentName("com.tcl.tv", "com.tcl.player.TVActivity"));
        }
        launch(live, null);
    }

    /**
     * Fire OS answers the generic settings action with a stub that reopens Amazon's home, which
     * Guard then replaces with ours. The TV settings entry point opens the real settings screen.
     */
    private void openSettings() {
        Intent tvSettings = new Intent(Intent.ACTION_MAIN)
                .addCategory("android.intent.category.LEANBACK_SETTINGS");
        boolean found = tvSettings.resolveActivity(getPackageManager()) != null;
        launch(found ? tvSettings : new Intent(Settings.ACTION_SETTINGS), null);
    }

    /**
     * The TV's Bluetooth page. Google TV and TCL builds answer the accessories screen instead of
     * the generic Bluetooth action — on this TCL set BLUETOOTH_SETTINGS has no handler at all, so
     * the button used to fall through to the settings front page. The accessories screen is the
     * one that lists the paired remote, the Bluetooth switch and Add accessory.
     */
    private void openBluetooth() {
        for (String action : new String[] {
                Settings.ACTION_BLUETOOTH_SETTINGS,
                "com.android.tv.settings.ACCESSORIES_CONNECTED_DEVICES" }) {
            Intent section = new Intent(action);
            if (section.resolveActivity(getPackageManager()) != null) {
                launch(section, null);
                return;
            }
        }
        openSettings();
    }

    /**
     * Opens one section of the TV's own settings, which is where the network and Bluetooth
     * screens live. If the TV has no standalone screen for it, the main settings page opens
     * instead, so the button never does nothing.
     */
    private void openTvSettings(String action) {
        Intent section = new Intent(action);
        if (section.resolveActivity(getPackageManager()) == null) {
            openSettings();
            return;
        }
        launch(section, null);
    }

    private void open(Tile t) {
        if (Catalog.APPS.equals(t.kind)) {
            launch(new Intent(t.item.intent), t.item.id);
            return;
        }
        Intent own = Input.intent(this, cfg, t.item, Catalog.label(cfg, t.item));
        // The built-in screen goes on top of this one in the same task, so BACK returns here and
        // the HOME takeover's singleTask relaunch clears it. NEW_TASK | RESET_TASK_IF_NEEDED on an
        // activity of the task that is already in front only brings that task forward and starts
        // nothing (ActivityStarter.complyActivityFlags), so it is started plainly.
        if (own != null) startActivity(own);
        else launch(new Intent(t.item.intent), null);
    }

    private void launch(Intent i, String pkg) {
        if (Guard.AMAZON.equals(pkg)) Guard.pause();
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
            if (pkg != null) Recent.opened(this, pkg);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, "Could not open that", Toast.LENGTH_SHORT).show();
        }
    }

    private void menu(Tile t) {
        boolean app = Catalog.APPS.equals(t.kind);
        String[] actions = app
                ? new String[] {"Move", "Rename", "Hide", "App info"}
                : new String[] {"Move", "Rename", "Hide"};
        new AlertDialog.Builder(this, Ui.DIALOG)
                .setTitle(Catalog.label(cfg, t.item))
                .setItems(actions, (d, which) -> {
                    switch (which) {
                        case 0:
                            if (t.getParent() == null) break;
                            if (Catalog.pinned(cfg, t.item)) {
                                Toast.makeText(this, "This tile is pinned. Remove it from "
                                        + "apps.pinned to move it.", Toast.LENGTH_LONG).show();
                                break;
                            }
                            if (app && recentFor(t.kind) != null) {
                                Toast.makeText(this, "App order is Recently used. Pick Your order "
                                        + "in Options to move tiles.", Toast.LENGTH_LONG).show();
                                break;
                            }
                            moving = t;
                            t.setMoving(true);
                            break;
                        case 1:
                            rename(t);
                            break;
                        case 2:
                            if (Catalog.pinned(cfg, t.item)) {
                                Toast.makeText(this, "This tile is pinned. Remove it from "
                                        + "apps.pinned to hide it.", Toast.LENGTH_LONG).show();
                                break;
                            }
                            Catalog.setShown(cfg, t.kind, t.item, false);
                            render(app ? apps : inputs);
                            Toast.makeText(this, "Hidden. Bring it back from Options.", Toast.LENGTH_SHORT).show();
                            break;
                        default:
                            launch(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", t.item.id, null)), null);
                    }
                })
                .show();
    }

    private void rename(Tile t) {
        EditText field = new EditText(this);
        field.setSingleLine();
        field.setText(Catalog.label(cfg, t.item));
        field.setSelectAllOnFocus(true);
        FrameLayout box = new FrameLayout(this);
        box.setPadding(dp(24), dp(8), dp(24), 0);
        box.addView(field);
        String key = "name." + t.item.id;
        AlertDialog d = new AlertDialog.Builder(this, Ui.DIALOG)
                .setTitle("Rename")
                .setView(box)
                .setPositiveButton("Save", (dialog, w) -> {
                    String name = field.getText().toString().trim();
                    cfg.set(key, name.equals(t.item.label.toString()) ? null : name);
                    apply();
                })
                .setNeutralButton("Original", (dialog, w) -> {
                    cfg.set(key, null);
                    apply();
                })
                .setNegativeButton("Cancel", null)
                .create();
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.show();
    }

    private void shift(int by) {
        ViewGroup strip = (ViewGroup) moving.getParent();
        int from = strip.indexOfChild(moving), to = from + by;
        if (to < 0 || to >= strip.getChildCount()) return;
        ViewGroup.LayoutParams lp = moving.getLayoutParams();
        strip.removeViewAt(from);
        strip.addView(moving, to, lp);
        moving.requestFocus();
    }

    private void stopMoving() {
        Tile t = moving;
        moving = null;
        t.setMoving(false);
        ViewGroup strip = (ViewGroup) t.getParent();
        if (strip == null) return;
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < strip.getChildCount(); i++) ids.add(((Tile) strip.getChildAt(i)).item.id);
        Catalog.saveOrder(cfg, t.kind, ids);
        applied = cfg.version();
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    /**
     * The scrim over the wallpaper: three gradients in one view. The top darkens so the clock
     * reads against a bright sky, the bottom darkens further so the pinned bar sits in shadow,
     * and the left edge darkens just enough for the row titles. The middle keeps the picture's
     * colour, which is what a single flat dim destroys. One view, three shaders: no overdraw
     * chain and no per-frame work.
     */
    private static final class Scrim extends View {
        private final Paint top = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bottom = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint side = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean sized;

        Scrim(Context c) {
            super(c);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            super.onSizeChanged(w, h, oldW, oldH);
            if (w <= 0 || h <= 0) return;
            top.setShader(new LinearGradient(0, 0, 0, h * 0.44f,
                    0xD9000000, 0x00000000, Shader.TileMode.CLAMP));
            bottom.setShader(new LinearGradient(0, h * 0.48f, 0, h,
                    0x00000000, 0xE6000000, Shader.TileMode.CLAMP));
            side.setShader(new LinearGradient(0, 0, w * 0.50f, 0,
                    0x66000000, 0x00000000, Shader.TileMode.CLAMP));
            sized = true;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (!sized) return;
            canvas.drawRect(0, 0, getWidth(), getHeight(), top);
            canvas.drawRect(0, 0, getWidth(), getHeight(), bottom);
            canvas.drawRect(0, 0, getWidth(), getHeight(), side);
        }
    }
}
