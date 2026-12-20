package com.yuez.linuxzs;

import android.app.Dialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// AI 设置（完整照 YuPy 结构/尺寸/文案层级，只换 Linux 业务词）：
// 首页入口卡（供应商/助手）-> 供应商列表 -> 供应商详情
// （配置/模型/高级设置三 tab）-> 默认模型选择；助手列表/编辑；
// 常规（颜色模式/压缩上下文/温度）。全部本地配置，Key 加密存本机。
public class AiSettingsActivity extends BaseActivity {
    private LinearLayout list;
    private ScrollView scroll;
    private TextView titleView, subtitleView, topAction;
    private FrameLayout topAdd;
    private String page = "home";
    private String pageId = "";
    private int providerTab = 0;
    // 供应商详情表单
    private EditText fName, fBase, fKey;
    private TextView baseWarn;
    private boolean formEnabled;
    private String savedKey = "";
    // 助手编辑表单
    private EditText aName, aPrompt;
    // 脏检查基线 + 页内重建草稿暂存（星标/开关/删模型重建不冲表单）
    private String origName = "", origBase = "", origAName = "", origAPrompt = "";
    private boolean origEnabled;
    private boolean hasDraft;
    private String draftId = "", draftName = "", draftBase = "", draftKey = "";
    private boolean draftEnabled;
    // 模型列表分页/搜索状态（页内重建保留，换供应商重置）
    private String modelQuery = "", modelQueryFor = "";
    private int modelShown = 60;
    private String pickerQuery = "";
    private int pickerShown = 60;

    private boolean modelMatches(AiConfig.Provider p, String m, String q) {
        if (q.isEmpty()) return true;
        String query = q.toLowerCase(java.util.Locale.US);
        if (m.toLowerCase(java.util.Locale.US).contains(query)) return true;
        AiConfig.ModelConfig cfg = p.modelConfigs.get(m);
        return cfg != null && cfg.displayName != null
                && cfg.displayName.toLowerCase(java.util.Locale.US)
                        .contains(query);
    }

