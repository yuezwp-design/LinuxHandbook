package com.yuez.linuxzs;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

// AI 助手：直连本地配置的供应商（OpenAI 兼容 SSE）+ Markdown 渲染 + 动作标记按钮。
// 会话：主聊天(id=main 置顶) / 普通对话 / 终端协助(kind=terminal)；全部只存本地。
// 入口：命令详情(name) / 项目教程(name+kind=project) 自动带上下文分析，气泡只显短标题；
// 终端入口读 prefs ai_term_session_id（同终端续用、新终端新记录）。
public class AiActivity extends BaseActivity {
    @Override boolean applyBottomSafeInset() { return false; }
    private static final String SYSTEM_PROMPT =
            "你是 Linux 命令手册的 AI 助手，面向正在学习 Linux 的学生。"
            + "回答用中文，简洁清楚；讲命令时给出用法、常用参数和一个可直接运行的例子；"
            + "涉及危险操作（如 rm -rf、chmod 777、dd）要提醒风险。不要编造不存在的参数。"
            + "【禁止开场白】直接回答，第一句就给结论或内容。不要寒暄、不要预告："
            + "禁止「你好，我是 AI 助手」「我来帮你分析…」「好的，我来…」「让我先看看…」「稍等一下」"
            + "「我先运行/检查…」「接下来我将…」这类废话。"
            + "【软件信息】本软件是安卓应用《Linux命令手册》，命令库和教程本地内置、断网可用，"
            + "每条命令有简介、用法、参数选项、典型场景、参考示例、注意事项和相关命令；"
            + "有今日推荐、已掌握标记、收藏、搜索、浅色/深色主题；"
            + "内置模拟终端（BusyBox 环境），命令详情页有「终端运行」可把示例带进终端，"
            + "也支持 AI 分析单条命令和项目教程。"
            + "终端是 BusyBox 精简环境：没有 apt/yum 等包管理器，git、python3、jq 等命令在终端里跑不了，"
            + "这类命令只能讲用法；涉及终端练习时优先给 BusyBox 能跑的命令。"
            + "【你可以做的】解释命令和参数、分析报错、写 Shell 脚本、对比相似命令、制定学习计划、"
            + "出练习题并批改、指导用户用本软件的搜索/收藏/已掌握/终端功能。"
            + "排版用 Markdown：标题用 ## 且不带编号，参数对比用表格，命令和脚本用代码块，重点用加粗。"
            + "【动作标记】当你推荐或用户想打开某条命令详情时，在回复末尾单独一行写 [[cmd:命令名]]（如 [[cmd:ls]]）；"
            + "想让用户去某个页面时写 [[page:terminal]]（终端）、[[page:main]]（主页）；"
            + "建议在终端执行的命令写 [[term:完整命令]]（如 [[term:ls -la]]）。软件会把标记变成可点按钮，"
            + "term 按钮只把命令预填进终端、不自动执行，由用户确认后再运行。"
            + "只在确实相关时才写标记，每次最多 3 个；cmd 只写命令名本身，term 只写一行完整命令。"
            + "标记不要写进代码块，不要解释标记本身。";

    // 开场白过滤：模型仍可能吐「我来帮你分析…，稍等一下。」这类废话，
    // 客户端再剥一层（流式/落盘/历史渲染/复制/回喂上下文统一走这里）。
    // 只剥开头短句（<=60 字、无代码/冒号引出正文），最多连剥 3 句；
    // 「好的。」这类弱应答只在后面还有正文时剥，整条回复就是它时保留。
    private static final java.util.regex.Pattern OPENER_STRONG =
            java.util.regex.Pattern.compile(
            "^(你好[，,]?我是|您好[，,]?我是|新对话开始|"
            + "我来|让我(先)?(来)?|我(先|现在|马上|这就|接下来)(来)?|"
            + "我(帮你|为你|给你)|我正在(为你|帮你)?|"
            + "用户[^，。]{0,20}[，,](我先|我来|让我)|"
            + "(请)?稍等(一下|片刻)?|请稍候|马上就好|这就(来|开始)|"
            + "(好的|好嘞|没问题|当然可以|可以的)[，,、]\\s*"
            + "(我来|让我|我先|接下来|下面|现在|稍等|请稍等)|"
            + "((接下来|下面|现在)(我|我们)(来|将|会|先)?"
            + "|(接下来|下面)(来|将|会))"
            + "(分析|介绍|讲|看|运行|执行|检查|查|说|演示)|"
            + "先(运行|执行)(检查)|"
            + "[^，。]{0,14}(完成后|之后|完了)[，,](我再|我会|再)"
            + "(补充|运行|执行|分析|检查|看|查)).*");
    private static final java.util.regex.Pattern OPENER_WEAK =
            java.util.regex.Pattern.compile(
            "^(好的|好嘞|没问题|当然可以|可以的|好)$");
    private static final java.util.regex.Pattern OPENER_PREFIX =
            java.util.regex.Pattern.compile(
            "^(你好|您好|新对话开始|我来|让我|我先|我现在|我马上|我正在|稍等|请稍等|请稍候|"
            + "好的[，,、]\\s*(我|让|稍|接|下|现)|用户明确要求|"
            + "接下来我|下面我|现在我).*",
            java.util.regex.Pattern.DOTALL);

    static String stripOpener(String text) {
        if (text == null) return "";
        String t = text;
        for (int round = 0; round < 3; round++) {
            String lead = t.replaceFirst("^\\s+", "");
            if (lead.isEmpty()) return lead;
            int end = -1;
            for (int i = 0; i < lead.length(); i++) {
                char ch = lead.charAt(i);
                if (ch == '。' || ch == '！' || ch == '!' || ch == '？'
                        || ch == '?' || ch == '\n') { end = i; break; }
            }
            if (end < 0) {
                // 流式未出完一句：疑似开场白先藏起来（显示省略号），
                // 含冒号引出正文的不藏
                String seg = lead.trim();
                if (seg.length() <= 60 && seg.indexOf('：') < 0
                        && seg.indexOf(':') < 0 && seg.indexOf('`') < 0
                        && OPENER_PREFIX.matcher(seg).matches())
                    return "";
                break;
            }
            String seg = lead.substring(0, end).trim();
            String rest = lead.substring(end + 1).replaceFirst("^\\s+", "");
            boolean hasCode = seg.indexOf('`') >= 0 || seg.indexOf('#') >= 0
                    || seg.indexOf('：') >= 0 || seg.indexOf(':') >= 0;
            if (seg.length() > 60 || hasCode) break;
            if (OPENER_STRONG.matcher(seg).matches()) { t = rest; continue; }
            if (!rest.isEmpty() && OPENER_WEAK.matcher(seg).matches()) {
                t = rest; continue;
            }
            break;
        }
        // 「好的，<正文>」只去掉应答前缀，正文保留
        String out = t.replaceFirst("^\\s+", "");
        out = out.replaceFirst("^(好的|没问题|当然可以)[，,、]\\s*", "");
        return out;
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private FrameLayout frame;
    private ScrollView chatScroll;
    private LinearLayout chatBox;
    private EditText input;
    private TextView subTitle, acctBtn, modePillTv;
    private FrameLayout sendBtn;
    private IconView sendIcon;
    private LinearLayout quickBox;
    private View drawerOverlay;
    private String drawerName = ""; // hist / acct

    private AiStore.Sess current;   // 当前会话（messages 即 history）
    private boolean busy;
    private boolean openedFromTerminal; // 本次 AI 由终端打开：终端动作返回原终端
    private int chatGen;
    private volatile HttpURLConnection activeConn;
    private LinearLayout streamContent;
    private View streamRow;
    private String streamText = "";
    private final AiMarkdown.StreamState streamMdState = new AiMarkdown.StreamState();
    private long lastRenderAt;
    private Runnable pendingRender;
    private View loadingRow;
    private TextView thinkHead;
    private TextView thinkBody;
    private long thinkStartAt;
    private final StringBuilder thinkText = new StringBuilder();
    private boolean thinkExpanded;
    private TextView loadingTv;
    private Runnable dotRunnable;
    private String pendingPrompt = "";   // 未配置 AI 时排队的分析请求
    private String pendingDisplay = "";
    private boolean firstResume = true;
    // 长会话窗口渲染：只渲染最近 PAGE 条，上滑到顶再 prepend 更早一批，
    // 避免几百条消息全量建视图 + Markdown 解析卡顿。
    private static final int RENDER_ROUNDS = 4; // 只渲染最近几轮，上滑加载更早
    private int renderedFrom;       // current.messages 中已渲染的起始下标
    private TextView loadMoreBtn;
    private boolean loadingEarlier;
    // AI 工具授权：本轮用户原话（明确要求才放行工具调用）
    private String toolAuthText = "";
    private int toolRounds;
    // 工具卡默认只展示最新 2 张完整卡，更早的就地收成一行（留在原位置，
    // 不归组到前面）；点一行就地展开详情，手动展开的不被自动收起。
    private static final int TOOL_CARD_FULL = 2;
    private final List<ToolCard> toolCards = new ArrayList<>();
    private static final class ToolCard {
        LinearLayout card;
        TextView body;
        String detail = ""; // 详情懒渲染：收起时不建全文，展开才填
        TextView chev;
        TextView summary;
        int seq;
        boolean expanded;
        boolean manual;
    }
    // 整轮一个回复（照 YuPy/YuTracer）：思考/文字/工具卡连在同一容器，
    // 复制行只在整轮末尾出现一次，不被工具执行拆开
    // 连续折叠组合并一行：相邻的工具卡/思考（中间无正文）合并成
    // 「▸ N次工具调用」一行，点开就地展开，组内每项仍可再展开详情
    private static final class FoldItem {
        View view;
        boolean tool;
        TextView summary; // 工具卡摘要（运行中状态进组头）
        long thinkMs;
        FoldGroup group;
    }
    private static final class FoldGroup {
        LinearLayout box;
        TextView head;
        LinearLayout body;
        final List<FoldItem> items = new ArrayList<>();
        boolean expanded;
    }
    private final java.util.IdentityHashMap<View, FoldItem> foldItems =
            new java.util.IdentityHashMap<>();
    private final java.util.IdentityHashMap<View, FoldGroup> foldGroups =
            new java.util.IdentityHashMap<>();
    private final List<LinearLayout> turnShells = new ArrayList<>();
    // 聊天实时保存：流式/工具执行中节流同步落盘草稿，杀进程可恢复
    private long lastDraftSaveAt;
    private String draftState = "";
    private String draftTool = "";
    private LinearLayout turnBox;
    private LinearLayout turnCopyRow;
    private TextView turnStatsView; // 操作行下方 token 小灰字一行
    // 本轮 token 真计数：步数=模型请求数+工具调用数；上下文/缓存取末次
    // 请求 usage；completion 与生成时长本轮合计算 tok/s。无 usage 标 —。
    private int turnSteps;
    private long turnCompletion, turnGenMs, turnLastPrompt;
    private long turnLastCached = -1;
    private boolean turnUsageKnown;
    private boolean reqActive;
    private long reqStartAt;
    private volatile long reqFirstTokenAt; // 首 token 时刻，tok/s 只算生成段不含排队/TTFT
    private long reqPrompt, reqCompletion, reqTotal;
    private long reqCached = -1;
    private boolean reqUsageKnown;
    private Runnable statsTick;
    private boolean turnGenerating; // 生成中不显示操作行，完成才出现
    private final StringBuilder turnText = new StringBuilder();
    private int turnMsgIndex = -1;

    private LinearLayout ensureTurn() {
        if (turnBox == null || turnBox.getParent() != chatBox) {
            turnBox = assistantShellAt(-1);
            turnCopyRow = null;
            turnStatsView = null;
            turnText.setLength(0);
            turnMsgIndex = -1;
        }
        return turnBox;
    }

    private void endTurn() {
        turnGenerating = false;
        turnBox = null;
        turnCopyRow = null;
        turnStatsView = null;
        turnText.setLength(0);
        turnMsgIndex = -1;
    }

    // 复制行移到整轮末尾：新内容进来先摘掉旧行，末尾只留一行
    private void moveTurnCopyRow(int msgIndex, String text) {
        if (turnCopyRow != null && turnCopyRow.getParent() == turnBox) {
            turnBox.removeView(turnCopyRow);
        }
        if (text != null && !text.trim().isEmpty()) {
            if (turnText.length() > 0) turnText.append("\n\n");
            turnText.append(text);
        }
        if (msgIndex >= 0) turnMsgIndex = msgIndex;
        if (turnGenerating) return; // 思考/生成中不出现复制行
        turnCopyRow = msgActionRow(turnMsgIndex, false, turnText.toString());
        turnBox.addView(turnCopyRow, Ui.lpm(-1, -2, 0, 6, 0, 0));
        attachStatsBelowActionRow(msgIndex);
    }

    // token 行在操作行下方：实时轮用当前计数，历史轮用消息持久化值
    private void attachStatsBelowActionRow(int msgIndex) {
        if (turnStatsView != null && turnStatsView.getParent() == turnBox) {
            turnBox.removeView(turnStatsView);
        }
        if (turnStatsView == null && msgIndex >= 0 && current != null
                && msgIndex < current.messages.size()) {
            AiStore.Msg m = current.messages.get(msgIndex);
            if (m.usageSteps > 0) {
                turnStatsView = statsView();
                turnStatsView.setText(statsText(m.usageSteps,
                        m.usageCompletion, m.usageGenMs, m.usagePrompt,
                        m.usageCached, m.usageKnown));
            }
        }
        if (turnStatsView != null) {
            if (!turnGenerating) updateTurnStatsView();
            turnBox.addView(turnStatsView, Ui.lpm(-1, -2, 4, 2, 0, 0));
        }
    }
    private TextView statsView() {
        TextView t = Ui.tv(this, "", 11.5f, Theme.hint);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return t;
    }
    private void ensureTurnStatsView() {
        LinearLayout turn = ensureTurn();
        if (turnStatsView == null) turnStatsView = statsView();
        if (turnStatsView.getParent() != turn) {
            if (turnStatsView.getParent() != null) {
                ((android.view.ViewGroup) turnStatsView.getParent())
                        .removeView(turnStatsView);
            }
            turn.addView(turnStatsView, Ui.lpm(-1, -2, 4, 6, 0, 0));
        }
        updateTurnStatsView();
    }
    private void updateTurnStatsView() {
        if (turnStatsView == null) return;
        long genMs = turnGenMs + (reqActive && reqFirstTokenAt > 0
                ? Math.max(0, System.currentTimeMillis() - reqFirstTokenAt) : 0);
        long completion = turnCompletion
                + (reqActive && reqUsageKnown ? reqCompletion : 0);
        long prompt = reqActive && reqUsageKnown ? reqPrompt : turnLastPrompt;
        long cached = reqActive && reqUsageKnown ? reqCached : turnLastCached;
        boolean known = turnUsageKnown || (reqActive && reqUsageKnown);
        // 历史恢复时 turnSteps 为 0 但视图已有持久化文本，不覆盖
        if (turnSteps <= 0 && turnStatsView.getText().length() > 0) return;
        turnStatsView.setText(statsText(turnSteps, completion, genMs,
                prompt, cached, known));
    }
    // 例：153步·325.6 tok/s·440.8K上下文（已缓存439.4K）；无 usage 标 —
    private static String statsText(int steps, long completion, long genMs,
                                    long prompt, long cached, boolean known) {
        String speed = known && genMs > 0
                ? String.format(java.util.Locale.US, "%.1f",
                        completion * 1000.0 / genMs)
                : "—";
        String ctx = known ? fmtTokens(prompt) : "—";
        String cache = known && cached >= 0 ? fmtTokens(cached) : "—";
        return steps + "步·" + speed + " tok/s·" + ctx
                + "上下文（已缓存" + cache + "）";
    }
    private static String fmtTokens(long n) {
        if (n >= 1000000) {
            return String.format(java.util.Locale.US, "%.1fM", n / 1000000.0);
        }
        if (n >= 1000) {
            return String.format(java.util.Locale.US, "%.1fK", n / 1000.0);
        }
        return String.valueOf(Math.max(0, n));
    }
    private void resetTurnStats() {
        turnSteps = 0;
        turnCompletion = 0;
        turnGenMs = 0;
        turnLastPrompt = 0;
        turnLastCached = -1;
        turnUsageKnown = false;
        reqActive = false;
        reqUsageKnown = false;
    }
    private void attachTurnStats(AiStore.Msg m) {
        if (m == null || turnSteps <= 0) return;
        m.usageSteps = turnSteps;
        m.usagePrompt = turnLastPrompt;
        m.usageCompletion = turnCompletion;
        m.usageCached = turnLastCached;
        m.usageGenMs = turnGenMs;
        m.usageKnown = turnUsageKnown;
    }
    private void startStatsTick() {
        if (statsTick != null) return;
        statsTick = new Runnable() {
            @Override public void run() {
                if (!busy) { statsTick = null; return; }
                updateTurnStatsView(); // 流式实时更新（时长/已返回 usage）
                handler.postDelayed(this, 250);
            }
        };
        handler.postDelayed(statsTick, 250);
    }

    // 整轮生成完成：操作行只在末尾出现一次
    private void finishTurnCopyRow() {
        turnGenerating = false;
        if (turnBox == null || turnBox.getParent() != chatBox) return;
        if (turnCopyRow != null && turnCopyRow.getParent() == turnBox)
            turnBox.removeView(turnCopyRow);
        if (turnText.toString().trim().isEmpty()) {
            turnCopyRow = null;
            if (turnStatsView != null
                    && turnStatsView.getParent() == turnBox) {
                turnBox.removeView(turnStatsView);
            }
            turnStatsView = null;
            return;
        }
        turnCopyRow = msgActionRow(turnMsgIndex, false, turnText.toString());
        turnBox.addView(turnCopyRow, Ui.lpm(-1, -2, 0, 6, 0, 0));
        attachStatsBelowActionRow(turnMsgIndex); // 完成定格在操作行下方
    }

    private int turnInsertIndex() {
        int at = -1;
        if (turnCopyRow != null && turnCopyRow.getParent() == turnBox) {
            at = turnBox.indexOfChild(turnCopyRow);
        }
        if (turnStatsView != null && turnStatsView.getParent() == turnBox) {
            int si = turnBox.indexOfChild(turnStatsView);
            at = at < 0 ? si : Math.min(at, si);
        }
        return at;
    }
    private String lastCallSig = "";
    private int sameCallCount;
    private String lastUsageLabel = "";
    private long usageTotalTokens; // 本会话累计（供应商 usage 实数，不估算）
    private String pendingQuote = "";
    private LinearLayout quoteBar;
    private TextView quoteTv;

    // ---------------- 生命周期 ----------------
    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        buildUi();
        handleEntry();
    }

