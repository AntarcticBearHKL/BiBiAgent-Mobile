package com.biibiagent.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Map;

/** Per-page first-visit guide markers (one boolean per tour key). */
final class TutorialSettings {
    private static final String PREFIX = "page_tour_v2_";

    private TutorialSettings() {
    }

    static boolean seen(Context context, String key) {
        if (key == null || key.isEmpty()) return true;
        return prefs(context).getBoolean(PREFIX + key, false);
    }

    static void markSeen(Context context, String key) {
        if (key == null || key.isEmpty()) return;
        prefs(context).edit().putBoolean(PREFIX + key, true).apply();
    }

    static void markUnseen(Context context, String key) {
        if (key == null || key.isEmpty()) return;
        prefs(context).edit().remove(PREFIX + key).apply();
    }

    static void resetAll(Context context) {
        SharedPreferences prefs = prefs(context);
        SharedPreferences.Editor editor = prefs.edit();
        Map<String, ?> all = prefs.getAll();
        for (String name : all.keySet()) {
            if (name != null && name.startsWith(PREFIX)) {
                editor.remove(name);
            }
        }
        editor.remove("tutorial_done_v1");
        editor.apply();
    }

    private static SharedPreferences prefs(Context context) {
        return NativeTheme.prefs(context);
    }
}
