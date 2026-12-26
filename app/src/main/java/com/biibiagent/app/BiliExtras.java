package com.biibiagent.app;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Account, community and PGC APIs used by the native UI. */
final class BiliExtras {
    private static final String TAG = "BiiBiiAgentExtras";
    private static final int[] WBI_MIXIN_KEY = {
        46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
        27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
        37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4,
        22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52
    };
    private final CookieStore cookies;
    private final BiliApi api;
    private long cachedMid = 0;
    private long cachedFolderId = 0;
    private String cachedWbiKey = "";
    private long cachedWbiAt = 0;
    private static final TtlCache<String, JSONObject> dynamicCache = new TtlCache<>(75_000L, 8);
    private static final TtlCache<String, JSONObject> videoInfoCache = new TtlCache<>(20_000L, 6);
    private static final TtlCache<String, JSONObject> relatedCache = new TtlCache<>(60_000L, 6);
    private static final ExecutorService detailPool = Executors.newFixedThreadPool(2, new ThreadFactory() {
        @Override // java.util.concurrent.ThreadFactory
        public Thread newThread(Runnable task) {
            Thread thread = new Thread(task, "biibiagent-detail");
            thread.setDaemon(true);
            return thread;
        }
    });
    private static final ExecutorService dmPool = Executors.newFixedThreadPool(6, new ThreadFactory() {
        @Override // java.util.concurrent.ThreadFactory
        public Thread newThread(Runnable task) {
            Thread thread = new Thread(task, "biibiagent-dm");
            thread.setDaemon(true);
            return thread;
        }
    });
    private static final ExecutorService historyMetaPool = Executors.newFixedThreadPool(6, new ThreadFactory() {
        @Override // java.util.concurrent.ThreadFactory
        public Thread newThread(Runnable task) {
            Thread thread = new Thread(task, "biibiagent-history-meta");
            thread.setDaemon(true);
            return thread;
        }
    });
    private static final TtlCache<String, JSONObject> historyMetaCache = new TtlCache<>(300_000L, 128);
    private static final String DM_DEVICE_ID = UUID.randomUUID().toString().toUpperCase(Locale.US);
    private final Map<Long, JSONObject> dmCardCache = new ConcurrentHashMap<>();
    private final Map<String, Object> dynamicFlights = new HashMap<>();
    private final Map<String, Object> videoInfoFlights = new HashMap<>();
    private final Map<String, Object> relatedFlights = new HashMap<>();
    private final AtomicBoolean dynamicPrefetching = new AtomicBoolean();

    BiliExtras(CookieStore cookies, BiliApi api) {
        this.cookies = cookies;
        this.api = api;
    }

    /* ---------- account ---------- */

