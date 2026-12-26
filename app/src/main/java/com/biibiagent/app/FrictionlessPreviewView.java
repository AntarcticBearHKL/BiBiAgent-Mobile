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
 * Animated preview for the frictionless mode onboarding: shows the feed
 * continuously cruising while an upward flick is released into the motion.
 */
final class FrictionlessPreviewView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path clipPath = new Path();
    private ValueAnimator animator;
    private float phase;

    FrictionlessPreviewView(Context context) {
        super(context);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startAnimation();
    }

    private void startAnimation() {
        if (animator != null && animator.isStarted()) return;
        phase = 0f;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(3200L);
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
        clipPath.reset();
        clipPath.addRect(0f, 0f, width, height, Path.Direction.CW);
        int save = canvas.save();
        canvas.clipPath(clipPath);
        drawScrollingFeed(canvas, width, height);
        drawFlick(canvas, width, height);
        canvas.restoreToCount(save);
    }

    private void drawScrollingFeed(Canvas canvas, int width, int height) {
        boolean dark = NativeTheme.isDark(getContext());
        int background = NativeTheme.feedBackground(getContext());
        int surface = NativeTheme.card(getContext());
        int block = dark ? 0xFF24242A : 0xFFE8E8EE;
        int strong = dark ? 0xFF303038 : 0xFFD9D9E2;
        int meta = dark ? 0xFF303844 : 0xFFC6C6CF;
        int accent = NativeTheme.navBlue(getContext());
        int line = NativeTheme.hairline(getContext());
        canvas.drawColor(background);

        float side = dp(8f);
        float gap = dp(7f);
        float rowGap = dp(11f);
        float infoHeight = dp(48f);
        float radius = dp(9f);
        float cardWidth = (width - (side * 2f) - gap) / 2f;
        float coverHeight = cardWidth * 0.65f;
        float cardHeight = coverHeight + infoHeight;
        float step = cardHeight + rowGap;
        float offset = phase * 2f * step;
        float top = dp(4f);
        int rows = (int) Math.ceil(height / step) + 4;
        for (int i = -2; i < rows; i += 1) {
            float y = top + (i * step) - offset;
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

                rect.set(right - dp(30f), y + coverHeight - dp(17f), right - dp(6f), y + coverHeight - dp(8f));
                paint.setColor(meta);
                canvas.drawRoundRect(rect, dp(3f), dp(3f), paint);
                rect.set(left + dp(6f), y + coverHeight - dp(15f), left + dp(32f), y + coverHeight - dp(9f));
                paint.setColor(surface);
                canvas.drawRoundRect(rect, dp(3f), dp(3f), paint);

                float barLeft = left + dp(6f);
                float barWidth = cardWidth - dp(12f);
                float infoTop = y + coverHeight + dp(8f);
                rect.set(barLeft, infoTop, barLeft + (barWidth * 0.86f), infoTop + dp(6f));
                paint.setColor(block);
                canvas.drawRoundRect(rect, dp(3f), dp(3f), paint);
                rect.set(barLeft, infoTop + dp(12f), barLeft + (barWidth * 0.55f), infoTop + dp(18f));
                canvas.drawRoundRect(rect, dp(3f), dp(3f), paint);
                float metaTop = infoTop + dp(28f);
                rect.set(barLeft, metaTop, barLeft + (barWidth * 0.28f), metaTop + dp(4.5f));
                paint.setColor(withAlpha(accent, 0xAA));
                canvas.drawRoundRect(rect, dp(2.5f), dp(2.5f), paint);
                rect.set(barLeft + (barWidth * 0.78f), metaTop, barLeft + barWidth, metaTop + dp(4.5f));
                paint.setColor(block);
                canvas.drawRoundRect(rect, dp(2.5f), dp(2.5f), paint);

                rect.set(left, y, right, y + cardHeight);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, dp(0.6f)));
                paint.setColor(line);
                canvas.drawRoundRect(rect, radius, radius, paint);
                paint.setStyle(Paint.Style.FILL);
            }
        }
    }

    private void drawFlick(Canvas canvas, int width, int height) {
        if (phase > 0.42f) return;
        int accent = NativeTheme.navBlue(getContext());
        float t = phase / 0.42f;
        float travel = smooth(Math.min(1f, t / 0.74f));
        float alpha = t < 0.74f ? 1f : Math.max(0f, 1f - ((t - 0.74f) / 0.26f));
        float fingerX = width * 0.68f;
        float startY = height * 0.73f;
        float endY = height * 0.43f;
        float fingerY = startY + (endY - startY) * travel;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2f));
        paint.setColor(withAlpha(accent, Math.round(0x88 * alpha)));
        for (int i = 0; i < 2; i += 1) {
            float y = fingerY + dp(22f + i * 11f);
            float half = dp(5f + i * 2f);
            canvas.drawLine(fingerX - half, y + half, fingerX, y, paint);
            canvas.drawLine(fingerX, y, fingerX + half, y + half, paint);
        }
        drawFinger(canvas, fingerX, fingerY, accent, alpha);
    }

    private void drawFinger(Canvas canvas, float x, float y, int accent, float alpha) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withAlpha(0x000000, Math.round(0x33 * alpha)));
        canvas.drawCircle(x + dp(1.2f), y + dp(1.2f), dp(8f), paint);
        paint.setColor(withAlpha(0xFFFFFF, Math.round(0xF5 * alpha)));
        canvas.drawCircle(x, y, dp(7.5f), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.8f));
        paint.setColor(withAlpha(accent, Math.round(0xFF * alpha)));
        canvas.drawCircle(x, y, dp(7.5f), paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withAlpha(accent, Math.round(0xFF * alpha)));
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
