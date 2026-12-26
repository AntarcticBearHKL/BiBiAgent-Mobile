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
final class DynamicPostRow extends FrameLayout {
    private final LinearLayout articleCard;
    private final ImageView articleCover;
    private long articleId;
    private final TextView articleTag;
    private final TextView articleTitle;
    private String articleTitleText;
    private final TextView author;
    private final ImageView avatar;
    private final TextView commentCount;
    private DynamicItem item;
    private final TextView likeCount;
    private String linkTitleText;
    private String linkURL;
    private final CommentsPanelView.ImageStrip media;
    private final CommentsPanelView.ImageAction mediaAction;
    private final OnArticle onArticle;
    private final OnLink onLink;
    private final OnOpen onOpen;
    private final OnProfile onProfile;
    private final OnVideo onVideo;
    private final View separator;
    private final DynamicSharedCard sharedCard;
    private final TextView text;
    private final TextView time;
    private final LinearLayout videoCard;
    private final ImageView videoCover;
    private final TextView videoDuration;
    private final TextView videoTitle;

    interface OnArticle {
        void open(long j, String str);
    }

    interface OnLink {
        void open(String str, String str2);
    }

    interface OnOpen {
        void open(DynamicItem dynamicItem, View view);
    }

    interface OnProfile {
        void open(long j);
    }

    interface OnVideo {
        void open(VideoItem videoItem, View view);
    }

