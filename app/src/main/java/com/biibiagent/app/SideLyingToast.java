package com.biibiagent.app;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.lang.ref.WeakReference;

/* JADX INFO: loaded from: classes3.dex */
final class SideLyingToast {
    private static final long HOLD_MS = 1450;
    private static WeakReference<View> active = new WeakReference<>(null);

    private SideLyingToast() {
    }

    static void show(Context context, FrameLayout frameLayout, boolean enabled) {
        if (frameLayout == null) {
            return;
        }
        View previous = active.get();
        if (previous != null && (previous.getParent() instanceof FrameLayout)) {
            ((FrameLayout) previous.getParent()).removeView(previous);
        }
        final LinearLayout card = new LinearLayout(context);
        card.setOrientation(1);
        card.setGravity(17);
        card.setPadding(dp(context, 28.0f), dp(context, 18.0f), dp(context, 28.0f), dp(context, 18.0f));
        card.setMinimumWidth(dp(context, 210.0f));
        card.setMinimumHeight(dp(context, 64.0f));
        card.setAlpha(0.0f);
        card.setScaleX(0.9f);
        card.setScaleY(0.9f);
        card.setClickable(false);
        card.setFocusable(false);
        card.setElevation(dp(context, 12.0f));
        GradientDrawable background = NativeTheme.rounded(NativeTheme.isDark(context) ? -1811939328 : 1476395007, dp(context, 18.0f));
        card.setBackground(background);
        TextView title = new TextView(context);
        title.setText(enabled ? "侧躺模式" : "正常模式");
        title.setTextColor(enabled ? NativeTheme.navBlue(context) : -1);
        title.setTextSize(2, 16.0f);
        title.setTypeface(NativeTheme.titleTypeface());
        title.setGravity(17);
        title.setSingleLine(true);
        card.addView(title, new LinearLayout.LayoutParams(-2, -2));
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-2, -2);
        params.gravity = 17;
        frameLayout.addView(card, params);
        frameLayout.bringChildToFront(card);
        active = new WeakReference<>(card);
        card.animate().alpha(1.0f).scaleX(1.0f).scaleY(1.0f).setDuration(340L).setInterpolator(new OvershootInterpolator(0.9f)).start();
        card.postDelayed(new Runnable() {
            @Override // java.lang.Runnable
            public final void run() {
                SideLyingToast.lambda$show$1(card);
            }
        }, HOLD_MS);
    }

    static /* synthetic */ void lambda$show$1(final LinearLayout card) {
        if (active.get() != card) {
            return;
        }
        card.animate().alpha(0.0f).scaleX(0.96f).scaleY(0.96f).setDuration(220L).setInterpolator(new AccelerateInterpolator()).withEndAction(new Runnable() {
            @Override // java.lang.Runnable
            public final void run() {
                SideLyingToast.lambda$show$0(card);
            }
        }).start();
    }

    static /* synthetic */ void lambda$show$0(LinearLayout card) {
        if (card.getParent() instanceof FrameLayout) {
            ((FrameLayout) card.getParent()).removeView(card);
        }
        if (active.get() == card) {
            active = new WeakReference<>(null);
        }
    }

    private static int dp(Context context, float value) {
        return NativeTheme.dp(context, value);
    }
}
