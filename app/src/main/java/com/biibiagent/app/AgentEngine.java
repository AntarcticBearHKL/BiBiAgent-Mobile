package com.biibiagent.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Mobile Agent runtime: mirrors the desktop chat_loop — streaming reasoning /
 * reply steps, unlimited tool rounds, parallel tool calls, transient retries,
 * usage accounting and persisted conversations.
 */
final class AgentEngine {
    interface Listener {
        void onAgentChanged();

        void onChatsChanged();

        void onToast(String message, boolean error);

        default void onSidebarHistory(String chatId) {
        }
    }

    private static final ExecutorService SHARED_TOOL_POOL = Executors.newFixedThreadPool(6, new ThreadFactory() {
        @Override
        public Thread newThread(Runnable task) {
            Thread thread = new Thread(task, "biibiagent-agent-tool");
            thread.setDaemon(true);
            return thread;
        }
    });

    private final Context context;
    private final AgentStore store;
    private final AgentToolkit toolkit;
    private static final java.util.concurrent.atomic.AtomicLong CHAT_SEQ =
        new java.util.concurrent.atomic.AtomicLong(1);
    private final SharedPreferences prefs;
    private final Object lock = new Object();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable task) {
            Thread thread = new Thread(task, "biibiagent-agent-chat");
            thread.setDaemon(true);
            return thread;
        }
    });
    private final ExecutorService chatDetailLoader = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable task) {
            Thread thread = new Thread(task, "biibiagent-agent-detail");
            thread.setDaemon(true);
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            return thread;
        }
    });
    private final HashSet<String> chatDetailLoading = new HashSet<>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private AgentModels.Chat current;
    private boolean busy;
    private AtomicBoolean cancelFlag;
    private volatile AgentLlm.AskHandle askHandle;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final SidebarAiService sidebar;
    private static AgentEngine shared;

    static synchronized AgentEngine get(Context context, CookieStore cookies, BiliApi api, BiliExtras extras) {
        if (shared == null) shared = new AgentEngine(context, cookies, api, extras);
        return shared;
    }

    static AgentEngine sharedInstance() {
        return shared;
    }

    private AgentEngine(Context context, CookieStore cookies, BiliApi api, BiliExtras extras) {
        AgentAssets.init(context);
        this.context = context.getApplicationContext();
        ProviderStore.init(this.context);
        this.prefs = this.context.getSharedPreferences("biibiagent_native_ui", 0);
        this.store = AgentStore.get(this.context);
        this.store.load();
        this.toolkit = new AgentToolkit(this.context, store, cookies, api, extras);
        this.sidebar = new SidebarAiService(this, this.context, this.store, this.toolkit);
        AgentModels.Chat chosen = null;
        String cur = store.currentId();
        if (cur != null && !cur.isEmpty()) {
            chosen = store.getMeta(cur);
            if (AgentStore.isHiddenDraftChat(chosen)) chosen = null;
        }
        if (chosen == null) {
            List<AgentModels.Chat> metas = store.chats();
            if (!metas.isEmpty()) {
                chosen = store.getMeta(metas.get(0).id);
                if (chosen != null) store.setCurrent(chosen.id);
            }
        }
        if (chosen == null) chosen = newChatObject();
        this.current = chosen;
        if (chosen.detailsLoaded) {
            prepareLoadedChat(chosen);
            publishCurrentChatToDb();
        } else {
            loadChatDetailsAsync(chosen);
        }
    }

    /** Load a chat's large fields off the UI thread, then notify the drawer when ready. */
    private void loadChatDetailsAsync(final AgentModels.Chat chat) {
        if (chat == null || chat.id == null || chat.id.isEmpty() || chat.detailsLoaded) return;
        synchronized (lock) {
            if (chat.detailsLoaded || !chatDetailLoading.add(chat.id)) return;
        }
        try {
            chatDetailLoader.execute(new Runnable() {
                @Override
                public void run() {
                    boolean prepared = false;
                    try {
                        store.ensureDetails(chat);
                        synchronized (lock) {
                            if (current == chat) {
                                prepareLoadedChat(chat);
                                prepared = true;
                            }
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        synchronized (lock) {
                            chatDetailLoading.remove(chat.id);
                        }
                    }
                    if (prepared) {
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                synchronized (lock) {
                                    if (current != chat) return;
                                    publishCurrentChatToDb();
                                }
                                notifyChanged();
                                notifyChatsChanged();
                            }
                        });
                    }
                }
            });
        } catch (Throwable ignored) {
            synchronized (lock) {
                chatDetailLoading.remove(chat.id);
            }
        }
    }

    SidebarAiService sidebar() {
        return sidebar;
    }

    AgentStore storeRef() {
        return store;
    }

    Context engineContext() {
        return context;
    }

    void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) listeners.add(listener);
    }

    void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    void setListener(Listener listener) {
        listeners.clear();
        if (listener != null) listeners.add(listener);
    }

    private void notifyChanged() {
        publishCurrentChatToDb();
        for (Listener l : listeners) {
            if (l != null) l.onAgentChanged();
        }
    }

    /**
     * Mirror the current in-memory conversation into the SQLite backend store.
     * The chat UI is a separate frontend that polls those rows and never reads
     * the live engine state directly.
     */
    private void publishCurrentChatToDb() {
        AgentModels.Chat snapshot;
        synchronized (lock) {
            AgentModels.Chat chat = current;
            if (chat == null || chat.id == null || chat.id.isEmpty() || !chat.detailsLoaded) return;
            synchronized (store) {
                if (!store.hasChat(chat.id)) return;
                String sidebarBvid = sidebarBvidForChat(chat);
                boolean sidebarRunning = !sidebarBvid.isEmpty() && sidebar != null
                    && sidebar.isLoopRunning(sidebarBvid);
                snapshot = AgentStore.snapshotForDb(chat, false, false);
                snapshot.busy = busy || chat.busy || sidebarRunning;
            }
        }
        store.enqueueSnapshot(snapshot, false, false);
    }

    private void notifyChatsChanged() {
        for (Listener l : listeners) {
            if (l != null) l.onChatsChanged();
        }
    }

    void notifySidebarHistoryChanged(String chatId) {
        notifyChanged();
        notifyChatsChanged();
        for (Listener l : listeners) {
            if (l != null) l.onSidebarHistory(chatId);
        }
    }

    /** Lightweight live-update notification used while sidebar text streams in. */
    void notifySidebarLiveChanged(String chatId) {
        boolean focused;
        synchronized (lock) {
            focused = current != null && chatId != null && chatId.equals(current.id);
        }
        if (focused) notifyChanged();
    }

    private static String sidebarBvidForChat(AgentModels.Chat chat) {
        if (chat == null || chat.id == null || !chat.id.startsWith("sidebar-")) return "";
        if (chat.openedBvid != null && !chat.openedBvid.trim().isEmpty()) return chat.openedBvid.trim();
        return chat.id.substring("sidebar-".length());
    }

    private String currentSidebarBvidLocked() {
        return sidebarBvidForChat(current);
    }

    /**
     * Make one sidebar conversation the focused Agent thread when no ordinary
     * main-chat turn owns the slot, mirroring desktop sidebar_install_live_chat.
     * Returns false when the main chat is busy or the history row does not exist.
     */
    boolean focusSidebarChat(String chatId) {
        if (chatId == null || chatId.isEmpty()) return false;
        boolean changed = false;
        synchronized (lock) {
            if (busy) return false;
            AgentModels.Chat chosen = store.getMeta(chatId);
            if (chosen == null) return false;
            if (current == null || !chatId.equals(current.id) || chosen != current) {
                current = chosen;
                store.setCurrent(chatId);
                changed = true;
                if (chosen.detailsLoaded) prepareLoadedChat(chosen);
                else loadChatDetailsAsync(chosen);
            }
        }
        if (changed) {
            notifyChanged();
            notifyChatsChanged();
        }
        return true;
    }

    private void toast(String message, boolean error) {
        for (Listener l : listeners) {
            if (l != null) l.onToast(message, error);
        }
    }

    // ------------------------------------------------------------ chat state

    private AgentModels.Chat newChatObject() {
        AgentModels.Chat chat = new AgentModels.Chat();
        chat.id = "o11a1-chat-" + System.currentTimeMillis() + "-" + CHAT_SEQ.getAndIncrement();
        chat.title = "";
        chat.model = configuredModel();
        chat.systemPrompt = AgentAssets.systemPrompt();
        chat.createdAt = System.currentTimeMillis() / 1000L;
        chat.updatedAt = chat.createdAt;
        chat.state = "idle";
        chat.note = "等你说话。";
        return chat;
    }

    private void prepareLoadedChat(AgentModels.Chat chat) {
        chat.busy = false;
        if (chat.id != null && chat.id.startsWith("sidebar-")) {
            chat.systemPrompt = "";
            if (sidebar != null && sidebar.prepareSavedHistory(chat)) {
                store.saveFromSidebar(chat);
            }
            // Live sidebar loops keep updating their own running rows and note;
            // only mark rows stale when no loop owns this video right now.
            String bvid = sidebarBvidForChat(chat);
            if (sidebar != null && sidebar.isLoopActive(bvid)) return;
        }
        chat.state = "idle";
        chat.note = "等你说话。";
        synchronized (store) {
            for (int i = 0; i < chat.steps.size(); i += 1) {
                AgentModels.Step step = chat.steps.get(i);
                if (step != null && "running".equals(step.state)) {
                    AgentModels.Step copy = step.copy();
                    copy.state = "skipped";
                    if ("等待工具返回…".equals(copy.detail)) copy.detail = "上次运行已中断";
                    chat.steps.set(i, copy);
                }
            }
        }
    }

    private String configuredModel() {
        return ProviderStore.modelId(context);
    }

    private String apiKey() {
        ProviderStore.Config config = ProviderStore.active(context);
        return config == null || config.apiKey == null ? "" : config.apiKey.trim();
    }

    AgentModels.Snapshot snapshot() {
        synchronized (lock) {
            AgentModels.Chat chat = current;
            AgentModels.Snapshot snap = new AgentModels.Snapshot();
            if (chat == null) return snap;
            synchronized (store) {
                snap.chatId = chat.id == null ? "" : chat.id;
                snap.title = chat.title == null ? "" : chat.title;
                snap.model = chat.model == null || chat.model.isEmpty() ? configuredModel() : chat.model;
                snap.note = chat.note == null ? "" : chat.note;
                snap.state = chat.state == null ? "idle" : chat.state;
                String sidebarBvid = sidebarBvidForChat(chat);
                boolean sidebarRunning = !sidebarBvid.isEmpty() && sidebar != null
                    && sidebar.isLoopRunning(sidebarBvid);
                snap.busy = busy || chat.busy || sidebarRunning;
                snap.tokensIn = chat.tokensIn;
                snap.tokensOut = chat.tokensOut;
                snap.tokensCached = chat.tokensCached;
                snap.costCny = chat.costCny;
                snap.modelMs = chat.modelMs;
                snap.steps = new ArrayList<>(chat.steps);
            }
            return snap;
        }
    }

    /** True only while the ordinary main-chat turn owns the composer / model loop. */
    boolean isBusy() {
        synchronized (lock) {
            return busy;
        }
    }

    /** True when the currently focused conversation (main chat or sidebar loop) is generating. */
    boolean isCurrentRunning() {
        synchronized (lock) {
            if (busy) return true;
            String bvid = currentSidebarBvidLocked();
            return !bvid.isEmpty() && sidebar != null && sidebar.isLoopRunning(bvid);
        }
    }

    /**
     * Delete conversations whose last update is older than [ttlMs]. Only called
     * from the idle retention sweep; skips when any AI generation is in flight.
     */
    int cleanupExpiredChats(long ttlMs) {
        if (ttlMs <= 0) return 0;
        if (sidebar != null && sidebar.hasActiveWork()) return 0;
        long cutoffSec = (System.currentTimeMillis() - ttlMs) / 1000L;
        if (cutoffSec <= 0) return 0;
        final HashSet<String> droppedBvids = new HashSet<>();
        final int removedCount;
        synchronized (lock) {
            if (busy || !chatDetailLoading.isEmpty()) return 0;
            List<AgentModels.Chat> removed = store.pruneExpired(cutoffSec);
            if (removed == null || removed.isEmpty()) return 0;
            HashSet<String> removedIds = new HashSet<>();
            for (AgentModels.Chat chat : removed) {
                if (chat == null) continue;
                if (chat.id != null) removedIds.add(chat.id);
                String bvid = sidebarBvidForChat(chat);
                if (bvid.endsWith("-initial")) bvid = bvid.substring(0, bvid.length() - "-initial".length());
                if (!bvid.isEmpty()) droppedBvids.add(bvid);
            }
            removedCount = removed.size();
            if (current == null || current.id == null || removedIds.contains(current.id)) {
                AgentModels.Chat next = null;
                List<AgentModels.Chat> metas = store.chats();
                for (int i = 0; i < metas.size() && next == null; i += 1) {
                    AgentModels.Chat meta = metas.get(i);
                    if (meta == null || meta.id == null) continue;
                    next = store.getMeta(meta.id);
                }
                if (next == null) {
                    current = newChatObject();
                    store.setCurrent("");
                } else {
                    current = next;
                    store.setCurrent(next.id);
                    if (next.detailsLoaded) {
                        prepareLoadedChat(next);
                        publishCurrentChatToDb();
                    } else {
                        loadChatDetailsAsync(next);
                    }
                }
            }
        }
        if (sidebar != null && !droppedBvids.isEmpty()) sidebar.dropCachedVideos(droppedBvids);
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                notifyChanged();
                notifyChatsChanged();
            }
        });
        return removedCount;
    }

    List<AgentModels.Chat> listChats() {
        return store.chats();
    }

    List<AgentModels.Chat> listChatsPage(int offset, int limit) {
        return store.chatsPage(offset, limit);
    }

    List<AgentModels.Chat> listChatsPage(int offset, int limit, boolean videoOnly) {
        return store.chatsPage(offset, limit, videoOnly);
    }

    int chatCount() {
        return store.chatCount();
    }

    int chatCount(boolean videoOnly) {
        return store.chatCount(videoOnly);
    }

    static int messageCount(AgentModels.Chat chat) {
        if (chat == null) return 0;
        int count = 0;
        for (int i = 0; i < chat.steps.size(); i += 1) {
            AgentModels.Step step = chat.steps.get(i);
            if (step == null) continue;
            if ("user".equals(step.kind)) count += 1;
            else if ("assistant".equals(step.kind) && step.thinking != null && !step.thinking.trim().isEmpty()) count += 1;
        }
        return count;
    }

    // ------------------------------------------------------------- commands

    void send(String rawText) {
        String text = rawText == null ? "" : rawText.trim();
        if (text.isEmpty()) return;
        final AgentModels.Chat sidebarChat = current;
        if (sidebarChat != null && sidebarChat.id != null && sidebarChat.id.startsWith("sidebar-")) {
            String bvid = sidebarChat.openedBvid != null && !sidebarChat.openedBvid.trim().isEmpty()
                ? sidebarChat.openedBvid.trim() : sidebarChat.id.substring("sidebar-".length());
            try {
                sidebar.say(bvid, text);
            } catch (Throwable error) {
                toast(messageOf(error), true);
            }
            return;
        }
        final AgentModels.Chat chat;
        final AtomicBoolean cancel;
        synchronized (lock) {
            if (busy) {
                toast("AI 正在回复，等它说完", true);
                return;
            }
            if (!ProviderStore.hasUsableConfig(context)) {
                toast("需要先在 Agent 设置里配置模型服务", true);
                return;
            }
            chat = current;
            if (chat != null && !chat.detailsLoaded) {
                store.ensureDetails(chat);
                prepareLoadedChat(chat);
            }
            chat.model = configuredModel();
            if (chat.systemPrompt == null || chat.systemPrompt.trim().isEmpty()) {
                chat.systemPrompt = AgentAssets.systemPrompt();
            }
            if (chat.title == null || chat.title.trim().isEmpty()) chat.title = chatTitle(text);
            long now = System.currentTimeMillis();
            long nowSec = now / 1000L;
            if (chat.createdAt <= 0) chat.createdAt = nowSec;
            chat.updatedAt = nowSec;
            AgentModels.Step user = new AgentModels.Step();
            user.id = AgentModels.nextId("msg");
            user.at = now;
            user.kind = "user";
            user.title = "你";
            user.state = "ok";
            user.detail = AgentModels.clip(AgentModels.collapseWs(text), 180);
            user.thinking = text;
            user.tool = "user";
            chat.steps.add(user);
            try {
                chat.messages.put(new JSONObject().put("role", "user").put("content", text));
            } catch (Throwable ignored) {
            }
            chat.state = "running";
            chat.note = "正在回复…";
            chat.busy = true;
            busy = true;
            cancel = new AtomicBoolean(false);
            cancelFlag = cancel;
            askHandle = null;
            store.save(chat);
        }
        notifyChanged();
        worker.execute(new Runnable() {
            @Override
            public void run() {
                runTurn(chat, cancel);
            }
        });
    }

    void cancel() {
        boolean mainBusy;
        synchronized (lock) {
            mainBusy = busy;
            if (mainBusy) {
                if (cancelFlag != null) cancelFlag.set(true);
                if (askHandle != null) {
                    askHandle.cancelled = true;
                    try {
                        if (askHandle.call != null) askHandle.call.cancel();
                    } catch (Throwable ignored) {
                    }
                }
                if (current != null) current.note = "正在停止…";
            }
        }
        if (mainBusy) {
            notifyChanged();
            return;
        }
        // Main chat is idle: route Stop to the focused sidebar conversation's
        // active generation loop, equivalent to desktop sidebar_cancel_active.
        String sidebarBvid;
        synchronized (lock) {
            sidebarBvid = currentSidebarBvidLocked();
        }
        if (sidebarBvid.isEmpty() || sidebar == null) return;
        if (sidebar.cancelActive(sidebarBvid)) notifyChanged();
    }

    void newChat() {
        synchronized (lock) {
            if (busy) {
                toast("AI 正在回复，等它说完", true);
                return;
            }
            current = newChatObject();
            store.setCurrent("");
        }
        notifyChanged();
        notifyChatsChanged();
    }

    /** Restore the selected chat after returning from a video opened inside the AI drawer. */
    void restoreCurrentChat(String id) {
        if (id == null || id.isEmpty()) return;
        AgentModels.Chat chosen = store.getMeta(id);
        if (chosen == null) return;
        boolean changed;
        synchronized (lock) {
            changed = current != chosen;
            current = chosen;
            store.setCurrent(id);
            if (chosen.detailsLoaded) prepareLoadedChat(chosen);
            else loadChatDetailsAsync(chosen);
        }
        if (changed) {
            notifyChanged();
            notifyChatsChanged();
        }
    }

    void selectChat(String id) {
        if (id == null || id.isEmpty()) return;
        synchronized (lock) {
            if (busy) {
                toast("AI 正在回复，等它说完", true);
                return;
            }
            AgentModels.Chat chosen = store.getMeta(id);
            if (chosen == null) {
                toast("对话不存在", true);
                return;
            }
            current = chosen;
            store.setCurrent(id);
            if (chosen.detailsLoaded) prepareLoadedChat(chosen);
            else loadChatDetailsAsync(chosen);
        }
        notifyChanged();
        notifyChatsChanged();
    }

    void deleteChat(String id) {
        if (id == null || id.isEmpty()) return;
        String message = "";
        synchronized (lock) {
            if (busy) {
                toast("AI 正在回复，等它说完", true);
                return;
            }
            boolean wasCurrent = current != null && id.equals(current.id);
            store.delete(id);
            if (wasCurrent) {
                AgentModels.Chat next = null;
                String cur = store.currentId();
                if (cur != null && !cur.isEmpty()) next = store.getMeta(cur);
                if (next == null) {
                    List<AgentModels.Chat> metas = store.chats();
                    if (!metas.isEmpty()) {
                        next = store.getMeta(metas.get(0).id);
                        if (next != null) store.setCurrent(next.id);
                    }
                }
                if (next != null) {
                    current = next;
                    if (next.detailsLoaded) prepareLoadedChat(next);
                    else loadChatDetailsAsync(next);
                } else {
                    current = newChatObject();
                }
            }
            message = "对话已删除";
        }
        notifyChanged();
        notifyChatsChanged();
        toast(message, false);
    }

    void clearChats() {
        synchronized (lock) {
            if (busy) {
                toast("AI 正在回复，等它说完", true);
                return;
            }
            store.clear();
            current = newChatObject();
        }
        notifyChanged();
        notifyChatsChanged();
        toast("对话记录已清空", false);
    }

    void destroy() {
        cancel();
    }

    static synchronized void resetForTests() {
        if (shared != null) {
            shared.cancel();
            shared = null;
        }
    }

    // ------------------------------------------------------------ chat loop

    private static final class ToolPrep {
        AgentModels.ToolCall call;
        String toolStepId;
        String resultStepId;
        String label;
        String argsPretty;
        AgentModels.ToolState state;
    }

    private static final class ToolExecResult {
        int index;
        AgentModels.ToolState state;
        AgentModels.ToolOutcome outcome;
        Exception error;
        long ms;
    }

    private static final class CancelledRun extends Exception {
        CancelledRun() {
            super("已取消");
        }
    }

    private static final String MOBILE_OUTPUT_RULES = "\n\n## 移动端输出格式\n"
        + "- 所有面向用户的对话回复都必须使用 Markdown 格式（标题、段落、列表、表格、粗体、链接、代码块等都可以用）。\n"
        + "- 推荐或展示具体视频时，必须把视频放进名为 video 的代码块：客户端会把它直接渲染成和搜索页一样的视频卡（自动读取封面、标题、UP 主、播放量和时长）。每个视频单独一个代码块，块内只写 bvid（每行一个；多个视频可以写多个 video 代码块）。代码块里不要写标题、封面、链接、JSON 或其它字段，也不要用表格或纯文本代替视频卡。标准写法：\n"
        + "```video\n"
        + "BV1TnCXzQEuY\n"
        + "```\n"
        + "- 推荐理由写在 video 代码块外面的 Markdown 文字里，可以用小标题、编号列表和加粗；一次推荐多个视频时，每个视频配一个 video 代码块。\n"
        + "- 普通问答、工具结果汇总也统一用 Markdown 输出。";

    private String systemContent() {
        String base = AgentAssets.systemPrompt() + MOBILE_OUTPUT_RULES;
        String tasteJson = prefs.getString("agent_taste_json", "");
        if (tasteJson == null || tasteJson.trim().isEmpty()) return base;
        try {
            JSONObject taste = new JSONObject(tasteJson);
            String summary = taste.optString("summary", "");
            if (summary.trim().isEmpty()) return base;
            StringBuilder extra = new StringBuilder("\n\n## 用户口味记忆（来自历史观看统计的初步假设，仅供参考，不是绝对偏好）\n");
            extra.append(summary.trim());
            appendTaste(extra, taste.optJSONArray("tentative_likes"), "可能的偏好：");
            appendTaste(extra, taste.optJSONArray("tentative_avoids"), "可能的避开项：");
            return base + extra;
        } catch (Throwable ignored) {
            return base;
        }
    }

    private static void appendTaste(StringBuilder out, JSONArray list, String label) {
        if (list == null || list.length() == 0) return;
        out.append('\n').append(label);
        for (int i = 0; i < list.length(); i += 1) {
            String item = list.optString(i, "").trim();
            if (item.isEmpty()) continue;
            if (i > 0) out.append("；");
            out.append(item);
        }
    }

    private static void ensureSystemMessage(AgentModels.Chat chat, String content) {
        try {
            JSONArray messages = chat.messages == null ? new JSONArray() : chat.messages;
            JSONArray rebuilt = new JSONArray();
            rebuilt.put(new JSONObject().put("role", "system").put("content", content));
            for (int i = 0; i < messages.length(); i += 1) {
                Object row = messages.opt(i);
                if (row instanceof JSONObject && "system".equals(((JSONObject) row).optString("role", ""))) continue;
                rebuilt.put(row);
            }
            chat.messages = rebuilt;
        } catch (Throwable ignored) {
        }
    }

    private static final int KEEP_RECENT_IMAGE_MESSAGES = 3;

    private static void compactImageMessages(JSONArray messages) {
        if (messages == null) return;
        int kept = 0;
        for (int i = messages.length() - 1; i >= 0; i -= 1) {
            JSONObject message = messages.optJSONObject(i);
            if (message == null) continue;
            if (!"user".equals(message.optString("role", ""))) continue;
            Object content = message.opt("content");
            if (!(content instanceof JSONArray)) continue;
            // Keep the latest few contact-sheet messages so images survive a
            // couple of tool rounds while the agent reads more material and writes.
            if (kept < KEEP_RECENT_IMAGE_MESSAGES) {
                kept += 1;
                continue;
            }
            try {
                message.put("content", "[较早看过的画面拼图已从上下文移除；最近看过的画面仍保留，请直接基于已看过的画面写入结果。]");
            } catch (Throwable ignored) {
            }
        }
    }

    private static String chatTitle(String text) {
        String title = AgentModels.collapseWs(text);
        if (title.isEmpty()) return "新对话";
        if (title.length() > 24) title = title.substring(0, 24) + "…";
        return title;
    }

    private static AgentModels.Step findStep(AgentModels.Chat chat, String id) {
        if (chat == null || id == null) return null;
        for (int i = 0; i < chat.steps.size(); i += 1) {
            AgentModels.Step step = chat.steps.get(i);
            if (step != null && id.equals(step.id)) return step;
        }
        return null;
    }

    private static void replaceStepLocked(AgentModels.Chat chat, AgentModels.Step step) {
        for (int i = 0; i < chat.steps.size(); i += 1) {
            AgentModels.Step row = chat.steps.get(i);
            if (row != null && step.id.equals(row.id)) {
                chat.steps.set(i, step);
                return;
            }
        }
        chat.steps.add(step);
    }

    private static void removeStepLocked(AgentModels.Chat chat, String id) {
        for (int i = chat.steps.size() - 1; i >= 0; i -= 1) {
            AgentModels.Step row = chat.steps.get(i);
            if (row != null && id.equals(row.id)) {
                chat.steps.remove(i);
                return;
            }
        }
    }

    private static AgentModels.Step assistantStep(String id, String content, String state, long ms) {
        AgentModels.Step step = new AgentModels.Step();
        step.id = id;
        step.at = System.currentTimeMillis();
        step.kind = "assistant";
        step.title = "Agent";
        step.state = state;
        step.detail = AgentModels.clip(AgentModels.collapseWs(content), 180);
        step.thinking = AgentModels.clip(content, 12000);
        step.tool = "assistant";
        step.ms = ms;
        return step;
    }

    private static boolean isCancelledError(Throwable error) {
        if (error == null) return false;
        if (error instanceof AgentLlm.CancelledException || error instanceof CancelledRun) return true;
        String message = AgentEngine.messageOf(error);
        if (message == null) return false;
        if (error.getCause() != null && error.getCause() != error
            && isCancelledError(error.getCause())) {
            return true;
        }
        return message.contains("已取消");
    }

    static String messageOf(Throwable error) {
        return AgentToolkit.messageOf(error);
    }

    private static void sleepQuiet(long ms) throws CancelledRun {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new CancelledRun();
        }
    }

    private static boolean modelErrorRetryable(Throwable error) {
        String text = messageOf(error).toLowerCase(Locale.ROOT);
        if (text.contains("http 400") || text.contains("http 401") || text.contains("http 403")
            || text.contains("http 404") || text.contains("解析失败") || text.contains("密钥")
            || text.contains("api key")) {
            return false;
        }
        return true;
    }

    private AgentModels.ToolState toolStateFromChat(AgentModels.Chat chat) {
        AgentModels.ToolState state = new AgentModels.ToolState();
        state.openedBvid = chat.openedBvid == null ? "" : chat.openedBvid;
        state.openedTitle = chat.openedTitle == null ? "" : chat.openedTitle;
        state.clipCount = chat.clipCount;
        state.workDir = store.workDir(chat.id).getAbsolutePath();
        // Rebuild the opened-video context lazily when it belongs to the current chat.
        if (!state.openedBvid.isEmpty()) {
            for (int i = chat.steps.size() - 1; i >= 0; i -= 1) {
                AgentModels.Step step = chat.steps.get(i);
                if (step == null || !"tool_result".equals(step.kind) || !"open_video".equals(step.tool)
                    || !"ok".equals(step.state)) {
                    continue;
                }
                try {
                    JSONObject data = new JSONObject(step.output);
                    JSONObject up = data.optJSONObject("up");
                    state.openedBvid = data.optString("bvid", state.openedBvid);
                    state.openedTitle = data.optString("title", state.openedTitle);
                    state.openedAid = data.optLong("aid", 0);
                    state.openedCid = data.optLong("cid", 0);
                    state.openedDurationS = data.optLong("duration_s", 0);
                    state.openedUpMid = up == null ? 0 : up.optLong("mid", 0);
                    state.openedUpName = up == null ? "" : up.optString("name", "");
                    break;
                } catch (Throwable ignored) {
                }
            }
        }
        return state;
    }

    private void mergeToolState(AgentModels.Chat chat, AgentModels.ToolState merged) {
        chat.openedBvid = merged.openedBvid == null ? "" : merged.openedBvid;
        chat.openedTitle = merged.openedTitle == null ? "" : merged.openedTitle;
        chat.clipCount = merged.clipCount;
    }

    private AgentModels.Ask askAgentWithRetry(AgentModels.Chat chat, String model, AtomicBoolean cancel,
                                              AgentLlm.AskHandle handle, AgentLlm.DeltaListener delta)
        throws Exception {
        Exception last = null;
        int retried = 0;
        for (int attempt = 0; attempt < 3; attempt += 1) {
            if (cancel.get()) throw new AgentLlm.CancelledException("已取消");
            try {
                return AgentLlm.get().askAgent(apiKey(), model, chat.id, chat.messages,
                    AgentAssets.tools(), delta, cancel, handle);
            } catch (AgentLlm.CancelledException error) {
                throw error;
            } catch (Exception error) {
                if (isCancelledError(error)) throw new AgentLlm.CancelledException("已取消");
                if (attempt >= 2 || !modelErrorRetryable(error) || cancel.get()) {
                    if (retried > 0) {
                        throw new java.io.IOException(messageOf(error) + "（已自动重试 " + retried + " 次）", error);
                    }
                    throw error;
                }
                retried += 1;
                String detail = AgentModels.clip(messageOf(error), 220);
                AgentModels.Step retry = new AgentModels.Step();
                retry.id = AgentModels.nextId("retry");
                retry.at = System.currentTimeMillis();
                retry.kind = "thinking";
                retry.title = "模型重试";
                retry.meta = model;
                retry.state = "ok";
                retry.detail = detail;
                retry.thinking = AgentModels.clip(messageOf(error), 2000);
                retry.tool = "retry";
                synchronized (lock) {
                    chat.steps.add(retry);
                    chat.note = "模型调用失败，正在重试（" + retried + "/2）…";
                }
                notifyChanged();
                Thread.sleep(1200L * attempt);
                last = error;
            }
        }
        throw last == null ? new java.io.IOException("模型调用失败") : last;
    }

    private void failAsk(AgentModels.Chat chat, String thinkId, String[] replyId,
                         StringBuilder liveReasoning, StringBuilder liveContent, long askMs, Exception error) {
        String message = messageOf(error);
        boolean cancelled = isCancelledError(error);
        String rowState = cancelled ? "skipped" : "failed";
        synchronized (lock) {
            if (askMs > 0) chat.modelMs += askMs;
            AgentModels.Step thinking = findStep(chat, thinkId);
            if (thinking != null) {
                AgentModels.Step upd = thinking.copy();
                upd.state = rowState;
                upd.detail = AgentModels.clip(message, 240);
                upd.thinking = AgentModels.clip(liveReasoning.toString(), 12000);
                upd.ms = askMs;
                replaceStepLocked(chat, upd);
            }
            if (replyId[0] != null) {
                if (liveContent.toString().trim().isEmpty()) {
                    removeStepLocked(chat, replyId[0]);
                } else {
                    AgentModels.Step reply = findStep(chat, replyId[0]);
                    if (reply != null) {
                        AgentModels.Step upd = reply.copy();
                        upd.state = rowState;
                        upd.detail = AgentModels.clip(AgentModels.collapseWs(liveContent.toString()), 180);
                        upd.thinking = AgentModels.clip(liveContent.toString(), 12000);
                        upd.ms = askMs;
                        replaceStepLocked(chat, upd);
                    }
                }
            }
        }
        notifyChanged();
    }

    private void runTurn(AgentModels.Chat chat, AtomicBoolean cancel) {
        try {
            int turn = 0;
            while (true) {
                turn += 1;
                if (cancel.get()) throw new AgentLlm.CancelledException("已取消");
                String model = configuredModel();
                String thinkId = AgentModels.nextId("think");
                AgentModels.Step thinking = new AgentModels.Step();
                thinking.id = thinkId;
                thinking.at = System.currentTimeMillis();
                thinking.kind = "thinking";
                thinking.title = "思考";
                thinking.meta = model;
                thinking.state = "running";
                String providerLabel = ProviderStore.providerName(context);
                if (providerLabel.isEmpty()) providerLabel = model;
                thinking.detail = "第 " + turn + " 轮 · 等待 " + providerLabel + "…";
                thinking.tool = "deepseek";
                String system = systemContent();
                synchronized (lock) {
                    chat.model = model;
                    chat.systemPrompt = system;
                    ensureSystemMessage(chat, system);
                    chat.steps.add(thinking);
                }
                notifyChanged();

                final StringBuilder liveReasoning = new StringBuilder();
                final StringBuilder liveContent = new StringBuilder();
                final String[] replyId = new String[]{null};
                final long[] lastFlush = new long[]{System.currentTimeMillis()};
                AgentLlm.DeltaListener delta = new AgentLlm.DeltaListener() {
                    @Override
                    public void onDelta(String reasoningDelta, String contentDelta) {
                        if (reasoningDelta != null && !reasoningDelta.isEmpty()) {
                            liveReasoning.append(reasoningDelta);
                        }
                        if (contentDelta != null && !contentDelta.isEmpty()) {
                            liveContent.append(contentDelta);
                            if (replyId[0] == null) {
                                String id = AgentModels.nextId("reply");
                                replyId[0] = id;
                                AgentModels.Step step = assistantStep(id, liveContent.toString(), "running", 0);
                                synchronized (lock) {
                                    chat.steps.add(step);
                                }
                                lastFlush[0] = System.currentTimeMillis();
                                notifyChanged();
                                return;
                            }
                        }
                        long now = System.currentTimeMillis();
                        if (now - lastFlush[0] < 60) return;
                        lastFlush[0] = now;
                        synchronized (lock) {
                            AgentModels.Step currentThink = findStep(chat, thinkId);
                            if (currentThink != null && liveReasoning.length() > 0) {
                                AgentModels.Step upd = currentThink.copy();
                                upd.state = "running";
                                upd.detail = AgentModels.clip(AgentModels.collapseWs(liveReasoning.toString()), 180);
                                upd.thinking = AgentModels.clip(liveReasoning.toString(), 12000);
                                replaceStepLocked(chat, upd);
                            }
                            if (replyId[0] != null) {
                                AgentModels.Step reply = findStep(chat, replyId[0]);
                                if (reply != null) {
                                    AgentModels.Step upd = reply.copy();
                                    upd.state = "running";
                                    upd.detail = AgentModels.clip(AgentModels.collapseWs(liveContent.toString()), 180);
                                    upd.thinking = AgentModels.clip(liveContent.toString(), 12000);
                                    replaceStepLocked(chat, upd);
                                }
                            }
                        }
                        notifyChanged();
                    }
                };

                long askStart = System.currentTimeMillis();
                AgentLlm.AskHandle handle = new AgentLlm.AskHandle();
                askHandle = handle;
                AgentModels.Ask asked;
                try {
                    asked = askAgentWithRetry(chat, model, cancel, handle, delta);
                } catch (Exception error) {
                    long askMs = Math.max(0, System.currentTimeMillis() - askStart);
                    failAsk(chat, thinkId, replyId, liveReasoning, liveContent, askMs, error);
                    if (isCancelledError(error)) throw new AgentLlm.CancelledException("已取消");
                    throw error;
                } finally {
                    if (askHandle == handle) askHandle = null;
                }
                long askMs = Math.max(0, System.currentTimeMillis() - askStart);
                if (cancel.get()) throw new AgentLlm.CancelledException("已取消");

                String reasoning = asked.reasoning == null ? "" : asked.reasoning;
                String content = asked.content == null ? "" : asked.content;
                String thoughtPreview;
                if (!reasoning.trim().isEmpty()) {
                    thoughtPreview = AgentModels.clip(AgentModels.collapseWs(reasoning), 180);
                } else if (!asked.toolCalls.isEmpty()) {
                    StringBuilder names = new StringBuilder("决定调用：");
                    for (int i = 0; i < asked.toolCalls.size(); i += 1) {
                        if (i > 0) names.append(", ");
                        names.append(asked.toolCalls.get(i).name);
                    }
                    thoughtPreview = names.toString();
                } else if (!content.trim().isEmpty()) {
                    thoughtPreview = AgentModels.clip(AgentModels.collapseWs(content), 180);
                } else {
                    thoughtPreview = "本轮没有返回思考文本";
                }
                String finalReplyId;
                synchronized (lock) {
                    chat.modelMs += askMs;
                    chat.tokensIn += asked.tokensIn;
                    chat.tokensOut += asked.tokensOut;
                    chat.tokensCached += asked.tokensCached;
                    chat.costCny += asked.costCny;
                    AgentModels.Step currentThink = findStep(chat, thinkId);
                    if (currentThink != null) {
                        AgentModels.Step upd = currentThink.copy();
                        upd.state = "ok";
                        upd.detail = thoughtPreview;
                        upd.thinking = AgentModels.clip(reasoning, 12000);
                        upd.ms = askMs;
                        upd.tokens = asked.tokensIn + asked.tokensOut;
                        upd.costCny = asked.costCny;
                        replaceStepLocked(chat, upd);
                    }
                    JSONObject assistant = new JSONObject();
                    assistant.put("role", "assistant");
                    assistant.put("content", content);
                    if (!asked.toolCalls.isEmpty()) {
                        JSONArray calls = new JSONArray();
                        for (AgentModels.ToolCall call : asked.toolCalls) {
                            JSONObject row = new JSONObject();
                            row.put("id", call.id);
                            row.put("type", "function");
                            JSONObject fn = new JSONObject();
                            fn.put("name", call.name);
                            fn.put("arguments", call.arguments);
                            row.put("function", fn);
                            calls.put(row);
                        }
                        assistant.put("tool_calls", calls);
                    }
                    chat.messages.put(assistant);
                    compactImageMessages(chat.messages);
                    if (!content.trim().isEmpty()) {
                        finalReplyId = replyId[0] != null ? replyId[0] : AgentModels.nextId("reply");
                        AgentModels.Step reply = findStep(chat, finalReplyId);
                        AgentModels.Step step;
                        if (reply != null) {
                            step = reply.copy();
                            step.state = "ok";
                            step.detail = AgentModels.clip(AgentModels.collapseWs(content), 180);
                            step.thinking = AgentModels.clip(content, 12000);
                            step.ms = askMs;
                            replaceStepLocked(chat, step);
                        } else {
                            step = assistantStep(finalReplyId, content, "ok", askMs);
                            chat.steps.add(step);
                        }
                    } else if (replyId[0] != null) {
                        removeStepLocked(chat, replyId[0]);
                    }
                    chat.updatedAt = System.currentTimeMillis() / 1000L;
                }
                notifyChanged();
                store.save(chat);

                if (asked.toolCalls.isEmpty()) {
                    synchronized (lock) {
                        chat.state = "idle";
                        chat.note = "等你说话。";
                    }
                    notifyChanged();
                    return;
                }
                if (cancel.get()) throw new AgentLlm.CancelledException("已取消");

                // ---- tool call batch: publish rows first, then run in parallel ----
                List<ToolPrep> preps = new ArrayList<>();
                AgentModels.ToolState baseState;
                synchronized (lock) {
                    baseState = toolStateFromChat(chat);
                    for (int i = 0; i < asked.toolCalls.size(); i += 1) {
                        AgentModels.ToolCall call = asked.toolCalls.get(i);
                        ToolPrep prep = new ToolPrep();
                        prep.call = call;
                        prep.toolStepId = AgentModels.nextId("tool");
                        prep.resultStepId = AgentModels.nextId("result");
                        prep.label = AgentAssets.label(call.name);
                        JSONObject parsedArgs;
                        try {
                            parsedArgs = AgentToolkit.parseArgs(call.arguments);
                        } catch (Throwable error) {
                            parsedArgs = new JSONObject();
                            try {
                                parsedArgs.put("raw", call.arguments == null ? "" : call.arguments);
                            } catch (Throwable ignored) {
                            }
                        }
                        prep.argsPretty = AgentModels.clip(AgentModels.pretty(parsedArgs), 12000);
                        prep.state = baseState.copy();
                        if ("watch_clip".equals(call.name)) {
                            File dir = new File(baseState.workDir,
                                String.format(Locale.US, "turn-%02d-call-%02d", turn, i + 1));
                            if (!dir.exists()) dir.mkdirs();
                            prep.state.workDir = dir.getAbsolutePath();
                        }
                        long now = System.currentTimeMillis();
                        AgentModels.Step callStep = new AgentModels.Step();
                        callStep.id = prep.toolStepId;
                        callStep.at = now;
                        callStep.kind = "tool_call";
                        callStep.title = prep.label;
                        callStep.meta = call.name;
                        callStep.state = "ok";
                        callStep.detail = AgentModels.clip(AgentModels.collapseWs(call.arguments), 180);
                        callStep.arguments = prep.argsPretty;
                        callStep.tool = call.name;
                        chat.steps.add(callStep);
                        AgentModels.Step resultStep = new AgentModels.Step();
                        resultStep.id = prep.resultStepId;
                        resultStep.at = now;
                        resultStep.kind = "tool_result";
                        resultStep.title = prep.label;
                        resultStep.meta = call.name;
                        resultStep.state = "running";
                        resultStep.detail = "等待工具返回…";
                        resultStep.arguments = prep.argsPretty;
                        resultStep.tool = call.name;
                        chat.steps.add(resultStep);
                        preps.add(prep);
                    }
                }
                notifyChanged();

                int total = preps.size();
                CompletionService<ToolExecResult> completion = new ExecutorCompletionService<>(SHARED_TOOL_POOL);
                for (int i = 0; i < total; i += 1) {
                    final int index = i;
                    final ToolPrep prep = preps.get(i);
                    completion.submit(new Callable<ToolExecResult>() {
                        @Override
                        public ToolExecResult call() {
                            long started = System.currentTimeMillis();
                            ToolExecResult result = new ToolExecResult();
                            result.index = index;
                            result.state = prep.state;
                            try {
                                result.outcome = executeToolWithRetry(chat, prep, cancel, baseState);
                            } catch (Exception error) {
                                result.error = error;
                            }
                            result.ms = Math.max(0, System.currentTimeMillis() - started);
                            return result;
                        }
                    });
                }
                ToolExecResult[] results = new ToolExecResult[total];
                for (int i = 0; i < total; i += 1) {
                    ToolExecResult result;
                    try {
                        Future<ToolExecResult> future = completion.take();
                        result = future.get();
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                        throw new AgentLlm.CancelledException("已取消");
                    } catch (CancellationException error) {
                        throw new AgentLlm.CancelledException("已取消");
                    } catch (java.util.concurrent.ExecutionException error) {
                        Throwable cause = error.getCause() == null ? error : error.getCause();
                        result = new ToolExecResult();
                        result.error = cause instanceof Exception ? (Exception) cause : new Exception(messageOf(cause));
                        result.ms = 0;
                    }
                    if (result == null) continue;
                    results[result.index] = result;
                    AgentModels.Step row;
                    synchronized (lock) {
                        long now = System.currentTimeMillis();
                        AgentModels.Step existing = findStep(chat, preps.get(result.index).resultStepId);
                        if (existing == null) continue;
                        row = existing.copy();
                        row.ms = result.ms;
                        row.at = existing.at > 0 ? existing.at : now;
                        if (result.error == null) {
                            row.state = "ok";
                            row.detail = AgentModels.clip(result.outcome.summary, 240);
                            row.output = AgentModels.clip(result.outcome.content, 20000);
                            row.images = new ArrayList<>(result.outcome.images);
                            row.bytes = result.outcome.bytes;
                        } else if (isCancelledError(result.error)) {
                            row.state = "skipped";
                            row.detail = "已取消";
                        } else {
                            String message = messageOf(result.error);
                            row.state = "failed";
                            row.detail = AgentModels.clip(message, 240);
                            try {
                                row.output = AgentModels.clip(AgentModels.pretty(new JSONObject().put("error", message)), 8000);
                            } catch (Throwable ignored) {
                            }
                        }
                        replaceStepLocked(chat, row);
                    }
                    notifyChanged();
                }

                // ---- merge state + append API tool messages in call order ----
                AgentModels.ToolState merged = baseState.copy();
                int clipsAdded = 0;
                JSONArray toolMessages = new JSONArray();
                JSONArray imageMessages = new JSONArray();
                for (int i = 0; i < total; i += 1) {
                    ToolPrep prep = preps.get(i);
                    ToolExecResult result = results[i];
                    if (result == null) continue;
                    if (result.error == null) {
                        if ("open_video".equals(prep.call.name) && result.state != null) {
                            merged.openedBvid = result.state.openedBvid;
                            merged.openedTitle = result.state.openedTitle;
                            merged.openedAid = result.state.openedAid;
                            merged.openedCid = result.state.openedCid;
                            merged.openedDurationS = result.state.openedDurationS;
                            merged.openedUpName = result.state.openedUpName;
                            merged.openedUpMid = result.state.openedUpMid;
                            merged.openedCues = new ArrayList<>(result.state.openedCues);
                        }
                        if ("watch_clip".equals(prep.call.name) && result.state != null
                            && result.state.clipCount > baseState.clipCount) {
                            clipsAdded += 1;
                        }
                        toolMessages.put(new JSONObject().put("role", "tool")
                            .put("tool_call_id", prep.call.id)
                            .put("content", AgentModels.clip(result.outcome.content, 30000)));
                        if (result.outcome.images != null && !result.outcome.images.isEmpty()) {
                            JSONArray parts = new JSONArray();
                            parts.put(new JSONObject().put("type", "text").put("text",
                                prep.label + " 的画面拼图（" + result.outcome.images.size()
                                    + " 张，按时间顺序，左上角是时间戳）。"));
                            for (AgentModels.ImageRef image : result.outcome.images) {
                                File file = store.imageFile(chat.id, image);
                                if (file == null || !file.exists()) continue;
                                try {
                                    byte[] bytes = readFileBytes(file);
                                    String dataUrl = "data:image/jpeg;base64,"
                                        + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP);
                                    parts.put(new JSONObject().put("type", "image_url").put("image_url",
                                        new JSONObject().put("url", dataUrl).put("detail", "high")));
                                } catch (Throwable ignored) {
                                }
                            }
                            if (parts.length() > 1) {
                                imageMessages.put(new JSONObject().put("role", "user").put("content", parts));
                            }
                        }
                    } else {
                        try {
                            toolMessages.put(new JSONObject().put("role", "tool")
                                .put("tool_call_id", prep.call.id)
                                .put("content", AgentModels.pretty(new JSONObject().put("error", messageOf(result.error)))));
                        } catch (Throwable ignored) {
                        }
                    }
                }
                merged.clipCount = baseState.clipCount + clipsAdded;
                synchronized (lock) {
                    mergeToolState(chat, merged);
                    for (int i = 0; i < toolMessages.length(); i += 1) {
                        chat.messages.put(toolMessages.opt(i));
                    }
                    for (int i = 0; i < imageMessages.length(); i += 1) {
                        chat.messages.put(imageMessages.opt(i));
                    }
                    chat.updatedAt = System.currentTimeMillis() / 1000L;
                }
                store.save(chat);
                notifyChanged();
                if (cancel.get()) throw new AgentLlm.CancelledException("已取消");
            }
        } catch (AgentLlm.CancelledException cancelled) {
            synchronized (lock) {
                for (int i = 0; i < chat.steps.size(); i += 1) {
                    AgentModels.Step step = chat.steps.get(i);
                    if (step != null && "running".equals(step.state)) {
                        AgentModels.Step upd = step.copy();
                        upd.state = "skipped";
                        if ("thinking".equals(upd.kind) || "assistant".equals(upd.kind)) {
                            upd.detail = "已取消";
                        }
                        chat.steps.set(i, upd);
                    }
                }
                chat.state = "idle";
                chat.note = "已停止。";
            }
            notifyChanged();
            store.save(chat);
        } catch (Throwable error) {
            String message = messageOf(error);
            synchronized (lock) {
                for (int i = 0; i < chat.steps.size(); i += 1) {
                    AgentModels.Step step = chat.steps.get(i);
                    if (step != null && "running".equals(step.state)) {
                        AgentModels.Step upd = step.copy();
                        upd.state = "failed";
                        chat.steps.set(i, upd);
                    }
                }
                AgentModels.Step row = new AgentModels.Step();
                row.id = AgentModels.nextId("error");
                row.at = System.currentTimeMillis();
                row.kind = "error";
                row.title = "运行出错";
                row.state = "failed";
                row.detail = AgentModels.clip(message, 240);
                row.thinking = message;
                row.tool = "deepseek";
                chat.steps.add(row);
                chat.state = "error";
                chat.note = message;
            }
            notifyChanged();
            store.save(chat);
        } finally {
            synchronized (lock) {
                busy = false;
                chat.busy = false;
                cancelFlag = null;
                askHandle = null;
            }
            notifyChanged();
        }
    }

    private AgentModels.ToolOutcome executeToolWithRetry(AgentModels.Chat chat, ToolPrep prep,
                                                         AtomicBoolean cancel, AgentModels.ToolState baseState)
        throws Exception {
        int attempts = AgentToolkit.isRetryable(prep.call.name) ? 3 : 1;
        int retried = 0;
        Exception last = null;
        for (int attempt = 0; attempt < attempts; attempt += 1) {
            if (cancel.get()) throw new AgentLlm.CancelledException("已取消");
            try {
                JSONObject args = AgentToolkit.parseArgs(prep.call.arguments);
                return toolkit.execute(prep.call.name, args, prep.state, chat);
            } catch (Exception error) {
                if (isCancelledError(error)) throw error;
                if (attempt + 1 >= attempts || cancel.get()) {
                    if (retried > 0) {
                        throw new Exception(messageOf(error) + "（已自动重试 " + retried + " 次）", error);
                    }
                    throw error;
                }
                retried += 1;
                String detail = AgentModels.clip(messageOf(error), 220);
                AgentModels.Step retry = new AgentModels.Step();
                retry.id = AgentModels.nextId("retry");
                retry.at = System.currentTimeMillis();
                retry.kind = "thinking";
                retry.title = "工具重试";
                retry.meta = prep.call.name;
                retry.state = "ok";
                retry.detail = detail;
                retry.thinking = AgentModels.clip(messageOf(error), 2000);
                retry.tool = "retry";
                synchronized (lock) {
                    chat.steps.add(retry);
                    chat.note = "工具 " + prep.label + " 调用失败，正在重试（" + retried + "/"
                        + (attempts - 1) + "）…";
                }
                notifyChanged();
                Thread.sleep(450L * (attempt + 1));
                last = error;
            }
        }
        throw last == null ? new Exception("工具调用失败") : last;
    }

    private static byte[] readFileBytes(File file) throws Exception {
        try (java.io.FileInputStream in = new java.io.FileInputStream(file)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) >= 0) out.write(buffer, 0, read);
            return out.toByteArray();
        }
    }
}
