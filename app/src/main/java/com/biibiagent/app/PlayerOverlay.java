package com.biibiagent.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Path;
import android.graphics.RenderEffect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.TransitionDrawable;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import androidx.media3.common.C;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.upstream.CmcdConfiguration;
import androidx.media3.ui.DefaultTimeBar;
import com.bumptech.glide.Glide;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.LongConsumer;
import org.json.JSONArray;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class PlayerOverlay extends FrameLayout {
    private static final float EDGE_LANE_DP = 64.0f;
    static final String PREF_GUIDE_EDGE = "player_guide_edge_v1";
    static final String PREF_GUIDE_FULLSCREEN = "player_guide_full_v1";
    static final String PREF_GUIDE_AR = "player_guide_ar_v1";
    static final String PREF_GUIDE_LANDSCAPE = "player_guide_landscape_v1";
    static final String PREF_AR_HINT_SHOWN = "player_ar_hint_shown_v1";
    private static final int TUTORIAL_MODE_HALF = 0;
    private static final int TUTORIAL_MODE_FULL = 1;
    private static final int TUTORIAL_MODE_LANDSCAPE = 2;
    private static final float TUTORIAL_LAYER_ELEVATION_DP = 80.0f;
    private static final boolean SHOW_DANMAKU_LOG = false;
    private static final int TAB_COMMENTS = 1;
    private static final int TAB_DETAIL = 0;
    private static final int TAB_EPISODES = 2;
    private static final int TAB_RELATED = 3;
    private static final int TAB_COUNT = 4;
    private static final String TAG = "BiiBiiAgentPlayer";
    private final BiliApi api;
    private final List<Integer> availableQualities;
    private final LinearLayout bottomPanel;
    private int cidResolveAttempts;
    private boolean cidResolveInFlight;
    private boolean cidResolveScheduled;
    private boolean closing;
    private CommentsPanelView commentsView;
    private boolean connecting;
    private final FrameLayout contentHost;
    private int contentScrollPosition;
    private boolean contentSwipePending;
    private long contentSwipeStartAt;
    private float contentSwipeStartX;
    private float contentSwipeStartY;
    private boolean controlsVisible;
    private final LinearLayout quickBar;
    private final ImageButton quickSideLyingButton;
    private final TextView quickSideLyingLabel;
    private final ImageButton fullscreenButton;
    private final ImageButton sideLyingToggle;
    private PlayerVisualGuideView activeGuide;
    private PlayerFullscreenCoachView activeCoach;
    private boolean tutorialPaused;
    private boolean tutorialWasPlaying;
    private final Runnable guideCheckRunnable = new Runnable() {
        @Override
        public void run() {
            syncTutorialForState();
        }
    };
    private boolean quickBarVisible;
    private final CookieStore cookies;
    private final ImageView coverBackdrop;
    private long currentPageCid;
    private final DanmakuView danmaku;
    private final TextView danmakuError;
    private final Runnable danmakuErrorHide = new Runnable() {
        @Override // java.lang.Runnable
        public void run() {
            PlayerOverlay.this.danmakuError.setVisibility(8);
        }
    };
    private boolean danmakuLogHidden;
    private final List<String> danmakuLogLines;
    private final LinearLayout danmakuLogPanel;
    private long danmakuLogStartedAt;
    private final TextView danmakuLogText;
    private boolean danmakuOn;
    private boolean destroyed;
    private PlayerDetailView detailView;
    private final View dim;
    private float dismissDirection;
    private boolean dismissFromPull;
    private int dockAccumulator;
    private final FrostedBackdropView dockBlur;
    private boolean dockHidden;
    private long dockLastChange;
    private boolean dragging;
    private long durationMs;
    private int edgeCloseStartHeight;
    private int edgeCloseStartTop;
    private boolean edgeClosing;
    private float edgeStartX;
    private final VideoEngine engine;
    private EpisodesView episodesView;
    private boolean errorMode;
    private final BiliExtras extras;
    private AgentEngine agentEngine;
    private boolean fastClose;
    private boolean firstFrameRendered;
    private boolean forcePlayRefresh;
    private float gestureOffset;
    private final GridProgressView grid;
    private boolean handedBack;
    private final boolean handedOff;
    private final Runnable hideControlsRunnable;
    private boolean immersiveEdgeClose;
    private long initialStartMs;
    private final VideoItem item;
    private boolean landscapeControlLocked;
    private float landscapeControlStart;
    private int landscapeControlType;
    private boolean landscapeReturnDrag;
    private boolean landscapeStage;
    private final TextView landscapeValue;
    private final Runnable landscapeValueHider;
    private int landscapeVolumeStart;
    private float landscapeVolumeStartFraction;
    private float landscapeVolumeTarget;
    private boolean landscapeVolumeChanged;
    private long lastEpisodesRefreshAt;
    private long lastHistoryReportAt;
    private boolean lastPlaybackPlaying;
    private long lastRenderedProgress;
    private long lastProgressRenderAtMs;
    private long lastSaveAt;
    private long lastScrubSeekAt;
    private String lastAdSkipKey = "";
    private long lastAdSkipAtMs = 0L;
    private boolean restoreDrawerOnClose;
    private String adSegmentsBvid = "";
    private long adSegmentsCheckedAtMs = 0L;
    private final List<long[]> adSegments = new ArrayList<>();
    private long lastTapAt;
    private long layoutChangedAt;
    private int layoutGeneration;
    private boolean pipMode;
    private int loadToken;
    private boolean mediaRequested;
    private final TextView loadingDetail;
    private final ImageView loadingError;
    private final LinearLayout loadingPill;
    private final ProgressBar loadingSpinner;
    private final TextView loadingText;
    private boolean loadingVisible;
    private final Runnable longPressRunnable;
    private boolean longPressed;
    private boolean loopOn;
    private final Handler main;
    private boolean missingCidReported;
    private boolean multiTouchGesture;
    private final int navInset;
    private int networkRetry;
    private final Runnable onClose;
    private Consumer<VideoItem> onOpenVideo;
    private final LongConsumer onProfile;
    private final long openedAt;
    private ValueAnimator openingAnimator;
    private boolean openingStarted;
    private boolean openingTransition;
    private int pagesToken;
    private final FrostedBackdropView panelBlur;
    private int panelTopPx;
    private final FrostedGlyphView playButton;
    private final ExecutorService playbackPool;
    private int playbackRetry;
    private float playbackSpeed;
    private final ExecutorService pool;
    private boolean portraitFullscreen;
    private boolean portraitFullscreenEdgeReturnDrag;
    private boolean portraitFullscreenReturnDrag;
    private boolean portraitStageAnimating;
    private ValueAnimator portraitStageAnimator;
    private float portraitStageFraction;
    private float portraitStageTarget;
    private Runnable backdropResumeRunnable;
    private final ImageView poster;
    private boolean profilePaused;
    private boolean profileWasPlaying;
    private boolean progressSaved;
    private final Choreographer.FrameCallback progressTicker;
    private boolean progressTicking;
    private float pullProgress;
    private boolean pulling;
    private int qualityQn;
    private RelatedView relatedView;
    private boolean returningToFeed;
    private float scrubRatio;
    private float scrubStartRatio;
    private boolean scrubbing;
    private final TextView seekBubble;
    private final TextView speedHint;
    private int selectedTab;
    private boolean sidePullLandscape;
    private float sidePullProgress;
    private boolean singleTapPending;
    private final Runnable singleTapRunnable;
    private final View sourceView;
    private boolean started;
    private final int statusInset;
    private final LinearLayout[] tabButtons;
    private final ImageView[] tabIcons;
    private final int[] tabTextColor = new int[TAB_COUNT];
    private final ValueAnimator[] tabColorAnimators = new ValueAnimator[TAB_COUNT];
    private final FrameLayout tabDock;
    private LinearLayout tabDockRow;
    private View tabPill;
    private GradientDrawable tabPillDrawable;
    private int tabPillIndex = -1;
    private final TextView[] tabLabels;
    private long tabLockUntil;
    private ValueAnimator tabSwitchAnimator;
    private long touchStartAt;
    private float touchStartX;
    private float touchStartY;
    private ChatDrawerOverlay chatDrawer;
    private boolean sharedDrawer;
    private ArCircleOverlayView arOverlay;
    private TextView arHint;
    private boolean arGestureActive;
    private boolean arDispatchActive;
    private boolean arSwallowUntilUp;
    private boolean arPausedWasPlaying;
    private long arStartPositionMs;
    private Bitmap arStartFrame;
    private boolean askDrawerActive;
    private boolean arSubmitted;
    private boolean arAskHalfScreenPending;
    private long arCaptureToken;
    private boolean arHintShown;
    private final Runnable arHintHideRunnable = new Runnable() {
        @Override
        public void run() {
            if (PlayerOverlay.this.arHint != null) PlayerOverlay.this.arHint.setVisibility(8);
        }
    };
    private TextView adSkipNotice;
    private final Runnable adSkipNoticeHideRunnable = new Runnable() {
        @Override
        public void run() {
            if (PlayerOverlay.this.adSkipNotice != null) PlayerOverlay.this.adSkipNotice.setVisibility(8);
        }
    };
    private final ExecutorService arPool = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable task) {
            Thread t = new Thread(task, "biibiagent-ar-capture");
            t.setDaemon(true);
            return t;
        }
    });
    private float videoAspect;
    private final LiveVideoBackdropView videoBackdrop;
    private int videoBottomPx;
    private boolean videoGestureTracked;
    private final List<VideoPage> videoPages;
    private final FrameLayout videoStage;
    private int warmTabsTries;
    private boolean wasPlayingBeforeScrub;
    private final ProgressWheelView wheel;

    static /* synthetic */ Thread lambda$new$0(Runnable r) {
        Thread thread = new Thread(r, "biibiagent-playback-open");
        thread.setDaemon(true);
        return thread;
    }

    PlayerOverlay(Context context, BiliApi api, CookieStore cookies, final VideoItem item, View sourceView, ImmersiveFeedView.Handoff handoff, Runnable onClose, LongConsumer onProfile) {
        super(context);
        boolean bl;
        boolean handoffMedia;
        boolean z;
        this.returningToFeed = false;
        this.handedBack = false;
        this.openingTransition = false;
        this.openingStarted = false;
        this.multiTouchGesture = false;
        this.cidResolveScheduled = false;
        this.cidResolveInFlight = false;
        this.cidResolveAttempts = 0;
        this.missingCidReported = false;
        this.danmakuLogLines = new ArrayList();
        this.danmakuLogStartedAt = 0L;
        this.danmakuLogHidden = false;
        this.tabButtons = new LinearLayout[TAB_COUNT];
        this.tabIcons = new ImageView[TAB_COUNT];
        this.tabLabels = new TextView[TAB_COUNT];
        this.progressTicking = false;
        this.lastRenderedProgress = -1L;
        this.progressTicker = new Choreographer.FrameCallback() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay.1
            @Override // android.view.Choreographer.FrameCallback
            public void doFrame(long frameTimeNanos) {
                if (!PlayerOverlay.this.progressTicking) {
                    return;
                }
                long nowMs = frameTimeNanos / 1000000L;
                if (nowMs - PlayerOverlay.this.lastProgressRenderAtMs >= 33L) {
                    PlayerOverlay.this.lastProgressRenderAtMs = nowMs;
                    PlayerOverlay.this.renderPlaybackProgress();
                }
                Choreographer.getInstance().postFrameCallback(this);
            }
        };
        this.pool = Executors.newSingleThreadExecutor();
        this.playbackPool = Executors.newSingleThreadExecutor(new ThreadFactory() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda24
            @Override // java.util.concurrent.ThreadFactory
            public final Thread newThread(Runnable runnable) {
                return PlayerOverlay.lambda$new$0(runnable);
            }
        });
        this.main = new Handler(Looper.getMainLooper());
        this.openedAt = System.currentTimeMillis();
        this.videoPages = new ArrayList();
        this.currentPageCid = 0L;
        this.pagesToken = 0;
        this.warmTabsTries = 0;
        this.selectedTab = TAB_COMMENTS;
        this.tabLockUntil = 0L;
        this.dockHidden = false;
        this.dockAccumulator = 0;
        this.dockLastChange = 0L;
        this.contentScrollPosition = 0;
        this.availableQualities = new ArrayList();
        this.loadToken = 0;
        this.networkRetry = 0;
        this.playbackRetry = 0;
        this.forcePlayRefresh = false;
        this.initialStartMs = 0L;
        this.durationMs = 0L;
        this.lastSaveAt = 0L;
        this.lastHistoryReportAt = 0L;
        this.lastEpisodesRefreshAt = 0L;
        this.lastScrubSeekAt = 0L;
        this.touchStartAt = 0L;
        this.touchStartX = 0.0f;
        this.touchStartY = 0.0f;
        this.scrubStartRatio = 0.0f;
        this.scrubRatio = 0.0f;
        this.started = false;
        this.destroyed = false;
        this.closing = false;
        this.fastClose = false;
        this.dismissFromPull = false;
        this.dismissDirection = 1.0f;
        this.connecting = true;
        this.mediaRequested = false;
        this.firstFrameRendered = false;
        this.loadingVisible = false;
        this.errorMode = false;
        this.scrubbing = false;
        this.wasPlayingBeforeScrub = false;
        this.dragging = false;
        this.pulling = false;
        this.longPressed = false;
        this.pullProgress = 0.0f;
        this.gestureOffset = 0.0f;
        this.controlsVisible = true;
        this.quickBarVisible = false;
        this.danmakuOn = true;
        this.loopOn = false;
        this.profilePaused = false;
        this.profileWasPlaying = false;
        this.tutorialPaused = false;
        this.tutorialWasPlaying = false;
        this.progressSaved = false;
        this.lastPlaybackPlaying = false;
        this.singleTapPending = false;
        this.edgeClosing = false;
        this.immersiveEdgeClose = false;
        this.edgeCloseStartTop = 0;
        this.edgeCloseStartHeight = 0;
        this.edgeStartX = 0.0f;
        this.landscapeStage = false;
        this.portraitFullscreen = false;
        this.portraitStageFraction = 0.0f;
        this.portraitStageTarget = 0.0f;
        this.videoAspect = 1.7777778f;
        this.sidePullLandscape = false;
        this.sidePullProgress = 0.0f;
        this.landscapeReturnDrag = false;
        this.portraitFullscreenReturnDrag = false;
        this.portraitFullscreenEdgeReturnDrag = false;
        this.portraitStageAnimating = false;
        this.contentSwipePending = false;
        this.contentSwipeStartX = 0.0f;
        this.contentSwipeStartY = 0.0f;
        this.contentSwipeStartAt = 0L;
        this.landscapeControlType = 0;
        this.landscapeControlStart = 0.5f;
        this.landscapeVolumeStart = 0;
        this.landscapeVolumeStartFraction = 0.0f;
        this.landscapeVolumeTarget = 0.0f;
        this.landscapeVolumeChanged = false;
        this.landscapeControlLocked = false;
        this.lastTapAt = 0L;
        this.playbackSpeed = 1.0f;
        this.videoBottomPx = 0;
        this.panelTopPx = 0;
        this.videoGestureTracked = false;
        this.api = api;
        this.cookies = cookies;
        this.extras = new BiliExtras(cookies, api);
        this.item = item;
        this.agentEngine = AgentEngine.get(context, cookies, api, this.extras);
        if (item != null && item.bvid != null && !item.bvid.trim().isEmpty()) {
            this.agentEngine.sidebar().focusVideoConversation(item.bvid.trim(), item.title);
        }
        this.currentPageCid = item.cid;
        this.sourceView = sourceView;
        this.onClose = onClose;
        this.onProfile = onProfile;
        setBackgroundColor(ViewCompat.MEASURED_STATE_MASK);
        setClipChildren(true);
        FollowStore.init(context);
        WatchStore.init(context);
        this.statusInset = statusBarHeight(context);
        this.navInset = navBarHeight(context);
        if (handoff == null || handoff.engine == null) {
            bl = false;
        } else {
            bl = true;
        }
        if (bl && handoff.bvid != null && !handoff.bvid.isEmpty()
                && item.bvid != null && !item.bvid.equals(handoff.bvid)) {
            Log.w("BiiBiiAgentStart", "reject mismatched handoff want=" + item.bvid + " got=" + handoff.bvid);
            try {
                handoff.engine.release();
            } catch (Throwable ignored) {
            }
            bl = false;
        }
        this.handedOff = bl;
        if (bl && handoff.cid > 0) {
            item.cid = handoff.cid;
        }
        this.engine = bl ? handoff.engine : VideoEngine.acquire(context, cookies);
        float engineAspect = this.engine.videoAspect();
        if (engineAspect > 0.15f && engineAspect < 8.0f) {
            this.videoAspect = engineAspect;
        }
        if (!this.handedOff || this.engine.player().getCurrentMediaItem() == null || this.engine.player().getPlayerError() != null) {
            handoffMedia = false;
        } else {
            handoffMedia = true;
        }
        if (!this.handedOff || !this.engine.hasRenderedFirstFrame()) {
            z = false;
        } else {
            z = true;
        }
        this.firstFrameRendered = z;
        boolean handoffReady = handoffMedia;
        int n = (!this.handedOff || handoff.quality <= 0) ? NativeTheme.quality(context) : NativeTheme.clampQuality(handoff.quality);
        this.qualityQn = n;
        if (this.handedOff && handoff.availableQn != null) {
            for (int qn : handoff.availableQn) {
                if (qn > 0 && qn <= 116 && !this.availableQualities.contains(Integer.valueOf(qn))) {
                    this.availableQualities.add(Integer.valueOf(qn));
                }
            }
        }
        this.initialStartMs = initialStart(context, item);
        if (this.handedOff && handoff.positionMs > 0) {
            this.initialStartMs = Math.max(this.initialStartMs, handoff.positionMs);
        }
        this.coverBackdrop = new ImageView(context);
        this.coverBackdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        this.coverBackdrop.setBackgroundColor(ViewCompat.MEASURED_STATE_MASK);
        if (Build.VERSION.SDK_INT >= 31) {
            this.coverBackdrop.setRenderEffect(RenderEffect.createBlurEffect(NativeTheme.dp(context, EDGE_LANE_DP), NativeTheme.dp(context, EDGE_LANE_DP), Shader.TileMode.CLAMP));
        }
        Glide.with(this).load(item.pic).centerCrop().into(this.coverBackdrop);
        addView(this.coverBackdrop, new FrameLayout.LayoutParams(-1, -1));
        this.videoBackdrop = new LiveVideoBackdropView(context);
        this.videoBackdrop.setOpaqueFallback(false);
        this.videoBackdrop.setSourceView(this.engine.videoSurface());
        addView(this.videoBackdrop, new FrameLayout.LayoutParams(-1, -1));
        this.videoStage = new FrameLayout(context);
        this.videoStage.setBackgroundColor(0);
        this.videoStage.setClipChildren(true);
        addView(this.videoStage, new FrameLayout.LayoutParams(-1, 0));
        this.poster = new ImageView(context);
        this.poster.setScaleType(ImageView.ScaleType.FIT_CENTER);
        this.poster.setBackgroundColor(0);
        Glide.with(this).load(item.pic).fitCenter().into(this.poster);
        this.engine.view().setClickable(false);
        this.engine.view().setFocusable(false);
        View engineView = this.engine.view();
        if (engineView.getParent() instanceof ViewGroup) {
            ((ViewGroup) engineView.getParent()).removeView(engineView);
        }
        this.videoStage.addView(engineView, new FrameLayout.LayoutParams(-1, -1));
        this.videoStage.addView(this.poster, new FrameLayout.LayoutParams(-1, -1));
        if (this.handedOff) {
            this.engine.adoptAsPlayer();
            this.engine.play();
            if (handoffReady) {
                if (this.firstFrameRendered) {
                    this.poster.setVisibility(8);
                }
                this.engine.view().setAlpha(1.0f);
                this.engine.view().setVisibility(0);
            }
        }
        this.danmaku = new DanmakuView(context, api, this.extras);
        this.videoStage.addView(this.danmaku, new FrameLayout.LayoutParams(-1, -1));
        this.dim = new View(context);
        this.dim.setBackgroundColor(436207616);
        this.dim.setClickable(false);
        this.dim.setAlpha(0.0f);
        this.videoStage.addView(this.dim, new FrameLayout.LayoutParams(-1, -1));
        this.playButton = new FrostedGlyphView(context);
        this.playButton.setFrameSource(this.videoBackdrop);
        this.playButton.setContentDescription("播放/暂停");
        this.playButton.setOnClickListener(new View.OnClickListener() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda35
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$new$1(view);
            }
        });
        FrameLayout.LayoutParams playParams = new FrameLayout.LayoutParams(NativeTheme.dp(context, 78.0f), NativeTheme.dp(context, 78.0f));
        playParams.gravity = 17;
        this.videoStage.addView(this.playButton, playParams);
        this.loadingPill = new LinearLayout(context);
        this.loadingPill.setOrientation(1);
        this.loadingPill.setGravity(17);
        this.loadingPill.setPadding(NativeTheme.dp(context, 8.0f), NativeTheme.dp(context, 6.0f), NativeTheme.dp(context, 8.0f), NativeTheme.dp(context, 6.0f));
        this.loadingPill.setBackground(null);
        this.loadingPill.setElevation(0.0f);
        FrameLayout.LayoutParams loadingParams = new FrameLayout.LayoutParams(-2, -2);
        loadingParams.gravity = 17;
        loadingParams.topMargin = 0;
        this.videoStage.addView(this.loadingPill, loadingParams);
        LinearLayout loadingRow = new LinearLayout(context);
        loadingRow.setOrientation(0);
        loadingRow.setGravity(16);
        this.loadingPill.addView(loadingRow, new LinearLayout.LayoutParams(-2, -2));
        this.loadingSpinner = new ProgressBar(context, null, android.R.attr.progressBarStyleSmall);
        this.loadingSpinner.setIndeterminateTintList(ColorStateList.valueOf(-1));
        loadingRow.addView(this.loadingSpinner, new LinearLayout.LayoutParams(NativeTheme.dp(context, 18.0f), NativeTheme.dp(context, 18.0f)));
        this.loadingError = new ImageView(context);
        this.loadingError.setImageResource(android.R.drawable.ic_dialog_alert);
        this.loadingError.setColorFilter(-9762);
        this.loadingError.setVisibility(8);
        LinearLayout.LayoutParams errorIconParams = new LinearLayout.LayoutParams(NativeTheme.dp(context, 16.0f), NativeTheme.dp(context, 16.0f));
        errorIconParams.rightMargin = NativeTheme.dp(context, 2.0f);
        loadingRow.addView(this.loadingError, errorIconParams);
        this.loadingText = new TextView(context);
        this.loadingText.setText("1/5 获取播放地址");
        this.loadingText.setTextColor(-1);
        this.loadingText.setTextSize(2, 12.0f);
        this.loadingText.setTypeface(NativeTheme.boldTypeface());
        this.loadingText.setGravity(17);
        this.loadingText.setMaxWidth(NativeTheme.dp(context, 260.0f));
        this.loadingText.setShadowLayer(NativeTheme.dp(context, 4.0f), 0.0f, 1.0f, -1073741824);
        LinearLayout.LayoutParams loadingTextParams = new LinearLayout.LayoutParams(-2, -2);
        loadingTextParams.leftMargin = NativeTheme.dp(context, 8.0f);
        loadingRow.addView(this.loadingText, loadingTextParams);
        this.loadingDetail = new TextView(context);
        this.loadingDetail.setTextColor(-855638017);
        this.loadingDetail.setTextSize(2, 10.5f);
        this.loadingDetail.setTypeface(NativeTheme.bodyTypeface());
        this.loadingDetail.setGravity(17);
        this.loadingDetail.setMaxLines(2);
        this.loadingDetail.setMaxWidth(NativeTheme.dp(context, 340.0f));
        this.loadingDetail.setShadowLayer(NativeTheme.dp(context, 4.0f), 0.0f, 1.0f, -1073741824);
        LinearLayout.LayoutParams loadingDetailParams = new LinearLayout.LayoutParams(-2, -2);
        loadingDetailParams.topMargin = NativeTheme.dp(context, 3.0f);
        this.loadingPill.addView(this.loadingDetail, loadingDetailParams);
        this.loadingDetail.setVisibility(8);
        this.landscapeValue = new TextView(context);
        this.landscapeValue.setText("100");
        this.landscapeValue.setTextColor(-1);
        this.landscapeValue.setTextSize(2, 28.0f);
        this.landscapeValue.setTypeface(NativeTheme.numberTypeface());
        this.landscapeValue.setGravity(17);
        this.landscapeValue.setIncludeFontPadding(false);
        this.landscapeValue.setPadding(NativeTheme.dp(context, 14.0f), NativeTheme.dp(context, 6.0f), NativeTheme.dp(context, 14.0f), NativeTheme.dp(context, 6.0f));
        this.landscapeValue.setMinWidth(NativeTheme.dp(context, 68.0f));
        this.landscapeValue.setBackground(NativeTheme.rounded(-871296751, NativeTheme.dp(context, 10.0f)));
        this.landscapeValue.setAlpha(0.0f);
        this.landscapeValue.setVisibility(8);
        FrameLayout.LayoutParams landscapeValueParams = new FrameLayout.LayoutParams(-2, -2);
        landscapeValueParams.gravity = 49;
        landscapeValueParams.topMargin = NativeTheme.dp(context, 42.0f);
        this.videoStage.addView(this.landscapeValue, landscapeValueParams);
        this.landscapeValueHider = new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda36
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$new$3();
            }
        };
        showLoading("1/5 获取播放地址");
        this.playButton.setAlpha(0.0f);
        this.playButton.setClickable(false);
        this.danmakuError = new TextView(context);
        this.danmakuError.setText("弹幕连接失败\n轻点重试");
        this.danmakuError.setTextColor(NativeTheme.foreground(context));
        this.danmakuError.setTextSize(2, 11.0f);
        this.danmakuError.setTypeface(NativeTheme.bodyTypeface());
        this.danmakuError.setGravity(17);
        this.danmakuError.setPadding(NativeTheme.dp(context, 14.0f), NativeTheme.dp(context, 10.0f), NativeTheme.dp(context, 14.0f), NativeTheme.dp(context, 10.0f));
        this.danmakuError.setBackground(NativeTheme.glassPanel(context, NativeTheme.dp(context, 8.0f)));
        this.danmakuError.setVisibility(8);
        this.danmakuError.setOnClickListener(new View.OnClickListener() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda37
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$new$4(view);
            }
        });
        FrameLayout.LayoutParams danmakuErrorParams = new FrameLayout.LayoutParams(-2, -2);
        danmakuErrorParams.gravity = 49;
        danmakuErrorParams.topMargin = NativeTheme.dp(context, 112.0f);
        this.videoStage.addView(this.danmakuError, danmakuErrorParams);
        this.danmaku.setOnError(new DanmakuView.ErrorListener() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda38
            @Override // com.biibiagent.app.DanmakuView.ErrorListener
            public final void onError(String str) {
                this.f$0.lambda$new$5(str);
            }
        });
        this.danmaku.setOnRecover(new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda39
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$new$6();
            }
        });
        this.danmaku.setOnEmpty(new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda40
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$new$7();
            }
        });
        this.danmaku.setOnTrace(new DanmakuView.TraceListener() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda41
            @Override // com.biibiagent.app.DanmakuView.TraceListener
            public final void onTrace(String str) {
                this.f$0.appendDanmakuLog(str);
            }
        });
        this.contentHost = new FrameLayout(context);
        this.contentHost.setBackgroundColor(NativeTheme.surface(context));
        ViewGroup.LayoutParams contentParams = new FrameLayout.LayoutParams(-1, -1);
        addView(this.contentHost, contentParams);
        this.tabDock = new FrameLayout(context);
        this.tabDock.setMinimumHeight(NativeTheme.dp(context, 68.0f));
        this.tabDock.setBackground(null);
        this.tabDock.setElevation(0.0f);
        this.tabDock.setClipChildren(true);
        // The button row lives inside the drawer's peek sheet, whose single
        // frosted backdrop (same radius/tint as the old dock glass) now paints the
        // whole surface. No second blur layer is added here so the grip, the tab
        // strip and the bottom buttons read as one continuous frosted control.
        this.dockBlur = new FrostedBackdropView(context);
        this.dockBlur.setClickable(false);
        this.dockBlur.setBlurRadiusDp(NativeTheme.DRAWER_BLUR_DP);
        this.dockBlur.setGpuBlurEnabled(false);
        this.dockBlur.setTint(NativeTheme.dockGlassTint(context));
        LinearLayout dockRow = new LinearLayout(context);
        this.tabDockRow = dockRow;
        dockRow.setOrientation(0);
        dockRow.setGravity(Gravity.CENTER);
        dockRow.setPadding(NativeTheme.dp(context, 6.0f), NativeTheme.dp(context, 2.0f),
            NativeTheme.dp(context, 6.0f), NativeTheme.dp(context, 4.0f));
        this.tabPill = new View(context);
        this.tabPillDrawable = NativeTheme.rounded(NativeTheme.tabPill(context), NativeTheme.dp(context, 10.0f));
        this.tabPill.setBackground(this.tabPillDrawable);
        this.tabDock.addView(this.tabPill, new FrameLayout.LayoutParams(0, 0, Gravity.TOP | Gravity.START));
        dockRow.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if ((right - left) != (oldRight - oldLeft) || (bottom - top) != (oldBottom - oldTop)) {
                    positionTabPill(false);
                }
            }
        });
        String[] tabTitles = {"详情", "评论", "分集", "推荐"};
        int[] tabIconRes = {R.drawable.ic_player_tab_detail, R.drawable.ic_player_tab_comments,
            R.drawable.ic_player_tab_episodes, R.drawable.ic_player_tab_related};
        int gap = NativeTheme.dp(context, 3.0f);
        Typeface tabTypeface = NativeTheme.titleTypeface();
        for (int i = 0; i < TAB_COUNT; i += 1) {
            final int index = i;
            LinearLayout button = new LinearLayout(context);
            button.setOrientation(LinearLayout.VERTICAL);
            button.setGravity(Gravity.CENTER);
            button.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                           int oldLeft, int oldTop, int oldRight, int oldBottom) {
                    if ((right - left) != (oldRight - oldLeft) || left != oldLeft || top != oldTop || bottom != oldBottom) {
                        positionTabPill(false);
                    }
                }
            });
            button.setPadding(NativeTheme.dp(context, 2.0f), NativeTheme.dp(context, 3.0f),
                NativeTheme.dp(context, 2.0f), NativeTheme.dp(context, 3.0f));
            button.setClickable(true);
            button.setFocusable(true);
            button.setBackground(null);
            button.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    PlayerOverlay.this.lambda$new$8(index, view);
                }
            });
            ImageView icon = new ImageView(context);
            icon.setImageResource(tabIconRes[i]);
            icon.setColorFilter(NativeTheme.tabUnselected(context));
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            button.addView(icon, new LinearLayout.LayoutParams(NativeTheme.dp(context, 21.0f), NativeTheme.dp(context, 21.0f)));
            TextView label = new TextView(context);
            label.setText(tabTitles[i]);
            label.setTextSize(2, 12.8f);
            label.setTypeface(tabTypeface);
            label.setIncludeFontPadding(false);
            label.setSingleLine(true);
            label.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(-2, -2);
            labelLp.topMargin = NativeTheme.dp(context, 3.0f);
            button.addView(label, labelLp);
            button.setContentDescription(tabTitles[i]);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, NativeTheme.dp(context, 54.0f), 1.0f);
            params.leftMargin = gap;
            params.rightMargin = gap;
            params.gravity = Gravity.CENTER;
            dockRow.addView(button, params);
            this.tabButtons[i] = button;
            this.tabIcons[i] = icon;
            this.tabLabels[i] = label;
            if (i == TAB_EPISODES) {
                button.setVisibility(8);
            }
        }
        this.tabDock.addView(dockRow, new FrameLayout.LayoutParams(-1, -1));
        this.tabDock.post(new Runnable() {
            @Override
            public void run() {
                positionTabPill(false);
            }
        });
        updateTabStyles();
        this.bottomPanel = new LinearLayout(context);
        this.bottomPanel.setOrientation(1);
        this.bottomPanel.setPadding(NativeTheme.dp(context, 12.0f), NativeTheme.dp(context, 8.0f), NativeTheme.dp(context, 12.0f), NativeTheme.dp(context, 8.0f));
        boolean darkChrome = NativeTheme.isDark(context);
        GradientDrawable panelBg = NativeTheme.rounded(NativeTheme.solidGlassColor(context), NativeTheme.dp(context, 8.0f));
        panelBg.setStroke(Math.max(1, NativeTheme.dp(context, 0.5f)), darkChrome ? 654311423 : 335544320);
        this.bottomPanel.setBackground(panelBg);
        this.bottomPanel.setElevation(NativeTheme.dp(context, 10.0f));
        int panelWidth = Math.round(context.getResources().getDisplayMetrics().widthPixels * 0.9f);
        int panelHeight = NativeTheme.dp(context, 100.0f);
        FrameLayout.LayoutParams blurParams = new FrameLayout.LayoutParams(panelWidth, panelHeight);
        blurParams.gravity = 49;
        this.panelBlur = new FrostedBackdropView(context);
        this.panelBlur.setClickable(false);
        this.panelBlur.setFadeBottom(false);
        this.panelBlur.setSolidColor(NativeTheme.solidGlassColor(context));
        this.panelBlur.setBlurRadiusDp(40.0f);
        View videoSurface = this.engine.videoSurface();
        this.panelBlur.setSource(videoSurface != null ? videoSurface : this.engine.view());
        GradientDrawable blurOutline = NativeTheme.rounded(0, NativeTheme.dp(context, 8.0f));
        this.panelBlur.setBackground(blurOutline);
        this.panelBlur.setClipToOutline(true);
        addView(this.panelBlur, blurParams);
        this.panelBlur.setVisibility(8);
        FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(panelWidth, panelHeight);
        panelParams.gravity = 49;
        addView(this.bottomPanel, panelParams);
        this.quickBar = new LinearLayout(context);
        this.quickBar.setOrientation(0);
        this.quickBar.setGravity(17);
        this.quickBar.setPadding(NativeTheme.dp(context, 6.0f), 0, NativeTheme.dp(context, 6.0f), 0);
        GradientDrawable quickBg = NativeTheme.rounded(NativeTheme.solidGlassColor(context), NativeTheme.dp(context, 8.0f));
        quickBg.setStroke(Math.max(1, NativeTheme.dp(context, 0.5f)), NativeTheme.hairline(context));
        this.quickBar.setBackground(quickBg);
        this.quickBar.setElevation(NativeTheme.dp(context, 10.0f));
        this.quickBar.setVisibility(8);
        this.quickSideLyingButton = quickIcon(R.drawable.ic_side_lying);
        this.quickSideLyingButton.setOnClickListener(new View.OnClickListener() {
        final PlayerOverlay f$0 = PlayerOverlay.this;
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                Haptics.tap(view);
                boolean next = !SideLyingMode.enabled(getContext());
                SideLyingMode.setEnabled(getContext(), next);
                updateQuickSideLying(next);
                updateSideLyingToggle();
            }
        });
        this.quickSideLyingLabel = addQuickButton(this.quickSideLyingButton, "侧躺", "侧躺模式", true);
        ImageButton progressButton = quickIcon(R.drawable.ic_player_progress);
        progressButton.setOnClickListener(new View.OnClickListener() {
        final PlayerOverlay f$0 = PlayerOverlay.this;
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                Haptics.tap(view);
                showControls();
            }
        });
        addQuickButton(progressButton, "进度", "进度条", true);
        ImageButton danmakuButton = quickIcon(R.drawable.ic_player_danmaku);
        addQuickButton(danmakuButton, "弹幕", "弹幕（暂未开放）", false);
        ImageButton speedButton = quickIcon(R.drawable.ic_clock);
        addQuickButton(speedButton, "倍速", "倍速（暂未开放）", false);
        ImageButton moreButton = quickIcon(R.drawable.ic_player_more);
        addQuickButton(moreButton, "更多", "更多（暂未开放）", false);
        int quickWidth = Math.round(context.getResources().getDisplayMetrics().widthPixels * 0.9f);
        FrameLayout.LayoutParams quickParams = new FrameLayout.LayoutParams(quickWidth, NativeTheme.dp(context, 100.0f));
        quickParams.gravity = 81;
        quickParams.bottomMargin = NativeTheme.dp(context, 18.0f);
        this.videoStage.addView(this.quickBar, quickParams);
        updateQuickSideLying(SideLyingMode.enabled(context));
        this.fullscreenButton = createFullscreenButton();
        FrameLayout.LayoutParams fullscreenParams = new FrameLayout.LayoutParams(NativeTheme.dp(context, 44.0f), NativeTheme.dp(context, 44.0f));
        fullscreenParams.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        fullscreenParams.rightMargin = NativeTheme.dp(context, 10.0f);
        fullscreenParams.bottomMargin = NativeTheme.dp(context, 10.0f);
        this.videoStage.addView(this.fullscreenButton, fullscreenParams);
        this.sideLyingToggle = createSideLyingToggle();
        FrameLayout.LayoutParams sideLyingParams = new FrameLayout.LayoutParams(NativeTheme.dp(context, 44.0f), NativeTheme.dp(context, 44.0f));
        sideLyingParams.gravity = Gravity.BOTTOM | Gravity.LEFT;
        sideLyingParams.leftMargin = NativeTheme.dp(context, 10.0f);
        sideLyingParams.bottomMargin = NativeTheme.dp(context, 10.0f);
        this.videoStage.addView(this.sideLyingToggle, sideLyingParams);
        updateFullscreenButton();
        this.grid = new GridProgressView(context);
        LinearLayout.LayoutParams gridParams = new LinearLayout.LayoutParams(-1, NativeTheme.dp(context, 18.0f));
        gridParams.topMargin = NativeTheme.dp(context, 6.0f);
        this.bottomPanel.addView(this.grid, gridParams);
        this.grid.setOnScrub(new GridProgressView.OnScrub() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda43
            @Override // com.biibiagent.app.GridProgressView.OnScrub
            public final void onScrub(double d, boolean z2) {
                this.f$0.onWheelScrub(d, z2);
            }
        });
        this.wheel = new ProgressWheelView(context);
        LinearLayout.LayoutParams wheelParams = new LinearLayout.LayoutParams(-1, NativeTheme.dp(context, 56.0f));
        wheelParams.topMargin = NativeTheme.dp(context, 14.0f);
        this.bottomPanel.addView(this.wheel, wheelParams);
        this.wheel.setOnScrub(new ProgressWheelView.OnScrub() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda25
            @Override // com.biibiagent.app.ProgressWheelView.OnScrub
            public final void onScrub(double d, boolean z2) {
                this.f$0.onWheelScrub(d, z2);
            }
        });
        this.seekBubble = new TextView(context);
        this.seekBubble.setTextColor(darkChrome ? -1 : -15461356);
        this.seekBubble.setTextSize(2, 9.0f);
        this.seekBubble.setTypeface(NativeTheme.numberTypeface());
        this.seekBubble.setGravity(17);
        this.seekBubble.setMinWidth(NativeTheme.dp(context, 80.0f));
        this.seekBubble.setPadding(NativeTheme.dp(context, 6.0f), 0, NativeTheme.dp(context, 6.0f), 0);
        GradientDrawable bubbleBg = NativeTheme.rounded(darkChrome ? -1728053248 : -1929379841, NativeTheme.dp(context, 5.0f));
        bubbleBg.setStroke(Math.max(1, NativeTheme.dp(context, 0.5f)), darkChrome ? 620756991 : 335544320);
        this.seekBubble.setBackground(bubbleBg);
        this.seekBubble.setElevation(NativeTheme.dp(context, 8.0f));
        this.seekBubble.setVisibility(8);
        FrameLayout.LayoutParams bubbleParams = new FrameLayout.LayoutParams(NativeTheme.dp(context, 80.0f), NativeTheme.dp(context, 21.0f));
        bubbleParams.gravity = 49;
        addView(this.seekBubble, bubbleParams);
        this.speedHint = new TextView(context);
        this.speedHint.setText("2x");
        this.speedHint.setTextColor(-1);
        this.speedHint.setTextSize(2, 26.0f);
        this.speedHint.setTypeface(NativeTheme.numberTypeface());
        this.speedHint.setGravity(17);
        this.speedHint.setPadding(NativeTheme.dp(context, 20.0f), NativeTheme.dp(context, 8.0f), NativeTheme.dp(context, 20.0f), NativeTheme.dp(context, 8.0f));
        this.speedHint.setBackground(NativeTheme.rounded(-1157627904, NativeTheme.dp(context, 14.0f)));
        this.speedHint.setElevation(NativeTheme.dp(context, 8.0f));
        this.speedHint.setAlpha(0.0f);
        this.speedHint.setVisibility(8);
        FrameLayout.LayoutParams speedParams = new FrameLayout.LayoutParams(-2, -2);
        speedParams.gravity = 49;
        speedParams.topMargin = this.statusInset + NativeTheme.dp(context, 56.0f);
        addView(this.speedHint, speedParams);
        this.danmakuLogPanel = new LinearLayout(context);
        this.danmakuLogPanel.setOrientation(1);
        this.danmakuLogPanel.setPadding(NativeTheme.dp(context, 12.0f), NativeTheme.dp(context, 8.0f), NativeTheme.dp(context, 12.0f), NativeTheme.dp(context, 10.0f));
        GradientDrawable logBg = NativeTheme.rounded(-654311424, NativeTheme.dp(context, 10.0f));
        logBg.setStroke(Math.max(1, NativeTheme.dp(context, 0.5f)), DefaultTimeBar.DEFAULT_UNPLAYED_COLOR);
        this.danmakuLogPanel.setBackground(logBg);
        this.danmakuLogPanel.setElevation(NativeTheme.dp(context, 12.0f));
        this.danmakuLogPanel.setVisibility(8);
        LinearLayout logHeader = new LinearLayout(context);
        logHeader.setOrientation(0);
        logHeader.setGravity(16);
        this.danmakuLogPanel.addView(logHeader, new LinearLayout.LayoutParams(-1, -2));
        TextView logTitle = new TextView(context);
        logTitle.setText("弹幕加载进度");
        logTitle.setTextColor(-335544321);
        logTitle.setTextSize(2, 11.0f);
        logTitle.setTypeface(NativeTheme.bodyTypeface());
        logHeader.addView(logTitle, new LinearLayout.LayoutParams(0, -2, 1.0f));
        TextView logClose = new TextView(context);
        logClose.setText("×");
        logClose.setTextColor(-1275068417);
        logClose.setTextSize(2, 16.0f);
        logClose.setGravity(17);
        logClose.setPadding(NativeTheme.dp(context, 6.0f), 0, NativeTheme.dp(context, 6.0f), 0);
        logClose.setOnClickListener(new View.OnClickListener() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda27
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$new$10(view);
            }
        });
        logHeader.addView(logClose, new LinearLayout.LayoutParams(NativeTheme.dp(context, 24.0f), NativeTheme.dp(context, 24.0f)));
        this.danmakuLogText = new TextView(context);
        this.danmakuLogText.setTextColor(-637534209);
        this.danmakuLogText.setTextSize(2, 11.0f);
        this.danmakuLogText.setTypeface(NativeTheme.bodyTypeface());
        this.danmakuLogText.setLineSpacing(NativeTheme.dp(context, 1.0f), 1.0f);
        this.danmakuLogText.setMaxLines(9);
        LinearLayout.LayoutParams logTextParams = new LinearLayout.LayoutParams(-1, -2);
        logTextParams.topMargin = NativeTheme.dp(context, 4.0f);
        this.danmakuLogPanel.addView(this.danmakuLogText, logTextParams);
        FrameLayout.LayoutParams logParams = new FrameLayout.LayoutParams(-1, -2);
        logParams.gravity = 48;
        logParams.leftMargin = NativeTheme.dp(context, 12.0f);
        logParams.rightMargin = NativeTheme.dp(context, 12.0f);
        logParams.topMargin = this.statusInset + NativeTheme.dp(context, 56.0f);
        addView(this.danmakuLogPanel, logParams);
        this.longPressRunnable = new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda28
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$new$11();
            }
        };
        this.singleTapRunnable = new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda29
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$new$12();
            }
        };
        this.hideControlsRunnable = new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda30
            @Override // java.lang.Runnable
            public final void run() {
                if (PlayerOverlay.this.quickBarVisible) {
                    PlayerOverlay.this.hideQuickBar();
                }
                PlayerOverlay.this.hideControls();
            }
        };
        this.engine.setListener(new VideoEngine.Listener() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay.2
            @Override // com.biibiagent.app.VideoEngine.Listener
            public void onProgress(long positionMs, long durationMsValue, boolean playing) {
                if (durationMsValue > 0) {
                    if (PlayerOverlay.this.durationMs != durationMsValue) {
                        PlayerOverlay.this.lastRenderedProgress = -1L;
                    }
                    PlayerOverlay.this.durationMs = durationMsValue;
                }
                PlayerOverlay.this.danmaku.setPlaying(playing, positionMs);
                PlayerOverlay.this.updatePlayState(playing);
                PlayerOverlay.this.maybeSkipAdSegment(positionMs, playing);
                PlayerOverlay.this.updateLoadingState();
                long now = System.currentTimeMillis();
                if (PlayerOverlay.this.selectedTab == TAB_EPISODES && PlayerOverlay.this.episodesView != null && now - PlayerOverlay.this.lastEpisodesRefreshAt >= 1000) {
                    PlayerOverlay.this.lastEpisodesRefreshAt = now;
                    PlayerOverlay.this.episodesView.refreshProgress();
                }
                if (now - PlayerOverlay.this.lastSaveAt > 5000) {
                    PlayerOverlay.this.lastSaveAt = now;
                    WatchStore.save(item.bvid, item.cid, positionMs, durationMsValue);
                    if (!playing || positionMs < 1000 || durationMsValue <= 0) {
                        return;
                    }
                    if (now - PlayerOverlay.this.lastHistoryReportAt >= C.DEFAULT_SEEK_FORWARD_INCREMENT_MS) {
                        PlayerOverlay.this.lastHistoryReportAt = now;
                        PlayerOverlay.this.reportWatchHistory((int) (positionMs / 1000));
                    }
                }
            }

            @Override // com.biibiagent.app.VideoEngine.Listener
            public void onEnded() {
            }

            @Override // com.biibiagent.app.VideoEngine.Listener
            public void onReady() {
                PlayerOverlay.this.connecting = false;
                if (PlayerOverlay.this.firstFrameRendered) {
                    PlayerOverlay.this.poster.setVisibility(8);
                    PlayerOverlay.this.hideLoading();
                } else {
                    PlayerOverlay.this.showLoading("5/5 起播");
                }
                PlayerOverlay.this.updatePlayState(PlayerOverlay.this.engine.isPlaying());
            }

            @Override // com.biibiagent.app.VideoEngine.Listener
            public void onFirstFrame() {
                PlayerOverlay.this.firstFrameRendered = true;
                PlayerOverlay.this.started = true;
                PlayerOverlay.this.connecting = false;
                PlayerOverlay.this.poster.setVisibility(8);
                PlayerOverlay.this.hideLoading();
                PlayerOverlay.this.updatePlayState(PlayerOverlay.this.engine.isPlaying());
                PlayerOverlay.this.requestDanmakuFrameRate();
                Log.i("BiiBiiAgentStart", "open to first frame +" + (System.currentTimeMillis() - PlayerOverlay.this.openedAt) + "ms");
            }

            @Override // com.biibiagent.app.VideoEngine.Listener
            public void onVideoSizeChanged(float aspect) {
                if (aspect <= 0.15f || aspect >= 8.0f || Math.abs(aspect - PlayerOverlay.this.videoAspect) < 0.001f) {
                    return;
                }
                PlayerOverlay.this.videoAspect = aspect;
                PlayerOverlay.this.applyVideoAspectChange();
            }

            @Override // com.biibiagent.app.VideoEngine.Listener
            public void onError(String message) {
                PlayerOverlay.this.connecting = false;
                if (PlayerOverlay.this.playbackRetry < 1 && !PlayerOverlay.this.closing && !PlayerOverlay.this.destroyed) {
                    PlayerOverlay.this.playbackRetry++;
                    PlayerOverlay.this.forcePlayRefresh = true;
                    PlayerOverlay.this.firstFrameRendered = false;
                    long position = PlayerOverlay.this.engine.player().getCurrentPosition();
                    if (position > 0) {
                        PlayerOverlay.this.initialStartMs = position;
                    }
                    PlayerOverlay.this.showLoading("1/5 获取播放地址");
                    PlayerOverlay.this.loadQuality(PlayerOverlay.this.qualityQn);
                    return;
                }
                PlayerOverlay.this.showError(message + "\n轻点重试");
            }
        });
        if (!this.handedOff || !handoffReady) {
            loadQuality(this.qualityQn);
        } else {
            this.connecting = false;
            hideLoading();
            if (handoff != null && handoff.durationMs > 0) {
                this.durationMs = handoff.durationMs;
                this.wheel.setProgress(handoff.positionMs, handoff.durationMs);
                this.grid.setProgress(handoff.positionMs, handoff.durationMs);
            }
            updatePlayState(this.engine.isPlaying());
        }
        beginDanmakuLog();
        if (this.handedOff && item.cid > 0) {
            appendDanmakuLog("信息流交接 CID=" + item.cid);
        }
        ensureDanmakuLoaded();        this.tabLockUntil = System.currentTimeMillis() + 700;
        post(new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda31
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$new$13();
            }
        });
        getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda32
            @Override // android.view.ViewTreeObserver.OnPreDrawListener
            public final boolean onPreDraw() {
                return this.f$0.lambda$new$14();
            }
        });
        this.controlsVisible = false;
        this.bottomPanel.setVisibility(8);
        this.panelBlur.setVisibility(8);
        loadPages();
        prefetchTabData();
        this.main.postDelayed(new PlayerOverlay$$ExternalSyntheticLambda12(this), 120L);
        setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda34
            @Override // android.view.View.OnApplyWindowInsetsListener
            public final WindowInsets onApplyWindowInsets(View view, WindowInsets windowInsets) {
                return this.f$0.lambda$new$15(view, windowInsets);
            }
        });
        this.arOverlay = new ArCircleOverlayView(context);
        this.arOverlay.setVisibility(8);
        addView(this.arOverlay, new FrameLayout.LayoutParams(-1, -1));
        this.arHint = new TextView(context);
        this.arHint.setText("双指画圈 · 问画面");
        this.arHint.setTextColor(0xFFFFFFFF);
        this.arHint.setTextSize(2, 11.5f);
        this.arHint.setTypeface(NativeTheme.titleTypeface());
        this.arHint.setGravity(17);
        this.arHint.setPadding(NativeTheme.dp(context, 12.0f), 0, NativeTheme.dp(context, 12.0f), 0);
        GradientDrawable arHintBg = NativeTheme.rounded(0xCC111827, NativeTheme.dp(context, 15.0f));
        arHintBg.setStroke(Math.max(1, NativeTheme.dp(context, 0.5f)), 0x33FFFFFF);
        this.arHint.setBackground(arHintBg);
        this.arHint.setVisibility(8);
        FrameLayout.LayoutParams arHintParams = new FrameLayout.LayoutParams(-2, NativeTheme.dp(context, 30.0f));
        arHintParams.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        arHintParams.topMargin = this.statusInset + NativeTheme.dp(context, 16.0f);
        addView(this.arHint, arHintParams);
        this.adSkipNotice = new TextView(context);
        this.adSkipNotice.setText("已自动跳过广告片段");
        this.adSkipNotice.setTextColor(0xFFFFFFFF);
        this.adSkipNotice.setTextSize(2, 12.5f);
        this.adSkipNotice.setTypeface(NativeTheme.titleTypeface());
        this.adSkipNotice.setGravity(17);
        this.adSkipNotice.setPadding(NativeTheme.dp(context, 15.0f), 0, NativeTheme.dp(context, 15.0f), 0);
        GradientDrawable adSkipBg = NativeTheme.rounded(0xE6111827, NativeTheme.dp(context, 17.0f));
        adSkipBg.setStroke(Math.max(1, NativeTheme.dp(context, 0.6f)), 0x44FFFFFF);
        this.adSkipNotice.setBackground(adSkipBg);
        this.adSkipNotice.setVisibility(8);
        FrameLayout.LayoutParams adSkipParams = new FrameLayout.LayoutParams(-2, NativeTheme.dp(context, 34.0f));
        adSkipParams.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        adSkipParams.topMargin = this.statusInset + NativeTheme.dp(context, 56.0f);
        addView(this.adSkipNotice, adSkipParams);
        if (getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) {
            this.landscapeStage = true;
        }
        ensureChatDrawer();
    }

    private void ensureChatDrawer() {
        if (this.chatDrawer != null) return;
        ChatDrawerOverlay.Host drawerHost = new ChatDrawerOverlay.Host() {
            @Override
            public void onDrawerModeChanged(int mode) {
                if (mode == ChatDrawerOverlay.MODE_HISTORY || mode == ChatDrawerOverlay.MODE_CHAT
                    || mode == ChatDrawerOverlay.MODE_ASK || mode == ChatDrawerOverlay.MODE_VIDEO) {
                    hideControls();
                    hideArHint();
                    if ((mode == ChatDrawerOverlay.MODE_CHAT || mode == ChatDrawerOverlay.MODE_VIDEO)
                        && PlayerOverlay.this.askDrawerActive) {
                        PlayerOverlay.this.arSubmitted = true;
                    }
                } else {
                    updateDrawerStage();
                }
                if (PlayerOverlay.this.chatDrawer != null) {
                    PlayerOverlay.this.chatDrawer.bringToFront();
                    PlayerOverlay.this.bringActiveTutorialToFront();
                }
            }

            @Override
            public void onDrawerClosed() {
                if (PlayerOverlay.this.arOverlay != null) PlayerOverlay.this.arOverlay.cancel();
                PlayerOverlay.this.recycleArStartFrame();
                PlayerOverlay.this.arGestureActive = false;
                PlayerOverlay.this.askDrawerActive = false;
                PlayerOverlay.this.arSubmitted = false;
                PlayerOverlay.this.arAskHalfScreenPending = false;
                PlayerOverlay.this.arCaptureToken++;
                if (PlayerOverlay.this.chatDrawer != null) {
                    PlayerOverlay.this.chatDrawer.clearArAskSession();
                }
                if (PlayerOverlay.this.arPausedWasPlaying) {
                    PlayerOverlay.this.arPausedWasPlaying = false;
                    if (!PlayerOverlay.this.engine.isPlaying() && !PlayerOverlay.this.closing && !PlayerOverlay.this.destroyed) {
                        PlayerOverlay.this.engine.play();
                        PlayerOverlay.this.updatePlayState(true);
                    }
                }
                PlayerOverlay.this.updateDrawerStage();
                PlayerOverlay.this.postTutorialSync();
            }

            @Override
            public String currentVideoBvid() {
                return PlayerOverlay.this.item == null || PlayerOverlay.this.item.bvid == null ? "" : PlayerOverlay.this.item.bvid;
            }

            @Override
            public String currentVideoTitle() {
                return PlayerOverlay.this.item == null || PlayerOverlay.this.item.title == null ? "" : PlayerOverlay.this.item.title;
            }

            @Override
            public String currentVideoCover() {
                return PlayerOverlay.this.item == null || PlayerOverlay.this.item.pic == null ? "" : PlayerOverlay.this.item.pic;
            }

            @Override
            public void seekVideo(String bvid, double seconds) {
                PlayerOverlay.this.seekFromTimeline(bvid, seconds);
            }

            @Override
            public int currentVideoBottom() {
                if (PlayerOverlay.this.videoBottomPx > 0) return PlayerOverlay.this.videoBottomPx;
                return PlayerOverlay.this.statusInset + PlayerOverlay.this.baseVideoHeight();
            }

            @Override
            public boolean onOpenVideo(VideoItem item) {
                if (item == null) return false;
                PlayerOverlay.this.openRelated(item);
                return true;
            }
        };
        Context context = getContext();
        if (context instanceof MainActivity) {
            GlassTabBarView shared = ((MainActivity) context).sharedTabBar();
            if (shared != null) {
                this.chatDrawer = shared;
                this.sharedDrawer = true;
                shared.setEngine(this.agentEngine);
                shared.setHost(drawerHost);
                shared.attachPlayerPeek(this.tabDock);
                updateDockBlurSource();
                updateDrawerStage();
                return;
            }
        }
        this.chatDrawer = new ChatDrawerOverlay(context, this.agentEngine, drawerHost);
        this.chatDrawer.setPeekView(this.tabDock);
        addView(this.chatDrawer, new FrameLayout.LayoutParams(-1, -1));
        this.chatDrawer.bringToFront();
        updateDrawerStage();
    }

    /** Hand the shared shell drawer back to the home tabs (or keep player peek while switching videos). */
    void releaseSharedDrawer(boolean restoreHome) {
        if (!this.sharedDrawer || this.chatDrawer == null) return;
        this.sharedDrawer = false;
        this.arAskHalfScreenPending = false;
        ChatDrawerOverlay drawer = this.chatDrawer;
        this.chatDrawer = null;
        if (drawer.isExpanded()) drawer.closeDrawer();
        drawer.clearArAskSession();
        drawer.clearSuppressedRestore();
        drawer.setHost(null);
        if (restoreHome && drawer instanceof GlassTabBarView) {
            ((GlassTabBarView) drawer).detachPlayerPeek();
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        int count = ev.getPointerCount();
        if (this.arSwallowUntilUp) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                this.arSwallowUntilUp = false;
            }
            return true;
        }
        boolean canAr = isArGestureEligible();
        if (canAr && !this.arDispatchActive && count >= 2
            && (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE)) {
            cancelUnderlyingTouch(ev);
            this.arDispatchActive = true;
            float mx = midpointX(ev);
            float my = midpointY(ev);
            Log.i(TAG, "ar gesture start action=" + action + " count=" + count + " mid=" + Math.round(mx) + "," + Math.round(my));
            startArGesture(mx, my);
            if (action == MotionEvent.ACTION_MOVE && this.arOverlay != null && this.arGestureActive) {
                this.arOverlay.addPoint(mx, my);
            }
            return true;
        }
        if (this.arDispatchActive) {
            if (action == MotionEvent.ACTION_MOVE && count >= 2) {
                float mx = midpointX(ev);
                float my = midpointY(ev);
                if (!this.arGestureActive) {
                    startArGesture(mx, my);
                } else if (this.arOverlay != null) {
                    this.arOverlay.addPoint(mx, my);
                }
                return true;
            }
            if (action == MotionEvent.ACTION_POINTER_UP || action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                this.arDispatchActive = false;
                this.arSwallowUntilUp = action == MotionEvent.ACTION_POINTER_UP;
                finishArGesture(action == MotionEvent.ACTION_CANCEL);
                return true;
            }
            return true;
        }
        return super.dispatchTouchEvent(ev);
    }

    private void cancelUnderlyingTouch(MotionEvent source) {
        try {
            MotionEvent cancel = MotionEvent.obtain(source);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel);
            cancel.recycle();
        } catch (Throwable ignored) {
        }
    }

    /** Brush follows the midpoint between the first two fingers. */
    private float midpointX(MotionEvent event) {
        if (event.getPointerCount() >= 2) {
            return (event.getX(0) + event.getX(1)) * 0.5f;
        }
        return event.getX();
    }

    private float midpointY(MotionEvent event) {
        if (event.getPointerCount() >= 2) {
            return (event.getY(0) + event.getY(1)) * 0.5f;
        }
        return event.getY();
    }

    boolean isArGestureEligible() {
        if (!isFullscreenArStage() || this.activeGuide != null || this.activeCoach != null) {
            return false;
        }
        if (this.chatDrawer != null && this.chatDrawer.isExpanded()) {
            return false;
        }
        return true;
    }

    private boolean isFullscreenArStage() {
        if (this.pipMode || this.closing || this.destroyed) return false;
        return this.portraitFullscreen || this.portraitStageFraction >= 0.99f || this.landscapeStage || getWidth() > getHeight();
    }

    private void updateDrawerStage() {
        if (this.chatDrawer == null) return;
        if (this.pipMode) {
            // Picture-in-picture must show only the video; never re-enable the
            // drawer (or let a late layout pass report the pinned window as a
            // half-screen stage) while the activity is pinned.
            this.chatDrawer.setPeekAllowed(false, false);
            return;
        }
        boolean full = isFullscreenArStage();
        if (full) {
            // Landscape/fullscreen video must show only the video: drop the shared
            // drawer peek synchronously instead of sliding it away over the picture.
            this.chatDrawer.setPeekAllowed(false, false);
        } else if (this.arAskHalfScreenPending) {
            // Keep the peek suppressed while returning to half-screen; the video ask
            // drawer opens directly once the half-screen stage has settled.
        } else {
            this.chatDrawer.setPeekAllowed(true);
        }
        this.chatDrawer.refreshVideoDrawerHeight();
        syncCommentsBottomOverlay();
        if (full) {
            if (!this.arHintShown && !this.arGestureActive && !this.askDrawerActive
                && !this.chatDrawer.isExpanded()
                && !NativeTheme.prefs(getContext()).getBoolean(PREF_AR_HINT_SHOWN, false)) {
                showArHint();
            }
        } else {
            hideArHint();
            if (this.arOverlay != null && this.arOverlay.isActive()) {
                this.arOverlay.cancel();
                this.recycleArStartFrame();
                this.arGestureActive = false;
            }
        }
    }

    /** Live playback position in seconds, or negative when unavailable. */
    double currentPlaybackSeconds() {
        if (this.destroyed) return -1.0;
        try {
            long ms = this.engine.player().getCurrentPosition();
            return ms < 0L ? -1.0 : ms / 1000.0;
        } catch (Throwable ignored) {
            return -1.0;
        }
    }

    /**
     * When the "自动跳过广告分段" playback setting is on, jump over any chapter
     * tagged is_ad=true as soon as playback reaches it.
     */
    private void maybeSkipAdSegment(long positionMs, boolean playing) {
        if (!playing || this.scrubbing || this.closing || this.destroyed) return;
        if (this.item == null || this.item.bvid == null || this.item.bvid.isEmpty()) return;
        if (!PlaybackSettings.skipAd(getContext())) return;
        String bvid = this.item.bvid;
        long now = System.currentTimeMillis();
        if (!bvid.equals(this.adSegmentsBvid) || now - this.adSegmentsCheckedAtMs >= 1000L) {
            this.adSegmentsBvid = bvid;
            this.adSegmentsCheckedAtMs = now;
            this.adSegments.clear();
            AgentEngine eng = this.agentEngine;
            JSONObject bundle = null;
            try {
                if (eng != null && eng.sidebar() != null) bundle = eng.sidebar().cachedBundle(bvid);
            } catch (Throwable ignored) {
                bundle = null;
            }
            JSONArray clips = bundle == null ? null : bundle.optJSONArray("clips");
            if (clips != null) {
                for (int i = 0; i < clips.length(); i += 1) {
                    JSONObject clip = clips.optJSONObject(i);
                    if (clip == null || !SidebarAiService.clipIsAd(clip)) continue;
                    double startS = clip.optDouble("start_s", -1.0);
                    double endS = clip.optDouble("end_s", -1.0);
                    if (!(startS >= 0.0) || !(endS > startS + 0.25)) continue;
                    this.adSegments.add(new long[]{Math.round(startS * 1000.0), Math.round(endS * 1000.0)});
                }
            }
        }
        for (int i = 0; i < this.adSegments.size(); i += 1) {
            long[] segment = this.adSegments.get(i);
            long startMs = segment[0];
            long endMs = segment[1];
            if (positionMs < startMs || positionMs >= endMs - 300L) continue;
            String key = bvid + ":" + startMs;
            if (key.equals(this.lastAdSkipKey) && now - this.lastAdSkipAtMs < 1500L) return;
            this.lastAdSkipKey = key;
            this.lastAdSkipAtMs = now;
            showAdSkipNotice(startMs, endMs);
            long target = this.durationMs > 0 ? Math.min(endMs, this.durationMs) : endMs;
            this.engine.seekTo(target);
            this.danmaku.seekTo(target);
            if (this.durationMs > 0) {
                this.wheel.setProgress(target, this.durationMs);
                this.grid.setProgress(target, this.durationMs);
            }
            this.lastRenderedProgress = -1L;
            return;
        }
    }

    private static String adClock(long ms) {
        long total = Math.max(0L, ms / 1000L);
        return (total / 60L) + ":" + String.format(Locale.US, "%02d", total % 60L);
    }

    private void showAdSkipNotice(long startMs, long endMs) {
        if (this.adSkipNotice == null) return;
        String text = "已自动跳过广告片段";
        if (endMs > startMs) text += " " + adClock(startMs) + "–" + adClock(endMs);
        this.adSkipNotice.setText(text);
        this.adSkipNotice.setVisibility(0);
        if (this.chatDrawer != null) this.chatDrawer.bringToFront();
        bringActiveTutorialToFront();
        // Keep the skip toast above the video and drawer so it is always visible.
        this.adSkipNotice.bringToFront();
        this.main.removeCallbacks(this.adSkipNoticeHideRunnable);
        this.main.postDelayed(this.adSkipNoticeHideRunnable, 2600L);
    }

    /** Jump to a timeline chapter start and make sure playback is running. */
    void seekFromTimeline(String bvid, double seconds) {
        if (this.item == null || this.item.bvid == null || bvid == null
            || !bvid.equals(this.item.bvid)) {
            return;
        }
        long target = Math.max(0L, Math.round(seconds * 1000.0));
        if (this.durationMs > 0 && target > this.durationMs) {
            target = this.durationMs;
        }
        this.engine.seekTo(target);
        this.danmaku.seekTo(target);
        if (this.durationMs > 0) {
            this.wheel.setProgress(target, this.durationMs);
            this.grid.setProgress(target, this.durationMs);
        }
        if (!this.engine.isPlaying()) {
            this.engine.play();
            updatePlayState(true);
        }
    }

    /** Capture the exact frame currently drawn by the texture surface. */
    private Bitmap captureArVideoFrame() {
        try {
            View surface = this.engine.videoSurface();
            if (surface instanceof TextureView) {
                TextureView texture = (TextureView) surface;
                if (texture.isAvailable() && texture.getWidth() > 0 && texture.getHeight() > 0) {
                    return texture.getBitmap(texture.getWidth(), texture.getHeight());
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private void recycleArStartFrame() {
        Bitmap frame = this.arStartFrame;
        this.arStartFrame = null;
        if (frame != null) {
            try {
                frame.recycle();
            } catch (Throwable ignored) {
            }
        }
    }

    private void showArHint() {
        if (this.arHint == null || this.controlsVisible
            || this.activeCoach != null || this.activeGuide != null) {
            return;
        }
        if (NativeTheme.prefs(getContext()).getBoolean(PREF_AR_HINT_SHOWN, false)) return;
        this.arHintShown = true;
        NativeTheme.prefs(getContext()).edit().putBoolean(PREF_AR_HINT_SHOWN, true).apply();
        this.arHint.setVisibility(0);
        this.arHint.bringToFront();
        if (this.chatDrawer != null) this.chatDrawer.bringToFront();
        bringActiveTutorialToFront();
        this.main.removeCallbacks(this.arHintHideRunnable);
        this.main.postDelayed(this.arHintHideRunnable, 3600L);
    }

    private void hideArHint() {
        this.main.removeCallbacks(this.arHintHideRunnable);
        if (this.arHint != null) this.arHint.setVisibility(8);
    }

    private RectF arVideoRect() {
        int stageW = Math.max(1, this.videoStage.getWidth());
        int stageH = Math.max(1, this.videoStage.getHeight());
        int[] size = videoSizeForStage(stageW, stageH);
        float left = this.videoStage.getLeft() + (stageW - size[0]) / 2.0f;
        float top = this.videoStage.getTop() + (stageH - size[1]) / 2.0f;
        return new RectF(left, top, left + size[0], top + size[1]);
    }

    private void startArGesture(float x, float y) {
        if (!isFullscreenArStage() || this.arGestureActive) return;
        this.arGestureActive = true;
        this.arPausedWasPlaying = this.engine.isPlaying() || this.engine.isWantPlay();
        this.arStartPositionMs = Math.max(0L, this.engine.player().getCurrentPosition());
        this.recycleArStartFrame();
        this.arStartFrame = captureArVideoFrame();
        if (this.engine.isPlaying()) {
            this.engine.pause();
            updatePlayState(false);
        }
        this.danmaku.setPlaying(false, this.engine.player().getCurrentPosition());
        hideArHint();
        hideControls();
        if (this.arOverlay != null) {
            this.arOverlay.setVideoRect(arVideoRect());
            this.arOverlay.begin();
            this.arOverlay.addPoint(x, y);
            this.arOverlay.bringToFront();
            if (this.chatDrawer != null) this.chatDrawer.bringToFront();
            bringActiveTutorialToFront();
        }
    }

    private void finishArGesture(boolean cancelled) {
        if (!this.arGestureActive) {
            return;
        }
        this.arGestureActive = false;
        this.arDispatchActive = false;
        boolean selected = false;
        float[] region = null;
        Path strokePath = null;
        if (!cancelled && this.arOverlay != null) {
            selected = this.arOverlay.finish();
            region = selected ? this.arOverlay.normalizedSelection() : null;
            strokePath = selected ? this.arOverlay.normalizedStrokePath() : null;
        } else if (this.arOverlay != null) {
            this.arOverlay.cancel();
        }
        Log.i(TAG, "ar gesture finish selected=" + selected + " region=" + (region == null ? "null" : region[0] + "," + region[1] + "," + region[2] + "," + region[3]));
        if (!selected || region == null || this.item == null || this.item.bvid == null || this.item.bvid.trim().isEmpty()) {
            if (this.arOverlay != null) this.arOverlay.cancel();
            this.recycleArStartFrame();
            if (this.arPausedWasPlaying) {
                this.arPausedWasPlaying = false;
                this.engine.play();
                updatePlayState(true);
            }
            return;
        }
        final float l = region[0];
        final float t = region[1];
        final float r = region[2];
        final float b = region[3];
        final Path stroke = strokePath;
        final long cid = this.currentPageCid > 0 ? this.currentPageCid : (this.item.cid > 0 ? this.item.cid : 0L);
        final long positionMs = Math.max(0L, this.arStartPositionMs);
        final double seconds = positionMs / 1000.0;
        final Bitmap frameBitmap = this.arStartFrame;
        this.arStartFrame = null;
        final String bvid = this.item.bvid.trim();
        final String title = this.item.title == null ? "" : this.item.title;
        ensureChatDrawer();
        this.arSubmitted = false;
        this.askDrawerActive = true;
        this.arAskHalfScreenPending = true;
        hideArHint();
        final long token = ++this.arCaptureToken;
        if (this.chatDrawer != null) {
            this.chatDrawer.prepareArAskSession(bvid, title, seconds);
        }
        leaveFullscreenForArAsk();
        try {
            this.arPool.execute(new Runnable() {
                @Override
                public void run() {
                    String path = "";
                    String failure = "";
                    try {
                        path = agentEngine.sidebar().captureFrameRegion(bvid, cid, seconds, l, t, r, b, stroke, frameBitmap);
                    } catch (Throwable error) {
                        failure = AgentEngine.messageOf(error);
                    } finally {
                        if (frameBitmap != null) {
                            try {
                                frameBitmap.recycle();
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                    final String captured = path;
                    final String error = failure;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (token != arCaptureToken || destroyed || closing || chatDrawer == null) return;
                            if (!error.isEmpty() || captured == null || captured.isEmpty()) {
                                chatDrawer.markArAskFrameFailed();
                                return;
                            }
                            long total = Math.round(seconds);
                            String label = "圈选画面 · " + String.format(Locale.US, "%02d:%02d", total / 60, total % 60);
                            chatDrawer.setArAskFrame(captured, label);
                        }
                    });
                }
            });
        } catch (Throwable error) {
            if (frameBitmap != null) {
                try {
                    frameBitmap.recycle();
                } catch (Throwable ignored) {
                }
            }
            if (this.chatDrawer != null) this.chatDrawer.markArAskFrameFailed();
        }
    }

    /** Circle-to-ask always lands on the half-screen player's shared AI ask tab. */
    private void leaveFullscreenForArAsk() {
        if (this.portraitFullscreen || this.portraitStageAnimating || this.portraitStageFraction > 0.001f) {
            this.portraitFullscreenReturnDrag = false;
            applyHalfScreenBars();
            animatePortraitStageTo(0.0f);
            performHapticFeedback(4);
        } else if (this.landscapeStage || getWidth() > getHeight() || isLandscapeRequested()) {
            returnToHalfScreen();
        } else {
            maybeOpenPendingArAsk();
        }
    }

    private void maybeOpenPendingArAsk() {
        if (!this.arAskHalfScreenPending || this.destroyed || this.closing || this.pipMode) return;
        if (this.portraitFullscreen || this.portraitStageAnimating || this.portraitStageFraction > 0.001f) return;
        if (this.landscapeStage || getWidth() <= 0 || getHeight() <= 0 || getWidth() >= getHeight()) return;
        if (getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) return;
        if (this.chatDrawer == null) return;
        if (!this.chatDrawer.hasArAskSession()) {
            this.arAskHalfScreenPending = false;
            resumeAfterArAskFailure();
            return;
        }
        if (this.chatDrawer.openArAskPanel()) {
            this.arAskHalfScreenPending = false;
            this.chatDrawer.refreshVideoDrawerHeight();
        } else {
            this.arAskHalfScreenPending = false;
            resumeAfterArAskFailure();
        }
    }

    private void resumeAfterArAskFailure() {
        this.askDrawerActive = false;
        this.arSubmitted = false;
        if (this.chatDrawer != null) {
            this.chatDrawer.clearArAskSession();
        }
        if (this.arPausedWasPlaying) {
            this.arPausedWasPlaying = false;
            if (!this.engine.isPlaying() && !this.closing && !this.destroyed) {
                this.engine.play();
                this.updatePlayState(true);
            }
        }
        updateDrawerStage();
        postTutorialSync();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$1(View v) {
        final PlayerOverlay f$0 = PlayerOverlay.this;
        togglePlay();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$3() {
        final PlayerOverlay f$0 = PlayerOverlay.this;
        if (this.landscapeValue == null) {
            return;
        }
        this.landscapeValue.animate().cancel();
        this.landscapeValue.animate().alpha(0.0f).setDuration(180L).withEndAction(new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda55
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$new$2();
            }
        }).start();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$2() {
        final PlayerOverlay f$0 = PlayerOverlay.this;
        if (this.landscapeValue.getAlpha() <= 0.01f) {
            this.landscapeValue.setVisibility(8);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$4(View v) {
        final PlayerOverlay f$0 = PlayerOverlay.this;
        retryDanmaku();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$5(String message) {
        final PlayerOverlay f$0 = PlayerOverlay.this;
        appendDanmakuLog("错误：" + message);
        if (this.danmaku.hasItems()) {
            appendDanmakuLog("弹幕已加载，忽略错误提示");
            return;
        }
        showDanmakuFailure(message);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$6() {
        final PlayerOverlay f$0 = PlayerOverlay.this;
        this.danmakuError.removeCallbacks(this.danmakuErrorHide);
        this.danmakuError.setVisibility(8);
        this.cidResolveAttempts = 0;
        this.cidResolveScheduled = false;
        this.missingCidReported = false;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$7() {
        final PlayerOverlay f$0 = PlayerOverlay.this;
        this.danmakuError.removeCallbacks(this.danmakuErrorHide);
        this.danmakuError.setVisibility(8);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$8(int index, View v) {
        final PlayerOverlay f$0 = PlayerOverlay.this;
        Haptics.tap(v);
        selectTab(index);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$10(View v) {
        final PlayerOverlay f$0 = PlayerOverlay.this;
        this.danmakuLogHidden = true;
        this.danmakuLogPanel.setVisibility(8);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$11() {
        final PlayerOverlay f$0 = PlayerOverlay.this;
        if (!this.engine.isPlaying() || this.multiTouchGesture || this.pulling || this.scrubbing || this.closing || this.destroyed) {
            return;
        }
        this.longPressed = true;
        this.engine.setSpeed(2.0f);
        Haptics.medium(this);
        showSpeedHint(true);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$12() {
        final PlayerOverlay f$0 = PlayerOverlay.this;
        this.singleTapPending = false;
        if (this.controlsVisible) {
            hideControls();
            return;
        }
        showControls();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$13() {
        final PlayerOverlay f$0 = PlayerOverlay.this;
        if (!this.destroyed && !this.closing && this.selectedTab == TAB_COMMENTS) {
            selectTab(TAB_COMMENTS);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ boolean lambda$new$14() {
        // dockBlur is a child of tabDock now, so it follows dock visibility/translation automatically.
        return true;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ WindowInsets lambda$new$15(View v, WindowInsets insets) {
        final PlayerOverlay f$0 = PlayerOverlay.this;
        if (Build.VERSION.SDK_INT >= 30 && insets.isVisible(WindowInsets.Type.statusBars())) {
            v.post(new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda46
                @Override // java.lang.Runnable
                public final void run() {
                    if (this.f$0.landscapeStage || this.f$0.portraitFullscreen) {
                        this.f$0.hideSystemBars();
                    } else {
                        this.f$0.applyHalfScreenBars();
                    }
                }
            });
        }
        return insets;
    }

    @Override // android.view.View
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (hasWindowFocus) {
            if (this.landscapeStage || this.portraitFullscreen) {
                hideSystemBars();
            } else {
                applyHalfScreenBars();
            }
            return;
        }
        if (this.sidePullLandscape) {
            this.sidePullLandscape = false;
            this.sidePullProgress = 0.0f;
            animatePortraitStageTo(this.portraitStageFraction >= 0.5f ? 1.0f : 0.0f);
        }
        if (this.portraitFullscreenReturnDrag) {
            this.portraitFullscreenReturnDrag = false;
            animatePortraitStageTo(this.portraitStageFraction >= 0.5f ? 1.0f : 0.0f);
        }
    }

    void setOnOpenVideo(Consumer<VideoItem> value) {
        this.onOpenVideo = value;
    }

    private static boolean isPlayerReady(VideoEngine value) {
        return (value == null || value.player() == null || value.player().getCurrentMediaItem() == null || value.player().getPlaybackState() != 3 || value.player().getPlayerError() != null) ? false : true;
    }

    private static int statusBarHeight(Context context) {
        int id = context.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? context.getResources().getDimensionPixelSize(id) : NativeTheme.dp(context, 24.0f);
    }

    private static int navBarHeight(Context context) {
        int id = context.getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        if (id > 0) {
            return context.getResources().getDimensionPixelSize(id);
        }
        return 0;
    }

    private static long initialStart(Context context, VideoItem item) {
        if (item.startMs >= 0L) {
            return item.startMs;
        }
        long seconds = Math.max(WatchStore.position(item.bvid, item.cid), Math.max(0, item.progressSec));
        if (seconds < 5) {
            return 0L;
        }
        if (item.durationSec <= 0 || ((long) item.durationSec) - seconds > 3) {
            return 1000 * seconds;
        }
        return 0L;
    }

    private ImageButton iconButton(int resource) {
        ImageButton button = new ImageButton(getContext());
        button.setImageResource(resource);
        button.setBackgroundColor(0);
        button.setColorFilter(-1);
        button.setPadding(NativeTheme.dp(getContext(), 3.0f), NativeTheme.dp(getContext(), 2.0f), NativeTheme.dp(getContext(), 3.0f), NativeTheme.dp(getContext(), 2.0f));
        return button;
    }

    private int baseVideoHeight() {
        int width = Math.max(1, getWidth());
        int height = Math.max(1, getHeight());
        float aspect = this.videoAspect;
        if (aspect <= 0.15f || aspect >= 8.0f) {
            aspect = 1.7777778f;
        }
        int sixteenNine = Math.max(1, Math.round((width * 9.0f) / 16.0f));
        int natural = Math.max(1, Math.round(width / aspect));
        int videoHeight = aspect >= 1.768f ? natural : sixteenNine;
        int available = Math.max(1, height - this.statusInset);
        int min = Math.max(1, NativeTheme.dp(getContext(), 150.0f));
        return Math.max(1, Math.min(Math.max(videoHeight, min), available));
    }

    private void updateBackdropCapture() {
        if (this.videoBackdrop == null) {
            return;
        }
        this.videoBackdrop.setCaptureEnabled(true);
        this.videoBackdrop.restartCapture();
    }

    private void updateCoverBackdrop(boolean landscape) {
        if (this.coverBackdrop == null) {
            return;
        }
        this.coverBackdrop.setVisibility(landscape ? 0 : 8);
    }

    private void layoutVideoBackdrop(boolean landscape) {
        if (this.videoBackdrop == null) {
            return;
        }
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) this.videoBackdrop.getLayoutParams();
        boolean halfScreen = !landscape && !this.portraitFullscreen;
        // Keep the blurred backdrop laid out full-screen and compress it with scaleY
        // for the half-screen state. Resizing its layout every animation frame forces
        // the blur layer to be rebuilt each time and makes the transition stutter.
        int gravity = Gravity.TOP | Gravity.LEFT;
        if (params.width != -1 || params.height != -1 || params.gravity != gravity
            || params.leftMargin != 0 || params.rightMargin != 0 || params.topMargin != 0) {
            params.width = -1;
            params.height = -1;
            params.gravity = gravity;
            params.leftMargin = 0;
            params.rightMargin = 0;
            params.topMargin = 0;
            this.videoBackdrop.setLayoutParams(params);
        }
        this.videoBackdrop.setPivotY(0.0f);
        if (!landscape) {
            float ratio = halfScreen
                ? (this.statusInset + baseVideoHeight()) / (float) Math.max(1, getHeight())
                : 1.0f;
            this.videoBackdrop.setScaleY(Math.max(0.001f, Math.min(1.0f, ratio)));
        } else {
            this.videoBackdrop.setScaleY(1.0f);
        }
        this.videoBackdrop.setFrameIntervalMs(landscape ? 120L : (halfScreen ? 160L : 120L));
    }

    private int[] videoSizeForStage(int stageWidth, int stageHeight) {
        return fittedVideoSize(stageWidth, stageHeight);
    }

    private int[] fittedVideoSize(int stageWidth, int stageHeight) {
        int width = stageWidth;
        int height = stageHeight;
        float aspect = this.videoAspect;
        if (aspect > 0.15f && aspect < 8.0f) {
            float fittedHeight = stageWidth / aspect;
            if (fittedHeight <= stageHeight) {
                height = Math.max(1, Math.round(fittedHeight));
            } else {
                width = Math.max(1, Math.round(stageHeight * aspect));
            }
        }
        return new int[]{width, height};
    }

    private void layoutVideoDim(int stageWidth, int stageHeight) {
        if (this.dim == null || stageWidth <= 0 || stageHeight <= 0) {
            return;
        }
        int[] size = videoSizeForStage(stageWidth, stageHeight);
        int gravity = Gravity.TOP | Gravity.LEFT;
        int left = Math.max(0, (stageWidth - size[0]) / 2);
        int top = Math.max(0, (stageHeight - size[1]) / 2);
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) this.dim.getLayoutParams();
        if (params.width == size[0] && params.height == size[1] && params.gravity == gravity
            && params.leftMargin == left && params.topMargin == top) {
            return;
        }
        params.width = size[0];
        params.height = size[1];
        params.gravity = gravity;
        params.leftMargin = left;
        params.topMargin = top;
        this.dim.setLayoutParams(params);
    }

    private void layoutVideoSurfaceFill() {
        if (this.engine == null) {
            return;
        }
        View surface = this.engine.videoSurface();
        if (surface == null) {
            return;
        }
        ViewGroup.LayoutParams raw = surface.getLayoutParams();
        if (raw instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) raw;
            if (params.width == -1 && params.height == -1 && params.leftMargin == 0 && params.topMargin == 0) {
                return;
            }
            params.width = -1;
            params.height = -1;
            params.gravity = Gravity.CENTER;
            params.leftMargin = 0;
            params.topMargin = 0;
            surface.setLayoutParams(params);
        }
    }

    /**
     * Keeps PlayerView at the full window size so AspectRatioFrameLayout and the
     * TextureView never change bounds during the half/full stage animation; the
     * fitted video rect for the current stage is produced with a cheap view transform.
     */
    private void layoutVideoPlayerForStage(int width, int height, int stageHeight) {
        if (this.engine == null || width <= 0 || height <= 0 || stageHeight <= 0) {
            return;
        }
        View player = this.engine.view();
        if (player == null) {
            return;
        }
        layoutVideoSurfaceFill();
        ViewGroup.LayoutParams raw = player.getLayoutParams();
        if (raw instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) raw;
            if (lp.width != width || lp.height != height || lp.gravity != (Gravity.TOP | Gravity.LEFT)
                || lp.leftMargin != 0 || lp.topMargin != 0) {
                lp.width = width;
                lp.height = height;
                lp.gravity = Gravity.TOP | Gravity.LEFT;
                lp.leftMargin = 0;
                lp.topMargin = 0;
                player.setLayoutParams(lp);
            }
        }
        int[] fullFit = fittedVideoSize(width, height);
        int[] stageFit = fittedVideoSize(width, stageHeight);
        float scaleX = fullFit[0] > 0 ? stageFit[0] / (float) fullFit[0] : 1.0f;
        float scaleY = fullFit[1] > 0 ? stageFit[1] / (float) fullFit[1] : 1.0f;
        player.setPivotX(width * 0.5f);
        player.setPivotY(height * 0.5f);
        player.setScaleX(scaleX);
        player.setScaleY(scaleY);
        player.setTranslationX(0.0f);
        player.setTranslationY((stageHeight * 0.5f) - (height * 0.5f));
    }

    private void layoutVideoPlayerFillStage() {
        if (this.engine == null) {
            return;
        }
        View player = this.engine.view();
        if (player == null) {
            return;
        }
        layoutVideoSurfaceFill();
        ViewGroup.LayoutParams raw = player.getLayoutParams();
        if (raw instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) raw;
            if (lp.width != -1 || lp.height != -1 || lp.leftMargin != 0 || lp.topMargin != 0) {
                lp.width = -1;
                lp.height = -1;
                lp.gravity = Gravity.TOP | Gravity.LEFT;
                lp.leftMargin = 0;
                lp.topMargin = 0;
                player.setLayoutParams(lp);
            }
        }
        player.setScaleX(1.0f);
        player.setScaleY(1.0f);
        player.setTranslationX(0.0f);
        player.setTranslationY(0.0f);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void applyVideoAspectChange() {
        if (getWidth() <= 0 || getHeight() <= 0 || this.openingTransition || this.portraitStageAnimating) {
            return;
        }
        if (this.portraitFullscreen || this.landscapeStage || this.portraitStageFraction <= 0.001f) {
            layoutStage();
        } else {
            applyPortraitStageFraction(this.portraitStageFraction);
        }
    }

    private int progressPanelWidth(int width, boolean landscape) {
        return Math.round(width * (landscape ? 0.72f : 0.90f));
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void layoutStage() {
        if (this.pipMode) {
            return;
        }
        if (this.dockBlur != null) {
            this.dockBlur.setCapturePaused(this.portraitFullscreen || getWidth() > getHeight());
        }
        int width = getWidth();
        int height = getHeight();
        boolean landscape = width > height;
        if (width > 0 && width == height) {
            landscape = isLandscapeLayout();
        }
        Log.d(TAG, "layout w=" + width + " h=" + height + " land=" + landscape + " pf=" + this.portraitFullscreen + " f=" + this.portraitStageFraction);
        if (width > 0 && height > 0) {
            this.landscapeStage = landscape;
        }
        FrameLayout.LayoutParams quickParams = (FrameLayout.LayoutParams) this.quickBar.getLayoutParams();
        int quickWidth = Math.max(1, Math.round(width * 0.9f));
        int quickHeight = NativeTheme.dp(getContext(), 100.0f);
        if (quickParams.width != quickWidth || quickParams.height != quickHeight) {
            quickParams.width = quickWidth;
            quickParams.height = quickHeight;
            this.quickBar.setLayoutParams(quickParams);
        }
        updateFullscreenButton();
        if (width > 0 && height > 0 && !this.openingTransition) {
            if (this.portraitStageAnimating) {
                cancelPortraitStageAnimation();
            }
            this.portraitFullscreenReturnDrag = false;
            this.sidePullLandscape = false;
            this.sidePullProgress = 0.0f;
            this.contentSwipePending = false;
            this.landscapeStage = landscape;
            updateBackdropCapture();
            updateCoverBackdrop(landscape);
            layoutVideoBackdrop(landscape);
            if (this.wheel != null) {
                this.wheel.setSpacingScale(landscape ? 1.0f : 1.5f);
            }
            this.videoBackdrop.setDim(855638016);
            if (landscape || this.portraitFullscreen) {
                hideSystemBars();
            } else {
                applyHalfScreenBars();
            }
            FrameLayout.LayoutParams stageParams = (FrameLayout.LayoutParams) this.videoStage.getLayoutParams();
            FrameLayout.LayoutParams contentParams = (FrameLayout.LayoutParams) this.contentHost.getLayoutParams();
            FrameLayout.LayoutParams panelParams = (FrameLayout.LayoutParams) this.bottomPanel.getLayoutParams();
            FrameLayout.LayoutParams panelBlurParams = (FrameLayout.LayoutParams) this.panelBlur.getLayoutParams();
            FrameLayout.LayoutParams bubbleParams = (FrameLayout.LayoutParams) this.seekBubble.getLayoutParams();
            FrameLayout.LayoutParams loadingParams = (FrameLayout.LayoutParams) this.loadingPill.getLayoutParams();
            if (!landscape) {
                if (this.portraitFullscreen) {
                    hideSystemBars();
                    this.videoStage.setTranslationY(0.0f);
                    stageParams.width = -1;
                    stageParams.topMargin = 0;
                    stageParams.height = -1;
                    this.videoStage.setLayoutParams(stageParams);
                    layoutVideoDim(width, height);
                    layoutVideoPlayerForStage(width, height, height);
                    contentParams.width = -1;
                    contentParams.topMargin = 0;
                    contentParams.height = 0;
                    this.contentHost.setLayoutParams(contentParams);
                    this.contentHost.setTranslationY(0.0f);
                    this.contentHost.setAlpha(1.0f);
                    this.contentHost.setVisibility(8);
                    this.portraitStageFraction = 1.0f;
                    this.portraitStageTarget = 1.0f;
                    int panelHeight = NativeTheme.dp(getContext(), 100.0f);
                    int panelBottom = NativeTheme.dp(getContext(), 18.0f);
                    int panelWidth3 = progressPanelWidth(width, false);
                    panelParams.width = panelWidth3;
                    panelParams.height = panelHeight;
                    panelParams.gravity = 81;
                    panelParams.topMargin = 0;
                    panelParams.bottomMargin = panelBottom;
                    this.bottomPanel.setLayoutParams(panelParams);
                    panelBlurParams.width = panelWidth3;
                    panelBlurParams.height = panelHeight;
                    panelBlurParams.gravity = panelParams.gravity;
                    panelBlurParams.topMargin = 0;
                    panelBlurParams.bottomMargin = panelBottom;
                    this.panelBlur.setLayoutParams(panelBlurParams);
                    this.videoBottomPx = height;
                    this.panelTopPx = (height - panelBottom) - panelHeight;
                    bubbleParams.topMargin = this.panelTopPx - NativeTheme.dp(getContext(), 27.0f);
                    this.seekBubble.setLayoutParams(bubbleParams);
                    loadingParams.topMargin = 0;
                    loadingParams.gravity = 17;
                    this.loadingPill.setLayoutParams(loadingParams);
                    return;
                }
                this.controlsVisible = false;
                updateFullscreenButton();
                this.main.removeCallbacks(this.hideControlsRunnable);
                this.bottomPanel.setVisibility(8);
                this.panelBlur.setVisibility(8);
                this.seekBubble.setVisibility(8);
                this.contentHost.setVisibility(0);
                this.contentHost.setTranslationY(0.0f);
                this.contentHost.setAlpha(1.0f);
                this.videoStage.setTranslationY(0.0f);
                this.portraitStageFraction = 0.0f;
                this.portraitStageTarget = 0.0f;
                int videoHeight = baseVideoHeight();
                stageParams.width = -1;
                stageParams.topMargin = this.statusInset;
                stageParams.height = videoHeight;
                this.videoStage.setLayoutParams(stageParams);
                layoutVideoDim(width, videoHeight);
                layoutVideoPlayerForStage(width, height, videoHeight);
                contentParams.width = -1;
                contentParams.topMargin = this.statusInset + videoHeight;
                contentParams.height = Math.max(0, (height - this.statusInset) - videoHeight);
                this.contentHost.setLayoutParams(contentParams);
                int panelHeight2 = NativeTheme.dp(getContext(), 100.0f);
                int panelTop = ((this.statusInset + videoHeight) - panelHeight2) - NativeTheme.dp(getContext(), 8.0f);
                this.videoBottomPx = this.statusInset + videoHeight;
                this.panelTopPx = panelTop;
                int panelWidth = progressPanelWidth(width, false);
                panelParams.width = panelWidth;
                panelParams.height = panelHeight2;
                panelParams.gravity = 49;
                panelParams.topMargin = panelTop;
                panelParams.bottomMargin = 0;
                this.bottomPanel.setLayoutParams(panelParams);
                panelBlurParams.width = panelWidth;
                panelBlurParams.height = panelHeight2;
                panelBlurParams.gravity = panelParams.gravity;
                panelBlurParams.topMargin = panelTop;
                panelBlurParams.bottomMargin = 0;
                this.panelBlur.setLayoutParams(panelBlurParams);
                bubbleParams.topMargin = panelTop - NativeTheme.dp(getContext(), 27.0f);
                this.seekBubble.setLayoutParams(bubbleParams);
                loadingParams.topMargin = 0;
                loadingParams.gravity = 17;
                this.loadingPill.setLayoutParams(loadingParams);
                return;
            }
            this.portraitStageFraction = this.portraitFullscreen ? 1.0f : 0.0f;
            this.portraitStageTarget = this.portraitStageFraction;
            stageParams.width = -1;
            stageParams.topMargin = 0;
            stageParams.height = -1;
            this.videoStage.setLayoutParams(stageParams);
            layoutVideoDim(width, height);
            layoutVideoPlayerForStage(width, height, height);
            this.videoStage.setTranslationY(0.0f);
            contentParams.width = -1;
            contentParams.topMargin = 0;
            contentParams.height = 0;
            this.contentHost.setLayoutParams(contentParams);
            this.contentHost.setVisibility(8);
            this.contentHost.setTranslationY(0.0f);
            this.contentHost.setAlpha(1.0f);
            this.seekBubble.setVisibility(8);
            int panelHeight3 = NativeTheme.dp(getContext(), 100.0f);
            int panelWidth2 = progressPanelWidth(width, true);
            int panelBottom2 = NativeTheme.dp(getContext(), 18.0f);
            panelParams.width = panelWidth2;
            panelParams.height = panelHeight3;
            panelParams.gravity = 81;
            panelParams.topMargin = 0;
            panelParams.bottomMargin = panelBottom2;
            this.bottomPanel.setLayoutParams(panelParams);
            panelBlurParams.width = panelWidth2;
            panelBlurParams.height = panelHeight3;
            panelBlurParams.gravity = panelParams.gravity;
            panelBlurParams.topMargin = 0;
            panelBlurParams.bottomMargin = panelBottom2;
            this.panelBlur.setLayoutParams(panelBlurParams);
            this.videoBottomPx = height;
            this.panelTopPx = (height - panelBottom2) - panelHeight3;
            bubbleParams.topMargin = this.panelTopPx - NativeTheme.dp(getContext(), 27.0f);
            this.seekBubble.setLayoutParams(bubbleParams);
            loadingParams.topMargin = 0;
            loadingParams.gravity = 17;
            this.loadingPill.setLayoutParams(loadingParams);
        }
    }

    void relayoutForConfiguration() {
        cancelPortraitStageAnimation();
        post(new Runnable() {
            @Override // java.lang.Runnable
            public final void run() {
                if (PlayerOverlay.this.destroyed || PlayerOverlay.this.closing || PlayerOverlay.this.pipMode) {
                    return;
                }
                layoutStage();
                updateDrawerStage();
                maybeOpenPendingArAsk();
                PlayerOverlay.this.layoutChangedAt = System.currentTimeMillis();
                updateGestureExclusion();
                PlayerOverlay.this.postTutorialSync();
            }
        });
        scheduleLayoutSettle();
    }

    private void scheduleLayoutSettle() {
        final int generation = ++this.layoutGeneration;
        postDelayed(new Runnable() {
            @Override // java.lang.Runnable
            public final void run() {
                if (generation != PlayerOverlay.this.layoutGeneration || PlayerOverlay.this.destroyed || PlayerOverlay.this.closing || PlayerOverlay.this.pipMode) {
                    return;
                }
                layoutStage();
                maybeOpenPendingArAsk();
                PlayerOverlay.this.layoutChangedAt = System.currentTimeMillis();
                updateGestureExclusion();
                PlayerOverlay.this.postTutorialSync();
            }
        }, 180L);
    }

    @Override // android.view.View
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        this.layoutChangedAt = System.currentTimeMillis();
        if (w > h && this.openingTransition) {
            if (this.openingAnimator != null) {
                this.openingAnimator.cancel();
                this.openingAnimator = null;
            }
            this.openingTransition = false;
            setBackgroundColor(ViewCompat.MEASURED_STATE_MASK);
        }
        layoutStage();
        updateDrawerStage();
        maybeOpenPendingArAsk();
        startOpeningTransition();
        updateGestureExclusion();
        postTutorialSync();
        scheduleLayoutSettle();
    }

    private void startOpeningTransition() {
        int sourceTop;
        int sourceHeight;
        if (this.openingStarted || this.openingTransition || getWidth() > getHeight() || !(this.sourceView instanceof ImmersiveFeedView.ImmersivePageView)) {
            return;
        }
        int height = getHeight();
        int width = getWidth();
        if (height <= 0 || width <= 0) {
            return;
        }
        this.openingStarted = true;
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) this.videoStage.getLayoutParams();
        if (params == null) {
            return;
        }
        final int finalTop = params.topMargin;
        final int finalHeight = params.height;
        if (this.sourceView != null && this.sourceView.getHeight() > 0 && this.sourceView.getWidth() > 0) {
            int[] location = new int[2];
            this.sourceView.getLocationOnScreen(location);
            int[] own = new int[2];
            getLocationOnScreen(own);
            int sourceTop2 = Math.max(0, location[1] - own[1]);
            int sourceHeight2 = Math.min(height, this.sourceView.getHeight());
            sourceTop = sourceTop2;
            sourceHeight = sourceHeight2;
        } else {
            sourceTop = 0;
            sourceHeight = height;
        }
        int sourceTop3 = finalHeight + 4;
        if (sourceHeight <= sourceTop3) {
            return;
        }
        this.openingTransition = true;
        setBackgroundColor(0);
        layoutVideoPlayerFillStage();
        params.topMargin = sourceTop;
        params.height = sourceHeight;
        this.videoStage.setLayoutParams(params);
        bringChildToFront(this.videoStage);
        this.contentHost.setAlpha(0.0f);
        this.bottomPanel.setAlpha(0.0f);
        this.playButton.setAlpha(0.0f);
        this.danmaku.setAlpha(0.0f);
        this.dim.setAlpha(0.0f);
        final int startTop = sourceTop;
        final int startHeight = sourceHeight;
        ValueAnimator animator = ValueAnimator.ofFloat(0.0f, 1.0f);
        animator.setDuration(460L);
        animator.setInterpolator(new DecelerateInterpolator(1.6f));
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda54
            @Override // android.animation.ValueAnimator.AnimatorUpdateListener
            public final void onAnimationUpdate(ValueAnimator valueAnimator) {
                this.f$0.lambda$startOpeningTransition$16(startTop, finalTop, startHeight, finalHeight, valueAnimator);
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay.3
            @Override // android.animation.AnimatorListenerAdapter, android.animation.Animator.AnimatorListener
            public void onAnimationEnd(Animator animation) {
                PlayerOverlay.this.openingTransition = false;
                PlayerOverlay.this.openingAnimator = null;
                if (PlayerOverlay.this.closing) {
                    return;
                }
                PlayerOverlay.this.layoutStage();
                PlayerOverlay.this.contentHost.setAlpha(1.0f);
                PlayerOverlay.this.setBackgroundColor(ViewCompat.MEASURED_STATE_MASK);
                PlayerOverlay.this.bringChildToFront(PlayerOverlay.this.contentHost);
                PlayerOverlay.this.bringChildToFront(PlayerOverlay.this.bottomPanel);
                PlayerOverlay.this.bringChildToFront(PlayerOverlay.this.seekBubble);
                PlayerOverlay.this.danmaku.setAlpha(1.0f);
                PlayerOverlay.this.dim.setAlpha(0.0f);
                if (PlayerOverlay.this.controlsVisible) {
                    PlayerOverlay.this.showControls();
                }
                PlayerOverlay.this.updatePlayState(PlayerOverlay.this.engine.isPlaying());
                PlayerOverlay.this.postTutorialSync();
            }
        });
        this.openingAnimator = animator;
        animator.start();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$startOpeningTransition$16(int startTop, int finalTop, int startHeight, int finalHeight, ValueAnimator animation) {
        float t = animation.getAnimatedFraction();
        FrameLayout.LayoutParams value = (FrameLayout.LayoutParams) this.videoStage.getLayoutParams();
        value.topMargin = Math.round(startTop + ((finalTop - startTop) * t));
        value.height = Math.round(startHeight + ((finalHeight - startHeight) * t));
        this.videoStage.setLayoutParams(value);
        this.contentHost.setAlpha(t);
    }

    void start() {
        this.started = true;
        updateDockBlurSource();
        PlaybackSession.attach(getContext(), this.engine.player(), this.item);
        requestDanmakuFrameRate();
        setAlpha(1.0f);
        this.contentHost.setAlpha(1.0f);
        this.bottomPanel.setVisibility(this.controlsVisible ? 0 : 8);
        this.bottomPanel.setAlpha(this.controlsVisible ? 1.0f : 0.0f);
        this.panelBlur.setVisibility(8);
        setBackgroundColor(ViewCompat.MEASURED_STATE_MASK);
        if (!this.progressTicking) {
            this.progressTicking = true;
            this.lastRenderedProgress = -1L;
            Choreographer.getInstance().postFrameCallback(this.progressTicker);
        }
        if (!this.handedOff) {
            this.main.postDelayed(new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda18
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$start$17();
                }
            }, 250L);
        }
        postTutorialSync();
    }

    private void postTutorialSync() {
        if (this.main == null) {
            return;
        }
        this.main.removeCallbacks(this.guideCheckRunnable);
        if (this.closing || this.destroyed) {
            return;
        }
        this.main.post(this.guideCheckRunnable);
    }

    private int currentTutorialMode() {
        int width = getWidth();
        int height = getHeight();
        boolean landscape = (width > 0 && height > 0) ? width > height : isLandscapeRequested();
        if (landscape) {
            return TUTORIAL_MODE_LANDSCAPE;
        }
        if (this.portraitStageAnimating) {
            return this.portraitStageTarget >= 0.5f ? TUTORIAL_MODE_FULL : TUTORIAL_MODE_HALF;
        }
        if (this.portraitFullscreen) {
            return TUTORIAL_MODE_FULL;
        }
        return TUTORIAL_MODE_HALF;
    }

    private void detachActiveTutorialView() {
        if (this.activeCoach != null) {
            PlayerFullscreenCoachView coach = this.activeCoach;
            this.activeCoach = null;
            removeView(coach);
        }
        if (this.activeGuide != null) {
            PlayerVisualGuideView guide = this.activeGuide;
            this.activeGuide = null;
            removeView(guide);
        }
        updateTutorialLayerPriority();
    }

    /**
     * Player onboarding must sit above the shared bottom drawer peek. The drawer
     * is a sibling of this overlay in the activity root, so raising the whole
     * player overlay while a tutorial is attached keeps every tutorial page on
     * the topmost visual and touch layer.
     */
    private void updateTutorialLayerPriority() {
        boolean active = this.activeCoach != null || this.activeGuide != null;
        float target = active ? NativeTheme.dp(getContext(), TUTORIAL_LAYER_ELEVATION_DP) : 0f;
        if (Math.abs(getElevation() - target) > 0.01f) {
            setElevation(target);
        }
        if (active) bringActiveTutorialToFront();
    }

    private void bringActiveTutorialToFront() {
        if (this.activeCoach != null) {
            this.activeCoach.bringToFront();
        } else if (this.activeGuide != null) {
            this.activeGuide.bringToFront();
        }
    }

    /**
     * Tutorials are bound to the exact player mode they explain and are entered
     * immediately when that mode starts. No delayed checks are used, so a quick
     * swipe-enter then swipe-back can never surface a fullscreen / landscape
     * tutorial over the half-screen player.
     */
    private void syncTutorialForState() {
        if (this.main != null) {
            this.main.removeCallbacks(this.guideCheckRunnable);
        }
        if (this.closing || this.destroyed || this.pipMode) {
            return;
        }
        if (this.openingTransition) {
            return;
        }
        if (getWidth() <= 0 || getHeight() <= 0 || getWindowToken() == null || !isAttachedToWindow()) {
            return;
        }
        int mode = currentTutorialMode();
        if (this.activeCoach != null) {
            int phase = this.activeCoach.getPhase();
            boolean fullOrLandscape = mode == TUTORIAL_MODE_FULL || mode == TUTORIAL_MODE_LANDSCAPE;
            boolean valid = ((phase == PlayerFullscreenCoachView.PHASE_GENERAL
                    || phase == PlayerFullscreenCoachView.PHASE_AR_ASK) && fullOrLandscape)
                || (phase == PlayerFullscreenCoachView.PHASE_LANDSCAPE_SWIPE
                    && mode == TUTORIAL_MODE_LANDSCAPE);
            if (!valid) {
                detachActiveTutorialView();
            }
        }
        if (this.activeGuide != null && mode != TUTORIAL_MODE_HALF) {
            detachActiveTutorialView();
        }
        if (this.activeCoach != null || this.activeGuide != null) {
            updateTutorialLayerPriority();
            return;
        }
        updateTutorialLayerPriority();
        if (this.askDrawerActive || this.arAskHalfScreenPending) {
            return;
        }
        SharedPreferences prefs = NativeTheme.prefs(getContext());
        if (mode == TUTORIAL_MODE_HALF) {
            if (!prefs.getBoolean(PREF_GUIDE_EDGE, false)) {
                showGuide(PlayerVisualGuideView.TYPE_EDGE_SWIPE, false);
                return;
            }
        } else {
            if (!prefs.getBoolean(PREF_GUIDE_FULLSCREEN, false)) {
                showCoach(PlayerFullscreenCoachView.PHASE_GENERAL);
                return;
            }
            if (!prefs.getBoolean(PREF_GUIDE_AR, false)) {
                showCoach(PlayerFullscreenCoachView.PHASE_AR_ASK);
                return;
            }
            if (mode == TUTORIAL_MODE_LANDSCAPE && !prefs.getBoolean(PREF_GUIDE_LANDSCAPE, false)) {
                showCoach(PlayerFullscreenCoachView.PHASE_LANDSCAPE_SWIPE);
                return;
            }
        }
        resumeAfterTutorial();
    }

    private void pauseForTutorial() {
        if (this.tutorialPaused) return;
        this.tutorialPaused = true;
        // Include a still-loading first video so it cannot start playing behind
        // the tutorial when its media source finishes preparing.
        this.tutorialWasPlaying = this.engine.isPlaying() || this.engine.isWantPlay()
            || (!this.profilePaused && !this.mediaRequested && !this.errorMode);
        this.engine.pause();
    }

    private void clearTutorialPause() {
        this.tutorialPaused = false;
        this.tutorialWasPlaying = false;
    }

    private void resumeAfterTutorial() {
        if (!this.tutorialPaused) return;
        boolean resume = this.tutorialWasPlaying;
        clearTutorialPause();
        if (!resume || this.closing || this.destroyed || this.pipMode) return;
        if (this.profilePaused) {
            this.profileWasPlaying = true;
            return;
        }
        if (this.activeGuide != null || this.activeCoach != null) return;
        this.engine.play();
    }

    private void showCoach(int phase) {
        if (this.activeCoach != null || this.activeGuide != null || this.closing || this.destroyed) return;
        pauseForTutorial();
        PlayerFullscreenCoachView coach = new PlayerFullscreenCoachView(getContext(), phase,
            new PlayerFullscreenCoachView.Listener() {
                @Override
                public void onDone(PlayerFullscreenCoachView view) {
                    handleCoachDismissed(view);
                }
            });
        this.activeCoach = coach;
        addView(coach, new FrameLayout.LayoutParams(-1, -1));
        coach.setElevation(NativeTheme.dp(getContext(), 60.0f));
        bringChildToFront(coach);
        updateTutorialLayerPriority();
    }

    private void handleCoachDismissed(PlayerFullscreenCoachView coach) {
        if (coach == null || this.activeCoach != coach) return;
        this.activeCoach = null;
        removeView(coach);
        updateTutorialLayerPriority();
        SharedPreferences prefs = NativeTheme.prefs(getContext());
        prefs.edit().putBoolean(prefKeyForCoachPhase(coach.getPhase()), true).apply();
        // Next frame: avoid mutating the view tree while the old coach handles its touch.
        postTutorialSync();
    }

    private static String prefKeyForCoachPhase(int phase) {
        if (phase == PlayerFullscreenCoachView.PHASE_GENERAL) return PREF_GUIDE_FULLSCREEN;
        if (phase == PlayerFullscreenCoachView.PHASE_AR_ASK) return PREF_GUIDE_AR;
        return PREF_GUIDE_LANDSCAPE;
    }

    private void showGuide(int type, boolean landscape) {
        if (this.activeGuide != null || this.activeCoach != null || this.closing || this.destroyed) return;
        pauseForTutorial();
        PlayerVisualGuideView guide = new PlayerVisualGuideView(getContext(), type, landscape,
            new PlayerVisualGuideView.Listener() {
                @Override
                public void onDismiss(PlayerVisualGuideView view) {
                    handleGuideDismissed(view);
                }
            });
        this.activeGuide = guide;
        addView(guide, new FrameLayout.LayoutParams(-1, -1));
        guide.setElevation(NativeTheme.dp(getContext(), 60.0f));
        bringChildToFront(guide);
        updateTutorialLayerPriority();
    }

    private void handleGuideDismissed(PlayerVisualGuideView view) {
        if (view == null || this.activeGuide != view) return;
        this.activeGuide = null;
        removeView(view);
        updateTutorialLayerPriority();
        SharedPreferences prefs = NativeTheme.prefs(getContext());
        if (view.getGuideType() == PlayerVisualGuideView.TYPE_FULLSCREEN) {
            prefs.edit().putBoolean(PREF_GUIDE_FULLSCREEN, true).apply();
        } else {
            prefs.edit().putBoolean(PREF_GUIDE_EDGE, true).apply();
        }
        postTutorialSync();
    }

    private void discardActiveGuide(boolean markSeen) {
        if (this.activeCoach != null) {
            PlayerFullscreenCoachView coach = this.activeCoach;
            this.activeCoach = null;
            removeView(coach);
            if (markSeen) {
                String key = prefKeyForCoachPhase(coach.getPhase());
                NativeTheme.prefs(getContext()).edit().putBoolean(key, true).apply();
            }
        }
        if (this.activeGuide != null) {
            PlayerVisualGuideView guide = this.activeGuide;
            this.activeGuide = null;
            removeView(guide);
            if (markSeen) {
                String key = guide.getGuideType() == PlayerVisualGuideView.TYPE_FULLSCREEN
                    ? PREF_GUIDE_FULLSCREEN : PREF_GUIDE_EDGE;
                NativeTheme.prefs(getContext()).edit().putBoolean(key, true).apply();
            }
        }
        updateTutorialLayerPriority();
        clearTutorialPause();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$start$17() {
        if (!this.destroyed) {
            VideoEngine.warmOne(getContext(), this.cookies);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    private void renderPlaybackProgress() {
        if (this.destroyed || this.closing || this.engine == null || this.scrubbing) {
            return;
        }
        if (!this.controlsVisible) {
            return;
        }
        long duration = this.durationMs;
        if (duration <= 0) {
            duration = this.engine.player().getDuration();
        }
        if (duration <= 0) {
            return;
        }
        this.durationMs = duration;
        long position = this.engine.player().getCurrentPosition();
        if (position < 0) {
            return;
        }
        long position2 = Math.min(position, duration);
        if (position2 == this.lastRenderedProgress) {
            return;
        }
        this.lastRenderedProgress = position2;
        this.wheel.setProgress(position2, duration);
        this.grid.setProgress(position2, duration);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void loadQuality(final int qn) {
        this.qualityQn = NativeTheme.clampQuality(qn);
        this.firstFrameRendered = false;
        this.loadToken++;
        final int token = this.loadToken;
        final boolean forceRefresh = this.forcePlayRefresh;
        this.forcePlayRefresh = false;
        this.connecting = true;
        this.mediaRequested = false;
        showLoading("1/5 获取播放地址");
        if (!forceRefresh && this.item.epId <= 0) {
            JSONObject fast = this.api.cachedPlayQuality(this.item, qn);
            if (fast != null) {
                Log.i("BiiBiiAgentStart", "fast cached play apply bvid=" + this.item.bvid + " qn=" + qn);
                lambda$loadQuality$19(token, fast);
                return;
            }
        }
        this.playbackPool.execute(new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda48
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$loadQuality$20(qn, forceRefresh, token);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$loadQuality$20(int qn, boolean forceRefresh, final int token) {
        JSONObject result;
        try {
            result = this.item.epId > 0 ? this.extras.playPgc(this.item.epId, this.item.bvid, this.item.cid, qn) : this.api.playQuality(this.item.bvid, this.item.cid, qn, forceRefresh);
        } catch (Throwable failed) {
            result = null;
        }
        final JSONObject value = result;
        this.main.post(new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda6
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$loadQuality$19(token, value);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$loadQuality$19(int token, JSONObject value) {
        int actualQn;
        if (this.destroyed || token != this.loadToken) {
            return;
        }
        if (value == null || !value.optBoolean("ok", false)) {
            if (value != null && value.optBoolean("network", false) && this.networkRetry < 1) {
                this.networkRetry++;
                this.connecting = true;
                showLoading("1/5 获取播放地址");
                this.main.postDelayed(new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda5
                    @Override // java.lang.Runnable
                    public final void run() {
                        this.f$0.lambda$loadQuality$18();
                    }
                }, 250L);
                return;
            }
            this.connecting = false;
            showError("主播放链路失败\n轻点重试");
            return;
        }
        this.networkRetry = 0;
        String url = value.optString("url", value.optString("remote", ""));
        String audio = value.optString(MimeTypes.BASE_TYPE_AUDIO, "");
        String backup = value.optString("backup", "");
        String audioBackup = value.optString("audioBackup", "");
        if ((actualQn = value.optInt("quality", 0)) > 0) {
            this.qualityQn = NativeTheme.clampQuality(actualQn);
        }
        JSONArray availableQn = value.optJSONArray("availableQn");
        if (availableQn != null && availableQn.length() > 0) {
            this.availableQualities.clear();
            for (int i = 0; i < availableQn.length(); i++) {
                int valueQn = availableQn.optInt(i, 0);
                if (valueQn > 0 && valueQn <= 116 && !this.availableQualities.contains(Integer.valueOf(valueQn))) {
                    this.availableQualities.add(Integer.valueOf(valueQn));
                }
            }
        }
        if (!value.optString("title", "").isEmpty()) {
            this.item.title = value.optString("title");
        }
        if (!value.optString("owner", "").isEmpty()) {
            this.item.owner = value.optString("owner");
        }
        if (url.isEmpty()) {
            return;
        }
        long playbackCid = value.optLong(CmcdConfiguration.KEY_CONTENT_ID, 0L);
        if (playbackCid > 0 && playbackCid != this.item.cid) {
            Log.i("BiiBiiAgent", "danmaku cid " + this.item.cid + " -> " + playbackCid + " bvid=" + this.item.bvid);
            appendDanmakuLog("播放接口返回 CID=" + playbackCid);
            this.item.cid = playbackCid;
            this.cidResolveAttempts = 0;
            this.missingCidReported = false;
        }
        if (this.item.cid > 0) {
            this.danmaku.load(this.item.cid);
        } else {
            ensureDanmakuLoaded();
        }
        long startMs = this.initialStartMs;
        if (this.started && this.engine.player().getDuration() > 0) {
            startMs = this.engine.player().getCurrentPosition();
        }
        Log.i("BiiBiiAgentStart", "start cid=" + this.item.cid + " at=" + startMs + " started=" + this.started);
        this.mediaRequested = true;
        this.engine.load(url, backup, audio, audioBackup, !this.profilePaused && !this.tutorialPaused, false, this.loopOn, startMs, value);
        if (this.detailView != null) {
            this.detailView.setPlaybackState(this.qualityQn, this.danmakuOn, this.loopOn);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$loadQuality$18() {
        loadQuality(this.qualityQn);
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

    private Activity activity() {
        for (Context current = getContext(); current != null; current = ((ContextWrapper) current).getBaseContext()) {
            if (current instanceof Activity) {
                return (Activity) current;
            }
            if (!(current instanceof ContextWrapper)) {
                return null;
            }
        }
        return null;
    }

    private boolean inEdgeGestureLane(float x) {
        float edge = NativeTheme.dp(getContext(), EDGE_LANE_DP);
        float width = Math.max(1, getWidth());
        return x < edge || x > width - edge;
    }

    private boolean inModeSwipeLane(float x) {
        float width = Math.max(1, getWidth());
        return x < width * 0.25f || x > width * 0.75f;
    }

    private boolean canStartScrub(float startX) {
        if (!this.portraitFullscreen && !this.landscapeStage) {
            return this.videoBottomPx <= 0 || this.touchStartY <= this.videoBottomPx;
        }
        if (!this.portraitFullscreen) {
            return true;
        }
        float width = Math.max(1, getWidth());
        return startX > 0.2f * width && startX < 0.8f * width;
    }

    private void enterPortraitFullscreen() {
        if (this.portraitFullscreen) {
            return;
        }
        if (this.landscapeStage) {
            animatePortraitStageTo(0.0f);
            return;
        }
        this.engine.setFitMode();
        hideSystemBars();
        Log.d(TAG, "enter fs");
        animatePortraitStageTo(1.0f);
        performHapticFeedback(4);
        // Show the fullscreen tutorial right away, before the user can swipe back.
        syncTutorialForState();
    }

    private void exitPortraitFullscreen() {
        if (!this.portraitFullscreen) {
            return;
        }
        Log.d(TAG, "exit fs");
        this.portraitFullscreenReturnDrag = false;
        applyHalfScreenBars();
        animatePortraitStageTo(0.0f);
        performHapticFeedback(4);
    }

    private void updateGestureExclusion() {
        NativeTheme.allowSystemEdgeGestures(this);
    }

    private void cancelBackdropResume() {
        if (this.backdropResumeRunnable != null) {
            this.main.removeCallbacks(this.backdropResumeRunnable);
            this.backdropResumeRunnable = null;
        }
    }

    private void beginPortraitStageMotion() {
        cancelBackdropResume();
        if (this.videoBackdrop != null) {
            // Freeze the blurred backdrop on its last frame while the stage moves:
            // a TextureView.getBitmap readback mid-gesture blocks the UI thread.
            this.videoBackdrop.setCaptureEnabled(false);
        }
        if (this.dockBlur != null) {
            // The dock backdrop software-draws the whole comments page every 30ms;
            // pause it while the page is sliding/fading out.
            this.dockBlur.setCapturePaused(true);
        }
    }

    private void scheduleBackdropCaptureResume(long delay) {
        cancelBackdropResume();
        this.backdropResumeRunnable = new Runnable() {
            @Override
            public void run() {
                if (PlayerOverlay.this.backdropResumeRunnable != this) {
                    return;
                }
                PlayerOverlay.this.backdropResumeRunnable = null;
                if (PlayerOverlay.this.destroyed || PlayerOverlay.this.closing || PlayerOverlay.this.pipMode) {
                    return;
                }
                PlayerOverlay.this.updateBackdropCapture();
                if (PlayerOverlay.this.dockBlur != null && !PlayerOverlay.this.portraitFullscreen
                    && !PlayerOverlay.this.landscapeStage) {
                    PlayerOverlay.this.dockBlur.setCapturePaused(false);
                }
            }
        };
        this.main.postDelayed(this.backdropResumeRunnable, delay);
    }

    private void positionPortraitPanelsForSettle(int width, int height, boolean full) {
        int panelHeight = NativeTheme.dp(getContext(), 100.0f);
        int panelWidth = progressPanelWidth(width, false);
        int halfPanelTop = ((this.statusInset + baseVideoHeight()) - panelHeight) - NativeTheme.dp(getContext(), 8.0f);
        int fullPanelTop = ((height - NativeTheme.dp(getContext(), 18.0f)) - this.navInset) - panelHeight;
        int panelTop = full ? fullPanelTop : halfPanelTop;
        FrameLayout.LayoutParams panelParams = (FrameLayout.LayoutParams) this.bottomPanel.getLayoutParams();
        if (panelParams.width != panelWidth || panelParams.height != panelHeight || panelParams.gravity != 49
            || panelParams.topMargin != panelTop || panelParams.bottomMargin != 0) {
            panelParams.width = panelWidth;
            panelParams.height = panelHeight;
            panelParams.gravity = 49;
            panelParams.topMargin = panelTop;
            panelParams.bottomMargin = 0;
            this.bottomPanel.setLayoutParams(panelParams);
        }
        FrameLayout.LayoutParams panelBlurParams = (FrameLayout.LayoutParams) this.panelBlur.getLayoutParams();
        if (panelBlurParams.width != panelWidth || panelBlurParams.height != panelHeight || panelBlurParams.gravity != 49
            || panelBlurParams.topMargin != panelTop || panelBlurParams.bottomMargin != 0) {
            panelBlurParams.width = panelWidth;
            panelBlurParams.height = panelHeight;
            panelBlurParams.gravity = 49;
            panelBlurParams.topMargin = panelTop;
            panelBlurParams.bottomMargin = 0;
            this.panelBlur.setLayoutParams(panelBlurParams);
        }
        FrameLayout.LayoutParams bubbleParams = (FrameLayout.LayoutParams) this.seekBubble.getLayoutParams();
        int bubbleTop = panelTop - NativeTheme.dp(getContext(), 27.0f);
        if (bubbleParams.topMargin != bubbleTop) {
            bubbleParams.topMargin = bubbleTop;
            this.seekBubble.setLayoutParams(bubbleParams);
        }
        this.panelTopPx = panelTop;
        this.videoBottomPx = full ? height : this.statusInset + baseVideoHeight();
    }

    private void applyPortraitStageFraction(float fraction) {
        int width = getWidth();
        int height = getHeight();
        if (width > height || width <= 0 || height <= 0) {
            return;
        }
        float f = Math.max(0.0f, Math.min(1.0f, fraction));
        this.portraitStageFraction = f;
        boolean moving = this.portraitStageAnimating || this.sidePullLandscape
            || this.portraitFullscreenReturnDrag || (f > 0.0005f && f < 0.9995f);
        if (moving) {
            beginPortraitStageMotion();
        }
        int videoHeight = baseVideoHeight();
        int stageTop = Math.round(this.statusInset * (1.0f - f));
        int stageHeight = Math.round(videoHeight + ((height - videoHeight) * f));
        FrameLayout.LayoutParams stageParams = (FrameLayout.LayoutParams) this.videoStage.getLayoutParams();
        if (stageParams.topMargin != stageTop || stageParams.height != stageHeight) {
            stageParams.topMargin = stageTop;
            stageParams.height = stageHeight;
            this.videoStage.setLayoutParams(stageParams);
        }
        layoutVideoDim(width, stageHeight);
        layoutVideoPlayerForStage(width, height, stageHeight);
        if (this.videoBackdrop != null) {
            float ratio = (stageTop + stageHeight) / (float) Math.max(1, height);
            this.videoBackdrop.setPivotY(0.0f);
            this.videoBackdrop.setScaleY(Math.max(0.001f, Math.min(1.0f, ratio)));
        }
        if (this.chatDrawer != null && moving) {
            this.chatDrawer.setStageHiddenFraction(f);
        }
        if (f < 0.9995f) {
            int contentTop = this.statusInset + videoHeight;
            int contentHeight = Math.max(0, (height - this.statusInset) - videoHeight);
            FrameLayout.LayoutParams contentParams = (FrameLayout.LayoutParams) this.contentHost.getLayoutParams();
            if (contentParams.width != -1 || contentParams.topMargin != contentTop
                || contentParams.height != contentHeight || this.contentHost.getVisibility() != 0) {
                contentParams.width = -1;
                contentParams.topMargin = contentTop;
                contentParams.height = contentHeight;
                this.contentHost.setLayoutParams(contentParams);
                this.contentHost.setVisibility(0);
            }
            this.contentHost.setTranslationY((height - contentTop) * f);
            this.contentHost.setAlpha(Math.max(0.0f, 1.0f - f));
        }
        int panelHeight = NativeTheme.dp(getContext(), 100.0f);
        int halfPanelTop = ((this.statusInset + videoHeight) - panelHeight) - NativeTheme.dp(getContext(), 8.0f);
        int fullPanelTop = ((height - NativeTheme.dp(getContext(), 18.0f)) - this.navInset) - panelHeight;
        this.panelTopPx = Math.round(halfPanelTop + ((fullPanelTop - halfPanelTop) * f));
        this.videoBottomPx = stageTop + stageHeight;
        if (this.bottomPanel.getVisibility() != 8) {
            this.bottomPanel.setVisibility(8);
        }
        if (this.panelBlur.getVisibility() != 8) {
            this.panelBlur.setVisibility(8);
        }
    }

    private void cancelPortraitStageAnimation() {
        ValueAnimator animator = this.portraitStageAnimator;
        this.portraitStageAnimator = null;
        this.portraitStageAnimating = false;
        if (animator != null) {
            animator.removeAllListeners();
            animator.removeAllUpdateListeners();
            animator.cancel();
        }
    }

    private float portraitStageTravel() {
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) {
            return 1.0f;
        }
        int videoHeight = baseVideoHeight();
        return Math.max(1.0f, (height - this.statusInset) - videoHeight);
    }

    private float portraitStageProgressFor(float downwardDy) {
        return Math.max(0.0f, Math.min(1.0f, downwardDy / portraitStageTravel()));
    }

    private void animatePortraitStageTo(float target) {
        if (getWidth() <= 0 || getHeight() <= 0) {
            return;
        }
        cancelPortraitStageAnimation();
        float start = this.portraitStageFraction;
        final float end = Math.max(0.0f, Math.min(1.0f, target));
        this.portraitStageTarget = end;
        Log.d(TAG, "stage anim start=" + start + " end=" + end);
        if (Math.abs(end - start) < 0.001f) {
            settlePortraitStage(end);
            return;
        }
        this.portraitStageAnimating = true;
        beginPortraitStageMotion();
        ValueAnimator animator = ValueAnimator.ofFloat(start, end);
        animator.setDuration(Math.max(150, Math.round((Math.abs(end - start) * 220.0f) + 150.0f)));
        animator.setInterpolator(new PathInterpolator(0.2f, 0.0f, 0.0f, 1.0f));
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda1
            @Override // android.animation.ValueAnimator.AnimatorUpdateListener
            public final void onAnimationUpdate(ValueAnimator valueAnimator) {
                this.f$0.lambda$animatePortraitStageTo$23(valueAnimator);
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay.4
            @Override // android.animation.AnimatorListenerAdapter, android.animation.Animator.AnimatorListener
            public void onAnimationEnd(Animator animation) {
                if (PlayerOverlay.this.portraitStageAnimator != animation) {
                    return;
                }
                PlayerOverlay.this.portraitStageAnimator = null;
                PlayerOverlay.this.settlePortraitStage(end);
            }
        });
        this.portraitStageAnimator = animator;
        animator.start();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$animatePortraitStageTo$23(ValueAnimator a) {
        applyPortraitStageFraction(((Float) a.getAnimatedValue()).floatValue());
    }

    private void snapPortraitStageToStable() {
        this.sidePullLandscape = false;
        this.sidePullProgress = 0.0f;
        this.contentSwipePending = false;
        if (this.portraitStageAnimating) {
            float target = this.portraitStageTarget >= 0.5f ? 1.0f : 0.0f;
            Log.d(TAG, "stage snap from anim f=" + this.portraitStageFraction + " to=" + target);
            cancelPortraitStageAnimation();
            settlePortraitStage(target);
        } else if (this.portraitStageFraction > 0.001f && this.portraitStageFraction < 0.999f) {
            float target = this.portraitStageFraction >= 0.5f ? 1.0f : 0.0f;
            Log.d(TAG, "stage snap from fraction f=" + this.portraitStageFraction + " to=" + target);
            settlePortraitStage(target);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void settlePortraitStage(float target) {
        this.portraitStageAnimator = null;
        this.portraitStageAnimating = false;
        this.portraitFullscreenReturnDrag = false;
        this.sidePullLandscape = false;
        this.sidePullProgress = 0.0f;
        this.contentSwipePending = false;
        boolean full = target >= 0.5f;
        this.portraitFullscreen = full;
        this.portraitStageTarget = full ? 1.0f : 0.0f;
        this.portraitStageFraction = full ? 1.0f : 0.0f;
        Log.d(TAG, "stage settle fs=" + full);
        cancelBackdropResume();
        int width = getWidth();
        int height = getHeight();
        updateFullscreenButton();
        this.videoStage.setTranslationY(0.0f);
        if (full) {
            hideSystemBars();
        } else {
            this.controlsVisible = false;
            this.seekBubble.setVisibility(8);
            applyHalfScreenBars();
        }
        applyPortraitStageFraction(full ? 1.0f : 0.0f);
        if (width > 0 && height > 0 && width <= height) {
            positionPortraitPanelsForSettle(width, height, full);
        }
        this.contentHost.setVisibility(full ? 8 : 0);
        if (!full) {
            this.contentHost.setAlpha(1.0f);
            this.contentHost.setTranslationY(0.0f);
        }
        updateGestureExclusion();
        this.bottomPanel.setVisibility(this.controlsVisible ? 0 : 8);
        this.panelBlur.setVisibility(8);
        this.bottomPanel.setAlpha(this.controlsVisible ? 1.0f : 0.0f);
        if (this.videoBackdrop != null) {
            this.videoBackdrop.setFrameIntervalMs(full ? 120L : 160L);
        }
        scheduleBackdropCaptureResume(120L);
        updateSideLyingToggle();
        applyPlayButtonState(this.engine.isPlaying());
        syncTutorialForState();
        maybeOpenPendingArAsk();
    }

    private void enterLandscape() {
        Activity host = activity();
        if (host == null || this.landscapeStage) {
            return;
        }
        this.videoStage.setTranslationY(0.0f);
        resetPull();
        host.setRequestedOrientation(0);
        hideSystemBars();
        performHapticFeedback(4);
    }

    private void returnToHalfScreen() {
        Activity host = activity();
        if (host == null) {
            return;
        }
        if (host instanceof MainActivity) {
            ((MainActivity) host).armPlayerLandscapeSuppression();
        }
        this.portraitFullscreen = false;
        this.landscapeReturnDrag = false;
        updateFullscreenButton();
        this.videoStage.setTranslationY(0.0f);
        resetPull();
        host.setRequestedOrientation(1);
        applyHalfScreenBars();
        performHapticFeedback(4);
        maybeOpenPendingArAsk();
    }

    private void applyHalfScreenBars() {
        Activity host = activity();
        if (host == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = host.getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.statusBars());
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_DEFAULT);
            }
            return;
        }
        host.getWindow().getDecorView().setSystemUiVisibility(4);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void hideSystemBars() {
        Activity host = activity();
        if (host == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = host.getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.statusBars());
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_DEFAULT);
                return;
            }
            return;
        }
        host.getWindow().getDecorView().setSystemUiVisibility(4);
    }

    private void showSystemBars() {
        Activity host = activity();
        if (host == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = host.getWindow().getInsetsController();
            if (controller != null) {
                controller.show(WindowInsets.Type.systemBars());
            }
        } else {
            host.getWindow().getDecorView().setSystemUiVisibility(0);
        }
        NativeTheme.applySystemBars(host);
    }

    private float currentBrightness() {
        Activity host = activity();
        if (host != null) {
            float value = host.getWindow().getAttributes().screenBrightness;
            if (value > 0.01f) {
                return Math.max(0.04f, Math.min(1.0f, value));
            }
        }
        try {
            return Math.max(0.04f, Math.min(1.0f,
                Settings.System.getInt(getContext().getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128) / 255.0f));
        } catch (Throwable th) {
            return 0.5f;
        }
    }

    private void finishLandscapeVolume() {
        AudioManager audio = audioManager();
        if (audio != null) {
            int max = Math.max(1, audio.getStreamMaxVolume(3));
            int step = Math.max(0, Math.min(max, Math.round(this.landscapeVolumeTarget * max)));
            if (step != audio.getStreamVolume(3)) {
                audio.setStreamVolume(3, step, 0);
            }
            this.engine.setVolume(1.0f);
            showLandscapeValue(Math.round((step * 100.0f) / max));
        }
        this.landscapeVolumeChanged = false;
    }

    private void showLandscapeValue(int value) {
        if (this.landscapeValue == null) {
            return;
        }
        this.landscapeValue.setText(String.valueOf(Math.max(0, Math.min(100, value))));
        this.landscapeValue.setVisibility(0);
        this.landscapeValue.setAlpha(1.0f);
        this.landscapeValue.bringToFront();
        this.main.removeCallbacks(this.landscapeValueHider);
        this.main.postDelayed(this.landscapeValueHider, 900L);
    }

    private void applyBrightness(float value) {
        float clamped = Math.max(0.04f, Math.min(1.0f, value));
        Activity host = activity();
        if (host == null) {
            return;
        }
        WindowManager.LayoutParams params = host.getWindow().getAttributes();
        params.screenBrightness = clamped;
        host.getWindow().setAttributes(params);
    }

    private void clearVideoBrightness() {
        Activity host = activity();
        if (host == null) {
            return;
        }
        try {
            WindowManager.LayoutParams params = host.getWindow().getAttributes();
            params.screenBrightness = -1.0f;
            host.getWindow().setAttributes(params);
        } catch (Throwable ignored) {
        }
    }

    private AudioManager audioManager() {
        return (AudioManager) getContext().getSystemService(MimeTypes.BASE_TYPE_AUDIO);
    }

    private String speedLabel() {
        return this.playbackSpeed == 1.0f ? "1.0x" : this.playbackSpeed + "x";
    }

    private void togglePlay() {
        if (this.engine.isPlaying()) {
            this.engine.pause();
        } else {
            this.engine.play();
        }
        updatePlayState(this.engine.isPlaying());
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void updatePlayState(boolean playing) {
        applyPlayButtonState(playing);
        if (playing != this.lastPlaybackPlaying) {
            this.lastPlaybackPlaying = playing;
            if (playing) {
                if (this.controlsVisible && !this.scrubbing) {
                    this.main.removeCallbacks(this.hideControlsRunnable);
                    this.main.postDelayed(this.hideControlsRunnable, 4200L);
                    return;
                }
                return;
            }
            this.main.removeCallbacks(this.hideControlsRunnable);
        }
    }

    private boolean isPlaybackLoading() {
        return this.connecting || !this.firstFrameRendered || this.engine.player().getPlaybackState() == 2;
    }

    private void applyPlayButtonState(boolean playing) {
        boolean loading = isPlaybackLoading();
        boolean ended = !loading && this.engine != null
                && this.engine.player().getPlaybackState() == Player.STATE_ENDED
                && !this.engine.isWantPlay();
        this.playButton.setEnded(ended);
        this.playButton.setPlaying(playing);
        FrostedGlyphView frostedGlyphView = this.playButton;
        float f = 0.0f;
        if (!loading && (!playing || ended)) {
            f = 1.0f;
        }
        frostedGlyphView.setAlpha(f);
        this.playButton.setClickable((loading || playing) ? false : true);
        this.playButton.setContentDescription(ended ? "重新播放" : "播放/暂停");
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void updateLoadingState() {
        if (this.errorMode) {
            return;
        }
        if (this.scrubbing) {
            hideLoading();
            return;
        }
        int state = this.engine.player().getPlaybackState();
        MediaProxy.NetworkSnapshot snapshot = MediaProxy.get(getContext()).snapshot(this.engine.currentVideoUrl(), this.engine.currentAudioUrl());
        int step = loadingStep(state, snapshot);
        if (step == 0) {
            hideLoading();
            return;
        }
        boolean networkStage = step == LoadingStatusView.STEP_CONNECT || step == LoadingStatusView.STEP_NETWORK;
        showLoading(LoadingStatusView.stageText(step, snapshot), networkStage ? LoadingStatusView.detailText(snapshot) : "");
    }

    private int loadingStep(int state, MediaProxy.NetworkSnapshot snapshot) {
        if (this.firstFrameRendered && state != 2 && !this.connecting) {
            return 0;
        }
        if (this.connecting && !this.mediaRequested) {
            return LoadingStatusView.STEP_RESOLVE;
        }
        if (snapshot.active) {
            if (state == 3 && !this.firstFrameRendered) {
                return LoadingStatusView.STEP_START;
            }
            if (snapshot.bytesSinceStart <= 0L && snapshot.threads > 0) {
                return LoadingStatusView.STEP_CONNECT;
            }
            return LoadingStatusView.STEP_NETWORK;
        }
        if (state == 2) {
            return LoadingStatusView.STEP_CONNECT;
        }
        if (state == 3 && !this.firstFrameRendered) {
            return LoadingStatusView.STEP_START;
        }
        if (this.connecting) {
            return LoadingStatusView.STEP_PREPARE;
        }
        return this.firstFrameRendered ? 0 : LoadingStatusView.STEP_CONNECT;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void showLoading(String text) {
        showLoading(text, "");
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void showLoading(String text, String detail) {
        this.errorMode = false;
        if (this.videoBackdrop != null) {
            this.videoBackdrop.setCaptureEnabled(true);
        }
        this.playButton.setAlpha(0.0f);
        this.playButton.setClickable(false);
        this.loadingSpinner.setVisibility(0);
        this.loadingError.setVisibility(8);
        this.loadingText.setMaxLines(1);
        this.loadingText.setTextColor(-1);
        this.loadingText.setText(text);
        this.loadingDetail.setText(detail);
        this.loadingDetail.setVisibility(detail == null || detail.isEmpty() ? 8 : 0);
        this.loadingPill.setClickable(false);
        this.loadingPill.setOnClickListener(null);
        if (!this.loadingVisible) {
            this.loadingPill.animate().cancel();
            this.loadingPill.setAlpha(1.0f);
            this.loadingPill.setVisibility(0);
            this.loadingPill.animate().alpha(1.0f).setDuration(140L).start();
            this.loadingVisible = true;
        }
    }

    private void beginDanmakuLog() {
        this.danmakuLogHidden = true;
        this.danmakuLogPanel.setVisibility(8);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void appendDanmakuLog(String message) {
    }

    private void retryDanmaku() {
        if (!this.danmakuOn || this.destroyed) {
            return;
        }
        appendDanmakuLog("手动重试弹幕加载");
        this.cidResolveAttempts = 0;
        this.cidResolveScheduled = false;
        this.missingCidReported = false;
        this.danmakuError.removeCallbacks(this.danmakuErrorHide);
        this.danmakuError.setVisibility(8);
        if (this.item.cid > 0) {
            this.danmaku.retry();
        } else {
            resolveDanmakuCid();
        }
    }

    private void ensureDanmakuLoaded() {
        if (!this.danmakuOn || this.destroyed) {
            return;
        }
        if (this.item.cid > 0) {
            appendDanmakuLog("使用 CID=" + this.item.cid + " 加载弹幕");
            this.cidResolveScheduled = false;
            this.cidResolveAttempts = 0;
            this.missingCidReported = false;
            this.danmaku.load(this.item.cid);
            return;
        }
        if (this.cidResolveScheduled || this.cidResolveInFlight) {
            return;
        }
        this.cidResolveScheduled = true;
        appendDanmakuLog("播放器暂无 CID，0.9 秒后解析");
        this.main.postDelayed(new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda16
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$ensureDanmakuLoaded$24();
            }
        }, 900L);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$ensureDanmakuLoaded$24() {
        this.cidResolveScheduled = false;
        if (this.destroyed || !this.danmakuOn) {
            return;
        }
        if (this.item.cid > 0) {
            this.danmaku.load(this.item.cid);
        } else {
            appendDanmakuLog("开始解析视频 CID");
            resolveDanmakuCid();
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void resolveDanmakuCid() {
        if (this.destroyed || !this.danmakuOn || this.cidResolveInFlight) {
            return;
        }
        if (this.item.cid > 0) {
            this.danmaku.load(this.item.cid);
            return;
        }
        final String bvid = this.item.bvid == null ? "" : this.item.bvid;
        if (bvid.isEmpty()) {
            appendDanmakuLog("缺少 BV 号，等待播放接口返回 CID");
            if (this.cidResolveAttempts < 3) {
                this.cidResolveAttempts++;
                this.main.postDelayed(new PlayerOverlay$$ExternalSyntheticLambda13(this), 1500L);
                return;
            } else {
                reportMissingDanmakuCid();
                return;
            }
        }
        this.cidResolveInFlight = true;
        appendDanmakuLog("第 " + (this.cidResolveAttempts + 1) + " 次通过分 P 接口解析 CID…");
        this.pool.execute(new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda14
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$resolveDanmakuCid$26(bvid);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$resolveDanmakuCid$26(String bvid) {
        final long cid = this.api.resolveCid(bvid);
        this.main.post(new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda22
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$resolveDanmakuCid$25(cid);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$resolveDanmakuCid$25(long cid) {
        this.cidResolveInFlight = false;
        if (this.destroyed || !this.danmakuOn) {
            return;
        }
        if (this.item.cid > 0) {
            this.danmaku.load(this.item.cid);
            return;
        }
        if (cid > 0) {
            appendDanmakuLog("解析到 CID=" + cid);
            this.item.cid = cid;
            this.cidResolveAttempts = 0;
            this.missingCidReported = false;
            this.danmaku.load(cid);
            return;
        }
        if (this.cidResolveAttempts < 2) {
            appendDanmakuLog("CID 解析失败，1.2 秒后重试");
            this.cidResolveAttempts++;
            this.main.postDelayed(new PlayerOverlay$$ExternalSyntheticLambda13(this), 1200L);
        } else {
            appendDanmakuLog("CID 多次解析失败，准备提示");
            reportMissingDanmakuCid();
        }
    }

    private void reportMissingDanmakuCid() {
        if (this.missingCidReported) {
            return;
        }
        this.missingCidReported = true;
        appendDanmakuLog("错误：暂时无法解析视频 CID");
        showDanmakuFailure("弹幕未能加载：暂时无法解析视频 CID");
    }

    private void showDanmakuFailure(String message) {
        if (!this.danmakuOn || getContext() == null) {
            return;
        }
        String text = message == null || message.length() == 0 ? "弹幕加载失败" : message;
        this.danmakuError.setText(text + "\n轻点重试");
        this.danmakuError.setVisibility(0);
        this.danmakuError.bringToFront();
        this.danmakuError.removeCallbacks(this.danmakuErrorHide);
        this.danmakuError.postDelayed(this.danmakuErrorHide, 7000L);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void showError(String message) {
        this.connecting = false;
        this.errorMode = true;
        this.loadingVisible = true;
        this.loadingPill.animate().cancel();
        this.loadingPill.setAlpha(1.0f);
        this.loadingPill.setVisibility(0);
        this.loadingSpinner.setVisibility(8);
        this.loadingError.setVisibility(0);
        this.loadingText.setMaxLines(3);
        this.loadingText.setTextColor(-1);
        this.loadingText.setText(message);
        this.loadingDetail.setVisibility(8);
        this.loadingPill.setClickable(true);
        this.loadingPill.setContentDescription(message);
        this.loadingPill.setOnClickListener(new View.OnClickListener() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda21
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$showError$29(view);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$showError$29(View v) {
        retryPlayback();
    }

    private void retryPlayback() {
        if (this.destroyed) {
            return;
        }
        this.networkRetry = 0;
        this.playbackRetry = 0;
        this.forcePlayRefresh = true;
        hideLoading();
        loadQuality(this.qualityQn);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void hideLoading() {
        this.errorMode = false;
        if (this.videoBackdrop != null && !this.closing && !this.destroyed) {
            this.videoBackdrop.setCaptureEnabled(true);
        }
        this.loadingSpinner.setVisibility(0);
        this.loadingError.setVisibility(8);
        this.loadingText.setMaxLines(1);
        this.loadingDetail.setVisibility(8);
        this.loadingPill.setClickable(false);
        this.loadingPill.setOnClickListener(null);
        if (!this.loadingVisible) {
            return;
        }
        this.loadingVisible = false;
        this.loadingPill.animate().alpha(0.0f).setDuration(160L).withEndAction(new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda9
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$hideLoading$30();
            }
        }).start();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$hideLoading$30() {
        if (!this.loadingVisible) {
            this.loadingPill.setVisibility(8);
        }
    }

    private ImageButton quickIcon(int resource) {
        ImageButton button = new ImageButton(getContext());
        button.setImageResource(resource);
        button.setBackgroundColor(0);
        button.setColorFilter(NativeTheme.foreground(getContext()));
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        button.setPadding(NativeTheme.dp(getContext(), 6.0f), NativeTheme.dp(getContext(), 6.0f), NativeTheme.dp(getContext(), 6.0f), NativeTheme.dp(getContext(), 6.0f));
        return button;
    }

    private TextView addQuickButton(ImageButton button, String labelText, String description, boolean enabled) {
        if (description != null) {
            button.setContentDescription(description);
        }
        LinearLayout column = new LinearLayout(getContext());
        column.setOrientation(1);
        column.setGravity(17);
        column.setClickable(enabled);
        column.setFocusable(enabled);
        button.setEnabled(enabled);
        button.setClickable(enabled);
        button.setFocusable(enabled);
        column.addView(button, new LinearLayout.LayoutParams(NativeTheme.dp(getContext(), 42.0f), NativeTheme.dp(getContext(), 42.0f)));
        TextView label = new TextView(getContext());
        label.setText(labelText);
        label.setTextSize(2, 12.0f);
        label.setTypeface(NativeTheme.bodyTypeface());
        label.setGravity(17);
        label.setTextColor(enabled ? NativeTheme.secondary(getContext()) : NativeTheme.tertiary(getContext()));
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(-2, -2);
        labelParams.topMargin = NativeTheme.dp(getContext(), 5.0f);
        column.addView(label, labelParams);
        if (enabled) {
            column.setOnClickListener(new View.OnClickListener() {
            final PlayerOverlay f$0 = PlayerOverlay.this;
            final ImageButton f$1 = button;
                @Override // android.view.View.OnClickListener
                public void onClick(View view) {
                    this.f$1.performClick();
                }
            });
        } else {
            column.setAlpha(0.55f);
        }
        this.quickBar.addView(column, new LinearLayout.LayoutParams(0, -1, 1.0f));
        return label;
    }

    private void updateQuickSideLying(boolean enabled) {
        if (this.quickSideLyingButton == null) {
            return;
        }
        this.quickSideLyingButton.setColorFilter(enabled ? -1 : NativeTheme.foreground(getContext()));
        this.quickSideLyingButton.setBackground(enabled
            ? NativeTheme.rounded(NativeTheme.ACCENT, NativeTheme.dp(getContext(), 21.0f))
            : null);
        if (this.quickSideLyingLabel != null) {
            this.quickSideLyingLabel.setTextColor(enabled ? NativeTheme.ACCENT : NativeTheme.secondary(getContext()));
        }
        this.quickSideLyingButton.setContentDescription(enabled ? "侧躺模式：开" : "侧躺模式：关");
    }

    private ImageButton createSideLyingToggle() {
        ImageButton button = new ImageButton(getContext());
        button.setBackgroundColor(0);
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int padding = NativeTheme.dp(getContext(), 9.0f);
        button.setPadding(padding, padding, padding, padding);
        button.setOnClickListener(new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                Haptics.tap(view);
                boolean next = !SideLyingMode.enabled(getContext());
                SideLyingMode.setEnabled(getContext(), next);
                updateSideLyingToggle();
            }
        });
        return button;
    }

    private void updateSideLyingToggle() {
        if (this.sideLyingToggle == null) {
            return;
        }
        boolean enabled = SideLyingMode.enabled(getContext());
        this.sideLyingToggle.setImageResource(enabled ? R.drawable.ic_side_lying_on : R.drawable.ic_side_lying_off);
        this.sideLyingToggle.setBackground(null);
        this.sideLyingToggle.setColorFilter(null);
        this.sideLyingToggle.setContentDescription(enabled ? "侧躺模式：开" : "侧躺模式：关");
        boolean show = !this.pipMode && !this.closing && !this.destroyed
            && (this.landscapeStage ? this.controlsVisible : !this.controlsVisible);
        this.sideLyingToggle.setVisibility(show ? 0 : 8);
    }

    private ImageButton createFullscreenButton() {
        ImageButton button = new ImageButton(getContext());
        button.setBackgroundColor(0);
        button.setImageTintList(null);
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int padding = NativeTheme.dp(getContext(), 10.0f);
        button.setPadding(padding, padding, padding, padding);
        button.setOnClickListener(new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                Haptics.tap(view);
                if (PlayerOverlay.this.fullscreenButton != null) {
                    PlayerOverlay.this.fullscreenButton.setVisibility(8);
                }
                if (PlayerOverlay.this.landscapeStage) {
                    PlayerOverlay.this.minimizeLandscape();
                } else if (PlayerOverlay.this.portraitFullscreen) {
                    PlayerOverlay.this.exitPortraitFullscreen();
                } else {
                    PlayerOverlay.this.enterPortraitFullscreen();
                }
            }
        });
        return button;
    }

    private void minimizeLandscape() {
        returnToHalfScreen();
        if (this.fullscreenButton != null) {
            this.fullscreenButton.setVisibility(8);
        }
    }

    private void updateFullscreenButton() {
        if (this.fullscreenButton == null) {
            return;
        }
        boolean show = !this.closing && !this.destroyed && !this.quickBarVisible
            && (this.landscapeStage ? this.controlsVisible : !this.controlsVisible);
        int icon;
        String description;
        if (this.landscapeStage) {
            icon = R.drawable.ic_player_collapse;
            description = "缩小到半屏";
        } else if (this.portraitFullscreen) {
            icon = R.drawable.ic_player_collapse;
            description = "退出全屏";
        } else {
            icon = R.drawable.ic_player_fullscreen;
            description = "全屏";
        }
        this.fullscreenButton.setImageResource(icon);
        this.fullscreenButton.setContentDescription(description);
        this.fullscreenButton.setVisibility(show ? 0 : 8);
        updateSideLyingToggle();
        updateDrawerStage();
    }

    private void showQuickBar() {
        if (this.closing || this.destroyed) {
            return;
        }
        if (this.controlsVisible) {
            this.controlsVisible = false;
            this.bottomPanel.animate().cancel();
            this.bottomPanel.setVisibility(8);
            this.panelBlur.setVisibility(8);
            this.seekBubble.setVisibility(8);
        }
        this.quickBarVisible = true;
        updateFullscreenButton();
        this.quickBar.animate().cancel();
        this.quickBar.setVisibility(0);
        this.quickBar.setAlpha(0.0f);
        this.quickBar.setTranslationY(NativeTheme.dp(getContext(), 10.0f));
        this.quickBar.animate().alpha(1.0f).translationY(0.0f).setDuration(180L).start();
        this.main.removeCallbacks(this.hideControlsRunnable);
        if (this.engine != null && this.engine.isPlaying() && !this.scrubbing) {
            this.main.postDelayed(this.hideControlsRunnable, 4200L);
        }
    }

    private void hideQuickBar() {
        if (!this.quickBarVisible) {
            return;
        }
        this.quickBarVisible = false;
        updateFullscreenButton();
        this.main.removeCallbacks(this.hideControlsRunnable);
        this.quickBar.animate().cancel();
        this.quickBar.animate().alpha(0.0f).translationY(NativeTheme.dp(getContext(), 10.0f)).setDuration(160L).withEndAction(new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this;
            @Override // java.lang.Runnable
            public void run() {
                if (!PlayerOverlay.this.quickBarVisible) {
                    PlayerOverlay.this.quickBar.setVisibility(8);
                }
            }
        }).start();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void showControls() {
        if (this.closing || this.destroyed) {
            return;
        }
        if (this.quickBarVisible) {
            hideQuickBar();
        }
        this.controlsVisible = true;
        this.lastRenderedProgress = -1L;
        this.lastProgressRenderAtMs = 0L;
        updateFullscreenButton();
        this.bottomPanel.animate().cancel();
        this.bottomPanel.setVisibility(0);
        this.bottomPanel.setAlpha(1.0f);
        this.bottomPanel.setTranslationY(0.0f);
        this.main.removeCallbacks(this.hideControlsRunnable);
        if (this.engine.isPlaying() && !this.scrubbing) {
            this.main.postDelayed(this.hideControlsRunnable, 4200L);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void hideControls() {
        if (this.quickBarVisible) {
            hideQuickBar();
        }
        if (!this.controlsVisible || this.scrubbing) {
            return;
        }
        this.controlsVisible = false;
        updateFullscreenButton();
        this.bottomPanel.animate().alpha(0.0f).translationY(NativeTheme.dp(getContext(), 28.0f)).setDuration(220L).withEndAction(new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda3
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$hideControls$31();
            }
        }).start();
        this.main.removeCallbacks(this.hideControlsRunnable);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$hideControls$31() {
        if (!this.controlsVisible) {
            this.bottomPanel.setVisibility(8);
        }
    }

    private void beginVideoTouch(float x, float y, long at) {
        this.landscapeStage = isLandscapeGestureStage();
        Log.d(TAG, "begin x=" + x + " y=" + y + " fs=" + this.portraitFullscreen + " land=" + this.landscapeStage + " bottom=" + this.videoBottomPx + " panel=" + this.panelTopPx);
        this.touchStartX = x;
        this.touchStartY = y;
        this.edgeStartX = x;
        this.touchStartAt = at;
        this.dragging = false;
        this.pulling = false;
        this.edgeClosing = false;
        this.immersiveEdgeClose = false;
        this.sidePullLandscape = false;
        this.sidePullProgress = 0.0f;
        this.contentSwipePending = false;
        this.landscapeReturnDrag = false;
        this.portraitFullscreenReturnDrag = false;
        this.portraitFullscreenEdgeReturnDrag = false;
        this.landscapeControlType = 0;
        this.landscapeControlLocked = false;
        if (this.landscapeStage) {
            initLandscapeControl(this.touchStartX);
        }
        animate().cancel();
        setTranslationX(0.0f);
        setTranslationY(0.0f);
        setAlpha(1.0f);
        this.dismissFromPull = false;
        this.dismissDirection = 1.0f;
        this.gestureOffset = 0.0f;
        cancelLongPressSpeed();
        this.pullProgress = 0.0f;
        this.singleTapPending = false;
        this.multiTouchGesture = false;
        this.main.removeCallbacks(this.singleTapRunnable);
        this.main.postDelayed(this.longPressRunnable, 350L);
    }

    private void cancelLongPressSpeed() {
        this.main.removeCallbacks(this.longPressRunnable);
        showSpeedHint(false);
        if (!this.longPressed) {
            return;
        }
        this.longPressed = false;
        this.engine.setSpeed(this.playbackSpeed);
    }

    private void showSpeedHint(boolean visible) {
        this.speedHint.animate().cancel();
        if (visible) {
            this.speedHint.setVisibility(0);
            this.speedHint.setAlpha(0.0f);
            this.speedHint.bringToFront();
            this.speedHint.animate().alpha(1.0f).setDuration(100L).start();
            return;
        }
        this.speedHint.animate().alpha(0.0f).setDuration(140L).withEndAction(new Runnable() {
            @Override // java.lang.Runnable
            public final void run() {
                if (PlayerOverlay.this.speedHint.getAlpha() < 0.05f) {
                    PlayerOverlay.this.speedHint.setVisibility(8);
                }
            }
        }).start();
    }

    private boolean onVideoTouch(View view, MotionEvent event) {
        boolean z = false;
        switch (event.getActionMasked()) {
            case 0:
                beginVideoTouch(event.getX(), event.getY(), System.currentTimeMillis());
                return true;
            case 1:
            case 3:
                cancelLongPressSpeed();
                if (this.arGestureActive) {
                    finishArGesture(event.getActionMasked() == 3);
                    return true;
                }
                boolean cancelled = event.getActionMasked() == 3;
                if (this.landscapeReturnDrag) {
                    float dy = event.getY() - this.touchStartY;
                    long elapsed = Math.max(1L, System.currentTimeMillis() - this.touchStartAt);
                    float velocity = dy / (elapsed / 1000.0f);
                    this.landscapeReturnDrag = false;
                    this.videoStage.setTranslationY(0.0f);
                    resetPull();
                    if (!cancelled && (Math.abs(dy) > getHeight() * 0.1f || Math.abs(velocity) > 450.0f)) {
                        returnToHalfScreen();
                    }
                    return true;
                }
                if (this.sidePullLandscape) {
                    float dy3 = event.getY() - this.touchStartY;
                    long elapsed3 = Math.max(1L, System.currentTimeMillis() - this.touchStartAt);
                    float velocity3 = dy3 / (elapsed3 / 1000.0f);
                    boolean enter = !cancelled && (this.sidePullProgress > 0.18f || velocity3 > 320.0f);
                    this.sidePullLandscape = false;
                    this.sidePullProgress = 0.0f;
                    if (enter) {
                        enterPortraitFullscreen();
                    } else {
                        animatePortraitStageTo(0.0f);
                    }
                    return true;
                }
                if (this.portraitFullscreenReturnDrag) {
                    float dy2 = event.getY() - this.touchStartY;
                    long elapsed2 = Math.max(1L, System.currentTimeMillis() - this.touchStartAt);
                    float velocity2 = dy2 / (elapsed2 / 1000.0f);
                    this.portraitFullscreenReturnDrag = false;
                    boolean back = !cancelled && (this.portraitStageFraction < 0.9f || Math.abs(velocity2) > 450.0f);
                    animatePortraitStageTo(back ? 0.0f : 1.0f);
                    if (back) {
                        performHapticFeedback(4);
                    }
                    return true;
                }
                if (this.landscapeControlType == 2 && this.landscapeVolumeChanged) {
                    finishLandscapeVolume();
                }
                if (this.landscapeControlType != 0) {
                    this.landscapeControlType = 0;
                }
                this.landscapeControlLocked = false;
                if (this.dragging) {
                    float dx = event.getX() - this.touchStartX;
                    finishScrub(dx);
                    this.dragging = false;
                    return true;
                }
                if (this.pulling) {
                    float dy4 = event.getY() - this.touchStartY;
                    long elapsed4 = Math.max(1L, System.currentTimeMillis() - this.touchStartAt);
                    float velocity4 = Math.max(0.0f, dy4) / (elapsed4 / 1000.0f);
                    this.pulling = false;
                    if (this.pullProgress > 0.28f || velocity4 > 800.0f) {
                        this.dismissFromPull = true;
                        this.dismissDirection = 0.0f;
                        close();
                    } else {
                        resetPull();
                    }
                    return true;
                }
                long elapsed5 = System.currentTimeMillis() - this.touchStartAt;
                float movedX = Math.abs(event.getX() - this.touchStartX);
                float movedY = Math.abs(event.getY() - this.touchStartY);
                if (!cancelled && !this.multiTouchGesture && elapsed5 < 260 && movedX < NativeTheme.dp(getContext(), 18.0f) && movedY < NativeTheme.dp(getContext(), 18.0f)) {
                    long now = System.currentTimeMillis();
                    if (now - this.lastTapAt < ViewConfiguration.getDoubleTapTimeout()) {
                        this.lastTapAt = 0L;
                        this.main.removeCallbacks(this.singleTapRunnable);
                        this.singleTapPending = false;
                        togglePlay();
                    } else {
                        this.lastTapAt = now;
                        this.singleTapPending = true;
                        this.main.postDelayed(this.singleTapRunnable, ViewConfiguration.getDoubleTapTimeout() + 40);
                    }
                }
                return true;
            case 2:
                if (this.longPressed) {
                    return true;
                }
                float moveDx = event.getX() - this.touchStartX;
                float moveDy = event.getY() - this.touchStartY;
                float slop = NativeTheme.dp(getContext(), 12.0f);
                if (!this.landscapeStage && isLandscapeGestureStage()) {
                    this.landscapeStage = true;
                    if (this.pulling) {
                        this.pulling = false;
                        this.pullProgress = 0.0f;
                        setTranslationY(0.0f);
                        animate().cancel();
                    }
                    if (this.landscapeControlType == 0) {
                        initLandscapeControl(this.touchStartX);
                    }
                }
                if (this.sidePullLandscape) {
                    this.sidePullProgress = portraitStageProgressFor(moveDy - this.gestureOffset);
                    applyPortraitStageFraction(this.sidePullProgress);
                    return true;
                }
                if (this.portraitFullscreenReturnDrag) {
                    float p = portraitStageProgressFor(Math.abs(moveDy) - this.gestureOffset);
                    applyPortraitStageFraction(1.0f - p);
                    return true;
                }
                if (this.landscapeReturnDrag) {
                    float p2 = Math.min(1.0f, Math.max(0.0f, Math.abs(moveDy) / Math.max(NativeTheme.dp(getContext(), 120.0f), getHeight() * 0.52f)));
                    this.videoStage.setTranslationY(moveDy * 0.25f);
                    alphaForPull(0.5f * p2);
                    return true;
                }
                if (this.portraitFullscreen && !this.dragging && !this.pulling && !isLandscapeGestureStage() && PlaybackSettings.modeSwipe(getContext())
                    && Math.abs(moveDy) > slop * 1.4f && Math.abs(moveDy) > Math.abs(moveDx) * 1.2f) {
                    this.main.removeCallbacks(this.longPressRunnable);
                    this.longPressed = false;
                    cancelPortraitStageAnimation();
                    this.portraitFullscreenReturnDrag = true;
                    this.gestureOffset = slop * 1.4f;
                    float p3 = portraitStageProgressFor(Math.abs(moveDy) - this.gestureOffset);
                    applyPortraitStageFraction(1.0f - p3);
                    return true;
                }
                if (this.landscapeStage) {
                    if (this.landscapeControlType == 1 || this.landscapeControlType == 2) {
                        if (!this.landscapeControlLocked && Math.abs(moveDy) > slop) {
                            this.landscapeControlLocked = true;
                            this.main.removeCallbacks(this.longPressRunnable);
                            this.longPressed = false;
                        }
                        if (this.landscapeControlLocked) {
                            if (this.landscapeControlType == 1) {
                                float value = Math.max(0.04f, Math.min(1.0f, this.landscapeControlStart - (moveDy / (getHeight() * 0.7f))));
                                applyBrightness(value);
                                showLandscapeValue(Math.round(100.0f * value));
                            } else {
                                AudioManager audio = audioManager();
                                if (audio != null) {
                                    int max = Math.max(1, audio.getStreamMaxVolume(3));
                                    float target = Math.max(0.0f, Math.min(1.0f,
                                            this.landscapeVolumeStartFraction - (moveDy / Math.max(1.0f, getHeight()))));
                                    int step = Math.min(max, (int) Math.ceil(target * max));
                                    if (step != audio.getStreamVolume(3)) {
                                        audio.setStreamVolume(3, step, 0);
                                    }
                                    this.engine.setVolume(1.0f);
                                    this.landscapeVolumeTarget = target;
                                    this.landscapeVolumeChanged = true;
                                    showLandscapeValue(Math.round(target * 100.0f));
                                }
                            }
                            return true;
                        }
                    } else if (Math.abs(moveDy) > slop * 1.6f && Math.abs(moveDy) > Math.abs(moveDx) * 1.2f && this.touchStartX > getWidth() / 3.0f && this.touchStartX < (getWidth() * 2.0f) / 3.0f) {
                        this.main.removeCallbacks(this.longPressRunnable);
                        this.longPressed = false;
                        this.landscapeReturnDrag = true;
                        float p4 = Math.min(1.0f, Math.abs(moveDy) / Math.max(NativeTheme.dp(getContext(), 120.0f), getHeight() * 0.52f));
                        this.videoStage.setTranslationY(moveDy * 0.25f);
                        alphaForPull(0.5f * p4);
                        return true;
                    }
                } else if (!this.dragging && !this.pulling && !isLandscapeGestureStage()
                    && PlaybackSettings.modeSwipe(getContext()) && inModeSwipeLane(this.touchStartX)
                    && moveDy > slop && moveDy > Math.abs(moveDx) * 0.9f) {
                    this.main.removeCallbacks(this.longPressRunnable);
                    this.longPressed = false;
                    cancelPortraitStageAnimation();
                    this.sidePullLandscape = true;
                    this.gestureOffset = slop;
                    this.sidePullProgress = portraitStageProgressFor(moveDy - this.gestureOffset);
                    applyPortraitStageFraction(this.sidePullProgress);
                    return true;
                }
                if (!this.dragging && !this.pulling && Math.abs(moveDx) > slop && Math.abs(moveDx) > Math.abs(moveDy) * 1.3f) {
                    this.main.removeCallbacks(this.longPressRunnable);
                    this.longPressed = false;
                    if (this.durationMs > 0 && canStartScrub(this.touchStartX)) {
                        this.dragging = true;
                        beginScrub();
                    }
                } else if (!this.dragging && !this.pulling && !isLandscapeGestureStage() && !inEdgeGestureLane(this.touchStartX) && System.currentTimeMillis() - this.layoutChangedAt > 600L && moveDy > slop * 1.6f && Math.abs(moveDy) > Math.abs(moveDx) * 1.2f) {
                    this.main.removeCallbacks(this.longPressRunnable);
                    this.longPressed = false;
                    this.pulling = true;
                    this.gestureOffset = slop * 1.6f;
                    Log.d(TAG, "pull start x=" + this.touchStartX + " y=" + this.touchStartY + " land=" + this.landscapeStage + " displayLand=" + isDisplayLandscape() + " sinceLayout=" + (System.currentTimeMillis() - this.layoutChangedAt));
                }
                if (this.dragging) {
                    updateScrub(moveDx);
                    return true;
                }
                if (!this.pulling) {
                    return true;
                }
                float offset = Math.max(0.0f, moveDy - this.gestureOffset);
                setTranslationY(offset);
                this.pullProgress = Math.min(1.0f, offset / Math.max(1.0f, getHeight() * 0.52f));
                alphaForPull(this.pullProgress);
                return true;
            case 4:
            default:
                return false;
            case 5:
                this.multiTouchGesture = true;
                this.lastTapAt = 0L;
                this.singleTapPending = false;
                this.main.removeCallbacks(this.singleTapRunnable);
                cancelLongPressSpeed();
                if (this.sidePullLandscape) {
                    this.sidePullLandscape = false;
                    this.sidePullProgress = 0.0f;
                    animatePortraitStageTo(this.portraitStageFraction >= 0.5f ? 1.0f : 0.0f);
                }
                if (this.portraitFullscreenReturnDrag) {
                    this.portraitFullscreenReturnDrag = false;
                    animatePortraitStageTo(this.portraitStageFraction >= 0.5f ? 1.0f : 0.0f);
                }
                return true;
            case 6:
                return true;
        }
    }

    private void alphaForPull(float progress) {
        float alpha = Math.max(0.25f, 1.0f - (0.9f * progress));
        this.bottomPanel.setAlpha(alpha);
        float playAlpha = (isPlaybackLoading() || this.engine.isPlaying()) ? 0.0f : 1.0f;
        this.playButton.setAlpha(alpha * playAlpha);
    }

    private void resetPull() {
        this.videoStage.setTranslationY(0.0f);
        this.contentHost.setTranslationY(0.0f);
        this.bottomPanel.setTranslationY(0.0f);
        animate().cancel();
        animate().translationY(0.0f).setInterpolator(new DecelerateInterpolator(1.3f)).setDuration(200L).start();
        this.bottomPanel.animate().alpha(this.controlsVisible ? 1.0f : 0.0f).setDuration(180L).start();
        applyPlayButtonState(this.engine.isPlaying());
        this.pullProgress = 0.0f;
    }

    private void beginScrub() {
        this.scrubbing = true;
        this.wasPlayingBeforeScrub = this.engine.isWantPlay();
        this.engine.pause();
        this.danmaku.setPlaying(false, this.engine.player().getCurrentPosition());
        showControls();
        this.durationMs = Math.max(this.durationMs, this.engine.player().getDuration());
        float fMax = this.durationMs > 0 ? Math.max(0.0f, Math.min(1.0f, ((float) this.engine.player().getCurrentPosition()) / this.durationMs)) : 0.0f;
        this.scrubStartRatio = fMax;
        this.scrubRatio = fMax;
        this.lastScrubSeekAt = 0L;
        this.seekBubble.setVisibility(0);
    }

    private void updateScrub(float dx) {
        if (this.durationMs <= 0) {
            return;
        }
        int width = Math.max(1, this.videoStage.getWidth());
        double secondsPerWidth = Math.max(20.0d, Math.min((this.durationMs / 1000.0d) * 0.25d, 120.0d));
        double seconds = (((double) dx) / ((double) width)) * secondsPerWidth;
        this.scrubRatio = (float) Math.max(0.0d, Math.min(1.0d, ((double) this.scrubStartRatio) + (seconds / (this.durationMs / 1000.0d))));
        long value = (long) (this.durationMs * this.scrubRatio);
        this.wheel.setProgress(value, this.durationMs);
        this.grid.setProgress(value, this.durationMs);
        this.seekBubble.setText(formatBubble(value));
        long now = System.currentTimeMillis();
        if (now - this.lastScrubSeekAt >= 100) {
            this.lastScrubSeekAt = now;
            this.engine.seekTo(value);
        }
    }

    private void finishScrub(float dx) {
        if (this.durationMs > 0) {
            int width = Math.max(1, this.videoStage.getWidth());
            double secondsPerWidth = Math.max(20.0d, Math.min((this.durationMs / 1000.0d) * 0.25d, 120.0d));
            double seconds = (((double) dx) / ((double) width)) * secondsPerWidth;
            this.scrubRatio = (float) Math.max(0.0d, Math.min(1.0d, ((double) this.scrubStartRatio) + (seconds / (this.durationMs / 1000.0d))));
            long value = (long) (this.durationMs * this.scrubRatio);
            this.engine.seekTo(value);
            this.danmaku.seekTo(value);
            this.wheel.setProgress(value, this.durationMs);
            this.grid.setProgress(value, this.durationMs);
        }
        this.scrubbing = false;
        this.seekBubble.setVisibility(8);
        if (this.wasPlayingBeforeScrub) {
            this.engine.play();
        } else {
            this.engine.pause();
        }
        showControls();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void onWheelScrub(double ratio, boolean finished) {
        if (this.durationMs <= 0) {
            return;
        }
        if (!finished) {
            if (!this.scrubbing) {
                this.scrubbing = true;
                this.wasPlayingBeforeScrub = this.engine.isWantPlay();
                this.engine.pause();
                this.danmaku.setPlaying(false, this.engine.player().getCurrentPosition());
                this.seekBubble.setVisibility(0);
                showControls();
            }
            long value = (long) (this.durationMs * ratio);
            this.wheel.setProgress(value, this.durationMs);
            this.grid.setProgress(value, this.durationMs);
            this.seekBubble.setText(formatBubble(value));
            return;
        }
        if (!this.scrubbing) {
            this.wasPlayingBeforeScrub = this.engine.isWantPlay();
        }
        this.engine.seekTo((long) (this.durationMs * ratio));
        this.danmaku.seekTo((long) (this.durationMs * ratio));
        this.scrubbing = false;
        this.seekBubble.setVisibility(8);
        if (this.wasPlayingBeforeScrub) {
            this.engine.play();
        } else {
            this.engine.pause();
        }
    }

    private static String formatBubble(long ms) {
        long total = Math.max(0L, ms) / 1000;
        int minutes = (int) (total / 60);
        int seconds = (int) (total % 60);
        int millis = (int) (Math.max(0L, ms) % 1000);
        return String.format(Locale.CHINA, "%02d:%02d.%03d", Integer.valueOf(minutes), Integer.valueOf(seconds), Integer.valueOf(millis));
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void contentScrolled(int delta, int position) {
        // The tab/drawer dock is persistent; vertical scrolling never hides it.
        this.contentScrollPosition = position;
    }

    private void setDockHidden(boolean hidden, boolean animate) {
        if (this.dockHidden == hidden) {
            return;
        }
        this.dockHidden = hidden;
        this.dockAccumulator = 0;
        if (this.chatDrawer != null) {
            this.chatDrawer.setPeekHidden(hidden);
            return;
        }
        this.tabDock.setEnabled(!hidden);
        float distance = Math.max(this.tabDock.getHeight(), NativeTheme.dp(getContext(), 66.0f)) + NativeTheme.dp(getContext(), 28.0f) + this.navInset + NativeTheme.dp(getContext(), 8.0f);
        this.tabDock.animate().cancel();
        if (!animate) {
            this.tabDock.setTranslationY(hidden ? distance : 0.0f);
            this.tabDock.setVisibility(hidden ? 4 : 0);
            return;
        }
        if (!hidden) {
            this.tabDock.setVisibility(0);
        }
        this.tabDock.animate().translationY(hidden ? distance : 0.0f).setDuration(500L).setInterpolator(new DecelerateInterpolator()).start();
        if (hidden) {
            this.tabDock.postDelayed(new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda53
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$setDockHidden$32();
                }
            }, 520L);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$setDockHidden$32() {
        if (this.dockHidden) {
            this.tabDock.setVisibility(4);
        }
    }

    private View tabView(int index) {
        if (index == TAB_DETAIL) {
            return this.detailView;
        }
        if (index == TAB_COMMENTS) {
            return this.commentsView;
        }
        if (index == TAB_EPISODES) {
            return this.episodesView;
        }
        return this.relatedView;
    }

    private void updateDockBlurSource() {
        if (this.dockBlur == null) return;
        View current = tabView(this.selectedTab);
        if (current != null) {
            this.dockBlur.setSource(current);
            if (this.chatDrawer != null) {
                this.chatDrawer.setDrawerBackdropSource(current);
            }
        }
    }

    /** Current content page behind the shared drawer; software-drawable for live blur sampling. */
    View drawerBackdropSourceView() {
        View current = tabView(this.selectedTab);
        return current != null && current.getVisibility() == VISIBLE ? current : null;
    }

    private void cancelTabSwitch() {
        ValueAnimator animator = this.tabSwitchAnimator;
        if (animator != null) {
            this.tabSwitchAnimator = null;
            animator.cancel();
        }
        for (int i = 0; i < TAB_COUNT; i++) {
            View view = tabView(i);
            if (view != null) {
                view.setTranslationX(0.0f);
            }
        }
    }

    void openCommentsTab() {
        selectTab(TAB_COMMENTS);
    }

    private void selectTab(int index) {
        if (index < 0 || index >= TAB_COUNT) {
            return;
        }
        if (index == TAB_EPISODES && this.videoPages.size() <= 1) {
            return;
        }
        if (index != TAB_COMMENTS && System.currentTimeMillis() < this.tabLockUntil) {
            return;
        }
        if (index == TAB_DETAIL) {
            ensureDetail();
        } else if (index == TAB_COMMENTS) {
            ensureComments();
        } else if (index == TAB_EPISODES) {
            if (ensureEpisodes() == null) {
                return;
            } else {
                this.episodesView.refreshProgress();
            }
        } else {
            ensureRelated();
        }
        int previous = this.selectedTab;
        final View incoming = tabView(index);
        if (incoming == null) {
            return;
        }
        View outgoing = previous == index ? null : tabView(previous);
        this.contentScrollPosition = 0;
        if (this.dockHidden) {
            setDockHidden(false, false);
        }
        cancelTabSwitch();
        this.selectedTab = index;
        for (int i = 0; i < TAB_COUNT; i++) {
            View view = tabView(i);
            if (view != null && view != incoming && view != outgoing) {
                view.setVisibility(8);
                view.setTranslationX(0.0f);
            }
        }
        updateDockBlurSource();
        updateTabStyles();
        if (this.detailView != null) {
            this.detailView.setPlaybackState(this.qualityQn, this.danmakuOn, this.loopOn);
        }
        final int width = this.contentHost.getWidth();
        if (outgoing == null || width <= 0) {
            incoming.setVisibility(0);
            incoming.setTranslationX(0.0f);
            if (outgoing != null) {
                outgoing.setVisibility(8);
                outgoing.setTranslationX(0.0f);
                return;
            }
            return;
        }
        int direction = index <= previous ? -1 : 1;
        incoming.setVisibility(0);
        incoming.setTranslationX(direction * width);
        outgoing.setVisibility(0);
        outgoing.setTranslationX(0.0f);
        this.contentHost.bringChildToFront(incoming);
        ValueAnimator animator = ValueAnimator.ofFloat(0.0f, 1.0f);
        animator.setDuration(280L);
        animator.setInterpolator(new DecelerateInterpolator(1.6f));
        final View out = outgoing;
        final int dir = direction;
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda15
            @Override // android.animation.ValueAnimator.AnimatorUpdateListener
            public final void onAnimationUpdate(ValueAnimator valueAnimator) {
                PlayerOverlay.lambda$selectTab$33(incoming, dir, width, out, valueAnimator);
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay.5
            @Override // android.animation.AnimatorListenerAdapter, android.animation.Animator.AnimatorListener
            public void onAnimationEnd(Animator animation) {
                if (PlayerOverlay.this.tabSwitchAnimator != animation) {
                    return;
                }
                PlayerOverlay.this.tabSwitchAnimator = null;
                incoming.setTranslationX(0.0f);
                incoming.setVisibility(0);
                out.setTranslationX(0.0f);
                out.setVisibility(8);
            }
        });
        this.tabSwitchAnimator = animator;
        animator.start();
    }

    static /* synthetic */ void lambda$selectTab$33(View in, int dir, int travel, View out, ValueAnimator a) {
        float t = ((Float) a.getAnimatedValue()).floatValue();
        in.setTranslationX(dir * travel * (1.0f - t));
        out.setTranslationX((-dir) * travel * t);
    }

    /* JADX INFO: Access modifiers changed from: private */
    /* JADX INFO: renamed from: selectAdjacentTab, reason: merged with bridge method [inline-methods] */
    public void lambda$ensureComments$38(int step) {
        int next = this.selectedTab + (step >= 0 ? 1 : -1);
        while (next >= 0 && next < TAB_COUNT) {
            if (next != TAB_EPISODES || this.videoPages.size() > 1) {
                selectTab(next);
                performHapticFeedback(4);
                return;
            }
            next += step >= 0 ? 1 : -1;
        }
    }

    private void updateTabStyles() {
        boolean dark = NativeTheme.isDark(getContext());
        int i = 0;
        while (i < TAB_COUNT) {
            if (this.tabButtons[i] != null) {
                boolean visible = i != TAB_EPISODES || this.videoPages.size() > 1;
                this.tabButtons[i].setVisibility(visible ? 0 : 8);
                if (visible) {
                    boolean on = i == this.selectedTab;
                    int fg = on ? NativeTheme.tabSelected(getContext()) : NativeTheme.tabUnselected(getContext());
                    this.tabLabels[i].setTypeface(on ? NativeTheme.titleTypeface() : NativeTheme.bodyTypeface());
                    final ImageView icon = this.tabIcons[i];
                    if (this.tabTextColor[i] == 0) {
                        this.tabLabels[i].setTextColor(fg);
                        if (icon != null) icon.setColorFilter(fg);
                    } else if (this.tabTextColor[i] != fg) {
                        ValueAnimator old = this.tabColorAnimators[i];
                        if (old != null) {
                            old.cancel();
                            this.tabColorAnimators[i] = null;
                        }
                        final TextView label = this.tabLabels[i];
                        ValueAnimator animator = ValueAnimator.ofObject(new ArgbEvaluator(), this.tabTextColor[i], fg);
                        animator.setDuration(220L);
                        animator.setInterpolator(DrawerMotion.easeOut());
                        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                            @Override
                            public void onAnimationUpdate(ValueAnimator animation) {
                                int color = ((Integer) animation.getAnimatedValue()).intValue();
                                label.setTextColor(color);
                                if (icon != null) icon.setColorFilter(color);
                            }
                        });
                        animator.addListener(new AnimatorListenerAdapter() {
                            @Override
                            public void onAnimationEnd(Animator animation) {
                                label.setTextColor(fg);
                                if (icon != null) icon.setColorFilter(fg);
                            }
                        });
                        this.tabColorAnimators[i] = animator;
                        animator.start();
                    }
                    this.tabTextColor[i] = fg;
                }
            }
            i++;
        }
        if (this.tabPillDrawable != null) {
            this.tabPillDrawable.setColor(NativeTheme.tabPill(getContext()));
        }
        boolean selectionChanged = this.tabPillIndex >= 0 && this.tabPillIndex != this.selectedTab;
        positionTabPill(selectionChanged);
    }

    private void positionTabPill(boolean animate) {
        if (this.tabDock == null || this.tabPill == null || this.tabDockRow == null) return;
        int index = this.selectedTab;
        if (index < 0 || index >= TAB_COUNT) index = 0;
        if (this.tabButtons[index] == null || this.tabButtons[index].getVisibility() != VISIBLE) {
            for (int i = 0; i < TAB_COUNT; i += 1) {
                if (this.tabButtons[i] != null && this.tabButtons[i].getVisibility() == VISIBLE) {
                    index = i;
                    break;
                }
            }
        }
        View button = this.tabButtons[index];
        if (button == null || button.getWidth() <= 0 || button.getHeight() <= 0) {
            this.tabDock.post(new Runnable() {
                @Override
                public void run() {
                    positionTabPill(false);
                }
            });
            return;
        }
        float targetX = this.tabDockRow.getLeft() + button.getLeft();
        float targetY = this.tabDockRow.getTop() + button.getTop();
        FrameLayout.LayoutParams lp = this.tabPill.getLayoutParams() instanceof FrameLayout.LayoutParams
            ? (FrameLayout.LayoutParams) this.tabPill.getLayoutParams()
            : new FrameLayout.LayoutParams(0, 0, Gravity.TOP | Gravity.START);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = 0;
        int targetLpW = button.getWidth();
        int targetLpH = button.getHeight();
        int targetLpTop = Math.round(targetY);
        if (lp.width != targetLpW || lp.height != targetLpH || lp.topMargin != targetLpTop) {
            lp.width = targetLpW;
            lp.height = targetLpH;
            lp.topMargin = targetLpTop;
            this.tabPill.setLayoutParams(lp);
        }
        boolean changed = this.tabPillIndex != index;
        this.tabPill.animate().cancel();
        if (animate && changed && this.tabPillIndex >= 0) {
            this.tabPill.animate().translationX(targetX)
                .setDuration(260L).setInterpolator(DrawerMotion.easeOut()).start();
        } else {
            this.tabPill.setTranslationX(targetX);
        }
        this.tabPillIndex = index;
    }

    private void loadPages() {
        if (this.item.bvid == null || this.item.bvid.isEmpty()) {
            return;
        }
        final int token = this.pagesToken + 1;
        this.pagesToken = token;
        final String bvid = this.item.bvid;
        this.pool.execute(new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda20
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$loadPages$35(bvid, token);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$loadPages$35(String bvid, final int token) {
        JSONObject info = this.extras.videoInfo(bvid);
        JSONArray array = info == null ? null : info.optJSONArray("pages");
        final ArrayList<VideoPage> values = new ArrayList<>();
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                VideoPage page = VideoPage.from(array.optJSONObject(i), i);
                if (page != null) {
                    values.add(page);
                }
            }
        }
        this.main.post(new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda47
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$loadPages$34(token, values);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$loadPages$34(int token, ArrayList values) {
        if (this.destroyed || this.closing || token != this.pagesToken) {
            return;
        }
        setPages(values);
    }

    private void setPages(List<VideoPage> values) {
        this.videoPages.clear();
        this.videoPages.addAll(values);
        if (this.currentPageCid <= 0 && !this.videoPages.isEmpty()) {
            this.currentPageCid = this.videoPages.get(0).cid;
        }
        migrateLegacyProgress();
        if (this.episodesView != null) {
            this.episodesView.setPages(this.videoPages, this.currentPageCid);
        }
        boolean hasEpisodes = this.videoPages.size() > 1;
        if (this.tabButtons[TAB_EPISODES] != null) {
            this.tabButtons[TAB_EPISODES].setVisibility(hasEpisodes ? 0 : 8);
        }
        if (!hasEpisodes && this.selectedTab == TAB_EPISODES) {
            selectTab(TAB_COMMENTS);
        }
        updateTabStyles();
    }

    private void migrateLegacyProgress() {
        long duration;
        if (this.videoPages.size() > 1 || this.item.cid <= 0 || WatchStore.position(this.item.bvid, this.item.cid) > 0) {
            return;
        }
        long legacy = WatchStore.position(this.item.bvid);
        if (legacy < 5) {
            return;
        }
        if (this.item.durationSec > 0) {
            duration = this.item.durationSec;
        } else {
            duration = this.engine.player().getDuration() / 1000;
        }
        if (duration <= 0 || legacy < duration - 3) {
            WatchStore.save(this.item.bvid, this.item.cid, legacy * 1000, duration * 1000);
            if (this.engine.player().getCurrentPosition() < 5000) {
                this.engine.seekTo(1000 * legacy);
            }
        }
    }

    private EpisodesView ensureEpisodes() {
        if (this.episodesView != null) {
            return this.episodesView;
        }
        if (this.videoPages.size() <= 1) {
            return null;
        }
        this.episodesView = new EpisodesView(getContext(), this.videoPages, this.currentPageCid);
        this.episodesView.setOnSwipeListener(new PlayerOverlay$$ExternalSyntheticLambda8(this));
        this.episodesView.setListener(new EpisodesView.Listener() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda23
            @Override // com.biibiagent.app.EpisodesView.Listener
            public final void onSelect(VideoPage videoPage) {
                this.f$0.selectPage(videoPage);
            }
        });
        this.episodesView.setProgressSource(new EpisodesView.ProgressSource() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay.6
            @Override // com.biibiagent.app.EpisodesView.ProgressSource
            public long position(VideoPage page) {
                if (page.cid == PlayerOverlay.this.currentPageCid && PlayerOverlay.this.firstFrameRendered && PlayerOverlay.this.engine != null) {
                    long positionMs = PlayerOverlay.this.engine.player().getCurrentPosition();
                    if (positionMs > 0) {
                        return positionMs / 1000;
                    }
                }
                return WatchStore.position(page.cid);
            }

            @Override // com.biibiagent.app.EpisodesView.ProgressSource
            public boolean watched(VideoPage page) {
                return WatchStore.hasWatchedCid(page.cid);
            }
        });
        this.contentHost.addView(this.episodesView, 0, new FrameLayout.LayoutParams(-1, -1));
        this.episodesView.setVisibility(this.selectedTab != TAB_EPISODES ? 8 : 0);
        if (this.selectedTab == TAB_EPISODES) updateDockBlurSource();
        return this.episodesView;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void selectPage(VideoPage page) {
        if (page == null || page.cid <= 0 || page.cid == this.item.cid) {
            return;
        }
        saveProgress();
        this.currentPageCid = page.cid;
        this.item.cid = page.cid;
        if (page.duration > 0) {
            this.item.durationSec = page.duration;
        }
        this.progressSaved = false;
        this.initialStartMs = initialStart(getContext(), this.item);
        this.firstFrameRendered = false;
        this.started = false;
        this.playbackRetry = 0;
        if (this.episodesView != null) {
            this.episodesView.setCurrentCid(page.cid);
            this.episodesView.refreshProgress();
        }
        loadQuality(this.qualityQn);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void warmTabs() {
        if (this.destroyed || this.closing) {
            return;
        }
        if (this.openingTransition || (!this.firstFrameRendered && this.warmTabsTries < 25)) {
            this.warmTabsTries++;
            this.main.postDelayed(new PlayerOverlay$$ExternalSyntheticLambda12(this), 160L);
        } else {
            if (this.item.bvid.isEmpty()) {
                return;
            }
            ensureDetail();
            ensureRelated();
        }
    }

    private void prefetchTabData() {
        if (this.item.bvid == null || this.item.bvid.isEmpty()) {
            return;
        }
        final String bvid = this.item.bvid;
        this.pool.execute(new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda4
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$prefetchTabData$37(bvid);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$prefetchTabData$37(String bvid) {
        JSONArray items;
        JSONObject value = this.extras.related(bvid);
        if (value == null || !value.optBoolean("ok", false) || (items = value.optJSONArray("items")) == null || items.length() == 0) {
            return;
        }
        final ArrayList<VideoItem> videos = new ArrayList<>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject row = items.optJSONObject(i);
            if (row != null) {
                VideoItem video = VideoItem.from(row);
                if (video.bvid != null && !video.bvid.isEmpty()) {
                    videos.add(video);
                }
            }
        }
        this.main.post(new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda51
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$prefetchTabData$36(videos);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$prefetchTabData$36(ArrayList videos) {
        if (this.destroyed || this.closing) {
            return;
        }
        for (int i = 0; i < videos.size(); i++) {
            VideoItem video = (VideoItem) videos.get(i);
            if (video.pic != null && !video.pic.isEmpty()) {
                Glide.with(this).load(video.pic).preload();
            }
            if (i < 4) {
                this.extras.prefetchPlay(video, NativeTheme.quality(getContext()));
            }
        }
    }

    private PlayerDetailView ensureDetail() {
        if (this.detailView != null) {
            return this.detailView;
        }
        this.detailView = new PlayerDetailView(getContext(), this.api, this.extras, this.item);
        this.detailView.setListener(new PlayerDetailView.Listener() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay.7
            @Override // com.biibiagent.app.PlayerDetailView.Listener
            public void onOpenProfile(long mid) {
                PlayerOverlay.this.openProfile(mid);
            }

            @Override // com.biibiagent.app.PlayerDetailView.Listener
            public void onOpenVideo(VideoItem value) {
                PlayerOverlay.this.openRelated(value);
            }

            @Override // com.biibiagent.app.PlayerDetailView.Listener
            public void onQuality(int qn) {
                PlayerOverlay.this.networkRetry = 0;
                PlayerOverlay.this.loadQuality(qn);
            }

            @Override // com.biibiagent.app.PlayerDetailView.Listener
            public void onDanmaku(boolean on) {
                PlayerOverlay.this.danmakuOn = on;
                PlayerOverlay.this.danmaku.setDanmakuEnabled(on);
            }

            @Override // com.biibiagent.app.PlayerDetailView.Listener
            public void onLoop(boolean z) {
                PlayerOverlay.this.loopOn = z;
                PlayerOverlay.this.engine.player().setRepeatMode(z ? 1 : 0);
            }
        });
        this.detailView.setOnSwipeListener(new PlayerOverlay$$ExternalSyntheticLambda8(this));
        this.detailView.setOnContentScrollListener(new PlayerOverlay$$ExternalSyntheticLambda11(this));
        this.detailView.setPlaybackState(this.qualityQn, this.danmakuOn, this.loopOn);
        this.contentHost.addView(this.detailView, 0, new FrameLayout.LayoutParams(-1, -1));
        this.detailView.setVisibility(this.selectedTab != TAB_DETAIL ? 8 : 0);
        if (this.selectedTab == TAB_DETAIL) updateDockBlurSource();
        return this.detailView;
    }

    private void syncCommentsBottomOverlay() {
        if (this.commentsView != null && this.chatDrawer != null) {
            this.commentsView.setBottomOverlayHeight(this.chatDrawer.peekHeightPx());
        }
    }

    private CommentsPanelView ensureComments() {
        if (this.commentsView != null) {
            syncCommentsBottomOverlay();
            return this.commentsView;
        }
        this.commentsView = new CommentsPanelView(getContext(), this.api, this.extras, this.item.aid);
        syncCommentsBottomOverlay();
        this.commentsView.setOnSwipeListener(new IntConsumer() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda0
            @Override // java.util.function.IntConsumer
            public final void accept(int i) {
                this.f$0.lambda$ensureComments$38(i);
            }
        });
        this.commentsView.setOnContentScrollListener(new PlayerOverlay$$ExternalSyntheticLambda11(this));
        this.contentHost.addView(this.commentsView, 0, new FrameLayout.LayoutParams(-1, -1));
        this.commentsView.setVisibility(this.selectedTab != TAB_COMMENTS ? 8 : 0);
        if (this.selectedTab == TAB_COMMENTS) updateDockBlurSource();
        return this.commentsView;
    }

    private RelatedView ensureRelated() {
        if (this.relatedView != null) {
            return this.relatedView;
        }
        this.relatedView = new RelatedView(getContext(), this.extras, this.item.bvid);
        this.relatedView.setListener(new RelatedView.Listener() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda7
            @Override // com.biibiagent.app.RelatedView.Listener
            public final void onOpenVideo(VideoItem videoItem) {
                this.f$0.openRelated(videoItem);
            }

            @Override // com.biibiagent.app.RelatedView.Listener
            public final void onOpenProfile(long mid) {
                this.f$0.openProfile(mid);
            }
        });
        this.relatedView.setOnSwipeListener(new PlayerOverlay$$ExternalSyntheticLambda8(this));
        this.relatedView.setOnContentScrollListener(new PlayerOverlay$$ExternalSyntheticLambda11(this));
        this.contentHost.addView(this.relatedView, 0, new FrameLayout.LayoutParams(-1, -1));
        this.relatedView.setVisibility(this.selectedTab != TAB_RELATED ? 8 : 0);
        if (this.selectedTab == TAB_RELATED) updateDockBlurSource();
        return this.relatedView;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void openRelated(VideoItem value) {
        if (value == null) {
            return;
        }
        if (this.onOpenVideo != null) {
            this.onOpenVideo.accept(value);
        } else {
            close();
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void openProfile(long mid) {
        if (mid <= 0) {
            return;
        }
        pauseForProfile();
        if (this.onProfile != null) {
            this.onProfile.accept(mid);
        }
    }

    void pauseForProfile() {
        if (this.profilePaused) {
            return;
        }
        this.profilePaused = true;
        // Treat a still-loading video as "wants to play" so it does not start
        // in the background behind the profile page and resumes on return.
        this.profileWasPlaying = this.engine.isPlaying() || this.engine.isWantPlay()
            || (!this.tutorialPaused && !this.mediaRequested && !this.errorMode);
        this.engine.pause();
    }

    void resumeAfterProfile() {
        if (!this.profilePaused) {
            return;
        }
        this.profilePaused = false;
        boolean resume = this.profileWasPlaying;
        this.profileWasPlaying = false;
        if (resume && !this.tutorialPaused && this.activeGuide == null && this.activeCoach == null
            && !this.closing && !this.destroyed && !this.pipMode) {
            this.engine.play();
        }
    }

    @Override // android.view.ViewGroup
    public boolean onInterceptTouchEvent(MotionEvent event) {
        if (this.closing || this.destroyed || this.activeGuide != null || this.activeCoach != null) {
            return false;
        }
        if (this.chatDrawer != null) {
            int drawerMode = this.chatDrawer.getMode();
            if (drawerMode == ChatDrawerOverlay.MODE_HISTORY || drawerMode == ChatDrawerOverlay.MODE_CHAT
                || drawerMode == ChatDrawerOverlay.MODE_ASK || drawerMode == ChatDrawerOverlay.MODE_VIDEO) {
                return false;
            }
            if (drawerMode == ChatDrawerOverlay.MODE_COLLAPSED && !this.portraitFullscreen && !this.landscapeStage
                && event.getY() >= getHeight() - this.chatDrawer.peekHeightPx()) {
                return false;
            }
            if (this.arGestureActive) {
                return false;
            }
        }
        int action = event.getActionMasked();
        if (action == 0) {
            snapPortraitStageToStable();
            float x = event.getX();
            float y = event.getY();
            this.landscapeStage = isLandscapeGestureStage();
            if (this.landscapeStage) {
                this.videoBottomPx = getHeight();
            }
            Log.d(TAG, "intercept down x=" + x + " y=" + y + " fs=" + this.portraitFullscreen + " land=" + this.landscapeStage + " bottom=" + this.videoBottomPx + " panel=" + this.panelTopPx);
            if (this.quickBarVisible && y >= getHeight() - NativeTheme.dp(getContext(), 130.0f)) {
                return false;
            }
            if (this.fullscreenButton.getVisibility() == 0
                && this.videoBottomPx > 0
                && y >= this.videoBottomPx - NativeTheme.dp(getContext(), 64.0f) && y <= this.videoBottomPx
                && x >= getWidth() - NativeTheme.dp(getContext(), 64.0f)) {
                return false;
            }
            if (this.sideLyingToggle.getVisibility() == 0
                && this.videoBottomPx > 0
                && y >= this.videoBottomPx - NativeTheme.dp(getContext(), 64.0f) && y <= this.videoBottomPx
                && x <= NativeTheme.dp(getContext(), 64.0f)) {
                return false;
            }
            if (!this.landscapeStage && !this.portraitFullscreen && y > this.videoBottomPx
                && PlaybackSettings.modeSwipe(getContext()) && inModeSwipeLane(x)) {
                this.contentSwipePending = true;
                this.contentSwipeStartX = x;
                this.contentSwipeStartY = y;
                this.contentSwipeStartAt = System.currentTimeMillis();
                return false;
            }
            int n = this.landscapeStage ? 0 : this.statusInset;
            if (y < n || y > this.videoBottomPx) {
                return false;
            }
            if (this.controlsVisible) {
                if (y >= this.panelTopPx && (this.landscapeStage || !inEdgeGestureLane(x))) {
                    return false;
                }
                if (this.playButton.getVisibility() == 0 && this.playButton.getAlpha() > 0.4f) {
                    int[] location = new int[2];
                    this.playButton.getLocationInWindow(location);
                    float px = location[0] + (this.playButton.getWidth() / 2.0f);
                    float py = location[1] + (this.playButton.getHeight() / 2.0f);
                    if (Math.abs(event.getRawX() - px) < this.playButton.getWidth() / 2.0f && Math.abs(event.getRawY() - py) < this.playButton.getHeight() / 2.0f) {
                        return false;
                    }
                }
            }
            this.videoGestureTracked = true;
            return true;
        }
        if (action == 2 && this.contentSwipePending) {
            float dx = event.getX() - this.contentSwipeStartX;
            float dy = event.getY() - this.contentSwipeStartY;
            float slop = NativeTheme.dp(getContext(), 12.0f);
            if (dy > slop && dy > Math.abs(dx) * 1.15f) {
                this.contentSwipePending = false;
                beginVideoTouch(this.contentSwipeStartX, this.contentSwipeStartY, this.contentSwipeStartAt);
                this.videoGestureTracked = true;
                cancelPortraitStageAnimation();
                this.sidePullLandscape = true;
                this.gestureOffset = slop;
                this.sidePullProgress = portraitStageProgressFor(dy - this.gestureOffset);
                applyPortraitStageFraction(this.sidePullProgress);
                return true;
            }
            if (Math.abs(dx) > slop || dy < -slop) {
                this.contentSwipePending = false;
            }
            return false;
        }
        if (action == 1 || action == 3) {
            this.contentSwipePending = false;
        }
        return false;
    }

    @Override // android.view.View
    public boolean onTouchEvent(MotionEvent event) {
        if (!this.videoGestureTracked) {
            return true;
        }
        boolean handled = onVideoTouch(this, event);
        if (event.getActionMasked() == 1 || event.getActionMasked() == 3) {
            this.videoGestureTracked = false;
        }
        return handled;
    }

    void setPipMode(boolean pip) {
        if (pip) {
            this.pipMode = true;
            cancelBackdropResume();
            layoutVideoPlayerFillStage();
            discardActiveGuide(false);
            if (this.chatDrawer != null) {
                this.chatDrawer.setPeekAllowed(false, false);
                this.chatDrawer.setPipHidden(true);
            }
            FrameLayout.LayoutParams stageParams = (FrameLayout.LayoutParams) this.videoStage.getLayoutParams();
            stageParams.topMargin = 0;
            stageParams.height = -1;
            this.videoStage.setLayoutParams(stageParams);
            FrameLayout.LayoutParams contentParams = (FrameLayout.LayoutParams) this.contentHost.getLayoutParams();
            contentParams.topMargin = 0;
            contentParams.height = 0;
            this.contentHost.setLayoutParams(contentParams);
            this.contentHost.setVisibility(8);
            this.bottomPanel.setVisibility(8);
            this.seekBubble.setVisibility(8);
            this.playButton.setVisibility(8);
            this.poster.setVisibility(8);
            this.danmaku.setVisibility(8);
            this.dim.setVisibility(8);
            this.videoBackdrop.setVisibility(8);
            this.coverBackdrop.setVisibility(8);
            this.fullscreenButton.setVisibility(8);
            this.sideLyingToggle.setVisibility(8);
            setBackgroundColor(ViewCompat.MEASURED_STATE_MASK);
            return;
        }
        this.pipMode = false;
        layoutStage();
        postTutorialSync();
        this.contentHost.setVisibility((this.portraitFullscreen || this.landscapeStage) ? 8 : 0);
        this.bottomPanel.setVisibility(this.controlsVisible ? 0 : 8);
        this.playButton.setVisibility(0);
        this.dim.setVisibility(0);
        this.videoBackdrop.setVisibility(0);
        updateCoverBackdrop(this.landscapeStage);
        this.danmaku.setVisibility(this.danmakuOn ? 0 : 8);
        updateFullscreenButton();
        if (this.chatDrawer != null) {
            this.chatDrawer.setPipHidden(false);
        }
        setBackgroundColor(ViewCompat.MEASURED_STATE_MASK);
    }

    void pausePlayback() {
        if (this.engine == null || !this.engine.isPlaying()) {
            return;
        }
        this.engine.pause();
        updatePlayState(false);
    }

    boolean isPlaying() {
        return this.engine.isPlaying();
    }

    @Override // android.view.ViewGroup, android.view.View
    protected void onAttachedToWindow() {
        View surface;
        super.onAttachedToWindow();
        requestDanmakuFrameRate();
        if (this.panelBlur != null && (surface = this.engine.videoSurface()) != null) {
            this.panelBlur.setSource(surface);
        }
    }

    private void requestDanmakuFrameRate() {
        if (Build.VERSION.SDK_INT < 30) {
            return;
        }
        try {
            Activity host = activity();
            if (host != null) {
                java.lang.reflect.Method method = host.getWindow().getClass()
                    .getMethod("setFrameRate", float.class, int.class);
                method.invoke(host.getWindow(), Float.valueOf(120.0f), Integer.valueOf(1));
            }
        } catch (Throwable ignored) {
        }
        try {
            View surfaceView = this.engine.videoSurface();
            if (surfaceView instanceof android.view.SurfaceView) {
                android.view.Surface surface = ((android.view.SurfaceView) surfaceView).getHolder().getSurface();
                if (surface != null && surface.isValid()) {
                    java.lang.reflect.Method method = surface.getClass()
                        .getMethod("setFrameRate", float.class, int.class);
                    method.invoke(surface, Float.valueOf(120.0f), Integer.valueOf(1));
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private boolean isLandscapeNow() {
        return getWidth() > getHeight();
    }

    private boolean isLandscapeLayout() {
        Activity host = activity();
        if (host != null) {
            int orientation = host.getResources().getConfiguration().orientation;
            if (orientation == Configuration.ORIENTATION_LANDSCAPE) {
                return true;
            }
            if (orientation == Configuration.ORIENTATION_PORTRAIT) {
                return false;
            }
        }
        return getWidth() > getHeight();
    }

    private boolean isDisplayLandscape() {
        Activity host = activity();
        if (host == null) {
            return false;
        }
        if (host.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) {
            return true;
        }
        if (host.getRequestedOrientation() == ActivityInfo.SCREEN_ORIENTATION_PORTRAIT) {
            return false;
        }
        try {
            int rotation = host.getWindowManager().getDefaultDisplay().getRotation();
            return rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean isLandscapeRequested() {
        Activity host = activity();
        if (host == null) {
            return false;
        }
        int orientation = host.getRequestedOrientation();
        return orientation == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                || orientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                || orientation == ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
                || orientation == ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE;
    }

    private boolean isLandscapeGestureStage() {
        return isLandscapeNow() || isDisplayLandscape() || isLandscapeRequested();
    }

    private void initLandscapeControl(float startX) {
        int width = Math.max(1, getWidth());
        int displayWidth = getResources().getDisplayMetrics().widthPixels;
        if (displayWidth > width) {
            width = displayWidth;
        }
        if (startX < width / 3.0f) {
            this.landscapeControlType = 1;
            this.landscapeControlStart = currentBrightness();
        } else if (startX > (width * 2.0f) / 3.0f) {
            this.landscapeControlType = 2;
            AudioManager audio = audioManager();
            this.landscapeVolumeStart = audio == null ? 0 : audio.getStreamVolume(3);
            this.landscapeVolumeStartFraction = audio == null ? 0.0f : this.landscapeVolumeStart / (float) Math.max(1, audio.getStreamMaxVolume(3));
            this.landscapeVolumeChanged = false;
            this.engine.setVolume(1.0f);
        }
    }

    boolean isFastClose() {
        return this.fastClose;
    }

    /** Opened from the conversation drawer: skip the dismiss animation so the home feed never flashes. */
    void setRestoreDrawerOnClose(boolean value) {
        this.restoreDrawerOnClose = value;
    }

    boolean handleSystemBack() {
        if (this.chatDrawer != null && this.chatDrawer.isExpanded()) {
            this.chatDrawer.closeDrawer();
            return true;
        }
        if (this.arGestureActive) {
            finishArGesture(true);
            return true;
        }
        Log.i("BiiBiiAgentBack", "player back closing=" + this.closing + " w=" + getWidth() + " h=" + getHeight() + " land=" + this.landscapeStage + " connecting=" + this.connecting + " first=" + this.firstFrameRendered);
        if (this.closing) {
            return true;
        }
        if (this.activeCoach != null) {
            this.activeCoach.dismiss();
            return true;
        }
        if (this.activeGuide != null) {
            this.activeGuide.dismiss();
            return true;
        }
        close();
        return true;
    }

    void close() {
        Log.i("BiiBiiAgentBack", "player close start closing=" + this.closing + " connecting=" + this.connecting + " first=" + this.firstFrameRendered + " handed=" + this.handedOff);
        if (this.closing) {
            return;
        }
        cancelBackdropResume();
        clearTutorialPause();
        cancelLongPressSpeed();
        Haptics.tap(this);
        this.closing = true;
        this.arAskHalfScreenPending = false;
        this.arCaptureToken++;
        if (this.chatDrawer != null) this.chatDrawer.clearArAskSession();
        saveProgress();
        if (this.restoreDrawerOnClose) {
            // Returning to the chat drawer: remove the player and restore the
            // drawer in the same frame instead of animating away to the feed.
            Log.i("BiiBiiAgentBack", "fast close to drawer");
            this.fastClose = true;
            this.engine.stop();
            this.onClose.run();
            return;
        }
        if (this.dismissFromPull) {
            this.engine.stop();
            animateDismiss();
            return;
        }
        int playbackState = this.engine.player().getPlaybackState();
        if (this.connecting || !this.firstFrameRendered || playbackState == 2) {
            Log.i("BiiBiiAgentBack", "fast close while loading");
            this.fastClose = true;
            this.onClose.run();
            Log.i("BiiBiiAgentBack", "fast close returned");
            return;
        }
        if (this.handedOff && (this.sourceView instanceof ImmersiveFeedView.ImmersivePageView)) {
            animateReturnToFeed();
        } else {
            this.engine.stop();
            animateDismiss();
        }
    }

    private void animateDismiss() {
        float direction = this.dismissDirection;
        int width = getWidth();
        int height = getHeight();
        if (this.destroyed || width <= 0 || height <= 0) {
            this.onClose.run();
            return;
        }
        animate().cancel();
        if (this.dismissFromPull) {
            final float startY = getTranslationY();
            final float endY = height;
            float remaining = Math.max(0.0f, endY - startY) / Math.max(1.0f, height);
            setAlpha(1.0f);
            ValueAnimator animator = ValueAnimator.ofFloat(0.0f, 1.0f);
            animator.setDuration(Math.max(140, Math.round((280.0f * remaining) + 130.0f)));
            animator.setInterpolator(new DecelerateInterpolator(1.5f));
            animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda33
                @Override // android.animation.ValueAnimator.AnimatorUpdateListener
                public final void onAnimationUpdate(ValueAnimator valueAnimator) {
                    this.f$0.lambda$animateDismiss$39(startY, endY, valueAnimator);
                }
            });
            animator.addListener(new AnimatorListenerAdapter() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay.8
                @Override // android.animation.AnimatorListenerAdapter, android.animation.Animator.AnimatorListener
                public void onAnimationEnd(Animator animation) {
                    PlayerOverlay.this.onClose.run();
                }
            });
            animator.start();
            return;
        }
        setTranslationY(0.0f);
        final float startX = getTranslationX();
        if (startX < -1.0f) {
            direction = -1.0f;
        } else if (startX > 1.0f) {
            direction = 1.0f;
        }
        if (direction == 0.0f) {
            direction = 1.0f;
        }
        final float endX = width * direction;
        final float alphaStart = getAlpha();
        float remaining2 = Math.min(1.0f, Math.abs(endX - startX) / Math.max(1.0f, width));
        ValueAnimator animator2 = ValueAnimator.ofFloat(0.0f, 1.0f);
        animator2.setDuration(Math.max(140, Math.round((210.0f * remaining2) + 150.0f)));
        animator2.setInterpolator(new DecelerateInterpolator(1.4f));
        animator2.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda44
            @Override // android.animation.ValueAnimator.AnimatorUpdateListener
            public final void onAnimationUpdate(ValueAnimator valueAnimator) {
                this.f$0.lambda$animateDismiss$40(startX, endX, alphaStart, valueAnimator);
            }
        });
        animator2.addListener(new AnimatorListenerAdapter() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay.9
            @Override // android.animation.AnimatorListenerAdapter, android.animation.Animator.AnimatorListener
            public void onAnimationEnd(Animator animation) {
                PlayerOverlay.this.onClose.run();
            }
        });
        animator2.start();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$animateDismiss$39(float startY, float endY, ValueAnimator a) {
        float t = ((Float) a.getAnimatedValue()).floatValue();
        setTranslationY(((endY - startY) * t) + startY);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$animateDismiss$40(float startX, float endX, float alphaStart, ValueAnimator a) {
        float t = ((Float) a.getAnimatedValue()).floatValue();
        setTranslationX(((endX - startX) * t) + startX);
        setAlpha((1.0f - t) * alphaStart);
    }

    String immersiveBvid() {
        return this.item.bvid;
    }

    /** Let a running AI analysis finish its current round and pause until this video is opened again. */
    void notifyAnalysisVideoClosed() {
        AgentEngine eng = this.agentEngine;
        if (eng == null || this.item == null) return;
        String bvid = this.item.bvid == null ? "" : this.item.bvid.trim();
        if (bvid.isEmpty()) return;
        try {
            SidebarAiService side = eng.sidebar();
            if (side != null) side.onVideoHidden(bvid);
        } catch (Throwable ignored) {
        }
    }

    ImmersiveFeedView.Handoff takeImmersiveHandback() {
        if (!this.handedOff || !this.returningToFeed) {
            return null;
        }
        ImmersiveFeedView.Handoff handoff = new ImmersiveFeedView.Handoff();
        handoff.engine = this.engine;
        handoff.bvid = this.item.bvid;
        handoff.cid = this.item.cid;
        handoff.positionMs = Math.max(0L, this.engine.player().getCurrentPosition());
        handoff.durationMs = Math.max(0L, this.engine.player().getDuration());
        handoff.quality = this.qualityQn;
        handoff.qualityLabel = qualityLabel(this.qualityQn);
        this.handedBack = true;
        return handoff;
    }

    private void applyImmersiveEdgeProgress(float p) {
        applyPortraitStageFraction(p);
        this.bottomPanel.setAlpha(0.0f);
        this.playButton.setAlpha(0.0f);
        this.loadingPill.setAlpha(0.0f);
        this.dim.setAlpha(Math.max(0.0f, 1.0f - (0.9f * p)));
    }

    private void cancelImmersiveEdgeClose() {
        animatePortraitStageTo(0.0f);
    }

    private void animateReturnToFeed() {
        if (this.destroyed || getHeight() <= 0) {
            this.onClose.run();
            return;
        }
        this.returningToFeed = true;
        if (this.openingAnimator != null) {
            this.openingAnimator.cancel();
            this.openingAnimator = null;
        }
        this.openingTransition = false;
        setBackgroundColor(0);
        animate().cancel();
        setTranslationX(0.0f);
        setTranslationY(0.0f);
        setAlpha(1.0f);
        this.videoStage.setTranslationY(0.0f);
        this.contentHost.setTranslationY(0.0f);
        this.bottomPanel.setTranslationY(0.0f);
        cancelBackdropResume();
        layoutVideoPlayerFillStage();
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) this.videoStage.getLayoutParams();
        final int startTop = params.topMargin;
        final int startHeight = params.height;
        final int finalHeight = getHeight();
        bringChildToFront(this.videoStage);
        this.contentHost.setAlpha(0.0f);
        this.bottomPanel.setAlpha(0.0f);
        this.playButton.setAlpha(0.0f);
        this.loadingPill.setAlpha(0.0f);
        this.danmakuLogPanel.setVisibility(8);
        this.dim.setAlpha(0.0f);
        this.engine.play();
        ValueAnimator animator = ValueAnimator.ofFloat(0.0f, 1.0f);
        float remainingHeight = Math.abs(finalHeight - startHeight) / Math.max(1, finalHeight);
        animator.setDuration(Math.max(150, Math.round((300.0f * remainingHeight) + 150.0f)));
        animator.setInterpolator(new DecelerateInterpolator(1.4f));
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda2
            @Override // android.animation.ValueAnimator.AnimatorUpdateListener
            public final void onAnimationUpdate(ValueAnimator valueAnimator) {
                this.f$0.lambda$animateReturnToFeed$41(startTop, startHeight, finalHeight, valueAnimator);
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay.10
            @Override // android.animation.AnimatorListenerAdapter, android.animation.Animator.AnimatorListener
            public void onAnimationEnd(Animator animation) {
                PlayerOverlay.this.contentHost.setAlpha(0.0f);
                PlayerOverlay.this.onClose.run();
            }
        });
        animator.start();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$animateReturnToFeed$41(int startTop, int startHeight, int finalHeight, ValueAnimator animation) {
        float t = ((Float) animation.getAnimatedValue()).floatValue();
        FrameLayout.LayoutParams value = (FrameLayout.LayoutParams) this.videoStage.getLayoutParams();
        value.topMargin = Math.round(startTop + ((0 - startTop) * t));
        value.height = Math.round(startHeight + ((finalHeight - startHeight) * t));
        this.videoStage.setLayoutParams(value);
        this.contentHost.setAlpha(0.0f);
    }

    private void saveProgress() {
        long duration;
        if (this.progressSaved) {
            return;
        }
        this.progressSaved = true;
        long position = this.engine.player().getCurrentPosition();
        long duration2 = this.engine.player().getDuration();
        if (duration2 > 0) {
            duration = duration2;
        } else {
            duration = this.durationMs;
        }
        if (position > 0) {
            WatchStore.save(this.item.bvid, this.item.cid, position, duration);
        }
        if (position >= 1000 && duration > 0) {
            reportWatchHistory((int) (position / 1000));
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void reportWatchHistory(final int seconds) {
        if (this.item.aid <= 0 || this.item.cid <= 0 || seconds < 1) {
            return;
        }
        final long aid = this.item.aid;
        final long cid = this.item.cid;
        try {
            this.pool.execute(new Runnable() {
        final PlayerOverlay f$0 = PlayerOverlay.this; // from class: com.biibiagent.app.PlayerOverlay$$ExternalSyntheticLambda10
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$reportWatchHistory$42(aid, cid, seconds);
                }
            });
        } catch (Throwable th) {
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$reportWatchHistory$42(long aid, long cid, int seconds) {
        String bvid = this.item.bvid;
        long durationSec = Math.max(0L, Math.round(this.durationMs / 1000.0d));
        if (durationSec <= 0 && this.item.durationSec > 0) durationSec = this.item.durationSec;
        this.extras.reportHistory(aid, cid, seconds, durationSec, bvid,
            this.item.trackId, this.item.fromSpmid);
    }

    void destroy() {
        if (this.destroyed) {
            return;
        }
        notifyAnalysisVideoClosed();
        releaseSharedDrawer(false);
        Log.i("BiiBiiAgentBack", "destroy start");
        this.main.removeCallbacks(this.guideCheckRunnable);
        discardActiveGuide(false);
        cancelLongPressSpeed();
        this.destroyed = true;
        clearVideoBrightness();
        this.progressTicking = false;
        Choreographer.getInstance().removeFrameCallback(this.progressTicker);
        this.danmakuError.removeCallbacks(this.danmakuErrorHide);
        saveProgress();
        if (this.detailView != null) {
            this.detailView.destroy();
        }
        if (this.commentsView != null) {
            this.commentsView.destroy();
        }
        if (this.relatedView != null) {
            this.relatedView.destroy();
        }
        Log.i("BiiBiiAgentBack", "destroy child views");
        this.main.removeCallbacks(this.arHintHideRunnable);
        this.main.removeCallbacks(this.adSkipNoticeHideRunnable);
        this.arCaptureToken++;
        this.recycleArStartFrame();
        try { this.arPool.shutdownNow(); } catch (Throwable ignored) {}
        this.danmaku.destroy();
        Log.i("BiiBiiAgentBack", "destroy danmaku done");
        PlaybackSession.detach(this.engine.player());
        if (!this.handedBack) {
            Log.i("BiiBiiAgentBack", "destroy engine.release start");
            this.engine.release();
            Log.i("BiiBiiAgentBack", "destroy engine.release done");
        }
        this.pool.shutdownNow();
        this.playbackPool.shutdownNow();
        this.main.removeCallbacksAndMessages(null);
        Log.i("BiiBiiAgentBack", "destroy done");
    }

}
