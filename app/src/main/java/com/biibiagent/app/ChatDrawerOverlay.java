package com.biibiagent.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Shared persistent bottom drawer used by the main shell and the player overlay.
 * Collapsed it only shows the original tab/nav choices ("peek"). Swiping up opens
 * the global conversation history; tapping a conversation expands the drawer to a
 * chat with composer; swiping down anywhere on an expanded drawer closes it.
 *
 * The chat/composer view is a pure frontend over AgentChatDb: it polls the
 * current conversation increments via AgentStore.pollCurrentChat.
 */
class ChatDrawerOverlay extends FrameLayout {
    static final int MODE_HIDDEN = -1;
    static final int MODE_COLLAPSED = 0;
    static final int MODE_HISTORY = 1;
    static final int MODE_CHAT = 2;
    static final int MODE_ASK = 3;
    static final int MODE_VIDEO = 4;
    static final int MODE_FAVORITES = 5;

    interface FavoritesSource {
        /** Called on a background thread. */
        JSONObject loadFavoriteFolders();
        /** Current folder shown on the Favorites page, or 0 when not resolved yet. */
        long currentFavoriteFolderId();
        /** Called on the main thread when a favorite folder is selected. */
        void openFavoriteFolder(long folderId, String title);
    }

    interface PromptContext {
        String pageKey();
    }

    interface Host {
        void onDrawerModeChanged(int mode);
        default void onDrawerClosed() {}
        default String currentVideoBvid() { return ""; }
        default String currentVideoTitle() { return ""; }
        default String currentVideoCover() { return ""; }
        default void seekVideo(String bvid, double seconds) {}
        /** Bottom edge of the visible video stage in pixels, or 0 when unknown. */
        default int currentVideoBottom() { return 0; }
        /** Open a video chosen from an AI card; return true when the host handled it. */
        default boolean onOpenVideo(VideoItem item) { return false; }
    }

