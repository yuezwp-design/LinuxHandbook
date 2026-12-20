package com.yuez.linuxzs;

import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

// 分类详情：全部 / 基础 / 进阶 / 专题（专题 = 被项目教程引用的命令）
// 排版对齐 FusionApp 版 pages/category/main.lua
public class CategoryActivity extends BaseActivity {
    private String cat = "";
    private String levelTab = "全部";
    private String query = "";
    private List<Cmd> items = new ArrayList<>();
    private CmdAdapter adapter;
    private TextView emptyTv;
    private TextView heroPct, heroHint;
    private LinearLayout heroBarBox;
    private final List<TextView> tabTexts = new ArrayList<>();
    private final List<View> tabUls = new ArrayList<>();
    private static Set<String> projectCmds;
    private static boolean projectCmdsLoading;

    private static final String[] TABS = {"全部", "基础", "进阶", "专题"};

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Data.ensureLoaded();
        cat = getIntent().getStringExtra("cat");
        cat = cat == null ? "" : cat.trim();
        if (cat.isEmpty()) cat = "全部命令";
        LinearLayout root = Ui.vbox(this);
        root.setBackgroundColor(Theme.bg);
        int total = 0, learned = 0;
        for (Cmd c : Data.COMMANDS) {
            if (inCat(c)) {
                total++;
                if (Data.isLearned(c.name)) learned++;
            }
        }
        android.widget.FrameLayout themeBtn = Ui.iconCircle(this,
                Theme.dark ? "sun" : "moon", Theme.sub, 0, 44, Ui.ICON);
        themeBtn.setContentDescription("主题");
        themeBtn.setOnClickListener(v -> {
            Store.setThemeMode(Theme.nextMode());
            Theme.apply(this);
            recreate();
        });
        root.addView(Ui.subTopBar(this, cat,
                total + " 条命令 · 已学 " + learned, true,
                themeBtn), Ui.lp(-1, -2));
        // themeBtn 尺寸 38
        themeBtn.setLayoutParams(Ui.lp(Ui.dp(44), Ui.dp(44)));

