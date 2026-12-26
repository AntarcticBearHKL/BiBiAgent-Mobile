package com.biibiagent.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class FollowStore {
    private static final String KEY = "biibiagent_follow_state_v1";
    private static SharedPreferences prefs;
    private static final Map<Long, Boolean> states = new HashMap();
    private static final Map<Long, Integer> generation = new HashMap();
    private static final List<Listener> listeners = new ArrayList();
    private static int epoch = 0;

    interface Listener {
        void onFollowChanged(long j, boolean z);
    }

    private FollowStore() {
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
                states.put(Long.valueOf(Long.parseLong(key)), Boolean.valueOf(json.optBoolean(key, false)));
            }
        } catch (Throwable th) {
        }
    }

    static synchronized Boolean cached(long mid) {
        if (mid <= 0) {
            return null;
        }
        return states.get(Long.valueOf(mid));
    }

    static synchronized int beginRefresh(long mid) {
        int iIntValue = 0;
        if (mid <= 0) {
            return 0;
        }
        Integer value = generation.get(Long.valueOf(mid));
        int i = epoch * 1000000;
        if (value != null) {
            iIntValue = value.intValue();
        }
        return i + iIntValue;
    }

    static synchronized boolean applyRemote(long mid, boolean followed, int token) {
        if (mid <= 0) {
            return false;
        }
        int current = (epoch * 1000000) + (generation.containsKey(Long.valueOf(mid)) ? generation.get(Long.valueOf(mid)).intValue() : 0);
        if (token != current) {
            return false;
        }
        states.put(Long.valueOf(mid), Boolean.valueOf(followed));
        persistLocked();
        if (1 != 0) {
            notifyListeners(mid, followed);
        }
        return true;
    }

    static synchronized void set(long mid, boolean followed) {
        if (mid <= 0) {
            return;
        }
        states.put(Long.valueOf(mid), Boolean.valueOf(followed));
        Integer value = generation.get(Long.valueOf(mid));
        generation.put(Long.valueOf(mid), Integer.valueOf((value == null ? 0 : value.intValue()) + 1));
        persistLocked();
        notifyListeners(mid, followed);
    }

    static synchronized void clear() {
        states.clear();
        generation.clear();
        epoch++;
        if (prefs != null) {
            prefs.edit().remove(KEY).apply();
        }
    }

    static void addListener(Listener listener) {
        if (listener == null) {
            return;
        }
        synchronized (listeners) {
            if (!listeners.contains(listener)) {
                listeners.add(listener);
            }
        }
    }

    static void removeListener(Listener listener) {
        synchronized (listeners) {
            listeners.remove(listener);
        }
    }

    private static void notifyListeners(long mid, boolean followed) {
        List<Listener> copy;
        synchronized (listeners) {
            copy = new ArrayList<>(listeners);
        }
        for (Listener listener : copy) {
            listener.onFollowChanged(mid, followed);
        }
    }

    private static void persistLocked() {
        if (prefs == null) {
            return;
        }
        JSONObject json = new JSONObject();
        try {
            for (Map.Entry<Long, Boolean> entry : states.entrySet()) {
                json.put(String.valueOf(entry.getKey()), entry.getValue());
            }
        } catch (Throwable th) {
        }
        prefs.edit().putString(KEY, json.toString()).apply();
    }
}
