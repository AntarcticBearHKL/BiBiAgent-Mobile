package com.biibiagent.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.ImageSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.util.Base64;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.bumptech.glide.Glide;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Video-scoped AI window shown inside the shared bottom drawer.
 *
 * One video -> one window with four content tabs:
 *   0 速览    overview paragraphs written incrementally by the quick analysis
 *   1 分析    structured insights written incrementally by the analysis process
 *   2 时间轴  full-video chapters/clips, tap to seek
 *   3 提问    immediate Q&A transcript + composer (never waits for the two analyses)
 *
 * The top-right icon switches to the raw agent conversation (process steps) and
 * back; the default view is always the content tabs. Incomplete tabs show a
 * skeleton screen instead of status text, and content is diffed into stable rows
 * so incremental inserts animate without rebuilding the list or jumping scroll.
 */
final class VideoAiPanel extends LinearLayout {
    static final int TAB_OVERVIEW = 0;
    static final int TAB_ADVANCED = 1;
    static final int TAB_TIMELINE = 2;
    static final int TAB_ASK = 3;
    private static final String[] TAB_LABELS = {"速览", "分析", "时间轴", "提问"};
    private static final long POLL_MS = 360L;
    private static final int CACHE_LIMIT = 8;

    interface Callbacks {
        AgentEngine engine();
        void onCloseRequested();
        void onSeekRequested(String bvid, double seconds);
        boolean canSeek(String bvid);
        /** Current playback position in seconds, or a negative value when unavailable. */
        double currentPlaybackSeconds();
        default void onOpenVideo(VideoItem item) {}
        default void onAskFrameRemoved() {}
        default VideoItem cachedVideo(String bvid) { return null; }
        default void requestVideo(String bvid, MarkdownRenderer.VideoCardCallback callback) {
            if (callback != null) callback.onResult(null);
        }
    }

    private static final class Snapshot {
        String bvid = "";
        String title = "";
        String cover = "";
        String upName = "";
        double durationS;
        JSONObject bundle;
        AgentModels.Chat chat;
        boolean analyzing;
        boolean quickActive;
        boolean analysisActive;
        boolean askActive;
        String sig = "";
    }

    private static final class RowEntry {
        String key;
        String sig;
        View view;
    }

    private interface RowBinder<T> {
        String keyOf(T item);
        String sigOf(T item);
        View createView(T item);
        void bindView(View view, T item);
    }

    /** Generic keyed incremental list: reuses row views, updates in place, animates only new rows. */
    private final class IncrementalList<T> {
        private final LinearLayout box;
        private final LinkedHashMap<String, RowEntry> entries = new LinkedHashMap<>();
        private boolean builtOnce;

        IncrementalList(LinearLayout box) {
            this.box = box;
        }

        boolean render(List<T> items, boolean allowAnimate, RowBinder<T> binder) {
            LinkedHashMap<String, T> desired = new LinkedHashMap<>();
            if (items != null) {
                for (int i = 0; i < items.size(); i += 1) {
                    T item = items.get(i);
                    if (item == null) continue;
                    String key = binder.keyOf(item);
                    if (key == null || key.isEmpty()) key = "row-" + i;
                    String unique = key;
                    int n = 2;
                    while (desired.containsKey(unique)) {
                        unique = key + "#" + n;
                        n += 1;
                    }
                    desired.put(unique, item);
                }
            }
            boolean changed = false;
            Iterator<Map.Entry<String, RowEntry>> it = entries.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<String, RowEntry> e = it.next();
                if (!desired.containsKey(e.getKey())) {
                    RowEntry entry = e.getValue();
                    if (entry != null && entry.view != null && entry.view.getParent() == box) {
                        box.removeView(entry.view);
                    }
                    it.remove();
                    changed = true;
                }
            }
            boolean animate = allowAnimate && builtOnce && box.isShown();
            int index = 0;
            for (Map.Entry<String, T> de : desired.entrySet()) {
                String key = de.getKey();
                T item = de.getValue();
                RowEntry entry = entries.get(key);
                boolean isNew = false;
                if (entry == null) {
                    View v = binder.createView(item);
                    if (v == null) continue;
                    entry = new RowEntry();
                    entry.key = key;
                    entry.sig = binder.sigOf(item);
                    entry.view = v;
                    entries.put(key, entry);
                    isNew = true;
                } else {
                    String sig = binder.sigOf(item);
                    if (sig == null) sig = "";
                    if (!sig.equals(entry.sig)) {
                        binder.bindView(entry.view, item);
                        entry.sig = sig;
                        changed = true;
                    }
                }
                int at = box.indexOfChild(entry.view);
                if (at != index) {
                    ViewGroup.LayoutParams lp = entry.view.getLayoutParams();
                    if (entry.view.getParent() instanceof ViewGroup) {
                        ((ViewGroup) entry.view.getParent()).removeView(entry.view);
                    }
                    int insertAt = Math.min(index, box.getChildCount());
                    if (lp != null) box.addView(entry.view, insertAt, lp);
                    else box.addView(entry.view, insertAt);
                    changed = true;
                }
                if (isNew) {
                    changed = true;
                    if (animate) animateInsert(entry.view, false);
                }
                index += 1;
            }
            builtOnce = true;
            return changed;
        }

        void clear() {
            box.removeAllViews();
            entries.clear();
            builtOnce = false;
        }

