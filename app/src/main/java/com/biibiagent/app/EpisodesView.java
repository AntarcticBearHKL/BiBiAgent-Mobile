package com.biibiagent.app;

import android.content.Context;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.view.GravityCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

/* JADX INFO: loaded from: classes3.dex */
final class EpisodesView extends FrameLayout {
    private final Adapter adapter;
    private long currentCid;
    private final RecyclerView list;
    private Listener listener;
    private List<VideoPage> pages;
    private ProgressSource progressSource;
    private final TextView status;
    private float swipeDownX;
    private float swipeDownY;
    private boolean swipeHorizontal;
    private IntConsumer swipeListener;
    private boolean swipeTracking;

    interface Listener {
        void onSelect(VideoPage videoPage);
    }

    interface ProgressSource {
        long position(VideoPage videoPage);

        boolean watched(VideoPage videoPage);
    }

    EpisodesView(Context context, List<VideoPage> pages, long currentCid) {
        super(context);
        this.pages = new ArrayList(pages);
        this.currentCid = currentCid;
        setBackgroundColor(NativeTheme.surface(context));
        this.list = new RecyclerView(context);
        this.list.setLayoutManager(new LinearLayoutManager(context));
        this.list.setClipToPadding(false);
        this.list.setPadding(0, NativeTheme.dp(context, 56.0f), 0, NativeTheme.dp(context, 96.0f) + navigationBar(context));
        this.list.setBackgroundColor(NativeTheme.surface(context));
        this.adapter = new Adapter();
        this.list.setAdapter(this.adapter);
        FrameLayout contentHost = new FrameLayout(context);
        contentHost.setBackgroundColor(NativeTheme.surface(context));
        contentHost.addView(this.list, new FrameLayout.LayoutParams(-1, -1));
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
        FrameLayout header = new FrameLayout(context);
        header.setBackgroundColor(0);
        FrameLayout.LayoutParams headerParams = new FrameLayout.LayoutParams(-1, NativeTheme.dp(context, 56.0f));
        headerParams.gravity = 48;
        addView(header, headerParams);
        TextView title = new TextView(context);
        title.setText("分集");
        title.setTextColor(NativeTheme.foreground(context));
        title.setTextSize(2, 16.0f);
        title.setTypeface(NativeTheme.titleTypeface(), 1);
        title.setGravity(16);
        FrameLayout.LayoutParams titleParams = new FrameLayout.LayoutParams(-2, -1);
        titleParams.leftMargin = NativeTheme.dp(context, 18.0f);
        header.addView(title, titleParams);
        View line = new View(context);
        line.setBackgroundColor(NativeTheme.hairline(context));
        FrameLayout.LayoutParams lineParams = new FrameLayout.LayoutParams(-1, Math.max(1, NativeTheme.dp(context, 0.5f)));
        lineParams.gravity = 80;
        lineParams.leftMargin = NativeTheme.dp(context, 18.0f);
        lineParams.rightMargin = NativeTheme.dp(context, 18.0f);
        header.addView(line, lineParams);
        this.status = new TextView(context);
        this.status.setTextColor(NativeTheme.secondary(context));
        this.status.setTextSize(2, 13.0f);
        this.status.setTypeface(NativeTheme.bodyTypeface());
        this.status.setGravity(17);
        this.status.setText("暂无分集");
        this.status.setVisibility(pages.isEmpty() ? 0 : 8);
        FrameLayout.LayoutParams statusParams = new FrameLayout.LayoutParams(-2, -2);
        statusParams.gravity = 17;
        addView(this.status, statusParams);
        this.list.setVisibility(pages.isEmpty() ? 8 : 0);
    }

    void setListener(Listener value) {
        this.listener = value;
    }