    DynamicPostRow(Context context, final OnOpen onOpen, final OnVideo onVideo, final OnProfile onProfile, final OnArticle onArticle, final OnLink onLink) {
        super(context);
        this.articleTitleText = "";
        this.linkURL = "";
        this.linkTitleText = "";
        this.onOpen = onOpen;
        this.onVideo = onVideo;
        this.onProfile = onProfile;
        this.onArticle = onArticle;
        this.onLink = onLink;
        setBackgroundColor(0);
        setClipChildren(true);
        setClickable(true);
        LinearLayout linearLayout = new LinearLayout(context);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(0, dp(10.0f), 0, dp(10.0f));
        addView(linearLayout, new FrameLayout.LayoutParams(-1, -2));
        this.separator = new View(context);
        this.separator.setBackgroundColor(NativeTheme.commentSeparator(context));
        FrameLayout.LayoutParams separatorParams = new FrameLayout.LayoutParams(-1, Math.max(1, dp(0.5f)));
        separatorParams.gravity = 48;
        separatorParams.leftMargin = dp(10.0f);
        separatorParams.rightMargin = dp(10.0f);
        addView(this.separator, separatorParams);
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(0);
        header.setGravity(16);
        header.setMinimumHeight(dp(54.0f));
        LinearLayout.LayoutParams headerParams = new LinearLayout.LayoutParams(-1, -2);
        headerParams.leftMargin = dp(10.0f);
        headerParams.rightMargin = dp(10.0f);
        linearLayout.addView(header, headerParams);
        this.avatar = new ImageView(context);
        this.avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        this.avatar.setClipToOutline(true);
        this.avatar.setBackground(NativeTheme.rounded(NativeTheme.tertiary(context), dp(21.0f)));
        this.avatar.setOnClickListener(new View.OnClickListener() {
        final DynamicPostRow f$0 = DynamicPostRow.this; // from class: com.biibiagent.app.DynamicPostRow$$ExternalSyntheticLambda0
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$new$0(onProfile, view);
            }
        });
        header.addView(this.avatar, new LinearLayout.LayoutParams(dp(42.0f), dp(42.0f)));
        this.author = new TextView(context);
        this.author.setTextColor(NativeTheme.foreground(context));
        this.author.setTextSize(2, 13.0f);
        this.author.setTypeface(NativeTheme.titleTypeface());
        this.author.setSingleLine(true);
        this.author.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams authorParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
        authorParams.leftMargin = dp(10.0f);
        header.addView(this.author, authorParams);
        this.time = new TextView(context);
        this.time.setTextColor(NativeTheme.tertiary(context));
        this.time.setTextSize(2, 11.0f);
        this.time.setTypeface(NativeTheme.bodyTypeface());
        this.time.setGravity(8388629);
        this.time.setSingleLine(true);
        LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(-2, -2);
        timeParams.leftMargin = dp(12.0f);
        header.addView(this.time, timeParams);
        this.text = new TextView(context);
        this.text.setTextColor((NativeTheme.foreground(context) & ViewCompat.MEASURED_SIZE_MASK) | (-352321536));
        this.text.setTextSize(2, 14.0f);
        this.text.setTypeface(NativeTheme.bodyTypeface());
        NativeTheme.applyIosLineHeight(this.text, 21.0f);
        this.text.setVisibility(8);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(-1, -2);
        textParams.topMargin = dp(12.0f);
        textParams.leftMargin = dp(10.0f);
        textParams.rightMargin = dp(10.0f);
        linearLayout.addView(this.text, textParams);
        this.media = new CommentsPanelView.ImageStrip(context);
        LinearLayout.LayoutParams mediaParams = new LinearLayout.LayoutParams(-1, -2);
        mediaParams.topMargin = dp(12.0f);
        mediaParams.leftMargin = dp(10.0f);
        mediaParams.rightMargin = dp(10.0f);
        linearLayout.addView(this.media, mediaParams);
        this.mediaAction = new CommentsPanelView.ImageAction() {
            @Override // com.biibiagent.app.CommentsPanelView.ImageAction
            public void open(List list, int index) {
                CommentsPanelView.CommentImageViewer.show(DynamicPostRow.this.getContext(), list, index);
            }
        };
        this.videoCard = new LinearLayout(context);
        this.videoCard.setOrientation(1);
        this.videoCard.setBackground(null);
        this.videoCard.setClipToOutline(false);
        this.videoCard.setVisibility(8);
        LinearLayout.LayoutParams videoParams = new LinearLayout.LayoutParams(-1, -2);
        videoParams.topMargin = dp(12.0f);
        videoParams.leftMargin = dp(10.0f);
        videoParams.rightMargin = dp(10.0f);
        linearLayout.addView(this.videoCard, videoParams);
        FrameLayout coverHost = new FrameLayout(context) {
        final DynamicPostRow f$0 = DynamicPostRow.this; // from class: com.biibiagent.app.DynamicPostRow.1
            @Override // android.widget.FrameLayout, android.view.View
            protected void onMeasure(int widthSpec, int heightSpec) {
                int width = View.MeasureSpec.getSize(widthSpec);
                int height = Math.max(1, Math.round((width * 9.0f) / 16.0f));
                super.onMeasure(View.MeasureSpec.makeMeasureSpec(width, 1073741824), View.MeasureSpec.makeMeasureSpec(height, 1073741824));
            }
        };
        coverHost.setClipToOutline(true);
        coverHost.setBackground(NativeTheme.rounded(NativeTheme.tertiary(context), NativeTheme.videoCornerRadius(context)));
        this.videoCard.addView(coverHost, new LinearLayout.LayoutParams(-1, -2));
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
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, -2);
        titleParams.topMargin = dp(8.0f);
        titleParams.bottomMargin = dp(8.0f);
        this.videoCard.addView(this.videoTitle, titleParams);
        this.articleCard = new LinearLayout(context);
        this.articleCard.setOrientation(0);
        this.articleCard.setGravity(16);
        this.articleCard.setPadding(dp(8.0f), dp(8.0f), dp(8.0f), dp(8.0f));
        this.articleCard.setBackground(NativeTheme.rounded(NativeTheme.surface(context), NativeTheme.videoCornerRadius(context)));
        this.articleCard.setVisibility(8);
        LinearLayout.LayoutParams articleParams = new LinearLayout.LayoutParams(-1, dp(84.0f));
        articleParams.topMargin = dp(12.0f);
        articleParams.leftMargin = dp(10.0f);
        articleParams.rightMargin = dp(10.0f);
        linearLayout.addView(this.articleCard, articleParams);
        this.articleCard.setOnClickListener(new View.OnClickListener() {
        final DynamicPostRow f$0 = DynamicPostRow.this; // from class: com.biibiagent.app.DynamicPostRow$$ExternalSyntheticLambda1
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$new$1(onLink, onArticle, view);
            }
        });
        this.articleCover = new ImageView(context);
        this.articleCover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        this.articleCover.setBackground(NativeTheme.rounded(NativeTheme.tertiary(context), NativeTheme.videoCornerRadius(context)));
        this.articleCover.setClipToOutline(true);
        this.articleCard.addView(this.articleCover, new LinearLayout.LayoutParams(dp(116.0f), dp(68.0f)));
        LinearLayout articleText = new LinearLayout(context);
        articleText.setOrientation(1);
        LinearLayout.LayoutParams articleTextParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
        articleTextParams.leftMargin = dp(10.0f);
        this.articleCard.addView(articleText, articleTextParams);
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
        articleTitleParams.topMargin = dp(3.0f);
        articleText.addView(this.articleTitle, articleTitleParams);
        this.sharedCard = new DynamicSharedCard(context, new DynamicSharedCard.OnVideo() {
        final DynamicPostRow f$0 = DynamicPostRow.this; // from class: com.biibiagent.app.DynamicPostRow$$ExternalSyntheticLambda2
            @Override // com.biibiagent.app.DynamicSharedCard.OnVideo
            public final void open(VideoItem videoItem, View view) {
                DynamicPostRow.lambda$new$2(onVideo, videoItem, view);
            }
        }, new DynamicSharedCard.OnArticle() {
        final DynamicPostRow f$0 = DynamicPostRow.this; // from class: com.biibiagent.app.DynamicPostRow$$ExternalSyntheticLambda3
            @Override // com.biibiagent.app.DynamicSharedCard.OnArticle
            public final void open(long j, String str) {
                DynamicPostRow.lambda$new$3(onArticle, j, str);
            }
        }, new DynamicSharedCard.OnLink() {
        final DynamicPostRow f$0 = DynamicPostRow.this; // from class: com.biibiagent.app.DynamicPostRow$$ExternalSyntheticLambda4
            @Override // com.biibiagent.app.DynamicSharedCard.OnLink
            public final void open(String str, String str2) {
                DynamicPostRow.lambda$new$4(onLink, str, str2);
            }
        });
        this.sharedCard.setVisibility(8);
        LinearLayout.LayoutParams sharedParams = new LinearLayout.LayoutParams(-1, -2);
        sharedParams.topMargin = dp(12.0f);
        sharedParams.leftMargin = dp(10.0f);
        sharedParams.rightMargin = dp(10.0f);
        linearLayout.addView(this.sharedCard, sharedParams);
        LinearLayout footer = new LinearLayout(context);
        footer.setOrientation(0);
        footer.setGravity(16);
        LinearLayout.LayoutParams footerParams = new LinearLayout.LayoutParams(-1, -2);
        footerParams.topMargin = dp(14.0f);
        footerParams.leftMargin = dp(10.0f);
        footerParams.rightMargin = dp(10.0f);
        linearLayout.addView(footer, footerParams);
        this.likeCount = new TextView(context);
        this.commentCount = new TextView(context);
        footer.addView(makeStat(R.drawable.ic_dynamic_like, this.likeCount), statParams());
        footer.addView(makeStat(R.drawable.ic_comment_bubble, this.commentCount), statParams());
        setOnClickListener(new View.OnClickListener() {
        final DynamicPostRow f$0 = DynamicPostRow.this; // from class: com.biibiagent.app.DynamicPostRow$$ExternalSyntheticLambda5
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$new$5(onOpen, view);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$0(OnProfile onProfile, View v) {
        Haptics.tap(v);
        if (this.item != null && this.item.mid > 0 && onProfile != null) {
            onProfile.open(this.item.mid);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$1(OnLink onLink, OnArticle onArticle, View v) {
        Haptics.tap(v);
        if (!this.linkURL.isEmpty() && onLink != null) {
            onLink.open(this.linkURL, this.linkTitleText);
        } else if (this.articleId > 0 && onArticle != null) {
            onArticle.open(this.articleId, this.articleTitleText);
        }
    }

    static /* synthetic */ void lambda$new$2(OnVideo onVideo, VideoItem video, View source) {
        if (onVideo != null) {
            onVideo.open(video, source);
        }
    }

    static /* synthetic */ void lambda$new$3(OnArticle onArticle, long cvid, String title) {
        if (onArticle != null) {
            onArticle.open(cvid, title);
        }
    }

    static /* synthetic */ void lambda$new$4(OnLink onLink, String url, String title) {
        if (onLink != null) {
            onLink.open(url, title);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$5(OnOpen onOpen, View v) {
        Haptics.tap(v);
        if (this.item == null || onOpen == null) {
            return;
        }
        onOpen.open(this.item, this);
    }

    private View makeStat(int iconRes, TextView count) {
        LinearLayout group = new LinearLayout(getContext());
        group.setOrientation(0);
        group.setGravity(16);
        ImageView icon = new ImageView(getContext());
        icon.setImageResource(iconRes);
        icon.setColorFilter(NativeTheme.tertiary(getContext()));
        group.addView(icon, new LinearLayout.LayoutParams(dp(14.0f), dp(14.0f)));
        count.setTextColor(NativeTheme.tertiary(getContext()));
        count.setTextSize(2, 11.0f);
        count.setTypeface(NativeTheme.bodyTypeface());
        LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(-2, -2);
        countParams.leftMargin = dp(5.0f);
        group.addView(count, countParams);
        return group;
    }

    private LinearLayout.LayoutParams statParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.rightMargin = dp(18.0f);
        return params;
    }

    void bind(DynamicItem value, boolean showsTopSeparator) {
        this.item = value;
        Context context = getContext();
        this.author.setText(value.author);
        this.time.setText(NativeTheme.freshness(value.time));
        this.time.setTextColor(NativeTheme.freshnessColor(value.time));
        this.time.setVisibility(this.time.getText().length() == 0 ? 8 : 0);
        if (value.avatar.isEmpty()) {
            Glide.with(this).clear(this.avatar);
            this.avatar.setImageDrawable(null);
        } else {
            Glide.with(this).load(value.avatar).transform(new CircleCrop()).into(this.avatar);
        }
        if (value.text.isEmpty()) {
            this.text.setVisibility(8);
        } else {
            this.text.setVisibility(0);
            this.text.setText(value.text);
            this.text.setTextColor((NativeTheme.foreground(context) & ViewCompat.MEASURED_SIZE_MASK) | (-352321536));
        }
        buildMedia(value.images);
        if (value.video != null) {
            VideoItem video = value.video;
            this.videoCard.setVisibility(0);
            this.videoCover.setImageDrawable(null);
            if (!video.pic.isEmpty()) {
                Glide.with(this).load(video.pic).centerCrop().into(this.videoCover);
            }
            this.videoTitle.setText(video.title);
            this.videoTitle.setVisibility(video.title.isEmpty() ? 8 : 0);
            boolean hasDuration = (video.duration.isEmpty() || "00:00".equals(video.duration)) ? false : true;
            this.videoDuration.setVisibility(hasDuration ? 0 : 8);
            this.videoDuration.setText(hasDuration ? video.duration : "");
        } else {
            this.videoCard.setVisibility(8);
            Glide.with(this).clear(this.videoCover);
            this.videoCover.setImageDrawable(null);
        }
        this.articleId = value.articleId;
        this.articleTitleText = value.articleTitle;
        this.linkURL = value.linkURL;
        this.linkTitleText = value.linkTitle;
        if ("article".equals(value.kind)) {
            this.linkURL = "";
            this.articleCard.setVisibility(0);
            this.articleTag.setText("专栏");
            this.articleTitle.setText(value.articleTitle);
            if (!value.articleCover.isEmpty()) {
                Glide.with(this).load(value.articleCover).centerCrop().into(this.articleCover);
            } else {
                Glide.with(this).clear(this.articleCover);
                this.articleCover.setImageDrawable(null);
            }
        } else if (!value.linkTitle.isEmpty()) {
            this.articleCard.setVisibility(0);
            this.articleTag.setText(value.linkLabel.isEmpty() ? "相关动态" : value.linkLabel);
            this.articleTitle.setText(value.linkTitle);
            if (!value.linkCover.isEmpty()) {
                Glide.with(this).load(value.linkCover).centerCrop().into(this.articleCover);
            } else {
                Glide.with(this).clear(this.articleCover);
                this.articleCover.setImageDrawable(null);
            }
        } else {
            this.articleCard.setVisibility(8);
            Glide.with(this).clear(this.articleCover);
            this.articleCover.setImageDrawable(null);
        }
        if (value.shared != null) {
            this.sharedCard.setVisibility(0);
            this.sharedCard.bind(value.shared);
        } else if ("forward".equals(value.kind)) {
            this.sharedCard.setVisibility(0);
            this.sharedCard.bind(null);
        } else {
            this.sharedCard.setVisibility(8);
        }
        this.likeCount.setText(NativeTheme.count(value.likes));
        this.commentCount.setText(NativeTheme.count(value.comments));
        this.separator.setVisibility(showsTopSeparator ? 0 : 8);
    }

    private void buildMedia(List<String> images) {
        this.media.setImages(images, null, false, this.mediaAction);
    }

    private int dp(float value) {
        return NativeTheme.dp(getContext(), value);
    }
}
