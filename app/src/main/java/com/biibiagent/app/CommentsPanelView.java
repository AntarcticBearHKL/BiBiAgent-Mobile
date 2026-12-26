package com.biibiagent.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RotateDrawable;
import android.graphics.drawable.TransitionDrawable;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.Log;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.CircleCrop;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;
import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.json.JSONArray;
import org.json.JSONObject;

/* JADX INFO: loaded from: classes3.dex */
final class CommentsPanelView extends FrameLayout {
    private static final int ROW_COMMENT = 0;
    private static final int ROW_MORE = 2;
    private static final int ROW_REPLY = 1;
    private static final long REPLY_PREFETCH_START_DELAY_MS = 250L;
    private static final long REPLY_PREFETCH_STEP_DELAY_MS = 30L;
    private static final String TAG = "BiiBiiAgentComments";
    private static final Map<String, Bitmap> TINT_CACHE = new HashMap<>();
    private final CommentAdapter adapter;
    private final long aid;
    private final int commentType;
    private final Context context;
    private int commentsGeneration;
    private boolean destroyed;
    private Runnable dismissListener;
    private boolean dismissing;
    private final BiliExtras extras;
    private int bottomOverlayHeight;
    private boolean hasMore;
    private FrostedBackdropView headerBlur;
    private final TextView hot;
    private final TextView latest;
    private final int[] sortTextColor = new int[2];
    private final ValueAnimator[] sortColorAnimators = new ValueAnimator[2];
    private View sortPill;
    private int sortPillIndex = -1;
    private final RecyclerView list;
    private boolean loading;
    private final Handler main;
    private int page;
    private final ExecutorService pool;
    private final Set<Long> prefetchedReplies;
    private final ExecutorService replyPool;
    private final Map<Long, ReplyState> replyStates;
    private final ArrayDeque<CommentItem> replyPrefetchQueue;
    private boolean replyPrefetchActive;
    private View.OnLayoutChangeListener pendingAnchorListener;
    private Runnable pendingAnchorCancel;
    private ContentScrollListener scrollListener;
    private final Runnable replyPrefetchPump = new Runnable() {
        @Override // java.lang.Runnable
        public void run() {
            CommentsPanelView.this.pumpReplyPrefetch();
        }
    };
    private final Runnable blurResumeRunnable = new Runnable() {
        @Override // java.lang.Runnable
        public void run() {
            if (CommentsPanelView.this.headerBlur != null) {
                CommentsPanelView.this.headerBlur.setCapturePaused(false);
            }
        }
    };
    private int sort;
    private final FrameLayout sortDock;
    private final TextView status;
    private long swipeLastAt;
    private float swipeLastX;
    private IntConsumer swipeListener;
    private float swipeStartX;
    private float swipeStartY;
    private float swipeVelocityX;
    private boolean swiping;

    /* JADX INFO: Access modifiers changed from: private */
    interface ImageAction {
        void open(List<String> list, int i);
    }

    /* JADX INFO: Access modifiers changed from: private */
    interface RunnableAction {
        void run();
    }

    CommentsPanelView(Context context, BiliApi api, BiliExtras extras, long aid) {
        this(context, api, extras, aid, 1);
    }

