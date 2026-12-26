package com.biibiagent.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class ModuleView extends FrameLayout {
    private final ModuleAdapter adapter;
    private final BiliApi api;
    private boolean barHidden;
    private final Context context;
    private String cursor;
    private String dynamicOffset;
    private final boolean embedded;
    private final BiliExtras extras;
    private int filterIndex;
    private final String[] filterLabels;
    private final int[] filterValues;
    private final LinearLayout filters;
    private final FrameLayout filterHost;
    private final ArrayList<TextView> filterChipViews = new ArrayList<>();
    private View filterPill;
    private ValueAnimator filterPillAnimator;
    private ValueAnimator filterTextAnimator;
    private final ArgbEvaluator filterArgb = new ArgbEvaluator();
    private final LinearLayout headerBar;
    private final View filterScrollView;
    private boolean hasMore;
    private long favoritesFolderId = 0L;
    private String favoritesFolderTitle = "";
    private int loadGeneration = 0;
    private final String initialTitle;
    private long lastBarChange;
    private final RecyclerView list;
    private final Listener listener;
    private boolean loading;
    private final Handler main;
    private int page;
    private final ExecutorService pool;
    private final TextView status;
    private final long targetId;
    private final TextView titleView;
    private final Type type;

    interface Listener {
        void onClose();

        void onItem(ModuleItem moduleItem);

        void onLogin();
    }

    enum Type {
        HOT,
        RANK,
        BANGUMI,
        MOVIE,
        ZONE,
        FAVORITES,
        HISTORY,
        FOLLOWING,
        DYNAMIC,
        MESSAGES,
        SEASON,
        SPACE,
        WATCH_LATER
    }

    ModuleView(Context context, BiliApi api, BiliExtras extras, Type type, long targetId, String title, Listener listener) {
        this(context, api, extras, type, targetId, title, listener, false);
    }

    ModuleView(Context context, BiliApi api, BiliExtras extras, Type type, long targetId, String title, final Listener listener, boolean embedded) {
        super(context);
        String[] stringArray;
        int[] nArray;
        this.pool = Executors.newSingleThreadExecutor();
        this.main = new Handler(Looper.getMainLooper());
        this.filterIndex = 0;
        this.barHidden = false;
        this.lastBarChange = 0L;
        this.page = 1;
        this.cursor = "";
        this.dynamicOffset = "";
        this.loading = false;
        this.hasMore = true;
        this.context = context;
        this.api = api;
        this.extras = extras;
        this.type = type;
        this.targetId = targetId;
        this.initialTitle = title;
        this.listener = listener;
        this.embedded = embedded;
        final boolean favoritesStyle = type == Type.FAVORITES;
        final boolean videoListStyle = favoritesStyle || isHistoryStyle();
        setBackgroundColor(NativeTheme.background(context));
        setClickable(true);
        LinearLayout linearLayout = new LinearLayout(context);
        this.headerBar = linearLayout;
        linearLayout.setOrientation(1);
        linearLayout.setBackground(NativeTheme.glassHeader(context));
        linearLayout.setPadding(NativeTheme.dp(context, 8.0f), embedded ? NativeTheme.dp(context, 8.0f) : TopBlur.insetTop(this) + NativeTheme.dp(context, 6.0f), NativeTheme.dp(context, 8.0f), 0);
        if (!videoListStyle) addView(linearLayout, new FrameLayout.LayoutParams(-1, -2));
        LinearLayout titleRow = new LinearLayout(context);
        titleRow.setOrientation(0);
        titleRow.setGravity(16);
        linearLayout.addView(titleRow, new LinearLayout.LayoutParams(-1, NativeTheme.dp(context, 48.0f)));
        ImageButton back = new ImageButton(context);
        back.setImageResource(R.drawable.ic_back);
        back.setBackgroundColor(0);
        back.setColorFilter(NativeTheme.foreground(context));
        back.setOnClickListener(new View.OnClickListener() {
        final ModuleView f$0 = ModuleView.this; // from class: com.biibiagent.app.ModuleView$$ExternalSyntheticLambda4
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                ModuleView.lambda$new$0(listener, view);
            }
        });
        if (embedded || videoListStyle) {
            back.setVisibility(8);
        }
        titleRow.addView(back, new LinearLayout.LayoutParams(NativeTheme.dp(context, 44.0f), NativeTheme.dp(context, 44.0f)));
        this.titleView = new TextView(context);
        this.titleView.setText(this.initialTitle);
        if (videoListStyle) {
            this.titleView.setVisibility(8);
        }
        this.titleView.setTextColor(NativeTheme.foreground(context));
        this.titleView.setTextSize(2, 20.0f);
        this.titleView.setTypeface(NativeTheme.titleTypeface());
        this.titleView.setSingleLine(true);
        this.titleView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
        titleParams.leftMargin = NativeTheme.dp(context, 4.0f);
        titleRow.addView(this.titleView, titleParams);
        if (type == Type.BANGUMI || type == Type.MOVIE) {
            if (type == Type.BANGUMI) {
                String[] stringArray2 = {"番剧", "国创", "电影"};
                stringArray = stringArray2;
            } else {
                String[] stringArray3 = {"电影", "纪录片", "电视剧"};
                stringArray = stringArray3;
            }
            this.filterLabels = stringArray;
            if (type == Type.BANGUMI) {
                int[] nArray2 = {1, 4, 2};
                nArray = nArray2;
            } else {
                int[] nArray3 = {2, 3, 5};
                nArray = nArray3;
            }
            this.filterValues = nArray;
        } else if (type == Type.ZONE) {
            this.filterLabels = new String[]{"动画", "音乐", "游戏", "科技"};
            this.filterValues = new int[]{1, 3, 4, 36};
        } else if (type == Type.MESSAGES) {
            this.filterLabels = new String[]{"回复", "@我", "点赞"};
            this.filterValues = new int[]{0, 1, 2};
        } else {
            this.filterLabels = new String[0];
            this.filterValues = new int[0];
        }
        this.filters = new LinearLayout(context);
        this.filters.setOrientation(0);
        this.filters.setGravity(16);
        this.filters.setPadding(0, 0, 0, NativeTheme.dp(context, 4.0f));
        this.filterHost = new FrameLayout(context);
        this.filterHost.addView(this.filters, new FrameLayout.LayoutParams(-2, -2));
        this.filterHost.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if ((right - left) != (oldRight - oldLeft) || (bottom - top) != (oldBottom - oldTop)) {
                    positionFilterPill(false);
                }
            }
        });
        this.filters.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if ((right - left) != (oldRight - oldLeft) || (bottom - top) != (oldBottom - oldTop)) {
                    positionFilterPill(false);
                }
            }
        });
        HorizontalScrollView filterScroll = new HorizontalScrollView(context);
        this.filterScrollView = filterScroll;
        filterScroll.setHorizontalScrollBarEnabled(false);
        filterScroll.addView(this.filterHost, new FrameLayout.LayoutParams(-2, -2));
        linearLayout.addView(filterScroll, new LinearLayout.LayoutParams(-1, -2));
        buildFilters();
        this.list = new RecyclerView(context);
        this.list.setLayoutManager(new LinearLayoutManager(context));
        this.list.setClipToPadding(false);
        if (videoListStyle) {
            this.list.setVerticalScrollBarEnabled(false);
            this.list.setHorizontalScrollBarEnabled(false);
        }
        int rowPadding = NativeTheme.dp(context, videoListStyle ? 0.0f : 16.0f);
        this.adapter = new ModuleAdapter(context, rowPadding, videoListStyle, new ModuleAdapter.OnClick() {
        final ModuleView f$0 = ModuleView.this; // from class: com.biibiagent.app.ModuleView$$ExternalSyntheticLambda5
            @Override // com.biibiagent.app.ModuleAdapter.OnClick
            public final void onClick(ModuleItem moduleItem, View view) {
                ModuleView.lambda$new$1(listener, moduleItem, view);
            }
        });
        this.list.setAdapter(this.adapter);
        this.list.addOnScrollListener(new RecyclerView.OnScrollListener() {
        final ModuleView f$0 = ModuleView.this; // from class: com.biibiagent.app.ModuleView.1
            @Override // androidx.recyclerview.widget.RecyclerView.OnScrollListener
            public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                if (!recyclerView.canScrollVertically(1)) {
                    ModuleView.this.load(false);
                }
            }
        });
        FrameLayout.LayoutParams listParams = new FrameLayout.LayoutParams(-1, -1);
        int filterHeight = this.filterLabels.length > 0 ? NativeTheme.dp(context, 40.0f) : 0;
        int headerHeight = embedded ? NativeTheme.dp(context, 56.0f) + filterHeight : TopBlur.insetTop(this) + NativeTheme.dp(context, 58.0f) + filterHeight;
        listParams.topMargin = 0;
        this.list.setClipToPadding(false);
        int historySide = videoListStyle ? NativeTheme.dp(context, 10.0f) : 0;
        int titleInset = videoListStyle ? TopBlur.insetTop(this) : headerHeight;
        int contentBottom = favoritesStyle
            ? NativeTheme.dp(context, 112.0f) + navigationBar()
            : (isHistoryStyle() ? NativeTheme.dp(context, 28.0f) + navigationBar() : NativeTheme.dp(context, 108.0f));
        this.list.setPadding(historySide, titleInset, historySide, contentBottom);
        FrameLayout contentHost = new FrameLayout(context);
        contentHost.setBackgroundColor(NativeTheme.background(context));
        contentHost.addView(this.list, listParams);
        addView(contentHost, new FrameLayout.LayoutParams(-1, -1));
        int blurHeight = videoListStyle
            ? TopBlur.insetTop(this) + NativeTheme.dp(context, 14.0f)
            : headerHeight;
        FrostedBackdropView headerBlur = new FrostedBackdropView(context);
        headerBlur.setSource(contentHost);
        FrameLayout.LayoutParams headerBlurParams = new FrameLayout.LayoutParams(-1, blurHeight);
        headerBlurParams.gravity = Gravity.TOP;
        addView(headerBlur, headerBlurParams);
        if (videoListStyle) {
            // Same status-bar frosted fade as the home video feed, with no title bar.
            TopBlur.install(this, headerBlur, 14);
        } else if (!embedded) {
            TopBlur.install(this, headerBlur, (this.filterLabels.length > 0 ? 40 : 0) + 58);
        } else {
            headerBlur.setFadeBottom(true);
            headerBlur.setGpuBlurEnabled(false);
            headerBlur.setBlurRadiusDp(44.0f);
            headerBlur.setTint(NativeTheme.glassBarColor(context));
            headerBlur.setFadeStops(0.0f, 1.0f);
        }
        if (!videoListStyle) linearLayout.bringToFront();
        this.status = new TextView(context);
        this.status.setTextColor(NativeTheme.secondary(context));
        this.status.setTextSize(2, 11.0f);
        this.status.setGravity(17);
        this.status.setVisibility(8);
        FrameLayout.LayoutParams statusParams = new FrameLayout.LayoutParams(-2, -2);
        statusParams.gravity = 17;
        addView(this.status, statusParams);
        load(true);
    }

    static /* synthetic */ void lambda$new$0(Listener listener, View v) {
        if (listener != null) {
            listener.onClose();
        }
    }

    static /* synthetic */ void lambda$new$1(Listener listener, ModuleItem item, View source) {
        if (listener != null) {
            listener.onItem(item);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void updateToolbar(int dy, int position) {
        if (Math.abs(dy) < 3) {
            return;
        }
        boolean hide = dy > 0 && position > NativeTheme.dp(this.context, 20.0f);
        if (position <= 8) {
            hide = false;
        }
        long now = System.currentTimeMillis();
        if (hide == this.barHidden && dy >= 0) {
            return;
        }
        if (hide && now - this.lastBarChange < 120) {
            return;
        }
        this.barHidden = hide;
        this.lastBarChange = now;
        if (this.context instanceof MainActivity) {
            ((MainActivity) this.context).setBottomBarHidden(hide);
        }
    }

    private boolean isHistoryStyle() {
        return this.type == Type.HISTORY || this.type == Type.WATCH_LATER;
    }

    private int statusBar() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : NativeTheme.dp(this.context, 24.0f);
    }

    private int navigationBar() {
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : 0;
    }

    private void buildFilters() {
        if (this.filterPillAnimator != null) {
            this.filterPillAnimator.cancel();
            this.filterPillAnimator = null;
        }
        if (this.filterTextAnimator != null) {
            this.filterTextAnimator.cancel();
            this.filterTextAnimator = null;
        }
        this.filters.removeAllViews();
        this.filterChipViews.clear();
        if (this.filterPill != null && this.filterPill.getParent() == this.filterHost) {
            this.filterHost.removeView(this.filterPill);
        }
        this.filterPill = null;
        if (this.filterLabels.length == 0) {
            return;
        }
        this.filterPill = new View(this.context);
        this.filterPill.setBackground(NativeTheme.rounded(NativeTheme.tabPill(this.context), NativeTheme.dp(this.context, 10.0f)));
        this.filterHost.addView(this.filterPill, 0, new FrameLayout.LayoutParams(0, 0));
        int i = 0;
        while (i < this.filterLabels.length) {
            final int index = i;
            TextView chip = new TextView(this.context);
            chip.setText(this.filterLabels[i]);
            chip.setTextSize(2, 12.0f);
            chip.setGravity(17);
            chip.setPadding(NativeTheme.dp(this.context, 14.0f), NativeTheme.dp(this.context, 6.0f), NativeTheme.dp(this.context, 14.0f), NativeTheme.dp(this.context, 6.0f));
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    ModuleView.this.onFilterClicked(index, view);
                }
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.rightMargin = NativeTheme.dp(this.context, 8.0f);
            this.filters.addView(chip, params);
            this.filterChipViews.add(chip);
            styleFilterChip(chip, i == this.filterIndex);
            i++;
        }
        this.filterHost.post(new Runnable() {
            @Override
            public void run() {
                positionFilterPill(false);
            }
        });
    }

    private void onFilterClicked(int index, View v) {
        if (this.filterIndex == index) {
            return;
        }
        Haptics.tap(v);
        int previous = this.filterIndex;
        this.filterIndex = index;
        animateFilterStyles(previous, index);
        positionFilterPill(true);
        this.page = 1;
        this.cursor = "";
        this.dynamicOffset = "";
        this.hasMore = true;
        this.loading = false;
        this.adapter.setItems(new ArrayList());
        this.load(true);
    }

    private void styleFilterChip(TextView chip, boolean active) {
        chip.setTextColor(active ? NativeTheme.tabSelected(this.context) : NativeTheme.tabUnselected(this.context));
        chip.setTypeface(active ? NativeTheme.titleTypeface() : NativeTheme.bodyTypeface());
        chip.setBackground(null);
    }

    private int blendFilterColor(int from, int to, float t) {
        Integer value = (Integer) this.filterArgb.evaluate(Math.max(0f, Math.min(1f, t)), from, to);
        return value == null ? to : value;
    }

    private void animateFilterStyles(int previous, int next) {
        if (this.filterChipViews.isEmpty()) return;
        if (this.filterTextAnimator != null) {
            this.filterTextAnimator.cancel();
            this.filterTextAnimator = null;
        }
        int count = this.filterChipViews.size();
        final int[] from = new int[count];
        final int[] to = new int[count];
        for (int i = 0; i < count; i += 1) {
            TextView chip = this.filterChipViews.get(i);
            boolean active = i == next;
            chip.setTypeface(active ? NativeTheme.titleTypeface() : NativeTheme.bodyTypeface());
            from[i] = chip.getCurrentTextColor();
            to[i] = active ? NativeTheme.tabSelected(this.context) : NativeTheme.tabUnselected(this.context);
        }
        if (previous == next) {
            for (int i = 0; i < count; i += 1) this.filterChipViews.get(i).setTextColor(to[i]);
            return;
        }
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(220L);
        animator.setInterpolator(DrawerMotion.easeOut());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = ((Float) animation.getAnimatedValue()).floatValue();
                for (int i = 0; i < count && i < filterChipViews.size(); i += 1) {
                    filterChipViews.get(i).setTextColor(blendFilterColor(from[i], to[i], t));
                }
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (filterTextAnimator == animation) filterTextAnimator = null;
                if (cancelled) return;
                for (int i = 0; i < count && i < filterChipViews.size(); i += 1) {
                    filterChipViews.get(i).setTextColor(to[i]);
                }
            }
        });
        this.filterTextAnimator = animator;
        animator.start();
    }

    private void positionFilterPill(boolean animate) {
        if (this.filterHost == null || this.filterPill == null || this.filterIndex < 0
            || this.filterIndex >= this.filterChipViews.size()) {
            return;
        }
        final TextView chip = this.filterChipViews.get(this.filterIndex);
        if (chip.getWidth() <= 0 || chip.getHeight() <= 0) {
            if (animate) {
                this.filterHost.post(new Runnable() {
                    @Override
                    public void run() {
                        positionFilterPill(false);
                    }
                });
            }
            return;
        }
        int targetW = chip.getWidth();
        int targetH = chip.getHeight();
        float targetX = this.filters.getLeft() + chip.getLeft();
        int targetY = this.filters.getTop() + chip.getTop();
        if (this.filterPillAnimator != null) {
            this.filterPillAnimator.cancel();
            this.filterPillAnimator = null;
        }
        FrameLayout.LayoutParams lp = this.filterPill.getLayoutParams() instanceof FrameLayout.LayoutParams
            ? (FrameLayout.LayoutParams) this.filterPill.getLayoutParams()
            : new FrameLayout.LayoutParams(0, 0, Gravity.TOP | Gravity.START);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = 0;
        float fromX = this.filterPill.getTranslationX();
        int fromW = lp.width;
        int fromH = lp.height;
        int fromY = lp.topMargin;
        if (!animate || fromW <= 0 || fromH <= 0) {
            if (lp.width != targetW || lp.height != targetH || lp.topMargin != targetY) {
                lp.width = targetW;
                lp.height = targetH;
                lp.topMargin = targetY;
                this.filterPill.setLayoutParams(lp);
            }
            this.filterPill.setTranslationX(targetX);
            return;
        }
        final FrameLayout.LayoutParams params = lp;
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(250L);
        animator.setInterpolator(DrawerMotion.easeOut());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = ((Float) animation.getAnimatedValue()).floatValue();
                params.width = Math.round(fromW + (targetW - fromW) * t);
                params.height = Math.round(fromH + (targetH - fromH) * t);
                params.topMargin = Math.round(fromY + (targetY - fromY) * t);
                params.gravity = Gravity.TOP | Gravity.START;
                params.leftMargin = 0;
                filterPill.setLayoutParams(params);
                filterPill.setTranslationX(fromX + (targetX - fromX) * t);
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (filterPillAnimator == animation) filterPillAnimator = null;
                if (cancelled || filterPill == null) return;
                params.width = targetW;
                params.height = targetH;
                params.topMargin = targetY;
                params.gravity = Gravity.TOP | Gravity.START;
                params.leftMargin = 0;
                filterPill.setLayoutParams(params);
                filterPill.setTranslationX(targetX);
            }
        });
        this.filterPillAnimator = animator;
        animator.start();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void load(final boolean reset) {
        String str;
        if (this.loading) {
            return;
        }
        if (!this.hasMore && !reset) {
            return;
        }
        if (reset) {
            this.page = 1;
            this.cursor = "";
            this.dynamicOffset = "";
            this.hasMore = true;
        }
        this.loading = true;
        if (this.adapter.itemCount() == 0) {
            this.status.setText("正在加载…");
            this.status.setVisibility(0);
        }
        final int requestPage = this.page;
        final String requestCursor = this.cursor;
        final String requestDynamicOffset = this.dynamicOffset;
        final int seasonType = this.filterValues.length > 0 ? this.filterValues[this.filterIndex] : 0;
        if (this.type != Type.MESSAGES) {
            str = "";
        } else if (this.filterIndex == 1) {
            str = "at";
        } else {
            str = this.filterIndex == 2 ? "like" : "reply";
        }
        final String messageFilter = str;
        final long requestFavFolder = this.favoritesFolderId;
        final int requestGeneration = ++this.loadGeneration;
        this.pool.execute(new Runnable() {
        final ModuleView f$0 = ModuleView.this; // from class: com.biibiagent.app.ModuleView$$ExternalSyntheticLambda3
            @Override // java.lang.Runnable
            public final void run() {
                try {
                    this.f$0.lambda$load$4(requestPage, seasonType, requestCursor, requestDynamicOffset, messageFilter, requestFavFolder, reset, requestGeneration);
                } catch (Exception ignored) {
                }
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$load$4(int requestPage, int seasonType, String requestCursor, String requestDynamicOffset, String messageFilter, long requestFavFolder, final boolean reset, final int requestGeneration) throws Exception {
        final JSONObject value;
        switch (this.type) {
            case HOT:
                value = this.api.popular(requestPage, 20);
                break;
            case RANK:
                value = this.extras.ranking(requestPage);
                break;
            case BANGUMI:
            case MOVIE:
                value = this.extras.bangumi(requestPage, seasonType);
                break;
            case ZONE:
                value = this.extras.zone(seasonType, requestPage);
                break;
            case FAVORITES:
                value = this.extras.favorites(requestFavFolder, requestPage);
                break;
            case HISTORY:
                value = this.extras.history(requestPage, requestCursor);
                break;
            case WATCH_LATER:
                value = this.extras.watchLater(requestPage);
                break;
            case FOLLOWING:
                value = this.extras.following(requestPage);
                break;
            case DYNAMIC:
                value = this.extras.dynamicFeed(requestDynamicOffset, "");
                break;
            case MESSAGES:
                value = this.extras.messages(requestPage, messageFilter);
                break;
            case SEASON:
                value = this.extras.season(this.targetId);
                break;
            default:
                value = this.extras.space(this.targetId, requestPage, "pubdate");
                break;
        }
        this.main.post(new Runnable() {
        final ModuleView f$0 = ModuleView.this; // from class: com.biibiagent.app.ModuleView$$ExternalSyntheticLambda1
            @Override // java.lang.Runnable
            public final void run() {
                if (requestGeneration != loadGeneration) {
                    return;
                }
                this.f$0.lambda$load$3(value, reset);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    /* JADX INFO: renamed from: apply, reason: merged with bridge method [inline-methods] */
    public void lambda$load$3(JSONObject value, boolean reset) {
        this.loading = false;
        if (value == null || !value.optBoolean("ok", false)) {
            String error = value != null ? value.optString("error", "加载失败") : "加载失败";
            if (this.adapter.itemCount() == 0) {
                this.status.setText(error);
                this.status.setVisibility(0);
                if (error.contains("登录") && this.listener != null) {
                    this.status.setOnClickListener(new View.OnClickListener() {
        final ModuleView f$0 = ModuleView.this; // from class: com.biibiagent.app.ModuleView$$ExternalSyntheticLambda0
                        @Override // android.view.View.OnClickListener
                        public final void onClick(View view) {
                            this.f$0.lambda$apply$5(view);
                        }
                    });
                    return;
                }
                return;
            }
            return;
        }
        if (this.type == Type.FAVORITES) {
            long resolvedFolder = value.optLong("folderId", this.favoritesFolderId);
            if (resolvedFolder > 0) {
                this.favoritesFolderId = resolvedFolder;
            }
            String resolvedTitle = value.optString("folderTitle", "");
            if (resolvedTitle != null && !resolvedTitle.isEmpty()) {
                this.favoritesFolderTitle = resolvedTitle;
            }
        }
        ArrayList<ModuleItem> rows = new ArrayList<>();
        if (this.type == Type.SEASON) {
            JSONArray episodes = value.optJSONArray("episodes");
            this.titleView.setText(value.optString("title", this.initialTitle));
            if (episodes != null) {
                for (int i = 0; i < episodes.length(); i++) {
                    JSONObject row = episodes.optJSONObject(i);
                    if (row != null) {
                        ModuleItem episode = ModuleItem.fromEpisode(row);
                        episode.meta = "第 " + (i + 1) + " 话";
                        rows.add(episode);
                    }
                }
            }
            this.hasMore = false;
        } else {
            JSONArray array = value.optJSONArray("items");
            if (array != null) {
                for (int i2 = 0; i2 < array.length(); i2++) {
                    JSONObject row2 = array.optJSONObject(i2);
                    if (row2 != null) {
                        switch (this.type) {
                            case BANGUMI:
                            case MOVIE:
                                rows.add(ModuleItem.fromSeason(row2));
                                break;
                            case MESSAGES:
                                rows.add(ModuleItem.fromMessage(row2));
                                break;
                            default:
                                rows.add(ModuleItem.fromVideo(row2));
                                break;
                        }
                    }
                }
            }
            if (this.type == Type.DYNAMIC) {
                String nextOffset = value.optString("offset", "");
                this.hasMore = (!value.optBoolean("hasMore", false) || nextOffset.isEmpty() || nextOffset.equals(this.dynamicOffset)) ? false : true;
                this.dynamicOffset = nextOffset;
            } else {
                this.hasMore = value.optBoolean("hasMore", !rows.isEmpty());
                if (this.type == Type.HISTORY) {
                    String next = value.optString("next", "");
                    this.cursor = next;
                    this.hasMore = !next.isEmpty();
                }
            }
        }
        this.adapter.append(rows);
        this.page++;
        this.status.setVisibility((rows.isEmpty() && this.adapter.itemCount() == 0) ? 0 : 8);
        if (rows.isEmpty() && this.adapter.itemCount() == 0) {
            this.status.setText(this.type == Type.MESSAGES ? "暂无消息" : this.type == Type.WATCH_LATER ? "暂无稍后再看" : "暂无内容");
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$apply$5(View v) {
        this.listener.onLogin();
    }

    View tourHeader() {
        return this.headerBar;
    }

    boolean hasFilters() {
        return this.filterLabels != null && this.filterLabels.length > 0;
    }

    void destroy() {
        if (this.filterPillAnimator != null) {
            this.filterPillAnimator.cancel();
            this.filterPillAnimator = null;
        }
        if (this.filterTextAnimator != null) {
            this.filterTextAnimator.cancel();
            this.filterTextAnimator = null;
        }
        this.loadGeneration += 1;
        this.pool.shutdownNow();
        this.main.removeCallbacksAndMessages(null);
    }

    void reload() {
        this.loading = false;
        this.adapter.setItems(new ArrayList());
        this.page = 1;
        this.cursor = "";
        this.dynamicOffset = "";
        this.hasMore = true;
        load(true);
    }

    boolean isFullscreenPage() {
        return this.type == Type.HISTORY || this.type == Type.WATCH_LATER;
    }

    boolean isFavorites() {
        return this.type == Type.FAVORITES;
    }

    void syncFavoriteChanged(long aid, long folderId, boolean faved) {
        if (this.type != Type.FAVORITES || aid <= 0 || faved) return;
        if (folderId > 0 && this.favoritesFolderId > 0 && folderId != this.favoritesFolderId) {
            return;
        }
        int removed = this.adapter == null ? 0 : this.adapter.removeByAid(aid);
        if (removed > 0 && this.adapter.itemCount() == 0 && !this.loading && this.status != null) {
            this.status.setText("还没有收藏的视频");
            this.status.setVisibility(0);
        }
    }

    long currentFavoriteFolderId() {
        return this.favoritesFolderId;
    }

    String currentFavoriteFolderTitle() {
        return this.favoritesFolderTitle;
    }

    void selectFavoriteFolder(long folderId, String title) {
        if (folderId <= 0) {
            return;
        }
        if (this.favoritesFolderId == folderId && this.adapter.itemCount() > 0) {
            return;
        }
        this.favoritesFolderId = folderId;
        this.favoritesFolderTitle = title == null ? "" : title;
        this.loading = false;
        this.page = 1;
        this.cursor = "";
        this.dynamicOffset = "";
        this.hasMore = true;
        this.adapter.setItems(new ArrayList());
        if (this.status != null) {
            this.status.setText("正在加载…");
            this.status.setVisibility(0);
        }
        if (this.list != null) {
            this.list.animate().cancel();
            this.list.setAlpha(0.35f);
            this.list.animate().alpha(1f).setDuration(220L)
                .setInterpolator(DrawerMotion.easeOut()).start();
        }
        this.load(true);
    }
}
