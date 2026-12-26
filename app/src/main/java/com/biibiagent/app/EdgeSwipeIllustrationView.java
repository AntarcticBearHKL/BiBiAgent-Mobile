package com.biibiagent.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Large animated preview for the player's edge vertical swipe setting.
 * Portrait half-screen expands to full-screen while a finger drags down the
 * left edge, then a finger on the right edge drags up to return to half-screen.
 * In button mode it shows the bottom-right expand button instead.
 */
final class EdgeSwipeIllustrationView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final Drawable expandIcon;
    private final Drawable collapseIcon;
    private ValueAnimator animator;
    private float phase;
    private boolean buttonMode;

    EdgeSwipeIllustrationView(Context context) {
        super(context);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        Drawable expand = context.getDrawable(R.drawable.ic_player_fullscreen);
        if (expand != null) {
            expand = expand.mutate();
            expand.setTint(0xFFFFFFFF);
        }
        Drawable collapse = context.getDrawable(R.drawable.ic_player_collapse);
        if (collapse != null) {
            collapse = collapse.mutate();
            collapse.setTint(0xFFFFFFFF);
        }
        this.expandIcon = expand;
        this.collapseIcon = collapse;
    }

    void setButtonMode(boolean value) {
        if (this.buttonMode != value) {
            this.buttonMode = value;
            invalidate();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(3400L);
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

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;

        Context ctx = getContext();
        boolean dark = NativeTheme.isDark(ctx);
        int accent = NativeTheme.navBlue(ctx);
        float progress = phase % 1f;
        float stage;
        int side;
        float fingerT;
        float tapPhase = -1f;
        if (buttonMode) {
            if (progress < 0.18f) {
                stage = 0f;
                tapPhase = progress / 0.18f;
            } else if (progress < 0.36f) {
                stage = smooth((progress - 0.18f) / 0.18f);
            } else if (progress < 0.58f) {
                stage = 1f;
            } else if (progress < 0.76f) {
                stage = 1f - smooth((progress - 0.58f) / 0.18f);
                tapPhase = (progress - 0.58f) / 0.18f;
            } else {
                stage = 0f;
            }
            side = -1;
            fingerT = 0f;
        } else if (progress < 0.42f) {
            float t = progress / 0.42f;
            stage = smooth(t);
            side = 0;
            fingerT = t;
        } else if (progress < 0.54f) {
            stage = 1f;
            side = -1;
            fingerT = 0f;
        } else {
            float t = (progress - 0.54f) / 0.46f;
            stage = 1f - smooth(t);
            side = 1;
            fingerT = 1f - t;
        }

        int feedBg = NativeTheme.feedBackground(ctx);
        int surface = NativeTheme.card(ctx);
        int block = dark ? 0xFF24242A : 0xFFE8E8EE;
        int strong = dark ? 0xFF303038 : 0xFFD9D9E2;
        int meta = dark ? 0xFF303844 : 0xFFC6C6CF;
        int line = NativeTheme.hairline(ctx);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(feedBg);
        canvas.drawRect(0f, 0f, width, height, paint);

        float videoHeight = height * (0.44f + 0.56f * stage);
        if (videoHeight < height - dp(4f)) {
            drawDetailSkeleton(canvas, width, height, videoHeight, surface, block, strong, meta, line);
        }

        // Video surface.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF131A26);
        canvas.drawRect(0f, 0f, width, videoHeight, paint);
        paint.setColor(0xFF1B2638);
        rect.set(0f, 0f, width, videoHeight * 0.42f);
        canvas.drawRect(rect, paint);
        float vx = width / 2f;
        float vy = videoHeight * 0.46f;
        float playRadius = Math.max(dp(20f), Math.min(dp(33f), Math.min(width, videoHeight) * 0.16f));
        paint.setColor(0x38FFFFFF);
        canvas.drawCircle(vx, vy, playRadius, paint);
        path.reset();
        path.moveTo(vx - playRadius * 0.28f, vy - playRadius * 0.44f);
        path.lineTo(vx + playRadius * 0.50f, vy);
        path.lineTo(vx - playRadius * 0.28f, vy + playRadius * 0.44f);
        path.close();
        paint.setColor(0xE6FFFFFF);
        canvas.drawPath(path, paint);

        // Progress bar along the bottom of the video surface.
        float barLeft = dp(14f);
        float barRight = width - dp(14f);
        float barY = Math.max(dp(16f), videoHeight - dp(14f));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2.2f));
        paint.setColor(0x33FFFFFF);
        canvas.drawLine(barLeft, barY, barRight, barY, paint);
        paint.setColor(accent);
        canvas.drawLine(barLeft, barY, barLeft + (barRight - barLeft) * 0.38f, barY, paint);
        paint.setStyle(Paint.Style.FILL);

        if (buttonMode) {
            float buttonX = width - dp(22f);
            float buttonY = Math.max(dp(28f), videoHeight - dp(22f));
            float buttonRadius = dp(12f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x88000000);
            canvas.drawCircle(buttonX, buttonY, buttonRadius, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1.2f));
            paint.setColor(0x99FFFFFF);
            canvas.drawCircle(buttonX, buttonY, buttonRadius, paint);
            Drawable icon = stage >= 0.5f ? collapseIcon : expandIcon;
            if (icon != null) {
                int pad = Math.round(dp(5f));
                icon.setBounds(Math.round(buttonX - buttonRadius) + pad, Math.round(buttonY - buttonRadius) + pad,
                    Math.round(buttonX + buttonRadius) - pad, Math.round(buttonY + buttonRadius) - pad);
                icon.draw(canvas);
            }
            if (tapPhase >= 0f) {
                float pulse = Math.min(1f, tapPhase / 0.7f);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1.8f));
                paint.setColor(withAlpha(accent, Math.round(0xCC * (1f - pulse))));
                canvas.drawCircle(buttonX, buttonY, buttonRadius + dp(8f) * pulse, paint);
                float approach = tapPhase < 0.55f ? (1f - smooth(tapPhase / 0.55f)) : 0f;
                float fx = buttonX - dp(16f) * approach;
                float fy = buttonY + dp(19f) * approach;
                drawFinger(canvas, fx, fy, accent);
            }
            return;
        }

        float laneTop = dp(26f);
        float laneBottom = height - dp(24f);
        float leftX = dp(8f);
        float rightX = width - dp(8f);
        drawLane(canvas, leftX, laneTop, laneBottom, side == 0, accent);
        drawLane(canvas, rightX, laneTop, laneBottom, side == 1, accent);
        if (side >= 0) {
            float laneX = side == 0 ? leftX : rightX;
            float fingerY = laneTop + dp(12f) + (laneBottom - laneTop - dp(24f)) * fingerT;
            drawFinger(canvas, laneX, fingerY, accent);
        }
    }

    private void drawDetailSkeleton(Canvas canvas, int width, int height, float videoHeight,
                                    int surface, int block, int strong, int meta, int line) {
        float top = videoHeight + dp(12f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(strong);
        canvas.drawCircle(dp(25f), top + dp(12f), dp(11f), paint);
        paint.setColor(block);
        rect.set(dp(44f), top + dp(4f), width * 0.55f, top + dp(11f));
        canvas.drawRoundRect(rect, dp(3.5f), dp(3.5f), paint);
        rect.set(dp(44f), top + dp(18f), width * 0.36f, top + dp(23f));
        paint.setColor(meta);
        canvas.drawRoundRect(rect, dp(2.5f), dp(2.5f), paint);
        // Two small action pills on the right side of the author row.
        rect.set(width - dp(68f), top + dp(4f), width - dp(16f), top + dp(22f));
        paint.setColor(block);
        canvas.drawRoundRect(rect, dp(9f), dp(9f), paint);

        // Skeleton rows below.
        float rowTop = top + dp(40f);
        float rowHeight = dp(54f);
        float step = rowHeight + dp(9f);
        for (int i = 0; i < 3; i += 1) {
            float y = rowTop + i * step;
            if (y > height) break;
            rect.set(dp(12f), y, width - dp(12f), Math.min(height + dp(12f), y + rowHeight));
            paint.setColor(surface);
            canvas.drawRoundRect(rect, dp(10f), dp(10f), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, dp(0.6f)));
            paint.setColor(line);
            canvas.drawRoundRect(rect, dp(10f), dp(10f), paint);
            paint.setStyle(Paint.Style.FILL);
            rect.set(dp(19f), y + dp(7f), dp(59f), y + dp(47f));
            paint.setColor(strong);
            canvas.drawRoundRect(rect, dp(6f), dp(6f), paint);
            rect.set(dp(68f), y + dp(13f), width - dp(36f), y + dp(21f));
            paint.setColor(block);
            canvas.drawRoundRect(rect, dp(4f), dp(4f), paint);
            rect.set(dp(68f), y + dp(28f), width * 0.66f, y + dp(34f));
            paint.setColor(meta);
            canvas.drawRoundRect(rect, dp(3f), dp(3f), paint);
        }
    }

    private void drawLane(Canvas canvas, float cx, float top, float bottom, boolean active, int accent) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(active ? withAlpha(accent, 0x70) : withAlpha(accent, 0x30));
        rect.set(cx - dp(4f), top, cx + dp(4f), bottom);
        canvas.drawRoundRect(rect, dp(4f), dp(4f), paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.8f));
        paint.setColor(active ? accent : withAlpha(accent, 0xAA));
        path.reset();
        path.moveTo(cx - dp(2.4f), top + dp(7f));
        path.lineTo(cx, top + dp(2f));
        path.lineTo(cx + dp(2.4f), top + dp(7f));
        path.moveTo(cx - dp(2.4f), bottom - dp(7f));
        path.lineTo(cx, bottom - dp(2f));
        path.lineTo(cx + dp(2.4f), bottom - dp(7f));
        canvas.drawPath(path, paint);
    }

    private void drawFinger(Canvas canvas, float x, float y, int accent) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x33000000);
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
