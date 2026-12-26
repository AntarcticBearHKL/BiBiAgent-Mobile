package com.biibiagent.app;

import java.util.LinkedHashMap;
import java.util.Map;

/* JADX INFO: loaded from: classes3.dex */
final class TtlCache<K, V> {
    private final int limit;
    private final long ttlMs;
    private final LinkedHashMap<K, ValueEntry<V>> values = new LinkedHashMap<K, ValueEntry<V>>(16, 0.75f, true) {
        final TtlCache f$0 = TtlCache.this; // from class: com.biibiagent.app.TtlCache.1
        @Override // java.util.LinkedHashMap
        protected boolean removeEldestEntry(Map.Entry<K, ValueEntry<V>> eldest) {
            return size() > TtlCache.this.limit;
        }
    };

    private static final class ValueEntry<V> {
        final long at = System.currentTimeMillis();
        final V value;

        ValueEntry(V value) {
            this.value = value;
        }
    }

    TtlCache(long ttlMs, int limit) {
        this.ttlMs = Math.max(1L, ttlMs);
        this.limit = Math.max(1, limit);
    }

    synchronized V get(K key) {
        ValueEntry<V> entry = this.values.get(key);
        if (entry == null) {
            return null;
        }
        if (System.currentTimeMillis() - entry.at > this.ttlMs) {
            this.values.remove(key);
            return null;
        }
        return entry.value;
    }

    synchronized void put(K key, V value) {
        if (key == null || value == null) {
            return;
        }
        this.values.put(key, new ValueEntry<>(value));
    }

    synchronized void remove(K key) {
        this.values.remove(key);
    }

    synchronized void clear() {
        this.values.clear();
    }
}
