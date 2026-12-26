package com.biibiagent.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/** Data model and small text helpers shared by the mobile Agent chat. */
final class AgentModels {
    private static final AtomicLong SEQ = new AtomicLong(1);

    private AgentModels() {
    }

    static String nextId(String prefix) {
        return prefix + "-" + Long.toString(System.currentTimeMillis(), 36) + "-" + SEQ.getAndIncrement();
    }

    static final class ImageRef {
        String key = "";
        String label = "";
        String path = "";
        int width;
        int height;
        long bytes;

        ImageRef() {
        }

        ImageRef(String key, String label, String path, int width, int height, long bytes) {
            this.key = key;
            this.label = label;
            this.path = path;
            this.width = width;
            this.height = height;
            this.bytes = bytes;
        }

        JSONObject toJson() {
            JSONObject out = new JSONObject();
            try {
                out.put("key", key == null ? "" : key);
                out.put("label", label == null ? "" : label);
                out.put("path", path == null ? "" : path);
                out.put("width", width);
                out.put("height", height);
                out.put("bytes", bytes);
            } catch (Throwable ignored) {
            }
            return out;
        }

        static ImageRef fromJson(JSONObject json) {
            ImageRef row = new ImageRef();
            if (json == null) return row;
            row.key = json.optString("key", "");
            row.label = json.optString("label", "");
            row.path = json.optString("path", "");
            row.width = json.optInt("width", 0);
            row.height = json.optInt("height", 0);
            row.bytes = json.optLong("bytes", 0);
            return row;
        }
    }

    /** One transcript row, mirroring FishAgentStep from the desktop Agent. */
    static final class Step {
        String id = "";
        long at;
        String kind = "";
        String title = "";
        String meta = "";
        String state = "";
        String detail = "";
        String arguments = "";
        String output = "";
        String tool = "";
        String thinking = "";
        List<ImageRef> images = new ArrayList<>();
        long ms;
        long bytes;
        long tokens;
        double costCny;

        Step copy() {
            Step row = new Step();
            row.id = id;
            row.at = at;
            row.kind = kind;
            row.title = title;
            row.meta = meta;
            row.state = state;
            row.detail = detail;
            row.arguments = arguments;
            row.output = output;
            row.tool = tool;
            row.thinking = thinking;
            row.images = new ArrayList<>(images == null ? new ArrayList<>() : images);
            row.ms = ms;
            row.bytes = bytes;
            row.tokens = tokens;
            row.costCny = costCny;
            return row;
        }

        JSONObject toJson() {
            JSONObject out = new JSONObject();
            try {
                out.put("id", id == null ? "" : id);
                out.put("at", at);
                out.put("kind", kind == null ? "" : kind);
                out.put("title", title == null ? "" : title);
                out.put("meta", meta == null ? "" : meta);
                out.put("state", state == null ? "" : state);
                out.put("detail", detail == null ? "" : detail);
                out.put("arguments", arguments == null ? "" : arguments);
                out.put("output", output == null ? "" : output);
                out.put("tool", tool == null ? "" : tool);
                out.put("thinking", thinking == null ? "" : thinking);
                out.put("ms", ms);
                out.put("bytes", bytes);
                out.put("tokens", tokens);
                out.put("cost_cny", costCny);
                JSONArray imgs = new JSONArray();
                if (images != null) {
                    for (ImageRef image : images) {
                        if (image != null) imgs.put(image.toJson());
                    }
                }
                out.put("images", imgs);
            } catch (Throwable ignored) {
            }
            return out;
        }

        static Step fromJson(JSONObject json) {
            Step row = new Step();
            if (json == null) return row;
            row.id = json.optString("id", "");
            row.at = json.optLong("at", 0);
            row.kind = json.optString("kind", "");
            row.title = json.optString("title", "");
            row.meta = json.optString("meta", "");
            row.state = json.optString("state", "");
            row.detail = json.optString("detail", "");
            row.arguments = json.optString("arguments", "");
            row.output = json.optString("output", "");
            row.tool = json.optString("tool", "");
            row.thinking = json.optString("thinking", "");
            row.ms = json.optLong("ms", 0);
            row.bytes = json.optLong("bytes", 0);
            row.tokens = json.optLong("tokens", 0);
            row.costCny = json.optDouble("cost_cny", 0);
            JSONArray imgs = json.optJSONArray("images");
            if (imgs != null) {
                for (int i = 0; i < imgs.length(); i += 1) {
                    JSONObject obj = imgs.optJSONObject(i);
                    if (obj != null) row.images.add(ImageRef.fromJson(obj));
                }
            }
            return row;
        }
    }

    static final class ToolCall {
        String id = "";
        String name = "";
        String arguments = "";
    }

    static final class Ask {
        String content = "";
        String reasoning = "";
        List<ToolCall> toolCalls = new ArrayList<>();
        long tokensIn;
        long tokensOut;
        long tokensCached;
        double costCny;
        String response = "";
        String finishReason = "";
    }

    static final class ToolOutcome {
        String content = "";
        String output = "";
        String summary = "";
        List<ImageRef> images = new ArrayList<>();
        long bytes;
    }

    /** Per-conversation state passed to tools; cloned for parallel batch calls. */
    static final class ToolState {
        String openedBvid = "";
        String openedTitle = "";
        long openedAid;
        long openedCid;
        long openedDurationS;
        String openedUpName = "";
        long openedUpMid;
        List<VideoCue> openedCues = new ArrayList<>();
        String workDir = "";
        int clipCount;
        boolean chat = true;