    CommentsPanelView(Context context, BiliApi api, BiliExtras extras, long aid, int commentType) {
        super(context);
        this.adapter = new CommentAdapter();
        this.pool = Executors.newSingleThreadExecutor();
        this.replyPool = Executors.newFixedThreadPool(3);
        this.main = new Handler(Looper.getMainLooper());
        this.replyStates = new HashMap();
        this.prefetchedReplies = new HashSet();
        this.replyPrefetchQueue = new ArrayDeque();
        this.commentsGeneration = 0;
        this.replyPrefetchActive = false;
        this.page = 1;
        this.sort = 1;
        this.loading = false;
        this.hasMore = true;
        this.destroyed = false;
        this.swipeStartX = 0.0f;
        this.swipeStartY = 0.0f;
        this.swipeLastX = 0.0f;
        this.swiping = false;
        this.swipeVelocityX = 0.0f;
        this.swipeLastAt = 0L;
        this.context = context;
        this.extras = extras;
        this.aid = aid;
        this.commentType = commentType;
        setBackgroundColor(NativeTheme.surface(context));
        setClickable(true);
        FrameLayout headerBar = new FrameLayout(context);
        headerBar.setBackgroundColor(0);
        FrameLayout.LayoutParams headerParams = new FrameLayout.LayoutParams(-1, NativeTheme.dp(context, 56.0f));
        headerParams.gravity = 48;
        addView(headerBar, headerParams);
        View headerLine = new View(context);
        headerLine.setBackgroundColor(NativeTheme.hairline(context));
        FrameLayout.LayoutParams headerLineParams = new FrameLayout.LayoutParams(-1, Math.max(1, NativeTheme.dp(context, 0.5f)));
        headerLineParams.gravity = 80;
        headerLineParams.leftMargin = NativeTheme.dp(context, 18.0f);
        headerLineParams.rightMargin = NativeTheme.dp(context, 18.0f);
        headerBar.addView(headerLine, headerLineParams);
        TextView heading = new TextView(context);
        heading.setText("评论");
        heading.setTextColor(NativeTheme.foreground(context));
        heading.setTextSize(2, 16.0f);
        heading.setLetterSpacing(0.01f);
        heading.setTypeface(NativeTheme.bodyTypeface());
        FrameLayout.LayoutParams headingParams = new FrameLayout.LayoutParams(-2, NativeTheme.dp(context, 36.0f));
        headingParams.leftMargin = NativeTheme.dp(context, 18.0f);
        headingParams.topMargin = NativeTheme.dp(context, 10.0f);
        heading.setGravity(16);
        addView(heading, headingParams);
        this.sortDock = new FrameLayout(context);
        this.sortDock.setBackground(null);
        this.sortDock.setElevation(0.0f);
        FrameLayout.LayoutParams dockParams = new FrameLayout.LayoutParams(NativeTheme.dp(context, 105.0f), NativeTheme.dp(context, 36.0f));
        dockParams.gravity = 8388661;
        dockParams.topMargin = NativeTheme.dp(context, 10.0f);
        dockParams.rightMargin = NativeTheme.dp(context, 14.0f);
        addView(this.sortDock, dockParams);
        LinearLayout sortRow = new LinearLayout(context);
        sortRow.setOrientation(0);
        sortRow.setGravity(17);
        sortRow.setPadding(NativeTheme.dp(context, 5.0f), 0, NativeTheme.dp(context, 5.0f), 0);
        this.sortPill = new View(context);
        this.sortPill.setBackground(NativeTheme.rounded(NativeTheme.tabPill(context), NativeTheme.dp(context, 10.0f)));
        this.sortDock.addView(this.sortPill, new FrameLayout.LayoutParams(0, 0, Gravity.TOP | Gravity.START));
        this.latest = new TextView(context);
        this.hot = new TextView(context);
        TextView[] textViewArr = {this.latest, this.hot};
        int i = 0;
        while (i < 2) {
            FrameLayout.LayoutParams headingParams2 = headingParams;
            TextView button = textViewArr[i];
            button.setTextSize(2, 14.0f);
            button.setLetterSpacing(0.01f);
            button.setGravity(17);
            button.setClickable(true);
            button.setBackground(null);
            button.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                           int oldLeft, int oldTop, int oldRight, int oldBottom) {
                    if ((right - left) != (oldRight - oldLeft) || left != oldLeft || top != oldTop) {
                        positionSortPill(false);
                    }
                }
            });
            sortRow.addView(button, new LinearLayout.LayoutParams(NativeTheme.dp(context, 46.0f), NativeTheme.dp(context, 30.0f)));
            i++;
            headingParams = headingParams2;
            dockParams = dockParams;
            textViewArr = textViewArr;
        }
        this.latest.setText("最新");
        this.hot.setText("最热");
        LinearLayout.LayoutParams latestParams = (LinearLayout.LayoutParams) this.latest.getLayoutParams();
        latestParams.rightMargin = NativeTheme.dp(context, 3.0f);
        this.latest.setLayoutParams(latestParams);
        this.sortDock.addView(sortRow, new FrameLayout.LayoutParams(-1, -1));
        sortRow.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if ((right - left) != (oldRight - oldLeft) || (bottom - top) != (oldBottom - oldTop)) {
                    positionSortPill(false);
                }
            }
        });
        this.sortDock.post(new Runnable() {
            @Override
            public void run() {
                positionSortPill(false);
            }
        });
        this.latest.setOnClickListener(new View.OnClickListener() {
        final CommentsPanelView f$0 = CommentsPanelView.this; // from class: com.biibiagent.app.CommentsPanelView$$ExternalSyntheticLambda1
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$new$0(view);
            }
        });
        this.hot.setOnClickListener(new View.OnClickListener() {
        final CommentsPanelView f$0 = CommentsPanelView.this; // from class: com.biibiagent.app.CommentsPanelView$$ExternalSyntheticLambda2
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                this.f$0.lambda$new$1(view);
            }
        });
        this.status = new TextView(context);
        this.status.setTextColor(NativeTheme.secondary(context));
        this.status.setTextSize(2, 14.0f);
        this.status.setGravity(17);
        this.status.setVisibility(8);
        FrameLayout.LayoutParams statusParams = new FrameLayout.LayoutParams(-1, -2);
        statusParams.gravity = 17;
        addView(this.status, statusParams);
        // Re-centered dynamically once the host reports the bottom drawer height.
        this.list = new RecyclerView(context);
        this.list.setLayoutManager(new LinearLayoutManager(context));
        this.list.setBackgroundColor(0);
        this.list.setItemAnimator(null);
        this.list.setHasFixedSize(false);
        this.list.setItemViewCacheSize(24);
        RecyclerView.RecycledViewPool recyclePool = new RecyclerView.RecycledViewPool();
        recyclePool.setMaxRecycledViews(0, 16);
        recyclePool.setMaxRecycledViews(1, 16);
        recyclePool.setMaxRecycledViews(2, 6);
        this.list.setRecycledViewPool(recyclePool);
        this.adapter.setHasStableIds(true);
        this.list.setClipToPadding(false);
        this.list.setPadding(0, NativeTheme.dp(context, 58.0f), 0, NativeTheme.dp(context, 184.0f));
        this.list.setAdapter(this.adapter);
        this.list.addOnScrollListener(new RecyclerView.OnScrollListener() {
        final CommentsPanelView f$0 = CommentsPanelView.this; // from class: com.biibiagent.app.CommentsPanelView.1
            @Override // androidx.recyclerview.widget.RecyclerView.OnScrollListener
            public void onScrollStateChanged(RecyclerView view, int newState) {
                if (newState != RecyclerView.SCROLL_STATE_IDLE) {
                    CommentsPanelView.this.cancelPendingAnchorRestore();
                }
            }

            @Override // androidx.recyclerview.widget.RecyclerView.OnScrollListener
            public void onScrolled(RecyclerView view, int dx, int dy) {
                if (CommentsPanelView.this.scrollListener != null && dy != 0) {
                    CommentsPanelView.this.scrollListener.onContentScroll(dy, view.computeVerticalScrollOffset());
                }
                if (!view.canScrollVertically(1)) {
                    CommentsPanelView.this.load(false);
                }
            }
        });
        FrameLayout contentHost = new FrameLayout(context);
        contentHost.setBackgroundColor(NativeTheme.surface(context));
        contentHost.addView(this.list, new FrameLayout.LayoutParams(-1, -1));
        addView(contentHost, new FrameLayout.LayoutParams(-1, -1));
        this.headerBlur = new FrostedBackdropView(context);
        this.headerBlur.setSource(contentHost);
        this.headerBlur.setFrameIntervalMs(45L);
        this.headerBlur.setBlurRadiusDp(NativeTheme.MAX_GLASS_BLUR_DP);
        this.headerBlur.setGpuBlurEnabled(false);
        this.headerBlur.setTint(NativeTheme.videoGlassTint(context, NativeTheme.isDark(context)));
        FrameLayout.LayoutParams headerBlurParams = new FrameLayout.LayoutParams(-1, NativeTheme.dp(context, 56.0f));
        headerBlurParams.gravity = 48;
        addView(this.headerBlur, headerBlurParams);
        headerBar.bringToFront();
        this.sortDock.bringToFront();
        heading.bringToFront();
        this.status.bringToFront();
        updateSort();
        load(true);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$0(View v) {
        Haptics.tap(v);
        switchSort(0);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$new$1(View v) {
        Haptics.tap(v);
        switchSort(1);
    }

    /**
     * Height of the bottom drawer/peek overlaid on this panel. The status label
     * is centered in the panel area that remains visible above that overlay.
     */
    void setBottomOverlayHeight(int heightPx) {
        int value = Math.max(0, heightPx);
        if (this.bottomOverlayHeight == value) return;
        this.bottomOverlayHeight = value;
        this.status.setTranslationY(-value / 2.0f);
    }

    void setOnSwipeListener(IntConsumer value) {
        this.swipeListener = value;
    }

    void setOnDismissListener(Runnable value) {
        this.dismissListener = value;
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public void dismissWithAnimation() {
        dismissAnimated(1.0f);
    }

    private void dismissAnimated(float direction) {
        if (this.dismissing) {
            return;
        }
        this.dismissing = true;
        setClickable(false);
        int width = getWidth();
        if (width <= 0) {
            if (this.dismissListener != null) {
                this.dismissListener.run();
                return;
            }
            return;
        }
        float startX = getTranslationX();
        float targetX = (direction < 0.0f ? -1.0f : 1.0f) * width;
        float remaining = Math.min(1.0f, Math.abs(targetX - startX) / Math.max(1.0f, width));
        setPivotX(width / 2.0f);
        setPivotY(getHeight() / 2.0f);
        animate().cancel();
        animate().translationX(targetX).alpha(0.0f).scaleX(0.94f).scaleY(0.94f).setInterpolator(new DecelerateInterpolator(1.4f)).setDuration(Math.max(150, Math.round((200.0f * remaining) + 140.0f))).withEndAction(new Runnable() {
        final CommentsPanelView f$0 = CommentsPanelView.this; // from class: com.biibiagent.app.CommentsPanelView$$ExternalSyntheticLambda6
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$dismissAnimated$2();
            }
        }).start();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$dismissAnimated$2() {
        if (this.dismissListener != null) {
            this.dismissListener.run();
        }
    }

    private void springBackFromSwipe() {
        if (getWidth() <= 0) {
            return;
        }
        setPivotX(getWidth() / 2.0f);
        setPivotY(getHeight() / 2.0f);
        animate().cancel();
        animate().translationX(0.0f).scaleX(1.0f).scaleY(1.0f).alpha(1.0f).setInterpolator(new DecelerateInterpolator(1.4f)).setDuration(180L).start();
    }

    void setOnContentScrollListener(ContentScrollListener value) {
        this.scrollListener = value;
    }

    private void switchSort(int next) {
        if (next == this.sort) {
            return;
        }
        this.sort = next;
        updateSort();
        load(true);
    }

    private void updateSort() {
        int i = 0;
        while (i < 2) {
            final TextView button = i == 0 ? this.latest : this.hot;
            boolean on = (i == 0 && this.sort == 0) || (i == 1 && this.sort == 1);
            Context context = this.context;
            int fg = on ? NativeTheme.tabSelected(context) : NativeTheme.tabUnselected(context);
            button.setTypeface(on ? NativeTheme.titleTypeface() : NativeTheme.bodyTypeface());
            if (this.sortTextColor[i] == 0 || this.sortTextColor[i] == fg) {
                button.setTextColor(fg);
            } else {
                ValueAnimator old = this.sortColorAnimators[i];
                if (old != null) {
                    old.cancel();
                    this.sortColorAnimators[i] = null;
                }
                ValueAnimator animator = ValueAnimator.ofObject(new ArgbEvaluator(), this.sortTextColor[i], fg);
                animator.setDuration(220L);
                animator.setInterpolator(DrawerMotion.easeOut());
                animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                    @Override
                    public void onAnimationUpdate(ValueAnimator animation) {
                        button.setTextColor((Integer) animation.getAnimatedValue());
                    }
                });
                animator.addListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        button.setTextColor(fg);
                    }
                });
                this.sortColorAnimators[i] = animator;
                animator.start();
            }
            this.sortTextColor[i] = fg;
            i++;
        }
        boolean changed = this.sortPillIndex >= 0 && this.sortPillIndex != this.sort;
        positionSortPill(changed);
    }

    private void positionSortPill(boolean animate) {
        if (this.sortDock == null || this.sortPill == null) return;
        TextView button = this.sort == 0 ? this.latest : this.hot;
        if (button == null || button.getWidth() <= 0) {
            this.sortDock.post(new Runnable() {
                @Override
                public void run() {
                    positionSortPill(false);
                }
            });
            return;
        }
        float targetX = button.getLeft();
        float targetY = button.getTop();
        FrameLayout.LayoutParams lp = this.sortPill.getLayoutParams() instanceof FrameLayout.LayoutParams
            ? (FrameLayout.LayoutParams) this.sortPill.getLayoutParams()
            : new FrameLayout.LayoutParams(0, 0, Gravity.TOP | Gravity.START);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = 0;
        int targetLpW = button.getWidth();
        int targetLpH = button.getHeight();
        int targetLpTop = Math.round(targetY);
        if (lp.width != targetLpW || lp.height != targetLpH || lp.topMargin != targetLpTop) {
            lp.width = targetLpW;
            lp.height = targetLpH;
            lp.topMargin = targetLpTop;
            this.sortPill.setLayoutParams(lp);
        }
        boolean changed = this.sortPillIndex != this.sort;
        this.sortPill.animate().cancel();
        if (animate && changed && this.sortPillIndex >= 0) {
            this.sortPill.animate().translationX(targetX)
                .setDuration(260L).setInterpolator(DrawerMotion.easeOut()).start();
        } else {
            this.sortPill.setTranslationX(targetX);
        }
        this.sortPillIndex = this.sort;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void load(final boolean reset) {
        if (this.loading) {
            return;
        }
        if (!this.hasMore && !reset) {
            return;
        }
        if (reset) {
            cancelPendingAnchorRestore();
            this.page = 1;
            this.hasMore = true;
            this.adapter.clear();
            this.replyStates.clear();
            this.commentsGeneration++;
            this.replyPrefetchQueue.clear();
            this.prefetchedReplies.clear();
            this.replyPrefetchActive = false;
            this.main.removeCallbacks(this.replyPrefetchPump);
        }
        this.loading = true;
        if (this.adapter.getItemCount() == 0) {
            this.status.setText("正在加载评论…");
            this.status.setVisibility(0);
        }
        final int requestPage = this.page;
        final int requestSort = this.sort;
        this.pool.execute(new Runnable() {
        final CommentsPanelView f$0 = CommentsPanelView.this; // from class: com.biibiagent.app.CommentsPanelView$$ExternalSyntheticLambda3
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$load$4(requestPage, requestSort, reset);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$load$4(int requestPage, int requestSort, final boolean reset) {
        final JSONObject value = this.extras.comments(this.aid, requestPage, requestSort, this.commentType);
        this.main.post(new Runnable() {
        final CommentsPanelView f$0 = CommentsPanelView.this; // from class: com.biibiagent.app.CommentsPanelView$$ExternalSyntheticLambda5
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$load$3(value, reset);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$load$3(JSONObject value, boolean reset) {
        if (this.destroyed) {
            return;
        }
        this.loading = false;
        if (value == null || !value.optBoolean("ok", false)) {
            this.status.setText(value != null ? value.optString("error", "评论加载失败") : "评论加载失败");
            this.status.setVisibility(0);
            return;
        }
        ArrayList<CommentItem> rows = new ArrayList<>();
        JSONArray array = value.optJSONArray("items");
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                JSONObject row = array.optJSONObject(i);
                if (row != null) {
                    rows.add(CommentItem.from(row));
                }
            }
        }
        if (reset) {
            this.adapter.setItems(rows);
        } else {
            this.adapter.append(rows);
        }
        this.page++;
        this.hasMore = value.optBoolean("hasMore", rows.size() >= 20);
        if (this.adapter.getItemCount() == 0) {
            this.status.setText("无评论");
            this.status.setVisibility(0);
        } else {
            this.status.setVisibility(8);
        }
        if (!rows.isEmpty()) {
            enqueueReplyPrefetches(rows, reset ? REPLY_PREFETCH_START_DELAY_MS : 0L);
        }
    }

    private void enqueueReplyPrefetches(List<CommentItem> comments, long initialDelayMs) {
        if (this.destroyed || comments == null || comments.isEmpty()) {
            return;
        }
        boolean added = false;
        for (CommentItem item : comments) {
            if (item == null || item.rpid <= 0 || item.rcount <= 0) {
                continue;
            }
            Long key = Long.valueOf(item.rpid);
            if (!this.prefetchedReplies.add(key)) {
                continue;
            }
            ReplyState state = this.replyStates.get(key);
            if (state != null && (state.loading || state.loadedOnce)) {
                continue;
            }
            this.replyPrefetchQueue.addLast(item);
            added = true;
        }
        if (added && !this.replyPrefetchActive) {
            scheduleReplyPrefetch(initialDelayMs);
        }
    }

    private void scheduleReplyPrefetch(long delayMs) {
        if (this.destroyed || this.replyPrefetchActive || this.replyPrefetchQueue.isEmpty()) {
            return;
        }
        this.main.removeCallbacks(this.replyPrefetchPump);
        this.main.postDelayed(this.replyPrefetchPump, Math.max(0L, delayMs));
    }

    private void pumpReplyPrefetch() {
        if (this.destroyed || this.replyPrefetchActive) {
            return;
        }
        CommentItem item = null;
        while (!this.replyPrefetchQueue.isEmpty()) {
            CommentItem next = this.replyPrefetchQueue.pollFirst();
            if (next == null || next.rpid <= 0) {
                continue;
            }
            ReplyState state = this.replyStates.get(Long.valueOf(next.rpid));
            if (state != null && (state.loading || state.loadedOnce)) {
                continue;
            }
            item = next;
            break;
        }
        if (item == null) {
            return;
        }
        Long key = Long.valueOf(item.rpid);
        ReplyState state = this.replyStates.get(key);
        if (state == null) {
            state = new ReplyState();
            state.total = item.rcount;
            this.replyStates.put(key, state);
        }
        this.replyPrefetchActive = true;
        Log.i(TAG, "replyPrefetch start rpid=" + item.rpid + " rcount=" + item.rcount);
        fetchReplyPage(item.rpid, 1, false, true);
    }

    private void finishReplyPrefetch() {
        this.replyPrefetchActive = false;
        if (!this.destroyed && !this.replyPrefetchQueue.isEmpty()) {
            scheduleReplyPrefetch(REPLY_PREFETCH_STEP_DELAY_MS);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void toggleReplies(CommentItem item) {
        if (item == null || item.rpid <= 0) {
            return;
        }
        ReplyState state = this.replyStates.get(Long.valueOf(item.rpid));
        int total = item.rcount;
        if (state != null) {
            total = Math.max(total, state.total);
        }
        if (total <= 0 && (state == null || state.items.isEmpty())) {
            return;
        }
        Haptics.tap(this);
        if (state == null) {
            state = new ReplyState();
            state.total = total;
            this.replyStates.put(Long.valueOf(item.rpid), state);
        }
        if (state.expanded) {
            state.expanded = false;
            commitRowChange(item.rpid);
            return;
        }
        if (state.pendingExpand) {
            RecyclerView.ViewHolder pendingHolder = this.list.findViewHolderForItemId(item.rpid);
            if (pendingHolder instanceof CommentHolder) {
                ((CommentHolder) pendingHolder).row.setReplyLoading(true);
            }
            return;
        }
        if (state.loadedOnce && !state.items.isEmpty()) {
            state.expanded = true;
            commitRowChange(item.rpid);
            return;
        }
        if (state.loadedOnce) {
            state.loadedOnce = false;
            state.nextPage = 1;
            state.hasMore = true;
        }
        state.pendingExpand = true;
        state.expanded = true;
        state.userLoading = true;
        RecyclerView.ViewHolder holder = this.list.findViewHolderForItemId(item.rpid);
        if (holder instanceof CommentHolder) {
            ((CommentHolder) holder).row.setReplyLoading(true);
        }
        if (!state.loading) {
            fetchReplyPage(item.rpid, 1, true);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void prefetchReplies(CommentItem item) {
        if (item == null) {
            return;
        }
        enqueueReplyPrefetches(java.util.Collections.singletonList(item), 0L);
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void loadMoreReplies(CommentItem item) {
        if (item == null) {
            return;
        }
        Haptics.tap(this);
        ReplyState state = this.replyStates.get(Long.valueOf(item.rpid));
        if (state == null || state.loading) {
            return;
        }
        if (state.loadedOnce && state.visible < state.items.size()) {
            state.visible = Math.min(state.items.size(), state.visible + 5);
            state.hasMore = state.visible < state.items.size() || state.serverMore;
            state.exhausted = !state.hasMore;
            commitRowChange(item.rpid);
            return;
        }
        if (state.loadedOnce && !state.hasMore) {
            return;
        }
        if (!state.loadedOnce) {
            fetchReplyPage(item.rpid, 1, true);
        } else {
            fetchReplyPage(item.rpid, state.nextPage, false);
        }
    }

    private void fetchReplyPage(long rpid, int requestPage, boolean expand) {
        fetchReplyPage(rpid, requestPage, expand, false);
    }

    private void fetchReplyPage(final long rpid, final int requestPage, final boolean expand, final boolean prefetch) {
        ReplyState state = this.replyStates.get(Long.valueOf(rpid));
        if (state == null) {
            if (prefetch) {
                finishReplyPrefetch();
            }
            return;
        }
        final int generation = this.commentsGeneration;
        state.loading = true;
        if (!prefetch) {
            state.userLoading = true;
            RecyclerView.ViewHolder holder = this.list.findViewHolderForItemId(rpid);
            if (holder instanceof CommentHolder) {
                ((CommentHolder) holder).row.setReplyLoading(true);
            }
        }
        if (state.expanded) {
            this.adapter.notifyMoreChanged(rpid);
        }
        this.replyPool.execute(new Runnable() {
        final CommentsPanelView f$0 = CommentsPanelView.this; // from class: com.biibiagent.app.CommentsPanelView$$ExternalSyntheticLambda4
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$fetchReplyPage$6(rpid, requestPage, expand, prefetch, generation);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$fetchReplyPage$6(final long rpid, final int requestPage, final boolean expand, final boolean prefetch, final int generation) {
        final JSONObject value = this.extras.commentsReplies(this.aid, rpid, requestPage, this.commentType);
        this.main.post(new Runnable() {
        final CommentsPanelView f$0 = CommentsPanelView.this; // from class: com.biibiagent.app.CommentsPanelView$$ExternalSyntheticLambda0
            @Override // java.lang.Runnable
            public final void run() {
                this.f$0.lambda$fetchReplyPage$5(rpid, expand, value, prefetch, requestPage, generation);
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$fetchReplyPage$5(long rpid, boolean expand, JSONObject value, boolean prefetch, int requestPage, int generation) {
        ReplyState current;
        boolean wantsExpand;
        if (this.destroyed || generation != this.commentsGeneration) {
            return;
        }
        current = this.replyStates.get(Long.valueOf(rpid));
        if (current == null) {
            if (prefetch) {
                finishReplyPrefetch();
            }
            return;
        }
        boolean z = false;
        current.loading = false;
        current.userLoading = false;
        if (!expand && !current.pendingExpand) {
            wantsExpand = false;
        } else {
            wantsExpand = true;
        }
        current.pendingExpand = false;
        if (value == null || !value.optBoolean("ok", false)) {
            if (current.items.isEmpty()) {
                current.hasMore = false;
                current.expanded = false;
            } else {
                current.hasMore = true;
            }
            if (wantsExpand || !prefetch) {
                commitRowChange(rpid);
            }
            if (prefetch) {
                finishReplyPrefetch();
            }
            return;
        }
        JSONArray array = value.optJSONArray("items");
        int added = 0;
        if (array != null) {
            HashSet<Long> ids = new HashSet<>();
            for (CommentItem existing : current.items) {
                ids.add(Long.valueOf(existing.rpid));
            }
            for (int i = 0; i < array.length(); i++) {
                JSONObject row = array.optJSONObject(i);
                if (row != null) {
                    CommentItem item = CommentItem.from(row);
                    if (item.rpid > 0 && ids.add(Long.valueOf(item.rpid))) {
                        current.items.add(item);
                        added++;
                    }
                }
            }
        }
        current.loadedOnce = true;
        current.nextPage = requestPage + 1;
        int total = value.optInt("count", current.total);
        current.total = Math.max(current.total, total);
        int previous = current.visible;
        current.visible = (wantsExpand || prefetch) ? Math.min(5, current.items.size()) : Math.min(current.items.size(), previous + 5);
        current.serverMore = value.optBoolean("hasMore", false);
        if (!wantsExpand && !prefetch && added == 0 && current.visible >= current.items.size()) {
            current.serverMore = false;
        }
        if (current.visible < current.items.size() || current.serverMore) {
            z = true;
        }
        current.hasMore = z;
        current.expanded = wantsExpand;
        current.exhausted = !current.hasMore;
        if (current.visible == 0 && !current.items.isEmpty()) {
            current.visible = Math.min(5, current.items.size());
        }
        if (wantsExpand || !prefetch) {
            commitRowChange(rpid);
        }
        if (prefetch) {
            finishReplyPrefetch();
        }
    }

    private void cancelPendingAnchorRestore() {
        if (this.pendingAnchorCancel != null) {
            this.main.removeCallbacks(this.pendingAnchorCancel);
            this.pendingAnchorCancel = null;
        }
        if (this.pendingAnchorListener != null) {
            this.list.removeOnLayoutChangeListener(this.pendingAnchorListener);
            this.pendingAnchorListener = null;
        }
    }

    private void scheduleAnchorRestore(final long anchorId, final int anchorTop) {
        cancelPendingAnchorRestore();
        final View.OnLayoutChangeListener listener = new View.OnLayoutChangeListener() {
            @Override // android.view.View.OnLayoutChangeListener
            public void onLayoutChange(View v, int left, int top, int right, int bottom, int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (CommentsPanelView.this.pendingAnchorListener != this) {
                    return;
                }
                CommentsPanelView.this.cancelPendingAnchorRestore();
                if (CommentsPanelView.this.destroyed
                        || CommentsPanelView.this.list.getScrollState() != RecyclerView.SCROLL_STATE_IDLE) {
                    return;
                }
                RecyclerView.ViewHolder again = CommentsPanelView.this.list.findViewHolderForItemId(anchorId);
                if (again != null) {
                    int delta = again.itemView.getTop() - anchorTop;
                    if (delta != 0) {
                        CommentsPanelView.this.list.scrollBy(0, delta);
                    }
                }
            }
        };
        this.pendingAnchorListener = listener;
        this.list.addOnLayoutChangeListener(listener);
        Runnable cancel = new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                if (CommentsPanelView.this.pendingAnchorListener == listener) {
                    CommentsPanelView.this.cancelPendingAnchorRestore();
                }
            }
        };
        this.pendingAnchorCancel = cancel;
        this.main.postDelayed(cancel, 300L);
    }

    private void commitRowChange(long rpid) {
        cancelPendingAnchorRestore();
        RecyclerView.ViewHolder commentHolder = this.list.findViewHolderForItemId(rpid);
        if (commentHolder instanceof CommentHolder) {
            ((CommentHolder) commentHolder).row.setReplyLoading(false);
        }
        LinearLayoutManager manager = (LinearLayoutManager) this.list.getLayoutManager();
        if (manager == null) {
            this.adapter.rebuildRoot(rpid);
            this.adapter.notifyMoreChanged(rpid);
            return;
        }
        int anchorPosition = manager.findFirstVisibleItemPosition();
        RecyclerView.ViewHolder anchorHolder = anchorPosition == -1 ? null : this.list.findViewHolderForAdapterPosition(anchorPosition);
        final long anchorId = anchorHolder == null ? -1L : anchorHolder.getItemId();
        final int anchorTop = anchorHolder == null ? 0 : anchorHolder.itemView.getTop();
        this.adapter.rebuildRoot(rpid);
        this.adapter.notifyMoreChanged(rpid);
        if (anchorHolder == null || anchorId == -1) {
            return;
        }
        scheduleAnchorRestore(anchorId, anchorTop);
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public void destroy() {
        this.destroyed = true;
        cancelPendingAnchorRestore();
        this.commentsGeneration++;
        this.replyPrefetchQueue.clear();
        this.replyPrefetchActive = false;
        this.main.removeCallbacks(this.replyPrefetchPump);
        animate().cancel();
        this.pool.shutdownNow();
        this.replyPool.shutdownNow();
        this.main.removeCallbacksAndMessages(null);
    }

    private void trackSwipeVelocity(MotionEvent event) {
        long now = System.currentTimeMillis();
        float x = event.getX();
        long dt = now - this.swipeLastAt;
        if (dt > 0) {
            float step = x - this.swipeLastX;
            float instant = step / (dt / 1000.0f);
            this.swipeVelocityX = (this.swipeVelocityX * 0.35f) + (0.65f * instant);
        }
        this.swipeLastX = x;
        this.swipeLastAt = now;
    }

    @Override // android.view.ViewGroup
    public boolean onInterceptTouchEvent(MotionEvent event) {
        if (this.dismissing) {
            return false;
        }
        switch (event.getActionMasked()) {
            case 0:
                animate().cancel();
                setTranslationX(0.0f);
                setScaleX(1.0f);
                setScaleY(1.0f);
                setAlpha(1.0f);
                this.swipeStartX = event.getX();
                this.swipeStartY = event.getY();
                this.swipeLastX = this.swipeStartX;
                this.swipeVelocityX = 0.0f;
                this.swipeLastAt = System.currentTimeMillis();
                this.swiping = false;
                return false;
            case 1:
            default:
                return false;
            case 2:
                float dx = event.getX() - this.swipeStartX;
                float dy = event.getY() - this.swipeStartY;
                if (this.swiping || Math.abs(dx) <= NativeTheme.dp(this.context, 24.0f) || Math.abs(dx) <= Math.abs(dy) * 1.4f) {
                    return false;
                }
                this.swiping = true;
                return true;
        }
    }

    @Override // android.view.View
    public boolean onTouchEvent(MotionEvent event) {
        if (!this.swiping) {
            return super.onTouchEvent(event);
        }
        switch (event.getActionMasked()) {
            case 1:
            case 3:
                trackSwipeVelocity(event);
                int width = Math.max(1, getWidth());
                float upDx = event.getX() - this.swipeStartX;
                boolean horizontal = Math.abs(upDx) > ((float) width) * 0.16f || Math.abs(this.swipeVelocityX) > 420.0f;
                float direction = Math.abs(upDx) > 2.0f ? upDx : this.swipeVelocityX;
                boolean cancelled = event.getActionMasked() == 3;
                this.swiping = false;
                if (horizontal && !cancelled) {
                    springBackFromSwipe();
                    if (this.dismissListener != null) {
                        performHapticFeedback(1);
                        switchSort(direction < 0.0f ? 1 : 0);
                    } else if (this.swipeListener != null) {
                        this.swipeListener.accept(upDx < 0.0f ? 1 : -1);
                    }
                } else if (getTranslationX() != 0.0f) {
                    springBackFromSwipe();
                }
                return true;
            case 2:
                trackSwipeVelocity(event);
                return true;
            default:
                return true;
        }
    }

    static Drawable tinted(Context context, int resource, int color) {
        int size = NativeTheme.dp(context, 9.5f);
        String key = resource + ":" + color + ":" + size;
        Bitmap cached;
        synchronized (TINT_CACHE) {
            cached = TINT_CACHE.get(key);
        }
        if (cached == null) {
            Drawable drawable2 = context.getDrawable(resource);
            if (drawable2 == null) {
                return null;
            }
            Drawable drawable3 = drawable2.mutate();
            drawable3.setTint(color);
            drawable3.setBounds(0, 0, size, size);
            cached = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            drawable3.draw(new Canvas(cached));
            synchronized (TINT_CACHE) {
                TINT_CACHE.put(key, cached);
            }
        }
        return new BitmapDrawable(context.getResources(), cached);
    }

    /* JADX INFO: Access modifiers changed from: private */
    final class CommentAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private final List<CommentItem> comments;
        private final List<Row> rows;

        private CommentAdapter() {
            this.comments = new ArrayList();
            this.rows = new ArrayList();
        }

        void clear() {
            this.comments.clear();
            this.rows.clear();
            notifyDataSetChanged();
        }

        void setItems(List<CommentItem> values) {
            this.comments.clear();
            if (values != null) {
                this.comments.addAll(values);
            }
            rebuildAll();
            notifyDataSetChanged();
        }

        void append(List<CommentItem> values) {
            if (values == null || values.isEmpty()) {
                return;
            }
            int start = this.rows.size();
            for (CommentItem item : values) {
                this.comments.add(item);
                this.rows.add(Row.comment(item));
            }
            notifyItemRangeInserted(start, values.size());
        }

        private void rebuildAll() {
            this.rows.clear();
            for (CommentItem item : this.comments) {
                this.rows.add(Row.comment(item));
                appendReplyRows(this.rows, item);
            }
        }

        private void appendReplyRows(List<Row> target, CommentItem root) {
            ReplyState state = (ReplyState) CommentsPanelView.this.replyStates.get(Long.valueOf(root.rpid));
            if (state == null || !state.expanded) {
                return;
            }
            int shown = Math.min(state.visible, state.items.size());
            for (int i = 0; i < shown; i++) {
                target.add(Row.reply(state.items.get(i), root.rpid));
            }
            if (state.hasMore || state.loading || state.exhausted) {
                target.add(Row.more(root));
            }
        }

        private int indexOfCommentRow(long rpid) {
            for (int i = 0; i < this.rows.size(); i++) {
                Row row = this.rows.get(i);
                if (row.type == 0 && row.item.rpid == rpid) {
                    return i;
                }
            }
            return -1;
        }

        private int indexOfMoreRow(long rpid) {
            for (int i = 0; i < this.rows.size(); i++) {
                Row row = this.rows.get(i);
                if (row.type == 2 && row.root == rpid) {
                    return i;
                }
            }
            return -1;
        }

        void rebuildRoot(long rpid) {
            int commentIndex = indexOfCommentRow(rpid);
            if (commentIndex < 0) {
                return;
            }
            int start = commentIndex + 1;
            int end = start;
            while (end < this.rows.size() && this.rows.get(end).type != 0) {
                end++;
            }
            ArrayList<Row> current = new ArrayList<>(this.rows.subList(start, end));
            ArrayList<Row> desired = new ArrayList<>();
            appendReplyRows(desired, this.rows.get(commentIndex).item);
            HashMap<Long, Row> existing = new HashMap<>();
            for (Row row : current) {
                existing.put(Long.valueOf(rowKey(row)), row);
            }
            ArrayList<Row> merged = new ArrayList<>(desired.size());
            for (Row row2 : desired) {
                Row old = existing.remove(Long.valueOf(rowKey(row2)));
                merged.add(old == null ? row2 : old);
            }
            int prefix = 0;
            int maxPrefix = Math.min(current.size(), merged.size());
            while (prefix < maxPrefix && current.get(prefix) == merged.get(prefix)) {
                prefix++;
            }
            int suffix = 0;
            int maxSuffix = Math.min(current.size() - prefix, merged.size() - prefix);
            while (suffix < maxSuffix && current.get((current.size() - 1) - suffix) == merged.get((merged.size() - 1) - suffix)) {
                suffix++;
            }
            int removed = (current.size() - prefix) - suffix;
            int inserted = (merged.size() - prefix) - suffix;
            if (removed > 0) {
                this.rows.subList(start + prefix, start + prefix + removed).clear();
                notifyItemRangeRemoved(start + prefix, removed);
            }
            if (inserted > 0) {
                this.rows.addAll(start + prefix, merged.subList(prefix, prefix + inserted));
                notifyItemRangeInserted(start + prefix, inserted);
            }
        }

        private long rowKey(Row row) {
            return row.type == 2 ? -row.root : row.item.rpid;
        }

        void notifyMoreChanged(long rpid) {
            int index = indexOfMoreRow(rpid);
            if (index >= 0) {
                notifyItemChanged(index);
            }
        }

        private void toggleRoot(long rpid) {
            for (CommentItem item : this.comments) {
                if (item.rpid == rpid) {
                    CommentsPanelView.this.toggleReplies(item);
                    return;
                }
            }
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public long getItemId(int position) {
            Row row = this.rows.get(position);
            if (row.type == 2) {
                return -row.root;
            }
            return row.item.rpid;
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public int getItemViewType(int position) {
            return this.rows.get(position).type;
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            if (viewType == 1) {
                ReplyRow row = new ReplyRow(CommentsPanelView.this.context);
                row.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
                return new ReplyHolder(row);
            }
            if (viewType == 2) {
                MoreRow row2 = new MoreRow(CommentsPanelView.this.context);
                row2.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
                return new MoreHolder(row2);
            }
            CommentRow row3 = new CommentRow(CommentsPanelView.this.context);
            row3.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            return new CommentHolder(row3);
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            final Row row = this.rows.get(position);
            ImageAction image = new ImageAction() {
        final CommentAdapter f$0 = CommentAdapter.this; // from class: com.biibiagent.app.CommentsPanelView$CommentAdapter$$ExternalSyntheticLambda0
                @Override // com.biibiagent.app.CommentsPanelView.ImageAction
                public final void open(List list, int i) {
                    this.f$0.lambda$onBindViewHolder$0(list, i);
                }
            };
            if (row.type == 1) {
                ((ReplyHolder) holder).row.setItem(row.item, image, new RunnableAction() {
        final CommentAdapter f$0 = CommentAdapter.this; // from class: com.biibiagent.app.CommentsPanelView$CommentAdapter$$ExternalSyntheticLambda1
                    @Override // com.biibiagent.app.CommentsPanelView.RunnableAction
                    public final void run() {
                        this.f$0.lambda$onBindViewHolder$1(row);
                    }
                });
            } else {
                if (row.type == 2) {
                    ((MoreHolder) holder).row.setItem(row.item, (ReplyState) CommentsPanelView.this.replyStates.get(Long.valueOf(row.root)), new RunnableAction() {
        final CommentAdapter f$0 = CommentAdapter.this; // from class: com.biibiagent.app.CommentsPanelView$CommentAdapter$$ExternalSyntheticLambda2
                        @Override // com.biibiagent.app.CommentsPanelView.RunnableAction
                        public final void run() {
                            this.f$0.lambda$onBindViewHolder$2(row);
                        }
                    }, new RunnableAction() {
        final CommentAdapter f$0 = CommentAdapter.this; // from class: com.biibiagent.app.CommentsPanelView$CommentAdapter$$ExternalSyntheticLambda3
                        @Override // com.biibiagent.app.CommentsPanelView.RunnableAction
                        public final void run() {
                            this.f$0.lambda$onBindViewHolder$3(row);
                        }
                    });
                    return;
                }
                final CommentItem item = row.item;
                ((CommentHolder) holder).row.setItem(item, (ReplyState) CommentsPanelView.this.replyStates.get(Long.valueOf(item.rpid)), new RunnableAction() {
        final CommentAdapter f$0 = CommentAdapter.this; // from class: com.biibiagent.app.CommentsPanelView$CommentAdapter$$ExternalSyntheticLambda4
                    @Override // com.biibiagent.app.CommentsPanelView.RunnableAction
                    public final void run() {
                        this.f$0.lambda$onBindViewHolder$4(item);
                    }
                }, image, position != 0);
            }
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$onBindViewHolder$0(List urls, int start) {
            CommentImageViewer.show(CommentsPanelView.this.context, urls, start);
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$onBindViewHolder$1(Row row) {
            toggleRoot(row.root);
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$onBindViewHolder$2(Row row) {
            CommentsPanelView.this.loadMoreReplies(row.item);
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$onBindViewHolder$3(Row row) {
            toggleRoot(row.root);
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$onBindViewHolder$4(CommentItem item) {
            CommentsPanelView.this.toggleReplies(item);
        }

        @Override // androidx.recyclerview.widget.RecyclerView.Adapter
        public int getItemCount() {
            return this.rows.size();
        }
    }

    static final class CommentItem {
        long rpid = 0;
        String user = "";
        String avatar = "";
        String message = "";
        int like = 0;
        int rcount = 0;
        long time = 0;
        String location = "";
        final List<String> images = new ArrayList();
        final List<Float> imageRatios = new ArrayList();
        final Map<String, String> emotes = new HashMap();

        CommentItem() {
        }

        static CommentItem from(JSONObject json) {
            CommentItem item = new CommentItem();
            item.rpid = json.optLong("rpid", 0L);
            item.user = json.optString("user", "用户");
            item.avatar = json.optString("avatar", "");
            item.message = json.optString("message", "");
            item.like = json.optInt("like", 0);
            item.rcount = json.optInt("rcount", 0);
            item.time = json.optLong("time", 0L);
            item.location = json.optString("location", "");
            JSONObject emoteJson = json.optJSONObject("emotes");
            if (emoteJson != null) {
                Iterator<String> itKeys = emoteJson.keys();
                while (itKeys.hasNext()) {
                    String key = itKeys.next();
                    String url = emoteJson.optString(key, "");
                    if (!key.isEmpty() && !url.isEmpty()) {
                        item.emotes.put(key, VideoItem.https(url));
                    }
                }
            }
            JSONArray array = json.optJSONArray("images");
            JSONArray ratios = json.optJSONArray("imageRatios");
            if (array != null) {
                for (int i = 0; i < array.length(); i++) {
                    String url2 = array.optString(i, "");
                    if (!url2.isEmpty()) {
                        item.images.add(VideoItem.https(url2));
                        float ratio = ratios == null ? 0.0f : (float) ratios.optDouble(i, 0.0d);
                        item.imageRatios.add(Float.valueOf(saneRatio(ratio)));
                    }
                }
            }
            return item;
        }

        private static float saneRatio(float value) {
            if (!Float.isFinite(value) || value <= 0.05f) {
                return 1.3333334f;
            }
            return Math.max(0.2f, Math.min(5.0f, value));
        }
    }

    private static final class ReplyState {
        boolean exhausted;
        boolean expanded;
        boolean hasMore;
        final List<CommentItem> items;
        boolean loadedOnce;
        boolean loading;
        boolean userLoading;
        int nextPage;
        boolean pendingExpand;
        boolean serverMore;
        int total;
        int visible;

        private ReplyState() {
            this.items = new ArrayList();
            this.visible = 0;
            this.nextPage = 1;
            this.total = 0;
            this.hasMore = true;
            this.loading = false;
            this.userLoading = false;
            this.expanded = false;
            this.loadedOnce = false;
            this.pendingExpand = false;
            this.exhausted = false;
            this.serverMore = false;
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    static final class DismissRoot extends FrameLayout {
        private float downX;
        private float downY;
        private boolean dragging;
        private final float fadeDistance;
        private final float fling;
        private Host host;
        private final int slop;
        private final float threshold;
        private VelocityTracker tracker;

        interface Host {
            boolean canDismiss();

            void dismiss();
        }

        DismissRoot(Context context) {
            super(context);
            this.downX = 0.0f;
            this.downY = 0.0f;
            this.dragging = false;
            this.slop = ViewConfiguration.get(context).getScaledTouchSlop();
            this.threshold = NativeTheme.dp(context, 90.0f);
            this.fling = NativeTheme.dp(context, 650.0f);
            this.fadeDistance = Math.max(1, NativeTheme.dp(context, 520.0f));
        }

        void setHost(Host value) {
            this.host = value;
        }

        private void beginDrag(MotionEvent event) {
            this.dragging = true;
            animate().cancel();
            setLayerType(View.LAYER_TYPE_HARDWARE, null);
            Haptics.tap(this);
        }

        private void cancelChildTouch(MotionEvent source) {
            try {
                MotionEvent cancel = MotionEvent.obtain(source);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
            } catch (Throwable ignored) {
            }
        }

        private void trackMovement(MotionEvent event) {
            if (this.tracker == null) return;
            // The root itself is translated/scaled while dragging, so local event
            // coordinates feed back into the drag offset. Track raw screen coordinates.
            MotionEvent copy = MotionEvent.obtain(event);
            copy.offsetLocation(event.getRawX() - event.getX(), event.getRawY() - event.getY());
            this.tracker.addMovement(copy);
            copy.recycle();
        }

        private void updateDrag(MotionEvent event) {
            // Read raw Y: getY() is inverse-transformed by this view's own drag
            // translation/scale, which makes the offset oscillate (visible jitter).
            float dy = Math.max(0.0f, event.getRawY() - this.downY);
            float progress = Math.min(1.0f, dy / Math.max(1.0f, getHeight()));
            setTranslationY(dy);
            float scale = 1.0f - 0.22f * progress;
            setScaleX(scale);
            setScaleY(scale);
            setAlpha(Math.max(0.28f, 1.0f - (dy / this.fadeDistance)));
        }

        private void finishDrag(MotionEvent event) {
            float velocity = 0.0f;
            if (this.tracker != null) {
                trackMovement(event);
                this.tracker.computeCurrentVelocity(1000);
                velocity = this.tracker.getYVelocity();
            }
            float dy = Math.max(0.0f, event.getRawY() - this.downY);
            this.dragging = false;
            recycleTracker();
            if (dy > this.threshold || velocity > this.fling) {
                performHapticFeedback(1);
                final float targetY = Math.max(getHeight() * 0.86f, dy + getHeight() * 0.24f);
                float remaining = Math.max(0.05f, (targetY - dy) / Math.max(1.0f, targetY));
                animate().cancel();
                animate().translationY(targetY).scaleX(0.86f).scaleY(0.86f).alpha(0.0f)
                    .setDuration(DrawerMotion.durationFor(false, remaining))
                    .setInterpolator(DrawerMotion.easeOut())
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            setLayerType(View.LAYER_TYPE_NONE, null);
                            if (DismissRoot.this.host != null) DismissRoot.this.host.dismiss();
                        }
                    }).start();
            } else {
                settleBack();
            }
        }

        private void settleBack() {
            if (this.dragging || getTranslationY() != 0.0f || getScaleX() != 1.0f || getAlpha() != 1.0f) {
                this.dragging = false;
                recycleTracker();
                float dy = Math.max(0.0f, getTranslationY());
                float height = Math.max(1.0f, getHeight());
                animate().cancel();
                animate().translationY(0.0f).scaleX(1.0f).scaleY(1.0f).alpha(1.0f)
                    .setDuration(DrawerMotion.settleDuration(Math.min(1.0f, dy / height)))
                    .setInterpolator(DrawerMotion.easeOut())
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            setLayerType(View.LAYER_TYPE_NONE, null);
                        }
                    }).start();
            } else {
                setLayerType(View.LAYER_TYPE_NONE, null);
            }
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (event.getPointerCount() > 1) {
                if (this.dragging) settleBack();
                return super.dispatchTouchEvent(event);
            }
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    animate().cancel();
                    setLayerType(View.LAYER_TYPE_NONE, null);
                    setTranslationY(0.0f);
                    setScaleX(1.0f);
                    setScaleY(1.0f);
                    setAlpha(1.0f);
                    this.downX = event.getRawX();
                    this.downY = event.getRawY();
                    this.dragging = false;
                    recycleTracker();
                    this.tracker = VelocityTracker.obtain();
                    trackMovement(event);
                    return super.dispatchTouchEvent(event);
                case MotionEvent.ACTION_MOVE:
                    trackMovement(event);
                    float dx = event.getRawX() - this.downX;
                    float dy = event.getRawY() - this.downY;
                    if (!this.dragging && dy > this.slop && dy > Math.abs(dx) * 1.15f
                        && (this.host == null || this.host.canDismiss())) {
                        beginDrag(event);
                        cancelChildTouch(event);
                        updateDrag(event);
                        return true;
                    }
                    if (this.dragging) {
                        updateDrag(event);
                        return true;
                    }
                    return super.dispatchTouchEvent(event);
                case MotionEvent.ACTION_UP:
                    if (this.dragging) {
                        finishDrag(event);
                        return true;
                    }
                    recycleTracker();
                    return super.dispatchTouchEvent(event);
                case MotionEvent.ACTION_CANCEL:
                    if (this.dragging) {
                        settleBack();
                        return true;
                    }
                    recycleTracker();
                    return super.dispatchTouchEvent(event);
                default:
                    return super.dispatchTouchEvent(event);
            }
        }

        private void recycleTracker() {
            if (this.tracker != null) {
                this.tracker.recycle();
                this.tracker = null;
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            animate().cancel();
            recycleTracker();
            setLayerType(View.LAYER_TYPE_NONE, null);
            super.onDetachedFromWindow();
        }
    }

    static final class ZoomImageView extends ImageView {
        private float baseScale;
        private Drawable imageDrawable;
        private final Matrix matrix;
        private float scale;
        private final ScaleGestureDetector scaleDetector;
        private final GestureDetector tapDetector;
        private float tx;
        private float ty;

        ZoomImageView(Context context) {
            super(context);
            this.matrix = new Matrix();
            this.scale = 1.0f;
            this.baseScale = 1.0f;
            this.tx = 0.0f;
            this.ty = 0.0f;
            setScaleType(ImageView.ScaleType.MATRIX);
            setBackgroundColor(ViewCompat.MEASURED_STATE_MASK);
            this.scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
        final ZoomImageView f$0 = ZoomImageView.this; // from class: com.biibiagent.app.CommentsPanelView.ZoomImageView.1
                @Override // android.view.ScaleGestureDetector.SimpleOnScaleGestureListener, android.view.ScaleGestureDetector.OnScaleGestureListener
                public boolean onScaleBegin(ScaleGestureDetector detector) {
                    if (ZoomImageView.this.getParent() != null) {
                        ZoomImageView.this.getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    return true;
                }

                @Override // android.view.ScaleGestureDetector.SimpleOnScaleGestureListener, android.view.ScaleGestureDetector.OnScaleGestureListener
                public boolean onScale(ScaleGestureDetector detector) {
                    float next = Math.max(1.0f, Math.min(4.0f, ZoomImageView.this.scale * detector.getScaleFactor()));
                    float factor = next / ZoomImageView.this.scale;
                    ZoomImageView.this.scale = next;
                    ZoomImageView.this.matrix.postScale(factor, factor, detector.getFocusX(), detector.getFocusY());
                    ZoomImageView.this.tx = 0.0f;
                    ZoomImageView.this.ty = 0.0f;
                    ZoomImageView.this.clamp();
                    ZoomImageView.this.setImageMatrix(ZoomImageView.this.matrix);
                    return true;
                }
            });
            this.tapDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
        final ZoomImageView f$0 = ZoomImageView.this; // from class: com.biibiagent.app.CommentsPanelView.ZoomImageView.2
                @Override // android.view.GestureDetector.SimpleOnGestureListener, android.view.GestureDetector.OnDoubleTapListener
                public boolean onDoubleTap(MotionEvent e) {
                    Haptics.tap(ZoomImageView.this);
                    if (ZoomImageView.this.scale > 1.01f) {
                        ZoomImageView.this.resetMatrix();
                        return true;
                    }
                    ZoomImageView.this.scale = 2.5f;
                    ZoomImageView.this.matrix.postScale(2.5f, 2.5f, e.getX(), e.getY());
                    ZoomImageView.this.clamp();
                    ZoomImageView.this.setImageMatrix(ZoomImageView.this.matrix);
                    return true;
                }

                @Override // android.view.GestureDetector.SimpleOnGestureListener, android.view.GestureDetector.OnGestureListener
                public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX, float distanceY) {
                    if (ZoomImageView.this.scale <= 1.01f) {
                        return false;
                    }
                    ZoomImageView.this.matrix.postTranslate(-distanceX, -distanceY);
                    ZoomImageView.this.clamp();
                    ZoomImageView.this.setImageMatrix(ZoomImageView.this.matrix);
                    return true;
                }
            });
        }

        void setDrawable(Drawable value) {
            this.imageDrawable = value;
            setImageDrawable(value);
            if (value instanceof android.graphics.drawable.Animatable) {
                try {
                    ((android.graphics.drawable.Animatable) value).start();
                } catch (Throwable th) {
                }
            }
            resetMatrix();
            post(new Runnable() {
                @Override // java.lang.Runnable
                public final void run() {
                    ZoomImageView.this.resetMatrix();
                }
            });
        }

        void setBitmap(Bitmap value) {
            setDrawable(new BitmapDrawable(getResources(), value));
        }

        void release() {
            if (this.imageDrawable instanceof android.graphics.drawable.Animatable) {
                try {
                    ((android.graphics.drawable.Animatable) this.imageDrawable).stop();
                } catch (Throwable th) {
                }
            }
            this.imageDrawable = null;
            setImageDrawable(null);
        }

        boolean isZoomed() {
            return this.scale > 1.01f;
        }

        /* JADX INFO: Access modifiers changed from: private */
        public void resetMatrix() {
            Drawable drawable = this.imageDrawable;
            if (drawable == null) {
                drawable = getDrawable();
            }
            int bitmapWidth = drawable == null ? 0 : drawable.getIntrinsicWidth();
            int bitmapHeight = drawable == null ? 0 : drawable.getIntrinsicHeight();
            if (bitmapWidth <= 0 || bitmapHeight <= 0 || getWidth() <= 0 || getHeight() <= 0) {
                return;
            }
            this.scale = 1.0f;
            this.tx = 0.0f;
            this.ty = 0.0f;
            // Float division: integer division truncated scales below 1 to 0,
            // collapsing any image larger than the screen into a black view.
            float sx = getWidth() / (float) bitmapWidth;
            float sy = getHeight() / (float) bitmapHeight;
            this.baseScale = Math.min(sx, sy);
            if (!(this.baseScale > 0.0f) || !Float.isFinite(this.baseScale)) {
                return;
            }
            float dx = (getWidth() - (bitmapWidth * this.baseScale)) / 2.0f;
            float dy = (getHeight() - (bitmapHeight * this.baseScale)) / 2.0f;
            this.matrix.reset();
            this.matrix.postScale(this.baseScale, this.baseScale);
            this.matrix.postTranslate(dx, dy);
            setImageMatrix(this.matrix);
        }

        /* JADX INFO: Access modifiers changed from: private */
        public void clamp() {
            Drawable drawable = this.imageDrawable;
            if (drawable == null) {
                drawable = getDrawable();
            }
            int bitmapWidth = drawable == null ? 0 : drawable.getIntrinsicWidth();
            int bitmapHeight = drawable == null ? 0 : drawable.getIntrinsicHeight();
            if (bitmapWidth <= 0 || bitmapHeight <= 0) {
                return;
            }
            float[] values = new float[9];
            this.matrix.getValues(values);
            RectF rect = new RectF(0.0f, 0.0f, bitmapWidth, bitmapHeight);
            this.matrix.mapRect(rect);
            float dx = 0.0f;
            float dy = 0.0f;
            if (rect.width() <= getWidth()) {
                dx = ((getWidth() - rect.width()) / 2.0f) - rect.left;
            } else if (rect.left > 0.0f) {
                dx = -rect.left;
            } else if (rect.right < getWidth()) {
                dx = getWidth() - rect.right;
            }
            if (rect.height() <= getHeight()) {
                dy = ((getHeight() - rect.height()) / 2.0f) - rect.top;
            } else if (rect.top > 0.0f) {
                dy = -rect.top;
            } else if (rect.bottom < getHeight()) {
                dy = getHeight() - rect.bottom;
            }
            this.matrix.postTranslate(dx, dy);
        }

        @Override // android.view.View
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            resetMatrix();
        }

        @Override // android.view.View
        public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (this.scale > 1.01f && getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
            } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
            } else if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) && this.scale <= 1.01f && getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(false);
            }
            this.scaleDetector.onTouchEvent(event);
            this.tapDetector.onTouchEvent(event);
            return true;
        }
    }

    static final class CommentImageViewer {
        CommentImageViewer() {
        }

        static void show(Context context, final List<String> urls, int start) {
            if (urls != null && !urls.isEmpty()) {
                // Snapshot the caller's list: comment rows recycle their ImageStrip
                // backing lists while browsing, which used to swap the open viewer
                // onto another comment's images.
                final List<String> items = new ArrayList<>(urls);
                final SideLyingDialog sideLyingDialog = new SideLyingDialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
                sideLyingDialog.requestWindowFeature(1);
                sideLyingDialog.setCancelable(true);
                if (sideLyingDialog.getWindow() != null) {
                    sideLyingDialog.getWindow().setBackgroundDrawable(new ColorDrawable(0));
                    sideLyingDialog.getWindow().setDimAmount(0.0f);
                    sideLyingDialog.getWindow().addFlags(1024);
                }
                DismissRoot root = new DismissRoot(context);
                root.setBackgroundColor(ViewCompat.MEASURED_STATE_MASK);
                final ViewPager2 pager = new ViewPager2(context);
                pager.setBackgroundColor(ViewCompat.MEASURED_STATE_MASK);
                root.addView(pager, new FrameLayout.LayoutParams(-1, -1));
                final TextView counter = new TextView(context);
                counter.setTextColor(NativeTheme.foreground(context));
                counter.setTextSize(2, 13.0f);
                counter.setTypeface(NativeTheme.numberTypeface());
                counter.setPadding(NativeTheme.dp(context, 12.0f), NativeTheme.dp(context, 5.0f), NativeTheme.dp(context, 12.0f), NativeTheme.dp(context, 5.0f));
                counter.setBackground(viewerButtonBackground(context, 14.0f));
                final Handler main = new Handler(Looper.getMainLooper());
                final ExecutorService downloadPool = Executors.newSingleThreadExecutor();
                FrameLayout.LayoutParams counterParams = new FrameLayout.LayoutParams(-2, -2);
                counterParams.gravity = 81;
                counterParams.bottomMargin = NativeTheme.dp(context, 96.0f);
                root.addView(counter, counterParams);
                final TextView download = new TextView(context);
                download.setText("下载图片");
                download.setTextColor(NativeTheme.foreground(context));
                download.setTextSize(2, 16.0f);
                download.setTypeface(NativeTheme.titleTypeface());
                download.setGravity(17);
                download.setPadding(NativeTheme.dp(context, 26.0f), NativeTheme.dp(context, 12.0f), NativeTheme.dp(context, 26.0f), NativeTheme.dp(context, 12.0f));
                download.setBackground(viewerButtonBackground(context, 22.0f));
                FrameLayout.LayoutParams downloadParams = new FrameLayout.LayoutParams(-2, -2);
                downloadParams.gravity = 81;
                downloadParams.bottomMargin = NativeTheme.dp(context, 28.0f);
                download.setOnClickListener(new View.OnClickListener() {
                    @Override // android.view.View.OnClickListener
                    public final void onClick(final View view) {
                        if (view.getTag() != null) {
                            return;
                        }
                        final int index = pager.getCurrentItem();
                        if (index < 0 || index >= items.size()) {
                            return;
                        }
                        Haptics.tap(view);
                        view.setTag(Boolean.TRUE);
                        download.setEnabled(false);
                        download.setAlpha(0.65f);
                        download.setText("下载中…");
                        final String target = originalImageUrl((String) items.get(index));
                        downloadPool.execute(new Runnable() {
                            @Override // java.lang.Runnable
                            public void run() {
                                final boolean saved = saveImage(context, target);
                                main.post(new Runnable() {
                                    @Override // java.lang.Runnable
                                    public void run() {
                                        if (!sideLyingDialog.isShowing()) {
                                            return;
                                        }
                                        download.setTag(null);
                                        download.setEnabled(true);
                                        download.setAlpha(1.0f);
                                        download.setText(saved ? "已保存" : "下载图片");
                                        Toast.makeText(context.getApplicationContext(), saved ? "图片已保存" : "图片保存失败", Toast.LENGTH_SHORT).show();
                                    }
                                });
                            }
                        });
                    }
                });
                root.addView(download, downloadParams);
                TextView close = new TextView(context);
                close.setText("关闭");
                close.setTextColor(NativeTheme.foreground(context));
                close.setTextSize(2, 16.0f);
                close.setTypeface(NativeTheme.titleTypeface());
                close.setGravity(17);
                close.setPadding(NativeTheme.dp(context, 22.0f), NativeTheme.dp(context, 12.0f), NativeTheme.dp(context, 22.0f), NativeTheme.dp(context, 12.0f));
                close.setBackground(viewerButtonBackground(context, 22.0f));
                FrameLayout.LayoutParams closeParams = new FrameLayout.LayoutParams(-2, -2);
                closeParams.gravity = 8388661;
                closeParams.topMargin = NativeTheme.dp(context, 28.0f);
                closeParams.rightMargin = NativeTheme.dp(context, 16.0f);
                close.setOnClickListener(new View.OnClickListener() {
                    @Override // android.view.View.OnClickListener
                    public final void onClick(View view) {
                        sideLyingDialog.dismiss();
                    }
                });
                root.addView(close, closeParams);
                final ArrayList<ZoomImageView> pages = new ArrayList<>();
                final int targetW = Math.max(1, context.getResources().getDisplayMetrics().widthPixels);
                final int targetH = Math.max(1, context.getResources().getDisplayMetrics().heightPixels);
                int initial = Math.max(0, Math.min(start, items.size() - 1));
                pager.setOffscreenPageLimit(1);
                pager.setAdapter(new RecyclerView.Adapter<ImagePageHolder>() {
                    @Override // androidx.recyclerview.widget.RecyclerView.Adapter
                    public ImagePageHolder onCreateViewHolder(ViewGroup parent, int viewType) {
                        FrameLayout holder = new FrameLayout(parent.getContext());
                        holder.setLayoutParams(new ViewGroup.LayoutParams(-1, -1));
                        ZoomImageView image = new ZoomImageView(parent.getContext());
                        holder.addView(image, new FrameLayout.LayoutParams(-1, -1));
                        ProgressBar spinner = new ProgressBar(parent.getContext(), null, android.R.attr.progressBarStyleSmall);
                        spinner.setIndeterminateTintList(ColorStateList.valueOf(-1));
                        spinner.setVisibility(8);
                        holder.addView(spinner, new FrameLayout.LayoutParams(NativeTheme.dp(parent.getContext(), 28.0f), NativeTheme.dp(parent.getContext(), 28.0f), 17));
                        TextView error = new TextView(parent.getContext());
                        error.setText("图片加载失败");
                        error.setTextColor(-3355444);
                        error.setTextSize(2, 14.0f);
                        error.setGravity(17);
                        error.setVisibility(8);
                        holder.addView(error, new FrameLayout.LayoutParams(-2, -2, 17));
                        pages.add(image);
                        return new ImagePageHolder(holder, image, spinner, error);
                    }

                    @Override // androidx.recyclerview.widget.RecyclerView.Adapter
                    public void onBindViewHolder(final ImagePageHolder holder, int position) {
                        final ZoomImageView image = holder.image;
                        final ProgressBar spinner = holder.spinner;
                        final TextView error = holder.error;
                        if (holder.target != null) {
                            Glide.with(holder.itemView).clear(holder.target);
                            holder.target = null;
                        }
                        image.setDrawable(null);
                        error.setVisibility(8);
                        spinner.setVisibility(0);
                        CustomTarget<Drawable> target = new CustomTarget<Drawable>(targetW, targetH) {
                            @Override // com.bumptech.glide.request.target.Target
                            public void onResourceReady(Drawable resource, Transition<? super Drawable> transition) {
                                error.setVisibility(8);
                                image.setDrawable(resource);
                                spinner.setVisibility(8);
                            }

                            @Override // com.bumptech.glide.request.target.Target
                            public void onLoadCleared(Drawable placeholder) {
                                image.setDrawable(null);
                                spinner.setVisibility(0);
                            }

                            @Override // com.bumptech.glide.request.target.Target
                            public void onLoadFailed(Drawable errorDrawable) {
                                spinner.setVisibility(8);
                                error.setVisibility(0);
                            }
                        };
                        holder.target = target;
                        Glide.with(image)
                                .load(ImageGlideModule.imageHost((String) items.get(position)))
                                .format(com.bumptech.glide.load.DecodeFormat.PREFER_ARGB_8888)
                                .disallowHardwareConfig()
                                .dontAnimate()
                                .into(target);
                    }

                    @Override // androidx.recyclerview.widget.RecyclerView.Adapter
                    public void onViewRecycled(ImagePageHolder holder) {
                        if (holder.target != null) {
                            Glide.with(holder.itemView).clear(holder.target);
                            holder.target = null;
                        }
                        holder.image.setDrawable(null);
                    }

                    @Override // androidx.recyclerview.widget.RecyclerView.Adapter
                    public int getItemCount() {
                        return items.size();
                    }
                });
                pager.setCurrentItem(initial, false);
                counter.setText((initial + 1) + " / " + items.size());
                pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
                    @Override // androidx.viewpager2.widget.ViewPager2.OnPageChangeCallback
                    public void onPageSelected(int position) {
                        counter.setText((position + 1) + " / " + items.size());
                        if (download.getTag() == null) {
                            download.setText("下载图片");
                        }
                    }
                });
                root.setHost(new DismissRoot.Host() {
                    @Override // com.biibiagent.app.CommentsPanelView.DismissRoot.Host
                    public boolean canDismiss() {
                        int index = pager.getCurrentItem();
                        return index < 0 || index >= pages.size() || !((ZoomImageView) pages.get(index)).isZoomed();
                    }

                    @Override // com.biibiagent.app.CommentsPanelView.DismissRoot.Host
                    public void dismiss() {
                        sideLyingDialog.dismiss();
                    }
                });
                sideLyingDialog.setContentView(root);
                sideLyingDialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
                    @Override // android.content.DialogInterface.OnDismissListener
                    public final void onDismiss(DialogInterface dialogInterface) {
                        CommentsPanelView.CommentImageViewer.lambda$show$1(pages, dialogInterface);
                        downloadPool.shutdownNow();
                        main.removeCallbacksAndMessages(null);
                    }
                });
                sideLyingDialog.show();
            }
        }

        static GradientDrawable viewerButtonBackground(Context context, float radiusDp) {
            GradientDrawable drawable = NativeTheme.rounded(NativeTheme.card(context), NativeTheme.dp(context, radiusDp));
            drawable.setStroke(Math.max(1, NativeTheme.dp(context, 0.5f)), NativeTheme.hairline(context));
            return drawable;
        }

        static String originalImageUrl(String url) {
            if (url == null || url.isEmpty()) {
                return url;
            }
            int query = url.indexOf('?');
            String base = query >= 0 ? url.substring(0, query) : url;
            String tail = query >= 0 ? url.substring(query) : "";
            int at = base.lastIndexOf('@');
            if (at > 0) {
                String suffix = base.substring(at + 1);
                if (suffix.matches("[0-9]+w_[0-9]+h\\.webp")) {
                    return base.substring(0, at) + tail;
                }
            }
            return url;
        }

        static boolean saveImage(Context context, String url) {
            if (context == null || url == null || url.isEmpty()) {
                return false;
            }
            Context app = context.getApplicationContext();
            Response response = null;
            try {
                OkHttpClient client = MediaProxy.get(app).client();
                Request request = new Request.Builder()
                        .url(url)
                        .get()
                        .header("User-Agent", MediaProxy.MEDIA_UA)
                        .header("Referer", "https://www.bilibili.com/")
                        .header("Accept-Encoding", "identity")
                        .build();
                Call call = client.newCall(request);
                call.timeout().timeout(30000L, TimeUnit.MILLISECONDS);
                response = call.execute();
                if (!response.isSuccessful()) {
                    return false;
                }
                ResponseBody body = response.body();
                if (body == null) {
                    return false;
                }
                String mime = imageMime(response.header("Content-Type"), url);
                String fileName = "BiiBiiAgent_" + System.currentTimeMillis() + "." + imageExtension(mime);
                ContentResolver resolver = app.getContentResolver();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
                    values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                    values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/BiiBiiAgent");
                    values.put(MediaStore.MediaColumns.IS_PENDING, 1);
                    Uri uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                    if (uri == null) {
                        return false;
                    }
                    OutputStream out = null;
                    try {
                        out = resolver.openOutputStream(uri);
                        if (out == null) {
                            throw new IOException("open output failed");
                        }
                        copyImage(body.byteStream(), out);
                        out.flush();
                    } catch (Throwable error) {
                        try {
                            resolver.delete(uri, null, null);
                        } catch (Throwable ignored) {
                        }
                        return false;
                    } finally {
                        if (out != null) {
                            try {
                                out.close();
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                    ContentValues done = new ContentValues();
                    done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                    try {
                        resolver.update(uri, done, null, null);
                    } catch (Throwable ignored) {
                    }
                    return true;
                }
                File dir = app.getExternalFilesDir(Environment.DIRECTORY_PICTURES);
                if (dir == null) {
                    return false;
                }
                if (!dir.exists() && !dir.mkdirs()) {
                    return false;
                }
                File file = new File(dir, fileName);
                FileOutputStream out = null;
                try {
                    out = new FileOutputStream(file);
                    copyImage(body.byteStream(), out);
                    out.flush();
                } finally {
                    if (out != null) {
                        try {
                            out.close();
                        } catch (Throwable ignored) {
                        }
                    }
                }
                MediaScannerConnection.scanFile(app, new String[]{file.getAbsolutePath()}, new String[]{mime}, null);
                return true;
            } catch (Throwable error) {
                Log.w(TAG, "image download failed", error);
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

        static String imageMime(String contentType, String url) {
            String mime = contentType == null ? "" : contentType.trim().toLowerCase(Locale.ROOT);
            int semi = mime.indexOf(';');
            if (semi >= 0) {
                mime = mime.substring(0, semi).trim();
            }
            if (mime.startsWith("image/")) {
                return mime;
            }
            String path = url == null ? "" : url;
            int query = path.indexOf('?');
            if (query >= 0) {
                path = path.substring(0, query);
            }
            String lower = path.toLowerCase(Locale.ROOT);
            if (lower.endsWith(".png")) {
                return "image/png";
            }
            if (lower.endsWith(".gif")) {
                return "image/gif";
            }
            if (lower.endsWith(".webp")) {
                return "image/webp";
            }
            if (lower.endsWith(".bmp")) {
                return "image/bmp";
            }
            return "image/jpeg";
        }

        static String imageExtension(String mime) {
            if ("image/png".equals(mime)) {
                return "png";
            }
            if ("image/gif".equals(mime)) {
                return "gif";
            }
            if ("image/webp".equals(mime)) {
                return "webp";
            }
            if ("image/bmp".equals(mime)) {
                return "bmp";
            }
            if ("image/jpeg".equals(mime) || "image/jpg".equals(mime)) {
                return "jpg";
            }
            if (mime != null && mime.startsWith("image/")) {
                String ext = mime.substring(6).replaceAll("[^a-z0-9]", "");
                if (!ext.isEmpty()) {
                    return ext;
                }
            }
            return "jpg";
        }

        static void copyImage(InputStream in, OutputStream out) throws IOException {
            byte[] buffer = new byte[65536];
            while (true) {
                int read = in.read(buffer);
                if (read < 0) {
                    break;
                }
                if (read > 0) {
                    out.write(buffer, 0, read);
                }
            }
        }

        static /* synthetic */ void lambda$show$1(ArrayList pages, DialogInterface d) {
            Iterator it = pages.iterator();
            while (it.hasNext()) {
                ZoomImageView page = (ZoomImageView) it.next();
                page.release();
            }
        }

        static final class ImagePageHolder extends RecyclerView.ViewHolder {
            final ZoomImageView image;
            final ProgressBar spinner;
            final TextView error;
            CustomTarget<Drawable> target;

            ImagePageHolder(FrameLayout itemView, ZoomImageView image, ProgressBar spinner, TextView error) {
                super(itemView);
                this.image = image;
                this.spinner = spinner;
                this.error = error;
            }
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    static final class ImageStrip extends ViewGroup {
        private ImageAction action;
        private int[] childW;
        private int[] childX;
        private int[] childY;
        private int gap;
        private int plannedHeight;
        private final List<Float> ratios;
        private int tileHeight;
        private final List<ImageView> tiles;
        private final List<String> urls;
        private final List<String> originals;

        ImageStrip(Context context) {
            super(context);
            this.tiles = new ArrayList();
            this.urls = new ArrayList();
            this.originals = new ArrayList();
            this.ratios = new ArrayList();
            this.childX = new int[0];
            this.childY = new int[0];
            this.childW = new int[0];
            this.plannedHeight = 0;
            this.gap = NativeTheme.dp(context, 6.0f);
            setVisibility(8);
        }

        void setImages(List<String> values, List<Float> sourceRatios, boolean compact, ImageAction imageAction) {
            List<String> nextUrls = new ArrayList<>();
            List<String> nextOriginals = new ArrayList<>();
            List<Float> nextRatios = new ArrayList<>();
            if (values != null) {
                int i = 0;
                while (i < values.size()) {
                    String url = values.get(i);
                    if (url != null && !url.isEmpty()) {
                        float ratio = (sourceRatios == null || i >= sourceRatios.size()) ? 0.0f : sourceRatios.get(i).floatValue();
                        if (!Float.isFinite(ratio) || ratio <= 0.05f) {
                            ratio = 1.3333334f;
                        }
                        float ratio2 = Math.max(0.2f, Math.min(5.0f, ratio));
                        nextUrls.add(ImageGlideModule.commentImageUrl(url, 540));
                        nextOriginals.add(url);
                        nextRatios.add(Float.valueOf(ratio2));
                    }
                    i++;
                }
            }
            this.action = imageAction;
            if (nextUrls.equals(this.urls) && this.tiles.size() == nextUrls.size()) {
                return;
            }
            this.urls.clear();
            this.originals.clear();
            this.ratios.clear();
            this.urls.addAll(nextUrls);
            this.originals.addAll(nextOriginals);
            this.ratios.addAll(nextRatios);
            if (this.urls.isEmpty()) {
                for (int i2 = 0; i2 < this.tiles.size(); i2++) {
                    removeView(this.tiles.get(i2));
                }
                setVisibility(8);
                this.plannedHeight = 0;
                requestLayout();
                return;
            }
            setVisibility(0);
            int tileSize = NativeTheme.dp(getContext(), 112.0f);
            this.tileHeight = tileSize;
            for (int i2 = 0; i2 < this.urls.size(); i2++) {
                ImageView image;
                if (i2 < this.tiles.size()) {
                    image = this.tiles.get(i2);
                } else {
                    image = new ImageView(getContext());
                    image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    image.setBackground(NativeTheme.rounded(NativeTheme.mediaPlaceholder(getContext()), NativeTheme.dp(getContext(), 9.0f)));
                    image.setClipToOutline(true);
                    final int index = i2;
                    image.setOnClickListener(new View.OnClickListener() {
        final ImageStrip f$0 = ImageStrip.this; // from class: com.biibiagent.app.CommentsPanelView$ImageStrip$$ExternalSyntheticLambda0
                        @Override // android.view.View.OnClickListener
                        public final void onClick(View view) {
                            this.f$0.lambda$setImages$0(index, view);
                        }
                    });
                    this.tiles.add(image);
                }
                if (image.getParent() == null) {
                    addView(image);
                }
                String url = this.urls.get(i2);
                if (!url.equals(image.getTag())) {
                    image.setTag(url);
                    String fallback = i2 < this.originals.size() ? this.originals.get(i2) : "";
                    loadTile(image, url, fallback, tileSize, true);
                }
            }
            while (this.tiles.size() > this.urls.size()) {
                ImageView extra = this.tiles.remove(this.tiles.size() - 1);
                removeView(extra);
                extra.setTag(null);
            }
            requestLayout();
            invalidate();
        }

        /**
         * Decode comment thumbnails into a plain software ARGB_8888 bitmap and
         * let ImageView FIT_CENTER do the scaling. Glide's FitCenter
         * transformation with PREFER_RGB_565 can produce an all-black bitmap on
         * some devices, which made the whole tile look empty. If the resized CDN
         * URL still fails, retry the untouched source URL once.
         */
        private void loadTile(final ImageView tile,
                              final String url,
                              final String fallback,
                              final int tileSize,
                              final boolean allowFallback) {
            Glide.with(this)
                    .load(url)
                    .override(tileSize, tileSize)
                    .format(com.bumptech.glide.load.DecodeFormat.PREFER_ARGB_8888)
                    .disallowHardwareConfig()
                    .dontTransform()
                    .dontAnimate()
                    .listener(new com.bumptech.glide.request.RequestListener<Drawable>() {
                        @Override
                        public boolean onLoadFailed(com.bumptech.glide.load.engine.GlideException e,
                                                    Object model,
                                                    com.bumptech.glide.request.target.Target<Drawable> target,
                                                    boolean isFirstResource) {
                            Log.w(TAG, "comment image failed url=" + model, e);
                            if (allowFallback && fallback != null && !fallback.isEmpty()
                                    && !fallback.equals(url)) {
                                tile.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (url.equals(tile.getTag())) {
                                            loadTile(tile, ImageGlideModule.imageHost(fallback), "", tileSize, false);
                                        }
                                    }
                                });
                            }
                            return false;
                        }

                        @Override
                        public boolean onResourceReady(Drawable resource,
                                                       Object model,
                                                       com.bumptech.glide.request.target.Target<Drawable> target,
                                                       com.bumptech.glide.load.DataSource dataSource,
                                                       boolean isFirstResource) {
                            return false;
                        }
                    })
                    .into(tile);
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$setImages$0(int index, View v) {
            Haptics.tap(v);
            if (this.action != null) {
                List<String> snapshot = new ArrayList<>(this.originals.isEmpty() ? this.urls : this.originals);
                this.action.open(snapshot, index);
            }
        }

        private void plan(int width) {
            int count = this.tiles.size();
            this.childX = new int[count];
            this.childY = new int[count];
            this.childW = new int[count];
            int size = Math.max(1, this.tileHeight);
            int x = 0;
            int y = 0;
            for (int i = 0; i < count; i++) {
                if (x > 0 && this.gap + x + size > width) {
                    x = 0;
                    y += size + this.gap;
                }
                this.childX[i] = x;
                this.childY[i] = y;
                this.childW[i] = size;
                x += this.gap + size;
            }
            this.plannedHeight = count == 0 ? 0 : y + size;
        }

        @Override // android.view.View
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int width = View.MeasureSpec.getSize(widthMeasureSpec);
            if (width <= 0) {
                width = getSuggestedMinimumWidth();
            }
            plan(width);
            for (int i = 0; i < getChildCount(); i++) {
                getChildAt(i).measure(View.MeasureSpec.makeMeasureSpec(this.childW[i], 1073741824), View.MeasureSpec.makeMeasureSpec(this.tileHeight, 1073741824));
            }
            int i2 = this.plannedHeight;
            setMeasuredDimension(width, i2);
        }

        @Override // android.view.ViewGroup, android.view.View
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            plan(Math.max(1, r - l));
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                child.layout(this.childX[i], this.childY[i], this.childX[i] + this.childW[i], this.childY[i] + this.tileHeight);
            }
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    static final class MoreRow extends LinearLayout {
        private final TextView button;

        MoreRow(Context context) {
            super(context);
            setOrientation(1);
            setPadding(NativeTheme.dp(context, 14.0f), 0, NativeTheme.dp(context, 14.0f), 0);
            this.button = new TextView(context);
            this.button.setTextSize(2, 15.0f);
            this.button.setTypeface(NativeTheme.titleTypeface());
            this.button.setGravity(17);
            addView(this.button, new LinearLayout.LayoutParams(-1, NativeTheme.dp(context, 48.0f)));
        }

        void setItem(CommentItem root, ReplyState state, final RunnableAction loadMore, final RunnableAction toggle) {
            ViewGroup.LayoutParams params = getLayoutParams();
            if (params instanceof RecyclerView.LayoutParams) {
                RecyclerView.LayoutParams rowParams = (RecyclerView.LayoutParams) params;
                rowParams.topMargin = NativeTheme.dp(getContext(), 18.0f);
                setLayoutParams(rowParams);
            }
            final boolean showMore = state != null && state.hasMore;
            final boolean loading = state != null && state.loading;
            boolean noMore = !loading && !showMore;
            this.button.setText(loading ? "加载中…" : noMore ? "没有更多回复" : "加载更多回复");
            int accent = NativeTheme.TAB_PINK;
            int gray = NativeTheme.tertiary(getContext());
            int base = noMore
                    ? Color.argb(190, Color.red(gray), Color.green(gray), Color.blue(gray))
                    : Color.argb(158, Color.red(accent), Color.green(accent), Color.blue(accent));
            this.button.setTextColor(base);
            int border = noMore
                    ? Color.argb(50, Color.red(gray), Color.green(gray), Color.blue(gray))
                    : Color.argb(87, Color.red(accent), Color.green(accent), Color.blue(accent));
            GradientDrawable outline = new GradientDrawable();
            outline.setColor(0);
            outline.setCornerRadius(NativeTheme.dp(getContext(), 3.5f));
            outline.setStroke(Math.max(1, NativeTheme.dp(getContext(), 1.0f)), border);
            this.button.setBackground(outline);
            this.button.setEnabled(showMore && !loading);
            this.button.setOnClickListener(new View.OnClickListener() {
        final MoreRow f$0 = MoreRow.this; // from class: com.biibiagent.app.CommentsPanelView$MoreRow$$ExternalSyntheticLambda0
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    CommentsPanelView.MoreRow.lambda$setItem$0(showMore, loading, loadMore, view);
                }
            });
            setOnClickListener(new View.OnClickListener() {
        final MoreRow f$0 = MoreRow.this; // from class: com.biibiagent.app.CommentsPanelView$MoreRow$$ExternalSyntheticLambda1
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    CommentsPanelView.MoreRow.lambda$setItem$1(toggle, view);
                }
            });
        }

        static /* synthetic */ void lambda$setItem$0(boolean showMore, boolean loading, RunnableAction loadMore, View v) {
            if (showMore && !loading && loadMore != null) {
                loadMore.run();
            }
        }

        static /* synthetic */ void lambda$setItem$1(RunnableAction toggle, View v) {
            if (toggle != null) {
                toggle.run();
            }
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    static final class ReplyRow extends LinearLayout {
        private final ImageView avatar;
        private final ImageStrip imageStrip;
        private final TextView likes;
        private final TextView location;
        private final TextView message;
        private final TextView name;
        private final TextView time;

        ReplyRow(Context context) {
            super(context);
            setOrientation(1);
            int indent = getResources().getDisplayMetrics().widthPixels / 10;
            setPadding(NativeTheme.dp(context, 14.0f) + indent, 0, NativeTheme.dp(context, 14.0f), 0);
            LinearLayout linearLayout = new LinearLayout(context);
            linearLayout.setOrientation(0);
            linearLayout.setGravity(16);
            addView(linearLayout, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout leftHeader = new LinearLayout(context);
            leftHeader.setOrientation(0);
            leftHeader.setGravity(16);
            linearLayout.addView(leftHeader, new LinearLayout.LayoutParams(0, -2, 5.0f));
            this.avatar = new ImageView(context);
            this.avatar.setBackground(NativeTheme.circle(NativeTheme.tertiary(context)));
            this.avatar.setClipToOutline(true);
            leftHeader.addView(this.avatar, new LinearLayout.LayoutParams(NativeTheme.dp(context, 28.0f), NativeTheme.dp(context, 28.0f)));
            this.name = new TextView(context);
            this.name.setTextColor(NativeTheme.tertiary(context));
            this.name.setTextSize(2, 14.0f);
            this.name.setTypeface(NativeTheme.titleTypeface());
            this.name.setLetterSpacing(0.025f);
            this.name.setSingleLine(true);
            this.name.setEllipsize(TextUtils.TruncateAt.END);
            this.name.setMinWidth(0);
            LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
            nameParams.leftMargin = NativeTheme.dp(context, 10.0f);
            leftHeader.addView(this.name, nameParams);
            LinearLayout metricRow = new LinearLayout(context);
            metricRow.setOrientation(0);
            metricRow.setGravity(16);
            linearLayout.addView(metricRow, new LinearLayout.LayoutParams(0, -2, 4.0f));
            this.location = new TextView(context);
            this.location.setTextColor(NativeTheme.tertiary(context));
            this.location.setTextSize(2, 12.0f);
            this.location.setTypeface(NativeTheme.bodyTypeface());
            this.location.setLetterSpacing(0.02f);
            this.location.setSingleLine(true);
            this.location.setEllipsize(TextUtils.TruncateAt.END);
            this.location.setGravity(8388627);
            this.location.setCompoundDrawablePadding(NativeTheme.dp(context, 3.0f));
            metricRow.addView(this.location, new LinearLayout.LayoutParams(0, -2, 1.5f));
            this.likes = CommentRow.metric(context);
            this.likes.setTextSize(2, 12.0f);
            metricRow.addView(this.likes, new LinearLayout.LayoutParams(0, -2, 1.5f));
            this.time = CommentRow.metric(context);
            this.time.setTextSize(2, 12.0f);
            this.time.setGravity(8388627);
            metricRow.addView(this.time, new LinearLayout.LayoutParams(0, -2, 1.0f));
            this.message = new JustifiedTextView(context);
            this.message.setTextColor((NativeTheme.foreground(context) & ViewCompat.MEASURED_SIZE_MASK) | (-620756992));
            this.message.setTextSize(2, 15.0f);
            NativeTheme.applyIosLineHeight(this.message, 25.0f);
            this.message.setLetterSpacing(0.012f);
            LinearLayout.LayoutParams messageParams = new LinearLayout.LayoutParams(-1, -2);
            messageParams.topMargin = NativeTheme.dp(context, 8.0f);
            addView(this.message, messageParams);
            this.imageStrip = new ImageStrip(context);
            LinearLayout.LayoutParams stripParams = new LinearLayout.LayoutParams(-1, -2);
            stripParams.topMargin = Math.max(0, Math.round(this.message.getLineSpacingExtra()));
            addView(this.imageStrip, stripParams);
        }

        void setItem(CommentItem item, ImageAction image, final RunnableAction toggle) {
            ViewGroup.LayoutParams params = getLayoutParams();
            if (params instanceof RecyclerView.LayoutParams) {
                RecyclerView.LayoutParams rowParams = (RecyclerView.LayoutParams) params;
                rowParams.topMargin = NativeTheme.dp(getContext(), 14.0f);
                setLayoutParams(rowParams);
            }
            this.name.setText((item.user == null || item.user.isEmpty()) ? "用户" : item.user);
            this.location.setText(CommentRow.normalizeLocation(item.location));
            this.location.setCompoundDrawablesRelativeWithIntrinsicBounds(CommentsPanelView.tinted(getContext(), R.drawable.ic_location, NativeTheme.tertiary(getContext())), (Drawable) null, (Drawable) null, (Drawable) null);
            this.likes.setText(" " + NativeTheme.count(item.like));
            this.likes.setTextColor(-41867);
            this.likes.setCompoundDrawablesRelativeWithIntrinsicBounds(CommentsPanelView.tinted(getContext(), R.drawable.ic_heart, -41867), (Drawable) null, (Drawable) null, (Drawable) null);
            this.time.setText(NativeTheme.commentTime(item.time));
            this.time.setTextColor(NativeTheme.freshnessColor(item.time));
            this.time.setCompoundDrawablesRelativeWithIntrinsicBounds(CommentsPanelView.tinted(getContext(), R.drawable.ic_clock, NativeTheme.freshnessColor(item.time)), (Drawable) null, (Drawable) null, (Drawable) null);
            this.message.setText(CommentText.build(getContext(), item.message, item.emotes, 19, this.message));
            this.imageStrip.setImages(item.images, item.imageRatios, true, image);
            if (item.avatar == null || item.avatar.isEmpty()) {
                this.avatar.setImageResource(android.R.drawable.sym_def_app_icon);
            } else {
                Glide.with(this).load(ImageGlideModule.imageHost(item.avatar)).override(NativeTheme.dp(getContext(), 76.0f), NativeTheme.dp(getContext(), 76.0f)).format(com.bumptech.glide.load.DecodeFormat.PREFER_ARGB_8888).dontAnimate().transform(new CircleCrop()).into(this.avatar);
            }
            setOnClickListener(new View.OnClickListener() {
        final ReplyRow f$0 = ReplyRow.this; // from class: com.biibiagent.app.CommentsPanelView$ReplyRow$$ExternalSyntheticLambda0
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    CommentsPanelView.ReplyRow.lambda$setItem$0(toggle, view);
                }
            });
        }

        static /* synthetic */ void lambda$setItem$0(RunnableAction toggle, View v) {
            if (toggle != null) {
                toggle.run();
            }
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    static final class CommentRow extends LinearLayout {
        private final ImageView avatar;
        private String avatarUrl;
        private final ImageStrip imageStrip;
        private final TextView likes;
        private final TextView location;
        private final TextView message;
        private final TextView name;
        private RunnableAction onToggle;
        private final LinearLayout repliesStack;
        private final TextView replyCount;
        private final Drawable replyIcon;
        private boolean replyLoading;
        private final RotateDrawable replySpinner;
        private final ValueAnimator replySpinnerAnimator;
        private final View separator;
        private final TextView time;
        private int timeIconColor = Integer.MIN_VALUE;

        CommentRow(Context context) {
            super(context);
            setOrientation(1);
            setBackgroundColor(0);
            setPadding(NativeTheme.dp(context, 14.0f), 0, NativeTheme.dp(context, 14.0f), 0);
            LinearLayout linearLayout = new LinearLayout(context);
            linearLayout.setOrientation(0);
            linearLayout.setGravity(16);
            linearLayout.setMinimumHeight(NativeTheme.dp(context, 38.0f));
            LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, -2);
            titleParams.topMargin = NativeTheme.dp(context, 15.5f);
            addView(linearLayout, titleParams);
            LinearLayout leftHeader = new LinearLayout(context);
            leftHeader.setOrientation(0);
            leftHeader.setGravity(16);
            linearLayout.addView(leftHeader, new LinearLayout.LayoutParams(0, -2, 4.5f));
            this.avatar = new ImageView(context);
            this.avatar.setBackground(NativeTheme.circle(NativeTheme.tertiary(context)));
            this.avatar.setClipToOutline(true);
            leftHeader.addView(this.avatar, new LinearLayout.LayoutParams(NativeTheme.dp(context, 38.0f), NativeTheme.dp(context, 38.0f)));
            this.name = new TextView(context);
            this.name.setTextColor(NativeTheme.tertiary(context));
            this.name.setTextSize(2, 14.0f);
            this.name.setTypeface(NativeTheme.titleTypeface());
            this.name.setLetterSpacing(0.04f);
            this.name.setSingleLine(true);
            this.name.setEllipsize(TextUtils.TruncateAt.END);
            this.name.setMinWidth(0);
            this.name.setGravity(8388627);
            LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
            nameParams.leftMargin = NativeTheme.dp(context, 10.0f);
            leftHeader.addView(this.name, nameParams);
            LinearLayout metricRow = new LinearLayout(context);
            metricRow.setOrientation(0);
            metricRow.setGravity(16);
            linearLayout.addView(metricRow, new LinearLayout.LayoutParams(0, -2, 5.5f));
            this.location = new TextView(context);
            this.location.setTextColor(NativeTheme.tertiary(context));
            this.location.setTextSize(2, 12.0f);
            this.location.setTypeface(NativeTheme.bodyTypeface());
            this.location.setLetterSpacing(0.02f);
            this.location.setSingleLine(true);
            this.location.setEllipsize(TextUtils.TruncateAt.END);
            this.location.setGravity(8388627);
            this.location.setCompoundDrawablePadding(NativeTheme.dp(context, 3.0f));
            this.location.setCompoundDrawablesRelativeWithIntrinsicBounds(CommentsPanelView.tinted(context, R.drawable.ic_location, NativeTheme.tertiary(context)), (Drawable) null, (Drawable) null, (Drawable) null);
            metricRow.addView(this.location, new LinearLayout.LayoutParams(0, -2, 1.5f));
            this.likes = metric(context);
            this.likes.setCompoundDrawablesRelativeWithIntrinsicBounds(CommentsPanelView.tinted(context, R.drawable.ic_heart, -41867), (Drawable) null, (Drawable) null, (Drawable) null);
            metricRow.addView(this.likes, new LinearLayout.LayoutParams(0, -2, 1.5f));
            this.replyCount = metric(context);
            metricRow.addView(this.replyCount, new LinearLayout.LayoutParams(0, -2, 1.5f));
            this.replyIcon = CommentsPanelView.tinted(context, R.drawable.ic_comment_bubble, NativeTheme.TAB_PINK);
            this.replySpinner = new RotateDrawable();
            this.replySpinner.setDrawable(this.replyIcon);
            this.replySpinner.setPivotX(0.5f);
            this.replySpinner.setPivotY(0.5f);
            this.replySpinner.setLevel(0);
            this.replySpinnerAnimator = ValueAnimator.ofInt(0, 10000);
            this.replySpinnerAnimator.setDuration(900L);
            this.replySpinnerAnimator.setRepeatCount(ValueAnimator.INFINITE);
            this.replySpinnerAnimator.setInterpolator(new LinearInterpolator());
            this.replySpinnerAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override // android.animation.ValueAnimator.AnimatorUpdateListener
                public void onAnimationUpdate(ValueAnimator animation) {
                    CommentRow.this.replySpinner.setLevel(((Integer) animation.getAnimatedValue()).intValue());
                }
            });
            this.time = metric(context);
            this.time.setGravity(8388627);
            this.replyCount.setCompoundDrawablesRelativeWithIntrinsicBounds(this.replyIcon, (Drawable) null, (Drawable) null, (Drawable) null);
            metricRow.addView(this.time, new LinearLayout.LayoutParams(0, -2, 1.0f));
            LinearLayout body = new LinearLayout(context);
            body.setOrientation(1);
            LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(-1, -2);
            bodyParams.topMargin = NativeTheme.dp(context, 8.0f);
            addView(body, bodyParams);
            this.message = new JustifiedTextView(context);
            this.message.setTextColor((NativeTheme.foreground(context) & ViewCompat.MEASURED_SIZE_MASK) | (-436207616));
            this.message.setTextSize(2, 15.0f);
            NativeTheme.applyIosLineHeight(this.message, 24.0f);
            this.message.setLetterSpacing(0.015f);
            this.message.setPadding(0, 0, 0, 0);
            body.addView(this.message, new LinearLayout.LayoutParams(-1, -2));
            this.imageStrip = new ImageStrip(context);
            LinearLayout.LayoutParams stripParams = new LinearLayout.LayoutParams(-1, -2);
            stripParams.topMargin = Math.max(0, Math.round(this.message.getLineSpacingExtra()));
            body.addView(this.imageStrip, stripParams);
            this.repliesStack = new LinearLayout(context);
            this.repliesStack.setOrientation(1);
            this.repliesStack.setVisibility(8);
            this.separator = new View(context);
            this.separator.setBackgroundColor(NativeTheme.commentSeparator(context));
            ViewGroup.LayoutParams separatorParams = new LinearLayout.LayoutParams(-1, Math.max(1, NativeTheme.dp(context, 0.5f)));
            addView(this.separator, 0, separatorParams);
            View.OnClickListener rowToggle = new View.OnClickListener() {
                @Override // android.view.View.OnClickListener
                public void onClick(View view) {
                    if (CommentRow.this.onToggle != null) {
                        CommentRow.this.onToggle.run();
                    }
                }
            };
            setOnClickListener(rowToggle);
        }

        static TextView metric(Context context) {
            TextView view = new TextView(context);
            view.setTextColor(NativeTheme.tertiary(context));
            view.setTextSize(2, 12.0f);
            view.setTypeface(NativeTheme.bodyTypeface());
            view.setLetterSpacing(0.03f);
            view.setSingleLine(true);
            view.setGravity(8388627);
            view.setEllipsize(TextUtils.TruncateAt.END);
            view.setCompoundDrawablePadding(NativeTheme.dp(context, 4.0f));
            return view;
        }

        void setReplyLoading(boolean loading) {
            if (this.replyLoading == loading) {
                if (loading && !this.replySpinnerAnimator.isStarted()) {
                    this.replySpinnerAnimator.start();
                }
                return;
            }
            this.replyLoading = loading;
            if (loading) {
                this.replyCount.setCompoundDrawablesRelativeWithIntrinsicBounds(this.replySpinner, (Drawable) null, (Drawable) null, (Drawable) null);
                if (!this.replySpinnerAnimator.isStarted()) {
                    this.replySpinnerAnimator.start();
                }
                this.replyCount.setAlpha(0.7f);
            } else {
                this.replySpinnerAnimator.cancel();
                this.replySpinner.setLevel(0);
                this.replyCount.setCompoundDrawablesRelativeWithIntrinsicBounds(this.replyIcon, (Drawable) null, (Drawable) null, (Drawable) null);
                this.replyCount.setAlpha(1.0f);
            }
        }

        @Override // android.view.View
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            this.replySpinnerAnimator.cancel();
        }

        void setItem(CommentItem item, ReplyState state, RunnableAction toggle, ImageAction image, boolean showsTopSeparator) {
            ViewGroup.LayoutParams params = getLayoutParams();
            if (params instanceof RecyclerView.LayoutParams) {
                RecyclerView.LayoutParams rowParams = (RecyclerView.LayoutParams) params;
                if (rowParams.topMargin != 0) {
                    rowParams.topMargin = 0;
                    setLayoutParams(rowParams);
                }
            }
            int side = NativeTheme.dp(getContext(), 14.0f);
            int top = showsTopSeparator ? NativeTheme.dp(getContext(), 18.0f) : 0;
            if (getPaddingLeft() != side || getPaddingTop() != top || getPaddingRight() != side || getPaddingBottom() != 0) {
                setPadding(side, top, side, 0);
            }
            this.name.setText((item.user == null || item.user.isEmpty()) ? "用户" : item.user);
            this.location.setText(normalizeLocation(item.location));
            this.message.setText(CommentText.build(getContext(), item.message, item.emotes, 20, this.message));
            this.time.setText(NativeTheme.commentTime(item.time));
            int timeColor = NativeTheme.freshnessColor(item.time);
            this.time.setTextColor(timeColor);
            if (timeColor != this.timeIconColor) {
                this.timeIconColor = timeColor;
                this.time.setCompoundDrawablesRelativeWithIntrinsicBounds(CommentsPanelView.tinted(getContext(), R.drawable.ic_clock, timeColor), (Drawable) null, (Drawable) null, (Drawable) null);
            }
            this.likes.setText(" " + NativeTheme.count(item.like));
            this.likes.setTextColor(-41867);
            int total = item.rcount;
            if (state != null) {
                total = Math.max(total, state.total);
            }
            boolean expandable = total > 0 || (state != null && (!state.items.isEmpty() || state.expanded));
            this.onToggle = expandable ? toggle : null;
            this.replyCount.setText(" " + NativeTheme.count(total));
            this.replyCount.setTextColor(NativeTheme.TAB_PINK);
            boolean loading = state != null && state.userLoading;
            setReplyLoading(loading);
            String nextAvatar = item.avatar == null ? "" : item.avatar;
            if (!nextAvatar.equals(this.avatarUrl)) {
                this.avatarUrl = nextAvatar;
                if (nextAvatar.isEmpty()) {
                    Glide.with(this).clear(this.avatar);
                    this.avatar.setImageResource(android.R.drawable.sym_def_app_icon);
                } else {
                    Glide.with(this).load(ImageGlideModule.imageHost(nextAvatar)).override(NativeTheme.dp(getContext(), 76.0f), NativeTheme.dp(getContext(), 76.0f)).format(com.bumptech.glide.load.DecodeFormat.PREFER_ARGB_8888).dontAnimate().transform(new CircleCrop()).into(this.avatar);
                }
            }
            this.imageStrip.setImages(item.images, item.imageRatios, false, image);
            this.repliesStack.setVisibility(8);
            this.separator.setVisibility(showsTopSeparator ? 0 : 8);
        }

        static String normalizeLocation(String raw) {
            String value = raw == null ? "" : raw.trim();
            String[] strArr = {"IP属地：", "IP属地:", "IP：", "IP:"};
            for (int i = 0; i < 4; i++) {
                String prefix = strArr[i];
                if (value.startsWith(prefix)) {
                    value = value.substring(prefix.length()).trim();
                    break;
                }
            }
            return value.isEmpty() ? "IP未知" : value;
        }
    }

    private static final class MoreHolder extends RecyclerView.ViewHolder {
        final MoreRow row;

        MoreHolder(MoreRow row) {
            super(row);
            this.row = row;
        }
    }

    private static final class ReplyHolder extends RecyclerView.ViewHolder {
        final ReplyRow row;

        ReplyHolder(ReplyRow row) {
            super(row);
            this.row = row;
        }
    }

    private static final class CommentHolder extends RecyclerView.ViewHolder {
        final CommentRow row;

        CommentHolder(CommentRow row) {
            super(row);
            this.row = row;
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    static final class Row {
        final CommentItem item;
        final long root;
        final int type;

        Row(int type, CommentItem item, long root) {
            this.type = type;
            this.item = item;
            this.root = root;
        }

        static Row comment(CommentItem item) {
            return new Row(0, item, item.rpid);
        }

        static Row reply(CommentItem item, long root) {
            return new Row(1, item, root);
        }

        static Row more(CommentItem root) {
            return new Row(2, root, root.rpid);
        }
    }
}
