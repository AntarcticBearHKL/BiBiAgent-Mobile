package com.biibiagent.app;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.CircleCrop;
import java.util.List;

/* JADX INFO: loaded from: classes3.dex */
final class DynamicSharedCard extends LinearLayout {
    private final LinearLayout articleBox;
    private final ImageView articleCover;
    private long articleId;
    private final TextView articleTag;
    private final TextView articleTitle;
    private String articleTitleText;
    private final TextView author;
    private final ImageView avatar;
    private final TextView emptyLabel;
    private final LinearLayout header;
    private String linkTitleText;
    private String linkURL;
    private final CommentsPanelView.ImageStrip media;
    private final CommentsPanelView.ImageAction mediaAction;
    private final OnArticle onArticle;
    private final OnLink onLink;
    private final OnVideo onVideo;
    private final TextView text;
    private VideoItem video;
    private final LinearLayout videoBox;
    private final ImageView videoCover;
    private final TextView videoDuration;
    private final TextView videoTitle;

    interface OnArticle {
        void open(long j, String str);
    }

    interface OnLink {
        void open(String str, String str2);
    }

    interface OnVideo {
        void open(VideoItem videoItem, View view);
    }

    DynamicSharedCard(Context context, final OnVideo onVideo, final OnArticle onArticle, final OnLink onLink) {
        super(context);
        this.articleTitleText = "";
        this.linkURL = "";
        this.linkTitleText = "";
        this.onVideo = onVideo;
        this.onArticle = onArticle;
        this.onLink = onLink;
        setOrientation(1);
        setPadding(dp(10.0f), dp(10.0f), dp(10.0f), dp(10.0f));
        setBackground(NativeTheme.rounded(NativeTheme.surface(context), dp(12.0f)));
        this.header = new LinearLayout(context);
        this.header.setOrientation(0);
        this.header.setGravity(16);
        addView(this.header, new LinearLayout.LayoutParams(-1, -2));
        this.avatar = new ImageView(context);
        this.avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        this.avatar.setClipToOutline(true);
        this.avatar.setBackground(NativeTheme.rounded(NativeTheme.tertiary(context), dp(11.0f)));
        this.header.addView(this.avatar, new LinearLayout.LayoutParams(dp(22.0f), dp(22.0f)));
        this.author = new TextView(context);
        this.author.setTextColor((NativeTheme.foreground(context) & ViewCompat.MEASURED_SIZE_MASK) | (-788529152));
        this.author.setTextSize(2, 13.0f);
        this.author.setTypeface(NativeTheme.titleTypeface());
        this.author.setSingleLine(true);
        this.author.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams authorParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
        authorParams.leftMargin = dp(8.0f);
        this.header.addView(this.author, authorParams);
        TextView tag = new TextView(context);
        tag.setText("原动态");
        tag.setTextColor(NativeTheme.tertiary(context));
        tag.setTextSize(2, 10.5f);
        tag.setTypeface(NativeTheme.titleTypeface());
        this.header.addView(tag);
        this.text = new TextView(context);
        this.text.setTextColor((NativeTheme.foreground(context) & ViewCompat.MEASURED_SIZE_MASK) | (-620756992));
        this.text.setTextSize(2, 14.0f);
        this.text.setTypeface(NativeTheme.bodyTypeface());
        NativeTheme.applyIosLineHeight(this.text, 20.0f);
        this.text.setMaxLines(8);
        this.text.setEllipsize(TextUtils.TruncateAt.END);
        this.text.setVisibility(8);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(-1, -2);
        textParams.topMargin = dp(8.0f);
        addView(this.text, textParams);
        this.media = new CommentsPanelView.ImageStrip(context);
        LinearLayout.LayoutParams mediaParams = new LinearLayout.LayoutParams(-1, -2);
        mediaParams.topMargin = dp(8.0f);
        addView(this.media, mediaParams);
        this.mediaAction = new CommentsPanelView.ImageAction() {
            @Override // com.biibiagent.app.CommentsPanelView.ImageAction
            public void open(List list, int index) {
                CommentsPanelView.CommentImageViewer.show(DynamicSharedCard.this.getContext(), list, index);
            }
        };
        this.videoBox = new LinearLayout(context);
        this.videoBox.setOrientation(1);
        this.videoBox.setVisibility(8);
        LinearLayout.LayoutParams videoParams = new LinearLayout.LayoutParams(-1, -2);
        videoParams.topMargin = dp(8.0f);
        addView(this.videoBox, videoParams);
        this.videoBox.setOnClickListener(new View.OnClickListener() {
        final DynamicSharedCard f$0 = DynamicSharedCard.this; // from class: com.biibiagent.app.DynamicSharedCard$$ExternalSyntheticLambda0
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$new$0(onVideo, view);
            }
        });
        FrameLayout coverHost = new FrameLayout(context) {
        final DynamicSharedCard f$0 = DynamicSharedCard.this; // from class: com.biibiagent.app.DynamicSharedCard.1
            @Override // android.widget.FrameLayout, android.view.View
            protected void onMeasure(int widthSpec, int heightSpec) {
                int width = View.MeasureSpec.getSize(widthSpec);
                int height = Math.max(1, Math.round((width * 9.0f) / 16.0f));
                super.onMeasure(View.MeasureSpec.makeMeasureSpec(width, 1073741824), View.MeasureSpec.makeMeasureSpec(height, 1073741824));
            }
        };
        coverHost.setClipToOutline(true);
        coverHost.setBackground(NativeTheme.rounded(NativeTheme.tertiary(context), NativeTheme.videoCornerRadius(context)));
        this.videoBox.addView(coverHost, new LinearLayout.LayoutParams(-1, -2));
        this.videoCover = new ImageView(context);
        this.videoCover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        coverHost.addView(this.videoCover, new FrameLayout.LayoutParams(-1, -1));
        this.videoDuration = new TextView(context);
        this.videoDuration.setTextColor(-1);
        this.videoDuration.setTextSize(2, 11.0f);
        this.videoDuration.setTypeface(NativeTheme.numberTypeface());
        this.videoDuration.setGravity(17);
        this.videoDuration.setBackground(NativeTheme.rounded(-1509949440, dp(4.0f)));
        this.videoDuration.setPadding(dp(4.0f), 0, dp(4.0f), 0);
        this.videoDuration.setVisibility(8);
        FrameLayout.LayoutParams durationParams = new FrameLayout.LayoutParams(-2, dp(17.0f));
        durationParams.gravity = 8388693;
        durationParams.rightMargin = dp(4.0f);
        durationParams.bottomMargin = dp(4.0f);
        coverHost.addView(this.videoDuration, durationParams);
        this.videoTitle = new TextView(context);
        this.videoTitle.setTextColor(NativeTheme.foreground(context));
        this.videoTitle.setTextSize(2, 14.0f);
        this.videoTitle.setTypeface(NativeTheme.bodyTypeface());
        this.videoTitle.setMaxLines(2);
        this.videoTitle.setEllipsize(TextUtils.TruncateAt.END);
        NativeTheme.applyIosLineHeight(this.videoTitle, 16.0f);
        LinearLayout.LayoutParams videoTitleParams = new LinearLayout.LayoutParams(-1, -2);
        videoTitleParams.topMargin = dp(6.0f);
        this.videoBox.addView(this.videoTitle, videoTitleParams);
        this.articleBox = new LinearLayout(context);
        this.articleBox.setOrientation(0);
        this.articleBox.setGravity(16);
        this.articleBox.setPadding(dp(6.0f), dp(4.0f), dp(6.0f), dp(4.0f));
        this.articleBox.setBackground(NativeTheme.rounded(NativeTheme.background(context), dp(8.0f)));
        this.articleBox.setVisibility(8);
        LinearLayout.LayoutParams articleParams = new LinearLayout.LayoutParams(-1, dp(68.0f));
        articleParams.topMargin = dp(8.0f);
        addView(this.articleBox, articleParams);
        this.articleBox.setOnClickListener(new View.OnClickListener() {
        final DynamicSharedCard f$0 = DynamicSharedCard.this; // from class: com.biibiagent.app.DynamicSharedCard$$ExternalSyntheticLambda1
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$new$1(onLink, onArticle, view);
            }
        });
        this.articleCover = new ImageView(context);
        this.articleCover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        this.articleCover.setClipToOutline(true);
        this.articleCover.setBackground(NativeTheme.rounded(NativeTheme.tertiary(context), dp(8.0f)));
        this.articleBox.addView(this.articleCover, new LinearLayout.LayoutParams(dp(96.0f), dp(60.0f)));
        LinearLayout articleText = new LinearLayout(context);
        articleText.setOrientation(1);
        LinearLayout.LayoutParams articleTextParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
        articleTextParams.leftMargin = dp(8.0f);
        this.articleBox.addView(articleText, articleTextParams);
        this.articleTag = new TextView(context);
        this.articleTag.setText("专栏");
        this.articleTag.setTextColor(NativeTheme.navBlue(context));
        this.articleTag.setTextSize(2, 10.5f);
        this.articleTag.setTypeface(NativeTheme.titleTypeface());
        articleText.addView(this.articleTag);
        this.articleTitle = new TextView(context);
        this.articleTitle.setTextColor(NativeTheme.foreground(context));
        this.articleTitle.setTextSize(2, 14.0f);
        this.articleTitle.setTypeface(NativeTheme.bodyTypeface());
        this.articleTitle.setMaxLines(2);
        this.articleTitle.setEllipsize(TextUtils.TruncateAt.END);
        NativeTheme.applyIosLineHeight(this.articleTitle, 16.0f);
        LinearLayout.LayoutParams articleTitleParams = new LinearLayout.LayoutParams(-1, -2);
        articleTitleParams.topMargin = dp(2.0f);
        articleText.addView(this.articleTitle, articleTitleParams);
        this.emptyLabel = new TextView(context);
        this.emptyLabel.setText("原动态已失效");
        this.emptyLabel.setTextColor(NativeTheme.secondary(context));
        this.emptyLabel.setTextSize(2, 11.0f);
        this.emptyLabel.setVisibility(8);
        addView(this.emptyLabel, new LinearLayout.LayoutParams(-1, -2));
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$0(OnVideo onVideo, View v) {
        final DynamicSharedCard f$0 = DynamicSharedCard.this;
        Haptics.tap(v);
        if (this.video == null || onVideo == null) {
            return;
        }
        onVideo.open(this.video, this.videoBox);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$1(OnLink onLink, OnArticle onArticle, View v) {
        final DynamicSharedCard f$0 = DynamicSharedCard.this;
        Haptics.tap(v);
        if (!this.linkURL.isEmpty() && onLink != null) {
            onLink.open(this.linkURL, this.linkTitleText);
        } else if (this.articleId > 0 && onArticle != null) {
            onArticle.open(this.articleId, this.articleTitleText);
        }
    }

    void bind(DynamicItem shared) {
        this.video = null;
        this.articleId = 0L;
        this.articleTitleText = "";
        this.linkURL = "";
        this.linkTitleText = "";
        Glide.with(this).clear(this.videoCover);
        this.videoCover.setImageDrawable(null);
        Glide.with(this).clear(this.articleCover);
        this.articleCover.setImageDrawable(null);
        if (shared == null) {
            this.header.setVisibility(8);
            this.text.setVisibility(8);
            buildMedia(null);
            this.videoBox.setVisibility(8);
            this.articleBox.setVisibility(8);
            this.emptyLabel.setVisibility(0);
            return;
        }
        this.header.setVisibility(0);
        this.author.setText(shared.author);
        if (shared.avatar.isEmpty()) {
            Glide.with(this).clear(this.avatar);
            this.avatar.setImageDrawable(null);
        } else {
            Glide.with(this).load(shared.avatar).transform(new CircleCrop()).into(this.avatar);
        }
        if (shared.text.isEmpty()) {
            this.text.setVisibility(8);
        } else {
            this.text.setVisibility(0);
            this.text.setText(shared.text);
        }
        buildMedia(shared.images);
        this.video = shared.video;
        boolean z = true;
        if (shared.video == null) {
            this.videoBox.setVisibility(8);
        } else {
            VideoItem value = shared.video;
            this.videoBox.setVisibility(0);
            if (!value.pic.isEmpty()) {
                Glide.with(this).load(value.pic).centerCrop().into(this.videoCover);
            }
            this.videoTitle.setText(value.title);
            this.videoTitle.setVisibility(value.title.isEmpty() ? 8 : 0);
            boolean hasDuration = (value.duration.isEmpty() || "00:00".equals(value.duration)) ? false : true;
            this.videoDuration.setVisibility(hasDuration ? 0 : 8);
            this.videoDuration.setText(hasDuration ? value.duration : "");
        }
        this.articleId = shared.articleId;
        this.articleTitleText = shared.articleTitle;
        this.linkURL = shared.linkURL;
        this.linkTitleText = shared.linkTitle;
        if ("article".equals(shared.kind) || shared.articleId > 0) {
            this.linkURL = "";
            this.articleBox.setVisibility(0);
            this.articleTag.setText("专栏");
            this.articleTitle.setText(shared.articleTitle);
            if (!shared.articleCover.isEmpty()) {
                Glide.with(this).load(shared.articleCover).centerCrop().into(this.articleCover);
            }
        } else if (shared.linkTitle.isEmpty()) {
            this.articleBox.setVisibility(8);
        } else {
            this.articleBox.setVisibility(0);
            this.articleTag.setText(shared.linkLabel.isEmpty() ? "相关动态" : shared.linkLabel);
            this.articleTitle.setText(shared.linkTitle);
            if (!shared.linkCover.isEmpty()) {
                Glide.with(this).load(shared.linkCover).centerCrop().into(this.articleCover);
            }
        }
        if (shared.text.isEmpty() && shared.images.isEmpty() && shared.video == null && this.articleBox.getVisibility() != 0) {
            z = false;
        }
        boolean hasContent = z;
        this.emptyLabel.setVisibility(hasContent ? 8 : 0);
    }

    private void buildMedia(List<String> images) {
        this.media.setImages(images, null, false, this.mediaAction);
    }

    private int dp(float value) {
        return NativeTheme.dp(getContext(), value);
    }
}