        ToolState copy() {
            ToolState row = new ToolState();
            row.openedBvid = openedBvid;
            row.openedTitle = openedTitle;
            row.openedAid = openedAid;
            row.openedCid = openedCid;
            row.openedDurationS = openedDurationS;
            row.openedUpName = openedUpName;
            row.openedUpMid = openedUpMid;
            row.openedCues = new ArrayList<>(openedCues);
            row.workDir = workDir;
            row.clipCount = clipCount;
            row.chat = chat;
            return row;
        }
    }

    static final class VideoCue {
        double startS;
        double endS;
        String text = "";

        VideoCue() {
        }

        VideoCue(double startS, double endS, String text) {
            this.startS = startS;
            this.endS = endS;
            this.text = text == null ? "" : text;
        }
    }

    /** One saved conversation. */
    static final class Chat {
        String id = "";
        String title = "";
        String model = "";
        String systemPrompt = "";
        String note = "等你说话。";
        String state = "idle";
        long createdAt;
        long updatedAt;
        long tokensIn;
        long tokensOut;
        long tokensCached;
        double costCny;
        long modelMs;
        String openedBvid = "";
        String openedTitle = "";
        int clipCount;
        List<Step> steps = new ArrayList<>();
        JSONArray messages = new JSONArray();
        JSONObject sidebarBundle;
        transient boolean busy;
        transient boolean detailsLoaded = true;

        Chat copyMeta() {
            Chat row = new Chat();
            row.id = id;
            row.title = title;
            row.createdAt = createdAt;
            row.updatedAt = updatedAt;
            row.tokensIn = tokensIn;
            row.tokensOut = tokensOut;
            row.tokensCached = tokensCached;
            row.costCny = costCny;
            row.modelMs = modelMs;
            row.steps = steps == null ? new ArrayList<>() : new ArrayList<>(steps);
            row.state = state;
            row.note = note;
            row.openedBvid = openedBvid == null ? "" : openedBvid;
            row.openedTitle = openedTitle == null ? "" : openedTitle;
            row.clipCount = clipCount;
            row.sidebarBundle = sidebarBundle;
            row.detailsLoaded = detailsLoaded;
            return row;
        }
    }

    /** Immutable UI snapshot of the live conversation. */
    static final class Snapshot {
        String chatId = "";
        String title = "";
        String model = "";
        String note = "";
        String state = "idle";
        boolean busy;
        long tokensIn;
        long tokensOut;
        long tokensCached;
        double costCny;
        long modelMs;
        List<Step> steps = new ArrayList<>();
    }

    // ---------------------------------------------------------------- helpers

    static String clip(String text, int max) {
        if (text == null) return "";
        if (max <= 0) return "";
        if (text.length() <= max) return text;
        return text.substring(0, max) + "…";
    }

    static String collapseWs(String text) {
        if (text == null) return "";
        return text.replaceAll("\\s+", " ").trim();
    }

    static String mmss(long seconds) {
        long s = Math.max(0, seconds);
        long hours = s / 3600;
        long minutes = (s % 3600) / 60;
        long rest = s % 60;
        if (hours > 0) return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, rest);
        return String.format(Locale.US, "%d:%02d", minutes, rest);
    }

    static String pretty(JSONObject json) {
        if (json == null) return "{}";
        try {
            return json.toString(2);
        } catch (Throwable ignored) {
            return json.toString();
        }
    }

    static String pretty(JSONArray array) {
        if (array == null) return "[]";
        try {
            return array.toString(2);
        } catch (Throwable ignored) {
            return array.toString();
        }
    }

    static String formatCount(long value) {
        if (value >= 100_000_000L) return String.format(Locale.US, "%.1f亿", value / 100_000_000.0);
        if (value >= 10_000L) return String.format(Locale.US, "%.1f万", value / 10_000.0);
        if (value >= 1_000L) return String.format(Locale.US, "%.1fk", value / 1000.0);
        return String.valueOf(value);
    }

    static String usageDuration(long ms) {
        long value = Math.max(0, ms);
        if (value <= 0) return "0s";
        if (value < 1000) return value + "ms";
        double seconds = value / 1000.0;
        if (seconds < 60) {
            return seconds < 10 ? String.format(Locale.US, "%.1fs", seconds)
                : Math.round(seconds) + "s";
        }
        long totalMinutes = (long) Math.floor(seconds / 60);
        long restSeconds = Math.round(seconds % 60);
        if (totalMinutes < 60) {
            return restSeconds > 0 ? totalMinutes + "m " + restSeconds + "s" : totalMinutes + "m";
        }
        long hours = totalMinutes / 60;
        long minutes = totalMinutes % 60;
        return minutes > 0 ? hours + "h " + minutes + "m" : hours + "h";
    }

    static String formatMs(long ms) {
        if (ms <= 0) return "";
        if (ms >= 1000) return String.format(Locale.US, "%.1fs", ms / 1000.0);
        return Math.round(ms) + "ms";
    }

    static String formatBytes(long bytes) {
        if (bytes <= 0) return "";
        if (bytes >= 1_073_741_824L) return String.format(Locale.US, "%.2f GB", bytes / 1_073_741_824.0);
        if (bytes >= 1_048_576L) return String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0);
        if (bytes >= 1024L) return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
        return bytes + " B";
    }

    static String clipJson(String prettyText, int max) {
        String raw = prettyText == null ? "" : prettyText;
        return clip(raw, max);
    }
}
