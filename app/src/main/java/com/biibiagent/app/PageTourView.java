package com.biibiagent.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Mask-style first-visit page guide. Instead of replacing the page, it lays a
 * translucent scrim over the REAL page, cuts a rounded spotlight around the
 * relevant control and shows a compact coach card next to it.
 *
 * The home (feed) guide is a gesture-only mask: nothing on the page can be
 * clicked; swiping up previews and expands the real bottom toolbar, and only
 * completing that swipe finishes the guide. Taps, other gestures and back do
 * not dismiss it.
 */
final class PageTourView extends FrameLayout {
    interface Listener {
        void onDismiss(String key);

        /** Home gesture: real-time toolbar expansion preview (0..1). */
        void onSwipeProgress(String key, float progress);

        /** Home gesture: swipe up confirmed; keep toolbar expanded and finish. */
        void onSwipeUp(String key);
    }

    static final class Step {
        final String title;
        final String detail;
        final View anchor;

        Step(String title, String detail, View anchor) {
            this.title = title == null ? "" : title;
            this.detail = detail == null ? "" : detail;
            this.anchor = anchor;
        }
    }

    static final String TOUR_FEED = "feed";
    static final String TOUR_DYNAMIC = "dynamic";
    static final String TOUR_AGENT = "agent";
    static final String TOUR_SETTINGS = "settings";
    static final String TOUR_PLAYER = "player";
    static final String TOUR_FAVORITES = "favorites";
    static final String TOUR_HISTORY = "history";
    static final String TOUR_WATCH_LATER = "watch_later";
    static final String TOUR_MESSAGES = "messages";
    static final String TOUR_MY = "my";

    static final String[] REPLAY_KEYS = {
        TOUR_FEED
    };

    private static final int SCRIM_COLOR = 0xB80B0B12;

    private final Context context;
    private final String key;
    private final String pageTitle;
    private final List<Step> steps;
    private final boolean gestureMode;
    private Listener listener;

    private final Paint scrimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path scrimPath = new Path();
    private final RectF holeRect = new RectF();
    private final RectF targetRect = new RectF();
    private final int padPx;
    private final int cornerPx;

    private LinearLayout bubble;
    private TextView bubbleKicker;
    private TextView bubbleCounter;
    private TextView bubbleTitle;
    private TextView bubbleDetail;
    private TextView bubblePrimary;
    private SwipeHintView swipeHint;

    private int stepIndex;
    private int readyStep = -1;
    private int retryCount;
    private boolean everShown;
    private boolean holeVisible;
    private boolean holeAnimating;
    private boolean dismissed;
    private boolean destroyed;
    private ValueAnimator holeAnimator;
    private ValueAnimator hintAnimator;
    private ValueAnimator expandAnimator;
    private float hintPhase;

