package com.biibiagent.app;

import androidx.core.app.NotificationCompat;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.exoplayer.upstream.CmcdConfiguration;
import java.util.Locale;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class ModuleItem {
    Kind kind = Kind.VIDEO;
    String bvid = "";
    String title = "";
    String pic = "";
    String owner = "";
    String meta = "";
    String duration = "";
    String badge = "";
    String user = "";
    String avatar = "";
    String text = "";
    long aid = 0;
    long cid = 0;
    long mid = 0;
    long seasonId = 0;
    long epId = 0;
    long time = 0;
    long play = 0;
    String playText = "";
    long pubdate = 0;
    int progressSec = 0;

    enum Kind {
        VIDEO,
        SEASON,
        MESSAGE,
        EPISODE
    }

    ModuleItem() {
    }

    static ModuleItem fromVideo(JSONObject json) {
        ModuleItem item = new ModuleItem();
        item.kind = Kind.VIDEO;
        item.bvid = json.optString("bvid", "");
        item.aid = json.optLong("aid", 0L);
        item.cid = json.optLong(CmcdConfiguration.KEY_CONTENT_ID, 0L);
        item.mid = json.optLong("mid", 0L);
        item.title = json.optString("title", "视频");
        item.pic = json.optString("pic", "");
        item.owner = json.optString("owner", "UP 主");
        item.meta = json.optString("meta", item.owner);
        item.duration = json.optString("duration", "00:00");
        item.play = json.optLong("play", 0L);
        item.playText = json.optString("playText", "");
        item.pubdate = json.optLong("pubdate", 0L);
        item.progressSec = json.optInt(NotificationCompat.CATEGORY_PROGRESS, 0);
        return item;
    }

    static ModuleItem fromSeason(JSONObject json) {
        ModuleItem item = new ModuleItem();
        item.kind = Kind.SEASON;
        item.seasonId = json.optLong("seasonId", 0L);
        item.title = json.optString("title", "番剧");
        item.pic = json.optString("pic", "");
        item.owner = "番剧";
        item.meta = json.optString("meta", "");
        item.badge = json.optString("badge", "");
        return item;
    }

    static ModuleItem fromMessage(JSONObject json) {
        ModuleItem item = new ModuleItem();
        item.kind = Kind.MESSAGE;
        item.user = json.optString("user", "用户");
        item.avatar = json.optString("avatar", "");
        item.text = json.optString("text", "");
        item.time = json.optLong("time", 0L);
        item.mid = json.optLong("mid", 0L);
        return item;
    }

    static ModuleItem fromEpisode(JSONObject json) {
        ModuleItem item = new ModuleItem();
        item.kind = Kind.EPISODE;
        item.epId = json.optLong("epId", 0L);
        item.bvid = json.optString("bvid", "");
        item.cid = json.optLong(CmcdConfiguration.KEY_CONTENT_ID, 0L);
        item.aid = json.optLong("aid", 0L);
        item.title = json.optString("title", "选集");
        item.pic = json.optString("pic", "");
        item.duration = formatEpisodeDuration(json.optString("duration", ""));
        return item;
    }

    private static String formatEpisodeDuration(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        try {
            long value = Long.parseLong(raw);
            if (value > Renderer.DEFAULT_DURATION_TO_PROGRESS_US) {
                long total = value / 1000;
                long hours = total / 3600;
                long minutes = (total % 3600) / 60;
                long seconds = total % 60;
                if (hours > 0) {
                    return String.format(Locale.CHINA, "%d:%02d:%02d", Long.valueOf(hours), Long.valueOf(minutes), Long.valueOf(seconds));
                }
                return String.format(Locale.CHINA, "%02d:%02d", Long.valueOf(minutes), Long.valueOf(seconds));
            }
        } catch (Throwable th) {
        }
        return raw;
    }

    VideoItem toVideo() {
        VideoItem video = new VideoItem();
        video.bvid = this.bvid;
        video.aid = this.aid;
        video.cid = this.cid;
        video.mid = this.mid;
        video.title = this.title;
        video.pic = this.pic;
        video.owner = this.owner;
        video.duration = this.duration;
        video.play = this.play;
        video.playText = this.playText;
        video.pubdate = this.pubdate;
        video.epId = this.epId;
        video.progressSec = this.progressSec;
        return video;
    }

    PlayRequest toPlay() {
        PlayRequest request = new PlayRequest();
        request.bvid = this.bvid;
        request.title = this.title;
        request.owner = this.owner;
        request.pic = this.pic;
        request.duration = this.duration;
        request.aid = this.aid;
        request.cid = this.cid;
        request.mid = this.mid;
        request.epId = this.epId;
        request.progressSec = this.progressSec;
        request.pgc = this.kind == Kind.EPISODE;
        return request;
    }
}
