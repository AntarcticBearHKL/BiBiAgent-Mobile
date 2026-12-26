package com.biibiagent.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import org.json.JSONObject;

/**
 * Persistent local feed memory:
 *  - recently shown items: kept only to build the official Web last_showlist parameter;
 *  - disliked/hidden items: hard-filtered on the client.
 */
final class FeedSeenStore {
    private static final String PREFS = "biibiagent_feed_seen_v1";
    private static final String KEY_SHOWN = "shown";
    private static final String KEY_HIDDEN = "hidden";
    private static final long SHOWN_TTL_MS = 24L * 60L * 60L * 1000L;
    private static final long HIDDEN_TTL_MS = 30L * 24L * 60L * 60L * 1000L;
    private static final int MAX_SHOWN = 1500;
    private static final int MAX_HIDDEN = 800;

    private static final LinkedHashMap<String, Entry> shown = new LinkedHashMap<>();
    private static final LinkedHashMap<String, Entry> hidden = new LinkedHashMap<>();
    private static boolean initialized = false;
    private static SharedPreferences prefs;
    private static ExecutorService writer;

    private static final class Entry {
        long at;
        long aid;
        boolean followed;

        Entry(long at, long aid, boolean followed) {
            this.at = at;
            this.aid = aid;
            this.followed = followed;
        }
    }

    private FeedSeenStore() {
    }

