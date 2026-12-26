package com.biibiagent.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.media.MediaDataSource;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Executes the chat Agent's tools on Android using the app's Bilibili session
 * (CookieStore / BiliApi / BiliExtras), local workspace and OpenCode Go for
 * the tools that make their own LLM calls (video_keywords / analyze_taste).
 */
final class AgentToolkit {
    private static final String UA =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36";
    // 6x5 contact sheet tuned to DeepSeek's ~1300x1300 (1.69M pixel) image
    // preprocessing budget: 6*316 x 5*178 = 1896x890 = 1,687,440 pixels.
    private static final int SHEET_COLS = 6;
    private static final int SHEET_ROWS = 5;
    private static final int SHEET_FRAMES = SHEET_COLS * SHEET_ROWS;
    private static final int CELL_W = 316;
    private static final int CELL_H = 178;
    private static final int WATCH_CLIP_MAX_SHEETS = 6;
    private static final int WATCH_CLIP_MAX_INTERVAL_S = 600;
    // Shared across watch_clip calls so one call can extract several sheets in
    // parallel without exceeding the device's decoder budget (6 retrievers max).
    private static final ExecutorService SHEET_POOL = Executors.newFixedThreadPool(6, new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread thread = new Thread(r, "bibi-sheet");
            thread.setDaemon(true);
            return thread;
        }
    });
    private static final String TAG = "BiiBiiAgentToolkit";
    private static final int MEDIA_RANGE_BLOCK = 512 * 1024;
    private static final int MEDIA_RANGE_MEM_BLOCKS = 24;
    private static final int MEDIA_RANGE_DISK_MAX_FILES = 140;
    private static final int MEDIA_RANGE_DISK_KEEP_FILES = 100;
    private static final long MEDIA_URL_TTL_MS = 5 * 60 * 1000L;

    private static final class CachedMediaUrl {
        String url;
        long expiresAt;
    }

    private final Map<String, CachedMediaUrl> mediaUrlCache = new HashMap<>();
    private final Object mediaUrlLock = new Object();
    private long lastRangePruneAt;
    private final Object wbiLock = new Object();
    private String cachedWbiKey = "";
    private long cachedWbiAt;

    private final Context context;
    private final AgentStore store;
    private final CookieStore cookies;
    private final BiliApi api;
    private final BiliExtras extras;
    private final OkHttpClient plainHttp = new OkHttpClient.Builder()
        .connectTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .writeTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build();
    private final OkHttpClient downloadHttp = new OkHttpClient.Builder()
        .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(90, java.util.concurrent.TimeUnit.SECONDS)
        .writeTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build();
    private final OkHttpClient rangeHttp = new OkHttpClient.Builder()
        .connectTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(25, java.util.concurrent.TimeUnit.SECONDS)
        .writeTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build();

    AgentToolkit(Context context, AgentStore store, CookieStore cookies, BiliApi api, BiliExtras extras) {
        this.context = context.getApplicationContext();
        ProviderStore.init(this.context);
        this.store = store;
        this.cookies = cookies;
        this.api = api;
        this.extras = extras;
    }

    // ------------------------------------------------------------ entrypoint

    AgentModels.ToolOutcome execute(String name, JSONObject args, AgentModels.ToolState state,
                                    AgentModels.Chat chat) throws Exception {
        if (args == null) args = new JSONObject();
        String tool = name == null ? "" : name;
        switch (tool) {
            case "list_videos":
                return listVideos(args);
            case "search_videos":
                return searchVideos(args);
            case "search_users":
                return searchUsers(args);
            case "open_video":
                return openVideo(state, args);
            case "subtitles":
                return subtitles(state, args);
            case "danmaku":
                return danmaku(state, args);
            case "comments":
                return comments(state, args);
            case "watch_clip":
                return watchClip(state, args, chat);
            case "video_keywords":
                return videoKeywords(state, args);
            case "make_poster":
                return makePoster(state, args, chat);
            case "video_peaks":
                return videoPeaks(state, args);
            case "related_videos":
                return relatedVideos(state, args);
            case "search_in_video":
                return searchInVideo(state, args);
            case "browse":
                return browse(args);
            case "up_info":
                return upInfo(state, args);
            case "up_videos":
                return upVideos(state, args);
            case "history":
                return history(args);
            case "favorites":
                return favorites(args);
            case "favorites_manage":
                return favoritesManage(args);
            case "favorite":
                return favorite(state, args);
            case "favorites_assign":
                return favoritesAssign(state, args);
            case "favorites_audit":
                return favoritesAudit(args);
            case "dynamic":
                return dynamic(args);
            case "messages":
                return messages();
            case "dm_sessions":
                return dmSessions(args);
            case "dm_thread":
                return dmThread(args);
            case "dm_send":
                return dmSend(args);
            case "my_followings":
                return myFollowings(args);
            case "collect":
                return collect(state, args);
            case "follow":
                return follow(state, args);
            case "wait":
                return waitTool(args);
            case "web_search":
                return webSearch(args);
            case "analyze_taste":
                return analyzeTaste();
            case "watch_stats":
                return watchStats(args);
            case "profile_knowledge_add":
                return knowledgeAdd("profile", "profile_knowledge_add", args);
            case "profile_knowledge_update":
                return knowledgeUpdate("profile", "profile_knowledge_update", args);
            case "profile_knowledge_delete":
                return knowledgeDelete("profile", "profile_knowledge_delete", args);
            case "video_knowledge_add":
                return knowledgeAdd("video", "video_knowledge_add", args);
            case "video_knowledge_update":
                return knowledgeUpdate("video", "video_knowledge_update", args);
            case "video_knowledge_delete":
                return knowledgeDelete("video", "video_knowledge_delete", args);
            case "workspace_list":
                return workspaceList(state, args, chat);
            case "workspace_read":
                return workspaceRead(state, args, chat);
            case "workspace_write":
                return workspaceWrite(state, args, chat);
            case "workspace_mkdir":
                return workspaceMkdir(state, args, chat);
            default:
                throw new IllegalArgumentException("未知工具：" + tool);
        }
    }

    static boolean isRetryable(String name) {
        if (name == null) return false;
        switch (name) {
            case "list_videos":
            case "open_video":
            case "subtitles":
            case "danmaku":
            case "comments":
            case "watch_clip":
            case "search_videos":
            case "search_users":
            case "browse":
            case "up_info":
            case "up_videos":
            case "related_videos":
            case "search_in_video":
            case "video_peaks":
            case "history":
            case "favorites":
            case "favorites_audit":
            case "dynamic":
            case "messages":
            case "dm_sessions":
            case "dm_thread":
            case "my_followings":
            case "web_search":
            case "watch_stats":
                return true;
            default:
                return false;
        }
    }

    static JSONObject parseArgs(String raw) {
        if (raw == null || raw.trim().isEmpty()) return new JSONObject();
        try {
            return parseArgsLenient(raw);
        } catch (Throwable first) {
            try {
                return new JSONObject(repairTruncatedJson(repairUnescapedJsonQuotes(raw)));
            } catch (Throwable second) {
                throw new IllegalArgumentException("工具参数不是 JSON：" + messageOf(second));
            }
        }
    }

    /**
     * Parse strict JSON, retrying after escaping unescaped inner double quotes and
     * raw control characters. Unlike parseArgs it never closes a truncated object.
     */
    static JSONObject parseArgsLenient(String raw) {
        if (raw == null || raw.trim().isEmpty()) return new JSONObject();
        try {
            return new JSONObject(raw);
        } catch (Throwable first) {
            try {
                return new JSONObject(repairUnescapedJsonQuotes(raw));
            } catch (Throwable second) {
                throw new IllegalArgumentException("工具参数不是合法 JSON（可能输出被截断或含未转义引号）");
            }
        }
    }

    /**
     * Escape double quotes/newlines that appear inside JSON string values without
     * a backslash (common in Chinese text such as 做"咕"音). Quotes that are
     * followed by structural punctuation remain closing quotes.
     */
    static String repairUnescapedJsonQuotes(String raw) {
        if (raw == null) return "";
        StringBuilder out = new StringBuilder(raw.length() + 16);
        boolean inString = false;
        boolean escaped = false;
        int n = raw.length();
        for (int i = 0; i < n; i += 1) {
            char ch = raw.charAt(i);
            if (inString) {
                if (escaped) {
                    out.append(ch);
                    escaped = false;
                    continue;
                }
                if (ch == '\\') {
                    out.append(ch);
                    escaped = true;
                    continue;
                }
                if (ch == '"') {
                    int j = i + 1;
                    while (j < n && Character.isWhitespace(raw.charAt(j))) j += 1;
                    char next = j < n ? raw.charAt(j) : '\0';
                    if (next == ',' || next == '}' || next == ']' || next == ':' || next == '\0') {
                        inString = false;
                        out.append(ch);
                    } else {
                        out.append("\\\"");
                    }
                    continue;
                }
                if (ch == '\n') {
                    out.append("\\n");
                    continue;
                }
                if (ch == '\r') {
                    out.append("\\r");
                    continue;
                }
                if (ch == '\t') {
                    out.append("\\t");
                    continue;
                }
                out.append(ch);
            } else {
                if (ch == '"') inString = true;
                out.append(ch);
            }
        }
        return out.toString();
    }

    /** Close open strings/containers in a JSON object cut off by the output limit. */
    static String repairTruncatedJson(String raw) {
        StringBuilder out = new StringBuilder();
        boolean inString = false;
        boolean escaped = false;
        StringBuilder braces = new StringBuilder();
        for (int i = 0; i < raw.length(); i += 1) {
            char ch = raw.charAt(i);
            out.append(ch);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (ch == '\\') {
                    escaped = true;
                } else if (ch == '"') {
                    inString = false;
                }
                continue;
            }
            if (ch == '"') inString = true;
            else if (ch == '{' || ch == '[') braces.append(ch);
            else if ((ch == '}' || ch == ']') && braces.length() > 0) braces.setLength(braces.length() - 1);
        }
        if (escaped) {
            out.append('\\');
            out.append('"');
        } else if (inString) {
            out.append('"');
        }
        String trimmed = out.toString().trim();
        if (trimmed.endsWith(":") || trimmed.endsWith(",")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1).trim();
        }
        StringBuilder result = new StringBuilder(trimmed);
        for (int i = braces.length() - 1; i >= 0; i -= 1) {
            result.append(braces.charAt(i) == '{' ? '}' : ']');
        }
        return result.toString();
    }

    // -------------------------------------------------------------- utilities

    /** Null-safe string reader (org.json optString turns JSON null into "null"). */
    static String s(JSONObject obj, String key, String fallback) {
        if (obj == null || !obj.has(key) || obj.isNull(key)) return fallback;
        String value = obj.optString(key, fallback);
        return value == null ? fallback : value;
    }

    static String s(JSONObject obj, String key) {
        return s(obj, key, "");
    }

    static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    static String messageOf(Throwable error) {
        if (error == null) return "未知错误";
        String message = error.getMessage();
        return message == null || message.isEmpty() ? error.getClass().getSimpleName() : message;
    }

    private static AgentModels.ToolOutcome outcome(JSONObject output, String summary) {
        AgentModels.ToolOutcome out = new AgentModels.ToolOutcome();
        out.content = AgentModels.pretty(output);
        out.output = out.content;
        out.summary = summary == null ? "" : summary;
        return out;
    }

    private static String form(String... pairs) throws Exception {
        StringBuilder body = new StringBuilder();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            if (body.length() > 0) body.append('&');
            body.append(URLEncoder.encode(pairs[i], "UTF-8"));
            body.append('=');
            body.append(URLEncoder.encode(pairs[i + 1] == null ? "" : pairs[i + 1], "UTF-8"));
        }
        return body.toString();
    }

    private static String joinIds(Set<Long> ids) {
        StringBuilder out = new StringBuilder();
        for (Long id : ids) {
            if (out.length() > 0) out.append(',');
            out.append(id);
        }
        return out.toString();
    }

    private static JSONArray idsJson(Set<Long> ids) {
        JSONArray array = new JSONArray();
        for (Long id : ids) array.put(id);
        return array;
    }

    private static String https(String url) {
        if (url == null) return "";
        if (url.startsWith("//")) return "https:" + url;
        if (url.startsWith("http://")) return "https://" + url.substring(7);
        return url;
    }

    private static String stripHtml(String html) {
        if (html == null) return "";
        String text = html.replaceAll("<[^>]+>", "");
        return text.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").trim();
    }

    private static String ymd(long ts) {
        if (ts <= 0) return "未知";
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(ts * 1000L));
    }

    private static int durationSeconds(String text) {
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

    private String aiKey() {
        ProviderStore.Config config = ProviderStore.active(context);
        return config == null || config.apiKey == null ? "" : config.apiKey.trim();
    }

    private String aiModel() {
        return ProviderStore.modelId(context);
    }

    private JSONObject callJson(String url) throws Exception {
        String raw = cookies.request(url, null, null);
        if (raw == null || raw.trim().isEmpty()) throw new IllegalStateException("接口无响应");
        return new JSONObject(raw);
    }

    private JSONObject callJson(String url, Map<String, String> headers) throws Exception {
        String raw = cookies.request(url, headers, null);
        if (raw == null || raw.trim().isEmpty()) throw new IllegalStateException("接口无响应");
        return new JSONObject(raw);
    }

    private JSONObject postForm(String url, String body) throws Exception {
        Map<String, String> headers = new HashMap<>();
        headers.put("Origin", "https://www.bilibili.com");
        headers.put("Referer", "https://www.bilibili.com/");
        String raw = cookies.request(url, headers, "POST", body);
        if (raw == null || raw.trim().isEmpty()) throw new IllegalStateException("接口无响应");
        return new JSONObject(raw);
    }

    private static String apiMessage(JSONObject json, String fallback) {
        int code = json == null ? -1 : json.optInt("code", -1);
        String message = json == null ? fallback : s(json, "message", fallback);
        if (code == -101 || code == -400) return "需要先登录 B 站账号：" + message;
        return message;
    }

    private void requireLogin() {
        if (!cookies.loggedIn()) throw new IllegalStateException("需要先登录 B 站账号");
    }

    private void requireWrite() {
        requireLogin();
        if (csrf().isEmpty()) throw new IllegalStateException("登录状态缺少 csrf（bili_jct），请重新登录");
    }

    private String csrf() {
        String token = cookies.get("bili_jct");
        return token == null ? "" : token.trim();
    }

    private long accountMid() {
        try {
            JSONObject json = callJson("https://api.bilibili.com/x/web-interface/nav");
            JSONObject data = json.optJSONObject("data");
            if (data != null && data.optLong("mid", 0) > 0) return data.optLong("mid", 0);
        } catch (Throwable ignored) {
        }
        try {
            return Long.parseLong(cookies.get("DedeUserID"));
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private String resolveBvid(JSONObject args, AgentModels.ToolState state, String tool) {
        String bvid = s(args, "bvid", "").trim();
        if (bvid.isEmpty() && state != null) bvid = state.openedBvid == null ? "" : state.openedBvid;
        if (bvid.isEmpty() && tool != null) throw new IllegalStateException(tool + " 需要 bvid 或当前打开的视频");
        return bvid;
    }

    // ------------------------------------------------------- video info/cues

    private JSONObject fetchView(String bvid) throws Exception {
        if (bvid == null || bvid.trim().isEmpty()) throw new IllegalArgumentException("缺少 bvid");
        String id = bvid.trim();
        JSONObject json = callJson("https://api.bilibili.com/x/web-interface/view?bvid="
            + URLEncoder.encode(id, "UTF-8"));
        int code = json.optInt("code", -1);
        JSONObject data = json.optJSONObject("data");
        if (code != 0 || data == null) {
            throw new IllegalStateException("读取视频信息失败：" + apiMessage(json, "视频不存在或不可用"));
        }
        JSONObject owner = data.optJSONObject("owner");
        JSONObject stat = data.optJSONObject("stat");
        JSONObject dimension = data.optJSONObject("dimension");
        String returnedBvid = s(data, "bvid", id).trim();
        if (!returnedBvid.isEmpty() && !returnedBvid.equals(id)) {
            throw new IllegalStateException("视频信息不匹配：请求 " + id + "，返回 " + returnedBvid);
        }
        long aid = data.optLong("aid", 0);
        long cid = data.optLong("cid", 0);
        JSONArray pages = new JSONArray();
        JSONArray rawPages = data.optJSONArray("pages");
        if (rawPages != null) {
            for (int i = 0; i < rawPages.length(); i += 1) {
                JSONObject page = rawPages.optJSONObject(i);
                if (page == null) continue;
                if (cid <= 0) cid = page.optLong("cid", 0);
                JSONObject row = new JSONObject();
                row.put("cid", page.optLong("cid", 0));
                row.put("page", page.optInt("page", i + 1));
                row.put("title", stripHtml(s(page, "part", "")));
                row.put("duration", page.optInt("duration", 0));
                pages.put(row);
            }
        }
        long upMid = owner == null ? 0 : owner.optLong("mid", 0);
        String upName = owner == null ? "" : stripHtml(s(owner, "name", "UP 主"));
        String upFace = owner == null ? "" : https(s(owner, "face", ""));
        int durationS = data.optInt("duration", 0);
        String desc = stripHtml(s(data, "desc", ""));

        JSONObject out = new JSONObject();
        out.put("bvid", s(data, "bvid", id));
        out.put("aid", aid);
        out.put("cid", cid);
        out.put("title", stripHtml(s(data, "title", "")));
        out.put("description", AgentModels.clip(desc, 4000));
        out.put("desc", AgentModels.clip(desc, 1200));
        out.put("category", s(data, "tname", ""));
        out.put("tname", s(data, "tname", ""));
        out.put("cover", https(s(data, "pic", "")));
        out.put("duration", AgentModels.mmss(durationS));
        out.put("duration_s", durationS);
        out.put("pub_ts", data.optLong("pubdate", 0));
        out.put("pub_date", ymd(data.optLong("pubdate", 0)));
        JSONObject resolution = new JSONObject();
        resolution.put("width", dimension == null ? 0 : dimension.optInt("width", 0));
        resolution.put("height", dimension == null ? 0 : dimension.optInt("height", 0));
        out.put("resolution", resolution);
        JSONObject up = new JSONObject();
        up.put("mid", upMid);
        up.put("name", upName);
        up.put("face", upFace);
        out.put("up", up);
        out.put("up_name", upName);
        out.put("up_mid", upMid);
        JSONObject stats = new JSONObject();
        stats.put("view", stat == null ? 0 : stat.optLong("view", 0));
        stats.put("danmaku", stat == null ? 0 : stat.optLong("danmaku", 0));
        stats.put("like", stat == null ? 0 : stat.optLong("like", 0));
        stats.put("coin", stat == null ? 0 : stat.optLong("coin", 0));
        stats.put("favorite", stat == null ? 0 : stat.optLong("favorite", 0));
        stats.put("reply", stat == null ? 0 : stat.optLong("reply", 0));
        stats.put("share", stat == null ? 0 : stat.optLong("share", 0));
        out.put("stats", stats);
        out.put("view", stat == null ? 0 : stat.optLong("view", 0));
        out.put("pages", pages);
        long seasonId = data.optLong("season_id", 0);
        JSONObject season = data.optJSONObject("season");
        if (seasonId > 0 || season != null) {
            JSONObject seasonOut = new JSONObject();
            seasonOut.put("id", seasonId);
            seasonOut.put("title", season == null ? "" : stripHtml(s(season, "title", "")));
            out.put("season", seasonOut);
        }
        return out;
    }

    private String wbiKey() {
        long now = System.currentTimeMillis();
        synchronized (wbiLock) {
            if (!cachedWbiKey.isEmpty() && now - cachedWbiAt < 6L * 60L * 60L * 1000L) {
                return cachedWbiKey;
            }
        }
        try {
            String raw = cookies.request("https://api.bilibili.com/x/web-interface/nav", null, null);
            JSONObject json = new JSONObject(raw);
            JSONObject data = json.optJSONObject("data");
            JSONObject wbi = data == null ? null : data.optJSONObject("wbi_img");
            if (wbi != null) {
                String key = WbiSigner.mixinKey(wbi.optString("img_url", ""), wbi.optString("sub_url", ""));
                if (!key.isEmpty()) {
                    synchronized (wbiLock) {
                        cachedWbiKey = key;
                        cachedWbiAt = System.currentTimeMillis();
                    }
                    return key;
                }
            }
        } catch (Throwable error) {
            Log.w(TAG, "wbi keys failed: " + messageOf(error));
        }
        synchronized (wbiLock) {
            return cachedWbiKey;
        }
    }

    /**
     * Bilibili's unsigned /x/player/v2 sometimes returns a random, unrelated
     * AI subtitle file (server-side track mix-up). The WBI-signed
     * /x/player/wbi/v2 route returns the stable track bound to this video.
     */
    private JSONObject fetchPlayerSubtitle(String bvid, long cid) throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 2; attempt += 1) {
            String key = wbiKey();
            if (key.isEmpty()) {
                last = new IllegalStateException("缺少 WBI 签名密钥");
            } else {
                try {
                    TreeMap<String, String> params = new TreeMap<>();
                    params.put("bvid", bvid);
                    params.put("cid", String.valueOf(cid));
                    String url = "https://api.bilibili.com/x/player/wbi/v2?" + WbiSigner.sign(params, key);
                    JSONObject json = callJson(url);
                    int code = json.optInt("code", -1);
                    if (code == 0) return json;
                    last = new IllegalStateException(apiMessage(json, "读取字幕接口失败：" + code));
                } catch (Exception error) {
                    last = error;
                }
            }
            synchronized (wbiLock) {
                cachedWbiKey = "";
                cachedWbiAt = 0;
            }
        }
        throw last == null ? new IllegalStateException("读取字幕接口失败") : last;
    }

    private List<AgentModels.VideoCue> fetchCues(String bvid, long cid, long durationS) {
        List<AgentModels.VideoCue> cues = new ArrayList<>();
        if (cid <= 0) return cues;
        try {
            JSONObject json = fetchPlayerSubtitle(bvid, cid);
            JSONObject data = json.optJSONObject("data");
            JSONObject subtitle = data == null ? null : data.optJSONObject("subtitle");
            JSONArray list = subtitle == null ? null : subtitle.optJSONArray("subtitles");
            if (list == null) return cues;
            JSONObject chosen = null;
            int bestScore = -1;
            for (int i = 0; i < list.length(); i += 1) {
                JSONObject row = list.optJSONObject(i);
                if (row == null) continue;
                String subUrl = s(row, "subtitle_url", "");
                if (subUrl.isEmpty()) continue;
                String lan = s(row, "lan", "").toLowerCase(Locale.ROOT);
                boolean ai = lan.startsWith("ai-") || subUrl.contains("ai_subtitle");
                boolean chinese = lan.contains("zh") || lan.contains("cmn");
                int score;
                if (chinese && !ai) score = 40;
                else if (chinese) score = 30;
                else if (!ai) score = 10;
                else score = 5;
                if (score > bestScore) {
                    bestScore = score;
                    chosen = row;
                }
            }
            if (chosen == null) return cues;
            String subUrl = https(s(chosen, "subtitle_url", ""));
            if (subUrl.isEmpty()) return cues;
            String lan = s(chosen, "lan", "").toLowerCase(Locale.ROOT);
            boolean aiTrack = lan.startsWith("ai-") || subUrl.contains("ai_subtitle");
            boolean chineseTrack = lan.contains("zh") || lan.contains("cmn");
            // Chinese Bilibili AI subtitle URLs embed "<aid><cid>" in the file name.
            // Reject a Chinese track that does not belong to this exact video part
            // before it can feed another video's speech into the analysis. Other
            // language AI tracks use opaque hash names and rely on duration checks.
            if (aiTrack && chineseTrack && !subUrl.contains(String.valueOf(cid))) {
                Log.w(TAG, "reject foreign ai subtitle bvid=" + bvid + " cid=" + cid);
                return cues;
            }
            String raw = plainGet(subUrl);
            JSONObject subJson = new JSONObject(raw);
            JSONArray body = subJson.optJSONArray("body");
            if (body == null) return cues;
            double maxTo = 0;
            List<AgentModels.VideoCue> parsed = new ArrayList<>();
            for (int i = 0; i < body.length() && parsed.size() < 8000; i += 1) {
                JSONObject row = body.optJSONObject(i);
                if (row == null) continue;
                double from = row.optDouble("from", 0);
                double to = row.optDouble("to", 0);
                String text = stripHtml(s(row, "content", "")).replace('\n', ' ').trim();
                if (!text.isEmpty() && to > from) {
                    parsed.add(new AgentModels.VideoCue(from, to, text));
                    if (to > maxTo) maxTo = to;
                }
            }
            // Defense in depth for the rare Bilibili-side wrong mapping: an AI
            // track generated for this video cannot run beyond its duration.
            if (aiTrack && durationS > 0 && maxTo > durationS + 5.0) {
                Log.w(TAG, "reject mismatched ai subtitle bvid=" + bvid + " cid=" + cid
                    + " max_to=" + String.format(Locale.US, "%.1f", maxTo) + " duration=" + durationS);
                return cues;
            }
            return parsed;
        } catch (Throwable error) {
            Log.w(TAG, "subtitles fetch failed bvid=" + bvid + " cid=" + cid + ": " + messageOf(error));
        }
        return cues;
    }

    /** Package-private helpers shared with the AI sidebar runtime. */
    JSONObject sidebarVideoView(String bvid) throws Exception {
        return fetchView(bvid);
    }

    List<AgentModels.VideoCue> sidebarVideoCues(String bvid, long cid) {
        return fetchCues(bvid, cid, 0);
    }

    List<AgentModels.VideoCue> sidebarVideoCues(String bvid, long cid, long durationS) {
        return fetchCues(bvid, cid, durationS);
    }

    JSONArray sidebarDanmaku(long cid) throws Exception {
        return loadDanmaku(cid);
    }

    byte[] sidebarPreviewFrameJpeg(String bvid, long cid, double startS, int width) throws Exception {
        String id = bvid == null ? "" : bvid.trim();
        if (id.isEmpty() || cid <= 0) throw new IllegalStateException("缺少视频信息");
        double safeStart = Double.isFinite(startS) ? Math.max(0.0, startS) : 0.0;
        long atMs = Math.round(safeStart * 1000.0);
        String url = progressiveUrl(id, cid);
        Bitmap frame = extractFrameAt(id, cid, url, atMs);
        try {
            int targetW = Math.max(64, width);
            int fw = Math.max(1, frame.getWidth());
            int fh = Math.max(1, frame.getHeight());
            Bitmap scaled = frame;
            if (fw > targetW) {
                int targetH = Math.max(1, Math.round(fh * (targetW / (float) fw)));
                scaled = Bitmap.createScaledBitmap(frame, targetW, targetH, true);
            }
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                scaled.compress(Bitmap.CompressFormat.JPEG, 78, out);
                return out.toByteArray();
            } finally {
                if (scaled != frame) {
                    try {
                        scaled.recycle();
                    } catch (Throwable ignored) {
                    }
                }
            }
        } finally {
            try {
                frame.recycle();
            } catch (Throwable ignored) {
            }
        }
    }

    private Map<String, String> mediaHeaders(String bvid) {
        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", UA);
        headers.put("Referer", "https://www.bilibili.com/video/" + bvid);
        String cookieHeader = cookies.header();
        if (cookieHeader != null && !cookieHeader.isEmpty()) headers.put("Cookie", cookieHeader);
        return headers;
    }

    private Bitmap extractFrameAt(String bvid, long cid, String url, long atMs) throws Exception {
        RangeMediaDataSource range = new RangeMediaDataSource(bvid, cid, url);
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(range);
            Bitmap frame = null;
            try {
                frame = mmr.getFrameAtTime(atMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST);
            } catch (Throwable ignored) {
            }
            if (frame == null) {
                try {
                    frame = mmr.getFrameAtTime(atMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                } catch (Throwable ignored) {
                }
            }
            if (frame != null) {
                pruneMediaRangeCache();
                return frame;
            }
        } catch (Throwable error) {
            Log.w(TAG, "range preview frame failed bvid=" + bvid + ": " + error.getMessage());
        } finally {
            try {
                mmr.release();
            } catch (Throwable ignored) {
            }
            try {
                range.close();
            } catch (Throwable ignored) {
            }
        }
        // Legacy fallback: remote URL retriever or full local download.
        mmr = new MediaMetadataRetriever();
        try {
            try {
                mmr.setDataSource(url, mediaHeaders(bvid));
            } catch (Throwable networkError) {
                File media = ensureMediaFile(bvid, cid, url);
                mmr.setDataSource(media.getAbsolutePath());
            }
            Bitmap frame = null;
            try {
                frame = mmr.getFrameAtTime(atMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST);
            } catch (Throwable ignored) {
            }
            if (frame == null) {
                try {
                    frame = mmr.getFrameAtTime(atMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                } catch (Throwable ignored) {
                }
            }
            if (frame == null) throw new IllegalStateException("没有可用的视频流，无法生成预览图");
            return frame;
        } finally {
            try {
                mmr.release();
            } catch (Throwable ignored) {
            }
        }
    }

    private AgentModels.ToolOutcome openVideo(AgentModels.ToolState state, JSONObject args) throws Exception {
        String bvid = s(args, "bvid", "").trim();
        if (bvid.isEmpty() && state != null) bvid = state.openedBvid == null ? "" : state.openedBvid.trim();
        if (bvid.isEmpty()) throw new IllegalStateException("open_video 需要 bvid");
        JSONObject view = fetchView(bvid);
        long cid = view.optLong("cid", 0);
        List<AgentModels.VideoCue> cues = fetchCues(bvid, cid, view.optLong("duration_s", 0));
        view.put("subtitle_source", cues.isEmpty() ? "none" : "official");
        view.put("subtitle_cues", cues.size());
        if (state != null) {
            state.openedBvid = bvid;
            state.openedTitle = view.optString("title", "");
            state.openedAid = view.optLong("aid", 0);
            state.openedCid = cid;
            state.openedDurationS = view.optLong("duration_s", 0);
            JSONObject up = view.optJSONObject("up");
            state.openedUpMid = up == null ? 0 : up.optLong("mid", 0);
            state.openedUpName = up == null ? "" : up.optString("name", "");
            state.openedCues = cues;
        }
        String summary = AgentModels.clip(view.optString("title", ""), 40) + " · "
            + AgentModels.mmss(view.optLong("duration_s", 0));
        return outcome(view, summary);
    }

    private AgentModels.ToolOutcome subtitles(AgentModels.ToolState state, JSONObject args) throws Exception {
        String bvid = resolveBvid(args, state, "subtitles");
        long durationS;
        List<AgentModels.VideoCue> cues;
        if (state != null && bvid.equals(state.openedBvid)) {
            durationS = state.openedDurationS;
            cues = state.openedCues;
            if (cues == null || cues.isEmpty()) {
                // Chat state keeps the opened video id across turns; subtitle cues
                // are fetched lazily when a new turn asks for them again.
                cues = fetchCues(bvid, state.openedCid, durationS);
                state.openedCues = new ArrayList<>(cues);
            }
        } else {
            JSONObject view = fetchView(bvid);
            durationS = view.optLong("duration_s", 0);
            cues = fetchCues(bvid, view.optLong("cid", 0), durationS);
        }
        long startS = Math.max(0, args.optLong("start_s", 0));
        if (startS > durationS) startS = durationS;
        long windowS = clamp(args.optInt("window_s", 120), 10, 600);
        long endS = Math.min(durationS, startS + windowS);
        JSONArray items = new JSONArray();
        int budget = 12000;
        int used = 0;
        boolean truncated = false;
        long nextStart = endS;
        if (cues != null) {
            for (AgentModels.VideoCue cue : cues) {
                if (cue.endS > startS && cue.startS < endS) {
                    JSONObject row = new JSONObject();
                    row.put("at", AgentModels.mmss((long) Math.max(0, cue.startS)));
                    row.put("start_s", Math.round(cue.startS * 10.0) / 10.0);
                    row.put("end_s", Math.round(cue.endS * 10.0) / 10.0);
                    row.put("text", AgentModels.clip(cue.text, 300));
                    int size = row.toString().length() + 1;
                    if (items.length() > 0 && used + size > budget) {
                        truncated = true;
                        long boundary = (long) Math.ceil(cue.startS);
                        nextStart = Math.max(startS + 1, Math.min(endS, boundary));
                        break;
                    }
                    items.put(row);
                    used += size;
                }
            }
        }
        boolean hasMore = truncated || endS < durationS;
        long next = truncated ? nextStart : (endS < durationS ? endS : durationS);
        JSONObject out = new JSONObject();
        out.put("bvid", bvid);
        out.put("subtitle_source", cues == null || cues.isEmpty() ? "none" : "official");
        out.put("start_s", startS);
        out.put("end_s", endS);
        out.put("window_s", windowS);
        out.put("count", items.length());
        out.put("truncated", truncated);
        out.put("has_more", hasMore);
        out.put("next_start_s", next);
        out.put("cues", items);
        String summary = "字幕 " + AgentModels.mmss(startS) + "–" + AgentModels.mmss(endS)
            + " · " + items.length() + " 句" + (hasMore ? " · 还有下一段" : "")
            + (truncated ? " · 输出较长已截断，从 next_start_s 继续" : "");
        return outcome(out, summary);
    }

    private JSONArray loadDanmaku(long cid) throws Exception {
        JSONObject json = api.danmaku(cid);
        if (json == null || !json.optBoolean("ok", false)) {
            throw new IllegalStateException("读取弹幕失败：" + (json == null ? "接口无响应" : s(json, "error", "接口无响应")));
        }
        JSONArray items = json.optJSONArray("items");
        return items == null ? new JSONArray() : items;
    }

    private static List<JSONObject> windowDanmaku(JSONArray rows, double startS, double endS) {
        List<JSONObject> list = new ArrayList<>();
        if (rows == null) return list;
        for (int i = 0; i < rows.length(); i += 1) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            double t = row.optDouble("t", 0);
            if (t >= startS && t < endS) list.add(row);
        }
        Collections.sort(list, new Comparator<JSONObject>() {
            @Override
            public int compare(JSONObject a, JSONObject b) {
                return Double.compare(a.optDouble("t", 0), b.optDouble("t", 0));
            }
        });
        return list;
    }

    private AgentModels.ToolOutcome danmaku(AgentModels.ToolState state, JSONObject args) throws Exception {
        String bvid = resolveBvid(args, state, "danmaku");
        long cid;
        long durationS;
        if (state != null && bvid.equals(state.openedBvid)) {
            cid = state.openedCid;
            durationS = state.openedDurationS;
        } else {
            JSONObject view = fetchView(bvid);
            cid = view.optLong("cid", 0);
            durationS = view.optLong("duration_s", 0);
        }
        long startS = Math.max(0, args.optLong("start_s", 0));
        if (startS > durationS) startS = durationS;
        long windowS = clamp(args.optInt("window_s", 120), 10, 600);
        long endS = Math.min(durationS, startS + windowS);
        int limit = clamp(args.optInt("limit", 160), 1, 300);
        List<JSONObject> rows = windowDanmaku(loadDanmaku(cid), startS, endS);
        int total = rows.size();
        JSONArray items = new JSONArray();
        double step = total > limit ? total / (double) limit : 1.0;
        int added = 0;
        int budget = 12000;
        int used = 0;
        boolean truncated = false;
        long nextStart = endS;
        for (int i = 0; added < limit && (total <= limit ? i < total : i < limit); i += 1) {
            int index = total <= limit ? i : (int) Math.floor(i * step);
            if (index >= total) break;
            JSONObject row = rows.get(index);
            String text = AgentModels.clip(s(row, "text", "").trim(), 160);
            if (text.isEmpty()) continue;
            double t = row.optDouble("t", 0);
            JSONObject item = new JSONObject();
            item.put("at_s", Math.round(t * 10.0) / 10.0);
            item.put("at", AgentModels.mmss((long) t));
            item.put("text", text);
            int size = item.toString().length() + 1;
            if (items.length() > 0 && used + size > budget) {
                truncated = true;
                long boundary = (long) Math.ceil(t);
                nextStart = Math.max(startS + 1, Math.min(endS, boundary));
                break;
            }
            items.put(item);
            used += size;
            added += 1;
        }
        boolean hasMore = truncated || endS < durationS;
        long next = truncated ? nextStart : (endS < durationS ? endS : durationS);
        JSONObject out = new JSONObject();
        out.put("bvid", bvid);
        out.put("start_s", startS);
        out.put("end_s", endS);
        out.put("window_s", windowS);
        out.put("total", total);
        out.put("count", items.length());
        out.put("truncated", truncated);
        out.put("has_more", hasMore);
        out.put("next_start_s", next);
        out.put("danmaku", items);
        String summary = "弹幕 " + AgentModels.mmss(startS) + "–" + AgentModels.mmss(endS)
            + " · " + total + " 条" + (hasMore ? " · 还有下一段" : "")
            + (truncated ? " · 输出较长已截断，从 next_start_s 继续" : "");
        return outcome(out, summary);
    }

    // --------------------------------------------------------------- comments

    private JSONObject fetchCommentList(long aid, boolean sortHot, int limit) throws Exception {
        int want = clamp(limit, 1, 120);
        JSONArray raw = new JSONArray();
        int total = 0;
        for (int page = 1; page <= 6 && raw.length() < want; page += 1) {
            JSONObject value = extras.comments(aid, page, sortHot ? 1 : 0);
            if (value == null || !value.optBoolean("ok", false)) {
                throw new IllegalStateException("读取评论失败："
                    + (value == null ? "接口无响应" : s(value, "error", "接口无响应")));
            }
            total = Math.max(total, value.optInt("count", 0));
            JSONArray items = value.optJSONArray("items");
            if (items == null || items.length() == 0) break;
            for (int i = 0; i < items.length(); i += 1) {
                JSONObject row = items.optJSONObject(i);
                if (row != null) raw.put(row);
            }
            if (!value.optBoolean("hasMore", false)) break;
        }
        if (sortHot) {
            List<JSONObject> rows = new ArrayList<>();
            for (int i = 0; i < raw.length(); i += 1) {
                JSONObject row = raw.optJSONObject(i);
                if (row != null) rows.add(row);
            }
            Collections.sort(rows, new Comparator<JSONObject>() {
                @Override
                public int compare(JSONObject a, JSONObject b) {
                    int like = Long.compare(b.optLong("like", 0), a.optLong("like", 0));
                    return like != 0 ? like : Long.compare(b.optLong("time", 0), a.optLong("time", 0));
                }
            });
            raw = new JSONArray();
            for (JSONObject row : rows) raw.put(row);
        }
        JSONArray comments = new JSONArray();
        Set<Long> seen = new HashSet<>();
        for (int i = 0; i < raw.length() && comments.length() < want; i += 1) {
            JSONObject row = raw.optJSONObject(i);
            if (row == null) continue;
            long rpid = row.optLong("rpid", 0);
            if (rpid > 0 && !seen.add(rpid)) continue;
            String text = AgentModels.clip(s(row, "message", "").trim(), 320);
            if (text.isEmpty()) continue;
            JSONObject item = new JSONObject();
            item.put("user", s(row, "user", "匿名"));
            item.put("like", row.optLong("like", 0));
            item.put("replies", row.optInt("rcount", 0));
            item.put("time", row.optLong("time", 0));
            item.put("text", text);
            comments.put(item);
        }
        JSONObject out = new JSONObject();
        out.put("comments", comments);
        out.put("total", Math.max(total, comments.length()));
        return out;
    }

    private AgentModels.ToolOutcome comments(AgentModels.ToolState state, JSONObject args) throws Exception {
        String bvid = resolveBvid(args, state, "comments");
        long aid;
        if (state != null && bvid.equals(state.openedBvid) && state.openedAid > 0) {
            aid = state.openedAid;
        } else {
            aid = fetchView(bvid).optLong("aid", 0);
        }
        boolean sortHot = !"new".equals(s(args, "sort", "hot"));
        int limit = clamp(args.optInt("limit", 40), 1, 100);
        JSONObject fetched = fetchCommentList(aid, sortHot, limit);
        JSONArray comments = fetched.optJSONArray("comments");
        JSONObject out = new JSONObject();
        out.put("bvid", bvid);
        out.put("aid", aid);
        out.put("sort", sortHot ? "hot" : "new");
        out.put("total", fetched.optInt("total", comments == null ? 0 : comments.length()));
        out.put("count", comments == null ? 0 : comments.length());
        out.put("comments", comments == null ? new JSONArray() : comments);
        return outcome(out, "评论 · " + out.optInt("count", 0) + " 条 · 共 " + out.optInt("total", 0) + " 条");
    }

    // ------------------------------------------------------------- discovery

    private AgentModels.ToolOutcome listVideos(JSONObject args) throws Exception {
        int limit = clamp(args.optInt("limit", 10), 4, 20);
        JSONObject rec = api.recommend(1, Math.max(limit * 2, 12), 1, 1);
        if (rec == null || !rec.optBoolean("ok", false)) {
            throw new IllegalStateException("读取首页推荐失败："
                + (rec == null ? "接口无响应" : s(rec, "error", "接口无响应")));
        }
        JSONArray items = rec.optJSONArray("items");
        JSONArray videos = new JSONArray();
        if (items != null) {
            for (int i = 0; i < items.length() && videos.length() < limit; i += 1) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) continue;
                String bvid = s(item, "bvid", "");
                if (bvid.isEmpty()) continue;
                JSONObject row = new JSONObject();
                row.put("bvid", bvid);
                row.put("title", AgentModels.clip(s(item, "title", ""), 120));
                row.put("up_name", s(item, "owner", s(item, "up_name", "")));
                row.put("duration", AgentModels.mmss(item.optLong("durationSec", 0)));
                row.put("duration_s", item.optLong("durationSec", 0));
                row.put("view", item.optLong("play", 0));
                videos.put(row);
            }
        }
        JSONObject out = new JSONObject();
        out.put("source", "home");
        out.put("label", "首页推荐");
        out.put("count", videos.length());
        out.put("videos", videos);
        out.put("note", videos.length() == 0 ? "没有拿到候选视频" : "按标题挑一个，然后调用 open_video。");
        return outcome(out, videos.length() == 0 ? "没有拿到候选视频" : videos.length() + " 条候选 · 首页推荐");
    }

    private AgentModels.ToolOutcome searchVideos(JSONObject args) throws Exception {
        String keyword = s(args, "keyword", "").trim();
        if (keyword.isEmpty()) throw new IllegalStateException("search_videos 需要 keyword");
        int limit = clamp(args.optInt("limit", 10), 1, 20);
        String order = s(args, "order", "totalrank");
        if (!Arrays.asList("totalrank", "click", "pubdate", "dm", "stow").contains(order)) order = "totalrank";
        String url = "https://api.bilibili.com/x/web-interface/search/type?search_type=video&keyword="
            + URLEncoder.encode(keyword, "UTF-8") + "&page=1&page_size=" + limit + "&order=" + order;
        JSONObject json = callJson(url);
        if (json.optInt("code", -1) != 0) throw new IllegalStateException(apiMessage(json, "搜索失败"));
        JSONObject data = json.optJSONObject("data");
        JSONArray result = data == null ? null : data.optJSONArray("result");
        JSONArray items = new JSONArray();
        if (result != null) {
            for (int i = 0; i < result.length() && items.length() < limit; i += 1) {
                JSONObject row = result.optJSONObject(i);
                if (row == null) continue;
                String bvid = s(row, "bvid", "");
                if (bvid.isEmpty()) continue;
                String duration = s(row, "duration", "00:00");
                JSONObject item = new JSONObject();
                item.put("bvid", bvid);
                item.put("title", stripHtml(s(row, "title", "")));
                item.put("up_name", stripHtml(s(row, "author", "")));
                item.put("duration", duration);
                item.put("duration_s", durationSeconds(duration));
                item.put("view", row.optLong("play", 0));
                item.put("desc", AgentModels.clip(stripHtml(s(row, "description", "")), 160));
                items.put(item);
            }
        }
        JSONObject out = new JSONObject();
        out.put("keyword", keyword);
        out.put("order", order);
        out.put("count", items.length());
        out.put("items", items);
        return outcome(out, "搜索「" + keyword + "」· " + items.length() + " 条");
    }

    private AgentModels.ToolOutcome searchUsers(JSONObject args) throws Exception {
        String keyword = s(args, "keyword", "").trim();
        if (keyword.isEmpty()) throw new IllegalStateException("search_users 需要 keyword");
        int limit = clamp(args.optInt("limit", 10), 1, 20);
        String url = "https://api.bilibili.com/x/web-interface/search/type?search_type=bili_user&keyword="
            + URLEncoder.encode(keyword, "UTF-8") + "&page=1&page_size=" + limit;
        JSONObject json = callJson(url);
        if (json.optInt("code", -1) != 0) throw new IllegalStateException(apiMessage(json, "搜索 UP 主失败"));
        JSONObject data = json.optJSONObject("data");
        JSONArray result = data == null ? null : data.optJSONArray("result");
        JSONArray items = new JSONArray();
        if (result != null) {
            for (int i = 0; i < result.length() && items.length() < limit; i += 1) {
                JSONObject row = result.optJSONObject(i);
                if (row == null) continue;
                JSONObject item = new JSONObject();
                item.put("mid", row.optLong("mid", 0));
                item.put("name", stripHtml(s(row, "uname", "")));
                item.put("fans", row.optInt("fans", 0));
                item.put("videos", row.optInt("videos", 0));
                item.put("level", row.optInt("level", 0));
                item.put("sign", AgentModels.clip(stripHtml(s(row, "usign", "")), 200));
                item.put("face", https(s(row, "upic", "")));
                items.put(item);
            }
        }
        JSONObject out = new JSONObject();
        out.put("keyword", keyword);
        out.put("count", items.length());
        out.put("items", items);
        return outcome(out, "搜索 UP 主「" + keyword + "」· " + items.length() + " 条");
    }

    private static JSONObject compactVideo(JSONObject item) {
        JSONObject row = new JSONObject();
        try {
            row.put("bvid", s(item, "bvid", ""));
            row.put("title", AgentModels.clip(s(item, "title", ""), 120));
            row.put("up_name", s(item, "owner", s(item, "up_name", "")));
            row.put("up_mid", item.optLong("mid", 0));
            long durationSec = item.optLong("durationSec", 0);
            if (durationSec <= 0) durationSec = durationSeconds(s(item, "duration", ""));
            row.put("duration", AgentModels.mmss(durationSec));
            row.put("duration_s", durationSec);
            row.put("view", item.optLong("play", item.optLong("view", 0)));
        } catch (Throwable ignored) {
        }
        return row;
    }

    private AgentModels.ToolOutcome browse(JSONObject args) throws Exception {
        String source = s(args, "source", "");
        if (source.isEmpty()) throw new IllegalStateException("browse 需要 source");
        int limit = clamp(args.optInt("limit", 10), 1, 30);
        int page = Math.max(1, args.optInt("page", 1));
        JSONObject out = new JSONObject();
        JSONArray items = new JSONArray();
        if ("hot_search".equals(source)) {
            JSONObject hot = api.searchHot();
            if (hot == null || !hot.optBoolean("ok", false)) {
                throw new IllegalStateException("读取热搜失败：" + (hot == null ? "接口无响应" : s(hot, "error", "接口无响应")));
            }
            JSONArray list = hot.optJSONArray("items");
            if (list != null) {
                for (int i = 0; i < list.length() && items.length() < limit; i += 1) {
                    JSONObject row = list.optJSONObject(i);
                    if (row != null) items.put(row);
                }
            }
            out.put("source", "hot_search");
            out.put("count", items.length());
            out.put("items", items);
            return outcome(out, "热搜 · " + items.length() + " 条");
        }
        if ("region".equals(source)) {
            int rid = Math.max(0, args.optInt("rid", 0));
            JSONObject zone = extras.zone(rid, page);
            if (zone == null || !zone.optBoolean("ok", false)) {
                throw new IllegalStateException("读取分区失败：" + (zone == null ? "接口无响应" : s(zone, "error", "接口无响应")));
            }
            JSONArray list = zone.optJSONArray("items");
            if (list != null) {
                for (int i = 0; i < list.length() && items.length() < limit; i += 1) {
                    JSONObject row = list.optJSONObject(i);
                    if (row != null) items.put(compactVideo(row));
                }
            }
            out.put("source", "region");
            out.put("rid", rid);
            out.put("title", s(zone, "title", "分区"));
            out.put("page", page);
            out.put("count", items.length());
            out.put("has_more", zone.optBoolean("hasMore", false));
            out.put("items", items);
            return outcome(out, "分区「" + s(zone, "title", String.valueOf(rid)) + "」· " + items.length() + " 条");
        }
        JSONObject ranking = extras.ranking(page);
        if (ranking == null || !ranking.optBoolean("ok", false)) {
            throw new IllegalStateException("读取排行榜失败：" + (ranking == null ? "接口无响应" : s(ranking, "error", "接口无响应")));
        }
        JSONArray list = ranking.optJSONArray("items");
        if (list != null) {
            for (int i = 0; i < list.length() && items.length() < limit; i += 1) {
                JSONObject row = list.optJSONObject(i);
                if (row != null) items.put(compactVideo(row));
            }
        }
        out.put("source", "ranking");
        out.put("page", page);
        out.put("count", items.length());
        out.put("has_more", ranking.optBoolean("hasMore", false));
        out.put("items", items);
        return outcome(out, "全站排行 · 第 " + page + " 页 · " + items.length() + " 条");
    }

    private long resolveUpMid(AgentModels.ToolState state, JSONObject args, String tool) throws Exception {
        long mid = args.optLong("mid", 0);
        if (mid > 0) return mid;
        String keyword = s(args, "keyword", "").trim();
        if (!keyword.isEmpty()) {
            String url = "https://api.bilibili.com/x/web-interface/search/type?search_type=bili_user&keyword="
                + URLEncoder.encode(keyword, "UTF-8") + "&page=1&page_size=1";
            JSONObject json = callJson(url);
            JSONObject data = json.optJSONObject("data");
            JSONArray result = data == null ? null : data.optJSONArray("result");
            if (result != null && result.length() > 0) {
                JSONObject first = result.optJSONObject(0);
                if (first != null && first.optLong("mid", 0) > 0) return first.optLong("mid", 0);
            }
            throw new IllegalStateException("没有搜到 UP 主「" + keyword + "」");
        }
        String bvid = s(args, "bvid", "");
        if (bvid.isEmpty() && state != null) bvid = state.openedBvid == null ? "" : state.openedBvid;
        if (!bvid.isEmpty()) {
            JSONObject view = fetchView(bvid);
            JSONObject up = view.optJSONObject("up");
            mid = up == null ? 0 : up.optLong("mid", 0);
            if (mid > 0) return mid;
        }
        throw new IllegalStateException(tool + " 需要 mid、keyword 或 bvid");
    }

    private AgentModels.ToolOutcome upInfo(AgentModels.ToolState state, JSONObject args) throws Exception {
        long mid = resolveUpMid(state, args, "up_info");
        JSONObject cardJson = callJson("https://api.bilibili.com/x/web-interface/card?mid=" + mid + "&photo=true");
        JSONObject data = cardJson.optJSONObject("data");
        JSONObject card = data == null ? null : data.optJSONObject("card");
        if (card == null) throw new IllegalStateException("读取 UP 主资料失败：" + apiMessage(cardJson, "UP 主不存在"));
        JSONObject out = new JSONObject();
        out.put("mid", mid);
        out.put("name", stripHtml(s(card, "name", "")));
        out.put("face", https(s(card, "face", "")));
        out.put("sign", AgentModels.clip(stripHtml(s(card, "sign", "")), 300));
        JSONObject levelInfo = card.optJSONObject("level_info");
        out.put("level", levelInfo == null ? 0 : levelInfo.optInt("current_level", 0));
        out.put("fans", data.optInt("follower", card.optInt("fans", 0)));
        JSONObject official = card.optJSONObject("OfficialVerify");
        if (official != null) out.put("official", official.optInt("type", 0) == 1 ? s(official, "desc", "") : "");
        JSONObject vip = card.optJSONObject("vip");
        out.put("vip", vip != null && vip.optInt("vipStatus", vip.optInt("status", 0)) == 1);
        try {
            JSONObject stat = callJson("https://api.bilibili.com/x/relation/stat?mid=" + mid).optJSONObject("data");
            if (stat != null) {
                out.put("fans", stat.optLong("follower", out.optLong("fans", 0)));
                out.put("following", stat.optLong("following", 0));
            }
        } catch (Throwable ignored) {
        }
        if (cookies.loggedIn()) {
            try {
                JSONObject relation = callJson("https://api.bilibili.com/x/relation?fid=" + mid).optJSONObject("data");
                if (relation != null) {
                    int attribute = relation.optInt("attribute", 0);
                    out.put("followed", attribute == 2 || attribute == 6 || attribute == 128);
                }
            } catch (Throwable ignored) {
            }
        }
        return outcome(out, "UP · " + out.optString("name", "") + " · 粉丝 " + out.optLong("fans", 0));
    }

    private AgentModels.ToolOutcome upVideos(AgentModels.ToolState state, JSONObject args) throws Exception {
        long mid = resolveUpMid(state, args, "up_videos");
        int page = Math.max(1, args.optInt("page", 1));
        int limit = clamp(args.optInt("limit", 20), 1, 30);
        String order = "click".equals(s(args, "order", "pubdate")) ? "click" : "pubdate";
        JSONObject space = extras.space(mid, page, order);
        if (space == null || !space.optBoolean("ok", false)) {
            throw new IllegalStateException("读取 UP 主投稿失败：" + (space == null ? "接口无响应" : s(space, "error", "接口无响应")));
        }
        JSONArray list = space.optJSONArray("items");
        JSONArray items = new JSONArray();
        if (list != null) {
            for (int i = 0; i < list.length() && items.length() < limit; i += 1) {
                JSONObject row = list.optJSONObject(i);
                if (row != null) items.put(compactVideo(row));
            }
        }
        JSONObject out = new JSONObject();
        out.put("mid", mid);
        out.put("up_name", s(space, "name", ""));
        out.put("page", page);
        out.put("order", order);
        out.put("total", space.optInt("total", 0));
        out.put("count", items.length());
        out.put("has_more", space.optBoolean("hasMore", false));
        out.put("items", items);
        return outcome(out, "UP 视频 · " + s(space, "name", String.valueOf(mid)) + " · " + items.length() + " 条");
    }

    private AgentModels.ToolOutcome relatedVideos(AgentModels.ToolState state, JSONObject args) throws Exception {
        String bvid = resolveBvid(args, state, "related_videos");
        int limit = clamp(args.optInt("limit", 10), 1, 20);
        JSONObject related = extras.related(bvid);
        if (related == null || !related.optBoolean("ok", false)) {
            throw new IllegalStateException("读取相关推荐失败：" + (related == null ? "接口无响应" : s(related, "error", "接口无响应")));
        }
        JSONArray list = related.optJSONArray("items");
        JSONArray items = new JSONArray();
        if (list != null) {
            for (int i = 0; i < list.length() && items.length() < limit; i += 1) {
                JSONObject row = list.optJSONObject(i);
                if (row != null) items.put(compactVideo(row));
            }
        }
        JSONObject out = new JSONObject();
        out.put("bvid", bvid);
        out.put("count", items.length());
        out.put("items", items);
        return outcome(out, bvid + " 的相关推荐 · " + items.length() + " 条");
    }

    private AgentModels.ToolOutcome videoPeaks(AgentModels.ToolState state, JSONObject args) throws Exception {
        if (state == null || state.openedBvid.isEmpty()) throw new IllegalStateException("先用 open_video 打开一个视频");
        int windowS = clamp(args.optInt("window_s", 30), 10, 120);
        int limit = clamp(args.optInt("limit", 5), 1, 10);
        JSONArray rows = loadDanmaku(state.openedCid);
        Map<Long, int[]> counts = new HashMap<>();
        Map<Long, List<String>> samples = new HashMap<>();
        int total = 0;
        for (int i = 0; i < rows.length(); i += 1) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            double t = row.optDouble("t", 0);
            if (t < 0 || (state.openedDurationS > 0 && t > state.openedDurationS)) continue;
            long bucket = ((long) t) / windowS;
            int[] count = counts.get(bucket);
            if (count == null) {
                count = new int[]{0};
                counts.put(bucket, count);
            }
            count[0] += 1;
            total += 1;
            List<String> list = samples.get(bucket);
            if (list == null) {
                list = new ArrayList<>();
                samples.put(bucket, list);
            }
            String text = AgentModels.clip(s(row, "text", "").trim(), 90);
            if (list.size() < 3 && !text.isEmpty()) list.add(text);
        }
        List<Map.Entry<Long, int[]>> sorted = new ArrayList<>(counts.entrySet());
        Collections.sort(sorted, new Comparator<Map.Entry<Long, int[]>>() {
            @Override
            public int compare(Map.Entry<Long, int[]> a, Map.Entry<Long, int[]> b) {
                return Integer.compare(b.getValue()[0], a.getValue()[0]);
            }
        });
        JSONArray peaks = new JSONArray();
        for (int i = 0; i < sorted.size() && peaks.length() < limit; i += 1) {
            long bucket = sorted.get(i).getKey();
            long startS = bucket * windowS;
            JSONObject item = new JSONObject();
            item.put("at", AgentModels.mmss(startS) + "–" + AgentModels.mmss(startS + windowS));
            item.put("start_s", startS);
            item.put("danmaku_count", sorted.get(i).getValue()[0]);
            JSONArray arr = new JSONArray();
            List<String> list = samples.get(bucket);
            if (list != null) for (String text : list) arr.put(text);
            item.put("samples", arr);
            peaks.put(item);
        }
        JSONObject out = new JSONObject();
        out.put("bvid", state.openedBvid);
        out.put("window_s", windowS);
        out.put("total_danmaku", total);
        out.put("count", peaks.length());
        out.put("peaks", peaks);
        return outcome(out, "高能时刻 · " + peaks.length() + " 段");
    }

    private AgentModels.ToolOutcome searchInVideo(AgentModels.ToolState state, JSONObject args) throws Exception {
        if (state == null || state.openedBvid.isEmpty()) throw new IllegalStateException("先用 open_video 打开一个视频");
        String query = s(args, "query", "").trim();
        if (query.isEmpty()) throw new IllegalStateException("search_in_video 需要 query");
        String scope = s(args, "scope", "all");
        if (!"all".equals(scope) && !"subtitle".equals(scope) && !"danmaku".equals(scope) && !"comment".equals(scope)) scope = "all";
        int limit = clamp(args.optInt("limit", 20), 1, 30);
        String needle = query.toLowerCase(Locale.ROOT);
        JSONArray subtitles = new JSONArray();
        JSONArray comments = new JSONArray();
        JSONArray danmaku = new JSONArray();
        if ("all".equals(scope) || "subtitle".equals(scope)) {
            if (state.openedCues == null || state.openedCues.isEmpty()) {
                state.openedCues = new ArrayList<>(fetchCues(state.openedBvid, state.openedCid, state.openedDurationS));
            }
            for (AgentModels.VideoCue cue : state.openedCues) {
                if (cue.text.toLowerCase(Locale.ROOT).contains(needle)) {
                    JSONObject row = new JSONObject();
                    row.put("at", AgentModels.mmss((long) Math.max(0, cue.startS)));
                    row.put("start_s", cue.startS);
                    row.put("text", AgentModels.clip(cue.text, 220));
                    subtitles.put(row);
                    if (subtitles.length() >= limit) break;
                }
            }
        }
        if ("all".equals(scope) || "comment".equals(scope)) {
            JSONObject fetched = fetchCommentList(state.openedAid, true, 100);
            JSONArray list = fetched.optJSONArray("comments");
            if (list != null) {
                for (int i = 0; i < list.length() && comments.length() < limit; i += 1) {
                    JSONObject row = list.optJSONObject(i);
                    if (row == null) continue;
                    if (s(row, "text", "").toLowerCase(Locale.ROOT).contains(needle)) {
                        JSONObject item = new JSONObject();
                        item.put("user", s(row, "user", "匿名"));
                        item.put("like", row.optLong("like", 0));
                        item.put("text", AgentModels.clip(s(row, "text", ""), 240));
                        comments.put(item);
                    }
                }
            }
        }
        if ("all".equals(scope) || "danmaku".equals(scope)) {
            JSONArray rows = loadDanmaku(state.openedCid);
            for (int i = 0; i < rows.length() && danmaku.length() < limit; i += 1) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null) continue;
                String text = s(row, "text", "");
                if (text.toLowerCase(Locale.ROOT).contains(needle)) {
                    double t = row.optDouble("t", 0);
                    JSONObject item = new JSONObject();
                    item.put("at", AgentModels.mmss((long) t));
                    item.put("at_s", t);
                    item.put("text", AgentModels.clip(text, 160));
                    danmaku.put(item);
                }
            }
        }
        JSONObject out = new JSONObject();
        out.put("bvid", state.openedBvid);
        out.put("query", query);
        out.put("scope", scope);
        out.put("subtitles", subtitles);
        out.put("comments", comments);
        out.put("danmaku", danmaku);
        return outcome(out, "「" + query + "」· 字幕 " + subtitles.length() + " · 评论 "
            + comments.length() + " · 弹幕 " + danmaku.length());
    }

    // --------------------------------------------------- account / community

    private AgentModels.ToolOutcome history(JSONObject args) throws Exception {
        String source = s(args, "source", "history");
        boolean later = "watch_later".equals(source);
        int limit = clamp(args.optInt("limit", 10), 1, 30);
        JSONObject value = later ? extras.watchLater(1) : extras.history(1, null);
        if (value == null || !value.optBoolean("ok", false)) {
            throw new IllegalStateException((later ? "读取稍后再看失败：" : "读取观看历史失败：")
                + (value == null ? "接口无响应" : s(value, "error", "接口无响应")));
        }
        JSONArray list = value.optJSONArray("items");
        JSONArray items = new JSONArray();
        if (list != null) {
            for (int i = 0; i < list.length() && items.length() < limit; i += 1) {
                JSONObject row = list.optJSONObject(i);
                if (row == null) continue;
                JSONObject item = new JSONObject();
                item.put("bvid", s(row, "bvid", ""));
                item.put("title", s(row, "title", ""));
                item.put("up_name", s(row, "owner", ""));
                item.put("duration", s(row, "duration", ""));
                item.put("duration_s", row.optLong("durationSec", 0));
                item.put("progress_s", row.optLong("progress", 0));
                item.put("progress", AgentModels.mmss(row.optLong("progress", 0)));
                item.put("viewed_at", row.optLong("pubdate", 0));
                items.put(item);
            }
        }
        JSONObject out = new JSONObject();
        out.put("source", later ? "watch_later" : "history");
        out.put("count", items.length());
        out.put("items", items);
        return outcome(out, (later ? "稍后再看" : "观看历史") + " · " + items.length() + " 条");
    }

    private JSONArray folderList(long aid) throws Exception {
        requireLogin();
        long mid = accountMid();
        if (mid <= 0) throw new IllegalStateException("无法读取当前账号 UID");
        String url = "https://api.bilibili.com/x/v3/fav/folder/created/list-all?up_mid=" + mid + "&type=2"
            + (aid > 0 ? "&rid=" + aid : "");
        JSONObject json = callJson(url);
        if (json.optInt("code", -1) != 0) throw new IllegalStateException(apiMessage(json, "收藏夹加载失败"));
        JSONObject data = json.optJSONObject("data");
        JSONArray list = data == null ? null : data.optJSONArray("list");
        JSONArray out = new JSONArray();
        if (list != null) {
            for (int i = 0; i < list.length(); i += 1) {
                JSONObject folder = list.optJSONObject(i);
                if (folder == null) continue;
                JSONObject item = new JSONObject();
                item.put("id", folder.optLong("id", folder.optLong("media_id", 0)));
                item.put("title", s(folder, "title", "收藏夹"));
                item.put("count", folder.optInt("media_count", 0));
                item.put("faved", folder.optInt("fav_state", 0) == 1);
                item.put("privacy", folder.optInt("privacy", 0));
                out.put(item);
            }
        }
        return out;
    }

    private static long defaultFolderId(JSONArray folders) {
        long first = 0;
        for (int i = 0; i < folders.length(); i += 1) {
            JSONObject folder = folders.optJSONObject(i);
            if (folder == null) continue;
            long id = folder.optLong("id", 0);
            if (id <= 0) continue;
            if (first == 0) first = id;
            String title = folder.optString("title", "");
            if (title.contains("默认")) return id;
        }
        return first;
    }

    private static long folderIdByName(JSONArray folders, String name) {
        if (name == null) return 0;
        String wanted = name.trim();
        if (wanted.isEmpty()) return 0;
        try {
            long numeric = Long.parseLong(wanted);
            for (int i = 0; i < folders.length(); i += 1) {
                JSONObject folder = folders.optJSONObject(i);
                if (folder != null && folder.optLong("id", 0) == numeric) return numeric;
            }
        } catch (Throwable ignored) {
        }
        for (int i = 0; i < folders.length(); i += 1) {
            JSONObject folder = folders.optJSONObject(i);
            if (folder != null && wanted.equals(folder.optString("title", ""))) return folder.optLong("id", 0);
        }
        return 0;
    }

    private JSONObject folderInfo(long folderId) throws Exception {
        JSONObject json = callJson("https://api.bilibili.com/x/v3/fav/folder/info?media_id=" + folderId);
        if (json.optInt("code", -1) != 0) return null;
        return json.optJSONObject("data");
    }

    private AgentModels.ToolOutcome favorites(JSONObject args) throws Exception {
        long folderId = args.optLong("folder_id", 0);
        if (folderId <= 0) {
            JSONArray folders = folderList(0);
            long defaultId = defaultFolderId(folders);
            JSONArray rows = new JSONArray();
            for (int i = 0; i < folders.length(); i += 1) {
                JSONObject folder = folders.optJSONObject(i);
                if (folder == null) continue;
                folder.put("default", folder.optLong("id", 0) == defaultId);
                rows.put(folder);
            }
            JSONObject out = new JSONObject();
            out.put("count", rows.length());
            out.put("folders", rows);
            return outcome(out, "收藏夹 · " + rows.length() + " 个分类");
        }
        int page = Math.max(1, args.optInt("page", 1));
        int pageSize = clamp(args.optInt("page_size", 20), 1, 20);
        JSONObject json = callJson("https://api.bilibili.com/x/v3/fav/resource/list?media_id=" + folderId
            + "&pn=" + page + "&ps=" + pageSize + "&platform=web");
        if (json.optInt("code", -1) != 0) throw new IllegalStateException(apiMessage(json, "读取收藏夹失败"));
        JSONObject data = json.optJSONObject("data");
        if (data == null) throw new IllegalStateException("收藏夹不存在或不可见");
        JSONObject info = data.optJSONObject("info");
        JSONArray medias = data.optJSONArray("medias");
        JSONArray items = new JSONArray();
        if (medias != null) {
            for (int i = 0; i < medias.length(); i += 1) {
                JSONObject media = medias.optJSONObject(i);
                if (media == null) continue;
                JSONObject upper = media.optJSONObject("upper");
                JSONObject cnt = media.optJSONObject("cnt_info");
                int durationSec = media.optInt("duration", 0);
                JSONObject item = new JSONObject();
                item.put("bvid", s(media, "bvid", ""));
                item.put("aid", media.optLong("id", 0));
                item.put("title", stripHtml(s(media, "title", "")));
                item.put("up_name", upper == null ? "" : stripHtml(s(upper, "name", "")));
                item.put("duration", AgentModels.mmss(durationSec));
                item.put("duration_s", durationSec);
                item.put("view", cnt == null ? 0 : cnt.optLong("play", 0));
                items.put(item);
            }
        }
        int total = info == null ? items.length() : info.optInt("media_count", items.length());
        int totalPages = Math.max(1, (int) Math.ceil(total / (double) pageSize));
        boolean hasMore = data.optBoolean("has_more", page < totalPages);
        JSONObject out = new JSONObject();
        out.put("folder_id", folderId);
        out.put("folder_title", info == null ? "" : stripHtml(s(info, "title", "")));
        out.put("page", page);
        out.put("page_size", pageSize);
        out.put("total", total);
        out.put("total_pages", totalPages);
        out.put("has_more", hasMore);
        out.put("next_page", hasMore ? page + 1 : 0);
        out.put("count", items.length());
        out.put("items", items);
        return outcome(out, "收藏夹「" + out.optString("folder_title") + "」· 第 " + page + " 页 · "
            + items.length() + " 条 / 共 " + total + " 条");
    }

    private AgentModels.ToolOutcome favoritesManage(JSONObject args) throws Exception {
        requireWrite();
        String action = s(args, "action", "");
        if (action.isEmpty()) throw new IllegalStateException("favorites_manage 需要 action");
        String title = s(args, "title", "").trim();
        if ("create".equals(action)) {
            if (title.isEmpty()) throw new IllegalStateException("新建收藏夹需要 title");
            if (title.length() > 40) throw new IllegalStateException("收藏夹名称最多 40 个字");
            int privacy = clamp(args.optInt("privacy", 0), 0, 1);
            JSONObject json = postForm("https://api.bilibili.com/x/v3/fav/folder/add",
                form("title", title, "privacy", String.valueOf(privacy), "csrf", csrf()));
            if (json.optInt("code", -1) != 0) throw new IllegalStateException(apiMessage(json, "新建收藏夹失败"));
            JSONObject data = json.optJSONObject("data");
            JSONObject out = new JSONObject();
            out.put("action", "create");
            out.put("id", data == null ? 0 : data.optLong("id", 0));
            out.put("title", title);
            out.put("privacy", privacy);
            return outcome(out, "已新建收藏夹：" + title);
        }
        if (!"rename".equals(action) && !"delete_empty".equals(action)) {
            throw new IllegalStateException("favorites_manage 的 action 只能是 create / rename / delete_empty");
        }
        JSONArray folders = folderList(0);
        long folderId = args.optLong("folder_id", 0);
        String folderName = s(args, "folder", "").trim();
        if (folderId <= 0 && !folderName.isEmpty()) folderId = folderIdByName(folders, folderName);
        if (folderId <= 0) throw new IllegalStateException("需要 folder_id 或 current folder 名称（folder）");
        JSONObject target = null;
        for (int i = 0; i < folders.length(); i += 1) {
            JSONObject folder = folders.optJSONObject(i);
            if (folder != null && folder.optLong("id", 0) == folderId) {
                target = folder;
                break;
            }
        }
        String currentTitle = target == null ? folderName : target.optString("title", "");
        if ("rename".equals(action)) {
            if (title.isEmpty()) throw new IllegalStateException("改名需要新的 title");
            if (title.length() > 40) throw new IllegalStateException("收藏夹名称最多 40 个字");
            if (currentTitle.contains("默认")) throw new IllegalStateException("默认收藏夹不能改名");
            int privacy = target == null ? 0 : target.optInt("privacy", 0);
            JSONObject json = postForm("https://api.bilibili.com/x/v3/fav/folder/edit",
                form("media_id", String.valueOf(folderId), "title", title, "intro", "",
                    "privacy", String.valueOf(privacy), "cover", "", "csrf", csrf()));
            if (json.optInt("code", -1) != 0) throw new IllegalStateException(apiMessage(json, "修改收藏夹失败"));
            JSONObject out = new JSONObject();
            out.put("action", "rename");
            out.put("id", folderId);
            out.put("from", currentTitle);
            out.put("title", title);
            return outcome(out, "已改名收藏夹：" + currentTitle + " → " + title);
        }
        // delete_empty
        if (currentTitle.contains("默认")) throw new IllegalStateException("默认收藏夹不能删除");
        JSONObject info = folderInfo(folderId);
        int count = info == null ? (target == null ? 0 : target.optInt("count", 0)) : info.optInt("media_count", 0);
        if (count > 0) throw new IllegalStateException("收藏夹「" + currentTitle + "」还有 " + count + " 个视频，先移出再删除");
        JSONObject json = postForm("https://api.bilibili.com/x/v3/fav/folder/del",
            form("media_ids", String.valueOf(folderId), "csrf", csrf()));
        if (json.optInt("code", -1) != 0) throw new IllegalStateException(apiMessage(json, "删除收藏夹失败"));
        JSONObject out = new JSONObject();
        out.put("action", "delete_empty");
        out.put("id", folderId);
        out.put("title", currentTitle);
        return outcome(out, "已删除空收藏夹：" + currentTitle);
    }

    private long resolveFolderRef(Object ref, JSONArray folders) {
        if (ref == null || ref == JSONObject.NULL) return 0;
        if (ref instanceof Number) return ((Number) ref).longValue();
        String text = String.valueOf(ref).trim();
        if (text.isEmpty()) return 0;
        long byName = folderIdByName(folders, text);
        if (byName > 0) return byName;
        try {
            return Long.parseLong(text);
        } catch (Throwable ignored) {
            throw new IllegalStateException("找不到收藏夹：" + text);
        }
    }

    private Set<Long> resolveFolderSet(JSONArray refs, JSONArray folders) {
        Set<Long> ids = new LinkedHashSet<>();
        if (refs == null) return ids;
        for (int i = 0; i < refs.length(); i += 1) {
            long id = resolveFolderRef(refs.opt(i), folders);
            if (id > 0) ids.add(id);
        }
        return ids;
    }

    private JSONObject applyFavorite(String action, String bvid, JSONArray folderRefs, boolean hasFolders) throws Exception {
        requireWrite();
        if (bvid == null || bvid.trim().isEmpty()) throw new IllegalStateException("需要 bvid 或当前打开的视频");
        if (!"add".equals(action) && !"remove".equals(action) && !"set".equals(action)) {
            throw new IllegalStateException("收藏 action 只能是 add / remove / set");
        }
        if ("set".equals(action) && !hasFolders) throw new IllegalStateException("set 需要 folders（空数组表示取消全部）");
        long aid = fetchView(bvid).optLong("aid", 0);
        if (aid <= 0) throw new IllegalStateException("找不到视频 aid：" + bvid);
        JSONArray folders = folderList(aid);
        Set<Long> current = new LinkedHashSet<>();
        for (int i = 0; i < folders.length(); i += 1) {
            JSONObject folder = folders.optJSONObject(i);
            if (folder != null && folder.optBoolean("faved", false) && folder.optLong("id", 0) > 0) {
                current.add(folder.optLong("id", 0));
            }
        }
        Set<Long> target = new LinkedHashSet<>();
        if ("add".equals(action)) {
            if (hasFolders && folderRefs != null && folderRefs.length() > 0) {
                target.addAll(resolveFolderSet(folderRefs, folders));
            } else {
                long def = defaultFolderId(folders);
                if (def > 0) target.add(def);
            }
            if (target.isEmpty()) throw new IllegalStateException("没有可用的默认收藏夹");
        } else if ("remove".equals(action)) {
            if (hasFolders && folderRefs != null && folderRefs.length() > 0) {
                target.addAll(resolveFolderSet(folderRefs, folders));
            } else {
                target.addAll(current);
            }
        } else {
            target.addAll(resolveFolderSet(folderRefs, folders));
        }
        Set<Long> add = new LinkedHashSet<>();
        Set<Long> del = new LinkedHashSet<>();
        if ("add".equals(action)) {
            for (Long id : target) if (!current.contains(id)) add.add(id);
        } else if ("remove".equals(action)) {
            for (Long id : target) if (current.contains(id)) del.add(id);
        } else {
            for (Long id : target) if (!current.contains(id)) add.add(id);
            for (Long id : current) if (!target.contains(id)) del.add(id);
        }
        JSONObject out = new JSONObject();
        out.put("action", action);
        out.put("bvid", bvid);
        out.put("aid", aid);
        if (!add.isEmpty() || !del.isEmpty()) {
            JSONObject json = postForm("https://api.bilibili.com/x/v3/fav/resource/deal",
                form("rid", String.valueOf(aid), "type", "2",
                    "add_media_ids", joinIds(add), "del_media_ids", joinIds(del), "csrf", csrf()));
            if (json.optInt("code", -1) != 0) throw new IllegalStateException(apiMessage(json, "收藏操作失败"));
        }
        out.put("added", idsJson(add));
        out.put("removed", idsJson(del));
        out.put("ok", true);
        return out;
    }

    private AgentModels.ToolOutcome favorite(AgentModels.ToolState state, JSONObject args) throws Exception {
        String action = s(args, "action", "");
        if (action.isEmpty()) throw new IllegalStateException("favorite 需要 action");
        String bvid = resolveBvid(args, state, "favorite");
        boolean hasFolders = args.has("folders") && !args.isNull("folders");
        JSONArray folders = args.optJSONArray("folders");
        JSONObject out = applyFavorite(action, bvid, folders, hasFolders);
        return outcome(out, "收藏 · " + bvid + " · " + action + " · 新增 " + out.optJSONArray("added").length()
            + " / 移除 " + out.optJSONArray("removed").length());
    }

    private AgentModels.ToolOutcome favoritesAssign(AgentModels.ToolState state, JSONObject args) throws Exception {
        requireWrite();
        JSONObject assignments = args.optJSONObject("assignments");
        if (assignments == null) throw new IllegalStateException("favorites_assign 需要 assignments");
        JSONArray keys = assignments.names();
        if (keys == null || keys.length() == 0) throw new IllegalStateException("assignments 不能为空");
        if (keys.length() > 30) throw new IllegalStateException("一次最多批量设置 30 个视频");
        JSONArray results = new JSONArray();
        for (int i = 0; i < keys.length(); i += 1) {
            String bvid = keys.optString(i, "");
            JSONArray folders = assignments.optJSONArray(bvid);
            JSONObject row = new JSONObject();
            row.put("bvid", bvid);
            try {
                JSONObject result = applyFavorite("set", bvid, folders == null ? new JSONArray() : folders, true);
                row.put("ok", true);
                row.put("added", result.optJSONArray("added"));
                row.put("removed", result.optJSONArray("removed"));
            } catch (Throwable error) {
                row.put("ok", false);
                row.put("error", messageOf(error));
            }
            results.put(row);
        }
        JSONObject out = new JSONObject();
        out.put("count", results.length());
        out.put("results", results);
        return outcome(out, "批量收藏 · " + results.length() + " 个视频");
    }

    private AgentModels.ToolOutcome favoritesAudit(JSONObject args) throws Exception {
        requireLogin();
        int maxFolders = clamp(args.optInt("max_folders", 20), 1, 30);
        int sample = clamp(args.optInt("sample", 8), 1, 20);
        JSONArray folders = folderList(0);
        JSONArray rows = new JSONArray();
        JSONArray empty = new JSONArray();
        Map<String, String> titles = new LinkedHashMap<>();
        Map<String, List<String>> seenIn = new LinkedHashMap<>();
        Map<String, String> bvidFolder = new LinkedHashMap<>();
        int scanned = 0;
        for (int i = 0; i < folders.length() && scanned < maxFolders; i += 1) {
            JSONObject folder = folders.optJSONObject(i);
            if (folder == null) continue;
            scanned += 1;
            long id = folder.optLong("id", 0);
            String title = folder.optString("title", "收藏夹");
            int count = folder.optInt("count", 0);
            JSONObject row = new JSONObject();
            row.put("id", id);
            row.put("title", title);
            row.put("count", count);
            row.put("default", id == defaultFolderId(folders));
            if (count == 0) {
                empty.put(title);
                row.put("empty", true);
                rows.put(row);
                continue;
            }
            JSONObject list = callJson("https://api.bilibili.com/x/v3/fav/resource/list?media_id=" + id
                + "&pn=1&ps=" + sample + "&platform=web");
            JSONObject data = list.optJSONObject("data");
            JSONArray medias = data == null ? null : data.optJSONArray("medias");
            JSONArray samples = new JSONArray();
            if (medias != null) {
                for (int j = 0; j < medias.length(); j += 1) {
                    JSONObject media = medias.optJSONObject(j);
                    if (media == null) continue;
                    String bvid = s(media, "bvid", "");
                    String mediaTitle = stripHtml(s(media, "title", ""));
                    JSONObject item = new JSONObject();
                    item.put("bvid", bvid);
                    item.put("title", mediaTitle);
                    samples.put(item);
                    if (bvid.isEmpty()) continue;
                    if (!titles.containsKey(bvid)) {
                        titles.put(bvid, mediaTitle);
                        seenIn.put(bvid, new ArrayList<String>());
                        bvidFolder.put(bvid, title);
                    }
                    List<String> where = seenIn.get(bvid);
                    if (where != null && !where.contains(title)) where.add(title);
                }
            }
            row.put("sample", samples);
            rows.put(row);
        }
        JSONArray duplicates = new JSONArray();
        for (Map.Entry<String, List<String>> entry : seenIn.entrySet()) {
            List<String> where = entry.getValue();
            if (where != null && where.size() > 1) {
                JSONArray names = new JSONArray();
                for (String name : where) names.put(name);
                JSONObject dup = new JSONObject();
                dup.put("bvid", entry.getKey());
                dup.put("title", titles.get(entry.getKey()));
                dup.put("folders", names);
                duplicates.put(dup);
            }
        }
        JSONArray suggestions = new JSONArray();
        if (empty.length() > 0) suggestions.put("有 " + empty.length() + " 个空收藏夹，确认不需要后可以删除空夹");
        if (duplicates.length() > 0) suggestions.put("有 " + duplicates.length() + " 个视频同时在多个收藏夹里，可按主题保留一个");
        suggestions.put("先看抽样内容与重复列表，再决定如何整理；不要一次移动太多视频");
        JSONObject out = new JSONObject();
        out.put("folders_scanned", scanned);
        out.put("total_folders", folders.length());
        out.put("folders", rows);
        out.put("empty_folders", empty);
        out.put("duplicates", duplicates);
        out.put("suggestions", suggestions);
        return outcome(out, "收藏夹审计 · " + scanned + " 个分类 · " + titles.size() + " 个抽样视频 · "
            + duplicates.length() + " 组重复");
    }

    private AgentModels.ToolOutcome dynamic(JSONObject args) throws Exception {
        int limit = clamp(args.optInt("limit", 10), 1, 30);
        String offset = s(args, "offset", "");
        JSONObject value = extras.dynamicFeed(offset, "", false);
        if (value == null || !value.optBoolean("ok", false)) {
            throw new IllegalStateException("读取动态失败：" + (value == null ? "接口无响应" : s(value, "error", "接口无响应")));
        }
        JSONArray list = value.optJSONArray("items");
        JSONArray items = new JSONArray();
        if (list != null) {
            for (int i = 0; i < list.length() && items.length() < limit; i += 1) {
                JSONObject row = list.optJSONObject(i);
                if (row == null) continue;
                JSONObject item = new JSONObject();
                item.put("author", s(row, "author", ""));
                item.put("mid", row.optLong("mid", 0));
                item.put("type", s(row, "type", ""));
                item.put("kind", s(row, "kind", ""));
                item.put("text", AgentModels.clip(s(row, "text", ""), 280));
                JSONObject video = row.optJSONObject("video");
                if (video != null) item.put("video", compactVideo(video));
                JSONObject article = row.optJSONObject("article");
                if (article != null) {
                    JSONObject a = new JSONObject();
                    a.put("title", s(article, "title", ""));
                    a.put("summary", AgentModels.clip(s(article, "summary", ""), 160));
                    item.put("article", a);
                }
                item.put("likes", row.optInt("likes", 0));
                item.put("comments", row.optInt("comments", 0));
                item.put("time", row.optLong("time", 0));
                items.put(item);
            }
        }
        JSONObject out = new JSONObject();
        out.put("count", items.length());
        out.put("offset", s(value, "offset", ""));
        out.put("has_more", value.optBoolean("hasMore", false));
        out.put("items", items);
        return outcome(out, "动态 · " + items.length() + " 条");
    }

    private AgentModels.ToolOutcome messages() throws Exception {
        JSONObject value = extras.msgUnread();
        if (value == null || !value.optBoolean("ok", false)) {
            throw new IllegalStateException("读取未读消息失败：" + (value == null ? "接口无响应" : s(value, "error", "接口无响应")));
        }
        JSONObject out = new JSONObject();
        out.put("ok", true);
        out.put("total", value.optLong("total", 0));
        out.put("reply", value.optLong("reply", 0));
        out.put("at", value.optLong("at", 0));
        out.put("like", value.optLong("like", 0));
        out.put("chat", value.optLong("chat", 0));
        return outcome(out, "未读消息 · " + out.optLong("total", 0) + " 条");
    }

    private AgentModels.ToolOutcome dmSessions(JSONObject args) throws Exception {
        int limit = clamp(args.optInt("limit", 20), 1, 50);
        JSONObject value = extras.dmSessions();
        if (value == null || !value.optBoolean("ok", false)) {
            throw new IllegalStateException("读取私信会话失败：" + (value == null ? "接口无响应" : s(value, "error", "接口无响应")));
        }
        JSONArray list = value.optJSONArray("items");
        JSONArray sessions = new JSONArray();
        if (list != null) {
            for (int i = 0; i < list.length() && sessions.length() < limit; i += 1) {
                JSONObject row = list.optJSONObject(i);
                if (row == null) continue;
                JSONObject item = new JSONObject();
                item.put("talker_id", row.optLong("talkerId", 0));
                item.put("name", s(row, "name", ""));
                item.put("unread", row.optLong("unread", 0));
                item.put("preview", AgentModels.clip(s(row, "preview", ""), 160));
                item.put("at_time", row.optLong("atTime", 0));
                sessions.put(item);
            }
        }
        JSONObject out = new JSONObject();
        out.put("count", sessions.length());
        out.put("sessions", sessions);
        return outcome(out, "私信会话 · " + sessions.length() + " 个");
    }

    private AgentModels.ToolOutcome dmThread(JSONObject args) throws Exception {
        long talker = args.optLong("talker_id", 0);
        if (talker <= 0) throw new IllegalStateException("dm_thread 需要 talker_id");
        long before = Math.max(0, args.optLong("before_seqno", 0));
        JSONObject value = extras.dmMessages(talker, before);
        if (value == null || !value.optBoolean("ok", false)) {
            throw new IllegalStateException("读取私信对话失败：" + (value == null ? "接口无响应" : s(value, "error", "接口无响应")));
        }
        JSONArray list = value.optJSONArray("items");
        JSONArray messages = new JSONArray();
        if (list != null) {
            for (int i = 0; i < list.length(); i += 1) {
                JSONObject row = list.optJSONObject(i);
                if (row == null) continue;
                JSONObject item = new JSONObject();
                item.put("sender_uid", row.optLong("senderUid", 0));
                item.put("text", s(row, "text", ""));
                item.put("time", row.optLong("timestamp", 0));
                item.put("seqno", row.optLong("seqno", 0));
                String image = s(row, "image", "");
                if (!image.isEmpty()) item.put("image", image);
                messages.put(item);
            }
        }
        JSONObject out = new JSONObject();
        out.put("talker_id", talker);
        out.put("count", messages.length());
        out.put("messages", messages);
        out.put("has_more", value.optBoolean("hasMore", false));
        out.put("min_seqno", value.optLong("minSeqno", 0));
        out.put("max_seqno", value.optLong("maxSeqno", 0));
        out.put("before_seqno", value.optLong("minSeqno", 0));
        return outcome(out, "私信对话 · " + messages.length() + " 条");
    }

    private AgentModels.ToolOutcome dmSend(JSONObject args) throws Exception {
        requireWrite();
        long talker = args.optLong("talker_id", 0);
        if (talker <= 0) throw new IllegalStateException("dm_send 需要 talker_id");
        String text = s(args, "text", "").trim();
        if (text.isEmpty()) throw new IllegalStateException("私信内容不能为空");
        if (text.length() > 500) throw new IllegalStateException("私信正文最多 500 字");
        JSONObject value = extras.dmSend(talker, text);
        if (value == null || !value.optBoolean("ok", false)) {
            throw new IllegalStateException("发送私信失败：" + (value == null ? "接口无响应" : s(value, "error", "接口无响应")));
        }
        JSONObject out = new JSONObject();
        out.put("accepted", true);
        out.put("talker_id", talker);
        out.put("text", text);
        return outcome(out, "已发送私信给 " + talker);
    }

    private AgentModels.ToolOutcome myFollowings(JSONObject args) throws Exception {
        requireLogin();
        long mid = accountMid();
        if (mid <= 0) throw new IllegalStateException("无法读取当前账号 UID");
        int page = Math.max(1, args.optInt("page", 1));
        JSONObject json = callJson("https://api.bilibili.com/x/relation/followings?vmid=" + mid
            + "&pn=" + page + "&ps=20&order=desc&jsonp=jsonp");
        if (json.optInt("code", -1) != 0) throw new IllegalStateException(apiMessage(json, "读取关注列表失败"));
        JSONObject data = json.optJSONObject("data");
        int total = data == null ? 0 : data.optInt("total", 0);
        JSONArray list = data == null ? null : data.optJSONArray("list");
        JSONArray items = new JSONArray();
        if (list != null) {
            for (int i = 0; i < list.length(); i += 1) {
                JSONObject row = list.optJSONObject(i);
                if (row == null) continue;
                JSONObject item = new JSONObject();
                item.put("mid", row.optLong("mid", 0));
                item.put("name", stripHtml(s(row, "uname", "")));
                item.put("sign", AgentModels.clip(stripHtml(s(row, "sign", "")), 180));
                item.put("face", https(s(row, "face", "")));
                items.put(item);
            }
        }
        JSONObject out = new JSONObject();
        out.put("page", page);
        out.put("page_size", 20);
        out.put("total", total);
        out.put("count", items.length());
        out.put("has_more", page * 20L < total);
        out.put("items", items);
        return outcome(out, "我的关注 · 共 " + total + " 个 · 第 " + page + " 页");
    }

    private AgentModels.ToolOutcome collect(AgentModels.ToolState state, JSONObject args) throws Exception {
        requireWrite();
        String action = s(args, "action", "");
        if (action.isEmpty()) throw new IllegalStateException("collect 需要 action");
        String bvid = resolveBvid(args, state, "collect");
        JSONObject view = fetchView(bvid);
        long aid = view.optLong("aid", 0);
        if (aid <= 0) throw new IllegalStateException("找不到视频 aid：" + bvid);
        JSONObject result;
        JSONObject out = new JSONObject();
        out.put("bvid", bvid);
        out.put("aid", aid);
        out.put("action", action);
        if ("like".equals(action) || "unlike".equals(action)) {
            result = extras.like(aid, "like".equals(action));
            if (result == null || !result.optBoolean("ok", false)) {
                throw new IllegalStateException("点赞操作失败：" + (result == null ? "接口无响应" : s(result, "error", "接口无响应")));
            }
            out.put("accepted", true);
            out.put("liked", "like".equals(action));
        } else if ("coin".equals(action)) {
            int multiply = clamp(args.optInt("multiply", 1), 1, 2);
            boolean selectLike = args.optBoolean("select_like", false);
            result = extras.coin(aid, multiply, selectLike);
            if (result == null || !result.optBoolean("ok", false)) {
                throw new IllegalStateException("投币操作失败：" + (result == null ? "接口无响应" : s(result, "error", "接口无响应")));
            }
            out.put("accepted", true);
            out.put("multiply", multiply);
            out.put("select_like", selectLike);
        } else {
            throw new IllegalStateException("collect 的 action 只能是 like / unlike / coin（收藏请用 favorite）");
        }
        return outcome(out, ("coin".equals(action) ? "投币" : "like".equals(action) ? "点赞" : "取消点赞") + " · " + bvid);
    }

    private AgentModels.ToolOutcome follow(AgentModels.ToolState state, JSONObject args) throws Exception {
        requireWrite();
        String action = s(args, "action", "");
        if (!"follow".equals(action) && !"unfollow".equals(action)) {
            throw new IllegalStateException("follow 的 action 只能是 follow / unfollow");
        }
        long mid = args.optLong("mid", 0);
        if (mid <= 0) {
            String bvid = resolveBvid(args, state, "follow");
            JSONObject view = fetchView(bvid);
            JSONObject up = view.optJSONObject("up");
            mid = up == null ? 0 : up.optLong("mid", 0);
        }
        if (mid <= 0) throw new IllegalStateException("找不到要关注/取关的 UP 主 mid");
        boolean on = "follow".equals(action);
        JSONObject result = extras.follow(mid, on);
        if (result == null || !result.optBoolean("ok", false)) {
            throw new IllegalStateException("关注操作失败：" + (result == null ? "接口无响应" : s(result, "error", "接口无响应")));
        }
        JSONObject out = new JSONObject();
        out.put("accepted", true);
        out.put("action", action);
        out.put("mid", mid);
        out.put("followed", on);
        return outcome(out, (on ? "已关注 " : "已取关 ") + mid);
    }

    private AgentModels.ToolOutcome waitTool(JSONObject args) throws Exception {
        int seconds = clamp(args.optInt("seconds", 2), 1, 5);
        try {
            Thread.sleep(seconds * 1000L);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("已取消");
        }
        JSONObject out = new JSONObject();
        out.put("waited_s", seconds);
        return outcome(out, "等待 " + seconds + " 秒");
    }

    // ------------------------------------------------------------ web search

    private String plainGet(String url) throws Exception {
        Request request = new Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Referer", "https://www.bilibili.com/")
            .header("Accept", "*/*")
            .get().build();
        try (Response response = plainHttp.newCall(request).execute()) {
            int code = response.code();
            ResponseBody body = response.body();
            String text = body == null ? "" : body.string();
            if (!response.isSuccessful()) throw new IllegalStateException("HTTP " + code);
            return text;
        }
    }

    private String plainGetWeb(String url, String accept, String acceptLanguage) throws Exception {
        Request request = new Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Accept", accept)
            .header("Accept-Language", acceptLanguage)
            .get().build();
        try (Response response = plainHttp.newCall(request).execute()) {
            int code = response.code();
            ResponseBody body = response.body();
            String text = body == null ? "" : body.string();
            if (!response.isSuccessful()) throw new IllegalStateException("搜索接口返回 HTTP " + code);
            return text;
        }
    }

    private static String decodeEntities(String text) {
        if (text == null) return "";
        String out = text.replace("<![CDATA[", "").replace("]]>", "");
        out = stripHtml(out);
        out = out.replace("&#x27;", "'").replace("&#x2F;", "/").replace("&#39;", "'")
            .replace("&apos;", "'").replace("&#34;", "\"").replace("&hellip;", "…")
            .replace("&mdash;", "—").replace("&ndash;", "–").replace("&middot;", "·");
        out = out.replaceAll("&#(\\d+);", "");
        return out.replaceAll("\\s+", " ").trim();
    }

    private List<JSONObject> webSearch(String query, int limit) {
        String encoded;
        try {
            encoded = URLEncoder.encode(query, "UTF-8");
        } catch (Throwable ignored) {
            encoded = query;
        }
        List<JSONObject> results = new ArrayList<>();
        try {
            String body = plainGetWeb("https://www.bing.com/search?q=" + encoded + "&format=rss&setlang=zh-hans",
                "application/rss+xml,application/xml,text/xml", "zh-CN,zh;q=0.9,en;q=0.8");
            Matcher matcher = Pattern.compile("<item>(.*?)</item>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE).matcher(body);
            while (matcher.find() && results.size() < limit) {
                String item = matcher.group(1);
                String title = firstGroup(item, "<title>(.*?)</title>");
                String link = firstGroup(item, "<link>(.*?)</link>");
                String desc = firstGroup(item, "<description>(.*?)</description>");
                if (title.isEmpty() && link.isEmpty()) continue;
                JSONObject row = new JSONObject();
                row.put("title", AgentModels.clip(decodeEntities(title), 160));
                row.put("url", decodeEntities(link));
                row.put("snippet", AgentModels.clip(decodeEntities(desc), 500));
                results.add(row);
            }
        } catch (Throwable ignored) {
        }
        if (results.isEmpty()) {
            try {
                String body = plainGetWeb("https://html.duckduckgo.com/html/?q=" + encoded + "&kl=cn-zh",
                    "text/html,application/xhtml+xml", "zh-CN,zh;q=0.9,en;q=0.8");
                Matcher matcher = Pattern.compile(
                    "<a[^>]+class=\"[^\"]*result__a[^\"]*\"[^>]+href=\"([^\"]+)\"[^>]*>(.*?)</a>",
                    Pattern.DOTALL | Pattern.CASE_INSENSITIVE).matcher(body);
                while (matcher.find() && results.size() < limit) {
                    String link = decodeEntities(matcher.group(1));
                    String title = decodeEntities(matcher.group(2));
                    if (link.startsWith("//")) link = "https:" + link;
                    JSONObject row = new JSONObject();
                    row.put("title", AgentModels.clip(title, 160));
                    row.put("url", link);
                    row.put("snippet", "");
                    results.add(row);
                }
                Matcher snippets = Pattern.compile(
                    "<a[^>]+class=\"[^\"]*result__snippet[^\"]*\"[^>]*>(.*?)</a>",
                    Pattern.DOTALL | Pattern.CASE_INSENSITIVE).matcher(body);
                int index = 0;
                while (snippets.find() && index < results.size()) {
                    results.get(index).put("snippet", AgentModels.clip(decodeEntities(snippets.group(1)), 500));
                    index += 1;
                }
            } catch (Throwable ignored) {
            }
        }
        return results;
    }

    private static String firstGroup(String text, String regex) {
        Matcher matcher = Pattern.compile(regex, Pattern.DOTALL | Pattern.CASE_INSENSITIVE).matcher(text);
        return matcher.find() ? matcher.group(1) : "";
    }

    private AgentModels.ToolOutcome webSearch(JSONObject args) throws Exception {
        String query = s(args, "query", "").trim();
        if (query.isEmpty()) throw new IllegalStateException("web_search 需要 query");
        int limit = clamp(args.optInt("limit", 6), 1, 10);
        List<JSONObject> results = webSearch(query, limit);
        JSONArray array = new JSONArray();
        for (JSONObject row : results) array.put(row);
        JSONObject out = new JSONObject();
        out.put("query", query);
        out.put("count", array.length());
        out.put("results", array);
        return outcome(out, "网页搜索「" + query + "」· " + array.length() + " 条");
    }

    // -------------------------------------------------------------- knowledge

    private AgentModels.ToolOutcome knowledgeAdd(String scope, String tool, JSONObject args) throws Exception {
        String key = s(args, "key", "").trim();
        String value = s(args, "value", "").trim();
        if (key.isEmpty()) throw new IllegalStateException(tool + " 需要 key");
        if (value.isEmpty()) throw new IllegalStateException(tool + " 需要 value");
        store.knowledgeAdd(scope, key, value);
        JSONObject out = new JSONObject();
        out.put("action", "add");
        out.put("scope", scope);
        out.put("key", key);
        return outcome(out, "已新增" + AgentStore.scopeLabel(scope) + "：" + key);
    }

    private AgentModels.ToolOutcome knowledgeUpdate(String scope, String tool, JSONObject args) throws Exception {
        String key = s(args, "key", "").trim();
        String value = s(args, "value", "").trim();
        if (key.isEmpty()) throw new IllegalStateException(tool + " 需要 key");
        if (value.isEmpty()) throw new IllegalStateException(tool + " 需要 value");
        store.knowledgeUpdate(scope, key, value);
        JSONObject out = new JSONObject();
        out.put("action", "update");
        out.put("scope", scope);
        out.put("key", key);
        return outcome(out, "已修改" + AgentStore.scopeLabel(scope) + "：" + key);
    }

    private AgentModels.ToolOutcome knowledgeDelete(String scope, String tool, JSONObject args) throws Exception {
        String key = s(args, "key", "").trim();
        if (key.isEmpty()) throw new IllegalStateException(tool + " 需要 key");
        store.knowledgeDelete(scope, key);
        JSONObject out = new JSONObject();
        out.put("action", "delete");
        out.put("scope", scope);
        out.put("key", key);
        return outcome(out, "已删除" + AgentStore.scopeLabel(scope) + "：" + key);
    }

    // -------------------------------------------------------------- workspace

    private File workspaceRoot(AgentModels.ToolState state, AgentModels.Chat chat) {
        String chatId = chat == null || chat.id == null || chat.id.isEmpty() ? "default" : chat.id;
        File dir = store.workDir(chatId);
        if (state != null) state.workDir = dir.getAbsolutePath();
        return dir;
    }

    private File safeWorkspaceFile(File root, String rel, boolean allowRoot) throws Exception {
        String path = rel == null ? "" : rel.trim().replace('\\', '/');
        if (path.isEmpty()) {
            if (!allowRoot) throw new IllegalStateException("需要工作区内的相对文件路径");
            return root.getCanonicalFile();
        }
        if (path.startsWith("/") || path.matches("^[A-Za-z]:.*") || path.indexOf('\0') >= 0) {
            throw new IllegalStateException("只允许工作区内的相对路径");
        }
        File target = new File(root, path);
        String rootPath = root.getCanonicalPath();
        String targetPath = target.getCanonicalPath();
        if (!targetPath.equals(rootPath) && !targetPath.startsWith(rootPath + File.separator)) {
            throw new IllegalStateException("路径越界：只能访问工作区内的相对路径");
        }
        return target;
    }

    private static String relativePath(File root, File file) {
        try {
            String rootPath = root.getCanonicalPath();
            String path = file.getCanonicalPath();
            if (path.equals(rootPath)) return "";
            if (path.startsWith(rootPath + File.separator)) {
                return path.substring(rootPath.length() + 1).replace('\\', '/');
            }
        } catch (Throwable ignored) {
        }
        return file.getName();
    }

    private AgentModels.ToolOutcome workspaceList(AgentModels.ToolState state, JSONObject args, AgentModels.Chat chat) throws Exception {
        File root = workspaceRoot(state, chat);
        File target = safeWorkspaceFile(root, s(args, "path", ""), true);
        if (!target.exists()) throw new IllegalStateException("路径不存在：" + s(args, "path", ""));
        boolean recursive = args.optBoolean("recursive", false);
        int limit = clamp(args.optInt("limit", 200), 1, 500);
        List<File> queue = new ArrayList<>();
        queue.add(target);
        JSONArray entries = new JSONArray();
        boolean truncated = false;
        for (int index = 0; index < queue.size(); index += 1) {
            File current = queue.get(index);
            if (current.isDirectory()) {
                File[] children = current.listFiles();
                if (children != null) {
                    List<File> sorted = new ArrayList<>();
                    for (File child : children) sorted.add(child);
                    Collections.sort(sorted, new Comparator<File>() {
                        @Override
                        public int compare(File a, File b) {
                            return a.getName().compareToIgnoreCase(b.getName());
                        }
                    });
                    for (File child : sorted) {
                        if (entries.length() >= limit) {
                            truncated = true;
                            break;
                        }
                        JSONObject row = new JSONObject();
                        row.put("name", child.getName());
                        row.put("path", relativePath(root, child));
                        row.put("kind", child.isDirectory() ? "dir" : "file");
                        row.put("size", child.isDirectory() ? 0 : child.length());
                        row.put("modified", child.lastModified() / 1000L);
                        entries.put(row);
                        if (recursive && child.isDirectory()) queue.add(child);
                    }
                }
            }
            if (truncated) break;
        }
        if (target.isFile()) {
            // Listing a single file returns that file.
            JSONObject row = new JSONObject();
            row.put("name", target.getName());
            row.put("path", relativePath(root, target));
            row.put("kind", "file");
            row.put("size", target.length());
            row.put("modified", target.lastModified() / 1000L);
            entries.put(row);
        }
        JSONObject out = new JSONObject();
        out.put("path", relativePath(root, target));
        out.put("count", entries.length());
        out.put("entries", entries);
        out.put("truncated", truncated);
        return outcome(out, "工作区 · " + entries.length() + " 项");
    }

    private AgentModels.ToolOutcome workspaceRead(AgentModels.ToolState state, JSONObject args, AgentModels.Chat chat) throws Exception {
        File root = workspaceRoot(state, chat);
        String path = s(args, "path", "");
        if (path.trim().isEmpty()) throw new IllegalStateException("workspace_read 需要 path");
        File target = safeWorkspaceFile(root, path, false);
        if (!target.exists() || !target.isFile()) throw new IllegalStateException("文件不存在：" + path);
        int maxBytes = clamp(args.optInt("max_bytes", 65536), 1, 262144);
        long length = target.length();
        if (length > maxBytes) {
            throw new IllegalStateException("文件过大（" + length + " 字节，上限 " + maxBytes + " 字节）");
        }
        byte[] bytes = readBytes(target);
        String encoding = "base64".equals(s(args, "encoding", "text")) ? "base64" : "text";
        JSONObject out = new JSONObject();
        out.put("path", relativePath(root, target));
        out.put("encoding", encoding);
        out.put("bytes", bytes.length);
        out.put("content", "base64".equals(encoding)
            ? Base64.encodeToString(bytes, Base64.NO_WRAP)
            : new String(bytes, StandardCharsets.UTF_8));
        return outcome(out, "读取 " + out.optString("path") + " · " + bytes.length + " 字节");
    }

    private AgentModels.ToolOutcome workspaceWrite(AgentModels.ToolState state, JSONObject args, AgentModels.Chat chat) throws Exception {
        File root = workspaceRoot(state, chat);
        String path = s(args, "path", "");
        if (path.trim().isEmpty()) throw new IllegalStateException("workspace_write 需要 path");
        if (!args.has("content") || args.isNull("content")) throw new IllegalStateException("workspace_write 需要 content");
        String content = args.optString("content", "");
        File target = safeWorkspaceFile(root, path, false);
        File parent = target.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) throw new IllegalStateException("无法创建父文件夹");
        boolean append = args.optBoolean("append", false);
        boolean base64 = "base64".equals(s(args, "encoding", "text"));
        byte[] bytes;
        if (base64) {
            try {
                bytes = Base64.decode(content, Base64.DEFAULT);
            } catch (Throwable error) {
                throw new IllegalStateException("content 不是合法的 base64");
            }
        } else {
            bytes = content.getBytes(StandardCharsets.UTF_8);
        }
        try (FileOutputStream out = new FileOutputStream(target, append)) {
            out.write(bytes);
        }
        JSONObject out = new JSONObject();
        out.put("path", relativePath(root, target));
        out.put("bytes", bytes.length);
        out.put("appended", append);
        return outcome(out, "写入 " + out.optString("path") + " · " + bytes.length + " 字节");
    }

    private AgentModels.ToolOutcome workspaceMkdir(AgentModels.ToolState state, JSONObject args, AgentModels.Chat chat) throws Exception {
        File root = workspaceRoot(state, chat);
        String path = s(args, "path", "");
        if (path.trim().isEmpty()) throw new IllegalStateException("workspace_mkdir 需要 path");
        File target = safeWorkspaceFile(root, path, false);
        if (target.exists() && !target.isDirectory()) throw new IllegalStateException("同名文件已存在：" + path);
        if (!target.exists() && !target.mkdirs()) throw new IllegalStateException("创建文件夹失败：" + path);
        JSONObject out = new JSONObject();
        out.put("path", relativePath(root, target));
        out.put("created", true);
        return outcome(out, "已创建文件夹：" + out.optString("path"));
    }

    private static byte[] readBytes(File file) throws Exception {
        try (FileInputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) >= 0) out.write(buffer, 0, read);
            return out.toByteArray();
        }
    }

    // ----------------------------------------------------------- media tools

    private JSONObject viewForMedia(String bvid, long fallbackCid, long fallbackDuration,
                                    AgentModels.ToolState state, String[] titleOut) throws Exception {
        if (state != null && bvid.equals(state.openedBvid) && state.openedCid > 0) {
            if (titleOut != null) titleOut[0] = state.openedTitle;
            JSONObject cached = new JSONObject();
            cached.put("cid", state.openedCid);
            cached.put("duration_s", state.openedDurationS);
            cached.put("title", state.openedTitle == null ? "" : state.openedTitle);
            cached.put("aid", state.openedAid);
            return cached;
        }
        JSONObject view = fetchView(bvid);
        if (titleOut != null) titleOut[0] = s(view, "title", "");
        return view;
    }

    private String progressiveUrl(String bvid, long cid) throws Exception {
        String key = bvid + ":" + cid;
        long now = System.currentTimeMillis();
        synchronized (mediaUrlLock) {
            CachedMediaUrl cached = mediaUrlCache.get(key);
            if (cached != null && cached.url != null && !cached.url.isEmpty() && cached.expiresAt > now) {
                return cached.url;
            }
        }
        String resolved = fetchProgressiveUrl(bvid, cid);
        synchronized (mediaUrlLock) {
            CachedMediaUrl raced = mediaUrlCache.get(key);
            if (raced != null && raced.url != null && !raced.url.isEmpty()
                && raced.expiresAt > System.currentTimeMillis()) {
                return raced.url;
            }
            if (mediaUrlCache.size() >= 64) mediaUrlCache.clear();
            CachedMediaUrl entry = new CachedMediaUrl();
            entry.url = resolved;
            entry.expiresAt = System.currentTimeMillis() + MEDIA_URL_TTL_MS;
            mediaUrlCache.put(key, entry);
        }
        return resolved;
    }

    private String fetchProgressiveUrl(String bvid, long cid) throws Exception {
        String url = "https://api.bilibili.com/x/player/playurl?bvid=" + URLEncoder.encode(bvid, "UTF-8")
            + "&cid=" + cid + "&qn=32&fnval=0&platform=html5&high_quality=1";
        JSONObject json = callJson(url);
        if (json.optInt("code", -1) != 0) {
            throw new IllegalStateException("获取视频流失败：" + apiMessage(json, "playurl 不可用"));
        }
        JSONObject data = json.optJSONObject("data");
        JSONArray durl = data == null ? null : data.optJSONArray("durl");
        if (durl != null && durl.length() > 0) {
            JSONObject first = durl.optJSONObject(0);
            if (first != null) {
                String link = s(first, "url", "");
                if (!link.isEmpty()) return link;
                JSONArray backup = first.optJSONArray("backup_url");
                if (backup != null && backup.length() > 0) {
                    String alt = backup.optString(0, "");
                    if (!alt.isEmpty()) return alt;
                }
            }
        }
        throw new IllegalStateException("拿不到渐进视频流地址");
    }

    private File ensureMediaFile(String bvid, long cid, String url) throws Exception {
        File dir = new File(context.getCacheDir(), "agent_media");
        if (!dir.exists()) dir.mkdirs();
        String safe = bvid.replaceAll("[^A-Za-z0-9]", "_");
        File file = new File(dir, safe + "-" + cid + ".mp4");
        if (file.exists() && file.length() > 1024) return file;
        Request.Builder builder = new Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Referer", "https://www.bilibili.com/video/" + bvid);
        String cookieHeader = cookies.header();
        if (cookieHeader != null && !cookieHeader.isEmpty()) builder.header("Cookie", cookieHeader);
        File temp = new File(file.getAbsolutePath() + ".part");
        try (Response response = downloadHttp.newCall(builder.get().build()).execute()) {
            if (!response.isSuccessful()) throw new IllegalStateException("下载视频流失败：HTTP " + response.code());
            ResponseBody body = response.body();
            if (body == null) throw new IllegalStateException("下载视频流失败：空响应");
            try (InputStream in = body.byteStream(); FileOutputStream out = new FileOutputStream(temp)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = in.read(buffer)) >= 0) out.write(buffer, 0, read);
            }
        }
        if (!temp.renameTo(file)) {
            // Fall through: use the temp file path directly.
            return temp;
        }
        return file;
    }

    private Request.Builder mediaRangeRequest(String url, String bvid, long start, long end) {
        Request.Builder rb = new Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Referer", "https://www.bilibili.com/video/" + bvid)
            .header("Accept-Encoding", "identity")
            .header("Range", "bytes=" + start + "-" + end);
        String cookieHeader = cookies.header();
        if (cookieHeader != null && !cookieHeader.isEmpty()) rb.header("Cookie", cookieHeader);
        return rb;
    }

    private static long parseContentRangeTotal(String header) {
        if (header == null) return -1L;
        int slash = header.lastIndexOf('/');
        if (slash < 0 || slash + 1 >= header.length()) return -1L;
        String total = header.substring(slash + 1).trim();
        if ("*".equals(total)) return -1L;
        try {
            long value = Long.parseLong(total);
            return value > 0 ? value : -1L;
        } catch (Throwable ignored) {
            return -1L;
        }
    }

    private static byte[] readRangeBody(ResponseBody body, int expected) throws IOException {
        if (body == null) throw new IOException("视频流响应为空");
        if (expected <= 0) return new byte[0];
        byte[] data = new byte[expected];
        int filled = 0;
        try (InputStream in = body.byteStream()) {
            while (filled < expected) {
                int n = in.read(data, filled, expected - filled);
                if (n < 0) break;
                filled += n;
            }
        }
        if (filled == expected) return data;
        if (filled == 0) return new byte[0];
        return Arrays.copyOf(data, filled);
    }

    private File mediaRangeDir(String bvid, long cid) {
        String safe = bvid == null ? "video" : bvid.replaceAll("[^A-Za-z0-9]", "_");
        return new File(new File(context.getCacheDir(), "agent_media_range"), safe + "-" + cid);
    }

    private void writeRangeFile(File target, byte[] data) {
        try {
            File parent = target.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            File temp = new File(target.getAbsolutePath() + ".tmp-" + System.nanoTime());
            try (FileOutputStream out = new FileOutputStream(temp)) {
                out.write(data);
            }
            if (!temp.renameTo(target)) {
                if (target.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    target.delete();
                }
                if (!temp.renameTo(target)) {
                    //noinspection ResultOfMethodCallIgnored
                    temp.delete();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private void pruneMediaRangeCache() {
        try {
            long now = System.currentTimeMillis();
            synchronized (mediaUrlLock) {
                if (now - lastRangePruneAt < 60_000L) return;
                lastRangePruneAt = now;
            }
            File root = new File(context.getCacheDir(), "agent_media_range");
            if (!root.exists()) return;
            List<File> files = new ArrayList<>();
            collectRangeBlockFiles(root, files);
            if (files.size() <= MEDIA_RANGE_DISK_MAX_FILES) return;
            Collections.sort(files, new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return Long.compare(a.lastModified(), b.lastModified());
                }
            });
            int remove = files.size() - MEDIA_RANGE_DISK_KEEP_FILES;
            for (int i = 0; i < remove && i < files.size(); i += 1) {
                //noinspection ResultOfMethodCallIgnored
                files.get(i).delete();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void collectRangeBlockFiles(File dir, List<File> out) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.isDirectory()) {
                collectRangeBlockFiles(child, out);
            } else if (child.getName().endsWith(".bin")) {
                out.add(child);
            }
        }
    }

    /**
     * Random-access MediaDataSource backed by HTTP Range requests with a small
     * in-memory LRU plus a shared disk block cache. MediaMetadataRetriever can
     * seek around a remote MP4 without reconnecting or downloading the whole file.
     */
    private final class RangeMediaDataSource extends MediaDataSource {
        private final String bvid;
        private final long cid;
        private final String url;
        private final File dir;
        private final Object lock = new Object();
        private final LinkedHashMap<Long, byte[]> memory = new LinkedHashMap<Long, byte[]>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Long, byte[]> eldest) {
                return size() > MEDIA_RANGE_MEM_BLOCKS;
            }
        };
        private long size = -1L;
        private boolean closed;

        RangeMediaDataSource(String bvid, long cid, String url) {
            this.bvid = bvid;
            this.cid = cid;
            this.url = url;
            this.dir = mediaRangeDir(bvid, cid);
        }

        @Override
        public long getSize() throws IOException {
            synchronized (lock) {
                ensureSizeLocked();
                return size;
            }
        }

        private void ensureSizeLocked() throws IOException {
            if (size > 0) return;
            File meta = new File(dir, "size.txt");
            if (meta.exists()) {
                try {
                    long parsed = Long.parseLong(AgentStore.readText(meta).trim());
                    if (parsed > 0) {
                        size = parsed;
                        return;
                    }
                } catch (Throwable ignored) {
                }
            }
            long probeEnd = MEDIA_RANGE_BLOCK - 1L;
            Request.Builder rb = mediaRangeRequest(url, bvid, 0L, probeEnd);
            try (Response resp = rangeHttp.newCall(rb.build()).execute()) {
                int code = resp.code();
                if (code == 206) {
                    long total = parseContentRangeTotal(resp.header("Content-Range"));
                    if (total <= 0) throw new IOException("视频流缺少总长度");
                    int expected = (int) Math.min(total, (long) MEDIA_RANGE_BLOCK);
                    byte[] first = readRangeBody(resp.body(), expected);
                    if (first.length != expected) throw new IOException("视频流首段长度不符");
                    size = total;
                    writeRangeFile(new File(dir, "size.txt"), Long.toString(total).getBytes(StandardCharsets.UTF_8));
                    memory.put(0L, first);
                    writeRangeFile(new File(dir, "b0.bin"), first);
                    return;
                }
                if (code == 200) {
                    ResponseBody body = resp.body();
                    long length = body == null ? -1L : body.contentLength();
                    throw new IOException("视频流不支持 Range（HTTP 200" + (length > 0 ? "，" + length + " 字节" : "") + "）");
                }
                throw new IOException("读取视频流失败：HTTP " + code);
            }
        }

        private byte[] blockLocked(long blockIndex) throws IOException {
            if (closed) throw new IOException("data source closed");
            ensureSizeLocked();
            long start = blockIndex * MEDIA_RANGE_BLOCK;
            if (start >= size) return new byte[0];
            long end = Math.min(size - 1L, start + MEDIA_RANGE_BLOCK - 1L);
            int expected = (int) (end - start + 1L);
            byte[] cached = memory.get(blockIndex);
            if (cached != null && cached.length == expected) return cached;
            File blockFile = new File(dir, "b" + blockIndex + ".bin");
            if (blockFile.exists()) {
                try {
                    if (blockFile.length() == expected) {
                        byte[] disk = readBytes(blockFile);
                        if (disk.length == expected) {
                            memory.put(blockIndex, disk);
                            return disk;
                        }
                    }
                } catch (Throwable ignored) {
                }
                //noinspection ResultOfMethodCallIgnored
                blockFile.delete();
            }
            Request.Builder rb = mediaRangeRequest(url, bvid, start, end);
            try (Response resp = rangeHttp.newCall(rb.build()).execute()) {
                int code = resp.code();
                if (code != 206) throw new IOException("视频分段读取失败：HTTP " + code);
                byte[] data = readRangeBody(resp.body(), expected);
                if (data.length != expected) throw new IOException("视频分段长度不符");
                memory.put(blockIndex, data);
                writeRangeFile(blockFile, data);
                return data;
            }
        }

        @Override
        public int readAt(long position, byte[] buffer, int offset, int length) throws IOException {
            if (closed) return -1;
            if (buffer == null || position < 0 || offset < 0 || length < 0 || offset > buffer.length - length) return -1;
            synchronized (lock) {
                if (closed) return -1;
                ensureSizeLocked();
                if (position >= size) return -1;
                if (length == 0) return 0;
                int remaining = (int) Math.min((long) length, size - position);
                int copied = 0;
                while (copied < remaining) {
                    long pos = position + copied;
                    long blockIndex = pos / MEDIA_RANGE_BLOCK;
                    int inBlock = (int) (pos % MEDIA_RANGE_BLOCK);
                    byte[] block = blockLocked(blockIndex);
                    if (block.length <= inBlock) break;
                    int n = Math.min(remaining - copied, block.length - inBlock);
                    System.arraycopy(block, inBlock, buffer, offset + copied, n);
                    copied += n;
                }
                return copied > 0 ? copied : -1;
            }
        }

        @Override
        public void close() {
            synchronized (lock) {
                closed = true;
                memory.clear();
            }
        }
    }

    private static final class SheetResult {
        File file;
        int frames;
        int width;
        int height;
        final List<Long> times = new ArrayList<>();
    }

    private SheetResult buildSheet(String bvid, long cid, long startS, long endS, long intervalS,
                                   File outFile, long durationS) throws Exception {
        SheetResult result = new SheetResult();
        long effectiveEnd = Math.min(endS, durationS > 0 ? durationS : endS);
        for (int i = 0; i < SHEET_COLS * SHEET_ROWS; i += 1) {
            long t = startS + i * intervalS;
            if (t >= effectiveEnd) break;
            result.times.add(t);
        }
        if (result.times.isEmpty()) throw new IllegalStateException("这段视频没有可看的画面");
        String url = progressiveUrl(bvid, cid);
        long started = System.currentTimeMillis();
        SheetResult fast = tryBuildSheetRange(bvid, cid, url, result, outFile, started);
        if (fast != null) return fast;
        return buildSheetLegacy(bvid, cid, url, result, outFile, started);
    }

    private SheetResult tryBuildSheetRange(String bvid, long cid, String url, SheetResult result,
                                           File outFile, long started) {
        RangeMediaDataSource range = new RangeMediaDataSource(bvid, cid, url);
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(range);
            if (renderSheetFromRetriever(mmr, result, outFile)) {
                Log.i(TAG, "watch_clip sheet via range bvid=" + bvid + " frames=" + result.frames
                    + " ms=" + (System.currentTimeMillis() - started));
                return result;
            }
        } catch (Throwable error) {
            Log.w(TAG, "watch_clip range failed bvid=" + bvid + ": " + error.getMessage());
        } finally {
            try {
                mmr.release();
            } catch (Throwable ignored) {
            }
            try {
                range.close();
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private SheetResult buildSheetLegacy(String bvid, long cid, String url, SheetResult result,
                                         File outFile, long started) throws Exception {
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            try {
                mmr.setDataSource(url, mediaHeaders(bvid));
                if (renderSheetFromRetriever(mmr, result, outFile)) {
                    Log.i(TAG, "watch_clip sheet via remote bvid=" + bvid + " frames=" + result.frames
                        + " ms=" + (System.currentTimeMillis() - started));
                    return result;
                }
            } catch (Throwable networkError) {
                Log.w(TAG, "watch_clip remote failed bvid=" + bvid + ": " + networkError.getMessage());
            }
        } finally {
            try {
                mmr.release();
            } catch (Throwable ignored) {
            }
        }
        File media = ensureMediaFile(bvid, cid, url);
        MediaMetadataRetriever localMmr = new MediaMetadataRetriever();
        try {
            localMmr.setDataSource(media.getAbsolutePath());
            if (renderSheetFromRetriever(localMmr, result, outFile)) {
                Log.i(TAG, "watch_clip sheet via local bvid=" + bvid + " frames=" + result.frames
                    + " ms=" + (System.currentTimeMillis() - started));
                return result;
            }
        } finally {
            try {
                localMmr.release();
            } catch (Throwable ignored) {
            }
        }
        throw new IllegalStateException("没有抽到任何画面");
    }

    private boolean renderSheetFromRetriever(MediaMetadataRetriever mmr, SheetResult result,
                                             File outFile) throws Exception {
        Bitmap sheet = Bitmap.createBitmap(SHEET_COLS * CELL_W, SHEET_ROWS * CELL_H, Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(sheet);
            canvas.drawColor(Color.BLACK);
            Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            textPaint.setColor(Color.WHITE);
            textPaint.setTextSize(CELL_H * 0.17f);
            textPaint.setFakeBoldText(true);
            textPaint.setShadowLayer(3f, 0f, 1f, Color.BLACK);
            Paint labelBg = new Paint();
            labelBg.setColor(Color.argb(150, 0, 0, 0));
            Paint emptyPaint = new Paint();
            emptyPaint.setColor(Color.rgb(24, 24, 24));
            int frames = 0;
            for (int i = 0; i < result.times.size(); i += 1) {
                long t = result.times.get(i);
                Bitmap frame = null;
                try {
                    if (Build.VERSION.SDK_INT >= 27) {
                        frame = mmr.getScaledFrameAtTime(t * 1_000_000L,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC, CELL_W, CELL_H);
                    }
                } catch (Throwable ignored) {
                }
                if (frame == null) {
                    try {
                        frame = mmr.getFrameAtTime(t * 1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                    } catch (Throwable ignored) {
                    }
                }
                int col = i % SHEET_COLS;
                int row = i / SHEET_COLS;
                RectF dst = new RectF(col * CELL_W, row * CELL_H, (col + 1) * CELL_W, (row + 1) * CELL_H);
                canvas.drawRect(dst, emptyPaint);
                if (frame != null) {
                    try {
                        drawCenterCrop(canvas, frame, dst);
                        frames += 1;
                    } finally {
                        try {
                            frame.recycle();
                        } catch (Throwable ignored) {
                        }
                    }
                }
                String label = AgentModels.mmss(t);
                float textWidth = textPaint.measureText(label);
                float pad = 4f;
                canvas.drawRect(dst.left, dst.top, dst.left + textWidth + pad * 2, dst.top + textPaint.getTextSize() + pad * 1.4f, labelBg);
                canvas.drawText(label, dst.left + pad, dst.top + textPaint.getTextSize() + pad * 0.5f, textPaint);
            }
            result.frames = frames;
            result.width = sheet.getWidth();
            result.height = sheet.getHeight();
            if (frames <= 0) return false;
            File parent = outFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            try (FileOutputStream out = new FileOutputStream(outFile)) {
                sheet.compress(Bitmap.CompressFormat.JPEG, 80, out);
            }
            result.file = outFile;
            pruneMediaRangeCache();
            return true;
        } finally {
            try {
                sheet.recycle();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void drawCenterCrop(Canvas canvas, Bitmap bitmap, RectF dst) {
        int bw = bitmap.getWidth();
        int bh = bitmap.getHeight();
        if (bw <= 0 || bh <= 0) return;
        float dstRatio = dst.width() / dst.height();
        float srcRatio = bw / (float) bh;
        Rect src;
        if (srcRatio > dstRatio) {
            int w = Math.round(bh * dstRatio);
            int left = (bw - w) / 2;
            src = new Rect(left, 0, left + w, bh);
        } else {
            int h = Math.round(bw / dstRatio);
            int top = (bh - h) / 2;
            src = new Rect(0, top, bw, top + h);
        }
        canvas.drawBitmap(bitmap, src, dst, null);
    }

    private AgentModels.ImageRef registerImage(AgentModels.Chat chat, SheetResult sheet, String label) {
        String chatId = chat == null || chat.id == null || chat.id.isEmpty() ? "default" : chat.id;
        String key = AgentModels.nextId("sheet");
        File dir = store.imageDir(chatId);
        File dest = new File(dir, key + ".jpg");
        try {
            if (sheet.file != null && !sheet.file.getAbsolutePath().equals(dest.getAbsolutePath())) {
                if (!sheet.file.renameTo(dest)) {
                    byte[] bytes = readBytes(sheet.file);
                    try (FileOutputStream out = new FileOutputStream(dest)) {
                        out.write(bytes);
                    }
                    //noinspection ResultOfMethodCallIgnored
                    sheet.file.delete();
                }
            }
        } catch (Throwable ignored) {
        }
        AgentModels.ImageRef ref = new AgentModels.ImageRef(key, label, dest.getAbsolutePath(),
            sheet.width, sheet.height, dest.length());
        return ref;
    }

    private static long satAdd(long a, long b) {
        if (b > 0 && a > Long.MAX_VALUE - b) return Long.MAX_VALUE;
        return a + b;
    }

    private AgentModels.ToolOutcome watchClip(AgentModels.ToolState state, JSONObject args, AgentModels.Chat chat) throws Exception {
        String bvid = s(args, "bvid", "").trim();
        if (bvid.isEmpty()) {
            throw new IllegalStateException("watch_clip 需要 bvid；它是独立工具，可以直接看任意视频，不依赖当前打开或正在播放的视频");
        }
        String[] title = new String[]{""};
        JSONObject view = viewForMedia(bvid, 0, 0, state, title);
        long cid = view.optLong("cid", 0);
        long durationS = Math.max(1, view.optLong("duration_s", 0));
        long startS = Math.max(0, args.optLong("start_s", 0));
        if (startS >= durationS) throw new IllegalStateException("start_s 超出视频时长 " + AgentModels.mmss(durationS));
        long intervalS = clamp((int) args.optLong("interval_s", 1L), 1, WATCH_CLIP_MAX_INTERVAL_S);
        boolean hasWindow = args.has("window_s") && !args.isNull("window_s");
        long windowS = hasWindow ? args.optLong("window_s", 0) : 0;
        if (hasWindow && windowS <= 0) throw new IllegalStateException("window_s 必须大于 0");
        boolean hasMaxSheets = args.has("max_sheets") && !args.isNull("max_sheets");
        int maxSheets = hasMaxSheets ? args.optInt("max_sheets", 1)
            : (hasWindow ? WATCH_CLIP_MAX_SHEETS : 1);
        maxSheets = clamp(maxSheets, 1, WATCH_CLIP_MAX_SHEETS);
        long maxFrames = (long) maxSheets * SHEET_FRAMES;
        // Without window_s the agent asks for N full sheets (default 1 = 30
        // frames, the legacy behaviour). With window_s the tool auto-sizes the
        // number of sheets to cover that window, up to max_sheets.
        long requestedWindowS = hasWindow ? windowS : intervalS * maxFrames;
        long requestedEnd = satAdd(startS, requestedWindowS);
        long targetEnd = Math.min(requestedEnd, durationS);
        if (targetEnd <= startS) throw new IllegalStateException("这段视频没有可看的画面");
        List<Long> times = new ArrayList<>();
        for (long i = 0; i < maxFrames; i += 1) {
            long t = satAdd(startS, i * intervalS);
            if (t >= targetEnd) break;
            times.add(t);
        }
        if (times.isEmpty()) throw new IllegalStateException("这段视频没有可看的画面");
        long lastTime = times.get(times.size() - 1);
        long nextTime = satAdd(lastTime, intervalS);
        boolean truncated = nextTime < targetEnd;
        long endS = truncated ? nextTime : targetEnd;
        boolean clamped = requestedEnd > durationS && !truncated;
        String trimNote = clamped
            ? "视频只到 " + AgentModels.mmss(durationS) + "，尾部已截到片尾" : "";
        if (state == null) state = new AgentModels.ToolState();
        if (state.workDir == null || state.workDir.isEmpty()) {
            String chatId = chat == null || chat.id == null || chat.id.isEmpty() ? "default" : chat.id;
            state.workDir = store.workDir(chatId).getAbsolutePath();
        }
        int clipNo = state.clipCount + 1;
        File clipDir = new File(state.workDir, String.format(Locale.US, "clip-%02d", clipNo));
        if (!clipDir.exists()) clipDir.mkdirs();

        long buildStarted = System.currentTimeMillis();
        progressiveUrl(bvid, cid); // warm the shared URL cache before parallel sheets
        int totalSheets = (times.size() + SHEET_FRAMES - 1) / SHEET_FRAMES;
        List<Future<SheetResult>> futures = new ArrayList<>();
        final long[] sheetBounds = new long[totalSheets * 2];
        for (int sheetIndex = 0; sheetIndex < totalSheets; sheetIndex += 1) {
            int from = sheetIndex * SHEET_FRAMES;
            int to = Math.min(times.size(), from + SHEET_FRAMES);
            long sheetStart = times.get(from);
            long sheetEnd = to < times.size() ? times.get(to) : endS;
            sheetBounds[sheetIndex * 2] = sheetStart;
            sheetBounds[sheetIndex * 2 + 1] = sheetEnd;
            final long fStart = sheetStart;
            final long fEnd = sheetEnd;
            final File outFile = new File(clipDir, String.format(Locale.US, "sheet-%02d.jpg", sheetIndex + 1));
            futures.add(SHEET_POOL.submit(new Callable<SheetResult>() {
                @Override
                public SheetResult call() throws Exception {
                    return buildSheet(bvid, cid, fStart, fEnd, intervalS, outFile, durationS);
                }
            }));
        }
        List<SheetResult> sheets = new ArrayList<>();
        try {
            for (Future<SheetResult> future : futures) sheets.add(future.get());
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            for (Future<SheetResult> future : futures) future.cancel(true);
            throw new IllegalStateException("抽帧已中断");
        } catch (ExecutionException ee) {
            for (Future<SheetResult> future : futures) future.cancel(true);
            Throwable cause = ee.getCause() == null ? ee : ee.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            throw new Exception(messageOf(cause));
        }

        List<AgentModels.ImageRef> images = new ArrayList<>();
        JSONArray sheetInfos = new JSONArray();
        int totalFrames = 0;
        long totalBytes = 0;
        for (int sheetIndex = 0; sheetIndex < sheets.size(); sheetIndex += 1) {
            SheetResult sheet = sheets.get(sheetIndex);
            long sheetStart = sheetBounds[sheetIndex * 2];
            long sheetEnd = sheetBounds[sheetIndex * 2 + 1];
            totalFrames += sheet.frames;
            String label = AgentModels.mmss(sheetStart) + "–" + AgentModels.mmss(sheetEnd) + " · "
                + (totalSheets > 1 ? ("第 " + (sheetIndex + 1) + "/" + totalSheets + " 张") : "第 1 张");
            AgentModels.ImageRef ref = registerImage(chat, sheet, label);
            images.add(ref);
            totalBytes += ref.bytes;
            JSONObject info = new JSONObject();
            info.put("index", sheetIndex + 1);
            info.put("start_s", sheetStart);
            info.put("end_s", sheetEnd);
            info.put("frame_count", sheet.frames);
            sheetInfos.put(info);
        }
        state.clipCount = clipNo;
        Log.i(TAG, "watch_clip done bvid=" + bvid + " sheets=" + totalSheets + " frames=" + totalFrames
            + " interval=" + intervalS + " span=" + startS + "-" + endS
            + (truncated ? " next=" + nextTime : "") + " clamped=" + clamped
            + " ms=" + (System.currentTimeMillis() - buildStarted));

        JSONObject out = new JSONObject();
        out.put("bvid", bvid);
        out.put("start_s", startS);
        out.put("end_s", endS);
        out.put("requested_span_s", requestedWindowS);
        out.put("requested_end_s", requestedEnd);
        out.put("clamped", clamped);
        out.put("truncated", truncated);
        if (truncated) out.put("next_start_s", nextTime);
        out.put("focus", s(args, "focus", ""));
        out.put("frame_count", totalFrames);
        out.put("image_count", images.size());
        out.put("interval_s", intervalS);
        out.put("frames_per_sheet", SHEET_FRAMES);
        out.put("sheet_count", images.size());
        out.put("max_sheets", maxSheets);
        out.put("sheets", sheetInfos);
        StringBuilder note = new StringBuilder();
        note.append("画面拼图随后附上（").append(images.size())
            .append(" 张，按时间顺序；每张 6×5 格，单格左上角是时间戳）");
        if (truncated) {
            note.append("；本次达到 max_sheets=").append(maxSheets).append(" 张上限，还有画面未返回，下次从 start_s=")
                .append(nextTime).append("（").append(AgentModels.mmss(nextTime)).append("）继续");
        }
        if (!trimNote.isEmpty()) note.append("；").append(trimNote);
        out.put("note", note.toString());
        StringBuilder summary = new StringBuilder();
        summary.append(AgentModels.mmss(startS)).append("–").append(AgentModels.mmss(endS))
            .append(" · 每 ").append(intervalS).append("s · ").append(totalFrames).append(" 帧 / ")
            .append(images.size()).append(" 张");
        if (truncated) summary.append(" · 已达 ").append(maxSheets).append(" 张上限，下次从 ")
            .append(AgentModels.mmss(nextTime)).append(" 继续");
        if (!trimNote.isEmpty()) summary.append(" · ").append(trimNote);
        AgentModels.ToolOutcome result = outcome(out, summary.toString());
        result.images = images;
        result.bytes = totalBytes;
        return result;
    }

    // ------------------------------------------------------- poster / keywords

    private AgentModels.ToolOutcome makePoster(AgentModels.ToolState state, JSONObject args, AgentModels.Chat chat) throws Exception {
        JSONObject draft = new JSONObject(args.toString());
        String bvid = s(draft, "bvid", "").trim();
        if (bvid.isEmpty() && state != null) bvid = state.openedBvid;
        if (bvid.isEmpty()) throw new IllegalStateException("make_poster 需要 bvid 或当前打开的视频");
        draft.put("bvid", bvid);
        String content = draft.optString("content_type", "");
        if (content.isEmpty()) draft.put("content_type", "other");
        JSONObject blocks = null;
        JSONArray blockArray = draft.optJSONArray("blocks");
        if (blockArray == null || blockArray.length() == 0) {
            // Ensure there is at least a readable body when the model only sent a summary.
            JSONArray fallback = new JSONArray();
            JSONObject block = new JSONObject();
            block.put("type", "text");
            block.put("title", s(draft, "title", "画报"));
            block.put("text", s(draft, "summary", s(draft, "take", "")));
            fallback.put(block);
            draft.put("blocks", fallback);
        }
        String id = AgentModels.nextId("poster");
        draft.put("id", id);
        draft.put("created_at", System.currentTimeMillis() / 1000L);
        File dir = new File(store.workDir(chat == null || chat.id == null || chat.id.isEmpty() ? "default" : chat.id), "posters");
        if (!dir.exists()) dir.mkdirs();
        File file = new File(dir, id + ".json");
        AgentStore.writeText(file, AgentModels.pretty(draft));
        // A readable Markdown copy so the user can open it from the workspace.
        StringBuilder md = new StringBuilder();
        md.append("# ").append(s(draft, "title", "赛博画报")).append("\n\n");
        if (!s(draft, "summary", "").isEmpty()) md.append(s(draft, "summary", "")).append("\n\n");
        if (blockArray != null) {
            for (int i = 0; i < blockArray.length(); i += 1) {
                JSONObject block = blockArray.optJSONObject(i);
                if (block == null) continue;
                String type = s(block, "type", "text");
                String blockTitle = s(block, "title", "");
                if (!blockTitle.isEmpty()) md.append("## ").append(blockTitle).append("\n\n");
                if ("text".equals(type)) md.append(s(block, "text", "")).append("\n\n");
                else if ("clip".equals(type)) md.append("> 视频片段 ").append(block.optDouble("start_s", 0)).append("s–")
                    .append(block.optDouble("end_s", 0)).append("s：").append(s(block, "text", "")).append("\n\n");
                else if ("image".equals(type)) md.append("![")
                    .append(s(block, "caption", blockTitle)).append("](").append(s(block, "at_s", "")).append("s 画面)\n\n");
            }
        }
        String take = s(draft, "take", "");
        if (!take.isEmpty()) md.append("**我的判断：** ").append(take).append("\n\n");
        File markdown = new File(dir, id + ".md");
        AgentStore.writeText(markdown, md.toString());
        JSONObject out = new JSONObject();
        out.put("id", id);
        out.put("bvid", bvid);
        out.put("title", s(draft, "title", "赛博画报"));
        out.put("content_type", draft.optString("content_type", "other"));
        out.put("status", "saved");
        out.put("file", file.getAbsolutePath());
        out.put("markdown", markdown.getAbsolutePath());
        out.put("message", "画报已生成并保存在工作区 posters/" + id + ".json 与 .md。");
        AgentModels.ToolOutcome result = outcome(out, "已生成赛博画报");
        result.bytes = file.length() + markdown.length();
        return result;
    }

    private static JSONObject extractJsonObject(String text) {
        if (text == null) return null;
        String trimmed = text.trim();
        if (trimmed.startsWith("```")) {
            int first = trimmed.indexOf('\n');
            int last = trimmed.lastIndexOf("```");
            if (first >= 0 && last > first) trimmed = trimmed.substring(first + 1, last).trim();
        }
        int start = trimmed.indexOf('{');
        int end = trimmed.lastIndexOf('}');
        if (start < 0) return null;
        String body = end > start ? trimmed.substring(start, end + 1) : trimmed.substring(start);
        try {
            return new JSONObject(body);
        } catch (Throwable first) {
            try {
                return new JSONObject(repairUnescapedJsonQuotes(body));
            } catch (Throwable second) {
                try {
                    // Some model replies are cut off by the output budget; keep the
                    // complete prefix rather than discarding every parsed segment.
                    return new JSONObject(repairTruncatedJson(repairUnescapedJsonQuotes(body)));
                } catch (Throwable ignored) {
                    return null;
                }
            }
        }
    }

    private AgentModels.Ask callJsonLlm(JSONArray messages, int maxTokens) throws Exception {
        if (!ProviderStore.hasUsableConfig(context)) {
            throw new IllegalStateException("需要先在 Agent 设置里配置模型服务");
        }
        Exception last = null;
        for (int attempt = 0; attempt < 2; attempt += 1) {
            try {
                return AgentLlm.get().askJson(aiKey(), aiModel(), messages, maxTokens);
            } catch (Exception error) {
                last = error;
                String message = messageOf(error).toLowerCase(Locale.ROOT);
                if (message.contains("http 400") || message.contains("http 401") || message.contains("http 403")
                    || message.contains("http 404") || attempt == 1) {
                    throw error;
                }
                Thread.sleep(800);
            }
        }
        throw last == null ? new IllegalStateException("模型调用失败") : last;
    }

    private AgentModels.ToolOutcome videoKeywords(AgentModels.ToolState state, JSONObject args) throws Exception {
        String bvid = s(args, "bvid", "").trim();
        if (bvid.isEmpty() && state != null) bvid = state.openedBvid;
        if (bvid.isEmpty()) throw new IllegalStateException("video_keywords 需要 bvid 或当前打开的视频");
        int intervalS = clamp(args.optInt("interval_s", 10), 1, 60);
        boolean includeText = args.optBoolean("include_text", false);
        JSONArray focus = args.optJSONArray("focus");
        JSONArray focusList = focus == null ? new JSONArray() : focus;
        long cid;
        long durationS;
        String title = "";
        List<AgentModels.VideoCue> cues;
        if (state != null && bvid.equals(state.openedBvid)) {
            cid = state.openedCid;
            durationS = state.openedDurationS;
            title = state.openedTitle == null ? "" : state.openedTitle;
            cues = state.openedCues;
            if (cues == null || cues.isEmpty()) {
                cues = fetchCues(bvid, cid, durationS);
                state.openedCues = new ArrayList<>(cues);
            }
        } else {
            JSONObject view = fetchView(bvid);
            cid = view.optLong("cid", 0);
            durationS = view.optLong("duration_s", 0);
            title = s(view, "title", "");
            cues = fetchCues(bvid, cid, durationS);
        }
        if (durationS <= 0) throw new IllegalStateException("视频时长未知，无法分段");
        boolean hasSubs = cues != null && !cues.isEmpty();
        JSONArray normalized = new JSONArray();
        long coveredEnd = durationS;
        String coverageNote = "";
        if (hasSubs) {
            // Keep each model call small enough for the output budget. Long videos
            // are split into chunks instead of asking for hundreds of segments in
            // one JSON reply (which truncates and fails parsing).
            long maxSegmentsPerCall = 80L;
            long chunkSpan = Math.max(1L, maxSegmentsPerCall * intervalS);
            long chunks = (durationS + chunkSpan - 1) / chunkSpan;
            if (chunks > 24L) {
                intervalS = clamp((int) Math.ceil(durationS / (double) (maxSegmentsPerCall * 24L)), 1, 60);
                chunkSpan = Math.max(1L, maxSegmentsPerCall * intervalS);
                chunks = (durationS + chunkSpan - 1) / chunkSpan;
                coverageNote = "视频较长，interval_s 已自动调整为 " + intervalS + " 秒以避免单次输出过长。";
            }
            for (long rangeStart = 0; rangeStart < durationS; rangeStart += chunkSpan) {
                long rangeEnd = Math.min(durationS, rangeStart + chunkSpan);
                boolean anyCue = false;
                if (cues != null) {
                    for (AgentModels.VideoCue cue : cues) {
                        if (cue.endS > rangeStart && cue.startS < rangeEnd) {
                            anyCue = true;
                            break;
                        }
                    }
                }
                if (!anyCue) {
                    appendEmptyKeywordSegments(normalized, rangeStart, rangeEnd, intervalS, includeText);
                    continue;
                }
                String prompt = keywordPrompt(title, bvid, rangeStart, rangeEnd, intervalS,
                    includeText, focusList, cues, true);
                JSONArray messages = new JSONArray();
                messages.put(new JSONObject().put("role", "system").put("content",
                    "你是视频内容分析助手。只输出 JSON，不要输出 Markdown 或额外解释。"));
                messages.put(new JSONObject().put("role", "user").put("content", prompt));
                AgentModels.Ask answer = callJsonLlm(messages, 8192);
                JSONObject parsed = extractJsonObject(answer.content);
                if (parsed == null) {
                    throw new IllegalStateException("关键词模型返回的不是合法 JSON（区间 " + AgentModels.mmss(rangeStart)
                        + "–" + AgentModels.mmss(rangeEnd) + "）：" + AgentModels.clip(answer.content, 160));
                }
                JSONArray segments = parsed.optJSONArray("segments");
                if (segments == null) segments = parsed.optJSONArray("data");
                if (segments == null) throw new IllegalStateException("关键词结果缺少 segments");
                appendKeywordSegments(normalized, segments, rangeStart, rangeEnd, intervalS, includeText);
            }
        } else {
            // Without subtitles one 6x5 sheet only covers interval_s * 30 seconds.
            // Ask only for that covered range and report it, instead of demanding
            // full-video coverage from footage the model never saw.
            coveredEnd = Math.min(durationS, (long) intervalS * 30L);
            String prompt = keywordPrompt(title, bvid, 0, coveredEnd, intervalS,
                includeText, focusList, null, false);
            JSONArray userParts = new JSONArray();
            userParts.put(new JSONObject().put("type", "text").put("text", prompt));
            File tempDir = new File(context.getCacheDir(), "agent_keywords");
            if (!tempDir.exists()) tempDir.mkdirs();
            SheetResult sheet = buildSheet(bvid, cid, 0, coveredEnd, intervalS,
                new File(tempDir, "kw-" + System.currentTimeMillis() + ".jpg"), durationS);
            byte[] bytes = readBytes(sheet.file);
            String dataUrl = "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP);
            userParts.put(new JSONObject().put("type", "image_url").put("image_url",
                new JSONObject().put("url", dataUrl).put("detail", "high")));
            //noinspection ResultOfMethodCallIgnored
            sheet.file.delete();
            JSONArray messages = new JSONArray();
            messages.put(new JSONObject().put("role", "system").put("content",
                "你是视频内容分析助手。只输出 JSON，不要输出 Markdown 或额外解释。"));
            messages.put(new JSONObject().put("role", "user").put("content", userParts));
            AgentModels.Ask answer = callJsonLlm(messages, 8192);
            JSONObject parsed = extractJsonObject(answer.content);
            if (parsed == null) {
                throw new IllegalStateException("关键词模型返回的不是合法 JSON：" + AgentModels.clip(answer.content, 160));
            }
            JSONArray segments = parsed.optJSONArray("segments");
            if (segments == null) segments = parsed.optJSONArray("data");
            if (segments == null) throw new IllegalStateException("关键词结果缺少 segments");
            appendKeywordSegments(normalized, segments, 0, coveredEnd, intervalS, includeText);
            if (coveredEnd < durationS) {
                coverageNote = "无字幕视频本次只看了前 " + AgentModels.mmss(coveredEnd) + " 的画面，后续 "
                    + AgentModels.mmss(coveredEnd) + "–" + AgentModels.mmss(durationS) + " 未抽帧；需要时可用 watch_clip 继续查看。";
            }
        }
        List<JSONObject> ordered = new ArrayList<>();
        for (int i = 0; i < normalized.length(); i += 1) {
            JSONObject row = normalized.optJSONObject(i);
            if (row != null) ordered.add(row);
        }
        Collections.sort(ordered, new Comparator<JSONObject>() {
            @Override
            public int compare(JSONObject a, JSONObject b) {
                int startCmp = Long.compare(a.optLong("start_s", 0L), b.optLong("start_s", 0L));
                return startCmp != 0 ? startCmp : Long.compare(a.optLong("end_s", 0L), b.optLong("end_s", 0L));
            }
        });
        JSONArray unique = new JSONArray();
        int totalKeywords = 0;
        long lastStart = Long.MIN_VALUE;
        for (JSONObject row : ordered) {
            long start = row.optLong("start_s", 0L);
            if (start == lastStart) continue;
            lastStart = start;
            JSONArray keywords = row.optJSONArray("keywords");
            totalKeywords += keywords == null ? 0 : keywords.length();
            unique.put(row);
        }
        if (unique.length() == 0) throw new IllegalStateException("关键词结果没有可用分段");
        JSONObject out = new JSONObject();
        out.put("bvid", bvid);
        out.put("title", AgentModels.clip(title, 120));
        out.put("duration_s", durationS);
        out.put("interval_s", intervalS);
        out.put("source", hasSubs ? "official_subtitle" : "vision");
        out.put("focus", focusList);
        out.put("covered_end_s", coveredEnd);
        out.put("has_more", coveredEnd < durationS);
        if (!coverageNote.isEmpty()) out.put("note", coverageNote);
        out.put("segment_count", unique.length());
        out.put("segments", unique);
        return outcome(out, "视频关键字 · " + unique.length() + " 段 · " + totalKeywords + " 个");
    }

    private static String keywordPrompt(String title, String bvid, long rangeStart, long rangeEnd,
                                        int intervalS, boolean includeText, JSONArray focusList,
                                        List<AgentModels.VideoCue> cues, boolean hasSubs) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("请把视频《").append(AgentModels.clip(title, 80)).append("》（bvid ").append(bvid)
            .append("）从 ").append(AgentModels.mmss(rangeStart)).append(" 到 ").append(AgentModels.mmss(rangeEnd))
            .append("（").append(rangeStart).append("–").append(rangeEnd).append(" 秒）按每 ").append(intervalS)
            .append(" 秒一段切分，提取每段尽可能多的关键词。只返回一个 JSON 对象，格式：")
            .append("{\"segments\":[{\"start_s\":").append(rangeStart).append(",\"end_s\":")
            .append(Math.min(rangeEnd, rangeStart + intervalS))
            .append(",\"keywords\":[\"…\"],\"groups\":{},\"text\":\"…\"}]}。")
            .append("segments 必须从 ").append(rangeStart).append(" 秒连续覆盖到 ").append(rangeEnd)
            .append(" 秒，每段包含 start_s、end_s、keywords（字符串数组），不要超出这个范围；只能依据下面提供的材料，没有依据的部分关键词留空，不要编造。");
        if (focusList != null && focusList.length() > 0) {
            prompt.append("如果有 groups 字段：按这些关注点分组，键名原样使用：").append(focusList).append("。");
        }
        if (includeText) prompt.append("每段还要有 text 字段：用一两句话说明这一段讲了什么。");
        if (hasSubs) {
            prompt.append("\n\n以下是官方字幕，按时间顺序（[秒] 文本）：\n");
            int clipChars = 0;
            if (cues != null) {
                for (AgentModels.VideoCue cue : cues) {
                    if (cue.endS <= rangeStart || cue.startS >= rangeEnd) continue;
                    String line = "[" + Math.round(cue.startS) + "s] " + cue.text + "\n";
                    if (clipChars + line.length() > 14000) break;
                    prompt.append(line);
                    clipChars += line.length();
                }
            }
            if (includeText) prompt.append("注意：text 只写这一段字幕的概括，不要编造画面。");
        } else {
            prompt.append("\n\n这个视频没有官方字幕。下面附上一张按时间顺序排列的画面拼图（6 列 × 5 行，每格左上角是时间戳，每格间隔 ")
                .append(intervalS).append(" 秒），只覆盖从 ").append(AgentModels.mmss(rangeStart)).append(" 到 ")
                .append(AgentModels.mmss(rangeEnd)).append(" 秒（共 ").append(Math.max(0L, rangeEnd - rangeStart))
                .append(" 秒）。请只根据这张拼图里实际看到的画面和屏幕文字提取关键词")
                .append(includeText ? "，并在每段写 text 概述画面内容。" : "。");
        }
        return prompt.toString();
    }

    private static void appendKeywordSegments(JSONArray target, JSONArray segments, long rangeStart, long rangeEnd,
                                               int intervalS, boolean includeText) throws Exception {
        if (segments == null) return;
        for (int i = 0; i < segments.length(); i += 1) {
            JSONObject row = segments.optJSONObject(i);
            if (row == null) continue;
            long start = row.optLong("start_s", rangeStart + (long) i * intervalS);
            long end = row.optLong("end_s", start + intervalS);
            if (start < rangeStart) start = rangeStart;
            if (start >= rangeEnd) continue;
            start = Math.min(start, rangeEnd);
            if (end <= start) end = Math.min(rangeEnd, start + Math.max(1, intervalS));
            if (end > rangeEnd) end = rangeEnd;
            if (end <= start) continue;
            JSONObject item = new JSONObject();
            item.put("start_s", start);
            item.put("end_s", end);
            JSONArray keywords = row.optJSONArray("keywords");
            if (keywords == null) keywords = new JSONArray();
            item.put("keywords", keywords);
            if (row.has("groups")) item.put("groups", row.opt("groups"));
            if (includeText) item.put("text", s(row, "text", ""));
            target.put(item);
        }
    }

    private static void appendEmptyKeywordSegments(JSONArray target, long rangeStart, long rangeEnd,
                                                   int intervalS, boolean includeText) throws Exception {
        for (long t = rangeStart; t < rangeEnd; t += Math.max(1, intervalS)) {
            long end = Math.min(rangeEnd, t + Math.max(1, intervalS));
            if (end <= t) break;
            JSONObject item = new JSONObject();
            item.put("start_s", t);
            item.put("end_s", end);
            item.put("keywords", new JSONArray());
            if (includeText) item.put("text", "");
            target.put(item);
        }
    }

    // ----------------------------------------------------------- stats/tools

    private AgentModels.ToolOutcome analyzeTaste() throws Exception {
        JSONArray historyItems = new JSONArray();
        JSONObject history = null;
        try {
            history = extras.history(1, null);
        } catch (Throwable ignored) {
        }
        if (history != null && history.optBoolean("ok", false)) {
            JSONArray list = history.optJSONArray("items");
            if (list != null) {
                for (int i = 0; i < list.length() && historyItems.length() < 30; i += 1) {
                    JSONObject row = list.optJSONObject(i);
                    if (row == null) continue;
                    JSONObject item = new JSONObject();
                    item.put("bvid", s(row, "bvid", ""));
                    item.put("title", s(row, "title", ""));
                    item.put("up_name", s(row, "owner", ""));
                    item.put("duration_s", row.optLong("durationSec", 0));
                    item.put("progress_s", row.optLong("progress", 0));
                    item.put("viewed_at", row.optLong("pubdate", 0));
                    historyItems.put(item);
                }
            }
        }
        JSONObject profileKnowledge = store.knowledge("profile");
        JSONObject localWatch = WatchStore.snapshot();
        if (historyItems.length() == 0 && localWatch.length() == 0 && profileKnowledge.length() == 0) {
            JSONObject out = new JSONObject();
            out.put("summary", "目前没有足够的观看记录来做偏好分析。");
            out.put("observations", new JSONArray());
            out.put("tentative_likes", new JSONArray());
            out.put("tentative_avoids", new JSONArray());
            out.put("next_test", new JSONArray());
            out.put("sample_note", "需要先在首页视频流点开一些视频，样本不足时不会下结论。");
            out.put("confidence", "low");
            out.put("videos_analyzed", 0);
            out.put("opened_analyzed", 0);
            return outcome(out, "偏好分析 · 样本不足");
        }
        String input = "【最近观看历史（最多 30 条）】\n" + historyItems.toString()
            + "\n【本地播放进度（bvid 或 c:cid → 已看到秒数）】\n" + localWatch.toString()
            + "\n【用户 Profile 知识库】\n" + profileKnowledge.toString();
        JSONArray messages = new JSONArray();
        messages.put(new JSONObject().put("role", "system").put("content",
            "你是偏好分析助手。根据提供的观看记录给出初步的、可验证的偏好假设，必须说明样本范围和不确定性，"
                + "禁止说「你绝对 / 从不 / 只喜欢 / 讨厌」这类绝对结论。只输出 JSON 对象："
                + "{\"summary\":\"…\",\"observations\":[\"…\"],\"tentative_likes\":[\"…\"],"
                + "\"tentative_avoids\":[\"…\"],\"next_test\":[\"…\"],\"sample_note\":\"…\",\"confidence\":\"low|medium|high\"}"));
        messages.put(new JSONObject().put("role", "user").put("content", input));
        AgentModels.Ask answer = callJsonLlm(messages, 3000);
        JSONObject parsed = extractJsonObject(answer.content);
        if (parsed == null) throw new IllegalStateException("偏好分析返回的不是合法 JSON：" + AgentModels.clip(answer.content, 160));
        JSONObject out = new JSONObject(parsed.toString());
        out.put("videos_analyzed", historyItems.length());
        out.put("opened_analyzed", historyItems.length());
        out.put("groups_analyzed", 0);
        out.put("updated_at", System.currentTimeMillis() / 1000L);
        out.put("model", aiModel());
        try {
            context.getSharedPreferences("biibiagent_native_ui", 0).edit()
                .putString("agent_taste_json", out.toString()).apply();
        } catch (Throwable ignored) {
        }
        return outcome(out, "偏好分析 · " + historyItems.length() + " 条记录 · " + s(out, "confidence", "low"));
    }

    private AgentModels.ToolOutcome watchStats(JSONObject args) throws Exception {
        int limit = clamp(args.optInt("limit", 20), 1, 50);
        String bvidFilter = s(args, "bvid", "").trim();
        JSONObject snapshot = WatchStore.snapshot();
        JSONObject historyByBvid = new JSONObject();
        try {
            JSONObject history = extras.history(1, null);
            if (history != null && history.optBoolean("ok", false)) {
                JSONArray list = history.optJSONArray("items");
                if (list != null) {
                    for (int i = 0; i < list.length(); i += 1) {
                        JSONObject row = list.optJSONObject(i);
                        if (row == null) continue;
                        String bvid = s(row, "bvid", "");
                        if (!bvid.isEmpty()) historyByBvid.put(bvid, row);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        JSONArray items = new JSONArray();
        if (!bvidFilter.isEmpty()) {
            long pos = snapshot.optLong(bvidFilter, 0);
            long durationS = 0;
            String title = "";
            JSONObject hist = historyByBvid.optJSONObject(bvidFilter);
            if (hist != null) {
                durationS = hist.optLong("durationSec", 0);
                title = s(hist, "title", "");
            }
            if (title.isEmpty()) {
                try {
                    JSONObject view = fetchView(bvidFilter);
                    durationS = view.optLong("duration_s", 0);
                    title = s(view, "title", "");
                } catch (Throwable ignored) {
                }
            }
            JSONObject item = new JSONObject();
            item.put("bvid", bvidFilter);
            item.put("title", title);
            item.put("watched_s", pos);
            item.put("watched", AgentModels.mmss(pos));
            item.put("duration_s", durationS);
            if (durationS > 0) item.put("progress", Math.min(1.0, pos / (double) durationS));
            items.put(item);
        } else {
            List<String> keys = new ArrayList<>();
            JSONArray names = snapshot.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i += 1) {
                    String key = names.optString(i, "");
                    if (!key.isEmpty() && !key.startsWith("c:")) keys.add(key);
                }
            }
            int enriched = 0;
            for (int i = 0; i < keys.size() && items.length() < limit; i += 1) {
                String bvid = keys.get(i);
                long pos = snapshot.optLong(bvid, 0);
                JSONObject hist = historyByBvid.optJSONObject(bvid);
                JSONObject item = new JSONObject();
                item.put("bvid", bvid);
                String title = hist == null ? "" : s(hist, "title", "");
                long durationS = hist == null ? 0 : hist.optLong("durationSec", 0);
                if ((title.isEmpty() || durationS <= 0) && enriched < 6) {
                    enriched += 1;
                    try {
                        JSONObject view = fetchView(bvid);
                        if (title.isEmpty()) title = s(view, "title", "");
                        if (durationS <= 0) durationS = view.optLong("duration_s", 0);
                    } catch (Throwable ignored) {
                    }
                }
                item.put("title", title);
                item.put("watched_s", pos);
                item.put("watched", AgentModels.mmss(pos));
                item.put("duration_s", durationS);
                if (durationS > 0) item.put("progress", Math.min(1.0, pos / (double) durationS));
                items.put(item);
            }
        }
        JSONObject out = new JSONObject();
        out.put("count", items.length());
        out.put("items", items);
        out.put("note", "移动端统计来自本地播放进度和最近观看历史；样本按最近一次播放位置汇总。");
        return outcome(out, "观看统计 · " + items.length() + " 条");
    }
}
