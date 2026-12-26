package com.biibiagent.app;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Persistent provider/model configuration shared by the embedded provider settings
 * page and every LLM call in the app. The web settings page posts its state JSON to
 * the local provider server which stores it here.
 */
final class ProviderStore {
    private static final String PREFS = "biibiagent_provider_v1";
    private static final String KEY_STATE = "state_json";
    // Trial ANTARCTICBEAR provider bound to the published app. Used whenever no usable
    // provider has been saved yet so model access works out of the box.
    private static final String TRIAL_PROVIDER_ID = "hkl";
    private static final String TRIAL_PROVIDER_NAME = "ANTARCTICBEAR";
    private static final String TRIAL_MODEL_ID = "DefaultModel";
    private static final String TRIAL_BASE_URL = "http://47.84.187.29:9473/v1";
    private static final String TRIAL_API_KEY = "dstran-d3e7343084c5e4779d1af6d7043f9b6d";
    static volatile Context appContext;

    static final class Config {
        String providerId = "custom";
        String providerName = "";
        String modelId = "";
        String modelName = "";
        String protocol = "openai-chat";
        String baseURL = "";
        String apiKey = "";
        boolean keyOptional = false;
        boolean authNone = false;
        boolean local = false;
        int timeoutSec = 300;
        int retries = 3;
        JSONObject env = new JSONObject();
        JSONObject extraHeaders = new JSONObject();
        JSONArray caps = new JSONArray();
        double priceIn = -1d;
        double priceOut = -1d;
        boolean priceUnknown = true;
        boolean priceLocal = false;
        long maxOutputTokens = -1L;

        boolean hasKey() {
            return apiKey != null && !apiKey.trim().isEmpty();
        }

        boolean usable() {
            if (baseURL == null || baseURL.trim().isEmpty()) return false;
            if (modelId == null || modelId.trim().isEmpty()) return false;
            return hasKey() || keyOptional || authNone || local;
        }
    }

    private ProviderStore() {
    }

    static void init(Context context) {
        if (context != null) {
            appContext = context.getApplicationContext();
        }
    }

    static Config active() {
        Context ctx = appContext;
        if (ctx == null) return null;
        return active(ctx);
    }

    static JSONObject loadState(Context context) {
        if (context == null) return null;
        init(context);
        return loadStateInternal(context);
    }

