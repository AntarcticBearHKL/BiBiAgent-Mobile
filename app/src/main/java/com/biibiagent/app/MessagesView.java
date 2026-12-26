package com.biibiagent.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.CircleCrop;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/* Flat private messages + notifications page, ported from the desktop client. */
final class MessagesView extends FrameLayout {
    static final int TAB_DM = 0;
    static final int TAB_NOTICE = 1;
    private static final String[] NOTICE_KINDS = {"reply", "at", "like"};
    private static final String[] NOTICE_LABELS = {"回复", "@", "赞"};
    private static final int[] NOTICE_COLORS = {0xFFFF6699, 0xFFFF8A3D, 0xFF7C9BFF};

    interface Listener {
        void onClose();
        void onLogin();
    }

    private static final class DmSession {
        long talkerId;
        long atTime;
        long unread;
        String name = "";
        String face = "";
        String preview = "";
    }

    private static final class DmMessage {
        long senderUid;
        long timestamp;
        long seqno;
        int msgType;
        int msgStatus;
        String text = "";
        String image = "";
    }

    private static final class NoticeItem {
        long id;
        long time;
        long count;
        String kind = "";
        String nickname = "";
        String avatar = "";
        String title = "";
        String detail = "";
    }

    private final Context context;
    private final BiliExtras extras;
    private final CookieStore cookies;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(2);
    private final ExecutorService noticePool = Executors.newFixedThreadPool(3);
    private final SharedPreferences prefs;
    private final long accountMid;

    private final LinearLayout root;
    private LinearLayout headerBar;
    private FrameLayout tabWrap;
    private View tabIndicator;
    private TextView dmTab;
    private TextView noticeTab;
    private ValueAnimator tabAnimator;
    private int shownTab = -1;
    private final ArgbEvaluator argbEvaluator = new ArgbEvaluator();
    private FrostedBackdropView topBlur;
    private final FrameLayout bodyHost;

    private final List<DmSession> sessions = new ArrayList<>();
    private final List<NoticeItem> notices = new ArrayList<>();
    private final long[] noticeCursorId = new long[3];
    private final long[] noticeCursorTime = new long[3];
    private final boolean[] noticeEnded = {true, true, true};
    private final int[] noticeCounts = new int[3];

    private DmSession thread;
    private final List<DmMessage> threadMessages = new ArrayList<>();
    private final Map<String, String> threadEmotes = new LinkedHashMap<>();
    private long minSeqno;
    private boolean threadHasMore;
    private boolean threadLoading;
    private int threadRequest;
    private ScrollView threadScroll;
    private LinearLayout threadStack;
    private EditText composer;
    private TextView sendButton;
    private boolean sending;
    private ScrollView sessionScroll;
    private ScrollView noticeScroll;

    private int tab = TAB_DM;
    private boolean destroyed;
    private boolean loading;
    private boolean sessionsLoading;
    private boolean noticesLoading;
    private boolean noticesLoaded;
    private boolean unreadLoading;
    private boolean threadPolling;
    private boolean noticePolling;
    private boolean polling;
    private int pollTick;
    private int noticePollIndex;
    private long unreadReply;
    private long unreadAt;
    private long unreadLike;
    private long serverChatUnread;

    private TextView loadingLabel;
    private String loadingText = "";
    private int loadingDots;
    private boolean loadingDotActive;

    private final Runnable loadingDotRunnable = new Runnable() {
        @Override // java.lang.Runnable
        public void run() {
            if (!loadingDotActive || loadingLabel == null || destroyed) {
                return;
            }
            loadingDots = (loadingDots + 1) % 4;
            loadingLabel.setText(loadingText + dots(loadingDots));
            main.postDelayed(this, 380L);
        }
    };

    private final Runnable pollRunnable = new Runnable() {
        @Override // java.lang.Runnable
        public void run() {
            if (!polling || destroyed) {
                return;
            }
            if (!cookies.loggedIn()) {
                main.postDelayed(this, 500L);
                return;
            }
            pollTick += 1;
            if ((pollTick & 1) == 0) {
                loadUnread();
            }
            if (tab == TAB_DM) {
                if (thread != null) {
                    pollThread();
                } else {
                    pollSessions();
                }
            } else {
                pollNotices();
            }
            main.postDelayed(this, 500L);
        }
    };

    MessagesView(Context context, BiliExtras extras, CookieStore cookies, Listener listener) {
        this(context, extras, cookies, listener, TAB_DM);
    }

    MessagesView(Context context, BiliExtras extras, CookieStore cookies, Listener listener, int initialTab) {
        super(context);
        this.context = context;
        this.extras = extras;
        this.cookies = cookies;
        this.listener = listener;
        this.prefs = NativeTheme.prefs(context);
        long mid = 0L;
        try {
            mid = Long.parseLong(cookies.get("DedeUserID"));
        } catch (Throwable ignored) {
        }
        this.accountMid = mid;
        this.tab = initialTab == TAB_NOTICE ? TAB_NOTICE : TAB_DM;
        setBackgroundColor(NativeTheme.background(context));

        this.root = new LinearLayout(context);
        this.root.setOrientation(1);
        this.root.setBackgroundColor(NativeTheme.background(context));
        addView(this.root, new FrameLayout.LayoutParams(-1, -1));

        this.headerBar = new LinearLayout(context);
        this.headerBar.setOrientation(1);
        this.headerBar.setBackgroundColor(NativeTheme.background(context));
        this.headerBar.setPadding(NativeTheme.dp(context, 16.0f),
            statusBar() + NativeTheme.dp(context, 6.0f),
            NativeTheme.dp(context, 16.0f), NativeTheme.dp(context, 4.0f));
        this.root.addView(this.headerBar, new LinearLayout.LayoutParams(-1, -2));

        this.bodyHost = new FrameLayout(context);
        this.bodyHost.setBackgroundColor(NativeTheme.background(context));
        this.root.addView(this.bodyHost, new LinearLayout.LayoutParams(-1, 0, 1.0f));

        buildDock();
        updateTabs();
        updateDockVisibility();

        this.topBlur = new FrostedBackdropView(context);
        this.topBlur.setSource(this.bodyHost);
        FrameLayout.LayoutParams topBlurParams = new FrameLayout.LayoutParams(-1, TopBlur.height(this, 14));
        topBlurParams.gravity = Gravity.TOP;
        addView(this.topBlur, topBlurParams);
        TopBlur.install(this, this.topBlur, 14);

        if (!cookies.loggedIn()) {
            renderLogin();
            return;
        }
        loadUnread();
        if (this.tab == TAB_NOTICE) {
            loadNotices(true);
        } else {
            loadSessions(false);
        }
    }

