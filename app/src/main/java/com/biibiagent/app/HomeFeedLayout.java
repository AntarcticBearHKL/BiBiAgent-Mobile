package com.biibiagent.app;

import android.content.Context;
import android.content.SharedPreferences;

/* JADX INFO: loaded from: classes3.dex */
final class HomeFeedLayout {
    static final int GRID = 1;
    static final int IMMERSIVE = 2;

    private static final String LEGACY_GRID_KEY = "home_grid";
    private static final String MODE_KEY = "home_feed_mode";
    private static final String FULLSCREEN_KEY = "home_douyin_fullscreen";
    private static final String STORY_KEY = "home_story_mode";

    static final int[] displayModes = {2, 1};
    static final String[] labels = {"抖音", "Bilibili"};
    static final String[] storyLabels = {"传统模式", "竖屏模式"};

    private HomeFeedLayout() {
    }

    /** true when the user chose 抖音模式 (even if its 全屏模式 switch is off). */
    static boolean isDouyin(Context context) {
        String value = NativeTheme.prefs(context).getString(MODE_KEY, "");
        return "douyin".equals(value) || "immersive".equals(value);
    }

    static boolean isBilibili(Context context) {
        return !isDouyin(context);
    }

    /** 抖音模式's own fullscreen toggle; defaults to on. */
    static boolean douyinFullscreen(Context context) {
        return NativeTheme.prefs(context).getBoolean(FULLSCREEN_KEY, true);
    }

    /** Effective feed layout after applying 抖音模式 + its 全屏模式 switch. */
    static int mode(Context context) {
        return isDouyin(context) && douyinFullscreen(context) ? IMMERSIVE : GRID;
    }

    /** Layout-mode API kept for settings/cycling; immersive maps to 抖音, grid to Bilibili. */
    static void setMode(Context context, int mode) {
        boolean immersive = mode == IMMERSIVE;
        SharedPreferences.Editor editor = NativeTheme.prefs(context).edit()
            .putString(MODE_KEY, immersive ? "douyin" : "bilibili")
            .putBoolean(LEGACY_GRID_KEY, !immersive);
        if (immersive) {
            editor.putBoolean(FULLSCREEN_KEY, true);
        }
        editor.apply();
    }

    /** Applies the fullscreen onboarding question answer. */
    static void applyChoice(Context context, boolean douyin, boolean fullscreen) {
        boolean immersive = douyin && fullscreen;
        NativeTheme.prefs(context).edit()
            .putString(MODE_KEY, douyin ? "douyin" : "bilibili")
            .putBoolean(FULLSCREEN_KEY, !douyin || fullscreen)
            .putBoolean(LEGACY_GRID_KEY, !immersive)
            .apply();
    }

    static void setDouyinFullscreen(Context context, boolean fullscreen) {
        boolean immersive = isDouyin(context) && fullscreen;
        NativeTheme.prefs(context).edit()
            .putBoolean(FULLSCREEN_KEY, fullscreen)
            .putBoolean(LEGACY_GRID_KEY, !immersive)
            .apply();
    }

    static boolean isGrid(Context context) {
        return mode(context) == GRID;
    }

    static boolean isImmersive(Context context) {
        return mode(context) == IMMERSIVE;
    }

    static int displayIndex(Context context) {
        return isDouyin(context) ? 0 : 1;
    }

    static int modeAtDisplayIndex(int index) {
        if (index < 0 || index >= displayModes.length) {
            return GRID;
        }
        return displayModes[index];
    }

    static String title(Context context) {
        return labels[displayIndex(context)];
    }

    static boolean isVerticalStory(Context context) {
        return "vertical".equals(NativeTheme.prefs(context).getString(STORY_KEY, ""));
    }

    static int storyIndex(Context context) {
        return isVerticalStory(context) ? 1 : 0;
    }

    static void setStoryIndex(Context context, int index) {
        NativeTheme.prefs(context).edit()
            .putString(STORY_KEY, index == 1 ? "vertical" : "traditional")
            .apply();
    }

    static String storyTitle(Context context) {
        return storyLabels[storyIndex(context)];
    }
}
