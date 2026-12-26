package com.biibiagent.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.media3.common.MimeTypes;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * One hidden, pre-rendered (state-B) ExoPlayer kept ready for the most likely
 * next card. It is muted, does not request audio focus and uses a tiny hidden
 * TextureView host. When the matching card is opened the VideoEngine is handed
 * straight to PlayerOverlay; otherwise the next target reuses the same engine.
 */
final class BackgroundPreparedPlayer {
    private static final String TAG = "BiiBiiAgentStart";

    private final Context context;
    private final FrameLayout root;
    private final BiliApi api;
    private final CookieStore cookies;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final FrameLayout host;
    private final ExecutorService resolver = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override // java.util.concurrent.ThreadFactory
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "biibiagent-bg-prepare");
            thread.setDaemon(true);
            return thread;
        }
    });

    private VideoEngine engine;
    private String targetKey = "";
    private int generation = 0;
    private int targetQn = 116;
    private long targetStartMs = 0;
    private JSONObject targetSource;
    private boolean firstFrameReady = false;
    private boolean released = false;

    BackgroundPreparedPlayer(FrameLayout root, BiliApi api, CookieStore cookies) {
        this.root = root;
        this.context = root.getContext();
        this.api = api;
        this.cookies = cookies;
        this.host = new FrameLayout(this.context);
        this.host.setClickable(false);
        this.host.setFocusable(false);
        this.host.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(16, 16);
        params.gravity = Gravity.TOP | Gravity.START;
        root.addView(this.host, 0, params);
    }

    void prepare(final VideoItem item, int qn) {
        if (this.released || item == null || item.bvid == null || item.bvid.isEmpty() || item.epId > 0) {
            return;
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            final VideoItem target = item;
            final int quality = qn;
            this.main.post(new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                    BackgroundPreparedPlayer.this.prepare(target, quality);
                }
            });
            return;
        }
        final int quality = NativeTheme.clampQuality(qn);
        final String key = item.bvid + ":" + quality;
        if (key.equals(this.targetKey)) {
            return;
        }
        stopMediaKeepEngine();
        this.generation++;
        final int token = this.generation;
        this.targetKey = key;
        this.targetQn = quality;
        this.targetStartMs = 0L;
        this.targetSource = null;
        this.firstFrameReady = false;

        JSONObject cached = this.api.cachedPlayQuality(item, quality);
        if (cached != null && cached.optBoolean("ok", false)
                && !cached.optString("url", cached.optString("remote", "")).isEmpty()) {
            startLoading(item, cached, quality, token);
            return;
        }
        this.resolver.execute(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                final JSONObject value = BackgroundPreparedPlayer.this.api.resolvePlayForPrefetch(item, quality);
                BackgroundPreparedPlayer.this.main.post(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        if (token != BackgroundPreparedPlayer.this.generation
                                || BackgroundPreparedPlayer.this.released) {
                            return;
                        }
                        if (value == null || value.optString("url", value.optString("remote", "")).isEmpty()) {
                            Log.w(TAG, "bg prepared playurl failed bvid=" + item.bvid);
                            BackgroundPreparedPlayer.this.targetKey = "";
                            return;
                        }
                        BackgroundPreparedPlayer.this.startLoading(item, value, quality, token);
                    }
                });
            }
        });
    }

    private void startLoading(VideoItem item, JSONObject value, int quality, int token) {
        if (token != this.generation || this.released) {
            return;
        }
        if (this.engine == null || this.engine.player().getPlayerError() != null) {
            releaseEngine();
            this.engine = new VideoEngine(this.context, this.cookies, true, true);
            this.engine.setActiveTrackEnabled(false);
            this.engine.setFitMode();
            View engineView = this.engine.view();
            engineView.setClickable(false);
            engineView.setFocusable(false);
            if (engineView.getParent() instanceof ViewGroup) {
                ((ViewGroup) engineView.getParent()).removeView(engineView);
            }
            this.host.removeAllViews();
            this.host.addView(engineView, new FrameLayout.LayoutParams(-1, -1));
        } else {
            this.host.removeAllViews();
            View engineView = this.engine.view();
            if (engineView.getParent() instanceof ViewGroup) {
                ((ViewGroup) engineView.getParent()).removeView(engineView);
            }
            this.host.addView(engineView, new FrameLayout.LayoutParams(-1, -1));
        }
        final VideoEngine current = this.engine;
        long resolvedCid = value.optLong("cid", item.cid);
        if (resolvedCid > 0L) {
            item.cid = resolvedCid;
        }
        final String url = value.optString("url", value.optString("remote", ""));
        final String backup = value.optString("backup", "");
        final String audio = value.optString(MimeTypes.BASE_TYPE_AUDIO, "");
        final String audioBackup = value.optString("audioBackup", "");
        if (url.isEmpty()) {
            return;
        }
        this.targetSource = value;
        this.targetStartMs = initialStart(this.context, item, resolvedCid);
        final long startedAt = SystemClock.elapsedRealtime();
        current.setListener(new VideoEngine.Listener() {
            @Override // com.biibiagent.app.VideoEngine.Listener
            public void onError(String message) {
                if (token == BackgroundPreparedPlayer.this.generation && current == BackgroundPreparedPlayer.this.engine) {
                    Log.w(TAG, "bg prepared error bvid=" + item.bvid + ": " + message);
                    BackgroundPreparedPlayer.this.targetKey = "";
                }
            }

            @Override // com.biibiagent.app.VideoEngine.Listener
            public void onFirstFrame() {
                if (token == BackgroundPreparedPlayer.this.generation && current == BackgroundPreparedPlayer.this.engine) {
                    BackgroundPreparedPlayer.this.firstFrameReady = true;
                    Log.i(TAG, "bg prepared first frame bvid=" + item.bvid
                            + " +" + (SystemClock.elapsedRealtime() - startedAt) + "ms");
                }
            }

            @Override // com.biibiagent.app.VideoEngine.Listener
            public void onProgress(long positionMs, long durationMs, boolean playing) {
            }

            @Override // com.biibiagent.app.VideoEngine.Listener
            public void onReady() {
                if (token == BackgroundPreparedPlayer.this.generation && current == BackgroundPreparedPlayer.this.engine) {
                    Log.i(TAG, "bg prepared ready bvid=" + item.bvid
                            + " +" + (SystemClock.elapsedRealtime() - startedAt) + "ms");
                }
            }
        });
        current.load(url, backup, audio, audioBackup, false, true, false, this.targetStartMs, value);
        current.primeFirstFrameForBackground();
    }

    ImmersiveFeedView.Handoff claim(VideoItem item, int qn) {
        if (this.released || this.engine == null || item == null || this.targetSource == null) {
            return null;
        }
        int quality = NativeTheme.clampQuality(qn);
        String key = item.bvid + ":" + quality;
        if (!key.equals(this.targetKey)) {
            return null;
        }
        if (this.engine.player().getPlayerError() != null) {
            clear();
            return null;
        }
        JSONObject source = this.targetSource;
        if (!source.optString(MimeTypes.BASE_TYPE_AUDIO, "").isEmpty()
                && (engine.currentAudioUrl() == null || engine.currentAudioUrl().isEmpty())) {
            Log.w(TAG, "bg prepared engine missing audio bvid=" + item.bvid);
            clear();
            return null;
        }
        VideoEngine handed = this.engine;
        this.engine = null;
        this.targetSource = null;
        this.targetKey = "";
        this.generation++;
        this.firstFrameReady = false;
        handed.setListener(null);
        View engineView = handed.view();
        if (engineView != null && engineView.getParent() instanceof ViewGroup) {
            ((ViewGroup) engineView.getParent()).removeView(engineView);
        }
        ImmersiveFeedView.Handoff handoff = new ImmersiveFeedView.Handoff();
        handoff.engine = handed;
        handoff.bvid = item.bvid;
        long resolvedCid = source.optLong("cid", item.cid);
        handoff.cid = resolvedCid > 0L ? resolvedCid : item.cid;
        long position = handed.player().getCurrentPosition();
        handoff.positionMs = position > 0L ? position : this.targetStartMs;
        long duration = source.optLong("durationMs", 0L);
        if (duration <= 0L) {
            duration = handed.player().getDuration();
        }
        handoff.durationMs = Math.max(0L, duration);
        int actualQuality = source.optInt("quality", this.targetQn);
        handoff.quality = actualQuality > 0 ? actualQuality : this.targetQn;
        handoff.qualityLabel = source.optString("qualityLabel", "");
        JSONArray qnRows = source.optJSONArray("availableQn");
        if (qnRows != null && qnRows.length() > 0) {
            int[] available = new int[qnRows.length()];
            for (int i = 0; i < available.length; i++) {
                available[i] = qnRows.optInt(i, 0);
            }
            handoff.availableQn = available;
        }
        Log.i(TAG, "bg prepared claimed bvid=" + item.bvid + " firstFrame=" + handed.hasRenderedFirstFrame());
        return handoff;
    }

    void clear() {
        this.generation++;
        this.targetKey = "";
        this.targetSource = null;
        this.targetStartMs = 0L;
        this.firstFrameReady = false;
        releaseEngine();
        this.host.removeAllViews();
    }

    void release() {
        this.released = true;
        clear();
        this.resolver.shutdownNow();
        if (this.host.getParent() instanceof ViewGroup) {
            ((ViewGroup) this.host.getParent()).removeView(this.host);
        }
    }

    private void releaseEngine() {
        if (this.engine != null) {
            this.engine.setListener(null);
            try {
                this.engine.release();
            } catch (Throwable ignored) {
            }
            this.engine = null;
        }
        this.host.removeAllViews();
    }

    private void stopMediaKeepEngine() {
        this.targetKey = "";
        this.targetSource = null;
        this.firstFrameReady = false;
        if (this.engine == null) {
            return;
        }
        this.engine.setListener(null);
        if (this.engine.player().getPlayerError() != null) {
            releaseEngine();
            return;
        }
        try {
            this.engine.stop();
        } catch (Throwable ignored) {
            releaseEngine();
        }
    }

    private static long initialStart(Context context, VideoItem item, long resolvedCid) {
        long cid = resolvedCid > 0L ? resolvedCid : item.cid;
        long seconds = Math.max(WatchStore.position(item.bvid, cid), Math.max(0, item.progressSec));
        if (seconds < 5L) {
            return 0L;
        }
        if (item.durationSec <= 0 || ((long) item.durationSec) - seconds > 3L) {
            return 1000L * seconds;
        }
        return 0L;
    }
}
