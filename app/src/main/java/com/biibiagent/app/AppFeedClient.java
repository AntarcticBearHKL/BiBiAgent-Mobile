package com.biibiagent.app;

import android.text.TextUtils;
import android.util.Log;
import java.net.URLDecoder;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Official App home recommendation endpoint:
 * GET https://app.bilibili.com/x/v2/feed/index (Android HD profile, appkey signed).
 * The response uses App card fields (args/player_args/cover_left_text_1/...); this adapter
 * converts playable video cards into the flat JSON shape consumed by VideoItem.from().
 */
final class AppFeedClient {
    private static final String TAG = "BiiBiiAgentAppFeed";
    private static final String BASE = "https://app.bilibili.com/x/v2/feed/index";
    private static final String APPKEY = "dfca71928277209b";
    private static final String APPSEC = "b5475a8825547a4fc26c7d518eaaa02e";
    private static final String UA = "Mozilla/5.0 BiliDroid/2.0.1 (bbcallen@gmail.com) os/android "
        + "model/android_hd mobi_app/android_hd build/2001100 channel/master innerVer/2001100 osVer/15 network/2";
    private static final String STATISTICS = "{\"appId\":5,\"platform\":3,\"version\":\"2.0.1\",\"abtest\":\"\"}";
    private static final String BV_CHARS = "FcwAPNKTMug3GV5Lj7EJnHpWsx4tb8haYeviqBz6rkCy12mUSDQX9RdoZf";
    private static final long XOR_CODE = 23442827791579L;
    private static final long MASK_CODE = 2251799813685247L;
    private static final long MAX_AID = 1L << 51;

    private AppFeedClient() {
    }

    static JSONObject fetch(CookieStore cookies, String cursor, int flush, boolean pull, int ps) throws Exception {
        String idx = cursor == null || cursor.isEmpty() ? "0" : cursor;
        LinkedHashMap<String, String> params = new LinkedHashMap<>();
        params.put("build", "2001100");
        params.put("mobi_app", "android_hd");
        params.put("platform", "android");
        params.put("c_locale", "zh_CN");
        params.put("s_locale", "zh_CN");
        params.put("splash_id", "");
        params.put("channel", "master");
        params.put("column", "2");
        params.put("device", "pad");
        params.put("device_name", "android_hd");
        params.put("device_type", "0");
        params.put("disable_rcmd", "0");
        params.put("flush", String.valueOf(Math.max(0, flush)));
        params.put("idx", idx);
        params.put("pull", pull ? "true" : "false");
        params.put("fnval", "976");
        params.put("fnver", "0");
        params.put("force_host", "2");
        params.put("fourk", "1");
        params.put("guidance", "1");
        params.put("https_url_req", "1");
        params.put("network", "wifi");
        params.put("player_net", "1");
        params.put("qn", "32");
        params.put("recsys_mode", "0");
        params.put("voice_balance", "0");
        params.put("statistics", STATISTICS);
        params.put("appkey", APPKEY);
        params.put("ts", String.valueOf(System.currentTimeMillis() / 1000L));
        String accessKey = null;
        if (cookies != null) {
            accessKey = cookies.get("access_key");
        }
        if (accessKey != null && !accessKey.isEmpty()) {
            params.put("access_key", accessKey);
        }
        if (cookies != null) {
            try {
                cookies.ensureBuvid();
            } catch (Throwable ignored) {
            }
        }
        String canonical = canonicalQuery(params);
        String sign = WbiSigner.md5Hex(canonical + APPSEC);
        String url = BASE + "?" + canonical + "&sign=" + sign;

        String buvid = cookies == null ? "" : cookies.get("buvid3");
        if ((buvid == null || buvid.isEmpty()) && cookies != null) buvid = cookies.get("buvid4");
        if (buvid == null) buvid = "";
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", UA);
        headers.put("buvid", buvid);
        headers.put("env", "prod");
        headers.put("app-key", "android64");
        headers.put("x-bili-aurora-zone", "sh001");
        headers.put("bili-http-engine", "cronet");
        headers.put("fp_local", "1111111111111111111111111111111111111111111111111111111111111111");
        headers.put("fp_remote", "1111111111111111111111111111111111111111111111111111111111111111");
        headers.put("session_id", "11111111");
        headers.put("x-bili-trace-id", "11111111111111111111111111111111:1111111111111111:0:0");
        String raw = cookies.requestNoCookies(url, headers, "GET");
        JSONObject root = new JSONObject(raw);
        int code = root.optInt("code", -1);
        if (code != 0) {
            throw new IllegalStateException("app feed code=" + code + " msg=" + root.optString("message", ""));
        }
        JSONObject data = root.optJSONObject("data");
        JSONArray entries = data == null ? null : data.optJSONArray("items");
        if (entries == null) entries = new JSONArray();
        JSONArray items = new JSONArray();
        // Official Pegasus uses the tail card's idx as the next cursor (load more and refresh).
        String anchor = null;
        for (int i = entries.length() - 1; i >= 0; i -= 1) {
            JSONObject entry = entries.optJSONObject(i);
            if (entry == null) continue;
            String candidate = entry.optString("idx", "");
            if (isCursor(candidate)) {
                anchor = candidate;
                break;
            }
        }
        for (int i = 0; i < entries.length(); i += 1) {
            JSONObject entry = entries.optJSONObject(i);
            if (entry == null) continue;
            JSONObject row = convert(entry);
            if (row != null) items.put(row);
        }
        JSONObject out = new JSONObject();
        out.put("ok", true);
        out.put("items", items);
        out.put("source", "app");
        out.put("next_cursor", anchor == null ? "" : anchor);
        out.put("raw_count", entries.length());
        out.put("has_more", entries.length() > 0);
        Log.i(TAG, "app feed idx=" + idx + " flush=" + flush + " pull=" + pull
            + " raw=" + entries.length() + " kept=" + items.length() + " next=" + anchor);
        return out;
    }

