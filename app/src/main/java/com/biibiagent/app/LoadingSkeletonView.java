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

/* Lightweight shimmering placeholder used while detail content loads. */
final class LoadingSkeletonView extends View {
    static final int MODE_TEXT = 0;
    static final int MODE_ROWS = 1;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final int rowHeight;
    private final int thumbWidth;
    private final int thumbHeight;
    private final int gap;
    private final int radius;
    private final int baseColor;
    private final int highlightColor;
    private final ValueAnimator animator;
    private int mode = MODE_TEXT;
    private int rowCount = 4;
    private float phase;
    private long lastInvalidateAt;

    LoadingSkeletonView(Context context) {
        super(context);
        float density = getResources().getDisplayMetrics().density;
        this.rowHeight = Math.round(86.0f * density);
        this.thumbWidth = Math.round(132.0f * density);
        this.thumbHeight = Math.round(74.0f * density);
        this.gap = Math.round(10.0f * density);
        this.radius = Math.round(5.0f * density);
        boolean dark = NativeTheme.isDark(context);
        this.baseColor = dark ? 0x1FFFFFFF : 0x12000000;
        this.highlightColor = dark ? 0x46FFFFFF : 0x28000000;
        this.animator = ValueAnimator.ofFloat(0.0f, 1.0f);
        this.animator.setDuration(1250L);
        this.animator.setRepeatCount(ValueAnimator.INFINITE);
        this.animator.setInterpolator(new LinearInterpolator());
        this.animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override // android.animation.ValueAnimator.AnimatorUpdateListener
            public void onAnimationUpdate(ValueAnimator animation) {
                LoadingSkeletonView.this.phase = ((Float) animation.getAnimatedValue()).floatValue();
                long now = SystemClock.uptimeMillis();
                if (now - LoadingSkeletonView.this.lastInvalidateAt >= 32L) {
                    LoadingSkeletonView.this.lastInvalidateAt = now;
                    LoadingSkeletonView.this.invalidate();
                }
            }
        });
    }

    void setMode(int value) {
        this.mode = value;
        requestLayout();
        invalidate();
    }

    void setRowCount(int value) {
        this.rowCount = Math.max(1, value);
        requestLayout();
        invalidate();
    }

    void start() {
        if (getVisibility() == 0 && !this.animator.isStarted()) {
            this.animator.start();
        }
    }

    void stop() {
        if (this.animator.isStarted()) {
            this.animator.cancel();
        }
    }

    @Override // android.view.View
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        start();
    }

    @Override // android.view.View
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    @Override // android.view.View
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == 0) {
            start();
        } else {
            stop();
        }
    }

    @Override // android.view.View
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        float density = getResources().getDisplayMetrics().density;
        int height = this.mode == MODE_ROWS
            ? this.rowCount * this.rowHeight
            : Math.round(38.0f * density);
        setMeasuredDimension(Math.max(1, width), Math.max(1, height));
    }

    @Override // android.view.View
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        if (width <= 0) {
            return;
        }
        float sweep = width * 2.0f;
        float left = (-width) + (sweep * this.phase);
        this.paint.setShader(new LinearGradient(left, 0.0f, left + width, 0.0f,
            new int[]{this.baseColor, this.highlightColor, this.baseColor},
            new float[]{0.0f, 0.5f, 1.0f}, Shader.TileMode.CLAMP));
        if (this.mode == MODE_ROWS) {
            drawRows(canvas, width);
        } else {
            drawText(canvas);
        }
        this.paint.setShader(null);
    }

    private void drawText(Canvas canvas) {
        float density = getResources().getDisplayMetrics().density;
        float lineHeight = 12.0f * density;
        float lineGap = 10.0f * density;
        float width = getWidth();
        drawBar(canvas, 0.0f, 0.0f, width * 0.88f, lineHeight);
        drawBar(canvas, 0.0f, lineHeight + lineGap, width * 0.62f, lineHeight);
    }

    private void drawRows(Canvas canvas, int width) {
        float density = getResources().getDisplayMetrics().density;
        float titleHeight = 12.0f * density;
        float metaHeight = 9.0f * density;
        for (int i = 0; i < this.rowCount; i++) {
            float top = (i * this.rowHeight) + (6.0f * density);
            drawBar(canvas, 0.0f, top, this.thumbWidth, this.thumbHeight);
            float textLeft = this.thumbWidth + this.gap;
            float textWidth = Math.max(1.0f, width - textLeft);
            drawBar(canvas, textLeft, top + (2.0f * density), textWidth * 0.78f, titleHeight);
            drawBar(canvas, textLeft, top + (22.0f * density), textWidth * 0.48f, titleHeight);
            drawBar(canvas, textLeft, top + (46.0f * density), textWidth * 0.34f, metaHeight);
            drawBar(canvas, textLeft, top + (61.0f * density), textWidth * 0.24f, metaHeight);
        }
    }

    private void drawBar(Canvas canvas, float left, float top, float width, float height) {
        this.rect.set(left, top, left + Math.max(1.0f, width), top + height);
        canvas.drawRoundRect(this.rect, this.radius, this.radius, this.paint);
    }
}
