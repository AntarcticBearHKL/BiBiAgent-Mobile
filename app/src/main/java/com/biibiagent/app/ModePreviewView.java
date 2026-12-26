package com.biibiagent.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** Animated feed skeleton preview used by the home mode onboarding. */
final class ModePreviewView extends View {
    private final int mode;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final android.graphics.Path playPath = new android.graphics.Path();
    private ValueAnimator animator;
    private float phase;
    private int basePage;

    ModePreviewView(Context context, int mode) {
        super(context);
        this.mode = mode == HomeFeedLayout.IMMERSIVE ? HomeFeedLayout.IMMERSIVE : HomeFeedLayout.GRID;
    }

    void startAnimation() {
        if (animator != null && animator.isStarted()) return;
        phase = 0f;
        basePage = 0;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(mode == HomeFeedLayout.IMMERSIVE ? 1700L : 3800L);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float value = (Float) animation.getAnimatedValue();
                if (mode == HomeFeedLayout.IMMERSIVE && value < phase - 0.5f) {
                    basePage ^= 1;
                }
                phase = value;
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
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startAnimation();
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
        if (mode == HomeFeedLayout.IMMERSIVE) {
            drawImmersive(canvas, width, height);
        } else {
            drawGrid(canvas, width, height);
        }
    }

    private void drawGrid(Canvas canvas, int width, int height) {
        boolean dark = NativeTheme.isDark(getContext());
        int background = NativeTheme.feedBackground(getContext());
        int surface = NativeTheme.card(getContext());
        int block = dark ? 0xFF24242A : 0xFFE8E8EE;
        int strong = dark ? 0xFF303038 : 0xFFD9D9E2;
        int accent = dark ? 0xFF3B3B44 : 0xFFC6C6CF;
        int line = NativeTheme.hairline(getContext());
        canvas.drawColor(background);

        float side = dp(8);
        float gap = dp(7);
        float rowGap = dp(11);
        float infoHeight = dp(48);
        float radius = dp(9);
        float cardWidth = (width - (side * 2) - gap) / 2f;
        float coverHeight = cardWidth * 0.65f;
        float cardHeight = coverHeight + infoHeight;
        float step = cardHeight + rowGap;
        float offset = phase * step;
        float top = dp(4);
        int rows = (int) Math.ceil(height / step) + 2;
        for (int i = -1; i < rows; i++) {
            float y = top + (i * step) - offset;
            if (y > height || y + cardHeight < 0) continue;
            for (int column = 0; column < 2; column++) {
                float left = side + (column * (cardWidth + gap));
                float right = left + cardWidth;
                rect.set(left, y, right, y + cardHeight);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(surface);
                canvas.drawRoundRect(rect, radius, radius, paint);

                rect.set(left, y, right, y + coverHeight);
                paint.setColor(strong);
                canvas.drawRoundRect(rect, radius, radius, paint);

                rect.set(right - dp(30), y + coverHeight - dp(17), right - dp(6), y + coverHeight - dp(8));
                paint.setColor(accent);
                canvas.drawRoundRect(rect, dp(3), dp(3), paint);
                rect.set(left + dp(6), y + coverHeight - dp(15), left + dp(32), y + coverHeight - dp(9));
                paint.setColor(surface);
                canvas.drawRoundRect(rect, dp(3), dp(3), paint);

                float barLeft = left + dp(6);
                float barWidth = cardWidth - dp(12);
                float infoTop = y + coverHeight + dp(8);
                rect.set(barLeft, infoTop, barLeft + (barWidth * 0.86f), infoTop + dp(6));
                paint.setColor(block);
                canvas.drawRoundRect(rect, dp(3), dp(3), paint);
                rect.set(barLeft, infoTop + dp(12), barLeft + (barWidth * 0.55f), infoTop + dp(18));
                canvas.drawRoundRect(rect, dp(3), dp(3), paint);
                float metaTop = infoTop + dp(28);
                rect.set(barLeft, metaTop, barLeft + (barWidth * 0.28f), metaTop + dp(4.5f));
                paint.setColor(accent);
                canvas.drawRoundRect(rect, dp(2.5f), dp(2.5f), paint);
                rect.set(barLeft + (barWidth * 0.78f), metaTop, barLeft + barWidth, metaTop + dp(4.5f));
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

    private void drawImmersive(Canvas canvas, int width, int height) {
        canvas.drawColor(0xFF050507);
        float progress = phase % 1f;
        float drag;
        if (progress < 0.16f) {
            drag = 0f;
        } else if (progress < 0.52f) {
            float t = (progress - 0.16f) / 0.36f;
            drag = t * t * (3f - (2f * t));
        } else {
            drag = 1f;
        }
        boolean portrait = (basePage & 1) == 0;
        float pageHeight = height;
        canvas.save();
        canvas.translate(0f, -drag * pageHeight);
        drawImmersivePage(canvas, width, height, portrait);
        canvas.restore();
        canvas.save();
        canvas.translate(0f, (1f - drag) * pageHeight);
        drawImmersivePage(canvas, width, height, !portrait);
        canvas.restore();
    }

    private void drawImmersivePage(Canvas canvas, int width, int height, boolean portrait) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF050507);
        canvas.drawRect(0f, 0f, width, height, paint);

        float videoLeft;
        float videoTop;
        float videoRight;
        float videoBottom;
        if (portrait) {
            float videoHeight = height - dp(16);
            float videoWidth = Math.min(width - dp(14), videoHeight * 9f / 16f);
            videoLeft = (width - videoWidth) / 2f;
            videoRight = videoLeft + videoWidth;
            videoTop = (height - videoHeight) / 2f;
            videoBottom = videoTop + videoHeight;
        } else {
            float videoWidth = width - dp(14);
            float videoHeight = videoWidth * 9f / 16f;
            videoLeft = (width - videoWidth) / 2f;
            videoRight = videoLeft + videoWidth;
            videoTop = (height - videoHeight) / 2f;
            videoBottom = videoTop + videoHeight;
        }
        rect.set(videoLeft, videoTop, videoRight, videoBottom);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(portrait ? 0xFF1F2E42 : 0xFF2C2638);
        canvas.drawRoundRect(rect, dp(10), dp(10), paint);

        float innerWidth = (videoRight - videoLeft) * 0.58f;
        float innerHeight = (videoBottom - videoTop) * (portrait ? 0.24f : 0.42f);
        float innerCx = (videoLeft + videoRight) / 2f;
        float innerCy = (videoTop + videoBottom) / 2f;
        rect.set(innerCx - (innerWidth / 2f), innerCy - (innerHeight / 2f),
            innerCx + (innerWidth / 2f), innerCy + (innerHeight / 2f));
        paint.setColor(portrait ? 0xFF2F425A : 0xFF41364F);
        canvas.drawRoundRect(rect, dp(10), dp(10), paint);

        playPath.reset();
        float triangle = dp(7f);
        playPath.moveTo(innerCx - (triangle * 0.55f), innerCy - triangle);
        playPath.lineTo(innerCx - (triangle * 0.55f), innerCy + triangle);
        playPath.lineTo(innerCx + triangle, innerCy);
        playPath.close();
        paint.setColor(0xCCFFFFFF);
        canvas.drawPath(playPath, paint);

        rect.set(videoLeft, videoTop, videoRight, videoBottom);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, dp(0.9f)));
        paint.setColor(portrait ? 0xFF3C5572 : 0xFF584A6A);
        canvas.drawRoundRect(rect, dp(10), dp(10), paint);
        paint.setStyle(Paint.Style.FILL);

