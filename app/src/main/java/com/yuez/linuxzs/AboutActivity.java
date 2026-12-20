package com.yuez.linuxzs;

import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

// 关于：作者 yue / QQ / 官方群 / 软件介绍
// 排版对齐 FusionApp 版 pages/about/main.lua
public class AboutActivity extends BaseActivity {

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = Ui.vbox(this);
        root.setBackgroundColor(Theme.bg);
        android.widget.FrameLayout themeBtn = Ui.iconCircle(this,
                Theme.dark ? "sun" : "moon", Theme.sub, 0, 44, Ui.ICON);
        themeBtn.setContentDescription("主题");
        themeBtn.setLayoutParams(Ui.lp(Ui.dp(44), Ui.dp(44)));
        themeBtn.setOnClickListener(v -> {
            Store.setThemeMode(Theme.nextMode());
            Theme.apply(this);
            recreate();
        });
        root.addView(Ui.subTopBar(this, "关于我们", null, true, themeBtn),
                Ui.lp(-1, -2));
        ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        sc.setClipToPadding(false);
        LinearLayout page = Ui.vbox(this);
        page.setPadding(Ui.dp(14), Ui.dp(10), Ui.dp(14), Ui.dp(48));

        // 头：72 logo + 名 21 + 版本 + 口号，pad 16/10/16/4
        LinearLayout head = Ui.vbox(this);
        head.setGravity(Gravity.CENTER_HORIZONTAL);
        head.setPadding(Ui.dp(16), Ui.dp(10), Ui.dp(16), Ui.dp(4));
        android.widget.FrameLayout logo = new android.widget.FrameLayout(this);
        logo.setBackground(Ui.roundStroke(Theme.primarySoft, 22, Theme.line, 1));
        IconView logoIc = Ui.icon(this, "terminal", Theme.primary, 34);
        android.widget.FrameLayout.LayoutParams logoP =
                new android.widget.FrameLayout.LayoutParams(Ui.dp(34), Ui.dp(34));
        logoP.gravity = Gravity.CENTER;
        logo.addView(logoIc, logoP);
        head.addView(logo, Ui.lp(Ui.dp(64), Ui.dp(64)));
        TextView nm = Ui.tvb(this, "Linux 命令手册", 20f, Theme.text);
        nm.setGravity(Gravity.CENTER);
        head.addView(nm, Ui.lpm(-1, -2, 0, 10, 0, 0));
        TextView ver = Ui.mono(this, "v" + Const.VERSION_NAME, 12.5f, Theme.sub, false);
        ver.setGravity(Gravity.CENTER);
        head.addView(ver, Ui.lpm(-1, -2, 0, 5, 0, 0));
        TextView slogan = Ui.tvb(this, "学命令 · 练终端 · 问 AI", 12.5f, Theme.primary);
        slogan.setGravity(Gravity.CENTER);
        head.addView(slogan, Ui.lpm(-1, -2, 0, 7, 0, 0));
        page.addView(head, Ui.lp(-1, -2));

        // 统计卡 r20，cells pad 10/12，值 18 标签 10.5
        int syns = 0;
        for (Cmd c : Data.COMMANDS) syns += c.syn.size();
        LinearLayout cells = Ui.hbox(this);
        cells.setPadding(Ui.dp(10), Ui.dp(10), Ui.dp(10), Ui.dp(10));
        Ui.cardBg(cells, Ui.R_CARD);
        cells.addView(statCell(String.valueOf(Data.COMMANDS.size()), "命令", Theme.text),
                Ui.lp(0, -2, 1));
        cells.addView(statCell(String.valueOf(syns), "参数说明", Theme.text),
                Ui.lp(0, -2, 1));
        cells.addView(statCell(String.valueOf(Data.CATS.size()), "分类", Theme.text),
                Ui.lp(0, -2, 1));
        cells.addView(statCell(String.valueOf(Data.LEARNED.size()), "已掌握", Theme.primary),
                Ui.lp(0, -2, 1));
        page.addView(cells, Ui.lpm(-1, -2, 0, 12, 0, 12));