    private boolean providerDirty() {
        if (fName == null || fBase == null) return false;
        String key = fKey == null ? "" : fKey.getText().toString().trim();
        return !fName.getText().toString().trim().equals(origName)
                || !AiConfig.normalizeBase(fBase.getText().toString())
                        .equals(origBase)
                || formEnabled != origEnabled
                || (!key.isEmpty() && !key.equals(savedKey));
    }
    private boolean assistantDirty() {
        if (aName == null || aPrompt == null) return false;
        return !aName.getText().toString().trim().equals(origAName)
                || !aPrompt.getText().toString().trim().equals(origAPrompt);
    }
    private void refreshBaseWarning() {
        if (baseWarn == null || fBase == null) return;
        String warning = AiCfg.baseWarning(
                fBase.getText().toString(), "x");
        baseWarn.setText(warning);
        baseWarn.setVisibility(warning.isEmpty() ? View.GONE : View.VISIBLE);
    }
    private void refreshSaveState() {
        refreshBaseWarning();
        if ("provider".equals(page)) {
            boolean d = providerDirty();
            topAction.setAlpha(d ? 1f : 0.45f);
            topAction.setEnabled(d);
        }
    }
    private void watchDirty(EditText e, Runnable r) {
        if (e == null) return;
        e.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c, int a,
                                                    int b, int d) {}
            @Override public void onTextChanged(CharSequence c, int a,
                                                int b, int d) {}
            @Override public void afterTextChanged(android.text.Editable ed) {
                r.run();
            }
        });
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildShell();
        show("home", "");
    }

    @Override public void onBackPressed() {
        switch (page) {
            case "provider":
                if (providerDirty()) {
                    Ui.confirmDialog(this, "放弃未保存修改？",
                            "供应商配置有未保存的修改，返回将丢失。",
                            "取消", "放弃", true, () -> {
                                hasDraft = false;
                                show("providers", "");
                            });
                    return;
                }
                show("providers", ""); return;
            case "picker": show("providers", ""); return;
            case "assistant":
                if (assistantDirty()) {
                    Ui.confirmDialog(this, "放弃未保存修改？",
                            "助手有未保存的修改，返回将丢失。",
                            "取消", "放弃", true,
                            () -> show("assistants", ""));
                    return;
                }
                show("assistants", ""); return;
            case "providers": case "assistants":
                show("home", ""); return;
            default: super.onBackPressed();
        }
    }

    private void buildShell() {
        LinearLayout root = Ui.vbox(this);
        root.setBackgroundColor(Theme.bg);
        LinearLayout bar = Ui.hbox(this);
        bar.setBackgroundColor(Theme.surface);
        bar.setPadding(Ui.dp(4), Ui.dp(4), Ui.dp(8), Ui.dp(4));
        FrameLayout back = Ui.iconCircle(this, "chevL", Theme.text, 0, 44, Ui.ICON);
        back.setContentDescription("返回");
        back.setOnClickListener(v -> onBackPressed());
        bar.addView(back, Ui.lp(Ui.dp(44), Ui.dp(44)));
        LinearLayout titles = Ui.vbox(this);
        titles.setMinimumHeight(Ui.dp(44));
        titles.setGravity(Gravity.CENTER_VERTICAL);
        titleView = Ui.tvb(this, "AI 设置", 19f, Theme.text);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(titleView, Ui.lp(-1, -2));
        subtitleView = Ui.tv(this, Dev.settingsSubtitle(), 12f, Theme.sub);
        subtitleView.setSingleLine(true);
        subtitleView.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(subtitleView, Ui.lpm(-1, -2, 0, 4, 0, 0));
        bar.addView(titles, Ui.lpmw(0, -2, 1, 4, 0, 0, 0));
        topAction = Ui.tvb(this, "", 14f, Theme.tipFg);
        topAction.setGravity(Gravity.CENTER);
        topAction.setSingleLine(true);
        topAction.setMinHeight(Ui.dp(44));
        topAction.setPadding(Ui.dp(12), 0, Ui.dp(12), 0);
        topAction.setVisibility(View.GONE);
        bar.addView(topAction, Ui.lp(-2, Ui.dp(44)));
        topAdd = Ui.iconCircle(this, "plus", Theme.text, 0, 44, Ui.ICON);
        topAdd.setVisibility(View.GONE);
        bar.addView(topAdd, Ui.lp(Ui.dp(44), Ui.dp(44)));
        root.addView(bar, Ui.lp(-1, -2));
        View line = new View(this);
        line.setBackgroundColor(Theme.line);
        root.addView(line, Ui.lp(-1, Math.max(1, Ui.dp(1))));
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        list = Ui.vbox(this);
        list.setPadding(Ui.dp(16), Ui.dp(12), Ui.dp(16), Ui.dp(48));
        scroll.addView(list, Ui.lp(-1, -2));
        root.addView(scroll, Ui.lp(-1, 0, 1));
        setContentView(root);
    }

    private void show(String newPage, String id) {
        // 同供应商页内重建：暂存未保存表单，建完回填
        if ("provider".equals(page) && "provider".equals(newPage)
                && (id == null ? "" : id).equals(pageId) && fName != null) {
            hasDraft = true;
            draftId = pageId;
            draftName = fName.getText().toString();
            draftBase = fBase.getText().toString();
            draftKey = fKey == null ? "" : fKey.getText().toString();
            draftEnabled = formEnabled;
        } else if (!"provider".equals(newPage)) {
            hasDraft = false;
        }
        page = newPage;
        pageId = id == null ? "" : id;
        list.removeAllViews();
        topAction.setVisibility(View.GONE);
        topAction.setOnClickListener(null);
        topAdd.setVisibility(View.GONE);
        topAdd.setOnClickListener(null);
        switch (page) {
            case "providers":
                titleView.setText("供应商");
                subtitleView.setText("OpenAI 兼容接口，配置只存本机");
                buildProviders();
                break;
            case "picker":
                titleView.setText("默认模型");
                subtitleView.setText("AI 助手默认使用");
                buildPicker();
                break;
            case "provider":
                buildProviderDetail();
                break;
            case "assistants":
                titleView.setText("助手");
                subtitleView.setText("点选设为当前助手");
                buildAssistants();
                break;
            case "assistant":
                buildAssistantEdit();
                break;
            case "permissions":
                if (!Dev.DEV) { show("home", ""); return; }
                titleView.setText(Dev.permTitle());
                subtitleView.setText(Dev.permSub());
                buildPermissions();
                break;
            default:
                page = "home";
                titleView.setText("AI 设置");
                subtitleView.setText(Dev.settingsSubtitle());
                buildHome();
                break;
        }
        scroll.scrollTo(0, 0);
    }

    private void setTopAdd(String desc, Runnable action) {
        topAdd.setContentDescription(desc);
        topAdd.setVisibility(View.VISIBLE);
        topAdd.setOnClickListener(v -> action.run());
    }
    private void setTopAction(String label, Runnable action) {
        topAction.setText(label);
        topAction.setContentDescription(label);
        topAction.setVisibility(View.VISIBLE);
        topAction.setOnClickListener(v -> action.run());
    }

    // ---------- 公共件（照 YuPy v1.9 扁平列表：无卡面，细线分隔） ----------
    private FrameLayout tile(String icon) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(null);
        IconView ic = Ui.icon(this, icon, Theme.primary, Ui.ICON);
        FrameLayout.LayoutParams p =
                new FrameLayout.LayoutParams(Ui.dp(Ui.ICON), Ui.dp(Ui.ICON));
        p.gravity = Gravity.CENTER;
        f.addView(ic, p);
        return f;
    }
    private LinearLayout entryCard(String icon, String title, String sub,
                                   Runnable action) {
        LinearLayout card = Ui.hbox(this);
        card.setBackground(Ui.flatBg());
        card.setPadding(Ui.dp(4), Ui.dp(12), Ui.dp(4), Ui.dp(12));
        card.setMinimumHeight(Ui.dp(64));
        card.addView(tile(icon), Ui.lp(Ui.dp(42), Ui.dp(42)));
        LinearLayout texts = Ui.vbox(this);
        TextView t = Ui.tvb(this, title, 16f, Theme.text);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(t, Ui.lp(-1, -2));
        TextView s = Ui.tv(this, sub, 13f, Theme.sub);
        s.setMaxLines(2);
        s.setSingleLine(false);
        s.setEllipsize(TextUtils.TruncateAt.END);
        Ui.lineHeight(s, 1.35f);
        texts.addView(s, Ui.lpm(-1, -2, 0, 4, 0, 0));
        card.addView(texts, Ui.lpmw(0, -2, 1, 12, 0, 0, 0));
        card.addView(Ui.icon(this, "chevR", Theme.hint, 18),
                Ui.lp(Ui.dp(18), Ui.dp(18)));
        card.setClickable(true);
        card.setOnClickListener(v -> action.run());
        card.setLayoutParams(Ui.lp(-1, -2));
        return card;
    }
    private TextView sectionHeader(String title) {
        TextView t = Ui.tvb(this, title, 13f, Theme.sub);
        t.setLayoutParams(Ui.lpm(-1, -2, 4, 16, 0, 8));
        return t;
    }
    // 扁平分组：无卡面背景，行与行靠细线分隔（旧堆卡改扁平列表）
    private LinearLayout groupCard() {
        LinearLayout card = Ui.vbox(this);
        card.setBackground(null);
        card.setPadding(Ui.dp(4), Ui.dp(2), Ui.dp(4), Ui.dp(2));
        return card;
    }
    private interface IntSetter { void set(int v); }
    private View optionRow(String title, String sub, String[] labels,
                           int selected, IntSetter setter) {
        LinearLayout col = Ui.vbox(this);
        col.setBackground(Ui.flatBg());
        col.setPadding(0, Ui.dp(12), 0, Ui.dp(12));
        col.addView(Ui.tvb(this, title, 15f, Theme.text), Ui.lp(-1, -2));
        if (sub != null && !sub.isEmpty()) {
            TextView s = Ui.tv(this, sub, 12.5f, Theme.sub);
            Ui.lineHeight(s, 1.35f);
            col.addView(s, Ui.lpm(-1, -2, 0, 3, 0, 0));
        }
        LinearLayout seg = Ui.hbox(this);
        seg.setBackground(Ui.round(Theme.chip, 10));
        seg.setPadding(Ui.dp(4), Ui.dp(4), Ui.dp(4), Ui.dp(4));
        TextView[] views = new TextView[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView segBtn = Ui.tvb(this, labels[i], 13f,
                    i == selected ? Theme.text : Theme.sub);
            segBtn.setGravity(Gravity.CENTER);
            segBtn.setSingleLine(true);
            segBtn.setMinHeight(Ui.dp(40));
            segBtn.setBackground(i == selected
                    ? Ui.btnBg(Theme.surface, 8) : null);
            segBtn.setClickable(true);
            segBtn.setOnClickListener(v -> setter.set(idx));
            views[i] = segBtn;
            seg.addView(segBtn, Ui.lp(0, Ui.dp(40), 1));
        }
        col.addView(seg, Ui.lpm(-1, -2, 0, 10, 0, 0));
        return col;
    }
    private View switchRow(String title, String sub, boolean on,
                           java.util.function.Consumer<Boolean> setter) {
        LinearLayout row = Ui.hbox(this);
        row.setBackground(Ui.flatBg());
        row.setPadding(0, Ui.dp(12), 0, Ui.dp(12));
        row.setMinimumHeight(Ui.dp(56));
        LinearLayout texts = Ui.vbox(this);
        texts.addView(Ui.tvb(this, title, 15f, Theme.text), Ui.lp(-1, -2));
        if (sub != null && !sub.isEmpty()) {
            TextView s = Ui.tv(this, sub, 12.5f, Theme.sub);
            Ui.lineHeight(s, 1.35f);
            texts.addView(s, Ui.lpm(-1, -2, 0, 3, 0, 0));
        }
        row.addView(texts, Ui.lpmw(0, -2, 1, 0, 0, 12, 0));
        TextView sw = Ui.tvb(this, on ? "已启用" : "未启用", 12.5f,
                on ? Theme.tipFg : Theme.sub);
        sw.setGravity(Gravity.CENTER);
        sw.setSingleLine(true);
        sw.setMinHeight(Ui.dp(40));
        sw.setPadding(Ui.dp(14), 0, Ui.dp(14), 0);
        sw.setBackground(on ? Ui.btnBg(Theme.primarySoft, 8)
                : Ui.btnBg(Theme.chip, 8));
        sw.setClickable(true);
        sw.setOnClickListener(v -> setter.accept(!on));
        row.setClickable(true);
        row.setOnClickListener(v -> setter.accept(!on));
        row.addView(sw, Ui.lp(-2, Ui.dp(40)));
        return row;
    }
    private TextView tagView(String text, int bg, int fg) {
        TextView t = Ui.tvb(this, text, 12f, fg);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setPadding(Ui.dp(8), Ui.dp(3), Ui.dp(8), Ui.dp(3));
        t.setBackground(Ui.round(bg, 6));
        return t;
    }
    // 小圆角扁平 chip（模态/能力/上下文/筛选共用，触控高 40）
    private TextView flatChip(String label, boolean selected) {
        TextView t = Ui.tvb(this, label, 13f,
                selected ? Theme.tipFg : Theme.sub);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setMinHeight(Ui.dp(40));
        t.setMinWidth(Ui.dp(40));
        t.setPadding(Ui.dp(12), 0, Ui.dp(12), 0);
        t.setBackground(Ui.btnBg(selected ? Theme.primarySoft : Theme.chip, 8));
        t.setClickable(true);
        return t;
    }
    private void restyleChip(TextView t, boolean selected) {
        t.setTextColor(selected ? Theme.tipFg : Theme.sub);
        t.setBackground(Ui.btnBg(selected ? Theme.primarySoft : Theme.chip, 8));
    }
    private EditText field(String hint, String value, boolean password) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setText(value == null ? "" : value);
        et.setTextSize(14f);
        et.setTextColor(Theme.text);
        et.setHintTextColor(Theme.hint);
        et.setSingleLine(true);
        et.setMinHeight(Ui.dp(48));
        et.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(12));
        et.setBackground(Ui.roundStroke(Theme.surface, 10, Theme.line, 1));
        et.setInputType(password
                ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_CLASS_TEXT);
        return et;
    }
    private void addField(LinearLayout card, String label, EditText et) {
        card.addView(Ui.tvb(this, label, 13f, Theme.sub),
                Ui.lpm(-1, -2, 0, 12, 0, 8));
        card.addView(et, Ui.lp(-1, -2));
    }
    private TextView dangerButton(String text) {
        TextView b = Ui.tvb(this, text, 14f, Theme.warnFg);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setMinHeight(Ui.dp(Ui.BTN_H));
        b.setBackground(Ui.btnBg(Theme.warnBg, Ui.R_BTN));
        b.setClickable(true);
        return b;
    }

    // ---------- 首页 ----------
    private void buildHome() {
        List<AiConfig.Provider> providers = AiConfig.providers(this);
        AiConfig.Provider def = AiConfig.provider(this,
                AiConfig.defaultProviderId(this));
        String defModel = AiConfig.defaultModel(this);
        int enabled = 0;
        for (AiConfig.Provider p : providers) if (p.enabled) enabled++;
        list.addView(entryCard("server", "供应商",
                providers.size() + " 个 · " + enabled + " 个已启用"
                        + (defModel.isEmpty() ? " · 未设默认模型"
                        : " · 默认 " + (def != null ? def.name + " / " : "")
                        + defModel),
                () -> show("providers", "")));
        AiConfig.Assistant cur = AiConfig.currentAssistant(this);
        list.addView(entryCard("bot", "助手",
                cur != null ? "当前：" + cur.name : "未选择助手",
                () -> show("assistants", "")));
        if (Dev.DEV) {
            list.addView(entryCard("shield", Dev.permTitle(),
                    "当前：" + Dev.toolPermissionLabel(this),
                    () -> show("permissions", "")));
            list.addView(entryCard("plug", Dev.serverTitle(),
                    Dev.serverSub(),
                    () -> Dev.openTools(this)));
        }
        list.addView(sectionHeader("外观"));
        LinearLayout colorCard = groupCard();
        String[] modeLabels = {"浅色", "深色", "跟随系统"};
        String[] modeValues = {"light", "dark", "auto"};
        String mode = Store.themeMode();
        int modeIndex = "dark".equals(mode) ? 1 : "auto".equals(mode) ? 2 : 0;
        colorCard.addView(optionRow("颜色模式", "深色为整体深色，全 App 同步",
                modeLabels, modeIndex, idx -> {
                    Store.setThemeMode(modeValues[idx]);
                    recreate();
                }));
        list.addView(colorCard, Ui.lp(-1, -2));

        list.addView(sectionHeader("常规"));
        LinearLayout generalCard = groupCard();
        int keep = AiConfig.contextKeep(this);
        generalCard.addView(optionRow("压缩上下文",
                "发送保留最近消息数，完整记录仍在本机",
                new String[]{"10 条", "20 条", "50 条", "不限"},
                keep == 10 ? 0 : keep == 50 ? 2 : keep == 0 ? 3 : 1,
                idx -> {
                    AiConfig.setContextKeep(this, new int[]{10, 20, 50, 0}[idx]);
                    show("home", "");
                }));
        float temp = AiConfig.temperature(this);
        generalCard.addView(optionRow("温度",
                "越高回答越发散；默认不传，用供应商默认",
                new String[]{"默认", "0.2", "0.7", "1.0"},
                temp < 0 ? 0 : temp <= 0.3f ? 1 : temp <= 0.8f ? 2 : 3,
                idx -> {
                    AiConfig.setTemperature(this,
                            new float[]{-1f, 0.2f, 0.7f, 1.0f}[idx]);
                    show("home", "");
                }));
        list.addView(generalCard, Ui.lp(-1, -2));

        TextView note = Ui.tv(this,
                "全部配置只存本机，API Key 加密存储。AI 直连你选的供应商，"
                        + "不经任何自有服务器；命令库与教程本地内置，断网可用。",
                12f, Theme.sub);
        Ui.lineHeight(note, 1.45f);
        list.addView(note, Ui.lpm(-1, -2, 4, 16, 4, 0));
        TextView openChat = Ui.ghostBtn(this, "打开 AI 聊天");
        openChat.setOnClickListener(v ->
                startActivity(new Intent(this, AiActivity.class)));
        list.addView(openChat, Ui.lpm(-1, Ui.dp(Ui.BTN_H), 0, 12, 0, 0));
    }

    // ---------- 供应商列表 ----------
    private void buildProviders() {
        setTopAdd("添加供应商", () -> show("provider", ""));
        AiConfig.Provider def = AiConfig.provider(this,
                AiConfig.defaultProviderId(this));
        String defModel = AiConfig.defaultModel(this);
        String defTitle = defModel.isEmpty() ? "未设置"
                : (def != null ? def.name + " / " : "") + defModel;
        list.addView(entryCard("sparkle", "默认模型：" + defTitle,
                defModel.isEmpty() ? "先添加供应商并获取模型，再点这里选择"
                        : "点选切换默认供应商与模型",
                () -> show("picker", "")));
        for (AiConfig.Provider p : AiConfig.providers(this)) {
            list.addView(providerCard(p));
        }
    }
    private LinearLayout providerCard(AiConfig.Provider p) {
        boolean isDefault = p.id.equals(AiConfig.defaultProviderId(this));
        LinearLayout card = Ui.hbox(this);
        card.setBackground(Ui.flatBg());
        card.setPadding(Ui.dp(4), Ui.dp(12), Ui.dp(4), Ui.dp(12));
        card.setMinimumHeight(Ui.dp(64));
        FrameLayout ptile = new FrameLayout(this);
        ptile.setBackground(Ui.round(Theme.primarySoft, 12));
        TextView initial = Ui.tvb(this,
                p.name.isEmpty() ? "?" : p.name.substring(0,
                        Character.charCount(p.name.codePointAt(0)))
                        .toUpperCase(java.util.Locale.ROOT),
                16f, Theme.primary);
        initial.setGravity(Gravity.CENTER);
        ptile.addView(initial, new FrameLayout.LayoutParams(-1, -1));
        card.addView(ptile, Ui.lp(Ui.dp(42), Ui.dp(42)));
        LinearLayout texts = Ui.vbox(this);
        LinearLayout nameRow = Ui.hbox(this);
        TextView name = Ui.tvb(this, p.name, 16f, Theme.text);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        nameRow.addView(name, Ui.lpmw(0, -2, 1, 0, 0, 6, 0));
        if (isDefault) nameRow.addView(tagView("默认", Theme.primarySoft, Theme.tipFg),
                Ui.lp(-2, -2));
        if (p.enabled) nameRow.addView(tagView("已启用", Theme.okSoft, Theme.ok),
                Ui.lpm(-2, -2, 6, 0, 0, 0));
        texts.addView(nameRow, Ui.lp(-1, -2));
        String urlShow = p.baseUrl.isEmpty() ? "未填 Base URL"
                : p.baseUrl.replaceFirst("^https?://", "");
        TextView s = Ui.tv(this, urlShow, 13f, Theme.sub);
        s.setSingleLine(true);
        s.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        texts.addView(s, Ui.lpm(-1, -2, 0, 4, 0, 0));
        TextView s2 = Ui.tv(this,
                (AiConfig.hasApiKey(this, p.id) ? "Key 已填" : "未填 Key")
                        + " · " + (p.models.isEmpty() ? "未拉模型"
                        : p.models.size() + " 个模型"), 12.5f, Theme.hint);
        s2.setSingleLine(true);
        texts.addView(s2, Ui.lpm(-1, -2, 0, 2, 0, 0));
        card.addView(texts, Ui.lpmw(0, -2, 1, 12, 0, 0, 0));
        card.addView(Ui.icon(this, "chevR", Theme.hint, 18),
                Ui.lp(Ui.dp(18), Ui.dp(18)));
        card.setClickable(true);
        card.setOnClickListener(v -> { providerTab = 0; show("provider", p.id); });
        card.setLayoutParams(Ui.lp(-1, -2));
        return card;
    }

    // ---------- 默认模型选择 / 模型行（照 YuPy：星标置顶、点行编辑、长按设默认） ----------
    private void buildPicker() {
        EditText search = field("筛选模型名…", pickerQuery, false);
        list.addView(search, Ui.lpm(-1, -2, 0, 0, 0, 10));
        LinearLayout body = Ui.vbox(this);
        list.addView(body, Ui.lp(-1, -2));
        Runnable[] renderRef = new Runnable[1];
        renderRef[0] = () -> {
            body.removeAllViews();
            boolean any = false;
            for (AiConfig.Provider p : AiConfig.providers(this)) {
                List<String> matched = new ArrayList<>();
                for (String m : sortedModels(p)) {
                    if (modelMatches(p, m, pickerQuery)) matched.add(m);
                }
                if (matched.isEmpty()) continue;
                any = true;
                body.addView(sectionHeader(p.name));
                LinearLayout card = groupCard();
                int showCount = Math.min(matched.size(), pickerShown);
                for (int i = 0; i < showCount; i++) {
                    card.addView(modelRow(p, matched.get(i), true));
                }
                if (matched.size() > showCount) {
                    TextView more = Ui.ghostBtn(this, "显示更多（已显示 "
                            + showCount + " / " + matched.size() + "）");
                    more.setOnClickListener(v -> {
                        pickerShown += 60;
                        renderRef[0].run();
                    });
                    card.addView(more, Ui.lpm(-1, Ui.dp(Ui.BTN_H), 0, 8, 0, 0));
                }
                body.addView(card, Ui.lp(-1, -2));
            }
            if (!any) {
                body.addView(Ui.noteBox(this, pickerQuery.isEmpty()
                        ? "还没有模型。先到供应商详情里填好 Key，点「添加新模型」勾选添加。"
                        : "没有符合筛选的模型。", false), Ui.lp(-1, -2));
            }
        };
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c, int a,
                                                    int b, int d) {}
            @Override public void onTextChanged(CharSequence c, int a,
                                                int b, int d) {}
            @Override public void afterTextChanged(android.text.Editable e) {
                pickerQuery = e.toString().trim();
                pickerShown = 60;
                renderRef[0].run();
            }
        });
        renderRef[0].run();
    }
    // 默认模型最前，其次收藏置顶，其余保持添加顺序（默认行首屏可见）
    private List<String> sortedModels(AiConfig.Provider p) {
        List<String> out = new ArrayList<>();
        String def = p.id.equals(AiConfig.defaultProviderId(this))
                ? AiConfig.defaultModel(this) : "";
        if (!def.isEmpty() && p.models.contains(def)) out.add(def);
        for (String m : p.models) {
            if (p.isFavorite(m) && !out.contains(m)) out.add(m);
        }
        for (String m : p.models) if (!out.contains(m)) out.add(m);
        return out;
    }
    private static String contextLabel(int tokens) {
        if (tokens >= 1000000) {
            double m = tokens / 1000000.0;
            return (m == Math.floor(m) ? String.valueOf((int) m)
                    : String.format(java.util.Locale.US, "%.1f", m)) + "M 上下文";
        }
        if (tokens >= 1000) {
            double k = tokens / 1000.0;
            return (k == Math.floor(k) ? String.valueOf((int) k)
                    : String.format(java.util.Locale.US, "%.1f", k)) + "K 上下文";
        }
        return tokens + " 上下文";
    }
    private void addModelTags(LinearLayout row, AiConfig.ModelConfig cfg) {
        if (cfg.supportsVision()) {
            row.addView(tagView("文本+图片", Theme.primarySoft, Theme.tipFg),
                    Ui.lpm(-2, -2, 0, 0, 6, 0));
        }
        row.addView(tagView(contextLabel(cfg.contextLength),
                Theme.chip, Theme.sub), Ui.lp(-2, -2));
    }
    private FrameLayout starBtn(AiConfig.Provider p, String model,
                                Runnable after) {
        boolean fav = p.isFavorite(model);
        FrameLayout f = Ui.iconCircle(this, fav ? "starFill" : "star",
                fav ? Theme.star : Theme.hint, 0, 44, 20);
        f.setContentDescription(fav ? "取消收藏" : "收藏模型");
        f.setOnClickListener(v -> {
            boolean now = AiConfig.toggleFavorite(this, p.id, model);
            // 原地换图标，不整页重建：滚动位置和表单草稿都不丢，
            // 收藏排序下次进入列表时生效
            IconView ic = (IconView) f.getChildAt(0);
            ic.setIcon(now ? "starFill" : "star",
                    now ? Theme.star : Theme.hint);
            f.setContentDescription(now ? "取消收藏" : "收藏模型");
            f.animate().scaleX(1.18f).scaleY(1.18f).setDuration(90)
                    .withEndAction(() -> f.animate().scaleX(1f).scaleY(1f)
                            .setDuration(110).start()).start();
            Ui.toast(this, now ? "已收藏，下次进入置顶" : "已取消收藏");
        });
        return f;
    }
    private void setDefaultModel(AiConfig.Provider p, String model,
                                 Runnable after) {
        AiConfig.setDefault(this, p.id, model);
        List<AiConfig.Provider> all = AiConfig.providers(this);
        for (AiConfig.Provider x : all) if (x.id.equals(p.id)) x.enabled = true;
        AiConfig.saveProviders(this, all);
        Ui.toast(this, "默认：" + p.name + " / " + model);
        if (after != null) after.run();
    }
    private View modelRow(AiConfig.Provider p, String model,
                          boolean pickDefault) {
        boolean isDefault = p.id.equals(AiConfig.defaultProviderId(this))
                && model.equals(AiConfig.defaultModel(this));
        AiConfig.ModelConfig cfg = p.configFor(model);
        LinearLayout row = Ui.hbox(this);
        row.setBackground(Ui.flatBg());
        row.setPadding(0, Ui.dp(8), 0, Ui.dp(8));
        row.setMinimumHeight(Ui.dp(56));
        row.addView(starBtn(p, model, () -> {
            if (pickDefault) show("picker", "");
            else { providerTab = 1; show("provider", p.id); }
        }), Ui.lp(Ui.dp(44), Ui.dp(44)));
        LinearLayout texts = Ui.vbox(this);
        LinearLayout nameRow = Ui.hbox(this);
        String display = cfg.displayName == null || cfg.displayName.isEmpty()
                ? model : cfg.displayName;
        TextView t = Ui.tvb(this, display, 15f, Theme.text);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        nameRow.addView(t, Ui.lpmw(0, -2, 1, 0, 0, 6, 0));
        if (isDefault) {
            nameRow.addView(tagView("默认", Theme.primarySoft, Theme.tipFg),
                    Ui.lp(-2, -2));
        }
        texts.addView(nameRow, Ui.lp(-1, -2));
        if (!display.equals(model)) {
            TextView id = Ui.tv(this, model, 12f, Theme.sub);
            id.setSingleLine(true);
            id.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(id, Ui.lpm(-1, -2, 0, 3, 0, 0));
        }
        LinearLayout tagRow = Ui.hbox(this);
        addModelTags(tagRow, cfg);
        texts.addView(tagRow, Ui.lpm(-1, -2, 0, 6, 0, 0));
        row.addView(texts, Ui.lpmw(0, -2, 1, 4, 0, 4, 0));
        if (pickDefault) {
            if (isDefault) {
                row.addView(Ui.icon(this, "check", Theme.primary, 20),
                        Ui.lp(Ui.dp(20), Ui.dp(20)));
            }
            row.setClickable(true);
            row.setOnClickListener(v ->
                    setDefaultModel(p, model, () -> show("picker", "")));
        } else {
            FrameLayout dots = Ui.iconCircle(this, "dots", Theme.sub, 0, 44, 20);
            dots.setContentDescription("模型操作");
            dots.setOnClickListener(v -> showModelMenu(p, model, isDefault));
            row.addView(dots, Ui.lp(Ui.dp(44), Ui.dp(44)));
            row.setClickable(true);
            row.setOnClickListener(v -> showEditModelSheet(p, model));
            row.setLongClickable(true);
            row.setOnLongClickListener(v -> {
                setDefaultModel(p, model, () -> {
                    providerTab = 1; show("provider", p.id);
                });
                return true;
            });
        }
        return row;
    }
    private View menuRow(String title, boolean danger, Runnable action) {
        TextView t = Ui.tvb(this, title, 15f,
                danger ? Theme.warnFg : Theme.text);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setSingleLine(true);
        t.setMinHeight(Ui.dp(52));
        t.setPadding(Ui.dp(4), 0, Ui.dp(4), 0);
        t.setBackground(Ui.flatBg());
        t.setClickable(true);
        t.setOnClickListener(v -> action.run());
        return t;
    }
    private void showModelMenu(AiConfig.Provider p, String model,
                               boolean isDefault) {
        LinearLayout body = Ui.vbox(this);
        TextView title = Ui.tvb(this, model, 16f, Theme.text);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        body.addView(title, Ui.lpm(-1, -2, 0, 0, 0, 8));
        final Dialog[] holder = new Dialog[1];
        body.addView(menuRow("编辑模型", false, () -> {
            holder[0].dismiss(); showEditModelSheet(p, model);
        }), Ui.lp(-1, -2));
        if (!isDefault) {
            body.addView(menuRow("设为默认", false, () -> {
                holder[0].dismiss();
                setDefaultModel(p, model, () -> {
                    providerTab = 1; show("provider", p.id);
                });
            }), Ui.lp(-1, -2));
        }
        body.addView(menuRow("删除模型", true, () -> {
            holder[0].dismiss();
            Ui.confirmDialog(this, "删除模型",
                    "从这个供应商的已添加模型里删除「" + model + "」？",
                    "取消", "删除", true, () -> {
                        List<AiConfig.Provider> all =
                                AiConfig.providers(this);
                        for (AiConfig.Provider x : all) {
                            if (x.id.equals(p.id)) {
                                x.models.remove(model);
                                x.modelConfigs.remove(model);
                                if (isDefault) {
                                    AiConfig.setDefault(this, p.id,
                                            x.models.isEmpty() ? ""
                                                    : x.models.get(0));
                                }
                            }
                        }
                        AiConfig.saveProviders(this, all);
                        providerTab = 1;
                        show("provider", p.id);
                    });
        }), Ui.lp(-1, -2));
        TextView cancel = Ui.ghostBtn(this, "取消");
        cancel.setOnClickListener(v -> holder[0].dismiss());
        body.addView(cancel, Ui.lpm(-1, Ui.dp(Ui.BTN_H), 0, 12, 0, 0));
        holder[0] = Ui.bottomSheet(this, body);
        holder[0].show();
    }

    // ---------- 编辑模型（照 YuPy：显示名/模态/视觉/上下文，保存立即落盘） ----------
    private void showEditModelSheet(AiConfig.Provider p, String model) {
        AiConfig.ModelConfig cfg = p.configFor(model).copy();
        LinearLayout content = Ui.vbox(this);
        content.addView(Ui.tvb(this, "编辑模型", 16f, Theme.text),
                Ui.lp(-1, -2));
        TextView sub = Ui.tv(this, model, 12f, Theme.sub);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        content.addView(sub, Ui.lpm(-1, -2, 0, 4, 0, 4));
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout form = Ui.vbox(this);
        EditText displayName = field(model, cfg.displayName, false);
        addField(form, "名称（显示名）", displayName);
        Set<String> inSel = new HashSet<>(cfg.inputModalities);
        Set<String> outSel = new HashSet<>(cfg.outputModalities);
        form.addView(Ui.tvb(this, "输入模态", 13f, Theme.sub),
                Ui.lpm(-1, -2, 0, 14, 0, 8));
        form.addView(modalityRow(inSel), Ui.lp(-1, -2));
        form.addView(Ui.tvb(this, "输出模态", 13f, Theme.sub),
                Ui.lpm(-1, -2, 0, 14, 0, 8));
        form.addView(modalityRow(outSel), Ui.lp(-1, -2));
        form.addView(Ui.tvb(this, "能力", 13f, Theme.sub),
                Ui.lpm(-1, -2, 0, 14, 0, 8));
        LinearLayout capRow = Ui.hbox(this);
        final boolean[] vision = {cfg.supportsVision()};
        TextView visionChip = flatChip("视觉（图片理解）", vision[0]);
        visionChip.setOnClickListener(v -> {
            vision[0] = !vision[0];
            restyleChip(visionChip, vision[0]);
        });
        capRow.addView(visionChip, Ui.lp(-2, Ui.dp(44)));
        final boolean[] fav = {cfg.favorite};
        TextView favChip = flatChip("收藏置顶", fav[0]);
        favChip.setOnClickListener(v -> {
            fav[0] = !fav[0];
            restyleChip(favChip, fav[0]);
        });
        capRow.addView(favChip, Ui.lpm(-2, Ui.dp(44), 8, 0, 0, 0));
        form.addView(capRow, Ui.lp(-1, -2));
        form.addView(Ui.tvb(this, "上下文长度", 13f, Theme.sub),
                Ui.lpm(-1, -2, 0, 14, 0, 8));
        int[] ctxValues = {128000, 200000, 1000000, 0};
        String[] ctxLabels = {"128K", "200K", "1M", "自定义"};
        int ctxIndex = cfg.contextLength == 128000 ? 0
                : cfg.contextLength == 200000 ? 1
                : cfg.contextLength == 1000000 ? 2 : 3;
        final int[] ctxSel = {cfg.contextLength};
        EditText ctxCustom = field("如 256000",
                String.valueOf(cfg.contextLength), false);
        ctxCustom.setInputType(InputType.TYPE_CLASS_NUMBER);
        ctxCustom.setVisibility(ctxIndex == 3 ? View.VISIBLE : View.GONE);
        LinearLayout ctxRow = Ui.hbox(this);
        TextView[] ctxViews = new TextView[4];
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView chip = flatChip(ctxLabels[i], i == ctxIndex);
            chip.setOnClickListener(v -> {
                for (int j = 0; j < 4; j++) restyleChip(ctxViews[j], j == idx);
                ctxCustom.setVisibility(idx == 3 ? View.VISIBLE : View.GONE);
                if (idx < 3) ctxSel[0] = ctxValues[idx];
            });
            ctxViews[i] = chip;
            ctxRow.addView(chip, Ui.lpm(-2, Ui.dp(44), i == 0 ? 0 : 8, 0, 0, 0));
        }
        form.addView(ctxRow, Ui.lp(-1, -2));
        form.addView(ctxCustom, Ui.lpm(-1, -2, 0, 8, 0, 4));
        // 脏检查基线：取消/返回/点外关闭前与当前表单逐项比对
        final String origDisplay = displayName.getText().toString();
        final Set<String> origIn = new HashSet<>(inSel);
        final Set<String> origOut = new HashSet<>(outSel);
        final boolean origVision = vision[0];
        final boolean origFav = fav[0];
        final int origCtx = cfg.contextLength;
        final boolean origCustom = ctxIndex == 3;
        scroll.addView(form, Ui.lp(-1, -2));
        int cap = Math.min(Ui.dp(420),
                (int) (getResources().getDisplayMetrics().heightPixels * 0.55f));
        content.addView(scroll, Ui.lp(-1, cap));
        final Dialog[] holder = new Dialog[1];
        Runnable requestCloseEdit = () -> {
            boolean customNow = ctxCustom.getVisibility() == View.VISIBLE;
            String ctxText = ctxCustom.getText().toString().trim();
            boolean dirty = !displayName.getText().toString()
                    .equals(origDisplay)
                    || !inSel.equals(origIn) || !outSel.equals(origOut)
                    || vision[0] != origVision || fav[0] != origFav
                    || customNow != origCustom
                    || (!customNow && ctxSel[0] != origCtx)
                    || (customNow && !ctxText.equals(
                            String.valueOf(origCtx)));
            if (!dirty) {
                holder[0].dismiss();
            } else {
                Ui.confirmDialog(this, "放弃未保存修改？",
                        "编辑模型的修改还没有保存，放弃后不会生效。",
                        "继续编辑", "放弃", true,
                        () -> holder[0].dismiss());
            }
        };
        TextView cancel = Ui.ghostBtn(this, "取消");
        cancel.setOnClickListener(v -> requestCloseEdit.run());
        TextView save = Ui.primaryBtn(this, "保存");
        save.setOnClickListener(v -> {
            cfg.displayName = displayName.getText().toString().trim();
            cfg.inputModalities.clear();
            cfg.inputModalities.addAll(inSel);
            cfg.outputModalities.clear();
            cfg.outputModalities.addAll(outSel);
            cfg.capVision = vision[0] || inSel.contains("image");
            cfg.favorite = fav[0];
            if (ctxCustom.getVisibility() == View.VISIBLE) {
                try {
                    int v2 = Integer.parseInt(
                            ctxCustom.getText().toString().trim());
                    if (v2 <= 0) throw new NumberFormatException();
                    ctxSel[0] = v2;
                } catch (Exception e) {
                    Ui.toast(this, "上下文长度要填正整数");
                    return;
                }
            }
            cfg.contextLength = ctxSel[0];
            cfg.normalizeModalities();
            // 保存立即 commit 落盘，刷新/重进不丢
            AiConfig.saveModelConfig(this, p.id, model, cfg);
            Ui.toast(this, "模型设置已保存");
            holder[0].dismiss();
            providerTab = 1;
            show("provider", p.id);
        });
        content.addView(Ui.buttonRow(this, cancel, save),
                Ui.lpm(-1, Ui.dp(Ui.BTN_H), 0, 14, 0, 0));
        holder[0] = Ui.bottomSheet(this, content);
        holder[0].setOnCancelListener(d -> requestCloseEdit.run());
        holder[0].setOnKeyListener((d, code, ev) -> {
            if (code == android.view.KeyEvent.KEYCODE_BACK
                    && ev.getAction() == android.view.KeyEvent.ACTION_UP) {
                requestCloseEdit.run();
                return true;
            }
            return false;
        });
        holder[0].show();
    }
    private LinearLayout modalityRow(Set<String> selected) {
        LinearLayout row = Ui.hbox(this);
        String[][] modalities = {{"text", "文本"}, {"image", "图片"}};
        for (int i = 0; i < modalities.length; i++) {
            String key = modalities[i][0];
            TextView chip = flatChip(modalities[i][1], selected.contains(key));
            chip.setOnClickListener(v -> {
                if (selected.contains(key)) selected.remove(key);
                else selected.add(key);
                restyleChip(chip, selected.contains(key));
            });
            row.addView(chip, Ui.lpm(-2, Ui.dp(44), i == 0 ? 0 : 8, 0, 0, 0));
        }
        return row;
    }

    // ---------- 添加新模型（照 YuPy：刷新只列可用，勾选添加，已添加不被覆盖） ----------
    private void showAddModelsSheet(AiConfig.Provider p) {
        LinearLayout content = Ui.vbox(this);
        content.addView(Ui.tvb(this, "添加新模型", 16f, Theme.text),
                Ui.lp(-1, -2));
        TextView sub = Ui.tv(this,
                "下面是接口当前可用的模型，勾选后点添加；已添加的模型不会被刷新覆盖，也可手动输入。",
                12f, Theme.sub);
        Ui.lineHeight(sub, 1.4f);
        content.addView(sub, Ui.lpm(-1, -2, 0, 4, 0, 12));
        LinearLayout searchRow = Ui.hbox(this);
        EditText search = field("筛选模型名…", "", false);
        searchRow.addView(search, Ui.lpmw(0, -2, 1, 0, 0, 8, 0));
        TextView refresh = Ui.smallBtn(this, "刷新", false);
        refresh.setContentDescription("重新拉取最新模型列表");
        searchRow.addView(refresh, Ui.lp(-2, Ui.dp(Ui.BTN_H_SM)));
        content.addView(searchRow, Ui.lp(-1, -2));
        TextView status = Ui.tv(this, "", 12f, Theme.sub);
        Ui.lineHeight(status, 1.4f);
        content.addView(status, Ui.lpm(-1, -2, 0, 8, 0, 0));
        LinearLayout filterRow = Ui.hbox(this);
        String[] filters = {"全部", "视觉"};
        final int[] activeFilter = {0};
        TextView[] filterViews = new TextView[filters.length];
        content.addView(filterRow, Ui.lpm(-1, -2, 0, 10, 0, 4));
        LinearLayout rows = Ui.vbox(this);
        ScrollView rowsScroll = new ScrollView(this);
        rowsScroll.setVerticalScrollBarEnabled(false);
        rowsScroll.addView(rows, Ui.lp(-1, -2));
        int rowsCap = Math.min(Ui.dp(240),
                (int) (getResources().getDisplayMetrics().heightPixels * 0.27f));
        content.addView(rowsScroll, Ui.lp(-1, rowsCap));
        List<String> available = new ArrayList<>();
        Set<String> selected = new java.util.LinkedHashSet<>();
        final TextView[] confirmRef = new TextView[1];
        final int[] rowsShown = {60};
        Runnable[] renderRef = new Runnable[1];
        Runnable syncConfirm = () -> {
            if (confirmRef[0] != null) {
                confirmRef[0].setText(selected.isEmpty() ? "完成"
                        : "添加 " + selected.size() + " 个模型");
            }
        };
        renderRef[0] = () -> {
            rows.removeAllViews();
            String query = search.getText().toString().trim()
                    .toLowerCase(java.util.Locale.US);
            Set<String> addedSet = new HashSet<>(p.models);
            int matched = 0, shown = 0;
            for (String model : available) {
                if (!query.isEmpty() && !model.toLowerCase(
                        java.util.Locale.US).contains(query)) continue;
                AiConfig.ModelConfig cfg = AiConfig.inferModelConfig(model);
                if (activeFilter[0] == 1 && !cfg.supportsVision()) continue;
                matched++;
                if (shown >= rowsShown[0]) continue;
                shown++;
                boolean already = addedSet.contains(model);
                boolean checked = already || selected.contains(model);
                LinearLayout row = Ui.hbox(this);
                row.setBackground(Ui.flatBg());
                row.setPadding(Ui.dp(4), Ui.dp(8), Ui.dp(4), Ui.dp(8));
                row.setMinimumHeight(Ui.dp(52));
                // 复选框 44dp 触控区；iconCircle 自带 clickable，必须给它
                // 本人挂切换监听，否则点框只出按压圈、行监听收不到（真机 bug）
                FrameLayout box = Ui.iconCircle(this,
                        checked ? "checkSquare" : "square",
                        checked ? Theme.primary : Theme.hint, 0, 44, 22);
                box.setContentDescription(already ? "已添加 " + model
                        : (checked ? "取消选择 " : "选择 ") + model);
                row.addView(box, Ui.lp(Ui.dp(44), Ui.dp(44)));
                LinearLayout texts = Ui.vbox(this);
                TextView name = Ui.tv(this, model, 14f,
                        already ? Theme.sub : Theme.text);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.END);
                texts.addView(name, Ui.lp(-1, -2));
                LinearLayout tagRow = Ui.hbox(this);
                addModelTags(tagRow, cfg);
                if (already) {
                    tagRow.addView(tagView("已添加", Theme.chip, Theme.sub),
                            Ui.lpm(-2, -2, 6, 0, 0, 0));
                }
                texts.addView(tagRow, Ui.lpm(-1, -2, 0, 5, 0, 0));
                row.addView(texts, Ui.lpmw(0, -2, 1, 4, 0, 0, 0));
                if (!already) {
                    // 整行与复选框共用同一切换；原地换图标不整表重建，
                    // 滚动位置不跳、长列表勾选不卡
                    Runnable toggle = () -> {
                        if (selected.contains(model)) selected.remove(model);
                        else selected.add(model);
                        boolean now = selected.contains(model);
                        IconView ic = (IconView) box.getChildAt(0);
                        ic.setIcon(now ? "checkSquare" : "square",
                                now ? Theme.primary : Theme.hint);
                        box.setContentDescription(
                                (now ? "取消选择 " : "选择 ") + model);
                        syncConfirm.run();
                    };
                    row.setClickable(true);
                    row.setOnClickListener(v -> toggle.run());
                    box.setOnClickListener(v -> toggle.run());
                } else {
                    box.setClickable(false);
                }
                rows.addView(row, Ui.lp(-1, -2));
            }
            if (shown == 0) {
                TextView empty = Ui.tv(this, available.isEmpty()
                        ? "暂无可用模型，看上方状态或手动输入"
                        : "没有符合筛选的模型", 13f, Theme.sub);
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(0, Ui.dp(24), 0, Ui.dp(24));
                rows.addView(empty, Ui.lp(-1, -2));
            } else if (matched > shown) {
                TextView more = Ui.ghostBtn(this,
                        "显示更多（已显示 " + shown + " / " + matched + "）");
                more.setOnClickListener(v -> {
                    rowsShown[0] += 60;
                    renderRef[0].run();
                });
                rows.addView(more, Ui.lpm(-1, Ui.dp(Ui.BTN_H), 0, 8, 0, 0));
            }
        };
        for (int i = 0; i < filters.length; i++) {
            final int idx = i;
            TextView chip = flatChip(filters[i], i == 0);
            chip.setOnClickListener(v -> {
                activeFilter[0] = idx;
                for (int j = 0; j < filterViews.length; j++) {
                    restyleChip(filterViews[j], j == idx);
                }
                rowsShown[0] = 60;
                renderRef[0].run();
            });
            filterViews[i] = chip;
            filterRow.addView(chip, Ui.lpm(-2, Ui.dp(44), i == 0 ? 0 : 8, 0, 0, 0));
        }
        Runnable[] searchDebounce = new Runnable[1];
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c, int a,
                                                    int b, int d) {}
            @Override public void onTextChanged(CharSequence c, int a,
                                                int b, int d) {}
            @Override public void afterTextChanged(android.text.Editable e) {
                if (searchDebounce[0] != null) {
                    search.removeCallbacks(searchDebounce[0]);
                }
                searchDebounce[0] = () -> {
                    rowsShown[0] = 60;
                    rowsScroll.scrollTo(0, 0);
                    renderRef[0].run();
                };
                search.postDelayed(searchDebounce[0], 150);
            }
        });
        renderRef[0].run();
        LinearLayout manualRow = Ui.hbox(this);
        EditText manual = field("手动输入模型名", "", false);
        manualRow.addView(manual, Ui.lpmw(0, -2, 1, 0, 0, 8, 0));
        TextView manualAdd = Ui.smallBtn(this, "加入", false);
        manualAdd.setOnClickListener(v -> {
            String model = manual.getText().toString().trim();
            if (model.isEmpty()) return;
            if (!available.contains(model)) available.add(0, model);
            if (!p.models.contains(model)) selected.add(model);
            manual.setText("");
            syncConfirm.run();
            rowsShown[0] = 60;
            renderRef[0].run();
        });
        manualRow.addView(manualAdd, Ui.lp(-2, Ui.dp(Ui.BTN_H_SM)));
        content.addView(manualRow, Ui.lpm(-1, -2, 0, 12, 0, 0));
        final Dialog[] holder = new Dialog[1];
        Runnable requestCloseAdd = () -> {
            boolean dirty = !selected.isEmpty()
                    || !manual.getText().toString().trim().isEmpty();
            if (!dirty) {
                holder[0].dismiss();
            } else {
                String msg = selected.isEmpty()
                        ? "手动输入的模型名还没有加入，放弃后不会保留。"
                        : "已勾选 " + selected.size()
                                + " 个模型还没有添加，放弃后不会保留。";
                Ui.confirmDialog(this, "放弃已选模型？", msg,
                        "继续选择", "放弃", true,
                        () -> holder[0].dismiss());
            }
        };
        TextView cancel = Ui.ghostBtn(this, "取消");
        cancel.setOnClickListener(v -> requestCloseAdd.run());
        TextView confirm = Ui.primaryBtn(this, "完成");
        confirmRef[0] = confirm;
        confirm.setOnClickListener(v -> {
            if (!selected.isEmpty()) {
                List<AiConfig.Provider> all = AiConfig.providers(this);
                int added = 0;
                for (AiConfig.Provider x : all) {
                    if (!x.id.equals(p.id)) continue;
                    // 遍历勾选集本身：手动加入/刷新后下架的勾选也算数，
                    // 按钮数字与实际添加一致
                    for (String model : selected) {
                        if (!x.models.contains(model)) {
                            x.models.add(model);
                            added++;
                        }
                    }
                }
                AiConfig.saveProviders(this, all);
                Ui.toast(this, "已添加 " + added + " 个模型");
            }
            holder[0].dismiss();
            providerTab = 1;
            show("provider", p.id);
        });
        content.addView(Ui.buttonRow(this, cancel, confirm),
                Ui.lpm(-1, Ui.dp(Ui.BTN_H), 0, 14, 0, 0));
        holder[0] = Ui.bottomSheet(this, content);
        holder[0].setOnCancelListener(d -> requestCloseAdd.run());
        holder[0].setOnKeyListener((d, code, ev) -> {
            if (code == android.view.KeyEvent.KEYCODE_BACK
                    && ev.getAction() == android.view.KeyEvent.ACTION_UP) {
                requestCloseAdd.run();
                return true;
            }
            return false;
        });
        holder[0].show();
        // 刷新只填充可选列表：已添加模型与已勾选都不被覆盖/清除
        Runnable fetch = () -> {
            String base = fBase == null ? p.baseUrl
                    : fBase.getText().toString().trim();
            String key = fKey == null ? "" : fKey.getText().toString().trim();
            if (key.isEmpty()) key = savedKey;
            if (base.isEmpty()) {
                status.setText("先在配置页填 Base URL 再拉取");
                return;
            }
            // 没填 Key 就不发请求：旧版直接拉取报 HTTP 401「Key 无效」，
            // 用户以为 Key 填错了；本机/局域网网关可无 Key
            boolean localBase = AiCfg.isLocalBase(base);
            if (key.isEmpty() && !localBase) {
                status.setTextColor(Theme.sub);
                status.setText("先在配置页填 API Key 再拉取（也可下方手动输入模型名）");
                return;
            }
            status.setTextColor(Theme.sub);
            status.setText("正在拉取可用模型…");
            refresh.setEnabled(false);
            refresh.setAlpha(0.5f);
            AiConfig.fetchModels(base, key, (ok, models, msg) -> {
                if (isFinishing()) return;
                refresh.setEnabled(true);
                refresh.setAlpha(1f);
                if (ok) {
                    // 合并：已勾选（含手动加入）置顶保留，接口列表次之，
                    // 已添加兜底；LinkedHashSet 去重保序
                    java.util.LinkedHashSet<String> merged =
                            new java.util.LinkedHashSet<>();
                    merged.addAll(selected);
                    merged.addAll(models);
                    merged.addAll(p.models);
                    available.clear();
                    available.addAll(merged);
                    rowsShown[0] = 60;
                    java.text.SimpleDateFormat fmt =
                            new java.text.SimpleDateFormat("HH:mm:ss",
                                    java.util.Locale.getDefault());
                    status.setTextColor(Theme.sub);
                    status.setText("接口可用 " + models.size()
                            + " 个，勾选添加；已添加 " + p.models.size()
                            + " 个不会被刷新覆盖 "
                            + fmt.format(new java.util.Date()));
                    renderRef[0].run();
                } else {
                    status.setTextColor(Theme.warnFg);
                    status.setText("拉取失败：" + msg
                            + "（已添加模型不受影响，可点刷新重试）");
                    renderRef[0].run();
                }
            });
        };
        refresh.setOnClickListener(v -> fetch.run());
        fetch.run();
    }

    // ---------- 供应商详情（配置 / 模型 / 高级设置） ----------
    private AiConfig.Provider editingProvider() {
        return pageId.isEmpty() ? null : AiConfig.provider(this, pageId);
    }
    private void buildProviderDetail() {
        AiConfig.Provider p = editingProvider();
        boolean isNew = p == null;
        if (isNew) {
            p = new AiConfig.Provider();
            p.name = "";
            p.baseUrl = "";
            p.enabled = true;
        }
        final AiConfig.Provider provider = p;
        boolean draftHit = hasDraft && draftId.equals(pageId);
        formEnabled = draftHit ? draftEnabled : p.enabled;
        origName = p.name.trim();
        origBase = AiConfig.normalizeBase(p.baseUrl);
        origEnabled = p.enabled;
        savedKey = isNew ? "" : AiConfig.apiKey(this, p.id);
        titleView.setText(isNew ? "添加供应商" : p.name);
        subtitleView.setText("OpenAI Chat · 配置只存本机");
        setTopAction("保存", () -> {
            if (saveProviderForm(provider, isNew)) {
                Ui.toast(this, "已保存");
                show("providers", "");
            }
        });
        LinearLayout tabBar = Ui.hbox(this);
        tabBar.setBackground(Ui.round(Theme.chip, 10));
        tabBar.setPadding(Ui.dp(4), Ui.dp(4), Ui.dp(4), Ui.dp(4));
        String[] tabNames = {"配置", "模型", "高级设置"};
        TextView[] tabs = new TextView[3];
        LinearLayout[] pages = new LinearLayout[3];
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView tab = Ui.tvb(this, tabNames[i], 14f,
                    i == providerTab ? Theme.text : Theme.sub);
            tab.setGravity(Gravity.CENTER);
            tab.setSingleLine(true);
            tab.setMinHeight(Ui.dp(44));
            tab.setBackground(i == providerTab ? Ui.btnBg(Theme.surface, 8) : null);
            tab.setClickable(true);
            tab.setOnClickListener(v -> {
                providerTab = idx;
                for (int j = 0; j < 3; j++) {
                    tabs[j].setTextColor(j == idx ? Theme.text : Theme.sub);
                    tabs[j].setBackground(j == idx
                            ? Ui.btnBg(Theme.surface, 8) : null);
                    pages[j].setVisibility(j == idx ? View.VISIBLE : View.GONE);
                }
            });
            tabs[i] = tab;
            tabBar.addView(tab, Ui.lp(0, Ui.dp(44), 1));
        }
        list.addView(tabBar, Ui.lpm(-1, -2, 0, 0, 0, 12));
        pages[0] = providerConfigTab(provider, isNew);
        pages[1] = providerModelsTab(provider, isNew);
        pages[2] = providerAdvancedTab(provider, isNew);
        for (int i = 0; i < 3; i++) {
            pages[i].setVisibility(i == providerTab ? View.VISIBLE : View.GONE);
            list.addView(pages[i], Ui.lp(-1, -2));
        }
        if (draftHit) {
            if (fName != null) fName.setText(draftName);
            if (fBase != null) fBase.setText(draftBase);
            if (fKey != null && !draftKey.isEmpty()) fKey.setText(draftKey);
            hasDraft = false;
        }
        watchDirty(fName, this::refreshSaveState);
        watchDirty(fBase, this::refreshSaveState);
        watchDirty(fKey, this::refreshSaveState);
        refreshSaveState();
    }
    private LinearLayout providerConfigTab(AiConfig.Provider p, boolean isNew) {
        LinearLayout box = Ui.vbox(this);
        LinearLayout card = groupCard();
        fName = field("如 DeepSeek / 我的网关", p.name, false);
        addField(card, "名称", fName);
        fBase = field("如 https://api.deepseek.com/v1", p.baseUrl, false);
        fBase.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_URI);
        addField(card, "Base URL", fBase);
        baseWarn = Ui.tv(this, "", 12.5f, Theme.warnFg);
        Ui.lineHeight(baseWarn, 1.35f);
        baseWarn.setVisibility(View.GONE);
        card.addView(baseWarn, Ui.lpm(-1, -2, 0, 8, 0, 0));
        fKey = field(savedKey.isEmpty() ? "粘贴你的 Key" : "已保存，留空不改",
                "", true);
        addField(card, "API Key（加密存本机）", fKey);
        LinearLayout keyRow = Ui.hbox(this);
        TextView eye = Ui.smallBtn(this, "显示/隐藏", false);
        eye.setOnClickListener(v -> {
            boolean pwd = (fKey.getInputType()
                    & InputType.TYPE_TEXT_VARIATION_PASSWORD) != 0;
            if (pwd && fKey.getText().toString().isEmpty() && !savedKey.isEmpty()) {
                fKey.setText(savedKey);
            }
            fKey.setInputType(InputType.TYPE_CLASS_TEXT | (pwd
                    ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    : InputType.TYPE_TEXT_VARIATION_PASSWORD));
            fKey.setSelection(fKey.getText().length());
        });
        keyRow.addView(eye, Ui.lp(0, Ui.dp(Ui.BTN_H_SM), 1));
        TextView copyKey = Ui.smallBtn(this, "复制 Key", false);
        copyKey.setOnClickListener(v -> {
            String k = fKey.getText().toString().trim();
            if (k.isEmpty()) k = savedKey;
            if (k.isEmpty()) Ui.toast(this, "还没有 Key");
            else Ui.copy(this, k, "Key 已复制");
        });
        keyRow.addView(copyKey, Ui.lpmw(0, Ui.dp(Ui.BTN_H_SM), 1, 10, 0, 0, 0));
        TextView clearKey = Ui.smallBtn(this, "清除 Key", false);
        clearKey.setOnClickListener(v -> {
            if (savedKey.isEmpty()
                    && fKey.getText().toString().trim().isEmpty()) {
                Ui.toast(this, "还没有 Key");
                return;
            }
            Ui.confirmDialog(this, "清除 Key？",
                    "清除后这个供应商需要重新填 Key 才能用。",
                    "取消", "清除", true, () -> {
                        if (!p.id.isEmpty()
                                && !AiConfig.saveApiKey(this, p.id, "")) {
                            Ui.toast(this, "Key 清除失败，请重试");
                            return;
                        }
                        savedKey = "";
                        fKey.setText("");
                        refreshSaveState();
                        Ui.toast(this, "Key 已清除");
                    });
        });
        keyRow.addView(clearKey, Ui.lpmw(0, Ui.dp(Ui.BTN_H_SM), 1, 10, 0, 0, 0));
        card.addView(keyRow, Ui.lpm(-1, -2, 0, 10, 0, 12));
        box.addView(card, Ui.lp(-1, -2));
        TextView test = Ui.ghostBtn(this, "测试连接");
        test.setOnClickListener(v -> {
            String base = fBase.getText().toString().trim();
            String key = fKey.getText().toString().trim();
            if (key.isEmpty()) key = savedKey;
            String model = p.id.equals(AiConfig.defaultProviderId(this))
                    && !AiConfig.defaultModel(this).isEmpty()
                    ? AiConfig.defaultModel(this)
                    : (p.models.isEmpty() ? "" : p.models.get(0));
            if (base.isEmpty() || key.isEmpty() || model.isEmpty()) {
                String miss = base.isEmpty() ? "先填 Base URL"
                        : key.isEmpty() ? "先填 API Key"
                        : "先在模型页添加模型";
                Ui.toast(this, miss + "，再测试连接");
                return;
            }
            test.setEnabled(false);
            test.setText("测试中…");
            AiConfig.testConnection(base, key, model, (ok, msg) -> {
                if (isFinishing()) return;
                test.setEnabled(true);
                test.setText("测试连接");
                Ui.toast(this, msg);
            });
        });
        box.addView(test, Ui.lpm(-1, Ui.dp(Ui.BTN_H), 0, 12, 0, 0));
        return box;
    }
    private LinearLayout providerModelsTab(AiConfig.Provider p, boolean isNew) {
        LinearLayout box = Ui.vbox(this);
        TextView hint = Ui.tv(this,
                "这里是已添加的模型，刷新不会覆盖。点行编辑，长按设为默认；新模型点下方勾选添加。",
                12f, Theme.sub);
        Ui.lineHeight(hint, 1.4f);
        box.addView(hint, Ui.lpm(-1, -2, 4, 2, 4, 10));
        if (!p.models.isEmpty()) {
            if (!modelQueryFor.equals(p.id)) {
                modelQueryFor = p.id;
                modelQuery = "";
                modelShown = 60;
            }
            EditText search = field("筛选已添加模型…", modelQuery, false);
            box.addView(search, Ui.lpm(-1, -2, 0, 0, 0, 10));
            LinearLayout modelsCard = groupCard();
            box.addView(modelsCard, Ui.lp(-1, -2));
            Runnable[] renderRef = new Runnable[1];
            renderRef[0] = () -> {
                modelsCard.removeAllViews();
                List<String> matched = new ArrayList<>();
                for (String m : sortedModels(p)) {
                    if (modelMatches(p, m, modelQuery)) matched.add(m);
                }
                int showCount = Math.min(matched.size(), modelShown);
                for (int i = 0; i < showCount; i++) {
                    modelsCard.addView(modelRow(p, matched.get(i), false));
                }
                if (matched.isEmpty()) {
                    modelsCard.addView(Ui.tv(this, "没有符合筛选的模型",
                            13f, Theme.sub), Ui.lpm(-1, -2, 4, 14, 0, 14));
                } else if (matched.size() > showCount) {
                    TextView more = Ui.ghostBtn(this, "显示更多（已显示 "
                            + showCount + " / " + matched.size() + "）");
                    more.setOnClickListener(v -> {
                        modelShown += 60;
                        renderRef[0].run();
                    });
                    modelsCard.addView(more,
                            Ui.lpm(-1, Ui.dp(Ui.BTN_H), 0, 8, 0, 0));
                }
            };
            search.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence c, int a,
                                                        int b, int d) {}
                @Override public void onTextChanged(CharSequence c, int a,
                                                    int b, int d) {}
                @Override public void afterTextChanged(android.text.Editable e) {
                    modelQuery = e.toString().trim();
                    modelShown = 60;
                    renderRef[0].run();
                }
            });
            renderRef[0].run();
        } else {
            box.addView(Ui.noteBox(this,
                    "还没有模型。填好 Key 后点「添加新模型」勾选，或手动输入模型名。",
                    false), Ui.lp(-1, -2));
        }
        TextView add = Ui.primaryBtn(this, "＋ 添加新模型");
        add.setOnClickListener(v -> {
            if (isNew && !saveProviderForm(p, true)) return;
            AiConfig.Provider fresh = AiConfig.provider(this, pageId);
            if (fresh != null) showAddModelsSheet(fresh);
        });
        box.addView(add, Ui.lpm(-1, Ui.dp(Ui.BTN_H), 0, 12, 0, 0));
        return box;
    }
    private LinearLayout providerAdvancedTab(AiConfig.Provider p, boolean isNew) {
        LinearLayout box = Ui.vbox(this);
        LinearLayout card = groupCard();
        card.addView(switchRow("启用这个供应商",
                "停用后 AI 助手不会用它", formEnabled, on -> {
                    formEnabled = on;
                    if (!isNew) {
                        List<AiConfig.Provider> all = AiConfig.providers(this);
                        for (AiConfig.Provider x : all) {
                            if (x.id.equals(p.id)) x.enabled = on;
                        }
                        AiConfig.saveProviders(this, all);
                    }
                    providerTab = 2;
                    show("provider", pageId);
                }));
        LinearLayout proto = Ui.hbox(this);
        proto.setBackground(Ui.flatBg());
        proto.setPadding(0, Ui.dp(12), 0, Ui.dp(12));
        proto.setMinimumHeight(Ui.dp(56));
        LinearLayout texts = Ui.vbox(this);
        texts.addView(Ui.tvb(this, "接口协议", 15f, Theme.text), Ui.lp(-1, -2));
        texts.addView(Ui.tv(this, "OpenAI 兼容 /chat/completions", 12.5f, Theme.sub),
                Ui.lpm(-1, -2, 0, 3, 0, 0));
        proto.addView(texts, Ui.lpmw(0, -2, 1, 0, 0, 12, 0));
        proto.addView(tagView("OpenAI Chat", Theme.primarySoft, Theme.tipFg),
                Ui.lp(-2, -2));
        card.addView(proto);
        box.addView(card, Ui.lp(-1, -2));
        if (!isNew) {
            TextView delete = dangerButton("删除供应商");
            delete.setOnClickListener(v -> Ui.confirmDialog(this, "删除供应商",
                    "删除「" + p.name + "」？它的 Key 和模型列表会一起删掉。",
                    "取消", "删除", true, () -> {
                        AiConfig.deleteProvider(this, p.id);
                        Ui.toast(this, "已删除");
                        show("providers", "");
                    }));
            box.addView(delete, Ui.lpm(-1, Ui.dp(Ui.BTN_H), 0, 12, 0, 0));
        }
        return box;
    }
    private boolean saveProviderForm(AiConfig.Provider p, boolean isNew) {
        String name = fName == null ? p.name : fName.getText().toString().trim();
        String base = fBase == null ? p.baseUrl : fBase.getText().toString().trim();
        if (name.isEmpty()) { Ui.toast(this, "先填供应商名称"); return false; }
        if (base.isEmpty()) { Ui.toast(this, "先填 Base URL"); return false; }
        // 与请求侧同一口径（AiCfg.baseProblem）：只拦格式问题，
        // 公网 http 不拦截，配置页另有明文提示。
        String problem = AiCfg.baseProblem(base, "x");
        if (!problem.isEmpty()) {
            Ui.toast(this, problem);
            return false;
        }
        String id = p.id;
        if (isNew) {
            AiConfig.Provider created = AiConfig.addProvider(this, name, base);
            id = created.id;
            pageId = id;
        }
        List<AiConfig.Provider> all = AiConfig.providers(this);
        for (AiConfig.Provider x : all) {
            if (x.id.equals(id)) {
                x.name = name;
                x.baseUrl = AiConfig.normalizeBase(base);
                x.enabled = formEnabled;
            }
        }
        if (!AiConfig.saveProviders(this, all)) {
            Ui.toast(this, "保存失败，请重试");
            return false;
        }
        String key = fKey == null ? "" : fKey.getText().toString().trim();
        if (!key.isEmpty()) {
            if (!AiConfig.saveApiKey(this, id, key)) {
                Ui.toast(this, "Key 保存失败（加密存储不可用），旧 Key 未改动，请重试");
                return false;
            }
            savedKey = key;
        }
        return true;
    }

    // ---------- 助手 ----------
    private void buildAssistants() {
        setTopAdd("新建助手", () -> show("assistant", ""));
        String currentId = AiConfig.currentAssistantId(this);
        for (AiConfig.Assistant a : AiConfig.assistants(this)) {
            list.addView(assistantCard(a, a.id.equals(currentId)));
        }
        TextView note = Ui.tv(this,
                "点行设为当前助手，点右侧图标编辑名称与系统提示词。",
                12f, Theme.sub);
        list.addView(note, Ui.lpm(-1, -2, 4, 4, 0, 0));
    }
    private LinearLayout assistantCard(AiConfig.Assistant a, boolean isCurrent) {
        LinearLayout card = Ui.hbox(this);
        card.setBackground(Ui.flatBg());
        card.setPadding(Ui.dp(4), Ui.dp(12), Ui.dp(4), Ui.dp(12));
        card.setMinimumHeight(Ui.dp(64));
        card.addView(tile("book"), Ui.lp(Ui.dp(42), Ui.dp(42)));
        LinearLayout texts = Ui.vbox(this);
        LinearLayout nameRow = Ui.hbox(this);
        TextView name = Ui.tvb(this, a.name, 16f, Theme.text);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        nameRow.addView(name, Ui.lpmw(0, -2, 1, 0, 0, 6, 0));
        if (isCurrent) nameRow.addView(tagView("当前", Theme.primarySoft, Theme.tipFg),
                Ui.lp(-2, -2));
        if (a.builtin) nameRow.addView(tagView("内置", Theme.chip, Theme.sub),
                Ui.lpm(-2, -2, 6, 0, 0, 0));
        texts.addView(nameRow, Ui.lp(-1, -2));
        TextView sub = Ui.tv(this, a.prompt, 13f, Theme.sub);
        sub.setMaxLines(2);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        Ui.lineHeight(sub, 1.35f);
        texts.addView(sub, Ui.lpm(-1, -2, 0, 4, 0, 0));
        card.addView(texts, Ui.lpmw(0, -2, 1, 12, 0, 0, 0));
        if (isCurrent) {
            card.addView(Ui.icon(this, "check", Theme.primary, 20),
                    Ui.lp(Ui.dp(20), Ui.dp(20)));
        }
        FrameLayout edit = Ui.iconCircle(this, "info", Theme.sub, 0, 44, Ui.ICON);
        edit.setContentDescription("编辑助手");
        edit.setOnClickListener(v -> show("assistant", a.id));
        card.addView(edit, Ui.lp(Ui.dp(44), Ui.dp(44)));
        card.setClickable(true);
        card.setOnClickListener(v -> {
            AiConfig.setCurrentAssistant(this, a.id);
            Ui.toast(this, "当前助手：" + a.name);
            show("assistants", "");
        });
        card.setLayoutParams(Ui.lp(-1, -2));
        return card;
    }
    private void buildAssistantEdit() {
        AiConfig.Assistant found = pageId.isEmpty() ? null
                : AiConfig.assistant(this, pageId);
        boolean isNew = found == null;
        AiConfig.Assistant a = isNew ? new AiConfig.Assistant() : found;
        origAName = a.name.trim();
        origAPrompt = a.prompt.trim();
        titleView.setText(isNew ? "新建助手" : a.name);
        subtitleView.setText(a.builtin
                ? "内置助手 · 提示词可改，名称不可改" : "名称与系统提示词");
        LinearLayout card = groupCard();
        aName = field("如 Linux 老师 / 代码审查", a.name, false);
        addField(card, "名称", aName);
        if (a.builtin) {
            aName.setEnabled(false);
            aName.setTextColor(Theme.sub);
        }
        card.addView(Ui.tvb(this, "系统提示词", 13f, Theme.sub),
                Ui.lpm(-1, -2, 0, 12, 0, 8));
        aPrompt = field("你是一个耐心的 Linux 老师，回答简洁，先给结论再给命令…",
                a.prompt, false);
        aPrompt.setSingleLine(false);
        aPrompt.setMinLines(8);
        aPrompt.setMaxLines(16);
        aPrompt.setGravity(Gravity.TOP | Gravity.START);
        Ui.lineHeight(aPrompt, 1.4f);
        card.addView(aPrompt, Ui.lpm(-1, -2, 0, 0, 0, 12));
        list.addView(card, Ui.lp(-1, -2));
        TextView save = Ui.primaryBtn(this, "保存助手");
        Runnable refreshAssistantSave = () -> {
            boolean d = assistantDirty();
            save.setAlpha(d ? 1f : 0.45f);
            save.setEnabled(d);
        };
        watchDirty(aName, refreshAssistantSave);
        watchDirty(aPrompt, refreshAssistantSave);
        refreshAssistantSave.run();
        save.setOnClickListener(v -> {
            if (saveAssistantForm(a)) {
                Ui.toast(this, "已保存");
                show("assistants", "");
            }
        });
        if (!isNew && !a.id.equals(AiConfig.currentAssistantId(this))) {
            TextView setCurrent = Ui.ghostBtn(this, "设为当前助手");
            setCurrent.setOnClickListener(v -> {
                if (!saveAssistantForm(a)) return;
                AiConfig.setCurrentAssistant(this, a.id);
                Ui.toast(this, "当前助手：" + a.name);
                show("assistants", "");
            });
            list.addView(Ui.buttonRow(this, setCurrent, save),
                    Ui.lpm(-1, Ui.dp(Ui.BTN_H), 0, 12, 0, 0));
        } else {
            list.addView(save, Ui.lpm(-1, Ui.dp(Ui.BTN_H), 0, 12, 0, 0));
        }
        if (!isNew) {
            TextView delete = dangerButton("删除助手");
            delete.setOnClickListener(v -> Ui.confirmDialog(this, "删除助手",
                    (a.builtin ? "这是内置助手，删除后不会自动恢复。" : "")
                            + "删除「" + a.name + "」？",
                    "取消", "删除", true, () -> {
                        AiConfig.deleteAssistant(this, a.id);
                        Ui.toast(this, "已删除助手");
                        show("assistants", "");
                    }));
            list.addView(delete, Ui.lpm(-1, Ui.dp(Ui.BTN_H), 0, 12, 0, 0));
        }
    }
    private boolean saveAssistantForm(AiConfig.Assistant a) {
        String name = aName.getText().toString().trim();
        String prompt = aPrompt.getText().toString().trim();
        if (name.isEmpty()) { Ui.toast(this, "先填助手名称"); return false; }
        if (prompt.isEmpty()) { Ui.toast(this, "先写系统提示词"); return false; }
        a.name = name;
        a.prompt = prompt;
        if (!AiConfig.saveAssistant(this, a)) {
            Ui.toast(this, "保存失败，请重试");
            return false;
        }
        pageId = a.id;
        return true;
    }

    // ---------- 工具权限（可选扩展，开源版不展示） ----------
    private void buildPermissions() {
        TextView intro = Ui.tv(this, Dev.permIntro(), 13f, Theme.sub);
        Ui.lineHeight(intro, 1.45f);
        list.addView(intro, Ui.lpm(-1, -2, 0, 4, 0, 8));
        list.addView(sectionHeader("全局等级"));
        LinearLayout card = groupCard();
        String[] values = {"readonly", "ask", "full"};
        String cur = Dev.toolPermission(this);
        int idx = "readonly".equals(cur) ? 0 : "full".equals(cur) ? 2 : 1;
        card.addView(optionRow(Dev.permRowTitle(), Dev.permRowSub(),
                new String[]{"只读", "询问用户", "完全权限"}, idx, i -> {
                    Dev.setToolPermission(this, values[i]);
                    show("permissions", "");
                }));
        list.addView(card, Ui.lp(-1, -2));
    }
}
