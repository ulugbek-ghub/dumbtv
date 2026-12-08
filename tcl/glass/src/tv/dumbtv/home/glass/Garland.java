package tv.dumbtv.home.glass;

import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

import java.util.Random;

/**
 * The Christmas garland across the top of the home screen: pine boughs in a shallow swag,
 * holly, berries, glossy baubles on cords and warm fairy lights that twinkle.
 *
 * Nothing here is focusable or clickable, so the D-pad and a remote pointer pass straight
 * through to the rows underneath; the view only draws.
 *
 * The two costs are kept apart on purpose. The boughs, holly and berries never move, so they
 * are painted once into a bitmap and blitted with one call per frame. Only the bulbs and the
 * baubles are drawn live, and at 30 frames a second rather than 60, on a TV that is often short
 * of memory. The bitmaps are released when the view leaves the window.
 */
final class Garland extends View {
    /** How tall the garland is drawn. It only ever overlays the top edge. */
    static final int HEIGHT_DP = 100;
    /**
     * How far the page is pushed down while it shows, so the clock and the chips sit clear of the
     * ornaments instead of behind them. The deepest a bauble reaches is the lowest point of the
     * swag (38) + its drop (14) + cap, ball and padding (2 x 15 + 8) = 90, but 90 is the far
     * corner of the widest bauble's box, not the ink: measured on a 1080p panel, the lowest
     * painted pixel is at 87dp. Reserving 87 rather than the view's full 100 is what lets the
     * page start higher without the clock touching a bauble.
     */
    static final int CLEARANCE_DP = 87;

    /** One frame in three is skipped: a twinkle does not need 60 a second. */
    private static final long FRAME_MS = 33;
    /** Radians a second at which a bulb brightens and dims. */
    private static final float TWINKLE = 1.5f;
    /** Fixed seed: the same garland every time it is built, so a rotate costs nothing new. */
    private static final long SEED = 20251225L;

    private static final int PINE_DARK = 0xFF14301D;
    private static final int PINE_MID = 0xFF1C4026;
    private static final int PINE_LIGHT = 0xFF2A5C34;
    private static final int HOLLY = 0xFF2A6E3C;
    private static final int HOLLY_EDGE = 0xFF0B2413;
    private static final int BERRY = 0xFFC2182B;
    private static final int CAP = 0xFFCBD0D6;
    private static final int CORD = 0xFF9AA1A8;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final float density;

    /** The boughs, holly and berries, painted once for the current width. */
    private Bitmap art;
    /** The soft bloom each bulb sits in, shared by all of them. */
    private Bitmap glow;
    private Bauble[] baubles = new Bauble[0];
    /** Where the bulbs are, in device pixels, and the phase each twinkles on. */
    private float[] lightX = new float[0];
    private float[] lightY = new float[0];
    private float[] lightPhase = new float[0];
    private float lightSize;

    /** The swag: one dip every {@code bandSeg} pixels, from {@code bandBase} down to the dip. */
    private float bandSeg, bandBase, bandDip;

    private ValueAnimator animation;
    private long lastFrame;

