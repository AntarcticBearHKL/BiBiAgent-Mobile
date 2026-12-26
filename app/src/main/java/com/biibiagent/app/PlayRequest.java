package com.biibiagent.app;

/* JADX INFO: compiled from: ModuleItem.java */
/* JADX INFO: loaded from: classes3.dex */
final class PlayRequest {
    String bvid = "";
    String title = "";
    String owner = "";
    String pic = "";
    String duration = "";
    long aid = 0;
    long cid = 0;
    long mid = 0;
    long epId = 0;
    int progressSec = 0;
    boolean pgc = false;

    PlayRequest() {
    }

    static PlayRequest from(VideoItem item) {
        PlayRequest request = new PlayRequest();
        request.bvid = item.bvid;
        request.title = item.title;
        request.owner = item.owner;
        request.pic = item.pic;
        request.duration = item.duration;
        request.aid = item.aid;
        request.cid = item.cid;
        request.mid = item.mid;
        return request;
    }
}
