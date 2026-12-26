package com.biibiagent.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.method.LinkMovementMethod;
import android.text.style.ForegroundColorSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.text.style.UnderlineSpan;
import android.text.style.URLSpan;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Calendar;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Full-screen Agent page opened from the bottom tab bar's Agent entry.
 * Mirrors the desktop Agent chat: foldable thinking / tool-call / tool-result /
 * reply blocks, markdown replies, streaming cursor, usage header, quick
 * prompts, saved history and OpenCode Go settings.
 */
final class FishView extends FrameLayout {
    interface Host {
        void onClose();

        void onOpenVideo(VideoItem item);
    }

    private static final int COLOR_OK = 0xFF30A46C;
    private static final int COLOR_ERR = 0xFFE5484D;
    private static final int COLOR_WARN = 0xFFD97706;
    private static final int COLOR_TOOL_CALL = 0xFFC08A3E;

    /** Inline markdown spans: bold, strikethrough, code, links and italics. */
    private static final Pattern INLINE_MARKDOWN = Pattern.compile(
        "\\*\\*([^*\\n]+)\\*\\*|__([^_\\n]+)__|~~([^~\\n]+)~~|`([^`\\n]+)`"
            + "|\\[([^\\]\\n]*)\\]\\(([^)\\s]+)\\)"
            + "|(?<![A-Za-z0-9])\\*([^*\\n]+)\\*|(?<![A-Za-z0-9])_([^_\\n]+)_(?![A-Za-z0-9])");

    private static final String[] QUICK_LABELS = {"今日推荐", "全站排行", "稍后再看", "我的动态", "整理收藏夹"};
    private static final String[] QUICK_PROMPTS = {
        "从首页推荐里挑 3 个值得看的视频，各给一句话理由。",
        "看看全站排行榜，挑 3 个值得看的视频。",
        "看看我的稍后再看，按值得看的顺序排列。",
        "看看我关注的人最近发了什么。",
        "帮我审计收藏夹：列出分类和数量，找出重复、失效和长期未分类的视频，先给我整理方案，不要执行。"
    };
    private static final String[] HOME_REC_PROMPTS = {
        "从首页推荐里挑 3 个值得看的视频，各给一句话理由。",
        "帮我审计收藏夹：找出重复、失效和未分类的视频。",
        "看看我的稍后再看，按值得看的顺序排列。",
        "看看全站排行榜，挑 3 个值得看的视频。"
    };

    private final Context context;
    private final AgentEngine engine;
    private final Host host;
    private final CookieStore cookies;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final int topInset;
    private final int headerHeight;
    private final int navBarHeight;

    // Root children
    private final LinearLayout column;
    private final ScrollView threadScroll;
    private final LinearLayout threadStack;
    private final ScrollView emptyScroll;
    private final LinearLayout emptyContent;
    private final FrameLayout emptyComposerSlot;
    private final TextView emptyKeyHint;
    private final FrameLayout drawerSheet;
    private final LinearLayout drawerContent;
    private final FrameLayout drawerComposerSlot;
    private final LinearLayout drawerHistory;
    private final RecyclerView drawerHistoryRecycler;
    private final LinearLayoutManager drawerHistoryLayout;
    private final DrawerHistoryAdapter drawerHistoryAdapter;
    private final View drawerScrim;
    private final View drawerGripWrap;
    private final FrostedBackdropView topBlur;
    private final ImageButton settingsFab;
    private final LinearLayout composerPanel;
    private final TextView sendButton;
    private final EditText composer;
    private final View headerBar;
    private TextView usageView;

    // Pages / overlays
    private FrameLayout historyPage;
    private LinearLayout historyList;
    private TextView historySummary;
    private TextView historyClearButton;
    private String clearConfirmArmed = "";
    private final FrameLayout settingsOverlay;
    private EditText settingsKey;
    private EditText settingsModel;
    private View lightbox;

