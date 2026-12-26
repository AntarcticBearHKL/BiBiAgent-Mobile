package com.biibiagent.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;

/* JADX INFO: loaded from: classes3.dex */
final class MultiFingerGesture {
    private static final long DOUBLE_TAP_WINDOW_MS = 500;
    private static final long LONG_PRESS_MS = 550;
    private static final long MAX_TAP_MS = 360;
    private static final long SUPPRESS_MS = 350;
    private boolean active;
    private boolean cancelChildPending;
    private final int holdSlop;
    private boolean invalid;
    private long lastTapAt;
    private final Listener listener;
    private final Runnable longPressRunnable;
    private int maxPointers;
    private boolean moved;
    private final Runnable suppressResetRunnable;
    private boolean suppressSingleTap;
    private int suppressToken;
    private boolean swallowing;
    private boolean tracking;
    private boolean triggered;
    private long twoFingerDownAt;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final float[] startX = new float[10];
    private final float[] startY = new float[10];

    interface Listener {
        void onTwoFingerGesture();
    }

    MultiFingerGesture(Context context, final Listener listener) {
        this.listener = listener;
        float density = context.getResources().getDisplayMetrics().density;
        this.holdSlop = Math.round(20.0f * density);
        this.longPressRunnable = new Runnable() {
        final MultiFingerGesture f$0 = MultiFingerGesture.this; // from class: com.biibiagent.app.MultiFingerGesture$$ExternalSyntheticLambda1
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$new$0(listener);
            }
        };
        this.suppressResetRunnable = new Runnable() {
        final MultiFingerGesture f$0 = MultiFingerGesture.this; // from class: com.biibiagent.app.MultiFingerGesture$$ExternalSyntheticLambda2
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$new$1();
            }
        };
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$0(Listener listener) {
        final MultiFingerGesture f$0 = MultiFingerGesture.this;
        if (!this.active || this.triggered) {
            return;
        }
        this.triggered = true;
        this.lastTapAt = 0L;
        if (listener != null) {
            listener.onTwoFingerGesture();
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$1() {
        final MultiFingerGesture f$0 = MultiFingerGesture.this;
        this.suppressSingleTap = false;
    }

    boolean onTouch(MotionEvent event) {
        boolean z = false;
        switch (event.getActionMasked()) {
            case 0:
                resetGesture();
                this.tracking = true;
                this.maxPointers = 1;
                recordStarts(event);
                return false;
            case 1:
                if (!this.tracking) {
                    return false;
                }
                this.handler.removeCallbacks(this.longPressRunnable);
                boolean consumed = this.swallowing;
                long now = event.getEventTime();
                if (!this.triggered && !this.invalid && !this.moved && this.maxPointers == 2 && this.twoFingerDownAt > 0 && now - this.twoFingerDownAt <= MAX_TAP_MS) {
                    z = true;
                }
                boolean tap = z;
                if (tap) {
                    if (this.lastTapAt > 0 && now - this.lastTapAt <= 500) {
                        this.lastTapAt = 0L;
                        if (this.listener != null) {
                            this.listener.onTwoFingerGesture();
                        }
                    } else {
                        this.lastTapAt = now;
                    }
                } else if (!this.triggered) {
                    this.lastTapAt = 0L;
                }
                scheduleSuppressReset();
                resetGesture();
                return consumed;
            case 2:
                if (!this.tracking) {
                    return false;
                }
                if (event.getPointerCount() > 2) {
                    this.invalid = true;
                    cancelHold();
                } else if (this.swallowing) {
                    int pointers = Math.min(event.getPointerCount(), 10);
                    for (int i = 0; i < pointers; i++) {
                        float dx = event.getX(i) - this.startX[i];
                        float dy = event.getY(i) - this.startY[i];
                        if (Math.hypot(dx, dy) > this.holdSlop) {
                            this.moved = true;
                            cancelHold();
                        }
                    }
                }
                return this.swallowing;
            case 3:
                this.lastTapAt = 0L;
                scheduleSuppressReset();
                resetGesture();
            case 4:
            default:
                return false;
            case 5:
                if (!this.tracking) {
                    return false;
                }
                this.maxPointers = Math.max(this.maxPointers, event.getPointerCount());
                if (event.getPointerCount() > 2) {
                    this.invalid = true;
                    cancelHold();
                    return this.swallowing;
                }
                recordStarts(event);
                if (event.getPointerCount() == 2) {
                    this.swallowing = true;
                    this.cancelChildPending = true;
                    this.suppressToken++;
                    this.suppressSingleTap = true;
                    this.handler.removeCallbacks(this.suppressResetRunnable);
                    if (!this.triggered) {
                        this.active = true;
                        this.twoFingerDownAt = event.getEventTime();
                        this.handler.removeCallbacks(this.longPressRunnable);
                        this.handler.postDelayed(this.longPressRunnable, LONG_PRESS_MS);
                    }
                    return true;
                }
                return this.swallowing;
            case 6:
                cancelHold();
                return this.swallowing;
        }
    }

    void cancel() {
        this.handler.removeCallbacks(this.longPressRunnable);
        this.handler.removeCallbacks(this.suppressResetRunnable);
        this.suppressToken++;
        this.suppressSingleTap = false;
        this.lastTapAt = 0L;
        resetGesture();
    }

    boolean isSuppressingTap() {
        return this.suppressSingleTap || this.swallowing;
    }

    boolean takeCancelRequest() {
        boolean value = this.cancelChildPending;
        this.cancelChildPending = false;
        return value;
    }

    private void scheduleSuppressReset() {
        this.suppressToken++;
        final int token = this.suppressToken;
        this.handler.removeCallbacks(this.suppressResetRunnable);
        this.handler.postDelayed(new Runnable() {
        final MultiFingerGesture f$0 = MultiFingerGesture.this; // from class: com.biibiagent.app.MultiFingerGesture$$ExternalSyntheticLambda0
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$scheduleSuppressReset$2(token);
            }
        }, SUPPRESS_MS);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$scheduleSuppressReset$2(int token) {
        if (token == this.suppressToken) {
            this.suppressSingleTap = false;
        }
    }

    private void cancelHold() {
        this.handler.removeCallbacks(this.longPressRunnable);
        this.active = false;
    }

    private void resetGesture() {
        this.handler.removeCallbacks(this.longPressRunnable);
        this.tracking = false;
        this.active = false;
        this.triggered = false;
        this.swallowing = false;
        this.cancelChildPending = false;
        this.invalid = false;
        this.moved = false;
        this.maxPointers = 0;
        this.twoFingerDownAt = 0L;
    }

    private void recordStarts(MotionEvent event) {
        int pointers = Math.min(event.getPointerCount(), 10);
        for (int i = 0; i < pointers; i++) {
            this.startX[i] = event.getX(i);
            this.startY[i] = event.getY(i);
        }
    }
}
