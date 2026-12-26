package com.biibiagent.app;

import android.content.Context;
import android.os.Build;
import android.widget.FrameLayout;

/* JADX INFO: loaded from: classes3.dex */
final class SideLyingToggle {
    private SideLyingToggle() {
    }

    static void toggle(Context context, FrameLayout host) {
        boolean next = !SideLyingMode.enabled(context);
        SideLyingMode.setEnabled(context, next);
        if (host != null) {
            host.performHapticFeedback(Build.VERSION.SDK_INT >= 30 ? 16 : 1);
            SideLyingToast.show(context, host, next);
        }
    }
}
