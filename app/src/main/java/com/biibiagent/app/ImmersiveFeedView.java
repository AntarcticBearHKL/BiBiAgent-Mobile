package com.biibiagent.app;

import android.animation.ObjectAnimator;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.view.GravityCompat;
import androidx.core.view.ViewCompat;
import androidx.media3.common.C;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.upstream.CmcdConfiguration;
import androidx.media3.extractor.metadata.dvbsi.AppInfoTableDecoder;
import androidx.media3.ui.DefaultTimeBar;
import androidx.media3.ui.PlayerView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.PagerSnapHelper;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.CircleCrop;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class ImmersiveFeedView extends FrameLayout {
    private static final int MEDIA_PRELOAD_AHEAD = 2;
    private static final int WINDOW_KEEP_ABOVE = 3;
    private static final int WINDOW_TRIM_AT = 8;
    private static final int WINDOW_TRIM_DELAY_MS = 140;
    private boolean active;
    private boolean activeReady;
    private boolean autoAdvancePending = false;
    private int autoAdvanceGeneration = 0;
    private Runnable activateAfterScroll;
    private boolean userPaused;
    private final Adapter adapter;
    private final BiliApi api;
    private final CookieStore cookies;
    private int[] currentAvailableQn;
    private long currentCid;
    private int currentIndex;
    private int currentQuality;
    private String currentQualityLabel;
    private DanmakuView danmaku;
    private VideoEngine engine;
    private final BiliExtras extras;
    private final List<VideoItem> items;
    private long lastHistoryReportAt;
    private long lastProgressSaveAt;
    private long lastPlaybackPosition = -1L;
    private long lastPlaybackProgressAt;
    private long lastPlaybackRetryAt;
    private int playbackRetryCount;
    private int playbackSkipStreak;
    private final LinearLayoutManager layoutManager;
    private final RecyclerView list;
    private final Listener listener;
    private final Handler main;
    private boolean moreRequested;
    private View playerView;
    private boolean speedBoosted;
    private ImmersivePageView speedBoostPage;
    private final ExecutorService pool;
    private Runnable prefetchWork;
    private final Map<String, JSONObject> prefetched;
    private final Set<String> preloadInFlightKeys;
    private final ArrayDeque<PreloadJob> preloadQueue;
    private int preloadToken;
    private final Map<String, Preload> preloads;
    private int preloadsInFlight;
    private final Set<String> queuedPreloads;
    private boolean suspended;
    private int token;
    private final Runnable trimWindowRunnable = new Runnable() {
        @Override // java.lang.Runnable
        public final void run() {
            trimWindow();
        }
    };

    interface Listener {
        void onNeedMore();

        void onOpen(VideoItem videoItem, View view, Handoff handoff);

        void onOpenComments(VideoItem videoItem, View view, Handoff handoff);

        void onProfile(long j);

        void onDiscardFront(int count);
    }

    static final class Handoff {
        VideoEngine engine;
        String bvid = "";
        String qualityLabel = "";
        int quality = AppInfoTableDecoder.APPLICATION_INFORMATION_TABLE_ID;
        long cid = 0;
        int[] availableQn = new int[0];
        long positionMs = 0;
        long durationMs = 0;

        Handoff() {
        }
    }

    private static final class Preload {
        final VideoEngine engine;
        final JSONObject source;

        Preload(VideoEngine engine, JSONObject source) {
            this.engine = engine;
            this.source = source;
        }
    }

    private static final class PreloadJob {
        final VideoItem item;
        final String key;
        final JSONObject source;

        PreloadJob(VideoItem item, JSONObject source, String key) {
            this.item = item;
            this.source = source;
            this.key = key;
        }
    }

    ImmersiveFeedView(Context context, BiliApi api, CookieStore cookies, Listener listener) {
        super(context);
        this.items = new ArrayList();
        this.prefetched = new ConcurrentHashMap();
        this.preloads = new LinkedHashMap();
        this.preloadQueue = new ArrayDeque<>();
        this.queuedPreloads = new HashSet();
        this.pool = Executors.newSingleThreadExecutor();
        this.main = new Handler(Looper.getMainLooper());
        this.preloadsInFlight = 0;
        this.preloadInFlightKeys = new HashSet();
        this.preloadToken = 0;
        this.activeReady = false;
        this.lastProgressSaveAt = 0L;
        this.lastHistoryReportAt = 0L;
        this.currentQualityLabel = "";
        this.currentQuality = AppInfoTableDecoder.APPLICATION_INFORMATION_TABLE_ID;
        this.currentAvailableQn = new int[0];
        this.currentCid = 0L;
        this.currentIndex = -1;
        this.token = 0;
        this.active = false;
        this.suspended = false;
        this.moreRequested = false;
        this.api = api;
        this.cookies = cookies;
        this.extras = new BiliExtras(cookies, api);
        this.listener = listener;
        setBackgroundColor(ViewCompat.MEASURED_STATE_MASK);
        setClipChildren(true);
        this.list = new RecyclerView(context);
        RecyclerView recyclerView = this.list;
        LinearLayoutManager linearLayoutManager = new LinearLayoutManager(context);
        this.layoutManager = linearLayoutManager;
        recyclerView.setLayoutManager(linearLayoutManager);
        this.list.setHasFixedSize(true);
        this.list.setItemAnimator(null);
        this.list.setClipToPadding(false);
        this.list.setOverScrollMode(2);
        this.list.setItemViewCacheSize(3);
        this.adapter = new Adapter();
        this.list.setAdapter(this.adapter);
        new PagerSnapHelper().attachToRecyclerView(this.list);
        this.list.addOnScrollListener(new RecyclerView.OnScrollListener() {
        final ImmersiveFeedView f$0 = ImmersiveFeedView.this; // from class: com.biibiagent.app.ImmersiveFeedView.1
            @Override // androidx.recyclerview.widget.RecyclerView.OnScrollListener
            public void onScrolled(RecyclerView recyclerView2, int dx, int dy) {
                ImmersiveFeedView.this.maybeNeedMore();
            }

            @Override // androidx.recyclerview.widget.RecyclerView.OnScrollListener
            public void onScrollStateChanged(RecyclerView recyclerView2, int state) {
                if (state == 1) {
                    ImmersiveFeedView.this.suspendPreloading();
                    ImmersiveFeedView.this.performHapticFeedback(4);
                    if (ImmersiveFeedView.this.activateAfterScroll != null) {
                        ImmersiveFeedView.this.main.removeCallbacks(ImmersiveFeedView.this.activateAfterScroll);
                        ImmersiveFeedView.this.activateAfterScroll = null;
                    }
                } else if (state == 0) {
                    final Runnable activate = new Runnable() {
                        @Override // java.lang.Runnable
                        public final void run() {
                            if (ImmersiveFeedView.this.active && !ImmersiveFeedView.this.suspended
                                    && ImmersiveFeedView.this.list.getScrollState() == 0) {
                                ImmersiveFeedView.this.lambda$start$1(ImmersiveFeedView.this.currentPosition());
                                ImmersiveFeedView.this.scheduleWindowTrim();
                            }
                        }
                    };
                    if (ImmersiveFeedView.this.activateAfterScroll != null) {
                        ImmersiveFeedView.this.main.removeCallbacks(ImmersiveFeedView.this.activateAfterScroll);
                    }
                    ImmersiveFeedView.this.activateAfterScroll = activate;
                    ImmersiveFeedView.this.main.postDelayed(activate, 90L);
                }
            }
        });
        addView(this.list, new FrameLayout.LayoutParams(-1, -1));
    }

    void setItems(List<VideoItem> values) {
        List<VideoItem> next = values == null ? new ArrayList<>() : values;
        int old = this.items.size();
        boolean reset = old == 0 || next.size() < old || firstChanged(next);
        this.items.clear();
        this.items.addAll(next);
        if (reset) {
            this.token++;
            this.userPaused = false;
            this.autoAdvancePending = false;
            this.autoAdvanceGeneration++;
            if (this.engine != null) {
                this.engine.pause();
            }
            releasePreloads();
            removePlayer();
            this.currentIndex = -1;
            this.adapter.notifyDataSetChanged();
            this.list.scrollToPosition(0);
        } else if (this.items.size() > old) {
            this.adapter.notifyItemRangeInserted(old, this.items.size() - old);
            if (this.active && !this.suspended) {
                scheduleWindowTrim();
            }
        } else {
            for (int i2 = 0; i2 < old; i2++) {
                this.adapter.notifyItemChanged(i2);
            }
        }
        this.moreRequested = false;
        schedulePendingAutoAdvance();
        if (this.active && !this.items.isEmpty() && this.currentIndex < 0) {
            post(new Runnable() {
        final ImmersiveFeedView f$0 = ImmersiveFeedView.this; // from class: com.biibiagent.app.ImmersiveFeedView$$ExternalSyntheticLambda4
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$setItems$0();
                }
            });
        }
    }

    private void schedulePendingAutoAdvance() {
        if (!this.autoAdvancePending || !this.active || this.suspended || this.userPaused || this.currentIndex < 0) {
            return;
        }
        final int next = this.currentIndex + 1;
        if (next >= this.items.size()) {
            return;
        }
        final int generation = ++this.autoAdvanceGeneration;
        this.autoAdvancePending = false;
        this.main.postDelayed(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                if (generation == ImmersiveFeedView.this.autoAdvanceGeneration
                        && ImmersiveFeedView.this.active && !ImmersiveFeedView.this.suspended
                        && !ImmersiveFeedView.this.userPaused
                        && ImmersiveFeedView.this.currentIndex + 1 == next
                        && ImmersiveFeedView.this.list.getScrollState() == 0) {
                    Log.i("BiiBiiAgentStart", "auto next feed " + ImmersiveFeedView.this.currentIndex + " -> " + next);
                    ImmersiveFeedView.this.list.smoothScrollToPosition(next);
                }
            }
        }, 60L);
    }

    private void handlePlaybackEnded() {
        if (!this.active || this.suspended || this.userPaused || this.currentIndex < 0 || this.currentIndex >= this.items.size()) {
            return;
        }
        if (isScrolling()) {
            return;
        }
        int visible = currentPosition();
        if (visible != this.currentIndex) {
            return;
        }
        int next = this.currentIndex + 1;
        if (next < this.items.size()) {
            this.autoAdvancePending = false;
            this.autoAdvanceGeneration++;
            Log.i("BiiBiiAgentStart", "auto next feed " + this.currentIndex + " -> " + next);
            this.list.smoothScrollToPosition(next);
            return;
        }
        this.autoAdvancePending = true;
        maybeNeedMore();
    }

    private void scheduleWindowTrim() {
        this.main.removeCallbacks(this.trimWindowRunnable);
        this.main.postDelayed(this.trimWindowRunnable, WINDOW_TRIM_DELAY_MS);
    }

    private void trimWindow() {
        if (!this.active || this.suspended || this.items.isEmpty() || this.list.getScrollState() != 0) {
            return;
        }
        if (this.list.isComputingLayout()) {
            scheduleWindowTrim();
            return;
        }
        int visible = currentPosition();
        if (visible >= 0 && visible < this.items.size()) {
            this.currentIndex = visible;
        }
        if (this.currentIndex < WINDOW_TRIM_AT || this.currentIndex >= this.items.size()) {
            return;
        }
        int remove = this.currentIndex - WINDOW_KEEP_ABOVE;
        if (remove <= 0) {
            return;
        }
        trimFront(remove);
    }

    private void trimFront(int count) {
        int safe = Math.max(0, Math.min(count, this.items.size()));
        if (safe <= 0 || this.currentIndex <= 0) {
            return;
        }
        safe = Math.min(safe, this.currentIndex);
        if (safe <= 0) {
            return;
        }
        List<VideoItem> removed = new ArrayList<>(this.items.subList(0, safe));
        this.items.subList(0, safe).clear();
        this.currentIndex = Math.max(0, this.currentIndex - safe);
        for (VideoItem item : removed) {
            String key = prefetchKey(item);
            this.prefetched.remove(key);
            Preload preload = this.preloads.remove(key);
            if (preload != null) {
                preload.engine.release();
            }
        }
        if (!this.preloadQueue.isEmpty()) {
            Iterator<PreloadJob> iterator = this.preloadQueue.iterator();
            while (iterator.hasNext()) {
                PreloadJob job = iterator.next();
                if (this.items.indexOf(job.item) < 0) {
                    iterator.remove();
                    this.queuedPreloads.remove(job.key);
                }
            }
        }
        this.adapter.notifyItemRangeRemoved(0, safe);
        trimPreloads();
        if (this.listener != null) {
            this.listener.onDiscardFront(safe);
        }
        maybeNeedMore();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$setItems$0() {
        lambda$start$1(0);
    }

    private boolean firstChanged(List<VideoItem> next) {
        if (this.items.isEmpty() || next.isEmpty()) {
            return true;
        }
        return !this.items.get(0).bvid.equals(next.get(0).bvid);
    }

    void start() {
        this.active = true;
        this.suspended = false;
        this.lastPlaybackPosition = -1L;
        this.lastPlaybackProgressAt = SystemClock.elapsedRealtime();
        if (!this.items.isEmpty()) {
            final int index = this.currentIndex >= 0 ? this.currentIndex : 0;
            post(new Runnable() {
        final ImmersiveFeedView f$0 = ImmersiveFeedView.this; // from class: com.biibiagent.app.ImmersiveFeedView$$ExternalSyntheticLambda3
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$start$1(index);
                }
            });
        }
    }

    void pause() {
        stopSpeedBoost(null);
        this.autoAdvancePending = false;
        this.autoAdvanceGeneration++;
        this.suspended = true;
        this.lastPlaybackPosition = -1L;
        this.lastPlaybackProgressAt = SystemClock.elapsedRealtime();
        saveCurrentProgress();
        if (this.engine != null) {
            this.engine.pause();
        }
        if (this.danmaku != null) {
            this.danmaku.setPlaying(false, 0L);
        }
    }

    void resume() {
        if (this.active) {
            this.suspended = false;
            scheduleWindowTrim();
            this.lastPlaybackPosition = -1L;
            this.lastPlaybackProgressAt = SystemClock.elapsedRealtime();
            if (this.userPaused) {
                if (this.engine != null && this.engine.isPlaying()) {
                    this.engine.pause();
                }
                View pausedPage = this.layoutManager.findViewByPosition(this.currentIndex);
                if (pausedPage instanceof ImmersivePageView) {
                    ((ImmersivePageView) pausedPage).setPaused(true);
                }
                return;
            }
            if (this.engine != null && this.currentIndex >= 0 && this.playerView != null && this.playerView.getParent() != null) {
                this.engine.play();
                View child = this.layoutManager.findViewByPosition(this.currentIndex);
                if (child instanceof ImmersivePageView) {
                    ((ImmersivePageView) child).setPaused(false);
                }
                if (this.danmaku != null) {
                    this.danmaku.setPlaying(true, this.engine.player().getCurrentPosition());
                }
            } else if (!this.items.isEmpty()) {
                post(new Runnable() {
        final ImmersiveFeedView f$0 = ImmersiveFeedView.this; // from class: com.biibiagent.app.ImmersiveFeedView$$ExternalSyntheticLambda13
                    @Override // java.lang.Runnable
                    public final void run() {
                        this.f$0.lambda$resume$2();
                    }
                });
            }
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$resume$2() {
        lambda$start$1(this.currentIndex >= 0 ? this.currentIndex : 0);
    }

    void stop() {
        stopSpeedBoost(null);
        this.autoAdvancePending = false;
        this.autoAdvanceGeneration++;
        saveCurrentProgress();
        this.suspended = true;
        this.lastPlaybackPosition = -1L;
        this.lastPlaybackProgressAt = SystemClock.elapsedRealtime();
        this.currentIndex = -1;
        this.token++;
        if (this.engine != null) {
            this.engine.pause();
        }
        releasePreloads();
        removePlayer();
        if (this.list != null) {
            this.list.scrollToPosition(0);
        }
    }

    boolean isScrolling() {
        return (this.list == null || this.list.getScrollState() == 0) ? false : true;
    }

    void destroy() {
        stopSpeedBoost(null);
        saveCurrentProgress();
        this.token++;
        this.main.removeCallbacksAndMessages(null);
        this.pool.shutdownNow();
        releasePreloads();
        if (this.engine != null) {
            this.engine.release();
            this.engine = null;
        }
        if (this.danmaku != null) {
            if (this.danmaku.getParent() instanceof ViewGroup) {
                ((ViewGroup) this.danmaku.getParent()).removeView(this.danmaku);
            }
            this.danmaku.destroy();
            this.danmaku = null;
        }
        this.playerView = null;
    }

    void onOrientationChanged() {
        post(new Runnable() {
            @Override
            public void run() {
                if (ImmersiveFeedView.this.list != null) {
                    ImmersiveFeedView.this.list.requestLayout();
                }
                ImmersiveFeedView.this.updateActiveVideoHeight();
            }
        });
    }

    @Override // android.view.View
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w != oldw || h != oldh) {
            onOrientationChanged();
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public int currentPosition() {
        int first = this.layoutManager.findFirstVisibleItemPosition();
        if (first == -1) {
            return this.currentIndex;
        }
        View child = this.layoutManager.findViewByPosition(first);
        if (child == null) {
            return first;
        }
        int top = child.getTop();
        int height = Math.max(1, child.getHeight());
        return top < (-height) / 2 ? Math.min(this.items.size() - 1, first + 1) : first;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void maybeNeedMore() {
        if (this.moreRequested || this.items.isEmpty()) {
            return;
        }
        int index = currentPosition();
        if (index >= this.items.size() - 5) {
            this.moreRequested = true;
            if (this.listener != null) {
                this.listener.onNeedMore();
            }
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void startSpeedBoost(ImmersivePageView page) {
        if (page == null || !this.active || this.suspended || this.speedBoosted || this.engine == null || !this.engine.isPlaying()) {
            return;
        }
        View child = this.layoutManager.findViewByPosition(this.currentIndex);
        if (child != page) {
            return;
        }
        this.speedBoosted = true;
        this.speedBoostPage = page;
        this.engine.setSpeed(2.0f);
        page.showSpeedHint(true);
        Haptics.tap(this);
    }

    private void stopSpeedBoost(ImmersivePageView page) {
        if (!this.speedBoosted) {
            return;
        }
        this.speedBoosted = false;
        if (this.engine != null) {
            this.engine.setSpeed(1.0f);
        }
        ImmersivePageView target = page != null ? page : this.speedBoostPage;
        if (target != null) {
            target.showSpeedHint(false);
        }
        this.speedBoostPage = null;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void togglePlayback() {
        stopSpeedBoost(null);
        if (this.engine == null) {
            return;
        }
        if (this.engine.isPlaying()) {
            this.engine.pause();
            this.userPaused = true;
        } else {
            this.engine.play();
            this.userPaused = false;
        }
        if (this.danmaku != null) {
            this.danmaku.setPlaying(this.engine.isPlaying(), this.engine.player().getCurrentPosition());
        }
        View child = this.layoutManager.findViewByPosition(this.currentIndex);
        if (child instanceof ImmersivePageView) {
            ((ImmersivePageView) child).setPaused(!this.engine.isPlaying());
        }
        performHapticFeedback(4);
    }

    /* JADX INFO: Access modifiers changed from: private */
    /* JADX INFO: renamed from: activate, reason: merged with bridge method [inline-methods] */
    public void lambda$start$1(int index) {
        if (!this.active || this.suspended || index < 0 || index >= this.items.size()
                || this.cookies == null || !this.cookies.loggedIn()) {
            return;
        }
        if (index == this.currentIndex && this.engine != null && this.engine.isPlaying()) {
            return;
        }
        if (index != this.currentIndex) {
            this.playbackRetryCount = 0;
            this.lastPlaybackPosition = -1L;
            this.lastPlaybackProgressAt = SystemClock.elapsedRealtime();
        }
        saveCurrentProgress();
        this.currentIndex = index;
        this.autoAdvancePending = false;
        this.autoAdvanceGeneration++;
        this.userPaused = false;
        this.token++;
        this.activeReady = false;
        final int requestToken = this.token;
        suspendPreloading();
        if (this.engine != null) {
            this.engine.pause();
        }
        removePlayer();
        View child = this.layoutManager.findViewByPosition(index);
        if (child instanceof ImmersivePageView) {
            final ImmersivePageView page = (ImmersivePageView) child;
            final VideoItem item = this.items.get(index);
            Log.i("BiiBiiAgentStart", "feed start index=" + index + " bvid=" + item.bvid + " cid=" + item.cid + " duration=" + item.duration);
            page.setPaused(false);
            page.showLoading();
            page.prepareActions();
            String key = prefetchKey(item);
            JSONObject cached = this.prefetched.remove(key);
            if (cached != null) {
                play(page, item, cached);
            } else {
                this.pool.execute(new Runnable() {
        final ImmersiveFeedView f$0 = ImmersiveFeedView.this; // from class: com.biibiagent.app.ImmersiveFeedView$$ExternalSyntheticLambda5
                    @Override // java.lang.Runnable
                    public final void run() {
                        this.f$0.lambda$activate$4(item, requestToken, page);
                    }
                });
            }
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$activate$4(final VideoItem item, final int requestToken, final ImmersivePageView page) {
        if (this.cookies == null || !this.cookies.loggedIn()) {
            return;
        }
        final JSONObject value = item.bvid.isEmpty() ? null : this.api.playQuality(item.bvid, item.cid, NativeTheme.previewQuality(getContext()));
        this.main.post(new Runnable() {
        final ImmersiveFeedView f$0 = ImmersiveFeedView.this; // from class: com.biibiagent.app.ImmersiveFeedView$$ExternalSyntheticLambda6
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$activate$3(requestToken, value, page, item);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$activate$3(int requestToken, JSONObject value, ImmersivePageView page, VideoItem item) {
        if (requestToken != this.token) {
            return;
        }
        if (!this.active || this.suspended) {
            return;
        }
        if (value == null || !value.optBoolean("ok", false) || value.optString("url", "").isEmpty()) {
            page.hideLoading();
            if (requestToken == this.token && this.currentIndex >= 0 && this.currentIndex < this.items.size()) {
                this.lastPlaybackProgressAt = SystemClock.elapsedRealtime();
                this.lastPlaybackRetryAt = 0L;
                this.main.postDelayed(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        if (requestToken == ImmersiveFeedView.this.token) {
                            ImmersiveFeedView.this.retryActivePlayback("resolve");
                        }
                    }
                }, 2500L);
            }
        } else {
            play(page, item, value);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public Handoff takeHandoff(ImmersivePageView page) {
        if (this.engine == null || this.playerView == null || page == null
                || this.playerView.getParent() != page.mediaHost() || this.currentIndex < 0 || this.currentIndex >= this.items.size()) {
            return null;
        }
        stopSpeedBoost(null);
        saveCurrentProgress();
        VideoItem activeItem = this.items.get(this.currentIndex);
        VideoItem pageItem = page.currentItem;
        if (pageItem == null || pageItem.bvid == null || pageItem.bvid.isEmpty()) {
            pageItem = activeItem;
        }
        Handoff handoff = new Handoff();
        handoff.engine = this.engine;
        handoff.bvid = pageItem.bvid;
        handoff.qualityLabel = this.currentQualityLabel;
        handoff.quality = this.currentQuality;
        handoff.availableQn = this.currentAvailableQn;
        long pageCid = pageItem.cid;
        if (pageCid <= 0 && pageItem == activeItem && this.currentCid > 0) {
            pageCid = this.currentCid;
        }
        handoff.cid = pageCid > 0 ? pageCid : activeItem.cid;
        handoff.positionMs = Math.max(0L, this.engine.player().getCurrentPosition());
        handoff.durationMs = Math.max(0L, this.engine.player().getDuration());
        page.setLiveVideoSource(null);
        if (this.playerView.getParent() instanceof ViewGroup) {
            ((ViewGroup) this.playerView.getParent()).removeView(this.playerView);
        }
        if (this.danmaku != null) {
            this.danmaku.setPlaying(false, 0L);
            if (this.danmaku.getParent() instanceof ViewGroup) {
                ((ViewGroup) this.danmaku.getParent()).removeView(this.danmaku);
            }
        }
        this.engine.setListener(null);
        this.engine.adoptAsPlayer();
        this.engine = null;
        this.playerView = null;
        return handoff;
    }

    boolean isCurrentBvid(String bvid) {
        VideoItem item = currentItem();
        return (item == null || item.bvid == null || !item.bvid.equals(bvid)) ? false : true;
    }

    void adoptPlayerHandback(Handoff handoff) {
        if (handoff == null || handoff.engine == null) {
            return;
        }
        if (!this.active || !isCurrentBvid(handoff.bvid)) {
            handoff.engine.release();
            return;
        }
        this.suspended = false;
        this.userPaused = false;
        this.engine = handoff.engine;
        VideoItem item = this.items.get(this.currentIndex);
        this.currentCid = handoff.cid > 0 ? handoff.cid : item.cid;
        if (this.currentCid > 0) {
            item.cid = this.currentCid;
        }
        this.currentQualityLabel = handoff.qualityLabel;
        this.currentQuality = handoff.quality;
        ensureDanmaku();
        this.playerView = this.engine.view();
        this.playerView.setClickable(false);
        this.playerView.setFocusable(false);
        resetPlayerSurfaceLayout();
        this.engine.setFitMode();
        this.engine.player().setRepeatMode(0);
        bindEngine(this.engine);
        View child = this.layoutManager.findViewByPosition(this.currentIndex);
        if (!(child instanceof ImmersivePageView)) {
            this.engine.release();
            return;
        }
        ImmersivePageView page = (ImmersivePageView) child;
        if (this.playerView.getParent() instanceof ViewGroup) {
            ((ViewGroup) this.playerView.getParent()).removeView(this.playerView);
        }
        page.mediaHost().addView(this.playerView, feedVideoParams(page));
        this.playerView.setAlpha(1.0f);
        this.playerView.setVisibility(0);
        page.setLiveVideoSource(this.engine.videoSurface());
        if (this.danmaku.getParent() instanceof ViewGroup) {
            ((ViewGroup) this.danmaku.getParent()).removeView(this.danmaku);
        }
        page.mediaHost().addView(this.danmaku, new FrameLayout.LayoutParams(-1, -1));
        this.danmaku.bringToFront();
        loadFeedDanmaku(item, this.currentCid);
        this.danmaku.setPlaying(true, this.engine.player().getCurrentPosition());
        this.engine.play();
        page.hideLoading();
        page.setPaused(false);
        page.prepareActions();
        this.lastProgressSaveAt = System.currentTimeMillis();
    }

    private FrameLayout.LayoutParams feedVideoParams(ImmersivePageView page) {
        int width = page.getWidth();
        if (width <= 0) {
            width = getWidth();
        }
        if (width <= 0) {
            width = getResources().getDisplayMetrics().widthPixels;
        }
        int maxHeight = page.getHeight();
        if (maxHeight <= 0) {
            maxHeight = getHeight();
        }
        if (maxHeight <= 0) {
            maxHeight = getResources().getDisplayMetrics().heightPixels;
        }
        int height = videoHeightForWidth(width, maxHeight);
        return new FrameLayout.LayoutParams(-1, height, 17);
    }

    private int videoHeightForWidth(int width, int maxHeight) {
        float aspect = this.engine == null ? 0.0f : this.engine.videoAspect();
        if (aspect <= 0.15f || aspect >= 8.0f) {
            VideoItem item = currentItem();
            aspect = item == null ? 0.0f : item.aspect;
        }
        if (aspect <= 0.15f || aspect >= 8.0f) {
            aspect = 1.7777778f;
        }
        int height = Math.round(Math.max(1, width) / aspect);
        if (maxHeight > 0) {
            height = Math.min(height, maxHeight);
        }
        return Math.max(1, height);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void updateActiveVideoHeight() {
        if (this.playerView == null || this.engine == null || !(this.playerView.getParent() instanceof ViewGroup)) {
            return;
        }
        ViewGroup parent = (ViewGroup) this.playerView.getParent();
        int width = parent.getWidth();
        if (width <= 0) {
            width = getWidth();
        }
        int maxHeight = parent.getHeight();
        if (maxHeight <= 0) {
            maxHeight = getHeight();
        }
        int height = videoHeightForWidth(width, maxHeight);
        ViewGroup.LayoutParams params = this.playerView.getLayoutParams();
        if (params == null || params.height != height) {
            this.playerView.setLayoutParams(new FrameLayout.LayoutParams(-1, height, 17));
        }
    }

    private void play(final ImmersivePageView page, VideoItem item, JSONObject value) {
        if (this.cookies == null || !this.cookies.loggedIn()) {
            page.hideLoading();
            return;
        }
        this.userPaused = false;
        String url = value.optString("url", "");
        String backup = value.optString("backup", "");
        if (url.isEmpty()) {
            page.hideLoading();
            return;
        }
        String audio = value.optString(MimeTypes.BASE_TYPE_AUDIO, "");
        String audioBackup = value.optString("audioBackup", "");
        this.currentQualityLabel = value.optString("qualityLabel", "");
        this.currentQuality = NativeTheme.clampQuality(value.optInt("quality", this.currentQuality));
        JSONArray qnRows = value.optJSONArray("availableQn");
        if (qnRows != null && qnRows.length() > 0) {
            this.currentAvailableQn = new int[qnRows.length()];
            for (int i = 0; i < qnRows.length(); i++) {
                this.currentAvailableQn[i] = qnRows.optInt(i, 0);
            }
        }
        this.currentCid = value.optLong(CmcdConfiguration.KEY_CONTENT_ID, item.cid);
        if (this.currentCid > 0) {
            item.cid = this.currentCid;
        }
        Preload preloaded = takePreload(item);
        if (preloaded != null) {
            if (this.engine != null && this.engine != preloaded.engine) {
                this.engine.setListener(null);
                this.engine.pause();
                this.engine.release();
            }
            this.engine = preloaded.engine;
            this.playerView = this.engine.view();
            this.engine.setFitMode();
            this.engine.setMuted(false);
            this.engine.player().setRepeatMode(0);
            bindEngine(this.engine);
        } else {
            ensureEngine();
        }
        resetPlayerSurfaceLayout();
        if (this.playerView.getParent() instanceof ViewGroup) {
            ((ViewGroup) this.playerView.getParent()).removeView(this.playerView);
        }
        page.mediaHost().addView(this.playerView, feedVideoParams(page));
        this.playerView.setAlpha(0.0f);
        this.playerView.setVisibility(0);
        page.setLiveVideoSource(this.engine.videoSurface());
        page.attachPlayer(this.playerView);
        page.bindLoading(this.engine);
        ensureDanmaku();
        if (this.danmaku.getParent() instanceof ViewGroup) {
            ((ViewGroup) this.danmaku.getParent()).removeView(this.danmaku);
        }
        page.mediaHost().addView(this.danmaku, new FrameLayout.LayoutParams(-1, -1));
        this.danmaku.bringToFront();
        loadFeedDanmaku(item, this.currentCid);
        if (preloaded != null) {
            this.engine.activate();
            this.engine.play();
            markActiveReady();
            revealPlayerAfter(this.engine, page, 160L);
            return;
        }
        this.engine.load(url, backup, audio, audioBackup, true, false, false, resumeStartMs(item), value);
        revealPlayerAfter(this.engine, page, 360L);
    }

    private void resetPlayerSurfaceLayout() {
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
            if (params.width != -1 || params.height != -1 || params.gravity != 17
                    || params.leftMargin != 0 || params.topMargin != 0) {
                params.width = -1;
                params.height = -1;
                params.gravity = 17;
                params.leftMargin = 0;
                params.topMargin = 0;
                surface.setLayoutParams(params);
            }
        } else if (raw != null && (raw.width != -1 || raw.height != -1)) {
            raw.width = -1;
            raw.height = -1;
            surface.setLayoutParams(raw);
        }
    }

    private void revealPlayerAfter(final VideoEngine target, final ImmersivePageView page, long delay) {
        this.main.postDelayed(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                if (ImmersiveFeedView.this.engine != target || ImmersiveFeedView.this.playerView == null) {
                    return;
                }
                if (ImmersiveFeedView.this.playerView.getAlpha() >= 1.0f) {
                    return;
                }
                if (target.player().getPlaybackState() != Player.STATE_READY) {
                    if (ImmersiveFeedView.this.engine == target) {
                        ImmersiveFeedView.this.revealPlayerAfter(target, page, 250L);
                    }
                    return;
                }
                ImmersiveFeedView.this.rebindPlayerSurface(target);
                if (!target.hasRenderedFirstFrame()) {
                    long position = Math.max(0L, target.player().getCurrentPosition());
                    target.player().seekTo(position + 1L);
                }
                ImmersiveFeedView.this.playerView.setAlpha(1.0f);
                ImmersiveFeedView.this.playerView.setVisibility(0);
                page.hideLoading();
            }
        }, delay);
    }

    private void rebindPlayerSurface(VideoEngine target) {
        if (!(this.playerView instanceof PlayerView) || target == null) {
            return;
        }
        PlayerView view = (PlayerView) this.playerView;
        view.setPlayer(null);
        view.setPlayer(target.player());
        view.setResizeMode(0);
    }

    private void ensureEngine() {
        if (this.engine != null) {
            return;
        }
        this.engine = new VideoEngine(getContext(), this.cookies, true);
        this.engine.setFitMode();
        this.playerView = this.engine.view();
        this.playerView.setClickable(false);
        this.playerView.setFocusable(false);
        bindEngine(this.engine);
    }

    /* JADX INFO: renamed from: com.biibiagent.app.ImmersiveFeedView$2, reason: invalid class name */
    class AnonymousClass2 implements VideoEngine.Listener {
        final /* synthetic */ VideoEngine val$value;

        AnonymousClass2(VideoEngine videoEngine) {
            this.val$value = videoEngine;
        }

        @Override // com.biibiagent.app.VideoEngine.Listener
        public void onProgress(long positionMs, long durationMs, boolean playing) {
            if (ImmersiveFeedView.this.engine != this.val$value) {
                return;
            }
            View child = ImmersiveFeedView.this.layoutManager.findViewByPosition(ImmersiveFeedView.this.currentIndex);
            if (child instanceof ImmersivePageView) {
                ImmersivePageView page = (ImmersivePageView) child;
                if (this.val$value.player().getPlaybackState() == 2) {
                    page.bindLoading(this.val$value);
                    page.showBuffering();
                } else if (this.val$value.hasRenderedFirstFrame()) {
                    page.hideLoading();
                }
            }
            if (ImmersiveFeedView.this.danmaku != null) {
                ImmersiveFeedView.this.danmaku.setPlaying(playing, positionMs);
            }
            if (playing && positionMs >= C.DEFAULT_MAX_SEEK_TO_PREVIOUS_POSITION_MS) {
                long now = System.currentTimeMillis();
                if (now - ImmersiveFeedView.this.lastProgressSaveAt >= 5000) {
                    ImmersiveFeedView.this.lastProgressSaveAt = now;
                    VideoItem item = ImmersiveFeedView.this.currentItem();
                    if (item != null && !item.bvid.isEmpty()) {
                        WatchStore.save(item.bvid, item.cid, positionMs, durationMs);
                        if (now - ImmersiveFeedView.this.lastHistoryReportAt >= C.DEFAULT_SEEK_FORWARD_INCREMENT_MS) {
                            ImmersiveFeedView.this.lastHistoryReportAt = now;
                            ImmersiveFeedView.this.reportWatchHistory(item, positionMs);
                        }
                    }
                }
            }
            ImmersiveFeedView.this.trackPlaybackProgress(positionMs);
        }

        @Override // com.biibiagent.app.VideoEngine.Listener
        public void onReady() {
            if (ImmersiveFeedView.this.engine == this.val$value) {
                ImmersiveFeedView.this.markActiveReady();
            }
        }

        @Override // com.biibiagent.app.VideoEngine.Listener
        public void onFirstFrame() {
            if (ImmersiveFeedView.this.engine != this.val$value || ImmersiveFeedView.this.playerView == null) {
                return;
            }
            ImmersiveFeedView.this.playerView.setAlpha(1.0f);
            ImmersiveFeedView.this.playerView.setVisibility(0);
            View child = ImmersiveFeedView.this.layoutManager.findViewByPosition(ImmersiveFeedView.this.currentIndex);
            if (child instanceof ImmersivePageView) {
                ((ImmersivePageView) child).hideLoading();
            }
            ImmersiveFeedView.this.markActiveReady();
        }

        @Override // com.biibiagent.app.VideoEngine.Listener
        public void onVideoSizeChanged(float aspect) {
            if (ImmersiveFeedView.this.engine != this.val$value) {
                return;
            }
            Handler handler = ImmersiveFeedView.this.main;
            final ImmersiveFeedView immersiveFeedView = ImmersiveFeedView.this;
            handler.post(new Runnable() {
        final AnonymousClass2 f$0 = AnonymousClass2.this; // from class: com.biibiagent.app.ImmersiveFeedView$2$$ExternalSyntheticLambda0
                @Override // java.lang.Runnable
                public final void run() {
                    immersiveFeedView.updateActiveVideoHeight();
                }
            });
        }

        @Override // com.biibiagent.app.VideoEngine.Listener
        public void onEnded() {
            if (ImmersiveFeedView.this.engine == this.val$value) {
                ImmersiveFeedView.this.handlePlaybackEnded();
            }
        }

        @Override // com.biibiagent.app.VideoEngine.Listener
        public void onError(String message) {
            if (ImmersiveFeedView.this.engine != this.val$value) {
                return;
            }
            Log.w("BiiBiiAgentStart", "feed player error: " + message);
            if (ImmersiveFeedView.this.danmaku != null) {
                ImmersiveFeedView.this.danmaku.setPlaying(false, 0L);
            }
            if (ImmersiveFeedView.this.playerView == null) {
                return;
            }
            ImmersiveFeedView.this.playerView.setAlpha(0.0f);
            ImmersiveFeedView.this.playerView.setVisibility(4);
            View child = ImmersiveFeedView.this.layoutManager.findViewByPosition(ImmersiveFeedView.this.currentIndex);
            if (child instanceof ImmersivePageView) {
                ((ImmersivePageView) child).hideLoading();
            }
            final VideoEngine target = this.val$value;
            ImmersiveFeedView.this.main.postDelayed(new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                    if (ImmersiveFeedView.this.engine == target) {
                        ImmersiveFeedView.this.retryActivePlayback("error");
                    }
                }
            }, 800L);
        }
    }

    private void bindEngine(VideoEngine value) {
        value.setListener(new AnonymousClass2(value));
    }

    private void trackPlaybackProgress(long positionMs) {
        if (!this.active || this.suspended) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (this.engine == null || !this.engine.player().getPlayWhenReady() || this.userPaused) {
            this.lastPlaybackPosition = positionMs;
            this.lastPlaybackProgressAt = now;
            return;
        }
        if (positionMs != this.lastPlaybackPosition) {
            this.lastPlaybackPosition = positionMs;
            this.lastPlaybackProgressAt = now;
            if (now - this.lastPlaybackRetryAt > 4000L) {
                this.playbackRetryCount = 0;
                this.playbackSkipStreak = 0;
            }
            return;
        }
        if (this.lastPlaybackProgressAt <= 0L) {
            this.lastPlaybackProgressAt = now;
            return;
        }
        if (now - this.lastPlaybackProgressAt >= 10000L) {
            retryActivePlayback("stalled");
        }
    }

    private void retryActivePlayback(String reason) {
        if (!this.active || this.suspended || this.userPaused || this.currentIndex < 0 || this.currentIndex >= this.items.size()) {
            return;
        }
        View child = this.layoutManager.findViewByPosition(this.currentIndex);
        if (!(child instanceof ImmersivePageView)) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now - this.lastPlaybackRetryAt < 10000L) {
            return;
        }
        this.lastPlaybackRetryAt = now;
        this.lastPlaybackProgressAt = now;
        if (this.playbackRetryCount >= 2) {
            this.playbackRetryCount = 0;
            this.playbackSkipStreak++;
            if (this.playbackSkipStreak > 3) {
                this.playbackSkipStreak = 0;
                Toast.makeText(getContext(), "视频加载失败，请稍后重试", Toast.LENGTH_SHORT).show();
                return;
            }
            int next = this.currentIndex + 1;
            if (next < this.items.size()) {
                Log.w("BiiBiiAgentStart", "skip unplayable feed item " + this.currentIndex + " -> " + next);
                if (this.engine != null) {
                    this.engine.pause();
                }
                lambda$start$1(next);
                return;
            }
        }
        this.playbackRetryCount++;
        Log.w("BiiBiiAgentStart", "retry feed playback reason=" + reason + " attempt=" + this.playbackRetryCount + " index=" + this.currentIndex);
        VideoItem retryItem = this.items.get(this.currentIndex);
        String retryKey = prefetchKey(retryItem);
        this.prefetched.remove(retryKey);
        Preload stale = this.preloads.remove(retryKey);
        if (stale != null) {
            stale.engine.release();
        }
        ((ImmersivePageView) child).showLoading();
        if (this.engine != null) {
            this.engine.pause();
        }
        lambda$start$1(this.currentIndex);
    }

    private void removePlayer() {
        stopSpeedBoost(null);
        this.activeReady = false;
        if (this.playerView != null && (this.playerView.getParent() instanceof ViewGroup)) {
            ViewGroup parent = (ViewGroup) this.playerView.getParent();
            if (parent.getParent() instanceof ImmersivePageView) {
                ((ImmersivePageView) parent.getParent()).setLiveVideoSource(null);
            }
            parent.removeView(this.playerView);
        }
        if (this.danmaku != null) {
            this.danmaku.setPlaying(false, 0L);
            if (this.danmaku.getParent() instanceof ViewGroup) {
                ((ViewGroup) this.danmaku.getParent()).removeView(this.danmaku);
            }
            this.danmaku.load(0L);
        }
    }

    private void ensureDanmaku() {
        if (this.danmaku != null) {
            return;
        }
        this.danmaku = new DanmakuView(getContext(), this.api, this.extras);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public VideoItem currentItem() {
        if (this.currentIndex < 0 || this.currentIndex >= this.items.size()) {
            return null;
        }
        return this.items.get(this.currentIndex);
    }

    private long resumeStartMs(VideoItem item) {
        long seconds = Math.max(WatchStore.position(item.bvid, item.cid), item.progressSec);
        if (item.durationSec <= 0 || seconds < item.durationSec - 3) {
            return Math.max(0L, seconds) * 1000;
        }
        return 0L;
    }

    private void saveCurrentProgress() {
        VideoItem item;
        if (this.engine == null || (item = currentItem()) == null || item.bvid.isEmpty()) {
            return;
        }
        long position = this.engine.player().getCurrentPosition();
        long duration = this.engine.player().getDuration();
        if (position >= C.DEFAULT_MAX_SEEK_TO_PREVIOUS_POSITION_MS) {
            WatchStore.save(item.bvid, item.cid, position, duration);
            reportWatchHistory(item, position);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void reportWatchHistory(VideoItem item, long positionMs) {
        if (item == null || item.aid <= 0 || item.cid <= 0) {
            return;
        }
        if (positionMs < 1000) {
            return;
        }
        final long aid = item.aid;
        final long cid = item.cid;
        final int seconds = (int) (positionMs / 1000);
        try {
            this.pool.execute(new Runnable() {
        final ImmersiveFeedView f$0 = ImmersiveFeedView.this; // from class: com.biibiagent.app.ImmersiveFeedView$$ExternalSyntheticLambda12
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$reportWatchHistory$6(aid, cid, seconds);
                }
            });
        } catch (Throwable th) {
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$reportWatchHistory$6(long aid, long cid, int seconds) {
        this.extras.reportHistory(aid, cid, seconds);
    }

    private void loadFeedDanmaku(VideoItem item, long cid) {
        ensureDanmaku();
        if (cid > 0) {
            this.danmaku.load(cid);
            return;
        }
        final String bvid = item.bvid == null ? "" : item.bvid;
        if (bvid.isEmpty()) {
            return;
        }
        final int index = this.currentIndex;
        this.pool.execute(new Runnable() {
        final ImmersiveFeedView f$0 = ImmersiveFeedView.this; // from class: com.biibiagent.app.ImmersiveFeedView$$ExternalSyntheticLambda7
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$loadFeedDanmaku$8(bvid, index);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$loadFeedDanmaku$8(final String bvid, final int index) {
        final long resolved = this.api.resolveCid(bvid);
        this.main.post(new Runnable() {
        final ImmersiveFeedView f$0 = ImmersiveFeedView.this; // from class: com.biibiagent.app.ImmersiveFeedView$$ExternalSyntheticLambda0
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$loadFeedDanmaku$7(index, bvid, resolved);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$loadFeedDanmaku$7(int index, String bvid, long resolved) {
        if (destroyedOrStale(index, bvid) || resolved <= 0) {
            return;
        }
        if (this.currentIndex >= 0 && this.currentIndex < this.items.size()) {
            this.items.get(this.currentIndex).cid = resolved;
        }
        if (this.danmaku != null) {
            this.danmaku.load(resolved);
        }
    }

    private boolean destroyedOrStale(int index, String bvid) {
        VideoItem item = currentItem();
        return item == null || item.bvid == null || !item.bvid.equals(bvid);
    }

    private void prefetch(int start, int count) {
        for (int i = start; i < Math.min(this.items.size(), start + count); i++) {
            final VideoItem item = this.items.get(i);
            if (!item.pic.isEmpty()) {
                Glide.with(this).load(item.pic).preload();
            }
            final String key = prefetchKey(item);
            if (!item.bvid.isEmpty() && !this.preloads.containsKey(key) && !this.queuedPreloads.contains(key) && !this.preloadInFlightKeys.contains(key)) {
                JSONObject cached = this.prefetched.get(key);
                if (cached != null) {
                    lambda$prefetch$9(item, cached, key);
                } else {
                    final int preferredQn = NativeTheme.previewQuality(getContext());
                    this.pool.execute(new Runnable() {
        final ImmersiveFeedView f$0 = ImmersiveFeedView.this; // from class: com.biibiagent.app.ImmersiveFeedView$$ExternalSyntheticLambda11
                        @Override // java.lang.Runnable
                        public final void run() {
                            this.f$0.lambda$prefetch$10(item, preferredQn, key);
                        }
                    });
                }
            }
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$prefetch$10(final VideoItem item, int preferredQn, final String key) {
        final JSONObject value = this.api.playQuality(item.bvid, item.cid, preferredQn);
        if (value != null && value.optBoolean("ok", false) && !value.optString("url", "").isEmpty()) {
            this.prefetched.put(key, value);
            this.main.post(new Runnable() {
        final ImmersiveFeedView f$0 = ImmersiveFeedView.this; // from class: com.biibiagent.app.ImmersiveFeedView$$ExternalSyntheticLambda1
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$prefetch$9(item, value, key);
                }
            });
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    /* JADX INFO: renamed from: enqueuePreload, reason: merged with bridge method [inline-methods] */
    public void lambda$prefetch$9(VideoItem item, JSONObject value, String key) {
        int index = this.items.indexOf(item);
        if (index < 0) {
            this.prefetched.remove(key);
            return;
        }
        if (!this.active || this.suspended || item.bvid.isEmpty() || this.preloads.containsKey(key) || this.queuedPreloads.contains(key) || this.preloadInFlightKeys.contains(key) || index <= this.currentIndex || index > this.currentIndex + 2) {
            return;
        }
        this.preloadQueue.addLast(new PreloadJob(item, value, key));
        this.queuedPreloads.add(key);
        startNextPreload();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void startNextPreload() {
        if (this.preloadsInFlight >= 2 || this.preloadQueue.isEmpty() || !this.active || this.suspended || !this.activeReady || isScrolling()) {
            return;
        }
        PreloadJob chosen = null;
        int chosenIndex = Integer.MAX_VALUE;
        for (PreloadJob job : this.preloadQueue) {
            int index = this.items.indexOf(job.item);
            if (index > this.currentIndex && index <= this.currentIndex + 2 && index < chosenIndex) {
                chosen = job;
                chosenIndex = index;
            }
        }
        if (chosen == null) {
            this.preloadQueue.clear();
            this.queuedPreloads.clear();
            return;
        }
        this.preloadQueue.remove(chosen);
        this.queuedPreloads.remove(chosen.key);
        final String key = chosen.key;
        JSONObject value = chosen.source;
        String url = value.optString("url", "");
        if (url.isEmpty() || this.preloads.containsKey(key)) {
            startNextPreload();
            return;
        }
        final int token = this.preloadToken;
        this.preloadsInFlight++;
        this.preloadInFlightKeys.add(key);
        VideoEngine preload = new VideoEngine(getContext(), this.cookies, true, true);
        preload.setActiveTrackEnabled(false);
        preload.setFitMode();
        preload.setListener(new VideoEngine.Listener() {
        final ImmersiveFeedView f$0 = ImmersiveFeedView.this; // from class: com.biibiagent.app.ImmersiveFeedView.3
            @Override // com.biibiagent.app.VideoEngine.Listener
            public void onProgress(long positionMs, long durationMs, boolean playing) {
            }

            @Override // com.biibiagent.app.VideoEngine.Listener
            public void onReady() {
                ImmersiveFeedView.this.finishPreload(token, key, true);
            }

            @Override // com.biibiagent.app.VideoEngine.Listener
            public void onFirstFrame() {
            }

            @Override // com.biibiagent.app.VideoEngine.Listener
            public void onError(String message) {
                ImmersiveFeedView.this.finishPreload(token, key, false);
            }
        });
        this.preloads.put(key, new Preload(preload, value));
        preload.load(url, value.optString("backup", ""), value.optString(MimeTypes.BASE_TYPE_AUDIO, ""), value.optString("audioBackup", ""), false, true, false, resumeStartMs(chosen.item), value);
        trimPreloads();
        this.main.postDelayed(new Runnable() {
        final ImmersiveFeedView f$0 = ImmersiveFeedView.this; // from class: com.biibiagent.app.ImmersiveFeedView$$ExternalSyntheticLambda8
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$startNextPreload$11(token, key);
            }
        }, 12000L);
        this.main.post(new Runnable() {
        final ImmersiveFeedView f$0 = ImmersiveFeedView.this; // from class: com.biibiagent.app.ImmersiveFeedView$$ExternalSyntheticLambda9
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.startNextPreload();
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$startNextPreload$11(int token, String key) {
        if (token == this.preloadToken && this.preloadInFlightKeys.contains(key)) {
            finishPreload(token, key, false);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void finishPreload(int token, String key, boolean keep) {
        Preload preload;
        boolean current = token == this.preloadToken;
        this.preloadsInFlight = Math.max(0, this.preloadsInFlight - 1);
        this.preloadInFlightKeys.remove(key);
        if ((!keep || !current) && (preload = this.preloads.remove(key)) != null) {
            preload.engine.release();
        }
        startNextPreload();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void markActiveReady() {
        if (!this.active || this.suspended) {
            return;
        }
        this.activeReady = true;
        schedulePrefetch();
    }

    private void schedulePrefetch() {
        if (this.prefetchWork != null) {
            this.main.removeCallbacks(this.prefetchWork);
        }
        this.prefetchWork = new Runnable() {
        final ImmersiveFeedView f$0 = ImmersiveFeedView.this; // from class: com.biibiagent.app.ImmersiveFeedView$$ExternalSyntheticLambda10
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$schedulePrefetch$12();
            }
        };
        this.main.postDelayed(this.prefetchWork, 300L);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$schedulePrefetch$12() {
        this.prefetchWork = null;
        if (!this.active || this.suspended || !this.activeReady || isScrolling()) {
            return;
        }
        prefetch(this.currentIndex + 1, 2);
        startNextPreload();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void suspendPreloading() {
        if (this.prefetchWork != null) {
            this.main.removeCallbacks(this.prefetchWork);
            this.prefetchWork = null;
        }
        this.preloadQueue.clear();
        this.queuedPreloads.clear();
        this.preloadToken++;
        for (String key : new ArrayList<String>(this.preloadInFlightKeys)) {
            Preload slow = this.preloads.remove(key);
            if (slow != null) {
                slow.engine.release();
            }
        }
        this.preloadInFlightKeys.clear();
        this.preloadsInFlight = 0;
    }

    private void trimPreloads() {
        if (this.preloads.size() <= 2) {
            return;
        }
        Set<String> keep = new HashSet<>();
        int i = this.currentIndex;
        while (true) {
            i++;
            if (i > this.currentIndex + 2 || i >= this.items.size()) {
                break;
            } else {
                keep.add(prefetchKey(this.items.get(i)));
            }
        }
        Iterator<Map.Entry<String, Preload>> iterator = this.preloads.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, Preload> entry = iterator.next();
            if (!keep.contains(entry.getKey())) {
                entry.getValue().engine.release();
                iterator.remove();
            }
        }
    }

    private void releasePreloads() {
        suspendPreloading();
        for (Preload preload : this.preloads.values()) {
            preload.engine.release();
        }
        this.preloads.clear();
    }

    private Preload takePreload(VideoItem item) {
        Preload preload;
        if (item == null || (preload = this.preloads.remove(prefetchKey(item))) == null) {
            return null;
        }
        if (preload.engine.player().getPlayerError() != null) {
            preload.engine.release();
            return null;
        }
        return preload;
    }

    private static String key(VideoItem item) {
        return item.bvid + ":" + item.cid;
    }

    private String prefetchKey(VideoItem item) {
        return key(item) + ":" + NativeTheme.previewQuality(getContext());
    }

    /* JADX INFO: Access modifiers changed from: private */
    final class Adapter extends RecyclerView.Adapter<Adapter.Holder> {
        private Adapter() {
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
            ImmersivePageView page = new ImmersivePageView(parent.getContext(), ImmersiveFeedView.this.api, ImmersiveFeedView.this.cookies);
            page.setLayoutParams(new RecyclerView.LayoutParams(-1, -1));
            return new Holder(page);
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public void onBindViewHolder(final Holder holder, int position) {
            final VideoItem item = (VideoItem) ImmersiveFeedView.this.items.get(position);
            holder.page.bind(item);
            ImmersivePageView immersivePageView = holder.page;
            Runnable runnable = new Runnable() {
        final Adapter f$0 = Adapter.this; // from class: com.biibiagent.app.ImmersiveFeedView$Adapter$$ExternalSyntheticLambda0
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$onBindViewHolder$0(item, holder);
                }
            };
            final ImmersiveFeedView immersiveFeedView = ImmersiveFeedView.this;
            immersivePageView.setPageTapActions(runnable, new Runnable() {
        final Adapter f$0 = Adapter.this; // from class: com.biibiagent.app.ImmersiveFeedView$Adapter$$ExternalSyntheticLambda1
                @Override // java.lang.Runnable
                public final void run() {
                    immersiveFeedView.togglePlayback();
                }
            });
            immersivePageView.setCommentAction(new Runnable() {
                @Override // java.lang.Runnable
                public final void run() {
                    if (ImmersiveFeedView.this.listener != null) {
                        ImmersiveFeedView.this.listener.onOpenComments(item, holder.page, ImmersiveFeedView.this.takeHandoff(holder.page));
                    }
                }
            });
            immersivePageView.setSpeedActions(new Runnable() {
                @Override // java.lang.Runnable
                public final void run() {
                    ImmersiveFeedView.this.startSpeedBoost(holder.page);
                }
            }, new Runnable() {
                @Override // java.lang.Runnable
                public final void run() {
                    ImmersiveFeedView.this.stopSpeedBoost(holder.page);
                }
            });
            holder.page.avatarView().setOnClickListener(new View.OnClickListener() {
        final Adapter f$0 = Adapter.this; // from class: com.biibiagent.app.ImmersiveFeedView$Adapter$$ExternalSyntheticLambda2
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    this.f$0.lambda$onBindViewHolder$1(item, view);
                }
            });
            holder.page.railOwnerView().setOnClickListener(new View.OnClickListener() {
        final Adapter f$0 = Adapter.this;
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    this.f$0.lambda$onBindViewHolder$1(item, view);
                }
            });
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$onBindViewHolder$0(VideoItem item, Holder holder) {
            if (ImmersiveFeedView.this.listener != null) {
                ImmersiveFeedView.this.listener.onOpen(item, holder.page, ImmersiveFeedView.this.takeHandoff(holder.page));
            }
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$onBindViewHolder$1(VideoItem item, View v) {
            if (item.mid <= 0 || ImmersiveFeedView.this.listener == null) {
                return;
            }
            ImmersiveFeedView.this.listener.onProfile(item.mid);
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public void onViewRecycled(Holder holder) {
            super.onViewRecycled(holder);
            holder.page.recycleForPool();
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public int getItemCount() {
            return ImmersiveFeedView.this.items.size();
        }

        final class Holder extends RecyclerView.ViewHolder {
            final ImmersivePageView page;

            Holder(ImmersivePageView page) {
                super(page);
                this.page = page;
            }
        }
    }

    static final class ImmersivePageView extends FrameLayout implements FavoriteFolderDrawer.Host {
        private static final int RAIL_ICON = -1;
        private static final int RAIL_WIDTH_DP = 64;
        private static final int RAIL_TITLE_GAP_DP = 16;
        private long actionAid;
        private int actionRevision;
        private boolean actionStateLoaded;
        private boolean actionStateLoading;
        private final BiliApi api;
        private final ImageView avatar;
        private final FrameLayout avatarBox;
        private final ImageView backdrop;
        private final View backdropScrim;
        private long coinCount;
        private LinearLayout coinGroup;
        private final CoinStateView coinIcon;
        private boolean coinRequesting;
        private final TextView coinValue;
        private LinearLayout commentGroup;
        private long commentCount;
        private TextView commentValue;
        private final ImageView cover;
        private VideoItem currentItem;
        private final BiliExtras extras;
        private boolean faved;
        private long favoriteCount;
        private FavoriteFolderDrawer favoriteDrawer;
        private final List<FavoriteFolder> favoriteFolders;
        private LinearLayout favoriteGroup;
        private final ImageView favoriteIcon;
        private final TextView favoriteValue;
        private long likeCount;
        private LinearLayout likeGroup;
        private final ImageView likeIcon;
        private boolean likeRequesting;
        private final TextView likeValue;
        private boolean liked;
        private final LiveVideoBackdropView liveBackdrop;
        private final LoadingStatusView loading;
        private final Handler main;
        private final FrameLayout mediaHost;
        private Runnable onComments;
        private Runnable onPageDoubleTap;
        private Runnable onPageTap;
        private Runnable onSpeedEnd;
        private Runnable onSpeedStart;
        private LinearLayout shareGroup;
        private ImageView shareIcon;
        private TextView shareLabel;
        private final Runnable shareResetRunnable = new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                if (ImmersivePageView.this.shareLabel != null) {
                    ImmersivePageView.this.shareLabel.setText("分享");
                }
            }
        };
        private final TextView speedHint;
        private boolean longPressConsumed;
        private final TextView owner;
        private final GestureDetector pageGestureDetector;
        private final FrostedGlyphView pauseGlyph;
        private final TextView playCount;
        private final LinearLayout rail;
        private final TextView railOwner;
        private final TextView title;
        private int userCoins;

        ImmersivePageView(Context context, BiliApi api, CookieStore cookies) {
            super(context);
            this.main = new Handler(Looper.getMainLooper());
            this.actionAid = 0L;
            this.liked = false;
            this.faved = false;
            this.userCoins = 0;
            this.likeCount = 0L;
            this.coinCount = 0L;
            this.favoriteCount = 0L;
            this.likeRequesting = false;
            this.coinRequesting = false;
            this.actionStateLoading = false;
            this.actionStateLoaded = false;
            this.actionRevision = 0;
            this.favoriteFolders = new ArrayList();
            this.api = api;
            this.extras = new BiliExtras(cookies, api);
            setBackgroundColor(ViewCompat.MEASURED_STATE_MASK);
            setClickable(true);
            this.pageGestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
        final ImmersivePageView f$0 = ImmersivePageView.this; // from class: com.biibiagent.app.ImmersiveFeedView.ImmersivePageView.1
                @Override // android.view.GestureDetector.SimpleOnGestureListener, android.view.GestureDetector.OnDoubleTapListener
                public boolean onSingleTapConfirmed(MotionEvent e) {
                    if (ImmersivePageView.this.longPressConsumed) {
                        ImmersivePageView.this.longPressConsumed = false;
                        return true;
                    }
                    if (ImmersivePageView.this.onPageTap != null) {
                        ImmersivePageView.this.onPageTap.run();
                        return true;
                    }
                    return true;
                }

                @Override // android.view.GestureDetector.SimpleOnGestureListener, android.view.GestureDetector.OnDoubleTapListener
                public boolean onDoubleTap(MotionEvent e) {
                    if (ImmersivePageView.this.onPageDoubleTap != null) {
                        ImmersivePageView.this.onPageDoubleTap.run();
                        return true;
                    }
                    return true;
                }

                @Override // android.view.GestureDetector.SimpleOnGestureListener
                public void onLongPress(MotionEvent e) {
                    ImmersivePageView.this.longPressConsumed = true;
                    if (ImmersivePageView.this.onSpeedStart != null) {
                        ImmersivePageView.this.onSpeedStart.run();
                    }
                }
            });
            setOnTouchListener(new View.OnTouchListener() {
        final ImmersivePageView f$0 = ImmersivePageView.this; // from class: com.biibiagent.app.ImmersiveFeedView$ImmersivePageView$$ExternalSyntheticLambda14
                @Override // android.view.View.OnTouchListener
                public final boolean onTouch(View view, MotionEvent motionEvent) {
                    return this.f$0.lambda$new$0(view, motionEvent);
                }
            });
            int nav = navigationBar(context);
            this.backdrop = new ImageView(context);
            this.backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
            addView(this.backdrop, new FrameLayout.LayoutParams(-1, -1));
            this.backdropScrim = new View(context);
            this.backdropScrim.setBackgroundColor(1711276032);
            addView(this.backdropScrim, new FrameLayout.LayoutParams(-1, -1));
            this.liveBackdrop = new LiveVideoBackdropView(context);
            this.liveBackdrop.setOpaqueFallback(false);
            this.liveBackdrop.setFrameIntervalMs(160L);
            this.liveBackdrop.setCaptureEnabled(false);
            addView(this.liveBackdrop, new FrameLayout.LayoutParams(-1, -1));
            this.cover = new ImageView(context);
            this.cover.setScaleType(ImageView.ScaleType.FIT_CENTER);
            addView(this.cover, new FrameLayout.LayoutParams(-1, -1));
            this.liveBackdrop.setOnFrameReady(new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                    ImmersivePageView.this.backdrop.setVisibility(8);
                    ImmersivePageView.this.backdropScrim.setVisibility(8);
                    ImmersivePageView.this.cover.setVisibility(8);
                }
            });
            this.mediaHost = new FrameLayout(context);
            addView(this.mediaHost, new FrameLayout.LayoutParams(-1, -1));
            View topShade = new View(context);
            topShade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{1711276032, 0}));
            addView(topShade, new FrameLayout.LayoutParams(-1, NativeTheme.dp(context, 160.0f)));
            View bottomShade = new View(context);
            Drawable shade = new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{-654311424, 0});
            bottomShade.setBackground(shade);
            FrameLayout.LayoutParams shadeParams = new FrameLayout.LayoutParams(-1, NativeTheme.dp(context, 360.0f));
            shadeParams.gravity = 80;
            addView(bottomShade, shadeParams);
            this.loading = new LoadingStatusView(context);
            FrameLayout.LayoutParams loadingParams = new FrameLayout.LayoutParams(-2, -2);
            loadingParams.gravity = 17;
            addView(this.loading, loadingParams);
            this.title = new TextView(context);
            this.title.setTextColor(-1);
            this.title.setTextSize(2, 16.0f);
            this.title.setTypeface(NativeTheme.boldTypeface());
            this.title.setMaxLines(2);
            this.title.setEllipsize(TextUtils.TruncateAt.END);
            NativeTheme.applyIosLineHeight(this.title, 19.0f);
            this.title.setShadowLayer(NativeTheme.dp(context, 6.0f), 0.0f, 1.0f, -1291845632);
            FrameLayout.LayoutParams titleParams = new FrameLayout.LayoutParams(-1, -2);
            titleParams.gravity = 80;
            titleParams.leftMargin = NativeTheme.dp(context, 16.0f);
            titleParams.rightMargin = NativeTheme.dp(context, RAIL_WIDTH_DP + RAIL_TITLE_GAP_DP);
            titleParams.bottomMargin = NativeTheme.dp(context, 146.0f) + nav;
            addView(this.title, titleParams);
            this.playCount = new TextView(context);
            this.playCount.setTextColor(-419430401);
            this.playCount.setTextSize(2, 11.0f);
            this.playCount.setTypeface(NativeTheme.bodyTypeface());
            this.playCount.setShadowLayer(NativeTheme.dp(context, 4.0f), 0.0f, 1.0f, -1291845632);
            FrameLayout.LayoutParams metaParams = new FrameLayout.LayoutParams(-2, -2);
            metaParams.gravity = 80;
            metaParams.leftMargin = NativeTheme.dp(context, 16.0f);
            metaParams.bottomMargin = NativeTheme.dp(context, 122.0f) + nav;
            addView(this.playCount, metaParams);
            this.owner = new TextView(context);
            this.owner.setTextColor(-1);
            this.owner.setTextSize(2, 11.0f);
            this.owner.setTypeface(NativeTheme.bodyTypeface());
            this.owner.setGravity(GravityCompat.START);
            this.owner.setSingleLine(true);
            this.owner.setEllipsize(TextUtils.TruncateAt.END);
            this.owner.setShadowLayer(NativeTheme.dp(context, 4.0f), 0.0f, 1.0f, -1291845632);
            FrameLayout.LayoutParams ownerPageParams = new FrameLayout.LayoutParams(-1, -2);
            ownerPageParams.gravity = 80;
            ownerPageParams.leftMargin = NativeTheme.dp(context, 16.0f);
            ownerPageParams.rightMargin = NativeTheme.dp(context, 94.0f);
            ownerPageParams.bottomMargin = NativeTheme.dp(context, 146.0f) + nav;
            addView(this.owner, ownerPageParams);
            this.rail = new LinearLayout(context);
            this.rail.setOrientation(1);
            this.rail.setGravity(1);
            FrameLayout.LayoutParams railParams = new FrameLayout.LayoutParams(NativeTheme.dp(context, RAIL_WIDTH_DP), -1);
            railParams.gravity = 8388661;
            railParams.rightMargin = 0;
            addView(this.rail, railParams);
            this.title.bringToFront();
            this.playCount.bringToFront();
            this.owner.bringToFront();
            this.rail.bringToFront();
            NativeTheme.blockSystemBackGesture(this.rail);
            this.avatarBox = new FrameLayout(context);
            this.rail.addView(this.avatarBox, new LinearLayout.LayoutParams(NativeTheme.dp(context, 50.0f), NativeTheme.dp(context, 50.0f)));
            this.avatar = new ImageView(context);
            this.avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
            this.avatar.setClipToOutline(true);
            this.avatar.setBackground(NativeTheme.rounded(DefaultTimeBar.DEFAULT_UNPLAYED_COLOR, NativeTheme.dp(context, 23.0f)));
            this.avatarBox.addView(this.avatar, new FrameLayout.LayoutParams(NativeTheme.dp(context, 46.0f), NativeTheme.dp(context, 46.0f), 17));
            View avatarRing = new View(context);
            GradientDrawable ringBg = new GradientDrawable();
            ringBg.setShape(1);
            ringBg.setColor(0);
            ringBg.setStroke(Math.max(1, Math.round(NativeTheme.dp(context, 1.5f))), -419430401);
            avatarRing.setBackground(ringBg);
            avatarRing.setClickable(false);
            this.avatarBox.addView(avatarRing, new FrameLayout.LayoutParams(NativeTheme.dp(context, 50.0f), NativeTheme.dp(context, 50.0f)));
            this.railOwner = new TextView(context);
            this.railOwner.setTextColor(-1);
            this.railOwner.setTextSize(2, 9.5f);
            this.railOwner.setTypeface(NativeTheme.boldTypeface());
            this.railOwner.setGravity(17);
            this.railOwner.setSingleLine(true);
            this.railOwner.setEllipsize(TextUtils.TruncateAt.END);
            this.railOwner.setShadowLayer(NativeTheme.dp(context, 4.0f), 0.0f, 1.0f, -1291845632);
            this.railOwner.setVisibility(8);
            this.rail.addView(this.railOwner, new LinearLayout.LayoutParams(NativeTheme.dp(context, RAIL_WIDTH_DP), -2));
            this.likeIcon = actionIcon(R.drawable.ic_thumb_up, RAIL_ICON);
            this.coinIcon = new CoinStateView(context);
            this.coinIcon.setIconSizeDp(22.0f);
            this.coinIcon.setNeutralColor(RAIL_ICON);
            this.favoriteIcon = actionIcon(R.drawable.ic_star, RAIL_ICON);
            this.likeValue = actionValue();
            this.coinValue = actionValue();
            this.favoriteValue = actionValue();
            LinearLayout likeGroup = actionGroup(this.likeIcon, this.likeValue, 30);
            LinearLayout coinGroup = actionGroup(this.coinIcon, this.coinValue, 30);
            LinearLayout favGroup = actionGroup(this.favoriteIcon, this.favoriteValue, 30);
            this.likeGroup = likeGroup;
            this.coinGroup = coinGroup;
            this.favoriteGroup = favGroup;
            likeGroup.setOnClickListener(new View.OnClickListener() {
        final ImmersivePageView f$0 = ImmersivePageView.this; // from class: com.biibiagent.app.ImmersiveFeedView$ImmersivePageView$$ExternalSyntheticLambda15
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    this.f$0.lambda$new$1(view);
                }
            });
            coinGroup.setOnClickListener(new View.OnClickListener() {
        final ImmersivePageView f$0 = ImmersivePageView.this; // from class: com.biibiagent.app.ImmersiveFeedView$ImmersivePageView$$ExternalSyntheticLambda16
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    this.f$0.lambda$new$2(view);
                }
            });
            favGroup.setOnClickListener(new View.OnClickListener() {
        final ImmersivePageView f$0 = ImmersivePageView.this; // from class: com.biibiagent.app.ImmersiveFeedView$ImmersivePageView$$ExternalSyntheticLambda1
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    this.f$0.lambda$new$3(view);
                }
            });
            this.rail.addView(likeGroup, statParams());
            this.rail.addView(coinGroup, statParams());
            this.rail.addView(favGroup, statParams());
            this.shareIcon = actionIcon(R.drawable.ic_share, RAIL_ICON);
            this.shareLabel = actionValue();
            this.shareLabel.setText("分享");
            this.shareGroup = actionGroup(this.shareIcon, this.shareLabel, 30);
            this.shareGroup.setOnClickListener(new View.OnClickListener() {
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    ImmersivePageView.this.shareCurrent();
                }
            });
            this.rail.addView(this.shareGroup, statParams());
            ImageView commentIcon = actionIcon(R.drawable.ic_player_comment, RAIL_ICON);
            this.commentValue = actionValue();
            this.commentValue.setText("评论");
            this.commentGroup = actionGroup(commentIcon, this.commentValue, 30);
            this.commentGroup.setContentDescription("评论");
            this.commentGroup.setOnClickListener(new View.OnClickListener() {
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    if (ImmersivePageView.this.onComments != null) {
                        ImmersivePageView.this.onComments.run();
                    }
                }
            });
            this.rail.addView(this.commentGroup, statParams());
            this.pauseGlyph = new FrostedGlyphView(context);
            this.pauseGlyph.setFrameSource(this.liveBackdrop);
            this.pauseGlyph.setVisibility(8);
            FrameLayout.LayoutParams glyphParams = new FrameLayout.LayoutParams(NativeTheme.dp(context, 78.0f), NativeTheme.dp(context, 78.0f));
            glyphParams.gravity = 17;
            addView(this.pauseGlyph, glyphParams);
            this.speedHint = new TextView(context);
            this.speedHint.setText("2x");
            this.speedHint.setTextColor(-1);
            this.speedHint.setTextSize(2, 24.0f);
            this.speedHint.setTypeface(NativeTheme.numberTypeface());
            this.speedHint.setGravity(17);
            this.speedHint.setPadding(NativeTheme.dp(context, 18.0f), NativeTheme.dp(context, 7.0f), NativeTheme.dp(context, 18.0f), NativeTheme.dp(context, 7.0f));
            this.speedHint.setBackground(NativeTheme.rounded(-1157627904, NativeTheme.dp(context, 12.0f)));
            this.speedHint.setAlpha(0.0f);
            this.speedHint.setVisibility(8);
            FrameLayout.LayoutParams speedParams = new FrameLayout.LayoutParams(-2, -2);
            speedParams.gravity = 49;
            speedParams.topMargin = statusBar(context) + NativeTheme.dp(context, 54.0f);
            addView(this.speedHint, speedParams);
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ boolean lambda$new$0(View v, MotionEvent event) {
        final ImmersivePageView f$0 = ImmersivePageView.this;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                this.longPressConsumed = false;
            }
            this.pageGestureDetector.onTouchEvent(event);
            if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) && this.onSpeedEnd != null) {
                this.onSpeedEnd.run();
            }
            return true;
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$new$1(View v) {
        final ImmersivePageView f$0 = ImmersivePageView.this;
            toggleLike();
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$new$2(View v) {
        final ImmersivePageView f$0 = ImmersivePageView.this;
            addCoin();
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$new$3(View v) {
        final ImmersivePageView f$0 = ImmersivePageView.this;
            toggleFavorite();
        }

        private ImageView actionIcon(int resource, int tint) {
            ImageView icon = new OutlinedIconView(getContext());
            icon.setImageResource(resource);
            icon.setColorFilter(tint);
            icon.setLayoutParams(new LinearLayout.LayoutParams(NativeTheme.dp(getContext(), 30.0f), NativeTheme.dp(getContext(), 30.0f)));
            return icon;
        }

        private TextView actionValue() {
            TextView value = new TextView(getContext());
            value.setTextColor(-1);
            value.setTextSize(2, 11.0f);
            value.setTypeface(NativeTheme.numberTypeface());
            value.setGravity(17);
            value.setSingleLine(true);
            value.setEllipsize(TextUtils.TruncateAt.END);
            value.setMaxWidth(NativeTheme.dp(getContext(), 60.0f));
            value.setIncludeFontPadding(false);
            value.setShadowLayer(NativeTheme.dp(getContext(), 5.0f), 0.0f, 0.0f, -872415232);
            return value;
        }

        private LinearLayout actionGroup(View icon, TextView value, int side) {
            LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(1);
            row.setGravity(1);
            row.setClickable(true);
            row.addView(icon, new LinearLayout.LayoutParams(NativeTheme.dp(getContext(), side), NativeTheme.dp(getContext(), side)));
            row.addView(value, new LinearLayout.LayoutParams(-2, -2));
            return row;
        }

        private static int navigationBar(Context context) {
            int id = context.getResources().getIdentifier("navigation_bar_height", "dimen", "android");
            if (id > 0) {
                return context.getResources().getDimensionPixelSize(id);
            }
            return 0;
        }

        private static int statusBar(Context context) {
            int id = context.getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (id > 0) {
                return context.getResources().getDimensionPixelSize(id);
            }
            return NativeTheme.dp(context, 24.0f);
        }

        @Override // android.view.View
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            this.rail.post(new ImmersiveFeedView$ImmersivePageView$$ExternalSyntheticLambda13(this));
        }

        /* JADX INFO: Access modifiers changed from: private */
        public void positionRail() {
            int height = getHeight();
            if (height <= 0) {
                return;
            }
            int titleTop = this.title.getTop();
            int titleHeight = this.title.getHeight();
            if (titleHeight <= 0) {
                int titleHeight2 = Math.max(NativeTheme.dp(getContext(), 24.0f), this.title.getMeasuredHeight());
                titleTop = ((height - navigationBar(getContext())) - NativeTheme.dp(getContext(), 146.0f)) - titleHeight2;
            }
            int avatarHeight = Math.max(NativeTheme.dp(getContext(), 50.0f), this.avatarBox.getHeight());
            int nameHeight = this.railOwner.getVisibility() == 0 ? Math.max(NativeTheme.dp(getContext(), 12.0f), this.railOwner.getHeight()) : 0;
            int nameGap = nameHeight > 0 ? NativeTheme.dp(getContext(), 3.0f) : 0;
            int likeHeight = Math.max(NativeTheme.dp(getContext(), 42.0f), this.likeGroup.getHeight());
            int coinHeight = Math.max(NativeTheme.dp(getContext(), 38.0f), this.coinGroup.getHeight());
            int favoriteHeight = Math.max(NativeTheme.dp(getContext(), 42.0f), this.favoriteGroup.getHeight());
            int commentHeight = Math.max(NativeTheme.dp(getContext(), 40.0f), this.commentGroup.getHeight());
            int shareHeight = Math.max(NativeTheme.dp(getContext(), 38.0f), this.shareGroup.getHeight());
            int iconTotal = likeHeight + coinHeight + favoriteHeight + commentHeight + shareHeight;
            int blockHeight = avatarHeight + nameGap + nameHeight;
            int gap = NativeTheme.dp(getContext(), 14.0f);
            boolean landscape = getWidth() > height;
            boolean railVisChanged = false;
            if (landscape) {
                railVisChanged = this.avatarBox.getVisibility() != GONE || this.railOwner.getVisibility() != GONE;
                this.avatarBox.setVisibility(GONE);
                this.railOwner.setVisibility(GONE);
                int minTopL = NativeTheme.dp(getContext(), 12.0f);
                int maxBottomL = height - NativeTheme.dp(getContext(), 140.0f);
                int gapL = Math.max(NativeTheme.dp(getContext(), 2.0f),
                    Math.min(gap, Math.max(0, (maxBottomL - minTopL - iconTotal) / 4)));
                int total = iconTotal + (gapL * 4);
                int y = Math.min(minTopL, Math.max(minTopL, maxBottomL - total));
                placeTop(this.likeGroup, y);
                y += likeHeight + gapL;
                placeTop(this.coinGroup, y);
                y += coinHeight + gapL;
                placeTop(this.favoriteGroup, y);
                y += favoriteHeight + gapL;
                placeTop(this.commentGroup, y);
                y += commentHeight + gapL;
                placeTop(this.shareGroup, y);
            } else {
                boolean ownerVisible = this.railOwner.getText() != null && this.railOwner.getText().length() > 0;
                railVisChanged = this.avatarBox.getVisibility() != VISIBLE
                    || this.railOwner.getVisibility() != (ownerVisible ? VISIBLE : GONE);
                this.avatarBox.setVisibility(VISIBLE);
                this.railOwner.setVisibility(ownerVisible ? VISIBLE : GONE);
                int iconStep = likeHeight + gap;
                int shareBottom = titleTop - NativeTheme.dp(getContext(), 12.0f) + iconStep;
                int columnTop = shareBottom - (blockHeight + iconTotal + (gap * 5));
                int minTop = statusBar(getContext()) + NativeTheme.dp(getContext(), 20.0f);
                if (columnTop < minTop) {
                    columnTop = minTop;
                    gap = Math.max(NativeTheme.dp(getContext(), 6.0f), (shareBottom - columnTop - blockHeight - iconTotal) / 5);
                }
                int y = columnTop;
                placeTop(this.avatarBox, y);
                y += avatarHeight + nameGap;
                if (nameHeight > 0) {
                    placeTop(this.railOwner, y);
                    y += nameHeight;
                }
                y += gap;
                placeTop(this.likeGroup, y);
                y += likeHeight + gap;
                placeTop(this.coinGroup, y);
                y += coinHeight + gap;
                placeTop(this.favoriteGroup, y);
                y += favoriteHeight + gap;
                placeTop(this.commentGroup, y);
                placeTop(this.shareGroup, shareBottom - shareHeight);
            }
            FrameLayout.LayoutParams ownerParams = (FrameLayout.LayoutParams) this.owner.getLayoutParams();
            int ownerBottom = (height - titleTop) + NativeTheme.dp(getContext(), 4.0f);
            if (ownerParams.bottomMargin != ownerBottom) {
                ownerParams.bottomMargin = ownerBottom;
                this.owner.setLayoutParams(ownerParams);
            }
            if (railVisChanged) {
                this.rail.post(new Runnable() {
                    @Override
                    public void run() {
                        ImmersivePageView.this.positionRail();
                    }
                });
            }
        }

        private void placeTop(View child, int top) {
            child.setTranslationY(top - child.getTop());
        }

        FrameLayout mediaHost() {
            return this.mediaHost;
        }

        ImageView avatarView() {
            return this.avatar;
        }

        TextView railOwnerView() {
            return this.railOwner;
        }

        void setPageTapActions(Runnable open, Runnable toggle) {
            this.onPageTap = open;
            this.onPageDoubleTap = toggle;
        }

        void setCommentAction(Runnable value) {
            this.onComments = value;
        }

        void setSpeedActions(Runnable start, Runnable end) {
            this.onSpeedStart = start;
            this.onSpeedEnd = end;
        }

        void showSpeedHint(boolean visible) {
            this.speedHint.animate().cancel();
            if (visible) {
                this.speedHint.setVisibility(0);
                this.speedHint.setAlpha(0.0f);
                this.speedHint.bringToFront();
                this.speedHint.animate().alpha(1.0f).setDuration(100L).start();
            } else {
                this.speedHint.animate().alpha(0.0f).setDuration(140L).withEndAction(new Runnable() {
                    @Override // java.lang.Runnable
                    public final void run() {
                        ImmersivePageView.this.speedHint.setVisibility(8);
                    }
                }).start();
            }
        }

        private void shareCurrent() {
            VideoItem item = this.currentItem;
            if (item == null) {
                return;
            }
            ActionMotion.share(this.shareIcon);
            String bvid = item.bvid == null ? "" : item.bvid;
            long aid = item.aid;
            String title = item.title == null ? "" : item.title;
            String link = bvid.isEmpty()
                    ? (aid > 0 ? "https://www.bilibili.com/video/av" + aid : "")
                    : "https://www.bilibili.com/video/" + bvid;
            String fallback = title.isEmpty() ? link : (link.isEmpty() ? "《" + title + "》" : "《" + title + "》 " + link);
            String cached = this.api.cachedShareContent(aid, title);
            String text = (cached == null || cached.trim().isEmpty()) ? fallback : cached.trim();
            ShareLink.noteOwnShareCopy(text);
            ShareLink.copyShareText(getContext(), "video", text);
            if (this.shareLabel != null) {
                this.shareLabel.setText("已复制");
                this.main.removeCallbacks(this.shareResetRunnable);
                this.main.postDelayed(this.shareResetRunnable, 1200L);
            }
            if (cached == null || cached.trim().isEmpty()) {
                this.api.prefetchShareContent(aid, title);
            }
            performHapticFeedback(4);
        }

        void attachPlayer(View view) {
            view.setAlpha(0.0f);
            view.setVisibility(0);
        }

        void setLiveVideoSource(View view) {
            if (this.liveBackdrop == null) {
                return;
            }
            if (view == null) {
                this.liveBackdrop.setSourceView(null);
                this.cover.setVisibility(0);
                this.backdrop.setVisibility(0);
                this.backdropScrim.setVisibility(0);
                return;
            }
            this.liveBackdrop.setSourceView(view);
            this.liveBackdrop.setCaptureEnabled(true);
            this.liveBackdrop.restartCapture();
            if (this.liveBackdrop.frame() != null) {
                this.cover.setVisibility(8);
                this.backdrop.setVisibility(8);
                this.backdropScrim.setVisibility(8);
            }
        }

        void showLoading() {
            this.loading.showStep(LoadingStatusView.STEP_RESOLVE);
        }

        void showBuffering() {
            this.loading.show();
        }

        void bindLoading(VideoEngine engine) {
            this.loading.bind(engine);
        }

        void recycleForPool() {
            if (this.liveBackdrop != null) {
                this.liveBackdrop.setCaptureEnabled(false);
                this.liveBackdrop.setSourceView(null);
                this.liveBackdrop.clearFrame();
            }
            if (this.cover != null) {
                Glide.with(getContext()).clear(this.cover);
                this.cover.setImageDrawable(null);
            }
            if (this.backdrop != null) {
                Glide.with(getContext()).clear(this.backdrop);
                this.backdrop.setImageDrawable(null);
            }
            if (this.avatar != null) {
                Glide.with(getContext()).clear(this.avatar);
                this.avatar.setImageDrawable(null);
            }
            if (this.loading != null) {
                this.loading.bind(null);
                this.loading.hide();
            }
            this.main.removeCallbacks(this.shareResetRunnable);
            this.currentItem = null;
        }

        void hideLoading() {
            this.loading.hide();
        }

        void setPaused(boolean paused) {
            if (this.pauseGlyph != null) {
                this.pauseGlyph.setPlaying(false);
                this.pauseGlyph.setVisibility(paused ? 0 : 8);
            }
        }

        void bind(VideoItem item) {
            boolean changed = this.currentItem == null || !this.currentItem.bvid.equals(item.bvid);
            if (changed) {
                this.loading.hide();
                this.loading.bind(null);
                this.currentItem = item;
                this.actionAid = item.aid;
                this.liked = false;
                this.faved = false;
                this.userCoins = 0;
                this.likeCount = item.like;
                this.coinCount = item.coin;
                this.favoriteCount = item.favorite;
                this.commentCount = item.reply;
                this.actionStateLoaded = false;
                this.actionStateLoading = false;
                this.actionRevision++;
                this.likeRequesting = false;
                this.coinRequesting = false;
                this.favoriteFolders.clear();
            } else if (!this.actionStateLoaded) {
                this.likeCount = item.like;
                this.coinCount = item.coin;
                this.favoriteCount = item.favorite;
                this.commentCount = item.reply;
            }
            this.title.setText(item.title);
            String count = (item.playText == null || item.playText.isEmpty()) ? NativeTheme.count(item.play) : item.playText;
            this.playCount.setText(count + " 播放");
            this.owner.setText(item.owner);
            this.owner.setVisibility((item.owner == null || item.owner.isEmpty()) ? 4 : 0);
            this.railOwner.setText(item.owner);
            this.railOwner.setVisibility((item.owner == null || item.owner.isEmpty()) ? 8 : 0);
            if (changed) {
                this.cover.setImageDrawable(null);
                this.backdrop.setImageDrawable(null);
                this.liveBackdrop.clearFrame();
                this.cover.setVisibility(0);
                this.backdrop.setVisibility(0);
                this.backdropScrim.setVisibility(0);
                if (!item.pic.isEmpty()) {
                    Glide.with(this).load(item.pic).fitCenter().into(this.cover);
                    int bw = 72;
                    int bh = Math.max(32, Math.min(220,
                        Math.round(bw * (float) getResources().getDisplayMetrics().heightPixels
                            / Math.max(1, getResources().getDisplayMetrics().widthPixels))));
                    Glide.with(this).load(item.pic).override(bw, bh)
                        .transform(BlurredBackdropTransform.INSTANCE).into(this.backdrop);
                }
                if (item.ownerFace.isEmpty()) {
                    Glide.with(this).clear(this.avatar);
                    this.avatar.setImageDrawable(null);
                } else {
                    Glide.with(this).load(item.ownerFace).transform(new CircleCrop()).into(this.avatar);
                }
            }
            this.main.removeCallbacks(this.shareResetRunnable);
            if (this.shareLabel != null) {
                this.shareLabel.setText("分享");
            }
            updateActionUI();
            this.rail.post(new ImmersiveFeedView$ImmersivePageView$$ExternalSyntheticLambda13(this));
        }

        void prepareActions() {
            if (this.currentItem == null || this.actionStateLoaded || this.actionStateLoading || this.currentItem.bvid == null || this.currentItem.bvid.isEmpty()) {
                return;
            }
            this.actionStateLoading = true;
            final String bvid = this.currentItem.bvid;
            final int revision = this.actionRevision;
            new Thread(new Runnable() {
        final ImmersivePageView f$0 = ImmersivePageView.this; // from class: com.biibiagent.app.ImmersiveFeedView$ImmersivePageView$$ExternalSyntheticLambda5
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$prepareActions$5(bvid, revision);
                }
            }, "immersive-actions").start();
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$prepareActions$5(final String bvid, final int revision) {
            final JSONObject info = this.extras.videoInfo(bvid);
            this.main.post(new Runnable() {
        final ImmersivePageView f$0 = ImmersivePageView.this; // from class: com.biibiagent.app.ImmersiveFeedView$ImmersivePageView$$ExternalSyntheticLambda2
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$prepareActions$4(bvid, revision, info);
                }
            });
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$prepareActions$4(String bvid, int revision, JSONObject info) {
            boolean z;
            JSONObject stat;
            this.actionStateLoading = false;
            if (this.currentItem != null && bvid.equals(this.currentItem.bvid)) {
                if (revision != this.actionRevision || info == null || !info.optBoolean("ok", false)) {
                    return;
                }
                long aid = info.optLong("aid", 0L);
                if (aid > 0) {
                    this.actionAid = aid;
                }
                JSONObject stat2 = info.optJSONObject("stat");
                if (stat2 != null) {
                    this.likeCount = stat2.optLong("like", this.likeCount);
                    this.coinCount = stat2.optLong("coin", this.coinCount);
                    this.favoriteCount = stat2.optLong("favorite", this.favoriteCount);
                    this.commentCount = stat2.optLong("reply", this.commentCount);
                }
                this.liked = info.optBoolean("liked", false);
                this.faved = info.optBoolean("faved", false);
                this.userCoins = Math.max(0, Math.min(2, info.optInt("coined", 0)));
                this.favoriteFolders.clear();
                JSONArray rows = info.optJSONArray("favoriteFolders");
                if (rows != null) {
                    int i = 0;
                    while (i < rows.length()) {
                        JSONObject row = rows.optJSONObject(i);
                        if (row == null) {
                            stat = stat2;
                        } else {
                            FavoriteFolder folder = new FavoriteFolder();
                            stat = stat2;
                            folder.id = row.optLong("id", 0L);
                            folder.title = row.optString("title", "收藏夹");
                            folder.count = row.optInt("count", 0);
                            folder.faved = row.optBoolean("faved", false);
                            if (folder.id > 0) {
                                this.favoriteFolders.add(folder);
                            }
                        }
                        i++;
                        stat2 = stat;
                    }
                    Iterator<FavoriteFolder> it = this.favoriteFolders.iterator();
                    while (it.hasNext()) {
                        if (it.next().faved) {
                            this.faved = true;
                        }
                    }
                    z = true;
                } else {
                    z = true;
                }
                this.actionStateLoaded = z;
                updateActionUI();
            }
        }

        private void updateActionUI() {
            updateActionUI(false);
        }

        private void updateActionUI(boolean animatedCoin) {
            this.likeIcon.setImageResource(this.liked ? R.drawable.ic_thumb_up_filled : R.drawable.ic_thumb_up);
            this.likeIcon.setColorFilter(this.liked ? ActionMotion.LIKE_PINK : RAIL_ICON);
            this.coinIcon.setCoins(this.userCoins, animatedCoin);
            this.favoriteIcon.setImageResource(this.faved ? R.drawable.ic_star_filled : R.drawable.ic_star);
            this.favoriteIcon.setColorFilter(this.faved ? ActionMotion.ACTIVE_GOLD : RAIL_ICON);
            if (this.shareIcon != null) {
                this.shareIcon.setColorFilter(RAIL_ICON);
            }
            this.likeValue.setText(this.actionStateLoaded ? NativeTheme.count(this.likeCount) : "点赞");
            this.coinValue.setText(this.actionStateLoaded ? NativeTheme.count(this.coinCount) : "投币");
            this.favoriteValue.setText(this.actionStateLoaded ? NativeTheme.count(this.favoriteCount) : "收藏");
            if (this.commentValue != null) {
                this.commentValue.setText(this.actionStateLoaded ? NativeTheme.count(this.commentCount) : "评论");
            }
        }

        private void toggleLike() {
            if (this.likeRequesting || this.actionAid <= 0 || this.currentItem == null) {
                return;
            }
            final boolean next = !this.liked;
            final long aid = this.actionAid;
            final String bvid = this.currentItem.bvid;
            this.likeRequesting = true;
            new Thread(new Runnable() {
        final ImmersivePageView f$0 = ImmersivePageView.this; // from class: com.biibiagent.app.ImmersiveFeedView$ImmersivePageView$$ExternalSyntheticLambda7
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$toggleLike$7(aid, next, bvid);
                }
            }, "immersive-like").start();
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$toggleLike$7(long aid, final boolean next, final String bvid) {
            final JSONObject value = this.extras.like(aid, next);
            this.main.post(new Runnable() {
        final ImmersivePageView f$0 = ImmersivePageView.this; // from class: com.biibiagent.app.ImmersiveFeedView$ImmersivePageView$$ExternalSyntheticLambda10
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$toggleLike$6(bvid, value, next);
                }
            });
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$toggleLike$6(String bvid, JSONObject value, boolean next) {
            this.likeRequesting = false;
            if (this.currentItem != null && bvid.equals(this.currentItem.bvid) && value != null && value.optBoolean("ok", false)) {
                this.liked = next;
                this.likeCount = Math.max(0L, this.likeCount + ((long) (next ? 1 : -1)));
                this.actionRevision++;
                updateActionUI();
                animateLike(next);
                Haptics.tap(this);
            }
        }

        private void addCoin() {
            if (this.coinRequesting || this.actionAid <= 0 || this.currentItem == null) {
                return;
            }
            if (this.userCoins >= 2) {
                Haptics.warning(this);
                Toast.makeText(getContext(), "最多投 2 个币", 0).show();
                shake(this.coinIcon);
            } else {
                final long aid = this.actionAid;
                final String bvid = this.currentItem.bvid;
                this.coinRequesting = true;
                new Thread(new Runnable() {
        final ImmersivePageView f$0 = ImmersivePageView.this; // from class: com.biibiagent.app.ImmersiveFeedView$ImmersivePageView$$ExternalSyntheticLambda4
                    @Override // java.lang.Runnable
                    public final void run() {
                        this.f$0.lambda$addCoin$9(aid, bvid);
                    }
                }, "immersive-coin").start();
            }
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$addCoin$9(long aid, final String bvid) {
            final JSONObject value = this.extras.coin(aid, 1, false);
            this.main.post(new Runnable() {
        final ImmersivePageView f$0 = ImmersivePageView.this; // from class: com.biibiagent.app.ImmersiveFeedView$ImmersivePageView$$ExternalSyntheticLambda9
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$addCoin$8(bvid, value);
                }
            });
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$addCoin$8(String bvid, JSONObject value) {
            this.coinRequesting = false;
            if (this.currentItem == null || !bvid.equals(this.currentItem.bvid)) {
                return;
            }
            if (value == null || !value.optBoolean("ok", false)) {
                Toast.makeText(getContext(), value != null ? value.optString("error", "投币失败") : "投币失败", 0).show();
                return;
            }
            this.userCoins = Math.min(2, this.userCoins + 1);
            this.coinCount++;
            this.actionRevision++;
            updateActionUI(true);
            playCoinAnimation();
            Haptics.medium(this);
        }

        private void toggleFavorite() {
            if (this.actionAid <= 0) {
                return;
            }
            if (this.favoriteDrawer == null || !this.favoriteDrawer.isShowing()) {
                Haptics.tap(this);
                this.favoriteDrawer = new FavoriteFolderDrawer(getContext(), this, this.favoriteFolders);
                this.favoriteDrawer.show();
            }
        }

        private void animateLike(boolean on) {
            ActionMotion.like(this.likeIcon, this.likeValue);
        }

        private void playCoinAnimation() {
            ActionMotion.coin(this.coinValue);
        }

        private void shake(View view) {
            ObjectAnimator animator = ObjectAnimator.ofFloat(view, "translationX", 0.0f, -4.0f, 4.0f, -3.0f, 3.0f, 0.0f);
            animator.setDuration(250L);
            animator.start();
        }

        @Override // com.biibiagent.app.FavoriteFolderDrawer.Host
        public void loadFolders(final FavoriteFolderDrawer.LoadCallback done) {
            if (this.actionAid <= 0) {
                done.done(null, "视频信息未加载");
            } else {
                new Thread(new Runnable() {
        final ImmersivePageView f$0 = ImmersivePageView.this; // from class: com.biibiagent.app.ImmersiveFeedView$ImmersivePageView$$ExternalSyntheticLambda8
                    @Override // java.lang.Runnable
                    public final void run() {
                        this.f$0.lambda$loadFolders$11(done);
                    }
                }, "immersive-folders").start();
            }
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$loadFolders$11(final FavoriteFolderDrawer.LoadCallback done) {
            final JSONObject value = this.extras.favoriteFolders(this.actionAid);
            this.main.post(new Runnable() {
        final ImmersivePageView f$0 = ImmersivePageView.this; // from class: com.biibiagent.app.ImmersiveFeedView$ImmersivePageView$$ExternalSyntheticLambda3
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$loadFolders$10(value, done);
                }
            });
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$loadFolders$10(JSONObject value, FavoriteFolderDrawer.LoadCallback done) {
            if (value == null || !value.optBoolean("ok", false)) {
                done.done(null, value != null ? value.optString("error", "收藏夹加载失败") : "收藏夹加载失败");
                return;
            }
            List<FavoriteFolder> list = parseFolders(value.optJSONArray("folders"));
            boolean wasFaved = this.faved;
            this.favoriteFolders.clear();
            this.favoriteFolders.addAll(list);
            this.faved = anyFaved();
            if (this.faved != wasFaved) {
                this.favoriteCount = Math.max(0L, this.favoriteCount + ((long) (this.faved ? 1 : -1)));
            }
            updateActionUI();
            done.done(list, null);
        }

        @Override // com.biibiagent.app.FavoriteFolderDrawer.Host
        public void toggleFolder(final FavoriteFolder folder, final boolean on, final FavoriteFolderDrawer.ToggleCallback done) {
            if (this.actionAid <= 0 || folder == null || folder.id <= 0) {
                done.done(false);
            } else {
                new Thread(new Runnable() {
        final ImmersivePageView f$0 = ImmersivePageView.this; // from class: com.biibiagent.app.ImmersiveFeedView$ImmersivePageView$$ExternalSyntheticLambda12
                    @Override // java.lang.Runnable
                    public final void run() {
                        this.f$0.lambda$toggleFolder$13(folder, on, done);
                    }
                }, "immersive-favorite").start();
            }
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$toggleFolder$13(final FavoriteFolder folder, final boolean on, final FavoriteFolderDrawer.ToggleCallback done) {
            final JSONObject value = this.extras.favorite(this.actionAid, folder.id, on);
            this.main.post(new Runnable() {
        final ImmersivePageView f$0 = ImmersivePageView.this; // from class: com.biibiagent.app.ImmersiveFeedView$ImmersivePageView$$ExternalSyntheticLambda6
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$toggleFolder$12(value, folder, on, done);
                }
            });
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$toggleFolder$12(JSONObject value, FavoriteFolder folder, boolean on, FavoriteFolderDrawer.ToggleCallback done) {
            boolean ok = value != null && value.optBoolean("ok", false);
            if (ok) {
                int index = -1;
                for (int i = 0; i < this.favoriteFolders.size(); i++) {
                    if (this.favoriteFolders.get(i).id == folder.id) {
                        index = i;
                        break;
                    }
                }
                if (index >= 0) {
                    FavoriteFolder existing = this.favoriteFolders.get(index);
                    existing.faved = on;
                    existing.count = Math.max(0, existing.count + (on ? 1 : -1));
                } else if (on) {
                    FavoriteFolder created = new FavoriteFolder();
                    created.id = folder.id;
                    created.title = folder.title;
                    created.count = Math.max(1, folder.count);
                    created.faved = true;
                    this.favoriteFolders.add(created);
                }
                boolean wasFaved = this.faved;
                this.faved = anyFaved();
                if (this.faved != wasFaved) {
                    long j = this.favoriteCount;
                    int i2 = this.faved ? 1 : -1;
                    this.favoriteCount = Math.max(0L, j + ((long) i2));
                }
                if (getContext() instanceof MainActivity) {
                    ((MainActivity) getContext()).onFavoriteStateChanged(this.actionAid, folder.id, on);
                }
                this.actionRevision++;
                updateActionUI();
                animateFavorite();
            }
            done.done(ok);
        }

        @Override // com.biibiagent.app.FavoriteFolderDrawer.Host
        public void createFolder(final String name, final FavoriteFolderDrawer.CreateCallback done) {
            new Thread(new Runnable() {
        final ImmersivePageView f$0 = ImmersivePageView.this; // from class: com.biibiagent.app.ImmersiveFeedView$ImmersivePageView$$ExternalSyntheticLambda0
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$createFolder$15(name, done);
                }
            }, "immersive-folder-create").start();
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$createFolder$15(final String name, final FavoriteFolderDrawer.CreateCallback done) {
            final JSONObject value = this.extras.createFavoriteFolder(name);
            this.main.post(new Runnable() {
        final ImmersivePageView f$0 = ImmersivePageView.this; // from class: com.biibiagent.app.ImmersiveFeedView$ImmersivePageView$$ExternalSyntheticLambda11
                @Override // java.lang.Runnable
                public final void run() {
                    ImmersiveFeedView.ImmersivePageView.lambda$createFolder$14(value, done, name);
                }
            });
        }

        static /* synthetic */ void lambda$createFolder$14(JSONObject value, FavoriteFolderDrawer.CreateCallback done, String name) {
            if (value == null || !value.optBoolean("ok", false)) {
                done.done(null, value != null ? value.optString("error", "创建失败") : "创建失败");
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
            List<FavoriteFolder> result = new ArrayList<>();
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

        private void animateFavorite() {
            ActionMotion.favorite(this.favoriteIcon, this.favoriteValue, this.faved);
        }

        private LinearLayout.LayoutParams statParams() {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(NativeTheme.dp(getContext(), RAIL_WIDTH_DP), -2);
            params.topMargin = NativeTheme.dp(getContext(), 20.0f);
            return params;
        }
    }
}
