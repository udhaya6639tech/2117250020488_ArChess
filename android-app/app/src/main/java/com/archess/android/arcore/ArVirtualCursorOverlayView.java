package com.archess.android.arcore;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/**
 * Lightweight transparent overlay drawing ONLY the large high-contrast virtual mouse arrow
 * cursor over the live ARCore GL view when Finger Mouse mode is active.
 */
public final class ArVirtualCursorOverlayView extends View {

    private static final float[] ARROW_DP_X = {0f, 0f, 13.5f, 22.0f, 30.0f, 21.5f, 38.0f};
    private static final float[] ARROW_DP_Y = {0f, 52.0f, 40.5f, 59.0f, 54.0f, 35.5f, 35.5f};

    private static final int CURSOR_GLOW_IDLE = Color.argb(95, 0, 229, 255);
    private static final int CURSOR_GLOW_PRESSED = Color.argb(135, 0, 255, 127);
    private static final int CURSOR_SHADOW = Color.argb(150, 0, 0, 0);
    private static final int CURSOR_OUTER_DARK = Color.rgb(5, 8, 20);
    private static final int CURSOR_FILL_IDLE = Color.rgb(0, 229, 255);
    private static final int CURSOR_FILL_PRESSED = Color.rgb(0, 255, 127);
    private static final int CURSOR_INNER_HIGHLIGHT = Color.argb(235, 255, 255, 255);

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint innerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint reticlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrowPath = new Path();
    private final Path shadowPath = new Path();

    private boolean cursorVisible = false;
    private boolean pressed = false;
    private boolean dragging = false;
    private float targetNormX = 0.5f;
    private float targetNormY = 0.5f;
    private float displayNormX = 0.5f;
    private float displayNormY = 0.5f;
    private boolean hasDisplay = false;
    private float scaleAnim = 1.0f;

    public ArVirtualCursorOverlayView(Context context) {
        super(context);
        init(context);
    }

    public ArVirtualCursorOverlayView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context context) {
        float density = context.getResources().getDisplayMetrics().density;
        fillPaint.setStyle(Paint.Style.FILL);
        outlinePaint.setStyle(Paint.Style.STROKE);
        outlinePaint.setStrokeCap(Paint.Cap.ROUND);
        outlinePaint.setStrokeJoin(Paint.Join.ROUND);
        outlinePaint.setStrokeWidth(4.2f * density);
        outlinePaint.setColor(CURSOR_OUTER_DARK);

        innerPaint.setStyle(Paint.Style.STROKE);
        innerPaint.setStrokeCap(Paint.Cap.ROUND);
        innerPaint.setStrokeJoin(Paint.Join.ROUND);
        innerPaint.setStrokeWidth(1.5f * density);
        innerPaint.setColor(CURSOR_INNER_HIGHLIGHT);

        reticlePaint.setStyle(Paint.Style.STROKE);
        reticlePaint.setStrokeCap(Paint.Cap.ROUND);
    }

    public void updateCursor(boolean visible, float normX, float normY, boolean isPressed, boolean isDragging) {
        this.cursorVisible = visible;
        this.pressed = isPressed;
        this.dragging = isDragging;
        if (!visible) {
            hasDisplay = false;
            scaleAnim = 1.0f;
            invalidate();
            return;
        }
        this.targetNormX = Math.max(0f, Math.min(1f, normX));
        this.targetNormY = Math.max(0f, Math.min(1f, normY));
        if (!hasDisplay) {
            displayNormX = targetNormX;
            displayNormY = targetNormY;
            hasDisplay = true;
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!cursorVisible) {
            return;
        }

        float dx = targetNormX - displayNormX;
        float dy = targetNormY - displayNormY;
        displayNormX += dx * 0.45f;
        displayNormY += dy * 0.45f;
        boolean moving = Math.abs(dx) > 0.0015f || Math.abs(dy) > 0.0015f;
        if (!moving) {
            displayNormX = targetNormX;
            displayNormY = targetNormY;
        }

        float targetScale = pressed ? 0.87f : 1.0f;
        float ds = targetScale - scaleAnim;
        scaleAnim += ds * 0.42f;
        boolean scaling = Math.abs(ds) > 0.01f;
        if (!scaling) {
            scaleAnim = targetScale;
        }

        float density = getResources().getDisplayMetrics().density;
        float cx = displayNormX * getWidth();
        float cy = displayNormY * getHeight();
        float tipRadius = 7.0f * density;

        reticlePaint.setColor(pressed ? CURSOR_GLOW_PRESSED : CURSOR_GLOW_IDLE);
        reticlePaint.setStrokeWidth(7.5f * density);
        canvas.drawCircle(cx, cy, tipRadius, reticlePaint);

        if (dragging) {
            float pulse = 0.5f + 0.5f * (float) Math.sin(SystemClock.uptimeMillis() * 0.012);
            reticlePaint.setColor(Color.argb(Math.round(140 + 90 * pulse), 0, 255, 127));
            reticlePaint.setStrokeWidth(2.6f * density);
            canvas.drawCircle(cx, cy, (12.0f + 5.0f * pulse) * density, reticlePaint);
        }

        reticlePaint.setColor(CURSOR_OUTER_DARK);
        reticlePaint.setStrokeWidth(4.0f * density);
        canvas.drawCircle(cx, cy, tipRadius, reticlePaint);

        reticlePaint.setColor(pressed ? CURSOR_FILL_PRESSED : Color.WHITE);
        reticlePaint.setStrokeWidth(2.0f * density);
        canvas.drawCircle(cx, cy, tipRadius, reticlePaint);

        arrowPath.reset();
        shadowPath.reset();
        for (int i = 0; i < ARROW_DP_X.length; i++) {
            float px = cx + ARROW_DP_X[i] * density * scaleAnim;
            float py = cy + ARROW_DP_Y[i] * density * scaleAnim;
            if (i == 0) {
                arrowPath.moveTo(px, py);
                shadowPath.moveTo(px + 3.5f * density, py + 4.0f * density);
            } else {
                arrowPath.lineTo(px, py);
                shadowPath.lineTo(px + 3.5f * density, py + 4.0f * density);
            }
        }
        arrowPath.close();
        shadowPath.close();

        fillPaint.setColor(CURSOR_SHADOW);
        canvas.drawPath(shadowPath, fillPaint);
        canvas.drawPath(arrowPath, outlinePaint);
        fillPaint.setColor(pressed ? CURSOR_FILL_PRESSED : CURSOR_FILL_IDLE);
        canvas.drawPath(arrowPath, fillPaint);
        canvas.drawPath(arrowPath, innerPaint);

        if (moving || scaling || dragging) {
            postInvalidateOnAnimation();
        }
    }
}
