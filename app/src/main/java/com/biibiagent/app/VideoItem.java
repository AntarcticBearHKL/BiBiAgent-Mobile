package com.biibiagent.app;

import androidx.core.app.NotificationCompat;
import androidx.media3.exoplayer.upstream.CmcdConfiguration;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class VideoItem {
    String bvid = "";
    long aid = 0;
    long cid = 0;
    long mid = 0;
    String title = "";
    String pic = "";
    String pic43 = "";
    String owner = "UP 主";
    String ownerFace = "";
    String duration = "00:00";
    int durationSec = 0;
    long play = 0;
    long like = 0;
    long coin = 0;
    long favorite = 0;
    long reply = 0;
    String playText = "0";
    long pubdate = 0;
    String desc = "";
    long epId = 0;
    int progressSec = 0;
    long startMs = -1L;
    float aspect = 0.0f;
    String trackId = "";
    String fromSpmid = "";
    String rcmdReason = "";
    int rcmdReasonType = 0;
    int isFollowed = 0;
    long tid = 0;
    String tname = "";
    String recommendSource = "";

    VideoItem() {
    }

    static VideoItem from(JSONObject json) {
        VideoItem item = new VideoItem();
        if (json == null) {
            return item;
        }
        item.bvid = json.optString("bvid", "");
        item.aid = json.optLong("aid", 0L);
        item.cid = json.optLong(CmcdConfiguration.KEY_CONTENT_ID, 0L);
        item.mid = json.optLong("mid", 0L);
        item.title = json.optString("title", "视频");
        item.pic = https(json.optString("pic", json.optString("cover", json.optString("cover_url", json.optString("pic_url", "")))));
        item.pic43 = https(json.optString("pic43", json.optString("cover43", json.optString("pic_4_3", ""))));
        item.owner = json.optString("owner", "UP 主");
        item.ownerFace = https(json.optString("ownerFace", ""));
        item.duration = json.optString("duration", "00:00");
        item.durationSec = json.optInt("durationSec", 0);
        item.play = json.optLong("play", 0L);
        item.like = json.optLong("like", 0L);
        JSONObject stat = json.optJSONObject("stat");
        item.coin = json.optLong("coin", stat == null ? 0L : stat.optLong("coin", 0L));
        item.favorite = json.optLong("favorite", stat == null ? 0L : stat.optLong("favorite", 0L));
        item.reply = json.optLong("reply", stat == null ? 0L : stat.optLong("reply", 0L));
        item.playText = json.optString("playText", String.valueOf(item.play));
        item.pubdate = json.optLong("pubdate", 0L);
        item.desc = json.optString("desc", "");
        item.progressSec = json.optInt(NotificationCompat.CATEGORY_PROGRESS, 0);
        item.startMs = json.optLong("startMs", -1L);
        item.aspect = (float) json.optDouble("aspect", 0.0d);
        item.trackId = json.optString("track_id", json.optString("trackId", ""));
        item.fromSpmid = json.optString("from_spmid", "");
        item.recommendSource = json.optString("source", "");
        if (item.fromSpmid.isEmpty() && !item.trackId.isEmpty()) {
            item.fromSpmid = "tm.recommend.0.0";
        }
        item.rcmdReason = json.optString("rcmd_reason", "");
        item.rcmdReasonType = json.optInt("rcmd_reason_type", 0);
        item.isFollowed = json.optInt("is_followed", 0);
        item.tid = json.optLong("tid", 0L);
        item.tname = json.optString("tname", "");
        if (item.durationSec <= 0 && item.duration != null && !item.duration.isEmpty()) {
            item.durationSec = parseDuration(item.duration);
        }
        if (item.title.isEmpty()) {
            item.title = "视频";
        }
        if (item.owner.isEmpty()) {
            item.owner = "UP 主";
        }
        if (item.duration.isEmpty()) {
            item.duration = "00:00";
        }
        return item;
    }

    static String https(String url) {
        if (url == null) {
            return "";
        }
        return url.startsWith("//") ? "https:" + url : url;
    }

    private static int parseDuration(String value) {
        try {
            String[] parts = value.trim().split(":");
            int sec = 0;
            for (String part : parts) {
                sec = sec * 60 + Integer.parseInt(part);
            }
            return Math.max(0, sec);
        } catch (Throwable ignored) {
            return 0;
        }
    }
}
