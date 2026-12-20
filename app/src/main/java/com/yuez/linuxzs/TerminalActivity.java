package com.yuez.linuxzs;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.Layout;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.UnderlineSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

// 终端：PTY(busybox+pty 二进制) + VT 模拟渲染
// 尺寸随键盘/字号变化时经 busybox stty -F 通知 PTY（SIGWINCH），失败回退固定网格+滚动视口
public class TerminalActivity extends BaseActivity {
    @Override boolean applyBottomSafeInset() { return false; }

    // 配色：classic 黑金 / paper 浅色米纸 / green / dracula / solar / onedark
    private static final class TermTheme {
        final String name, label;
        final int bg, fg, key, bar, barTx, barSub;
        TermTheme(String name, String label, int bg, int fg, int key,
                  int bar, int barTx, int barSub) {
            this.name = name; this.label = label;
            this.bg = bg; this.fg = fg; this.key = key;
            this.bar = bar; this.barTx = barTx; this.barSub = barSub;
        }
    }
    private static final TermTheme[] THEMES = {
        new TermTheme("classic", "经典深蓝", 0xFF10121A, 0xFFE8EEF7, 0xFFA8B0C2,
                0xFF161926, 0xFFF2F3F8, 0xFF9AA3B8),
        new TermTheme("paper", "米纸浅色", 0xFFF5F1E8, 0xFF1F2937, 0xFF4B5563,
                0xFFEDE8DB, 0xFF1F2937, 0xFF4B5563),
        new TermTheme("green", "护眼绿", 0xFF0C1A12, 0xFF9FE8B0, 0xFF7BC98D,
                0xFF0A1410, 0xFFE6F5EA, 0xFF7BA889),
        new TermTheme("dracula", "Dracula", 0xFF282A36, 0xFFF8F8F2, 0xFFBD93F9,
                0xFF21222C, 0xFFF8F8F2, 0xFF6272A4),
        new TermTheme("solar", "Solarized", 0xFF002B36, 0xFF93A1A1, 0xFF2AA198,
                0xFF073642, 0xFFEEE8D5, 0xFF586E75),
        new TermTheme("onedark", "OneDark", 0xFF282C34, 0xFFABB2BF, 0xFF61AFEF,
                0xFF21252B, 0xFFD7DAE0, 0xFF7F848E),
    };
    private static final String[] KEYS = {
        "Esc", ":wq", ":q!", "Tab", "Alt",
        "Ctrl-C", "Ctrl-D", "Ctrl-Z", "Ctrl-L", "Ctrl-R",
        "Ctrl-A", "Ctrl-E", "Ctrl-U", "Ctrl-K", "Ctrl-W",
        "Ctrl-N", "Ctrl-P", "Ctrl-B", "Ctrl-F", "Ctrl-T",
        "↑", "↓", "←", "→", "Home", "End", "PgUp", "PgDn", "Del",
        "F1", "F2", "F3", "F4", "F5", "F6", "F7", "F8", "F9", "F10", "F11", "F12",
        "|", "/", "-", "~", "_", ".", ":", "$", "*", "&",
        ">", "<", "=", "\"", "'", ";", "清屏"
    };
    private static final String[] CHIPS = {
        "help", "cmds", "ll", "tree", "cd ..", "pwd", "clear",
        "top", "ps", "df -h", "free -h", "du -sh .", "ports",
        "sysinfo", "date", "echo 你好", "cat README-终端.txt"
    };
    private static final int MAX_RENDER_LINES = 220;
    // 回滚虚拟化：默认只渲染尾部 220 行，上滑到顶再向前扩窗；
    // 内容版本未变（光标闪烁等）跳过整屏 spannable 重建，只重画光标。
    private int renderStartOverride = -1;
    private int lastStartIdx;
    private long lastRenderSig = Long.MIN_VALUE;
    private int cursorDrawAt = -1;
    private int cursorDrawStyle;
    private boolean expandingWindow;
    private static final String SENT = "\u200B"; // 零宽空格哨兵：识别软键盘退格

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Object emuLock = new Object();
    private TermEmulator emu;
    private PtySession session;
    private String aiSessionId;
    private String prefill;
    private boolean prefillRun;

    private TermTheme theme = THEMES[0];
    private int fontSp = 12;

    private FrameLayout frame;
    private LinearLayout root, topBar, chipsBar, keysBar;
    private TextView titleTx, subTx, tv, bottomBtn, altKeyView;
    private IconView backBtn, aiBtn, moreBtn;
    private ScrollView sv;
    private EditText ime;
    private View divider;
    private final List<IconView> topBtns = new ArrayList<>();
    private final List<TextView> keyViews = new ArrayList<>();
    private final List<TextView> chipViews = new ArrayList<>();
    private TextView chipsLabel;

