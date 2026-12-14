package tv.dumbtv.home.glass;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.View;

/**
 * The test pattern: colour bars, a grey ramp, an overscan border and a pixel grid. Hold BACK on
 * the home screen for two and a half seconds to get here, and BACK to leave.
 *
 * It exists because "the picture looks wrong" is the one thing a home screen cannot answer, and
 * the usual fix is to find a laptop and a video. Everything here is drawn with one Paint, so it
 * costs nothing when it is not open, and it is the only screen in the app that can be judged
 * without knowing what the app is supposed to look like.
 *
 * What each part is for:
 *   - colour bars: whether a channel is missing or shifted (a bar that is not the right colour,
 *     or edges that bleed into their neighbours)
 *   - grey ramp: whether dark detail is crushed or highlights clip, which is a picture-setting
 *     problem and not a source problem
 *   - the border at 5%: whether the TV is cropping the edges. If the line is not whole, the
 *     picture is being overscanned
 *   - the dot grid: a dead or stuck pixel shows as a dot that does not change with the panel
 */
public final class Pattern extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // A pattern is looked at for a minute or two; the screen going to sleep halfway through
        // would look like a fault in the panel.
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(new Sheet(this));
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
            // The press that opened this screen is usually still held, and its repeats arrive
            // here. Only a fresh press leaves, so holding BACK for three seconds opens the
            // pattern and stays on it instead of flashing it for a tenth of a second.
            if (e.getRepeatCount() > 0) return true;
            finish();
            return true;
        }
        return super.onKeyDown(code, e);
    }

    private static final class Sheet extends View {
        /** 75% bars: white, yellow, cyan, green, magenta, red, blue, black. */
        private static final int[] BARS = {
            0xFFBFBFBF, 0xFFBFBF00, 0xFF00BFBF, 0xFF00BF00, 0xFFBF00BF, 0xFFBF0000, 0xFF0000BF,
            0xFF000000,
        };
        private static final int[] RAMP = {
            0xFF000000, 0xFF1A1A1A, 0xFF333333, 0xFF4D4D4D, 0xFF666666, 0xFF808080,
            0xFF999999, 0xFFB3B3B3, 0xFFCCCCCC, 0xFFE6E6E6, 0xFFFFFFFF,
        };

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Rect rect = new Rect();
        private final String detail;

        Sheet(Context c) {
            super(c);
            text.setColor(0xFF101010);
            text.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 15,
                    getResources().getDisplayMetrics()));
            text.setTextAlign(Paint.Align.CENTER);
            detail = c.getResources().getDisplayMetrics().widthPixels + "x"
                    + c.getResources().getDisplayMetrics().heightPixels + "  ·  "
                    + c.getResources().getDisplayMetrics().densityDpi + " dpi  ·  "
                    + "Android " + Build.VERSION.RELEASE + "  ·  dumbtv home "
                    + version(c);
        }

        /** The version name from the manifest, so a screenshot says which build made it. */
        private static String version(Context c) {
            try {
                return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
            } catch (Exception e) {
                return "?";
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            int barsH = Math.round(h * 0.70f);
            // Bars.
            float barW = w / (float) BARS.length;
            for (int i = 0; i < BARS.length; i++) {
                paint.setColor(BARS[i]);
                canvas.drawRect(i * barW, 0, (i + 1) * barW + 1, barsH, paint);
            }
            // Grey ramp under them, then a strip of near-blacks: the two places a crushed or
            // clipped picture shows first.
            float stepW = w / (float) RAMP.length;
            for (int i = 0; i < RAMP.length; i++) {
                paint.setColor(RAMP[i]);
                canvas.drawRect(i * stepW, barsH, (i + 1) * stepW + 1, h, paint);
            }
            // The dark strip: 1/255 to 8/255 greys, which should each still be distinguishable.
            int stripTop = Math.round(barsH + (h - barsH) * 0.55f);
            for (int i = 0; i < 8; i++) {
                paint.setColor(Color.rgb(i, i, i));
                canvas.drawRect(i * stepW, stripTop, (i + 1) * stepW, h, paint);
            }
            // Dead-pixel grid across the bars: a dot every 16 px, faint enough to read as texture.
            paint.setColor(0x30FFFFFF);
            for (int x = 0; x < w; x += Math.max(16, w / 120)) {
                for (int y = 0; y < barsH; y += Math.max(16, h / 68)) canvas.drawPoint(x, y, paint);
            }
            // Overscan border at 5%: white with black under it, so it reads on any bar.
            int inset = Math.round(Math.min(w, h) * 0.05f);
            rect.set(inset, inset, w - inset, h - inset);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(6);
            paint.setColor(0xFF000000);
            canvas.drawRect(rect, paint);
            paint.setStrokeWidth(2);
            paint.setColor(0xFFFFFFFF);
            canvas.drawRect(rect, paint);
            // Corner marks: if a corner is cut, the picture is being overscanned.
            int arm = Math.round(Math.min(w, h) * 0.10f);
            paint.setStrokeWidth(4);
            canvas.drawLine(inset, inset, inset + arm, inset, paint);
            paint.setStyle(Paint.Style.FILL);
            // Centre cross.
            canvas.drawRect(w / 2f - 1, h / 2f - 30, w / 2f + 1, h / 2f + 30, paint);
            canvas.drawRect(w / 2f - 30, h / 2f - 1, w / 2f + 30, h / 2f + 1, paint);
            // What this screen is, in the one place the bars are near-black.
            canvas.drawText(detail, w / 2f, barsH - Math.round(h * 0.06f), text);
            text.setColor(0xB8000000);
            canvas.drawText("BACK returns to the home screen", w / 2f, h - Math.round(h * 0.04f), text);
        }
    }
}
