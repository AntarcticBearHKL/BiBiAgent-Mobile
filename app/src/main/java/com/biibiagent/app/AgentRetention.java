package com.biibiagent.app;

import android.content.Context;
import android.util.Log;
import java.io.File;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * AI conversation retention policy, mirroring the media cache TTL:
 * conversations expire after 3 days without updates and are swept at the next
 * idle moment (app backgrounded or home screen left untouched).
 */
final class AgentRetention {
    static final long TTL_MS = 3L * 24L * 60L * 60L * 1000L;
    static final String TTL_LABEL = "3 天";
    private static final String TAG = "BiiBiiAgentRetention";
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);

    private AgentRetention() {
    }

    static void runAsync(final Context context) {
        if (context == null) return;
        final Context app = context.getApplicationContext();
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                cleanupExpired(app);
            }
        }, "biibiagent-agent-retention");
        thread.setDaemon(true);
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
        thread.start();
    }

    /** Delete expired chats plus their images/workspaces and stale sidebar bundle caches. */
    static int cleanupExpired(Context context) {
        if (context == null || !RUNNING.compareAndSet(false, true)) return 0;
        try {
            Context app = context.getApplicationContext();
            AgentEngine engine = AgentEngine.sharedInstance();
            int removed = 0;
            if (engine != null) {
                removed = engine.cleanupExpiredChats(TTL_MS);
            }
            long cutoffMs = System.currentTimeMillis() - TTL_MS;
            int stale = pruneOldFiles(new File(app.getFilesDir(), "ai_sidebar"), cutoffMs, ".json")
                + pruneOldFiles(new File(app.getFilesDir(), "ai_frames"), cutoffMs, null);
            if (removed > 0 || stale > 0) {
                Log.i(TAG, "swept expired chats=" + removed + " cachedFiles=" + stale + " ttlMs=" + TTL_MS);
            }
            return removed;
        } catch (Throwable error) {
            Log.w(TAG, "retention sweep failed", error);
            return 0;
        } finally {
            RUNNING.set(false);
        }
    }

    /** Remove cached files under [dir] older than [cutoffMs] (optionally only one extension). */
    static int pruneOldFiles(File dir, long cutoffMs, String extension) {
        if (dir == null || !dir.isDirectory()) return 0;
        File[] files = dir.listFiles();
        if (files == null) return 0;
        int removed = 0;
        for (File file : files) {
            if (file == null) continue;
            String name = file.getName();
            if (file.isDirectory()) {
                if (file.lastModified() < cutoffMs) {
                    AgentStore.deleteTree(file);
                    removed += 1;
                }
                continue;
            }
            if (extension != null && !name.endsWith(extension)) continue;
            if (file.lastModified() < cutoffMs && file.delete()) removed += 1;
        }
        return removed;
    }
}
