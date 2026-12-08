package tv.dumbtv.home.glass;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.View;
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

    /**
     * A top-bar button: a bare glyph at rest, and a solid black disc under the one the remote
     * is on. The disc carries a hairline of light around its edge, because a black circle on
     * this bar is otherwise the same black as the bar and the selection would read as nothing
     * at all; on a wallpaper it is what stops the circle bleeding into a dark patch of the
     * picture. The glyph stays white in both states, which is what makes the disc read as the
     * selection rather than as a second style.
     */
    static void discStyle(View v, Context c) {
        float hair = Math.max(1f, c.getResources().getDisplayMetrics().density);

        GradientDrawable rest = new GradientDrawable();
        rest.setShape(GradientDrawable.OVAL);
        rest.setColor(0x00000000);

        GradientDrawable focused = new GradientDrawable();
        focused.setShape(GradientDrawable.OVAL);
        focused.setColor(0xFF000000);
        focused.setStroke(Math.round(hair), 0x38FFFFFF);

        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[] {android.R.attr.state_focused}, focused);
        bg.addState(new int[0], rest);
        v.setBackground(bg);
        // A freshly installed state list starts on its default state and only switches when the
        // view's state changes. A chip can already hold the focus by then — it is focusable from
        // the moment it is built — and it would sit there with no disc until the remote moved.
        // Asking for the current state now lines the two up.
        v.refreshDrawableState();
    }

    /**
     * The tint for a top-bar glyph. It is white in both states: the selection is the black
     * disc behind it, not a change of ink, so the mark looks the same picked up as put down.
     */
    static ColorStateList chipTint() {
        return ColorStateList.valueOf(0xF2FFFFFF);
    }
}
