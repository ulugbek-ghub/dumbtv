package tv.dumbtv.home.glass;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.media.tv.TvInputManager;
import android.provider.Settings;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Liquid Glass tile: a translucent rounded panel over the crisp wallpaper, a hairline edge,
 * a soft top sheen and a restrained focus lift.
 *
 * The art is the label at rest, as on tvOS. Options › App names puts the name back: always, or
 * only while the tile has the focus, which is the default and the reason a rename is visible
 * without making the row look like a list.
 *
 * An input that the TV reports as disconnected is drawn darker with its name dimmed, so an
 * HDMI with nothing behind it does not look exactly like one that works. It stays clickable:
 * the state changes as devices are switched on, and the row is rebuilt when it does.
 */
final class Tile extends View {
    private static final float FOCUS_SCALE = 1.05f;

    /** Alpha animators live apart from scale, so dimming a sibling never cuts its own motion. */
    private static final Map<View, ObjectAnimator> FADES = new WeakHashMap<>();

    final Item item;
    final String kind;
    private final CharSequence title;
    private final int cardW, cardH;
    private final float radius, stroke, hairline;
    private final int accentColor, baseFill;
    private final RectF card = new RectF();
    private final Path clip = new Path();
    private final Path arrow = new Path();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint depth = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint inner = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint name = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint band = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** "never", "always" or "focus", from Options › App names. */
    private final String labels;
    private boolean moving;
    /** 0 at rest, 1 focused; animates the fill, the accent edge and the soft glow together. */
    private float focusProgress;
    private ValueAnimator focusAnimator;

    Tile(Context c, Item item, String kind, CharSequence title, int cardW, int cardH,
            int accent, float textScale, String labels) {
        super(c);
        this.item = item;
        this.kind = kind;
        this.title = title;
        this.cardW = cardW;
        this.cardH = cardH;
        boolean app = Catalog.APPS.equals(kind);
        // Softer than a fixed radius on the short Inputs tiles, where 22 dp would read as a pill.
        radius = Math.min(Ui.dp(c, 22), cardH * 0.26f);
        stroke = Ui.dp(c, 3);
        hairline = Ui.dp(c, 1);
        accentColor = accent;
        // Icon-only apps need a darker pane: a white wash over a bright photograph hides the art.
        baseFill = app ? 0x30000000 : 0x24FFFFFF;

        fill.setColor(baseFill);
        fill.setStyle(Paint.Style.FILL);

        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(hairline);
        edge.setColor(0x42FFFFFF);

        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(stroke);
        ring.setColor(accent);

        glow.setStyle(Paint.Style.STROKE);
        glow.setStrokeWidth(Ui.dp(c, 8));

        dot.setColor(0xFF34C759);

        inner.setColor(Ui.TEXT);
        inner.setTypeface(Ui.MEDIUM);
        inner.setTextAlign(Paint.Align.CENTER);
        inner.setTextSize(Ui.dp(c, app ? 14 : 17) * textScale);
        this.labels = labels;
        name.setColor(Ui.TEXT);
        name.setTypeface(Ui.MEDIUM);
        name.setTextAlign(Paint.Align.CENTER);
        name.setTextSize(Ui.dp(c, 13) * textScale);

        setFocusable(true);
        setClickable(true);
        setLongClickable(true);
        setContentDescription(title);
    }