    // Drawer / empty state
    private boolean drawerExpanded;
    private boolean drawerExpandedLayout;
    private boolean drawerAnimating;
    private ValueAnimator drawerAnimator;
    private int drawerHistoryGeneration;
    private final ExecutorService drawerPool = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable task) {
            Thread thread = new Thread(task, "biibiagent-drawer-history");
            thread.setDaemon(true);
            return thread;
        }
    });
    private boolean emptyUiShown;
    private boolean chatUiShown;
    private final int drawerCollapsedHeight;
    // Lazily paged RecyclerView state for the expanded history drawer.
    private static final int HISTORY_PAGE_SIZE = 20;
    private static final int HISTORY_PREFETCH_ROWS = 5;
    private final List<HistoryRow> drawerHistoryItems = new ArrayList<>();
    private String drawerHistoryActiveId = "";
    private int drawerHistoryNextOffset;
    private boolean drawerHistoryHasMore;
    private boolean drawerHistoryLoading;
    private boolean drawerHistoryLoadQueued;
    private boolean drawerHistoryDirty;
    private String latestUserAnchor = "";

    // Rendering state
    private final Map<String, RowHolder> rows = new HashMap<>();
    // Fold keys: "r:<turn>" top-level reply, "t:<turn>" thinking/tool section,
    // and plain error step ids. Replies are auto-folded per latest turn.
    private final Set<String> expanded = new HashSet<>();
    // Fold keys that already received their desktop-style default-open pass, so
    // manually collapsing a generated reply / running process group sticks.
    private final Set<String> autoOpened = new HashSet<>();
    private final LruCache<String, Bitmap> bitmaps = new LruCache<>(24);
    private View welcomeView;
    private TextView waitingView;
    private String renderedChatId = "";
    private String latestReplyAnchor = "";
    private boolean historyOpen;
    private boolean stick = true;
    private volatile boolean renderScheduled;
    private volatile boolean destroyed;
    private AgentModels.Chat historySnapshotChat;
    private String deleteConfirmId = "";
    private Runnable deleteConfirmReset;
    private boolean sidebarAutoSelectSuppressed;
    private volatile boolean hostActive = true;

    // Conversation frontend: the UI only paints rows polled from the SQLite
    // backend. The engine is a command/control API, not a UI render source.
    private final ExecutorService dbPollPool = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable task) {
            Thread thread = new Thread(task, "biibiagent-chat-poll");
            thread.setDaemon(true);
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            return thread;
        }
    });
    private final Map<String, AgentModels.Step> dbSteps = new LinkedHashMap<>();
    private final List<String> dbOrder = new ArrayList<>();
    private AgentModels.Snapshot dbSnapshot = new AgentModels.Snapshot();
    private String dbChatId = "";
    private long dbRevision = 0L;
    private String dbMetaSig = "";
    private boolean dbPollInFlight;
    private boolean dbPollHasResult;
    private final Runnable dbPollRunnable = new Runnable() {
        @Override
        public void run() {
            runDbPoll();
        }
    };

    // ---- video card markdown (```video ... ```) ----
    private static final Pattern BVID_PATTERN = Pattern.compile("BV[0-9A-Za-z]{10}");
    private final Map<String, VideoItem> cardCache = new HashMap<>();
    private final Set<String> loadingCards = new HashSet<>();
    private final Set<String> failedCards = new HashSet<>();
    private int cardVersion;
    private final ExecutorService cardPool = Executors.newFixedThreadPool(2, new ThreadFactory() {
        @Override
        public Thread newThread(Runnable task) {
            Thread thread = new Thread(task, "biibiagent-video-card");
            thread.setDaemon(true);
            return thread;
        }
    });

    private static final class RowHolder {
        View view;
        String signature;
    }

    private static final class RenderItem {
        String key = "";
        String kind = "";
        String anchor = "";
        AgentModels.Step step;
        final List<AgentModels.Step> steps = new ArrayList<>();
        double turnCost;
        long turnMs;
        boolean running;
        boolean sidebar;
    }

    /** Small filled circle used for header / fold status dots. */
    private static final class DotView extends View {
        int color = 0xFF888888;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final float radius;

        DotView(Context context, float radiusDp) {
            super(context);
            radius = NativeTheme.dp(context, radiusDp);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setDotColor(int value) {
            if (color != value) {
                color = value;
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            paint.setColor(color);
            canvas.drawCircle(getWidth() / 2f, getHeight() / 2f, radius, paint);
        }
    }

    FishView(Context context, CookieStore cookies, BiliApi api, BiliExtras extras, Host host) {
        super(context);
        this.context = context;
        this.host = host;
        this.cookies = cookies;
        this.prefs = context.getSharedPreferences("biibiagent_native_ui", 0);
        setBackgroundColor(NativeTheme.background(context));
        setClickable(true);
        this.topInset = TopBlur.insetTop(this);
        this.headerHeight = this.topInset + dp(52);
        this.navBarHeight = navBar();
        this.drawerCollapsedHeight = dp(20) + dp(2) + dp(64) + dp(14) + navBarHeight;
        this.engine = AgentEngine.get(context, cookies, api, extras);
        this.engine.setListener(new AgentEngine.Listener() {
            @Override
            public void onAgentChanged() {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!destroyed) scheduleDbPoll(0L);
                    }
                });
            }

            @Override
            public void onChatsChanged() {
                drawerHistoryDirty = true;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!destroyed && drawerExpanded) scheduleRender();
                    }
                });
            }

            @Override
            public void onToast(String message, boolean error) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!destroyed) Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
                    }
                });
            }

            @Override
            public void onSidebarHistory(final String chatId) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        maybeAutoSelectSidebarChat(chatId);
                    }
                });
            }
        });

        // ---- conversation thread (full-screen, scrolls under the status blur) ----
        this.column = new LinearLayout(context);
        this.column.setOrientation(LinearLayout.VERTICAL);
        this.column.setBackgroundColor(NativeTheme.background(context));
        addView(column, new FrameLayout.LayoutParams(-1, -1));

        this.threadScroll = new ScrollView(context);
        threadScroll.setClipToPadding(false);
        threadScroll.setFillViewport(true);
        threadScroll.setVerticalScrollBarEnabled(false);
        threadScroll.setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
        this.threadStack = new LinearLayout(context);
        threadStack.setOrientation(LinearLayout.VERTICAL);
        threadStack.setPadding(dp(16), topInset + dp(24), dp(16), drawerCollapsedHeight + dp(20));
        threadScroll.addView(threadStack, new FrameLayout.LayoutParams(-1, -2));
        threadScroll.setOnScrollChangeListener(new OnScrollChangeListener() {
            @Override
            public void onScrollChange(View view, int scrollX, int scrollY, int oldScrollX, int oldScrollY) {
                stick = !threadScroll.canScrollVertically(1);
            }
        });
        column.addView(threadScroll, new LinearLayout.LayoutParams(-1, -1));

        // ---- empty / new conversation page ----
        this.emptyScroll = new ScrollView(context);
        emptyScroll.setFillViewport(true);
        emptyScroll.setVerticalScrollBarEnabled(false);
        emptyScroll.setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
        this.emptyContent = new LinearLayout(context);
        emptyContent.setOrientation(LinearLayout.VERTICAL);
        emptyContent.setGravity(Gravity.CENTER_HORIZONTAL);
        emptyContent.setPadding(dp(20), topInset + dp(116), dp(20), dp(28));
        emptyScroll.addView(emptyContent, new ScrollView.LayoutParams(-1, -2));
        this.emptyComposerSlot = new FrameLayout(context);
        this.emptyKeyHint = new TextView(context);
        buildEmptyContent();
        addView(emptyScroll, new FrameLayout.LayoutParams(-1, -1));
        emptyScroll.setVisibility(GONE);

        // ---- single composer bar, moved between empty page and bottom drawer ----
        this.composerPanel = new LinearLayout(context);
        composerPanel.setOrientation(LinearLayout.HORIZONTAL);
        composerPanel.setGravity(Gravity.CENTER_VERTICAL);
        composerPanel.setPadding(dp(9), 0, dp(10), 0);
        composerPanel.setMinimumHeight(dp(64));

        TextView plus = new TextView(context);
        plus.setText("+");
        plus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f);
        plus.setTextColor(NativeTheme.secondary(context));
        plus.setTypeface(NativeTheme.bodyTypeface());
        plus.setGravity(Gravity.CENTER);
        plus.setBackground(NativeTheme.circle(NativeTheme.isDark(context) ? 0x1FFFFFFF : 0xFFF1F3F6));
        plus.setContentDescription("新建会话");
        plus.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                Haptics.tap(view);
                startNewChat();
            }
        });
        LinearLayout.LayoutParams plusParams = new LinearLayout.LayoutParams(dp(36), dp(36));
        plusParams.rightMargin = dp(7);
        composerPanel.addView(plus, plusParams);

        this.composer = new EditText(context);
        composer.setTextColor(NativeTheme.foreground(context));
        composer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        composer.setTypeface(NativeTheme.bodyTypeface());
        composer.setSingleLine(false);
        composer.setMaxLines(4);
        composer.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        composer.setPadding(dp(2), 0, dp(2), 0);
        composer.setBackgroundColor(0);
        composer.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_ENTER_ACTION);
        composer.setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        // Show the IME only for a completed tap, never while an upward drawer swipe starts on the field.
        composer.setShowSoftInputOnFocus(false);
        composer.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                showKeyboard();
            }
        });
        composer.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateComposerButton();
            }
        });
        composerPanel.addView(composer, new LinearLayout.LayoutParams(0, -1, 1f));

        this.sendButton = new TextView(context);
        sendButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        sendButton.setTypeface(NativeTheme.titleTypeface());
        sendButton.setTextColor(0xFFFFFFFF);
        sendButton.setGravity(Gravity.CENTER);
        sendButton.setBackground(NativeTheme.circle(NativeTheme.TAB_PINK));
        sendButton.setContentDescription("发送");
        sendButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                Haptics.tap(view);
                if (engine.isCurrentRunning()) {
                    engine.cancel();
                } else {
                    sendCurrent();
                }
            }
        });
        LinearLayout.LayoutParams sendParams = new LinearLayout.LayoutParams(dp(40), dp(40));
        sendParams.leftMargin = dp(7);
        composerPanel.addView(sendButton, sendParams);

        // ---- drawer sheet (no surrounding scrim/background) ----
        this.drawerScrim = new View(context);
        drawerScrim.setBackgroundColor(0);
        drawerScrim.setClickable(true);
        drawerScrim.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                collapseDrawer(true);
            }
        });
        addView(drawerScrim, new FrameLayout.LayoutParams(-1, -1));
        drawerScrim.setVisibility(GONE);

        this.drawerSheet = new FrameLayout(context);
        GradientDrawable sheetBg = roundedTop(NativeTheme.drawerSheet(context), dp(18));
        drawerSheet.setBackground(sheetBg);
        drawerSheet.setElevation(0f);
        drawerSheet.setClipChildren(true);
        drawerSheet.setClipToPadding(true);
        drawerSheet.setClipToOutline(true);
        FrameLayout.LayoutParams sheetParams = new FrameLayout.LayoutParams(-1, drawerExpandedHeight());
        sheetParams.gravity = Gravity.BOTTOM;
        addView(drawerSheet, sheetParams);
        FrostedBackdropView drawerBlur = new FrostedBackdropView(context);
        drawerBlur.setBlurRadiusDp(NativeTheme.DRAWER_BLUR_DP);
        drawerBlur.setGpuBlurEnabled(false);
        drawerBlur.setTint(NativeTheme.drawerTint(context, NativeTheme.isDark(context)));
        drawerBlur.setSource(threadScroll);
        drawerSheet.addView(drawerBlur, new FrameLayout.LayoutParams(-1, -1));
        this.drawerContent = new LinearLayout(context);
        drawerContent.setOrientation(LinearLayout.VERTICAL);
        drawerSheet.addView(drawerContent, new FrameLayout.LayoutParams(-1, -1));
        drawerSheet.setVisibility(GONE);

        LinearLayout gripWrap = new LinearLayout(context);
        gripWrap.setOrientation(LinearLayout.HORIZONTAL);
        gripWrap.setGravity(Gravity.CENTER);
        gripWrap.setClickable(true);
        gripWrap.setFocusable(true);
        gripWrap.setContentDescription("上拉查看聊天记录");
        View grip = new View(context);
        grip.setBackground(NativeTheme.rounded(
            NativeTheme.isDark(context) ? 0x40FFFFFF : 0x2E111827, dp(2)));
        gripWrap.addView(grip, new LinearLayout.LayoutParams(dp(64), dp(4)));
        this.drawerGripWrap = gripWrap;
        drawerContent.addView(gripWrap, new LinearLayout.LayoutParams(-1, dp(20)));
        installDrawerGripTouch(gripWrap);

        // The body stacks history behind the composer tray. The whole sheet keeps
        // its expanded height and slides via translationY; the composer fades out
        // as the history list is revealed, so drag/open/collapse stay on the UI
        // thread without per-frame layout passes.
        FrameLayout drawerBody = new FrameLayout(context);
        drawerBody.setClipChildren(true);

        // Expanded drawer is only chat history: the composer is hidden while open.
        this.drawerHistory = new DrawerHistoryPanel(context);
        drawerHistory.setOrientation(LinearLayout.VERTICAL);
        drawerHistory.setVisibility(GONE);

        this.drawerHistoryLayout = new LinearLayoutManager(context);
        this.drawerHistoryRecycler = new RecyclerView(context);
        drawerHistoryRecycler.setLayoutManager(drawerHistoryLayout);
        drawerHistoryRecycler.setHasFixedSize(true);
        drawerHistoryRecycler.setItemViewCacheSize(20);
        drawerHistoryRecycler.setItemAnimator(null);
        drawerHistoryRecycler.setVerticalScrollBarEnabled(false);
        drawerHistoryRecycler.setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
        drawerHistoryRecycler.setClipToPadding(false);
        drawerHistoryRecycler.setPadding(dp(10), 0, dp(10), dp(16));
        this.drawerHistoryAdapter = new DrawerHistoryAdapter();
        drawerHistoryRecycler.setAdapter(drawerHistoryAdapter);
        drawerHistoryRecycler.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                if (dy <= 0 || !drawerExpanded) return;
                if (drawerHistoryLoading || drawerHistoryLoadQueued || !drawerHistoryHasMore) return;
                int count = drawerHistoryItems.size();
                if (count <= 0) return;
                int last = drawerHistoryLayout.findLastVisibleItemPosition();
                if (last >= count - HISTORY_PREFETCH_ROWS) scheduleDrawerHistoryPage();
            }
        });
        drawerHistory.addView(drawerHistoryRecycler, new LinearLayout.LayoutParams(-1, 0, 1f));
        drawerBody.addView(drawerHistory, new FrameLayout.LayoutParams(-1, -1));

        this.drawerComposerSlot = new DrawerComposerSlot(context);
        drawerComposerSlot.setPadding(dp(14), dp(2), dp(14), dp(14) + navBarHeight);
        drawerComposerSlot.setBackgroundColor(0);
        drawerBody.addView(drawerComposerSlot, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        drawerContent.addView(drawerBody, new LinearLayout.LayoutParams(-1, 0, 1f));

        // ---- status bar gradient blur + floating settings ----
        this.topBlur = new FrostedBackdropView(context);
        topBlur.setClickable(false);
        topBlur.setFadeBottom(true);
        topBlur.setGpuBlurEnabled(false);
        topBlur.setSource(threadScroll);
        addView(topBlur, new FrameLayout.LayoutParams(-1, topInset + dp(14)));
        TopBlur.install(this, topBlur, 14);

        // ---- header (kept unattached for legacy helpers; no top bar in the UI) ----
        this.headerBar = buildHeader(topInset);

        this.settingsOverlay = buildSettingsOverlay();
        settingsOverlay.setVisibility(GONE);
        addView(settingsOverlay, new FrameLayout.LayoutParams(-1, -1));

        this.settingsFab = new ImageButton(context);
        settingsFab.setImageResource(R.drawable.ic_nav_settings);
        settingsFab.setColorFilter(NativeTheme.foreground(context));
        settingsFab.setScaleType(ImageView.ScaleType.FIT_CENTER);
        settingsFab.setPadding(dp(10), dp(10), dp(10), dp(10));
        GradientDrawable fabBg = new GradientDrawable();
        fabBg.setShape(GradientDrawable.OVAL);
        fabBg.setColor(NativeTheme.isDark(context) ? 0x4DFFFFFF : 0xB8FFFFFF);
        fabBg.setStroke(Math.max(1, dp(0.7f)), NativeTheme.hairline(context));
        settingsFab.setBackground(fabBg);
        settingsFab.setElevation(dp(8));
        settingsFab.setContentDescription("AI 设置");
        settingsFab.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                Haptics.tap(view);
                showSettings();
            }
        });
        FrameLayout.LayoutParams fabParams = new FrameLayout.LayoutParams(dp(40), dp(40));
        fabParams.gravity = Gravity.TOP | Gravity.END;
        fabParams.topMargin = topInset + dp(10);
        fabParams.rightMargin = dp(14);
        addView(settingsFab, fabParams);

        attachComposer(emptyComposerSlot, true);
        updateEmptyKeyHint();
        updateComposerButton();
        scheduleRender();
        main.post(new Runnable() {
            @Override
            public void run() {
                if (!destroyed && drawerHistoryItems.isEmpty() && !drawerHistoryLoading) {
                    prepareDrawerHistoryForReveal();
                }
            }
        });
    }

    // ------------------------------------------------------------ empty state

    private int accentSoft() {
        return NativeTheme.isDark(context) ? 0x33FB7299 : 0x1FFB7299;
    }

    private int accentText() {
        return NativeTheme.isDark(context) ? 0xFFFF8FB0 : 0xFFFB7299;
    }

    private GradientDrawable roundedTop(int color, float radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadii(new float[]{radius, radius, radius, radius, 0f, 0f, 0f, 0f});
        return bg;
    }

    private GradientDrawable cardDrawable(int color, float radius, int strokeColor, float strokeWidth) {
        GradientDrawable bg = NativeTheme.rounded(color, radius);
        bg.setStroke(Math.max(1, Math.round(strokeWidth)), strokeColor);
        return bg;
    }

    private void buildEmptyContent() {
        LinearLayout brand = new LinearLayout(context);
        brand.setOrientation(LinearLayout.HORIZONTAL);
        brand.setGravity(Gravity.CENTER_VERTICAL);

        ImageView mark = new ImageView(context);
        mark.setImageResource(R.drawable.ic_nav_ai);
        mark.setColorFilter(NativeTheme.TAB_PINK);
        mark.setPadding(dp(7), dp(7), dp(7), dp(7));
        mark.setBackground(NativeTheme.rounded(accentSoft(), dp(11)));
        brand.addView(mark, new LinearLayout.LayoutParams(dp(34), dp(34)));

        TextView brandTitle = new TextView(context);
        brandTitle.setText("和 AI 说点什么");
        brandTitle.setTextColor(NativeTheme.foreground(context));
        brandTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f);
        brandTitle.setTypeface(NativeTheme.titleTypeface());
        brandTitle.setIncludeFontPadding(false);
        LinearLayout.LayoutParams brandTitleParams = new LinearLayout.LayoutParams(-2, -2);
        brandTitleParams.leftMargin = dp(10);
        brand.addView(brandTitle, brandTitleParams);
        LinearLayout.LayoutParams brandParams = new LinearLayout.LayoutParams(-2, -2);
        brandParams.bottomMargin = dp(16);
        emptyContent.addView(brand, brandParams);

        emptyKeyHint.setTextColor(COLOR_WARN);
        emptyKeyHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        emptyKeyHint.setTypeface(NativeTheme.bodyTypeface());
        emptyKeyHint.setGravity(Gravity.CENTER);
        emptyKeyHint.setPadding(dp(12), dp(6), dp(12), dp(6));
        emptyKeyHint.setBackground(NativeTheme.rounded(
            NativeTheme.isDark(context) ? 0x26D97706 : 0x1AD97706, dp(999)));
        emptyKeyHint.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                Haptics.tap(view);
                showSettings();
            }
        });
        LinearLayout.LayoutParams keyParams = new LinearLayout.LayoutParams(-2, -2);
        keyParams.bottomMargin = dp(10);
        emptyContent.addView(emptyKeyHint, keyParams);

        emptyContent.addView(emptyComposerSlot, new LinearLayout.LayoutParams(-1, dp(66)));

        LinearLayout recHead = new LinearLayout(context);
        recHead.setOrientation(LinearLayout.HORIZONTAL);
        recHead.setGravity(Gravity.CENTER_VERTICAL);
        recHead.setPadding(dp(4), 0, dp(4), 0);
        TextView recTitle = new TextView(context);
        recTitle.setText("推荐问题");
        recTitle.setTextColor(NativeTheme.tertiary(context));
        recTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        recTitle.setTypeface(NativeTheme.titleTypeface());
        recTitle.setLetterSpacing(0.06f);
        recHead.addView(recTitle, new LinearLayout.LayoutParams(-2, -2));
        View recLine = new View(context);
        recLine.setBackgroundColor(NativeTheme.hairline(context));
        LinearLayout.LayoutParams recLineParams = new LinearLayout.LayoutParams(0, Math.max(1, dp(0.5f)), 1f);
        recLineParams.leftMargin = dp(8);
        recHead.addView(recLine, recLineParams);
        LinearLayout.LayoutParams recHeadParams = new LinearLayout.LayoutParams(-1, -2);
        recHeadParams.topMargin = dp(21);
        recHeadParams.bottomMargin = dp(9);
        emptyContent.addView(recHead, recHeadParams);

        LinearLayout recList = new LinearLayout(context);
        recList.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < HOME_REC_PROMPTS.length; i += 1) {
            final String prompt = HOME_REC_PROMPTS[i];
            LinearLayout item = new LinearLayout(context);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(dp(12), dp(11), dp(12), dp(11));
            item.setBackground(cardDrawable(NativeTheme.card(context), dp(14), NativeTheme.hairline(context), dp(0.8f)));
            item.setElevation(dp(1));
            item.setClickable(true);
            item.setContentDescription(prompt);
            item.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View view) {
                    Haptics.tap(view);
                    sendPrompt(prompt);
                }
            });

            ImageView icon = new ImageView(context);
            icon.setImageResource(R.drawable.ic_nav_ai);
            icon.setColorFilter(NativeTheme.TAB_PINK);
            icon.setPadding(dp(6), dp(6), dp(6), dp(6));
            icon.setBackground(NativeTheme.rounded(accentSoft(), dp(8)));
            LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(25), dp(25));
            iconParams.rightMargin = dp(10);
            item.addView(icon, iconParams);

            TextView text = new TextView(context);
            text.setText(prompt);
            text.setTextColor(NativeTheme.foreground(context));
            text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            text.setTypeface(NativeTheme.bodyTypeface());
            text.setLineSpacing(dp(1.5f), 1.3f);
            item.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));

            ImageView arrow = new ImageView(context);
            arrow.setImageResource(R.drawable.ic_chevron_down);
            arrow.setColorFilter(NativeTheme.tertiary(context));
            arrow.setRotation(-90f);
            LinearLayout.LayoutParams arrowParams = new LinearLayout.LayoutParams(dp(14), dp(14));
            arrowParams.leftMargin = dp(6);
            item.addView(arrow, arrowParams);

            LinearLayout.LayoutParams itemParams = new LinearLayout.LayoutParams(-1, -2);
            itemParams.bottomMargin = dp(8);
            recList.addView(item, itemParams);
        }
        emptyContent.addView(recList, new LinearLayout.LayoutParams(-1, -2));
    }

    private void updateEmptyKeyHint() {
        if (emptyKeyHint == null) return;
        boolean hasConfig = ProviderStore.hasUsableConfig(context);
        emptyKeyHint.setVisibility(hasConfig ? GONE : VISIBLE);
        if (!hasConfig) emptyKeyHint.setText("还没有配置模型服务 · 去设置");
    }

    private void attachComposer(FrameLayout slot, boolean heroStyle) {
        if (slot == null || composerPanel == null) return;
        boolean hadFocus = composer.hasFocus();
        ViewParent parent = composerPanel.getParent();
        if (parent != slot) {
            if (parent instanceof ViewGroup) {
                ((ViewGroup) parent).removeView(composerPanel);
            }
            slot.addView(composerPanel, new FrameLayout.LayoutParams(-1, dp(64)));
            if (hadFocus) {
                composer.requestFocus();
                composer.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed || !composer.hasFocus()) return;
                        try {
                            android.view.inputmethod.InputMethodManager imm =
                                (android.view.inputmethod.InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
                            if (imm != null) imm.showSoftInput(composer, 1);
                        } catch (Throwable ignored) {
                        }
                    }
                }, 90L);
            }
        }
        styleComposer(heroStyle);
    }

    private void styleComposer(boolean heroStyle) {
        if (heroStyle) {
            composerPanel.setBackground(cardDrawable(NativeTheme.card(context), dp(15),
                NativeTheme.isDark(context) ? 0x2EFFFFFF : 0x16000000, dp(0.9f)));
            composerPanel.setElevation(dp(4));
        } else {
            int fill = NativeTheme.isDark(context) ? 0x14FFFFFF : 0xFFF3F4F7;
            composerPanel.setBackground(cardDrawable(fill, dp(15),
                NativeTheme.isDark(context) ? 0x10FFFFFF : 0x0D000000, dp(0.6f)));
            composerPanel.setElevation(0f);
        }
    }

    private void sendPrompt(String prompt) {
        if (prompt == null) return;
        String text = prompt.trim();
        if (text.isEmpty()) return;
        if (engine.isBusy()) {
            Toast.makeText(context, "AI 正在回复，等它说完", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!ProviderStore.hasUsableConfig(context)) {
            showSettings();
            Toast.makeText(context, "先配置模型服务", Toast.LENGTH_SHORT).show();
            return;
        }
        stick = true;
        engine.send(text);
        scheduleRender();
    }

    // ------------------------------------------------------------ drawer + history

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (h > 0 && h != oldh && drawerSheet != null && chatUiShown) {
            cancelDrawerAnimator();
            if (drawerExpanded) {
                settleDrawerExpanded();
            } else {
                settleDrawerCollapsed();
            }
        }
    }

    private int drawerExpandedHeight() {
        int h = getHeight();
        if (h <= 0) h = context.getResources().getDisplayMetrics().heightPixels;
        return Math.max(drawerCollapsedHeight + dp(140), Math.round(h * 0.74f));
    }

    private void setDrawerSheetHeight(int height) {
        int bounded = Math.max(drawerCollapsedHeight, Math.min(drawerExpandedHeight(), height));
        ViewGroup.LayoutParams lp = drawerSheet.getLayoutParams();
        if (lp != null && lp.height != bounded) {
            lp.height = bounded;
            drawerSheet.setLayoutParams(lp);
        }
    }

    private void ensureDrawerSheetHeight() {
        setDrawerSheetHeight(drawerExpandedHeight());
        drawerExpandedLayout = true;
    }

    private int drawerSlideSpan() {
        return Math.max(1, drawerExpandedHeight() - drawerCollapsedHeight);
    }

    private float drawerProgress() {
        if (!drawerExpandedLayout) return 0f;
        if (drawerSheet == null || drawerSheet.getVisibility() != VISIBLE) return drawerExpanded ? 1f : 0f;
        float ty = drawerSheet.getTranslationY();
        return Math.max(0f, Math.min(1f, 1f - ty / drawerSlideSpan()));
    }

    private boolean drawerGlobalBlurPaused;

    private void setDrawerBackdropPaused(boolean paused) {
        if (topBlur != null) topBlur.setCapturePaused(paused);
        // Keep FrostedBackdropView global pause off so the drawer blur can sample.
        drawerGlobalBlurPaused = paused;
    }

    private void setDrawerLayerEnabled(boolean enabled) {
        if (drawerHistory == null) return;
        int wanted = enabled ? LAYER_TYPE_HARDWARE : LAYER_TYPE_NONE;
        if (drawerHistory.getLayerType() != wanted) drawerHistory.setLayerType(wanted, null);
    }

    /**
     * Prepare the full-height drawer surface before an open/drag gesture. The
     * expanded height is laid out once, offset so the top edge stays anchored to
     * the collapsed tray; every following frame only changes translationY.
     */
    private void prepareDrawerExpandedLayout(float progress) {
        ensureDrawerSheetHeight();
        drawerHistory.setVisibility(VISIBLE);
        drawerComposerSlot.setVisibility(VISIBLE);
        setDrawerBackdropPaused(true);
        setDrawerLayerEnabled(true);
        applyDrawerProgress(progress);
    }

    /** Drive the whole drawer transition from one 0..1 value without per-frame layout. */
    private void applyDrawerProgress(float progress) {
        float p = Math.max(0f, Math.min(1f, progress));
        int expandedH = drawerExpandedHeight();
        int collapsedH = drawerCollapsedHeight;
        float ty = (expandedH - collapsedH) * (1f - p);
        drawerSheet.setTranslationY(ty);
        if (drawerScrim != null) {
            if (p > 0.001f) {
                if (drawerScrim.getVisibility() != VISIBLE) drawerScrim.setVisibility(VISIBLE);
                drawerScrim.setAlpha(p);
            } else {
                drawerScrim.setAlpha(0f);
                if (drawerScrim.getVisibility() != GONE) drawerScrim.setVisibility(GONE);
            }
        }
        if (drawerComposerSlot != null) {
            float composerAlpha = 1f - Math.min(1f, p * 1.35f);
            drawerComposerSlot.setAlpha(composerAlpha);
        }
    }

    private void settleDrawerExpanded() {
        cancelDrawerAnimator();
        if (!drawerExpandedLayout) ensureDrawerSheetHeight();
        drawerSheet.setVisibility(VISIBLE);
        drawerHistory.setVisibility(VISIBLE);
        drawerComposerSlot.setVisibility(INVISIBLE);
        drawerComposerSlot.setAlpha(0f);
        applyDrawerProgress(1f);
        drawerScrim.setVisibility(VISIBLE);
        drawerScrim.setAlpha(1f);
        setDrawerLayerEnabled(false);
    }

    private void settleDrawerCollapsed() {
        cancelDrawerAnimator();
        drawerExpandedLayout = false;
        setDrawerSheetHeight(drawerCollapsedHeight);
        drawerSheet.setTranslationY(0f);
        drawerHistory.setVisibility(GONE);
        drawerComposerSlot.setVisibility(VISIBLE);
        drawerComposerSlot.setAlpha(1f);
        drawerScrim.setAlpha(0f);
        drawerScrim.setVisibility(GONE);
        setDrawerLayerEnabled(false);
        setDrawerBackdropPaused(false);
    }

    private void prepareDrawerHistoryForReveal() {
        if (drawerHistoryLoading) return;
        if (drawerHistoryDirty || drawerHistoryItems.isEmpty()) {
            reloadDrawerHistory(engine.snapshot());
        }
    }

    private void cancelDrawerAnimator() {
        if (drawerAnimator != null) {
            ValueAnimator animator = drawerAnimator;
            drawerAnimator = null;
            animator.cancel();
        }
        drawerAnimating = false;
    }

    private void animateDrawerProgress(float from, float to, final boolean expanding) {
        cancelDrawerAnimator();
        setDrawerBackdropPaused(true);
        setDrawerLayerEnabled(true);
        drawerAnimating = true;
        drawerAnimator = ValueAnimator.ofFloat(from, to);
        drawerAnimator.setDuration(DrawerMotion.durationFor(expanding, Math.abs(to - from)));
        drawerAnimator.setInterpolator(DrawerMotion.easeOut());
        drawerAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                applyDrawerProgress((Float) animation.getAnimatedValue());
            }
        });
        drawerAnimator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (drawerAnimator != animation) return;
                drawerAnimator = null;
                drawerAnimating = false;
                if (cancelled) return;
                if (expanding) {
                    settleDrawerExpanded();
                } else {
                    settleDrawerCollapsed();
                    hideKeyboard();
                }
            }
        });
        drawerAnimator.start();
    }

    private void setDrawerExpanded(final boolean expand, boolean animate) {
        if (!chatUiShown) {
            drawerExpanded = false;
            return;
        }
        boolean wasExpanded = drawerExpanded;
        drawerExpanded = expand;
        if (expand && (!wasExpanded || drawerHistoryDirty)) {
            prepareDrawerHistoryForReveal();
        }
        if (!expand && !drawerExpandedLayout) {
            settleDrawerCollapsed();
            return;
        }
        cancelDrawerAnimator();
        if (expand && !drawerExpandedLayout) {
            prepareDrawerExpandedLayout(0f);
        }
        float from = drawerProgress();
        float to = expand ? 1f : 0f;
        if (!animate || Math.abs(from - to) < 0.001f) {
            if (expand) settleDrawerExpanded();
            else {
                settleDrawerCollapsed();
                hideKeyboard();
            }
            return;
        }
        animateDrawerProgress(from, to, expand);
    }

    private void expandDrawer() {
        if (!drawerExpanded) setDrawerExpanded(true, true);
    }

    private void collapseDrawer(boolean animate) {
        if (!drawerExpanded && drawerAnimator == null) return;
        hideKeyboard();
        setDrawerExpanded(false, animate);
    }

    /**
     * Collapsed composer tray. An upward swipe anywhere on the tray drags the
     * history drawer open (and never focuses the input/IME); a plain tap still
     * reaches the EditText or buttons inside.
     */
    private final class DrawerComposerSlot extends FrameLayout {
        private final int touchSlop;
        private float downRawX;
        private float downRawY;
        private float startProgress;
        private boolean active;
        private boolean dragging;

        DrawerComposerSlot(Context context) {
            super(context);
            touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        }

        private void begin(MotionEvent event) {
            downRawX = event.getRawX();
            downRawY = event.getRawY();
            startProgress = drawerProgress();
            dragging = false;
            active = chatUiShown && !drawerExpanded && drawerSheet.getVisibility() == VISIBLE;
        }

        private boolean canStartDrag(MotionEvent event) {
            if (!active || dragging) return dragging;
            float dy = event.getRawY() - downRawY;
            float dx = event.getRawX() - downRawX;
            return dy < -touchSlop && Math.abs(dy) > Math.abs(dx);
        }

        private void startDrag(MotionEvent event) {
            dragging = true;
            cancelDrawerAnimator();
            hideKeyboard();
            prepareDrawerHistoryForReveal();
            if (!drawerExpandedLayout) prepareDrawerExpandedLayout(0f);
            applyDrawerProgress(startProgress - (event.getRawY() - downRawY) / drawerSlideSpan());
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    begin(event);
                    return false;
                case MotionEvent.ACTION_MOVE:
                    if (canStartDrag(event)) {
                        startDrag(event);
                        return true;
                    }
                    return false;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    active = false;
                    dragging = false;
                    return false;
                default:
                    return false;
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (!active) begin(event);
                    return active;
                case MotionEvent.ACTION_MOVE:
                    if (!active) return false;
                    if (!dragging && canStartDrag(event)) startDrag(event);
                    else if (dragging) applyDrawerProgress(startProgress - (event.getRawY() - downRawY) / drawerSlideSpan());
                    return active;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    if (!active) return false;
                    boolean wasDragging = dragging;
                    active = false;
                    dragging = false;
                    if (!wasDragging) return false;
                    float dy = event.getRawY() - downRawY;
                    boolean expand;
                    if (dy < -dp(24)) expand = true;
                    else if (dy > dp(24)) expand = false;
                    else expand = drawerProgress() > 0.5f;
                    if (expand) hideKeyboard();
                    setDrawerExpanded(expand, true);
                    return true;
                }
                default:
                    return false;
            }
        }
    }

    /**
     * Expanded drawer body: scrolls history records normally. Downward swipes
     * never close here because they conflict with reading the list; the top grip
     * tap/chevron/scrim collapse the drawer instead.
     */
    private final class DrawerHistoryPanel extends LinearLayout {
        DrawerHistoryPanel(Context context) {
            super(context);
        }
    }

    private void installDrawerGripTouch(View handle) {
        handle.setOnTouchListener(new OnTouchListener() {
            float downRawY;
            float startProgress;
            boolean moved;
            boolean active;

            @Override
            public boolean onTouch(View view, MotionEvent event) {
                if (!chatUiShown) return false;
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawY = event.getRawY();
                        startProgress = drawerProgress();
                        moved = false;
                        active = true;
                        cancelDrawerAnimator();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (!active) return true;
                        float dy = event.getRawY() - downRawY;
                        if (Math.abs(dy) > dp(4)) moved = true;
                        if (moved) {
                            if (dy < 0f) {
                                prepareDrawerHistoryForReveal();
                                if (!drawerExpandedLayout) prepareDrawerExpandedLayout(0f);
                            }
                            if (drawerExpandedLayout) applyDrawerProgress(startProgress - dy / drawerSlideSpan());
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL: {
                        if (!active) return true;
                        active = false;
                        float dy2 = event.getRawY() - downRawY;
                        boolean expand;
                        if (!moved) {
                            expand = !drawerExpanded;
                        } else if (dy2 < -dp(24)) {
                            expand = true;
                        } else if (dy2 > dp(24)) {
                            expand = false;
                        } else {
                            expand = drawerProgress() > 0.5f;
                        }
                        if (!expand) hideKeyboard();
                        setDrawerExpanded(expand, true);
                        return true;
                    }
                    default:
                        return false;
                }
            }
        });
        handle.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                setDrawerExpanded(!drawerExpanded, true);
            }
        });
    }

    private void startNewChat() {
        if (engine.isBusy()) {
            Toast.makeText(context, "AI 正在回复，等它说完", Toast.LENGTH_SHORT).show();
            return;
        }
        hideKeyboard();
        composer.setText("");
        if (drawerExpanded) setDrawerExpanded(false, false);
        sidebarAutoSelectSuppressed = true;
        engine.newChat();
        stick = true;
        scheduleRender();
    }

    private void confirmDeleteChat(final AgentModels.Chat chat) {
        if (chat == null) return;
        String title = chat.title == null || chat.title.trim().isEmpty() ? "新对话" : chat.title;
        new android.app.AlertDialog.Builder(context)
            .setTitle("删除对话")
            .setMessage("删除「" + title + "」？")
            .setNegativeButton("取消", null)
            .setPositiveButton("删除", new android.content.DialogInterface.OnClickListener() {
                @Override
                public void onClick(android.content.DialogInterface dialog, int which) {
                    if (engine.isBusy()) {
                        Toast.makeText(context, "AI 正在回复，等它说完", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    engine.deleteChat(chat.id);
                    if (drawerExpanded) reloadDrawerHistory(engine.snapshot());
                }
            }).show();
    }

    private void confirmClearHistory() {
        if (engine.isBusy()) {
            Toast.makeText(context, "AI 正在回复，等它说完", Toast.LENGTH_SHORT).show();
            return;
        }
        new android.app.AlertDialog.Builder(context)
            .setTitle("清空聊天记录")
            .setMessage("清空后无法恢复，确定继续？")
            .setNegativeButton("取消", null)
            .setPositiveButton("清空", new android.content.DialogInterface.OnClickListener() {
                @Override
                public void onClick(android.content.DialogInterface dialog, int which) {
                    engine.clearChats();
                    if (drawerExpanded) reloadDrawerHistory(engine.snapshot());
                }
            }).show();
    }

    private String lastUserPreview(AgentModels.Chat chat) {
        if (chat == null) return "";
        if (chat.steps != null) {
            for (int i = chat.steps.size() - 1; i >= 0; i -= 1) {
                AgentModels.Step step = chat.steps.get(i);
                if (step != null && "user".equals(step.kind)) {
                    String text = step.thinking != null && !step.thinking.isEmpty() ? step.thinking : step.detail;
                    if (text != null && !text.trim().isEmpty()) return AgentModels.collapseWs(text);
                }
            }
        }
        return chat.title == null ? "" : chat.title;
    }

    private int userTurnCount(AgentModels.Chat chat) {
        if (chat == null || chat.steps == null) return 0;
        int count = 0;
        for (AgentModels.Step step : chat.steps) {
            if (step != null && "user".equals(step.kind)) count += 1;
        }
        return count;
    }

    private void reloadDrawerHistory(AgentModels.Snapshot snap) {
        drawerHistoryDirty = false;
        drawerHistoryActiveId = snap == null || snap.chatId == null ? "" : snap.chatId;
        final int generation = ++drawerHistoryGeneration;
        drawerHistoryLoading = true;
        drawerHistoryLoadQueued = false;
        final AgentEngine currentEngine = engine;
        try {
            drawerPool.execute(new Runnable() {
                @Override
                public void run() {
                    List<AgentModels.Chat> page = new ArrayList<>();
                    int total = 0;
                    try {
                        page = currentEngine.listChatsPage(0, HISTORY_PAGE_SIZE);
                        total = currentEngine.chatCount();
                    } catch (Throwable ignored) {
                    }
                    final List<HistoryRow> rows = new ArrayList<>();
                    for (int i = 0; i < page.size(); i += 1) {
                        AgentModels.Chat chat = page.get(i);
                        if (chat != null) rows.add(buildHistoryRow(chat));
                    }
                    final int used = page.size();
                    final boolean hasMore = used >= HISTORY_PAGE_SIZE && used < total;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (destroyed || generation != drawerHistoryGeneration) return;
                            drawerHistoryLoading = false;
                            drawerHistoryItems.clear();
                            drawerHistoryItems.addAll(rows);
                            drawerHistoryNextOffset = used;
                            drawerHistoryHasMore = hasMore;
                            if (drawerHistoryAdapter != null) drawerHistoryAdapter.notifyDataSetChanged();
                            if (!drawerHistoryItems.isEmpty()) drawerHistoryRecycler.scrollToPosition(0);
                        }
                    });
                }
            });
        } catch (Throwable ignored) {
            drawerHistoryLoading = false;
        }
    }

    private void scheduleDrawerHistoryPage() {
        if (drawerHistoryLoading || drawerHistoryLoadQueued || !drawerHistoryHasMore) return;
        drawerHistoryLoadQueued = true;
        final int generation = drawerHistoryGeneration;
        final int offset = drawerHistoryNextOffset;
        final AgentEngine currentEngine = engine;
        try {
            drawerPool.execute(new Runnable() {
                @Override
                public void run() {
                    List<AgentModels.Chat> page = new ArrayList<>();
                    int total = 0;
                    try {
                        page = currentEngine.listChatsPage(offset, HISTORY_PAGE_SIZE);
                        total = currentEngine.chatCount();
                    } catch (Throwable ignored) {
                    }
                    final List<HistoryRow> rows = new ArrayList<>();
                    for (int i = 0; i < page.size(); i += 1) {
                        AgentModels.Chat chat = page.get(i);
                        if (chat != null) rows.add(buildHistoryRow(chat));
                    }
                    final int used = page.size();
                    final boolean hasMore = used >= HISTORY_PAGE_SIZE && offset + used < total;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            drawerHistoryLoadQueued = false;
                            if (destroyed || generation != drawerHistoryGeneration) return;
                            int before = drawerHistoryItems.size();
                            drawerHistoryItems.addAll(rows);
                            drawerHistoryNextOffset = offset + used;
                            drawerHistoryHasMore = hasMore;
                            if (drawerHistoryAdapter != null && used > 0) {
                                drawerHistoryAdapter.notifyItemRangeInserted(before, used);
                            }
                        }
                    });
                }
            });
        } catch (Throwable ignored) {
            drawerHistoryLoadQueued = false;
        }
    }

    private void updateDrawerHistoryActive(AgentModels.Snapshot snap) {
        String next = snap == null || snap.chatId == null ? "" : snap.chatId;
        if (next.equals(drawerHistoryActiveId)) return;
        String prev = drawerHistoryActiveId;
        drawerHistoryActiveId = next;
        for (int i = 0; i < drawerHistoryItems.size(); i += 1) {
            String id = drawerHistoryItems.get(i).chat.id;
            if ((prev != null && !prev.isEmpty() && prev.equals(id)) || next.equals(id)) {
                drawerHistoryAdapter.notifyItemChanged(i);
            }
        }
    }

    private HistoryRow buildHistoryRow(AgentModels.Chat chat) {
        String title = chat.title == null || chat.title.trim().isEmpty() ? "新对话" : chat.title;
        String time = chatTime(chat.updatedAt);
        String turns = userTurnCount(chat) + " 轮对话";
        String meta = time == null || time.isEmpty() ? turns : time + " · " + turns;
        return new HistoryRow(chat, title, lastUserPreview(chat), meta,
            String.format(Locale.US, "¥%.4f", chat.costCny));
    }

    private static final class HistoryRow {
        final AgentModels.Chat chat;
        final String title;
        final String preview;
        final String meta;
        final String price;

        HistoryRow(AgentModels.Chat chat, String title, String preview, String meta, String price) {
            this.chat = chat;
            this.title = title;
            this.preview = preview;
            this.meta = meta;
            this.price = price;
        }
    }

    private final class DrawerHistoryAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private static final int TYPE_EMPTY = 0;
        private static final int TYPE_ROW = 1;

        @Override
        public int getItemCount() {
            return drawerHistoryItems.isEmpty() ? 1 : drawerHistoryItems.size();
        }

        @Override
        public int getItemViewType(int position) {
            return drawerHistoryItems.isEmpty() ? TYPE_EMPTY : TYPE_ROW;
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            if (viewType == TYPE_EMPTY) {
                TextView empty = new TextView(context);
                empty.setText("还没有对话记录");
                empty.setTextColor(NativeTheme.secondary(context));
                empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(0, dp(42), 0, dp(42));
                empty.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
                return new RecyclerView.ViewHolder(empty) {
                };
            }
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(14), dp(11), dp(14), dp(11));
            RecyclerView.LayoutParams rowLp = new RecyclerView.LayoutParams(-1, -2);
            rowLp.bottomMargin = dp(2);
            row.setLayoutParams(rowLp);

            // Three lines, full width: title, subtitle, then time + price.
            TextView name = new TextView(context);
            name.setTextColor(NativeTheme.foreground(context));
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            name.setTypeface(NativeTheme.titleTypeface());
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(name, new LinearLayout.LayoutParams(-1, -2));

            TextView sub = new TextView(context);
            sub.setTextColor(NativeTheme.secondary(context));
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            sub.setTypeface(NativeTheme.bodyTypeface());
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-1, -2);
            subLp.topMargin = dp(4);
            row.addView(sub, subLp);

            LinearLayout metaRow = new LinearLayout(context);
            metaRow.setOrientation(LinearLayout.HORIZONTAL);
            metaRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView meta = new TextView(context);
            meta.setTextColor(NativeTheme.tertiary(context));
            meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            meta.setTypeface(NativeTheme.bodyTypeface());
            meta.setSingleLine(true);
            meta.setEllipsize(TextUtils.TruncateAt.END);
            metaRow.addView(meta, new LinearLayout.LayoutParams(0, -2, 1f));

            TextView costTag = new TextView(context);
            costTag.setTextColor(accentText());
            costTag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            costTag.setTypeface(NativeTheme.titleTypeface());
            costTag.setGravity(Gravity.CENTER);
            costTag.setBackground(NativeTheme.rounded(accentSoft(), dp(6)));
            costTag.setPadding(dp(6), dp(2), dp(6), dp(2));
            costTag.setSingleLine(true);
            LinearLayout.LayoutParams costLp = new LinearLayout.LayoutParams(-2, -2);
            costLp.leftMargin = dp(8);
            metaRow.addView(costTag, costLp);
            LinearLayout.LayoutParams metaRowLp = new LinearLayout.LayoutParams(-1, -2);
            metaRowLp.topMargin = dp(6);
            row.addView(metaRow, metaRowLp);
            return new HistoryHolder(row, name, sub, meta, costTag);
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            if (!(holder instanceof HistoryHolder)) return;
            if (position < 0 || position >= drawerHistoryItems.size()) return;
            HistoryRow item = drawerHistoryItems.get(position);
            boolean active = item.chat != null && item.chat.id != null && item.chat.id.equals(drawerHistoryActiveId);
            ((HistoryHolder) holder).bind(item, active);
        }
    }

    private final class HistoryHolder extends RecyclerView.ViewHolder {
        final LinearLayout row;
        final TextView name;
        final TextView sub;
        final TextView meta;
        final TextView costTag;
        AgentModels.Chat boundChat;

        HistoryHolder(LinearLayout row, TextView name, TextView sub, TextView meta, TextView costTag) {
            super(row);
            this.row = row;
            this.name = name;
            this.sub = sub;
            this.meta = meta;
            this.costTag = costTag;
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View view) {
                    AgentModels.Chat chat = boundChat;
                    if (chat == null) return;
                    if (engine.isBusy()) {
                        Toast.makeText(context, "AI 正在回复，等它说完", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    hideKeyboard();
                    setDrawerExpanded(false, false);
                    engine.selectChat(chat.id);
                    stick = true;
                    scheduleRender();
                }
            });
            row.setOnLongClickListener(new OnLongClickListener() {
                @Override
                public boolean onLongClick(View view) {
                    AgentModels.Chat chat = boundChat;
                    if (chat != null) confirmDeleteChat(chat);
                    return true;
                }
            });
        }

        void bind(HistoryRow item, boolean active) {
            boundChat = item.chat;
            row.setBackground(NativeTheme.rounded(active ? accentSoft() : 0, dp(13)));
            name.setText(item.title);
            sub.setText(item.preview);
            meta.setText(item.meta);
            costTag.setText(item.price);
        }
    }

    private void applyState(boolean empty) {
        if (empty) {
            emptyScroll.setVisibility(VISIBLE);
            column.setVisibility(GONE);
            cancelDrawerAnimator();
            drawerExpanded = false;
            drawerExpandedLayout = false;
            drawerSheet.setVisibility(GONE);
            drawerSheet.setTranslationY(0f);
            drawerScrim.setVisibility(GONE);
            drawerScrim.setAlpha(0f);
            drawerHistory.setVisibility(GONE);
            drawerComposerSlot.setVisibility(VISIBLE);
            drawerComposerSlot.setAlpha(1f);
            setDrawerBackdropPaused(false);
            setDrawerLayerEnabled(false);
            topBlur.setSource(emptyScroll);
            attachComposer(emptyComposerSlot, true);
            updateEmptyKeyHint();
            emptyUiShown = true;
            chatUiShown = false;
        } else {
            emptyScroll.setVisibility(GONE);
            column.setVisibility(VISIBLE);
            drawerSheet.setVisibility(VISIBLE);
            topBlur.setSource(threadScroll);
            attachComposer(drawerComposerSlot, false);
            if (!chatUiShown) {
                if (drawerExpanded) {
                    settleDrawerExpanded();
                } else {
                    settleDrawerCollapsed();
                }
            } else if (!drawerAnimating) {
                if (drawerExpanded) settleDrawerExpanded();
                else settleDrawerCollapsed();
            }
            emptyUiShown = false;
            chatUiShown = true;
        }
    }

    private View buildHeader(int topInset) {
        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackground(NativeTheme.glassHeader(context));
        bar.setPadding(0, topInset, 0, 0);
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), 0, dp(6), 0);
        bar.addView(row, new LinearLayout.LayoutParams(-1, dp(52)));

        this.usageView = new TextView(context);
        usageView.setTextColor(NativeTheme.secondary(context));
        usageView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        usageView.setTypeface(NativeTheme.bodyTypeface());
        usageView.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        usageView.setSingleLine(true);
        usageView.setEllipsize(TextUtils.TruncateAt.END);
        usageView.setPadding(0, 0, dp(4), 0);
        usageView.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                AgentModels.Snapshot snap = engine.snapshot();
                long in = snap.tokensIn;
                long out = snap.tokensOut;
                long cached = snap.tokensCached;
                String detail = "输入 " + in + "（缓存命中 " + cached + " / 未命中 " + Math.max(0, in - cached)
                    + "）\n输出 " + out + " · 合计 " + (in + out) + " tokens\n用时 "
                    + AgentModels.usageDuration(snap.modelMs)
                    + "（模型调用累计）\n按 DeepSeek V4.1 Flash 官网价（峰/闲）估算 ¥"
                    + String.format(Locale.US, "%.4f", snap.costCny) + "，未扣法定节假日。";
                Toast.makeText(context, detail, Toast.LENGTH_LONG).show();
            }
        });
        row.addView(usageView, new LinearLayout.LayoutParams(0, -2, 1f));

        ImageButton history = iconButton(R.drawable.ic_nav_history, "历史记录", new OnClickListener() {
            @Override
            public void onClick(View view) {
                Haptics.tap(view);
                openHistory();
            }
        });
        row.addView(history, new LinearLayout.LayoutParams(dp(38), dp(38)));

        ImageButton newChat = iconButton(android.R.drawable.ic_input_add, "新对话", new OnClickListener() {
            @Override
            public void onClick(View view) {
                Haptics.tap(view);
                if (engine.isBusy()) {
                    Toast.makeText(context, "AI 正在回复，等它说完", Toast.LENGTH_SHORT).show();
                    return;
                }
                engine.newChat();
                stick = true;
                closeHistory();
            }
        });
        row.addView(newChat, new LinearLayout.LayoutParams(dp(38), dp(38)));

        ImageButton settings = iconButton(R.drawable.ic_nav_settings, "AI 设置", new OnClickListener() {
            @Override
            public void onClick(View view) {
                Haptics.tap(view);
                showSettings();
            }
        });
        row.addView(settings, new LinearLayout.LayoutParams(dp(38), dp(38)));
        return bar;
    }

    private ImageButton iconButton(int resId, String description, OnClickListener listener) {
        ImageButton button = new ImageButton(context);
        button.setImageResource(resId);
        button.setColorFilter(NativeTheme.foreground(context));
        button.setBackgroundColor(0);
        button.setPadding(dp(9), dp(9), dp(9), dp(9));
        button.setScaleType(ImageView.ScaleType.FIT_CENTER);
        button.setContentDescription(description);
        button.setOnClickListener(listener);
        return button;
    }

    private FrameLayout buildSettingsOverlay() {
        // Model provider configuration lives in ProviderSettingsActivity; keep a hidden
        // placeholder so legacy overlay visibility checks remain harmless.
        FrameLayout placeholder = new FrameLayout(context);
        placeholder.setVisibility(GONE);
        return placeholder;
    }

    private TextView fieldLabel(String text) {
        TextView label = new TextView(context);
        label.setText(text);
        label.setTextColor(NativeTheme.secondary(context));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        label.setTypeface(NativeTheme.bodyTypeface());
        label.setPadding(0, dp(8), 0, dp(4));
        return label;
    }

    private TextView actionButton(String text, boolean primary) {
        TextView button = new TextView(context);
        button.setText(text);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        button.setTypeface(NativeTheme.titleTypeface());
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(16), 0, dp(16), 0);
        if (primary) {
            button.setTextColor(0xFFFFFFFF);
            button.setBackground(NativeTheme.rounded(NativeTheme.TAB_PINK, dp(19)));
        } else {
            button.setTextColor(NativeTheme.foreground(context));
            button.setBackground(NativeTheme.rounded(NativeTheme.glass(context), dp(19)));
        }
        return button;
    }

    private void showSettings() {
        ProviderSettingsActivity.open(context);
    }

    private void hideSettings() {
        settingsOverlay.setVisibility(GONE);
    }

    void refreshProviderState() {
        updateEmptyKeyHint();
        scheduleRender();
    }

    // ------------------------------------------------------------- composer

    private void updateComposerButton() {
        AgentModels.Snapshot snap = dbSnapshot;
        boolean busy = snap != null && (snap.busy || "running".equals(snap.state));
        if (busy) {
            sendButton.setText("■");
            sendButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            sendButton.setBackground(NativeTheme.circle(NativeTheme.isDark(context) ? 0xFF3A3A3C : 0xFFD1D1D6));
            sendButton.setTextColor(NativeTheme.isDark(context) ? 0xFFFFFFFF : 0xFF1C1C1E);
            sendButton.setContentDescription("停止");
            sendButton.setEnabled(true);
            sendButton.setAlpha(1f);
        } else {
            sendButton.setText("↑");
            sendButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f);
            sendButton.setBackground(NativeTheme.circle(NativeTheme.TAB_PINK));
            sendButton.setTextColor(0xFFFFFFFF);
            sendButton.setContentDescription("发送");
            boolean ready = composer.getText().toString().trim().length() > 0;
            sendButton.setEnabled(ready);
            sendButton.setAlpha(ready ? 1f : 0.42f);
        }
    }

    private void sendCurrent() {
        String text = composer.getText().toString().trim();
        if (text.isEmpty() || engine.isBusy()) return;
        if (!ProviderStore.hasUsableConfig(context)) {
            showSettings();
            Toast.makeText(context, "先配置模型服务", Toast.LENGTH_SHORT).show();
            return;
        }
        composer.setText("");
        stick = true;
        engine.send(text);
        scheduleDbPoll(0L);
    }

    // -------------------------------------------------------------- history

    private void ensureHistoryPage() {
        if (historyPage != null) return;
        FrameLayout page = new FrameLayout(context);
        page.setBackgroundColor(NativeTheme.background(context));
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        page.addView(body, new FrameLayout.LayoutParams(-1, -1));

        ScrollView scroll = new ScrollView(context);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        body.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(14), dp(16), dp(24));
        scroll.addView(content, new FrameLayout.LayoutParams(-1, -2));

        LinearLayout headRow = new LinearLayout(context);
        headRow.setOrientation(LinearLayout.HORIZONTAL);
        headRow.setGravity(Gravity.CENTER_VERTICAL);
        content.addView(headRow, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout headCopy = new LinearLayout(context);
        headCopy.setOrientation(LinearLayout.VERTICAL);
        headRow.addView(headCopy, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView title = new TextView(context);
        title.setText("历史记录");
        title.setTextColor(NativeTheme.foreground(context));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        title.setTypeface(NativeTheme.titleTypeface());
        headCopy.addView(title);
        TextView subtitle = new TextView(context);
        subtitle.setText("已保存的对话按更新时间排列，点开即可继续聊；也可以删除单个对话或清空全部记录。");
        subtitle.setTextColor(NativeTheme.secondary(context));
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        subtitle.setLineSpacing(dp(2), 1.25f);
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(-1, -2);
        subtitleParams.topMargin = dp(4);
        headCopy.addView(subtitle, subtitleParams);

        LinearLayout actions = new LinearLayout(context);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(-2, -2);
        actionsParams.leftMargin = dp(8);
        headRow.addView(actions, actionsParams);

        TextView refresh = smallPill("刷新");
        refresh.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                if (historyOpen) renderHistory(engine.snapshot());
            }
        });
        actions.addView(refresh, new LinearLayout.LayoutParams(-2, dp(32)));

        TextView newChat = smallPill("新对话");
        LinearLayout.LayoutParams newChatParams = new LinearLayout.LayoutParams(-2, dp(32));
        newChatParams.leftMargin = dp(6);
        newChat.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                if (engine.isBusy()) {
                    Toast.makeText(context, "AI 正在回复，等它说完", Toast.LENGTH_SHORT).show();
                    return;
                }
                sidebarAutoSelectSuppressed = true;
                engine.newChat();
                stick = true;
                closeHistory();
            }
        });
        actions.addView(newChat, newChatParams);

        this.historyClearButton = smallPill("清空");
        LinearLayout.LayoutParams clearParams = new LinearLayout.LayoutParams(-2, dp(32));
        clearParams.leftMargin = dp(6);
        historyClearButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                if (engine.isBusy()) {
                    Toast.makeText(context, "AI 正在回复，等它说完", Toast.LENGTH_SHORT).show();
                    return;
                }
                long now = System.currentTimeMillis();
                if (clearConfirmArmed.equals("armed") && now - clearArmedAt < 3200) {
                    clearConfirmArmed = "";
                    engine.clearChats();
                    stick = true;
                    if (historyOpen) renderHistory(engine.snapshot());
                } else {
                    clearConfirmArmed = "armed";
                    clearArmedAt = now;
                    historyClearButton.setText("确认清空");
                    historyClearButton.setTextColor(COLOR_ERR);
                }
            }
        });
        actions.addView(historyClearButton, clearParams);

        this.historySummary = new TextView(context);
        historySummary.setTextColor(NativeTheme.secondary(context));
        historySummary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        historySummary.setLineSpacing(dp(2), 1.2f);
        LinearLayout.LayoutParams summaryParams = new LinearLayout.LayoutParams(-1, -2);
        summaryParams.topMargin = dp(12);
        summaryParams.bottomMargin = dp(6);
        content.addView(historySummary, summaryParams);

        this.historyList = new LinearLayout(context);
        historyList.setOrientation(LinearLayout.VERTICAL);
        content.addView(historyList, new LinearLayout.LayoutParams(-1, -2));

        this.historyPage = page;
        addView(historyPage, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) historyPage.getLayoutParams();
        params.topMargin = headerHeight;
        historyPage.setLayoutParams(params);
        historyPage.setVisibility(GONE);
    }

    private long clearArmedAt = 0;

    private TextView smallPill(String text) {
        TextView pill = new TextView(context);
        pill.setText(text);
        pill.setTextColor(NativeTheme.foreground(context));
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        pill.setTypeface(NativeTheme.bodyTypeface());
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(10), 0, dp(10), 0);
        pill.setBackground(NativeTheme.rounded(NativeTheme.glass(context), dp(16)));
        return pill;
    }

    private void openHistory() {
        ensureHistoryPage();
        historyOpen = true;
        historyPage.setVisibility(VISIBLE);
        historyPage.bringToFront();
        clearConfirmArmed = "";
        deleteConfirmId = "";
        renderHistory(engine.snapshot());
    }

    private void closeHistory() {
        historyOpen = false;
        if (historyPage != null) historyPage.setVisibility(GONE);
        stick = true;
    }

    private String chatTime(long tsSec) {
        if (tsSec <= 0) return "";
        Calendar date = Calendar.getInstance();
        date.setTimeInMillis(tsSec * 1000L);
        Calendar now = Calendar.getInstance();
        boolean sameDay = date.get(Calendar.YEAR) == now.get(Calendar.YEAR)
            && date.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR);
        if (sameDay) {
            return String.format(Locale.US, "%02d:%02d", date.get(Calendar.HOUR_OF_DAY), date.get(Calendar.MINUTE));
        }
        return (date.get(Calendar.MONTH) + 1) + "/" + date.get(Calendar.DAY_OF_MONTH);
    }

    private void renderHistory(AgentModels.Snapshot snap) {
        if (historyList == null) return;
        historySnapshotChat = null;
        List<AgentModels.Chat> chats = engine.listChats();
        historyList.removeAllViews();
        boolean busy = snap.busy;
        if (clearConfirmArmed.isEmpty()) {
            historyClearButton.setText("清空");
            historyClearButton.setTextColor(NativeTheme.foreground(context));
            historyClearButton.setEnabled(!busy && !chats.isEmpty());
            historyClearButton.setAlpha(!busy && !chats.isEmpty() ? 1f : 0.45f);
        } else {
            historyClearButton.setText("确认清空");
            historyClearButton.setTextColor(COLOR_ERR);
            historyClearButton.setEnabled(!busy);
        }
        if (chats.isEmpty()) {
            historySummary.setText("");
            TextView empty = new TextView(context);
            empty.setText("还没有对话记录");
            empty.setTextColor(NativeTheme.secondary(context));
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(48), 0, dp(48));
            historyList.addView(empty, new LinearLayout.LayoutParams(-1, -2));
            return;
        }
        long totalTokens = 0;
        long totalCost = 0;
        long totalElapsed = 0;
        for (AgentModels.Chat chat : chats) {
            totalTokens += chat.tokensIn + chat.tokensOut;
            totalCost += Math.round(chat.costCny * 10000);
            long span = Math.max(0, chat.updatedAt - chat.createdAt) * 1000L;
            totalElapsed += chat.modelMs > 0 ? chat.modelMs : span;
        }
        historySummary.setText(chats.size() + " 个对话 · 用时 " + AgentModels.usageDuration(totalElapsed)
            + " · " + AgentModels.formatCount(totalTokens) + " tok · ¥"
            + String.format(Locale.US, "%.4f", totalCost / 10000.0));

        for (int i = 0; i < chats.size(); i += 1) {
            final AgentModels.Chat chat = chats.get(i);
            boolean active = chat.id != null && chat.id.equals(snap.chatId);
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(4), dp(2), dp(4), dp(2));

            LinearLayout body = new LinearLayout(context);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(dp(12), dp(10), dp(12), dp(10));
            GradientDrawable bg = NativeTheme.rounded(active
                ? (NativeTheme.isDark(context) ? 0x33FB7299 : 0x1FFB7299)
                : NativeTheme.isDark(context) ? 0x0AFFFFFF : 0x05000000, dp(14));
            body.setBackground(bg);
            body.setClickable(true);
            body.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View view) {
                    if (busy) {
                        Toast.makeText(context, "AI 正在回复，等它说完", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (deleteConfirmId.equals(chat.id)) return;
                    engine.selectChat(chat.id);
                    stick = true;
                    closeHistory();
                }
            });
            LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(0, -2, 1f);
            bodyParams.topMargin = dp(5);
            bodyParams.bottomMargin = dp(5);
            row.addView(body, bodyParams);

            TextView title = new TextView(context);
            title.setText(chat.title == null || chat.title.trim().isEmpty() ? "新对话" : chat.title);
            title.setTextColor(NativeTheme.foreground(context));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
            title.setTypeface(NativeTheme.titleTypeface());
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            body.addView(title);

            TextView meta = new TextView(context);
            meta.setText(AgentEngine.messageCount(chat) + " 条 · " + chatTime(chat.updatedAt));
            meta.setTextColor(NativeTheme.secondary(context));
            meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            meta.setTypeface(NativeTheme.bodyTypeface());
            LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(-1, -2);
            metaParams.topMargin = dp(3);
            body.addView(meta, metaParams);

            long elapsed = chat.modelMs > 0 ? chat.modelMs : Math.max(0, chat.updatedAt - chat.createdAt) * 1000L;
            TextView usage = new TextView(context);
            usage.setText(AgentModels.usageDuration(elapsed) + " · "
                + AgentModels.formatCount(chat.tokensIn + chat.tokensOut) + " tok · ¥"
                + String.format(Locale.US, "%.4f", chat.costCny));
            usage.setTextColor(NativeTheme.tertiary(context));
            usage.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            usage.setTypeface(NativeTheme.bodyTypeface());
            LinearLayout.LayoutParams usageParams = new LinearLayout.LayoutParams(-1, -2);
            usageParams.topMargin = dp(3);
            body.addView(usage, usageParams);

            final boolean confirmingDelete = chat.id != null && chat.id.equals(deleteConfirmId);
            TextView delete = new TextView(context);
            delete.setText(confirmingDelete ? "确认" : "删除");
            delete.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            delete.setTypeface(NativeTheme.bodyTypeface());
            delete.setGravity(Gravity.CENTER);
            delete.setTextColor(confirmingDelete ? 0xFFFFFFFF : (busy ? NativeTheme.tertiary(context) : COLOR_ERR));
            delete.setBackground(NativeTheme.rounded(confirmingDelete ? COLOR_ERR : NativeTheme.glass(context), dp(15)));
            delete.setPadding(dp(10), 0, dp(10), 0);
            delete.setEnabled(!busy);
            delete.setAlpha(busy ? 0.5f : 1f);
            delete.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View view) {
                    if (busy) return;
                    if (chat.id != null && chat.id.equals(deleteConfirmId)) {
                        deleteConfirmId = "";
                        engine.deleteChat(chat.id);
                        if (historyOpen) renderHistory(engine.snapshot());
                        return;
                    }
                    deleteConfirmId = chat.id == null ? "" : chat.id;
                    renderHistory(engine.snapshot());
                    if (deleteConfirmReset != null) main.removeCallbacks(deleteConfirmReset);
                    deleteConfirmReset = new Runnable() {
                        @Override
                        public void run() {
                            if (deleteConfirmId.equals(chat.id)) {
                                deleteConfirmId = "";
                                if (historyOpen) renderHistory(engine.snapshot());
                            }
                        }
                    };
                    main.postDelayed(deleteConfirmReset, 3000L);
                }
            });
            LinearLayout.LayoutParams deleteParams = new LinearLayout.LayoutParams(-2, dp(34));
            deleteParams.leftMargin = dp(8);
            row.addView(delete, deleteParams);
            historyList.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    // ------------------------------------------------------------- rendering

    private void scheduleRender() {
        if (destroyed) return;
        if (!computeUiActive()) return;
        if (renderScheduled) return;
        renderScheduled = true;
        main.post(new Runnable() {
            @Override
            public void run() {
                renderScheduled = false;
                if (!destroyed) renderNow();
            }
        });
    }

    private boolean computeUiActive() {
        return !destroyed && hostActive && getVisibility() == VISIBLE && isShown()
            && getWindowVisibility() == VISIBLE;
    }

    void setHostActive(boolean active) {
        if (hostActive == active) return;
        hostActive = active;
        if (active) {
            scheduleRender();
            scheduleDbPoll(0L);
        } else {
            main.removeCallbacks(dbPollRunnable);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        scheduleDbPoll(0L);
    }

    @Override
    protected void onDetachedFromWindow() {
        main.removeCallbacks(dbPollRunnable);
        super.onDetachedFromWindow();
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        if (isVisible) {
            scheduleRender();
            scheduleDbPoll(0L);
        } else {
            main.removeCallbacks(dbPollRunnable);
        }
    }

    @Override
    public void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) {
            scheduleRender();
            scheduleDbPoll(0L);
        } else {
            main.removeCallbacks(dbPollRunnable);
        }
    }

    private void scheduleDbPoll(long delayMs) {
        if (destroyed || !computeUiActive()) return;
        main.removeCallbacks(dbPollRunnable);
        if (delayMs <= 0L) main.post(dbPollRunnable);
        else main.postDelayed(dbPollRunnable, delayMs);
    }

    private void runDbPoll() {
        if (destroyed || !computeUiActive() || dbPollInFlight) return;
        final AgentStore store = engine.storeRef();
        if (store == null) return;
        dbPollInFlight = true;
        final String knownChat = dbChatId;
        final long since = dbRevision;
        try {
            dbPollPool.execute(new Runnable() {
                @Override
                public void run() {
                    JSONObject result = null;
                    try {
                        result = store.pollCurrentChat(knownChat, since);
                    } catch (Throwable ignored) {
                    }
                    final JSONObject res = result;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            dbPollInFlight = false;
                            if (destroyed || !computeUiActive()) return;
                            applyDbPoll(res);
                        }
                    });
                }
            });
        } catch (Throwable ignored) {
            dbPollInFlight = false;
        }
    }

    private void applyDbPoll(JSONObject res) {
        if (res == null) {
            scheduleDbPoll(600L);
            return;
        }
        String current = res.optString("current", "");
        String chatId = res.optString("chat_id", "");
        boolean changed = false;
        if (current.isEmpty() || chatId.isEmpty()) {
            if (!dbChatId.isEmpty() || dbRevision != 0L || !dbOrder.isEmpty() || !dbSteps.isEmpty() || !dbPollHasResult) {
                dbChatId = "";
                dbRevision = 0L;
                dbOrder.clear();
                dbSteps.clear();
                dbMetaSig = "";
                dbSnapshot = new AgentModels.Snapshot();
                changed = true;
            }
            dbPollHasResult = true;
            if (changed) scheduleRender();
            scheduleDbPoll(300L);
            return;
        }
        boolean serverReset = res.optBoolean("reset", false);
        if (!chatId.equals(dbChatId)) {
            dbChatId = chatId;
            dbRevision = 0L;
            dbOrder.clear();
            dbSteps.clear();
            dbMetaSig = "";
            serverReset = true;
            changed = true;
        }
        if (serverReset) {
            dbOrder.clear();
            dbSteps.clear();
        }
        JSONArray deleted = res.optJSONArray("deleted");
        if (deleted != null) {
            for (int i = 0; i < deleted.length(); i += 1) {
                String id = deleted.optString(i, "");
                if (!id.isEmpty() && dbSteps.remove(id) != null) changed = true;
            }
        }
        JSONArray upserts = res.optJSONArray("upserts");
        if (upserts != null) {
            for (int i = 0; i < upserts.length(); i += 1) {
                JSONObject obj = upserts.optJSONObject(i);
                if (obj == null) continue;
                try {
                    AgentModels.Step step = AgentModels.Step.fromJson(obj);
                    if (step != null && step.id != null && !step.id.isEmpty()) {
                        dbSteps.put(step.id, step);
                        changed = true;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        JSONArray orderArr = res.optJSONArray("order");
        if (orderArr != null) {
            List<String> nextOrder = new ArrayList<>(orderArr.length());
            for (int i = 0; i < orderArr.length(); i += 1) {
                String id = orderArr.optString(i, "");
                if (id != null && !id.isEmpty()) nextOrder.add(id);
            }
            if (!nextOrder.equals(dbOrder)) {
                dbOrder.clear();
                dbOrder.addAll(nextOrder);
                changed = true;
            }
        }
        JSONObject meta = res.optJSONObject("meta");
        String metaSig = meta == null ? "" : meta.toString();
        if (!metaSig.equals(dbMetaSig)) {
            dbMetaSig = metaSig;
            changed = true;
        }
        long rev = res.optLong("revision", 0L);
        if (rev != dbRevision) dbRevision = rev;

        AgentModels.Snapshot snap = new AgentModels.Snapshot();
        snap.chatId = chatId;
        if (meta != null) {
            snap.title = meta.optString("title", "");
            snap.model = meta.optString("model", "");
            snap.note = meta.optString("note", "");
            snap.state = meta.optString("state", "idle");
            snap.busy = meta.optInt("busy", 0) != 0;
            snap.tokensIn = meta.optLong("tokens_in", 0L);
            snap.tokensOut = meta.optLong("tokens_out", 0L);
            snap.tokensCached = meta.optLong("tokens_cached", 0L);
            snap.costCny = meta.optDouble("cost_cny", 0.0);
            snap.modelMs = meta.optLong("model_ms", 0L);
        }
        for (int i = 0; i < dbOrder.size(); i += 1) {
            AgentModels.Step step = dbSteps.get(dbOrder.get(i));
            if (step != null) snap.steps.add(step);
        }
        dbSnapshot = snap;
        dbPollHasResult = true;
        if (changed) scheduleRender();
        long delay = snap.busy || "running".equals(snap.state) || changed ? 110L : 250L;
        scheduleDbPoll(delay);
    }

    private void renderNow() {
        if (!computeUiActive()) return;
        AgentModels.Snapshot snap = dbSnapshot != null ? dbSnapshot : new AgentModels.Snapshot();
        if (!renderedChatId.equals(snap.chatId)) {
            renderedChatId = snap.chatId;
            rows.clear();
            expanded.clear();
            autoOpened.clear();
            latestReplyAnchor = "";
            latestUserAnchor = "";
            welcomeView = null;
            waitingView = null;
            threadStack.removeAllViews();
            stick = true;
        }
        if (!snap.chatId.isEmpty()) {
            sidebarAutoSelectSuppressed = false;
        }
        updateHeader(snap);
        updateComposerButton();
        prefetchVideoCards(snap.steps);
        renderSteps(snap);
        if (drawerExpanded) {
            if (drawerHistoryDirty) reloadDrawerHistory(snap);
            else updateDrawerHistoryActive(snap);
        }
        if (historyOpen) renderHistory(snap);
    }

    private boolean isSidebarChatId(String chatId) {
        return chatId != null && chatId.startsWith("sidebar-");
    }

    /**
     * Desktop AgentDev keeps following a sidebar history entry while the chat
     * page sits on a fresh unsaved conversation: the newly generated sidebar
     * entry is selected automatically and then streams its additions live.
     */
    private void maybeAutoSelectSidebarChat(String chatId) {
        if (destroyed || !isSidebarChatId(chatId)) return;
        if (!computeUiActive()) return;
        if (sidebarAutoSelectSuppressed) return;
        if (engine.isBusy() || historyOpen) return;
        if (composer != null && composer.getText().length() > 0) return;
        AgentModels.Snapshot snap = engine.snapshot();
        if (snap == null || engine.storeRef().get(snap.chatId) != null) return;
        if (engine.storeRef().get(chatId) == null) return;
        engine.selectChat(chatId);
        stick = true;
        scheduleRender();
    }

    private void updateHeader(AgentModels.Snapshot snap) {
        long total = snap.tokensIn + snap.tokensOut;
        if (total > 0 || snap.modelMs > 0) {
            usageView.setText("成本 ¥" + String.format(Locale.US, "%.4f", snap.costCny)
                + " · " + AgentModels.formatCount(total) + " tok · "
                + AgentModels.usageDuration(snap.modelMs));
        } else {
            usageView.setText("成本 ¥0.0000");
        }
    }

    private void renderSteps(AgentModels.Snapshot snap) {
        List<AgentModels.Step> steps = snap.steps;
        if (steps.isEmpty()) {
            removeAllRowViews();
            applyState(true);
            return;
        }
        applyState(false);
        boolean sidebarTrace = isSidebarTrace(steps);
        List<RenderItem> items = sidebarTrace ? buildSidebarRenderItems(steps) : buildRenderItems(steps);
        if (!sidebarTrace) {
            String latestUser = "";
            String latestAnchor = "";
            for (RenderItem item : items) {
                if ("user".equals(item.kind)) {
                    latestUser = item.anchor;
                    latestAnchor = "";
                }
                if ("reply".equals(item.kind) && (latestUser.isEmpty() || latestUser.equals(item.anchor))) {
                    latestAnchor = item.anchor;
                }
            }
            if (!latestUser.equals(latestUserAnchor)) {
                latestUserAnchor = latestUser;
                Iterator<String> expandedIterator = expanded.iterator();
                while (expandedIterator.hasNext()) {
                    String key = expandedIterator.next();
                    if (key != null && (key.startsWith("r:") || key.startsWith("t:"))) expandedIterator.remove();
                }
                latestReplyAnchor = "";
            }
            if (!latestAnchor.isEmpty() && !latestAnchor.equals(latestReplyAnchor)) {
                expanded.add("r:" + latestAnchor);
                latestReplyAnchor = latestAnchor;
            }
        } else {
            // Desktop sidebar transcript: "Agent 初稿" / "Agent 定稿" and the latest
            // assistant reply open by default. Process groups always start folded.
            String latestReply = "";
            for (RenderItem item : items) {
                if ("reply".equals(item.kind)) latestReply = item.anchor;
            }
            for (RenderItem item : items) {
                if ("reply".equals(item.kind) && item.step != null) {
                    String title = item.step.title == null ? "" : item.step.title;
                    boolean generated = "Agent 初稿".equals(title) || "Agent 定稿".equals(title);
                    if (generated || item.anchor.equals(latestReply)) {
                        if (autoOpened.add("r:" + item.anchor)) expanded.add("r:" + item.anchor);
                    }
                }
            }
        }
        boolean orderOk = true;
        int expected = 0;
        Set<String> alive = new HashSet<>();
        for (int i = 0; i < items.size(); i += 1) {
            RenderItem item = items.get(i);
            alive.add(item.key);
            boolean replyOpen = ("reply".equals(item.kind) || "prompt".equals(item.kind)) && expanded.contains("r:" + item.anchor);
            boolean traceOpen = "trace".equals(item.kind) && expanded.contains("t:" + item.anchor);
            String signature = itemSignature(item, replyOpen, traceOpen);
            RowHolder holder = rows.get(item.key);
            if (holder == null || !signature.equals(holder.signature)) {
                View built = buildRenderItem(item, replyOpen, traceOpen);
                if (holder != null && holder.view.getParent() == threadStack) {
                    int index = threadStack.indexOfChild(holder.view);
                    threadStack.removeViewAt(index);
                    threadStack.addView(built, Math.min(index, threadStack.getChildCount()));
                } else {
                    threadStack.addView(built);
                }
                holder = new RowHolder();
                holder.view = built;
                holder.signature = signature;
                rows.put(item.key, holder);
            }
            if (expected < threadStack.getChildCount() && threadStack.getChildAt(expected) == holder.view) {
                expected += 1;
            } else {
                orderOk = false;
            }
        }
        // Remove rows that no longer exist in the transcript.
        Iterator<Map.Entry<String, RowHolder>> iterator = rows.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, RowHolder> entry = iterator.next();
            if (!alive.contains(entry.getKey())) {
                View view = entry.getValue().view;
                if (view.getParent() == threadStack) threadStack.removeView(view);
                iterator.remove();
            }
        }
        if (!orderOk) {
            reorderRows(items);
        }
        // Waiting footer while busy and no live streaming block is running.
        boolean hasLive = false;
        for (AgentModels.Step step : steps) {
            if (step != null && "running".equals(step.state)
                && ("thinking".equals(step.kind) || "assistant".equals(step.kind) || "tool_result".equals(step.kind))) {
                hasLive = true;
                break;
            }
        }
        if (snap.busy && !hasLive) {
            if (waitingView == null) {
                waitingView = buildWaitingFooter(snap.note);
                LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(-1, -2);
                wp.topMargin = dp(8);
                threadStack.addView(waitingView, wp);
            } else {
                waitingView.setText(waitingText(snap.note));
            }
        } else if (waitingView != null) {
            if (waitingView.getParent() == threadStack) threadStack.removeView(waitingView);
            waitingView = null;
        }
        if (stick) {
            threadScroll.post(new Runnable() {
                @Override
                public void run() {
                    if (!destroyed) threadScroll.scrollTo(0, Math.max(0, threadStack.getHeight() - threadScroll.getHeight()));
                }
            });
        }
    }

    private List<RenderItem> buildRenderItems(List<AgentModels.Step> steps) {
        List<RenderItem> items = new ArrayList<>();
        String anchor = "";
        List<AgentModels.Step> turn = new ArrayList<>();
        int index = 0;
        for (AgentModels.Step step : steps) {
            index += 1;
            if (step == null) continue;
            String kind = step.kind == null ? "" : step.kind;
            if ("user".equals(kind)) {
                flushTurn(items, anchor, turn);
                anchor = step.id == null ? "u" + index : step.id;
                RenderItem item = new RenderItem();
                item.key = "user:" + anchor;
                item.kind = "user";
                item.anchor = anchor;
                item.step = step;
                items.add(item);
            } else if ("error".equals(kind)) {
                flushTurn(items, anchor, turn);
                anchor = "";
                String errorId = step.id == null ? String.valueOf(items.size()) : step.id;
                RenderItem item = new RenderItem();
                item.key = "error:" + errorId;
                item.kind = "error";
                item.anchor = "err:" + errorId;
                item.step = step;
                items.add(item);
            } else {
                if (anchor.isEmpty()) {
                    anchor = "start:" + (step.id == null ? String.valueOf(index) : step.id);
                }
                turn.add(step);
            }
        }
        flushTurn(items, anchor, turn);
        return items;
    }

    private boolean isSidebarTrace(List<AgentModels.Step> steps) {
        if (steps == null) return false;
        for (AgentModels.Step step : steps) {
            if (step != null && step.id != null && step.id.startsWith("side-")) return true;
        }
        return false;
    }

    /**
     * Desktop AgentTrace transcript layout: prompt / user / assistant rows are
     * standalone blocks and consecutive thinking / tool rows fold into one
     * "思考与工具调用" process group.
     */
    private List<RenderItem> buildSidebarRenderItems(List<AgentModels.Step> steps) {
        List<RenderItem> items = new ArrayList<>();
        List<AgentModels.Step> pending = new ArrayList<>();
        int index = 0;
        for (AgentModels.Step step : steps) {
            index += 1;
            if (step == null) continue;
            String kind = step.kind == null ? "" : step.kind;
            String stepId = step.id == null || step.id.isEmpty() ? "step-" + index : step.id;
            if ("user".equals(kind)) {
                flushSidebarProcess(items, pending);
                RenderItem item = new RenderItem();
                item.kind = "user";
                item.key = "user:" + stepId;
                item.anchor = stepId;
                item.step = step;
                item.sidebar = true;
                items.add(item);
            } else if ("error".equals(kind)) {
                flushSidebarProcess(items, pending);
                RenderItem item = new RenderItem();
                item.kind = "error";
                item.key = "error:" + stepId;
                item.anchor = "err:" + stepId;
                item.step = step;
                item.sidebar = true;
                items.add(item);
            } else if ("assistant".equals(kind)) {
                flushSidebarProcess(items, pending);
                RenderItem item = new RenderItem();
                item.kind = "reply";
                item.key = "reply:" + stepId;
                item.anchor = stepId;
                item.step = step;
                item.steps.add(step);
                item.sidebar = true;
                item.turnMs = step.ms;
                item.turnCost = step.costCny;
                items.add(item);
            } else if ("prompt".equals(kind)) {
                flushSidebarProcess(items, pending);
                RenderItem item = new RenderItem();
                item.kind = "prompt";
                item.key = "prompt:" + stepId;
                item.anchor = stepId;
                item.step = step;
                item.sidebar = true;
                items.add(item);
            } else {
                pending.add(step);
            }
        }
        flushSidebarProcess(items, pending);
        return items;
    }

    private void flushSidebarProcess(List<RenderItem> items, List<AgentModels.Step> pending) {
        if (pending.isEmpty()) return;
        String firstId = pending.get(0).id == null || pending.get(0).id.isEmpty()
            ? "process-" + items.size() : pending.get(0).id;
        RenderItem trace = new RenderItem();
        trace.kind = "trace";
        trace.key = "trace:" + firstId + ":" + items.size();
        trace.anchor = firstId + ":" + items.size();
        trace.sidebar = true;
        for (AgentModels.Step step : pending) {
            if (step == null) continue;
            trace.steps.add(step);
            trace.turnCost += step.costCny;
            trace.turnMs += step.ms;
            if ("running".equals(step.state)) trace.running = true;
        }
        pending.clear();
        if (!trace.steps.isEmpty()) items.add(trace);
    }

    private void flushTurn(List<RenderItem> items, String anchor, List<AgentModels.Step> turn) {
        if (turn.isEmpty()) return;
        int finalIndex = -1;
        for (int i = turn.size() - 1; i >= 0; i -= 1) {
            AgentModels.Step step = turn.get(i);
            if (step != null && "assistant".equals(step.kind)) {
                finalIndex = i;
                break;
            }
        }
        double turnCost = 0;
        long turnMs = 0;
        for (AgentModels.Step step : turn) {
            if (step == null) continue;
            turnCost += step.costCny;
            turnMs += step.ms;
        }
        String keyAnchor = anchor == null || anchor.isEmpty() ? "start" : anchor;
        List<AgentModels.Step> traceSteps = new ArrayList<>();
        for (int i = 0; i < turn.size(); i += 1) {
            if (i == finalIndex) continue;
            if (turn.get(i) != null) traceSteps.add(turn.get(i));
        }
        if (!traceSteps.isEmpty()) {
            RenderItem trace = new RenderItem();
            trace.kind = "trace";
            trace.anchor = keyAnchor;
            trace.key = "trace:" + keyAnchor;
            trace.steps.addAll(traceSteps);
            trace.turnCost = turnCost;
            trace.turnMs = turnMs;
            for (AgentModels.Step step : traceSteps) {
                if (step != null && "running".equals(step.state)) {
                    trace.running = true;
                    break;
                }
            }
            items.add(trace);
        }
        if (finalIndex >= 0 && turn.get(finalIndex) != null) {
            RenderItem reply = new RenderItem();
            reply.kind = "reply";
            reply.anchor = keyAnchor;
            reply.key = "reply:" + keyAnchor;
            reply.step = turn.get(finalIndex);
            reply.steps.add(turn.get(finalIndex));
            reply.turnCost = turnCost;
            reply.turnMs = turnMs;
            items.add(reply);
        }
        turn.clear();
    }

    private View buildRenderItem(RenderItem item, boolean replyOpen, boolean traceOpen) {
        if ("user".equals(item.kind)) return buildUserRow(item.step);
        if ("error".equals(item.kind)) return buildErrorRow(item.step);
        if ("trace".equals(item.kind)) return buildTraceBlock(item, traceOpen);
        if ("prompt".equals(item.kind)) return buildPromptRow(item.step, replyOpen);
        return buildReplyBox(item, replyOpen);
    }

    private void removeAllRowViews() {
        if (waitingView != null && waitingView.getParent() == threadStack) threadStack.removeView(waitingView);
        for (RowHolder holder : rows.values()) {
            if (holder.view != null && holder.view.getParent() == threadStack) threadStack.removeView(holder.view);
        }
        rows.clear();
    }

    private void reorderRows(List<RenderItem> items) {
        if (waitingView != null && waitingView.getParent() == threadStack) threadStack.removeView(waitingView);
        for (RowHolder holder : rows.values()) {
            if (holder.view != null && holder.view.getParent() == threadStack) threadStack.removeView(holder.view);
        }
        for (RenderItem item : items) {
            RowHolder holder = rows.get(item.key);
            if (holder != null && holder.view.getParent() == null) {
                threadStack.addView(holder.view);
            }
        }
        if (waitingView != null) threadStack.addView(waitingView, new LinearLayout.LayoutParams(-1, -2));
    }

    private String itemSignature(RenderItem item, boolean replyOpen, boolean traceOpen) {
        StringBuilder out = new StringBuilder();
        out.append(item.key).append('|').append(item.kind);
        if ("user".equals(item.kind) || "error".equals(item.kind)) {
            if ("error".equals(item.kind)) out.append('|').append(expanded.contains(item.step.id));
            out.append('|').append(stepSignature(item.step, false));
        } else if ("prompt".equals(item.kind)) {
            out.append('|').append(replyOpen).append('|').append(stepSignature(item.step, false));
        } else if ("trace".equals(item.kind)) {
            out.append('|').append(traceOpen);
            for (int i = 0; i < item.steps.size(); i += 1) {
                AgentModels.Step step = item.steps.get(i);
                if (step != null) {
                    out.append('|').append(expanded.contains(traceStepFoldKey(step, i))).append(':')
                        .append(stepSignature(step, false));
                }
            }
        } else {
            out.append('|').append(replyOpen).append('|').append(item.turnMs)
                .append('|').append(Math.round(item.turnCost * 10000.0d));
            for (AgentModels.Step step : item.steps) {
                if (step != null) out.append('|').append(stepSignature(step, false));
            }
        }
        return out.toString();
    }

    private String stepSignature(AgentModels.Step step, boolean open) {
        return step.id + "|" + open + "|" + step.kind + "|" + step.state + "|" + step.detail + "|"
            + (step.thinking == null ? 0 : step.thinking.length()) + "|"
            + (step.output == null ? 0 : step.output.length()) + "|"
            + (step.arguments == null ? 0 : step.arguments.length()) + "|"
            + (step.images == null ? 0 : step.images.size()) + "|" + step.ms + "|" + step.tokens
            + "|" + cardVersion;
    }

    private String waitingText(String note) {
        return LiveAction.status(null, note);
    }

    private TextView buildWaitingFooter(String note) {
        TextView footer = new TextView(context);
        footer.setText(waitingText(note));
        footer.setTextColor(NativeTheme.secondary(context));
        footer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        footer.setTypeface(NativeTheme.bodyTypeface());
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setPadding(dp(12), dp(10), dp(12), dp(10));
        footer.setBackground(cardDrawable(
            NativeTheme.isDark(context) ? 0x14FFFFFF : 0x0A000000,
            dp(12), NativeTheme.hairline(context), dp(0.8f)));
        return footer;
    }

    private View buildWelcome() {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(8), dp(42), dp(8), dp(16));

        TextView title = new TextView(context);
        title.setText("和 AI 说点什么");
        title.setTextColor(NativeTheme.foreground(context));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        title.setTypeface(NativeTheme.titleTypeface());
        title.setGravity(Gravity.CENTER);
        box.addView(title, new LinearLayout.LayoutParams(-1, -2));

        TextView desc = new TextView(context);
        String providerLabel = ProviderStore.providerName(context);
        desc.setText((providerLabel.isEmpty() ? "未配置模型服务" : providerLabel) + " · " + displayModel()
            + "\n搜视频、读字幕 / 弹幕 / 评论、抽帧看画面、整理收藏夹、生成画报。");
        desc.setTextColor(NativeTheme.secondary(context));
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        desc.setTypeface(NativeTheme.bodyTypeface());
        desc.setGravity(Gravity.CENTER);
        desc.setLineSpacing(dp(3), 1.35f);
        LinearLayout.LayoutParams descParams = new LinearLayout.LayoutParams(-1, -2);
        descParams.topMargin = dp(10);
        box.addView(desc, descParams);

        boolean hasKey = ProviderStore.hasUsableConfig(context);
        if (!hasKey) {
            TextView warn = new TextView(context);
            warn.setText("还没有配置模型服务");
            warn.setTextColor(COLOR_WARN);
            warn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            warn.setTypeface(NativeTheme.bodyTypeface());
            warn.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams warnParams = new LinearLayout.LayoutParams(-1, -2);
            warnParams.topMargin = dp(22);
            box.addView(warn, warnParams);
        }

        TextView setup = actionButton(hasKey ? "模型提供商设置" : "配置模型服务", true);
        setup.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                Haptics.tap(view);
                showSettings();
            }
        });
        LinearLayout.LayoutParams setupParams = new LinearLayout.LayoutParams(-2, dp(40));
        setupParams.topMargin = dp(16);
        box.addView(setup, setupParams);

        LinearLayout chips = new LinearLayout(context);
        chips.setOrientation(LinearLayout.VERTICAL);
        chips.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams chipsParams = new LinearLayout.LayoutParams(-1, -2);
        chipsParams.topMargin = dp(22);
        box.addView(chips, chipsParams);
        TextView hint = new TextView(context);
        hint.setText("试试这些问题");
        hint.setTextColor(NativeTheme.tertiary(context));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        hint.setGravity(Gravity.CENTER);
        chips.addView(hint, new LinearLayout.LayoutParams(-1, -2));
        int[] picks = {0, 1, 2, 4};
        for (int i = 0; i < picks.length; i += 1) {
            final int index = picks[i];
            TextView chip = new TextView(context);
            chip.setText(QUICK_LABELS[index] + "  ·  " + QUICK_PROMPTS[index]);
            chip.setTextColor(NativeTheme.foreground(context));
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            chip.setTypeface(NativeTheme.bodyTypeface());
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setPadding(dp(14), dp(9), dp(14), dp(9));
            chip.setBackground(NativeTheme.rounded(NativeTheme.glass(context), dp(14)));
            LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(-1, -2);
            chipParams.topMargin = dp(8);
            chip.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View view) {
                    if (engine.isBusy()) return;
                    composer.setText(QUICK_PROMPTS[index]);
                    composer.setSelection(composer.getText().length());
                    composer.requestFocus();
                }
            });
            chips.addView(chip, chipParams);
        }
        return box;
    }

    private String displayModel() {
        return ProviderStore.shortModel(context);
    }

    // ---------------------------------------------------------- row builders

    private View buildUserRow(AgentModels.Step step) {
        LinearLayout wrapper = new LinearLayout(context);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setGravity(Gravity.START);
        wrapper.setPadding(0, 0, 0, 0);
        int maxWidth = (int) (context.getResources().getDisplayMetrics().widthPixels * 0.90f);
        if (step.images != null && !step.images.isEmpty()) {
            for (AgentModels.ImageRef ref : step.images) {
                View preview = buildUserImageBlock(ref, maxWidth);
                if (preview == null) continue;
                LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(-2, -2);
                previewParams.gravity = Gravity.START;
                previewParams.bottomMargin = dp(6);
                wrapper.addView(preview, previewParams);
            }
        }
        TextView bubble = new TextView(context);
        String text = step.thinking != null && !step.thinking.isEmpty() ? step.thinking : step.detail;
        bubble.setText(text == null ? "" : text);
        bubble.setTextColor(NativeTheme.foreground(context));
        bubble.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        bubble.setTypeface(NativeTheme.bodyTypeface());
        bubble.setLineSpacing(dp(2), 1.3f);
        bubble.setPadding(dp(13), dp(10), dp(13), dp(10));
        GradientDrawable bubbleBg = NativeTheme.rounded(
            NativeTheme.isDark(context) ? 0x1FFFFFFF : 0xFFF1F2F5, dp(14));
        bubbleBg.setStroke(Math.max(1, dp(0.5f)), NativeTheme.hairline(context));
        bubble.setBackground(bubbleBg);
        bubble.setTextIsSelectable(true);
        bubble.setMaxWidth(maxWidth);
        wrapper.addView(bubble, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams wrapperParams = new LinearLayout.LayoutParams(-1, -2);
        wrapperParams.topMargin = dp(14);
        wrapperParams.bottomMargin = dp(8);
        wrapper.setLayoutParams(wrapperParams);
        return wrapper;
    }

    /** Compactly render an attached user image (AR circled frame) above the message bubble. */
    private View buildUserImageBlock(final AgentModels.ImageRef ref, int maxWidth) {
        if (ref == null) return null;
        final Bitmap bitmap = loadBitmap(ref);
        if (bitmap == null) return null;
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        ImageView image = new ImageView(context);
        image.setImageBitmap(bitmap);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        GradientDrawable bg = NativeTheme.rounded(
            NativeTheme.isDark(context) ? 0xFF24262D : 0xFFEDE8DF, dp(12));
        bg.setStroke(Math.max(1, dp(1.2f)),
            NativeTheme.isDark(context) ? 0x99FB7299 : 0x88FB7299);
        image.setBackground(bg);
        image.setClipToOutline(true);
        String label = ref.label == null ? "" : ref.label.trim();
        image.setContentDescription(label.isEmpty() ? "圈选画面" : label);
        image.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                showLightbox(bitmap);
            }
        });
        int maxPreviewW = Math.min(maxWidth, dp(240));
        int maxPreviewH = dp(180);
        int bw = Math.max(1, bitmap.getWidth());
        int bh = Math.max(1, bitmap.getHeight());
        float scale = Math.min(Math.min(maxPreviewW / (float) bw, maxPreviewH / (float) bh), 1f);
        int width = Math.max(dp(64), Math.min(maxPreviewW, Math.round(bw * scale)));
        int height = Math.max(dp(44), Math.min(maxPreviewH, Math.round(bh * scale)));
        box.addView(image, new LinearLayout.LayoutParams(width, height));
        if (!label.isEmpty()) {
            TextView caption = new TextView(context);
            caption.setText(label);
            caption.setTextColor(NativeTheme.tertiary(context));
            caption.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            caption.setTypeface(NativeTheme.bodyTypeface());
            caption.setPadding(dp(2), dp(4), 0, 0);
            box.addView(caption, new LinearLayout.LayoutParams(-2, -2));
        }
        return box;
    }

    private ImageView chevronIcon(boolean open) {
        ImageView view = new ImageView(context);
        view.setImageResource(R.drawable.ic_chevron_down);
        view.setColorFilter(NativeTheme.tertiary(context));
        view.setRotation(open ? 180f : 0f);
        view.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }

    private static int alphaColor(int color, float alpha) {
        int a = Math.round(255f * Math.max(0f, Math.min(1f, alpha)));
        return (color & 0x00FFFFFF) | (a << 24);
    }

    private void applyTextLineHeight(TextView view, float sp, float multiplier) {
        if (view == null) return;
        float sizePx = sp * context.getResources().getDisplayMetrics().scaledDensity;
        Paint.FontMetrics fm = view.getPaint().getFontMetrics();
        float natural = fm.descent - fm.ascent;
        float target = sizePx * multiplier;
        view.setLineSpacing(Math.max(0f, target - natural), 1.0f);
    }

    /** Sidebar prompt stage row (初稿提示词 / 定稿提示词 / 追加提示词), mirroring desktop PromptStepRow. */
    private LinearLayout buildPromptRow(final AgentModels.Step step, boolean open) {
        final String stepId = step.id == null ? "" : step.id;
        final String foldKey = "r:" + stepId;
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        int fill = NativeTheme.isDark(context) ? 0xFF17191F : 0xFFF9FAFC;
        box.setBackground(cardDrawable(fill, dp(12), NativeTheme.hairline(context), dp(0.8f)));
        box.setClipToOutline(true);

        String text = step.thinking != null && !step.thinking.isEmpty()
            ? step.thinking : (step.detail == null ? "" : step.detail);
        String trimmed = text == null ? "" : text.trim();
        String title = step.title == null || step.title.trim().isEmpty() ? "输入提示词" : step.title.trim();
        String meta = step.meta == null ? "" : step.meta.trim();
        if (meta.isEmpty()) meta = trimmed.length() + " 字符";

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(12), dp(10), dp(10), dp(10));
        header.setClickable(true);
        header.setContentDescription(title);
        header.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                Haptics.tap(view);
                stick = false;
                if (expanded.contains(foldKey)) expanded.remove(foldKey);
                else expanded.add(foldKey);
                scheduleRender();
            }
        });

        DotView dot = new DotView(context, 3.5f);
        dot.setDotColor(accentText());
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(14), dp(20));
        header.addView(dot, dotParams);

        TextView titleView = new TextView(context);
        titleView.setText(title);
        titleView.setTextColor(NativeTheme.foreground(context));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        titleView.setTypeface(NativeTheme.titleTypeface());
        titleView.setSingleLine(true);
        header.addView(titleView, new LinearLayout.LayoutParams(-2, -2));

        int success = NativeTheme.isDark(context) ? 0xFF6AD3A2 : 0xFF2C8B62;
        TextView badge = new TextView(context);
        badge.setText("已输入");
        badge.setTextColor(success);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        badge.setTypeface(NativeTheme.titleTypeface());
        badge.setSingleLine(true);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(NativeTheme.rounded(alphaColor(success, 0.13f), dp(999)));
        badge.setPadding(dp(7), dp(2), dp(7), dp(2));
        LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(-2, -2);
        badgeParams.leftMargin = dp(6);
        header.addView(badge, badgeParams);

        if (!open) {
            TextView preview = new TextView(context);
            String previewText = step.detail != null && !step.detail.trim().isEmpty()
                ? step.detail : AgentModels.clip(trimmed, 180);
            preview.setText(previewText == null ? "" : previewText.replaceAll("\\s+", " ").trim());
            preview.setTextColor(NativeTheme.tertiary(context));
            preview.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            preview.setTypeface(NativeTheme.bodyTypeface());
            preview.setSingleLine(true);
            preview.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(0, -2, 1f);
            previewParams.leftMargin = dp(8);
            header.addView(preview, previewParams);
        } else {
            header.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1f));
        }

        TextView metaView = new TextView(context);
        metaView.setText(meta);
        metaView.setTextColor(NativeTheme.tertiary(context));
        metaView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        metaView.setTypeface(NativeTheme.bodyTypeface());
        metaView.setSingleLine(true);
        LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(-2, -2);
        metaParams.leftMargin = dp(6);
        header.addView(metaView, metaParams);

        ImageView arrow = chevronIcon(open);
        LinearLayout.LayoutParams arrowParams = new LinearLayout.LayoutParams(dp(14), dp(14));
        arrowParams.leftMargin = dp(4);
        header.addView(arrow, arrowParams);
        box.addView(header, new LinearLayout.LayoutParams(-1, -2));

        if (open) {
            View divider = new View(context);
            divider.setBackgroundColor(NativeTheme.hairline(context));
            box.addView(divider, new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.5f))));
            TextView body = new TextView(context);
            body.setText(trimmed.isEmpty() ? "（空提示词）" : trimmed);
            body.setTextColor(NativeTheme.secondary(context));
            body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            body.setTypeface(NativeTheme.bodyTypeface());
            applyTextLineHeight(body, 12.5f, 1.75f);
            body.setPadding(dp(13), dp(10), dp(13), dp(13));
            body.setTextIsSelectable(true);
            box.addView(body, new LinearLayout.LayoutParams(-1, -2));
        }
        LinearLayout.LayoutParams boxParams = new LinearLayout.LayoutParams(-1, -2);
        boxParams.bottomMargin = dp(8);
        box.setLayoutParams(boxParams);
        return box;
    }

    private LinearLayout buildTraceBlock(final RenderItem item, boolean open) {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        int fill = NativeTheme.isDark(context) ? 0xFF17191F : 0xFFF9FAFC;
        box.setBackground(cardDrawable(fill, dp(12), NativeTheme.hairline(context), dp(0.8f)));
        box.setClipToOutline(true);

        boolean running = false;
        long totalMs = 0;
        for (AgentModels.Step step : item.steps) {
            if (step == null) continue;
            if ("running".equals(step.state)) running = true;
            if (step.ms > 0) totalMs += step.ms;
        }
        final String foldKey = "t:" + item.anchor;

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(12), dp(10), dp(10), dp(10));
        header.setClickable(true);
        header.setContentDescription("思考与工具调用");
        header.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                Haptics.tap(view);
                stick = false;
                if (expanded.contains(foldKey)) expanded.remove(foldKey);
                else expanded.add(foldKey);
                scheduleRender();
            }
        });

        ImageView spark = new ImageView(context);
        spark.setImageResource(R.drawable.ic_nav_ai);
        spark.setColorFilter(accentText());
        LinearLayout.LayoutParams sparkParams = new LinearLayout.LayoutParams(dp(16), dp(16));
        sparkParams.rightMargin = dp(8);
        header.addView(spark, sparkParams);

        TextView title = new TextView(context);
        title.setText("思考与工具调用");
        title.setTextColor(NativeTheme.isDark(context) ? 0xFFE8EAEE : 0xFF2A2D33);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        title.setTypeface(NativeTheme.titleTypeface());
        title.setSingleLine(true);
        header.addView(title, new LinearLayout.LayoutParams(-2, -2));

        StringBuilder metaText = new StringBuilder();
        metaText.append(item.steps.size()).append(" 项");
        if (totalMs > 0) metaText.append(" · ").append(AgentModels.formatMs(totalMs));
        TextView meta = new TextView(context);
        meta.setText(metaText.toString());
        meta.setTextColor(NativeTheme.secondary(context));
        meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        meta.setTypeface(NativeTheme.bodyTypeface());
        meta.setSingleLine(true);
        LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(-2, -2);
        metaParams.leftMargin = dp(6);
        header.addView(meta, metaParams);
        if (running) {
            TextView live = new TextView(context);
            String action = LiveAction.current(item.steps);
            live.setText(action.isEmpty() ? "进行中" : "正在" + action + "…");
            live.setTextColor(accentText());
            live.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            live.setTypeface(NativeTheme.titleTypeface());
            live.setSingleLine(true);
            LinearLayout.LayoutParams liveParams = new LinearLayout.LayoutParams(-2, -2);
            liveParams.leftMargin = dp(6);
            header.addView(live, liveParams);
        }
        header.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1f));
        ImageView arrow = chevronIcon(open);
        LinearLayout.LayoutParams arrowParams = new LinearLayout.LayoutParams(dp(14), dp(14));
        arrowParams.leftMargin = dp(4);
        header.addView(arrow, arrowParams);
        box.addView(header, new LinearLayout.LayoutParams(-1, -2));

        if (open) {
            LinearLayout body = new LinearLayout(context);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(dp(6), 0, dp(6), dp(8));
            boolean addedRow = false;
            for (int i = 0; i < item.steps.size(); i += 1) {
                AgentModels.Step trace = item.steps.get(i);
                if (trace == null) continue;
                if (addedRow) {
                    View divider = new View(context);
                    divider.setBackgroundColor(NativeTheme.hairline(context));
                    LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.5f)));
                    dividerParams.leftMargin = dp(8);
                    dividerParams.rightMargin = dp(8);
                    body.addView(divider, dividerParams);
                }
                body.addView(buildTraceStepFold(trace, i), new LinearLayout.LayoutParams(-1, -2));
                addedRow = true;
            }
            box.addView(body, new LinearLayout.LayoutParams(-1, -2));
        }
        LinearLayout.LayoutParams boxParams = new LinearLayout.LayoutParams(-1, -2);
        boxParams.bottomMargin = dp(8);
        box.setLayoutParams(boxParams);
        return box;
    }

    private LinearLayout buildReplyBox(final RenderItem item, boolean open) {
        AgentModels.Step finalReply = item.step;
        if (finalReply == null) {
            for (int i = item.steps.size() - 1; i >= 0; i -= 1) {
                AgentModels.Step step = item.steps.get(i);
                if (step != null && "assistant".equals(step.kind)) {
                    finalReply = step;
                    break;
                }
            }
        }
        String text = finalReply == null ? ""
            : (finalReply.thinking != null && !finalReply.thinking.isEmpty()
                ? finalReply.thinking : (finalReply.detail == null ? "" : finalReply.detail));
        String trimmed = text.trim();
        boolean finalRunning = finalReply != null && "running".equals(finalReply.state);
        final String foldKey = "r:" + item.anchor;

        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = cardDrawable(
            NativeTheme.card(context), dp(16),
            NativeTheme.isDark(context) ? 0x24FFFFFF : 0x24000000, dp(0.9f));
        box.setBackground(bg);
        box.setElevation(dp(2));
        box.setClipToOutline(true);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(12), dp(11), dp(10), dp(11));
        final String replyTitle = item.sidebar && finalReply != null
            && finalReply.title != null && !finalReply.title.trim().isEmpty()
            ? finalReply.title.trim() : "回复";
        header.setClickable(true);
        header.setContentDescription(replyTitle);
        header.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                Haptics.tap(view);
                toggleFold(foldKey);
            }
        });

        TextView name = new TextView(context);
        name.setText(replyTitle);
        name.setTextColor(NativeTheme.foreground(context));
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        name.setTypeface(NativeTheme.titleTypeface());
        name.setSingleLine(true);
        header.addView(name, new LinearLayout.LayoutParams(-2, -2));

        if (finalRunning) {
            TextView state = new TextView(context);
            state.setText("正在生成");
            state.setTextColor(accentText());
            state.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            state.setTypeface(NativeTheme.titleTypeface());
            state.setSingleLine(true);
            LinearLayout.LayoutParams stateParams = new LinearLayout.LayoutParams(-2, -2);
            stateParams.leftMargin = dp(6);
            header.addView(state, stateParams);
        }
        if (!trimmed.isEmpty()) {
            TextView chars = new TextView(context);
            chars.setText(trimmed.length() + " 字符");
            chars.setTextColor(NativeTheme.secondary(context));
            chars.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            chars.setTypeface(NativeTheme.bodyTypeface());
            chars.setSingleLine(true);
            LinearLayout.LayoutParams charsParams = new LinearLayout.LayoutParams(-2, -2);
            charsParams.leftMargin = dp(6);
            header.addView(chars, charsParams);
        }
        if (item.turnCost > 0d) {
            TextView costTag = new TextView(context);
            costTag.setText(String.format(Locale.US, "¥%.4f", item.turnCost));
            costTag.setTextColor(accentText());
            costTag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            costTag.setTypeface(NativeTheme.titleTypeface());
            costTag.setGravity(Gravity.CENTER);
            costTag.setBackground(NativeTheme.rounded(accentSoft(), dp(6)));
            costTag.setPadding(dp(6), dp(2), dp(6), dp(2));
            costTag.setSingleLine(true);
            LinearLayout.LayoutParams costParams = new LinearLayout.LayoutParams(-2, -2);
            costParams.leftMargin = dp(6);
            header.addView(costTag, costParams);
        }
        header.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1f));

        long timing = item.turnMs > 0 ? item.turnMs : (finalReply == null ? 0 : finalReply.ms);
        if (timing > 0) {
            TextView time = new TextView(context);
            time.setText(AgentModels.formatMs(timing));
            time.setTextColor(NativeTheme.tertiary(context));
            time.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            time.setTypeface(NativeTheme.bodyTypeface());
            time.setSingleLine(true);
            LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(-2, -2);
            timeParams.leftMargin = dp(6);
            header.addView(time, timeParams);
        }
        ImageView arrow = chevronIcon(open);
        LinearLayout.LayoutParams arrowParams = new LinearLayout.LayoutParams(dp(14), dp(14));
        arrowParams.leftMargin = dp(4);
        header.addView(arrow, arrowParams);
        box.addView(header, new LinearLayout.LayoutParams(-1, -2));

        if (open) {
            View divider = new View(context);
            divider.setBackgroundColor(NativeTheme.hairline(context));
            box.addView(divider, new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.5f))));
            LinearLayout body = new LinearLayout(context);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(dp(13), dp(10), dp(13), dp(14));
            if (finalReply == null) {
                body.addView(buildMuted("（没有内容）"));
            } else if (finalRunning && trimmed.isEmpty()) {
                body.addView(buildStreamWait("正在生成回复…"));
            } else {
                body.addView(buildRichText(trimmed.isEmpty() ? "（空回复）" : trimmed));
                if (finalRunning) body.addView(buildCursor());
            }
            box.addView(body, new LinearLayout.LayoutParams(-1, -2));
        }
        LinearLayout.LayoutParams boxParams = new LinearLayout.LayoutParams(-1, -2);
        boxParams.bottomMargin = dp(6);
        box.setLayoutParams(boxParams);
        return box;
    }

    private LinearLayout buildFoldHeader(int dotColor, String title, int badgeColor, String badgeText,
                                         String preview, String timing, boolean open, final String stepId) {
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setMinimumHeight(dp(36));
        header.setPadding(dp(2), dp(4), dp(2), dp(4));
        header.setClickable(true);
        header.setBackgroundColor(0);
        header.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                Haptics.tap(view);
                // A manual fold toggle stops tail-following so a live turn does
                // not yank the newly opened content away.
                stick = false;
                if (expanded.contains(stepId)) expanded.remove(stepId);
                else expanded.add(stepId);
                scheduleRender();
            }
        });

        DotView dot = new DotView(context, 3.5f);
        dot.setDotColor(dotColor);
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(14), dp(20));
        header.addView(dot, dotParams);

        TextView titleView = new TextView(context);
        titleView.setText(title);
        titleView.setTextColor(NativeTheme.foreground(context));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        titleView.setTypeface(NativeTheme.titleTypeface());
        titleView.setSingleLine(true);
        header.addView(titleView, new LinearLayout.LayoutParams(-2, -2));

        TextView badge = new TextView(context);
        badge.setText(badgeText);
        badge.setTextColor(badgeColor);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        badge.setTypeface(NativeTheme.bodyTypeface());
        badge.setSingleLine(true);
        LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(-2, -2);
        badgeParams.leftMargin = dp(6);
        header.addView(badge, badgeParams);

        if (!open && preview != null && !preview.isEmpty()) {
            TextView previewView = new TextView(context);
            previewView.setText(preview.replaceAll("\\s+", " ").trim());
            previewView.setTextColor(NativeTheme.tertiary(context));
            previewView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            previewView.setTypeface(NativeTheme.bodyTypeface());
            previewView.setSingleLine(true);
            previewView.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(0, -2, 1f);
            previewParams.leftMargin = dp(8);
            header.addView(previewView, previewParams);
        } else {
            header.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1f));
        }

        if (timing != null && !timing.isEmpty()) {
            TextView timingView = new TextView(context);
            timingView.setText(timing);
            timingView.setTextColor(NativeTheme.tertiary(context));
            timingView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            timingView.setTypeface(NativeTheme.bodyTypeface());
            LinearLayout.LayoutParams timingParams = new LinearLayout.LayoutParams(-2, -2);
            timingParams.leftMargin = dp(6);
            header.addView(timingView, timingParams);
        }

        TextView chevron = new TextView(context);
        chevron.setText("▾");
        chevron.setTextColor(NativeTheme.tertiary(context));
        chevron.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        chevron.setGravity(Gravity.CENTER);
        chevron.setRotation(open ? 180f : 0f);
        LinearLayout.LayoutParams chevronParams = new LinearLayout.LayoutParams(dp(20), dp(24));
        chevronParams.leftMargin = dp(4);
        header.addView(chevron, chevronParams);
        return header;
    }

    private void toggleFold(String key) {
        stick = false;
        if (expanded.contains(key)) expanded.remove(key);
        else expanded.add(key);
        scheduleRender();
    }

    private LinearLayout buildReplyGroup(final RenderItem item, boolean replyOpen, boolean traceOpen) {
        LinearLayout wrapper = new LinearLayout(context);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setPadding(0, dp(2), 0, dp(2));
        AgentModels.Step finalReply = null;
        int finalIndex = -1;
        for (int i = item.steps.size() - 1; i >= 0; i -= 1) {
            AgentModels.Step step = item.steps.get(i);
            if (step != null && "assistant".equals(step.kind)) {
                finalReply = step;
                finalIndex = i;
                break;
            }
        }
        List<AgentModels.Step> traceSteps = new ArrayList<>();
        boolean running = false;
        long totalMs = 0;
        for (int i = 0; i < item.steps.size(); i += 1) {
            AgentModels.Step step = item.steps.get(i);
            if (step == null) continue;
            if ("running".equals(step.state)) running = true;
            if (step.ms > 0) totalMs += step.ms;
            if (i != finalIndex) traceSteps.add(step);
        }
        String text = finalReply == null ? ""
            : (finalReply.thinking != null && !finalReply.thinking.isEmpty()
                ? finalReply.thinking : (finalReply.detail == null ? "" : finalReply.detail));
        String trimmed = text.trim();
        boolean finalRunning = finalReply != null && "running".equals(finalReply.state);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setMinimumHeight(dp(36));
        header.setPadding(dp(2), dp(4), dp(2), dp(4));
        header.setClickable(true);
        header.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                Haptics.tap(view);
                toggleFold("r:" + item.anchor);
            }
        });
        header.addView(headerText("回复", 12f, NativeTheme.foreground(context), true));
        if (running) {
            TextView state = headerText("正在生成", 11f, NativeTheme.TAB_PINK, false);
            LinearLayout.LayoutParams stateParams = new LinearLayout.LayoutParams(-2, -2);
            stateParams.leftMargin = dp(6);
            header.addView(state, stateParams);
        }
        if (!trimmed.isEmpty()) {
            TextView chars = headerText(trimmed.length() + " 字符", 11f, NativeTheme.tertiary(context), false);
            LinearLayout.LayoutParams charsParams = new LinearLayout.LayoutParams(-2, -2);
            charsParams.leftMargin = dp(6);
            header.addView(chars, charsParams);
        }
        header.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1f));
        if (totalMs > 0) {
            TextView timing = headerText(AgentModels.formatMs(totalMs), 11f, NativeTheme.tertiary(context), false);
            LinearLayout.LayoutParams timingParams = new LinearLayout.LayoutParams(-2, -2);
            timingParams.leftMargin = dp(6);
            header.addView(timing, timingParams);
        }
        header.addView(chevron(replyOpen), chevronParams());
        wrapper.addView(header, new LinearLayout.LayoutParams(-1, -2));

        if (replyOpen) {
            LinearLayout body = new LinearLayout(context);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(dp(14), 0, dp(2), dp(8));
            if (!traceSteps.isEmpty()) {
                long traceMs = 0;
                boolean traceRunning = false;
                for (AgentModels.Step trace : traceSteps) {
                    if (trace.ms > 0) traceMs += trace.ms;
                    if ("running".equals(trace.state)) traceRunning = true;
                }
                LinearLayout traceHeader = new LinearLayout(context);
                traceHeader.setOrientation(LinearLayout.HORIZONTAL);
                traceHeader.setGravity(Gravity.CENTER_VERTICAL);
                traceHeader.setMinimumHeight(dp(32));
                traceHeader.setPadding(dp(2), dp(4), dp(2), dp(4));
                traceHeader.setClickable(true);
                traceHeader.setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        Haptics.tap(view);
                        toggleFold("t:" + item.anchor);
                    }
                });
                traceHeader.addView(headerText("思考与工具调用", 12f,
                    NativeTheme.secondary(context), true));
                TextView count = headerText(traceSteps.size() + " 项", 11f,
                    NativeTheme.tertiary(context), false);
                LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(-2, -2);
                countParams.leftMargin = dp(6);
                traceHeader.addView(count, countParams);
                if (traceRunning) {
                    TextView live = headerText("进行中", 11f, NativeTheme.TAB_PINK, false);
                    LinearLayout.LayoutParams liveParams = new LinearLayout.LayoutParams(-2, -2);
                    liveParams.leftMargin = dp(6);
                    traceHeader.addView(live, liveParams);
                }
                traceHeader.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1f));
                if (traceMs > 0) {
                    TextView timing = headerText(AgentModels.formatMs(traceMs), 11f,
                        NativeTheme.tertiary(context), false);
                    LinearLayout.LayoutParams timingParams = new LinearLayout.LayoutParams(-2, -2);
                    timingParams.leftMargin = dp(6);
                    traceHeader.addView(timing, timingParams);
                }
                traceHeader.addView(chevron(traceOpen), chevronParams());
                body.addView(traceHeader, new LinearLayout.LayoutParams(-1, -2));
                if (traceOpen) {
                    LinearLayout traceBody = new LinearLayout(context);
                    traceBody.setOrientation(LinearLayout.VERTICAL);
                    traceBody.setPadding(dp(8), 0, 0, dp(4));
                    for (int i = 0; i < traceSteps.size(); i += 1) {
                        AgentModels.Step trace = traceSteps.get(i);
                        if (trace != null) {
                            traceBody.addView(buildTraceStepFold(trace, i), new LinearLayout.LayoutParams(-1, -2));
                        }
                    }
                    body.addView(traceBody, new LinearLayout.LayoutParams(-1, -2));
                }
            }
            if (finalReply != null) {
                if (finalRunning && trimmed.isEmpty()) {
                    body.addView(buildStreamWait("正在生成回复…"));
                } else {
                    body.addView(buildRichText(trimmed.isEmpty() ? "（空回复）" : trimmed));
                    if (finalRunning) body.addView(buildCursor());
                }
            } else if (running) {
                body.addView(buildStreamWait("正在生成回复…"));
            } else if (traceSteps.isEmpty()) {
                body.addView(buildMuted("（没有内容）"));
            }
            wrapper.addView(body, new LinearLayout.LayoutParams(-1, -2));
        }
        View divider = new View(context);
        divider.setBackgroundColor(NativeTheme.hairline(context));
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.5f)));
        dividerParams.topMargin = dp(4);
        wrapper.addView(divider, dividerParams);
        return wrapper;
    }

    private static String traceStepFoldKey(AgentModels.Step step, int index) {
        String id = step == null || step.id == null ? "" : step.id;
        return "s:" + (id.isEmpty() ? "idx-" + index : id);
    }

    /**
     * One step row inside the top-level "思考与工具调用" group. Every thinking
     * / tool call / tool result row is its own fold and starts collapsed.
     */
    private LinearLayout buildTraceStepFold(final AgentModels.Step step, final int index) {
        LinearLayout wrapper = new LinearLayout(context);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        if (step == null) return wrapper;
        String kind = step.kind == null ? "" : step.kind;
        boolean thinking = "thinking".equals(kind);
        boolean call = "tool_call".equals(kind);
        boolean result = "tool_result".equals(kind);
        boolean error = "error".equals(kind);
        boolean running = "running".equals(step.state);
        boolean failed = "failed".equals(step.state) || "error".equals(step.state) || error;
        boolean sideTool = step.id != null && step.id.startsWith("side-tool-");
        final String foldKey = traceStepFoldKey(step, index);
        final boolean open = expanded.contains(foldKey);

        String label = step.title == null || step.title.isEmpty() ? AgentAssets.label(step.tool) : step.title;
        String titleText;
        if (error) titleText = step.title == null || step.title.isEmpty() ? "运行出错" : step.title;
        else if (thinking) titleText = step.title == null || step.title.isEmpty() ? "思考" : step.title;
        else if (call) titleText = (sideTool ? "应用预取：" : "工具调用：") + label;
        else if (result) titleText = (sideTool ? "应用预取结果：" : "工具调用结果：") + label;
        else titleText = step.title == null || step.title.isEmpty() ? "回复" : step.title;

        String thought = step.thinking == null ? "" : step.thinking.trim();
        String preview;
        if (error) {
            preview = step.detail != null && !step.detail.isEmpty() ? step.detail : (step.thinking == null ? "" : step.thinking);
        } else if (thinking) {
            preview = !thought.isEmpty() ? thought : (running ? "正在思考…" : "（这一轮没有思考文本）");
        } else {
            preview = step.detail == null ? "" : step.detail;
        }
        preview = preview == null ? "" : preview.replaceAll("\\s+", " ").trim();
        if (preview.length() > 180) preview = preview.substring(0, 180) + "…";

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setMinimumHeight(dp(36));
        header.setPadding(dp(4), dp(6), dp(4), dp(6));
        header.setClickable(true);
        header.setFocusable(true);
        header.setContentDescription(titleText);
        header.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                Haptics.tap(view);
                stick = false;
                if (expanded.contains(foldKey)) expanded.remove(foldKey);
                else expanded.add(foldKey);
                scheduleRender();
            }
        });

        DotView dot = new DotView(context, 3.5f);
        int dotColor;
        if (failed) dotColor = COLOR_ERR;
        else if (running) dotColor = accentText();
        else if (thinking) dotColor = 0xFFB09A84;
        else if (call) dotColor = COLOR_TOOL_CALL;
        else if (result) dotColor = accentText();
        else dotColor = accentText();
        dot.setDotColor(dotColor);
        header.addView(dot, new LinearLayout.LayoutParams(dp(14), dp(20)));

        TextView titleView = new TextView(context);
        titleView.setText(titleText);
        titleView.setTextColor(failed ? COLOR_ERR : NativeTheme.foreground(context));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        titleView.setTypeface(NativeTheme.titleTypeface());
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleView.setMaxWidth(dp(132));
        header.addView(titleView, new LinearLayout.LayoutParams(-2, -2));

        String badgeText = error ? "失败" : stateLabel(step.state);
        int badgeColor = failed ? COLOR_ERR : stateColor(step.state);
        TextView badge = new TextView(context);
        badge.setText(badgeText);
        badge.setTextColor(badgeColor);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        badge.setTypeface(NativeTheme.bodyTypeface());
        badge.setSingleLine(true);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(NativeTheme.rounded(alphaColor(badgeColor, 0.13f), dp(999)));
        badge.setPadding(dp(6), dp(1), dp(6), dp(1));
        LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(-2, -2);
        badgeParams.leftMargin = dp(6);
        header.addView(badge, badgeParams);

        String metaText = "";
        if (thinking) {
            String meta = step.meta == null ? "" : step.meta.trim();
            if (!meta.isEmpty() && !meta.equals(badgeText)) metaText = meta;
        } else if (call || result) {
            metaText = step.tool == null || step.tool.isEmpty()
                ? (step.title == null ? "" : step.title) : step.tool;
        } else if (step.title != null && !step.title.trim().isEmpty()) {
            metaText = step.title.trim();
        }
        if (!metaText.isEmpty()) {
            TextView meta = new TextView(context);
            meta.setText(metaText);
            meta.setTextColor(NativeTheme.tertiary(context));
            meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            meta.setTypeface(NativeTheme.bodyTypeface());
            meta.setSingleLine(true);
            meta.setEllipsize(TextUtils.TruncateAt.END);
            meta.setMaxWidth(dp(58));
            LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(-2, -2);
            metaParams.leftMargin = dp(6);
            header.addView(meta, metaParams);
        }

        if (!open && !preview.isEmpty()) {
            TextView previewView = new TextView(context);
            previewView.setText(preview);
            previewView.setTextColor(NativeTheme.tertiary(context));
            previewView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            previewView.setTypeface(NativeTheme.bodyTypeface());
            previewView.setSingleLine(true);
            previewView.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(0, -2, 1f);
            previewParams.leftMargin = dp(6);
            header.addView(previewView, previewParams);
        } else {
            header.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1f));
        }

        if (step.ms > 0 || step.tokens > 0) {
            StringBuilder tailText = new StringBuilder();
            if (step.ms > 0) tailText.append(AgentModels.formatMs(step.ms));
            if (step.tokens > 0) {
                if (tailText.length() > 0) tailText.append(" · ");
                tailText.append(AgentModels.formatCount(step.tokens)).append(" tok");
            }
            TextView tail = new TextView(context);
            tail.setText(tailText.toString());
            tail.setTextColor(NativeTheme.tertiary(context));
            tail.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            tail.setTypeface(NativeTheme.bodyTypeface());
            tail.setSingleLine(true);
            tail.setEllipsize(TextUtils.TruncateAt.END);
            tail.setMaxWidth(dp(86));
            LinearLayout.LayoutParams tailParams = new LinearLayout.LayoutParams(-2, -2);
            tailParams.leftMargin = dp(6);
            header.addView(tail, tailParams);
        }
        ImageView arrow = chevronIcon(open);
        LinearLayout.LayoutParams arrowParams = new LinearLayout.LayoutParams(dp(14), dp(14));
        arrowParams.leftMargin = dp(4);
        header.addView(arrow, arrowParams);
        wrapper.addView(header, new LinearLayout.LayoutParams(-1, -2));

        if (open) {
            LinearLayout body = new LinearLayout(context);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(dp(18), dp(0), dp(4), dp(8));
            addTraceStepBody(body, step);
            wrapper.addView(body, new LinearLayout.LayoutParams(-1, -2));
        }
        return wrapper;
    }

    private void addTraceStepBody(LinearLayout parent, AgentModels.Step step) {
        if (step == null) return;
        String kind = step.kind == null ? "" : step.kind;
        boolean running = "running".equals(step.state);
        if ("thinking".equals(kind)) {
            String thought = step.thinking == null ? "" : step.thinking.trim();
            if (running && thought.isEmpty()) {
                parent.addView(buildStreamWait(step.detail == null || step.detail.isEmpty() ? "正在思考…" : step.detail));
            } else {
                parent.addView(buildRichText(thought.isEmpty() ? "（这一轮没有思考文本）" : thought));
                if (running) parent.addView(buildCursor());
            }
        } else if ("tool_call".equals(kind)) {
            String args = step.arguments == null ? "" : step.arguments.trim();
            if (args.isEmpty()) parent.addView(buildMuted("没有调用参数"));
            else parent.addView(buildCodeBlock(args));
        } else if ("tool_result".equals(kind)) {
            addToolResultContent(parent, step, running);
        } else if ("error".equals(kind)) {
            String message = step.thinking != null && !step.thinking.isEmpty() ? step.thinking : step.detail;
            if (message != null && !message.isEmpty()) parent.addView(buildErrorText(message));
        } else {
            String content = step.thinking != null && !step.thinking.isEmpty()
                ? step.thinking : (step.detail == null ? "" : step.detail);
            String trimmed = content == null ? "" : content.trim();
            if (running && trimmed.isEmpty()) {
                parent.addView(buildStreamWait("正在生成回复…"));
            } else {
                parent.addView(buildRichText(trimmed.isEmpty() ? "（空回复）" : trimmed));
                if (running) parent.addView(buildCursor());
            }
        }
    }

    private void addToolResultContent(LinearLayout body, AgentModels.Step step, boolean running) {
        String output = step.output == null ? "" : step.output.trim();
        if (running && output.isEmpty()) {
            body.addView(buildStreamWait(step.detail == null || step.detail.isEmpty() ? "等待工具返回…" : step.detail));
            return;
        }
        if (output.isEmpty()) {
            body.addView(buildMuted(step.detail == null || step.detail.isEmpty() ? "工具没有返回内容" : step.detail));
            return;
        }
        String errorText = "";
        boolean isJson = false;
        try {
            JSONObject parsed = new JSONObject(output);
            isJson = true;
            if (parsed.has("error") && !parsed.isNull("error")) {
                errorText = parsed.optString("error", "");
            }
            if (!errorText.isEmpty()) {
                body.addView(buildErrorText(errorText));
            } else {
                body.addView(buildCodeBlock(AgentModels.pretty(parsed)));
            }
        } catch (Throwable ignored) {
        }
        if (!isJson) {
            body.addView(buildCodeBlock(output));
        }
        if (step.images != null && !step.images.isEmpty() && errorText.isEmpty()) {
            for (AgentModels.ImageRef image : step.images) {
                if (image != null) body.addView(buildImageBlock(image));
            }
        }
    }

    private LinearLayout traceLabelRow(String text, String timing) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(2));
        TextView label = headerText(text, 11.5f, NativeTheme.secondary(context), true);
        row.addView(label, new LinearLayout.LayoutParams(-2, -2));
        if (timing != null && !timing.isEmpty()) {
            TextView time = headerText(timing, 10.5f, NativeTheme.tertiary(context), false);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
            tp.leftMargin = dp(6);
            row.addView(time, tp);
        }
        return row;
    }

    private TextView headerText(String text, float sp, int color, boolean title) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        view.setTypeface(title ? NativeTheme.titleTypeface() : NativeTheme.bodyTypeface());
        view.setSingleLine(true);
        return view;
    }

    private TextView chevron(boolean open) {
        TextView chevron = new TextView(context);
        chevron.setText("▾");
        chevron.setTextColor(NativeTheme.tertiary(context));
        chevron.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        chevron.setGravity(Gravity.CENTER);
        chevron.setRotation(open ? 180f : 0f);
        return chevron;
    }

    private LinearLayout.LayoutParams chevronParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(20), dp(24));
        params.leftMargin = dp(4);
        return params;
    }

    private LinearLayout buildErrorRow(AgentModels.Step step) {
        LinearLayout wrapper = new LinearLayout(context);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setPadding(0, dp(4), 0, dp(6));
        boolean open = expanded.contains(step.id);
        String message = step.thinking != null && !step.thinking.isEmpty() ? step.thinking : step.detail;
        if (message == null) message = "未知错误";
        LinearLayout header = buildFoldHeader(COLOR_ERR,
            step.title == null || step.title.isEmpty() ? "运行出错" : step.title,
            COLOR_ERR, "失败", message, AgentModels.formatMs(step.ms), open, step.id);
        wrapper.addView(header, new LinearLayout.LayoutParams(-1, -2));
        if (open) {
            LinearLayout body = new LinearLayout(context);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(dp(16), 0, dp(2), dp(6));
            TextView error = new TextView(context);
            error.setText(message);
            error.setTextColor(COLOR_ERR);
            error.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            error.setTypeface(NativeTheme.bodyTypeface());
            error.setLineSpacing(dp(2), 1.3f);
            error.setTextIsSelectable(true);
            body.addView(error, new LinearLayout.LayoutParams(-1, -2));
            wrapper.addView(body, new LinearLayout.LayoutParams(-1, -2));
        }
        return wrapper;
    }

    private LinearLayout buildTraceRow(AgentModels.Step step, boolean open, String kind) {
        LinearLayout wrapper = new LinearLayout(context);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setPadding(0, dp(1), 0, dp(1));
        boolean thinking = "thinking".equals(kind);
        boolean call = "tool_call".equals(kind);
        boolean result = "tool_result".equals(kind);
        boolean running = "running".equals(step.state);
        String label = step.title == null || step.title.isEmpty()
            ? AgentAssets.label(step.tool) : step.title;
        String titleText = thinking ? "思考" : call ? ("工具调用：" + label) : result ? ("工具调用结果：" + label) : label;
        int dotColor;
        if (thinking) dotColor = running ? NativeTheme.TAB_PINK : NativeTheme.tertiary(context);
        else if (call) dotColor = COLOR_TOOL_CALL;
        else if (result) dotColor = "failed".equals(step.state) ? COLOR_ERR : (running ? NativeTheme.TAB_PINK : NativeTheme.TAB_PINK);
        else dotColor = NativeTheme.tertiary(context);
        String thought = step.thinking == null ? "" : step.thinking.trim();
        String preview;
        if (thinking) {
            preview = !thought.isEmpty() ? thought : (running ? "正在思考…" : "（这一轮没有思考文本）");
        } else {
            preview = step.detail == null ? "" : step.detail;
        }
        LinearLayout header = buildFoldHeader(dotColor, titleText, stateColor(step.state), stateLabel(step.state),
            preview, AgentModels.formatMs(step.ms), open, step.id);
        wrapper.addView(header, new LinearLayout.LayoutParams(-1, -2));
        if (open) {
            LinearLayout body = new LinearLayout(context);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(dp(16), 0, dp(2), dp(8));
            if (thinking) {
                if (running && thought.isEmpty()) {
                    body.addView(buildStreamWait(step.detail == null || step.detail.isEmpty() ? "正在思考…" : step.detail));
                } else {
                    body.addView(buildRichText(thought.isEmpty() ? "（这一轮没有思考文本）" : thought));
                    if (running) body.addView(buildCursor());
                }
            } else if (call) {
                String args = step.arguments == null ? "" : step.arguments.trim();
                if (args.isEmpty()) {
                    body.addView(buildMuted("没有调用参数"));
                } else {
                    body.addView(buildCodeBlock(args));
                }
            } else if (result) {
                String output = step.output == null ? "" : step.output.trim();
                if (running && output.isEmpty()) {
                    body.addView(buildStreamWait(step.detail == null || step.detail.isEmpty() ? "等待工具返回…" : step.detail));
                } else if (output.isEmpty()) {
                    body.addView(buildMuted(step.detail == null || step.detail.isEmpty() ? "工具没有返回内容" : step.detail));
                } else {
                    String errorText = "";
                    boolean isJson = false;
                    try {
                        JSONObject parsed = new JSONObject(output);
                        isJson = true;
                        if (parsed.has("error") && !parsed.isNull("error")) {
                            errorText = parsed.optString("error", "");
                        }
                        if (!errorText.isEmpty()) {
                            body.addView(buildErrorText(errorText));
                        } else {
                            body.addView(buildCodeBlock(AgentModels.pretty(parsed)));
                        }
                    } catch (Throwable ignored) {
                    }
                    if (!isJson) {
                        body.addView(buildCodeBlock(output));
                    } else if (errorText.isEmpty()) {
                        // Tool result images (contact sheets) are appended below the raw JSON.
                    }
                    if (step.images != null && !step.images.isEmpty() && errorText.isEmpty()) {
                        for (AgentModels.ImageRef image : step.images) {
                            if (image != null) body.addView(buildImageBlock(image));
                        }
                    }
                }
            }
            wrapper.addView(body, new LinearLayout.LayoutParams(-1, -2));
        }
        View divider = new View(context);
        divider.setBackgroundColor(NativeTheme.hairline(context));
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.5f)));
        dividerParams.topMargin = dp(2);
        wrapper.addView(divider, dividerParams);
        return wrapper;
    }

    private LinearLayout buildStreamWait(String text) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(3), 0, dp(3));
        TextView label = new TextView(context);
        label.setText(text);
        label.setTextColor(NativeTheme.tertiary(context));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        label.setTypeface(NativeTheme.bodyTypeface());
        row.addView(label);
        View cursor = new View(context);
        cursor.setBackground(NativeTheme.rounded(NativeTheme.TAB_PINK, dp(1.5f)));
        LinearLayout.LayoutParams cursorParams = new LinearLayout.LayoutParams(dp(6), dp(13));
        cursorParams.leftMargin = dp(6);
        row.addView(cursor, cursorParams);
        return row;
    }

    private View buildCursor() {
        View cursor = new View(context);
        cursor.setBackground(NativeTheme.rounded(NativeTheme.TAB_PINK, dp(1.5f)));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(7), dp(14));
        params.topMargin = dp(2);
        cursor.setLayoutParams(params);
        return cursor;
    }

    private TextView buildMuted(String text) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextColor(NativeTheme.tertiary(context));
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        view.setTypeface(NativeTheme.bodyTypeface());
        view.setPadding(0, dp(3), 0, dp(3));
        return view;
    }

    private TextView buildErrorText(String text) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextColor(COLOR_ERR);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        view.setTypeface(NativeTheme.bodyTypeface());
        view.setLineSpacing(dp(2), 1.3f);
        view.setPadding(dp(10), dp(8), dp(10), dp(8));
        view.setBackground(NativeTheme.rounded(ColorMix.errorBg(context), dp(8)));
        view.setTextIsSelectable(true);
        return view;
    }

    private TextView buildCodeBlock(String text) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextColor(NativeTheme.secondary(context));
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        view.setTypeface(Typeface.MONOSPACE);
        view.setLineSpacing(dp(2), 1.35f);
        view.setPadding(dp(11), dp(9), dp(11), dp(9));
        GradientDrawable bg = NativeTheme.rounded(NativeTheme.isDark(context) ? 0x12FFFFFF : 0x08000000, dp(8));
        view.setBackground(bg);
        view.setTextIsSelectable(true);
        view.setHorizontallyScrolling(false);
        return view;
    }

    private View buildImageBlock(AgentModels.ImageRef ref) {
        LinearLayout wrapper = new LinearLayout(context);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams wrapperParams = new LinearLayout.LayoutParams(-1, -2);
        wrapperParams.topMargin = dp(8);
        wrapper.setLayoutParams(wrapperParams);
        Bitmap bitmap = loadBitmap(ref);
        if (bitmap == null) {
            wrapper.addView(buildMuted("画面拼图不可用"));
            return wrapper;
        }
        ImageView image = new ImageView(context);
        image.setImageBitmap(bitmap);
        image.setAdjustViewBounds(true);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setBackground(NativeTheme.rounded(0xFF0C0C0E, dp(10)));
        image.setClipToOutline(true);
        image.setContentDescription(ref.label);
        image.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                showLightbox(bitmap);
            }
        });
        wrapper.addView(image, new LinearLayout.LayoutParams(-1, -2));
        TextView caption = new TextView(context);
        caption.setText(ref.label == null ? "" : ref.label);
        caption.setTextColor(NativeTheme.tertiary(context));
        caption.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        caption.setTypeface(NativeTheme.bodyTypeface());
        caption.setPadding(0, dp(4), 0, 0);
        wrapper.addView(caption);
        return wrapper;
    }

    private Bitmap loadBitmap(AgentModels.ImageRef ref) {
        String key = ref.key == null ? "" : ref.key;
        Bitmap cached = bitmaps.get(key);
        if (cached != null && !cached.isRecycled()) return cached;
        String path = ref.path;
        File file = path == null ? null : new File(path);
        if (file == null || !file.exists()) return null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            int sample = 1;
            int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
            while (maxDim / sample > 1400) sample *= 2;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            options.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath(), options);
            if (bitmap != null) bitmaps.put(key, bitmap);
            return bitmap;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void showLightbox(Bitmap bitmap) {
        hideLightbox();
        FrameLayout box = new FrameLayout(context);
        box.setBackgroundColor(0xE6000000);
        box.setClickable(true);
        box.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                hideLightbox();
            }
        });
        ImageView image = new ImageView(context);
        image.setImageBitmap(bitmap);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams imageParams = new FrameLayout.LayoutParams(-1, -1);
        imageParams.leftMargin = dp(12);
        imageParams.rightMargin = dp(12);
        imageParams.topMargin = dp(48);
        imageParams.bottomMargin = dp(48);
        box.addView(image, imageParams);
        lightbox = box;
        addView(box, new FrameLayout.LayoutParams(-1, -1));
        box.bringToFront();
    }

    private void hideLightbox() {
        if (lightbox != null) {
            removeView(lightbox);
            lightbox = null;
        }
    }

    // ---------------------------------------------------------- rich text

    private View buildRichText(String text) {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        String normalized = (text == null ? "" : text).replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = normalized.split("\n", -1);
        List<String> paragraph = new ArrayList<>();
        List<String> bulletItems = new ArrayList<>();
        List<String> orderedItems = new ArrayList<>();
        boolean ordered = false;
        List<String> code = null;
        List<String> videoLines = null;

        int i = 0;
        while (i < lines.length) {
            String raw = lines[i];
            String line = raw.replaceAll("[ \\t]+$", "");
            String trimmed = line.trim();
            if (videoLines != null) {
                if (trimmed.startsWith("```")) {
                    addVideoFence(column, videoLines);
                    videoLines = null;
                } else {
                    videoLines.add(raw);
                }
                i += 1;
                continue;
            }
            if (trimmed.startsWith("```")) {
                if (code != null) {
                    addCodeBlock(column, code);
                    code = null;
                } else {
                    addParagraph(column, paragraph);
                    addList(column, bulletItems, orderedItems, ordered);
                    bulletItems = new ArrayList<>();
                    orderedItems = new ArrayList<>();
                    String info = trimmed.length() > 3
                        ? trimmed.substring(3).trim().toLowerCase(Locale.ROOT) : "";
                    if (isVideoFenceLanguage(info)) videoLines = new ArrayList<>();
                    else code = new ArrayList<>();
                }
                i += 1;
                continue;
            }
            if (code != null) {
                code.add(raw);
                i += 1;
                continue;
            }
            if (line.trim().isEmpty()) {
                addParagraph(column, paragraph);
                addList(column, bulletItems, orderedItems, ordered);
                bulletItems = new ArrayList<>();
                orderedItems = new ArrayList<>();
                i += 1;
                continue;
            }
            if (isTableStart(lines, i)) {
                addParagraph(column, paragraph);
                addList(column, bulletItems, orderedItems, ordered);
                bulletItems = new ArrayList<>();
                orderedItems = new ArrayList<>();
                i = addTable(column, lines, i);
                continue;
            }
            if (isHorizontalRule(line)) {
                addParagraph(column, paragraph);
                addList(column, bulletItems, orderedItems, ordered);
                bulletItems = new ArrayList<>();
                orderedItems = new ArrayList<>();
                addHorizontalRule(column);
                i += 1;
                continue;
            }
            Matcher heading = Pattern.compile("^\\s{0,3}#{1,6}\\s+(.+?)\\s*#*\\s*$").matcher(line);
            if (heading.find()) {
                addParagraph(column, paragraph);
                addList(column, bulletItems, orderedItems, ordered);
                bulletItems = new ArrayList<>();
                orderedItems = new ArrayList<>();
                addHeading(column, heading.group(1));
                i += 1;
                continue;
            }
            Matcher bullet = Pattern.compile("^(\\s*)[-*+•]\\s+(.+)$").matcher(line);
            if (bullet.find()) {
                addParagraph(column, paragraph);
                if (!orderedItems.isEmpty()) {
                    addList(column, new ArrayList<>(), orderedItems, true);
                    orderedItems = new ArrayList<>();
                }
                ordered = false;
                bulletItems.add(indentPrefix(bullet.group(1)) + bullet.group(2));
                i += 1;
                continue;
            }
            Matcher numbered = Pattern.compile("^(\\s*)\\d+[.)]\\s+(.+)$").matcher(line);
            if (numbered.find()) {
                addParagraph(column, paragraph);
                if (!bulletItems.isEmpty()) {
                    addList(column, bulletItems, new ArrayList<>(), false);
                    bulletItems = new ArrayList<>();
                }
                ordered = true;
                orderedItems.add(indentPrefix(numbered.group(1)) + numbered.group(2));
                i += 1;
                continue;
            }
            Matcher quote = Pattern.compile("^\\s*>\\s?(.*)$").matcher(line);
            if (quote.find()) {
                addParagraph(column, paragraph);
                addList(column, bulletItems, orderedItems, ordered);
                bulletItems = new ArrayList<>();
                orderedItems = new ArrayList<>();
                addQuote(column, quote.group(1));
                i += 1;
                continue;
            }
            addList(column, bulletItems, orderedItems, ordered);
            bulletItems = new ArrayList<>();
            orderedItems = new ArrayList<>();
            paragraph.add(line);
            i += 1;
        }
        if (videoLines != null) addVideoFence(column, videoLines);
        if (code != null) addCodeBlock(column, code);
        addParagraph(column, paragraph);
        addList(column, bulletItems, orderedItems, ordered);
        return column;
    }

    // ---- ```video markdown blocks -> native search-style video rows ----

    private static boolean isVideoFenceLanguage(String info) {
        if (info == null) return false;
        String value = info.trim().toLowerCase(Locale.ROOT);
        return value.startsWith("video") || value.startsWith("bvid")
            || value.startsWith("bili") || value.equals("bv");
    }

    private static void collectBvids(String text, List<String> out) {
        if (text == null || text.isEmpty()) return;
        Matcher matcher = BVID_PATTERN.matcher(text);
        while (matcher.find()) {
            String bvid = matcher.group();
            if (!out.contains(bvid)) out.add(bvid);
        }
    }

    /** All bvids inside closed (or still streaming) ```video blocks of a markdown text. */
    private List<String> extractVideoBvids(String text) {
        List<String> out = new ArrayList<>();
        if (text == null || text.indexOf("```") < 0) return out;
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        boolean inVideo = false;
        boolean inOtherFence = false;
        for (String raw : lines) {
            String t = raw.trim();
            if (t.startsWith("```")) {
                if (inVideo) {
                    inVideo = false;
                } else if (inOtherFence) {
                    inOtherFence = false;
                } else {
                    String info = t.length() > 3 ? t.substring(3).trim().toLowerCase(Locale.ROOT) : "";
                    if (isVideoFenceLanguage(info)) inVideo = true;
                    else inOtherFence = true;
                }
                continue;
            }
            if (inVideo) collectBvids(t, out);
        }
        return out;
    }

    private void prefetchVideoCards(List<AgentModels.Step> steps) {
        if (steps == null) return;
        for (AgentModels.Step step : steps) {
            if (step == null) continue;
            if (step.thinking != null && step.thinking.indexOf("```") >= 0) {
                for (String bvid : extractVideoBvids(step.thinking)) ensureVideoCard(bvid);
            }
            if (step.detail != null && step.detail.indexOf("```") >= 0) {
                for (String bvid : extractVideoBvids(step.detail)) ensureVideoCard(bvid);
            }
        }
    }

    private void ensureVideoCard(final String bvid) {
        if (bvid == null || bvid.isEmpty()) return;
        if (cardCache.containsKey(bvid) || loadingCards.contains(bvid) || failedCards.contains(bvid)) return;
        if (cookies == null) {
            failedCards.add(bvid);
            return;
        }
        loadingCards.add(bvid);
        cardPool.execute(new Runnable() {
            @Override
            public void run() {
                VideoItem loaded = null;
                try {
                    String url = "https://api.bilibili.com/x/web-interface/view?bvid="
                        + URLEncoder.encode(bvid, "UTF-8");
                    String raw = cookies.request(url, null, null);
                    if (raw != null && !raw.trim().isEmpty()) {
                        JSONObject json = new JSONObject(raw);
                        JSONObject data = json.optJSONObject("data");
                        if (json.optInt("code", -1) == 0 && data != null) {
                            loaded = toVideoItem(data, bvid);
                        }
                    }
                } catch (Throwable ignored) {
                }
                final VideoItem item = loaded;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed) return;
                        loadingCards.remove(bvid);
                        if (item != null) cardCache.put(bvid, item);
                        else failedCards.add(bvid);
                        cardVersion += 1;
                        scheduleRender();
                    }
                });
            }
        });
    }

    private static VideoItem toVideoItem(JSONObject data, String fallbackBvid) {
        VideoItem item = new VideoItem();
        item.bvid = data.optString("bvid", fallbackBvid);
        if (item.bvid == null || item.bvid.isEmpty()) item.bvid = fallbackBvid;
        item.aid = data.optLong("aid", 0);
        item.cid = data.optLong("cid", 0);
        JSONObject owner = data.optJSONObject("owner");
        if (owner != null) {
            item.mid = owner.optLong("mid", 0);
            String ownerName = htmlToText(owner.optString("name", ""));
            item.owner = ownerName.isEmpty() ? "UP 主" : ownerName;
            item.ownerFace = httpsUrl(owner.optString("face", ""));
        }
        String title = htmlToText(data.optString("title", ""));
        item.title = title.isEmpty() ? fallbackBvid : title;
        item.pic = httpsUrl(data.optString("pic", ""));
        item.durationSec = data.optInt("duration", 0);
        item.duration = formatCardDuration(item.durationSec);
        JSONObject stat = data.optJSONObject("stat");
        if (stat != null) {
            item.play = stat.optLong("view", 0);
            item.like = stat.optLong("like", 0);
            item.coin = stat.optLong("coin", 0);
            item.favorite = stat.optLong("favorite", 0);
            item.reply = stat.optLong("reply", 0);
        }
        item.pubdate = data.optLong("pubdate", 0);
        item.desc = htmlToText(data.optString("desc", ""));
        return item;
    }

    private static String formatCardDuration(int seconds) {
        int s = Math.max(0, seconds);
        int h = s / 3600;
        int m = (s % 3600) / 60;
        int r = s % 60;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, r);
        return String.format(Locale.US, "%02d:%02d", m, r);
    }

    private static String htmlToText(String html) {
        if (html == null) return "";
        String text = html.replaceAll("<[^>]+>", "");
        return text.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").trim();
    }

    private static String httpsUrl(String url) {
        if (url == null) return "";
        if (url.startsWith("//")) return "https:" + url;
        if (url.startsWith("http://")) return "https://" + url.substring(7);
        return url;
    }

    private void addVideoFence(LinearLayout column, List<String> lines) {
        List<String> bvids = new ArrayList<>();
        if (lines != null) {
            for (String raw : lines) collectBvids(raw, bvids);
        }
        for (String bvid : bvids) {
            VideoItem item = cardCache.get(bvid);
            if (item != null) {
                column.addView(buildVideoCard(item));
            } else if (failedCards.contains(bvid)) {
                column.addView(buildVideoFailed(bvid));
            } else {
                ensureVideoCard(bvid);
                column.addView(buildVideoLoading(bvid));
            }
        }
    }

    private View buildVideoCard(final VideoItem item) {
        final VideoRowView row = new VideoRowView(context);
        row.setItem(item, new Runnable() {
            @Override
            public void run() {
                Haptics.tap(row);
                hideKeyboard();
                if (host != null) host.onOpenVideo(item);
            }
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(6);
        params.bottomMargin = dp(2);
        row.setLayoutParams(params);
        return row;
    }

    private View buildVideoLoading(String bvid) {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setMinimumHeight(dp(86));
        box.setPadding(dp(4), dp(6), dp(4), dp(6));
        TextView label = new TextView(context);
        label.setText("正在加载视频 " + bvid + "…");
        label.setTextColor(NativeTheme.tertiary(context));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        label.setTypeface(NativeTheme.bodyTypeface());
        box.addView(label, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(4);
        params.bottomMargin = dp(2);
        box.setLayoutParams(params);
        return box;
    }

    private View buildVideoFailed(final String bvid) {
        TextView view = new TextView(context);
        view.setText("视频 " + bvid + " 信息加载失败，点击重试");
        view.setTextColor(NativeTheme.tertiary(context));
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        view.setTypeface(NativeTheme.bodyTypeface());
        view.setPadding(dp(12), dp(10), dp(12), dp(10));
        view.setBackground(NativeTheme.rounded(NativeTheme.inputGlass(context), dp(10)));
        view.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                Haptics.tap(v);
                failedCards.remove(bvid);
                scheduleRender();
            }
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(4);
        params.bottomMargin = dp(2);
        view.setLayoutParams(params);
        return view;
    }

    private void showKeyboard() {
        try {
            composer.requestFocus();
        } catch (Throwable ignored) {
        }
        composer.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (destroyed || !composer.hasFocus()) return;
                try {
                    android.view.inputmethod.InputMethodManager imm =
                        (android.view.inputmethod.InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null) imm.showSoftInput(composer, 0);
                } catch (Throwable ignored) {
                }
            }
        }, 80L);
    }

    private void hideKeyboard() {
        try {
            composer.clearFocus();
            android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(composer.getWindowToken(), 0);
        } catch (Throwable ignored) {
        }
    }

    private static String indentPrefix(String indent) {
        if (indent == null) return "";
        String expanded = indent.replace("\t", "  ");
        return expanded.length() >= 2 ? "\u0001" : "";
    }

    private static boolean isHorizontalRule(String line) {
        String t = line.trim();
        if (t.length() < 3) return false;
        return t.matches("(\\*\\s*){3,}") || t.matches("(-\\s*){3,}") || t.matches("(_\\s*){3,}");
    }

    private void addHorizontalRule(LinearLayout column) {
        View rule = new View(context);
        rule.setBackgroundColor(NativeTheme.hairline(context));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.5f)));
        params.topMargin = dp(8);
        params.bottomMargin = dp(8);
        column.addView(rule, params);
    }

    // ---- GitHub-flavoured Markdown tables ----

    private static boolean isTableStart(String[] lines, int index) {
        if (index + 1 >= lines.length) return false;
        String header = lines[index];
        if (!header.contains("|")) return false;
        String separator = lines[index + 1];
        String t = separator.trim();
        if (t.isEmpty() || !t.contains("-")) return false;
        if (t.startsWith("|")) t = t.substring(1);
        if (t.endsWith("|")) t = t.substring(0, t.length() - 1);
        String[] cells = t.split("\\|", -1);
        if (cells.length == 0) return false;
        for (String cell : cells) {
            String c = cell.trim();
            if (!c.matches(":?-+:?")) return false;
        }
        return true;
    }

    private static String[] splitTableRow(String line) {
        String t = line.trim();
        if (t.startsWith("|")) t = t.substring(1);
        if (t.endsWith("|") && !t.endsWith("\\|")) t = t.substring(0, t.length() - 1);
        t = t.replace("\\|", "\u0002");
        String[] parts = t.split("\\|", -1);
        for (int i = 0; i < parts.length; i += 1) {
            parts[i] = parts[i].replace("\u0002", "|").trim();
        }
        return parts;
    }

    private static int[] parseTableAligns(String separator, int cols) {
        int[] aligns = new int[cols];
        String t = separator.trim();
        if (t.startsWith("|")) t = t.substring(1);
        if (t.endsWith("|")) t = t.substring(0, t.length() - 1);
        String[] cells = t.split("\\|", -1);
        for (int i = 0; i < cols; i += 1) {
            String c = i < cells.length ? cells[i].trim() : "";
            if (c.startsWith(":") && c.endsWith(":")) aligns[i] = Gravity.CENTER_HORIZONTAL;
            else if (c.endsWith(":")) aligns[i] = Gravity.END;
            else aligns[i] = Gravity.START;
        }
        return aligns;
    }

    /** Renders one markdown table and returns the line index right after it. */
    private int addTable(LinearLayout column, String[] lines, int start) {
        String[] header = splitTableRow(lines[start]);
        int cols = Math.max(1, header.length);
        int[] aligns = parseTableAligns(lines[start + 1], cols);
        List<String[]> rows = new ArrayList<>();
        int i = start + 2;
        while (i < lines.length) {
            String raw = lines[i];
            String t = raw.trim();
            if (t.isEmpty() || !t.contains("|")) break;
            if (t.startsWith("```") || t.startsWith("#")) break;
            if (isTableStart(lines, i)) break;
            String[] parts = splitTableRow(raw);
            if (parts.length > cols) cols = parts.length;
            rows.add(parts);
            i += 1;
        }
        // Normalise every row/alignment to the widest column count.
        String[] headerNorm = new String[cols];
        for (int c = 0; c < cols; c += 1) headerNorm[c] = c < header.length ? header[c] : "";
        int[] alignNorm = new int[cols];
        for (int c = 0; c < cols; c += 1) alignNorm[c] = c < aligns.length ? aligns[c] : Gravity.START;
        List<String[]> rowNorm = new ArrayList<>();
        for (String[] parts : rows) {
            String[] norm = new String[cols];
            for (int c = 0; c < cols; c += 1) norm[c] = c < parts.length ? parts[c] : "";
            rowNorm.add(norm);
        }

        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int usable = screenWidth - dp(14) * 2 - dp(18) - dp(12);
        int colWidth = Math.max(dp(96), usable / Math.max(1, cols));
        int tableWidth = colWidth * cols;

        LinearLayout table = new LinearLayout(context);
        table.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable frame = NativeTheme.rounded(NativeTheme.isDark(context) ? 0x10FFFFFF : 0x07000000, dp(10));
        frame.setStroke(Math.max(1, dp(0.5f)), NativeTheme.hairline(context));
        table.setBackground(frame);
        table.setClipToOutline(true);

        addTableRow(table, headerNorm, alignNorm, colWidth, true);
        View headerLine = new View(context);
        headerLine.setBackgroundColor(NativeTheme.hairline(context));
        table.addView(headerLine, new LinearLayout.LayoutParams(tableWidth, Math.max(1, dp(0.5f))));
        for (int r = 0; r < rowNorm.size(); r += 1) {
            if (r > 0) {
                View line = new View(context);
                line.setBackgroundColor(NativeTheme.hairline(context));
                table.addView(line, new LinearLayout.LayoutParams(tableWidth, Math.max(1, dp(0.4f))));
            }
            addTableRow(table, rowNorm.get(r), alignNorm, colWidth, false);
        }

        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setFillViewport(false);
        scroll.addView(table, new HorizontalScrollView.LayoutParams(-2, -2));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(6);
        params.bottomMargin = dp(6);
        column.addView(scroll, params);
        return i;
    }

    private void addTableRow(LinearLayout table, String[] cells, int[] aligns, int colWidth, boolean header) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBaselineAligned(false);
        if (header) {
            row.setBackgroundColor(NativeTheme.isDark(context) ? 0x14FFFFFF : 0x0A000000);
        }
        for (int c = 0; c < cells.length; c += 1) {
            TextView cell = new TextView(context);
            setRichText(cell, cells[c] == null ? "" : cells[c]);
            cell.setTextColor(header ? NativeTheme.foreground(context) : NativeTheme.secondary(context));
            cell.setTextSize(TypedValue.COMPLEX_UNIT_SP, header ? 12.5f : 13f);
            cell.setTypeface(header ? NativeTheme.titleTypeface() : NativeTheme.bodyTypeface());
            cell.setLineSpacing(dp(2), 1.3f);
            cell.setPadding(dp(10), dp(8), dp(10), dp(8));
            int align = aligns[c];
            cell.setGravity(Gravity.TOP | align);
            row.addView(cell, new LinearLayout.LayoutParams(colWidth, -2));
        }
        table.addView(row, new LinearLayout.LayoutParams(-2, -2));
    }

    private void addParagraph(LinearLayout column, List<String> lines) {
        if (lines.isEmpty()) return;
        StringBuilder joined = new StringBuilder();
        for (int i = 0; i < lines.size(); i += 1) {
            if (i > 0) joined.append('\n');
            joined.append(lines.get(i));
        }
        lines.clear();
        TextView view = new TextView(context);
        setRichText(view, joined.toString());
        view.setTextColor(NativeTheme.foreground(context));
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        view.setTypeface(NativeTheme.bodyTypeface());
        view.setLineSpacing(dp(3), 1.35f);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(4);
        params.bottomMargin = dp(2);
        column.addView(view, params);
    }

    private void addHeading(LinearLayout column, String text) {
        TextView view = new TextView(context);
        setRichText(view, text);
        view.setTextColor(NativeTheme.foreground(context));
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        view.setTypeface(NativeTheme.titleTypeface());
        view.setLineSpacing(dp(3), 1.3f);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(8);
        params.bottomMargin = dp(2);
        column.addView(view, params);
    }

    private void addList(LinearLayout column, List<String> bullets, List<String> numbers, boolean ordered) {
        if (bullets == null || numbers == null) return;
        List<String> items = ordered ? numbers : bullets;
        if (items.isEmpty()) return;
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams listParams = new LinearLayout.LayoutParams(-1, -2);
        listParams.topMargin = dp(2);
        listParams.bottomMargin = dp(2);
        listParams.leftMargin = dp(2);
        int counter = 0;
        for (int i = 0; i < items.size(); i += 1) {
            String rawItem = items.get(i) == null ? "" : items.get(i);
            boolean nested = rawItem.startsWith("\u0001");
            String itemText = nested ? rawItem.substring(1) : rawItem;
            counter += 1;
            boolean taskOpen = itemText.startsWith("[ ] ") || itemText.equals("[ ]");
            boolean taskDone = itemText.startsWith("[x] ") || itemText.startsWith("[X] ")
                || itemText.equals("[x]") || itemText.equals("[X]");
            if (taskOpen) itemText = itemText.length() > 4 ? itemText.substring(4) : "";
            else if (taskDone) itemText = itemText.length() > 4 ? itemText.substring(4) : "";
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.TOP);
            TextView marker = new TextView(context);
            String markerText;
            if (taskOpen) markerText = "☐";
            else if (taskDone) markerText = "☑";
            else if (ordered) markerText = counter + ".";
            else markerText = nested ? "◦" : "•";
            marker.setText(markerText);
            marker.setTextColor(taskDone ? NativeTheme.TAB_PINK : NativeTheme.secondary(context));
            marker.setTextSize(TypedValue.COMPLEX_UNIT_SP, ordered || taskOpen || taskDone ? 13f : 13f);
            marker.setTypeface(NativeTheme.bodyTypeface());
            marker.setPadding(0, dp(2), dp(8), 0);
            row.addView(marker, new LinearLayout.LayoutParams(dp(ordered ? 24 : 16), -2));
            TextView content = new TextView(context);
            setRichText(content, itemText);
            content.setTextColor(NativeTheme.foreground(context));
            content.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            content.setTypeface(NativeTheme.bodyTypeface());
            content.setLineSpacing(dp(3), 1.32f);
            row.addView(content, new LinearLayout.LayoutParams(0, -2, 1f));
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
            rowParams.topMargin = dp(2);
            if (nested) rowParams.leftMargin = dp(16);
            list.addView(row, rowParams);
        }
        column.addView(list, listParams);
        items.clear();
    }

    private void addCodeBlock(LinearLayout column, List<String> lines) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < lines.size(); i += 1) {
            if (i > 0) text.append('\n');
            text.append(lines.get(i));
        }
        TextView code = buildCodeBlock(text.toString());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(6);
        params.bottomMargin = dp(4);
        column.addView(code, params);
        lines.clear();
    }

    private void addQuote(LinearLayout column, String text) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        View bar = new View(context);
        bar.setBackgroundColor(NativeTheme.isDark(context) ? 0x55FFFFFF : 0x33000000);
        row.addView(bar, new LinearLayout.LayoutParams(dp(3), -1));
        TextView view = new TextView(context);
        setRichText(view, text);
        view.setTextColor(NativeTheme.secondary(context));
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        view.setTypeface(NativeTheme.bodyTypeface());
        view.setLineSpacing(dp(3), 1.3f);
        view.setPadding(dp(10), dp(2), 0, dp(2));
        row.addView(view, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(4);
        params.bottomMargin = dp(4);
        column.addView(row, params);
    }

    private CharSequence inline(String source) {
        String text = source == null ? "" : source;
        SpannableStringBuilder out = new SpannableStringBuilder();
        Matcher matcher = INLINE_MARKDOWN.matcher(text);
        int last = 0;
        while (matcher.find()) {
            out.append(text, last, matcher.start());
            if (matcher.group(1) != null || matcher.group(2) != null) {
                String value = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
                int start = out.length();
                out.append(value);
                out.setSpan(new StyleSpan(Typeface.BOLD), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (matcher.group(3) != null) {
                int start = out.length();
                out.append(matcher.group(3));
                out.setSpan(new StrikethroughSpan(), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (matcher.group(4) != null) {
                int start = out.length();
                out.append(matcher.group(4));
                out.setSpan(new TypefaceSpan("monospace"), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new ForegroundColorSpan(NativeTheme.TAB_PINK), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (matcher.group(5) != null) {
                String label = matcher.group(5);
                String url = matcher.group(6) == null ? "" : matcher.group(6);
                int start = out.length();
                out.append(label.isEmpty() ? url : label);
                if (!url.isEmpty()) {
                    out.setSpan(new URLSpan(url), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                } else {
                    out.setSpan(new UnderlineSpan(), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                out.setSpan(new ForegroundColorSpan(NativeTheme.TAB_PINK), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new StyleSpan(Typeface.NORMAL), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (matcher.group(7) != null || matcher.group(8) != null) {
                String value = matcher.group(7) != null ? matcher.group(7) : matcher.group(8);
                int start = out.length();
                out.append(value);
                out.setSpan(new StyleSpan(Typeface.ITALIC), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            last = matcher.end();
        }
        out.append(text, last, text.length());
        return out;
    }

    /** Set inline markdown on a TextView; link-bearing text gets clickable spans. */
    private void setRichText(TextView view, String text) {
        CharSequence value = inline(text);
        view.setText(value);
        boolean hasLink = false;
        CharSequence raw = view.getText();
        if (raw instanceof Spanned) {
            URLSpan[] links = ((Spanned) raw).getSpans(0, raw.length(), URLSpan.class);
            hasLink = links != null && links.length > 0;
        }
        if (hasLink) {
            view.setTextIsSelectable(false);
            view.setMovementMethod(LinkMovementMethod.getInstance());
            view.setHighlightColor(0x00000000);
        } else {
            view.setMovementMethod(null);
            view.setTextIsSelectable(true);
        }
    }

    // --------------------------------------------------------------- helpers

    private static String stateLabel(String state) {
        if (state == null) return "运行中";
        switch (state) {
            case "running": return "运行中";
            case "waiting": return "等待投喂";
            case "ok": return "完成";
            case "skipped": return "跳过";
            case "failed": return "失败";
            case "done": return "已完成";
            case "cancelled": return "已取消";
            case "error": return "出错";
            default: return "运行中";
        }
    }

    private int stateColor(String state) {
        if (state == null) return NativeTheme.TAB_PINK;
        switch (state) {
            case "running":
            case "waiting":
                return NativeTheme.TAB_PINK;
            case "ok":
            case "done":
                return COLOR_OK;
            case "skipped":
            case "cancelled":
                return NativeTheme.tertiary(context);
            case "failed":
            case "error":
                return COLOR_ERR;
            default:
                return NativeTheme.TAB_PINK;
        }
    }

    private int dp(float value) {
        return NativeTheme.dp(context, value);
    }

    private int navBar() {
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : 0;
    }

    /** Extra colors that depend on the theme. */
    private static final class ColorMix {
        static int errorBg(Context context) {
            return NativeTheme.isDark(context) ? 0x24E5484D : 0x14E5484D;
        }
    }

    // --------------------------------------------------------------- public

    /** Consume back for internal sub-views; false lets the host close the page. */
    View tourHeader() {
        return this.headerBar;
    }

    View tourThread() {
        return this.threadScroll;
    }

    View tourComposer() {
        return this.composerPanel;
    }

    boolean handleBack() {
        if (lightbox != null) {
            hideLightbox();
            return true;
        }
        if (settingsOverlay.getVisibility() == VISIBLE) {
            hideSettings();
            return true;
        }
        if (drawerExpanded) {
            collapseDrawer(true);
            return true;
        }
        if (historyOpen) {
            closeHistory();
            return true;
        }
        return false;
    }

    void destroy() {
        if (destroyed) return;
        destroyed = true;
        main.removeCallbacksAndMessages(null);
        main.removeCallbacks(dbPollRunnable);
        try {
            cardPool.shutdownNow();
        } catch (Throwable ignored) {
        }
        try {
            dbPollPool.shutdownNow();
        } catch (Throwable ignored) {
        }
        try {
            drawerPool.shutdownNow();
        } catch (Throwable ignored) {
        }
        if (drawerGlobalBlurPaused) {
            drawerGlobalBlurPaused = false;
        }
        dbSteps.clear();
        dbOrder.clear();
        engine.destroy();
        bitmaps.evictAll();
    }
}