    Garland(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        // A decoration that can take the focus, or a tap, is a decoration that traps the remote.
        setFocusable(false);
        setFocusableInTouchMode(false);
        setClickable(false);
        setLongClickable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        // Until apply() has read the setting and the date, it must not be on screen.
        setVisibility(GONE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStyle(Paint.Style.STROKE);
    }

    private float dp(float v) {
        return v * density;
    }

    /** Whether the animation is running; the lifecycle and the tests both ask. */
    boolean running() {
        return animation != null;
    }

    /** Starts the twinkle and sway; a no-op while already running or while hidden. */
    void start() {
        if (animation != null || getVisibility() != VISIBLE) return;
        lastFrame = 0;
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(4000);
        a.setRepeatCount(ValueAnimator.INFINITE);
        a.setInterpolator(new TimeInterpolator() {
            @Override
            public float getInterpolation(float input) {
                return input;
            }
        });
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animator) {
                long now = SystemClock.uptimeMillis();
                if (now - lastFrame < FRAME_MS) return;
                lastFrame = now;
                invalidate();
            }
        });
        a.start();
        animation = a;
    }

    /** Stops it and drops the animator, so a stopped garland does no work at all. */
    void stop() {
        ValueAnimator a = animation;
        animation = null;
        if (a != null) a.cancel();
    }

    /** Stops, because a view is only animated while it is on screen and wanted. */
    @Override
    protected void onVisibilityChanged(View changed, int visibility) {
        super.onVisibilityChanged(changed, visibility);
        if (visibility != VISIBLE) stop();
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        release();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (art == null || art.getWidth() != getWidth() || art.getHeight() != getHeight()) {
            build(getWidth(), getHeight());
        }
        if (art == null) return;
        canvas.drawBitmap(art, 0f, 0f, null);
        long now = SystemClock.uptimeMillis();
        if (running()) lights(canvas, now);
        ornaments(canvas, now);
    }

    /** Frees the bitmaps; they are rebuilt on the next draw. */
    private void release() {
        if (art != null) {
            art.recycle();
            art = null;
        }
        if (glow != null) {
            glow.recycle();
            glow = null;
        }
        for (Bauble b : baubles) if (b.art != null) b.art.recycle();
        baubles = new Bauble[0];
    }

    // -------------------------------------------------- baked: boughs, holly, berries, positions

    private void build(int w, int h) {
        release();
        if (w <= 0 || h <= 0) return;
        art = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(art);
        Random rnd = new Random(SEED);
        bandBase = dp(20);
        bandDip = dp(18);
        int segs = Math.max(3, Math.round(w / dp(230)));
        bandSeg = w / (float) segs;

        boughs(c, w, rnd);
        holly(c, w, rnd);
        glow = bloom(dp(9));
        baubles = hang(w, rnd);
        lights(w, rnd);
    }

    /** The curve the garland hangs along: a dip in the middle of every swag. */
    private float swagY(float x) {
        float s = (x % bandSeg) / bandSeg;
        if (s < 0) s += 1f;
        return bandBase + bandDip * (float) Math.sin(Math.PI * s);
    }

    /**
     * Feathered branch sprays along the swag, the way the reference reads: each is a spine
     * leaving the garland, with needles sprouting in pairs along it, shorter toward the tip.
     * Three layers — a dark mass, a mid mass a little offset, then bright tips — give the
     * depth that a single fuzzy band does not.
     */
    private void boughs(Canvas c, int w, Random rnd) {
        // Layer 0: the dark mass behind everything, a soft shadow under the garland.
        for (float x = -dp(20); x < w + dp(20); x += dp(10)) {
            float y = swagY(x);
            spray(c, x, y + dp(5), dp(26), along(rnd, 2.2f), 0xFF0A1C10, dp(0.9f), rnd);
        }
        // Layer 1: the body, in mixed mids and darks.
        int[] body = {PINE_DARK, PINE_MID, PINE_MID, PINE_LIGHT};
        for (float x = -dp(16); x < w + dp(16); x += dp(8)) {
            float y = swagY(x);
            spray(c, x, y, dp(20 + rnd.nextInt(10)), along(rnd, 2.8f),
                    body[rnd.nextInt(body.length)], dp(1f + rnd.nextFloat() * 0.5f), rnd);
        }
        // Layer 2: the bright tips that catch the light.
        for (float x = dp(4); x < w; x += dp(13)) {
            float y = swagY(x) - dp(1);
            spray(c, x, y, dp(12 + rnd.nextInt(7)), along(rnd, 2.4f), 0x882E6A3A, dp(0.9f), rnd);
        }
        // Layer 3: the odd upright branch reaching up to the top edge, as in the reference,
        // where the garland is not one even band but a series of sprays of different heights.
        for (float x = dp(30); x < w; x += dp(105)) {
            float cx = x + rnd.nextInt(50) - dp(25);
            float y = swagY(cx) + dp(10);
            for (int i = 0; i < 3; i++) {
                float lean = (rnd.nextFloat() - 0.5f) * 0.9f;
                spray(c, cx + i * dp(4), y, dp(16 + rnd.nextInt(14)),
                        (float) (-Math.PI / 2) + lean,
                        i == 0 ? PINE_DARK : PINE_MID, dp(1.1f), rnd);
            }
        }
    }

    /**
     * A direction lying mostly along the garland, with a little up or down. The sprays must run
     * along the band, not away from it: a spray pointing straight up is clipped by the top edge
     * and leaves a thin speckled line instead of a mass of foliage.
     */
    private static float along(Random rnd, float spread) {
        return (float) ((rnd.nextDouble() - 0.5) * spread);
    }

    /**
     * One spray: a spine from {@code x,y} in direction {@code dir}, with needles in pairs along
     * it, angled forward and shortening toward the tip.
     */
    private void spray(Canvas c, float x, float y, float len, float dir, int color,
                       float width, Random rnd) {
        stroke.setColor(color);
        stroke.setStrokeWidth(width);
        float ex = x + (float) (Math.cos(dir) * len);
        float ey = y + (float) (Math.sin(dir) * len);
        c.drawLine(x, y, ex, ey, stroke);

        int pairs = Math.max(2, Math.round(len / dp(3)));
        for (int i = 1; i <= pairs; i++) {
            float t = i / (float) (pairs + 1);
            float px = x + (float) (Math.cos(dir) * len * t);
            float py = y + (float) (Math.sin(dir) * len * t);
            // Needles are longest near the base and taper to a point.
            float need = len * 0.42f * (1f - t * 0.65f);
            for (int side = -1; side <= 1; side += 2) {
                // Each needle leaves the spine at a shallow forward angle, so the spray
                // reads as a feathered branch rather than a bottle brush.
                double a = dir + side * (0.75 + rnd.nextDouble() * 0.45);
                c.drawLine(px, py,
                        px + (float) (Math.cos(a) * need),
                        py + (float) (Math.sin(a) * need), stroke);
            }
        }
    }

    /** Glossy holly leaves with a berry cluster, spaced along the swag. */
    private void holly(Canvas c, int w, Random rnd) {
        for (float x = dp(34); x < w; x += dp(150)) {
            float cx = x + rnd.nextInt(40) - dp(20);
            float cy = swagY(cx) + dp(1);
            int leaves = 3 + rnd.nextInt(2);
            for (int i = 0; i < leaves; i++) {
                // Angles cover up-and-out and down-and-out, so the holly reads as tufts
                // around the boughs rather than a neat row.
                float ang = -150 + i * 62 + rnd.nextInt(30);
                leaf(c, cx, cy, dp(19 + rnd.nextInt(9)), ang);
            }
            berries(c, cx + dp(6), cy + dp(6), rnd);
        }
        // The odd leaf hanging alone on a stem below the garland, as the reference has.
        for (float x = dp(120); x < w; x += dp(330)) {
            float cx = x + rnd.nextInt(60) - dp(30);
            float top = swagY(cx) + dp(6);
            float len = dp(14 + rnd.nextInt(6));
            stroke.setColor(0xFF16381F);
            stroke.setStrokeWidth(dp(1.6f));
            c.drawLine(cx, top, cx + dp(2), top + len * 1.5f, stroke);
            leaf(c, cx + dp(2), top + len * 1.5f, len, 92 + rnd.nextInt(28));
        }
    }

    /**
     * One holly leaf: a lanceolate blade with two barbs a side, a midrib and a gloss. The
     * outline is walked as a width profile along the leaf's axis, so the two edges stay
     * symmetric; the barbs are inserted in that walk, which is what makes them jut out
     * instead of folding back into the blade.
     */
    private void leaf(Canvas c, float x, float y, float len, float deg) {
        // Axis fraction, and the half-width there, both as fractions of the leaf's length.
        float[][] profile = {
                {0.00f, 0.020f}, {0.08f, 0.062f}, {0.18f, 0.092f}, {0.28f, 0.108f},
                {0.38f, 0.112f}, {0.48f, 0.108f}, {0.58f, 0.098f}, {0.68f, 0.084f},
                {0.78f, 0.066f}, {0.88f, 0.044f}, {0.95f, 0.024f}, {1.00f, 0.000f}};
        // Where a barb sits: axis position, how far out, how far toward the tip.
        float[][] barbs = {{0.30f, 0.050f, 0.045f}, {0.56f, 0.042f, 0.038f}};

        Path p = new Path();
        float[] xs = new float[profile.length * 3 + 100];
        float[] ys = new float[xs.length];
        int n = 0;
        for (int i = 0; i < profile.length; i++) {
            float t = profile[i][0] * len, hw = profile[i][1] * len;
            xs[n] = t;
            ys[n++] = -hw;
            for (float[] b : barbs) {
                if (i + 1 >= profile.length) continue;
                if (t / len < b[0] && b[0] <= profile[i + 1][0]) {
                    xs[n] = b[0] * len + b[2] * len;
                    ys[n++] = -(hw + b[1] * len);
                    xs[n] = b[0] * len + b[2] * len * 1.6f;
                    ys[n++] = -hw * 0.55f;
                }
            }
        }
        // Down the upper edge, then back along the lower one.
        p.moveTo(xs[0], ys[0]);
        for (int i = 1; i < n; i++) p.lineTo(xs[i], ys[i]);
        for (int i = n - 1; i >= 0; i--) p.lineTo(xs[i], -ys[i]);
        p.close();

        int save = c.save();
        c.rotate(deg, x, y);
        c.translate(x, y);
        // A soft drop under the leaf, so overlapping leaves separate.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(HOLLY_EDGE);
        paint.setAlpha(70);
        c.save();
        c.translate(0, dp(1.5f));
        c.drawPath(p, paint);
        c.restore();
        paint.setAlpha(255);
        paint.setColor(HOLLY);
        c.drawPath(p, paint);

        stroke.setStyle(Paint.Style.STROKE);
        stroke.setColor(0x8A4E8F58);
        stroke.setStrokeWidth(dp(1.1f));
        c.drawLine(0, 0, len * 0.92f, 0, stroke);
        // The gloss: a short bright streak where a waxy leaf catches the light.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x66C2E8B8);
        box.set(len * 0.08f, -len * 0.16f, len * 0.46f, -len * 0.02f);
        c.drawOval(box, paint);
        c.restoreToCount(save);
    }

    /** A tight cluster of red berries, each with one small highlight. */
    private void berries(Canvas c, float x, float y, Random rnd) {
        int n = 4 + rnd.nextInt(4);
        for (int i = 0; i < n; i++) {
            float bx = x + rnd.nextInt(26) - dp(13);
            float by = y + rnd.nextInt(14) - dp(3);
            float r = dp(1.8f + rnd.nextFloat() * 1.1f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(BERRY);
            c.drawCircle(bx, by, r, paint);
            paint.setColor(0xAAFF8A8A);
            c.drawCircle(bx - r * 0.3f, by - r * 0.35f, r * 0.34f, paint);
        }
    }

    // ------------------------------------------------------------------- live: baubles

    private static final class Bauble {
        float x, top, amp, speed, phase;
        Bitmap art;
    }

    /** Ornaments at varied drops, mostly red with a white motif and the odd green one. */
    private Bauble[] hang(int w, Random rnd) {
        int count = Math.max(4, Math.round(w / dp(150)));
        Bauble[] list = new Bauble[count];
        float slot = w / (float) count;
        for (int i = 0; i < count; i++) {
            Bauble b = new Bauble();
            // Spread across the width with jitter, so no two neighbours line up.
            b.x = slot * (i + 0.5f) + rnd.nextInt((int) dp(40)) - dp(20);
            b.x = Math.max(dp(12), Math.min(w - dp(12), b.x));
            b.top = swagY(b.x) + dp(14);
            float r = dp(9 + rnd.nextInt(7));
            boolean green = rnd.nextInt(4) == 0;
            b.art = bauble(r, green, rnd.nextInt(4));
            b.amp = 0.9f + rnd.nextFloat() * 1.1f;
            b.speed = 0.7f + rnd.nextFloat() * 0.5f;
            b.phase = rnd.nextFloat() * 6.2832f;
            list[i] = b;
        }
        return list;
    }

    /**
     * One bauble, cap and loop included, baked at its drawn size: a ball with a radial gloss,
     * a metallic cap, and a white motif clipped inside.
     */
    private Bitmap bauble(float r, boolean green, int style) {
        float cordLen = dp(3);
        int capH = Math.round(dp(4));
        int wpx = Math.round(r * 2 + dp(4));
        int hpx = Math.round(capH + r * 2 + dp(4) + cordLen);
        Bitmap b = Bitmap.createBitmap(wpx, hpx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float cx = wpx / 2f, cy = cordLen + capH + r;

        int base = green ? 0xFF1F7A3D : 0xFFC81E2B;
        int dark = green ? 0xFF0F4A24 : 0xFF7E0D16;
        int light = green ? 0xFF5CBF7A : 0xFFFF7C7C;
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new RadialGradient(cx - r * 0.36f, cy - r * 0.40f, r * 1.7f,
                new int[] {light, base, dark, 0xFF4A060B},
                new float[] {0f, 0.42f, 0.82f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r, paint);
        paint.setShader(null);

        int save = c.save();
        Path ball = new Path();
        ball.addCircle(cx, cy, r, Path.Direction.CW);
        c.clipPath(ball);
        paint.setColor(0xF2FFFFFF);
        if (style == 0) {
            // Wrapped ribbon: two opposing diagonal bands, as the red baubles in the reference
            // have, rather than horizontal hoops.
            c.save();
            c.rotate(-34, cx, cy);
            float thick = r * 0.20f;
            c.drawRect(cx - r, cy - r * 0.34f - thick, cx + r, cy - r * 0.34f, paint);
            c.restore();
            c.save();
            c.rotate(150, cx, cy);
            c.drawRect(cx - r, cy - r * 0.10f, cx + r, cy - r * 0.10f + thick * 0.7f, paint);
            c.restore();
        } else if (style == 1) {
            snowflake(c, cx, cy, r * 0.66f);
        } else if (style == 2) {
            star(c, cx, cy - r * 0.02f, r * 0.48f);
        } else {
            float dot = r * 0.10f;
            for (int i = -2; i <= 2; i++) {
                for (int j = -1; j <= 1; j++) {
                    c.drawCircle(cx + i * r * 0.36f, cy + j * r * 0.34f, dot, paint);
                }
            }
        }
        c.restoreToCount(save);

        // Rim light and the small reflection every glossy ball has.
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(dp(1.2f));
        stroke.setColor(0x33FFFFFF);
        c.drawCircle(cx, cy, r - dp(0.8f), stroke);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x55FFFFFF);
        box.set(cx - r * 0.55f, cy - r * 0.72f, cx - r * 0.12f, cy - r * 0.40f);
        c.drawOval(box, paint);

        // Metallic cap, its darker lip, and the loop the cord passes through.
        paint.setColor(CAP);
        box.set(cx - r * 0.30f, cy - r - capH * 0.55f, cx + r * 0.30f, cy - r + capH * 0.15f);
        c.drawRoundRect(box, dp(1.5f), dp(1.5f), paint);
        paint.setColor(0xFF8A9096);
        c.drawRect(cx - r * 0.30f, cy - r - capH * 0.05f, cx + r * 0.30f, cy - r + capH * 0.15f, paint);
        stroke.setStrokeWidth(dp(1.1f));
        stroke.setColor(CORD);
        box.set(cx - dp(2.2f), cy - r - capH - dp(2.4f), cx + dp(2.2f), cy - r - capH + dp(0.4f));
        c.drawArc(box, 180, 180, false, stroke);
        return b;
    }

    private void snowflake(Canvas c, float cx, float cy, float len) {
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setColor(0xF2FFFFFF);
        stroke.setStrokeWidth(dp(1.4f));
        for (int i = 0; i < 6; i++) {
            c.save();
            c.rotate(i * 60, cx, cy);
            c.drawLine(cx, cy, cx + len, cy, stroke);
            // Two barbs near the tip.
            c.drawLine(cx + len * 0.62f, cy, cx + len * 0.80f, cy - len * 0.20f, stroke);
            c.drawLine(cx + len * 0.62f, cy, cx + len * 0.80f, cy + len * 0.20f, stroke);
            c.restore();
        }
    }

    private void star(Canvas c, float cx, float cy, float r) {
        Path p = new Path();
        for (int i = 0; i < 10; i++) {
            double a = -Math.PI / 2 + i * Math.PI / 5;
            float rr = i % 2 == 0 ? r : r * 0.44f;
            float px = cx + (float) (Math.cos(a) * rr);
            float py = cy + (float) (Math.sin(a) * rr);
            if (i == 0) p.moveTo(px, py);
            else p.lineTo(px, py);
        }
        p.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xF2FFF6D8);
        c.drawPath(p, paint);
    }

    // ---------------------------------------------------------------------- live: lights

    /** The soft warm bloom a bulb sits in: one sprite, reused at every bulb. */
    private Bitmap bloom(float r) {
        int size = Math.max(2, Math.round(r * 2));
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new RadialGradient(size / 2f, size / 2f, size / 2f,
                new int[] {0xFFFFF3C4, 0x99FFD98A, 0x33FFC65C, 0x00FFB43C},
                new float[] {0f, 0.28f, 0.62f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(size / 2f, size / 2f, size / 2f, p);
        return b;
    }

    /** Bulbs tucked along the swag, between the baubles. */
    private void lights(int w, Random rnd) {
        int n = Math.max(8, Math.round(w / dp(46)));
        lightX = new float[n];
        lightY = new float[n];
        lightPhase = new float[n];
        lightSize = dp(18);
        float step = w / (float) n;
        for (int i = 0; i < n; i++) {
            float x = step * i + step * 0.5f + rnd.nextInt(10) - dp(5);
            lightX[i] = x;
            // Slightly under the needles, as a bulb pushed into the foliage sits.
            lightY[i] = swagY(x) + dp(2 + rnd.nextInt(4));
            lightPhase[i] = rnd.nextFloat() * 6.2832f;
        }
    }

    /** Each bulb: the shared bloom at a twinkling alpha, a starburst, then a bright core. */
    private void lights(Canvas c, long now) {
        if (glow == null) return;
        float t = now / 1000f;
        float half = lightSize / 2f;
        for (int i = 0; i < lightX.length; i++) {
            float fade = 0.62f + 0.38f * (float) Math.sin(t * TWINKLE + lightPhase[i]);
            paint.setAlpha((int) (255 * fade));
            c.drawBitmap(glow, lightX[i] - half, lightY[i] - half, paint);
            paint.setAlpha(255);
            // The starburst: two crossed rays, brightest on the spikes, as the reference has.
            if (fade > 0.72f) {
                float ray = dp(9) * fade;
                stroke.setStyle(Paint.Style.STROKE);
                stroke.setStrokeWidth(dp(1.1f));
                stroke.setColor(0x88FFF6C8);
                c.drawLine(lightX[i] - ray, lightY[i], lightX[i] + ray, lightY[i], stroke);
                c.drawLine(lightX[i], lightY[i] - ray, lightX[i], lightY[i] + ray, stroke);
                float diag = ray * 0.45f;
                stroke.setStrokeWidth(dp(0.7f));
                stroke.setColor(0x44FFF6C8);
                c.drawLine(lightX[i] - diag, lightY[i] - diag,
                        lightX[i] + diag, lightY[i] + diag, stroke);
                c.drawLine(lightX[i] - diag, lightY[i] + diag,
                        lightX[i] + diag, lightY[i] - diag, stroke);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFFF8DC);
            c.drawCircle(lightX[i], lightY[i], dp(1.8f), paint);
        }
    }

    // --------------------------------------------------------------------- live: ornaments

    /** Baubles sway a degree or two from the point they hang, out of step with one another. */
    private void ornaments(Canvas c, long now) {
        float t = now / 1000f;
        for (Bauble b : baubles) {
            if (b.art == null) continue;
            float ang = b.amp * (float) Math.sin(t * b.speed + b.phase);
            float w = b.art.getWidth(), h = b.art.getHeight();
            int save = c.save();
            c.rotate(ang, b.x, b.top);
            c.drawBitmap(b.art, b.x - w / 2f, b.top, null);
            c.restoreToCount(save);
        }
    }
}
