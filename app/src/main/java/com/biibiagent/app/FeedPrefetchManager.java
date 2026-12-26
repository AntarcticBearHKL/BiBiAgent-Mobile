package com.biibiagent.app;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;
import androidx.media3.common.MimeTypes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONObject;

/**
 * Single bounded background prefetcher for the grid feed.
 *
 * The whole feed queue is warmed strictly front-to-back by a fixed number of
 * daemon workers. Each worker resolves the signed play URL and downloads only
 * the startup prefix (video head + audio head) for one video before moving to
 * the next queue entry. Foreground playback and touch/click promotion use
 * separate paths and are never blocked by this queue.
 */
final class FeedPrefetchManager {
    private static final String TAG = "BiiBiiAgentPrefetch";
    static final int WORKER_THREADS = 2;

    private static final class Task {
        final VideoItem item;
        final String key;
        final int index;

        Task(VideoItem item, String key, int index) {
            this.item = item;
            this.key = key;
            this.index = index;
        }
    }

    private final Context context;
    private final BiliApi api;
    private final CookieStore cookies;
    private final Object lock = new Object();
    private final LinkedHashMap<String, Task> pending = new LinkedHashMap<>();
    private final Set<String> running = new HashSet<>();
    private final Set<String> activeKeys = new HashSet<>();
    private final Map<String, Integer> failures = new LinkedHashMap<>();
    private final Set<String> completed = new LinkedHashSet<>();
    private int qualityQn;
    private boolean paused = false;
    private boolean started = true;

    FeedPrefetchManager(Context context, BiliApi api, CookieStore cookies) {
        this.context = context.getApplicationContext();
        this.api = api;
        this.cookies = cookies;
        MediaProxy.get(this.context).setBackgroundPrefetchPaused(false);
        for (int i = 0; i < WORKER_THREADS; i++) {
            final int worker = i + 1;
            Thread thread = new Thread(new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                    workerLoop(worker);
                }
            }, "biibiagent-feed-prefetch-" + worker);
            thread.setDaemon(true);
            thread.start();
        }
    }

    void setQueue(List<VideoItem> items, int qn) {
        int quality = NativeTheme.clampQuality(qn);
        synchronized (this.lock) {
            if (!this.started) {
                return;
            }
            this.qualityQn = quality;
            LinkedHashMap<String, Task> next = new LinkedHashMap<>();
            Set<String> nextActive = new HashSet<>();
            int count = items == null ? 0 : items.size();
            for (int i = 0; i < count; i++) {
                VideoItem item = items.get(i);
                if (item == null || item.bvid == null || item.bvid.isEmpty() || item.epId > 0) {
                    continue;
                }
                String key = item.bvid + ":" + quality;
                if (this.completed.contains(key) || next.containsKey(key)) {
                    continue;
                }
                nextActive.add(key);
                if (this.running.contains(key)) {
                    continue;
                }
                next.put(key, new Task(item, key, i));
            }
            this.pending.clear();
            this.pending.putAll(next);
            this.activeKeys.clear();
            this.activeKeys.addAll(nextActive);
            Iterator<String> failed = this.failures.keySet().iterator();
            while (failed.hasNext()) {
                if (!this.activeKeys.contains(failed.next())) {
                    failed.remove();
                }
            }
            this.lock.notifyAll();
        }
    }

    void pause() {
        setPaused(true);
    }

    void resume() {
        setPaused(false);
    }

    private void setPaused(boolean value) {
        synchronized (this.lock) {
            if (!this.started) {
                return;
            }
            this.paused = value;
            if (!value) {
                this.lock.notifyAll();
            }
        }
        MediaProxy.get(this.context).setBackgroundPrefetchPaused(value);
    }

    void shutdown() {
        synchronized (this.lock) {
            this.started = false;
            this.paused = true;
            this.pending.clear();
            this.activeKeys.clear();
            this.lock.notifyAll();
        }
        MediaProxy.get(this.context).setBackgroundPrefetchPaused(true);
    }

    private void workerLoop(int worker) {
        while (true) {
            Task task;
            int qn;
            synchronized (this.lock) {
                while (this.started && (this.paused || this.pending.isEmpty())) {
                    try {
                        this.lock.wait();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
                if (!this.started) {
                    return;
                }
                Iterator<Map.Entry<String, Task>> iterator = this.pending.entrySet().iterator();
                Map.Entry<String, Task> first = iterator.next();
                task = first.getValue();
                iterator.remove();
                this.running.add(task.key);
                qn = this.qualityQn;
            }
            int result = process(task, qn, worker);
            synchronized (this.lock) {
                this.running.remove(task.key);
                if (result == 0) {
                    this.failures.remove(task.key);
                    markCompletedLocked(task.key);
                } else if (this.started && this.activeKeys.contains(task.key)) {
                    if (result == 1) {
                        putFirstLocked(task);
                    } else {
                        int attempts = this.failures.containsKey(task.key)
                                ? this.failures.get(task.key).intValue() : 0;
                        attempts++;
                        this.failures.put(task.key, Integer.valueOf(attempts));
                        if (attempts <= 1) {
                            putFirstLocked(task);
                        }
                    }
                }
                if (result == 2 && this.started && !this.paused) {
                    try {
                        this.lock.wait(700L);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
                this.lock.notifyAll();
            }
        }
    }

    private void putFirstLocked(Task task) {
        LinkedHashMap<String, Task> next = new LinkedHashMap<>();
        next.put(task.key, task);
        next.putAll(this.pending);
        this.pending.clear();
        this.pending.putAll(next);
    }

    private void markCompletedLocked(String key) {
        this.completed.remove(key);
        this.completed.add(key);
        if (this.completed.size() > 512) {
            Iterator<String> iterator = this.completed.iterator();
            if (iterator.hasNext()) {
                iterator.next();
                iterator.remove();
            }
        }
    }

    private int process(Task task, int qn, int worker) {
        if (isPaused()) {
            return 1;
        }
        long startedAt = SystemClock.elapsedRealtime();
        JSONObject value = this.api.resolvePlayForPrefetch(task.item, qn);
        if (isPaused()) {
            return 1;
        }
        if (value == null) {
            Log.w(TAG, "feedPrefetch playurl failed idx=" + task.index + " bvid=" + task.item.bvid);
            return 2;
        }
        String video = value.optString("url", value.optString("remote", ""));
        String audio = value.optString(MimeTypes.BASE_TYPE_AUDIO, "");
        if (video.isEmpty()) {
            return 2;
        }
        Log.i(TAG, "feedPrefetch start worker=" + worker + " idx=" + task.index + " bvid=" + task.item.bvid);
        boolean ok = MediaProxy.get(this.context).prefetchStartupSync(
                video, audio, MediaProxy.mediaHeaders(this.cookies), value);
        if (isPaused()) {
            return 1;
        }
        long elapsed = SystemClock.elapsedRealtime() - startedAt;
        if (ok) {
            Log.i(TAG, "feedPrefetch done worker=" + worker + " idx=" + task.index
                    + " bvid=" + task.item.bvid + " " + elapsed + "ms");
        } else {
            Log.w(TAG, "feedPrefetch prefix failed worker=" + worker + " idx=" + task.index
                    + " bvid=" + task.item.bvid + " " + elapsed + "ms");
        }
        return ok ? 0 : 2;
    }

    private boolean isPaused() {
        synchronized (this.lock) {
            return this.paused || !this.started;
        }
    }
}