    JSONObject account() {
        JSONObject out = new JSONObject();
        try {
            JSONObject data = navData();
            boolean login = data != null && data.optBoolean("isLogin", false);
            JSONObject level = data == null ? null : data.optJSONObject("level_info");
            JSONObject vip = data == null ? null : data.optJSONObject("vip");
            long mid = data == null ? 0 : data.optLong("mid", 0);
            out.put("ok", true);
            out.put("loggedIn", login || cookies.loggedIn());
            out.put("hasSession", cookies.loggedIn());
            out.put("name", data == null ? "" : data.optString("uname", ""));
            out.put("face", data == null ? "" : https(data.optString("face", "")));
            out.put("mid", mid);
            out.put("level", level == null ? 0 : level.optInt("current_level", 0));
            out.put("vip", vip != null && vip.optInt("status", 0) == 1);
            String vipLabel = "";
            if (vip != null) {
                JSONObject labelObj = vip.optJSONObject("label");
                if (labelObj != null) {
                    vipLabel = labelObj.optString("text", "");
                }
                if (vipLabel.isEmpty()) {
                    vipLabel = vip.optString("label", "");
                }
                if (vipLabel.startsWith("{")) {
                    vipLabel = "";
                }
            }
            if (vipLabel.isEmpty() && data != null) {
                vipLabel = data.optString("vip_label", "");
            }
            out.put("vipLabel", vipLabel);
            out.put("coins", data == null ? 0 : data.optLong("money", 0L));
            out.put("sign", data == null ? "" : data.optString("sign", ""));
            if (mid > 0) {
                try {
                    JSONObject stat = fetch("https://api.bilibili.com/x/web-interface/nav/stat").optJSONObject("data");
                    if (stat == null) {
                        stat = fetch("https://api.bilibili.com/x/relation/stat?vmid=" + mid).optJSONObject("data");
                    }
                    out.put("follower", stat == null ? 0 : stat.optLong("follower", 0));
                    out.put("following", stat == null ? 0 : stat.optLong("following", 0));
                } catch (Throwable ignored) {}
                try {
                    JSONObject cardData = fetch("https://api.bilibili.com/x/web-interface/card?mid=" + mid + "&photo=false")
                        .optJSONObject("data");
                    JSONObject card = cardData == null ? null : cardData.optJSONObject("card");
                    String sign = card == null ? "" : card.optString("sign", "");
                    if (!sign.isEmpty() && !"-".equals(sign)) {
                        out.put("sign", sign);
                    }
                } catch (Throwable ignored) {}
            }
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    JSONObject favorites(int page) {
        return favorites(0L, page);
    }

    JSONObject favorites(long folderId, int page) {
        if (!cookies.loggedIn()) return needLogin("登录后查看收藏");
        JSONObject out = new JSONObject();
        try {
            long selectedId = folderId > 0 ? folderId : defaultFolderId();
            JSONArray items = new JSONArray();
            int pn = Math.max(1, page);
            if (selectedId > 0) {
                JSONObject json = fetch("https://api.bilibili.com/x/v3/fav/resource/list?media_id=" + selectedId
                    + "&pn=" + pn + "&ps=20&platform=web");
                JSONObject data = json.optJSONObject("data");
                JSONArray medias = data == null ? null : data.optJSONArray("medias");
                if (medias != null) {
                    for (int i = 0; i < medias.length(); i += 1) {
                        JSONObject media = medias.optJSONObject(i);
                        if (media != null) items.put(mediaVideo(media));
                    }
                }
                out.put("folderId", selectedId);
                out.put("folderTitle", data == null ? "" : data.optString("title", ""));
                out.put("count", data == null ? items.length() : data.optInt("info", items.length()));
                out.put("hasMore", medias != null && (data == null ? medias.length() >= 20 : data.optBoolean("has_more", medias.length() >= 20)));
            } else {
                out.put("folderId", 0);
                out.put("folderTitle", "");
                out.put("count", 0);
                out.put("hasMore", false);
            }
            out.put("ok", true);
            out.put("loggedIn", true);
            out.put("items", items);
            out.put("page", pn);
            out.put("title", "收藏夹");
            if (items.length() == 0) out.put("note", "收藏夹为空");
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    JSONObject favoriteFolderList() {
        if (!cookies.loggedIn()) return needLogin("登录后查看收藏夹");
        JSONObject out = new JSONObject();
        try {
            long mid = accountMid();
            if (mid <= 0) return needLogin("登录后查看收藏夹");
            JSONObject json = fetch("https://api.bilibili.com/x/v3/fav/folder/created/list-all?up_mid="
                + mid + "&type=2");
            int code = json.optInt("code", -1);
            if (code != 0) return apiFailure(code, json.optString("message", "收藏夹加载失败"));
            JSONObject data = json.optJSONObject("data");
            JSONArray list = data == null ? null : data.optJSONArray("list");
            JSONArray folders = new JSONArray();
            if (list != null) {
                for (int i = 0; i < list.length(); i += 1) {
                    JSONObject folder = list.optJSONObject(i);
                    if (folder == null) continue;
                    long id = folder.optLong("id", 0L);
                    if (id <= 0) continue;
                    JSONObject item = new JSONObject();
                    item.put("id", id);
                    item.put("title", folder.optString("title", "收藏夹"));
                    item.put("count", folder.optInt("media_count", 0));
                    folders.put(item);
                }
            }
            out.put("ok", true);
            out.put("folders", folders);
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    JSONObject history(int page, String cursor) {
        if (!cookies.loggedIn()) return needLogin("登录后查看历史");
        JSONObject out = new JSONObject();
        try {
            String url = "https://api.bilibili.com/x/web-interface/history/cursor?ps=20&type=archive";
            if (cursor != null && cursor.contains("|")) {
                String[] parts = cursor.split("\\|", -1);
                if (parts.length >= 2) {
                    url += "&max=" + URLEncoder.encode(parts[0], "UTF-8")
                        + "&view_at=" + URLEncoder.encode(parts[1], "UTF-8");
                }
            }
            JSONObject data = fetch(url).optJSONObject("data");
            JSONArray list = data == null ? null : data.optJSONArray("list");
            JSONArray items = new JSONArray();
            List<JSONObject> pendingRows = new ArrayList<>();
            if (list != null) {
                for (int i = 0; i < list.length(); i += 1) {
                    JSONObject item = list.optJSONObject(i);
                    if (item == null) continue;
                    JSONObject history = item.optJSONObject("history");
                    JSONObject row = new JSONObject();
                    int durationSec = item.optInt("duration", 0);
                    int progress = item.optInt("progress", 0);
                    String bvid = history == null ? item.optString("bvid", "") : history.optString("bvid", "");
                    long aid = history == null ? item.optLong("oid", 0) : history.optLong("oid", 0);
                    long cid = history == null ? 0 : history.optLong("cid", 0);
                    String owner = strip(item.optString("author_name", "UP 主"));
                    row.put("bvid", bvid);
                    row.put("aid", aid);
                    row.put("cid", cid);
                    row.put("title", strip(item.optString("title", "视频")));
                    row.put("pic", https(item.optString("cover", "")));
                    row.put("owner", owner);
                    row.put("mid", history == null ? 0 : history.optLong("mid", 0));
                    row.put("duration", duration(durationSec));
                    row.put("durationSec", durationSec);
                    row.put("progress", progress);
                    row.put("play", 0);
                    row.put("playText", "");
                    row.put("pubdate", 0L);
                    row.put("meta", owner + (durationSec > 0
                        ? " · 看到 " + duration(progress) + " / " + duration(durationSec)
                        : ""));
                    pendingRows.add(row);
                }
            }
            if (!pendingRows.isEmpty()) enrichHistoryMeta(pendingRows);
            for (int i = 0; i < pendingRows.size(); i += 1) {
                items.put(pendingRows.get(i));
            }
            String next = "";
            JSONObject cursorObj = data == null ? null : data.optJSONObject("cursor");
            if (cursorObj != null) {
                long max = cursorObj.optLong("max", 0);
                long viewAt = cursorObj.optLong("view_at", 0);
                if (max > 0) next = max + "|" + viewAt;
            }
            out.put("ok", true);
            out.put("loggedIn", true);
            out.put("items", items);
            out.put("page", Math.max(1, page));
            out.put("next", next);
            out.put("title", "历史");
            if (items.length() == 0) out.put("note", "暂无历史");
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    /** Fetch public play count + publish time for history rows (the cursor API omits both). */
    private void enrichHistoryMeta(List<JSONObject> rows) {
        if (rows == null || rows.isEmpty()) return;
        List<FutureTask<JSONObject>> tasks = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i += 1) {
            final JSONObject row = rows.get(i);
            final String bvid = row == null ? "" : row.optString("bvid", "").trim();
            if (bvid.isEmpty()) {
                tasks.add(null);
                continue;
            }
            JSONObject cached = historyMetaCache.get(bvid);
            if (cached != null) {
                applyHistoryMeta(row, cached);
                tasks.add(null);
                continue;
            }
            FutureTask<JSONObject> task = new FutureTask<>(new Callable<JSONObject>() {
                @Override // java.util.concurrent.Callable
                public JSONObject call() {
                    try {
                        JSONObject data = fetch("https://api.bilibili.com/x/web-interface/view?bvid="
                            + URLEncoder.encode(bvid, "UTF-8")).optJSONObject("data");
                        if (data == null) return null;
                        JSONObject stat = data.optJSONObject("stat");
                        long play = stat == null ? 0L : stat.optLong("view", 0L);
                        long pubdate = data.optLong("pubdate", 0L);
                        JSONObject meta = new JSONObject();
                        meta.put("play", play);
                        meta.put("pubdate", pubdate);
                        if (play > 0 || pubdate > 0) historyMetaCache.put(bvid, meta);
                        return meta;
                    } catch (Throwable ignored) {
                        return null;
                    }
                }
            });
            historyMetaPool.execute(task);
            tasks.add(task);
        }
        for (int i = 0; i < rows.size(); i += 1) {
            FutureTask<JSONObject> task = tasks.get(i);
            if (task == null) continue;
            try {
                JSONObject meta = task.get(4000L, TimeUnit.MILLISECONDS);
                if (meta != null) applyHistoryMeta(rows.get(i), meta);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void applyHistoryMeta(JSONObject row, JSONObject meta) {
        if (row == null || meta == null) return;
        try {
            long play = meta.optLong("play", 0L);
            long pubdate = meta.optLong("pubdate", 0L);
            if (play > 0) {
                row.put("play", play);
                row.put("playText", count(play));
            }
            if (pubdate > 0) row.put("pubdate", pubdate);
        } catch (Throwable ignored) {
        }
    }

    JSONObject watchLater(int page) {
        if (!cookies.loggedIn()) return needLogin("登录后查看稍后再看");
        JSONObject out = new JSONObject();
        try {
            JSONObject json = fetch("https://api.bilibili.com/x/v2/history/toview");
            int code = json.optInt("code", -1);
            if (code == -101) return needLogin("登录后查看稍后再看");
            if (code != 0) return apiFailure(code, json.optString("message", "稍后再看接口不可用"));
            JSONObject data = json.optJSONObject("data");
            JSONArray list = data == null ? null : data.optJSONArray("list");
            JSONArray items = new JSONArray();
            if (list != null) {
                for (int i = 0; i < list.length(); i += 1) {
                    JSONObject item = list.optJSONObject(i);
                    if (item == null) continue;
                    JSONObject owner = item.optJSONObject("owner");
                    JSONObject stats = item.optJSONObject("stat");
                    int durationSec = item.optInt("duration", 0);
                    int progress = item.optInt("progress", 0);
                    String ownerName = owner == null ? "UP 主" : strip(owner.optString("name", "UP 主"));
                    String meta = ownerName;
                    if (durationSec > 0) {
                        meta += progress > 0
                            ? " · 看到 " + duration(progress) + " / " + duration(durationSec)
                            : " · 时长 " + duration(durationSec);
                    }
                    JSONObject row = new JSONObject();
                    row.put("bvid", item.optString("bvid", ""));
                    row.put("aid", item.optLong("aid", 0));
                    row.put("cid", item.optLong("cid", 0));
                    row.put("mid", owner == null ? 0 : owner.optLong("mid", 0));
                    row.put("title", strip(item.optString("title", "视频")));
                    row.put("pic", https(item.optString("pic", "")));
                    row.put("owner", ownerName);
                    row.put("duration", duration(durationSec));
                    row.put("durationSec", durationSec);
                    row.put("progress", progress);
                    row.put("play", stats == null ? 0 : stats.optLong("view", 0));
                    row.put("playText", "");
                    row.put("pubdate", item.optLong("pubdate", item.optLong("ctime", 0L)));
                    row.put("meta", meta);
                    items.put(row);
                }
            }
            out.put("ok", true);
            out.put("loggedIn", true);
            out.put("items", items);
            out.put("page", Math.max(1, page));
            out.put("hasMore", false);
            out.put("title", "稍后");
            if (items.length() == 0) out.put("note", "暂无稍后再看");
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    JSONObject following(int page) {
        if (!cookies.loggedIn()) return needLogin("登录后查看关注动态");
        JSONObject out = new JSONObject();
        try {
            JSONObject json = fetch("https://api.bilibili.com/x/polymer/web-dynamic/v1/feed/all?type=video&page="
                + Math.max(1, page) + "&features=itemOpusStyle");
            int code = json.optInt("code", -1);
            if (code == -101) return needLogin("登录后查看关注动态");
            if (code != 0) return apiFailure(code, json.optString("message", "关注接口不可用"));
            JSONObject data = json.optJSONObject("data");
            JSONArray list = data == null ? null : data.optJSONArray("items");
            JSONArray items = new JSONArray();
            if (list != null) {
                for (int i = 0; i < list.length(); i += 1) {
                    JSONObject item = list.optJSONObject(i);
                    if (item == null) continue;
                    JSONObject modules = item.optJSONObject("modules");
                    JSONObject dynamic = modules == null ? null : modules.optJSONObject("module_dynamic");
                    JSONObject major = dynamic == null ? null : dynamic.optJSONObject("major");
                    JSONObject archive = major == null ? null : major.optJSONObject("archive");
                    if (archive != null) items.put(dynamicVideo(item, archive));
                }
            }
            out.put("ok", true);
            out.put("loggedIn", true);
            out.put("items", items);
            out.put("page", Math.max(1, page));
            out.put("hasMore", list != null && list.length() >= 20);
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    void prefetchPlay(VideoItem item, int qn) {
        try {
            api.prefetchPlayQuality(item, qn);
        } catch (Throwable ignored) {
        }
    }

    void prefetchDynamic() {
        if (!cookies.loggedIn() || !dynamicPrefetching.compareAndSet(false, true)) {
            return;
        }
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    dynamicFeed("", "", false);
                } finally {
                    dynamicPrefetching.set(false);
                }
            }
        }, "biibiagent-dynamic-prefetch");
        thread.setDaemon(true);
        thread.start();
    }

    void clearDynamicCache() {
        dynamicCache.clear();
    }

    JSONObject dynamicFeed(String offset, String filter) {
        return dynamicFeed(offset, filter, false);
    }

    JSONObject dynamicFeed(String offset, String filter, boolean force) {
        String key = "d:" + (offset == null ? "" : offset) + ":" + (filter == null ? "" : filter);
        if (!force) {
            JSONObject cached = dynamicCache.get(key);
            if (cached != null) {
                return cached;
            }
        }
        Object flight;
        synchronized (dynamicFlights) {
            flight = dynamicFlights.get(key);
            if (flight == null) {
                flight = new Object();
                dynamicFlights.put(key, flight);
            }
        }
        synchronized (flight) {
            try {
                if (!force) {
                    JSONObject cached = dynamicCache.get(key);
                    if (cached != null) {
                        return cached;
                    }
                }
                JSONObject out = dynamicFeedNetwork(offset, filter);
                if (out != null && out.optBoolean("ok", false)) {
                    dynamicCache.put(key, out);
                }
                return out;
            } finally {
                synchronized (dynamicFlights) {
                    if (dynamicFlights.get(key) == flight) {
                        dynamicFlights.remove(key);
                    }
                }
            }
        }
    }

    JSONObject reportHistory(long aid, long cid, int progressSec) {
        return reportHistory(aid, cid, progressSec, 0L, null, null, null);
    }

    JSONObject reportHistory(long aid, long cid, int progressSec, long durationSec,
                             String bvid, String trackId, String fromSpmid) {
        if (!canWrite()) {
            return needLogin("请先登录");
        }
        if (aid <= 0 || cid <= 0) {
            return apiFailure(-1, "缺少视频信息");
        }
        try {
            if (trackId != null && !trackId.isEmpty() && bvid != null && !bvid.isEmpty()) {
                String spmidFrom = fromSpmid == null || fromSpmid.isEmpty()
                    ? "tm.recommend.0.0" : fromSpmid;
                JSONObject json = post("https://api.bilibili.com/x/click-interface/web/heartbeat",
                    form("aid", String.valueOf(aid),
                        "bvid", bvid,
                        "cid", String.valueOf(cid),
                        "played_time", String.valueOf(Math.max(0, progressSec)),
                        "video_duration", String.valueOf(Math.max(0, durationSec)),
                        "type", "3",
                        "play_type", "0",
                        "track_id", trackId,
                        "from_spmid", spmidFrom,
                        "spmid", "333.788.0.0",
                        "csrf", csrf()));
                return writeResult(json, "reported", true);
            }
            JSONObject json = post("https://api.bilibili.com/x/v2/history/report",
                form("aid", String.valueOf(aid),
                    "cid", String.valueOf(cid),
                    "progress", String.valueOf(Math.max(0, progressSec)),
                    "platform", "android",
                    "csrf", csrf()));
            return writeResult(json, "reported", true);
        } catch (Throwable error) {
            return error(error);
        }
    }

    /** Reports "not interested" to the official Web recommendation feedback endpoint. */
    JSONObject dislikeRecommendation(VideoItem item, int reasonId) {
        if (item == null || item.aid <= 0) {
            return apiFailure(-1, "缺少视频信息");
        }
        if (!canWrite()) {
            return needLogin("请先登录");
        }
        try {
            String track = item.trackId == null ? "" : item.trackId;
            if (track.length() > 2048) track = track.substring(0, 2048);
            JSONObject json = post("https://api.bilibili.com/x/web-interface/feedback/dislike",
                form("app_id", "100",
                    "platform", "5",
                    "from_spmid", "",
                    "spmid", "333.1007.0.0",
                    "goto", "av",
                    "id", String.valueOf(item.aid),
                    "mid", String.valueOf(Math.max(0L, item.mid)),
                    "track_id", track,
                    "feedback_page", "1",
                    "reason_id", String.valueOf(reasonId),
                    "csrf", csrf()));
            return writeResult(json, "reported", true);
        } catch (Throwable error) {
            return error(error);
        }
    }

    JSONObject dynamicFeedNetwork(String offset, String filter) {
        if (!cookies.loggedIn()) return needLogin("登录后查看动态");
        JSONObject out = new JSONObject();
        try {
            StringBuilder url = new StringBuilder(
                "https://api.bilibili.com/x/polymer/web-dynamic/v1/feed/all?type=all&features=itemOpusStyle");
            if (offset != null && !offset.isEmpty()) {
                url.append("&offset=")
                    .append(URLEncoder.encode(offset, "UTF-8"));
            }
            JSONObject json = fetch(url.toString());
            int code = json.optInt("code", -1);
            if (code == -101) return needLogin("登录后查看动态");
            if (code != 0) return apiFailure(code, json.optString("message", "动态接口不可用"));
            JSONObject data = json.optJSONObject("data");
            JSONArray list = data == null ? null : data.optJSONArray("items");
            JSONArray items = new JSONArray();
            if (list != null) {
                for (int i = 0; i < list.length(); i += 1) {
                    JSONObject item = list.optJSONObject(i);
                    if (item == null) continue;
                    JSONObject row = dynamicRow(item);
                    if (row == null) continue;
                    String kind = row.optString("kind", "");
                    if ("video".equals(filter) && !"video".equals(kind)) continue;
                    if ("image".equals(filter) && "video".equals(kind)) continue;
                    items.put(row);
                }
            }
            out.put("ok", true);
            out.put("loggedIn", true);
            out.put("items", items);
            String nextOffset = data == null ? "" : data.optString("offset", "");
            out.put("offset", nextOffset);
            out.put("hasMore", data != null
                && data.optBoolean("has_more", !nextOffset.isEmpty()));
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    JSONObject messages(int page, String filter) {
        if (!cookies.loggedIn()) return needLogin("登录后查看消息");
        JSONObject out = new JSONObject();
        try {
            String kind = "reply";
            if ("at".equals(filter)) kind = "at";
            else if ("like".equals(filter)) kind = "like";
            JSONObject json = fetch("https://api.bilibili.com/x/msgfeed/" + kind
                + "?pn=" + Math.max(1, page) + "&ps=20");
            int code = json.optInt("code", -1);
            if (code == -101) return needLogin("登录后查看消息");
            if (code != 0) return apiFailure(code, json.optString("message", "消息接口不可用"));
            JSONObject data = json.optJSONObject("data");
            JSONArray list = data == null ? null : data.optJSONArray("items");
            JSONArray items = new JSONArray();
            if (list != null) {
                for (int i = 0; i < list.length(); i += 1) {
                    JSONObject item = list.optJSONObject(i);
                    if (item == null) continue;
                    JSONObject user = item.optJSONObject("user");
                    if (user == null) {
                        JSONArray users = item.optJSONArray("users");
                        if (users != null && users.length() > 0) user = users.optJSONObject(0);
                    }
                    JSONObject source = item.optJSONObject("item");
                    String text = "";
                    if (source != null) {
                        text = source.optString("source_content", "");
                        if (text.isEmpty()) text = source.optString("target_reply_content", "");
                        if (text.isEmpty()) text = source.optString("title", "");
                    }
                    if ("like".equals(kind)) {
                        int count = item.optInt("count", 0);
                        String name = user == null ? "有人" : user.optString("uname", "有人");
                        text = name + (count > 1 ? " 等 " + count + " 人" : "") + " 赞了你的评论";
                    }
                    JSONObject row = new JSONObject();
                    row.put("user", user == null ? "用户" : user.optString("uname", "用户"));
                    row.put("avatar", https(user == null ? "" : user.optString("avatar", "")));
                    row.put("mid", user == null ? 0 : user.optLong("mid", 0));
                    row.put("text", strip(text));
                    row.put("kind", kind);
                    row.put("unread", item.optInt("is_read", 1) == 0);
                    long time = item.optLong("reply_time",
                        item.optLong("at_time", item.optLong("like_time", 0)));
                    row.put("time", time);
                    items.put(row);
                }
            }
            out.put("ok", true);
            out.put("loggedIn", true);
            out.put("items", items);
            out.put("page", Math.max(1, page));
            out.put("kind", kind);
            out.put("hasMore", list != null && list.length() >= 20);
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    JSONObject msgUnread() {
        if (!cookies.loggedIn()) return needLogin("登录后查看消息");
        JSONObject out = new JSONObject();
        try {
            JSONObject json = fetch("https://api.bilibili.com/x/msgfeed/unread");
            int code = json.optInt("code", -1);
            if (code == -101) return needLogin("登录后查看消息");
            if (code != 0) return apiFailure(code, json.optString("message", "消息未读加载失败"));
            JSONObject data = json.optJSONObject("data");
            long reply = data == null ? 0 : Math.max(0, data.optLong("reply", 0));
            long at = data == null ? 0 : Math.max(0, data.optLong("at", 0));
            long like = data == null ? 0 : Math.max(0, data.optLong("like", 0));
            long chat = data == null ? 0 : Math.max(0, data.optLong("chat", 0));
            long total = reply + at + like + chat;
            if (data != null) {
                total += Math.max(0, data.optLong("recv_reply", 0))
                    + Math.max(0, data.optLong("recv_at", 0))
                    + Math.max(0, data.optLong("recv_like", 0))
                    + Math.max(0, data.optLong("sys_msg", 0))
                    + Math.max(0, data.optLong("up", 0));
            }
            out.put("ok", true);
            out.put("total", total);
            out.put("reply", reply);
            out.put("at", at);
            out.put("like", like);
            out.put("chat", chat);
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    JSONObject msgFeed(String kind, long cursorId, long cursorTime) {
        if (!cookies.loggedIn()) return needLogin("登录后查看消息");
        String feedKind = "at".equals(kind) ? "at" : ("like".equals(kind) ? "like" : "reply");
        JSONObject out = new JSONObject();
        try {
            StringBuilder url = new StringBuilder("https://api.bilibili.com/x/msgfeed/")
                .append(feedKind)
                .append("?platform=web&build=0&mobi_app=web");
            if (cursorId > 0) {
                url.append("&id=").append(cursorId)
                    .append("&").append(feedKind).append("_time=").append(cursorTime);
            }
            JSONObject json = fetch(url.toString());
            int code = json.optInt("code", -1);
            if (code == -101) return needLogin("登录后查看消息");
            if (code != 0) return apiFailure(code, json.optString("message", "消息加载失败"));
            JSONObject data = json.optJSONObject("data");
            JSONArray rawItems = null;
            JSONObject cursor = null;
            if ("like".equals(feedKind)) {
                JSONObject total = data == null ? null : data.optJSONObject("total");
                rawItems = total == null ? null : total.optJSONArray("items");
                cursor = total == null ? null : total.optJSONObject("cursor");
                if (rawItems == null || rawItems.length() == 0) {
                    JSONObject latest = data == null ? null : data.optJSONObject("latest");
                    rawItems = latest == null ? null : latest.optJSONArray("items");
                    cursor = data == null ? null : data.optJSONObject("cursor");
                }
                if (cursor == null && data != null) cursor = data.optJSONObject("cursor");
            } else {
                rawItems = data == null ? null : data.optJSONArray("items");
                cursor = data == null ? null : data.optJSONObject("cursor");
            }
            JSONArray items = new JSONArray();
            long lastId = 0L;
            long lastTime = 0L;
            boolean end = cursor == null || rawItems == null || rawItems.length() == 0;
            if (rawItems != null) {
                for (int i = 0; i < rawItems.length(); i += 1) {
                    JSONObject raw = rawItems.optJSONObject(i);
                    if (raw == null) continue;
                    JSONObject user = raw.optJSONObject("user");
                    JSONArray users = raw.optJSONArray("users");
                    if (user == null && users != null && users.length() > 0) user = users.optJSONObject(0);
                    JSONObject source = raw.optJSONObject("item");
                    String nickname = user == null ? "Bilibili"
                        : user.optString("nickname", user.optString("uname", "Bilibili"));
                    String avatar = user == null ? "" : https(user.optString("avatar", ""));
                    String title = "";
                    String detail = "";
                    if (source != null) {
                        title = source.optString("title", "");
                        if (title.isEmpty()) title = source.optString("source_content", "");
                        if (title.isEmpty()) title = source.optString("name", "");
                        detail = source.optString("desc", "");
                        if (detail.isEmpty()) detail = source.optString("target_reply_content", "");
                        if (detail.isEmpty()) detail = source.optString("source_content", "");
                        if (detail.isEmpty()) detail = source.optString("title", "");
                        if (detail.isEmpty()) detail = source.optString("message", "");
                    }
                    long time = "reply".equals(feedKind)
                        ? raw.optLong("reply_time", 0L)
                        : ("at".equals(feedKind) ? raw.optLong("at_time", 0L) : raw.optLong("like_time", 0L));
                    if (time <= 0) {
                        time = raw.optLong("reply_time",
                            raw.optLong("at_time", raw.optLong("like_time", 0L)));
                    }
                    long id = raw.optLong("id", 0L);
                    if (cursor != null && cursor.optLong("id", 0L) == id) {
                        lastId = cursor.optLong("id", 0L);
                        lastTime = cursor.optLong("time", time);
                    }
                    JSONObject row = new JSONObject();
                    row.put("id", id);
                    row.put("nickname", strip(nickname));
                    row.put("avatar", avatar);
                    row.put("title", strip(title));
                    row.put("detail", strip(detail));
                    row.put("time", time);
                    row.put("count", raw.optLong("counts", raw.optLong("count", 0L)));
                    row.put("unread", !jsonFlag(raw, "is_read", true));
                    items.put(row);
                    if (id > 0) lastId = id;
                    if (time > 0) lastTime = time;
                }
            }
            if (cursor != null) {
                lastId = cursor.optLong("id", lastId);
                lastTime = cursor.optLong("time", lastTime);
                if (jsonFlag(cursor, "is_end", false)) end = true;
            }
            if (lastId <= 0) end = true;
            out.put("ok", true);
            out.put("items", items);
            out.put("cursorId", lastId);
            out.put("cursorTime", lastTime);
            out.put("end", end);
            out.put("hasMore", !end);
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    JSONObject dmSessions() {
        if (!cookies.loggedIn()) return needLogin("登录后查看私信");
        JSONObject out = new JSONObject();
        try {
            String url = "https://api.vc.bilibili.com/session_svr/v1/session_svr/get_sessions"
                + "?session_type=1&group_fold=1&unfollow_fold=0&sort_rule=2&build=0&mobi_app=web";
            JSONObject json = fetch(url);
            int code = json.optInt("code", -1);
            if (code == -101) return needLogin("登录后查看私信");
            if (code != 0) return apiFailure(code, json.optString("message", "私信会话加载失败"));
            JSONObject data = json.optJSONObject("data");
            JSONArray list = data == null ? null : data.optJSONArray("session_list");
            List<JSONObject> rows = new ArrayList<>();
            List<Long> missing = new ArrayList<>();
            if (list != null) {
                for (int i = 0; i < list.length(); i += 1) {
                    JSONObject raw = list.optJSONObject(i);
                    if (raw == null) continue;
                    long talker = raw.optLong("talker_id", 0L);
                    if (talker <= 0) continue;
                    JSONObject last = raw.optJSONObject("last_msg");
                    String preview = "";
                    if (last != null) {
                        int lastType = last.optInt("msg_type", 0);
                        if (lastType == 2 || lastType == 6 || lastType == 13) {
                            preview = "[图片]";
                        } else {
                            preview = dmContentText(last.optString("content", ""));
                        }
                    }
                    JSONObject account = raw.optJSONObject("account_info");
                    String name = account == null ? "" : strip(account.optString("name", ""));
                    String face = account == null ? "" : account.optString("pic_url", account.optString("face", ""));
                    long stamp = raw.optLong("at_time", 0L);
                    if (stamp <= 0) stamp = raw.optLong("session_ts", 0L);
                    if (stamp <= 0) stamp = raw.optLong("ack_ts", 0L);
                    JSONObject row = new JSONObject();
                    row.put("talkerId", talker);
                    row.put("atTime", dmTimestamp(stamp));
                    row.put("unread", Math.max(0, raw.optLong("unread_count", 0L)));
                    row.put("preview", preview);
                    row.put("name", name);
                    row.put("face", https(face));
                    rows.add(row);
                    if (name.isEmpty()) missing.add(talker);
                }
            }
            if (!missing.isEmpty()) {
                final JSONObject[] cards = new JSONObject[missing.size()];
                CountDownLatch latch = new CountDownLatch(missing.size());
                for (int i = 0; i < missing.size(); i += 1) {
                    final int index = i;
                    final long mid = missing.get(i);
                    dmPool.execute(new Runnable() {
                        @Override // java.lang.Runnable
                        public void run() {
                            try {
                                cards[index] = dmCard(mid);
                            } finally {
                                latch.countDown();
                            }
                        }
                    });
                }
                try {
                    latch.await(4, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                for (int i = 0; i < rows.size(); i += 1) {
                    long talker = rows.get(i).optLong("talkerId", 0L);
                    int index = missing.indexOf(talker);
                    JSONObject card = index < 0 ? null : cards[index];
                    if (card != null) {
                        rows.get(i).put("name", card.optString("name", ""));
                        rows.get(i).put("face", card.optString("face", ""));
                    }
                }
            }
            JSONArray items = new JSONArray();
            for (JSONObject row : rows) items.put(row);
            out.put("ok", true);
            out.put("items", items);
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    JSONObject dmMessages(long talker, long endSeqno) {
        if (!cookies.loggedIn()) return needLogin("登录后查看私信");
        if (talker <= 0) return apiFailure(-1, "私信会话无效");
        JSONObject out = new JSONObject();
        try {
            StringBuilder url = new StringBuilder("https://api.vc.bilibili.com/svr_sync/v1/svr_sync/fetch_session_msgs")
                .append("?talker_id=").append(talker)
                .append("&session_type=1&size=20&mobi_app=web&build=0");
            if (endSeqno > 0) {
                url.append("&end_seqno=").append(endSeqno);
            } else {
                url.append("&begin_seqno=");
            }
            JSONObject json = fetch(url.toString());
            int code = json.optInt("code", -1);
            if (code == -101) return needLogin("登录后查看私信");
            if (code != 0) return apiFailure(code, json.optString("message", "私信内容加载失败"));
            JSONObject data = json.optJSONObject("data");
            JSONArray rawRows = data == null ? null : data.optJSONArray("messages");
            List<JSONObject> rows = new ArrayList<>();
            JSONObject emotes = dmEmotes(data == null ? null : data.optJSONArray("e_infos"));
            if (rawRows != null) {
                for (int i = 0; i < rawRows.length(); i += 1) {
                    JSONObject raw = rawRows.optJSONObject(i);
                    if (raw == null) continue;
                    String content = raw.optString("content", "");
                    int type = raw.optInt("msg_type", 1);
                    int status = raw.optInt("msg_status", 0);
                    mergeDmEmotes(emotes, dmEmotes(raw.optJSONArray("e_infos")));
                    mergeDmEmotes(emotes, dmContentEmotes(content));
                    JSONObject row = new JSONObject();
                    row.put("senderUid", raw.optLong("sender_uid", 0L));
                    row.put("text", dmContentText(content));
                    row.put("timestamp", raw.optLong("timestamp", 0L));
                    row.put("seqno", raw.optLong("msg_seqno", 0L));
                    row.put("msgType", type);
                    row.put("msgStatus", status);
                    row.put("image", dmImageUrl(content, type, status));
                    rows.add(row);
                }
            }
            Collections.sort(rows, new Comparator<JSONObject>() {
                @Override // java.util.Comparator
                public int compare(JSONObject a, JSONObject b) {
                    int seq = Long.compare(a.optLong("seqno", 0L), b.optLong("seqno", 0L));
                    return seq != 0 ? seq : Long.compare(a.optLong("timestamp", 0L), b.optLong("timestamp", 0L));
                }
            });
            JSONArray items = new JSONArray();
            for (JSONObject row : rows) items.put(row);
            out.put("ok", true);
            out.put("items", items);
            out.put("emotes", emotes);
            out.put("hasMore", data != null && jsonFlag(data, "has_more", false));
            out.put("minSeqno", data == null ? 0L : data.optLong("min_seqno", 0L));
            out.put("maxSeqno", data == null ? 0L : data.optLong("max_seqno", 0L));
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    JSONObject dmSend(long talker, String text) {
        if (!cookies.loggedIn()) return needLogin("登录后查看私信");
        String content = text == null ? "" : text.trim();
        if (content.isEmpty()) return apiFailure(-1, "私信内容不能为空");
        if (talker <= 0) return apiFailure(-1, "私信会话无效");
        try {
            long sender = accountMid();
            if (sender <= 0) return needLogin("登录后查看私信");
            String csrf = csrf();
            if (csrf.isEmpty()) return needLogin("登录后查看私信");
            long timestamp = System.currentTimeMillis() / 1000L;
            String body = form(
                "msg[sender_uid]", String.valueOf(sender),
                "msg[receiver_id]", String.valueOf(talker),
                "msg[receiver_type]", "1",
                "msg[msg_type]", "1",
                "msg[msg_status]", "0",
                "msg[dev_id]", DM_DEVICE_ID,
                "msg[timestamp]", String.valueOf(timestamp),
                "msg[content]", new JSONObject().put("content", content).toString(),
                "msg[new_face_version]", "1",
                "from_firework", "0",
                "build", "0",
                "mobi_app", "web",
                "csrf", csrf,
                "csrf_token", csrf
            );
            Map<String, String> params = new HashMap<>();
            params.put("w_sender_uid", String.valueOf(sender));
            params.put("w_receiver_id", String.valueOf(talker));
            params.put("w_dev_id", DM_DEVICE_ID);
            String query = "";
            String key = wbiKey();
            if (!key.isEmpty()) query = wbiSign(params, key);
            String url = "https://api.vc.bilibili.com/web_im/v1/web_im/send_msg";
            if (!query.isEmpty()) url = url + "?" + query;
            Map<String, String> headers = new HashMap<>();
            headers.put("Origin", "https://message.bilibili.com");
            headers.put("Referer", "https://message.bilibili.com/");
            JSONObject json = new JSONObject(cookies.request(url, headers, "POST", body));
            int code = json.optInt("code", -1);
            if (code != 0) return apiFailure(code, json.optString("message", "发送私信失败"));
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("code", code);
            return out;
        } catch (Throwable error) {
            return error(error);
        }
    }

    private JSONObject dmCard(long mid) {
        JSONObject cached = this.dmCardCache.get(mid);
        if (cached != null) return cached;
        try {
            Map<String, String> headers = new HashMap<>();
            headers.put("Referer", "https://space.bilibili.com/" + mid);
            JSONObject json = fetch("https://api.bilibili.com/x/web-interface/card?mid=" + mid + "&photo=true", headers);
            JSONObject data = json.optJSONObject("data");
            JSONObject card = data == null ? null : data.optJSONObject("card");
            if (card != null) {
                JSONObject out = new JSONObject();
                out.put("name", strip(card.optString("name", "")));
                out.put("face", https(card.optString("face", "")));
                this.dmCardCache.put(mid, out);
                return out;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static long dmTimestamp(long value) {
        if (value > 100000000000000L) return value / 1000000L;
        if (value > 100000000000L) return value / 1000L;
        return value;
    }

    private static JSONObject dmEmotes(JSONArray infos) {
        JSONObject out = new JSONObject();
        if (infos == null) return out;
        for (int i = 0; i < infos.length(); i += 1) {
            JSONObject info = infos.optJSONObject(i);
            if (info == null) continue;
            String text = info.optString("text", "").trim();
            String url = info.optString("url", "");
            if (url.isEmpty()) url = info.optString("uri", "");
            if (url.isEmpty()) url = info.optString("gif_url", "");
            if (url.isEmpty()) url = info.optString("webp_url", "");
            if (!text.isEmpty() && !url.isEmpty()) {
                try {
                    out.put(text, https(url));
                } catch (Throwable ignored) {
                }
            }
        }
        return out;
    }

    private static void mergeDmEmotes(JSONObject target, JSONObject source) {
        if (target == null || source == null) return;
        Iterator<String> keys = source.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            String url = source.optString(key, "");
            if (key.isEmpty() || url.isEmpty() || target.has(key)) continue;
            try {
                target.put(key, url);
            } catch (Throwable ignored) {
            }
        }
    }

    private static JSONObject dmContentJson(String raw) {
        if (raw == null) return null;
        String text = raw.trim();
        if (text.isEmpty()) return null;
        if (text.startsWith("\"")) {
            try {
                String unwrapped = new JSONArray("[" + text + "]").optString(0, text).trim();
                if (!unwrapped.isEmpty() && !unwrapped.equals(text)) text = unwrapped;
            } catch (Throwable ignored) {
            }
        }
        if (!text.startsWith("{")) return null;
        try {
            return new JSONObject(text);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static JSONObject dmContentEmotes(String raw) {
        JSONObject out = new JSONObject();
        JSONObject object = dmContentJson(raw);
        if (object == null) return out;
        JSONObject emoteMap = object.optJSONObject("emote");
        if (emoteMap != null) {
            Iterator<String> keys = emoteMap.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                JSONObject emote = emoteMap.optJSONObject(key);
                if (emote == null) continue;
                String url = emote.optString("gif_url", "");
                if (url.isEmpty()) url = emote.optString("url", "");
                if (url.isEmpty()) url = emote.optString("webp_url", "");
                if (!key.isEmpty() && !url.isEmpty()) {
                    try {
                        out.put(key, https(url));
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        JSONArray emoteArr = object.optJSONArray("emote");
        if (emoteArr != null) {
            for (int i = 0; i < emoteArr.length(); i += 1) {
                JSONObject emote = emoteArr.optJSONObject(i);
                if (emote == null) continue;
                String key = emote.optString("text", "").trim();
                String url = emote.optString("url", "");
                if (url.isEmpty()) url = emote.optString("uri", "");
                if (url.isEmpty()) url = emote.optString("gif_url", "");
                if (url.isEmpty()) url = emote.optString("webp_url", "");
                if (!key.isEmpty() && !url.isEmpty()) {
                    try {
                        out.put(key, https(url));
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        return out;
    }

    private static String dmContentText(String raw) {
        if (raw == null) return "";
        String text = raw.trim();
        if (text.isEmpty()) return "";
        if (text.startsWith("\"")) {
            try {
                String unwrapped = new JSONArray("[" + text + "]").optString(0, "");
                if (!unwrapped.isEmpty() && !unwrapped.equals(text)) {
                    return dmContentText(unwrapped);
                }
            } catch (Throwable ignored) {
            }
            return raw;
        }
        if (text.startsWith("[")) {
            try {
                JSONArray array = new JSONArray(text);
                StringBuilder builder = new StringBuilder();
                for (int i = 0; i < array.length(); i += 1) {
                    Object value = array.opt(i);
                    String part;
                    if (value instanceof JSONObject) {
                        JSONObject object = (JSONObject) value;
                        part = object.optString("text", object.optString("content", object.optString("title", "")));
                    } else {
                        part = String.valueOf(value);
                    }
                    if (!part.isEmpty()) {
                        if (builder.length() > 0) builder.append('\n');
                        builder.append(part);
                    }
                }
                return builder.length() == 0 ? raw : builder.toString();
            } catch (Throwable ignored) {
                return raw;
            }
        }
        if (text.startsWith("{")) {
            try {
                JSONObject object = new JSONObject(text);
                String part = object.optString("text", "");
                if (part.isEmpty()) part = object.optString("content", "");
                if (part.isEmpty()) part = object.optString("title", "");
                if (part.isEmpty()) part = object.optString("main_title", "");
                if (part.isEmpty()) part = object.optString("reply_content", "");
                if (part.isEmpty()) part = object.optString("summary", "");
                if (part.isEmpty()) part = object.optString("desc", "");
                return part.isEmpty() ? raw : part;
            } catch (Throwable ignored) {
                return raw;
            }
        }
        return raw;
    }

    private static String dmImageUrl(String raw, int type, int status) {
        if (status == 1 || status == 2 || status == 50) return "";
        if (type != 2 && type != 6 && type != 13) return "";
        String trimmed = raw == null ? "" : raw.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return https(trimmed);
        }
        JSONObject object = dmContentJson(raw);
        if (object == null) return "";
        String url = object.optString("url", "");
        if (url.isEmpty()) url = object.optString("pic_url", "");
        if (url.isEmpty()) url = object.optString("image_url", "");
        if (url.isEmpty()) url = object.optString("cover", "");
        if (url.isEmpty()) {
            JSONObject nested = object.optJSONObject("content");
            if (nested != null) {
                url = nested.optString("url", nested.optString("pic_url", ""));
            }
        }
        if (url.isEmpty()) {
            JSONObject nested = dmContentJson(object.optString("content", ""));
            if (nested != null) {
                url = nested.optString("url", nested.optString("pic_url", ""));
            }
        }
        return url.isEmpty() ? "" : https(url);
    }

    private static boolean jsonFlag(JSONObject object, String key, boolean fallback) {
        if (object == null || !object.has(key)) return fallback;
        Object value = object.opt(key);
        if (value instanceof Boolean) return ((Boolean) value).booleanValue();
        if (value instanceof Number) return ((Number) value).intValue() != 0;
        String text = String.valueOf(value);
        return "1".equals(text) || "true".equalsIgnoreCase(text);
    }

    JSONObject comments(long aid, int page, int sort) {
        return comments(aid, page, sort, 1);
    }

    JSONObject comments(long aid, int page, int sort, int commentType) {
        JSONObject out = new JSONObject();
        try {
            int order = sort == 0 ? 0 : 1;
            String raw = cookies.request("https://api.bilibili.com/x/v2/reply?type=" + commentType
                + "&oid=" + aid
                + "&pn=" + Math.max(1, page) + "&sort=" + order, null, null);
            JSONObject data = new JSONObject(raw).optJSONObject("data");
            JSONArray replies = data == null ? null : data.optJSONArray("replies");
            JSONArray items = new JSONArray();
            if (replies != null) {
                for (int i = 0; i < replies.length(); i += 1) {
                    JSONObject reply = replies.optJSONObject(i);
                    if (reply != null) items.put(replyRow(reply));
                }
            }
            out.put("ok", true);
            out.put("items", items);
            JSONObject pageInfo = data == null ? null : data.optJSONObject("page");
            out.put("count", pageInfo == null ? items.length() : pageInfo.optInt("count", items.length()));
            out.put("page", Math.max(1, page));
            out.put("hasMore", replies != null && replies.length() >= 20);
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    JSONObject commentsReplies(long aid, long root, int page) {
        return commentsReplies(aid, root, page, 1);
    }

    JSONObject commentsReplies(long aid, long root, int page, int commentType) {
        JSONObject out = new JSONObject();
        try {
            JSONObject json = fetch("https://api.bilibili.com/x/v2/reply/reply?type="
                + commentType + "&oid=" + aid
                + "&root=" + root + "&pn=" + Math.max(1, page) + "&ps=20");
            int code = json.optInt("code", -1);
            if (code != 0) return apiFailure(code, json.optString("message", "回复加载失败"));
            JSONObject data = json.optJSONObject("data");
            JSONArray replies = data == null ? null : data.optJSONArray("replies");
            JSONArray items = new JSONArray();
            if (replies != null) {
                for (int i = 0; i < replies.length(); i += 1) {
                    JSONObject reply = replies.optJSONObject(i);
                    if (reply != null) items.put(replyRow(reply));
                }
            }
            JSONObject pageInfo = data == null ? null : data.optJSONObject("page");
            out.put("ok", true);
            out.put("items", items);
            out.put("count", pageInfo == null ? items.length() : pageInfo.optInt("count", items.length()));
            out.put("page", Math.max(1, page));
            out.put("hasMore", replies != null && replies.length() >= 20);
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    private static double pictureRatio(JSONObject picture) {
        double width = picture.optDouble("img_width", 0);
        double height = picture.optDouble("img_height", 0);
        if (width <= 0 || height <= 0) {
            width = picture.optDouble("width", 0);
            height = picture.optDouble("height", 0);
        }
        if (width <= 0 || height <= 0) return 4.0 / 3.0;
        return Math.max(0.2, Math.min(5.0, width / height));
    }

    private JSONObject replyRow(JSONObject reply) {
        JSONObject row = new JSONObject();
        try {
            JSONObject member = reply.optJSONObject("member");
            JSONObject content = reply.optJSONObject("content");
            JSONObject control = reply.optJSONObject("reply_control");
            String location = control == null ? "" : control.optString("location", "");
            if (location.isEmpty() && member != null) {
                location = member.optString("location", "");
            }
            row.put("rpid", reply.optLong("rpid", 0));
            row.put("root", reply.optLong("root", 0));
            row.put("parent", reply.optLong("parent", 0));
            row.put("rcount", reply.optInt("rcount", 0));
            row.put("user", member == null ? "用户" : member.optString("uname", "用户"));
            row.put("avatar", member == null ? "" : https(member.optString("avatar", "")));
            row.put("message", content == null ? "" : content.optString("message", ""));
            JSONObject emotes = new JSONObject();
            JSONObject emoteMap = content == null ? null : content.optJSONObject("emote");
            if (emoteMap != null) {
                Iterator<String> emoteKeys = emoteMap.keys();
                while (emoteKeys.hasNext()) {
                    String key = emoteKeys.next();
                    JSONObject emote = emoteMap.optJSONObject(key);
                    String url = emote == null ? "" : emote.optString("gif_url", "");
                    if (url.isEmpty() && emote != null) {
                        url = emote.optString("url", "");
                    }
                    if (url.isEmpty() && emote != null) {
                        url = emote.optString("webp_url", "");
                    }
                    if (!key.isEmpty() && !url.isEmpty()) {
                        emotes.put(key, https(url));
                    }
                }
            }
            row.put("emotes", emotes);
            row.put("like", reply.optInt("like", 0));
            row.put("time", reply.optLong("ctime", 0));
            row.put("location", location);
            JSONArray pictures = new JSONArray();
            JSONArray ratios = new JSONArray();
            if (content != null) {
                JSONArray rows = content.optJSONArray("pictures");
                if (rows != null) {
                    for (int i = 0; i < rows.length(); i += 1) {
                        JSONObject picture = rows.optJSONObject(i);
                        if (picture == null) continue;
                        String raw = picture.optString("img_src", "");
                        if (raw.isEmpty()) raw = picture.optString("img_url", "");
                        if (raw.isEmpty()) raw = picture.optString("url", "");
                        if (!raw.isEmpty()) {
                            pictures.put(https(raw));
                            ratios.put(pictureRatio(picture));
                        }
                    }
                }
                JSONObject single = content.optJSONObject("picture");
                if (single != null) {
                    String raw = single.optString("img_src", "");
                    if (raw.isEmpty()) raw = single.optString("img_url", "");
                    if (!raw.isEmpty()) {
                        pictures.put(https(raw));
                        ratios.put(pictureRatio(single));
                    }
                }
            }
            row.put("images", pictures);
            row.put("imageRatios", ratios);
        } catch (Throwable ignored) {}
        return row;
    }

    /** Follow state for an arbitrary UP, used by the owner deck. */
    JSONObject relation(long mid) {
        JSONObject out = new JSONObject();
        try {
            if (!canWrite()) return needLogin("请先登录");
            JSONObject json = fetch("https://api.bilibili.com/x/relation?fid=" + mid);
            JSONObject data = json.optJSONObject("data");
            if (json.optInt("code", -1) != 0 || data == null) {
                return apiFailure(json.optInt("code", -1),
                    json.optString("message", "关注状态加载失败"));
            }
            int attribute = data.optInt("attribute", 0);
            out.put("ok", true);
            out.put("followed", attribute == 2 || attribute == 6 || attribute == 128);
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    /** Public fan count used by the owner deck when the space API is limited. */
    JSONObject fans(long mid) {
        JSONObject out = new JSONObject();
        try {
            JSONObject json = fetch("https://api.bilibili.com/x/relation/stat?mid=" + mid);
            JSONObject data = json.optJSONObject("data");
            if (json.optInt("code", -1) != 0 || data == null) {
                return apiFailure(json.optInt("code", -1),
                    json.optString("message", "粉丝数加载失败"));
            }
            out.put("ok", true);
            out.put("follower", data.optLong("follower", 0));
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    /* ---------- UP space ---------- */

    JSONObject space(long mid, int page, String order) {
        JSONObject out = new JSONObject();
        try {
            if (mid <= 0) return apiFailure(-1, "缺少 UP 主 UID");
            int pn = Math.max(1, page);
            int ps = 20;
            String sort = "click".equals(order) ? "click" : "pubdate";
            Map<String, String> headers = new HashMap<>();
            headers.put("Referer", "https://space.bilibili.com/" + mid + "/video");
            headers.put("Origin", "https://space.bilibili.com");
            headers.put("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8");
            JSONObject json = null;
            try {
                json = fetch("https://api.bilibili.com/x/space/arc/search?mid=" + mid
                    + "&pn=" + pn + "&ps=" + ps + "&tid=0&keyword=&order=" + sort
                    + "&order_avoided=true&jsonp=jsonp", headers);
            } catch (Throwable ignored) {
            }
            JSONObject oldData = json == null ? null : json.optJSONObject("data");
            JSONObject oldList = oldData == null ? null : oldData.optJSONObject("list");
            JSONArray oldVlist = oldList == null ? null : oldList.optJSONArray("vlist");
            JSONObject oldPage = oldData == null ? null : oldData.optJSONObject("page");
            int oldCount = oldPage == null ? 0 : oldPage.optInt("count", 0);
            boolean usable = json != null && json.optInt("code", -1) == 0 && oldData != null
                && (oldCount == 0 || (oldVlist != null && oldVlist.length() > 0));
            if (!usable) {
                String key = wbiKey();
                if (!key.isEmpty()) {
                    Map<String, String> params = new HashMap<>();
                    params.put("mid", String.valueOf(mid));
                    params.put("pn", String.valueOf(pn));
                    params.put("ps", String.valueOf(ps));
                    params.put("tid", "0");
                    params.put("keyword", "");
                    params.put("order", sort);
                    params.put("platform", "web");
                    params.put("web_location", "1550101");
                    params.put("order_avoided", "true");
                    params.put("space_login_group", "2");
                    params.put("dm_img_list", "[]");
                    params.put("dm_img_str", "V2ViR0wgMS");
                    params.put("dm_cover_img_str", "SW50ZWwoUikgSEQgR3JhcGhpY3NJbnRlbA");
                    params.put("dm_img_inter", "{\"ds\":[],\"wh\":[0,0,0],\"of\":[0,0,0]}");
                    String query = wbiSign(params, key);
                    json = fetch("https://api.bilibili.com/x/space/wbi/arc/search?" + query, headers);
                }
            }
            int code = json == null ? -1 : json.optInt("code", -1);
            JSONObject data = json == null ? null : json.optJSONObject("data");
            if (code != 0 || data == null) {
                return apiFailure(code, json == null ? "space unavailable" : json.optString("message", "UP 主空间加载失败"));
            }
            JSONObject list = data.optJSONObject("list");
            JSONArray vlist = list == null ? null : list.optJSONArray("vlist");
            JSONObject pageInfo = data.optJSONObject("page");
            int total = pageInfo == null ? 0 : pageInfo.optInt("count", 0);
            JSONArray items = new JSONArray();
            if (vlist != null) {
                for (int index = 0; index < vlist.length(); index += 1) {
                    JSONObject video = vlist.optJSONObject(index);
                    if (video == null) continue;
                    String durationText = video.optString("duration", "");
                    if (durationText.isEmpty()) durationText = video.optString("length", "");
                    int durationSec = durationSeconds(durationText);
                    JSONObject row = new JSONObject();
                    row.put("bvid", video.optString("bvid", ""));
                    row.put("aid", video.optLong("aid", 0));
                    row.put("cid", video.optLong("cid", 0));
                    row.put("title", strip(video.optString("title", "")));
                    row.put("pic", https(video.optString("pic", "")));
                    row.put("owner", strip(video.optString("author", "")));
                    row.put("mid", video.optLong("mid", mid));
                    row.put("duration", durationText);
                    row.put("durationSec", durationSec);
                    long published = video.optLong("pubdate", video.optLong("created", 0L));
                    row.put("pubdate", published);
                    row.put("play", video.optLong("play", 0));
                    row.put("desc", strip(video.optString("description", "")));
                    row.put("meta", strip(video.optString("author", "")) + " · " + count(video.optLong("play", 0)) + " 播放");
                    items.put(row);
                }
            }
            out.put("ok", true);
            out.put("items", items);
            out.put("total", total);
            out.put("page", pn);
            out.put("hasMore", total > pn * ps || (total == 0 && items.length() >= ps));
            try {
                JSONObject cardJson = fetch("https://api.bilibili.com/x/web-interface/card?mid=" + mid + "&photo=true", headers);
                JSONObject cardData = cardJson.optJSONObject("data");
                JSONObject card = cardData == null ? null : cardData.optJSONObject("card");
                if (card != null) {
                    out.put("name", strip(card.optString("name", "")));
                    out.put("face", https(card.optString("face", "")));
                    out.put("sign", strip(card.optString("sign", "")));
                    out.put("follower", card.optLong("fans", 0));
                }
            } catch (Throwable ignored) {
            }
            try {
                JSONObject relation = fetch("https://api.bilibili.com/x/relation/stat?mid=" + mid);
                JSONObject stats = relation.optJSONObject("data");
                if (stats != null) {
                    out.put("follower", stats.optLong("follower", 0));
                    out.put("following", stats.optLong("following", 0));
                }
            } catch (Throwable ignored) {
            }
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    private String wbiKey() throws Exception {
        long now = System.currentTimeMillis();
        if (!cachedWbiKey.isEmpty() && now - cachedWbiAt < 6 * 60 * 60 * 1000L) {
            return cachedWbiKey;
        }
        JSONObject json = fetch("https://api.bilibili.com/x/web-interface/nav");
        JSONObject data = json.optJSONObject("data");
        JSONObject wbi = data == null ? null : data.optJSONObject("wbi_img");
        String img = wbi == null ? "" : wbiFileKey(wbi.optString("img_url", ""));
        String sub = wbi == null ? "" : wbiFileKey(wbi.optString("sub_url", ""));
        if (img.isEmpty() || sub.isEmpty()) return "";
        String raw = img + sub;
        StringBuilder mixed = new StringBuilder();
        for (int index : WBI_MIXIN_KEY) {
            if (index < raw.length()) mixed.append(raw.charAt(index));
        }
        cachedWbiKey = mixed.substring(0, Math.min(32, mixed.length()));
        cachedWbiAt = now;
        return cachedWbiKey;
    }

    private String wbiSign(Map<String, String> params, String key) throws Exception {
        TreeMap<String, String> sorted = new TreeMap<>(params);
        StringBuilder query = new StringBuilder();
        for (Map.Entry<String, String> entry : sorted.entrySet()) {
            if (entry.getValue() == null) continue;
            if (query.length() > 0) query.append('&');
            query.append(wbiEncode(entry.getKey())).append('=').append(wbiEncode(entry.getValue()));
        }
        long wts = System.currentTimeMillis() / 1000L;
        query.append("&wts=").append(wts);
        String wRid = md5(query.toString() + key);
        return query.append("&w_rid=").append(wRid).toString();
    }

    private static String wbiEncode(String value) throws Exception {
        return URLEncoder.encode(value, "UTF-8")
            .replace("+", "%20")
            .replace("*", "%2A")
            .replace("%7E", "~");
    }

    private static String wbiFileKey(String url) {
        if (url == null || url.isEmpty()) return "";
        int slash = url.lastIndexOf('/');
        String name = slash >= 0 ? url.substring(slash + 1) : url;
        int dot = name.indexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String md5(String text) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("MD5");
        byte[] bytes = digest.digest(text.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) hex.append(String.format(Locale.US, "%02x", value & 0xff));
        return hex.toString();
    }

    private static int durationSeconds(String text) {
        if (text == null || text.isEmpty()) return 0;
        String[] parts = text.split(":");
        int total = 0;
        for (String part : parts) {
            try {
                total = total * 60 + Integer.parseInt(part.trim());
            } catch (Exception ignored) {
            }
        }
        return total;
    }

    /* ---------- discovery ---------- */

    JSONObject ranking(int page) {
        JSONObject out = new JSONObject();
        try {
            JSONObject data = fetch("https://api.bilibili.com/x/web-interface/ranking/v2?rid=0&type=all")
                .optJSONObject("data");
            JSONArray list = data == null ? null : data.optJSONArray("list");
            JSONArray items = new JSONArray();
            int pn = Math.max(1, page);
            int start = (pn - 1) * 20;
            int total = list == null ? 0 : list.length();
            for (int i = start; i < Math.min(total, start + 20); i += 1) {
                JSONObject item = list.optJSONObject(i);
                if (item != null) items.put(video(item));
            }
            out.put("ok", true);
            out.put("items", items);
            out.put("page", pn);
            out.put("total", total);
            out.put("hasMore", start + 20 < total);
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    JSONObject bangumi(int page, int seasonType) {
        JSONObject out = new JSONObject();
        try {
            int type = seasonType <= 0 ? 1 : seasonType;
            JSONObject data = fetch("https://api.bilibili.com/pgc/season/index/result?season_type=" + type
                + "&page=" + Math.max(1, page) + "&pagesize=20&order=3&st=1&sort=0&type=1")
                .optJSONObject("data");
            JSONArray list = data == null ? null : data.optJSONArray("list");
            JSONArray items = new JSONArray();
            if (list != null) {
                for (int i = 0; i < list.length(); i += 1) {
                    JSONObject item = list.optJSONObject(i);
                    if (item == null) continue;
                    JSONObject row = new JSONObject();
                    row.put("kind", "season");
                    row.put("seasonId", item.optLong("season_id", 0));
                    row.put("title", strip(item.optString("title", "番剧")));
                    row.put("pic", https(item.optString("cover", "")));
                    row.put("owner", "番剧");
                    row.put("duration", "");
                    row.put("bvid", "");
                    row.put("aid", 0);
                    row.put("cid", 0);
                    String meta = strip(item.optString("index_show", ""));
                    double rating = item.optDouble("rating", 0);
                    if (rating > 0) meta += (meta.isEmpty() ? "" : " · ")
                        + String.format(Locale.CHINA, "%.1f 分", rating);
                    row.put("meta", meta);
                    row.put("badge", item.optString("badge", ""));
                    items.put(row);
                }
            }
            out.put("ok", true);
            out.put("items", items);
            out.put("page", Math.max(1, page));
            out.put("hasMore", list != null && list.length() >= 20);
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    JSONObject season(long seasonId) {
        JSONObject out = new JSONObject();
        try {
            JSONObject result = fetch("https://api.bilibili.com/pgc/view/web/season?season_id=" + seasonId)
                .optJSONObject("result");
            if (result == null) throw new IllegalStateException("season unavailable");
            JSONArray episodes = result.optJSONArray("episodes");
            JSONArray items = new JSONArray();
            if (episodes != null) {
                for (int i = 0; i < episodes.length(); i += 1) {
                    JSONObject episode = episodes.optJSONObject(i);
                    if (episode == null) continue;
                    JSONObject row = new JSONObject();
                    long epId = episode.optLong("id", episode.optLong("ep_id", 0));
                    row.put("epId", epId);
                    row.put("bvid", episode.optString("bvid", ""));
                    row.put("cid", episode.optLong("cid", 0));
                    row.put("aid", episode.optLong("aid", 0));
                    row.put("title", strip(episode.optString("long_title",
                        episode.optString("title", "第 " + (i + 1) + " 集"))));
                    row.put("duration", episode.optString("duration", ""));
                    row.put("pic", https(episode.optString("cover", "")));
                    items.put(row);
                }
            }
            out.put("ok", true);
            out.put("seasonId", seasonId);
            out.put("title", strip(result.optString("title", "番剧")));
            out.put("cover", https(result.optString("cover", "")));
            out.put("evaluate", strip(result.optString("evaluate", "")));
            out.put("episodes", items);
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    JSONObject playPgc(long epId, String bvid, long cid, int qn) {
        return playPgc(epId, bvid, cid, qn, true);
    }

    JSONObject playPgcProgressive(long epId, String bvid, long cid, int qn) {
        int target = qn <= 0 ? 64 : Math.min(qn, 80);
        return playPgc(epId, bvid, cid, target, false);
    }

    private JSONObject playPgc(long epId, String bvid, long cid, int qn,
                               boolean allowDash) {
        try {
            if (allowDash) {
                JSONObject pgcDash = api.playPgcDash(epId, cid, qn <= 0 ? 80 : qn);
                if (pgcDash != null && pgcDash.optBoolean("ok")) return pgcDash;
                if (bvid != null && !bvid.isEmpty() && cid > 0) {
                    JSONObject normal = api.playQns(bvid, cid, BiliApi.qualityLadder(qn));
                    if (normal.optBoolean("ok")) return normal;
                }
            }
            JSONObject json = fetch("https://api.bilibili.com/pgc/player/web/playurl?ep_id=" + epId
                + "&qn=" + (qn <= 0 ? 64 : qn) + "&fnval=1&fourk=0");
            int code = json.optInt("code", -1);
            JSONObject result = json.optJSONObject("result");
            if (code != 0 || result == null) {
                return apiFailure(code, json.optString("message", "番剧播放不可用"));
            }
            JSONArray durl = result.optJSONArray("durl");
            if (durl == null || durl.length() == 0) throw new IllegalStateException("pgc durl unavailable");
            JSONObject first = durl.optJSONObject(0);
            String remote = first.optString("url", "");
            if (remote.isEmpty()) throw new IllegalStateException("pgc url empty");
            JSONObject out = new JSONObject();
            int quality = result.optInt("quality", 16);
            String backup = "";
            if (first.optJSONArray("backup_url") != null && first.getJSONArray("backup_url").length() > 0) {
                backup = first.getJSONArray("backup_url").getString(0);
            }
            out.put("ok", true);
            out.put("cid", cid);
            out.put("url", remote);
            out.put("remote", remote);
            if (!backup.isEmpty()) {
                out.put("backup", backup);
                out.put("backupRemote", backup);
            }
            out.put("quality", quality);
            out.put("qualityLabel", qualityLabel(quality));
            JSONArray available = new JSONArray();
            JSONArray accept = result.optJSONArray("accept_quality");
            if (accept != null) {
                for (int i = 0; i < accept.length(); i += 1) {
                    int availableQn = accept.optInt(i, 0);
                    if (availableQn <= 0) continue;
                    String label = qualityLabel(availableQn);
                    if (!label.isEmpty()) available.put(label);
                }
            }
            if (available.length() == 0) available.put(qualityLabel(quality));
            out.put("available", available);
            out.put("format", result.optString("format", "mp4"));
            out.put("pgc", true);
            return out;
        } catch (Throwable error) {
            return error(error);
        }
    }

    JSONObject zone(int rid, int page) {
        JSONObject out = new JSONObject();
        try {
            int area = rid <= 0 ? 1 : rid;
            JSONObject data = fetch("https://api.bilibili.com/x/web-interface/newlist?rid=" + area
                + "&pn=" + Math.max(1, page) + "&ps=20").optJSONObject("data");
            JSONArray archives = data == null ? null : data.optJSONArray("archives");
            JSONArray items = new JSONArray();
            if (archives != null) {
                for (int i = 0; i < archives.length(); i += 1) {
                    JSONObject item = archives.optJSONObject(i);
                    if (item != null) items.put(video(item));
                }
            }
            out.put("ok", true);
            out.put("items", items);
            out.put("page", Math.max(1, page));
            out.put("rid", area);
            out.put("title", data == null ? "分区" : strip(data.optString("name", "分区")));
            out.put("hasMore", archives != null && archives.length() >= 20);
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    String bvidForAid(long aid) {
        if (aid <= 0) return "";
        try {
            String raw = cookies.request("https://api.bilibili.com/x/web-interface/view?aid=" + aid, null, null);
            JSONObject json = new JSONObject(raw);
            if (json.optInt("code", -1) != 0) return "";
            JSONObject data = json.optJSONObject("data");
            return data == null ? "" : data.optString("bvid", "");
        } catch (Throwable ignored) {
            return "";
        }
    }

    JSONObject videoInfo(String bvid) {
        String key = bvid == null ? "" : bvid.trim();
        if (key.isEmpty()) {
            return error(new IllegalArgumentException("missing bvid"));
        }
        JSONObject cached = videoInfoCache.get(key);
        if (cached != null) {
            return cached;
        }
        Object flight;
        synchronized (this.videoInfoFlights) {
            flight = this.videoInfoFlights.get(key);
            if (flight == null) {
                flight = new Object();
                this.videoInfoFlights.put(key, flight);
            }
        }
        synchronized (flight) {
            try {
                JSONObject again = videoInfoCache.get(key);
                if (again != null) {
                    return again;
                }
                JSONObject out = videoInfoNetwork(key);
                if (out != null && out.optBoolean("ok", false)) {
                    videoInfoCache.put(key, out);
                }
                return out;
            } finally {
                synchronized (this.videoInfoFlights) {
                    if (this.videoInfoFlights.get(key) == flight) {
                        this.videoInfoFlights.remove(key);
                    }
                }
            }
        }
    }

    private JSONObject videoInfoNetwork(String bvid) {
        JSONObject out = new JSONObject();
        FutureTask<JSONObject> relationTask = null;
        if (cookies.loggedIn()) {
            relationTask = new FutureTask<>(new Callable<JSONObject>() {
                @Override // java.util.concurrent.Callable
                public JSONObject call() {
                    try {
                        return fetch("https://api.bilibili.com/x/web-interface/archive/relation?bvid=" + bvid);
                    } catch (Throwable ignored) {
                        return null;
                    }
                }
            });
            detailPool.execute(relationTask);
        }
        try {
            JSONObject data = fetch("https://api.bilibili.com/x/web-interface/view?bvid=" + bvid)
                .optJSONObject("data");
            if (data == null) throw new IllegalStateException("video unavailable");
            JSONObject owner = data.optJSONObject("owner");
            JSONObject stat = data.optJSONObject("stat");
            JSONArray pages = data.optJSONArray("pages");
            JSONObject row = new JSONObject();
            row.put("ok", true);
            row.put("bvid", data.optString("bvid", bvid));
            row.put("aid", data.optLong("aid", 0));
            row.put("cid", data.optLong("cid", 0));
            row.put("title", strip(data.optString("title", "")));
            row.put("desc", strip(data.optString("desc", "")));
            row.put("pic", https(data.optString("pic", "")));
            row.put("pubdate", data.optLong("pubdate", 0));
            row.put("duration", duration(data.optInt("duration", 0)));
            row.put("durationSec", data.optInt("duration", 0));
            row.put("seasonId", data.optLong("season_id", 0));
            if (owner != null) {
                row.put("mid", owner.optLong("mid", 0));
                row.put("owner", strip(owner.optString("name", "UP 主")));
                row.put("ownerFace", https(owner.optString("face", "")));
            }
            JSONArray ownerList = new JSONArray();
            if (owner != null && owner.optLong("mid", 0) > 0) {
                JSONObject first = new JSONObject();
                first.put("mid", owner.optLong("mid", 0));
                first.put("name", strip(owner.optString("name", "UP 主")));
                first.put("face", https(owner.optString("face", "")));
                first.put("role", "UP主");
                first.put("follower", 0);
                ownerList.put(first);
            }
            JSONArray staff = data.optJSONArray("staff");
            if (staff != null) {
                for (int i = 0; i < staff.length(); i += 1) {
                    JSONObject member = staff.optJSONObject(i);
                    if (member == null) continue;
                    long staffMid = member.optLong("mid", 0);
                    if (staffMid <= 0) continue;
                    JSONObject person = new JSONObject();
                    person.put("mid", staffMid);
                    person.put("name", strip(member.optString("name", "UP 主")));
                    person.put("face", https(member.optString("face", "")));
                    person.put("role", strip(member.optString("title", "联合投稿")));
                    person.put("follower", 0);
                    boolean merged = false;
                    for (int j = 0; j < ownerList.length(); j += 1) {
                        JSONObject existing = ownerList.optJSONObject(j);
                        if (existing != null && existing.optLong("mid", 0) == staffMid) {
                            existing.put("role", person.optString("role"));
                            if (existing.optString("name").isEmpty()) {
                                existing.put("name", person.optString("name"));
                            }
                            if (existing.optString("face").isEmpty()) {
                                existing.put("face", person.optString("face"));
                            }
                            merged = true;
                            break;
                        }
                    }
                    if (!merged) ownerList.put(person);
                }
            }
            row.put("owners", ownerList);
            row.put("like", stat == null ? 0 : stat.optLong("like", 0));
            if (stat != null) {
                JSONObject s = new JSONObject();
                s.put("view", stat.optLong("view", 0));
                s.put("danmaku", stat.optLong("danmaku", 0));
                s.put("reply", stat.optLong("reply", 0));
                s.put("favorite", stat.optLong("favorite", 0));
                s.put("coin", stat.optLong("coin", 0));
                s.put("share", stat.optLong("share", 0));
                s.put("like", stat.optLong("like", 0));
                row.put("stat", s);
            }
            JSONArray pageItems = new JSONArray();
            if (pages != null) {
                for (int i = 0; i < pages.length(); i += 1) {
                    JSONObject page = pages.optJSONObject(i);
                    if (page == null) continue;
                    JSONObject p = new JSONObject();
                    p.put("cid", page.optLong("cid", 0));
                    p.put("page", page.optInt("page", i + 1));
                    p.put("title", strip(page.optString("part", "")));
                    p.put("duration", page.optInt("duration", 0));
                    pageItems.put(p);
                }
            }
            row.put("pages", pageItems);
            if (relationTask != null) {
                try {
                    JSONObject relation = relationTask.get(6, TimeUnit.SECONDS);
                    if (relation != null) {
                        relation = relation.optJSONObject("data");
                    }
                    if (relation != null && relation.optJSONObject("relation") != null) {
                        relation = relation.optJSONObject("relation");
                    }
                    if (relation != null) {
                        row.put("liked", relation.optBoolean("like", false));
                        row.put("coined", relation.optInt("coin", 0));
                        row.put("faved", relation.optBoolean("favorite", false));
                        row.put("followed", relation.optBoolean("attention", false));
                    }
                } catch (Throwable ignored) {}
            }
            out = row;
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    JSONObject related(String bvid) {
        String key = bvid == null ? "" : bvid.trim();
        if (key.isEmpty()) {
            return error(new IllegalArgumentException("missing bvid"));
        }
        JSONObject cached = relatedCache.get(key);
        if (cached != null) {
            return cached;
        }
        Object flight;
        synchronized (this.relatedFlights) {
            flight = this.relatedFlights.get(key);
            if (flight == null) {
                flight = new Object();
                this.relatedFlights.put(key, flight);
            }
        }
        synchronized (flight) {
            try {
                JSONObject again = relatedCache.get(key);
                if (again != null) {
                    return again;
                }
                JSONObject out = relatedNetwork(key);
                if (out != null && out.optBoolean("ok", false)) {
                    relatedCache.put(key, out);
                }
                return out;
            } finally {
                synchronized (this.relatedFlights) {
                    if (this.relatedFlights.get(key) == flight) {
                        this.relatedFlights.remove(key);
                    }
                }
            }
        }
    }

    private JSONObject relatedNetwork(String bvid) {
        JSONObject out = new JSONObject();
        try {
            String id = bvid == null ? "" : bvid.trim();
            if (id.isEmpty()) throw new IllegalArgumentException("missing bvid");
            JSONObject json = fetch("https://api.bilibili.com/x/web-interface/archive/related?bvid=" + id);
            int code = json.optInt("code", 0);
            JSONArray list = json.optJSONArray("data");
            if (code != 0) {
                out.put("ok", false);
                out.put("error", json.optString("message", "相关推荐加载失败"));
                return out;
            }
            JSONArray items = new JSONArray();
            if (list != null) {
                for (int i = 0; i < list.length(); i += 1) {
                    JSONObject item = list.optJSONObject(i);
                    if (item != null) items.put(video(item));
                }
            }
            out.put("ok", true);
            out.put("bvid", id);
            out.put("items", items);
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    /* ---------- writes ---------- */

    JSONObject like(long aid, boolean on) {
        if (!canWrite()) return needLogin("请先登录");
        videoInfoCache.clear();
        try {
            JSONObject json = post("https://api.bilibili.com/x/web-interface/archive/like",
                form("aid", String.valueOf(aid), "like", on ? "1" : "2", "csrf", csrf()));
            return writeResult(json, "liked", on);
        } catch (Throwable error) {
            return error(error);
        }
    }

    JSONObject coin(long aid, int count, boolean likeAlso) {
        if (!canWrite()) return needLogin("请先登录");
        videoInfoCache.clear();
        try {
            JSONObject json = post("https://api.bilibili.com/x/web-interface/coin/add",
                form("aid", String.valueOf(aid), "multiply", String.valueOf(Math.max(1, Math.min(2, count))),
                    "select_like", likeAlso ? "1" : "0", "csrf", csrf()));
            JSONObject out = writeResult(json, "coined", true);
            if (out.optBoolean("ok")) {
                out.put("count", Math.max(1, Math.min(2, count)));
                JSONObject data = json.optJSONObject("data");
                out.put("liked", data != null && data.optBoolean("like", false));
            }
            return out;
        } catch (Throwable error) {
            return error(error);
        }
    }

    JSONObject favorite(long aid, boolean on) {
        return favorite(aid, 0, on);
    }

    JSONObject favorite(long aid, long folderId, boolean on) {
        if (!canWrite()) return needLogin("请先登录");
        videoInfoCache.clear();
        try {
            long folder = folderId > 0 ? folderId : defaultFolderId();
            if (folder <= 0) return apiFailure(-1, "没有可用的收藏夹");
            String body = form(
                "rid", String.valueOf(aid),
                "type", "2",
                "add_media_ids", on ? String.valueOf(folder) : "",
                "del_media_ids", on ? "" : String.valueOf(folder),
                "csrf", csrf()
            );
            JSONObject json = post("https://api.bilibili.com/x/v3/fav/resource/deal", body);
            return writeResult(json, "faved", on);
        } catch (Throwable error) {
            return error(error);
        }
    }

    JSONObject favoriteFolders(long aid) {
        if (!canWrite()) return needLogin("请先登录");
        try {
            long mid = accountMid();
            if (mid <= 0) return needLogin("请先登录");
            String url = "https://api.bilibili.com/x/v3/fav/folder/created/list-all?up_mid="
                + mid + "&type=2" + (aid > 0 ? "&rid=" + aid : "");
            JSONObject json = fetch(url);
            int code = json.optInt("code", -1);
            if (code != 0) return apiFailure(code, json.optString("message", "收藏夹加载失败"));
            JSONObject data = json.optJSONObject("data");
            JSONArray list = data == null ? null : data.optJSONArray("list");
            JSONArray folders = new JSONArray();
            if (list != null) {
                for (int i = 0; i < list.length(); i += 1) {
                    JSONObject folder = list.optJSONObject(i);
                    if (folder == null) continue;
                    JSONObject item = new JSONObject();
                    item.put("id", folder.optLong("id", 0));
                    item.put("title", folder.optString("title", "收藏夹"));
                    item.put("count", folder.optInt("media_count", 0));
                    item.put("faved", folder.optInt("fav_state", 0) == 1);
                    folders.put(item);
                }
            }
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("folders", folders);
            return out;
        } catch (Throwable error) {
            return error(error);
        }
    }

    JSONObject createFavoriteFolder(String title) {
        if (!canWrite()) return needLogin("请先登录");
        String name = title == null ? "" : title.trim();
        if (name.isEmpty()) return apiFailure(-1, "收藏夹名称不能为空");
        try {
            JSONObject json = post("https://api.bilibili.com/x/v3/fav/folder/add",
                form("title", name, "privacy", "0", "csrf", csrf()));
            int code = json.optInt("code", -1);
            if (code != 0) return apiFailure(code, json.optString("message", "新建收藏夹失败"));
            JSONObject data = json.optJSONObject("data");
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("id", data == null ? 0 : data.optLong("id", 0));
            out.put("title", name);
            out.put("count", data == null ? 0 : data.optInt("media_count", 0));
            out.put("faved", false);
            return out;
        } catch (Throwable error) {
            return error(error);
        }
    }

    JSONObject follow(long mid, boolean on) {
        if (!canWrite()) return needLogin("请先登录");
        videoInfoCache.clear();
        try {
            JSONObject json = post("https://api.bilibili.com/x/relation/modify",
                form("fid", String.valueOf(mid), "act", on ? "1" : "2",
                    "re_src", "11", "csrf", csrf()));
            return writeResult(json, "followed", on);
        } catch (Throwable error) {
            return error(error);
        }
    }

    JSONObject sendComment(long aid, String message) {
        if (!canWrite()) return needLogin("请先登录");
        try {
            JSONObject json = post("https://api.bilibili.com/x/v2/reply/add",
                form("oid", String.valueOf(aid), "type", "1", "message", message, "csrf", csrf()));
            JSONObject out = writeResult(json, "sent", true);
            if (out.optBoolean("ok")) {
                JSONObject data = json.optJSONObject("data");
                out.put("rpid", data == null ? 0 : data.optLong("rpid", 0));
            }
            return out;
        } catch (Throwable error) {
            return error(error);
        }
    }

    JSONObject sendDanmaku(long cid, String message, long progressMs) {
        if (!canWrite()) return needLogin("请先登录");
        try {
            JSONObject json = post("https://api.bilibili.com/x/v2/dm/post",
                form("type", "1", "oid", String.valueOf(cid), "msg", message,
                    "progress", String.valueOf(Math.max(0, progressMs)),
                    "color", "16777215", "fontsize", "25", "pool", "0",
                    "mode", "1", "plat", "1", "csrf", csrf()));
            return writeResult(json, "sent", true);
        } catch (Throwable error) {
            return error(error);
        }
    }

    /* ---------- DASH ---------- */

    JSONObject dash(String bvid, long cid, int qn) {
        JSONObject out = new JSONObject();
        try {
            if (cid <= 0) cid = api.resolveCid(bvid);
            if (cid <= 0) throw new IllegalStateException("cid not found");
            if (qn <= 0) qn = 120;
            String url = "https://api.bilibili.com/x/player/playurl?bvid=" + bvid + "&cid=" + cid
                + "&qn=" + qn + "&fnval=4048&fourk=1";
            JSONObject json = fetch(url);
            int code = json.optInt("code", -1);
            JSONObject data = json.optJSONObject("data");
            if (code != 0 || data == null) return apiFailure(code, json.optString("message", "DASH 播放不可用"));
            JSONObject dash = data.optJSONObject("dash");
            if (dash == null) return apiFailure(-1, "当前视频没有 DASH 流");
            JSONArray videos = dash.optJSONArray("video");
            JSONArray audios = dash.optJSONArray("audio");
            JSONArray videoRows = new JSONArray();
            JSONArray audioRows = new JSONArray();
            if (videos != null) {
                for (int i = 0; i < videos.length(); i += 1) {
                    JSONObject track = videos.optJSONObject(i);
                    if (track == null || (track.optInt("codecid", 0) != 7 && track.optInt("codecid", 0) != 12 && track.optInt("codecid", 0) != 13)) continue;
                    JSONObject row = dashTrack(track);
                    if (row != null) videoRows.put(row);
                }
            }
            if (audios != null) {
                for (int i = 0; i < audios.length(); i += 1) {
                    JSONObject track = audios.optJSONObject(i);
                    if (track == null) continue;
                    JSONObject row = dashTrack(track);
                    if (row != null) audioRows.put(row);
                }
            }
            if (videoRows.length() == 0 || audioRows.length() == 0) {
                return apiFailure(-1, "当前清晰度没有可用的 DASH 轨道");
            }
            out.put("ok", true);
            out.put("quality", data.optInt("quality", 0));
            out.put("qualityLabel", qualityLabel(data.optInt("quality", 0)));
            out.put("acceptQuality", data.optJSONArray("accept_quality"));
            out.put("video", videoRows);
            out.put("audio", audioRows);
            out.put("dur", data.optLong("timelength", 0));
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    private JSONObject dashTrack(JSONObject track) {
        try {
            String base = track.optString("baseUrl", track.optString("base_url", ""));
            if (base.isEmpty()) return null;
            JSONObject row = new JSONObject();
            row.put("qn", track.optInt("id", 0));
            row.put("codecid", track.optInt("codecid", 0));
            row.put("bandwidth", track.optLong("bandwidth", 0));
            row.put("mime", track.optString("mimeType", "video/mp4"));
            row.put("codecs", track.optString("codecs", ""));
            row.put("width", track.optInt("width", 0));
            row.put("height", track.optInt("height", 0));
            row.put("frameRate", track.optString("frameRate", track.optString("frame_rate", "")));
            row.put("remote", base);
            JSONArray backups = track.optJSONArray("backupUrl");
            if (backups == null) backups = track.optJSONArray("backup_url");
            String backup = backups != null && backups.length() > 0 ? backups.optString(0, "") : "";
            row.put("url", base);
            if (!backup.isEmpty()) {
                row.put("backupRemote", backup);
                row.put("backup", backup);
            }
            return row;
        } catch (Throwable ignored) {
            return null;
        }
    }


    JSONObject memberCenter() {
        if (!cookies.loggedIn()) return needLogin("登录后查看会员中心");
        JSONObject out = new JSONObject();
        try {
            JSONObject reward = fetch("https://api.bilibili.com/x/member/web/exp/reward");
            int code = reward.optInt("code", -1);
            if (code == -101) return needLogin("登录后查看会员中心");
            JSONObject data = reward.optJSONObject("data");
            JSONArray tasks = new JSONArray();
            tasks.put(task("login", "每日登录", data != null && data.optBoolean("login", false), 5));
            tasks.put(task("watch", "每日观看", data != null && data.optBoolean("watch", false), 5));
            tasks.put(task("share", "每日分享", data != null && data.optBoolean("share", false), 5));
            int coins = data == null ? 0 : data.optInt("coins", 0);
            JSONObject coinTask = task("coins", "每日投币", coins >= 50, 50);
            coinTask.put("detail", "已获得 " + coins + " / 50 经验");
            tasks.put(coinTask);
            out.put("ok", true);
            out.put("tasks", tasks);
            out.put("exp", data == null ? 0 : data.optInt("coins", 0));
            try {
                JSONObject vip = fetch("https://api.bilibili.com/x/vip/web/user/info").optJSONObject("data");
                out.put("vip", vip != null && vip.optInt("vip_status", 0) == 1);
                out.put("vipType", vip == null ? 0 : vip.optInt("vip_type", 0));
                out.put("vipDue", vip == null ? 0 : vip.optLong("vip_due_date", 0));
            } catch (Throwable ignored) {}
            try {
                JSONObject log = fetch("https://api.bilibili.com/x/member/web/exp/log").optJSONObject("data");
                JSONArray source = log == null ? null : log.optJSONArray("list");
                JSONArray rows = new JSONArray();
                if (source != null) {
                    for (int i = 0; i < Math.min(8, source.length()); i += 1) {
                        JSONObject row = source.optJSONObject(i);
                        if (row == null) continue;
                        rows.put(new JSONObject()
                            .put("delta", row.optInt("delta", 0))
                            .put("reason", strip(row.optString("reason", "")))
                            .put("time", row.optString("time", "")));
                    }
                }
                out.put("log", rows);
            } catch (Throwable ignored) {}
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    private JSONObject task(String key, String label, boolean done, int reward) throws Exception {
        return new JSONObject().put("key", key).put("label", label).put("done", done).put("reward", reward);
    }

    /* ---------- AI (via active Provider configuration) ---------- */

    JSONObject aiChat(String endpoint, String apiKey, String model, String prompt) {
        JSONObject out = new JSONObject();
        try {
            ProviderStore.Config config = ProviderStore.active();
            if (config == null || !config.usable()) {
                try {
                    out.put("ok", false);
                    out.put("needKey", true);
                    out.put("error", "需要先在 Agent 设置里配置模型服务");
                } catch (Throwable ignored) {
                }
                return out;
            }
            if (prompt == null || prompt.trim().isEmpty()) throw new IllegalStateException("请先输入内容");
            ProviderClient.CallConfig cfg = ProviderClient.fromStore(config);
            cfg.retries = 0;
            JSONArray messages = new JSONArray();
            messages.put(new JSONObject().put("role", "user").put("content", prompt));
            ProviderClient.Result result = ProviderClient.generate(cfg, messages, null, 1024, false, null, null, null);
            if (!result.ok) {
                String error = result.error == null || result.error.message == null
                    ? "AI 返回错误" : result.error.message;
                out.put("ok", false);
                out.put("error", error);
                return out;
            }
            out.put("ok", true);
            out.put("text", result.text == null ? "" : result.text);
            out.put("model", cfg.modelId);
            JSONObject usage = ProviderEngine.mapUsage(result);
            if (usage != null) out.put("usage", usage);
        } catch (Throwable error) {
            out = error(error);
        }
        return out;
    }

    /* ---------- helpers ---------- */

    private JSONObject writeResult(JSONObject json, String key, boolean value) {
        JSONObject out = new JSONObject();
        try {
            int code = json.optInt("code", -1);
            out.put("ok", code == 0);
            out.put("code", code);
            out.put("error", code == 0 ? "" : json.optString("message", "操作失败"));
            out.put(key, value);
            if (code == -101 || code == -400) out.put("needLogin", true);
        } catch (Throwable ignored) {}
        return out;
    }

    private JSONObject needLogin(String message) {
        JSONObject out = new JSONObject();
        try {
            out.put("ok", false);
            out.put("needLogin", true);
            out.put("error", message);
        } catch (Throwable ignored) {}
        return out;
    }

    private JSONObject apiFailure(int code, String message) {
        JSONObject out = new JSONObject();
        try {
            out.put("ok", false);
            out.put("code", code);
            out.put("error", message == null || message.isEmpty() ? "操作失败" : message);
            if (code == -101 || code == -400) out.put("needLogin", true);
        } catch (Throwable ignored) {}
        return out;
    }

    private JSONObject navData() throws Exception {
        return fetch("https://api.bilibili.com/x/web-interface/nav").optJSONObject("data");
    }

    private long accountMid() {
        if (cachedMid > 0) return cachedMid;
        try {
            JSONObject data = navData();
            if (data != null) cachedMid = data.optLong("mid", 0);
        } catch (Throwable ignored) {}
        if (cachedMid <= 0) {
            try {
                cachedMid = Long.parseLong(cookies.get("DedeUserID"));
            } catch (Throwable ignored) {}
        }
        return cachedMid;
    }

    private long defaultFolderId() {
        if (cachedFolderId > 0) return cachedFolderId;
        long mid = accountMid();
        if (mid <= 0) return 0;
        try {
            JSONObject data = fetch("https://api.bilibili.com/x/v3/fav/folder/created/list-all?up_mid=" + mid)
                .optJSONObject("data");
            JSONArray list = data == null ? null : data.optJSONArray("list");
            long first = 0;
            if (list != null) {
                for (int i = 0; i < list.length(); i += 1) {
                    JSONObject folder = list.optJSONObject(i);
                    if (folder == null) continue;
                    long id = folder.optLong("id", 0);
                    if (id <= 0) continue;
                    if (first == 0) first = id;
                    if (folder.optInt("media_count", 0) > 0) { first = id; break; }
                }
            }
            cachedFolderId = first;
        } catch (Throwable ignored) {}
        return cachedFolderId;
    }

    private String csrf() {
        String token = cookies.get("bili_jct");
        return token == null ? "" : token;
    }

    private boolean canWrite() {
        return cookies.loggedIn() && !csrf().isEmpty();
    }

    private JSONObject fetch(String url) throws Exception {
        return new JSONObject(cookies.request(url, null, null));
    }

    private JSONObject fetch(String url, Map<String, String> headers) throws Exception {
        return new JSONObject(cookies.request(url, headers, null));
    }

    private JSONObject post(String url, String body) throws Exception {
        Map<String, String> headers = new HashMap<>();
        headers.put("Origin", "https://www.bilibili.com");
        headers.put("Referer", "https://www.bilibili.com/");
        return new JSONObject(cookies.request(url, headers, "POST", body));
    }

    private String form(String... pairs) throws Exception {
        StringBuilder body = new StringBuilder();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            if (body.length() > 0) body.append('&');
            body.append(URLEncoder.encode(pairs[i], "UTF-8"));
            body.append('=');
            body.append(URLEncoder.encode(pairs[i + 1] == null ? "" : pairs[i + 1], "UTF-8"));
        }
        return body.toString();
    }

    private JSONObject video(JSONObject item) {
        JSONObject out = new JSONObject();
        try {
            JSONObject owner = item.optJSONObject("owner");
            JSONObject stat = item.optJSONObject("stat");
            String name = owner == null ? strip(item.optString("author", "UP 主"))
                : strip(owner.optString("name", "UP 主"));
            long play = stat == null ? 0 : stat.optLong("view", 0);
            out.put("bvid", item.optString("bvid", ""));
            out.put("aid", item.optLong("aid", 0));
            out.put("cid", item.optLong("cid", 0));
            out.put("mid", owner == null ? 0 : owner.optLong("mid", 0));
            out.put("title", strip(item.optString("title", "视频")));
            out.put("pic", https(item.optString("pic", item.optString("cover", ""))));
            out.put("owner", name);
            out.put("ownerFace", https(owner == null ? "" : owner.optString("face", "")));
            out.put("duration", duration(item.optInt("duration", 0)));
            out.put("durationSec", item.optInt("duration", 0));
            out.put("pubdate", item.optLong("pubdate", 0));
            out.put("play", play);
            out.put("playText", count(play));
            out.put("desc", strip(item.optString("desc", "")));
            out.put("meta", name + " · " + count(play) + " 播放");
        } catch (Throwable ignored) {}
        return out;
    }

    private JSONObject mediaVideo(JSONObject media) {
        JSONObject out = new JSONObject();
        try {
            JSONObject upper = media.optJSONObject("upper");
            JSONObject cnt = media.optJSONObject("cnt_info");
            long play = cnt == null ? 0 : cnt.optLong("play", 0);
            String name = upper == null ? "UP 主" : strip(upper.optString("name", "UP 主"));
            out.put("bvid", media.optString("bvid", ""));
            out.put("aid", media.optLong("id", 0));
            out.put("cid", media.optLong("cid", 0));
            out.put("mid", upper == null ? 0 : upper.optLong("mid", 0));
            out.put("title", strip(media.optString("title", "视频")));
            out.put("pic", https(media.optString("cover", media.optString("pic", ""))));
            out.put("owner", name);
            out.put("duration", duration(media.optInt("duration", 0)));
            out.put("durationSec", media.optInt("duration", 0));
            out.put("play", play);
            out.put("playText", count(play));
            out.put("pubdate", media.optLong("pubtime", media.optLong("ctime", 0L)));
            out.put("desc", strip(media.optString("intro", "")));
            out.put("meta", name + " · " + count(play) + " 播放");
        } catch (Throwable ignored) {}
        return out;
    }

    private JSONObject dynamicVideo(JSONObject item, JSONObject archive) {
        JSONObject out = new JSONObject();
        try {
            JSONObject modules = item.optJSONObject("modules");
            JSONObject author = modules == null ? null : modules.optJSONObject("module_author");
            JSONObject stat = archive.optJSONObject("stat");
            String name = author == null ? "UP 主" : strip(author.optString("name", "UP 主"));
            long play = stat == null ? 0 : stat.optLong("play", 0);
            String durationText = archive.optString("duration_text", "");
            long archiveDate = archive.optLong("pubdate", 0);
            long authorDate = author == null ? 0 : author.optLong("pub_ts", 0);
            out.put("bvid", archive.optString("bvid", ""));
            out.put("aid", archive.optLong("aid", 0));
            out.put("cid", archive.optLong("cid", 0));
            out.put("mid", author == null ? 0 : author.optLong("mid", 0));
            out.put("title", strip(archive.optString("title", "视频")));
            out.put("pic", https(archive.optString("cover", "")));
            out.put("owner", name);
            out.put("duration", durationText.isEmpty() ? "00:00" : durationText);
            out.put("durationSec", parseDuration(durationText));
            out.put("play", play);
            out.put("playText", count(play));
            out.put("pubdate", archiveDate > 0 ? archiveDate : authorDate);
            out.put("meta", name + " · " + count(play) + " 播放");
        } catch (Throwable ignored) {}
        return out;
    }

    private JSONObject dynamicUGCVideo(JSONObject item, JSONObject ugc) {
        JSONObject out = new JSONObject();
        try {
            JSONObject modules = item.optJSONObject("modules");
            JSONObject author = modules == null ? null
                : modules.optJSONObject("module_author");
            String name = author == null ? "UP 主"
                : strip(author.optString("name", "UP 主"));
            String jump = ugc.optString("jump_url", "");
            String bvid = "";
            int index = jump.indexOf("BV");
            if (index >= 0) {
                StringBuilder value = new StringBuilder();
                for (int i = index; i < jump.length(); i += 1) {
                    char ch = jump.charAt(i);
                    if (!Character.isLetterOrDigit(ch)) break;
                    value.append(ch);
                }
                bvid = value.toString();
            }
            String duration = ugc.optString("duration", "");
            out.put("bvid", bvid);
            out.put("aid", ugc.optLong("id_str", 0));
            out.put("cid", 0);
            out.put("mid", author == null ? 0 : author.optLong("mid", 0));
            out.put("title", strip(ugc.optString("title", "")));
            out.put("pic", https(ugc.optString("cover", "")));
            out.put("owner", name);
            out.put("duration", duration.isEmpty() ? "00:00" : duration);
            out.put("durationSec", parseDuration(duration));
            out.put("play", 0);
            out.put("playText", "");
            out.put("pubdate", author == null ? 0 : author.optLong("pub_ts", 0));
            out.put("meta", name);
        } catch (Throwable ignored) {}
        return out;
    }

    private JSONObject dynamicCommon(JSONObject common) {
        JSONObject out = new JSONObject();
        try {
            String head = strip(common.optString("head_text", ""));
            String desc = strip(common.optString("desc1", ""));
            String title = strip(common.optString("title", ""));
            out.put("title", title.isEmpty() ? desc : title);
            out.put("cover", https(common.optString("cover", "")));
            out.put("label", head.isEmpty() ? "相关动态" : head);
            out.put("url", https(common.optString("jump_url", "")));
        } catch (Throwable ignored) {}
        return out;
    }

    private JSONObject dynamicCommonVideo(JSONObject item, JSONObject common) {
        try {
            String jump = common.optString("jump_url", "");
            String bvid = "";
            int bv = jump.indexOf("BV");
            if (bv >= 0) {
                StringBuilder value = new StringBuilder();
                for (int i = bv; i < jump.length(); i += 1) {
                    char ch = jump.charAt(i);
                    if (!Character.isLetterOrDigit(ch)) break;
                    value.append(ch);
                }
                bvid = value.toString();
            }
            long aid = 0;
            int av = jump.indexOf("/av");
            if (av >= 0) {
                StringBuilder digits = new StringBuilder();
                for (int i = av + 3; i < jump.length(); i += 1) {
                    char ch = jump.charAt(i);
                    if (!Character.isDigit(ch)) break;
                    digits.append(ch);
                }
                try {
                    aid = Long.parseLong(digits.toString());
                } catch (Throwable ignored) {
                    aid = 0;
                }
            }
            if (bvid.isEmpty() && aid <= 0) return null;
            String title = strip(common.optString("title", ""));
            if (title.isEmpty()) title = strip(common.optString("desc1", ""));
            JSONObject archive = new JSONObject();
            archive.put("bvid", bvid);
            archive.put("aid", aid);
            archive.put("title", title.isEmpty() ? "视频" : title);
            archive.put("cover", common.optString("cover", ""));
            archive.put("duration_text", "");
            return dynamicVideo(item, archive);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private JSONObject dynamicArticle(JSONObject article) {
        JSONObject out = new JSONObject();
        try {
            long cvid = article.optLong("id", 0);
            String jump = article.optString("jump_url", "");
            if (cvid <= 0) {
                int index = jump.lastIndexOf("cv");
                if (index >= 0) {
                    StringBuilder digits = new StringBuilder();
                    for (int i = index + 2; i < jump.length(); i += 1) {
                        char ch = jump.charAt(i);
                        if (!Character.isDigit(ch)) break;
                        digits.append(ch);
                    }
                    try {
                        cvid = Long.parseLong(digits.toString());
                    } catch (Throwable ignored) {
                        cvid = 0;
                    }
                }
            }
            String cover = "";
            JSONArray covers = article.optJSONArray("covers");
            if (covers != null && covers.length() > 0) {
                cover = covers.optString(0, "");
            }
            if (cover.isEmpty()) cover = article.optString("cover", "");
            out.put("id", cvid);
            out.put("title", strip(article.optString("title", "")));
            out.put("summary", strip(article.optString("desc", "")));
            out.put("cover", https(cover));
            out.put("jumpUrl", https(jump));
        } catch (Throwable ignored) {}
        return out;
    }

    private JSONObject dynamicRow(JSONObject item) {
        return dynamicRow(item, 0);
    }

    private JSONObject dynamicRow(JSONObject item, int depth) {
        try {
            JSONObject modules = item.optJSONObject("modules");
            if (modules == null) return null;
            JSONObject basic = item.optJSONObject("basic");
            JSONObject author = modules.optJSONObject("module_author");
            JSONObject dynamic = modules.optJSONObject("module_dynamic");
            JSONObject desc = dynamic == null ? null : dynamic.optJSONObject("desc");
            JSONObject major = dynamic == null ? null : dynamic.optJSONObject("major");
            JSONObject row = new JSONObject();
            row.put("id", item.optString("id_str", ""));
            row.put("commentId", basic == null ? "" : basic.optString("comment_id_str", ""));
            row.put("commentType", basic == null ? 17 : basic.optInt("comment_type", 17));
            row.put("type", item.optString("type", ""));
            row.put("author", author == null ? "用户" : strip(author.optString("name", "用户")));
            row.put("avatar", https(author == null ? "" : author.optString("face", "")));
            row.put("mid", author == null ? 0 : author.optLong("mid", 0));
            row.put("time", author == null ? 0 : author.optLong("pub_ts", 0));
            String text = desc == null ? "" : strip(desc.optString("text", ""));
            JSONArray images = new JSONArray();
            JSONObject additional = dynamic == null ? null : dynamic.optJSONObject("additional");
            JSONObject archive = major == null ? null : major.optJSONObject("archive");
            JSONObject article = major == null ? null : major.optJSONObject("article");
            JSONObject ugc = additional == null ? null : additional.optJSONObject("ugc");
            JSONObject common = additional == null ? null : additional.optJSONObject("common");
            JSONObject majorCommon = major == null ? null : major.optJSONObject("common");
            boolean hasMajorCard = archive != null || article != null || ugc != null;
            if (common != null) {
                JSONObject sharedVideo = hasMajorCard ? null : dynamicCommonVideo(item, common);
                if (sharedVideo != null) {
                    row.put("kind", "video");
                    row.put("video", sharedVideo);
                } else {
                    row.put("link", dynamicCommon(common));
                }
            } else if (majorCommon != null && !hasMajorCard) {
                JSONObject sharedVideo = dynamicCommonVideo(item, majorCommon);
                if (sharedVideo != null) {
                    row.put("kind", "video");
                    row.put("video", sharedVideo);
                } else {
                    row.put("link", dynamicCommon(majorCommon));
                }
            }
            if (archive != null) {
                row.put("kind", "video");
                row.put("video", dynamicVideo(item, archive));
            } else if (article != null) {
                row.put("kind", "article");
                row.put("article", dynamicArticle(article));
            } else if (ugc != null) {
                row.put("kind", "video");
                row.put("video", dynamicUGCVideo(item, ugc));
            } else {
                JSONObject draw = major == null ? null : major.optJSONObject("draw");
                if (draw != null) {
                    JSONArray pictures = draw.optJSONArray("items");
                    if (pictures != null) {
                        for (int i = 0; i < Math.min(9, pictures.length()); i += 1) {
                            JSONObject picture = pictures.optJSONObject(i);
                            if (picture != null) images.put(https(picture.optString("src", "")));
                        }
                    }
                }
                JSONObject opus = major == null ? null : major.optJSONObject("opus");
                if (opus != null) {
                    JSONArray pictures = opus.optJSONArray("pics");
                    if (pictures != null) {
                        for (int i = 0; i < Math.min(9, pictures.length()); i += 1) {
                            JSONObject picture = pictures.optJSONObject(i);
                            if (picture != null) images.put(https(picture.optString("url", "")));
                        }
                    }
                    JSONObject summary = opus.optJSONObject("summary");
                    if (text.isEmpty() && summary != null) text = strip(summary.optString("text", ""));
                }
                row.put("kind", images.length() > 0 ? "image" : "text");
            }
            row.put("text", text);
            row.put("images", images);
            JSONObject stat = modules.optJSONObject("module_stat");
            JSONObject like = stat == null ? null : stat.optJSONObject("like");
            JSONObject comment = stat == null ? null : stat.optJSONObject("comment");
            row.put("likes", like == null ? 0 : like.optInt("count", 0));
            row.put("comments", comment == null ? 0 : comment.optInt("count", 0));
            JSONObject orig = item.optJSONObject("orig");
            if (orig != null && depth < 1) {
                JSONObject shared = dynamicRow(orig, depth + 1);
                if (shared != null) row.put("shared", shared);
            }
            if ("DYNAMIC_TYPE_FORWARD".equals(item.optString("type", ""))) {
                String kind = row.optString("kind", "");
                if (kind.isEmpty() || "text".equals(kind)) {
                    row.put("kind", "forward");
                }
            }
            return row;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int parseDuration(String text) {
        if (text == null || text.isEmpty()) return 0;
        String[] parts = text.split(":");
        int total = 0;
        try {
            for (String part : parts) total = total * 60 + Integer.parseInt(part.trim());
        } catch (Throwable ignored) {
            return 0;
        }
        return total;
    }

    private static String duration(int seconds) {
        int s = Math.max(0, seconds);
        int h = s / 3600;
        int m = (s % 3600) / 60;
        int r = s % 60;
        if (h > 0) return String.format(Locale.CHINA, "%d:%02d:%02d", h, m, r);
        return String.format(Locale.CHINA, "%02d:%02d", m, r);
    }

    private static String count(long n) {
        if (n >= 100000000L) return String.format(Locale.CHINA, "%.1f 亿", n / 100000000.0);
        if (n >= 10000L) return String.format(Locale.CHINA, "%.1f 万", n / 10000.0);
        return String.valueOf(n);
    }

    private static String qualityLabel(int quality) {
        switch (quality) {
            case 120: return "4K";
            case 116: return "1080P60";
            case 112: return "1080P+";
            case 80: return "1080P";
            case 74: return "720P60";
            case 64: return "720P";
            case 32: return "480P";
            case 16: return "360P";
            default: return quality + "P";
        }
    }

    private static String https(String url) {
        if (url == null) return "";
        if (url.startsWith("//")) return "https:" + url;
        if (url.startsWith("http://")) return "https://" + url.substring(7);
        return url;
    }

    private static String strip(String html) {
        if (html == null) return "";
        String text = html.replaceAll("<[^>]+>", "");
        return text.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ");
    }

    private static JSONObject error(Throwable error) {
        JSONObject out = new JSONObject();
        try {
            out.put("ok", false);
            out.put("error", error == null ? "unknown"
                : (error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()));
        } catch (Throwable ignored) {}
        return out;
    }
}
