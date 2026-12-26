package com.biibiagent.app;

import android.animation.ObjectAnimator;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.TextView;

/* JADX INFO: shared desktop-style motion for the video action buttons. */
final class ActionMotion {
    static final int LIKE_PINK = NativeTheme.ACCENT;
    static final int ACTIVE_GOLD = 0xFFFFB027;

    private ActionMotion() {
    }

    static void like(View icon, TextView value) {
        if (icon == null) {
            return;
        }
        icon.animate().cancel();
        icon.setScaleX(0.58f);
        icon.setScaleY(0.58f);
        icon.setRotation(-14.0f);
        icon.animate().scaleX(1.0f).scaleY(1.0f).rotation(0.0f)
                .setDuration(360L)
                .setInterpolator(new OvershootInterpolator(3.4f))
                .start();
        bump(value);
    }

    static void favorite(View icon, TextView value, boolean active) {
        if (icon == null) {
            return;
        }
        icon.animate().cancel();
        icon.setScaleX(0.55f);
        icon.setScaleY(0.55f);
        icon.setRotation(0.0f);
        icon.animate().scaleX(1.0f).scaleY(1.0f)
                .setDuration(420L)
                .setInterpolator(new OvershootInterpolator(3.0f))
                .start();
        ObjectAnimator spin = ObjectAnimator.ofFloat(icon, "rotation", 0.0f, active ? 360.0f : -180.0f);
        spin.setDuration(520L);
        spin.setInterpolator(new DecelerateInterpolator());
        spin.start();
        bump(value);
    }

    static void share(View icon) {
        if (icon == null) {
            return;
        }
        icon.animate().cancel();
        icon.setRotation(0.0f);
        icon.setScaleX(0.82f);
        icon.setScaleY(0.82f);
        icon.animate().scaleX(1.18f).scaleY(1.18f).rotation(16.0f)
                .setDuration(120L)
                .withEndAction(new Runnable() {
                    @Override // java.lang.Runnable
                    public final void run() {
                        icon.animate().scaleX(1.0f).scaleY(1.0f).rotation(0.0f)
                                .setDuration(260L)
                                .setInterpolator(new OvershootInterpolator(3.0f))
                                .start();
                    }
                })
                .start();
    }

    static void coin(TextView value) {
        bump(value);
    }

    private static void bump(TextView value) {
        if (value == null) {
            return;
        }
        value.animate().cancel();
        value.setScaleX(0.72f);
        value.setScaleY(0.72f);
        value.animate().scaleX(1.0f).scaleY(1.0f)
                .setDuration(300L)
                .setInterpolator(new OvershootInterpolator(2.8f))
                .start();
    }
}
