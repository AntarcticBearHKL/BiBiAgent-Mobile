package com.biibiagent.app;

import android.content.Context;
import android.content.SharedPreferences;

/* JADX INFO: loaded from: classes3.dex */
final class DanmakuSettings {
    static final float AREA_MAX = 100.0f;
    static final float AREA_MIN = 5.0f;
    static final float AREA_STEP = 5.0f;
    static final float DEFAULT_AREA = 80.0f;
    static final float DEFAULT_OPACITY = 88.0f;
    static final float DEFAULT_SIZE = 100.0f;
    static final float DEFAULT_SPEED = 100.0f;
    /** Base size at 100%: the old 13sp default scaled by 120% is the new baseline. */
    static final float BASE_TEXT_SP = 15.6f;
    static final int WEIGHT_THIN = 0;
    static final int WEIGHT_REGULAR = 1;
    static final int WEIGHT_BOLD = 2;
    static final int DEFAULT_WEIGHT = WEIGHT_REGULAR;
    static final String[] WEIGHT_LABELS = {"细体", "常规", "粗体"};
    static final String KEY_AREA = "danmaku_area_percent";
    static final String KEY_ENABLED = "danmaku_enabled";
    static final String KEY_OPACITY = "danmaku_opacity";
    static final String KEY_SIZE = "danmaku_size";
    static final String KEY_SPEED = "danmaku_speed";
    static final String KEY_WEIGHT = "danmaku_weight";

    private DanmakuSettings() {
    }

    private static SharedPreferences prefs(Context context) {
        return NativeTheme.prefs(context);
    }

    static boolean enabled(Context context) {
        return prefs(context).getBoolean(KEY_ENABLED, true);
    }

    static void setEnabled(Context context, boolean value) {
        prefs(context).edit().putBoolean(KEY_ENABLED, value).apply();
    }

    static float opacity(Context context) {
        return clamp(prefs(context).getFloat(KEY_OPACITY, DEFAULT_OPACITY), 0.0f, 100.0f);
    }

    static void setOpacity(Context context, float value) {
        prefs(context).edit().putFloat(KEY_OPACITY, clamp(value, 0.0f, 100.0f)).apply();
    }

    static float size(Context context) {
        return clamp(prefs(context).getFloat(KEY_SIZE, 100.0f), 50.0f, 150.0f);
    }

    static void setSize(Context context, float value) {
        prefs(context).edit().putFloat(KEY_SIZE, clamp(value, 50.0f, 150.0f)).apply();
    }

    static float speed(Context context) {
        return clamp(prefs(context).getFloat(KEY_SPEED, 100.0f), 50.0f, 200.0f);
    }

    static void setSpeed(Context context, float value) {
        prefs(context).edit().putFloat(KEY_SPEED, clamp(value, 50.0f, 200.0f)).apply();
    }

    static float area(Context context) {
        return snapArea(prefs(context).getFloat(KEY_AREA, DEFAULT_AREA));
    }

    static void setArea(Context context, float value) {
        prefs(context).edit().putFloat(KEY_AREA, snapArea(value)).apply();
    }

    static int weight(Context context) {
        return clampInt(prefs(context).getInt(KEY_WEIGHT, DEFAULT_WEIGHT), WEIGHT_THIN, WEIGHT_BOLD);
    }

    static void setWeight(Context context, int value) {
        prefs(context).edit().putInt(KEY_WEIGHT, clampInt(value, WEIGHT_THIN, WEIGHT_BOLD)).apply();
    }

    static String weightLabel(int value) {
        return WEIGHT_LABELS[clampInt(value, WEIGHT_THIN, WEIGHT_BOLD)];
    }

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    static float snapArea(float value) {
        float clamped = clamp(value, 5.0f, 100.0f);
        return Math.round(clamped / 5.0f) * 5.0f;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
