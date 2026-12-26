package com.biibiagent.app;

import android.view.View;

/* JADX INFO: loaded from: classes3.dex */
final class Haptics {
    private Haptics() {
    }

    static void tap(View view) {
        if (view != null) {
            view.performHapticFeedback(4);
        }
    }

    static void medium(View view) {
        if (view != null) {
            view.performHapticFeedback(1);
        }
    }

    static void warning(View view) {
        if (view != null) {
            view.performHapticFeedback(0);
        }
    }
}
