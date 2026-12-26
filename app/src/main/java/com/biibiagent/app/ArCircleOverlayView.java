package com.biibiagent.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** Fullscreen-only two-finger ring overlay: follows both fingers, closes on release. */
final class ArCircleOverlayView extends View {
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF bounds = new RectF();
    private final List<float[]> points = new ArrayList<>();
    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint brushRing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private RectF videoRect = new RectF();
    private float brushX;
    private float brushY;
    private boolean drawing;
    private boolean finished;
    private long startedAt;

    ArCircleOverlayView(Context context) {
        super(context);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setVisibility(GONE);
        int accent = NativeTheme.TAB_PINK;
        halo.setStyle(Paint.Style.STROKE);
        halo.setStrokeCap(Paint.Cap.ROUND);
        halo.setStrokeJoin(Paint.Join.ROUND);
        halo.setStrokeWidth(NativeTheme.dp(context, 5.5f));
        halo.setColor(0xEFFFFFFF);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeWidth(NativeTheme.dp(context, 2.4f));
        stroke.setColor(accent);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor((accent & 0x00FFFFFF) | 0x26000000);
        dim.setStyle(Paint.Style.FILL);
        dim.setColor(0x2E0B0F17);
        brush.setStyle(Paint.Style.FILL);
        brush.setColor(accent);
        brushRing.setStyle(Paint.Style.STROKE);
        brushRing.setStrokeWidth(NativeTheme.dp(context, 2.6f));
        brushRing.setColor(0xEFFFFFFF);
    }

    void setVideoRect(RectF rect) {
        if (rect == null) {
            videoRect.setEmpty();
        } else {
            videoRect.set(rect);
        }
    }

    void begin() {
        points.clear();
        path.reset();
        bounds.setEmpty();
        drawing = true;
        finished = false;
        startedAt = System.currentTimeMillis();
        setVisibility(VISIBLE);
        invalidate();
    }

    void addPoint(float x, float y) {
        if (!drawing) return;
        float[] last = points.isEmpty() ? null : points.get(points.size() - 1);
        if (last != null) {
            float dx = x - last[0];
            float dy = y - last[1];
            float min = NativeTheme.dp(getContext(), 2.0f);
            if (dx * dx + dy * dy < min * min) return;
        }
        points.add(new float[]{x, y});
        brushX = x;
        brushY = y;
        rebuildPath(false);
        invalidate();
    }

    boolean finish() {
        if (!drawing) return false;
        drawing = false;
        boolean valid = points.size() >= 5 && bounds.width() > NativeTheme.dp(getContext(), 34.0f)
            && bounds.height() > NativeTheme.dp(getContext(), 24.0f);
        finished = valid;
        if (valid) {
            rebuildPath(true);
        } else {
            points.clear();
            path.reset();
            setVisibility(GONE);
        }
        invalidate();
        return valid;
    }

    void cancel() {
        drawing = false;
        finished = false;
        points.clear();
        path.reset();
        bounds.setEmpty();
        setVisibility(GONE);
        invalidate();
    }

    boolean isActive() {
        return drawing || finished;
    }

    /** Smoothed closed stroke path in 0..1 video-content coordinates, or null. */
    Path normalizedStrokePath() {
        if (points.isEmpty() || videoRect.isEmpty() || videoRect.width() <= 0f || videoRect.height() <= 0f) {
            return null;
        }
        Matrix matrix = new Matrix();
        matrix.setScale(1f / videoRect.width(), 1f / videoRect.height());
        matrix.postTranslate(-videoRect.left / videoRect.width(), -videoRect.top / videoRect.height());
        Path out = new Path();
        path.transform(matrix, out);
        return out;
    }

    /** Normalized bounds inside the visible video content rect, or null when invalid. */
    float[] normalizedSelection() {
        RectF b = currentBounds();
        if (b == null || videoRect.isEmpty()) return null;
        float left = Math.max(videoRect.left, b.left);
        float top = Math.max(videoRect.top, b.top);
        float right = Math.min(videoRect.right, b.right);
        float bottom = Math.min(videoRect.bottom, b.bottom);
        if (right - left < 8f || bottom - top < 8f) return null;
        return new float[]{
            (left - videoRect.left) / videoRect.width(),
            (top - videoRect.top) / videoRect.height(),
            (right - videoRect.left) / videoRect.width(),
            (bottom - videoRect.top) / videoRect.height()
        };
    }

    RectF currentBounds() {
        if (bounds.isEmpty()) return null;
        return new RectF(bounds);
    }

    private void rebuildPath(boolean close) {
        path.reset();
        bounds.setEmpty();
        if (points.isEmpty()) return;
        float px = points.get(0)[0];
        float py = points.get(0)[1];
        path.moveTo(px, py);
        bounds.union(px, py);
        for (int i = 1; i < points.size(); i += 1) {
            float x = points.get(i)[0];
            float y = points.get(i)[1];
            float mx = (px + x) * 0.5f;
            float my = (py + y) * 0.5f;
            path.quadTo(px, py, mx, my);
            px = x;
            py = y;
            bounds.union(x, y);
        }
        if (close) {
            path.lineTo(px, py);
            float firstX = points.get(0)[0];
            float firstY = points.get(0)[1];
            path.quadTo(px, py, firstX, firstY);
            path.close();
        }
        float pad = NativeTheme.dp(getContext(), 5.0f);
        bounds.inset(-pad, -pad);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (points.isEmpty()) return;
        if (finished && !bounds.isEmpty()) {
            // Lightly dim outside the selected box to echo the selection frame.
            canvas.drawRect(0, 0, getWidth(), Math.max(0f, bounds.top), dim);
            canvas.drawRect(0, Math.min(getHeight(), bounds.bottom), getWidth(), getHeight(), dim);
            canvas.drawRect(0, Math.max(0f, bounds.top), Math.max(0f, bounds.left), Math.min(getHeight(), bounds.bottom), dim);
            canvas.drawRect(Math.min(getWidth(), bounds.right), Math.max(0f, bounds.top), getWidth(), Math.min(getHeight(), bounds.bottom), dim);
        }
        if (finished) canvas.drawPath(path, fill);
        canvas.drawPath(path, halo);
        canvas.drawPath(path, stroke);
        if (drawing) {
            float radius = NativeTheme.dp(getContext(), 6.5f);
            canvas.drawCircle(brushX, brushY, radius + NativeTheme.dp(getContext(), 2.4f), brushRing);
            canvas.drawCircle(brushX, brushY, radius, brush);
        }
    }
}
