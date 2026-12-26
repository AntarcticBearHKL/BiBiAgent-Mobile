package com.biibiagent.app;

import androidx.media3.exoplayer.upstream.CmcdConfiguration;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class VideoPage {
    long cid = 0;
    int page = 1;
    String title = "";
    int duration = 0;

    VideoPage() {
    }

    static VideoPage from(JSONObject json, int fallbackIndex) {
        if (json == null) {
            return null;
        }
        long cid = json.optLong(CmcdConfiguration.KEY_CONTENT_ID, 0L);
        if (cid <= 0) {
            return null;
        }
        VideoPage value = new VideoPage();
        value.cid = cid;
        value.page = json.optInt("page", fallbackIndex + 1);
        if (value.page <= 0) {
            value.page = fallbackIndex + 1;
        }
        value.title = json.optString("title", "");
        value.duration = json.optInt("duration", 0);
        return value;
    }
}
