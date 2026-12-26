package com.biibiagent.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import okhttp3.Dns;
import org.json.JSONArray;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class RobustDns implements Dns {
    private static final long DISK_TTL_MS = 604800000;
    private static final RobustDns INSTANCE = new RobustDns();
    private static final long TTL_MS = 30000;
    private final Map<String, Entry> cache = new ConcurrentHashMap();
    private volatile SharedPreferences prefs;

    private static final class Entry {
        final List<InetAddress> addresses;
        final long at = System.currentTimeMillis();

        Entry(List<InetAddress> addresses) {
            this.addresses = addresses;
        }
    }

    private RobustDns() {
    }

    static void init(Context context) {
        try {
            INSTANCE.prefs = context.getApplicationContext().getSharedPreferences("biibiagent_dns_cache", 0);
        } catch (Throwable th) {
        }
    }

    static Dns get() {
        return INSTANCE;
    }

    static void reset() {
        INSTANCE.cache.clear();
        RouteHealth.reset();
    }

    @Override // okhttp3.Dns
    public List<InetAddress> lookup(String hostname) throws UnknownHostException {
        if (hostname == null || hostname.isEmpty()) {
            throw new UnknownHostException("empty host");
        }
        Entry cached = this.cache.get(hostname);
        if (cached != null && System.currentTimeMillis() - cached.at <= 30000) {
            return RouteHealth.ordered(hostname, cached.addresses);
        }
        UnknownHostException first = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                List<InetAddress> result = Dns.SYSTEM.lookup(hostname);
                if (result != null && !result.isEmpty()) {
                    RouteHealth.ordered(hostname, result);
                    this.cache.put(hostname, new Entry(result));
                    store(hostname, result);
                    return result;
                }
            } catch (UnknownHostException error) {
                first = error;
            }
            if (attempt == 0) {
                try {
                    Thread.sleep(150L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        List<InetAddress> stale = cached == null ? null : cached.addresses;
        if (stale == null) {
            stale = load(hostname);
        }
        if (stale != null && !stale.isEmpty()) {
            this.cache.put(hostname, new Entry(stale));
            return RouteHealth.ordered(hostname, stale);
        }
        if (first == null) {
            throw new UnknownHostException(hostname);
        }
        throw first;
    }

    private void store(String hostname, List<InetAddress> addresses) {
        SharedPreferences target = this.prefs;
        if (target == null) {
            return;
        }
        try {
            JSONObject value = new JSONObject();
            value.put("at", System.currentTimeMillis());
            JSONArray ips = new JSONArray();
            for (InetAddress address : addresses) {
                ips.put(address.getHostAddress());
            }
            value.put("ips", ips);
            target.edit().putString(hostname, value.toString()).apply();
        } catch (Throwable th) {
        }
    }

    private List<InetAddress> load(String hostname) {
        JSONArray ips;
        SharedPreferences target = this.prefs;
        if (target == null) {
            return null;
        }
        try {
            String raw = target.getString(hostname, "");
            if (raw != null && !raw.isEmpty()) {
                JSONObject value = new JSONObject(raw);
                if (System.currentTimeMillis() - value.optLong("at", 0L) > DISK_TTL_MS || (ips = value.optJSONArray("ips")) == null) {
                    return null;
                }
                List<InetAddress> out = new ArrayList<>();
                for (int i = 0; i < ips.length(); i++) {
                    try {
                        out.add(InetAddress.getByName(ips.getString(i)));
                    } catch (Throwable th) {
                    }
                }
                if (out.isEmpty()) {
                    return null;
                }
                return out;
            }
            return null;
        } catch (Throwable th2) {
            return null;
        }
    }
}
