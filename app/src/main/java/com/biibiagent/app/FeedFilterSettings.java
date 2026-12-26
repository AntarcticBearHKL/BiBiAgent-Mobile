package com.biibiagent.app;

import android.content.Context;
import java.util.ArrayList;
import java.util.List;

/* JADX INFO: loaded from: classes3.dex */
final class FeedFilterSettings {
    private static final String WATCHED_KEY = "feed_filter_watched";

    private FeedFilterSettings() {
    }

    static boolean filterWatched(Context context) {
        return NativeTheme.prefs(context).getBoolean(WATCHED_KEY, false);
    }

    static void setFilterWatched(Context context, boolean value) {
        NativeTheme.prefs(context).edit().putBoolean(WATCHED_KEY, value).apply();
    }

    static boolean isActive(Context context) {
        return filterWatched(context);
    }

    static List<VideoItem> filter(Context context, List<VideoItem> items) {
        if (!isActive(context)) {
            return items;
        }
        List<VideoItem> result = new ArrayList<>();
        boolean watched = filterWatched(context);
        for (VideoItem item : items) {
            if (item == null) continue;
            if (watched && (WatchStore.hasWatched(item.bvid)
                    || (item.cid > 0 && WatchStore.hasWatchedCid(item.cid)))) {
                continue;
            }
            result.add(item);
        }
        return result;
    }
}