    private static final int ACCENT_LIGHT = 0xFFFB7299;
    private static final int ACCENT_DARK = 0xFFFB7299;
    private static final int SOFT_LIGHT = 0xFFFFECF1;
    private static final int SOFT_DARK = 0x33FB7299;
    private static final int DANGER = 0xFFE5484D;

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final int navInset;
    private final int sheetBleed;
    private final int touchSlop;
    private final ExecutorService pollPool = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable task) {
            Thread thread = new Thread(task, "biibiagent-drawer-poll");
            thread.setDaemon(true);
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            return thread;
        }
    });
    private final ExecutorService actionPool = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable task) {
            Thread thread = new Thread(task, "biibiagent-drawer-action");
            thread.setDaemon(true);
            return thread;
        }
    });

    private AgentEngine engine;
    private Host host;

    private final View scrim;
    private final DrawerSheet sheet;
    private final FrostedBackdropView sheetBackdrop;
    private final LinearLayout sheetContent;
    private final FrameLayout body;
    private final Map<String, VideoItem> videoCardCache = new HashMap<>();
    private final Set<String> videoCardLoading = new HashSet<>();
    private final Set<String> videoCardFailed = new HashSet<>();
    private final Map<String, List<MarkdownRenderer.VideoCardCallback>> videoCardWaiters = new HashMap<>();
    private CookieStore videoCardCookies;
    private final ExecutorService videoCardPool = Executors.newFixedThreadPool(2, new ThreadFactory() {
        @Override
        public Thread newThread(Runnable task) {
            Thread thread = new Thread(task, "biibiagent-drawer-video-card");
            thread.setDaemon(true);
            return thread;
        }
    });
    private final FrameLayout peekSlot;
    private View peekView;
    private int peekContentHeight = -1;
    private final FrameLayout panelHost;
    private final LinearLayout historyPanel;
    private final LinearLayout chatPanel;
    private final LinearLayout askPanel;
    private final FrameLayout favoritesPanel;
    private VideoAiPanel videoPanel;
    private View historyHeader;
    private View chatHeader;
    private View askHeader;
    private TextView historyHint;
    private ValueAnimator panelAnimator;
    private ValueAnimator peekSwapAnimator;
    private final android.animation.ArgbEvaluator argbEvaluator = new android.animation.ArgbEvaluator();

    // history
    private static final int HISTORY_PAGE_SIZE = 20;
    private static final int HISTORY_CATEGORY_CHAT = 0;
    private static final int HISTORY_CATEGORY_VIDEO = 1;
    private static final int HISTORY_CATEGORY_NEW = 2;
    private RecyclerView historyList;
    private boolean historyScrolling;
    private boolean historyCoverDeferred;
    private HistoryAdapter historyAdapter;
    private final List<AgentModels.Chat> historyChats = new ArrayList<>();
    private int historyCategory = HISTORY_CATEGORY_NEW;
    private boolean historyCategoryLoading;
    private TextView historyTabVideo;
    private TextView historyTabNew;
    private TextView historyTabChat;
    private FrameLayout historyTabWrap;
    private View historyTabIndicator;
    private int historyIndicatorIndex = 0;
    private ValueAnimator historyTabAnimator;
    private FrameLayout historyNewWrap;
    private FrostedInputBox historyNewInputBox;
    private EditText historyNewInput;
    private TextView historyNewSend;
    private LinearLayout historyNewPresetsHost;
    private String[] historyNewPrompts = new String[0];
    private String historyNewHintText = "输入你想问的问题…";
    private PromptContext promptContext;
    private int historyNextOffset;
    private boolean historyHasMore;
    private boolean historyLoading;
    private boolean historyLoadQueued;
    private int historyGeneration;
    private String historySignature = "";
    private boolean historyRefreshPosted;
    private final ExecutorService historyPool = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable task) {
            Thread thread = new Thread(task, "biibiagent-chat-history");
            thread.setDaemon(true);
            return thread;
        }
    });
    private final Runnable historyRefreshRunnable = new Runnable() {
        @Override
        public void run() {
            historyRefreshPosted = false;
            if (mode == MODE_HISTORY && historyCategory != HISTORY_CATEGORY_NEW) refreshHistory(false);
        }
    };

    // favorites drawer
    private static final class FavFolder {
        long id;
        String title = "";
        int count;
    }

    private FavoritesSource favoritesSource;
    private RecyclerView favoritesList;
    private FavoritesAdapter favoritesAdapter;
    private TextView favoritesStatus;
    private boolean favoritesLoading;
    private boolean favoritesLoaded;
    private int favoritesGeneration;
    private final ExecutorService favoritesPool = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable task) {
            Thread thread = new Thread(task, "biibiagent-favorites-drawer");
            thread.setDaemon(true);
            return thread;
        }
    });

    // chat
    private TextView chatTitle;
    private TextView chatBadge;
    private TextView chatSub;
    private TextView chatPending;
    private ScrollView chatScroll;
    private LinearLayout chatStack;
    private EditText chatInput;
    private TextView chatSend;
    private final Map<String, View> chatRowViews = new LinkedHashMap<>();
    private final Map<String, String> chatRowSignatures = new LinkedHashMap<>();
    private final Set<String> chatExpanded = new HashSet<>();
    private final Set<String> chatCollapsed = new HashSet<>();
    private String chatRenderedChatId = "";

    private static final class ChatItem {
        String kind = "";
        String key = "";
        String sig = "";
        AgentModels.Step step;
        final List<AgentModels.Step> steps = new ArrayList<>();
    }

    private static final class FoldBody {
        final View body;
        final TextView arrow;
        final View collapsedExtra;
        final View expandedExtra;

        FoldBody(View body, TextView arrow, View collapsedExtra, View expandedExtra) {
            this.body = body;
            this.arrow = arrow;
            this.collapsedExtra = collapsedExtra;
            this.expandedExtra = expandedExtra;
        }

        void setOpen(boolean open) {
            body.setVisibility(open ? VISIBLE : GONE);
            if (collapsedExtra != null) collapsedExtra.setVisibility(open ? GONE : VISIBLE);
            if (expandedExtra != null) expandedExtra.setVisibility(open ? VISIBLE : GONE);
            arrow.animate().cancel();
            arrow.setRotation(open ? 90f : 0f);
        }
    }
    private final Map<String, AgentModels.Step> dbSteps = new LinkedHashMap<>();
    private final List<String> dbOrder = new ArrayList<>();
    private String dbChatId = "";
    private String desiredChatId = "";
    private long dbRevision = 0L;
    private String dbMetaSig = "";
    private JSONObject dbMeta = null;
    private boolean pollInFlight;
    private boolean pollHasResult;
    private boolean restoringOpenState;
    private OpenState suppressedOpenState;
    private boolean sheetRelayoutPosted;
    private boolean suppressChatAutoScroll;
    private int restoredChatScrollY;
    private long restoreViewportUntilMs;
    private final Runnable sheetRelayoutRunnable = new Runnable() {
        @Override
        public void run() {
            sheetRelayoutPosted = false;
            if (killed) return;
            sheet.forceLayout();
            sheet.requestLayout();
        }
    };
    private int restoreHistoryPos = RecyclerView.NO_POSITION;
    private int restoreHistoryOffset;
    private int restoreFavoritesPos = RecyclerView.NO_POSITION;
    private int restoreFavoritesOffset;
    private boolean killed;
    private final Runnable pollRunnable = new Runnable() {
        @Override
        public void run() {
            runPoll();
        }
    };
    private final Runnable phaseRunnable = new Runnable() {
        @Override
        public void run() {
            updatePhaseUi();
            if (!killed && (mode == MODE_ASK || (mode == MODE_CHAT && isSidebarChat(dbChatId)))) {
                main.postDelayed(this, 550L);
            }
        }
    };

    // ask
    private final FrameLayout askThumb;
    private final TextView askThumbLabel;
    private final TextView askMetaTitle;
    private final TextView askMetaSub;
    private final LinearLayout askStatusCard;
    private final TextView askStatusMain;
    private final TextView askStatusSub;
    private final ProgressBar askProgress;
    private final EditText askInput;
    private final TextView askSend;
    private String askBvid = "";
    private String askTitle = "";
    private String askFramePath = "";
    private String askFrameLabel = "";
    private double askSeconds = 0;
    private boolean askSubmitting = false;
    private String pendingAskQuestion = "";
    // Unified circled-frame handoff into the standard video AI ask tab.
    private boolean arAskPending;
    private String arAskBvid = "";
    private String arAskTitle = "";
    private double arAskSeconds = 0.0;
    private String arAskPath = "";
    private String arAskLabel = "";
    private boolean arAskFailed = false;
    private boolean statusUiDarkRemembered = false;

    // mode / animation
    private int mode = MODE_COLLAPSED;
    private boolean forcedDark = false;
    private GradientDrawable sheetBgDrawable;
    private View gripBarView;
    private final List<View> hairlines = new ArrayList<>();
    private final List<LinearLayout> shortcutItems = new ArrayList<>();
    private final List<ImageView> shortcutIcons = new ArrayList<>();
    private final List<TextView> shortcutLabels = new ArrayList<>();
    private FrostedInputBox chatInputBox;
    private View drawerBackdropSource;
    private boolean peekHidden = false;
    private boolean peekAllowedByHost = true;
    private boolean pipHidden = false;
    private boolean peekDragPreview = false;
    private int peekDragMode = MODE_COLLAPSED;
    private int peekDragBaseHeight = 0;
    private int peekDragMaxHeight = 0;
    private ValueAnimator sheetAnimator;
    private float scrimAlpha = 0f;
    private boolean chatRenderPending;
    private String pendingNewChatId = "";
    private boolean blurPausedForDrawer;
    private int overlayHeightCache = 0;

    private void setBlurPausedForDrawer(boolean paused) {
        // Keep the live sampling blur running while the frosted drawer animates.
        blurPausedForDrawer = paused;
    }

    void setDrawerBackdropSource(View view) {
        this.drawerBackdropSource = view;
        if (this.sheetBackdrop != null) {
            this.sheetBackdrop.setSource(view);
        }
        if (this.historyNewInputBox != null) {
            this.historyNewInputBox.setSource(view);
        }
        if (this.chatInputBox != null) {
            this.chatInputBox.setSource(view);
        }
        if (this.videoPanel != null) {
            this.videoPanel.setBackdropSource(view);
        }
    }

    private int drawerMuted() {
        return drawerMuted(isDark());
    }

    private int drawerMuted(boolean dark) {
        return dark ? 0xFFDCE0E8 : 0xFF2C3442;
    }

    private int drawerSubtle() {
        return drawerSubtle(isDark());
    }

    private int drawerSubtle(boolean dark) {
        return dark ? 0xFFC5CBD7 : 0xFF434D5E;
    }

    private int drawerHint() {
        return drawerHint(isDark());
    }

    private int drawerHint(boolean dark) {
        return dark ? 0xFFB6BECC : 0xFF5F6A7B;
    }

    ChatDrawerOverlay(Context context) {
        this(context, null, null);
    }

    ChatDrawerOverlay(Context context, AgentEngine engine, Host host) {
        super(context);
        this.context = context;
        this.engine = engine;
        this.host = host;
        this.navInset = navBarHeight(context);
        this.sheetBleed = Math.max(2, NativeTheme.dp(context, 6.0f));
        this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setClickable(false);
        setClipChildren(false);
        setClipToPadding(false);
        setBackgroundColor(0);

        this.scrim = new View(context);
        // No dim/background around the drawer; only an invisible tap-outside catcher.
        this.scrim.setBackgroundColor(0);
        this.scrim.setClickable(true);
        this.scrim.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                closeDrawer();
            }
        });
        this.scrim.setAlpha(0f);
        this.scrim.setVisibility(GONE);
        addView(this.scrim, new FrameLayout.LayoutParams(-1, -1));

        this.sheet = new DrawerSheet(context);
        GradientDrawable sheetBg = new GradientDrawable();
        this.sheetBgDrawable = sheetBg;
        sheetBg.setColor(NativeTheme.drawerSheet(context, isDark()));
        float radius = NativeTheme.dp(context, 18.0f);
        sheetBg.setCornerRadii(new float[]{radius, radius, radius, radius, 0f, 0f, 0f, 0f});
        this.sheet.setBackground(sheetBg);
        this.sheet.setElevation(0f);
        this.sheet.setClipChildren(true);
        this.sheet.setClipToPadding(true);
        this.sheet.setClipToOutline(true);
        addView(this.sheet, new FrameLayout.LayoutParams(-1, NativeTheme.dp(context, 62.0f), Gravity.BOTTOM));

        this.sheetBackdrop = new FrostedBackdropView(context);
        this.sheetBackdrop.setBlurRadiusDp(NativeTheme.DRAWER_BLUR_DP);
        this.sheetBackdrop.setGpuBlurEnabled(false);
        this.sheetBackdrop.setTint(NativeTheme.drawerTint(context, isDark()));
        this.sheet.addView(this.sheetBackdrop, new FrameLayout.LayoutParams(-1, -1));

        this.sheetContent = new LinearLayout(context);
        this.sheetContent.setOrientation(LinearLayout.VERTICAL);
        this.sheetContent.setPadding(0, 0, 0, navInset);
        this.sheet.addView(this.sheetContent, new FrameLayout.LayoutParams(-1, -1));

        FrameLayout gripWrap = new FrameLayout(context);
        View grip = new View(context);
        this.gripBarView = grip;
        grip.setBackground(NativeTheme.rounded(isDark() ? 0x40FFFFFF : 0x2E111827, NativeTheme.dp(context, 2.0f)));
        FrameLayout.LayoutParams gripLp = new FrameLayout.LayoutParams(NativeTheme.dp(context, 64.0f), NativeTheme.dp(context, 4.5f), Gravity.CENTER);
        gripWrap.addView(grip, gripLp);
        this.sheetContent.addView(gripWrap, new LinearLayout.LayoutParams(-1, NativeTheme.dp(context, 28.0f)));

        // Peek and expanded panels share one overlay body so the collapsed tab bar
        // can cross-fade in place with the outgoing panel while the sheet resizes.
        this.body = new FrameLayout(context);
        this.body.setClipChildren(true);
        this.sheetContent.addView(this.body, new LinearLayout.LayoutParams(-1, 0, 1f));

        this.peekSlot = new FrameLayout(context);
        this.peekSlot.setClipChildren(false);
        this.body.addView(this.peekSlot, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        this.panelHost = new FrameLayout(context);
        this.panelHost.setClipChildren(true);
        this.body.addView(this.panelHost, new FrameLayout.LayoutParams(-1, -1));

        this.historyPanel = buildHistoryPanel();
        this.historyPanel.setVisibility(GONE);
        this.panelHost.addView(this.historyPanel, new FrameLayout.LayoutParams(-1, -1));

        this.chatPanel = buildChatPanel();
        this.chatPanel.setVisibility(GONE);
        this.panelHost.addView(this.chatPanel, new FrameLayout.LayoutParams(-1, -1));

        this.favoritesPanel = buildFavoritesPanel();
        this.favoritesPanel.setVisibility(GONE);
        this.panelHost.addView(this.favoritesPanel, new FrameLayout.LayoutParams(-1, -1));

        // ask panel
        this.askPanel = new LinearLayout(context);
        this.askPanel.setOrientation(LinearLayout.VERTICAL);
        this.askPanel.setVisibility(GONE);
        this.askPanel.setPadding(0, 0, 0, 0);
        this.panelHost.addView(this.askPanel, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout askHead = new LinearLayout(context);
        askHead.setOrientation(LinearLayout.HORIZONTAL);
        askHead.setGravity(Gravity.CENTER_VERTICAL);
        askHead.setPadding(dp(17), dp(2), dp(17), dp(8));
        TextView askTitleView = new TextView(context);
        askTitleView.setText("问画面");
        askTitleView.setTextColor(NativeTheme.foreground(context, isDark()));
        askTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        askTitleView.setTypeface(NativeTheme.titleTypeface());
        askHead.addView(askTitleView, new LinearLayout.LayoutParams(0, -2, 1f));
        this.askHeader = askHead;
        this.askPanel.addView(askHead, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout attachRow = new LinearLayout(context);
        attachRow.setOrientation(LinearLayout.HORIZONTAL);
        attachRow.setGravity(Gravity.CENTER_VERTICAL);
        attachRow.setPadding(dp(8), dp(8), dp(8), dp(8));
        GradientDrawable attachBg = NativeTheme.rounded(NativeTheme.card(context, isDark()), dp(15));
        attachBg.setStroke(Math.max(1, dp(0.7f)), NativeTheme.hairline(context, isDark()));
        attachRow.setBackground(attachBg);
        LinearLayout.LayoutParams attachParams = new LinearLayout.LayoutParams(-1, -2);
        attachParams.leftMargin = dp(16);
        attachParams.rightMargin = dp(16);
        attachParams.topMargin = dp(2);
        this.askPanel.addView(attachRow, attachParams);

        this.askThumb = new FrameLayout(context);
        GradientDrawable thumbBg = NativeTheme.rounded(isDark() ? 0xFF24262D : 0xFFEDE8DF, dp(10));
        this.askThumb.setBackground(thumbBg);
        this.askThumb.setClipToOutline(true);
        attachRow.addView(this.askThumb, new LinearLayout.LayoutParams(dp(104), dp(48)));
        this.askThumbLabel = new TextView(context);
        this.askThumbLabel.setText("截取中…");
        this.askThumbLabel.setTextColor(drawerMuted());
        this.askThumbLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        this.askThumbLabel.setGravity(Gravity.CENTER);
        this.askThumb.addView(this.askThumbLabel, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout attachMeta = new LinearLayout(context);
        attachMeta.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(0, -2, 1f);
        metaLp.leftMargin = dp(10);
        attachRow.addView(attachMeta, metaLp);
        this.askMetaTitle = new TextView(context);
        this.askMetaTitle.setTextColor(NativeTheme.foreground(context, isDark()));
        this.askMetaTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        this.askMetaTitle.setTypeface(NativeTheme.titleTypeface());
        this.askMetaTitle.setMaxLines(1);
        this.askMetaTitle.setEllipsize(TextUtils.TruncateAt.END);
        attachMeta.addView(this.askMetaTitle, new LinearLayout.LayoutParams(-1, -2));
        this.askMetaSub = new TextView(context);
        this.askMetaSub.setTextColor(drawerMuted());
        this.askMetaSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        this.askMetaSub.setLineSpacing(dp(1f), 1.2f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-1, -2);
        subLp.topMargin = dp(3);
        attachMeta.addView(this.askMetaSub, subLp);

        this.askStatusCard = new LinearLayout(context);
        this.askStatusCard.setOrientation(LinearLayout.VERTICAL);
        applyAccentCard(askStatusCard);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(-1, -2);
        statusLp.leftMargin = dp(16);
        statusLp.rightMargin = dp(16);
        statusLp.topMargin = dp(10);
        this.askPanel.addView(this.askStatusCard, statusLp);
        this.askStatusCard.setPadding(dp(12), dp(10), dp(12), dp(10));

        this.askStatusMain = new TextView(context);
        this.askStatusMain.setTextColor(accent());
        this.askStatusMain.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        this.askStatusMain.setTypeface(NativeTheme.titleTypeface());
        this.askStatusCard.addView(this.askStatusMain, new LinearLayout.LayoutParams(-1, -2));
        this.askStatusSub = new TextView(context);
        this.askStatusSub.setTextColor(isDark() ? 0xFFFFC4D5 : 0xFFB84A6B);
        this.askStatusSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        this.askStatusSub.setLineSpacing(dp(1f), 1.3f);
        LinearLayout.LayoutParams statusSubLp = new LinearLayout.LayoutParams(-1, -2);
        statusSubLp.topMargin = dp(3);
        this.askStatusCard.addView(this.askStatusSub, statusSubLp);
        this.askProgress = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        this.askProgress.setMax(100);
        this.askProgress.setProgressTintList(android.content.res.ColorStateList.valueOf(accent()));
        this.askProgress.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(isDark() ? 0x33FB7299 : 0x22FB7299));
        LinearLayout.LayoutParams progLp = new LinearLayout.LayoutParams(-1, dp(4));
        progLp.topMargin = dp(8);
        this.askStatusCard.addView(this.askProgress, progLp);

        LinearLayout askChips = new LinearLayout(context);
        askChips.setOrientation(LinearLayout.HORIZONTAL);
        askChips.setPadding(dp(16), dp(11), dp(16), 0);
        String[] quickAsks = new String[]{"解释这里", "这是什么", "和视频的关系"};
        for (int i = 0; i < quickAsks.length; i += 1) {
            final String q = quickAsks[i];
            TextView chip = new TextView(context);
            chip.setText(q);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            chip.setTypeface(NativeTheme.bodyTypeface());
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(12), 0, dp(12), 0);
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(-2, dp(30));
            if (i > 0) cLp.leftMargin = dp(7);
            if (i == 0) {
                GradientDrawable bg = NativeTheme.rounded(isDark() ? SOFT_DARK : SOFT_LIGHT, dp(15));
                bg.setStroke(Math.max(1, dp(0.7f)), isDark() ? 0x55FB7299 : 0x33FB7299);
                chip.setBackground(bg);
                chip.setTextColor(accent());
                chip.setTypeface(NativeTheme.titleTypeface());
            } else {
                GradientDrawable bg = NativeTheme.rounded(NativeTheme.card(context, isDark()), dp(15));
                bg.setStroke(Math.max(1, dp(0.7f)), NativeTheme.hairline(context, isDark()));
                chip.setBackground(bg);
                chip.setTextColor(drawerMuted());
            }
            chip.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    Haptics.tap(v);
                    submitAsk(q);
                }
            });
            askChips.addView(chip, cLp);
        }
        this.askPanel.addView(askChips, new LinearLayout.LayoutParams(-1, -2));

        View askSpacer = new View(context);
        this.askPanel.addView(askSpacer, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout askFoot = new LinearLayout(context);
        askFoot.setOrientation(LinearLayout.VERTICAL);
        askFoot.setPadding(dp(16), dp(8), dp(16), dp(12));
        GradientDrawable footBg = new GradientDrawable();
        footBg.setColor(NativeTheme.card(context, isDark()));
        this.askPanel.addView(askFoot, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout askInputRow = new LinearLayout(context);
        askInputRow.setOrientation(LinearLayout.HORIZONTAL);
        askInputRow.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable inputBg = NativeTheme.rounded(0, dp(FrostedInputBox.RADIUS_DP));
        inputBg.setStroke(Math.max(1, dp(0.8f)), NativeTheme.hairline(context, isDark()));
        askInputRow.setBackground(inputBg);
        askInputRow.setPadding(dp(14), 0, dp(5), 0);
        this.askInput = new EditText(context);
        this.askInput.setBackgroundColor(0);
        this.askInput.setTextColor(NativeTheme.foreground(context, isDark()));
        this.askInput.setHintTextColor(drawerHint());
        this.askInput.setHint("问这个画面的什么？");
        this.askInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        this.askInput.setSingleLine(true);
        this.askInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
        this.askInput.setPadding(0, 0, 0, 0);
        askInputRow.addView(this.askInput, new LinearLayout.LayoutParams(0, dp(42), 1f));
        this.askSend = new TextView(context);
        this.askSend.setText("↑");
        this.askSend.setTextColor(0xFFFFFFFF);
        this.askSend.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        this.askSend.setTypeface(NativeTheme.titleTypeface());
        this.askSend.setGravity(Gravity.CENTER);
        this.askSend.setBackground(NativeTheme.circle(accent()));
        this.askSend.setContentDescription("发送提问");
        this.askSend.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                String q = askInput.getText() == null ? "" : askInput.getText().toString().trim();
                submitAsk(q.isEmpty() ? "解释我圈出的画面" : q);
            }
        });
        askInputRow.addView(this.askSend, new LinearLayout.LayoutParams(dp(32), dp(32)));
        askFoot.addView(askInputRow, new LinearLayout.LayoutParams(-1, -2));
        TextView askTip = new TextView(context);
        askTip.setText("不用等速览和分析完成，提问会立刻处理；分析完成后上下文自动补全");
        askTip.setTextColor(drawerSubtle());
        askTip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.6f);
        askTip.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tipLp = new LinearLayout.LayoutParams(-1, -2);
        tipLp.topMargin = dp(7);
        askFoot.addView(askTip, tipLp);

        // video-scoped AI window: 速览 / 分析 / 时间轴 / 提问
        this.videoPanel = new VideoAiPanel(context, new VideoAiPanel.Callbacks() {
            @Override
            public AgentEngine engine() {
                if (ChatDrawerOverlay.this.engine != null) return ChatDrawerOverlay.this.engine;
                return lazyEngine();
            }

            @Override
            public void onCloseRequested() {
                closeDrawer();
            }

            @Override
            public void onSeekRequested(String bvid, double seconds) {
                if (context instanceof MainActivity && ((MainActivity) context).seekVideoFromDrawer(bvid, seconds)) {
                    return;
                }
                if (host != null) host.seekVideo(bvid, seconds);
            }

            @Override
            public boolean canSeek(String bvid) {
                return host != null && bvid != null && !bvid.isEmpty() && bvid.equals(host.currentVideoBvid());
            }

            @Override
            public double currentPlaybackSeconds() {
                if (context instanceof MainActivity) {
                    return ((MainActivity) context).currentPlaybackSeconds();
                }
                return -1.0;
            }

            @Override
            public void onOpenVideo(VideoItem item) {
                if (item == null || item.bvid == null || item.bvid.trim().isEmpty()) return;
                if (host != null && host.onOpenVideo(item)) return;
                openVideo(item.bvid.trim(), item.title == null ? "" : item.title,
                    item.pic == null ? "" : item.pic, -1);
            }

            @Override
            public void onAskFrameRemoved() {
                discardArAskFrame();
            }

            @Override
            public VideoItem cachedVideo(String bvid) {
                return bvid == null ? null : videoCardCache.get(bvid);
            }

            @Override
            public void requestVideo(String bvid, MarkdownRenderer.VideoCardCallback callback) {
                requestVideoCard(bvid, callback);
            }
        });
        this.videoPanel.setVisibility(GONE);
        this.panelHost.addView(this.videoPanel, new FrameLayout.LayoutParams(-1, -1));

        updateSheetHeightInstant(peekHeight());
    }

    // ------------------------------------------------------------------ setup

    void setEngine(AgentEngine value) {
        this.engine = value;
        if (value != null && historyList != null) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    if (!killed && engine != null) refreshHistory(false);
                }
            });
        }
    }

    void setHost(Host value) {
        if (this.host != value) this.suppressedOpenState = null;
        this.host = value;
        applyBackdropStyle();
    }

    /** Drop any pending restore of a drawer that was hidden by a fullscreen/landscape video. */
    void clearSuppressedRestore() {
        this.suppressedOpenState = null;
    }

    void setFavoritesSource(FavoritesSource value) {
        this.favoritesSource = value;
    }

    void setPromptContext(PromptContext value) {
        this.promptContext = value;
        if (historyCategory == HISTORY_CATEGORY_NEW) {
            refreshNewQuestionContext();
        }
    }

    protected boolean hasFavoritesSource() {
        return this.favoritesSource != null;
    }

    void setPeekView(View view) {
        setPeekView(view, false);
    }

    /**
     * Swap the collapsed peek content. When [animate] is set the old and new
     * peek views cross-fade while the sheet height eases to the new content, so
     * page/tab switches change the drawer instead of closing and reopening it.
     */
    void setPeekView(View view, boolean animate) {
        final View previous = this.peekView;
        if (previous == view) {
            restorePeekSlotLayout();
            return;
        }
        if (this.peekSwapAnimator != null) {
            this.peekSwapAnimator.cancel();
            this.peekSwapAnimator = null;
        }
        for (int i = this.peekSlot.getChildCount() - 1; i >= 0; i -= 1) {
            View child = this.peekSlot.getChildAt(i);
            if (child != previous) this.peekSlot.removeViewAt(i);
        }
        if (previous != null) {
            previous.setAlpha(1f);
            previous.setTranslationY(0f);
        }
        if (view == null) {
            this.peekView = null;
            this.peekContentHeight = -1;
            if (previous != null && previous.getParent() == this.peekSlot) this.peekSlot.removeView(previous);
            restorePeekSlotLayout();
            return;
        }
        ViewParent parent = view.getParent();
        if (parent instanceof ViewGroup) ((ViewGroup) parent).removeView(view);
        final int oldHeight = peekHeightFor(previous);
        final int newContentHeight = measurePeekContentHeight(view);
        final int newHeight = NativeTheme.dp(context, 28.0f) + navInset + newContentHeight;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2);
        boolean canAnimate = animate && previous != null && previous.getParent() == this.peekSlot
            && mode == MODE_COLLAPSED && sheet.getVisibility() == VISIBLE && getWidth() > 0
            && sheetAnimator == null;
        if (!canAnimate) {
            if (previous != null && previous.getParent() == this.peekSlot) this.peekSlot.removeView(previous);
            this.peekView = view;
            this.peekContentHeight = newContentHeight;
            restorePeekSlotLayout();
            this.peekSlot.addView(view, lp);
            this.peekSlot.post(new Runnable() {
                @Override
                public void run() {
                    if (!killed && mode == MODE_COLLAPSED && sheet.getVisibility() == VISIBLE && sheetAnimator == null) {
                        updateSheetHeightInstant(peekHeight());
                    }
                }
            });
            return;
        }
        view.setAlpha(0f);
        view.setTranslationY(dp(5f));
        this.peekSlot.addView(view, lp);
        this.peekView = view;
        this.peekContentHeight = newContentHeight;
        restorePeekSlotLayout();
        final float shift = dp(6f);
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(230L);
        animator.setInterpolator(DrawerMotion.easeOut());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = ((Float) animation.getAnimatedValue()).floatValue();
                previous.setAlpha(1f - t);
                previous.setTranslationY(-shift * t);
                view.setAlpha(t);
                view.setTranslationY(shift * (1f - t));
                if (mode == MODE_COLLAPSED && sheet.getVisibility() == VISIBLE) {
                    applySheetHeight(Math.round(oldHeight + (newHeight - oldHeight) * t));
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
                if (peekSwapAnimator == animation) peekSwapAnimator = null;
                if (cancelled) return;
                if (previous.getParent() == peekSlot) peekSlot.removeView(previous);
                view.setAlpha(1f);
                view.setTranslationY(0f);
                if (!killed && mode == MODE_COLLAPSED && sheet.getVisibility() == VISIBLE && sheetAnimator == null) {
                    applySheetHeight(newHeight);
                }
                updateShadowForSheet();
            }
        });
        this.peekSwapAnimator = animator;
        animator.start();
    }

    /** Reset host-driven peek suppression before swapping back to the home peek. */
    void prepareHomePeekRestore() {
        this.peekHidden = false;
        this.peekAllowedByHost = true;
        this.suppressedOpenState = null;
    }

    void syncPeekAfterViewSwap(boolean animate) {
        updatePeekVisibility(animate);
    }

    /** Whole bottom drawer surface (grip + peek + nav inset), used by page tours. */
    View getDrawerAnchor() {
        return sheet;
    }

    View currentPeekView() {
        return peekView;
    }

    void setPeekAllowed(boolean allowed) {
        setPeekAllowed(allowed, true);
    }

    void setPeekAllowed(boolean allowed, boolean animate) {
        this.peekAllowedByHost = allowed;
        updatePeekVisibility(animate);
    }

    void setPeekHidden(boolean hidden) {
        this.peekHidden = hidden;
        updatePeekVisibility(true);
    }

    /**
     * PiP playback must show only the video. While pinned the shared drawer is
     * hidden and must not re-show itself from delayed peek/animation callbacks.
     */
    void setPipHidden(boolean hidden) {
        if (this.pipHidden == hidden) return;
        this.pipHidden = hidden;
        if (hidden) {
            if (sheetAnimator != null) {
                ValueAnimator animator = sheetAnimator;
                sheetAnimator = null;
                animator.cancel();
                sheet.setLayerType(View.LAYER_TYPE_NONE, null);
                setBlurPausedForDrawer(false);
            }
            setVisibility(GONE);
            return;
        }
        boolean allowed = peekAllowedByHost && !peekHidden && pipCanRestoreVisibility();
        if (allowed) {
            if (getVisibility() != VISIBLE) setVisibility(VISIBLE);
            updatePeekVisibility(false);
        }
    }

    boolean isPipHidden() {
        return this.pipHidden;
    }

    /** GlassTabBarView overrides this so a home-hidden drawer stays hidden after PiP. */
    boolean pipCanRestoreVisibility() {
        return true;
    }

    private void updatePeekVisibility(boolean animate) {
        if (this.pipHidden) return;
        boolean visible = peekAllowedByHost && !peekHidden;
        if (!visible && (isExpandedMode(mode) || peekDragPreview)) {
            // Entering fullscreen/landscape hides the expanded drawer immediately so it
            // never stretches over the video. Remember where the user was so returning
            // to the half-screen video can reopen the same panel in place.
            if (isExpandedMode(mode)) {
                OpenState snapshot = captureOpenState();
                if (snapshot != null) this.suppressedOpenState = snapshot;
            }
            if (sheetAnimator != null) {
                sheetAnimator.cancel();
                sheetAnimator = null;
            }
            abortPeekDragPreview();
            setMode(MODE_HIDDEN, false);
            return;
        }
        if (mode != MODE_COLLAPSED && mode != MODE_HIDDEN) return;
        // A close animation owns sheet height/translation until it settles on the
        // peek; resizing or sliding the sheet here would cancel that end action and
        // leave the expanded panel stuck at peek height. When the host suppresses
        // the peek (fullscreen/landscape video), cancel that animation so the peek
        // can never stay stuck over the video.
        if (mode == MODE_COLLAPSED && sheetAnimator != null) {
            if (visible) return;
            ValueAnimator animator = sheetAnimator;
            sheetAnimator = null;
            animator.cancel();
            sheet.setLayerType(View.LAYER_TYPE_NONE, null);
            setBlurPausedForDrawer(false);
        }
        if (visible) {
            if (getVisibility() != VISIBLE) setVisibility(VISIBLE);
            if (suppressedOpenState != null && mode == MODE_HIDDEN) {
                OpenState restore = suppressedOpenState;
                suppressedOpenState = null;
                restoreOpenStateImmediate(restore);
                return;
            }
            if (mode == MODE_HIDDEN) {
                setMode(MODE_COLLAPSED, animate);
            } else if (sheet.getTranslationY() > 0.5f || sheet.getAlpha() < 0.999f) {
                animatePeekSettleVisible();
            } else if (peekSwapAnimator == null) {
                updateSheetHeightInstant(peekHeight());
            }
        } else if (mode == MODE_COLLAPSED) {
            setMode(MODE_HIDDEN, animate);
        }
    }

    /**
     * Follow a fullscreen video gesture/animation: 0 shows the collapsed peek,
     * 1 hides it completely below the screen. The drawer stays visually locked to
     * the moving video stage instead of snapping at the end of the transition.
     */
    void setStageHiddenFraction(float hiddenFraction) {
        if (mode != MODE_COLLAPSED && mode != MODE_HIDDEN) return;
        float f = Math.max(0f, Math.min(1f, hiddenFraction));
        if (sheetAnimator != null) {
            sheetAnimator.cancel();
            sheetAnimator = null;
        }
        if (f < 0.999f) {
            if (mode != MODE_COLLAPSED) {
                mode = MODE_COLLAPSED;
                applyModePanels(MODE_COLLAPSED);
                scrimAlpha = 0f;
                scrim.setAlpha(0f);
                scrim.setVisibility(GONE);
            }
            int h = peekHeight();
            applySheetHeight(h);
            sheet.setVisibility(VISIBLE);
            sheet.setTranslationY(h * f);
            sheet.setAlpha(1f - f * 0.85f);
            updateShadowForSheet();
        } else {
            if (mode != MODE_HIDDEN) {
                mode = MODE_HIDDEN;
                applyModePanels(MODE_HIDDEN);
                applySheetHeight(0);
            }
            sheet.setVisibility(GONE);
            sheet.setAlpha(1f);
            sheet.setTranslationY(0f);
            scrimAlpha = 0f;
            scrim.setAlpha(0f);
            scrim.setVisibility(GONE);
            updateShadowForSheet();
        }
    }

    private void animatePeekSlide(final float fromY, final float toY, final float fromAlpha, final float toAlpha,
                                  long duration, final Runnable endAction) {
        if (sheetAnimator != null) {
            sheetAnimator.cancel();
            sheetAnimator = null;
        }
        setBlurPausedForDrawer(true);
        sheetAnimator = ValueAnimator.ofFloat(0f, 1f);
        sheetAnimator.setDuration(Math.max(80L, duration));
        sheetAnimator.setInterpolator(DrawerMotion.easeOut());
        sheetAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = ((Float) animation.getAnimatedValue()).floatValue();
                sheet.setTranslationY(fromY + (toY - fromY) * t);
                sheet.setAlpha(fromAlpha + (toAlpha - fromAlpha) * t);
                updateShadowForSheet();
            }
        });
        sheetAnimator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (sheetAnimator == animation) {
                    sheetAnimator = null;
                    if (!isExpandedMode(mode)) setBlurPausedForDrawer(false);
                }
                if (!cancelled && endAction != null) endAction.run();
            }
        });
        sheetAnimator.start();
    }

    private void animatePeekSettleVisible() {
        final int h = peekHeight();
        applySheetHeight(h);
        sheet.setVisibility(VISIBLE);
        float startY = Math.max(0f, Math.min(h, sheet.getTranslationY()));
        float startAlpha = Math.max(0f, Math.min(1f, sheet.getAlpha()));
        float fraction = Math.max(startY / Math.max(1f, h), 1f - startAlpha);
        animatePeekSlide(startY, 0f, startAlpha, 1f, DrawerMotion.settleDuration(fraction),
            new Runnable() {
                @Override
                public void run() {
                    sheet.setTranslationY(0f);
                    sheet.setAlpha(1f);
                    updateShadowForSheet();
                }
            });
    }

    int getMode() {
        return mode;
    }

    boolean isExpanded() {
        return mode == MODE_HISTORY || mode == MODE_CHAT || mode == MODE_ASK || mode == MODE_VIDEO
            || mode == MODE_FAVORITES;
    }

    boolean isCollapsedPeek() {
        return mode == MODE_COLLAPSED;
    }

    int peekHeightPx() {
        return peekHeight();
    }

    // ------------------------------------------------------------------ panels

    private LinearLayout buildHistoryPanel() {
        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);

        panel.addView(buildHistoryShortcutRow(), new LinearLayout.LayoutParams(-1, -2));
        panel.addView(hairline(), new LinearLayout.LayoutParams(-1, 1));

        this.historyTabWrap = new FrameLayout(context);
        this.historyTabWrap.setPadding(dp(13), dp(13), dp(13), dp(13));
        this.historyTabIndicator = new View(context);
        GradientDrawable indicatorBg = NativeTheme.rounded(NativeTheme.tabPill(context, isDark()), dp(10));
        this.historyTabIndicator.setBackground(indicatorBg);
        this.historyTabWrap.addView(this.historyTabIndicator,
            new FrameLayout.LayoutParams(0, dp(42), Gravity.TOP | Gravity.START));
        LinearLayout categoryTabs = new LinearLayout(context);
        categoryTabs.setOrientation(LinearLayout.HORIZONTAL);
        this.historyTabVideo = historyCategoryTab("视频", HISTORY_CATEGORY_VIDEO);
        this.historyTabNew = historyCategoryTab("新建", HISTORY_CATEGORY_NEW);
        this.historyTabNew.setContentDescription("新建对话");
        this.historyTabChat = historyCategoryTab("对话历史", HISTORY_CATEGORY_CHAT);
        LinearLayout.LayoutParams videoTabLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        videoTabLp.leftMargin = dp(3);
        videoTabLp.rightMargin = dp(3);
        categoryTabs.addView(this.historyTabVideo, videoTabLp);
        LinearLayout.LayoutParams newTabLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        newTabLp.leftMargin = dp(3);
        newTabLp.rightMargin = dp(3);
        categoryTabs.addView(this.historyTabNew, newTabLp);
        LinearLayout.LayoutParams chatTabLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        chatTabLp.leftMargin = dp(3);
        chatTabLp.rightMargin = dp(3);
        categoryTabs.addView(this.historyTabChat, chatTabLp);
        this.historyTabWrap.addView(categoryTabs, new FrameLayout.LayoutParams(-1, dp(42)));
        this.historyTabWrap.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if ((right - left) != (oldRight - oldLeft)) positionHistoryIndicator(false);
            }
        });
        this.historyHeader = this.historyTabWrap;
        panel.addView(this.historyTabWrap, new LinearLayout.LayoutParams(-1, -2));

        panel.addView(hairline(), new LinearLayout.LayoutParams(-1, 1));

        this.historyNewWrap = buildNewQuestionPanel();
        this.historyNewWrap.setVisibility(GONE);
        panel.addView(this.historyNewWrap, new LinearLayout.LayoutParams(-1, 0, 1f));

        this.historyList = new RecyclerView(context);
        this.historyList.setLayoutManager(new LinearLayoutManager(context));
        this.historyList.setHasFixedSize(true);
        this.historyList.setItemViewCacheSize(20);
        this.historyList.setItemAnimator(null);
        this.historyList.setVerticalScrollBarEnabled(false);
        this.historyList.setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
        this.historyList.setClipToPadding(false);
        this.historyList.setPadding(dp(10), dp(6), dp(10), dp(4));
        this.historyAdapter = new HistoryAdapter();
        this.historyList.setAdapter(this.historyAdapter);
        this.historyList.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                if (dy <= 0) return;
                LinearLayoutManager lm = (LinearLayoutManager) historyList.getLayoutManager();
                if (lm == null) return;
                int last = lm.findLastVisibleItemPosition();
                if (last >= historyChats.size() - 4) scheduleHistoryPage();
            }

            @Override
            public void onScrollStateChanged(RecyclerView recyclerView, int newState) {
                historyScrolling = newState != RecyclerView.SCROLL_STATE_IDLE;
                if (!historyScrolling && historyCoverDeferred) {
                    historyCoverDeferred = false;
                    if (historyAdapter != null) historyAdapter.notifyDataSetChanged();
                }
            }
        });
        panel.addView(this.historyList, new LinearLayout.LayoutParams(-1, 0, 1f));

        this.historyHint = new TextView(context);
        this.historyHint.setText("下滑标题栏收起 · 点击任意对话直接展开");
        this.historyHint.setTextColor(drawerHint());
        this.historyHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        this.historyHint.setGravity(Gravity.CENTER);
        this.historyHint.setPadding(0, dp(7), 0, dp(11));
        panel.addView(this.historyHint, new LinearLayout.LayoutParams(-1, -2));
        updateHistoryCategoryTabs();
        return panel;
    }

    private FrameLayout buildNewQuestionPanel() {
        FrameLayout wrap = new FrameLayout(context);
        wrap.setClipChildren(false);

        this.historyNewPresetsHost = new LinearLayout(context);
        this.historyNewPresetsHost.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams presetsLp = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        presetsLp.leftMargin = dp(22);
        presetsLp.rightMargin = dp(22);
        presetsLp.bottomMargin = dp(66);
        wrap.addView(this.historyNewPresetsHost, presetsLp);

        FrostedInputBox inputBox = new FrostedInputBox(context, drawerBackdropSource, isDark());
        this.historyNewInputBox = inputBox;
        LinearLayout inputWrap = inputBox.row;
        inputWrap.setPadding(dp(14), dp(2), dp(8), dp(2));

        this.historyNewInput = new EditText(context);
        this.historyNewInput.setBackgroundColor(0);
        this.historyNewInput.setTextColor(NativeTheme.foreground(context, isDark()));
        this.historyNewInput.setHintTextColor(drawerHint());
        this.historyNewInput.setHint(this.historyNewHintText);
        this.historyNewInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        this.historyNewInput.setTypeface(NativeTheme.bodyTypeface());
        this.historyNewInput.setSingleLine(false);
        this.historyNewInput.setMaxLines(2);
        this.historyNewInput.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        this.historyNewInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT
            | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        this.historyNewInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
        this.historyNewInput.setPadding(0, 0, 0, 0);
        this.historyNewInput.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEND
                    || actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                    submitNewQuestion(historyNewInput.getText() == null ? "" : historyNewInput.getText().toString());
                    return true;
                }
                return false;
            }
        });
        inputWrap.addView(this.historyNewInput, new LinearLayout.LayoutParams(0, -1, 1f));

        this.historyNewSend = new TextView(context);
        this.historyNewSend.setText("↑");
        this.historyNewSend.setTextColor(0xFFFFFFFF);
        this.historyNewSend.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        this.historyNewSend.setTypeface(NativeTheme.titleTypeface());
        this.historyNewSend.setGravity(Gravity.CENTER);
        this.historyNewSend.setBackground(NativeTheme.circle(accent()));
        this.historyNewSend.setContentDescription("开始提问");
        this.historyNewSend.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                submitNewQuestion(historyNewInput.getText() == null ? "" : historyNewInput.getText().toString());
            }
        });
        inputWrap.addView(this.historyNewSend, new LinearLayout.LayoutParams(dp(38), dp(38)));

        FrameLayout.LayoutParams inputLp = new FrameLayout.LayoutParams(-1, dp(FrostedInputBox.HEIGHT_DP), Gravity.BOTTOM);
        inputLp.leftMargin = dp(18);
        inputLp.rightMargin = dp(18);
        inputLp.bottomMargin = dp(14);
        wrap.addView(inputBox.frame, inputLp);
        return wrap;
    }

    private void refreshNewQuestionContext() {
        if (this.historyNewInput == null) return;
        String key = this.promptContext == null ? "" : this.promptContext.pageKey();
        if (key == null) key = "";
        String hint;
        String[] prompts;
        if ("dynamic".equals(key)) {
            hint = "例如：总结今天关注的动态…";
            prompts = new String[]{"总结今天关注的动态", "看看关注 UP 主的新投稿", "有没有值得点进去的动态", "帮我筛选关注列表里的热门内容"};
        } else if ("favorites".equals(key)) {
            hint = "例如：整理一下我的收藏夹…";
            prompts = new String[]{"整理一下我的收藏夹", "从收藏夹里推荐几支视频", "找出收藏夹里没看过的视频", "帮我新建一个收藏夹"};
        } else if ("messages_dm".equals(key) || "messages".equals(key)) {
            hint = "例如：总结一下未读私信…";
            prompts = new String[]{"总结一下未读私信", "最近谁给我发过私信", "帮我起草一条私信回复", "查看最近的私信会话"};
        } else if ("messages_notice".equals(key)) {
            hint = "例如：总结一下最近的通知…";
            prompts = new String[]{"总结一下最近的通知", "看看最近谁点赞或回复了我", "有没有 @ 我的重要消息", "帮我筛选需要回复的通知"};
        } else if ("settings".equals(key)) {
            hint = "例如：检查模型服务配置或播放设置…";
            prompts = new String[]{"检查当前模型服务配置", "播放清晰度和音效怎么搭配", "推荐适合日常的弹幕设置", "解释不同推荐来源的区别"};
        } else if ("player".equals(key)) {
            hint = "例如：总结当前视频的内容…";
            prompts = new String[]{"总结当前视频的内容", "推荐和当前视频类似的视频", "找这个 UP 主的其他视频", "解释视频里的关键词"};
        } else if ("recommend".equals(key) || "douyin".equals(key)) {
            hint = "例如：推荐几支符合我口味的视频…";
            prompts = new String[]{"根据我的口味推荐几支视频", "从首页推荐里挑 3 个值得看的视频", "找几条最近热门的科技视频", "总结一下今天首页的热门内容"};
        } else {
            hint = "输入你想问的问题…";
            prompts = new String[]{"推荐几支好视频", "总结我最近看过的内容", "搜索一个感兴趣的话题", "看看我的收藏夹"};
        }
        this.historyNewHintText = hint;
        this.historyNewPrompts = prompts;
        if (this.historyNewInput.getText() == null || this.historyNewInput.getText().length() == 0) {
            this.historyNewInput.setHint(hint);
        }
        buildNewQuestionPresets();
    }

    private void buildNewQuestionPresets() {
        if (this.historyNewPresetsHost == null) return;
        this.historyNewPresetsHost.removeAllViews();
        this.historyNewPresetsHost.addView(buildNewQuestionHeader(),
            new LinearLayout.LayoutParams(-1, -2));
        String[] prompts = this.historyNewPrompts == null ? new String[0] : this.historyNewPrompts;
        boolean dark = isDark();
        for (int index = 0; index < prompts.length; index += 1) {
            final String prompt = prompts[index];
            TextView chip = new TextView(context);
            chip.setText(prompt);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            chip.setTypeface(NativeTheme.bodyTypeface());
            chip.setTextColor(drawerMuted());
            chip.setMaxLines(2);
            chip.setEllipsize(TextUtils.TruncateAt.END);
            chip.setGravity(Gravity.CENTER);
            chip.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
            chip.setMinHeight(dp(48));
            chip.setPadding(dp(14), dp(10), dp(14), dp(10));
            GradientDrawable bg = NativeTheme.rounded(dark ? 0x14FFFFFF : 0x0B111827, dp(10));
            bg.setStroke(Math.max(1, dp(0.5f)), NativeTheme.hairline(context, dark));
            chip.setBackground(bg);
            chip.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    Haptics.tap(v);
                    submitNewQuestion(prompt);
                }
            });
            LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(-1, -2);
            chipLp.topMargin = dp(index == 0 ? 14 : 8);
            this.historyNewPresetsHost.addView(chip, chipLp);
        }
    }

    /** Same concise heading structure as the video ask tab, above home new-chat recommendations. */
    private View buildNewQuestionHeader() {
        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);

        TextView kicker = new TextView(context);
        kicker.setText("✦ 提问");
        kicker.setTextColor(accent());
        kicker.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        kicker.setTypeface(NativeTheme.titleTypeface());
        wrap.addView(kicker, new LinearLayout.LayoutParams(-1, -2));

        TextView title = new TextView(context);
        title.setText("向 AI 提问");
        title.setTextColor(NativeTheme.foreground(context, isDark()));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        title.setTypeface(NativeTheme.titleTypeface());
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(-1, -2);
        titleLp.topMargin = dp(7);
        wrap.addView(title, titleLp);

        TextView desc = new TextView(context);
        desc.setText("直接输入问题，也可以点下面的推荐快速开始。");
        desc.setTextColor(drawerMuted());
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        desc.setTypeface(NativeTheme.bodyTypeface());
        desc.setLineSpacing(dp(2f), 1.35f);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(-1, -2);
        descLp.topMargin = dp(6);
        wrap.addView(desc, descLp);
        return wrap;
    }

    private boolean prepareFreshChat() {
        if (engine == null) engine = lazyEngine();
        if (engine == null) return false;
        if (engine.isBusy()) {
            Toast.makeText(context, "AI 正在回复，等它说完", Toast.LENGTH_SHORT).show();
            return false;
        }
        if (!ProviderStore.hasUsableConfig(context)) {
            Toast.makeText(context, "需要先在 Agent 设置里配置模型服务", Toast.LENGTH_SHORT).show();
            return false;
        }
        engine.newChat();
        AgentModels.Snapshot snap = engine.snapshot();
        pendingNewChatId = snap == null || snap.chatId == null ? "" : snap.chatId;
        desiredChatId = "";
        dbChatId = "";
        dbRevision = 0L;
        dbOrder.clear();
        dbSteps.clear();
        dbMeta = null;
        dbMetaSig = "";
        pollHasResult = false;
        suppressChatAutoScroll = false;
        resetChatPanelForOpen();
        chatSub.setText("直接输入消息开始新对话");
        if (chatStack != null && chatStack.getChildCount() > 0 && chatStack.getChildAt(0) instanceof TextView) {
            ((TextView) chatStack.getChildAt(0)).setText("输入消息开始新对话");
        }
        return true;
    }

    private void submitNewQuestion(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty()) {
            Toast.makeText(context, "输入你想问的问题", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!prepareFreshChat()) return;
        if (this.historyNewInput != null) this.historyNewInput.setText("");
        hideKeyboard();
        if (mode != MODE_CHAT) {
            setMode(MODE_CHAT, true);
        }
        try {
            engine.send(text);
        } catch (Throwable error) {
            Toast.makeText(context, AgentEngine.messageOf(error), Toast.LENGTH_SHORT).show();
        }
        schedulePoll(0L);
    }

    /** First row of the home pull-up drawer: modules that used to require expanding the toolbar. */
    private LinearLayout buildHistoryShortcutRow() {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(8), dp(10), dp(8));
        String[] ids = {"watch_later", "history", "search", "settings"};
        String[] labels = {"稍后再看", "播放历史", "搜索", "设置"};
        int[] icons = {R.drawable.ic_nav_watch_later, R.drawable.ic_nav_history,
            R.drawable.ic_nav_search, R.drawable.ic_nav_settings};
        for (int i = 0; i < ids.length; i += 1) {
            final String id = ids[i];
            LinearLayout item = new LinearLayout(context);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setClickable(true);
            item.setFocusable(true);
            item.setContentDescription(labels[i]);
            item.setPadding(dp(2), dp(5), dp(2), dp(5));
            item.setBackground(NativeTheme.rounded(isDark() ? 0x14FFFFFF : 0x0A111827, dp(14)));
            shortcutItems.add(item);
            ImageView icon = new ImageView(context);
            icon.setImageResource(icons[i]);
            icon.setColorFilter(drawerMuted());
            shortcutIcons.add(icon);
            item.addView(icon, new LinearLayout.LayoutParams(dp(21), dp(21)));
            TextView label = new TextView(context);
            label.setText(labels[i]);
            label.setTextColor(drawerMuted());
            shortcutLabels.add(label);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.2f);
            label.setTypeface(NativeTheme.bodyTypeface());
            label.setIncludeFontPadding(false);
            label.setSingleLine(true);
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(-2, -2);
            labelLp.topMargin = dp(3);
            item.addView(label, labelLp);
            item.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    Haptics.tap(v);
                    closeDrawer();
                    onHistoryShortcutSelected(id);
                }
            });
            LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(0, dp(52), 1f);
            if (i > 0) itemLp.leftMargin = dp(4);
            row.addView(item, itemLp);
        }
        return row;
    }

    void onHistoryShortcutSelected(String id) {
    }

    /** Drawer panel shown while the home shell is on the Favorites page. */
    private FrameLayout buildFavoritesPanel() {
        FrameLayout panel = new FrameLayout(context);
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(buildHistoryShortcutRow(), new LinearLayout.LayoutParams(-1, -2));
        column.addView(hairline(), new LinearLayout.LayoutParams(-1, 1));

        FrameLayout listHost = new FrameLayout(context);
        this.favoritesList = new RecyclerView(context);
        this.favoritesList.setLayoutManager(new LinearLayoutManager(context));
        this.favoritesList.setItemAnimator(null);
        this.favoritesList.setVerticalScrollBarEnabled(false);
        this.favoritesList.setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
        this.favoritesList.setClipToPadding(false);
        this.favoritesList.setPadding(dp(10), dp(6), dp(10), dp(12));
        this.favoritesAdapter = new FavoritesAdapter();
        this.favoritesList.setAdapter(this.favoritesAdapter);
        listHost.addView(this.favoritesList, new FrameLayout.LayoutParams(-1, -1));
        this.favoritesStatus = new TextView(context);
        this.favoritesStatus.setTextColor(drawerMuted());
        this.favoritesStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        this.favoritesStatus.setGravity(Gravity.CENTER);
        this.favoritesStatus.setPadding(dp(24), dp(24), dp(24), dp(24));
        this.favoritesStatus.setVisibility(GONE);
        listHost.addView(this.favoritesStatus, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        column.addView(listHost, new LinearLayout.LayoutParams(-1, 0, 1f));
        panel.addView(column, new FrameLayout.LayoutParams(-1, -1));
        return panel;
    }

    private final class FavoritesAdapter extends RecyclerView.Adapter<FavoritesAdapter.Holder> {
        private final List<FavFolder> items = new ArrayList<>();
        private long selectedId = 0L;

        final class Holder extends RecyclerView.ViewHolder {
            final LinearLayout row;
            final ImageView icon;
            final TextView title;
            final TextView count;

            Holder(LinearLayout row, ImageView icon, TextView title, TextView count) {
                super(row);
                this.row = row;
                this.icon = icon;
                this.title = title;
                this.count = count;
            }
        }

        void setFolders(List<FavFolder> values, long selected) {
            this.items.clear();
            if (values != null) this.items.addAll(values);
            this.selectedId = selected;
            notifyDataSetChanged();
        }

        void setSelected(long id) {
            if (this.selectedId == id) return;
            this.selectedId = id;
            notifyDataSetChanged();
        }

        @Override
        public int getItemCount() {
            return this.items.size();
        }

        @Override
        public Holder onCreateViewHolder(android.view.ViewGroup parent, int viewType) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), 0, dp(14), 0);
            row.setClickable(true);
            row.setFocusable(true);
            RecyclerView.LayoutParams rowParams = new RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT, dp(56));
            rowParams.setMargins(dp(4), dp(3), dp(4), dp(3));
            row.setLayoutParams(rowParams);

            ImageView icon = new ImageView(context);
            icon.setImageResource(R.drawable.ic_nav_favorite);
            LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(20), dp(20));
            iconParams.rightMargin = dp(12);
            row.addView(icon, iconParams);

            TextView title = new TextView(context);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

            TextView count = new TextView(context);
            count.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            count.setTypeface(NativeTheme.numberTypeface());
            LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(-2, -2);
            countParams.leftMargin = dp(8);
            row.addView(count, countParams);
            return new Holder(row, icon, title, count);
        }

        @Override
        public void onBindViewHolder(Holder holder, int position) {
            final FavFolder folder = this.items.get(position);
            boolean selected = this.selectedId > 0 && folder.id == this.selectedId;
            holder.row.setBackground(NativeTheme.rounded(
                selected ? NativeTheme.tabPill(context, isDark()) : 0, dp(14)));
            holder.icon.setColorFilter(selected ? NativeTheme.tabSelected(context)
                : drawerMuted());
            holder.title.setText(folder.title);
            holder.title.setTypeface(selected ? NativeTheme.titleTypeface() : NativeTheme.bodyTypeface());
            holder.title.setTextColor(selected ? NativeTheme.tabSelected(context)
                : NativeTheme.foreground(context, isDark()));
            holder.count.setText(folder.count + " 个视频");
            holder.count.setTextColor(selected ? NativeTheme.tabSelected(context)
                : drawerMuted());
            holder.row.setContentDescription(folder.title);
            holder.row.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    Haptics.tap(v);
                    if (favoritesSource == null) return;
                    FavoritesSource source = favoritesSource;
                    long folderId = folder.id;
                    String title = folder.title;
                    closeDrawer();
                    source.openFavoriteFolder(folderId, title);
                }
            });
        }
    }

    private void prepareFavoritesOpen(boolean force) {
        if (favoritesSource == null) {
            if (favoritesStatus != null) {
                favoritesStatus.setText("收藏夹不可用");
                favoritesStatus.setVisibility(VISIBLE);
            }
            return;
        }
        if (force || (!favoritesLoaded && !favoritesLoading)) {
            loadFavoriteFolders();
        } else if (favoritesAdapter != null && favoritesAdapter.getItemCount() == 0 && !favoritesLoading && favoritesStatus != null) {
            favoritesStatus.setVisibility(VISIBLE);
        } else if (favoritesAdapter != null) {
            favoritesAdapter.setSelected(favoritesSource.currentFavoriteFolderId());
        }
    }

    private void loadFavoriteFolders() {
        if (favoritesSource == null) return;
        final FavoritesSource source = favoritesSource;
        final int generation = ++favoritesGeneration;
        favoritesLoading = true;
        if (favoritesAdapter != null && favoritesAdapter.getItemCount() == 0 && favoritesStatus != null) {
            favoritesStatus.setText("正在加载收藏夹…");
            favoritesStatus.setVisibility(VISIBLE);
        }
        favoritesPool.execute(new Runnable() {
            @Override
            public void run() {
                JSONObject value = null;
                String failure = "";
                try {
                    value = source.loadFavoriteFolders();
                } catch (Throwable error) {
                    failure = AgentEngine.messageOf(error);
                }
                final JSONObject result = value;
                final String errorText = failure;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (killed || generation != favoritesGeneration) return;
                        favoritesLoading = false;
                        if (result == null || !result.optBoolean("ok", false)) {
                            String message = result != null ? result.optString("error", "") : "";
                            if (message == null || message.isEmpty()) {
                                message = errorText == null || errorText.isEmpty() ? "收藏夹加载失败" : errorText;
                            }
                            if (favoritesAdapter != null && favoritesAdapter.getItemCount() == 0 && favoritesStatus != null) {
                                favoritesStatus.setText(message);
                                favoritesStatus.setVisibility(VISIBLE);
                            }
                            return;
                        }
                        ArrayList<FavFolder> rows = new ArrayList<>();
                        JSONArray folders = result.optJSONArray("folders");
                        if (folders != null) {
                            for (int i = 0; i < folders.length(); i += 1) {
                                JSONObject row = folders.optJSONObject(i);
                                if (row == null) continue;
                                long id = row.optLong("id", 0L);
                                if (id <= 0) continue;
                                FavFolder folder = new FavFolder();
                                folder.id = id;
                                folder.title = row.optString("title", "收藏夹");
                                folder.count = row.optInt("count", 0);
                                rows.add(folder);
                            }
                        }
                        favoritesLoaded = true;
                        long selected = favoritesSource == null ? 0L : favoritesSource.currentFavoriteFolderId();
                        if (favoritesAdapter != null) {
                            favoritesAdapter.setFolders(rows, selected);
                        }
                        if (favoritesList != null) favoritesList.scrollToPosition(0);
                        if (rows.isEmpty()) {
                            if (favoritesStatus != null) {
                                favoritesStatus.setText("还没有收藏夹");
                                favoritesStatus.setVisibility(VISIBLE);
                            }
                        } else if (favoritesStatus != null) {
                            favoritesStatus.setVisibility(GONE);
                        }
                    }
                });
            }
        });
    }

    private void openFavoritesDrawer() {
        prepareFavoritesOpen(false);
        setMode(MODE_FAVORITES, true);
    }

    private LinearLayout buildChatPanel() {
        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);

        LinearLayout head = new LinearLayout(context);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(17), dp(2), dp(17), dp(9));
        LinearLayout titles = new LinearLayout(context);
        titles.setOrientation(LinearLayout.VERTICAL);
        LinearLayout titleRow = new LinearLayout(context);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        this.chatTitle = new TextView(context);
        this.chatTitle.setText("对话");
        this.chatTitle.setTextColor(NativeTheme.foreground(context, isDark()));
        this.chatTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        this.chatTitle.setTypeface(NativeTheme.titleTypeface());
        this.chatTitle.setSingleLine(true);
        this.chatTitle.setEllipsize(TextUtils.TruncateAt.END);
        titleRow.addView(this.chatTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        this.chatBadge = new TextView(context);
        this.chatBadge.setText("视频唯一对话");
        this.chatBadge.setTextColor(accent());
        this.chatBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.8f);
        this.chatBadge.setTypeface(NativeTheme.titleTypeface());
        this.chatBadge.setPadding(dp(6), dp(2), dp(6), dp(2));
        GradientDrawable badgeBg = NativeTheme.rounded(isDark() ? SOFT_DARK : SOFT_LIGHT, dp(9));
        this.chatBadge.setBackground(badgeBg);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(-2, -2);
        badgeLp.leftMargin = dp(6);
        titleRow.addView(this.chatBadge, badgeLp);
        titles.addView(titleRow, new LinearLayout.LayoutParams(-1, -2));
        this.chatSub = new TextView(context);
        this.chatSub.setTextColor(drawerMuted());
        this.chatSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-1, -2);
        subLp.topMargin = dp(3);
        titles.addView(this.chatSub, subLp);
        head.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));
        this.chatHeader = head;
        panel.addView(head, new LinearLayout.LayoutParams(-1, -2));
        panel.addView(hairline(), new LinearLayout.LayoutParams(-1, 1));

        this.chatScroll = new ScrollView(context);
        this.chatScroll.setVerticalScrollBarEnabled(false);
        this.chatScroll.setFillViewport(true);
        this.chatScroll.setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
        this.chatStack = new LinearLayout(context);
        this.chatStack.setOrientation(LinearLayout.VERTICAL);
        this.chatStack.setPadding(dp(16), dp(10), dp(16), dp(12));
        this.chatScroll.addView(this.chatStack, new ScrollView.LayoutParams(-1, -2));
        panel.addView(this.chatScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        this.chatPending = new TextView(context);
        this.chatPending.setText("");
        this.chatPending.setTextColor(accent());
        this.chatPending.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        this.chatPending.setGravity(Gravity.CENTER);
        this.chatPending.setPadding(dp(10), dp(6), dp(10), dp(6));
        GradientDrawable pendingBg = NativeTheme.rounded(isDark() ? 0x33FB7299 : 0x14FB7299, dp(10));
        this.chatPending.setBackground(pendingBg);
        LinearLayout.LayoutParams pendingLp = new LinearLayout.LayoutParams(-1, -2);
        pendingLp.leftMargin = dp(16);
        pendingLp.rightMargin = dp(16);
        pendingLp.bottomMargin = dp(6);
        this.chatPending.setVisibility(GONE);
        panel.addView(this.chatPending, pendingLp);

        LinearLayout composer = new LinearLayout(context);
        composer.setOrientation(LinearLayout.HORIZONTAL);
        composer.setGravity(Gravity.CENTER_VERTICAL);
        composer.setPadding(dp(14), dp(6), dp(14), dp(10));
        FrostedInputBox inputBox = new FrostedInputBox(context, drawerBackdropSource, isDark());
        this.chatInputBox = inputBox;
        LinearLayout inputWrap = inputBox.row;
        inputWrap.setPadding(dp(12), 0, dp(5), 0);
        this.chatInput = new EditText(context);
        this.chatInput.setBackgroundColor(0);
        this.chatInput.setTextColor(NativeTheme.foreground(context, isDark()));
        this.chatInput.setHintTextColor(drawerHint());
        this.chatInput.setHint("问这个视频的任何问题…");
        this.chatInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        this.chatInput.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        this.chatInput.setSingleLine(true);
        this.chatInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
        this.chatInput.setPadding(0, 0, 0, 0);
        inputWrap.addView(this.chatInput, new LinearLayout.LayoutParams(0, -1, 1f));
        this.chatSend = new TextView(context);
        this.chatSend.setText("↑");
        this.chatSend.setTextColor(0xFFFFFFFF);
        this.chatSend.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        this.chatSend.setTypeface(NativeTheme.titleTypeface());
        this.chatSend.setGravity(Gravity.CENTER);
        this.chatSend.setBackground(NativeTheme.circle(accent()));
        this.chatSend.setContentDescription("发送");
        this.chatSend.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                sendChatMessage();
            }
        });
        inputWrap.addView(this.chatSend, new LinearLayout.LayoutParams(dp(38), dp(38)));
        composer.addView(inputBox.frame, new LinearLayout.LayoutParams(-1, dp(FrostedInputBox.HEIGHT_DP)));
        panel.addView(composer, new LinearLayout.LayoutParams(-1, -2));
        return panel;
    }

    private TextView historyCategoryTab(String label, final int category) {
        TextView tab = new TextView(context);
        tab.setText(label);
        tab.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tab.setGravity(Gravity.CENTER);
        tab.setSingleLine(true);
        tab.setClickable(true);
        tab.setFocusable(true);
        tab.setContentDescription(label);
        tab.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (historyCategory == category) return;
                Haptics.tap(v);
                selectHistoryCategory(category);
            }
        });
        return tab;
    }

    private int historyTabOrder(int category) {
        if (category == HISTORY_CATEGORY_VIDEO) return 0;
        if (category == HISTORY_CATEGORY_NEW) return 1;
        return 2;
    }

    private TextView historyTabAtOrder(int order) {
        if (order == 0) return historyTabVideo;
        if (order == 1) return historyTabNew;
        return historyTabChat;
    }

    private String historyHintTextFor(int category) {
        if (category == HISTORY_CATEGORY_VIDEO) {
            return "下滑标题栏收起 · 点击视频查看 AI 速览 / 进阶分析 / 时间轴 / 问话";
        }
        if (category == HISTORY_CATEGORY_NEW) return "";
        return "下滑标题栏收起 · 点击任意对话直接展开";
    }

    private void applyHistoryCategoryVisibility() {
        boolean plus = historyCategory == HISTORY_CATEGORY_NEW;
        if (this.historyList != null) {
            if (plus) {
                this.historyList.animate().cancel();
                this.historyList.setVisibility(GONE);
                this.historyList.setAlpha(1f);
                this.historyList.setTranslationX(0f);
            } else {
                this.historyList.animate().cancel();
                this.historyList.setVisibility(VISIBLE);
                this.historyList.setAlpha(1f);
                this.historyList.setTranslationX(0f);
            }
        }
        if (this.historyNewWrap != null) {
            if (plus) {
                this.historyNewWrap.animate().cancel();
                this.historyNewWrap.setVisibility(VISIBLE);
                this.historyNewWrap.setAlpha(1f);
                this.historyNewWrap.setTranslationX(0f);
                refreshNewQuestionContext();
            } else {
                this.historyNewWrap.animate().cancel();
                this.historyNewWrap.setVisibility(GONE);
                this.historyNewWrap.setAlpha(1f);
                this.historyNewWrap.setTranslationX(0f);
            }
        }
        if (this.historyHint != null) {
            this.historyHint.animate().cancel();
            if (plus) {
                this.historyHint.setVisibility(GONE);
                this.historyHint.setAlpha(1f);
            } else {
                this.historyHint.setVisibility(VISIBLE);
                this.historyHint.setAlpha(1f);
                this.historyHint.setText(historyHintTextFor(historyCategory));
            }
        }
    }

    private void ensureHistoryContentVisibleForMode() {
        if (this.historyNewWrap == null && this.historyList == null) return;
        if (historyCategory == HISTORY_CATEGORY_NEW) {
            if (this.historyList != null) {
                this.historyList.animate().cancel();
                this.historyList.setVisibility(GONE);
            }
            if (this.historyNewWrap != null) {
                this.historyNewWrap.setVisibility(VISIBLE);
                if (this.historyNewWrap.getAlpha() < 0.99f) this.historyNewWrap.setAlpha(1f);
                this.historyNewWrap.setTranslationX(0f);
            }
            if (this.historyHint != null) this.historyHint.setVisibility(GONE);
        } else {
            if (this.historyNewWrap != null) {
                this.historyNewWrap.animate().cancel();
                this.historyNewWrap.setVisibility(GONE);
            }
            if (this.historyList != null) {
                this.historyList.setVisibility(VISIBLE);
                if (this.historyList.getAlpha() < 0.99f) this.historyList.setAlpha(1f);
                this.historyList.setTranslationX(0f);
            }
            if (this.historyHint != null && this.historyHint.getVisibility() != VISIBLE) {
                this.historyHint.setVisibility(VISIBLE);
                this.historyHint.setAlpha(1f);
            }
        }
    }

    private void updateHistoryCategoryTabs() {
        if (historyTabAnimator != null) {
            historyTabAnimator.cancel();
            historyTabAnimator = null;
        }
        styleHistoryCategoryTab(this.historyTabVideo, historyCategory == HISTORY_CATEGORY_VIDEO);
        styleHistoryCategoryTab(this.historyTabNew, historyCategory == HISTORY_CATEGORY_NEW);
        styleHistoryCategoryTab(this.historyTabChat, historyCategory == HISTORY_CATEGORY_CHAT);
        historyIndicatorIndex = historyTabOrder(historyCategory);
        positionHistoryIndicator(false);
        applyHistoryCategoryVisibility();
    }

    private void styleHistoryCategoryTab(TextView tab, boolean selected) {
        if (tab == null) return;
        if (selected) {
            tab.setBackground(null);
        } else {
            tab.setBackground(NativeTheme.rounded(isDark() ? 0x14FFFFFF : 0x0A111827, dp(14)));
        }
        tab.setTextColor(selected ? NativeTheme.tabSelected(context) : drawerMuted());
        tab.setTypeface(selected ? NativeTheme.titleTypeface() : NativeTheme.bodyTypeface());
    }

    private int blendColor(int from, int to, float t) {
        Integer blended = (Integer) argbEvaluator.evaluate(Math.max(0f, Math.min(1f, t)), from, to);
        return blended == null ? to : blended;
    }

    private void positionHistoryIndicator(boolean animate) {
        if (historyTabWrap == null || historyTabIndicator == null) return;
        TextView selected = historyTabAtOrder(historyIndicatorIndex);
        if (selected == null || selected.getWidth() <= 0) return;
        FrameLayout.LayoutParams lp = historyTabIndicator.getLayoutParams() instanceof FrameLayout.LayoutParams
            ? (FrameLayout.LayoutParams) historyTabIndicator.getLayoutParams()
            : new FrameLayout.LayoutParams(selected.getWidth(), selected.getHeight(), Gravity.TOP | Gravity.START);
        if (lp.width != selected.getWidth() || lp.height != selected.getHeight()) {
            lp.width = selected.getWidth();
            lp.height = selected.getHeight();
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.leftMargin = 0;
            historyTabIndicator.setLayoutParams(lp);
        }
        float targetX = selected.getLeft();
        historyTabIndicator.animate().cancel();
        if (animate) {
            historyTabIndicator.animate().translationX(targetX)
                .setDuration(240L).setInterpolator(DrawerMotion.easeOut()).start();
        } else {
            historyTabIndicator.setTranslationX(targetX);
        }
    }

    private void animateHistoryCategoryTabs(int nextCategory, String hintText) {
        final int videoFrom = historyTabVideo == null ? drawerMuted() : historyTabVideo.getCurrentTextColor();
        final int newFrom = historyTabNew == null ? drawerMuted() : historyTabNew.getCurrentTextColor();
        final int chatFrom = historyTabChat == null ? drawerMuted() : historyTabChat.getCurrentTextColor();
        final boolean videoOn = nextCategory == HISTORY_CATEGORY_VIDEO;
        final boolean newOn = nextCategory == HISTORY_CATEGORY_NEW;
        final boolean chatOn = nextCategory == HISTORY_CATEGORY_CHAT;
        final int videoTo = videoOn ? NativeTheme.tabSelected(context) : drawerMuted();
        final int newTo = newOn ? NativeTheme.tabSelected(context) : drawerMuted();
        final int chatTo = chatOn ? NativeTheme.tabSelected(context) : drawerMuted();
        if (historyTabAnimator != null) {
            historyTabAnimator.cancel();
            historyTabAnimator = null;
        }
        if (historyTabVideo != null) {
            historyTabVideo.setBackground(videoOn ? null : NativeTheme.rounded(isDark() ? 0x14FFFFFF : 0x0A111827, dp(14)));
            historyTabVideo.setTypeface(videoOn ? NativeTheme.titleTypeface() : NativeTheme.bodyTypeface());
        }
        if (historyTabNew != null) {
            historyTabNew.setBackground(newOn ? null : NativeTheme.rounded(isDark() ? 0x14FFFFFF : 0x0A111827, dp(14)));
            historyTabNew.setTypeface(newOn ? NativeTheme.titleTypeface() : NativeTheme.bodyTypeface());
        }
        if (historyTabChat != null) {
            historyTabChat.setBackground(chatOn ? null : NativeTheme.rounded(isDark() ? 0x14FFFFFF : 0x0A111827, dp(14)));
            historyTabChat.setTypeface(chatOn ? NativeTheme.titleTypeface() : NativeTheme.bodyTypeface());
        }
        historyIndicatorIndex = historyTabOrder(nextCategory);
        positionHistoryIndicator(true);
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(230L);
        animator.setInterpolator(DrawerMotion.easeOut());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = ((Float) animation.getAnimatedValue()).floatValue();
                if (historyTabVideo != null) historyTabVideo.setTextColor(blendColor(videoFrom, videoTo, t));
                if (historyTabNew != null) historyTabNew.setTextColor(blendColor(newFrom, newTo, t));
                if (historyTabChat != null) historyTabChat.setTextColor(blendColor(chatFrom, chatTo, t));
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
                if (historyTabAnimator == animation) historyTabAnimator = null;
                if (cancelled) return;
                if (historyTabVideo != null) historyTabVideo.setTextColor(videoTo);
                if (historyTabNew != null) historyTabNew.setTextColor(newTo);
                if (historyTabChat != null) historyTabChat.setTextColor(chatTo);
            }
        });
        historyTabAnimator = animator;
        animator.start();
        if (historyHint != null) {
            historyHint.animate().cancel();
            if (hintText == null) {
                historyHint.setVisibility(GONE);
                historyHint.setAlpha(1f);
            } else {
                final String nextHint = hintText;
                boolean wasHidden = historyHint.getVisibility() != VISIBLE;
                if (wasHidden) historyHint.setAlpha(0f);
                historyHint.animate().alpha(0f).setDuration(wasHidden ? 0L : 85L)
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            if (historyHint == null || killed) return;
                            historyHint.setVisibility(VISIBLE);
                            historyHint.setText(nextHint);
                            historyHint.animate().alpha(1f).setDuration(180L)
                                .setInterpolator(DrawerMotion.easeOut()).start();
                        }
                    }).start();
            }
        }
    }

    private void selectHistoryCategory(int category) {
        final int next = category == HISTORY_CATEGORY_VIDEO ? HISTORY_CATEGORY_VIDEO
            : (category == HISTORY_CATEGORY_NEW ? HISTORY_CATEGORY_NEW : HISTORY_CATEGORY_CHAT);
        if (historyCategory == next) return;
        final int prev = historyCategory;
        final boolean forward = historyTabOrder(next) > historyTabOrder(prev);
        final float exitShift = dp(16f) * (forward ? -1f : 1f);
        historyCategory = next;
        animateHistoryCategoryTabs(next, next == HISTORY_CATEGORY_NEW ? null : historyHintTextFor(next));
        historyGeneration++;
        final int expectedGeneration = historyGeneration;
        historyLoading = false;
        historyLoadQueued = false;
        historySignature = "";
        historyHasMore = false;
        historyNextOffset = 0;
        historyCategoryLoading = false;
        main.removeCallbacks(historyRefreshRunnable);
        historyRefreshPosted = false;
        if (next == HISTORY_CATEGORY_NEW) {
            if (historyList != null) {
                historyList.animate().cancel();
                historyList.setVisibility(GONE);
                historyList.setAlpha(1f);
                historyList.setTranslationX(0f);
            }
            if (historyNewWrap != null) {
                historyNewWrap.setVisibility(VISIBLE);
                refreshNewQuestionContext();
                historyNewWrap.animate().cancel();
                historyNewWrap.setAlpha(0f);
                historyNewWrap.setTranslationX(exitShift * 1.2f);
                historyNewWrap.animate().alpha(1f).translationX(0f).setDuration(220L)
                    .setInterpolator(DrawerMotion.easeOut()).start();
            }
            return;
        }
        if (historyNewWrap != null) {
            historyNewWrap.animate().cancel();
            historyNewWrap.setVisibility(GONE);
            historyNewWrap.setAlpha(1f);
            historyNewWrap.setTranslationX(0f);
        }
        if (historyHint != null) {
            historyHint.setVisibility(VISIBLE);
            if (prev == HISTORY_CATEGORY_NEW) historyHint.setAlpha(0f);
        }
        if (historyList == null) {
            if (mode == MODE_HISTORY) refreshHistory(true);
            return;
        }
        historyCategoryLoading = true;
        historySignature = "";
        historyLoading = false;
        historyLoadQueued = false;
        historyHasMore = false;
        historyNextOffset = 0;
        main.removeCallbacks(historyRefreshRunnable);
        historyRefreshPosted = false;
        if (historyChats != null) historyChats.clear();
        if (historyAdapter != null) historyAdapter.notifyDataSetChanged();
        historyList.animate().cancel();
        historyList.setVisibility(VISIBLE);
        historyList.setAlpha(1f);
        historyList.setTranslationX(0f);
        if (mode == MODE_HISTORY) {
            refreshHistory(true);
        } else {
            historyCategoryLoading = false;
        }
    }

    private void resetHistoryForCategory() {
        historyGeneration++;
        historyLoading = false;
        historyLoadQueued = false;
        historySignature = "";
        historyHasMore = false;
        historyNextOffset = 0;
        historyCategoryLoading = true;
        main.removeCallbacks(historyRefreshRunnable);
        historyRefreshPosted = false;
        if (historyChats != null) historyChats.clear();
        if (historyAdapter != null) historyAdapter.notifyDataSetChanged();
        if (historyList != null) {
            historyList.animate().cancel();
            historyList.setAlpha(mode == MODE_HISTORY ? 0.35f : 1f);
            historyList.setTranslationX(0f);
        }
    }

    private View hairline() {
        View line = new View(context);
        line.setBackgroundColor(NativeTheme.hairline(context, isDark()));
        hairlines.add(line);
        return line;
    }

    private void applyAccentCard(View view) {
        GradientDrawable bg = NativeTheme.rounded(isDark() ? 0x26FB7299 : 0xFFFFECF1, dp(14));
        bg.setStroke(Math.max(1, dp(0.7f)), isDark() ? 0x3DFB7299 : 0x24FB7299);
        view.setBackground(bg);
    }

    // ------------------------------------------------------------------ modes

    /** Progress-driven preview used by tutorial swipe hints. */
    void previewPeekDrag(float progress) {
        if (mode != MODE_COLLAPSED) return;
        if (!peekDragPreview) beginPeekDragPreview();
        if (!peekDragPreview) return;
        float p = Math.max(0f, Math.min(1f, progress));
        float maxExtra = Math.max(1f, peekDragMaxHeight - peekDragBaseHeight);
        updatePeekDragPreview(p * maxExtra);
    }

    boolean isPeekDragPreviewActive() {
        return peekDragPreview;
    }

    void cancelPeekDragPreview() {
        finishPeekDragPreview(true, 0f);
    }

    void openPeekDragPreview() {
        finishPeekDragPreview(false, 1000f);
    }

    protected int peekUpTargetMode() {
        if (host != null) {
            String current = host.currentVideoBvid();
            if (current != null && !current.trim().isEmpty() && videoPanel != null) {
                return MODE_VIDEO;
            }
        }
        return MODE_HISTORY;
    }

    private void prepareHistoryOpen() {
        desiredChatId = "";
        if (historyCategory != HISTORY_CATEGORY_NEW) {
            historyCategory = HISTORY_CATEGORY_NEW;
            historyGeneration++;
            historyLoading = false;
            historyLoadQueued = false;
            historySignature = "";
            historyHasMore = false;
            historyNextOffset = 0;
            historyCategoryLoading = false;
            main.removeCallbacks(historyRefreshRunnable);
            historyRefreshPosted = false;
            updateHistoryCategoryTabs();
        }
        refreshNewQuestionContext();
    }

    /** Prepare an interactive upward drag preview from the collapsed peek. */
    private void beginPeekDragPreview() {
        if (peekDragPreview) return;
        int target = peekUpTargetMode();
        if (target != MODE_FAVORITES) {
            if (engine == null) engine = lazyEngine();
            if (engine == null) return;
        }
        if (target == MODE_VIDEO) {
            String bvid = host == null ? "" : host.currentVideoBvid().trim();
            if (bvid.isEmpty() || videoPanel == null) {
                target = MODE_HISTORY;
            } else {
                videoPanel.bind(bvid, host.currentVideoTitle(), host.currentVideoCover(), -1);
            }
        }
        if (target == MODE_HISTORY) {
            prepareHistoryOpen();
            refreshHistory(false);
        } else if (target == MODE_FAVORITES) {
            prepareFavoritesOpen(false);
        }
        int base = Math.max(1, peekHeight());
        int max = Math.max(base, targetHeightFor(target));
        peekDragPreview = true;
        peekDragMode = target;
        peekDragBaseHeight = base;
        peekDragMaxHeight = max;
        View targetView = panelFor(target);
        resetPanelAlphas();
        if (historyPanel != null) historyPanel.setVisibility(targetView == historyPanel ? VISIBLE : GONE);
        if (chatPanel != null) chatPanel.setVisibility(targetView == chatPanel ? VISIBLE : GONE);
        if (askPanel != null) askPanel.setVisibility(targetView == askPanel ? VISIBLE : GONE);
        if (videoPanel != null) videoPanel.setVisibility(targetView == videoPanel ? VISIBLE : GONE);
        if (favoritesPanel != null) favoritesPanel.setVisibility(targetView == favoritesPanel ? VISIBLE : GONE);
        if (panelHost != null) {
            panelHost.setVisibility(VISIBLE);
            panelHost.setAlpha(1f);
            panelHost.setTranslationY(0f);
        }
        if (targetView != null) {
            targetView.setAlpha(0f);
            targetView.bringToFront();
        }
        peekSlot.animate().cancel();
        restorePeekSlotLayout();
        peekSlot.setVisibility(VISIBLE);
        peekSlot.setAlpha(1f);
        peekSlot.setTranslationY(0f);
        scrim.setVisibility(GONE);
        scrimAlpha = 0f;
        sheet.setVisibility(VISIBLE);
        sheet.setAlpha(1f);
        sheet.setTranslationY(0f);
        applySheetHeight(base);
        setBlurPausedForDrawer(true);
        if (sheet.getWidth() > 0) sheet.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        updateShadowForSheet();
    }

    private void updatePeekDragPreview(float upDistance) {
        if (!peekDragPreview) return;
        float maxExtra = Math.max(1f, peekDragMaxHeight - peekDragBaseHeight);
        float extra = Math.max(0f, Math.min(maxExtra, upDistance));
        float progress = extra / maxExtra;
        applySheetHeight(Math.round(peekDragBaseHeight + extra));
        sheet.setTranslationY(0f);
        float alpha = progress * 0.96f;
        scrimAlpha = alpha;
        if (alpha > 0.001f) {
            scrim.setVisibility(VISIBLE);
            scrim.setAlpha(alpha);
        } else {
            scrim.setAlpha(0f);
            scrim.setVisibility(GONE);
        }
        // Seamless cross-fade: the peek bar fades away as the incoming panel fades in,
        // so the drag never swaps content abruptly at either end of the gesture.
        peekSlot.setAlpha(1f - progress);
        peekSlot.setTranslationY(-dp(4f) * progress);
        View targetView = panelFor(peekDragMode);
        if (targetView != null) targetView.setAlpha(progress);
        updateShadowForSheet();
    }

    /** Release the upward peek drag: snap open or settle back depending on distance/velocity. */
    private void finishPeekDragPreview(boolean cancelled, float upVelocity) {
        if (!peekDragPreview) {
            setBlurPausedForDrawer(false);
            sheet.setLayerType(View.LAYER_TYPE_NONE, null);
            return;
        }
        peekDragPreview = false;
        final int target = peekDragMode;
        peekDragMode = MODE_COLLAPSED;
        float maxExtra = Math.max(1f, peekDragMaxHeight - peekDragBaseHeight);
        float currentExtra = Math.max(0f, Math.min(maxExtra, sheetHeight() - peekDragBaseHeight));
        float threshold = Math.max(dp(42f), maxExtra * 0.24f);
        boolean open = !cancelled && target != MODE_COLLAPSED
            && (currentExtra >= threshold || upVelocity > 460f);
        if (open) {
            openFromPeekDrag(target);
        } else {
            cancelPeekDragPreview(target);
        }
    }

    private void openFromPeekDrag(final int target) {
        if (sheetAnimator != null) {
            sheetAnimator.cancel();
            sheetAnimator = null;
        }
        final float startHeight = Math.max(1f, sheetHeight());
        final int endHeight = Math.max(1, targetHeightFor(target));
        final float startAlpha = scrimAlpha;
        final View targetView = panelFor(target);
        final float startPeekAlpha = peekSlot.getAlpha();
        final float startPeekShift = peekSlot.getTranslationY();
        final float startPanelAlpha = targetView == null ? 1f : targetView.getAlpha();
        restorePeekSlotLayout();
        if (historyPanel != null) historyPanel.setVisibility(targetView == historyPanel ? VISIBLE : GONE);
        if (chatPanel != null) chatPanel.setVisibility(targetView == chatPanel ? VISIBLE : GONE);
        if (askPanel != null) askPanel.setVisibility(targetView == askPanel ? VISIBLE : GONE);
        if (videoPanel != null) videoPanel.setVisibility(targetView == videoPanel ? VISIBLE : GONE);
        if (favoritesPanel != null) favoritesPanel.setVisibility(targetView == favoritesPanel ? VISIBLE : GONE);
        if (panelHost != null) {
            panelHost.setVisibility(VISIBLE);
            panelHost.setAlpha(1f);
            panelHost.setTranslationY(0f);
        }
        if (targetView != null) {
            targetView.setVisibility(VISIBLE);
            targetView.setAlpha(startPanelAlpha);
            targetView.bringToFront();
        }
        peekSlot.setVisibility(VISIBLE);
        peekSlot.setAlpha(startPeekAlpha);
        peekSlot.setTranslationY(startPeekShift);
        sheet.setVisibility(VISIBLE);
        sheet.setAlpha(1f);
        sheet.setTranslationY(0f);
        scrim.setVisibility(VISIBLE);
        scrim.setAlpha(startAlpha);
        mode = target;
        activateMode(target, false);
        if (sheet.getWidth() > 0) sheet.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        float closeFraction = Math.max(0f, Math.min(1f, (endHeight - startHeight) / Math.max(1f, endHeight)));
        animator.setDuration(Math.max(140L, DrawerMotion.durationFor(true, closeFraction)));
        animator.setInterpolator(DrawerMotion.easeOut());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = ((Float) animation.getAnimatedValue()).floatValue();
                applySheetHeight(Math.round(startHeight + (endHeight - startHeight) * t));
                peekSlot.setAlpha(startPeekAlpha * (1f - t));
                peekSlot.setTranslationY(startPeekShift * (1f - t));
                float alpha = startAlpha + (1f - startAlpha) * t;
                scrimAlpha = alpha;
                scrim.setAlpha(alpha);
                if (targetView != null) targetView.setAlpha(startPanelAlpha + (1f - startPanelAlpha) * t);
                updateShadowForSheet();
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
                restorePeekSlotLayout();
                peekSlot.setAlpha(1f);
                peekSlot.setTranslationY(0f);
                resetPanelAlphas();
                if (targetView != null) targetView.setAlpha(1f);
                if (panelHost != null) {
                    panelHost.setAlpha(1f);
                    panelHost.setTranslationY(0f);
                }
                if (isExpandedMode(mode)) {
                    applySheetHeight(Math.max(1, targetHeightFor(mode)));
                }
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (sheetAnimator == animation) {
                    sheetAnimator = null;
                    sheet.setLayerType(View.LAYER_TYPE_NONE, null);
                }
                if (cancelled) return;
                restorePeekSlotLayout();
                applyModePanels(mode);
                applySheetHeight(targetHeightFor(mode));
                sheet.setTranslationY(0f);
                sheet.setAlpha(1f);
                sheet.setVisibility(VISIBLE);
                scrimAlpha = 1f;
                scrim.setAlpha(1f);
                scrim.setVisibility(VISIBLE);
                updateShadowForSheet();
                setBlurPausedForDrawer(isExpandedMode(mode));
            }
        });
        sheetAnimator = animator;
        animator.start();
    }

    private void cancelPeekDragPreview(final int target) {
        if (target == MODE_VIDEO && videoPanel != null) {
            videoPanel.unbind();
        }
        final float startHeight = Math.max(1f, sheetHeight());
        final float endHeight = Math.max(1f, peekHeight());
        final float startAlpha = scrimAlpha;
        final View targetView = panelFor(target);
        final float startPeekAlpha = peekSlot.getAlpha();
        final float startPeekShift = peekSlot.getTranslationY();
        final float startPanelAlpha = targetView == null ? 0f : targetView.getAlpha();
        if (sheetAnimator != null) {
            sheetAnimator.cancel();
            sheetAnimator = null;
        }
        if (panelHost != null) {
            panelHost.setVisibility(VISIBLE);
            panelHost.setAlpha(1f);
            panelHost.setTranslationY(0f);
        }
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        float remaining = Math.abs(startHeight - endHeight) / Math.max(1f, sheetHeight());
        animator.setDuration(Math.max(120L, DrawerMotion.settleDuration(Math.max(0.25f, remaining))));
        animator.setInterpolator(DrawerMotion.easeOut());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = ((Float) animation.getAnimatedValue()).floatValue();
                applySheetHeight(Math.round(startHeight + (endHeight - startHeight) * t));
                sheet.setTranslationY(0f);
                float alpha = startAlpha * (1f - t);
                scrimAlpha = alpha;
                scrim.setAlpha(alpha);
                if (alpha <= 0.001f) scrim.setVisibility(GONE);
                peekSlot.setAlpha(startPeekAlpha + (1f - startPeekAlpha) * t);
                peekSlot.setTranslationY(startPeekShift * (1f - t));
                if (targetView != null) targetView.setAlpha(startPanelAlpha * (1f - t));
                updateShadowForSheet();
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
                if (sheetAnimator == animation) {
                    sheetAnimator = null;
                    sheet.setLayerType(View.LAYER_TYPE_NONE, null);
                }
                if (cancelled || mode != MODE_COLLAPSED) return;
                restorePeekSlotLayout();
                if (targetView != null) targetView.setAlpha(1f);
                applyModePanels(MODE_COLLAPSED);
                applySheetHeight(peekHeight());
                sheet.setTranslationY(0f);
                sheet.setAlpha(1f);
                sheet.setVisibility(VISIBLE);
                scrimAlpha = 0f;
                scrim.setAlpha(0f);
                scrim.setVisibility(GONE);
                setBlurPausedForDrawer(false);
                updateShadowForSheet();
            }
        });
        sheetAnimator = animator;
        animator.start();
    }

    private void restorePeekSlotLayout() {
        if (peekSlot == null) return;
        ViewGroup.LayoutParams lp = peekSlot.getLayoutParams();
        int targetHeight = peekContentHeight > 0 ? peekContentHeight : -2;
        if (lp != null && lp.height != targetHeight) {
            lp.height = targetHeight;
            peekSlot.setLayoutParams(lp);
        }
    }

    private void abortPeekDragPreview() {
        if (!peekDragPreview) return;
        int target = peekDragMode;
        peekDragPreview = false;
        peekDragMode = MODE_COLLAPSED;
        if (target == MODE_VIDEO && videoPanel != null) videoPanel.unbind();
        if (sheetAnimator != null) {
            sheetAnimator.cancel();
            sheetAnimator = null;
        }
        sheet.setLayerType(View.LAYER_TYPE_NONE, null);
        restorePeekSlotLayout();
        peekSlot.setAlpha(1f);
        peekSlot.setTranslationY(0f);
        if (panelHost != null) {
            panelHost.setAlpha(1f);
            panelHost.setTranslationY(0f);
        }
    }

    void openHistory() {
        int target = peekUpTargetMode();
        if (target == MODE_FAVORITES) {
            openFavoritesDrawer();
            return;
        }
        if (target == MODE_VIDEO && host != null) {
            String current = host.currentVideoBvid();
            if (current != null && !current.trim().isEmpty()) {
                openVideo(current.trim(), host.currentVideoTitle(), host.currentVideoCover(), -1);
                return;
            }
        }
        if (engine == null) engine = lazyEngine();
        if (engine == null) return;
        prepareHistoryOpen();
        setMode(MODE_HISTORY, true);
    }

    /** Open the video-scoped AI window (4 tabs) bound to [bvid]. */
    void openVideo(String bvid, String title, String cover, int forcedTab) {
        if (killed) return;
        String id = bvid == null ? "" : bvid.trim();
        if (id.isEmpty() || videoPanel == null) return;
        if (engine == null) engine = lazyEngine();
        if (engine == null) return;
        if (arAskPending) clearArAskSession();
        videoPanel.bind(id, title == null ? "" : title, cover == null ? "" : cover, forcedTab);
        setMode(MODE_VIDEO, true);
    }

    /** Remember the circled-frame handoff before the player returns to half-screen. */
    void prepareArAskSession(String bvid, String title, double seconds) {
        String id = bvid == null ? "" : bvid.trim();
        if (killed || id.isEmpty()) {
            arAskPending = false;
            return;
        }
        arAskPending = true;
        arAskBvid = id;
        arAskTitle = title == null ? "" : title.trim();
        arAskSeconds = Math.max(0.0, seconds);
        arAskPath = "";
        arAskLabel = "";
        arAskFailed = false;
        clearSuppressedRestore();
    }

    boolean hasArAskSession() {
        return arAskPending && !arAskBvid.isEmpty();
    }

    void setArAskFrame(String path, String label) {
        if (!arAskPending) return;
        String p = path == null ? "" : path.trim();
        if (p.isEmpty()) {
            markArAskFrameFailed();
            return;
        }
        arAskPath = p;
        arAskLabel = label == null ? "" : label.trim();
        arAskFailed = false;
        if (videoPanel != null && mode == MODE_VIDEO && arAskBvid.equals(videoPanel.boundBvid())) {
            videoPanel.setPendingAskFrame(arAskPath, arAskLabel);
        }
    }

    void markArAskFrameFailed() {
        if (!arAskPending) return;
        arAskPath = "";
        arAskLabel = "";
        arAskFailed = true;
        if (videoPanel != null && mode == MODE_VIDEO && arAskBvid.equals(videoPanel.boundBvid())) {
            videoPanel.markPendingAskFrameFailed();
        }
    }

    void clearArAskSession() {
        arAskPending = false;
        arAskBvid = "";
        arAskTitle = "";
        arAskSeconds = 0.0;
        arAskPath = "";
        arAskLabel = "";
        arAskFailed = false;
        if (videoPanel != null) videoPanel.clearPendingAskFrame();
    }

    private void discardArAskFrame() {
        arAskPending = false;
        arAskBvid = "";
        arAskTitle = "";
        arAskSeconds = 0.0;
        arAskPath = "";
        arAskLabel = "";
        arAskFailed = false;
        if (videoPanel != null) videoPanel.clearPendingAskFrame();
    }

    /**
     * Open the standard video AI window on its ask tab with the captured circle
     * ready in the composer. Returns false when there is nothing to open.
     */
    boolean openArAskPanel() {
        if (killed || !hasArAskSession() || videoPanel == null) return false;
        if (engine == null) engine = lazyEngine();
        if (engine == null) return false;
        String id = arAskBvid;
        String cover = host == null ? null : host.currentVideoCover();
        clearSuppressedRestore();
        peekHidden = false;
        peekAllowedByHost = true;
        videoPanel.bind(id, arAskTitle, cover == null ? "" : cover, VideoAiPanel.TAB_ASK);
        videoPanel.beginPendingAskFrame(arAskSeconds);
        if (!arAskPath.isEmpty()) {
            videoPanel.setPendingAskFrame(arAskPath, arAskLabel);
        } else if (arAskFailed) {
            videoPanel.markPendingAskFrameFailed();
        }
        setMode(MODE_VIDEO, true);
        return true;
    }

    /** Snapshot of the open drawer so a video card jump can return to it after player back. */
    static final class OpenState {
        int mode = MODE_COLLAPSED;
        String chatId = "";
        int chatScrollY = 0;
        String videoBvid = "";
        String videoTitle = "";
        String videoCover = "";
        int videoTab = VideoAiPanel.TAB_OVERVIEW;
        boolean videoShowConversation = false;
        int videoConvTab = 0;
        int historyCategory = HISTORY_CATEGORY_NEW;
        int historyFirstPos = RecyclerView.NO_POSITION;
        int historyFirstOffset = 0;
        int favoritesFirstPos = RecyclerView.NO_POSITION;
        int favoritesFirstOffset = 0;
    }

    OpenState captureOpenState() {
        if (!isExpanded()) return null;
        OpenState state = new OpenState();
        state.mode = mode;
        if (mode == MODE_CHAT) {
            state.chatId = dbChatId == null || dbChatId.isEmpty() ? desiredChatId : dbChatId;
            if (chatScroll != null) state.chatScrollY = Math.max(0, chatScroll.getScrollY());
        } else if (mode == MODE_VIDEO && videoPanel != null) {
            state.videoBvid = videoPanel.boundBvid();
            state.videoTitle = videoPanel.boundTitle();
            state.videoCover = videoPanel.boundCover();
            state.videoTab = videoPanel.selectedTab();
            state.videoShowConversation = videoPanel.showingConversation();
            state.videoConvTab = videoPanel.conversationTab();
        } else if (mode == MODE_HISTORY) {
            state.historyCategory = historyCategory;
            captureRecyclerPosition(historyList, state, true);
        } else if (mode == MODE_FAVORITES) {
            captureRecyclerPosition(favoritesList, state, false);
        }
        return state;
    }

    private void captureRecyclerPosition(RecyclerView list, OpenState state, boolean history) {
        if (list == null) return;
        RecyclerView.LayoutManager manager = list.getLayoutManager();
        if (!(manager instanceof LinearLayoutManager)) return;
        LinearLayoutManager lm = (LinearLayoutManager) manager;
        int pos = lm.findFirstVisibleItemPosition();
        int offset = 0;
        if (pos != RecyclerView.NO_POSITION) {
            View first = lm.findViewByPosition(pos);
            if (first != null) offset = first.getTop() - list.getPaddingTop();
        }
        if (history) {
            state.historyFirstPos = pos;
            state.historyFirstOffset = offset;
        } else {
            state.favoritesFirstPos = pos;
            state.favoritesFirstOffset = offset;
        }
    }

    void restoreOpenState(OpenState state) {
        if (state == null) return;
        if (state.mode == MODE_CHAT && state.chatId != null && !state.chatId.isEmpty()) {
            openChat(state.chatId);
        } else if (state.mode == MODE_VIDEO && state.videoBvid != null && !state.videoBvid.isEmpty()) {
            openVideo(state.videoBvid, state.videoTitle, state.videoCover, state.videoTab);
        } else if (state.mode == MODE_FAVORITES) {
            openFavoritesDrawer();
        } else if (state.mode == MODE_HISTORY) {
            if (state.historyCategory != historyCategory) {
                historyCategory = state.historyCategory;
                historyGeneration++;
                historyLoading = false;
                historyLoadQueued = false;
                historySignature = "";
                historyHasMore = false;
                historyNextOffset = 0;
                updateHistoryCategoryTabs();
            }
            setMode(MODE_HISTORY, true);
            refreshHistory(false);
        }
    }

    /**
     * Instantly restore the drawer that was open before a video started, reusing
     * its existing panels and scroll positions without flashing the home peek or
     * re-fetching chat/history payloads.
     */
    void restoreOpenStateImmediate(OpenState state) {
        if (state == null || killed) return;
        if (state.mode == MODE_CHAT) {
            restoreChatInPlace(state);
        } else if (state.mode == MODE_VIDEO) {
            restoreVideoInPlace(state);
        } else if (state.mode == MODE_HISTORY) {
            restoreHistoryInPlace(state);
        } else if (state.mode == MODE_FAVORITES) {
            restoreFavoritesInPlace(state);
        } else if (state.mode == MODE_ASK) {
            setModeRestoring(MODE_ASK);
        }
    }

    private void setModeRestoring(int nextMode) {
        restoringOpenState = true;
        try {
            setMode(nextMode, false);
        } finally {
            restoringOpenState = false;
        }
    }

    private void restoreChatInPlace(OpenState state) {
        String chatId = state.chatId == null ? "" : state.chatId;
        if (chatId.isEmpty() || !chatId.equals(dbChatId) || chatStack == null || chatStack.getChildCount() == 0) {
            if (!chatId.isEmpty()) openChat(chatId);
            return;
        }
        AgentEngine eng = engine == null ? lazyEngine() : engine;
        if (eng != null) eng.restoreCurrentChat(chatId);
        desiredChatId = chatId;
        pendingNewChatId = "";
        pollInFlight = false;
        suppressChatAutoScroll = true;
        restoredChatScrollY = Math.max(0, state.chatScrollY);
        restoreViewportUntilMs = System.currentTimeMillis() + 900L;
        setModeRestoring(MODE_CHAT);
        if (chatScroll != null) {
            chatScroll.scrollTo(0, restoredChatScrollY);
            chatScroll.post(new Runnable() {
                @Override
                public void run() {
                    if (!killed && mode == MODE_CHAT
                        && System.currentTimeMillis() <= restoreViewportUntilMs) {
                        chatScroll.scrollTo(0, restoredChatScrollY);
                    }
                }
            });
        }
    }

    private void restoreVideoInPlace(OpenState state) {
        String bvid = state.videoBvid == null ? "" : state.videoBvid.trim();
        if (bvid.isEmpty() || videoPanel == null) return;
        if (bvid.equals(videoPanel.boundBvid())) {
            videoPanel.resumeAfterPlayer(state.videoTab, state.videoShowConversation, state.videoConvTab);
        } else {
            videoPanel.bind(bvid, state.videoTitle, state.videoCover, state.videoTab);
            videoPanel.resumeAfterPlayer(state.videoTab, state.videoShowConversation, state.videoConvTab);
        }
        setModeRestoring(MODE_VIDEO);
    }

    private void restoreHistoryInPlace(OpenState state) {
        setModeRestoring(MODE_HISTORY);
        if (state.historyCategory != historyCategory) {
            selectHistoryCategory(state.historyCategory);
            return;
        }
        if (historyCategory != HISTORY_CATEGORY_NEW && historyChats.isEmpty()) {
            refreshHistory(false);
        }
        restoreHistoryPos = state.historyFirstPos;
        restoreHistoryOffset = state.historyFirstOffset;
        restoreViewportUntilMs = System.currentTimeMillis() + 900L;
        restoreRecyclerPosition(historyList, state.historyFirstPos, state.historyFirstOffset);
    }

    private void restoreFavoritesInPlace(OpenState state) {
        setModeRestoring(MODE_FAVORITES);
        restoreFavoritesPos = state.favoritesFirstPos;
        restoreFavoritesOffset = state.favoritesFirstOffset;
        restoreViewportUntilMs = System.currentTimeMillis() + 900L;
        restoreRecyclerPosition(favoritesList, state.favoritesFirstPos, state.favoritesFirstOffset);
    }

    private void restoreRecyclerPosition(final RecyclerView list, final int pos, final int offset) {
        if (list == null || pos == RecyclerView.NO_POSITION) return;
        RecyclerView.LayoutManager manager = list.getLayoutManager();
        if (!(manager instanceof LinearLayoutManager)) return;
        final LinearLayoutManager lm = (LinearLayoutManager) manager;
        Runnable apply = new Runnable() {
            @Override
            public void run() {
                if (killed) return;
                if (list.getAdapter() != null && pos >= list.getAdapter().getItemCount()) return;
                lm.scrollToPositionWithOffset(pos, offset);
            }
        };
        if (list.getAdapter() != null && pos < list.getAdapter().getItemCount()) {
            lm.scrollToPositionWithOffset(pos, offset);
        }
        list.post(apply);
    }

    /** Re-apply the restored viewport after a rotation/size change settles (e.g. closing a landscape player). */
    private void reapplyRestoredViewport() {
        if (killed || System.currentTimeMillis() > restoreViewportUntilMs) return;
        if (mode == MODE_CHAT && chatScroll != null) {
            chatScroll.scrollTo(0, restoredChatScrollY);
        } else if (mode == MODE_HISTORY) {
            restoreRecyclerPositionNow(historyList, restoreHistoryPos, restoreHistoryOffset);
        } else if (mode == MODE_FAVORITES) {
            restoreRecyclerPositionNow(favoritesList, restoreFavoritesPos, restoreFavoritesOffset);
        }
    }

    private void restoreRecyclerPositionNow(RecyclerView list, int pos, int offset) {
        if (list == null || pos == RecyclerView.NO_POSITION) return;
        RecyclerView.LayoutManager manager = list.getLayoutManager();
        if (!(manager instanceof LinearLayoutManager)) return;
        if (list.getAdapter() == null || pos >= list.getAdapter().getItemCount()) return;
        ((LinearLayoutManager) manager).scrollToPositionWithOffset(pos, offset);
    }

    void openVideo(String bvid, String title) {
        openVideo(bvid, title, "", -1);
    }

    void openChat(String chatId) {
        if (engine == null) engine = lazyEngine();
        if (engine == null || chatId == null || chatId.isEmpty()) return;
        selectedConversation(chatId);
    }

    private AgentEngine lazyEngine() {
        return AgentEngine.sharedInstance();
    }

    void showAsk(String bvid, String title, double seconds) {
        if (engine == null) engine = lazyEngine();
        this.askBvid = bvid == null ? "" : bvid.trim();
        this.askTitle = title == null ? "" : title.trim();
        this.askSeconds = Math.max(0.0, seconds);
        this.askFramePath = "";
        this.askFrameLabel = "";
        this.askSubmitting = false;
        this.pendingAskQuestion = "";
        this.askThumb.removeAllViews();
        this.askThumb.addView(this.askThumbLabel, new FrameLayout.LayoutParams(-1, -1));
        this.askThumbLabel.setText("截取中…");
        this.askThumbLabel.setVisibility(VISIBLE);
        this.askMetaTitle.setText("正在截取圈选画面…");
        this.askMetaSub.setText("松手自动截取，作为本次提问的图片输入");
        this.askInput.setText("");
        updateAskStatus();
        setMode(MODE_ASK, true);
        main.removeCallbacks(phaseRunnable);
        main.post(phaseRunnable);
    }

    void setAskFrame(String path, String label) {
        this.askFramePath = path == null ? "" : path;
        this.askFrameLabel = label == null ? "" : label;
        this.askThumb.removeAllViews();
        if (!askFramePath.isEmpty()) {
            ImageView image = new ImageView(context);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setBackground(NativeTheme.rounded(isDark() ? 0xFF24262D : 0xFFEDE8DF, dp(10)));
            image.setClipToOutline(true);
            this.askThumb.addView(image, new FrameLayout.LayoutParams(-1, -1));
            Glide.with(context).load(new File(askFramePath)).centerCrop().into(image);
            View ring = new View(context);
            GradientDrawable ringBg = new GradientDrawable();
            ringBg.setColor(0);
            ringBg.setCornerRadius(dp(10));
            ringBg.setStroke(Math.max(1, dp(1.4f)), isDark() ? 0x99FB7299 : 0x88FB7299);
            ring.setBackground(ringBg);
            this.askThumb.addView(ring, new FrameLayout.LayoutParams(-1, -1));
            this.askMetaTitle.setText("已圈选的画面 · " + mmss(askSeconds));
            this.askMetaSub.setText("松手自动截取，作为本次提问的图片输入");
        } else {
            this.askThumb.addView(this.askThumbLabel, new FrameLayout.LayoutParams(-1, -1));
            this.askThumbLabel.setText("截取失败");
            this.askMetaTitle.setText("画面截取失败");
            this.askMetaSub.setText("可以关闭后重新双指画圈");
        }
        updateAskStatus();
        if (!pendingAskQuestion.isEmpty() && !askFramePath.isEmpty()) {
            String q = pendingAskQuestion;
            pendingAskQuestion = "";
            submitAsk(q);
        }
    }

    void markAskFrameFailed() {
        this.askFramePath = "";
        this.pendingAskQuestion = "";
        this.askThumb.removeAllViews();
        this.askThumb.addView(this.askThumbLabel, new FrameLayout.LayoutParams(-1, -1));
        this.askThumbLabel.setText("截取失败");
        this.askMetaTitle.setText("画面截取失败");
        this.askMetaSub.setText("可以关闭后重新双指画圈");
        updateAskStatus();
    }

    void closeDrawer() {
        if (peekDragPreview) {
            finishPeekDragPreview(true, 0f);
            return;
        }
        if (mode == MODE_COLLAPSED || mode == MODE_HIDDEN) return;
        hideKeyboard();
        if (!peekAllowedByHost || peekHidden) {
            setMode(MODE_HIDDEN, true);
        } else {
            setMode(MODE_COLLAPSED, true);
        }
        clearArAskSession();
        if (host != null) host.onDrawerClosed();
    }

    private boolean isExpandedMode(int value) {
        return value == MODE_HISTORY || value == MODE_CHAT || value == MODE_ASK || value == MODE_VIDEO
            || value == MODE_FAVORITES;
    }

    private int targetHeightFor(int value) {
        if (value == MODE_HISTORY) return historyHeight();
        if (value == MODE_FAVORITES) return historyHeight();
        if (value == MODE_CHAT) return chatHeight();
        if (value == MODE_ASK) return askHeight();
        if (value == MODE_VIDEO) return videoHeight();
        if (value == MODE_COLLAPSED) return peekHeight();
        return 0;
    }

    private int sheetHeight() {
        ViewGroup.LayoutParams lp = sheet.getLayoutParams();
        if (lp != null && lp.height > 0) return Math.max(0, lp.height - sheetBleed);
        return sheet.getVisibility() == VISIBLE ? sheet.getHeight() : 0;
    }

    /** Video AI panel runs edge-to-edge; its own scrolling content keeps the nav-bar clearance. */
    private void applySheetBottomInset(int value) {
        if (sheetContent == null) return;
        int bottom = value == MODE_VIDEO ? 0 : navInset;
        if (sheetContent.getPaddingBottom() != bottom) {
            sheetContent.setPadding(0, 0, 0, bottom);
        }
    }

    private void applyModePanels(int value) {
        applySheetBottomInset(value);
        applyBackdropStyle();
        cancelPanelAnimator();
        peekSlot.animate().cancel();
        boolean collapsed = value == MODE_COLLAPSED;
        peekSlot.setAlpha(1f);
        peekSlot.setTranslationY(0f);
        peekSlot.setVisibility(collapsed ? VISIBLE : GONE);
        resetPanelAlphas();
        historyPanel.setVisibility(value == MODE_HISTORY ? VISIBLE : GONE);
        chatPanel.setVisibility(value == MODE_CHAT ? VISIBLE : GONE);
        askPanel.setVisibility(value == MODE_ASK ? VISIBLE : GONE);
        if (videoPanel != null) videoPanel.setVisibility(value == MODE_VIDEO ? VISIBLE : GONE);
        favoritesPanel.setVisibility(value == MODE_FAVORITES ? VISIBLE : GONE);
        if (panelHost != null) {
            panelHost.setVisibility(isExpandedMode(value) ? VISIBLE : GONE);
            panelHost.setAlpha(1f);
            panelHost.setTranslationY(0f);
        }
    }

    private View panelFor(int value) {
        if (value == MODE_HISTORY) return historyPanel;
        if (value == MODE_CHAT) return chatPanel;
        if (value == MODE_ASK) return askPanel;
        if (value == MODE_VIDEO) return videoPanel;
        if (value == MODE_FAVORITES) return favoritesPanel;
        return null;
    }

    private void resetPanelAlphas() {
        historyPanel.setAlpha(1f);
        historyPanel.setTranslationY(0f);
        chatPanel.setAlpha(1f);
        chatPanel.setTranslationY(0f);
        askPanel.setAlpha(1f);
        askPanel.setTranslationY(0f);
        favoritesPanel.setAlpha(1f);
        favoritesPanel.setTranslationY(0f);
        if (videoPanel != null) {
            videoPanel.setAlpha(1f);
            videoPanel.setTranslationY(0f);
        }
        if (panelHost != null) {
            panelHost.setAlpha(1f);
            panelHost.setTranslationY(0f);
        }
    }

    private void cancelPanelAnimator() {
        if (panelAnimator != null) {
            ValueAnimator animator = panelAnimator;
            panelAnimator = null;
            animator.cancel();
        }
    }

    /** Stop a peek-view swap and keep only the current peek view at full opacity. */
    private void cancelPeekSwap() {
        if (peekSwapAnimator != null) {
            ValueAnimator animator = peekSwapAnimator;
            peekSwapAnimator = null;
            animator.cancel();
        }
        if (peekSlot == null) return;
        for (int i = peekSlot.getChildCount() - 1; i >= 0; i -= 1) {
            View child = peekSlot.getChildAt(i);
            if (child != peekView) peekSlot.removeViewAt(i);
        }
        if (peekView != null) {
            peekView.setAlpha(1f);
            peekView.setTranslationY(0f);
        }
    }

    /**
     * Cross-fade the previous drawer layer into the incoming panel in place. When
     * opening from the collapsed peek the peek bar fades out while the panel fades
     * in instead of popping away on the first frame.
     */
    private void showPanelCrossfade(int previous, int nextMode) {
        applySheetBottomInset(nextMode);
        cancelPanelAnimator();
        final boolean fromPeek = previous == MODE_COLLAPSED;
        final View next = panelFor(nextMode);
        View old = isExpandedMode(previous) ? panelFor(previous) : null;
        if (old == next) old = null;
        resetPanelAlphas();
        historyPanel.setVisibility(historyPanel == next || historyPanel == old ? VISIBLE : GONE);
        chatPanel.setVisibility(chatPanel == next || chatPanel == old ? VISIBLE : GONE);
        askPanel.setVisibility(askPanel == next || askPanel == old ? VISIBLE : GONE);
        if (videoPanel != null) videoPanel.setVisibility(videoPanel == next || videoPanel == old ? VISIBLE : GONE);
        favoritesPanel.setVisibility(favoritesPanel == next || favoritesPanel == old ? VISIBLE : GONE);
        if (panelHost != null) {
            panelHost.setVisibility(VISIBLE);
            panelHost.setAlpha(1f);
            panelHost.setTranslationY(0f);
        }
        peekSlot.animate().cancel();
        if (fromPeek) {
            peekSlot.setVisibility(VISIBLE);
            peekSlot.setAlpha(1f);
            peekSlot.setTranslationY(0f);
        } else {
            peekSlot.setVisibility(GONE);
            peekSlot.setAlpha(1f);
            peekSlot.setTranslationY(0f);
        }
        if (old != null) {
            old.setAlpha(1f);
            old.setTranslationY(0f);
            old.bringToFront();
        }
        if (next == null) return;
        next.setVisibility(VISIBLE);
        next.setAlpha(0f);
        next.bringToFront();
        final View fadingOut = old;
        final float shift = dp(10f);
        final float peekShift = dp(3f);
        next.setTranslationY(shift * 0.5f);
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(230L);
        animator.setInterpolator(DrawerMotion.easeOut());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = ((Float) animation.getAnimatedValue()).floatValue();
                next.setAlpha(t);
                next.setTranslationY(shift * 0.5f * (1f - t));
                if (fadingOut != null) fadingOut.setAlpha(1f - t);
                if (fromPeek) {
                    peekSlot.setAlpha(1f - t);
                    peekSlot.setTranslationY(-peekShift * t);
                }
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
                next.setAlpha(1f);
                next.setTranslationY(0f);
                if (fadingOut != null) {
                    fadingOut.setAlpha(1f);
                    fadingOut.setTranslationY(0f);
                }
                if (fromPeek) {
                    peekSlot.setAlpha(1f);
                    peekSlot.setTranslationY(0f);
                }
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (panelAnimator == animation) panelAnimator = null;
                if (cancelled) return;
                next.setAlpha(1f);
                next.setTranslationY(0f);
                if (fadingOut != null && fadingOut != next) {
                    fadingOut.setVisibility(GONE);
                    fadingOut.setAlpha(1f);
                    fadingOut.setTranslationY(0f);
                }
                if (fromPeek) {
                    peekSlot.setVisibility(GONE);
                    peekSlot.setAlpha(1f);
                    peekSlot.setTranslationY(0f);
                }
            }
        });
        panelAnimator = animator;
        animator.start();
    }

    private void animateSheetY(final float fromY, final float toY, final float fromAlpha, final float toAlpha,
                               long duration, final Runnable endAction) {
        if (sheetAnimator != null) {
            sheetAnimator.cancel();
            sheetAnimator = null;
        }
        boolean layered = sheet.getWidth() > 0 && sheetHeight() > 0;
        if (layered) sheet.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        setBlurPausedForDrawer(true);
        sheetAnimator = ValueAnimator.ofFloat(0f, 1f);
        sheetAnimator.setDuration(Math.max(80L, duration));
        sheetAnimator.setInterpolator(DrawerMotion.easeOut());
        sheetAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = ((Float) animation.getAnimatedValue()).floatValue();
                float y = fromY + (toY - fromY) * t;
                sheet.setTranslationY(y);
                float alpha = fromAlpha + (toAlpha - fromAlpha) * t;
                scrimAlpha = alpha;
                if (alpha > 0.001f && scrim.getVisibility() != VISIBLE) scrim.setVisibility(VISIBLE);
                scrim.setAlpha(alpha);
                updateShadowForSheet();
            }
        });
        sheetAnimator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (sheetAnimator == animation) {
                    sheetAnimator = null;
                    sheet.setLayerType(View.LAYER_TYPE_NONE, null);
                    if (!isExpandedMode(mode)) setBlurPausedForDrawer(false);
                }
                if (!cancelled) {
                    if (endAction != null) endAction.run();
                    flushDeferredChatRender();
                }
            }
        });
        sheetAnimator.start();
    }

    private void flushDeferredChatRender() {
        if (!chatRenderPending || mode != MODE_CHAT) return;
        chatRenderPending = false;
        pollHasResult = true;
        renderChat();
    }

    private void resetChatPanelForOpen() {
        chatRenderPending = false;
        suppressChatAutoScroll = false;
        chatRowViews.clear();
        chatRowSignatures.clear();
        chatExpanded.clear();
        chatCollapsed.clear();
        chatRenderedChatId = "";
        chatTitle.setText("对话");
        chatBadge.setVisibility(GONE);
        chatSub.setText("正在加载对话…");
        chatPending.setVisibility(GONE);
        if (chatStack == null) return;
        chatStack.removeAllViews();
        TextView placeholder = new TextView(context);
        placeholder.setText("正在加载对话…");
        placeholder.setTextColor(drawerMuted());
        placeholder.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        placeholder.setGravity(Gravity.CENTER);
        placeholder.setPadding(0, dp(40), 0, dp(40));
        chatStack.addView(placeholder, new LinearLayout.LayoutParams(-1, -2));
        chatInput.setHint("输入消息…");
    }

    /** Start a fresh general (non-video) conversation directly in the drawer. */
    void openNewChat() {
        if (!prepareFreshChat()) return;
        if (mode == MODE_CHAT) {
            schedulePoll(0L);
        } else {
            setMode(MODE_CHAT, true);
        }
    }

    void setMode(int nextMode, boolean animate) {
        if (killed) return;
        if (nextMode != MODE_HIDDEN && !restoringOpenState) suppressedOpenState = null;
        abortPeekDragPreview();
        if (nextMode == MODE_COLLAPSED && (!peekAllowedByHost || peekHidden)) nextMode = MODE_HIDDEN;
        int previous = mode;
        cancelPanelAnimator();
        cancelPeekSwap();
        mode = nextMode;
        if (nextMode == MODE_HISTORY) {
            ensureHistoryContentVisibleForMode();
        }
        boolean expanded = isExpandedMode(nextMode);
        if (expanded) {
            ViewParent p = getParent();
            if (p instanceof ViewGroup) ((ViewGroup) p).bringChildToFront(this);
        }
        int target = targetHeightFor(nextMode);
        int oldHeight = sheetHeight();
        if (sheetAnimator != null) {
            sheetAnimator.cancel();
            sheetAnimator = null;
        }
        boolean animateNow = animate && previous != nextMode && (oldHeight != target || previous == MODE_COLLAPSED || nextMode == MODE_COLLAPSED || nextMode == MODE_HIDDEN);
        if (!animateNow) {
            applyModePanels(nextMode);
            applySheetHeight(target);
            sheet.setTranslationY(0f);
            sheet.setAlpha(1f);
            sheet.setVisibility(target <= 0 ? GONE : VISIBLE);
            scrimAlpha = expanded ? 1f : 0f;
            scrim.setAlpha(scrimAlpha);
            scrim.setVisibility(expanded ? VISIBLE : GONE);
            updateShadowForSheet();
            setBlurPausedForDrawer(expanded);
        } else if (nextMode == MODE_HIDDEN) {
            // Fullscreen video: slide the expanded sheet completely away.
            applyModePanels(previous);
            final int slideHeight = Math.max(oldHeight, target);
            applySheetHeight(slideHeight);
            sheet.setVisibility(VISIBLE);
            sheet.setAlpha(1f);
            float startY = Math.max(0f, sheet.getTranslationY());
            scrim.setVisibility(VISIBLE);
            scrim.setAlpha(scrimAlpha);
            float closeFraction = (slideHeight - startY) / Math.max(1f, slideHeight);
            animateSheetY(startY, slideHeight, scrimAlpha, 0f,
                DrawerMotion.durationFor(false, closeFraction), new Runnable() {
                @Override
                public void run() {
                    applyModePanels(MODE_HIDDEN);
                    applySheetHeight(0);
                    sheet.setTranslationY(0f);
                    sheet.setAlpha(1f);
                    sheet.setVisibility(GONE);
                    scrimAlpha = 0f;
                    scrim.setAlpha(0f);
                    scrim.setVisibility(GONE);
                    updateShadowForSheet();
                }
            });
        } else if (nextMode == MODE_COLLAPSED && previous != MODE_HIDDEN && previous != MODE_COLLAPSED) {
            // Collapse in place: shrink the sheet back to the resident peek while the
            // outgoing panel cross-fades into the peek bar, so the final frame never
            // pops a different layout onto the screen.
            applyModePanels(previous);
            final float startHeight = Math.max(1f, oldHeight);
            final float endHeight = Math.max(1f, target);
            final float startY = Math.max(0f, sheet.getTranslationY());
            final float startAlpha = scrimAlpha;
            sheet.setVisibility(VISIBLE);
            sheet.setAlpha(1f);
            scrim.setVisibility(VISIBLE);
            scrim.setAlpha(startAlpha);
            if (panelHost != null) {
                panelHost.setVisibility(VISIBLE);
                panelHost.setAlpha(1f);
                panelHost.setTranslationY(0f);
            }
            peekSlot.setVisibility(VISIBLE);
            peekSlot.setAlpha(0f);
            peekSlot.setTranslationY(-dp(4f));
            if (sheet.getWidth() > 0) sheet.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            setBlurPausedForDrawer(true);
            float closeFraction = Math.max(0f, Math.min(1f, (startHeight - startY) / startHeight));
            ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(Math.max(200L, DrawerMotion.durationFor(false, closeFraction)));
            animator.setInterpolator(DrawerMotion.easeOut());
            animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    float t = ((Float) animation.getAnimatedValue()).floatValue();
                    int h = Math.round(startHeight + (endHeight - startHeight) * t);
                    applySheetHeight(h);
                    sheet.setTranslationY(startY * (1f - t));
                    float alpha = startAlpha * (1f - t);
                    scrimAlpha = alpha;
                    if (alpha > 0.001f && scrim.getVisibility() != VISIBLE) scrim.setVisibility(VISIBLE);
                    scrim.setAlpha(alpha);
                    if (panelHost != null) {
                        panelHost.setAlpha(1f - t);
                        panelHost.setTranslationY(dp(8f) * t);
                    }
                    peekSlot.setAlpha(t);
                    peekSlot.setTranslationY(-dp(4f) * (1f - t));
                    updateShadowForSheet();
                }
            });
            animator.addListener(new AnimatorListenerAdapter() {
                private boolean cancelled;

                @Override
                public void onAnimationCancel(Animator animation) {
                    cancelled = true;
                    if (panelHost != null) {
                        panelHost.setAlpha(1f);
                        panelHost.setTranslationY(0f);
                    }
                    peekSlot.setAlpha(1f);
                    peekSlot.setTranslationY(0f);
                }

                @Override
                public void onAnimationEnd(Animator animation) {
                    if (sheetAnimator == animation) {
                        sheetAnimator = null;
                        sheet.setLayerType(View.LAYER_TYPE_NONE, null);
                        if (!isExpandedMode(mode)) setBlurPausedForDrawer(false);
                    }
                    if (cancelled || mode != MODE_COLLAPSED) return;
                    applyModePanels(MODE_COLLAPSED);
                    applySheetHeight(targetHeightFor(MODE_COLLAPSED));
                    sheet.setTranslationY(0f);
                    sheet.setAlpha(1f);
                    sheet.setVisibility(VISIBLE);
                    scrimAlpha = 0f;
                    scrim.setAlpha(0f);
                    scrim.setVisibility(GONE);
                    updateShadowForSheet();
                }
            });
            sheetAnimator = animator;
            animator.start();
        } else if (nextMode == MODE_COLLAPSED) {
            // Reveal the home peek when returning from a hidden/fullscreen state.
            applyModePanels(MODE_COLLAPSED);
            applySheetHeight(target);
            sheet.setVisibility(VISIBLE);
            sheet.setAlpha(1f);
            scrimAlpha = 0f;
            scrim.setAlpha(0f);
            scrim.setVisibility(GONE);
            if (animate) {
                sheet.setTranslationY(target);
                updateShadowForSheet();
                animatePeekSlide(target, 0f, 1f, 1f, DrawerMotion.OPEN_MS, new Runnable() {
                    @Override
                    public void run() {
                        sheet.setTranslationY(0f);
                        updateShadowForSheet();
                    }
                });
            } else {
                sheet.setTranslationY(0f);
                updateShadowForSheet();
                setBlurPausedForDrawer(false);
            }
        } else {
            // Opening or switching expanded modes: lay out the new panel at its full height,
            // start it translated below so the sheet slides up cleanly from the previous height.
            showPanelCrossfade(previous, nextMode);
            applySheetHeight(target);
            sheet.setVisibility(VISIBLE);
            sheet.setAlpha(1f);
            float delta = Math.max(0f, target - oldHeight);
            float startY = previous == MODE_COLLAPSED
                ? delta + Math.max(0f, sheet.getTranslationY())
                : ((previous == MODE_HIDDEN) ? delta : Math.max(delta, Math.max(0f, sheet.getTranslationY())));
            sheet.setTranslationY(startY);
            float endAlpha = nextMode == MODE_COLLAPSED ? 0f : 1f;
            scrim.setVisibility(scrimAlpha > 0.001f ? VISIBLE : GONE);
            scrim.setAlpha(scrimAlpha);
            updateShadowForSheet();
            float openFraction = (startY - 0f) / Math.max(1f, target);
            final float finalScrim = endAlpha;
            animateSheetY(startY, 0f, scrimAlpha, endAlpha,
                DrawerMotion.durationFor(true, openFraction), new Runnable() {
                @Override
                public void run() {
                    scrimAlpha = finalScrim;
                    scrim.setAlpha(finalScrim);
                    scrim.setVisibility(finalScrim > 0.001f ? VISIBLE : GONE);
                    sheet.setTranslationY(0f);
                    sheet.setAlpha(1f);
                    updateShadowForSheet();
                }
            });
        }
        activateMode(nextMode, previous != MODE_CHAT && nextMode == MODE_CHAT);
    }

    private void activateMode(int nextMode, boolean resetChatPanel) {
        if (nextMode == MODE_HISTORY) {
            ensureHistoryContentVisibleForMode();
            main.removeCallbacks(historyRefreshRunnable);
            historyRefreshPosted = false;
            if (!restoringOpenState) refreshHistory(false);
        }
        if (nextMode == MODE_FAVORITES) {
            if (!restoringOpenState) prepareFavoritesOpen(false);
        }
        if (nextMode == MODE_CHAT) {
            if (resetChatPanel && !restoringOpenState) resetChatPanelForOpen();
            main.removeCallbacks(pollRunnable);
            schedulePoll(0L);
        } else {
            main.removeCallbacks(pollRunnable);
        }
        if (nextMode == MODE_ASK || nextMode == MODE_CHAT) {
            main.removeCallbacks(phaseRunnable);
            main.post(phaseRunnable);
        } else {
            main.removeCallbacks(phaseRunnable);
        }
        if (nextMode != MODE_VIDEO && videoPanel != null) videoPanel.unbind();
        if (host != null) host.onDrawerModeChanged(nextMode);
    }

    private void updateSheetHeightInstant(int target) {
        if (mode == MODE_COLLAPSED || mode == MODE_HIDDEN) applySheetHeight(target <= 0 && mode == MODE_HIDDEN ? 0 : target);
        if (target <= 0) sheet.setVisibility(GONE);
    }

    private void applySheetHeight(int height) {
        int bounded = Math.max(0, Math.min(rootHeight(), height));
        int layoutHeight = bounded <= 0 ? 0 : bounded + sheetBleed;
        int bottomMargin = bounded <= 0 ? 0 : -sheetBleed;
        ViewGroup.LayoutParams raw = sheet.getLayoutParams();
        FrameLayout.LayoutParams lp = raw instanceof FrameLayout.LayoutParams
            ? (FrameLayout.LayoutParams) raw
            : new FrameLayout.LayoutParams(-1, layoutHeight, Gravity.BOTTOM);
        if (lp.height != layoutHeight || lp.width != -1 || lp.bottomMargin != bottomMargin
            || lp.gravity != Gravity.BOTTOM || !(raw instanceof FrameLayout.LayoutParams)) {
            lp.width = -1;
            lp.height = layoutHeight;
            lp.gravity = Gravity.BOTTOM;
            lp.bottomMargin = bottomMargin;
            // Extend the sheet background past the bottom edge so stroke anti-aliasing
            // or the gesture-nav inset can never show a thin seam above the screen edge.
            sheet.setLayoutParams(lp);
        }
        // A rotation can swap visibility and sheet height during the same layout pass:
        // the layout parameters then already look up to date while the sheet still
        // holds its pre-rotation measured height and expanded frame. Force a fresh
        // measure/layout on the next frame whenever the sheet bounds are stale.
        if (sheet.getVisibility() == VISIBLE && (sheet.getMeasuredHeight() != layoutHeight
            || sheet.getHeight() != layoutHeight || sheet.getWidth() != getWidth())) {
            sheet.forceLayout();
            sheet.requestLayout();
            if (!sheetRelayoutPosted) {
                sheetRelayoutPosted = true;
                sheet.post(sheetRelayoutRunnable);
            }
        }
        updateShadowForSheet();
    }

    private void updateShadowForSheet() {
        // Intentionally no shadow/backdrop behind the drawer; only the rounded sheet surface.
    }

    private int rootHeight() {
        if (getHeight() > 0) return getHeight();
        if (overlayHeightCache > 0) return overlayHeightCache;
        return context.getResources().getDisplayMetrics().heightPixels;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (h > 0) {
            overlayHeightCache = h;
            if (mode == MODE_COLLAPSED || mode == MODE_HIDDEN) {
                applySheetHeight(mode == MODE_HIDDEN ? 0 : peekHeight());
            } else if (mode == MODE_HISTORY) applySheetHeight(historyHeight());
            else if (mode == MODE_FAVORITES) applySheetHeight(historyHeight());
            else if (mode == MODE_CHAT) applySheetHeight(chatHeight());
            else if (mode == MODE_ASK) applySheetHeight(askHeight());
            else if (mode == MODE_VIDEO) applySheetHeight(videoHeight());
        }
        if (System.currentTimeMillis() <= restoreViewportUntilMs) {
            post(new Runnable() {
                @Override
                public void run() {
                    reapplyRestoredViewport();
                }
            });
        }
    }

    private int peekHeight() {
        return peekHeightFor(peekView);
    }

    private static void forceLayoutTree(View view) {
        if (view == null) return;
        view.forceLayout();
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i += 1) {
                forceLayoutTree(group.getChildAt(i));
            }
        }
    }

    /**
     * Measure a peek view's intrinsic height once when it is swapped in. The
     * peek slot is then pinned to that height so widening the sheet while a peek
     * drag/open animation runs can never stretch the inner peek view (which used
     * to leave the closed drawer stuck at a half-open height with a blank gap).
     */
    private int measurePeekContentHeight(View peek) {
        if (peek == null) return NativeTheme.dp(context, 68.0f);
        int width = Math.max(1, getWidth() > 0 ? getWidth() : context.getResources().getDisplayMetrics().widthPixels);
        forceLayoutTree(peek);
        peek.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        int measured = peek.getMeasuredHeight();
        if (measured <= 0 && peek.getLayoutParams() != null && peek.getLayoutParams().height > 0) {
            measured = peek.getLayoutParams().height;
        }
        if (measured <= 0) measured = NativeTheme.dp(context, 68.0f);
        return measured;
    }

    private int peekHeightFor(View peek) {
        int h = NativeTheme.dp(context, 28.0f) + navInset;
        if (peek == null) return h + NativeTheme.dp(context, 68.0f);
        if (peek == this.peekView && this.peekContentHeight > 0) return h + this.peekContentHeight;
        return h + measurePeekContentHeight(peek);
    }

    private int historyHeight() {
        return Math.min(Math.round(rootHeight() * 0.72f), rootHeight() - dp(64));
    }

    private int chatHeight() {
        return Math.min(Math.round(rootHeight() * 0.92f), rootHeight() - dp(44));
    }

    private int askHeight() {
        return Math.min(Math.round(rootHeight() * 0.80f), rootHeight() - dp(64));
    }

    /** Video AI window grows upward until its top edge sits exactly at the video bottom. */
    private int videoHeight() {
        int root = Math.max(1, rootHeight());
        int minH = Math.min(dp(160), root);
        int bottom = host == null ? 0 : host.currentVideoBottom();
        if (bottom > 0 && bottom < root) {
            int h = root - bottom;
            return Math.max(minH, Math.min(root, h));
        }
        int fallback = Math.min(Math.round(root * 0.58f), root - dp(48));
        return Math.max(minH, fallback);
    }

    /** Called when the player's video stage height/bottom changes, keeping an open panel flush underneath. */
    void refreshVideoDrawerHeight() {
        if (killed) return;
        if (mode != MODE_VIDEO || sheetAnimator != null || sheet.getVisibility() != VISIBLE) return;
        int target = videoHeight();
        if (Math.abs(sheetHeight() - target) > 1) {
            applySheetHeight(target);
            sheet.setTranslationY(0f);
            sheet.setAlpha(1f);
        }
    }

    private int dp(float value) {
        return NativeTheme.dp(context, value);
    }

    protected boolean isDark() {
        return this.forcedDark || NativeTheme.isDark(context);
    }

    protected boolean isForcedDark() {
        return this.forcedDark;
    }

    /** Home 抖音视频流 forces a dark drawer; other tabs restore the app theme. */
    protected void setDrawerForcedDark(boolean value) {
        if (this.forcedDark == value) return;
        this.forcedDark = value;
        applyDrawerTheme();
    }

    /** True while the drawer is attached to an active player window. */
    private boolean videoGlassActive() {
        if (host == null) return false;
        try {
            String bvid = host.currentVideoBvid();
            return bvid != null && !bvid.trim().isEmpty();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * One glass material for the whole video drawer: use the exact same blur
     * radius and tint as the player's bottom 3-button dock so the peek/dock,
     * expanded sheet and rounded corners read as one continuous frosted panel.
     */
    private void applyBackdropStyle() {
        if (sheetBackdrop == null) return;
        boolean dark = isDark();
        // Maximize blur for every drawer mode; the video drawer keeps the light
        // dock glass tint so it matches the player pages and bottom controls.
        sheetBackdrop.setBlurRadiusDp(NativeTheme.DRAWER_BLUR_DP);
        if (videoGlassActive() || mode == MODE_VIDEO) {
            sheetBackdrop.setTint(NativeTheme.videoGlassTint(context, dark));
        } else {
            sheetBackdrop.setTint(NativeTheme.drawerTint(context, dark));
        }
    }

    private void applyDrawerTheme() {
        boolean dark = isDark();
        if (sheetBgDrawable != null) {
            sheetBgDrawable.setColor(NativeTheme.drawerSheet(context, dark));
            sheetBgDrawable.setStroke(0, 0);
        }
        applyBackdropStyle();
        if (gripBarView != null) {
            gripBarView.setBackground(NativeTheme.rounded(dark ? 0x40FFFFFF : 0x2E111827, dp(2)));
        }
        for (int i = 0; i < hairlines.size(); i += 1) {
            hairlines.get(i).setBackgroundColor(NativeTheme.hairline(context, dark));
        }
        for (int i = 0; i < shortcutItems.size(); i += 1) {
            shortcutItems.get(i).setBackground(NativeTheme.rounded(dark ? 0x14FFFFFF : 0x0A111827, dp(14)));
            if (i < shortcutIcons.size()) {
                shortcutIcons.get(i).setColorFilter(drawerMuted(dark));
            }
            if (i < shortcutLabels.size()) {
                shortcutLabels.get(i).setTextColor(drawerMuted(dark));
            }
        }
        if (historyTabIndicator != null) {
            historyTabIndicator.setBackground(NativeTheme.rounded(NativeTheme.tabPill(context, dark), dp(10)));
        }
        styleHistoryCategoryTab(historyTabVideo, historyCategory == HISTORY_CATEGORY_VIDEO);
        styleHistoryCategoryTab(historyTabNew, historyCategory == HISTORY_CATEGORY_NEW);
        styleHistoryCategoryTab(historyTabChat, historyCategory == HISTORY_CATEGORY_CHAT);
        if (historyHint != null) historyHint.setTextColor(drawerSubtle(dark));
        if (historyNewInputBox != null) historyNewInputBox.applyTheme(dark, drawerBackdropSource);
        if (historyNewInput != null) {
            historyNewInput.setTextColor(NativeTheme.foreground(context, dark));
            historyNewInput.setHintTextColor(drawerHint(dark));
        }
        if (historyNewSend != null) historyNewSend.setBackground(NativeTheme.circle(accent()));
        if (historyNewPresetsHost != null) buildNewQuestionPresets();
        if (favoritesStatus != null) favoritesStatus.setTextColor(drawerMuted(dark));
        if (chatTitle != null) chatTitle.setTextColor(NativeTheme.foreground(context, dark));
        if (chatSub != null) chatSub.setTextColor(drawerMuted(dark));
        if (chatBadge != null) {
            chatBadge.setBackground(NativeTheme.rounded(dark ? SOFT_DARK : SOFT_LIGHT, dp(9)));
        }
        if (chatPending != null) {
            chatPending.setBackground(NativeTheme.rounded(dark ? 0x33FB7299 : 0x14FB7299, dp(10)));
        }
        if (chatInputBox != null) chatInputBox.applyTheme(dark, drawerBackdropSource);
        if (chatInput != null) {
            chatInput.setTextColor(NativeTheme.foreground(context, dark));
            chatInput.setHintTextColor(drawerHint(dark));
        }
        if (askInput != null) {
            askInput.setTextColor(NativeTheme.foreground(context, dark));
            askInput.setHintTextColor(drawerHint(dark));
        }
        if (historyAdapter != null) historyAdapter.notifyDataSetChanged();
        if (favoritesAdapter != null) favoritesAdapter.notifyDataSetChanged();
        sheet.invalidateOutline();
        sheet.invalidate();
        invalidate();
    }

    private int accent() {
        return isDark() ? ACCENT_DARK : ACCENT_LIGHT;
    }

    private static int navBarHeight(Context context) {
        int id = context.getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return id > 0 ? context.getResources().getDimensionPixelSize(id) : 0;
    }

    private String mmss(double seconds) {
        long total = Math.max(0L, Math.round(seconds));
        return String.format(Locale.US, "%02d:%02d", total / 60, total % 60);
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
            View focus = findFocus();
            if (imm != null && focus != null) imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------ history

    private void scheduleHistoryRefresh() {
        if (historyRefreshPosted || mode != MODE_HISTORY) return;
        historyRefreshPosted = true;
        main.postDelayed(historyRefreshRunnable, 1400L);
    }

    /** Load just one lightweight page off the UI thread; bind rows lazily. */
    private void refreshHistory(boolean force) {
        if (engine == null) engine = lazyEngine();
        if (engine == null || historyList == null) return;
        if (historyCategory == HISTORY_CATEGORY_NEW) return;
        if (historyLoading && !force) return;
        final boolean videoOnly = historyCategory == HISTORY_CATEGORY_VIDEO;
        final AgentEngine currentEngine = engine;
        final int generation = ++historyGeneration;
        historyLoading = true;
        try {
            historyPool.execute(new Runnable() {
                @Override
                public void run() {
                    List<AgentModels.Chat> page = new ArrayList<>();
                    int total = 0;
                    try {
                        total = currentEngine.chatCount(videoOnly);
                        page = currentEngine.listChatsPage(0, HISTORY_PAGE_SIZE, videoOnly);
                    } catch (Throwable ignored) {
                    }
                    StringBuilder sig = new StringBuilder();
                    sig.append(videoOnly ? "v|" : "c|");
                    for (int i = 0; i < page.size(); i += 1) {
                        AgentModels.Chat chat = page.get(i);
                        if (chat == null) continue;
                        sig.append(chat.id).append('|').append(chat.updatedAt).append('|')
                            .append(chat.title).append('|').append(chat.state).append(';');
                        if (videoOnly) {
                            JSONObject bundle = chat.sidebarBundle;
                            sig.append(bundle == null ? "-" : (bundle.optLong("revision", 0L) + ":" + bundle.optString("phase", "")
                                + ":" + bundle.optString("up_name", "") + ":" + bundle.optString("cover", ""))).append('|')
                                .append(chat.clipCount).append('|')
                                .append(chat.steps == null ? 0 : chat.steps.size()).append(';');
                        }
                    }
                    sig.append('#').append(total);
                    final String nextSig = sig.toString();
                    final List<AgentModels.Chat> rows = page;
                    final int totalCount = total;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (killed || generation != historyGeneration) return;
                            historyLoading = false;
                            if (nextSig.equals(historySignature)) {
                                finishHistoryLoading();
                                scheduleHistoryRefresh();
                                return;
                            }
                            int savedPos = RecyclerView.NO_POSITION;
                            int savedOffset = 0;
                            if (historyList != null && historyCategory != HISTORY_CATEGORY_NEW
                                && historyList.getLayoutManager() instanceof LinearLayoutManager) {
                                LinearLayoutManager hlm = (LinearLayoutManager) historyList.getLayoutManager();
                                savedPos = hlm.findFirstVisibleItemPosition();
                                if (savedPos != RecyclerView.NO_POSITION) {
                                    View first = hlm.findViewByPosition(savedPos);
                                    if (first != null) savedOffset = first.getTop() - historyList.getPaddingTop();
                                }
                            }
                            final int keepPos = savedPos;
                            final int keepOffset = savedOffset;
                            Runnable apply = new Runnable() {
                                @Override
                                public void run() {
                                    if (killed || generation != historyGeneration) return;
                                    historySignature = nextSig;
                                        historyCategoryLoading = false;
                                        historyChats.clear();
                                        for (int i = 0; i < rows.size(); i += 1) {
                                            AgentModels.Chat chat = rows.get(i);
                                            if (chat != null && chat.id != null && !chat.id.isEmpty()) historyChats.add(chat);
                                        }
                                        historyNextOffset = rows.size();
                                        historyHasMore = rows.size() >= HISTORY_PAGE_SIZE && rows.size() < totalCount;
                                        historyLoadQueued = false;
                                        if (historyAdapter != null) historyAdapter.notifyDataSetChanged();
                                        if (keepPos != RecyclerView.NO_POSITION) {
                                            restoreRecyclerPosition(historyList, keepPos, keepOffset);
                                        }
                                        if (historyList != null && historyCategory != HISTORY_CATEGORY_NEW) {
                                            historyList.setVisibility(VISIBLE);
                                            historyList.animate().cancel();
                                            historyList.animate().alpha(1f).translationX(0f)
                                                .setDuration(190L).setInterpolator(DrawerMotion.easeOut()).start();
                                        }
                                    scheduleHistoryRefresh();
                                }
                            };
                            if (sheetAnimator != null && mode == MODE_HISTORY) {
                                main.postDelayed(apply, DrawerMotion.OPEN_MS + 30L);
                            } else {
                                apply.run();
                            }
                        }
                    });
                }
            });
        } catch (Throwable ignored) {
            historyLoading = false;
            finishHistoryLoading();
        }
    }

    private void finishHistoryLoading() {
        historyCategoryLoading = false;
        if (this.historyList != null && historyCategory != HISTORY_CATEGORY_NEW) {
            this.historyList.setVisibility(VISIBLE);
            if (Math.abs(this.historyList.getAlpha() - 1f) > 0.001f
                || Math.abs(this.historyList.getTranslationX()) > 0.5f) {
                this.historyList.animate().cancel();
                this.historyList.animate().alpha(1f).translationX(0f)
                    .setDuration(170L).setInterpolator(DrawerMotion.easeOut()).start();
            } else {
                this.historyList.setAlpha(1f);
                this.historyList.setTranslationX(0f);
            }
        }
        if (this.historyAdapter != null) this.historyAdapter.notifyDataSetChanged();
    }

    private void scheduleHistoryPage() {
        if (historyLoading || historyLoadQueued || !historyHasMore || engine == null
            || historyCategoryLoading || historyCategory == HISTORY_CATEGORY_NEW) return;
        historyLoadQueued = true;
        final int generation = historyGeneration;
        final int offset = historyNextOffset;
        final boolean videoOnly = historyCategory == HISTORY_CATEGORY_VIDEO;
        final AgentEngine currentEngine = engine;
        try {
            historyPool.execute(new Runnable() {
                @Override
                public void run() {
                    List<AgentModels.Chat> page = new ArrayList<>();
                    int total = 0;
                    try {
                        total = currentEngine.chatCount(videoOnly);
                        page = currentEngine.listChatsPage(offset, HISTORY_PAGE_SIZE, videoOnly);
                    } catch (Throwable ignored) {
                    }
                    final int used = page.size();
                    final boolean more = used >= HISTORY_PAGE_SIZE && offset + used < total;
                    final List<AgentModels.Chat> rows = page;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            historyLoadQueued = false;
                            if (killed || generation != historyGeneration) return;
                            int before = historyChats.size();
                            for (int i = 0; i < rows.size(); i += 1) {
                                AgentModels.Chat chat = rows.get(i);
                                if (chat != null && chat.id != null && !chat.id.isEmpty()) historyChats.add(chat);
                            }
                            int added = historyChats.size() - before;
                            historyNextOffset = offset + used;
                            historyHasMore = more;
                            if (historyAdapter != null && added > 0) {
                                historyAdapter.notifyItemRangeInserted(before, added);
                            }
                        }
                    });
                }
            });
        } catch (Throwable ignored) {
            historyLoadQueued = false;
        }
    }

    private final class HistoryAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private static final int TYPE_EMPTY = 0;
        private static final int TYPE_ROW = 1;
        private static final int TYPE_VIDEO_ROW = 2;

        @Override
        public int getItemCount() {
            return historyChats.isEmpty() ? 1 : historyChats.size();
        }

        @Override
        public int getItemViewType(int position) {
            if (historyChats.isEmpty()) return TYPE_EMPTY;
            return historyCategory == HISTORY_CATEGORY_VIDEO ? TYPE_VIDEO_ROW : TYPE_ROW;
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            if (viewType == TYPE_EMPTY) {
                TextView empty = new TextView(context);
                empty.setText(historyCategoryLoading ? "加载中…"
                    : (historyCategory == HISTORY_CATEGORY_VIDEO ? "还没有视频 AI 记录" : "还没有对话记录"));
                empty.setTextColor(drawerMuted());
                empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(0, dp(46), 0, dp(46));
                empty.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
                return new RecyclerView.ViewHolder(empty) {
                };
            }
            if (viewType == TYPE_VIDEO_ROW) return createVideoRowHolder();
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(14), dp(11), dp(14), dp(11));
            RecyclerView.LayoutParams rowLp = new RecyclerView.LayoutParams(-1, -2);
            rowLp.bottomMargin = dp(2);
            row.setLayoutParams(rowLp);
            row.setClickable(true);
            row.setFocusable(true);

            LinearLayout titleRow = new LinearLayout(context);
            titleRow.setOrientation(LinearLayout.HORIZONTAL);
            titleRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = new TextView(context);
            title.setTextColor(NativeTheme.foreground(context, isDark()));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            title.setTypeface(NativeTheme.titleTypeface());
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            titleRow.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView badge = new TextView(context);
            badge.setText("当前视频");
            badge.setTextColor(accent());
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f);
            badge.setTypeface(NativeTheme.titleTypeface());
            badge.setPadding(dp(6), dp(2), dp(6), dp(2));
            badge.setBackground(NativeTheme.rounded(isDark() ? SOFT_DARK : 0xFFFFE4EC, dp(9)));
            LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(-2, -2);
            badgeLp.leftMargin = dp(6);
            titleRow.addView(badge, badgeLp);
            row.addView(titleRow, new LinearLayout.LayoutParams(-1, -2));

            TextView subtitle = new TextView(context);
            subtitle.setTextColor(drawerMuted());
            subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.8f);
            subtitle.setSingleLine(true);
            subtitle.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-1, -2);
            subLp.topMargin = dp(4);
            row.addView(subtitle, subLp);
            final HistoryHolder holder = new HistoryHolder(row, title, badge, subtitle);
            row.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (holder.clickChatId.isEmpty()) return;
                    Haptics.tap(v);
                    selectedConversation(holder.clickChatId);
                }
            });
            return holder;
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            if (!(holder instanceof HistoryHolder) && !(holder instanceof HistoryVideoHolder)) {
                if (holder.itemView instanceof TextView) {
                    ((TextView) holder.itemView).setText(historyCategoryLoading ? "加载中…"
                        : (historyCategory == HISTORY_CATEGORY_VIDEO ? "还没有视频 AI 记录" : "还没有对话记录"));
                }
                return;
            }
            if (position < 0 || position >= historyChats.size()) return;
            if (holder instanceof HistoryVideoHolder) {
                bindVideoRow((HistoryVideoHolder) holder, historyChats.get(position));
                return;
            }
            HistoryHolder h = (HistoryHolder) holder;
            final AgentModels.Chat chat = historyChats.get(position);
            String currentVideo = host == null ? "" : host.currentVideoBvid();
            boolean isCurrentVideo = isSidebarChat(chat.id) && !currentVideo.isEmpty()
                && (currentVideo.equals(chat.openedBvid) || SidebarAiService.chatIdFor(currentVideo).equals(chat.id));
            boolean active = isCurrentVideo || chat.id.equals(dbChatId == null ? "" : dbChatId);
            boolean darkNow = isDark();
            if (!h.darkInit || h.cachedDark != darkNow) {
                h.darkInit = true;
                h.cachedDark = darkNow;
                h.bgInit = false;
            }
            if (!h.bgInit || h.bgActive != active) {
                GradientDrawable bg = NativeTheme.rounded(active
                    ? (darkNow ? 0x33FB7299 : 0xFFFFECF1)
                    : 0, dp(15));
                if (active && !darkNow) bg.setStroke(Math.max(1, dp(0.7f)), 0x29FB7299);
                h.row.setBackground(bg);
                h.bgInit = true;
                h.bgActive = active;
            }
            h.title.setText(conversationTitle(chat));
            h.badge.setVisibility(isCurrentVideo ? VISIBLE : GONE);
            String preview = chatPreview(chat);
            String time = relativeTime(chat.updatedAt);
            String subtitle = preview;
            if (!time.isEmpty()) subtitle = preview.isEmpty() ? time : preview + " · " + time;
            h.subtitle.setText(subtitle);
            h.clickChatId = chat.id == null ? "" : chat.id;
        }
    }

    private static final class HistoryHolder extends RecyclerView.ViewHolder {
        final LinearLayout row;
        final TextView title;
        final TextView badge;
        final TextView subtitle;
        boolean bgInit;
        boolean bgActive;
        boolean darkInit;
        boolean cachedDark;
        String clickChatId = "";

        HistoryHolder(LinearLayout row, TextView title, TextView badge, TextView subtitle) {
            super(row);
            this.row = row;
            this.title = title;
            this.badge = badge;
            this.subtitle = subtitle;
        }
    }

    private static final class HistoryVideoHolder extends RecyclerView.ViewHolder {
        final LinearLayout row;
        final FrameLayout coverWrap;
        final ImageView cover;
        final TextView fallback;
        final TextView duration;
        final TextView title;
        final TextView badge;
        final TextView subtitle;
        final TextView overviewChip;
        final TextView advancedChip;
        final TextView timelineChip;
        final TextView askChip;
        boolean rowBgInit;
        boolean rowActive;
        boolean darkInit;
        boolean cachedDark;
        boolean coverInit;
        boolean coverDeferred;
        String boundCoverUrl = "";
        boolean overviewInit;
        boolean overviewOn;
        boolean advancedInit;
        boolean advancedOn;
        boolean timelineInit;
        boolean timelineOn;
        boolean askInit;
        boolean askOn;
        String askLabel = "";
        String clickBvid = "";
        String clickTitle = "";
        String clickCover = "";

        HistoryVideoHolder(LinearLayout row, FrameLayout coverWrap, ImageView cover, TextView fallback,
                           TextView duration, TextView title, TextView badge, TextView subtitle,
                           TextView overviewChip, TextView advancedChip, TextView timelineChip, TextView askChip) {
            super(row);
            this.row = row;
            this.coverWrap = coverWrap;
            this.cover = cover;
            this.fallback = fallback;
            this.duration = duration;
            this.title = title;
            this.badge = badge;
            this.subtitle = subtitle;
            this.overviewChip = overviewChip;
            this.advancedChip = advancedChip;
            this.timelineChip = timelineChip;
            this.askChip = askChip;
        }
    }

    private RecyclerView.ViewHolder createVideoRowHolder() {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(8), dp(8), dp(8));
        RecyclerView.LayoutParams rowLp = new RecyclerView.LayoutParams(-1, -2);
        rowLp.bottomMargin = dp(3);
        row.setLayoutParams(rowLp);
        row.setClickable(true);
        row.setFocusable(true);

        FrameLayout coverWrap = new FrameLayout(context);
        coverWrap.setBackground(NativeTheme.rounded(isDark() ? 0xFF24262D : 0xFFEDE8DF, dp(10)));
        coverWrap.setClipToOutline(true);
        ImageView cover = new ImageView(context);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        coverWrap.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        TextView fallback = new TextView(context);
        fallback.setText("AI");
        fallback.setTextColor(accent());
        fallback.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        fallback.setTypeface(NativeTheme.titleTypeface());
        fallback.setGravity(Gravity.CENTER);
        coverWrap.addView(fallback, new FrameLayout.LayoutParams(-1, -1));
        TextView duration = new TextView(context);
        duration.setTextColor(0xFFFFFFFF);
        duration.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f);
        duration.setTypeface(NativeTheme.numberTypeface());
        duration.setGravity(Gravity.CENTER);
        duration.setPadding(dp(4), 0, dp(4), 0);
        duration.setBackground(NativeTheme.rounded(0x99000000, dp(3)));
        duration.setVisibility(GONE);
        FrameLayout.LayoutParams durLp = new FrameLayout.LayoutParams(-2, dp(15), Gravity.BOTTOM | Gravity.RIGHT);
        durLp.rightMargin = dp(4);
        durLp.bottomMargin = dp(4);
        coverWrap.addView(duration, durLp);
        row.addView(coverWrap, new LinearLayout.LayoutParams(dp(104), dp(58)));

        LinearLayout info = new LinearLayout(context);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(0, -2, 1f);
        infoLp.leftMargin = dp(10);
        row.addView(info, infoLp);

        LinearLayout titleRow = new LinearLayout(context);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(context);
        title.setTextColor(NativeTheme.foreground(context, isDark()));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.3f);
        title.setTypeface(NativeTheme.titleTypeface());
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setLineSpacing(dp(1.2f), 1.05f);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView badge = new TextView(context);
        badge.setText("当前视频");
        badge.setTextColor(accent());
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f);
        badge.setTypeface(NativeTheme.titleTypeface());
        badge.setPadding(dp(6), dp(2), dp(6), dp(2));
        badge.setBackground(NativeTheme.rounded(isDark() ? SOFT_DARK : 0xFFFFE4EC, dp(9)));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(-2, -2);
        badgeLp.leftMargin = dp(6);
        titleRow.addView(badge, badgeLp);
        info.addView(titleRow, new LinearLayout.LayoutParams(-1, -2));

        TextView subtitle = new TextView(context);
        subtitle.setTextColor(drawerMuted());
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.2f);
        subtitle.setSingleLine(true);
        subtitle.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-1, -2);
        subLp.topMargin = dp(2);
        info.addView(subtitle, subLp);

        LinearLayout chips = new LinearLayout(context);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams chipsLp = new LinearLayout.LayoutParams(-1, -2);
        chipsLp.topMargin = dp(6);
        info.addView(chips, chipsLp);
        TextView overviewChip = videoChip("速览");
        TextView advancedChip = videoChip("进阶");
        TextView timelineChip = videoChip("时间轴");
        TextView askChip = videoChip("问话");
        chips.addView(overviewChip, chipLp());
        chips.addView(advancedChip, chipLp());
        chips.addView(timelineChip, chipLp());
        chips.addView(askChip, chipLp());
        final HistoryVideoHolder holder = new HistoryVideoHolder(row, coverWrap, cover, fallback, duration, title, badge, subtitle,
            overviewChip, advancedChip, timelineChip, askChip);
        row.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (holder.clickBvid.isEmpty()) return;
                Haptics.tap(v);
                openVideo(holder.clickBvid, holder.clickTitle, holder.clickCover, -1);
            }
        });
        return holder;
    }

    private TextView videoChip(String label) {
        TextView chip = new TextView(context);
        chip.setText(label);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.3f);
        chip.setTypeface(NativeTheme.titleTypeface());
        chip.setGravity(Gravity.CENTER);
        chip.setSingleLine(true);
        chip.setPadding(dp(6), 0, dp(6), 0);
        return chip;
    }

    private LinearLayout.LayoutParams chipLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(19));
        lp.rightMargin = dp(4);
        return lp;
    }

    private void styleVideoChip(TextView chip, boolean on, String text) {
        if (chip == null) return;
        if (text != null) chip.setText(text);
        if (on) {
            chip.setBackground(NativeTheme.rounded(isDark() ? SOFT_DARK : 0xFFFFECF1, dp(10)));
            chip.setTextColor(accent());
        } else {
            chip.setBackground(NativeTheme.rounded(isDark() ? 0x14FFFFFF : 0x0A111827, dp(10)));
            chip.setTextColor(drawerSubtle());
        }
    }

    private void applyVideoRowCover(HistoryVideoHolder h, String coverUrl) {
        if (historyScrolling && coverUrl != null && !coverUrl.isEmpty()) {
            h.coverDeferred = true;
            historyCoverDeferred = true;
            h.cover.setVisibility(GONE);
            h.fallback.setVisibility(VISIBLE);
            return;
        }
        h.coverDeferred = false;
        if (coverUrl == null || coverUrl.isEmpty()) {
            Glide.with(context).clear(h.cover);
            h.cover.setVisibility(GONE);
            h.fallback.setVisibility(VISIBLE);
        } else {
            final String requestedUrl = coverUrl;
            h.cover.setVisibility(VISIBLE);
            h.fallback.setVisibility(VISIBLE);
            Glide.with(context).load(requestedUrl).centerCrop()
                .listener(new RequestListener<Drawable>() {
                    @Override
                    public boolean onLoadFailed(GlideException e, Object model, Target<Drawable> target,
                                                boolean isFirstResource) {
                        return false;
                    }

                    @Override
                    public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target,
                                                   DataSource dataSource, boolean isFirstResource) {
                        if (requestedUrl.equals(h.boundCoverUrl) && !h.coverDeferred) {
                            h.fallback.setVisibility(GONE);
                        }
                        return false;
                    }
                })
                .into(h.cover);
        }
    }

    private void bindVideoRow(HistoryVideoHolder h, AgentModels.Chat chat) {
        if (h == null || chat == null) return;
        boolean darkNow = isDark();
        if (!h.darkInit || h.cachedDark != darkNow) {
            h.darkInit = true;
            h.cachedDark = darkNow;
            h.rowBgInit = false;
            h.overviewInit = false;
            h.advancedInit = false;
            h.timelineInit = false;
            h.askInit = false;
        }
        JSONObject bundle = chat.sidebarBundle;
        String currentVideo = host == null ? "" : host.currentVideoBvid();
        String bvid = chat.openedBvid != null && !chat.openedBvid.trim().isEmpty()
            ? chat.openedBvid.trim() : SidebarAiService.bvidFromChatId(chat.id);
        boolean isCurrentVideo = !currentVideo.isEmpty()
            && (currentVideo.equals(bvid) || SidebarAiService.chatIdFor(currentVideo).equals(chat.id));
        boolean active = isCurrentVideo || chat.id.equals(dbChatId == null ? "" : dbChatId);
        if (!h.rowBgInit || h.rowActive != active) {
            GradientDrawable bg = NativeTheme.rounded(active ? (isDark() ? 0x33FB7299 : 0xFFFFECF1) : 0, dp(15));
            if (active && !isDark()) bg.setStroke(Math.max(1, dp(0.7f)), 0x29FB7299);
            h.row.setBackground(bg);
            h.rowBgInit = true;
            h.rowActive = active;
        }
        String title = conversationTitle(chat);
        h.title.setText(title);
        h.badge.setVisibility(isCurrentVideo ? VISIBLE : GONE);

        String coverUrl = bundle == null ? "" : bundle.optString("cover", "");
        coverUrl = coverUrl == null ? "" : coverUrl.trim();
        if (!h.coverInit || !h.boundCoverUrl.equals(coverUrl)
            || (h.coverDeferred && !historyScrolling)) {
            h.coverInit = true;
            h.boundCoverUrl = coverUrl;
            applyVideoRowCover(h, coverUrl);
        }
        double dur = bundle == null ? 0.0 : bundle.optDouble("duration_s", 0.0);
        if (dur > 0.5) {
            h.duration.setVisibility(VISIBLE);
            h.duration.setText(SidebarAiService.mmss((long) Math.round(dur)));
        } else {
            h.duration.setVisibility(GONE);
        }

        String up = bundle == null ? "" : bundle.optString("up_name", "").trim();
        String phase = bundle == null ? "" : bundle.optString("phase", "").trim();
        boolean running = false;
        boolean canCheckRunning = false;
        try {
            if (engine != null && engine.sidebar() != null && bvid != null && !bvid.isEmpty()) {
                canCheckRunning = true;
                running = engine.sidebar().isLoopActive(bvid) || engine.sidebar().isInitialLoopActive(bvid);
            }
        } catch (Throwable ignored) {
        }
        boolean unfinishedPhase = "draft".equals(phase) || "enriching".equals(phase) || "paused".equals(phase);
        boolean analyzing = running
            || (!canCheckRunning && ("draft".equals(phase) || "enriching".equals(phase)));
        boolean paused = unfinishedPhase && !analyzing;
        boolean hasOverview = (bundle != null && bundle.optJSONArray("overview") != null && bundle.optJSONArray("overview").length() > 0)
            || hasStepText(chat, "side-overview") || hasStepText(chat, "side-draft");
        boolean hasClips = (bundle != null && ((bundle.optJSONArray("clips") != null && bundle.optJSONArray("clips").length() > 0)
            || (bundle.optJSONArray("highlights") != null && bundle.optJSONArray("highlights").length() > 0)))
            || chat.clipCount > 0;
        boolean hasInsights = bundle != null && hasInsightSections(bundle.optJSONObject("insights"));
        boolean hasAdvanced = hasClips || hasInsights || "ready".equals(phase);
        int asks = countAskSteps(chat);

        String time = relativeTime(chat.updatedAt);
        StringBuilder sub = new StringBuilder();
        if (!up.isEmpty()) sub.append(up);
        if (!time.isEmpty()) {
            if (sub.length() > 0) sub.append(" · ");
            sub.append(time);
        }
        if (analyzing) {
            if (sub.length() > 0) sub.append(" · ");
            sub.append("AI 分析中…");
        } else if (paused) {
            if (sub.length() > 0) sub.append(" · ");
            sub.append("已暂停");
        }
        h.subtitle.setText(sub.toString());
        h.subtitle.setTextColor(analyzing ? accent() : (paused ? NativeTheme.secondary(context, darkNow) : drawerMuted()));

        boolean advancedOn = hasAdvanced || analyzing;
        if (!h.overviewInit || h.overviewOn != hasOverview) {
            styleVideoChip(h.overviewChip, hasOverview, "速览");
            h.overviewInit = true;
            h.overviewOn = hasOverview;
        }
        if (!h.advancedInit || h.advancedOn != advancedOn) {
            styleVideoChip(h.advancedChip, advancedOn, "进阶");
            h.advancedInit = true;
            h.advancedOn = advancedOn;
        }
        if (!h.timelineInit || h.timelineOn != hasClips) {
            styleVideoChip(h.timelineChip, hasClips, "时间轴");
            h.timelineInit = true;
            h.timelineOn = hasClips;
        }
        String askLabel = asks > 0 ? "问话 " + asks : "问话";
        boolean askOn = asks > 0;
        if (!h.askInit || h.askOn != askOn || !h.askLabel.equals(askLabel)) {
            styleVideoChip(h.askChip, askOn, askLabel);
            h.askInit = true;
            h.askOn = askOn;
            h.askLabel = askLabel;
        }
        h.clickBvid = bvid == null ? "" : bvid;
        h.clickTitle = title == null ? "" : title;
        h.clickCover = coverUrl == null ? "" : coverUrl;
    }

    private static boolean hasStepText(AgentModels.Chat chat, String id) {
        if (chat == null || chat.steps == null || id == null) return false;
        for (int i = 0; i < chat.steps.size(); i += 1) {
            AgentModels.Step s = chat.steps.get(i);
            if (s == null || !id.equals(s.id)) continue;
            String text = s.thinking != null && !s.thinking.trim().isEmpty() ? s.thinking : s.detail;
            if (text != null && !text.trim().isEmpty()) return true;
        }
        return false;
    }

    private static boolean hasInsightSections(JSONObject insights) {
        if (insights == null) return false;
        JSONArray sections = insights.optJSONArray("sections");
        if (sections == null) return false;
        for (int i = 0; i < sections.length(); i += 1) {
            JSONObject sec = sections.optJSONObject(i);
            if (sec == null) continue;
            JSONArray items = sec.optJSONArray("items");
            if (items != null && items.length() > 0) return true;
        }
        return false;
    }

    private static int countAskSteps(AgentModels.Chat chat) {
        if (chat == null || chat.steps == null) return 0;
        int count = 0;
        for (int i = 0; i < chat.steps.size(); i += 1) {
            AgentModels.Step s = chat.steps.get(i);
            if (s != null && "user".equals(s.kind) && s.id != null && s.id.startsWith("side-user-")) count += 1;
        }
        return count;
    }

    private String conversationTitle(AgentModels.Chat chat) {
        if (chat == null) return "新对话";
        String title = "";
        if (isSidebarChat(chat.id)) {
            title = chat.openedTitle == null ? "" : chat.openedTitle.trim();
            if (title.isEmpty() && chat.title != null) title = chat.title.trim();
            if (title.startsWith("生成-")) title = title.substring(3);
            if (title.isEmpty() && chat.openedBvid != null && !chat.openedBvid.trim().isEmpty()) {
                title = "视频 " + chat.openedBvid.trim();
            }
        } else {
            title = chat.title == null ? "" : chat.title.trim();
            if (title.startsWith("生成-")) title = title.substring(3);
            if (title.isEmpty() && chat.steps != null) {
                for (int i = 0; i < chat.steps.size(); i += 1) {
                    AgentModels.Step step = chat.steps.get(i);
                    if (step == null || !"user".equals(step.kind)) continue;
                    String text = !isEmpty(step.thinking) ? step.thinking : step.detail;
                    if (!isEmpty(text)) {
                        title = AgentModels.clip(AgentModels.collapseWs(text), 24);
                        break;
                    }
                }
            }
        }
        if (title.isEmpty()) title = "新对话";
        return title;
    }

    private String chatPreview(AgentModels.Chat chat) {
        if (chat == null || chat.steps == null) return "开始新的对话";
        if (!isSidebarChat(chat.id)) {
            String lastUser = "";
            for (int i = chat.steps.size() - 1; i >= 0; i -= 1) {
                AgentModels.Step step = chat.steps.get(i);
                if (step == null) continue;
                if ("assistant".equals(step.kind)) {
                    String text = !isEmpty(step.thinking) ? step.thinking : step.detail;
                    if (!isEmpty(text)) return "AI · " + AgentModels.clip(AgentModels.collapseWs(text), 30);
                } else if ("user".equals(step.kind) && lastUser.isEmpty()) {
                    String text = !isEmpty(step.thinking) ? step.thinking : step.detail;
                    if (!isEmpty(text)) lastUser = AgentModels.clip(AgentModels.collapseWs(text), 34);
                }
            }
            if (!lastUser.isEmpty()) return lastUser;
            return !isEmpty(chat.note) ? AgentModels.clip(AgentModels.collapseWs(chat.note), 34) : "开始新的对话";
        }
        for (int i = chat.steps.size() - 1; i >= 0; i -= 1) {
            AgentModels.Step step = chat.steps.get(i);
            if (step == null) continue;
            if ("user".equals(step.kind) && step.id != null && !step.id.startsWith("side-prompt")) {
                String text = !isEmpty(step.thinking) ? step.thinking : step.detail;
                if (!isEmpty(text)) return AgentModels.clip(AgentModels.collapseWs(text), 34);
            }
            if ("assistant".equals(step.kind) && step.id != null && (step.id.startsWith("side-reply-") || "side-overview".equals(step.id))) {
                String text = !isEmpty(step.thinking) ? step.thinking : step.detail;
                if (!isEmpty(text)) return "AI · " + AgentModels.clip(AgentModels.collapseWs(text), 30);
            }
        }
        return !isEmpty(chat.note) ? AgentModels.clip(AgentModels.collapseWs(chat.note), 34) : "开始新的对话";
    }

    private String relativeTime(long tsSec) {
        if (tsSec <= 0) return "";
        long now = System.currentTimeMillis() / 1000L;
        long delta = Math.max(0L, now - tsSec);
        if (delta < 60) return "刚刚";
        if (delta < 3600) return (delta / 60) + " 分钟前";
        if (delta < 86400) return (delta / 3600) + " 小时前";
        if (delta < 172800) return "昨天";
        if (delta < 2592000) return (delta / 86400) + " 天前";
        return (tsSec * 1000L > 0) ? new java.text.SimpleDateFormat("M月d日", Locale.CHINA).format(new java.util.Date(tsSec * 1000L)) : "";
    }

    private void selectedConversation(String chatId) {
        if (engine == null) engine = lazyEngine();
        if (engine == null) return;
        if (isSidebarChat(chatId) && !chatId.endsWith("-initial")) {
            AgentModels.Chat meta = engine.storeRef() == null ? null : engine.storeRef().get(chatId);
            String bvid = meta != null && meta.openedBvid != null && !meta.openedBvid.trim().isEmpty()
                ? meta.openedBvid.trim() : SidebarAiService.bvidFromChatId(chatId);
            if (!bvid.isEmpty()) {
                String title = meta != null && meta.openedTitle != null ? meta.openedTitle : "";
                String cover = meta != null && meta.sidebarBundle != null
                    ? meta.sidebarBundle.optString("cover", "") : "";
                openVideo(bvid, title, cover, -1);
                return;
            }
        }
        if (engine.isBusy()) {
            Toast.makeText(context, "AI 正在回复，等它说完", Toast.LENGTH_SHORT).show();
            return;
        }
        engine.selectChat(chatId);
        suppressChatAutoScroll = false;
        pendingNewChatId = "";
        desiredChatId = chatId;
        dbChatId = "";
        dbRevision = 0L;
        dbOrder.clear();
        dbSteps.clear();
        dbMeta = null;
        dbMetaSig = "";
        pollHasResult = false;
        setMode(MODE_CHAT, true);
    }

    // ------------------------------------------------------------------ chat polling

    private boolean isSidebarChat(String chatId) {
        return chatId != null && chatId.startsWith("sidebar-");
    }

    private String sidebarBvid(String chatId, JSONObject meta) {
        if (meta != null) {
            String b = meta.optString("opened_bvid", "");
            if (!b.isEmpty()) return b;
        }
        return SidebarAiService.bvidFromChatId(chatId);
    }

    private void schedulePoll(long delay) {
        if (killed || mode != MODE_CHAT) return;
        main.removeCallbacks(pollRunnable);
        if (delay <= 0L) main.post(pollRunnable);
        else main.postDelayed(pollRunnable, delay);
    }

    private void runPoll() {
        if (killed || mode != MODE_CHAT || pollInFlight) return;
        if (engine == null) engine = lazyEngine();
        final AgentStore store = engine == null ? null : engine.storeRef();
        if (store == null) return;
        pollInFlight = true;
        final String known = dbChatId;
        final long since = dbRevision;
        try {
            pollPool.execute(new Runnable() {
                @Override
                public void run() {
                    JSONObject result = null;
                    try {
                        result = store.pollCurrentChat(known, since);
                    } catch (Throwable ignored) {
                    }
                    final JSONObject res = result;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            pollInFlight = false;
                            if (killed || mode != MODE_CHAT) return;
                            applyPoll(res);
                        }
                    });
                }
            });
        } catch (Throwable ignored) {
            pollInFlight = false;
        }
    }

    private void applyPoll(JSONObject res) {
        if (res == null) {
            schedulePoll(350L);
            return;
        }
        String current = res.optString("current", "");
        String chatId = res.optString("chat_id", "");
        if (!desiredChatId.isEmpty() && !desiredChatId.equals(current) && !desiredChatId.equals(chatId)) {
            schedulePoll(120L);
            return;
        }
        boolean changed = false;
        if (!pendingNewChatId.isEmpty() && !chatId.isEmpty() && !pendingNewChatId.equals(chatId)) {
            schedulePoll(120L);
            return;
        }
        if (!pendingNewChatId.isEmpty() && pendingNewChatId.equals(chatId)) pendingNewChatId = "";
        if (current.isEmpty() || chatId.isEmpty()) {
            if (!dbChatId.isEmpty()) {
                dbChatId = "";
                dbRevision = 0L;
                dbOrder.clear();
                dbSteps.clear();
                dbMeta = null;
                changed = true;
            }
            pollHasResult = true;
            schedulePoll(250L);
            if (changed) renderChat();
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
            changed = true;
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
            dbMeta = meta;
            changed = true;
        }
        long rev = res.optLong("revision", 0L);
        if (rev != dbRevision) dbRevision = rev;
        if (changed || !pollHasResult) {
            if (sheetAnimator != null && mode == MODE_CHAT) {
                chatRenderPending = true;
            } else {
                pollHasResult = true;
                renderChat();
            }
        }
        updatePhaseUi();
        suppressChatAutoScroll = false;
        long delay = changed || (meta != null && meta.optInt("busy", 0) != 0) ? 160L : 320L;
        schedulePoll(delay);
    }

    private void renderChat() {
        if (chatStack == null) return;
        if (chatScroll == null) return;
        if (!dbChatId.equals(chatRenderedChatId)) {
            chatRenderedChatId = dbChatId;
            chatRowViews.clear();
            chatRowSignatures.clear();
            chatExpanded.clear();
            chatCollapsed.clear();
            chatStack.removeAllViews();
        }
        JSONObject meta = dbMeta;
        boolean sidebar = isSidebarChat(dbChatId);
        String title = "";
        if (meta != null) {
            if (sidebar) {
                title = meta.optString("opened_title", "");
                if (title == null || title.trim().isEmpty()) title = meta.optString("title", "");
            } else {
                // Ordinary home chats only use the conversation topic; opened_title is the
                // last video opened by a tool and must never replace the chat title.
                title = meta.optString("title", "");
            }
        }
        if (title == null) title = "";
        title = title.trim();
        if (title.startsWith("生成-")) title = title.substring(3);
        chatTitle.setText(title.isEmpty() ? "对话" : title);
        chatBadge.setVisibility(sidebar ? VISIBLE : GONE);

        List<AgentModels.Step> visible = new ArrayList<>();
        for (int i = 0; i < dbOrder.size(); i += 1) {
            AgentModels.Step step = dbSteps.get(dbOrder.get(i));
            if (step == null) continue;
            if (!isVisibleStep(step, sidebar)) continue;
            visible.add(step);
        }
        List<String> desiredKeys = new ArrayList<>();
        boolean changed = false;
        if (visible.isEmpty()) {
            String key = "__placeholder";
            desiredKeys.add(key);
            View placeholder = chatRowViews.get(key);
            if (!(placeholder instanceof TextView)) {
                TextView empty = new TextView(context);
                empty.setTextColor(drawerMuted());
                empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(0, dp(40), 0, dp(40));
                empty.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
                chatRowViews.put(key, empty);
                chatRowSignatures.put(key, "");
                placeholder = empty;
                changed = true;
            }
            String text = sidebar ? "正在准备这条视频的对话…" : "开始新的对话";
            ((TextView) placeholder).setText(text);
        } else {
            String dayKey = "__day";
            desiredKeys.add(dayKey);
            View day = chatRowViews.get(dayKey);
            if (!(day instanceof TextView)) {
                TextView label = new TextView(context);
                label.setText("今天");
                label.setGravity(Gravity.CENTER);
                label.setTextColor(drawerSubtle());
                label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
                label.setPadding(0, dp(4), 0, dp(10));
                label.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
                chatRowViews.put(dayKey, label);
                chatRowSignatures.put(dayKey, "");
                day = label;
                changed = true;
            }
            List<ChatItem> items = buildChatItems(visible, sidebar);
            for (int i = 0; i < items.size(); i += 1) {
                ChatItem item = items.get(i);
                desiredKeys.add(item.key);
                View row = chatRowViews.get(item.key);
                String oldSig = chatRowSignatures.get(item.key);
                if (row == null || !item.sig.equals(oldSig)) {
                    View built;
                    if ("user".equals(item.kind)) built = buildUserMessage(item.step);
                    else if ("trace".equals(item.kind)) built = buildTraceGroup(item);
                    else built = buildAssistantMessage(item.step, item.key);
                    if (row != null && row.getParent() instanceof ViewGroup) {
                        ((ViewGroup) row.getParent()).removeView(row);
                    }
                    chatRowViews.put(item.key, built);
                    chatRowSignatures.put(item.key, item.sig);
                    changed = true;
                }
            }
        }
        // Remove rows that disappeared.
        List<String> stale = new ArrayList<>();
        for (String key : chatRowViews.keySet()) {
            if (!desiredKeys.contains(key)) stale.add(key);
        }
        for (String key : stale) {
            View old = chatRowViews.remove(key);
            chatRowSignatures.remove(key);
            if (old != null && old.getParent() == chatStack) chatStack.removeView(old);
            changed = true;
        }
        // Reconcile order in place: existing rows keep their instances and only move/insert.
        for (int i = 0; i < desiredKeys.size(); i += 1) {
            String key = desiredKeys.get(i);
            View view = chatRowViews.get(key);
            if (view == null) continue;
            if (chatStack.getChildAt(i) == view) continue;
            ViewGroup.LayoutParams lp = view.getLayoutParams();
            if (!(lp instanceof LinearLayout.LayoutParams)) lp = new LinearLayout.LayoutParams(-1, -2);
            if (view.getParent() == chatStack) chatStack.removeView(view);
            else if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
            chatStack.addView(view, i, lp);
            changed = true;
        }
        updateChatHeader();
        chatPending.setVisibility(GONE);
        if (changed) {
            final int restoreY = suppressChatAutoScroll ? restoredChatScrollY : -1;
            chatScroll.post(new Runnable() {
                @Override
                public void run() {
                    if (killed || mode != MODE_CHAT) return;
                    if (restoreY >= 0) chatScroll.scrollTo(0, restoreY);
                    else chatScroll.fullScroll(View.FOCUS_DOWN);
                }
            });
        }
    }

    private List<ChatItem> buildChatItems(List<AgentModels.Step> visible, boolean sidebar) {
        if (!sidebar) return buildTurnChatItems(visible);
        List<ChatItem> items = new ArrayList<>();
        List<AgentModels.Step> pending = new ArrayList<>();
        int traceOrdinal = 0;
        for (int i = 0; i < visible.size(); i += 1) {
            AgentModels.Step step = visible.get(i);
            if (step == null) continue;
            String kind = step.kind == null ? "" : step.kind;
            if (isProcessKind(kind)) {
                pending.add(step);
                continue;
            }
            traceOrdinal = flushTraceItem(items, pending, traceOrdinal);
            ChatItem item = new ChatItem();
            item.kind = "user".equals(kind) ? "user" : "reply";
            String sid = step.id == null || step.id.isEmpty() ? "idx-" + i : step.id;
            item.key = item.kind + ":" + sid;
            item.step = step;
            item.sig = step.toJson().toString();
            items.add(item);
        }
        flushTraceItem(items, pending, traceOrdinal);
        return items;
    }

    /**
     * Normal Agent chats are a sequence of user turns. Each turn has exactly one
     * final assistant reply; every other row (reasoning, pre-tool commentary,
     * tool calls and tool results) belongs to that turn's single collapsed trace.
     */
    private List<ChatItem> buildTurnChatItems(List<AgentModels.Step> visible) {
        List<ChatItem> items = new ArrayList<>();
        List<AgentModels.Step> turn = new ArrayList<>();
        String anchor = "";
        int ordinal = 0;
        for (int i = 0; i < visible.size(); i += 1) {
            AgentModels.Step step = visible.get(i);
            if (step == null) continue;
            String kind = step.kind == null ? "" : step.kind;
            if ("user".equals(kind)) {
                flushNormalTurn(items, anchor, turn, ordinal);
                ordinal += 1;
                anchor = step.id == null || step.id.isEmpty() ? "user-" + i : step.id;
                ChatItem user = new ChatItem();
                user.kind = "user";
                user.key = "user:" + anchor;
                user.step = step;
                user.sig = step.toJson().toString();
                items.add(user);
            } else {
                if (anchor.isEmpty()) anchor = "start-" + ordinal;
                turn.add(step);
            }
        }
        flushNormalTurn(items, anchor, turn, ordinal);
        return items;
    }

    private void flushNormalTurn(List<ChatItem> items, String anchor, List<AgentModels.Step> turn, int ordinal) {
        if (turn == null || turn.isEmpty()) return;
        int finalIndex = -1;
        for (int i = turn.size() - 1; i >= 0; i -= 1) {
            AgentModels.Step step = turn.get(i);
            if (step == null || !"assistant".equals(step.kind)) continue;
            String text = !isEmpty(step.thinking) ? step.thinking : step.detail;
            if (!isEmpty(text)) {
                finalIndex = i;
                break;
            }
        }
        String keyBase = anchor == null || anchor.isEmpty() ? "start-" + ordinal : anchor;
        List<AgentModels.Step> traceSteps = new ArrayList<>();
        for (int i = 0; i < turn.size(); i += 1) {
            if (i == finalIndex) continue;
            AgentModels.Step step = turn.get(i);
            if (step != null) traceSteps.add(step);
        }
        if (!traceSteps.isEmpty()) {
            ChatItem trace = new ChatItem();
            trace.kind = "trace";
            trace.key = "trace:" + keyBase;
            StringBuilder sig = new StringBuilder();
            for (int i = 0; i < traceSteps.size(); i += 1) {
                AgentModels.Step step = traceSteps.get(i);
                trace.steps.add(step);
                sig.append(step.toJson().toString()).append('\n');
            }
            trace.sig = sig.toString();
            items.add(trace);
        }
        if (finalIndex >= 0) {
            AgentModels.Step replyStep = turn.get(finalIndex);
            ChatItem reply = new ChatItem();
            reply.kind = "reply";
            reply.key = "reply:" + keyBase;
            reply.step = replyStep;
            reply.sig = replyStep.toJson().toString();
            items.add(reply);
        }
        turn.clear();
    }

    private int flushTraceItem(List<ChatItem> items, List<AgentModels.Step> pending, int ordinal) {
        if (pending == null || pending.isEmpty()) return ordinal;
        String firstId = pending.get(0).id == null || pending.get(0).id.isEmpty()
            ? "trace-" + ordinal : pending.get(0).id;
        ChatItem item = new ChatItem();
        item.kind = "trace";
        item.key = "trace:" + firstId + ":" + ordinal;
        StringBuilder sig = new StringBuilder();
        for (int i = 0; i < pending.size(); i += 1) {
            AgentModels.Step step = pending.get(i);
            if (step == null) continue;
            item.steps.add(step);
            sig.append(step.toJson().toString()).append('\n');
        }
        item.sig = sig.toString();
        pending.clear();
        if (!item.steps.isEmpty()) items.add(item);
        return ordinal + 1;
    }

    private boolean isVisibleStep(AgentModels.Step step, boolean sidebar) {
        if (step == null || step.kind == null) return false;
        String kind = step.kind;
        if ("user".equals(kind)) {
            if (step.id != null && step.id.startsWith("side-prompt")) return false;
            return !isEmpty(step.thinking) || !isEmpty(step.detail) || (step.images != null && !step.images.isEmpty());
        }
        if ("assistant".equals(kind)) {
            String id = step.id == null ? "" : step.id;
            if (id.startsWith("side-prompt") || id.startsWith("side-follow-")) return false;
            if (sidebar) {
                if (!"side-overview".equals(id) && !"side-draft".equals(id) && !id.startsWith("side-reply-")) return false;
            }
            String text = !isEmpty(step.thinking) ? step.thinking : step.detail;
            return !isEmpty(text);
        }
        if (isProcessKind(kind)) return true;
        return "error".equals(kind) && (!isEmpty(step.thinking) || !isEmpty(step.detail));
    }

    private static boolean isProcessKind(String kind) {
        return "prompt".equals(kind) || "thinking".equals(kind) || "tool_call".equals(kind)
            || "tool_result".equals(kind) || "error".equals(kind);
    }

    private View buildTraceGroup(final ChatItem item) {
        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams wrapLp = new LinearLayout.LayoutParams(-1, -2);
        wrapLp.bottomMargin = dp(4);
        wrap.setLayoutParams(wrapLp);

        long totalMs = 0;
        boolean running = false;
        boolean failed = false;
        for (int i = 0; i < item.steps.size(); i += 1) {
            AgentModels.Step step = item.steps.get(i);
            if (step == null) continue;
            if (step.ms > 0) totalMs += step.ms;
            if ("running".equals(step.state)) running = true;
            if ("failed".equals(step.state) || "error".equals(step.state) || "error".equals(step.kind)) failed = true;
        }
        final String foldKey = "g:" + item.key;
        final boolean open = chatExpanded.contains(foldKey);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setMinimumHeight(dp(40));
        header.setPadding(dp(4), dp(7), dp(4), dp(7));
        header.setClickable(true);
        header.setFocusable(true);
        header.setContentDescription("思考过程");

        View dot = new View(context);
        dot.setBackground(NativeTheme.circle(failed ? DANGER : (running ? accent() : drawerSubtle())));
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(6), dp(6));
        dotLp.rightMargin = dp(8);
        header.addView(dot, dotLp);

        TextView title = new TextView(context);
        title.setText("思考过程");
        title.setTextColor(NativeTheme.foreground(context, isDark()));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.4f);
        title.setTypeface(NativeTheme.titleTypeface());
        title.setSingleLine(true);
        header.addView(title, new LinearLayout.LayoutParams(-2, -2));

        StringBuilder metaText = new StringBuilder();
        if (totalMs > 0) metaText.append(AgentModels.formatMs(totalMs));
        if (running) {
            if (metaText.length() > 0) metaText.append(" · ");
            metaText.append(LiveAction.status(item.steps, null));
        } else if (failed) {
            if (metaText.length() > 0) metaText.append(" · ");
            metaText.append("有失败");
        }
        TextView meta = new TextView(context);
        meta.setText(metaText.toString());
        meta.setVisibility(metaText.length() == 0 ? GONE : VISIBLE);
        meta.setTextColor(running ? accent() : drawerSubtle());
        meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.8f);
        meta.setTypeface(NativeTheme.bodyTypeface());
        meta.setSingleLine(true);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(-2, -2);
        metaLp.leftMargin = dp(7);
        header.addView(meta, metaLp);

        header.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView arrow = foldChevron(open);
        header.addView(arrow, new LinearLayout.LayoutParams(dp(20), dp(24)));
        wrap.addView(header, new LinearLayout.LayoutParams(-1, -2));

        final LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(14), dp(0), dp(2), dp(4));
        body.setVisibility(open ? VISIBLE : GONE);
        for (int i = 0; i < item.steps.size(); i += 1) {
            AgentModels.Step step = item.steps.get(i);
            if (step == null) continue;
            body.addView(buildTraceStepRow(step, i, item.key), new LinearLayout.LayoutParams(-1, -2));
        }
        wrap.addView(body, new LinearLayout.LayoutParams(-1, -2));

        final FoldBody fold = new FoldBody(body, arrow, null, null);
        header.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                Haptics.tap(v);
                boolean next = !chatExpanded.contains(foldKey);
                if (next) chatExpanded.add(foldKey); else chatExpanded.remove(foldKey);
                fold.setOpen(next);
            }
        });
        return wrap;
    }

    private View buildTraceStepRow(final AgentModels.Step step, int index, String groupKey) {
        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);
        if (step == null) return wrap;
        String kind = step.kind == null ? "" : step.kind;
        boolean thinking = "thinking".equals(kind);
        boolean call = "tool_call".equals(kind);
        boolean result = "tool_result".equals(kind);
        boolean error = "error".equals(kind);
        boolean running = "running".equals(step.state);
        boolean failed = "failed".equals(step.state) || "error".equals(step.state) || error;
        String sid = step.id == null || step.id.isEmpty() ? "i" + index : step.id;
        final String foldKey = "s:" + groupKey + ":" + sid;
        final boolean open = chatExpanded.contains(foldKey);

        String label = step.title == null ? "" : step.title.trim();
        if (label.isEmpty()) {
            if (thinking) label = "思考";
            else if ("prompt".equals(kind)) label = "提示词";
            else if (call || result) label = step.tool == null || step.tool.isEmpty() ? "工具" : step.tool;
            else label = "过程";
        }
        String titleText;
        if (error) titleText = label;
        else if (thinking) titleText = "思考".equals(label) ? label : "思考 · " + label;
        else if (call) titleText = "工具调用 · " + label;
        else if (result) titleText = "工具结果 · " + label;
        else if ("prompt".equals(kind)) titleText = "提示词";
        else if ("assistant".equals(kind)) titleText = "回复草稿";
        else titleText = label;

        String preview = traceStepPreview(step);
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setMinimumHeight(dp(34));
        header.setPadding(dp(4), dp(5), dp(4), dp(5));
        header.setClickable(true);
        header.setFocusable(true);

        View dot = new View(context);
        int dotColor = failed ? DANGER : (running ? accent() : (call ? 0xFFC08A3E : (thinking ? 0xFFB09A84 : drawerSubtle())));
        dot.setBackground(NativeTheme.circle(dotColor));
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(5), dp(5));
        dotLp.rightMargin = dp(7);
        header.addView(dot, dotLp);

        TextView title = new TextView(context);
        title.setText(titleText);
        title.setTextColor(failed ? DANGER : NativeTheme.foreground(context, isDark()));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.6f);
        title.setTypeface(NativeTheme.titleTypeface());
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setMaxWidth(dp(160));
        header.addView(title, new LinearLayout.LayoutParams(-2, -2));

        if (running || failed) {
            TextView badge = new TextView(context);
            badge.setText(running ? "进行中" : "失败");
            badge.setTextColor(running ? accent() : DANGER);
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            badge.setTypeface(NativeTheme.bodyTypeface());
            badge.setSingleLine(true);
            LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(-2, -2);
            badgeLp.leftMargin = dp(6);
            header.addView(badge, badgeLp);
        }
        if (step.ms > 0 && !running) {
            TextView time = new TextView(context);
            time.setText(AgentModels.formatMs(step.ms));
            time.setTextColor(drawerSubtle());
            time.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            time.setTypeface(NativeTheme.bodyTypeface());
            time.setSingleLine(true);
            LinearLayout.LayoutParams timeLp = new LinearLayout.LayoutParams(-2, -2);
            timeLp.leftMargin = dp(6);
            header.addView(time, timeLp);
        }
        if (!preview.isEmpty()) {
            TextView previewView = new TextView(context);
            previewView.setText(preview);
            previewView.setTextColor(drawerSubtle());
            previewView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.8f);
            previewView.setTypeface(NativeTheme.bodyTypeface());
            previewView.setSingleLine(true);
            previewView.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(0, -2, 1f);
            pvLp.leftMargin = dp(7);
            header.addView(previewView, pvLp);
        } else {
            header.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1f));
        }
        TextView arrow = foldChevron(open);
        LinearLayout.LayoutParams arrowLp = new LinearLayout.LayoutParams(dp(18), dp(22));
        arrowLp.leftMargin = dp(4);
        header.addView(arrow, arrowLp);
        wrap.addView(header, new LinearLayout.LayoutParams(-1, -2));

        final LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(0), dp(2), dp(8));
        body.setVisibility(open ? VISIBLE : GONE);
        addTraceStepBody(body, step, running, failed);
        wrap.addView(body, new LinearLayout.LayoutParams(-1, -2));

        final FoldBody fold = new FoldBody(body, arrow, null, null);
        header.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                Haptics.tap(v);
                boolean next = !chatExpanded.contains(foldKey);
                if (next) chatExpanded.add(foldKey); else chatExpanded.remove(foldKey);
                fold.setOpen(next);
            }
        });
        return wrap;
    }

    private void addTraceStepBody(LinearLayout parent, AgentModels.Step step, boolean running, boolean failed) {
        String kind = step.kind == null ? "" : step.kind;
        if ("thinking".equals(kind) || "prompt".equals(kind)) {
            String text = !isEmpty(step.thinking) ? step.thinking : step.detail;
            if (isEmpty(text)) {
                parent.addView(buildChatMuted(running ? "正在思考…" : "（这一轮没有思考文本）"));
            } else {
                parent.addView(renderMarkdownBlock(text), new LinearLayout.LayoutParams(-1, -2));
                if (running) parent.addView(buildChatCursor());
            }
        } else if ("tool_call".equals(kind)) {
            String args = !isEmpty(step.arguments) ? step.arguments : step.detail;
            if (isEmpty(args)) parent.addView(buildChatMuted("没有调用参数"));
            else parent.addView(buildChatCode(clipText(args, 2000)), new LinearLayout.LayoutParams(-1, -2));
        } else if ("tool_result".equals(kind)) {
            if (running && isEmpty(step.output)) {
                parent.addView(buildChatMuted(isEmpty(step.detail) ? "等待工具返回…" : step.detail));
            } else {
                String out = !isEmpty(step.output) ? step.output
                    : (!isEmpty(step.detail) ? step.detail : step.thinking);
                if (isEmpty(out)) {
                    parent.addView(buildChatMuted("工具没有返回内容"));
                } else {
                    String err = jsonError(out);
                    if (!err.isEmpty()) parent.addView(buildChatError(err), new LinearLayout.LayoutParams(-1, -2));
                    else parent.addView(buildChatCode(clipText(out, 2400)), new LinearLayout.LayoutParams(-1, -2));
                }
            }
        } else if ("error".equals(kind)) {
            String msg = !isEmpty(step.thinking) ? step.thinking
                : (!isEmpty(step.detail) ? step.detail : step.output);
            if (isEmpty(msg)) parent.addView(buildChatMuted("运行出错"));
            else parent.addView(buildChatError(msg), new LinearLayout.LayoutParams(-1, -2));
        } else {
            String content = !isEmpty(step.thinking) ? step.thinking : step.detail;
            if (isEmpty(content)) parent.addView(buildChatMuted("（没有内容）"));
            else parent.addView(renderMarkdownBlock(content), new LinearLayout.LayoutParams(-1, -2));
            if (running) parent.addView(buildChatCursor());
        }
    }

    private View buildUserMessage(AgentModels.Step step) {
        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(Gravity.END);
        LinearLayout.LayoutParams wrapLp = new LinearLayout.LayoutParams(-1, -2);
        wrapLp.bottomMargin = dp(11);
        wrap.setLayoutParams(wrapLp);

        if (step.images != null && !step.images.isEmpty()) {
            for (AgentModels.ImageRef ref : step.images) {
                File file = null;
                if (engine != null && engine.storeRef() != null) file = engine.storeRef().imageFile(dbChatId, ref);
                if (file == null || !file.exists()) continue;
                ImageView image = new ImageView(context);
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                GradientDrawable bg = NativeTheme.rounded(isDark() ? 0xFF24262D : 0xFFEDE8DF, dp(11));
                bg.setStroke(Math.max(1, dp(1.2f)), isDark() ? 0x99FB7299 : 0x88FB7299);
                image.setBackground(bg);
                image.setClipToOutline(true);
                Glide.with(context).load(file).centerCrop().into(image);
                LinearLayout.LayoutParams imgLp = new LinearLayout.LayoutParams(dp(156), dp(56));
                imgLp.bottomMargin = dp(6);
                wrap.addView(image, imgLp);
            }
        }
        TextView bubble = new TextView(context);
        bubble.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        bubble.setLineSpacing(dp(3f), 1.38f);
        bubble.setTextColor(isDark() ? 0xFFFFD1DE : 0xFF5A2434);
        GradientDrawable bg = new GradientDrawable();
        int fill = isDark() ? 0x33FB7299 : 0xFFFFECF1;
        bg.setColor(fill);
        float r = dp(10);
        bg.setCornerRadii(new float[]{r, r, r, r, dp(3), dp(3), r, r});
        bubble.setBackground(bg);
        bubble.setPadding(dp(15), dp(11), dp(15), dp(11));
        String text = !isEmpty(step.thinking) ? step.thinking : step.detail;
        bubble.setText(formatInline(text));
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(-2, -2);
        bLp.gravity = Gravity.END;
        wrap.addView(bubble, bLp);
        return wrap;
    }

    private View buildAssistantMessage(final AgentModels.Step step, String rowKey) {
        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams wrapLp = new LinearLayout.LayoutParams(-1, -2);
        wrapLp.bottomMargin = dp(6);
        wrap.setLayoutParams(wrapLp);
        String rawText = !isEmpty(step.thinking) ? step.thinking : step.detail;
        String trimmed = rawText == null ? "" : rawText.trim();
        boolean running = "running".equals(step.state);
        final String foldKey = "r:" + rowKey;
        // Every assistant reply is expanded by default; users can collapse it
        // explicitly, and trace/process groups stay collapsed by default.
        final boolean open = !chatCollapsed.contains(foldKey);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setMinimumHeight(dp(40));
        header.setPadding(dp(4), dp(8), dp(4), dp(8));
        header.setClickable(true);
        header.setFocusable(true);
        header.setContentDescription("AI 回复");

        String labelText = isSidebarChat(dbChatId) ? "AI 陪看" : "AI 回复";
        String id = step.id == null ? "" : step.id;
        if ("side-draft".equals(id)) {
            labelText = "初始对话 · 初稿";
        } else if ("side-overview".equals(id)) {
            labelText = "进阶主线 · 定稿";
        } else if (id.startsWith("side-reply-")) {
            boolean hasImage = false;
            for (int i = 0; i < dbOrder.size(); i += 1) {
                AgentModels.Step s = dbSteps.get(dbOrder.get(i));
                if (s != null && "user".equals(s.kind) && s.images != null && !s.images.isEmpty()) {
                    hasImage = true;
                }
            }
            if (hasImage) labelText = "画面解读";
        }
        TextView label = new TextView(context);
        label.setText(labelText);
        label.setTextColor(accent());
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
        label.setTypeface(NativeTheme.titleTypeface());
        label.setSingleLine(true);
        header.addView(label, new LinearLayout.LayoutParams(-2, -2));

        if (running) {
            TextView state = new TextView(context);
            state.setText("正在生成");
            state.setTextColor(accent());
            state.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            state.setTypeface(NativeTheme.bodyTypeface());
            state.setSingleLine(true);
            LinearLayout.LayoutParams stateLp = new LinearLayout.LayoutParams(-2, -2);
            stateLp.leftMargin = dp(6);
            header.addView(state, stateLp);
        }
        String preview = plainPreview(trimmed, 54);
        if (!preview.isEmpty()) {
            TextView previewView = new TextView(context);
            previewView.setText(preview);
            previewView.setTextColor(drawerSubtle());
            previewView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            previewView.setTypeface(NativeTheme.bodyTypeface());
            previewView.setSingleLine(true);
            previewView.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(0, -2, 1f);
            pvLp.leftMargin = dp(8);
            header.addView(previewView, pvLp);
        } else {
            header.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1f));
        }
        TextView arrow = foldChevron(open);
        LinearLayout.LayoutParams arrowLp = new LinearLayout.LayoutParams(dp(20), dp(24));
        arrowLp.leftMargin = dp(4);
        header.addView(arrow, arrowLp);
        wrap.addView(header, new LinearLayout.LayoutParams(-1, -2));

        final LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(4), dp(0), dp(2), dp(8));
        body.setVisibility(open ? VISIBLE : GONE);
        if (trimmed.isEmpty()) {
            body.addView(buildChatMuted(running ? "正在生成回复…" : "（空回复）"));
        } else {
            body.addView(renderMarkdownBlock(trimmed), new LinearLayout.LayoutParams(-1, -2));
            if (running) body.addView(buildChatCursor());
        }
        wrap.addView(body, new LinearLayout.LayoutParams(-1, -2));

        final FoldBody fold = new FoldBody(body, arrow, null, null);
        header.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                Haptics.tap(v);
                boolean next = chatCollapsed.contains(foldKey);
                if (next) chatCollapsed.remove(foldKey); else chatCollapsed.add(foldKey);
                fold.setOpen(next);
            }
        });
        return wrap;
    }

    private View renderMarkdownBlock(String text) {
        MarkdownRenderer renderer = new MarkdownRenderer(context, new MarkdownRenderer.Listener() {
            @Override
            public void onVideo(String bvid) {
                if (killed || bvid == null || bvid.isEmpty()) return;
                VideoItem item = new VideoItem();
                item.bvid = bvid;
                if (host != null && host.onOpenVideo(item)) return;
                openVideo(bvid, "", "", -1);
            }

            @Override
            public void onVideoItem(VideoItem item) {
                if (killed || item == null || item.bvid == null || item.bvid.isEmpty()) return;
                if (host != null && host.onOpenVideo(item)) return;
                openVideo(item.bvid, item.title == null ? "" : item.title, item.pic == null ? "" : item.pic, -1);
            }

            @Override
            public VideoItem cachedVideo(String bvid) {
                return bvid == null ? null : videoCardCache.get(bvid);
            }

            @Override
            public void requestVideo(final String bvid, final MarkdownRenderer.VideoCardCallback callback) {
                requestVideoCard(bvid, callback);
            }
        });
        return renderer.render(text);
    }

    private void requestVideoCard(final String bvid, final MarkdownRenderer.VideoCardCallback callback) {
        if (bvid == null || bvid.isEmpty() || callback == null) return;
        if (killed) {
            callback.onResult(null);
            return;
        }
        VideoItem cached = videoCardCache.get(bvid);
        if (cached != null) {
            callback.onResult(cached);
            return;
        }
        if (videoCardFailed.contains(bvid)) {
            callback.onResult(null);
            return;
        }
        List<MarkdownRenderer.VideoCardCallback> waiters = videoCardWaiters.get(bvid);
        if (waiters == null) {
            waiters = new ArrayList<>();
            videoCardWaiters.put(bvid, waiters);
        }
        waiters.add(callback);
        if (videoCardLoading.contains(bvid)) return;
        videoCardLoading.add(bvid);
        if (videoCardCookies == null) {
            videoCardCookies = new CookieStore(context.getApplicationContext());
        }
        final CookieStore cookies = videoCardCookies;
        videoCardPool.execute(new Runnable() {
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
                            loaded = videoItemFromViewData(data, bvid);
                        }
                    }
                } catch (Throwable ignored) {
                }
                final VideoItem item = loaded;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        videoCardLoading.remove(bvid);
                        if (killed) return;
                        if (item != null) videoCardCache.put(bvid, item);
                        else videoCardFailed.add(bvid);
                        List<MarkdownRenderer.VideoCardCallback> callbacks = videoCardWaiters.remove(bvid);
                        if (callbacks != null) {
                            for (int i = 0; i < callbacks.size(); i += 1) {
                                callbacks.get(i).onResult(item);
                            }
                        }
                    }
                });
            }
        });
    }

    private static VideoItem videoItemFromViewData(JSONObject data, String fallbackBvid) {
        VideoItem item = new VideoItem();
        item.bvid = data.optString("bvid", fallbackBvid);
        if (item.bvid == null || item.bvid.isEmpty()) item.bvid = fallbackBvid;
        item.aid = data.optLong("aid", 0L);
        item.cid = data.optLong("cid", 0L);
        JSONObject owner = data.optJSONObject("owner");
        if (owner != null) {
            item.mid = owner.optLong("mid", 0L);
            String ownerName = htmlText(owner.optString("name", ""));
            item.owner = ownerName.isEmpty() ? "UP 主" : ownerName;
            item.ownerFace = VideoItem.https(owner.optString("face", ""));
        }
        String title = htmlText(data.optString("title", ""));
        item.title = title.isEmpty() ? fallbackBvid : title;
        item.pic = VideoItem.https(data.optString("pic", ""));
        item.durationSec = data.optInt("duration", 0);
        item.duration = formatCardDuration(item.durationSec);
        JSONObject stat = data.optJSONObject("stat");
        if (stat != null) {
            item.play = stat.optLong("view", 0L);
            item.like = stat.optLong("like", 0L);
            item.coin = stat.optLong("coin", 0L);
            item.favorite = stat.optLong("favorite", 0L);
            item.reply = stat.optLong("reply", 0L);
        }
        item.playText = NativeTheme.count(Math.max(0L, item.play));
        item.pubdate = data.optLong("pubdate", 0L);
        item.desc = htmlText(data.optString("desc", ""));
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

    private static String htmlText(String html) {
        if (html == null) return "";
        String text = html.replaceAll("<[^>]+>", "");
        return text.replace("&amp;", "&").replace("&quot;", "\"")
            .replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&nbsp;", " ").trim();
    }

    private TextView buildChatMuted(String text) {
        TextView view = new TextView(context);
        view.setText(text == null ? "" : text);
        view.setTextColor(drawerSubtle());
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.8f);
        view.setTypeface(NativeTheme.bodyTypeface());
        view.setLineSpacing(dp(1.5f), 1.3f);
        view.setPadding(dp(2), dp(4), dp(2), dp(4));
        return view;
    }

    private TextView buildChatError(String text) {
        TextView view = new TextView(context);
        view.setText(text == null ? "" : text);
        view.setTextColor(DANGER);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        view.setTypeface(NativeTheme.bodyTypeface());
        view.setLineSpacing(dp(2), 1.3f);
        view.setPadding(dp(4), dp(4), dp(4), dp(4));
        view.setTextIsSelectable(true);
        return view;
    }

    private TextView buildChatCode(String text) {
        TextView view = new TextView(context);
        view.setText(text == null ? "" : text);
        view.setTextColor(drawerMuted());
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        view.setTypeface(Typeface.MONOSPACE);
        view.setLineSpacing(dp(1.6f), 1.32f);
        view.setPadding(dp(10), dp(8), dp(10), dp(8));
        GradientDrawable bg = NativeTheme.rounded(isDark() ? 0x14FFFFFF : 0x0A000000, dp(8));
        view.setBackground(bg);
        view.setTextIsSelectable(true);
        view.setHorizontallyScrolling(false);
        return view;
    }

    private static String clipText(String text, int max) {
        if (text == null) return "";
        String value = text.trim();
        if (value.length() <= max) return value;
        return value.substring(0, max) + "…";
    }

    private View buildChatCursor() {
        View cursor = new View(context);
        cursor.setBackground(NativeTheme.rounded(accent(), dp(1.5f)));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(7), dp(14));
        params.topMargin = dp(2);
        cursor.setLayoutParams(params);
        return cursor;
    }

    private static String jsonError(String output) {
        if (output == null || output.trim().isEmpty()) return "";
        try {
            JSONObject parsed = new JSONObject(output);
            if (parsed.has("error") && !parsed.isNull("error")) {
                return parsed.optString("error", "");
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private String traceStepPreview(AgentModels.Step step) {
        if (step == null) return "";
        String kind = step.kind == null ? "" : step.kind;
        String source;
        if ("thinking".equals(kind) || "prompt".equals(kind)) {
            source = !isEmpty(step.thinking) ? step.thinking : step.detail;
        } else if ("tool_call".equals(kind)) {
            source = !isEmpty(step.detail) ? step.detail : step.arguments;
        } else if ("tool_result".equals(kind)) {
            source = !isEmpty(step.detail) ? step.detail : (!isEmpty(step.output) ? step.output : step.thinking);
        } else if ("error".equals(kind)) {
            source = !isEmpty(step.detail) ? step.detail : (!isEmpty(step.thinking) ? step.thinking : step.output);
        } else {
            source = !isEmpty(step.thinking) ? step.thinking : step.detail;
        }
        return plainPreview(source, 64);
    }

    private String plainPreview(String raw, int max) {
        if (raw == null) return "";
        String text = raw.replace("\r\n", "\n").replace('\r', '\n');
        text = text.replaceAll("(?s)```.*?```", " ");
        text = text.replaceAll("```[\\s\\S]*", " ");
        text = text.replaceAll("(?m)^\\s{0,3}#{1,6}\\s*", "");
        text = text.replaceAll("(?m)^\\s*>\\s?", "");
        text = text.replaceAll("(?m)^\\s*[-*+\\u2022]\\s+", "");
        text = text.replaceAll("(?m)^\\s*\\d+[.)]\\s+", "");
        text = text.replace("**", "").replace("__", "").replace("~~", "").replace("`", "");
        text = text.replaceAll("\\[([^\\]\\n]*)\\]\\([^)]*\\)", "$1");
        text = text.replaceAll("\\s+", " ").trim();
        if (max > 0 && text.length() > max) text = text.substring(0, max) + "…";
        return text;
    }

    private TextView foldChevron(boolean open) {
        TextView arrow = new TextView(context);
        arrow.setText("\u203A");
        arrow.setTextColor(drawerSubtle());
        arrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        arrow.setGravity(Gravity.CENTER);
        arrow.setIncludeFontPadding(false);
        arrow.setRotation(open ? 90f : 0f);
        return arrow;
    }

    private void updateChatHeader() {
        if (dbMeta == null) {
            chatSub.setText("");
            return;
        }
        boolean sidebar = isSidebarChat(dbChatId);
        if (sidebar) {
            chatSub.setText("● 视频唯一对话 · 可随时提问");
            chatSub.setTextColor(accent());
            chatInput.setHint("问这个视频的任何问题…");
        } else {
            chatSub.setText("对话历史 · 继续追问");
            chatSub.setTextColor(drawerMuted());
            chatInput.setHint("输入消息…");
        }
    }

    private void updatePhaseUi() {
        updateChatHeader();
        if (mode == MODE_CHAT) {
            chatPending.setVisibility(GONE);
        }
        if (mode == MODE_ASK) updateAskStatus();
    }

    private boolean isVideoAnalysisReady(String bvid) {
        if (bvid == null || bvid.isEmpty() || engine == null || engine.sidebar() == null) return true;
        String phase = engine.sidebar().phaseOf(bvid);
        return "ready".equals(phase) && !engine.sidebar().isLoopActive(bvid);
    }

    private void sendChatMessage() {
        if (engine == null) engine = lazyEngine();
        if (engine == null) return;
        String text = chatInput.getText() == null ? "" : chatInput.getText().toString().trim();
        if (text.isEmpty()) return;
        chatInput.setText("");
        hideKeyboard();
        try {
            engine.send(text);
        } catch (Throwable error) {
            Toast.makeText(context, AgentEngine.messageOf(error), Toast.LENGTH_SHORT).show();
        }
        schedulePoll(0L);
    }

    // ------------------------------------------------------------------ ask flow

    private void updateAskStatus() {
        if (askStatusMain == null) return;
        if (askFramePath.isEmpty()) {
            askStatusMain.setText("正在截取圈选画面…");
            askStatusSub.setText("马上把圈住的这一帧作为图片输入，不用重新画。");
            askProgress.setProgress(18);
            askStatusMain.setTextColor(accent());
            return;
        }
        askStatusMain.setText("视频已就绪 · 可以直接提问");
        askStatusSub.setText("不用等速览和分析完成，提问会立刻处理；分析结果完成后会自动补进后续上下文。");
        askProgress.setProgress(100);
        askStatusMain.setTextColor(isDark() ? 0xFF7ED6A8 : 0xFF1F7A58);
    }

    private void submitAsk(String rawQuestion) {
        if (askSubmitting) return;
        if (engine == null) engine = lazyEngine();
        if (engine == null) return;
        String question = rawQuestion == null ? "" : rawQuestion.trim();
        if (question.isEmpty()) question = "解释我圈出的画面";
        if (askFramePath.isEmpty()) {
            pendingAskQuestion = question;
            askStatusSub.setText("画面截取完成后会自动提交这条提问。");
            return;
        }
        final String bvid = askBvid;
        final String text = question;
        final String path = askFramePath;
        final String label = askFrameLabel;
        final double seconds = askSeconds;
        askSubmitting = true;
        askSend.setAlpha(0.5f);
        hideKeyboard();
        actionPool.execute(new Runnable() {
            @Override
            public void run() {
                String failure = "";
                try {
                    engine.sidebar().sayFrame(bvid, text, path, label, seconds);
                } catch (Throwable t) {
                    failure = AgentEngine.messageOf(t);
                }
                final String error = failure;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        askSubmitting = false;
                        askSend.setAlpha(1f);
                        if (!error.isEmpty()) {
                            Toast.makeText(context, error, Toast.LENGTH_SHORT).show();
                            return;
                        }
                        String chatId = SidebarAiService.chatIdFor(bvid);
                        desiredChatId = chatId;
                        dbChatId = "";
                        dbRevision = 0L;
                        dbOrder.clear();
                        dbSteps.clear();
                        dbMeta = null;
                        dbMetaSig = "";
                        pollHasResult = false;
                        engine.focusSidebarChat(chatId);
                        openVideo(bvid, askTitle, "", VideoAiPanel.TAB_ASK);
                    }
                });
            }
        });
    }

    // ------------------------------------------------------------------ text helpers

    private static boolean isEmpty(String value) {
        return value == null || value.trim().isEmpty();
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

    private CharSequence formatMarkdown(String raw) {
        String text = raw == null ? "" : raw.replace("\r\n", "\n");
        SpannableStringBuilder out = new SpannableStringBuilder();
        String[] lines = text.split("\n", -1);
        boolean first = true;
        for (String rawLine : lines) {
            String line = rawLine;
            String trimmed = line.trim();
            if (trimmed.startsWith("```")) {
                continue;
            }
            boolean heading = false;
            while (trimmed.startsWith("#")) {
                trimmed = trimmed.substring(1).trim();
                heading = true;
            }
            if (trimmed.startsWith("- ") || trimmed.startsWith("* ")) {
                trimmed = "• " + trimmed.substring(2);
            }
            if (!first) out.append('\n');
            first = false;
            int start = out.length();
            CharSequence styled = formatInline(trimmed);
            out.append(styled);
            if (heading) {
                out.setSpan(new StyleSpan(Typeface.BOLD), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new ForegroundColorSpan(isDark() ? 0xFFF2F4F8 : 0xFF14161A), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        killed = true;
        main.removeCallbacks(pollRunnable);
        main.removeCallbacks(historyRefreshRunnable);
        main.removeCallbacks(phaseRunnable);
        if (this.sheetAnimator != null) this.sheetAnimator.cancel();
        if (this.panelAnimator != null) this.panelAnimator.cancel();
        if (this.peekSwapAnimator != null) this.peekSwapAnimator.cancel();
        if (this.historyTabAnimator != null) {
            this.historyTabAnimator.cancel();
            this.historyTabAnimator = null;
        }
        if (this.videoPanel != null) this.videoPanel.destroy();
        this.favoritesPool.shutdownNow();
        setBlurPausedForDrawer(false);
        pollPool.shutdownNow();
        actionPool.shutdownNow();
        historyPool.shutdownNow();
        this.videoCardPool.shutdownNow();
    }

    // ------------------------------------------------------------------ gesture sheet

    private int titlebarBottom() {
        View panel = panelFor(mode);
        View head = mode == MODE_HISTORY ? historyHeader
            : (mode == MODE_CHAT ? chatHeader
            : (mode == MODE_ASK ? askHeader : (mode == MODE_VIDEO && videoPanel != null ? videoPanel.dragHeader() : null)));
        if (panelHost == null || head == null || head.getBottom() <= 0) return dp(78f);
        int hostTop = (body != null ? body.getTop() : 0) + panelHost.getTop();
        int panelTop = panel == videoPanel ? 0 : panel.getTop();
        return Math.max(dp(52f), hostTop + panelTop + head.getBottom());
    }

    private final class DrawerSheet extends FrameLayout {
        private static final int DRAG_NONE = 0;
        private static final int DRAG_PEEK_UP = 1;
        private static final int DRAG_DISMISS = 2;

        private float downX;
        private float downY;
        private long downAt;
        private boolean dragging;
        private int dragMode = DRAG_NONE;
        private boolean downInTitlebar;
        private boolean downCanDismiss;
        private float dragStartY;
        private float dragStartScrim;

        private boolean pointCanScrollUp(View view, float x, float y) {
            if (view == null || view.getVisibility() != VISIBLE) return false;
            boolean can = view.canScrollVertically(-1);
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int i = group.getChildCount() - 1; i >= 0; i -= 1) {
                    View child = group.getChildAt(i);
                    if (child == null || child.getVisibility() != VISIBLE) continue;
                    float cx = x - child.getLeft() - child.getTranslationX();
                    float cy = y - child.getTop() - child.getTranslationY();
                    if (cx < 0f || cy < 0f || cx >= child.getWidth() || cy >= child.getHeight()) continue;
                    if (pointCanScrollUp(child, cx, cy)) return true;
                }
            }
            return can;
        }

        DrawerSheet(Context ctx) {
            super(ctx);
            setClickable(true);
            setFocusable(false);
        }

        private void beginTracking(MotionEvent ev) {
            downX = ev.getRawX();
            downY = ev.getRawY();
            downAt = SystemClock.uptimeMillis();
            dragging = false;
            dragMode = DRAG_NONE;
            downInTitlebar = isExpandedMode(mode) && mode != MODE_FAVORITES && ev.getY() <= titlebarBottom();
            downCanDismiss = isExpandedMode(mode)
                && (downInTitlebar || !pointCanScrollUp(sheet, ev.getX(), ev.getY()));
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                beginTracking(ev);
                return false;
            }
            if (action == MotionEvent.ACTION_MOVE && !dragging) {
                float dy = ev.getRawY() - downY;
                float dx = ev.getRawX() - downX;
                if (mode == MODE_COLLAPSED) {
                    // Collapsed peek: upward swipe opens the conversation history.
                    if (dy < -touchSlop && Math.abs(dy) > Math.abs(dx) * 1.15f) {
                        startDrag(DRAG_PEEK_UP);
                        updatePeekDragPreview(Math.max(0f, -dy));
                        return true;
                    }
                } else if (isExpandedMode(mode) && downCanDismiss) {
                    // Expanded panels: swiping down when content is at the top or
                    // on the titlebar dismisses, while scrollable body content keeps
                    // all of its own vertical scrolling.
                    if (dy > touchSlop && Math.abs(dy) > Math.abs(dx) * 1.15f) {
                        startDrag(DRAG_DISMISS);
                        updateDismissDrag(ev.getRawY());
                        return true;
                    }
                }
            }
            return false;
        }

        private void startDrag(int type) {
            dragging = true;
            dragMode = type;
            setBlurPausedForDrawer(true);
            if (sheetAnimator != null) {
                sheetAnimator.cancel();
                sheetAnimator = null;
            }
            if (type == DRAG_DISMISS) {
                int targetHeight = isExpandedMode(mode) ? targetHeightFor(mode) : 0;
                if (targetHeight > 0 && Math.abs(sheetHeight() - targetHeight) > 1) {
                    applySheetHeight(targetHeight);
                }
                dragStartY = sheet.getTranslationY();
                dragStartScrim = scrimAlpha;
                if (sheet.getWidth() > 0 && sheetHeight() > 0) {
                    sheet.setLayerType(View.LAYER_TYPE_HARDWARE, null);
                }
            } else if (type == DRAG_PEEK_UP) {
                beginPeekDragPreview();
            }
        }

        private void updateDismissDrag(float rawY) {
            float dy = Math.max(0f, rawY - downY);
            float translation = dragStartY + dy;
            float height = Math.max(1f, sheetHeight());
            sheet.setTranslationY(translation);
            float progress = Math.max(0f, Math.min(1f, translation / Math.max(1f, height * 0.78f)));
            float alpha = dragStartScrim * Math.max(0f, 1f - progress);
            scrimAlpha = alpha;
            if (alpha > 0.001f && scrim.getVisibility() != VISIBLE) scrim.setVisibility(VISIBLE);
            scrim.setAlpha(alpha);
            updateShadowForSheet();
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                beginTracking(ev);
                return true;
            }
            if (action == MotionEvent.ACTION_MOVE) {
                if (mode == MODE_COLLAPSED) {
                    float dy = ev.getRawY() - downY;
                    if (!dragging && dy < -touchSlop) startDrag(DRAG_PEEK_UP);
                    if (dragging) {
                        updatePeekDragPreview(Math.max(0f, -dy));
                    }
                    return true;
                }
                if (isExpandedMode(mode)) {
                    if (!dragging && downCanDismiss) {
                        float dx = ev.getRawX() - downX;
                        float dyCheck = ev.getRawY() - downY;
                        if (dyCheck > touchSlop && Math.abs(dyCheck) > Math.abs(dx) * 1.15f) {
                            startDrag(DRAG_DISMISS);
                        }
                    }
                    if (!dragging || dragMode != DRAG_DISMISS) return true;
                    updateDismissDrag(ev.getRawY());
                    return true;
                }
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (!dragging) {
                    return true;
                }
                dragging = false;
                int usedMode = dragMode;
                dragMode = DRAG_NONE;
                float dy = ev.getRawY() - downY;
                long elapsed = Math.max(1L, SystemClock.uptimeMillis() - downAt);
                float velocity = dy / (elapsed / 1000.0f);
                if (usedMode == DRAG_PEEK_UP && mode == MODE_COLLAPSED) {
                    finishPeekDragPreview(action != MotionEvent.ACTION_UP, -velocity);
                } else if (usedMode == DRAG_DISMISS && isExpandedMode(mode)) {
                    float dragged = Math.max(0f, sheet.getTranslationY() - dragStartY);
                    float height = Math.max(1f, sheetHeight());
                    float threshold = Math.max(dp(36f), Math.min(dp(76f), height * 0.12f));
                    boolean dismiss = action == MotionEvent.ACTION_UP
                        && (dragged > threshold || (dragged > touchSlop && velocity > 620f));
                    if (dismiss) {
                        closeDrawer();
                    } else {
                        final float startY = sheet.getTranslationY();
                        final float startAlpha = scrimAlpha;
                        animateSheetY(startY, 0f, startAlpha, 1f, DrawerMotion.settleDuration(startY / height),
                            new Runnable() {
                                @Override
                                public void run() {
                                    scrimAlpha = 1f;
                                    scrim.setAlpha(1f);
                                    scrim.setVisibility(VISIBLE);
                                    applyModePanels(mode);
                                    applySheetHeight(Math.max(1, targetHeightFor(mode)));
                                    sheet.setTranslationY(0f);
                                    sheet.setAlpha(1f);
                                    updateShadowForSheet();
                                }
                            });
                    }
                }
                return true;
            }
            return super.onTouchEvent(ev);
        }
    }
}