        ListView list = new ListView(this);
        list.setDivider(new ColorDrawable(0));
        list.setDividerHeight(0);
        list.setVerticalScrollBarEnabled(false);
        list.setClipToPadding(false);
        list.setPadding(0, Ui.dp(12), 0, Ui.dp(48));
        list.addHeaderView(header(total, learned), null, false);
        list.addFooterView(footer(), null, false);
        adapter = new CmdAdapter(this, items, new CmdAdapter.Listener() {
            @Override public void onOpen(Cmd c) { openCmd(c.name); }
            @Override public void onFavChanged(Cmd c) {}
        });
        list.setAdapter(adapter);
        root.addView(list, Ui.lp(-1, 0, 1));
        emptyTv = Ui.tv(this, "没有匹配的命令", 13.5f, Theme.sub);
        emptyTv.setGravity(Gravity.CENTER);
        emptyTv.setVisibility(View.GONE);
        root.addView(emptyTv, Ui.lpm(-1, -2, 16, 30, 16, 20));
        setContentView(root);
        Ui.staggerIn(root);
        refresh();
    }

    @Override protected void onResume() {
        super.onResume();
        if (adapter != null) refresh();
    }

    // FA 头部：搜索胶囊 h46 r22 → 下划线 tab → 进度 Hero r22
    private View header(int total, int learned) {
        LinearLayout box = Ui.vbox(this);
        box.setPadding(Ui.dp(14), 0, Ui.dp(14), 0);
        LinearLayout searchCap = Ui.hbox(this);
        searchCap.setBackground(Ui.round(Theme.chip, 22));
        searchCap.setPadding(Ui.dp(16), 0, Ui.dp(16), 0);
        searchCap.addView(Ui.icon(this, "search", Theme.hint, Ui.ICON_SM),
                Ui.lp(Ui.dp(Ui.ICON_SM), Ui.dp(Ui.ICON_SM)));
        EditText ed = new EditText(this);
        ed.setHint("搜索本分类命令…");
        ed.setHintTextColor(Theme.hint);
        ed.setTextColor(Theme.text);
        ed.setTextSize(13.5f);
        ed.setSingleLine(true);
        ed.setBackground(null);
        ed.setPadding(Ui.dp(9), 0, 0, 0);
        ed.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                query = s.toString().trim();
                refresh();
            }
        });
        searchCap.addView(ed, Ui.lp(0, -1, 1));
        box.addView(searchCap, Ui.lpm(-1, Ui.dp(44), 0, 0, 0, 10));

        LinearLayout tabRow = Ui.hbox(this);
        for (String name : TABS) {
            LinearLayout cell = Ui.vbox(this);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setClickable(true);
            cell.setPadding(Ui.dp(14), Ui.dp(8), Ui.dp(14), Ui.dp(6));
            cell.setMinimumHeight(Ui.dp(44));
            TextView tt = Ui.tv(this, name, 13.5f, Theme.sub);
            tt.setSingleLine(true);
            cell.addView(tt, Ui.lp(-2, -2));
            View ul = new View(this);
            ul.setBackground(Ui.round(0, 2));
            cell.addView(ul, Ui.lpm(Ui.dp(22), Ui.dp(3), 0, 6, 0, 0));
            tabTexts.add(tt);
            tabUls.add(ul);
            cell.setOnClickListener(v -> { levelTab = name; refresh(); });
            tabRow.addView(cell, Ui.lp(-2, -2));
        }
        box.addView(tabRow, Ui.lpm(-1, -2, 0, 0, 0, 12));

        int pct = total > 0 ? learned * 100 / total : 0;
        LinearLayout hero = Ui.vbox(this);
        hero.setBackground(Ui.grad(Theme.heroGradA, Theme.heroGradB, Ui.R_HERO));
        hero.setPadding(Ui.dp(15), Ui.dp(13), Ui.dp(15), Ui.dp(13));
        LinearLayout r1 = Ui.hbox(this);
        r1.addView(Ui.tvb(this, "学习进度", 15f, Theme.heroFg), Ui.lp(0, -2, 1));
        TextView t2 = Ui.mono(this, learned + "/" + total + " · " + pct + "%",
                11.5f, Theme.heroFg, true);
        heroPct = t2;
        t2.setGravity(Gravity.RIGHT);
        r1.addView(t2, Ui.lp(-2, -2));
        hero.addView(r1, Ui.lp(-1, -2));
        heroBarBox = Ui.vbox(this);
        heroBarBox.addView(Ui.progress(this, pct, 6, Theme.primary, Theme.line),
                Ui.lp(-1, Ui.dp(6)));
        hero.addView(heroBarBox, Ui.lpm(-1, -2, 0, 12, 0, 0));
        TextView t3 = Ui.tv(this, learned == total && total > 0
                ? "这个分类全部掌握了，太棒了！"
                : "点进命令详情，标记“已掌握”来推进进度", 11.5f, Theme.heroFg);
        t3.setAlpha(0.94f);
        heroHint = t3;
        hero.addView(t3, Ui.lpm(-1, -2, 0, 10, 0, 0));
        box.addView(hero, Ui.lpm(-1, -2, 0, 0, 0, 12));
        return box;
    }

    private View footer() {
        LinearLayout box = Ui.vbox(this);
        box.setPadding(Ui.dp(14), 0, Ui.dp(14), 0);
        box.addView(Ui.darkBanner(this, "更多命令，持续更新中",
                "本地命令库 · 断网可用", "✦"), Ui.lpm(-1, -2, 0, 6, 0, 0));
        return box;
    }

    // 空 cat 回退为“全部命令”时列表也真列全部，标题与内容一致
    private boolean inCat(Cmd c) {
        return "全部命令".equals(cat) || c.cat.equals(cat);
    }

    private void refresh() {
        // 进度 Hero 随已掌握状态实时刷新（详情返回后不旧数）
        if (heroPct != null && heroBarBox != null) {
            int total = 0, learned = 0;
            for (Cmd c : Data.COMMANDS) {
                if (inCat(c)) {
                    total++;
                    if (Data.isLearned(c.name)) learned++;
                }
            }
            int pct = total > 0 ? learned * 100 / total : 0;
            heroPct.setText(learned + "/" + total + " · " + pct + "%");
            heroBarBox.removeAllViews();
            heroBarBox.addView(Ui.progress(this, pct, 6, Theme.primary, Theme.line),
                    Ui.lp(-1, Ui.dp(6)));
            if (heroHint != null) heroHint.setText(learned == total && total > 0
                    ? "这个分类全部掌握了，太棒了！"
                    : "点进命令详情，标记“已掌握”来推进进度");
        }
        for (int i = 0; i < TABS.length; i++) {
            boolean sel = TABS[i].equals(levelTab);
            tabTexts.get(i).setTextColor(sel ? Theme.text : Theme.sub);
            tabTexts.get(i).setTypeface(sel
                    ? android.graphics.Typeface.DEFAULT_BOLD
                    : android.graphics.Typeface.DEFAULT);
            tabUls.get(i).setBackground(Ui.round(sel ? Theme.gold : 0, 2));
        }
        if ("专题".equals(levelTab) && projectCmds == null) {
            items.clear();
            adapter.notifyDataSetChanged();
            emptyTv.setText("正在整理教程专题命令…");
            emptyTv.setVisibility(View.VISIBLE);
            loadProjectCmds(() -> { if (!isFinishing()) refresh(); });
            return;
        }
        List<Cmd> out = new ArrayList<>();
        String q = Cmd.normalizeQuery(query);
        String[] qtoks = Cmd.queryTokens(q);
        for (Cmd c : Data.COMMANDS) {
            if (!inCat(c)) continue;
            if ("基础".equals(levelTab) && !"基础".equals(c.level)) continue;
            if ("进阶".equals(levelTab) && !"进阶".equals(c.level)) continue;
            if ("专题".equals(levelTab) && !projectCmds.contains(c.name)) continue;
            if (!c.matchesTokens(qtoks)) continue;
            out.add(c);
        }
        items.clear();
        items.addAll(out);
        adapter.notifyDataSetChanged();
        emptyTv.setText("专题".equals(levelTab) && query.isEmpty()
                ? "这个分类暂无被项目教程引用的命令。" : "没有匹配的命令");
        emptyTv.setVisibility(out.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void loadProjectCmds(Runnable done) {
        if (projectCmdsLoading) return;
        projectCmdsLoading = true;
        Set<String> acc = new HashSet<>();
        JSONArray arr = LocalData.projects(this);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject proj = arr.optJSONObject(i);
            JSONArray rel = proj == null ? null : proj.optJSONArray("related_commands");
            if (rel != null) {
                for (int j = 0; j < rel.length(); j++) {
                    String name = rel.optString(j, "");
                    if (!name.isEmpty()) acc.add(name);
                }
            }
        }
        projectCmds = acc;
        projectCmdsLoading = false;
        done.run();
    }
}
