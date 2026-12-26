package com.biibiagent.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Tiny brightness/volume axis glyph used in the full-screen guide row. */
final class SwipeAxisGlyphView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();

    SwipeAxisGlyphView(Context context) {
        super(context);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;
        int color = NativeTheme.foreground(getContext());
        paint.setColor(color);
        float cx = width / 2f;
        float cy = height / 2f;
        // Left: brightness sun with vertical arrows.
        float lx = cx - dp(7f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.4f));
        canvas.drawCircle(lx, cy + dp(3f), dp(2.6f), paint);
        for (int i = 0; i < 6; i += 1) {
            double angle = Math.PI * 2d * i / 6d;
            float cos = (float) Math.cos(angle);
            float sin = (float) Math.sin(angle);
            canvas.drawLine(lx + cos * dp(3.8f), cy + dp(3f) + sin * dp(3.8f),
                lx + cos * dp(5.2f), cy + dp(3f) + sin * dp(5.2f), paint);
        }
        drawChevrons(canvas, lx + dp(8f), cy, dp(4f), true);
        // Right: volume arrows.
        float rx = cx + dp(6f);
        paint.setStyle(Paint.Style.FILL);
        path.reset();
        path.moveTo(rx + dp(1f), cy + dp(1f));
        path.lineTo(rx + dp(4f), cy - dp(1.5f));
        path.lineTo(rx + dp(4f), cy + dp(3.5f));
        path.lineTo(rx + dp(1f), cy + dp(1f));
        path.close();
        canvas.drawPath(path, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.4f));
        rect.set(rx + dp(1f), cy - dp(4f), rx + dp(9f), cy + dp(6f));
        canvas.drawArc(rect, -42f, 84f, false, paint);
        drawChevrons(canvas, rx - dp(5f), cy, dp(4f), false);
    }

    private void drawChevrons(Canvas canvas, float x, float cy, float half, boolean bothSides) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.5f));
        path.reset();
        if (bothSides) {
            path.moveTo(x - half, cy - dp(7f) + half);
            path.lineTo(x, cy - dp(7f));
            path.lineTo(x + half, cy - dp(7f) + half);
            path.moveTo(x - half, cy + dp(7f) - half);
            path.lineTo(x, cy + dp(7f));
            path.lineTo(x + half, cy + dp(7f) - half);
        } else {
            path.moveTo(x - half, cy - dp(6f) + half);
            path.lineTo(x, cy - dp(6f));
            path.lineTo(x + half, cy - dp(6f) + half);
            path.moveTo(x - half, cy + dp(6f) - half);
            path.lineTo(x, cy + dp(6f));
            path.lineTo(x + half, cy + dp(6f) - half);
        }
        canvas.drawPath(path, paint);
    }

    private float dp(float value) {
        return NativeTheme.dp(getContext(), value);
    }
}
