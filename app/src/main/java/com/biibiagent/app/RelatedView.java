package com.biibiagent.app;

import android.content.Context;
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
import androidx.core.view.GravityCompat;
import com.bumptech.glide.Glide;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;
import org.json.JSONArray;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class RelatedView extends FrameLayout {
    private final Context context;
    private boolean destroyed;
    private final BiliExtras extras;
    private Listener listener;
    private final Handler main;
    private final ExecutorService pool;
    private ContentScrollListener scrollListener;
    private final LinearLayout stack;
    private final TextView status;
    private final LoadingSkeletonView skeleton;
    private float swipeDownX;
    private float swipeDownY;
    private boolean swipeHorizontal;
    private IntConsumer swipeListener;
    private boolean swipeTracking;

    interface Listener {
        void onOpenProfile(long mid);

        void onOpenVideo(VideoItem videoItem);
    }

    RelatedView(Context context, BiliExtras extras, String bvid) {
        super(context);
        this.pool = Executors.newSingleThreadExecutor();
        this.main = new Handler(Looper.getMainLooper());
        this.swipeDownX = 0.0f;
        this.swipeDownY = 0.0f;
        this.swipeTracking = false;
        this.swipeHorizontal = false;
        this.destroyed = false;
        this.context = context;
        this.extras = extras;
        setBackgroundColor(NativeTheme.surface(context));
        ScrollView scroll = new ScrollView(context);
        scroll.setClipToPadding(false);
        scroll.setOnScrollChangeListener(new View.OnScrollChangeListener() {
        final RelatedView f$0 = RelatedView.this; // from class: com.biibiagent.app.RelatedView$$ExternalSyntheticLambda1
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
        FrostedBackdropView headerBlur = new FrostedBackdropView(context);
        headerBlur.setSource(contentHost);
        headerBlur.setFrameIntervalMs(45L);
        headerBlur.setBlurRadiusDp(NativeTheme.MAX_GLASS_BLUR_DP);
        headerBlur.setGpuBlurEnabled(false);
        headerBlur.setTint(NativeTheme.videoGlassTint(context, NativeTheme.isDark(context)));
        FrameLayout.LayoutParams headerBlurParams = new FrameLayout.LayoutParams(-1, NativeTheme.dp(context, 56.0f));
        headerBlurParams.gravity = 48;
        addView(headerBlur, headerBlurParams);
        FrameLayout headerBar = new FrameLayout(context);
        headerBar.setBackgroundColor(0);
        FrameLayout.LayoutParams headerParams = new FrameLayout.LayoutParams(-1, NativeTheme.dp(context, 56.0f));
        headerParams.gravity = 48;
        addView(headerBar, headerParams);
        TextView headerTitle = new TextView(context);
        headerTitle.setText("推荐");
        headerTitle.setTextColor(NativeTheme.foreground(context));
        headerTitle.setTextSize(2, 15.0f);
        headerTitle.setTypeface(NativeTheme.bodyTypeface());
        headerTitle.setGravity(16);
        FrameLayout.LayoutParams headerTitleParams = new FrameLayout.LayoutParams(-2, -1);
        headerTitleParams.leftMargin = NativeTheme.dp(context, 18.0f);
        headerBar.addView(headerTitle, headerTitleParams);
        View headerLine = new View(context);
        headerLine.setBackgroundColor(NativeTheme.hairline(context));
        FrameLayout.LayoutParams headerLineParams = new FrameLayout.LayoutParams(-1, Math.max(1, NativeTheme.dp(context, 0.5f)));
        headerLineParams.gravity = 80;
        headerLineParams.leftMargin = NativeTheme.dp(context, 18.0f);
        headerLineParams.rightMargin = NativeTheme.dp(context, 18.0f);
        headerBar.addView(headerLine, headerLineParams);
        this.stack = new LinearLayout(context);
        this.stack.setOrientation(1);
        this.stack.setPadding(NativeTheme.dp(context, 10.0f), NativeTheme.dp(context, 4.0f), NativeTheme.dp(context, 10.0f), NativeTheme.dp(context, 24.0f));
        scroll.addView(this.stack, new FrameLayout.LayoutParams(-1, -2));
        this.status = new TextView(context);
        this.status.setText("正在加载推荐…");
        this.status.setTextColor(NativeTheme.secondary(context));
        this.status.setTextSize(2, 11.0f);
        this.status.setGravity(17);
        this.status.setPadding(0, NativeTheme.dp(context, 24.0f), 0, 0);
        this.status.setVisibility(8);
        this.skeleton = new LoadingSkeletonView(context);
        this.skeleton.setMode(LoadingSkeletonView.MODE_ROWS);
        this.skeleton.setRowCount(6);
        this.stack.addView(this.skeleton, new LinearLayout.LayoutParams(-1, -2));
        this.stack.addView(this.status);
        load(bvid);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$0(View view, int scrollX, int scrollY, int oldScrollX, int oldScrollY) {
        final RelatedView f$0 = RelatedView.this;
        int dy = scrollY - oldScrollY;
        if (dy != 0 && this.scrollListener != null) {
            this.scrollListener.onContentScroll(dy, scrollY);
        }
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
                if (Math.abs(dx) <= slop || Math.abs(dx) <= Math.abs(dy) * 1.4f) {
                    return false;
                }
                this.swipeHorizontal = true;
                return true;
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

    private void load(final String bvid) {
        this.pool.execute(new Runnable() {
        final RelatedView f$0 = RelatedView.this; // from class: com.biibiagent.app.RelatedView$$ExternalSyntheticLambda2
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$load$2(bvid);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$load$2(String bvid) {
        final JSONObject value = this.extras.related(bvid);
        this.main.post(new Runnable() {
        final RelatedView f$0 = RelatedView.this; // from class: com.biibiagent.app.RelatedView$$ExternalSyntheticLambda0
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$load$1(value);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$load$1(JSONObject value) {
        if (this.destroyed) {
            return;
        }
        if (value == null || !value.optBoolean("ok", false)) {
            this.skeleton.stop();
            this.stack.removeView(this.skeleton);
            this.status.setText(value != null ? value.optString("error", "推荐加载失败") : "推荐加载失败");
            this.status.setVisibility(0);
            return;
        }
        this.skeleton.stop();
        this.stack.removeView(this.skeleton);
        this.stack.removeView(this.status);
        JSONArray items = value.optJSONArray("items");
        if (items == null || items.length() == 0) {
            this.status.setText("暂无相关推荐");
            this.status.setVisibility(0);
            this.stack.addView(this.status);
            return;
        }
        for (int i = 0; i < items.length(); i++) {
            JSONObject row = items.optJSONObject(i);
            if (row != null) {
                VideoItem video = VideoItem.from(row);
                if (!video.bvid.isEmpty()) {
                    View view = videoRow(video);
                    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
                    params.topMargin = NativeTheme.dp(this.context, 6.0f);
                    this.stack.addView(view, params);
                    if (i < 4) {
                        this.extras.prefetchPlay(video, NativeTheme.quality(this.context));
                    }
                }
            }
        }
    }

    private View videoRow(final VideoItem video) {
        VideoRowView view = new VideoRowView(this.context);
        view.setItem(video, new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                if (RelatedView.this.listener != null) {
                    RelatedView.this.listener.onOpenVideo(video);
                }
            }
        });
        return view;
    }

    void destroy() {
        this.destroyed = true;
        this.skeleton.stop();
        this.pool.shutdownNow();
        this.main.removeCallbacksAndMessages(null);
    }
}