        // 开发者列表卡 r20
        LinearLayout lg = Ui.vbox(this);
        Ui.cardBg(lg, Ui.R_CARD);
        LinearLayout devRow = Ui.hbox(this);
        devRow.setPadding(Ui.dp(18), Ui.dp(11), Ui.dp(16), Ui.dp(11));
        devRow.addView(Ui.tv(this, "开发者", 14f, Theme.text), Ui.lp(0, -2, 1));
        ImageView avatar = new ImageView(this);
        Img.circle(avatar);
        avatar.setBackground(Ui.round(Theme.primarySoft, 17));
        Img.load(this, avatar, Const.qqAvatar(Const.AUTHOR_QQ), Img.placeholder(Const.AUTHOR));
        devRow.addView(avatar, Ui.lpm(Ui.dp(34), Ui.dp(34), 0, 0, 9, 0));
        devRow.addView(Ui.tvb(this, Const.AUTHOR, 14f, Theme.text), Ui.lp(-2, -2));
        lg.addView(devRow, Ui.lp(-1, -2));
        lg.addView(listLine());
        LinearLayout qqRow = listRow("作者 QQ", Const.AUTHOR_QQ, false);
        qqRow.setOnClickListener(v -> Ui.copy(this, Const.AUTHOR_QQ, "已复制作者 QQ"));
        lg.addView(qqRow, Ui.lp(-1, -2));
        lg.addView(listLine());
        LinearLayout groupRow = listRow("官方群聊", Const.GROUP_QQ, true);
        groupRow.setOnClickListener(v -> Ui.copy(this, Const.GROUP_QQ,
                "群号已复制：" + Const.GROUP_QQ));
        lg.addView(groupRow, Ui.lp(-1, -2));
        page.addView(lg, Ui.lpm(-1, -2, 0, 0, 0, 16));

        // AI 配置卡
        LinearLayout lg2 = Ui.vbox(this);
        Ui.cardBg(lg2, Ui.R_CARD);
        LinearLayout aiRow = listRow("AI 配置", AiConfig.summary(this), true);
        aiRow.setOnClickListener(v -> open(AiSettingsActivity.class));
        lg2.addView(aiRow, Ui.lp(-1, -2));
        lg2.addView(listLine());
        lg2.addView(listRow("数据", "纯本地 · 断网可用", false), Ui.lp(-1, -2));
        page.addView(lg2, Ui.lpm(-1, -2, 0, 0, 0, 16));

        TextView joinBtn = Ui.primaryBtn(this, "加入官方群聊");
        joinBtn.setTextSize(15f);
        joinBtn.setOnClickListener(v -> Ui.copy(this, Const.GROUP_QQ,
                "群号已复制：" + Const.GROUP_QQ));
        page.addView(joinBtn, Ui.lpm(-1, Ui.dp(Ui.BTN_H), 0, 0, 0, 22));

        // 软件介绍
        page.addView(Ui.tvb(this, "软件介绍", 13.5f, Theme.text), Ui.lpm(-1, -2, 0, 0, 0, 8));
        TextView intro = Ui.tv(this,
                "Linux 命令手册是给正在学 Linux 的学生做的离线手册："
                        + Data.COMMANDS.size() + " 条常用命令按 " + Data.CATS.size()
                        + " 个分类整理，每条都有简介、用法格式、"
                        + "参数说明、典型场景和可直接试的示例；"
                        + LocalData.projectList(this).length()
                        + " 个项目教程跟着课程"
                        + "步骤走，边看边在内置终端里动手练。收藏、已掌握和学习进度"
                        + "都只保存在本机，断网全可用。遇到不懂的命令或报错，"
                        + "可以问 AI 助手，它直连你在「AI 配置」里选的供应商，"
                        + "Key 加密存本机。", 12.5f, Theme.sub);
        Ui.lineHeight(intro, 1.45f);
        page.addView(intro, Ui.lpm(-1, -2, 0, 0, 0, 12));
        LinearLayout g1 = Ui.vbox(this);
        Ui.cardBg(g1, Ui.R_CARD);
        String[][] features = {
            {"search", "全文搜索", "命令名、描述、用法、示例均可搜，支持多关键词"},
            {"folder", "分类浏览", "点开分类进入独立页面，一次看完整类命令"},
            {"star", "收藏与已掌握", "标记学习状态，进度实时统计"},
            {"keyboard", "快捷键速查", "内置终端快捷键与 Shell 语法专题"},
            {"terminal", "内置终端", "真实 shell（pty + busybox），vi / top / less 都能跑"},
            {"alert", "终端兼容标注", "每条命令标注能否在模拟终端运行，避免白试"},
            {"settings", "深色模式", "夜间阅读更护眼，可在顶栏随时切换"},
            {"sparkle", "今日推荐", "首页每天推荐一条命令，附带学习进度"},
            {"history", "搜索历史", "搜过的关键词自动保存，一点就能再搜"},
            {"play", "在终端运行", "详情页一键把示例填进终端，直接回车试"},
            {"activity", "终端更快", "输出节流渲染、字号与配色可调、支持 Ctrl-R"},
        };
        for (String[] f : features) g1.addView(featureRow(f[0], f[1], f[2]), Ui.lp(-1, -2));
        page.addView(g1, Ui.lpm(-1, -2, 0, 0, 0, 16));

