package com.biibiagent.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;

/**
 * Timeline chapter preview: shows a shimmering skeleton first, then cross-fades
 * the extracted frame in while masking its right edge to transparent so it
 * dissolves smoothly into the text area on the right.
 */
final class TimelinePreviewView extends View {
    private Bitmap bitmap;
    private float loadAlpha;
    private boolean loading = true;
    private boolean failed;
    private float phase;
    private long lastInvalidateAt;
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shimmerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect srcRect = new Rect();
    private final Rect dstRect = new Rect();
    private final int baseColor;
    private final int highlightColor;
    private ValueAnimator shimmerAnimator;
    private ValueAnimator fadeAnimator;

    TimelinePreviewView(Context context) {
        super(context);
        setWillNotDraw(false);
        boolean dark = NativeTheme.isDark(context);
        this.baseColor = dark ? 0x1FFFFFFF : 0x12000000;
        this.highlightColor = dark ? 0x46FFFFFF : 0x28000000;
        this.loading = true;
    }

    void setLoading() {
        cancelFade();
        this.bitmap = null;
        this.loadAlpha = 0f;
        this.loading = true;
        this.failed = false;
        syncShimmer();
        invalidate();
    }

    void setError() {
        cancelFade();
        this.bitmap = null;
        this.loadAlpha = 0f;
        this.loading = false;
        this.failed = true;
        syncShimmer();
        invalidate();
    }

    void setFrame(Bitmap value) {
        if (value == null || value.isRecycled()) {
            setError();
            return;
        }
        cancelFade();
        this.bitmap = value;
        this.loading = false;
        this.failed = false;
        this.loadAlpha = 0f;
        syncShimmer();
        fadeAnimator = ValueAnimator.ofFloat(0f, 1f);
        fadeAnimator.setDuration(380L);
        fadeAnimator.setInterpolator(new DecelerateInterpolator(1.8f));
        fadeAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                loadAlpha = ((Float) animation.getAnimatedValue()).floatValue();
                invalidate();
            }
        });
        fadeAnimator.start();
        invalidate();
    }

    private void cancelFade() {
        if (fadeAnimator != null) {
            fadeAnimator.cancel();
            fadeAnimator = null;
        }
    }

    private boolean shouldShimmer() {
        return loading && bitmap == null && isAttachedToWindow()
            && getVisibility() == VISIBLE && getWindowVisibility() == VISIBLE && isShown();
    }

    private void syncShimmer() {
        if (shouldShimmer()) {
            if (shimmerAnimator == null) {
                shimmerAnimator = ValueAnimator.ofFloat(0f, 1f);
                shimmerAnimator.setDuration(1250L);
                shimmerAnimator.setRepeatCount(ValueAnimator.INFINITE);
                shimmerAnimator.setInterpolator(new LinearInterpolator());
                shimmerAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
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
            if (!shimmerAnimator.isStarted()) shimmerAnimator.start();
        } else if (shimmerAnimator != null && shimmerAnimator.isStarted()) {
            shimmerAnimator.cancel();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        syncShimmer();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (shimmerAnimator != null && shimmerAnimator.isStarted()) shimmerAnimator.cancel();
        cancelFade();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        syncShimmer();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        syncShimmer();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;
        float fadeStart = width * 0.42f;
        float fadeEnd = width;
        boolean drawSkeleton = (bitmap == null || loadAlpha < 0.999f) && !failed && (loading || bitmap != null);
        if (drawSkeleton) {
            int save = canvas.saveLayer(0f, 0f, width, height, null);
            float sweep = width * 2f;
            float left = -width + sweep * phase;
            shimmerPaint.setShader(new LinearGradient(left, 0f, left + width, 0f,
                new int[]{baseColor, highlightColor, baseColor},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRect(0f, 0f, width, height, shimmerPaint);
            shimmerPaint.setShader(null);
            applyRightFade(canvas, width, height, fadeStart, fadeEnd);
            canvas.restoreToCount(save);
        }
        if (bitmap != null && !bitmap.isRecycled() && loadAlpha > 0.001f) {
            int save = canvas.saveLayer(0f, 0f, width, height, null);
            float bw = bitmap.getWidth();
            float bh = bitmap.getHeight();
            if (bw > 0f && bh > 0f) {
                float scale = Math.max(width / bw, height / bh);
                float cropW = width / scale;
                float cropH = height / scale;
                float left = Math.max(0f, (bw - cropW) * 0.5f);
                float top = Math.max(0f, (bh - cropH) * 0.35f);
                srcRect.set(Math.round(left), Math.round(top),
                    Math.round(Math.min(bw, left + cropW)), Math.round(Math.min(bh, top + cropH)));
                dstRect.set(0, 0, width, height);
                bitmapPaint.setAlpha(Math.round(255f * loadAlpha));
                canvas.drawBitmap(bitmap, srcRect, dstRect, bitmapPaint);
            }
            applyRightFade(canvas, width, height, fadeStart, fadeEnd);
            canvas.restoreToCount(save);
        }
    }

    private void applyRightFade(Canvas canvas, int width, int height, float fadeStart, float fadeEnd) {
        maskPaint.setShader(new LinearGradient(fadeStart, 0f, fadeEnd, 0f,
            new int[]{0xFF000000, 0x80000000, 0x00000000},
            new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        maskPaint.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN));
        canvas.drawRect(0f, 0f, width, height, maskPaint);
        maskPaint.setShader(null);
        maskPaint.setXfermode(null);
    }
}
