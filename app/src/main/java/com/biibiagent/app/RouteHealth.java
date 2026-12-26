package com.biibiagent.app;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/* JADX INFO: loaded from: classes3.dex */
final class RouteHealth {
    private static final long BAD_MS = 30000;
    private static final Map<String, Long> badUntil = new ConcurrentHashMap();

    private RouteHealth() {
    }

    private static String key(String host, String ip) {
        return (host == null ? "" : host) + "|" + (ip != null ? ip : "");
    }

    static void failed(String host, String ip) {
        if (ip == null || ip.isEmpty()) {
            return;
        }
        badUntil.put(key(host, ip), Long.valueOf(System.currentTimeMillis() + 30000));
    }

    static void succeeded(String host, String ip) {
        if (ip == null || ip.isEmpty()) {
            return;
        }
        badUntil.remove(key(host, ip));
    }

    static long badUntil(String host, String ip) {
        Long value = badUntil.get(key(host, ip));
        if (value == null) {
            return 0L;
        }
        long now = System.currentTimeMillis();
        if (value.longValue() <= now) {
            badUntil.remove(key(host, ip));
            return 0L;
        }
        return value.longValue();
    }

    static List<InetAddress> ordered(final String host, List<InetAddress> addresses) {
        if (addresses == null || addresses.size() < 2) {
            return addresses;
        }
        List<InetAddress> ordered = new ArrayList<>(addresses);
        ordered.sort(new Comparator() {
            @Override // java.util.Comparator
            public final int compare(Object obj, Object obj2) {
                return RouteHealth.lambda$ordered$0(host, (InetAddress) obj, (InetAddress) obj2);
            }
        });
        return ordered;
    }

    static /* synthetic */ int lambda$ordered$0(String host, InetAddress a, InetAddress b) {
        boolean a4 = a instanceof Inet4Address;
        boolean b4 = b instanceof Inet4Address;
        if (a4 != b4) {
            return a4 ? -1 : 1;
        }
        String left = a.getHostAddress();
        String right = b.getHostAddress();
        long l = badUntil(host, left);
        long r = badUntil(host, right);
        if (l == r) {
            return 0;
        }
        return l < r ? -1 : 1;
    }

    static void reset() {
        badUntil.clear();
    }
}
