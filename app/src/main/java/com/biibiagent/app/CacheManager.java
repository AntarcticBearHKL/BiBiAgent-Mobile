package com.biibiagent.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;
import com.bumptech.glide.Glide;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/* JADX INFO: disk cache budgets and sweeps for media segments, images and play URLs. */
final class CacheManager {
    static final long MB = 1024L * 1024L;
    static final long LOCAL_CAP = 512L * MB;
    static final long LOCAL_TTL = 3L * 24L * 60L * 60L * 1000L;
    static final long LOCAL_LOW_CAP = 256L * MB;
    static final long LOCAL_LOW_TTL = 24L * 60L * 60L * 1000L;
    private static final long PLAY_TTL = 90L * 60L * 1000L;
    private static final int PLAY_MAX = 256;
    private static final String RESET_KEY = "cache_reset_v246";
    private static final String TAG = "BiiBiiAgentCache";

    private CacheManager() {
    }

    static File localMediaDir(Context context) {
        return new File(context.getCacheDir(), "local-media");
    }

    static File glideDir(Context context) {
        return new File(context.getCacheDir(), "glide-image-cache");
    }

    static File playCacheDir(Context context) {
        return new File(context.getCacheDir(), "play-cache");
    }

    static File webViewDir(Context context) {
        return new File(context.getApplicationInfo().dataDir, "app_webview");
    }

    static long localMediaSize(Context context) {
        return dirSize(localMediaDir(context));
    }

    static long glideSize(Context context) {
        return dirSize(glideDir(context));
    }

    static long playCacheSize(Context context) {
        return dirSize(playCacheDir(context));
    }

    static long webViewSize(Context context) {
        return dirSize(webViewDir(context));
    }

    static long totalSize(Context context) {
        return localMediaSize(context) + glideSize(context) + playCacheSize(context);
    }

    static String format(long bytes) {
        if (bytes >= 1024L * MB) {
            return String.format(Locale.CHINA, "%.2f GB", bytes / (1024.0d * MB));
        }
        if (bytes >= MB) {
            return String.format(Locale.CHINA, "%.1f MB", bytes / (1024.0d * MB));
        }
        return String.format(Locale.CHINA, "%.0f KB", bytes / 1024.0d);
    }