    private View watchedAnchor;
    private final View.OnLayoutChangeListener anchorLayoutListener = new View.OnLayoutChangeListener() {
        @Override
        public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                   int oldLeft, int oldTop, int oldRight, int oldBottom) {
            if (readyStep < 0 || dismissed || destroyed) return;
            if (left == oldLeft && top == oldTop && right == oldRight && bottom == oldBottom) return;
            refreshAnchorGeometry();
        }
    };

    private final Runnable readyRetry = new Runnable() {
        @Override
        public void run() {
            if (destroyed || dismissed) return;
            attemptShowStep();
        }
    };

    // Home gesture state
    private float downX;
    private float downY;
    private float lastProgress;
    private boolean draggingGesture;
    private VelocityTracker velocityTracker;

    PageTourView(Context context, String key, String titleOverride, List<Step> inputSteps, Listener listener) {
        super(context);
        this.context = context;
        this.key = key == null ? "" : key.trim();
        String override = titleOverride == null ? "" : titleOverride.trim();
        this.pageTitle = override.isEmpty() ? replayLabel(this.key) : override;
        this.steps = new ArrayList<>();
        if (inputSteps != null) {
            this.steps.addAll(inputSteps);
        }
        if (this.steps.isEmpty()) {
            this.steps.add(new Step(this.pageTitle, "熟悉界面后就可以开始使用了。", null));
        }
        this.listener = listener;
        this.gestureMode = TOUR_FEED.equals(this.key);
        this.padPx = dp(8);
        this.cornerPx = dp(18);

        setBackgroundColor(0);
        setClickable(true);
        setFocusable(true);
        setWillNotDraw(false);
        setAlpha(0f);

        scrimPaint.setColor(SCRIM_COLOR);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(Math.max(dp(2.2f), 2f));
        ringPaint.setColor(NativeTheme.navBlue(context));
        glowPaint.setStyle(Paint.Style.STROKE);
        glowPaint.setStrokeWidth(dp(8));
        glowPaint.setColor(withAlpha(NativeTheme.navBlue(context), 0x42));
        badgePaint.setColor(NativeTheme.navBlue(context));
        badgeTextPaint.setColor(0xFFFFFFFF);
        badgeTextPaint.setTextSize(sp(11f));
        badgeTextPaint.setTypeface(NativeTheme.titleTypeface());
        badgeTextPaint.setTextAlign(Paint.Align.CENTER);

        buildBubble();
        if (gestureMode) {
            startHintAnimation();
        }
        postDelayed(readyRetry, 32L);
    }

    static String[] replayKeys() {
        return REPLAY_KEYS.clone();
    }

    static String replayLabel(String key) {
        switch (key == null ? "" : key) {
            case TOUR_FEED: return "首页视频流";
            case TOUR_DYNAMIC: return "动态";
            case TOUR_AGENT: return "Agent 对话";
            case TOUR_PLAYER: return "播放器";
            case TOUR_FAVORITES: return "收藏夹";
            case TOUR_HISTORY: return "播放历史";
            case TOUR_WATCH_LATER: return "稍后再看";
            case TOUR_MESSAGES: return "消息";
            case TOUR_MY: return "我的";
            case TOUR_SETTINGS: return "设置";
            default: return "界面指引";
        }
    }

    // ------------------------------------------------------------------ UI

    private void buildBubble() {
        bubble = new LinearLayout(context);
        bubble.setOrientation(LinearLayout.VERTICAL);
        if (gestureMode) {
            bubble.setGravity(Gravity.CENTER_HORIZONTAL);
            bubble.setPadding(dp(20), dp(18), dp(20), dp(20));
        } else {
            bubble.setPadding(dp(16), dp(14), dp(16), dp(14));
        }
        GradientDrawable bg = NativeTheme.rounded(NativeTheme.card(context), dp(22));
        bg.setStroke(Math.max(1, dp(0.8f)), NativeTheme.hairline(context));
        bubble.setBackground(bg);
        bubble.setElevation(dp(12));

        if (gestureMode) {
            bubbleTitle = label("", 19f, NativeTheme.foreground(context), true);
            bubbleTitle.setGravity(Gravity.CENTER);
            bubble.addView(bubbleTitle, new LinearLayout.LayoutParams(-1, -2));

            bubbleDetail = label("", 13.5f, NativeTheme.secondary(context), false);
            bubbleDetail.setGravity(Gravity.CENTER);
            bubbleDetail.setLineSpacing(dp(2f), 1.2f);
            LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(-1, -2);
            detailParams.topMargin = dp(6);
            bubble.addView(bubbleDetail, detailParams);

            swipeHint = new SwipeHintView(context);
            LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, dp(38));
            hp.topMargin = dp(6);
            bubble.addView(swipeHint, hp);
        } else {
            LinearLayout top = new LinearLayout(context);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            bubble.addView(top, new LinearLayout.LayoutParams(-1, -2));
            bubbleKicker = label("", 11.5f, NativeTheme.secondary(context), false);
            bubbleKicker.setSingleLine(true);
            bubbleKicker.setEllipsize(TextUtils.TruncateAt.END);
            top.addView(bubbleKicker, new LinearLayout.LayoutParams(0, -2, 1f));
            bubbleCounter = label("", 11.5f, NativeTheme.tertiary(context), false);
            bubbleCounter.setPadding(dp(8), 0, 0, 0);
            top.addView(bubbleCounter, new LinearLayout.LayoutParams(-2, -2));

            bubbleTitle = label("", 17f, NativeTheme.foreground(context), true);
            LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, -2);
            titleParams.topMargin = dp(10);
            bubble.addView(bubbleTitle, titleParams);

            bubbleDetail = label("", 13.5f, NativeTheme.secondary(context), false);
            bubbleDetail.setLineSpacing(dp(2.5f), 1.25f);
            LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(-1, -2);
            detailParams.topMargin = dp(6);
            bubble.addView(bubbleDetail, detailParams);

            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.topMargin = dp(14);
            bubble.addView(row, rp);

            TextView skip = label("跳过", 13f, NativeTheme.secondary(context), false);
            skip.setGravity(Gravity.CENTER);
            skip.setPadding(dp(8), dp(8), dp(8), dp(8));
            skip.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    Haptics.tap(v);
                    dismissTour();
                }
            });
            row.addView(skip, new LinearLayout.LayoutParams(-2, -2));
            View spacer = new View(context);
            row.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
            bubblePrimary = label("下一步", 13.5f, 0xFFFFFFFF, true);
            bubblePrimary.setGravity(Gravity.CENTER);
            bubblePrimary.setPadding(dp(20), dp(10), dp(20), dp(10));
            bubblePrimary.setBackground(NativeTheme.rounded(NativeTheme.navBlue(context), dp(20)));
            bubblePrimary.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    Haptics.tap(v);
                    advanceStep();
                }
            });
            row.addView(bubblePrimary, new LinearLayout.LayoutParams(-2, -2));
        }

        bubble.setVisibility(INVISIBLE);
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-2, -2);
        bp.gravity = Gravity.TOP | Gravity.START;
        addView(bubble, bp);
    }

    private void bindBubble(int index) {
        Step step = steps.get(index);
        bubbleTitle.setText(step.title);
        bubbleDetail.setText(step.detail);
        bubbleDetail.setVisibility(step.detail.isEmpty() ? GONE : VISIBLE);
        if (gestureMode) {
            return;
        }
        bubbleKicker.setText("新手指引 · " + pageTitle);
        bubbleCounter.setText((index + 1) + " / " + steps.size());
        if (bubblePrimary != null) {
            bubblePrimary.setText(index == steps.size() - 1 ? "开始使用" : "下一步");
        }
    }

    // -------------------------------------------------------------- geometry

    private void watchAnchor(View anchor) {
        if (watchedAnchor == anchor) return;
        if (watchedAnchor != null) {
            watchedAnchor.removeOnLayoutChangeListener(anchorLayoutListener);
        }
        watchedAnchor = anchor;
        if (watchedAnchor != null) {
            watchedAnchor.addOnLayoutChangeListener(anchorLayoutListener);
        }
    }

    /**
     * @return 1 = spotlight rect ready, 0 = anchor not laid out yet (retry),
     *         -1 = no usable anchor (hidden / absent; centered card fallback)
     */
    private int resolveState(View anchor, RectF out) {
        if (anchor == null) return -1;
        if (!anchor.isAttachedToWindow()) return 0;
        if (anchor.getWidth() <= 0 || anchor.getHeight() <= 0) return 0;
        if (!anchor.isShown()) return -1;
        int[] a = new int[2];
        int[] self = new int[2];
        anchor.getLocationInWindow(a);
        getLocationInWindow(self);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return 0;
        float left = a[0] - self[0] - padPx;
        float top = a[1] - self[1] - padPx;
        float right = a[0] - self[0] + anchor.getWidth() + padPx;
        float bottom = a[1] - self[1] + anchor.getHeight() + padPx;
        left = Math.max(dp(2), left);
        top = Math.max(dp(2), top);
        right = Math.min(w - dp(2), right);
        bottom = Math.min(h - dp(2), bottom);
        if (right - left < dp(24) || bottom - top < dp(24)) return -1;
        out.set(left, top, right, bottom);
        return 1;
    }

    private void attemptShowStep() {
        if (destroyed || dismissed) return;
        if (getWidth() <= 0 || getHeight() <= 0) {
            if (retryCount++ < 80) postDelayed(readyRetry, 32L);
            return;
        }
        if (stepIndex < 0 || stepIndex >= steps.size()) return;
        Step step = steps.get(stepIndex);
        watchAnchor(step.anchor);
        RectF rect = new RectF();
        int state = resolveState(step.anchor, rect);
        if (state == 0 && retryCount++ < 60) {
            postDelayed(readyRetry, 36L);
            return;
        }
        retryCount = 0;
        removeCallbacks(readyRetry);
        boolean animateHole = everShown && state == 1 && !holeRect.isEmpty() && !holeAnimating;
        holeVisible = state == 1;
        if (holeVisible) {
            targetRect.set(rect);
        } else {
            targetRect.setEmpty();
        }
        readyStep = stepIndex;
        bindBubble(stepIndex);
        refreshHole(animateHole);
        bubble.setVisibility(VISIBLE);
        bubble.animate().cancel();
        bubble.animate().alpha(1f).setDuration(180L).start();
        if (!everShown) {
            everShown = true;
            animate().cancel();
            animate().alpha(1f).setDuration(200L).start();
        }
    }

    private void refreshAnchorGeometry() {
        if (readyStep < 0 || destroyed || dismissed) return;
        Step step = steps.get(readyStep);
        RectF rect = new RectF();
        int state = resolveState(step.anchor, rect);
        if (state == 0) return;
        boolean visible = state == 1;
        holeVisible = visible;
        if (visible) {
            targetRect.set(rect);
        } else {
            targetRect.setEmpty();
        }
        if (!holeAnimating) {
            if (holeVisible) {
                holeRect.set(targetRect);
            } else {
                holeRect.setEmpty();
            }
        }
        positionBubble();
        invalidate();
    }

    private void refreshHole(boolean animate) {
        if (holeAnimator != null) {
            holeAnimator.cancel();
            holeAnimator = null;
        }
        holeAnimating = false;
        if (!holeVisible) {
            holeRect.setEmpty();
            positionBubble();
            invalidate();
            return;
        }
        if (!animate || holeRect.isEmpty() || holeRect.equals(targetRect)) {
            holeRect.set(targetRect);
            positionBubble();
            invalidate();
            return;
        }
        final float l0 = holeRect.left;
        final float t0 = holeRect.top;
        final float r0 = holeRect.right;
        final float b0 = holeRect.bottom;
        final float l1 = targetRect.left;
        final float t1 = targetRect.top;
        final float r1 = targetRect.right;
        final float b1 = targetRect.bottom;
        holeAnimating = true;
        holeAnimator = ValueAnimator.ofFloat(0f, 1f);
        holeAnimator.setDuration(260L);
        holeAnimator.setInterpolator(new DecelerateInterpolator(1.4f));
        holeAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = (Float) animation.getAnimatedValue();
                holeRect.set(
                    l0 + (l1 - l0) * t,
                    t0 + (t1 - t0) * t,
                    r0 + (r1 - r0) * t,
                    b0 + (b1 - b0) * t
                );
                positionBubble();
                invalidate();
            }
        });
        holeAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (holeAnimator == animation) {
                    holeAnimator = null;
                    holeAnimating = false;
                    if (holeVisible) {
                        holeRect.set(targetRect);
                    }
                    positionBubble();
                    invalidate();
                }
            }
        });
        holeAnimator.start();
    }

    private void positionBubble() {
        if (bubble == null) return;
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;
        int margin = dp(16);
        int bw = Math.min(width - dp(32), dp(gestureMode ? 264 : 356));
        if (bw <= 0) return;
        bubble.measure(
            MeasureSpec.makeMeasureSpec(bw, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        );
        int bh = bubble.getMeasuredHeight();
        int gap = dp(gestureMode ? 18 : 14);
        int top;
        if (holeVisible && !holeRect.isEmpty()) {
            int below = Math.round(holeRect.bottom) + gap;
            int above = Math.round(holeRect.top) - gap - bh;
            if (below + bh <= height - margin) {
                top = below;
            } else if (above >= margin) {
                top = above;
            } else {
                int roomBelow = height - margin - Math.round(holeRect.bottom) - gap;
                int roomAbove = Math.round(holeRect.top) - gap - margin;
                if (roomBelow >= roomAbove) {
                    top = height - margin - bh;
                } else {
                    top = margin;
                }
            }
        } else {
            top = Math.round((height - bh) / 2f + dp(8));
        }
        if (top < margin) top = margin;
        if (top + bh > height - margin) top = Math.max(margin, height - margin - bh);
        int left = Math.max(margin, Math.round((width - bw) / 2f));
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) bubble.getLayoutParams();
        if (params == null) {
            params = new FrameLayout.LayoutParams(bw, bh);
            params.gravity = Gravity.TOP | Gravity.START;
            params.leftMargin = left;
            params.topMargin = top;
            bubble.setLayoutParams(params);
            return;
        }
        if (params.width != bw || params.height != bh || params.leftMargin != left || params.topMargin != top) {
            params.width = bw;
            params.height = bh;
            params.leftMargin = left;
            params.topMargin = top;
            params.gravity = Gravity.TOP | Gravity.START;
            bubble.setLayoutParams(params);
        }
    }

    // ---------------------------------------------------------------- drawing

    @Override
    protected void dispatchDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w > 0 && h > 0) {
            scrimPath.reset();
            if (holeVisible && !holeRect.isEmpty()) {
                float r = Math.min(cornerPx, Math.min(holeRect.width(), holeRect.height()) / 2f);
                scrimPath.setFillType(Path.FillType.EVEN_ODD);
                scrimPath.addRect(0, 0, w, h, Path.Direction.CW);
                scrimPath.addRoundRect(holeRect, r, r, Path.Direction.CW);
                canvas.drawPath(scrimPath, scrimPaint);

                float breathe = 0.5f + 0.5f * (float) Math.sin(hintPhase * Math.PI * 2f);
                glowPaint.setAlpha(0x38 + Math.round(0x38 * breathe));
                canvas.drawRoundRect(holeRect, r, r, glowPaint);
                canvas.drawRoundRect(holeRect, r, r, ringPaint);
                if (!gestureMode && steps.size() > 1) {
                    drawStepBadge(canvas);
                }
            } else {
                scrimPath.setFillType(Path.FillType.WINDING);
                scrimPath.addRect(0, 0, w, h, Path.Direction.CW);
                canvas.drawPath(scrimPath, scrimPaint);
            }
        }
        super.dispatchDraw(canvas);
    }

    private void drawStepBadge(Canvas canvas) {
        float r = dp(13);
        float cx = holeRect.left + dp(14);
        float cy = holeRect.top;
        cx = Math.max(r + dp(4), Math.min(getWidth() - r - dp(4), cx));
        cy = Math.max(r + dp(4), Math.min(getHeight() - r - dp(4), cy));
        canvas.drawCircle(cx, cy, r, badgePaint);
        Paint.FontMetrics fm = badgeTextPaint.getFontMetrics();
        float baseline = cy - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(String.valueOf(stepIndex + 1), cx, baseline, badgeTextPaint);
    }

    // ------------------------------------------------------------------ touch

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        if (gestureMode) {
            return true;
        }
        return super.onInterceptTouchEvent(event);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (dismissed || destroyed) return true;
        if (gestureMode) return handleGestureTouch(event);
        return true; // block all interaction with the page underneath
    }

    private boolean handleGestureTouch(MotionEvent event) {
        if (expandAnimator != null) return true;
        int action = event.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                if (lastProgress > 0f && listener != null) {
                    listener.onSwipeProgress(key, 0f);
                }
                lastProgress = 0f;
                draggingGesture = false;
                bubble.animate().cancel();
                bubble.setTranslationY(0f);
                if (velocityTracker == null) {
                    velocityTracker = VelocityTracker.obtain();
                } else {
                    velocityTracker.clear();
                }
                velocityTracker.addMovement(event);
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (velocityTracker != null) velocityTracker.addMovement(event);
                float dx = event.getX() - downX;
                float dy = event.getY() - downY;
                if (!draggingGesture) {
                    float slop = dp(9);
                    if (Math.abs(dy) > slop && Math.abs(dy) > Math.abs(dx) * 1.15f) {
                        draggingGesture = true;
                        Haptics.tap(this);
                    }
                }
                if (draggingGesture) {
                    float travel = Math.max(dp(170), Math.min(getHeight() * 0.28f, dp(260)));
                    float progress = Math.max(0f, Math.min(1f, -dy / travel));
                    if (Math.abs(progress - lastProgress) > 0.002f) {
                        lastProgress = progress;
                        if (listener != null) listener.onSwipeProgress(key, progress);
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                float vy = 0f;
                if (velocityTracker != null) {
                    velocityTracker.addMovement(event);
                    velocityTracker.computeCurrentVelocity(1000);
                    vy = velocityTracker.getYVelocity();
                    velocityTracker.recycle();
                    velocityTracker = null;
                }
                if (action == MotionEvent.ACTION_CANCEL) {
                    draggingGesture = false;
                    if (lastProgress > 0f) {
                        lastProgress = 0f;
                        if (listener != null) listener.onSwipeProgress(key, 0f);
                    }
                    return true;
                }
                if (draggingGesture) {
                    draggingGesture = false;
                    if (lastProgress >= 0.34f || vy < -420f) {
                        autoExpandFromCurrent();
                    } else {
                        if (lastProgress > 0f) {
                            lastProgress = 0f;
                            if (listener != null) listener.onSwipeProgress(key, 0f);
                        }
                        pulseHint();
                    }
                } else if (vy < -650f) {
                    lastProgress = Math.max(lastProgress, 0.5f);
                    autoExpandFromCurrent();
                } else {
                    pulseHint();
                }
                return true;
            }
            default:
                return true;
        }
    }

    private void autoExpandFromCurrent() {
        if (dismissed || destroyed) return;
        final float from = lastProgress;
        if (from >= 0.995f) {
            completeSwipeUp();
            return;
        }
        if (expandAnimator != null) {
            expandAnimator.cancel();
            expandAnimator = null;
        }
        expandAnimator = ValueAnimator.ofFloat(from, 1f);
        expandAnimator.setDuration(170L);
        expandAnimator.setInterpolator(new DecelerateInterpolator());
        expandAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                if (destroyed || dismissed) return;
                lastProgress = (Float) animation.getAnimatedValue();
                if (listener != null) listener.onSwipeProgress(key, lastProgress);
            }
        });
        expandAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (expandAnimator == animation) {
                    expandAnimator = null;
                    if (!destroyed && !dismissed) completeSwipeUp();
                }
            }
        });
        expandAnimator.start();
    }

    private void completeSwipeUp() {
        if (dismissed || destroyed) return;
        dismissed = true;
        lastProgress = 1f;
        removeCallbacks(readyRetry);
        if (listener != null) listener.onSwipeUp(key);
    }

    private void pulseHint() {
        if (destroyed || dismissed || bubble == null) return;
        bubble.animate().cancel();
        bubble.animate().translationY(-dp(7)).setDuration(90L).withEndAction(new Runnable() {
            @Override
            public void run() {
                if (destroyed || dismissed || bubble == null) return;
                bubble.animate().translationY(0f).setDuration(140L).start();
            }
        }).start();
    }

    // ---------------------------------------------------------------- actions

    private void advanceStep() {
        if (dismissed || destroyed) return;
        if (stepIndex >= steps.size() - 1) {
            dismissTour();
            return;
        }
        goToStep(stepIndex + 1);
    }

    private void goToStep(int index) {
        if (destroyed || dismissed) return;
        stepIndex = Math.max(0, Math.min(index, steps.size() - 1));
        retryCount = 0;
        removeCallbacks(readyRetry);
        if (holeAnimator != null) {
            holeAnimator.cancel();
            holeAnimator = null;
        }
        holeAnimating = false;
        bubble.animate().cancel();
        bubble.setTranslationY(0f);
        bubble.setAlpha(0f);
        attemptShowStep();
    }

    private void dismissTour() {
        if (dismissed || destroyed) return;
        dismissed = true;
        removeCallbacks(readyRetry);
        if (gestureMode && lastProgress > 0f && listener != null) {
            lastProgress = 0f;
            listener.onSwipeProgress(key, 0f);
        }
        if (holeAnimator != null) {
            holeAnimator.cancel();
            holeAnimator = null;
        }
        holeAnimating = false;
        bubble.animate().cancel();
        animate().cancel();
        animate().alpha(0f).setDuration(140L).withEndAction(new Runnable() {
            @Override
            public void run() {
                if (!destroyed && listener != null) listener.onDismiss(key);
            }
        }).start();
    }

    /** Back key / gesture: previous step, or close on the first step. */
    boolean handleBack() {
        if (dismissed || destroyed) return true;
        if (gestureMode) {
            pulseHint();
            return true;
        }
        if (stepIndex > 0) {
            goToStep(stepIndex - 1);
            return true;
        }
        dismissTour();
        return true;
    }

    void destroy() {
        destroyed = true;
        listener = null;
        removeCallbacks(readyRetry);
        if (holeAnimator != null) {
            holeAnimator.cancel();
            holeAnimator = null;
        }
        holeAnimating = false;
        if (hintAnimator != null) {
            hintAnimator.cancel();
            hintAnimator = null;
        }
        if (expandAnimator != null) {
            expandAnimator.cancel();
            expandAnimator = null;
        }
        if (watchedAnchor != null) {
            watchedAnchor.removeOnLayoutChangeListener(anchorLayoutListener);
            watchedAnchor = null;
        }
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
        if (bubble != null) bubble.animate().cancel();
        animate().cancel();
    }

    // ---------------------------------------------------------------- layout

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && h > 0 && readyStep >= 0 && !destroyed && !dismissed) {
            refreshAnchorGeometry();
        }
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (readyStep >= 0 && !destroyed && !dismissed && !holeAnimating) {
            // Keep the bubble measured even when children were just laid out.
            positionBubble();
        }
    }

    // ------------------------------------------------------------------ misc

    private void startHintAnimation() {
        hintAnimator = ValueAnimator.ofFloat(0f, 1f);
        hintAnimator.setDuration(1600L);
        hintAnimator.setRepeatCount(ValueAnimator.INFINITE);
        hintAnimator.setInterpolator(new LinearInterpolator());
        hintAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                hintPhase = (Float) animation.getAnimatedValue();
                if (swipeHint != null) swipeHint.invalidate();
                if (gestureMode) invalidate();
            }
        });
        hintAnimator.start();
    }

    private int dp(float value) {
        return NativeTheme.dp(context, value);
    }

    private float sp(float value) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, getResources().getDisplayMetrics());
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    private TextView label(String text, float sizeSp, int color, boolean bold) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        tv.setTypeface(bold ? NativeTheme.titleTypeface() : NativeTheme.bodyTypeface());
        tv.setIncludeFontPadding(false);
        return tv;
    }

    private final class SwipeHintView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path arrow = new Path();

        SwipeHintView(Context c) {
            super(c);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(dp(2.4f));
            paint.setColor(NativeTheme.navBlue(c));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;
            float cx = w / 2f;
            float half = dp(12);
            float rise = h - dp(6);
            for (int i = 0; i < 3; i += 1) {
                float phase = ((i / 3f) + hintPhase) % 1f;
                float alpha = (float) Math.sin(phase * Math.PI);
                alpha = Math.max(0f, Math.min(1f, alpha));
                if (alpha <= 0.02f) continue;
                float y = h - dp(2) - phase * rise;
                arrow.reset();
                arrow.moveTo(cx - half, y + dp(5));
                arrow.lineTo(cx, y);
                arrow.lineTo(cx + half, y + dp(5));
                paint.setAlpha(Math.round(255f * alpha));
                canvas.drawPath(arrow, paint);
            }
        }
    }
}