    void setMoving(boolean on) {
        moving = on;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(cardW, cardH);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        card.set(0, 0, cardW, cardH);
        clip.reset();
        clip.addRoundRect(card, radius, radius, Path.Direction.CW);
        // Glass reads as glass because the top catches the light and the bottom does not.
        sheen.setShader(new LinearGradient(0, 0, 0, cardH,
                0x38FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        depth.setShader(new LinearGradient(0, cardH * 0.62f, 0, cardH,
                0x00000000, 0x26000000, Shader.TileMode.CLAMP));
        // Behind a name at the bottom of the card, so white text stays readable over art that
        // runs bright at that edge. Drawn only when a name is drawn.
        band.setShader(new LinearGradient(0, cardH * 0.55f, 0, cardH,
                0x00000000, 0x9E000000, Shader.TileMode.CLAMP));
        setPivotX(cardW / 2f);
        setPivotY(cardH / 2f);
    }

    /**
     * One alpha animator per view, kept apart from the scale/dim animators so a dim step
     * never cancels the motion of the tile that is gaining focus.
     */
    static void fade(View v, float to) {
        ObjectAnimator old = FADES.remove(v);
        if (old != null) old.cancel();
        if (Math.abs(v.getAlpha() - to) < 0.01f) {
            v.setAlpha(to);
            return;
        }
        ObjectAnimator fade = ObjectAnimator.ofFloat(v, "alpha", v.getAlpha(), to);
        fade.setDuration(Ui.FOCUS_MS);
        fade.setInterpolator(Ui.ease());
        fade.start();
        FADES.put(v, fade);
    }

    @Override
    protected void onFocusChanged(boolean focused, int direction, Rect previous) {
        super.onFocusChanged(focused, direction, previous);
        animate().cancel();
        // Elevation is the shadow: it sits under the tile, so a focused card reads as lifted
        // off the wallpaper rather than just bigger.
        setElevation(focused ? Ui.dp(getContext(), 16) : 0f);
        animate()
                .scaleX(focused ? FOCUS_SCALE : 1f)
                .scaleY(focused ? FOCUS_SCALE : 1f)
                .setDuration(Ui.FOCUS_MS)
                .setInterpolator(Ui.ease())
                .start();
        animateFocus(focused ? 1f : 0f);
        invalidate();
    }

    /** Fades the fill wash, the accent edge and the glow in and out instead of popping them. */
    private void animateFocus(float to) {
        if (focusAnimator != null) focusAnimator.cancel();
        if (Math.abs(focusProgress - to) < 0.01f) {
            focusProgress = to;
            invalidate();
            return;
        }
        if (Settings.Global.getFloat(getContext().getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f) {
            focusProgress = to;
            invalidate();
            return;
        }
        focusAnimator = ValueAnimator.ofFloat(focusProgress, to);
        focusAnimator.setDuration(Ui.FOCUS_MS);
        focusAnimator.setInterpolator(Ui.ease());
        focusAnimator.addUpdateListener(a -> {
            focusProgress = (Float) a.getAnimatedValue();
            invalidate();
        });
        focusAnimator.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (focusAnimator != null) focusAnimator.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Drawable banner = item.banner, icon = item.icon;
        canvas.save();
        canvas.clipPath(clip);
        fill.setColor(baseFill);
        canvas.drawRect(card, fill);
        int wash = (int) (0x1F * focusProgress);
        if (wash > 0) {
            fill.setColor(0x00FFFFFF | (wash << 24));
            canvas.drawRect(card, fill);
        }
        if (banner != null) {
            // Not fully opaque: the wallpaper stays faintly visible through the art.
            banner.setAlpha(238);
            banner.setBounds(0, 0, cardW, cardH);
            banner.draw(canvas);
        } else if (icon != null) {
            int size = cardH * 58 / 100;
            int left = (cardW - size) / 2, top = (cardH - size) / 2;
            icon.setBounds(left, top, left + size, top + size);
            icon.draw(canvas);
        } else if (!Catalog.APPS.equals(kind)) {
            float baseline = cardH / 2f - (inner.ascent() + inner.descent()) / 2;
            drawLine(canvas, inner, cardW / 2f, baseline);
        }
        canvas.drawRect(card, sheen);
        canvas.drawRect(card, depth);
        if (isApp() && !"never".equals(labels)) {
            // "always" draws it at rest; "focus" fades it in with the focus, so the row still
            // reads as art when nobody is on it.
            float alpha = "always".equals(labels) ? 1f : focusProgress;
            if (alpha > 0.01f) {
                canvas.drawRect(card, band);
                int was = name.getAlpha();
                name.setAlpha(Math.round(255 * alpha));
                float baseline = cardH - Ui.dp(getContext(), 9);
                CharSequence s = TextUtils.ellipsize(title, name,
                        cardW - Ui.dp(getContext(), 20), TextUtils.TruncateAt.END);
                canvas.drawText(s, 0, s.length(), cardW / 2f, baseline, name);
                name.setAlpha(was);
            }
        }
        if (moving) canvas.drawColor(0x99000000);
        // An input with nothing behind it: darker pane, dimmed name. Inside the clip so the
        // rounded edge still reads as a card and the tile does not become a grey rectangle.
        if (dead()) {
            fill.setColor(0x8C000000);
            canvas.drawRect(card, fill);
        }
        canvas.restore();

        if (item.state == TvInputManager.INPUT_STATE_CONNECTED) {
            float r = Ui.dp(getContext(), 3.5f);
            canvas.drawCircle(cardW - r * 3, r * 3, r, dot);
        }

        // A soft inner halo under the edge; it grows with the focus instead of switching on.
        if (focusProgress > 0.01f) {
            float gw = glow.getStrokeWidth() / 2f;
            glow.setColor((accentColor & 0x00FFFFFF) | (((int) (0x26 * focusProgress)) << 24));
            canvas.drawRoundRect(gw, gw, cardW - gw, cardH - gw,
                    radius - gw, radius - gw, glow);
        }

        // Hairline always; brighter and thicker on focus, so tiles read as panes even at rest.
        float edgeWidth = hairline + (stroke - hairline) * focusProgress;
        float ew = edgeWidth / 2;
        edge.setStrokeWidth(edgeWidth);
        edge.setColor(mix(0x42FFFFFF, accentColor, focusProgress));
        canvas.drawRoundRect(ew, ew, cardW - ew, cardH - ew,
                radius - ew, radius - ew, edge);

        if (moving) {
            ring.setPathEffect(new DashPathEffect(new float[] {stroke * 3, stroke * 2}, 0));
            canvas.drawRoundRect(ew, ew, cardW - ew, cardH - ew,
                    radius - ew, radius - ew, ring);
            drawArrows(canvas);
        }
    }

    private boolean isApp() {
        return Catalog.APPS.equals(kind);
    }

    /**
     * True only when the TV says the input is disconnected. The unknown state is not treated as
     * dead: on this firmware a passthrough input with no session reports unknown, and greying
     * those would grey every input on a working TV.
     */
    private boolean dead() {
        return !isApp() && item.state == TvInputManager.INPUT_STATE_DISCONNECTED;
    }

    private void drawLine(Canvas canvas, TextPaint paint, float x, float baseline) {
        float room = cardW - Ui.dp(getContext(), 16);
        CharSequence s = TextUtils.ellipsize(title, paint, room, TextUtils.TruncateAt.END);
        canvas.drawText(s, 0, s.length(), x, baseline, paint);
    }

    private void drawArrows(Canvas canvas) {
        float h = cardH / 6f, w = h * 0.7f, mid = cardH / 2f, pad = h * 0.8f;
        inner.setStyle(Paint.Style.FILL);
        arrow.reset();
        arrow.moveTo(pad, mid);
        arrow.lineTo(pad + w, mid - h / 2);
        arrow.lineTo(pad + w, mid + h / 2);
        arrow.close();
        arrow.moveTo(cardW - pad, mid);
        arrow.lineTo(cardW - pad - w, mid - h / 2);
        arrow.lineTo(cardW - pad - w, mid + h / 2);
        arrow.close();
        canvas.drawPath(arrow, inner);
    }

    /** Blends two ARGB colours, including their alpha, for the animated focus edge. */
    private static int mix(int from, int to, float t) {
        int a = Math.round(Color.alpha(from) + (Color.alpha(to) - Color.alpha(from)) * t);
        int r = Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * t);
        int g = Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * t);
        int b = Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t);
        return Color.argb(a, r, g, b);
    }
}
