package com.biibiagent.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.text.Html;
import android.util.Log;
import androidx.core.os.EnvironmentCompat;
import androidx.media3.common.MimeTypes;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.exoplayer.upstream.CmcdConfiguration;
import androidx.media3.exoplayer.upstream.CmcdData;
import androidx.media3.extractor.metadata.dvbsi.AppInfoTableDecoder;
import com.bumptech.glide.load.Key;
import com.google.common.net.HttpHeaders;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class BiliApi {
    private static final int PLAY_CACHE_MAX = 256;
    private static final long PLAY_CACHE_TTL_MS = 5400000;
    private static final int PLAY_REQUEST_TIMEOUT_MS = 3000;
    private static final int PREFETCH_REQUEST_TIMEOUT_MS = 10000;
    private static final String TAG = "BiiBiiAgentApi";
    private volatile boolean backgroundPrefetchPaused;
    private Throwable th;
    private final Context context;
    private final CookieStore cookies;
    private final File playCacheDir;
    private final ThreadLocal<Boolean> prefetchThread = ThreadLocal.withInitial(new Supplier() {
        final BiliApi f$0 = BiliApi.this; // from class: com.biibiagent.app.BiliApi$$ExternalSyntheticLambda0
        @Override // java.util.function.Supplier
        public final Object get() {
            return BiliApi.lambda$new$0();
        }
    });
    private final ExecutorService playCacheWriter = Executors.newSingleThreadExecutor(new ThreadFactory() {
        final BiliApi f$0 = BiliApi.this; // from class: com.biibiagent.app.BiliApi$$ExternalSyntheticLambda1
        @Override // java.util.concurrent.ThreadFactory
        public final Thread newThread(Runnable runnable) {
            return BiliApi.lambda$new$1(runnable);
        }
    });
    private final Object playCacheLock = new Object();
    private final Map<String, Object> playFlights = new HashMap();
    private final Map<String, PrefetchFlight> prefetchFlights = new HashMap();
    private final LinkedHashMap<String, CachedPlay> playCache = new LinkedHashMap<String, CachedPlay>(16, 0.75f, true) {
        final BiliApi f$0 = BiliApi.this; // from class: com.biibiagent.app.BiliApi.1
        @Override // java.util.LinkedHashMap
        protected boolean removeEldestEntry(Map.Entry<String, CachedPlay> eldest) {
            return size() > 256;
        }
    };
    private final Set<String> playPrefetching = new HashSet();
    private int prefetchQueued = 0;
    private final ExecutorService playPrefetchPool = Executors.newFixedThreadPool(3);
    private final ExecutorService urgentPrefetchPool = Executors.newSingleThreadExecutor();
    private final Map<String, Object> recommendFlights = new HashMap();
    private final TtlCache<String, JSONObject> recommendCache = new TtlCache<>(180000, 16);
    private final Set<String> recommendPrefetching = new HashSet();
    private final ExecutorService recommendPrefetchPool = Executors.newSingleThreadExecutor();
    private static final String WBI_PREFS = "biibiagent_wbi";
    private static final long WBI_TTL_MS = 6L * 60L * 60L * 1000L;
    private final Object wbiLock = new Object();
    private boolean wbiPrefetchStarted = false;
    private volatile String cachedWbiKey = "";
    private volatile long cachedWbiAt = 0L;
    private final TtlCache<String, String> shareCache = new TtlCache<>(600000, 32);
    private final Set<String> sharePrefetching = new HashSet();

    static /* synthetic */ Boolean lambda$new$0() {
        return false;
    }

    static /* synthetic */ Thread lambda$new$1(Runnable r) {
        Thread thread = new Thread(r, "biibiagent-play-cache");
        thread.setDaemon(true);
        return thread;
    }

    private static final class PrefetchFlight {
        final String key;
        volatile boolean urgent;
        volatile boolean claimed;

        PrefetchFlight(String key, boolean urgent) {
            this.key = key;
            this.urgent = urgent;
        }

        synchronized boolean claim() {
            if (this.claimed) {
                return false;
            }
            this.claimed = true;
            return true;
        }
    }

    private static final class CachedPlay {
        final long at;
        final JSONObject value;

        CachedPlay(JSONObject value) {
            this.at = System.currentTimeMillis();
            this.value = value;
        }

        CachedPlay(JSONObject value, long at) {
            this.at = at > 0 ? at : System.currentTimeMillis();
            this.value = value;
        }

        boolean fresh() {
            return System.currentTimeMillis() - this.at <= BiliApi.PLAY_CACHE_TTL_MS;
        }
    }

    BiliApi(Context context, CookieStore cookies) {
        this.context = context == null ? null : context.getApplicationContext();
        this.cookies = cookies;
        this.playCacheDir = this.context != null ? new File(this.context.getCacheDir(), "play-cache") : null;
        if (this.playCacheDir != null) {
            Thread loader = new Thread(new Runnable() {
        final BiliApi f$0 = BiliApi.this; // from class: com.biibiagent.app.BiliApi$$ExternalSyntheticLambda2
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.loadPersistedPlayCache();
                }
            }, "biibiagent-play-cache-load");
            loader.setDaemon(true);
            loader.start();
        }
        loadPersistedWbiKey();
        prefetchWbiKey();
    }

    private void loadPersistedWbiKey() {
        if (this.context == null) return;
        try {
            SharedPreferences prefs = this.context.getSharedPreferences(WBI_PREFS, 0);
            String key = prefs.getString("key", "");
            long at = prefs.getLong("at", 0L);
            if (key != null && !key.isEmpty() && at > 0L && System.currentTimeMillis() - at < WBI_TTL_MS) {
                synchronized (this.wbiLock) {
                    if (this.cachedWbiKey == null || this.cachedWbiKey.isEmpty()) {
                        this.cachedWbiKey = key;
                        this.cachedWbiAt = at;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /** Warm the Web WBI signing key off the UI thread and persist it across launches. */
    void prefetchWbiKey() {
        if (this.context == null) return;
        synchronized (this.wbiLock) {
            if (this.wbiPrefetchStarted) return;
            if (wbiFreshLocked()) return;
            this.wbiPrefetchStarted = true;
        }
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                refreshWbiKey();
            }
        }, "biibiagent-wbi-prewarm");
        thread.setDaemon(true);
        thread.start();
    }

    private boolean wbiFreshLocked() {
        return this.cachedWbiKey != null && !this.cachedWbiKey.isEmpty()
            && System.currentTimeMillis() - this.cachedWbiAt < WBI_TTL_MS;
    }

    void importCookieHeader(String header) {
        this.cookies.importHeader(header);
    }

    boolean loggedIn() {
        return this.cookies.loggedIn();
    }

    JSONObject popular(int page, int ps) {
        JSONObject out = new JSONObject();
        try {
            int pn = Math.max(1, page);
            String raw = this.cookies.request("https://api.bilibili.com/x/web-interface/popular?ps=" + ps + "&pn=" + pn, null, null);
            JSONObject json = new JSONObject(raw);
            JSONArray list = json.optJSONObject("data") != null ? json.getJSONObject("data").optJSONArray("list") : null;
            JSONArray items = new JSONArray();
            if (list != null) {
                for (int i = 0; i < list.length(); i++) {
                    JSONObject item = list.optJSONObject(i);
                    if (item != null) {
                        items.put(video(item, false));
                    }
                }
            }
            out.put("ok", true);
            out.put("items", items);
            out.put("page", pn);
            return out;
        } catch (Throwable error) {
            Log.w(TAG, "popular failed", error);
            return error(error);
        }
    }

    JSONObject storyFeed(int idx, boolean first) {
        JSONObject out = new JSONObject();
        try {
            int cursor = Math.max(1, idx);
            String url = "https://app.bilibili.com/x/v2/feed/index/story?build=9210300&mobi_app=android&platform=android&device=phone&display_id=1&pull="
                    + (first ? 1 : 0) + "&column=4&idx=" + cursor + "&fnval=272&fnver=0&fourk=1&login_event=0";
            JSONObject root = new JSONObject(this.cookies.request(url, null, null));
            JSONObject data = root.optJSONObject("data");
            JSONArray list = data != null ? data.optJSONArray("items") : null;
            JSONArray items = new JSONArray();
            int rawCount = list == null ? 0 : list.length();
            if (list != null) {
                for (int i = 0; i < rawCount; i++) {
                    JSONObject item = list.optJSONObject(i);
                    if (item == null) {
                        continue;
                    }
                    if (!"vertical_av".equals(item.optString("goto", ""))) {
                        continue;
                    }
                    if (item.optString("bvid", "").isEmpty()) {
                        continue;
                    }
                    JSONObject args = item.optJSONObject("player_args");
                    long cid = args != null ? args.optLong("cid", 0L) : 0L;
                    if (cid <= 0L) {
                        cid = storyUriCid(item.optString("uri", ""));
                    }
                    if (cid <= 0L) {
                        continue;
                    }
                    float aspect = portraitAspect(item.optJSONObject("dimension"));
                    if (aspect <= 0.0f) {
                        continue;
                    }
                    long aid = args != null ? args.optLong("aid", 0L) : 0L;
                    if (aid <= 0L) {
                        aid = item.optLong("param", 0L);
                    }
                    String ffCover = https(item.optString("ff_cover", ""));
                    try {
                        item.put("aid", aid);
                        item.put("cid", cid);
                        if (!ffCover.isEmpty()) {
                            item.put("pic", ffCover);
                        }
                    } catch (Throwable ignored) {
                    }
                    JSONObject outItem = video(item, false);
                    try {
                        JSONObject stat = item.optJSONObject("stat");
                        if (stat != null) {
                            outItem.put("reply", stat.optLong("reply", 0L));
                        }
                        outItem.put("durationSec", Math.max(0, item.optInt("duration", 0)));
                        outItem.put("aspect", (double) aspect);
                    } catch (Throwable ignored) {
                    }
                    items.put(outItem);
                }
            }
            out.put("ok", true);
            out.put("items", items);
            out.put("page", cursor);
            out.put("raw", rawCount);
            out.put("kept", items.length());
            Log.d(TAG, "story idx=" + cursor + " raw=" + rawCount + " kept=" + items.length());
            return out;
        } catch (Throwable error) {
            Log.w(TAG, "story feed failed", error);
            return error(error);
        }
    }

    private static float portraitAspect(JSONObject dimension) {
        if (dimension == null) {
            return 0.0f;
        }
        int width = dimension.optInt("width", 0);
        int height = dimension.optInt("height", 0);
        int rotate = dimension.optInt("rotate", 0);
        if (((rotate % 180) + 180) % 180 == 90) {
            int swapped = width;
            width = height;
            height = swapped;
        }
        if (width <= 0 || height <= width) {
            return 0.0f;
        }
        float aspect = width / (float) height;
        return (aspect > 0.15f && aspect < 8.0f) ? aspect : 0.0f;
    }

    private static long storyUriCid(String uri) {
        if (uri == null || uri.isEmpty()) {
            return 0L;
        }
        int start = uri.indexOf("cid=");
        if (start < 0) {
            return 0L;
        }
        start += 4;
        int end = start;
        while (end < uri.length()) {
            char c = uri.charAt(end);
            if (c < '0' || c > '9') {
                break;
            }
            end++;
        }
        if (end <= start) {
            return 0L;
        }
        try {
            return Long.parseLong(uri.substring(start, end));
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    /** Request context for official Web WBI and App home recommendation endpoints. */
    static final class FeedQuery {
        boolean app;
        int page = 1;
        int ps = 20;
        int freshIdx = 1;
        int fresh1h = 1;
        int brush = 1;
        int fetchRow = 1;
        int screenWidth = 1080;
        int screenHeight = 2400;
        String appCursor = "0";
        int appFlush = 0;
        boolean appPull = true;
        String lastShowList = "";
        String uniqId = "";

        FeedQuery copy() {
            FeedQuery out = new FeedQuery();
            out.app = app;
            out.page = page;
            out.ps = ps;
            out.freshIdx = freshIdx;
            out.fresh1h = fresh1h;
            out.brush = brush;
            out.fetchRow = fetchRow;
            out.screenWidth = screenWidth;
            out.screenHeight = screenHeight;
            out.appCursor = appCursor;
            out.appFlush = appFlush;
            out.appPull = appPull;
            out.lastShowList = lastShowList;
            out.uniqId = uniqId;
            return out;
        }
    }

    JSONObject recommend(int page, int ps, int fresh, int fetchRow) {
        FeedQuery q = new FeedQuery();
        q.app = FeedSourceSettings.useApp(this.context);
        q.page = Math.max(1, page);
        q.ps = ps <= 0 ? 20 : ps;
        q.freshIdx = fresh <= 0 ? q.page : fresh;
        q.fresh1h = q.freshIdx;
        q.brush = q.freshIdx;
        q.fetchRow = Math.max(1, fetchRow);
        int[] screen = screenSize();
        q.screenWidth = screen[0];
        q.screenHeight = screen[1];
        return recommendFeed(q);
    }

    JSONObject recommendFeed(FeedQuery input) {
        if (input == null) return error(new IllegalArgumentException("missing feed query"));
        FeedQuery q = input.copy();
        prepareQuery(q);
        String cacheKey = recommendCacheKey(q);
        JSONObject cached = this.recommendCache.get(cacheKey);
        if (cached != null) return cached;
        Object lock;
        synchronized (this.recommendFlights) {
            Object existing = this.recommendFlights.get(cacheKey);
            if (existing == null) {
                existing = new Object();
                this.recommendFlights.put(cacheKey, existing);
            }
            lock = existing;
        }
        synchronized (lock) {
            try {
                cached = this.recommendCache.get(cacheKey);
                if (cached != null) return cached;
                JSONObject out = recommendRequest(q);
                if (out != null && out.optBoolean("ok", false)) {
                    this.recommendCache.put(cacheKey, out);
                }
                return out;
            } finally {
                synchronized (this.recommendFlights) {
                    if (this.recommendFlights.get(cacheKey) == lock) {
                        this.recommendFlights.remove(cacheKey);
                    }
                }
            }
        }
    }

    private void prepareQuery(FeedQuery q) {
        q.page = Math.max(1, q.page);
        q.ps = q.ps <= 0 ? 20 : Math.min(30, q.ps);
        q.freshIdx = Math.max(1, q.freshIdx);
        q.fresh1h = Math.max(1, q.fresh1h);
        q.brush = Math.max(1, q.brush);
        q.fetchRow = Math.max(1, q.fetchRow);
        if (q.screenWidth <= 0 || q.screenHeight <= 0) {
            int[] screen = screenSize();
            q.screenWidth = screen[0];
            q.screenHeight = screen[1];
        }
        if (q.appCursor == null || q.appCursor.isEmpty()) q.appCursor = "0";
        if (!q.app) {
            if (q.lastShowList == null) q.lastShowList = "";
            if (q.lastShowList.isEmpty()) {
                q.lastShowList = FeedSeenStore.buildWebLastShowList(this.context, 100);
            }
        }
        if (q.uniqId == null || q.uniqId.isEmpty()) {
            q.uniqId = String.valueOf(System.currentTimeMillis())
                + String.format(Locale.ROOT, "%04d", (int) (Math.random() * 10000d));
        }
    }

    private String recommendCacheKey(FeedQuery q) {
        String account = this.cookies.loggedIn() ? String.valueOf(this.cookies.get("DedeUserID")) : "guest";
        String shown = q.app ? "" : (q.lastShowList == null ? "" : q.lastShowList);
        return (q.app ? "A" : "W") + ":" + account + ":" + q.page + ":" + q.ps + ":"
            + q.freshIdx + ":" + q.fresh1h + ":" + q.brush + ":" + q.fetchRow + ":"
            + q.screenWidth + "x" + q.screenHeight + ":" + q.appCursor + ":" + q.appFlush
            + ":" + q.appPull + ":" + shown.hashCode();
    }

    private int[] screenSize() {
        int width = 1080;
        int height = 2400;
        try {
            if (this.context != null && this.context.getResources() != null) {
                android.util.DisplayMetrics metrics = this.context.getResources().getDisplayMetrics();
                if (metrics.widthPixels > 0) width = metrics.widthPixels;
                if (metrics.heightPixels > 0) height = metrics.heightPixels;
            }
        } catch (Throwable ignored) {
        }
        return new int[]{width, height};
    }

    private JSONObject recommendRequest(FeedQuery q) {
        if (q.app) {
            try {
                JSONObject appResult = AppFeedClient.fetch(this.cookies, q.appCursor, q.appFlush, q.appPull, q.ps);
                if (appResult != null && appResult.optBoolean("ok", false)) {
                    appResult.put("page", q.page);
                    appResult.put("fresh", q.freshIdx);
                    return appResult;
                }
                return error(new IOException("app recommend empty"));
            } catch (Throwable error) {
                Log.w(TAG, "app recommend failed", error);
                return error(error);
            }
        }
        try {
            JSONObject web = webRecommendRequest(q, true);
            if (web != null && web.optBoolean("ok", false)) return web;
            return error(new IOException("web wbi recommend failed"));
        } catch (Throwable error) {
            Log.w(TAG, "web wbi recommend failed", error);
            return error(error);
        }
    }

    private JSONObject webRecommendRequest(FeedQuery q, boolean wbi) throws Exception {
        TreeMap<String, String> params = new TreeMap<>();
        params.put("ps", String.valueOf(q.ps));
        params.put("fresh_type", "4");
        params.put("fresh_idx", String.valueOf(q.freshIdx));
        params.put("fresh_idx_1h", String.valueOf(q.fresh1h));
        params.put("fetch_row", String.valueOf(q.fetchRow));
        params.put("y_num", "4");
        params.put("last_y_num", "5");
        params.put("feed_version", "V8");
        params.put("homepage_ver", "1");
        params.put("brush", String.valueOf(q.brush));
        params.put("web_location", "1430650");
        params.put("screen", q.screenWidth + "-" + q.screenHeight);
        params.put("platform", "web");
        if (q.lastShowList != null && !q.lastShowList.isEmpty()) {
            params.put("last_showlist", q.lastShowList);
        }
        if (q.uniqId != null && !q.uniqId.isEmpty()) {
            params.put("uniq_id", q.uniqId);
        }
        String url;
        if (wbi) {
            String key = wbiKey();
            if (key.isEmpty()) throw new IOException("wbi key unavailable");
            url = "https://api.bilibili.com/x/web-interface/wbi/index/top/feed/rcmd?"
                + WbiSigner.sign(params, key);
        } else {
            url = "https://api.bilibili.com/x/web-interface/index/top/feed/rcmd?"
                + WbiSigner.query(params);
        }
        String raw = this.cookies.request(url, null, null);
        JSONObject root = new JSONObject(raw);
        int code = root.optInt("code", -1);
        if (code != 0) {
            throw new IOException("web feed code=" + code + " msg=" + root.optString("message", ""));
        }
        JSONObject data = root.optJSONObject("data");
        JSONArray list = data == null ? null : data.optJSONArray("item");
        JSONArray items = new JSONArray();
        int rawCount = list == null ? 0 : list.length();
        if (list != null) {
            for (int i = 0; i < list.length(); i += 1) {
                JSONObject item = list.optJSONObject(i);
                if (item == null) continue;
                String gotoType = item.optString("goto", "av");
                if ((gotoType.isEmpty() || "av".equals(gotoType))
                    && !item.optString("bvid", "").isEmpty()) {
                    items.put(video(item, false));
                }
            }
        }
        JSONObject out = new JSONObject();
        out.put("ok", true);
        out.put("items", items);
        out.put("page", q.page);
        out.put("fresh", q.freshIdx);
        out.put("source", "web");
        out.put("wbi", wbi);
        out.put("raw_count", rawCount);
        out.put("rows_fetched", Math.max(1, (rawCount + 3) / 4));
        out.put("has_more", rawCount > 0);
        Log.i(TAG, "web feed wbi=" + wbi + " page=" + q.page + " fetchRow=" + q.fetchRow
            + " fresh=" + q.freshIdx + " lastShow=" + (q.lastShowList == null ? 0 : q.lastShowList.length())
            + " raw=" + rawCount + " kept=" + items.length());
        return out;
    }

    private String wbiKey() {
        return refreshWbiKey();
    }

    private String refreshWbiKey() {
        // Single-flight: the prewarm thread holds this lock while fetching, so the
        // first feed request simply waits for it instead of issuing a duplicate /nav.
        synchronized (this.wbiLock) {
            if (wbiFreshLocked()) return this.cachedWbiKey;
            try {
                String raw = this.cookies.request("https://api.bilibili.com/x/web-interface/nav", null, null);
                JSONObject data = new JSONObject(raw).optJSONObject("data");
                JSONObject wbi = data == null ? null : data.optJSONObject("wbi_img");
                if (wbi != null) {
                    String key = WbiSigner.mixinKey(wbi.optString("img_url", ""), wbi.optString("sub_url", ""));
                    if (!key.isEmpty()) {
                        long now = System.currentTimeMillis();
                        this.cachedWbiKey = key;
                        this.cachedWbiAt = now;
                        persistWbiKey(key, now);
                        return key;
                    }
                }
            } catch (Throwable error) {
                Log.w(TAG, "wbi key failed", error);
            }
            return this.cachedWbiKey == null ? "" : this.cachedWbiKey;
        }
    }

    private void persistWbiKey(String key, long at) {
        if (this.context == null) return;
        try {
            this.context.getSharedPreferences(WBI_PREFS, 0).edit()
                .putString("key", key).putLong("at", at).apply();
        } catch (Throwable ignored) {
        }
    }

    void clearRecommendCache() {
        this.recommendCache.clear();
    }

    void prefetchRecommend(int page, int ps, int fresh, int fetchRow) {
        FeedQuery q = new FeedQuery();
        q.app = FeedSourceSettings.useApp(this.context);
        q.page = Math.max(1, page);
        q.ps = ps <= 0 ? 20 : ps;
        q.freshIdx = fresh <= 0 ? q.page : fresh;
        q.fresh1h = q.freshIdx;
        q.brush = q.freshIdx;
        q.fetchRow = Math.max(1, fetchRow);
        int[] screen = screenSize();
        q.screenWidth = screen[0];
        q.screenHeight = screen[1];
        prefetchRecommend(q);
    }

    void prefetchRecommend(FeedQuery input) {
        if (input == null) return;
        final FeedQuery q = input.copy();
        prepareQuery(q);
        final String key = recommendCacheKey(q);
        if (this.recommendCache.get(key) != null) return;
        synchronized (this.recommendPrefetching) {
            if (!this.recommendPrefetching.add(key)) return;
        }
        this.recommendPrefetchPool.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(300L);
                    if (!backgroundPrefetchPaused) recommendFeed(q);
                } catch (Throwable error) {
                    Log.w(TAG, "recommend prefetch failed", error);
                } finally {
                    synchronized (recommendPrefetching) {
                        recommendPrefetching.remove(key);
                    }
                }
            }
        });
    }

    JSONObject search(String keyword, int page) {
        JSONObject out = new JSONObject();
        try {
            String q = URLEncoder.encode(keyword == null ? "" : keyword, Key.STRING_CHARSET_NAME);
            int pn = Math.max(1, page);
            String raw = this.cookies.request("https://api.bilibili.com/x/web-interface/search/type?search_type=video&keyword=" + q + "&page=" + pn, null, null);
            JSONObject data = new JSONObject(raw).optJSONObject("data");
            JSONArray list = data != null ? data.optJSONArray("result") : null;
            JSONArray items = new JSONArray();
            if (list != null) {
                for (int i = 0; i < list.length(); i++) {
                    JSONObject item = list.optJSONObject(i);
                    if (item != null && MimeTypes.BASE_TYPE_VIDEO.equals(item.optString("type", MimeTypes.BASE_TYPE_VIDEO))) {
                        items.put(video(item, true));
                    }
                }
            }
            out.put("ok", true);
            out.put("items", items);
            out.put("page", pn);
            return out;
        } catch (Throwable error) {
            Log.w(TAG, "search failed", error);
            return error(error);
        }
    }

    JSONObject searchHot() {
        Throwable lastError = null;
        String[] urls = {
            "https://api.bilibili.com/x/web-interface/search/square?limit=10",
            "https://app.bilibili.com/x/v2/search/trending/ranking?limit=10"
        };
        for (int u = 0; u < urls.length; u++) {
            try {
                JSONArray items = parseHotItems(this.cookies.request(urls[u], null, null));
                if (items.length() > 0) {
                    JSONObject out = new JSONObject();
                    out.put("ok", true);
                    out.put("items", items);
                    return out;
                }
            } catch (Throwable error) {
                lastError = error;
                Log.w(TAG, "search hot failed " + u, error);
            }
        }
        return error(lastError != null ? lastError : new IllegalStateException("empty hot search"));
    }

    private static JSONArray parseHotItems(String raw) throws Exception {
        JSONObject data = new JSONObject(raw == null ? "{}" : raw).optJSONObject("data");
        JSONObject trending = data == null ? null : data.optJSONObject("trending");
        JSONArray list = trending != null ? trending.optJSONArray("list") : null;
        if (list == null && data != null) {
            list = data.optJSONArray("list");
        }
        JSONArray items = new JSONArray();
        if (list != null) {
            for (int i = 0; i < list.length(); i++) {
                JSONObject row = list.optJSONObject(i);
                if (row != null) {
                    String keyword = row.optString("keyword", "");
                    if (!keyword.isEmpty()) {
                        String show = row.optString("show_name", "");
                        items.put(new JSONObject().put("keyword", keyword).put("show", show.isEmpty() ? keyword : show));
                    }
                }
            }
        }
        return items;
    }

    JSONObject suggest(String term) {
        Throwable error = null;
        String q;
        JSONObject out = new JSONObject();
        try {
            String q2 = URLEncoder.encode(term == null ? "" : term, Key.STRING_CHARSET_NAME);
            if (q2.isEmpty()) {
                out.put("ok", true);
                out.put("items", new JSONArray());
                return out;
            }
            try {
                String raw = this.cookies.request("https://s.search.bilibili.com/main/suggest?term=" + q2 + "&main_ver=v1&highlight=", null, null);
                JSONObject result = new JSONObject(raw).optJSONObject("result");
                JSONArray tags = result != null ? result.optJSONArray("tag") : null;
                JSONArray items = new JSONArray();
                if (tags != null) {
                    int i = 0;
                    while (i < tags.length() && items.length() < 10) {
                        JSONObject tag = tags.optJSONObject(i);
                        if (tag == null) {
                            q = q2;
                        } else {
                            String value = tag.optString("value", "");
                            if (value.isEmpty()) {
                                value = tag.optString("term", "");
                            }
                            q = q2;
                            if (value.isEmpty()) {
                                value = tag.optString("name", "");
                            }
                            if (!value.isEmpty()) {
                                items.put(new JSONObject().put("value", value).put("term", value).put("name", tag.optString("name", value)));
                            }
                        }
                        i++;
                        q2 = q;
                    }
                }
                out.put("ok", true);
                out.put("items", items);
                return out;
            } catch (Throwable th) {
                error = th;
            }
        } catch (Throwable th2) {
            error = th2;
        }
        Log.w(TAG, "suggest failed", error);
        return error(error);
    }

    private static JSONObject loginRequired() {
        JSONObject out = new JSONObject();
        try {
            out.put("ok", false);
            out.put("needLogin", true);
            out.put("error", "请先登录");
        } catch (Throwable ignored) {
        }
        return out;
    }

    JSONObject play(String bvid, long cid) {
        if (this.cookies == null || !this.cookies.loggedIn()) {
            return loginRequired();
        }
        return playWithQns(bvid, cid, qualityLadder(AppInfoTableDecoder.APPLICATION_INFORMATION_TABLE_ID), false);
    }

    JSONObject playLow(String bvid, long cid) {
        return playWithQns(bvid, cid, new int[]{16}, true);
    }

    JSONObject playQns(String bvid, long cid, int[] qns) {
        return playWithQns(bvid, cid, qns, false);
    }

    JSONObject playQuality(String bvid, long cid, int qn) {
        if (this.cookies == null || !this.cookies.loggedIn()) {
            return loginRequired();
        }
        try {
            return playQuality(bvid, cid, qn, false);
        } catch (Throwable failed) {
            return error(failed);
        }
    }

    /* JADX WARN: Bottom block not found for handler: all -> 0x01a9 */
    /* JADX WARN: Code duplicated, block: B:141:0x018c A[EXC_TOP_SPLITTER, SYNTHETIC] */
    /* JADX WARN: Code duplicated, block: B:97:0x0194 A[Catch: all -> 0x019c, TryCatch #13 {, blocks: (B:95:0x018c, B:97:0x0194, B:98:0x0199), top: B:141:0x018c, outer: #14 }] */
    /* JADX WARN: Code restructure failed: missing block: B:144:0x01aa, code lost:
    
        r0 = th;
     */
    /*
        Code decompiled incorrectly, please refer to instructions dump.
    */
    JSONObject playQuality(String bvid, long cid, int qn, boolean force) throws Throwable {
        if (this.cookies == null || !this.cookies.loggedIn()) {
            throw new IllegalStateException("请先登录");
        }
        Object prefetchLock;
        Object lock;
        JSONObject cached = null;
        JSONObject out;
        int qn2 = NativeTheme.clampQuality(qn);
        String key = playKey(bvid, cid, qn2, false);
        if (force) {
            synchronized (this.playCacheLock) {
                this.playCache.remove(key);
            }
            JSONObject out2 = qn2 == 16 ? playWithQns(bvid, cid, new int[]{16}, false) : playWithQns(bvid, cid, qualityLadder(qn2), false);
            rememberPlay(bvid, cid, qn2, out2, false);
            return out2;
        }
        JSONObject cached2 = cachedPlay(key);
        if (acceptableQuality(cached2, qn2)) {
            Log.i(TAG, "play cache hit " + bvid + " qn=" + qn2);
            return cached2;
        }
        synchronized (this.prefetchFlights) {
            prefetchLock = this.prefetchFlights.get(key);
        }
        if (prefetchLock != null) {
            long deadline = SystemClock.elapsedRealtime() + 2500L;
            synchronized (prefetchLock) {
                while (cachedPlay(key) == null) {
                    boolean stillFlight;
                    synchronized (this.prefetchFlights) {
                        stillFlight = this.prefetchFlights.get(key) == prefetchLock;
                    }
                    if (!stillFlight) {
                        break;
                    }
                    long left = deadline - SystemClock.elapsedRealtime();
                    if (left <= 0L) {
                        break;
                    }
                    try {
                        prefetchLock.wait(Math.min(left, 250L));
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            JSONObject cached3 = cachedPlay(key);
            if (acceptableQuality(cached3, qn2)) {
                Log.i(TAG, "play prefetch hit " + bvid + " qn=" + qn2);
                return cached3;
            }
        }
        synchronized (this.playFlights) {
            Object lock2 = this.playFlights.get(key);
            if (lock2 == null) {
                Object lock3 = new Object();
                this.playFlights.put(key, lock3);
                lock = lock3;
            } else {
                lock = lock2;
            }
        }
        synchronized (lock) {
            JSONObject cached4 = cachedPlay(key);
            try {
                if (acceptableQuality(cached4, qn2)) {
                    try {
                        Log.i(TAG, "play flight hit " + bvid + " qn=" + qn2);
                        synchronized (this.playFlights) {
                            if (this.playFlights.get(key) == lock) {
                                this.playFlights.remove(key);
                            }
                        }
                        return cached4;
                    } catch (Throwable th) {
                        th = th;
                    }
                } else {
                    try {
                        if (qn2 == 16) {
                            try {
                                out = playWithQns(bvid, cid, new int[]{16}, false);
                            } catch (Throwable th2) {
                                th = th2;
                                cached = cached4;
                                synchronized (this.playFlights) {
                                    if (this.playFlights.get(key) == lock) {
                                        this.playFlights.remove(key);
                                    }
                                    throw th;
                                }
                            }
                        } else {
                            try {
                                out = playWithQns(bvid, cid, qualityLadder(qn2), false);
                            } catch (Throwable th3) {
                                th = th3;
                                cached = cached4;
                                synchronized (this.playFlights) {
                                    if (this.playFlights.get(key) == lock) {
                                        this.playFlights.remove(key);
                                    }
                                    throw th;
                                }
                            }
                        }
                        cached = cached4;
                        try {
                            rememberPlay(bvid, cid, qn2, out, false);
                            synchronized (this.playFlights) {
                                if (this.playFlights.get(key) == lock) {
                                    this.playFlights.remove(key);
                                }
                            }
                            return out;
                        } catch (Throwable th4) {
                            th = th4;
                            synchronized (this.playFlights) {
                                if (this.playFlights.get(key) == lock) {
                                    this.playFlights.remove(key);
                                }
                            }
                            throw th;
                        }
                    } catch (Throwable th5) {
                        th = th5;
                    }
                }
            } catch (Throwable th6) {
                th = th6;
            }
            while (true) {
                throw th;
            }
        }
    }

    JSONObject cachedPlayQuality(VideoItem item, int qn) {
        if (item == null || item.bvid == null || item.bvid.isEmpty()
                || this.cookies == null || !this.cookies.loggedIn()) {
            return null;
        }
        int quality = NativeTheme.clampQuality(qn);
        JSONObject cached = cachedPlay(playKey(item.bvid, Math.max(0L, item.cid), quality, false));
        return acceptableQuality(cached, quality) ? cached : null;
    }

    JSONObject resolvePlayForPrefetch(VideoItem item, int qn) {
        if (item == null || item.bvid == null || item.bvid.isEmpty()
                || this.cookies == null || !this.cookies.loggedIn()) {
            return null;
        }
        int quality = NativeTheme.clampQuality(qn);
        JSONObject cached = cachedPlayQuality(item, quality);
        if (cached != null) {
            return cached;
        }
        this.prefetchThread.set(true);
        try {
            JSONObject value = playQuality(item.bvid, Math.max(0L, item.cid), quality, false);
            return value != null && value.optBoolean("ok", false) ? value : null;
        } catch (Throwable error) {
            Log.w(TAG, "prefetch play failed " + item.bvid, error);
            return null;
        } finally {
            this.prefetchThread.remove();
        }
    }

    void prefetchPlayQuality(VideoItem item, int qn) {
        prefetchPlayQuality(item, qn, false, false);
    }

    void prefetchPlayQuality(VideoItem item, int qn, boolean prefetchBytes) {
        prefetchPlayQuality(item, qn, prefetchBytes, false);
    }

    /// Called as soon as a card is touched or handed to the player. Both the
    /// play URL and the first media bytes keep running even after the feed
    /// pauses its background prefetch queue.
    void promotePlayQuality(VideoItem item, int qn) {
        prefetchPlayQuality(item, qn, true, true);
    }

    void prefetchPlayQuality(final VideoItem item, int qn, final boolean prefetchBytes, final boolean urgent) {
        if (item == null || item.bvid == null || item.bvid.isEmpty()
                || this.cookies == null || !this.cookies.loggedIn()) {
            return;
        }
        final int quality = NativeTheme.clampQuality(qn);
        final long cid = Math.max(0L, item.cid);
        final String key = playKey(item.bvid, cid, quality, false);
        synchronized (this.playCacheLock) {
            CachedPlay cached = this.playCache.get(key);
            if (cached != null && cached.fresh() && acceptableQuality(cached.value, quality)) {
                if (prefetchBytes) {
                    prefetchFirstBytes(cached.value, urgent);
                }
                return;
            }
            if (!urgent && this.prefetchQueued >= 10) {
                return;
            }
            if (this.playPrefetching.add(key)) {
                this.prefetchQueued++;
                final PrefetchFlight flight = new PrefetchFlight(key, urgent);
                synchronized (this.prefetchFlights) {
                    this.prefetchFlights.put(key, flight);
                }
                Runnable task = new Runnable() {
                    @Override // java.lang.Runnable
                    public final void run() {
                        BiliApi.this.runPlayPrefetch(
                                item, cid, quality, prefetchBytes, flight, key);
                    }
                };
                if (urgent) {
                    this.urgentPrefetchPool.execute(task);
                } else {
                    this.playPrefetchPool.execute(task);
                }
            } else if (urgent) {
                PrefetchFlight flight;
                synchronized (this.prefetchFlights) {
                    flight = this.prefetchFlights.get(key);
                }
                if (flight != null) {
                    flight.urgent = true;
                    final PrefetchFlight promoted = flight;
                    final VideoItem promotedItem = item;
                    final long promotedCid = cid;
                    final int promotedQuality = quality;
                    this.urgentPrefetchPool.execute(new Runnable() {
                        @Override // java.lang.Runnable
                        public final void run() {
                            BiliApi.this.runPlayPrefetch(
                                    promotedItem, promotedCid, promotedQuality,
                                    true, promoted, key);
                        }
                    });
                }
            }
        }
    }

    private void runPlayPrefetch(VideoItem item, long cid, int quality, boolean prefetchBytes,
                                 PrefetchFlight flight, String key) {
        if (!flight.claim()) {
            return;
        }
        this.prefetchThread.set(true);
        try {
            if (!flight.urgent) {
                Thread.sleep(40L);
            }
            if (!flight.urgent && this.backgroundPrefetchPaused) {
                return;
            }
            JSONObject value = playQualityPrefetch(item.bvid, cid, quality);
            if (prefetchBytes || flight.urgent) {
                prefetchFirstBytes(value, flight.urgent);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Throwable error) {
            Log.w(TAG, "play prefetch failed " + item.bvid, error);
        } finally {
            this.prefetchThread.remove();
            synchronized (this.prefetchFlights) {
                if (this.prefetchFlights.get(key) == flight) {
                    this.prefetchFlights.remove(key);
                }
            }
            synchronized (flight) {
                flight.notifyAll();
            }
            synchronized (this.playCacheLock) {
                this.playPrefetching.remove(key);
                this.prefetchQueued = Math.max(0, this.prefetchQueued - 1);
            }
        }
    }

    private JSONObject playQualityPrefetch(String bvid, long cid, int qn) {
        String key = playKey(bvid, cid, qn, false);
        JSONObject cached = cachedPlay(key);
        if (acceptableQuality(cached, qn)) {
            return cached;
        }
        JSONObject out = playWithQns(bvid, cid, qualityLadder(qn), false);
        rememberPlay(bvid, cid, qn, out, false);
        return out;
    }

    private void prefetchFirstBytes(JSONObject value) {
        prefetchFirstBytes(value, false);
    }

    private void prefetchFirstBytes(JSONObject value, boolean urgent) {
        if (this.context == null || value == null || !value.optBoolean("ok", false)
                || (!urgent && this.backgroundPrefetchPaused)) {
            return;
        }
        String video = value.optString("url", value.optString("remote", ""));
        String audio = value.optString(MimeTypes.BASE_TYPE_AUDIO, "");
        if (video.isEmpty()) {
            return;
        }
        MediaProxy proxy = MediaProxy.get(this.context);
        if (proxy.startupPrefetchActiveOrDone(video, audio)) {
            return;
        }
        Map<String, String> headers = MediaProxy.mediaHeaders(this.cookies);
        proxy.prepareLocalDash(video, audio, headers, value);
    }

    void setBackgroundPrefetchPaused(boolean paused) {
        this.backgroundPrefetchPaused = paused;
        if (!paused && this.context != null) {
            MediaProxy.get(this.context).setPlaybackActive(false);
        }
    }

    void suspendMediaPrefetch() {
        if (this.context != null) {
            MediaProxy.get(this.context).suspendBackgroundDownloads();
        }
    }

    static int[] qualityLadder(int qn) {
        int target = NativeTheme.clampQuality(qn);
        int[] all = {AppInfoTableDecoder.APPLICATION_INFORMATION_TABLE_ID, 112, 80, 74, 64, 32, 16};
        int[] temp = new int[all.length];
        int count = 0;
        for (int value : all) {
            if (value <= target) {
                temp[count] = value;
                count++;
            }
        }
        if (count == 0) {
            temp[count] = 16;
            count++;
        }
        int[] out = new int[count];
        System.arraycopy(temp, 0, out, 0, count);
        return out;
    }

    private static String playKey(String bvid, long cid, int qn, boolean progressive) {
        return (progressive ? "p:" : "d:") + bvid + ":" + cid + ":" + qn;
    }

    private JSONObject cachedPlay(String key) {
        synchronized (this.playCacheLock) {
            CachedPlay cached = this.playCache.get(key);
            if (cached == null) {
                return null;
            }
            if (!cached.fresh()) {
                this.playCache.remove(key);
                return null;
            }
            return cached.value;
        }
    }

    private static boolean acceptableQuality(JSONObject value, int qn) {
        int quality;
        return value != null && value.optBoolean("ok", false) && (quality = value.optInt("quality", 0)) > 0 && quality <= qn && value.optInt("requestedQn", 0) == qn;
    }

    private void rememberPlay(String bvid, long cid, int qn, JSONObject value, boolean progressive) {
        if (value == null || !value.optBoolean("ok", false)) {
            return;
        }
        long resolvedCid = value.optLong(CmcdConfiguration.KEY_CONTENT_ID, cid);
        String key = playKey(bvid, cid, qn, progressive);
        synchronized (this.playCacheLock) {
            this.playCache.put(key, new CachedPlay(value));
            if (resolvedCid > 0 && resolvedCid != cid) {
                this.playCache.put(playKey(bvid, resolvedCid, qn, progressive), new CachedPlay(value));
            }
        }
        persistPlay(key, value);
        if (resolvedCid > 0 && resolvedCid != cid) {
            persistPlay(playKey(bvid, resolvedCid, qn, progressive), value);
        }
    }

    private void persistPlay(final String key, final JSONObject value) {
        if (this.playCacheDir == null || key == null || key.isEmpty()) {
            return;
        }
        this.playCacheWriter.execute(new Runnable() {
        final BiliApi f$0 = BiliApi.this; // from class: com.biibiagent.app.BiliApi$$ExternalSyntheticLambda3
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$persistPlay$4(key, value);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$persistPlay$4(String key, JSONObject value) {
        FileOutputStream out = null;
        try {
            try {
                if (this.playCacheDir.exists() || this.playCacheDir.mkdirs()) {
                    JSONObject wrapper = new JSONObject();
                    wrapper.put("key", key);
                    wrapper.put("at", System.currentTimeMillis());
                    wrapper.put("v", value);
                    File file = new File(this.playCacheDir, safeName(key) + ".json");
                    out = new FileOutputStream(file);
                    out.write(wrapper.toString().getBytes(StandardCharsets.UTF_8));
                    out.close();
                } else {
                    if (0 == 0) {
                        return;
                    }
                    try {
                        out.close();
                    } catch (Throwable th) {
                    }
                }
            } catch (Throwable th2) {
            }
        } catch (Throwable th3) {
            if (out != null) {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void loadPersistedPlayCache() {
        if (this.playCacheDir == null) {
            return;
        }
        try {
            File[] files = this.playCacheDir.listFiles();
            if (files == null) {
                return;
            }
            long now = System.currentTimeMillis();
            int loaded = 0;
            for (File file : files) {
                if (file == null || !file.isFile()) {
                    continue;
                }
                if (now - file.lastModified() > PLAY_CACHE_TTL_MS) {
                    file.delete();
                    continue;
                }
                try {
                    byte[] data = new byte[(int) Math.min(file.length(), 262144L)];
                    FileInputStream in = new FileInputStream(file);
                    int read = in.read(data);
                    in.close();
                    if (read <= 0) {
                        continue;
                    }
                    JSONObject wrapper = new JSONObject(new String(data, 0, read, StandardCharsets.UTF_8));
                    String key = wrapper.optString("key", "");
                    JSONObject value = wrapper.optJSONObject("v");
                    long at = wrapper.optLong("at", 0L);
                    if (key.isEmpty() || value == null || now - at > PLAY_CACHE_TTL_MS) {
                        file.delete();
                        continue;
                    }
                    synchronized (this.playCacheLock) {
                        if (this.playCache.size() >= PLAY_CACHE_MAX) {
                            break;
                        }
                        this.playCache.put(key, new CachedPlay(value, at));
                    }
                    loaded++;
                } catch (Throwable ignored) {
                }
            }
            Log.i(TAG, "play cache loaded=" + loaded);
        } catch (Throwable ignored) {
        }
    }

    /* JADX WARN: Code duplicated, block: B:23:0x0037  */
    private static String safeName(String key) {
        char c;
        StringBuilder out = new StringBuilder(key.length());
        for (int i = 0; i < key.length(); i++) {
            char c2 = key.charAt(i);
            if ((c2 < 'a' || c2 > 'z') && ((c2 < 'A' || c2 > 'Z') && ((c2 < '0' || c2 > '9') && c2 != '-'))) {
                c = '_';
                if (c2 == '_') {
                    c = c2;
                }
            } else {
                c = c2;
            }
            out.append(c);
        }
        return out.toString();
    }

    long resolveCid(String bvid) {
        long cid = firstCid(bvid);
        return cid;
    }

    private static JSONArray availableQualityCodes(JSONObject data, int quality) {
        LinkedHashSet<Integer> codes = new LinkedHashSet<>();
        JSONArray accept = data == null ? null : data.optJSONArray("accept_quality");
        if (accept != null) {
            for (int i = 0; i < accept.length(); i++) {
                int qn = accept.optInt(i, 0);
                if (qn > 0 && qn <= 116) {
                    codes.add(Integer.valueOf(qn));
                }
            }
        }
        if (codes.isEmpty() && quality > 0 && quality <= 116) {
            codes.add(Integer.valueOf(quality));
        }
        JSONArray out = new JSONArray();
        Iterator<Integer> it = codes.iterator();
        while (it.hasNext()) {
            out.put(it.next().intValue());
        }
        return out;
    }

    private static JSONArray availableQualities(JSONObject data, int quality) {
        LinkedHashSet<String> labels = new LinkedHashSet<>();
        JSONArray accept = data == null ? null : data.optJSONArray("accept_quality");
        if (accept != null) {
            for (int i = 0; i < accept.length(); i++) {
                int qn = accept.optInt(i, 0);
                if (qn > 0 && qn <= 116) {
                    String label = qualityLabel(qn);
                    if (!label.isEmpty()) {
                        labels.add(label);
                    }
                }
            }
        }
        if (labels.isEmpty()) {
            labels.add(qualityLabel(quality));
        }
        JSONArray out = new JSONArray();
        Iterator<String> it = labels.iterator();
        while (it.hasNext()) {
            out.put(it.next());
        }
        return out;
    }

    private JSONObject playDash(String bvid, long cid, int ceiling) throws Exception {
        String url = "https://api.bilibili.com/x/player/playurl?bvid=" + bvid + "&cid=" + cid + "&qn=" + AppInfoTableDecoder.APPLICATION_INFORMATION_TABLE_ID + "&fnval=4048&fnver=0&fourk=1&otype=json";
        String raw = playRequest(url);
        try {
            JSONObject json = new JSONObject(raw);
            int code = json.optInt("code", -1);
            Log.i(TAG, "dash playurl code=" + code + " msg=" + json.optString("message"));
            if (code != 0) {
                return null;
            }
            return dashOutput(json.optJSONObject("data"), cid, ceiling);
        } catch (Throwable error) {
            Log.w(TAG, "dash play parse failed", error);
            return null;
        }
    }

    JSONObject playPgcDash(long epId, long cid, int ceiling) {
        if (this.cookies == null || !this.cookies.loggedIn()) {
            return loginRequired();
        }
        try {
            String url = "https://api.bilibili.com/pgc/player/web/playurl?ep_id=" + epId + "&qn=" + AppInfoTableDecoder.APPLICATION_INFORMATION_TABLE_ID + "&fnval=4048&fnver=0&fourk=1&otype=json";
            JSONObject json = new JSONObject(playRequest(url));
            int code = json.optInt("code", -1);
            Log.i(TAG, "pgc dash playurl code=" + code + " msg=" + json.optString("message"));
            if (code != 0) {
                return null;
            }
            JSONObject data = json.optJSONObject("result");
            if (data == null) {
                data = json.optJSONObject("data");
            }
            JSONObject out = dashOutput(data, cid, ceiling);
            if (out != null) {
                out.put("pgc", true);
            }
            return out;
        } catch (Throwable error) {
            Log.w(TAG, "pgc dash play failed", error);
            return null;
        }
    }

    private static JSONObject dashOutput(JSONObject data, long cid, int ceiling) {
        Throwable error = null;
        JSONObject dash;
        int quality;
        String str;
        String str2 = MimeTypes.BASE_TYPE_VIDEO;
        if (data == null) {
            dash = null;
        } else {
            try {
                dash = data.optJSONObject("dash");
            } catch (Throwable th) {
                error = th;
                str2 = TAG;
                Log.w(str2, "dash parse failed", error);
                return null;
            }
        }
        if (dash == null) {
            Log.w(TAG, "dash missing data=" + (data != null));
            return null;
        }
        JSONArray videos = dash.optJSONArray(MimeTypes.BASE_TYPE_VIDEO);
        JSONArray audios = dash.optJSONArray(MimeTypes.BASE_TYPE_AUDIO);
        try {
            if (videos == null || videos.length() == 0) {
                Log.w(TAG, "dash video tracks missing");
                return null;
            }
            int limit = ceiling <= 0 ? 80 : ceiling;
            StringBuilder ids = new StringBuilder();
            for (int i = 0; i < videos.length(); i++) {
                JSONObject t = videos.optJSONObject(i);
                if (t != null) {
                    ids.append(t.optInt("id", 0)).append(',');
                }
            }
            JSONObject video = pickDashVideo(videos, limit);
            Log.i(TAG, "dash tracks limit=" + limit + " ids=" + ((Object) ids) + " selected=" + (video == null ? -1 : video.optInt("id", 0)));
            if (video == null) {
                return null;
            }
            String remote = primaryDashUrl(video);
            if (remote.isEmpty() || (quality = video.optInt("id", 0)) <= 0) {
                return null;
            }
            Log.i(TAG, "dash selected=" + quality + " ceiling=" + limit);
            JSONObject jSONObject = new JSONObject();
            JSONObject dash2 = dash;
            jSONObject.put("ok", true);
            jSONObject.put(CmcdConfiguration.KEY_CONTENT_ID, cid);
            jSONObject.put("url", remote);
            jSONObject.put("remote", remote);
            String videoBackup = backupDashUrl(video, remote);
            if (!videoBackup.isEmpty()) {
                jSONObject.put("backup", videoBackup);
            }
            JSONObject audio = pickDashAudio(audios);
            String str3 = "id";
            if (audio != null) {
                try {
                    String audioURL = primaryDashUrl(audio);
                    if (!audioURL.isEmpty()) {
                        jSONObject.put(MimeTypes.BASE_TYPE_AUDIO, audioURL);
                        String audioBackup = backupDashUrl(audio, audioURL);
                        if (!audioBackup.isEmpty()) {
                            jSONObject.put("audioBackup", audioBackup);
                        }
                        putSegmentBase(jSONObject, MimeTypes.BASE_TYPE_AUDIO, audio);
                        jSONObject.put("audioCodecs", audio.optString("codecs", ""));
                        jSONObject.put("audioBandwidth", audio.optLong("bandwidth", 0L));
                        jSONObject.put("audioMimeType", audio.optString("mimeType", audio.optString("mime_type", MimeTypes.AUDIO_MP4)));
                    }
                } catch (Throwable th2) {
                    error = th2;
                    str2 = TAG;
                    Log.w(str2, "dash parse failed", error);
                    return null;
                }
            }
            putSegmentBase(jSONObject, MimeTypes.BASE_TYPE_VIDEO, video);
            String str4 = "";
            jSONObject.put("videoCodecs", video.optString("codecs", str4));
            jSONObject.put("videoBandwidth", video.optLong("bandwidth", 0L));
            jSONObject.put("videoWidth", video.optInt("width", 0));
            jSONObject.put("videoHeight", video.optInt("height", 0));
            jSONObject.put("videoFrameRate", video.optDouble("frameRate", video.optDouble("frame_rate", 0.0d)));
            jSONObject.put("videoMimeType", video.optString("mimeType", video.optString("mime_type", MimeTypes.VIDEO_MP4)));
            jSONObject.put("videoCodecId", video.optInt("codecid", 0));
            String str5 = "dash primary video=" + mediaHost(remote) + " audio=" + (audio != null ? mediaHost(jSONObject.optString(MimeTypes.BASE_TYPE_AUDIO, str4)) : "");
            str2 = TAG;
            try {
                Log.i(str2, str5);
                jSONObject.put("quality", quality);
                jSONObject.put("requestedQn", limit);
                jSONObject.put("qualityLabel", qualityLabel(quality));
                jSONObject.put("format", "dash");
                TreeSet<Integer> codes = new TreeSet<>((Comparator<? super Integer>) Collections.reverseOrder());
                int i2 = 0;
                while (i2 < videos.length()) {
                    JSONObject track = videos.optJSONObject(i2);
                    if (track == null) {
                        str = str3;
                    } else {
                        str = str3;
                        int id = track.optInt(str, 0);
                        int codecid = track.optInt("codecid", 0);
                        if (id > 0 && id <= 116) {
                            if (codecid == 7 || codecid == 12) {
                                codes.add(Integer.valueOf(id));
                            }
                        }
                    }
                    i2++;
                    str3 = str;
                }
                JSONArray qnRows = new JSONArray();
                JSONArray labelRows = new JSONArray();
                for (Integer value : codes) {
                    qnRows.put(value);
                    labelRows.put(qualityLabel(value.intValue()));
                }
                if (qnRows.length() == 0) {
                    qnRows.put(quality);
                    labelRows.put(qualityLabel(quality));
                }
                jSONObject.put("availableQn", qnRows);
                jSONObject.put("available", labelRows);
                long durationMs = data.optLong("timelength", 0L);
                if (durationMs <= 0) {
                    durationMs = Math.round(dash2.optDouble("duration", 0.0d) * 1000.0d);
                }
                if (durationMs > 0) {
                    jSONObject.put("durationMs", durationMs);
                }
                return jSONObject;
            } catch (Throwable th3) {
                error = th3;
                Log.w(str2, "dash parse failed", error);
                return null;
            }
        } catch (Throwable th4) {
            error = th4;
        }
        return error(error);
    }

    private static JSONObject pickDashVideo(JSONArray videos, int ceiling) {
        JSONObject best = null;
        int bestQn = 0;
        int bestCodec = 0;
        for (int i = 0; i < videos.length(); i++) {
            JSONObject track = videos.optJSONObject(i);
            if (track != null) {
                int qn = track.optInt("id", 0);
                int codecid = track.optInt("codecid", 0);
                if (qn > 0 && qn <= ceiling && (codecid == 7 || codecid == 12)) {
                    int codecRank = codecid == 7 ? 3 : 2;
                    if (qn > bestQn || (qn == bestQn && codecRank > bestCodec)) {
                        best = track;
                        bestQn = qn;
                        bestCodec = codecRank;
                    }
                }
            }
        }
        return best;
    }

    private static JSONObject pickDashAudio(JSONArray audios) {
        if (audios == null || audios.length() == 0) {
            return null;
        }
        int[] preferred = {30280, 30232, 30216};
        for (int id : preferred) {
            for (int i = 0; i < audios.length(); i++) {
                JSONObject track = audios.optJSONObject(i);
                if (track != null && track.optInt("id", 0) == id) {
                    return track;
                }
            }
        }
        for (int i2 = 0; i2 < audios.length(); i2++) {
            JSONObject track2 = audios.optJSONObject(i2);
            if (track2 != null) {
                String codecs = track2.optString("codecs", "").toLowerCase(Locale.ROOT);
                if (codecs.contains("mp4a")) {
                    return track2;
                }
            }
        }
        return null;
    }

    private static String primaryDashUrl(JSONObject track) {
        if (track == null) {
            return "";
        }
        String base = track.optString("baseUrl", "");
        if (base.isEmpty()) {
            base = track.optString("base_url", "");
        }
        if (!base.trim().isEmpty()) {
            return normalizeMediaUrl(base);
        }
        List<String> urls = dashUrls(track);
        return urls.isEmpty() ? "" : urls.get(0);
    }

    private static String backupDashUrl(JSONObject track, String primary) {
        if (track == null || primary == null) {
            return "";
        }
        for (String candidate : dashUrls(track)) {
            if (!candidate.isEmpty() && !candidate.equals(primary)) {
                return candidate;
            }
        }
        return "";
    }

    private static void putSegmentBase(JSONObject out, String prefix, JSONObject track) {
        JSONObject base = track.optJSONObject("segment_base");
        if (base == null) {
            base = track.optJSONObject("SegmentBase");
        }
        if (base == null) {
            return;
        }
        String init = base.optString("initialization", base.optString("Initialization", ""));
        String index = base.optString("index_range", base.optString("indexRange", ""));
        try {
            if (validRange(init)) {
                out.put(prefix + "Init", init);
            }
            if (validRange(index)) {
                out.put(prefix + "Index", index);
            }
        } catch (Throwable th) {
        }
    }

    private static boolean validRange(String value) {
        int dash;
        if (value == null || (dash = value.indexOf(45)) <= 0 || dash >= value.length() - 1) {
            return false;
        }
        try {
            long start = Long.parseLong(value.substring(0, dash).trim());
            long end = Long.parseLong(value.substring(dash + 1).trim());
            return start >= 0 && end >= start;
        } catch (Throwable th) {
            return false;
        }
    }

    private static List<String> dashUrls(JSONObject track) {
        List<String> raw = new ArrayList<>();
        String base = track.optString("baseUrl", "");
        if (base.isEmpty()) {
            base = track.optString("base_url", "");
        }
        if (!base.trim().isEmpty()) {
            raw.add(normalizeMediaUrl(base));
        }
        JSONArray backups = track.optJSONArray("backupUrl");
        if (backups == null) {
            backups = track.optJSONArray("backup_url");
        }
        if (backups != null) {
            for (int i = 0; i < backups.length(); i++) {
                String value = backups.optString(i, "");
                if (!value.trim().isEmpty()) {
                    raw.add(normalizeMediaUrl(value));
                }
            }
        }
        List<String> unique = new ArrayList<>(new LinkedHashSet(raw));
        Collections.sort(unique, new Comparator<String>() {
            @Override // java.util.Comparator
            public int compare(String left, String right) {
                return Integer.compare(BiliApi.mediaHostScore(right), BiliApi.mediaHostScore(left));
            }
        });
        return unique;
    }

    private static String normalizeMediaUrl(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.startsWith("//")) {
            return "https:" + value;
        }
        return value.startsWith("http://") ? "https://" + value.substring(7) : value;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static int mediaHostScore(String raw) {
        try {
            String host = new URI(raw).getHost();
            if (host == null) {
                return 0;
            }
            String host2 = host.toLowerCase(Locale.ROOT);
            int score = host2.contains("bilivideo.com") ? 0 + 40 : 0;
            if (host2.contains("hdslb.com")) {
                score += 20;
            }
            if (host2.contains("akamaized.net")) {
                score -= 30;
            }
            if (host2.contains("mcdn.bilivideo.cn")) {
                score -= 35;
            }
            if (host2.startsWith("upos-sz-mirror")) {
                score += 8;
            }
            return raw.startsWith("https://") ? score + 4 : score;
        } catch (Throwable th) {
            return 0;
        }
    }

    private static String mediaHost(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        try {
            String host = new URI(raw).getHost();
            return host == null ? "" : host;
        } catch (Throwable th) {
            return "";
        }
    }

    private JSONObject playWithQns(String bvid, long cid, int[] qns, boolean prefetchPreview) {
        return playWithQns(bvid, cid, qns, prefetchPreview, true);
    }

    private JSONObject playWithQns(String bvid, long cid, int[] qns, boolean prefetchPreview, boolean allowDash) {
        if (this.cookies == null || !this.cookies.loggedIn()) {
            return loginRequired();
        }
        new JSONObject();
        long startedAt = System.currentTimeMillis();
        try {
            Log.i(TAG, "play request bvid=" + bvid + " cid=" + cid + " cookie=" + this.cookies.header().length());
            if (cid <= 0) {
                long pageCid = firstCid(bvid);
                if (pageCid > 0) {
                    cid = pageCid;
                }
            }
            if (cid <= 0) {
                throw new IllegalStateException("cid not found");
            }
            if (!allowDash) {
                throw new IllegalStateException("primary DASH pipeline required");
            }
            int ceiling = qns.length > 0 ? qns[0] : AppInfoTableDecoder.APPLICATION_INFORMATION_TABLE_ID;
            JSONObject dash = playDash(bvid, cid, ceiling);
            if (dash == null || !dash.optBoolean("ok", false)) {
                throw new IllegalStateException("playurl unavailable");
            }
            dash.put("elapsedMs", System.currentTimeMillis() - startedAt);
            return dash;
        } catch (Throwable error) {
            Log.w(TAG, "play failed", error);
            return error(error);
        }
    }

    private long firstCid(String bvid) {
        try {
            String raw = playRequest("https://api.bilibili.com/x/player/pagelist?bvid=" + bvid);
            Log.i(TAG, "pagelist " + bvid + " len=" + raw.length() + " head=" + raw.substring(0, Math.min(120, raw.length())));
            JSONArray data = new JSONObject(raw).optJSONArray("data");
            if (data != null && data.length() > 0) {
                return data.getJSONObject(0).optLong(CmcdConfiguration.KEY_CONTENT_ID, 0L);
            }
        } catch (Throwable error) {
            Log.w(TAG, "pagelist failed", error);
        }
        return 0L;
    }

    JSONObject danmaku(long cid) {
        try {
            String raw = this.cookies.request("https://comment.bilibili.com/" + cid + ".xml", null, null);
            Log.i(TAG, "danmaku cdn cid=" + cid + " len=" + raw.length() + " head=" + raw.substring(0, Math.min(90, raw.length())));
            JSONArray items = parseDanmakuXML(raw);
            if (items == null) {
                String raw2 = this.cookies.request("https://api.bilibili.com/x/v1/dm/list.so?oid=" + cid, null, null);
                Log.i(TAG, "danmaku api cid=" + cid + " len=" + raw2.length() + " head=" + raw2.substring(0, Math.min(90, raw2.length())));
                items = parseDanmakuXML(raw2);
            }
            if (items == null) {
                return error(new IllegalStateException("danmaku unavailable"));
            }
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("items", items);
            return out;
        } catch (Throwable error) {
            Log.w(TAG, "danmaku failed", error);
            return error(error);
        }
    }

    private static JSONArray parseDanmakuXML(String raw) throws Exception {
        if (raw == null) {
            return null;
        }
        if (!raw.contains("<chatserver>") && !raw.contains("<chatid>") && !raw.contains("<d p=\"")) {
            return null;
        }
        JSONArray items = new JSONArray();
        Matcher matcher = Pattern.compile("<d p=\"([^\"]+)\"[^>]*>(.*?)</d>", 32).matcher(raw);
        int count = 0;
        while (matcher.find() && count < 1600) {
            String[] parts = matcher.group(1).split(",");
            if (parts.length >= 4) {
                JSONObject row = new JSONObject();
                row.put("t", Double.parseDouble(parts[0]));
                row.put("mode", Integer.parseInt(parts[1]));
                row.put("color", Integer.parseInt(parts[3]));
                String text = Html.fromHtml(matcher.group(2), 0).toString();
                row.put("text", text);
                items.put(row);
                count++;
            }
        }
        return items;
    }

    JSONObject comments(long aid, int page) {
        Throwable error = null;
        String str;
        String str2 = "like";
        String str3 = "rcount";
        String str4 = "rpid";
        JSONObject jSONObject = new JSONObject();
        try {
            try {
                String raw = this.cookies.request("https://api.bilibili.com/x/v2/reply?type=1&oid=" + aid + "&pn=" + Math.max(1, page) + "&sort=2", null, null);
                JSONObject json = new JSONObject(raw);
                JSONObject data = json.optJSONObject("data");
                JSONArray replies = data == null ? null : data.optJSONArray("replies");
                JSONArray jSONArray = new JSONArray();
                if (replies != null) {
                    int i = 0;
                    while (i < replies.length()) {
                        JSONObject reply = replies.optJSONObject(i);
                        if (reply == null) {
                            str = str4;
                        } else {
                            JSONObject member = reply.optJSONObject("member");
                            JSONObject content = reply.optJSONObject("content");
                            JSONObject row = new JSONObject();
                            row.put(str4, reply.optLong(str4, 0L));
                            row.put(str3, reply.optInt(str3, 0));
                            row.put("user", member != null ? member.optString("uname", "鐢ㄦ埛") : "鐢ㄦ埛");
                            row.put("avatar", member == null ? "" : https(member.optString("avatar", "")));
                            row.put("message", content == null ? "" : content.optString("message", ""));
                            row.put(str2, reply.optInt(str2, 0));
                            row.put("time", reply.optLong("ctime", 0L));
                            JSONObject emotes = new JSONObject();
                            JSONObject emoteMap = content == null ? null : content.optJSONObject("emote");
                            if (emoteMap != null) {
                                Iterator<String> keys = emoteMap.keys();
                                while (keys.hasNext()) {
                                    String key = keys.next();
                                    JSONObject value = emoteMap.optJSONObject(key);
                                    JSONObject emoteMap2 = emoteMap;
                                    String url = value == null ? "" : value.optString("url", "");
                                    if (!key.isEmpty() && !url.isEmpty()) {
                                        emotes.put(key, https(url));
                                    }
                                    emoteMap = emoteMap2;
                                    str4 = str4;
                                }
                                str = str4;
                            } else {
                                str = str4;
                            }
                            row.put("emotes", emotes);
                            jSONArray.put(row);
                        }
                        i++;
                        raw = raw;
                        str2 = str2;
                        json = json;
                        str4 = str;
                        str3 = str3;
                    }
                }
                jSONObject.put("ok", true);
                jSONObject.put("items", jSONArray);
                JSONObject pageInfo = data == null ? null : data.optJSONObject("page");
                jSONObject.put("count", pageInfo == null ? jSONArray.length() : pageInfo.optInt("count", jSONArray.length()));
                return jSONObject;
            } catch (Throwable th) {
                error = th;
                Log.w(TAG, "comments failed", error);
                JSONObject out = error(error);
                return out;
            }
        } catch (Throwable th2) {
            error = th2;
        }
        return error(error);
    }

    JSONObject qrGenerate() {
        JSONObject out = new JSONObject();
        try {
            String raw = this.cookies.request("https://passport.bilibili.com/x/passport-login/web/qrcode/generate", passportHeaders(), null);
            JSONObject json = new JSONObject(raw);
            if (json.optInt("code", -1) != 0) {
                out.put("ok", false);
                out.put("error", json.optString("message", "二维码生成失败"));
                return out;
            }
            JSONObject data = json.optJSONObject("data");
            out.put("ok", true);
            out.put("url", data == null ? "" : data.optString("url", ""));
            out.put("key", data != null ? data.optString("qrcode_key", "") : "");
            return out;
        } catch (Throwable error) {
            return error(error);
        }
    }

    JSONObject qrPoll(String key) {
        JSONObject out = new JSONObject();
        try {
            Map<String, String> headers = passportHeaders();
            String raw = this.cookies.request("https://passport.bilibili.com/x/passport-login/web/qrcode/poll?qrcode_key=" + enc(key), headers, null);
            JSONObject json = new JSONObject(raw);
            JSONObject data = json.optJSONObject("data");
            int state = data == null ? -1 : data.optInt("code", -1);
            out.put("ok", json.optInt("code", -1) == 0);
            out.put("state", state);
            out.put("message", data == null ? json.optString("message", "") : data.optString("message", ""));
            String url = data != null ? data.optString("url", "") : "";
            out.put("url", url);
            if (state == 0) {
                Map<String, String> parsed = parseQuery(url);
                StringBuilder header = new StringBuilder();
                for (Map.Entry<String, String> entry : parsed.entrySet()) {
                    if (header.length() > 0) {
                        header.append("; ");
                    }
                    header.append(entry.getKey()).append('=').append(entry.getValue());
                }
                if (header.length() > 0) {
                    this.cookies.importHeader(header.toString());
                }
                JSONObject session = session();
                session.put("ok", true);
                session.put("loggedIn", true);
                return session;
            }
            return out;
        } catch (Throwable error) {
            return error(error);
        }
    }

    private static Map<String, String> parseQuery(String url) {
        Map<String, String> out = new HashMap<>();
        if (url == null || url.isEmpty()) {
            return out;
        }
        int index = url.indexOf(63);
        String query = index >= 0 ? url.substring(index + 1) : url;
        for (String part : query.split("&")) {
            String[] pair = part.split("=", 2);
            if (pair.length == 2) {
                try {
                    out.put(URLDecoder.decode(pair[0], Key.STRING_CHARSET_NAME), URLDecoder.decode(pair[1], Key.STRING_CHARSET_NAME));
                } catch (Throwable th) {
                }
            }
        }
        return out;
    }

    JSONObject session() {
        boolean login;
        JSONObject out = new JSONObject();
        try {
            String raw = this.cookies.request("https://api.bilibili.com/x/web-interface/nav", null, null);
            JSONObject data = new JSONObject(raw).optJSONObject("data");
            boolean z = false;
            if (data != null && data.optBoolean("isLogin", false)) {
                login = true;
            } else {
                login = false;
            }
            out.put("ok", true);
            if (login || this.cookies.loggedIn()) {
                z = true;
            }
            out.put("loggedIn", z);
            out.put("name", data == null ? "" : data.optString("uname", ""));
            out.put("mid", data != null ? data.optLong("mid", 0L) : 0L);
            return out;
        } catch (Throwable th) {
            try {
                out = new JSONObject();
                out.put("ok", true);
                out.put("loggedIn", this.cookies.loggedIn());
                out.put("name", "");
                return out;
            } catch (Throwable th2) {
                return out;
            }
        }
    }

    JSONObject loginCaptcha() {
        JSONObject out = new JSONObject();
        try {
            String raw = this.cookies.request("https://passport.bilibili.com/x/passport-login/captcha?source=main_web", null, null);
            JSONObject json = new JSONObject(raw);
            if (json.optInt("code", -1) != 0) {
                out.put("ok", false);
                out.put("error", json.optString("message", "楠岃瘉鐮佸垵濮嬪寲澶辫触"));
                return out;
            }
            JSONObject data = json.optJSONObject("data");
            JSONObject gee = data != null ? data.optJSONObject("geetest") : null;
            if (data != null && gee != null) {
                out.put("ok", true);
                out.put("type", data.optString("type", "geetest"));
                out.put("token", data.optString("token", ""));
                out.put("gt", gee.optString("gt", ""));
                out.put("challenge", gee.optString("challenge", ""));
                return out;
            }
            out.put("ok", false);
            out.put("error", "验证码参数为空");
            return out;
        } catch (Throwable error) {
            return error(error);
        }
    }

    JSONObject smsSend(String tel, String cid, String token, String challenge, String validate, String seccode) {
        Throwable error = null;
        JSONObject out = new JSONObject();
        try {
            String body = "cid=" + enc(cid) + "&tel=" + enc(tel) + "&source=main_web&token=" + enc(token) + "&challenge=" + enc(challenge) + "&validate=" + enc(validate) + "&seccode=" + enc(seccode);
            try {
                String raw = this.cookies.request("https://passport.bilibili.com/x/passport-login/web/sms/send", passportHeaders(), "POST", body);
                JSONObject json = new JSONObject(raw);
                int code = json.optInt("code", -1);
                out.put("ok", code == 0);
                out.put("code", code);
                out.put("message", json.optString("message", ""));
                JSONObject data = json.optJSONObject("data");
                out.put("captchaKey", data != null ? data.optString("captcha_key", "") : "");
                return out;
            } catch (Throwable th) {
                error = th;
                return error(error);
            }
        } catch (Throwable th2) {
            error = th2;
        }
        return error(error);
    }

    JSONObject smsLogin(String tel, String cid, String code, String captchaKey) {
        JSONObject out = new JSONObject();
        try {
            String body = "cid=" + enc(cid) + "&tel=" + enc(tel) + "&code=" + enc(code) + "&source=main_web&captcha_key=" + enc(captchaKey);
            String raw = this.cookies.request("https://passport.bilibili.com/x/passport-login/web/login/sms", passportHeaders(), "POST", body);
            JSONObject json = new JSONObject(raw);
            int result = json.optInt("code", -1);
            if (result != 0) {
                out.put("ok", false);
                out.put("code", result);
                out.put("error", json.optString("message", "鐭\ue15d俊鐧诲綍澶辫触"));
                return out;
            }
            JSONObject session = session();
            session.put("ok", true);
            session.put("loggedIn", true);
            return session;
        } catch (Throwable error) {
            return error(error);
        }
    }

    private static Map<String, String> passportHeaders() {
        Map<String, String> headers = new HashMap<>();
        headers.put(HttpHeaders.REFERER, "https://passport.bilibili.com/login");
        headers.put(HttpHeaders.ORIGIN, "https://passport.bilibili.com");
        return headers;
    }

    private static String enc(String value) {
        try {
            return URLEncoder.encode(value == null ? "" : value, Key.STRING_CHARSET_NAME);
        } catch (Throwable th) {
            return "";
        }
    }

    String shareContent(long aid, String title) {
        if (aid <= 0) {
            return "";
        }
        String key = shareKey(aid, title);
        String cached = this.shareCache.get(key);
        if (cached != null && !cached.isEmpty()) {
            return cached;
        }
        try {
            this.cookies.ensureBuvid();
            String buvid = this.cookies.get("buvid3");
            if (buvid == null || buvid.isEmpty()) {
                buvid = "biibiagent";
            }
            String body = "platform=unix&share_channel=COPY&share_id=" + enc("main.ugc-video-detail.0.0.pv") + "&share_mode=4&oid=" + aid + "&buvid=" + enc(buvid) + "&build=7710300&share_title=" + enc(title == null ? "" : title) + "&ts=" + (System.currentTimeMillis() / 1000);
            String raw = this.cookies.request("https://api.bilibili.com/x/share/click", null, "POST", body);
            JSONObject json = new JSONObject(raw);
            JSONObject data = json.optJSONObject("data");
            String content = data == null ? "" : data.optString("content", "");
            String content2 = content == null ? "" : content.trim();
            if (!content2.isEmpty()) {
                this.shareCache.put(key, content2);
            }
            return content2;
        } catch (Throwable error) {
            Log.w(TAG, "share content failed", error);
            return "";
        }
    }

    String cachedShareContent(long aid, String title) {
        String cached;
        if (aid <= 0 || (cached = this.shareCache.get(shareKey(aid, title))) == null || cached.isEmpty()) {
            return null;
        }
        return cached;
    }

    void prefetchShareContent(final long aid, final String title) {
        if (aid <= 0) {
            return;
        }
        final String key = shareKey(aid, title);
        if (this.shareCache.get(key) != null) {
            return;
        }
        synchronized (this.sharePrefetching) {
            if (this.sharePrefetching.add(key)) {
                Thread thread = new Thread(new Runnable() {
        final BiliApi f$0 = BiliApi.this; // from class: com.biibiagent.app.BiliApi$$ExternalSyntheticLambda6
                    @Override // java.lang.Runnable
                    public final void run() {
                        this.f$0.lambda$prefetchShareContent$5(aid, title, key);
                    }
                }, "biibiagent-share-warm");
                thread.setDaemon(true);
                thread.start();
            }
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$prefetchShareContent$5(long aid, String title, String key) {
        try {
            shareContent(aid, title);
            synchronized (this.sharePrefetching) {
                this.sharePrefetching.remove(key);
            }
        } catch (Throwable th) {
            synchronized (this.sharePrefetching) {
                this.sharePrefetching.remove(key);
                throw th;
            }
        }
    }

    private static String shareKey(long aid, String title) {
        return aid + ":" + (title == null ? "" : title);
    }

    void logout() {
        this.cookies.clear();
    }

    private JSONObject video(JSONObject item, boolean search) {
        String owner;
        long play;
        long like;
        long coin;
        long favorite;
        JSONObject out = new JSONObject();
        String title = item.optString("title", "瑙嗛\ue576");
        String title2 = strip(title);
        String pic = https(item.optString("pic", item.optString("cover", item.optString("cover_url", item.optString("pic_url", "")))));
        String pic43 = https(item.optString("cover43", item.optString("pic_4_3", item.optString("cover_4_3", item.optString("pic43", "")))));
        JSONObject ownerObj = item.optJSONObject("owner");
        if (ownerObj == null) {
            owner = item.optString("author", "UP 主");
        } else {
            owner = ownerObj.optString("name", "UP 主");
        }
        String owner2 = strip(owner);
        String duration = search ? item.optString("duration", "00:00") : duration(item.optInt("duration", 0));
        long play2 = 0;
        String duration2 = duration;
        if (search) {
            String playRaw = item.optString("play", "0");
            try {
                play2 = Long.parseLong(playRaw);
            } catch (Throwable th) {
            }
            play = play2;
            like = 0;
            coin = 0;
            favorite = 0;
        } else {
            JSONObject stat = item.optJSONObject("stat");
            if (stat == null) {
                play = 0;
                like = 0;
                coin = 0;
                favorite = 0;
            } else {
                long play3 = stat.optLong("view", 0L);
                long like2 = stat.optLong("like", 0L);
                long coin2 = stat.optLong("coin", 0L);
                long favorite2 = stat.optLong("favorite", 0L);
                play = play3;
                like = like2;
                coin = coin2;
                favorite = favorite2;
            }
        }
        try {
            out.put("bvid", item.optString("bvid", ""));
            out.put("aid", item.optLong("aid", item.optLong("id", 0L)));
            out.put(CmcdConfiguration.KEY_CONTENT_ID, item.optLong(CmcdConfiguration.KEY_CONTENT_ID, 0L));
            out.put("durationSec", Math.max(0, item.optInt("duration", 0)));
            out.put("track_id", item.optString("track_id", item.optString("trackId", "")));
            out.put("from_spmid", item.optString("from_spmid", ""));
            out.put("tid", item.optLong("tid", 0L));
            out.put("tname", item.optString("tname", ""));
            out.put("is_followed", item.optInt("is_followed", 0));
            JSONObject rcmdReasonObj = item.optJSONObject("rcmd_reason");
            if (rcmdReasonObj != null) {
                out.put("rcmd_reason", strip(rcmdReasonObj.optString("content", "")));
                out.put("rcmd_reason_type", rcmdReasonObj.optInt("reason_type", 0));
            } else {
                out.put("rcmd_reason", item.optString("rcmd_reason", ""));
            }
            out.put("title", title2);
            try {
                out.put("pic", pic);
                out.put("pic43", pic43);
                out.put("owner", owner2);
                if (ownerObj == null) {
                    try {
                        out.put("mid", item.optLong("mid", 0L));
                        out.put("ownerFace", https(item.optString("upic", "")));
                        out.put("duration", duration2);
                        long play4 = play;
                        out.put("play", play4);
                        out.put("playText", count(play4));
                        out.put("like", like);
                        out.put("coin", coin);
                        out.put("favorite", favorite);
                        long favorite3 = item.optLong("ctime", 0L);
                        out.put("pubdate", item.optLong("pubdate", favorite3));
                        out.put("desc", strip(item.optString("desc", item.optString("description", ""))));
                        out.put("meta", owner2 + " 路 " + count(play4) + " 鎾\ue15f斁");
                    } catch (Throwable th2) {
                    }
                } else {
                    try {
                        out.put("mid", ownerObj.optLong("mid", 0L));
                        out.put("ownerFace", https(ownerObj.optString("face", "")));
                        try {
                            out.put("duration", duration2);
                            long play5 = play;
                            try {
                                out.put("play", play5);
                                out.put("playText", count(play5));
                                try {
                                    out.put("like", like);
                                    try {
                                        out.put("coin", coin);
                                        try {
                                            out.put("favorite", favorite);
                                            try {
                                                long favorite4 = item.optLong("ctime", 0L);
                                                out.put("pubdate", item.optLong("pubdate", favorite4));
                                                out.put("desc", strip(item.optString("desc", item.optString("description", ""))));
                                                out.put("meta", owner2 + " 路 " + count(play5) + " 鎾\ue15f斁");
                                            } catch (Throwable th3) {
                                            }
                                        } catch (Throwable th4) {
                                        }
                                    } catch (Throwable th5) {
                                    }
                                } catch (Throwable th6) {
                                }
                            } catch (Throwable th7) {
                            }
                        } catch (Throwable th8) {
                        }
                    } catch (Throwable th9) {
                    }
                }
            } catch (Throwable th10) {
            }
        } catch (Throwable th11) {
        }
        return out;
    }

    private static String duration(int seconds) {
        int s = Math.max(0, seconds);
        int h = s / 3600;
        int m = (s % 3600) / 60;
        int r = s % 60;
        return h > 0 ? String.format(Locale.CHINA, "%d:%02d:%02d", Integer.valueOf(h), Integer.valueOf(m), Integer.valueOf(r)) : String.format(Locale.CHINA, "%02d:%02d", Integer.valueOf(m), Integer.valueOf(r));
    }

    private static String count(long n) {
        if (n >= 100000000) {
            return String.format(Locale.CHINA, "%.1f 亿", Double.valueOf(n / 1.0E8d));
        }
        return n >= Renderer.DEFAULT_DURATION_TO_PROGRESS_US ? String.format(Locale.CHINA, "%.1f 万", Double.valueOf(n / 10000.0d)) : String.valueOf(n);
    }

    private static String qualityLabel(int q) {
        switch (q) {
            case 16:
                return "360P";
            case 32:
                return "480P";
            case 64:
                return "720P";
            case 74:
                return "720P60";
            case 80:
                return "1080P";
            case 112:
                return "1080P+";
            case AppInfoTableDecoder.APPLICATION_INFORMATION_TABLE_ID /* 116 */:
                return "1080P60";
            case 120:
                return "1080P60";
            default:
                return q + "P";
        }
    }

    private static String https(String url) {
        if (url == null) {
            return "";
        }
        if (url.startsWith("//")) {
            return "https:" + url;
        }
        return url.startsWith("http://") ? "https://" + url.substring(7) : url;
    }

    private static String strip(String html) {
        if (html == null) {
            return "";
        }
        String text = html.replaceAll("<[^>]+>", "");
        return text.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ");
    }

    private String playRequest(String url) throws Exception {
        int timeout = Boolean.TRUE.equals(this.prefetchThread.get()) ? 10000 : 3000;
        return this.cookies.request(url, null, null, null, timeout);
    }

    private static JSONObject error(Throwable error) {
        String simpleName;
        JSONObject out = new JSONObject();
        try {
            out.put("ok", false);
            if (error == null) {
                simpleName = EnvironmentCompat.MEDIA_UNKNOWN;
            } else {
                simpleName = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
            }
            out.put("error", simpleName);
            out.put("network", isNetworkError(error));
        } catch (Throwable th) {
        }
        return out;
    }

    private static boolean isNetworkError(Throwable error) {
        Throwable current = error;
        for (int depth = 0; current != null && depth < 8; depth++) {
            if (current instanceof IOException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