    void setOnSwipeListener(IntConsumer value) {
        this.swipeListener = value;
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
                float slop = NativeTheme.dp(getContext(), 14.0f);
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
                if (Math.abs(dx) > NativeTheme.dp(getContext(), 40.0f) && this.swipeListener != null) {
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

    void setProgressSource(ProgressSource value) {
        this.progressSource = value;
        this.adapter.notifyDataSetChanged();
    }

    void refreshProgress() {
        this.adapter.notifyDataSetChanged();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public long watchedSeconds(VideoPage page) {
        return this.progressSource != null ? Math.max(0L, this.progressSource.position(page)) : WatchStore.position(page.cid);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public boolean watched(VideoPage page) {
        return this.progressSource != null ? this.progressSource.watched(page) : WatchStore.hasWatchedCid(page.cid);
    }

    void setPages(List<VideoPage> values, long currentCid) {
        this.pages = new ArrayList(values);
        this.currentCid = currentCid;
        this.status.setVisibility(this.pages.isEmpty() ? 0 : 8);
        this.list.setVisibility(this.pages.isEmpty() ? 8 : 0);
        this.adapter.notifyDataSetChanged();
    }

    void setCurrentCid(long cid) {
        if (this.currentCid == cid) {
            return;
        }
        this.currentCid = cid;
        this.adapter.notifyDataSetChanged();
    }

    private static int navigationBar(Context context) {
        int id = context.getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return id > 0 ? context.getResources().getDimensionPixelSize(id) : NativeTheme.dp(context, 24.0f);
    }

    private static String duration(int seconds) {
        if (seconds <= 0) {
            return "";
        }
        int hours = seconds / 3600;
        int minutes = (seconds % 3600) / 60;
        int secs = seconds % 60;
        if (hours > 0) {
            return String.format(Locale.ROOT, "%d:%02d:%02d", Integer.valueOf(hours), Integer.valueOf(minutes), Integer.valueOf(secs));
        }
        return String.format(Locale.ROOT, "%02d:%02d", Integer.valueOf(minutes), Integer.valueOf(secs));
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static String progressText(VideoPage page, long watched, boolean seen) {
        String total = duration(page.duration);
        if (watched <= 0) {
            return seen ? "已看完" : total;
        }
        long safeWatched = page.duration > 0 ? Math.min(watched, page.duration) : watched;
        String current = duration((int) safeWatched);
        if (page.duration <= 0 || ((long) page.duration) - safeWatched > 3) {
            return !total.isEmpty() ? current + " / " + total : "已看 " + current;
        }
        return "已看完";
    }

    /* JADX INFO: Access modifiers changed from: private */
    final class Adapter extends RecyclerView.Adapter<Adapter.Holder> {
        private Adapter() {
        }

        final class Holder extends RecyclerView.ViewHolder {
            final TextView duration;
            final TextView title;

            Holder(LinearLayout row, TextView title, TextView duration) {
                super(row);
                this.title = title;
                this.duration = duration;
            }
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
            Context context = parent.getContext();
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(0);
            row.setGravity(16);
            row.setPadding(NativeTheme.dp(context, 20.0f), 0, NativeTheme.dp(context, 20.0f), 0);
            TextView title = new TextView(context);
            title.setTextColor(NativeTheme.foreground(context));
            title.setTextSize(2, 14.5f);
            title.setTypeface(NativeTheme.bodyTypeface());
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(title, new LinearLayout.LayoutParams(0, -2, 1.0f));
            TextView duration = new TextView(context);
            duration.setTextColor(NativeTheme.tertiary(context));
            duration.setTextSize(2, 11.0f);
            duration.setTypeface(NativeTheme.numberTypeface());
            duration.setGravity(GravityCompat.END);
            duration.setSingleLine(true);
            LinearLayout.LayoutParams durationParams = new LinearLayout.LayoutParams(-2, -2);
            durationParams.leftMargin = NativeTheme.dp(context, 12.0f);
            row.addView(duration, durationParams);
            View line = new View(context);
            line.setBackgroundColor(NativeTheme.hairline(context));
            LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(-1, Math.max(1, NativeTheme.dp(context, 0.5f)));
            lineParams.leftMargin = NativeTheme.dp(context, 20.0f);
            lineParams.rightMargin = NativeTheme.dp(context, 20.0f);
            LinearLayout wrap = new LinearLayout(context);
            wrap.setOrientation(1);
            wrap.addView(row, new LinearLayout.LayoutParams(-1, 0, 1.0f));
            wrap.addView(line, lineParams);
            wrap.setLayoutParams(new RecyclerView.LayoutParams(-1, NativeTheme.dp(context, 58.0f)));
            return new Holder(wrap, title, duration);
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public void onBindViewHolder(Holder holder, int position) {
            int iSecondary;
            final VideoPage page = (VideoPage) EpisodesView.this.pages.get(position);
            boolean current = page.cid == EpisodesView.this.currentCid;
            String text = (page.title == null || page.title.isEmpty()) ? "P" + page.page : page.title;
            holder.title.setText(text);
            holder.title.setTextColor(current ? NativeTheme.TAB_PINK : NativeTheme.foreground(EpisodesView.this.getContext()));
            long watched = EpisodesView.this.watchedSeconds(page);
            boolean seen = EpisodesView.this.watched(page);
            holder.duration.setText(EpisodesView.progressText(page, watched, seen));
            TextView textView = holder.duration;
            if (current) {
                iSecondary = NativeTheme.TAB_PINK;
            } else if (watched > 0 || seen) {
                iSecondary = NativeTheme.secondary(EpisodesView.this.getContext());
            } else {
                iSecondary = NativeTheme.tertiary(EpisodesView.this.getContext());
            }
            textView.setTextColor(iSecondary);
            holder.itemView.setOnClickListener(new View.OnClickListener() {
        final Adapter f$0 = Adapter.this; // from class: com.biibiagent.app.EpisodesView$Adapter$$ExternalSyntheticLambda0
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    this.f$0.lambda$onBindViewHolder$0(page, view);
                }
            });
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$onBindViewHolder$0(VideoPage page, View v) {
            if (page.cid == EpisodesView.this.currentCid) {
                return;
            }
            EpisodesView.this.currentCid = page.cid;
            notifyDataSetChanged();
            if (EpisodesView.this.listener != null) {
                EpisodesView.this.listener.onSelect(page);
            }
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public int getItemCount() {
            return EpisodesView.this.pages.size();
        }
    }
}