        int count() {
            return entries.size();
        }
    }

    private static final class OverviewRow {
        final String key;
        final String text;

        OverviewRow(String key, String text) {
            this.key = key;
            this.text = text;
        }
    }

    private static final class InsightRow {
        static final int TYPE_MAIN = 0;
        static final int TYPE_SECTION = 1;
        static final int TYPE_POINT = 2;
        final int type;
        final String key;
        final String a;
        final String b;

        InsightRow(int type, String key, String a, String b) {
            this.type = type;
            this.key = key;
            this.a = a == null ? "" : a;
            this.b = b == null ? "" : b;
        }
    }

    private static final class TimelineRowData {
        final String key;
        final String sig;
        final double start;
        final double end;
        final String title;
        final String reason;
        final boolean isAd;

        TimelineRowData(String key, String sig, double start, double end,
                        String title, String reason, boolean isAd) {
            this.key = key;
            this.sig = sig;
            this.start = start;
            this.end = end;
            this.title = title;
            this.reason = reason;
            this.isAd = isAd;
        }
    }

    private static final class AskRowData {
        final String key;
        final String sig;
        final AgentModels.Step step;
        final boolean user;

        AskRowData(String key, String sig, AgentModels.Step step, boolean user) {
            this.key = key;
            this.sig = sig;
            this.step = step;
            this.user = user;
        }
    }

    private static final class ProcessRowData {
        final String key;
        final String sig;
        final AgentModels.Step step;

        ProcessRowData(String key, String sig, AgentModels.Step step) {
            this.key = key;
            this.sig = sig;
            this.step = step;
        }
    }

    private static final class EmptyState {
        final LinearLayout root;
        final TextView button;

        EmptyState(LinearLayout root, TextView button) {
            this.root = root;
            this.button = button;
        }
    }

    private final Context context;
    private final Callbacks callbacks;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService pollPool = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable task) {
            Thread t = new Thread(task, "biibiagent-video-ai-poll");
            t.setDaemon(true);
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            return t;
        }
    });
    private final ExecutorService actionPool = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable task) {
            Thread t = new Thread(task, "biibiagent-video-ai-action");
            t.setDaemon(true);
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            return t;
        }
    });
    private final Map<String, Snapshot> cache = new LinkedHashMap<String, Snapshot>(CACHE_LIMIT + 2, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Snapshot> eldest) {
            return size() > CACHE_LIMIT;
        }
    };

    // header + tabs
    private final LinearLayout topBar;
    private final FrameLayout tabRowWrap;
    private final LinearLayout tabRow;
    private final LinearLayout convTabsWrap;
    private final TextView[] convTabViews = new TextView[3];
    private final ImageView conversationToggle;
    private final TextView[] tabViews = new TextView[4];
    private final View tabIndicator;
    private ValueAnimator tabStyleAnimator;
    private final android.animation.ArgbEvaluator argbEvaluator = new android.animation.ArgbEvaluator();

    // body + tab containers
    private final FrameLayout bodyHost;
    private final FrameLayout tabHost;
    private final ScrollView overviewScroll;
    private final LinearLayout overviewContent;
    private final LinearLayout overviewItems;
    private final TextView overviewPendingStatus;
    private final VideoAiSkeletonView overviewSkeleton;
    private final EmptyState overviewEmpty;
    private final ScrollView advancedScroll;
    private final LinearLayout advancedContent;
    private final LinearLayout advancedItems;
    private final TextView advancedPendingStatus;
    private final VideoAiSkeletonView advancedSkeleton;
    private final EmptyState advancedEmpty;
    private final ScrollView timelineScroll;
    private final LinearLayout timelineContent;
    private final LinearLayout timelineItems;
    private final TextView timelinePendingStatus;
    private final VideoAiSkeletonView timelineSkeleton;
    private final EmptyState timelineEmpty;
    private final LinearLayout askTab;
    private final ScrollView askScroll;
    private final LinearLayout askContent;
    private final LinearLayout askItems;
    private final TextView askPendingStatus;
    private final VideoAiSkeletonView askPendingSkeleton;
    private final EmptyState askEmpty;
    private final LinearLayout askAttachment;
    private final FrameLayout askFrameThumb;
    private final ImageView askFrameImage;
    private final TextView askFrameThumbHint;
    private final TextView askFrameTitle;
    private final TextView askFrameSub;
    private final TextView askFrameClose;
    private TextView askEmptyKicker;
    private TextView askEmptyTitle;
    private TextView askEmptyDesc;
    private final TextView[] askSuggestionViews = new TextView[3];
    private final EditText askInput;
    private final TextView askSend;
    private FrostedInputBox askInputBox;
    private final ScrollView conversationScroll;
    private final LinearLayout conversationContent;
    private final LinearLayout conversationItems;
    private final TextView conversationPendingStatus;
    private final VideoAiSkeletonView conversationSkeleton;
    private final EmptyState conversationEmpty;

    private final IncrementalList<OverviewRow> overviewList;
    private final IncrementalList<InsightRow> advancedList;
    private final IncrementalList<TimelineRowData> timelineList;
    private final IncrementalList<AskRowData> askList;
    private final IncrementalList<ProcessRowData> conversationList;

    private final ScrollView[] scrollViews = new ScrollView[4];
    private View backdropSource;
    private ValueAnimator tabContentAnimator;

    // state
    private boolean bound;
    private boolean killed;
    private String bvid = "";
    private String chatId = "";
    private String fallbackTitle = "";
    private String fallbackCover = "";
    private int tab = TAB_OVERVIEW;
    private int generation = 0;
    private boolean loading;
    private boolean starting;
    private boolean sending;
    private boolean askAutoFollow = true;
    private boolean askPendingVisible;
    private boolean showConversation;
    private static final int ASK_FRAME_NONE = 0;
    private static final int ASK_FRAME_CAPTURING = 1;
    private static final int ASK_FRAME_READY = 2;
    private static final int ASK_FRAME_FAILED = 3;
    private int askFrameState = ASK_FRAME_NONE;
    private String askFramePath = "";
    private String askFrameLabel = "";
    private double askFrameSeconds = 0.0;
    private String queuedAskQuestion = "";
    private int askRequestSerial = 0;
    private final ExecutorService framePool = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable task) {
            Thread t = new Thread(task, "biibiagent-video-ai-frame");
            t.setDaemon(true);
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            return t;
        }
    });
    private final Map<String, Bitmap> frameCache = new LinkedHashMap<String, Bitmap>(32, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Bitmap> eldest) {
            return size() > 48;
        }
    };
    private final Set<String> frameLoading = new HashSet<>();
    private final Map<String, List<TimelineRowView>> timelinePreviewWaiters = new HashMap<>();
    private Snapshot snap;
    private final int[] scrollY = {0, 0, 0, 0};
    private final int[] convScrollY = {0, 0, 0};
    private int convTab = 0;
    private static final long TIMELINE_HIGHLIGHT_MS = 200L;
    private final Runnable timelineHighlightRunnable = new Runnable() {
        @Override
        public void run() {
            if (!bound || killed) return;
            if (tab == TAB_TIMELINE && !showConversation) updateTimelineHighlight();
            main.removeCallbacks(this);
            main.postDelayed(this, TIMELINE_HIGHLIGHT_MS);
        }
    };
    private final Set<String> convExpandedKeys = new HashSet<>();

    private final Runnable pollRunnable = new Runnable() {
        @Override
        public void run() {
            if (bound && !killed) fetchSnapshot();
        }
    };

    VideoAiPanel(Context context, Callbacks callbacks) {
        super(context);
        this.context = context;
        this.callbacks = callbacks;
        setOrientation(VERTICAL);
        setBackgroundColor(0);
        setClickable(true);

        // ----- switched tab strip + top-right conversation toggle icon
        this.topBar = new LinearLayout(context);
        this.topBar.setOrientation(HORIZONTAL);
        this.topBar.setGravity(Gravity.CENTER_VERTICAL);
        this.topBar.setBackgroundColor(0);
        this.topBar.setPadding(dp(13), dp(8), dp(10), dp(8));

        this.tabRowWrap = new FrameLayout(context);
        this.tabIndicator = new View(context);
        this.tabIndicator.setBackground(NativeTheme.rounded(NativeTheme.tabPill(context), dp(10)));
        this.tabRowWrap.addView(this.tabIndicator,
            new FrameLayout.LayoutParams(0, dp(42), Gravity.TOP | Gravity.START));
        this.tabRow = new LinearLayout(context);
        this.tabRow.setOrientation(HORIZONTAL);
        for (int i = 0; i < 4; i += 1) {
            final int index = i;
            TextView tabView = new TextView(context);
            tabView.setText(TAB_LABELS[i]);
            tabView.setGravity(Gravity.CENTER);
            tabView.setSingleLine(true);
            tabView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.4f);
            tabView.setContentDescription(TAB_LABELS[i]);
            tabView.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    Haptics.tap(v);
                    switchTab(index, true);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            lp.leftMargin = dp(2);
            lp.rightMargin = dp(2);
            this.tabRow.addView(tabView, lp);
            this.tabViews[i] = tabView;
        }
        this.tabRowWrap.addView(this.tabRow, new FrameLayout.LayoutParams(-1, dp(42)));
        this.tabRowWrap.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if ((right - left) != (oldRight - oldLeft)) positionTabIndicator(tab, false);
            }
        });
        this.topBar.addView(this.tabRowWrap, new LinearLayout.LayoutParams(0, dp(42), 1f));

        this.convTabsWrap = new LinearLayout(context);
        this.convTabsWrap.setOrientation(HORIZONTAL);
        this.convTabsWrap.setGravity(Gravity.CENTER_VERTICAL);
        this.convTabsWrap.setPadding(dp(6), 0, dp(6), 0);
        this.convTabsWrap.setVisibility(GONE);
        String[] convLabels = {"简介", "分析", "提问"};
        for (int i = 0; i < 3; i += 1) {
            final int convIndex = i;
            TextView cv = new TextView(context);
            cv.setText(convLabels[i]);
            cv.setGravity(Gravity.CENTER);
            cv.setSingleLine(true);
            cv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.4f);
            cv.setPadding(dp(16), 0, dp(16), 0);
            cv.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    Haptics.tap(v);
                    switchConversationTab(convIndex);
                }
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, dp(32));
            clp.leftMargin = dp(2);
            clp.rightMargin = dp(2);
            clp.gravity = Gravity.CENTER_VERTICAL;
            this.convTabsWrap.addView(cv, clp);
            this.convTabViews[i] = cv;
        }
        this.topBar.addView(this.convTabsWrap, new LinearLayout.LayoutParams(0, dp(42), 1f));

        this.conversationToggle = new ImageView(context);
        this.conversationToggle.setImageResource(R.drawable.ic_video_ai_conversation);
        this.conversationToggle.setScaleType(ImageView.ScaleType.FIT_CENTER);
        this.conversationToggle.setPadding(dp(8), dp(8), dp(8), dp(8));
        this.conversationToggle.setContentDescription("查看对话内容");
        this.conversationToggle.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                Haptics.tap(v);
                setConversationMode(!showConversation);
            }
        });
        LinearLayout.LayoutParams toggleLp = new LinearLayout.LayoutParams(dp(36), dp(36));
        toggleLp.leftMargin = dp(6);
        this.topBar.addView(this.conversationToggle, toggleLp);
        addView(this.topBar, new LinearLayout.LayoutParams(-1, -2));

        View line = new View(context);
        line.setBackgroundColor(NativeTheme.hairline(context));
        addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.6f))));

        // ----- body host: content tabs + conversation view
        this.bodyHost = new FrameLayout(context);
        this.tabHost = new FrameLayout(context);
        this.bodyHost.addView(this.tabHost, new FrameLayout.LayoutParams(-1, -1));
        addView(this.bodyHost, new LinearLayout.LayoutParams(-1, 0, 1f));

        // 0) 速览
        this.overviewScroll = makeScroll();
        this.overviewScroll.setOnScrollChangeListener(new OnScrollChangeListener() {
            @Override
            public void onScrollChange(View view, int scrollX, int scrollYValue, int oldScrollX, int oldScrollY) {
                scrollY[TAB_OVERVIEW] = scrollYValue;
            }
        });
        this.overviewContent = new LinearLayout(context);
        this.overviewContent.setOrientation(VERTICAL);
        this.overviewContent.setPadding(dp(16), dp(12), dp(16), dp(28) + navBarInset());
        this.overviewItems = new LinearLayout(context);
        this.overviewItems.setOrientation(VERTICAL);
        this.overviewContent.addView(this.overviewItems, new LinearLayout.LayoutParams(-1, -2));
        this.overviewPendingStatus = buildLiveStatus();
        LinearLayout.LayoutParams overviewStatusLp = new LinearLayout.LayoutParams(-1, -2);
        overviewStatusLp.topMargin = dp(2);
        overviewStatusLp.bottomMargin = dp(6);
        this.overviewContent.addView(this.overviewPendingStatus, overviewStatusLp);
        this.overviewSkeleton = new VideoAiSkeletonView(context);
        this.overviewSkeleton.setMode(VideoAiSkeletonView.MODE_OVERVIEW);
        this.overviewSkeleton.setVisibility(GONE);
        LinearLayout.LayoutParams skLp = new LinearLayout.LayoutParams(-1, -2);
        skLp.topMargin = dp(2);
        this.overviewContent.addView(this.overviewSkeleton, skLp);
        this.overviewEmpty = buildEmptyState("这个视频还没有速览",
            "分析会边读边写速览，想到一段就插入一段。");
        this.overviewEmpty.root.setVisibility(GONE);
        this.overviewContent.addView(this.overviewEmpty.root, new LinearLayout.LayoutParams(-1, -2));
        this.overviewScroll.addView(this.overviewContent, new ScrollView.LayoutParams(-1, -2));
        this.tabHost.addView(this.overviewScroll, new FrameLayout.LayoutParams(-1, -1));
        this.scrollViews[TAB_OVERVIEW] = this.overviewScroll;

        // 1) 分析
        this.advancedScroll = makeScroll();
        this.advancedScroll.setOnScrollChangeListener(new OnScrollChangeListener() {
            @Override
            public void onScrollChange(View view, int scrollX, int scrollYValue, int oldScrollX, int oldScrollY) {
                scrollY[TAB_ADVANCED] = scrollYValue;
            }
        });
        this.advancedContent = new LinearLayout(context);
        this.advancedContent.setOrientation(VERTICAL);
        this.advancedContent.setPadding(dp(16), dp(12), dp(16), dp(28) + navBarInset());
        this.advancedItems = new LinearLayout(context);
        this.advancedItems.setOrientation(VERTICAL);
        this.advancedContent.addView(this.advancedItems, new LinearLayout.LayoutParams(-1, -2));
        this.advancedPendingStatus = buildLiveStatus();
        LinearLayout.LayoutParams advancedStatusLp = new LinearLayout.LayoutParams(-1, -2);
        advancedStatusLp.topMargin = dp(2);
        advancedStatusLp.bottomMargin = dp(6);
        this.advancedContent.addView(this.advancedPendingStatus, advancedStatusLp);
        this.advancedSkeleton = new VideoAiSkeletonView(context);
        this.advancedSkeleton.setMode(VideoAiSkeletonView.MODE_ANALYSIS);
        this.advancedSkeleton.setVisibility(GONE);
        LinearLayout.LayoutParams askLp = new LinearLayout.LayoutParams(-1, -2);
        askLp.topMargin = dp(2);
        this.advancedContent.addView(this.advancedSkeleton, askLp);
        this.advancedEmpty = buildEmptyState("还没有分析",
            "分析会边读边写信息点，想到一条就插入一条。");
        this.advancedEmpty.root.setVisibility(GONE);
        this.advancedContent.addView(this.advancedEmpty.root, new LinearLayout.LayoutParams(-1, -2));
        this.advancedScroll.addView(this.advancedContent, new ScrollView.LayoutParams(-1, -2));
        this.tabHost.addView(this.advancedScroll, new FrameLayout.LayoutParams(-1, -1));
        this.scrollViews[TAB_ADVANCED] = this.advancedScroll;

        // 2) 时间轴
        this.timelineScroll = makeScroll();
        this.timelineScroll.setOnScrollChangeListener(new OnScrollChangeListener() {
            @Override
            public void onScrollChange(View view, int scrollX, int scrollYValue, int oldScrollX, int oldScrollY) {
                scrollY[TAB_TIMELINE] = scrollYValue;
            }
        });
        this.timelineContent = new LinearLayout(context);
        this.timelineContent.setOrientation(VERTICAL);
        this.timelineContent.setPadding(dp(8), dp(10), dp(8), dp(28) + navBarInset());
        this.timelineItems = new LinearLayout(context);
        this.timelineItems.setOrientation(VERTICAL);
        this.timelineContent.addView(this.timelineItems, new LinearLayout.LayoutParams(-1, -2));
        this.timelinePendingStatus = buildLiveStatus();
        LinearLayout.LayoutParams timelineStatusLp = new LinearLayout.LayoutParams(-1, -2);
        timelineStatusLp.topMargin = dp(2);
        timelineStatusLp.bottomMargin = dp(6);
        this.timelineContent.addView(this.timelinePendingStatus, timelineStatusLp);
        this.timelineSkeleton = new VideoAiSkeletonView(context);
        this.timelineSkeleton.setMode(VideoAiSkeletonView.MODE_TIMELINE);
        this.timelineSkeleton.setVisibility(GONE);
        LinearLayout.LayoutParams tlLp = new LinearLayout.LayoutParams(-1, -2);
        tlLp.topMargin = dp(2);
        this.timelineContent.addView(this.timelineSkeleton, tlLp);
        this.timelineEmpty = buildEmptyState("还没有时间轴",
            "分析会随进度生成整期分段，点一下就能跳转。");
        this.timelineEmpty.root.setVisibility(GONE);
        this.timelineContent.addView(this.timelineEmpty.root, new LinearLayout.LayoutParams(-1, -2));
        this.timelineScroll.addView(this.timelineContent, new ScrollView.LayoutParams(-1, -2));
        this.tabHost.addView(this.timelineScroll, new FrameLayout.LayoutParams(-1, -1));
        this.scrollViews[TAB_TIMELINE] = this.timelineScroll;

        // 3) 提问
        this.askTab = new LinearLayout(context);
        this.askTab.setOrientation(VERTICAL);
        this.askScroll = makeScroll();
        this.askScroll.setOnScrollChangeListener(new OnScrollChangeListener() {
            @Override
            public void onScrollChange(View view, int scrollX, int scrollYValue, int oldScrollX, int oldScrollY) {
                scrollY[TAB_ASK] = scrollYValue;
                if (!askScroll.canScrollVertically(1)) {
                    askAutoFollow = true;
                } else if (scrollYValue < oldScrollY) {
                    askAutoFollow = false;
                }
            }
        });
        this.askContent = new LinearLayout(context);
        this.askContent.setOrientation(VERTICAL);
        this.askContent.setPadding(dp(16), dp(10), dp(16), dp(12));
        this.askItems = new LinearLayout(context);
        this.askItems.setOrientation(VERTICAL);
        this.askContent.addView(this.askItems, new LinearLayout.LayoutParams(-1, -2));
        this.askPendingStatus = buildLiveStatus();
        LinearLayout.LayoutParams pendingStatusLp = new LinearLayout.LayoutParams(-1, -2);
        pendingStatusLp.topMargin = dp(2);
        pendingStatusLp.bottomMargin = dp(6);
        this.askContent.addView(this.askPendingStatus, pendingStatusLp);
        this.askPendingSkeleton = new VideoAiSkeletonView(context);
        this.askPendingSkeleton.setMode(VideoAiSkeletonView.MODE_ASK);
        this.askPendingSkeleton.setVisibility(GONE);
        LinearLayout.LayoutParams pendingLp = new LinearLayout.LayoutParams(-1, -2);
        pendingLp.topMargin = dp(2);
        this.askContent.addView(this.askPendingSkeleton, pendingLp);
        this.askEmpty = buildAskEmptyState();
        this.askEmpty.root.setVisibility(GONE);
        this.askContent.addView(this.askEmpty.root, new LinearLayout.LayoutParams(-1, -2));
        this.askScroll.addView(this.askContent, new ScrollView.LayoutParams(-1, -2));
        this.askTab.addView(this.askScroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        this.scrollViews[TAB_ASK] = this.askScroll;

        // Pending circled frame stays attached to the shared ask composer until sent.
        this.askAttachment = new LinearLayout(context);
        this.askAttachment.setOrientation(VERTICAL);
        this.askAttachment.setPadding(dp(14), dp(8), dp(14), 0);
        this.askAttachment.setVisibility(GONE);
        LinearLayout frameRow = new LinearLayout(context);
        frameRow.setOrientation(HORIZONTAL);
        frameRow.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable frameRowBg = NativeTheme.rounded(NativeTheme.card(context, dark()), dp(14));
        frameRowBg.setStroke(Math.max(1, dp(0.7f)), NativeTheme.hairline(context));
        frameRow.setBackground(frameRowBg);
        frameRow.setPadding(dp(8), dp(6), dp(6), dp(6));
        this.askAttachment.addView(frameRow, new LinearLayout.LayoutParams(-1, -2));
        this.askFrameThumb = new FrameLayout(context);
        GradientDrawable frameThumbBg = NativeTheme.rounded(dark() ? 0xFF24262D : 0xFFEDE8DF, dp(10));
        this.askFrameThumb.setBackground(frameThumbBg);
        this.askFrameThumb.setClipToOutline(true);
        frameRow.addView(this.askFrameThumb, new LinearLayout.LayoutParams(dp(62), dp(44)));
        this.askFrameImage = new ImageView(context);
        this.askFrameImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
        this.askFrameImage.setVisibility(GONE);
        this.askFrameThumb.addView(this.askFrameImage, new FrameLayout.LayoutParams(-1, -1));
        this.askFrameThumbHint = new TextView(context);
        this.askFrameThumbHint.setTextColor(dim());
        this.askFrameThumbHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        this.askFrameThumbHint.setTypeface(NativeTheme.bodyTypeface());
        this.askFrameThumbHint.setGravity(Gravity.CENTER);
        this.askFrameThumb.addView(this.askFrameThumbHint, new FrameLayout.LayoutParams(-1, -1));
        View frameRing = new View(context);
        GradientDrawable frameRingBg = new GradientDrawable();
        frameRingBg.setColor(0);
        frameRingBg.setCornerRadius(dp(10));
        frameRingBg.setStroke(Math.max(1, dp(1.2f)), dark() ? 0x99FB7299 : 0x88FB7299);
        frameRing.setBackground(frameRingBg);
        this.askFrameThumb.addView(frameRing, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout frameMeta = new LinearLayout(context);
        frameMeta.setOrientation(VERTICAL);
        LinearLayout.LayoutParams frameMetaLp = new LinearLayout.LayoutParams(0, -2, 1f);
        frameMetaLp.leftMargin = dp(10);
        frameRow.addView(frameMeta, frameMetaLp);
        this.askFrameTitle = new TextView(context);
        this.askFrameTitle.setTextColor(NativeTheme.foreground(context));
        this.askFrameTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.8f);
        this.askFrameTitle.setTypeface(NativeTheme.titleTypeface());
        this.askFrameTitle.setSingleLine(true);
        this.askFrameTitle.setEllipsize(TextUtils.TruncateAt.END);
        frameMeta.addView(this.askFrameTitle, new LinearLayout.LayoutParams(-1, -2));
        this.askFrameSub = new TextView(context);
        this.askFrameSub.setTextColor(dim());
        this.askFrameSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        this.askFrameSub.setTypeface(NativeTheme.bodyTypeface());
        this.askFrameSub.setMaxLines(2);
        this.askFrameSub.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams frameSubLp = new LinearLayout.LayoutParams(-1, -2);
        frameSubLp.topMargin = dp(2);
        frameMeta.addView(this.askFrameSub, frameSubLp);
        this.askFrameClose = new TextView(context);
        this.askFrameClose.setText("×");
        this.askFrameClose.setTextColor(dim());
        this.askFrameClose.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        this.askFrameClose.setGravity(Gravity.CENTER);
        this.askFrameClose.setIncludeFontPadding(false);
        this.askFrameClose.setBackground(NativeTheme.circle(dark() ? 0x14FFFFFF : 0x0D000000));
        this.askFrameClose.setContentDescription("移除圈选画面");
        this.askFrameClose.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                Haptics.tap(v);
                if (callbacks != null) callbacks.onAskFrameRemoved();
            }
        });
        LinearLayout.LayoutParams frameCloseLp = new LinearLayout.LayoutParams(dp(28), dp(28));
        frameCloseLp.leftMargin = dp(4);
        frameRow.addView(this.askFrameClose, frameCloseLp);
        this.askTab.addView(this.askAttachment, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout composer = new LinearLayout(context);
        composer.setOrientation(HORIZONTAL);
        composer.setGravity(Gravity.CENTER_VERTICAL);
        composer.setPadding(dp(14), dp(6), dp(14), dp(10) + navBarInset());
        FrostedInputBox inputBox = new FrostedInputBox(context, backdropSource, dark());
        this.askInputBox = inputBox;
        LinearLayout inputWrap = inputBox.row;
        inputWrap.setPadding(dp(12), 0, dp(5), 0);
        this.askInput = new EditText(context);
        this.askInput.setBackgroundColor(0);
        this.askInput.setTextColor(NativeTheme.foreground(context));
        this.askInput.setHintTextColor(faint());
        this.askInput.setHint("问这个视频的任何问题…");
        this.askInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        this.askInput.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        this.askInput.setSingleLine(true);
        this.askInput.setImeOptions(EditorInfo.IME_ACTION_SEND);
        this.askInput.setPadding(0, 0, 0, 0);
        this.askInput.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                    sendAskFromInput();
                    return true;
                }
                return false;
            }
        });
        inputWrap.addView(this.askInput, new LinearLayout.LayoutParams(0, -1, 1f));
        this.askSend = new TextView(context);
        this.askSend.setText("↑");
        this.askSend.setTextColor(0xFFFFFFFF);
        this.askSend.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        this.askSend.setTypeface(NativeTheme.titleTypeface());
        this.askSend.setGravity(Gravity.CENTER);
        this.askSend.setBackground(NativeTheme.circle(accent()));
        this.askSend.setContentDescription("发送");
        this.askSend.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                sendAskFromInput();
            }
        });
        inputWrap.addView(this.askSend, new LinearLayout.LayoutParams(dp(38), dp(38)));
        composer.addView(inputBox.frame, new LinearLayout.LayoutParams(-1, dp(FrostedInputBox.HEIGHT_DP)));
        this.askTab.addView(composer, new LinearLayout.LayoutParams(-1, -2));
        this.tabHost.addView(this.askTab, new FrameLayout.LayoutParams(-1, -1));

        // conversation (对话内容) view toggled from the top-right icon
        this.conversationScroll = makeScroll();
        this.conversationScroll.setOnScrollChangeListener(new OnScrollChangeListener() {
            @Override
            public void onScrollChange(View view, int scrollX, int scrollYValue, int oldScrollX, int oldScrollY) {
                convScrollY[convTab] = scrollYValue;
            }
        });
        this.conversationContent = new LinearLayout(context);
        this.conversationContent.setOrientation(VERTICAL);
        this.conversationContent.setPadding(dp(16), dp(12), dp(16), dp(28) + navBarInset());
        this.conversationItems = new LinearLayout(context);
        this.conversationItems.setOrientation(VERTICAL);
        this.conversationContent.addView(this.conversationItems, new LinearLayout.LayoutParams(-1, -2));
        this.conversationPendingStatus = buildLiveStatus();
        LinearLayout.LayoutParams convStatusLp = new LinearLayout.LayoutParams(-1, -2);
        convStatusLp.topMargin = dp(2);
        convStatusLp.bottomMargin = dp(6);
        this.conversationContent.addView(this.conversationPendingStatus, convStatusLp);
        this.conversationSkeleton = new VideoAiSkeletonView(context);
        this.conversationSkeleton.setMode(VideoAiSkeletonView.MODE_ANALYSIS);
        this.conversationSkeleton.setVisibility(GONE);
        LinearLayout.LayoutParams convSkLp = new LinearLayout.LayoutParams(-1, -2);
        convSkLp.topMargin = dp(2);
        this.conversationContent.addView(this.conversationSkeleton, convSkLp);
        this.conversationEmpty = buildEmptyState("还没有对话内容",
            "简介、分析和提问对话会分别实时显示在这里。");
        this.conversationEmpty.root.setVisibility(GONE);
        this.conversationContent.addView(this.conversationEmpty.root, new LinearLayout.LayoutParams(-1, -2));
        this.conversationScroll.addView(this.conversationContent, new ScrollView.LayoutParams(-1, -2));
        this.conversationScroll.setVisibility(GONE);
        this.bodyHost.addView(this.conversationScroll, new FrameLayout.LayoutParams(-1, -1));

        this.overviewList = new IncrementalList<OverviewRow>(this.overviewItems);
        this.advancedList = new IncrementalList<InsightRow>(this.advancedItems);
        this.timelineList = new IncrementalList<TimelineRowData>(this.timelineItems);
        this.askList = new IncrementalList<AskRowData>(this.askItems);
        this.conversationList = new IncrementalList<ProcessRowData>(this.conversationItems);

        styleTabs();
        styleConvTabs();
        styleConversationToggle();
        applyTabVisibility();
        applyBodyVisibility();
    }

    private int navBarInset() {
        try {
            int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
            return id > 0 ? getResources().getDimensionPixelSize(id) : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private ScrollView makeScroll() {
        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
        return scroll;
    }

    // ---------------------------------------------------------------- empty states

    private EmptyState buildEmptyState(String titleText, String descText) {
        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(VERTICAL);
        wrap.setPadding(0, dp(16), 0, 0);
        TextView t = new TextView(context);
        t.setText(titleText);
        t.setTextColor(NativeTheme.foreground(context));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        t.setTypeface(NativeTheme.titleTypeface());
        wrap.addView(t, new LinearLayout.LayoutParams(-1, -2));
        TextView d = new TextView(context);
        d.setText(descText);
        d.setTextColor(dim());
        d.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.8f);
        d.setTypeface(NativeTheme.bodyTypeface());
        applyLineHeight(d, 11.8f, 1.65f);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(-1, -2);
        dLp.topMargin = dp(6);
        wrap.addView(d, dLp);
        TextView btn = new TextView(context);
        btn.setText("开始分析");
        btn.setTextColor(accent());
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        btn.setTypeface(NativeTheme.titleTypeface());
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(14), 0, dp(14), 0);
        GradientDrawable bg = NativeTheme.rounded(accentSoft(), dp(15));
        bg.setStroke(Math.max(1, dp(0.7f)), dark() ? 0x55FB7299 : 0x33FB7299);
        btn.setBackground(bg);
        btn.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                Haptics.tap(v);
                startAnalyze(false);
            }
        });
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(-2, dp(34));
        bLp.topMargin = dp(14);
        wrap.addView(btn, bLp);
        return new EmptyState(wrap, btn);
    }

    private EmptyState buildAskEmptyState() {
        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(VERTICAL);
        wrap.setPadding(0, dp(8), 0, dp(6));
        TextView kicker = new TextView(context);
        kicker.setText("✦ 提问");
        kicker.setTextColor(accent());
        kicker.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        kicker.setTypeface(NativeTheme.titleTypeface());
        wrap.addView(kicker, new LinearLayout.LayoutParams(-1, -2));
        this.askEmptyKicker = kicker;
        TextView title = new TextView(context);
        title.setText("向这个视频提问");
        title.setTextColor(NativeTheme.foreground(context));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        title.setTypeface(NativeTheme.titleTypeface());
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(-1, -2);
        titleLp.topMargin = dp(7);
        wrap.addView(title, titleLp);
        this.askEmptyTitle = title;
        TextView desc = new TextView(context);
        desc.setText("不用等速览和分析完成，现在就可以提问；分析完成后会自动把对应的上下文带进后续回答。");
        desc.setTextColor(dim());
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        desc.setTypeface(NativeTheme.bodyTypeface());
        applyLineHeight(desc, 12f, 1.65f);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(-1, -2);
        descLp.topMargin = dp(6);
        wrap.addView(desc, descLp);
        this.askEmptyDesc = desc;
        String[] suggestions = {"这个视频讲了什么？", "最精彩的是哪一段？", "帮我总结核心观点"};
        for (int i = 0; i < suggestions.length; i += 1) {
            final String q = suggestions[i];
            TextView chip = new TextView(context);
            chip.setText(q);
            chip.setTextColor(NativeTheme.foreground(context));
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            chip.setTypeface(NativeTheme.bodyTypeface());
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setMaxLines(2);
            chip.setEllipsize(TextUtils.TruncateAt.END);
            chip.setMinHeight(dp(48));
            chip.setPadding(dp(14), dp(10), dp(14), dp(10));
            GradientDrawable bg = NativeTheme.rounded(card2(), dp(10));
            bg.setStroke(Math.max(1, dp(0.6f)), NativeTheme.hairline(context));
            chip.setBackground(bg);
            chip.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    Haptics.tap(v);
                    CharSequence label = ((TextView) v).getText();
                    sendAskText(label == null ? q : label.toString());
                }
            });
            this.askSuggestionViews[i] = chip;
            LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(-1, -2);
            chipLp.topMargin = dp(i == 0 ? 14 : 8);
            wrap.addView(chip, chipLp);
        }
        return new EmptyState(wrap, null);
    }

    // ---------------------------------------------------------------- public API

    /** Shows the window for a video. [forcedTab] < 0 restores the saved tab of that video. */
    void bind(String rawBvid, String title, String cover, int forcedTab) {
        if (killed) return;
        String id = rawBvid == null ? "" : rawBvid.trim();
        if (id.isEmpty()) return;
        boolean same = id.equals(bvid);
        String nextTitle = title == null ? "" : title.trim();
        String nextCover = cover == null ? "" : cover.trim();
        if (same) {
            if (!nextTitle.isEmpty()) fallbackTitle = nextTitle;
            if (!nextCover.isEmpty()) fallbackCover = nextCover;
        }
        boolean forceTab = forcedTab >= TAB_OVERVIEW && forcedTab <= TAB_ASK;
        if (showConversation) {
            showConversation = false;
            styleConversationToggle();
            applyBodyVisibility();
        }
        if (same) {
            bound = true;
            if (forceTab) {
                tab = forcedTab;
                if (tab == TAB_ASK) askAutoFollow = true;
                saveTab();
                styleTabs();
                applyTabVisibility();
            }
            renderAllTabs(false);
            postRestoreScroll();
            schedulePoll(0);
            scheduleTimelineHighlight();
            return;
        }
        this.fallbackTitle = nextTitle;
        this.fallbackCover = nextCover;
        this.bvid = id;
        this.chatId = SidebarAiService.chatIdFor(id);
        this.bound = true;
        cancelTabContentAnimation();
        this.generation += 1;
        this.tab = forceTab ? forcedTab : savedTab(id);
        if (forceTab) saveTab();
        this.snap = cache.get(id);
        this.loading = this.snap == null;
        this.starting = false;
        this.sending = false;
        this.askRequestSerial += 1;
        this.askFrameState = ASK_FRAME_NONE;
        this.askFramePath = "";
        this.askFrameLabel = "";
        this.askFrameSeconds = 0.0;
        this.queuedAskQuestion = "";
        this.askAutoFollow = true;
        this.askPendingVisible = false;
        this.askInput.setText("");
        this.timelinePreviewWaiters.clear();
        this.convScrollY[0] = 0;
        this.convScrollY[1] = 0;
        this.convScrollY[2] = 0;
        this.convTab = 0;
        this.convExpandedKeys.clear();
        for (int i = 0; i < 4; i += 1) scrollY[i] = 0;
        this.overviewList.clear();
        this.advancedList.clear();
        this.timelineList.clear();
        this.askList.clear();
        this.conversationList.clear();
        styleTabs();
        styleConvTabs();
        styleConversationToggle();
        applyTabVisibility();
        applyBodyVisibility();
        updateAskFrameUi();
        renderHeader();
        renderAllTabs(false);
        postRestoreScroll();
        schedulePoll(0);
        scheduleTimelineHighlight();
    }

    void unbind() {
        if (!bound) return;
        bound = false;
        generation += 1;
        main.removeCallbacks(pollRunnable);
        main.removeCallbacks(timelineHighlightRunnable);
    }

    private void scheduleTimelineHighlight() {
        main.removeCallbacks(timelineHighlightRunnable);
        if (!bound || killed) return;
        main.post(timelineHighlightRunnable);
    }

    private void updateTimelineHighlight() {
        if (timelineItems == null) return;
        double pos = callbacks == null ? -1.0 : callbacks.currentPlaybackSeconds();
        TimelineRowView active = null;
        TimelineRowView lastRow = null;
        int count = timelineItems.getChildCount();
        for (int i = 0; i < count; i += 1) {
            View child = timelineItems.getChildAt(i);
            if (!(child instanceof TimelineRowView)) continue;
            TimelineRowView row = (TimelineRowView) child;
            lastRow = row;
            if (row.currentEnd <= row.currentStart) continue;
            if (pos >= 0.0 && pos >= row.currentStart - 0.02 && pos < row.currentEnd - 0.001) {
                active = row;
                break;
            }
        }
        if (active == null && lastRow != null && pos >= 0.0
            && pos >= lastRow.currentStart - 0.02 && pos <= lastRow.currentEnd + 0.5) {
            active = lastRow;
        }
        for (int i = 0; i < count; i += 1) {
            View child = timelineItems.getChildAt(i);
            if (child instanceof TimelineRowView) {
                ((TimelineRowView) child).setHighlighted(child == active);
            }
        }
    }

    void destroy() {
        killed = true;
        main.removeCallbacks(timelineHighlightRunnable);
        unbind();
        if (tabStyleAnimator != null) {
            tabStyleAnimator.cancel();
            tabStyleAnimator = null;
        }
        if (tabContentAnimator != null) {
            tabContentAnimator.cancel();
            tabContentAnimator = null;
        }
        pollPool.shutdownNow();
        actionPool.shutdownNow();
        framePool.shutdownNow();
        frameCache.clear();
        frameLoading.clear();
        timelinePreviewWaiters.clear();
    }

    int selectedTab() {
        return tab;
    }

    boolean showingConversation() {
        return showConversation;
    }

    int conversationTab() {
        return convTab;
    }

    /** Resume the same bound video panel after returning from the player, keeping tab and scroll state. */
    void resumeAfterPlayer(int forcedTab, boolean showConv, int convTabIndex) {
        if (bvid == null || bvid.isEmpty() || killed) return;
        bound = true;
        if (forcedTab >= TAB_OVERVIEW && forcedTab <= TAB_ASK) tab = forcedTab;
        if (convTabIndex >= 0 && convTabIndex <= 2) convTab = convTabIndex;
        showConversation = showConv;
        styleTabs();
        styleConvTabs();
        styleConversationToggle();
        applyTabVisibility();
        applyBodyVisibility();
        if (showConversation) renderConversationTab(false);
        postRestoreScroll();
        schedulePoll(0);
        scheduleTimelineHighlight();
    }

    String boundBvid() {
        return bvid == null ? "" : bvid;
    }

    String boundTitle() {
        String t = fallbackTitle == null ? "" : fallbackTitle.trim();
        if (t.isEmpty() && snap != null) t = safe(snap.title).trim();
        return t;
    }

    String boundCover() {
        String c = fallbackCover == null ? "" : fallbackCover.trim();
        if (c.isEmpty() && snap != null) c = safe(snap.cover).trim();
        return c;
    }

    View dragHeader() {
        return topBar;
    }

    void setBackdropSource(View source) {
        this.backdropSource = source;
        if (this.askInputBox != null) {
            this.askInputBox.setSource(source);
        }
    }

    // ---------------------------------------------------------------- header / toggle

    private void renderHeader() {
        // Switcher/tabs live directly at the top; no title header or close button.
    }

    private void setConversationMode(boolean value) {
        if (this.showConversation == value) {
            styleConversationToggle();
            applyBodyVisibility();
            return;
        }
        this.showConversation = value;
        styleConversationToggle();
        applyBodyVisibility();
        View entering = value ? conversationScroll : tabHost;
        entering.setAlpha(0f);
        entering.animate().alpha(1f).setDuration(170L)
            .setInterpolator(DrawerMotion.easeOut()).start();
        if (value) {
            styleConvTabs();
            renderConversationTab(false);
            conversationScroll.post(new Runnable() {
                @Override
                public void run() {
                    if (!killed && showConversation) conversationScroll.scrollTo(0, convScrollY[convTab]);
                }
            });
        } else {
            if (tab == TAB_TIMELINE) updateTimelineHighlight();
            postRestoreScroll();
        }
    }

    private void styleConversationToggle() {
        boolean on = showConversation;
        conversationToggle.setColorFilter(on ? accent() : tabMuted());
        GradientDrawable bg = NativeTheme.rounded(
            on ? NativeTheme.tabPill(context) : (dark() ? 0x14FFFFFF : 0x0D000000), dp(10));
        if (on) bg.setStroke(Math.max(1, dp(0.6f)), dark() ? 0x55FB7299 : 0x33FB7299);
        conversationToggle.setBackground(bg);
        conversationToggle.setContentDescription(on ? "查看速览和分析内容" : "查看对话内容");
        convTabsWrap.setVisibility(on ? VISIBLE : GONE);
        tabRowWrap.setVisibility(on ? GONE : VISIBLE);
        styleConvTabs();
    }

    private void styleConvTabs() {
        for (int i = 0; i < 3; i += 1) {
            TextView v = convTabViews[i];
            if (v == null) continue;
            boolean on = i == convTab;
            v.setTextColor(on ? accent() : tabMuted());
            v.setTypeface(on ? NativeTheme.titleTypeface() : NativeTheme.bodyTypeface());
            GradientDrawable bg = NativeTheme.rounded(on ? NativeTheme.tabPill(context) : 0, dp(10));
            if (on) bg.setStroke(Math.max(1, dp(0.6f)), dark() ? 0x55FB7299 : 0x33FB7299);
            v.setBackground(bg);
            v.setContentDescription(i == 0 ? "简介对话" : (i == 1 ? "分析对话" : "提问对话"));
        }
    }

    private void switchConversationTab(int index) {
        if (index < 0 || index > 2 || index == convTab) return;
        convScrollY[convTab] = conversationScroll.getScrollY();
        convTab = index;
        styleConvTabs();
        if (!showConversation) return;
        conversationList.clear();
        renderConversationTab(false);
        conversationScroll.post(new Runnable() {
            @Override
            public void run() {
                if (!killed && showConversation) conversationScroll.scrollTo(0, convScrollY[convTab]);
            }
        });
    }

    private void applyBodyVisibility() {
        conversationScroll.setVisibility(showConversation ? VISIBLE : GONE);
        tabHost.setVisibility(showConversation ? GONE : VISIBLE);
    }

    // ---------------------------------------------------------------- tabs / polling

    private void styleTabs() {
        styleTabs(false);
    }

    private int blendColor(int from, int to, float t) {
        Integer blended = (Integer) argbEvaluator.evaluate(Math.max(0f, Math.min(1f, t)), from, to);
        return blended == null ? to : blended;
    }

    private void positionTabIndicator(int index, boolean animate) {
        if (tabRowWrap == null || tabIndicator == null) return;
        if (index < 0 || index > 3) return;
        TextView selected = tabViews[index];
        if (selected == null || selected.getWidth() <= 0) return;
        FrameLayout.LayoutParams lp = tabIndicator.getLayoutParams() instanceof FrameLayout.LayoutParams
            ? (FrameLayout.LayoutParams) tabIndicator.getLayoutParams()
            : new FrameLayout.LayoutParams(selected.getWidth(), selected.getHeight(), Gravity.TOP | Gravity.START);
        lp.width = selected.getWidth();
        lp.height = selected.getHeight();
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = 0;
        tabIndicator.setLayoutParams(lp);
        float targetX = selected.getLeft();
        tabIndicator.animate().cancel();
        if (animate) {
            tabIndicator.animate().translationX(targetX)
                .setDuration(220L).setInterpolator(DrawerMotion.easeOut()).start();
        } else {
            tabIndicator.setTranslationX(targetX);
        }
    }

    private void styleTabs(boolean animate) {
        int[] from = new int[4];
        int[] target = new int[4];
        for (int i = 0; i < 4; i += 1) {
            TextView v = tabViews[i];
            from[i] = v == null ? tabMuted() : v.getCurrentTextColor();
            target[i] = i == tab ? NativeTheme.tabSelected(context) : tabMuted();
        }
        if (tabStyleAnimator != null) {
            tabStyleAnimator.cancel();
            tabStyleAnimator = null;
        }
        for (int i = 0; i < 4; i += 1) {
            TextView v = tabViews[i];
            if (v == null) continue;
            boolean on = i == tab;
            v.setBackground(null);
            v.setTypeface(on ? NativeTheme.titleTypeface() : NativeTheme.bodyTypeface());
            v.animate().cancel();
            if (on && animate) {
                v.setScaleX(0.94f);
                v.setScaleY(0.94f);
                v.animate().scaleX(1f).scaleY(1f).setDuration(230L)
                    .setInterpolator(new android.view.animation.OvershootInterpolator(1.8f)).start();
            } else {
                v.setScaleX(1f);
                v.setScaleY(1f);
            }
        }
        positionTabIndicator(tab, animate);
        if (!animate) {
            for (int i = 0; i < 4; i += 1) {
                if (tabViews[i] != null) tabViews[i].setTextColor(target[i]);
            }
            return;
        }
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(220L);
        animator.setInterpolator(DrawerMotion.easeOut());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = ((Float) animation.getAnimatedValue()).floatValue();
                for (int i = 0; i < 4; i += 1) {
                    if (tabViews[i] != null) tabViews[i].setTextColor(blendColor(from[i], target[i], t));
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
                if (tabStyleAnimator == animation) tabStyleAnimator = null;
                if (cancelled) return;
                for (int i = 0; i < 4; i += 1) {
                    if (tabViews[i] != null) tabViews[i].setTextColor(target[i]);
                }
            }
        });
        tabStyleAnimator = animator;
        animator.start();
    }

    private void applyTabVisibility() {
        for (int i = 0; i < 4; i += 1) {
            View v = tabHost.getChildAt(i);
            if (v != null) v.setVisibility(i == tab ? VISIBLE : GONE);
        }
    }

    private void switchTab(int index, boolean userAction) {
        if (index < 0 || index > 3 || index == tab) return;
        if (showConversation) {
            showConversation = false;
            styleConversationToggle();
            applyBodyVisibility();
        }
        int oldTab = tab;
        ScrollView current = scrollViews[tab];
        if (current != null) scrollY[tab] = current.getScrollY();
        if (tab == TAB_ASK && askScroll != null) {
            askAutoFollow = !askScroll.canScrollVertically(1);
        }
        cancelTabContentAnimation();
        tab = index;
        if (userAction) saveTab();
        styleTabs(true);
        applyTabVisibility();
        renderAllTabs(false);
        if (tab == TAB_TIMELINE) updateTimelineHighlight();
        postRestoreScroll();
        animateTabContent(oldTab, tab, index > oldTab);
    }

    private void cancelTabContentAnimation() {
        if (tabContentAnimator != null) {
            tabContentAnimator.cancel();
            tabContentAnimator = null;
        }
        if (tabHost != null) {
            for (int i = 0; i < tabHost.getChildCount(); i += 1) {
                View child = tabHost.getChildAt(i);
                if (child == null) continue;
                child.setAlpha(1f);
                child.setTranslationX(0f);
            }
        }
    }

    private void animateTabContent(final int oldTab, final int newTab, boolean forward) {
        if (tabHost == null || oldTab == newTab) return;
        final View incoming = tabHost.getChildAt(newTab);
        final View outgoing = tabHost.getChildAt(oldTab);
        if (incoming == null) return;
        final float dist = tabHost.getWidth() > 0
            ? Math.min(dp(18f), tabHost.getWidth() * 0.06f) : dp(16f);
        final float dir = forward ? 1f : -1f;
        incoming.setVisibility(VISIBLE);
        incoming.setAlpha(0f);
        incoming.setTranslationX(dir * dist);
        if (outgoing != null && outgoing != incoming) {
            outgoing.setVisibility(VISIBLE);
            outgoing.setAlpha(1f);
            outgoing.setTranslationX(0f);
        }
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(200L);
        animator.setInterpolator(DrawerMotion.easeOut());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = ((Float) animation.getAnimatedValue()).floatValue();
                incoming.setAlpha(t);
                incoming.setTranslationX(dir * dist * (1f - t));
                if (outgoing != null && outgoing != incoming) {
                    outgoing.setAlpha(1f - t);
                    outgoing.setTranslationX(-dir * dist * 0.35f * t);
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
                if (tabContentAnimator == animation) tabContentAnimator = null;
                incoming.setAlpha(1f);
                incoming.setTranslationX(0f);
                if (outgoing != null && outgoing != incoming) {
                    outgoing.setAlpha(1f);
                    outgoing.setTranslationX(0f);
                    if (!cancelled) outgoing.setVisibility(GONE);
                }
            }
        });
        tabContentAnimator = animator;
        animator.start();
    }

    private void postRestoreScroll() {
        final int targetTab = tab;
        final ScrollView scroll = scrollViews[targetTab];
        if (scroll == null) return;
        scroll.post(new Runnable() {
            @Override
            public void run() {
                if (killed || !bound || tab != targetTab) return;
                if (targetTab == TAB_ASK) {
                    if (askAutoFollow) askScroll.fullScroll(View.FOCUS_DOWN);
                    else askScroll.scrollTo(0, Math.min(scrollY[TAB_ASK],
                        Math.max(0, askContent.getHeight() - askScroll.getHeight())));
                } else {
                    scroll.scrollTo(0, scrollY[targetTab]);
                }
            }
        });
    }

    private void scrollAskToBottom() {
        askScroll.post(new Runnable() {
            @Override
            public void run() {
                if (killed || !bound) return;
                if (tab == TAB_ASK && !showConversation) askScroll.fullScroll(View.FOCUS_DOWN);
            }
        });
    }

    private int savedTab(String id) {
        try {
            int value = NativeTheme.prefs(context).getInt("video_ai_tab_" + id, TAB_OVERVIEW);
            return Math.max(TAB_OVERVIEW, Math.min(TAB_ASK, value));
        } catch (Throwable ignored) {
            return TAB_OVERVIEW;
        }
    }

    private void saveTab() {
        if (bvid == null || bvid.isEmpty()) return;
        try {
            NativeTheme.prefs(context).edit().putInt("video_ai_tab_" + bvid, tab).apply();
        } catch (Throwable ignored) {
        }
    }

    private void schedulePoll(long delay) {
        if (!bound || killed) return;
        main.removeCallbacks(pollRunnable);
        main.postDelayed(pollRunnable, Math.max(0L, delay));
    }

    private void fetchSnapshot() {
        final AgentEngine eng = callbacks == null ? null : callbacks.engine();
        if (eng == null) {
            schedulePoll(POLL_MS);
            return;
        }
        final String id = bvid;
        final String cid = chatId;
        final int gen = generation;
        final Snapshot cached = cache.get(id);
        try {
            pollPool.execute(new Runnable() {
                @Override
                public void run() {
                    final Snapshot fresh = loadSnapshot(eng, id, cid, cached);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!bound || killed || gen != generation || !id.equals(bvid)) return;
                            applySnapshot(fresh);
                            schedulePoll(POLL_MS);
                        }
                    });
                }
            });
        } catch (Throwable ignored) {
            schedulePoll(POLL_MS);
        }
    }

    private Snapshot loadSnapshot(AgentEngine eng, String id, String cid, Snapshot previous) {
        Snapshot out = new Snapshot();
        out.bvid = id;
        JSONObject bundle = null;
        try {
            bundle = eng.sidebar() == null ? null : eng.sidebar().cachedBundle(id);
        } catch (Throwable ignored) {
        }
        AgentModels.Chat chat = null;
        try {
            chat = eng.storeRef() == null ? null : eng.storeRef().copyChatForUi(cid);
        } catch (Throwable ignored) {
        }
        if (bundle == null && chat != null && chat.sidebarBundle != null) {
            bundle = chat.sidebarBundle;
        }
        out.bundle = bundle;
        out.chat = chat;
        String title = chat != null ? safe(chat.openedTitle).trim() : "";
        if (title.isEmpty() && bundle != null) title = safe(bundle.optString("title", "")).trim();
        if (title.isEmpty() && previous != null) title = safe(previous.title);
        out.title = title;
        String cover = bundle == null ? "" : safe(bundle.optString("cover", "")).trim();
        if (cover.isEmpty() && previous != null) cover = safe(previous.cover);
        out.cover = cover;
        out.upName = bundle == null ? "" : safe(bundle.optString("up_name", "")).trim();
        if (out.upName.isEmpty() && previous != null) out.upName = safe(previous.upName);
        out.durationS = bundle == null ? (previous == null ? 0.0 : previous.durationS)
            : bundle.optDouble("duration_s", previous == null ? 0.0 : previous.durationS);
        boolean loop = false;
        boolean initialLoop = false;
        boolean askActive = false;
        try {
            loop = eng.sidebar() != null && eng.sidebar().isLoopActive(id);
            initialLoop = eng.sidebar() != null && eng.sidebar().isInitialLoopActive(id);
            askActive = eng.sidebar() != null && eng.sidebar().isAskActive(id);
        } catch (Throwable ignored) {
        }
        String phase = bundle == null ? "" : safe(bundle.optString("phase", ""));
        out.quickActive = initialLoop || "draft".equals(phase);
        out.analysisActive = loop || "enriching".equals(phase);
        out.analyzing = out.quickActive || out.analysisActive;
        out.askActive = askActive;
        out.sig = snapshotSig(chat, bundle, out.analyzing, askActive, out.quickActive, out.analysisActive);
        return out;
    }

    private static String snapshotSig(AgentModels.Chat chat, JSONObject bundle, boolean analyzing, boolean askActive,
                                      boolean quickActive, boolean analysisActive) {
        StringBuilder sb = new StringBuilder();
        if (chat != null) {
            sb.append(chat.updatedAt).append('|').append(safe(chat.openedTitle)).append('|');
            List<AgentModels.Step> steps = chat.steps;
            sb.append(steps == null ? 0 : steps.size()).append('|');
            if (steps != null) {
                for (int i = 0; i < steps.size(); i += 1) sb.append(stepHash(steps.get(i))).append(',');
            }
        } else {
            sb.append("no-chat");
        }
        sb.append('|').append(analyzing ? '1' : '0').append('|').append(askActive ? '1' : '0')
            .append('|').append(quickActive ? '1' : '0').append('|').append(analysisActive ? '1' : '0').append('|');
        if (bundle != null) {
            sb.append(bundle.optLong("revision", 0L)).append('|')
                .append(bundle.optLong("process_revision", 0L)).append('|')
                .append(safe(bundle.optString("phase", ""))).append('|')
                .append(bundle.toString().hashCode());
        } else {
            sb.append("no-bundle");
        }
        return sb.toString();
    }

    private void applySnapshot(Snapshot fresh) {
        if (fresh == null) {
            loading = false;
            renderAllTabs(false);
            return;
        }
        cache.put(bvid, fresh);
        Snapshot old = snap;
        snap = fresh;
        loading = false;
        boolean changed = old == null || !fresh.sig.equals(old.sig);
        renderHeader();
        if (changed) renderAllTabs(true);
    }

    // ---------------------------------------------------------------- incremental rendering

    private void renderAllTabs(boolean animate) {
        if (!bound) return;
        renderOverviewTab(animate);
        renderAdvancedTab(animate);
        renderTimelineTab(animate);
        renderAskTab(animate);
        renderConversationTab(animate);
    }

    private void renderActiveTab() {
        renderAllTabs(false);
    }

    private boolean busyNow() {
        return starting || loading || (snap != null && snap.analyzing);
    }

    private static void setVisible(View view, boolean visible) {
        if (view == null) return;
        int target = visible ? VISIBLE : GONE;
        if (view.getVisibility() != target) view.setVisibility(target);
    }

    private void animateInsert(View view, boolean strong) {
        if (view == null) return;
        view.animate().cancel();
        view.setAlpha(0f);
        view.setTranslationY(dp(strong ? 12f : 8f));
        view.animate().alpha(1f).translationY(0f)
            .setDuration(strong ? 260L : 210L)
            .setInterpolator(DrawerMotion.easeOut())
            .start();
    }

    // ---------------------------------------------------------------- tab 0: 速览

    private void renderOverviewTab(boolean animate) {
        JSONObject bundle = snap == null ? null : snap.bundle;
        List<OverviewRow> rows = new ArrayList<>();
        if (bundle != null) {
            JSONArray arr = bundle.optJSONArray("overview");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i += 1) {
                    JSONObject item = arr.optJSONObject(i);
                    if (item == null) continue;
                    String text = safe(item.optString("text", "")).trim();
                    if (text.isEmpty()) continue;
                    String id = safe(item.optString("id", "")).trim();
                    if (id.isEmpty()) id = "s" + (rows.size() + 1);
                    rows.add(new OverviewRow(id, text));
                }
            }
        }
        if (rows.isEmpty() && snap != null) {
            String fallback = overviewFallbackText(snap.chat);
            if (!fallback.isEmpty()) {
                List<String> parts = splitParagraphs(fallback);
                for (int i = 0; i < parts.size(); i += 1) {
                    rows.add(new OverviewRow("s" + (i + 1), parts.get(i)));
                }
            }
        }
        overviewList.render(rows, animate, overviewBinder);
        boolean empty = rows.isEmpty();
        boolean busy = starting || loading || (snap != null && (snap.quickActive || snap.analysisActive));
        overviewSkeleton.setMode(empty ? VideoAiSkeletonView.MODE_OVERVIEW : VideoAiSkeletonView.MODE_LITE);
        setVisible(overviewSkeleton, busy);
        setVisible(overviewPendingStatus, busy);
        if (busy) overviewPendingStatus.setText(liveStatusText("正在分析视频"));
        setVisible(overviewEmpty.root, empty && !busy);
    }

    private final RowBinder<OverviewRow> overviewBinder = new RowBinder<OverviewRow>() {
        @Override
        public String keyOf(OverviewRow item) {
            return item.key;
        }

        @Override
        public String sigOf(OverviewRow item) {
            return item.text;
        }

        @Override
        public View createView(OverviewRow item) {
            TextView para = new TextView(context);
            para.setTextColor(NativeTheme.foreground(context));
            para.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            para.setTypeface(NativeTheme.bodyTypeface());
            applyLineHeight(para, 13.5f, 1.8f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(14);
            para.setLayoutParams(lp);
            bindView(para, item);
            return para;
        }

        @Override
        public void bindView(View view, OverviewRow item) {
            ((TextView) view).setText(item.text);
        }
    };

    private static List<String> overviewBlocks(JSONObject bundle) {
        List<String> out = new ArrayList<>();
        if (bundle == null) return out;
        JSONArray arr = bundle.optJSONArray("overview");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i += 1) {
                JSONObject item = arr.optJSONObject(i);
                if (item == null) continue;
                String text = safe(item.optString("text", "")).trim();
                if (!text.isEmpty()) out.add(text);
            }
        }
        return out;
    }

    private static String overviewFallbackText(AgentModels.Chat chat) {
        if (chat == null || chat.steps == null) return "";
        String draft = "";
        for (int i = 0; i < chat.steps.size(); i += 1) {
            AgentModels.Step s = chat.steps.get(i);
            if (s == null || !"assistant".equals(s.kind)) continue;
            String text = nonEmpty(s.thinking, s.detail).trim();
            if (text.isEmpty()) continue;
            if ("side-overview".equals(s.id)) return text;
            if ("side-draft".equals(s.id)) draft = text;
        }
        return draft;
    }

    private static List<String> splitParagraphs(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        String[] parts = text.replace("\r\n", "\n").split("\n\\s*\n");
        for (int i = 0; i < parts.length; i += 1) {
            String part = parts[i].trim();
            if (!part.isEmpty()) out.add(part);
        }
        return out;
    }

    // ---------------------------------------------------------------- tab 1: 分析 (insights only)

    private void renderAdvancedTab(boolean animate) {
        JSONObject bundle = snap == null ? null : snap.bundle;
        JSONObject insights = bundle == null ? null : bundle.optJSONObject("insights");
        List<InsightRow> rows = new ArrayList<>();
        if (insights != null) {
            JSONArray sections = insights.optJSONArray("sections");
            boolean hasItems = false;
            if (sections != null) {
                for (int s = 0; s < sections.length(); s += 1) {
                    JSONObject sec = sections.optJSONObject(s);
                    if (sec == null) continue;
                    JSONArray items = sec.optJSONArray("items");
                    if (items != null && items.length() > 0) {
                        hasItems = true;
                        break;
                    }
                }
            }
            if (hasItems) {
                String label = safe(insights.optString("label", "")).trim();
                if (label.isEmpty()) label = "信息点";
                String title = safe(insights.optString("title", "")).trim();
                rows.add(new InsightRow(InsightRow.TYPE_MAIN, "__insight_head", label, title));
                for (int s = 0; s < sections.length(); s += 1) {
                    JSONObject sec = sections.optJSONObject(s);
                    if (sec == null) continue;
                    JSONArray items = sec.optJSONArray("items");
                    if (items == null || items.length() == 0) continue;
                    String secTitle = safe(sec.optString("title", "")).trim();
                    String secKey = secTitle.isEmpty() ? "section-" + s : secTitle;
                    rows.add(new InsightRow(InsightRow.TYPE_SECTION, "sec:" + secKey, secTitle, ""));
                    Map<String, Integer> occ = new HashMap<>();
                    for (int i = 0; i < items.length(); i += 1) {
                        JSONObject item = items.optJSONObject(i);
                        if (item == null) continue;
                        String titleText = safe(item.optString("title", "")).trim();
                        String text = safe(item.optString("text", "")).trim();
                        if (titleText.isEmpty() && text.isEmpty()) continue;
                        String baseKey = "pt:" + secKey + ":" + titleText;
                        Integer count = occ.get(baseKey);
                        int n = count == null ? 0 : count.intValue();
                        occ.put(baseKey, n + 1);
                        rows.add(new InsightRow(InsightRow.TYPE_POINT, baseKey + ":" + n, titleText, text));
                    }
                }
            }
        }
        advancedList.render(rows, animate, insightBinder);
        boolean empty = rows.isEmpty();
        boolean busy = starting || loading || (snap != null && snap.analysisActive);
        advancedSkeleton.setMode(empty ? VideoAiSkeletonView.MODE_ANALYSIS : VideoAiSkeletonView.MODE_LITE);
        setVisible(advancedSkeleton, busy);
        setVisible(advancedPendingStatus, busy);
        if (busy) advancedPendingStatus.setText(liveStatusText("正在分析视频"));
        setVisible(advancedEmpty.root, empty && !busy);
    }

    private final RowBinder<InsightRow> insightBinder = new RowBinder<InsightRow>() {
        @Override
        public String keyOf(InsightRow item) {
            return item.key;
        }

        @Override
        public String sigOf(InsightRow item) {
            return item.type + "|" + item.a + "|" + item.b;
        }

        @Override
        public View createView(InsightRow item) {
            if (item.type == InsightRow.TYPE_MAIN) {
                InsightMainView view = new InsightMainView();
                bindView(view, item);
                return view;
            }
            TextView tv = new TextView(context);
            if (item.type == InsightRow.TYPE_SECTION) {
                tv.setTextColor(faint());
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.8f);
                tv.setTypeface(NativeTheme.titleTypeface());
                tv.setLetterSpacing(0.03f);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.topMargin = dp(12);
                lp.bottomMargin = dp(5);
                tv.setLayoutParams(lp);
            } else {
                tv.setTextColor(NativeTheme.foreground(context));
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.6f);
                tv.setTypeface(NativeTheme.bodyTypeface());
                applyLineHeight(tv, 12.6f, 1.65f);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.bottomMargin = dp(7);
                tv.setLayoutParams(lp);
            }
            bindView(tv, item);
            return tv;
        }

        @Override
        public void bindView(View view, InsightRow item) {
            if (view instanceof InsightMainView) {
                ((InsightMainView) view).bind(item.a, item.b);
                return;
            }
            TextView tv = (TextView) view;
            if (item.type == InsightRow.TYPE_SECTION) {
                tv.setText(item.a);
                return;
            }
            SpannableStringBuilder sb = new SpannableStringBuilder();
            int bulletStart = sb.length();
            sb.append("•  ");
            sb.setSpan(new ForegroundColorSpan(accent()), bulletStart, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (!item.a.isEmpty()) {
                int start = sb.length();
                sb.append(item.a);
                sb.setSpan(new StyleSpan(Typeface.BOLD), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new ForegroundColorSpan(NativeTheme.foreground(context)), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (!item.a.isEmpty() && !item.b.isEmpty()) {
                int start = sb.length();
                sb.append("：");
                sb.setSpan(new ForegroundColorSpan(faint()), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (!item.b.isEmpty()) {
                int start = sb.length();
                sb.append(item.b);
                sb.setSpan(new ForegroundColorSpan(dim()), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            tv.setText(sb);
        }
    };

    private final class InsightMainView extends LinearLayout {
        final TextView label;
        final TextView title;

        InsightMainView() {
            super(context);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.BOTTOM);
            setBaselineAligned(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(2);
            lp.bottomMargin = dp(2);
            setLayoutParams(lp);
            label = new TextView(context);
            label.setTextColor(NativeTheme.foreground(context));
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            label.setTypeface(NativeTheme.titleTypeface());
            label.setSingleLine(true);
            label.setIncludeFontPadding(false);
            addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
            title = new TextView(context);
            title.setTextColor(faint());
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.3f);
            title.setTypeface(NativeTheme.bodyTypeface());
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setMaxWidth(dp(190));
            title.setGravity(Gravity.END);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
            tlp.leftMargin = dp(8);
            addView(title, tlp);
        }

        void bind(String labelText, String titleText) {
            label.setText(labelText);
            boolean showTitle = titleText != null && !titleText.trim().isEmpty();
            title.setText(showTitle ? titleText.trim() : "");
            setVisible(title, showTitle);
        }
    }

    // ---------------------------------------------------------------- tab 2: 时间轴

    private void renderTimelineTab(boolean animate) {
        JSONObject bundle = snap == null ? null : snap.bundle;
        final List<JSONObject> clips = clipsOf(bundle);
        List<TimelineRowData> rows = new ArrayList<>();
        Set<String> usedKeys = new HashSet<>();
        for (int i = 0; i < clips.size(); i += 1) {
            JSONObject c = clips.get(i);
            double start = c.optDouble("start_s", 0.0);
            double end = c.optDouble("end_s", start);
            String title = safe(c.optString("title", "")).trim();
            if (title.isEmpty()) title = "重点片段";
            String reason = safe(c.optString("reason", "")).trim();
            String baseKey = "c:" + Math.round(start * 10.0);
            String key = baseKey;
            int n = 2;
            while (!usedKeys.add(key)) {
                key = baseKey + "#" + n;
                n += 1;
            }
            boolean isAd = SidebarAiService.clipIsAd(c);
            String sig = start + "|" + end + "|" + title + "|" + reason + "|ad=" + isAd;
            rows.add(new TimelineRowData(key, sig, start, end, title, reason, isAd));
        }
        timelineList.render(rows, animate, timelineBinder);
        boolean empty = rows.isEmpty();
        boolean busy = busyNow();
        // Keep the timeline skeleton visible below any already-written chapters
        // until the analysis actually finishes, so partial timelines still read
        // as "more is coming".
        setVisible(timelineSkeleton, busy);
        setVisible(timelinePendingStatus, busy);
        if (busy) timelinePendingStatus.setText(liveStatusText("正在分析视频"));
        setVisible(timelineEmpty.root, empty && !busy);
        updateTimelineHighlight();
    }

    private final RowBinder<TimelineRowData> timelineBinder = new RowBinder<TimelineRowData>() {
        @Override
        public String keyOf(TimelineRowData item) {
            return item.key;
        }

        @Override
        public String sigOf(TimelineRowData item) {
            return item.sig;
        }

        @Override
        public View createView(TimelineRowData item) {
            TimelineRowView view = new TimelineRowView();
            view.bind(item);
            return view;
        }

        @Override
        public void bindView(View view, TimelineRowData item) {
            ((TimelineRowView) view).bind(item);
        }
    };

    private Bitmap loadTimelineFrame(String id, double startS) {
        AgentEngine eng = callbacks == null ? null : callbacks.engine();
        if (eng == null || eng.sidebar() == null) return null;
        try {
            JSONObject result = eng.sidebar().previewFrame(id, 0L, startS);
            String dataUrl = result == null ? "" : result.optString("data_url", "");
            int comma = dataUrl.indexOf(',');
            String encoded = comma >= 0 ? dataUrl.substring(comma + 1) : dataUrl;
            if (encoded.isEmpty()) return null;
            byte[] bytes = Base64.decode(encoded, Base64.DEFAULT);
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void requestTimelinePreview(final TimelineRowView row, TimelineRowData item) {
        final String id = bvid == null ? "" : bvid;
        if (id.isEmpty()) {
            row.preview.setError();
            return;
        }
        final String key = id + "|" + Math.round(item.start * 1000.0);
        if (key.equals(row.boundFrameKey)) return;
        row.boundFrameKey = key;
        Bitmap cached = frameCache.get(key);
        if (cached != null && !cached.isRecycled()) {
            row.preview.setFrame(cached);
            return;
        }
        row.preview.setLoading();
        List<TimelineRowView> waiters = timelinePreviewWaiters.get(key);
        if (waiters == null) {
            waiters = new ArrayList<>();
            timelinePreviewWaiters.put(key, waiters);
        }
        if (!waiters.contains(row)) waiters.add(row);
        if (!frameLoading.add(key)) return;
        final double startS = item.start;
        try {
            framePool.execute(new Runnable() {
                @Override
                public void run() {
                    final Bitmap bitmap = loadTimelineFrame(id, startS);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            frameLoading.remove(key);
                            if (killed) return;
                            List<TimelineRowView> list = timelinePreviewWaiters.remove(key);
                            if (list == null || list.isEmpty()) return;
                            if (bitmap != null) {
                                frameCache.put(key, bitmap);
                                for (int i = 0; i < list.size(); i += 1) {
                                    TimelineRowView w = list.get(i);
                                    if (w != null && key.equals(w.boundFrameKey)) w.preview.setFrame(bitmap);
                                }
                            } else {
                                for (int i = 0; i < list.size(); i += 1) {
                                    TimelineRowView w = list.get(i);
                                    if (w != null && key.equals(w.boundFrameKey)) w.preview.setError();
                                }
                            }
                        }
                    });
                }
            });
        } catch (Throwable ignored) {
            frameLoading.remove(key);
            timelinePreviewWaiters.remove(key);
            row.preview.setError();
        }
    }

    /** Small Bilibili-pink "广告" badge drawn inline after an ad-tagged chapter title. */
    private Drawable buildAdBadge() {
        float density = getResources().getDisplayMetrics().density;
        float scaled = getResources().getDisplayMetrics().scaledDensity;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTypeface(NativeTheme.titleTypeface());
        paint.setTextSize(9.5f * scaled);
        String label = "广告";
        float textWidth = paint.measureText(label);
        int height = Math.max(1, Math.round(16f * density));
        int width = Math.max(1, Math.round(textWidth + 10f * density));
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        paint.setColor(NativeTheme.TAB_PINK);
        float radius = 4f * density;
        canvas.drawRoundRect(new RectF(0f, 0f, width, height), radius, radius, paint);
        paint.setColor(0xFFFFFFFF);
        Paint.FontMetrics fm = paint.getFontMetrics();
        float baseline = height / 2f - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(label, 5f * density, baseline, paint);
        BitmapDrawable drawable = new BitmapDrawable(getResources(), bitmap);
        drawable.setBounds(0, 0, width, height);
        return drawable;
    }

    private final class TimelineRowView extends LinearLayout {
        final TimelinePreviewView preview;
        final TextView titleView;
        final TextView range;
        final TextView body;
        double currentStart;
        double currentEnd;
        boolean highlighted;
        String boundFrameKey = "";

        TimelineRowView() {
            super(context);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(0, dp(7), dp(8), dp(7));
            setBackground(NativeTheme.rounded(card2(), dp(14)));
            setClipToOutline(true);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
            rowLp.bottomMargin = dp(10);
            setLayoutParams(rowLp);
            preview = new TimelinePreviewView(context);
            addView(preview, new LinearLayout.LayoutParams(dp(126f), dp(80f)));
            LinearLayout textCol = new LinearLayout(context);
            textCol.setOrientation(VERTICAL);
            LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(0, -2, 1f);
            colLp.leftMargin = dp(4);
            addView(textCol, colLp);
            range = new TextView(context);
            range.setTextColor(accent());
            range.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.8f);
            range.setTypeface(NativeTheme.numberTypeface());
            textCol.addView(range, new LinearLayout.LayoutParams(-1, -2));
            titleView = new TextView(context);
            titleView.setTextColor(NativeTheme.foreground(context));
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.6f);
            titleView.setTypeface(NativeTheme.titleTypeface());
            titleView.setMaxLines(2);
            titleView.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(-1, -2);
            titleLp.topMargin = dp(2);
            textCol.addView(titleView, titleLp);
            body = new TextView(context);
            body.setTextColor(dim());
            body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
            body.setTypeface(NativeTheme.bodyTypeface());
            applyLineHeight(body, 11.2f, 1.5f);
            body.setMaxLines(2);
            body.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(-1, -2);
            bodyLp.topMargin = dp(4);
            textCol.addView(body, bodyLp);
            setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    Haptics.tap(v);
                    if (callbacks != null) callbacks.onSeekRequested(bvid, currentStart);
                }
            });
        }

        void setHighlighted(boolean on) {
            if (this.highlighted == on && (on || getForeground() == null)) return;
            this.highlighted = on;
            if (!on) {
                setForeground(null);
                return;
            }
            GradientDrawable border = NativeTheme.rounded(0, dp(14));
            border.setStroke(Math.max(2, dp(1.6f)), accent());
            setForeground(border);
        }

        void bind(TimelineRowData item) {
            currentStart = item.start;
            currentEnd = item.end;
            if (item.isAd) {
                SpannableStringBuilder title = new SpannableStringBuilder(item.title);
                title.append(" ");
                Drawable badge = buildAdBadge();
                title.setSpan(new ImageSpan(badge, ImageSpan.ALIGN_CENTER),
                    title.length() - 1, title.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                titleView.setText(title);
            } else {
                titleView.setText(item.title);
            }
            range.setText(fmt(item.start) + " – " + fmt(item.end));
            boolean hasReason = item.reason != null && !item.reason.isEmpty();
            body.setText(hasReason ? item.reason : "");
            setVisible(body, hasReason);
            setClickable(true);
            setFocusable(true);
            setContentDescription(fmt(item.start) + " " + item.title + (item.isAd ? " 广告" : ""));
            setHighlighted(false);
            requestTimelinePreview(this, item);
        }
    }

    // ---------------------------------------------------------------- tab 3: 提问

    private TextView buildLiveStatus() {
        TextView view = new TextView(context);
        view.setTextColor(accent());
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        view.setTypeface(NativeTheme.titleTypeface());
        view.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setPadding(dp(2), dp(2), dp(2), 0);
        view.setVisibility(GONE);
        return view;
    }

    private String liveStatusText(String fallback) {
        return LiveAction.status(snap == null || snap.chat == null ? null : snap.chat.steps, fallback);
    }

    private boolean isAskEntry(AgentModels.Step s) {
        if (s == null || s.kind == null) return false;
        String id = s.id == null ? "" : s.id;
        if ("user".equals(s.kind)) return id.startsWith("side-user-");
        if ("assistant".equals(s.kind)) return id.startsWith("side-reply-");
        return false;
    }

    private void renderAskTab(boolean animate) {
        List<AskRowData> rows = new ArrayList<>();
        if (snap != null && snap.chat != null && snap.chat.steps != null) {
            for (int i = 0; i < snap.chat.steps.size(); i += 1) {
                AgentModels.Step step = snap.chat.steps.get(i);
                if (!isAskEntry(step)) continue;
                String id = safe(step.id);
                boolean user = "user".equals(step.kind);
                if (!user) {
                    String text = nonEmpty(step.thinking, step.detail).trim();
                    if (text.isEmpty()) continue;
                }
                String key = (user ? "u:" : "a:") + id;
                rows.add(new AskRowData(key, stepHash(step) + ":" + step.kind, step, user));
            }
        }
        boolean wasAtBottom = askAutoFollow || !askScroll.canScrollVertically(1);
        boolean trailingQuestion = !rows.isEmpty() && rows.get(rows.size() - 1).user;
        int beforeCount = askList.count();
        boolean changed = askList.render(rows, animate, askBinder);
        int afterCount = askList.count();
        boolean newRows = afterCount > beforeCount;
        boolean pending = sending || trailingQuestion
            || (rows.isEmpty() && snap != null && snap.askActive);
        boolean pendingChanged = pending != askPendingVisible;
        askPendingVisible = pending;
        updateAskEmptyContent();
        setVisible(askPendingSkeleton, pending);
        setVisible(askPendingStatus, pending);
        if (pending) {
            askPendingStatus.setText(LiveAction.status(
                snap == null || snap.chat == null ? null : snap.chat.steps, null));
        }
        setVisible(askEmpty.root, rows.isEmpty() && !pending);
        updateAskComposer();
        if (wasAtBottom && (newRows || pendingChanged || (changed && pending))) {
            askAutoFollow = true;
            scrollAskToBottom();
        }
    }

    private void updateAskComposer() {
        if (askInput != null) {
            askInput.setEnabled(true);
            askInput.setTextColor(NativeTheme.foreground(context));
            String hint = "问这个视频的任何问题…";
            if (askFrameState == ASK_FRAME_CAPTURING) {
                hint = queuedAskQuestion.isEmpty()
                    ? "正在截取画面，可直接输入问题…" : "截取完成后自动发送…";
            } else if (askFrameState == ASK_FRAME_READY) {
                hint = "问这张圈选画面的任何问题…";
            } else if (askFrameState == ASK_FRAME_FAILED) {
                hint = "圈选画面截取失败，仍可继续提问…";
            }
            askInput.setHint(hint);
        }
        if (askSend != null) {
            askSend.setAlpha(sending ? 0.5f : 1f);
        }
    }

    private boolean hasPendingAskFrame() {
        return askFrameState != ASK_FRAME_NONE;
    }

    private void updateAskEmptyContent() {
        boolean frame = hasPendingAskFrame();
        if (askEmptyKicker != null) {
            askEmptyKicker.setText(frame ? "✦ 圈选画面" : "✦ 提问");
        }
        if (askEmptyTitle != null) {
            askEmptyTitle.setText(frame ? "想了解圈选画面的什么？" : "向这个视频提问");
        }
        if (askEmptyDesc != null) {
            String desc;
            if (askFrameState == ASK_FRAME_CAPTURING) {
                desc = "正在截取你圈选的画面，可以先输入问题，截取完成后会自动带上图片发送。";
            } else if (askFrameState == ASK_FRAME_READY) {
                desc = "圈选画面已附在下一条提问上，输入问题或点下面的快捷提问，发送时会一起交给 AI。";
            } else if (askFrameState == ASK_FRAME_FAILED) {
                desc = "圈选画面截取失败，仍可直接文字提问；也可以关闭面板后重新双指画圈。";
            } else {
                desc = "不用等速览和分析完成，现在就可以提问；分析完成后会自动把对应的上下文带进后续回答。";
            }
            askEmptyDesc.setText(desc);
        }
        String[] chips = frame
            ? new String[]{"解释这个画面", "画面里是什么", "和视频的关系"}
            : new String[]{"这个视频讲了什么？", "最精彩的是哪一段？", "帮我总结核心观点"};
        for (int i = 0; i < askSuggestionViews.length; i += 1) {
            if (askSuggestionViews[i] != null) askSuggestionViews[i].setText(chips[i]);
        }
    }

    private void updateAskFrameUi() {
        if (askAttachment == null) return;
        boolean show = hasPendingAskFrame();
        setVisible(askAttachment, show);
        if (!show) {
            if (askFrameImage != null) askFrameImage.setImageDrawable(null);
            updateAskEmptyContent();
            return;
        }
        if (askFrameState == ASK_FRAME_READY && !askFramePath.isEmpty()) {
            askFrameImage.setVisibility(VISIBLE);
            askFrameThumbHint.setVisibility(GONE);
            Glide.with(context).load(new File(askFramePath)).centerCrop().into(askFrameImage);
            askFrameTitle.setText("圈选画面 · " + mmss(askFrameSeconds));
            askFrameSub.setText("视频已暂停 · 将随下一条提问发送");
        } else if (askFrameState == ASK_FRAME_CAPTURING) {
            askFrameImage.setVisibility(GONE);
            askFrameImage.setImageDrawable(null);
            askFrameThumbHint.setVisibility(VISIBLE);
            askFrameThumbHint.setText("截取中");
            askFrameTitle.setText("正在截取圈选画面 · " + mmss(askFrameSeconds));
            askFrameSub.setText(queuedAskQuestion.isEmpty()
                ? "视频已暂停 · 可先输入问题，截取完成后自动带上图片"
                : "视频已暂停 · 截取完成后自动发送这条提问");
        } else {
            askFrameImage.setVisibility(GONE);
            askFrameImage.setImageDrawable(null);
            askFrameThumbHint.setVisibility(VISIBLE);
            askFrameThumbHint.setText("失败");
            askFrameTitle.setText("圈选画面截取失败");
            askFrameSub.setText("视频已暂停 · 可继续文字提问，或关闭后重新画圈");
        }
        askFrameClose.setVisibility(askFrameState == ASK_FRAME_CAPTURING || sending ? GONE : VISIBLE);
        updateAskEmptyContent();
    }

    private static String mmss(double seconds) {
        long total = Math.max(0L, Math.round(seconds));
        return String.format(Locale.US, "%02d:%02d", total / 60, total % 60);
    }

    private final RowBinder<AskRowData> askBinder = new RowBinder<AskRowData>() {
        @Override
        public String keyOf(AskRowData item) {
            return item.key;
        }

        @Override
        public String sigOf(AskRowData item) {
            return item.sig;
        }

        @Override
        public View createView(AskRowData item) {
            if (item.user) {
                AskUserView view = new AskUserView();
                bindAskUser(view, item.step);
                return view;
            }
            AskAnswerView view = new AskAnswerView();
            view.bind(item.step);
            return view;
        }

        @Override
        public void bindView(View view, AskRowData item) {
            if (item.user) bindAskUser((AskUserView) view, item.step);
            else ((AskAnswerView) view).bind(item.step);
        }
    };

    private void bindAskUser(AskUserView view, AgentModels.Step step) {
        String text = nonEmpty(step.thinking, step.detail).trim();
        boolean showText = !text.isEmpty();
        setVisible(view.bubble, showText);
        if (showText) view.bubble.setText(formatInline(text));
        StringBuilder sig = new StringBuilder();
        if (step.images != null) {
            for (int i = 0; i < step.images.size(); i += 1) {
                AgentModels.ImageRef ref = step.images.get(i);
                if (ref == null) continue;
                sig.append(ref.key).append('|').append(ref.path).append(';');
            }
        }
        if (sig.toString().equals(view.imagesSig)) return;
        view.imagesSig = sig.toString();
        view.images.removeAllViews();
        if (step.images == null || step.images.isEmpty()) {
            setVisible(view.images, false);
            return;
        }
        AgentEngine eng = callbacks == null ? null : callbacks.engine();
        AgentStore store = eng == null ? null : eng.storeRef();
        boolean any = false;
        if (store != null) {
            for (int i = 0; i < step.images.size(); i += 1) {
                AgentModels.ImageRef ref = step.images.get(i);
                if (ref == null) continue;
                File file = store.imageFile(chatId, ref);
                if (file == null || !file.exists()) continue;
                ImageView image = new ImageView(context);
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                GradientDrawable bg = NativeTheme.rounded(dark() ? 0xFF24262D : 0xFFEDE8DF, dp(11));
                bg.setStroke(Math.max(1, dp(1.2f)), dark() ? 0x99FB7299 : 0x88FB7299);
                image.setBackground(bg);
                image.setClipToOutline(true);
                Glide.with(context).load(file).centerCrop().into(image);
                LinearLayout.LayoutParams imgLp = new LinearLayout.LayoutParams(dp(156), dp(56));
                imgLp.gravity = Gravity.END;
                imgLp.bottomMargin = dp(6);
                view.images.addView(image, imgLp);
                any = true;
            }
        }
        setVisible(view.images, any);
    }

    private final class AskUserView extends LinearLayout {
        final LinearLayout images;
        final TextView bubble;
        String imagesSig = "";

        AskUserView() {
            super(context);
            setOrientation(VERTICAL);
            setGravity(Gravity.END);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(3);
            lp.bottomMargin = dp(11);
            setLayoutParams(lp);
            images = new LinearLayout(context);
            images.setOrientation(VERTICAL);
            images.setVisibility(GONE);
            addView(images, new LinearLayout.LayoutParams(-1, -2));
            bubble = new TextView(context);
            bubble.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            bubble.setLineSpacing(dp(3f), 1.38f);
            bubble.setTextColor(dark() ? 0xFFFFD1DE : 0xFF5A2434);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(dark() ? 0x33FB7299 : 0xFFFFECF1);
            float r = dp(10);
            bg.setCornerRadii(new float[]{r, r, r, r, dp(3), dp(3), r, r});
            bubble.setBackground(bg);
            bubble.setPadding(dp(15), dp(11), dp(15), dp(11));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
            blp.gravity = Gravity.END;
            addView(bubble, blp);
        }
    }

    private final class AskAnswerView extends LinearLayout {
        final LinearLayout body;
        String boundText = "";

        AskAnswerView() {
            super(context);
            setOrientation(VERTICAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(12);
            setLayoutParams(lp);
            TextView label = new TextView(context);
            label.setText("✦ AI");
            label.setTextColor(accent());
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
            label.setTypeface(NativeTheme.titleTypeface());
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(-1, -2);
            labelLp.bottomMargin = dp(6);
            addView(label, labelLp);
            body = new LinearLayout(context);
            body.setOrientation(VERTICAL);
            body.setPadding(dp(4), 0, dp(2), dp(8));
            addView(body, new LinearLayout.LayoutParams(-1, -2));
        }

        void bind(AgentModels.Step step) {
            String text = nonEmpty(step.thinking, step.detail).trim();
            if (text.equals(boundText)) return;
            boundText = text;
            body.removeAllViews();
            if (!text.isEmpty()) {
                body.addView(renderMarkdownView(text), new LinearLayout.LayoutParams(-1, -2));
            }
        }
    }

    /** Start a fresh circled-frame question session in the shared ask composer. */
    void beginPendingAskFrame(double seconds) {
        if (killed) return;
        askRequestSerial += 1;
        askFrameState = ASK_FRAME_CAPTURING;
        askFramePath = "";
        askFrameLabel = "";
        askFrameSeconds = Math.max(0.0, seconds);
        queuedAskQuestion = "";
        sending = false;
        askAutoFollow = true;
        if (askInput != null) askInput.setText("");
        updateAskFrameUi();
        updateAskComposer();
        if (bound) renderAskTab(false);
    }

    /** Attach the completed circled-frame image to the next ask in this conversation. */
    void setPendingAskFrame(String path, String label) {
        if (killed) return;
        String p = path == null ? "" : path.trim();
        if (p.isEmpty()) {
            markPendingAskFrameFailed();
            return;
        }
        askFrameState = ASK_FRAME_READY;
        askFramePath = p;
        askFrameLabel = label == null ? "" : label.trim();
        updateAskFrameUi();
        if (!queuedAskQuestion.isEmpty()) {
            String q = queuedAskQuestion;
            queuedAskQuestion = "";
            updateAskFrameUi();
            dispatchAsk(q, true);
        } else {
            updateAskComposer();
            if (bound) renderAskTab(false);
        }
    }

    /** Report a failed frame capture; any already-typed question falls back to text. */
    void markPendingAskFrameFailed() {
        if (killed || askFrameState == ASK_FRAME_NONE) return;
        askFrameState = ASK_FRAME_FAILED;
        askFramePath = "";
        askFrameLabel = "";
        updateAskFrameUi();
        if (!queuedAskQuestion.isEmpty()) {
            String q = queuedAskQuestion;
            queuedAskQuestion = "";
            Toast.makeText(context, "圈选画面截取失败，已按文字发送这条提问", Toast.LENGTH_SHORT).show();
            dispatchAsk(q, false);
        } else {
            updateAskComposer();
            if (bound) renderAskTab(false);
        }
    }

    /** Drop any pending circled frame when the drawer closes or the user removes it. */
    void clearPendingAskFrame() {
        boolean active = askFrameState != ASK_FRAME_NONE || !queuedAskQuestion.isEmpty();
        if (!active) return;
        askRequestSerial += 1;
        askFrameState = ASK_FRAME_NONE;
        askFramePath = "";
        askFrameLabel = "";
        askFrameSeconds = 0.0;
        queuedAskQuestion = "";
        sending = false;
        updateAskFrameUi();
        updateAskComposer();
        if (bound) renderAskTab(false);
    }

    private void sendAskFromInput() {
        if (askInput == null) return;
        String text = askInput.getText() == null ? "" : askInput.getText().toString().trim();
        if (text.isEmpty()) return;
        if (sendAskText(text)) askInput.setText("");
    }

    private boolean sendAskText(String text) {
        String q = text == null ? "" : text.trim();
        if (q.isEmpty()) return false;
        if (sending) return false;
        AgentEngine eng = callbacks == null ? null : callbacks.engine();
        if (eng == null || eng.sidebar() == null) return false;
        hideKeyboard();
        if (askFrameState == ASK_FRAME_CAPTURING) {
            queuedAskQuestion = q;
            sending = true;
            askAutoFollow = true;
            updateAskFrameUi();
            updateAskComposer();
            scrollAskToBottom();
            if (bound) renderAskTab(false);
            return true;
        }
        boolean withFrame = askFrameState == ASK_FRAME_READY && !askFramePath.isEmpty();
        if (askFrameState == ASK_FRAME_FAILED) {
            Toast.makeText(context, "圈选画面截取失败，已按文字发送", Toast.LENGTH_SHORT).show();
        }
        dispatchAsk(q, withFrame);
        return true;
    }

    private void dispatchAsk(final String question, final boolean withFrame) {
        AgentEngine eng = callbacks == null ? null : callbacks.engine();
        if (eng == null || eng.sidebar() == null) {
            sending = false;
            updateAskComposer();
            return;
        }
        final String id = bvid;
        final String q = question;
        final String path = askFramePath;
        final String label = askFrameLabel;
        final double seconds = askFrameSeconds;
        final int serial = ++askRequestSerial;
        sending = true;
        askAutoFollow = true;
        updateAskComposer();
        updateAskFrameUi();
        scrollAskToBottom();
        if (bound) renderAskTab(false);
        try {
            actionPool.execute(new Runnable() {
                @Override
                public void run() {
                    String failure = "";
                    try {
                        AgentEngine eng2 = callbacks == null ? null : callbacks.engine();
                        if (eng2 == null || eng2.sidebar() == null) throw new Exception("AI 暂不可用");
                        if (withFrame) eng2.sidebar().sayFrame(id, q, path, label, seconds);
                        else eng2.sidebar().say(id, q);
                    } catch (Throwable error) {
                        failure = AgentEngine.messageOf(error);
                    }
                    final String error = failure;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (killed || serial != askRequestSerial) return;
                            sending = false;
                            if (!error.isEmpty()) {
                                Toast.makeText(context, error, Toast.LENGTH_SHORT).show();
                                if (askInput != null && (askInput.getText() == null
                                    || askInput.getText().toString().trim().isEmpty())) {
                                    askInput.setText(q);
                                    askInput.setSelection(askInput.getText().length());
                                }
                            } else if (withFrame || askFrameState == ASK_FRAME_FAILED) {
                                askFrameState = ASK_FRAME_NONE;
                                askFramePath = "";
                                askFrameLabel = "";
                                askFrameSeconds = 0.0;
                                queuedAskQuestion = "";
                            }
                            askAutoFollow = true;
                            updateAskFrameUi();
                            updateAskComposer();
                            if (bound) {
                                renderAllTabs(false);
                                renderHeader();
                                scrollAskToBottom();
                                schedulePoll(0);
                            }
                        }
                    });
                }
            });
        } catch (Throwable error) {
            sending = false;
            updateAskComposer();
        }
    }

    // ---------------------------------------------------------------- conversation (对话内容)

    private static boolean isQuickConversationStep(String id) {
        return id.startsWith("side-draft-") || "side-prompt-quick".equals(id)
            || id.startsWith("side-tool-") || "side-think-analyze".equals(id);
    }

    private static boolean isAnalysisConversationStep(String id) {
        return id.startsWith("side-enrich-") || "side-prompt-enrich".equals(id);
    }

    private void renderConversationTab(boolean animate) {
        boolean quickTab = convTab == 0;
        boolean askTab = convTab == 2;
        List<ProcessRowData> rows = new ArrayList<>();
        AgentModels.Step reply = null;
        if (snap != null && snap.chat != null && snap.chat.steps != null) {
            for (int i = 0; i < snap.chat.steps.size(); i += 1) {
                AgentModels.Step step = snap.chat.steps.get(i);
                if (step == null) continue;
                String kind = safe(step.kind);
                String id = safe(step.id);
                if (askTab) {
                    if ("user".equals(kind) && id.startsWith("side-user-")) {
                        rows.add(new ProcessRowData("u:" + id, stepHash(step) + ":user", step));
                    } else if ("assistant".equals(kind) && id.startsWith("side-reply-")) {
                        rows.add(new ProcessRowData("a:" + id, stepHash(step) + ":reply", step));
                    } else if (isProcessKind(kind) && id.startsWith("side-follow-")) {
                        String key = id.isEmpty() ? "follow-" + rows.size() : id;
                        rows.add(new ProcessRowData(key, stepHash(step) + ":" + kind, step));
                    }
                    continue;
                }
                if ("assistant".equals(kind)) {
                    if ((quickTab && "side-draft".equals(id)) || (!quickTab && "side-overview".equals(id))) {
                        reply = step;
                    }
                    continue;
                }
                if (!isProcessKind(kind)) continue;
                if (id.startsWith("side-enrich-warning-")) continue;
                boolean belongs = quickTab ? isQuickConversationStep(id) : isAnalysisConversationStep(id);
                if (!belongs) continue;
                String key = id.isEmpty() ? "step-" + rows.size() : id;
                rows.add(new ProcessRowData(key, stepHash(step) + ":" + kind, step));
            }
        }
        if (!askTab && reply != null) {
            rows.add(new ProcessRowData("reply:" + safe(reply.id), stepHash(reply) + ":reply", reply));
        }
        conversationList.render(rows, animate, processBinder);
        boolean empty = rows.isEmpty();
        boolean running;
        boolean showSkeleton;
        if (askTab) {
            boolean trailingUser = !rows.isEmpty() && "user".equals(rows.get(rows.size() - 1).step.kind);
            boolean pending = starting || loading || sending || trailingUser || (snap != null && snap.askActive);
            running = pending;
            showSkeleton = pending;
            conversationSkeleton.setMode(empty ? VideoAiSkeletonView.MODE_ASK : VideoAiSkeletonView.MODE_LITE);
        } else {
            running = starting || loading || (snap != null && (quickTab ? snap.quickActive : snap.analysisActive));
            showSkeleton = running && reply == null;
            conversationSkeleton.setMode(empty ? VideoAiSkeletonView.MODE_ANALYSIS : VideoAiSkeletonView.MODE_LITE);
        }
        setVisible(conversationSkeleton, showSkeleton);
        setVisible(conversationPendingStatus, showSkeleton);
        if (showSkeleton) {
            String fallback = !askTab && snap != null && snap.analyzing ? "正在分析视频" : null;
            conversationPendingStatus.setText(LiveAction.status(
                snap == null || snap.chat == null ? null : snap.chat.steps, fallback));
        }
        setVisible(conversationEmpty.root, empty && !running);
    }

    private final RowBinder<ProcessRowData> processBinder = new RowBinder<ProcessRowData>() {
        @Override
        public String keyOf(ProcessRowData item) {
            return item.key;
        }

        @Override
        public String sigOf(ProcessRowData item) {
            return item.sig;
        }

        @Override
        public View createView(ProcessRowData item) {
            String kind = item.step == null ? "" : safe(item.step.kind);
            if ("user".equals(kind)) {
                AskUserView view = new AskUserView();
                bindAskUser(view, item.step);
                return view;
            }
            if ("assistant".equals(kind)) {
                ConvReplyView view = new ConvReplyView();
                view.bind(item.step);
                return view;
            }
            ProcessCardView view = new ProcessCardView();
            view.bind(item.step, item.key);
            return view;
        }

        @Override
        public void bindView(View view, ProcessRowData item) {
            if (view instanceof AskUserView) {
                bindAskUser((AskUserView) view, item.step);
            } else if (view instanceof ConvReplyView) {
                ((ConvReplyView) view).bind(item.step);
            } else {
                ((ProcessCardView) view).bind(item.step, item.key);
            }
        }
    };

    private static boolean isProcessKind(String kind) {
        return "prompt".equals(kind) || "thinking".equals(kind) || "tool_call".equals(kind)
            || "tool_result".equals(kind) || "error".equals(kind);
    }

    /** Collapsible process row: prompts/thinking/tool calls stay folded unless tapped. */
    private final class ProcessCardView extends LinearLayout {
        final TextView header;
        final TextView arrow;
        final TextView body;
        String rowKey = "";

        ProcessCardView() {
            super(context);
            setOrientation(VERTICAL);
            setPadding(dp(10), dp(8), dp(10), dp(8));
            setBackground(NativeTheme.rounded(card2(), dp(10)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(8);
            setLayoutParams(lp);
            LinearLayout headRow = new LinearLayout(context);
            headRow.setOrientation(HORIZONTAL);
            headRow.setGravity(Gravity.CENTER_VERTICAL);
            addView(headRow, new LinearLayout.LayoutParams(-1, -2));
            header = new TextView(context);
            header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            header.setTypeface(NativeTheme.titleTypeface());
            header.setSingleLine(true);
            header.setEllipsize(TextUtils.TruncateAt.END);
            headRow.addView(header, new LinearLayout.LayoutParams(0, -2, 1f));
            arrow = new TextView(context);
            arrow.setText("\u203A");
            arrow.setTextColor(dim());
            arrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
            arrow.setGravity(Gravity.CENTER);
            arrow.setIncludeFontPadding(false);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(22), dp(22));
            alp.leftMargin = dp(6);
            headRow.addView(arrow, alp);
            body = new TextView(context);
            body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            body.setTypeface(NativeTheme.bodyTypeface());
            applyLineHeight(body, 11f, 1.5f);
            LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(-1, -2);
            bodyLp.topMargin = dp(3);
            addView(body, bodyLp);
            headRow.setClickable(true);
            headRow.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (rowKey.isEmpty()) return;
                    Haptics.tap(v);
                    boolean next = !convExpandedKeys.contains(rowKey);
                    if (next) convExpandedKeys.add(rowKey); else convExpandedKeys.remove(rowKey);
                    applyExpanded(next);
                }
            });
        }

        void applyExpanded(boolean open) {
            arrow.setRotation(open ? 90f : 0f);
            boolean hasText = body.getText() != null && body.getText().length() > 0;
            setVisible(body, open && hasText);
        }

        void bind(AgentModels.Step step, String key) {
            if (step == null) return;
            rowKey = key == null ? "" : key;
            String kind = safe(step.kind);
            String stepId = safe(step.id);
            boolean running = "running".equals(step.state);
            boolean failed = "failed".equals(step.state);
            String title = safe(step.title).trim();
            if ("side-draft".equals(stepId)) title = "初始对话 · 初稿";
            else if ("side-overview".equals(stepId)) title = "进阶主线 · 定稿";
            if (title.isEmpty()) {
                if ("prompt".equals(kind)) title = "提示词";
                else if ("thinking".equals(kind)) title = "思考";
                else if ("tool_call".equals(kind) || "tool_result".equals(kind)) {
                    title = safe(step.tool).trim();
                    if (title.isEmpty()) title = "工具";
                } else title = "过程";
            }
            StringBuilder head = new StringBuilder(title);
            String meta = safe(step.meta).trim();
            if (!meta.isEmpty() && !meta.equals(title)) head.append(" · ").append(meta);
            if (running) head.append(" · 进行中");
            else if (failed) head.append(" · 失败");
            if (step.ms > 0 && !running) head.append(" · ").append(step.ms).append("ms");
            if (step.tokens > 0 && !running) head.append(" · ").append(step.tokens).append(" tok");
            header.setText(head.toString());
            header.setTextColor(failed ? danger() : (running ? accent() : dim()));

            String bodyText;
            if ("prompt".equals(kind) || "thinking".equals(kind)) {
                bodyText = nonEmpty(step.thinking, step.detail);
            } else if ("tool_call".equals(kind)) {
                bodyText = nonEmpty(step.arguments, step.detail);
            } else if ("tool_result".equals(kind)) {
                bodyText = nonEmpty(step.output, step.detail);
                if (bodyText.trim().isEmpty()) bodyText = step.thinking;
            } else {
                bodyText = nonEmpty(step.thinking, nonEmpty(step.detail, step.output));
            }
            bodyText = bodyText == null ? "" : bodyText.trim();
            boolean hasBody = !bodyText.isEmpty();
            setVisible(arrow, hasBody);
            if (hasBody) {
                String clipped = clipText(bodyText, running ? 1600 : 1200);
                if (!clipped.contentEquals(body.getText())) body.setText(clipped);
                body.setTextColor(failed ? danger() : (running ? NativeTheme.foreground(context) : dim()));
            } else {
                body.setText("");
            }
            applyExpanded(convExpandedKeys.contains(rowKey));
        }
    }

    /** Assistant reply row in the 简介/分析 conversations: always expanded. */
    private final class ConvReplyView extends LinearLayout {
        final TextView label;
        final LinearLayout body;
        String boundText = "";

        ConvReplyView() {
            super(context);
            setOrientation(VERTICAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(2);
            lp.bottomMargin = dp(10);
            setLayoutParams(lp);
            label = new TextView(context);
            label.setTextColor(accent());
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
            label.setTypeface(NativeTheme.titleTypeface());
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(-1, -2);
            labelLp.bottomMargin = dp(6);
            addView(label, labelLp);
            body = new LinearLayout(context);
            body.setOrientation(VERTICAL);
            body.setPadding(dp(4), 0, dp(2), dp(8));
            addView(body, new LinearLayout.LayoutParams(-1, -2));
        }

        void bind(AgentModels.Step step) {
            if (step == null) return;
            String text = nonEmpty(step.thinking, step.detail).trim();
            String id = safe(step.id);
            if ("side-draft".equals(id)) {
                label.setText("✦ 简介回复");
            } else if ("side-overview".equals(id)) {
                label.setText("✦ 分析回复");
            } else if (id.startsWith("side-reply-")) {
                label.setText("✦ 提问回复");
            } else {
                label.setText("✦ 回复");
            }
            if (text.equals(boundText)) return;
            boundText = text;
            body.removeAllViews();
            if (!text.isEmpty()) {
                body.addView(renderMarkdownView(text), new LinearLayout.LayoutParams(-1, -2));
            }
        }
    }

    // ---------------------------------------------------------------- actions

    private void startAnalyze(final boolean force) {
        if (starting) return;
        AgentEngine eng = callbacks == null ? null : callbacks.engine();
        if (eng == null || eng.sidebar() == null) return;
        final String id = bvid;
        starting = true;
        renderHeader();
        renderAllTabs(false);
        actionPool.execute(new Runnable() {
            @Override
            public void run() {
                String failure = "";
                try {
                    AgentEngine eng2 = callbacks == null ? null : callbacks.engine();
                    if (eng2 == null || eng2.sidebar() == null) throw new Exception("AI 暂不可用");
                    eng2.sidebar().analyze(id, force);
                } catch (Throwable error) {
                    failure = AgentEngine.messageOf(error);
                }
                final String error = failure;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (killed) return;
                        starting = false;
                        loading = false;
                        if (!error.isEmpty()) {
                            Toast.makeText(context, error, Toast.LENGTH_SHORT).show();
                        }
                        if (bound) {
                            renderHeader();
                            renderAllTabs(false);
                            schedulePoll(0);
                        }
                    }
                });
            }
        });
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
            View focus = findFocus();
            if (imm != null && focus != null) imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------- data helpers

    private static List<JSONObject> clipsOf(JSONObject bundle) {
        List<JSONObject> out = new ArrayList<>();
        if (bundle == null) return out;
        JSONArray arr = bundle.optJSONArray("clips");
        if (arr == null) arr = bundle.optJSONArray("highlights");
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i += 1) {
            JSONObject item = arr.optJSONObject(i);
            if (item != null) out.add(item);
        }
        Collections.sort(out, new Comparator<JSONObject>() {
            @Override
            public int compare(JSONObject a, JSONObject b) {
                return Double.compare(a.optDouble("start_s", 0.0), b.optDouble("start_s", 0.0));
            }
        });
        return out;
    }

    private static int stepHash(AgentModels.Step s) {
        if (s == null) return 0;
        int h = 17;
        h = 31 * h + safe(s.id).hashCode();
        h = 31 * h + safe(s.kind).hashCode();
        h = 31 * h + safe(s.state).hashCode();
        h = 31 * h + safe(s.title).hashCode();
        h = 31 * h + safe(s.meta).hashCode();
        h = 31 * h + safe(s.tool).hashCode();
        h = 31 * h + safe(s.detail).hashCode();
        h = 31 * h + safe(s.thinking).hashCode();
        h = 31 * h + safe(s.output).hashCode();
        h = 31 * h + safe(s.arguments).hashCode();
        h = 31 * h + (int) (s.ms ^ (s.ms >>> 32));
        h = 31 * h + (int) (s.tokens ^ (s.tokens >>> 32));
        h = 31 * h + (s.images == null ? 0 : s.images.size());
        return h;
    }

    private static String nonEmpty(String first, String fallback) {
        if (first != null && !first.trim().isEmpty()) return first;
        return fallback == null ? "" : fallback;
    }

    private static String clipText(String text, int max) {
        if (text == null) return "";
        String value = text.trim();
        if (value.length() <= max) return value;
        return value.substring(0, max) + "…";
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String fmt(double seconds) {
        long total = Math.max(0L, Math.round(seconds));
        long m = total / 60;
        long s = total % 60;
        return String.format(Locale.US, "%d:%02d", m, s);
    }

    // ---------------------------------------------------------------- theme helpers

    private int dp(float value) {
        return NativeTheme.dp(context, value);
    }

    private boolean dark() {
        return NativeTheme.isDark(context);
    }

    private int accent() {
        return 0xFFFB7299;
    }

    private int accentSoft() {
        return dark() ? 0x33FB7299 : 0xFFFFECF1;
    }

    private int dim() {
        return dark() ? 0xFFDCE0E8 : 0xFF2C3442;
    }

    private int faint() {
        return dark() ? 0xFFC5CBD7 : 0xFF434D5E;
    }

    private int tabMuted() {
        return dark() ? 0xFFDCE0E8 : 0xFF2C3442;
    }

    private int card2() {
        return dark() ? 0xFF22242B : 0xFFF4F5F8;
    }

    private int danger() {
        return dark() ? 0xFFFF7F78 : 0xFFD54848;
    }

    private void applyLineHeight(TextView view, float sp, float multiplier) {
        if (view == null) return;
        float sizePx = sp * context.getResources().getDisplayMetrics().scaledDensity;
        android.text.TextPaint paint = view.getPaint();
        android.graphics.Paint.FontMetrics fm = paint.getFontMetrics();
        float natural = fm.descent - fm.ascent;
        float target = sizePx * multiplier;
        float extra = Math.max(0f, target - natural);
        view.setLineSpacing(extra, 1.0f);
    }

    private CharSequence formatInline(String raw) {
        String text = raw == null ? "" : raw;
        SpannableStringBuilder out = new SpannableStringBuilder();
        int i = 0;
        while (i < text.length()) {
            int b = text.indexOf("**", i);
            int c = text.indexOf('`', i);
            int next;
            boolean bold = false;
            boolean code = false;
            if (b >= 0 && (c < 0 || b < c)) {
                next = b;
                bold = true;
            } else if (c >= 0) {
                next = c;
                code = true;
            } else {
                out.append(text.substring(i));
                break;
            }
            if (next > i) out.append(text.substring(i, next));
            int close = text.indexOf(bold ? "**" : "`", next + (bold ? 2 : 1));
            if (close < 0) {
                out.append(text.substring(next));
                break;
            }
            int start = out.length();
            out.append(text, next + (bold ? 2 : 1), close);
            if (bold) out.setSpan(new StyleSpan(Typeface.BOLD), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (code) out.setSpan(new TypefaceSpan("monospace"), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            i = close + (bold ? 2 : 1);
        }
        return out;
    }

    /** Same native Markdown block renderer used by the home AI conversation. */
    private View renderMarkdownView(String raw) {
        MarkdownRenderer renderer = new MarkdownRenderer(context, new MarkdownRenderer.Listener() {
            @Override
            public void onVideo(String bvid) {
                if (callbacks == null || bvid == null || bvid.trim().isEmpty()) return;
                VideoItem item = new VideoItem();
                item.bvid = bvid.trim();
                callbacks.onOpenVideo(item);
            }

            @Override
            public void onVideoItem(VideoItem item) {
                if (callbacks != null && item != null) callbacks.onOpenVideo(item);
            }

            @Override
            public VideoItem cachedVideo(String bvid) {
                return callbacks == null || bvid == null ? null : callbacks.cachedVideo(bvid);
            }

            @Override
            public void requestVideo(String bvid, MarkdownRenderer.VideoCardCallback callback) {
                if (callbacks == null) {
                    if (callback != null) callback.onResult(null);
                } else {
                    callbacks.requestVideo(bvid, callback);
                }
            }
        });
        return renderer.render(raw == null ? "" : raw);
    }
}