    private static synchronized JSONObject loadStateInternal(Context context) {
        SharedPreferences prefs = context.getApplicationContext().getSharedPreferences(PREFS, 0);
        String raw = prefs.getString(KEY_STATE, "");
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            return migrateProviderNames(new JSONObject(raw));
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Renames the legacy HKL display name without touching the provider id or env. */
    private static JSONObject migrateProviderNames(JSONObject state) {
        if (state == null) return null;
        try {
            JSONArray providers = state.optJSONArray("providers");
            if (providers == null) return state;
            for (int i = 0; i < providers.length(); i += 1) {
                JSONObject p = providers.optJSONObject(i);
                if (p == null || p.optBoolean("custom", false)) continue;
                String id = p.optString("id", "");
                String catalogId = p.optString("catalogId", "");
                String presetId = p.optString("presetId", "");
                if (!TRIAL_PROVIDER_ID.equals(id) && !TRIAL_PROVIDER_ID.equals(catalogId) && !TRIAL_PROVIDER_ID.equals(presetId)) continue;
                String name = p.optString("name", "");
                if (name.isEmpty() || "HKL".equals(name)) p.put("name", TRIAL_PROVIDER_NAME);
                String initials = p.optString("initials", "");
                if (initials.isEmpty() || "HKL".equalsIgnoreCase(initials)) p.put("initials", "AN");
                String desc = p.optString("desc", "");
                if (desc.startsWith("HKL ")) p.put("desc", TRIAL_PROVIDER_NAME + desc.substring(3));
            }
        } catch (Throwable ignored) {
        }
        return state;
    }

    static void saveState(Context context, String json) {
        if (context == null || json == null) return;
        init(context);
        try {
            JSONObject parsed = new JSONObject(json);
            if (parsed.optJSONArray("providers") == null) return;
        } catch (Throwable ignored) {
            return;
        }
        SharedPreferences prefs = context.getApplicationContext().getSharedPreferences(PREFS, 0);
        prefs.edit().putString(KEY_STATE, json).apply();
    }

    static JSONObject legacyAi(Context context) {
        if (context == null) return null;
        SharedPreferences prefs = context.getSharedPreferences("biibiagent_native_ui", 0);
        String key = prefs.getString("ai_key", "");
        if (key == null || key.trim().isEmpty()) return null;
        String model = prefs.getString("ai_model", "");
        String endpoint = prefs.getString("ai_endpoint", AgentAssets.OPENCODE_GO_URL);
        JSONObject out = new JSONObject();
        try {
            out.put("key", key.trim());
            out.put("model", model == null || model.trim().isEmpty() ? AgentAssets.DEFAULT_MODEL : model.trim());
            out.put("baseUrl", baseFromEndpoint(endpoint));
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static String baseFromEndpoint(String endpoint) {
        String value = endpoint == null ? "" : endpoint.trim();
        if (value.isEmpty()) return "https://opencode.ai/zen/go/v1";
        value = value.replaceAll("/+$", "");
        if (value.endsWith("/chat/completions")) {
            value = value.substring(0, value.length() - "/chat/completions".length());
        } else if (value.endsWith("/responses")) {
            value = value.substring(0, value.length() - "/responses".length());
        } else if (value.endsWith("/messages")) {
            value = value.substring(0, value.length() - "/messages".length());
        }
        return value.replaceAll("/+$", "");
    }

    static Config active(Context context) {
        if (context == null) return null;
        init(context);
        JSONObject state = loadStateInternal(context);
        if (state != null) {
            Config config = fromState(state);
            if (config != null) return config;
        }
        return trialConfig();
    }

    static Config trialConfig() {
        Config config = new Config();
        config.providerId = TRIAL_PROVIDER_ID;
        config.providerName = TRIAL_PROVIDER_NAME;
        config.modelId = TRIAL_MODEL_ID;
        config.modelName = TRIAL_MODEL_ID;
        config.protocol = "openai-chat";
        config.baseURL = TRIAL_BASE_URL;
        config.apiKey = TRIAL_API_KEY;
        config.keyOptional = false;
        config.authNone = false;
        config.local = false;
        config.timeoutSec = 300;
        config.retries = 3;
        config.env = new JSONObject();
        config.extraHeaders = new JSONObject();
        config.caps = new JSONArray().put("tools");
        config.priceIn = 0d;
        config.priceOut = 0d;
        config.priceUnknown = true;
        config.priceLocal = false;
        config.maxOutputTokens = 384000L;
        return config;
    }

    /** Full provider-page state matching the built-in ANTARCTICBEAR trial configuration. */
    static JSONObject trialState() {
        try {
            JSONObject model = new JSONObject();
            model.put("id", TRIAL_MODEL_ID);
            model.put("name", TRIAL_MODEL_ID);
            model.put("ctx", "1M");
            model.put("out", "384k");
            model.put("caps", new JSONArray().put("tools"));
            model.put("enabled", true);
            model.put("priceIn", 0);
            model.put("priceOut", 0);
            model.put("priceCacheRead", JSONObject.NULL);
            model.put("priceUnknown", true);
            model.put("reasoning", "可配置");
            model.put("local", false);
            model.put("api", "chat-completions");
            model.put("protocol", "openai-chat");
            model.put("baseUrl", TRIAL_BASE_URL);
            model.put("baseUrlTemplate", TRIAL_BASE_URL);
            model.put("runtime", "compat");

            JSONObject provider = new JSONObject();
            provider.put("id", TRIAL_PROVIDER_ID);
            provider.put("presetId", TRIAL_PROVIDER_ID);
            provider.put("catalogId", TRIAL_PROVIDER_ID);
            provider.put("custom", false);
            provider.put("name", TRIAL_PROVIDER_NAME);
            provider.put("initials", "AN");
            provider.put("desc", "1 个模型 · openai-chat");
            provider.put("protocol", "openai-chat");
            provider.put("protocols", new JSONArray().put("openai-chat"));
            provider.put("baseUrl", TRIAL_BASE_URL);
            provider.put("baseUrlDefault", TRIAL_BASE_URL);
            provider.put("baseUrlTemplate", TRIAL_BASE_URL);
            provider.put("baseUrlCustomized", false);
            provider.put("status", "ready");
            provider.put("keyMasked", maskKey(TRIAL_API_KEY));
            provider.put("keySource", "stored");
            provider.put("secret", TRIAL_API_KEY);
            provider.put("enabled", true);
            provider.put("latency", JSONObject.NULL);
            provider.put("lastTest", "尚未测试");
            provider.put("errorMessage", "");
            provider.put("local", false);
            provider.put("authNone", false);
            provider.put("optionalKey", false);
            provider.put("models", new JSONArray().put(model));
            provider.put("env", new JSONArray().put("HKL_API_KEY"));
            provider.put("envValues", new JSONObject());
            provider.put("extraSettings", JSONObject.NULL);
            provider.put("pkg", "@opencode/ai/providers/openai-compatible");
            provider.put("runtime", "compat");
            provider.put("discovery", TRIAL_PROVIDER_ID);
            provider.put("keyHeader", JSONObject.NULL);
            provider.put("placeholder", "");
            provider.put("requiresBaseUrl", false);
            provider.put("docsUrl", "");
            provider.put("plugin", JSONObject.NULL);
            provider.put("reasoningEffort", "");
            provider.put("timeout", 300);
            provider.put("retries", 3);
            provider.put("_activeModelId", TRIAL_MODEL_ID);

            JSONObject state = new JSONObject();
            state.put("v", 1);
            state.put("theme", "light");
            state.put("expandedProviderId", TRIAL_PROVIDER_ID);
            state.put("selectedTab", "models");
            state.put("providers", new JSONArray().put(provider));
            return state;
        } catch (Throwable ignored) {
            return null;
        }
    }

    static JSONObject stateOrDefault(Context context) {
        JSONObject saved = loadState(context);
        return saved != null ? saved : trialState();
    }

    private static String maskKey(String key) {
        if (key == null) return "";
        String value = key.trim();
        if (value.length() <= 7) return value;
        return value.substring(0, 3) + "…" + value.substring(value.length() - 4);
    }

    private static Config legacyConfig(Context context) {
        JSONObject legacy = legacyAi(context);
        if (legacy == null) return null;
        Config config = new Config();
        config.providerId = "opencode-go";
        config.providerName = "OpenCode Go";
        config.modelId = legacy.optString("model", AgentAssets.DEFAULT_MODEL);
        config.modelName = config.modelId;
        config.protocol = "openai-chat";
        config.baseURL = legacy.optString("baseUrl", "https://opencode.ai/zen/go/v1");
        config.apiKey = legacy.optString("key", "");
        config.keyOptional = false;
        config.timeoutSec = 300;
        config.retries = 1;
        config.caps = new JSONArray().put("tools").put("vision").put("reasoning");
        return config;
    }

    private static Config fromState(JSONObject state) {
        JSONArray providers = state.optJSONArray("providers");
        if (providers == null || providers.length() == 0) return null;
        JSONObject provider = null;
        for (int i = 0; i < providers.length(); i += 1) {
            JSONObject p = providers.optJSONObject(i);
            if (p != null && p.optBoolean("enabled", false)) {
                provider = p;
                break;
            }
        }
        if (provider == null) return null;
        JSONArray models = provider.optJSONArray("models");
        JSONObject model = null;
        if (models != null) {
            for (int i = 0; i < models.length(); i += 1) {
                JSONObject m = models.optJSONObject(i);
                if (m != null && m.optBoolean("enabled", false)) {
                    model = m;
                    break;
                }
            }
            if (model == null) {
                String remembered = provider.optString("_activeModelId", "");
                if (!remembered.isEmpty()) {
                    for (int i = 0; i < models.length(); i += 1) {
                        JSONObject m = models.optJSONObject(i);
                        if (m != null && remembered.equals(m.optString("id", ""))) {
                            model = m;
                            break;
                        }
                    }
                }
            }
        }
        if (model == null && models != null && models.length() > 0) {
            model = models.optJSONObject(0);
        }
        if (model == null) return null;

        Config config = new Config();
        String catalogId = provider.optString("catalogId", "");
        String presetId = provider.optString("presetId", "");
        config.providerId = !catalogId.isEmpty() ? catalogId : (!presetId.isEmpty() ? presetId : provider.optString("id", "custom"));
        config.providerName = provider.optString("name", config.providerId);
        config.modelId = model.optString("id", "");
        config.modelName = model.optString("name", config.modelId);
        String protocol = model.optString("protocol", "");
        if (protocol.isEmpty()) protocol = provider.optString("protocol", "");
        if (protocol.isEmpty()) protocol = protocolFromApi(model.optString("api", provider.optString("api", "")));
        config.protocol = protocol.isEmpty() ? "openai-chat" : protocol;

        JSONObject env = provider.optJSONObject("envValues");
        config.env = env == null ? new JSONObject() : env;
        String base = resolveBaseURL(provider, model, config.env);
        config.baseURL = base;

        String secret = provider.optString("secret", "");
        if (secret.isEmpty()) secret = provider.optString("apiKey", "");
        config.apiKey = secret == null ? "" : secret.trim();
        config.keyOptional = provider.optBoolean("optionalKey", false)
            || provider.optBoolean("authNone", false) || provider.optBoolean("local", false)
            || provider.optBoolean("noKey", false);
        config.authNone = provider.optBoolean("authNone", false);
        config.local = provider.optBoolean("local", false);
        if (config.apiKey.isEmpty() && (!config.authNone || config.local)) {
            config.apiKey = keyFromEnv(config.env);
        }
        config.timeoutSec = clampInt(provider.optInt("timeout", 300), 5, 600);
        config.retries = clampInt(provider.optInt("retries", 3), 0, 5);
        JSONObject extra = provider.optJSONObject("extraSettings");
        config.extraHeaders = extra == null ? new JSONObject() : extra;
        JSONArray caps = model.optJSONArray("caps");
        config.caps = caps == null ? new JSONArray() : caps;
        config.priceIn = model.optDouble("priceIn", -1d);
        config.priceOut = model.optDouble("priceOut", -1d);
        config.priceUnknown = model.optBoolean("priceUnknown", config.priceIn < 0 && config.priceOut < 0);
        config.priceLocal = model.optBoolean("local", false);
        config.maxOutputTokens = parseTokenLimit(model);
        return config;
    }

    private static long parseTokenLimit(JSONObject model) {
        if (model == null) return -1L;
        long direct = model.optLong("maxOutputTokens", -1L);
        if (direct > 0) return direct;
        Object out = model.opt("out");
        if (out instanceof Number) {
            long v = ((Number) out).longValue();
            return v > 0 ? v : -1L;
        }
        if (!(out instanceof String)) return -1L;
        String s = ((String) out).trim().toLowerCase(java.util.Locale.ROOT).replace(",", "");
        if (s.isEmpty()) return -1L;
        try {
            double mul = 1d;
            if (s.endsWith("k")) {
                mul = 1000d;
                s = s.substring(0, s.length() - 1);
            } else if (s.endsWith("m")) {
                mul = 1000000d;
                s = s.substring(0, s.length() - 1);
            }
            double n = Double.parseDouble(s);
            if (n <= 0) return -1L;
            return Math.round(n * mul);
        } catch (Throwable ignored) {
            return -1L;
        }
    }

    /** Picks an API key / token value from provider environment variables when secret is empty. */
    static String keyFromEnv(JSONObject env) {
        if (env == null) return "";
        try {
            JSONArray names = env.names();
            if (names == null) return "";
            for (int i = 0; i < names.length(); i += 1) {
                String name = names.optString(i, "");
                if (!name.matches("(?i).*(API_KEY|APIKEY|TOKEN|PAT|CREDENTIAL)$")) continue;
                String value = env.optString(name, "");
                if (value != null && !value.trim().isEmpty()) return value.trim();
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static String protocolFromApi(String api) {
        if ("chat-completions".equals(api)) return "openai-chat";
        if ("responses".equals(api)) return "openai-responses";
        if ("messages".equals(api)) return "anthropic-messages";
        if ("interactions".equals(api)) return "google-interactions";
        if ("converse".equals(api)) return "bedrock-converse";
        return "";
    }

    private static String resolveBaseURL(JSONObject provider, JSONObject model, JSONObject env) {
        String modelBase = model.optString("baseUrl", "");
        if (modelBase.isEmpty()) modelBase = model.optString("baseUrlTemplate", "");
        String providerBase = provider.optString("baseUrl", "");
        boolean custom = provider.optBoolean("custom", false);
        boolean customized = provider.optBoolean("baseUrlCustomized", false);
        String base;
        if (custom) base = providerBase;
        else if (customized && !providerBase.isEmpty()) base = providerBase;
        else base = !modelBase.isEmpty() ? modelBase : (!providerBase.isEmpty() ? providerBase : provider.optString("baseUrlTemplate", ""));
        base = substituteVars(base, env);
        return base == null ? "" : base.trim().replaceAll("/+$", "");
    }

    static String substituteVars(String text, JSONObject env) {
        if (text == null || !text.contains("${")) return text == null ? "" : text;
        String out = text;
        try {
            java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("\\$\\{([A-Za-z0-9_]+)\\}").matcher(text);
            StringBuffer sb = new StringBuffer();
            while (matcher.find()) {
                String name = matcher.group(1);
                String value = env == null ? "" : env.optString(name, "");
                String replacement = value == null || value.trim().isEmpty() ? matcher.group(0) : value.trim();
                matcher.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(replacement));
            }
            matcher.appendTail(sb);
            out = sb.toString();
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    static boolean hasUsableConfig(Context context) {
        Config config = active(context);
        return config != null && config.usable();
    }

    static String summary(Context context) {
        Config config = active(context);
        if (config == null) return "未启用";
        String name = config.providerName == null || config.providerName.isEmpty() ? config.providerId : config.providerName;
        String model = config.modelName == null || config.modelName.isEmpty() ? config.modelId : config.modelName;
        return name + " · " + model;
    }

    static String shortModel(Context context) {
        Config config = active(context);
        if (config == null) return AgentAssets.DEFAULT_MODEL;
        if (config.modelName != null && !config.modelName.isEmpty()) return config.modelName;
        return config.modelId == null || config.modelId.isEmpty() ? AgentAssets.DEFAULT_MODEL : config.modelId;
    }

    static String modelId(Context context) {
        Config config = active(context);
        if (config == null || config.modelId == null || config.modelId.isEmpty()) return AgentAssets.DEFAULT_MODEL;
        return config.modelId;
    }

    static String providerName(Context context) {
        Config config = active(context);
        if (config == null) return "";
        return config.providerName == null || config.providerName.isEmpty() ? config.providerId : config.providerName;
    }
}
