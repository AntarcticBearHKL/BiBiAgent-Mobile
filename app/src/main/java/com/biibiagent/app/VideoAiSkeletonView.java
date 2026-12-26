package com.biibiagent.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Lightweight shimmering skeleton screen for the video AI panel. One view
 * renders a whole block of placeholder bars so incremental content can show
 * skeleton rows without building dozens of dummy child views.
 */
final class VideoAiSkeletonView extends View {
    static final int MODE_OVERVIEW = 0;
    static final int MODE_ANALYSIS = 1;
    static final int MODE_TIMELINE = 2;
    static final int MODE_LITE = 3;
    static final int MODE_ASK = 4;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float density;
    private final int baseColor;
    private final int highlightColor;
    private final ValueAnimator animator;
    private int mode = MODE_OVERVIEW;
    private float phase;
    private long lastInvalidateAt;

    VideoAiSkeletonView(Context context) {
        super(context);
        this.density = getResources().getDisplayMetrics().density;
        boolean dark = NativeTheme.isDark(context);
        this.baseColor = dark ? 0x1FFFFFFF : 0x12000000;
        this.highlightColor = dark ? 0x46FFFFFF : 0x28000000;
        this.animator = ValueAnimator.ofFloat(0f, 1f);
        this.animator.setDuration(1250L);
        this.animator.setRepeatCount(ValueAnimator.INFINITE);
        this.animator.setInterpolator(new LinearInterpolator());
        this.animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                phase = ((Float) animation.getAnimatedValue()).floatValue();
                long now = SystemClock.uptimeMillis();
                if (now - lastInvalidateAt >= 32L) {
                    lastInvalidateAt = now;
                    invalidate();
                }
            }
        });
    }

    void setMode(int value) {
        if (this.mode == value) return;
        this.mode = value;
        requestLayout();
        invalidate();
    }

    int mode() {
        return this.mode;
    }

    private boolean shouldAnimate() {
        return isAttachedToWindow() && getVisibility() == VISIBLE
            && getWindowVisibility() == VISIBLE && isShown();
    }

    private void syncAnimator() {
        if (shouldAnimate()) {
            if (!this.animator.isStarted()) this.animator.start();
        } else if (this.animator.isStarted()) {
            this.animator.cancel();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        syncAnimator();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (this.animator.isStarted()) this.animator.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        syncAnimator();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        syncAnimator();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height;
        switch (this.mode) {
            case MODE_ANALYSIS:
                height = dp(182f);
                break;
            case MODE_TIMELINE:
                height = dp(178f);
                break;
            case MODE_LITE:
                height = dp(34f);
                break;
            case MODE_ASK:
                height = dp(58f);
                break;
            case MODE_OVERVIEW:
            default:
                height = dp(188f);
                break;
        }
        setMeasuredDimension(Math.max(1, width), Math.max(1, height));
    }

    private int dp(float value) {
        return Math.round(value * this.density);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        if (width <= 0) return;
        float sweep = width * 2f;
        float left = -width + (sweep * this.phase);
        this.paint.setShader(new LinearGradient(left, 0f, left + width, 0f,
            new int[]{this.baseColor, this.highlightColor, this.baseColor},
            new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        switch (this.mode) {
            case MODE_ANALYSIS:
                drawAnalysis(canvas, width);
                break;
            case MODE_TIMELINE:
                drawTimeline(canvas, width);
                break;
            case MODE_LITE:
                drawLite(canvas, width);
                break;
            case MODE_ASK:
                drawAsk(canvas, width);
                break;
            case MODE_OVERVIEW:
            default:
                drawOverview(canvas, width);
                break;
        }
        this.paint.setShader(null);
    }

    private void drawOverview(Canvas canvas, int width) {
        float y = dp(4f);
        y = drawLines(canvas, 0f, y, width, new float[]{1.0f, 0.94f, 0.58f});
        y += dp(18f);
        y = drawLines(canvas, 0f, y, width, new float[]{1.0f, 0.9f, 0.72f, 0.4f});
        y += dp(18f);
        drawLines(canvas, 0f, y, width, new float[]{0.98f, 0.84f, 0.52f});
    }

    private float drawLines(Canvas canvas, float left, float top, float maxWidth, float[] fractions) {
        float y = top;
        float lineHeight = dp(12f);
        float gap = dp(9f);
        for (int i = 0; i < fractions.length; i += 1) {
            drawBar(canvas, left, y, maxWidth * fractions[i], lineHeight);
            y += lineHeight + gap;
        }
        return y;
    }

    private void drawAnalysis(Canvas canvas, int width) {
        float y = dp(2f);
        drawBar(canvas, 0f, y, width * 0.42f, dp(14f));
        y += dp(14f) + dp(16f);
        drawBar(canvas, 0f, y, width * 0.26f, dp(10f));
        y += dp(10f) + dp(12f);
        for (int i = 0; i < 3; i += 1) {
            drawBar(canvas, dp(2f), y + dp(1f), dp(7f), dp(7f));
            drawBar(canvas, dp(16f), y, width * (i == 1 ? 0.5f : 0.44f), dp(11f));
            drawBar(canvas, dp(16f), y + dp(19f), (width - dp(16f)) * (i == 1 ? 0.7f : 0.82f), dp(10f));
            drawBar(canvas, dp(16f), y + dp(37f), (width - dp(16f)) * (i == 2 ? 0.42f : 0.58f), dp(10f));
            y += dp(47f) + dp(12f);
        }
    }

    private void drawTimeline(Canvas canvas, int width) {
        float y = dp(2f);
        for (int i = 0; i < 3; i += 1) {
            drawBar(canvas, 0f, y + dp(2f), dp(30f), dp(10f));
            drawBar(canvas, dp(40f), y + dp(3f), dp(8f), dp(8f));
            float cardLeft = dp(60f);
            float cardWidth = Math.max(dp(40f), width - cardLeft);
            drawBar(canvas, cardLeft, y + dp(1f), cardWidth * 0.52f, dp(12f));
            drawBar(canvas, cardLeft, y + dp(20f), cardWidth * 0.22f, dp(9f));
            drawBar(canvas, cardLeft, y + dp(36f), cardWidth * 0.78f, dp(10f));
            drawBar(canvas, cardLeft, y + dp(53f), cardWidth * 0.5f, dp(10f));
            y += dp(74f);
        }
    }

    private void drawLite(Canvas canvas, int width) {
        drawBar(canvas, 0f, dp(2f), width * 0.86f, dp(10f));
        drawBar(canvas, 0f, dp(20f), width * 0.54f, dp(10f));
    }

    private void drawAsk(Canvas canvas, int width) {
        float y = dp(2f);
        drawBar(canvas, 0f, y, width * 0.28f, dp(10f));
        y += dp(10f) + dp(9f);
        drawBar(canvas, 0f, y, width * 0.92f, dp(11f));
        y += dp(11f) + dp(8f);
        drawBar(canvas, 0f, y, width * 0.7f, dp(11f));
    }

    private void drawBar(Canvas canvas, float left, float top, float width, float height) {
        float radius = dp(5f);
        this.rect.set(left, top, left + Math.max(1f, width), top + Math.max(1f, height));
        canvas.drawRoundRect(this.rect, radius, radius, this.paint);
    }
}
