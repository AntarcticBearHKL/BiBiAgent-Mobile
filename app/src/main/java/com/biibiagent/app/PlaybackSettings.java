package com.biibiagent.app;

import android.content.Context;

/* JADX INFO: loaded from: classes3.dex */
final class PlaybackSettings {
    static final String KEY_LOCK_SCREEN = "playback_lock_screen";
    static final String KEY_PIP = "playback_pip";
    static final String KEY_MODE_SWIPE = "playback_mode_swipe";
    static final String KEY_SEARCH_SWIPE = "feed_search_swipe";
    static final String KEY_SKIP_AD = "playback_skip_ad";

    private PlaybackSettings() {
    }

    static boolean pip(Context context) {
        return NativeTheme.prefs(context).getBoolean(KEY_PIP, true);
    }

    static void setPip(Context context, boolean value) {
        NativeTheme.prefs(context).edit().putBoolean(KEY_PIP, value).apply();
    }

    static boolean lockScreen(Context context) {
        return NativeTheme.prefs(context).getBoolean(KEY_LOCK_SCREEN, true);
    }

    static void setLockScreen(Context context, boolean value) {
        NativeTheme.prefs(context).edit().putBoolean(KEY_LOCK_SCREEN, value).apply();
    }

    static boolean modeSwipe(Context context) {
        return NativeTheme.prefs(context).getBoolean(KEY_MODE_SWIPE, true);
    }

    static void setModeSwipe(Context context, boolean value) {
        NativeTheme.prefs(context).edit().putBoolean(KEY_MODE_SWIPE, value).apply();
    }

    static boolean searchSwipe(Context context) {
        return NativeTheme.prefs(context).getBoolean(KEY_SEARCH_SWIPE, true);
    }

    static void setSearchSwipe(Context context, boolean value) {
        NativeTheme.prefs(context).edit().putBoolean(KEY_SEARCH_SWIPE, value).apply();
    }

    static boolean skipAd(Context context) {
        return NativeTheme.prefs(context).getBoolean(KEY_SKIP_AD, true);
    }

    static void setSkipAd(Context context, boolean value) {
        NativeTheme.prefs(context).edit().putBoolean(KEY_SKIP_AD, value).apply();
    }
}