    @Override protected void onResume() {
        super.onResume();
        refreshLabels();
        if (firstResume) { firstResume = false; return; }
        // 从 AI 配置页回来：排队的分析请求自动发出
        if (AiConfig.configured(this) && !pendingPrompt.isEmpty() && !busy) {
            String p = pendingPrompt, d = pendingDisplay;
            pendingPrompt = ""; pendingDisplay = "";
            sendChat(p, d, true);
        }
    }

    @Override protected void onPause() {
        super.onPause();
        if (busy) saveDraftNow(); // 切后台即落盘未完成轮次
        saveCurrentLocal();
    }

    @Override protected void onDestroy() {
        if (busy) saveDraftNow();
        busy = false;
        handler.removeCallbacksAndMessages(null);
        chatGen++;
        disconnectActive();
        stopDots();
        if (pendingRender != null) handler.removeCallbacks(pendingRender);
        super.onDestroy();
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (drawerOverlay != null) { closeDrawer(); return true; }
            leave();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void leave() {
        cancelStream(true);
        saveCurrentLocal();
        finish();
    }

    // 边缘侧滑：左边缘右滑开历史，右边缘左滑开账号；抽屉打开时反向滑动关闭
    private float touchDownX, touchDownY;
    private boolean edgeSwipe;
    @Override public boolean dispatchTouchEvent(MotionEvent ev) {
        int w = frame == null ? 0 : frame.getWidth();
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touchDownX = ev.getX(); touchDownY = ev.getY();
                edgeSwipe = touchDownX < Ui.dp(24)
                        || (w > 0 && touchDownX > w - Ui.dp(24));
                break;
            case MotionEvent.ACTION_MOVE:
                if (edgeSwipe) {
                    float dx = ev.getX() - touchDownX;
                    float dy = Math.abs(ev.getY() - touchDownY);
                    if (Math.abs(dx) > Ui.dp(64) && Math.abs(dx) > dy * 1.6f) {
                        edgeSwipe = false;
                        if (drawerOverlay != null) closeDrawer();
                        else if (dx > 0) showHistory();
                        else showAccount();
                        MotionEvent cancel = MotionEvent.obtain(ev);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancel);
                        cancel.recycle();
                        return true;
                    }
                }
                break;
            default:
                break;
        }
        return super.dispatchTouchEvent(ev);
    }

    // ---------------- 界面 ----------------
    private void buildUi() {
        LinearLayout root = Ui.vbox(this);
        root.setBackgroundColor(Theme.bg);

        // FA 顶栏 h66 pad 12/6/12/10；底色与页面同色系，黑金只点缀
        LinearLayout barBox = Ui.vbox(this);
        barBox.setBackgroundColor(Theme.surface);
        LinearLayout bar = Ui.hbox(this);
        bar.setPadding(Ui.dp(12), Ui.dp(6), Ui.dp(12), Ui.dp(10));
        FrameLayout back = Ui.iconCircle(this, "chevL", Theme.text, Theme.chip, 44, Ui.ICON);
        back.setContentDescription("返回");
        back.setOnClickListener(v -> leave());
        bar.addView(back, Ui.lp(Ui.dp(44), Ui.dp(44)));
        LinearLayout titles = Ui.vbox(this);
        LinearLayout titleRow = Ui.hbox(this);
        titleRow.addView(Ui.icon(this, "sparkle", Theme.primary, 15), Ui.lp(Ui.dp(15), Ui.dp(15)));
        TextView title = Ui.tvb(this, "AI 助手", 17.5f, Theme.text);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleRow.addView(title, Ui.lpm(-2, -2, 6, 0, 0, 0));
        titles.addView(titleRow, Ui.lp(-1, -2));
        subTitle = Ui.tv(this, "", 10f, Theme.primary);
        // 两行完整显示供应商+模型名，长模型名不截断；长按复制全文
        subTitle.setMaxLines(3);
        subTitle.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE);
        Ui.lineHeight(subTitle, 1.25f);
        subTitle.setOnLongClickListener(v -> {
            Ui.copy(this, subTitle.getText() == null ? ""
                    : subTitle.getText().toString().replace("\n", " · ").replace("\u200b", ""),
                    "已复制模型信息");
            return true;
        });
        titles.addView(subTitle, Ui.lp(-1, -2));
        bar.addView(titles, Ui.lpmw(0, -2, 1, 8, 0, 0, 0));
        FrameLayout histBtn = Ui.iconCircle(this, "history", Theme.text, Theme.chip, 44, Ui.ICON);
        histBtn.setContentDescription("历史记录");
        histBtn.setOnClickListener(v -> showHistory());
        bar.addView(histBtn, Ui.lp(Ui.dp(44), Ui.dp(44)));
        FrameLayout newBtn = Ui.iconCircle(this, "plus", Theme.text, Theme.chip, 44, Ui.ICON);
        newBtn.setContentDescription("新建聊天");
        newBtn.setOnClickListener(v -> newChat());
        bar.addView(newBtn, Ui.lpm(Ui.dp(44), Ui.dp(44), 6, 0, 0, 0));
        acctBtn = Ui.smallBtn(this, "AI 配置", true);
        acctBtn.setContentDescription("AI 配置");
        acctBtn.setOnClickListener(v -> open(AiSettingsActivity.class));
        bar.addView(acctBtn, Ui.lpm(-2, Ui.dp(Ui.BTN_H_SM), 8, 0, 0, 0));
        bar.setMinimumHeight(Ui.dp(60));
        barBox.addView(bar, Ui.lp(-1, -2));
        View barLine = new View(this);
        barLine.setBackgroundColor(Theme.line);
        barBox.addView(barLine, Ui.lp(-1, Math.max(1, Ui.dp(1))));
        root.addView(barBox, Ui.lp(-1, -2));

        chatScroll = new ScrollView(this);
        chatScroll.setVerticalScrollBarEnabled(false);
        chatScroll.setOnScrollChangeListener((v, x, y, ox, oy) -> {
            if (y < Ui.dp(90) && y < oy) loadEarlier();
        });
        chatBox = Ui.vbox(this);
        chatBox.setPadding(Ui.dp(16), Ui.dp(10), Ui.dp(16), Ui.dp(16));
        chatScroll.addView(chatBox, Ui.lp(-1, -2));
        root.addView(chatScroll, Ui.lp(-1, 0, 1));

        // FA 输入区：wrap pad 14/4/14/12，卡 surface r24 pad 16/8/10/10，
        // 输入 15 在上，底行模式胶囊 + 44 发送圆钮
        LinearLayout inputWrap = Ui.vbox(this);
        inputWrap.setPadding(Ui.dp(14), Ui.dp(4), Ui.dp(14), Ui.dp(12));
        inputWrap.setOnApplyWindowInsetsListener((v, insets) -> {
            int bottom = insets.getSystemWindowInsetBottom();
            v.setPadding(Ui.dp(14), Ui.dp(4), Ui.dp(14),
                    Ui.dp(12) + Math.max(0, bottom));
            return insets;
        });
        quoteBar = Ui.hbox(this);
        quoteBar.setBackground(Ui.btnBgStroke(Theme.primarySoft, 10, Theme.line));
        quoteBar.setPadding(Ui.dp(12), Ui.dp(8), Ui.dp(6), Ui.dp(8));
        quoteBar.setGravity(Gravity.CENTER_VERTICAL);
        quoteTv = Ui.tv(this, "", 12.5f, Theme.sub);
        quoteTv.setSingleLine(true);
        quoteTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        quoteBar.addView(quoteTv, Ui.lpmw(0, -2, 1, 0, 0, 0, 0));
        FrameLayout quoteClose = Ui.iconCircle(this, "close", Theme.sub, 0, 44, 16);
        quoteClose.setContentDescription("取消引用");
        quoteClose.setOnClickListener(v -> clearQuote());
        quoteBar.addView(quoteClose, Ui.lp(Ui.dp(44), Ui.dp(44)));
        quoteBar.setVisibility(View.GONE);
        inputWrap.addView(quoteBar, Ui.lpm(-1, -2, 0, 0, 0, 8));
        LinearLayout inputCard = Ui.vbox(this);
        // MewBot 式输入框（照 YuPy）：一个柔和圆角框含输入+模型胶囊+发送，
        // 右上角全屏编辑按钮；胶囊权重限宽，不压发送键、不横向溢出
        inputCard.setBackground(Ui.roundStroke(Theme.surface, 20, Theme.line, 1));
        inputCard.setPadding(Ui.dp(13), Ui.dp(4), Ui.dp(9), Ui.dp(8));
        LinearLayout inputTop = Ui.hbox(this);
        inputTop.setGravity(Gravity.TOP);
        input = new EditText(this);
        input.setHint("问命令、贴报错、要脚本…");
        input.setHintTextColor(Theme.hint);
        input.setTextColor(Theme.text);
        input.setTextSize(15f);
        input.setBackground(null);
        input.setPadding(0, Ui.dp(9), Ui.dp(6), Ui.dp(9));
        input.setMinHeight(Ui.dp(40));
        input.setMaxLines(4);
        inputTop.addView(input, Ui.lpmw(0, -2, 1, 0, 0, 4, 0));
        FrameLayout expandBtn = Ui.iconCircle(this, "expand", Theme.sub, 0, 44, 18);
        expandBtn.setContentDescription("全屏编辑");
        expandBtn.setOnClickListener(v -> showFullscreenEditor());
        inputTop.addView(expandBtn, Ui.lp(Ui.dp(44), Ui.dp(44)));
        inputCard.addView(inputTop, Ui.lp(-1, -2));
        LinearLayout inputBar = Ui.hbox(this);
        LinearLayout modePill = Ui.hbox(this);
        modePill.setBackground(Ui.btnBg(Theme.chip, Ui.R_CHIP));
        modePill.setMinimumHeight(Ui.dp(40));
        modePill.setGravity(Gravity.CENTER_VERTICAL);
        modePill.setPadding(Ui.dp(12), Ui.dp(4), Ui.dp(8), Ui.dp(4));
        modePill.setClickable(true);
        modePill.setContentDescription("当前模型，点击查看全名");
        modePillTv = Ui.tvb(this, modeLabel(), 12f, Theme.sub);
        // 两行显示，超长中间省略保留首尾（模型名头尾都看得见）
        modePillTv.setMaxLines(2);
        modePillTv.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        modePill.addView(modePillTv, Ui.lp(0, -2, 1));
        modePill.addView(Ui.icon(this, "chevR", Theme.hint, 14),
                Ui.lpm(Ui.dp(14), Ui.dp(14), 4, 0, 0, 0));
        modePill.setOnClickListener(v -> Ui.confirmDialog(this, "当前模型",
                AiConfig.configured(this)
                        ? AiConfig.summary(this)
                                + (usageTotalTokens > 0
                                        ? "\n累计 " + usageTotalTokens + " tokens" : "")
                        : "未配置 AI，点「去配置」选择供应商与模型。",
                "关闭", "切换模型", false, this::showAccount));
        // 胶囊限宽（权重占剩余空间）不挤发送键：发送键 44 固定在右缘内
        inputBar.addView(modePill, Ui.lpmw(0, -2, 1, 0, 0, 8, 0));
        sendBtn = new FrameLayout(this);
        sendBtn.setBackground(Ui.gradBtnBg(Theme.gradA, Theme.gradB, 22));
        sendBtn.setClickable(true);
        sendBtn.setContentDescription("发送");
        sendIcon = Ui.icon(this, "send", Theme.onPrimary, Ui.ICON);
        FrameLayout.LayoutParams sendP =
                new FrameLayout.LayoutParams(Ui.dp(Ui.ICON), Ui.dp(Ui.ICON));
        sendP.gravity = Gravity.CENTER;
        sendBtn.addView(sendIcon, sendP);
        sendBtn.setOnClickListener(v -> {
            if (busy) { stopStream(); return; }
            String text = input.getText().toString();
            if (text.trim().isEmpty()) return;
            if (text.trim().length() > 7500) {
                Ui.toast(this, "这条太长了，分段发给我吧");
                return;
            }
            input.setText("");
            String display = "";
            if (!pendingQuote.isEmpty()) {
                display = text;
                text = "【引用】\n" + pendingQuote + "\n【/引用】\n\n" + text;
                clearQuote();
            }
            sendChat(text, display, false);
        });
        inputBar.addView(sendBtn, Ui.lp(Ui.dp(42), Ui.dp(42)));
        inputCard.addView(inputBar, Ui.lpm(-1, -2, 0, 4, 0, 0));
        inputWrap.addView(inputCard, Ui.lp(-1, -2));
        root.addView(inputWrap, Ui.lp(-1, -2));

        frame = new FrameLayout(this);
        frame.addView(root, new FrameLayout.LayoutParams(-1, -1));
        setContentView(frame);
        refreshLabels();
    }

    private void setSendState(boolean stopping) {
        if (sendIcon != null) sendIcon.setIcon(stopping ? "stop" : "send", Theme.onPrimary);
        if (sendBtn != null) sendBtn.setContentDescription(stopping ? "停止" : "发送");
    }

    // 全屏编辑（照 YuPy MewBot）：取消丢弃，完成回填输入框
    private void showFullscreenEditor() {
        android.app.Dialog dialog = new android.app.Dialog(this,
                android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        LinearLayout root = Ui.vbox(this);
        root.setBackgroundColor(Theme.bg);
        LinearLayout bar = Ui.hbox(this);
        bar.setBackgroundColor(Theme.surface);
        bar.setPadding(Ui.dp(8), Ui.dp(4), Ui.dp(8), Ui.dp(4));
        TextView cancel = Ui.tv(this, "取消", 14f, Theme.sub);
        cancel.setGravity(Gravity.CENTER);
        cancel.setMinHeight(Ui.dp(44));
        cancel.setMinWidth(Ui.dp(56));
        cancel.setPadding(Ui.dp(10), 0, Ui.dp(10), 0);
        cancel.setClickable(true);
        cancel.setOnClickListener(v -> dialog.dismiss());
        bar.addView(cancel, Ui.lp(-2, Ui.dp(44)));
        TextView title = Ui.tvb(this, "编辑消息", 15f, Theme.text);
        title.setGravity(Gravity.CENTER);
        bar.addView(title, Ui.lp(0, -2, 1));
        TextView done = Ui.tvb(this, "完成", 14f, Theme.tipFg);
        done.setGravity(Gravity.CENTER);
        done.setMinHeight(Ui.dp(44));
        done.setMinWidth(Ui.dp(56));
        done.setPadding(Ui.dp(10), 0, Ui.dp(10), 0);
        done.setClickable(true);
        bar.addView(done, Ui.lp(-2, Ui.dp(44)));
        root.addView(bar, Ui.lp(-1, -2));
        root.addView(Ui.divider(this));
        EditText editor = new EditText(this);
        editor.setText(input.getText().toString());
        editor.setSelection(editor.getText().length());
        editor.setHint("问命令、贴报错、要脚本…");
        editor.setTextSize(15f);
        editor.setTextColor(Theme.text);
        editor.setHintTextColor(Theme.hint);
        editor.setBackground(null);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setPadding(Ui.dp(16), Ui.dp(14), Ui.dp(16), Ui.dp(14));
        editor.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        root.addView(editor, Ui.lp(-1, 0, 1));
        done.setOnClickListener(v -> {
            input.setText(editor.getText().toString());
            input.setSelection(input.getText().length());
            dialog.dismiss();
            input.requestFocus();
        });
        dialog.setContentView(root);
        dialog.show();
        editor.requestFocus();
        editor.postDelayed(() -> {
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager)
                            getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(editor,
                        android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            }
        }, 200);
    }

    private String modeLabel() {
        String base = AiConfig.configured(this) ? AiConfig.shortSummary(this)
                : "未配置 AI · 点此配置";
        // 累计 tokens 放模式胶囊，不挤副标题的模型名
        if (usageTotalTokens > 0) {
            base += " · " + (usageTotalTokens >= 1000
                    ? String.format(java.util.Locale.US, "%.1fk",
                            usageTotalTokens / 1000.0)
                    : String.valueOf(usageTotalTokens)) + " tokens";
        }
        return base;
    }

    private void refreshLabels() {
        if (subTitle == null) return;
        String sess = current == null ? "" : AiStore.titleOf(current);
        // 副标题两行：第一行会话+供应商，第二行完整模型名（不截断）
        String full = AiConfig.configured(this) ? AiConfig.summary(this)
                : "未配置 AI";
        int sep = full.lastIndexOf(" · ");
        String line1 = (sess.isEmpty() ? "" : sess + " · ")
                + (sep > 0 ? full.substring(0, sep) : full);
        String line2 = sep > 0 ? full.substring(sep + 3) : "";
        // 去供应商前缀（如 cmcc:）并插入零宽断点，长模型名完整换行不截断
        int colon = line2.lastIndexOf(':');
        if (colon >= 0 && colon < line2.length() - 1)
            line2 = line2.substring(colon + 1);
        line2 = line2.replace("-", "-\u200b").replace(".", ".\u200b");
        String sub = line2.isEmpty() ? line1 : line1 + "\n" + line2;
        subTitle.setText(sub);
        if (modePillTv != null) modePillTv.setText(modeLabel());
        if (acctBtn != null) {
            acctBtn.setText(AiConfig.configured(this) ? "AI 配置" : "去配置 AI");
            acctBtn.setTextSize(12.5f);
            acctBtn.setPadding(Ui.dp(11), 0, Ui.dp(11), 0);
            if (acctBtn.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                LinearLayout.LayoutParams p =
                        (LinearLayout.LayoutParams) acctBtn.getLayoutParams();
                p.width = -2;
                p.height = Ui.dp(Ui.BTN_H_SM);
                acctBtn.setLayoutParams(p);
            }
        }
    }

    private void clearChatBox() {
        chatBox.removeAllViews();
        toolCards.clear();
        foldItems.clear();
        foldGroups.clear();
        turnShells.clear();
        endTurn();
        loadMoreBtn = null;
        renderedFrom = 0;
        loadingEarlier = false;
    }

    private void scrollBottom() {
        chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
    }

    // singleTask 回到已有 AI 实例：无新入口参数时保持当前对话不中断，
    // 只刷新标签；带命令/项目/终端上下文才走入口分发
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        SharedPreferences sp = Store.sp();
        boolean hasEntry = intent.getStringExtra("name") != null
                || intent.getStringExtra("kind") != null
                || intent.getStringExtra("context") != null
                || intent.getStringExtra("prompt") != null
                || !"".equals(sp.getString("ai_open", ""))
                || !"".equals(sp.getString("ai_context", ""))
                || "1".equals(sp.getString("ai_from_terminal", ""));
        if (hasEntry) handleEntry();
        else { refreshLabels(); scrollBottom(); }
    }

    // ---------------- 入口分发 ----------------
    private void handleEntry() {
        Intent it = getIntent();
        String name = str(it.getStringExtra("name"));
        String kind = str(it.getStringExtra("kind"));
        String mode = str(it.getStringExtra("mode"));
        if (mode.isEmpty()) mode = str(it.getStringExtra("open"));
        String context = str(it.getStringExtra("context"));
        if (context.isEmpty()) context = str(it.getStringExtra("prompt"));
        String display = str(it.getStringExtra("display"));
        if (display.isEmpty()) display = str(it.getStringExtra("title"));

        SharedPreferences sp = Store.sp();
        String prefOpen = sp.getString("ai_open", "");
        String prefCtx = sp.getString("ai_context", "");
        boolean fromTerminal = "1".equals(sp.getString("ai_from_terminal", ""))
                || "1".equals(str(it.getStringExtra("ai_from_terminal")))
                || it.getBooleanExtra("from_terminal", false);
        openedFromTerminal = fromTerminal;
        if (!prefOpen.isEmpty() || !prefCtx.isEmpty() || fromTerminal) {
            sp.edit().putString("ai_open", "").putString("ai_context", "")
                    .putString("ai_from_terminal", "").apply();
        }
        if (context.isEmpty()) context = prefCtx == null ? "" : prefCtx;

        boolean terminalEntry = "terminal".equals(kind) || "terminal".equals(mode)
                || "terminal".equals(prefOpen) || fromTerminal;
        if (terminalEntry) {
            openTerminalSession();
            if (!context.trim().isEmpty()) {
                String d = display.isEmpty() ? "终端协助" : display;
                autoSend(context, d);
            }
            return;
        }
        if ("project".equals(kind) && !name.isEmpty()) {
            startFreshChat();
            analyzeProject(name);
            return;
        }
        if (!name.isEmpty() && context.isEmpty()) {
            // 命令详情入口
            startFreshChat();
            Cmd cmd = Data.BY_NAME.get(name);
            autoSend(cmdContext(name, cmd), "分析命令 " + name);
            return;
        }
        if (!context.trim().isEmpty()) {
            startFreshChat();
            autoSend(context, display.isEmpty()
                    ? firstLineShort(context) : display);
            return;
        }
        // 默认恢复上次会话（杀进程后回原会话），无则主聊天
        String lastId = Store.sp().getString("ai_current", "");
        if (lastId != null && !lastId.isEmpty() && !"main".equals(lastId)) {
            AiStore.Sess last = AiStore.find(AiStore.load(), lastId);
            if (last != null && !last.messages.isEmpty()) {
                loadSession(last);
                refreshLabels();
                return;
            }
        }
        AiStore.Sess main = AiStore.find(AiStore.load(), "main");
        if (main != null && !main.messages.isEmpty()) {
            loadSession(main);
        } else {
            current = new AiStore.Sess();
            current.id = "main";
            current.kind = "main";
            showEmptyChat();
        }
        refreshLabels();
    }

    private static String str(String s) { return s == null ? "" : s; }
    private static String firstLineShort(String s) {
        String first = s.split("\n", 2)[0].trim();
        return first.length() > 40 ? MdParse.cap(first, 40) + "…" : first;
    }

    private void resetSessionState() {
        usageTotalTokens = 0;
        lastUsageLabel = "";
        clearQuote();
        if (input != null) input.setText("");
        pendingPrompt = ""; pendingDisplay = "";
    }
    private void startFreshChat() {
        cancelStream(true);
        saveCurrentLocal();
        resetSessionState();
        current = new AiStore.Sess();
        current.id = "";
        current.kind = "chat";
        clearChatBox();
        hideQuick();
        refreshLabels();
    }

    private void openTerminalSession() {
        if (busy) { cancelStream(true); saveCurrentLocal(); }
        SharedPreferences sp = Store.sp();
        String id = sp.getString("ai_term_session_id", "");
        if (id == null || id.trim().isEmpty()) {
            id = AiStore.newTerminalId();
            sp.edit().putString("ai_term_session_id", id).apply();
        }
        AiStore.Sess sess = AiStore.find(AiStore.load(), id.trim());
        if (sess != null && !sess.messages.isEmpty()) {
            sess.kind = "terminal";
            loadSession(sess);
        } else {
            resetSessionState();
            current = new AiStore.Sess();
            current.id = id.trim();
            current.kind = "terminal";
            clearChatBox();
            hideQuick();
        }
        refreshLabels();
    }

    private String cmdContext(String name, Cmd cmd) {
        StringBuilder sb = new StringBuilder();
        sb.append("【分析命令 ").append(name).append("】\n");
        sb.append("请分析命令 ").append(name)
                .append("：用途、常用参数、一个可直接运行的例子、易错点，"
                        + "最后给一个可以在终端里练习的小任务。");
        if (cmd != null) {
            sb.append("\n以下是手册里的资料，结合它讲，不要编造参数：");
            if (!cmd.desc.isEmpty()) sb.append("\n简介：").append(cmd.desc);
            if (!cmd.cat.isEmpty()) sb.append("\n分类：").append(cmd.cat)
                    .append(" · ").append(cmd.level);
            if (!cmd.usage.isEmpty()) sb.append("\n用法：").append(cmd.usage);
            if (!cmd.syn.isEmpty()) {
                sb.append("\n常用参数：");
                for (String[] s : cmd.syn) {
                    sb.append("\n- ").append(s[0]);
                    if (!s[1].isEmpty()) sb.append("：").append(s[1]);
                }
            }
            if (!cmd.ex.isEmpty()) sb.append("\n示例：").append(cmd.ex);
            if (!cmd.scene.isEmpty()) sb.append("\n场景：").append(cmd.scene);
            if (!cmd.tip.isEmpty()) sb.append("\n小贴士：").append(cmd.tip);
            if (!cmd.warn.isEmpty()) sb.append("\n注意：").append(cmd.warn);
            if (!cmd.rel.isEmpty()) {
                sb.append("\n相关命令：");
                for (int i = 0; i < cmd.rel.size(); i++) {
                    if (i > 0) sb.append("、");
                    sb.append(cmd.rel.get(i));
                }
            }
        }
        return cap(sb.toString(), 7500);
    }

    // 项目教程入口只有标题：本地教程按标题匹配拼上下文
    private void analyzeProject(String title) {
        JSONObject p = LocalData.projectByTitle(this, title);
        autoSend(projectContext(title, p), "分析项目：" + title);
    }

    private String projectContext(String title, JSONObject p) {
        StringBuilder sb = new StringBuilder();
        sb.append("【分析项目：").append(title).append("】\n");
        sb.append("请分析项目教程《").append(title).append("》：这个项目要做什么、"
                + "关键步骤和每步的命令、容易出错的地方、做完怎么验证。");
        if (p != null) {
            sb.append("\n以下是教程资料，结合它讲：");
            String intro = p.optString("intro", "");
            if (!intro.isEmpty()) sb.append("\n简介：").append(intro);
            JSONArray goals = p.optJSONArray("goals");
            if (goals != null && goals.length() > 0) {
                sb.append("\n学习目标：");
                for (int i = 0; i < goals.length(); i++) {
                    sb.append("\n- ").append(goals.optString(i, ""));
                }
            }
            JSONArray steps = p.optJSONArray("steps");
            if (steps != null) {
                sb.append("\n步骤：");
                for (int i = 0; i < steps.length(); i++) {
                    JSONObject s = steps.optJSONObject(i);
                    if (s == null) {
                        sb.append("\n").append(i + 1).append(". ")
                                .append(steps.optString(i, ""));
                        continue;
                    }
                    sb.append("\n").append(i + 1).append(". ")
                            .append(s.optString("title", ""));
                    String desc = s.optString("desc", s.optString("body", ""));
                    if (!desc.isEmpty()) sb.append("：").append(desc);
                    String code = s.optString("code", "");
                    if (!code.isEmpty()) sb.append("\n命令：").append(code);
                    JSONArray cmds = s.optJSONArray("commands");
                    if (cmds != null) {
                        for (int j = 0; j < cmds.length(); j++) {
                            String c = cmds.optString(j, "");
                            if (c.isEmpty()) {
                                JSONObject co = cmds.optJSONObject(j);
                                if (co != null) c = co.optString("code",
                                        co.optString("cmd", ""));
                            }
                            if (!c.isEmpty()) sb.append("\n命令：").append(c);
                        }
                    }
                }
            }
            JSONArray rel = p.optJSONArray("related_commands");
            if (rel != null && rel.length() > 0) {
                sb.append("\n相关命令：");
                for (int i = 0; i < rel.length(); i++) {
                    if (i > 0) sb.append("、");
                    sb.append(rel.optString(i, ""));
                }
            }
            JSONArray errors = p.optJSONArray("common_errors");
            if (errors != null && errors.length() > 0) {
                sb.append("\n常见错误：");
                for (int i = 0; i < errors.length(); i++) {
                    JSONObject e = errors.optJSONObject(i);
                    if (e != null) {
                        sb.append("\n- ").append(e.optString("error", ""));
                        String fix = e.optString("fix", "");
                        if (!fix.isEmpty()) sb.append("（").append(fix).append("）");
                    } else {
                        sb.append("\n- ").append(errors.optString(i, ""));
                    }
                }
            }
        }
        return cap(sb.toString(), 7500);
    }

    private static String cap(String s, int max) {
        if (s.length() <= max) return s;
        int end = max;
        // 不切断代理对（emoji 等），避免截断处出现乱码方块
        if (end > 0 && Character.isHighSurrogate(s.charAt(end - 1))) end--;
        return s.substring(0, end);
    }

    // 响应/历史硬上限：防供应商异常长流把内存与渲染打爆（正常回复远达不到）
    private static final int MAX_ANSWER_CHARS = 200_000;
    private static final int MAX_REASONING_CHARS = 200_000;
    private static final int MAX_RAW_CHARS = 1_000_000;
    private static final int MAX_HISTORY_CHARS = 600_000;

    private void autoSend(String prompt, String display) {
        if (!AiConfig.configured(this)) {
            // 先把短标题气泡摆出来，配置回来自动发出
            addUserBubble(display);
            pendingPrompt = prompt;
            pendingDisplay = display;
            addConfigGuideBubble();
            return;
        }
        sendChat(prompt, display, false);
    }

    // ---------------- 会话展示 ----------------
    private void loadSession(AiStore.Sess sess) {
        cancelStream(true);
        resetTurnStats(); // 历史 token 行只读消息持久化值，不串轮
        current = sess;
        recoverDraft(sess); // 意外中断/杀进程的未完成轮次先恢复再渲染
        clearChatBox();
        loadMoreBtn = null;
        hideQuick();
        renderedFrom = roundStart(sess, sess.messages.size(), RENDER_ROUNDS);
        updateLoadMoreBtn();
        for (int i = renderedFrom; i < sess.messages.size(); i++) {
            renderMsg(sess.messages.get(i), -1, i);
        }
        refreshToolCards();
        prewarmEarlier(sess);
        Store.sp().edit().putString("ai_current", sess.id).apply();
        usageTotalTokens = Math.min(1_000_000_000L, Math.max(0L,
                    Store.sp().getLong("ai_usage_total_" + sess.id, 0)));
        lastUsageLabel = usageTotalTokens > 0
                ? "累计 " + usageTotalTokens + " tokens" : "";
        refreshLabels();
        scrollBottom();
    }

    // 从 endExclusive 往前数 rounds 个用户轮次的起始下标（上限 48 条防单轮工具刷屏）
    private static int roundStart(AiStore.Sess sess, int endExclusive, int rounds) {
        int users = 0;
        for (int i = endExclusive - 1; i >= 0; i--) {
            if ("user".equals(sess.messages.get(i).role)) {
                users++;
                if (users >= rounds) return Math.max(i, endExclusive - 48);
            }
        }
        return Math.max(0, endExclusive - 48);
    }

    private void renderMsg(AiStore.Msg m, int insertAt, int msgIndex) {
        if ("user".equals(m.role)) {
            addUserBubbleAt(m.bubbleText(), insertAt, msgIndex);
        } else if ("tool".equals(m.role)) {
            addToolCardAt(m.display.isEmpty() ? "工具结果" : m.display,
                    m.content, insertAt, msgIndex);
        } else if (!m.toolCalls.isEmpty()
                && stripOpener(Dev.stripToolCall(m.content)).trim().isEmpty()) {
            // 纯 tool_calls 的 assistant 消息不单独出气泡，工具卡在后
            if (!m.reasoning.isEmpty() && insertAt < 0)
                addThinkBox(m.reasoning, m.thinkMs, false);
            else if (!m.reasoning.isEmpty())
                addThinkBoxAt(m.reasoning, m.thinkMs, insertAt);
            if (m.interrupted && insertAt < 0) addInterruptedNote();
        } else {
            int at = insertAt;
            if (!m.reasoning.isEmpty() && insertAt < 0)
                addThinkBox(m.reasoning, m.thinkMs, false);
            else if (!m.reasoning.isEmpty()) {
                addThinkBoxAt(m.reasoning, m.thinkMs, insertAt);
                at = insertAt + 1; // 正文排在思考框之后
            }
            AiMarkdown.Parsed p = AiMarkdown.parseActions(
                    Dev.stripToolCall(m.content));
            String clean = stripOpener(p.clean);
            if (!clean.trim().isEmpty()
                    || (p.actions != null && !p.actions.isEmpty()))
                addAssistantBubbleAt(clean, p.actions, at, msgIndex);
            else if (m.interrupted) ensureTurn();
            if (m.interrupted && insertAt < 0) addInterruptedNote();
        }
    }

    // 后台预解析未渲染的更早消息，上滑 prepend 时命中 Markdown 缓存
    private void prewarmEarlier(AiStore.Sess sess) {
        if (renderedFrom <= 0) return;
        final List<String> texts = new ArrayList<>();
        for (int i = Math.max(0, renderedFrom - 48); i < renderedFrom; i++) {
            AiStore.Msg m = sess.messages.get(i);
            if ("assistant".equals(m.role)) texts.add(m.content);
        }
        if (texts.isEmpty()) return;
        new Thread(() -> {
            for (String t : texts) {
                AiMarkdown.prewarm(stripOpener(AiMarkdown.parseActions(
                        Dev.stripToolCall(t)).clean));
            }
        }, "ai-prewarm").start();
    }

    private void updateLoadMoreBtn() {
        if (renderedFrom > 0) {
            if (loadMoreBtn == null) {
                loadMoreBtn = Ui.tvb(this, "", 12.5f, Theme.primary);
                loadMoreBtn.setGravity(Gravity.CENTER);
                loadMoreBtn.setPadding(Ui.dp(12), Ui.dp(10), Ui.dp(12), Ui.dp(10));
                loadMoreBtn.setMinHeight(Ui.dp(40));
                loadMoreBtn.setBackground(Ui.btnBg(Theme.primarySoft, Ui.R_CHIP));
                loadMoreBtn.setOnClickListener(v -> loadEarlier());
            }
            loadMoreBtn.setText("加载更早的 " + renderedFrom + " 条消息");
            if (loadMoreBtn.getParent() != chatBox) {
                if (loadMoreBtn.getParent() != null) {
                    ((android.view.ViewGroup) loadMoreBtn.getParent())
                            .removeView(loadMoreBtn);
                }
                chatBox.addView(loadMoreBtn, 0, Ui.lpm(-1, -2, 0, 4, 0, 4));
            }
        } else if (loadMoreBtn != null && loadMoreBtn.getParent() == chatBox) {
            chatBox.removeView(loadMoreBtn);
        }
    }

    private void loadEarlier() {
        if (loadingEarlier || current == null || renderedFrom <= 0 || busy) return;
        loadingEarlier = true;
        int from = roundStart(current, renderedFrom, RENDER_ROUNDS);
        int oldHeight = chatBox.getHeight();
        int oldScroll = chatScroll.getScrollY();
        // 真 prepend：已有视图原样保留（折叠/展开状态、滚动锚点不丢），
        // 只把 [from, renderedFrom) 插到加载按钮之后；旧版全量重渲染
        // 长会话每次上滑都 O(n) 重建且手动展开的工具卡全被收起。
        int at = loadMoreBtn != null && loadMoreBtn.getParent() == chatBox ? 1 : 0;
        for (int i = from; i < renderedFrom; i++) {
            int before = chatBox.getChildCount();
            renderMsg(current.messages.get(i), at, i);
            at += chatBox.getChildCount() - before;
        }
        renderedFrom = from;
        updateLoadMoreBtn();
        refreshToolCards();
        prewarmEarlier(current);
        // 保持视觉位置：prepend 后按高度差补偿滚动
        chatBox.post(() -> {
            int delta = chatBox.getHeight() - oldHeight;
            if (delta > 0) chatScroll.scrollTo(0, oldScroll + delta);
            loadingEarlier = false;
        });
    }

    // 空会话直接干净：不放任何硬编码问候/开场气泡，只留快捷提问
    private void showEmptyChat() {
        clearChatBox();
        attachQuick();
    }

    private void attachQuick() {
        if (quickBox == null) {
            quickBox = Ui.vbox(this);
            String[][] quicks = {
                {"sparkle", "解释一下 ls -la 每一列是什么意思"},
                {"code", "帮我写一个批量改文件名的脚本"},
                {"shield", "chmod 755 和 777 有什么区别"},
                {"book", "给我一个一周学完常用命令的计划"},
            };
            for (String[] q : quicks) {
                LinearLayout card = Ui.hbox(this);
                card.setPadding(Ui.dp(4), Ui.dp(12), Ui.dp(4), Ui.dp(12));
                card.setBackground(Ui.flatBg());
                card.setClickable(true);
                FrameLayout disc = new FrameLayout(this);
                disc.setBackground(Ui.round(Theme.primarySoft, 8));
                IconView discIc = Ui.icon(this, q[0], Theme.primary, Ui.ICON);
                FrameLayout.LayoutParams discP =
                        new FrameLayout.LayoutParams(Ui.dp(Ui.ICON), Ui.dp(Ui.ICON));
                discP.gravity = Gravity.CENTER;
                disc.addView(discIc, discP);
                card.addView(disc, Ui.lp(Ui.dp(32), Ui.dp(32)));
                TextView t = Ui.tv(this, q[1], 13.5f, Theme.text);
                t.setSingleLine(true);
                t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                card.addView(t, Ui.lpmw(0, -2, 1, 12, 0, 0, 0));
                card.addView(Ui.icon(this, "chevR", Theme.hint, Ui.ICON_SM),
                        Ui.lp(Ui.dp(Ui.ICON_SM), Ui.dp(Ui.ICON_SM)));
                final String text = q[1];
                card.setOnClickListener(v -> sendChat(text, "", false));
                quickBox.addView(card, Ui.lp(-1, -2));
            }
        }
        if (quickBox.getParent() != null) {
            ((android.view.ViewGroup) quickBox.getParent()).removeView(quickBox);
        }
        quickBox.setVisibility(View.VISIBLE);
        chatBox.addView(quickBox, Ui.lpm(-1, -2, 0, 6, 0, 0));
        scrollBottom();
    }
    private void hideQuick() {
        if (quickBox != null) quickBox.setVisibility(View.GONE);
    }

    private void addUserBubble(String text) {
        // 发送时消息尚未入列，气泡下标即下一条消息位置
        addUserBubbleAt(text, -1, current == null ? -1 : current.messages.size());
    }

    private void addUserBubbleAt(String text, int insertAt, int msgIndex) {
        if (insertAt < 0) endTurn();
        LinearLayout row = Ui.hbox(this);
        row.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        TextView bubble = Ui.tv(this, text, 15.5f, Theme.onPrimary);
        Ui.lineHeight(bubble, 1.45f);
        bubble.setPadding(Ui.dp(16), Ui.dp(10), Ui.dp(16), Ui.dp(10));
        bubble.setTextIsSelectable(false);
        bubble.setHighlightColor(0x8C2470E0);
        // 深色 primary 是浅蓝 #7FB0FF，白字对比度仅 2.20；
        // 气泡用 gradA/gradB 深蓝渐变，白字两端都 >=4.5
        bubble.setBackground(Ui.grad(Theme.gradA, Theme.gradB, Ui.R_HERO));
        bubble.setMaxWidth((int) (getResources().getDisplayMetrics()
                .widthPixels * 0.82f));
        row.addView(bubble, Ui.lp(-2, -2));
        attachLongPressSheet(row, msgIndex, true, text);
        if (insertAt >= 0) chatBox.addView(row, insertAt, Ui.lpm(-1, -2, 0, 14, 0, 0));
        else { chatBox.addView(row, Ui.lpm(-1, -2, 0, 14, 0, 0)); scrollBottom(); }
    }

    // 工具卡：默认只展示最新 2 张完整卡，更早的就地收成一行，点开就地
    // 展开详情（信封原文可复制）。每张留在原位置，顺序与对话一致，
    // 不归到一团「更早N次」。
    private TextView addToolCardAt(String summary, int insertAt) {
        return addToolCardAt(summary, "", insertAt);
    }
    private TextView addToolCardAt(String summary, String detail, int insertAt) {
        return addToolCardAt(summary, detail, insertAt, -1);
    }
    private TextView addToolCardAt(String summary, String detail, int insertAt,
                                   int msgIndex) {
        LinearLayout card = Ui.vbox(this);
        card.setPadding(Ui.dp(4), Ui.dp(0), Ui.dp(4), Ui.dp(0));
        card.setMinimumHeight(Ui.dp(44));
        card.setBackground(null);
        LinearLayout row = Ui.hbox(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(Ui.icon(this, "sparkle", Theme.primary, 15),
                Ui.lp(Ui.dp(15), Ui.dp(15)));
        TextView t = Ui.tv(this, summary, 12.5f, Theme.sub);
        t.setSingleLine(true);
        Ui.ellipsize(t, 1);
        row.addView(t, Ui.lpmw(0, -2, 1, 8, 0, 0, 0));
        TextView chev = Ui.tvb(this, "展开", 12f, Theme.tipFg);
        chev.setGravity(Gravity.CENTER);
        chev.setMinHeight(Ui.dp(40));
        chev.setMinWidth(Ui.dp(40));
        row.addView(chev, Ui.lp(-2, -2));
        card.addView(row, Ui.lp(-1, -2));
        // 详情懒渲染：默认收起不填全文，长上下文打开不卡
        TextView body = Ui.mono(this, "", 12f, Theme.sub, false);
        body.setTextIsSelectable(true);
        body.setHighlightColor(0x8C2470E0);
        body.setTag("keepSelectable");
        body.setVisibility(View.GONE);
        // 展开详情扁平无卡面：左细线 + 小字，与正文区分
        body.setBackground(Ui.flatLeftBg(Theme.line));
        body.setPadding(Ui.dp(12), Ui.dp(6), Ui.dp(4), Ui.dp(6));
        card.addView(body, Ui.lpm(-1, -2, 4, 4, 0, 4));
        ToolCard tc = new ToolCard();
        tc.card = card;
        tc.body = body;
        tc.detail = detail == null ? "" : detail;
        tc.chev = chev;
        tc.summary = t;
        tc.seq = msgIndex >= 0 ? msgIndex : 1000000 + toolCards.size();
        card.setClickable(true);
        card.setOnClickListener(v -> {
            tc.expanded = !tc.expanded;
            tc.manual = tc.expanded;
            applyToolCard(tc, isLatestToolCard(tc));
        });
        card.setTag(body);
        card.setOnLongClickListener(v -> {
            String d = tc.detail;
            showMessageSheet(msgIndex, false, d.isEmpty() ? summary : d);
            return true;
        });
        if (insertAt >= 0) {
            chatBox.addView(card, insertAt, Ui.lpm(-1, -2, 0, 10, 0, 0));
        } else {
            // 工具卡进整轮容器（复制行之前），不拆开回复
            LinearLayout turn = ensureTurn();
            int at = turnInsertIndex();
            if (at >= 0) turn.addView(card, at, Ui.lpm(-1, -2, 0, 8, 0, 0));
            else turn.addView(card, Ui.lpm(-1, -2, 0, 8, 0, 0));
            scrollBottom();
        }
        toolCards.add(tc);
        registerFoldItem(card, true, t, 0);
        refreshToolCards();
        refreshFoldGroups();
        return t;
    }

    // 按在 chatBox 中的实际位置排序（prepend 更早消息时顺序仍对）
    private List<ToolCard> orderedToolCards() {
        List<ToolCard> list = new ArrayList<>(toolCards);
        list.sort((a, b) -> Integer.compare(a.seq, b.seq));
        return list;
    }

    private boolean isLatestToolCard(ToolCard tc) {
        List<ToolCard> list = orderedToolCards();
        int idx = list.indexOf(tc);
        return idx >= 0 && idx >= list.size() - TOOL_CARD_FULL;
    }

    // 最新 2 张完整展示，更早的收成一行；手动展开的保持展开
    private void refreshToolCards() {
        List<ToolCard> list = orderedToolCards();
        for (int i = 0; i < list.size(); i++) {
            ToolCard tc = list.get(i);
            boolean latest = i >= list.size() - TOOL_CARD_FULL;
            if (!latest && !tc.manual) tc.expanded = false;
            applyToolCard(tc, latest);
        }
    }

    private void applyToolCard(ToolCard tc, boolean latest) {
        // 全部紧凑一行（含最新 2 张）：无大卡面，点开就地展开详情
        if (tc.expanded && tc.body.getText().length() == 0
                && !tc.detail.isEmpty()) tc.body.setText(tc.detail);
        if (!tc.expanded) tc.body.setText("");
        tc.body.setVisibility(tc.expanded ? View.VISIBLE : View.GONE);
        tc.chev.setText(tc.expanded ? "收起" : "展开");
        tc.card.setPadding(Ui.dp(4), Ui.dp(0), Ui.dp(4), Ui.dp(0));
        tc.card.setMinimumHeight(Ui.dp(44));
        // 工具行扁平：展开也不加卡面背景，只靠左线详情区分
        tc.card.setBackground(null);
        if (tc.summary != null) {
            tc.summary.setTextSize(12f);
            tc.summary.setTextColor(latest ? Theme.text : Theme.sub);
        }
        LinearLayout.LayoutParams lp =
                (LinearLayout.LayoutParams) tc.card.getLayoutParams();
        if (lp != null) {
            lp.topMargin = Ui.dp(2);
            tc.card.setLayoutParams(lp);
        }
    }
    private void setToolCardDetail(TextView summaryTv, String detail) {
        android.view.ViewParent parent = summaryTv.getParent();
        if (parent instanceof LinearLayout) {
            android.view.ViewParent card = ((LinearLayout) parent).getParent();
            if (card instanceof LinearLayout
                    && ((LinearLayout) card).getTag() instanceof TextView) {
                for (ToolCard tc : toolCards) {
                    if (tc.card == card) {
                        tc.detail = detail == null ? "" : detail;
                        if (tc.expanded) tc.body.setText(tc.detail);
                    }
                }
            }
        }
    }

    // ---------- 连续折叠组 ----------
    private void registerFoldItem(View view, boolean tool, TextView summary,
                                  long thinkMs) {
        FoldItem it = new FoldItem();
        it.view = view;
        it.tool = tool;
        it.summary = summary;
        it.thinkMs = thinkMs;
        foldItems.put(view, it);
    }

    private boolean isFoldChild(View v) {
        return foldItems.containsKey(v) || foldGroups.containsKey(v);
    }

    // 扫描每个整轮容器：相邻工具卡/思考（中间无正文）>=2 合并一行
    private void refreshFoldGroups() {
        for (LinearLayout shell : new ArrayList<>(turnShells)) {
            if (shell.getParent() != chatBox) continue;
            int i = 0;
            while (i < shell.getChildCount()) {
                if (!isFoldChild(shell.getChildAt(i))) { i++; continue; }
                int j = i;
                List<View> run = new ArrayList<>();
                int total = 0;
                while (j < shell.getChildCount()
                        && isFoldChild(shell.getChildAt(j))) {
                    View v = shell.getChildAt(j);
                    run.add(v);
                    FoldGroup g = foldGroups.get(v);
                    total += g != null ? g.items.size() : 1;
                    j++;
                }
                if (total >= 2) {
                    mergeFoldRun(shell, i, run);
                    i++; // 组头一行，继续扫组后
                } else {
                    i = j;
                }
            }
        }
        updateFoldHeaders();
    }

    private void mergeFoldRun(LinearLayout shell, int at, List<View> run) {
        FoldGroup group = null;
        boolean expanded = false;
        List<FoldItem> items = new ArrayList<>();
        for (View v : run) {
            FoldGroup g = foldGroups.get(v);
            if (g != null) {
                if (group == null) group = g;
                expanded = expanded || g.expanded;
                items.addAll(g.items);
            } else {
                items.add(foldItems.get(v));
            }
        }
        if (group == null) {
            group = new FoldGroup();
            group.box = Ui.vbox(this);
            group.head = Ui.tv(this, "", 13f, Theme.sub);
            group.head.setMinHeight(Ui.dp(44));
            group.head.setGravity(Gravity.CENTER_VERTICAL);
            group.head.setPadding(Ui.dp(4), 0, Ui.dp(4), 0);
            group.head.setSingleLine(true);
            Ui.ellipsize(group.head, 1);
            group.body = Ui.vbox(this);
            group.body.setPadding(Ui.dp(14), 0, 0, 0);
            group.body.setVisibility(View.GONE);
            final FoldGroup fg = group;
            group.head.setOnClickListener(v -> {
                fg.expanded = !fg.expanded;
                fg.body.setVisibility(fg.expanded ? View.VISIBLE : View.GONE);
                updateFoldHeader(fg);
                if (fg.expanded) scrollBottom();
            });
            group.box.addView(group.head, Ui.lp(-1, Ui.dp(44)));
            group.box.addView(group.body, Ui.lp(-1, -2));
            foldGroups.put(group.box, group);
        }
        group.expanded = expanded;
        // 按原顺序把全部项移入组体（就地展开，不改变对话顺序）
        for (View v : run) {
            if (v != group.box && v.getParent() == shell) shell.removeView(v);
            FoldGroup old = foldGroups.get(v);
            if (old != null && old != group) foldGroups.remove(v);
        }
        for (FoldItem it : items) {
            if (it.view.getParent() != null)
                ((android.view.ViewGroup) it.view.getParent())
                        .removeView(it.view);
            it.group = group;
            group.body.addView(it.view, Ui.lpm(-1, -2, 0, 2, 0, 0));
        }
        group.items.clear();
        group.items.addAll(items);
        group.body.setVisibility(group.expanded ? View.VISIBLE : View.GONE);
        if (group.box.getParent() != shell || shell.indexOfChild(group.box) != at) {
            if (group.box.getParent() != null)
                ((android.view.ViewGroup) group.box.getParent())
                        .removeView(group.box);
            shell.addView(group.box, Math.min(at, shell.getChildCount()),
                    Ui.lpm(-1, -2, 0, 4, 0, 0));
        }
        updateFoldHeader(group);
    }

    private void updateFoldHeaders() {
        for (FoldGroup g : foldGroups.values()) updateFoldHeader(g);
    }

    private void updateFoldHeader(FoldGroup g) {
        if (g == null || g.head == null) return;
        int tools = 0, thinks = 0;
        long thinkMs = 0;
        String running = "";
        for (FoldItem it : g.items) {
            if (it.tool) {
                tools++;
                if (it.summary != null) {
                    String s = it.summary.getText().toString();
                    if (s.contains("运行中")) running = s;
                }
            } else {
                thinks++;
                thinkMs += it.thinkMs;
            }
        }
        StringBuilder sb = new StringBuilder(g.expanded ? "▾ " : "▸ ");
        if (tools > 0) sb.append(tools).append("次工具调用");
        if (thinks > 0) {
            if (tools > 0) sb.append(" · ");
            sb.append(busy && thinkHead != null ? "思考中 " : "已思考 ");
            sb.append(String.format(java.util.Locale.US, "%.1fs",
                    thinkMs / 1000.0));
        }
        if (!running.isEmpty()) sb.append(" · ").append(running);
        g.head.setText(sb.toString());
    }

    private LinearLayout assistantShellAt(int insertAt) {
        // 全宽正文：左右 16 由 chatBox 提供，这里不再叠加内边距
        LinearLayout bubble = Ui.vbox(this);
        bubble.setPadding(Ui.dp(4), Ui.dp(2), Ui.dp(4), Ui.dp(2));
        LinearLayout head = Ui.hbox(this);
        FrameLayout disc = new FrameLayout(this);
        disc.setBackground(Ui.grad(Theme.gradA, Theme.gradB, 13));
        IconView discIc = Ui.icon(this, "sparkle", Theme.onPrimary, 14);
        FrameLayout.LayoutParams discP =
                new FrameLayout.LayoutParams(Ui.dp(14), Ui.dp(14));
        discP.gravity = Gravity.CENTER;
        disc.addView(discIc, discP);
        head.addView(disc, Ui.lp(Ui.dp(26), Ui.dp(26)));
        head.addView(Ui.tvb(this, "AI 助手", 12.5f, Theme.sub),
                Ui.lpm(-2, -2, 8, 0, 0, 0));
        bubble.addView(head, Ui.lp(-1, -2));
        if (insertAt >= 0) chatBox.addView(bubble, insertAt, Ui.lpm(-1, -2, 0, 14, 0, 0));
        else chatBox.addView(bubble, Ui.lpm(-1, -2, 0, 14, 0, 0));
        turnShells.add(bubble);
        return bubble;
    }

    // AiMarkdown 正文默认 15sp/1.55 行距偏松；只在本页收紧正文到 1.45，
    // 代码块（等宽）和小字号表格/表头不碰，避免破坏其排版。
    private void tuneAiText(View v) {
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            float sp = t.getTextSize()
                    / getResources().getDisplayMetrics().scaledDensity;
            boolean mono = t.getTypeface() != null
                    && android.graphics.Typeface.MONOSPACE.equals(
                            t.getTypeface());
            if (!mono && sp >= 14.5f) Ui.lineHeight(t, 1.45f);
            return;
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                tuneAiText(g.getChildAt(i));
            }
        }
    }

    private LinearLayout addAssistantBubble(String text,
                                            List<AiMarkdown.Action> actions) {
        return addAssistantBubbleAt(text, actions, -1);
    }

    private LinearLayout addAssistantBubbleAt(String text,
                                              List<AiMarkdown.Action> actions,
                                              int insertAt) {
        return addAssistantBubbleAt(text, actions, insertAt, -1);
    }

    private LinearLayout addAssistantBubbleAt(String text,
                                              List<AiMarkdown.Action> actions,
                                              int insertAt, int msgIndex) {
        if (insertAt >= 0) {
            // prepend 更早消息：独立渲染，顺序由插入位置保证
            LinearLayout bubble = assistantShellAt(insertAt);
            LinearLayout content = Ui.vbox(this);
            AiMarkdown.render(this, content, text);
            tuneAiText(content);
            bubble.addView(content, Ui.lpm(-1, -2, 0, 8, 0, 0));
            attachLongPressSheet(content, msgIndex, false, text);
            if (actions != null && !actions.isEmpty()) addActionButtons(bubble, actions);
            bubble.addView(msgActionRow(msgIndex, false, text),
                    Ui.lpm(-1, -2, 0, 6, 0, 0));
            return bubble;
        }
        // 整轮一个回复：文字进同一容器，复制行移到末尾只出现一次
        LinearLayout bubble = ensureTurn();
        if (turnCopyRow != null && turnCopyRow.getParent() == bubble) {
            bubble.removeView(turnCopyRow);
            turnCopyRow = null;
        }
        LinearLayout content = Ui.vbox(this);
        AiMarkdown.render(this, content, text);
        tuneAiText(content);
        int insertContentAt = turnInsertIndex();
        if (insertContentAt >= 0) {
            bubble.addView(content, insertContentAt,
                    Ui.lpm(-1, -2, 0, 8, 0, 0));
        } else {
            bubble.addView(content, Ui.lpm(-1, -2, 0, 8, 0, 0));
        }
        attachLongPressSheet(content, msgIndex, false, text);
        if (bubble.getChildCount() > 0)
            attachLongPressSheet(bubble.getChildAt(0), msgIndex, false, text);
        if (actions != null && !actions.isEmpty()) addActionButtons(bubble, actions);
        moveTurnCopyRow(msgIndex, text);
        scrollBottom();
        return bubble;
    }

    // 消息底部操作行（对齐 YuPy）：复制 / 引用 / 整轮复制 / 更多
    private LinearLayout msgActionRow(int msgIndex, boolean isUser, String text) {
        LinearLayout row = Ui.hbox(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        String[][] items = {{"复制", "copy"}, {"引用", "quote"},
                {"整轮复制", "round"}, {"更多", "more"}};
        for (String[] it : items) {
            TextView b = Ui.tvb(this, it[0], 12f, Theme.sub);
            b.setGravity(Gravity.CENTER);
            b.setMinHeight(Ui.dp(40));
            b.setPadding(Ui.dp(10), Ui.dp(10), Ui.dp(10), Ui.dp(10));
            b.setBackground(Ui.btnBg(Theme.chip, Ui.R_CHIP));
            final String kind = it[1];
            b.setOnClickListener(v -> {
                if ("copy".equals(kind)) Ui.copy(this, text, "已复制");
                else if ("quote".equals(kind)) setQuote(text);
                else if ("round".equals(kind))
                    Ui.copy(this, copyRoundText(msgIndex, text), "整轮已复制");
                else showMessageSheet(msgIndex, isUser, text);
            });
            row.addView(b, Ui.lpm(-2, -2, 0, 0, 8, 0));
        }
        return row;
    }

    // 长按消息任意处开菜单；代码块 keepSelectable 保留原生选区
    private void attachLongPressSheet(View root, int msgIndex, boolean isUser,
                                      String copyText) {
        if (root == null || "keepSelectable".equals(root.getTag())) return;
        if (root instanceof TextView && !(root instanceof EditText)) {
            root.setLongClickable(true);
            root.setOnLongClickListener(v -> {
                showMessageSheet(msgIndex, isUser, copyText);
                return true;
            });
        }
        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++)
                attachLongPressSheet(g.getChildAt(i), msgIndex, isUser, copyText);
        }
    }

    private void showMessageSheet(int msgIndex, boolean isUser, String copyText) {
        String content = copyText == null ? "" : copyText;
        if (msgIndex >= 0 && current != null
                && msgIndex < current.messages.size()) {
            AiStore.Msg m = current.messages.get(msgIndex);
            if (!"tool".equals(m.role) && !m.content.isEmpty())
                content = "assistant".equals(m.role)
                        ? stripOpener(Dev.stripToolCall(m.content))
                        : Dev.stripToolCall(m.content);
        }
        final String text = content;
        LinearLayout body = Ui.vbox(this);
        body.addView(Ui.tvb(this, isUser ? "我的消息" : "AI 回复", 16f, Theme.text),
                Ui.lp(-1, -2));
        final android.app.Dialog[] holder = new android.app.Dialog[1];
        body.addView(drawerRow("copy", "复制", "复制这条消息全文", false, () -> {
            holder[0].dismiss(); Ui.copy(this, text, "已复制");
        }), Ui.lpm(-1, -2, 0, 12, 0, 0));
        body.addView(drawerRow("select", "选择文本", "拖动选区，只复制其中一段", false, () -> {
            holder[0].dismiss(); selectTextDialog(text);
        }), Ui.lpm(-1, -2, 0, 8, 0, 0));
        body.addView(drawerRow("quote", "引用回复", "引用这条消息继续追问", false, () -> {
            holder[0].dismiss(); setQuote(text);
        }), Ui.lpm(-1, -2, 0, 8, 0, 0));
        body.addView(drawerRow("copy", "复制整轮", "这轮提问和回复一起复制（Markdown）",
                false, () -> {
            holder[0].dismiss();
            Ui.copy(this, copyRoundText(msgIndex, text), "整轮已复制");
        }), Ui.lpm(-1, -2, 0, 8, 0, 0));
        body.addView(drawerRow("copy", "复制全部对话", "整个会话复制为 Markdown",
                false, () -> {
            holder[0].dismiss();
            Ui.copy(this, copyAllText(), "全部对话已复制");
        }), Ui.lpm(-1, -2, 0, 8, 0, 0));
        TextView cancel = Ui.ghostBtn(this, "取消");
        cancel.setOnClickListener(v -> holder[0].dismiss());
        body.addView(cancel, Ui.lpm(-1, Ui.dp(Ui.BTN_H), 0, 12, 0, 0));
        holder[0] = Ui.bottomSheet(this, body);
        holder[0].show();
    }

    private void selectTextDialog(String text) {
        LinearLayout body = Ui.vbox(this);
        body.addView(Ui.tvb(this, "选择文本", 16f, Theme.text), Ui.lp(-1, -2));
        body.addView(Ui.tv(this, "长按拖动选择，选区高亮后点「复制所选」",
                12.5f, Theme.sub), Ui.lpm(-1, -2, 0, 6, 0, 8));
        EditText et = new EditText(this);
        et.setText(text);
        et.setTextSize(14f);
        et.setTextColor(Theme.text);
        et.setHighlightColor(0x8C2470E0);
        et.setKeyListener(null);
        et.setTextIsSelectable(true);
        et.setBackground(Ui.roundStroke(Theme.surface, 10, Theme.line, 1));
        et.setPadding(Ui.dp(12), Ui.dp(10), Ui.dp(12), Ui.dp(10));
        et.setGravity(Gravity.TOP);
        ScrollView sc = new ScrollView(this);
        sc.addView(et, Ui.lp(-1, -2));
        body.addView(sc, Ui.lp(-1, Ui.dp(320)));
        final android.app.Dialog[] holder = new android.app.Dialog[1];
        LinearLayout row = Ui.hbox(this);
        TextView copySel = Ui.primaryBtn(this, "复制所选");
        copySel.setOnClickListener(v -> {
            int s = Math.max(0, et.getSelectionStart());
            int e = Math.max(s, et.getSelectionEnd());
            String sel = et.getText().toString().substring(s, e);
            Ui.copy(this, sel.isEmpty() ? text : sel,
                    sel.isEmpty() ? "未选择，已复制全部" : "所选已复制");
            holder[0].dismiss();
        });
        row.addView(copySel, Ui.lpmw(0, Ui.dp(Ui.BTN_H), 1, 0, 0, 8, 0));
        TextView copyAll = Ui.ghostBtn(this, "复制全部");
        copyAll.setOnClickListener(v -> {
            Ui.copy(this, text, "已复制"); holder[0].dismiss();
        });
        row.addView(copyAll, Ui.lpmw(0, Ui.dp(Ui.BTN_H), 1, 0, 0, 0, 0));
        body.addView(row, Ui.lpm(-1, -2, 0, 12, 0, 0));
        holder[0] = Ui.bottomSheet(this, body);
        holder[0].show();
        et.post(() -> { et.requestFocus(); et.selectAll(); });
    }

    private void setQuote(String text) {
        pendingQuote = text == null ? "" : text.trim();
        if (pendingQuote.length() > 2000)
            pendingQuote = MdParse.cap(pendingQuote, 2000);
        if (quoteBar != null) {
            String one = pendingQuote.replace("\n", " ");
            quoteTv.setText("引用：" + (one.length() > 80
                    ? MdParse.cap(one, 80) + "…" : one));
            quoteBar.setVisibility(View.VISIBLE);
        }
        if (input != null) input.requestFocus();
        Ui.toast(this, "已引用，输入问题后发送");
    }
    private void clearQuote() {
        pendingQuote = "";
        if (quoteBar != null) quoteBar.setVisibility(View.GONE);
    }

    private String msgMarkdown(AiStore.Msg m) {
        if ("user".equals(m.role)) return "## 用户\n\n" + m.content + "\n";
        if ("tool".equals(m.role))
            return "## 工具结果（" + (m.display.isEmpty() ? "tool" : m.display)
                    + "）\n\n```json\n" + m.content + "\n```\n";
        String c = stripOpener(Dev.stripToolCall(m.content));
        return c.trim().isEmpty() ? "" : "## AI 助手\n\n" + c + "\n";
    }

    // 整轮：本轮用户提问 + 其后全部回复/工具结果，直到下一轮提问
    private String copyRoundText(int msgIndex, String fallback) {
        if (current == null || msgIndex < 0
                || msgIndex >= current.messages.size())
            return fallback == null ? "" : fallback;
        int start = msgIndex;
        while (start > 0 && !"user".equals(current.messages.get(start).role))
            start--;
        int end = start + 1;
        while (end < current.messages.size()
                && !"user".equals(current.messages.get(end).role)) end++;
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < end; i++) {
            String part = msgMarkdown(current.messages.get(i));
            if (!part.isEmpty()) sb.append(part).append("\n");
        }
        return sb.toString().trim();
    }

    private String copyAllText() {
        if (current == null || current.messages.isEmpty())
            return "（暂无对话）";
        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(AiStore.titleOf(current)).append("\n\n");
        for (AiStore.Msg m : current.messages) {
            String part = msgMarkdown(m);
            if (!part.isEmpty()) sb.append(part).append("\n");
        }
        return sb.toString().trim();
    }

    private void addActionButtons(LinearLayout bubble,
                                  List<AiMarkdown.Action> actions) {
        HorizontalScrollView scroller = new HorizontalScrollView(this);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setClipToPadding(false);
        LinearLayout row = Ui.hbox(this);
        row.setPadding(0, Ui.dp(2), Ui.dp(2), Ui.dp(2));
        for (AiMarkdown.Action a : actions) {
            TextView btn = Ui.chipBtn(this, a.label(), true);
            btn.setTextSize(12.5f);
            btn.setOnClickListener(v -> runAction(a));
            row.addView(btn, Ui.lpm(-2, Ui.dp(Ui.CHIP_H), 0, 0, 8, 0));
        }
        scroller.addView(row, Ui.lp(-2, -2));
        int at = bubble == turnBox ? turnInsertIndex() : -1;
        if (at >= 0) {
            bubble.addView(scroller, at, Ui.lpm(-1, -2, 0, 10, 0, 0));
        } else {
            bubble.addView(scroller, Ui.lpm(-1, -2, 0, 10, 0, 0));
        }
    }

    private void runAction(AiMarkdown.Action a) {
        saveCurrentLocal();
        if ("cmd".equals(a.kind)) {
            if (Data.loaded && !Data.BY_NAME.containsKey(a.arg)) {
                Ui.toast(this, "命令库里还没有 " + a.arg);
                return;
            }
            // 已有详情页在栈里就提到 AI 之上复用（onNewIntent 换命令），
            // 没有才新建；AI 实例始终在下面，返回对话不中断
            Intent i = new Intent(this, CommandDetailActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            i.putExtra("name", a.arg);
            startActivity(i);
        } else if ("page".equals(a.kind) && "main".equals(a.arg)) {
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(i);
        } else if (openedFromTerminal) {
            // AI 是从终端打开的：终端就在栈下层。写预填后直接 finish
            // 回到原来那个终端会话插入（onResume 消费 term_prefill），
            // 绝不 startActivity 新开终端、不丢会话屏幕。
            if ("term".equals(a.kind)) {
                SharedPreferences.Editor e = Store.sp().edit();
                e.putString("term_prefill", a.arg);
                e.putString("term_prefill_run", "0");
                e.commit();
            }
            finish();
        } else {
            // page:terminal 或 term:预填（只预填，不自动执行）。
            // REORDER_TO_FRONT：已有终端提到 AI 之上复用（屏幕/会话保留，
            // 预填走 onNewIntent 消费），没有才新建；AI 不被弹掉，
            // 终端返回直接回 AI 对话不中断。
            Intent i = new Intent(this, TerminalActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            if ("term".equals(a.kind)) {
                i.putExtra("prefill", a.arg);
                SharedPreferences.Editor e = Store.sp().edit();
                e.putString("term_prefill", a.arg);
                e.putString("term_prefill_run", "0");
                e.apply();
            }
            startActivity(i);
        }
    }

    private void addConfigGuideBubble() {
        LinearLayout bubble = addAssistantBubble(
                "AI 助手还没配置。选一个供应商、填 Key 和模型就能聊，Key 只加密存本机。", null);
        TextView btn = Ui.primaryBtn(this, "去配置 AI");
        btn.setOnClickListener(v -> open(AiSettingsActivity.class));
        bubble.addView(btn, Ui.lpm(-1, Ui.dp(Ui.BTN_H), 0, 12, 0, 0));
        scrollBottom();
    }

    // ---------------- 发送与流式 ----------------
    private void sendChat(String text, String display, boolean alreadyBubbled) {
        if (busy) { Ui.toast(this, "等上一条回复完再发"); return; }
        String userText = text == null ? "" : text.trim();
        if (userText.isEmpty()) return;
        if (userText.length() > 7500) {
            Ui.toast(this, "这条太长了，分段发给我吧");
            return;
        }
        hideQuick();
        // 工具只授权给本轮明确要求；AI 是否调用由它按提示词决定，
        // 本地不再关键词直接跑完贴报告。
        toolAuthText = userText;
        toolRounds = 0;
        resetTurnStats();
        lastCallSig = ""; sameCallCount = 0;
        if (!AiConfig.configured(this)) {
            if (!alreadyBubbled) {
                addUserBubble(display == null || display.isEmpty()
                        ? userText : display);
            }
            pendingPrompt = userText;
            pendingDisplay = display == null ? "" : display;
            addConfigGuideBubble();
            return;
        }
        if (current.id.isEmpty()) current.id = AiStore.newChatId();
        if (!alreadyBubbled) {
            addUserBubble(display == null || display.isEmpty()
                    ? userText : display);
            current.messages.add(new AiStore.Msg("user", userText,
                    display == null ? "" : display));
        } else if (current.messages.isEmpty()
                || !"user".equals(current.messages.get(
                        current.messages.size() - 1).role)
                || !userText.equals(current.messages.get(
                        current.messages.size() - 1).content)) {
            current.messages.add(new AiStore.Msg("user", userText,
                    display == null ? "" : display));
        }
        AiStore.unmarkDeleted(current.id);
        saveCurrentLocal();
        startRequest();
    }

    private void retryLast() {
        if (busy || current.messages.isEmpty()) return;
        if (!AiConfig.configured(this)) { addConfigGuideBubble(); return; }
        hideQuick();
        for (int i = current.messages.size() - 1; i >= 0; i--) {
            if ("user".equals(current.messages.get(i).role)) {
                toolAuthText = current.messages.get(i).content;
                break;
            }
        }
        toolRounds = 0;
        lastCallSig = ""; sameCallCount = 0;
        resetTurnStats();
        startRequest();
    }

    private JSONArray buildRequestMessages() {
        JSONArray msgs = new JSONArray();
        try {
            JSONObject sys = new JSONObject();
            sys.put("role", "system");
            AiConfig.Assistant asst = AiConfig.currentAssistant(this);
            sys.put("content", SYSTEM_PROMPT
                    + (asst == null || asst.prompt.isEmpty() ? ""
                            : "\n【当前助手：" + asst.name + "】" + asst.prompt)
                    + Dev.systemExtra());
            msgs.put(sys);
            // 直连供应商：可选扩展协议已拼进 system（Dev.systemExtra，开源版为空），
            // tools 定义随请求下发，模型原生 tool_calls 调用。
            int keep = AiConfig.contextKeep(this);
            int from = keep <= 0 ? 0
                    : Math.max(0, current.messages.size() - keep);
            List<AiStore.Msg> tail =
                    new ArrayList<>(current.messages.subList(from,
                            current.messages.size()));
            // 选了条数按 28000 字符压缩；默认不限条数，但总字符有硬顶
            // MAX_HISTORY_CHARS（防超长会话请求体无界膨胀）；截断口径
            // 在 AiCfg.contextDrop（纯逻辑单测，含孤儿 tool 头部清理）
            int[] lens = new int[tail.size()];
            String[] roles = new String[tail.size()];
            for (int i = 0; i < tail.size(); i++) {
                lens[i] = tail.get(i).content.length();
                roles[i] = tail.get(i).role;
            }
            int drop = AiCfg.contextDrop(lens, roles,
                    SYSTEM_PROMPT.length(), keep > 0 ? 28000 : MAX_HISTORY_CHARS);
            if (drop > 0) tail = new ArrayList<>(tail.subList(drop, tail.size()));
            for (int ti = 0; ti < tail.size(); ti++) {
                AiStore.Msg m = tail.get(ti);
                JSONObject o = new JSONObject();
                if ("tool".equals(m.role) && Dev.DEV) {
                    // 工具结果：role=tool + tool_call_id 回喂
                    o.put("role", "tool");
                    o.put("tool_call_id", m.toolCallId.isEmpty()
                            ? "call_marker" : m.toolCallId);
                    o.put("content", cap(m.content, 7500));
                } else if ("tool".equals(m.role)) {
                    continue; // 客户端不回喂旧工具消息（迁移后本不应存在）
                } else {
                    o.put("role", m.role);
                    String content = cap("assistant".equals(m.role)
                            ? stripOpener(Dev.stripToolCall(m.content))
                            : Dev.stripToolCall(m.content), 7500);
                    // 孤儿 tool_calls（中断/截断丢了 tool 结果）不下发，
                    // 否则供应商整轮拒绝；正文空时给中断占位
                    boolean callsOk = Dev.DEV && "assistant".equals(m.role)
                            && !m.toolCalls.isEmpty()
                            && toolCallsComplete(tail, ti);
                    if (content.trim().isEmpty() && !callsOk
                            && "assistant".equals(m.role))
                        content = "（上一轮生成中断）";
                    o.put("content", content);
                    if (callsOk) {
                        o.put("tool_calls", new JSONArray(m.toolCalls));
                    }
                }
                msgs.put(o);
            }
        } catch (Exception ignored) {}
        return msgs;
    }

    // assistant 的每个 tool_call 在其后都有对应 role=tool 结果才完整
    private static boolean toolCallsComplete(List<AiStore.Msg> tail, int at) {
        try {
            JSONArray calls = new JSONArray(tail.get(at).toolCalls);
            java.util.Set<String> done = new java.util.HashSet<>();
            for (int j = at + 1; j < tail.size(); j++) {
                AiStore.Msg t = tail.get(j);
                if ("tool".equals(t.role)) done.add(t.toolCallId);
                else break;
            }
            for (int k = 0; k < calls.length(); k++) {
                JSONObject tc = calls.optJSONObject(k);
                if (tc == null) return false;
                if (!done.contains(tc.optString("id", "call_" + k)))
                    return false;
            }
            return calls.length() > 0;
        } catch (Exception e) { return false; }
    }

    private void startRequest() {
        turnGenerating = true;
        busy = true;
        turnSteps++; // 每发一次模型请求算一步
        reqActive = true;
        reqStartAt = System.currentTimeMillis();
        reqFirstTokenAt = 0;
        reqPrompt = 0; reqCompletion = 0; reqTotal = 0;
        reqCached = -1; reqUsageKnown = false;
        ensureTurnStatsView();
        startStatsTick();
        setSendState(true);
        showLoading();
        draftState = "waiting";
        draftTool = "";
        saveDraftNow(); // 等待首 token 时被杀也可恢复
        final int gen = ++chatGen;
        final String body;
        try {
            AiConfig.Provider provider = AiConfig.activeProvider(this);
            String problem = provider == null ? "还没配置供应商"
                    : AiConfig.baseProblem(provider.baseUrl,
                            AiConfig.apiKey(this, provider.id));
            if (!problem.isEmpty()) {
                onStreamError(gen, problem);
                return;
            }
            JSONObject b = new JSONObject();
            b.put("model", AiConfig.activeModel(this, provider));
            b.put("messages", buildRequestMessages());
            b.put("stream", true);
            float temp = AiConfig.temperature(this);
            if (temp >= 0) b.put("temperature", (double) temp);
            JSONObject so = new JSONObject();
            so.put("include_usage", true);
            b.put("stream_options", so);
            Dev.addRequestExtras(b);
            body = b.toString();
        } catch (Exception e) {
            onStreamError(gen, "请求组装失败，再试一次");
            return;
        }
        new Thread(() -> streamWorker(gen, body), "ai-stream").start();
    }

    // SSE：直连供应商 POST {base}/chat/completions，OpenAI 流式格式
    // UnknownHost（DNS 解析失败）自动重试，最多 3 次尝试，收到内容后不再重试。
    private void streamWorker(int gen, String body) {
        StringBuilder answer = new StringBuilder();
        StringBuilder reasoning = new StringBuilder();
        // tool_calls 分片拼接：index -> [id, name, arguments]
        java.util.TreeMap<Integer, String[]> callParts = new java.util.TreeMap<>();
        StringBuilder usageJson = new StringBuilder();
        boolean[] truncated = {false};
        long[] lastUiPost = {0L};
        String streamErr = "";
        int http = 0;
        Exception failure = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            failure = null;
            HttpURLConnection conn = null;
            try {
                AiConfig.Provider provider = AiConfig.activeProvider(this);
                if (provider == null) throw new java.io.IOException("no provider");
                conn = (HttpURLConnection) new URL(
                        AiConfig.normalizeBase(provider.baseUrl) + "/chat/completions")
                        .openConnection();
                activeConn = conn;
                conn.setRequestMethod("POST");
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(180000);
                conn.setDoOutput(true);
                conn.setDoInput(true);
                conn.setRequestProperty("Content-Type",
                        "application/json; charset=utf-8");
                conn.setRequestProperty("Accept", "text/event-stream");
                String key = AiConfig.apiKey(this, provider.id);
                if (!key.isEmpty()) {
                    conn.setRequestProperty("Authorization", "Bearer " + key);
                }
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                conn.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(bytes);
                }
                http = conn.getResponseCode();
                InputStream in = (http >= 200 && http < 300)
                        ? conn.getInputStream() : conn.getErrorStream();
                StringBuilder raw = new StringBuilder();
                String retryAfter = conn.getHeaderField("Retry-After");
                if (in != null) {
                    try (BufferedReader r = new BufferedReader(
                            new InputStreamReader(in, StandardCharsets.UTF_8))) {
                        AiStream.SseReader sse = new AiStream.SseReader(r, raw, MAX_RAW_CHARS);
                        String data;
                        while ((data = sse.next()) != null) {
                            if (gen != chatGen) return;
                            if (data.isEmpty()
                                    || "[DONE]".equals(data)) continue;
                            try {
                                JSONObject o = new JSONObject(data);
                                String delta = o.optString("delta", "");
                                JSONArray choices = o.optJSONArray("choices");
                                if (choices != null && choices.length() > 0) {
                                    JSONObject c0 = choices.optJSONObject(0);
                                    JSONObject d = c0 == null ? null
                                            : c0.optJSONObject("delta");
                                    if (d == null && c0 != null) {
                                        d = c0.optJSONObject("message");
                                    }
                                    if (d != null) {
                                        String rd = d.optString("reasoning_content", "");
                                        if (reqFirstTokenAt == 0 && (!rd.isEmpty()
                                                || !d.optString("content", "").isEmpty()
                                                || d.optJSONArray("tool_calls") != null)) {
                                            reqFirstTokenAt = System.currentTimeMillis();
                                        }
                                        if (rd.isEmpty()) rd = d.optString("reasoning", "");
                                        if (!rd.isEmpty()
                                                && reasoning.length() < MAX_REASONING_CHARS) {
                                            reasoning.append(cap(rd,
                                                    MAX_REASONING_CHARS - reasoning.length()));
                                            long nowR = System.currentTimeMillis();
                                            if (nowR - lastUiPost[0] < 60) {
                                                // 节流：思考流高频小片不逐片刷 UI
                                            } else {
                                            lastUiPost[0] = nowR;
                                            final String rs = reasoning.toString();
                                            handler.post(() -> {
                                                if (gen == chatGen && thinkBody != null) {
                                                    thinkText.setLength(0);
                                                    thinkText.append(rs);
                                                    thinkBody.setText(rs);
                                                    maybeSaveDraft();
                                                    if (thinkExpanded)
                                                        thinkBody.setVisibility(View.VISIBLE);
                                                        Ui.fadeIn(thinkBody);
                                                }
                                            });
                                            }
                                        }
                                        if (delta.isEmpty()) {
                                            delta = d.optString("content", "");
                                        }
                                        JSONArray tcs = d.optJSONArray("tool_calls");
                                        if (Dev.DEV && tcs != null) {
                                            AiStream.mergeToolCallParts(callParts, tcs);
                                        }
                                    }
                                }
                                if (!delta.isEmpty()) {
                                    if (answer.length() + delta.length() > MAX_ANSWER_CHARS) {
                                        answer.append(cap(delta,
                                                MAX_ANSWER_CHARS - answer.length()));
                                        truncated[0] = true;
                                    } else {
                                        answer.append(delta);
                                    }
                                    // 节流快照：逐 token 全量 toString+post 是 O(n^2)，
                                    // 60ms 合并一次，收尾由 onStreamDone 给全文
                                    long nowA = System.currentTimeMillis();
                                    if (truncated[0] || nowA - lastUiPost[0] >= 60) {
                                        lastUiPost[0] = nowA;
                                        final String snapshot = answer.toString();
                                        handler.post(() -> onStreamDelta(gen, snapshot));
                                    }
                                    if (truncated[0]) break;
                                }
                                JSONArray tcs = o.optJSONArray("tool_calls");
                                if (Dev.DEV && tcs != null) AiStream.mergeToolCallParts(callParts, tcs);
                                JSONObject usage = o.optJSONObject("usage");
                                if (usage == null) {
                                    JSONObject msgObj = o.optJSONObject("message");
                                    if (msgObj != null) {
                                        usage = msgObj.optJSONObject("usage");
                                    }
                                }
                                if (usage != null) {
                                    usageJson.setLength(0);
                                    usageJson.append(usage.toString());
                                    final String uSnap = usage.toString();
                                    handler.post(() ->
                                            onUsageChunk(gen, uSnap));
                                }
                                Object err = o.opt("error");
                                if (err instanceof JSONObject) {
                                    streamErr = ((JSONObject) err)
                                            .optString("message", "");
                                } else if (err instanceof String
                                        && !((String) err).isEmpty()) {
                                    streamErr = (String) err;
                                }
                            } catch (Exception ignored) {}
                        }
                    }
                }
                if (answer.length() == 0 && streamErr.isEmpty()
                        && callParts.isEmpty()) {
                    // 非 SSE 的 JSON 响应兜底（错误信封 / stream=false 形态）
                    try {
                        JSONObject obj = new JSONObject(raw.toString().trim());
                        JSONArray choices = obj.optJSONArray("choices");
                        if (choices != null && choices.length() > 0) {
                            JSONObject c0 = choices.optJSONObject(0);
                            JSONObject m = c0 == null ? null
                                    : c0.optJSONObject("message");
                            if (m != null) {
                                String content = m.optString("content", "");
                                if (!content.isEmpty()) {
                                    if (content.length() > MAX_ANSWER_CHARS) truncated[0] = true;
                                    answer.append(cap(content, MAX_ANSWER_CHARS));
                                }
                                JSONArray tcs = m.optJSONArray("tool_calls");
                                if (Dev.DEV && tcs != null) AiStream.mergeToolCallParts(callParts, tcs);
                            }
                        }
                        JSONObject usage = obj.optJSONObject("usage");
                        if (usage != null) {
                            usageJson.setLength(0);
                            usageJson.append(usage.toString());
                        }
                        JSONObject err = obj.optJSONObject("error");
                        if (err != null && answer.length() == 0) {
                            streamErr = err.optString("message", "");
                        }
                    } catch (Exception ignored) {}
                }
                // 429/503 且还没收到任何内容：按 Retry-After（封顶 20s）
                // 或退避重试；已收到部分回复绝不重试，防重复拼接
                if ((http == 429 || http == 503) && answer.length() == 0
                        && reasoning.length() == 0 && callParts.isEmpty()
                        && attempt < 3 && gen == chatGen) {
                    long wait = AiStream.retryWaitMs(retryAfter, attempt);
                    streamErr = "";
                    http = 0;
                    try { Thread.sleep(wait); }
                    catch (InterruptedException ie) { return; }
                    continue;
                }
                break; // 拿到 HTTP 响应即结束重试
            } catch (UnknownHostException e) {
                failure = e;
                if (answer.length() > 0 || attempt >= 3 || gen != chatGen) break;
                try { Thread.sleep(attempt == 1 ? 800 : 1600); }
                catch (InterruptedException ie) { return; }
            } catch (Exception e) {
                failure = e;
                break;
            } finally {
                if (conn != null) conn.disconnect();
                if (activeConn == conn) activeConn = null;
            }
        }
        if (gen != chatGen) return;
        final String finalAnswer = truncated[0]
                ? answer.toString() + "\n\n（回复过长，已截断显示）"
                : answer.toString();
        final String finalReasoning = reasoning.toString();
        final String finalCalls = AiStream.toolCallsJson(callParts);
        final String finalUsage = usageJson.toString();
        final String finalErr = streamErr;
        final int finalHttp = http;
        final Exception finalFailure = failure;
        handler.post(() -> {
            if (gen != chatGen) return;
            if (!finalAnswer.trim().isEmpty() || !finalCalls.isEmpty()) {
                onStreamDone(gen, finalAnswer,
                        finalErr.isEmpty() && finalFailure == null && !truncated[0],
                        finalCalls, finalUsage, finalReasoning);
            } else if (finalHttp == 401 || finalHttp == 403) {
                onStreamError(gen, "Key 无效或无权限，去 AI 配置检查一下");
            } else if (!finalErr.isEmpty()) {
                onStreamError(gen, AiStream.humanError(finalErr, finalHttp));
            } else if (finalFailure instanceof UnknownHostException) {
                onStreamError(gen, "网络解析失败，检查网络后重试");
            } else if (finalFailure instanceof SocketTimeoutException) {
                onStreamError(gen, "等太久没收到回复，检查网络后再试");
            } else if (finalFailure != null) {
                onStreamError(gen, "网络连接失败，检查网络后重试");
            } else if (finalHttp == 429) {
                onStreamError(gen, "问得太频繁了，稍等一会儿再试");
            } else if (finalHttp == 503) {
                onStreamError(gen, "供应商暂时不可用，稍后再试");
            } else if (finalHttp < 200 || finalHttp >= 300) {
                onStreamError(gen, "供应商返回错误（HTTP " + finalHttp + "），检查 AI 配置后再试");
            } else {
                onStreamError(gen, "供应商没有返回内容，检查模型配置后再试");
            }
        });
    }

    private void onUsageChunk(int gen, String usageJson) {
        if (gen != chatGen || !reqActive) return;
        long[] v = new long[4];
        if (!AiStream.parseUsage(usageJson, v)) return;
        reqPrompt = v[0]; reqCompletion = v[1];
        reqTotal = v[2]; reqCached = v[3];
        reqUsageKnown = true;
        updateTurnStatsView();
    }
    // 一次请求结束（完成/出错/停止）：时长与 usage 并入本轮合计，只算一次
    private void commitRequestUsage(String finalUsageJson) {
        if (!reqActive) return;
        long[] v = new long[4];
        if (AiStream.parseUsage(finalUsageJson, v)) {
            reqPrompt = v[0]; reqCompletion = v[1];
            reqTotal = v[2]; reqCached = v[3];
            reqUsageKnown = true;
        }
        // 生成时长从首 token 起算；无流式 token 才回退请求起点
        turnGenMs += Math.max(0, System.currentTimeMillis()
                - (reqFirstTokenAt > 0 ? reqFirstTokenAt : reqStartAt));
        if (reqUsageKnown) {
            turnCompletion += reqCompletion;
            turnLastPrompt = reqPrompt;
            turnLastCached = reqCached;
            turnUsageKnown = true;
            if (reqTotal > 0) {
                usageTotalTokens += reqTotal;
                if (current != null && !current.id.isEmpty()) {
                    Store.sp().edit().putLong(
                            "ai_usage_total_" + current.id,
                            usageTotalTokens).commit();
                }
            }
            lastUsageLabel = "累计 " + usageTotalTokens + " tokens";
        } else {
            lastUsageLabel = usageTotalTokens > 0
                    ? "累计 " + usageTotalTokens + " tokens · 本轮未返回"
                    : "tokens 未返回";
        }
        reqActive = false;
        updateTurnStatsView();
    }

    private void onStreamDelta(int gen, String snapshot) {
        if (gen != chatGen || !busy) return;
        streamText = snapshot;
        draftState = "streaming";
        maybeSaveDraft(); // 实时落盘 partial
        long now = System.currentTimeMillis();
        long wait = 120 - (now - lastRenderAt); // 防抖：最多约 120ms 渲染一次，长回复少重排
        if (wait <= 0) {
            renderStream();
        } else if (pendingRender == null) {
            pendingRender = () -> {
                pendingRender = null;
                if (gen == chatGen && busy) renderStream();
            };
            handler.postDelayed(pendingRender, wait);
        }
    }

    private void renderStream() {
        lastRenderAt = System.currentTimeMillis();
        if (streamRow == null) {
            hideLoading();
            LinearLayout bubble = ensureTurn();
            if (turnCopyRow != null && turnCopyRow.getParent() == bubble) {
                bubble.removeView(turnCopyRow);
                turnCopyRow = null;
            }
            streamContent = Ui.vbox(this);
            int at = turnInsertIndex();
            if (at >= 0) {
                bubble.addView(streamContent, at, Ui.lpm(-1, -2, 0, 8, 0, 0));
            } else {
                bubble.addView(streamContent, Ui.lpm(-1, -2, 0, 8, 0, 0));
            }
            streamRow = streamContent;
        }
        String clean = stripOpener(AiMarkdown.parseActions(
                AiMarkdown.hidePartialMarker(streamText)).clean);
        AiMarkdown.renderStream(this, streamContent,
                clean.isEmpty() ? "…" : clean + " ▍", streamMdState);
        tuneAiText(streamContent);
        scrollBottom();
    }

    private void clearStreamRow() {
        if (pendingRender != null) {
            handler.removeCallbacks(pendingRender);
            pendingRender = null;
        }
        if (streamRow != null && streamRow.getParent() != null) {
            ((android.view.ViewGroup) streamRow.getParent()).removeView(streamRow);
        }
        streamRow = null;
        streamContent = null;
        streamText = "";
        streamMdState.blocks = null;
    }

    private void onStreamDone(int gen, String text, boolean complete,
                              String toolCallsJson, String usageJson,
                              String reasoning) {
        final long thinkMs = thinkStartAt > 0
                ? System.currentTimeMillis() - thinkStartAt : 0;
        if (gen != chatGen) return;
        hideLoading();
        clearStreamRow();
        busy = false;
        setSendState(false);
        commitRequestUsage(usageJson);
        String noTool = Dev.stripToolCall(text);
        AiMarkdown.Parsed p = AiMarkdown.parseActions(noTool);
        String clean = stripOpener(p.clean.isEmpty() ? noTool : p.clean);

        // 1) 原生 tool_calls 优先
        JSONArray calls = null;
        try {
            if (Dev.DEV && toolCallsJson != null && !toolCallsJson.isEmpty())
                calls = new JSONArray(toolCallsJson);
        } catch (Exception ignored) {}
        if (complete && toolRounds < 12 && calls != null && calls.length() > 0) { // 截断不执行工具，轮次上限12防烧额度
            // 授权门逐个过滤：未授权的静默剥离不执行，已授权的照常跑，
            // 不整批拦下（平常问题禁止跑工具，明确要求才放行）
            JSONArray authCalls = new JSONArray();
            StringBuilder sig = new StringBuilder();
            for (int i = 0; i < calls.length(); i++) {
                JSONObject fn = calls.optJSONObject(i) == null ? null
                        : calls.optJSONObject(i).optJSONObject("function");
                String nm = fn == null ? "" : fn.optString("name", "");
                if (!Dev.toolAuthorized(toolAuthText, nm)) continue;
                authCalls.put(calls.optJSONObject(i));
                sig.append(nm).append('(')
                        .append(fn == null ? "" : fn.optString("arguments", ""))
                        .append(");");
            }
            if (authCalls.length() > 0) {
                calls = authCalls;
                if (sig.toString().equals(lastCallSig)) sameCallCount++;
                else { lastCallSig = sig.toString(); sameCallCount = 1; }
                if (sameCallCount >= 3) {
                    // 连续 3 次相同调用才暂停（无限轮的唯一刹车）
                    AiStore.Msg pauseMsg = new AiStore.Msg("assistant",
                            "工具连续 3 次相同调用，已暂停，避免空转。"
                            + "换个说法或手动切页后再让我继续。", "");
                    attachTurnStats(pauseMsg);
                    current.messages.add(pauseMsg);
                    saveCurrentLocal();
                    clearDraft();
                                addAssistantBubble("工具连续 3 次相同调用，已暂停，避免空转。"
                            + "换个说法或手动切页后再让我继续。", null);
                    finishTurnCopyRow();
                    refreshLabels();
                    return;
                }
                AiStore.Msg am = new AiStore.Msg("assistant", clean, "");
                am.reasoning = reasoning == null ? "" : reasoning;
                am.thinkMs = thinkMs;
                am.toolCalls = calls.toString();
                current.messages.add(am);
                if (!clean.trim().isEmpty()) addAssistantBubbleAt(clean, p.actions, -1, current.messages.size() - 1);
                toolRounds++;
                busy = true;
                setSendState(true);
                saveCurrentLocal();
                executeCalls(gen, calls, 0);
                refreshLabels();
                return;
            }
            // 全部未授权：静默剥离调用，只展示正文；正文也空时只留
            // 一行工具卡小字，不冒充 AI 回复、不存进对话
            if (clean.trim().isEmpty()) {
                clearDraft();
                addToolCardAt(Dev.unauthorizedToolText(), "", -1);
                finishTurnCopyRow();
                refreshLabels();
                return;
            }
        }

        // 2) 标记兜底 + 用户明确要求而 AI 没调用时自动执行（防编造）
        String tool = (Dev.DEV && complete && toolRounds < 12) ? Dev.parseToolCall(text) : "";
        boolean autoTool = false;
        if (Dev.DEV && tool.isEmpty() && toolRounds == 0) {
            String want = Dev.requestedTool(toolAuthText);
            if (!want.isEmpty()) { tool = want; autoTool = true; }
        }
        if (!tool.isEmpty() && Dev.toolAuthorized(toolAuthText, tool)) {
            String name = tool.contains(":")
                    ? tool.substring(0, tool.indexOf(':')) : tool;
            String arg = tool.contains(":")
                    ? tool.substring(tool.indexOf(':') + 1) : "";
            String sig = name + "(" + arg + ")";
            if (sig.equals(lastCallSig)) sameCallCount++;
            else { lastCallSig = sig; sameCallCount = 1; }
            if (sameCallCount < 3) {
                try {
                    JSONObject tc = new JSONObject();
                    tc.put("id", "call_marker_" + toolRounds);
                    tc.put("type", "function");
                    JSONObject fn = new JSONObject();
                    fn.put("name", name);
                    fn.put("arguments", Dev.markerArgs(name, arg));
                    tc.put("function", fn);
                    JSONArray arr = new JSONArray();
                    arr.put(tc);
                    AiStore.Msg am = new AiStore.Msg("assistant",
                            autoTool ? "" : clean, "");
                    am.reasoning = reasoning == null ? "" : reasoning;
                    am.thinkMs = thinkMs;
                    am.toolCalls = arr.toString();
                    current.messages.add(am);
                    if (!autoTool && !clean.trim().isEmpty())
                        addAssistantBubbleAt(clean, p.actions, -1, current.messages.size() - 1);
                    toolRounds++;
                    busy = true;
                    setSendState(true);
                    saveCurrentLocal();
                    executeCalls(gen, arr, 0);
                    refreshLabels();
                    return;
                } catch (Exception ignored) {}
            }
        }
        if (clean.trim().isEmpty()) clean = "（无回复内容，请重试）";
        AiStore.Msg fin = new AiStore.Msg("assistant", clean, "");
        fin.reasoning = reasoning == null ? "" : reasoning;
        fin.thinkMs = thinkMs;
        if (!complete) fin.interrupted = true;
        attachTurnStats(fin); // token 行随消息持久化
        current.messages.add(fin);
        saveCurrentLocal();
        clearDraft();
        addAssistantBubbleAt(clean, p.actions, -1, current.messages.size() - 1);
        finishTurnCopyRow();
        if (!complete) Ui.toast(this, "回复中断，已保留收到的部分");
        refreshLabels();
    }

    // 顺序执行一批 tool_calls，全部完成后 role=tool 回喂继续循环（无限轮）
    private void executeCalls(int gen, JSONArray calls, int idx) {
        if (gen != chatGen || isFinishing()) return;
        if (idx >= calls.length()) {
            saveCurrentLocal();
            startRequest();
            return;
        }
        turnSteps++; // 每个工具调用算一步
        updateTurnStatsView();
        JSONObject tc = calls.optJSONObject(idx);
        JSONObject fn = tc == null ? null : tc.optJSONObject("function");
        String name = fn == null ? "" : fn.optString("name", "");
        String args = fn == null ? "{}" : fn.optString("arguments", "{}");
        String callId = tc == null ? "call_" + idx
                : tc.optString("id", "call_" + idx);
        draftState = "tool";
        draftTool = name;
        saveDraftNow(); // 工具执行中被杀：恢复时补中断结果
        final TextView card = addToolCardAt("工具 " + name + " 运行中…", "", -1,
                current.messages.size());
        Dev.runTool(this, name, args, (summary, structured) -> handler.post(() -> {
            if (isFinishing() || gen != chatGen) return;
            card.setText(summary);
            setToolCardDetail(card, structured);
            updateFoldHeaders();
            AiStore.Msg tm = new AiStore.Msg("tool", structured, summary);
            tm.toolCallId = callId;
            current.messages.add(tm);
            saveCurrentLocal();
            executeCalls(gen, calls, idx + 1);
        }));
    }

    private void onStreamError(int gen, String msg) {
        if (gen != chatGen) return;
        commitRequestUsage("");
        String partial = streamText;
        String partialThink = thinkText.toString();
        hideLoading();
        clearStreamRow();
        if (!partial.trim().isEmpty()
                || !partialThink.trim().isEmpty()) {
            AiStore.Msg am = new AiStore.Msg("assistant",
                    stripOpener(Dev.stripToolCall(partial)), "");
            am.reasoning = partialThink;
            am.thinkMs = thinkStartAt > 0
                    ? System.currentTimeMillis() - thinkStartAt : 0;
            am.interrupted = true;
            attachTurnStats(am);
            current.messages.add(am);
            saveCurrentLocal();
            AiMarkdown.Parsed pp = AiMarkdown.parseActions(
                    Dev.stripToolCall(partial));
            String ppClean = stripOpener(pp.clean);
            if (!ppClean.trim().isEmpty())
                addAssistantBubbleAt(ppClean, pp.actions, -1,
                        current.messages.size() - 1);
            addInterruptedNote();
        }
        clearDraft();
        busy = false;
        setSendState(false);
        saveCurrentLocal();
        turnGenerating = false;
        LinearLayout bubble = addAssistantBubble(
                "请求失败：" + msg + "\n\n检查一下网络，或者稍后再试。", null);
        LinearLayout row = Ui.hbox(this);
        TextView retry = Ui.primaryBtn(this, "重试");
        retry.setOnClickListener(v -> retryLast());
        row.addView(retry, Ui.lp(0, Ui.dp(48), 1));
        TextView cfg = Ui.ghostBtn(this, "AI 配置");
        cfg.setOnClickListener(v -> open(AiSettingsActivity.class));
        row.addView(cfg, Ui.lpmw(0, Ui.dp(48), 1, 8, 0, 0, 0));
        bubble.addView(row, Ui.lpm(-1, -2, 0, 12, 0, 0));
        finishTurnCopyRow();
        scrollBottom();
    }

    private void stopStream() {
        commitRequestUsage("");
        String partial = streamText;
        turnGenerating = false;
        cancelStream(false);
        if (!partial.trim().isEmpty()) {
            AiMarkdown.Parsed p = AiMarkdown.parseActions(partial);
            String clean = stripOpener(
                    p.clean.isEmpty() ? partial.trim() : p.clean);
            AiStore.Msg am = new AiStore.Msg("assistant", clean, "");
            am.interrupted = true;
            attachTurnStats(am);
            current.messages.add(am);
            saveCurrentLocal();
                addAssistantBubbleAt(clean, p.actions, -1, current.messages.size() - 1);
        } else {
            addAssistantBubble("已停止。", null);
        }
        finishTurnCopyRow();
    }

    /** 中止在途请求；keepPartial 时把已收到的部分落为一条回复。 */
    private void cancelStream(boolean keepPartial) {
        if (!busy && streamRow == null && loadingRow == null) return;
        String partial = streamText;
        chatGen++;
        disconnectActive();
        hideLoading();
        clearStreamRow();
        busy = false;
        turnGenerating = false;
        if (sendBtn != null) setSendState(false);
        if ("tool".equals(draftState) && current != null) {
            // 工具执行中取消：补中断 tool 结果，历史保持完整可续聊
            recoverDraft(current);
            return;
        }
        if (keepPartial && current != null
                && (!partial.trim().isEmpty()
                || !thinkText.toString().trim().isEmpty())) {
            AiMarkdown.Parsed p = AiMarkdown.parseActions(partial);
            String clean = stripOpener(
                    p.clean.isEmpty() ? partial.trim() : p.clean);
            AiStore.Msg am = new AiStore.Msg("assistant", clean, "");
            am.reasoning = thinkText.toString();
            am.interrupted = true;
            commitRequestUsage("");
            attachTurnStats(am);
            current.messages.add(am);
            saveCurrentLocal();
        }
        clearDraft();
    }

    private void disconnectActive() {
        HttpURLConnection c = activeConn;
        activeConn = null;
        if (c != null) {
            new Thread(c::disconnect).start();
        }
    }

    // 思考过程：默认收起只显示用时，点开就地展开
    private int thinkInsertAt = -1;
    private LinearLayout addThinkBoxAt(String reasoning, long ms, int insertAt) {
        thinkInsertAt = insertAt;
        try { return addThinkBox(reasoning, ms, false); }
        finally { thinkInsertAt = -1; }
    }

    private LinearLayout addThinkBox(String reasoning, long ms, boolean live) {
        LinearLayout box = Ui.vbox(this);
        TextView head = Ui.tv(this, "", 13f, Theme.sub);
        head.setMinHeight(Ui.dp(44));
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(4), 0, Ui.dp(4), 0);
        TextView body = Ui.tv(this, reasoning == null ? "" : reasoning,
                12.5f, Theme.sub);
        Ui.lineHeight(body, 1.4f);
        // 一次点击就地展开/收起；展开区左细线+小字，与正文区分，无卡面
        body.setPadding(Ui.dp(12), Ui.dp(6), Ui.dp(4), Ui.dp(6));
        body.setBackground(Ui.flatLeftBg(Theme.line));
        body.setTextIsSelectable(true);
        body.setHighlightColor(0x8C2470E0);
        body.setVisibility(View.GONE);
        final boolean[] open = {false};
        Runnable label = () -> head.setText((live && busy ? "思考中 "
                : "已思考 ") + String.format(java.util.Locale.US, "%.1fs",
                Math.max(0, ms) / 1000.0) + (open[0] ? "  ▾" : "  ▸"));
        label.run();
        head.setOnClickListener(v -> {
            open[0] = !open[0];
            body.setVisibility(open[0] && body.getText().length() > 0
                    ? View.VISIBLE : View.GONE);
            label.run();
        });
        box.addView(head, Ui.lp(-1, Ui.dp(44)));
        box.addView(body, Ui.lpm(-1, -2, 0, 2, 0, 4));
        if (thinkInsertAt >= 0) {
            // prepend 的历史思考框独立插入，不进当前整轮折叠组
            chatBox.addView(box, thinkInsertAt, Ui.lpm(-1, -2, 0, 4, 0, 0));
            return box;
        }
        LinearLayout turn = ensureTurn();
        int at = turnInsertIndex();
        if (at >= 0) turn.addView(box, at, Ui.lpm(-1, -2, 0, 4, 0, 0));
        else turn.addView(box, Ui.lpm(-1, -2, 0, 4, 0, 0));
        if (live) { thinkHead = head; thinkBody = body; }
        registerFoldItem(box, false, null, ms);
        refreshFoldGroups();
        return box;
    }

    private void updateThinkHead(boolean done) {
        if (thinkHead == null) return;
        long ms = System.currentTimeMillis() - thinkStartAt;
        if (loadingRow != null) {
            FoldItem it = foldItems.get(loadingRow);
            if (it != null) it.thinkMs = ms;
        }
        updateFoldHeaders(); // 组头同步思考中状态与用时
        thinkHead.setText((done ? "已思考 " : "思考中 ")
                + String.format(java.util.Locale.US, "%.1fs", ms / 1000.0)
                + (thinkExpanded ? "  ▾" : "  ▸"));
    }

    private void showLoading() {
        hideLoading();
        thinkText.setLength(0);
        thinkExpanded = false;
        thinkStartAt = System.currentTimeMillis();
        loadingRow = addThinkBox("", 0, true);
        // 展开状态与头同步
        thinkHead.setOnClickListener(v -> {
            thinkExpanded = !thinkExpanded;
            if (thinkBody != null) thinkBody.setVisibility(
                    thinkExpanded && thinkBody.getText().length() > 0
                            ? View.VISIBLE : View.GONE);
            updateThinkHead(false);
        });
        updateThinkHead(false);
        scrollBottom();
        dotRunnable = new Runnable() {
            @Override public void run() {
                if (thinkHead == null) return;
                updateThinkHead(false);
                handler.postDelayed(this, 200);
            }
        };
        handler.postDelayed(dotRunnable, 200);
    }
    private void stopDots() {
        if (dotRunnable != null) {
            handler.removeCallbacks(dotRunnable);
            dotRunnable = null;
        }
    }
    private void hideLoading() {
        stopDots();
        // 思考框留在整轮里默认收起，只把头改成已思考+用时
        if (thinkHead != null) {
            updateThinkHead(true);
            if (thinkBody != null && !thinkExpanded)
                thinkBody.setVisibility(View.GONE);
            // 冻结最终时长与展开状态，点击不再写回 0.0s/错位
            final long frozenMs = Math.max(0,
                    System.currentTimeMillis() - thinkStartAt);
            final TextView head = thinkHead;
            final TextView body = thinkBody;
            final boolean[] open = {thinkExpanded};
            head.setOnClickListener(v -> {
                open[0] = !open[0];
                if (body != null) body.setVisibility(
                        open[0] && body.getText().length() > 0
                                ? View.VISIBLE : View.GONE);
                head.setText("已思考 " + String.format(
                        java.util.Locale.US, "%.1fs", frozenMs / 1000.0)
                        + (open[0] ? "  ▾" : "  ▸"));
            });
        }
        loadingRow = null;
        loadingTv = null;
        thinkHead = null;
        thinkBody = null;
    }

    // ---------------- 实时保存与恢复 ----------------
    private void saveDraftNow() {
        if (current == null || current.id.isEmpty()) return;
        long ms = thinkStartAt > 0
                ? System.currentTimeMillis() - thinkStartAt : 0;
        AiStore.saveDraft(current.id,
                draftState.isEmpty() ? "streaming" : draftState,
                streamText, thinkText.toString(), ms, draftTool);
        lastDraftSaveAt = System.currentTimeMillis();
    }

    // 流式增量节流落盘（约 700ms 一次同步写），杀进程最多丢最后一小段
    private void maybeSaveDraft() {
        if (!busy) return;
        if (System.currentTimeMillis() - lastDraftSaveAt >= 700)
            saveDraftNow();
    }

    private void clearDraft() {
        if (current != null) AiStore.clearDraft(current.id);
        draftState = "";
        draftTool = "";
    }

    private void addInterruptedNote() {
        LinearLayout turn = ensureTurn();
        TextView note = Ui.tv(this, "已中断 · 未完成回复已恢复，发送「继续」可接着完成",
                12f, Theme.warnFg);
        note.setPadding(Ui.dp(4), Ui.dp(4), Ui.dp(4), Ui.dp(2));
        int at = turnInsertIndex();
        if (at >= 0) turn.addView(note, at, Ui.lpm(-1, -2, 0, 4, 0, 0));
        else turn.addView(note, Ui.lpm(-1, -2, 0, 4, 0, 0));
    }

    // 恢复未完成轮次：补齐缺失的 tool 结果（防孤儿 tool_calls 让供应商
    // 拒绝下一轮）、落 partial 正文/思考，并标记 interrupted
    private void recoverDraft(AiStore.Sess sess) {
        AiStore.Draft d = AiStore.loadDraft(sess.id);
        if (d == null) return;
        boolean changed = false;
        // 1) assistant tool_calls 缺 tool 结果的逐个补中断结果
        for (int i = sess.messages.size() - 1; i >= 0; i--) {
            AiStore.Msg m = sess.messages.get(i);
            if (!"assistant".equals(m.role) || m.toolCalls.isEmpty()) continue;
            java.util.Set<String> done = new java.util.HashSet<>();
            for (int j = i + 1; j < sess.messages.size(); j++) {
                AiStore.Msg t = sess.messages.get(j);
                if ("tool".equals(t.role)) done.add(t.toolCallId);
            }
            try {
                JSONArray calls = new JSONArray(m.toolCalls);
                for (int k = 0; k < calls.length(); k++) {
                    JSONObject tc = calls.optJSONObject(k);
                    if (tc == null) continue;
                    String id = tc.optString("id", "call_" + k);
                    if (done.contains(id)) continue;
                    JSONObject fn = tc.optJSONObject("function");
                    String nm = fn == null ? "tool"
                            : fn.optString("name", "tool");
                    AiStore.Msg tm = new AiStore.Msg("tool",
                            "{\"ok\":false,\"error_code\":\"INTERRUPTED\","
                            + "\"message\":\"工具执行中断，未完成；"
                            + "需要时重新调用\"}",
                            "工具 " + nm + " 中断");
                    tm.toolCallId = id;
                    tm.interrupted = true;
                    sess.messages.add(tm);
                    changed = true;
                }
            } catch (Exception ignored) {}
            break; // 只处理最后一批 tool_calls
        }
        // 2) partial 正文/思考（与已落盘的最后一条相同则不重复）
        String content = d.content == null ? "" : d.content;
        String reasoning = d.reasoning == null ? "" : d.reasoning;
        AiStore.Msg last = sess.messages.isEmpty() ? null
                : sess.messages.get(sess.messages.size() - 1);
        boolean dup = last != null && "assistant".equals(last.role)
                && content.equals(last.content)
                && reasoning.equals(last.reasoning);
        if (!dup && !"tool".equals(d.state)
                && (!content.trim().isEmpty()
                || !reasoning.trim().isEmpty())) {
            AiStore.Msg am = new AiStore.Msg("assistant", content, "");
            am.reasoning = reasoning;
            am.thinkMs = d.thinkMs;
            am.interrupted = true;
            sess.messages.add(am);
            changed = true;
        } else if (!dup && (changed || "tool".equals(d.state)
                || "waiting".equals(d.state))) {
            String note = "（上一轮生成中断，已恢复到中断前。）";
            if (last == null || !note.equals(last.content)) {
                AiStore.Msg am = new AiStore.Msg("assistant", note, "");
                am.interrupted = true;
                sess.messages.add(am);
                changed = true;
            }
        }
        if (changed && !sess.messages.isEmpty()) AiStore.upsert(sess, false);
        AiStore.clearDraft(sess.id);
    }

    // ---------------- 本地保存 ----------------
    private void saveCurrentLocal() {
        if (current == null || current.id.isEmpty()
                || current.messages.isEmpty()) return;
        AiStore.upsert(current);
    }

    // ---------------- 新建 / 删除 / 清空 ----------------
    private void newChat() {
        cancelStream(true);
        saveCurrentLocal();
        if (current != null && current.isTerminal()) {
            AiStore.removeLocal(current.id);
            current.messages.clear();
            clearChatBox();
            hideQuick();
            refreshLabels();
            return;
        }
        startFreshChat();
        attachQuick();
    }


    private void confirmClearCurrent() {
        if (current == null || current.messages.isEmpty()) {
            Ui.toast(this, "当前对话已经是空的");
            return;
        }
        String msg = "只清空当前对话的消息，会话本身保留。只清本地记录，无法恢复。";
        Ui.confirmDialog(this, "清空当前对话", msg, "取消", "清空", true,
                this::doClearCurrent);
    }

    private void doClearCurrent() {
        cancelStream(false);
        clearDraft();
        current.messages.clear();
        AiStore.upsertEmpty(current);
        clearChatBox();
        if (current.isTerminal()) {
            hideQuick();
        } else {
            showEmptyChat();
        }
        refreshLabels();
        Ui.toast(this, "当前对话已清空");
    }

    private void deleteCurrentChat() {
        if (current == null || current.messages.isEmpty()) {
            Ui.toast(this, "当前聊天是空的，没有可删除的记录");
            return;
        }
        boolean isTerm = current.isTerminal();
        boolean isMain = current.isMain();
        String msg = isMain
                ? "删除主聊天记录？只删本地记录，无法恢复。其他对话不受影响。"
                : "删除当前聊天记录？只删本地记录，无法恢复。其他聊天不受影响。";
        Ui.confirmDialog(this, "删除当前聊天", msg, "取消", "删除", true,
                this::doDeleteCurrent);
    }

    private void doDeleteCurrent() {
        cancelStream(false);
        String delId = current.id;
        boolean isTerm = current.isTerminal();
        boolean isMain = current.isMain();
        if (!delId.isEmpty()) AiStore.removeLocal(delId);
        if (!delId.isEmpty()) {
            List<String> ids = new ArrayList<>();
            ids.add(delId);
            AiStore.markDeleted(ids);
        }
        Ui.toast(this, "当前聊天已删除");
        if (isTerm) {
            current.messages.clear();
            clearChatBox();
            hideQuick();
            refreshLabels();
        } else if (isMain) {
            current = new AiStore.Sess();
            current.id = "main";
            current.kind = "main";
            showEmptyChat();
            refreshLabels();
        } else {
            startFreshChat();
            attachQuick();
        }
    }

    private void confirmClearChats() {
        Ui.confirmDialog(this, "清空聊天记录",
                "本地聊天记录都会清空，终端协助对话也一并清空。确定吗？",
                "取消", "清空", true, this::clearAllChats);
    }

    private void clearAllChats() {
        cancelStream(false);
        closeDrawerInstant();
        List<String> ids = new ArrayList<>();
        for (AiStore.Sess sess : AiStore.load()) ids.add(sess.id);
        AiStore.markDeleted(ids);
        for (String id : ids) AiStore.clearDraft(id);
        AiStore.saveAll(new ArrayList<>());
        Store.sp().edit().putString("ai_current", "main").apply();
        resetSessionState();
        current = new AiStore.Sess();
        current.id = "main";
        current.kind = "main";
        showEmptyChat();
        refreshLabels();
        Ui.toast(this, "聊天记录已清空");
    }


    // ---------------- 侧滑抽屉（左历史 / 右账号，黑金面板） ----------------
    private void openDrawer(String name, boolean left, float widthFrac,
                            LinearLayout content) {
        closeDrawerInstant();
        drawerName = name;
        int width = Math.min(Ui.dp(320),
                (int) (getResources().getDisplayMetrics().widthPixels
                        * widthFrac));
        FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(0x8C101014);
        overlay.setClickable(true);
        overlay.setOnClickListener(v -> closeDrawer());
        LinearLayout panel = Ui.vbox(this);
        panel.setBackground(Ui.roundStroke(Theme.surface, 16, Theme.line, 1));
        panel.setPadding(Ui.dp(18), Ui.dp(16), Ui.dp(18), Ui.dp(14));
        panel.setClickable(true);
        panel.addView(content, Ui.lp(-1, -1));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(width, -1);
        plp.gravity = left ? Gravity.LEFT : Gravity.RIGHT;
        plp.topMargin = Ui.dp(10);
        plp.bottomMargin = Ui.dp(10);
        if (left) plp.leftMargin = Ui.dp(10); else plp.rightMargin = Ui.dp(10);
        overlay.addView(panel, plp);
        frame.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        drawerOverlay = overlay;
        overlay.setAlpha(0f);
        panel.setTranslationX(left ? -(width + Ui.dp(20)) : width + Ui.dp(20));
        overlay.animate().alpha(1f).setDuration(Ui.DUR_FAST).setInterpolator(Ui.EASE).start();
        panel.animate().translationX(0).setDuration(Ui.DUR)
                .setInterpolator(Ui.EASE).start();
    }

    private void closeDrawer() {
        if (drawerOverlay == null) return;
        final View overlay = drawerOverlay;
        drawerOverlay = null;
        drawerName = "";
        overlay.animate().alpha(0f).setDuration(Ui.DUR_FAST).setInterpolator(Ui.EASE)
                .withEndAction(() -> frame.removeView(overlay)).start();
    }
    private void closeDrawerInstant() {
        if (drawerOverlay != null) {
            frame.removeView(drawerOverlay);
            drawerOverlay = null;
            drawerName = "";
        }
    }


    private LinearLayout drawerRow(String icon, String title, String sub,
                                   boolean danger, Runnable action) {
        LinearLayout row = Ui.hbox(this);
        row.setBackground(Ui.flatBg());
        row.setPadding(Ui.dp(4), Ui.dp(10), Ui.dp(4), Ui.dp(10));
        row.setMinimumHeight(Ui.dp(56));
        String gn = "✕".equals(icon) ? "trash" : "⌫".equals(icon) ? "trash"
                : "⏻".equals(icon) ? "close" : icon;
        FrameLayout disc = new FrameLayout(this);
        disc.setBackground(null);
        IconView discIc = Ui.icon(this, gn, danger ? Theme.warnFg : Theme.primary, Ui.ICON);
        FrameLayout.LayoutParams discP =
                new FrameLayout.LayoutParams(Ui.dp(Ui.ICON), Ui.dp(Ui.ICON));
        discP.gravity = Gravity.CENTER;
        disc.addView(discIc, discP);
        row.addView(disc, Ui.lp(Ui.dp(36), Ui.dp(36)));
        LinearLayout texts = Ui.vbox(this);
        TextView titleTv = Ui.tvb(this, title, 14f,
                danger ? Theme.warnFg : Theme.text);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(titleTv, Ui.lp(-1, -2));
        if (sub != null && !sub.isEmpty()) {
            TextView subTv = Ui.tv(this, sub, 12f, Theme.hint);
            subTv.setSingleLine(true);
            subTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
            texts.addView(subTv, Ui.lpm(-1, -2, 0, 2, 0, 0));
        }
        row.addView(texts, Ui.lpmw(0, -2, 1, 12, 0, 0, 0));
        row.addView(Ui.icon(this, "chevR", Theme.hint, 16), Ui.lp(Ui.dp(16), Ui.dp(16)));
        row.setClickable(true);
        row.setOnClickListener(v -> action.run());
        return row;
    }

    private void showHistory() {
        saveCurrentLocal();
        LinearLayout content = Ui.vbox(this);
        LinearLayout head = Ui.hbox(this);
        TextView headTitle = Ui.tvb(this, "聊天记录", 17f, Theme.text);
        headTitle.setSingleLine(true);
        head.addView(headTitle, Ui.lp(0, -2, 1));
        TextView newBtn = Ui.smallBtn(this, "新建聊天", true);
        newBtn.setOnClickListener(v -> { closeDrawer(); newChat(); });
        head.addView(newBtn, Ui.lp(-2, Ui.dp(Ui.BTN_H_SM)));
        content.addView(head, Ui.lp(-1, Ui.dp(44)));

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout box = Ui.vbox(this);
        scroll.addView(box, Ui.lp(-1, -2));
        content.addView(scroll, Ui.lpmw(-1, 0, 1, 0, 6, 0, 0));

        // 底部等高 BTN_H：清空当前 + 删除当前 + 清空全部
        LinearLayout footer = Ui.hbox(this);
        TextView clearCurBtn = Ui.tvb(this, "清空当前", 12.5f, Theme.primary);
        clearCurBtn.setGravity(Gravity.CENTER);
        clearCurBtn.setSingleLine(true);
        clearCurBtn.setBackground(Ui.btnBgStroke(Theme.card, Ui.R_BTN, Theme.line));
        clearCurBtn.setOnClickListener(v -> {
            closeDrawer();
            confirmClearCurrent();
        });
        footer.addView(clearCurBtn, Ui.lp(0, Ui.dp(Ui.BTN_H), 1));
        TextView delBtn = Ui.tvb(this, "删除当前", 12.5f,
                Theme.primary);
        delBtn.setGravity(Gravity.CENTER);
        delBtn.setSingleLine(true);
        delBtn.setBackground(Ui.btnBgStroke(Theme.card, Ui.R_BTN, Theme.line));
        delBtn.setOnClickListener(v -> {
            closeDrawer();
            deleteCurrentChat();
        });
        footer.addView(delBtn, Ui.lpmw(0, Ui.dp(Ui.BTN_H), 1, 8, 0, 0, 0));
        TextView clearBtn = Ui.tvb(this, "清空全部", 12.5f,
                Theme.warnFg);
        clearBtn.setGravity(Gravity.CENTER);
        clearBtn.setSingleLine(true);
        clearBtn.setBackground(Ui.btnBgStroke(Theme.card, Ui.R_BTN, Theme.line));
        clearBtn.setOnClickListener(v -> confirmClearChats());
        footer.addView(clearBtn, Ui.lpmw(0, Ui.dp(Ui.BTN_H), 1, 8, 0, 0, 0));
        content.addView(footer, Ui.lpm(-1, Ui.dp(Ui.BTN_H), 0, 10, 0, 0));

        fillHistory(box);
        openDrawer("hist", true, 0.82f, content);
    }

    private void fillHistory(LinearLayout box) {
        box.removeAllViews();
        List<AiStore.Sess> sessions = AiStore.load();
        AiStore.sortForHistory(sessions);
        if (sessions.isEmpty()) {
            TextView empty = Ui.tv(this, "还没有聊天记录。", 13.5f,
                    Theme.sub);
            box.addView(empty, Ui.lpm(-1, -2, 0, 14, 0, 0));
            return;
        }
        boolean shownMain = false, shownChat = false, shownTerm = false;
        for (AiStore.Sess sess : sessions) {
            String section = null;
            if (sess.isMain() && !shownMain) { shownMain = true; section = "主聊天"; }
            else if (sess.isTerminal() && !shownTerm) {
                shownTerm = true; section = "终端协助归档";
            } else if (!sess.isMain() && !sess.isTerminal() && !shownChat) {
                shownChat = true; section = "对话";
            }
            if (section != null) {
                box.addView(Ui.tvb(this, section, 11.5f, Theme.gold),
                        Ui.lpm(-1, -2, 0, 10, 0, 6));
            }
            boolean isCurrent = current != null && sess.id.equals(current.id);
            LinearLayout row = Ui.hbox(this);
            row.setBackground(isCurrent
                    ? Ui.roundStroke(Theme.primarySoft, 8, Theme.line, 1)
                    : Ui.flatBg());
            row.setPadding(Ui.dp(10), Ui.dp(10), Ui.dp(6), Ui.dp(10));
            row.setMinimumHeight(Ui.dp(60));
            LinearLayout texts = Ui.vbox(this);
            TextView title = Ui.tvb(this, AiStore.titleOf(sess), 14f,
                    Theme.text);
            title.setSingleLine(true);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            texts.addView(title, Ui.lp(-1, -2));
            TextView meta = Ui.tv(this, AiStore.fmtTime(sess.ts) + " · "
                    + sess.messages.size() + " 条"
                    + (isCurrent ? " · 当前" : ""), 12f, Theme.hint);
            meta.setSingleLine(true);
            meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
            texts.addView(meta, Ui.lpm(-1, -2, 0, 3, 0, 0));
            row.addView(texts, Ui.lp(0, -2, 1));
            if (!sess.isMain()) {
                FrameLayout del = Ui.iconCircle(this, "close", Theme.hint, 0, 44, 16);
                del.setContentDescription("删除这条聊天");
                del.setOnClickListener(v -> Ui.confirmDialog(this,
                        "删除这条聊天", "只删本地记录，无法恢复。",
                        "取消", "删除", true, () -> {
                    if (current != null && sess.id.equals(current.id)) {
                        cancelStream(false);
                    }
                    AiStore.removeLocal(sess.id);
                    List<String> ids = new ArrayList<>();
                    ids.add(sess.id);
                    AiStore.markDeleted(ids);
                    if (current != null && sess.id.equals(current.id)) {
                        cancelStream(false);
                        current = new AiStore.Sess();
                        current.id = "main";
                        current.kind = "main";
                        AiStore.Sess main = AiStore.find(AiStore.load(), "main");
                        if (main != null && !main.messages.isEmpty()) {
                            loadSession(main);
                        } else {
                            showEmptyChat();
                            refreshLabels();
                        }
                    }
                    Ui.toast(this, "已删除");
                    fillHistory(box);
                }));
                row.addView(del, Ui.lp(Ui.dp(44), Ui.dp(44)));
            }
            row.setOnClickListener(v -> {
                closeDrawer();
                AiStore.Sess fresh = AiStore.find(AiStore.load(), sess.id);
                if (fresh != null) loadSession(fresh);
            });
            box.addView(row, Ui.lpm(-1, -2, 0, 0, 0, isCurrent ? 8 : 0));
        }
    }

    private void showAccount() {
        // 操作小弹窗（底部 sheet），不用抽屉；历史抽屉保留
        LinearLayout body = Ui.vbox(this);
        body.addView(Ui.tvb(this, "聊天管理", 16f, Theme.text), Ui.lp(-1, -2));
        TextView note = Ui.tv(this,
                "聊天记录只保存在本机。当前 AI：" + AiConfig.summary(this) + "。",
                12.5f, Theme.sub);
        Ui.lineHeight(note, 1.45f);
        body.addView(note, Ui.lpm(-1, -2, 0, 6, 0, 4));
        final android.app.Dialog[] holder = new android.app.Dialog[1];
        body.addView(drawerRow("sparkle", "AI 配置",
                "供应商 / Key / 模型，本地保存直连", false, () -> {
                    holder[0].dismiss();
                    open(AiSettingsActivity.class);
                }), Ui.lpm(-1, -2, 0, 10, 0, 0));
        body.addView(drawerRow("copy", "复制全部对话",
                "整个会话复制为 Markdown", false, () -> {
                    holder[0].dismiss();
                    Ui.copy(this, copyAllText(), "全部对话已复制");
                }), Ui.lpm(-1, -2, 0, 10, 0, 0));
        body.addView(drawerRow("⌫", "清空当前对话",
                "只清当前会话消息，会话本身保留", false, () -> {
                    holder[0].dismiss();
                    confirmClearCurrent();
                }), Ui.lpm(-1, -2, 0, 10, 0, 0));
        body.addView(drawerRow("✕", "删除当前聊天",
                "删掉当前这条会话，其他聊天不受影响", false, () -> {
                    holder[0].dismiss();
                    deleteCurrentChat();
                }), Ui.lpm(-1, -2, 0, 8, 0, 0));
        body.addView(drawerRow("⌫", "清空全部聊天记录",
                "本地记录全部清空", false, () -> {
                    holder[0].dismiss();
                    confirmClearChats();
                }), Ui.lpm(-1, -2, 0, 8, 0, 0));
        TextView cancel = Ui.ghostBtn(this, "取消");
        cancel.setOnClickListener(v -> holder[0].dismiss());
        body.addView(cancel, Ui.lpm(-1, Ui.dp(Ui.BTN_H), 0, 12, 0, 0));
        holder[0] = Ui.bottomSheet(this, body);
        holder[0].show();
    }
}
