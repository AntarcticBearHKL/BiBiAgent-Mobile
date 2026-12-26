package com.biibiagent.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * Android port of the desktop AI companion sidebar engine (native/core fish.rs
 * "right-strip AI companion" + ai.sidebar.* RPC). It runs the two-stage
 * quick-draft / Agent Loop enrichment, keeps the bundle in sync with the
 * video's generated history conversation, handles interjections, rating/taste
 * updates and preview frame extraction.
 */
final class SidebarAiService {
    private static final String PAUSE_TAG = "BiiBiiAgentPause";
    interface Listener {
        void onSidebarChanged(String bvid);
    }

    private static final String SIDEBAR_JSON_RULE = "工具参数严格 JSON：字符串里的引号用中文引号「」或转义 \\\"，不要直接写未转义的英文双引号；单次写入内容多时拆成多次小调用。";

    private static final String SIDEBAR_BVID_RULE = "调用需要 bvid 的工具时可省略或使用当前视频 BV，不要填 BV1 或猜其他编号；默认只围绕当前视频，不主动使用知识库、收藏夹、私信、工作区、画报等无关或有副作用的工具。";

    private static final String SIDEBAR_AD_SIGNALS = "口播广告、恰饭、品牌赞助、商单、带货、贴片/软广等（常见信号：本期视频由某品牌赞助/支持、感谢品牌方、口播推荐、优惠码/折扣/购买链接/扫码/下单/抽奖等）";
    private static final String SIDEBAR_AD_RULE = "发现广告/推广时必须把它单独切为一段（边界贴近广告开始和结束，不混在正常内容段里），标题明确点出广告/推广，reason 概括推广内容，is_ad=true；正常内容 is_ad=false；不要漏标，也不要把普通提及品牌误标为广告；广告段不受常规段数限制；无官方字幕时结合简介、评论、弹幕和画面里的品牌露出/口播线索判断。";
    private static final Pattern AD_CUE_HINT = Pattern.compile(
        "广告|恰饭|广子|硬广|软广|赞助|推广|带货|商单|金主|品牌方|特约|合作伙伴|优惠|折扣|优惠券|领券|购买|下单|抢购|限时|福利|抽奖|口令|扫码|二维码|下载|注册|试玩|试用|新品|代言|联名|立减|满减|包邮|专属|本期视频由|感谢.{0,12}支持");

    private static final String SIDEBAR_QUICK_PROMPT = "你是哔哔姬 AI 陪看的快速初稿生成器。只根据当前视频材料，通过工具写入有把握的粗稿，后续定稿再补充完整：\n"
        + "- 速览：overview_add 写入 60–150 字摘要（需要时可多段），说明主题和大致内容，不分点编号。\n"
        + "- 分段：clips_set 提交覆盖整期的粗略分段（0 秒到片尾连续覆盖、首尾相接，3–6 段，发现广告可额外单独分段；很短的视频 1–3 段），每段 title 简短点题、reason 一句话总结，并额外判断返回 is_ad 布尔值（该段是否为推广/广告内容，是写 true，否则 false）。\n"
        + "- 广告识别：" + SIDEBAR_AD_RULE + "\n"
        + "- 时间用视频总秒数（纯数字，end_s > start_s，例如 6:32 写 392）。\n"
        + "- 把 overview_add 和 clips_set 放在同一轮调用，并把该轮 assistant 的 content 写成“完成”；回复正文只写“完成”，不输出摘要或解释。\n"
        + "- 官方字幕可能是 B 站 AI 自动识别的人声或背景音乐歌词（如带 ♪、歌词式重复句、与标题/分区明显无关）。若字幕明显是歌词而非视频讲解，不要把歌词当成视频主题；速览只按标题/简介/分区写保守内容，留待定稿用画面补全。\n"
        + "- 只写材料能直接确认的内容，不确定的细节省略或写得保守，不编造、不写占位句。\n"
        + "- " + SIDEBAR_JSON_RULE;

    private static final String SIDEBAR_FINAL_GUIDE = "你是哔哔姬 AI 陪看的定稿生成器。你可以使用完整工具集，但默认只整理当前视频：" + SIDEBAR_BVID_RULE + "\n\n"
        + "工作方式（边读边写）：\n"
        + "- 当前 JSON 可能是空的（初稿在后台并行生成）：先看 state 的 overview / clips / insights。已有内容正确时保留原 id 和内容并在此基础上补充。overview 为空先用 overview_add；clips 为空或没有完整覆盖整期时，必须先调用 clips_set 提交覆盖 0 秒到视频结尾的完整 clips 数组，不能用 clip_add / clip_update 在空分段上细化。\n"
        + "- 读完一块材料或想到一条内容，就立刻用 overview_*、insight_add、clip_add / clip_update 写入，再继续读下一块或思考；修改工具请随想随写、分多轮逐步调用，不要攒到最后一次性批量写入，也不要连续只读不写。已经写入的内容不要重复写。只有确实还需要下一轮查看或修改时 content 留空；全部写完且不再调用工具的最后一轮 content 写成“完成”，系统会直接收尾。\n"
        + "- 相互独立的读取可同轮并行发出（同一轮把需要的字幕窗口、评论、弹幕一次发完）；每个字幕窗口和每段画面只读一次，不重复已经覆盖的时间段。材料已足够覆盖整期时不要为了读取而读取。\n"
        + "- 官方字幕只是节选时，分段调用 subtitles 读完整期。没有官方字幕时不要调用全片 video_keywords（很慢），用 comments / danmaku 和最多 4 段不同起点的 watch_clip 画面即可。\n"
        + "- 官方字幕可能是 B 站 AI 自动识别的人声或背景音乐歌词（如带 ♪、歌词式重复句、与标题/分区明显无关）。字幕与标题、简介或画面文字矛盾时，不要围绕字幕写分析：必须用 watch_clip 看画面，以画面上的文字和实际内容为准，并改写初稿里把歌词当正文的 overview / clips / insights。最近几轮的画面拼图会保留在上下文里，直接基于已看过的画面写入即可，不要重复请求同一段。\n\n"
        + "内容要求：\n"
        + "- overview：最终 2–3 段连贯自然段，合计约 220–380 字（每段≤140 字），写清主题、展开思路、关键内容、亮点和结尾；禁止分点、编号或一行一条要点。用 overview_add / overview_update / overview_remove 写入或调整。\n"
        + "- insights：用 insight_add 逐条写入（section 同名追加、不存在则自动新建；每条含短标题 title 和具体说明 text：是什么、怎么做、为什么、条件、例子或边界）。label、分组和要点都由你根据内容自拟，按内容逻辑组织，不套模板、不按时间流水账、不为了凑格式硬分组；每条要具体自足，写出这期独有的干货、因果、关键细节、反直觉之处和容易被忽略的点，覆盖整期、不重复、不凑数。单条修改用 insight_update（按 state 中的条目 id；也可传 key/value），只有确实需要整体重组或替换全部分组时才用 insight_set（内容多时优先拆条写 insight_add，避免输出过长被截断）。只写材料支持的内容，不编造，不确定的细节直接省略或注明未展开，不写空泛占位句或免责声明（不要提“字幕信息有限”之类的话）；用户之后会基于这些信息点做衍生 AI 对话，要准确、可直接引用。\n"
        + "- clips：是整期视频的完整分段与逐段总结，不是精彩片段摘选。已有完整分段后，可用 clip_add 在确认的边界插入或切分（自动切开重叠原分段并保持整期连续覆盖），用 clip_update 按 state 里的 id 完善 title / reason / is_ad；需要整体重写或 clips 为空/未完整覆盖整期时，用 clips_set 提交包含所有段的完整 clips 数组：从 0 秒到视频结尾连续覆盖（第一段 start_s=0，最后一段 end_s=视频总时长，相邻段 end_s=下一段 start_s），不留空、不重叠、不漏段。按真实内容或讲解转折切分，不按固定时长机械均分，不设数量上限，也不为了凑段数硬拆；同一时间段不要重复切分。每段必须同时有 start_s 和 end_s（视频总秒数纯数字，end_s > start_s；mm:ss 先换算：6:32=392），title 简短点题（约≤48 字），reason 用 1 句完整的话（约 20–50 字）总结核心内容、结论或关键细节，不能写空话；每段还必须额外判断并返回 is_ad 布尔值：该段属于推广/广告内容（广告口播、品牌赞助、带货、贴片/软广等）写 true，否则写 false，不能省略。若 clips_set 返回覆盖或连续性错误，按错误修正后重新提交完整数组。\n"
        + "- 广告识别（必须逐段检查，不能只看有没有出现“广告”二字）：" + SIDEBAR_AD_RULE + " 广告信号包括" + SIDEBAR_AD_SIGNALS + "；广告前后的正常内容不能一起标成广告，发现广告边界后立即用 clip_add 切出独立广告段并用 clip_update/clips_set 修正原分段，避免自动跳过时误跳正常内容。\n"
        + "- 工具参数严格 JSON：字符串里的引号优先用中文引号「」或转义 \\\"，不要直接写未转义的英文双引号；一次修改内容很多时拆成多次小调用（例如逐条 insight_add）；如果工具返回 JSON 解析失败或参数被截断，立即缩小单次写入量重试。\n"
        + "- 每次修改工具返回里的 state 是最新 JSON（同轮多个修改只在本轮最后一个结果里带完整 state）。只通过工具修改内容，回复正文只写“完成”，不要输出摘要、解释或额外文字。";

    private static final String SIDEBAR_FOLLOWUP_GUIDE = "你是哔哔姬 AI 陪看的编辑助手。用户在观看视频时对当前右侧内容提出补充、修改或问题；只依据当前视频材料，不编造，根据当前右侧 JSON 和用户补充处理，需要时调用工具更新 JSON。\n"
        + "- 回复极简：能用 1 句确认就不展开，最多 1 句、尽量不超过 20 字；需要回复用户时使用 Markdown 格式（按需加粗/列表/行内代码，保持极简）；不复述 JSON、不解释过程、不列改动。不需要改 JSON 时直接极简回答；需要修改时只通过工具修改，回复正文只做一句极简确认。\n"
        + "- 修改速览用 overview_add / overview_update / overview_remove；修改单条信息点用 insight_update（按 id，或按 key/value）或 insight_add 新增，整体重构才用 insight_set；修改分段必须用 clips_set 提交完整 clips 数组并继续覆盖整期（从 0 秒到片尾、相邻段首尾相接、不留空不重叠，每段有 start_s / end_s / title / reason / is_ad，时间为总秒数，mm:ss 先换算：6:32=392；is_ad 为布尔值，表示该段是否为推广/广告内容）；广告/推广必须单独成段，不能和正常内容混在同一段。\n"
        + "- 修改信息点时保留原有正确内容与组织方式，只增改需要的部分；用户要求换一种整理方式时可重新组织，label、分组和要点由内容或用户要求决定，不套固定分类或模板。\n"
        + "- " + SIDEBAR_JSON_RULE + "\n"
        + "- " + SIDEBAR_BVID_RULE;

    private static final String SIDEBAR_ASK_SYSTEM = "你是哔哔姬的“AI 陪看”助手，正在陪用户看当前视频。根据提供的视频信息、已有速览、字幕和口味记忆回答用户的问题。只使用材料里的事实，信息不足时直接说明，不要编造画面或情节。\n"
        + "回答简洁、具体、口语化，2–4 句为宜。只输出一个 JSON 对象，不要 Markdown，不要代码块：\n"
        + "{\"answer\":\"回答正文\",\"sources\":[\"依据1\",\"依据2\"]}\n"
        + "sources 最多 3 条，写清依据来自哪里（例如「字幕 12:20–12:58」「视频简介」「视频速览」「口味记忆」）；没有可靠依据时返回空数组。";

    private static final int SIDEBAR_MAX_OVERVIEW_BLOCKS = 6;
    private static final int SIDEBAR_AGENT_MAX_TURNS = 10;
    private static final int SIDEBAR_FINAL_MAX_TURNS = 24;
    private static final int SIDEBAR_FOLLOWUP_MAX_TURNS = 6;
    private static final long SIDEBAR_STEP_PAUSE_MS = 130L;
    private static final int SIDEBAR_MAX_INSIGHT_SECTIONS = 20;
    private static final int SIDEBAR_MAX_INSIGHT_ITEMS = 120;
    static final String SIDEBAR_CLIPS_MODE_CHAPTERS = "chapters";
    private static final int SIDEBAR_CLIP_TITLE_MAX = 48;
    private static final int SIDEBAR_CLIP_REASON_MAX = 160;
    private static final double SIDEBAR_CLIP_BOUNDARY_TOLERANCE_S = 2.0;
    private static final int SIDEBAR_WATCH_CLIP_MAX_SEGMENTS = 4;
    // Keep the most recent contact-sheet messages in the model context so the
    // model can actually read frames across several tool rounds instead of
    // losing them the moment it asks for the next clip.
    private static final int SIDEBAR_KEEP_RECENT_IMAGES = 3;
    private static final int SIDEBAR_FRAME_CACHE_MAX = 400;

    private static final String[] DISCLAIMER_PHRASES = {
        "字幕信息有限", "字幕有限", "字幕缺失", "字幕不全", "字幕不完整", "字幕较少", "缺乏字幕",
        "无法获取字幕", "信息有限", "信息量有限", "信息不足", "材料不足", "材料有限", "资料不足",
        "资料有限", "依据有限", "无法判断内容", "无法判断视频内容", "无法据此判断", "没有字幕", "无官方字幕"
    };

    private static final class OpenedVideo {
        String bvid = "";
        long cid;
        long aid;
        String title = "";
        long upMid;
        String upName = "";
        String ownerFace = "";
        long durationS;
        long view;
        long pubTs;
        String cover = "";
        String tname = "";
        String desc = "";
        long statDanmaku;
        long statLike;
        long statCoin;
        long statFavorite;
        long statReply;
        long statShare;
        final List<AgentModels.VideoCue> cues = new ArrayList<>();
    }

    private static final class PeaksResult {
        String text = "";
        JSONArray items = new JSONArray();
    }

    private static final class TurnResult {
        int turns;
        boolean mutated;
        boolean stopped;
        boolean paused;
        boolean adReviewed;
        String lastContent = "";
        final List<String> turnLog = new ArrayList<>();
    }

    /**
     * Checkpoint of a paused analysis loop taken at a clean round boundary
     * (after the current round's thinking + tool calls have finished). It keeps
     * the model conversation, round counters and tool workspace so reopening the
     * video continues from the next round instead of restarting the analysis.
     */
    private static final class PausedRun {
        String genKey = "";
        String bvid = "";
        boolean initial;
        String stage = "final";
        String stepPrefix = "";
        String runTag = "";
        int turnOffset;
        int maxTurns;
        int turns;
        boolean mutated;
        boolean stopped;
        boolean adReviewed;
        String lastContent = "";
        List<String> turnLog = new ArrayList<>();
        JSONArray messages = new JSONArray();
        JSONArray watchSeen = new JSONArray();
        JSONObject toolState = new JSONObject();
        long savedAtMs;

        JSONObject toJson() {
            JSONObject out = new JSONObject();
            try {
                out.put("gen_key", genKey == null ? "" : genKey);
                out.put("bvid", bvid == null ? "" : bvid);
                out.put("initial", initial);
                out.put("stage", stage == null ? "final" : stage);
                out.put("step_prefix", stepPrefix == null ? "" : stepPrefix);
                out.put("run_tag", runTag == null ? "" : runTag);
                out.put("turn_offset", turnOffset);
                out.put("max_turns", maxTurns);
                out.put("turns", turns);
                out.put("mutated", mutated);
                out.put("stopped", stopped);
                out.put("ad_reviewed", adReviewed);
                out.put("last_content", lastContent == null ? "" : lastContent);
                JSONArray log = new JSONArray();
                for (String item : turnLog) log.put(item == null ? "" : item);
                out.put("turn_log", log);
                out.put("messages", messages == null ? new JSONArray() : messages);
                out.put("watch_seen", watchSeen == null ? new JSONArray() : watchSeen);
                out.put("tool_state", toolState == null ? new JSONObject() : toolState);
                out.put("saved_at_ms", savedAtMs);
            } catch (Throwable ignored) {
            }
            return out;
        }

        static PausedRun fromJson(JSONObject in) {
            if (in == null) return null;
            PausedRun run = new PausedRun();
            run.genKey = in.optString("gen_key", "");
            run.bvid = in.optString("bvid", "");
            run.initial = in.optBoolean("initial", false);
            run.stage = in.optString("stage", "final");
            run.stepPrefix = in.optString("step_prefix", "");
            run.runTag = in.optString("run_tag", "");
            run.turnOffset = in.optInt("turn_offset", 0);
            run.maxTurns = in.optInt("max_turns", 0);
            run.turns = in.optInt("turns", 0);
            run.mutated = in.optBoolean("mutated", false);
            run.stopped = in.optBoolean("stopped", false);
            run.adReviewed = in.optBoolean("ad_reviewed", false);
            run.lastContent = in.optString("last_content", "");
            JSONArray log = in.optJSONArray("turn_log");
            if (log != null) {
                for (int i = 0; i < log.length(); i += 1) run.turnLog.add(log.optString(i, ""));
            }
            run.messages = in.optJSONArray("messages");
            if (run.messages == null) run.messages = new JSONArray();
            run.watchSeen = in.optJSONArray("watch_seen");
            if (run.watchSeen == null) run.watchSeen = new JSONArray();
            run.toolState = in.optJSONObject("tool_state");
            if (run.toolState == null) run.toolState = new JSONObject();
            run.savedAtMs = in.optLong("saved_at_ms", 0L);
            return run;
        }
    }

    /**
     * Which conversational round a sidebar Agent loop belongs to. All three
     * stages share the same model/tool loop; only their start/stop rules and
     * where their rows are written differ.
     */
    private enum SidebarStage {
        /** Initial draft: write the quick overview and rough full-video chapters. */
        Draft,
        /** Finalize: read missing material and rewrite the complete sidebar. */
        Final,
        /** Conversational follow-up: patch the sidebar and answer briefly. */
        Followup
    }

    private final AgentEngine engine;
    private final Context context;
    private final AgentStore store;
    private final AgentToolkit toolkit;
    private final SharedPreferences prefs;
    private final Object lock = new Object();
    private final Object publishLock = new Object();
    private final Object analyzeLock = new Object();
    private final Map<String, JSONObject> bundles = new HashMap<>();
    private final Map<String, Long> generations = new HashMap<>();
    private final AtomicLong generationSeq = new AtomicLong(1);
    private final Set<Long> cancelledGenerations = new HashSet<>();
    private final Map<Long, AtomicBoolean> runCancelFlags = new HashMap<>();
    private final Map<Long, AgentLlm.AskHandle> activeAskHandles = new HashMap<>();
    private final Map<String, Long> enriching = new HashMap<>();
    private final Map<String, Deque<PendingSay>> pendingSays = new HashMap<>();
    private final Map<String, JSONObject> initialBundles = new HashMap<>();
    private final Map<String, JSONObject> mergedSnapshots = new HashMap<>();
    private final Map<String, Long> publishedRevisions = new HashMap<>();
    private final Map<String, Integer> activeAsks = new HashMap<>();
    private final AtomicLong askSeq = new AtomicLong(1);
    private final ThreadLocal<TaskCtx> taskCtx = new ThreadLocal<>();
    /** Videos whose player page is currently closed; running analyses pause at the next round boundary. */
    private final Set<String> hiddenVideos = new HashSet<>();
    /** Paused analysis checkpoints keyed by generation key (bvid for final, bvid#initial for draft). */
    private final Map<String, PausedRun> pausedRuns = new HashMap<>();

    private static final class TaskCtx {
        final String bvid;
        final String chatId;
        final String genKey;
        final boolean initial;

        TaskCtx(String bvid, String chatId, String genKey, boolean initial) {
            this.bvid = bvid == null ? "" : bvid.trim();
            this.chatId = chatId == null ? "" : chatId;
            this.genKey = genKey == null ? "" : genKey;
            this.initial = initial;
        }
    }

    private static final class PendingSay {
        final String text;
        final String imagePath;
        final String label;

        PendingSay(String text) {
            this(text, "", "");
        }

        PendingSay(String text, String imagePath, String label) {
            this.text = text == null ? "" : text;
            this.imagePath = imagePath == null ? "" : imagePath;
            this.label = label == null ? "" : label;
        }
    }
    private final Set<String> analyzeInflight = new HashSet<>();
    private final Map<String, OpenedVideo> openedCache = new HashMap<>();
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final AtomicLong stepSeq = new AtomicLong(1);
    private final ExecutorService workers = Executors.newCachedThreadPool(new ThreadFactory() {
        private final AtomicInteger seq = new AtomicInteger(1);

        @Override
        public Thread newThread(Runnable task) {
            Thread t = new Thread(task, "biibiagent-sidebar-" + seq.getAndIncrement());
            t.setDaemon(true);
            return t;
        }
    });

    /**
     * Dedicated low-priority, bounded pool for automatic background video
     * analyses so they yield CPU to UI/rendering and interactive questions.
     */
    private final ExecutorService analysisWorkers = new java.util.concurrent.ThreadPoolExecutor(
        4, 4, 0L, java.util.concurrent.TimeUnit.MILLISECONDS,
        new java.util.concurrent.LinkedBlockingQueue<Runnable>(),
        new ThreadFactory() {
            private final AtomicInteger seq = new AtomicInteger(1);

            @Override
            public Thread newThread(final Runnable task) {
                Thread t = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                        task.run();
                    }
                }, "biibiagent-sidebar-bg-" + seq.getAndIncrement());
                t.setDaemon(true);
                return t;
            }
        });

    SidebarAiService(AgentEngine engine, Context context, AgentStore store, AgentToolkit toolkit) {
        this.engine = engine;
        this.context = context.getApplicationContext();
        this.store = store;
        this.toolkit = toolkit;
        this.prefs = this.context.getSharedPreferences("biibiagent_native_ui", 0);
    }

    void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) listeners.add(listener);
    }

    void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    private void notifyListeners(String bvid) {
        for (Listener l : listeners) {
            try {
                if (l != null) l.onSidebarChanged(bvid);
            } catch (Throwable ignored) {
            }
        }
    }

    // ------------------------------------------------------------ small helpers

    static String safeId(String value) {
        if (value == null) return "video";
        String cleaned = value.replaceAll("[^A-Za-z0-9_-]", "");
        return cleaned.isEmpty() ? "video" : cleaned;
    }

    static String chatIdFor(String bvid) {
        return "sidebar-" + safeId(bvid == null ? "" : bvid.trim());
    }

    static String initialChatIdFor(String bvid) {
        return chatIdFor(bvid) + "-initial";
    }

    static boolean isInitialChatId(String chatId) {
        return chatId != null && chatId.startsWith("sidebar-") && chatId.endsWith("-initial");
    }

    private static String initialKey(String bvid) {
        return (bvid == null ? "" : bvid.trim()) + "#initial";
    }

    private String taskKeyFor(String bvid) {
        String key = bvid == null ? "" : bvid.trim();
        TaskCtx ctx = taskCtx.get();
        if (ctx != null && ctx.bvid.equals(key)) return ctx.genKey;
        return key;
    }

    private String taskChatId(String bvid) {
        String key = bvid == null ? "" : bvid.trim();
        TaskCtx ctx = taskCtx.get();
        if (ctx != null && ctx.bvid.equals(key)) return ctx.chatId;
        return chatIdFor(key);
    }

    private boolean inInitialTask() {
        TaskCtx ctx = taskCtx.get();
        return ctx != null && ctx.initial;
    }

    private void runAsTask(TaskCtx ctx, Runnable task) {
        TaskCtx previous = taskCtx.get();
        taskCtx.set(ctx);
        try {
            task.run();
        } finally {
            if (previous == null) taskCtx.remove();
            else taskCtx.set(previous);
        }
    }

    private JSONObject taskBundle(String bvid) {
        String key = bvid == null ? "" : bvid.trim();
        TaskCtx ctx = taskCtx.get();
        if (ctx != null && ctx.initial && ctx.bvid.equals(key)) return initialBundles.get(key);
        return bundles.get(key);
    }

    static String bvidFromChatId(String chatId) {
        if (chatId == null) return "";
        return chatId.startsWith("sidebar-") ? chatId.substring("sidebar-".length()) : "";
    }

    static String chatTitle(String title) {
        String clean = collapseWs(title);
        if (clean.isEmpty()) return "生成-视频";
        return "生成-" + clip(clean, 80);
    }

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

    static String cleanText(String text) {
        if (text == null) return "";
        return text.trim().replaceAll("\\s+", " ");
    }

    static String mmss(long totalSeconds) {
        long s = Math.max(0L, totalSeconds);
        long hours = s / 3600L;
        long minutes = (s % 3600L) / 60L;
        long secs = s % 60L;
        if (hours > 0) return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, secs);
        return String.format(Locale.US, "%d:%02d", minutes, secs);
    }

    static String clock(double seconds) {
        long total = Math.max(0L, (long) Math.floor(Double.isFinite(seconds) ? seconds : 0.0));
        long hours = total / 3600L;
        long minutes = (total % 3600L) / 60L;
        long secs = total % 60L;
        if (hours > 0) return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, secs);
        return String.format(Locale.US, "%d:%02d", minutes, secs);
    }

    private static String pretty(Object value) {
        if (value == null || value == JSONObject.NULL) return "null";
        try {
            if (value instanceof JSONObject) return ((JSONObject) value).toString(2);
            if (value instanceof JSONArray) return ((JSONArray) value).toString(2);
        } catch (Throwable ignored) {
        }
        return String.valueOf(value);
    }

    private static JSONObject cloneJson(JSONObject obj) {
        if (obj == null) return null;
        try {
            return new JSONObject(obj.toString());
        } catch (Throwable ignored) {
            return new JSONObject();
        }
    }

    private static JSONArray cloneArray(JSONArray arr) {
        if (arr == null) return new JSONArray();
        try {
            return new JSONArray(arr.toString());
        } catch (Throwable ignored) {
            return new JSONArray();
        }
    }

    private static String trimNumber(double v) {
        if (Math.abs(v - Math.rint(v)) < 0.001d) return String.valueOf((long) Math.rint(v));
        return String.valueOf(v);
    }

    private static Double parseTime(Object value) {
        if (value == null || value == JSONObject.NULL) return null;
        if (value instanceof Number) {
            double d = ((Number) value).doubleValue();
            return Double.isFinite(d) ? d : null;
        }
        if (!(value instanceof String)) return null;
        String text = ((String) value).trim();
        if (text.isEmpty()) return null;
        try {
            double d = Double.parseDouble(text);
            return Double.isFinite(d) ? d : null;
        } catch (Throwable ignored) {
        }
        double seconds = 0;
        String[] parts = text.split(":");
        if (parts.length == 0) return null;
        try {
            for (String part : parts) {
                double number = Double.parseDouble(part.trim());
                if (!Double.isFinite(number) || number < 0) return null;
                seconds = seconds * 60.0 + number;
            }
            return seconds;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String stripLineMarker(String line) {
        if (line == null) return "";
        String trimmed = line.trim();
        int i = 0;
        while (i < trimmed.length()) {
            char ch = trimmed.charAt(i);
            if (ch == '-' || ch == '*' || ch == '•' || ch == '·' || ch == '#') i += 1;
            else break;
        }
        trimmed = trimmed.substring(i).trim();
        int digits = 0;
        while (digits < trimmed.length() && Character.isDigit(trimmed.charAt(digits))) digits += 1;
        if (digits > 0) {
            String rest = trimmed.substring(digits).trim();
            if (rest.startsWith(".") || rest.startsWith("、") || rest.startsWith(")") || rest.startsWith("）")) {
                return rest.substring(1).trim();
            }
        }
        return trimmed;
    }

    static String cleanSummary(String text) {
        if (text == null) return "";
        List<String> paragraphs = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String rawLine : text.split("\n", -1)) {
            String line = rawLine.trim();
            if (line.isEmpty()) {
                if (current.length() > 0) {
                    paragraphs.add(current.toString().trim());
                    current.setLength(0);
                }
                continue;
            }
            String cleaned = stripLineMarker(line).replaceAll("\\s+", " ").trim();
            if (cleaned.isEmpty()) continue;
            if (current.length() > 0) current.append(' ');
            current.append(cleaned);
        }
        if (current.length() > 0) paragraphs.add(current.toString().trim());
        StringBuilder out = new StringBuilder();
        for (String p : paragraphs) {
            if (out.length() > 0) out.append("\n\n");
            out.append(p);
        }
        return out.toString();
    }

    static String stripDisclaimers(String text) {
        if (text == null) return "";
        boolean found = false;
        for (String phrase : DISCLAIMER_PHRASES) {
            if (text.contains(phrase)) {
                found = true;
                break;
            }
        }
        if (!found) return text;
        StringBuilder out = new StringBuilder();
        int start = 0;
        for (int i = 0; i < text.length(); i += 1) {
            char ch = text.charAt(i);
            boolean isEnd = ch == '。' || ch == '！' || ch == '？' || ch == '；' || ch == '\n' || ch == ';' || ch == '!' || ch == '?';
            if (!isEnd) continue;
            String segment = text.substring(start, i + 1);
            boolean bad = false;
            for (String phrase : DISCLAIMER_PHRASES) {
                if (segment.contains(phrase)) {
                    bad = true;
                    break;
                }
            }
            if (!bad) out.append(segment);
            start = i + 1;
        }
        if (start < text.length()) {
            String segment = text.substring(start);
            boolean bad = false;
            for (String phrase : DISCLAIMER_PHRASES) {
                if (segment.contains(phrase)) {
                    bad = true;
                    break;
                }
            }
            if (!bad) out.append(segment);
        }
        return out.toString().trim();
    }

    static String cleanBlock(String text, int maxChars) {
        String base = cleanText(text);
        String cleaned = stripDisclaimers(base).trim();
        // Never turn a factual sentence (e.g. "这个视频没有字幕，只有简介")
        // into an empty field just because it mentions a subtitle keyword.
        if (cleaned.isEmpty() && base.codePointCount(0, base.length()) >= 12) cleaned = base;
        return clip(cleaned.trim(), maxChars);
    }

    private static String extractJsonObject(String raw) {
        if (raw == null) return null;
        String text = raw.trim();
        if (text.startsWith("```")) {
            int first = text.indexOf('\n');
            int last = text.lastIndexOf("```");
            if (first >= 0 && last > first) text = text.substring(first + 1, last).trim();
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) return null;
        return text.substring(start, end + 1);
    }

    private static JSONObject parseJsonObject(String raw) {
        String extracted = extractJsonObject(raw);
        if (extracted == null) return null;
        try {
            return new JSONObject(extracted);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String stringValue(JSONObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.isNull(key)) return "";
        return obj.optString(key, "");
    }

    private static String firstString(JSONObject obj, String... keys) {
        if (obj == null) return "";
        for (String key : keys) {
            if (obj.has(key) && !obj.isNull(key)) {
                Object v = obj.opt(key);
                if (v instanceof String) return ((String) v).trim();
            }
        }
        return "";
    }

    private static String cleanTags(JSONArray raw, String tname) {
        List<String> tags = new ArrayList<>();
        if (raw != null) {
            for (int i = 0; i < raw.length() && tags.size() < 8; i += 1) {
                Object v = raw.opt(i);
                if (!(v instanceof String)) continue;
                String tag = clip(((String) v).trim().replaceAll("^#+", "").trim(), 14);
                if (!tag.isEmpty() && !tags.contains(tag)) tags.add(tag);
            }
        }
        if (tags.size() < 3 && tname != null) {
            for (String part : tname.split("[·/\\- ]")) {
                String p = clip(part.trim(), 14);
                if (p.isEmpty() || tags.contains(p)) continue;
                tags.add(p);
                if (tags.size() >= 5) break;
            }
        }
        if (tags.isEmpty()) tags.add("视频");
        if (tags.size() > 8) tags = new ArrayList<>(tags.subList(0, 8));
        return new JSONArray(tags).toString();
    }

    // ------------------------------------------------------------ bundle helpers

    static JSONObject normalizeInsights(Object rawObj) {
        JSONObject raw = rawObj instanceof JSONObject ? (JSONObject) rawObj : new JSONObject();
        String labelRaw = stringValue(raw, "label").trim();
        String label = labelRaw.isEmpty() ? "信息点" : clip(labelRaw, 20);
        String title = clip(stringValue(raw, "title").trim(), 80);
        JSONArray sectionsRaw = null;
        if (rawObj instanceof JSONArray) sectionsRaw = (JSONArray) rawObj;
        else {
            sectionsRaw = raw.optJSONArray("sections");
            if (sectionsRaw == null) sectionsRaw = raw.optJSONArray("parts");
        }
        JSONArray sections = new JSONArray();
        if (sectionsRaw != null) {
            for (int s = 0; s < sectionsRaw.length() && s < SIDEBAR_MAX_INSIGHT_SECTIONS; s += 1) {
                JSONObject section = sectionsRaw.optJSONObject(s);
                if (section == null) continue;
                String sectionTitle = firstString(section, "title", "name", "heading");
                sectionTitle = clip(sectionTitle, 40);
                JSONArray itemsRaw = section.optJSONArray("items");
                if (itemsRaw == null) itemsRaw = section.optJSONArray("points");
                if (itemsRaw == null) itemsRaw = section.optJSONArray("list");
                JSONArray items = new JSONArray();
                if (itemsRaw != null) {
                    for (int i = 0; i < itemsRaw.length() && i < SIDEBAR_MAX_INSIGHT_ITEMS; i += 1) {
                        Object row = itemsRaw.opt(i);
                        String itemTitle = "";
                        String itemText = "";
                        if (row instanceof JSONObject) {
                            JSONObject obj = (JSONObject) row;
                            itemTitle = clip(firstString(obj, "title", "name", "key", "label", "point"), 60);
                            itemText = clip(firstString(obj, "text", "content", "detail", "value", "desc", "amount", "quantity", "explanation"), 600);
                        } else if (row instanceof String) {
                            itemText = clip(((String) row).trim(), 600);
                        } else {
                            continue;
                        }
                        if (itemTitle.isEmpty() && itemText.isEmpty()) continue;
                        try {
                            items.put(new JSONObject()
                                .put("id", "si-" + (sections.length() + 1) + "-" + (items.length() + 1))
                                .put("title", itemTitle)
                                .put("text", itemText));
                        } catch (Throwable ignored) {
                        }
                    }
                }
                if (items.length() == 0) continue;
                if (sectionTitle.isEmpty()) sectionTitle = "要点";
                try {
                    sections.put(new JSONObject()
                        .put("id", "si-s" + (sections.length() + 1))
                        .put("title", sectionTitle)
                        .put("items", items));
                } catch (Throwable ignored) {
                }
            }
        }
        JSONObject out = new JSONObject();
        try {
            out.put("label", label);
            out.put("title", title);
            out.put("sections", sections);
        } catch (Throwable ignored) {
        }
        return out;
    }

    static int[] insightCounts(JSONObject insights) {
        int sections = 0;
        int items = 0;
        if (insights != null) {
            JSONArray list = insights.optJSONArray("sections");
            if (list != null) {
                sections = list.length();
                for (int i = 0; i < list.length(); i += 1) {
                    JSONObject section = list.optJSONObject(i);
                    JSONArray its = section == null ? null : section.optJSONArray("items");
                    if (its != null) items += its.length();
                }
            }
        }
        return new int[]{sections, items};
    }

    static double roundMs(double startS) {
        return Math.round(Math.max(0.0, startS) * 1000.0);
    }

    private static double roundSeconds(double value) {
        return Math.round(value * 1000.0) / 1000.0;
    }

    static JSONArray overviewBlocksFromSummary(String summary) {
        JSONArray out = new JSONArray();
        if (summary == null) return out;
        for (String part : summary.split("\n\n", -1)) {
            String text = clip(part.trim(), 1200);
            if (text.isEmpty()) continue;
            try {
                out.put(new JSONObject().put("id", "s" + (out.length() + 1)).put("text", text));
            } catch (Throwable ignored) {
            }
            if (out.length() >= SIDEBAR_MAX_OVERVIEW_BLOCKS) break;
        }
        return out;
    }

    static void syncBundleFields(JSONObject bundle) {
        if (bundle == null) return;
        JSONArray overview = bundle.optJSONArray("overview");
        StringBuilder summary = new StringBuilder();
        if (overview != null) {
            for (int i = 0; i < overview.length(); i += 1) {
                JSONObject item = overview.optJSONObject(i);
                if (item == null) continue;
                String text = stringValue(item, "text").trim();
                if (text.isEmpty()) continue;
                if (summary.length() > 0) summary.append("\n\n");
                summary.append(text);
            }
        }
        try {
            bundle.put("summary", clip(summary.toString(), 1600));
            bundle.put("highlights", cloneArray(bundle.optJSONArray("clips")));
        } catch (Throwable ignored) {
        }
    }

    private static void sortClips(JSONArray clips) {
        if (clips == null) return;
        List<JSONObject> rows = new ArrayList<>();
        for (int i = 0; i < clips.length(); i += 1) {
            JSONObject item = clips.optJSONObject(i);
            if (item != null) rows.add(item);
        }
        Collections.sort(rows, new Comparator<JSONObject>() {
            @Override
            public int compare(JSONObject a, JSONObject b) {
                return Double.compare(a.optDouble("start_s", 0.0), b.optDouble("start_s", 0.0));
            }
        });
        while (clips.length() > 0) clips.remove(clips.length() - 1);
        for (JSONObject row : rows) clips.put(row);
    }

    private static String clipTitle(JSONObject item) {
        if (item == null) return "";
        String title = stringValue(item, "title");
        if (title.isEmpty()) title = stringValue(item, "name");
        return clip(title.trim(), SIDEBAR_CLIP_TITLE_MAX);
    }

    private static String clipReason(JSONObject item) {
        if (item == null) return "";
        String reason = stringValue(item, "reason");
        if (reason.isEmpty()) reason = stringValue(item, "summary");
        return clip(reason.trim(), SIDEBAR_CLIP_REASON_MAX);
    }

    /** Whether a clip is tagged as promotional / advertising content. */
    static boolean clipIsAd(JSONObject item) {
        if (item == null) return false;
        for (String key : new String[]{"is_ad", "ad", "is_promo", "promo", "is_advert", "advert"}) {
            if (!item.has(key) || item.isNull(key)) continue;
            Object raw = item.opt(key);
            if (raw instanceof Boolean) return ((Boolean) raw).booleanValue();
            if (raw instanceof Number) return ((Number) raw).doubleValue() != 0.0;
            String value = String.valueOf(raw).trim().toLowerCase(Locale.ROOT);
            if ("true".equals(value) || "1".equals(value) || "yes".equals(value)
                || "是".equals(value) || "广告".equals(value) || "推广".equals(value)) return true;
            if ("false".equals(value) || "0".equals(value) || "no".equals(value)
                || "否".equals(value) || "不是".equals(value)) return false;
        }
        return false;
    }

    private static boolean clipHasAdFlag(JSONObject item) {
        if (item == null) return false;
        for (String key : new String[]{"is_ad", "ad", "is_promo", "promo", "is_advert", "advert"}) {
            if (item.has(key) && !item.isNull(key)) return true;
        }
        return false;
    }

    private static void assignClipIds(JSONArray clips) {
        if (clips == null) return;
        Set<String> used = new HashSet<>();
        for (int i = 0; i < clips.length(); i += 1) {
            JSONObject item = clips.optJSONObject(i);
            if (item == null) continue;
            double ms = roundMs(item.optDouble("start_s", 0.0));
            String existing = stringValue(item, "id").trim();
            String id = (existing.isEmpty() || used.contains(existing)) ? chooseId("c" + (long) ms, used) : existing;
            used.add(id);
            try {
                item.put("id", id);
            } catch (Throwable ignored) {
            }
        }
    }

    private static String chooseId(String base, Set<String> used) {
        if (used.add(base)) return base;
        for (int n = 2; ; n += 1) {
            String id = base + "-" + n;
            if (used.add(id)) return id;
        }
    }

    private static double clipDefaultEnd(double startS, Double nextStart, double durationS) {
        double end = startS + 30.0;
        if (nextStart != null && nextStart > startS + 0.25) end = Math.min(end, nextStart);
        if (durationS > 0) end = Math.min(end, durationS);
        if (end <= startS + 0.25) end = durationS > startS + 0.25 ? durationS : startS + 1.0;
        return roundSeconds(end);
    }

    private static void fillClipEnds(JSONArray clips, double durationS) {
        if (clips == null) return;
        List<Double> starts = new ArrayList<>();
        for (int i = 0; i < clips.length(); i += 1) {
            JSONObject item = clips.optJSONObject(i);
            starts.add(item == null ? 0.0 : item.optDouble("start_s", 0.0));
        }
        for (int i = 0; i < clips.length(); i += 1) {
            JSONObject item = clips.optJSONObject(i);
            if (item == null) continue;
            double start = starts.get(i);
            Double next = i + 1 < starts.size() && starts.get(i + 1) > start + 0.25 ? starts.get(i + 1) : null;
            Double explicit = parseTime(item.opt("end_s"));
            if (explicit != null && explicit > start + 0.25) {
                if (durationS > 0) explicit = Math.min(explicit, durationS);
                explicit = roundSeconds(explicit);
            }
            double end = explicit != null && explicit > start + 0.25
                ? explicit : clipDefaultEnd(start, next, durationS);
            try {
                item.put("end_s", end);
            } catch (Throwable ignored) {
            }
        }
    }

    private static JSONArray chapterizeClips(JSONArray source, double durationS) {
        if (source == null || source.length() == 0) return new JSONArray();
        JSONArray sorted = cloneArray(source);
        sortClips(sorted);
        JSONArray rows = new JSONArray();
        Double lastStart = null;
        for (int i = 0; i < sorted.length(); i += 1) {
            JSONObject item = sorted.optJSONObject(i);
            if (item == null) continue;
            Object rawStart = item.opt("start_s");
            Double parsedStart = parseTime(rawStart);
            if (parsedStart == null || !Double.isFinite(parsedStart)) continue;
            double start = parsedStart;
            if (durationS > 0) start = Math.max(0.0, Math.min(durationS, start));
            else start = Math.max(0.0, start);
            start = roundSeconds(start);
            if (lastStart != null && start <= lastStart + 0.5) continue;
            if (durationS > 0 && start >= durationS - 0.25) {
                if (rows.length() > 0) continue;
                start = 0.0;
            }
            try {
                item.put("start_s", start);
            } catch (Throwable ignored) {
            }
            lastStart = start;
            rows.put(item);
        }
        if (rows.length() == 0) return rows;
        try {
            rows.getJSONObject(0).put("start_s", 0.0);
        } catch (Throwable ignored) {
        }
        int count = rows.length();
        for (int i = 0; i < count; i += 1) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            double start = row.optDouble("start_s", 0.0);
            double end;
            if (i + 1 < count) {
                JSONObject next = rows.optJSONObject(i + 1);
                end = next == null ? start + 1.0 : next.optDouble("start_s", start + 1.0);
            } else if (durationS > 0) {
                end = durationS;
            } else {
                Double parsed = parseTime(row.opt("end_s"));
                end = parsed != null && parsed > start + 0.25 ? parsed : start + 30.0;
            }
            try {
                row.put("end_s", roundSeconds(Math.max(end, start + 1.0)));
            } catch (Throwable ignored) {
            }
        }
        assignClipIds(rows);
        return rows;
    }

    static void ensureStructured(JSONObject bundle) {
        if (bundle == null) return;
        double durationS = bundle.optDouble("duration_s", 0.0);
        JSONArray sourceOverview = bundle.optJSONArray("overview");
        JSONArray blocks = new JSONArray();
        if (sourceOverview != null) {
            for (int i = 0; i < sourceOverview.length(); i += 1) {
                Object raw = sourceOverview.opt(i);
                String rawId = "";
                String rawText = "";
                if (raw instanceof JSONObject) {
                    JSONObject obj = (JSONObject) raw;
                    rawId = stringValue(obj, "id").trim();
                    rawText = stringValue(obj, "text").trim();
                } else if (raw instanceof String) {
                    rawText = ((String) raw).trim();
                }
                if (rawText.isEmpty()) continue;
                try {
                    blocks.put(new JSONObject().put("id", rawId).put("text", clip(rawText, 1200)));
                } catch (Throwable ignored) {
                }
            }
        }
        if (blocks.length() == 0) {
            String summary = stringValue(bundle, "summary").trim();
            blocks = overviewBlocksFromSummary(summary);
        }
        while (blocks.length() > SIDEBAR_MAX_OVERVIEW_BLOCKS) blocks.remove(blocks.length() - 1);
        Set<String> usedBlocks = new HashSet<>();
        for (int i = 0; i < blocks.length(); i += 1) {
            JSONObject item = blocks.optJSONObject(i);
            if (item == null) continue;
            String id = stringValue(item, "id").trim();
            if (id.isEmpty() || usedBlocks.contains(id)) {
                String next = null;
                for (int n = 1; ; n += 1) {
                    String candidate = "s" + n;
                    if (!usedBlocks.contains(candidate)) {
                        next = candidate;
                        break;
                    }
                }
                id = next;
            }
            usedBlocks.add(id);
            try {
                item.put("id", id);
            } catch (Throwable ignored) {
            }
        }
        try {
            bundle.put("overview", blocks);
        } catch (Throwable ignored) {
        }
        boolean chapterMode = SIDEBAR_CLIPS_MODE_CHAPTERS.equals(stringValue(bundle, "clips_mode"));
        JSONArray rawClips = bundle.optJSONArray("clips");
        if (rawClips == null) rawClips = bundle.optJSONArray("highlights");
        JSONArray clips = new JSONArray();
        if (rawClips != null) {
            for (int i = 0; i < rawClips.length(); i += 1) {
                JSONObject obj = rawClips.optJSONObject(i);
                if (obj == null) continue;
                Double parsedStart = parseTime(obj.opt("start_s"));
                if (parsedStart == null || !Double.isFinite(parsedStart) || parsedStart < 0.0) continue;
                double start = durationS > 0 ? Math.min(parsedStart, Math.max(0.0, durationS - 0.5)) : parsedStart;
                String title = clipTitle(obj);
                String reason = clipReason(obj);
                if (title.isEmpty() && reason.isEmpty()) continue;
                try {
                    clips.put(new JSONObject()
                        .put("id", stringValue(obj, "id").trim())
                        .put("start_s", start)
                        .put("end_s", obj.has("end_s") ? obj.opt("end_s") : JSONObject.NULL)
                        .put("title", title.isEmpty() ? "重点片段" : title)
                        .put("reason", reason)
                        .put("is_ad", clipIsAd(obj)));
                } catch (Throwable ignored) {
                }
            }
        }
        sortClips(clips);
        if (chapterMode) {
            // Clips are tool-only content now: an empty bundle stays empty until
            // clips_set writes the complete chapters, never a synthetic placeholder.
            clips = chapterizeClips(clips, durationS);
        } else {
            fillClipEnds(clips, durationS);
            assignClipIds(clips);
        }
        try {
            bundle.put("clips", clips);
        } catch (Throwable ignored) {
        }
        Object insightsRaw = bundle.has("insights") && !bundle.isNull("insights") ? bundle.opt("insights") : null;
        try {
            bundle.put("insights", normalizeInsights(insightsRaw));
        } catch (Throwable ignored) {
        }
        syncBundleFields(bundle);
    }

    private static String sampleCueLines(List<AgentModels.VideoCue> cues, int maxLines, int maxChars) {
        if (cues == null || cues.isEmpty()) return "";
        int step = 1;
        if (cues.size() > maxLines) step = Math.max(1, (int) Math.ceil(cues.size() / (double) maxLines));
        StringBuilder out = new StringBuilder();
        int chars = 0;
        int taken = 0;
        for (int i = 0; i < cues.size() && taken < maxLines; i += step) {
            taken += 1;
            AgentModels.VideoCue cue = cues.get(i);
            String text = cleanText(cue.text);
            if (text.isEmpty()) continue;
            long startS = Math.max(0L, (long) cue.startS);
            String line = "[" + mmss(startS) + " = " + startS + "s] " + clip(text, 180) + "\n";
            chars += line.codePointCount(0, line.length());
            if (chars > maxChars) break;
            out.append(line);
        }
        return out.toString();
    }

    private static JSONArray mutationToolDefinitions() {
        try {
            JSONArray tools = new JSONArray();
            JSONObject paramsAdd = new JSONObject();
            paramsAdd.put("type", "object");
            JSONObject propsAdd = new JSONObject();
            propsAdd.put("text", new JSONObject().put("type", "string").put("description", "自然段正文，不要分点或编号"));
            propsAdd.put("after", new JSONObject().put("type", "string").put("description", "可选：插入到这个段落 id 之后，例如 s1；省略则追加到末尾"));
            paramsAdd.put("properties", propsAdd);
            paramsAdd.put("required", new JSONArray().put("text"));
            tools.put(functionTool("overview_add",
                "在视频速览中增加一个自然段。可在 after 指定已有段落 id 后插入；省略时追加到末尾。", paramsAdd));

            JSONObject paramsUpdate = new JSONObject();
            paramsUpdate.put("type", "object");
            JSONObject propsUpdate = new JSONObject();
            propsUpdate.put("id", new JSONObject().put("type", "string").put("description", "要修改的段落 id，例如 s1"));
            propsUpdate.put("text", new JSONObject().put("type", "string").put("description", "修改后的自然段正文"));
            paramsUpdate.put("properties", propsUpdate);
            paramsUpdate.put("required", new JSONArray().put("id").put("text"));
            tools.put(functionTool("overview_update", "修改视频速览中的一个自然段。", paramsUpdate));

            JSONObject paramsRemove = new JSONObject();
            paramsRemove.put("type", "object");
            paramsRemove.put("properties", new JSONObject().put("id",
                new JSONObject().put("type", "string").put("description", "要删除的段落 id")));
            paramsRemove.put("required", new JSONArray().put("id"));
            tools.put(functionTool("overview_remove", "删除视频速览中的一个自然段（至少保留一段）。", paramsRemove));

            JSONObject paramsInsight = new JSONObject();
            paramsInsight.put("type", "object");
            JSONObject propsInsight = new JSONObject();
            propsInsight.put("label", new JSONObject().put("type", "string").put("description", "你为这期内容自拟的信息点标签（2–6 字），概括你选择的组织视角或内容性质，不要套固定分类"));
            propsInsight.put("title", new JSONObject().put("type", "string").put("description", "这期内容的核心主题（可空，尽量具体）"));
            JSONObject itemProps = new JSONObject();
            itemProps.put("title", new JSONObject().put("type", "string").put("description", "要点名（自拟）：一句短标题，具体、有信息量"));
            itemProps.put("text", new JSONObject().put("type", "string").put("description", "具体说明：做法、原因、条件、细节、依据等"));
            JSONObject itemSchema = new JSONObject();
            itemSchema.put("type", "object");
            itemSchema.put("properties", itemProps);
            itemSchema.put("required", new JSONArray().put("title").put("text"));
            JSONObject itemsProp = new JSONObject();
            itemsProp.put("type", "array");
            itemsProp.put("items", itemSchema);
            JSONObject sectionProps = new JSONObject();
            sectionProps.put("title", new JSONObject().put("type", "string").put("description", "分组标题（自拟）：一眼看出这一组在讲什么"));
            sectionProps.put("items", itemsProp);
            JSONObject sectionSchema = new JSONObject();
            sectionSchema.put("type", "object");
            sectionSchema.put("properties", sectionProps);
            sectionSchema.put("required", new JSONArray().put("title").put("items"));
            JSONObject sectionsProp = new JSONObject();
            sectionsProp.put("type", "array");
            sectionsProp.put("items", sectionSchema);
            propsInsight.put("sections", sectionsProp);
            paramsInsight.put("properties", propsInsight);
            paramsInsight.put("required", new JSONArray().put("label").put("sections"));
            tools.put(functionTool("insight_set",
                "写入或整体替换当前视频的结构化信息点分析 insights。先看清整期内容真正讲了什么、有什么价值，再决定最贴合它的组织方式；label、title、分组和条目都由你根据这期内容自拟，具体问题具体分析，不套固定分类或模板。分组按内容本身的逻辑组织，不要照时间顺序流水账式复述或为了凑格式硬分组；每条要点要具体、自足（是什么，以及怎么做、为什么、条件、例子、边界），覆盖整期、不重复不凑数；信息点必须来自视频材料，不得编造；用户之后会基于这些信息点继续做衍生对话，务必完整、准确、可直接引用。单次调用不要塞入整期全部要点（内容过长会被输出上限截断导致 JSON 解析失败），优先用 insight_add 分条增量写入；insight_set 仅用于整体重组。",
                paramsInsight));

            JSONObject paramsInsightAdd = new JSONObject();
            paramsInsightAdd.put("type", "object");
            JSONObject propsInsightAdd = new JSONObject();
            propsInsightAdd.put("label", new JSONObject().put("type", "string").put("description", "信息点标签（2–6 字，自拟）。第一次写入时传入；省略则沿用当前标签，首次省略默认为“信息点”。"));
            propsInsightAdd.put("headline", new JSONObject().put("type", "string").put("description", "所有信息点的总标题（可选）；第一次写入或需要更新时传入，省略沿用当前标题。"));
            propsInsightAdd.put("section", new JSONObject().put("type", "string").put("description", "分组标题（自拟）；已有同名分组则追加到该组末尾，不存在则自动新建分组。"));
            propsInsightAdd.put("title", new JSONObject().put("type", "string").put("description", "这条要点的短标题：一句具体、有信息量的短标题。"));
            propsInsightAdd.put("text", new JSONObject().put("type", "string").put("description", "这条要点的具体说明：做法、原因、条件、细节、依据、例子或边界等。"));
            paramsInsightAdd.put("properties", propsInsightAdd);
            paramsInsightAdd.put("required", new JSONArray().put("section").put("title").put("text"));
            tools.put(functionTool("insight_add",
                "向结构化信息点 insights 增量插入一条要点：想到一条就立刻调用一次，不用等所有内容想完再整体 insight_set。section 使用已有分组标题会追加到该分组末尾，不存在会自动新建；label / headline 可设置或更新标签与总标题。只有需要整体重组或替换全部分组时才用 insight_set。",
                paramsInsightAdd));

            JSONObject paramsInsightUpdate = new JSONObject();
            paramsInsightUpdate.put("type", "object");
            JSONObject propsInsightUpdate = new JSONObject();
            propsInsightUpdate.put("id", new JSONObject().put("type", "string").put("description", "要修改的信息点 id（如 si-1-3，来自当前 JSON insights 的条目；也接受 key）"));
            propsInsightUpdate.put("title", new JSONObject().put("type", "string").put("description", "可选：新的要点短标题"));
            propsInsightUpdate.put("text", new JSONObject().put("type", "string").put("description", "可选：新的要点说明（也接受 value）"));
            paramsInsightUpdate.put("properties", propsInsightUpdate);
            paramsInsightUpdate.put("required", new JSONArray().put("id"));
            tools.put(functionTool("insight_update",
                "修改当前视频 insights 中已有的一条信息点（按 id 精确更新，只传要改的 title 或 text）。新增信息点用 insight_add，整体重组或替换才用 insight_set。",
                paramsInsightUpdate));

            JSONObject paramsClips = new JSONObject();
            paramsClips.put("type", "object");
            JSONObject clipProps = new JSONObject();
            clipProps.put("id", new JSONObject().put("type", "string").put("description", "可选：保留已有分段的 id（如果这一段没有改动）"));
            clipProps.put("start_s", new JSONObject().put("type", "number").put("description", "这一段开始的总秒数（纯数字，例如 6:32 写 392，不要写 632）；第一段必须是 0，后续段等于上一段 end_s"));
            clipProps.put("end_s", new JSONObject().put("type", "number").put("description", "这一段结束的总秒数（纯数字），必须大于 start_s；后续段等于下一段 start_s，最后一段必须等于视频总时长"));
            clipProps.put("title", new JSONObject().put("type", "string").put("description", "分段标题（4–16 字左右，具体点明这一段讲什么）"));
            clipProps.put("reason", new JSONObject().put("type", "string").put("description", "这一段的内容总结（1 句，约 20–50 字，讲清核心内容、结论或关键细节）"));
            clipProps.put("is_ad", new JSONObject().put("type", "boolean").put("description", "这一段是否为推广/广告内容（口播广告、恰饭、品牌赞助、商单、带货、贴片/软广等）。广告段必须单独成段并写 true，普通内容写 false，不要省略。"));
            JSONObject clipSchema = new JSONObject();
            clipSchema.put("type", "object");
            clipSchema.put("properties", clipProps);
            clipSchema.put("required", new JSONArray().put("start_s").put("end_s").put("title").put("reason").put("is_ad"));
            JSONObject clipsProp = new JSONObject();
            clipsProp.put("type", "array");
            clipsProp.put("items", clipSchema);
            paramsClips.put("properties", new JSONObject().put("clips", clipsProp));
            paramsClips.put("required", new JSONArray().put("clips"));
            tools.put(functionTool("clips_set",
                "整体写入当前视频的完整分段（覆盖整期视频，不是精彩片段摘选）。clips 必须从 0 秒开始到最后一段视频总时长结束，按讲解/内容/情节的真实转折切分，相邻段首尾相接（上一段 end_s = 下一段 start_s），不留空、不重叠、不漏段；不设数量上限，段数由视频长度和内容密度决定，不要按固定时长机械均分，也不要为了凑段数硬拆。每段 title 用简短标题点明这一段讲什么，reason 用 1 句完整的话（约 20–50 字）总结这一段的核心内容、结论或关键细节；每段还必须额外判断并返回 is_ad 布尔值：该段属于推广/广告内容（广告口播、品牌赞助、带货、贴片/软广等）写 true，否则写 false，不能省略；" + SIDEBAR_AD_RULE + " 修改任何分段都必须提交包含所有段的完整 clips 数组。start_s 和 end_s 都是视频总秒数（纯数字），必须把 mm:ss 换算成秒：字幕 6:32 写 392，不能写成 632；end_s 必须大于 start_s；第一段 start_s 必须是 0，最后一段 end_s 必须等于视频总时长。若校验提示有空隙、重叠或未覆盖整期，按错误修正后重新提交完整 clips 数组。",
                paramsClips));

            JSONObject paramsClipAdd = new JSONObject();
            paramsClipAdd.put("type", "object");
            JSONObject propsClipAdd = new JSONObject();
            propsClipAdd.put("start_s", new JSONObject().put("type", "number").put("description", "新增/覆盖分段的开始总秒数（纯数字，例如 6:32 写 392，不要写 632）。"));
            propsClipAdd.put("end_s", new JSONObject().put("type", "number").put("description", "新增/覆盖分段的结束总秒数（纯数字），必须大于 start_s。"));
            propsClipAdd.put("title", new JSONObject().put("type", "string").put("description", "分段标题（4–16 字左右，具体点明这一段讲什么）。"));
            propsClipAdd.put("reason", new JSONObject().put("type", "string").put("description", "这一段的内容总结（1 句，约 20–50 字，讲清核心内容、结论或关键细节）。"));
            propsClipAdd.put("is_ad", new JSONObject().put("type", "boolean").put("description", "这一段是否为推广/广告内容（口播广告、恰饭、品牌赞助、商单、带货、贴片/软广等）。广告段必须单独成段并写 true，普通内容写 false，不要省略。"));
            paramsClipAdd.put("properties", propsClipAdd);
            paramsClipAdd.put("required", new JSONArray().put("start_s").put("end_s").put("title").put("reason").put("is_ad"));
            tools.put(functionTool("clip_add",
                "在现有完整分段中插入或覆盖一个时间段的片段（增量细化分段）：会自动切开重叠的原分段并保持整期连续覆盖。读到或确认一个段落边界、或想把某个粗略分段改得更准确时，立刻用 clip_add 写入这一段；需要整体重写时才用 clips_set。每段必须同时返回 is_ad 布尔值（是否推广/广告内容）。" + SIDEBAR_AD_RULE,
                paramsClipAdd));

            JSONObject paramsClipUpdate = new JSONObject();
            paramsClipUpdate.put("type", "object");
            JSONObject propsClipUpdate = new JSONObject();
            propsClipUpdate.put("id", new JSONObject().put("type", "string").put("description", "要修改的分段 id，例如 c60000（来自当前 clips 或 clip_add/clips_set 的结果）。"));
            propsClipUpdate.put("title", new JSONObject().put("type", "string").put("description", "可选：新的分段标题。"));
            propsClipUpdate.put("reason", new JSONObject().put("type", "string").put("description", "可选：新的分段内容总结（1 句，约 20–50 字）。"));
            propsClipUpdate.put("is_ad", new JSONObject().put("type", "boolean").put("description", "可选：这一段是否为推广/广告内容（true/false）；广告与正常内容应拆成不同分段，广告段写 true。"));
            paramsClipUpdate.put("properties", propsClipUpdate);
            paramsClipUpdate.put("required", new JSONArray().put("id"));
            tools.put(functionTool("clip_update",
                "修改已有分段的标题、内容总结或广告标记；只传需要修改的字段。id 必须原样取自当前 state.clips[].id，不要按秒数猜。时间边界变化请用 clip_add 覆盖区间（当前必须有完整分段），或用 clips_set 整体重写。广告/推广内容必须与正常内容分开成段并标记 is_ad=true。",
                paramsClipUpdate));
            return tools;
        } catch (Throwable ignored) {
            return new JSONArray();
        }
    }

    private static JSONObject functionTool(String name, String description, JSONObject parameters) throws Exception {
        JSONObject fn = new JSONObject();
        fn.put("name", name);
        fn.put("description", description);
        fn.put("parameters", parameters);
        return new JSONObject().put("type", "function").put("function", fn);
    }

    private static JSONArray agentToolDefinitions() {
        JSONArray base;
        try {
            base = new JSONArray(AgentAssets.tools().toString());
        } catch (Throwable ignored) {
            base = new JSONArray();
        }
        JSONArray extra = mutationToolDefinitions();
        for (int i = 0; i < extra.length(); i += 1) base.put(extra.opt(i));
        return base;
    }

    private static String quickPrompt(OpenedVideo opened, String peaks) {
        StringBuilder user = new StringBuilder();
        user.append(SIDEBAR_QUICK_PROMPT);
        user.append("\n\n## 当前视频\n");
        user.append("视频 BV：").append(opened.bvid).append("\n");
        user.append("标题：").append(opened.title).append("\n");
        user.append("UP：").append(opened.upName).append("\n");
        user.append("分区：").append(opened.tname).append(" · 时长：").append(mmss(opened.durationS))
            .append("（").append(opened.durationS).append(" 秒）\n");
        user.append("播放：").append(opened.view)
            .append(" · 弹幕：").append(opened.statDanmaku)
            .append(" · 点赞：").append(opened.statLike)
            .append(" · 投币：").append(opened.statCoin)
            .append(" · 收藏：").append(opened.statFavorite)
            .append(" · 评论：").append(opened.statReply).append("\n");
        if (opened.desc != null && !opened.desc.trim().isEmpty()) {
            user.append("简介：").append(clip(opened.desc, 700)).append("\n");
        }
        if (!opened.cues.isEmpty()) {
            user.append("\n## 官方字幕节选（按时间顺序，只取少量样本；可能是 AI 识别的人声讲解或背景音乐歌词，歌词不等于视频主题）\n");
            user.append(sampleCueLines(opened.cues, 40, 3000));
            String adClues = adCueClues(opened, 30, 2000);
            if (!adClues.isEmpty()) {
                user.append("\n## 疑似广告字幕线索（从全文字幕按关键词抽取，仅供参考；请结合上下文确认是否为独立广告段）\n");
                user.append(adClues);
            }
        } else {
            user.append("\n## 官方字幕\n（当前没有字幕节选，只能根据标题、简介、分区、播放数据和弹幕高能片段写简短初稿。）\n");
        }
        if (peaks != null && !peaks.trim().isEmpty()) {
            user.append("\n## 弹幕高能片段（按 30 秒密度排序）\n");
            user.append(clip(peaks, 1400));
        } else {
            user.append("\n## 弹幕高能片段\n（当前没有弹幕高能片段，请使用其他现有材料写简短初稿。）\n");
        }
        user.append("\n请立即写入快速初稿：同一轮调用 overview_add 与 clips_set（覆盖 0–")
            .append(opened.durationS).append(" 秒，首段 start_s=0，末段 end_s=").append(opened.durationS).append("）。");
        return user.toString();
    }

    private static JSONObject bundleStateForPrompt(JSONObject bundle, String defaultPhase) {
        JSONObject state = new JSONObject();
        try {
            state.put("revision", bundle.optLong("revision", 1L));
            state.put("phase", stringValue(bundle, "phase").isEmpty() ? defaultPhase : stringValue(bundle, "phase"));
            state.put("overview", bundle.optJSONArray("overview") == null ? new JSONArray() : bundle.optJSONArray("overview"));
            state.put("clips", bundle.optJSONArray("clips") == null ? new JSONArray() : bundle.optJSONArray("clips"));
            state.put("insights", bundle.has("insights") && !bundle.isNull("insights") ? bundle.opt("insights") : JSONObject.NULL);
        } catch (Throwable ignored) {
        }
        return state;
    }

    private static String enrichInput(OpenedVideo opened, JSONObject bundle, String peaks) {
        JSONObject state = bundleStateForPrompt(bundle, "draft");
        StringBuilder user = new StringBuilder();
        user.append(SIDEBAR_FINAL_GUIDE);
        user.append("\n\n## 当前视频\n");
        user.append("视频 BV：").append(opened.bvid).append("\n");
        user.append("标题：").append(opened.title).append("\n");
        user.append("UP：").append(opened.upName).append("\n");
        user.append("分区：").append(opened.tname).append(" · 时长：").append(mmss(opened.durationS))
            .append("（").append(opened.durationS).append(" 秒）\n");
        user.append("播放：").append(opened.view)
            .append(" · 弹幕：").append(opened.statDanmaku)
            .append(" · 点赞：").append(opened.statLike)
            .append(" · 投币：").append(opened.statCoin)
            .append(" · 收藏：").append(opened.statFavorite)
            .append(" · 评论：").append(opened.statReply).append("\n");
        if (opened.desc != null && !opened.desc.trim().isEmpty()) {
            user.append("简介：").append(clip(opened.desc, 900)).append("\n");
        }
        if (!opened.cues.isEmpty()) {
            user.append("\n## 官方字幕节选（整期均匀抽样，按时间顺序；可能是 AI 识别的人声讲解或背景音乐歌词，歌词不等于视频主题）\n");
            user.append(sampleCueLines(opened.cues, 90, 6000));
            String adClues = adCueClues(opened, 60, 3200);
            if (!adClues.isEmpty()) {
                user.append("\n## 疑似广告字幕线索（从全文字幕按关键词抽取，请逐条确认并切出独立广告段、标记 is_ad=true）\n");
                user.append(adClues);
            }
        } else {
            user.append("\n## 官方字幕节选\n（当前没有字幕；结合简介、标题、数据和弹幕高能段整理，不要提及字幕缺失或信息有限。）\n");
        }
        if (peaks != null && !peaks.trim().isEmpty()) {
            user.append("\n## 弹幕高能片段（按 30 秒密度排序）\n");
            user.append(clip(peaks, 1600)).append("\n");
        }
        if (opened.cues.isEmpty()) {
            user.append("\n## 无字幕提示\n没有官方字幕：不要调用全片 video_keywords（很慢）。用 comments / danmaku 和最多 4 段不同起点的 watch_clip 掌握内容；每看完一段立即写 overview_* / insight_add，同一段画面不要重复请求；clips 为空时先 clips_set 建立完整分段。\n");
        }
        user.append("\n## 当前初始 JSON（初稿可能仍在并行生成；为空时直接从以上材料完成定稿）\n");
        user.append(pretty(state));
        long duration = opened.durationS;
        user.append("\n\n## 本次任务\n基于以上材料渐进完成定稿（已有初稿则保留正确内容并在其上完善）：\n")
            .append("- 先判断材料是否覆盖整期；需要补读时同轮并行发出读取调用（规则见上；每个字幕窗口/每段画面只读一次）。\n")
            .append("- 边读边写：每确认一部分立即用 overview_add / overview_update、insight_add 写入；clips 为空或未完整覆盖时先用 clips_set 提交 0–").append(duration).append(" 秒完整 clips 数组，已有完整分段后再用 clip_add / clip_update 细化。\n")
            .append("- 最终 overview 2–3 段约 220–380 字、clips 覆盖 0–").append(duration).append(" 秒（每段带 is_ad 广告判断，发现广告必须单独成段并切准边界）、insights 覆盖整期且不重复不凑数；全部完成后本轮 assistant content 写“完成”，还需下一轮查看或修改时留空。");
        return user.toString();
    }

    /** Substring of full subtitles around ad-like cues, used as hints for ad review. */
    private static String adCueClues(OpenedVideo opened, int maxLines, int maxChars) {
        if (opened == null || opened.cues == null || opened.cues.isEmpty()) return "";
        int count = opened.cues.size();
        Set<Integer> keep = new HashSet<>();
        for (int i = 0; i < count; i += 1) {
            AgentModels.VideoCue cue = opened.cues.get(i);
            if (cue == null) continue;
            String text = cue.text == null ? "" : cleanText(cue.text);
            if (text.isEmpty()) continue;
            if (AD_CUE_HINT.matcher(text).find()) {
                int from = Math.max(0, i - 2);
                int to = Math.min(count - 1, i + 2);
                for (int j = from; j <= to; j += 1) keep.add(j);
            }
        }
        if (keep.isEmpty()) return "";
        List<Integer> indices = new ArrayList<>(keep);
        Collections.sort(indices);
        List<String> linesList = new ArrayList<>();
        for (Integer index : indices) {
            AgentModels.VideoCue cue = opened.cues.get(index);
            if (cue == null) continue;
            String text = cue.text == null ? "" : cleanText(cue.text);
            if (text.isEmpty()) continue;
            long startS = Math.max(0L, Math.round(cue.startS));
            linesList.add("[" + mmss(startS) + " = " + startS + "s] " + clip(text, 180) + "\n");
        }
        if (linesList.isEmpty()) return "";
        // Sample evenly across the whole video so a late ad is not dropped when
        // earlier weak keyword hits fill the hint budget.
        int step = Math.max(1, (int) Math.ceil(linesList.size() / (double) Math.max(1, maxLines)));
        StringBuilder out = new StringBuilder();
        int lines = 0;
        int chars = 0;
        for (int i = 0; i < linesList.size() && lines < maxLines; i += step) {
            String line = linesList.get(i);
            if (chars + line.length() > maxChars && lines > 0) break;
            out.append(line);
            chars += line.length();
            lines += 1;
        }
        return out.toString();
    }

    private static int clipAdCount(JSONObject bundle) {
        JSONArray clips = bundle == null ? null : bundle.optJSONArray("clips");
        if (clips == null) return 0;
        int count = 0;
        for (int i = 0; i < clips.length(); i += 1) {
            if (clipIsAd(clips.optJSONObject(i))) count += 1;
        }
        return count;
    }

    private static String adReviewPrompt(OpenedVideo opened, JSONObject bundle) {
        StringBuilder out = new StringBuilder();
        out.append("系统检查：当前 clips 已经有完整分段，但还没有任何一段 is_ad=true。请专门复核整期视频是否包含广告/推广内容。\n");
        out.append("广告信号：").append(SIDEBAR_AD_SIGNALS).append("。\n");
        out.append("处理要求：\n");
        out.append("- 若发现广告：必须把广告从相邻正常内容中切出来，成为独立的片段（边界尽量贴近广告开始和结束），用 clip_add 切出独立段，或在需要整体调整边界时用 clips_set 提交完整 clips 数组；该段 title 明确点出广告/推广，reason 概括推广内容，is_ad=true。若现有某段整段就是广告，可只用 clip_update 将对应段的 is_ad 改为 true。\n");
        out.append("- 不要只因为出现品牌或产品名称就误标：只有实际的口播广告、品牌赞助、商单、带货、软广/贴片才写 true；正常内容段保持 is_ad=false。\n");
        out.append("- 如果确认整期没有广告，不要再调用工具，content 直接回复“完成”。\n");
        JSONArray clips = bundle == null ? null : bundle.optJSONArray("clips");
        if (clips != null && clips.length() > 0) {
            out.append("- 当前分段（id | 起止秒 | is_ad | 标题）：\n");
            for (int i = 0; i < clips.length(); i += 1) {
                JSONObject clip = clips.optJSONObject(i);
                if (clip == null) continue;
                out.append("  ").append(stringValue(clip, "id")).append(" | ")
                    .append(trimNumber(clip.optDouble("start_s", 0.0))).append("–")
                    .append(trimNumber(clip.optDouble("end_s", 0.0))).append(" | ")
                    .append(clipIsAd(clip) ? "true" : "false").append(" | ")
                    .append(clip(clipTitle(clip), 60)).append("\n");
            }
        }
        String clues = adCueClues(opened, 80, 4200);
        if (!clues.isEmpty()) {
            out.append("- 以下是从全文字幕按关键词抽取的可能相关线索（请重点复核，也检查未命中关键词的其他段落）：\n").append(clues);
        } else if (opened != null && !opened.cues.isEmpty()) {
            out.append("- 全文字幕没有命中常见广告关键词；请结合当前分段和已有材料复核，确认没有广告就回复“完成”。\n");
        } else {
            out.append("- 当前没有官方字幕；请根据已有分段、简介和上下文判断；如果某段明显是口播推荐或品牌赞助，按广告段处理；否则回复“完成”。\n");
        }
        return out.toString();
    }

    private static String followupInput(OpenedVideo opened, JSONObject bundle, String text, String imageLabel) {
        JSONObject state = bundleStateForPrompt(bundle, "ready");
        StringBuilder user = new StringBuilder();
        user.append(SIDEBAR_FOLLOWUP_GUIDE);
        user.append("\n\n## 当前视频\n");
        user.append("视频 BV：").append(opened.bvid).append("\n");
        user.append("标题：").append(opened.title).append("\n");
        user.append("UP：").append(opened.upName).append("\n");
        user.append("分区：").append(opened.tname).append(" · 时长：").append(mmss(opened.durationS)).append("\n");
        if (opened.desc != null && !opened.desc.trim().isEmpty()) {
            user.append("简介：").append(clip(opened.desc, 700)).append("\n");
        }
        if (!opened.cues.isEmpty()) {
            user.append("\n## 官方字幕节选（按时间顺序，只取少量样本；可能是 AI 识别的人声讲解或背景音乐歌词，歌词不等于视频主题）\n");
            user.append(sampleCueLines(opened.cues, 40, 2600));
        } else {
            user.append("\n## 官方字幕\n无官方字幕；如问题涉及口播内容，可结合简介/速览或调用工具查看。\n");
        }
        user.append("\n## 当前 JSON（右侧正在显示的内容；速览和分析可能仍在并行写入）\n");
        user.append(pretty(state));
        JSONArray context = bundle == null ? null : bundle.optJSONArray("context");
        if (context != null && context.length() > 0) {
            user.append("\n\n## 已完成对话与内容上下文（含已完成的速览/分析和历史问答）\n");
            user.append(clip(pretty(context), 9000));
        }
        user.append("\n\n## 用户补充\n");
        user.append(text == null ? "" : text.trim());
        if (imageLabel != null && !imageLabel.trim().isEmpty()) {
            user.append("\n\n## 圈选画面（图片输入）\n");
            user.append("用户随这条提问附上了一张从当前视频截取的圈选画面（").append(imageLabel.trim())
                .append("），图片上已保留用户画出的圈选笔迹，并已作为图片附在本消息中。请先看这张图片再回答或处理，不要忽略图片，也不要声称看不到图片。");
        }
        user.append(
            "\n\n## 处理要求\n"
                + "- 这是用户对当前视频的即时提问/补充，请立刻处理，不要等待速览或分析完成；当前 JSON 可能不完整，可先用简介、字幕、已有上下文回答，必要时调用工具补充证据。\n"
                + "- 只是提问且不需改 JSON 就直接回答；需要改时只通过工具修改，回复只做极简确认。速览/分析完成后系统会把结果插入上下文。");
        return user.toString();
    }

    private static String askInput(OpenedVideo opened, JSONObject bundle, JSONObject taste, String scope,
                                   double positionS, String question) {
        StringBuilder user = new StringBuilder();
        user.append("## 当前视频\n");
        user.append("标题：").append(opened.title).append("\n");
        user.append("UP：").append(opened.upName).append("\n");
        user.append("分区：").append(opened.tname).append(" · 时长：").append(mmss(opened.durationS)).append("\n");
        user.append("播放位置：").append(mmss((long) Math.max(0.0, positionS))).append(" / ").append(mmss(opened.durationS)).append("\n");
        if (opened.desc != null && !opened.desc.trim().isEmpty()) {
            user.append("简介：").append(clip(opened.desc, 900)).append("\n");
        }
        if (bundle != null) {
            String summary = stringValue(bundle, "summary");
            if (!summary.trim().isEmpty()) {
                user.append("\n## 已有速览\n").append(summary).append("\n");
            }
            JSONObject insights = bundle.optJSONObject("insights");
            if (insights != null) {
                int[] counts = insightCounts(insights);
                if (counts[0] > 0) {
                    String label = stringValue(insights, "label").trim();
                    if (label.isEmpty()) label = "信息点";
                    user.append("\n## 已提取的信息点（").append(label).append(" · ").append(counts[0])
                        .append(" 组 · ").append(counts[1]).append(" 条）\n")
                        .append(clip(pretty(insights), 6000)).append("\n");
                }
            }
        }
        if ("taste".equals(scope)) {
            user.append("\n## 口味记忆\n");
            user.append(clip(taste == null ? "" : taste.toString(), 1800));
            user.append("\n这是从少量行为归纳的暂定偏好，不是绝对结论；回答时保持不确定性和多样性。\n");
        } else if ("video".equals(scope)) {
            if (!opened.cues.isEmpty()) {
                user.append("\n## 官方字幕节选（整期，按时间顺序，可能已均匀抽样）\n");
                user.append(sampleCueLines(opened.cues, 100, 7500));
            } else {
                user.append("\n## 官方字幕\n无官方字幕；如果问题涉及口播内容，要说明只能依据简介/速览判断。\n");
            }
        } else {
            double from = Math.max(0.0, positionS - 20.0);
            double to = Math.min(positionS + 40.0, Math.max(1L, opened.durationS));
            List<AgentModels.VideoCue> local = new ArrayList<>();
            for (AgentModels.VideoCue cue : opened.cues) {
                if (cue != null && cue.endS >= from && cue.startS <= to) local.add(cue);
            }
            if (local.isEmpty()) {
                user.append("\n## 当前片段字幕\n当前片段附近没有字幕，只能结合视频信息、速览和播放位置回答；如果无法判断请直说。\n");
            } else {
                user.append("\n## 当前片段字幕（").append(mmss((long) from)).append("–")
                    .append(mmss((long) to)).append("）\n");
                user.append(sampleCueLines(local, 40, 3000));
            }
        }
        user.append("\n## 用户问题\n").append(question == null ? "" : question.trim()).append("\n");
        user.append("\n请输出回答 JSON。");
        return user.toString();
    }

    private static JsonAnswer parseAskAnswer(String raw, String scope, boolean hasBundle) {
        JsonAnswer out = new JsonAnswer();
        JSONObject parsed = parseJsonObject(raw);
        String answer = parsed == null ? "" : stringValue(parsed, "answer").trim();
        if (answer.isEmpty()) answer = clip(raw == null ? "" : raw.trim(), 1200);
        out.answer = answer;
        JSONArray rawSources = parsed == null ? null : parsed.optJSONArray("sources");
        if (rawSources != null) {
            for (int i = 0; i < rawSources.length() && out.sources.length() < 3; i += 1) {
                Object item = rawSources.opt(i);
                if (!(item instanceof String)) continue;
                String text = clip(((String) item).trim(), 60);
                if (!text.isEmpty()) out.sources.put(text);
            }
        }
        if (out.sources.length() == 0) {
            try {
                out.sources.put("taste".equals(scope) ? "口味记忆" : ("video".equals(scope) ? "整期字幕" : "当前片段"));
            } catch (Throwable ignored) {
            }
        }
        if (!hasBundle && "segment".equals(scope)) {
            JSONArray kept = new JSONArray();
            for (int i = 0; i < out.sources.length(); i += 1) {
                String item = out.sources.optString(i, "");
                if (!"视频速览".equals(item)) kept.put(item);
            }
            out.sources = kept;
        }
        return out;
    }

    private static final class JsonAnswer {
        String answer = "";
        JSONArray sources = new JSONArray();
    }

    // ------------------------------------------------------------ bundle cache

    private File cacheDir() {
        File dir = new File(context.getFilesDir(), "ai_sidebar");
        if (!dir.exists()) //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        return dir;
    }

    private File cacheFile(String bvid) {
        return new File(cacheDir(), safeId(bvid) + ".json");
    }

    private void persistBundle(String bvid, JSONObject bundle) {
        if (bvid == null || bvid.trim().isEmpty() || bundle == null) return;
        try {
            AgentStore.writeText(cacheFile(bvid.trim()), bundle.toString());
        } catch (Throwable ignored) {
        }
    }

    private JSONObject bundleGetInternal(String bvid) {
        if (bvid == null) return null;
        synchronized (lock) {
            JSONObject m = mergedSnapshots.get(bvid.trim());
            if (m != null) return cloneJson(m);
            JSONObject b = bundles.get(bvid.trim());
            return b == null ? null : cloneJson(b);
        }
    }

    private void bundlePut(String bvid, JSONObject bundle) {
        if (bvid == null || bvid.trim().isEmpty() || bundle == null) return;
        String key = bvid.trim();
        synchronized (lock) {
            if (bundles.size() >= 64) bundles.clear();
            bundles.put(key, bundle);
            mergedSnapshots.remove(key);
        }
    }

    private static boolean hasOverviewContent(JSONObject bundle) {
        if (bundle == null) return false;
        JSONArray overview = bundle.optJSONArray("overview");
        return overview != null && overview.length() > 0;
    }

    private static boolean hasClipsContent(JSONObject bundle) {
        if (bundle == null) return false;
        JSONArray clips = bundle.optJSONArray("clips");
        return clips != null && clips.length() > 0;
    }

    private static boolean hasInsightsContent(JSONObject bundle) {
        if (bundle == null) return false;
        JSONObject insights = bundle.optJSONObject("insights");
        if (insights == null) return false;
        JSONArray sections = insights.optJSONArray("sections");
        return sections != null && sections.length() > 0;
    }

    private static boolean hasAnyBundleContent(JSONObject bundle) {
        return hasOverviewContent(bundle) || hasClipsContent(bundle) || hasInsightsContent(bundle);
    }

    private static void copyIf(JSONObject dst, JSONObject src, String key) {
        if (dst == null || src == null) return;
        try {
            if (src.has(key)) dst.put(key, cloneValue(src.opt(key)));
            else dst.remove(key);
        } catch (Throwable ignored) {
        }
    }

    private static Object cloneValue(Object value) {
        try {
            if (value instanceof JSONObject) return new JSONObject(value.toString());
            if (value instanceof JSONArray) return new JSONArray(value.toString());
        } catch (Throwable ignored) {
        }
        return value;
    }

    private JSONObject buildMergedBundleLocked(String key) {
        JSONObject mainWork = bundles.get(key);
        JSONObject draftWork = initialBundles.get(key);
        if (mainWork == null && draftWork == null) return null;
        JSONObject merged = cloneJson(mainWork != null ? mainWork : draftWork);
        boolean useDraftOverview = draftWork != null && !hasOverviewContent(mainWork);
        boolean useDraftClips = draftWork != null && !hasClipsContent(mainWork);
        boolean useDraftInsights = draftWork != null && !hasInsightsContent(mainWork);
        if (useDraftOverview) {
            copyIf(merged, draftWork, "overview");
            copyIf(merged, draftWork, "summary");
            copyIf(merged, draftWork, "highlights");
        }
        if (useDraftClips) {
            copyIf(merged, draftWork, "clips");
            copyIf(merged, draftWork, "clips_mode");
        }
        if (useDraftInsights) copyIf(merged, draftWork, "insights");
        if (mainWork == null && draftWork != null) {
            // Fill structural metadata from draft when the main workspace has not arrived yet.
            copyIf(merged, draftWork, "tags");
            copyIf(merged, draftWork, "evidence");
            copyIf(merged, draftWork, "model");
        }
        if (draftWork != null) {
            try {
                merged.put("draft", cloneJson(draftWork));
                merged.put("draft_phase", stringValue(draftWork, "phase"));
            } catch (Throwable ignored) {
            }
        }
        if (mainWork != null) {
            try {
                merged.put("final", cloneJson(mainWork));
                merged.put("final_phase", stringValue(mainWork, "phase"));
            } catch (Throwable ignored) {
            }
        }
        String mainPhase = mainWork == null ? "" : stringValue(mainWork, "phase").trim();
        String draftPhase = draftWork == null ? "" : stringValue(draftWork, "phase").trim();
        boolean mainActive = enriching.containsKey(key);
        boolean mainReady = "ready".equals(mainPhase);
        boolean draftActive = "draft".equals(draftPhase) || "enriching".equals(draftPhase)
            || generations.containsKey(initialKey(key));
        String phase;
        if (mainReady) {
            phase = "ready";
        } else if ("enriching".equals(mainPhase) || mainActive) {
            phase = "enriching";
        } else if ("paused".equals(mainPhase)) {
            phase = draftActive ? "enriching" : "paused";
        } else if (hasAnyBundleContent(mainWork) || hasAnyBundleContent(draftWork)
            || "ready".equals(draftPhase)) {
            phase = "enriching";
        } else {
            phase = mainPhase.isEmpty() ? "draft" : mainPhase;
        }
        try {
            merged.put("phase", phase);
            if (mainWork != null) {
                String warning = stringValue(mainWork, "agent_warning");
                if (!warning.isEmpty()) merged.put("agent_warning", warning);
                else merged.remove("agent_warning");
                // Only the mainline carries committed conversational context.
                if (mainWork.has("context")) merged.put("context", cloneValue(mainWork.opt("context")));
            }
        } catch (Throwable ignored) {
        }
        long rev = publishedRevisions.containsKey(key) ? publishedRevisions.get(key) + 1L
            : Math.max(1L, merged.optLong("revision", 1L));
        publishedRevisions.put(key, rev);
        try {
            merged.put("revision", rev);
            merged.put("bvid", key);
        } catch (Throwable ignored) {
        }
        return merged;
    }

    /**
     * Merge the advanced (mainline) and initial (separate) work bundles into the
     * view consumed by the frontend, persist it, and emit a new revision.
     */
    private JSONObject publishMergedAndPersist(String bvid) {
        String key = bvid == null ? "" : bvid.trim();
        if (key.isEmpty()) return null;
        JSONObject merged;
        synchronized (publishLock) {
            synchronized (lock) {
                merged = buildMergedBundleLocked(key);
                if (merged == null) return null;
                mergedSnapshots.put(key, cloneJson(merged));
            }
            persistBundle(key, merged);
            if (store != null) {
                synchronized (store) {
                    AgentModels.Chat main = store.get(chatIdFor(key));
                    if (main != null) {
                        main.sidebarBundle = cloneJson(merged);
                        main.updatedAt = System.currentTimeMillis() / 1000L;
                        store.saveFromSidebar(main);
                    }
                    AgentModels.Chat init = store.get(initialChatIdFor(key));
                    JSONObject draft = merged.optJSONObject("draft");
                    if (init != null && draft != null) {
                        init.sidebarBundle = cloneJson(draft);
                        init.updatedAt = System.currentTimeMillis() / 1000L;
                        store.saveFromSidebar(init);
                    }
                }
            }
            notifyListeners(key);
        }
        return cloneJson(merged);
    }

    private void notifyProcessChanged(String bvid) {
        String key = bvid == null ? "" : bvid.trim();
        if (key.isEmpty()) return;
        boolean changed = false;
        synchronized (publishLock) {
            synchronized (lock) {
                JSONObject merged = mergedSnapshots.get(key);
                if (merged == null) return;
                long rev = publishedRevisions.containsKey(key) ? publishedRevisions.get(key) + 1L
                    : Math.max(1L, merged.optLong("revision", 1L)) + 1L;
                publishedRevisions.put(key, rev);
                try {
                    merged.put("revision", rev);
                    merged.put("process_revision", rev);
                    changed = true;
                } catch (Throwable ignored) {
                }
            }
        }
        if (changed) notifyListeners(key);
    }

    /** Live process timeline for the video's main conversation (advanced, initial and ask threads). */
    JSONArray processSteps(String bvid) {
        JSONArray out = new JSONArray();
        String key = bvid == null ? "" : bvid.trim();
        if (key.isEmpty()) return out;
        synchronized (store) {
            AgentModels.Chat chat = store.get(chatIdFor(key));
            if (chat == null || chat.steps == null) return out;
            for (int i = 0; i < chat.steps.size(); i += 1) {
                AgentModels.Step step = chat.steps.get(i);
                if (step != null) out.put(step.toJson());
            }
        }
        return out;
    }

    private void hydrateWorkingFromMergedLocked(String key, JSONObject merged) {
        if (merged == null) return;
        JSONObject fin = merged.optJSONObject("final");
        JSONObject draft = merged.optJSONObject("draft");
        if (fin != null) {
            if (!bundles.containsKey(key)) bundles.put(key, cloneJson(fin));
        } else if (draft == null) {
            JSONObject legacy = cloneJson(merged);
            try {
                legacy.remove("draft");
                legacy.remove("final");
                legacy.remove("draft_phase");
                legacy.remove("final_phase");
            } catch (Throwable ignored) {
            }
            if (!bundles.containsKey(key)) bundles.put(key, legacy);
        }
        if (draft != null && !initialBundles.containsKey(key)) initialBundles.put(key, cloneJson(draft));
    }

    private JSONObject loadPersistedBundle(String bvid) {
        File file = cacheFile(bvid);
        if (!file.exists()) return null;
        try {
            String text = AgentStore.readText(file);
            JSONObject bundle = new JSONObject(text);
            ensureStructured(bundle);
            JSONArray overview = bundle.optJSONArray("overview");
            if (overview == null || overview.length() == 0) {
                String ph = stringValue(bundle, "phase").trim();
                JSONObject fin = bundle.optJSONObject("final");
                JSONObject dr = bundle.optJSONObject("draft");
                boolean pausedState = "paused".equals(ph)
                    || (fin != null && "paused".equals(stringValue(fin, "phase").trim()))
                    || (dr != null && "paused".equals(stringValue(dr, "phase").trim()));
                if (!pausedState) return null;
            }
            bundle.put("bvid", bvid.trim());
            if (!bundle.has("revision") || bundle.isNull("revision")) bundle.put("revision", 1);
            if (stringValue(bundle, "phase").trim().isEmpty()) bundle.put("phase", "ready");
            return bundle;
        } catch (Throwable ignored) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
            return null;
        }
    }

    JSONObject cachedBundle(String bvid) {
        if (bvid == null) return null;
        String key = bvid.trim();
        if (key.isEmpty()) return null;
        synchronized (lock) {
            JSONObject cached = mergedSnapshots.get(key);
            if (cached != null) return cloneJson(cached);
        }
        JSONObject persisted = loadPersistedBundle(key);
        if (persisted != null) {
            synchronized (lock) {
                if (mergedSnapshots.size() >= 64) mergedSnapshots.clear();
                mergedSnapshots.put(key, cloneJson(persisted));
                publishedRevisions.put(key, Math.max(publishedRevisions.containsKey(key) ? publishedRevisions.get(key) : 0L,
                    persisted.optLong("revision", 1L)));
                hydrateWorkingFromMergedLocked(key, persisted);
            }
            return cloneJson(persisted);
        }
        JSONObject fromHistory = bundleFromHistory(key);
        if (fromHistory != null) {
            synchronized (lock) {
                if (mergedSnapshots.size() >= 64) mergedSnapshots.clear();
                mergedSnapshots.put(key, cloneJson(fromHistory));
                publishedRevisions.put(key, Math.max(publishedRevisions.containsKey(key) ? publishedRevisions.get(key) : 0L,
                    fromHistory.optLong("revision", 1L)));
                hydrateWorkingFromMergedLocked(key, fromHistory);
            }
            return cloneJson(fromHistory);
        }
        return null;
    }

    void forgetBundle(String bvid) {
        if (bvid == null) return;
        String key = bvid.trim();
        synchronized (lock) {
            Long old = generations.remove(key);
            if (old != null) cancelGenerationLocked(old);
            cancelTaskKeysFor(key);
            bundles.remove(key);
            initialBundles.remove(key);
            mergedSnapshots.remove(key);
            publishedRevisions.remove(key);
            pausedRuns.remove(key);
            pausedRuns.remove(initialKey(key));
            // Any running loop for the old generation will notice the change and stop.
            if (enriching.containsKey(key)) {
                enriching.remove(key);
            }
        }
        File file = cacheFile(key);
        if (file.exists()) //noinspection ResultOfMethodCallIgnored
            file.delete();
        deletePausedRunFile(key);
        deletePausedRunFile(initialKey(key));
    }

    boolean isLoopActive(String bvid) {
        if (bvid == null) return false;
        synchronized (lock) {
            return enriching.containsKey(bvid.trim());
        }
    }

    /** True while the active loop token is still live and not cancelled. */
    boolean isLoopRunning(String bvid) {
        if (bvid == null) return false;
        String key = bvid.trim();
        synchronized (lock) {
            Long generation = enriching.get(key);
            return generation != null && generationCurrent(key, generation);
        }
    }

    /** True while the parallel quick/速览 task is still alive for this video. */
    boolean isInitialLoopActive(String bvid) {
        if (bvid == null) return false;
        String key = bvid.trim();
        if (key.isEmpty()) return false;
        synchronized (lock) {
            return generations.containsKey(initialKey(key));
        }
    }

    /** True while at least one Q&A (third LLM call) task is running for this video. */
    boolean isAskActive(String bvid) {
        if (bvid == null) return false;
        String key = bvid.trim();
        if (key.isEmpty()) return false;
        synchronized (lock) {
            Integer count = activeAsks.get(key);
            return count != null && count > 0;
        }
    }

    /**
     * Stop the active sidebar generation for one video immediately: mark the
     * token cancelled so every loop check and mutation refuses further work,
     * finish the bundle with a retry warning, and settle the live conversation
     * row instead of leaving a running row behind.
     */
    boolean cancelActive(String bvid) {
        final String id = bvid == null ? "" : bvid.trim();
        if (id.isEmpty()) return false;
        boolean any = false;
        boolean hadMain = false;
        boolean pausedMain = hasPausedRun(id);
        boolean pausedDraft = hasPausedRun(initialKey(id));
        String warning = "已停止生成；可以点「重新分析」重试。";
        synchronized (lock) {
            if (enriching.containsKey(id)) {
                hadMain = true;
                any = true;
            }
            if (pausedMain) {
                hadMain = true;
                any = true;
                pausedRuns.remove(id);
            }
            if (pausedDraft) {
                any = true;
                pausedRuns.remove(initialKey(id));
            }
            List<String> keys = new ArrayList<>();
            for (String candidate : generations.keySet()) {
                if (candidate.equals(id) || candidate.startsWith(id + "#")) keys.add(candidate);
            }
            for (String candidate : keys) {
                Long gen = generations.remove(candidate);
                if (gen != null) {
                    cancelGenerationLocked(gen);
                    any = true;
                }
            }
            if (!any) return false;
            JSONObject bundle = bundles.get(id);
            if (bundle != null && hadMain) {
                String phase = stringValue(bundle, "phase").trim();
                if ("draft".equals(phase) || "enriching".equals(phase) || "paused".equals(phase)) {
                    try {
                        bundle.put("phase", "ready");
                        bundle.put("agent_warning", warning);
                        bundle.put("revision", bundle.optLong("revision", 1L) + 1);
                    } catch (Throwable ignored) {
                    }
                }
            }
            if (hadMain) enriching.remove(id);
        }
        if (pausedMain) deletePausedRunFile(id);
        if (pausedDraft) deletePausedRunFile(initialKey(id));
        publishMergedAndPersist(id);
        String entryId = chatIdFor(id);
        synchronized (store) {
            AgentModels.Chat saved = store.get(entryId);
            if (saved != null) {
                for (int i = 0; i < saved.steps.size(); i += 1) {
                    AgentModels.Step step = saved.steps.get(i);
                    if (step != null && "running".equals(step.state)) {
                        AgentModels.Step copy = step.copy();
                        copy.state = "skipped";
                        if ("等待工具返回…".equals(copy.detail)) copy.detail = "已停止";
                        saved.steps.set(i, copy);
                    }
                }
                saved.systemPrompt = "";
                saved.state = "idle";
                saved.note = "已停止。";
                saved.updatedAt = System.currentTimeMillis() / 1000L;
                store.saveFromSidebar(saved);
            }
            AgentModels.Chat draft = store.get(initialChatIdFor(id));
            if (draft != null) {
                for (int i = 0; i < draft.steps.size(); i += 1) {
                    AgentModels.Step step = draft.steps.get(i);
                    if (step != null && "running".equals(step.state)) {
                        AgentModels.Step copy = step.copy();
                        copy.state = "skipped";
                        draft.steps.set(i, copy);
                    }
                }
                draft.state = "idle";
                store.saveFromSidebar(draft);
            }
        }
        if (engine != null) engine.notifySidebarHistoryChanged(entryId);
        return true;
    }

    // ------------------------------------------------------------ opened video + peaks

    private OpenedVideo openedGet(String bvid) {
        synchronized (lock) {
            OpenedVideo o = openedCache.get(bvid);
            return o;
        }
    }

    private void openedPut(OpenedVideo opened) {
        if (opened == null) return;
        synchronized (lock) {
            if (openedCache.size() >= 8) openedCache.clear();
            openedCache.put(opened.bvid, opened);
        }
    }

    private OpenedVideo openedOrOpen(String bvid) throws Exception {
        String id = bvid == null ? "" : bvid.trim();
        if (id.isEmpty()) throw new IllegalArgumentException("缺少视频 bvid");
        OpenedVideo cached = openedGet(id);
        if (cached != null) return cached;
        JSONObject view = toolkit.sidebarVideoView(id);
        OpenedVideo opened = new OpenedVideo();
        opened.bvid = stringValue(view, "bvid").isEmpty() ? id : stringValue(view, "bvid");
        opened.cid = view.optLong("cid", 0L);
        opened.aid = view.optLong("aid", 0L);
        opened.title = stringValue(view, "title");
        opened.upMid = view.optLong("up_mid", 0L);
        opened.upName = stringValue(view, "up_name");
        opened.ownerFace = "";
        JSONObject up = view.optJSONObject("up");
        if (up != null) {
            opened.upMid = up.optLong("mid", opened.upMid);
            opened.upName = up.optString("name", opened.upName);
            opened.ownerFace = up.optString("face", "");
        }
        opened.durationS = view.optLong("duration_s", 0L);
        opened.view = view.optLong("view", 0L);
        opened.pubTs = view.optLong("pub_ts", 0L);
        opened.cover = stringValue(view, "cover");
        opened.tname = stringValue(view, "tname");
        opened.desc = stringValue(view, "description");
        if (opened.desc.isEmpty()) opened.desc = stringValue(view, "desc");
        JSONObject stats = view.optJSONObject("stats");
        if (stats != null) {
            opened.statDanmaku = stats.optLong("danmaku", 0L);
            opened.statLike = stats.optLong("like", 0L);
            opened.statCoin = stats.optLong("coin", 0L);
            opened.statFavorite = stats.optLong("favorite", 0L);
            opened.statReply = stats.optLong("reply", 0L);
            opened.statShare = stats.optLong("share", 0L);
            opened.view = stats.optLong("view", opened.view);
        }
        List<AgentModels.VideoCue> cues = toolkit.sidebarVideoCues(opened.bvid, opened.cid, opened.durationS);
        if (cues != null) opened.cues.addAll(cues);
        openedPut(opened);
        return opened;
    }

    private PeaksResult peaksFor(OpenedVideo opened) {
        PeaksResult result = new PeaksResult();
        if (opened == null || opened.cid == 0 || opened.durationS == 0) return result;
        JSONArray rows;
        try {
            rows = toolkit.sidebarDanmaku(opened.cid);
        } catch (Throwable error) {
            return result;
        }
        if (rows == null || rows.length() == 0) return result;
        final long windowS = 30L;
        Map<Long, long[]> counts = new HashMap<>();
        Map<Long, List<String>> samples = new HashMap<>();
        for (int i = 0; i < rows.length(); i += 1) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            double t = row.optDouble("t", 0.0);
            if (!Double.isFinite(t) || t < 0) continue;
            long bucket = ((long) t) / windowS;
            long[] c = counts.get(bucket);
            if (c == null) {
                c = new long[]{0L};
                counts.put(bucket, c);
            }
            c[0] += 1;
            List<String> list = samples.get(bucket);
            if (list == null) {
                list = new ArrayList<>();
                samples.put(bucket, list);
            }
            if (list.size() < 4) {
                String text = clip(row.optString("text", "").trim(), 60);
                if (!text.isEmpty() && !list.contains(text)) list.add(text);
            }
        }
        if (counts.isEmpty()) return result;
        List<Map.Entry<Long, long[]>> sorted = new ArrayList<>(counts.entrySet());
        Collections.sort(sorted, new Comparator<Map.Entry<Long, long[]>>() {
            @Override
            public int compare(Map.Entry<Long, long[]> a, Map.Entry<Long, long[]> b) {
                return Long.compare(b.getValue()[0], a.getValue()[0]);
            }
        });
        if (sorted.size() > 6) sorted = new ArrayList<>(sorted.subList(0, 6));
        StringBuilder text = new StringBuilder();
        for (Map.Entry<Long, long[]> entry : sorted) {
            long bucket = entry.getKey();
            long count = entry.getValue()[0];
            long start = bucket * windowS;
            long end = Math.min(start + windowS, opened.durationS);
            List<String> list = samples.get(bucket);
            if (list == null) list = new ArrayList<>();
            text.append("- ").append(mmss(start)).append("–").append(mmss(end))
                .append("（").append(start).append("–").append(end).append("s，").append(count).append(" 条）：")
                .append(join(list, " / ")).append("\n");
            try {
                JSONObject item = new JSONObject();
                item.put("at", mmss(start) + "–" + mmss(end));
                item.put("start_s", start);
                item.put("danmaku_count", count);
                item.put("samples", new JSONArray(list));
                result.items.put(item);
            } catch (Throwable ignored) {
            }
        }
        result.text = text.toString();
        return result;
    }

    private static String join(List<String> items, String sep) {
        StringBuilder out = new StringBuilder();
        for (String item : items) {
            if (out.length() > 0) out.append(sep);
            out.append(item);
        }
        return out.toString();
    }

    // ------------------------------------------------------------ generation state

    private void cancelGenerationLocked(long generation) {
        cancelledGenerations.add(generation);
        AtomicBoolean flag = runCancelFlags.get(generation);
        if (flag != null) flag.set(true);
        AgentLlm.AskHandle handle = activeAskHandles.get(generation);
        if (handle != null) {
            handle.cancelled = true;
            try {
                if (handle.call != null) handle.call.cancel();
            } catch (Throwable ignored) {
            }
        }
    }

    private AtomicBoolean cancelFlagFor(long generation) {
        synchronized (lock) {
            AtomicBoolean flag = runCancelFlags.get(generation);
            if (flag == null) {
                if (runCancelFlags.size() >= 128) runCancelFlags.clear();
                flag = new AtomicBoolean(cancelledGenerations.contains(generation));
                runCancelFlags.put(generation, flag);
            }
            return flag;
        }
    }

    private long nextGeneration(String bvid) {
        return nextGenerationKey(bvid == null ? "" : bvid.trim());
    }

    private long nextGenerationKey(String key) {
        String taskKey = key == null ? "" : key.trim();
        long generation;
        synchronized (lock) {
            Long previous = generations.get(taskKey);
            if (previous != null) {
                cancelGenerationLocked(previous);
                cancelledGenerations.remove(previous);
                runCancelFlags.remove(previous);
                activeAskHandles.remove(previous);
            }
            generation = generationSeq.getAndIncrement() + 1;
            if (generations.size() >= 128) generations.clear();
            generations.put(taskKey, generation);
            if (runCancelFlags.size() >= 256) runCancelFlags.clear();
            runCancelFlags.put(generation, new AtomicBoolean(false));
        }
        return generation;
    }

    private boolean generationCurrent(String bvid, long generation) {
        String key = taskKeyFor(bvid);
        synchronized (lock) {
            if (cancelledGenerations.contains(generation)) return false;
            Long current = generations.get(key);
            return current != null && current == generation;
        }
    }

    private void cancelGenerationById(long generation) {
        synchronized (lock) {
            cancelGenerationLocked(generation);
            cancelledGenerations.remove(generation);
            runCancelFlags.remove(generation);
            activeAskHandles.remove(generation);
        }
    }

    private void cancelTaskKeysFor(String bvid) {
        String key = bvid == null ? "" : bvid.trim();
        if (key.isEmpty()) return;
        List<String> keys = new ArrayList<>();
        for (String candidate : generations.keySet()) {
            if (candidate.equals(key) || candidate.startsWith(key + "#")) keys.add(candidate);
        }
        for (String candidate : keys) {
            Long gen = generations.get(candidate);
            if (gen != null) cancelGenerationLocked(gen);
        }
    }

    private void claimEnrichment(String bvid, long generation) {
        synchronized (lock) {
            if (enriching.size() >= 64) enriching.clear();
            enriching.put(bvid.trim(), generation);
        }
    }

    private Long claimResumedEnrichment(String bvid) {
        String key = bvid == null ? "" : bvid.trim();
        if (key.isEmpty()) return null;
        synchronized (lock) {
            if (enriching.containsKey(key)) return null;
            long generation = nextGeneration(key);
            if (enriching.size() >= 64) enriching.clear();
            enriching.put(key, generation);
            return generation;
        }
    }

    private void releaseEnrichment(String bvid, long generation) {
        String key = bvid == null ? "" : bvid.trim();
        boolean removed = false;
        synchronized (lock) {
            Long current = enriching.get(key);
            if (current != null && current == generation) {
                enriching.remove(key);
                Long gen = generations.get(key);
                if (gen != null && gen == generation) generations.remove(key);
                removed = true;
            }
        }
        // Push one settle event so the Agent page flips its Stop control / waiting
        // footer back once the loop worker has actually exited.
        if (removed) {
            refreshPausedPhaseIfNeeded(key);
            if (engine != null) engine.notifySidebarHistoryChanged(chatIdFor(key));
            resumePausedIfVisible(key);
        }
    }

    // ------------------------------------------------------------ pause / resume analysis

    /**
     * Called when the player page closes. A running analysis lets the current
     * round (thinking + its tool calls) finish, then pauses at the next round
     * boundary. Nothing resumes until the same video is opened again.
     */
    void onVideoHidden(String bvid) {
        String id = bvid == null ? "" : bvid.trim();
        if (id.isEmpty()) return;
        synchronized (lock) {
            hiddenVideos.add(id);
        }
    }

    private boolean isVideoHidden(String bvid) {
        String key = bvid == null ? "" : bvid.trim();
        if (key.isEmpty()) return false;
        synchronized (lock) {
            return hiddenVideos.contains(key);
        }
    }

    private File pauseFile(String genKey) {
        String key = genKey == null ? "" : genKey.trim();
        boolean initial = key.endsWith("#initial");
        String base = initial ? key.substring(0, key.length() - "#initial".length()) : key;
        return new File(cacheDir(), "pause-" + safeId(base) + (initial ? "-draft" : "") + ".json");
    }

    private void persistPausedRun(PausedRun run) {
        if (run == null) return;
        try {
            AgentStore.writeText(pauseFile(run.genKey), run.toJson().toString());
        } catch (Throwable ignored) {
        }
    }

    private void deletePausedRunFile(String genKey) {
        try {
            File file = pauseFile(genKey);
            if (file.exists()) //noinspection ResultOfMethodCallIgnored
                file.delete();
        } catch (Throwable ignored) {
        }
    }

    private PausedRun peekPausedRun(String genKey) {
        String key = genKey == null ? "" : genKey.trim();
        if (key.isEmpty()) return null;
        synchronized (lock) {
            PausedRun mem = pausedRuns.get(key);
            if (mem != null) return mem;
        }
        try {
            File file = pauseFile(key);
            if (!file.exists()) return null;
            JSONObject json = new JSONObject(AgentStore.readText(file));
            PausedRun run = PausedRun.fromJson(json);
            if (run == null) return null;
            if (run.genKey == null || run.genKey.isEmpty()) run.genKey = key;
            synchronized (lock) {
                if (!pausedRuns.containsKey(key)) pausedRuns.put(key, run);
            }
            return run;
        } catch (Throwable ignored) {
            deletePausedRunFile(key);
            return null;
        }
    }

    private boolean hasPausedRun(String genKey) {
        String key = genKey == null ? "" : genKey.trim();
        if (key.isEmpty()) return false;
        synchronized (lock) {
            if (pausedRuns.containsKey(key)) return true;
        }
        try {
            return pauseFile(key).exists();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private PausedRun takePausedRun(String genKey) {
        String key = genKey == null ? "" : genKey.trim();
        if (key.isEmpty()) return null;
        PausedRun run = peekPausedRun(key);
        synchronized (lock) {
            pausedRuns.remove(key);
        }
        deletePausedRunFile(key);
        return run;
    }

    private static JSONArray encodeWatchSeen(List<String[]> watchSeen) {
        JSONArray arr = new JSONArray();
        if (watchSeen == null) return arr;
        for (String[] seen : watchSeen) {
            if (seen == null || seen.length < 2) continue;
            try {
                arr.put(new JSONArray().put(seen[0] == null ? "" : seen[0])
                    .put(seen[1] == null ? "0" : seen[1]));
            } catch (Throwable ignored) {
            }
        }
        return arr;
    }

    private static List<String[]> decodeWatchSeen(JSONArray arr) {
        List<String[]> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i += 1) {
            JSONArray pair = arr.optJSONArray(i);
            if (pair == null || pair.length() < 2) continue;
            out.add(new String[]{pair.optString(0, ""), pair.optString(1, "0")});
        }
        return out;
    }

    private static JSONObject encodeToolState(AgentModels.ToolState state) {
        JSONObject out = new JSONObject();
        if (state == null) return out;
        try {
            out.put("opened_bvid", state.openedBvid == null ? "" : state.openedBvid);
            out.put("opened_title", state.openedTitle == null ? "" : state.openedTitle);
            out.put("opened_aid", state.openedAid);
            out.put("opened_cid", state.openedCid);
            out.put("opened_duration_s", state.openedDurationS);
            out.put("opened_up_name", state.openedUpName == null ? "" : state.openedUpName);
            out.put("opened_up_mid", state.openedUpMid);
            out.put("work_dir", state.workDir == null ? "" : state.workDir);
            out.put("clip_count", state.clipCount);
            out.put("chat", state.chat);
            JSONArray cues = new JSONArray();
            if (state.openedCues != null) {
                for (AgentModels.VideoCue cue : state.openedCues) {
                    if (cue == null) continue;
                    cues.put(new JSONObject().put("start_s", cue.startS).put("end_s", cue.endS)
                        .put("text", cue.text == null ? "" : cue.text));
                }
            }
            out.put("opened_cues", cues);
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static AgentModels.ToolState decodeToolState(JSONObject in, OpenedVideo opened) {
        AgentModels.ToolState state = new AgentModels.ToolState();
        if (in != null && in.length() > 0) {
            state.openedBvid = in.optString("opened_bvid", "");
            state.openedTitle = in.optString("opened_title", "");
            state.openedAid = in.optLong("opened_aid", 0L);
            state.openedCid = in.optLong("opened_cid", 0L);
            state.openedDurationS = in.optLong("opened_duration_s", 0L);
            state.openedUpName = in.optString("opened_up_name", "");
            state.openedUpMid = in.optLong("opened_up_mid", 0L);
            state.workDir = in.optString("work_dir", "");
            state.clipCount = in.optInt("clip_count", 0);
            state.chat = in.optBoolean("chat", true);
            JSONArray cues = in.optJSONArray("opened_cues");
            if (cues != null) {
                for (int i = 0; i < cues.length(); i += 1) {
                    JSONObject c = cues.optJSONObject(i);
                    if (c == null) continue;
                    state.openedCues.add(new AgentModels.VideoCue(c.optDouble("start_s", 0.0),
                        c.optDouble("end_s", 0.0), c.optString("text", "")));
                }
            }
            if (!state.openedBvid.isEmpty() || !state.workDir.isEmpty()) return state;
        }
        if (opened != null) {
            state.openedBvid = opened.bvid;
            state.openedTitle = opened.title;
            state.openedAid = opened.aid;
            state.openedCid = opened.cid;
            state.openedDurationS = opened.durationS;
            state.openedUpName = opened.upName;
            state.openedUpMid = opened.upMid;
            if (opened.cues != null) state.openedCues.addAll(opened.cues);
            state.chat = true;
        }
        return state;
    }

    private void savePausedRun(String bvid, JSONArray messages, TurnResult result, List<String[]> watchSeen,
                               AgentModels.ToolState toolState, String stepPrefix, String runTag,
                               int turnOffset, int maxTurns, SidebarStage stage) {
        String key = taskKeyFor(bvid);
        PausedRun run = new PausedRun();
        run.genKey = key;
        run.bvid = bvid == null ? "" : bvid.trim();
        run.initial = inInitialTask();
        run.stage = stage == SidebarStage.Draft ? "draft" : "final";
        run.stepPrefix = stepPrefix == null ? "" : stepPrefix;
        run.runTag = runTag == null ? "" : runTag;
        run.turnOffset = turnOffset;
        run.maxTurns = maxTurns;
        run.turns = result.turns;
        run.mutated = result.mutated;
        run.stopped = result.stopped;
        run.adReviewed = result.adReviewed;
        run.lastContent = result.lastContent == null ? "" : result.lastContent;
        run.turnLog = new ArrayList<>(result.turnLog);
        run.messages = cloneArray(messages);
        run.watchSeen = encodeWatchSeen(watchSeen);
        run.toolState = encodeToolState(toolState);
        run.savedAtMs = System.currentTimeMillis();
        synchronized (lock) {
            if (pausedRuns.size() >= 64) pausedRuns.clear();
            pausedRuns.put(key, run);
        }
        persistPausedRun(run);
        Log.i(PAUSE_TAG, "paused key=" + key + " stage=" + run.stage + " turns=" + run.turns
            + " mutated=" + run.mutated + " messages=" + run.messages.length());
    }

    /** Resume any paused final/draft task for the video (only while the player is visible). */
    private boolean resumePausedTasks(String bvid, ProviderStore.Config config) {
        String id = bvid == null ? "" : bvid.trim();
        if (id.isEmpty() || config == null || !config.usable() || isVideoHidden(id)) return false;
        boolean started = false;
        PausedRun mainRun = peekPausedRun(id);
        if (mainRun != null && "final".equals(mainRun.stage)) {
            Long generation = claimResumedEnrichment(id);
            if (generation != null) {
                PausedRun run = takePausedRun(id);
                if (run != null) {
                    Log.i(PAUSE_TAG, "resume key=" + id + " stage=final fromTurn=" + run.turns + " gen=" + generation);
                    startPausedFinalTask(id, generation, config, run);
                    started = true;
                } else {
                    cancelGenerationById(generation);
                    synchronized (lock) {
                        Long cur = enriching.get(id);
                        if (cur != null && cur == generation) enriching.remove(id);
                    }
                }
            }
        }
        String draftKey = initialKey(id);
        PausedRun draftRun = peekPausedRun(draftKey);
        if (draftRun != null && "draft".equals(draftRun.stage)) {
            Long generation = null;
            synchronized (lock) {
                if (!generations.containsKey(draftKey)) generation = nextGenerationKey(draftKey);
            }
            if (generation != null) {
                PausedRun run = takePausedRun(draftKey);
                if (run != null) {
                    Log.i(PAUSE_TAG, "resume key=" + draftKey + " stage=draft fromTurn=" + run.turns + " gen=" + generation);
                    startPausedInitialTask(id, generation, config, run);
                    started = true;
                } else {
                    finishInitialGeneration(id, generation);
                }
            }
        }
        return started;
    }

    private void resumePausedIfVisible(String bvid) {
        String id = bvid == null ? "" : bvid.trim();
        if (id.isEmpty() || isVideoHidden(id)) return;
        if (!hasPausedRun(id) && !hasPausedRun(initialKey(id))) return;
        ProviderStore.Config config = ProviderStore.active(context);
        if (config == null || !config.usable()) return;
        resumePausedTasks(id, config);
    }

    /** Recompute the merged phase after a worker exits so a paused analysis never reads as active. */
    private void refreshPausedPhaseIfNeeded(String bvid) {
        String key = bvid == null ? "" : bvid.trim();
        if (key.isEmpty()) return;
        boolean paused;
        synchronized (lock) {
            JSONObject main = bundles.get(key);
            JSONObject draft = initialBundles.get(key);
            paused = pausedRuns.containsKey(key) || pausedRuns.containsKey(initialKey(key))
                || (main != null && "paused".equals(stringValue(main, "phase").trim()))
                || (draft != null && "paused".equals(stringValue(draft, "phase").trim()));
        }
        if (paused) publishMergedAndPersist(key);
    }

    private void queuePendingSay(String bvid, String text) {
        queuePendingSay(bvid, text, "", "");
    }

    private void queuePendingSay(String bvid, String text, String imagePath, String label) {
        synchronized (lock) {
            String key = bvid.trim();
            if (pendingSays.size() >= 64 && !pendingSays.containsKey(key)) pendingSays.clear();
            Deque<PendingSay> queue = pendingSays.get(key);
            if (queue == null) {
                queue = new ArrayDeque<>();
                pendingSays.put(key, queue);
            }
            queue.addLast(new PendingSay(text == null ? "" : text.trim(), imagePath, label));
        }
    }

    private List<PendingSay> takePendingSays(String bvid) {
        synchronized (lock) {
            Deque<PendingSay> queue = pendingSays.remove(bvid.trim());
            if (queue == null) return new ArrayList<>();
            return new ArrayList<>(queue);
        }
    }

    private boolean hasPendingSays(String bvid) {
        synchronized (lock) {
            Deque<PendingSay> queue = pendingSays.get(bvid.trim());
            return queue != null && !queue.isEmpty();
        }
    }

    /** Current analysis phase for a video: missing / draft / enriching / ready. */
    String phaseOf(String bvid) {
        String key = bvid == null ? "" : bvid.trim();
        if (key.isEmpty()) return "missing";
        JSONObject bundle = cachedBundle(key);
        if (bundle == null) return "missing";
        String phase = stringValue(bundle, "phase").trim();
        if (phase.isEmpty()) phase = isLoopActive(key) ? "enriching" : "ready";
        return phase;
    }

    /**
     * Every playback window owns exactly one conversation: sidebar-<bvid>.
     * Make sure it exists in memory and is focused before any AI/AR question.
     */
    void focusVideoConversation(String bvid, String title) {
        String id = bvid == null ? "" : bvid.trim();
        if (id.isEmpty()) return;
        synchronized (lock) {
            hiddenVideos.remove(id);
        }
        if (ProviderStore.hasUsableConfig(context)) prewarm(id);
        String entryId = chatIdFor(id);
        String draftId = initialChatIdFor(id);
        synchronized (store) {
            if (store.getMeta(entryId) == null) {
                AgentModels.Chat fresh = newSidebarChat(id, title == null ? "" : title,
                    ProviderStore.modelId(context), System.currentTimeMillis());
                fresh.openedBvid = id;
                fresh.openedTitle = title == null ? "" : title;
                fresh.note = "AI 陪看 · 正在准备当前视频";
                store.saveFromSidebar(fresh);
            }
            if (store.getMeta(draftId) == null) {
                AgentModels.Chat draft = newSidebarChat(id, title == null ? "" : title,
                    ProviderStore.modelId(context), System.currentTimeMillis());
                draft.id = draftId;
                draft.title = chatTitle(title == null ? "" : title) + " · 初稿";
                draft.openedBvid = id;
                draft.openedTitle = title == null ? "" : title;
                draft.note = "AI 陪看 · 正在生成初稿…";
                store.saveFromSidebar(draft);
            }
        }
        if (engine != null) engine.focusSidebarChat(entryId);
    }

    /** True while any sidebar analysis, quick-overview or Q&A task is still running. */
    boolean hasActiveWork() {
        synchronized (lock) {
            return !activeAsks.isEmpty() || !enriching.isEmpty() || !pendingSays.isEmpty()
                || !generations.isEmpty();
        }
    }

    /** Drop in-memory bundle caches for conversations removed by retention cleanup. */
    void dropCachedVideos(Set<String> bvids) {
        if (bvids == null || bvids.isEmpty()) return;
        List<String> dropped = new ArrayList<>();
        synchronized (lock) {
            for (String raw : bvids) {
                String key = raw == null ? "" : raw.trim();
                if (key.isEmpty()) continue;
                bundles.remove(key);
                initialBundles.remove(key);
                mergedSnapshots.remove(key);
                publishedRevisions.remove(key);
                pendingSays.remove(key);
                hiddenVideos.remove(key);
                pausedRuns.remove(key);
                pausedRuns.remove(initialKey(key));
                dropped.add(key);
            }
        }
        for (String key : dropped) {
            deletePausedRunFile(key);
            deletePausedRunFile(initialKey(key));
        }
    }

    /**
     * Capture the current frame (via the existing range extractor), crop the
     * normalized region the user circled with two fingers, and persist it as a
     * small JPEG attachment for the LLM.
     */
    String captureFrameRegion(String bvid, long cid, double seconds,
                              float left, float top, float right, float bottom,
                              Path normalizedStrokePath) throws Exception {
        return captureFrameRegion(bvid, cid, seconds, left, top, right, bottom,
            normalizedStrokePath, null);
    }

    /**
     * Crop the circled region from the exact frame currently shown on screen when
     * available; only fall back to media extraction when no displayed frame was
     * supplied. This keeps both the picture and the ring position identical to
     * what the user saw while circling.
     */
    String captureFrameRegion(String bvid, long cid, double seconds,
                              float left, float top, float right, float bottom,
                              Path normalizedStrokePath, Bitmap displayedFrame) throws Exception {
        String id = bvid == null ? "" : bvid.trim();
        if (id.isEmpty() || cid <= 0) throw new IllegalStateException("缺少视频信息");
        float l = Math.max(0f, Math.min(1f, Math.min(left, right)));
        float r = Math.max(0f, Math.min(1f, Math.max(left, right)));
        float t = Math.max(0f, Math.min(1f, Math.min(top, bottom)));
        float b = Math.max(0f, Math.min(1f, Math.max(top, bottom)));
        if (r - l < 0.02f) { l = Math.max(0f, l - 0.05f); r = Math.min(1f, r + 0.05f); }
        if (b - t < 0.02f) { t = Math.max(0f, t - 0.08f); b = Math.min(1f, b + 0.08f); }
        Bitmap src = displayedFrame;
        boolean ownSrc = false;
        if (src == null || src.isRecycled()) {
            byte[] jpeg = toolkit.sidebarPreviewFrameJpeg(id, cid, seconds, 960);
            src = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
            if (src == null) throw new IllegalStateException("无法解码当前画面");
            ownSrc = true;
        }
        try {
            int sw = src.getWidth();
            int sh = src.getHeight();
            int padX = Math.max(2, Math.round(sw * 0.015f));
            int padY = Math.max(2, Math.round(sh * 0.015f));
            int x1 = Math.max(0, Math.min(sw - 1, Math.round(l * sw) - padX));
            int y1 = Math.max(0, Math.min(sh - 1, Math.round(t * sh) - padY));
            int x2 = Math.max(x1 + 1, Math.min(sw, Math.round(r * sw) + padX));
            int y2 = Math.max(y1 + 1, Math.min(sh, Math.round(b * sh) + padY));
            int cw = Math.min(sw - x1, x2 - x1);
            int ch = Math.min(sh - y1, y2 - y1);
            if (cw <= 0 || ch <= 0) throw new IllegalStateException("选区无效");
            int outW = cw;
            int outH = ch;
            if (cw > 900) {
                outW = 900;
                outH = Math.max(1, Math.round(ch * (outW / (float) cw)));
            }
            Bitmap output = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
            try {
                Canvas canvas = new Canvas(output);
                Paint blit = new Paint(Paint.FILTER_BITMAP_FLAG);
                canvas.drawBitmap(src, new Rect(x1, y1, x1 + cw, y1 + ch), new Rect(0, 0, outW, outH), blit);
                if (normalizedStrokePath != null) {
                    drawArStroke(canvas, normalizedStrokePath, sw, sh, x1, y1, cw, ch, outW, outH);
                }
                return writeFrameFile(id, output);
            } finally {
                try { output.recycle(); } catch (Throwable ignored) {}
            }
        } finally {
            if (ownSrc) {
                try { src.recycle(); } catch (Throwable ignored) {}
            }
        }
    }

    /** Draw the user's smoothed AR ring onto the cropped frame exactly where it sat on screen. */
    private void drawArStroke(Canvas canvas, Path normalizedPath, int srcW, int srcH,
                              int cropX, int cropY, int cropW, int cropH, int outW, int outH) {
        Matrix matrix = new Matrix();
        float sx = srcW * (outW / (float) cropW);
        float sy = srcH * (outH / (float) cropH);
        matrix.setScale(sx, sy);
        matrix.postTranslate(-cropX * (outW / (float) cropW), -cropY * (outH / (float) cropH));
        Path mapped = new Path();
        normalizedPath.transform(matrix, mapped);
        int accent = NativeTheme.TAB_PINK;
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor((accent & 0x00FFFFFF) | 0x26000000);
        canvas.drawPath(mapped, fill);
        float base = Math.max(4f, outW * 0.0075f);
        Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
        halo.setStyle(Paint.Style.STROKE);
        halo.setStrokeCap(Paint.Cap.ROUND);
        halo.setStrokeJoin(Paint.Join.ROUND);
        halo.setStrokeWidth(base * 2.2f);
        halo.setColor(0xEFFFFFFF);
        canvas.drawPath(mapped, halo);
        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeWidth(base);
        stroke.setColor(accent);
        canvas.drawPath(mapped, stroke);
    }

    private String writeFrameFile(String bvid, Bitmap bitmap) throws Exception {
        File dir = new File(context.getFilesDir(), "ai_frames");
        if (!dir.exists()) //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        File out = new File(dir, "ar-" + safeId(bvid) + "-" + System.currentTimeMillis() + ".jpg");
        FileOutputStream fos = new FileOutputStream(out);
        try {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 86, fos);
            fos.flush();
        } finally {
            try { fos.close(); } catch (Throwable ignored) {}
        }
        return out.getAbsolutePath();
    }

    /**
     * Ask a question about a circled frame inside the video's unique
     * conversation. The user turn (with image) is written immediately; if the
     * advanced analysis is still running, the question is queued and processed
     * automatically once analysis reaches ready.
     */
    void sayFrame(String bvid, String rawText, String imagePath, String label, double seconds) throws Exception {
        String id = bvid == null ? "" : bvid.trim();
        if (id.isEmpty()) throw new Exception("缺少视频 bvid");
        String clean = rawText == null ? "" : rawText.trim();
        if (clean.isEmpty()) clean = "解释我圈出的画面";
        String path = imagePath == null ? "" : imagePath.trim();
        if (path.isEmpty() || !new File(path).exists()) throw new Exception("圈选画面不存在");
        ProviderStore.Config config = requireConfig();
        ensureSidebarChat(id, config);
        JSONObject cached = cachedBundle(id);
        if (cached != null && chatForSidebar(id) == null) {
            recordOverview(cached, modelLabel(config), null, null, 0L);
        }
        long now = System.currentTimeMillis();
        AgentModels.Step user = new AgentModels.Step();
        user.id = "side-user-" + now + "-" + stepSeq.getAndIncrement();
        user.at = now;
        user.kind = "user";
        user.title = "";
        user.state = "ok";
        user.detail = clip(collapseWs(clean), 180);
        user.thinking = clean;
        user.tool = "user";
        String caption = label == null || label.trim().isEmpty()
            ? "圈选画面 · " + mmss((long) Math.max(0.0, seconds)) : label.trim();
        user.images.add(new AgentModels.ImageRef("frame-" + now, caption, path, 0, 0, new File(path).length()));
        appendConversationMessage(id, user, "user");
        queuePendingSay(id, clean, path, caption);
        startPendingFollowupsAsync(id, config);
        focusSidebarConversation(id);
    }

    private JSONObject setPhase(String bvid, long generation, String phase) {
        if (!generationCurrent(bvid, generation)) return null;
        JSONObject snapshot;
        boolean changed;
        synchronized (lock) {
            if (!generationCurrent(bvid, generation)) return null;
            JSONObject bundle = taskBundle(bvid);
            if (bundle == null) return null;
            changed = !phase.equals(stringValue(bundle, "phase"));
            if (changed) {
                try {
                    bundle.put("phase", phase);
                    bundle.put("revision", bundle.optLong("revision", 1L) + 1);
                } catch (Throwable ignored) {
                }
            }
            snapshot = cloneJson(bundle);
        }
        if (changed) publishMergedAndPersist(bvid);
        return snapshot;
    }

    private JSONObject setAgentWarning(String bvid, long generation, String warning) {
        if (!generationCurrent(bvid, generation)) return null;
        JSONObject snapshot;
        boolean changed;
        synchronized (lock) {
            if (!generationCurrent(bvid, generation)) return null;
            JSONObject bundle = taskBundle(bvid);
            if (bundle == null) return null;
            String previous = stringValue(bundle, "agent_warning").trim();
            String next = warning == null ? "" : warning.trim();
            changed = !previous.equals(next);
            if (changed) {
                try {
                    if (next.isEmpty()) bundle.remove("agent_warning");
                    else bundle.put("agent_warning", next);
                    bundle.put("revision", bundle.optLong("revision", 1L) + 1);
                } catch (Throwable ignored) {
                }
            }
            snapshot = cloneJson(bundle);
        }
        if (changed) publishMergedAndPersist(bvid);
        return snapshot;
    }

    // ------------------------------------------------------------ prompt / tool steps

    private static AgentModels.Step promptStepQuickPreparing(long atMs) {
        AgentModels.Step s = new AgentModels.Step();
        s.id = "side-prompt-quick";
        s.at = atMs;
        s.kind = "prompt";
        s.title = "初稿提示词";
        s.meta = "初稿生成";
        s.state = "ok";
        s.detail = "正在读取当前视频信息与字幕…";
        s.thinking = "正在读取当前视频信息与字幕…";
        s.tool = "prompt";
        return s;
    }

    private static AgentModels.Step promptStepQuick(String prompt, long atMs) {
        AgentModels.Step s = new AgentModels.Step();
        s.id = "side-prompt-quick";
        s.at = atMs;
        s.kind = "prompt";
        s.title = "初稿提示词";
        s.meta = "初稿生成";
        s.state = "ok";
        s.detail = clip(collapseWs(prompt), 180);
        s.thinking = clip(prompt, 24000);
        s.tool = "prompt";
        return s;
    }

    private static AgentModels.Step promptStepEnrich(String prompt, long atMs) {
        AgentModels.Step s = new AgentModels.Step();
        s.id = "side-prompt-enrich";
        s.at = atMs;
        s.kind = "prompt";
        s.title = "定稿提示词";
        s.meta = "定稿生成";
        s.state = "ok";
        s.detail = clip(collapseWs(prompt), 180);
        s.thinking = clip(prompt, 32000);
        s.tool = "prompt";
        return s;
    }

    private static AgentModels.Step promptStepFollowup(String id, String prompt, long atMs) {
        AgentModels.Step s = new AgentModels.Step();
        s.id = id;
        s.at = atMs;
        s.kind = "prompt";
        s.title = "追加提示词";
        s.meta = "当前内容 + 用户补充";
        s.state = "ok";
        s.detail = clip(collapseWs(prompt), 180);
        s.thinking = clip(prompt, 24000);
        s.tool = "prompt";
        return s;
    }

    private static AgentModels.Step[] toolSteps(String prefix, String title, String tool, JSONObject arguments,
                                                JSONObject output, String detail, long ms, long atMs) {
        String argsPretty = clip(pretty(arguments), 12000);
        String argsPreview = clip(collapseWs(argsPretty), 180);
        String outputPretty = clip(pretty(output), 12000);
        AgentModels.Step call = new AgentModels.Step();
        call.id = prefix + "-call";
        call.at = atMs;
        call.kind = "tool_call";
        call.title = title;
        call.meta = tool;
        call.state = "ok";
        call.detail = argsPreview;
        call.arguments = argsPretty;
        call.tool = tool;
        AgentModels.Step result = new AgentModels.Step();
        result.id = prefix + "-result";
        result.at = atMs + 1;
        result.kind = "tool_result";
        result.title = title;
        result.meta = tool;
        result.state = "ok";
        result.detail = detail;
        result.output = outputPretty;
        result.tool = tool;
        result.ms = ms;
        return new AgentModels.Step[]{call, result};
    }

    private static JSONArray cachedProcessSteps(JSONObject bundle, String model, long atMs) {
        JSONArray steps = new JSONArray();
        String bvid = stringValue(bundle, "bvid").trim();
        if (bvid.isEmpty()) return steps;
        String title = stringValue(bundle, "title").trim();
        String upName = stringValue(bundle, "up_name").trim();
        long durationS = bundle.optLong("duration_s", 0L);
        JSONObject evidence = bundle.optJSONObject("evidence");
        long subtitleCues = evidence == null ? 0 : evidence.optLong("subtitle_cues", 0L);
        long danmakuPeaks = evidence == null ? 0 : evidence.optLong("danmaku_peaks", 0L);
        JSONArray highlights = bundle.optJSONArray("highlights");
        int highlightCount = highlights == null ? 0 : highlights.length();
        JSONArray recommendations = bundle.optJSONArray("recommendations");
        int relatedCount = recommendations == null ? 0 : recommendations.length();
        String summary = stringValue(bundle, "summary").trim();
        int summaryChars = summary.codePointCount(0, summary.length());
        try {
            JSONObject infoArgs = new JSONObject().put("bvid", bvid).put("source", "cache");
            JSONObject infoOut = new JSONObject().put("bvid", bvid).put("title", title).put("up_name", upName)
                .put("duration_s", durationS).put("subtitle_cues", subtitleCues).put("cached", true);
            for (AgentModels.Step step : toolSteps("side-tool-info", "读取视频信息与字幕", "open_video",
                infoArgs, infoOut, clip(title, 60) + " · " + subtitleCues + " 条字幕 · 缓存速览", 10, atMs)) steps.put(step.toJson());
            JSONObject peaksArgs = new JSONObject().put("bvid", bvid).put("source", "cache");
            JSONObject peaksOut = new JSONObject().put("count", highlightCount).put("danmaku_peaks", danmakuPeaks)
                .put("highlights", highlights == null ? new JSONArray() : highlights).put("cached", true);
            for (AgentModels.Step step : toolSteps("side-tool-peaks", "弹幕高能片段", "danmaku_peaks",
                peaksArgs, peaksOut, highlightCount + " 个高能片段 · 缓存速览", 10, atMs + 2)) steps.put(step.toJson());
            if (recommendations != null && recommendations.length() > 0) {
                JSONObject relArgs = new JSONObject().put("bvid", bvid).put("source", "cache");
                JSONObject relOut = new JSONObject().put("count", relatedCount).put("items", recommendations).put("cached", true);
                for (AgentModels.Step step : toolSteps("side-tool-related", "相关推荐", "related_videos",
                    relArgs, relOut, relatedCount + " 条相关推荐 · 缓存速览", 10, atMs + 4)) steps.put(step.toJson());
            }
            AgentModels.Step think = new AgentModels.Step();
            think.id = "side-think-analyze";
            think.at = atMs + 6;
            think.kind = "thinking";
            think.title = "思考";
            think.meta = model;
            think.state = "ok";
            think.detail = "速览命中缓存 · " + summaryChars + " 字摘要 / " + highlightCount + " 个片段 / "
                + relatedCount + " 条相关推荐";
            think.thinking = "命中已缓存的速览分析，本次直接复用缓存，没有重新调用模型。";
            think.tool = "deepseek";
            steps.put(think.toJson());
        } catch (Throwable ignored) {
        }
        return steps;
    }

    // ------------------------------------------------------------ bundle mutation

    private static JSONArray parseChapterClipsSet(JSONObject args, double durationS) throws Exception {
        JSONArray rawClips = args == null ? null : args.optJSONArray("clips");
        if (rawClips == null && args != null) rawClips = args.optJSONArray("segments");
        if (rawClips == null) throw new Exception("clips_set 需要 clips 数组（覆盖整期视频的完整分段）");
        if (rawClips.length() == 0) throw new Exception("clips_set 至少需要一个分段，并完整覆盖整期视频");
        JSONArray rows = new JSONArray();
        for (int i = 0; i < rawClips.length(); i += 1) {
            int number = i + 1;
            JSONObject obj = rawClips.optJSONObject(i);
            if (obj == null) throw new Exception("clips_set 的 clips[" + number + "] 不是对象");
            Double startParsed = parseTime(obj.opt("start_s"));
            if (startParsed == null) throw new Exception("clips_set 的 clips[" + number + "] 缺少有效的 start_s（视频总秒数）");
            Double endParsed = parseTime(obj.opt("end_s"));
            if (endParsed == null) throw new Exception("clips_set 的 clips[" + number + "] 缺少有效的 end_s（视频总秒数）");
            double start = startParsed;
            double end = endParsed;
            if (!Double.isFinite(start) || start < 0.0) throw new Exception("clips_set 的 clips[" + number + "] start_s 无效");
            if (!Double.isFinite(end)) throw new Exception("clips_set 的 clips[" + number + "] end_s 无效");
            if (durationS > 0.0) {
                if (start > durationS + 1.0) throw new Exception("clips_set 的 clips[" + number + "] start_s 超出视频时长 " + trimNumber(durationS) + " 秒");
                if (end > durationS + 1.0) throw new Exception("clips_set 的 clips[" + number + "] end_s 超出视频时长 " + trimNumber(durationS) + " 秒");
                start = Math.min(start, durationS);
                end = Math.min(end, durationS);
            }
            if (end <= start + 0.25) throw new Exception("clips_set 的 clips[" + number + "] end_s 必须大于 start_s");
            String title = cleanBlock(firstString(obj, "title", "name"), SIDEBAR_CLIP_TITLE_MAX);
            if (title.isEmpty()) throw new Exception("clips_set 的 clips[" + number + "] title 不能为空");
            String reason = cleanBlock(firstString(obj, "reason", "summary"), SIDEBAR_CLIP_REASON_MAX);
            if (reason.isEmpty()) throw new Exception("clips_set 的 clips[" + number + "] reason 不能为空：用 1–2 句总结这一段讲了什么");
            boolean isAd = clipIsAd(obj);
            JSONObject row = new JSONObject();
            row.put("id", stringValue(obj, "id").trim());
            row.put("start_s", roundSeconds(start));
            row.put("end_s", roundSeconds(end));
            row.put("title", title);
            row.put("reason", reason);
            row.put("is_ad", isAd);
            rows.put(row);
        }
        sortClips(rows);
        if (durationS > 0.0) {
            double firstStart = rows.optJSONObject(0).optDouble("start_s", 0.0);
            if (firstStart > SIDEBAR_CLIP_BOUNDARY_TOLERANCE_S) {
                throw new Exception("clips_set 必须覆盖整期视频：第一段必须从 0 秒开始，当前从 " + trimNumber(firstStart)
                    + " 秒开始，未覆盖 0–" + mmss((long) firstStart) + " 秒；请补上开场分段并重新提交完整 clips 数组");
            }
            int lastIndex = rows.length() - 1;
            double lastEnd = rows.optJSONObject(lastIndex).optDouble("end_s", 0.0);
            if (lastEnd < durationS - SIDEBAR_CLIP_BOUNDARY_TOLERANCE_S) {
                throw new Exception("clips_set 必须覆盖整期视频：最后一段必须到视频结尾 " + mmss((long) durationS)
                    + " 秒，当前只到 " + mmss((long) lastEnd) + " 秒，未覆盖 " + mmss((long) lastEnd) + "–"
                    + mmss((long) durationS) + " 秒；请补上结尾分段并重新提交完整 clips 数组");
            }
            rows.optJSONObject(0).put("start_s", 0.0);
            rows.optJSONObject(lastIndex).put("end_s", roundSeconds(durationS));
            for (int i = 0; i < rows.length() - 1; i += 1) {
                JSONObject cur = rows.optJSONObject(i);
                JSONObject next = rows.optJSONObject(i + 1);
                double currentStart = cur.optDouble("start_s", 0.0);
                double currentEnd = cur.optDouble("end_s", 0.0);
                double nextStart = next.optDouble("start_s", 0.0);
                double nextEnd = next.optDouble("end_s", 0.0);
                double gap = nextStart - currentEnd;
                if (gap > SIDEBAR_CLIP_BOUNDARY_TOLERANCE_S) {
                    throw new Exception("clips_set 分段之间有空隙：" + mmss((long) Math.max(0, currentEnd)) + "–"
                        + mmss((long) Math.max(0, nextStart)) + " 秒。必须让上一段 end_s = 下一段 start_s，连续覆盖整期视频；请补齐后重新提交完整 clips 数组");
                }
                if (gap < -SIDEBAR_CLIP_BOUNDARY_TOLERANCE_S) {
                    throw new Exception("clips_set 分段之间重叠：上一段到 " + mmss((long) Math.max(0, currentEnd))
                        + " 秒，下一段从 " + mmss((long) Math.max(0, nextStart))
                        + " 秒开始。必须让上一段 end_s = 下一段 start_s；请调整边界后重新提交完整 clips 数组");
                }
                double boundary = roundSeconds(currentEnd);
                if (boundary <= currentStart + 0.25 || boundary >= nextEnd - 0.25) {
                    throw new Exception("clips_set 第 " + (i + 1) + " 段与第 " + (i + 2) + " 段边界过近或顺序错误，请让每段都有实际时长并首尾相接");
                }
                cur.put("end_s", boundary);
                next.put("start_s", boundary);
            }
            double lastStart = rows.optJSONObject(lastIndex).optDouble("start_s", 0.0);
            if (rows.optJSONObject(lastIndex).optDouble("end_s", 0.0) <= lastStart + 0.25) {
                throw new Exception("clips_set 最后一段时长无效，请让 end_s 大于 start_s 并覆盖到视频结尾");
            }
        } else {
            for (int i = 0; i < rows.length() - 1; i += 1) {
                JSONObject cur = rows.optJSONObject(i);
                JSONObject next = rows.optJSONObject(i + 1);
                double currentStart = cur.optDouble("start_s", 0.0);
                double currentEnd = cur.optDouble("end_s", 0.0);
                if (currentEnd <= currentStart + 0.25) {
                    throw new Exception("clips_set 第 " + (i + 1) + " 段 end_s 必须大于 start_s");
                }
                next.put("start_s", currentEnd);
            }
            int lastIndex = rows.length() - 1;
            double lastStart = rows.optJSONObject(lastIndex).optDouble("start_s", 0.0);
            if (rows.optJSONObject(lastIndex).optDouble("end_s", 0.0) <= lastStart + 0.25) {
                throw new Exception("clips_set 最后一段 end_s 必须大于 start_s");
            }
        }
        assignClipIds(rows);
        return rows;
    }

    private static JSONObject applyMutation(JSONObject bundle, String tool, JSONObject args) throws Exception {
        ensureStructured(bundle);
        double durationS = bundle.optDouble("duration_s", 0.0);
        JSONObject result;
        if ("overview_add".equals(tool)) {
            String text = cleanBlock(stringValue(args, "text"), 500);
            if (text.isEmpty()) throw new Exception("overview_add 的 text 不能为空");
            String after = stringValue(args, "after").trim();
            JSONArray overview = bundle.optJSONArray("overview");
            if (overview == null) throw new Exception("overview 数据损坏");
            if (overview.length() >= SIDEBAR_MAX_OVERVIEW_BLOCKS) {
                throw new Exception("速览段落最多 " + SIDEBAR_MAX_OVERVIEW_BLOCKS + " 段");
            }
            Set<String> used = new HashSet<>();
            for (int i = 0; i < overview.length(); i += 1) {
                JSONObject item = overview.optJSONObject(i);
                if (item != null) used.add(stringValue(item, "id"));
            }
            String id = null;
            for (int n = 1; ; n += 1) {
                String cand = "s" + n;
                if (!used.contains(cand)) {
                    id = cand;
                    break;
                }
            }
            int insertAt = overview.length();
            if (!after.isEmpty()) {
                boolean found = false;
                for (int i = 0; i < overview.length(); i += 1) {
                    JSONObject item = overview.optJSONObject(i);
                    if (item != null && after.equals(stringValue(item, "id"))) {
                        insertAt = i + 1;
                        found = true;
                        break;
                    }
                }
                if (!found) throw new Exception("overview_add: after 指定的段落不存在：" + after);
            }
            // JSONArray has no insert; rebuild.
            JSONArray rebuilt = new JSONArray();
            for (int i = 0; i < overview.length(); i += 1) {
                if (i == insertAt) rebuilt.put(new JSONObject().put("id", id).put("text", text));
                rebuilt.put(overview.opt(i));
            }
            if (insertAt >= overview.length()) rebuilt.put(new JSONObject().put("id", id).put("text", text));
            bundle.put("overview", rebuilt);
            result = new JSONObject().put("action", "overview_add").put("id", id);
        } else if ("overview_update".equals(tool)) {
            String id = stringValue(args, "id").trim();
            if (id.isEmpty()) throw new Exception("overview_update 缺少 id");
            String text = cleanBlock(stringValue(args, "text"), 500);
            if (text.isEmpty()) throw new Exception("overview_update 的 text 不能为空");
            JSONArray overview = bundle.optJSONArray("overview");
            if (overview == null) throw new Exception("overview 数据损坏");
            boolean found = false;
            for (int i = 0; i < overview.length(); i += 1) {
                JSONObject item = overview.optJSONObject(i);
                if (item != null && id.equals(stringValue(item, "id"))) {
                    item.put("text", text);
                    found = true;
                    break;
                }
            }
            if (!found) {
                StringBuilder ids = new StringBuilder();
                for (int i = 0; i < overview.length(); i += 1) {
                    JSONObject item = overview.optJSONObject(i);
                    if (item == null) continue;
                    if (ids.length() > 0) ids.append(", ");
                    ids.append(stringValue(item, "id"));
                }
                throw new Exception("overview_update: 段落不存在：" + id + "；当前可用 id：" + ids);
            }
            result = new JSONObject().put("action", "overview_update").put("id", id);
        } else if ("overview_remove".equals(tool)) {
            String id = stringValue(args, "id").trim();
            if (id.isEmpty()) throw new Exception("overview_remove 缺少 id");
            JSONArray overview = bundle.optJSONArray("overview");
            if (overview == null) throw new Exception("overview 数据损坏");
            if (overview.length() <= 1) throw new Exception("至少保留一段速览，不能删除最后一段");
            int pos = -1;
            for (int i = 0; i < overview.length(); i += 1) {
                JSONObject item = overview.optJSONObject(i);
                if (item != null && id.equals(stringValue(item, "id"))) {
                    pos = i;
                    break;
                }
            }
            if (pos < 0) {
                StringBuilder ids = new StringBuilder();
                for (int i = 0; i < overview.length(); i += 1) {
                    JSONObject item = overview.optJSONObject(i);
                    if (item == null) continue;
                    if (ids.length() > 0) ids.append(", ");
                    ids.append(stringValue(item, "id"));
                }
                throw new Exception("overview_remove: 段落不存在：" + id + "；当前可用 id：" + ids);
            }
            overview.remove(pos);
            result = new JSONObject().put("action", "overview_remove").put("id", id);
        } else if ("insight_set".equals(tool)) {
            JSONArray sections = args.optJSONArray("sections");
            if (sections == null) throw new Exception("insight_set 需要 sections 数组");
            if (sections.length() == 0) throw new Exception("insight_set 至少需要一个分组");
            JSONObject insights = normalizeInsights(args);
            int[] counts = insightCounts(insights);
            if (counts[0] == 0 || counts[1] == 0) throw new Exception("insight_set 没有可写入的信息点");
            String label = stringValue(insights, "label");
            if (label.isEmpty()) label = "信息点";
            String title = stringValue(insights, "title");
            bundle.put("insights", insights);
            result = new JSONObject().put("action", "insight_set").put("label", label).put("title", title)
                .put("sections", counts[0]).put("items", counts[1]);
        } else if ("insight_add".equals(tool)) {
            String sectionTitle = cleanBlock(firstString(args, "section", "section_title", "group", "group_title"), 40);
            if (sectionTitle.isEmpty()) throw new Exception("insight_add 需要 section（分组标题）");
            String itemTitle = cleanBlock(firstString(args, "title", "point", "point_title", "name"), 60);
            String itemText = cleanBlock(firstString(args, "text", "content", "detail"), 600);
            if (itemTitle.isEmpty()) throw new Exception("insight_add 需要要点短标题 title");
            if (itemText.isEmpty()) throw new Exception("insight_add 需要要点说明 text");
            JSONObject insights = normalizeInsights(bundle.has("insights") && !bundle.isNull("insights") ? bundle.opt("insights") : null);
            String labelArg = cleanBlock(firstString(args, "label"), 20);
            if (!labelArg.isEmpty()) insights.put("label", labelArg);
            String headlineArg = cleanBlock(firstString(args, "headline", "insight_title", "overall_title"), 80);
            if (!headlineArg.isEmpty()) insights.put("title", headlineArg);
            JSONArray sections = insights.optJSONArray("sections");
            if (sections == null) {
                sections = new JSONArray();
                insights.put("sections", sections);
            }
            JSONObject target = null;
            for (int si = 0; si < sections.length(); si += 1) {
                JSONObject section = sections.optJSONObject(si);
                if (section != null && sectionTitle.equals(stringValue(section, "title").trim())) {
                    target = section;
                    break;
                }
            }
            if (target == null) {
                if (sections.length() >= SIDEBAR_MAX_INSIGHT_SECTIONS) {
                    StringBuilder names = new StringBuilder();
                    for (int si = 0; si < sections.length(); si += 1) {
                        JSONObject sec = sections.optJSONObject(si);
                        if (sec == null) continue;
                        if (names.length() > 0) names.append("；");
                        names.append(stringValue(sec, "title"));
                    }
                    throw new Exception("insight_add 分组数量已达上限 " + SIDEBAR_MAX_INSIGHT_SECTIONS
                        + "（当前分组：" + names + "），请继续写到已有分组或改用 insight_set 精简合并");
                }
                target = new JSONObject().put("title", sectionTitle).put("items", new JSONArray());
                sections.put(target);
            }
            JSONArray targetItems = target.optJSONArray("items");
            if (targetItems == null) {
                targetItems = new JSONArray();
                target.put("items", targetItems);
            }
            for (int si = 0; si < sections.length(); si += 1) {
                JSONObject sec = sections.optJSONObject(si);
                if (sec == null) continue;
                JSONArray its = sec.optJSONArray("items");
                if (its == null) continue;
                for (int ii = 0; ii < its.length(); ii += 1) {
                    JSONObject it = its.optJSONObject(ii);
                    if (it == null) continue;
                    if (itemTitle.equals(stringValue(it, "title").trim()) && itemText.equals(stringValue(it, "text").trim())) {
                        throw new Exception("insight_add: 这条信息点已经存在，不要重复写入；请继续写入下一条或读取下一段材料");
                    }
                }
            }
            int[] beforeCounts = insightCounts(insights);
            if (beforeCounts[1] >= SIDEBAR_MAX_INSIGHT_ITEMS) {
                throw new Exception("insight_add 信息点数量已达上限 " + SIDEBAR_MAX_INSIGHT_ITEMS);
            }
            targetItems.put(new JSONObject().put("title", itemTitle).put("text", itemText));
            insights = normalizeInsights(insights);
            int[] afterCounts = insightCounts(insights);
            String label = stringValue(insights, "label");
            if (label.isEmpty()) label = "信息点";
            bundle.put("insights", insights);
            result = new JSONObject().put("action", "insight_add").put("label", label)
                .put("title", itemTitle).put("section", sectionTitle)
                .put("sections", afterCounts[0]).put("items", afterCounts[1]);
        } else if ("insight_update".equals(tool)) {
            String id = firstString(args, "id", "key", "item_id").trim();
            if (id.isEmpty()) throw new Exception("insight_update 缺少 id");
            String itemTitle = cleanBlock(firstString(args, "title", "name"), 60);
            String itemText = cleanBlock(firstString(args, "text", "value", "content", "detail"), 600);
            if (itemTitle.isEmpty() && itemText.isEmpty()) throw new Exception("insight_update 至少需要 title 或 text");
            JSONObject insights = normalizeInsights(bundle.has("insights") && !bundle.isNull("insights") ? bundle.opt("insights") : null);
            JSONArray sections = insights.optJSONArray("sections");
            JSONObject target = null;
            StringBuilder ids = new StringBuilder();
            if (sections != null) {
                for (int si = 0; si < sections.length(); si += 1) {
                    JSONObject sec = sections.optJSONObject(si);
                    JSONArray items = sec == null ? null : sec.optJSONArray("items");
                    if (items == null) continue;
                    for (int ii = 0; ii < items.length(); ii += 1) {
                        JSONObject it = items.optJSONObject(ii);
                        if (it == null) continue;
                        String itId = stringValue(it, "id").trim();
                        if (ids.length() > 0) ids.append(", ");
                        ids.append(itId);
                        if (target == null && id.equals(itId)) target = it;
                    }
                }
            }
            if (target == null) throw new Exception("insight_update: 信息点不存在：" + id + "；当前可用 id：" + ids);
            if (!itemTitle.isEmpty()) target.put("title", itemTitle);
            if (!itemText.isEmpty()) target.put("text", itemText);
            insights = normalizeInsights(insights);
            bundle.put("insights", insights);
            String label = stringValue(insights, "label");
            if (label.isEmpty()) label = "信息点";
            result = new JSONObject().put("action", "insight_update").put("id", id)
                .put("title", stringValue(target, "title")).put("label", label);
        } else if ("clips_set".equals(tool)) {
            JSONArray clips = parseChapterClipsSet(args, durationS);
            int count = clips.length();
            int adCount = 0;
            for (int i = 0; i < clips.length(); i += 1) {
                if (clipIsAd(clips.optJSONObject(i))) adCount += 1;
            }
            double lastEnd = clips.length() == 0 ? 0.0 : clips.optJSONObject(clips.length() - 1).optDouble("end_s", 0.0);
            bundle.put("clips", clips);
            bundle.put("clips_mode", SIDEBAR_CLIPS_MODE_CHAPTERS);
            result = new JSONObject().put("action", "clips_set").put("count", count)
                .put("last_end_s", lastEnd).put("ad_count", adCount).put("ad_tip", SIDEBAR_AD_RULE);
        } else if ("clip_add".equals(tool)) {
            Double startParsed = parseTime(args.opt("start_s"));
            Double endParsed = parseTime(args.opt("end_s"));
            if (startParsed == null || !Double.isFinite(startParsed) || startParsed < 0.0) {
                throw new Exception("clip_add 的 start_s 无效（需要视频总秒数，例如 6:32 写 392）");
            }
            if (endParsed == null || !Double.isFinite(endParsed)) {
                throw new Exception("clip_add 的 end_s 无效（需要视频总秒数）");
            }
            double start = startParsed;
            double end = endParsed;
            if (durationS > 0.0) {
                if (start > durationS + 1.0) throw new Exception("clip_add 的 start_s 超出视频时长 " + trimNumber(durationS) + " 秒");
                if (end > durationS + 1.0) throw new Exception("clip_add 的 end_s 超出视频时长 " + trimNumber(durationS) + " 秒");
                start = Math.min(start, durationS);
                end = Math.min(end, durationS);
            }
            if (end <= start + 0.25) throw new Exception("clip_add 的 end_s 必须大于 start_s，且每段都要有实际时长");
            start = roundSeconds(start);
            end = roundSeconds(end);
            String title = cleanBlock(firstString(args, "title", "name"), SIDEBAR_CLIP_TITLE_MAX);
            if (title.isEmpty()) throw new Exception("clip_add 的 title 不能为空");
            String reason = cleanBlock(firstString(args, "reason", "summary"), SIDEBAR_CLIP_REASON_MAX);
            if (reason.isEmpty()) throw new Exception("clip_add 的 reason 不能为空：用 1 句话总结这一段讲了什么");
            boolean isAd = clipIsAd(args);
            JSONArray existing = bundle.optJSONArray("clips");
            if (existing == null || existing.length() == 0) {
                throw new Exception("clip_add 需要已有完整分段作为基础：当前 clips 为空。请立即调用 clips_set 提交从 0 到 "
                    + trimNumber(durationS) + " 秒覆盖整期的完整 clips 数组后再用 clip_add 细化，不要继续调用 clip_add 或 clip_update");
            }
            JSONArray rawRows = new JSONArray();
            for (int i = 0; i < existing.length(); i += 1) {
                JSONObject row = existing.optJSONObject(i);
                if (row == null) continue;
                double a = row.optDouble("start_s", 0.0);
                double b = row.optDouble("end_s", 0.0);
                if (!(b > a + 0.25)) continue;
                String rowTitle = clipTitle(row);
                if (rowTitle.isEmpty()) rowTitle = "片段";
                String rowReason = clipReason(row);
                if (rowReason.isEmpty()) rowReason = rowTitle;
                String rowId = stringValue(row, "id").trim();
                boolean rowIsAd = clipIsAd(row);
                if (b <= start + 0.01 || a >= end - 0.01) {
                    rawRows.put(new JSONObject().put("id", rowId).put("start_s", roundSeconds(a))
                        .put("end_s", roundSeconds(b)).put("title", rowTitle).put("reason", rowReason)
                        .put("is_ad", rowIsAd));
                    continue;
                }
                if (start - a > 0.25) {
                    rawRows.put(new JSONObject().put("id", rowId).put("start_s", roundSeconds(a))
                        .put("end_s", roundSeconds(start)).put("title", rowTitle).put("reason", rowReason)
                        .put("is_ad", rowIsAd));
                    rowId = "";
                }
                if (b - end > 0.25) {
                    rawRows.put(new JSONObject().put("id", rowId).put("start_s", roundSeconds(end))
                        .put("end_s", roundSeconds(b)).put("title", rowTitle).put("reason", rowReason)
                        .put("is_ad", rowIsAd));
                }
            }
            rawRows.put(new JSONObject().put("start_s", start).put("end_s", end).put("title", title)
                .put("reason", reason).put("is_ad", isAd));
            JSONArray clips = parseChapterClipsSet(new JSONObject().put("clips", rawRows), durationS);
            String newId = "";
            for (int i = 0; i < clips.length(); i += 1) {
                JSONObject c = clips.optJSONObject(i);
                if (c == null) continue;
                if (Math.abs(c.optDouble("start_s", 0.0) - start) < 0.05
                    && Math.abs(c.optDouble("end_s", 0.0) - end) < 0.05
                    && title.equals(stringValue(c, "title"))) {
                    newId = stringValue(c, "id");
                    break;
                }
            }
            bundle.put("clips", clips);
            bundle.put("clips_mode", SIDEBAR_CLIPS_MODE_CHAPTERS);
            result = new JSONObject().put("action", "clip_add").put("id", newId).put("count", clips.length())
                .put("start_s", start).put("end_s", end).put("title", title).put("is_ad", isAd);
        } else if ("clip_update".equals(tool)) {
            String id = stringValue(args, "id").trim();
            if (id.isEmpty()) throw new Exception("clip_update 缺少 id");
            JSONArray clips = bundle.optJSONArray("clips");
            if (clips == null || clips.length() == 0) throw new Exception("clip_update: 当前没有分段");
            String title = cleanBlock(firstString(args, "title", "name"), SIDEBAR_CLIP_TITLE_MAX);
            String reason = cleanBlock(firstString(args, "reason", "summary"), SIDEBAR_CLIP_REASON_MAX);
            boolean hasAd = clipHasAdFlag(args);
            boolean isAd = clipIsAd(args);
            if (title.isEmpty() && reason.isEmpty() && !hasAd) {
                throw new Exception("clip_update 至少需要 title、reason 或 is_ad");
            }
            JSONObject target = null;
            for (int i = 0; i < clips.length(); i += 1) {
                JSONObject row = clips.optJSONObject(i);
                if (row != null && id.equals(stringValue(row, "id").trim())) {
                    target = row;
                    break;
                }
            }
            if (target == null) {
                StringBuilder ids = new StringBuilder();
                for (int i = 0; i < clips.length(); i += 1) {
                    JSONObject row = clips.optJSONObject(i);
                    if (row == null) continue;
                    if (ids.length() > 0) ids.append(", ");
                    ids.append(stringValue(row, "id"));
                }
                throw new Exception("clip_update: 分段不存在：" + id + "；当前可用 id：" + ids + "。id 必须原样取自当前 state.clips[].id，不要按秒数猜");
            }
            if (!title.isEmpty()) target.put("title", title);
            if (!reason.isEmpty()) target.put("reason", reason);
            if (hasAd) target.put("is_ad", isAd);
            else if (!target.has("is_ad")) target.put("is_ad", clipIsAd(target));
            result = new JSONObject().put("action", "clip_update").put("id", id)
                .put("title", clipTitle(target)).put("reason", clipReason(target))
                .put("is_ad", clipIsAd(target));
        } else {
            throw new Exception("未知的 sidebar 修改工具：" + tool);
        }
        syncBundleFields(bundle);
        long revision = bundle.optLong("revision", 1L) + 1;
        bundle.put("revision", revision);
        JSONObject state = new JSONObject();
        state.put("overview", bundle.optJSONArray("overview") == null ? JSONObject.NULL : bundle.optJSONArray("overview"));
        state.put("clips", bundle.optJSONArray("clips") == null ? JSONObject.NULL : bundle.optJSONArray("clips"));
        state.put("insights", bundle.has("insights") && !bundle.isNull("insights") ? bundle.opt("insights") : JSONObject.NULL);
        return new JSONObject().put("ok", true).put("revision", revision).put("result", result).put("state", state);
    }

    private static JSONObject compactMutationPayload(JSONObject payload, boolean keepState) {
        JSONObject copy = cloneJson(payload);
        if (keepState) return copy;
        Object state = copy.remove("state");
        if (state != null && state != JSONObject.NULL) {
            try {
                copy.put("state_omitted", "本轮还有后续修改工具调用；最新完整 state 会在本轮最后一个修改工具结果中返回。");
            } catch (Throwable ignored) {
            }
        }
        return copy;
    }

    private static String toolResultDetail(String tool, JSONObject args, JSONObject payload) {
        boolean ok = payload != null && payload.optBoolean("ok", false);
        if (!ok) return clip(payload == null ? "工具执行失败" : payload.optString("error", "工具执行失败"), 180);
        if ("overview_add".equals(tool) || "overview_update".equals(tool)) {
            JSONObject result = payload.optJSONObject("result");
            String id = result == null ? "" : result.optString("id", "");
            String text = cleanBlock(stringValue(args, "text"), 500);
            int chars = text.codePointCount(0, text.length());
            return (id.isEmpty() ? "速览已更新" : id) + " · " + chars + " 字 · " + clip(text, 60);
        }
        if ("overview_remove".equals(tool)) return "已删除段落 " + stringValue(args, "id");
        if ("insight_set".equals(tool)) {
            JSONObject result = payload.optJSONObject("result");
            String label = result == null ? "" : result.optString("label", "").trim();
            if (label.isEmpty()) label = "信息点";
            String title = result == null ? "" : result.optString("title", "").trim();
            long sections = result == null ? 0 : result.optLong("sections", 0);
            long items = result == null ? 0 : result.optLong("items", 0);
            if (title.isEmpty()) return label + " · " + sections + " 个分组 · " + items + " 条信息点";
            return label + " · " + clip(title, 24) + " · " + sections + " 个分组 · " + items + " 条信息点";
        }
        if ("clips_set".equals(tool)) {
            JSONObject result = payload.optJSONObject("result");
            long count = result == null ? 0 : result.optLong("count", 0);
            long adCount = result == null ? 0 : result.optLong("ad_count", 0);
            double lastEnd = result == null ? 0.0 : result.optDouble("last_end_s", 0.0);
            return "完整分段 · " + count + " 段 · 0:00–" + mmss((long) Math.max(0.0, lastEnd))
                + (adCount > 0 ? " · 广告 " + adCount + " 段" : "");
        }
        if ("insight_add".equals(tool)) {
            JSONObject result = payload.optJSONObject("result");
            String label = result == null ? "" : result.optString("label", "信息点").trim();
            String section = result == null ? "" : result.optString("section", "").trim();
            String title = result == null ? "" : result.optString("title", "").trim();
            long items = result == null ? 0 : result.optLong("items", 0);
            return "插入信息点 · " + label + " / " + clip(section, 18) + " / " + clip(title, 24) + " · 共 " + items + " 条";
        }
        if ("insight_update".equals(tool)) {
            JSONObject result = payload.optJSONObject("result");
            String id = result == null ? "" : result.optString("id", "");
            String title = result == null ? "" : result.optString("title", "");
            return "修改信息点 · " + id + " · " + clip(title, 60);
        }
        if ("clip_add".equals(tool)) {
            JSONObject result = payload.optJSONObject("result");
            String id = result == null ? "" : result.optString("id", "");
            long count = result == null ? 0 : result.optLong("count", 0);
            Double start = parseTime(args == null ? null : args.opt("start_s"));
            Double end = parseTime(args == null ? null : args.opt("end_s"));
            String range = start == null ? "" : mmss((long) Math.max(0.0, start.doubleValue()));
            if (end != null) range = range + "–" + mmss((long) Math.max(0.0, end.doubleValue()));
            boolean isAd = result != null && result.optBoolean("is_ad", false);
            return (id.isEmpty() ? "新分段" : id) + " · " + range + " · " + clip(stringValue(args, "title"), 40)
                + " · 共 " + count + " 段" + (isAd ? " · 广告" : "");
        }
        if ("clip_update".equals(tool)) {
            JSONObject result = payload.optJSONObject("result");
            String id = stringValue(args, "id");
            String title = stringValue(args, "title").trim();
            String reason = stringValue(args, "reason").trim();
            boolean isAd = result != null && result.optBoolean("is_ad", false);
            String label = title.isEmpty() ? reason : title;
            if (label.isEmpty()) label = isAd ? "标记为广告" : "取消广告标记";
            return id + " · " + clip(label, 60) + (isAd ? " · 广告" : "");
        }
        return "完成";
    }

    private static String toolTitle(String tool) {
        if ("overview_add".equals(tool)) return "写入速览段落";
        if ("overview_update".equals(tool)) return "细化速览段落";
        if ("overview_remove".equals(tool)) return "删除速览段落";
        if ("insight_add".equals(tool)) return "插入信息点";
        if ("insight_update".equals(tool)) return "细化信息点";
        if ("insight_set".equals(tool)) return "写入信息点";
        if ("clips_set".equals(tool)) return "写入完整分段";
        if ("clip_add".equals(tool)) return "新增片段导引";
        if ("clip_update".equals(tool)) return "细化片段导引";
        if ("clip_remove".equals(tool)) return "删除片段导引";
        if ("subtitles".equals(tool)) return "读取字幕";
        if ("danmaku".equals(tool)) return "读取弹幕";
        if ("comments".equals(tool)) return "读取评论";
        if ("video_peaks".equals(tool)) return "统计弹幕高能段";
        return "侧栏工具";
    }

    // ------------------------------------------------------------ history text helpers

    static String overviewText(JSONObject bundle) {
        if (bundle == null) return "";
        String direct = stringValue(bundle, "summary").trim();
        String derived = direct;
        if (derived.isEmpty()) {
            JSONArray overview = bundle.optJSONArray("overview");
            StringBuilder sb = new StringBuilder();
            if (overview != null) {
                for (int i = 0; i < overview.length(); i += 1) {
                    JSONObject item = overview.optJSONObject(i);
                    if (item == null) continue;
                    String text = stringValue(item, "text").trim();
                    if (text.isEmpty()) continue;
                    if (sb.length() > 0) sb.append("\n\n");
                    sb.append(text);
                }
            }
            derived = sb.toString();
        }
        StringBuilder out = new StringBuilder();
        String summary = derived.trim();
        if (!summary.isEmpty()) out.append(summary).append("\n\n");
        JSONArray highlights = bundle.optJSONArray("highlights");
        if (highlights != null) {
            List<String> rows = new ArrayList<>();
            for (int i = 0; i < highlights.length(); i += 1) {
                JSONObject item = highlights.optJSONObject(i);
                if (item == null) continue;
                Double startObj = parseTime(item.opt("start_s"));
                double start = startObj == null ? 0.0 : Math.max(0.0, startObj);
                Double endObj = parseTime(item.opt("end_s"));
                Double end = endObj != null && Double.isFinite(endObj) && endObj > start + 0.25 ? endObj : null;
                String timeText = end != null ? mmss((long) start) + "–" + mmss((long) end.doubleValue()) : mmss((long) start);
                String title = stringValue(item, "title").trim();
                if (title.isEmpty()) title = "重点片段";
                String reason = stringValue(item, "reason").trim();
                String row = "· " + timeText + " " + title;
                if (!reason.isEmpty()) row += "：" + reason;
                rows.add(row);
            }
            if (!rows.isEmpty()) {
                out.append("片段导引：\n");
                for (String row : rows) out.append(row).append('\n');
            }
        }
        return out.toString().trim();
    }

    static boolean normalizeSavedHistory(AgentModels.Chat saved) {
        if (saved == null || saved.id == null || !saved.id.startsWith("sidebar-")) return false;
        boolean changed = false;
        if (saved.systemPrompt != null && !saved.systemPrompt.isEmpty()) {
            saved.systemPrompt = "";
            changed = true;
        }
        if (saved.steps != null && normalizePromptSteps(saved.steps)) changed = true;
        if (saved.messages != null) {
            JSONArray kept = new JSONArray();
            boolean removed = false;
            for (int i = 0; i < saved.messages.length(); i += 1) {
                JSONObject message = saved.messages.optJSONObject(i);
                if (message == null) {
                    removed = true;
                    continue;
                }
                if ("system".equals(message.optString("role", ""))) {
                    removed = true;
                    continue;
                }
                kept.put(message);
            }
            if (removed) {
                saved.messages = kept;
                changed = true;
            }
        }
        return changed;
    }

    private static String stripLegacyQuickPrompt(String text) {
        if (text == null) return "";
        int index = text.indexOf("【用户提示词】");
        if (index >= 0) {
            return text.substring(index + "【用户提示词】".length()).replaceFirst("^[\\n\\r \\t]+", "");
        }
        if (text.trim().startsWith("【系统提示词 · 快速初稿】")) return "";
        return text;
    }

    private static boolean normalizePromptSteps(List<AgentModels.Step> steps) {
        boolean changed = false;
        for (AgentModels.Step step : steps) {
            if (step == null) continue;
            if ("side-prompt-quick".equals(step.id)) {
                String cleaned = stripLegacyQuickPrompt(step.thinking);
                if (!"初稿提示词".equals(step.title)) {
                    step.title = "初稿提示词";
                    changed = true;
                }
                if (!"初稿生成".equals(step.meta)) {
                    step.meta = "初稿生成";
                    changed = true;
                }
                if (!cleaned.equals(step.thinking)) {
                    step.thinking = cleaned;
                    changed = true;
                }
            } else if ("side-prompt-enrich".equals(step.id)) {
                if (!"定稿提示词".equals(step.title)) {
                    step.title = "定稿提示词";
                    changed = true;
                }
                if (!"定稿生成".equals(step.meta)) {
                    step.meta = "定稿生成";
                    changed = true;
                }
            } else if (step.id.startsWith("side-follow-") && step.id.endsWith("-prompt")) {
                if (!"追加提示词".equals(step.title)) {
                    step.title = "追加提示词";
                    changed = true;
                }
                if (!"当前内容 + 用户补充".equals(step.meta)) {
                    step.meta = "当前内容 + 用户补充";
                    changed = true;
                }
            }
        }
        return changed;
    }

    private static boolean isQuickProcessStep(String id) {
        return id.startsWith("side-tool-") || id.startsWith("side-draft-")
            || "side-prompt-quick".equals(id) || "side-think-analyze".equals(id);
    }

    private static boolean isEnrichProcessStep(String id) {
        return id.startsWith("side-enrich-") || "side-prompt-enrich".equals(id);
    }

    private static boolean isProcessStep(String id) {
        return isQuickProcessStep(id) || isEnrichProcessStep(id);
    }

    /**
     * Every row owned by the initial two-stage generation. Follow-up rows
     * (side-user-*, side-follow-*, side-reply-*) stay outside this set and are
     * kept after a fresh regeneration.
     */
    private static boolean isSidebarGeneratedStep(String id) {
        return isProcessStep(id) || "side-draft".equals(id) || "side-overview".equals(id);
    }

    private static boolean stepsEqual(AgentModels.Step a, AgentModels.Step b) {
        if (a == null || b == null) return a == b;
        return a.id.equals(b.id) && a.at == b.at && a.kind.equals(b.kind) && a.title.equals(b.title)
            && a.meta.equals(b.meta) && a.state.equals(b.state) && a.detail.equals(b.detail)
            && a.arguments.equals(b.arguments) && a.output.equals(b.output) && a.tool.equals(b.tool)
            && a.thinking.equals(b.thinking) && a.ms == b.ms && a.bytes == b.bytes
            && a.tokens == b.tokens && Math.abs(a.costCny - b.costCny) < 1e-9 && imagesEqual(a.images, b.images);
    }

    private static boolean imagesEqual(List<AgentModels.ImageRef> a, List<AgentModels.ImageRef> b) {
        int na = a == null ? 0 : a.size();
        int nb = b == null ? 0 : b.size();
        if (na != nb) return false;
        for (int i = 0; i < na; i += 1) {
            AgentModels.ImageRef x = a.get(i);
            AgentModels.ImageRef y = b.get(i);
            if (x == null || y == null) {
                if (x != y) return false;
                continue;
            }
            if (!x.key.equals(y.key) || !x.path.equals(y.path) || !x.label.equals(y.label)) return false;
        }
        return true;
    }

    private static boolean stepsSameForHistory(List<AgentModels.Step> left, List<AgentModels.Step> right) {
        if (left == null || right == null) return left == right;
        if (left.size() != right.size()) return false;
        for (int i = 0; i < left.size(); i += 1) {
            AgentModels.Step a = left.get(i).copy();
            AgentModels.Step b = right.get(i).copy();
            if ("side-overview".equals(a.id) || "side-draft".equals(a.id)) {
                a.at = 0;
                b.at = 0;
            }
            if (!stepsEqual(a, b)) return false;
        }
        return true;
    }

    private static String legacyDraftText(List<AgentModels.Step> steps) {
        AgentModels.Step think = null;
        for (AgentModels.Step s : steps) {
            if (s != null && "side-think-analyze".equals(s.id)) {
                think = s;
                break;
            }
        }
        if (think == null || think.output == null || think.output.trim().isEmpty()) return null;
        try {
            JSONObject response = new JSONObject(think.output.trim());
            JSONArray choices = response.optJSONArray("choices");
            JSONObject choice = choices == null ? null : choices.optJSONObject(0);
            JSONObject message = choice == null ? null : choice.optJSONObject("message");
            String content = message == null ? "" : stringValue(message, "content").trim();
            if (content.isEmpty()) return null;
            JSONObject parsed = parseJsonObject(content);
            if (parsed != null) {
                String summary = stripDisclaimers(cleanSummary(stringValue(parsed, "summary")));
                JSONArray highlights = parsed.optJSONArray("clips");
                if (highlights == null) highlights = parsed.optJSONArray("highlights");
                if (!summary.trim().isEmpty() || (highlights != null && highlights.length() > 0)) {
                    try {
                        JSONObject render = new JSONObject().put("summary", clip(summary, 1600))
                            .put("highlights", highlights == null ? new JSONArray() : highlights);
                        String rendered = overviewText(render);
                        if (!rendered.trim().isEmpty()) return rendered;
                    } catch (Throwable ignored) {
                    }
                }
            }
            String fallback = stripDisclaimers(cleanSummary(content));
            return fallback.trim().isEmpty() ? null : clip(fallback, 1800);
        } catch (Throwable ignored) {
            String fallback = stripDisclaimers(cleanSummary(think.output));
            return fallback.trim().isEmpty() ? null : clip(fallback, 1800);
        }
    }

    private static String enrichFallbackPrompt(JSONObject bundle) {
        String title = stringValue(bundle, "title").trim();
        String upName = stringValue(bundle, "up_name").trim();
        long durationS = bundle.optLong("duration_s", 0L);
        String bvid = stringValue(bundle, "bvid").trim();
        JSONObject state = new JSONObject();
        try {
            state.put("overview", bundle.optJSONArray("overview") == null ? new JSONArray() : bundle.optJSONArray("overview"));
            state.put("clips", bundle.optJSONArray("clips") == null ? new JSONArray() : bundle.optJSONArray("clips"));
            state.put("insights", bundle.has("insights") && !bundle.isNull("insights") ? bundle.opt("insights") : JSONObject.NULL);
        } catch (Throwable ignored) {
        }
        return SIDEBAR_FINAL_GUIDE + "\n\n## 当前视频\n视频 BV：" + bvid + "\n标题：" + title + "\nUP：" + upName
            + "\n时长：" + durationS + " 秒\n\n## 当前初始 JSON（初稿可能仍在并行生成；为空时直接独立完成）\n" + pretty(state)
            + "\n\n## 本次任务\n基于以上材料渐进完成定稿（已有初稿则保留正确内容并在其上完善）：需要补读时同轮并行发出读取调用（规则见上）；边读边写，clips 为空或未完整覆盖时先用 clips_set 提交 0–"
            + durationS + " 秒完整 clips 数组（首段 start_s=0，末段 end_s=" + durationS + "），已有完整分段后再用 clip_add / clip_update 细化；最终 overview 2–3 段约 220–380 字、clips 覆盖整期、insights 覆盖整期且不重复不凑数。全部完成后本轮 assistant content 写“完成”，还需下一轮时留空。";
    }

    private static AgentModels.Chat newSidebarChat(String bvid, String title, String model, long nowMs) {
        AgentModels.Chat chat = new AgentModels.Chat();
        chat.id = chatIdFor(bvid);
        chat.title = chatTitle(title);
        chat.model = model == null ? "" : model;
        chat.systemPrompt = "";
        chat.createdAt = nowMs / 1000L;
        chat.updatedAt = chat.createdAt;
        chat.state = "idle";
        chat.note = "AI 陪看 · 速览";
        chat.openedBvid = bvid == null ? "" : bvid;
        chat.openedTitle = title == null ? "" : title;
        chat.messages = new JSONArray();
        return chat;
    }

    // ------------------------------------------------------------ history sync

    private boolean recordOverview(JSONObject bundle, String fallbackModel, JSONArray freshSteps,
                                   AgentModels.Ask asked, long elapsedMs) {
        if (bundle == null) return false;
        String bvid = stringValue(bundle, "bvid").trim();
        if (bvid.isEmpty()) return false;
        String entryId = chatIdFor(bvid);
        AgentModels.Chat previous;
        synchronized (store) {
            previous = store.get(entryId);
            AgentModels.Chat saved = applySidebarOverview(previous, bundle, fallbackModel, freshSteps, asked, elapsedMs, System.currentTimeMillis());
            if (saved == null) return false;
            store.saveFromSidebar(saved);
        }
        engine.notifySidebarHistoryChanged(entryId);
        return true;
    }

    private AgentModels.Chat applySidebarOverview(AgentModels.Chat previous, JSONObject bundle, String fallbackModel,
                                                  JSONArray freshSteps, AgentModels.Ask asked, long elapsedMs, long atMs) {
        String bvid = stringValue(bundle, "bvid").trim();
        if (bvid.isEmpty()) return null;
        String overview = overviewText(bundle);
        if (overview.isEmpty()) return null;
        String finalText = clip(overview, 12000);
        boolean fresh = freshSteps != null;

        List<AgentModels.Step> prevSteps = previous == null ? new ArrayList<>() : new ArrayList<>(previous.steps);
        AgentModels.Step oldDraftStep = null;
        AgentModels.Step oldOverviewStep = null;
        AgentModels.Step oldQuickThink = null;
        List<AgentModels.Step> oldProcessAll = new ArrayList<>();
        List<AgentModels.Step> restSteps = new ArrayList<>();
        for (AgentModels.Step step : prevSteps) {
            if (step == null) continue;
            String sid = step.id == null ? "" : step.id;
            if ("side-draft".equals(sid)) {
                oldDraftStep = step.copy();
                continue;
            }
            if ("side-overview".equals(sid)) {
                oldOverviewStep = step.copy();
                continue;
            }
            if ("side-think-analyze".equals(sid)) oldQuickThink = step.copy();
            if (isProcessStep(sid)) {
                oldProcessAll.add(step.copy());
            } else {
                restSteps.add(step.copy());
            }
        }

        boolean wasOldDraftOnly = false;
        List<AgentModels.Step> quickProcess = new ArrayList<>();
        List<AgentModels.Step> enrichProcess = new ArrayList<>();
        String draftText;
        if (fresh) {
            for (int i = 0; i < freshSteps.length(); i += 1) {
                JSONObject row = freshSteps.optJSONObject(i);
                if (row != null) {
                    AgentModels.Step step = AgentModels.Step.fromJson(row);
                    if (step != null) quickProcess.add(step);
                }
            }
            draftText = finalText;
        } else {
            for (AgentModels.Step step : oldProcessAll) {
                if (isQuickProcessStep(step.id)) quickProcess.add(step);
                if (isEnrichProcessStep(step.id)) enrichProcess.add(step);
            }
            if (quickProcess.isEmpty()) {
                JSONArray cached = cachedProcessSteps(bundle, fallbackModel, atMs);
                for (int i = 0; i < cached.length(); i += 1) {
                    JSONObject row = cached.optJSONObject(i);
                    if (row != null) quickProcess.add(AgentModels.Step.fromJson(row));
                }
            }
            String previousPhase = previous != null && previous.sidebarBundle != null
                ? stringValue(previous.sidebarBundle, "phase") : "";
            if (oldDraftStep != null) {
                String text = oldDraftStep.thinking == null ? "" : oldDraftStep.thinking.trim();
                draftText = text.isEmpty() ? null : oldDraftStep.thinking;
            } else if (oldOverviewStep != null) {
                String legacyDraft = legacyDraftText(prevSteps);
                if ("draft".equals(previousPhase) && enrichProcess.isEmpty()) {
                    wasOldDraftOnly = true;
                    draftText = oldOverviewStep.thinking;
                } else if (legacyDraft != null) {
                    if (enrichProcess.isEmpty() && legacyDraft.trim().equals(finalText.trim())) wasOldDraftOnly = true;
                    draftText = legacyDraft;
                } else {
                    draftText = null;
                }
            } else {
                draftText = null;
            }
        }
        if (draftText != null) {
            draftText = clip(draftText, 12000);
            if (draftText.trim().isEmpty()) draftText = null;
        }
        if (draftText != null && !fresh) {
            boolean hasQuickPrompt = false;
            for (AgentModels.Step s : quickProcess) if ("side-prompt-quick".equals(s.id)) hasQuickPrompt = true;
            if (!hasQuickPrompt && oldQuickThink != null && oldQuickThink.arguments != null && !oldQuickThink.arguments.trim().isEmpty()) {
                AgentModels.Step prompt = promptStepQuick(oldQuickThink.arguments.trim(), oldQuickThink.at);
                quickProcess.add(0, prompt);
            }
            boolean hasEnrichPrompt = false;
            for (AgentModels.Step s : enrichProcess) if ("side-prompt-enrich".equals(s.id)) hasEnrichPrompt = true;
            if (oldOverviewStep != null && !wasOldDraftOnly && !enrichProcess.isEmpty() && !hasEnrichPrompt) {
                String prompt = enrichFallbackPrompt(bundle);
                long promptAt = oldOverviewStep.at > 0 ? oldOverviewStep.at + 1 : atMs;
                enrichProcess.add(0, promptStepEnrich(prompt, promptAt));
            }
        }
        boolean hasMutationStep = false;
        for (AgentModels.Step s : enrichProcess) {
            if ("tool_call".equals(s.kind) && ("overview_add".equals(s.tool) || "overview_update".equals(s.tool)
                || "overview_remove".equals(s.tool) || "insight_add".equals(s.tool) || "insight_set".equals(s.tool)
                || "clips_set".equals(s.tool) || "clip_add".equals(s.tool) || "clip_update".equals(s.tool)
                || "clip_remove".equals(s.tool))) {
                hasMutationStep = true;
                break;
            }
        }
        boolean includeFinal;
        if (draftText == null) includeFinal = true;
        else if (fresh) includeFinal = false;
        else if (wasOldDraftOnly && enrichProcess.isEmpty()) includeFinal = false;
        else includeFinal = oldOverviewStep != null || !draftText.trim().equals(finalText.trim()) || hasMutationStep;

        AgentModels.Step draftStep = null;
        if (draftText != null) {
            if (!fresh && oldDraftStep != null) {
                draftStep = oldDraftStep.copy();
                draftStep.id = "side-draft";
                draftStep.kind = "assistant";
                draftStep.title = "Agent 初稿";
                draftStep.state = "ok";
                draftStep.detail = clip(collapseWs(draftText), 180);
                draftStep.thinking = draftText;
                draftStep.tool = "assistant";
            } else {
                long draftMs;
                long draftTokens;
                long draftAt;
                if (fresh) {
                    draftMs = elapsedMs;
                    draftTokens = asked == null ? 0 : asked.tokensIn + asked.tokensOut;
                    draftAt = atMs;
                } else {
                    draftMs = oldQuickThink == null ? 0 : oldQuickThink.ms;
                    draftTokens = oldQuickThink == null ? 0 : oldQuickThink.tokens;
                    draftAt = oldQuickThink == null ? atMs : oldQuickThink.at + 1;
                }
                draftStep = new AgentModels.Step();
                draftStep.id = "side-draft";
                draftStep.at = draftAt;
                draftStep.kind = "assistant";
                draftStep.title = "Agent 初稿";
                draftStep.state = "ok";
                draftStep.detail = clip(collapseWs(draftText), 180);
                draftStep.thinking = draftText;
                draftStep.tool = "assistant";
                draftStep.ms = draftMs;
                draftStep.tokens = draftTokens;
            }
        }
        AgentModels.Step finalStep = null;
        if (includeFinal) {
            long enrichMs = 0;
            long enrichTokens = 0;
            for (AgentModels.Step s : enrichProcess) {
                if ("thinking".equals(s.kind)) {
                    enrichMs += s.ms;
                    enrichTokens += s.tokens;
                }
            }
            long fallbackMs = asked != null ? elapsedMs : (oldOverviewStep == null ? 0 : oldOverviewStep.ms);
            long fallbackTokens = asked != null ? asked.tokensIn + asked.tokensOut : (oldOverviewStep == null ? 0 : oldOverviewStep.tokens);
            long stepMs = (enrichMs > 0 || enrichTokens > 0) ? enrichMs : fallbackMs;
            long stepTokens = (enrichMs > 0 || enrichTokens > 0) ? enrichTokens : fallbackTokens;
            finalStep = new AgentModels.Step();
            finalStep.id = "side-overview";
            finalStep.at = atMs;
            finalStep.kind = "assistant";
            finalStep.title = draftText != null ? "Agent 定稿" : "Agent";
            finalStep.state = "ok";
            finalStep.detail = clip(collapseWs(overview), 180);
            finalStep.thinking = finalText;
            finalStep.tool = "assistant";
            finalStep.ms = stepMs;
            finalStep.tokens = stepTokens;
        }
        List<AgentModels.Step> newSteps = new ArrayList<>();
        newSteps.addAll(quickProcess);
        if (draftStep != null) newSteps.add(draftStep);
        newSteps.addAll(enrichProcess);
        if (finalStep != null) newSteps.add(finalStep);
        newSteps.addAll(restSteps);
        normalizePromptSteps(newSteps);

        JSONArray qaMessages = new JSONArray();
        if (previous != null && previous.messages != null) {
            boolean seenUser = false;
            for (int i = 0; i < previous.messages.length(); i += 1) {
                Object raw = previous.messages.opt(i);
                if (raw instanceof JSONObject) {
                    JSONObject m = (JSONObject) raw;
                    if (!seenUser && !"user".equals(m.optString("role", ""))) continue;
                    seenUser = true;
                    try {
                        qaMessages.put(new JSONObject(m.toString()));
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        JSONArray newMessages = new JSONArray();
        try {
            if (draftText != null) newMessages.put(new JSONObject().put("role", "assistant").put("content", draftText));
            if (includeFinal) newMessages.put(new JSONObject().put("role", "assistant").put("content", overview));
            for (int i = 0; i < qaMessages.length(); i += 1) newMessages.put(qaMessages.opt(i));
        } catch (Throwable ignored) {
        }
        JSONObject snapshot = cloneJson(bundle);
        ensureStructured(snapshot);
        boolean stepsChanged = previous == null || !stepsSameForHistory(previous.steps, newSteps);
        boolean messagesChanged = previous == null || !jsonArrayEquals(previous.messages, newMessages);
        boolean bundleChanged = previous == null || previous.sidebarBundle == null
            || !previous.sidebarBundle.toString().equals(snapshot.toString());
        if (!stepsChanged && !messagesChanged && !bundleChanged && asked == null && previous != null) return null;

        String bundleTitle = stringValue(bundle, "title").trim();
        String upName = stringValue(bundle, "up_name").trim();
        String cover = stringValue(bundle, "cover").trim();
        long durationS = bundle.optLong("duration_s", 0L);
        String model = stringValue(bundle, "model").trim();
        if (model.isEmpty()) model = fallbackModel == null ? "" : fallbackModel.trim();
        AgentModels.Chat saved = previous != null ? previous : newSidebarChat(bvid, bundleTitle, model, atMs);
        saved.id = chatIdFor(bvid);
        if (!bundleTitle.isEmpty()) saved.title = chatTitle(bundleTitle);
        else if (saved.title == null || saved.title.trim().isEmpty()) saved.title = chatTitle(saved.openedTitle);
        String videoTitle = bundleTitle.isEmpty() ? (saved.openedTitle == null ? "" : saved.openedTitle) : bundleTitle;
        if (!model.isEmpty()) saved.model = model;
        saved.openedBvid = bvid;
        saved.openedTitle = videoTitle;
        saved.systemPrompt = "";
        saved.steps = newSteps;
        saved.state = "idle";
        int turns = 0;
        for (AgentModels.Step step : newSteps) if ("user".equals(step.kind)) turns += 1;
        if (turns > 0) saved.note = "AI 陪看 · 速览 + " + turns + " 轮问答";
        else if (!includeFinal && draftText != null) saved.note = "AI 陪看 · 快速初稿";
        else saved.note = "AI 陪看 · 速览";
        if (asked != null) {
            saved.tokensIn += asked.tokensIn;
            saved.tokensOut += asked.tokensOut;
            saved.tokensCached += Math.min(asked.tokensCached, asked.tokensIn);
            saved.costCny += asked.costCny;
            saved.modelMs += elapsedMs;
        }
        saved.updatedAt = System.currentTimeMillis() / 1000L;
        saved.messages = newMessages;
        saved.sidebarBundle = snapshot;
        return saved;
    }

    private static boolean jsonArrayEquals(JSONArray a, JSONArray b) {
        if (a == null || b == null) return a == b;
        return a.toString().equals(b.toString());
    }

    private void appendProcessSteps(String bvid, List<AgentModels.Step> steps, double[] usage, boolean beforeOverview) {
        if (steps == null || steps.isEmpty()) return;
        upsertProcessSteps(bvid, steps, usage, beforeOverview);
    }

    private void upsertProcessSteps(String bvid, List<AgentModels.Step> steps, double[] usage, boolean beforeOverview) {
        if ((steps == null || steps.isEmpty()) && usage == null) return;
        String entryId = taskChatId(bvid);
        upsertStepsInChat(entryId, steps, usage, beforeOverview);
        if (inInitialTask()) {
            // Mirror the separate initial conversation's live process into the
            // video's main transcript so both concurrent analyses are visible.
            String mainId = chatIdFor(bvid);
            upsertStepsInChat(mainId, steps, null, beforeOverview);
            engine.notifySidebarHistoryChanged(mainId);
        } else {
            engine.notifySidebarHistoryChanged(entryId);
        }
        notifyProcessChanged(bvid);
    }

    private void upsertStepsInChat(String entryId, List<AgentModels.Step> steps, double[] usage, boolean beforeOverview) {
        boolean changed = false;
        synchronized (store) {
            AgentModels.Chat chat = store.get(entryId);
            if (chat == null) return;
            List<AgentModels.Step> added = new ArrayList<>();
            if (steps != null) {
                for (AgentModels.Step step : steps) {
                    if (step == null) continue;
                    int position = -1;
                    for (int i = 0; i < chat.steps.size(); i += 1) {
                        AgentModels.Step existing = chat.steps.get(i);
                        if (existing != null && step.id.equals(existing.id)) {
                            position = i;
                            break;
                        }
                    }
                    if (position >= 0) {
                        if (!stepsEqual(chat.steps.get(position), step)) {
                            chat.steps.set(position, step);
                            changed = true;
                        }
                    } else {
                        added.add(step);
                    }
                }
            }
            if (!added.isEmpty()) {
                if (beforeOverview) {
                    for (AgentModels.Step step : added) insertGeneratedStepLocked(chat.steps, step);
                } else {
                    chat.steps.addAll(added);
                }
                changed = true;
            }
            if (usage != null) {
                chat.tokensIn += (long) usage[0];
                chat.tokensOut += (long) usage[1];
                chat.tokensCached += (long) Math.min(usage[2], usage[0]);
                chat.costCny += usage[3];
                chat.modelMs += (long) usage[4];
                changed = true;
            }
            if (!changed) return;
            chat.updatedAt = System.currentTimeMillis() / 1000L;
            store.saveFromSidebar(chat);
        }
    }

    /**
     * Insert or update one generated row in its canonical place: before the
     * final side-overview row (when present) and before every follow-up row, so
     * regenerating the overview never reorders old conversational turns.
     */
    private static boolean insertGeneratedStepLocked(List<AgentModels.Step> steps, AgentModels.Step step) {
        if (steps == null || step == null) return false;
        for (int i = 0; i < steps.size(); i += 1) {
            AgentModels.Step existing = steps.get(i);
            if (existing != null && step.id != null && step.id.equals(existing.id)) {
                if (stepsEqual(existing, step)) return false;
                steps.set(i, step);
                return true;
            }
        }
        int insertAt = steps.size();
        for (int i = 0; i < steps.size(); i += 1) {
            AgentModels.Step existing = steps.get(i);
            if (existing == null) continue;
            String sid = existing.id == null ? "" : existing.id;
            if ("side-overview".equals(sid) || !isSidebarGeneratedStep(sid)) {
                insertAt = i;
                break;
            }
        }
        steps.add(insertAt, step);
        return true;
    }

    private void appendConversationMessage(String bvid, AgentModels.Step step, String role) {
        String entryId = taskChatId(bvid);
        synchronized (store) {
            AgentModels.Chat chat = store.get(entryId);
            if (chat == null) return;
            int pos = -1;
            for (int i = 0; i < chat.steps.size(); i += 1) {
                AgentModels.Step existing = chat.steps.get(i);
                if (existing != null && step.id.equals(existing.id)) {
                    pos = i;
                    break;
                }
            }
            if (pos >= 0) chat.steps.set(pos, step);
            else chat.steps.add(step);
            try {
                chat.messages.put(new JSONObject().put("role", role).put("content", step.thinking));
            } catch (Throwable ignored) {
            }
            chat.updatedAt = System.currentTimeMillis() / 1000L;
            store.saveFromSidebar(chat);
        }
        if (!inInitialTask()) engine.notifySidebarHistoryChanged(entryId);
        notifyProcessChanged(bvid);
    }

    private AgentModels.Chat chatForSidebar(String bvid) {
        synchronized (store) {
            return store.get(taskChatId(bvid));
        }
    }

    /**
     * Normalize and migrate one saved sidebar history entry on open, like the
     * desktop select_chat path: strip legacy system prompts, normalize prompt
     * rows, backfill evidence rows and recover the quick-draft round.
     */
    boolean prepareSavedHistory(AgentModels.Chat chat) {
        if (chat == null || chat.id == null || !chat.id.startsWith("sidebar-")) return false;
        String bvid = chat.openedBvid != null && !chat.openedBvid.trim().isEmpty()
            ? chat.openedBvid.trim() : chat.id.substring("sidebar-".length());
        synchronized (store) {
            boolean changed = normalizeSavedHistory(chat);
            if (isLoopActive(bvid)) return changed;
            boolean hasProcess = false;
            boolean hasDraft = false;
            boolean hasOverview = false;
            boolean hasQuickPrompt = false;
            boolean hasEnrichPrompt = false;
            boolean hasEnrichProcess = false;
            for (AgentModels.Step step : chat.steps) {
                if (step == null || step.id == null) continue;
                String sid = step.id;
                if (isProcessStep(sid)) hasProcess = true;
                if ("side-draft".equals(sid)) hasDraft = true;
                if ("side-overview".equals(sid)) hasOverview = true;
                if ("side-prompt-quick".equals(sid)) hasQuickPrompt = true;
                if ("side-prompt-enrich".equals(sid)) hasEnrichPrompt = true;
                if (sid.startsWith("side-enrich-")) hasEnrichProcess = true;
            }
            boolean canRecoverDraft = !hasDraft && hasOverview && legacyDraftText(chat.steps) != null;
            boolean needsPromptBackfill = !hasQuickPrompt || (hasEnrichProcess && !hasEnrichPrompt);
            if (hasOverview && (!hasProcess || canRecoverDraft || needsPromptBackfill)) {
                JSONObject bundle = bundleGetInternal(bvid);
                if (bundle == null) bundle = bundleFromHistory(bvid);
                if (bundle != null) {
                    ensureStructured(bundle);
                    String fallback = chat.model == null ? "" : chat.model;
                    String model = stringValue(bundle, "model").trim();
                    if (model.isEmpty()) model = fallback;
                    AgentModels.Chat updated = applySidebarOverview(chat, bundle, model, null, null, 0L,
                        System.currentTimeMillis());
                    if (updated != null) changed = true;
                }
            }
            return changed;
        }
    }

    private JSONObject bundleFromHistory(String bvid) {
        String entryId = chatIdFor(bvid);
        AgentModels.Chat chat;
        synchronized (store) {
            chat = store.get(entryId);
        }
        if (chat == null) return null;
        if (chat.sidebarBundle != null) {
            try {
                JSONObject bundle = cloneJson(chat.sidebarBundle);
                ensureStructured(bundle);
                JSONArray overview = bundle.optJSONArray("overview");
                if (overview != null && overview.length() > 0) {
                    bundle.put("bvid", bvid);
                    if (stringValue(bundle, "title").trim().isEmpty()) bundle.put("title", chat.openedTitle == null ? "" : chat.openedTitle);
                    if (stringValue(bundle, "up_name").trim().isEmpty()) bundle.put("up_name", "");
                    if (stringValue(bundle, "cover").trim().isEmpty()) bundle.put("cover", "");
                    if (bundle.optLong("duration_s", 0L) == 0) bundle.put("duration_s", 0L);
                    if (stringValue(bundle, "model").trim().isEmpty()) bundle.put("model", chat.model == null ? "" : chat.model);
                    if (stringValue(bundle, "phase").trim().isEmpty()) bundle.put("phase", "ready");
                    if (!bundle.has("revision") || bundle.isNull("revision")) bundle.put("revision", 1);
                    return bundle;
                }
            } catch (Throwable ignored) {
            }
        }
        // Legacy fallback: parse rendered overview text.
        String rendered = "";
        for (AgentModels.Step step : chat.steps) {
            if (step != null && "side-overview".equals(step.id) && step.thinking != null && !step.thinking.trim().isEmpty()) {
                rendered = step.thinking;
                break;
            }
        }
        if (rendered.isEmpty() && chat.messages != null && chat.messages.length() > 1) {
            JSONObject m = chat.messages.optJSONObject(1);
            if (m != null && "assistant".equals(m.optString("role", ""))) rendered = m.optString("content", "");
        }
        if (rendered.trim().isEmpty()) return null;
        return legacyBundle(bvid, chat.openedTitle == null ? "" : chat.openedTitle, "", "", 0L,
            chat.model == null ? "" : chat.model, rendered);
    }

    private static JSONObject legacyBundle(String bvid, String title, String upName, String cover,
                                           long durationS, String model, String rendered) {
        String marker = "片段导引：";
        int splitAt = -1;
        int search = 0;
        while (true) {
            int idx = rendered.indexOf(marker, search);
            if (idx < 0) break;
            if (idx == 0 || rendered.charAt(idx - 1) == '\n') {
                splitAt = idx;
                break;
            }
            search = idx + marker.length();
        }
        String prose = splitAt >= 0 ? rendered.substring(0, splitAt).trim() : rendered.trim();
        String bullets = splitAt >= 0 ? rendered.substring(splitAt + marker.length()) : null;
        JSONArray overview = overviewBlocksFromSummary(prose);
        if (overview.length() == 0) return null;
        JSONArray clips = new JSONArray();
        Set<String> used = new HashSet<>();
        if (bullets != null) {
            for (String rawLine : bullets.split("\n")) {
                String line = rawLine.trim().replaceAll("^[·•\\-*]+", "").trim();
                if (line.isEmpty()) continue;
                String[] parts = line.split("\\s+", 2);
                if (parts.length == 0) continue;
                String timeToken = parts[0];
                String rest = parts.length > 1 ? parts[1].trim() : "";
                Double start = null;
                Double end = null;
                for (String sep : new String[]{"–", "—", "~", "-"}) {
                    int pos = timeToken.indexOf(sep);
                    if (pos > 0) {
                        Double s1 = parseClockSeconds(timeToken.substring(0, pos));
                        Double s2 = parseClockSeconds(timeToken.substring(pos + sep.length()));
                        if (s1 != null && s2 != null && s2 > s1) {
                            start = s1;
                            end = s2;
                            break;
                        }
                    }
                }
                if (start == null) start = parseClockSeconds(timeToken);
                if (start == null) continue;
                int colon = rest.indexOf('：');
                String clipT = colon >= 0 ? rest.substring(0, colon).trim() : rest;
                String reason = colon >= 0 ? rest.substring(colon + 1).trim() : "";
                if (clipT.isEmpty()) continue;
                String id = chooseId("c" + (long) roundMs(start), used);
                JSONObject item = new JSONObject();
                try {
                    item.put("id", id);
                    item.put("start_s", start);
                    if (end != null) item.put("end_s", end);
                    item.put("title", clip(clipT, 40));
                    item.put("reason", clip(reason, 80));
                } catch (Throwable ignored) {
                }
                clips.put(item);
            }
        }
        fillClipEnds(clips, durationS);
        JSONObject bundle = new JSONObject();
        try {
            bundle.put("bvid", bvid);
            bundle.put("title", title);
            bundle.put("up_name", upName);
            bundle.put("cover", cover);
            bundle.put("duration_s", durationS);
            bundle.put("tname", "");
            bundle.put("generated_at", System.currentTimeMillis() / 1000L);
            bundle.put("model", model);
            bundle.put("revision", 1);
            bundle.put("phase", "ready");
            bundle.put("overview", overview);
            bundle.put("clips", clips);
            bundle.put("summary", "");
            bundle.put("highlights", new JSONArray());
            bundle.put("tags", new JSONArray());
            bundle.put("recommendations", new JSONArray());
            JSONObject evidence = new JSONObject();
            evidence.put("subtitle_cues", 0);
            evidence.put("danmaku_peaks", 0);
            bundle.put("evidence", evidence);
            bundle.put("from_history", true);
        } catch (Throwable ignored) {
        }
        ensureStructured(bundle);
        return bundle;
    }

    private static Double parseClockSeconds(String token) {
        if (token == null) return null;
        String[] parts = token.trim().split(":");
        if (parts.length < 2 || parts.length > 3) return null;
        double total = 0;
        try {
            for (String part : parts) {
                double value = Double.parseDouble(part.trim());
                if (!Double.isFinite(value) || value < 0) return null;
                total = total * 60.0 + value;
            }
            return total;
        } catch (Throwable ignored) {
            return null;
        }
    }

    // ------------------------------------------------------------ mutation on live bundle

    private JSONObject mutateBundle(String bvid, long generation, String tool, JSONObject args) throws Exception {
        if (!generationCurrent(bvid, generation)) throw new Exception("AI 陪看分析已取消或切换了视频");
        JSONObject updated;
        JSONObject outcome;
        synchronized (lock) {
            if (!generationCurrent(bvid, generation)) throw new Exception("AI 陪看分析已取消或切换了视频");
            JSONObject bundle = taskBundle(bvid);
            if (bundle == null) throw new Exception("当前视频的 AI 陪看数据不存在");
            outcome = applyMutation(bundle, tool, args);
            updated = cloneJson(bundle);
        }
        publishMergedAndPersist(bvid);
        return outcome;
    }

    // ------------------------------------------------------------ model access

    private ProviderStore.Config requireConfig() throws Exception {
        ProviderStore.Config config = ProviderStore.active(context);
        if (config == null || !config.usable()) {
            throw new Exception("还没有配置模型 API Key，先在 Agent 设置里填写");
        }
        return config;
    }

    private static String modelLabel(ProviderStore.Config config) {
        if (config == null) return "";
        if (config.modelId != null && !config.modelId.isEmpty()) return config.modelId;
        return config.modelName == null ? "" : config.modelName;
    }

    private static boolean sidebarErrorRetryable(Throwable error) {
        if (error instanceof AgentLlm.CancelledException) return false;
        String text = (error == null || error.getMessage() == null ? "" : error.getMessage()).toLowerCase(Locale.ROOT);
        if (text.contains("http 400") || text.contains("http 401") || text.contains("http 403")
            || text.contains("http 404") || text.contains("解析失败") || text.contains("密钥")
            || text.contains("api key")) return false;
        return true;
    }

    private static boolean sidebarContentMarksDone(String content) {
        if (content == null) return false;
        String cleaned = content.trim();
        while (cleaned.length() > 0) {
            char ch = cleaned.charAt(cleaned.length() - 1);
            if (Character.isWhitespace(ch) || ch == '。' || ch == '！' || ch == '!' || ch == '.' || ch == '～' || ch == '~') {
                cleaned = cleaned.substring(0, cleaned.length() - 1).trim();
            } else break;
        }
        return "完成".equals(cleaned) || "已完成".equals(cleaned);
    }

    /**
     * Streaming model turn for the sidebar Agent loops with the desktop-style
     * transient retry. Deltas go straight to {@code listener}; cancellation is
     * wired through both the generation token's atomic flag and the active HTTP
     * call handle so cancelActive() aborts a streaming response immediately.
     */
    private AgentModels.Ask askSidebarAgentWithRetry(ProviderStore.Config config, String bvid, long generation,
                                                      JSONArray messages, JSONArray tools,
                                                      AgentLlm.DeltaListener listener) throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 3; attempt += 1) {
            if (!generationCurrent(bvid, generation)) throw new AgentLlm.CancelledException("已取消");
            AgentLlm.AskHandle handle = new AgentLlm.AskHandle();
            synchronized (lock) {
                if (!generationCurrent(bvid, generation)) throw new AgentLlm.CancelledException("已取消");
                activeAskHandles.put(generation, handle);
            }
            try {
                return AgentLlm.get().askRawStreaming(config, messages, tools, 16000, 0.3d, listener,
                    cancelFlagFor(generation), handle);
            } catch (AgentLlm.CancelledException error) {
                throw error;
            } catch (Exception error) {
                last = error;
                if (!generationCurrent(bvid, generation)) throw new AgentLlm.CancelledException("已取消");
                if (error instanceof AgentLlm.CancelledException || attempt >= 2 || !sidebarErrorRetryable(error)) {
                    throw error;
                }
                try {
                    Thread.sleep(800L * (attempt + 1));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new AgentLlm.CancelledException("已取消");
                }
            } finally {
                synchronized (lock) {
                    if (activeAskHandles.get(generation) == handle) activeAskHandles.remove(generation);
                }
            }
        }
        throw last == null ? new Exception("模型调用失败") : last;
    }

    // ------------------------------------------------------------ agent runner

    private static String sidebarToolLabel(AgentModels.ToolCall call) {
        if (isMutationTool(call.name)) return toolTitle(call.name);
        return AgentAssets.label(call.name);
    }

    private static boolean isMutationTool(String name) {
        return "overview_add".equals(name) || "overview_update".equals(name) || "overview_remove".equals(name)
            || "insight_add".equals(name) || "insight_update".equals(name) || "insight_set".equals(name)
            || "clips_set".equals(name) || "clip_add".equals(name) || "clip_update".equals(name);
    }

    private static boolean validBvid(String value) {
        if (value == null) return false;
        String v = value.trim();
        if (v.length() != 12 || !v.startsWith("BV")) return false;
        for (int i = 2; i < v.length(); i += 1) {
            char ch = v.charAt(i);
            if (!((ch >= '0' && ch <= '9') || (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z'))) return false;
        }
        return true;
    }

    private static boolean userMessagesMentionBvid(JSONArray messages, String bvid) {
        String target = bvid == null ? "" : bvid.trim();
        if (target.isEmpty() || messages == null) return false;
        for (int i = 0; i < messages.length(); i += 1) {
            JSONObject message = messages.optJSONObject(i);
            if (message == null || !"user".equals(message.optString("role", ""))) continue;
            String text = contentText(message.opt("content"));
            if (text.contains(target)) return true;
        }
        return false;
    }

    private static String contentText(Object content) {
        if (content == null || content == JSONObject.NULL) return "";
        if (content instanceof String) return (String) content;
        if (content instanceof JSONArray) {
            StringBuilder sb = new StringBuilder();
            JSONArray arr = (JSONArray) content;
            for (int i = 0; i < arr.length(); i += 1) {
                JSONObject part = arr.optJSONObject(i);
                if (part != null && part.has("text")) sb.append(part.optString("text", ""));
            }
            return sb.toString();
        }
        return String.valueOf(content);
    }

    private static boolean toolAcceptsBvid(String name) {
        if (name == null) return false;
        switch (name) {
            case "open_video":
            case "watch_clip":
            case "video_keywords":
            case "make_poster":
            case "video_peaks":
            case "related_videos":
            case "search_in_video":
            case "up_info":
            case "up_videos":
            case "subtitles":
            case "danmaku":
            case "comments":
            case "favorite":
            case "collect":
            case "follow":
                return true;
            default:
                return false;
        }
    }

    private static void bindToolCallBvid(AgentModels.ToolCall call, String currentBvid, JSONArray messages,
                                         SidebarStage stage) {
        String current = currentBvid == null ? "" : currentBvid.trim();
        if (current.isEmpty() || call == null) return;
        JSONObject args;
        String rawArgs = call.arguments == null ? "" : call.arguments.trim();
        if (rawArgs.isEmpty()) {
            args = new JSONObject();
        } else {
            try {
                args = AgentToolkit.parseArgsLenient(rawArgs);
            } catch (Throwable ignored) {
                return;
            }
        }
        String toolName = call.name == null ? "" : call.name.trim();
        if (!toolAcceptsBvid(toolName) && !args.has("bvid")) return;
        String raw = stringValue(args, "bvid").trim();
        boolean explicitOther = stage == SidebarStage.Followup
            && !raw.equals(current) && validBvid(raw) && userMessagesMentionBvid(messages, raw);
        if (!raw.equals(current) && !explicitOther) {
            try {
                args.put("bvid", current);
                call.arguments = args.toString();
            } catch (Throwable ignored) {
            }
        }
    }

    private static long toolLong(JSONObject obj, String key, long fallback) {
        if (obj == null) return fallback;
        Object v = obj.opt(key);
        if (v instanceof Number) return ((Number) v).longValue();
        return fallback;
    }

    private static final class ToolSkippedOutcome {
        String summary;
        JSONObject payload;
    }

    private static AgentModels.ToolOutcome skippedOutcome(String summary, JSONObject payload) {
        AgentModels.ToolOutcome out = new AgentModels.ToolOutcome();
        String text = pretty(payload);
        out.content = text;
        out.output = text;
        out.summary = summary;
        return out;
    }

    private AgentModels.ToolOutcome executeGeneralTool(AgentModels.Chat chat, AgentModels.ToolState state,
                                                       AgentModels.ToolCall call) throws Exception {
        int attempts = AgentToolkit.isRetryable(call.name) ? 3 : 1;
        Exception last = null;
        for (int attempt = 0; attempt < attempts; attempt += 1) {
            try {
                JSONObject args = AgentToolkit.parseArgs(call.arguments);
                return toolkit.execute(call.name, args, state, chat);
            } catch (Exception error) {
                last = error;
                if (attempt + 1 >= attempts) break;
                try {
                    Thread.sleep(450L * (attempt + 1));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new Exception("已取消");
                }
            }
        }
        throw last == null ? new Exception("工具调用失败") : last;
    }

    private AgentModels.ToolState sidebarAgentState(OpenedVideo opened, String runTag) {
        AgentModels.ToolState state = new AgentModels.ToolState();
        state.openedBvid = opened.bvid;
        state.openedTitle = opened.title;
        state.openedAid = opened.aid;
        state.openedCid = opened.cid;
        state.openedDurationS = opened.durationS;
        state.openedUpName = opened.upName;
        state.openedUpMid = opened.upMid;
        state.openedCues = new ArrayList<>(opened.cues);
        state.chat = true;
        File chatDir = store.workDir(chatIdFor(opened.bvid));
        File dir = new File(new File(chatDir, "tools"), runTag == null ? "run" : runTag);
        if (!dir.exists()) //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        state.workDir = dir.getAbsolutePath();
        return state;
    }

    private void compactImageMessages(JSONArray messages) {
        if (messages == null) return;
        int kept = 0;
        for (int i = messages.length() - 1; i >= 0; i -= 1) {
            JSONObject message = messages.optJSONObject(i);
            if (message == null) continue;
            if (!"user".equals(message.optString("role", ""))) continue;
            Object content = message.opt("content");
            if (!(content instanceof JSONArray)) continue;
            // Keep the user's original attached circled frame (index 0) across tool
            // rounds, and keep the latest few watch_clip contact sheets so the model
            // can look at frames over several rounds while it reads and writes.
            if (i == 0 || kept < SIDEBAR_KEEP_RECENT_IMAGES) {
                kept += 1;
                continue;
            }
            try {
                message.put("content", "[较早看过的画面拼图已从上下文移除；最近看过的画面仍保留，请直接基于已看过的画面写入结果。]");
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Live-update one running thinking row while model text streams in. The
     * durable copy is written when the model turn completes (upsertProcessSteps),
     * so SSE deltas stay cheap and do not rewrite chats.json or spam history
     * reloads; the in-memory chat is the same object snapshot()/FishView read.
     */
    private void updateRunningThinkingLive(String bvid, String thinkId, String thinking, String detail) {
        String entryId = taskChatId(bvid);
        boolean changed = updateRunningThinkingInChat(entryId, thinkId, thinking, detail);
        if (inInitialTask()) {
            String mainId = chatIdFor(bvid);
            boolean mirrored = updateRunningThinkingInChat(mainId, thinkId, thinking, detail);
            if (mirrored) engine.notifySidebarLiveChanged(mainId);
        } else if (changed) {
            engine.notifySidebarLiveChanged(entryId);
        }
        if (changed) notifyProcessChanged(bvid);
    }

    private boolean updateRunningThinkingInChat(String entryId, String thinkId, String thinking, String detail) {
        boolean changed = false;
        synchronized (store) {
            AgentModels.Chat chat = store.get(entryId);
            if (chat == null) return false;
            for (int i = 0; i < chat.steps.size(); i += 1) {
                AgentModels.Step step = chat.steps.get(i);
                if (step == null || !thinkId.equals(step.id)) continue;
                if (!"running".equals(step.state)) return false;
                String nextThinking = clip(thinking == null ? "" : thinking, 12000);
                String nextDetail = clip(detail == null ? "" : detail, 180);
                if (nextThinking.equals(step.thinking) && nextDetail.equals(step.detail)) return false;
                AgentModels.Step copy = step.copy();
                copy.thinking = nextThinking;
                copy.detail = nextDetail;
                chat.steps.set(i, copy);
                chat.updatedAt = System.currentTimeMillis() / 1000L;
                store.saveFromSidebar(chat);
                changed = true;
                break;
            }
        }
        return changed;
    }

    private boolean promptAdReviewIfNeeded(String bvid, OpenedVideo opened, SidebarStage stage,
                                           JSONArray messages, TurnResult result) {
        if (result.adReviewed || stage != SidebarStage.Final) return false;
        JSONObject bundle = taskBundle(bvid);
        if (bundle == null || !hasClipsContent(bundle) || clipAdCount(bundle) > 0) return false;
        try {
            messages.put(new JSONObject().put("role", "user")
                .put("content", adReviewPrompt(opened, bundle)));
            result.adReviewed = true;
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private TurnResult runAgentTurns(ProviderStore.Config config, OpenedVideo opened, String bvid, long generation,
                                     JSONArray messages, JSONArray tools, String stepPrefix, String runTag,
                                     int turnOffset, int maxTurns, SidebarStage stage,
                                     AgentModels.ToolState[] stateHolder) {
        return runAgentTurns(config, opened, bvid, generation, messages, tools, stepPrefix, runTag,
            turnOffset, maxTurns, stage, stateHolder, null);
    }

    private TurnResult runAgentTurns(ProviderStore.Config config, OpenedVideo opened, String bvid, long generation,
                                     JSONArray messages, JSONArray tools, String stepPrefix, String runTag,
                                     int turnOffset, int maxTurns, SidebarStage stage,
                                     AgentModels.ToolState[] stateHolder, PausedRun resume) {
        TurnResult result = new TurnResult();
        List<String[]> watchSeen = new ArrayList<>();
        String model = modelLabel(config);
        boolean initialStage = stage != SidebarStage.Followup;
        boolean beforeOverview = initialStage;
        if (resume != null) {
            if (resume.messages != null) messages = resume.messages;
            if (resume.stepPrefix != null && !resume.stepPrefix.isEmpty()) stepPrefix = resume.stepPrefix;
            if (resume.runTag != null && !resume.runTag.isEmpty()) runTag = resume.runTag;
            turnOffset = resume.turnOffset;
            if (resume.maxTurns > 0) maxTurns = resume.maxTurns;
            if ("draft".equals(resume.stage)) stage = SidebarStage.Draft;
            else if ("final".equals(resume.stage)) stage = SidebarStage.Final;
            initialStage = stage != SidebarStage.Followup;
            beforeOverview = initialStage;
            result.turns = Math.max(0, resume.turns);
            result.mutated = resume.mutated;
            result.stopped = resume.stopped;
            result.adReviewed = resume.adReviewed;
            result.lastContent = resume.lastContent == null ? "" : resume.lastContent;
            result.turnLog.addAll(resume.turnLog);
            watchSeen.addAll(decodeWatchSeen(resume.watchSeen));
            stateHolder[0] = decodeToolState(resume.toolState, opened);
        }
        while (result.turns < maxTurns) {
            if (!generationCurrent(bvid, generation)) return result;
            if (stage != SidebarStage.Followup && isVideoHidden(bvid)) {
                result.paused = true;
                savePausedRun(bvid, messages, result, watchSeen, stateHolder[0], stepPrefix, runTag,
                    turnOffset, maxTurns, stage);
                return result;
            }
            int round = turnOffset + result.turns + 1;
            String thinkId = stepPrefix + "-" + runTag + "-t" + round + "-think";
            AgentModels.Step runningThink = new AgentModels.Step();
            runningThink.id = thinkId;
            runningThink.at = System.currentTimeMillis();
            runningThink.kind = "thinking";
            runningThink.title = "思考";
            runningThink.meta = model;
            runningThink.state = "running";
            runningThink.detail = "Agent 编辑 · 第 " + round + " 轮 · 正在调用 " + model + " 等待回复…";
            runningThink.thinking = "正在等待模型响应…";
            runningThink.tool = "deepseek";
            upsertProcessSteps(bvid, Collections.singletonList(runningThink), null, beforeOverview);
            long callStarted = System.currentTimeMillis();
            final StringBuilder liveReasoning = new StringBuilder();
            final StringBuilder liveContent = new StringBuilder();
            final long[] lastFlush = new long[]{callStarted};
            final String liveThinkId = thinkId;
            AgentLlm.DeltaListener delta = new AgentLlm.DeltaListener() {
                @Override
                public void onDelta(String reasoningDelta, String contentDelta) {
                    if (reasoningDelta != null && !reasoningDelta.isEmpty()) liveReasoning.append(reasoningDelta);
                    if (contentDelta != null && !contentDelta.isEmpty()) liveContent.append(contentDelta);
                    if (!generationCurrent(bvid, generation)) return;
                    long now = System.currentTimeMillis();
                    if (now - lastFlush[0] < 60L) return;
                    lastFlush[0] = now;
                    StringBuilder thinking = new StringBuilder(liveReasoning);
                    if (liveContent.length() > 0) {
                        if (thinking.length() > 0) thinking.append("\n\n");
                        thinking.append(liveContent);
                    }
                    String latest = contentDelta != null && !contentDelta.trim().isEmpty()
                        ? liveContent.toString() : liveReasoning.toString();
                    updateRunningThinkingLive(bvid, liveThinkId, thinking.toString(),
                        clip(collapseWs(latest), 180));
                }
            };
            AgentModels.Ask asked;
            try {
                asked = askSidebarAgentWithRetry(config, bvid, generation, messages, tools, delta);
            } catch (Throwable error) {
                // A cancelled / superseded generation is settled by cancelActive()
                // or the newer loop; never overwrite its rows with a stale failure.
                if (!generationCurrent(bvid, generation)) return result;
                AgentModels.Step failed = new AgentModels.Step();
                failed.id = thinkId;
                failed.at = System.currentTimeMillis();
                failed.kind = "thinking";
                failed.title = "思考";
                failed.meta = model;
                failed.state = "failed";
                String msg = "模型调用失败：" + AgentEngine.messageOf(error);
                failed.detail = clip(msg, 180);
                failed.thinking = msg;
                failed.tool = "deepseek";
                upsertProcessSteps(bvid, Collections.singletonList(failed), null, beforeOverview);
                break;
            }
            long callMs = Math.max(0L, System.currentTimeMillis() - callStarted);
            if (!generationCurrent(bvid, generation)) return result;
            result.turns += 1;
            List<AgentModels.ToolCall> toolCalls = new ArrayList<>();
            for (AgentModels.ToolCall c : asked.toolCalls) {
                if (c == null) continue;
                AgentModels.ToolCall copy = new AgentModels.ToolCall();
                copy.id = c.id == null ? "" : c.id;
                String cname = c.name == null ? "" : c.name.trim();
                if ("null".equalsIgnoreCase(cname)) cname = "";
                copy.name = cname;
                String rawCopyArgs = c.arguments == null ? "" : c.arguments;
                if (!rawCopyArgs.trim().isEmpty()) {
                    try {
                        rawCopyArgs = AgentToolkit.parseArgsLenient(rawCopyArgs).toString();
                    } catch (Throwable ignored) {
                    }
                }
                copy.arguments = rawCopyArgs;
                toolCalls.add(copy);
            }
            for (AgentModels.ToolCall call : toolCalls) {
                if (!isMutationTool(call.name)) bindToolCallBvid(call, bvid, messages, stage);
            }
            StringBuilder names = new StringBuilder();
            for (AgentModels.ToolCall call : toolCalls) {
                if (names.length() > 0) names.append("、");
                names.append(call.name);
            }
            String toolSummary = names.length() == 0 ? "未调用工具" : names.toString();
            boolean adReviewNext = toolCalls.isEmpty()
                && promptAdReviewIfNeeded(bvid, opened, stage, messages, result);
            String reasoning = asked.reasoning == null ? "" : asked.reasoning.trim();
            String thought;
            if (!reasoning.isEmpty()) thought = clip(reasoning, 1200);
            else if (adReviewNext) thought = "模型没有继续调用工具，开始广告复核。";
            else if (toolCalls.isEmpty()) thought = "模型没有继续调用工具，结束编辑。";
            else thought = "第 " + round + " 轮通过工具继续：" + toolSummary;
            AgentModels.Step thinkStep = new AgentModels.Step();
            thinkStep.id = thinkId;
            thinkStep.at = System.currentTimeMillis();
            thinkStep.kind = "thinking";
            thinkStep.title = "思考";
            thinkStep.meta = model;
            thinkStep.state = "ok";
            thinkStep.detail = "Agent 编辑 · 第 " + round + " 轮 · 输入 " + asked.tokensIn + " tok · 输出 "
                + asked.tokensOut + " tok · " + (adReviewNext ? "广告复核"
                    : toolCalls.isEmpty() ? "结束编辑" : toolCalls.size() + " 个工具调用");
            thinkStep.thinking = thought;
            thinkStep.tool = "deepseek";
            thinkStep.ms = callMs;
            thinkStep.tokens = asked.tokensIn + asked.tokensOut;
            upsertProcessSteps(bvid, Collections.singletonList(thinkStep),
                new double[]{asked.tokensIn, asked.tokensOut, asked.tokensCached, asked.costCny, callMs},
                beforeOverview);
            result.turnLog.add(toolSummary);
            if (toolCalls.isEmpty()) {
                if (adReviewNext) continue;
                result.lastContent = asked.content == null ? "" : asked.content.trim();
                result.stopped = true;
                break;
            }
            try {
                JSONObject assistant = new JSONObject();
                assistant.put("role", "assistant");
                assistant.put("content", asked.content == null ? "" : asked.content);
                JSONArray calls = new JSONArray();
                for (AgentModels.ToolCall call : toolCalls) {
                    JSONObject fn = new JSONObject();
                    fn.put("name", call.name);
                    fn.put("arguments", call.arguments);
                    calls.put(new JSONObject().put("id", call.id).put("type", "function").put("function", fn));
                }
                assistant.put("tool_calls", calls);
                messages.put(assistant);
            } catch (Throwable ignored) {
            }
            compactImageMessages(messages);
            int lastMutationIndex = -1;
            for (int i = 0; i < toolCalls.size(); i += 1) {
                if (isMutationTool(toolCalls.get(i).name)) lastMutationIndex = i;
            }
            boolean roundAllOk = true;
            List<JSONObject> imageMessages = new ArrayList<>();
            AgentModels.Chat chatRef = chatForSidebar(bvid);
            for (int index = 0; index < toolCalls.size(); index += 1) {
                AgentModels.ToolCall call = toolCalls.get(index);
                if (!generationCurrent(bvid, generation)) return result;
                boolean isMutation = isMutationTool(call.name);
                String label = sidebarToolLabel(call);
                String prefix = stepPrefix + "-" + runTag + "-t" + round + "-c" + index;
                String rawArgsText = call.arguments == null ? "" : call.arguments;
                JSONObject argsValue = null;
                String argsError = "";
                if (call.name == null || call.name.trim().isEmpty()) {
                    argsError = "工具调用缺少函数名，请重新调用正确的工具后再试";
                } else {
                    try {
                        argsValue = rawArgsText.trim().isEmpty()
                            ? new JSONObject() : AgentToolkit.parseArgsLenient(rawArgsText);
                    } catch (Throwable error) {
                        argsError = "工具参数解析失败：" + AgentEngine.messageOf(error)
                            + "。请减少单次写入量并拆成多次调用重试（例如逐条 insight_add、缩短 clips_set / insight_set 的内容），字符串里的英文双引号请改用中文引号「」或转义。";
                    }
                }
                if (argsValue == null) {
                    String rawPreview = clip(rawArgsText, 12000);
                    AgentModels.Step callStep = new AgentModels.Step();
                    callStep.id = prefix + "-call";
                    callStep.at = System.currentTimeMillis();
                    callStep.kind = "tool_call";
                    callStep.title = label;
                    callStep.meta = call.name;
                    callStep.state = "failed";
                    callStep.detail = clip(collapseWs(rawPreview), 180);
                    callStep.arguments = rawPreview;
                    callStep.tool = call.name;
                    AgentModels.Step resultStep = new AgentModels.Step();
                    resultStep.id = prefix + "-result";
                    resultStep.at = callStep.at + 1;
                    resultStep.kind = "tool_result";
                    resultStep.title = label;
                    resultStep.meta = call.name;
                    resultStep.state = "failed";
                    resultStep.detail = clip(argsError, 240);
                    resultStep.arguments = rawPreview;
                    try {
                        resultStep.output = pretty(new JSONObject().put("ok", false).put("error", argsError));
                    } catch (Throwable ignored) {
                        resultStep.output = "{\"ok\":false,\"error\":\"工具参数解析失败\"}";
                    }
                    resultStep.tool = call.name;
                    List<AgentModels.Step> stepList = new ArrayList<>();
                    stepList.add(callStep);
                    stepList.add(resultStep);
                    upsertProcessSteps(bvid, stepList, null, beforeOverview);
                    try {
                        messages.put(new JSONObject().put("role", "tool").put("tool_call_id", call.id)
                            .put("content", resultStep.output));
                    } catch (Throwable ignored) {
                    }
                    roundAllOk = false;
                    continue;
                }
                String argsPretty = clip(pretty(argsValue), 12000);
                AgentModels.Step runningCall = new AgentModels.Step();
                runningCall.id = prefix + "-call";
                runningCall.at = System.currentTimeMillis();
                runningCall.kind = "tool_call";
                runningCall.title = label;
                runningCall.meta = call.name;
                runningCall.state = "running";
                runningCall.detail = clip(collapseWs(argsPretty), 180);
                runningCall.arguments = argsPretty;
                runningCall.tool = call.name;
                upsertProcessSteps(bvid, Collections.singletonList(runningCall), null, beforeOverview);
                try {
                    Thread.sleep(SIDEBAR_STEP_PAUSE_MS);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return result;
                }
                if (!generationCurrent(bvid, generation)) return result;
                long toolStarted = System.currentTimeMillis();
                if (isMutation) {
                    JSONObject payload;
                    try {
                        payload = mutateBundle(bvid, generation, call.name, argsValue);
                    } catch (Throwable error) {
                        payload = new JSONObject();
                        try {
                            payload.put("ok", false);
                            payload.put("error", AgentEngine.messageOf(error));
                        } catch (Throwable ignored) {
                        }
                    }
                    if (!generationCurrent(bvid, generation)) return result;
                    boolean ok = payload.optBoolean("ok", false);
                    if (ok) result.mutated = true;
                    else roundAllOk = false;
                    long toolMs = Math.max(0L, System.currentTimeMillis() - toolStarted);
                    boolean keepState = index == lastMutationIndex;
                    JSONObject modelPayload = compactMutationPayload(payload, keepState);
                    String detail = toolResultDetail(call.name, argsValue, payload);
                    AgentModels.Step[] steps = toolSteps(prefix, label, call.name, argsValue, modelPayload, detail, toolMs, System.currentTimeMillis());
                    if (!payload.optBoolean("ok", false)) {
                        steps[0].state = "failed";
                        steps[1].state = "failed";
                    }
                    List<AgentModels.Step> stepList = new ArrayList<>();
                    stepList.add(steps[0]);
                    stepList.add(steps[1]);
                    upsertProcessSteps(bvid, stepList, null, beforeOverview);
                    try {
                        messages.put(new JSONObject().put("role", "tool").put("tool_call_id", call.id)
                            .put("content", clip(modelPayload.toString(), 32000)));
                    } catch (Throwable ignored) {
                    }
                } else {
                    AgentModels.ToolOutcome skipped = null;
                    if ("watch_clip".equals(call.name)) {
                        long startS = toolLong(argsValue, "start_s", 0L);
                        String keyBvid = argsValue.optString("bvid", "").trim();
                        if (keyBvid.isEmpty()) keyBvid = bvid.trim();
                        String[] key = new String[]{keyBvid, String.valueOf(startS)};
                        boolean duplicate = false;
                        for (String[] seen : watchSeen) {
                            if (seen[0].equals(key[0]) && seen[1].equals(key[1])) {
                                duplicate = true;
                                break;
                            }
                        }
                        if (duplicate) {
                            try {
                                JSONObject p = new JSONObject().put("ok", true).put("skipped", true)
                                    .put("duplicate", true).put("note",
                                        "start_s = " + startS + " 的画面已经看过，不要重复请求同一段；请立即用 overview_* / insight_add 写入，clips 为空时先用 clips_set 建立完整分段、已有完整分段再用 clip_add / clip_update，或结束本轮。");
                                skipped = skippedOutcome("已看过该段画面 · 跳过重复抽帧", p);
                            } catch (Throwable ignored) {
                            }
                        } else if (watchSeen.size() >= SIDEBAR_WATCH_CLIP_MAX_SEGMENTS) {
                            try {
                                JSONObject p = new JSONObject().put("ok", true).put("skipped", true)
                                    .put("limit_reached", true).put("note",
                                        "watch_clip 已达到上限（最多 " + SIDEBAR_WATCH_CLIP_MAX_SEGMENTS
                                            + " 段不同起点）。不要继续抽帧；请基于已看过的画面、弹幕、评论和字幕立即调用 overview_* / insight_add 写入，clips 为空时先用 clips_set 建立完整分段、已有完整分段再用 clip_add / clip_update。");
                                skipped = skippedOutcome("已达画面抽帧上限 · 请开始写入", p);
                            } catch (Throwable ignored) {
                            }
                        } else {
                            watchSeen.add(key);
                        }
                    }
                    if (skipped == null && "video_keywords".equals(call.name) && beforeOverview
                        && opened != null && opened.cues.isEmpty() && opened.durationS >= 600) {
                        try {
                            JSONObject p = new JSONObject().put("ok", true).put("skipped", true)
                                .put("slow_scan_skipped", true).put("note",
                                    "当前视频没有官方字幕且时长较长，初始整理阶段已跳过全片 video_keywords 视觉扫描（很慢）。请改用 comments / danmaku 和最多 4 段不同起点的 watch_clip，随后立即用 overview_* / insight_add 写入，clips 为空时先用 clips_set 建立完整分段。");
                            skipped = skippedOutcome("无字幕长视频 · 跳过全片关键词扫描", p);
                        } catch (Throwable ignored) {
                        }
                    }
                    AgentModels.ToolOutcome outcome;
                    try {
                        if (skipped != null) outcome = skipped;
                        else {
                            if (chatRef == null) chatRef = chatForSidebar(bvid);
                            if (chatRef == null) throw new Exception("对话记录不存在");
                            // Sidebar prewarm keeps the desktop 1-sheet-per-call
                            // budget: a watch_clip call cannot fan out into many sheets.
                            AgentModels.ToolCall execCall = call;
                            if ("watch_clip".equals(call.name)) {
                                try {
                                    JSONObject bounded = new JSONObject(argsValue.toString());
                                    bounded.put("max_sheets", 1);
                                    AgentModels.ToolCall copy = new AgentModels.ToolCall();
                                    copy.id = call.id;
                                    copy.name = call.name;
                                    copy.arguments = bounded.toString();
                                    execCall = copy;
                                } catch (Throwable ignored) {
                                    execCall = call;
                                }
                            }
                            outcome = executeGeneralTool(chatRef, stateHolder[0], execCall);
                        }
                    } catch (Throwable error) {
                        roundAllOk = false;
                        outcome = null;
                        String message = AgentEngine.messageOf(error);
                        long toolMs = Math.max(0L, System.currentTimeMillis() - toolStarted);
                        if (!generationCurrent(bvid, generation)) return result;
                        JSONObject errorJson = new JSONObject();
                        try {
                            errorJson.put("ok", false);
                            errorJson.put("error", message);
                        } catch (Throwable ignored) {
                        }
                        String errorPretty = clip(pretty(errorJson), 8000);
                        AgentModels.Step callStep = new AgentModels.Step();
                        callStep.id = prefix + "-call";
                        callStep.at = System.currentTimeMillis();
                        callStep.kind = "tool_call";
                        callStep.title = label;
                        callStep.meta = call.name;
                        callStep.state = "failed";
                        callStep.detail = clip(collapseWs(argsPretty), 180);
                        callStep.arguments = argsPretty;
                        callStep.tool = call.name;
                        AgentModels.Step resultStep = new AgentModels.Step();
                        resultStep.id = prefix + "-result";
                        resultStep.at = callStep.at + 1;
                        resultStep.kind = "tool_result";
                        resultStep.title = label;
                        resultStep.meta = call.name;
                        resultStep.state = "failed";
                        resultStep.detail = clip(message, 240);
                        resultStep.arguments = argsPretty;
                        resultStep.output = errorPretty;
                        resultStep.tool = call.name;
                        resultStep.ms = toolMs;
                        List<AgentModels.Step> stepList = new ArrayList<>();
                        stepList.add(callStep);
                        stepList.add(resultStep);
                        upsertProcessSteps(bvid, stepList, null, beforeOverview);
                        try {
                            messages.put(new JSONObject().put("role", "tool").put("tool_call_id", call.id)
                                .put("content", clip(errorPretty, 20000)));
                        } catch (Throwable ignored) {
                        }
                        continue;
                    }
                    long toolMs = Math.max(0L, System.currentTimeMillis() - toolStarted);
                    if (!generationCurrent(bvid, generation)) return result;
                    AgentModels.Step callStep = new AgentModels.Step();
                    callStep.id = prefix + "-call";
                    callStep.at = System.currentTimeMillis();
                    callStep.kind = "tool_call";
                    callStep.title = label;
                    callStep.meta = call.name;
                    callStep.state = "ok";
                    callStep.detail = clip(collapseWs(argsPretty), 180);
                    callStep.arguments = argsPretty;
                    callStep.tool = call.name;
                    AgentModels.Step resultStep = new AgentModels.Step();
                    resultStep.id = prefix + "-result";
                    resultStep.at = callStep.at + 1;
                    resultStep.kind = "tool_result";
                    resultStep.title = label;
                    resultStep.meta = call.name;
                    resultStep.state = "ok";
                    resultStep.detail = outcome.summary == null ? "" : outcome.summary;
                    resultStep.arguments = argsPretty;
                    resultStep.output = clip(outcome.output == null ? "" : outcome.output, 20000);
                    resultStep.tool = call.name;
                    resultStep.images = outcome.images == null ? new ArrayList<>() : new ArrayList<>(outcome.images);
                    resultStep.ms = toolMs;
                    resultStep.bytes = outcome.bytes;
                    List<AgentModels.Step> stepList = new ArrayList<>();
                    stepList.add(callStep);
                    stepList.add(resultStep);
                    upsertProcessSteps(bvid, stepList, null, beforeOverview);
                    String toolContent = clip(outcome.content == null ? "" : outcome.content, 30000);
                    try {
                        messages.put(new JSONObject().put("role", "tool").put("tool_call_id", call.id).put("content", toolContent));
                    } catch (Throwable ignored) {
                    }
                    if (outcome.images != null && !outcome.images.isEmpty()) {
                        try {
                            if (chatRef == null) chatRef = chatForSidebar(bvid);
                            JSONArray parts = new JSONArray();
                            parts.put(new JSONObject().put("type", "text").put("text",
                                label + " 的画面拼图（" + outcome.images.size() + " 张，按时间顺序，左上角是时间戳）。"));
                            for (AgentModels.ImageRef image : outcome.images) {
                                if (image == null) continue;
                                File file = chatRef == null ? null : store.imageFile(chatRef.id, image);
                                if (file == null || !file.exists()) continue;
                                try {
                                    byte[] bytes = readBytes(file);
                                    if (bytes == null || bytes.length == 0) continue;
                                    String dataUrl = "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP);
                                    parts.put(new JSONObject().put("type", "image_url").put("image_url",
                                        new JSONObject().put("url", dataUrl).put("detail", "high")));
                                } catch (Throwable ignored) {
                                }
                            }
                            if (parts.length() > 1) {
                                imageMessages.add(new JSONObject().put("role", "user").put("content", parts));
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }
                try {
                    Thread.sleep(70L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return result;
                }
            }
            for (JSONObject imageMessage : imageMessages) {
                try {
                    messages.put(imageMessage);
                } catch (Throwable ignored) {
                }
            }
            boolean hasClips = false;
            boolean hasInsight = false;
            boolean hasOverviewMutation = false;
            for (AgentModels.ToolCall call : toolCalls) {
                if ("clips_set".equals(call.name) || "clip_add".equals(call.name) || "clip_update".equals(call.name)) hasClips = true;
                if ("insight_set".equals(call.name) || "insight_add".equals(call.name) || "insight_update".equals(call.name)) hasInsight = true;
                if ("overview_add".equals(call.name) || "overview_update".equals(call.name) || "overview_remove".equals(call.name)) {
                    hasOverviewMutation = true;
                }
            }
            // Only the quick draft keeps a one-round early-stop shortcut. The final
            // stage writes incrementally across rounds and stops when the model marks
            // the content done (or stops calling tools).
            boolean earlyDone = stage == SidebarStage.Draft && hasOverviewMutation && hasClips;
            if (initialStage && roundAllOk && (sidebarContentMarksDone(asked.content) || earlyDone)) {
                if (promptAdReviewIfNeeded(bvid, opened, stage, messages, result)) continue;
                String content = asked.content == null ? "" : asked.content.trim();
                result.lastContent = content.isEmpty() ? "完成" : content;
                result.stopped = true;
                break;
            }
        }
        return result;
    }

    private static byte[] readBytes(File file) throws Exception {
        try (InputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) >= 0) out.write(buffer, 0, read);
            return out.toByteArray();
        }
    }

    // ------------------------------------------------------------ background loops

    private void startEnrichTask(final String bvid, final long generation, final ProviderStore.Config config) {
        try {
            analysisWorkers.execute(new Runnable() {
                @Override
                public void run() {
                    TaskCtx ctx = new TaskCtx(bvid, chatIdFor(bvid), bvid, false);
                    try {
                        runAsTask(ctx, new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    if (!generationCurrent(bvid, generation)) return;
                                    ensureMainWorkingBundle(bvid, config);
                                    OpenedVideo opened;
                                    try {
                                        opened = openedOrOpen(bvid);
                                    } catch (Throwable error) {
                                        failGeneration(bvid, generation,
                                            "读取视频信息失败：" + AgentEngine.messageOf(error) + "；请点「重新分析」重试。", "enrich");
                                        return;
                                    }
                                    enrichLoop(bvid, opened, generation, config, null);
                                } catch (Throwable error) {
                                    if (generationCurrent(bvid, generation)) {
                                        failGeneration(bvid, generation,
                                            "AI 陪看生成失败：" + AgentEngine.messageOf(error) + "；请点「重新分析」重试。", "enrich");
                                    }
                                }
                            }
                        });
                    } finally {
                        releaseEnrichment(bvid, generation);
                    }
                }
            });
        } catch (Throwable error) {
            failGeneration(bvid, generation,
                "AI 陪看生成失败：" + AgentEngine.messageOf(error) + "；请点「重新分析」重试。", "enrich");
            releaseEnrichment(bvid, generation);
        }
    }

    /** Continue a paused finalize loop from its round-boundary checkpoint. */
    private void startPausedFinalTask(final String bvid, final long generation,
                                      final ProviderStore.Config config, final PausedRun run) {
        try {
            analysisWorkers.execute(new Runnable() {
                @Override
                public void run() {
                    TaskCtx ctx = new TaskCtx(bvid, chatIdFor(bvid), bvid, false);
                    try {
                        runAsTask(ctx, new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    if (!generationCurrent(bvid, generation)) return;
                                    ensureMainWorkingBundle(bvid, config);
                                    OpenedVideo opened;
                                    try {
                                        opened = openedOrOpen(bvid);
                                    } catch (Throwable error) {
                                        failGeneration(bvid, generation,
                                            "读取视频信息失败：" + AgentEngine.messageOf(error) + "；请点「重新分析」重试。", "enrich");
                                        return;
                                    }
                                    if (!generationCurrent(bvid, generation)) return;
                                    setPhase(bvid, generation, "enriching");
                                    markLiveState(bvid, "running", "AI 陪看 · 正在定稿…");
                                    JSONObject working = taskBundle(bvid);
                                    if (working == null) working = placeholderBundle(bvid, modelLabel(config), 1L);
                                    boolean completed = runFinalStage(opened, bvid, generation, config, working, null, run);
                                    if (!completed || !generationCurrent(bvid, generation)) return;
                                    dispatchPendingFollowupsConcurrent(opened, bvid, config);
                                } catch (Throwable error) {
                                    if (generationCurrent(bvid, generation)) {
                                        failGeneration(bvid, generation,
                                            "AI 陪看生成失败：" + AgentEngine.messageOf(error) + "；请点「重新分析」重试。", "enrich");
                                    }
                                }
                            }
                        });
                    } finally {
                        releaseEnrichment(bvid, generation);
                    }
                }
            });
        } catch (Throwable error) {
            failGeneration(bvid, generation,
                "AI 陪看生成失败：" + AgentEngine.messageOf(error) + "；请点「重新分析」重试。", "enrich");
            releaseEnrichment(bvid, generation);
        }
    }

    /** Continue a paused initial draft loop from its round-boundary checkpoint. */
    private void startPausedInitialTask(final String bvid, final long generation,
                                        final ProviderStore.Config config, final PausedRun run) {
        try {
            analysisWorkers.execute(new Runnable() {
                @Override
                public void run() {
                    TaskCtx ctx = new TaskCtx(bvid, initialChatIdFor(bvid), initialKey(bvid), true);
                    try {
                        runAsTask(ctx, new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    ensureMainWorkingBundle(bvid, config);
                                    runInitialGeneration(bvid, generation, config, run);
                                } catch (Throwable error) {
                                    if (generationCurrent(bvid, generation)) {
                                        failGeneration(bvid, generation,
                                            "初稿生成失败：" + AgentEngine.messageOf(error) + "；进阶主线不受影响。", "draft-error");
                                    }
                                }
                            }
                        });
                    } finally {
                        finishInitialGeneration(bvid, generation);
                    }
                }
            });
        } catch (Throwable error) {
            failGeneration(bvid, generation,
                "初稿生成失败：" + AgentEngine.messageOf(error) + "；进阶主线不受影响。", "draft-start");
            finishInitialGeneration(bvid, generation);
        }
    }

    private void ensureMainWorkingBundle(String bvid, ProviderStore.Config config) {
        String key = bvid == null ? "" : bvid.trim();
        synchronized (lock) {
            if (bundles.get(key) != null) return;
        }
        JSONObject merged = cachedBundle(key);
        synchronized (lock) {
            if (bundles.get(key) != null) return;
            long revision = merged == null ? 1L : merged.optLong("revision", 1L) + 1L;
            JSONObject placeholder = placeholderBundle(key, modelLabel(config), revision);
            if (merged != null) {
                for (String meta : new String[]{"title", "up_name", "cover", "duration_s", "tname", "tags", "evidence"}) {
                    copyIf(placeholder, merged, meta);
                }
            }
            bundles.put(key, placeholder);
        }
    }

    /**
     * Resume the finalize stage of an unfinished conversation whose draft had
     * already written overview/clips into the bundle.
     */
    private void enrichLoop(String bvid, OpenedVideo opened, long generation, ProviderStore.Config config, String peaksText) {
        JSONObject bundle = setPhase(bvid, generation, "enriching");
        if (bundle == null) return;
        if (!generationCurrent(bvid, generation)) return;
        // Resuming after a killed process: no prior loop owns the old rows now.
        settleRunningRows(bvid, "上次运行已中断");
        markLiveState(bvid, "running", "AI 陪看 · 正在定稿…");
        if (peaksText == null) peaksText = peaksFor(opened).text;
        if (!generationCurrent(bvid, generation)) return;
        boolean completed = runFinalStage(opened, bvid, generation, config, bundle, peaksText, null);
        if (!completed || !generationCurrent(bvid, generation)) return;
        drainPendingFollowups(opened, bvid, generation, config);
    }

    /**
     * Run the finalize Agent stage on the live enriching bundle, then settle the
     * bundle to ready with warning/assistant row/note and token accounting. Used
     * both right after the draft stage and when resuming an unfinished enriching.
     */
    private boolean runFinalStage(OpenedVideo opened, String bvid, long generation, ProviderStore.Config config,
                                  JSONObject bundle, String peaksText, PausedRun resume) {
        if (bundle == null || !generationCurrent(bvid, generation)) return false;
        String entryId = chatIdFor(bvid);
        String draftText = clip(overviewText(bundle), 12000);
        JSONArray tools = agentToolDefinitions();
        JSONArray messages = new JSONArray();
        String runTag;
        AgentModels.ToolState[] stateHolder;
        if (resume == null) {
            String enrichInput = enrichInput(opened, bundle, peaksText == null ? "" : peaksText);
            long now = System.currentTimeMillis();
            AgentModels.Step prompt = promptStepEnrich(enrichInput, now);
            upsertProcessSteps(bvid, Collections.singletonList(prompt), null, true);
            try {
                messages.put(new JSONObject().put("role", "user").put("content", enrichInput));
            } catch (Throwable ignored) {
            }
            runTag = generation + "-" + now;
            stateHolder = new AgentModels.ToolState[]{sidebarAgentState(opened, "final-" + runTag)};
        } else {
            runTag = resume.runTag == null || resume.runTag.isEmpty()
                ? (generation + "-" + System.currentTimeMillis()) : resume.runTag;
            stateHolder = new AgentModels.ToolState[]{null};
        }
        TurnResult result = runAgentTurns(config, opened, bvid, generation, messages, tools,
            "side-enrich", runTag, 0, SIDEBAR_FINAL_MAX_TURNS, SidebarStage.Final, stateHolder, resume);
        if (!generationCurrent(bvid, generation)) return false;
        if (result.paused) {
            setPhase(bvid, generation, "paused");
            markLiveState(bvid, "idle", "AI 陪看 · 已暂停，回到视频后继续");
            return false;
        }
        String warning = null;
        if (!result.mutated) {
            warning = "Agent Loop 没有完成任何修改，当前仍为快速初稿，结果不完整；请点「重新分析」重试。";
        } else if (!result.stopped) {
            warning = "Agent Loop 未正常完成（达到轮次上限或模型调用失败），结果可能不完整；请点「重新分析」重试。";
        }
        if (warning != null) {
            AgentModels.Step warnStep = new AgentModels.Step();
            warnStep.id = "side-enrich-warning-" + runTag;
            warnStep.at = System.currentTimeMillis();
            warnStep.kind = "thinking";
            warnStep.title = "未完成";
            warnStep.meta = "系统检查";
            warnStep.state = "failed";
            warnStep.detail = warning;
            warnStep.thinking = warning;
            warnStep.tool = "system";
            upsertProcessSteps(bvid, Collections.singletonList(warnStep), null, true);
        }
        setAgentWarning(bvid, generation, warning);
        JSONObject updated = setPhase(bvid, generation, "ready");
        if (updated == null) return false;
        injectFinishedContext(bvid, "overview", overviewText(updated));
        injectFinishedContext(bvid, "analysis", analysisContextText(updated));
        JSONObject mergedSnapshot = publishMergedAndPersist(bvid);
        String model = stringValue(updated, "model").trim();
        if (model.isEmpty()) model = modelLabel(config);
        String finalText = clip(overviewText(updated), 12000);
        boolean includeFinal = result.mutated || !finalText.trim().equals(draftText.trim());
        boolean warningSaved = warning != null;
        synchronized (store) {
            AgentModels.Chat saved = store.get(entryId);
            if (saved != null) {
                long enrichMs = 0L;
                long enrichTokens = 0L;
                for (AgentModels.Step step : saved.steps) {
                    if (step != null && "thinking".equals(step.kind) && step.id != null && step.id.startsWith("side-enrich-")) {
                        enrichMs += step.ms;
                        enrichTokens += step.tokens;
                    }
                }
                if (includeFinal) {
                    AgentModels.Step step = new AgentModels.Step();
                    step.id = "side-overview";
                    step.at = System.currentTimeMillis();
                    step.kind = "assistant";
                    step.title = "Agent 定稿";
                    step.state = "ok";
                    step.detail = clip(collapseWs(finalText), 180);
                    step.thinking = finalText;
                    step.tool = "assistant";
                    step.ms = enrichMs;
                    step.tokens = enrichTokens;
                    insertGeneratedStepLocked(saved.steps, step);
                    insertAssistantMessageBeforeFollowups(saved.messages, finalText);
                }
                if (!model.trim().isEmpty()) saved.model = model;
                saved.systemPrompt = "";
                saved.state = "idle";
                saved.note = warningSaved ? "AI 陪看 · 部分完成" : "AI 陪看 · 速览";
                saved.sidebarBundle = cloneJson(mergedSnapshot != null ? mergedSnapshot : updated);
                saved.updatedAt = System.currentTimeMillis() / 1000L;
                store.saveFromSidebar(saved);
            }
        }
        engine.notifySidebarHistoryChanged(entryId);
        notifyProcessChanged(bvid);
        return true;
    }

    // ------------------------------------------------------------ generation conversation

    private void settleRunningRows(String bvid, String detail) {
        String entryId = taskChatId(bvid);
        boolean changed = false;
        synchronized (store) {
            AgentModels.Chat saved = store.get(entryId);
            if (saved == null) return;
            for (int i = 0; i < saved.steps.size(); i += 1) {
                AgentModels.Step step = saved.steps.get(i);
                if (step != null && "running".equals(step.state)) {
                    AgentModels.Step copy = step.copy();
                    copy.state = "skipped";
                    if (detail != null && !detail.isEmpty()
                        && ("等待工具返回…".equals(copy.detail) || copy.detail.trim().isEmpty())) {
                        copy.detail = detail;
                    }
                    saved.steps.set(i, copy);
                    changed = true;
                }
            }
            if (changed) {
                saved.updatedAt = System.currentTimeMillis() / 1000L;
                store.saveFromSidebar(saved);
            }
        }
        if (changed && !inInitialTask()) engine.notifySidebarHistoryChanged(entryId);
    }

    private void markLiveState(String bvid, String state, String note) {
        String entryId = taskChatId(bvid);
        boolean changed = false;
        synchronized (store) {
            AgentModels.Chat saved = store.get(entryId);
            if (saved == null) return;
            String nextState = state == null ? "idle" : state;
            String nextNote = note == null ? "" : note;
            if (!nextState.equals(saved.state) || !nextNote.equals(saved.note)) {
                saved.state = nextState;
                saved.note = nextNote;
                saved.updatedAt = System.currentTimeMillis() / 1000L;
                changed = true;
                store.saveFromSidebar(saved);
            }
        }
        if (changed && !inInitialTask()) engine.notifySidebarHistoryChanged(entryId);
    }

    /**
     * Settle a sidebar conversation back to idle when a loop ended without a
     * final overview refresh. An idle note produced by applySidebarOverview
     * (such as the Q&A turn count) is kept.
     */
    private void ensureIdle(String bvid, String fallbackNote) {
        String entryId = taskChatId(bvid);
        boolean changed = false;
        synchronized (store) {
            AgentModels.Chat saved = store.get(entryId);
            if (saved == null) return;
            if ("idle".equals(saved.state) && saved.note != null && !saved.note.trim().isEmpty()) return;
            saved.state = "idle";
            saved.note = fallbackNote == null ? "AI 陪看 · 速览" : fallbackNote;
            saved.updatedAt = System.currentTimeMillis() / 1000L;
            changed = true;
            store.saveFromSidebar(saved);
        }
        if (changed && !inInitialTask()) engine.notifySidebarHistoryChanged(entryId);
    }

    private static JSONObject placeholderBundle(String bvid, String model, long revision) {
        JSONObject bundle = new JSONObject();
        try {
            bundle.put("bvid", bvid == null ? "" : bvid);
            bundle.put("title", "");
            bundle.put("up_name", "");
            bundle.put("cover", "");
            bundle.put("duration_s", 0L);
            bundle.put("tname", "");
            bundle.put("generated_at", System.currentTimeMillis() / 1000L);
            bundle.put("model", model == null ? "" : model);
            bundle.put("revision", Math.max(1L, revision));
            bundle.put("phase", "draft");
            bundle.put("overview", new JSONArray());
            bundle.put("clips", new JSONArray());
            bundle.put("clips_mode", SIDEBAR_CLIPS_MODE_CHAPTERS);
            bundle.put("insights", normalizeInsights(null));
            bundle.put("summary", "");
            bundle.put("highlights", new JSONArray());
            bundle.put("tags", new JSONArray());
            bundle.put("recommendations", new JSONArray());
            JSONObject evidence = new JSONObject();
            evidence.put("subtitle_cues", 0);
            evidence.put("danmaku_peaks", 0);
            bundle.put("evidence", evidence);
        } catch (Throwable ignored) {
        }
        return bundle;
    }

    /**
     * Update the placeholder bundle with video metadata and open-video material
     * counts once the background read finishes. Visible content fields stay
     * empty: only mutation tools may fill overview/clips/insights.
     */
    private JSONObject updateGenerationMeta(String bvid, long generation, OpenedVideo opened, JSONArray peakItems) {
        if (!generationCurrent(bvid, generation)) return null;
        JSONObject snapshot;
        synchronized (lock) {
            if (!generationCurrent(bvid, generation)) return null;
            JSONObject bundle = taskBundle(bvid);
            if (bundle == null) return null;
            try {
                bundle.put("title", opened.title == null ? "" : opened.title);
                bundle.put("up_name", opened.upName == null ? "" : opened.upName);
                bundle.put("cover", opened.cover == null ? "" : opened.cover);
                bundle.put("duration_s", opened.durationS);
                bundle.put("tname", opened.tname == null ? "" : opened.tname);
                JSONArray tags;
                try {
                    tags = new JSONArray(cleanTags(null, opened.tname));
                } catch (Throwable ignored) {
                    tags = new JSONArray();
                }
                bundle.put("tags", tags);
                JSONObject evidence = new JSONObject();
                evidence.put("subtitle_cues", opened.cues.size());
                evidence.put("danmaku_peaks", peakItems == null ? 0 : peakItems.length());
                bundle.put("evidence", evidence);
                bundle.put("generated_at", System.currentTimeMillis() / 1000L);
                bundle.put("revision", bundle.optLong("revision", 1L) + 1L);
            } catch (Throwable ignored) {
            }
            snapshot = cloneJson(bundle);
        }
        publishMergedAndPersist(bvid);
        String entryId = taskChatId(bvid);
        String nextTitle = chatTitle(opened.title);
        if (inInitialTask()) nextTitle = nextTitle + " · 初稿";
        synchronized (store) {
            AgentModels.Chat saved = store.get(entryId);
            if (saved != null) {
                saved.title = nextTitle;
                saved.openedBvid = opened.bvid == null || opened.bvid.trim().isEmpty() ? bvid : opened.bvid;
                saved.openedTitle = opened.title == null ? "" : opened.title;
                saved.systemPrompt = "";
                saved.updatedAt = System.currentTimeMillis() / 1000L;
                store.saveFromSidebar(saved);
            }
        }
        if (!inInitialTask()) engine.notifySidebarHistoryChanged(entryId);
        return snapshot;
    }

    private JSONObject failBundle(String bvid, long generation, String warning) {
        if (!generationCurrent(bvid, generation)) return null;
        JSONObject snapshot;
        synchronized (lock) {
            if (!generationCurrent(bvid, generation)) return null;
            JSONObject bundle = taskBundle(bvid);
            if (bundle == null) return null;
            if ("ready".equals(stringValue(bundle, "phase").trim())) return null;
            try {
                bundle.put("phase", "ready");
                bundle.put("agent_warning", warning == null ? "" : warning);
                bundle.put("revision", bundle.optLong("revision", 1L) + 1L);
            } catch (Throwable ignored) {
            }
            snapshot = cloneJson(bundle);
        }
        JSONObject merged = publishMergedAndPersist(bvid);
        return merged != null ? merged : snapshot;
    }

    /**
     * Fail one generation without hanging running rows: bundle becomes ready
     * with an agent_warning, running steps turn failed, a system-check warning
     * row is inserted and the conversation settles to idle.
     */
    private void failGeneration(String bvid, long generation, String warning, String runTag) {
        JSONObject updated = failBundle(bvid, generation, warning);
        if (updated == null) return;
        String entryId = taskChatId(bvid);
        String warningText = warning == null ? "" : warning;
        String stepId = "side-enrich-warning-" + (runTag == null || runTag.isEmpty() ? "error" : runTag);
        boolean initialTask = inInitialTask();
        synchronized (store) {
            AgentModels.Step step = new AgentModels.Step();
            step.id = stepId;
            step.at = System.currentTimeMillis();
            step.kind = "thinking";
            step.title = "未完成";
            step.meta = "系统检查";
            step.state = "failed";
            step.detail = warningText;
            step.thinking = warningText;
            step.tool = "system";
            AgentModels.Chat saved = store.get(entryId);
            if (saved != null) {
                for (int i = 0; i < saved.steps.size(); i += 1) {
                    AgentModels.Step row = saved.steps.get(i);
                    if (row != null && "running".equals(row.state)) {
                        AgentModels.Step copy = row.copy();
                        copy.state = "failed";
                        saved.steps.set(i, copy);
                    }
                }
                insertGeneratedStepLocked(saved.steps, step);
                if (!initialTask) saved.sidebarBundle = cloneJson(updated);
                saved.systemPrompt = "";
                saved.state = "idle";
                saved.note = "AI 陪看 · 未完成";
                saved.updatedAt = System.currentTimeMillis() / 1000L;
                store.saveFromSidebar(saved);
            }
            if (initialTask) {
                // Mirror the initial draft's failure into the video's main chat:
                // settle its mirrored running rows and show the same system warning.
                AgentModels.Chat main = store.get(chatIdFor(bvid));
                if (main != null) {
                    boolean changed = false;
                    for (int i = 0; i < main.steps.size(); i += 1) {
                        AgentModels.Step row = main.steps.get(i);
                        String sid = row == null || row.id == null ? "" : row.id;
                        if (row != null && "running".equals(row.state) && sid.startsWith("side-draft-")) {
                            AgentModels.Step copy = row.copy();
                            copy.state = "failed";
                            main.steps.set(i, copy);
                            changed = true;
                        }
                    }
                    if (insertGeneratedStepLocked(main.steps, step.copy())) changed = true;
                    if (changed) {
                        main.updatedAt = System.currentTimeMillis() / 1000L;
                        store.saveFromSidebar(main);
                    }
                }
            }
        }
        engine.notifySidebarHistoryChanged(initialTask ? chatIdFor(bvid) : entryId);
        notifyProcessChanged(bvid);
    }

    private static void insertAssistantMessageBeforeFollowups(JSONArray messages, String content) {
        if (messages == null) return;
        try {
            JSONObject assistant = new JSONObject().put("role", "assistant").put("content", content == null ? "" : content);
            int insertAt = messages.length();
            for (int i = 0; i < messages.length(); i += 1) {
                JSONObject message = messages.optJSONObject(i);
                if (message != null && "user".equals(message.optString("role", ""))) {
                    insertAt = i;
                    break;
                }
            }
            JSONArray rebuilt = new JSONArray();
            for (int i = 0; i < insertAt; i += 1) rebuilt.put(messages.opt(i));
            rebuilt.put(assistant);
            for (int i = insertAt; i < messages.length(); i += 1) rebuilt.put(messages.opt(i));
            while (messages.length() > 0) messages.remove(messages.length() - 1);
            for (int i = 0; i < rebuilt.length(); i += 1) messages.put(rebuilt.opt(i));
        } catch (Throwable ignored) {
        }
    }

    /**
     * Create (or reset) the `sidebar-<bvid>` conversation and its empty
     * placeholder bundle synchronously so the Agent page can focus the new
     * conversation before any network or model request starts. Old follow-up
     * rows/messages are preserved after the regenerated two-stage transcript.
     */
    private JSONObject beginConversation(String bvid, ProviderStore.Config config, long previousRevision) {
        String entryId = chatIdFor(bvid);
        String draftChatId = initialChatIdFor(bvid);
        String model = modelLabel(config);
        long nowMs = System.currentTimeMillis();
        JSONObject bundle;
        JSONObject draftBundle;
        synchronized (store) {
            AgentModels.Chat previous = store.get(entryId);
            long previousBundleRevision = 0L;
            if (previous != null && previous.sidebarBundle != null) {
                previousBundleRevision = previous.sidebarBundle.optLong("revision", 0L);
            }
            long revision = Math.max(previousRevision, previousBundleRevision) + 1L;
            bundle = placeholderBundle(bvid, model, revision);
            draftBundle = placeholderBundle(bvid, model, revision + 1L);
            List<AgentModels.Step> restSteps = new ArrayList<>();
            if (previous != null && previous.steps != null) {
                for (AgentModels.Step step : previous.steps) {
                    if (step == null) continue;
                    String sid = step.id == null ? "" : step.id;
                    if (!isSidebarGeneratedStep(sid)) restSteps.add(step.copy());
                }
            }
            JSONArray restMessages = new JSONArray();
            if (previous != null && previous.messages != null) {
                boolean seenUser = false;
                for (int i = 0; i < previous.messages.length(); i += 1) {
                    Object raw = previous.messages.opt(i);
                    if (!(raw instanceof JSONObject)) continue;
                    JSONObject message = (JSONObject) raw;
                    String role = message.optString("role", "");
                    if (!seenUser && !"user".equals(role)) continue;
                    seenUser = true;
                    if ("system".equals(role)) continue;
                    try {
                        restMessages.put(new JSONObject(message.toString()));
                    } catch (Throwable ignored) {
                    }
                }
            }
            AgentModels.Chat saved = previous != null ? previous : newSidebarChat(bvid, "", model, nowMs);
            saved.id = entryId;
            if (saved.title == null || saved.title.trim().isEmpty()) saved.title = chatTitle("");
            OpenedVideo cachedOpened = openedGet(bvid);
            if (cachedOpened != null && cachedOpened.title != null && !cachedOpened.title.trim().isEmpty()
                && (saved.openedTitle == null || saved.openedTitle.trim().isEmpty())) {
                saved.title = chatTitle(cachedOpened.title);
                saved.openedTitle = cachedOpened.title;
            }
            if (saved.openedBvid == null || saved.openedBvid.trim().isEmpty()) saved.openedBvid = bvid;
            if (saved.openedTitle == null) saved.openedTitle = "";
            if (previous == null && model != null && !model.isEmpty()) saved.model = model;
            saved.systemPrompt = "";
            List<AgentModels.Step> newSteps = new ArrayList<>();
            newSteps.add(promptStepQuickPreparing(nowMs));
            newSteps.addAll(restSteps);
            saved.steps = newSteps;
            saved.messages = restMessages;
            saved.state = "running";
            saved.note = "AI 陪看 · 正在准备当前视频…";
            saved.updatedAt = nowMs / 1000L;
            saved.sidebarBundle = cloneJson(bundle);
            store.saveFromSidebar(saved);

            AgentModels.Chat draft = store.get(draftChatId);
            if (draft == null) draft = newSidebarChat(bvid, "", model, nowMs);
            draft.id = draftChatId;
            draft.title = chatTitle(saved.openedTitle == null ? "" : saved.openedTitle) + " · 初稿";
            draft.openedBvid = saved.openedBvid;
            draft.openedTitle = saved.openedTitle;
            if (model != null && !model.isEmpty()) draft.model = model;
            draft.systemPrompt = "";
            List<AgentModels.Step> draftSteps = new ArrayList<>();
            draftSteps.add(promptStepQuickPreparing(nowMs));
            draft.steps = draftSteps;
            draft.messages = new JSONArray();
            draft.state = "running";
            draft.note = "AI 陪看 · 正在生成初稿…";
            draft.updatedAt = nowMs / 1000L;
            draft.sidebarBundle = cloneJson(draftBundle);
            store.saveFromSidebar(draft);
        }
        synchronized (lock) {
            initialBundles.put(bvid, draftBundle);
        }
        return bundle;
    }

    private void focusSidebarConversation(String bvid) {
        if (engine == null) return;
        String entryId = chatIdFor(bvid);
        engine.focusSidebarChat(entryId);
        engine.notifySidebarHistoryChanged(entryId);
    }

    private void startGenerationTask(final String bvid, final long generation, final ProviderStore.Config config) {
        try {
            analysisWorkers.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        generationLoop(bvid, generation, config);
                    } catch (Throwable error) {
                        if (generationCurrent(bvid, generation)) {
                            failGeneration(bvid, generation,
                                "AI 陪看生成失败：" + AgentEngine.messageOf(error) + "；请点「重新分析」重试。", "error");
                        }
                    } finally {
                        releaseEnrichment(bvid, generation);
                    }
                }
            });
        } catch (Throwable error) {
            failGeneration(bvid, generation,
                "AI 陪看生成失败：" + AgentEngine.messageOf(error) + "；请点「重新分析」重试。", "start");
            releaseEnrichment(bvid, generation);
        }
    }

    /**
     * Background two-stage Agent conversation for one video. Every row and
     * every sidebar content change is produced inside this conversation:
     * 1) the draft stage writes overview + rough full-video clips through
     *    `overview_add` / `clips_set` tools,
     * 2) after the `Agent 初稿` assistant row, the finalize stage uses the full
     *    tool set and rewrites the complete sidebar through tools.
     */
    private void generationLoop(String bvid, long generation, ProviderStore.Config config) {
        if (!generationCurrent(bvid, generation)) return;
        String entryId = chatIdFor(bvid);
        OpenedVideo opened;
        try {
            opened = openedOrOpen(bvid);
        } catch (Throwable error) {
            failGeneration(bvid, generation,
                "读取视频信息失败：" + AgentEngine.messageOf(error) + "；请点「重新分析」重试。", "open");
            return;
        }
        if (!generationCurrent(bvid, generation)) return;
        PeaksResult peaks = peaksFor(opened);
        if (!generationCurrent(bvid, generation)) return;
        if (updateGenerationMeta(bvid, generation, opened, peaks.items) == null) return;
        String draftPrompt = quickPrompt(opened, peaks.text);
        long now = System.currentTimeMillis();
        AgentModels.Step quickPromptStep = promptStepQuick(draftPrompt, now);
        upsertProcessSteps(bvid, Collections.singletonList(quickPromptStep), null, true);
        JSONArray tools = agentToolDefinitions();
        JSONArray messages = new JSONArray();
        try {
            messages.put(new JSONObject().put("role", "user").put("content", draftPrompt));
        } catch (Throwable ignored) {
        }
        String draftTag = generation + "-" + now;
        AgentModels.ToolState[] draftState = new AgentModels.ToolState[]{sidebarAgentState(opened, "draft-" + draftTag)};
        TurnResult draftResult = runAgentTurns(config, opened, bvid, generation, messages, tools,
            "side-draft", draftTag, 0, SIDEBAR_AGENT_MAX_TURNS, SidebarStage.Draft, draftState);
        if (!generationCurrent(bvid, generation)) return;
        JSONObject bundle = bundleGetInternal(bvid);
        if (bundle == null) bundle = placeholderBundle(bvid, modelLabel(config), 1L);
        JSONArray overview = bundle.optJSONArray("overview");
        boolean hasOverview = overview != null && overview.length() > 0;
        if (!hasOverview || !draftResult.mutated) {
            String warning = !draftResult.stopped
                ? "初稿生成未正常完成（模型调用失败或达到轮次上限），当前没有写入速览；请点「重新分析」重试。"
                : "初稿没有通过工具写入速览与分段，当前结果不完整；请点「重新分析」重试。";
            failGeneration(bvid, generation, warning, "draft-" + draftTag);
            return;
        }
        // Assistant row "Agent 初稿" rendered from the bundle overview/clips.
        final String draftText = clip(overviewText(bundle), 12000);
        synchronized (store) {
            AgentModels.Chat saved = store.get(entryId);
            if (saved != null) {
                long draftMs = 0L;
                long draftTokens = 0L;
                for (AgentModels.Step step : saved.steps) {
                    if (step != null && "thinking".equals(step.kind) && step.id != null && step.id.startsWith("side-draft-")) {
                        draftMs += step.ms;
                        draftTokens += step.tokens;
                    }
                }
                AgentModels.Step draftStep = new AgentModels.Step();
                draftStep.id = "side-draft";
                draftStep.at = System.currentTimeMillis();
                draftStep.kind = "assistant";
                draftStep.title = "Agent 初稿";
                draftStep.state = "ok";
                draftStep.detail = clip(collapseWs(draftText), 180);
                draftStep.thinking = draftText;
                draftStep.tool = "assistant";
                draftStep.ms = draftMs;
                draftStep.tokens = draftTokens;
                insertGeneratedStepLocked(saved.steps, draftStep);
                insertAssistantMessageBeforeFollowups(saved.messages, draftText);
                saved.systemPrompt = "";
                saved.updatedAt = System.currentTimeMillis() / 1000L;
                store.saveFromSidebar(saved);
            }
        }
        engine.notifySidebarHistoryChanged(entryId);
        JSONObject enriching = setPhase(bvid, generation, "enriching");
        if (enriching == null || !generationCurrent(bvid, generation)) return;
        markLiveState(bvid, "running", "AI 陪看 · 正在定稿…");
        if (peaks.text == null) peaks = peaksFor(opened);
        boolean completed = runFinalStage(opened, bvid, generation, config, enriching, peaks.text, null);
        if (!completed || !generationCurrent(bvid, generation)) return;
        drainPendingFollowups(opened, bvid, generation, config);
    }

    /** Start the advanced mainline and the separate initial conversation at the same time. */
    private void startParallelGenerationTasks(final String bvid, final long mainGeneration,
                                              final long initialGeneration, final ProviderStore.Config config) {
        final String key = bvid == null ? "" : bvid.trim();
        try {
            analysisWorkers.execute(new Runnable() {
                @Override
                public void run() {
                    TaskCtx ctx = new TaskCtx(key, chatIdFor(key), key, false);
                    try {
                        runAsTask(ctx, new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    runFinalGeneration(key, mainGeneration, config);
                                } catch (Throwable error) {
                                    if (generationCurrent(key, mainGeneration)) {
                                        failGeneration(key, mainGeneration,
                                            "AI 陪看生成失败：" + AgentEngine.messageOf(error) + "；请点「重新分析」重试。", "error");
                                    }
                                }
                            }
                        });
                    } finally {
                        releaseEnrichment(key, mainGeneration);
                    }
                }
            });
        } catch (Throwable error) {
            failGeneration(key, mainGeneration,
                "AI 陪看生成失败：" + AgentEngine.messageOf(error) + "；请点「重新分析」重试。", "start");
            releaseEnrichment(key, mainGeneration);
        }
        try {
            analysisWorkers.execute(new Runnable() {
                @Override
                public void run() {
                    TaskCtx ctx = new TaskCtx(key, initialChatIdFor(key), initialKey(key), true);
                    try {
                        runAsTask(ctx, new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    runInitialGeneration(key, initialGeneration, config);
                                } catch (Throwable error) {
                                    if (generationCurrent(key, initialGeneration)) {
                                        failGeneration(key, initialGeneration,
                                            "初稿生成失败：" + AgentEngine.messageOf(error) + "；进阶主线不受影响。", "draft-error");
                                    }
                                }
                            }
                        });
                    } finally {
                        finishInitialGeneration(key, initialGeneration);
                    }
                }
            });
        } catch (Throwable error) {
            failGeneration(key, initialGeneration,
                "初稿生成失败：" + AgentEngine.messageOf(error) + "；进阶主线不受影响。", "draft-start");
            finishInitialGeneration(key, initialGeneration);
        }
    }

    private void finishInitialGeneration(String bvid, long generation) {
        String key = initialKey(bvid);
        synchronized (lock) {
            Long current = generations.get(key);
            if (current != null && current == generation) generations.remove(key);
            cancelledGenerations.remove(generation);
            runCancelFlags.remove(generation);
            activeAskHandles.remove(generation);
        }
        refreshPausedPhaseIfNeeded(bvid);
        resumePausedIfVisible(bvid);
    }


    /** Advanced mainline: starts immediately from the shared root material, never waits for the draft. */
    private void runFinalGeneration(String bvid, long generation, ProviderStore.Config config) {
        if (!generationCurrent(bvid, generation)) return;
        OpenedVideo opened;
        try {
            opened = openedOrOpen(bvid);
        } catch (Throwable error) {
            failGeneration(bvid, generation,
                "读取视频信息失败：" + AgentEngine.messageOf(error) + "；请点「重新分析」重试。", "open");
            return;
        }
        if (!generationCurrent(bvid, generation)) return;
        PeaksResult peaks = peaksFor(opened);
        if (!generationCurrent(bvid, generation)) return;
        if (updateGenerationMeta(bvid, generation, opened, peaks.items) == null) return;
        setPhase(bvid, generation, "enriching");
        settleRunningRows(bvid, "上次运行已中断");
        markLiveState(bvid, "running", "AI 陪看 · 正在定稿…");
        JSONObject working = taskBundle(bvid);
        if (working == null) working = placeholderBundle(bvid, modelLabel(config), 1L);
        boolean completed = runFinalStage(opened, bvid, generation, config, working, peaks.text, null);
        if (!completed || !generationCurrent(bvid, generation)) return;
        dispatchPendingFollowupsConcurrent(opened, bvid, config);
    }

    /** Separate initial conversation: quick draft in its own chat and workspace. */
    private void runInitialGeneration(String bvid, long generation, ProviderStore.Config config) {
        runInitialGeneration(bvid, generation, config, null);
    }

    private void runInitialGeneration(String bvid, long generation, ProviderStore.Config config, PausedRun resume) {
        if (!generationCurrent(bvid, generation)) return;
        OpenedVideo opened;
        try {
            opened = openedOrOpen(bvid);
        } catch (Throwable error) {
            failGeneration(bvid, generation,
                "读取视频信息失败：" + AgentEngine.messageOf(error) + "；进阶主线不受影响。", "draft-open");
            return;
        }
        if (!generationCurrent(bvid, generation)) return;
        JSONArray tools = agentToolDefinitions();
        JSONArray messages = new JSONArray();
        String draftTag;
        AgentModels.ToolState[] draftState;
        if (resume == null) {
            PeaksResult peaks = peaksFor(opened);
            if (!generationCurrent(bvid, generation)) return;
            updateGenerationMeta(bvid, generation, opened, peaks.items);
            if (!generationCurrent(bvid, generation)) return;
            String draftPrompt = quickPrompt(opened, peaks.text);
            long now = System.currentTimeMillis();
            AgentModels.Step quickPromptStep = promptStepQuick(draftPrompt, now);
            upsertProcessSteps(bvid, Collections.singletonList(quickPromptStep), null, true);
            try {
                messages.put(new JSONObject().put("role", "user").put("content", draftPrompt));
            } catch (Throwable ignored) {
            }
            draftTag = generation + "-" + now;
            draftState = new AgentModels.ToolState[]{sidebarAgentState(opened, "draft-" + draftTag)};
        } else {
            draftTag = resume.runTag == null || resume.runTag.isEmpty()
                ? (generation + "-" + System.currentTimeMillis()) : resume.runTag;
            draftState = new AgentModels.ToolState[]{null};
            setPhase(bvid, generation, "draft");
            markLiveState(bvid, "running", "AI 陪看 · 正在生成初稿…");
        }
        TurnResult draftResult = runAgentTurns(config, opened, bvid, generation, messages, tools,
            "side-draft", draftTag, 0, SIDEBAR_AGENT_MAX_TURNS, SidebarStage.Draft, draftState, resume);
        if (!generationCurrent(bvid, generation)) return;
        if (draftResult.paused) {
            setPhase(bvid, generation, "paused");
            markLiveState(bvid, "idle", "AI 陪看 · 初稿已暂停，回到视频后继续");
            return;
        }
        JSONObject bundle = taskBundle(bvid);
        if (bundle == null) bundle = placeholderBundle(bvid, modelLabel(config), 1L);
        boolean hasOverview = hasOverviewContent(bundle);
        if (!hasOverview || !draftResult.mutated) {
            String warning = !draftResult.stopped
                ? "初稿生成未正常完成（模型调用失败或达到轮次上限），当前没有写入速览；进阶主线不受影响。"
                : "初稿没有通过工具写入速览与分段，当前结果不完整；进阶主线不受影响。";
            failGeneration(bvid, generation, warning, "draft-" + draftTag);
            return;
        }
        final String draftText = clip(overviewText(bundle), 12000);
        String entryId = taskChatId(bvid);
        synchronized (store) {
            AgentModels.Chat saved = store.get(entryId);
            if (saved != null) {
                long draftMs = 0L;
                long draftTokens = 0L;
                for (AgentModels.Step step : saved.steps) {
                    if (step != null && "thinking".equals(step.kind) && step.id != null && step.id.startsWith("side-draft-")) {
                        draftMs += step.ms;
                        draftTokens += step.tokens;
                    }
                }
                AgentModels.Step draftStep = new AgentModels.Step();
                draftStep.id = "side-draft";
                draftStep.at = System.currentTimeMillis();
                draftStep.kind = "assistant";
                draftStep.title = "Agent 初稿";
                draftStep.state = "ok";
                draftStep.detail = clip(collapseWs(draftText), 180);
                draftStep.thinking = draftText;
                draftStep.tool = "assistant";
                draftStep.ms = draftMs;
                draftStep.tokens = draftTokens;
                insertGeneratedStepLocked(saved.steps, draftStep);
                insertAssistantMessageBeforeFollowups(saved.messages, draftText);
                saved.systemPrompt = "";
                saved.state = "idle";
                saved.note = "AI 陪看 · 初稿完成";
                saved.updatedAt = System.currentTimeMillis() / 1000L;
                store.saveFromSidebar(saved);
                AgentModels.Chat mainChat = store.get(chatIdFor(bvid));
                if (mainChat != null) {
                    AgentModels.Step mirrored = draftStep.copy();
                    insertGeneratedStepLocked(mainChat.steps, mirrored);
                    mainChat.updatedAt = System.currentTimeMillis() / 1000L;
                    store.saveFromSidebar(mainChat);
                }
            }
        }
        engine.notifySidebarHistoryChanged(chatIdFor(bvid));
        notifyProcessChanged(bvid);
        setPhase(bvid, generation, "ready");
        JSONObject settled = taskBundle(bvid);
        injectFinishedContext(bvid, "overview", overviewText(settled != null ? settled : bundle));
        publishMergedAndPersist(bvid);
    }

    private void drainPendingFollowups(OpenedVideo opened, String bvid, long generation, ProviderStore.Config config) {
        String key = bvid == null ? "" : bvid.trim();
        synchronized (lock) {
            if (enriching.containsKey(key)) return;
        }
        dispatchPendingFollowupsConcurrent(opened, key, config);
    }

    /** Fan out every queued question against one immutable committed-context snapshot. */
    private void dispatchPendingFollowupsConcurrent(OpenedVideo opened, final String bvid, final ProviderStore.Config config) {
        final String key = bvid == null ? "" : bvid.trim();
        JSONObject merged = cachedBundle(key);
        // Q&A is the third LLM call and starts immediately; it never waits for
        // either of the two parallel analyses to finish.
        List<PendingSay> pending = takePendingSays(key);
        if (pending.isEmpty()) return;
        JSONObject snapshot = merged != null ? merged : new JSONObject();
        for (PendingSay ps : pending) {
            if (ps == null) continue;
            String text = ps.text == null ? "" : ps.text.trim();
            if (text.isEmpty() && ps.imagePath != null && !ps.imagePath.isEmpty()) text = "解释我圈出的画面";
            if (text.isEmpty()) continue;
            startAskTask(opened, key, config, ps, text, snapshot);
        }
    }

    private void startAskTask(final OpenedVideo opened, final String bvid, final ProviderStore.Config config,
                              final PendingSay ps, final String text, final JSONObject snapshot) {
        final String key = bvid == null ? "" : bvid.trim();
        final String askKey = key + "#ask-" + askSeq.getAndIncrement();
        final long generation = nextGenerationKey(askKey);
        synchronized (lock) {
            Integer count = activeAsks.get(key);
            activeAsks.put(key, count == null ? 1 : count + 1);
        }
        try {
            workers.execute(new Runnable() {
                @Override
                public void run() {
                    TaskCtx ctx = new TaskCtx(key, chatIdFor(key), askKey, false);
                    try {
                        runAsTask(ctx, new Runnable() {
                            @Override
                            public void run() {
                                runAskTask(opened, key, generation, config, ps, text, snapshot);
                            }
                        });
                    } finally {
                        finishAskTask(key, askKey, generation);
                    }
                }
            });
        } catch (Throwable error) {
            finishAskTask(key, askKey, generation);
        }
    }

    private void finishAskTask(String bvid, String askKey, long generation) {
        int remaining = 0;
        boolean analysisBusy;
        synchronized (lock) {
            Long current = generations.get(askKey);
            if (current != null && current == generation) generations.remove(askKey);
            cancelledGenerations.remove(generation);
            runCancelFlags.remove(generation);
            activeAskHandles.remove(generation);
            Integer count = activeAsks.get(bvid);
            remaining = count == null ? 0 : Math.max(0, count - 1);
            if (remaining <= 0) activeAsks.remove(bvid);
            else activeAsks.put(bvid, remaining);
            analysisBusy = enriching.containsKey(bvid) || generations.containsKey(initialKey(bvid));
        }
        if (remaining == 0 && !analysisBusy) ensureIdle(bvid, "AI 陪看 · 速览");
    }

    private void runAskTask(OpenedVideo opened, String bvid, long generation, ProviderStore.Config config,
                            PendingSay ps, String text, JSONObject snapshot) {
        if (!generationCurrent(bvid, generation)) return;
        JSONArray tools = agentToolDefinitions();
        byte[] imageBytes = null;
        if (ps.imagePath != null && !ps.imagePath.isEmpty()) {
            try {
                File imgFile = new File(ps.imagePath);
                if (imgFile.isFile()) {
                    byte[] bytes = readBytes(imgFile);
                    if (bytes != null && bytes.length > 0) imageBytes = bytes;
                }
            } catch (Throwable ignored) {
                imageBytes = null;
            }
        }
        String imageLabel = imageBytes == null ? ""
            : (ps.label == null || ps.label.trim().isEmpty() ? "圈选画面" : ps.label.trim());
        String followInput = followupInput(opened, snapshot, text, imageLabel);
        long now = System.currentTimeMillis();
        String followTag = generation + "-" + now;
        AgentModels.Step prompt = promptStepFollowup("side-follow-" + followTag + "-prompt", followInput, now);
        upsertProcessSteps(bvid, Collections.singletonList(prompt), null, false);
        JSONArray messages = new JSONArray();
        boolean withImage = false;
        try {
            if (imageBytes != null) {
                JSONArray parts = new JSONArray();
                parts.put(new JSONObject().put("type", "text").put("text", followInput));
                String dataUrl = "data:image/jpeg;base64," + Base64.encodeToString(imageBytes, Base64.NO_WRAP);
                parts.put(new JSONObject().put("type", "image_url").put("image_url",
                    new JSONObject().put("url", dataUrl).put("detail", "high")));
                messages.put(new JSONObject().put("role", "user").put("content", parts));
                withImage = true;
            }
            if (!withImage) messages.put(new JSONObject().put("role", "user").put("content", followInput));
        } catch (Throwable ignored) {
            try {
                if (messages.length() == 0) {
                    messages.put(new JSONObject().put("role", "user").put("content", followInput));
                }
            } catch (Throwable ignored2) {
            }
        }
        AgentModels.ToolState[] stateHolder = new AgentModels.ToolState[]{sidebarAgentState(opened, "follow-" + followTag)};
        TurnResult result;
        try {
            result = runAgentTurns(config, opened, bvid, generation, messages, tools,
                "side-follow", followTag, 0, SIDEBAR_FOLLOWUP_MAX_TURNS, SidebarStage.Followup, stateHolder);
        } catch (Throwable error) {
            result = new TurnResult();
            result.stopped = false;
            result.lastContent = "";
        }
        if (!generationCurrent(bvid, generation)) return;
        String trimmed = result.lastContent == null ? "" : result.lastContent.trim();
        String replyText;
        if (result.stopped && !trimmed.isEmpty() && !"完成".equals(trimmed)) replyText = trimmed;
        else if (result.stopped && result.mutated) replyText = "已按你的补充更新速览。";
        else if (result.stopped) replyText = "收到。";
        else replyText = "这次没有完成，请再试一次。";
        AgentModels.Step reply = new AgentModels.Step();
        reply.id = "side-reply-" + followTag + "-" + System.currentTimeMillis();
        reply.at = System.currentTimeMillis();
        reply.kind = "assistant";
        reply.title = "Agent";
        reply.state = result.stopped ? "ok" : "failed";
        reply.detail = clip(collapseWs(replyText), 180);
        reply.thinking = clip(replyText, 12000);
        reply.tool = "assistant";
        appendConversationMessage(bvid, reply, "assistant");
        if (result.stopped) {
            appendCommittedContext(bvid, text, replyText);
        }
        if (result.stopped && result.mutated) {
            publishMergedAndPersist(bvid);
        }
    }

    private void appendCommittedContext(String bvid, String question, String answer) {
        String key = bvid == null ? "" : bvid.trim();
        synchronized (lock) {
            JSONObject bundle = bundles.get(key);
            if (bundle == null) return;
            try {
                JSONArray context = bundle.optJSONArray("context");
                if (context == null) {
                    context = new JSONArray();
                    bundle.put("context", context);
                }
                context.put(new JSONObject().put("role", "user").put("content", question == null ? "" : question));
                context.put(new JSONObject().put("role", "assistant").put("content", answer == null ? "" : answer));
                bundle.put("revision", bundle.optLong("revision", 1L) + 1L);
            } catch (Throwable ignored) {
            }
        }
        publishMergedAndPersist(key);
    }

    /**
     * Insert a finished analysis result (速览 overview / 分析 insights+timeline)
     * directly into the committed ask context. When Q&A is asked before the
     * analyses finish, the quick answer is already sent; once either analysis
     * finishes its result is appended here so every later question carries the
     * correct full context. Replaces the previous entry of the same source.
     */
    private void injectFinishedContext(String bvid, String source, String content) {
        String key = bvid == null ? "" : bvid.trim();
        String text = content == null ? "" : content.trim();
        if (key.isEmpty() || source == null || source.isEmpty() || text.isEmpty()) return;
        String hash = Integer.toHexString(text.hashCode()) + ":" + text.length();
        boolean changed = false;
        synchronized (lock) {
            JSONObject bundle = bundles.get(key);
            if (bundle == null) return;
            try {
                JSONObject injected = bundle.optJSONObject("context_injected");
                if (injected == null) {
                    injected = new JSONObject();
                    bundle.put("context_injected", injected);
                }
                if (hash.equals(injected.optString(source + "_hash", ""))) return;
                JSONArray context = bundle.optJSONArray("context");
                if (context == null) {
                    context = new JSONArray();
                    bundle.put("context", context);
                }
                boolean replaced = false;
                for (int i = 0; i < context.length(); i += 1) {
                    JSONObject item = context.optJSONObject(i);
                    if (item != null && source.equals(item.optString("kind", ""))) {
                        item.put("role", "system");
                        item.put("content", text);
                        replaced = true;
                        break;
                    }
                }
                if (!replaced) {
                    context.put(new JSONObject().put("role", "system").put("kind", source).put("content", text));
                }
                injected.put(source + "_hash", hash);
                bundle.put("revision", bundle.optLong("revision", 1L) + 1L);
                changed = true;
            } catch (Throwable ignored) {
            }
        }
        if (changed) publishMergedAndPersist(key);
    }

    /** Readable analysis context: insights plus timeline clips, inserted after 分析 finishes. */
    private static String analysisContextText(JSONObject bundle) {
        if (bundle == null) return "";
        StringBuilder sb = new StringBuilder();
        JSONObject insights = bundle.optJSONObject("insights");
        JSONArray sections = insights == null ? null : insights.optJSONArray("sections");
        if (sections != null && sections.length() > 0) {
            String label = stringValue(insights, "label").trim();
            if (label.isEmpty()) label = "信息点";
            String title = stringValue(insights, "title").trim();
            StringBuilder part = new StringBuilder();
            part.append("【分析】").append(label);
            if (!title.isEmpty()) part.append(" · ").append(title);
            part.append("\n");
            boolean any = false;
            for (int s = 0; s < sections.length(); s += 1) {
                JSONObject sec = sections.optJSONObject(s);
                if (sec == null) continue;
                JSONArray items = sec.optJSONArray("items");
                if (items == null || items.length() == 0) continue;
                String secTitle = stringValue(sec, "title").trim();
                if (!secTitle.isEmpty()) part.append("## ").append(secTitle).append("\n");
                for (int i = 0; i < items.length(); i += 1) {
                    JSONObject item = items.optJSONObject(i);
                    if (item == null) continue;
                    String itemTitle = stringValue(item, "title").trim();
                    String itemText = stringValue(item, "text").trim();
                    if (itemTitle.isEmpty() && itemText.isEmpty()) continue;
                    part.append("- ").append(itemTitle);
                    if (!itemTitle.isEmpty() && !itemText.isEmpty()) part.append("：");
                    part.append(itemText).append("\n");
                    any = true;
                }
            }
            if (any) sb.append(part);
        }
        JSONArray clips = bundle.optJSONArray("clips");
        if (clips != null && clips.length() > 0) {
            if (sb.length() > 0) sb.append("\n");
            sb.append("【时间轴】\n");
            for (int i = 0; i < clips.length(); i += 1) {
                JSONObject c = clips.optJSONObject(i);
                if (c == null) continue;
                double start = c.optDouble("start_s", 0.0);
                double end = c.optDouble("end_s", start);
                String clipTitle = stringValue(c, "title").trim();
                String reason = stringValue(c, "reason").trim();
                sb.append("- ").append(mmss(Math.max(0L, Math.round(start))))
                    .append("–").append(mmss(Math.max(0L, Math.round(end)))).append(" ")
                    .append(clipTitle);
                if (!reason.isEmpty()) sb.append("：").append(reason);
                sb.append("\n");
            }
        }
        return sb.toString().trim();
    }

    private void ensureSidebarChat(String id, ProviderStore.Config config) {
        String entryId = chatIdFor(id);
        boolean created = false;
        synchronized (store) {
            if (store.get(entryId) == null) {
                AgentModels.Chat fresh = newSidebarChat(id, "", modelLabel(config), System.currentTimeMillis());
                fresh.openedBvid = id;
                fresh.openedTitle = "";
                fresh.note = "AI 陪看 · 正在准备当前视频";
                store.saveFromSidebar(fresh);
                created = true;
            }
        }
        if (created && engine != null) engine.notifySidebarHistoryChanged(entryId);
    }

    private void startPendingFollowupsAsync(final String bvid, final ProviderStore.Config config) {
        final String key = bvid == null ? "" : bvid.trim();
        try {
            workers.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (cachedBundle(key) == null) {
                            try {
                                analyze(key, false);
                            } catch (Throwable ignored) {
                            }
                        }
                        OpenedVideo opened = openedOrOpen(key);
                        dispatchPendingFollowupsConcurrent(opened, key, config);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private void drainPendingFollowupsLegacy(OpenedVideo opened, String bvid, long generation, ProviderStore.Config config) {
        while (true) {
            if (!generationCurrent(bvid, generation)) return;
            List<PendingSay> pending = takePendingSays(bvid);
            if (pending.isEmpty()) break;
            for (PendingSay ps : pending) {
                if (!generationCurrent(bvid, generation)) return;
                String text = ps.text == null ? "" : ps.text.trim();
                if (text.isEmpty() && ps.imagePath != null && !ps.imagePath.isEmpty()) text = "解释我圈出的画面";
                if (text.isEmpty()) continue;
                JSONObject bundle = setPhase(bvid, generation, "enriching");
                if (bundle == null) return;
                if (!generationCurrent(bvid, generation)) return;
                markLiveState(bvid, "running", "AI 陪看 · 正在处理补充…");
                JSONArray tools = agentToolDefinitions();
                byte[] imageBytes = null;
                if (ps.imagePath != null && !ps.imagePath.isEmpty()) {
                    try {
                        File imgFile = new File(ps.imagePath);
                        if (imgFile.isFile()) {
                            byte[] bytes = readBytes(imgFile);
                            if (bytes != null && bytes.length > 0) imageBytes = bytes;
                        }
                    } catch (Throwable ignored) {
                        imageBytes = null;
                    }
                }
                String imageLabel = imageBytes == null ? ""
                    : (ps.label == null || ps.label.trim().isEmpty() ? "圈选画面" : ps.label.trim());
                String followInput = followupInput(opened, bundle, text, imageLabel);
                long now = System.currentTimeMillis();
                String followTag = generation + "-" + now;
                AgentModels.Step prompt = promptStepFollowup("side-follow-" + followTag + "-prompt", followInput, now);
                upsertProcessSteps(bvid, Collections.singletonList(prompt), null, false);
                JSONArray messages = new JSONArray();
                boolean withImage = false;
                try {
                    if (imageBytes != null) {
                        JSONArray parts = new JSONArray();
                        parts.put(new JSONObject().put("type", "text").put("text", followInput));
                        String dataUrl = "data:image/jpeg;base64,"
                            + Base64.encodeToString(imageBytes, Base64.NO_WRAP);
                        parts.put(new JSONObject().put("type", "image_url").put("image_url",
                            new JSONObject().put("url", dataUrl).put("detail", "high")));
                        messages.put(new JSONObject().put("role", "user").put("content", parts));
                        withImage = true;
                    }
                    if (!withImage) {
                        messages.put(new JSONObject().put("role", "user").put("content", followInput));
                    }
                } catch (Throwable ignored) {
                    try {
                        if (messages.length() == 0) {
                            messages.put(new JSONObject().put("role", "user").put("content", followInput));
                        }
                    } catch (Throwable ignored2) {
                    }
                }
                AgentModels.ToolState[] stateHolder = new AgentModels.ToolState[]{sidebarAgentState(opened, "follow-" + followTag)};
                TurnResult result = runAgentTurns(config, opened, bvid, generation, messages, tools,
                    "side-follow", followTag, 0, SIDEBAR_FOLLOWUP_MAX_TURNS, SidebarStage.Followup, stateHolder);
                if (!generationCurrent(bvid, generation)) return;
                String trimmed = result.lastContent == null ? "" : result.lastContent.trim();
                String replyText;
                if (!trimmed.isEmpty() && !"完成".equals(trimmed)) replyText = trimmed;
                else if (result.mutated) replyText = "已按你的补充更新速览。";
                else replyText = "收到。";
                AgentModels.Step reply = new AgentModels.Step();
                reply.id = "side-reply-" + followTag + "-" + System.currentTimeMillis();
                reply.at = System.currentTimeMillis();
                reply.kind = "assistant";
                reply.title = "Agent";
                reply.state = "ok";
                reply.detail = clip(collapseWs(replyText), 180);
                reply.thinking = clip(replyText, 12000);
                reply.tool = "assistant";
                appendConversationMessage(bvid, reply, "assistant");
                if (!result.stopped) {
                    setAgentWarning(bvid, generation, "对话补充未正常完成（达到轮次上限或模型调用失败），结果可能未完全更新。");
                } else if (result.mutated) {
                    setAgentWarning(bvid, generation, null);
                }
                JSONObject updated = setPhase(bvid, generation, "ready");
                if (updated != null) {
                    persistBundle(bvid, updated);
                    recordOverview(updated, modelLabel(config), null, null, 0L);
                }
                ensureIdle(bvid, "AI 陪看 · 速览");
            }
        }
    }

    private void startFollowupTask(String bvid, long generation, ProviderStore.Config config) {
        try {
            workers.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        OpenedVideo opened;
                        try {
                            opened = openedOrOpen(bvid);
                        } catch (Throwable error) {
                            return;
                        }
                        drainPendingFollowups(opened, bvid, generation, config);
                    } finally {
                        releaseEnrichment(bvid, generation);
                    }
                }
            });
        } catch (Throwable error) {
            releaseEnrichment(bvid, generation);
        }
    }

    private void schedulePendingWatch(final String bvid, final ProviderStore.Config config) {
        try {
            workers.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        for (int i = 0; i < 2400; i += 1) {
                            Thread.sleep(250L);
                            synchronized (lock) {
                                if (enriching.containsKey(bvid)) continue;
                            }
                            if (!hasPendingSays(bvid)) return;
                            OpenedVideo opened = openedOrOpen(bvid);
                            dispatchPendingFollowupsConcurrent(opened, bvid, config);
                            return;
                        }
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------ public API

    void prewarm(String bvid) {
        if (bvid == null || bvid.trim().isEmpty()) return;
        if (!ProviderStore.hasUsableConfig(context)) return;
        final String id = bvid.trim();
        try {
            workers.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        analyze(id, false);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    /**
     * Cached-bundle fast path shared by analyze(): a ready bundle only focuses
     * the existing conversation (no model call); an active loop returns cached;
     * an unfinished enriching stage with overview resumes the finalize stage;
     * a stale draft returns null so the caller restarts it as a fresh generation.
     */
    private JSONObject tryResumeOrFocusCached(String id, ProviderStore.Config config) {
        boolean resumedPaused = resumePausedTasks(id, config);
        JSONObject cached = cachedBundle(id);
        if (cached == null) {
            if (resumedPaused) {
                focusSidebarConversation(id);
                JSONObject minimal = new JSONObject();
                try {
                    minimal.put("bvid", id);
                    minimal.put("phase", "enriching");
                    minimal.put("revision", 1L);
                } catch (Throwable ignored) {
                }
                return minimal;
            }
            return null;
        }
        String phase = stringValue(cached, "phase").trim();
        if (phase.isEmpty()) phase = "ready";
        if ("ready".equals(phase)) {
            String model = stringValue(cached, "model");
            if (model.isEmpty()) model = modelLabel(config);
            recordOverview(cached, model, null, null, 0L);
            focusSidebarConversation(id);
            return cached;
        }
        if (isLoopActive(id)) {
            focusSidebarConversation(id);
            return cached;
        }
        if ("paused".equals(phase)) {
            // Resume checkpoints were already attempted above. If the video is
            // closed, or a checkpoint is still waiting for the previous worker to
            // exit, keep the paused bundle instead of restarting a fresh analysis.
            if (resumedPaused || isVideoHidden(id) || hasPausedRun(id) || hasPausedRun(initialKey(id))) {
                focusSidebarConversation(id);
                return cached;
            }
        }
        if ("enriching".equals(phase) && !overviewText(cached).trim().isEmpty()) {
            Long generation = claimResumedEnrichment(id);
            if (generation != null) startEnrichTask(id, generation, config);
            focusSidebarConversation(id);
            return cached;
        }
        return null;
    }

    /**
     * Start (or resume/focus) the conversation behind the AI sidebar when a
     * video is opened. A fresh video returns immediately after creating the
     * `sidebar-<bvid>` conversation, focusing it in the Agent page and spawning
     * the background generation loop; the sidebar only ever shows what Agent
     * tool calls have written into the frontend bundle.
     */
    JSONObject analyze(String bvid, boolean force) throws Exception {
        final String id = bvid == null ? "" : bvid.trim();
        if (id.isEmpty()) throw new Exception("缺少视频 bvid");
        ProviderStore.Config config = requireConfig();
        if (!force) {
            JSONObject resumed = tryResumeOrFocusCached(id, config);
            if (resumed != null) return resumed;
        }
        boolean acquired = false;
        while (true) {
            synchronized (analyzeLock) {
                if (!force && !analyzeInflight.contains(id)) {
                    JSONObject resumed = tryResumeOrFocusCached(id, config);
                    if (resumed != null) return resumed;
                }
                if (!analyzeInflight.contains(id)) {
                    analyzeInflight.add(id);
                    acquired = true;
                    break;
                }
            }
            Thread.sleep(150L);
        }
        try {
            // Re-check under the start lock: another caller may have created or
            // resumed the conversation while this call waited.
            if (!force) {
                JSONObject resumed = tryResumeOrFocusCached(id, config);
                if (resumed != null) return resumed;
            }
            JSONObject livePrev = bundleGetInternal(id);
            long previousRevision = livePrev == null ? 0L : livePrev.optLong("revision", 0L);
            if (force) forgetBundle(id);
            long generation = nextGeneration(id);
            long initialGeneration = nextGenerationKey(initialKey(id));
            claimEnrichment(id, generation);
            JSONObject bundle;
            try {
                bundle = beginConversation(id, config, previousRevision);
            } catch (Throwable error) {
                releaseEnrichment(id, generation);
                cancelGenerationById(initialGeneration);
                if (error instanceof Exception) throw (Exception) error;
                throw new Exception(AgentEngine.messageOf(error));
            }
            synchronized (lock) {
                if (bundles.size() >= 64) bundles.clear();
                bundles.put(id, cloneJson(bundle));
                mergedSnapshots.remove(id);
            }
            JSONObject merged = publishMergedAndPersist(id);
            focusSidebarConversation(id);
            startParallelGenerationTasks(id, generation, initialGeneration, config);
            return cloneJson(merged != null ? merged : bundle);
        } finally {
            if (acquired) {
                synchronized (analyzeLock) {
                    analyzeInflight.remove(id);
                }
            }
        }
    }

    JSONObject ask(String bvid, String questionRaw, String scopeRaw, double positionS) throws Exception {
        String question = questionRaw == null ? "" : questionRaw.trim();
        if (question.isEmpty()) throw new Exception("请输入问题");
        ProviderStore.Config config = requireConfig();
        String id = bvid == null ? "" : bvid.trim();
        OpenedVideo opened = openedOrOpen(id);
        String scopeTrim = scopeRaw == null ? "" : scopeRaw.trim();
        String scope = "video".equals(scopeTrim) || "full".equals(scopeTrim) ? "video"
            : (("taste".equals(scopeTrim) || "preference".equals(scopeTrim)) ? "taste" : "segment");
        double position = Double.isFinite(positionS) ? Math.max(0.0, Math.min(positionS, opened.durationS)) : 0.0;
        JSONObject bundle = cachedBundle(opened.bvid);
        if (bundle != null) recordOverview(bundle, modelLabel(config), null, null, 0L);
        JSONObject taste = loadTaste();
        String user = askInput(opened, bundle, taste, scope, position, question);
        JSONArray messages = new JSONArray();
        messages.put(new JSONObject().put("role", "system").put("content", SIDEBAR_ASK_SYSTEM));
        messages.put(new JSONObject().put("role", "user").put("content", user));
        long started = System.currentTimeMillis();
        AgentModels.Ask asked = AgentLlm.get().askRaw(config, messages, null, 1400, 0.3d, true);
        if (asked.content == null || asked.content.trim().isEmpty()) throw new Exception("模型返回了空内容");
        long elapsedMs = Math.max(0L, System.currentTimeMillis() - started);
        JsonAnswer parsed = parseAskAnswer(asked.content, scope, bundle != null);
        appendSidebarTurn(opened, modelLabel(config), question, parsed.answer, parsed.sources, asked, elapsedMs);
        JSONObject out = new JSONObject();
        out.put("bvid", opened.bvid);
        out.put("scope", scope);
        out.put("answer", parsed.answer);
        out.put("sources", parsed.sources);
        out.put("model", modelLabel(config));
        return out;
    }

    private void appendSidebarTurn(OpenedVideo opened, String model, String question, String answer, JSONArray sources,
                                   AgentModels.Ask asked, long elapsedMs) {
        String entryId = chatIdFor(opened.bvid);
        long atMs = System.currentTimeMillis();
        synchronized (store) {
            AgentModels.Chat chat = store.get(entryId);
            if (chat == null) chat = newSidebarChat(opened.bvid, opened.title, model, atMs);
            chat.id = entryId;
            chat.title = chatTitle(opened.title);
            chat.openedBvid = opened.bvid;
            chat.openedTitle = opened.title == null ? "" : opened.title;
            if (model != null && !model.isEmpty()) chat.model = model;
            try {
                // Sidebar history never stores a system prompt: only user /
                // assistant turns live in chat.messages.
                JSONArray messages = new JSONArray();
                if (chat.messages != null) {
                    for (int i = 0; i < chat.messages.length(); i += 1) {
                        Object raw = chat.messages.opt(i);
                        if (!(raw instanceof JSONObject)) continue;
                        JSONObject copy = new JSONObject(raw.toString());
                        if ("system".equals(copy.optString("role", ""))) continue;
                        messages.put(copy);
                    }
                }
                messages.put(new JSONObject().put("role", "user").put("content", question.trim()));
                messages.put(new JSONObject().put("role", "assistant").put("content", answer.trim()));
                chat.messages = messages;
            } catch (Throwable ignored) {
            }
            chat.systemPrompt = "";
            int turn = 1;
            for (AgentModels.Step step : chat.steps) {
                if (step != null && "user".equals(step.kind)) turn += 1;
            }
            String transcript = answer == null ? "" : answer.trim();
            if (sources != null && sources.length() > 0) {
                List<String> items = new ArrayList<>();
                for (int i = 0; i < sources.length(); i += 1) {
                    String s = sources.optString(i, "");
                    if (!s.isEmpty()) items.add(s);
                }
                if (!items.isEmpty()) transcript += "\n\n依据：" + join(items, " · ");
            }
            AgentModels.Step userStep = new AgentModels.Step();
            userStep.id = "side-" + turn + "-user";
            userStep.at = atMs;
            userStep.kind = "user";
            userStep.title = "";
            userStep.state = "ok";
            userStep.detail = clip(collapseWs(question.trim()), 180);
            userStep.thinking = question.trim();
            userStep.tool = "user";
            chat.steps.add(userStep);

            String reasoning = asked.reasoning == null ? "" : asked.reasoning.trim();
            String qaThought;
            if (!reasoning.isEmpty()) {
                qaThought = clip(reasoning, 12000);
            } else {
                String srcText = "视频信息";
                List<String> sourceItems = new ArrayList<>();
                if (sources != null) {
                    for (int i = 0; i < sources.length(); i += 1) {
                        String s = sources.optString(i, "");
                        if (!s.isEmpty()) sourceItems.add(s);
                    }
                }
                if (!sourceItems.isEmpty()) srcText = join(sourceItems, "、");
                String answerText = answer == null ? "" : answer.trim();
                int answerChars = answerText.codePointCount(0, answerText.length());
                qaThought = "模型结合视频速览、" + srcText + " 和提问生成了回答。\n耗时：" + elapsedMs + " ms · 输入 "
                    + asked.tokensIn + " tok（缓存命中 " + asked.tokensCached + "）· 输出 " + asked.tokensOut
                    + " tok\n输出：" + answerChars + " 字符";
            }
            AgentModels.Step thinkStep = new AgentModels.Step();
            thinkStep.id = "side-" + turn + "-think";
            thinkStep.at = atMs + 1;
            thinkStep.kind = "thinking";
            thinkStep.title = "思考";
            thinkStep.meta = model == null ? "" : model;
            thinkStep.state = "ok";
            thinkStep.detail = "问答模型调用 · 输入 " + asked.tokensIn + " tok · 输出 " + asked.tokensOut + " tok · "
                + (sources == null ? 0 : sources.length()) + " 条依据";
            thinkStep.thinking = qaThought;
            thinkStep.output = clip(asked.response == null ? "" : asked.response, 12000);
            thinkStep.tool = "deepseek";
            thinkStep.ms = elapsedMs;
            thinkStep.tokens = asked.tokensIn + asked.tokensOut;
            chat.steps.add(thinkStep);

            AgentModels.Step replyStep = new AgentModels.Step();
            replyStep.id = "side-" + turn + "-reply";
            replyStep.at = atMs + 2;
            replyStep.kind = "assistant";
            replyStep.title = "Agent";
            replyStep.state = "ok";
            String answerText = answer == null ? "" : answer.trim();
            replyStep.detail = clip(collapseWs(answerText), 180);
            replyStep.thinking = clip(transcript, 12000);
            replyStep.tool = "assistant";
            replyStep.ms = elapsedMs;
            replyStep.tokens = asked.tokensIn + asked.tokensOut;
            chat.steps.add(replyStep);

            chat.state = "idle";
            chat.note = "AI 陪看问答 · 共 " + turn + " 轮";
            chat.tokensIn += asked.tokensIn;
            chat.tokensOut += asked.tokensOut;
            chat.tokensCached += Math.min(asked.tokensCached, asked.tokensIn);
            chat.costCny += asked.costCny;
            chat.modelMs += elapsedMs;
            chat.updatedAt = System.currentTimeMillis() / 1000L;
            store.saveFromSidebar(chat);
        }
        engine.notifySidebarHistoryChanged(entryId);
    }

    void say(String bvid, String text) throws Exception {
        String id = bvid == null ? "" : bvid.trim();
        String clean = text == null ? "" : text.trim();
        if (id.isEmpty()) throw new Exception("缺少视频 bvid");
        if (clean.isEmpty()) throw new Exception("请输入内容");
        ProviderStore.Config config = requireConfig();
        ensureSidebarChat(id, config);
        JSONObject cached = cachedBundle(id);
        if (cached != null && chatForSidebar(id) == null) {
            recordOverview(cached, modelLabel(config), null, null, 0L);
        }
        AgentModels.Step user = new AgentModels.Step();
        user.id = "side-user-" + System.currentTimeMillis() + "-" + stepSeq.getAndIncrement();
        user.at = System.currentTimeMillis();
        user.kind = "user";
        user.title = "你";
        user.state = "ok";
        user.detail = clip(collapseWs(clean), 180);
        user.thinking = clean;
        user.tool = "user";
        appendConversationMessage(id, user, "user");
        queuePendingSay(id, clean);
        startPendingFollowupsAsync(id, config);
    }

    void rate(String bvid, String verdict, JSONArray tags) throws Exception {
        String id = bvid == null ? "" : bvid.trim();
        if (id.isEmpty()) throw new Exception("缺少视频 bvid");
        String v = verdict == null ? "" : verdict.trim();
        if (!"like".equals(v) && !"dislike".equals(v) && !"meh".equals(v)) throw new Exception("未知评价");
        List<String> clean = new ArrayList<>();
        if (tags != null) {
            for (int i = 0; i < tags.length() && clean.size() < 8; i += 1) {
                Object raw = tags.opt(i);
                if (!(raw instanceof String)) continue;
                String tag = clip(((String) raw).trim().replaceAll("^#+", "").trim(), 16);
                if (!tag.isEmpty() && !clean.contains(tag)) clean.add(tag);
            }
        }
        JSONObject taste = loadTaste();
        if ("like".equals(v) || "dislike".equals(v)) learnTagsTaste(taste, clean, "like".equals(v));
        String existing = taste.optString("notes", "");
        String marker = "[右栏评价:" + id + "]";
        List<String> lines = new ArrayList<>();
        for (String line : existing.split("\n", -1)) {
            if (line.trim().startsWith(marker)) continue;
            if (!line.isEmpty()) lines.add(line);
        }
        String label = "like".equals(v) ? "好看" : ("dislike".equals(v) ? "不想看" : "一般");
        String line = clean.isEmpty() ? marker + " " + label : marker + " " + label + "（" + join(clean, "、") + "）";
        lines.add(line);
        while (lines.size() > 24) lines.remove(0);
        String notes = join(lines, "\n");
        if (notes.codePointCount(0, notes.length()) > 1800) {
            int start = notes.offsetByCodePoints(notes.length(), -1800);
            notes = notes.substring(start);
        }
        taste.put("notes", notes);
        saveTaste(taste);
    }

    private JSONObject loadTaste() {
        try {
            String raw = prefs.getString("agent_taste_json", "");
            JSONObject taste = raw == null || raw.trim().isEmpty() ? null : new JSONObject(raw);
            if (taste == null) taste = new JSONObject();
            if (taste.optJSONArray("likes") == null) taste.put("likes", new JSONArray());
            if (taste.optJSONArray("dislikes") == null) taste.put("dislikes", new JSONArray());
            if (!taste.has("notes")) taste.put("notes", "");
            return taste;
        } catch (Throwable ignored) {
            try {
                return new JSONObject().put("likes", new JSONArray()).put("dislikes", new JSONArray()).put("notes", "");
            } catch (Throwable ignored2) {
                return new JSONObject();
            }
        }
    }

    private void saveTaste(JSONObject taste) {
        try {
            prefs.edit().putString("agent_taste_json", taste.toString()).apply();
        } catch (Throwable ignored) {
        }
    }

    private static void learnTagsTaste(JSONObject taste, List<String> tags, boolean liked) {
        if (tags == null || tags.isEmpty()) return;
        try {
            String key = liked ? "likes" : "dislikes";
            String opposite = liked ? "dislikes" : "likes";
            List<String> oppositeItems = new ArrayList<>();
            JSONArray opp = taste.optJSONArray(opposite);
            if (opp != null) {
                for (int i = 0; i < opp.length(); i += 1) {
                    Object raw = opp.opt(i);
                    if (!(raw instanceof String)) continue;
                    String item = ((String) raw).trim();
                    if (!item.isEmpty() && !tags.contains(item)) oppositeItems.add(item);
                }
            }
            taste.put(opposite, new JSONArray(oppositeItems));
            List<String> items = new ArrayList<>();
            JSONArray cur = taste.optJSONArray(key);
            if (cur != null) {
                for (int i = 0; i < cur.length(); i += 1) {
                    Object raw = cur.opt(i);
                    if (!(raw instanceof String)) continue;
                    String item = ((String) raw).trim();
                    if (!item.isEmpty() && !items.contains(item)) items.add(item);
                }
            }
            for (String tag : tags) {
                if (!items.contains(tag)) items.add(tag);
            }
            while (items.size() > 40) items.remove(0);
            taste.put(key, new JSONArray(items));
        } catch (Throwable ignored) {
        }
    }

    JSONObject previewFrame(String bvid, long cid, double startS) throws Exception {
        String id = bvid == null ? "" : bvid.trim();
        if (id.isEmpty()) throw new Exception("缺少视频信息");
        long videoCid = cid;
        if (videoCid <= 0) {
            OpenedVideo opened = openedGet(id);
            if (opened != null) videoCid = opened.cid;
        }
        if (videoCid <= 0) {
            try {
                JSONObject view = toolkit.sidebarVideoView(id);
                if (view != null) videoCid = view.optLong("cid", 0L);
            } catch (Throwable ignored) {
            }
        }
        if (videoCid <= 0) throw new Exception("缺少视频信息");
        cid = videoCid;
        double start = Double.isFinite(startS) ? Math.max(0.0, startS) : 0.0;
        long atMs = Math.round(start * 1000.0);
        File dir = new File(context.getCacheDir(), "ai_frames");
        if (!dir.exists()) //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        File file = new File(dir, "v1-" + safeId(id) + "-" + cid + "-" + atMs + ".jpg");
        byte[] bytes = null;
        if (file.exists() && file.length() > 0) {
            try {
                FileInputStream in = new FileInputStream(file);
                try {
                    bytes = readAll(in, (int) file.length());
                } finally {
                    in.close();
                }
            } catch (Throwable ignored) {
                bytes = null;
            }
        }
        boolean cached = bytes != null && bytes.length > 0;
        if (!cached) {
            bytes = toolkit.sidebarPreviewFrameJpeg(id, cid, start, 320);
            if (bytes == null || bytes.length < 100 || bytes[0] != (byte) 0xFF || bytes[1] != (byte) 0xD8) {
                throw new Exception("创建的预览帧无效");
            }
            try {
                File temp = new File(file.getAbsolutePath() + ".tmp-" + System.nanoTime());
                FileOutputStream out = new FileOutputStream(temp);
                try {
                    out.write(bytes);
                } finally {
                    out.close();
                }
                if (!temp.renameTo(file)) {
                    if (!file.exists()) {
                        byte[] data = bytes;
                        FileOutputStream failOut = new FileOutputStream(file);
                        try {
                            failOut.write(data);
                        } finally {
                            failOut.close();
                        }
                    }
                    //noinspection ResultOfMethodCallIgnored
                    temp.delete();
                }
                pruneFrameCache(dir);
            } catch (Throwable ignored) {
            }
        }
        JSONObject out = new JSONObject();
        out.put("data_url", "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP));
        out.put("cached", cached);
        out.put("source", cached ? "cache" : "480p");
        out.put("start_s", start);
        return out;
    }

    private static byte[] readAll(InputStream in, int expected) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(1024, Math.min(expected, 4 * 1024 * 1024)));
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private static void pruneFrameCache(File dir) {
        try {
            File[] files = dir.listFiles();
            if (files == null || files.length <= SIDEBAR_FRAME_CACHE_MAX) return;
            List<File> list = new ArrayList<>();
            for (File f : files) {
                if (f.isFile() && f.getName().endsWith(".jpg")) list.add(f);
            }
            if (list.size() <= SIDEBAR_FRAME_CACHE_MAX) return;
            Collections.sort(list, new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return Long.compare(b.lastModified(), a.lastModified());
                }
            });
            for (int i = SIDEBAR_FRAME_CACHE_MAX; i < list.size(); i += 1) {
                //noinspection ResultOfMethodCallIgnored
                list.get(i).delete();
            }
        } catch (Throwable ignored) {
        }
    }
}
