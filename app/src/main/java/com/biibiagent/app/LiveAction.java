package com.biibiagent.app;

import java.util.List;

/**
 * Derives a short, human-readable label for the step an Agent is executing
 * right now (thinking, watching a video, searching the web, ...). Shared by the
 * global AI chat and the video AI panel so every waiting skeleton can show the
 * same live status.
 */
final class LiveAction {
    private LiveAction() {
    }

    /** Current action verb for the newest running step, or "" when none is running. */
    static String current(List<AgentModels.Step> steps) {
        if (steps == null || steps.isEmpty()) return "";
        for (int i = steps.size() - 1; i >= 0; i -= 1) {
            AgentModels.Step step = steps.get(i);
            if (step == null || !"running".equals(step.state)) continue;
            String kind = step.kind == null ? "" : step.kind.trim();
            if ("thinking".equals(kind) || "prompt".equals(kind)) return "思考";
            if ("assistant".equals(kind)) return "整理回答";
            if ("tool_call".equals(kind) || "tool_result".equals(kind)) {
                String tool = step.tool != null && !step.tool.trim().isEmpty()
                    ? step.tool.trim() : (step.meta == null ? "" : step.meta.trim());
                String action = actionForTool(tool);
                if (!action.isEmpty()) return action;
                if (step.title != null && !step.title.trim().isEmpty()) return step.title.trim();
                return "使用工具";
            }
            if ("error".equals(kind)) return "处理错误";
        }
        return "";
    }

    /** Sentence shown above a skeleton / waiting placeholder, e.g. "正在看视频…". */
    static String status(List<AgentModels.Step> steps, String fallback) {
        String action = current(steps);
        if (!action.isEmpty()) {
            if (action.startsWith("正在") || action.startsWith("使用")) return action + "…";
            return "正在" + action + "…";
        }
        String note = fallback == null ? "" : fallback.trim();
        if (!note.isEmpty() && !"正在回复…".equals(note) && !"等你说话。".equals(note)) {
            return note.endsWith("…") || note.endsWith("...") ? note : note + "…";
        }
        return "正在思考…";
    }

    static String actionForTool(String tool) {
        if (tool == null) return "";
        switch (tool.trim()) {
            case "watch_clip":
            case "video_keywords":
            case "video_peaks":
            case "watch_bootstrap":
            case "player_now":
                return "看视频";
            case "open_video":
            case "subtitles":
            case "danmaku":
            case "comments":
            case "search_in_video":
            case "related_videos":
            case "up_info":
            case "up_videos":
                return "看视频";
            case "web_search":
                return "查网页";
            case "search_videos":
            case "list_videos":
            case "search_users":
            case "browse":
                return "找视频";
            case "favorites":
            case "favorites_manage":
            case "favorites_assign":
            case "favorites_audit":
            case "favorite":
                return "翻收藏夹";
            case "history":
            case "watch_stats":
                return "看观看记录";
            case "dynamic":
                return "看动态";
            case "messages":
            case "dm_sessions":
            case "dm_thread":
                return "查消息";
            case "dm_send":
                return "发消息";
            case "make_poster":
                return "生成画报";
            case "analyze_taste":
                return "分析偏好";
            case "overview_add":
            case "overview_update":
            case "overview_remove":
            case "insight_add":
            case "insight_update":
            case "insight_set":
            case "clips_set":
            case "clip_add":
            case "clip_update":
                return "整理分析";
            default:
                return "";
        }
    }
}
