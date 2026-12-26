package com.biibiagent.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Choreographer;
import android.view.DisplayCutout;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.Toast;
import androidx.media3.extractor.metadata.dvbsi.AppInfoTableDecoder;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class FeedView extends FrameLayout {
    private static final int MAX_FEED_ITEMS = 100;
    private static final int STORY_BATCH_INITIAL = 4;
    private static final int STORY_BATCH_MORE = 2;
    private static final String TAG = "BiiBiiAgentFeed";
    static final int REFRESH_COLD = 0;
    static final int REFRESH_AUTO_BACK = 1;
    static final int REFRESH_TAB = 5;
    static final int REFRESH_SETTINGS = 12;
    private final CardAdapter adapter;
    private final BiliApi api;
    private final Context context;
    private final CookieStore cookies;
    private final List<VideoItem> deferredRows;
    private final Choreographer.FrameCallback driveFrame;
    private final BiliExtras extras;
    private final FeedPrefetchManager prefetcher;
    private boolean feedMovingAtTouch;
    private boolean feedPaused;
    private int filterFillBase;
    private int filterFillPasses;
    private boolean filterFilling;
    private long frameLastNs;
    private boolean keepScrollOnReset;
    private int restoredScrollIndex;
    private int restoredScrollOffset;
    private int fresh;
    private static final float FRICTIONLESS_DRAG = 1.5f;

    private boolean frictionlessActive;
    private float frictionlessCruiseSpeed;
    private double frictionlessElapsed;
    private float frictionlessStartSpeed;
    private long frictionlessLastAt;
    private int frictionlessLastOffset;
    private int frictionlessLoadAttempts;
    private boolean frictionlessLocked;
    private boolean frictionlessMonitoring;
    private boolean frictionlessPending;
    private float frictionlessRemainder;
    private final int frictionlessSlop;
    private float frictionlessSpeed;
    private long frictionlessStartAt;
    private long frictionlessLastScrollNs;
    private float gestureDownX;
    private float gestureDownY;
    private long gestureStartAt;
    private boolean hasMore;
    private final Host host;
    private ImmersiveFeedView immersive;
    private boolean immersiveMode;
    private final Set<String> storySeenBvids = new HashSet<>();
    private int storyCursor = 1;
    private int storyPending = 0;
    private int storyLoadStart = 0;
    private boolean storyAddedAny = false;
    private boolean storyFallbackActive = false;
    private FeedSkeletonView feedSkeleton;
    private boolean initialReadyReported;
    private final List<VideoItem> items;
    private GridLayoutManager layoutManager;
    private final RecyclerView list;
    private int loadVersion;
    private boolean loading;
    private int resetRetries;
    private final Handler main;
    private final Runnable monitorTick;
    private int nextPage;
    private final ExecutorService pool;
    private final ExecutorService feedLoadPool = Executors.newFixedThreadPool(2);
    private boolean searchDragging;
    private boolean searchFromLeft;
    private boolean searchOpen;
    private SearchView searchView;
    private boolean suppressCardTapForTouch;
    private long suppressCardTapUntil;
    private boolean toolbarHidden;
    private FrostedBackdropView topBlur;
    private boolean touching;
    private boolean trimming;
    private VelocityTracker velocityTracker;
    private final GridFeedBuffer gridBuffer = new GridFeedBuffer();
    private final Set<String> prefetchedCoverUrls = new LinkedHashSet<>();
    private int gridQueueToken = 0;
    private int gridNextPage = 1;
    private int gridFreshIndex = 1;
    private boolean gridHasMore = true;
    private boolean gridFetchingPage = false;
    private boolean gridPendingReplace = false;
    private int gridResetRetries = 0;
    private int gridConsecutiveFetches = 0;
    private boolean gridQueueCheckPosted = false;
    private int gridLastFocusRow = 0;
    private BiliApi.FeedQuery gridQuery = new BiliApi.FeedQuery();
    private boolean gridAppStarted = false;
    private BiliApi.FeedQuery loadQuery = new BiliApi.FeedQuery();
    private boolean loadAppStarted = false;
    private int loadEmptyFillPasses = 0;
    private int pendingRefreshReason = 0;
    private long lastFeedLoadAt = 0L;
    private long activityPausedAt = 0L;
    private final ArrayDeque<Long> diversityOwners = new ArrayDeque<>();
    private final ArrayDeque<String> diversityTitles = new ArrayDeque<>();
    private final Runnable gridQueueCheckRunnable = new Runnable() {
        @Override // java.lang.Runnable
        public void run() {
            FeedView.this.gridQueueCheckPosted = false;
            FeedView.this.ensureGridQueueWindow();
        }
    };

    interface Host {
        void onFeedReady();

        void onImmersiveChanged(boolean z);

        void onOpenPlayer(VideoItem videoItem, View view, ImmersiveFeedView.Handoff handoff);

        void onOpenComments(VideoItem videoItem, View view, ImmersiveFeedView.Handoff handoff);

        void onOpenProfile(long j);

        void onSearchVisibility(boolean z);

        void onToolbarHidden(boolean z);

        void onBackgroundPrepare(VideoItem videoItem, int qn);

        void onBackgroundPrepareCancel();
    }

    FeedView(final Context context, final BiliApi api, BiliExtras extras, CookieStore cookies, final Host host) {
        super(context);
        this.pool = Executors.newFixedThreadPool(2);
        this.main = new Handler(Looper.getMainLooper());
        this.deferredRows = new ArrayList();
        this.items = new ArrayList();
        this.immersiveMode = false;
        this.nextPage = 1;
        this.fresh = 1;
        this.loadVersion = 0;
        this.loading = false;
        this.hasMore = true;
        this.initialReadyReported = false;
        this.filterFillPasses = 0;
        this.filterFilling = false;
        this.filterFillBase = 0;
        this.trimming = false;
        this.searchOpen = false;
        this.searchDragging = false;
        this.searchFromLeft = false;
        this.toolbarHidden = false;
        this.feedMovingAtTouch = false;
        this.suppressCardTapForTouch = false;
        this.suppressCardTapUntil = 0L;
        this.touching = false;
        this.frictionlessPending = false;
        this.frictionlessMonitoring = false;
        this.frictionlessActive = false;
        this.frictionlessLocked = false;
        this.frictionlessStartAt = 0L;
        this.frictionlessLastAt = 0L;
        this.frictionlessLastOffset = 0;
        this.frictionlessSpeed = 0.0f;
        this.frictionlessStartSpeed = 0.0f;
        this.frictionlessCruiseSpeed = 0.0f;
        this.frictionlessElapsed = 0.0;
        this.frictionlessLoadAttempts = 0;
        this.frictionlessRemainder = 0.0f;
        this.frictionlessLastScrollNs = 0L;
        this.frameLastNs = 0L;
        this.driveFrame = new Choreographer.FrameCallback() {
        final FeedView f$0 = FeedView.this; // from class: com.biibiagent.app.FeedView$$ExternalSyntheticLambda1
            @Override // android.view.Choreographer.FrameCallback
            public final void doFrame(long j) {
                this.f$0.driveFrictionless(j);
            }
        };
        this.monitorTick = new Runnable() {
        final FeedView f$0 = FeedView.this; // from class: com.biibiagent.app.FeedView$$ExternalSyntheticLambda2
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.monitorFrictionless();
            }
        };
        this.context = context;
        this.api = api;
        this.extras = extras;
        this.cookies = cookies;
        this.host = host;
        FeedSeenStore.prewarm(context);
        this.prefetcher = new FeedPrefetchManager(context, api, cookies);
        this.fresh = storedFresh();
        this.frictionlessSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        int initialLayout = HomeFeedLayout.mode(context);
        this.immersiveMode = initialLayout == HomeFeedLayout.IMMERSIVE;
        setBackgroundColor(feedPaper());
        setClipChildren(true);
        this.list = new AnonymousClass1(context, context);
        this.layoutManager = new GridLayoutManager(context, 2);
        this.list.setLayoutManager(this.layoutManager);
        this.list.setHasFixedSize(true);
        this.list.setItemAnimator(null);
        this.list.setItemViewCacheSize(18);
        RecyclerView.RecycledViewPool recyclePool = new RecyclerView.RecycledViewPool();
        recyclePool.setMaxRecycledViews(0, 24);
        this.list.setRecycledViewPool(recyclePool);
        this.list.setBackgroundColor(feedPaper());
        this.list.setClipToPadding(false);
        this.list.setPadding(NativeTheme.dp(context, 2.0f), topInset(null), NativeTheme.dp(context, 2.0f), NativeTheme.dp(context, 104.0f) + bottomInset());
        this.adapter = new CardAdapter();
        this.list.setAdapter(this.adapter);
        this.list.addOnItemTouchListener(new RecyclerView.SimpleOnItemTouchListener() {
        final FeedView f$0 = FeedView.this; // from class: com.biibiagent.app.FeedView.2
            @Override // androidx.recyclerview.widget.RecyclerView.SimpleOnItemTouchListener, androidx.recyclerview.widget.RecyclerView.OnItemTouchListener
            public boolean onInterceptTouchEvent(RecyclerView recyclerView, MotionEvent event) {
                if (event.getActionMasked() == 0 && !FeedView.this.immersiveMode && api != null) {
                    View child = recyclerView.findChildViewUnder(event.getX(), event.getY());
                    int position = child == null ? -1 : recyclerView.getChildAdapterPosition(child);
                    if (position >= 0 && position < FeedView.this.items.size()) {
                        VideoItem item = (VideoItem) FeedView.this.items.get(position);
                        int touchQn = NativeTheme.quality(context);
                        api.promotePlayQuality(item, touchQn);
                        if (host != null && !FeedView.this.feedPaused && !FeedView.this.immersiveMode) {
                            host.onBackgroundPrepare(item, touchQn);
                        }
                        return false;
                    }
                    return false;
                }
                return false;
            }
        });
        addView(this.list, new FrameLayout.LayoutParams(-1, -1));
        this.list.setVisibility(this.immersiveMode ? 8 : 0);
        if (this.immersiveMode) {
            ensureImmersiveView();
            this.immersive.setVisibility(0);
            this.immersive.start();
        }
        int topHeight = topInset(null) + NativeTheme.dp(context, 14.0f);
        this.topBlur = new FrostedBackdropView(context);
        this.topBlur.setClickable(false);
        this.topBlur.setSource(this.list);
        this.topBlur.setFadeBottom(true);
        this.topBlur.setGpuBlurEnabled(false);
        this.topBlur.setTint(NativeTheme.glassChromeColor(context));
        addView(this.topBlur, new FrameLayout.LayoutParams(-1, topHeight));
        this.topBlur.setVisibility(this.immersiveMode ? 8 : 0);
        this.feedSkeleton = new FeedSkeletonView(context);
        this.feedSkeleton.setMode(initialLayout);
        addView(this.feedSkeleton, new FrameLayout.LayoutParams(-1, -1));
        setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
        final FeedView f$0 = FeedView.this; // from class: com.biibiagent.app.FeedView$$ExternalSyntheticLambda4
            @Override // android.view.View.OnApplyWindowInsetsListener
            public final WindowInsets onApplyWindowInsets(View view, WindowInsets windowInsets) {
                return this.f$0.lambda$new$0(view, windowInsets);
            }
        });
        requestApplyInsets();
        this.list.addOnScrollListener(new RecyclerView.OnScrollListener() {
        final FeedView f$0 = FeedView.this; // from class: com.biibiagent.app.FeedView.4
            private int lastDy = 0;

            @Override // androidx.recyclerview.widget.RecyclerView.OnScrollListener
            public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                if (FeedView.this.immersiveMode) {
                    return;
                }
                if (dy != 0 && (FeedView.this.frictionlessMonitoring || FeedView.this.frictionlessActive)) {
                    FeedView.this.frictionlessLastScrollNs = System.nanoTime();
                }
                if (!FeedView.this.isFrictionless()) {
                    FeedView.this.maybeLoadMore();
                }
                if (!FeedView.this.immersiveMode) {
                    FeedView.this.scheduleGridQueueCheck();
                }
            }

            @Override // androidx.recyclerview.widget.RecyclerView.OnScrollListener
            public void onScrollStateChanged(RecyclerView recyclerView, int state) {
                if (state == 1) {
                    FeedView.this.stopFrictionless(false);
                    return;
                }
                if (state == 2) {
                    if (FeedView.this.frictionlessPending && FrictionlessSettings.enabled(context)) {
                        FeedView.this.frictionlessPending = false;
                        FeedView.this.beginFrictionlessMonitor();
                        return;
                    }
                    return;
                }
                if (state == 0) {
                    FeedView.this.frictionlessPending = false;
                    if (FeedView.this.frictionlessActive || FeedView.this.frictionlessMonitoring) {
                        return;
                    }
                    FeedView.this.prefetchSources();
                    FeedView.this.flushDeferredRows();
                    FeedView.this.maybeLoadMore();
                    FeedView.this.trimIfNeeded();
                    FeedView.this.saveFeedState();
                    FeedView.this.updatePreparedTarget();
                }
            }
        });
        this.context.getSharedPreferences("biibiagent_feed_cache", 0).edit().clear().apply();
        post(new Runnable() {
        final FeedView f$0 = FeedView.this; // from class: com.biibiagent.app.FeedView$$ExternalSyntheticLambda5
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.loadInitial();
            }
        });
    }

    /** Build the immersive (Douyin) feed lazily, only when that mode is actually used. */
    private void ensureImmersiveView() {
        if (this.immersive != null) return;
        final Context context = this.context;
        final BiliApi api = this.api;
        final CookieStore cookies = this.cookies;
        final FeedView.Host host = this.host;
        ImmersiveFeedView view = new ImmersiveFeedView(context, api, cookies, new ImmersiveFeedView.Listener() {
        final FeedView f$0 = FeedView.this; // from class: com.biibiagent.app.FeedView.3
            @Override // com.biibiagent.app.ImmersiveFeedView.Listener
            public void onOpen(VideoItem item, View source, ImmersiveFeedView.Handoff handoff) {
                if (host != null) {
                    host.onOpenPlayer(item, source, handoff);
                }
            }

            @Override // com.biibiagent.app.ImmersiveFeedView.Listener
            public void onOpenComments(VideoItem item, View source, ImmersiveFeedView.Handoff handoff) {
                if (host != null) {
                    host.onOpenComments(item, source, handoff);
                }
            }

            @Override // com.biibiagent.app.ImmersiveFeedView.Listener
            public void onProfile(long mid) {
                if (host != null) {
                    host.onOpenProfile(mid);
                }
            }

            @Override // com.biibiagent.app.ImmersiveFeedView.Listener
            public void onNeedMore() {
                FeedView.this.load(false);
            }

            @Override // com.biibiagent.app.ImmersiveFeedView.Listener
            public void onDiscardFront(int count) {
                FeedView.this.discardImmersiveFront(count);
            }
        });
        view.setVisibility(this.immersiveMode ? 0 : 8);
        int listIndex = this.list == null ? -1 : indexOfChild(this.list);
        if (listIndex >= 0) {
            addView(view, listIndex + 1, new FrameLayout.LayoutParams(-1, -1));
        } else {
            addView(view, new FrameLayout.LayoutParams(-1, -1));
        }
        this.immersive = view;
    }

    /* JADX INFO: renamed from: com.biibiagent.app.FeedView$1, reason: invalid class name */
    class AnonymousClass1 extends RecyclerView {
        private VelocityTracker touchTracker;
        final /* synthetic */ Context val$context;

        /* JADX WARN: 'super' call moved to the top of the method (can break code semantics) */
        AnonymousClass1(Context context, Context context2) {
            super(context);
            this.val$context = context2;
        }

        @Override // android.view.ViewGroup, android.view.View
        public boolean dispatchTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == 0) {
                FeedView.this.touching = true;
                FeedView.this.suppressCardTapForTouch = FeedView.this.isFeedMoving();
                FeedView.this.stopFrictionless(false);
            }
            float launchSpeed = 0.0f;
            if (FrictionlessSettings.enabled(this.val$context)) {
                switch (event.getActionMasked()) {
                    case 0:
                        if (this.touchTracker != null) {
                            this.touchTracker.recycle();
                        }
                        this.touchTracker = VelocityTracker.obtain();
                        this.touchTracker.addMovement(event);
                        break;
                    case 1:
                        if (this.touchTracker != null) {
                            this.touchTracker.addMovement(event);
                            this.touchTracker.computeCurrentVelocity(1000);
                            float vy = this.touchTracker.getYVelocity();
                            if (vy < this.val$context.getResources().getDisplayMetrics().density * (-900.0f) && canScrollVertically(1)) {
                                launchSpeed = -vy;
                            }
                            this.touchTracker.recycle();
                            this.touchTracker = null;
                        }
                        break;
                    case 2:
                        if (this.touchTracker != null) {
                            this.touchTracker.addMovement(event);
                        }
                        break;
                    case 3:
                        if (this.touchTracker != null) {
                            this.touchTracker.recycle();
                            this.touchTracker = null;
                        }
                        break;
                }
            }
            if (event.getActionMasked() == 1 || event.getActionMasked() == 3) {
                FeedView.this.touching = false;
                if (!FeedView.this.isFeedMoving()) {
                    FeedView.this.prefetchSources();
                }
                if (!FeedView.this.deferredRows.isEmpty()) {
                    Handler handler = FeedView.this.main;
                    final FeedView feedView = FeedView.this;
                    handler.postDelayed(new Runnable() {
        final AnonymousClass1 f$0 = AnonymousClass1.this; // from class: com.biibiagent.app.FeedView$1$$ExternalSyntheticLambda0
                        @Override // java.lang.Runnable
                        public final void run() {
                            feedView.flushDeferredRows();
                        }
                    }, 120L);
                }
            }
            boolean handled = super.dispatchTouchEvent(event);
            if (launchSpeed > 0.0f && FrictionlessSettings.enabled(this.val$context)
                && !FeedView.this.immersiveMode && canScrollVertically(1)) {
                FeedView.this.startFrictionlessMotion(launchSpeed);
            }
            return handled;
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ WindowInsets lambda$new$0(View view, WindowInsets insets) {
        final FeedView f$0 = FeedView.this;
        updateTopLayout(insets);
        return insets;
    }

    private int feedPaper() {
        return this.immersiveMode ? NativeTheme.background(this.context) : NativeTheme.feedBackground(this.context);
    }

    private void applyFeedPaper() {
        int color = feedPaper();
        setBackgroundColor(color);
        this.list.setBackgroundColor(color);
    }

    private void prefetchCovers(int start, int count) {
        if (this.immersiveMode || this.feedPaused || this.items.isEmpty() || count <= 0) {
            return;
        }
        int first = Math.max(0, Math.min(this.items.size() - 1, start));
        int end = Math.min(this.items.size(), first + count);
        for (int i = first; i < end; i++) {
            prefetchCoverItem(this.items.get(i));
        }
    }

    private void prefetchCoverItems(List<VideoItem> rows, int count) {
        if (this.immersiveMode || this.feedPaused || rows == null || rows.isEmpty() || count <= 0) {
            return;
        }
        int end = Math.min(rows.size(), count);
        for (int i = 0; i < end; i++) {
            prefetchCoverItem(rows.get(i));
        }
    }

    private void prefetchCoverItem(VideoItem item) {
        if (item == null || this.immersiveMode || this.feedPaused) {
            return;
        }
        boolean hasPic = item.pic != null && !item.pic.isEmpty();
        boolean hasPic43 = item.pic43 != null && !item.pic43.isEmpty();
        if (!hasPic && !hasPic43) {
            return;
        }
        String url = HomeGridCardView.coverUrl(item.pic, item.pic43);
        if (url == null || url.isEmpty() || !this.prefetchedCoverUrls.add(url)) {
            return;
        }
        if (this.prefetchedCoverUrls.size() > 96) {
            Iterator<String> oldest = this.prefetchedCoverUrls.iterator();
            if (oldest.hasNext()) {
                oldest.next();
                oldest.remove();
            }
        }
        Glide.with(this.context).downloadOnly().load(url)
            .diskCacheStrategy(DiskCacheStrategy.DATA)
            .priority(com.bumptech.glide.Priority.LOW)
            .preload();
    }

    private int bottomInset() {
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : NativeTheme.dp(this.context, 24.0f);
    }

    private int statusBar() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : NativeTheme.dp(this.context, 24.0f);
    }

    private int topInset(WindowInsets insets) {
        DisplayCutout cutout;
        if (insets == null) {
            insets = getRootWindowInsets();
        }
        int top = insets == null ? 0 : insets.getSystemWindowInsetTop();
        if (Build.VERSION.SDK_INT >= 28 && insets != null && (cutout = insets.getDisplayCutout()) != null) {
            top = Math.max(top, cutout.getSafeInsetTop());
        }
        return top > 0 ? top : statusBar();
    }

    private void updateTopLayout(WindowInsets insets) {
        int top = topInset(insets);
        if (this.list != null) {
            this.list.setPadding(NativeTheme.dp(this.context, 2.0f), top, NativeTheme.dp(this.context, 2.0f), NativeTheme.dp(this.context, 104.0f) + bottomInset());
        }
        if (this.topBlur != null) {
            int height = NativeTheme.dp(this.context, 14.0f) + top;
            ViewGroup.LayoutParams params = this.topBlur.getLayoutParams();
            if (params != null && params.height != height) {
                params.height = height;
                this.topBlur.setLayoutParams(params);
            }
            this.topBlur.setFadeStops(top / height, 1.0f);
        }
    }

    private int storedFresh() {
        SharedPreferences prefs = this.context.getSharedPreferences("biibiagent_feed_seed", 0);
        return Math.max(1, prefs.getInt("fresh_next", 1));
    }

    private void storeFresh(int value) {
        SharedPreferences prefs = this.context.getSharedPreferences("biibiagent_feed_seed", 0);
        prefs.edit().putInt("fresh_next", Math.max(1, value)).putLong("fresh_at", System.currentTimeMillis() / 1000).apply();
    }

    private void restoreFeedState() {
        try {
            SharedPreferences prefs = this.context.getSharedPreferences("biibiagent_feed_cache", 0);
            long savedAt = prefs.getLong("saved_at", 0L);
            if (savedAt <= 0L || System.currentTimeMillis() - savedAt > 259200000L) {
                return;
            }
            JSONArray array = new JSONArray(prefs.getString("items", "[]"));
            List<VideoItem> rows = new ArrayList<>();
            for (int i = 0; i < array.length(); i += 1) {
                VideoItem item = VideoItem.from(array.optJSONObject(i));
                if (item != null && item.bvid != null && !item.bvid.isEmpty()) {
                    rows.add(item);
                }
            }
            if (rows.isEmpty()) {
                return;
            }
            this.items.clear();
            this.items.addAll(rows);
            this.adapter.setItems(rows);
            this.restoredScrollIndex = Math.max(0, prefs.getInt("index", 0));
            this.restoredScrollOffset = prefs.getInt("offset", 0);
            this.keepScrollOnReset = true;
            if (this.immersiveMode) {
                syncImmersive();
            } else {
                this.list.post(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        if (FeedView.this.layoutManager != null && FeedView.this.adapter.getItemCount() > 0) {
                            int index = Math.max(0, Math.min(FeedView.this.restoredScrollIndex, FeedView.this.adapter.getItemCount() - 1));
                            FeedView.this.layoutManager.scrollToPositionWithOffset(index, FeedView.this.restoredScrollOffset);
                        }
                    }
                });
            }
            reportInitialReady();
        } catch (Throwable ignored) {
        }
    }

    private void saveFeedState() {
        if (this.items.isEmpty()) {
            return;
        }
        try {
            JSONArray array = new JSONArray();
            int count = Math.min(20, this.items.size());
            for (int i = 0; i < count; i += 1) {
                array.put(feedItemJson(this.items.get(i)));
            }
            int index = 0;
            int offset = 0;
            if (!this.immersiveMode && this.layoutManager != null) {
                index = Math.max(0, this.layoutManager.findFirstVisibleItemPosition());
                View first = this.layoutManager.findViewByPosition(index);
                if (first != null) {
                    offset = first.getTop() - this.list.getPaddingTop();
                }
            }
            this.context.getSharedPreferences("biibiagent_feed_cache", 0).edit()
                .putString("items", array.toString())
                .putInt("index", index)
                .putInt("offset", offset)
                .putLong("saved_at", System.currentTimeMillis())
                .apply();
        } catch (Throwable ignored) {
        }
    }

    private JSONObject feedItemJson(VideoItem item) {
        JSONObject out = new JSONObject();
        try {
            out.put("bvid", item.bvid);
            out.put("aid", item.aid);
            out.put("cid", item.cid);
            out.put("mid", item.mid);
            out.put("title", item.title);
            out.put("pic", item.pic);
            out.put("owner", item.owner);
            out.put("ownerFace", item.ownerFace);
            out.put("duration", item.duration);
            out.put("durationSec", item.durationSec);
            out.put("aspect", (double) item.aspect);
            out.put("play", item.play);
            out.put("like", item.like);
            out.put("coin", item.coin);
            out.put("favorite", item.favorite);
            out.put("reply", item.reply);
            out.put("playText", item.playText);
            out.put("pubdate", item.pubdate);
            out.put("desc", item.desc);
            out.put("progress", item.progressSec);
        } catch (Throwable ignored) {
        }
        return out;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void loadInitial() {
        load(true);
    }

    void reloadWithFilters() {
        this.pendingRefreshReason = REFRESH_SETTINGS;
        load(true);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void load(boolean reset) {
        load(reset, false);
    }

    private void load(final boolean reset, final boolean allowCruise) {
        if (this.cookies != null && !this.cookies.loggedIn()) {
            return;
        }
        if (!this.immersiveMode) {
            if (reset) {
                int reason = this.pendingRefreshReason;
                this.pendingRefreshReason = 0;
                resetGridQueue(reason);
            } else {
                scheduleGridQueueCheck();
            }
            return;
        }
        if (useStorySource()) {
            loadStory(reset, allowCruise);
            return;
        }
        if (this.loading && !reset) {
            return;
        }
        if (!this.hasMore && !reset) {
            return;
        }
        if (reset || !isFrictionless() || allowCruise) {
            if (reset) {
                this.loadVersion++;
                this.loadEmptyFillPasses = 0;
                this.diversityOwners.clear();
                this.diversityTitles.clear();
                this.api.clearRecommendCache();
                int reason = this.pendingRefreshReason;
                this.pendingRefreshReason = 0;
                boolean app = FeedSourceSettings.useApp(this.context);
                BiliApi.FeedQuery q = new BiliApi.FeedQuery();
                q.app = app;
                q.page = 1;
                q.ps = 20;
                int[] screen = feedScreenSize();
                q.screenWidth = screen[0];
                q.screenHeight = screen[1];
                if (app) {
                    boolean resumeExisting = this.loadAppStarted && this.loadQuery.app
                        && this.loadQuery.appCursor != null && !this.loadQuery.appCursor.isEmpty();
                    q.appCursor = resumeExisting ? this.loadQuery.appCursor : "0";
                    q.appFlush = resumeExisting ? (reason > 0 ? reason : REFRESH_TAB) : REFRESH_COLD;
                    q.appPull = true;
                    this.loadAppStarted = true;
                } else {
                    q.freshIdx = storedFresh();
                    q.fresh1h = q.freshIdx;
                    q.brush = q.freshIdx;
                    q.fetchRow = 1;
                    q.lastShowList = FeedSeenStore.buildWebLastShowList(this.context, 100);
                }
                Log.i(TAG, "immersive reset source=" + (app ? "app" : "web") + " reason=" + reason
                    + " cursor=" + q.appCursor + " flush=" + q.appFlush + " fresh=" + q.freshIdx);
                this.loadQuery = q;
                this.nextPage = 1;
                this.fresh = q.freshIdx;
                this.hasMore = true;
                this.filterFillPasses = 0;
                this.filterFilling = false;
                this.filterFillBase = 0;
            }
            this.loading = true;
            final int version = this.loadVersion;
            final int page = this.nextPage;
            final BiliApi.FeedQuery query = this.loadQuery.copy();
            query.page = page;
            query.ps = 20;
            this.feedLoadPool.execute(new Runnable() {
        final FeedView f$0 = FeedView.this; // from class: com.biibiagent.app.FeedView$$ExternalSyntheticLambda12
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$load$4(page, query, version, reset, allowCruise);
                }
            });
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$load$4(final int page, final BiliApi.FeedQuery query,
                                             final int version, final boolean reset, final boolean allowCruise) {
        JSONObject result = this.api.recommendFeed(query);
        final JSONObject selected = (result != null && result.optBoolean("ok", false)) ? result : null;
        this.main.post(new Runnable() {
        final FeedView f$0 = FeedView.this; // from class: com.biibiagent.app.FeedView$$ExternalSyntheticLambda9
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$load$3(version, selected, reset, allowCruise, page, query);
            }
        });
    }

    private boolean useStorySource() {
        return this.immersiveMode && !this.storyFallbackActive && HomeFeedLayout.isVerticalStory(this.context);
    }

    private void loadStory(final boolean reset, boolean allowCruise) {
        if (this.loading && !reset) {
            return;
        }
        if (!this.hasMore && !reset) {
            return;
        }
        if (!reset && isFrictionless() && !allowCruise) {
            return;
        }
        if (reset) {
            this.loadVersion++;
            this.nextPage = 1;
            this.hasMore = true;
            this.filterFillPasses = 0;
            this.filterFilling = false;
            this.filterFillBase = 0;
            this.storySeenBvids.clear();
            this.storyCursor = 1;
            this.items.clear();
            this.adapter.setItems(new ArrayList());
            if (this.immersive != null) {
                this.immersive.setItems(new ArrayList());
            }
        }
        final int version = this.loadVersion;
        final boolean resetLoad = reset;
        this.storyLoadStart = reset ? 0 : this.adapter.getItemCount();
        this.storyAddedAny = false;
        int batchCount = reset ? STORY_BATCH_INITIAL : STORY_BATCH_MORE;
        this.loading = true;
        this.storyPending = batchCount;
        for (int i = 0; i < batchCount; i++) {
            final int idx = this.storyCursor++;
            final boolean first = reset && i == 0;
            this.feedLoadPool.execute(new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                    JSONObject result;
                    try {
                        result = FeedView.this.api.storyFeed(idx, first);
                    } catch (Throwable error) {
                        result = null;
                    }
                    final JSONObject loaded = result;
                    FeedView.this.main.post(new Runnable() {
                        @Override // java.lang.Runnable
                        public void run() {
                            FeedView.this.onStoryResult(version, resetLoad, loaded);
                        }
                    });
                }
            });
        }
    }

    private void onStoryResult(final int version, final boolean reset, JSONObject value) {
        if (version != this.loadVersion || !useStorySource()) {
            return;
        }
        try {
            List<VideoItem> rawRows = value != null && value.optBoolean("ok", false) ? parseItems(value) : new ArrayList<>();
            List<VideoItem> unique = new ArrayList<>();
            for (VideoItem item : rawRows) {
                if (item == null || item.bvid == null || item.bvid.isEmpty()) {
                    continue;
                }
                if (this.storySeenBvids.add(item.bvid)) {
                    unique.add(item);
                }
            }
            List<VideoItem> rows = acceptIncomingRows(
                FeedFilterSettings.filter(this.context, unique), false, "story");
            if (!rows.isEmpty()) {
                this.items.addAll(rows);
                this.adapter.append(rows);
                this.storyAddedAny = true;
                syncImmersive();
                saveFeedState();
            }
        } catch (Throwable error) {
            Log.w(TAG, "story result failed", error);
        }
        if (this.storyPending > 0) {
            this.storyPending--;
        }
        if (this.storyPending > 0) {
            return;
        }
        this.loading = false;
        if (this.storyAddedAny) {
            this.resetRetries = 0;
            fillFilteredFeed(this.storyLoadStart);
            return;
        }
        if (!this.items.isEmpty()) {
            syncImmersive();
            fillFilteredFeed(this.storyLoadStart);
            return;
        }
        if (reset && this.resetRetries < 2) {
            this.resetRetries++;
            this.main.postDelayed(new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                    if (version == FeedView.this.loadVersion && FeedView.this.items.isEmpty() && FeedView.this.useStorySource()) {
                        FeedView.this.load(true);
                    }
                }
            }, 700L);
            return;
        }
        this.storyFallbackActive = true;
        this.hasMore = true;
        this.resetRetries = 0;
        this.nextPage = 1;
        load(true);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$load$3(int version, JSONObject value, boolean reset, boolean allowCruise, int page, BiliApi.FeedQuery query) {
        if (version != this.loadVersion) {
            return;
        }
        this.loading = false;
        if (value == null || !value.optBoolean("ok", false)) {
            if (reset && this.adapter.getItemCount() == 0 && this.resetRetries < 2) {
                this.resetRetries++;
                this.main.postDelayed(new Runnable() {
                    @Override // java.lang.Runnable
                    public final void run() {
                        if (version == FeedView.this.loadVersion) {
                            FeedView.this.load(true);
                        }
                    }
                }, 700L);
                return;
            }
            if (reset || this.adapter.getItemCount() == 0) {
                reportInitialReady();
                return;
            }
            return;
        }
        List<VideoItem> rawRows = parseItems(value);
        if (reset) {
            this.items.clear();
            this.adapter.setItems(new ArrayList<>());
            if (this.immersive != null) this.immersive.setItems(new ArrayList<>());
        }
        List<VideoItem> rows = acceptIncomingRows(
            FeedFilterSettings.filter(this.context, rawRows), false, "immersive page=" + page);
        String source = value.optString("source", query.app ? "app" : "web");
        int rawCount = value.optInt("raw_count", rawRows.size());
        this.hasMore = rawCount > 0 || value.optBoolean("has_more", false);
        int rowsFetched = value.optInt("rows_fetched", Math.max(1, (rawCount + 3) / 4));
        int nextPage = page + 1;
        query.page = nextPage;
        if ("app".equals(source)) {
            String nextCursor = value.optString("next_cursor", "");
            if (nextCursor != null && !nextCursor.isEmpty()) query.appCursor = nextCursor;
            else this.hasMore = false;
            query.appFlush = 8;
            query.appPull = false;
        }
        query.freshIdx = Math.max(1, query.freshIdx + 1);
        query.fresh1h = Math.max(1, query.fresh1h + 1);
        query.brush = Math.max(1, query.brush + 1);
        query.fetchRow = Math.max(1, query.fetchRow + rowsFetched);
        query.lastShowList = query.app ? "" : FeedSeenStore.buildWebLastShowList(this.context, 100);
        this.loadQuery = query.copy();
        this.nextPage = nextPage;
        this.fresh = query.freshIdx;
        storeFresh(this.fresh);
        this.lastFeedLoadAt = SystemClock.elapsedRealtime();
        if (this.hasMore) {
            this.api.prefetchRecommend(query.copy());
        }
        if (!rows.isEmpty()) {
            this.loadEmptyFillPasses = 0;
        }
        if (reset) {
            this.resetRetries = 0;
            this.deferredRows.clear();
            final boolean keepScroll = this.keepScrollOnReset && !rows.isEmpty();
            final int keepIndex = this.restoredScrollIndex;
            final int keepOffset = this.restoredScrollOffset;
            this.items.clear();
            this.items.addAll(rows);
            this.adapter.setItems(rows);
            if (keepScroll) {
                this.keepScrollOnReset = false;
                this.list.post(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        if (FeedView.this.layoutManager != null) {
                            int index = Math.max(0, Math.min(keepIndex, FeedView.this.adapter.getItemCount() - 1));
                            FeedView.this.layoutManager.scrollToPositionWithOffset(index, keepOffset);
                        }
                    }
                });
            } else {
                this.keepScrollOnReset = false;
                this.list.scrollToPosition(0);
            }
            syncImmersive();
            saveFeedState();
            this.main.postDelayed(new Runnable() {
        final FeedView f$0 = FeedView.this; // from class: com.biibiagent.app.FeedView$$ExternalSyntheticLambda14
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$load$1();
                }
            }, 250L);
            this.main.post(new Runnable() {
        final FeedView f$0 = FeedView.this; // from class: com.biibiagent.app.FeedView$$ExternalSyntheticLambda15
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.prefetchSources();
                }
            });
            if (!FeedFilterSettings.isActive(this.context) || !rows.isEmpty()) {
                reportInitialReady();
            }
            fillFilteredFeed(0);
        } else {
            if (isFrictionless() && !allowCruise) {
                this.deferredRows.addAll(rows);
                return;
            }
            final int appendStart = this.adapter.getItemCount();
            this.adapter.append(rows);
            this.items.addAll(rows);
            this.main.postDelayed(new Runnable() {
        final FeedView f$0 = FeedView.this; // from class: com.biibiagent.app.FeedView$$ExternalSyntheticLambda16
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$load$2(appendStart);
                }
            }, 250L);
            this.main.post(new Runnable() {
        final FeedView f$0 = FeedView.this; // from class: com.biibiagent.app.FeedView$$ExternalSyntheticLambda15
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.prefetchSources();
                }
            });
            Log.d(TAG, "append page=" + page + " rows=" + rows.size() + " items=" + this.items.size() + " adapter=" + this.adapter.getItemCount());
            syncImmersive();
            if (allowCruise) {
                this.frictionlessLoadAttempts = 0;
            }
            fillFilteredFeed(appendStart);
        }
        prefetchSources();
        updatePreparedTarget();
        if (!this.immersiveMode) {
            this.main.post(new FeedView$$ExternalSyntheticLambda17(this));
        }
        if (rows.isEmpty() && this.hasMore && this.loadEmptyFillPasses < 5) {
            final int fillVersion = version;
            this.loadEmptyFillPasses++;
            this.main.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (fillVersion == FeedView.this.loadVersion && !FeedView.this.loading
                        && FeedView.this.hasMore) {
                        FeedView.this.load(false);
                    }
                }
            }, 140L);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$load$1() {
        prefetchCovers(0, 12);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$load$2(int appendStart) {
        prefetchCovers(appendStart, 8);
    }

    private void reportInitialReady() {
        if (this.initialReadyReported) {
            return;
        }
        this.initialReadyReported = true;
        hideFeedSkeleton();
        this.host.onFeedReady();
    }

    private void showFeedSkeleton(int mode) {
        if (this.feedSkeleton == null) {
            this.feedSkeleton = new FeedSkeletonView(this.context);
            addView(this.feedSkeleton, new FrameLayout.LayoutParams(-1, -1));
        }
        this.feedSkeleton.setMode(mode);
        this.feedSkeleton.setVisibility(0);
        this.feedSkeleton.bringToFront();
    }

    private void hideFeedSkeleton() {
        if (this.feedSkeleton != null) {
            this.feedSkeleton.setVisibility(8);
        }
    }

    private void fillFilteredFeed(int appendStart) {
        if (!FeedFilterSettings.isActive(this.context)) {
            this.filterFilling = false;
            reportInitialReady();
            return;
        }
        if (this.adapter.getItemCount() > 0) {
            reportInitialReady();
        }
        if (!this.filterFilling) {
            this.filterFillBase = appendStart;
        }
        int added = this.adapter.getItemCount() - this.filterFillBase;
        if (added >= 20 || !this.hasMore || this.filterFillPasses >= 8) {
            this.filterFilling = false;
            this.filterFillPasses = 0;
            reportInitialReady();
        } else {
            this.filterFilling = true;
            this.filterFillPasses++;
            this.main.postDelayed(new Runnable() {
        final FeedView f$0 = FeedView.this; // from class: com.biibiagent.app.FeedView$$ExternalSyntheticLambda13
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$fillFilteredFeed$5();
                }
            }, 120L);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$fillFilteredFeed$5() {
        if (!this.hasMore || this.loading) {
            return;
        }
        load(false, true);
    }

    private List<VideoItem> parseItems(JSONObject json) {
        List<VideoItem> rows = new ArrayList<>();
        JSONArray array = json.optJSONArray("items");
        if (array == null) {
            return rows;
        }
        for (int i = 0; i < array.length(); i++) {
            JSONObject row = array.optJSONObject(i);
            if (row != null) {
                rows.add(VideoItem.from(row));
            }
        }
        return rows;
    }

    private int[] feedScreenSize() {
        int width = 1080;
        int height = 2400;
        try {
            android.util.DisplayMetrics metrics = this.context.getResources().getDisplayMetrics();
            if (metrics.widthPixels > 0) width = metrics.widthPixels;
            if (metrics.heightPixels > 0) height = metrics.heightPixels;
        } catch (Throwable ignored) {
        }
        return new int[]{width, height};
    }

    private static String feedKey(VideoItem item) {
        if (item == null) return "";
        if (item.bvid != null && !item.bvid.isEmpty()) return item.bvid;
        if (item.aid > 0) return "a" + item.aid;
        return "";
    }

    private boolean listContainsKey(List<VideoItem> list, String key) {
        if (list == null || key == null || key.isEmpty()) return false;
        for (VideoItem item : list) {
            if (key.equals(feedKey(item))) return true;
        }
        return false;
    }

    private static String normalizeTitleKey(String title) {
        if (title == null) return "";
        String value = title.toLowerCase(Locale.ROOT)
            .replaceAll("\\s+", "")
            .replaceAll("[\\p{Punct}，。！？、：；（）【】《》“”‘’·]", "");
        return value.length() > 48 ? value.substring(0, 48) : value;
    }

    private boolean diversityAllows(VideoItem item) {
        long ownerKey = item.mid > 0 ? item.mid
            : (item.owner == null || item.owner.isEmpty() ? 0L : (long) item.owner.hashCode());
        if (ownerKey != 0L && this.diversityOwners.contains(ownerKey)) return false;
        String titleKey = normalizeTitleKey(item.title);
        return titleKey.length() < 4 || !this.diversityTitles.contains(titleKey);
    }

    private void recordDiversity(VideoItem item) {
        long ownerKey = item.mid > 0 ? item.mid
            : (item.owner == null || item.owner.isEmpty() ? 0L : (long) item.owner.hashCode());
        if (ownerKey != 0L) {
            this.diversityOwners.addLast(ownerKey);
            while (this.diversityOwners.size() > 6) this.diversityOwners.removeFirst();
        }
        String titleKey = normalizeTitleKey(item.title);
        if (titleKey.length() >= 4) {
            this.diversityTitles.addLast(titleKey);
            while (this.diversityTitles.size() > 8) this.diversityTitles.removeFirst();
        }
    }

    /**
     * Local hygiene shared by the App and Web feeds: duplicate identity inside the
     * current queue plus locally hidden ("不感兴趣") cards. Watched-card filtering is
     * intentionally left to Bilibili's server-side recommendation state, matching the
     * official clients; the shown store is kept only for Web {@code last_showlist}.
     */
    private List<VideoItem> acceptIncomingRows(List<VideoItem> input, boolean diversity, String tag) {
        return acceptIncomingRows(input, diversity, tag, false);
    }

    private List<VideoItem> acceptIncomingRows(List<VideoItem> input, boolean diversity, String tag, boolean evenOnly) {
        List<VideoItem> out = new ArrayList<>();
        if (input == null || input.isEmpty()) return out;
        Set<String> batch = new HashSet<>();
        int dup = 0;
        int seen = 0;
        int hidden = 0;
        int diverse = 0;
        for (VideoItem item : input) {
            if (item == null) continue;
            String key = feedKey(item);
            if (key.isEmpty()) continue;
            if (!batch.add(key)) {
                dup++;
                continue;
            }
            boolean checkCurrent = this.immersiveMode || !this.gridPendingReplace;
            if ((checkCurrent && listContainsKey(this.items, key))
                || (!this.immersiveMode && this.gridBuffer.containsBvid(item.bvid, item.aid))) {
                dup++;
                continue;
            }
            if (FeedSeenStore.isHidden(this.context, item)) {
                hidden++;
                continue;
            }
            out.add(item);
        }
        if (evenOnly && (out.size() & 1) == 1) {
            // The grid buffer stores rows as item pairs; drop the odd tail so
            // a page with ads/live cards filtered out cannot shift card pairs.
            out.remove(out.size() - 1);
        }
        if (!out.isEmpty()) {
            FeedSeenStore.markShown(this.context, out);
        }
        Log.i(TAG, tag + " accept=" + out.size() + " in=" + input.size()
            + " dup=" + dup + " seen=" + seen + " hidden=" + hidden
            + " diverse=" + diverse + " shown=" + FeedSeenStore.shownCount(this.context));
        return out;
    }

    private void onCardFeedback(final VideoItem item, final int reasonId) {
        if (item == null) return;
        FeedSeenStore.markHidden(this.context, item);
        if (!this.immersiveMode) {
            this.gridBuffer.removeBvid(item.bvid, item.aid);
            replaceGridItemsFromBuffer(false);
            scheduleGridQueueCheck();
        } else {
            String key = feedKey(item);
            for (int i = this.adapter.getItemCount() - 1; i >= 0; i -= 1) {
                if (key.equals(feedKey(this.adapter.items.get(i)))) {
                    this.adapter.items.remove(i);
                    this.adapter.notifyItemRemoved(i);
                }
            }
            for (int i = this.items.size() - 1; i >= 0; i -= 1) {
                if (key.equals(feedKey(this.items.get(i)))) this.items.remove(i);
            }
            syncImmersive();
        }
        final String successMessage = reasonId == 4
            ? "已反馈：将减少该 UP 主的内容推荐" : "已反馈：将减少相似内容推荐";
        final BiliExtras target = this.extras;
        try {
            this.feedLoadPool.execute(new Runnable() {
                @Override
                public void run() {
                    JSONObject result = null;
                    try {
                        if (target != null) result = target.dislikeRecommendation(item, reasonId);
                    } catch (Throwable error) {
                        Log.w(TAG, "feedback failed", error);
                    }
                    final boolean ok = result != null && result.optBoolean("ok", false);
                    FeedView.this.main.post(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(FeedView.this.context,
                                ok ? successMessage : "已隐藏该内容（反馈上报失败，已本地生效）",
                                Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            });
        } catch (Throwable error) {
            Log.w(TAG, "feedback schedule failed", error);
        }
        Toast.makeText(this.context, "已隐藏该内容，正在上报反馈…", Toast.LENGTH_SHORT).show();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void prefetchSources() {
        if (this.immersiveMode || this.items.isEmpty() || this.api == null
                || this.cookies == null || !this.cookies.loggedIn()) {
            return;
        }
        this.prefetcher.setQueue(new ArrayList<>(this.items), NativeTheme.quality(this.context));
    }

    private VideoItem focusItemForPrepare() {
        if (this.items.isEmpty()) {
            return null;
        }
        int row = this.gridLastFocusRow;
        GridFocusAnchor focus = captureGridFocusAnchor();
        if (focus != null) {
            row = focus.row;
            this.gridLastFocusRow = row;
        }
        int index = Math.max(0, row * 2);
        if (index >= this.items.size()) {
            index = this.items.size() - 1;
        }
        return this.items.get(index);
    }

    private void updatePreparedTarget() {
        if (this.immersiveMode || this.feedPaused || this.host == null || this.items.isEmpty()
                || this.api == null || this.cookies == null || !this.cookies.loggedIn()) {
            return;
        }
        VideoItem target = focusItemForPrepare();
        if (target != null) {
            this.host.onBackgroundPrepare(target, NativeTheme.quality(this.context));
        }
    }

    @Override // android.view.ViewGroup, android.view.View
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateSystemGestureExclusions();
        updateTopLayout(null);
        requestApplyInsets();
    }

    @Override // android.view.ViewGroup, android.view.View
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
    }

    @Override // android.view.View
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateSystemGestureExclusions();
        updateTopLayout(null);
    }

    private void updateSystemGestureExclusions() {
    }

    @Override // android.view.ViewGroup
    public boolean onInterceptTouchEvent(MotionEvent event) {
        if (this.searchOpen) {
            return false;
        }
        switch (event.getActionMasked()) {
            case 0:
                this.gestureDownX = event.getX();
                this.gestureDownY = event.getY();
                this.gestureStartAt = System.currentTimeMillis();
                this.searchDragging = false;
                this.feedMovingAtTouch = isFeedMoving();
                return false;
            case 1:
            default:
                return false;
            case 2:
                float dx = event.getX() - this.gestureDownX;
                float dy = event.getY() - this.gestureDownY;
                float width = Math.max(1, getWidth());
                boolean leftZone = this.gestureDownX < width / 6.0f;
                boolean rightZone = this.gestureDownX > (5.0f * width) / 6.0f;
                if (this.searchDragging || this.feedMovingAtTouch || Math.abs(dx) <= NativeTheme.dp(this.context, 28.0f) || Math.abs(dx) <= Math.abs(dy) * 1.3f) {
                    return false;
                }
                // Either screen edge can drag the search panel inward when enabled.
                if (PlaybackSettings.searchSwipe(this.context)
                    && ((rightZone && dx < 0.0f) || (leftZone && dx > 0.0f))) {
                    beginSearchDrag(leftZone);
                    this.searchDragging = true;
                    return true;
                }
                this.suppressCardTapUntil = System.currentTimeMillis() + 600;
                return false;
        }
    }

    @Override // android.view.View
    public boolean onTouchEvent(MotionEvent event) {
        float translation;
        float fMax;
        if (!this.searchDragging) {
            return super.onTouchEvent(event);
        }
        switch (event.getActionMasked()) {
            case 1:
            case 3:
                if (this.searchFromLeft) {
                    translation = Math.max(0.0f, event.getX() - this.gestureDownX);
                } else {
                    translation = Math.max(0.0f, this.gestureDownX - event.getX());
                }
                long elapsed = Math.max(1L, System.currentTimeMillis() - this.gestureStartAt);
                float velocity = translation / (elapsed / 1000.0f);
                this.searchDragging = false;
                if (translation > getWidth() * 0.26f || velocity > 350.0f) {
                    openSearch();
                } else {
                    closeSearch(true);
                }
                return true;
            case 2:
                if (this.searchFromLeft) {
                    fMax = Math.max(0.0f, event.getX() - this.gestureDownX);
                } else {
                    fMax = Math.max(0.0f, this.gestureDownX - event.getX());
                }
                updateSearchDrag(fMax);
                return true;
            default:
                return true;
        }
    }

    private void beginSearchDrag(boolean fromLeft) {
        Haptics.tap(this);
        ensureSearch();
        this.searchOpen = false;
        this.searchFromLeft = fromLeft;
        this.suppressCardTapUntil = System.currentTimeMillis() + 600;
        this.searchView.setVisibility(0);
        SearchView searchView = this.searchView;
        int width = getWidth();
        if (fromLeft) {
            width = -width;
        }
        searchView.setTranslationX(width);
        this.list.setTranslationX(0.0f);
        if (!this.immersiveMode || this.immersive == null) {
            return;
        }
        this.immersive.pause();
    }

    private void updateSearchDrag(float translation) {
        if (this.searchView == null) {
            return;
        }
        if (this.searchFromLeft) {
            this.searchView.setTranslationX(Math.min(0.0f, (-getWidth()) + translation));
            this.list.setTranslationX(0.18f * translation);
        } else {
            this.searchView.setTranslationX(Math.max(0.0f, getWidth() - translation));
            this.list.setTranslationX((-translation) * 0.18f);
        }
    }

    private void ensureSearch() {
        if (this.searchView != null) {
            return;
        }
        this.searchView = new SearchView(this.context, this.api, new SearchView.OnOpen() {
        final FeedView f$0 = FeedView.this; // from class: com.biibiagent.app.FeedView$$ExternalSyntheticLambda0
            @Override // com.biibiagent.app.SearchView.OnOpen
            public final void open(VideoItem videoItem) {
                this.f$0.lambda$ensureSearch$11(videoItem);
            }
        }, new Runnable() {
        final FeedView f$0 = FeedView.this; // from class: com.biibiagent.app.FeedView$$ExternalSyntheticLambda11
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.closeSearchFromButton();
            }
        });
        addView(this.searchView, new FrameLayout.LayoutParams(-1, -1));
        this.searchView.setVisibility(8);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$ensureSearch$11(VideoItem item) {
        this.host.onOpenPlayer(item, null, null);
    }

    void openSearchFromHost() {
        ensureSearch();
        this.searchFromLeft = false;
        openSearch();
    }

    private void openSearch() {
        this.searchView.animate().cancel();
        this.searchView.resetForClose();
        this.searchOpen = true;
        if (this.immersiveMode && this.immersive != null) {
            this.immersive.pause();
        }
        this.searchView.setVisibility(0);
        this.searchView.setTranslationX(0.0f);
        this.list.setTranslationX(0.0f);
        this.host.onSearchVisibility(true);
        this.searchView.focus();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void closeSearchFromButton() {
        closeSearch(true, -1);
    }

    private void closeSearch(boolean animate) {
        closeSearch(animate, -1);
    }

    private void closeSearch(boolean animate, int swipeEdge) {
        if (this.searchView == null) {
            return;
        }
        this.searchOpen = false;
        this.host.onSearchVisibility(false);
        float width = getWidth();
        // Close back toward the edge the panel entered from.
        float target = this.searchFromLeft ? -width : width;
        Log.i("BiiBiiAgentBack", "closeSearch edge=" + swipeEdge + " target=" + target);
        if (animate) {
            this.searchView.animate().translationX(target).setDuration(220L).withEndAction(new Runnable() {
        final FeedView f$0 = FeedView.this; // from class: com.biibiagent.app.FeedView$$ExternalSyntheticLambda19
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$closeSearch$12();
                }
            }).start();
            this.searchView.prepareForClose();
            return;
        }
        this.searchView.prepareForClose();
        this.searchView.resetForClose();
        this.searchView.setVisibility(8);
        this.searchView.setTranslationX(target);
        this.list.setTranslationX(0.0f);
        resumeAfterSearch();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$closeSearch$12() {
        this.searchView.resetForClose();
        this.searchView.setVisibility(8);
        this.list.setTranslationX(0.0f);
        resumeAfterSearch();
    }

    private void resumeAfterSearch() {
        if (this.feedPaused) {
            return;
        }
        if (this.immersiveMode) {
            if (this.immersive != null) {
                this.immersive.resume();
                return;
            }
            return;
        }
        this.prefetcher.resume();
        prefetchSources();
        updatePreparedTarget();
    }

    /**
     * Take over an upward fling at release velocity. The feed starts at the
     * finger's own speed, decelerates along a smooth exponential drag curve
     * and merges into the constant frictionless cruise speed without any
     * stop, jump or frame gap.
     */
    private void startFrictionlessMotion(float releaseSpeedPxPerSec) {
        if (!FrictionlessSettings.enabled(this.context) || this.immersiveMode) {
            return;
        }
        float cruise = FrictionlessSettings.cruisePxPerSecond(this.context);
        float start = Math.max(releaseSpeedPxPerSec, cruise);
        this.frictionlessPending = false;
        this.frictionlessMonitoring = false;
        this.frictionlessLocked = true;
        this.frictionlessActive = true;
        this.frictionlessStartSpeed = start;
        this.frictionlessCruiseSpeed = cruise;
        this.frictionlessElapsed = 0.0;
        this.frictionlessRemainder = 0.0f;
        this.frictionlessLoadAttempts = 0;
        this.list.stopScroll();
        this.frameLastNs = System.nanoTime();
        Choreographer.getInstance().removeFrameCallback(this.driveFrame);
        Choreographer.getInstance().postFrameCallback(this.driveFrame);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void beginFrictionlessMonitor() {
        if (this.frictionlessActive || this.frictionlessMonitoring || !FrictionlessSettings.enabled(this.context)) {
            return;
        }
        this.frictionlessMonitoring = true;
        this.frictionlessLocked = false;
        long now = System.currentTimeMillis();
        this.frictionlessStartAt = now;
        this.frictionlessLastAt = now;
        this.frictionlessLastOffset = this.list.computeVerticalScrollOffset();
        this.frictionlessSpeed = 0.0f;
        this.frictionlessLoadAttempts = 0;
        this.frictionlessLastScrollNs = System.nanoTime();
        this.main.removeCallbacks(this.monitorTick);
        this.main.postDelayed(this.monitorTick, 16L);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void monitorFrictionless() {
        if (this.frictionlessMonitoring) {
            if (!FrictionlessSettings.enabled(this.context)) {
                stopFrictionless(true);
                return;
            }
            long now = System.currentTimeMillis();
            long elapsed = now - this.frictionlessLastAt;
            int offset = this.list.computeVerticalScrollOffset();
            if (elapsed >= 8) {
                float speed = ((offset - this.frictionlessLastOffset) * 1000.0f) / elapsed;
                this.frictionlessSpeed = speed;
                this.frictionlessLastOffset = offset;
                this.frictionlessLastAt = now;
                float target = FrictionlessSettings.cruisePxPerSecond(this.context);
                if (speed > 0.0f && speed <= target) {
                    lockFrictionless();
                    return;
                }
            }
            if (this.list.getScrollState() != 0 && this.list.canScrollVertically(1) && now - this.frictionlessStartAt <= 2500) {
                this.main.postDelayed(this.monitorTick, 16L);
            } else {
                stopFrictionless(true);
            }
        }
    }

    private void lockFrictionless() {
        long lastNs = this.frictionlessLastScrollNs;
        this.frictionlessMonitoring = false;
        this.frictionlessLocked = true;
        this.frictionlessActive = true;
        this.frictionlessLoadAttempts = 0;
        this.frictionlessRemainder = 0.0f;
        // Hand off on the exact frame after the last fling movement. The first
        // cruise frame then covers the full interval since that movement, so
        // the deceleration flows into the constant cruise without a dropped
        // frame (stopScroll() + waiting two vsyncs caused the visible hitch).
        long nowNs = System.nanoTime();
        if (lastNs <= 0L || lastNs > nowNs || nowNs - lastNs > 100_000_000L) {
            lastNs = nowNs;
        }
        this.list.stopScroll();
        this.frameLastNs = lastNs;
        Choreographer.getInstance().removeFrameCallback(this.driveFrame);
        Choreographer.getInstance().postFrameCallback(this.driveFrame);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void driveFrictionless(long frameTimeNanos) {
        if (this.frictionlessActive) {
            if (!FrictionlessSettings.enabled(this.context)) {
                stopFrictionless(true);
                return;
            }
            long previousNs = this.frameLastNs;
            this.frameLastNs = frameTimeNanos;
            float dt = Math.min(0.1f, Math.max(0.0f, (frameTimeNanos - previousNs) / 1.0E9f));
            if (dt <= 0.0f) {
                // Clock-domain / duplicate-vsync fallback: keep moving one
                // nominal display frame instead of stalling the cruise.
                dt = 1.0f / 60.0f;
            }
            if (!this.list.canScrollVertically(1)) {
                this.frictionlessRemainder = 0.0f;
                if (!this.immersiveMode) {
                    ensureGridQueueWindow();
                    if (!this.list.canScrollVertically(1)) {
                        maybePrefetchGridBuffer();
                        if (!this.gridHasMore && !this.gridFetchingPage && this.gridBuffer.pendingRowCount() == 0) {
                            stopFrictionless(true);
                            return;
                        }
                        Choreographer.getInstance().postFrameCallback(this.driveFrame);
                        return;
                    }
                }
                if (!this.deferredRows.isEmpty()) {
                    List<VideoItem> rows = new ArrayList<>(this.deferredRows);
                    this.deferredRows.clear();
                    this.adapter.append(rows);
                    this.frictionlessLoadAttempts = 0;
                    Choreographer.getInstance().postFrameCallback(this.driveFrame);
                    return;
                }
                if (this.hasMore) {
                    if (!this.loading) {
                        if (this.frictionlessLoadAttempts < 2) {
                            this.frictionlessLoadAttempts++;
                            load(false, true);
                        } else {
                            stopFrictionless(true);
                            return;
                        }
                    }
                    Choreographer.getInstance().postFrameCallback(this.driveFrame);
                    return;
                }
                stopFrictionless(true);
                return;
            }
            this.frictionlessLoadAttempts = 0;
            double t0 = this.frictionlessElapsed;
            double t1 = t0 + dt;
            double drag = FRICTIONLESS_DRAG;
            double cruise = this.frictionlessCruiseSpeed;
            double excess = Math.max(0.0, this.frictionlessStartSpeed - cruise);
            // Integral of v(t) = cruise + excess * exp(-drag * t):
            // velocity starts at the release speed and eases asymptotically
            // into the frictionless cruise speed with continuous slope.
            double distance = cruise * dt
                + (excess / drag) * (Math.exp(-drag * t0) - Math.exp(-drag * t1));
            this.frictionlessElapsed = t1;
            this.frictionlessRemainder += (float) distance;
            int delta = (int) this.frictionlessRemainder;
            if (delta > 0) {
                this.frictionlessRemainder -= delta;
                this.list.scrollBy(0, delta);
            }
            Choreographer.getInstance().postFrameCallback(this.driveFrame);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void stopFrictionless(boolean restartPreview) {
        boolean wasActive = this.frictionlessActive || this.frictionlessMonitoring || this.frictionlessPending;
        this.frictionlessActive = false;
        this.frictionlessMonitoring = false;
        this.frictionlessPending = false;
        this.frictionlessLocked = false;
        this.frictionlessSpeed = 0.0f;
        this.frictionlessStartSpeed = 0.0f;
        this.frictionlessCruiseSpeed = 0.0f;
        this.frictionlessElapsed = 0.0;
        this.frictionlessLoadAttempts = 0;
        this.frictionlessRemainder = 0.0f;
        this.frictionlessLastScrollNs = 0L;
        this.frameLastNs = 0L;
        this.main.removeCallbacks(this.monitorTick);
        Choreographer.getInstance().removeFrameCallback(this.driveFrame);
        if (wasActive) {
            this.main.postDelayed(new FeedView$$ExternalSyntheticLambda7(this), 180L);
            if (restartPreview) {
                this.main.postDelayed(new Runnable() {
        final FeedView f$0 = FeedView.this; // from class: com.biibiagent.app.FeedView$$ExternalSyntheticLambda8
                    @Override // java.lang.Runnable
                    public final void run() {
                        this.f$0.maybeLoadMore();
                    }
                }, 260L);
            }
        }
        if (!wasActive || !restartPreview) {
            return;
        }
        prefetchSources();
        updatePreparedTarget();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public boolean isFrictionless() {
        return this.frictionlessActive || this.frictionlessMonitoring || this.frictionlessPending;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void maybeLoadMore() {
        if (!this.immersiveMode) {
            scheduleGridQueueCheck();
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void flushDeferredRows() {
        if (this.deferredRows.isEmpty()) {
            return;
        }
        if (this.touching || isFeedMoving()) {
            this.main.postDelayed(new FeedView$$ExternalSyntheticLambda7(this), 220L);
            return;
        }
        List<VideoItem> rows = new ArrayList<>(this.deferredRows);
        this.deferredRows.clear();
        this.adapter.append(rows);
        this.items.addAll(rows);
        syncImmersive();
        if (!this.immersiveMode) {
            prefetchSources();
        }
        maybeLoadMore();
        trimIfNeeded();
    }

    private void syncImmersive() {
        if (this.immersive != null) {
            this.immersive.setItems(new ArrayList(this.items));
        }
    }

    private void discardImmersiveFront(int count) {
        if (count <= 0 || this.items.isEmpty()) {
            return;
        }
        int safe = Math.min(count, this.items.size());
        if (safe <= 0) {
            return;
        }
        this.items.subList(0, safe).clear();
        this.adapter.removeFirst(safe);
        if (this.restoredScrollIndex > 0) {
            this.restoredScrollIndex = Math.max(0, this.restoredScrollIndex - safe);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void trimIfNeeded() {
        if (!this.immersiveMode) {
            scheduleGridQueueCheck();
        }
    }

    private static final class GridFocusAnchor {
        int row;
        int topOffset;
    }

    private void resetGridQueue(int reason) {
        this.gridQueueToken++;
        this.gridFetchingPage = false;
        this.gridNextPage = 1;
        this.gridHasMore = true;
        this.gridResetRetries = 0;
        this.gridConsecutiveFetches = 0;
        this.gridLastFocusRow = 0;
        this.gridPendingReplace = true;
        this.gridBuffer.clear();
        this.loading = false;
        this.resetRetries = 0;
        this.api.clearRecommendCache();
        boolean app = FeedSourceSettings.useApp(this.context);
        BiliApi.FeedQuery q = new BiliApi.FeedQuery();
        q.app = app;
        q.page = 1;
        q.ps = 20;
        int[] screen = feedScreenSize();
        q.screenWidth = screen[0];
        q.screenHeight = screen[1];
        boolean appCold = false;
        if (app) {
            boolean resumeExisting = this.gridAppStarted && this.gridQuery.app
                && this.gridQuery.appCursor != null && !this.gridQuery.appCursor.isEmpty();
            appCold = !resumeExisting;
            q.appCursor = resumeExisting ? this.gridQuery.appCursor : "0";
            q.appFlush = resumeExisting ? (reason > 0 ? reason : REFRESH_TAB) : REFRESH_COLD;
            q.appPull = true;
            this.gridAppStarted = true;
        } else {
            q.freshIdx = storedFresh();
            q.fresh1h = q.freshIdx;
            q.brush = q.freshIdx;
            q.fetchRow = 1;
            q.lastShowList = FeedSeenStore.buildWebLastShowList(this.context, 100);
        }
        this.gridFreshIndex = q.freshIdx;
        this.gridQuery = q;
        Log.i(TAG, "grid reset source=" + (app ? "app" : "web") + " reason=" + reason
            + " cold=" + appCold + " cursor=" + q.appCursor + " flush=" + q.appFlush
            + " fresh=" + q.freshIdx + " lastShow=" + (q.lastShowList == null ? 0 : q.lastShowList.length()));
        requestGridPage(this.gridQueueToken);
    }

    private void requestGridPage(final int token) {
        if (token != this.gridQueueToken || this.gridFetchingPage || !this.gridHasMore || this.immersiveMode) {
            return;
        }
        this.gridFetchingPage = true;
        this.gridConsecutiveFetches++;
        final int page = this.gridNextPage;
        final BiliApi.FeedQuery query = this.gridQuery.copy();
        query.page = page;
        query.ps = 20;
        this.feedLoadPool.execute(new Runnable() {
            @Override
            public void run() {
                JSONObject selected = null;
                try {
                    JSONObject result = FeedView.this.api.recommendFeed(query);
                    if (result != null && result.optBoolean("ok", false)) {
                        selected = result;
                    }
                } catch (Throwable ignored) {
                }
                final JSONObject loaded = selected;
                FeedView.this.main.post(new Runnable() {
                    @Override
                    public void run() {
                        FeedView.this.onGridPageLoaded(token, page, query, loaded);
                    }
                });
            }
        });
    }

    private void onGridPageLoaded(final int token, int page, BiliApi.FeedQuery query, JSONObject value) {
        if (token != this.gridQueueToken || this.immersiveMode) {
            return;
        }
        this.gridFetchingPage = false;
        if (value == null || !value.optBoolean("ok", false)) {
            if (this.gridResetRetries < 2) {
                this.gridResetRetries++;
                this.main.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (token == FeedView.this.gridQueueToken && !FeedView.this.immersiveMode
                                && FeedView.this.gridHasMore) {
                            FeedView.this.requestGridPage(token);
                        }
                    }
                }, 900L);
                return;
            }
            Log.w(TAG, "grid page=" + page + " failed after retries");
            if (this.gridPendingReplace && this.gridBuffer.activeRowCount() == 0) {
                reportInitialReady();
                if (!this.feedPaused) {
                    Toast.makeText(this.context, "推荐加载失败，请下拉刷新重试", Toast.LENGTH_SHORT).show();
                }
            }
            return;
        }
        this.gridResetRetries = 0;
        List<VideoItem> rawRows = parseItems(value);
        List<VideoItem> filtered = FeedFilterSettings.filter(this.context, rawRows);
        List<VideoItem> rows = acceptIncomingRows(filtered, false, "grid page=" + page, true);
        String source = value.optString("source", query.app ? "app" : "web");
        int rawCount = value.optInt("raw_count", rawRows.size());
        this.gridHasMore = rawCount > 0 || value.optBoolean("has_more", false);
        int rowsFetched = value.optInt("rows_fetched", Math.max(1, (rawCount + 3) / 4));
        if (!rows.isEmpty()) {
            this.gridConsecutiveFetches = 0;
        }
        this.gridNextPage = page + 1;
        BiliApi.FeedQuery next = this.gridQuery.copy();
        next.page = this.gridNextPage;
        if (query.app || "app".equals(source)) {
            next.app = true;
            String nextCursor = value.optString("next_cursor", "");
            if (nextCursor != null && !nextCursor.isEmpty()) {
                next.appCursor = nextCursor;
            } else {
                this.gridHasMore = false;
            }
            next.appFlush = 8;
            next.appPull = false;
        }
        next.freshIdx = Math.max(1, next.freshIdx + 1);
        next.fresh1h = Math.max(1, next.fresh1h + 1);
        next.brush = Math.max(1, next.brush + 1);
        next.fetchRow = Math.max(1, next.fetchRow + rowsFetched);
        next.lastShowList = next.app ? "" : FeedSeenStore.buildWebLastShowList(this.context, 100);
        this.gridFreshIndex = next.freshIdx;
        storeFresh(this.gridFreshIndex);
        this.gridQuery = next;
        this.lastFeedLoadAt = SystemClock.elapsedRealtime();
        if (this.gridHasMore) {
            BiliApi.FeedQuery warm = next.copy();
            warm.page = this.gridNextPage;
            warm.ps = 20;
            if (warm.app) {
                warm.appFlush = 8;
                warm.appPull = false;
            }
            this.api.prefetchRecommend(warm);
        }
        this.gridBuffer.enqueueItems(rows);
        if (!rows.isEmpty()) {
            final List<VideoItem> coverRows = new ArrayList<>(rows);
            this.main.postDelayed(new Runnable() {
                @Override
                public void run() {
                    FeedView.this.prefetchCoverItems(coverRows, 6);
                }
            }, 260L);
        }
        applyGridBufferProgress();
    }

    private void replaceGridItemsFromBuffer(boolean scrollTop) {
        List<VideoItem> snapshot = this.gridBuffer.snapshot();
        this.items.clear();
        this.items.addAll(snapshot);
        this.adapter.setItems(new ArrayList<>(snapshot));
        if (scrollTop && this.list != null) {
            this.list.scrollToPosition(0);
        }
        this.gridLastFocusRow = 0;
    }

    private void applyGridBufferProgress() {
        if (this.immersiveMode) {
            return;
        }
        if (this.gridPendingReplace) {
            // Pre-fill the initial 18-row window before its single adapter swap.
            // Once revealed, later pages must flow through ensureGridQueueWindow
            // so they are actually appended to the adapter/list.
            int free = GridFeedBuffer.QUEUE_ROWS - this.gridBuffer.activeRowCount();
            if (free > 0 && this.gridBuffer.pendingRowCount() > 0) {
                int take = Math.min(free, this.gridBuffer.pendingRowCount());
                this.gridBuffer.appendPendingRows(take);
            }
            boolean reveal = this.gridBuffer.activeRowCount() >= GridFeedBuffer.INITIAL_REVEAL_ROWS;
            boolean ended = !this.gridHasMore && !this.gridFetchingPage && this.gridBuffer.pendingRowCount() == 0;
            if (reveal || ended) {
                this.gridPendingReplace = false;
                replaceGridItemsFromBuffer(true);
                reportInitialReady();
                if (!this.items.isEmpty()) {
                    prefetchCovers(0, 6);
                    scheduleGridWarmup();
                }
                scheduleGridQueueCheck();
            }
        } else {
            ensureGridQueueWindow();
        }
        maybePrefetchGridBuffer();
    }

    private void maybePrefetchGridBuffer() {
        if (this.immersiveMode || this.gridFetchingPage || !this.gridHasMore) {
            return;
        }
        int active = this.gridBuffer.activeRowCount();
        int pending = this.gridBuffer.pendingRowCount();
        if (this.gridPendingReplace || active < GridFeedBuffer.QUEUE_ROWS) {
            int free = Math.max(0, GridFeedBuffer.QUEUE_ROWS - active);
            if (pending >= free) {
                return;
            }
        } else {
            if (pending >= GridFeedBuffer.PENDING_TARGET_ROWS) {
                this.gridConsecutiveFetches = 0;
                return;
            }
        }
        if (this.gridConsecutiveFetches >= 12) {
            if (this.gridPendingReplace && active == 0 && pending == 0) {
                this.gridPendingReplace = false;
                replaceGridItemsFromBuffer(true);
                reportInitialReady();
                if (!this.feedPaused) {
                    Toast.makeText(this.context, "推荐加载失败，请下拉刷新重试", Toast.LENGTH_SHORT).show();
                }
            } else {
                // Let a later scroll / refresh start a new batch instead of latching forever.
                this.gridConsecutiveFetches = 0;
            }
            return;
        }
        requestGridPage(this.gridQueueToken);
    }

    private void scheduleGridQueueCheck() {
        if (this.immersiveMode || this.gridQueueCheckPosted) {
            return;
        }
        this.gridQueueCheckPosted = true;
        this.main.post(this.gridQueueCheckRunnable);
    }

    private GridFocusAnchor captureGridFocusAnchor() {
        if (this.layoutManager == null || this.list.getChildCount() == 0) {
            return null;
        }
        int centerY = this.list.getHeight() / 2;
        View best = null;
        int bestPos = -1;
        int bestDist = Integer.MAX_VALUE;
        for (int i = 0; i < this.layoutManager.getChildCount(); i++) {
            View child = this.layoutManager.getChildAt(i);
            if (child == null) {
                continue;
            }
            int pos = this.layoutManager.getPosition(child);
            if (pos == RecyclerView.NO_POSITION) {
                continue;
            }
            int childCenter = (child.getTop() + child.getBottom()) / 2;
            int dist = Math.abs(childCenter - centerY);
            if (dist < bestDist) {
                bestDist = dist;
                best = child;
                bestPos = pos;
            }
        }
        if (best == null || bestPos < 0) {
            return null;
        }
        GridFocusAnchor anchor = new GridFocusAnchor();
        anchor.row = bestPos / 2;
        anchor.topOffset = best.getTop() - this.list.getPaddingTop();
        return anchor;
    }

    private void ensureGridQueueWindow() {
        if (this.immersiveMode || this.gridPendingReplace) {
            maybePrefetchGridBuffer();
            return;
        }
        int activeRows = this.gridBuffer.activeRowCount();
        if (activeRows <= 0) {
            maybePrefetchGridBuffer();
            return;
        }
        GridFocusAnchor focus = captureGridFocusAnchor();
        int focusRow = focus != null ? focus.row : this.gridLastFocusRow;
        if (focus != null) {
            this.gridLastFocusRow = focus.row;
        }
        if (focusRow < 0) {
            focusRow = 0;
        }
        if (focusRow >= activeRows) {
            focusRow = activeRows - 1;
        }
        if (activeRows == GridFeedBuffer.QUEUE_ROWS && focus != null) {
            int deficit = Math.max(0, (focusRow + 1 + GridFeedBuffer.ROWS_AFTER_FOCUS) - activeRows);
            if (deficit > 0) {
                int pending = this.gridBuffer.pendingRowCount();
                int shift = deficit;
                if (pending >= GridFeedBuffer.GROUP_ROWS) {
                    // Shift a whole group at once: fewer relayouts / rebinds while scrolling.
                    shift = Math.max(deficit, GridFeedBuffer.GROUP_ROWS);
                } else if (pending > deficit) {
                    shift = Math.min(pending, deficit + 2);
                }
                if (pending >= shift) {
                    applyGridShift(shift, focus);
                } else {
                    maybePrefetchGridBuffer();
                }
            }
        } else if (activeRows < GridFeedBuffer.QUEUE_ROWS
                && this.gridBuffer.pendingRowCount() > 0) {
            int free2 = GridFeedBuffer.QUEUE_ROWS - activeRows;
            List<VideoItem> appended = this.gridBuffer.appendPendingRows(
                    Math.min(free2, this.gridBuffer.pendingRowCount()));
            if (!appended.isEmpty()) {
                this.items.addAll(appended);
                this.adapter.append(appended);
                final List<VideoItem> appendedRows = appended;
                this.main.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        FeedView.this.prefetchCoverItems(appendedRows, Math.min(6, appendedRows.size()));
                    }
                }, 420L);
            }
        }
        maybePrefetchGridBuffer();
    }

    /** Delay video/playurl prefetch until the first grid screen and its buffer pages are settled. */
    private void scheduleGridWarmup() {
        this.main.removeCallbacks(this.gridWarmupRunnable);
        this.main.postDelayed(this.gridWarmupRunnable, 1100L);
    }

    private final Runnable gridWarmupRunnable = new Runnable() {
        @Override // java.lang.Runnable
        public void run() {
            if (FeedView.this.immersiveMode || FeedView.this.feedPaused || FeedView.this.items.isEmpty()) {
                return;
            }
            FeedView.this.prefetchSources();
            FeedView.this.updatePreparedTarget();
        }
    };

    private void applyGridShift(int rows, GridFocusAnchor focus) {
        if (rows <= 0 || focus == null || this.gridBuffer.pendingRowCount() < rows) {
            return;
        }
        this.gridBuffer.removeFirstRows(rows);
        final List<VideoItem> appended = this.gridBuffer.appendPendingRows(rows);
        if (appended.isEmpty()) {
            return;
        }
        int removeCount = rows * 2;
        if (this.items.size() >= removeCount) {
            this.items.subList(0, removeCount).clear();
        }
        this.items.addAll(appended);
        this.adapter.removeFirst(removeCount);
        this.adapter.append(appended);
        int newFocusRow = Math.max(0, focus.row - rows);
        if (this.layoutManager != null) {
            this.layoutManager.scrollToPositionWithOffset(newFocusRow * 2, focus.topOffset);
        }
        this.gridLastFocusRow = newFocusRow;
        Log.i(TAG, "gridQueue shift remove=" + rows + " append=" + rows
                + " activeRows=" + this.gridBuffer.activeRowCount()
                + " pendingRows=" + this.gridBuffer.pendingRowCount()
                + " focusRow=" + newFocusRow);
        this.main.post(new Runnable() {
            @Override // java.lang.Runnable
            public final void run() {
                FeedView.this.prefetchCoverItems(appended, appended.size());
                FeedView.this.prefetchSources();
                if (!FeedView.this.feedPaused && FeedView.this.host != null
                        && !FeedView.this.immersiveMode && !FeedView.this.items.isEmpty()) {
                    int index = Math.max(0, Math.min(newFocusRow * 2, FeedView.this.items.size() - 1));
                    FeedView.this.host.onBackgroundPrepare(
                            FeedView.this.items.get(index), NativeTheme.quality(FeedView.this.context));
                }
            }
        });
    }

    boolean isImmersiveMode() {
        return this.immersiveMode;
    }

    boolean canAdoptImmersiveHandback(String bvid) {
        return this.immersiveMode && this.immersive != null && this.immersive.isCurrentBvid(bvid);
    }

    void adoptImmersiveHandback(ImmersiveFeedView.Handoff handoff) {
        if (this.immersive == null) {
            if (handoff == null || handoff.engine == null) {
                return;
            }
            handoff.engine.release();
            return;
        }
        this.immersive.adoptPlayerHandback(handoff);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public boolean isFeedMoving() {
        return this.frictionlessActive || this.frictionlessMonitoring || this.frictionlessPending || !(this.list == null || this.list.getScrollState() == 0);
    }

    boolean canOpenCard() {
        return (this.suppressCardTapForTouch || isFeedMoving() || System.currentTimeMillis() < this.suppressCardTapUntil) ? false : true;
    }

    private boolean isGridAtTop() {
        if (this.list == null || this.layoutManager == null || this.items.isEmpty()) {
            return true;
        }
        int pos = this.layoutManager.findFirstVisibleItemPosition();
        if (pos == RecyclerView.NO_POSITION || pos <= 0) {
            View first = this.layoutManager.findViewByPosition(0);
            return first == null
                || first.getTop() >= this.list.getPaddingTop() - NativeTheme.dp(this.context, 12.0f);
        }
        return false;
    }

    private void refreshHomeFeed(int reason) {
        if (this.searchOpen) {
            return;
        }
        this.pendingRefreshReason = 0;
        if (this.immersiveMode) {
            this.pendingRefreshReason = reason;
            load(true);
        } else {
            resetGridQueue(reason);
        }
    }

    /** Tapping the already-active 视频流 tab reloads the feed and returns to the top. */
    void refreshFromTabClick() {
        Toast.makeText(this.context, "正在刷新推荐…", Toast.LENGTH_SHORT).show();
        reloadFeedOnTab();
    }

    void onActivityPaused() {
        this.activityPausedAt = SystemClock.elapsedRealtime();
        Log.i(TAG, "activity paused at=" + this.activityPausedAt);
    }

    /** App resumed from background: refresh a stale feed if it is still resting at the top. */
    void onActivityResumed() {
        long pausedAt = this.activityPausedAt;
        this.activityPausedAt = 0L;
        long now = SystemClock.elapsedRealtime();
        long away = pausedAt <= 0L ? -1L : now - pausedAt;
        boolean atTop = this.items.isEmpty() || isGridAtTop();
        long sinceLoad = this.lastFeedLoadAt <= 0L ? -1L : now - this.lastFeedLoadAt;
        Log.i(TAG, "activity resumed away=" + away + " paused=" + this.feedPaused
            + " search=" + this.searchOpen + " immersive=" + this.immersiveMode
            + " atTop=" + atTop + " sinceLoad=" + sinceLoad);
        if (pausedAt <= 0L || away < 30000L || this.feedPaused || this.searchOpen || this.immersiveMode) {
            return;
        }
        if (!atTop) {
            return;
        }
        if (sinceLoad >= 0L && sinceLoad < 30000L) {
            return;
        }
        this.pendingRefreshReason = REFRESH_AUTO_BACK;
        resetGridQueue(REFRESH_AUTO_BACK);
    }

    /** Returning to 视频流 from another tab: refresh when the feed is stale and at the top. */
    void onOrientationChanged() {
        if (this.immersive != null) {
            this.immersive.onOrientationChanged();
        }
    }

    void onFeedTabEntered() {
        if (this.searchOpen || this.feedPaused) {
            return;
        }
        reloadFeedOnTab();
    }

    private void reloadFeedOnTab() {
        this.pendingRefreshReason = REFRESH_TAB;
        if (this.immersiveMode) {
            showFeedSkeleton(HomeFeedLayout.IMMERSIVE);
            this.initialReadyReported = false;
            load(true);
            return;
        }
        resetGridQueue(REFRESH_TAB);
        this.items.clear();
        if (this.adapter != null) this.adapter.setItems(new ArrayList<>());
        if (this.list != null) this.list.scrollToPosition(0);
        showFeedSkeleton(HomeFeedLayout.GRID);
        this.initialReadyReported = false;
    }

    void onResumeFeed() {
        this.feedPaused = false;
        this.api.setBackgroundPrefetchPaused(false);
        if (this.searchOpen) {
            return;
        }
        if (this.immersiveMode) {
            this.prefetcher.pause();
            if (this.host != null) {
                this.host.onBackgroundPrepareCancel();
            }
            if (this.immersive != null) {
                this.immersive.resume();
                return;
            }
            return;
        }
        this.prefetcher.resume();
        prefetchSources();
        updatePreparedTarget();
    }

    void onPauseFeed() {
        onPauseFeed(false);
    }

    void onPauseFeed(boolean keepMediaPrefetch) {
        this.feedPaused = true;
        this.prefetcher.pause();
        if (this.host != null) {
            this.host.onBackgroundPrepareCancel();
        }
        this.api.setBackgroundPrefetchPaused(true);
        if (!keepMediaPrefetch) {
            this.api.suspendMediaPrefetch();
        }
        saveFeedState();
        if (this.immersiveMode && this.immersive != null) {
            this.immersive.pause();
        }
    }

    void destroy() {
        this.loadVersion++;
        stopFrictionless(false);
        this.prefetcher.shutdown();
        if (this.host != null) {
            this.host.onBackgroundPrepareCancel();
        }
        this.gridQueueToken++;
        this.gridFetchingPage = false;
        this.gridPendingReplace = false;
        this.gridBuffer.clear();
        this.deferredRows.clear();
        this.main.removeCallbacksAndMessages(null);
        this.gridQueueCheckPosted = false;
        this.pool.shutdownNow();
        this.feedLoadPool.shutdownNow();
        if (this.searchView != null) {
            this.searchView.destroy();
        }
        if (this.immersive != null) {
            this.immersive.destroy();
            this.immersive = null;
        }
    }

    boolean isSearchOpen() {
        return this.searchOpen;
    }

    SearchView searchView() {
        return this.searchView;
    }

    boolean isFeedPaused() {
        return this.feedPaused;
    }

    boolean isToolbarHidden() {
        return this.toolbarHidden;
    }

    void resetToolbarHidden() {
        this.toolbarHidden = false;
    }

    void applyFeedLayoutMode(int mode) {
        boolean nextImmersive = mode == HomeFeedLayout.IMMERSIVE;
        if (this.immersiveMode == nextImmersive) {
            return;
        }
        boolean reuse = !this.items.isEmpty();
        this.gridQueueToken++;
        this.gridFetchingPage = false;
        this.gridPendingReplace = false;
        this.gridBuffer.clear();
        this.gridQueueCheckPosted = false;
        if (!reuse) {
            showFeedSkeleton(nextImmersive ? HomeFeedLayout.IMMERSIVE : HomeFeedLayout.GRID);
            this.initialReadyReported = false;
            this.items.clear();
            this.adapter.setItems(new ArrayList());
            if (this.immersive != null) {
                this.immersive.setItems(new ArrayList());
            }
            this.resetRetries = 0;
            this.nextPage = 1;
            this.hasMore = true;
        } else {
            hideFeedSkeleton();
        }
        this.storyFallbackActive = false;
        this.storyPending = 0;
        this.storySeenBvids.clear();
        this.storyCursor = 1;
        this.loadVersion++;
        this.loading = false;
        this.immersiveMode = nextImmersive;
        if (nextImmersive) {
            ensureImmersiveView();
            this.prefetcher.pause();
            if (this.host != null) {
                this.host.onBackgroundPrepareCancel();
            }
        } else if (!this.feedPaused) {
            this.prefetcher.resume();
        }
        applyFeedPaper();
        if (this.host != null) {
            this.host.onImmersiveChanged(nextImmersive);
        }
        stopFrictionless(false);
        this.deferredRows.clear();
        if (this.immersive != null) {
            this.immersive.stop();
        }
        if (this.immersiveMode) {
            if (this.toolbarHidden) {
                this.toolbarHidden = false;
                if (this.host != null) {
                    this.host.onToolbarHidden(false);
                }
            }
            this.list.setVisibility(8);
            this.topBlur.setVisibility(8);
            if (reuse && this.gridQuery != null) {
                this.loadQuery = this.gridQuery.copy();
                this.loadQuery.page = Math.max(1, this.gridNextPage);
                this.nextPage = Math.max(1, this.gridNextPage);
                this.hasMore = this.gridHasMore;
            }
            if (this.immersive != null) {
                this.immersive.setVisibility(0);
                this.immersive.setItems(new ArrayList(this.items));
                this.immersive.start();
                if (this.feedPaused) {
                    this.immersive.pause();
                }
            }
        } else {
            if (this.immersive != null) {
                this.immersive.setVisibility(8);
            }
            if (this.toolbarHidden) {
                this.toolbarHidden = false;
                if (this.host != null) {
                    this.host.onToolbarHidden(false);
                }
            }
            this.list.setVisibility(0);
            this.topBlur.setVisibility(0);
            this.layoutManager = new GridLayoutManager(this.context, 2);
            this.list.setLayoutManager(this.layoutManager);
            this.list.setPadding(NativeTheme.dp(this.context, 2.0f), statusBar(), NativeTheme.dp(this.context, 2.0f), NativeTheme.dp(this.context, 104.0f) + bottomInset());
            if (reuse) {
                this.gridBuffer.seed(this.items);
                this.items.clear();
                this.items.addAll(this.gridBuffer.snapshot());
                this.adapter.setItems(new ArrayList(this.items));
                if (this.loadQuery != null) {
                    this.gridQuery = this.loadQuery.copy();
                }
                this.gridNextPage = Math.max(1, this.nextPage);
                this.gridHasMore = this.hasMore;
                this.gridConsecutiveFetches = 0;
                this.gridResetRetries = 0;
                this.gridLastFocusRow = 0;
                scheduleGridQueueCheck();
            }
            this.list.scrollToPosition(0);
        }
        if (!reuse) {
            this.resetRetries = 0;
            load(true);
        } else {
            saveFeedState();
        }
    }

    void applyStoryMode() {
        if (!this.immersiveMode) {
            return;
        }
        ensureImmersiveView();
        this.gridQueueToken++;
        this.gridFetchingPage = false;
        this.gridPendingReplace = false;
        this.gridBuffer.clear();
        this.gridQueueCheckPosted = false;
        this.storyFallbackActive = false;
        this.storyPending = 0;
        this.storySeenBvids.clear();
        this.storyCursor = 1;
        this.loadVersion++;
        this.loading = false;
        this.hasMore = true;
        this.nextPage = 1;
        this.resetRetries = 0;
        this.filterFillPasses = 0;
        this.filterFilling = false;
        this.filterFillBase = 0;
        this.deferredRows.clear();
        this.initialReadyReported = false;
        showFeedSkeleton(HomeFeedLayout.IMMERSIVE);
        this.items.clear();
        this.adapter.setItems(new ArrayList());
        if (this.immersive != null) {
            this.immersive.stop();
            this.immersive.setItems(new ArrayList());
            this.immersive.start();
            if (this.feedPaused) {
                this.immersive.pause();
            }
        }
        load(true);
    }

    void closeSearchFromHost() {
        closeSearch(true, -1);
    }

    void closeSearchFromHost(int swipeEdge) {
        closeSearch(true, swipeEdge);
    }

    /* JADX INFO: Access modifiers changed from: private */
    final class CardAdapter extends RecyclerView.Adapter<CardHolder> {
        private final List<VideoItem> items;

        private CardAdapter() {
            this.items = new ArrayList();
        }

        void setItems(List<VideoItem> values) {
            this.items.clear();
            if (values != null) {
                this.items.addAll(values);
            }
            notifyDataSetChanged();
        }

        void append(List<VideoItem> values) {
            if (values == null || values.isEmpty()) {
                return;
            }
            int start = this.items.size();
            this.items.addAll(values);
            notifyItemRangeInserted(start, values.size());
        }

        void removeFirst(int count) {
            int safe = Math.max(0, Math.min(count, this.items.size()));
            if (safe == 0) {
                return;
            }
            this.items.subList(0, safe).clear();
            notifyItemRangeRemoved(0, safe);
        }

        void removeKey(String key) {
            if (key == null || key.isEmpty()) return;
            for (int i = this.items.size() - 1; i >= 0; i -= 1) {
                if (key.equals(feedKey(this.items.get(i)))) {
                    this.items.remove(i);
                    notifyItemRemoved(i);
                }
            }
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public CardHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            HomeGridCardView card = new HomeGridCardView(FeedView.this.context);
            int margin = NativeTheme.dp(FeedView.this.context, 2.0f);
            RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(-1, -2);
            params.setMargins(margin, 0, margin, NativeTheme.dp(FeedView.this.context, 8.0f));
            card.setLayoutParams(params);
            return new CardHolder(card);
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public void onBindViewHolder(final CardHolder holder, int position) {
            final VideoItem item = this.items.get(position);
            holder.gridCard.setItem(item, new Runnable() {
        final CardAdapter f$0 = CardAdapter.this; // from class: com.biibiagent.app.FeedView$CardAdapter$$ExternalSyntheticLambda0
                    @Override // java.lang.Runnable
                    public final void run() {
                        this.f$0.lambda$onBindViewHolder$0(item, holder);
                    }
                });
            holder.gridCard.setOnFeedback(new HomeGridCardView.OnFeedback() {
                @Override
                public void onFeedback(VideoItem target, int reasonId) {
                    FeedView.this.onCardFeedback(target, reasonId);
                }
            });
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$onBindViewHolder$0(VideoItem item, CardHolder holder) {
            if (FeedView.this.canOpenCard()) {
                FeedView.this.host.onOpenPlayer(item, holder.gridCard.mediaHost(), null);
            }
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public int getItemCount() {
            return this.items.size();
        }
    }

    static final class CardHolder extends RecyclerView.ViewHolder {
        final HomeGridCardView gridCard;

        CardHolder(HomeGridCardView gridCard) {
            super(gridCard);
            this.gridCard = gridCard;
        }
    }
}
