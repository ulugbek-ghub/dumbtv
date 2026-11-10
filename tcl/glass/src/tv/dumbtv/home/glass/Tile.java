package tv.dumbtv.home.glass;

import android.animation.ObjectAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.media.tv.TvInputManager;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Liquid Glass tile: a translucent rounded panel over the blurred wallpaper, a hairline edge,
 * a soft top sheen, and an Apple-style focus lift. Art only — no title underneath; the banner
 * or icon is the whole label, as on tvOS.
 */
final class Tile extends View {
    private static final float FOCUS_SCALE = 1.06f;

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
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint inner = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private boolean moving;

    Tile(Context c, Item item, String kind, CharSequence title, int cardW, int cardH,
            int accent) {
        super(c);
        this.item = item;
        this.kind = kind;
        this.title = title;
        this.cardW = cardW;
        this.cardH = cardH;
        boolean app = Catalog.APPS.equals(kind);
        radius = Ui.dp(c, 16);
        stroke = Ui.dp(c, 2.5f);
        hairline = Ui.dp(c, 1);
        accentColor = accent;
        baseFill = app ? 0x2BFFFFFF : 0x24FFFFFF;

        fill.setColor(baseFill);
        fill.setStyle(Paint.Style.FILL);

        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(hairline);
        edge.setColor(0x40FFFFFF);

        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(stroke);
        ring.setColor(accent);

        dot.setColor(0xFF34C759);

        inner.setColor(Ui.TEXT);
        inner.setTypeface(Ui.MEDIUM);
        inner.setTextAlign(Paint.Align.CENTER);
        inner.setTextSize(Ui.dp(c, app ? 14 : 17));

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
        setElevation(focused ? Ui.dp(getContext(), 12) : 0f);
        animate()
                .scaleX(focused ? FOCUS_SCALE : 1f)
                .scaleY(focused ? FOCUS_SCALE : 1f)
                .setDuration(Ui.FOCUS_MS)
                .setInterpolator(Ui.ease())
                .start();
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Drawable banner = item.banner, icon = item.icon;
        canvas.save();
        canvas.clipPath(clip);
        fill.setColor(isFocused() ? 0x3DFFFFFF : baseFill);
        canvas.drawRect(card, fill);
        if (banner != null) {
            // Not fully opaque: the blurred wallpaper stays faintly visible through the art.
            banner.setAlpha(238);
            banner.setBounds(0, 0, cardW, cardH);
            banner.draw(canvas);
        } else if (icon != null) {
            int size = cardH * 52 / 100;
            int left = (cardW - size) / 2, top = (cardH - size) / 2;
            icon.setBounds(left, top, left + size, top + size);
            icon.draw(canvas);
        } else if (!Catalog.APPS.equals(kind)) {
            float baseline = cardH / 2f - (inner.ascent() + inner.descent()) / 2;
            drawLine(canvas, inner, cardW / 2f, baseline);
        }
        canvas.drawRect(card, sheen);
        if (moving) canvas.drawColor(0x99000000);
        canvas.restore();

        if (item.state == TvInputManager.INPUT_STATE_CONNECTED) {
            float r = Ui.dp(getContext(), 3.5f);
            canvas.drawCircle(cardW - r * 3, r * 3, r, dot);
        }

        // Hairline always; brighter and thicker on focus, so tiles read as panes even at rest.
        float ew = (isFocused() ? stroke : hairline) / 2;
        edge.setStrokeWidth(isFocused() ? stroke : hairline);
        edge.setColor(isFocused() ? accentColor : 0x40FFFFFF);
        canvas.drawRoundRect(ew, ew, cardW - ew, cardH - ew,
                radius - ew, radius - ew, edge);

        if (moving) {
            ring.setPathEffect(new DashPathEffect(new float[] {stroke * 3, stroke * 2}, 0));
            canvas.drawRoundRect(ew, ew, cardW - ew, cardH - ew,
                    radius - ew, radius - ew, ring);
            drawArrows(canvas);
        }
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
}
