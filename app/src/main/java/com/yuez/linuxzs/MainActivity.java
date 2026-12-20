package com.yuez.linuxzs;

import android.content.Intent;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import org.json.JSONArray;
import org.json.JSONObject;

// 主界面：顶栏（与页面同色系）+ 底部导航（首页/分类/教程/收藏/我的）
// 排版尺寸对齐 FusionApp 版 pages/main/main.lua
public class MainActivity extends BaseActivity {
    private FrameLayout content;
    private LinearLayout navBar, topBarBox;
    private String tab = "home";
    private String query = "";
    private String catFilter = "全部";
    private String catTab = "全部";
    private boolean firstResume = true;
    // 首页列表引用（搜索只刷数据不重建页面，避免丢焦点）
    private List<Cmd> homeFiltered;
    private CmdAdapter homeAdapter;
    private View homeEmpty;
    private boolean refocusSearch;
    private EditText homeSearch;
    // 列表滚动位置保存：进详情返回/onResume 重绘后恢复，不回顶。
    // key 记录建表时的 query+分类，筛选变化时不恢复（回顶看新结果）。
    private ListView homeList, favList;
    private int homeScrollPos, homeScrollTop, favScrollPos, favScrollTop;
    private String homeListKey = "", homeScrollKey = "";

    private static final String[][] NAV = {
        {"home", "首页", "home"}, {"cats", "分类", "grid"}, {"projects", "教程", "book"},
        {"fav", "收藏", "star"}, {"mine", "我的", "user"},
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = Ui.vbox(this);
        root.setBackgroundColor(Theme.bg);
        topBarBox = Ui.vbox(this);
        root.addView(topBarBox, Ui.lp(-1, -2));
        content = new FrameLayout(this);
        root.addView(content, Ui.lp(-1, 0, 1));
        navBar = Ui.hbox(this);
        navBar.setBackgroundColor(Theme.navBg);
        navBar.setPadding(Ui.dp(6), Ui.dp(6), Ui.dp(6), Ui.dp(6));
        View navLine = new View(this);
        navLine.setBackgroundColor(Theme.line);
        root.addView(navLine, Ui.lp(-1, Math.max(1, Ui.dp(1))));
        root.addView(navBar, Ui.lp(-1, -2));
        setContentView(root);
        if (savedInstanceState != null) {
            tab = savedInstanceState.getString("tab", "home");
            query = savedInstanceState.getString("query", "");
            catFilter = savedInstanceState.getString("catFilter", "全部");
            catTab = savedInstanceState.getString("catTab", "全部");
        }
        // 命令库本地同步解析：先加载再首绘，旧版先空绘一遍再重绘整页
        Data.loadCommands(null);
        showTab(tab);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("tab", tab);
        out.putString("query", query);
        out.putString("catFilter", catFilter);
        out.putString("catTab", catTab);
    }

    @Override protected void onResume() {
        super.onResume();
        if (firstResume) { firstResume = false; return; }
        if (Data.loaded) showTab(tab);
    }

    @Override public void onBackPressed() {
        if (!"home".equals(tab)) { showTab("home"); return; }
        super.onBackPressed();
    }

    // FA buildBottomBar：pad 6/7/6/9，图标 23，标签 10.5，选中金点 14x3
    private void buildNav() {
        navBar.removeAllViews();
        for (String[] n : NAV) {
            boolean sel = n[0].equals(tab);
            LinearLayout item = Ui.vbox(this);
            item.setGravity(Gravity.CENTER);
            item.setPadding(0, Ui.dp(3), 0, Ui.dp(1));
            item.setClickable(true);
            item.addView(Ui.icon(this, n[2], sel ? Theme.primary : Theme.hint, Ui.ICON),
                    Ui.lp(Ui.dp(Ui.ICON), Ui.dp(Ui.ICON)));
            TextView label = sel ? Ui.tvb(this, n[1], 12f, Theme.primary)
                    : Ui.tv(this, n[1], 12f, Theme.hint);
            label.setSingleLine(true);
            label.setGravity(Gravity.CENTER);
            item.addView(label, Ui.lpm(-2, -2, 0, 3, 0, 0));
            View dot = new View(this);
            dot.setBackground(Ui.round(Theme.gold, 2));
            dot.setVisibility(sel ? View.VISIBLE : View.INVISIBLE);
            item.addView(dot, Ui.lpm(Ui.dp(14), Ui.dp(3), 0, 3, 0, 0));
            final String key = n[0];
            Ui.pressable(item);
            item.setOnClickListener(v -> { if (!key.equals(tab)) showTab(key); });
            navBar.addView(item, Ui.lp(0, -2, 1));
        }
    }