        // 说明
        page.addView(Ui.tvb(this, "使用说明", 13.5f, Theme.text), Ui.lpm(-1, -2, 0, 0, 0, 8));
        LinearLayout g2 = Ui.vbox(this);
        g2.setPadding(Ui.dp(14), Ui.dp(14), Ui.dp(14), Ui.dp(14));
        Ui.cardBg(g2, Ui.R_CARD);
        TextView t1 = Ui.tv(this,
                "纯本地版：" + Data.COMMANDS.size() + " 条命令和 "
                        + LocalData.projectList(this).length()
                        + " 个项目教程都内置在应用里，断网全可用；"
                        + "收藏、已掌握、最近浏览和 AI 聊天记录都只保存在本机。"
                        + "AI 助手直连你在「AI 配置」里选的供应商，Key 加密存本机，需要网络。"
                        + "命令示例可直接点击复制到剪贴板。\n\n"
                        + "内置终端基于 busybox，以普通应用身份运行：文件/文本/Shell 类命令可以直接试；"
                        + "systemctl、apt、chown、docker 这类需要 root 或系统服务的命令会标注“终端不可用”，"
                        + "部分命令会标注“终端受限”（能跑但功能受限）。",
                12f, Theme.sub);
        Ui.lineHeight(t1, 1.3f);
        g2.addView(t1, Ui.lp(-1, -2));
        page.addView(g2, Ui.lp(-1, -2));

        TextView foot = Ui.tv(this, "© 2026 yue · Linux 命令手册\n让每一次学习都成为享受",
                10.5f, Theme.hint);
        foot.setGravity(Gravity.CENTER);
        Ui.lineHeight(foot, 1.3f);
        page.addView(foot, Ui.lpm(-1, -2, 0, 24, 0, 0));

        sc.addView(page, Ui.lp(-1, -2));
        root.addView(sc, Ui.lp(-1, 0, 1));
        setContentView(root);
        Ui.staggerIn(page);
    }

    private LinearLayout statCell(String value, String label, int color) {
        LinearLayout box = Ui.vbox(this);
        box.setGravity(Gravity.CENTER);
        TextView v = Ui.tvb(this, value, 18f, color);
        v.setGravity(Gravity.CENTER);
        box.addView(v, Ui.lp(-1, -2));
        TextView l = Ui.tv(this, label, 10.5f, Theme.sub);
        l.setGravity(Gravity.CENTER);
        box.addView(l, Ui.lpm(-1, -2, 0, 2, 0, 0));
        return box;
    }

    private LinearLayout listRow(String label, String value, boolean chevron) {
        LinearLayout row = Ui.hbox(this);
        row.setPadding(Ui.dp(16), Ui.dp(12), Ui.dp(14), Ui.dp(12));
        row.setBackground(Ui.btnBg(0, 0));
        row.setClickable(true);
        row.addView(Ui.tv(this, label, 14f, Theme.text), Ui.lp(0, -2, 1));
        TextView val = Ui.tv(this, value, 13f, Theme.sub);
        val.setGravity(Gravity.RIGHT);
        row.addView(val, Ui.lp(-2, -2));
        if (chevron) {
            row.addView(Ui.icon(this, "chevR", Theme.hint, 16),
                    Ui.lpm(Ui.dp(16), Ui.dp(16), 7, 0, 0, 0));
        }
        return row;
    }

    private View listLine() {
        View ln = new View(this);
        ln.setBackgroundColor(Theme.line);
        ln.setLayoutParams(Ui.lpm(-1, Math.max(1, Ui.dp(1)), 18, 0, 18, 0));
        return ln;
    }

    private LinearLayout featureRow(String glyph, String title, String sub) {
        LinearLayout row = Ui.hbox(this);
        row.setPadding(Ui.dp(13), Ui.dp(9), Ui.dp(13), Ui.dp(9));
        android.widget.FrameLayout tile =
                Ui.iconTile(this, glyph, Theme.primary, Theme.primarySoft);
        row.addView(tile, Ui.lpm(Ui.dp(36), Ui.dp(36), 0, 0, 11, 0));
        LinearLayout mid = Ui.vbox(this);
        mid.addView(Ui.tv(this, title, 13.5f, Theme.text), Ui.lp(-1, -2));
        mid.addView(Ui.tv(this, sub, 10.5f, Theme.sub), Ui.lpm(-1, -2, 0, 2, 0, 0));
        row.addView(mid, Ui.lp(0, -2, 1));
        return row;
    }
}
