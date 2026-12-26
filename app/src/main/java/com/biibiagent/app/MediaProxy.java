package com.biibiagent.app;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;
import androidx.media3.common.C;
import androidx.media3.common.MimeTypes;
import androidx.media3.exoplayer.upstream.CmcdData;
import com.google.common.net.HttpHeaders;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import kotlin.text.Typography;
import okhttp3.Call;
import okhttp3.ConnectionPool;
import okhttp3.Dispatcher;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okhttp3.internal.ws.WebSocketProtocol;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class MediaProxy {
    private static final int CHUNK_SIZE = 1048576;
    private static final long LOCAL_AUDIO_BYTES = 1048576;
    private static final int LOCAL_AUDIO_PARTS = 2;
    private static final long LOCAL_VIDEO_BYTES = 4194304;
    private static final int LOCAL_VIDEO_PARTS = 8;
    private static final int BACKGROUND_PREFETCH_PARTS = 1;
    private static final int ACTIVE_PREFETCH_PARTS = 1;
    private static final long VIDEO_HEAD_BYTES = 524288;
    private static final long AUDIO_HEAD_BYTES = 131072;
    private static final long ROLLING_VIDEO_CHUNK = 2097152L;
    private static final long ROLLING_AUDIO_CHUNK = 1048576L;
    private static final long ROLLING_VIDEO_WINDOW = 4194304L;
    private static final long ROLLING_AUDIO_WINDOW = 2097152L;
    private static final int ROLLING_VIDEO_CONNECTIONS = 1;
    private static final int ROLLING_AUDIO_CONNECTIONS = 1;
    private static final int MAX_CHUNKS = 128;
    static final String MEDIA_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
    private static final long PRELOAD_LIMIT = 50331648;
    private static final String TAG = "BiiBiiAgentMediaProxy";
    private static volatile MediaProxy instance;
    private final Context context;
    private volatile boolean playbackActive;
    private int port;
    private ServerSocket server;
    private volatile boolean started;
    private final OkHttpClient http = buildHttpClient();

    private static OkHttpClient buildHttpClient() {
        Dispatcher dispatcher = new Dispatcher();
        dispatcher.setMaxRequests(96);
        dispatcher.setMaxRequestsPerHost(24);
        return new OkHttpClient.Builder().dispatcher(dispatcher).connectTimeout(5, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).writeTimeout(30, TimeUnit.SECONDS).retryOnConnectionFailure(true).connectionPool(new ConnectionPool(32, 5, TimeUnit.MINUTES)).protocols(Collections.singletonList(Protocol.HTTP_1_1)).dns(RobustDns.get()).eventListenerFactory(new NetworkTrace.Factory("media")).build();
    }
    private final ExecutorService connections = Executors.newCachedThreadPool(new ThreadFactory() {
        final MediaProxy f$0 = MediaProxy.this; // from class: com.biibiagent.app.MediaProxy$$ExternalSyntheticLambda0
        @Override // java.util.concurrent.ThreadFactory
        public final Thread newThread(Runnable runnable) {
            return MediaProxy.lambda$new$0(runnable);
        }
    });
    private final ExecutorService prefetch = Executors.newFixedThreadPool(2, new ThreadFactory() {
        final MediaProxy f$0 = MediaProxy.this; // from class: com.biibiagent.app.MediaProxy$$ExternalSyntheticLambda1
        @Override // java.util.concurrent.ThreadFactory
        public final Thread newThread(Runnable runnable) {
            return MediaProxy.lambda$new$1(runnable);
        }
    });
    private final ExecutorService warmPool = Executors.newFixedThreadPool(2, new ThreadFactory() {
        final MediaProxy f$0 = MediaProxy.this; // from class: com.biibiagent.app.MediaProxy$$ExternalSyntheticLambda2
        @Override // java.util.concurrent.ThreadFactory
        public final Thread newThread(Runnable runnable) {
            return MediaProxy.lambda$new$2(runnable);
        }
    });
    private final ExecutorService localDownloads = Executors.newFixedThreadPool(16, new ThreadFactory() {
        final MediaProxy f$0 = MediaProxy.this; // from class: com.biibiagent.app.MediaProxy$$ExternalSyntheticLambda3
        @Override // java.util.concurrent.ThreadFactory
        public final Thread newThread(Runnable runnable) {
            return MediaProxy.lambda$new$3(runnable);
        }
    });
    private final Map<String, Asset> assets = new ConcurrentHashMap();
    private final Map<String, String> manifests = new ConcurrentHashMap();
    private final Map<String, LocalTrack> localTracks = new ConcurrentHashMap();
    private final Map<String, LocalPair> localPairs = new ConcurrentHashMap();
    private final Map<String, Long> warmed = new ConcurrentHashMap();
    private volatile String activeVideoKey = "";
    private volatile String activeAudioKey = "";
    private volatile boolean backgroundPrefetchPaused = true;
    private final Set<Call> backgroundPrefetchCalls = Collections.newSetFromMap(new ConcurrentHashMap<Call, Boolean>());
    private final AtomicInteger tokenSeq = new AtomicInteger(1);
    private static final AtomicLong NETWORK_BYTES = new AtomicLong();
    private static final AtomicInteger ACTIVE_UPSTREAMS = new AtomicInteger();
    private String speedPair = "";
    private long speedSampleAt = 0L;
    private long speedSampleBytes = 0L;
    private long speedBps = 0L;
    private long lastNetworkAt = 0L;
    private long lastNetworkSpeed = 0L;

    static MediaProxy get(Context context) {
        MediaProxy value = instance;
        if (value == null) {
            synchronized (MediaProxy.class) {
                value = instance;
                if (value == null) {
                    value = new MediaProxy(context.getApplicationContext());
                    instance = value;
                }
            }
        }
        return value;
    }

    OkHttpClient client() {
        return this.http;
    }

    void setPlaybackActive(boolean active) {
        this.playbackActive = active;
        if (!active) {
            String videoKey = this.activeVideoKey;
            String audioKey = this.activeAudioKey;
            this.activeVideoKey = "";
            this.activeAudioKey = "";
            for (LocalTrack track : this.localTracks.values()) {
                if ((!videoKey.isEmpty() && track.key.equals(videoKey))
                        || (!audioKey.isEmpty() && track.key.equals(audioKey))) {
                    track.cancelPrefetch();
                } else {
                    track.cancelRolling();
                }
            }
        }
    }

    /// Stop every media prefetch without waiting for the player activation.
    /// Used when the feed is covered by another tab or the app goes away.
    void suspendBackgroundDownloads() {
        this.activeVideoKey = "";
        this.activeAudioKey = "";
        this.playbackActive = true;
        for (LocalTrack track : this.localTracks.values()) {
            track.cancelPrefetch();
        }
    }

    void setBackgroundPrefetchPaused(boolean paused) {
        this.backgroundPrefetchPaused = paused;
        if (paused) {
            for (Call call : this.backgroundPrefetchCalls) {
                try {
                    call.cancel();
                } catch (Throwable ignored) {
                }
            }
            this.backgroundPrefetchCalls.clear();
        }
    }

    boolean prefetchStartupSync(String videoUrl, String audioUrl, Map<String, String> headers, JSONObject meta) {
        if (!this.started || videoUrl == null || videoUrl.isEmpty() || meta == null) {
            return false;
        }
        String videoInit = meta.optString("videoInit", "");
        String videoIndex = meta.optString("videoIndex", "");
        if (!validRange(videoInit) || !validRange(videoIndex)) {
            return false;
        }
        LocalTrack video = localTrack(pathOf(videoUrl), videoUrl, headers, MimeTypes.VIDEO_MP4, LOCAL_VIDEO_BYTES, LOCAL_VIDEO_PARTS);
        if (video == null) {
            return false;
        }
        boolean videoOk = video.prefetchPartSync(0);
        if (!videoOk || this.backgroundPrefetchPaused) {
            return false;
        }
        if (audioUrl != null && !audioUrl.isEmpty()) {
            String audioInit = meta.optString("audioInit", "");
            String audioIndex = meta.optString("audioIndex", "");
            if (validRange(audioInit) && validRange(audioIndex)) {
                LocalTrack audio = localTrack(pathOf(audioUrl), audioUrl, headers, MimeTypes.AUDIO_MP4, LOCAL_AUDIO_BYTES, LOCAL_AUDIO_PARTS);
                if (audio == null || !audio.prefetchPartSync(0)) {
                    return false;
                }
            }
        }
        return true;
    }

    void setActiveTrack(String videoUrl, String audioUrl) {
        String videoKey = pathOf(videoUrl);
        String audioKey = pathOf(audioUrl);
        this.activeVideoKey = videoKey;
        this.activeAudioKey = audioKey;
        this.playbackActive = true;
        for (LocalTrack track : this.localTracks.values()) {
            if (!track.key.equals(videoKey) && !track.key.equals(audioKey)) {
                track.cancelPrefetch();
            }
        }
        LocalTrack video = this.localTracks.get(videoKey);
        if (video != null) {
            video.startPrefetch();
        }
        LocalTrack audio = this.localTracks.get(audioKey);
        if (audio != null) {
            audio.startPrefetch();
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public boolean isActiveTrack(String key) {
        return !this.playbackActive || key.equals(this.activeVideoKey) || key.equals(this.activeAudioKey);
    }

    private boolean isForegroundTrack(String key) {
        return this.playbackActive && (key.equals(this.activeVideoKey) || key.equals(this.activeAudioKey));
    }

    void resetNetwork() {
        try {
            this.http.connectionPool().evictAll();
        } catch (Throwable th) {
        }
        this.warmed.clear();
    }

    static /* synthetic */ Thread lambda$new$0(Runnable r) {
        Thread t = new Thread(r, "biibiagent-media-proxy");
        t.setDaemon(true);
        return t;
    }

    static /* synthetic */ Thread lambda$new$1(Runnable r) {
        Thread t = new Thread(r, "biibiagent-media-prefetch");
        t.setDaemon(true);
        return t;
    }

    static /* synthetic */ Thread lambda$new$2(Runnable r) {
        Thread t = new Thread(r, "biibiagent-media-warm");
        t.setDaemon(true);
        return t;
    }

    static /* synthetic */ Thread lambda$new$3(Runnable r) {
        Thread t = new Thread(r, "biibiagent-local-download");
        t.setDaemon(true);
        return t;
    }

    private MediaProxy(Context ignored) {
        this.context = ignored == null ? null : ignored.getApplicationContext();
        try {
            this.server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
            this.port = this.server.getLocalPort();
            this.started = true;
            Thread accept = new Thread(new Runnable() {
        final MediaProxy f$0 = MediaProxy.this; // from class: com.biibiagent.app.MediaProxy$$ExternalSyntheticLambda4
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.acceptLoop();
                }
            }, "biibiagent-media-accept");
            accept.setDaemon(true);
            accept.start();
            Log.i(TAG, "listening on 127.0.0.1:" + this.port);
        } catch (Throwable error) {
            Log.w(TAG, "start failed", error);
            this.started = false;
        }
    }

    String localHlsUrl(String url, String backup, Map<String, String> headers, String contentType, boolean preload) {
        if (!this.started || url == null || url.isEmpty()) {
            return null;
        }
        List<String> urls = new ArrayList<>();
        urls.add(url);
        if (backup != null && !backup.isEmpty() && !backup.equals(url)) {
            urls.add(backup);
        }
        String token = "m" + this.tokenSeq.getAndIncrement();
        Asset asset = new Asset(token, urls, headers, contentType, preload);
        long startedAt = System.currentTimeMillis();
        if (!asset.prepare(this)) {
            Log.w(TAG, "hls prepare failed " + token + " type=" + contentType + " urls=" + urls.size());
            asset.clear();
            return null;
        }
        this.assets.put(token, asset);
        String local = "http://127.0.0.1:" + this.port + "/media/" + token + "/index.m3u8";
        Log.i(TAG, "hls " + token + " segments=" + asset.segmentCount() + " init=" + asset.initLength + " total=" + asset.total + " type=" + contentType + " took=" + (System.currentTimeMillis() - startedAt) + "ms");
        return local;
    }

    PreparedLocal prepareLocalDash(String videoUrl, String audioUrl, Map<String, String> headers, JSONObject meta) {
        LocalTrack audio;
        if (!this.started || videoUrl == null || videoUrl.isEmpty() || meta == null) {
            return null;
        }
        String videoInit = meta.optString("videoInit", "");
        String videoIndex = meta.optString("videoIndex", "");
        if (!validRange(videoInit) || !validRange(videoIndex)) {
            return null;
        }
        String audioInit = meta.optString("audioInit", "");
        String audioIndex = meta.optString("audioIndex", "");
        boolean hasAudio = audioUrl != null && !audioUrl.isEmpty() && validRange(audioInit) && validRange(audioIndex);
        LocalTrack video = localTrack(pathOf(videoUrl), videoUrl, headers, MimeTypes.VIDEO_MP4, LOCAL_VIDEO_BYTES, LOCAL_VIDEO_PARTS);
        if (hasAudio) {
            audio = localTrack(pathOf(audioUrl), audioUrl, headers, MimeTypes.AUDIO_MP4, LOCAL_AUDIO_BYTES, LOCAL_AUDIO_PARTS);
        } else {
            audio = null;
        }
        if (video == null || (hasAudio && audio == null)) {
            return null;
        }
        String token = CmcdData.Factory.STREAM_TYPE_LIVE + this.tokenSeq.getAndIncrement();
        synchronized (this.localPairs) {
            if (this.localPairs.size() >= 24) {
                long now = SystemClock.elapsedRealtime();
                for (LocalPair pair : this.localPairs.values()) {
                    if (this.localPairs.size() < 24) {
                        break;
                    }
                    if (now - pair.createdAt < 3000L) {
                        continue;
                    }
                    boolean active = pair.video != null && (pair.video.key.equals(this.activeVideoKey) || pair.video.key.equals(this.activeAudioKey));
                    if (!active && pair.audio != null) {
                        active = pair.audio.key.equals(this.activeVideoKey) || pair.audio.key.equals(this.activeAudioKey);
                    }
                    if (!active) {
                        this.localPairs.remove(pair.token);
                        this.manifests.remove(pair.token);
                    }
                }
            }
        }
        video.startPrefetch();
        if (audio != null) {
            audio.startPrefetch();
        }
        StringBuilder xml = new StringBuilder(1024);
        xml.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
        xml.append("<MPD xmlns=\"urn:mpeg:dash:schema:mpd:2011\"");
        xml.append(" profiles=\"urn:mpeg:dash:profile:isoff-on-demand:2011\"");
        xml.append(" type=\"static\" minBufferTime=\"PT1.5S\"");
        long durationMs = meta.optLong("durationMs", 0L);
        if (durationMs > 0) {
            xml.append(" mediaPresentationDuration=\"PT").append(String.format(Locale.US, "%.3f", Double.valueOf(durationMs / 1000.0d))).append("S\"");
        }
        xml.append(">\n<Period id=\"0\">\n");
        xml.append("<AdaptationSet contentType=\"video\" mimeType=\"").append(xmlEscape(meta.optString("videoMimeType", MimeTypes.VIDEO_MP4))).append("\" segmentAlignment=\"true\" startWithSAP=\"1\">\n");
        appendRepresentation(xml, MimeTypes.BASE_TYPE_VIDEO, "http://127.0.0.1:" + this.port + "/local/" + token + "/video", videoInit, videoIndex, meta.optString("videoCodecs", ""), meta.optLong("videoBandwidth", 0L), meta.optInt("videoWidth", 0), meta.optInt("videoHeight", 0), meta.optDouble("videoFrameRate", 0.0d));
        xml.append("</AdaptationSet>\n");
        if (hasAudio) {
            xml.append("<AdaptationSet contentType=\"audio\" mimeType=\"").append(xmlEscape(meta.optString("audioMimeType", MimeTypes.AUDIO_MP4))).append("\" segmentAlignment=\"true\" startWithSAP=\"1\">\n");
            appendRepresentation(xml, MimeTypes.BASE_TYPE_AUDIO, "http://127.0.0.1:" + this.port + "/local/" + token + "/audio", audioInit, audioIndex, meta.optString("audioCodecs", ""), meta.optLong("audioBandwidth", 0L), 0, 0, 0.0d);
            xml.append("</AdaptationSet>\n");
        }
        xml.append("</Period>\n</MPD>\n");
        synchronized (this.localPairs) {
            this.localPairs.put(token, new LocalPair(token, video, audio, meta.optLong("videoBandwidth", 0L), meta.optLong("audioBandwidth", 0L), meta.optString("qualityLabel", ""), meta.optInt("videoWidth", 0), meta.optInt("videoHeight", 0), NETWORK_BYTES.get()));
            this.manifests.put(token, xml.toString());
        }
        String local = "http://127.0.0.1:" + this.port + "/dash/" + token + ".mpd";
        Log.i(TAG, "local dash " + token + " audio=" + hasAudio + " video=" + meta.optInt("videoWidth", 0) + "x" + meta.optInt("videoHeight", 0) + " duration=" + durationMs + "ms");
        return new PreparedLocal(local, token);
    }

    boolean startupPrefetchActiveOrDone(String videoUrl, String audioUrl) {
        LocalTrack video = this.localTracks.get(pathOf(videoUrl));
        if (video == null) {
            return false;
        }
        synchronized (video) {
            if (!video.partRunning[0] && !video.partDone[0]) {
                return false;
            }
        }
        if (audioUrl != null && !audioUrl.isEmpty()) {
            LocalTrack audio = this.localTracks.get(pathOf(audioUrl));
            if (audio == null) {
                return false;
            }
            synchronized (audio) {
                if (!audio.partRunning[0] && !audio.partDone[0]) {
                    return false;
                }
            }
        }
        return true;
    }

    private final Object localTrackLock = new Object();

    private LocalTrack localTrack(String key, String url, Map<String, String> headers, String contentType, long bytes, int parts) {
        if (key == null || key.isEmpty()) {
            return null;
        }
        if (this.context == null) {
            return null;
        }
        synchronized (this.localTrackLock) {
            LocalTrack track = this.localTracks.get(key);
            if (track == null) {
                trimLocalTracksLocked();
                LocalTrack created = new LocalTrack(key, url, headers, contentType, bytes, parts);
                this.localTracks.put(key, created);
                return created;
            }
            track.updateUrl(url, headers);
            track.touch();
            return track;
        }
    }

    /** Caller holds localTrackLock. Never evicts tracks still referenced by a pair, active, or recently touched. */
    private void trimLocalTracksLocked() {
        if (this.localTracks.size() <= 192) {
            return;
        }
        for (Map.Entry<String, LocalTrack> entry : this.localTracks.entrySet()) {
            if (this.localTracks.size() <= 192) {
                return;
            }
            LocalTrack track = entry.getValue();
            if (track == null || track.recentlyUsed()) {
                continue;
            }
            if (track.key.equals(this.activeVideoKey) || track.key.equals(this.activeAudioKey)) {
                continue;
            }
            boolean inPair = false;
            for (LocalPair pair : this.localPairs.values()) {
                if (pair.video == track || pair.audio == track) {
                    inPair = true;
                    break;
                }
            }
            if (inPair) {
                continue;
            }
            if (this.localTracks.remove(entry.getKey(), track)) {
                try {
                    track.file.delete();
                    track.doneFile.delete();
                    track.fullFile.delete();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    static final class PreparedLocal {
        final String manifestUrl;
        final String token;

        PreparedLocal(String manifestUrl, String token) {
            this.manifestUrl = manifestUrl;
            this.token = token;
        }
    }

    private static final class LocalPair {
        final LocalTrack audio;
        final long audioBandwidth;
        final long createdAt;
        final int height;
        final String qualityLabel;
        final long startBytes;
        final String token;
        final LocalTrack video;
        final long videoBandwidth;
        final int width;

        LocalPair(String token, LocalTrack video, LocalTrack audio, long videoBandwidth, long audioBandwidth, String qualityLabel, int width, int height, long startBytes) {
            this.token = token;
            this.video = video;
            this.audio = audio;
            this.videoBandwidth = Math.max(0L, videoBandwidth);
            this.audioBandwidth = Math.max(0L, audioBandwidth);
            this.qualityLabel = qualityLabel == null ? "" : qualityLabel;
            this.width = width;
            this.height = height;
            this.startBytes = startBytes;
            this.createdAt = SystemClock.elapsedRealtime();
        }
    }

    static final class NetworkSnapshot {
        final boolean active;
        final long bytes;
        final long bytesSinceStart;
        final int height;
        final int partsDone;
        final int partsTotal;
        final String qualityLabel;
        final long requiredBitrateBps;
        final long speedBps;
        final int threads;
        final int width;

        NetworkSnapshot(boolean active, long requiredBitrateBps, long speedBps, int threads, long bytes, long bytesSinceStart, String qualityLabel, int width, int height, int partsDone, int partsTotal) {
            this.active = active;
            this.requiredBitrateBps = requiredBitrateBps;
            this.speedBps = speedBps;
            this.threads = threads;
            this.bytes = bytes;
            this.bytesSinceStart = bytesSinceStart;
            this.qualityLabel = qualityLabel == null ? "" : qualityLabel;
            this.width = width;
            this.height = height;
            this.partsDone = partsDone;
            this.partsTotal = partsTotal;
        }
    }

    NetworkSnapshot snapshot() {
        return snapshot(this.activeVideoKey, this.activeAudioKey);
    }

    NetworkSnapshot snapshot(String videoUrl, String audioUrl) {
        String videoKey = pathOf(videoUrl);
        String audioKey = pathOf(audioUrl);
        LocalPair pair = null;
        for (LocalPair value : this.localPairs.values()) {
            if (value.video == null || !value.video.key.equals(videoKey)) {
                continue;
            }
            if (audioKey.isEmpty() || value.audio == null || value.audio.key.equals(audioKey)) {
                pair = value;
                break;
            }
        }
        if (pair == null && !videoKey.isEmpty()) {
            for (LocalPair value2 : this.localPairs.values()) {
                if (value2.video != null && value2.video.key.equals(videoKey)) {
                    pair = value2;
                    break;
                }
            }
        }
        long bytes = NETWORK_BYTES.get();
        int threads = ACTIVE_UPSTREAMS.get();
        long bitrate = 0L;
        long sinceStart = 0L;
        String quality = "";
        int width = 0;
        int height = 0;
        int done = 0;
        int total = 0;
        if (pair != null) {
            bitrate = pair.videoBandwidth + pair.audioBandwidth;
            sinceStart = Math.max(0L, bytes - pair.startBytes);
            quality = pair.qualityLabel;
            width = pair.width;
            height = pair.height;
            threads += pair.video.runningCount();
            done += pair.video.doneCount();
            total += pair.video.parts;
            if (pair.audio != null) {
                threads += pair.audio.runningCount();
                done += pair.audio.doneCount();
                total += pair.audio.parts;
            }
        }
        long speed = sampleSpeed(pair == null ? (videoKey.isEmpty() ? "global" : videoKey) : pair.token);
        if (pair != null && speed <= 0L && sinceStart > 0L) {
            long elapsed = Math.max(1L, SystemClock.elapsedRealtime() - pair.createdAt);
            speed = (sinceStart * 1000L) / elapsed;
        }
        return new NetworkSnapshot(pair != null, bitrate, speed, threads, bytes, sinceStart, quality, width, height, done, total);
    }

    private synchronized long sampleSpeed(String key) {
        long now = SystemClock.elapsedRealtime();
        long bytes = NETWORK_BYTES.get();
        if (!key.equals(this.speedPair)) {
            this.speedPair = key;
            this.speedSampleAt = now;
            this.speedSampleBytes = bytes;
            this.speedBps = 0L;
            this.lastNetworkAt = 0L;
            this.lastNetworkSpeed = 0L;
            return 0L;
        }
        long elapsed = now - this.speedSampleAt;
        if (elapsed < 400L) {
            return this.speedBps;
        }
        long delta = bytes - this.speedSampleBytes;
        if (delta > 0L) {
            this.speedBps = (delta * 1000L) / elapsed;
            this.lastNetworkSpeed = this.speedBps;
            this.lastNetworkAt = now;
        } else if (now - this.lastNetworkAt <= 1500L) {
            this.speedBps = this.lastNetworkSpeed;
        } else {
            this.speedBps = 0L;
        }
        this.speedSampleAt = now;
        this.speedSampleBytes = bytes;
        return this.speedBps;
    }

    private static String pathOf(String url) {
        if (url == null) {
            return "";
        }
        int question = url.indexOf(63);
        String value = question >= 0 ? url.substring(0, question) : url;
        int scheme = value.indexOf("://");
        if (scheme >= 0) {
            int slash = value.indexOf(47, scheme + 3);
            return slash >= 0 ? value.substring(slash) : value;
        }
        return value;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static String fileName(String key) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((key == null ? "" : key).getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder("track-");
            for (int i = 0; i < 16; i++) {
                int value = bytes[i] & 0xFF;
                if (value < 16) out.append('0');
                out.append(Integer.toHexString(value));
            }
            out.append('-').append((key == null ? "" : key).length()).append(".bin");
            return out.toString();
        } catch (Throwable ignored) {
            int hash = key == null ? 0 : key.hashCode();
            return "track-" + Integer.toHexString(hash) + "-" + Math.abs((key == null ? "" : key).length()) + ".bin";
        }
    }

    static Set<String> activeLocalMediaFiles() {
        MediaProxy proxy = instance;
        if (proxy == null) {
            return Collections.emptySet();
        }
        Set<String> out = new HashSet<>();
        if (proxy.activeVideoKey != null && !proxy.activeVideoKey.isEmpty()) {
            out.add(fileName(proxy.activeVideoKey));
        }
        if (proxy.activeAudioKey != null && !proxy.activeAudioKey.isEmpty()) {
            out.add(fileName(proxy.activeAudioKey));
        }
        return out;
    }

    private static void appendRepresentation(StringBuilder xml, String id, String url, String init, String index, String codecs, long bandwidth, int width, int height, double frameRate) {
        xml.append("<Representation id=\"").append(id).append("\" bandwidth=\"").append(Math.max(1L, bandwidth)).append("\" codecs=\"").append(xmlEscape(codecs)).append(Typography.quote);
        if (width > 0 && height > 0) {
            xml.append(" width=\"").append(width).append("\" height=\"").append(height).append(Typography.quote);
        }
        if (frameRate > 0.0d) {
            xml.append(" frameRate=\"").append(String.format(Locale.US, "%.3f", Double.valueOf(frameRate))).append(Typography.quote);
        }
        xml.append(">\n<BaseURL>").append(xmlEscape(url)).append("</BaseURL>\n").append("<SegmentBase indexRange=\"").append(xmlEscape(index)).append("\">\n").append("<Initialization range=\"").append(xmlEscape(init)).append("\"/>\n").append("</SegmentBase>\n</Representation>\n");
    }

    private static String xmlEscape(String value) {
        return value == null ? "" : value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static boolean validRange(String value) {
        int dash;
        if (value == null || (dash = value.indexOf(45)) <= 0 || dash >= value.length() - 1) {
            return false;
        }
        try {
            long start = Long.parseLong(value.substring(0, dash).trim());
            long end = Long.parseLong(value.substring(dash + 1).trim());
            return start >= 0 && end >= start;
        } catch (Throwable th) {
            return false;
        }
    }

    static Map<String, String> mediaHeaders(CookieStore cookies) {
        Map<String, String> headers = new HashMap<>();
        headers.put(HttpHeaders.USER_AGENT, MEDIA_UA);
        headers.put(HttpHeaders.REFERER, "https://www.bilibili.com/");
        headers.put(HttpHeaders.ORIGIN, "https://www.bilibili.com");
        String cookie = cookies == null ? "" : cookies.header();
        if (cookie != null && !cookie.isEmpty()) {
            headers.put(HttpHeaders.COOKIE, cookie);
        }
        return headers;
    }

    void prewarm(final String url, final Map<String, String> headers) {
        if (!this.started || url == null || url.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        Long previous = this.warmed.get(url);
        if (previous == null || now - previous.longValue() >= C.DEFAULT_SEEK_FORWARD_INCREMENT_MS) {
            if (this.warmed.size() > 256) {
                this.warmed.clear();
            }
            this.warmed.put(url, Long.valueOf(now));
            this.warmPool.execute(new Runnable() {
        final MediaProxy f$0 = MediaProxy.this; // from class: com.biibiagent.app.MediaProxy$$ExternalSyntheticLambda6
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$prewarm$4(url, headers);
                }
            });
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$prewarm$4(String url, Map<String, String> headers) {
        try {
            Request.Builder builder = new Request.Builder().url(url).get().header(HttpHeaders.ACCEPT_ENCODING, "identity").header(HttpHeaders.RANGE, "bytes=0-0");
            if (headers != null) {
                for (Map.Entry<String, String> entry : headers.entrySet()) {
                    builder.header(entry.getKey(), entry.getValue());
                }
            }
            Call call = this.http.newCall(builder.build());
            call.timeout().timeout(2500L, TimeUnit.MILLISECONDS);
            Response response = call.execute();
            try {
                ResponseBody body = response.body();
                if (body != null) {
                    body.close();
                }
                if (response != null) {
                    response.close();
                }
            } catch (Throwable th) {
                if (response != null) {
                    try {
                        response.close();
                    } catch (Throwable th2) {
                        th.addSuppressed(th2);
                    }
                }
                throw th;
            }
        } catch (Throwable th3) {
        }
    }

    static String tokenOf(String localUrl) {
        int end;
        int end2;
        if (localUrl == null) {
            return "";
        }
        int dash = localUrl.indexOf("/dash/");
        if (dash >= 0 && (end2 = localUrl.indexOf(".mpd", dash)) > dash) {
            return localUrl.substring(dash + 6, end2);
        }
        int media = localUrl.indexOf("/media/");
        return (media < 0 || (end = localUrl.indexOf("/index.m3u8", media)) <= media) ? "" : localUrl.substring(media + 7, end);
    }

    void release(String token) {
        if (token == null || token.isEmpty()) {
            return;
        }
        Asset asset = this.assets.remove(token);
        if (asset != null) {
            asset.clear();
        }
        this.manifests.remove(token);
        synchronized (this.localPairs) {
            this.localPairs.remove(token);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void acceptLoop() {
        while (this.started) {
            try {
                final Socket socket = this.server.accept();
                this.connections.execute(new Runnable() {
        final MediaProxy f$0 = MediaProxy.this; // from class: com.biibiagent.app.MediaProxy$$ExternalSyntheticLambda5
                    @Override // java.lang.Runnable
                    public final void run() {
                        this.f$0.lambda$acceptLoop$5(socket);
                    }
                });
            } catch (Throwable error) {
                if (this.started) {
                    Log.w(TAG, "accept failed", error);
                }
            }
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    /* JADX WARN: Multi-variable type inference failed */
    /* JADX WARN: Type inference failed for: r11v0 */
    /* JADX WARN: Type inference failed for: r11v1, types: [java.net.Socket] */
    /* JADX WARN: Type inference failed for: r11v27 */
    /* JADX WARN: Type inference failed for: r11v29 */
    /* JADX INFO: renamed from: handle, reason: merged with bridge method [inline-methods] */
    public void lambda$acceptLoop$5(Socket socket) {
        String str;
        try {
            try {
                socket.setSoTimeout(15000);
                BufferedInputStream bufferedInputStream = new BufferedInputStream(socket.getInputStream());
                ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
                int i = 0;
                while (i < 4) {
                    try {
                        int i2 = bufferedInputStream.read();
                        if (i2 < 0) {
                            if (socket != null) {
                                socket.close();
                                return;
                            }
                            return;
                        }
                        byteArrayOutputStream.write(i2);
                        if ((i == 0 || i == 2) && i2 == 13) {
                            i++;
                        } else {
                            i = ((i == 1 || i == 3) && i2 == 10) ? i + 1 : 0;
                        }
                        if (byteArrayOutputStream.size() > 32768) {
                            if (socket != null) {
                                socket.close();
                                return;
                            }
                            return;
                        }
                    } catch (Throwable th2) {
                        Log.w(TAG, "connection failed", th2);
                        return;
                    }
                }
                String string = byteArrayOutputStream.toString(StandardCharsets.ISO_8859_1.name());
                String[] strArrSplit = string.split("\r\n");
                if (strArrSplit.length == 0) {
                    if (socket != null) {
                        socket.close();
                        return;
                    }
                    return;
                }
                String[] strArrSplit2 = strArrSplit[0].split(" ");
                if (strArrSplit2.length < 2) {
                    if (socket != null) {
                        socket.close();
                        return;
                    }
                    return;
                }
                String str2 = strArrSplit2[0];
                String strSubstring = strArrSplit2[1];
                int iIndexOf = strSubstring.indexOf(63);
                if (iIndexOf >= 0) {
                    strSubstring = strSubstring.substring(0, iIndexOf);
                }
                String str3 = strSubstring;
                HashMap map = new HashMap();
                int i3 = 1;
                while (true) {
                    str = str2;
                    if (i3 >= strArrSplit.length) {
                        break;
                    }
                    String[] strArr = strArrSplit2;
                    int iIndexOf2 = strArrSplit[i3].indexOf(58);
                    if (iIndexOf2 > 0) {
                        map.put(strArrSplit[i3].substring(0, iIndexOf2).trim().toLowerCase(Locale.ROOT), strArrSplit[i3].substring(iIndexOf2 + 1).trim());
                    }
                    i3++;
                    str2 = str;
                    strArrSplit2 = strArr;
                    string = string;
                    strArrSplit = strArrSplit;
                }
                if (str3.startsWith("/dash/") && str3.endsWith(".mpd")) {
                    String str4 = this.manifests.get(str3.substring("/dash/".length(), str3.length() - ".mpd".length()));
                    if (str4 == null) {
                        sendError(socket, 404, "Not Found");
                        if (socket != null) {
                            socket.close();
                            return;
                        }
                        return;
                    }
                    byte[] bytes = str4.getBytes(StandardCharsets.UTF_8);
                    send(socket, "200 OK", MimeTypes.APPLICATION_MPD, bytes, 0, bytes.length - 1, bytes.length, false, false);
                    if (socket != null) {
                        socket.close();
                        return;
                    }
                    return;
                }
                String str5 = "HEAD";
                if (str3.startsWith("/local/")) {
                    String strSubstring2 = str3.substring("/local/".length());
                    int iLastIndexOf = strSubstring2.lastIndexOf(47);
                    if (iLastIndexOf <= 0) {
                        sendError(socket, 404, "Not Found");
                        if (socket != null) {
                            socket.close();
                            return;
                        }
                        return;
                    }
                    String strSubstring3 = strSubstring2.substring(0, iLastIndexOf);
                    String strSubstring4 = strSubstring2.substring(iLastIndexOf + 1);
                    LocalPair localPair = this.localPairs.get(strSubstring3);
                    if (localPair == null) {
                        sendError(socket, 404, "Not Found");
                        if (socket != null) {
                            socket.close();
                            return;
                        }
                        return;
                    }
                    LocalTrack localTrack = MimeTypes.BASE_TYPE_AUDIO.equals(strSubstring4) ? localPair.audio : localPair.video;
                    if (localTrack == null) {
                        sendError(socket, 404, "Not Found");
                        if (socket != null) {
                            socket.close();
                            return;
                        }
                        return;
                    }
                    localTrack.serve(socket, (String) map.get("range"), "HEAD".equalsIgnoreCase(str));
                    if (socket != null) {
                        socket.close();
                        return;
                    }
                    return;
                }
                if (!str3.startsWith("/media/")) {
                    sendError(socket, 404, "Not Found");
                    if (socket != null) {
                        socket.close();
                        return;
                    }
                    return;
                }
                String strSubstring5 = str3.substring("/media/".length());
                if (strSubstring5.endsWith("/index.m3u8")) {
                    Asset asset = this.assets.get(strSubstring5.substring(0, strSubstring5.length() - "/index.m3u8".length()));
                    if (asset != null && asset.manifest != null) {
                        byte[] bytes2 = asset.manifest.getBytes(StandardCharsets.UTF_8);
                        send(socket, "200 OK", "application/vnd.apple.mpegurl", bytes2, 0, bytes2.length - 1, bytes2.length, false, false);
                        if (socket != null) {
                            socket.close();
                            return;
                        }
                        return;
                    }
                    sendError(socket, 404, "Not Found");
                    if (socket != null) {
                        socket.close();
                        return;
                    }
                    return;
                }
                try {
                    if (strSubstring5.endsWith("-init.mp4")) {
                        Asset asset2 = this.assets.get(strSubstring5.substring(0, strSubstring5.length() - "-init.mp4".length()));
                        if (asset2 == null) {
                            sendError(socket, 404, "Not Found");
                            if (socket != null) {
                                socket.close();
                                return;
                            }
                            return;
                        }
                        serve(socket, asset2, (String) map.get("range"), "HEAD".equalsIgnoreCase(str), 0L, asset2.initLength - 1);
                        if (socket != null) {
                            socket.close();
                            return;
                        }
                        return;
                    }
                    if (!strSubstring5.endsWith(".mp4")) {
                        sendError(socket, 404, "Not Found");
                        if (socket != null) {
                            socket.close();
                            return;
                        }
                        return;
                    }
                    Asset asset3 = this.assets.get(strSubstring5.substring(0, strSubstring5.length() - ".mp4".length()));
                    if (asset3 == null) {
                        sendError(socket, 404, "Not Found");
                        if (socket != null) {
                            socket.close();
                            return;
                        }
                        return;
                    }
                    serve(socket, asset3, (String) map.get("range"), "HEAD".equalsIgnoreCase(str), 0L, asset3.total - 1);
                    if (socket != null) {
                        socket.close();
                        return;
                    }
                    return;
                } catch (Throwable th3) {
                    Log.w(TAG, "media serve failed", th3);
                }
            } catch (Throwable th4) {
                Log.w(TAG, "connection failed", th4);
            } finally {
                if (socket != null) {
                    try {
                        socket.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable th5) {
            Log.w(TAG, "connection failed", th5);
        }
    }

    private void serve(Socket client, Asset asset, String rangeHeader, boolean head, long defaultStart, long defaultEnd) throws Exception {
        long start;
        String spec;
        int dash;
        long total = asset.total;
        if (total <= 0) {
            sendError(client, 502, "Bad Gateway");
            return;
        }
        long start2 = Math.max(0L, defaultStart);
        long end = Math.min(total - 1, defaultEnd);
        boolean ranged = rangeHeader != null && rangeHeader.startsWith("bytes=");
        if (ranged && (dash = (spec = rangeHeader.substring(6).split(",")[0].trim()).indexOf(45)) >= 0) {
            String left = spec.substring(0, dash).trim();
            String right = spec.substring(dash + 1).trim();
            if (left.isEmpty()) {
                long suffix = Long.parseLong(right);
                long start3 = Math.max(0L, total - suffix);
                end = total - 1;
                start = start3;
            } else {
                long start4 = Long.parseLong(left);
                end = right.isEmpty() ? total - 1 : Long.parseLong(right);
                start = start4;
            }
        } else {
            start = start2;
        }
        long end2 = Math.min(end, total - 1);
        if (asset.preload) {
            end2 = Math.min(end2, 50331647L);
        }
        if (start < 0 || start >= total || end2 < start) {
            sendError(client, 416, "Range Not Satisfiable");
            return;
        }
        int length = (int) Math.min(2147483647L, (end2 - start) + 1);
        String response = ranged ? "206 Partial Content" : "200 OK";
        String headers = "HTTP/1.1 " + response + "\r\nContent-Type: " + asset.contentType + "\r\nContent-Length: " + length + "\r\nAccept-Ranges: bytes\r\nCache-Control: no-store\r\nConnection: close\r\n";
        if (ranged) {
            headers = headers + "Content-Range: bytes " + start + "-" + end2 + "/" + total + "\r\n";
        }
        String headers2 = headers + "\r\n";
        OutputStream out = client.getOutputStream();
        out.write(headers2.getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
        if (head) {
            return;
        }
        long position = start;
        while (position <= end2) {
            long total2 = total;
            int length2 = length;
            long index = position / 1048576L;
            byte[] chunk = asset.chunk(index);
            if (chunk != null) {
                long chunkStart = 1048576L * index;
                boolean ranged2 = ranged;
                int from = (int) (position - chunkStart);
                if (from >= 0 && from < chunk.length) {
                    long start5 = start;
                    String response2 = response;
                    String headers3 = headers2;
                    int to = (int) Math.min(chunk.length - 1, end2 - chunkStart);
                    if (to >= from) {
                        out.write(chunk, from, (to - from) + 1);
                        out.flush();
                        position = chunkStart + ((long) to) + 1;
                        asset.schedulePrefetch(this, index);
                        headers2 = headers3;
                        ranged = ranged2;
                        total = total2;
                        length = length2;
                        start = start5;
                        response = response2;
                    } else {
                        return;
                    }
                }
                return;
            }
            return;
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static void sendError(Socket client, int status, String reason) {
        Log.w(TAG, "media error " + status + " " + reason);
        try {
            String body = status + " " + reason;
            String head = "HTTP/1.1 " + status + " " + reason + "\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: " + body.length() + "\r\nConnection: close\r\n\r\n";
            OutputStream out = client.getOutputStream();
            out.write(head.getBytes(StandardCharsets.ISO_8859_1));
            out.write(body.getBytes(StandardCharsets.UTF_8));
            out.flush();
        } catch (Throwable th) {
        }
    }

    private static void send(Socket client, String status, String type, byte[] body, int offset, int end, int length, boolean ranged, boolean head) {
        try {
            String headText = "HTTP/1.1 " + status + "\r\nContent-Type: " + type + "\r\nContent-Length: " + length + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n";
            OutputStream out = client.getOutputStream();
            out.write(headText.getBytes(StandardCharsets.ISO_8859_1));
            if (!head && body != null && end >= offset) {
                out.write(body, offset, (end - offset) + 1);
            }
            out.flush();
        } catch (Throwable th) {
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    final class Asset {
        volatile String best;
        final String contentType;
        final Map<String, String> headers;
        volatile String manifest;
        final boolean preload;
        final String token;
        final List<String> urls;
        final Object lock = new Object();
        final LinkedHashMap<Long, byte[]> chunks = new LinkedHashMap<>();
        final Set<String> bad = ConcurrentHashMap.newKeySet();
        volatile long total = -1;
        volatile long initLength = 0;
        private int segments = 0;

        Asset(String token, List<String> urls, Map<String, String> headers, String contentType, boolean preload) {
            this.token = token;
            this.urls = urls;
            this.headers = headers == null ? Collections.emptyMap() : headers;
            this.contentType = contentType == null ? MimeTypes.VIDEO_MP4 : contentType;
            this.preload = preload;
            this.best = urls.isEmpty() ? "" : urls.get(0);
        }

        int segmentCount() {
            return this.segments;
        }

        boolean prepare(MediaProxy proxy) {
            int i;
            byte[] head = fetchRange(0L, WebSocketProtocol.PAYLOAD_SHORT_MAX, false);
            Sidx parsed = head == null ? null : parseSidx(head);
            if (parsed == null || parsed.segments.isEmpty() || parsed.initLength <= 0) {
                if (this.total <= 0 && !ensureTotal(proxy)) {
                    Log.w(MediaProxy.TAG, "total unavailable " + this.token + " urls=" + this.urls.size());
                    return false;
                }
                int[] probeSizes = {524288, 2097152, 8388608};
                int length = probeSizes.length;
                byte[] head2 = head;
                Sidx parsed2 = parsed;
                int i2 = 0;
                while (true) {
                    if (i2 >= length) {
                        head = head2;
                        parsed = parsed2;
                        break;
                    }
                    int size = probeSizes[i2];
                    int[] probeSizes2 = probeSizes;
                    int headLen = (int) Math.min(this.total, size);
                    if (headLen > 65536) {
                        i = i2;
                        head = fetchRange(0L, headLen - 1, false);
                        if (head != null && head.length >= 32) {
                            parsed = parseSidx(head);
                            if (parsed != null && !parsed.segments.isEmpty() && parsed.initLength > 0) {
                                break;
                            }
                            head2 = head;
                            parsed2 = parsed;
                        } else {
                            head2 = head;
                        }
                    } else {
                        i = i2;
                    }
                    i2 = i + 1;
                    probeSizes = probeSizes2;
                }
            }
            if (parsed != null && !parsed.segments.isEmpty() && parsed.initLength > 0 && this.total <= 0 && !ensureTotal(proxy)) {
                Log.w(MediaProxy.TAG, "total unavailable " + this.token + " urls=" + this.urls.size());
                return false;
            }
            if (head != null && parsed != null && !parsed.segments.isEmpty() && parsed.initLength > 0) {
                this.initLength = parsed.initLength;
                this.segments = parsed.segments.size();
                StringBuilder text = new StringBuilder();
                text.append("#EXTM3U\n");
                text.append("#EXT-X-VERSION:7\n");
                text.append("#EXT-X-TARGETDURATION:").append(Math.max(1, (int) Math.ceil(parsed.maxDuration))).append('\n');
                text.append("#EXT-X-MEDIA-SEQUENCE:0\n");
                text.append("#EXT-X-PLAYLIST-TYPE:VOD\n");
                text.append("#EXT-X-MAP:URI=\"http://127.0.0.1:").append(MediaProxy.this.port).append("/media/").append(this.token).append("-init.mp4\"\n");
                for (Sidx.Segment segment : parsed.segments) {
                    text.append("#EXTINF:").append(String.format(Locale.US, "%.3f", Double.valueOf(segment.duration))).append(",\n");
                    text.append("#EXT-X-BYTERANGE:").append(segment.size).append('@').append(segment.offset).append('\n');
                    text.append("http://127.0.0.1:").append(MediaProxy.this.port).append("/media/").append(this.token).append(".mp4\n");
                }
                text.append("#EXT-X-ENDLIST\n");
                this.manifest = text.toString();
                return true;
            }
            Log.w(MediaProxy.TAG, "sidx missing " + this.token + " head=" + (head == null ? 0 : head.length) + " total=" + this.total);
            return false;
        }

        private boolean ensureTotal(MediaProxy proxy) {
            for (String url : this.urls) {
                Request request = request(url, null, true);
                Response response;
                try {
                    response = proxy.http.newCall(request).execute();
                } catch (Throwable failed) {
                    continue;
                }
                try {
                    String length = response.header(HttpHeaders.CONTENT_LENGTH);
                    if (length != null) {
                        long value = Long.parseLong(length);
                        if (value > 0) {
                            this.total = value;
                            this.best = url;
                            if (response != null) {
                                response.close();
                            }
                            return true;
                        }
                    }
                    if (response != null) {
                        response.close();
                    }
                } catch (Throwable th) {
                    if (response != null) {
                        try {
                            response.close();
                        } catch (Throwable th2) {
                            th.addSuppressed(th2);
                        }
                    }
                    throw th;
                }
            }
            Iterator<String> it = this.urls.iterator();
            while (it.hasNext()) {
                byte[] one;
                try {
                    one = fetchRaw(it.next(), 0L, 0L, false);
                } catch (Throwable failed) {
                    continue;
                }
                if (one != null) {
                    return this.total > 0;
                }
                continue;
            }
            return this.total > 0;
        }

        private byte[] fetchRange(long start, long end, boolean allowLong) {
            List<String> candidates = new ArrayList<>();
            if (this.best != null && !this.best.isEmpty() && !this.bad.contains(this.best)) {
                candidates.add(this.best);
            }
            for (String url : this.urls) {
                if (url != null && !url.isEmpty() && !this.bad.contains(url) && !candidates.contains(url)) {
                    candidates.add(url);
                }
            }
            for (String url2 : candidates) {
                try {
                    byte[] data = fetchRaw(url2, start, end, allowLong);
                    if (data != null) {
                        this.best = url2;
                        return data;
                    }
                    this.bad.add(url2);
                } catch (Throwable th) {
                    this.bad.add(url2);
                }
            }
            return null;
        }

        private byte[] fetchRaw(String url, long start, long end, boolean allowLong) throws Exception {
            Request request = request(url, "bytes=" + start + "-" + end, false);
            Call call = MediaProxy.this.http.newCall(request);
            call.timeout().timeout(8000L, TimeUnit.MILLISECONDS);
            Response response = call.execute();
            try {
                ResponseBody body = response.body();
                if (body != null) {
                    if (response.code() == 200 || response.code() == 206) {
                        String contentRange = response.header(HttpHeaders.CONTENT_RANGE);
                        if (contentRange != null) {
                            int slash = contentRange.lastIndexOf(47);
                            if (slash >= 0) {
                                try {
                                    long value = Long.parseLong(contentRange.substring(slash + 1).trim());
                                    if (value > 0) {
                                        this.total = value;
                                    }
                                } catch (Throwable th) {
                                }
                            }
                        }
                        long wanted = Math.max(0L, (end - start) + 1);
                        int limit = (int) Math.min(16777216L, wanted);
                        InputStream in = body.byteStream();
                        if (response.code() == 200 && start > 0) {
                            skipFully(in, start);
                        }
                        byte[] data = readAtMost(in, limit);
                        byte[] bArr = data.length == 0 ? null : data;
                        if (response != null) {
                            response.close();
                        }
                        return bArr;
                    }
                    if (response != null) {
                        response.close();
                    }
                    return null;
                }
                if (response != null) {
                    response.close();
                }
                return null;
            } catch (Throwable th2) {
                if (response == null) {
                    throw th2;
                }
                try {
                    response.close();
                    throw th2;
                } catch (Throwable th3) {
                    th2.addSuppressed(th3);
                    throw th2;
                }
            }
        }

        private static void skipFully(InputStream in, long count) throws Exception {
            long left = count;
            while (left > 0) {
                long skipped = in.skip(left);
                if (skipped <= 0) {
                    if (in.read() < 0) {
                        return;
                    } else {
                        skipped = 1;
                    }
                }
                left -= skipped;
            }
        }

        private static byte[] readAtMost(InputStream in, int limit) throws Exception {
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(limit, 65536));
            byte[] buffer = new byte[16384];
            int left = limit;
            ACTIVE_UPSTREAMS.incrementAndGet();
            try {
                while (left > 0) {
                    int read = in.read(buffer, 0, Math.min(buffer.length, left));
                    if (read < 0) {
                        break;
                    }
                    if (read != 0) {
                        out.write(buffer, 0, read);
                        left -= read;
                        NETWORK_BYTES.addAndGet(read);
                    }
                }
                return out.toByteArray();
            } finally {
                ACTIVE_UPSTREAMS.decrementAndGet();
            }
        }

        private Request request(String url, String range, boolean head) {
            Request.Builder builder = new Request.Builder().url(url);
            if (head) {
                builder.head();
            } else {
                builder.get();
            }
            for (Map.Entry<String, String> entry : this.headers.entrySet()) {
                builder.header(entry.getKey(), entry.getValue());
            }
            builder.header(HttpHeaders.ACCEPT_ENCODING, "identity");
            if (range != null) {
                builder.header(HttpHeaders.RANGE, range);
            }
            return builder.build();
        }

        synchronized byte[] chunk(long index) {
            byte[] cached = this.chunks.get(Long.valueOf(index));
            if (cached != null) {
                return cached;
            }
            if (this.total <= 0) {
                return null;
            }
            long start = index * 1048576L;
            if (start >= this.total) {
                return null;
            }
            long end = Math.min(this.total - 1, (1048576L + start) - 1);
            byte[] data = fetchRange(start, end, false);
            if (data != null && data.length != 0) {
                this.chunks.put(Long.valueOf(index), data);
                while (this.chunks.size() > 128) {
                    Long oldest = this.chunks.keySet().iterator().next();
                    this.chunks.remove(oldest);
                }
                return data;
            }
            return null;
        }

        void schedulePrefetch(MediaProxy proxy, final long index) {
            if (this.preload) {
                return;
            }
            proxy.prefetch.execute(new Runnable() {
        final Asset f$0 = Asset.this; // from class: com.biibiagent.app.MediaProxy$Asset$$ExternalSyntheticLambda0
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$schedulePrefetch$0(index);
                }
            });
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$schedulePrefetch$0(long index) {
            if (this.total <= 0) {
                return;
            }
            for (long i = index + 1; i <= 2 + index; i++) {
                long start = 1048576L * i;
                if (start >= this.total) {
                    return;
                }
                if (this.chunks.get(Long.valueOf(i)) == null) {
                    chunk(i);
                }
            }
        }

        void clear() {
            synchronized (this) {
                this.chunks.clear();
            }
            this.bad.clear();
        }

        private Sidx parseSidx(byte[] data) {
            long firstOffset;
            int cursor;
            long sidxSize;
            byte[] bArr = data;
            int position = 0;
            long sidxStart = -1;
            long sidxSize2 = 0;
            while (position + 8 <= bArr.length) {
                long size = MediaProxy.be32(bArr, position) & 4294967295L;
                String type = new String(bArr, position + 4, 4, StandardCharsets.ISO_8859_1);
                if (size == 1 && position + 16 <= bArr.length) {
                    size = MediaProxy.be64(bArr, position + 8);
                }
                if ("sidx".equals(type)) {
                    sidxStart = position;
                    sidxSize2 = size;
                    break;
                }
                if (size < 8 || size > bArr.length - position) {
                    break;
                }
                position += (int) size;
            }
            if (sidxStart < 0 || sidxSize2 < 12) {
                return null;
            }
            if (sidxStart + sidxSize2 > bArr.length) {
                return null;
            }
            int start = (int) sidxStart;
            int size2 = (int) sidxSize2;
            int version = bArr[start + 8] & 255;
            long timescale = MediaProxy.be32(bArr, start + 16) & 4294967295L;
            if (timescale <= 0) {
                return null;
            }
            if (version == 0) {
                firstOffset = MediaProxy.be32(bArr, start + 24) & 4294967295L;
                cursor = 28;
            } else {
                firstOffset = MediaProxy.be64(bArr, start + 28);
                cursor = 36;
            }
            if (start + cursor + 4 > bArr.length) {
                return null;
            }
            int count = (int) (MediaProxy.be16(bArr, start + cursor + 2) & WebSocketProtocol.PAYLOAD_SHORT_MAX);
            int cursor2 = cursor + 4;
            if (count <= 0) {
                return null;
            }
            long offset = sidxStart + sidxSize2 + firstOffset;
            List<Sidx.Segment> segments = new ArrayList<>();
            int i = 0;
            long offset2 = offset;
            double maxDuration = 0.0d;
            while (i < count) {
                int i2 = start + cursor2 + 12;
                int position2 = position;
                int position3 = bArr.length;
                if (i2 > position3) {
                    return null;
                }
                long reference = MediaProxy.be32(bArr, start + cursor2) & 4294967295L;
                long timescale2 = timescale;
                long durationUnits = MediaProxy.be32(bArr, start + cursor2 + 4) & 4294967295L;
                cursor2 += 12;
                long segmentSize = reference & 2147483647L;
                if (segmentSize <= 0) {
                    sidxSize = timescale2;
                } else {
                    sidxSize = timescale2;
                    double duration = durationUnits / sidxSize;
                    segments.add(new Sidx.Segment(offset2, segmentSize, duration));
                    offset2 += segmentSize;
                    maxDuration = Math.max(maxDuration, duration);
                }
                i++;
                bArr = data;
                start = start;
                position = position2;
                size2 = size2;
                timescale = sidxSize;
                sidxSize2 = sidxSize2;
            }
            double maxDuration2 = maxDuration;
            if (segments.isEmpty()) {
                return null;
            }
            return new Sidx((int) sidxStart, firstOffset, segments, maxDuration2);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    final class LocalTrack {
        final String contentType;
        final File doneFile;
        final File file;
        final File fullFile;
        volatile Map<String, String> headers;
        final String key;
        final boolean[] partDone;
        final long[] partEnd;
        final long[] partProgress;
        final boolean[] partRunning;
        final long[] partStart;
        final Call[] partCalls;
        final int parts;
        private final Set<Long> rollingDone = Collections.newSetFromMap(new ConcurrentHashMap<Long, Boolean>());
        private final Set<Long> rollingRunning = Collections.newSetFromMap(new ConcurrentHashMap<Long, Boolean>());
        private final Map<Long, Long> rollingProgress = new ConcurrentHashMap<>();
        private final Map<Long, Long> rollingRetryAt = new ConcurrentHashMap<>();
        private final Map<Long, Call> rollingCalls = new ConcurrentHashMap<>();
        private volatile long rollingGeneration;
        private volatile long rollingPosition = -1L;
        private boolean rollingLogged;
        final long targetBytes;
        volatile long lastUsedAt;
        volatile long total = -1;
        volatile String url;

        LocalTrack(String key, String url, Map<String, String> headers, String contentType, long targetBytes, int parts) {
            this.key = key == null ? "" : key;
            this.lastUsedAt = SystemClock.elapsedRealtime();
            this.url = url;
            this.headers = headers == null ? Collections.emptyMap() : headers;
            this.contentType = contentType == null ? MimeTypes.VIDEO_MP4 : contentType;
            this.targetBytes = Math.max(1L, targetBytes);
            this.parts = Math.max(1, parts);
            this.partStart = new long[this.parts];
            this.partEnd = new long[this.parts];
            this.partProgress = new long[this.parts];
            this.partDone = new boolean[this.parts];
            this.partRunning = new boolean[this.parts];
            this.partCalls = new Call[this.parts];
            long head = Math.min(this.targetBytes, this.contentType.startsWith(MimeTypes.BASE_TYPE_AUDIO) ? AUDIO_HEAD_BYTES : VIDEO_HEAD_BYTES);
            long j = 0;
            this.partStart[0] = 0;
            this.partEnd[0] = Math.max(0L, head - 1);
            long cursor = head;
            int i = 1;
            while (i < this.parts) {
                long left = Math.max(j, this.targetBytes - cursor);
                int remaining = this.parts - i;
                long size = left / ((long) Math.max(1, remaining));
                if (i == this.parts - 1) {
                    size = left;
                }
                this.partStart[i] = cursor;
                this.partEnd[i] = Math.max(0L, size - 1) + cursor;
                cursor += Math.max(0L, size);
                i++;
                j = 0;
            }
            for (int p = 0; p < this.parts; p++) {
                this.partProgress[p] = this.partStart[p];
            }
            File dir = new File(MediaProxy.this.context.getCacheDir(), "local-media");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            this.file = new File(dir, MediaProxy.fileName(this.key));
            this.doneFile = new File(dir, MediaProxy.fileName(this.key) + ".done");
            this.fullFile = new File(dir, MediaProxy.fileName(this.key) + ".full");
            if (this.doneFile.exists() && this.file.exists() && this.file.length() >= this.targetBytes) {
                RandomAccessFile mark = null;
                try {
                    mark = new RandomAccessFile(this.doneFile, "r");
                    byte[] markBytes = new byte[(int) Math.min(512L, mark.length())];
                    int count = mark.read(markBytes);
                    if (count > 0) {
                        String text = new String(markBytes, 0, count, StandardCharsets.UTF_8).trim();
                        int newline = text.indexOf('\n');
                        String totalText = newline >= 0 ? text.substring(0, newline).trim() : text;
                        String keyText = newline >= 0 ? text.substring(newline + 1).trim() : "";
                        long value = Long.parseLong(totalText);
                        if (!keyText.equals(this.key)) {
                            // Cache file does not belong to this track: discard it.
                            this.file.delete();
                            this.doneFile.delete();
                            this.fullFile.delete();
                            this.total = -1L;
                        } else if (value > 0L) {
                            this.total = value;
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (mark != null) {
                        try {
                            mark.close();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        }

        void touch() {
            this.lastUsedAt = SystemClock.elapsedRealtime();
        }

        boolean recentlyUsed() {
            return SystemClock.elapsedRealtime() - this.lastUsedAt < 30000L;
        }

        void updateUrl(String value, Map<String, String> valueHeaders) {
            touch();
            if (value != null && !value.isEmpty()) {
                this.url = value;
            }
            if (valueHeaders != null) {
                this.headers = valueHeaders;
            }
        }

        int runningCount() {
            synchronized (this) {
                int count = 0;
                for (int i = 0; i < this.parts; i++) {
                    if (this.partRunning[i]) {
                        count++;
                    }
                }
                return count + this.rollingRunning.size();
            }
        }

        int doneCount() {
            synchronized (this) {
                int count = 0;
                for (int i = 0; i < this.parts; i++) {
                    if (this.partDone[i]) {
                        count++;
                    }
                }
                return count;
            }
        }

        void startPrefetch() {
            touch();
            boolean active = isRollingTrack();
            boolean partsComplete = true;
            synchronized (this) {
                if (this.doneFile.exists() && this.file.exists() && this.file.length() >= this.targetBytes) {
                    for (int i = 0; i < this.parts; i++) {
                        this.partDone[i] = true;
                        this.partProgress[i] = this.partEnd[i] + 1;
                    }
                } else {
                    int launch = active ? ACTIVE_PREFETCH_PARTS : Math.min(this.parts, BACKGROUND_PREFETCH_PARTS);
                    int running = 0;
                    for (int i = 0; i < this.parts; i++) {
                        if (this.partRunning[i]) {
                            running++;
                        }
                    }
                    int slots = Math.max(0, launch - running);
                    for (int i2 = 0; i2 < this.parts && slots > 0; i2++) {
                        if (!this.partDone[i2] && !this.partRunning[i2]) {
                            this.partRunning[i2] = true;
                            final int index = i2;
                            slots--;
                            MediaProxy.this.localDownloads.execute(new Runnable() {
                                @Override // java.lang.Runnable
                                public final void run() {
                                    LocalTrack.this.lambda$startPrefetch$0(index);
                                }
                            });
                        }
                    }
                }
                for (int i3 = 0; i3 < this.parts; i3++) {
                    if (!this.partDone[i3]) {
                        partsComplete = false;
                        break;
                    }
                }
                if (active && partsComplete && this.rollingPosition < this.targetBytes) {
                    this.rollingPosition = this.targetBytes;
                }
            }
            if (active && partsComplete) {
                startRollingPrefetch();
            }
        }

        private long rollingChunkSize() {
            return this.contentType != null && this.contentType.startsWith(MimeTypes.BASE_TYPE_AUDIO) ? ROLLING_AUDIO_CHUNK : ROLLING_VIDEO_CHUNK;
        }

        private long rollingWindow() {
            return this.contentType != null && this.contentType.startsWith(MimeTypes.BASE_TYPE_AUDIO) ? ROLLING_AUDIO_WINDOW : ROLLING_VIDEO_WINDOW;
        }

        private int rollingConnections() {
            return this.contentType != null && this.contentType.startsWith(MimeTypes.BASE_TYPE_AUDIO) ? ROLLING_AUDIO_CONNECTIONS : ROLLING_VIDEO_CONNECTIONS;
        }

        void startRollingPrefetch() {
            long total = this.total;
            if (total <= 0L) {
                return;
            }
            long chunk = rollingChunkSize();
            long chunkCount = (total + chunk - 1L) / chunk;
            if (this.fullFile.exists() && this.file.exists() && this.file.length() >= total) {
                for (long i = 0L; i < chunkCount; i++) {
                    this.rollingDone.add(Long.valueOf(i));
                    this.rollingProgress.put(Long.valueOf(i), Long.valueOf(Math.min(total, (i + 1L) * chunk)));
                }
                if (!this.rollingLogged) {
                    this.rollingLogged = true;
                    Log.i(TAG, "rolling cached file=" + this.file.getName() + " total=" + total + " chunks=" + chunkCount);
                }
                return;
            }
            if (!this.rollingLogged) {
                this.rollingLogged = true;
                Log.i(TAG, "rolling plan file=" + this.file.getName() + " total=" + total + " target=" + this.targetBytes + " chunk=" + chunk + " window=" + rollingWindow() + " connections=" + rollingConnections());
            }
            if (this.rollingDone.size() >= chunkCount && this.file.exists() && this.file.length() >= total) {
                try {
                    this.fullFile.createNewFile();
                } catch (Throwable ignored) {
                }
                return;
            }
            long position = this.rollingPosition;
            pumpRolling(position >= 0L ? position : 0L);
        }

        void cancelRolling() {
            synchronized (this) {
                this.rollingGeneration++;
            }
            for (Call call : this.rollingCalls.values()) {
                try {
                    call.cancel();
                } catch (Throwable ignored) {
                }
            }
            this.rollingCalls.clear();
        }

        void cancelPrefetch() {
            cancelRolling();
            synchronized (this) {
                for (int i = 0; i < this.parts; i++) {
                    Call call = this.partCalls[i];
                    if (call != null) {
                        try {
                            call.cancel();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        }

        private void cancelPartCallsFrom(int fromIndex) {
            synchronized (this) {
                for (int i = Math.max(0, fromIndex); i < this.parts; i++) {
                    Call call = this.partCalls[i];
                    if (call != null) {
                        try {
                            call.cancel();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        }

        void kickRolling(long position) {
            long total = this.total;
            if (total <= 0L) {
                return;
            }
            long chunk = rollingChunkSize();
            long anchor = Math.max(0L, position);
            this.rollingPosition = anchor;
            if (anchor >= total) {
                cancelRolling();
                return;
            }
            long anchorIndex = anchor / chunk;
            long maxChunks = Math.max(1L, rollingWindow() / chunk);
            long lastIndex = anchorIndex + maxChunks - 1L;
            for (Map.Entry<Long, Call> entry : this.rollingCalls.entrySet()) {
                long index = entry.getKey().longValue();
                if (index < anchorIndex || index > lastIndex) {
                    try {
                        entry.getValue().cancel();
                    } catch (Throwable ignored) {
                    }
                }
            }
            pumpRolling(anchor);
        }

        private boolean isRollingTrack() {
            return MediaProxy.this.isForegroundTrack(this.key);
        }

        private boolean rollingIndexWanted(long index) {
            long position = this.rollingPosition;
            if (position < 0L) {
                return true;
            }
            long chunk = rollingChunkSize();
            long anchorIndex = position / chunk;
            long maxChunks = Math.max(1L, rollingWindow() / chunk);
            return index >= anchorIndex && index < anchorIndex + maxChunks;
        }

        private void pumpRolling(long position) {
            long total = this.total;
            if (total <= 0L || !isRollingTrack()) {
                return;
            }
            long chunk = rollingChunkSize();
            long anchor = Math.max(0L, position);
            if (anchor >= total) {
                return;
            }
            long anchorIndex = anchor / chunk;
            long maxChunks = Math.max(1L, rollingWindow() / chunk);
            long endIndex = anchorIndex + maxChunks;
            long horizon = Math.min(total, endIndex * chunk);
            long offset = anchorIndex * chunk;
            int max = rollingConnections();
            synchronized (this) {
                final long generation = this.rollingGeneration;
                int inFlight = 0;
                for (Long value : this.rollingRunning) {
                    long index = value.longValue();
                    if (index >= anchorIndex && index < endIndex) {
                        inFlight++;
                    }
                }
                while (offset < horizon && inFlight < max) {
                    final long index = offset / chunk;
                    if (!this.rollingDone.contains(Long.valueOf(index))) {
                        if (!this.rollingRunning.contains(Long.valueOf(index))) {
                            Long retryAt = this.rollingRetryAt.get(Long.valueOf(index));
                            if (retryAt != null
                                    && SystemClock.elapsedRealtime() < retryAt.longValue()) {
                                break;
                            }
                            if (this.rollingRunning.add(Long.valueOf(index))) {
                                inFlight++;
                                MediaProxy.this.localDownloads.execute(new Runnable() {
                                    @Override // java.lang.Runnable
                                    public final void run() {
                                        downloadRollingChunk(index, generation);
                                    }
                                });
                            }
                        }
                    }
                    offset += chunk;
                }
            }
        }

        private boolean rollingReady(long index, long position) {
            if (this.rollingDone.contains(index)) {
                return true;
            }
            Long ready = this.rollingProgress.get(index);
            return ready != null && ready.longValue() > position;
        }

        private long rollingReadyEnd(long index) {
            long chunk = rollingChunkSize();
            if (this.rollingDone.contains(index)) {
                return this.total > 0L ? Math.min(this.total, (index + 1L) * chunk) : (index + 1L) * chunk;
            }
            Long ready = this.rollingProgress.get(index);
            if (ready == null) {
                return index * chunk;
            }
            long value = ready.longValue();
            return this.total > 0L ? Math.min(this.total, value) : value;
        }

        private boolean awaitRollingData(long position, long timeoutMs) {
            long chunk = rollingChunkSize();
            long index = Math.max(0L, position) / chunk;
            long deadline = SystemClock.elapsedRealtime() + Math.max(100L, timeoutMs);
            while (true) {
                if (rollingReady(index, position)) {
                    return true;
                }
                pumpRolling(position);
                synchronized (this) {
                    if (rollingReady(index, position)) {
                        return true;
                    }
                    long left = deadline - SystemClock.elapsedRealtime();
                    if (left <= 0L) {
                        return false;
                    }
                    try {
                        wait(Math.min(left, 200L));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return false;
                    }
                }
            }
        }

        private void downloadRollingChunk(long index, long generation) {
            long chunk = rollingChunkSize();
            long start = index * chunk;
            long total = this.total;
            long end = total > 0L ? Math.min(total - 1L, start + chunk - 1L) : start + chunk - 1L;
            long written = 0L;
            boolean complete = false;
            boolean canceled = false;
            Call call = null;
            RandomAccessFile raf = null;
            Response response = null;
            try {
                if (!isRollingTrack() || generation != this.rollingGeneration
                        || !rollingIndexWanted(index) || (total > 0L && start >= total)) {
                    canceled = true;
                    return;
                }
                Request request = request(this.url, "bytes=" + start + "-" + end);
                call = MediaProxy.this.http.newCall(request);
                call.timeout().timeout(60L, TimeUnit.SECONDS);
                this.rollingCalls.put(Long.valueOf(index), call);
                if (generation != this.rollingGeneration) {
                    canceled = true;
                    return;
                }
                response = call.execute();
                if (response.code() != 206 && response.code() != 200) {
                    return;
                }
                updateTotal(response);
                if (this.total > 0L) {
                    total = this.total;
                    end = Math.min(total - 1L, start + chunk - 1L);
                    if (start >= total) {
                        return;
                    }
                }
                ResponseBody body = response.body();
                if (body == null) {
                    return;
                }
                InputStream in = body.byteStream();
                if (response.code() == 200 && start > 0L) {
                    MediaProxy.skipFully(in, start);
                }
                long want = (end - start) + 1L;
                raf = new RandomAccessFile(this.file, "rw");
                raf.seek(start);
                byte[] buffer = new byte[65536];
                while (written < want) {
                    if (!isRollingTrack() || call.isCanceled()
                            || generation != this.rollingGeneration
                            || !rollingIndexWanted(index)) {
                        canceled = true;
                        return;
                    }
                    int read = in.read(buffer, 0, (int) Math.min((long) buffer.length, want - written));
                    if (read < 0) {
                        break;
                    }
                    if (read != 0) {
                        raf.write(buffer, 0, read);
                        written += read;
                        NETWORK_BYTES.addAndGet(read);
                        if ((written & 262143L) < ((long) read)) {
                            this.rollingProgress.put(Long.valueOf(index), Long.valueOf(start + written));
                            synchronized (this) {
                                notifyAll();
                            }
                        }
                    }
                }
                complete = written >= want || (this.total > 0L && start + written >= this.total);
                if (complete) {
                    this.rollingProgress.put(Long.valueOf(index), Long.valueOf(start + written));
                }
            } catch (Throwable error) {
                canceled = call != null && call.isCanceled();
                String reason = error == null ? "" : String.valueOf(error.getMessage()).toLowerCase(Locale.ROOT);
                if (reason.contains("socket closed") || reason.contains("cancel")
                        || reason.contains("closed") || reason.contains("interrupt")) {
                    canceled = true;
                }
                if (!canceled && isRollingTrack()) {
                    Log.w(TAG, "rolling prefetch failed " + this.key + " chunk=" + index + " start=" + start + " end=" + end + " total=" + this.total + " written=" + written + " error=" + error);
                }
            } finally {
                if (call != null && this.rollingCalls.get(Long.valueOf(index)) == call) {
                    this.rollingCalls.remove(Long.valueOf(index));
                }
                if (response != null) {
                    try {
                        response.close();
                    } catch (Throwable ignored) {
                    }
                }
                if (raf != null) {
                    try {
                        raf.close();
                    } catch (Throwable ignored) {
                    }
                }
                canceled = canceled || (call != null && call.isCanceled())
                        || generation != this.rollingGeneration
                        || !rollingIndexWanted(index);
                synchronized (this) {
                    this.rollingRunning.remove(Long.valueOf(index));
                    if (complete) {
                        this.rollingDone.add(Long.valueOf(index));
                        this.rollingRetryAt.remove(Long.valueOf(index));
                        this.rollingProgress.put(Long.valueOf(index), Long.valueOf(start + written));
                        if (this.total > 0L) {
                            long chunkCount = (this.total + chunk - 1L) / chunk;
                            if (this.rollingDone.size() >= chunkCount) {
                                try {
                                    this.fullFile.createNewFile();
                                } catch (Throwable ignored) {
                                }
                            }
                        }
                    } else if (!canceled) {
                        this.rollingProgress.remove(Long.valueOf(index));
                        this.rollingRetryAt.put(Long.valueOf(index), Long.valueOf(SystemClock.elapsedRealtime() + 1500L));
                    }
                    notifyAll();
                }
                if (complete) {
                    long position = this.rollingPosition;
                    pumpRolling(position >= 0L ? position : start);
                }
            }
        }

        boolean prefetchPartSync(int index) {
            if (index < 0 || index >= this.parts) {
                return false;
            }
            synchronized (this) {
                if (this.doneFile.exists() && this.file.exists() && this.file.length() >= this.targetBytes) {
                    for (int i = 0; i < this.parts; i++) {
                        this.partDone[i] = true;
                        this.partProgress[i] = this.partEnd[i] + 1;
                    }
                    return true;
                }
                if (this.partDone[index]) {
                    return true;
                }
                if (this.partRunning[index]) {
                    return true;
                }
                if (MediaProxy.this.backgroundPrefetchPaused) {
                    return false;
                }
                this.partRunning[index] = true;
                this.partProgress[index] = this.partStart[index];
            }
            long start = this.partStart[index];
            long end = this.partEnd[index];
            RandomAccessFile raf = null;
            Response response = null;
            Call call = null;
            boolean complete = false;
            try {
                Request request = request(this.url, "bytes=" + start + "-" + end);
                call = MediaProxy.this.http.newCall(request);
                call.timeout().timeout(15000L, TimeUnit.MILLISECONDS);
                MediaProxy.this.backgroundPrefetchCalls.add(call);
                synchronized (this) {
                    this.partCalls[index] = call;
                }
                response = call.execute();
                if (response.code() != 206 && response.code() != 200) {
                    return false;
                }
                String contentRange = response.header(HttpHeaders.CONTENT_RANGE);
                if (contentRange != null) {
                    int slash = contentRange.lastIndexOf(47);
                    if (slash >= 0 && slash < contentRange.length() - 1) {
                        try {
                            long total = Long.parseLong(contentRange.substring(slash + 1).trim());
                            if (total > 0L) {
                                this.total = total;
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }
                if (this.total <= 0L && response.code() == 200) {
                    String contentLength = response.header(HttpHeaders.CONTENT_LENGTH);
                    if (contentLength != null) {
                        try {
                            long total = Long.parseLong(contentLength.trim());
                            if (total > 0L) {
                                this.total = total;
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }
                ResponseBody body = response.body();
                if (body == null) {
                    return false;
                }
                InputStream in = body.byteStream();
                if (response.code() == 200 && start > 0L) {
                    MediaProxy.skipFully(in, start);
                }
                long want = (end - start) + 1L;
                raf = new RandomAccessFile(this.file, "rw");
                raf.seek(start);
                byte[] buffer = new byte[32768];
                long written = 0L;
                long reported = 0L;
                while (written < want) {
                    if (MediaProxy.this.backgroundPrefetchPaused) {
                        return false;
                    }
                    int read = in.read(buffer, 0, (int) Math.min((long) buffer.length, want - written));
                    if (read < 0) {
                        break;
                    }
                    if (read > 0) {
                        raf.write(buffer, 0, read);
                        written += (long) read;
                        NETWORK_BYTES.addAndGet(read);
                        if (written - reported >= 32768L || written >= want) {
                            reported = written;
                            synchronized (this) {
                                if (!MediaProxy.this.backgroundPrefetchPaused) {
                                    this.partProgress[index] = start + written;
                                    notifyAll();
                                }
                            }
                        }
                    }
                }
                complete = written == want || (this.total > 0L && start + written >= this.total);
                return complete;
            } catch (Throwable error) {
                String reason = error == null ? "" : String.valueOf(error.getMessage()).toLowerCase(Locale.ROOT);
                boolean canceled = reason.contains("socket closed") || reason.contains("cancel") || reason.contains("closed") || reason.contains("interrupt");
                if (!canceled && !MediaProxy.this.backgroundPrefetchPaused) {
                    Log.w(TAG, "background prefix failed " + this.key + " part=" + index, error);
                }
                return false;
            } finally {
                if (call != null) {
                    MediaProxy.this.backgroundPrefetchCalls.remove(call);
                }
                if (response != null) {
                    try {
                        response.close();
                    } catch (Throwable ignored) {
                    }
                }
                if (raf != null) {
                    try {
                        raf.close();
                    } catch (Throwable ignored) {
                    }
                }
                boolean restart;
                synchronized (this) {
                    if (this.partCalls[index] == call) {
                        this.partCalls[index] = null;
                    }
                    this.partRunning[index] = false;
                    if (complete) {
                        this.partDone[index] = true;
                        this.partProgress[index] = this.partEnd[index] + 1L;
                    } else {
                        this.partProgress[index] = this.partStart[index];
                    }
                    notifyAll();
                    restart = isRollingTrack();
                }
                if (restart) {
                    startPrefetch();
                }
            }
        }

        /* JADX INFO: Access modifiers changed from: private */
        /* JADX WARN: Bottom block not found for handler: all -> 0x01cc */
        /* JADX INFO: renamed from: downloadPart, reason: merged with bridge method [inline-methods] */
        /*
            Code decompiled incorrectly, please refer to instructions dump.
        */
        public void lambda$startPrefetch$0(int index) {
            touch();
            long start = this.partStart[index];
            long end = this.partEnd[index];
            RandomAccessFile raf = null;
            Response response = null;
            Call call = null;
            boolean complete = false;
            boolean canceled = false;
            boolean failed = false;
            if (!MediaProxy.this.isActiveTrack(this.key)) {
                boolean restart;
                synchronized (this) {
                    this.partRunning[index] = false;
                    notifyAll();
                    restart = isRollingTrack();
                }
                if (restart) {
                    startPrefetch();
                }
                return;
            }
            try {
                boolean alreadyDone;
                synchronized (this) {
                    alreadyDone = this.partDone[index];
                    if (alreadyDone) {
                        this.partRunning[index] = false;
                        notifyAll();
                    }
                }
                if (alreadyDone) {
                    if (isRollingTrack()) {
                        startPrefetch();
                    }
                    return;
                }
                Request request = request(this.url, "bytes=" + start + "-" + end);
                call = MediaProxy.this.http.newCall(request);
                call.timeout().timeout(20000L, TimeUnit.MILLISECONDS);
                synchronized (this) {
                    this.partCalls[index] = call;
                }
                response = call.execute();
                if (response.code() != 206 && response.code() != 200) {
                    failed = true;
                    return;
                }
                updateTotal(response);
                ResponseBody body = response.body();
                if (body == null) {
                    failed = true;
                    return;
                }
                InputStream in = body.byteStream();
                if (response.code() == 200 && start > 0) {
                    MediaProxy.skipFully(in, start);
                }
                long want = (end - start) + 1;
                raf = new RandomAccessFile(this.file, "rw");
                raf.seek(start);
                byte[] buffer = new byte[65536];
                long written = 0;
                long reported = 0;
                while (written < want) {
                    if (!MediaProxy.this.isActiveTrack(this.key)) {
                        canceled = true;
                        return;
                    }
                    int read = in.read(buffer, 0, (int) Math.min((long) buffer.length, want - written));
                    if (read < 0) {
                        failed = true;
                        break;
                    }
                    if (read != 0) {
                        raf.write(buffer, 0, read);
                        written += (long) read;
                        NETWORK_BYTES.addAndGet(read);
                        touch();
                        if (written - reported >= 32768L || written >= want) {
                            reported = written;
                            synchronized (this) {
                                this.partProgress[index] = start + written;
                                notifyAll();
                            }
                        }
                    }
                }
                if (!failed) {
                    complete = written == want
                            || (this.total > 0 && start + written >= this.total);
                }
                synchronized (this) {
                    this.partProgress[index] = start + written;
                    notifyAll();
                }
                if (complete) {
                    boolean allDone = false;
                    synchronized (this) {
                        this.partDone[index] = true;
                        allDone = true;
                        for (boolean value : this.partDone) {
                            if (!value) {
                                allDone = false;
                                break;
                            }
                        }
                        if (allDone) {
                            RandomAccessFile mark = null;
                            try {
                                mark = new RandomAccessFile(this.doneFile, "rw");
                                mark.setLength(0L);
                                mark.write((this.total + "\n" + this.key).getBytes(StandardCharsets.UTF_8));
                            } catch (Throwable ignored) {
                            } finally {
                                if (mark != null) {
                                    try {
                                        mark.close();
                                    } catch (Throwable ignored) {
                                    }
                                }
                            }
                        }
                        notifyAll();
                    }
                }
            } catch (Throwable error) {
                String reason = error == null ? "" : String.valueOf(error.getMessage()).toLowerCase(Locale.ROOT);
                canceled = call != null && call.isCanceled();
                canceled = canceled || reason.contains("socket closed") || reason.contains("cancel")
                        || reason.contains("closed") || reason.contains("interrupt");
                if (!canceled) {
                    failed = true;
                    if (MediaProxy.this.isActiveTrack(this.key)) {
                        Log.w(TAG, "local prefetch failed " + this.key + " part=" + index, error);
                    }
                }
            } finally {
                if (response != null) {
                    try {
                        response.close();
                    } catch (Throwable ignored) {
                    }
                }
                if (raf != null) {
                    try {
                        raf.close();
                    } catch (Throwable ignored) {
                    }
                }
                synchronized (this) {
                    if (this.partCalls[index] == call) {
                        this.partCalls[index] = null;
                    }
                    this.partRunning[index] = false;
                    notifyAll();
                }
                if (isRollingTrack() && !failed && (complete || canceled)) {
                    startPrefetch();
                }
            }
        }

        private void updateTotal(Response response) {
            String length;
            int slash;
            String contentRange = response.header(HttpHeaders.CONTENT_RANGE);
            if (contentRange != null && (slash = contentRange.lastIndexOf(47)) >= 0 && slash < contentRange.length() - 1) {
                try {
                    long value = Long.parseLong(contentRange.substring(slash + 1).trim());
                    if (value > 0) {
                        this.total = value;
                    }
                } catch (Throwable th) {
                }
            }
            if (this.total <= 0 && (length = response.header(HttpHeaders.CONTENT_LENGTH)) != null) {
                try {
                    long value2 = Long.parseLong(length);
                    if (value2 > 0) {
                        this.total = value2;
                    }
                } catch (Throwable th2) {
                }
            }
            if (this.total > 0L) {
                synchronized (this) {
                    notifyAll();
                }
            }
        }

        private boolean hasRunningPartsLocked() {
            int launch = Math.min(this.parts, BACKGROUND_PREFETCH_PARTS);
            for (int i = 0; i < this.parts; i++) {
                if (this.partRunning[i]) {
                    return true;
                }
            }
            return false;
        }

        boolean awaitPrefetchTotal(long timeoutMs) {
            long deadline = SystemClock.elapsedRealtime() + Math.max(50L, timeoutMs);
            synchronized (this) {
                while (this.total <= 0L && hasRunningPartsLocked()) {
                    long left = deadline - SystemClock.elapsedRealtime();
                    if (left <= 0L) {
                        break;
                    }
                    try {
                        wait(Math.min(left, 200L));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                return this.total > 0L;
            }
        }

        private void ensureTotal() {
            if (this.total > 0) {
                return;
            }
            synchronized (this) {
                if (this.total > 0) {
                    return;
                }
                Request head = request(this.url, null, true);
                try {
                    Call call = MediaProxy.this.http.newCall(head);
                    call.timeout().timeout(4000L, TimeUnit.MILLISECONDS);
                    Response response = call.execute();
                    try {
                        updateTotal(response);
                        if (response != null) {
                            response.close();
                        }
                    } catch (Throwable th) {
                        if (response != null) {
                            try {
                                response.close();
                            } catch (Throwable th2) {
                                th.addSuppressed(th2);
                            }
                        }
                        throw th;
                    }
                } catch (Throwable th3) {
                }
                if (this.total <= 0) {
                    Request probe = request(this.url, "bytes=0-0");
                    try {
                        Call call2 = MediaProxy.this.http.newCall(probe);
                        call2.timeout().timeout(4000L, TimeUnit.MILLISECONDS);
                        Response response2 = call2.execute();
                        try {
                            updateTotal(response2);
                            if (response2 != null) {
                                response2.close();
                            }
                        } catch (Throwable th4) {
                            if (response2 != null) {
                                try {
                                    response2.close();
                                } catch (Throwable th5) {
                                    th4.addSuppressed(th5);
                                }
                            }
                            throw th4;
                        }
                    } catch (Throwable th6) {
                    }
                }
            }
        }

        void serve(Socket client, String rangeHeader, boolean head) throws Exception {
            touch();
            long start = 0L;
            long end = -1L;
            boolean ranged = rangeHeader != null && rangeHeader.startsWith("bytes=");
            if (ranged) {
                String spec = rangeHeader.substring(6).split(",")[0].trim();
                int dash = spec.indexOf('-');
                if (dash < 0) {
                    MediaProxy.sendError(client, 416, "Bad Range");
                    return;
                }
                String left = spec.substring(0, dash).trim();
                String right = spec.substring(dash + 1).trim();
                if (left.isEmpty()) {
                    if (this.total <= 0L) {
                        try {
                            ensureTotal();
                        } catch (Throwable ignored) {
                        }
                    }
                    if (this.total <= 0L) {
                        MediaProxy.sendError(client, 416, "Bad Range");
                        return;
                    }
                    try {
                        long suffix = Long.parseLong(right);
                        start = Math.max(0L, this.total - suffix);
                        end = this.total - 1L;
                    } catch (Throwable ignored) {
                        MediaProxy.sendError(client, 416, "Bad Range");
                        return;
                    }
                } else {
                    try {
                        start = Long.parseLong(left);
                        if (!right.isEmpty()) {
                            end = Long.parseLong(right);
                        }
                    } catch (Throwable ignored) {
                        MediaProxy.sendError(client, 416, "Bad Range");
                        return;
                    }
                }
            }
            if (this.total <= 0L) {
                if (end >= 0L) {
                    // Do not hold the first media request behind a slow CDN
                    // response header. If a background prefetch is already in
                    // flight give it 120ms to reveal the length, then serve the
                    // exact range directly upstream.
                    awaitPrefetchTotal(120L);
                    if (this.total <= 0L) {
                        if (start < 0L || end < start) {
                            MediaProxy.sendError(client, 416, "Bad Range");
                            return;
                        }
                        serveUpstream(client, start, end, head);
                        return;
                    }
                } else {
                    awaitPrefetchTotal(150L);
                    if (this.total <= 0L) {
                        ensureTotal();
                    }
                }
            }
            if (this.total <= 0L) {
                if (end >= 0L && start >= 0L && end >= start) {
                    serveUpstream(client, start, end, head);
                    return;
                }
                MediaProxy.sendError(client, 502, "No Total");
                return;
            }
            if (end < 0L) {
                end = this.total - 1L;
            }
            if (start < 0L || start >= this.total || end < start) {
                MediaProxy.sendError(client, 416, "Range Not Satisfiable");
                return;
            }
            end = Math.min(end, this.total - 1L);
            if (start < this.targetBytes) {
                if (coveredByProgress(start, end)) {
                    serveFile(client, start, end, head);
                    return;
                }
                int firstIndex = partIndexFor(start);
                if (!head && servePrefixParts(client, start, end)) {
                    return;
                }
                if (!head && firstIndex >= 0 && isForegroundTrack(this.key)) {
                    cancelPartCallsFrom(firstIndex);
                }
                serveUpstream(client, start, end, head);
                return;
            }
            serveRolling(client, start, end, head);
        }

        private boolean rollingCovers(long start, long end) {
            if (start < 0L || end < start) {
                return false;
            }
            long chunk = rollingChunkSize();
            long first = start / chunk;
            long last = end / chunk;
            for (long index = first; index <= last; index++) {
                long chunkEnd = Math.min(end, ((index + 1L) * chunk) - 1L);
                if (this.rollingDone.contains(Long.valueOf(index))) {
                    continue;
                }
                Long progress = this.rollingProgress.get(Long.valueOf(index));
                if (progress == null || progress.longValue() <= chunkEnd) {
                    return false;
                }
            }
            return true;
        }

        private void serveRolling(Socket client, long start, long end, boolean head) throws Exception {
            if (!isRollingTrack()) {
                serveUpstream(client, start, end, head);
                return;
            }
            long length = (end - start) + 1L;
            long rollChunk = rollingChunkSize();
            long rollIndex = start / rollChunk;
            if (!rollingReady(rollIndex, start)) {
                // The player's current chunk has no cached byte yet. Never wait
                // for lookahead: free the prefetch connection and go straight
                // to the CDN for this exact range.
                if (!head && length > 65536L && isForegroundTrack(this.key)) {
                    cancelRolling();
                }
                serveUpstream(client, start, end, head);
                return;
            }
            if (rollingCovers(start, end)) {
                serveFile(client, start, end, head);
                if (!head) {
                    kickRolling(end + 1L);
                }
                return;
            }
            if (head) {
                serveUpstream(client, start, end, head);
                return;
            }
            kickRolling(start);
            OutputStream out = client.getOutputStream();
            String headers = "HTTP/1.1 206 Partial Content\r\nContent-Type: " + this.contentType + "\r\nContent-Length: " + length + "\r\nContent-Range: bytes " + start + "-" + end + "/" + this.total + "\r\nAccept-Ranges: bytes\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n";
            out.write(headers.getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
            RandomAccessFile raf = null;
            try {
                raf = new RandomAccessFile(this.file, "r");
                byte[] buffer = new byte[65536];
                long position = start;
                long lastPumpIndex = -1L;
                long lastFlushAt = SystemClock.elapsedRealtime();
                while (position <= end) {
                    long index = position / rollChunk;
                    long ready = rollingReadyEnd(index);
                    if (ready <= position) {
                        awaitRollingData(position, 220L);
                        ready = rollingReadyEnd(index);
                        if (ready <= position) {
                            if (isForegroundTrack(this.key)) {
                                cancelRolling();
                            }
                            streamUpstreamRange(out, position, end);
                            out.flush();
                            return;
                        }
                    }
                    long target = Math.min(end, ready - 1L);
                    raf.seek(position);
                    long left = (target - position) + 1L;
                    boolean shortRead = false;
                    while (left > 0L) {
                        int read = raf.read(buffer, 0, (int) Math.min((long) buffer.length, left));
                        if (read < 0) {
                            shortRead = true;
                            break;
                        }
                        out.write(buffer, 0, read);
                        left -= read;
                        position += read;
                    }
                    if (shortRead) {
                        if (isForegroundTrack(this.key)) {
                            cancelRolling();
                        }
                        streamUpstreamRange(out, position, end);
                        out.flush();
                        return;
                    }
                    long now = SystemClock.elapsedRealtime();
                    if (now - lastFlushAt >= 200L) {
                        out.flush();
                        lastFlushAt = now;
                    }
                    long nextIndex = position / rollChunk;
                    if (nextIndex != lastPumpIndex) {
                        lastPumpIndex = nextIndex;
                        kickRolling(position);
                    }
                }
                out.flush();
            } finally {
                if (raf != null) {
                    try {
                        raf.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }

        private int partIndexFor(long position) {
            for (int i = 0; i < this.parts; i++) {
                if (position >= this.partStart[i] && position <= this.partEnd[i]) {
                    return i;
                }
            }
            return -1;
        }

        private boolean servePrefixParts(Socket client, long start, long end) throws Exception {
            int firstIndex = partIndexFor(start);
            if (firstIndex < 0) {
                return false;
            }
            boolean ready;
            synchronized (this) {
                ready = this.partDone[firstIndex] || this.partProgress[firstIndex] > start;
            }
            if (!ready) {
                return false;
            }
            long length = (end - start) + 1L;
            OutputStream out = client.getOutputStream();
            String headers = "HTTP/1.1 206 Partial Content\r\nContent-Type: " + this.contentType + "\r\nContent-Length: " + length + "\r\nContent-Range: bytes " + start + "-" + end + "/" + this.total + "\r\nAccept-Ranges: bytes\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n";
            out.write(headers.getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
            RandomAccessFile raf = null;
            try {
                raf = new RandomAccessFile(this.file, "r");
                byte[] buffer = new byte[65536];
                long position = start;
                long lastFlushAt = SystemClock.elapsedRealtime();
                while (position <= end) {
                    if (position >= this.targetBytes) {
                        if (isForegroundTrack(this.key)) {
                            cancelRolling();
                        }
                        streamUpstreamRange(out, position, end);
                        out.flush();
                        return true;
                    }
                    int index = partIndexFor(position);
                    if (index < 0) {
                        streamUpstreamRange(out, position, end);
                        out.flush();
                        return true;
                    }
                    long readyEnd = position;
                    synchronized (this) {
                        long waitDeadline = SystemClock.elapsedRealtime() + 220L;
                        while (true) {
                            if (this.partDone[index]) {
                                readyEnd = this.partEnd[index] + 1L;
                                break;
                            }
                            long progress = this.partProgress[index];
                            if (progress > position) {
                                readyEnd = progress;
                                break;
                            }
                            if (!this.partRunning[index]) {
                                readyEnd = progress;
                                break;
                            }
                            long left = waitDeadline - SystemClock.elapsedRealtime();
                            if (left <= 0L) {
                                readyEnd = progress;
                                break;
                            }
                            try {
                                wait(Math.min(left, 80L));
                            } catch (InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                                readyEnd = progress;
                                break;
                            }
                        }
                    }
                    if (readyEnd <= position) {
                        if (isForegroundTrack(this.key)) {
                            cancelPartCallsFrom(index);
                        }
                        streamUpstreamRange(out, position, end);
                        out.flush();
                        return true;
                    }
                    long target = Math.min(end, readyEnd - 1L);
                    raf.seek(position);
                    long left = (target - position) + 1L;
                    boolean shortRead = false;
                    while (left > 0L) {
                        int read = raf.read(buffer, 0, (int) Math.min((long) buffer.length, left));
                        if (read < 0) {
                            shortRead = true;
                            break;
                        }
                        out.write(buffer, 0, read);
                        left -= read;
                        position += read;
                    }
                    if (shortRead) {
                        if (isForegroundTrack(this.key)) {
                            cancelPartCallsFrom(index);
                        }
                        streamUpstreamRange(out, position, end);
                        out.flush();
                        return true;
                    }
                    long now = SystemClock.elapsedRealtime();
                    if (now - lastFlushAt >= 200L) {
                        out.flush();
                        lastFlushAt = now;
                    }
                }
                out.flush();
                return true;
            } finally {
                if (raf != null) {
                    try {
                        raf.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }

        private boolean streamUpstreamRange(OutputStream out, long start, long end) {
            Response response = null;
            try {
                Request req = request(this.url, "bytes=" + start + "-" + end);
                Call call = MediaProxy.this.http.newCall(req);
                call.timeout().timeout(30000L, TimeUnit.MILLISECONDS);
                response = call.execute();
                if (response.code() != 206 && response.code() != 200) {
                    return false;
                }
                ResponseBody body = response.body();
                if (body == null) {
                    return false;
                }
                InputStream in = body.byteStream();
                if (response.code() == 200 && start > 0L) {
                    MediaProxy.skipFully(in, start);
                }
                long want = (end - start) + 1L;
                long totalRead = 0L;
                byte[] buffer = new byte[65536];
                while (totalRead < want) {
                    int read = in.read(buffer, 0, (int) Math.min((long) buffer.length, want - totalRead));
                    if (read < 0) {
                        break;
                    }
                    if (read > 0) {
                        out.write(buffer, 0, read);
                        totalRead += (long) read;
                        NETWORK_BYTES.addAndGet(read);
                    }
                }
                out.flush();
                return totalRead == want;
            } catch (Throwable ignored) {
                return false;
            } finally {
                if (response != null) {
                    try {
                        response.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }

        private boolean coveredByProgress(long start, long end) {
            if (start < 0L || end < start || end >= this.targetBytes) {
                return false;
            }
            int first = -1;
            int last = -1;
            for (int i = 0; i < this.parts; i++) {
                if (start >= this.partStart[i] && start <= this.partEnd[i]) {
                    first = i;
                }
                if (end >= this.partStart[i] && end <= this.partEnd[i]) {
                    last = i;
                }
            }
            if (first < 0 || last < first) {
                return false;
            }
            synchronized (this) {
                for (int i = first; i <= last; i++) {
                    long need = Math.min(end, this.partEnd[i]);
                    if (this.partDone[i]) {
                        continue;
                    }
                    if (this.partProgress[i] <= need) {
                        return false;
                    }
                }
                return true;
            }
        }

        private boolean coveredByPrefetch(long start, long end) {
            if (end >= this.targetBytes) {
                return false;
            }
            int first = -1;
            int last = -1;
            for (int i = 0; i < this.parts; i++) {
                if (start >= this.partStart[i] && start <= this.partEnd[i]) {
                    first = i;
                }
                if (end >= this.partStart[i] && end <= this.partEnd[i]) {
                    last = i;
                }
            }
            if (first < 0 || last < first) {
                return false;
            }
            synchronized (this) {
                for (int i2 = first; i2 <= last; i2++) {
                    if (!this.partDone[i2]) {
                        return false;
                    }
                }
                return true;
            }
        }

        private boolean awaitParts(long start, long end, long timeoutMs) {
            if (end >= this.targetBytes) {
                return false;
            }
            int first = -1;
            int last = -1;
            for (int i = 0; i < this.parts; i++) {
                if (start >= this.partStart[i] && start <= this.partEnd[i]) {
                    first = i;
                }
                if (end >= this.partStart[i] && end <= this.partEnd[i]) {
                    last = i;
                }
            }
            if (first < 0 || last < first) {
                return false;
            }
            long deadline = SystemClock.elapsedRealtime() + Math.max(100L, timeoutMs);
            synchronized (this) {
                while (true) {
                    boolean all = true;
                    for (int i2 = first; i2 <= last; i2++) {
                        if (!this.partDone[i2]) {
                            all = false;
                            break;
                        }
                    }
                    if (all) {
                        return true;
                    }
                    long left = deadline - SystemClock.elapsedRealtime();
                    if (left <= 0L) {
                        return false;
                    }
                    try {
                        wait(Math.min(left, 200L));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return false;
                    }
                }
            }
        }

        private void serveFile(Socket client, long start, long end, boolean head) throws Exception {
            int read;
            if (!this.file.exists() || this.file.length() < end + 1) {
                serveUpstream(client, start, end, head);
                return;
            }
            long length = (end - start) + 1;
            OutputStream out = client.getOutputStream();
            String headers = "HTTP/1.1 206 Partial Content\r\nContent-Type: " + this.contentType + "\r\nContent-Length: " + length + "\r\nContent-Range: bytes " + start + "-" + end + "/" + this.total + "\r\nAccept-Ranges: bytes\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n";
            out.write(headers.getBytes(StandardCharsets.ISO_8859_1));
            if (head) {
                out.flush();
                return;
            }
            RandomAccessFile raf = null;
            try {
                raf = new RandomAccessFile(this.file, "r");
                raf.seek(start);
                byte[] buffer = new byte[65536];
                long left = length;
                while (left > 0 && (read = raf.read(buffer, 0, (int) Math.min(buffer.length, left))) >= 0) {
                    out.write(buffer, 0, read);
                    left -= (long) read;
                }
                out.flush();
                try {
                    raf.close();
                } catch (Throwable th) {
                }
            } catch (Throwable th2) {
                if (raf != null) {
                    try {
                        raf.close();
                        throw th2;
                    } catch (Throwable th3) {
                        throw th2;
                    }
                }
                throw th2;
            }
        }

        private void serveUpstream(Socket client, long start, long end, boolean head) throws Exception {
            Response response = null;
            boolean counted = false;
            for (int attempt = 0; attempt < 3 && response == null; attempt++) {
                Request request = request(this.url, "bytes=" + start + "-" + end);
                Call call = MediaProxy.this.http.newCall(request);
                call.timeout().timeout(C.DEFAULT_SEEK_FORWARD_INCREMENT_MS, TimeUnit.MILLISECONDS);
                try {
                    Response value = call.execute();
                    if (value.code() == 206 || value.code() == 200) {
                        response = value;
                    } else {
                        int code = value.code();
                        value.close();
                        if (code < 500) {
                            MediaProxy.sendError(client, 502, "Upstream " + code);
                            return;
                        }
                    }
                } catch (Throwable th) {
                    MediaProxy.this.http.connectionPool().evictAll();
                }
                if (response == null && attempt < 2) {
                    Thread.sleep(((long) (attempt + 1)) * 150);
                }
            }
            if (response == null) {
                MediaProxy.sendError(client, 502, "Upstream unavailable");
                return;
            }
            try {
                if (response.code() != 206 && response.code() != 200) {
                    MediaProxy.sendError(client, 502, "Upstream " + response.code());
                    return;
                }
                updateTotal(response);
                if (this.total <= 0) {
                    this.total = end + 1;
                }
                ResponseBody body = response.body();
                if (body == null) {
                    MediaProxy.sendError(client, 502, "Empty");
                    return;
                }
                ACTIVE_UPSTREAMS.incrementAndGet();
                counted = true;
                long length = (end - start) + 1;
                OutputStream out = client.getOutputStream();
                String headers = "HTTP/1.1 206 Partial Content\r\nContent-Type: " + this.contentType + "\r\nContent-Length: " + length + "\r\nContent-Range: bytes " + start + "-" + end + "/" + this.total + "\r\nAccept-Ranges: bytes\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n";
                out.write(headers.getBytes(StandardCharsets.ISO_8859_1));
                if (head) {
                    out.flush();
                    return;
                }
                InputStream in = body.byteStream();
                if (response.code() == 200 && start > 0) {
                    MediaProxy.skipFully(in, start);
                }
                byte[] buffer = new byte[65536];
                long left = length;
                while (left > 0) {
                    ResponseBody body2 = body;
                    int read = in.read(buffer, 0, (int) Math.min(buffer.length, left));
                    if (read < 0) {
                        break;
                    }
                    out.write(buffer, 0, read);
                    left -= (long) read;
                    NETWORK_BYTES.addAndGet(read);
                    body = body2;
                }
                out.flush();
            } finally {
                if (counted) {
                    ACTIVE_UPSTREAMS.decrementAndGet();
                }
                response.close();
            }
        }

        private Request request(String target, String range) {
            return request(target, range, false);
        }

        private Request request(String target, String range, boolean head) {
            Request.Builder builder = new Request.Builder().url(target);
            if (head) {
                builder.head();
            } else {
                builder.get();
            }
            for (Map.Entry<String, String> entry : this.headers.entrySet()) {
                builder.header(entry.getKey(), entry.getValue());
            }
            builder.header(HttpHeaders.ACCEPT_ENCODING, "identity");
            if (range != null) {
                builder.header(HttpHeaders.RANGE, range);
            }
            return builder.build();
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static void skipFully(InputStream in, long count) throws Exception {
        long left = count;
        while (left > 0) {
            long skipped = in.skip(left);
            if (skipped <= 0) {
                if (in.read() < 0) {
                    return;
                } else {
                    skipped = 1;
                }
            }
            left -= skipped;
        }
    }

    private static final class Sidx {
        final long firstOffset;
        final int initLength;
        final double maxDuration;
        final List<Segment> segments;

        static final class Segment {
            final double duration;
            final long offset;
            final long size;

            Segment(long offset, long size, double duration) {
                this.offset = offset;
                this.size = size;
                this.duration = duration;
            }
        }

        Sidx(int initLength, long firstOffset, List<Segment> segments, double maxDuration) {
            this.initLength = initLength;
            this.firstOffset = firstOffset;
            this.segments = segments;
            this.maxDuration = maxDuration;
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static long be16(byte[] data, int offset) {
        return (((long) (data[offset] & 255)) << 8) | ((long) (data[offset + 1] & 255));
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static long be32(byte[] data, int offset) {
        return (((long) (data[offset] & 255)) << 24) | (((long) (data[offset + 1] & 255)) << 16) | (((long) (data[offset + 2] & 255)) << 8) | ((long) (data[offset + 3] & 255));
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static long be64(byte[] data, int offset) {
        return (be32(data, offset) << 32) | (be32(data, offset + 4) & 4294967295L);
    }
}
