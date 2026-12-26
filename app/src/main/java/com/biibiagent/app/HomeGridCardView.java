package com.biibiagent.app;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.bumptech.glide.signature.ObjectKey;

/* JADX INFO: loaded from: classes3.dex */
final class HomeGridCardView extends LinearLayout {
    interface OnFeedback {
        void onFeedback(VideoItem item, int reasonId);
    }

    private final ImageView cover;
    private String cover43Url = "";
    private String coverOriginalUrl = "";
    private boolean coverReady;
    private boolean coverLoading;
    private final TextView duration;
    private VideoItem item;
    private OnFeedback onFeedback;
    final FrameLayout mediaHost;
    private Runnable onOpen;
    private final TextView owner;
    private final TextView play;
    private final View progress;
    private final View progressFill;
    private final TextView time;
    private final TextView title;

    HomeGridCardView(Context context) {
        super(context);
        setOrientation(1);
        GradientDrawable bg = NativeTheme.rounded(NativeTheme.card(context), NativeTheme.dp(context, 6.0f));
        bg.setStroke(Math.max(1, NativeTheme.dp(context, 0.5f)), NativeTheme.hairline(context));
        setBackground(bg);
        setClipToOutline(true);
        setClipChildren(true);
        FrameLayout media = new FrameLayout(context) {
        final HomeGridCardView f$0 = HomeGridCardView.this; // from class: com.biibiagent.app.HomeGridCardView.1
            @Override // android.widget.FrameLayout, android.view.View
            protected void onMeasure(int widthSpec, int heightSpec) {
                int width = View.MeasureSpec.getSize(widthSpec);
                int height = Math.round((width * 3.0f) / 4.0f);
                super.onMeasure(widthSpec, View.MeasureSpec.makeMeasureSpec(height, 1073741824));
            }
        };
        media.setClipChildren(true);
        addView(media, new LinearLayout.LayoutParams(-1, -2));
        this.cover = new ImageView(context);
        this.cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        this.cover.setBackgroundColor(NativeTheme.isDark(context) ? ViewCompat.MEASURED_STATE_MASK : -1775636);
        media.addView(this.cover, new FrameLayout.LayoutParams(-1, -1));
        this.mediaHost = new FrameLayout(context);
        this.mediaHost.setClickable(false);
        media.addView(this.mediaHost, new FrameLayout.LayoutParams(-1, -1));
        this.owner = new TextView(context);
        this.owner.setTextColor(-1);
        this.owner.setTextSize(2, 11.0f);
        this.owner.setTypeface(NativeTheme.bodyTypeface());
        this.owner.setSingleLine(true);
        this.owner.setEllipsize(TextUtils.TruncateAt.END);
        this.owner.setShadowLayer(3.0f, 1.0f, 1.0f, -872415232);
        FrameLayout.LayoutParams ownerParams = new FrameLayout.LayoutParams(-1, -2);
        ownerParams.gravity = 8388691;
        ownerParams.leftMargin = NativeTheme.dp(context, 8.0f);
        ownerParams.rightMargin = NativeTheme.dp(context, 56.0f);
        ownerParams.bottomMargin = NativeTheme.dp(context, 7.0f);
        media.addView(this.owner, ownerParams);
        this.duration = new TextView(context);
        this.duration.setTextColor(-1);
        this.duration.setTextSize(2, 11.0f);
        this.duration.setTypeface(NativeTheme.numberTypeface());
        this.duration.setGravity(8388693);
        this.duration.setShadowLayer(3.0f, 1.0f, 1.0f, -872415232);
        FrameLayout.LayoutParams durationParams = new FrameLayout.LayoutParams(-2, -2);
        durationParams.gravity = 8388693;
        durationParams.rightMargin = NativeTheme.dp(context, 8.0f);
        durationParams.bottomMargin = NativeTheme.dp(context, 6.0f);
        media.addView(this.duration, durationParams);
        TextView more = new TextView(context);
        more.setText("\u22EE");
        more.setTextColor(-1);
        more.setTextSize(2, 19.0f);
        more.setTypeface(NativeTheme.titleTypeface());
        more.setShadowLayer(3.0f, 1.0f, 1.0f, -872415232);
        more.setGravity(17);
        more.setIncludeFontPadding(false);
        more.setContentDescription("更多操作");
        FrameLayout.LayoutParams moreParams = new FrameLayout.LayoutParams(
            NativeTheme.dp(context, 30.0f), NativeTheme.dp(context, 30.0f));
        moreParams.gravity = 8388661;
        moreParams.topMargin = NativeTheme.dp(context, 6.0f);
        moreParams.rightMargin = NativeTheme.dp(context, 6.0f);
        more.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                showFeedbackMenu();
            }
        });
        media.addView(more, moreParams);
        setOnLongClickListener(new OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                showFeedbackMenu();
                return true;
            }
        });
        FrameLayout progressTrack = new FrameLayout(context);
        progressTrack.setBackgroundColor(1207959551);
        this.progress = progressTrack;
        FrameLayout.LayoutParams progressParams = new FrameLayout.LayoutParams(-1, NativeTheme.dp(context, 3.0f));
        progressParams.gravity = 80;
        media.addView(this.progress, progressParams);
        this.progressFill = new View(context);
        this.progressFill.setBackgroundColor(-53971);
        this.progressFill.setPivotX(0.0f);
        progressTrack.addView(this.progressFill, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout info = new LinearLayout(context);
        info.setOrientation(1);
        info.setPadding(NativeTheme.dp(context, 8.0f), NativeTheme.dp(context, 8.0f), NativeTheme.dp(context, 8.0f), NativeTheme.dp(context, 10.0f));
        addView(info, new LinearLayout.LayoutParams(-1, -2));
        this.title = new TextView(context);
        this.title.setTextColor(NativeTheme.cardTitleColor(context));
        this.title.setTextSize(2, 14.0f);
        this.title.setTypeface(NativeTheme.bodyTypeface());
        this.title.setMaxLines(2);
        this.title.setEllipsize(TextUtils.TruncateAt.END);
        NativeTheme.applyIosLineHeight(this.title, 18.0f);
        this.title.setMinHeight(NativeTheme.dp(context, 36.0f));
        info.addView(this.title, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout meta = new LinearLayout(context);
        meta.setOrientation(0);
        meta.setGravity(16);
        LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(-1, -2);
        metaParams.topMargin = NativeTheme.dp(context, 6.0f);
        info.addView(meta, metaParams);
        this.play = new TextView(context);
        this.play.setTextSize(2, 11.0f);
        this.play.setTypeface(NativeTheme.bodyTypeface());
        this.play.setFontFeatureSettings("'tnum' 1");
        this.play.setSingleLine(true);
        meta.addView(this.play, new LinearLayout.LayoutParams(-2, -2));
        View spacer = new View(context);
        meta.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1.0f));
        this.time = new TextView(context);
        this.time.setTextColor(NativeTheme.tertiary(context));
        this.time.setTextSize(2, 11.0f);
        this.time.setTypeface(NativeTheme.bodyTypeface());
        this.time.setFontFeatureSettings("'tnum' 1");
        this.time.setSingleLine(true);
        meta.addView(this.time, new LinearLayout.LayoutParams(-2, -2));
        setOnClickListener(new View.OnClickListener() {
        final HomeGridCardView f$0 = HomeGridCardView.this; // from class: com.biibiagent.app.HomeGridCardView$$ExternalSyntheticLambda1
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$new$0(view);
            }
        });
        addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
            @Override // android.view.View.OnAttachStateChangeListener
            public final void onViewAttachedToWindow(View view) {
                if (!coverReady && !coverLoading && !coverOriginalUrl.isEmpty()) {
                    loadCover(coverUrl(coverOriginalUrl, cover43Url), 0);
                }
            }

            @Override // android.view.View.OnAttachStateChangeListener
            public final void onViewDetachedFromWindow(View view) {
                coverLoading = false;
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$0(View v) {
        final HomeGridCardView f$0 = HomeGridCardView.this;
        if (this.onOpen != null) {
            this.onOpen.run();
        }
    }

    void setOnFeedback(OnFeedback listener) {
        this.onFeedback = listener;
    }

    private void showFeedbackMenu() {
        if (this.item == null || this.onFeedback == null) return;
        final VideoItem target = this.item;
        String[] options = {"不感兴趣（减少相似内容）", "不想看此 UP 主"};
        try {
            new AlertDialog.Builder(getContext())
                .setTitle(target.title)
                .setItems(options, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        OnFeedback listener = onFeedback;
                        if (listener != null) {
                            listener.onFeedback(target, which == 0 ? 1 : 4);
                        }
                    }
                })
                .show();
        } catch (Throwable ignored) {
        }
    }

    void setItem(VideoItem value, Runnable open) {
        this.item = value;
        this.onOpen = open;
        this.title.setText(value.title);
        this.owner.setText(value.owner);
        this.play.setText(value.playText.isEmpty() ? "" : value.playText + "播放");
        this.play.setTextColor(NativeTheme.playColor(getContext(), value.play));
        this.time.setText(NativeTheme.freshness(value.pubdate));
        this.time.setTextColor(NativeTheme.freshnessColor(value.pubdate));
        this.duration.setText(value.duration);
        this.duration.setVisibility(0);
        long localProgress = WatchStore.position(value.bvid, value.cid);
        long watchedSec = Math.max(value.progressSec, localProgress);
        if (watchedSec > 0 && value.durationSec > 0) {
            float ratio = Math.min(1.0f, watchedSec / (float) value.durationSec);
            this.progress.setVisibility(0);
            this.progressFill.setScaleX(Math.max(0.0f, ratio));
        } else {
            this.progress.setVisibility(8);
            this.progressFill.setScaleX(0.0f);
        }
        this.coverReady = false;
        this.coverLoading = false;
        this.coverOriginalUrl = value.pic == null ? "" : value.pic;
        this.cover43Url = value.pic43 == null ? "" : value.pic43;
        loadCover(coverUrl(this.coverOriginalUrl, this.cover43Url), 0);
    }

    static String coverUrl(String pic, String pic43) {
        if (pic43 != null && !pic43.isEmpty()) {
            return thumbUrl(pic43);
        }
        return thumbUrl(pic);
    }

    static String thumbUrl(String url) {
        if (url == null || url.isEmpty() || url.contains("@")) {
            return url;
        }
        int query = url.indexOf('?');
        String base = query >= 0 ? url.substring(0, query) : url;
        String tail = query >= 0 ? url.substring(query) : "";
        return base + "@540w_405h_1c.webp" + tail;
    }

    private void loadCover(final String url, final int attempt) {
        if (url == null || url.isEmpty()) {
            this.coverLoading = false;
            return;
        }
        this.coverLoading = true;
        final String token = this.coverOriginalUrl;
        com.bumptech.glide.RequestBuilder<Drawable> request = Glide.with(this)
                .load(url)
                .centerCrop()
                .diskCacheStrategy(DiskCacheStrategy.ALL)
                .priority(com.bumptech.glide.Priority.HIGH);
        if (attempt > 0) {
            request = request.signature(new ObjectKey(url + "#cover" + attempt + System.nanoTime()));
        }
        request.listener(new RequestListener<Drawable>() {
            @Override // com.bumptech.glide.request.RequestListener
            public final boolean onLoadFailed(GlideException e, Object model, Target<Drawable> target, boolean first) {
                HomeGridCardView.this.coverLoading = false;
                Log.w("BiiBiiAgentCover", "cover failed url=" + model + " attempt=" + attempt, e);
                if (attempt < 2) {
                    final String next = url.contains("@") ? HomeGridCardView.this.coverOriginalUrl : alternateCoverHost(url);
                    if (next != null && !next.isEmpty() && !next.equals(url)) {
                        HomeGridCardView.this.cover.postDelayed(new Runnable() {
                            @Override // java.lang.Runnable
                            public final void run() {
                                if (token.equals(HomeGridCardView.this.coverOriginalUrl)) {
                                    HomeGridCardView.this.loadCover(next, attempt + 1);
                                }
                            }
                        }, 300L);
                    }
                }
                return false;
            }

            @Override // com.bumptech.glide.request.RequestListener
            public final boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target, DataSource dataSource, boolean first) {
                HomeGridCardView.this.coverLoading = false;
                HomeGridCardView.this.coverReady = true;
                return false;
            }
        }).into(this.cover);
    }

    private static String alternateCoverHost(String url) {
        if (url == null) {
            return null;
        }
        if (url.contains("://i0.hdslb.com/")) {
            return url.replace("://i0.hdslb.com/", "://i1.hdslb.com/");
        }
        if (url.contains("://i1.hdslb.com/")) {
            return url.replace("://i1.hdslb.com/", "://i2.hdslb.com/");
        }
        if (url.contains("://i2.hdslb.com/")) {
            return url.replace("://i2.hdslb.com/", "://i0.hdslb.com/");
        }
        return null;
    }

    VideoItem item() {
        return this.item;
    }

    FrameLayout mediaHost() {
        return this.mediaHost;
    }
}
