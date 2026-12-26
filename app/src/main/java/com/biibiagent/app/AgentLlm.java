package com.biibiagent.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * In-app LLM facade. Every conversational / helper request now goes through the
 * active provider configured in the Provider settings page (protocol, Base URL,
 * credentials, extra headers, timeout, retries and selected model).
 */
final class AgentLlm {
    interface DeltaListener {
        void onDelta(String reasoningDelta, String contentDelta);
    }

    static final class CancelledException extends Exception {
        CancelledException(String message) {
            super(message);
        }
    }

    static final class HttpException extends IOException {
        final int status;

        HttpException(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    private static AgentLlm shared;

    private AgentLlm() {
    }

    static synchronized AgentLlm get() {
        if (shared == null) shared = new AgentLlm();
        return shared;
    }

    // ------------------------------------------------------------- pricing

    /** DeepSeek V4.1 Flash's official peak window (Beijing weekdays 09–12, 14–18). */
    static boolean isPeak(long nowMs) {
        long secs = nowMs / 1000L + 8L * 3600L;
        long days = Math.floorDiv(secs, 86_400L);
        int weekday = (int) Math.floorMod(days + 4L, 7L);
        if (weekday == 0 || weekday == 6) return false;
        long hour = Math.floorMod(secs, 86_400L) / 3600L;
        return (hour >= 9 && hour < 12) || (hour >= 14 && hour < 18);
    }

    static double costCny(long cached, long miss, long output, boolean peak) {
        double hit = peak ? 0.04 : 0.02;
        double missPrice = peak ? 2.0 : 1.0;
        double outPrice = peak ? 8.0 : 4.0;
        return (Math.max(0, cached) * hit + Math.max(0, miss) * missPrice
            + Math.max(0, output) * outPrice) / 1_000_000.0;
    }

    private static double estimateCostCny(ProviderStore.Config config, long tokensIn, long tokensOut, long cached) {
        if (config == null) return 0d;
        if (config.priceLocal) return 0d;
        if (config.priceIn >= 0 && config.priceOut >= 0 && !config.priceUnknown) {
            long miss = Math.max(0L, tokensIn - Math.max(0L, cached));
            // Catalog prices are USD per 1M tokens; display uses CNY with a rough 7.2 rate.
            double usd = (miss * config.priceIn + Math.max(0L, tokensOut) * config.priceOut) / 1_000_000.0d;
            return usd * 7.2d;
        }
        if ("deepseek".equals(config.providerId) || "opencode-go".equals(config.providerId)
            || "hkl".equals(config.providerId) || "opencode".equals(config.providerId)) {
            return costCny(Math.max(0L, cached), Math.max(0L, tokensIn - Math.max(0L, cached)),
                Math.max(0L, tokensOut), isPeak(System.currentTimeMillis()));
        }
        return 0d;
    }

    // ------------------------------------------------------------- requests

    /** One user message turn for the conversational Agent. */
    static final class AskHandle {
        volatile okhttp3.Call call;
        volatile boolean cancelled;
    }

    AgentModels.Ask askAgent(String key, String model, String session, JSONArray messages,
                             JSONArray tools, DeltaListener listener, AtomicBoolean cancelFlag,
                             AskHandle handle) throws Exception {
        ProviderStore.Config config = ProviderStore.active();
        if (config == null || !config.usable()) {
            throw new IOException("需要先在 Agent 设置里配置模型服务");
        }
        ProviderClient.CallConfig cfg = ProviderClient.fromStore(config);
        cfg.retries = 0; // AgentEngine owns the conversational retry loop.
        if (cfg.modelId == null || cfg.modelId.trim().isEmpty()) {
            cfg.modelId = model == null ? "" : model.trim();
        }
        int maxTokens = resolveAgentMaxTokens(config);
        ProviderClient.CallHandle token = bridgeHandle(handle, cancelFlag);
        ProviderClient.DeltaListener adapter = null;
        if (listener != null) {
            adapter = new ProviderClient.DeltaListener() {
                @Override
                public void onDelta(String channel, String text) {
                    if (text == null || text.isEmpty()) return;
                    if ("reasoning".equals(channel)) listener.onDelta(text, "");
                    else listener.onDelta("", text);
                }
            };
        }
        ProviderClient.Result result = ProviderClient.generate(cfg, messages, tools, maxTokens,
            listener != null, adapter, token, null, temperatureFor(config, 0.4d));
        if (isCancelled(handle, cancelFlag) || result.aborted) {
            throw new CancelledException("已取消");
        }
        if (!result.ok) {
            throw toException(result.error, config.timeoutSec);
        }
        AgentModels.Ask ask = fromResult(config, result);
        if (ask.content.trim().isEmpty() && ask.toolCalls.isEmpty()) {
            throw new IOException("模型返回了空内容（finish=" + (ask.finishReason == null ? "" : ask.finishReason)
                + "，reasoning " + codepointCount(ask.reasoning) + " 字符）。可能是输出上限用尽，请重试或把任务拆小。");
        }
        return ask;
    }

    /**
     * Internal non-streaming JSON helper used by video_keywords / analyze_taste /
     * make_poster. No tools; returns the assistant text.
     */
    AgentModels.Ask askJson(String key, String model, JSONArray messages, int maxTokens) throws Exception {
        ProviderStore.Config config = ProviderStore.active();
        if (config == null || !config.usable()) {
            throw new IOException("需要先在 Agent 设置里配置模型服务");
        }
        ProviderClient.CallConfig cfg = ProviderClient.fromStore(config);
        cfg.retries = 0; // AgentToolkit owns the helper retry loop.
        if (cfg.modelId == null || cfg.modelId.trim().isEmpty()) {
            cfg.modelId = model == null ? "" : model.trim();
        }
        ProviderClient.Result result = ProviderClient.generate(cfg, messages, null,
            Math.max(256, maxTokens), false, null, null, null, temperatureFor(config, 0.3d));
        if (result.aborted) throw new CancelledException("已取消");
        if (!result.ok) throw toException(result.error, config.timeoutSec);
        AgentModels.Ask ask = fromResult(config, result);
        if (ask.content.trim().isEmpty()) {
            throw new IOException("模型返回了空内容（finish=" + (ask.finishReason == null ? "" : ask.finishReason)
                + "，reasoning " + codepointCount(ask.reasoning) + " 字符）。可能是输出上限用尽，请重试或把任务拆小。");
        }
        return ask;
    }

    AgentModels.Ask askRaw(ProviderStore.Config config, JSONArray messages, JSONArray tools,
                           int maxTokens, double temperature) throws Exception {
        return askRaw(config, messages, tools, maxTokens, temperature, false);
    }

    /** Generic non-streaming model call used by the AI sidebar (prompt or tool loop). */
    /**
     * Streaming model call used by the sidebar Agent loops: streams reasoning /
     * content deltas to the listener while supporting cancellation through the
     * cancel flag and HTTP handle.
     */
    AgentModels.Ask askRawStreaming(ProviderStore.Config config, JSONArray messages, JSONArray tools,
                                    int maxTokens, double temperature, DeltaListener listener,
                                    AtomicBoolean cancelFlag, AskHandle handle) throws Exception {
        if (config == null || !config.usable()) {
            throw new IOException("还没有配置模型 API Key，先在 Agent 设置里填写");
        }
        ProviderClient.CallConfig cfg = ProviderClient.fromStore(config);
        cfg.retries = 0; // sidebar retry loop lives in SidebarAiService.
        if (cfg.modelId == null || cfg.modelId.trim().isEmpty()) {
            throw new IOException("缺少模型 ID");
        }
        ProviderClient.CallHandle token = bridgeHandle(handle, cancelFlag);
        ProviderClient.DeltaListener adapter = null;
        if (listener != null) {
            adapter = new ProviderClient.DeltaListener() {
                @Override
                public void onDelta(String channel, String text) {
                    if (text == null || text.isEmpty()) return;
                    if ("reasoning".equals(channel)) listener.onDelta(text, "");
                    else listener.onDelta("", text);
                }
            };
        }
        ProviderClient.Result result = ProviderClient.generate(cfg, messages, tools,
            Math.max(64, maxTokens), true, adapter, token, null, temperatureFor(config, temperature));
        if (isCancelled(handle, cancelFlag) || result.aborted) {
            throw new CancelledException("已取消");
        }
        if (!result.ok) throw toException(result.error, config.timeoutSec);
        AgentModels.Ask ask = fromResult(config, result);
        ask.response = result.text == null ? "" : result.text;
        return ask;
    }

    AgentModels.Ask askRaw(ProviderStore.Config config, JSONArray messages, JSONArray tools,
                           int maxTokens, double temperature, boolean jsonMode) throws Exception {
        if (config == null || !config.usable()) {
            throw new IOException("还没有配置模型 API Key，先在 Agent 设置里填写");
        }
        ProviderClient.CallConfig cfg = ProviderClient.fromStore(config);
        cfg.retries = 0; // sidebar retry loop lives in SidebarAiService.
        cfg.jsonMode = jsonMode;
        if (cfg.modelId == null || cfg.modelId.trim().isEmpty()) {
            throw new IOException("缺少模型 ID");
        }
        ProviderClient.Result result = ProviderClient.generate(cfg, messages, tools,
            Math.max(64, maxTokens), false, null, null, null, temperatureFor(config, temperature));
        if (!result.ok && !result.aborted && cfg.jsonMode && result.error != null
            && (result.error.status == 400 || result.error.status == 422)) {
            // Some OpenAI-compatible relays reject response_format; retry as plain chat.
            cfg.jsonMode = false;
            result = ProviderClient.generate(cfg, messages, tools,
                Math.max(64, maxTokens), false, null, null, null, temperatureFor(config, temperature));
        }
        if (result.aborted) throw new CancelledException("已取消");
        if (!result.ok) throw toException(result.error, config.timeoutSec);
        AgentModels.Ask ask = fromResult(config, result);
        ask.response = result.text == null ? "" : result.text;
        return ask;
    }

    private static double temperatureFor(ProviderStore.Config config, double requested) {
        if (config == null) return 0d;
        String pid = config.providerId == null ? "" : config.providerId.toLowerCase(java.util.Locale.ROOT);
        String mid = config.modelId == null ? "" : config.modelId.toLowerCase(java.util.Locale.ROOT);
        if ("openai".equals(pid) || "azure".equals(pid)) return 0d;
        if (mid.startsWith("o1") || mid.startsWith("o3") || mid.startsWith("o4")
            || mid.contains("gpt-5") || mid.contains("gpt-6")) {
            return 0d;
        }
        return requested;
    }

    private static int resolveAgentMaxTokens(ProviderStore.Config config) {
        long cap = config == null ? -1L : config.maxOutputTokens;
        if (cap <= 0) cap = 32768L;
        cap = Math.min(384000L, cap);
        if (cap < 256L) cap = 256L;
        return (int) cap;
    }

    private static ProviderClient.CallHandle bridgeHandle(final AskHandle handle, final AtomicBoolean cancelFlag) {
        ProviderClient.CallHandle token = new ProviderClient.CallHandle() {
            @Override
            public void attach(okhttp3.Call call) {
                super.attach(call);
                if (handle != null) handle.call = call;
            }

            @Override
            public void detach(okhttp3.Call call) {
                super.detach(call);
                if (handle != null && handle.call == call) handle.call = null;
            }

            @Override
            public boolean isCancelled() {
                return super.isCancelled() || (handle != null && handle.cancelled)
                    || (cancelFlag != null && cancelFlag.get());
            }
        };
        return token;
    }

    private static boolean isCancelled(AskHandle handle, AtomicBoolean cancelFlag) {
        return (handle != null && handle.cancelled) || (cancelFlag != null && cancelFlag.get());
    }

    private static Exception toException(ProviderClient.Error error, int timeoutSec) {
        if (error == null) return new IOException("模型调用失败");
        String code = error.code == null ? "" : error.code;
        String message = error.message == null ? "请求失败" : error.message;
        String lower = message.toLowerCase(java.util.Locale.ROOT);
        if ("cancelled".equals(code)) return new CancelledException("已取消");
        if (lower.contains("timeout") || lower.contains("timed out")) {
            message = "请求超时（超过 " + timeoutSec + " 秒）";
        }
        String suffix = error.status > 0 ? "（HTTP " + error.status + "）" : "";
        if (!suffix.isEmpty() && message.endsWith(suffix)) {
            message = message.substring(0, message.length() - suffix.length()).trim();
        }
        if (error.status > 0) {
            return new HttpException(error.status, "模型 API 返回 HTTP " + error.status + "：" + message);
        }
        return new IOException("模型 API 返回错误：" + message);
    }

    private static AgentModels.Ask fromResult(ProviderStore.Config config, ProviderClient.Result result) {
        AgentModels.Ask ask = new AgentModels.Ask();
        ask.content = result.text == null ? "" : result.text;
        ask.reasoning = result.reasoning == null ? "" : result.reasoning;
        ask.finishReason = result.finish == null ? "" : result.finish;
        for (ProviderClient.ToolCall call : result.toolCalls) {
            if (call == null) continue;
            if ((call.name == null || call.name.trim().isEmpty())
                && (call.arguments == null || call.arguments.trim().isEmpty())) continue;
            AgentModels.ToolCall row = new AgentModels.ToolCall();
            row.id = call.id == null ? "" : call.id;
            row.name = call.name == null ? "" : call.name;
            row.arguments = call.arguments == null ? "" : call.arguments;
            ask.toolCalls.add(row);
        }
        JSONObject usage = result.usage == null ? new JSONObject() : result.usage;
        ask.tokensIn = Math.max(0L, usage.optLong("inputTokens", 0L));
        ask.tokensOut = Math.max(0L, usage.optLong("outputTokens", 0L));
        if (ask.tokensOut == 0L && result.outputTokens > 0) ask.tokensOut = result.outputTokens;
        if (ask.tokensIn == 0L && result.usage != null) {
            long total = usage.optLong("totalTokens", 0L);
            if (total > 0 && ask.tokensOut > 0) ask.tokensIn = Math.max(0L, total - ask.tokensOut);
        }
        long cached = Math.max(0L, usage.optLong("cacheReadTokens", 0L));
        ask.tokensCached = ask.tokensIn > 0 ? Math.min(ask.tokensIn, cached) : cached;
        ask.costCny = estimateCostCny(config, ask.tokensIn, ask.tokensOut, ask.tokensCached);
        return ask;
    }

    private static int codepointCount(String text) {
        if (text == null) return 0;
        return text.codePointCount(0, text.length());
    }

    static String messageOf(Throwable error) {
        if (error == null) return "unknown";
        String message = error.getMessage();
        return message == null || message.isEmpty() ? error.getClass().getSimpleName() : message;
    }
}
