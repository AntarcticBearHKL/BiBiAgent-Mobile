package com.biibiagent.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * SQLite store for the conversation backend. The backend writes chat meta and
 * transcript rows with monotonically increasing per-chat revisions; the chat UI
 * is a pure frontend that polls {@link #pollCurrent(String, long)} and paints
 * only the rows that changed.
 */
final class AgentChatDb extends SQLiteOpenHelper {
    private static final String DB_NAME = "agent_chat.db";
    private static final int DB_VERSION = 1;

    private static final String CHAT_COLUMNS =
        "chat_id, rev, title, model, system_prompt, note, state, created_at, updated_at, " +
        "tokens_in, tokens_out, tokens_cached, cost_cny, model_ms, opened_bvid, opened_title, " +
        "clip_count, busy, messages, sidebar_bundle";

    // Writer-side caches so each flush only touches changed rows/meta.
    private final Map<String, Map<String, String>> stepCache = new HashMap<>();
    private final Map<String, List<String>> orderCache = new HashMap<>();
    private final Map<String, Long> revCache = new HashMap<>();
    private final Map<String, String> metaCache = new HashMap<>();
    private final Map<String, String> messagesCache = new HashMap<>();
    private final Map<String, String> bundleCache = new HashMap<>();

    AgentChatDb(Context context) {
        super(context.getApplicationContext(), DB_NAME, null, DB_VERSION);
        setWriteAheadLoggingEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS chats (" +
            "chat_id TEXT PRIMARY KEY, rev INTEGER NOT NULL DEFAULT 0, " +
            "title TEXT NOT NULL DEFAULT '', model TEXT NOT NULL DEFAULT '', " +
            "system_prompt TEXT NOT NULL DEFAULT '', note TEXT NOT NULL DEFAULT '', " +
            "state TEXT NOT NULL DEFAULT 'idle', created_at INTEGER NOT NULL DEFAULT 0, " +
            "updated_at INTEGER NOT NULL DEFAULT 0, tokens_in INTEGER NOT NULL DEFAULT 0, " +
            "tokens_out INTEGER NOT NULL DEFAULT 0, tokens_cached INTEGER NOT NULL DEFAULT 0, " +
            "cost_cny REAL NOT NULL DEFAULT 0, model_ms INTEGER NOT NULL DEFAULT 0, " +
            "opened_bvid TEXT NOT NULL DEFAULT '', opened_title TEXT NOT NULL DEFAULT '', " +
            "clip_count INTEGER NOT NULL DEFAULT 0, busy INTEGER NOT NULL DEFAULT 0, " +
            "messages TEXT NOT NULL DEFAULT '[]', sidebar_bundle TEXT)");
        db.execSQL("CREATE TABLE IF NOT EXISTS chat_steps (" +
            "chat_id TEXT NOT NULL, step_id TEXT NOT NULL, ord INTEGER NOT NULL DEFAULT 0, " +
            "rev INTEGER NOT NULL DEFAULT 0, payload TEXT NOT NULL, " +
            "PRIMARY KEY (chat_id, step_id))");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_chat_steps_chat_ord ON chat_steps(chat_id, ord)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_chat_steps_chat_rev ON chat_steps(chat_id, rev)");
        db.execSQL("CREATE TABLE IF NOT EXISTS chat_deletes (" +
            "chat_id TEXT NOT NULL, step_id TEXT NOT NULL, rev INTEGER NOT NULL, " +
            "PRIMARY KEY (chat_id, step_id, rev))");
        db.execSQL("CREATE TABLE IF NOT EXISTS app_state (k TEXT PRIMARY KEY, v TEXT NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
    }

    private static JSONObject metaJson(AgentModels.Chat chat) {
        JSONObject meta = new JSONObject();
        try {
            meta.put("title", nullToEmpty(chat.title));
            meta.put("model", nullToEmpty(chat.model));
            meta.put("system_prompt", nullToEmpty(chat.systemPrompt));
            meta.put("note", nullToEmpty(chat.note));
            meta.put("state", nullToEmpty(chat.state, "idle"));
            meta.put("created_at", chat.createdAt);
            meta.put("updated_at", chat.updatedAt);
            meta.put("tokens_in", chat.tokensIn);
            meta.put("tokens_out", chat.tokensOut);
            meta.put("tokens_cached", chat.tokensCached);
            meta.put("cost_cny", chat.costCny);
            meta.put("model_ms", chat.modelMs);
            meta.put("opened_bvid", nullToEmpty(chat.openedBvid));
            meta.put("opened_title", nullToEmpty(chat.openedTitle));
            meta.put("clip_count", chat.clipCount);
            meta.put("busy", chat.busy ? 1 : 0);
        } catch (Throwable ignored) {
        }
        return meta;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String nullToEmpty(String value, String fallback) {
        return value == null || value.isEmpty() ? fallback : value;
    }

    private static JSONObject cursorMeta(Cursor c) {
        JSONObject meta = new JSONObject();
        try {
            meta.put("title", c.getString(c.getColumnIndexOrThrow("title")));
            meta.put("model", c.getString(c.getColumnIndexOrThrow("model")));
            meta.put("system_prompt", c.getString(c.getColumnIndexOrThrow("system_prompt")));
            meta.put("note", c.getString(c.getColumnIndexOrThrow("note")));
            meta.put("state", c.getString(c.getColumnIndexOrThrow("state")));
            meta.put("created_at", c.getLong(c.getColumnIndexOrThrow("created_at")));
            meta.put("updated_at", c.getLong(c.getColumnIndexOrThrow("updated_at")));
            meta.put("tokens_in", c.getLong(c.getColumnIndexOrThrow("tokens_in")));
            meta.put("tokens_out", c.getLong(c.getColumnIndexOrThrow("tokens_out")));
            meta.put("tokens_cached", c.getLong(c.getColumnIndexOrThrow("tokens_cached")));
            meta.put("cost_cny", c.getDouble(c.getColumnIndexOrThrow("cost_cny")));
            meta.put("model_ms", c.getLong(c.getColumnIndexOrThrow("model_ms")));
            meta.put("opened_bvid", c.getString(c.getColumnIndexOrThrow("opened_bvid")));
            meta.put("opened_title", c.getString(c.getColumnIndexOrThrow("opened_title")));
            meta.put("clip_count", c.getInt(c.getColumnIndexOrThrow("clip_count")));
            meta.put("busy", c.getInt(c.getColumnIndexOrThrow("busy")));
        } catch (Throwable ignored) {
        }
        return meta;
    }

    private static String stepPayload(AgentModels.Step step) {
        if (step == null) return "{}";
        return step.toJson().toString();
    }

    private void ensureCacheLocked(SQLiteDatabase db, String chatId) {
        if (orderCache.containsKey(chatId)) return;
        Map<String, String> steps = new LinkedHashMap<>();
        List<String> order = new ArrayList<>();
        long rev = 0;
        String meta = "{}";
        String messages = "[]";
        String bundle = "";
        try (Cursor c = db.query("chats", new String[]{"rev", "title", "model", "system_prompt", "note",
                "state", "created_at", "updated_at", "tokens_in", "tokens_out", "tokens_cached",
                "cost_cny", "model_ms", "opened_bvid", "opened_title", "clip_count", "busy",
                "messages", "sidebar_bundle"},
            "chat_id=?", new String[]{chatId}, null, null, null)) {
            if (c.moveToFirst()) {
                rev = c.getLong(c.getColumnIndexOrThrow("rev"));
                meta = cursorMeta(c).toString();
                messages = nullToEmpty(c.getString(c.getColumnIndexOrThrow("messages")), "[]");
                bundle = nullToEmpty(c.getString(c.getColumnIndexOrThrow("sidebar_bundle")), "");
            }
        } catch (Throwable ignored) {
        }
        try (Cursor c = db.query("chat_steps", new String[]{"step_id", "payload"},
            "chat_id=?", new String[]{chatId}, null, null, "ord ASC, step_id ASC")) {
            while (c.moveToNext()) {
                String id = c.getString(0);
                String payload = c.getString(1);
                if (id == null || id.isEmpty()) continue;
                steps.put(id, payload);
                order.add(id);
            }
        } catch (Throwable ignored) {
        }
        stepCache.put(chatId, steps);
        orderCache.put(chatId, order);
        revCache.put(chatId, rev);
        metaCache.put(chatId, meta);
        messagesCache.put(chatId, messages);
        bundleCache.put(chatId, bundle);
    }

    /**
     * Diff one backend snapshot into SQLite. Only changed transcript rows and
     * metadata are written; the per-chat revision advances so pollers can fetch
     * exactly the changed rows.
     */
    synchronized boolean syncSnapshot(AgentModels.Chat snapshot, boolean includeMessages, boolean includeBundle) {
        if (snapshot == null || snapshot.id == null || snapshot.id.isEmpty()) return false;
        String chatId = snapshot.id;
        SQLiteDatabase db = getWritableDatabase();
        ensureCacheLocked(db, chatId);

        Map<String, String> oldSteps = stepCache.get(chatId);
        if (oldSteps == null) oldSteps = new LinkedHashMap<>();
        Map<String, String> curSteps = new LinkedHashMap<>();
        List<String> curOrder = new ArrayList<>();
        if (snapshot.steps != null) {
            for (int i = 0; i < snapshot.steps.size(); i += 1) {
                AgentModels.Step step = snapshot.steps.get(i);
                if (step == null) continue;
                String id = step.id == null || step.id.isEmpty() ? "step-" + i : step.id;
                curSteps.put(id, stepPayload(step));
                curOrder.add(id);
            }
        }
        String curMeta = metaJson(snapshot).toString();
        String curMessages = includeMessages && snapshot.messages != null
            ? snapshot.messages.toString() : messagesCache.get(chatId);
        if (curMessages == null) curMessages = "[]";
        String curBundle;
        if (includeBundle) {
            curBundle = snapshot.sidebarBundle == null ? "" : snapshot.sidebarBundle.toString();
        } else {
            curBundle = bundleCache.get(chatId);
            if (curBundle == null) curBundle = "";
        }

        List<String> changed = new ArrayList<>();
        for (Map.Entry<String, String> entry : curSteps.entrySet()) {
            if (!entry.getValue().equals(oldSteps.get(entry.getKey()))) changed.add(entry.getKey());
        }
        List<String> deleted = new ArrayList<>();
        for (String oldId : oldSteps.keySet()) {
            if (!curSteps.containsKey(oldId)) deleted.add(oldId);
        }
        List<String> oldOrder = orderCache.get(chatId);
        if (oldOrder == null) oldOrder = new ArrayList<>();
        boolean metaChanged = !curMeta.equals(metaCache.get(chatId))
            || !curOrder.equals(oldOrder)
            || !curMessages.equals(messagesCache.get(chatId))
            || !curBundle.equals(bundleCache.get(chatId));
        if (changed.isEmpty() && deleted.isEmpty() && !metaChanged) return false;

        long newRev = revCache.getOrDefault(chatId, 0L) + 1L;
        db.beginTransaction();
        try {
            ContentValues cv = new ContentValues();
            cv.put("chat_id", chatId);
            cv.put("rev", newRev);
            cv.put("title", nullToEmpty(snapshot.title));
            cv.put("model", nullToEmpty(snapshot.model));
            cv.put("system_prompt", nullToEmpty(snapshot.systemPrompt));
            cv.put("note", nullToEmpty(snapshot.note));
            cv.put("state", nullToEmpty(snapshot.state, "idle"));
            cv.put("created_at", snapshot.createdAt);
            cv.put("updated_at", snapshot.updatedAt);
            cv.put("tokens_in", snapshot.tokensIn);
            cv.put("tokens_out", snapshot.tokensOut);
            cv.put("tokens_cached", snapshot.tokensCached);
            cv.put("cost_cny", snapshot.costCny);
            cv.put("model_ms", snapshot.modelMs);
            cv.put("opened_bvid", nullToEmpty(snapshot.openedBvid));
            cv.put("opened_title", nullToEmpty(snapshot.openedTitle));
            cv.put("clip_count", snapshot.clipCount);
            cv.put("busy", snapshot.busy ? 1 : 0);
            cv.put("messages", curMessages);
            if (curBundle.isEmpty()) cv.putNull("sidebar_bundle");
            else cv.put("sidebar_bundle", curBundle);
            long updated = db.update("chats", cv, "chat_id=?", new String[]{chatId});
            if (updated <= 0) db.insertOrThrow("chats", null, cv);

            for (String id : changed) {
                ContentValues row = new ContentValues();
                row.put("chat_id", chatId);
                row.put("step_id", id);
                row.put("ord", curOrder.indexOf(id));
                row.put("rev", newRev);
                row.put("payload", curSteps.get(id));
                db.insertWithOnConflict("chat_steps", null, row, SQLiteDatabase.CONFLICT_REPLACE);
            }
            for (String id : deleted) {
                db.delete("chat_steps", "chat_id=? AND step_id=?", new String[]{chatId, id});
                ContentValues del = new ContentValues();
                del.put("chat_id", chatId);
                del.put("step_id", id);
                del.put("rev", newRev);
                db.insertWithOnConflict("chat_deletes", null, del, SQLiteDatabase.CONFLICT_REPLACE);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        stepCache.put(chatId, curSteps);
        orderCache.put(chatId, curOrder);
        revCache.put(chatId, newRev);
        metaCache.put(chatId, curMeta);
        messagesCache.put(chatId, curMessages);
        bundleCache.put(chatId, curBundle);
        return true;
    }

    synchronized String readCurrent() {
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.query("app_state", new String[]{"v"}, "k=?", new String[]{"current"}, null, null, null)) {
            if (c.moveToFirst()) return nullToEmpty(c.getString(0));
        } catch (Throwable ignored) {
        }
        return "";
    }

    synchronized void setCurrent(String id) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("k", "current");
        cv.put("v", id == null ? "" : id);
        db.insertWithOnConflict("app_state", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    /**
     * The polling endpoint consumed by the chat frontend. It returns the current
     * chat meta, the full row order and only transcript rows/deletes newer than
     * the caller's revision.
     */
    synchronized JSONObject pollCurrent(String knownChatId, long sinceRev) {
        JSONObject out = new JSONObject();
        try {
            String current = readCurrent();
            out.put("current", current);
            if (current.isEmpty()) {
                out.put("chat_id", "");
                out.put("revision", 0L);
                out.put("order", new JSONArray());
                out.put("upserts", new JSONArray());
                out.put("deleted", new JSONArray());
                out.put("meta", new JSONObject());
                return out;
            }
            boolean reset = knownChatId == null || !current.equals(knownChatId) || sinceRev <= 0L;
            long since = reset ? 0L : sinceRev;
            out.put("chat_id", current);
            out.put("reset", reset);
            SQLiteDatabase db = getReadableDatabase();
            long rev = 0L;
            JSONObject meta = new JSONObject();
            try (Cursor c = db.query("chats", new String[]{"rev", "title", "model", "system_prompt", "note",
                    "state", "created_at", "updated_at", "tokens_in", "tokens_out", "tokens_cached",
                    "cost_cny", "model_ms", "opened_bvid", "opened_title", "clip_count", "busy"},
                "chat_id=?", new String[]{current}, null, null, null)) {
                if (!c.moveToFirst()) {
                    out.put("revision", 0L);
                    out.put("order", new JSONArray());
                    out.put("upserts", new JSONArray());
                    out.put("deleted", new JSONArray());
                    out.put("meta", meta);
                    out.put("missing", true);
                    return out;
                }
                rev = c.getLong(c.getColumnIndexOrThrow("rev"));
                meta = cursorMeta(c);
            }
            JSONArray order = new JSONArray();
            try (Cursor c = db.query("chat_steps", new String[]{"step_id"}, "chat_id=?",
                new String[]{current}, null, null, "ord ASC, step_id ASC")) {
                while (c.moveToNext()) order.put(c.getString(0));
            }
            JSONArray upserts = new JSONArray();
            try (Cursor c = db.query("chat_steps", new String[]{"payload"}, "chat_id=? AND rev>?",
                new String[]{current, String.valueOf(since)}, null, null, "ord ASC, step_id ASC")) {
                while (c.moveToNext()) {
                    try {
                        upserts.put(new JSONObject(c.getString(0)));
                    } catch (Throwable ignored) {
                    }
                }
            }
            JSONArray deleted = new JSONArray();
            Set<String> seen = new HashSet<>();
            try (Cursor c = db.query("chat_deletes", new String[]{"step_id"}, "chat_id=? AND rev>?",
                new String[]{current, String.valueOf(since)}, null, null, null)) {
                while (c.moveToNext()) {
                    String id = c.getString(0);
                    if (id != null && seen.add(id)) deleted.put(id);
                }
            }
            out.put("revision", rev);
            out.put("order", order);
            out.put("upserts", upserts);
            out.put("deleted", deleted);
            out.put("meta", meta);
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** Lightweight metadata-only load used during app startup (never reads large JSON blobs). */
    synchronized List<AgentModels.Chat> loadChatsLite() {
        List<AgentModels.Chat> out = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.query("chats", new String[]{"chat_id", "title", "model", "system_prompt",
                "note", "created_at", "updated_at", "tokens_in", "tokens_out", "tokens_cached",
                "cost_cny", "model_ms", "opened_bvid", "opened_title", "clip_count"},
            null, null, null, null, "updated_at DESC, created_at DESC")) {
            while (c.moveToNext()) {
                AgentModels.Chat chat = new AgentModels.Chat();
                chat.id = nullToEmpty(c.getString(c.getColumnIndexOrThrow("chat_id")));
                if (chat.id.isEmpty()) continue;
                chat.title = nullToEmpty(c.getString(c.getColumnIndexOrThrow("title")));
                chat.model = nullToEmpty(c.getString(c.getColumnIndexOrThrow("model")));
                chat.systemPrompt = nullToEmpty(c.getString(c.getColumnIndexOrThrow("system_prompt")));
                String persistedNote = nullToEmpty(c.getString(c.getColumnIndexOrThrow("note")));
                chat.note = persistedNote.isEmpty() ? "\u7b49\u4f60\u8bf4\u8bdd\u3002" : persistedNote;
                chat.state = "idle";
                chat.createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"));
                chat.updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"));
                chat.tokensIn = c.getLong(c.getColumnIndexOrThrow("tokens_in"));
                chat.tokensOut = c.getLong(c.getColumnIndexOrThrow("tokens_out"));
                chat.tokensCached = c.getLong(c.getColumnIndexOrThrow("tokens_cached"));
                chat.costCny = c.getDouble(c.getColumnIndexOrThrow("cost_cny"));
                chat.modelMs = c.getLong(c.getColumnIndexOrThrow("model_ms"));
                chat.openedBvid = nullToEmpty(c.getString(c.getColumnIndexOrThrow("opened_bvid")));
                chat.openedTitle = nullToEmpty(c.getString(c.getColumnIndexOrThrow("opened_title")));
                chat.clipCount = c.getInt(c.getColumnIndexOrThrow("clip_count"));
                chat.busy = false;
                chat.messages = new JSONArray();
                chat.steps = new ArrayList<>();
                chat.sidebarBundle = null;
                chat.detailsLoaded = false;
                out.add(chat);
            }
        }
        return out;
    }

    /** Load one chat's transcript messages, sidebar bundle and steps on demand. */
    synchronized boolean loadChatDetails(AgentModels.Chat chat) {
        if (chat == null || chat.id == null || chat.id.isEmpty()) return false;
        SQLiteDatabase db = getReadableDatabase();
        boolean found = false;
        try (Cursor c = db.query("chats", new String[]{"messages", "sidebar_bundle"},
            "chat_id=?", new String[]{chat.id}, null, null, null)) {
            if (c.moveToFirst()) {
                found = true;
                String messages = nullToEmpty(c.getString(0), "[]");
                try {
                    chat.messages = new JSONArray(messages);
                } catch (Throwable ignored) {
                    chat.messages = new JSONArray();
                }
                String bundle = nullToEmpty(c.getString(1), "");
                chat.sidebarBundle = null;
                if (!bundle.isEmpty()) {
                    try {
                        chat.sidebarBundle = new JSONObject(bundle);
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        List<AgentModels.Step> steps = new ArrayList<>();
        try (Cursor rows = db.query("chat_steps", new String[]{"payload"}, "chat_id=?",
            new String[]{chat.id}, null, null, "ord ASC, step_id ASC")) {
            while (rows.moveToNext()) {
                try {
                    AgentModels.Step step = AgentModels.Step.fromJson(new JSONObject(rows.getString(0)));
                    if (step != null) steps.add(step);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        chat.steps = steps;
        chat.detailsLoaded = true;
        return found;
    }

    /** Reclaim disk space after retention sweeps when enough free pages accumulated. */
    synchronized void compactIfNeeded() {
        try {
            SQLiteDatabase db = getWritableDatabase();
            long freePages = android.database.DatabaseUtils.longForQuery(db, "PRAGMA freelist_count", null);
            if (freePages >= 1024L) {
                db.execSQL("VACUUM");
            }
        } catch (Throwable ignored) {
        }
    }

    synchronized boolean isEmpty() {
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM chats", null)) {
            return !c.moveToFirst() || c.getLong(0) == 0L;
        } catch (Throwable ignored) {
            return true;
        }
    }

    synchronized void deleteChat(String chatId) {
        if (chatId == null || chatId.isEmpty()) return;
        SQLiteDatabase db = getWritableDatabase();
        db.delete("chats", "chat_id=?", new String[]{chatId});
        db.delete("chat_steps", "chat_id=?", new String[]{chatId});
        db.delete("chat_deletes", "chat_id=?", new String[]{chatId});
        clearChatCaches(chatId);
    }

    /** Batch-delete expired chats in one transaction and persist the new current chat id. */
    synchronized int deleteChats(java.util.List<String> chatIds, String nextCurrent) {
        if (chatIds == null || chatIds.isEmpty()) return 0;
        SQLiteDatabase db = getWritableDatabase();
        int deleted = 0;
        db.beginTransaction();
        try {
            for (String chatId : chatIds) {
                if (chatId == null || chatId.isEmpty()) continue;
                String[] args = new String[]{chatId};
                deleted += db.delete("chats", "chat_id=?", args);
                db.delete("chat_steps", "chat_id=?", args);
                db.delete("chat_deletes", "chat_id=?", args);
            }
            ContentValues cv = new ContentValues();
            cv.put("k", "current");
            cv.put("v", nextCurrent == null ? "" : nextCurrent);
            db.insertWithOnConflict("app_state", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
            db.setTransactionSuccessful();
        } catch (Throwable ignored) {
        } finally {
            try {
                db.endTransaction();
            } catch (Throwable ignored) {
            }
        }
        for (String chatId : chatIds) {
            if (chatId != null && !chatId.isEmpty()) clearChatCaches(chatId);
        }
        return deleted;
    }

    private void clearChatCaches(String chatId) {
        stepCache.remove(chatId);
        orderCache.remove(chatId);
        revCache.remove(chatId);
        metaCache.remove(chatId);
        messagesCache.remove(chatId);
        bundleCache.remove(chatId);
    }

    synchronized void clearChats() {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("chats", null, null);
        db.delete("chat_steps", null, null);
        db.delete("chat_deletes", null, null);
        ContentValues cv = new ContentValues();
        cv.put("k", "current");
        cv.put("v", "");
        db.insertWithOnConflict("app_state", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
        stepCache.clear();
        orderCache.clear();
        revCache.clear();
        metaCache.clear();
        messagesCache.clear();
        bundleCache.clear();
    }
}
