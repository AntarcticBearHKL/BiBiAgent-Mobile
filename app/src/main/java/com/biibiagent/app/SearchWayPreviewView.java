package com.biibiagent.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Large animated preview for the swipe-to-search setting: alternates right-edge
 * and left-edge inward swipes so both sides of the gesture are demonstrated.
 */
final class SearchWayPreviewView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private ValueAnimator animator;
    private float phase;

    SearchWayPreviewView(Context context) {
        super(context);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(4400L);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                phase = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        animator.start();
    }

    void stopAnimation() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stopAnimation();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;
        int save = canvas.save();
        path.reset();
        path.addRect(0f, 0f, width, height, Path.Direction.CW);
        canvas.clipPath(path);
        drawEdgeSwipe(canvas, width, height);
        canvas.restoreToCount(save);
    }

    // ------------------------------------------------------------------ feed background

    private void drawFeed(Canvas canvas, int width, int height, int accent, boolean dark) {
        canvas.drawColor(NativeTheme.feedBackground(getContext()));
        int surface = NativeTheme.card(getContext());
        int block = dark ? 0xFF24242A : 0xFFE8E8EE;
        int strong = dark ? 0xFF303038 : 0xFFD9D9E2;
        int meta = dark ? 0xFF303844 : 0xFFC6C6CF;
        int line = NativeTheme.hairline(getContext());
        float side = dp(7f);
        float gap = dp(5f);
        float rowGap = dp(8f);
        float infoHeight = dp(32f);
        float radius = dp(7f);
        float cardWidth = (width - (side * 2f) - gap) / 2f;
        float coverHeight = cardWidth * 0.65f;
        float cardHeight = coverHeight + infoHeight;
        float step = cardHeight + rowGap;
        float top = dp(3f);
        int rows = (int) Math.ceil(height / step) + 2;
        for (int i = -1; i < rows; i += 1) {
            float y = top + (i * step);
            if (y > height || y + cardHeight < 0f) continue;
            for (int column = 0; column < 2; column += 1) {
                float left = side + (column * (cardWidth + gap));
                float right = left + cardWidth;
                rect.set(left, y, right, y + cardHeight);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(surface);
                canvas.drawRoundRect(rect, radius, radius, paint);

                rect.set(left, y, right, y + coverHeight);
                paint.setColor(strong);
                canvas.drawRoundRect(rect, radius, radius, paint);
                rect.set(right - dp(24f), y + coverHeight - dp(14f), right - dp(5f), y + coverHeight - dp(7f));
                paint.setColor(meta);
                canvas.drawRoundRect(rect, dp(2.5f), dp(2.5f), paint);
                rect.set(left + dp(5f), y + coverHeight - dp(12f), left + dp(26f), y + coverHeight - dp(7f));
                paint.setColor(surface);
                canvas.drawRoundRect(rect, dp(2.5f), dp(2.5f), paint);

                float barLeft = left + dp(5f);
                float barWidth = cardWidth - dp(10f);
                float infoTop = y + coverHeight + dp(6f);
                rect.set(barLeft, infoTop, barLeft + (barWidth * 0.88f), infoTop + dp(5f));
                paint.setColor(block);
                canvas.drawRoundRect(rect, dp(2.5f), dp(2.5f), paint);
                rect.set(barLeft, infoTop + dp(10f), barLeft + (barWidth * 0.62f), infoTop + dp(15f));
                canvas.drawRoundRect(rect, dp(2.5f), dp(2.5f), paint);
                float metaTop = infoTop + dp(23f);
                rect.set(barLeft, metaTop, barLeft + (barWidth * 0.30f), metaTop + dp(4f));
                paint.setColor(withAlpha(accent, 0xBB));
                canvas.drawRoundRect(rect, dp(2f), dp(2f), paint);
                rect.set(barLeft + (barWidth * 0.74f), metaTop, barLeft + barWidth, metaTop + dp(4f));
                paint.setColor(meta);
                canvas.drawRoundRect(rect, dp(2f), dp(2f), paint);

                rect.set(left, y, right, y + cardHeight);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, dp(0.5f)));
                paint.setColor(line);
                canvas.drawRoundRect(rect, radius, radius, paint);
                paint.setStyle(Paint.Style.FILL);
            }
        }
    }

    // ------------------------------------------------------------------ edge swipe

    private void drawEdgeSwipe(Canvas canvas, int width, int height) {
        boolean dark = NativeTheme.isDark(getContext());
        int accent = NativeTheme.navBlue(getContext());
        drawFeed(canvas, width, height, accent, dark);
        float p = phase % 1f;
        // Alternate between right-edge and left-edge swipes so both sides are demonstrated.
        float cycle = p * 2f;
        boolean fromLeft = cycle >= 1f;
        float t = fromLeft ? cycle - 1f : cycle;
        float open;
        if (t < 0.08f) open = 0f;
        else if (t < 0.42f) open = smooth((t - 0.08f) / 0.34f);
        else if (t < 0.82f) open = 1f;
        else if (t < 0.97f) open = 1f - smooth((t - 0.82f) / 0.15f);
        else open = 0f;

        // Both edge lanes are available.
        float lanePulse = 0.5f + 0.5f * (float) Math.sin(phase * Math.PI * 2f * 4f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withAlpha(accent, 0x45 + Math.round(0x45 * lanePulse)));
        rect.set(0f, dp(12f), dp(4f), height - dp(12f));
        canvas.drawRoundRect(rect, dp(2f), dp(2f), paint);
        rect.set(width - dp(4f), dp(12f), width, height - dp(12f));
        canvas.drawRoundRect(rect, dp(2f), dp(2f), paint);

        // Inward arrows on both sides; active side is stronger.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2f));
        float nudge = dp(2.5f) * lanePulse;
        float arrowY = height * 0.22f;
        paint.setColor(withAlpha(accent, fromLeft ? 0x55 : 0xEE));
        float rightX = width - dp(9f);
        path.reset();
        path.moveTo(rightX - dp(1f) - nudge, arrowY - dp(5f));
        path.lineTo(rightX - dp(6f) - nudge, arrowY);
        path.lineTo(rightX - dp(1f) - nudge, arrowY + dp(5f));
        canvas.drawPath(path, paint);
        paint.setColor(withAlpha(accent, fromLeft ? 0xEE : 0x55));
        float leftX = dp(9f);
        path.reset();
        path.moveTo(leftX + dp(1f) + nudge, arrowY - dp(5f));
        path.lineTo(leftX + dp(6f) + nudge, arrowY);
        path.lineTo(leftX + dp(1f) + nudge, arrowY + dp(5f));
        canvas.drawPath(path, paint);

        // Search panel slides in from the active edge (about 80% width).
        float panelWidth = width * 0.80f;
        float panelLeft;
        float panelRight;
        if (fromLeft) {
            panelLeft = panelWidth * (open - 1f);
            panelRight = panelLeft + panelWidth;
        } else {
            panelLeft = width - panelWidth * open;
            panelRight = panelLeft + panelWidth;
        }
        if (open > 0.001f) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(dark ? 0xFF1C1F29 : 0xFFFFFFFF);
            canvas.drawRect(panelLeft, 0f, panelRight, height, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1f));
            paint.setColor(withAlpha(accent, 0x66));
            float dividerX = fromLeft ? panelRight : panelLeft;
            canvas.drawLine(dividerX, 0f, dividerX, height, paint);
            drawSearchPanel(canvas, panelLeft, panelRight, width, height, accent, dark);
        }

        // Finger dragging inward from the active edge.
        float drag;
        if (t < 0.08f) drag = 0f;
        else if (t < 0.42f) drag = smooth((t - 0.08f) / 0.34f);
        else if (t < 0.82f) drag = 1f;
        else if (t < 0.97f) drag = 1f - smooth((t - 0.82f) / 0.15f);
        else drag = 0f;
        float fingerX = fromLeft ? dp(12f) + dp(52f) * drag
            : width - dp(12f) - dp(52f) * drag;
        float fingerY = height * 0.58f;
        if (t < 0.97f) drawFinger(canvas, fingerX, fingerY, accent, 1f);
    }

    private void drawSearchPanel(Canvas canvas, float panelLeft, float panelRight,
                                 int width, int height, int accent, boolean dark) {
        float leftPad = dp(9f);
        float rightPad = dp(9f);
        float barLeft = panelLeft + leftPad;
        float barRight = panelRight - rightPad;
        float barTop = dp(16f);
        float barBottom = barTop + dp(25f);
        rect.set(barLeft, barTop, barRight, barBottom);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(dark ? 0xFF262A34 : 0xFFF1F4FA);
        canvas.drawRoundRect(rect, dp(12f), dp(12f), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.4f));
        paint.setColor(accent);
        canvas.drawCircle(barLeft + dp(13f), barTop + dp(12f), dp(3.8f), paint);
        canvas.drawLine(barLeft + dp(16f), barTop + dp(15f), barLeft + dp(19f), barTop + dp(18f), paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setTypeface(NativeTheme.bodyTypeface());
        paint.setTextSize(dp(9f));
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setColor(NativeTheme.secondary(getContext()));
        canvas.drawText("搜索视频 / UP", barLeft + dp(23f), barTop + dp(15f), paint);

        String[] hot = {"本周热门话题", "新游上线速报", "高分电影推荐", "学习效率技巧"};
        float rowTop = barBottom + dp(12f);
        float rowStep = dp(28f);
        for (int i = 0; i < hot.length; i += 1) {
            float y = rowTop + i * rowStep;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(i == 0 ? accent : NativeTheme.secondary(getContext()));
            paint.setTypeface(NativeTheme.titleTypeface());
            paint.setTextSize(dp(9.5f));
            paint.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(String.valueOf(i + 1), panelLeft + dp(10f), y + dp(13f), paint);
            paint.setTypeface(NativeTheme.bodyTypeface());
            paint.setColor(NativeTheme.foreground(getContext()));
            canvas.drawText(hot[i], panelLeft + dp(24f), y + dp(13f), paint);
            paint.setColor(dark ? 0xFF2D323E : 0xFFE8EBF2);
            rect.set(panelRight - dp(30f), y + dp(5f), panelRight - dp(10f), y + dp(15f));
            canvas.drawRoundRect(rect, dp(4f), dp(4f), paint);
        }
    }

    private void drawFinger(Canvas canvas, float x, float y, int accent, float alpha) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withAlpha(0x000000, Math.round(0x33 * alpha)));
        canvas.drawCircle(x + dp(1.2f), y + dp(1.2f), dp(8f), paint);
        paint.setColor(0xF5FFFFFF);
        canvas.drawCircle(x, y, dp(7.5f), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.8f));
        paint.setColor(accent);
        canvas.drawCircle(x, y, dp(7.5f), paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(accent);
        canvas.drawCircle(x, y, dp(2.4f), paint);
    }

    private static float smooth(float t) {
        float x = Math.max(0f, Math.min(1f, t));
        return x * x * (3f - 2f * x);
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    private float dp(float value) {
        return NativeTheme.dp(getContext(), value);
    }
}
