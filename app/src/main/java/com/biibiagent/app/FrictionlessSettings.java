package com.biibiagent.app;

import android.content.Context;

/* JADX INFO: loaded from: classes3.dex */
final class FrictionlessSettings {
    static final float BASE_CRUISE_DP = 150.0f;
    private static final String ENABLED = "frictionless_feed";
    private static final String SPEED = "frictionless_speed";
    static final float SPEED_MAX = 3.0f;
    static final float SPEED_MIN = 0.5f;

    private FrictionlessSettings() {
    }

    static boolean enabled(Context context) {
        return NativeTheme.prefs(context).getBoolean(ENABLED, false);
    }

    static void setEnabled(Context context, boolean value) {
        NativeTheme.prefs(context).edit().putBoolean(ENABLED, value).apply();
    }

    static float multiplier(Context context) {
        float value = NativeTheme.prefs(context).getFloat(SPEED, 1.0f);
        return Math.max(0.5f, Math.min(SPEED_MAX, value));
    }

    static void setMultiplier(Context context, float value) {
        float clamped = Math.max(0.5f, Math.min(SPEED_MAX, value));
        NativeTheme.prefs(context).edit().putFloat(SPEED, clamped).apply();
    }

    static float cruiseDpPerSecond(Context context) {
        return multiplier(context) * BASE_CRUISE_DP;
    }

    static float cruisePxPerSecond(Context context) {
        return cruiseDpPerSecond(context) * context.getResources().getDisplayMetrics().density;
    }
}
