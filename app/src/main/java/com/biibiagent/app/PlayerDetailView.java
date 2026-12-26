package com.biibiagent.app;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.view.GravityCompat;
import androidx.media3.common.MimeTypes;
import androidx.media3.extractor.metadata.dvbsi.AppInfoTableDecoder;
import com.bumptech.glide.Glide;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;
import org.json.JSONArray;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class PlayerDetailView extends FrameLayout implements FollowStore.Listener, FavoriteFolderDrawer.Host {
    private final LinearLayout actionRow;
    private final BiliApi api;
    private long coinCount;
    private final CoinStateView coinIcon;
    private boolean coinRequesting;
    private final TextView coinValue;
    private final Context context;
    private final ImageView cover;
    private boolean danmakuOn;
    private final TextView danmakuValue;
    private final TextView dateLabel;
    private final LinearLayout descCard;
    private final TextView descLabel;
    private final LoadingSkeletonView descSkeleton;
    private boolean destroyed;
    private long detailAid;
    private String detailBvid;
    private final TextView durationChip;
    private final BiliExtras extras;
    private long favCount;
    private final ImageView favIcon;
    private boolean favOn;
    private final TextView favValue;
    private FavoriteFolderDrawer favoriteDrawer;
    private final List<FavoriteFolder> favoriteFolders;
    private final TextView heroMeta;
    private final TextView heroTitle;
    private final VideoItem item;
    private final Map<Long, List<VideoItem>> latestPools;
    private final View latestSection;
    private final LinearLayout latestStack;
    private final LoadingSkeletonView latestSkeleton;
    private long likeCount;
    private final ImageView likeIcon;
    private boolean likeOn;
    private boolean likeRequesting;
    private final TextView likeValue;
    private Listener listener;
    private boolean loopOn;
    private final TextView loopValue;
    private final Handler main;
    private final OwnerDeckView ownerDeck;
    private final List<VideoOwner> owners;
    private int pendingOwnerRequests;
    private final TextView playLabel;
    private final ExecutorService pool;
    private final Map<Long, List<VideoItem>> popularPools;
    private final View popularSection;
    private final LinearLayout popularStack;
    private final LoadingSkeletonView popularSkeleton;
    private int quality;
    private final TextView qualityValue;
    private final List<VideoItem> relatedFallback;
    private boolean relatedRequested;
    private final Set<Long> requestedFans;
    private final Set<Long> requestedFollow;
    private final Set<Long> requestedLatest;
    private final Set<Long> requestedPopular;
    private ContentScrollListener scrollListener;
    private final TextView shareLabel;
    private ImageView shareIcon;
    private final Runnable shareResetRunnable;
    private final LinearLayout stack;
    private float swipeDownX;
    private float swipeDownY;
    private boolean swipeHorizontal;
    private IntConsumer swipeListener;
    private boolean swipeTracking;
    private int userCoins;

    interface Listener {
        void onDanmaku(boolean z);

        void onLoop(boolean z);

        void onOpenProfile(long j);

        void onOpenVideo(VideoItem videoItem);

        void onQuality(int i);
    }

    PlayerDetailView(Context context, BiliApi api, BiliExtras extras, VideoItem item) {
        super(context);
        View.OnClickListener[] clicks;
        FrostedBackdropView headerBlur;
        View headerLine;
        this.pool = Executors.newSingleThreadExecutor();
        this.main = new Handler(Looper.getMainLooper());
        this.owners = new ArrayList();
        this.latestPools = new HashMap();
        this.popularPools = new HashMap();
        this.relatedFallback = new ArrayList();
        this.requestedLatest = new HashSet();
        this.requestedPopular = new HashSet();
        this.requestedFollow = new HashSet();
        this.requestedFans = new HashSet();
        this.relatedRequested = false;
        this.pendingOwnerRequests = 0;
        this.likeOn = false;
        this.favOn = false;
        this.userCoins = 0;
        this.likeRequesting = false;
        this.coinRequesting = false;
        this.favoriteFolders = new ArrayList();
        this.likeCount = 0L;
        this.favCount = 0L;
        this.coinCount = 0L;
        this.detailAid = 0L;
        this.detailBvid = "";
        this.quality = AppInfoTableDecoder.APPLICATION_INFORMATION_TABLE_ID;
        this.danmakuOn = true;
        this.loopOn = false;
        this.swipeDownX = 0.0f;
        this.swipeDownY = 0.0f;
        this.swipeTracking = false;
        this.swipeHorizontal = false;
        this.destroyed = false;
        this.context = context;
        this.api = api;
        this.extras = extras;
        this.item = item;
        this.detailAid = item.aid;
        this.detailBvid = item.bvid;
        setBackgroundColor(NativeTheme.surface(context));
        FollowStore.addListener(this);
        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setFocusable(false);
        scroll.setDescendantFocusability(393216);
        scroll.setOnScrollChangeListener(new View.OnScrollChangeListener() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda23
            @Override // android.view.View.OnScrollChangeListener
            public final void onScrollChange(View view, int i, int i2, int i3, int i4) {
                this.f$0.lambda$new$0(view, i, i2, i3, i4);
            }
        });
        scroll.setPadding(0, NativeTheme.dp(context, 56.0f), 0, NativeTheme.dp(context, 96.0f));
        FrameLayout contentHost = new FrameLayout(context);
        contentHost.setBackgroundColor(NativeTheme.surface(context));
        contentHost.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        addView(contentHost, new FrameLayout.LayoutParams(-1, -1));
        FrostedBackdropView headerBlur2 = new FrostedBackdropView(context);
        headerBlur2.setSource(contentHost);
        headerBlur2.setFrameIntervalMs(45L);
        headerBlur2.setBlurRadiusDp(NativeTheme.MAX_GLASS_BLUR_DP);
        headerBlur2.setGpuBlurEnabled(false);
        headerBlur2.setTint(NativeTheme.videoGlassTint(context, NativeTheme.isDark(context)));
        FrameLayout.LayoutParams headerBlurParams = new FrameLayout.LayoutParams(-1, NativeTheme.dp(context, 56.0f));
        headerBlurParams.gravity = 48;
        addView(headerBlur2, headerBlurParams);
        FrameLayout headerBar = new FrameLayout(context);
        headerBar.setBackgroundColor(0);
        FrameLayout.LayoutParams headerParams = new FrameLayout.LayoutParams(-1, NativeTheme.dp(context, 56.0f));
        headerParams.gravity = 48;
        addView(headerBar, headerParams);
        TextView headerTitle = new TextView(context);
        headerTitle.setText("详情");
        headerTitle.setTextColor(NativeTheme.foreground(context));
        headerTitle.setTextSize(2, 15.0f);
        headerTitle.setTypeface(NativeTheme.bodyTypeface());
        headerTitle.setGravity(16);
        FrameLayout.LayoutParams headerTitleParams = new FrameLayout.LayoutParams(-2, -1);
        headerTitleParams.leftMargin = NativeTheme.dp(context, 10.0f);
        headerBar.addView(headerTitle, headerTitleParams);
        View headerLine2 = new View(context);
        headerLine2.setBackgroundColor(NativeTheme.hairline(context));
        FrameLayout.LayoutParams headerLineParams = new FrameLayout.LayoutParams(-1, Math.max(1, NativeTheme.dp(context, 0.5f)));
        headerLineParams.gravity = 80;
        headerLineParams.leftMargin = NativeTheme.dp(context, 10.0f);
        headerLineParams.rightMargin = NativeTheme.dp(context, 10.0f);
        headerBar.addView(headerLine2, headerLineParams);
        this.stack = new LinearLayout(context);
        this.stack.setOrientation(1);
        this.stack.setPadding(NativeTheme.dp(context, 10.0f), NativeTheme.dp(context, 12.0f), NativeTheme.dp(context, 10.0f), NativeTheme.dp(context, 16.0f));
        scroll.addView(this.stack, new FrameLayout.LayoutParams(-1, -2));
        FrameLayout hero = new FrameLayout(context);
        hero.setClipChildren(true);
        GradientDrawable heroBg = NativeTheme.rounded(NativeTheme.mediaPlaceholder(context), NativeTheme.videoCornerRadius(context));
        hero.setBackground(heroBg);
        LinearLayout.LayoutParams heroParams = new LinearLayout.LayoutParams(-1, 0);
        heroParams.height = Math.round(((context.getResources().getDisplayMetrics().widthPixels - NativeTheme.dp(context, 32.0f)) * 9.0f) / 16.0f);
        this.stack.addView(hero, heroParams);
        hero.setVisibility(8);
        this.cover = new ImageView(context);
        this.cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        hero.addView(this.cover, new FrameLayout.LayoutParams(-1, -1));
        Glide.with(this).load(item.pic).centerCrop().into(this.cover);
        this.durationChip = new TextView(context);
        this.durationChip.setTextColor(-1);
        this.durationChip.setTextSize(2, 11.0f);
        this.durationChip.setTypeface(NativeTheme.numberTypeface());
        this.durationChip.setGravity(17);
        this.durationChip.setPadding(NativeTheme.dp(context, 7.0f), NativeTheme.dp(context, 2.0f), NativeTheme.dp(context, 7.0f), NativeTheme.dp(context, 2.0f));
        this.durationChip.setBackground(NativeTheme.rounded(-956301312, NativeTheme.dp(context, 4.0f)));
        FrameLayout.LayoutParams durationParams = new FrameLayout.LayoutParams(-2, -2);
        durationParams.gravity = 8388693;
        durationParams.rightMargin = NativeTheme.dp(context, 8.0f);
        durationParams.bottomMargin = NativeTheme.dp(context, 8.0f);
        this.durationChip.setText(item.duration);
        hero.addView(this.durationChip, durationParams);
        this.heroTitle = new TextView(context);
        this.heroTitle.setText(item.title);
        this.heroTitle.setTextColor(NativeTheme.foreground(context));
        this.heroTitle.setTextSize(2, 17.0f);
        this.heroTitle.setTypeface(NativeTheme.boldTypeface());
        NativeTheme.applyIosLineHeight(this.heroTitle, 20.0f);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, -2);
        this.stack.addView(this.heroTitle, titleParams);
        LinearLayout metaRow = new LinearLayout(context);
        metaRow.setOrientation(0);
        metaRow.setGravity(16);
        LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(-1, -2);
        metaParams.topMargin = NativeTheme.dp(context, 14.0f);
        this.stack.addView(metaRow, metaParams);
        this.heroMeta = new TextView(context);
        this.heroMeta.setText(item.bvid);
        this.heroMeta.setTextColor(NativeTheme.tertiary(context));
        this.heroMeta.setTextSize(2, 11.0f);
        this.heroMeta.setTypeface(NativeTheme.numberTypeface());
        this.heroMeta.setSingleLine(true);
        this.heroMeta.setEllipsize(TextUtils.TruncateAt.END);
        metaRow.addView(this.heroMeta, new LinearLayout.LayoutParams(-2, -2));
        TextView copy = new TextView(context);
        copy.setText("复制");
        copy.setTextColor(NativeTheme.tertiary(context));
        copy.setTextSize(2, 11.0f);
        copy.setGravity(17);
        copy.setPadding(NativeTheme.dp(context, 4.0f), 0, NativeTheme.dp(context, 4.0f), 0);
        copy.setOnClickListener(new View.OnClickListener() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda24
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$new$1(view);
            }
        });
        metaRow.addView(copy, new LinearLayout.LayoutParams(-2, -2));
        View metaSpacer = new View(context);
        metaRow.addView(metaSpacer, new LinearLayout.LayoutParams(0, 1, 1.0f));
        this.playLabel = new TextView(context);
        this.playLabel.setTextColor(NativeTheme.playColor(context, item.play));
        this.playLabel.setTextSize(2, 11.0f);
        this.playLabel.setTypeface(NativeTheme.numberTypeface());
        metaRow.addView(this.playLabel, new LinearLayout.LayoutParams(-2, -2));
        if (item.play > 0) {
            this.playLabel.setText(NativeTheme.count(item.play) + "播放");
        }
        TextView metaDot = new TextView(context);
        metaDot.setText("·");
        metaDot.setTextColor(NativeTheme.tertiary(context));
        metaDot.setTextSize(2, 11.0f);
        metaDot.setTypeface(NativeTheme.numberTypeface());
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(-2, -2);
        dotParams.leftMargin = NativeTheme.dp(context, 4.0f);
        dotParams.rightMargin = NativeTheme.dp(context, 4.0f);
        metaRow.addView(metaDot, dotParams);
        this.dateLabel = new TextView(context);
        this.dateLabel.setText(dateText(item.pubdate));
        this.dateLabel.setTextColor(NativeTheme.freshnessColor(item.pubdate));
        this.dateLabel.setTextSize(2, 11.0f);
        this.dateLabel.setTypeface(NativeTheme.numberTypeface());
        metaRow.addView(this.dateLabel, new LinearLayout.LayoutParams(-2, -2));
        this.ownerDeck = new OwnerDeckView(context);
        LinearLayout.LayoutParams deckParams = new LinearLayout.LayoutParams(-1, NativeTheme.dp(context, 108.0f));
        deckParams.topMargin = NativeTheme.dp(context, 14.0f);
        this.stack.addView(this.ownerDeck, deckParams);
        this.ownerDeck.setListener(new OwnerDeckView.Listener() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView.1
            @Override // com.biibiagent.app.OwnerDeckView.Listener
            public void onOpenProfile(long mid) {
                if (PlayerDetailView.this.listener != null) {
                    PlayerDetailView.this.listener.onOpenProfile(mid);
                }
            }

            @Override // com.biibiagent.app.OwnerDeckView.Listener
            public void onFollow(VideoOwner owner, boolean next) {
                PlayerDetailView.this.toggleFollow(owner, next);
            }
        });
        if (item.mid > 0) {
            ArrayList<VideoOwner> initial = new ArrayList<>();
            VideoOwner single = new VideoOwner();
            single.mid = item.mid;
            single.name = item.owner;
            single.face = item.ownerFace;
            initial.add(single);
            this.ownerDeck.setOwners(initial);
            this.owners.add(single);
        }
        this.actionRow = new LinearLayout(context);
        this.actionRow.setOrientation(0);
        this.actionRow.setGravity(16);
        this.actionRow.setPadding(NativeTheme.dp(context, 10.0f), NativeTheme.dp(context, 7.0f), NativeTheme.dp(context, 10.0f), NativeTheme.dp(context, 7.0f));
        this.actionRow.setBackground(themeCardBackground(context));
        LinearLayout linearLayout = this.actionRow;
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(-1, NativeTheme.dp(context, 80.0f));
        actionParams.topMargin = NativeTheme.dp(context, 14.0f);
        this.stack.addView(linearLayout, actionParams);
        this.likeIcon = new ImageView(context);
        this.coinIcon = new CoinStateView(context, false);
        this.coinIcon.setIconSizeDp(22.0f);
        this.coinIcon.setNeutralColor(NativeTheme.secondary(context));
        this.favIcon = new ImageView(context);
        this.likeValue = new TextView(context);
        this.coinValue = new TextView(context);
        this.favValue = new TextView(context);
        this.shareLabel = new TextView(context);
        TextView[] values = {this.likeValue, this.coinValue, this.favValue, this.shareLabel};
        int[] icons = {R.drawable.ic_thumb_up, R.drawable.ic_coin, R.drawable.ic_star, R.drawable.ic_share};
        int neutral = NativeTheme.secondary(context);
        int[] tints = {neutral, neutral, neutral, neutral};
        String[] strArr = {"点赞", "投币", "收藏", "分享"};
        ImageView[] iconViews = {this.likeIcon, null, this.favIcon, null};
        View.OnClickListener[] clicks2 = {new View.OnClickListener() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda25
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$new$2(view);
            }
        }, new View.OnClickListener() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda26
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$new$3(view);
            }
        }, new View.OnClickListener() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda27
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$new$4(view);
            }
        }, new View.OnClickListener() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda28
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$new$5(view);
            }
        }};
        int i = 0;
        while (true) {
            TextView headerTitle2 = headerTitle;
            if (i >= 4) {
                break;
            }
            LinearLayout group = new LinearLayout(context);
            FrameLayout contentHost2 = contentHost;
            group.setOrientation(1);
            group.setGravity(17);
            group.setOnClickListener(clicks2[i]);
            if (i == 1) {
                clicks = clicks2;
                headerBlur = headerBlur2;
                headerLine = headerLine2;
                group.addView(this.coinIcon, new LinearLayout.LayoutParams(NativeTheme.dp(context, 24.0f), NativeTheme.dp(context, 24.0f)));
            } else {
                clicks = clicks2;
                headerBlur = headerBlur2;
                headerLine = headerLine2;
                if (iconViews[i] != null) {
                    iconViews[i].setImageResource(icons[i]);
                    iconViews[i].setColorFilter(tints[i]);
                    group.addView(iconViews[i], new LinearLayout.LayoutParams(NativeTheme.dp(context, 24.0f), NativeTheme.dp(context, 24.0f)));
                } else {
                    this.shareIcon = new ImageView(context);
                    this.shareIcon.setImageResource(icons[i]);
                    this.shareIcon.setColorFilter(tints[i]);
                    group.addView(this.shareIcon, new LinearLayout.LayoutParams(NativeTheme.dp(context, 24.0f), NativeTheme.dp(context, 24.0f)));
                }
            }
            values[i].setTextColor(NativeTheme.secondary(context));
            values[i].setTextSize(2, 11.0f);
            values[i].setTypeface(NativeTheme.numberTypeface());
            values[i].setGravity(17);
            values[i].setSingleLine(true);
            values[i].setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams valueParams = new LinearLayout.LayoutParams(-2, -2);
            valueParams.topMargin = NativeTheme.dp(context, 5.0f);
            group.addView(values[i], valueParams);
            linearLayout.addView(group, new LinearLayout.LayoutParams(0, -2, 1.0f));
            i++;
            icons = icons;
            headerTitle = headerTitle2;
            contentHost = contentHost2;
            clicks2 = clicks;
            headerBlur2 = headerBlur;
            headerLine2 = headerLine;
        }
        this.shareLabel.setText("分享");
        this.shareLabel.setTextSize(2, 11.0f);
        this.shareLabel.setTypeface(NativeTheme.titleTypeface());
        this.shareResetRunnable = new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                if (PlayerDetailView.this.shareLabel != null) {
                    PlayerDetailView.this.shareLabel.setText("分享");
                }
            }
        };
        this.likeValue.setText("点赞");
        this.coinValue.setText("投币");
        this.favValue.setText("收藏");
        this.qualityValue = new TextView(context);
        this.danmakuValue = new TextView(context);
        this.loopValue = new TextView(context);
        updateSettings();
        this.descCard = new LinearLayout(context);
        this.descCard.setOrientation(1);
        this.descCard.setPadding(NativeTheme.dp(context, 10.0f), NativeTheme.dp(context, 14.0f), NativeTheme.dp(context, 10.0f), NativeTheme.dp(context, 14.0f));
        this.descCard.setBackground(themeCardBackground(context));
        LinearLayout descCard = this.descCard;
        LinearLayout.LayoutParams descParams = new LinearLayout.LayoutParams(-1, -2);
        descParams.topMargin = NativeTheme.dp(context, 14.0f);
        this.stack.addView(descCard, descParams);
        this.descLabel = new TextView(context);
        this.descLabel.setTextColor(NativeTheme.secondary(context));
        this.descLabel.setTextSize(2, 14.0f);
        NativeTheme.applyIosLineHeight(this.descLabel, 22.0f);
        this.descSkeleton = new LoadingSkeletonView(context);
        this.descSkeleton.setMode(LoadingSkeletonView.MODE_TEXT);
        descCard.addView(this.descSkeleton, new LinearLayout.LayoutParams(-1, -2));
        descCard.addView(this.descLabel, new LinearLayout.LayoutParams(-1, -2));
        boolean hasDesc = item.desc != null && !item.desc.isEmpty();
        this.descLabel.setText(hasDesc ? item.desc : "暂无简介");
        this.descLabel.setVisibility(hasDesc ? 0 : 8);
        this.descSkeleton.setVisibility(hasDesc ? 8 : 0);
        LinearLayout latestSectionBox = new LinearLayout(context);
        latestSectionBox.setOrientation(1);
        LinearLayout.LayoutParams latestParams = new LinearLayout.LayoutParams(-1, -2);
        latestParams.topMargin = NativeTheme.dp(context, 14.0f);
        this.stack.addView(latestSectionBox, latestParams);
        TextView latestTitle = sectionTitle("UP最新视频");
        latestSectionBox.addView(latestTitle);
        this.latestStack = new LinearLayout(context);
        this.latestStack.setOrientation(1);
        latestSectionBox.addView(this.latestStack);
        this.latestSkeleton = new LoadingSkeletonView(context);
        this.latestSkeleton.setMode(LoadingSkeletonView.MODE_ROWS);
        this.latestSkeleton.setRowCount(3);
        this.latestStack.addView(this.latestSkeleton, new LinearLayout.LayoutParams(-1, -2));
        this.latestSection = latestSectionBox;
        this.latestSection.setVisibility(8);
        LinearLayout popularSectionBox = new LinearLayout(context);
        popularSectionBox.setOrientation(1);
        LinearLayout.LayoutParams popularParams = new LinearLayout.LayoutParams(-1, -2);
        popularParams.topMargin = NativeTheme.dp(context, 14.0f);
        this.stack.addView(popularSectionBox, popularParams);
        popularSectionBox.addView(sectionTitle("UP最赞视频"));
        this.popularStack = new LinearLayout(context);
        this.popularStack.setOrientation(1);
        popularSectionBox.addView(this.popularStack);
        this.popularSkeleton = new LoadingSkeletonView(context);
        this.popularSkeleton.setMode(LoadingSkeletonView.MODE_ROWS);
        this.popularSkeleton.setRowCount(3);
        this.popularStack.addView(this.popularSkeleton, new LinearLayout.LayoutParams(-1, -2));
        this.popularSection = popularSectionBox;
        this.popularSection.setVisibility(8);
        this.heroMeta.setText(metaLine(item.pubdate, item.bvid, item.duration));
        loadDetail();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$0(View view, int scrollX, int scrollY, int oldScrollX, int oldScrollY) {
        final PlayerDetailView f$0 = PlayerDetailView.this;
        int dy = scrollY - oldScrollY;
        if (dy != 0 && this.scrollListener != null) {
            this.scrollListener.onContentScroll(dy, scrollY);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$1(View v) {
        final PlayerDetailView f$0 = PlayerDetailView.this;
        copyBvid();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$2(View v) {
        final PlayerDetailView f$0 = PlayerDetailView.this;
        toggleLike();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$3(View v) {
        final PlayerDetailView f$0 = PlayerDetailView.this;
        addCoin();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$4(View v) {
        final PlayerDetailView f$0 = PlayerDetailView.this;
        toggleFavorite();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$5(View v) {
        final PlayerDetailView f$0 = PlayerDetailView.this;
        share();
    }

    void setListener(Listener value) {
        this.listener = value;
    }

    void setOnSwipeListener(IntConsumer value) {
        this.swipeListener = value;
    }

    void setOnContentScrollListener(ContentScrollListener value) {
        this.scrollListener = value;
    }

    @Override // android.view.ViewGroup
    public boolean onInterceptTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case 0:
                this.swipeDownX = event.getX();
                this.swipeDownY = event.getY();
                this.swipeTracking = true;
                this.swipeHorizontal = false;
                return false;
            case 1:
            default:
                return false;
            case 2:
                if (!this.swipeTracking) {
                    return false;
                }
                float dx = event.getX() - this.swipeDownX;
                float dy = event.getY() - this.swipeDownY;
                float slop = NativeTheme.dp(this.context, 14.0f);
                if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.4f) {
                    int[] deck = new int[2];
                    this.ownerDeck.getLocationInWindow(deck);
                    int[] self = new int[2];
                    getLocationInWindow(self);
                    float deckTop = deck[1] - self[1];
                    float deckBottom = this.ownerDeck.getHeight() + deckTop;
                    boolean startedOnDeck = this.swipeDownY >= deckTop && this.swipeDownY <= deckBottom;
                    if (!startedOnDeck || !this.ownerDeck.isStacked()) {
                        this.swipeHorizontal = true;
                        return true;
                    }
                }
                return false;
        }
    }

    @Override // android.view.View
    public boolean onTouchEvent(MotionEvent event) {
        if (!this.swipeHorizontal) {
            return super.onTouchEvent(event);
        }
        switch (event.getActionMasked()) {
            case 1:
            case 3:
                float dx = event.getX() - this.swipeDownX;
                if (Math.abs(dx) > NativeTheme.dp(this.context, 40.0f) && this.swipeListener != null) {
                    this.swipeListener.accept(dx < 0.0f ? 1 : -1);
                }
                this.swipeHorizontal = false;
                this.swipeTracking = false;
                return true;
            case 2:
                return true;
            default:
                return true;
        }
    }

    void setPlaybackState(int quality, boolean danmaku, boolean loop) {
        this.quality = quality;
        this.danmakuOn = danmaku;
        this.loopOn = loop;
        updateSettings();
    }

    private void updateSettings() {
        this.qualityValue.setText(qualityLabel(this.quality));
        this.qualityValue.setTextColor(NativeTheme.TAB_PINK);
        this.danmakuValue.setText(this.danmakuOn ? "开" : "关");
        this.danmakuValue.setTextColor(this.danmakuOn ? NativeTheme.TAB_PINK : NativeTheme.tertiary(this.context));
        this.loopValue.setText(this.loopOn ? "开" : "关");
        this.loopValue.setTextColor(this.loopOn ? NativeTheme.TAB_PINK : NativeTheme.tertiary(this.context));
    }

    private void cycleQuality() {
        int i = 80;
        if (this.quality < 116) {
            if (this.quality >= 80) {
                i = 64;
            } else {
                i = 32;
                if (this.quality < 64) {
                    i = this.quality >= 32 ? 16 : 116;
                }
            }
        }
        this.quality = i;
        updateSettings();
        if (this.listener != null) {
            this.listener.onQuality(this.quality);
        }
    }

    private static String qualityLabel(int qn) {
        if (qn >= 116) {
            return "1080P60";
        }
        if (qn >= 112) {
            return "1080P+";
        }
        if (qn >= 80) {
            return "1080P";
        }
        if (qn >= 74) {
            return "720P60";
        }
        if (qn >= 64) {
            return "720P";
        }
        if (qn >= 32) {
            return "480P";
        }
        return "360P";
    }

    private TextView sectionTitle(String text) {
        TextView title = new TextView(this.context);
        title.setText(text);
        title.setTextColor(NativeTheme.foreground(this.context));
        title.setTextSize(2, 14.0f);
        title.setTypeface(NativeTheme.titleTypeface());
        return title;
    }

    private View settingRow(String title, TextView value, final View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this.context);
        row.setOrientation(0);
        row.setGravity(16);
        row.setPadding(NativeTheme.dp(this.context, 10.0f), 0, NativeTheme.dp(this.context, 10.0f), 0);
        row.setMinimumHeight(NativeTheme.dp(this.context, 44.0f));
        row.setOnClickListener(new View.OnClickListener() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda16
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                PlayerDetailView.lambda$settingRow$6(click, view);
            }
        });
        TextView label = new TextView(this.context);
        label.setText(title);
        label.setTextColor(NativeTheme.foreground(this.context));
        label.setTextSize(2, 13.0f);
        label.setTypeface(NativeTheme.titleTypeface());
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1.0f));
        value.setTextSize(2, 11.0f);
        value.setTypeface(NativeTheme.numberTypeface());
        row.addView(value, new LinearLayout.LayoutParams(-2, -2));
        ImageView chevron = new ImageView(this.context);
        chevron.setImageResource(R.drawable.ic_chevron_down);
        chevron.setColorFilter(NativeTheme.tertiary(this.context));
        chevron.setRotation(-90.0f);
        LinearLayout.LayoutParams chevronParams = new LinearLayout.LayoutParams(NativeTheme.dp(this.context, 16.0f), NativeTheme.dp(this.context, 16.0f));
        chevronParams.leftMargin = NativeTheme.dp(this.context, 4.0f);
        row.addView(chevron, chevronParams);
        return row;
    }

    static /* synthetic */ void lambda$settingRow$6(View.OnClickListener click, View v) {
        Haptics.tap(v);
        click.onClick(v);
    }

    private View settingDivider() {
        View line = new View(this.context);
        line.setBackgroundColor(NativeTheme.hairline(this.context));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, Math.max(1, NativeTheme.dp(this.context, 0.5f)));
        params.leftMargin = NativeTheme.dp(this.context, 10.0f);
        params.rightMargin = NativeTheme.dp(this.context, 10.0f);
        line.setLayoutParams(params);
        return line;
    }

    private static String dateText(long pubdate) {
        if (pubdate <= 0) {
            return "";
        }
        long seconds = pubdate > 100000000000L ? pubdate / 1000 : pubdate;
        SimpleDateFormat format = new SimpleDateFormat("yyyy年M月d日", Locale.CHINA);
        return format.format(new Date(1000 * seconds));
    }

    private void copyBvid() {
        String bvid = (this.detailBvid == null || this.detailBvid.isEmpty()) ? this.item.bvid : this.detailBvid;
        if (bvid == null || bvid.isEmpty()) {
            return;
        }
        ClipboardManager clipboard = (ClipboardManager) this.context.getSystemService("clipboard");
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("bvid", bvid));
        }
        Toast.makeText(this.context, "已复制 BV 号", 0).show();
        Haptics.tap(this);
    }

    private static String metaLine(long pubdate, String bvid, String duration) {
        StringBuilder text = new StringBuilder();
        long seconds = pubdate > 100000000000L ? pubdate / 1000 : pubdate;
        if (seconds > 0) {
            SimpleDateFormat format = new SimpleDateFormat("yyyy年M月d日", Locale.CHINA);
            text.append(format.format(new Date(1000 * seconds)));
        }
        if (bvid != null && !bvid.isEmpty()) {
            if (text.length() > 0) {
                text.append("  ·  ");
            }
            text.append(bvid);
        }
        if (duration != null && !duration.isEmpty()) {
            if (text.length() > 0) {
                text.append("  ·  ");
            }
            text.append(duration);
        }
        return text.toString();
    }

    private void loadDetail() {
        final String bvid = this.item.bvid;
        this.pool.execute(new Runnable() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda2
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$loadDetail$8(bvid);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$loadDetail$8(String bvid) {
        final JSONObject value = this.extras.videoInfo(bvid);
        this.main.post(new Runnable() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda20
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$loadDetail$7(value);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$loadDetail$7(JSONObject value) {
        if (this.destroyed) {
            return;
        }
        if (value == null || !value.optBoolean("ok", false)) {
            if (this.descSkeleton.getVisibility() == 0) {
                this.descSkeleton.stop();
                this.descSkeleton.setVisibility(8);
                this.descLabel.setText("简介加载失败");
                this.descLabel.setVisibility(0);
            }
            return;
        }
        applyDetail(value);
    }

    private void applyDetail(JSONObject value) {
        JSONObject stat;
        String desc;
        String pic;
        String title = value.optString("title", "");
        if (!title.isEmpty()) {
            this.heroTitle.setText(title);
            this.item.title = title;
        }
        String strOptString = value.optString("desc", "");
        String desc2 = strOptString;
        this.descLabel.setText(desc2.isEmpty() ? "暂无简介" : desc2);
        if (!desc2.isEmpty()) {
            this.item.desc = desc2;
        }
        this.descSkeleton.stop();
        this.descSkeleton.setVisibility(8);
        this.descLabel.setVisibility(0);
        String strOptString2 = value.optString("pic", "");
        String pic2 = strOptString2;
        if (!strOptString2.isEmpty()) {
            Glide.with(this).load(pic2).centerCrop().into(this.cover);
            this.item.pic = pic2;
        }
        this.detailAid = value.optLong("aid", this.detailAid);
        this.detailBvid = value.optString("bvid", this.detailBvid);
        this.item.aid = this.detailAid;
        this.api.prefetchShareContent(this.detailAid, this.item.title);
        String duration = value.optString("duration", "");
        if (!duration.isEmpty()) {
            this.durationChip.setText(duration);
            this.item.duration = duration;
        }
        VideoItem videoItem = this.item;
        long pubdate = value.optLong("pubdate", this.item.pubdate);
        videoItem.pubdate = pubdate;
        this.heroMeta.setText(this.detailBvid);
        this.dateLabel.setText(dateText(pubdate));
        this.dateLabel.setTextColor(NativeTheme.freshnessColor(pubdate));
        JSONObject stat2 = value.optJSONObject("stat");
        if (stat2 != null) {
            VideoItem videoItem2 = this.item;
            long views = stat2.optLong("view", 0L);
            videoItem2.play = views;
            this.playLabel.setText(NativeTheme.count(views) + "播放");
            this.playLabel.setTextColor(NativeTheme.playColor(this.context, views));
            this.likeCount = stat2.optLong("like", 0L);
            this.favCount = stat2.optLong("favorite", 0L);
            this.coinCount = stat2.optLong("coin", 0L);
            updateActions();
        }
        this.likeOn = value.optBoolean("liked", false);
        this.favOn = value.optBoolean("faved", false);
        this.userCoins = Math.max(0, Math.min(2, value.optInt("coined", 0)));
        this.favoriteFolders.clear();
        JSONArray folderRows = value.optJSONArray("favoriteFolders");
        if (folderRows != null) {
            int i = 0;
            while (i < folderRows.length()) {
                JSONObject jSONObject = folderRows.optJSONObject(i);
                if (jSONObject == null) {
                    stat = stat2;
                    desc = desc2;
                    pic = pic2;
                } else {
                    FavoriteFolder entry = new FavoriteFolder();
                    stat = stat2;
                    desc = desc2;
                    pic = pic2;
                    entry.id = jSONObject.optLong("id", 0L);
                    entry.title = jSONObject.optString("title", "收藏夹");
                    entry.count = jSONObject.optInt("count", 0);
                    entry.faved = jSONObject.optBoolean("faved", false);
                    if (entry.id > 0) {
                        this.favoriteFolders.add(entry);
                    }
                }
                i++;
                stat2 = stat;
                desc2 = desc;
                pic2 = pic;
            }
        }
        if (this.favoriteFolders.size() > 0) {
            for (FavoriteFolder favoriteFolder : this.favoriteFolders) {
                if (favoriteFolder.faved) {
                    this.favOn = true;
                    break;
                }
            }
        }
        updateActions();
        JSONArray ownerRows = value.optJSONArray("owners");
        ArrayList<VideoOwner> arrayList = new ArrayList<>();
        if (ownerRows != null) {
            for (int i2 = 0; i2 < ownerRows.length(); i2++) {
                VideoOwner owner = VideoOwner.from(ownerRows.optJSONObject(i2));
                if (owner.mid > 0) {
                    arrayList.add(owner);
                }
            }
        }
        if (arrayList.isEmpty() && this.item.mid > 0) {
            VideoOwner single = new VideoOwner();
            single.mid = this.item.mid;
            single.name = this.item.owner;
            single.face = this.item.ownerFace;
            arrayList.add(single);
        }
        if (!arrayList.isEmpty()) {
            this.owners.clear();
            this.owners.addAll(arrayList);
            this.ownerDeck.setOwners(this.owners);
            for (VideoOwner owner2 : this.owners) {
                Boolean cached = FollowStore.cached(owner2.mid);
                if (cached != null) {
                    this.ownerDeck.setFollowState(owner2.mid, cached.booleanValue());
                }
                refreshFollow(owner2.mid);
                refreshFans(owner2.mid);
                loadOwnerVideos(owner2.mid, "pubdate", true);
                loadOwnerVideos(owner2.mid, "click", false);
            }
            this.pendingOwnerRequests = this.owners.size() * 2;
            this.latestSection.setVisibility(0);
            this.popularSection.setVisibility(0);
            this.latestSkeleton.start();
            this.popularSkeleton.start();
            loadRelatedFallback();
        }
        if (value.has("followed") && this.item.mid > 0) {
            FollowStore.set(this.item.mid, value.optBoolean("followed", false));
        }
    }

    private void refreshFollow(final long mid) {
        if (mid <= 0 || !this.requestedFollow.add(Long.valueOf(mid))) {
            return;
        }
        final int token = FollowStore.beginRefresh(mid);
        this.pool.execute(new Runnable() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda29
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$refreshFollow$10(mid, token);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$refreshFollow$10(final long mid, final int token) {
        final JSONObject value = this.extras.relation(mid);
        this.main.post(new Runnable() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda3
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$refreshFollow$9(value, mid, token);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$refreshFollow$9(JSONObject value, long mid, int token) {
        if (!this.destroyed && value != null && value.optBoolean("ok", false)) {
            FollowStore.applyRemote(mid, value.optBoolean("followed", false), token);
        }
    }

    private void refreshFans(final long mid) {
        if (mid <= 0 || !this.requestedFans.add(Long.valueOf(mid))) {
            return;
        }
        this.pool.execute(new Runnable() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda30
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$refreshFans$12(mid);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$refreshFans$12(final long mid) {
        final JSONObject value = this.extras.fans(mid);
        this.main.post(new Runnable() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda12
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$refreshFans$11(value, mid);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$refreshFans$11(JSONObject value, long mid) {
        if (!this.destroyed && value != null && value.optBoolean("ok", false)) {
            VideoOwner update = new VideoOwner();
            update.mid = mid;
            update.follower = value.optLong("follower", 0L);
            this.ownerDeck.updateOwner(update);
        }
    }

    private static GradientDrawable themeCardBackground(Context context) {
        GradientDrawable background = NativeTheme.rounded(NativeTheme.card(context), NativeTheme.dp(context, 18.0f));
        background.setStroke(Math.max(1, NativeTheme.dp(context, 0.5f)), NativeTheme.hairline(context));
        return background;
    }

    private void loadRelatedFallback() {
        if (this.relatedRequested) {
            return;
        }
        this.relatedRequested = true;
        this.pool.execute(new Runnable() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda11
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$loadRelatedFallback$16();
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$loadRelatedFallback$16() {
        final JSONObject value = this.extras.related(this.item.bvid);
        this.main.post(new Runnable() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda31
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$loadRelatedFallback$15(value);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$loadRelatedFallback$15(JSONObject value) {
        JSONArray array;
        if (this.destroyed) {
            return;
        }
        this.relatedFallback.clear();
        if (value != null && value.optBoolean("ok", false) && (array = value.optJSONArray("items")) != null) {
            for (int i = 0; i < array.length(); i++) {
                JSONObject row = array.optJSONObject(i);
                if (row != null) {
                    VideoItem video = VideoItem.from(row);
                    if (!video.bvid.isEmpty() && !video.bvid.equals(this.item.bvid)) {
                        this.relatedFallback.add(video);
                    }
                }
            }
        }
        for (VideoOwner owner : this.owners) {
            ArrayList<VideoItem> mine = new ArrayList<>();
            for (VideoItem video2 : this.relatedFallback) {
                if (video2.mid == owner.mid) {
                    mine.add(video2);
                }
            }
            if (!mine.isEmpty()) {
                ArrayList<VideoItem> latest = new ArrayList<>(mine);
                latest.sort(new Comparator() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda34
                    @Override // java.util.Comparator
                    public final int compare(Object obj, Object obj2) {
                        return Long.compare(((VideoItem) obj2).pubdate, ((VideoItem) obj).pubdate);
                    }
                });
                ArrayList<VideoItem> popular = new ArrayList<>(mine);
                popular.sort(new Comparator() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda35
                    @Override // java.util.Comparator
                    public final int compare(Object obj, Object obj2) {
                        return Long.compare(((VideoItem) obj2).play, ((VideoItem) obj).play);
                    }
                });
                List<VideoItem> existingLatest = this.latestPools.get(Long.valueOf(owner.mid));
                List<VideoItem> existingPopular = this.popularPools.get(Long.valueOf(owner.mid));
                if (existingLatest == null || existingLatest.isEmpty()) {
                    this.latestPools.put(Long.valueOf(owner.mid), latest);
                }
                if (existingPopular == null || existingPopular.isEmpty()) {
                    this.popularPools.put(Long.valueOf(owner.mid), popular);
                }
            }
        }
        renderRecommendations();
    }

    private void loadOwnerVideos(final long mid, final String order, final boolean latest) {
        Set<Long> requested = latest ? this.requestedLatest : this.requestedPopular;
        if (mid <= 0 || !requested.add(Long.valueOf(mid))) {
            return;
        }
        this.pool.execute(new Runnable() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda14
            @Override // java.lang.Runnable
            public final void run() {
                try {
                    this.f$0.lambda$loadOwnerVideos$18(mid, order, latest);
                } catch (Exception ignored) {
                }
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$loadOwnerVideos$18(final long mid, String order, final boolean latest) throws Exception {
        final JSONObject value = this.extras.space(mid, 1, order);
        this.main.post(new Runnable() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda4
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$loadOwnerVideos$17(value, mid, latest);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$loadOwnerVideos$17(JSONObject value, long mid, boolean latest) {
        if (this.destroyed) {
            return;
        }
        ArrayList<VideoItem> rows = new ArrayList<>();
        if (value != null && value.optBoolean("ok", false)) {
            if (value.has("follower")) {
                VideoOwner update = new VideoOwner();
                update.mid = mid;
                update.follower = value.optLong("follower", 0L);
                this.ownerDeck.updateOwner(update);
            }
            JSONArray items = value.optJSONArray("items");
            if (items != null) {
                for (int i = 0; i < items.length(); i++) {
                    JSONObject row = items.optJSONObject(i);
                    if (row != null) {
                        rows.add(VideoItem.from(row));
                    }
                }
            }
        }
        if (latest) {
            if (!rows.isEmpty() || !this.latestPools.containsKey(Long.valueOf(mid))) {
                this.latestPools.put(Long.valueOf(mid), rows);
            }
        } else if (!rows.isEmpty() || !this.popularPools.containsKey(Long.valueOf(mid))) {
            this.popularPools.put(Long.valueOf(mid), rows);
        }
        this.pendingOwnerRequests = Math.max(0, this.pendingOwnerRequests - 1);
        renderRecommendations();
    }

    private void renderRecommendations() {
        for (VideoOwner owner : this.owners) {
            List<VideoItem> latestPool = this.latestPools.get(Long.valueOf(owner.mid));
            List<VideoItem> popularPool = this.popularPools.get(Long.valueOf(owner.mid));
            if ((latestPool == null || latestPool.isEmpty()) && popularPool != null && !popularPool.isEmpty()) {
                ArrayList<VideoItem> fallback = new ArrayList<>(popularPool);
                fallback.sort(new Comparator() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda22
                    @Override // java.util.Comparator
                    public final int compare(Object obj, Object obj2) {
                        return Long.compare(((VideoItem) obj2).pubdate, ((VideoItem) obj).pubdate);
                    }
                });
                this.latestPools.put(Long.valueOf(owner.mid), fallback);
            }
            List<VideoItem> latestPool2 = this.latestPools.get(Long.valueOf(owner.mid));
            List<VideoItem> popularPool2 = this.popularPools.get(Long.valueOf(owner.mid));
            if (popularPool2 == null || popularPool2.isEmpty()) {
                if (latestPool2 != null && !latestPool2.isEmpty()) {
                    ArrayList<VideoItem> fallback2 = new ArrayList<>(latestPool2);
                    fallback2.sort(new Comparator() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda32
                        @Override // java.util.Comparator
                        public final int compare(Object obj, Object obj2) {
                            return Long.compare(((VideoItem) obj2).play, ((VideoItem) obj).play);
                        }
                    });
                    this.popularPools.put(Long.valueOf(owner.mid), fallback2);
                }
            }
        }
        HashSet<String> seen = new HashSet<>();
        List<VideoItem> latest = pickLatest(seen);
        latest.addAll(pickLatestFill(latest, seen));
        List<VideoItem> popular = pickPopular(latest, seen);
        populate(this.latestStack, latest);
        populate(this.popularStack, popular);
        this.latestSkeleton.stop();
        this.popularSkeleton.stop();
        this.latestSection.setVisibility(latest.isEmpty() ? 8 : 0);
        this.popularSection.setVisibility(popular.isEmpty() ? 8 : 0);
    }

    private List<VideoItem> pickLatest(Set<String> seen) {
        ArrayList<List<VideoItem>> pools = new ArrayList<>();
        for (VideoOwner owner : this.owners) {
            List<VideoItem> source = this.latestPools.get(Long.valueOf(owner.mid));
            if (source != null) {
                ArrayList<VideoItem> filtered = new ArrayList<>();
                for (VideoItem video : source) {
                    if (recommendable(video)) {
                        filtered.add(video);
                    }
                }
                filtered.sort(new Comparator() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda17
                    @Override // java.util.Comparator
                    public final int compare(Object obj, Object obj2) {
                        return Long.compare(((VideoItem) obj2).pubdate, ((VideoItem) obj).pubdate);
                    }
                });
                if (!filtered.isEmpty()) {
                    pools.add(filtered);
                }
            }
        }
        List<VideoItem> selected = roundRobin(pools, 5, seen);
        selected.sort(new Comparator() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda18
            @Override // java.util.Comparator
            public final int compare(Object obj, Object obj2) {
                return Long.compare(((VideoItem) obj2).pubdate, ((VideoItem) obj).pubdate);
            }
        });
        return selected;
    }

    private List<VideoItem> pickLatestFill(List<VideoItem> selected, Set<String> seen) {
        if (selected.size() >= 5) {
            return new ArrayList();
        }
        ArrayList<VideoItem> rest = new ArrayList<>();
        for (List<VideoItem> pool : this.latestPools.values()) {
            rest.addAll(pool);
        }
        rest.sort(new Comparator() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda13
            @Override // java.util.Comparator
            public final int compare(Object obj, Object obj2) {
                return Long.compare(((VideoItem) obj2).pubdate, ((VideoItem) obj).pubdate);
            }
        });
        ArrayList<VideoItem> fill = new ArrayList<>();
        for (VideoItem video : rest) {
            if (selected.size() + fill.size() >= 5) {
                break;
            }
            if (recommendable(video) && seen.add(video.bvid)) {
                fill.add(video);
            }
        }
        return fill;
    }

    private List<VideoItem> pickPopular(List<VideoItem> latest, Set<String> seen) {
        ArrayList<List<VideoItem>> pools = new ArrayList<>();
        for (VideoOwner owner : this.owners) {
            List<VideoItem> source = this.popularPools.get(Long.valueOf(owner.mid));
            if (source == null) {
                source = this.latestPools.get(Long.valueOf(owner.mid));
            }
            if (source != null) {
                ArrayList<VideoItem> arrayList = new ArrayList<>();
                boolean usesLikes = false;
                for (VideoItem video : source) {
                    if (video.like > 0) {
                        usesLikes = true;
                    }
                    if (recommendable(video)) {
                        arrayList.add(video);
                    }
                }
                final boolean likes = usesLikes;
                arrayList.sort(new Comparator() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda37
                    @Override // java.util.Comparator
                    public final int compare(Object obj, Object obj2) {
                        return PlayerDetailView.lambda$pickPopular$24(likes, (VideoItem) obj, (VideoItem) obj2);
                    }
                });
                if (!arrayList.isEmpty()) {
                    pools.add(arrayList);
                }
            }
        }
        List<VideoItem> selected = roundRobin(pools, 5, seen);
        if (selected.size() < 5) {
            ArrayList<VideoItem> rest = new ArrayList<>();
            for (List<VideoItem> list : pools) {
                rest.addAll(list);
            }
            rest.sort(new Comparator() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda38
                @Override // java.util.Comparator
                public final int compare(Object obj, Object obj2) {
                    return PlayerDetailView.lambda$pickPopular$25((VideoItem) obj, (VideoItem) obj2);
                }
            });
            for (VideoItem videoItem : rest) {
                if (selected.size() >= 5) {
                    break;
                }
                if (seen.add(videoItem.bvid)) {
                    selected.add(videoItem);
                }
            }
        }
        return selected;
    }

    static /* synthetic */ int lambda$pickPopular$24(boolean likes, VideoItem a, VideoItem b) {
        return Long.compare((!likes || a.like <= 0) ? a.play : a.like, (!likes || b.like <= 0) ? b.play : b.like) * (-1);
    }

    static /* synthetic */ int lambda$pickPopular$25(VideoItem a, VideoItem b) {
        return Long.compare(a.like > 0 ? a.like : a.play, b.like > 0 ? b.like : b.play) * (-1);
    }

    private boolean recommendable(VideoItem video) {
        return (video == null || video.bvid.isEmpty() || video.bvid.equals(this.item.bvid)) ? false : true;
    }

    private List<VideoItem> roundRobin(List<List<VideoItem>> pools, int limit, Set<String> seen) {
        ArrayList<VideoItem> selected = new ArrayList<>();
        if (pools.isEmpty()) {
            return selected;
        }
        int max = 0;
        Iterator<List<VideoItem>> it = pools.iterator();
        while (it.hasNext()) {
            max = Math.max(max, it.next().size());
        }
        for (int round = 0; selected.size() < limit && round < max; round++) {
            for (List<VideoItem> pool : pools) {
                if (round < pool.size()) {
                    VideoItem video = pool.get(round);
                    if (seen.add(video.bvid)) {
                        selected.add(video);
                        if (selected.size() == limit) {
                            break;
                        }
                    } else {
                        continue;
                    }
                }
            }
        }
        return selected;
    }

    private void populate(LinearLayout container, List<VideoItem> videos) {
        container.removeAllViews();
        for (int i = 0; i < videos.size(); i++) {
            VideoItem video = videos.get(i);
            View row = videoRow(video);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.topMargin = NativeTheme.dp(this.context, 6.0f);
            container.addView(row, params);
        }
    }

    private View videoRow(final VideoItem video) {
        VideoRowView view = new VideoRowView(this.context);
        view.setItem(video, new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                PlayerDetailView.this.lambda$videoRow$26(video, view);
            }
        });
        return view;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$videoRow$26(VideoItem video, View v) {
        Haptics.tap(v);
        if (this.listener != null) {
            this.listener.onOpenVideo(video);
        }
    }

    private void updateActions() {
        updateActions(false);
    }

    private void updateActions(boolean animateCoin) {
        this.likeValue.setText(NativeTheme.count(this.likeCount));
        this.coinValue.setText(NativeTheme.count(this.coinCount));
        this.favValue.setText(NativeTheme.count(this.favCount));
        this.likeIcon.setImageResource(this.likeOn ? R.drawable.ic_thumb_up_filled : R.drawable.ic_thumb_up);
        this.likeIcon.setColorFilter(this.likeOn ? ActionMotion.LIKE_PINK : NativeTheme.secondary(this.context));
        this.favIcon.setImageResource(this.favOn ? R.drawable.ic_star_filled : R.drawable.ic_star);
        this.favIcon.setColorFilter(this.favOn ? ActionMotion.ACTIVE_GOLD : NativeTheme.secondary(this.context));
        if (this.shareIcon != null) {
            this.shareIcon.setColorFilter(NativeTheme.secondary(this.context));
        }
        this.coinIcon.setCoins(this.userCoins, animateCoin);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void toggleFollow(final VideoOwner owner, final boolean next) {
        if (owner == null || owner.mid <= 0) {
            return;
        }
        this.ownerDeck.setFollowBusy(owner.mid, true);
        this.pool.execute(new Runnable() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda8
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$toggleFollow$28(owner, next);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$toggleFollow$28(final VideoOwner owner, final boolean next) {
        final JSONObject value = this.extras.follow(owner.mid, next);
        this.main.post(new Runnable() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda7
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$toggleFollow$27(owner, value, next);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$toggleFollow$27(VideoOwner owner, JSONObject value, boolean next) {
        if (this.destroyed) {
            return;
        }
        this.ownerDeck.setFollowBusy(owner.mid, false);
        boolean ok = value != null && value.optBoolean("ok", false);
        if (ok) {
            FollowStore.set(owner.mid, next);
            Haptics.tap(this);
        } else {
            Toast.makeText(this.context, value != null ? value.optString("error", "关注失败") : "关注失败", 0).show();
        }
    }

    private void toggleLike() {
        if (this.likeRequesting) {
            return;
        }
        final long aid = this.detailAid > 0 ? this.detailAid : this.item.aid;
        if (aid <= 0) {
            return;
        }
        final boolean next = !this.likeOn;
        this.likeRequesting = true;
        this.pool.execute(new Runnable() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda15
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$toggleLike$30(aid, next);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$toggleLike$30(long aid, final boolean next) {
        final JSONObject value = this.extras.like(aid, next);
        this.main.post(new Runnable() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda19
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$toggleLike$29(value, next);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$toggleLike$29(JSONObject value, boolean next) {
        this.likeRequesting = false;
        if (!this.destroyed && value != null && value.optBoolean("ok", false)) {
            this.likeOn = next;
            this.likeCount = Math.max(0L, this.likeCount + ((long) (next ? 1 : -1)));
            updateActions();
            animateLike(next);
            Haptics.tap(this);
        }
    }

    private void addCoin() {
        if (this.coinRequesting) {
            return;
        }
        final long aid = this.detailAid > 0 ? this.detailAid : this.item.aid;
        if (aid <= 0) {
            return;
        }
        if (this.userCoins >= 2) {
            Haptics.warning(this);
            Toast.makeText(this.context, "最多投 2 个币", 0).show();
        } else {
            this.coinRequesting = true;
            this.pool.execute(new Runnable() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda33
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$addCoin$32(aid);
                }
            });
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$addCoin$32(long aid) {
        final JSONObject value = this.extras.coin(aid, 1, false);
        this.main.post(new Runnable() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda21
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$addCoin$31(value);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$addCoin$31(JSONObject value) {
        this.coinRequesting = false;
        if (this.destroyed) {
            return;
        }
        if (value == null || !value.optBoolean("ok", false)) {
            Toast.makeText(this.context, value != null ? value.optString("error", "投币失败") : "投币失败", 0).show();
            return;
        }
        this.userCoins = Math.min(2, this.userCoins + 1);
        this.coinCount++;
        updateActions(true);
        playCoinAnimation();
        Haptics.medium(this);
    }

    private void toggleFavorite() {
        long aid = this.detailAid > 0 ? this.detailAid : this.item.aid;
        if (aid <= 0) {
            return;
        }
        if (this.favoriteDrawer != null && this.favoriteDrawer.isShowing()) {
            return;
        }
        Haptics.tap(this);
        this.favoriteDrawer = new FavoriteFolderDrawer(this.context, this, this.favoriteFolders);
        this.favoriteDrawer.show();
    }

    private void animateLike(boolean on) {
        ActionMotion.like(this.likeIcon, this.likeValue);
    }

    private void animateFavorite() {
        ActionMotion.favorite(this.favIcon, this.favValue, this.favOn);
    }

    private void playCoinAnimation() {
        ActionMotion.coin(this.coinValue);
    }

    @Override // com.biibiagent.app.FavoriteFolderDrawer.Host
    public void loadFolders(final FavoriteFolderDrawer.LoadCallback done) {
        final long aid = this.detailAid > 0 ? this.detailAid : this.item.aid;
        this.pool.execute(new Runnable() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda36
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$loadFolders$34(aid, done);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$loadFolders$34(long aid, final FavoriteFolderDrawer.LoadCallback done) {
        final JSONObject value = this.extras.favoriteFolders(aid);
        this.main.post(new Runnable() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda0
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$loadFolders$33(done, value);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$loadFolders$33(FavoriteFolderDrawer.LoadCallback done, JSONObject value) {
        if (this.destroyed) {
            done.done(null, "页面已关闭");
            return;
        }
        if (value == null || !value.optBoolean("ok", false)) {
            done.done(null, value != null ? value.optString("error", "收藏夹加载失败") : "收藏夹加载失败");
            return;
        }
        List<FavoriteFolder> list = parseFolders(value.optJSONArray("folders"));
        boolean wasFaved = this.favOn;
        this.favoriteFolders.clear();
        this.favoriteFolders.addAll(list);
        this.favOn = anyFaved();
        if (this.favOn != wasFaved) {
            this.favCount = Math.max(0L, this.favCount + ((long) (this.favOn ? 1 : -1)));
        }
        updateActions();
        if (this.favOn != wasFaved) {
            animateFavorite();
        }
        done.done(list, null);
    }

    @Override // com.biibiagent.app.FavoriteFolderDrawer.Host
    public void toggleFolder(final FavoriteFolder folder, final boolean on, final FavoriteFolderDrawer.ToggleCallback done) {
        final long aid = this.detailAid > 0 ? this.detailAid : this.item.aid;
        if (aid <= 0 || folder == null || folder.id <= 0) {
            done.done(false);
        } else {
            this.pool.execute(new Runnable() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda9
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$toggleFolder$36(aid, folder, on, done);
                }
            });
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$toggleFolder$36(long aid, final FavoriteFolder folder, final boolean on, final FavoriteFolderDrawer.ToggleCallback done) {
        final JSONObject value = this.extras.favorite(aid, folder.id, on);
        this.main.post(new Runnable() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda1
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$toggleFolder$35(done, value, folder, on);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$toggleFolder$35(FavoriteFolderDrawer.ToggleCallback done, JSONObject value, FavoriteFolder folder, boolean on) {
        if (this.destroyed) {
            done.done(false);
            return;
        }
        if (value == null || !value.optBoolean("ok", false)) {
            done.done(false);
            return;
        }
        folder.faved = on;
        ensureFolder(folder);
        long changedAid = this.detailAid > 0 ? this.detailAid : (this.item == null ? 0L : this.item.aid);
        if (this.context instanceof MainActivity) {
            ((MainActivity) this.context).onFavoriteStateChanged(changedAid, folder.id, on);
        }
        boolean wasFaved = this.favOn;
        this.favOn = anyFaved();
        if (this.favOn != wasFaved) {
            this.favCount = Math.max(0L, this.favCount + ((long) (this.favOn ? 1 : -1)));
        }
        updateActions();
        if (this.favOn != wasFaved) {
            animateFavorite();
        }
        done.done(true);
    }

    @Override // com.biibiagent.app.FavoriteFolderDrawer.Host
    public void createFolder(final String name, final FavoriteFolderDrawer.CreateCallback done) {
        this.pool.execute(new Runnable() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda5
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$createFolder$38(name, done);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$createFolder$38(final String name, final FavoriteFolderDrawer.CreateCallback done) {
        final JSONObject value = this.extras.createFavoriteFolder(name);
        this.main.post(new Runnable() {
        final PlayerDetailView f$0 = PlayerDetailView.this; // from class: com.biibiagent.app.PlayerDetailView$$ExternalSyntheticLambda6
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$createFolder$37(done, value, name);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$createFolder$37(FavoriteFolderDrawer.CreateCallback done, JSONObject value, String name) {
        if (this.destroyed) {
            done.done(null, "页面已关闭");
            return;
        }
        if (value == null || !value.optBoolean("ok", false)) {
            done.done(null, value != null ? value.optString("error", "新建收藏夹失败") : "新建收藏夹失败");
            return;
        }
        FavoriteFolder folder = new FavoriteFolder();
        folder.id = value.optLong("id", 0L);
        folder.title = value.optString("title", name);
        folder.count = value.optInt("count", 0);
        folder.faved = false;
        done.done(folder, null);
    }

    private List<FavoriteFolder> parseFolders(JSONArray rows) {
        ArrayList<FavoriteFolder> result = new ArrayList<>();
        if (rows == null) {
            return result;
        }
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row != null) {
                FavoriteFolder folder = new FavoriteFolder();
                folder.id = row.optLong("id", 0L);
                folder.title = row.optString("title", "收藏夹");
                folder.count = row.optInt("count", 0);
                folder.faved = row.optBoolean("faved", false);
                if (folder.id > 0) {
                    result.add(folder);
                }
            }
        }
        return result;
    }

    private boolean anyFaved() {
        for (FavoriteFolder folder : this.favoriteFolders) {
            if (folder.faved) {
                return true;
            }
        }
        return false;
    }

    private void ensureFolder(FavoriteFolder folder) {
        for (FavoriteFolder existing : this.favoriteFolders) {
            if (existing.id == folder.id) {
                return;
            }
        }
        this.favoriteFolders.add(folder);
    }

    private void share() {
        if (this.destroyed) {
            return;
        }
        ActionMotion.share(this.shareIcon);
        String bvid = this.detailBvid.isEmpty() ? this.item.bvid : this.detailBvid;
        long aid = this.detailAid > 0 ? this.detailAid : this.item.aid;
        if (bvid.isEmpty() && aid <= 0) {
            return;
        }
        String title = this.item.title == null ? "" : this.item.title.trim();
        String link = (bvid.isEmpty() ? new StringBuilder().append("https://www.bilibili.com/video/av").append(aid) : new StringBuilder().append("https://www.bilibili.com/video/").append(bvid)).toString();
        String fallback = title.isEmpty() ? link : "《" + title + "》 " + link;
        String cached = this.api.cachedShareContent(aid, title);
        String text = (cached == null || cached.trim().isEmpty()) ? fallback : cached.trim();
        ShareLink.noteOwnShareCopy(text);
        if (ShareLink.copyShareText(this.context, "video", text)) {
            Haptics.tap(this);
        }
        if (this.shareLabel != null) {
            this.shareLabel.setText("已复制");
            this.main.removeCallbacks(this.shareResetRunnable);
            this.main.postDelayed(this.shareResetRunnable, 1200L);
        }
        if (cached == null || cached.trim().isEmpty()) {
            this.api.prefetchShareContent(aid, title);
        }
    }

    @Override // com.biibiagent.app.FollowStore.Listener
    public void onFollowChanged(long mid, boolean followed) {
        this.ownerDeck.setFollowState(mid, followed);
    }

    void destroy() {
        this.destroyed = true;
        FollowStore.removeListener(this);
        this.descSkeleton.stop();
        this.latestSkeleton.stop();
        this.popularSkeleton.stop();
        this.ownerDeck.destroy();
        if (this.favoriteDrawer != null) {
            this.favoriteDrawer.dismiss();
            this.favoriteDrawer = null;
        }
        this.pool.shutdownNow();
        this.main.removeCallbacksAndMessages(null);
    }
}
