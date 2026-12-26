package com.biibiagent.app;

import android.content.Context;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/* JADX INFO: loaded from: classes3.dex */
final class SideLyingMode {
    private static final String KEY = "side_lying";
    private static final List<WeakReference<Listener>> listeners = new ArrayList();

    interface Listener {
        void onSideLyingChanged(boolean z);
    }

    private SideLyingMode() {
    }

    static boolean enabled(Context context) {
        return NativeTheme.prefs(context).getBoolean(KEY, false);
    }

    static void setEnabled(Context context, boolean value) {
        if (enabled(context) == value) {
            return;
        }
        NativeTheme.prefs(context).edit().putBoolean(KEY, value).apply();
        List<WeakReference<Listener>> copy = new ArrayList<>(listeners);
        for (WeakReference<Listener> reference : copy) {
            Listener listener = reference.get();
            if (listener == null) {
                listeners.remove(reference);
            } else {
                listener.onSideLyingChanged(value);
            }
        }
    }

    static void addListener(Listener listener) {
        listeners.add(new WeakReference<>(listener));
    }
}
