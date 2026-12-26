package com.biibiagent.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.ScrollView;

/**
 * Shared draggable bottom-sheet root used by settings pickers and the favorite
 * folder picker. The sheet slides with translationY and settles or dismisses
 * with the same motion curve as the global chat drawer, with no scrim or
 * background dimming around the sheet.
 */
final class DrawerDragRoot extends FrameLayout {

    private final View sheet;
    private final ScrollView scroll;
    private final Runnable dismiss;
    private final float dismissDistance;
    private final float touchSlop;
    private ValueAnimator animator;
    private float downX;
    private float downY;
    private float dragStartTranslation;
    private boolean dragging;
    private boolean dismissing;
    private VelocityTracker tracker;
    private boolean blurPauseHeld;

    private void acquireBlurPause() {
        // Keep live blur sampling active for the frosted dialog drawer.
        blurPauseHeld = true;
    }

    private void releaseBlurPause() {
        blurPauseHeld = false;
    }

    @Override
    protected void onDetachedFromWindow() {
        releaseBlurPause();
        cancelAnimator();
        super.onDetachedFromWindow();
    }

    DrawerDragRoot(Context context, View sheet, ScrollView scroll, Runnable dismiss) {
        super(context);
        this.sheet = sheet;
        this.scroll = scroll;
        this.dismiss = dismiss;
        this.dismissDistance = NativeTheme.dp(context, 80f);
        this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setClickable(true);
        setBackgroundColor(0);
    }

    private void cancelAnimator() {
        if (animator != null) {
            ValueAnimator current = animator;
            animator = null;
            current.cancel();
        }
    }

    private void recycleTracker() {
        if (tracker != null) {
            tracker.recycle();
            tracker = null;
        }
    }

    /** Slide the sheet up from below the screen while fading the scrim in. */
    void animateIn() {
        cancelAnimator();
        acquireBlurPause();
        dismissing = false;
        dragging = false;
        recycleTracker();
        final float fromY = sheet.getHeight() > 0 ? sheet.getHeight() : getResources().getDisplayMetrics().heightPixels;
        sheet.setTranslationY(fromY);
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(DrawerMotion.OPEN_MS);
        animator.setInterpolator(DrawerMotion.easeOut());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = (Float) animation.getAnimatedValue();
                sheet.setTranslationY(fromY * (1f - t));
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (animator == animation) animator = null;
                if (cancelled) return;
                sheet.setTranslationY(0f);
            }
        });
        animator.start();
    }

    /** Slide the sheet down from its current position, then run the dismiss callback. */
    void dismissAnimated() {
        if (dismissing) return;
        dismissing = true;
        cancelAnimator();
        dragging = false;
        recycleTracker();
        final float fromY = Math.max(0f, sheet.getTranslationY());
        final float target = Math.max(1f, Math.max(sheet.getHeight(), getHeight()));
        float remaining = Math.max(0.05f, (target - fromY) / target);
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(DrawerMotion.durationFor(false, remaining));
        animator.setInterpolator(DrawerMotion.easeOut());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = (Float) animation.getAnimatedValue();
                sheet.setTranslationY(fromY + (target - fromY) * t);
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (animator == animation) animator = null;
                if (cancelled) return;
                if (dismiss != null) dismiss.run();
            }
        });
        animator.start();
    }

    private void springBack() {
        cancelAnimator();
        final float fromY = Math.max(0f, sheet.getTranslationY());
        float height = Math.max(1f, sheet.getHeight());
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(DrawerMotion.settleDuration(fromY / height));
        animator.setInterpolator(DrawerMotion.easeOut());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = (Float) animation.getAnimatedValue();
                sheet.setTranslationY(fromY * (1f - t));
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (animator == animation) animator = null;
                if (cancelled) return;
                sheet.setTranslationY(0f);
            }
        });
        animator.start();
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = event.getX();
            downY = event.getY();
            dragging = false;
            recycleTracker();
            return false;
        }
        if (action == MotionEvent.ACTION_MOVE && !dragging && !dismissing) {
            float dy = event.getY() - downY;
            float dx = event.getX() - downX;
            if (dy > touchSlop && dy > Math.abs(dx) * 1.15f
                && (scroll == null || scroll.getScrollY() <= 0)) {
                cancelAnimator();
                dragStartTranslation = Math.max(0f, sheet.getTranslationY());
                dragging = true;
                tracker = VelocityTracker.obtain();
                tracker.addMovement(event);
                return true;
            }
        }
        return super.onInterceptTouchEvent(event);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!dragging) return super.onTouchEvent(event);
        if (tracker != null) tracker.addMovement(event);
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_MOVE) {
            float dy = Math.max(0f, (event.getY() - downY) - touchSlop);
            float height = Math.max(1f, sheet.getHeight());
            float translation = Math.max(0f, Math.min(height, dragStartTranslation + dy));
            sheet.setTranslationY(translation);
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            float velocity = 0f;
            if (tracker != null) {
                tracker.computeCurrentVelocity(1000);
                velocity = tracker.getYVelocity();
            }
            float dy = Math.max(0f, event.getY() - downY);
            dragging = false;
            recycleTracker();
            boolean shouldDismiss = action == MotionEvent.ACTION_UP
                && (dy > dismissDistance || velocity > 800f
                || sheet.getTranslationY() > sheet.getHeight() * 0.35f);
            if (shouldDismiss) {
                dismissAnimated();
            } else {
                springBack();
            }
            return true;
        }
        return true;
    }
}
