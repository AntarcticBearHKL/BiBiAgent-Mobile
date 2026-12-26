package com.biibiagent.app;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.media3.common.C;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class WatchStore {
    private static final String KEY = "biibiagent_watch_progress_v1";
    private static SharedPreferences prefs;
    private static final Map<String, Long> progress = new HashMap();

    private WatchStore() {
    }

    static synchronized void init(Context context) {
        if (prefs != null) {
            return;
        }
        prefs = context.getApplicationContext().getSharedPreferences("biibiagent_native_ui", 0);
        String raw = prefs.getString(KEY, "");
        if (raw == null || raw.isEmpty()) {
            return;
        }
        try {
            JSONObject json = new JSONObject(raw);
            Iterator<String> keys = json.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                progress.put(key, Long.valueOf(json.optLong(key, 0L)));
            }
        } catch (Throwable th) {
        }
    }

    static synchronized long position(String bvid) {
        if (bvid != null) {
            if (!bvid.isEmpty()) {
                Long value = progress.get(bvid);
                return value != null ? Math.max(0L, value.longValue()) : 0L;
            }
        }
        return 0L;
    }

    static synchronized long position(String bvid, long cid) {
        try {
            if (cid > 0) {
                Long value = progress.get(cidKey(cid));
                return value != null ? Math.max(0L, value.longValue()) : 0L;
            }
            return position(bvid);
        } catch (Throwable th) {
            throw th;
        }
    }

    static synchronized long position(long cid) {
        if (cid <= 0) {
            return 0L;
        }
        Long value = progress.get(cidKey(cid));
        return value != null ? Math.max(0L, value.longValue()) : 0L;
    }

    /* JADX WARN: Code duplicated, block: B:12:0x001a  */
    static synchronized boolean hasWatchedCid(long cid) {
        boolean z;
        if (cid <= 0) {
            z = false;
        } else if (progress.containsKey(cidKey(cid))) {
            z = true;
        } else {
            z = false;
        }
        return z;
    }

    /* JADX WARN: Code duplicated, block: B:13:0x0018  */
    static synchronized boolean hasWatched(String bvid) {
        boolean z;
        if (bvid == null) {
            z = false;
        } else if (bvid.isEmpty() || !progress.containsKey(bvid)) {
            z = false;
        } else {
            z = true;
        }
        return z;
    }

    static synchronized void save(String bvid, long positionMs, long durationMs) {
        save(bvid, 0L, positionMs, durationMs);
    }

    /* JADX WARN: Code duplicated, block: B:10:0x0010  */
    /* JADX WARN: Code duplicated, block: B:22:0x0027 A[Catch: all -> 0x000e, TryCatch #0 {, blocks: (B:5:0x0006, B:20:0x0021, B:22:0x0027, B:28:0x0036, B:30:0x0045, B:31:0x004e), top: B:36:0x0006 }] */
    /* JADX WARN: Code duplicated, block: B:25:0x0031  */
    /* JADX WARN: Code duplicated, block: B:28:0x0036 A[Catch: all -> 0x000e, TryCatch #0 {, blocks: (B:5:0x0006, B:20:0x0021, B:22:0x0027, B:28:0x0036, B:30:0x0045, B:31:0x004e), top: B:36:0x0006 }] */
    /* JADX WARN: Code duplicated, block: B:30:0x0045 A[Catch: all -> 0x000e, TryCatch #0 {, blocks: (B:5:0x0006, B:20:0x0021, B:22:0x0027, B:28:0x0036, B:30:0x0045, B:31:0x004e), top: B:36:0x0006 }] */
    static synchronized void save(String bvid, long cid, long positionMs, long durationMs) {
        boolean hasBvid;
        long seconds;
        long value;
        if (bvid != null) {
            if (bvid.isEmpty()) {
                hasBvid = false;
            } else {
                hasBvid = true;
            }
            if ((!hasBvid || cid > 0) && positionMs > 0) {
                seconds = positionMs / 1000;
                if (durationMs > 0 || durationMs - positionMs > C.DEFAULT_MAX_SEEK_TO_PREVIOUS_POSITION_MS) {
                    value = seconds;
                } else {
                    value = 0;
                }
                if (cid > 0) {
                    progress.put(cidKey(cid), Long.valueOf(value));
                }
                if (hasBvid) {
                    progress.put(bvid, Long.valueOf(value));
                }
                persistLocked();
                return;
            }
            return;
        }
        hasBvid = false;
        if (hasBvid) {
            seconds = positionMs / 1000;
            if (durationMs > 0) {
                value = seconds;
            } else {
                value = seconds;
            }
            if (cid > 0) {
                progress.put(cidKey(cid), Long.valueOf(value));
            }
            if (hasBvid) {
                progress.put(bvid, Long.valueOf(value));
            }
            persistLocked();
            return;
        }
        seconds = positionMs / 1000;
        if (durationMs > 0) {
            value = seconds;
        } else {
            value = seconds;
        }
        if (cid > 0) {
            progress.put(cidKey(cid), Long.valueOf(value));
        }
        if (hasBvid) {
            progress.put(bvid, Long.valueOf(value));
        }
        persistLocked();
        return;
    }

    private static String cidKey(long cid) {
        return "c:" + cid;
    }

    static synchronized void clear(String bvid) {
        if (bvid != null) {
            if (!bvid.isEmpty()) {
                progress.remove(bvid);
                persistLocked();
            }
        }
    }

    /** Copy of the local watch-position ledger (bvid and c:cid keys, seconds). */
    static synchronized JSONObject snapshot() {
        JSONObject out = new JSONObject();
        try {
            for (Map.Entry<String, Long> entry : progress.entrySet()) {
                out.put(entry.getKey(), entry.getValue());
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static void persistLocked() {
        if (prefs == null) {
            return;
        }
        JSONObject json = new JSONObject();
        try {
            for (Map.Entry<String, Long> entry : progress.entrySet()) {
                json.put(entry.getKey(), entry.getValue());
            }
        } catch (Throwable th) {
        }
        prefs.edit().putString(KEY, json.toString()).apply();
    }
}
