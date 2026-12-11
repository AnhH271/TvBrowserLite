package com.tvlite.browser;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

/** Mouse pointer drawn over the page and moved with the remote's D-pad. */
public class CursorView extends View {

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrow = new Path();
    private final float density;
    private float cx = -1, cy = -1;
    private boolean shown = true;
    private final Runnable autoHide = () -> { shown = false; invalidate(); };

    public CursorView(Context c) { this(c, null); }

    public CursorView(Context c, AttributeSet a) {
        super(c, a);
        density = getResources().getDisplayMetrics().density;
        fill.setColor(0xFFFFFFFF);
        fill.setStyle(Paint.Style.FILL);
        stroke.setColor(0xFF000000);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(1.5f * density);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        setClickable(false);
        setFocusable(false);
        float s = density * 1.3f;
        arrow.moveTo(0, 0);
        arrow.lineTo(0, 17 * s);
        arrow.lineTo(4.5f * s, 13 * s);
        arrow.lineTo(7.5f * s, 20 * s);
        arrow.lineTo(10.5f * s, 18.7f * s);
        arrow.lineTo(7.5f * s, 12 * s);
        arrow.lineTo(13 * s, 12 * s);
        arrow.close();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (cx < 0 || cx > w || cy > h) { cx = w / 2f; cy = h / 2f; }
    }

    public float getCursorX() { return cx; }
    public float getCursorY() { return cy; }

    /** Moves the pointer; returns the part of the move that hit the screen edge (used for scrolling). */
    public float[] moveBy(float dx, float dy) {
        float nx = cx + dx, ny = cy + dy;
        float maxX = getWidth() - 1, maxY = getHeight() - 1;
        float ox = 0, oy = 0;
        if (nx < 0) { ox = nx; nx = 0; } else if (nx > maxX) { ox = nx - maxX; nx = maxX; }
        if (ny < 0) { oy = ny; ny = 0; } else if (ny > maxY) { oy = ny - maxY; ny = maxY; }
        cx = nx; cy = ny;
        poke();
        return new float[] { ox, oy };
    }

    /** Shows the pointer and restarts its auto-hide timer. */
    public void poke() {
        shown = true;
        removeCallbacks(autoHide);
        postDelayed(autoHide, 5000);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!shown) return;
        canvas.save();
        canvas.translate(cx, cy);
        canvas.drawPath(arrow, fill);
        canvas.drawPath(arrow, stroke);
        canvas.restore();
    }
}