    static void oneTimeResetIfNeeded(final Context context) {
        final Context app = context.getApplicationContext();
        final SharedPreferences prefs = NativeTheme.prefs(app);
        if (prefs.getBoolean(RESET_KEY, false)) {
            startupTrim(app);
            return;
        }
        try {
            Glide.get(app);
        } catch (Throwable th) {
            Log.w(TAG, "Glide init failed", th);
        }
        new Thread(new Runnable() {
            @Override // java.lang.Runnable
            public final void run() {
                long before = totalSize(app);
                boolean ok = true;
                try {
                    Set<String> active = MediaProxy.activeLocalMediaFiles();
                    deleteLocalMedia(app, active);
                    Glide.get(app).clearDiskCache();
                    deleteContents(playCacheDir(app));
                    prefs.edit().putBoolean(RESET_KEY, true).apply();
                } catch (Throwable th) {
                    ok = false;
                    Log.w(TAG, "one-time reset failed", th);
                }
                final long after = totalSize(app);
                final boolean done = ok;
                final long freed = Math.max(0L, before - after);
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override // java.lang.Runnable
                    public final void run() {
                        Toast.makeText(app, done ? "已清理旧缓存 " + format(freed) : "缓存清理未完成，下次启动会重试", Toast.LENGTH_LONG).show();
                    }
                });
                Log.i(TAG, "one-time reset done=" + done + " before=" + before + " after=" + after);
                startupTrim(app);
            }
        }, "biibiagent-cache-reset").start();
    }

    static void startupTrim(final Context context) {
        final Context app = context.getApplicationContext();
        new Thread(new Runnable() {
            @Override // java.lang.Runnable
            public final void run() {
                trimLocalMedia(app, LOCAL_CAP, LOCAL_TTL);
                trimPlayCache(app);
                Log.i(TAG, "startup trim local=" + localMediaSize(app) + " glide=" + glideSize(app) + " play=" + playCacheSize(app));
            }
        }, "biibiagent-cache-trim").start();
    }

    static void trimInBackground(final Context context, final boolean aggressive) {
        final Context app = context.getApplicationContext();
        new Thread(new Runnable() {
            @Override // java.lang.Runnable
            public final void run() {
                trimLocalMedia(app, aggressive ? LOCAL_LOW_CAP : LOCAL_CAP, aggressive ? LOCAL_LOW_TTL : LOCAL_TTL);
                trimPlayCache(app);
            }
        }, "biibiagent-cache-low").start();
    }

    private static boolean isCurrentTrackName(String name) {
        if (name == null || !name.startsWith("track-")) {
            return false;
        }
        if (name.length() < 42 || name.charAt(38) != '-') {
            return false;
        }
        for (int i = 6; i < 38; i++) {
            char c = name.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!hex) {
                return false;
            }
        }
        int end = name.indexOf('.', 39);
        if (end <= 39) {
            return false;
        }
        for (int i = 39; i < end; i++) {
            char c = name.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        String suffix = name.substring(end);
        return ".bin".equals(suffix) || ".bin.done".equals(suffix) || ".bin.full".equals(suffix);
    }

    static void trimLocalMedia(Context context, long maxBytes, long maxAgeMs) {
        File dir = localMediaDir(context);
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        // Remove files written by the legacy weak-hash naming scheme.
        for (File file : files) {
            String legacyName = file.getName();
            if (legacyName.startsWith("track-") && !isCurrentTrackName(legacyName)) {
                file.delete();
            }
        }
        Set<String> active = MediaProxy.activeLocalMediaFiles();
        long now = System.currentTimeMillis();
        List<File> bins = new ArrayList<>();
        long total = 0L;
        for (File file : files) {
            if (file.getName().endsWith(".bin")) {
                bins.add(file);
                total += file.length();
            }
        }
        for (File file : files) {
            if (!file.getName().endsWith(".done")) {
                continue;
            }
            String base = file.getName().substring(0, file.getName().length() - 5);
            File bin = new File(dir, base);
            if (!bin.exists() || (!active.contains(base) && now - file.lastModified() > maxAgeMs)) {
                file.delete();
            }
        }
        Collections.sort(bins, new Comparator<File>() {
            @Override // java.util.Comparator
            public final int compare(File a, File b) {
                return Long.compare(a.lastModified(), b.lastModified());
            }
        });
        for (File bin : bins) {
            if (!bin.exists() || active.contains(bin.getName())) {
                continue;
            }
            if (now - bin.lastModified() > maxAgeMs) {
                total -= bin.length();
                deletePair(dir, bin);
            }
        }
        for (File bin : bins) {
            if (total <= maxBytes) {
                break;
            }
            if (!bin.exists() || active.contains(bin.getName())) {
                continue;
            }
            total -= bin.length();
            deletePair(dir, bin);
        }
    }

    static void trimPlayCache(Context context) {
        File dir = playCacheDir(context);
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        long now = System.currentTimeMillis();
        List<File> json = new ArrayList<>();
        for (File file : files) {
            if (!file.getName().endsWith(".json")) {
                continue;
            }
            if (now - file.lastModified() > PLAY_TTL) {
                file.delete();
            } else {
                json.add(file);
            }
        }
        if (json.size() > PLAY_MAX) {
            Collections.sort(json, new Comparator<File>() {
                @Override // java.util.Comparator
                public final int compare(File a, File b) {
                    return Long.compare(a.lastModified(), b.lastModified());
                }
            });
            for (int i = 0; i < json.size() - PLAY_MAX; i++) {
                json.get(i).delete();
            }
        }
    }

    static void clearAllCaches(Context context, final Runnable done) {
        final Context app = context.getApplicationContext();
        new Thread(new Runnable() {
            @Override // java.lang.Runnable
            public final void run() {
                Set<String> active = MediaProxy.activeLocalMediaFiles();
                deleteLocalMedia(app, active);
                try {
                    Glide.get(app).clearDiskCache();
                } catch (Throwable th) {
                    Log.w(TAG, "Glide clear failed", th);
                }
                deleteContents(playCacheDir(app));
                post(done);
            }
        }, "biibiagent-cache-clear").start();
    }

    static void clearLocalMedia(Context context, final Runnable done) {
        final Context app = context.getApplicationContext();
        new Thread(new Runnable() {
            @Override // java.lang.Runnable
            public final void run() {
                deleteLocalMedia(app, MediaProxy.activeLocalMediaFiles());
                post(done);
            }
        }, "biibiagent-cache-media").start();
    }

    static void clearGlide(Context context, final Runnable done) {
        final Context app = context.getApplicationContext();
        try {
            Glide.get(app);
        } catch (Throwable th) {
            Log.w(TAG, "Glide init failed", th);
        }
        new Thread(new Runnable() {
            @Override // java.lang.Runnable
            public final void run() {
                try {
                    Glide.get(app).clearDiskCache();
                } catch (Throwable th) {
                    Log.w(TAG, "Glide clear failed", th);
                }
                post(done);
            }
        }, "biibiagent-cache-glide").start();
    }

    static void clearPlayCache(Context context, final Runnable done) {
        final Context app = context.getApplicationContext();
        new Thread(new Runnable() {
            @Override // java.lang.Runnable
            public final void run() {
                deleteContents(playCacheDir(app));
                post(done);
            }
        }, "biibiagent-cache-play").start();
    }

    private static void post(final Runnable done) {
        if (done == null) {
            return;
        }
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override // java.lang.Runnable
            public final void run() {
                done.run();
            }
        });
    }

    private static void deleteLocalMedia(Context context, Set<String> protect) {
        File dir = localMediaDir(context);
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        Set<String> active = protect != null ? protect : Collections.<String>emptySet();
        for (File file : files) {
            String name = file.getName();
            if (name.endsWith(".bin")) {
                if (!active.contains(name)) {
                    deletePair(dir, file);
                }
            } else if (name.endsWith(".done")) {
                String base = name.substring(0, name.length() - 5);
                if (!active.contains(base)) {
                    file.delete();
                }
            } else if (name.endsWith(".full")) {
                String base = name.substring(0, name.length() - 5);
                if (!active.contains(base)) {
                    file.delete();
                }
            }
        }
    }

    private static void deletePair(File dir, File bin) {
        File done = new File(dir, bin.getName() + ".done");
        File full = new File(dir, bin.getName() + ".full");
        bin.delete();
        done.delete();
        full.delete();
    }

    private static void deleteContents(File dir) {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (file.isDirectory()) {
                deleteContents(file);
            }
            file.delete();
        }
    }

    static long dirSize(File dir) {
        if (dir == null || !dir.exists()) {
            return 0L;
        }
        File[] files = dir.listFiles();
        if (files == null) {
            return 0L;
        }
        long total = 0L;
        for (File file : files) {
            if (file.isDirectory()) {
                total += dirSize(file);
            } else {
                total += file.length();
            }
        }
        return total;
    }
}
