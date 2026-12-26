package com.biibiagent.app;

import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class VideoOwner {
    long mid = 0;
    String name = "";
    String face = "";
    String role = "";
    long follower = 0;

    VideoOwner() {
    }

    static VideoOwner from(JSONObject json) {
        VideoOwner owner = new VideoOwner();
        if (json == null) {
            return owner;
        }
        owner.mid = json.optLong("mid", 0L);
        owner.name = json.optString("name", "");
        owner.face = VideoItem.https(json.optString("face", ""));
        owner.role = json.optString("role", "");
        owner.follower = json.optLong("follower", 0L);
        return owner;
    }
}
