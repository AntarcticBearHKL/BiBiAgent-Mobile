package com.biibiagent.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;

/** Small gesture map shown at the top of the full-screen player guide. */
final class FullscreenGuideGraphicView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final Drawable sideLyingIcon;
    private final Drawable collapseIcon;
    private final ValueAnimatorHolder animator = new ValueAnimatorHolder();
    private float phase;

    FullscreenGuideGraphicView(Context context) {
        super(context);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        this.sideLyingIcon = tintDrawable(context.getDrawable(R.drawable.ic_side_lying_on));
        this.collapseIcon = tintDrawable(context.getDrawable(R.drawable.ic_player_collapse));
    }

    private Drawable tintDrawable(Drawable d) {
        if (d == null) return null;
        Drawable copy = d.mutate();
        copy.setTint(0xFFFFFFFF);
        return copy;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        animator.start(this);
    }

    @Override
    protected void onDetachedFromWindow() {
        animator.stop();
        super.onDetachedFromWindow();
    }

    void setPhase(float value) {
        this.phase = value;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;
        float screenHeight = height - dp(10f);
        float screenWidth = Math.min(width - dp(22f), screenHeight * 1.72f);
        float left = (width - screenWidth) / 2f;
        float top = (height - screenHeight) / 2f;
        float right = left + screenWidth;
        float bottom = top + screenHeight;
        float radius = dp(14f);

        rect.set(left, top, right, bottom);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF131A26);
        canvas.drawRoundRect(rect, radius, radius, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, dp(0.8f)));
        paint.setColor(0x33FFFFFF);
        canvas.drawRoundRect(rect, radius, radius, paint);

        int accent = NativeTheme.navBlue(getContext());
        // Left edge (brightness) and right edge (volume) vertical lanes.
        drawEdgeLane(canvas, left + dp(13f), top + screenHeight * 0.25f, bottom - screenHeight * 0.25f,
            0x99FFFFFF, true);
        drawEdgeLane(canvas, right - dp(13f), top + screenHeight * 0.25f, bottom - screenHeight * 0.25f,
            0x99FFFFFF, false);
        drawSun(canvas, left + dp(36f), (top + bottom) / 2f, dp(7f), 0xD9FFFFFF);
        drawSpeaker(canvas, right - dp(37f), (top + bottom) / 2f, dp(7f), 0xD9FFFFFF);

        // Center long-press finger with pulsing ring and a 2x badge.
        float cx = (left + right) / 2f;
        float cy = (top + bottom) / 2f;
        float pulse = 0.5f + 0.5f * (float) Math.sin(phase * Math.PI * 2f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.6f));
        paint.setColor(withAlpha(accent, 0x40 + Math.round(0x90 * pulse)));
        canvas.drawCircle(cx, cy, dp(14f) + dp(7f) * pulse, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xF2FFFFFF);
        canvas.drawCircle(cx, cy, dp(8f), paint);
        paint.setColor(withAlpha(accent, 0xCC));
        canvas.drawCircle(cx, cy, dp(3.2f), paint);

        rect.set(cx - dp(14f), top + dp(8f), cx + dp(14f), top + dp(27f));
        paint.setColor(accent);
        canvas.drawRoundRect(rect, dp(9.5f), dp(9.5f), paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(dp(11.5f));
        paint.setTypeface(NativeTheme.titleTypeface());
        Paint.FontMetrics fm = paint.getFontMetrics();
        float baseline = (rect.top + rect.bottom) / 2f - (fm.ascent + fm.descent) / 2f;
        canvas.drawText("2×", cx, baseline, paint);

        // Mini bottom corner buttons.
        float buttonY = bottom - dp(23f);
        rect.set(left + dp(10f), buttonY, left + dp(32f), buttonY + dp(22f));
        drawMiniButton(canvas, rect, sideLyingIcon);
        rect.set(right - dp(32f), buttonY, right - dp(10f), buttonY + dp(22f));
        drawMiniButton(canvas, rect, collapseIcon);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setTypeface(null);
    }

    private void drawMiniButton(Canvas canvas, RectF bounds, Drawable icon) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x55FFFFFF);
        canvas.drawRoundRect(bounds, dp(7f), dp(7f), paint);
        if (icon != null) {
            int pad = Math.round(dp(4f));
            icon.setBounds(Math.round(bounds.left) + pad, Math.round(bounds.top) + pad,
                Math.round(bounds.right) - pad, Math.round(bounds.bottom) - pad);
            icon.draw(canvas);
        }
    }

    private void drawEdgeLane(Canvas canvas, float cx, float top, float bottom, int color, boolean left) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x332F7BE0);
        rect.set(cx - dp(4f), top, cx + dp(4f), bottom);
        canvas.drawRoundRect(rect, dp(4f), dp(4f), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.7f));
        paint.setColor(NativeTheme.navBlue(getContext()));
        path.reset();
        path.moveTo(cx - dp(2.2f), top + dp(5f));
        path.lineTo(cx, top);
        path.lineTo(cx + dp(2.2f), top + dp(5f));
        path.moveTo(cx - dp(2.2f), bottom - dp(5f));
        path.lineTo(cx, bottom);
        path.lineTo(cx + dp(2.2f), bottom - dp(5f));
        canvas.drawPath(path, paint);
    }

    private void drawSun(Canvas canvas, float cx, float cy, float radius, int color) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.5f));
        paint.setColor(color);
        canvas.drawCircle(cx, cy, radius * 0.48f, paint);
        for (int i = 0; i < 8; i += 1) {
            double angle = (Math.PI * 2d * i) / 8d;
            float cos = (float) Math.cos(angle);
            float sin = (float) Math.sin(angle);
            canvas.drawLine(cx + cos * radius * 0.72f, cy + sin * radius * 0.72f,
                cx + cos * radius, cy + sin * radius, paint);
        }
    }

    private void drawSpeaker(Canvas canvas, float cx, float cy, float size, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        path.reset();
        path.moveTo(cx - size * 0.9f, cy - size * 0.32f);
        path.lineTo(cx - size * 0.45f, cy - size * 0.32f);
        path.lineTo(cx + size * 0.05f, cy - size * 0.75f);
        path.lineTo(cx + size * 0.05f, cy + size * 0.75f);
        path.lineTo(cx - size * 0.45f, cy + size * 0.32f);
        path.lineTo(cx - size * 0.9f, cy + size * 0.32f);
        path.close();
        canvas.drawPath(path, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.5f));
        paint.setColor(color);
        rect.set(cx - size * 0.15f, cy - size * 0.5f, cx + size * 0.85f, cy + size * 0.5f);
        canvas.drawArc(rect, -42f, 84f, false, paint);
        rect.set(cx - size * 0.05f, cy - size * 0.9f, cx + size * 1.35f, cy + size * 0.9f);
        canvas.drawArc(rect, -38f, 76f, false, paint);
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    private float dp(float value) {
        return NativeTheme.dp(getContext(), value);
    }

    /** Tiny animation helper to keep the view self-contained. */
    private static final class ValueAnimatorHolder {
        private android.animation.ValueAnimator animator;

        void start(final FullscreenGuideGraphicView target) {
            stop();
            animator = android.animation.ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(2200L);
            animator.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            animator.setInterpolator(new android.view.animation.LinearInterpolator());
            animator.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(android.animation.ValueAnimator animation) {
                    target.setPhase((Float) animation.getAnimatedValue());
                }
            });
            animator.start();
        }

        void stop() {
            if (animator != null) {
                animator.cancel();
                animator = null;
            }
        }
    }
}
