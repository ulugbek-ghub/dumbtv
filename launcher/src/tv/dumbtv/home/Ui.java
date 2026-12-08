package tv.dumbtv.home;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;

final class Ui {
    static final int TEXT = 0xFFF2F2F3;
    static final int MUTED = 0x99FFFFFF;
    static final int FAINT = 0x66FFFFFF;
    static final int SURFACE = 0xFF1C1D21;
    static final int DIALOG = android.R.style.Theme_DeviceDefault_Dialog_Alert;
    static final Typeface LIGHT = Typeface.create("sans-serif-light", Typeface.NORMAL);
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private Ui() {}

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
        GradientDrawable rest = new GradientDrawable();
        rest.setShape(GradientDrawable.OVAL);
        rest.setColor(0x00000000);

        GradientDrawable focused = new GradientDrawable();
        focused.setShape(GradientDrawable.OVAL);
        focused.setColor(0xFF000000);
        focused.setStroke(dp(c, 1), 0x38FFFFFF);

        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[] {android.R.attr.state_focused}, focused);
        bg.addState(new int[0], rest);
        v.setBackground(bg);
        // A freshly installed state list sits on its default state until the view's state
        // changes next. A chip can already hold the focus by then — it is focusable from the
        // moment it is built — and it would show no disc until the remote moved.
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
