package com.biibiagent.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.Log;
import android.util.LruCache;
import android.util.TypedValue;
import android.widget.FrameLayout;
import androidx.core.os.EnvironmentCompat;
import androidx.core.view.ViewCompat;
import androidx.media3.common.C;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class DanmakuView extends FrameLayout {
    private static final int MAX_ACTIVE = 36;
    private final List<Active> active;
    private final BiliApi api;
    private float areaFraction;
    private long cid;
    private final Context context;
    private boolean destroyed;
    private boolean enabled;
    private String errorMessage;
    private boolean errorShowing;
    private final BiliExtras extras;
    private int failureCount;
    private final List<Item> items;
    private final List<Long> laneFreeAt;
    private long activePausedAt;
    private long lastPositionMs;
    private long loadStartedAt;
    private int loadToken;
    private final Runnable loadWatchdog;
    private boolean loaded;
    private long loadingCid;
    private boolean loggedSpawn;
    private Runnable onEmpty;
    private ErrorListener onError;
    private Runnable onRecover;
    private TraceListener onTrace;
    private float opacity;
    private boolean playing;
    private final Paint paint;
    private final Paint bitmapPaint;
    private final TextPaint measurePaint;
    private final LruCache<String, Bitmap> textureCache;
    private final float texturePad;
    private final ExecutorService pool;
    private long positionMs;
    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener;
    private boolean requestInFlight;
    private Runnable retryRunnable;
    private int spawnIndex;
    private float speedFactor;
    private float textSizePercent;
    private int fontWeight;
    private final Runnable ticker;
    private boolean ticking;

    interface ErrorListener {
        void onError(String str);
    }

    interface TraceListener {
        void onTrace(String str);
    }

    /* JADX INFO: Access modifiers changed from: private */
    static final class Item {
        int color;
        boolean spawned;
        String text;
        double time;

        private Item() {
        }
    }

    private static final class Active {
        Bitmap bitmap;
        float laneY;
        float speed;
        long startedAt;
        float width;
        float x;

        private Active() {
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$0(SharedPreferences sharedPreferences, String key) {
        final DanmakuView f$0 = DanmakuView.this;
        if (key == null || key.startsWith("danmaku_")) {
            applyStoredSettings();
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$1() {
        final DanmakuView f$0 = DanmakuView.this;
        if (destroyed() || this.loaded || this.cid <= 0 || !this.enabled || this.errorShowing) {
            return;
        }
        this.errorShowing = true;
        this.errorMessage = "弹幕加载超时：12 秒内没有收到任何数据";
        trace("等待 12 秒仍无响应");
        if (this.onError != null) {
            this.onError.onError(this.errorMessage);
        }
    }

    DanmakuView(Context context, BiliApi api, BiliExtras extras) {
        super(context);
        this.pool = Executors.newSingleThreadExecutor();
        this.paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        this.bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        this.measurePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        this.textureCache = new LruCache<String, Bitmap>(6 * 1024 * 1024) {
            /* JADX INFO: Access modifiers changed from: protected */
            @Override // android.util.LruCache
            public int sizeOf(String key, Bitmap value) {
                return value.getAllocationByteCount();
            }
        };
        this.texturePad = NativeTheme.dp(context, 3.0f);
        this.paint.setTypeface(NativeTheme.bodyTypeface());
        this.paint.setShadowLayer(NativeTheme.dp(context, 2.0f), NativeTheme.dp(context, 1.0f), NativeTheme.dp(context, 1.0f), 0x99000000);
        this.measurePaint.setTypeface(NativeTheme.bodyTypeface());
        this.items = new ArrayList();
        this.active = new ArrayList();
        this.cid = 0L;
        this.loadingCid = 0L;
        this.positionMs = 0L;
        this.lastPositionMs = 0L;
        this.activePausedAt = 0L;
        this.spawnIndex = 0;
        this.laneFreeAt = new ArrayList();
        this.loadToken = 0;
        this.loadStartedAt = 0L;
        this.failureCount = 0;
        this.requestInFlight = false;
        this.errorShowing = false;
        this.errorMessage = "";
        this.enabled = true;
        this.textSizePercent = 100.0f;
        this.opacity = 0.88f;
        this.speedFactor = 1.0f;
        this.areaFraction = 0.8f;
        this.prefListener = new SharedPreferences.OnSharedPreferenceChangeListener() {
        final DanmakuView f$0 = DanmakuView.this; // from class: com.biibiagent.app.DanmakuView$$ExternalSyntheticLambda0
            @Override // android.content.SharedPreferences.OnSharedPreferenceChangeListener
            public final void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String str) {
                this.f$0.lambda$new$0(sharedPreferences, str);
            }
        };
        this.loaded = false;
        this.playing = false;
        this.ticking = false;
        this.destroyed = false;
        this.loggedSpawn = false;
        this.loadWatchdog = new Runnable() {
        final DanmakuView f$0 = DanmakuView.this; // from class: com.biibiagent.app.DanmakuView$$ExternalSyntheticLambda1
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$new$1();
            }
        };
        this.ticker = new Runnable() {
        final DanmakuView f$0 = DanmakuView.this; // from class: com.biibiagent.app.DanmakuView$$ExternalSyntheticLambda2
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.tick();
            }
        };
        this.context = context;
        this.api = api;
        this.extras = extras;
        setClipChildren(true);
        setWillNotDraw(false);
        setClickable(false);
        applyStoredSettings();
        NativeTheme.prefs(context).registerOnSharedPreferenceChangeListener(this.prefListener);
    }

    private void applyStoredSettings() {
        this.textSizePercent = DanmakuSettings.size(this.context);
        this.opacity = Math.max(0.1f, Math.min(1.0f, DanmakuSettings.opacity(this.context) / 100.0f));
        this.speedFactor = Math.max(0.5f, Math.min(2.0f, DanmakuSettings.speed(this.context) / 100.0f));
        this.areaFraction = Math.max(0.05f, Math.min(1.0f, DanmakuSettings.area(this.context) / 100.0f));
        int weight = DanmakuSettings.weight(this.context);
        if (weight != this.fontWeight) {
            this.fontWeight = weight;
            if (this.textureCache != null) {
                this.textureCache.evictAll();
            }
        }
        Typeface typeface = typefaceForWeight(this.fontWeight);
        this.paint.setTypeface(typeface);
        this.measurePaint.setTypeface(typeface);
    }

    private static Typeface typefaceForWeight(int weight) {
        if (weight == DanmakuSettings.WEIGHT_THIN) {
            return NativeTheme.lightTypeface();
        }
        if (weight == DanmakuSettings.WEIGHT_BOLD) {
            return NativeTheme.boldTypeface();
        }
        return NativeTheme.bodyTypeface();
    }

    @Override // android.view.ViewGroup, android.view.View
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!this.loaded && this.cid > 0 && !this.requestInFlight && this.retryRunnable == null) {
            retry();
        }
        if (!this.loaded || !this.enabled || !this.playing) {
            return;
        }
        if (this.activePausedAt > 0L) {
            long now = System.currentTimeMillis();
            long pausedFor = Math.max(0L, now - this.activePausedAt);
            for (Active active : this.active) {
                active.startedAt += pausedFor;
            }
            this.activePausedAt = 0L;
        }
        startTicker();
    }

    @Override // android.view.ViewGroup, android.view.View
    protected void onDetachedFromWindow() {
        if (this.playing) {
            this.activePausedAt = System.currentTimeMillis();
        }
        removeCallbacks(this.ticker);
        this.ticking = false;
        if (this.retryRunnable != null) {
            removeCallbacks(this.retryRunnable);
            this.retryRunnable = null;
        }
        removeCallbacks(this.loadWatchdog);
        super.onDetachedFromWindow();
    }

    void setOnError(ErrorListener value) {
        this.onError = value;
    }

    void setOnRecover(Runnable value) {
        this.onRecover = value;
    }

    void setOnEmpty(Runnable value) {
        this.onEmpty = value;
    }

    boolean hasItems() {
        return !this.items.isEmpty();
    }

    void setOnTrace(TraceListener value) {
        this.onTrace = value;
    }

    private void trace(String message) {
        if (this.onTrace != null) {
            this.onTrace.onTrace(message);
        }
    }

    void retry() {
        if (this.cid <= 0) {
            return;
        }
        if (this.retryRunnable != null) {
            removeCallbacks(this.retryRunnable);
            this.retryRunnable = null;
        }
        this.requestInFlight = false;
        this.loaded = false;
        this.loadingCid = 0L;
        this.errorShowing = false;
        load(this.cid);
    }

    void load(long cid) {
        if (cid <= 0) {
            this.cid = 0L;
            this.loadingCid = 0L;
            this.loadToken++;
            this.loaded = false;
            this.items.clear();
            reset();
            removeCallbacks(this.ticker);
            this.ticking = false;
            if (this.retryRunnable != null) {
                removeCallbacks(this.retryRunnable);
                this.retryRunnable = null;
            }
            this.failureCount = 0;
            this.errorShowing = false;
            removeCallbacks(this.loadWatchdog);
            if (this.onRecover != null) {
                this.onRecover.run();
            }
            Log.i("BiiBiiAgent", "danmaku cleared");
            return;
        }
        if (cid == this.cid && (this.loaded || this.loadingCid == cid)) {
            return;
        }
        this.cid = cid;
        this.loadingCid = cid;
        this.loadToken++;
        this.loaded = false;
        this.items.clear();
        reset();
        removeCallbacks(this.ticker);
        this.ticking = false;
        if (this.retryRunnable != null) {
            removeCallbacks(this.retryRunnable);
            this.retryRunnable = null;
        }
        this.failureCount = 0;
        this.loadStartedAt = System.currentTimeMillis();
        this.errorShowing = false;
        this.requestInFlight = false;
        this.loggedSpawn = false;
        removeCallbacks(this.loadWatchdog);
        postDelayed(this.loadWatchdog, 12000L);
        if (this.onRecover != null) {
            this.onRecover.run();
        }
        Log.i("BiiBiiAgent", "danmaku load cid=" + cid + " token=" + this.loadToken);
        trace("开始加载弹幕 CID=" + cid);
        loadAttempt(cid, this.loadToken, 0);
    }

    private void loadAttempt(final long targetCid, final int token, final int attempt) {
        this.requestInFlight = true;
        trace("发送弹幕请求（第 " + (attempt + 1) + " 次）");
        this.pool.execute(new Runnable() {
        final DanmakuView f$0 = DanmakuView.this; // from class: com.biibiagent.app.DanmakuView$$ExternalSyntheticLambda3
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$loadAttempt$4(targetCid, token, attempt);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$loadAttempt$4(final long targetCid, final int token, final int attempt) {
        final JSONObject result = this.api.danmaku(targetCid);
        post(new Runnable() {
        final DanmakuView f$0 = DanmakuView.this; // from class: com.biibiagent.app.DanmakuView$$ExternalSyntheticLambda6
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$loadAttempt$3(targetCid, token, result, attempt);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$loadAttempt$3(long targetCid, int token, JSONObject result, int attempt) {
        if (this.cid != targetCid || this.loadToken != token || destroyed()) {
            return;
        }
        this.requestInFlight = false;
        boolean requestOk = result != null && result.optBoolean("ok", false);
        DanmakuViewIA danmakuViewIA = null;
        JSONArray array = requestOk ? result.optJSONArray("items") : null;
        int count = 0;
        if (array != null) {
            List<Item> parsed = new ArrayList<>();
            int i = 0;
            while (i < array.length()) {
                JSONObject row = array.optJSONObject(i);
                if (row != null) {
                    Item item = new Item();
                    item.time = row.optDouble("t", 0.0d);
                    item.text = row.optString("text", "");
                    item.color = row.optInt("color", ViewCompat.MEASURED_SIZE_MASK);
                    if (!item.text.isEmpty()) {
                        parsed.add(item);
                        count++;
                    }
                }
                i++;
                danmakuViewIA = null;
            }
            if (count > 0) {
                this.items.clear();
                this.items.addAll(parsed);
                this.items.sort(new Comparator() {
        final DanmakuView f$0 = DanmakuView.this; // from class: com.biibiagent.app.DanmakuView$$ExternalSyntheticLambda7
                    @Override // java.util.Comparator
                    public final int compare(Object obj, Object obj2) {
                        return Double.compare(((DanmakuView.Item) obj).time, ((DanmakuView.Item) obj2).time);
                    }
                });
            }
        }
        removeCallbacks(this.loadWatchdog);
        if (requestOk) {
            int rawCount = array == null ? 0 : array.length();
            trace("服务器返回原始弹幕 " + rawCount + " 条");
            trace("解析后可用弹幕 " + count + " 条");
            if (count != 0 || attempt != 0 || (array != null && array.length() != 0)) {
                Log.i("BiiBiiAgent", "danmaku cid=" + targetCid + " items=" + count);
                this.loaded = true;
                this.loadingCid = 0L;
                this.failureCount = 0;
                if (this.retryRunnable != null) {
                    removeCallbacks(this.retryRunnable);
                    this.retryRunnable = null;
                }
                reset();
                this.spawnIndex = lowerBound(this.positionMs);
                if (count == 0) {
                    this.errorShowing = false;
                    this.errorMessage = null;
                    if (this.onRecover != null) {
                        this.onRecover.run();
                    }
                    if (array == null || array.length() != 0) {
                        this.errorShowing = true;
                        this.errorMessage = "弹幕未显示：接口返回成功，但弹幕数据解析失败";
                        trace(this.errorMessage);
                        if (this.enabled && this.onError != null) {
                            this.onError.onError(this.errorMessage);
                        }
                    } else {
                        trace("弹幕加载完成：该视频没有弹幕");
                        if (this.onEmpty != null) {
                            this.onEmpty.run();
                        }
                    }
                } else {
                    this.errorShowing = false;
                    if (this.onRecover != null) {
                        this.onRecover.run();
                    }
                }
                trace("弹幕加载完成，共 " + count + " 条");
                if (!this.enabled || !this.playing) {
                    return;
                }
                startTicker();
                return;
            }
            Log.i("BiiBiiAgent", "danmaku cid=" + targetCid + " empty, retrying");
            trace("返回空数据，正在二次确认");
            scheduleRetry(targetCid, token, attempt + 1);
            return;
        }
        int rawCount2 = this.failureCount;
        this.failureCount = rawCount2 + 1;
        Log.i("BiiBiiAgent", "danmaku cid=" + targetCid + " failed attempt=" + attempt + " tries=" + this.failureCount);
        long elapsed = System.currentTimeMillis() - this.loadStartedAt;
        String detail = result == null ? EnvironmentCompat.MEDIA_UNKNOWN : result.optString("error", "接口请求失败");
        trace("请求失败：" + detail);
        if (this.enabled && !this.errorShowing && this.failureCount >= 2 && elapsed >= 6000 && isAttachedToWindow()) {
            this.errorShowing = true;
            this.errorMessage = "弹幕加载失败：" + detail;
            if (this.onError != null) {
                this.onError.onError(this.errorMessage);
            }
        }
        scheduleRetry(targetCid, token, attempt + 1);
    }

    private void scheduleRetry(final long targetCid, final int token, final int attempt) {
        if (this.retryRunnable != null) {
            removeCallbacks(this.retryRunnable);
        }
        long delay = retryDelay();
        trace("等待 " + (delay / 1000.0f) + " 秒后重试");
        this.retryRunnable = new Runnable() {
        final DanmakuView f$0 = DanmakuView.this; // from class: com.biibiagent.app.DanmakuView$$ExternalSyntheticLambda5
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$scheduleRetry$5(targetCid, token, attempt);
            }
        };
        postDelayed(this.retryRunnable, delay);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$scheduleRetry$5(long targetCid, int token, int attempt) {
        if (this.cid != targetCid || this.loadToken != token || destroyed() || !this.enabled) {
            return;
        }
        this.retryRunnable = null;
        loadAttempt(targetCid, token, attempt);
    }

    private long retryDelay() {
        switch (this.failureCount) {
            case 0:
            case 1:
                return 600L;
            case 2:
                return 1200L;
            case 3:
                return 2500L;
            case 4:
                return 4000L;
            default:
                return 8000L;
        }
    }

    private boolean destroyed() {
        return this.destroyed;
    }

    void setPosition(long ms) {
        if (ms < 0) {
            ms = 0;
        }
        if (Math.abs(ms - this.lastPositionMs) > C.DEFAULT_MAX_SEEK_TO_PREVIOUS_POSITION_MS) {
            seekTo(ms);
            return;
        }
        this.positionMs = ms;
        this.lastPositionMs = ms;
        if (!this.loaded || !this.enabled || !this.playing) {
            return;
        }
        startTicker();
    }

    void seekTo(long ms) {
        if (ms < 0) {
            ms = 0;
        }
        this.positionMs = ms;
        this.lastPositionMs = ms;
        clearActive();
        this.spawnIndex = lowerBound(ms - 100);
        if (!this.loaded || !this.enabled || !this.playing || !isAttachedToWindow()) {
            return;
        }
        startTicker();
    }

    void setPlaying(boolean value, long ms) {
        if (ms < 0) {
            ms = 0;
        }
        if (value) {
            if (!this.playing) {
                this.playing = true;
                long now = System.currentTimeMillis();
                if (this.activePausedAt > 0L) {
                    long pausedFor = Math.max(0L, now - this.activePausedAt);
                    for (Active active : this.active) {
                        active.startedAt += pausedFor;
                    }
                    this.activePausedAt = 0L;
                }
                if (this.lastPositionMs > 0L && Math.abs(ms - this.lastPositionMs) > 3000L) {
                    clearActive();
                }
                this.positionMs = ms;
                this.lastPositionMs = ms;
                this.spawnIndex = lowerBound(ms - 100);
                if (!this.loaded || !this.enabled || !isAttachedToWindow()) {
                    return;
                }
                startTicker();
                return;
            }
            setPosition(ms);
            return;
        }
        if (this.playing) {
            this.playing = false;
            this.activePausedAt = System.currentTimeMillis();
            removeCallbacks(this.ticker);
            this.ticking = false;
        }
        this.positionMs = ms;
        this.lastPositionMs = ms;
        this.spawnIndex = lowerBound(ms);
    }

    private int lowerBound(double timeMs) {
        int low = 0;
        int high = this.items.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (this.items.get(mid).time * 1000.0d < timeMs) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return low;
    }

    void setDanmakuEnabled(boolean value) {
        this.enabled = value;
        setVisibility(value ? 0 : 8);
        if (!value) {
            clearActive();
            removeCallbacks(this.ticker);
            this.ticking = false;
            if (this.retryRunnable != null) {
                removeCallbacks(this.retryRunnable);
                this.retryRunnable = null;
            }
            removeCallbacks(this.loadWatchdog);
            this.errorShowing = false;
            if (this.onRecover != null) {
                this.onRecover.run();
                return;
            }
            return;
        }
        if (!this.loaded && this.cid > 0) {
            retry();
            return;
        }
        if (this.loaded && this.playing && isAttachedToWindow()) {
            if (this.onRecover != null) {
                this.onRecover.run();
            }
            this.spawnIndex = lowerBound(this.positionMs);
            startTicker();
        }
    }

    boolean isDanmakuEnabled() {
        return this.enabled;
    }

    private void reset() {
        this.spawnIndex = 0;
        for (Item item : this.items) {
            item.spawned = false;
        }
        clearActive();
    }

    private void clearActive() {
        this.active.clear();
        this.laneFreeAt.clear();
        invalidate();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void tick() {
        this.ticking = false;
        if (!this.enabled || !this.playing || !isAttachedToWindow() || !this.loaded) {
            return;
        }
        long now = System.currentTimeMillis();
        int spawnedThisFrame = 0;
        while (this.spawnIndex < this.items.size()) {
            Item item = this.items.get(this.spawnIndex);
            if (item.time * 1000.0d > this.positionMs + 40) {
                break;
            }
            if (item.time * 1000.0d < this.positionMs - 900) {
                this.spawnIndex++;
            } else if (!spawn(item, now)) {
                break;
            } else {
                this.spawnIndex++;
                spawnedThisFrame++;
                if (spawnedThisFrame >= 3) {
                    break;
                }
            }
        }
        float width = getWidth();
        for (int i = this.active.size() - 1; i >= 0; i--) {
            Active item2 = this.active.get(i);
            float elapsed = (now - item2.startedAt) / 1000.0f;
            float x = width - (item2.speed * elapsed);
            item2.x = x;
            if (x < (-item2.width) - 20) {
                this.active.remove(i);
            }
        }
        invalidate();
        startTicker();
    }

    private void startTicker() {
        if (this.ticking || !this.enabled || !this.playing || !this.loaded || !isAttachedToWindow() || destroyed()) {
            return;
        }
        this.ticking = true;
        postOnAnimation(this.ticker);
    }

    private boolean spawn(Item item, long now) {
        float textSp = Math.max(8.0f, (this.textSizePercent * DanmakuSettings.BASE_TEXT_SP) / 100.0f);
        float textPx = TypedValue.applyDimension(2, textSp, getResources().getDisplayMetrics());
        float laneHeight = Math.max(NativeTheme.dp(this.context, 24.0f), NativeTheme.dp(this.context, 6.0f) + textPx);
        int lanes = Math.max(1, (int) ((getHeight() * this.areaFraction) / laneHeight));
        while (this.laneFreeAt.size() < lanes) {
            this.laneFreeAt.add(0L);
        }
        while (this.laneFreeAt.size() > lanes) {
            this.laneFreeAt.remove(this.laneFreeAt.size() - 1);
        }
        int chosen = -1;
        for (int i = 0; i < lanes; i++) {
            if (this.laneFreeAt.get(i).longValue() <= now) {
                chosen = i;
                break;
            }
        }
        if (chosen < 0) {
            return false;
        }
        if (this.active.size() >= MAX_ACTIVE) {
            return false;
        }
        this.measurePaint.setTextSize(textPx);
        String text = item.text;
        int maxWidth = Math.max(NativeTheme.dp(this.context, 120.0f), getWidth() - NativeTheme.dp(this.context, 32.0f));
        float measured = this.measurePaint.measureText(text);
        if (measured > maxWidth) {
            text = TextUtils.ellipsize(text, this.measurePaint, maxWidth, TextUtils.TruncateAt.END).toString();
            measured = this.measurePaint.measureText(text);
        }
        float y = NativeTheme.dp(this.context, 12.0f) + (chosen * laneHeight);
        float speed = Math.max(NativeTheme.dp(this.context, 80.0f), getWidth() * 0.18f) * this.speedFactor;
        int itemColor = item.color == 0 ? -1 : (-16777216) | item.color;
        Active entry = new Active();
        entry.bitmap = texture(text, measured, textPx, itemColor, laneHeight);
        entry.width = measured;
        entry.laneY = y;
        entry.speed = speed;
        entry.startedAt = now;
        entry.x = getWidth();
        this.laneFreeAt.set(chosen, Long.valueOf(((long) Math.round(((measured + NativeTheme.dp(this.context, 18.0f)) / speed) * 1000.0f)) + now));
        this.active.add(entry);
        if (!this.loggedSpawn) {
            this.loggedSpawn = true;
            trace("首条弹幕已显示（视频 " + String.format(Locale.CHINA, "%.1f", Double.valueOf(item.time)) + " 秒）");
        }
        invalidate();
        return true;
    }

    @Override // android.view.View
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!this.enabled || this.active.isEmpty()) {
            return;
        }
        int alpha = Math.round(Math.max(0.0f, Math.min(1.0f, this.opacity)) * 255.0f);
        this.bitmapPaint.setAlpha(alpha);
        float pad = this.texturePad;
        for (Active item : this.active) {
            if (item.bitmap != null) {
                canvas.drawBitmap(item.bitmap, item.x - pad, item.laneY, this.bitmapPaint);
            }
        }
    }

    private Bitmap texture(String text, float measured, float textPx, int color, float laneHeight) {
        String key = this.fontWeight + ":" + color + ":" + Math.round(textPx * 10.0f) + ":" + text;
        Bitmap cached = this.textureCache.get(key);
        if (cached != null) {
            return cached;
        }
        float pad = this.texturePad;
        int width = Math.max(1, (int) Math.ceil(measured + (pad * 2.0f)));
        int height = Math.max(1, (int) Math.ceil(laneHeight));
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.setDensity(Bitmap.DENSITY_NONE);
        Canvas canvas = new Canvas(bitmap);
        Paint.FontMetrics metrics = this.measurePaint.getFontMetrics();
        float baseline = ((height - (metrics.descent - metrics.ascent)) / 2.0f) - metrics.ascent;
        this.paint.setTextSize(textPx);
        this.paint.setColor(color);
        this.paint.setAlpha(255);
        canvas.drawText(text, pad, baseline, this.paint);
        this.textureCache.put(key, bitmap);
        return bitmap;
    }

    void send(String text, final long progressMs) {
        if (this.cid <= 0 || text == null || text.trim().isEmpty()) {
            return;
        }
        final String value = text.trim();
        Item item = new Item();
        item.time = progressMs / 1000.0d;
        item.text = value;
        item.color = ViewCompat.MEASURED_SIZE_MASK;
        item.spawned = true;
        this.items.add(item);
        spawn(item, System.currentTimeMillis());
        this.pool.execute(new Runnable() {
        final DanmakuView f$0 = DanmakuView.this; // from class: com.biibiagent.app.DanmakuView$$ExternalSyntheticLambda4
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$send$6(value, progressMs);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$send$6(String value, long progressMs) {
        try {
            this.extras.sendDanmaku(this.cid, value, progressMs);
        } catch (Throwable th) {
        }
    }

    void destroy() {
        this.destroyed = true;
        this.loaded = false;
        this.playing = false;
        NativeTheme.prefs(this.context).unregisterOnSharedPreferenceChangeListener(this.prefListener);
        if (this.retryRunnable != null) {
            removeCallbacks(this.retryRunnable);
            this.retryRunnable = null;
        }
        this.errorShowing = false;
        removeCallbacks(this.loadWatchdog);
        this.pool.shutdownNow();
        removeCallbacks(this.ticker);
        this.ticking = false;
        this.textureCache.evictAll();
        clearActive();
    }
}
