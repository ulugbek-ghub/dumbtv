package tv.dumbtv.home.glass;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/**
 * Lays out same-size tiles in as many columns as fit the available width, wrapping to a new
 * row instead of scrolling sideways. Used in place of the horizontal strip when Options >
 * Layout is "grid"; column count follows the tile size setting, not a fixed number, so Small,
 * Medium and Large each pack a different number of columns into the same screen width.
 *
 * The outer vertical ScrollView does all the scrolling; this view only ever grows as tall as
 * its rows need.
 */
final class Grid extends ViewGroup {
    private final int hGap, vGap;
    private Left onLeft;

    /** Told the x where the first column starts, so a section label can sit on the same line. */
    interface Left {
        void at(int x);
    }

    Grid(Context c) {
        super(c);
        setClipChildren(false);
        setClipToPadding(false);
        hGap = Ui.dp(c, 18);
        vGap = Ui.dp(c, 18);
    }

    void setOnLeft(Left l) {
        onLeft = l;
    }

    private int columns(int availableWidth, int childWidth) {
        return Math.max(1, (availableWidth + hGap) / (childWidth + hGap));
    }

    /** Columns in the current layout; 1 before the first layout pass or with no tiles. */
    int columns() {
        if (getChildCount() == 0 || getWidth() == 0) return 1;
        return columns(getWidth() - getPaddingLeft() - getPaddingRight(), getChildAt(0).getMeasuredWidth());
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int n = getChildCount();
        int cw = 0, ch = 0;
        for (int i = 0; i < n; i++) {
            View child = getChildAt(i);
            child.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED);
            cw = child.getMeasuredWidth();
            ch = child.getMeasuredHeight();
        }
        int height = getPaddingTop() + getPaddingBottom();
        if (n > 0) {
            int avail = Math.max(0, width - getPaddingLeft() - getPaddingRight());
            int cols = columns(avail, cw);
            int rows = (n + cols - 1) / cols;
            height += rows * ch + (rows - 1) * vGap;
        }
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int n = getChildCount();
        if (n == 0) return;
        View first = getChildAt(0);
        int cw = first.getMeasuredWidth(), ch = first.getMeasuredHeight();
        int avail = Math.max(0, (r - l) - getPaddingLeft() - getPaddingRight());
        // Column count comes from the width alone, not from how many tiles this row holds.
        // That keeps the Inputs row on exactly the same vertical lines as the app grid.
        int cols = columns(avail, cw);
        int rowWidth = cols * cw + Math.max(0, cols - 1) * hGap;
        int left = getPaddingLeft() + Math.max(0, (avail - rowWidth) / 2);
        if (onLeft != null) onLeft.at(left);
        for (int i = 0; i < n; i++) {
            int col = i % cols, row = i / cols;
            int x = left + col * (cw + hGap);
            int y = getPaddingTop() + row * (ch + vGap);
            getChildAt(i).layout(x, y, x + cw, y + ch);
        }
    }
}