    private String greet() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        return h < 6 ? "夜深了" : h < 9 ? "早上好" : h < 12 ? "上午好"
                : h < 14 ? "中午好" : h < 18 ? "下午好" : "晚上好";
    }

    // FA buildTopBar 尺寸；底色改与页面同色系（浅色浅顶栏），黑金只点缀
    private void buildTopBar() {
        topBarBox.removeAllViews();
        LinearLayout bar = Ui.vbox(this);
        bar.setBackgroundColor(Theme.surface);
        LinearLayout row = Ui.hbox(this);
        // 窄屏/大字体自适应：320dp+1.3 倍字体时标题曾被省略成「Linux 命…」，
        // 收缩 logo/按钮/边距并降低标题自适应字号下限保完整显示
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        boolean compactBar = dm.widthPixels / dm.density < 380
                || getResources().getConfiguration().fontScale > 1.15f;
        int barPad = compactBar ? 10 : 14;
        int logoSize = compactBar ? 34 : 40;
        int btnSize = compactBar ? 40 : 44;
        row.setPadding(Ui.dp(barPad), Ui.dp(6), Ui.dp(barPad), Ui.dp(2));
        FrameLayout logo = new FrameLayout(this);
        logo.setBackground(Ui.roundStroke(Theme.primarySoft, 13, Theme.line, 1));
        IconView logoIc = Ui.icon(this, "terminal", Theme.primary, 24);
        FrameLayout.LayoutParams logoP = new FrameLayout.LayoutParams(Ui.dp(24), Ui.dp(24));
        logoP.gravity = Gravity.CENTER;
        logo.addView(logoIc, logoP);
        // logo 与终端按钮同图标，紧凑模式隐藏 logo 腾宽度给标题
        if (!compactBar) row.addView(logo, Ui.lp(Ui.dp(logoSize), Ui.dp(logoSize)));
        LinearLayout titles = Ui.vbox(this);
        String title, sub;
        switch (tab) {
            case "cats":
                title = "命令分类";
                sub = Data.CATS.size() + " 个分类 · 点击分类筛选";
                break;
            case "projects":
                title = "项目教程";
                sub = "作业项目专题 · 跟着步骤做";
                break;
            case "fav":
                title = "我的收藏";
                sub = Data.FAV.size() + " 条已收藏";
                break;
            case "mine":
                title = "更多与设置";
                sub = "外观 · 学习 · 关于";
                break;
            default:
                title = "Linux 命令手册";
                sub = greet() + " · 已学 " + Data.LEARNED.size() + "/" + Data.COMMANDS.size();
                break;
        }
        TextView titleTv = Ui.tvb(this, title, compactBar ? 16f : 18f, Theme.text);
        titleTv.setSingleLine(true);
        Ui.ellipsize(titleTv, 1);
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            titleTv.setAutoSizeTextTypeUniformWithConfiguration(
                    compactBar ? 12 : 14, 18, 1,
                    android.util.TypedValue.COMPLEX_UNIT_SP);
        }
        titles.addView(titleTv, Ui.lp(-1, -2));
        TextView subTv = Ui.tv(this, sub, 12f, Theme.primary);
        subTv.setSingleLine(true);
        Ui.ellipsize(subTv, 1);
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            subTv.setAutoSizeTextTypeUniformWithConfiguration(
                    compactBar ? 9 : 10, 12, 1,
                    android.util.TypedValue.COMPLEX_UNIT_SP);
        }
        titles.addView(subTv, Ui.lp(-1, -2));
        row.addView(titles, Ui.lpmw(0, -2, 1, 12, 0, 0, 0));
        FrameLayout termBtn = Ui.iconCircle(this, "terminal", Theme.primary, Theme.chip, btnSize, Ui.ICON);
        termBtn.setContentDescription("终端");
        termBtn.setOnClickListener(v -> open(TerminalActivity.class));
        row.addView(termBtn, Ui.lp(Ui.dp(btnSize), Ui.dp(btnSize)));
        FrameLayout themeBtn = Ui.iconCircle(this, Theme.dark ? "sun" : "moon",
                Theme.text, Theme.chip, btnSize, Ui.ICON);
        themeBtn.setContentDescription("主题");
        themeBtn.setOnClickListener(v -> cycleTheme());
        row.addView(themeBtn, Ui.lpm(Ui.dp(btnSize), Ui.dp(btnSize), 6, 0, 0, 0));
        FrameLayout dice = Ui.iconCircle(this, "shuffle", Theme.text, Theme.chip, btnSize, Ui.ICON);
        dice.setContentDescription("随机一条");
        dice.setOnClickListener(v -> {
            if (!Data.COMMANDS.isEmpty()) {
                openCmd(Data.COMMANDS.get(
                        new Random().nextInt(Data.COMMANDS.size())).name);
            }
        });
        row.addView(dice, Ui.lpm(Ui.dp(btnSize), Ui.dp(btnSize), 6, 0, 0, 0));
        bar.addView(row, Ui.lp(-1, Ui.dp(56)));

        if ("home".equals(tab)) {
            // 搜索行 h54，搜索盒 h48 r24
            LinearLayout srow = Ui.hbox(this);
            srow.setPadding(Ui.dp(14), Ui.dp(2), Ui.dp(14), Ui.dp(6));
            LinearLayout searchBox = Ui.hbox(this);
            searchBox.setPadding(Ui.dp(16), 0, Ui.dp(6), 0);
            searchBox.setBackground(Ui.round(Theme.chip, 22));
            searchBox.addView(Ui.icon(this, "search", Theme.primary, Ui.ICON_SM),
                    Ui.lpm(Ui.dp(Ui.ICON_SM), Ui.dp(Ui.ICON_SM), 0, 0, 9, 0));
            EditText search = new EditText(this);
            homeSearch = search;
            search.setHint("搜索命令、描述、场景…");
            search.setHintTextColor(Theme.hint);
            search.setTextColor(Theme.text);
            search.setTextSize(13.5f);
            search.setSingleLine(true);
            search.setBackground(null);
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                android.graphics.drawable.GradientDrawable cur =
                        new android.graphics.drawable.GradientDrawable();
                cur.setColor(Theme.primary);
                cur.setSize(Ui.dp(2), Ui.dp(18));
                search.setTextCursorDrawable(cur);
            }
            search.setPadding(0, 0, 0, 0);
            search.setText(query);
            search.setSelection(query.length());
            searchBox.addView(search, Ui.lp(0, -1, 1));
            FrameLayout clear = Ui.iconCircle(this, "close", Theme.text, 0, 44, 12);
            clear.setContentDescription("清除搜索");
            clear.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
            clear.setOnClickListener(v -> search.setText(""));
            searchBox.addView(clear, Ui.lpm(Ui.dp(44), Ui.dp(44), 2, 0, 0, 0));
            search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
            search.setOnEditorActionListener((v, actionId, event) -> {
                Store.addSearchHistory(query);
                return false;
            });
            search.setOnFocusChangeListener((v, has) -> searchBox.setBackground(
                    has ? Ui.roundStroke(Theme.chip, 22, Theme.primary, 1)
                            : Ui.round(Theme.chip, 22)));
            search.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
                @Override public void afterTextChanged(Editable s) {
                    String q = s.toString().trim();
                    clear.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
                    if (q.equals(query)) return;
                    boolean wasDefault = query.isEmpty() && "全部".equals(catFilter);
                    query = q;
                    boolean isDefault = query.isEmpty() && "全部".equals(catFilter);
                    if (wasDefault != isDefault) {
                        refocusSearch = true;
                        showTab("home");
                        return;
                    }
                    if (homeFiltered != null && homeAdapter != null) {
                        List<Cmd> f = filterCommands();
                        homeFiltered.clear();
                        homeFiltered.addAll(f);
                        homeAdapter.notifyDataSetChanged();
                        if (homeEmpty != null) homeEmpty.setVisibility(
                                f.isEmpty() ? View.VISIBLE : View.GONE);
                    }
                }
            });
            srow.addView(searchBox, Ui.lp(-1, Ui.dp(44)));
            if (refocusSearch) {
                refocusSearch = false;
                search.post(() -> {
                    search.requestFocus();
                    search.setSelection(search.getText().length());
                    android.view.inputmethod.InputMethodManager imm =
                            (android.view.inputmethod.InputMethodManager)
                                    getSystemService(INPUT_METHOD_SERVICE);
                    if (imm != null) imm.showSoftInput(search,
                            android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                });
            }
            bar.addView(srow, Ui.lp(-1, Ui.dp(50)));

            // 分类胶囊：pad 16/9 r19，间距 7，选中金渐变
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.setClipToPadding(false);
            hs.setPadding(0, Ui.dp(4), 0, Ui.dp(8));
            LinearLayout chips = Ui.hbox(this);
            chips.setClipToPadding(false);
            chips.setPadding(Ui.dp(14), 0, Ui.dp(14), 0);
            List<String> chipNames = new ArrayList<>();
            chipNames.add("全部");
            chipNames.add("已学");
            chipNames.add("未学");
            chipNames.addAll(Data.CATS);
            for (String name : chipNames) {
                TextView chip = Ui.chipBtn(this, name, name.equals(catFilter));
                chip.setOnClickListener(v -> {
                    if (!name.equals(catFilter)) { catFilter = name; showTab("home"); }
                });
                chips.addView(chip, Ui.lpm(-2, Ui.dp(Ui.CHIP_H), 0, 0, 7, 0));
            }
            hs.addView(chips, Ui.lp(-2, -2));
            bar.addView(hs, Ui.lp(-1, -2));
            if (query.isEmpty() && !Store.searchHistory().isEmpty()) {
                HorizontalScrollView hh = new HorizontalScrollView(this);
                hh.setHorizontalScrollBarEnabled(false);
                hh.setClipToPadding(false);
                LinearLayout hrow = Ui.hbox(this);
                hrow.setClipToPadding(false);
                hrow.setPadding(Ui.dp(14), 0, Ui.dp(14), Ui.dp(8));
                hrow.addView(Ui.icon(this, "history", Theme.hint, 15),
                        Ui.lpm(Ui.dp(15), Ui.dp(15), 0, 0, 6, 0));
                for (String hq : Store.searchHistory()) {
                    TextView hc = Ui.tv(this, hq, 12f, Theme.sub);
                    hc.setGravity(Gravity.CENTER);
                    hc.setSingleLine(true);
                    hc.setMinHeight(Ui.dp(40));
                    hc.setPadding(Ui.dp(10), 0, Ui.dp(10), 0);
                    hc.setBackground(Ui.btnBg(Theme.chip, Ui.R_CHIP));
                    hc.setClickable(true);
                    hc.setOnClickListener(v -> {
                        if (homeSearch != null) {
                            homeSearch.setText(hq);
                            homeSearch.setSelection(hq.length());
                        }
                    });
                    hrow.addView(hc, Ui.lpm(-2, Ui.dp(40), 0, 0, 6, 0));
                }
                TextView clearH = Ui.tv(this, "清除", 12f, Theme.hint);
                clearH.setGravity(Gravity.CENTER);
                clearH.setMinHeight(Ui.dp(40));
                clearH.setPadding(Ui.dp(8), 0, Ui.dp(8), 0);
                clearH.setClickable(true);
                clearH.setOnClickListener(v -> { Store.clearSearchHistory(); showTab("home"); });
                hrow.addView(clearH, Ui.lp(-2, Ui.dp(40)));
                hh.addView(hrow, Ui.lp(-2, -2));
                bar.addView(hh, Ui.lp(-1, -2));
            }
        }
        View line = new View(this);
        line.setBackgroundColor(Theme.line);
        bar.addView(line, Ui.lp(-1, Math.max(1, Ui.dp(1))));
        topBarBox.addView(bar, Ui.lp(-1, -2));
    }

    private void captureScroll() {
        if ("home".equals(tab) && homeList != null && homeList.getAdapter() != null) {
            homeScrollPos = homeList.getFirstVisiblePosition();
            View c = homeList.getChildAt(0);
            homeScrollTop = c == null ? 0 : c.getTop() - homeList.getPaddingTop();
            homeScrollKey = homeListKey;
        } else if ("fav".equals(tab) && favList != null && favList.getAdapter() != null) {
            favScrollPos = favList.getFirstVisiblePosition();
            View c = favList.getChildAt(0);
            favScrollTop = c == null ? 0 : c.getTop() - favList.getPaddingTop();
        }
    }

    private void showTab(String key) {
        captureScroll();
        tab = key;
        buildNav();
        buildTopBar();
        content.removeAllViews();
        if (!Data.loaded && !"mine".equals(key)) {
            content.addView(loadingOrError(), new FrameLayout.LayoutParams(-1, -1));
            return;
        }
        View page;
        switch (key) {
            case "cats": page = catsPage(); break;
            case "projects": page = projectsPage(); break;
            case "fav": page = favPage(); break;
            case "mine": page = minePage(); break;
            default: page = homePage(); break;
        }
        content.addView(page, new FrameLayout.LayoutParams(-1, -1));
        Ui.fadeIn(page);
    }

    // FA skeletonCards / errorCard
    private View loadingOrError() {
        ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        sc.setClipToPadding(false);
        LinearLayout page = Ui.vbox(this);
        page.setPadding(Ui.dp(14), Ui.dp(14), Ui.dp(14), Ui.dp(44));
        if (Data.loading) {
            for (int i = 0; i < 5; i++) page.addView(skeletonCard(), Ui.lpm(-1, -2, 0, 0, 0, 10));
        } else {
            page.addView(errorCard("本地命令库加载失败，重启应用再试。", () -> {
                showTab(tab);
                Data.loadCommands((ok, msg) -> {
                    if (!isFinishing()) {
                        showTab(tab);
                                }
                });
            }), Ui.lpm(-1, -2, 0, 24, 0, 0));
        }
        sc.addView(page, Ui.lp(-1, -2));
        return sc;
    }

    private View skeletonCard() {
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
        return row;
    }

    private View errorCard(String msg, Runnable retryFn) {
        LinearLayout inner = Ui.vbox(this);
        inner.setGravity(Gravity.CENTER_HORIZONTAL);
        inner.setPadding(Ui.dp(22), Ui.dp(26), Ui.dp(22), Ui.dp(22));
        Ui.cardBg(inner, Ui.R_CARD);
        inner.addView(Ui.icon(this, "alert", Theme.hint, 34), Ui.lp(Ui.dp(40), Ui.dp(40)));
        TextView t = Ui.tvb(this, "加载失败", 16f, Theme.text);
        t.setGravity(Gravity.CENTER);
        inner.addView(t, Ui.lpm(-1, -2, 0, 12, 0, 0));
        TextView sub = Ui.tv(this, msg, 12.5f, Theme.sub);
        sub.setGravity(Gravity.CENTER);
        Ui.lineHeight(sub, 1.3f);
        inner.addView(sub, Ui.lpm(-1, -2, 0, 6, 0, 0));
        TextView retry = Ui.primaryBtn(this, "重新加载");
        retry.setOnClickListener(v -> retryFn.run());
        inner.addView(retry, Ui.lpm(Ui.dp(170), -2, 0, 16, 0, 0));
        return inner;
    }

    // FA emptyState：84 圆盘 + 15 标题 + 12.5 副，上距 110
    private View emptyState(String glyph, String title, String sub) {
        LinearLayout box = Ui.vbox(this);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout disc = new FrameLayout(this);
        disc.setBackground(Ui.round(Theme.primarySoft, 42));
        String gn = "☆".equals(glyph) ? "star" : "▤".equals(glyph) ? "book" : "sparkle";
        IconView discIc = Ui.icon(this, gn, Theme.primary, 36);
        FrameLayout.LayoutParams discP = new FrameLayout.LayoutParams(Ui.dp(36), Ui.dp(36));
        discP.gravity = Gravity.CENTER;
        disc.addView(discIc, discP);
        box.addView(disc, Ui.lp(Ui.dp(84), Ui.dp(84)));
        TextView t = Ui.tvb(this, title, 15f, Theme.text);
        t.setGravity(Gravity.CENTER);
        box.addView(t, Ui.lpm(-1, -2, 0, 10, 0, 0));
        if (sub != null && !sub.isEmpty()) {
            TextView s = Ui.tv(this, sub, 12.5f, Theme.sub);
            s.setGravity(Gravity.CENTER);
            Ui.lineHeight(s, 1.3f);
            box.addView(s, Ui.lpm(-1, -2, 0, 6, 0, 0));
        }
        box.setLayoutParams(Ui.lpm(-1, -2, 0, 110, 0, 0));
        return box;
    }

    // ---------------- 首页 ----------------
    private View homePage() {
        LinearLayout page = Ui.vbox(this);
        ListView list = new ListView(this);
        list.setDivider(new ColorDrawable(0));
        list.setDividerHeight(0);
        list.setVerticalScrollBarEnabled(false);
        list.setClipToPadding(false);
        list.setPadding(0, Ui.dp(14), 0, Ui.dp(44));
        boolean isDefault = query.isEmpty() && "全部".equals(catFilter);
        if (isDefault) list.addHeaderView(homeHeader(), null, false);
        homeFiltered = filterCommands();
        homeAdapter = new CmdAdapter(this, homeFiltered, new CmdAdapter.Listener() {
            @Override public void onOpen(Cmd c) { Store.addSearchHistory(query); openCmd(c.name); }
            @Override public void onFavChanged(Cmd c) {}
        });
        list.setAdapter(homeAdapter);
        homeList = list;
        homeListKey = query + "|" + catFilter;
        if (homeScrollPos > 0 && homeScrollKey.equals(homeListKey)) {
            final int pos = Math.min(homeScrollPos, list.getAdapter().getCount() - 1);
            final int top = homeScrollTop;
            list.post(() -> list.setSelectionFromTop(pos, top));
        }
        FrameLayout wrap = new FrameLayout(this);
        wrap.addView(list, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout emptyBox = Ui.vbox(this);
        emptyBox.setGravity(Gravity.CENTER_HORIZONTAL);
        emptyBox.addView(Ui.icon(this, "search", Theme.hint, 36),
                Ui.lp(Ui.dp(40), Ui.dp(40)));
        TextView et = Ui.tvb(this, "没有匹配的命令", 15f, Theme.text);
        et.setGravity(Gravity.CENTER);
        emptyBox.addView(et, Ui.lpm(-1, -2, 0, 10, 0, 0));
        TextView es = Ui.tv(this, "换个关键词，或清除搜索看全部", 12.5f, Theme.sub);
        es.setGravity(Gravity.CENTER);
        emptyBox.addView(es, Ui.lpm(-1, -2, 0, 6, 0, 0));
        TextView clearBtn = Ui.ghostBtn(this, "清除搜索");
        clearBtn.setOnClickListener(v -> {
            query = ""; catFilter = "全部"; showTab("home");
        });
        emptyBox.addView(clearBtn, Ui.lpm(Ui.dp(150), Ui.dp(Ui.BTN_H), 0, 16, 0, 0));
        FrameLayout.LayoutParams ep = new FrameLayout.LayoutParams(-1, -2);
        ep.gravity = Gravity.CENTER;
        ep.setMargins(Ui.dp(24), 0, Ui.dp(24), Ui.dp(60));
        emptyBox.setVisibility(homeFiltered.isEmpty() ? View.VISIBLE : View.GONE);
        homeEmpty = emptyBox;
        wrap.addView(emptyBox, ep);
        page.addView(wrap, Ui.lp(-1, 0, 1));
        return page;
    }

    // 首页头部：紧凑今日推荐 → 全部命令标题行 → 命令列表（命令优先；
    // 项目教程走底栏「教程」，分类/AI/收藏走底栏与顶栏，不再放功能卡）
    private View homeHeader() {
        LinearLayout wrap = Ui.vbox(this);
        wrap.setPadding(Ui.dp(14), 0, Ui.dp(14), 0);
        wrap.addView(heroCard(), Ui.lpm(-1, -2, 0, 0, 0, 12));
        LinearLayout head = Ui.hbox(this);
        head.addView(Ui.tvb(this, "全部命令", 14.5f, Theme.text), Ui.lp(0, -2, 1));
        head.addView(Ui.tv(this, Data.COMMANDS.size() + " 条", 12f, Theme.sub),
                Ui.lp(-2, -2));
        wrap.addView(head, Ui.lpm(-1, -2, 0, 0, 0, 8));
        return wrap;
    }

    private List<Cmd> filterCommands() {
        List<Cmd> out = new ArrayList<>();
        String q = Cmd.normalizeQuery(query);
        String[] qtoks = Cmd.queryTokens(q);
        for (Cmd c : Data.COMMANDS) {
            boolean okCat;
            if ("收藏".equals(catFilter)) okCat = Data.isFav(c.name);
            else if ("已学".equals(catFilter)) okCat = Data.isLearned(c.name);
            else if ("未学".equals(catFilter)) okCat = !Data.isLearned(c.name);
            else if ("全部".equals(catFilter)) okCat = true;
            else okCat = c.cat.equals(catFilter);
            if (!okCat) continue;
            if (!c.matchesTokens(qtoks)) continue;
            out.add(c);
        }
        if (!q.isEmpty()) {
            // 分数每条只算一次（旧版比较器里反复算，O(n log n) 次）
            java.util.Map<Cmd, Integer> score = new java.util.HashMap<>();
            for (Cmd c : out) score.put(c, c.searchScore(q));
            java.util.Collections.sort(out, (a, b) -> {
                int d = Integer.compare(score.get(a), score.get(b));
                return d != 0 ? d : Integer.compare(a.order, b.order);
            });
        }
        return out;
    }

    // 今日推荐（紧凑版）：r22，内 pad 16/12，名 22 与 meta 同行，描述一行，
    // 继续学习行收小（36 高），整卡约 145dp，命令列表尽快露出
    private View heroCard() {
        int seed = 1;
        try {
            seed = Integer.parseInt(new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date()));
        } catch (Exception ignored) {}
        Cmd daily = Data.COMMANDS.isEmpty() ? null
                : Data.COMMANDS.get(seed % Data.COMMANDS.size());
        Cmd next = null;
        for (Cmd c : Data.COMMANDS) if (!Data.isLearned(c.name)) { next = c; break; }

        LinearLayout card = Ui.vbox(this);
        card.setBackground(Ui.grad(Theme.heroGradA, Theme.heroGradB, Ui.R_HERO));
        card.setPadding(Ui.dp(15), Ui.dp(11), Ui.dp(15), Ui.dp(11));
        LinearLayout row1 = Ui.hbox(this);
        row1.addView(Ui.icon(this, "sparkle", Theme.heroFg, 15), Ui.lp(Ui.dp(15), Ui.dp(15)));
        row1.addView(Ui.tvb(this, "今日推荐", 12f, Theme.heroFg),
                Ui.lpm(-2, -2, 6, 0, 0, 0));
        String date = new SimpleDateFormat("MM月dd日", Locale.CHINA).format(new Date());
        TextView dateTv = Ui.mono(this, date, 12f, Theme.heroSub, false);
        dateTv.setSingleLine(true);
        row1.addView(dateTv, Ui.lpmw(0, -2, 1, 8, 0, 8, 0));
        TextView pct = Ui.mono(this, "已学 " + Data.LEARNED.size() + "/" + Data.COMMANDS.size(),
                10.5f, Theme.heroFg, false);
        pct.setGravity(Gravity.CENTER);
        pct.setPadding(Ui.dp(8), Ui.dp(3), Ui.dp(8), Ui.dp(3));
        pct.setBackground(Ui.round(Theme.primarySoft, 11));
        row1.addView(pct, Ui.lp(-2, -2));
        card.addView(row1, Ui.lp(-1, -2));
        if (daily != null) {
            LinearLayout nameRow = Ui.hbox(this);
            TextView dn = Ui.mono(this, daily.name, 20f, Theme.heroFg, true);
            dn.setSingleLine(true);
            Ui.ellipsize(dn, 1);
            nameRow.addView(dn, Ui.lp(0, -2, 1));
            TextView meta = Ui.mono(this, daily.cat + " · " + daily.level + " · "
                    + daily.syn.size() + " 个参数", 12f, Theme.heroFg, false);
            meta.setAlpha(0.8f);
            meta.setSingleLine(true);
            Ui.ellipsize(meta, 1);
            nameRow.addView(meta, Ui.lpm(-2, -2, 8, 0, 0, 0));
            card.addView(nameRow, Ui.lpm(-1, -2, 0, 6, 0, 0));
            TextView ds = Ui.tv(this, daily.desc, 12.5f, Theme.heroFg);
            ds.setAlpha(0.94f);
            Ui.lineHeight(ds, 1.25f);
            Ui.ellipsize(ds, 2);
            card.addView(ds, Ui.lpm(-1, -2, 0, 3, 0, 0));
            final Cmd d = daily;
            card.setOnClickListener(v -> openCmd(d.name));
        }
        LinearLayout bottom = Ui.hbox(this);
        if (next != null) {
            LinearLayout row2 = Ui.hbox(this);
            row2.setBackground(Ui.btnBg(Theme.card, 13));
            row2.setPadding(Ui.dp(12), 0, Ui.dp(8), 0);
            row2.setMinimumHeight(Ui.dp(44));
            TextView ct = Ui.mono(this, "继续学习 · " + next.name, 12.5f, Theme.heroFg, true);
            ct.setSingleLine(true);
            Ui.ellipsize(ct, 1);
            row2.addView(ct, Ui.lp(0, -2, 1));
            row2.addView(Ui.icon(this, "chevR", Theme.codeKey, 16), Ui.lp(Ui.dp(16), Ui.dp(16)));
            final Cmd n = next;
            row2.setOnClickListener(v -> openCmd(n.name));
            bottom.addView(row2, Ui.lp(0, -2, 1));
        } else {
            bottom.addView(Ui.tvb(this, "点开看看这条命令", 12f, Theme.codeKey),
                    Ui.lp(0, -2, 1));
        }
        card.addView(bottom, Ui.lpm(-1, -2, 0, 10, 0, 0));
        return card;
    }

    // ---------------- 分类（Yu云签清爽风：白卡细边框，柔色小瓷砖点缀） ----------------
    private View catsPage() {
        ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        sc.setClipToPadding(false);
        LinearLayout page = Ui.vbox(this);
        // 顶栏已有标题，页内不再重复大标题；顶部留 16 间距，搜索条完整露出
        page.setPadding(Ui.dp(14), Ui.dp(16), Ui.dp(14), Ui.dp(44));
        LinearLayout searchCap = Ui.hbox(this);
        searchCap.setBackground(Ui.roundStroke(Theme.surface, 23, Theme.line, 1));
        searchCap.setPadding(Ui.dp(16), 0, Ui.dp(16), 0);
        searchCap.setClickable(true);
        searchCap.addView(Ui.icon(this, "search", Theme.hint, Ui.ICON_SM),
                Ui.lp(Ui.dp(Ui.ICON_SM), Ui.dp(Ui.ICON_SM)));
        searchCap.addView(Ui.tv(this, "搜索命令、描述、场景…", 13f, Theme.hint),
                Ui.lpmw(0, -2, 1, 9, 0, 0, 0));
        searchCap.setOnClickListener(v -> { refocusSearch = true; showTab("home"); });
        page.addView(searchCap, Ui.lpm(-1, Ui.dp(46), 0, 0, 0, 8));

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setClipToPadding(false);
        hs.setPadding(0, Ui.dp(4), 0, Ui.dp(4));
        LinearLayout tabs = Ui.hbox(this);
        tabs.setClipToPadding(false);
        tabs.setPadding(Ui.dp(14), 0, Ui.dp(14), 0);
        List<String> tabNames = new ArrayList<>();
        tabNames.add("全部");
        tabNames.addAll(Data.CATS);
        for (String name : tabNames) {
            boolean sel = name.equals(catTab);
            LinearLayout cell = Ui.vbox(this);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setClickable(true);
            cell.setMinimumHeight(Ui.dp(44));
            cell.setMinimumWidth(Ui.dp(44));
            cell.setPadding(Ui.dp(13), Ui.dp(7), Ui.dp(13), Ui.dp(5));
            TextView tt = sel ? Ui.tvb(this, name, 13.5f, Theme.text)
                    : Ui.tv(this, name, 13.5f, Theme.sub);
            tt.setSingleLine(true);
            cell.addView(tt, Ui.lp(-2, -2));
            View ul = new View(this);
            ul.setBackground(Ui.round(sel ? Theme.gold : 0, 2));
            cell.addView(ul, Ui.lpm(Ui.dp(22), Ui.dp(3), 0, 6, 0, 0));
            cell.setOnClickListener(v -> { catTab = name; showTab("cats"); });
            tabs.addView(cell, Ui.lp(-2, -2));
        }
        hs.addView(tabs, Ui.lp(-2, -2));
        // hs 与 page 同宽时左 pad 已含 14，抵消 page 左边距让胶囊贴边滚动
        LinearLayout.LayoutParams hslp = Ui.lpm(-1, -2, -14, 0, -14, 12);
        page.addView(hs, hslp);

        List<String> showCats = new ArrayList<>();
        for (String c : Data.CATS) {
            if ("全部".equals(catTab) || catTab.equals(c)) showCats.add(c);
        }
        LinearLayout row = null;
        for (int i = 0; i < showCats.size(); i++) {
            if (i % 2 == 0) {
                row = Ui.hbox(this);
                row.setGravity(Gravity.TOP);
                page.addView(row, Ui.lpm(-1, -2, 0, 0, 0, 10));
            }
            String cat = showCats.get(i);
            int total = Data.CAT_COUNT.get(cat);
            int learned = 0;
            for (Cmd c : Data.COMMANDS) {
                if (c.cat.equals(cat) && Data.isLearned(c.name)) learned++;
            }
            int pct = total > 0 ? learned * 100 / total : 0;
            LinearLayout card = Ui.vbox(this);
            Ui.cardBg(card, Ui.R_CARD);
            card.setPadding(Ui.dp(12), Ui.dp(12), Ui.dp(12), Ui.dp(12));
            LinearLayout topRow = Ui.hbox(this);
            topRow.addView(Ui.catTile(this, cat, 38, 17f, learned == total && total > 0),
                    Ui.lp(Ui.dp(45), Ui.dp(45)));
            TextView pctTv = Ui.mono(this, pct + "%", 15f, Ui.catFg(cat), true);
            pctTv.setGravity(Gravity.RIGHT);
            topRow.addView(pctTv, Ui.lp(0, -2, 1));
            card.addView(topRow, Ui.lp(-1, -2));
            TextView nm = Ui.tvb(this, cat, 16f, Theme.text);
            nm.setSingleLine(true);
            Ui.ellipsize(nm, 1);
            card.addView(nm, Ui.lpm(-1, -2, 0, 10, 0, 0));
            card.addView(Ui.tv(this, "已学 " + learned + " / " + total + " 条",
                    12f, Theme.sub), Ui.lpm(-1, -2, 0, 4, 0, 0));
            card.addView(Ui.progress(this, pct, 4, Ui.catFg(cat), Theme.chip),
                    Ui.lpm(-1, Ui.dp(4), 0, 10, 0, 0));
            card.setOnClickListener(v -> {
                Intent intent = new Intent(this, CategoryActivity.class);
                intent.putExtra("cat", cat);
                startActivity(intent);
            });
            LinearLayout.LayoutParams clp = Ui.lp(0, -2, 1);
            if (i % 2 == 0) clp.rightMargin = Ui.dp(5); else clp.leftMargin = Ui.dp(5);
            row.addView(card, clp);
        }
        if (showCats.size() % 2 == 1 && row != null) {
            LinearLayout rowSpacer = Ui.vbox(this);
            rowSpacer.setVisibility(View.INVISIBLE);
            row.addView(rowSpacer, Ui.lpmw(0, 1, 1, 5, 0, 0, 0));
        }
        page.addView(Ui.darkBanner(this, "更多命令，持续更新中",
                Data.COMMANDS.size() + " 条命令本地内置 · 断网可用", "✦"), Ui.lpm(-1, -2, 0, 4, 0, 0));
        sc.addView(page, Ui.lp(-1, -2));
        return sc;
    }

    // ---------------- 教程（FA projects renderList） ----------------
    private View projectsPage() {
        ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        sc.setClipToPadding(false);
        LinearLayout page = Ui.vbox(this);
        page.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(48));
        LinearLayout hero = Ui.vbox(this);
        hero.setBackground(Ui.grad(Theme.heroGradA, Theme.heroGradB, Ui.R_HERO));
        hero.setPadding(Ui.dp(15), Ui.dp(13), Ui.dp(15), Ui.dp(13));
        LinearLayout r1 = Ui.hbox(this);
        r1.addView(Ui.icon(this, "book", Theme.codeKey, 20), Ui.lp(Ui.dp(20), Ui.dp(20)));
        r1.addView(Ui.tvb(this, "跟着项目一步步练", 17f, Theme.heroFg),
                Ui.lpmw(0, -2, 1, 9, 0, 0, 0));
        hero.addView(r1, Ui.lp(-1, -2));
        JSONArray arr0 = LocalData.projectList(this);
        TextView hs = Ui.tv(this, arr0.length() + " 个项目本地内置，断网可用。点开一个项目，按步骤在终端里动手做一遍。",
                12f, Theme.heroSub);
        Ui.lineHeight(hs, 1.3f);
        hero.addView(hs, Ui.lpm(-1, -2, 0, 8, 0, 0));
        page.addView(hero, Ui.lpm(-1, -2, 0, 0, 0, 12));
        LinearLayout listBox = Ui.vbox(this);
        page.addView(listBox, Ui.lp(-1, -2));
        JSONArray arr = arr0;
        if (arr.length() == 0) {
            listBox.addView(emptyState("▤", "暂无项目教程", "本地教程数据为空。"));
        } else {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject p = arr.optJSONObject(i);
                if (p == null) continue;
                LinearLayout card = Ui.hbox(this);
                card.setPadding(Ui.dp(12), Ui.dp(12), Ui.dp(12), Ui.dp(12));
                Ui.cardBg(card, Ui.R_CARD);
                TextView tile = Ui.mono(this, String.valueOf(p.optInt("num", i + 1)),
                        19f, Theme.primary, true);
                tile.setGravity(Gravity.CENTER);
                tile.setBackground(Ui.round(Theme.primarySoft, 15));
                card.addView(tile, Ui.lpm(Ui.dp(46), Ui.dp(46), 0, 0, 12, 0));
                LinearLayout mid = Ui.vbox(this);
                LinearLayout nameRow = Ui.hbox(this);
                TextView pTitle = Ui.tvb(this, p.optString("title", ""), 16f, Theme.text);
                pTitle.setSingleLine(true);
                Ui.ellipsize(pTitle, 1);
                nameRow.addView(pTitle, Ui.lp(0, -2, 1));
                int steps = p.optInt("step_count", 0);
                if (steps > 0) {
                    String slugKey = p.optString("slug", "");
                    if (slugKey.isEmpty()) slugKey = "id" + p.optInt("id", 0);
                    int doneN = 0;
                    for (int si = 0; si < steps; si++) {
                        if (Store.sp().getBoolean(
                                "proj_done_" + slugKey + "_" + si, false)) doneN++;
                    }
                    String pillText = doneN > 0
                            ? doneN + "/" + steps + " 步" : steps + " 步";
                    nameRow.addView(Ui.pill(this, pillText,
                            doneN == steps ? Theme.ok : Theme.tipFg,
                            doneN == steps ? Theme.okSoft : Theme.tipBg),
                            Ui.lpm(-2, -2, 8, 0, 0, 0));
                }
                mid.addView(nameRow, Ui.lp(-1, -2));
                String intro = p.optString("intro", "");
                if (!intro.isEmpty()) {
                    TextView d = Ui.tv(this, intro, 13f, Theme.sub);
                    Ui.lineHeight(d, 1.3f);
                    Ui.ellipsize(d, 2);
                    mid.addView(d, Ui.lpm(-1, -2, 0, 6, 0, 0));
                }
                card.addView(mid, Ui.lp(0, -2, 1));
                card.addView(Ui.icon(this, "chevR", Theme.hint, Ui.ICON_SM),
                        Ui.lpm(Ui.dp(Ui.ICON_SM), Ui.dp(Ui.ICON_SM), 6, 0, 0, 0));
                final int id = p.optInt("id", 0);
                final String slug = p.optString("slug", "");
                card.setOnClickListener(v -> {
                    Intent intent = new Intent(this, ProjectDetailActivity.class);
                    intent.putExtra("id", id);
                    intent.putExtra("slug", slug);
                    startActivity(intent);
                });
                listBox.addView(card, Ui.lpm(-1, -2, 0, 0, 0, 11));
            }
        }
        sc.addView(page, Ui.lp(-1, -2));
        return sc;
    }

    // ---------------- 收藏（FA renderFav + 最近浏览） ----------------
    private View favPage() {
        LinearLayout page = Ui.vbox(this);
        List<Cmd> favs = new ArrayList<>();
        for (Cmd c : Data.COMMANDS) if (Data.isFav(c.name)) favs.add(c);
        if (favs.isEmpty() && Data.RECENT.isEmpty()) {
            ScrollView sc = new ScrollView(this);
            sc.setVerticalScrollBarEnabled(false);
            LinearLayout box = Ui.vbox(this);
            box.setPadding(Ui.dp(14), Ui.dp(14), Ui.dp(14), Ui.dp(44));
            box.addView(emptyState("☆", "还没有收藏任何命令",
                    "点命令卡片右侧的星标即可收藏"));
            TextView browse = Ui.primaryBtn(this, "去浏览命令");
            browse.setOnClickListener(v -> showTab("home"));
            box.addView(browse, Ui.lpm(Ui.dp(180), Ui.dp(Ui.BTN_H), 0, 18, 0, 0));
            ((LinearLayout.LayoutParams) browse.getLayoutParams()).gravity =
                    Gravity.CENTER_HORIZONTAL;
            sc.addView(box, Ui.lp(-1, -2));
            return sc;
        }
        if (!Data.RECENT.isEmpty()) {
            LinearLayout head = Ui.vbox(this);
            head.setPadding(Ui.dp(14), Ui.dp(14), Ui.dp(14), Ui.dp(0));
            head.addView(Ui.sectionTitle(this, "最近浏览", 0));
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.setClipToPadding(false);
            LinearLayout chips = Ui.hbox(this);
            chips.setClipToPadding(false);
            chips.setPadding(0, 0, Ui.dp(14), Ui.dp(4));
            for (String name : Data.RECENT) {
                if (!Data.BY_NAME.containsKey(name)) continue;
                TextView chip = Ui.mono(this, name, 12f, Theme.primary, false);
                chip.setGravity(Gravity.CENTER);
                chip.setSingleLine(true);
                chip.setMinHeight(Ui.dp(Ui.CHIP_H));
                chip.setPadding(Ui.dp(13), 0, Ui.dp(13), 0);
                chip.setBackground(Ui.btnBg(Theme.primarySoft, Ui.R_CHIP));
                chip.setClickable(true);
                chip.setOnClickListener(v -> openCmd(name));
                chips.addView(chip, Ui.lpm(-2, Ui.dp(Ui.CHIP_H), 0, 0, 7, 0));
            }
            hs.addView(chips, Ui.lp(-2, -2));
            head.addView(hs, Ui.lp(-1, -2));
            page.addView(head, Ui.lp(-1, -2));
        }
        LinearLayout listHead = Ui.hbox(this);
        listHead.setPadding(Ui.dp(14), Ui.dp(14), Ui.dp(14), Ui.dp(10));
        listHead.addView(Ui.tvb(this, "我的收藏", 14.5f, Theme.text), Ui.lp(0, -2, 1));
        listHead.addView(Ui.tv(this, favs.size() + " 条", 12f, Theme.sub), Ui.lp(-2, -2));
        page.addView(listHead, Ui.lp(-1, -2));
        if (favs.isEmpty()) {
            LinearLayout emptyBox = Ui.vbox(this);
            emptyBox.setGravity(Gravity.CENTER_HORIZONTAL);
            emptyBox.addView(emptyState("☆", "还没有收藏任何命令",
                    "点命令卡片右侧的星标即可收藏"));
            TextView browse2 = Ui.primaryBtn(this, "去浏览命令");
            browse2.setOnClickListener(v -> showTab("home"));
            emptyBox.addView(browse2, Ui.lpm(Ui.dp(180), Ui.dp(Ui.BTN_H), 0, 18, 0, 0));
            page.addView(emptyBox, Ui.lp(-1, -2));
        } else {
            ListView list = new ListView(this);
            list.setDivider(new ColorDrawable(0));
            list.setDividerHeight(0);
            list.setVerticalScrollBarEnabled(false);
            list.setClipToPadding(false);
            list.setPadding(0, 0, 0, Ui.dp(44));
            list.setAdapter(new CmdAdapter(this, favs, new CmdAdapter.Listener() {
                @Override public void onOpen(Cmd c) { openCmd(c.name); }
                @Override public void onFavChanged(Cmd c) { showTab("fav"); }
            }));
            favList = list;
            if (favScrollPos > 0) {
                final int pos = Math.min(favScrollPos, list.getAdapter().getCount() - 1);
                final int top = favScrollTop;
                list.post(() -> list.setSelectionFromTop(pos, top));
            }
            page.addView(list, Ui.lp(-1, 0, 1));
        }
        return page;
    }

    // ---------------- 我的（FA renderMore 分组） ----------------
    private View minePage() {
        ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        sc.setClipToPadding(false);
        LinearLayout page = Ui.vbox(this);
        page.setPadding(Ui.dp(14), Ui.dp(14), Ui.dp(14), Ui.dp(44));

        page.addView(Ui.sectionTitle(this, "AI", 0, 15, 14f));
        LinearLayout gA = groupCard();
        gA.addView(settingRow("✦", "AI 助手",
                "问命令、讲脚本、出练习题",
                null, () -> open(AiActivity.class), false),
                Ui.lp(-1, -2));
        gA.addView(rowLine());
        gA.addView(settingRow("▦", "AI 配置",
                "供应商、Key 与模型",
                AiConfig.summary(this), () -> open(AiSettingsActivity.class), false),
                Ui.lp(-1, -2));
        page.addView(gA, Ui.lpm(-1, -2, 0, 0, 0, 16));

        page.addView(Ui.sectionTitle(this, "外观", 0, 15, 14f));
        LinearLayout g1 = groupCard();
        g1.addView(settingRow("☾", "主题模式", "浅色 / 深色 / 跟随系统",
                Theme.modeLabel(), this::themeSheet, false), Ui.lp(-1, -2));
        page.addView(g1, Ui.lpm(-1, -2, 0, 0, 0, 16));

        if (Dev.DEV) {
            page.addView(Ui.sectionTitle(this, Dev.mineSection(), 0, 15, 14f));
            LinearLayout gDev = groupCard();
            gDev.addView(settingRow("⚙", Dev.mineTitle(),
                    Dev.mineSub(),
                    null, () -> Dev.openTools(this), false), Ui.lp(-1, -2));
            page.addView(gDev, Ui.lpm(-1, -2, 0, 0, 0, 16));
        }

        page.addView(Ui.sectionTitle(this, "关于", 0, 15, 14f));
        LinearLayout g4 = groupCard();
        g4.addView(settingRow("ⓘ", "关于本应用", "Linux 命令学习手册",
                "v" + Const.VERSION_NAME, () -> open(AboutActivity.class), false),
                Ui.lp(-1, -2));
        page.addView(g4, Ui.lp(-1, -2));

        page.addView(Ui.noteBox(this,
                "学习建议：先按分类过一遍基础命令，每学完一条就点“标记已掌握”，"
                        + "看着分类页百分比上涨会很有成就感。", false),
                Ui.lpm(-1, -2, 0, 16, 0, 0));
        sc.addView(page, Ui.lp(-1, -2));
        return sc;
    }

    private LinearLayout groupCard() {
        // 设置组扁平化：无卡面，行间细线（丑卡片去除，认可页卡片不动）
        LinearLayout card = Ui.vbox(this);
        return card;
    }
    private View rowLine() {
        View v = new View(this);
        v.setBackgroundColor(Theme.line);
        v.setLayoutParams(Ui.lpm(-1, Math.max(1, Ui.dp(1)), 64, 0, 0, 0));
        return v;
    }
    // FA settingRow：pad 14/13/12/13，瓷砖 38 r12，标题 13.5，副 10.5 上距 2，右值 12
    private LinearLayout settingRow(String icon, String title, String sub,
                                    String value, Runnable action, boolean danger) {
        LinearLayout row = Ui.hbox(this);
        row.setPadding(Ui.dp(2), Ui.dp(11), Ui.dp(2), Ui.dp(11));
        row.setBackground(Ui.flatBg());
        row.setClickable(true);
        Ui.pressable(row);
        String gn = icon == null ? "user"
                : "✦".equals(icon) ? "sparkle"
                : ">_".equals(icon) ? "terminal"
                : "▤".equals(icon) ? "book"
                : "☾".equals(icon) ? "moon"
                : "⚙".equals(icon) ? "wrench"
                : "▦".equals(icon) ? "server"
                : "ⓘ".equals(icon) ? "info" : "user";
        FrameLayout tile = Ui.iconTile(this, gn,
                danger ? Theme.warnFg : Theme.primary,
                danger ? Theme.warnBg : Theme.primarySoft);
        row.addView(tile, Ui.lpm(Ui.dp(38), Ui.dp(38), 0, 0, 11, 0));
        LinearLayout mid = Ui.vbox(this);
        TextView t = Ui.tv(this, title, 13.5f, danger ? Theme.warnFg : Theme.text);
        t.setSingleLine(true);
        Ui.ellipsize(t, 1);
        mid.addView(t, Ui.lp(-1, -2));
        if (sub != null && !sub.isEmpty()) {
            TextView s = Ui.tv(this, sub, 12f, Theme.sub);
            Ui.ellipsize(s, 2);
            mid.addView(s, Ui.lpm(-1, -2, 0, 2, 0, 0));
        }
        row.addView(mid, Ui.lp(0, -2, 1));
        if (value != null) {
            TextView val = Ui.mono(this, value, 12f, Theme.sub, false);
            val.setSingleLine(true);
            Ui.ellipsize(val, 1);
            row.addView(val, Ui.lpm(-2, -2, 8, 0, 0, 0));
        }
        if (action != null) {
            row.addView(Ui.icon(this, "chevR", Theme.hint, 16),
                    Ui.lpm(Ui.dp(16), Ui.dp(16), 4, 0, 0, 0));
        }
        if (action != null) row.setOnClickListener(v -> action.run());
        return row;
    }

    private void themeSheet() {
        LinearLayout body = Ui.vbox(this);
        TextView title = Ui.tvb(this, "主题模式", 16f, Theme.text);
        body.addView(title, Ui.lpm(-1, -2, 0, 0, 0, 8));
        String[][] modes = {{"light", "浅色"}, {"dark", "深色"}, {"auto", "跟随系统"}};
        final android.app.Dialog[] holder = new android.app.Dialog[1];
        for (String[] m : modes) {
            boolean sel = m[0].equals(Store.themeMode());
            TextView row = Ui.tv(this, (sel ? "✓ " : "    ") + m[1], 14.5f,
                    sel ? Theme.primary : Theme.text);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinHeight(Ui.dp(48));
            row.setPadding(Ui.dp(12), 0, Ui.dp(12), 0);
            row.setBackground(Ui.flatBg());
            row.setClickable(true);
            Ui.pressable(row);
            row.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                if (!m[0].equals(Store.themeMode())) {
                    Store.setThemeMode(m[0]);
                    Theme.apply(this);
                    recreate();
                }
            });
            body.addView(row, Ui.lp(-1, Ui.dp(48)));
        }
        holder[0] = Ui.bottomSheet(this, body);
        holder[0].show();
    }

    private void cycleTheme() {
        Store.setThemeMode(Theme.nextMode());
        Theme.apply(this);
        Ui.toast(this, "主题：" + Theme.modeLabel());
        recreate();
    }

}
