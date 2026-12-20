package com.yuez.linuxzs;

import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

// 命令详情：字段展示、复制、收藏/已掌握、终端运行、AI 分析
// 排版对齐 FusionApp 版 pages/detail/main.lua
public class CommandDetailActivity extends BaseActivity {
    private Cmd cmd;
    private LinearLayout root;
    private boolean entered;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Data.ensureLoaded();
        String name = getIntent().getStringExtra("name");
        cmd = name == null ? null : Data.BY_NAME.get(name.trim());
        root = Ui.vbox(this);
        root.setBackgroundColor(Theme.bg);
        setContentView(root);
        if (cmd == null) {
            root.addView(Ui.subTopBar(this, "命令详情", null, false),
                    Ui.lp(-1, -2));
            TextView t = Ui.tv(this, "命令不存在或命令库尚未加载。", 14f, Theme.hint);
            t.setGravity(Gravity.CENTER);
            root.addView(t, Ui.lpm(-1, -2, 32, 48, 32, 0));
            return;
        }
        Data.pushRecent(cmd.name);
        render();
    }

    // AI 跳转复用已有详情页：换命令就地重建，不新叠一层
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        recreate();
    }

    private android.widget.FrameLayout topIcon(String name, int fg) {
        android.widget.FrameLayout t = Ui.iconCircle(this, name, fg, 0, 44, Ui.ICON);
        t.setLayoutParams(Ui.lp(Ui.dp(44), Ui.dp(44)));
        return t;
    }

    private void render() {
        root.removeAllViews();
        boolean fav = Data.isFav(cmd.name);
        android.widget.FrameLayout themeBtn = topIcon(Theme.dark ? "sun" : "moon", Theme.sub);
        themeBtn.setContentDescription("主题");
        themeBtn.setOnClickListener(v -> {
            Store.setThemeMode(Theme.nextMode());
            Theme.apply(this);
            recreate();
        });
        android.widget.FrameLayout star = topIcon(fav ? "starFill" : "star",
                fav ? Theme.star : Theme.hint);
        star.setContentDescription("收藏");
        star.setOnClickListener(v -> {
            Data.setFav(cmd.name, !Data.isFav(cmd.name));
            Ui.toast(this, Data.isFav(cmd.name) ? "已收藏" : "已取消收藏");
            render();
        });
        root.addView(Ui.subTopBar(this, cmd.name, cmd.cat + " · " + cmd.level,
                false, themeBtn, star), Ui.lp(-1, -2));

        ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        sc.setClipToPadding(false);
        LinearLayout page = Ui.vbox(this);
        page.setPadding(Ui.dp(16), Ui.dp(12), Ui.dp(16), Ui.dp(48));

        // Hero r24 grad，pad 20/20/20/18
        boolean learned = Data.isLearned(cmd.name);
        LinearLayout hero = Ui.vbox(this);
        hero.setBackground(Ui.grad(Theme.heroGradA, Theme.heroGradB, Ui.R_HERO));
        hero.setPadding(Ui.dp(20), Ui.dp(20), Ui.dp(20), Ui.dp(18));
        LinearLayout headRow = Ui.hbox(this);
        headRow.addView(Ui.catTile(this, cmd.cat, 54, 24f, learned),
                Ui.lpm(Ui.dp(61), Ui.dp(61), 0, 0, 10, 0));
        LinearLayout nameCol = Ui.vbox(this);
        float nameSize = cmd.name.length() > 14 ? 20f
                : cmd.name.length() > 9 ? 24f : 29f;
        TextView nm = Ui.mono(this, cmd.name, nameSize, Theme.heroFg, true);
        // 长命令名（named-checkconf 15 字符）单行会被省略，允许换行完整显示
        if (cmd.name.length() > 14) {
            nm.setSingleLine(false);
            nm.setMaxLines(2);
        } else {
            nm.setSingleLine(true);
            Ui.ellipsize(nm, 1);
        }
        nm.setOnLongClickListener(v -> {
            Ui.copy(this, cmd.name, "命令名已复制");
            return true;
        });
        nameCol.addView(nm, Ui.lp(-1, -2));
        if (!cmd.alias.isEmpty()) {
            TextView aliasTv = Ui.mono(this,
                    "别名：" + cmd.alias.replace(",", ", "), 12f, Theme.heroSub, false);
            Ui.lineHeight(aliasTv, 1.25f);
            nameCol.addView(aliasTv, Ui.lpm(-1, -2, 0, 4, 0, 0));
        }
        headRow.addView(nameCol, Ui.lp(0, -2, 1));
        headRow.addView(Ui.pill(this, learned ? "已掌握" : "未学习",
                learned ? Theme.onGold : Theme.sub,
                learned ? Theme.primaryBtnBg : Theme.chip, 9), Ui.lp(-2, -2));
        hero.addView(headRow, Ui.lp(-1, -2));

        LinearLayout pillRow = Ui.hbox(this);
        pillRow.addView(Ui.pill(this, cmd.cat, Theme.primary, Theme.primarySoft, 9),
                Ui.lpm(-2, -2, 0, 0, 6, 0));
        pillRow.addView(Ui.pill(this, cmd.level, Theme.text,
                Theme.chip, 9), Ui.lp(-2, -2));
        View pillSpacer = new View(this); pillSpacer.setVisibility(View.INVISIBLE);
        pillRow.addView(pillSpacer, Ui.lp(0, 1, 1));
        if (!cmd.syn.isEmpty()) {
            pillRow.addView(Ui.pill(this, cmd.syn.size() + " 个参数",
                    Theme.sub, Theme.chip, 9), Ui.lp(-2, -2));
        }
        hero.addView(pillRow, Ui.lpm(-1, -2, 0, 10, 0, 0));

        TextView desc = Ui.tv(this, cmd.desc, 14.5f, Theme.heroFg);
        Ui.lineHeight(desc, 1.3f);
        desc.setTextIsSelectable(true);
        hero.addView(desc, Ui.lpm(-1, -2, 0, 12, 0, 0));

        LinearLayout termRow = Ui.hbox(this);
        termRow.setGravity(android.view.Gravity.TOP);
        if ("no".equals(cmd.term)) {
            termRow.addView(Ui.pill(this, "⛔ 仅讲概念", Theme.warnFg, Theme.warnBg, 9),
                    Ui.lp(-2, -2));
        } else if ("part".equals(cmd.term)) {
            termRow.addView(Ui.pill(this, "⚠ 受限运行", Theme.amber, Theme.amberSoft, 9),
                    Ui.lp(-2, -2));
        } else {
            termRow.addView(Ui.pill(this, "✓ 可运行", Theme.ok, Theme.okSoft, 9),
                    Ui.lp(-2, -2));
        }
        if (!cmd.termNote.isEmpty()) {
            TextView tn = Ui.tv(this, cmd.termNote, 12f, Theme.heroSub);
            Ui.lineHeight(tn, 1.3f);
            tn.setTextIsSelectable(true);
            termRow.addView(tn, Ui.lpmw(0, -2, 1, 8, 0, 0, 0));
        }
        hero.addView(termRow, Ui.lpm(-1, -2, 0, 11, 0, 0));

        // 操作行统一令牌：BTN_H 等高、R_BTN 圆角、图标 16 + 文字
        LinearLayout actRow = Ui.hbox(this);
        LinearLayout learnBtn = heroBtn("check", learned ? "已掌握" : "标记掌握",
                Theme.onPrimary, learned ? Theme.okBtnBg : Theme.primaryBtnBg);
        learnBtn.setOnClickListener(v -> {
            Data.setLearned(cmd.name, !Data.isLearned(cmd.name));
            Ui.toast(this, Data.isLearned(cmd.name) ? "已完成学习，继续加油！" : "已取消标记");
            render();
        });
        actRow.addView(learnBtn, Ui.lp(0, Ui.dp(Ui.BTN_H), 1));
        LinearLayout copyBtn = heroBtn("copy", "复制示例", Theme.primary, Theme.primarySoft);
        copyBtn.setOnClickListener(v -> Ui.copy(this, cmd.ex, "示例已复制"));
        actRow.addView(copyBtn, Ui.lpmw(0, Ui.dp(Ui.BTN_H), 1, 8, 0, 0, 0));
        boolean termNo = "no".equals(cmd.term);
        LinearLayout termBtn = heroBtn("play", termNo ? "终端不可用" : "终端运行",
                termNo ? Theme.warnFg : Theme.primary,
                termNo ? Theme.warnBg : Theme.primarySoft);
        termBtn.setOnClickListener(v -> {
            if ("no".equals(cmd.term)) {
                Ui.toast(this, "该命令在内置终端不可用");
                return;
            }
            Intent i = new Intent(this, TerminalActivity.class);
            // 已有终端提到最前复用；先退出详情再跳转不叠栈，
            // 终端返回直接回来源（AI 对话/首页）
            i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            i.putExtra("command", "vi/vim".equals(cmd.name) ? "vi" : cmd.name);
            startActivity(i);
            finish();
        });
        actRow.addView(termBtn, Ui.lpmw(0, Ui.dp(Ui.BTN_H), 1, 8, 0, 0, 0));
        hero.addView(actRow, Ui.lpm(-1, -2, 0, 14, 0, 0));

        TextView aiBtn = Ui.primaryBtn(this, "AI 分析这条命令");
        aiBtn.setOnClickListener(v -> {
            Intent i = new Intent(this, AiActivity.class);
            i.putExtra("name", cmd.name);
            startActivity(i);
        });
        hero.addView(aiBtn, Ui.lpm(-1, Ui.dp(Ui.BTN_H), 0, 8, 0, 0));
        page.addView(hero, Ui.lp(-1, -2));
        if ("no".equals(cmd.term)) {
            LinearLayout nb = Ui.hbox(this);
            nb.setBackground(Ui.roundStroke(Theme.warnBg, 14, Theme.warnFg, 1));
            nb.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(12));
            nb.setGravity(Gravity.CENTER_VERTICAL);
            nb.addView(Ui.icon(this, "alert", Theme.warnFg, 20),
                    Ui.lpm(Ui.dp(20), Ui.dp(20), 0, 0, 10, 0));
            TextView nt = Ui.tvb(this,
                    "本终端不可用，仅讲解用法\n请在真实 Linux 终端执行"
                    + (cmd.termNote.isEmpty() ? "" : "：" + cmd.termNote),
                    13f, Theme.warnFg);
            Ui.lineHeight(nt, 1.35f);
            nb.addView(nt, Ui.lp(0, -2, 1));
            page.addView(nb, Ui.lpm(-1, -2, 0, 12, 0, 0));
        }

        if (!cmd.usage.isEmpty()) {
            page.addView(Ui.sectionTitle(this, "用法格式", 4));
            LinearLayout ub = Ui.hbox(this);
            ub.setBackground(Ui.round(Theme.primarySoft, 13));
            ub.setPadding(Ui.dp(12), Ui.dp(11), Ui.dp(6), Ui.dp(11));
            TextView ut = Ui.mono(this, cmd.usage, 12.5f, Theme.primary, false);
            ut.setTextIsSelectable(true);
            ub.addView(ut, Ui.lp(0, -2, 1));
            TextView uc = Ui.tvb(this, "复制", 10f, Theme.primary);
            uc.setGravity(Gravity.CENTER);
            uc.setMinWidth(Ui.dp(48));
            uc.setMinHeight(Ui.dp(40));
            uc.setPadding(Ui.dp(8), Ui.dp(4), Ui.dp(8), Ui.dp(4));
            uc.setBackground(Ui.round(Theme.surface, 6));
            uc.setOnClickListener(v -> Ui.copy(this, cmd.usage, "用法已复制"));
            ub.addView(uc, Ui.lp(-2, -2));
            page.addView(ub, Ui.lp(-1, -2));
        }

        if (!cmd.scene.isEmpty()) {
            page.addView(Ui.sectionTitle(this, "典型场景", 18));
            LinearLayout card = Ui.vbox(this);
            card.setPadding(Ui.dp(15), Ui.dp(6), Ui.dp(15), Ui.dp(12));
            Ui.cardBg(card, Ui.R_CARD);
            String[] lines = cmd.scene.split("\n");
            boolean first = true;
            for (String ln : lines) {
                if (ln.trim().isEmpty()) continue;
                if (!first) {
                    View dv = Ui.divider(this);
                    LinearLayout.LayoutParams dp2 =
                            (LinearLayout.LayoutParams) dv.getLayoutParams();
                    dp2.setMargins(Ui.dp(17), 0, 0, 0);
                    dv.setLayoutParams(dp2);
                    card.addView(dv);
                }
                first = false;
                LinearLayout srow = Ui.hbox(this);
                srow.setGravity(Gravity.TOP);
                srow.setPadding(0, Ui.dp(8), 0, Ui.dp(8));
                View dot = new View(this);
                dot.setBackground(Ui.round(Ui.catFg(cmd.cat), 4));
                srow.addView(dot, Ui.lpm(Ui.dp(7), Ui.dp(7), 0, 7, 10, 0));
                TextView t = Ui.tv(this, ln.trim(), 13f, Theme.sub);
                Ui.lineHeight(t, 1.3f);
                t.setTextIsSelectable(true);
                srow.addView(t, Ui.lp(0, -2, 1));
                card.addView(srow, Ui.lp(-1, -2));
            }
            page.addView(card, Ui.lp(-1, -2));
        }

        if (!cmd.syn.isEmpty()) {
            page.addView(Ui.sectionTitle(this, "常用参数与要点", 18));
            LinearLayout card = Ui.vbox(this);
            card.setPadding(Ui.dp(15), Ui.dp(6), Ui.dp(15), Ui.dp(12));
            Ui.cardBg(card, Ui.R_CARD);
            for (int i = 0; i < cmd.syn.size(); i++) {
                String[] s = cmd.syn.get(i);
                LinearLayout row = Ui.hbox(this);
                row.setGravity(Gravity.TOP);
                row.setPadding(0, Ui.dp(9), 0, Ui.dp(9));
                TextView opt = Ui.mono(this, s[0], 11.5f, Theme.primary, true);
                opt.setGravity(Gravity.CENTER);
                opt.setSingleLine(false);
                opt.setPadding(Ui.dp(6), Ui.dp(5), Ui.dp(6), Ui.dp(5));
                opt.setBackground(Ui.round(Theme.primarySoft, 8));
                int ow = (int) (18 + s[0].length() * 7.4f);
                ow = Math.max(64, Math.min(158, ow));
                LinearLayout optCol = Ui.vbox(this);
                optCol.addView(opt, Ui.lp(-1, -2));
                TextView typeTv = Ui.tv(this, Cmd.synType(cmd.name, s[0]),
                        9.5f, Theme.hint);
                typeTv.setGravity(Gravity.CENTER);
                optCol.addView(typeTv, Ui.lpm(-1, -2, 0, 3, 0, 0));
                row.addView(optCol, Ui.lpm(Ui.dp(ow), -2, 0, 0, 12, 0));
                TextView d = Ui.tv(this, s[1], 12.5f, Theme.sub);
                Ui.lineHeight(d, 1.35f);
                d.setPadding(0, 0, 0, Ui.dp(2));
                d.setTextIsSelectable(true);
                row.addView(d, Ui.lp(0, -2, 1));
                card.addView(row, Ui.lp(-1, -2));
                if (i < cmd.syn.size() - 1) card.addView(Ui.divider(this));
            }
            page.addView(card, Ui.lp(-1, -2));
        }

        if (!cmd.ex.isEmpty()) {
            page.addView(Ui.sectionTitle(this, "参考示例", 18));
            page.addView(exampleBlock(cmd.ex), Ui.lp(-1, -2));
        }
        if (!cmd.tip.isEmpty()) {
            page.addView(Ui.sectionTitle(this, "学习提示", 18));
            page.addView(Ui.noteBox(this, cmd.tip, false), Ui.lp(-1, -2));
        }
        if (!cmd.warn.isEmpty()) {
            page.addView(Ui.sectionTitle(this, "常见坑 / 风险", 18));
            page.addView(Ui.noteBox(this, cmd.warn, true), Ui.lp(-1, -2));
        }
        if (!cmd.rel.isEmpty()) {
            page.addView(Ui.sectionTitle(this, "相关命令", 18));
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.setClipToPadding(false);
            LinearLayout chips = Ui.hbox(this);
            chips.setClipToPadding(false);
            for (String rel : cmd.rel) {
                if (!Data.BY_NAME.containsKey(rel)) continue;
                TextView chip = Ui.mono(this, rel, 12f, Theme.primary, false);
                chip.setGravity(Gravity.CENTER);
                chip.setSingleLine(true);
                chip.setMinHeight(Ui.dp(44));
                chip.setPadding(Ui.dp(13), 0, Ui.dp(13), 0);
                chip.setBackground(Ui.btnBg(Theme.primarySoft, Ui.R_CHIP));
                chip.setClickable(true);
                chip.setOnClickListener(v -> openCmd(rel));
                chips.addView(chip, Ui.lpm(-2, Ui.dp(44), 0, 0, 7, 0));
            }
            hs.addView(chips, Ui.lp(-2, -2));
            page.addView(hs, Ui.lp(-1, -2));
        }

        // 上一条 / 下一条
        int idx = -1;
        for (int i = 0; i < Data.COMMANDS.size(); i++) {
            if (Data.COMMANDS.get(i).name.equals(cmd.name)) { idx = i; break; }
        }
        if (idx >= 0) {
            LinearLayout navRow = Ui.hbox(this);
            Cmd prev = idx > 0 ? Data.COMMANDS.get(idx - 1) : null;
            Cmd nxt = idx < Data.COMMANDS.size() - 1
                    ? Data.COMMANDS.get(idx + 1) : null;
            navRow.addView(navBtn(prev == null ? "已是第一条" : prev.name, prev, true),
                    Ui.lp(0, Ui.dp(Ui.BTN_H), 1));
            navRow.addView(new View(this), Ui.lp(Ui.dp(8), 1));
            navRow.addView(navBtn(nxt == null ? "已是最后一条" : nxt.name, nxt, false),
                    Ui.lp(0, Ui.dp(Ui.BTN_H), 1));
            page.addView(navRow, Ui.lpm(-1, -2, 0, 20, 0, 0));
        }
        TextView bottom = Ui.tv(this, "Linux 命令手册 · 本地命令库", 10.5f, Theme.sub);
        bottom.setGravity(Gravity.CENTER);
        page.addView(bottom, Ui.lpm(-1, -2, 0, 26, 0, 0));

        sc.addView(page, Ui.lp(-1, -2));
        if (!entered) { entered = true; Ui.staggerIn(page); }
        root.addView(sc, Ui.lp(-1, 0, 1));
    }

    private LinearLayout heroBtn(String icon, String s, int fg, int bg) {
        LinearLayout b = Ui.hbox(this);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Ui.dp(4), 0, Ui.dp(4), 0);
        b.setBackground(Ui.btnBg(bg, Ui.R_BTN));
        b.setClickable(true);
        b.addView(Ui.icon(this, icon, fg, 16), Ui.lpm(Ui.dp(16), Ui.dp(16), 0, 0, 5, 0));
        TextView t = Ui.tvb(this, s, 12.5f, fg);
        t.setSingleLine(true);
        b.addView(t, Ui.lp(-2, -2));
        return b;
    }

    private LinearLayout navBtn(String label, Cmd target, boolean left) {
        LinearLayout b = Ui.hbox(this);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Ui.dp(10), 0, Ui.dp(10), 0);
        b.setBackground(target != null ? Ui.btnBg(Theme.primarySoft, Ui.R_BTN)
                : Ui.round(Theme.chip, Ui.R_BTN));
        b.setAlpha(target != null ? 1f : 0.55f);
        int fg = target != null ? Theme.primary : Theme.hint;
        if (left && target != null) b.addView(Ui.icon(this, "chevL", fg, 16),
                Ui.lpm(Ui.dp(16), Ui.dp(16), 0, 0, 4, 0));
        TextView t = Ui.tvb(this, label, 12.5f, fg);
        t.setSingleLine(true);
        Ui.ellipsize(t, 1);
        b.addView(t, Ui.lp(-2, -2));
        if (!left && target != null) b.addView(Ui.icon(this, "chevR", fg, 16),
                Ui.lpm(Ui.dp(16), Ui.dp(16), 4, 0, 0, 0));
        if (target != null) {
            b.setClickable(true);
            b.setOnClickListener(v -> openCmd(target.name));
        }
        return b;
    }

    // FA exampleBlock：code 底 r14，头行提示+复制全部，逐行点击复制
    private LinearLayout exampleBlock(String code) {
        LinearLayout wrap = Ui.vbox(this);
        wrap.setBackground(Ui.round(Theme.codeBg, 14));
        wrap.setPadding(0, Ui.dp(6), 0, Ui.dp(8));
        LinearLayout head = Ui.hbox(this);
        head.setPadding(Ui.dp(14), Ui.dp(4), Ui.dp(10), Ui.dp(8));
        head.addView(Ui.tv(this, "点击任意一行复制命令", 10.5f, Theme.c("#8FA3BF")),
                Ui.lp(0, -2, 1));
        TextView copyAll = Ui.tvb(this, "⧉ 复制全部", 12f, Theme.c("#BFD4F5"));
        copyAll.setGravity(Gravity.CENTER);
        copyAll.setMinHeight(Ui.dp(40));
        copyAll.setPadding(Ui.dp(10), Ui.dp(6), Ui.dp(11), Ui.dp(6));
        copyAll.setBackground(Ui.round(Theme.c("#26344D"), 9));
        copyAll.setOnClickListener(v -> Ui.copy(this, code, "全部示例已复制"));
        head.addView(copyAll, Ui.lp(-2, -2));
        wrap.addView(head, Ui.lp(-1, -2));
        View hline = new View(this);
        hline.setBackgroundColor(Theme.c("#1E2A3F"));
        wrap.addView(hline, Ui.lpm(-1, Math.max(1, Ui.dp(1)), 14, 0, 14, 6));
        for (String line : code.split("\n", -1)) {
            if (line.isEmpty()) {
                wrap.addView(new View(this), Ui.lp(-1, Ui.dp(8)));
                continue;
            }
            String display = line;
            int hash = line.indexOf(" #");
            if (hash > 0 && line.length() > 34) {
                display = line.substring(0, hash).trim() + "\n"
                        + line.substring(hash + 1).trim();
            }
            TextView t = Ui.mono(this, display, 12f, Theme.codeFg, false);
            t.setLineSpacing(Ui.dp(4), 1f);
            t.setMinHeight(Ui.dp(40));
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setPadding(Ui.dp(14), Ui.dp(5), Ui.dp(14), Ui.dp(5));
            t.setClickable(true);
            final String thisLine = line;
            t.setOnClickListener(v -> {
                String txt = thisLine.replaceAll("\\s+$", "");
                Ui.copy(this, txt, "已复制：" + (txt.length() > 30
                        ? MdParse.cap(txt, 30) + "…" : txt));
            });
            wrap.addView(t, Ui.lp(-1, -2));
        }
        return wrap;
    }
}
