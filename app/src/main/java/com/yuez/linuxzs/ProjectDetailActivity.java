package com.yuez.linuxzs;

import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;

// 项目教程详情：目标 / 步骤（命令可复制/终端运行）/ 相关命令 / 常见错误 / AI 分析
// 排版对齐 FusionApp 版 pages/projects/main.lua renderDetail
public class ProjectDetailActivity extends BaseActivity {
    private LinearLayout root;
    private int id;
    private String slug = "";
    private ScrollView detailScroll;
    private int savedScrollY;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Data.ensureLoaded();
        id = getIntent().getIntExtra("id", 0);
        slug = getIntent().getStringExtra("slug");
        slug = slug == null ? "" : slug.trim();
        root = Ui.vbox(this);
        root.setBackgroundColor(Theme.bg);
        setContentView(root);
        showLoading("项目教程", "跟着做一遍");
        load();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        recreate();
    }

    private void topBar(String title, String sub) {
        android.widget.FrameLayout themeBtn = Ui.iconCircle(this,
                Theme.dark ? "sun" : "moon", Theme.sub, 0, 44, Ui.ICON);
        themeBtn.setContentDescription("主题");
        themeBtn.setLayoutParams(Ui.lp(Ui.dp(44), Ui.dp(44)));
        themeBtn.setOnClickListener(v -> {
            Store.setThemeMode(Theme.nextMode());
            Theme.apply(this);
            recreate();
        });
        root.addView(Ui.subTopBar(this, title, sub, true, themeBtn), Ui.lp(-1, -2));
    }

    private void showLoading(String title, String sub) {
        root.removeAllViews();
        topBar(title, sub);
        ScrollView sc = new ScrollView(this);
        detailScroll = sc;
        sc.setVerticalScrollBarEnabled(false);
        sc.setClipToPadding(false);
        LinearLayout page = Ui.vbox(this);
        page.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(48));
        for (int i = 0; i < 4; i++) {
            LinearLayout row = Ui.hbox(this);
            row.setPadding(Ui.dp(14), Ui.dp(14), Ui.dp(14), Ui.dp(14));
            Ui.cardBg(row, Ui.R_CARD);
            View tile = new View(this);
            tile.setBackground(Ui.round(Theme.primarySoft, 13));
            row.addView(tile, Ui.lpm(Ui.dp(46), Ui.dp(46), 0, 0, 12, 0));
            LinearLayout col = Ui.vbox(this);
            View b1 = new View(this);
            b1.setBackground(Ui.round(Theme.chip, 8));
            col.addView(b1, Ui.lp(Ui.dp(120), Ui.dp(16)));
            View b2 = new View(this);
            b2.setBackground(Ui.round(Theme.chip, 6));
            col.addView(b2, Ui.lpm(-1, Ui.dp(12), 0, 9, 0, 0));
            row.addView(col, Ui.lp(0, -2, 1));
            page.addView(row, Ui.lpm(-1, -2, 0, 0, 0, 10));
        }
        sc.addView(page, Ui.lp(-1, -2));
        root.addView(sc, Ui.lp(-1, 0, 1));
    }

    private void load() {
        JSONObject p = id > 0 ? LocalData.projectById(this, id)
                : LocalData.projectBySlug(this, slug);
        {
            if (p == null) {
                root.removeAllViews();
                topBar("项目教程", "跟着做一遍");
                ScrollView sc = new ScrollView(this);
                sc.setVerticalScrollBarEnabled(false);
                LinearLayout page = Ui.vbox(this);
                page.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(48));
                LinearLayout inner = Ui.vbox(this);
                inner.setGravity(Gravity.CENTER_HORIZONTAL);
                inner.setPadding(Ui.dp(22), Ui.dp(26), Ui.dp(22), Ui.dp(22));
                Ui.cardBg(inner, Ui.R_CARD);
                inner.addView(Ui.icon(this, "alert", Theme.hint, 34),
                        Ui.lp(Ui.dp(40), Ui.dp(40)));
                TextView t = Ui.tvb(this, "加载失败", 16f, Theme.text);
                t.setGravity(Gravity.CENTER);
                inner.addView(t, Ui.lpm(-1, -2, 0, 12, 0, 0));
                TextView sub = Ui.tv(this, "本地没有这个项目教程。",
                        12.5f, Theme.sub);
                sub.setGravity(Gravity.CENTER);
                Ui.lineHeight(sub, 1.3f);
                inner.addView(sub, Ui.lpm(-1, -2, 0, 6, 0, 0));
                TextView retry = Ui.primaryBtn(this, "重新加载");
                retry.setOnClickListener(v -> recreate());
                inner.addView(retry, Ui.lpm(Ui.dp(170), Ui.dp(Ui.BTN_H), 0, 16, 0, 0));
                page.addView(inner, Ui.lpm(-1, -2, 0, 24, 0, 0));
                sc.addView(page, Ui.lp(-1, -2));
                root.addView(sc, Ui.lp(-1, 0, 1));
                return;
            }
            render(p);
        }
    }

    private void render(JSONObject p) {
        root.removeAllViews();
        JSONArray stepsArr = p.optJSONArray("steps");
        int stepCount = stepsArr == null ? 0 : stepsArr.length();
        topBar(p.optString("title", "项目教程"),
                "项目 " + p.optInt("num", 0)
                        + (stepCount > 0 ? " · " + stepCount + " 步" : ""));
        ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        sc.setClipToPadding(false);
        LinearLayout page = Ui.vbox(this);
        page.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(48));

        // 头卡 r22 grad pad 18/17
        LinearLayout hero = Ui.vbox(this);
        hero.setBackground(Ui.grad(Theme.heroGradA, Theme.heroGradB, Ui.R_HERO));
        hero.setPadding(Ui.dp(15), Ui.dp(13), Ui.dp(15), Ui.dp(13));
        String fullTitle = p.optString("title", "项目教程");
        if (fullTitle.length() > 16) {
            TextView heroTitle = Ui.tvb(this, fullTitle, 17f, Theme.heroFg);
            Ui.lineHeight(heroTitle, 1.3f);
            hero.addView(heroTitle, Ui.lp(-1, -2));
        }
        String intro = p.optString("intro", "");
        if (!intro.isEmpty()) {
            TextView hi = Ui.tv(this, intro, 13f, Theme.heroFg);
            Ui.lineHeight(hi, 1.3f);
            hero.addView(hi, Ui.lpm(-1, -2, 0, 8, 0, 0));
        }
        if (stepCount > 0) {
            int doneCount = 0;
            for (int i = 0; i < stepCount; i++) if (stepDone(p, i)) doneCount++;
            TextView prog = Ui.tv(this, "已完成 " + doneCount + "/" + stepCount
                    + " 步" + (doneCount == stepCount ? " · 全部完成" : ""),
                    12f, Theme.heroFg);
            hero.addView(prog, Ui.lpm(-1, -2, 0, 10, 0, 0));
            hero.addView(Ui.progress(this, doneCount * 100 / stepCount, 6,
                    Theme.primary, Theme.line), Ui.lpm(-1, Ui.dp(6), 0, 6, 0, 0));
        }
        page.addView(hero, Ui.lp(-1, -2));

        TextView aiBtn = Ui.primaryBtn(this, "AI 分析这个项目");
        aiBtn.setOnClickListener(v -> {
            Intent i = new Intent(this, AiActivity.class);
            i.putExtra("name", p.optString("title", ""));
            i.putExtra("kind", "project");
            startActivity(i);
        });
        page.addView(aiBtn, Ui.lpm(-1, Ui.dp(Ui.BTN_H), 0, 12, 0, 0));

        JSONArray goals = p.optJSONArray("goals");
        if (goals != null && goals.length() > 0) {
            page.addView(Ui.sectionTitle(this, "学习目标", 20));
            LinearLayout card = Ui.vbox(this);
            card.setPadding(Ui.dp(15), Ui.dp(13), Ui.dp(15), Ui.dp(13));
            Ui.cardBg(card, Ui.R_CARD);
            for (int i = 0; i < goals.length(); i++) {
                LinearLayout row = Ui.hbox(this);
                row.setGravity(Gravity.TOP);
                row.addView(Ui.icon(this, "check", Theme.primary, 15),
                        Ui.lpm(Ui.dp(15), Ui.dp(15), 0, 2, 9, 0));
                TextView t = Ui.tv(this, goals.optString(i, ""), 13.5f, Theme.text);
                Ui.lineHeight(t, 1.3f);
                row.addView(t, Ui.lp(0, -2, 1));
                card.addView(row, Ui.lpm(-1, -2, 0, i > 0 ? 10 : 0, 0, 0));
            }
            page.addView(card, Ui.lp(-1, -2));
        }

        if (stepsArr != null && stepsArr.length() > 0) {
            page.addView(Ui.sectionTitle(this, "动手步骤", 20));
            for (int i = 0; i < stepsArr.length(); i++) {
                JSONObject s = stepsArr.optJSONObject(i);
                LinearLayout card = Ui.vbox(this);
                card.setPadding(Ui.dp(15), Ui.dp(14), Ui.dp(15), Ui.dp(14));
                Ui.cardBg(card, Ui.R_CARD);
                if (s == null) {
                    TextView t = Ui.tv(this, stepsArr.optString(i, ""), 13f, Theme.sub);
                    Ui.lineHeight(t, 1.3f);
                    card.addView(t, Ui.lp(-1, -2));
                } else {
                    LinearLayout row = Ui.hbox(this);
                    TextView badge = Ui.mono(this, String.valueOf(i + 1), 14f,
                            Theme.onPrimary, true);
                    badge.setGravity(Gravity.CENTER);
                    badge.setBackground(Ui.grad(Theme.primary, Theme.gold, 13));
                    row.addView(badge, Ui.lpm(Ui.dp(30), Ui.dp(30), 0, 0, 10, 0));
                    String stTitle = s.optString("title", "");
                    if (stTitle.isEmpty()) stTitle = "第 " + (i + 1) + " 步";
                    TextView st = Ui.tvb(this, stTitle, 15.5f, Theme.text);
                    Ui.lineHeight(st, 1.3f);
                    row.addView(st, Ui.lp(0, -2, 1));
                    final int stepIdx = i;
                    boolean done = stepDone(p, i);
                    TextView doneBtn = Ui.tvb(this, done ? "✓ 已完成" : "标记完成",
                            12f, done ? Theme.ok : Theme.primary);
                    doneBtn.setGravity(Gravity.CENTER);
                    doneBtn.setMinHeight(Ui.dp(44));
                    doneBtn.setPadding(Ui.dp(10), 0, Ui.dp(10), 0);
                    doneBtn.setBackground(Ui.btnBg(done ? Theme.okSoft
                            : Theme.primarySoft, Ui.R_CHIP));
                    doneBtn.setClickable(true);
                    doneBtn.setOnClickListener(v -> {
                        savedScrollY = detailScroll == null ? 0
                                : detailScroll.getScrollY();
                        Store.sp().edit().putBoolean(stepKey(p, stepIdx),
                                !stepDone(p, stepIdx)).apply();
                        render(p);
                    });
                    row.addView(doneBtn, Ui.lpm(-2, Ui.dp(44), 8, 0, 0, 0));
                    card.addView(row, Ui.lp(-1, -2));
                    String desc = s.optString("desc", s.optString("body", ""));
                    if (!desc.isEmpty()) {
                        TextView d = Ui.tv(this, desc, 13f, Theme.sub);
                        Ui.lineHeight(d, 1.3f);
                        card.addView(d, Ui.lpm(-1, -2, 0, 10, 0, 0));
                    }
                    JSONArray cmds = s.optJSONArray("commands");
                    if (cmds != null) {
                        for (int j = 0; j < cmds.length(); j++) {
                            String code = cmds.optString(j, "");
                            if (code.isEmpty()) {
                                JSONObject co = cmds.optJSONObject(j);
                                if (co != null) code = co.optString("code",
                                        co.optString("cmd", ""));
                            }
                            if (!code.isEmpty()) {
                                card.addView(commandRow(code),
                                        Ui.lpm(-1, -2, 0, 10, 0, 0));
                            }
                        }
                    }
                    String code = s.optString("code", "");
                    if (!code.isEmpty()) {
                        card.addView(commandRow(code), Ui.lpm(-1, -2, 0, 10, 0, 0));
                    }
                    String expected = s.optString("expected", "");
                    if (!expected.isEmpty()) {
                        LinearLayout eb = Ui.hbox(this);
                        eb.setGravity(Gravity.TOP);
                        eb.setBackground(Ui.round(Theme.okSoft, 13));
                        eb.setPadding(Ui.dp(13), Ui.dp(11), Ui.dp(13), Ui.dp(11));
                        eb.addView(Ui.icon(this, "check", Theme.ok, 15),
                                Ui.lpm(Ui.dp(15), Ui.dp(15), 0, 2, 8, 0));
                        TextView t = Ui.tv(this, "预期结果：" + expected, 13f, Theme.ok);
                        Ui.lineHeight(t, 1.3f);
                        eb.addView(t, Ui.lp(0, -2, 1));
                        card.addView(eb, Ui.lpm(-1, -2, 0, 10, 0, 0));
                    }
                    String notes = s.optString("notes", s.optString("note", ""));
                    if (!notes.isEmpty()) {
                        card.addView(Ui.noteBox(this, notes, false),
                                Ui.lpm(-1, -2, 0, 10, 0, 0));
                    }
                }
                page.addView(card, Ui.lpm(-1, -2, 0, 0, 0, 12));
            }
        }

        JSONArray rel = p.optJSONArray("related_commands");
        if (rel != null && rel.length() > 0) {
            page.addView(Ui.sectionTitle(this, "相关命令", 8));
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.setClipToPadding(false);
            LinearLayout chips = Ui.hbox(this);
            chips.setClipToPadding(false);
            for (int i = 0; i < rel.length(); i++) {
                String name = rel.optString(i, "");
                if (name.isEmpty() || !Data.BY_NAME.containsKey(name)) continue;
                TextView chip = Ui.mono(this, name, 12f, Theme.primary, false);
                chip.setGravity(Gravity.CENTER);
                chip.setMinHeight(Ui.dp(44));
                chip.setPadding(Ui.dp(13), 0, Ui.dp(13), 0);
                chip.setBackground(Ui.round(Theme.primarySoft, 10));
                chip.setOnClickListener(v -> openCmd(name));
                chips.addView(chip, Ui.lpm(-2, -2, 0, 0, 7, 0));
            }
            hs.addView(chips, Ui.lp(-2, -2));
            page.addView(hs, Ui.lp(-1, -2));
        }

        JSONArray errors = p.optJSONArray("common_errors");
        if (errors != null && errors.length() > 0) {
            page.addView(Ui.sectionTitle(this, "常见错误", 20));
            for (int i = 0; i < errors.length(); i++) {
                JSONObject e = errors.optJSONObject(i);
                LinearLayout card = Ui.vbox(this);
                card.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(12));
                Ui.cardBg(card, 16);
                if (e != null) {
                    String eText = e.optString("error", "");
                    if (!eText.isEmpty()) {
                        TextView t = Ui.mono(this, eText, 12.5f, Theme.warnFg, false);
                        Ui.lineHeight(t, 1.3f);
                        card.addView(t, Ui.lp(-1, -2));
                    }
                    String fix = e.optString("fix", "");
                    String cause = e.optString("cause", "");
                    String body = (cause.isEmpty() ? "" : cause + "\n") + fix;
                    if (!body.isEmpty()) {
                        TextView t = Ui.tv(this, body, 13f, Theme.sub);
                        Ui.lineHeight(t, 1.3f);
                        card.addView(t, Ui.lpm(-1, -2, 0, eText.isEmpty() ? 0 : 7, 0, 0));
                    }
                } else {
                    TextView t = Ui.tv(this, errors.optString(i, ""), 13f, Theme.sub);
                    Ui.lineHeight(t, 1.3f);
                    card.addView(t, Ui.lp(-1, -2));
                }
                page.addView(card, Ui.lpm(-1, -2, 0, 0, 0, 10));
            }
        }
        TextView bottom = Ui.tv(this, "做完一步再下一步，卡住就点上面的 AI 分析",
                12f, Theme.hint);
        bottom.setGravity(Gravity.CENTER);
        page.addView(bottom, Ui.lpm(-1, -2, 0, 22, 0, 0));
        sc.addView(page, Ui.lp(-1, -2));
        root.addView(sc, Ui.lp(-1, 0, 1));
        if (savedScrollY == 0) Ui.staggerIn(page);
        if (savedScrollY > 0) {
            final int y = savedScrollY;
            savedScrollY = 0;
            sc.post(() -> sc.scrollTo(0, y));
        }
    }

    private String stepKey(JSONObject p, int i) {
        String slugKey = p.optString("slug", "");
        if (slugKey.isEmpty()) slugKey = "id" + p.optInt("id", id);
        return "proj_done_" + slugKey + "_" + i;
    }
    private boolean stepDone(JSONObject p, int i) {
        return Store.sp().getBoolean(stepKey(p, i), false);
    }

    // FA commandRow：code 底 r13 pad 13/11，右下复制/在终端运行双钮
    private LinearLayout commandRow(String code) {
        LinearLayout wrap = Ui.vbox(this);
        wrap.setBackground(Ui.round(Theme.codeBg, 13));
        wrap.setPadding(Ui.dp(13), Ui.dp(11), Ui.dp(13), Ui.dp(11));
        boolean vmOnly = code.matches("(?s).*(\\b(sudo|dnf|yum|systemctl|mkfs\\S*|fdisk|nmcli|firewall-cmd|rpm|grub2?\\S*|hostnamectl|timedatectl|localectl|journalctl|lsblk|setfacl|getfacl|dig|mysql|redis-cli|ssh-keygen|ssh-copy-id|ss|sl|whereis|lscpu|parted|useradd|userdel|usermod|groupadd|passwd|mount|umount|iptables|setenforce|getenforce|semanage|restorecon|pvcreate|vgcreate|lvcreate|vsftpd|dhcpd|named|nginx|getent|java|mvn|node|npm|shutdown|poweroff|reboot|visudo)\\b|grep\\s+-oP).*");
        boolean placeholder = code.contains("账号名") || code.contains("你的")
                || code.contains("粘到这里") || code.contains("UUID=")
                || code.contains("改成强密码");
        if (vmOnly || placeholder) {
            TextView tag = Ui.tvb(this,
                    (vmOnly ? "需 RHEL 虚拟机" : "")
                            + (vmOnly && placeholder ? " · " : "")
                            + (placeholder ? "含占位符，替换后再执行" : ""),
                    // 标签压在深色代码底上（两模式同深），浅色 amber 对比度只有 2.62，固定用亮 amber
                    11.5f, 0xFFFFB84D);
            wrap.addView(tag, Ui.lpm(-1, -2, 0, 0, 0, 6));
        }
        TextView t = Ui.mono(this, code, 12.5f, Theme.codeFg, false);
        Ui.lineHeight(t, 1.3f);
        t.setTextIsSelectable(true);
        // 可选文本长按选字区：单行只有 15dp 高很难按中，撑到 40dp 触控下限
        t.setMinHeight(Ui.dp(40));
        t.setGravity(Gravity.CENTER_VERTICAL);
        wrap.addView(t, Ui.lp(-1, -2));
        LinearLayout row = Ui.hbox(this);
        row.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        LinearLayout copy = iconBtn("copy", "复制", Theme.primary, Theme.primarySoft);
        copy.setOnClickListener(v -> Ui.copy(this, code, "命令已复制"));
        row.addView(copy, Ui.lp(-2, Ui.dp(Ui.BTN_H_SM)));
        // 含占位符的命令进终端只会被清洗拦截/误执行：只给复制，替换后再跑；
        // 需虚拟机的命令仍可进终端，终端会明确提示替代办法（不假装能跑）
        LinearLayout run = iconBtn("play",
                placeholder ? "含占位符·先复制替换" : "在终端运行",
                Theme.onGold, Theme.gold);
        run.setOnClickListener(v -> {
            if (placeholder) {
                Ui.copy(this, code, "已复制，替换占位符后再到终端执行");
                return;
            }
            Store.sp().edit().putString("term_prefill", code)
                    .remove("term_prefill_run").apply();
            Ui.toast(this, vmOnly
                    ? "这条需 RHEL 虚拟机，终端里会提示手机上的替代办法"
                    : code.contains("\n")
                    ? "多行命令已逐行填入终端，末行确认后回车"
                    : "已填入终端，确认后回车执行");
            open(TerminalActivity.class);
        });
        row.addView(run, Ui.lpm(-2, Ui.dp(Ui.BTN_H_SM), 8, 0, 0, 0));
        wrap.addView(row, Ui.lpm(-1, -2, 0, 9, 0, 0));
        return wrap;
    }

    private LinearLayout iconBtn(String icon, String s, int fg, int bg) {
        LinearLayout b = Ui.hbox(this);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Ui.dp(12), 0, Ui.dp(12), 0);
        b.setBackground(Ui.btnBg(bg, Ui.R_BTN));
        b.setClickable(true);
        b.addView(Ui.icon(this, icon, fg, 15), Ui.lpm(Ui.dp(15), Ui.dp(15), 0, 0, 5, 0));
        TextView t = Ui.tvb(this, s, 12f, fg);
        t.setSingleLine(true);
        b.addView(t, Ui.lp(-2, -2));
        return b;
    }
}
