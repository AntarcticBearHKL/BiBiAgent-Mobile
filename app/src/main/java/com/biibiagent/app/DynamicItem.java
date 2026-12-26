package com.biibiagent.app;

import androidx.media3.common.MimeTypes;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class DynamicItem {
    DynamicItem shared;
    VideoItem video;
    String id = "";
    String commentId = "";
    int commentType = 17;
    String kind = "";
    String author = "用户";
    String avatar = "";
    long mid = 0;
    long time = 0;
    String text = "";
    final List<String> images = new ArrayList();
    int likes = 0;
    int comments = 0;
    long articleId = 0;
    String articleTitle = "";
    String articleCover = "";
    String articleSummary = "";
    String linkTitle = "";
    String linkCover = "";
    String linkLabel = "";
    String linkURL = "";

    DynamicItem() {
    }

    static DynamicItem from(JSONObject json) {
        DynamicItem item = new DynamicItem();
        if (json == null) {
            return item;
        }
        item.id = json.optString("id", "");
        item.commentId = json.optString("commentId", item.id);
        if (item.commentId.isEmpty()) {
            item.commentId = item.id;
        }
        item.commentType = json.optInt("commentType", 17);
        if (item.commentType <= 0) {
            item.commentType = 17;
        }
        item.kind = json.optString("kind", "");
        item.author = json.optString("author", "用户");
        item.avatar = VideoItem.https(json.optString("avatar", ""));
        item.mid = json.optLong("mid", 0L);
        item.time = json.optLong("time", 0L);
        item.text = json.optString("text", "");
        item.likes = json.optInt("likes", 0);
        item.comments = json.optInt("comments", 0);
        JSONArray images = json.optJSONArray("images");
        if (images != null) {
            for (int i = 0; i < images.length(); i++) {
                String url = VideoItem.https(images.optString(i, ""));
                if (!url.isEmpty()) {
                    item.images.add(url);
                }
            }
        }
        JSONObject video = json.optJSONObject(MimeTypes.BASE_TYPE_VIDEO);
        if (video != null) {
            item.video = VideoItem.from(video);
        }
        JSONObject article = json.optJSONObject("article");
        if (article != null) {
            item.articleId = article.optLong("id", 0L);
            item.articleTitle = article.optString("title", "");
            item.articleCover = VideoItem.https(article.optString("cover", ""));
            item.articleSummary = article.optString("summary", "");
        }
        JSONObject link = json.optJSONObject("link");
        if (link != null) {
            item.linkTitle = link.optString("title", "");
            item.linkCover = VideoItem.https(link.optString("cover", ""));
            item.linkLabel = link.optString("label", "");
            item.linkURL = link.optString("url", "");
        }
        JSONObject shared = json.optJSONObject("shared");
        if (shared != null) {
            item.shared = from(shared);
        }
        if (item.author.isEmpty()) {
            item.author = "用户";
        }
        return item;
    }
}