    /** Drawer-style switcher at the top of the Messages page. */
    private void buildDock() {
        Context c = this.context;
        this.tabWrap = new FrameLayout(c);
        this.tabIndicator = new View(c);
        GradientDrawable indicatorBg = NativeTheme.rounded(NativeTheme.tabPill(c), NativeTheme.dp(c, 10.0f));
        this.tabIndicator.setBackground(indicatorBg);
        this.tabWrap.addView(this.tabIndicator,
            new FrameLayout.LayoutParams(0, NativeTheme.dp(c, 42.0f), Gravity.TOP | Gravity.START));
        LinearLayout dockRow = new LinearLayout(c);
        dockRow.setOrientation(0);
        dockRow.setGravity(17);
        dockRow.setBackground(null);
        this.dmTab = dockButton("私信");
        this.noticeTab = dockButton("通知");
        this.dmTab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                Haptics.tap(view);
                MessagesView.this.selectTab(TAB_DM);
            }
        });
        this.noticeTab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                Haptics.tap(view);
                MessagesView.this.selectTab(TAB_NOTICE);
            }
        });
        LinearLayout.LayoutParams first = new LinearLayout.LayoutParams(0, NativeTheme.dp(c, 42.0f), 1.0f);
        first.leftMargin = NativeTheme.dp(c, 3.0f);
        first.rightMargin = NativeTheme.dp(c, 3.0f);
        LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(0, NativeTheme.dp(c, 42.0f), 1.0f);
        second.leftMargin = NativeTheme.dp(c, 3.0f);
        second.rightMargin = NativeTheme.dp(c, 3.0f);
        dockRow.addView(this.dmTab, first);
        dockRow.addView(this.noticeTab, second);
        this.tabWrap.addView(dockRow, new FrameLayout.LayoutParams(-1, NativeTheme.dp(c, 42.0f)));
        this.tabWrap.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if ((right - left) != (oldRight - oldLeft)) positionTabIndicator(false);
            }
        });
        LinearLayout.LayoutParams wrapLp = new LinearLayout.LayoutParams(-1, -2);
        wrapLp.topMargin = NativeTheme.dp(c, 2.0f);
        this.headerBar.addView(this.tabWrap, wrapLp);
    }

    private TextView dockButton(String label) {
        TextView button = new TextView(this.context);
        button.setText(label);
        button.setTextSize(2, 14.0f);
        button.setTypeface(NativeTheme.titleTypeface());
        button.setGravity(17);
        button.setClickable(true);
        button.setFocusable(true);
        return button;
    }

    private void updateDockVisibility() {
        if (this.headerBar == null) {
            return;
        }
        int visibility = this.thread == null && this.cookies.loggedIn() ? 0 : 8;
        this.headerBar.setVisibility(visibility);
    }

    private int blendColor(int from, int to, float t) {
        Integer blended = (Integer) this.argbEvaluator.evaluate(Math.max(0f, Math.min(1f, t)), from, to);
        return blended == null ? to : blended;
    }

    private void positionTabIndicator(boolean animate) {
        if (this.tabWrap == null || this.tabIndicator == null) return;
        TextView selected = this.tab == TAB_NOTICE ? this.noticeTab : this.dmTab;
        if (selected == null || selected.getWidth() <= 0) return;
        FrameLayout.LayoutParams lp = this.tabIndicator.getLayoutParams() instanceof FrameLayout.LayoutParams
            ? (FrameLayout.LayoutParams) this.tabIndicator.getLayoutParams()
            : new FrameLayout.LayoutParams(selected.getWidth(), selected.getHeight(), Gravity.TOP | Gravity.START);
        lp.width = selected.getWidth();
        lp.height = selected.getHeight();
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = 0;
        this.tabIndicator.setLayoutParams(lp);
        float targetX = selected.getLeft();
        this.tabIndicator.animate().cancel();
        if (animate) {
            this.tabIndicator.animate().translationX(targetX)
                .setDuration(230L).setInterpolator(DrawerMotion.easeOut()).start();
        } else {
            this.tabIndicator.setTranslationX(targetX);
        }
    }

    private void styleDockTabs(boolean animate) {
        if (this.dmTab == null || this.noticeTab == null) return;
        int dmTarget = this.tab == TAB_DM ? NativeTheme.tabSelected(this.context) : NativeTheme.tabUnselected(this.context);
        int noticeTarget = this.tab == TAB_NOTICE ? NativeTheme.tabSelected(this.context) : NativeTheme.tabUnselected(this.context);
        this.dmTab.setTypeface(this.tab == TAB_DM ? NativeTheme.titleTypeface() : NativeTheme.bodyTypeface());
        this.noticeTab.setTypeface(this.tab == TAB_NOTICE ? NativeTheme.titleTypeface() : NativeTheme.bodyTypeface());
        if (this.tabAnimator != null) {
            this.tabAnimator.cancel();
            this.tabAnimator = null;
        }
        if (!animate) {
            this.dmTab.setTextColor(dmTarget);
            this.noticeTab.setTextColor(noticeTarget);
            return;
        }
        final int dmFrom = this.dmTab.getCurrentTextColor();
        final int noticeFrom = this.noticeTab.getCurrentTextColor();
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(220L);
        animator.setInterpolator(DrawerMotion.easeOut());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = ((Float) animation.getAnimatedValue()).floatValue();
                dmTab.setTextColor(blendColor(dmFrom, dmTarget, t));
                noticeTab.setTextColor(blendColor(noticeFrom, noticeTarget, t));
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
                if (tabAnimator == animation) tabAnimator = null;
                if (cancelled) return;
                dmTab.setTextColor(dmTarget);
                noticeTab.setTextColor(noticeTarget);
            }
        });
        this.tabAnimator = animator;
        animator.start();
    }

    private void loadUnread() {
        if (this.unreadLoading || this.destroyed) {
            return;
        }
        this.unreadLoading = true;
        this.pool.execute(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                final JSONObject value = MessagesView.this.extras.msgUnread();
                MessagesView.this.main.post(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        MessagesView.this.unreadLoading = false;
                        if (MessagesView.this.destroyed || value == null || !value.optBoolean("ok", false)) {
                            return;
                        }
                        MessagesView.this.unreadReply = value.optLong("reply", 0L);
                        MessagesView.this.unreadAt = value.optLong("at", 0L);
                        MessagesView.this.unreadLike = value.optLong("like", 0L);
                        MessagesView.this.serverChatUnread = value.optLong("chat", 0L);
                        MessagesView.this.updateTabs();
                    }
                });
            }
        });
    }

    private void pollSessions() {
        if (this.sessionsLoading || this.thread != null || this.tab != TAB_DM || this.destroyed) {
            return;
        }
        this.sessionsLoading = true;
        this.pool.execute(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                final JSONObject value = MessagesView.this.extras.dmSessions();
                MessagesView.this.main.post(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        MessagesView.this.sessionsLoading = false;
                        if (MessagesView.this.destroyed || MessagesView.this.tab != TAB_DM || MessagesView.this.thread != null) {
                            return;
                        }
                        if (value == null || !value.optBoolean("ok", false)) {
                            return;
                        }
                        List<DmSession> rows = MessagesView.this.parseSessions(value);
                        if (MessagesView.this.sameSessions(rows)) {
                            return;
                        }
                        MessagesView.this.applySessions(rows);
                        MessagesView.this.updateTabs();
                        MessagesView.this.renderSessionList();
                    }
                });
            }
        });
    }

    private boolean sameSessions(List<DmSession> rows) {
        if (rows.size() != this.sessions.size()) {
            return false;
        }
        for (int i = 0; i < rows.size(); i += 1) {
            DmSession row = rows.get(i);
            DmSession old = this.sessions.get(i);
            if (row.talkerId != old.talkerId || row.atTime != old.atTime
                || effectiveUnread(row) != old.unread
                || !equalText(row.name, old.name) || !equalText(row.preview, old.preview)) {
                return false;
            }
        }
        return true;
    }

    private static boolean equalText(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    private long effectiveUnread(DmSession session) {
        long unread = Math.max(0L, session.unread);
        long readAt = readStamp(session.talkerId);
        if (unread > 0 && readAt > 0 && session.atTime > 0 && session.atTime <= readAt) {
            unread = 0;
        }
        return unread;
    }

    private void pollThread() {
        final DmSession session = this.thread;
        if (session == null || this.threadPolling || this.threadLoading || this.destroyed) {
            return;
        }
        this.threadPolling = true;
        this.pool.execute(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                final JSONObject value = MessagesView.this.extras.dmMessages(session.talkerId, 0L);
                MessagesView.this.main.post(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        MessagesView.this.threadPolling = false;
                        if (MessagesView.this.destroyed || MessagesView.this.thread != session) {
                            return;
                        }
                        if (value == null || !value.optBoolean("ok", false)) {
                            return;
                        }
                        MessagesView.this.mergeThreadEmotes(value);
                        List<DmMessage> rows = MessagesView.this.parseMessages(value);
                        boolean changed = false;
                        for (DmMessage row : rows) {
                            if (row.seqno <= 0) {
                                continue;
                            }
                            boolean exists = false;
                            for (DmMessage message : MessagesView.this.threadMessages) {
                                if (message.seqno == row.seqno) {
                                    exists = true;
                                    break;
                                }
                            }
                            if (exists) {
                                continue;
                            }
                            for (int i = MessagesView.this.threadMessages.size() - 1; i >= 0; i -= 1) {
                                DmMessage pending = MessagesView.this.threadMessages.get(i);
                                if (pending.seqno < 0 && pending.senderUid == row.senderUid
                                    && equalText(pending.text, row.text)
                                    && Math.abs(pending.timestamp - row.timestamp) <= 120L) {
                                    MessagesView.this.threadMessages.remove(i);
                                    break;
                                }
                            }
                            MessagesView.this.threadMessages.add(row);
                            changed = true;
                        }
                        if (!changed) {
                            return;
                        }
                        MessagesView.this.sortThreadMessages();
                        DmMessage latest = null;
                        for (DmMessage message : MessagesView.this.threadMessages) {
                            if (message.seqno > 0 && (latest == null || message.timestamp >= latest.timestamp)) {
                                latest = message;
                            }
                        }
                        if (latest != null) {
                            session.preview = latest.text;
                            session.atTime = latest.timestamp;
                            MessagesView.this.markRead(session, latest.timestamp);
                        }
                        session.unread = 0;
                        MessagesView.this.updateTabs();
                        MessagesView.this.renderThread(MessagesView.this.threadAtBottom());
                    }
                });
            }
        });
    }

    private void sortThreadMessages() {
        Collections.sort(this.threadMessages, new Comparator<DmMessage>() {
            @Override // java.util.Comparator
            public int compare(DmMessage a, DmMessage b) {
                if (a.seqno <= 0 || b.seqno <= 0) {
                    if (a.seqno <= 0 && b.seqno <= 0) {
                        return Long.compare(a.timestamp, b.timestamp);
                    }
                    return a.seqno <= 0 ? 1 : -1;
                }
                int seq = Long.compare(a.seqno, b.seqno);
                return seq != 0 ? seq : Long.compare(a.timestamp, b.timestamp);
            }
        });
    }

    private boolean threadAtBottom() {
        if (this.threadScroll == null || this.threadStack == null) {
            return true;
        }
        return this.threadScroll.getScrollY() + this.threadScroll.getHeight()
            >= this.threadStack.getHeight() - NativeTheme.dp(this.context, 48.0f);
    }

    private void pollNotices() {
        if (this.noticePolling || this.noticesLoading || this.tab != TAB_NOTICE || this.destroyed) {
            return;
        }
        final int index = this.noticePollIndex;
        this.noticePollIndex = (this.noticePollIndex + 1) % 3;
        final String kind = NOTICE_KINDS[index];
        this.noticePolling = true;
        this.noticePool.execute(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                final JSONObject value = MessagesView.this.extras.msgFeed(kind, 0L, 0L);
                MessagesView.this.main.post(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        MessagesView.this.noticePolling = false;
                        if (MessagesView.this.destroyed || MessagesView.this.tab != TAB_NOTICE) {
                            return;
                        }
                        if (value == null || !value.optBoolean("ok", false)) {
                            return;
                        }
                        List<NoticeItem> rows = MessagesView.this.parseNotices(value, kind);
                        boolean changed = false;
                        for (NoticeItem row : rows) {
                            boolean exists = false;
                            for (NoticeItem item : MessagesView.this.notices) {
                                if (item.id == row.id && item.kind.equals(row.kind)) {
                                    exists = true;
                                    break;
                                }
                            }
                            if (exists) {
                                continue;
                            }
                            MessagesView.this.notices.add(row);
                            MessagesView.this.noticeCounts["reply".equals(row.kind) ? 0 : ("at".equals(row.kind) ? 1 : 2)] += 1;
                            changed = true;
                        }
                        if (!changed) {
                            return;
                        }
                        MessagesView.this.noticesLoaded = true;
                        Collections.sort(MessagesView.this.notices, new Comparator<NoticeItem>() {
                            @Override // java.util.Comparator
                            public int compare(NoticeItem a, NoticeItem b) {
                                return Long.compare(b.time, a.time);
                            }
                        });
                        MessagesView.this.renderNotices();
                    }
                });
            }
        });
    }

    private void startPolling() {
        if (this.destroyed || this.polling || !this.cookies.loggedIn() || !hasWindowFocus()) {
            return;
        }
        this.polling = true;
        this.main.removeCallbacks(this.pollRunnable);
        this.main.postDelayed(this.pollRunnable, 500L);
    }

    private void stopPolling() {
        this.polling = false;
        this.main.removeCallbacks(this.pollRunnable);
    }

    @Override // android.view.View
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (hasWindowFocus()) {
            startPolling();
        }
    }

    @Override // android.view.View
    protected void onDetachedFromWindow() {
        stopPolling();
        super.onDetachedFromWindow();
    }

    @Override // android.view.View
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (hasWindowFocus) {
            startPolling();
        } else {
            stopPolling();
        }
    }

    private void loadSessions(final boolean silent) {
        if (this.sessionsLoading || this.destroyed) {
            return;
        }
        this.sessionsLoading = true;
        if (!silent && this.sessions.isEmpty()) {
            showLoading("正在加载私信");
        }
        this.pool.execute(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                final JSONObject value = MessagesView.this.extras.dmSessions();
                MessagesView.this.main.post(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        MessagesView.this.sessionsLoading = false;
                        if (MessagesView.this.destroyed) {
                            return;
                        }
                        if (value == null || !value.optBoolean("ok", false)) {
                            if (value != null && value.optBoolean("needLogin", false)) {
                                MessagesView.this.renderLogin();
                                return;
                            }
                            if (!silent) {
                                MessagesView.this.showError(value == null ? "私信会话加载失败" : value.optString("error", "私信会话加载失败"));
                            }
                            return;
                        }
                        MessagesView.this.applySessions(MessagesView.this.parseSessions(value));
                        MessagesView.this.updateTabs();
                        if (MessagesView.this.tab == TAB_DM && MessagesView.this.thread == null
                            && (!silent || MessagesView.this.sessions.isEmpty())) {
                            MessagesView.this.renderSessionList();
                        }
                    }
                });
            }
        });
    }

    private void applySessions(List<DmSession> rows) {
        this.sessions.clear();
        this.sessions.addAll(rows);
        for (DmSession session : this.sessions) {
            session.unread = effectiveUnread(session);
        }
    }

    private List<DmSession> parseSessions(JSONObject value) {
        List<DmSession> rows = new ArrayList<>();
        JSONArray items = value.optJSONArray("items");
        if (items != null) {
            for (int i = 0; i < items.length(); i += 1) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) continue;
                DmSession session = new DmSession();
                session.talkerId = item.optLong("talkerId", 0L);
                session.atTime = item.optLong("atTime", 0L);
                session.unread = item.optLong("unread", 0L);
                session.name = item.optString("name", "");
                session.face = item.optString("face", "");
                session.preview = item.optString("preview", "");
                if (session.talkerId > 0) rows.add(session);
            }
        }
        return rows;
    }

    private void renderSessionList() {
        stopLoading();
        int oldScroll = this.sessionScroll == null ? 0 : this.sessionScroll.getScrollY();
        this.bodyHost.removeAllViews();
        this.thread = null;
        updateDockVisibility();
        ScrollView scroll = new ScrollView(this.context);
        scroll.setClipToPadding(false);
        this.sessionScroll = scroll;
        LinearLayout stack = new LinearLayout(this.context);
        stack.setOrientation(1);
        stack.setPadding(0, NativeTheme.dp(this.context, 8.0f), 0,
            NativeTheme.dp(this.context, 112.0f) + navBar());
        scroll.addView(stack, new FrameLayout.LayoutParams(-1, -2));
        this.bodyHost.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        scroll.post(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                if (MessagesView.this.sessionScroll != null) {
                    MessagesView.this.sessionScroll.scrollTo(0, oldScroll);
                }
            }
        });
        if (this.sessions.isEmpty()) {
            stack.addView(emptyView("还没有私信会话"), new LinearLayout.LayoutParams(-1, NativeTheme.dp(this.context, 260.0f)));
            return;
        }
        for (DmSession session : this.sessions) {
            stack.addView(sessionRow(session), new LinearLayout.LayoutParams(-1, -2));
            stack.addView(separator(NativeTheme.dp(this.context, 72.0f)), new LinearLayout.LayoutParams(-1, Math.max(1, NativeTheme.dp(this.context, 0.5f))));
        }
    }

    private View sessionRow(final DmSession session) {
        LinearLayout row = new LinearLayout(this.context);
        row.setOrientation(0);
        row.setGravity(16);
        row.setPadding(NativeTheme.dp(this.context, 16.0f), NativeTheme.dp(this.context, 12.0f), NativeTheme.dp(this.context, 16.0f), NativeTheme.dp(this.context, 12.0f));
        row.setOnClickListener(new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                Haptics.tap(view);
                MessagesView.this.openThread(session);
            }
        });
        row.addView(avatar(session.face, session.name, 44), new LinearLayout.LayoutParams(NativeTheme.dp(this.context, 44.0f), NativeTheme.dp(this.context, 44.0f)));

        LinearLayout body = new LinearLayout(this.context);
        body.setOrientation(1);
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
        bodyParams.leftMargin = NativeTheme.dp(this.context, 12.0f);
        row.addView(body, bodyParams);

        LinearLayout top = new LinearLayout(this.context);
        top.setOrientation(0);
        top.setGravity(16);
        body.addView(top, new LinearLayout.LayoutParams(-1, -2));
        TextView name = new TextView(this.context);
        name.setText(displayName(session));
        name.setTextColor(NativeTheme.foreground(this.context));
        name.setTextSize(2, 14.0f);
        name.setTypeface(NativeTheme.titleTypeface());
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(name, new LinearLayout.LayoutParams(0, -2, 1.0f));
        if (session.atTime > 0) {
            TextView time = new TextView(this.context);
            time.setText(relativeTime(session.atTime));
            time.setTextColor(NativeTheme.tertiary(this.context));
            time.setTextSize(2, 10.0f);
            time.setTypeface(NativeTheme.numberTypeface());
            time.setSingleLine(true);
            LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(-2, -2);
            timeParams.leftMargin = NativeTheme.dp(this.context, 8.0f);
            top.addView(time, timeParams);
        }

        LinearLayout bottom = new LinearLayout(this.context);
        bottom.setOrientation(0);
        bottom.setGravity(16);
        LinearLayout.LayoutParams bottomParams = new LinearLayout.LayoutParams(-1, -2);
        bottomParams.topMargin = NativeTheme.dp(this.context, 4.0f);
        body.addView(bottom, bottomParams);
        TextView preview = new TextView(this.context);
        preview.setText(session.preview == null || session.preview.isEmpty() ? "暂无消息" : session.preview);
        preview.setTextColor(NativeTheme.secondary(this.context));
        preview.setTextSize(2, 12.0f);
        preview.setTypeface(NativeTheme.bodyTypeface());
        preview.setSingleLine(true);
        preview.setEllipsize(TextUtils.TruncateAt.END);
        bottom.addView(preview, new LinearLayout.LayoutParams(0, -2, 1.0f));
        if (session.unread > 0) {
            TextView badge = new TextView(this.context);
            badge.setText(session.unread > 99 ? "99+" : String.valueOf(session.unread));
            badge.setTextColor(-1);
            badge.setTextSize(2, 10.0f);
            badge.setTypeface(NativeTheme.numberTypeface());
            badge.setGravity(17);
            badge.setMinWidth(NativeTheme.dp(this.context, 18.0f));
            badge.setPadding(NativeTheme.dp(this.context, 5.0f), 0, NativeTheme.dp(this.context, 5.0f), 0);
            badge.setBackground(NativeTheme.rounded(NativeTheme.TAB_PINK, NativeTheme.dp(this.context, 9.0f)));
            LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(-2, NativeTheme.dp(this.context, 18.0f));
            badgeParams.leftMargin = NativeTheme.dp(this.context, 8.0f);
            bottom.addView(badge, badgeParams);
        }
        return row;
    }

    void openConversation(long talkerId, String name, String face) {
        if (talkerId <= 0) {
            return;
        }
        DmSession session = null;
        for (DmSession row : this.sessions) {
            if (row.talkerId == talkerId) {
                session = row;
                break;
            }
        }
        if (session == null) {
            session = new DmSession();
            session.talkerId = talkerId;
            session.name = name == null ? "" : name;
            session.face = face == null ? "" : face;
            session.preview = "";
        } else {
            if (name != null && !name.isEmpty()) {
                session.name = name;
            }
            if (face != null && !face.isEmpty()) {
                session.face = face;
            }
        }
        this.tab = TAB_DM;
        updateTabs();
        openThread(session);
    }

    private void openThread(DmSession session) {
        if (session == null || session.talkerId <= 0) {
            return;
        }
        final long talker = session.talkerId;
        this.thread = session;
        this.tab = TAB_DM;
        updateTabs();
        updateDockVisibility();
        this.sending = false;
        this.threadMessages.clear();
        this.threadEmotes.clear();
        this.threadHasMore = false;
        this.minSeqno = 0L;
        this.threadLoading = true;
        final int token = ++this.threadRequest;
        buildChatUi();
        renderThread(true);
        animateBodyIn(16f);
        this.pool.execute(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                final JSONObject value = MessagesView.this.extras.dmMessages(talker, 0L);
                MessagesView.this.main.post(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        if (MessagesView.this.destroyed || token != MessagesView.this.threadRequest) {
                            return;
                        }
                        MessagesView.this.threadLoading = false;
                        if (value == null || !value.optBoolean("ok", false)) {
                            if (value != null && value.optBoolean("needLogin", false)) {
                                MessagesView.this.renderLogin();
                                return;
                            }
                            MessagesView.this.renderThread(false);
                            if (MessagesView.this.threadStack != null) {
                                MessagesView.this.threadStack.addView(chatError(value == null ? "私信加载失败" : value.optString("error", "私信加载失败")));
                            }
                            return;
                        }
                        MessagesView.this.mergeThreadEmotes(value);
                        List<DmMessage> rows = MessagesView.this.parseMessages(value);
                        MessagesView.this.threadMessages.addAll(rows);
                        MessagesView.this.threadHasMore = value.optBoolean("hasMore", false);
                        MessagesView.this.minSeqno = value.optLong("minSeqno", 0L);
                        long latest = 0L;
                        for (DmMessage message : rows) latest = Math.max(latest, message.timestamp);
                        MessagesView.this.markRead(MessagesView.this.thread, latest);
                        if (MessagesView.this.thread != null) {
                            MessagesView.this.thread.unread = 0;
                        }
                        MessagesView.this.updateTabs();
                        MessagesView.this.renderThread(true);
                    }
                });
            }
        });
    }

    private void buildChatUi() {
        stopLoading();
        this.bodyHost.removeAllViews();
        LinearLayout chat = new LinearLayout(this.context);
        chat.setOrientation(1);
        this.bodyHost.addView(chat, new FrameLayout.LayoutParams(-1, -1));

        this.threadScroll = new ScrollView(this.context);
        this.threadScroll.setClipToPadding(false);
        this.threadScroll.setFillViewport(true);
        this.threadStack = new LinearLayout(this.context);
        this.threadStack.setOrientation(1);
        this.threadStack.setPadding(NativeTheme.dp(this.context, 14.0f), TopBlur.insetTop(this) + NativeTheme.dp(this.context, 16.0f), NativeTheme.dp(this.context, 14.0f), NativeTheme.dp(this.context, 14.0f));
        this.threadScroll.addView(this.threadStack, new FrameLayout.LayoutParams(-1, -2));
        chat.addView(this.threadScroll, new LinearLayout.LayoutParams(-1, 0, 1.0f));

        View composeLine = separator(0);
        chat.addView(composeLine, new LinearLayout.LayoutParams(-1, Math.max(1, NativeTheme.dp(this.context, 0.5f))));
        LinearLayout composerRow = new LinearLayout(this.context);
        composerRow.setOrientation(0);
        composerRow.setGravity(16);
        int side = NativeTheme.dp(this.context, 12.0f);
        composerRow.setPadding(side, NativeTheme.dp(this.context, 8.0f), side, NativeTheme.dp(this.context, 110.0f) + navBar());
        chat.addView(composerRow, new LinearLayout.LayoutParams(-1, -2));

        this.composer = new EditText(this.context);
        this.composer.setHint("输入私信…");
        this.composer.setHintTextColor(NativeTheme.tertiary(this.context));
        this.composer.setTextColor(NativeTheme.foreground(this.context));
        this.composer.setTextSize(2, 14.0f);
        this.composer.setTypeface(NativeTheme.bodyTypeface());
        this.composer.setSingleLine(true);
        this.composer.setPadding(NativeTheme.dp(this.context, 12.0f), NativeTheme.dp(this.context, 8.0f), NativeTheme.dp(this.context, 12.0f), NativeTheme.dp(this.context, 8.0f));
        this.composer.setBackground(NativeTheme.rounded(NativeTheme.isDark(this.context) ? 0x18FFFFFF : 0x0F000000, NativeTheme.dp(this.context, 18.0f)));
        composerRow.addView(this.composer, new LinearLayout.LayoutParams(0, -2, 1.0f));

        this.sendButton = new TextView(this.context);
        this.sendButton.setText("发送");
        this.sendButton.setTextColor(-1);
        this.sendButton.setTextSize(2, 13.0f);
        this.sendButton.setTypeface(NativeTheme.titleTypeface());
        this.sendButton.setGravity(17);
        this.sendButton.setPadding(NativeTheme.dp(this.context, 16.0f), NativeTheme.dp(this.context, 8.0f), NativeTheme.dp(this.context, 16.0f), NativeTheme.dp(this.context, 8.0f));
        this.sendButton.setBackground(NativeTheme.rounded(NativeTheme.TAB_PINK, NativeTheme.dp(this.context, 18.0f)));
        this.sendButton.setOnClickListener(new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MessagesView.this.sendMessage();
            }
        });
        LinearLayout.LayoutParams sendParams = new LinearLayout.LayoutParams(-2, -2);
        sendParams.leftMargin = NativeTheme.dp(this.context, 8.0f);
        composerRow.addView(this.sendButton, sendParams);
    }

    private void renderThread(boolean toBottom) {
        if (this.threadStack == null) {
            return;
        }
        int oldHeight = this.threadStack.getHeight();
        int oldScroll = this.threadScroll == null ? 0 : this.threadScroll.getScrollY();
        this.threadStack.removeAllViews();
        if (this.threadLoading && this.threadMessages.isEmpty()) {
            this.threadStack.addView(chatLoading("正在加载会话"));
        } else if (!this.threadHasMore && this.threadMessages.isEmpty()) {
            this.threadStack.addView(chatLoading("这个会话还没有消息"));
        }
        if (this.threadHasMore) {
            TextView earlier = new TextView(this.context);
            earlier.setText("加载更早的消息");
            earlier.setTextColor(NativeTheme.TAB_PINK);
            earlier.setTextSize(2, 11.0f);
            earlier.setTypeface(NativeTheme.bodyTypeface());
            earlier.setGravity(17);
            earlier.setPadding(0, NativeTheme.dp(this.context, 8.0f), 0, NativeTheme.dp(this.context, 12.0f));
            earlier.setOnClickListener(new View.OnClickListener() {
                @Override // android.view.View.OnClickListener
                public void onClick(View view) {
                    Haptics.tap(view);
                    MessagesView.this.loadEarlier();
                }
            });
            this.threadStack.addView(earlier, new LinearLayout.LayoutParams(-1, -2));
        }
        long previousDay = 0L;
        for (int i = 0; i < this.threadMessages.size(); i += 1) {
            DmMessage message = this.threadMessages.get(i);
            DmMessage previous = i > 0 ? this.threadMessages.get(i - 1) : null;
            DmMessage next = i + 1 < this.threadMessages.size() ? this.threadMessages.get(i + 1) : null;
            String day = dayKey(message.timestamp);
            if (message.timestamp > 0 && !day.equals(String.valueOf(previousDay))) {
                if (previousDay == 0L || !day.equals(dayKey(previousDay))) {
                    this.threadStack.addView(dayLabel(message.timestamp));
                }
                previousDay = message.timestamp;
            }
            addMessageRow(message, previous, next);
        }
        if (this.threadScroll != null) {
            final boolean bottom = toBottom;
            final int addHeight = oldHeight;
            final int scroll = oldScroll;
            this.threadScroll.post(new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                    if (MessagesView.this.threadScroll == null) {
                        return;
                    }
                    if (bottom) {
                        MessagesView.this.threadScroll.fullScroll(View.FOCUS_DOWN);
                    } else {
                        int delta = MessagesView.this.threadStack.getHeight() - addHeight;
                        MessagesView.this.threadScroll.scrollTo(0, Math.max(0, scroll + delta));
                    }
                }
            });
        }
    }

    private void addMessageRow(DmMessage message, DmMessage previous, DmMessage next) {
        boolean recalled = message.msgStatus == 1 || message.msgStatus == 2;
        boolean expired = message.msgStatus == 50;
        boolean system = message.msgType == 18;
        if (recalled || expired || system) {
            String text;
            if (recalled) {
                text = "消息已撤回";
            } else if (expired) {
                text = "[图片已失效]";
            } else {
                text = readableText(message.text);
            }
            if (!text.isEmpty()) {
                TextView row = new TextView(this.context);
                row.setText(text);
                row.setTextColor(NativeTheme.tertiary(this.context));
                row.setTextSize(2, 10.0f);
                row.setTypeface(NativeTheme.bodyTypeface());
                row.setGravity(17);
                row.setPadding(0, NativeTheme.dp(this.context, 8.0f), 0, NativeTheme.dp(this.context, 8.0f));
                this.threadStack.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            return;
        }
        boolean mine = message.senderUid == this.accountMid;
        boolean first = previous == null || previous.senderUid != message.senderUid
            || message.timestamp - previous.timestamp > 300
            || previous.msgType == 18;
        boolean last = next == null || next.senderUid != message.senderUid
            || next.timestamp - message.timestamp > 300
            || next.msgType == 18;

        LinearLayout outer = new LinearLayout(this.context);
        outer.setOrientation(0);
        outer.setGravity(mine ? Gravity.END : Gravity.START);
        LinearLayout.LayoutParams outerParams = new LinearLayout.LayoutParams(-1, -2);
        outerParams.topMargin = NativeTheme.dp(this.context, first ? 10.0f : 3.0f);
        this.threadStack.addView(outer, outerParams);

        LinearLayout bubbleColumn = new LinearLayout(this.context);
        bubbleColumn.setOrientation(1);
        LinearLayout.LayoutParams columnParams = new LinearLayout.LayoutParams(-2, -2);
        columnParams.weight = 0.0f;
        outer.addView(bubbleColumn, columnParams);
        bubbleColumn.setGravity(mine ? Gravity.END : Gravity.START);

        if (!mine && first && this.thread != null) {
            TextView who = new TextView(this.context);
            who.setText(displayName(this.thread));
            who.setTextColor(NativeTheme.tertiary(this.context));
            who.setTextSize(2, 9.5f);
            who.setTypeface(NativeTheme.bodyTypeface());
            LinearLayout.LayoutParams whoParams = new LinearLayout.LayoutParams(-2, -2);
            whoParams.leftMargin = NativeTheme.dp(this.context, 4.0f);
            whoParams.bottomMargin = NativeTheme.dp(this.context, 3.0f);
            bubbleColumn.addView(who, whoParams);
        }

        int maxWidth = Math.round(getResources().getDisplayMetrics().widthPixels * 0.76f);
        LinearLayout bubble = new LinearLayout(this.context);
        bubble.setOrientation(1);
        bubble.setPadding(NativeTheme.dp(this.context, 11.0f), NativeTheme.dp(this.context, 7.0f), NativeTheme.dp(this.context, 11.0f), NativeTheme.dp(this.context, 7.0f));
        bubble.setBackground(NativeTheme.rounded(mine
            ? NativeTheme.TAB_PINK
            : (NativeTheme.isDark(this.context) ? 0xFF242428 : 0xFFF1F2F4), NativeTheme.dp(this.context, 14.0f)));
        LinearLayout.LayoutParams bubbleParams = new LinearLayout.LayoutParams(-2, -2);
        bubbleParams.leftMargin = mine ? 0 : NativeTheme.dp(this.context, 2.0f);
        bubbleParams.rightMargin = mine ? NativeTheme.dp(this.context, 2.0f) : 0;
        bubbleColumn.addView(bubble, bubbleParams);

        if (message.image != null && !message.image.isEmpty()) {
            final boolean sticker = message.msgType == 6;
            FrameLayout thumb = new FrameLayout(this.context);
            if (!sticker) {
                thumb.setBackground(NativeTheme.rounded(NativeTheme.mediaPlaceholder(this.context), NativeTheme.dp(this.context, 10.0f)));
                thumb.setClipToOutline(true);
            }
            final ImageView image = new ImageView(this.context);
            image.setScaleType(sticker ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
            thumb.addView(image, new FrameLayout.LayoutParams(-1, -1));
            if (sticker) {
                Glide.with(this).load(message.image).fitCenter().into(image);
            } else {
                Glide.with(this).load(message.image).centerCrop().into(image);
            }
            final List<String> images = threadImages();
            final int index = imageIndex(message);
            thumb.setOnClickListener(new View.OnClickListener() {
                @Override // android.view.View.OnClickListener
                public void onClick(View view) {
                    Haptics.tap(view);
                    CommentsPanelView.CommentImageViewer.show(MessagesView.this.context, images, Math.max(0, index));
                }
            });
            int imageSize = Math.min(maxWidth, NativeTheme.dp(this.context, 210.0f));
            bubble.addView(thumb, new LinearLayout.LayoutParams(imageSize, imageSize));
        } else {
            TextView text = new TextView(this.context);
            text.setText(CommentText.build(this.context, readableText(message.text), this.threadEmotes, 20, text));
            text.setTextColor(mine ? -1 : NativeTheme.foreground(this.context));
            text.setTextSize(2, 14.0f);
            text.setTypeface(NativeTheme.bodyTypeface());
            NativeTheme.applyIosLineHeight(text, 19.0f);
            text.setMaxWidth(maxWidth);
            bubble.addView(text, new LinearLayout.LayoutParams(-2, -2));
        }
        if (last && message.timestamp > 0) {
            TextView time = new TextView(this.context);
            time.setText(clock(message.timestamp));
            time.setTextColor(NativeTheme.tertiary(this.context));
            time.setTextSize(2, 9.0f);
            time.setTypeface(NativeTheme.numberTypeface());
            LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(-2, -2);
            timeParams.topMargin = NativeTheme.dp(this.context, 3.0f);
            timeParams.leftMargin = mine ? 0 : NativeTheme.dp(this.context, 4.0f);
            timeParams.rightMargin = mine ? NativeTheme.dp(this.context, 4.0f) : 0;
            bubbleColumn.addView(time, timeParams);
        }
    }

    private void loadEarlier() {
        if (this.thread == null || this.threadLoading || this.minSeqno <= 0) {
            return;
        }
        final long talker = this.thread.talkerId;
        final long before = this.minSeqno;
        this.threadLoading = true;
        this.pool.execute(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                final JSONObject value = MessagesView.this.extras.dmMessages(talker, before);
                MessagesView.this.main.post(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        MessagesView.this.threadLoading = false;
                        if (MessagesView.this.destroyed || MessagesView.this.thread == null || MessagesView.this.thread.talkerId != talker) {
                            return;
                        }
                        if (value == null || !value.optBoolean("ok", false)) {
                            MessagesView.this.renderThread(false);
                            return;
                        }
                        MessagesView.this.mergeThreadEmotes(value);
                        List<DmMessage> rows = MessagesView.this.parseMessages(value);
                        MessagesView.this.threadMessages.addAll(0, rows);
                        MessagesView.this.threadHasMore = value.optBoolean("hasMore", false);
                        MessagesView.this.minSeqno = value.optLong("minSeqno", 0L);
                        MessagesView.this.renderThread(false);
                    }
                });
            }
        });
    }

    private void mergeThreadEmotes(JSONObject value) {
        JSONObject emotes = value == null ? null : value.optJSONObject("emotes");
        if (emotes == null) return;
        Iterator<String> keys = emotes.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            String url = emotes.optString(key, "");
            if (!key.isEmpty() && !url.isEmpty()) {
                this.threadEmotes.put(key, url);
            }
        }
    }

    private List<DmMessage> parseMessages(JSONObject value) {
        List<DmMessage> rows = new ArrayList<>();
        JSONArray items = value.optJSONArray("items");
        if (items != null) {
            for (int i = 0; i < items.length(); i += 1) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) continue;
                DmMessage message = new DmMessage();
                message.senderUid = item.optLong("senderUid", 0L);
                message.timestamp = item.optLong("timestamp", 0L);
                message.seqno = item.optLong("seqno", 0L);
                message.msgType = item.optInt("msgType", 1);
                message.msgStatus = item.optInt("msgStatus", 0);
                message.text = item.optString("text", "");
                message.image = item.optString("image", "");
                rows.add(message);
            }
        }
        return rows;
    }

    private void sendMessage() {
        if (this.thread == null || this.sending || this.composer == null) {
            return;
        }
        final String text = this.composer.getText().toString().trim();
        if (text.isEmpty()) {
            return;
        }
        final DmSession session = this.thread;
        final long tempSeqno = -System.currentTimeMillis();
        DmMessage temp = new DmMessage();
        temp.senderUid = this.accountMid;
        temp.timestamp = System.currentTimeMillis() / 1000L;
        temp.seqno = tempSeqno;
        temp.msgType = 1;
        temp.msgStatus = 0;
        temp.text = text;
        this.threadMessages.add(temp);
        this.composer.setText("");
        hideKeyboard();
        this.sending = true;
        updateSendState();
        renderThread(true);
        this.pool.execute(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                final JSONObject value = MessagesView.this.extras.dmSend(session.talkerId, text);
                MessagesView.this.main.post(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        if (MessagesView.this.destroyed) {
                            return;
                        }
                        if (MessagesView.this.thread != session) {
                            return;
                        }
                        MessagesView.this.sending = false;
                        MessagesView.this.updateSendState();
                        if (value == null || !value.optBoolean("ok", false)) {
                            for (int i = MessagesView.this.threadMessages.size() - 1; i >= 0; i -= 1) {
                                if (MessagesView.this.threadMessages.get(i).seqno == tempSeqno) {
                                    MessagesView.this.threadMessages.remove(i);
                                    break;
                                }
                            }
                            if (MessagesView.this.composer != null) {
                                MessagesView.this.composer.setText(text);
                            }
                            MessagesView.this.renderThread(true);
                            if (MessagesView.this.threadStack != null) {
                                MessagesView.this.threadStack.addView(chatError(value == null ? "发送失败" : value.optString("error", "发送失败")));
                            }
                            return;
                        }
                        MessagesView.this.markRead(session, temp.timestamp);
                        session.preview = text;
                        session.atTime = temp.timestamp;
                        session.unread = 0;
                        boolean exists = false;
                        for (DmSession row : MessagesView.this.sessions) {
                            if (row.talkerId == session.talkerId) {
                                exists = true;
                                break;
                            }
                        }
                        if (!exists) {
                            MessagesView.this.sessions.add(0, session);
                        }
                        MessagesView.this.updateTabs();
                    }
                });
            }
        });
    }

    private void markRead(DmSession session, long timestamp) {
        if (session == null || session.talkerId <= 0) {
            return;
        }
        long value = Math.max(timestamp, session.atTime);
        long existing = readStamp(session.talkerId);
        value = Math.max(value, existing);
        if (value > 0) {
            this.prefs.edit().putLong(readKey(session.talkerId), value).apply();
        }
        session.unread = 0;
    }

    private long readStamp(long talker) {
        if (this.accountMid <= 0) return 0L;
        return this.prefs.getLong(readKey(talker), 0L);
    }

    private String readKey(long talker) {
        return "dm_read_" + this.accountMid + "_" + talker;
    }

    private void closeThread(boolean rerender) {
        this.thread = null;
        this.threadRequest += 1;
        this.sending = false;
        this.threadMessages.clear();
        this.threadHasMore = false;
        this.minSeqno = 0L;
        this.threadLoading = false;
        this.threadScroll = null;
        this.threadStack = null;
        this.composer = null;
        this.sendButton = null;
        updateDockVisibility();
        if (rerender) {
            renderSessionList();
            animateBodyIn(-14f);
        }
    }

    private void renderNotices() {
        stopLoading();
        int oldScroll = this.noticeScroll == null ? 0 : this.noticeScroll.getScrollY();
        this.bodyHost.removeAllViews();
        updateDockVisibility();
        ScrollView scroll = new ScrollView(this.context);
        scroll.setClipToPadding(false);
        this.noticeScroll = scroll;
        LinearLayout stack = new LinearLayout(this.context);
        stack.setOrientation(1);
        stack.setPadding(0, NativeTheme.dp(this.context, 8.0f), 0,
            NativeTheme.dp(this.context, 112.0f) + navBar());
        scroll.addView(stack, new FrameLayout.LayoutParams(-1, -2));
        this.bodyHost.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        scroll.post(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                if (MessagesView.this.noticeScroll != null) {
                    MessagesView.this.noticeScroll.scrollTo(0, oldScroll);
                }
            }
        });


        if (this.notices.isEmpty()) {
            stack.addView(emptyView(this.noticesLoaded ? "还没有通知" : "正在加载通知"), new LinearLayout.LayoutParams(-1, NativeTheme.dp(this.context, 260.0f)));
            return;
        }
        String lastDay = "";
        for (NoticeItem item : this.notices) {
            String day = dayKey(item.time);
            if (!day.equals(lastDay)) {
                TextView dayView = new TextView(this.context);
                dayView.setText(dayLabelText(item.time));
                dayView.setTextColor(NativeTheme.secondary(this.context));
                dayView.setTextSize(2, 12.0f);
                dayView.setTypeface(NativeTheme.titleTypeface());
                dayView.setPadding(NativeTheme.dp(this.context, 16.0f), NativeTheme.dp(this.context, 14.0f), NativeTheme.dp(this.context, 16.0f), NativeTheme.dp(this.context, 6.0f));
                stack.addView(dayView, new LinearLayout.LayoutParams(-1, -2));
                lastDay = day;
            }
            stack.addView(noticeRow(item), new LinearLayout.LayoutParams(-1, -2));
            stack.addView(separator(NativeTheme.dp(this.context, 68.0f)), new LinearLayout.LayoutParams(-1, Math.max(1, NativeTheme.dp(this.context, 0.5f))));
        }
        boolean hasMore = false;
        for (int i = 0; i < 3; i += 1) {
            if (!this.noticeEnded[i]) {
                hasMore = true;
                break;
            }
        }
        TextView footer = new TextView(this.context);
        footer.setGravity(17);
        footer.setPadding(0, NativeTheme.dp(this.context, 18.0f), 0, NativeTheme.dp(this.context, 12.0f));
        footer.setTextSize(2, 11.0f);
        footer.setTypeface(NativeTheme.bodyTypeface());
        if (hasMore) {
            footer.setText(this.noticesLoading ? "加载中…" : "加载更多通知");
            footer.setTextColor(NativeTheme.TAB_PINK);
            footer.setOnClickListener(new View.OnClickListener() {
                @Override // android.view.View.OnClickListener
                public void onClick(View view) {
                    Haptics.tap(view);
                    MessagesView.this.loadNotices(false);
                }
            });
        } else {
            footer.setText("没有更多通知");
            footer.setTextColor(NativeTheme.tertiary(this.context));
        }
        stack.addView(footer, new LinearLayout.LayoutParams(-1, -2));
    }

    private View noticeRow(final NoticeItem item) {
        LinearLayout row = new LinearLayout(this.context);
        row.setOrientation(0);
        row.setPadding(NativeTheme.dp(this.context, 16.0f), NativeTheme.dp(this.context, 11.0f), NativeTheme.dp(this.context, 16.0f), NativeTheme.dp(this.context, 11.0f));
        row.addView(avatar(item.avatar, item.nickname, 40), new LinearLayout.LayoutParams(NativeTheme.dp(this.context, 40.0f), NativeTheme.dp(this.context, 40.0f)));
        LinearLayout body = new LinearLayout(this.context);
        body.setOrientation(1);
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
        bodyParams.leftMargin = NativeTheme.dp(this.context, 12.0f);
        row.addView(body, bodyParams);

        LinearLayout top = new LinearLayout(this.context);
        top.setOrientation(0);
        top.setGravity(16);
        body.addView(top, new LinearLayout.LayoutParams(-1, -2));
        TextView name = new TextView(this.context);
        name.setText(item.nickname == null || item.nickname.isEmpty() ? "Bilibili" : item.nickname);
        name.setTextColor(NativeTheme.foreground(this.context));
        name.setTextSize(2, 13.0f);
        name.setTypeface(NativeTheme.titleTypeface());
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(name, new LinearLayout.LayoutParams(0, -2, 1.0f));
        int kindIndex = "at".equals(item.kind) ? 1 : ("like".equals(item.kind) ? 2 : 0);
        TextView kind = new TextView(this.context);
        kind.setText(NOTICE_LABELS[kindIndex]);
        kind.setTextColor(NOTICE_COLORS[kindIndex]);
        kind.setTextSize(2, 10.0f);
        kind.setTypeface(NativeTheme.titleTypeface());
        kind.setPadding(NativeTheme.dp(this.context, 6.0f), NativeTheme.dp(this.context, 1.0f), NativeTheme.dp(this.context, 6.0f), NativeTheme.dp(this.context, 1.0f));
        kind.setBackground(NativeTheme.rounded(NativeTheme.isDark(this.context) ? 0x18FFFFFF : 0x0B000000, NativeTheme.dp(this.context, 8.0f)));
        LinearLayout.LayoutParams kindParams = new LinearLayout.LayoutParams(-2, -2);
        kindParams.leftMargin = NativeTheme.dp(this.context, 6.0f);
        top.addView(kind, kindParams);
        TextView time = new TextView(this.context);
        time.setText(item.time > 0 ? clock(item.time) : "");
        time.setTextColor(NativeTheme.tertiary(this.context));
        time.setTextSize(2, 9.5f);
        time.setTypeface(NativeTheme.numberTypeface());
        LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(-2, -2);
        timeParams.leftMargin = NativeTheme.dp(this.context, 8.0f);
        top.addView(time, timeParams);

        if (item.title != null && !item.title.isEmpty()) {
            TextView title = new TextView(this.context);
            title.setText(item.title);
            title.setTextColor(NativeTheme.foreground(this.context));
            title.setTextSize(2, 13.0f);
            title.setTypeface(NativeTheme.bodyTypeface());
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, -2);
            titleParams.topMargin = NativeTheme.dp(this.context, 4.0f);
            body.addView(title, titleParams);
        }
        if (item.detail != null && !item.detail.isEmpty() && !item.detail.equals(item.title)) {
            TextView detail = new TextView(this.context);
            detail.setText(item.detail);
            detail.setTextColor(NativeTheme.secondary(this.context));
            detail.setTextSize(2, 12.0f);
            detail.setTypeface(NativeTheme.bodyTypeface());
            detail.setMaxLines(2);
            detail.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(-1, -2);
            detailParams.topMargin = NativeTheme.dp(this.context, 3.0f);
            body.addView(detail, detailParams);
        }
        if (item.count > 1 && "like".equals(item.kind)) {
            TextView count = new TextView(this.context);
            count.setText("共 " + item.count + " 人赞过");
            count.setTextColor(NativeTheme.tertiary(this.context));
            count.setTextSize(2, 10.0f);
            count.setTypeface(NativeTheme.bodyTypeface());
            LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(-1, -2);
            countParams.topMargin = NativeTheme.dp(this.context, 4.0f);
            body.addView(count, countParams);
        }
        return row;
    }

    private void loadNotices(final boolean reset) {
        if (this.noticesLoading || this.destroyed) {
            return;
        }
        if (!reset && noticesAllEnded()) {
            return;
        }
        this.noticesLoading = true;
        if (reset) {
            this.notices.clear();
            for (int i = 0; i < 3; i += 1) {
                this.noticeCursorId[i] = 0L;
                this.noticeCursorTime[i] = 0L;
                this.noticeEnded[i] = false;
                this.noticeCounts[i] = 0;
            }
            this.noticesLoaded = false;
            showLoading("正在加载通知");
        } else {
            renderNotices();
        }
        final JSONObject[] values = new JSONObject[3];
        int pending = 0;
        for (int i = 0; i < 3; i += 1) {
            if (this.noticeEnded[i]) continue;
            pending += 1;
        }
        if (pending == 0) {
            this.noticesLoading = false;
            this.noticesLoaded = true;
            renderNotices();
            return;
        }
        final CountDownLatch latch = new CountDownLatch(pending);
        for (int i = 0; i < 3; i += 1) {
            if (this.noticeEnded[i]) continue;
            final int index = i;
            final String kind = NOTICE_KINDS[i];
            final long cursorId = this.noticeCursorId[i];
            final long cursorTime = this.noticeCursorTime[i];
            this.noticePool.execute(new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                    try {
                        values[index] = MessagesView.this.extras.msgFeed(kind, cursorId, cursorTime);
                    } finally {
                        latch.countDown();
                    }
                }
            });
        }
        this.pool.execute(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                try {
                    latch.await(8, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                MessagesView.this.main.post(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        MessagesView.this.noticesLoading = false;
                        if (MessagesView.this.destroyed) {
                            return;
                        }
                        boolean any = false;
                        for (int i = 0; i < 3; i += 1) {
                            JSONObject page = values[i];
                            if (page == null || !page.optBoolean("ok", false)) continue;
                            any = true;
                            MessagesView.this.noticeCursorId[i] = page.optLong("cursorId", 0L);
                            MessagesView.this.noticeCursorTime[i] = page.optLong("cursorTime", 0L);
                            MessagesView.this.noticeEnded[i] = page.optBoolean("end", true);
                            for (NoticeItem item : MessagesView.this.parseNotices(page, NOTICE_KINDS[i])) {
                                boolean exists = false;
                                for (NoticeItem existing : MessagesView.this.notices) {
                                    if (existing.id == item.id && existing.kind.equals(item.kind)) {
                                        exists = true;
                                        break;
                                    }
                                }
                                if (exists) continue;
                                MessagesView.this.notices.add(item);
                                MessagesView.this.noticeCounts["reply".equals(item.kind) ? 0 : ("at".equals(item.kind) ? 1 : 2)] += 1;
                            }
                        }
                        if (!any && MessagesView.this.notices.isEmpty()) {
                            boolean needLogin = false;
                            for (int i = 0; i < 3; i += 1) {
                                if (values[i] != null && values[i].optBoolean("needLogin", false)) {
                                    needLogin = true;
                                    break;
                                }
                            }
                            if (needLogin) {
                                MessagesView.this.renderLogin();
                            } else {
                                MessagesView.this.showError("通知加载失败");
                            }
                            return;
                        }
                        MessagesView.this.noticesLoaded = true;
                        Collections.sort(MessagesView.this.notices, new Comparator<NoticeItem>() {
                            @Override // java.util.Comparator
                            public int compare(NoticeItem a, NoticeItem b) {
                                return Long.compare(b.time, a.time);
                            }
                        });
                        MessagesView.this.renderNotices();
                    }
                });
            }
        });
    }

    private List<NoticeItem> parseNotices(JSONObject page, String kind) {
        List<NoticeItem> rows = new ArrayList<>();
        JSONArray items = page.optJSONArray("items");
        if (items != null) {
            for (int i = 0; i < items.length(); i += 1) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) continue;
                NoticeItem row = new NoticeItem();
                row.id = item.optLong("id", 0L);
                row.kind = kind;
                row.nickname = item.optString("nickname", "");
                row.avatar = item.optString("avatar", "");
                row.title = item.optString("title", "");
                row.detail = item.optString("detail", "");
                row.time = item.optLong("time", 0L);
                row.count = item.optLong("count", 0L);
                rows.add(row);
            }
        }
        return rows;
    }

    private boolean noticesAllEnded() {
        return this.noticeEnded[0] && this.noticeEnded[1] && this.noticeEnded[2];
    }

    private void refreshActive() {
        if (!this.cookies.loggedIn()) {
            renderLogin();
            return;
        }
        loadUnread();
        if (this.tab == TAB_DM) {
            if (this.thread != null) {
                openThread(this.thread);
            } else {
                loadSessions(false);
            }
        } else {
            loadNotices(true);
        }
    }

    private void updateTabs() {
        long dmUnread = 0L;
        for (DmSession session : this.sessions) dmUnread += Math.max(0L, session.unread);
        if (this.sessions.isEmpty()) dmUnread = Math.max(dmUnread, this.serverChatUnread);
        long noticeUnread = this.unreadReply + this.unreadAt + this.unreadLike;
        if (this.dmTab == null || this.noticeTab == null) {
            return;
        }
        String dmText = "私信" + countSuffix(dmUnread);
        String noticeText = "通知" + countSuffix(noticeUnread);
        if (!dmText.contentEquals(this.dmTab.getText())) this.dmTab.setText(dmText);
        if (!noticeText.contentEquals(this.noticeTab.getText())) this.noticeTab.setText(noticeText);
        if (this.shownTab == -1) {
            this.shownTab = this.tab;
            styleDockTabs(false);
            if (this.tabWrap != null && this.tabWrap.getWidth() > 0) positionTabIndicator(false);
            return;
        }
        if (this.shownTab != this.tab) {
            this.shownTab = this.tab;
            styleDockTabs(true);
            positionTabIndicator(true);
        }
    }

    private String countSuffix(long value) {
        if (value <= 0) return "";
        return " " + (value > 99 ? "99+" : String.valueOf(value));
    }

    private void animateBodyIn(float dpShift) {
        this.bodyHost.animate().cancel();
        this.bodyHost.setTranslationX(NativeTheme.dp(this.context, dpShift));
        this.bodyHost.setAlpha(0f);
        this.bodyHost.animate().alpha(1f).translationX(0f).setDuration(220L)
            .setInterpolator(DrawerMotion.easeOut()).start();
    }

    private void selectTab(final int next) {
        if (next == this.tab) {
            refreshActive();
            return;
        }
        if (this.thread != null) {
            closeThread(false);
        }
        final boolean forward = next > this.tab;
        this.tab = next;
        updateTabs();
        final int target = next;
        final float shift = NativeTheme.dp(this.context, 14.0f) * (forward ? 1f : -1f);
        this.bodyHost.animate().cancel();
        this.bodyHost.animate().alpha(0f).translationX(-shift).setDuration(110L)
            .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f))
            .withEndAction(new Runnable() {
                @Override
                public void run() {
                    if (destroyed || tab != target) return;
                    bodyHost.setTranslationX(shift);
                    if (target == TAB_DM) {
                        if (sessions.isEmpty()) {
                            loadSessions(false);
                        } else {
                            renderSessionList();
                        }
                    } else if (noticesLoaded) {
                        renderNotices();
                    } else {
                        loadNotices(true);
                    }
                    bodyHost.animate().alpha(1f).translationX(0f).setDuration(200L)
                        .setInterpolator(DrawerMotion.easeOut()).start();
                }
            }).start();
    }

    private void renderLogin() {
        stopLoading();
        updateDockVisibility();
        this.bodyHost.removeAllViews();
        LinearLayout box = new LinearLayout(this.context);
        box.setOrientation(1);
        box.setGravity(17);
        TextView text = new TextView(this.context);
        text.setText("登录后查看私信和通知");
        text.setTextColor(NativeTheme.secondary(this.context));
        text.setTextSize(2, 13.0f);
        text.setGravity(17);
        box.addView(text);
        TextView button = new TextView(this.context);
        button.setText("去登录");
        button.setTextColor(-1);
        button.setTextSize(2, 13.0f);
        button.setTypeface(NativeTheme.titleTypeface());
        button.setGravity(17);
        button.setPadding(NativeTheme.dp(this.context, 18.0f), NativeTheme.dp(this.context, 8.0f), NativeTheme.dp(this.context, 18.0f), NativeTheme.dp(this.context, 8.0f));
        button.setBackground(NativeTheme.rounded(NativeTheme.TAB_PINK, NativeTheme.dp(this.context, 18.0f)));
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(-2, -2);
        buttonParams.topMargin = NativeTheme.dp(this.context, 14.0f);
        button.setOnClickListener(new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                if (MessagesView.this.listener != null) {
                    MessagesView.this.listener.onLogin();
                }
            }
        });
        box.addView(button, buttonParams);
        this.bodyHost.addView(box, new FrameLayout.LayoutParams(-1, -1));
    }

    private void showLoading(String text) {
        stopLoading();
        this.loadingText = text;
        this.loadingDots = 0;
        this.loadingDotActive = true;
        this.bodyHost.removeAllViews();
        LinearLayout box = new LinearLayout(this.context);
        box.setOrientation(1);
        box.setGravity(17);
        this.loadingLabel = new TextView(this.context);
        this.loadingLabel.setText(text);
        this.loadingLabel.setTextColor(NativeTheme.secondary(this.context));
        this.loadingLabel.setTextSize(2, 13.0f);
        this.loadingLabel.setTypeface(NativeTheme.bodyTypeface());
        this.loadingLabel.setGravity(17);
        box.addView(this.loadingLabel);
        this.bodyHost.addView(box, new FrameLayout.LayoutParams(-1, -1));
        main.postDelayed(this.loadingDotRunnable, 380L);
    }

    private void stopLoading() {
        this.loadingDotActive = false;
        this.loadingLabel = null;
        main.removeCallbacks(this.loadingDotRunnable);
    }

    private void showError(String message) {
        stopLoading();
        this.bodyHost.removeAllViews();
        TextView text = new TextView(this.context);
        text.setText(message == null || message.isEmpty() ? "加载失败" : message);
        text.setTextColor(NativeTheme.secondary(this.context));
        text.setTextSize(2, 12.0f);
        text.setTypeface(NativeTheme.bodyTypeface());
        text.setGravity(17);
        text.setPadding(NativeTheme.dp(this.context, 24.0f), NativeTheme.dp(this.context, 24.0f), NativeTheme.dp(this.context, 24.0f), NativeTheme.dp(this.context, 24.0f));
        text.setOnClickListener(new View.OnClickListener() {
            @Override // android.view.View.OnClickListener
            public void onClick(View view) {
                MessagesView.this.refreshActive();
            }
        });
        this.bodyHost.addView(text, new FrameLayout.LayoutParams(-1, -1));
    }

    private View avatar(String url, String name, int sizeDp) {
        FrameLayout host = new FrameLayout(this.context);
        TextView initial = new TextView(this.context);
        initial.setText(name == null || name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(Locale.CHINA));
        initial.setTextColor(-1);
        initial.setTextSize(2, sizeDp <= 34 ? 12.0f : 15.0f);
        initial.setTypeface(NativeTheme.titleTypeface());
        initial.setGravity(17);
        initial.setBackground(NativeTheme.circle(NativeTheme.isDark(this.context) ? 0xFF34343A : 0xFFD9DCE3));
        host.addView(initial, new FrameLayout.LayoutParams(-1, -1));
        if (url != null && !url.isEmpty()) {
            ImageView image = new ImageView(this.context);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            host.addView(image, new FrameLayout.LayoutParams(-1, -1));
            initial.setVisibility(8);
            Glide.with(this).load(url).transform(new CircleCrop()).into(image);
        }
        return host;
    }

    private View separator(int leftMargin) {
        View line = new View(this.context);
        line.setBackgroundColor(NativeTheme.hairline(this.context));
        if (leftMargin > 0) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, Math.max(1, NativeTheme.dp(this.context, 0.5f)));
            params.leftMargin = leftMargin;
            line.setLayoutParams(params);
        }
        return line;
    }

    private View emptyView(String text) {
        TextView view = new TextView(this.context);
        view.setText(text);
        view.setTextColor(NativeTheme.tertiary(this.context));
        view.setTextSize(2, 12.0f);
        view.setTypeface(NativeTheme.bodyTypeface());
        view.setGravity(17);
        return view;
    }

    private View chatLoading(String text) {
        TextView view = new TextView(this.context);
        view.setText(text);
        view.setTextColor(NativeTheme.tertiary(this.context));
        view.setTextSize(2, 11.0f);
        view.setTypeface(NativeTheme.bodyTypeface());
        view.setGravity(17);
        view.setPadding(0, NativeTheme.dp(this.context, 34.0f), 0, NativeTheme.dp(this.context, 34.0f));
        return view;
    }

    private View chatError(String text) {
        TextView view = new TextView(this.context);
        view.setText(text);
        view.setTextColor(NativeTheme.tertiary(this.context));
        view.setTextSize(2, 10.0f);
        view.setTypeface(NativeTheme.bodyTypeface());
        view.setGravity(17);
        view.setPadding(0, NativeTheme.dp(this.context, 8.0f), 0, NativeTheme.dp(this.context, 8.0f));
        return view;
    }

    private View dayLabel(long timestamp) {
        TextView view = new TextView(this.context);
        view.setText(dayLabelText(timestamp));
        view.setTextColor(NativeTheme.tertiary(this.context));
        view.setTextSize(2, 10.0f);
        view.setTypeface(NativeTheme.bodyTypeface());
        view.setGravity(17);
        view.setPadding(0, NativeTheme.dp(this.context, 10.0f), 0, NativeTheme.dp(this.context, 4.0f));
        return view;
    }

    private List<String> threadImages() {
        List<String> images = new ArrayList<>();
        for (DmMessage message : this.threadMessages) {
            if (message.image != null && !message.image.isEmpty()) images.add(message.image);
        }
        return images;
    }

    private int imageIndex(DmMessage target) {
        int index = 0;
        for (DmMessage message : this.threadMessages) {
            if (message == target) return index;
            if (message.image != null && !message.image.isEmpty()) index += 1;
        }
        return 0;
    }

    private void updateSendState() {
        if (this.sendButton == null) return;
        this.sendButton.setAlpha(this.sending ? 0.55f : 1.0f);
        this.sendButton.setText(this.sending ? "发送中" : "发送");
    }

    private void hideKeyboard() {
        try {
            InputMethodManager manager = (InputMethodManager) this.context.getSystemService("input_method");
            if (manager != null && this.composer != null) {
                manager.hideSoftInputFromWindow(this.composer.getWindowToken(), 0);
            }
        } catch (Throwable ignored) {
        }
    }

    private String displayName(DmSession session) {
        if (session == null || session.name == null || session.name.trim().isEmpty()) return "未知用户";
        return session.name.trim();
    }

    private static String readableText(String raw) {
        if (raw == null) return "";
        String text = raw.trim();
        if (!text.startsWith("[") && !text.startsWith("{")) return raw;
        try {
            Object value = text.startsWith("[") ? new JSONArray(text) : new JSONObject(text);
            String picked = pickText(value);
            if (!picked.isEmpty()) return picked;
        } catch (Throwable ignored) {
        }
        return raw;
    }

    private static String pickText(Object value) {
        if (value instanceof JSONArray) {
            JSONArray array = (JSONArray) value;
            StringBuilder builder = new StringBuilder();
            for (int i = 0; i < array.length(); i += 1) {
                String part = pickText(array.opt(i));
                if (!part.isEmpty()) {
                    if (builder.length() > 0) builder.append('\n');
                    builder.append(part);
                }
            }
            return builder.toString();
        }
        if (value instanceof JSONObject) {
            JSONObject object = (JSONObject) value;
            String text = object.optString("text", "");
            if (text.isEmpty()) text = object.optString("content", "");
            if (text.isEmpty()) text = object.optString("title", "");
            return text;
        }
        return value == null ? "" : String.valueOf(value);
    }

    private static String dotString(int count) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < count; i += 1) builder.append('.');
        return builder.toString();
    }

    private static String dots(int count) {
        return dotString(count);
    }

    private static String dayKey(long timestamp) {
        if (timestamp <= 0) return "unknown";
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(timestamp * 1000L);
        return calendar.get(Calendar.YEAR) + "-" + (calendar.get(Calendar.MONTH) + 1) + "-" + calendar.get(Calendar.DAY_OF_MONTH);
    }

    private static String dayLabelText(long timestamp) {
        if (timestamp <= 0) return "更早";
        Calendar now = Calendar.getInstance();
        Calendar then = Calendar.getInstance();
        then.setTimeInMillis(timestamp * 1000L);
        Calendar today = Calendar.getInstance();
        today.set(now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH), 0, 0, 0);
        Calendar start = Calendar.getInstance();
        start.set(then.get(Calendar.YEAR), then.get(Calendar.MONTH), then.get(Calendar.DAY_OF_MONTH), 0, 0, 0);
        long days = Math.round((today.getTimeInMillis() - start.getTimeInMillis()) / 86400000.0d);
        if (days == 0) return "今天";
        if (days == 1) return "昨天";
        if (days > 1 && days < 7) {
            String[] week = {"日", "一", "二", "三", "四", "五", "六"};
            return "周" + week[then.get(Calendar.DAY_OF_WEEK) - 1];
        }
        return (then.get(Calendar.MONTH) + 1) + "月" + then.get(Calendar.DAY_OF_MONTH) + "日";
    }

    private static String clock(long timestamp) {
        if (timestamp <= 0) return "";
        return new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(timestamp * 1000L));
    }

    private static String relativeTime(long timestamp) {
        if (timestamp <= 0) return "";
        long now = System.currentTimeMillis() / 1000L;
        long age = Math.max(0L, now - timestamp);
        if (age < 60) return "刚刚";
        if (age < 3600) return (age / 60) + "分钟前";
        if (age < 86400) return (age / 3600) + "小时前";
        if (age < 172800) return "昨天";
        if (age < 604800) return (age / 86400) + "天前";
        return new SimpleDateFormat("MM-dd", Locale.CHINA).format(new Date(timestamp * 1000L));
    }

    private int statusBar() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : NativeTheme.dp(this.context, 24.0f);
    }

    private int navBar() {
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : 0;
    }

    boolean handleBack() {
        if (this.thread != null) {
            closeThread(true);
            return true;
        }
        return false;
    }

    int currentTab() {
        return this.tab;
    }

    void showTab(int next) {
        int target = next == TAB_NOTICE ? TAB_NOTICE : TAB_DM;
        selectTab(target);
    }

    void reload() {
        if (!this.cookies.loggedIn()) {
            renderLogin();
            return;
        }
        updateDockVisibility();
        startPolling();
        loadUnread();
        if (this.tab == TAB_DM) {
            if (this.thread != null) openThread(this.thread);
            else loadSessions(false);
        } else {
            loadNotices(true);
        }
    }

    void destroy() {
        this.destroyed = true;
        stopLoading();
        stopPolling();
        main.removeCallbacksAndMessages(null);
        this.pool.shutdownNow();
        this.noticePool.shutdownNow();
    }
}