        drawOrientationTag(canvas, portrait ? "竖屏" : "横屏", dp(12), dp(12),
            portrait ? 0xFF2F7BE0 : 0xFFD98A2B);

        float columnX = width - dp(22);
        float circleTop = height * 0.44f;
        paint.setColor(0xFF2B2B34);
        canvas.drawCircle(columnX, circleTop, dp(11), paint);
        float y = circleTop + dp(21);
        for (int i = 0; i < 4; i++) {
            float size = dp(15);
            rect.set(columnX - (size / 2f), y, columnX + (size / 2f), y + size);
            paint.setColor(0xFF202027);
            canvas.drawRoundRect(rect, dp(5), dp(5), paint);
            rect.set(columnX - dp(7), y + size + dp(3), columnX + dp(7), y + size + dp(6));
            paint.setColor(0xFF3A3A45);
            canvas.drawRoundRect(rect, dp(2), dp(2), paint);
            y += dp(34);
        }

        float titleLeft = dp(14);
        float titleTop = height - dp(74);
        rect.set(titleLeft, titleTop - dp(15), titleLeft + dp(34), titleTop - dp(6));
        paint.setColor(0xFF202027);
        canvas.drawRoundRect(rect, dp(4), dp(4), paint);
        rect.set(titleLeft, titleTop, titleLeft + (width * 0.58f), titleTop + dp(9));
        paint.setColor(0xFF2B2B34);
        canvas.drawRoundRect(rect, dp(4), dp(4), paint);
        rect.set(titleLeft, titleTop + dp(15), titleLeft + (width * 0.40f), titleTop + dp(24));
        paint.setColor(0xFF2B2B34);
        canvas.drawRoundRect(rect, dp(4), dp(4), paint);
        rect.set(titleLeft, titleTop + dp(32), titleLeft + dp(40), titleTop + dp(38));
        paint.setColor(0xFF3A3A45);
        canvas.drawRoundRect(rect, dp(3), dp(3), paint);
    }

    private void drawOrientationTag(Canvas canvas, String text, float left, float top, int background) {
        paint.setStyle(Paint.Style.FILL);
        paint.setTypeface(NativeTheme.titleTypeface());
        paint.setTextSize(dp(10f));
        paint.setTextAlign(Paint.Align.LEFT);
        float textWidth = paint.measureText(text);
        float height = dp(20f);
        float width = textWidth + dp(18f);
        rect.set(left, top, left + width, top + height);
        paint.setColor(background);
        canvas.drawRoundRect(rect, height / 2f, height / 2f, paint);
        Paint.FontMetrics metrics = paint.getFontMetrics();
        float baseline = top + (height / 2f) - ((metrics.ascent + metrics.descent) / 2f);
        paint.setColor(0xFFFFFFFF);
        canvas.drawText(text, left + dp(9f), baseline, paint);
    }

    private float dp(float value) {
        return NativeTheme.dp(getContext(), value);
    }
}
