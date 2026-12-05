package tv.dumbtv.home.glass;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.TextView;

import java.io.File;

final class Ui {
    static final int TEXT = 0xFFF2F2F3;
    static final int MUTED = 0xB8FFFFFF;
    static final int FAINT = 0x73FFFFFF;
    static final int SURFACE = 0xFF1C1D21;
    static final int DIALOG = android.R.style.Theme_DeviceDefault_Dialog_Alert;

    /** Focus motion: long enough to feel weighted, short enough to stay responsive. */
    static final long FOCUS_MS = 260;
    /** Row glide: a single tile step takes at least this long, a long jump at most the max. */
    static final long GLIDE_MIN_MS = 180;
    static final long GLIDE_MAX_MS = 320;
    /** Unfocused tiles step back so the focused one reads as the only lit surface. */
    static final float DIM_ALPHA = 0.66f;

    static Typeface LIGHT = Typeface.create("sans-serif", Typeface.NORMAL);
    static Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private static Interpolator ease;
    private static Interpolator glide;

    private Ui() {}

    /**
     * SF Pro is Apple-licensed and cannot be redistributed inside the APK. Instead the
     * launcher looks for a font the owner supplies, at
     * /sdcard/Android/media/<package>/fonts/font-regular.ttf and font-medium.ttf.
     * Drop SF-Pro-Display-Regular.ttf / SF-Pro-Display-Medium.ttf there, restart the home
     * screen, and every text run switches. Without them the system face is used.
     *
     * If only one file is supplied and it is a variable font (macOS's SFNS.ttf is), the
     * medium weight is derived from its wght axis instead of falling back to Roboto.
     */
    static void init(Context c) {
        File regular = file(c, "font-regular.ttf");
        LIGHT = regular != null ? fromFile(regular) : Typeface.create("sans-serif", Typeface.NORMAL);
        File medium = file(c, "font-medium.ttf");
        if (medium != null) {
            MEDIUM = fromFile(medium);
        } else if (regular != null) {
            MEDIUM = vary(regular, 500);
        } else {
            MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        }
    }

    private static File file(Context c, String name) {
        try {
            File[] media = c.getExternalMediaDirs();
            if (media != null && media.length > 0 && media[0] != null) {
                File f = new File(new File(media[0], "fonts"), name);
                if (f.isFile()) return f;
            }
        } catch (RuntimeException ignored) {
            // no external media dir: fall through to the system face
        }
        return null;
    }

    private static Typeface fromFile(File f) {
        try {
            return Typeface.createFromFile(f);
        } catch (RuntimeException e) {
            return Typeface.create("sans-serif", Typeface.NORMAL);
        }
    }

    /** A named instance of a variable font. Static files ignore the setting harmlessly. */
    private static Typeface vary(File f, int weight) {
        try {
            return new Typeface.Builder(f).setFontVariationSettings("'wght' " + weight).build();
        } catch (RuntimeException e) {
            return fromFile(f);
        }
    }

    /** Apple's standard ease-out: fast departure, long soft landing. */
    static Interpolator ease() {
        if (ease == null) ease = new PathInterpolator(0.22f, 1f, 0.36f, 1f);
        return ease;
    }

    /**
     * Row glide curve: leaves at once and decelerates for the whole distance, so a
     * retargeted repeat (holding &lt; or &gt;) reads as one continuous slide instead
     * of a series of nudges.
     */
    static Interpolator glide() {
        if (glide == null) glide = new PathInterpolator(0.16f, 1f, 0.30f, 1f);
        return glide;
    }

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /** Black on light accents, white on dark ones. */
    static int ink(int color) {
        return Color.luminance(color) > 0.5f ? 0xFF000000 : 0xFFFFFFFF;
    }

    static TextView text(Context c, float sp, int color, Typeface face) {
        TextView v = new TextView(c);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        v.setTextColor(color);
        v.setTypeface(face);
        v.setIncludeFontPadding(false);
        return v;
    }

    static GradientDrawable round(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    /** Accent fill when focused, a faint fill otherwise. The hairline edge makes it glass. */
    static void focusStyle(TextView v, int accent, int idle, float radius) {
        float hair = Math.max(1f, v.getResources().getDisplayMetrics().density);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[] {android.R.attr.state_focused}, stroke(accent, 0x55FFFFFF, radius, hair));
        bg.addState(new int[0], stroke(idle, 0x33FFFFFF, radius, hair));
        v.setBackground(bg);
        v.setTextColor(new ColorStateList(
                new int[][] {{android.R.attr.state_focused}, {}},
                new int[] {ink(accent), 0xD9FFFFFF}));
    }

    /** A rounded fill with a hairline stroke: the edge is what reads as a pane of glass. */
    static GradientDrawable stroke(int fill, int line, float radius, float width) {
        GradientDrawable d = round(fill, radius);
        d.setStroke(Math.max(1, Math.round(width)), line);
        return d;
    }
}
