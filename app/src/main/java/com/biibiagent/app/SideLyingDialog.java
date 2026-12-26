package com.biibiagent.app;

import android.app.Dialog;
import android.content.Context;
import android.view.MotionEvent;
import android.widget.FrameLayout;

/* JADX INFO: loaded from: classes3.dex */
final class SideLyingDialog extends Dialog {
    private final MultiFingerGesture gesture;
    private Runnable onBack;

    SideLyingDialog(Context context) {
        super(context);
        this.gesture = new MultiFingerGesture(context, new MultiFingerGesture.Listener() {
        final SideLyingDialog f$0 = SideLyingDialog.this; // from class: com.biibiagent.app.SideLyingDialog$$ExternalSyntheticLambda0
            @Override // com.biibiagent.app.MultiFingerGesture.Listener
            public final void onTwoFingerGesture() {
                this.f$0.toggle();
            }
        });
    }

    SideLyingDialog(Context context, int themeResId) {
        super(context, themeResId);
        this.gesture = new MultiFingerGesture(context, new MultiFingerGesture.Listener() {
        final SideLyingDialog f$0 = SideLyingDialog.this; // from class: com.biibiagent.app.SideLyingDialog$$ExternalSyntheticLambda0
            @Override // com.biibiagent.app.MultiFingerGesture.Listener
            public final void onTwoFingerGesture() {
                this.f$0.toggle();
            }
        });
    }

    void setOnBack(Runnable value) {
        this.onBack = value;
    }

    @Override // android.app.Dialog
    public void onBackPressed() {
        if (this.onBack != null) {
            this.onBack.run();
        } else {
            super.onBackPressed();
        }
    }

    @Override // android.app.Dialog
    public void show() {
        super.show();
    }

    @Override // android.app.Dialog, android.view.Window.Callback
    public boolean dispatchTouchEvent(MotionEvent event) {
        boolean swallow = this.gesture.onTouch(event);
        if (swallow) {
            if (this.gesture.takeCancelRequest()) {
                MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(3);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
                return true;
            }
            return true;
        }
        return super.dispatchTouchEvent(event);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void toggle() {
        if (getWindow() != null && (getWindow().getDecorView() instanceof FrameLayout)) {
            SideLyingToggle.toggle(getContext(), (FrameLayout) getWindow().getDecorView());
        }
    }
}
