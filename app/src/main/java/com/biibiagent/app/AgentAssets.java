package com.biibiagent.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Loads the Agent tool schemas, catalog and system prompt bundled in assets. */
final class AgentAssets {
    static final String DEFAULT_MODEL = "deepseek-v4.1-flash";
    static final String OPENCODE_GO_URL = "https://opencode.ai/zen/go/v1/chat/completions";

    private static JSONObject root;
    private static JSONArray tools;
    private static JSONArray catalog;
    private static JSONObject labels;
    private static String systemPrompt = "";
    private static String model = DEFAULT_MODEL;

    private AgentAssets() {
    }

    static synchronized void init(Context context) {
        if (root != null) return;
        try {
            Context app = context.getApplicationContext();
            InputStream in = app.getAssets().open("agent_tools.json");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) >= 0) out.write(buffer, 0, read);
            in.close();
            JSONObject parsed = new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
            JSONArray parsedTools = parsed.optJSONArray("tools");
            JSONArray parsedCatalog = parsed.optJSONArray("catalog");
            JSONObject parsedLabels = parsed.optJSONObject("labels");
            root = parsed;
            tools = parsedTools == null ? new JSONArray() : parsedTools;
            catalog = parsedCatalog == null ? new JSONArray() : parsedCatalog;
            labels = parsedLabels == null ? new JSONObject() : parsedLabels;
            systemPrompt = parsed.optString("system_prompt", "");
            String configured = parsed.optString("model", "");
            model = configured.isEmpty() ? DEFAULT_MODEL : configured;
        } catch (Throwable error) {
            root = new JSONObject();
            tools = new JSONArray();
            catalog = new JSONArray();
            labels = new JSONObject();
            systemPrompt = "";
            model = DEFAULT_MODEL;
        }
    }

    static boolean ready() {
        return root != null;
    }

    static String systemPrompt() {
        return systemPrompt;
    }

    static JSONArray tools() {
        return tools;
    }

    static JSONObject labels() {
        return labels;
    }

    static JSONArray catalog() {
        return catalog;
    }

    static String model() {
        return model;
    }

    static String endpoint() {
        return OPENCODE_GO_URL;
    }

    static String label(String name) {
        if (name == null) return "工具";
        String value = labels.optString(name, "");
        if (!value.isEmpty()) return value;
        if (catalog != null) {
            for (int i = 0; i < catalog.length(); i += 1) {
                JSONObject row = catalog.optJSONObject(i);
                if (row != null && name.equals(row.optString("name", ""))) {
                    return row.optString("label", name);
                }
            }
        }
        return "工具";
    }
}
