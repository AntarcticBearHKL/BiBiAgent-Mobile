package com.biibiagent.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/** Persistence for Agent chats (SQLite backend) plus images, knowledge and work dirs. */
final class AgentStore {
    private final Context context;
    private final File root;
    private final File chatsFile;
    private final List<AgentModels.Chat> chats = new ArrayList<>();
    private String currentId = "";
    private boolean loaded;

    private final AgentChatDb db;
    private final ExecutorService dbWriter;
    private final Object syncLock = new Object();
    private final Map<String, PendingSync> pendingSyncs = new LinkedHashMap<>();
    private boolean syncScheduled;

    private static final class PendingSync {
        final AgentModels.Chat snapshot;
        final boolean includeMessages;
        final boolean includeBundle;

        PendingSync(AgentModels.Chat snapshot, boolean includeMessages, boolean includeBundle) {
            this.snapshot = snapshot;
            this.includeMessages = includeMessages;
            this.includeBundle = includeBundle;
        }
    }

    private static AgentStore shared;

    static synchronized AgentStore get(Context context) {
        if (shared == null) shared = new AgentStore(context);
        return shared;
    }

    AgentStore(Context context) {
        this.context = context.getApplicationContext();
        this.root = new File(this.context.getFilesDir(), "agent");
        this.chatsFile = new File(root, "chats.json");
        this.db = new AgentChatDb(this.context);
        this.dbWriter = Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable task) {
                Thread t = new Thread(task, "biibiagent-agent-db");
                t.setDaemon(true);
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                return t;
            }
        });
    }

    // ---------------------------------------------------------------- load

    synchronized void load() {
        if (loaded) return;
        loaded = true;
        chats.clear();
        currentId = "";
        List<AgentModels.Chat> fromDb = db.loadChatsLite();
        if (!fromDb.isEmpty()) {
            chats.addAll(fromDb);
            sortChats();
            String savedCurrent = db.readCurrent();
            AgentModels.Chat savedChat = findChat(savedCurrent);
            if (savedChat != null && !isHiddenDraftChat(savedChat)) {
                currentId = savedCurrent;
            }
            return;
        }
        // One-time migration of the legacy JSON store into SQLite.
        if (!chatsFile.exists()) {
            currentId = db.readCurrent();
            return;
        }
        try {
            String raw = readText(chatsFile);
            JSONObject json = new JSONObject(raw);
            currentId = json.optString("current", "");
            JSONArray array = json.optJSONArray("chats");
            if (array != null) {
                for (int i = 0; i < array.length(); i += 1) {
                    JSONObject obj = array.optJSONObject(i);
                    AgentModels.Chat chat = parseChat(obj);
                    if (chat != null && !chat.id.isEmpty()) chats.add(chat);
                }
            }
            sortChats();
            for (AgentModels.Chat chat : chats) {
                db.syncSnapshot(snapshotForDb(chat, true, true), true, true);
            }
            db.setCurrent(currentId);
        } catch (Throwable ignored) {
            chats.clear();
            currentId = "";
        }
    }

    private AgentModels.Chat findChat(String id) {
        if (id == null) return null;
        for (AgentModels.Chat chat : chats) {
            if (chat.id != null && chat.id.equals(id)) return chat;
        }
        return null;
    }

    static AgentModels.Chat snapshotForDb(AgentModels.Chat src, boolean includeMessages, boolean includeBundle) {
        if (src == null) return null;
        AgentModels.Chat out = new AgentModels.Chat();
        out.id = src.id;
        out.title = src.title;
        out.model = src.model;
        out.systemPrompt = src.systemPrompt;
        out.note = src.note;
        out.state = src.state;
        out.createdAt = src.createdAt;
        out.updatedAt = src.updatedAt;
        out.tokensIn = src.tokensIn;
        out.tokensOut = src.tokensOut;
        out.tokensCached = src.tokensCached;
        out.costCny = src.costCny;
        out.modelMs = src.modelMs;
        out.openedBvid = src.openedBvid;
        out.openedTitle = src.openedTitle;
        out.clipCount = src.clipCount;
        out.busy = src.busy;
        if (includeMessages) {
            try {
                out.messages = src.messages == null ? new JSONArray() : new JSONArray(src.messages.toString());
            } catch (Throwable ignored) {
                out.messages = new JSONArray();
            }
        } else {
            out.messages = null;
        }
        out.sidebarBundle = includeBundle ? src.sidebarBundle : null;
        List<AgentModels.Step> steps = new ArrayList<>();
        if (src.steps != null) {
            for (AgentModels.Step step : src.steps) {
                if (step != null) steps.add(step.copy());
            }
        }
        out.steps = steps;
        out.detailsLoaded = src.detailsLoaded;
        return out;
    }

    /** Load messages/sidebar bundle/steps for one chat the first time they are needed. */
    synchronized boolean ensureDetails(AgentModels.Chat chat) {
        if (chat == null) return false;
        if (chat.detailsLoaded) return true;
        return db.loadChatDetails(chat);
    }

    // ---------------------------------------------------------------- db writer

    void enqueueSnapshot(AgentModels.Chat snapshot, boolean includeMessages, boolean includeBundle) {
        if (snapshot == null || snapshot.id == null || snapshot.id.isEmpty()) return;
        synchronized (syncLock) {
            pendingSyncs.put(snapshot.id, new PendingSync(snapshot, includeMessages, includeBundle));
            if (!syncScheduled) {
                syncScheduled = true;
                try {
                    dbWriter.execute(new Runnable() {
                        @Override
                        public void run() {
                            drainSyncQueue();
                        }
                    });
                } catch (Throwable ignored) {
                    syncScheduled = false;
                }
            }
        }
    }

    private void drainSyncQueue() {
        Map<String, PendingSync> batch;
        synchronized (syncLock) {
            batch = new LinkedHashMap<>(pendingSyncs);
            pendingSyncs.clear();
        }
        for (PendingSync task : batch.values()) {
            try {
                db.syncSnapshot(task.snapshot, task.includeMessages, task.includeBundle);
            } catch (Throwable ignored) {
            }
        }
        synchronized (syncLock) {
            syncScheduled = false;
            if (!pendingSyncs.isEmpty()) {
                syncScheduled = true;
                try {
                    dbWriter.execute(new Runnable() {
                        @Override
                        public void run() {
                            drainSyncQueue();
                        }
                    });
                } catch (Throwable ignored) {
                    syncScheduled = false;
                }
            }
        }
    }

    JSONObject pollCurrentChat(String knownChatId, long sinceRev) {
        return db.pollCurrent(knownChatId, sinceRev);
    }

    synchronized boolean hasChat(String id) {
        return findChat(id) != null;
    }

    private static AgentModels.Chat parseChat(JSONObject obj) {
        if (obj == null) return null;
        AgentModels.Chat chat = new AgentModels.Chat();
        chat.id = obj.optString("id", "");
        chat.title = obj.optString("title", "");
        chat.model = obj.optString("model", "");
        chat.systemPrompt = obj.optString("system_prompt", "");
        chat.createdAt = obj.optLong("created_at", 0);
        chat.updatedAt = obj.optLong("updated_at", 0);
        chat.tokensIn = obj.optLong("tokens_in", 0);
        chat.tokensOut = obj.optLong("tokens_out", 0);
        chat.tokensCached = obj.optLong("tokens_cached", 0);
        chat.costCny = obj.optDouble("cost_cny", 0);
        chat.modelMs = obj.optLong("model_ms", 0);
        chat.openedBvid = obj.optString("opened_bvid", "");
        chat.openedTitle = obj.optString("opened_title", "");
        chat.clipCount = obj.optInt("clip_count", 0);
        chat.messages = obj.optJSONArray("messages");
        chat.messages = chat.messages == null ? new JSONArray() : chat.messages;
        chat.sidebarBundle = obj.optJSONObject("sidebar_bundle");
        JSONArray steps = obj.optJSONArray("steps");
        if (steps != null) {
            for (int i = 0; i < steps.length(); i += 1) {
                JSONObject row = steps.optJSONObject(i);
                if (row != null) chat.steps.add(AgentModels.Step.fromJson(row));
            }
        }
        chat.state = "idle";
        chat.note = "等你说话。";
        return chat;
    }

    private static JSONObject chatJson(AgentModels.Chat chat) {
        JSONObject out = new JSONObject();
        try {
            out.put("id", chat.id);
            out.put("title", chat.title);
            out.put("model", chat.model);
            out.put("system_prompt", chat.systemPrompt);
            out.put("created_at", chat.createdAt);
            out.put("updated_at", chat.updatedAt);
            out.put("tokens_in", chat.tokensIn);
            out.put("tokens_out", chat.tokensOut);
            out.put("tokens_cached", chat.tokensCached);
            out.put("cost_cny", chat.costCny);
            out.put("model_ms", chat.modelMs);
            out.put("opened_bvid", chat.openedBvid);
            out.put("opened_title", chat.openedTitle);
            out.put("clip_count", chat.clipCount);
            JSONArray messages = new JSONArray();
            if (chat.messages != null) {
                for (int i = 0; i < chat.messages.length(); i += 1) {
                    Object item = chat.messages.opt(i);
                    if (item instanceof JSONObject) {
                        JSONObject copy = new JSONObject(item.toString());
                        redactMessage(copy);
                        messages.put(copy);
                    }
                }
            }
            out.put("messages", messages);
            JSONArray steps = new JSONArray();
            if (chat.steps != null) {
                for (AgentModels.Step step : chat.steps) {
                    if (step != null) steps.put(step.toJson());
                }
            }
            out.put("steps", steps);
            if (chat.sidebarBundle != null) {
                out.put("sidebar_bundle", new JSONObject(chat.sidebarBundle.toString()));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** Replace base64 image data URLs inside persisted API messages with a short marker. */
    static void redactMessage(JSONObject message) {
        if (message == null) return;
        if ("user".equals(message.optString("role", ""))) {
            Object content = message.opt("content");
            if (content instanceof JSONArray) {
                try {
                    message.put("content", "[之前看过的画面拼图已从上下文移除；需要时重新请求分段画面。]");
                } catch (Throwable ignored) {
                }
            }
        }
    }

    // ---------------------------------------------------------------- chats

    synchronized void save(AgentModels.Chat chat) {
        if (chat == null || chat.id.isEmpty()) return;
        if (!chat.detailsLoaded) ensureDetails(chat);
        long now = System.currentTimeMillis() / 1000L;
        if (chat.createdAt <= 0) chat.createdAt = now;
        chat.updatedAt = now;
        boolean replaced = false;
        for (int i = 0; i < chats.size(); i += 1) {
            if (chat.id.equals(chats.get(i).id)) {
                chats.set(i, chat);
                replaced = true;
                break;
            }
        }
        if (!replaced) chats.add(chat);
        sortChats();
        currentId = chat.id;
        enqueueSnapshot(snapshotForDb(chat, true, true), true, true);
        final String activeId = currentId;
        try {
            dbWriter.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        db.setCurrent(activeId);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    /** Persist a chat updated by the AI sidebar without hijacking the active chat slot. */
    synchronized void saveFromSidebar(AgentModels.Chat chat) {
        if (chat == null || chat.id.isEmpty()) return;
        if (!chat.detailsLoaded) ensureDetails(chat);
        long now = System.currentTimeMillis() / 1000L;
        if (chat.createdAt <= 0) chat.createdAt = now;
        chat.updatedAt = now;
        boolean replaced = false;
        for (int i = 0; i < chats.size(); i += 1) {
            if (chat.id.equals(chats.get(i).id)) {
                chats.set(i, chat);
                replaced = true;
                break;
            }
        }
        if (!replaced) chats.add(chat);
        sortChats();
        enqueueSnapshot(snapshotForDb(chat, true, true), true, true);
    }

    synchronized void setCurrent(String id) {
        currentId = id == null ? "" : id;
        final String value = currentId;
        try {
            dbWriter.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        db.setCurrent(value);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    synchronized void delete(String id) {
        if (id == null || id.isEmpty()) return;
        AgentModels.Chat found = null;
        for (int i = 0; i < chats.size(); i += 1) {
            if (id.equals(chats.get(i).id)) {
                found = chats.remove(i);
                break;
            }
        }
        if (id.equals(currentId)) {
            currentId = chats.isEmpty() ? "" : chats.get(0).id;
        }
        final String nextCurrent = currentId;
        synchronized (syncLock) {
            pendingSyncs.remove(id);
        }
        try {
            dbWriter.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        db.deleteChat(id);
                        db.setCurrent(nextCurrent);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
        deleteTree(imageDir(id));
        deleteTree(workDir(id));
        if (found != null) found.busy = false;
    }

    private static String sidebarBvid(AgentModels.Chat chat) {
        if (chat == null || chat.id == null || !chat.id.startsWith("sidebar-")) return "";
        String bvid = chat.openedBvid == null ? "" : chat.openedBvid.trim();
        if (bvid.isEmpty()) {
            bvid = chat.id.substring("sidebar-".length());
            if (bvid.endsWith("-initial")) bvid = bvid.substring(0, bvid.length() - "-initial".length());
        }
        return bvid;
    }

    /**
     * Remove conversations whose last update predates [cutoffSec] and clean their
     * DB rows, images, workspaces and sidebar bundle cache.
     */
    List<AgentModels.Chat> pruneExpired(long cutoffSec) {
        List<AgentModels.Chat> removed = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        Set<String> survivingBvids = new HashSet<>();
        String nextCurrent;
        synchronized (this) {
            for (int i = chats.size() - 1; i >= 0; i -= 1) {
                AgentModels.Chat chat = chats.get(i);
                if (chat == null) {
                    chats.remove(i);
                    continue;
                }
                long stamp = Math.max(chat.updatedAt, chat.createdAt);
                if (stamp > 0 && stamp < cutoffSec) {
                    chats.remove(i);
                    removed.add(chat);
                    if (chat.id != null && !chat.id.isEmpty()) ids.add(chat.id);
                }
            }
            if (removed.isEmpty()) return removed;
            for (AgentModels.Chat chat : chats) {
                String bvid = sidebarBvid(chat);
                if (!bvid.isEmpty()) survivingBvids.add(bvid);
            }
            synchronized (syncLock) {
                for (String id : ids) pendingSyncs.remove(id);
            }
            for (AgentModels.Chat chat : removed) {
                if (chat.id != null && chat.id.equals(currentId)) {
                    currentId = chats.isEmpty() ? "" : chats.get(0).id;
                    break;
                }
            }
            nextCurrent = currentId;
        }
        try {
            db.deleteChats(ids, nextCurrent);
            db.compactIfNeeded();
        } catch (Throwable ignored) {
        }
        for (AgentModels.Chat chat : removed) {
            if (chat.id == null || chat.id.isEmpty()) continue;
            deleteTree(new File(new File(root, "images"), safeName(chat.id)));
            deleteTree(new File(new File(root, "workspace"), safeName(chat.id)));
            String bvid = sidebarBvid(chat);
            if (!bvid.isEmpty() && !survivingBvids.contains(bvid)) {
                File bundle = new File(new File(context.getFilesDir(), "ai_sidebar"),
                    SidebarAiService.safeId(bvid) + ".json");
                //noinspection ResultOfMethodCallIgnored
                bundle.delete();
            }
        }
        return removed;
    }

    synchronized void clear() {
        List<String> ids = new ArrayList<>();
        for (AgentModels.Chat chat : chats) ids.add(chat.id);
        chats.clear();
        currentId = "";
        synchronized (syncLock) {
            pendingSyncs.clear();
        }
        try {
            dbWriter.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        db.clearChats();
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
        for (String id : ids) {
            deleteTree(imageDir(id));
            deleteTree(workDir(id));
        }
    }

    synchronized String currentId() {
        return currentId;
    }

    synchronized List<AgentModels.Chat> chats() {
        List<AgentModels.Chat> copy = new ArrayList<>();
        for (AgentModels.Chat chat : chats) {
            if (!isHiddenDraftChat(chat)) copy.add(chat.copyMeta());
        }
        return copy;
    }

    synchronized int chatCount() {
        int count = 0;
        for (int i = 0; i < chats.size(); i += 1) {
            if (!isHiddenDraftChat(chats.get(i))) count += 1;
        }
        return count;
    }

    synchronized int chatCount(boolean videoOnly) {
        int count = 0;
        for (int i = 0; i < chats.size(); i += 1) {
            AgentModels.Chat chat = chats.get(i);
            if (isHiddenDraftChat(chat)) continue;
            if (isVideoChat(chat) == videoOnly) count += 1;
        }
        return count;
    }

    /** Copy only one page of chat metadata for the lazily loaded history drawer. */
    synchronized List<AgentModels.Chat> chatsPage(int offset, int limit) {
        return chatsPage(offset, limit, false, false);
    }

    /** Copy one page of either video conversations or manually created chats. */
    synchronized List<AgentModels.Chat> chatsPage(int offset, int limit, boolean videoOnly) {
        return chatsPage(offset, limit, videoOnly, true);
    }

    private List<AgentModels.Chat> chatsPage(int offset, int limit, boolean videoOnly, boolean filter) {
        List<AgentModels.Chat> page = new ArrayList<>();
        if (limit <= 0) return page;
        synchronized (this) {
            int start = Math.max(0, offset);
            int seen = 0;
            for (int i = 0; i < chats.size() && page.size() < limit; i += 1) {
                AgentModels.Chat chat = chats.get(i);
                if (isHiddenDraftChat(chat)) continue;
                if (filter && isVideoChat(chat) != videoOnly) continue;
                if (seen >= start) page.add(chat);
                seen += 1;
            }
        }
        for (AgentModels.Chat chat : page) ensureDetails(chat);
        List<AgentModels.Chat> copy = new ArrayList<>(page.size());
        synchronized (this) {
            for (AgentModels.Chat chat : page) copy.add(chat.copyMeta());
        }
        return copy;
    }

    private static boolean isVideoChat(AgentModels.Chat chat) {
        return chat != null && chat.id != null && chat.id.startsWith("sidebar-");
    }

    static boolean isHiddenDraftChat(AgentModels.Chat chat) {
        return chat != null && chat.id != null && chat.id.startsWith("sidebar-") && chat.id.endsWith("-initial");
    }

    /** Metadata-only lookup that never touches the large transcript/bundle columns. */
    synchronized AgentModels.Chat getMeta(String id) {
        for (AgentModels.Chat chat : chats) {
            if (chat != null && chat.id != null && chat.id.equals(id)) return chat;
        }
        return null;
    }

    /** Fetch a chat and lazily load its transcript/bundle/steps when first accessed. */
    AgentModels.Chat get(String id) {
        AgentModels.Chat chat;
        synchronized (this) {
            chat = findChat(id);
        }
        if (chat == null) return null;
        ensureDetails(chat);
        return chat;
    }

    /** Thread-safe copy for polling UIs (keeps the persisted bundle reference; steps are copied). */
    AgentModels.Chat copyChatForUi(String id) {
        if (id == null || id.isEmpty()) return null;
        AgentModels.Chat src;
        synchronized (this) {
            src = findChat(id);
        }
        if (src == null) return null;
        ensureDetails(src);
        synchronized (this) {
            return snapshotForDb(src, false, true);
        }
    }

    private void sortChats() {
        Collections.sort(chats, new Comparator<AgentModels.Chat>() {
            @Override
            public int compare(AgentModels.Chat a, AgentModels.Chat b) {
                int byTime = Long.compare(b.updatedAt, a.updatedAt);
                return byTime != 0 ? byTime : Long.compare(b.createdAt, a.createdAt);
            }
        });
    }

    // ------------------------------------------------------------ directories

    synchronized File workDir(String chatId) {
        File dir = new File(new File(root, "workspace"), safeName(chatId));
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    synchronized File imageDir(String chatId) {
        File dir = new File(new File(root, "images"), safeName(chatId));
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    /** Decode a stored data path or relative image key back to an existing file. */
    File imageFile(String chatId, AgentModels.ImageRef ref) {
        if (ref == null) return null;
        if (ref.path != null && !ref.path.isEmpty()) {
            File direct = new File(ref.path);
            if (direct.exists()) return direct;
        }
        if (ref.key != null && !ref.key.isEmpty()) {
            return new File(imageDir(chatId), safeName(ref.key) + ".jpg");
        }
        return null;
    }

    private static String safeName(String value) {
        if (value == null || value.isEmpty()) return "chat";
        return value.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    // ------------------------------------------------------------- knowledge

    private File knowledgeFile(String scope) {
        return new File(root, "video".equals(scope) ? "video-knowledge.json" : "profile-knowledge.json");
    }

    synchronized JSONObject knowledge(String scope) {
        JSONObject out = new JSONObject();
        File file = knowledgeFile(scope);
        if (!file.exists()) return out;
        try {
            JSONObject raw = new JSONObject(readText(file));
            JSONArray items = raw.optJSONArray("items");
            if (items != null) {
                for (int i = 0; i < items.length(); i += 1) {
                    JSONObject item = items.optJSONObject(i);
                    if (item == null) continue;
                    String key = item.optString("key", "");
                    if (!key.isEmpty()) out.put(key, item.opt("value"));
                }
            } else {
                JSONArray keys = raw.names();
                if (keys != null) {
                    for (int i = 0; i < keys.length(); i += 1) {
                        String key = keys.optString(i, "");
                        if (!key.isEmpty()) out.put(key, raw.opt(key));
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    synchronized JSONObject knowledgeAdd(String scope, String key, String value) throws Exception {
        JSONObject map = knowledge(scope);
        if (map.has(key)) throw new IllegalStateException(scopeLabel(scope) + "里已经有 key「" + key + "」");
        map.put(key, value);
        saveKnowledge(scope, map);
        return new JSONObject().put("key", key).put("value", value);
    }

    synchronized JSONObject knowledgeUpdate(String scope, String key, String value) throws Exception {
        JSONObject map = knowledge(scope);
        if (!map.has(key)) throw new IllegalStateException(scopeLabel(scope) + "里没有 key「" + key + "」");
        map.put(key, value);
        saveKnowledge(scope, map);
        return new JSONObject().put("key", key).put("value", value);
    }

    synchronized JSONObject knowledgeDelete(String scope, String key) throws Exception {
        JSONObject map = knowledge(scope);
        if (!map.has(key)) throw new IllegalStateException(scopeLabel(scope) + "里没有 key「" + key + "」");
        map.remove(key);
        saveKnowledge(scope, map);
        return new JSONObject().put("key", key);
    }

    private void saveKnowledge(String scope, JSONObject map) throws Exception {
        if (!root.exists()) root.mkdirs();
        JSONArray items = new JSONArray();
        JSONArray keys = map.names();
        if (keys != null) {
            for (int i = 0; i < keys.length(); i += 1) {
                String key = keys.optString(i, "");
                if (key.isEmpty()) continue;
                Object value = map.opt(key);
                if (value == null) continue;
                items.put(new JSONObject().put("key", key).put("value", value));
            }
        }
        JSONObject file = new JSONObject();
        file.put("items", items);
        writeText(knowledgeFile(scope), file.toString());
    }

    static String scopeLabel(String scope) {
        return "video".equals(scope) ? "视频知识库" : "用户 Profile 知识库";
    }

    // --------------------------------------------------------------- file io

    static String readText(File file) throws Exception {
        try (InputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) >= 0) out.write(buffer, 0, read);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    static void writeText(File file, String text) throws Exception {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        File temp = new File(file.getAbsolutePath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temp)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
        if (!temp.renameTo(file)) {
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(text.getBytes(StandardCharsets.UTF_8));
            }
            //noinspection ResultOfMethodCallIgnored
            temp.delete();
        }
    }

    static void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) deleteTree(child);
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}
