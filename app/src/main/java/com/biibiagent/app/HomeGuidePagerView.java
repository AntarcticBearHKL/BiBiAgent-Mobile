package com.biibiagent.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

/**
 * One full-screen onboarding surface with three horizontally sliding pages:
 * home mode choice (page 0), swipe-to-search setting (page 1) and frictionless
 * mode setting (page 2). All pages stay attached for the whole flow so moving
 * between them is a direct, seamless slide instead of closing one guide and
 * opening another.
 */
final class HomeGuidePagerView extends FrameLayout {
    interface Listener {
        void onFinish(HomeGuidePagerView view);
    }

    private static final int PAGE_COUNT = 3;

    private Listener listener;
    private final HomeModeGuideView modePage;
    private final HomeSearchGuideView searchPage;
    private final HomeFrictionlessGuideView frictionlessPage;
    private final int startPage;
    private final int touchSlop;

    private float pagePosition;
    private boolean dragging;
    private float downX;
    private float downY;
    private float downPage;
    private VelocityTracker velocityTracker;
    private ValueAnimator pageAnimator;
    private boolean finished;

    HomeGuidePagerView(Context context, int startPage, Listener listener) {
        super(context);
        this.listener = listener;
        this.startPage = Math.max(0, Math.min(PAGE_COUNT - 1, startPage));
        this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        this.pagePosition = this.startPage;
        setBackgroundColor(NativeTheme.background(context));
        setClipChildren(true);
        setClickable(true);
        setFocusable(true);

        modePage = new HomeModeGuideView(context, new HomeModeGuideView.Listener() {
            @Override
            public void onContinue(boolean douyin, boolean fullscreen) {
                if (finished) return;
                animatePageTo(1f);
            }
        });
        addView(modePage, new FrameLayout.LayoutParams(-1, -1));

        searchPage = new HomeSearchGuideView(context, new HomeSearchGuideView.Listener() {
            @Override
            public void onDone(HomeSearchGuideView view) {
                if (finished) return;
                animatePageTo(2f);
            }
        });
        addView(searchPage, new FrameLayout.LayoutParams(-1, -1));

        frictionlessPage = new HomeFrictionlessGuideView(context, new HomeFrictionlessGuideView.Listener() {
            @Override
            public void onDone(HomeFrictionlessGuideView view) {
                finishGuide();
            }
        });
        addView(frictionlessPage, new FrameLayout.LayoutParams(-1, -1));
    }

    boolean handleBack() {
        if (finished) return true;
        if (pagePosition >= 0.5f) {
            int current = Math.round(pagePosition);
            if (current > startPage) {
                animatePageTo(Math.max(0, current - 1));
            } else {
                finishGuide();
            }
            return true;
        }
        return modePage.handleBack();
    }

    private void finishGuide() {
        if (finished) return;
        finished = true;
        cancelPageAnimator();
        recycleVelocity();
        boolean douyin = modePage.isDouyinSelected();
        boolean fullscreen = modePage.isFullscreenEnabled();
        HomeFeedLayout.applyChoice(getContext(), douyin, fullscreen);
        if (listener != null) listener.onFinish(this);
    }

    void destroy() {
        finished = true;
        cancelPageAnimator();
        recycleVelocity();
        if (modePage != null) modePage.destroy();
        if (searchPage != null) searchPage.destroy();
        if (frictionlessPage != null) frictionlessPage.destroy();
        listener = null;
    }

    // -------------------------------------------------------------- page pager

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        if (finished) return true;
        int action = event.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                downPage = pagePosition;
                dragging = false;
                recycleVelocity();
                velocityTracker = VelocityTracker.obtain();
                velocityTracker.addMovement(event);
                return false;
            case MotionEvent.ACTION_MOVE: {
                float dx = event.getX() - downX;
                float dy = event.getY() - downY;
                if (!dragging && Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) * 1.15f) {
                    dragging = true;
                    cancelPageAnimator();
                    Haptics.tap(this);
                    return true;
                }
                if (velocityTracker != null) velocityTracker.addMovement(event);
                return false;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!dragging) recycleVelocity();
                return false;
            default:
                return false;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (finished) return true;
        int action = event.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                if (velocityTracker == null) {
                    downX = event.getX();
                    downY = event.getY();
                    downPage = pagePosition;
                    dragging = false;
                    velocityTracker = VelocityTracker.obtain();
                    velocityTracker.addMovement(event);
                }
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (velocityTracker != null) velocityTracker.addMovement(event);
                float dx = event.getX() - downX;
                float dy = event.getY() - downY;
                if (!dragging && Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) * 1.15f) {
                    dragging = true;
                    cancelPageAnimator();
                    Haptics.tap(this);
                }
                if (dragging) {
                    float width = Math.max(1f, getWidth());
                    float next = Math.max(0f, Math.min(PAGE_COUNT - 1, downPage - (dx / width)));
                    setPagePosition(next);
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                float velocityX = 0f;
                if (velocityTracker != null) {
                    velocityTracker.addMovement(event);
                    velocityTracker.computeCurrentVelocity(1000);
                    velocityX = velocityTracker.getXVelocity();
                }
                recycleVelocity();
                if (dragging) {
                    dragging = false;
                    int target = Math.max(0, Math.min(PAGE_COUNT - 1, Math.round(pagePosition)));
                    if (velocityX < -420f) {
                        target = Math.min(PAGE_COUNT - 1,
                            Math.max(0, (int) Math.floor(pagePosition + 0.0001f) + 1));
                    } else if (velocityX > 420f) {
                        target = Math.max(0,
                            Math.min(PAGE_COUNT - 1, (int) Math.ceil(pagePosition - 0.0001f) - 1));
                    }
                    animatePageTo(target);
                }
                return true;
            }
            default:
                return true;
        }
    }

    private void animatePageTo(final float target) {
        cancelPageAnimator();
        final float from = pagePosition;
        float clamped = Math.max(0f, Math.min(PAGE_COUNT - 1, target));
        if (Math.abs(clamped - from) < 0.001f) {
            setPagePosition(clamped);
            return;
        }
        pageAnimator = ValueAnimator.ofFloat(from, clamped);
        pageAnimator.setDuration(230L);
        pageAnimator.setInterpolator(new DecelerateInterpolator());
        pageAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                setPagePosition((Float) animation.getAnimatedValue());
            }
        });
        pageAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (pageAnimator == animation) pageAnimator = null;
            }
        });
        pageAnimator.start();
    }

    private void cancelPageAnimator() {
        if (pageAnimator != null) {
            pageAnimator.cancel();
            pageAnimator = null;
        }
    }

    private void setPagePosition(float value) {
        pagePosition = Math.max(0f, Math.min(PAGE_COUNT - 1, value));
        updatePagerTranslations();
    }

    private void updatePagerTranslations() {
        if (modePage == null || searchPage == null || frictionlessPage == null) return;
        float width = getWidth();
        if (width <= 0f) return;
        modePage.setTranslationX(-pagePosition * width);
        searchPage.setTranslationX((1f - pagePosition) * width);
        frictionlessPage.setTranslationX((2f - pagePosition) * width);
    }

    private void recycleVelocity() {
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        updatePagerTranslations();
    }
}