    private static boolean isCursor(String value) {
        return value != null && value.matches("-?[0-9]{1,19}");
    }

    private static String canonicalQuery(LinkedHashMap<String, String> params) {
        TreeMap<String, String> sorted = new TreeMap<>(params);
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, String> entry : sorted.entrySet()) {
            if (out.length() > 0) out.append('&');
            out.append(WbiSigner.encode(entry.getKey())).append('=')
                .append(WbiSigner.encode(entry.getValue()));
        }
        return out.toString();
    }

    private static JSONObject convert(JSONObject entry) {
        try {
            String cardGoto = entry.optString("card_goto", "");
            String gotoType = entry.optString("goto", "");
            boolean isVideo = "av".equals(cardGoto) || "inline_av_v2".equals(cardGoto)
                || "vertical_av".equals(cardGoto) || ("av".equals(gotoType) && cardGoto.isEmpty());
            if (!isVideo) return null;
            if ("ad_av".equals(cardGoto) || "ad_web_s".equals(cardGoto)) return null;
            if (!entry.isNull("ad_info")) return null;
            if (entry.has("can_play") && entry.optInt("can_play", 0) != 1) return null;
            JSONObject args = entry.optJSONObject("args");
            if (args == null) args = new JSONObject();
            JSONObject player = entry.optJSONObject("player_args");
            if (player == null) player = new JSONObject();
            long aid = player.optLong("aid", args.optLong("aid", parseLong(entry.optString("param", ""))));
            if (aid <= 0) aid = parseLong(entry.optString("param", ""));
            if (aid <= 0) return null;
            String title = entry.optString("title", "").trim();
            if (title.isEmpty()) return null;
            String bvid = entry.optString("bvid", "");
            if (bvid.isEmpty() || !bvid.matches("BV[0-9A-Za-z]{10}")) bvid = av2bv(aid);
            if (bvid == null || bvid.isEmpty()) return null;
            String cover = https(entry.optString("cover", ""));
            String cover43 = https(entry.optString("cover43", ""));
            if (cover43.isEmpty()) cover43 = cover;
            String owner = args.optString("up_name", "");
            if (owner.isEmpty()) {
                JSONObject upArgs = entry.optJSONObject("up_args");
                if (upArgs != null) owner = upArgs.optString("up_name", "");
            }
            if (owner.isEmpty()) owner = "UP 主";
            long mid = args.optLong("up_id", 0L);
            long cid = player.optLong("cid", entry.optLong("cid", 0L));
            int durationSec = (int) Math.max(0L, player.optLong("duration", entry.optLong("duration", 0L)));
            String durationText = entry.optString("cover_right_text", "");
            if (durationText.isEmpty()) durationText = formatDuration(durationSec);
            String playText = entry.optString("cover_left_text_1", "");
            if (playText.endsWith("播放")) playText = playText.substring(0, playText.length() - 2);
            long play = parseCount(playText);
            String trackId = entry.optString("track_id", "");
            String uri = entry.optString("uri", "");
            if (trackId.isEmpty() && !uri.isEmpty()) {
                int q = uri.indexOf('?');
                if (q >= 0) {
                    for (String part : uri.substring(q + 1).split("&")) {
                        int eq = part.indexOf('=');
                        if (eq > 0 && "trackid".equals(part.substring(0, eq))) {
                            trackId = URLDecoder.decode(part.substring(eq + 1), "UTF-8");
                            break;
                        }
                    }
                }
            }
            JSONObject rcmdStyle = entry.optJSONObject("rcmd_reason_style");
            String reason = rcmdStyle == null ? "" : rcmdStyle.optString("text", "");
            Object rawReason = entry.opt("rcmd_reason");
            if (reason.isEmpty() && rawReason instanceof JSONObject) {
                reason = ((JSONObject) rawReason).optString("content", "");
            } else if (reason.isEmpty() && rawReason instanceof String) {
                reason = (String) rawReason;
            }
            int followed = entry.optInt("is_followed", 0) == 1 ? 1 : 0;
            if (followed == 0 && args.optInt("is_follow", 0) == 1) followed = 1;
            if (followed == 0 && ("已关注".equals(reason) || "新关注".equals(reason))) followed = 1;

            JSONObject out = new JSONObject();
            out.put("bvid", bvid);
            out.put("aid", aid);
            out.put("cid", cid);
            out.put("mid", mid);
            out.put("title", title);
            out.put("pic", cover);
            out.put("pic43", cover43);
            out.put("owner", owner);
            out.put("ownerFace", "");
            out.put("duration", durationText);
            out.put("durationSec", durationSec);
            out.put("play", play);
            out.put("playText", playText);
            out.put("like", 0L);
            out.put("coin", 0L);
            out.put("favorite", 0L);
            out.put("reply", 0L);
            out.put("pubdate", entry.optLong("pubdate", 0L));
            out.put("desc", entry.optString("desc", ""));
            out.put("track_id", trackId);
            out.put("from_spmid", "tm.recommend.0.0");
            out.put("tid", args.optLong("tid", 0L));
            out.put("tname", args.optString("tname", ""));
            out.put("is_followed", followed);
            out.put("rcmd_reason", reason);
            out.put("source", "app");
            return out;
        } catch (Throwable error) {
            Log.w(TAG, "convert app card failed", error);
            return null;
        }
    }

    private static long parseLong(String value) {
        try {
            return Long.parseLong(value);
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private static long parseCount(String text) {
        if (text == null) return 0L;
        String value = text.trim().replace(" ", "");
        if (value.isEmpty()) return 0L;
        try {
            double factor = 1d;
            if (value.endsWith("亿")) {
                factor = 100000000d;
                value = value.substring(0, value.length() - 1);
            } else if (value.endsWith("万")) {
                factor = 10000d;
                value = value.substring(0, value.length() - 1);
            }
            return Math.max(0L, Math.round(Double.parseDouble(value) * factor));
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private static String formatDuration(int seconds) {
        int s = Math.max(0, seconds);
        int h = s / 3600;
        int m = (s % 3600) / 60;
        int r = s % 60;
        return h > 0 ? String.format(java.util.Locale.CHINA, "%d:%02d:%02d", h, m, r)
            : String.format(java.util.Locale.CHINA, "%02d:%02d", m, r);
    }

    private static String https(String url) {
        if (url == null) return "";
        return url.startsWith("//") ? "https:" + url : url.replace("http://", "https://");
    }

    static String av2bv(long aid) {
        if (aid <= 0) return "";
        char[] bytes = "BV1000000000".toCharArray();
        int index = bytes.length - 1;
        long tmp = (MAX_AID | aid) ^ XOR_CODE;
        while (tmp > 0 && index >= 0) {
            bytes[index--] = BV_CHARS.charAt((int) (tmp % 58));
            tmp /= 58;
        }
        char swap = bytes[3];
        bytes[3] = bytes[9];
        bytes[9] = swap;
        swap = bytes[4];
        bytes[4] = bytes[7];
        bytes[7] = swap;
        return new String(bytes);
    }
}