    /** Parse the persisted shown/hidden JSON off the main thread before the first feed page arrives. */
    static void prewarm(final Context context) {
        if (context == null || initialized) return;
        final Context app = context.getApplicationContext();
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                init(app);
            }
        }, "biibiagent-feed-seen-load");
        thread.setDaemon(true);
        thread.start();
    }

    static synchronized void init(Context context) {
        if (initialized || context == null) return;
        initialized = true;
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, 0);
        loadMap(KEY_SHOWN, shown);
        loadMap(KEY_HIDDEN, hidden);
        prune(shown, SHOWN_TTL_MS, MAX_SHOWN);
        prune(hidden, HIDDEN_TTL_MS, MAX_HIDDEN);
    }

    private static void loadMap(String key, LinkedHashMap<String, Entry> target) {
        target.clear();
        try {
            String raw = prefs.getString(key, "");
            if (raw == null || raw.isEmpty()) return;
            JSONObject root = new JSONObject(raw);
            List<Map.Entry<String, Entry>> loaded = new ArrayList<>();
            Iterator<String> keys = root.keys();
            while (keys.hasNext()) {
                String name = keys.next();
                JSONObject value = root.optJSONObject(name);
                if (value == null) continue;
                loaded.add(new java.util.AbstractMap.SimpleImmutableEntry<>(name,
                    new Entry(value.optLong("at", 0L), value.optLong("aid", 0L),
                        value.optBoolean("followed", false))));
            }
            // JSONObject does not preserve insertion order; restore recency order by timestamp.
            java.util.Collections.sort(loaded, new java.util.Comparator<Map.Entry<String, Entry>>() {
                @Override
                public int compare(Map.Entry<String, Entry> a, Map.Entry<String, Entry> b) {
                    return Long.compare(a.getValue().at, b.getValue().at);
                }
            });
            for (Map.Entry<String, Entry> item : loaded) {
                target.put(item.getKey(), item.getValue());
            }
        } catch (Throwable ignored) {
        }
    }

    private static String keyOf(VideoItem item) {
        if (item == null) return "";
        if (item.bvid != null && !item.bvid.isEmpty()) return item.bvid;
        if (item.aid > 0) return "a" + item.aid;
        return "";
    }

    private static void prune(LinkedHashMap<String, Entry> map, long ttlMs, int max) {
        long cutoff = System.currentTimeMillis() - ttlMs;
        Iterator<Map.Entry<String, Entry>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            if (it.next().getValue().at < cutoff) it.remove();
        }
        while (map.size() > max) {
            Iterator<String> first = map.keySet().iterator();
            if (!first.hasNext()) break;
            first.next();
            first.remove();
        }
    }

    static synchronized boolean isHidden(Context context, VideoItem item) {
        init(context);
        String key = keyOf(item);
        if (key.isEmpty()) return false;
        Entry h = hidden.get(key);
        return h != null && System.currentTimeMillis() - h.at <= HIDDEN_TTL_MS;
    }

    static synchronized void markShown(Context context, VideoItem item) {
        init(context);
        String key = keyOf(item);
        if (key.isEmpty()) return;
        shown.remove(key);
        shown.put(key, new Entry(System.currentTimeMillis(), item.aid, item.isFollowed == 1));
        prune(shown, SHOWN_TTL_MS, MAX_SHOWN);
        persistAsync(KEY_SHOWN, shown);
    }

    static synchronized void markShown(Context context, List<VideoItem> items) {
        if (items == null || items.isEmpty()) return;
        init(context);
        for (VideoItem item : items) {
            String key = keyOf(item);
            if (key.isEmpty()) continue;
            shown.remove(key);
            shown.put(key, new Entry(System.currentTimeMillis(), item.aid, item.isFollowed == 1));
        }
        prune(shown, SHOWN_TTL_MS, MAX_SHOWN);
        persistAsync(KEY_SHOWN, shown);
    }

    static synchronized void markHidden(Context context, VideoItem item) {
        init(context);
        String key = keyOf(item);
        if (key.isEmpty()) return;
        long now = System.currentTimeMillis();
        hidden.remove(key);
        hidden.put(key, new Entry(now, item.aid, item.isFollowed == 1));
        shown.remove(key);
        shown.put(key, new Entry(now, item.aid, item.isFollowed == 1));
        prune(hidden, HIDDEN_TTL_MS, MAX_HIDDEN);
        prune(shown, SHOWN_TTL_MS, MAX_SHOWN);
        persistAsync(KEY_HIDDEN, hidden);
        persistAsync(KEY_SHOWN, shown);
    }

    /** Most recent shown aids (newest last) formatted as listed in official last_showlist. */
    static synchronized String buildWebLastShowList(Context context, int limit) {
        init(context);
        int max = Math.max(1, limit);
        List<Entry> entries = new ArrayList<>(shown.values());
        int start = Math.max(0, entries.size() - max);
        StringBuilder out = new StringBuilder();
        for (int i = start; i < entries.size(); i += 1) {
            Entry entry = entries.get(i);
            if (entry.aid <= 0) continue;
            if (out.length() > 0) out.append(',');
            out.append(entry.followed ? "av_n_" : "av_").append(entry.aid);
        }
        return out.toString();
    }

    static synchronized int shownCount(Context context) {
        init(context);
        return shown.size();
    }

    private static ExecutorService writer() {
        synchronized (FeedSeenStore.class) {
            if (writer == null) {
                writer = Executors.newSingleThreadExecutor(new ThreadFactory() {
                    @Override
                    public Thread newThread(Runnable task) {
                        Thread thread = new Thread(task, "biibiagent-feed-seen-save");
                        thread.setDaemon(true);
                        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                        return thread;
                    }
                });
            }
            return writer;
        }
    }

    private static void persistAsync(final String key, final LinkedHashMap<String, Entry> map) {
        if (prefs == null) return;
        try {
            writer().execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        JSONObject root = new JSONObject();
                        synchronized (FeedSeenStore.class) {
                            for (Map.Entry<String, Entry> e : map.entrySet()) {
                                JSONObject value = new JSONObject();
                                value.put("at", e.getValue().at);
                                value.put("aid", e.getValue().aid);
                                value.put("followed", e.getValue().followed);
                                root.put(e.getKey(), value);
                            }
                        }
                        SharedPreferences p = prefs;
                        if (p != null) p.edit().putString(key, root.toString()).apply();
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }
}
