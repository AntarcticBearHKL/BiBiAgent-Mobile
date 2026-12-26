package com.biibiagent.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class DynamicView extends FrameLayout {
    private static final int ACTION_LOGIN = 1;
    private static final int ACTION_NONE = 0;
    private static final int ACTION_REFRESH = 3;
    private static final int ACTION_RETRY = 2;
    private final BiliExtras extras;
    private boolean failed;
    private boolean barHidden;
    private long lastBarChange;
    private boolean hasMore;
    private final List<DynamicItem> items;
    private boolean loading;
    private final LinearLayout loadingView;
    private final Handler main;
    private boolean needsLogin;
    private String offset;
    private final DynamicPostRow.OnArticle onArticle;
    private final OnComments onComments;
    private final DynamicPostRow.OnLink onLink;
    private final Runnable onLogin;
    private final DynamicPostRow.OnProfile onProfile;
    private final OnVideo onVideo;
    private final ExecutorService pool;
    private final LinearLayout rowsView;
    private final ScrollView scroll;
    private int stateAction;
    private TextView stateButton;
    private TextView stateDetail;
    private ImageView stateIcon;
    private TextView stateTitle;
    private final LinearLayout stateView;
    private int token;

    interface OnComments {
        void open(DynamicItem dynamicItem);
    }

    interface OnVideo {
        void open(VideoItem videoItem, View view);
    }

    DynamicView(Context context, BiliExtras extras, OnVideo onVideo, OnComments onComments, DynamicPostRow.OnProfile onProfile, DynamicPostRow.OnArticle onArticle, DynamicPostRow.OnLink onLink, Runnable onLogin) {
        super(context);
        this.items = new ArrayList();
        this.pool = Executors.newSingleThreadExecutor();
        this.main = new Handler(Looper.getMainLooper());
        this.offset = "";
        this.loading = false;
        this.hasMore = true;
        this.failed = false;
        this.needsLogin = false;
        this.token = 0;
        this.stateAction = 0;
        this.extras = extras;
        this.onVideo = onVideo;
        this.onComments = onComments;
        this.onProfile = onProfile;
        this.onArticle = onArticle;
        this.onLink = onLink;
        this.onLogin = onLogin;
        setBackgroundColor(NativeTheme.background(context));
        this.scroll = new ScrollView(context);
        this.scroll.setFillViewport(true);
        this.scroll.setVerticalScrollBarEnabled(false);
        this.scroll.setClipToPadding(false);
        this.rowsView = new LinearLayout(context);
        this.rowsView.setOrientation(1);
        this.rowsView.setPadding(0, TopBlur.insetTop(this) + dp(12.0f), 0, dp(112.0f) + navigationBar(context));
        this.scroll.addView(this.rowsView, new FrameLayout.LayoutParams(-1, -2));
        this.scroll.setOnScrollChangeListener(new View.OnScrollChangeListener() {
        final DynamicView f$0 = DynamicView.this; // from class: com.biibiagent.app.DynamicView$$ExternalSyntheticLambda2
            @Override // android.view.View.OnScrollChangeListener
            public final void onScrollChange(View view, int i, int i2, int i3, int i4) {
                this.f$0.lambda$new$0(view, i, i2, i3, i4);
            }
        });
        FrameLayout contentHost = new FrameLayout(context);
        contentHost.setBackgroundColor(NativeTheme.background(context));
        contentHost.addView(this.scroll, new FrameLayout.LayoutParams(-1, -1));
        addView(contentHost, new FrameLayout.LayoutParams(-1, -1));
        int topHeight = TopBlur.height(this, 14);
        FrostedBackdropView topBlur = new FrostedBackdropView(context);
        topBlur.setSource(contentHost);
        addView(topBlur, new FrameLayout.LayoutParams(-1, topHeight));
        TopBlur.install(this, topBlur, 14);
        this.loadingView = buildLoading(context);
        addView(this.loadingView, centeredParams());
        this.stateView = buildState(context);
        this.stateView.setVisibility(8);
        addView(this.stateView, centeredParams());
        showLoading();
        load(true);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$0(View v, int sx, int sy, int oldX, int oldY) {
        final DynamicView f$0 = DynamicView.this;
        if (this.loading || !this.hasMore || this.items.isEmpty()) {
            return;
        }
        int remaining = this.rowsView.getHeight() - (this.scroll.getHeight() + sy);
        if (remaining < dp(600.0f)) {
            load(false);
        }
    }

    private void updateToolbar(int dy, int position) {
        if (Math.abs(dy) < 3) {
            return;
        }
        boolean hide = dy > 0 && position > dp(20.0f);
        if (position <= 8) {
            hide = false;
        }
        if (hide == this.barHidden) {
            return;
        }
        long now = System.currentTimeMillis();
        if (hide && now - this.lastBarChange < 120) {
            return;
        }
        this.barHidden = hide;
        this.lastBarChange = now;
        if (getContext() instanceof MainActivity) {
            ((MainActivity) getContext()).setBottomBarHidden(hide);
        }
    }

    private void addRow(DynamicItem item) {
        boolean separator = this.rowsView.getChildCount() != 0;
        DynamicPostRow row = new DynamicPostRow(getContext(), new DynamicPostRow.OnOpen() {
        final DynamicView f$0 = DynamicView.this; // from class: com.biibiagent.app.DynamicView$$ExternalSyntheticLambda4
            @Override // com.biibiagent.app.DynamicPostRow.OnOpen
            public final void open(DynamicItem dynamicItem, View view) {
                this.f$0.openPost(dynamicItem, view);
            }
        }, new DynamicPostRow.OnVideo() {
        final DynamicView f$0 = DynamicView.this; // from class: com.biibiagent.app.DynamicView$$ExternalSyntheticLambda5
            @Override // com.biibiagent.app.DynamicPostRow.OnVideo
            public final void open(VideoItem videoItem, View view) {
                this.f$0.lambda$addRow$1(videoItem, view);
            }
        }, this.onProfile, this.onArticle, this.onLink);
        this.rowsView.addView(row, new LinearLayout.LayoutParams(-1, -2));
        row.bind(item, separator);
        this.items.add(item);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$addRow$1(VideoItem video, View source) {
        if (this.onVideo != null) {
            this.onVideo.open(video, source);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void openPost(DynamicItem item, View source) {
        if (item == null) {
            return;
        }
        if (item.video != null && this.onVideo != null) {
            this.onVideo.open(item.video, source);
        } else if (this.onComments != null) {
            this.onComments.open(item);
        }
    }

    private LinearLayout buildLoading(Context context) {
        LinearLayout view = new LinearLayout(context);
        view.setOrientation(1);
        view.setGravity(1);
        ProgressBar spinner = new ProgressBar(context);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(NativeTheme.secondary(context)));
        view.addView(spinner, new LinearLayout.LayoutParams(dp(24.0f), dp(24.0f)));
        TextView label = new TextView(context);
        label.setText("正在同步关注动态…");
        label.setTextColor(NativeTheme.secondary(context));
        label.setTextSize(2, 12.0f);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(-2, -2);
        labelParams.topMargin = dp(10.0f);
        view.addView(label, labelParams);
        return view;
    }

    private LinearLayout buildState(Context context) {
        LinearLayout linearLayout = new LinearLayout(context);
        linearLayout.setOrientation(1);
        linearLayout.setGravity(1);
        linearLayout.setPadding(dp(40.0f), 0, dp(40.0f), 0);
        FrameLayout iconWrap = new FrameLayout(context);
        iconWrap.setBackground(NativeTheme.rounded(NativeTheme.tabPill(context), dp(28.0f)));
        linearLayout.addView(iconWrap, new LinearLayout.LayoutParams(dp(56.0f), dp(56.0f)));
        this.stateIcon = new ImageView(context);
        this.stateIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams iconParams = new FrameLayout.LayoutParams(dp(24.0f), dp(24.0f));
        iconParams.gravity = 17;
        iconWrap.addView(this.stateIcon, iconParams);
        this.stateTitle = new TextView(context);
        this.stateTitle.setTextColor(NativeTheme.foreground(context));
        this.stateTitle.setTextSize(2, 15.0f);
        this.stateTitle.setTypeface(NativeTheme.boldTypeface());
        this.stateTitle.setGravity(17);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-2, -2);
        titleParams.topMargin = dp(16.0f);
        linearLayout.addView(this.stateTitle, titleParams);
        this.stateDetail = new TextView(context);
        this.stateDetail.setTextColor(NativeTheme.secondary(context));
        this.stateDetail.setTextSize(2, 11.0f);
        this.stateDetail.setGravity(17);
        this.stateDetail.setMaxLines(4);
        this.stateDetail.setMaxWidth(dp(260.0f));
        LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(-2, -2);
        detailParams.topMargin = dp(6.0f);
        linearLayout.addView(this.stateDetail, detailParams);
        this.stateButton = new TextView(context);
        this.stateButton.setTextColor(NativeTheme.TAB_PINK);
        this.stateButton.setTextSize(2, 12.0f);
        this.stateButton.setTypeface(NativeTheme.boldTypeface());
        this.stateButton.setGravity(17);
        this.stateButton.setPadding(dp(18.0f), 0, dp(18.0f), 0);
        this.stateButton.setBackground(NativeTheme.rounded(NativeTheme.tabPill(context), dp(10.0f)));
        this.stateButton.setOnClickListener(new View.OnClickListener() {
        final DynamicView f$0 = DynamicView.this; // from class: com.biibiagent.app.DynamicView$$ExternalSyntheticLambda0
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$buildState$2(view);
            }
        });
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(-2, dp(36.0f));
        buttonParams.topMargin = dp(18.0f);
        linearLayout.addView(this.stateButton, buttonParams);
        return linearLayout;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$buildState$2(View v) {
        handleStateAction();
    }

    private FrameLayout.LayoutParams centeredParams() {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-2, -2);
        params.gravity = 17;
        return params;
    }

    void destroy() {
        this.token++;
        this.pool.shutdownNow();
        this.main.removeCallbacksAndMessages(null);
    }

    void reload() {
        this.token++;
        this.loading = false;
        this.offset = "";
        this.hasMore = true;
        this.failed = false;
        this.needsLogin = false;
        this.items.clear();
        this.rowsView.removeAllViews();
        if (this.extras != null) {
            this.extras.clearDynamicCache();
        }
        showLoading();
        load(true);
    }

    void refreshFromTop() {
        this.scroll.scrollTo(0, 0);
        reload();
    }

    private void load(final boolean reset) {
        if (this.loading) {
            return;
        }
        if (this.hasMore || reset) {
            final int requestToken = this.token;
            if (reset) {
                this.offset = "";
                this.hasMore = true;
            }
            this.loading = true;
            final String requestOffset = this.offset;
            this.pool.execute(new Runnable() {
        final DynamicView f$0 = DynamicView.this; // from class: com.biibiagent.app.DynamicView$$ExternalSyntheticLambda1
                @Override // java.lang.Runnable
                public final void run() {
                    this.f$0.lambda$load$4(requestOffset, reset, requestToken);
                }
            });
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$load$4(String requestOffset, final boolean reset, final int requestToken) {
        final JSONObject value = this.extras.dynamicFeed(requestOffset, "");
        this.main.post(new Runnable() {
        final DynamicView f$0 = DynamicView.this; // from class: com.biibiagent.app.DynamicView$$ExternalSyntheticLambda3
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$load$3(value, reset, requestToken);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    /* JADX INFO: renamed from: apply, reason: merged with bridge method [inline-methods] */
    public void lambda$load$3(JSONObject value, boolean reset, int requestToken) {
        if (requestToken != this.token) {
            return;
        }
        boolean z = false;
        this.loading = false;
        if (value == null || !value.optBoolean("ok", false)) {
            this.failed = true;
            if (this.items.isEmpty()) {
                if (value != null && value.optBoolean("needLogin", false)) {
                    z = true;
                }
                this.needsLogin = z;
                String message = value == null ? "加载失败" : value.optString("error", "加载失败");
                if (this.needsLogin) {
                    showState("登录后查看关注动态", "登录后同步关注 UP 主的新视频和动态。", "去登录", R.drawable.ic_nav_my, 1);
                    return;
                } else {
                    showState("动态加载失败", message, "重试", R.drawable.ic_refresh, 2);
                    return;
                }
            }
            return;
        }
        this.failed = false;
        this.needsLogin = false;
        Set<String> seen = new HashSet<>();
        if (!reset) {
            for (DynamicItem existing : this.items) {
                if (existing.id != null && !existing.id.isEmpty()) {
                    seen.add(existing.id);
                }
            }
        } else {
            this.items.clear();
            this.rowsView.removeAllViews();
        }
        JSONArray itemsArray = value.optJSONArray("items");
        if (itemsArray != null) {
            for (int i = 0; i < itemsArray.length(); i++) {
                JSONObject row = itemsArray.optJSONObject(i);
                if (row != null) {
                    DynamicItem next = DynamicItem.from(row);
                    if (next.id != null && !next.id.isEmpty() && !seen.contains(next.id)) {
                        seen.add(next.id);
                        addRow(next);
                    }
                }
            }
        }
        String nextOffset = value.optString("offset", "");
        if (value.optBoolean("hasMore", false) && !nextOffset.isEmpty() && !nextOffset.equals(this.offset)) {
            z = true;
        }
        this.hasMore = z;
        this.offset = nextOffset;
        if (this.items.isEmpty()) {
            showState("还没有新动态", "关注 UP 主更新后，新视频和动态会按时间出现在这里。", "刷新", R.drawable.ic_nav_dynamic, 3);
        } else {
            hideTransient();
        }
    }

    private void showLoading() {
        this.loadingView.setVisibility(0);
        this.stateView.setVisibility(8);
        this.scroll.setVisibility(4);
    }

    private void hideTransient() {
        this.loadingView.setVisibility(8);
        this.stateView.setVisibility(8);
        this.scroll.setVisibility(0);
    }

    private void showState(String title, String detail, String action, int iconRes, int actionKind) {
        this.stateTitle.setText(title);
        this.stateDetail.setText(detail);
        this.stateButton.setText(action);
        this.stateButton.setVisibility((action == null || action.isEmpty()) ? 8 : 0);
        this.stateIcon.setImageResource(iconRes);
        this.stateIcon.setColorFilter(NativeTheme.TAB_PINK);
        this.stateAction = actionKind;
        this.stateView.setVisibility(0);
        this.loadingView.setVisibility(8);
        this.scroll.setVisibility(4);
    }

    private void handleStateAction() {
        if (this.stateAction == 1) {
            if (this.onLogin != null) {
                this.onLogin.run();
            }
        } else if (this.stateAction == 2) {
            reload();
        } else if (this.stateAction == 3) {
            reload();
        }
    }

    private int dp(float value) {
        return NativeTheme.dp(getContext(), value);
    }

    private static int statusBar(Context context) {
        int id = context.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? context.getResources().getDimensionPixelSize(id) : NativeTheme.dp(context, 24.0f);
    }

    private static int navigationBar(Context context) {
        int id = context.getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        if (id > 0) {
            return context.getResources().getDimensionPixelSize(id);
        }
        return 0;
    }
}
