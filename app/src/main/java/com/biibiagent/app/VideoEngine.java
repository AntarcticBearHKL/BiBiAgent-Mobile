package com.biibiagent.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.dash.DashMediaSource;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.ui.PlayerView;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import okhttp3.OkHttpClient;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class VideoEngine {
    private static final Object WARM_LOCK = new Object();
    private static VideoEngine warmEngine;
    private static final List<WeakReference<VideoEngine>> LIVE = new ArrayList<>();
    private final Context context;
    private final CookieStore cookies;
    private JSONObject currentSource;
    private final OkHttpClient http;
    private Listener listener;
    private final ExoPlayer player;
    private final PlayerView playerView;
    private final boolean preview;
    private final int audioFxSession;
    private final Handler main = new Handler(Looper.getMainLooper());
    private String currentUrl = "";
    private String currentAudioUrl = "";
    private boolean released = false;
    private boolean activeTrack = true;
    private long pendingStartMs = 0;
    private boolean wantPlay = false;
    private int loadGeneration = 0;
    private volatile long prepareStartedAt = 0;
    private String localToken = "";
    private volatile boolean firstFrameSeen = false;
    private volatile float videoAspect = 0.0f;
    private boolean pauseOnFirstFrame = false;
    private final Runnable ticker = new Runnable() {
        final VideoEngine f$0 = VideoEngine.this; // from class: com.biibiagent.app.VideoEngine.1
        @Override // java.lang.Runnable
        public void run() {
            if (VideoEngine.this.released) {
                return;
            }
            if (VideoEngine.this.listener != null) {
                VideoEngine.this.listener.onProgress(Math.max(0L, VideoEngine.this.player.getCurrentPosition()), Math.max(0L, VideoEngine.this.player.getDuration()), VideoEngine.this.player.isPlaying());
            }
            VideoEngine.this.main.postDelayed(this, 250L);
        }
    };

    interface Listener {
        void onError(String str);

        void onFirstFrame();

        void onProgress(long j, long j2, boolean z);

        void onReady();

        default void onVideoSizeChanged(float aspect) {
        }

        default void onEnded() {
        }
    }

    static VideoEngine acquire(Context context, CookieStore cookies) {
        VideoEngine value;
        synchronized (WARM_LOCK) {
            value = warmEngine;
            warmEngine = null;
        }
        if (value != null && !value.released) {
            Log.i("BiiBiiAgentStart", "warm player acquired");
            value.player.stop();
            value.player.clearMediaItems();
            value.currentSource = null;
            value.currentUrl = "";
            value.currentAudioUrl = "";
            value.pendingStartMs = 0L;
            value.wantPlay = false;
            value.firstFrameSeen = false;
            value.videoAspect = 0.0f;
            value.activeTrack = true;
            value.pauseOnFirstFrame = false;
            value.releaseProxyTokens();
            return value;
        }
        return new VideoEngine(context, cookies, false);
    }

    static void warmOne(Context context, CookieStore cookies) {
        if (context == null || cookies == null || Looper.myLooper() != Looper.getMainLooper()) {
            return;
        }
        synchronized (WARM_LOCK) {
            if (warmEngine == null || warmEngine.released) {
                try {
                    warmEngine = new VideoEngine(context, cookies, false);
                    Log.i("BiiBiiAgentStart", "warm player ready");
                } catch (Throwable error) {
                    warmEngine = null;
                    Log.w("BiiBiiAgentStart", "warm player failed", error);
                }
            }
        }
    }

    VideoEngine(Context context, CookieStore cookies, final boolean preview) {
        this(context, cookies, preview, false);
    }

    VideoEngine(Context context, CookieStore cookies, final boolean preview, final boolean preloadOnly) {
        this.context = context.getApplicationContext();
        this.cookies = cookies;
        this.preview = preview;
        this.http = MediaProxy.get(this.context).client();
        int minBuffer = preview ? (preloadOnly ? 1500 : 3000) : 4000;
        int maxBuffer = preview ? (preloadOnly ? 4000 : 15000) : 30000;
        this.player = new ExoPlayer.Builder(context).setLoadControl(new DefaultLoadControl.Builder().setBufferDurationsMs(minBuffer, maxBuffer, preview ? 120 : 200, preview ? 200 : 400).setPrioritizeTimeOverSizeThresholds(true).build()).build();
        AudioFxController audioFx = AudioFxController.get(this.context);
        this.audioFxSession = audioFx.newSession(this.context);
        if (this.audioFxSession > 0) {
            try {
                this.player.setAudioSessionId(this.audioFxSession);
            } catch (Throwable th) {
            }
        }
        this.player.setHandleAudioBecomingNoisy(true);
        this.player.setVolume(preview ? 0.0f : 1.0f);
        registerLive();
        this.player.addListener(new Player.Listener() {
        final VideoEngine f$0 = VideoEngine.this; // from class: com.biibiagent.app.VideoEngine.2
            @Override // androidx.media3.common.Player.Listener
            public void onPlaybackStateChanged(int state) {
                if (state == 3) {
                    VideoEngine.this.updateVideoAspect(VideoEngine.this.player.getVideoSize());
                    if (VideoEngine.this.wantPlay) {
                        VideoEngine.this.player.setPlayWhenReady(true);
                    }
                    if (VideoEngine.this.prepareStartedAt > 0) {
                        Log.i("BiiBiiAgentStart", (preview ? "preview" : "player") + " ready +" + (System.currentTimeMillis() - VideoEngine.this.prepareStartedAt) + "ms");
                    }
                    if (VideoEngine.this.listener != null) {
                        VideoEngine.this.listener.onReady();
                    }
                } else if (state == 4) {
                    VideoEngine.this.wantPlay = false;
                    VideoEngine.this.player.setPlayWhenReady(false);
                    if (VideoEngine.this.listener != null) {
                        VideoEngine.this.listener.onEnded();
                    }
                }
            }

            @Override // androidx.media3.common.Player.Listener
            public void onVideoSizeChanged(VideoSize videoSize) {
                VideoEngine.this.updateVideoAspect(videoSize);
            }

            @Override // androidx.media3.common.Player.Listener
            public void onRenderedFirstFrame() {
                VideoEngine.this.firstFrameSeen = true;
                if (VideoEngine.this.prepareStartedAt > 0) {
                    Log.i("BiiBiiAgentStart", (preview ? "preview" : "player") + " first frame +" + (System.currentTimeMillis() - VideoEngine.this.prepareStartedAt) + "ms");
                }
                if (VideoEngine.this.pauseOnFirstFrame && !VideoEngine.this.wantPlay) {
                    VideoEngine.this.pauseOnFirstFrame = false;
                    VideoEngine.this.player.setPlayWhenReady(false);
                }
                if (VideoEngine.this.listener != null) {
                    VideoEngine.this.listener.onFirstFrame();
                }
            }

            @Override // androidx.media3.common.Player.Listener
            public void onPlayerError(PlaybackException error) {
                Log.w("BiiBiiAgentStart", (preview ? "preview" : "player") + " playback error", error);
                if (VideoEngine.this.listener != null) {
                    VideoEngine.this.listener.onError(error == null ? "播放失败" : String.valueOf(error.getMessage()));
                }
            }
        });
        this.playerView = (PlayerView) LayoutInflater.from(context).inflate(R.layout.player_view, null, false);
        this.playerView.setUseController(false);
        this.playerView.setPlayer(this.player);
        this.playerView.setBackgroundColor(0);
        this.playerView.setShutterBackgroundColor(0);
        this.playerView.setResizeMode(preview ? 4 : 0);
    }

    PlayerView view() {
        return this.playerView;
    }

    void setVolume(float value) {
        this.player.setVolume(Math.max(0.0f, Math.min(1.0f, value)));
    }

    float volume() {
        return this.player.getVolume();
    }

    View videoSurface() {
        return this.playerView.getVideoSurfaceView();
    }

    void setFitMode() {
        this.playerView.setResizeMode(0);
    }

    void rebindView() {
        if (this.playerView == null) {
            return;
        }
        this.playerView.setPlayer(null);
        this.playerView.setPlayer(this.player);
        this.playerView.setResizeMode(0);
    }

    float videoAspect() {
        return this.videoAspect;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void updateVideoAspect(VideoSize size) {
        if (size == null || size.width <= 0 || size.height <= 0) {
            return;
        }
        float aspect = (size.width * size.pixelWidthHeightRatio) / size.height;
        int rotation = size.unappliedRotationDegrees;
        if (rotation == 90 || rotation == 270) {
            aspect = 1.0f / aspect;
        }
        if (aspect <= 0.15f || aspect >= 8.0f || Math.abs(aspect - this.videoAspect) < 0.005f) {
            return;
        }
        this.videoAspect = aspect;
        if (this.listener != null) {
            this.listener.onVideoSizeChanged(aspect);
        }
    }

    void adoptAsPlayer() {
        this.activeTrack = true;
        this.pauseOnFirstFrame = false;
        setFitMode();
        MediaProxy.get(this.context).setActiveTrack(this.currentUrl, this.currentAudioUrl);
        bindEffects();
        requestAudioFocus(this.player);
        this.player.setVolume(1.0f);
        this.player.setRepeatMode(0);
        becomeAudible();
    }

    private static void requestAudioFocus(ExoPlayer target) {
        target.setAudioAttributes(new AudioAttributes.Builder().setUsage(1).setContentType(3).build(), true);
    }

    ExoPlayer player() {
        return this.player;
    }

    boolean isPlaying() {
        if (this.player.getPlaybackState() == Player.STATE_ENDED) {
            return false;
        }
        return this.player.isPlaying() || this.player.getPlayWhenReady();
    }

    boolean hasRenderedFirstFrame() {
        return this.firstFrameSeen;
    }

    String currentVideoUrl() {
        return this.currentUrl;
    }

    String currentAudioUrl() {
        return this.currentAudioUrl;
    }

    void setListener(Listener value) {
        this.listener = value;
    }

    void setActiveTrackEnabled(boolean value) {
        this.activeTrack = value;
    }

    void activate() {
        this.activeTrack = true;
        if (this.currentUrl.isEmpty()) {
            return;
        }
        MediaProxy.get(this.context).setActiveTrack(this.currentUrl, this.currentAudioUrl);
    }

    void load(String url, String backup, boolean autoplay, boolean muted, boolean loop, long startMs) {
        load(url, backup, "", "", autoplay, muted, loop, startMs, null);
    }

    void load(String url, String backup, String audio, String audioBackup, boolean autoplay, boolean muted, boolean loop, long startMs) {
        load(url, backup, audio, audioBackup, autoplay, muted, loop, startMs, null);
    }

    private void registerLive() {
        synchronized (LIVE) {
            Iterator<WeakReference<VideoEngine>> it = LIVE.iterator();
            while (it.hasNext()) {
                VideoEngine engine = it.next().get();
                if (engine == null || engine.released) {
                    it.remove();
                }
            }
            LIVE.add(new WeakReference<>(this));
        }
    }

    private void bindEffects() {
        if (this.audioFxSession > 0) {
            try {
                AudioFxController.get(this.context).bind(this.audioFxSession);
            } catch (Throwable ignored) {
            }
        }
    }

    /** Only one engine may be audible at a time; silence any other unmuted engine. */
    private void becomeAudible() {
        synchronized (LIVE) {
            Iterator<WeakReference<VideoEngine>> it = LIVE.iterator();
            while (it.hasNext()) {
                VideoEngine other = it.next().get();
                if (other == null || other.released) {
                    it.remove();
                    continue;
                }
                if (other == this) {
                    continue;
                }
                try {
                    if (other.player.getVolume() > 0.0f) {
                        other.wantPlay = false;
                        other.player.setPlayWhenReady(false);
                    }
                } catch (Throwable ignored) {
                }
            }
        }
    }

    void load(String str, String str2, String str3, String str4, boolean z, boolean z2, boolean z3, long j, JSONObject jSONObject) {
        this.currentUrl = str == null ? "" : str;
        this.currentAudioUrl = str3 != null ? str3 : "";
        this.currentSource = jSONObject;
        this.firstFrameSeen = false;
        this.pauseOnFirstFrame = false;
        this.pendingStartMs = Math.max(0L, j);
        this.wantPlay = z;
        this.player.setRepeatMode(z3 ? 1 : 0);
        this.player.setVolume(z2 ? 0.0f : 1.0f);
        if (!z2) {
            requestAudioFocus(this.player);
            bindEffects();
            becomeAudible();
        }
        this.main.removeCallbacks(this.ticker);
        this.main.postDelayed(this.ticker, 250L);
        startPrepare();
    }

    private void startPrepare() {
        if (this.currentUrl.isEmpty()) {
            if (this.listener != null) {
                this.listener.onError("播放地址为空");
                return;
            }
            return;
        }
        this.prepareStartedAt = System.currentTimeMillis();
        int generation = this.loadGeneration + 1;
        this.loadGeneration = generation;
        this.player.stop();
        this.player.clearMediaItems();
        releaseProxyTokens();
        Prepared prepared = null;
        try {
            prepared = prepare();
        } catch (Throwable error) {
            Log.w("BiiBiiAgentStart", "primary prepare failed", error);
        }
        applyPrepared(prepared, generation);
    }

    private Prepared prepare() {
        Map<String, String> headers = MediaProxy.mediaHeaders(this.cookies);
        OkHttpDataSource.Factory upstream = new OkHttpDataSource.Factory(this.http).setDefaultRequestProperties(headers);
        if (this.currentAudioUrl.isEmpty() && this.currentUrl.contains(".m3u8")) {
            return new Prepared(new HlsMediaSource.Factory(upstream).createMediaSource(MediaItem.fromUri(this.currentUrl)), "", "");
        }
        if (this.currentSource == null) {
            return null;
        }
        MediaProxy proxy = MediaProxy.get(this.context);
        if (this.activeTrack) {
            proxy.setActiveTrack(this.currentUrl, this.currentAudioUrl);
        }
        MediaProxy.PreparedLocal local = proxy.prepareLocalDash(this.currentUrl, this.currentAudioUrl, headers, this.currentSource);
        if (local == null) {
            return null;
        }
        OkHttpDataSource.Factory localFactory = new OkHttpDataSource.Factory(this.http);
        MediaSource media = new DashMediaSource.Factory(localFactory).createMediaSource(MediaItem.fromUri(local.manifestUrl));
        return new Prepared(media, local.token, "");
    }

    private void applyPrepared(Prepared result, int generation) {
        if (generation != this.loadGeneration || this.released) {
            releasePrepared(result);
            return;
        }
        if (result == null) {
            if (this.listener != null) {
                this.listener.onError("主播放链路不可用");
                return;
            }
            return;
        }
        this.localToken = result.videoToken;
        long start = this.pendingStartMs;
        this.pendingStartMs = 0L;
        if (start > 0) {
            this.player.setMediaSource(result.source, start);
        } else {
            this.player.setMediaSource(result.source);
        }
        this.player.prepare();
        this.player.setPlayWhenReady(this.wantPlay);
    }

    private void releaseProxyTokens() {
        if (this.localToken.isEmpty()) {
            return;
        }
        MediaProxy.get(this.context).release(this.localToken);
        this.localToken = "";
    }

    private void releasePrepared(Prepared prepared) {
        if (prepared != null && !prepared.videoToken.isEmpty()) {
            MediaProxy.get(this.context).release(prepared.videoToken);
        }
    }

    private static final class Prepared {
        final String audioToken;
        final MediaSource source;
        final String videoToken;

        Prepared(MediaSource source, String videoToken, String audioToken) {
            this.source = source;
            this.videoToken = videoToken;
            this.audioToken = audioToken;
        }
    }

    void play() {
        if (this.player.getPlaybackState() == Player.STATE_ENDED) {
            this.player.seekTo(0L);
        }
        this.wantPlay = true;
        if (this.player.getVolume() > 0.0f) {
            requestAudioFocus(this.player);
            bindEffects();
            becomeAudible();
        }
        this.player.setPlayWhenReady(true);
    }

    void pause() {
        this.wantPlay = false;
        this.player.setPlayWhenReady(false);
    }

    boolean isWantPlay() {
        return this.wantPlay;
    }

    void toggle() {
        if (isPlaying()) {
            pause();
        } else {
            play();
        }
    }

    void seekTo(long positionMs) {
        this.pendingStartMs = 0L;
        this.player.seekTo(Math.max(0L, positionMs));
    }

    void setSpeed(float speed) {
        this.player.setPlaybackParameters(new PlaybackParameters(Math.max(0.1f, Math.min(4.0f, speed)), 1.0f));
    }

    void setMuted(boolean muted) {
        this.player.setVolume(muted ? 0.0f : 1.0f);
        if (!muted) {
            requestAudioFocus(this.player);
            bindEffects();
            becomeAudible();
        }
    }

    void primeFirstFrameForBackground() {
        if (this.released || this.currentUrl.isEmpty() || this.player.getPlayerError() != null) {
            return;
        }
        this.pauseOnFirstFrame = true;
        this.player.setPlayWhenReady(true);
    }

    void stop() {
        this.loadGeneration++;
        this.pauseOnFirstFrame = false;
        this.player.setPlayWhenReady(false);
        this.player.stop();
        this.player.clearMediaItems();
        this.main.removeCallbacks(this.ticker);
        releaseProxyTokens();
    }

    void release() {
        this.released = true;
        this.loadGeneration++;
        this.main.removeCallbacks(this.ticker);
        this.player.setPlayWhenReady(false);
        this.player.release();
        releaseProxyTokens();
    }
}