    private boolean atBottom = true;
    private boolean selecting;
    // 自绘选字（系统选字会被光标闪烁的 setText 重绘清掉，且 ScrollView 拦截拖动）
    private int selStart = -1, selEnd = -1, selA1 = -1, selA2 = -1;
    private boolean selDragging, longFired;
    private int dragHandle; // 0 无 1 起始手柄 2 结束手柄（照 YuPy）
    private float downRawX, downRawY;
    private Object selSpanBg, selSpanFg;
    private LinearLayout selBar;
    private Runnable longPressRunnable;
    // 鼠标报告（alt 屏全屏程序）：按下/拖动/释放/滚轮，1002/1003 才报拖动
    private boolean mouseDown;
    private int mouseCellX = -1, mouseCellY = -1;
    private float wheelAccum; // 无鼠标模式 alt 屏滑动转方向键的累计量
    // 选区边缘持续滚动：手指停在边缘不动也要继续滚（旧版只在 MOVE 时滚一下）
    private float selRawX, selRawY;
    private int selEdgeStep;
    private Runnable selEdgeRunnable;
    private boolean altPending;
    private boolean cursorOn = true;
    private boolean resumed;
    private boolean destroyed;
    private boolean sessionStarted;
    private boolean initStarted, initDone;
    private int initTries;
    private long lastEnter;
    private boolean renderPending;
    // 输出洪泛节流：reader 线程只入队，主线程每 16ms 喂至多 128KB，
    // handler 队列不再被 seq/yes 这类洪泛塞爆；积压超 1MB 丢最旧整行
    private final StringBuilder pendingOutput = new StringBuilder();
    private int pendingPos; // 已消费偏移，避免 delete(0,n) 反复搬移积压
    private boolean drainScheduled;
    // 生命周期串行化：install/start/wipe 全走单线程执行器 + 代次校验，
    // 快速重启/重置/退出不再并发装环境或留孤儿 PTY
    private final java.util.concurrent.ExecutorService lifecycleExec =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "term-lifecycle");
                t.setDaemon(true);
                return t;
            });
    private volatile int sessionGen;
    private String lastBarKey = "";

    private FrameLayout drawerOverlay;
    private LinearLayout drawerPanel;
    private boolean drawerOpen;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SharedPreferences sp = Store.sp();
        fontSp = clamp(sp.getInt("term_font_sp", 12), 10, 18);
        theme = themeByName(sp.getString("term_theme_v3", "classic"));
        // 每新终端一个 AI session id
        aiSessionId = "terminal_" + (System.currentTimeMillis() / 1000)
                + "_" + (1000 + new Random().nextInt(9000));
        sp.edit().putString("ai_term_session_id", aiSessionId).apply();
        // 命令详情「终端运行」预填：只取 command/prefill/name，绝不取 usage
        // （usage 是「env [选项] [变量=值] 命令」这类说明文本，进终端就是怪行）；
        // 只有 usage 时不预填。不自动执行，除非 run=true。
        Intent it = getIntent();
        String rawPrefill = firstNonEmpty(it.getStringExtra("command"),
                it.getStringExtra("prefill"),
                it.getStringExtra("name"));
        prefill = sanitizePrefill(rawPrefill);
        prefillRun = it.getBooleanExtra("run", false);
        // AI 页同时写了 intent prefill 与 term_prefill 回填，同一条只发一次
        String termPf = sp.getString("term_prefill", "");
        if (termPf != null && !termPf.isEmpty()
                && (termPf.equals(rawPrefill) || termPf.equals(prefill))) {
            sp.edit().remove("term_prefill").remove("term_prefill_run").apply();
        }

        Window win = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
            win.setDecorFitsSystemWindows(false);
        } else {
            win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        buildUi();
        applyTheme();
        setContentView(frame);
        tv.setText("正在启动终端…");
        sv.post(this::startSession);
        handler.postDelayed(this::showKb, 900);
    }

    private static String firstNonEmpty(String... ss) {
        for (String s : ss) if (s != null && !s.isEmpty()) return s;
        return null;
    }
    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
    private TermTheme themeByName(String name) {
        for (TermTheme t : THEMES) if (t.name.equals(name)) return t;
        return THEMES[0];
    }

    // ================= 界面 =================

    private void buildUi() {
        frame = new FrameLayout(this);
        root = Ui.vbox(this);
        root.setFitsSystemWindows(false);
        frame.addView(root, new FrameLayout.LayoutParams(-1, -1));

        // 顶栏 h52：返回/右侧 5 图标统一 ICON_BOX 触摸盒 + ICON_BAR 本体居中
        // （旧版把 22dp 图标撑满 36dp 盒子绘制，图标过大且与标题比例失调）
        topBar = Ui.vbox(this);
        LinearLayout row = Ui.hbox(this);
        row.setPadding(Ui.dp(4), 0, Ui.dp(4), 0);
        row.setGravity(Gravity.CENTER_VERTICAL);
        backBtn = Ui.icon(this, "chevL", theme.barTx, Ui.ICON_BAR);
        topBtns.add(backBtn);
        row.addView(topIconBox(backBtn, "返回", v -> finish()),
                Ui.lp(Ui.dp(Ui.ICON_BOX), Ui.dp(Ui.ICON_BOX)));
        LinearLayout titleBox = Ui.vbox(this);
        titleTx = Ui.tvb(this, "终端", 15f, theme.barTx);
        titleTx.setSingleLine(true);
        titleTx.setEllipsize(TextUtils.TruncateAt.END);
        subTx = Ui.tv(this, "轻点输入 · 上滑看历史", 10f, theme.barSub);
        subTx.setSingleLine(true);
        subTx.setEllipsize(TextUtils.TruncateAt.END);
        titleBox.addView(titleTx, Ui.lp(-1, -2));
        titleBox.addView(subTx, Ui.lp(-1, -2));
        titleBox.setGravity(Gravity.CENTER_VERTICAL);
        titleBox.setMinimumHeight(Ui.dp(44));
        titleBox.setOnClickListener(v -> { if (!atBottom) wakeBottom(); });
        row.addView(titleBox, Ui.lpmw(0, Ui.dp(52), 1, 6, 0, 2, 0));
        String[][] topIcons = {
            {"copy", "复制全部"}, {"paste", "粘贴"}, {"keyboard", "键盘"},
            {"sparkle", "AI"}, {"select", "选择文字"},
        };
        for (int i = 0; i < topIcons.length; i++) {
            IconView b = Ui.icon(this, topIcons[i][0], theme.barTx, Ui.ICON_BAR);
            final int idx = i;
            topBtns.add(b);
            if (idx == 3) aiBtn = b;
            if (idx == 4) moreBtn = b;
            row.addView(topIconBox(b, topIcons[i][1], v -> {
                if (idx == 0) copyAll();
                else if (idx == 1) doPaste(false);
                else if (idx == 2) showKb();
                else if (idx == 3) openAi();
                else setSelecting(!selecting);
            }), Ui.lp(Ui.dp(Ui.ICON_BOX), Ui.dp(Ui.ICON_BOX)));
        }
        topBar.addView(row, Ui.lp(-1, Ui.dp(52)));
        View topLine = new View(this);
        topLine.setBackgroundColor(0xFF333A52);
        topBar.addView(topLine, Ui.lp(-1, Math.max(1, Ui.dp(1))));
        root.addView(topBar, Ui.lp(-1, -2));

        // 终端文本区
        tv = new TermTextView(this);
        tv.setTextSize(fontSp);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextIsSelectable(false);
        tv.setHorizontallyScrolling(true);
        tv.setLetterSpacing(0f);
        tv.setIncludeFontPadding(false);
        sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setPadding(Ui.dp(6), Ui.dp(2), Ui.dp(6), Ui.dp(2));
        sv.addView(tv, new ViewGroup.LayoutParams(-2, -2));
        sv.getViewTreeObserver().addOnScrollChangedListener(() -> {
            int y = sv.getScrollY();
            int maxY = Math.max(0, tv.getHeight() - sv.getHeight());
            boolean bottom = y >= maxY - Ui.dp(8);
            if (bottom != atBottom) {
                atBottom = bottom;
                if (bottom) renderStartOverride = -1; // 回到底部恢复尾部窗口
                updateBottomBtn();
                lastBarKey = "";
                requestRender();
            }
            if (y < Ui.dp(24) && lastStartIdx > 0 && !expandingWindow
                    && !selecting) {
                // 滑到渲染窗顶部：向前扩 220 行看更早回滚，补偿滚动防跳位
                expandingWindow = true;
                renderStartOverride = Math.max(0, lastStartIdx - MAX_RENDER_LINES);
                int oldH = tv.getHeight();
                int oldY = sv.getScrollY();
                lastRenderSig = Long.MIN_VALUE;
                render();
                sv.post(() -> {
                    sv.scrollTo(0, oldY + Math.max(0, tv.getHeight() - oldH));
                    expandingWindow = false;
                });
            }
        });
        sv.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> {
            if ((r - l) != (orr - ol) || (b - t) != (ob - ot)) scheduleResize();
        });
        FrameLayout svWrap = new FrameLayout(this);
        svWrap.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        bottomBtn = Ui.tvb(this, "回到底部", 12f, 0xFFFFFFFF);
        bottomBtn.setGravity(Gravity.CENTER);
        bottomBtn.setSingleLine(true);
        bottomBtn.setMinHeight(Ui.dp(44));
        bottomBtn.setMinWidth(Ui.dp(44));
        bottomBtn.setPadding(Ui.dp(14), 0, Ui.dp(14), 0);
        bottomBtn.setBackground(Ui.btnBg(0xFF2470E0, Ui.R_BTN));
        bottomBtn.setClickable(true);
        bottomBtn.setVisibility(View.GONE);
        bottomBtn.setOnClickListener(v -> wakeBottom());
        FrameLayout.LayoutParams bblp = new FrameLayout.LayoutParams(-2, -2);
        bblp.gravity = Gravity.BOTTOM | Gravity.END;
        bblp.rightMargin = Ui.dp(14);
        bblp.bottomMargin = Ui.dp(14);
        svWrap.addView(bottomBtn, bblp);
        // 选字操作条：复制 / 全选 / 取消（有选区时显示）
        selBar = Ui.hbox(this);
        selBar.setGravity(Gravity.CENTER);
        selBar.setPadding(Ui.dp(8), Ui.dp(6), Ui.dp(8), Ui.dp(6));
        selBar.setBackground(Ui.btnBg(theme.bar, Ui.R_BTN));
        String[] selBtns = {"复制", "全选", "取消"};
        for (int i = 0; i < selBtns.length; i++) {
            final int idx = i;
            TextView b = Ui.tvb(this, selBtns[i], 13f,
                    idx == 0 ? theme.key : theme.barTx);
            b.setGravity(Gravity.CENTER);
            b.setSingleLine(true);
            b.setMinHeight(Ui.dp(44));
            b.setMinWidth(Ui.dp(44));
            b.setPadding(Ui.dp(18), 0, Ui.dp(18), 0);
            b.setClickable(true);
            b.setOnClickListener(v -> {
                if (idx == 0) copySelection();
                else if (idx == 1) selectAllText();
                else setSelecting(false);
            });
            selBar.addView(b, Ui.lp(-2, Ui.dp(44)));
        }
        selBar.setVisibility(View.GONE);
        FrameLayout.LayoutParams sblp = new FrameLayout.LayoutParams(-2, -2);
        sblp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        sblp.bottomMargin = Ui.dp(14);
        svWrap.addView(selBar, sblp);
        root.addView(svWrap, Ui.lp(-1, 0, 1));

        divider = new View(this);
        root.addView(divider, Ui.lp(-1, Math.max(1, Ui.dp(0.7f))));

        // 快捷命令条
        chipsBar = Ui.hbox(this);
        chipsBar.setPadding(Ui.dp(8), Ui.dp(2), Ui.dp(8), Ui.dp(0));
        HorizontalScrollView chipsScroll = hScroll();
        LinearLayout chipsInner = Ui.hbox(this);
        chipsInner.setPadding(0, 0, Ui.dp(6), 0);
        chipsLabel = Ui.tv(this, "快捷", 10.5f, theme.barSub);
        chipsLabel.setGravity(Gravity.CENTER_VERTICAL);
        chipsLabel.setSingleLine(true);
        LinearLayout.LayoutParams clp = Ui.lp(-2, Ui.dp(40));
        clp.rightMargin = Ui.dp(4);
        chipsInner.addView(chipsLabel, clp);
        for (String cmd : CHIPS) {
            TextView chip = Ui.mono(this, cmd, 11.5f, theme.barTx, false);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setMinHeight(Ui.dp(40));
            chip.setMinWidth(Ui.dp(40));
            chip.setPadding(Ui.dp(8), 0, Ui.dp(8), 0);
            chip.setBackground(Ui.flatKeyBg(theme.bar));
            chip.setClickable(true);
            chip.setOnClickListener(v -> {
                send(cmd + "\r");
                wakeBottom();
                resetIme();
                ime.requestFocus();
            });
            LinearLayout.LayoutParams lp = Ui.lp(-2, Ui.dp(40));
            chipsInner.addView(chip, lp);
            chipViews.add(chip);
        }
        chipsScroll.addView(chipsInner, new ViewGroup.LayoutParams(-2, -2));
        chipsBar.addView(chipsScroll, Ui.lp(-1, -2));
        root.addView(chipsBar, Ui.lp(-1, -2));

        // 快捷键栏（横滑）+ 固定菜单
        keysBar = Ui.hbox(this);
        keysBar.setPadding(Ui.dp(5), Ui.dp(0), Ui.dp(5), Ui.dp(4));
        HorizontalScrollView keysScroll = hScroll();
        LinearLayout keysInner = Ui.hbox(this);
        keysInner.setPadding(Ui.dp(2), 0, Ui.dp(6), 0);
        for (String name : KEYS) {
            TextView k = makeKey(name);
            LinearLayout.LayoutParams lp = Ui.lp(-2, Ui.dp(40));
            keysInner.addView(k, lp);
        }
        keysScroll.addView(keysInner, new ViewGroup.LayoutParams(-2, -2));
        keysBar.addView(keysScroll, Ui.lp(0, -2, 1));
        // 菜单键固定在横滑区右侧，始终完整可见、不参与横滑
        TextView menuKey = makeKey("菜单");
        keysBar.addView(menuKey, Ui.lpm(-2, Ui.dp(40), 2, 0, 0, 0));
        root.addView(keysBar, Ui.lp(-1, -2));

        // 隐藏输入框承接软键盘：普通文本输入法（可中文组词/英文/联想），
        // 绝不用 password/visiblePassword/NO_SUGGESTIONS（会变密码键盘、无中文）；
        // 多行 + IME_ACTION_NONE，Enter 以换行字符到达，由 TextWatcher 转回车发送
        ime = new EditText(this);
        ime.setAlpha(0f);
        ime.setCursorVisible(false);
        ime.setBackgroundColor(0);
        ime.setPadding(0, 0, 0, 0);
        ime.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        ime.setSingleLine(false);
        ime.setImeOptions(EditorInfo.IME_ACTION_NONE);
        ime.setFocusable(true);
        ime.setFocusableInTouchMode(true);
        root.addView(ime, Ui.lp(1, 1));
        bindIme();
        bindTouch();

        // insets：状态栏/导航栏/键盘高度（API 30+ 边到边自处理）
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets bars =
                        insets.getInsets(WindowInsets.Type.systemBars());
                android.graphics.Insets imeI =
                        insets.getInsets(WindowInsets.Type.ime());
                root.setPadding(0, bars.top, 0, Math.max(bars.bottom, imeI.bottom));
                return insets;
            });
        }
    }

    // 顶栏图标盒：ICON_BOX 触摸区 + ICON_BAR 图标居中 + 圆形按压波纹，
    // 图标本体绝不撑满盒子（与全 App iconCircle 令牌一致）
    private FrameLayout topIconBox(IconView icon, String desc,
                                   View.OnClickListener click) {
        FrameLayout box = new FrameLayout(this);
        box.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33FFFFFF),
                null, Ui.round(0xFFFFFFFF, Ui.ICON_BOX / 2f)));
        box.setClickable(true);
        box.setContentDescription(desc);
        box.setOnClickListener(click);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(
                Ui.dp(Ui.ICON_BAR), Ui.dp(Ui.ICON_BAR));
        p.gravity = Gravity.CENTER;
        box.addView(icon, p);
        return box;
    }

    private HorizontalScrollView hScroll() {
        HorizontalScrollView s = new HorizontalScrollView(this);
        s.setHorizontalScrollBarEnabled(false);
        s.setOverScrollMode(View.OVER_SCROLL_NEVER);
        s.setFillViewport(false);
        s.setClipToPadding(false);
        s.setPadding(0, 0, 0, 0);
        s.setHorizontalFadingEdgeEnabled(true);
        s.setFadingEdgeLength(Ui.dp(8));
        return s;
    }

    private TextView makeKey(String name) {
        TextView k = Ui.mono(this, name, 11.5f, theme.key, false);
        k.setGravity(Gravity.CENTER);
        k.setSingleLine(true);
        k.setEllipsize(null);
        k.setIncludeFontPadding(false);
        // 小文字键：紧凑宽高，触控仍 >=40dp，扁平无大圆角底，细线分隔
        k.setMinHeight(Ui.dp(40));
        k.setMinWidth(Ui.dp(name.startsWith("Ctrl-") ? 52 : 40));
        k.setPadding(Ui.dp(7), 0, Ui.dp(7), 0);
        k.setBackground(Ui.flatKeyBg(theme.bar));
        k.setClickable(true);
        k.setOnTouchListener((v, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) v.setAlpha(0.55f);
            else if (e.getAction() == MotionEvent.ACTION_UP
                    || e.getAction() == MotionEvent.ACTION_CANCEL) v.setAlpha(1f);
            return false;
        });
        k.setOnClickListener(v -> onKeyBar(name));
        if ("Alt".equals(name)) altKeyView = k;
        keyViews.add(k);
        return k;
    }

    private void applyTheme() {
        root.setBackgroundColor(theme.bg);
        topBar.setBackgroundColor(theme.bar);
        sv.setBackgroundColor(theme.bg);
        tv.setBackgroundColor(theme.bg);
        tv.setTextColor(theme.fg);
        titleTx.setTextColor(theme.barTx);
        subTx.setTextColor(theme.barSub);
        String[] topNames = {"chevL", "copy", "paste", "keyboard", "sparkle", "select"};
        for (int i = 0; i < topBtns.size() && i < topNames.length; i++) {
            topBtns.get(i).setIcon(topNames[i], theme.barTx);
        }
        if (selecting && moreBtn != null) moreBtn.setIcon("select", 0xFF8AD0FF);
        chipsBar.setBackgroundColor(theme.bg);
        keysBar.setBackgroundColor(theme.bg);
        divider.setBackgroundColor(theme.bar);
        chipsLabel.setTextColor(theme.barSub);
        for (TextView chip : chipViews) {
            chip.setTextColor(theme.barTx);
            chip.setBackground(Ui.flatKeyBg(theme.bar));
        }
        for (TextView k : keyViews) {
            k.setTextColor(theme.key);
            k.setBackground(Ui.flatKeyBg(theme.bar));
        }
        if (altPending && altKeyView != null) {
            altKeyView.setBackground(Ui.btnBg(0xFFC9A86A, 6));
            altKeyView.setTextColor(0xFF2A2A30);
        }
        Window win = getWindow();
        win.setStatusBarColor(theme.bar);
        win.setNavigationBarColor(theme.bg);
        boolean lightBar = theme.name.equals("paper");
        if (Build.VERSION.SDK_INT >= 23) {
            int vis = win.getDecorView().getSystemUiVisibility();
            if (lightBar) vis |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            else vis &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            win.getDecorView().setSystemUiVisibility(vis);
        }
        synchronized (emuLock) {
            if (emu != null) {
                emu.themeBg = theme.bg;
                emu.themeFg = theme.fg;
                for (TermEmulator.Row r : emu.grid) r.dirty = true;
                for (TermEmulator.Row r : emu.hist) r.dirty = true;
            }
        }
        lastBarKey = "";
        requestRender();
    }

    private void setTermFont(int sp, boolean toast) {
        fontSp = clamp(sp, 10, 18);
        Store.sp().edit().putInt("term_font_sp", fontSp).apply();
        tv.setTextSize(fontSp);
        if (toast) Ui.toast(this, "字号 " + fontSp + "sp");
        scheduleResize();
        requestRender();
    }

    private void cycleTheme() {
        int idx = 0;
        for (int i = 0; i < THEMES.length; i++) {
            if (THEMES[i].name.equals(theme.name)) idx = i;
        }
        theme = THEMES[(idx + 1) % THEMES.length];
        Store.sp().edit().putString("term_theme_v3", theme.name).apply();
        applyTheme();
        Ui.toast(this, "配色：" + theme.label);
    }

    // ================= 侧滑抽屉菜单 =================

    private void openDrawer() {
        if (drawerOpen) return;
        drawerOpen = true;
        drawerOverlay = new FrameLayout(this);
        drawerOverlay.setBackgroundColor(0x8C101014);
        drawerOverlay.setOnClickListener(v -> closeDrawer());
        drawerPanel = Ui.vbox(this);
        GradientDrawable panelBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{theme.bar, theme.bg});
        panelBg.setCornerRadius(Ui.dp(Ui.R_CARD));
        panelBg.setStroke(Math.max(1, Ui.dp(1)),
                (theme.barTx & 0x00FFFFFF) | 0x33000000);
        drawerPanel.setBackground(panelBg);
        drawerPanel.setPadding(Ui.dp(18), Ui.dp(16), Ui.dp(18), Ui.dp(14));
        drawerPanel.setClickable(true);
        buildMenu(drawerPanel);
        int width = Math.min(Ui.dp(380),
                (int) (getResources().getDisplayMetrics().widthPixels * 0.84f));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(width, -1);
        lp.gravity = Gravity.END;
        int sbId = getResources().getIdentifier(
                "status_bar_height", "dimen", "android");
        lp.topMargin = (sbId > 0
                ? getResources().getDimensionPixelSize(sbId) : 0) + Ui.dp(10);
        lp.bottomMargin = Ui.dp(10);
        lp.rightMargin = Ui.dp(10);
        drawerOverlay.addView(drawerPanel, lp);
        frame.addView(drawerOverlay, new FrameLayout.LayoutParams(-1, -1));
        drawerPanel.setTranslationX(width);
        drawerPanel.animate().translationX(0).setDuration(Ui.DUR).setInterpolator(Ui.EASE).start();
        drawerOverlay.setAlpha(0f);
        drawerOverlay.animate().alpha(1f).setDuration(Ui.DUR).setInterpolator(Ui.EASE).start();
    }

    private void closeDrawer() {
        if (!drawerOpen || drawerOverlay == null) return;
        drawerOpen = false;
        final FrameLayout overlay = drawerOverlay;
        final LinearLayout panel = drawerPanel;
        drawerOverlay = null;
        drawerPanel = null;
        panel.animate().translationX(panel.getWidth()).setDuration(Ui.DUR_FAST).setInterpolator(Ui.EASE)
                .withEndAction(() -> frame.removeView(overlay)).start();
        overlay.animate().alpha(0f).setDuration(Ui.DUR_FAST).setInterpolator(Ui.EASE).start();
    }

    private void buildMenu(LinearLayout panel) {
        TextView t = Ui.tvb(this, "终端菜单", 16.5f, theme.barTx);
        panel.addView(t, Ui.lp(-1, -2));
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = Ui.vbox(this);
        scroll.addView(list, new ViewGroup.LayoutParams(-1, -2));
        panel.addView(scroll, Ui.lpmw(-1, 0, 1, 0, 6, 0, 0));
        // weight 撑满剩余高度
        ((LinearLayout.LayoutParams) scroll.getLayoutParams()).weight = 1;

        list.addView(menuRow("sparkle", "AI 协助", "带当前屏幕内容问 AI", this::openAi));
        list.addView(menuRow("copy", "复制全部输出", "屏幕 + 回滚内容", this::copyAll));
        list.addView(menuRow("paste", "粘贴", "写入提示符，不自动执行", () -> doPaste(false)));
        list.addView(menuRow("play", "粘贴并执行", "粘贴并按回车", () -> doPaste(true)));
        list.addView(menuRow("select", selecting ? "退出选择文字" : "选择文字",
                selecting ? "当前已开启选择模式，点此退出" : "长按文字拖动选择复制",
                () -> setSelecting(!selecting)));
        list.addView(menuRow("keyboard", "呼出键盘", null, this::showKb));
        list.addView(menuRow("trash", "清屏", "等同于 clear", this::doClearScreen));
        list.addView(menuRow("pen", "字号：" + fontSp + "sp（点一下 +1）",
                "也可双指捏合调整，下次进入也保持", () -> {
                    int sp = fontSp + 1;
                    if (sp > 18) sp = 11;
                    setTermFont(sp, true);
                }));
        list.addView(menuRow("moon", "配色：" + theme.label, "点一下切换，共 6 种（黑金/浅色…）",
                this::cycleTheme));
        list.addView(menuRow("grid", "全部命令清单", "全部 busybox 命令（cmds）",
                () -> { send("cmds\r"); wakeBottom(); }));
        list.addView(menuRow("info", "系统信息", "uname / 内存 / 磁盘 / 网络（sysinfo）",
                () -> { send("sysinfo\r"); wakeBottom(); }));
        list.addView(menuRow("history", "历史命令", "最近执行过的命令（fc -l）",
                () -> { send("fc -l\r"); wakeBottom(); }));
        list.addView(menuRow("fileText", "工具说明", "README-终端.txt",
                () -> { send("cat README-终端.txt\r"); wakeBottom(); }));
        list.addView(menuRow("info", "使用说明", "手势、快捷键与限制", this::showTips));
        list.addView(menuRow("shuffle", "重启 shell", "结束当前 shell 重新启动", this::restartShell));
        list.addView(menuRow("alert", "重置终端", "重新安装 busybox/pty 并清空家目录",
                this::confirmReset));

        TextView close = Ui.tvb(this, "关闭", 13f, theme.barTx);
        close.setGravity(Gravity.CENTER);
        close.setMinHeight(Ui.dp(44));
        close.setPadding(Ui.dp(14), Ui.dp(11), Ui.dp(14), Ui.dp(11));
        close.setBackground(Ui.round((theme.barTx & 0x00FFFFFF) | 0x22000000, Ui.R_CHIP));
        close.setClickable(true);
        close.setOnClickListener(v -> closeDrawer());
        panel.addView(close, Ui.lpm(-1, Ui.dp(44), 0, 10, 0, 0));
    }

    private View menuRow(String icon, String title, String sub, Runnable action) {
        LinearLayout rowBox = Ui.hbox(this);
        rowBox.setMinimumHeight(Ui.dp(48));
        rowBox.setGravity(Gravity.CENTER_VERTICAL);
        rowBox.setPadding(0, Ui.dp(10), 0, Ui.dp(10));
        rowBox.setClickable(true);
        // 统一自绘线条图标，不再用 Unicode 符号（各机型字形/emoji 化不一致）
        IconView ic = Ui.icon(this, icon, theme.key, 20);
        rowBox.addView(ic, Ui.lpm(Ui.dp(20), Ui.dp(20), 6, 0, 6, 0));
        LinearLayout mid = Ui.vbox(this);
        mid.addView(Ui.tv(this, title, 13.5f, theme.barTx), Ui.lp(-1, -2));
        if (sub != null) {
            mid.addView(Ui.tv(this, sub, 10.5f, theme.barSub),
                    Ui.lpm(-1, -2, 0, 2, 0, 0));
        }
        rowBox.addView(mid, Ui.lpmw(0, -2, 1, 8, 0, 0, 0));
        rowBox.setOnClickListener(v -> {
            if (title.startsWith("字号：") || title.startsWith("配色：")) {
                action.run();
                if (drawerPanel != null) {
                    drawerPanel.removeAllViews();
                    buildMenu(drawerPanel);
                }
            } else {
                closeDrawer();
                handler.postDelayed(action, 60);
            }
        });
        return rowBox;
    }

    private void showTips() {
        String msg = "操作\n"
                + "· 轻点屏幕：呼出键盘\n"
                + "· 上下滑动：翻看历史输出\n"
                + "· 长按文字：拖动选择复制；顶栏复制图标复制全部\n"
                + "· 底部按键栏可左右滑动：Esc / :wq / :q! / Tab / Alt / Ctrl 系列 / 方向键\n"
                + "· Alt 键：先点 Alt，再打一个字 = Alt+该字\n"
                + "· 快捷命令条点一下直接执行；双指捏合调整字号\n"
                + "· ↑↓ 翻历史命令，Tab 补全文件名/命令，Ctrl-R 搜历史\n"
                + "· 已预置别名 ll/la/.. /cls/ports/mem/disk，函数 mkcd/extract/bak/ff/calc/serve\n"
                + "· 输入 help 看常用命令，cmds 看全部 busybox 命令\n\n"
                + "限制\n"
                + "· 没有 root：apt、systemctl、docker 等用不了（敲了会提示替代）\n"
                + "· 没有 git/python/curl：下载用 wget，编辑用 vi，算数用 calc\n"
                + "· 只能操作终端家目录（工作区守卫），卸载应用会清除终端文件";
        Ui.infoDialog(this, "终端使用说明", msg);
    }

    private void confirmReset() {
        Ui.confirmDialog(this, "重置终端",
                "将删除已安装的 pty / busybox 和终端家目录里的文件，"
                        + "并重启 shell（会重新安装，约 1~2 秒）。",
                "取消", "确定", true, this::resetTerminal);
    }

    private void resetTerminal() {
        Store.sp().edit().putBoolean("term_tips_shown", false).apply();
        sessionGen++; // 作废在途 install/start，与 wipe 串行不打架
        lifecycleExec.execute(() -> {
            if (session != null) session.wipeInstalled();
            handler.post(() -> {
                if (destroyed) return;
                synchronized (emuLock) {
                    if (emu != null) emu.initGrid(emu.rows, emu.cols);
                }
                atBottom = true;
                startSessionFresh();
                Ui.toast(this, "正在重新安装终端…");
            });
        });
    }

    private void restartShell() {
        if (session != null) session.destroy();
        synchronized (emuLock) {
            if (emu != null) emu.initGrid(emu.rows, emu.cols);
        }
        atBottom = true;
        startSessionFresh();
    }

    // ================= 会话启动 / 初始化 =================

    private int[] computeGrid() {
        Paint p = new Paint();
        p.setTypeface(Typeface.MONOSPACE);
        p.setTextSize(fontSp * getResources().getDisplayMetrics().scaledDensity);
        // 单元格宽取等宽 advance（10 个 M 平均，避单字取整）与中文双宽
        // advance/2 的较大者；➜ 是回退字体字形不计入，否则列数被压小一截
        float charW = Math.max(1f, p.measureText("MMMMMMMMMM") / 10f);
        charW = Math.max(charW, p.measureText("你") / 2f);
        int w = sv.getWidth() - sv.getPaddingLeft() - sv.getPaddingRight();
        int h = sv.getHeight() - sv.getPaddingTop() - sv.getPaddingBottom();
        if (w <= 0) w = getResources().getDisplayMetrics().widthPixels - Ui.dp(20);
        if (h <= 0) h = getResources().getDisplayMetrics().heightPixels - Ui.dp(180);
        // 再留 1 列安全边距：cols*charW 恰等于可用宽时 shell 行编辑会横滚出 '<'
        int cols = Math.max(20, (int) (w / charW) - 1);
        int rowH = Math.max(10, tv.getLineHeight());
        int rows = Math.max(10, h / rowH);
        return new int[]{cols, rows};
    }

    private void startSession() {
        if (sessionStarted || destroyed) return;
        sessionStarted = true;
        int[] g = computeGrid();
        synchronized (emuLock) {
            emu = new TermEmulator(g[1], g[0], new TermEmulator.Listener() {
                @Override public void onResponse(String s) { send(s); }
                @Override public void onTitle(String title) {
                    handler.post(() -> titleTx.setText(title));
                }
                @Override public void onBell() { /* 静默 */ }
                @Override public void onClipboard(String text) {
                    handler.post(() -> {
                        android.content.ClipboardManager cm = (android.content.ClipboardManager)
                                getSystemService(CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(
                                android.content.ClipData.newPlainText("terminal", text));
                        Ui.toast(TerminalActivity.this, "已复制到剪贴板（OSC 52）");
                    });
                }
            });
            emu.themeBg = theme.bg;
            emu.themeFg = theme.fg;
        }
        session = new PtySession(this, new PtySession.Listener() {
            @Override public void onOutput(String text) {
                synchronized (pendingOutput) {
                    pendingOutput.append(text);
                    int avail = pendingOutput.length() - pendingPos;
                    if (avail > 1024 * 1024) {
                        // 背压兜底：reader 已暂停读仍超 1MB 才丢最旧整行
                        int cut = pendingOutput.indexOf("\n",
                                pendingPos + avail / 2);
                        pendingPos = cut >= 0 ? cut + 1
                                : pendingPos + avail / 2;
                    }
                    if (drainScheduled) return;
                    drainScheduled = true;
                }
                handler.postDelayed(TerminalActivity.this::drainOutput, 16);
            }
            @Override public int backlog() {
                synchronized (pendingOutput) {
                    return pendingOutput.length() - pendingPos;
                }
            }
            @Override public void onExit() {
                handler.post(() -> {
                    if (destroyed) return;
                    subTx.setText("shell 已退出 · 菜单里可重启");
                    Ui.toast(TerminalActivity.this, "shell 已退出");
                });
            }
        });
        startSessionFresh();
    }

    /** installEnv + 启动 PTY（首次/重启/重置共用），后台线程执行安装 */
    private void startSessionFresh() {
        initStarted = false;
        initDone = false;
        initTries = 0;
        final int cols, rows;
        synchronized (emuLock) {
            cols = emu != null ? emu.cols : 60;
            rows = emu != null ? emu.rows : 24;
        }
        final int gen = ++sessionGen;
        lifecycleExec.execute(() -> {
            try {
                if (gen != sessionGen || destroyed) return;
                session.installEnv();
                // 安装期间被重启/重置/退出：不再启动，防孤儿 PTY
                if (gen != sessionGen || destroyed) return;
                session.start(cols, rows);
                handler.postDelayed(() -> {
                    if (!initStarted && !destroyed) {
                        initStarted = true;
                        applyPlainPrompt();
                    }
                }, 4000);
            } catch (Exception e) {
                handler.post(() -> {
                    if (destroyed || gen != sessionGen) return;
                    tv.setText("终端启动失败：" + e.getMessage());
                    Ui.toast(this, "终端启动失败：" + e.getMessage());
                });
            }
        });
    }

    // 提示符出现后注入环境：LANG/TERM/历史 + source .shrc（纯文本 PS1/别名/横幅），
    // 反复尝试直到提示符真的变纯文本（或尝试 4 次），然后填入预填命令
    private void tryInitPrompt() {
        if (initStarted || emu == null) return;
        synchronized (emuLock) {
            String row = emu.rowText(emu.curR);
            if (!row.contains("➜")) return;
        }
        initStarted = true;
        handler.postDelayed(this::applyPlainPrompt, 400);
    }

    private void applyPlainPrompt() {
        if (destroyed || session == null) return;
        initTries++;
        // 短提示符：home→~，子目录 ~/相对，其它长路径中间截断（≤28 字）。
        // 原 PS1 靠 sed s|^$HOME|~|，HOME 与 pwd 前缀不一致（/data/data 与
        // /data/user/0 互为软链）时替换失效，长路径撑满行宽致 shell 横滚吃首字。
        String pp = "__pp(){ p=$PWD; case \"$p\" in \"$HOME\") p='~';;"
                + " \"$HOME\"/*) p=\"~${p#$HOME}\";;"
                + " */files/home) p='~';;"
                + " */files/home/*) p=\"~/${p##*/files/home/}\";; esac;"
                + " if [ ${#p} -gt 28 ]; then"
                + " p=\"$(printf %s \"$p\"|cut -c1-12)…$(printf %s \"$p\"|tail -c 13)\";"
                + " fi; printf %s \"$p\"; };";
        send("export LANG=C.UTF-8 LC_ALL=C.UTF-8 TERM=xterm-256color;"
                + "HISTFILE=$HOME/.sh_history;HISTSIZE=500;" + pp
                + "printf '\\033[H\\033[2J';. $HOME/.shrc;"
                + "PS1='➜ $(__pp) '\r");
        requestRender();
        handler.postDelayed(() -> {
            if (destroyed) return;
            boolean ok = false;
            synchronized (emuLock) {
                if (emu != null) {
                    String row = emu.rowText(emu.curR);
                    // 横幅出现 = .shrc 已执行，绝不重发（重发会叠出第二行提示符）；
                    // 短提示符行以 ➜ ~ 开头为就绪标志
                    boolean banner = emu.allText(0).contains("busybox 环境");
                    ok = (banner || row.startsWith("➜ ~"))
                            && !row.contains(".shrc") && !row.contains("__pp");
                    if (ok) emu.hist.clear(); // 丢掉初始化回显/旧长提示符的回滚
                }
            }
            if (ok || initTries >= 4) {
                initDone = true;
                requestRender();
                String pf = prefill;
                prefill = null;
                // 等 shell 提示符真正就绪再填：太早发首字会被行编辑初始化吞掉
                handler.postDelayed(() -> {
                    if (destroyed) return;
                    if (pf != null) sendPrefill(pf, prefillRun);
                    else consumeTermPrefill();
                }, 300);
            } else {
                applyPlainPrompt();
            }
        }, 1300);
    }

    /** 预填清洗：保留完整多行（heredoc 脚本不能截断）；含 usage 占位符一律不进终端 */
    private static String sanitizePrefill(String text) {
        if (text == null) return null;
        String t = text.replace("\r\n", "\n").trim();
        if (t.isEmpty()) return null;
        if (t.matches(".*\\[[^\\]]*(选项|参数|变量|文件|目录|路径|名称|模式)[^\\]]*\\].*")) {
            return null;
        }
        if (t.matches(".*\\[[A-Z][A-Z0-9_ ]*\\].*")) return null;
        return t;
    }

    /**
     * 安全预填：先发 Ctrl-U 清当前行（shell 未就绪时它作牺牲字节，
     * 避免预填首字被吞），稍等再发正文。回填 term_prefill 同理。
     */
    private void sendPrefill(String text, boolean run) {
        String pf = sanitizePrefill(text);
        if (pf == null) {
            // 不静默吞掉：告诉用户为什么没填入（占位符/空命令）
            Ui.toast(this, "命令含占位符，未填入终端，替换后再执行");
            return;
        }
        send("\u0015");
        handler.postDelayed(() -> {
            if (destroyed) return;
            if (pf.contains("\n")) {
                // 多行脚本逐行送入：中间行回车推进 heredoc，末行不自动执行
                // （除非明确 run），避免截断后卡在续行提示符
                String[] lines = pf.split("\n", -1);
                for (int i = 0; i < lines.length; i++) {
                    boolean last = i == lines.length - 1;
                    send(lines[i] + (!last || run ? "\r" : ""));
                }
            } else {
                send(pf + (run ? "\r" : ""));
            }
            resetIme();
            wakeBottom();
        }, 180);
        wakeBottom();
    }

    /** AI 页「一键运行」回填（prefs term_prefill）：清行后填入，不自动执行除非标记 run */
    private void consumeTermPrefill() {
        SharedPreferences sp = Store.sp();
        String v = sp.getString("term_prefill", "");
        if (v == null || v.isEmpty()) return;
        String run = sp.getString("term_prefill_run", "");
        sp.edit().remove("term_prefill").remove("term_prefill_run").apply();
        sendPrefill(v, "1".equals(run));
    }

    private void send(String text) {
        if (session != null) session.send(text);
    }

    // ================= 尺寸变化 -> 通知 PTY =================

    private final Runnable resizeRunnable = this::doResize;

    private void scheduleResize() {
        if (!sessionStarted || destroyed) return;
        handler.removeCallbacks(resizeRunnable);
        handler.postDelayed(resizeRunnable, 300);
    }

    private void doResize() {
        if (destroyed || emu == null || session == null || !session.isRunning()) return;
        int[] g = computeGrid();
        final int cols = g[0], rows = g[1];
        synchronized (emuLock) {
            if (emu.cols == cols && emu.rows == rows) return;
            if (emu.cols == cols && !emu.isFullScreenApp()) {
                // 键盘开合只改行数：只改模拟器网格，不 stty 发 SIGWINCH，
                // 否则 mksh 在新行重绘提示符，屏幕上叠出两行提示符
                // 底部锚定：原本在底部才跟随底部；上滑看历史时保持原滚动位置，
                // 键盘开合不再把人拽回底部
                int keepY = sv.getScrollY();
                emu.resize(rows, cols);
                requestRender();
                if (!atBottom) sv.post(() -> sv.scrollTo(0, keepY));
                return;
            }
        }
        new Thread(() -> {
            boolean ok = session.resize(cols, rows);
            if (!ok || destroyed) return; // 回退：固定网格 + 滚动视口
            handler.post(() -> {
                int keepY = sv.getScrollY();
                synchronized (emuLock) {
                    if (emu != null) emu.resize(rows, cols);
                }
                requestRender();
                if (!atBottom) sv.post(() -> sv.scrollTo(0, keepY));
            });
        }, "term-resize").start();
    }

    // ================= 渲染 =================

    private void drainOutput() {
        // 时间片分片喂模拟器：每片 16KB、单帧预算 8ms/上限 128KB，
        // 洪泛输出不长时间占主线程；剩余积压下帧继续（reader 背压限速）
        long deadline = System.nanoTime() + 8_000_000L;
        int fed = 0;
        boolean more;
        while (true) {
            String chunk;
            synchronized (pendingOutput) {
                int avail = pendingOutput.length() - pendingPos;
                int n = Math.min(avail, 16 * 1024);
                chunk = n > 0 ? pendingOutput.substring(pendingPos, pendingPos + n) : "";
                pendingPos += n;
                if (pendingPos >= pendingOutput.length()) {
                    pendingOutput.setLength(0);
                    pendingPos = 0;
                } else if (pendingPos > 256 * 1024) {
                    pendingOutput.delete(0, pendingPos);
                    pendingPos = 0;
                }
                more = pendingOutput.length() - pendingPos > 0;
                drainScheduled = more;
            }
            if (chunk.isEmpty()) break;
            synchronized (emuLock) {
                if (emu != null) emu.feed(chunk);
            }
            fed += chunk.length();
            if (!more || fed >= 128 * 1024 || System.nanoTime() >= deadline) break;
        }
        if (fed > 0) {
            tryInitPrompt();
            requestRender();
        }
        if (more && !destroyed) handler.postDelayed(this::drainOutput, 16);
    }

    private long syncSince;
    private void requestRender() {
        if (renderPending || destroyed) return;
        renderPending = true;
        handler.postDelayed(() -> {
            renderPending = false;
            boolean sync;
            synchronized (emuLock) { sync = emu != null && emu.syncOutput; }
            long now = System.currentTimeMillis();
            if (sync && syncSince == 0) syncSince = now;
            // DEC 2026 同步输出：攒帧到关闭再画，最多等 150ms 防程序忘记关闭冻屏
            if (sync && now - syncSince < 150) { requestRender(); return; }
            syncSince = 0;
            render();
        }, 30);
    }

    private void render() {
        if (emu == null || destroyed) return;
        if (selecting) { updateSubBar(); return; } // 选字期间冻结画面，防选区被重绘清掉
        SpannableStringBuilder ssb;
        boolean stick;
        synchronized (emuLock) {
            int hn = emu.histCount();
            int endIdx = hn + emu.lastRenderRow();
            int tailStart = Math.max(0, endIdx - MAX_RENDER_LINES + 1);
            int startIdx = renderStartOverride >= 0
                    ? Math.min(renderStartOverride, tailStart) : tailStart;
            long sig = ((long) emu.version << 32) ^ (startIdx * 131L + endIdx)
                    ^ (fontSp * 17L) ^ theme.bg;
            if (sig == lastRenderSig) { // 无变化：只闪光标，不重建整屏
                tv.invalidate();
                updateSubBar();
                return;
            }
            lastRenderSig = sig;
            lastStartIdx = startIdx;
            StringBuilder sb = new StringBuilder();
            List<TermEmulator.Row> lines = new ArrayList<>();
            for (int i = startIdx; i <= endIdx; i++) {
                TermEmulator.Row row = emu.lineAt(i);
                lines.add(row);
                if (i > startIdx) sb.append('\n');
                sb.append(row != null && row.str != null ? row.str : "");
            }
            ssb = new SpannableStringBuilder(sb.toString());
            int off = 0;
            int cursorAt = -1;
            int cursorLine = hn + emu.curR;
            for (int i = 0; i < lines.size(); i++) {
                TermEmulator.Row row = lines.get(i);
                if (row != null && row.spans != null) {
                    for (TermEmulator.Span sp : row.spans) {
                        int a = off + sp.s, b = off + sp.e;
                        if (a < 0 || b > ssb.length() || a >= b) continue;
                        if (sp.fg >= 0) {
                            ssb.setSpan(new ForegroundColorSpan(sp.fg), a, b,
                                    SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
                        }
                        if (sp.bg >= 0) {
                            ssb.setSpan(new BackgroundColorSpan(sp.bg), a, b,
                                    SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
                        }
                        if ((sp.at & 1) != 0) {
                            ssb.setSpan(new StyleSpan(Typeface.BOLD), a, b,
                                    SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
                        }
                        if ((sp.at & 4) != 0) {
                            ssb.setSpan(new StyleSpan(Typeface.ITALIC), a, b,
                                    SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
                        }
                        if ((sp.at & 8) != 0) {
                            ssb.setSpan(new UnderlineSpan(), a, b,
                                    SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
                        }
                        if ((sp.at & 32) != 0) {
                            ssb.setSpan(new StrikethroughSpan(), a, b,
                                    SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
                        }
                        if (sp.link != null) { // OSC 8：下划线+链接色，长按选字复制仍可用
                            ssb.setSpan(new UnderlineSpan(), a, b,
                                    SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
                            ssb.setSpan(new ForegroundColorSpan(0xFF6FB3FF), a, b,
                                    SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
                        }
                    }
                }
                if (emu.cursorVisible && cursorLine == startIdx + i) {
                    cursorAt = off + emu.cursorOffsetInRow();
                }
                off += (row != null && row.str != null ? row.str.length() : 0) + 1;
            }
            // 光标改 onDraw 覆盖绘制（闪烁不触发整屏重建）；只落在真实字符格
            cursorDrawAt = cursorAt >= 0 && cursorAt + 1 <= ssb.length()
                    && ssb.charAt(cursorAt) != '\n' ? cursorAt : -1;
            cursorDrawStyle = emu.cursorStyle;
            stick = atBottom && !emu.isFullScreenApp();
        }
        tv.setText(ssb);
        if (stick) {
            sv.post(() -> sv.scrollTo(0, tv.getHeight()));
        }
        updateSubBar();
    }

    private void updateSubBar() {
        String key;
        synchronized (emuLock) {
            boolean full = emu != null && emu.isFullScreenApp();
            key = selecting ? "sel" : (atBottom || full ? "bot" : "up");
        }
        if (key.equals(lastBarKey)) return;
        lastBarKey = key;
        if (selecting) {
            subTx.setText("选择模式：拖动手柄调整，点复制");
            subTx.setTextColor(0xFF8AD0FF);
        } else if ("up".equals(key)) {
            subTx.setText("↓ 点这里回到底部");
            subTx.setTextColor(0xFFF5C451);
        } else {
            subTx.setText("轻点输入 · 上滑看历史");
            subTx.setTextColor(theme.barSub);
        }
        updateBottomBtn();
    }

    private void updateBottomBtn() {
        boolean full;
        synchronized (emuLock) {
            full = emu != null && emu.isFullScreenApp();
        }
        bottomBtn.setVisibility(!atBottom && !full && !selecting
                ? View.VISIBLE : View.GONE);
    }

    private void wakeBottom() {
        cursorOn = true;
        synchronized (emuLock) {
            if (emu != null && emu.isFullScreenApp()) {
                bottomBtn.setVisibility(View.GONE);
                return;
            }
        }
        atBottom = true;
        renderStartOverride = -1;
        lastBarKey = "";
        sv.post(() -> sv.scrollTo(0, tv.getHeight()));
        requestRender();
    }

    private final Runnable blinkRunnable = new Runnable() {
        @Override public void run() {
            if (!resumed || destroyed) return;
            synchronized (emuLock) {
                if (emu == null || !emu.cursorBlink) {
                    cursorOn = true;
                } else if (!selecting) {
                    cursorOn = !cursorOn;
                }
            }
            requestRender();
            handler.postDelayed(this, 530);
        }
    };

    // ================= 输入 =================

    private boolean imeSending;
    private String imeBase = SENT;

    private void resetIme() {
        imeSending = true;
        ime.setText(SENT);
        ime.setSelection(1);
        imeSending = false;
        imeBase = SENT;
    }

    private void showKb() {
        if (selecting) setSelecting(false);
        ime.setFocusableInTouchMode(true);
        ime.requestFocus();
        InputMethodManager imm = (InputMethodManager)
                getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(ime, 0);
    }

    private void hideKb() {
        InputMethodManager imm = (InputMethodManager)
                getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(ime.getWindowToken(), 0);
    }

    private void doEnter() {
        long t = System.currentTimeMillis();
        if (t - lastEnter < 60) return;
        lastEnter = t;
        send("\r");
        resetIme();
        wakeBottom();
    }

    private void bindIme() {
        resetIme();
        ime.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { }
            @Override public void onTextChanged(CharSequence s, int start,
                                                int before, int count) {
                if (imeSending) return;
                // 拼音组词未上屏时不发送
                int cs = -1, ce = -1;
                if (s instanceof android.text.Spannable) {
                    cs = BaseInputConnection.getComposingSpanStart(
                            (android.text.Spannable) s);
                    ce = BaseInputConnection.getComposingSpanEnd(
                            (android.text.Spannable) s);
                }
                if (cs != -1 && ce != -1 && ce > cs) return;
                String now = s.toString();
                if (now.equals(imeBase)) return;
                if (now.isEmpty()) {
                    // 退格把哨兵也删了 = 空行上按退格
                    send("\u007F");
                    resetIme();
                    wakeBottom();
                    return;
                }
                String a = stripSent(now);
                String b = stripSent(imeBase);
                int m = Math.min(a.length(), b.length());
                int p = 0;
                while (p < m && a.charAt(p) == b.charAt(p)) p++;
                String del = b.substring(p);
                String add = a.substring(p);
                // 输入法智能标点会吃掉前面的空格，不是用户退格
                if (del.equals(" ") && !add.isEmpty()) del = "";
                for (int i = 0; i < del.codePointCount(0, del.length()); i++) {
                    send("\u007F");
                }
                if (!add.isEmpty()) sendImeAdd(add);
                if (!del.isEmpty() || !add.isEmpty()) wakeBottom();
                // 换行已转回车发送，隐藏框回到哨兵，避免后续 diff 错位
                if (indexOfNewline(add) >= 0 || now.length() > 400) resetIme();
                else imeBase = now;
            }
        });
        ime.setOnEditorActionListener((v, actionId, event) -> {
            doEnter();
            return true;
        });
        ime.setOnKeyListener((v, code, ev) -> {
            if (ev.getAction() != KeyEvent.ACTION_DOWN) {
                return code == KeyEvent.KEYCODE_ENTER
                        || code == KeyEvent.KEYCODE_DEL;
            }
            // 硬件键盘 Ctrl+字母 / Alt+字母 直达终端
            if (ev.isCtrlPressed() && code >= KeyEvent.KEYCODE_A
                    && code <= KeyEvent.KEYCODE_Z) {
                send(String.valueOf((char) (code - KeyEvent.KEYCODE_A + 1)));
                wakeBottom();
                return true;
            }
            if (ev.isAltPressed() && code >= KeyEvent.KEYCODE_A
                    && code <= KeyEvent.KEYCODE_Z) {
                send("\u001b" + (char) ('a' + code - KeyEvent.KEYCODE_A));
                wakeBottom();
                return true;
            }
            int mod = modParam(ev); // xterm 修饰参数：1无 2Shift 3Alt 4S+A 5Ctrl 6S+C 7A+C 8全
            if (code >= KeyEvent.KEYCODE_F1 && code <= KeyEvent.KEYCODE_F12) {
                send(fKeySeq(code - KeyEvent.KEYCODE_F1 + 1, mod));
                wakeBottom(); return true;
            }
            // Ctrl+符号：Ctrl-[ =Esc、Ctrl-]、Ctrl-\\、Ctrl-空格=NUL 等
            if (ev.isCtrlPressed()) {
                int u = ev.getUnicodeChar(0);
                if (u >= 0x40 && u <= 0x5F) { send(String.valueOf((char) (u - 0x40))); return true; }
                if (code == KeyEvent.KEYCODE_SPACE) { send("\u0000"); return true; }
                if (code == KeyEvent.KEYCODE_DEL) { send("\u0008"); wakeBottom(); return true; }
            }
            if (ev.isAltPressed()) { // Alt+任意可打印字符 = Esc 前缀（不止字母）
                int u = ev.getUnicodeChar(ev.getMetaState()
                        & ~KeyEvent.META_ALT_ON & ~KeyEvent.META_ALT_LEFT_ON
                        & ~KeyEvent.META_ALT_RIGHT_ON);
                if (u >= 0x20 && u < 0x7F) {
                    send("\u001b" + (char) u); wakeBottom(); return true;
                }
            }
            switch (code) {
                case KeyEvent.KEYCODE_ENTER: doEnter(); return true;
                case KeyEvent.KEYCODE_FORWARD_DEL: send(tildeSeq(3, mod)); return true;
                case KeyEvent.KEYCODE_MOVE_HOME: send(cursorSeqMod('H', mod)); return true;
                case KeyEvent.KEYCODE_MOVE_END: send(cursorSeqMod('F', mod)); return true;
                case KeyEvent.KEYCODE_PAGE_UP: send(tildeSeq(5, mod)); return true;
                case KeyEvent.KEYCODE_PAGE_DOWN: send(tildeSeq(6, mod)); return true;
                case KeyEvent.KEYCODE_DEL: send("\u007F"); wakeBottom(); return true;
                case KeyEvent.KEYCODE_DPAD_UP: send(cursorSeqMod('A', mod)); return true;
                case KeyEvent.KEYCODE_DPAD_DOWN: send(cursorSeqMod('B', mod)); return true;
                case KeyEvent.KEYCODE_DPAD_LEFT: send(cursorSeqMod('D', mod)); return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT: send(cursorSeqMod('C', mod)); return true;
                case KeyEvent.KEYCODE_TAB:
                    send(ev.isShiftPressed() ? "\u001b[Z" : "\t"); return true; // Shift-Tab 反向补全
                case KeyEvent.KEYCODE_ESCAPE: send("\u001b"); return true;
                case KeyEvent.KEYCODE_INSERT: send(tildeSeq(2, mod)); return true;
                default: return false;
            }
        });
    }

    /**
     * 发送输入法上屏文本：换行字符 = 回车；多行粘贴逐行完整发送不截断
     * （末行无换行则只填入不执行，与菜单粘贴语义一致）。
     * 中文组词中不走这里——onTextChanged 先按 composing span 拦截，commit 后才发送。
     */
    private void sendImeAdd(String add) {
        boolean alt = altPending;
        if (alt) setAltPending(false);
        String[] parts = add.split("\\r\\n|\\r|\\n", -1);
        for (int i = 0; i < parts.length; i++) {
            if (!parts[i].isEmpty()) {
                send((alt && i == 0 ? "\u001b" : "") + parts[i]);
            }
            if (i < parts.length - 1) {
                lastEnter = System.currentTimeMillis();
                send("\r");
            }
        }
    }

    private static String stripSent(String t) {
        return t.startsWith(SENT) ? t.substring(SENT.length()) : t;
    }
    private static int indexOfNewline(String s) {
        int a = s.indexOf('\n'), b = s.indexOf('\r');
        if (a < 0) return b;
        if (b < 0) return a;
        return Math.min(a, b);
    }

    private boolean appCursorOn() {
        synchronized (emuLock) { return emu != null && emu.appCursor; }
    }
    private String cursorSeq(char fin) {
        return TermKeys.cursorSeq(fin, appCursorOn());
    }
    private static int modParam(KeyEvent ev) {
        return TermKeys.modParam(ev.isShiftPressed(),
                ev.isAltPressed(), ev.isCtrlPressed());
    }
    private String cursorSeqMod(char fin, int mod) {
        return TermKeys.cursorSeqMod(fin, mod, appCursorOn());
    }
    private static String tildeSeq(int n, int mod) {
        return TermKeys.tildeSeq(n, mod);
    }
    static String fKeySeq(int n, int mod) {
        return TermKeys.fKeySeq(n, mod);
    }

    private void setAltPending(boolean on) {
        altPending = on;
        if (altKeyView != null) {
            altKeyView.setBackground(on ? Ui.btnBg(0xFFC9A86A, 6)
                    : Ui.flatKeyBg(theme.bar));
            altKeyView.setTextColor(on ? 0xFF2A2A30 : theme.key);
        }
    }

    private void onKeyBar(String name) {
        if (!"Alt".equals(name) && altPending) setAltPending(false);
        switch (name) {
            case "菜单": openDrawer(); return;
            case "Tab": send("\t"); break;
            case "Alt":
                setAltPending(!altPending);
                Ui.toast(this, altPending ? "Alt 已按下，再打一个字" : "Alt 已取消");
                break;
            case "Ctrl-C": send("\u0003"); break;
            case "Ctrl-D": send("\u0004"); break;
            case "Ctrl-Z": send("\u001A"); break;
            case "Ctrl-L": send("\u000C"); break;
            case "Ctrl-R": send("\u0012"); break;
            case "Ctrl-A": send("\u0001"); break;
            case "Ctrl-E": send("\u0005"); break;
            case "Ctrl-U": send("\u0015"); break;
            case "Ctrl-K": send("\u000B"); break;
            case "Ctrl-W": send("\u0017"); break;
            case "Ctrl-N": send("\u000E"); break;
            case "Ctrl-P": send("\u0010"); break;
            case "Ctrl-B": send("\u0002"); break;
            case "Ctrl-F": send("\u0006"); break;
            case "Ctrl-T": send("\u0014"); break;
            case "Del": send("\u001b[3~"); break;
            case "Esc": send("\u001b"); break;
            case ":wq": case ":q!": {
                // Esc 与命令分开发：连在一起会被 vi 的转义序列解析吞掉
                String cmd = name + "\r";
                send("\u001b");
                handler.postDelayed(() -> send(cmd), 220);
                break;
            }
            case "↑": send(cursorSeq('A')); break;
            case "↓": send(cursorSeq('B')); break;
            case "←": send(cursorSeq('D')); break;
            case "→": send(cursorSeq('C')); break;
            case "Home": send(cursorSeq('H')); break;
            case "End": send(cursorSeq('F')); break;
            case "PgUp": send("\u001b[5~"); break;
            case "PgDn": send("\u001b[6~"); break;
            case "|": case "/": case "-": case "~": case "_": case ".":
            case ":": case "$": case "*": case "&": case ">": case "<":
            case "=": case "\"": case "'": case ";": send(name); break;
            case "清屏": doClearScreen(); break;
            default:
                if (name.length() >= 2 && name.charAt(0) == 'F') {
                    try { send(fKeySeq(Integer.parseInt(name.substring(1)), 1)); }
                    catch (NumberFormatException ignored) {}
                }
                break;
        }
        wakeBottom();
        resetIme();
        ime.requestFocus();
    }

    private void doClearScreen() {
        send("printf '\\033[H\\033[2J'\r");
        atBottom = true;
        requestRender();
    }

    // 终端文本：选区高亮 + 双手柄全自绘（照 YuPy 的蓝圆+竖杆手柄，
    // 但高亮不依赖 span——span 在重绘/冻结时看不见，改 onDraw 里
    // 先画高亮底、再画文字、最后画手柄，保证选区一眼可见）
    private final class TermTextView extends TextView {
        TermTextView(Context c) { super(c); }
        @Override protected void onDraw(android.graphics.Canvas canvas) {
            int[] b = selBounds();
            Layout layout = getLayout();
            if (b != null && layout != null) {
                android.graphics.Path path = new android.graphics.Path();
                layout.getSelectionPath(b[0], b[1], path);
                canvas.save();
                canvas.translate(getPaddingLeft() - getScrollX(),
                        getPaddingTop());
                android.graphics.Paint hl = new android.graphics.Paint();
                hl.setColor(0xFF2E5FA3);
                canvas.drawPath(path, hl);
                canvas.restore();
            }
            super.onDraw(canvas);
            drawCursor(canvas);
            if (b == null) return;
            android.graphics.Paint paint = new android.graphics.Paint(
                    android.graphics.Paint.ANTI_ALIAS_FLAG);
            float r = Ui.dp(10);
            for (int off : b) {
                float[] pos = handlePos(off);
                if (pos == null) continue;
                int line = layout.getLineForOffset(
                        Math.max(0, Math.min(off, getText().length())));
                float top = layout.getLineTop(line) + getPaddingTop();
                // 竖杆贯穿整行贴住选区端点，蓝圆挂在线底下方，白边描边
                paint.setStyle(android.graphics.Paint.Style.FILL);
                paint.setColor(0xFF2F7CF6);
                canvas.drawRect(pos[0] - Ui.dp(1.2f), top,
                        pos[0] + Ui.dp(1.2f), pos[1] + r * 0.7f, paint);
                canvas.drawCircle(pos[0], pos[1] + r * 0.7f, r, paint);
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeWidth(Ui.dp(1.6f));
                paint.setColor(0xFFFFFFFF);
                canvas.drawCircle(pos[0], pos[1] + r * 0.7f, r, paint);
            }
        }
    }

    // 光标覆盖绘制：块光标金底深字、下划线样式画底线；闪烁只 invalidate
    private void drawCursor(android.graphics.Canvas canvas) {
        if (!cursorOn || selecting || cursorDrawAt < 0) return;
        Layout layout = tv.getLayout();
        CharSequence text = tv.getText();
        if (layout == null || text == null
                || cursorDrawAt >= text.length()) return;
        int line = layout.getLineForOffset(cursorDrawAt);
        float x = layout.getPrimaryHorizontal(cursorDrawAt)
                + tv.getPaddingLeft();
        float x2 = cursorDrawAt + 1 <= text.length()
                ? layout.getPrimaryHorizontal(cursorDrawAt + 1)
                        + tv.getPaddingLeft() : x;
        if (x2 <= x) x2 = x + tv.getPaint().measureText("M");
        float top = layout.getLineTop(line) + tv.getPaddingTop();
        float bottom = layout.getLineBottom(line) + tv.getPaddingTop();
        android.graphics.Paint p = new android.graphics.Paint();
        p.setColor(0xFFC9A86A);
        if (cursorDrawStyle == 3 || cursorDrawStyle == 4) {
            canvas.drawRect(x, bottom - Ui.dp(2), x2, bottom, p);
        } else {
            canvas.drawRect(x, top, x2, bottom, p);
            p.setColor(0xFF2A2A30);
            p.setTypeface(tv.getTypeface());
            p.setTextSize(tv.getTextSize());
            canvas.drawText(text, cursorDrawAt, cursorDrawAt + 1, x,
                    layout.getLineBaseline(line) + tv.getPaddingTop(), p);
        }
    }

    // 显示用选区边界：修剪首尾空白/空行（选到文本末尾时手柄不再
    // 掉到几十行空白下面，高亮也只盖真实文字）
    private int[] selBounds() {
        if (!selecting || selEnd <= selStart || selStart < 0) return null;
        CharSequence text = tv.getText();
        if (text == null || text.length() == 0) return null;
        int a = Math.max(0, Math.min(selStart, text.length()));
        int b = Math.max(a, Math.min(selEnd, text.length()));
        while (a < b && Character.isWhitespace(text.charAt(a))) a++;
        while (b > a && Character.isWhitespace(text.charAt(b - 1))) b--;
        if (b <= a) return null;
        return new int[]{a, b};
    }

    // 手柄位置（tv 坐标系）：偏移所在行底 + 主水平位置
    private float[] handlePos(int offset) {
        Layout layout = tv.getLayout();
        CharSequence text = tv.getText();
        if (layout == null || text == null) return null;
        int off = Math.max(0, Math.min(offset, text.length()));
        int line = layout.getLineForOffset(off);
        float x = layout.getPrimaryHorizontal(off) + tv.getPaddingLeft()
                - tv.getScrollX();
        float y = layout.getLineBottom(line) + tv.getPaddingTop();
        return new float[]{x, y};
    }

    // ---------- 触摸：轻点呼出键盘 / 捏合字号 / 鼠标模式点按 / 长按复制 ----------

    private float tapX, tapY, pinchD0;
    private int pinchSp0;
    private boolean tapMoved, pinched;

    private void bindTouch() {
        View.OnTouchListener touch = (v, e) -> {
            if (e.getPointerCount() == 2) {
                cancelLongPress();
                float dx = e.getX(0) - e.getX(1);
                float dy = e.getY(0) - e.getY(1);
                float d = (float) Math.sqrt(dx * dx + dy * dy);
                if (e.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN
                        || pinchD0 == 0) {
                    pinchD0 = d;
                    pinchSp0 = fontSp;
                    pinched = true;
                } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE
                        && pinchD0 > 0 && !selecting) {
                    int sp = Math.round(pinchSp0 * d / pinchD0);
                    if (sp != fontSp) setTermFont(sp, false);
                }
                tapMoved = true;
                return true;
            }
            if (pinched) {
                if (e.getActionMasked() == MotionEvent.ACTION_UP
                        || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    pinched = false;
                    pinchD0 = 0;
                    if (!selecting) Ui.toast(this, "字号 " + fontSp + "sp");
                }
                tapMoved = true;
                return true;
            }
            if (e.getActionMasked() == MotionEvent.ACTION_SCROLL && !selecting) {
                float vs = e.getAxisValue(MotionEvent.AXIS_VSCROLL);
                if (vs != 0 && sendMouseWheel(e, vs > 0)) return true;
            }
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    tapX = e.getRawX(); tapY = e.getRawY(); tapMoved = false;
                    downRawX = e.getRawX(); downRawY = e.getRawY();
                    longFired = false;
                    if (selecting) {
                        // 照 YuPy：先抓最近的手柄（短选区两手柄都在 40dp
                        // 容差内，先查起始会让右手柄永远抓错）；没抓到手柄
                        // 先不重锚，轻点别处松手时改选那里的词，拖动才新选
                        dragHandle = nearestHandle(e.getRawX(), e.getRawY());
                        if (dragHandle != 0) {
                            selDragging = true;
                            disallowIntercept();
                        }
                        return true;
                    }
                    scheduleLongPress();
                    if (mouseActive()) {
                        mouseDown = true;
                        sendMouse(e, 0, false);
                        disallowIntercept();
                        return true;
                    }
                    if (altNoMouse()) { wheelAccum = 0; disallowIntercept(); }
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (selecting && dragHandle != 0) {
                        dragHandleTo(e.getRawX(), e.getRawY());
                        selRawX = e.getRawX(); autoScrollForSelect(e.getRawY());
                        return true;
                    }
                    if (selecting && !selDragging
                            && (Math.abs(e.getRawX() - tapX) > Ui.dp(12)
                            || Math.abs(e.getRawY() - tapY) > Ui.dp(12))) {
                        startSelectionAt(tapX, tapY);
                        selDragging = true;
                        disallowIntercept();
                    }
                    if (selDragging) {
                        updateSelectionTo(e.getRawX(), e.getRawY());
                        selRawX = e.getRawX(); autoScrollForSelect(e.getRawY());
                        return true;
                    }
                    if (Math.abs(e.getRawX() - tapX) > Ui.dp(8)
                            || Math.abs(e.getRawY() - tapY) > Ui.dp(8)) {
                        tapMoved = true;
                        cancelLongPress();
                    }
                    if (mouseDown) {
                        // 1002 按钮事件/1003 任意事件才报拖动（按钮码 32=左键拖动）；
                        // 1000 只报按下释放。格子没变不重复发，防洪泛。
                        int mode;
                        synchronized (emuLock) { mode = emu == null ? 0 : emu.mouseMode; }
                        if (mode >= 1002) sendMouse(e, 32, false);
                        return true;
                    }
                    if (altNoMouse() && tapMoved) {
                        // 全屏程序没开鼠标（less/vi 默认）：上下滑转滚轮方向键，
                        // 否则 ScrollView 滚的是已冻结的回滚画面、程序纹丝不动
                        wheelAccum += e.getRawY() - tapY;
                        tapY = e.getRawY();
                        float step = Math.max(24f, tv.getLineHeight());
                        while (wheelAccum <= -step) { sendWheelKey(false); wheelAccum += step; }
                        while (wheelAccum >= step) { sendWheelKey(true); wheelAccum -= step; }
                        return true;
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    cancelLongPress();
                    stopSelEdgeScroll();
                    if (mouseDown) {
                        mouseDown = false;
                        sendMouse(e, 0, true);
                        mouseCellX = mouseCellY = -1;
                        if (!tapMoved && !longFired
                                && e.getActionMasked() == MotionEvent.ACTION_UP) {
                            // 轻点已作为鼠标点击发给程序，不再弹键盘抢画面
                        }
                        return true;
                    }
                    if (dragHandle != 0) {
                        dragHandle = 0;
                        selDragging = false;
                        showSelBar();
                        tv.invalidate();
                        return true;
                    }
                    if (selDragging) {
                        selDragging = false;
                        showSelBar();
                        tv.invalidate();
                        return true;
                    }
                    if (selecting
                            && e.getActionMasked() == MotionEvent.ACTION_UP
                            && Math.abs(e.getRawX() - tapX) < Ui.dp(12)
                            && Math.abs(e.getRawY() - tapY) < Ui.dp(12)) {
                        int off = offsetAt(e.getRawX(), e.getRawY());
                        if (off < selStart || off > selEnd) {
                            startSelectionAt(e.getRawX(), e.getRawY());
                        }
                        return true;
                    }
                    if (e.getActionMasked() == MotionEvent.ACTION_UP
                            && !tapMoved && !selecting && !longFired) {
                        if (!sendMouseTap(e)) showKb();
                    }
                    break;
                default:
                    break;
            }
            return false; // 非选字时交给 ScrollView 滚动
        };
        sv.setOnTouchListener(touch);
        tv.setOnTouchListener(touch);
        tv.setOnLongClickListener(v -> true); // 长按选字由上面的计时器处理，不走系统选字/复制全部
    }

    private void disallowIntercept() {
        if (tv.getParent() != null) {
            tv.getParent().requestDisallowInterceptTouchEvent(true);
        }
        if (sv.getParent() != null) {
            sv.getParent().requestDisallowInterceptTouchEvent(true);
        }
    }

    private void scheduleLongPress() {
        cancelLongPress();
        longPressRunnable = () -> {
            longFired = true;
            if (mouseDown) { mouseDown = false; mouseCellX = mouseCellY = -1; }
            if (!selecting) setSelecting(true);
            startSelectionAt(downRawX, downRawY);
            selDragging = true;
            disallowIntercept();
            try {
                tv.performHapticFeedback(
                        android.view.HapticFeedbackConstants.LONG_PRESS);
            } catch (Exception ignored) {}
        };
        handler.postDelayed(longPressRunnable, 350);
    }

    private void cancelLongPress() {
        if (longPressRunnable != null) {
            handler.removeCallbacks(longPressRunnable);
            longPressRunnable = null;
        }
    }

    // 屏幕坐标 -> 文本偏移
    private int offsetAt(float rawX, float rawY) {
        Layout layout = tv.getLayout();
        CharSequence text = tv.getText();
        if (layout == null || text == null || text.length() == 0) return 0;
        int[] loc = new int[2];
        tv.getLocationOnScreen(loc);
        int x = (int) (rawX - loc[0]) - tv.getPaddingLeft() + tv.getScrollX();
        int y = (int) (rawY - loc[1]) - tv.getPaddingTop();
        int line = layout.getLineForVertical(Math.max(0, y));
        int off = layout.getOffsetForHorizontal(line, Math.max(0, x));
        return Math.max(0, Math.min(text.length(), off));
    }

    private void startSelectionAt(float rawX, float rawY) {
        CharSequence text = tv.getText();
        if (text == null || text.length() == 0) return;
        int off = offsetAt(rawX, rawY);
        // 初始选中整词（非空白连续段），立刻有可见高亮
        int a = off, b = off;
        while (a > 0 && !Character.isWhitespace(text.charAt(a - 1))) a--;
        while (b < text.length() && !Character.isWhitespace(text.charAt(b))) b++;
        if (a == b) {
            // 点在空白处：吸附到最近的非空白词，保证高亮手柄可见
            int left = off - 1;
            while (left >= 0 && Character.isWhitespace(text.charAt(left))) left--;
            int right = off;
            while (right < text.length()
                    && Character.isWhitespace(text.charAt(right))) right++;
            int pick = left >= 0 && (right >= text.length()
                    || off - left <= right - off) ? left : right;
            if (pick >= text.length()) pick = text.length() - 1;
            a = pick; b = pick;
            while (a > 0 && !Character.isWhitespace(text.charAt(a - 1))) a--;
            while (b < text.length()
                    && !Character.isWhitespace(text.charAt(b))) b++;
            if (a == b) { a = pick; b = pick + 1; }
        }
        selA1 = a; selA2 = b; selStart = a; selEnd = b;
        applySelHighlight();
        showSelBar();
    }

    private void updateSelectionTo(float rawX, float rawY) {
        int cur = offsetAt(rawX, rawY);
        if (cur < selA1) { selStart = cur; selEnd = selA2; }
        else if (cur > selA2) { selStart = selA1; selEnd = cur; }
        else { selStart = selA1; selEnd = selA2; }
        applySelHighlight();
    }

    // 最近手柄（YuPy：40dp 容差、圆心在行底 +0.6r），0=没抓到
    private int nearestHandle(float rawX, float rawY) {
        if (selEnd <= selStart || selStart < 0) return 0;
        int[] loc = new int[2];
        tv.getLocationOnScreen(loc);
        float x = rawX - loc[0], y = rawY - loc[1];
        float tol = Ui.dp(44), r = Ui.dp(10);
        int[] bnd = selBounds();
        if (bnd == null) return 0;
        float[] ps = handlePos(bnd[0]), pe = handlePos(bnd[1]);
        double ds = Double.MAX_VALUE, de = Double.MAX_VALUE;
        if (ps != null) ds = Math.hypot(x - ps[0], y - (ps[1] + r * 0.7f));
        if (pe != null) de = Math.hypot(x - pe[0], y - (pe[1] + r * 0.7f));
        if (Math.min(ds, de) >= tol) return 0;
        return ds <= de ? 1 : 2;
    }

    // 拖手柄（YuPy：取指尖上方 18dp 的偏移，选区至少留 1 字）
    private void dragHandleTo(float rawX, float rawY) {
        CharSequence text = tv.getText();
        if (text == null) return;
        int off = offsetAt(rawX, rawY - Ui.dp(18));
        off = Math.max(0, Math.min(off, text.length()));
        if (dragHandle == 1) selStart = Math.min(off, selEnd - 1);
        else selEnd = Math.max(off, selStart + 1);
        selA1 = selStart; selA2 = selEnd;
        applySelHighlight();
        showSelBar();
    }

    private void autoScrollForSelect(float rawY) {
        selRawY = rawY;
        int[] loc = new int[2];
        sv.getLocationOnScreen(loc);
        int top = loc[1], bottom = loc[1] + sv.getHeight();
        int edge = Ui.dp(56);
        if (rawY < top + edge) {
            // 越贴边越快：贴边 8dp/帧，压到边外 64dp/帧
            selEdgeStep = -Math.max(Ui.dp(8),
                    Math.min(Ui.dp(64), (int) (top + edge - rawY)));
        } else if (rawY > bottom - edge) {
            selEdgeStep = Math.max(Ui.dp(8),
                    Math.min(Ui.dp(64), (int) (rawY - (bottom - edge))));
        } else {
            selEdgeStep = 0;
        }
        if (selEdgeStep != 0) {
            sv.scrollBy(0, selEdgeStep);
            startSelEdgeScroll();
        } else {
            stopSelEdgeScroll();
        }
    }
    // 手指停在边缘不动：50ms 一帧持续滚并把选区延伸到当前指尖，
    // 旧版只在 MOVE 事件里滚 24dp，停住就停、选长文本要来回蹭
    private void startSelEdgeScroll() {
        if (selEdgeRunnable != null) return;
        selEdgeRunnable = new Runnable() {
            @Override public void run() {
                if (!selecting || selEdgeStep == 0) {
                    selEdgeRunnable = null;
                    return;
                }
                sv.scrollBy(0, selEdgeStep);
                if (dragHandle != 0) dragHandleTo(selRawX, selRawY);
                else if (selDragging) updateSelectionTo(selRawX, selRawY);
                handler.postDelayed(this, 50);
            }
        };
        handler.postDelayed(selEdgeRunnable, 50);
    }
    private void stopSelEdgeScroll() {
        selEdgeStep = 0;
        if (selEdgeRunnable != null) {
            handler.removeCallbacks(selEdgeRunnable);
            selEdgeRunnable = null;
        }
    }

    private void applySelHighlight() {
        CharSequence cs = tv.getText();
        if (!(cs instanceof Spannable)) return;
        Spannable sp = (Spannable) cs;
        if (selSpanBg != null) sp.removeSpan(selSpanBg);
        if (selSpanFg != null) sp.removeSpan(selSpanFg);
        selSpanBg = null; selSpanFg = null;
        int a = Math.max(0, Math.min(selStart, cs.length()));
        int b = Math.max(a, Math.min(selEnd, cs.length()));
        if (b <= a) return;
        selSpanBg = new BackgroundColorSpan(0xFF2E5FA3);
        selSpanFg = new ForegroundColorSpan(0xFFFFFFFF);
        sp.setSpan(selSpanBg, a, b, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        sp.setSpan(selSpanFg, a, b, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        tv.invalidate();
    }

    private void showSelBar() {
        if (selBar != null) {
            selBar.setVisibility(selEnd > selStart && selStart >= 0
                    ? View.VISIBLE : View.GONE);
        }
    }

    private void selectAllText() {
        CharSequence text = tv.getText();
        if (text == null || text.length() == 0) return;
        int a = 0, b = text.length();
        while (a < b && Character.isWhitespace(text.charAt(a))) a++;
        while (b > a && Character.isWhitespace(text.charAt(b - 1))) b--;
        selA1 = a; selA2 = b;
        selStart = a; selEnd = b;
        applySelHighlight();
        showSelBar();
    }

    private void copySelection() {
        CharSequence text = tv.getText();
        if (text == null || selStart < 0 || selEnd <= selStart) return;
        int a = Math.max(0, Math.min(selStart, text.length()));
        int b = Math.max(a, Math.min(selEnd, text.length()));
        ClipboardManager cm = (ClipboardManager)
                getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("terminal",
                    rtrimLines(text.subSequence(a, b).toString())));
        }
        // 复制后自动取消选中、手柄消失（照 YuPy），不弹提示
        setSelecting(false);
    }

    private boolean mouseActive() {
        synchronized (emuLock) {
            return emu != null && emu.mouseMode != 0 && emu.altActive() && !selecting;
        }
    }
    private boolean altNoMouse() {
        synchronized (emuLock) {
            return emu != null && emu.mouseMode == 0 && emu.altActive() && !selecting;
        }
    }
    // 屏幕坐标 -> 终端格（1-based）；旧版用 e.getX()，监听挂在 sv/tv
    // 两个 View 上坐标系不同会点偏一行/一列
    private int[] mouseCell(MotionEvent e) {
        int[] loc = new int[2];
        tv.getLocationOnScreen(loc);
        synchronized (emuLock) {
            int cols = emu == null ? 80 : emu.cols;
            int rows = emu == null ? 24 : emu.rows;
            float cw = (float) tv.getWidth() / Math.max(1, cols);
            int col = clamp((int) ((e.getRawX() - loc[0]) / Math.max(1f, cw)) + 1, 1, cols);
            int rowH = Math.max(10, tv.getLineHeight());
            int row = clamp((int) ((e.getRawY() - loc[1]) / rowH) + 1, 1, rows);
            return new int[]{col, row};
        }
    }
    private void sendMouse(MotionEvent e, int button, boolean release) {
        int[] cell = mouseCell(e);
        if (!release && button == 32
                && cell[0] == mouseCellX && cell[1] == mouseCellY) return;
        mouseCellX = cell[0]; mouseCellY = cell[1];
        sendMouseCode(button, cell[0], cell[1], release);
    }
    private void sendMouseCode(int button, int col, int row, boolean release) {
        synchronized (emuLock) {
            if (emu == null || emu.mouseMode == 0) return;
            send(TermKeys.mouseSeq(button, col, row, release, emu.mouseSgr));
        }
    }
    // 真滚轮（外接鼠标/触控板 ACTION_SCROLL）：按钮 64 上 / 65 下
    private boolean sendMouseWheel(MotionEvent e, boolean up) {
        if (!mouseActive()) {
            if (altNoMouse()) { sendWheelKey(up); return true; }
            return false;
        }
        int[] cell = mouseCell(e);
        sendMouseCode(up ? 64 : 65, cell[0], cell[1], false);
        return true;
    }
    private void sendWheelKey(boolean up) {
        boolean app;
        synchronized (emuLock) { app = emu != null && emu.appCursor; }
        send(app ? (up ? "\u001bOA" : "\u001bOB")
                : (up ? "\u001b[A" : "\u001b[B"));
    }
    private boolean sendMouseTap(MotionEvent e) {
        if (!mouseActive()) return false;
        sendMouse(e, 0, false);
        sendMouse(e, 0, true);
        return true;
    }

    // ---------- 复制 / 粘贴 / 选择 ----------

    /** 终端行尾是空格填充格，复制时逐行裁掉行尾空白与尾部空行 */
    static String rtrimLines(String s) {
        if (s == null) return "";
        String[] lines = s.split("\n", -1);
        int end = lines.length;
        while (end > 0 && lines[end - 1].trim().isEmpty()) end--;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < end; i++) {
            if (i > 0) sb.append('\n');
            String ln = lines[i];
            int e = ln.length();
            while (e > 0 && (ln.charAt(e - 1) == ' ' || ln.charAt(e - 1) == '\t'
                    || ln.charAt(e - 1) == '\r')) e--;
            sb.append(ln, 0, e);
        }
        return sb.toString();
    }

    private void copyAll() {
        String all;
        synchronized (emuLock) {
            all = emu != null ? emu.allText(0) : "";
        }
        ClipboardManager cm = (ClipboardManager)
                getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("terminal", all));
            Ui.toast(this, "已复制整个屏幕");
        } else {
            Ui.toast(this, "复制失败");
        }
    }

    private void setSelecting(boolean on) {
        selecting = on;
        tv.setTextIsSelectable(false); // 自绘选区，不用系统选字
        if (moreBtn != null) {
            moreBtn.setIcon("select", on ? 0xFF8AD0FF : theme.barTx);
        }
        if (on) {
            hideKb();
        } else {
            stopSelEdgeScroll();
            selDragging = false;
            dragHandle = 0;
            selStart = selEnd = selA1 = selA2 = -1;
            if (selBar != null) selBar.setVisibility(View.GONE);
            cancelLongPress();
            tv.invalidate();
        }
        lastBarKey = "";
        requestRender();
    }

    private void doPaste(boolean execNow) {
        ClipboardManager cm = (ClipboardManager)
                getSystemService(Context.CLIPBOARD_SERVICE);
        CharSequence clip = null;
        if (cm != null && cm.hasPrimaryClip()
                && cm.getPrimaryClip() != null
                && cm.getPrimaryClip().getItemCount() > 0) {
            clip = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
        }
        if (clip == null || clip.length() == 0) {
            Ui.toast(this, "剪贴板是空的");
            return;
        }
        pasteText(clip.toString(), execNow);
        if (execNow) resetIme();
    }

    private void pasteText(String txt, boolean execNow) {
        txt = TermKeys.cleanPaste(txt);
        boolean bracket;
        synchronized (emuLock) { bracket = emu != null && emu.bracketPaste; }
        if (!txt.contains("\n")) {
            String stripped = stripPasteComment(txt);
            boolean wasStripped = !stripped.equals(txt);
            if (bracket) send("\u001b[200~" + stripped + "\u001b[201~");
            else send(stripped);
            if (execNow) send("\r");
            wakeBottom();
            Ui.toast(this, wasStripped ? "已粘贴（已去掉注释）" : "已粘贴");
            return;
        }
        if (bracket) {
            send("\u001b[200~" + txt.replace("\n", "\r") + "\u001b[201~");
            if (execNow) send("\r");
            wakeBottom();
            return;
        }
        String[] lines = txt.split("\n", -1);
        pasteLines(lines, 0, execNow);
        Ui.toast(this, "已粘贴 " + lines.length + " 行");
    }

    private void pasteLines(String[] lines, int idx, boolean execNow) {
        if (idx >= lines.length || destroyed) {
            wakeBottom();
            return;
        }
        boolean last = idx == lines.length - 1;
        send(lines[idx] + (!last || execNow ? "\r" : ""));
        handler.postDelayed(() -> pasteLines(lines, idx + 1, execNow), 60);
    }

    // 粘贴时去掉行尾中文注释：带注释的长行会让 shell 横向滚动输入
    private static String stripPasteComment(String txt) {
        int hash = txt.indexOf(" # ");
        if (hash < 0) return txt;
        String before = txt.substring(0, hash);
        String comment = txt.substring(hash + 3);
        boolean hasCjk = false;
        for (int i = 0; i < comment.length(); i++) {
            if (comment.charAt(i) >= 0x2E80) { hasCjk = true; break; }
        }
        if (!hasCjk) return txt;
        int dq = 0, sq = 0;
        for (int i = 0; i < before.length(); i++) {
            if (before.charAt(i) == '"') dq++;
            if (before.charAt(i) == '\'') sq++;
        }
        if (dq % 2 == 1 || sq % 2 == 1) return txt;
        return before.replaceAll("\\s+$", "");
    }

    // ================= AI 协助入口 =================

    private void openAi() {
        String screen;
        synchronized (emuLock) {
            screen = emu != null ? emu.allText(120) : "";
        }
        if (screen.length() > 6000) {
            screen = screen.substring(screen.length() - 6000);
        }
        String prompt = "这是我手机终端（BusyBox）当前屏幕的全部内容，请看懂我正在做什么、"
                + "有没有报错，并协助我下一步该输入什么命令。"
                + "建议的命令用 [[term:命令]] 标记给我一键运行。\n\n```\n"
                + screen + "\n```";
        Store.sp().edit()
                .putString("ai_context", prompt)
                .putString("ai_open", "terminal")
                .putString("ai_from_terminal", "1")
                .putString("ai_term_session_id", aiSessionId)
                .apply();
        Intent i = new Intent(this, AiActivity.class);
        i.putExtra("ai_context", prompt);
        i.putExtra("ai_open", "terminal");
        i.putExtra("ai_from_terminal", "1");
        i.putExtra("ai_term_session_id", aiSessionId);
        i.putExtra("term_screen", screen);
        startActivity(i);
    }

    // ================= 生命周期 =================

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        // AI 动作返回已有终端：预填只认 prefill/command，不认 usage；
        // 与 prefs term_prefill 是同一条，清掉 prefs 防 onResume 重复填。
        String raw = firstNonEmpty(intent.getStringExtra("prefill"),
                intent.getStringExtra("command"));
        String pf = sanitizePrefill(raw);
        if (pf != null) {
            SharedPreferences sp = Store.sp();
            if (pf.equals(sp.getString("term_prefill", ""))) {
                sp.edit().remove("term_prefill")
                        .remove("term_prefill_run").apply();
            }
            if (initDone) sendPrefill(pf, false);
            else prefill = pf;
        }
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        handler.removeCallbacks(blinkRunnable);
        handler.postDelayed(blinkRunnable, 530);
        // AI 页「一键运行」等回填：prefs term_prefill（init 未完成时由
        // applyPlainPrompt 在 shell 就绪后消费，避免首字被吞）
        if (initDone) consumeTermPrefill();
        reportFocus(true); // DEC 1004 焦点事件
    }

    private void reportFocus(boolean in) {
        boolean on;
        synchronized (emuLock) { on = emu != null && emu.focusReport; }
        if (on) send(in ? "\u001b[I" : "\u001b[O");
    }

    @Override protected void onPause() {
        reportFocus(false);
        resumed = false;
        handler.removeCallbacks(blinkRunnable);
        super.onPause();
    }

    @Override protected void onDestroy() {
        destroyed = true;
        sessionGen++;
        handler.removeCallbacksAndMessages(null);
        lifecycleExec.shutdownNow();
        if (session != null) session.destroy();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (selecting) { setSelecting(false); return; }
        if (drawerOpen) { closeDrawer(); return; }
        super.onBackPressed();
    }
}
