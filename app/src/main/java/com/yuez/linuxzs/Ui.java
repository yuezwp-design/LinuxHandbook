package com.yuez.linuxzs;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.ScrollView;

final class Ui {
    private Ui() {}
    static float density = 2f;
    static final Typeface MONO = Typeface.create("monospace", Typeface.NORMAL);
    static final Typeface MONO_BOLD = Typeface.create("monospace", Typeface.BOLD);

    static void init(Activity a) {
        density = a.getResources().getDisplayMetrics().density;
    }
    static int dp(float v) { return Math.round(v * density); }

    // ---- 统一令牌：图标 / 按钮（全页共用，禁止各页自定尺寸圆角）----
    static final int ICON = 20;       // 标准图标
    static final int ICON_SM = 18;    // 小图标（搜索/行内）
    static final int ICON_BAR = 20;   // 顶栏图标本体（触摸盒 ICON_BOX，禁止把图标撑满盒子）
    static final int ICON_BOX = 40;   // 顶栏图标触摸盒
    static final int BTN_H = 44;      // 主/次按钮等高
    static final int BTN_H_SM = 40;   // 小按钮等高（触控区下限 40dp，审计口径）
    static final int CHIP_H = 36;     // chip 等高
    static final int R_BTN = 10;      // 按钮圆角（小控件，非大胶囊）
    static final int R_CHIP = 8;      // chip 小圆角
    static final int R_TILE = 8;      // 图标瓷砖圆角
    static final int R_CARD = 16;     // 认可卡片统一圆角（原 18/20 混用收紧）
    static final int R_HERO = 22;     // 头卡/气泡统一圆角（原 20/22/24 混用）
    static final int DUR_FAST = 160;  // 按压/淡出
    static final int DUR = 220;       // 转场/展开/抽屉统一
    static final android.view.animation.Interpolator EASE =
            new android.view.animation.DecelerateInterpolator(1.6f);

    // 统一按压反馈：轻微缩放（不拦截点击），所有按钮/chip/卡片共用曲线
    static void pressable(View v) {
        v.setOnTouchListener((view, e) -> {
            if (e.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.97f).scaleY(0.97f)
                        .setDuration(DUR_FAST).setInterpolator(EASE).start();
            } else if (e.getAction() == android.view.MotionEvent.ACTION_UP
                    || e.getAction() == android.view.MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f)
                        .setDuration(DUR_FAST).setInterpolator(EASE).start();
            }
            return false;
        });
    }
    // 展开/收起统一：淡入+轻微上移（高度由布局即时撑开，不做卡顿的高度动画）
    // 逐页入场：前 8 个子块依次淡入上移，之后的不动（防长列表卡顿/闪烁）
    static void staggerIn(android.view.ViewGroup parent) {
        if (parent == null) return;
        int n = Math.min(parent.getChildCount(), 8);
        for (int i = 0; i < n; i++) {
            View v = parent.getChildAt(i);
            v.setAlpha(0f);
            v.setTranslationY(dp(10));
            v.animate().alpha(1f).translationY(0f).setDuration(DUR)
                    .setStartDelay(i * 28L).setInterpolator(EASE).start();
        }
    }
    static void fadeIn(View v) {
        v.setAlpha(0f); v.setTranslationY(dp(6));
        v.animate().alpha(1f).translationY(0f).setDuration(DUR)
                .setInterpolator(EASE).start();
    }

    // 自绘图标（IconView 统一线条风格），sizeDp 为图标本体尺寸
    static IconView icon(Context ctx, String name, int color, int sizeDp) {
        IconView v = new IconView(ctx, name, color);
        v.setLayoutParams(lp(dp(sizeDp), dp(sizeDp)));
        return v;
    }
    // 圆形图标钮：boxDp 圆钮 + 居中图标 + 按压波纹；bg=0 时透明底
    static FrameLayout iconCircle(Context ctx, String name, int color, int bg,
                                  int boxDp, int iconDp) {
        FrameLayout f = new FrameLayout(ctx);
        f.setBackground(new RippleDrawable(
                ColorStateList.valueOf(Theme.dark ? 0x33FFFFFF : 0x1F2470E0),
                round(bg, boxDp / 2f), round(0xFFFFFFFF, boxDp / 2f)));
        f.setClickable(true);
        pressable(f);
        IconView ic = icon(ctx, name, color, iconDp);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(dp(iconDp), dp(iconDp));
        p.gravity = Gravity.CENTER;
        f.addView(ic, p);
        return f;
    }
    // 瓷砖图标：38 方块柔底 + 居中图标（设置行/功能行共用）
    static FrameLayout iconTile(Context ctx, String name, int color, int bg) {
        FrameLayout f = new FrameLayout(ctx);
        f.setBackground(round(bg, R_TILE));
        IconView ic = icon(ctx, name, color, ICON);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(dp(ICON), dp(ICON));
        p.gravity = Gravity.CENTER;
        f.addView(ic, p);
        return f;
    }
    // 按钮背景（带按压波纹）：实色 / 描边 / 渐变三式，圆角走令牌
    static RippleDrawable btnBg(int color, float radiusDp) {
        return new RippleDrawable(
                ColorStateList.valueOf(Theme.dark ? 0x33FFFFFF : 0x26FFFFFF),
                round(color, radiusDp), round(0xFFFFFFFF, radiusDp));
    }
    static RippleDrawable btnBgStroke(int color, float radiusDp, int strokeColor) {
        return new RippleDrawable(
                ColorStateList.valueOf(Theme.dark ? 0x33FFFFFF : 0x1F2470E0),
                roundStroke(color, radiusDp, strokeColor, 1), round(0xFFFFFFFF, radiusDp));
    }
    static RippleDrawable gradBtnBg(int a, int b, float radiusDp) {
        return new RippleDrawable(
                ColorStateList.valueOf(0x33FFFFFF),
                grad(a, b, radiusDp), round(0xFFFFFFFF, radiusDp));
    }

    // 布局断言：0 尺寸必须带 weight，否则子视图被压成 0 宽/高（文字逐字换行撑出巨卡）。
    // lp/lpm 遇到 0 尺寸自动补 weight=1 兜底；新代码请显式用 lp(w,h,weight)/lpmw。
    static LinearLayout.LayoutParams lp(int w, int h) {
        if (w == 0 || h == 0) return new LinearLayout.LayoutParams(w, h, 1f);
        return new LinearLayout.LayoutParams(w, h);
    }
    static LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }
    static LinearLayout.LayoutParams lpm(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = (w == 0 || h == 0)
                ? new LinearLayout.LayoutParams(w, h, 1f)
                : new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }
    static LinearLayout.LayoutParams lpmw(int w, int h, float weight,
                                          int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h, weight);
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    static LinearLayout vbox(Context ctx) {
        LinearLayout l = new LinearLayout(ctx);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
    static LinearLayout hbox(Context ctx) {
        LinearLayout l = new LinearLayout(ctx);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static TextView tv(Context ctx, String s, float size, int color) {
        TextView t = new TextView(ctx);
        t.setText(s == null ? "" : s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setLineSpacing(0f, 1.18f);
        return t;
    }
    static TextView tvb(Context ctx, String s, float size, int color) {
        TextView t = tv(ctx, s, size, color);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    static TextView mono(Context ctx, String s, float size, int color, boolean bold) {
        TextView t = tv(ctx, s, size, color);
        t.setTypeface(bold ? MONO_BOLD : MONO);
        return t;
    }
    static void ellipsize(TextView t, int lines) {
        t.setMaxLines(lines);
        t.setEllipsize(TextUtils.TruncateAt.END);
    }
    static void lineHeight(TextView t, float mult) {
        t.setLineSpacing(0f, mult);
    }

    static GradientDrawable round(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }
    static GradientDrawable roundStroke(int color, float radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable g = round(color, radiusDp);
        g.setStroke(dp(strokeDp), strokeColor);
        return g;
    }
    static GradientDrawable grad(int a, int b, float radiusDp) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[]{a, b});
        g.setCornerRadius(dp(radiusDp));
        return g;
    }
    static void ripple(View v, int baseColor, float radiusDp) {
        int rip = Theme.dark ? 0x33FFFFFF : 0x1A2470E0;
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(rip),
                round(baseColor, radiusDp), round(0xFFFFFFFF, radiusDp)));
        v.setClickable(true);
    }
    static void cardBg(View v, float radiusDp) {
        v.setBackground(roundStroke(Theme.card, radiusDp, Theme.line, 1));
    }
    // 扁平列表面（照 YuPy flatBg）：透明底 + 底部细线，无卡面无圆角框，
    // 连续行读成一张扁平列表。设置/AI 菜单行共用。
    static android.graphics.drawable.Drawable flatBg() {
        android.graphics.drawable.LayerDrawable layers =
                new android.graphics.drawable.LayerDrawable(
                        new android.graphics.drawable.Drawable[]{
                                round(0, 0), round(Theme.line, 0)});
        layers.setLayerHeight(1, Math.max(1, dp(1)));
        layers.setLayerGravity(1, Gravity.BOTTOM);
        return layers;
    }
    // 左线面：透明底 + 左侧 2dp 竖线（思考/工具详情展开区与正文区分）
    static android.graphics.drawable.Drawable flatLeftBg(int lineColor) {
        android.graphics.drawable.LayerDrawable layers =
                new android.graphics.drawable.LayerDrawable(
                        new android.graphics.drawable.Drawable[]{
                                round(0, 0), round(lineColor, 1)});
        layers.setLayerWidth(1, Math.max(1, dp(2)));
        layers.setLayerGravity(1, Gravity.START);
        return layers;
    }
    // 扁平小文字键面：透明底 + 右侧细线分隔（终端快捷键），带按压波纹
    static RippleDrawable flatKeyBg(int lineColor) {
        android.graphics.drawable.LayerDrawable layers =
                new android.graphics.drawable.LayerDrawable(
                        new android.graphics.drawable.Drawable[]{
                                round(0, 0), round(lineColor, 0)});
        layers.setLayerWidth(1, Math.max(1, dp(1)));
        layers.setLayerGravity(1, Gravity.END);
        return new RippleDrawable(
                ColorStateList.valueOf(Theme.dark ? 0x33FFFFFF : 0x1F2470E0),
                layers, round(0xFFFFFFFF, 6));
    }
    // 横排等宽按钮行（弹窗/底部窗口：取消/确认横排，永不竖排堆按钮）
    static LinearLayout buttonRow(Context ctx, View... buttons) {
        LinearLayout row = hbox(ctx);
        for (int i = 0; i < buttons.length; i++) {
            row.addView(buttons[i],
                    lpmw(0, dp(BTN_H), 1, i == 0 ? 0 : 10, 0, 0, 0));
        }
        return row;
    }

    static TextView pill(Context ctx, String s, int fg, int bg) {
        return pill(ctx, s, fg, bg, 6);
    }
    static TextView pill(Context ctx, String s, int fg, int bg, float radiusDp) {
        TextView t = tvb(ctx, s, 12f, fg);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setMinHeight(dp(24));
        t.setPadding(dp(9), dp(3), dp(9), dp(3));
        t.setBackground(round(bg, radiusDp));
        return t;
    }
    // chip 按钮：CHIP_H 等高、R_CHIP 圆角、按压波纹；选中=主色渐变，未选=白卡描边
    static TextView chipBtn(Context ctx, String s, boolean selected) {
        TextView t = tvb(ctx, s, 13f, selected ? Theme.onPrimary : Theme.chipText);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setMinHeight(dp(CHIP_H));
        t.setPadding(dp(12), 0, dp(12), 0);
        t.setBackground(selected ? gradBtnBg(Theme.gradA, Theme.gradB, R_CHIP)
                : btnBgStroke(Theme.card, R_CHIP, Theme.line));
        t.setClickable(true);
        pressable(t);
        return t;
    }
    // 小按钮：BTN_H_SM 等高（顶栏/行内次级操作）
    static TextView smallBtn(Context ctx, String s, boolean primary) {
        TextView t = tvb(ctx, s, 12.5f, primary ? Theme.onPrimary : Theme.text);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setMinHeight(dp(BTN_H_SM));
        t.setPadding(dp(14), 0, dp(14), 0);
        t.setBackground(primary ? gradBtnBg(Theme.gradA, Theme.gradB, R_BTN)
                : btnBg(Theme.chip, R_BTN));
        t.setClickable(true);
        pressable(t);
        return t;
    }

    // 主/次按钮统一令牌：BTN_H 等高、R_BTN 圆角、14 粗体、按压波纹
    static TextView primaryBtn(Context ctx, String s) {
        TextView t = tvb(ctx, s, 14f, Theme.onPrimary);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setMinHeight(dp(BTN_H));
        t.setPadding(dp(16), 0, dp(16), 0);
        t.setBackground(gradBtnBg(Theme.gradA, Theme.gradB, R_BTN));
        t.setClickable(true);
        pressable(t);
        return t;
    }
    static TextView ghostBtn(Context ctx, String s) {
        TextView t = tvb(ctx, s, 14f, Theme.primary);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setMinHeight(dp(BTN_H));
        t.setPadding(dp(16), 0, dp(16), 0);
        t.setBackground(btnBgStroke(Theme.surface, R_BTN, Theme.line));
        t.setClickable(true);
        pressable(t);
        return t;
    }

    static View divider(Context ctx) {
        View v = new View(ctx);
        v.setBackgroundColor(Theme.line);
        v.setLayoutParams(lp(-1, Math.max(1, dp(0.7f))));
        return v;
    }


    // 自定义确认弹窗：圆角卡片 + 遮罩，双按钮等宽等高（取消次/确认主，危险红）
    static void confirmDialog(Context ctx, String title, String msg,
                              String cancelText, String okText, boolean danger,
                              Runnable onOk) {
        confirmDialog(ctx, title, msg, cancelText, okText, danger, onOk, null);
    }
    static void confirmDialog(Context ctx, String title, String msg,
                              String cancelText, String okText, boolean danger,
                              Runnable onOk, Runnable onCancel) {
        Dialog d = baseDialog(ctx, title, msg, false);
        LinearLayout card = (LinearLayout) d.findViewById(0x7f0a0001);
        LinearLayout row = hbox(ctx);
        TextView cancel = tvb(ctx, cancelText, 14f, Theme.text);
        cancel.setGravity(Gravity.CENTER); cancel.setSingleLine(true);
        cancel.setBackground(btnBg(Theme.chip, R_BTN)); cancel.setClickable(true);
        cancel.setOnClickListener(v -> { d.dismiss(); if (onCancel != null) onCancel.run(); });
        TextView ok = tvb(ctx, okText, 14f, Theme.onPrimary);
        ok.setGravity(Gravity.CENTER); ok.setSingleLine(true);
        ok.setBackground(danger ? btnBg(0xFFD93A3A, R_BTN)
                : gradBtnBg(Theme.gradA, Theme.gradB, R_BTN));
        ok.setClickable(true);
        ok.setOnClickListener(v -> { d.dismiss(); if (onOk != null) onOk.run(); });
        row.addView(cancel, lp(0, dp(BTN_H), 1));
        row.addView(ok, lpmw(0, dp(BTN_H), 1, 10, 0, 0, 0));
        card.addView(row, lpm(-1, dp(BTN_H), 0, 16, 0, 0));
        d.show();
    }
    static void infoDialog(Context ctx, String title, String msg) {
        Dialog d = baseDialog(ctx, title, msg, true);
        LinearLayout card = (LinearLayout) d.findViewById(0x7f0a0001);
        TextView ok = primaryBtn(ctx, "知道了");
        ok.setOnClickListener(v -> d.dismiss());
        card.addView(ok, lpm(-1, dp(BTN_H), 0, 20, 0, 0));
        d.show();
    }
    private static Dialog baseDialog(Context ctx, String title, String msg,
                                     boolean scrollMsg) {
        Dialog d = new Dialog(ctx);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout card = vbox(ctx);
        card.setId(0x7f0a0001);
        card.setBackground(roundStroke(Theme.card, 16, Theme.line, 1));
        card.setPadding(dp(20), dp(20), dp(20), dp(20));
        TextView t = tvb(ctx, title, 17f, Theme.text);
        card.addView(t, lp(-1, -2));
        TextView m = tv(ctx, msg, 14f, Theme.sub);
        lineHeight(m, 1.45f);
        if (scrollMsg) {
            ScrollView sv = new ScrollView(ctx);
            sv.setVerticalScrollBarEnabled(false);
            sv.addView(m, lp(-1, -2));
            // 横屏屏高只有约 360dp，固定 360 会顶出屏幕：按屏高比例封顶
            int cap = Math.min(dp(360), (int) (ctx.getResources()
                    .getDisplayMetrics().heightPixels * 0.55f));
            card.addView(sv, lpm(-1, cap, 0, 10, 0, 0));
        } else {
            card.addView(m, lpm(-1, -2, 0, 10, 0, 0));
        }
        d.setContentView(card);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.setDimAmount(0.45f);
            w.setWindowAnimations(ctx.getResources().getIdentifier(
                    "DialogAnim", "style", ctx.getPackageName()));
            int sw = ctx.getResources().getDisplayMetrics().widthPixels;
            w.setLayout(Math.min(dp(340), (int) (sw * 0.86f)), -2);
        }
        return d;
    }


    // 底部 sheet：贴底圆角卡 + 遮罩 + 拖拽把手，操作项列表用
    static Dialog bottomSheet(Context ctx, LinearLayout content) {
        Dialog d = new Dialog(ctx);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout card = vbox(ctx);
        card.setBackground(roundStroke(Theme.card, 16, Theme.line, 1));
        card.setPadding(dp(16), dp(10), dp(16), dp(16));
        View handle = new View(ctx);
        handle.setBackground(round(Theme.line, 2));
        LinearLayout.LayoutParams hp = lp(dp(40), dp(4));
        hp.gravity = Gravity.CENTER_HORIZONTAL;
        hp.setMargins(0, 0, 0, dp(12));
        card.addView(handle, hp);
        // 横屏/大字体下 sheet 内容可能高过屏幕：横屏时套滚动并按屏高封顶
        android.util.DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        if (dm.widthPixels > dm.heightPixels) {
            ScrollView sheetScroll = new ScrollView(ctx);
            sheetScroll.setVerticalScrollBarEnabled(false);
            sheetScroll.addView(content, lp(-1, -2));
            card.addView(sheetScroll, lp(-1, (int) (dm.heightPixels * 0.82f)));
        } else {
            card.addView(content, lp(-1, -2));
        }
        d.setContentView(card);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.setDimAmount(0.45f);
            w.setWindowAnimations(ctx.getResources().getIdentifier(
                    "SheetAnim", "style", ctx.getPackageName()));
            w.setGravity(Gravity.BOTTOM);
            int sw = ctx.getResources().getDisplayMetrics().widthPixels;
            w.setLayout(Math.min(dp(460), sw - dp(16)), -2);
            android.view.WindowManager.LayoutParams a = w.getAttributes();
            a.y = dp(8);
            w.setAttributes(a);
        }
        return d;
    }

    private static final String NOTICE_TAG = "linux_notice";

    // 应用内小药丸提示（照 YuPy notice）：底部深色 pill 自动消失、点按关闭，
    // 不用系统 Toast。toast() 保留为别名，全 App 调用点统一走这里。
    static void notice(Context c, String s) {
        if (c == null || s == null || s.trim().isEmpty()) return;
        Activity a = null;
        Context ctx = c;
        while (ctx instanceof android.content.ContextWrapper) {
            if (ctx instanceof Activity) { a = (Activity) ctx; break; }
            ctx = ((android.content.ContextWrapper) ctx).getBaseContext();
        }
        if (a == null || a.isFinishing() || a.isDestroyed()) return;
        final Activity activity = a;
        activity.runOnUiThread(() -> {
            ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
            View old = decor.findViewWithTag(NOTICE_TAG);
            if (old != null) decor.removeView(old);
            TextView pill = tv(activity, s, 13f, 0xFFF2F4F8);
            pill.setTag(NOTICE_TAG);
            pill.setGravity(Gravity.CENTER);
            pill.setMaxLines(4);
            pill.setEllipsize(TextUtils.TruncateAt.END);
            pill.setContentDescription(s);
            pill.setPadding(dp(16), dp(10), dp(16), dp(10));
            pill.setBackground(round(0xE6232733, 999));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2);
            lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            lp.leftMargin = dp(24); lp.rightMargin = dp(24);
            lp.bottomMargin = dp(76);
            pill.setOnClickListener(v -> decor.removeView(pill));
            decor.addView(pill, lp);
            pill.setAlpha(0f);
            pill.setTranslationY(dp(8));
            pill.animate().alpha(1f).translationY(0f).setDuration(DUR)
                    .setInterpolator(EASE)
                    .withEndAction(() -> { pill.setAlpha(1f); pill.setTranslationY(0f); })
                    .start();
            pill.postDelayed(() -> { pill.setAlpha(1f); pill.setTranslationY(0f); }, 700);
            pill.postDelayed(() -> {
                if (pill.getParent() == decor) {
                    pill.animate().alpha(0f).setDuration(DUR_FAST).setInterpolator(EASE)
                            .withEndAction(() -> decor.removeView(pill)).start();
                }
            }, 2400);
        });
    }

    static void toast(Context ctx, String s) {
        notice(ctx, s);
    }
    static void copy(Context ctx, String text, String toastMsg) {
        if (ctx == null || text == null) return;
        ClipboardManager cm = (ClipboardManager)
                ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("linux", text));
        toast(ctx, toastMsg == null ? "已复制" : toastMsg);
    }


    // ---- FA 公共件（尺寸照 pages/*/main.lua helpers）----
    // 章节标题：4dp 主色竖条 + 标题，左距 8，上距 topGap，下距 10
    static LinearLayout sectionTitle(Context ctx, String text, int topGap,
                                     int barH, float textSize) {
        LinearLayout row = hbox(ctx);
        View bar = new View(ctx);
        bar.setBackground(round(Theme.primary, 2));
        row.addView(bar, lp(dp(4), dp(barH)));
        row.addView(tvb(ctx, text, textSize, Theme.text), lpmw(0, -2, 1, 8, 0, 0, 0));
        row.setLayoutParams(lpm(-1, -2, 0, topGap, 0, 10));
        return row;
    }
    static LinearLayout sectionTitle(Context ctx, String text, int topGap) {
        return sectionTitle(ctx, text, topGap, 15, 13.5f);
    }

    // 进度条：圆角 h/2，fill 按 pct 权重
    static LinearLayout progress(Context ctx, int pct, int hDp, int fg, int bg) {
        LinearLayout wrap = hbox(ctx);
        wrap.setBackground(round(bg, hDp / 2f));
        float p = Math.max(0, Math.min(100, pct)) / 100f;
        View fill = new View(ctx);
        fill.setBackground(round(fg, hDp / 2f));
        // 0%/100% 时权重为 0 的一侧宽 0 仍 VISIBLE，布局审计报 0 尺寸控件；
        // 直接 GONE，视觉不变（底槽/满格照常），审计清零
        if (p <= 0f) fill.setVisibility(View.GONE);
        wrap.addView(fill, lp(0, -1, p));
        View rest = new View(ctx);
        if (p >= 1f) rest.setVisibility(View.GONE);
        wrap.addView(rest, lp(0, -1, 1 - p));
        return wrap;
    }

    // 提示/警告盒：r13，pad 13/11，图标 15 右距 8，正文 13
    static LinearLayout noteBox(Context ctx, String text, boolean warn) {
        LinearLayout box = hbox(ctx);
        box.setGravity(Gravity.TOP);
        box.setBackground(round(warn ? Theme.warnBg : Theme.tipBg, 10));
        box.setPadding(dp(13), dp(11), dp(13), dp(11));
        box.addView(icon(ctx, warn ? "alert" : "sparkle",
                warn ? Theme.warnFg : Theme.tipFg, 16), lpm(dp(16), dp(16), 0, 1, 8, 0));
        TextView t = tv(ctx, text, 13f, warn ? Theme.warnFg : Theme.tipFg);
        lineHeight(t, 1.3f);
        t.setTextIsSelectable(true); // 长提示/风险文可长按选中复制
        box.addView(t, lp(0, -2, 1));
        return box;
    }

    // 分类配色 {名,浅柔底,浅前景,深前景,深柔底}，照 FA CAT_STYLE
    private static final String[][] CAT_STYLE = {
        {"文件目录", "#EAF2FE", "#1663C7", "#7FB0FF", "#1C2C47"},
        {"文本处理", "#E2F5EE", "#0E7A3E", "#2DD4BF", "#12332E"},
        {"编辑器", "#FFF1DE", "#9A5B00", "#FFB84D", "#382A14"},
        {"权限用户", "#FFE9F0", "#C2184F", "#FF8FB0", "#3A1F2C"},
        {"进程作业", "#E6F0FF", "#1663C7", "#7FB0FF", "#1B2A47"},
        {"系统信息", "#E6F6E9", "#0E7A3E", "#6FD598", "#1B3324"},
        {"网络工具", "#EAF2FE", "#1663C7", "#7FB0FF", "#1C2C47"},
        {"压缩归档", "#E2F5EE", "#0E7A3E", "#2DD4BF", "#12332E"},
        {"软件包管理", "#FFF1DE", "#9A5B00", "#FFB84D", "#382A14"},
        {"系统运维", "#FFE9F0", "#C2184F", "#FF8FB0", "#3A1F2C"},
        {"开发工具", "#E6F0FF", "#1663C7", "#7FB0FF", "#1B2A47"},
        {"Shell", "#E6F6E9", "#0E7A3E", "#6FD598", "#1B3324"},
        {"Shell语法", "#EAF2FE", "#1663C7", "#7FB0FF", "#1C2C47"},
        {"其他", "#E2F5EE", "#0E7A3E", "#2DD4BF", "#12332E"},
    };
    static String catIcon(String cat) {
        if (cat == null) return "grid";
        switch (cat) {
            case "文件目录": return "folder";
            case "文本处理": return "fileText";
            case "编辑器": return "pen";
            case "权限用户": return "shield";
            case "进程作业": return "cpu";
            case "系统信息": return "activity";
            case "网络工具": return "network";
            case "压缩归档": return "archive";
            case "软件包管理": return "package";
            case "系统运维": return "wrench";
            case "开发工具": return "code";
            case "Shell": return "terminal";
            case "Shell语法": return "braces";
            default: return "grid";
        }
    }
    static int catFg(String cat) {
        for (String[] r : CAT_STYLE) if (r[0].equals(cat)) return Theme.c(r[Theme.dark ? 3 : 2]);
        return Theme.c(Theme.dark ? "#A4AAB2" : "#6D7682");
    }
    static int catSoft(String cat) {
        for (String[] r : CAT_STYLE) if (r[0].equals(cat)) return Theme.c(r[Theme.dark ? 4 : 1]);
        return Theme.c(Theme.dark ? "#222637" : "#EEF2F7");
    }
    // 分类瓷砖：boxDp 方块（圆角 box*0.32）+ 首字字形；已掌握右下 19dp 绿徽章
    // 外层 wrap 占 boxDp+7（FA catTile wrap 53/tile 46 的徽章溢出位）
    static android.widget.FrameLayout catTile(Context ctx, String cat, int boxDp,
                                              float glyphSp, boolean learned) {
        android.widget.FrameLayout wrap = new android.widget.FrameLayout(ctx);
        FrameLayout tile = new FrameLayout(ctx);
        tile.setBackground(round(catSoft(cat), (int) (boxDp * 0.32f)));
        int icDp = Math.max(18, (int) (boxDp * 0.56f));
        IconView ic = icon(ctx, catIcon(cat), catFg(cat), icDp);
        FrameLayout.LayoutParams icp = new FrameLayout.LayoutParams(dp(icDp), dp(icDp));
        icp.gravity = Gravity.CENTER;
        tile.addView(ic, icp);
        android.widget.FrameLayout.LayoutParams tlp =
                new android.widget.FrameLayout.LayoutParams(dp(boxDp), dp(boxDp));
        tlp.gravity = Gravity.TOP | Gravity.START;
        wrap.addView(tile, tlp);
        if (boxDp >= 34) { // 徽章常驻切可见性，列表复用不重建
            FrameLayout badge = new FrameLayout(ctx);
            badge.setBackground(roundStroke(Theme.ok, 10, Theme.card, 2));
            IconView ck = icon(ctx, "check", Theme.onPrimary, 11);
            FrameLayout.LayoutParams ckp =
                    new FrameLayout.LayoutParams(dp(11), dp(11));
            ckp.gravity = Gravity.CENTER;
            badge.addView(ck, ckp);
            android.widget.FrameLayout.LayoutParams blp =
                    new android.widget.FrameLayout.LayoutParams(dp(19), dp(19));
            blp.gravity = Gravity.BOTTOM | Gravity.END;
            badge.setVisibility(learned ? View.VISIBLE : View.GONE);
            wrap.addView(badge, blp);
        }
        return wrap;
    }

    // 字形图标钮：boxDp 方块居中字形（无图标资源时的 FA iconIn 等位）
    // 旧字形钮（逐步迁到 iconCircle）：统一居中 + 按压波纹
    static TextView iconBtn(Context ctx, String glyph, float glyphSp, int fg, int bg) {
        TextView t = tvb(ctx, glyph, glyphSp, fg);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setIncludeFontPadding(false);
        t.setBackground(new RippleDrawable(
                ColorStateList.valueOf(Theme.dark ? 0x33FFFFFF : 0x1F2470E0),
                round(bg, 10), round(0xFFFFFFFF, 10)));
        t.setClickable(true);
        return t;
    }

    // 子页顶栏（FA category/detail/projects/about）：surface 底 + 1dp line，
    // 行高 54，pad 6/0/8/0，返回 38，标题 17.5 粗体，副 11 sub；center 时标题居中
    static LinearLayout subTopBar(Activity a, String title, String sub,
                                  boolean center, View... rights) {
        LinearLayout bar = vbox(a);
        bar.setBackgroundColor(Theme.surface);
        LinearLayout row = hbox(a);
        row.setPadding(dp(6), 0, dp(8), 0);
        FrameLayout back = iconCircle(a, "chevL", Theme.text, 0, 44, ICON);
        back.setContentDescription("返回");
        back.setOnClickListener(v -> a.finish());
        row.addView(back, lp(dp(44), dp(44)));
        LinearLayout titleBox = vbox(a);
        if (center) titleBox.setGravity(Gravity.CENTER);
        TextView t = tvb(a, title, 17.5f, Theme.text);
        t.setSingleLine(true);
        ellipsize(t, 1);
        if (center) t.setGravity(Gravity.CENTER);
        titleBox.addView(t, lp(-1, -2));
        if (sub != null && !sub.isEmpty()) {
            TextView st = tv(a, sub, 12f, Theme.sub);
            st.setSingleLine(true);
            ellipsize(st, 1);
            if (center) st.setGravity(Gravity.CENTER);
            titleBox.addView(st, lp(-1, -2));
        }
        row.addView(titleBox, lpmw(0, -2, 1, center ? 0 : 10, 0, 0, 0));
        for (View r : rights) row.addView(r);
        bar.addView(row, lp(-1, dp(56)));
        View line = new View(a);
        line.setBackgroundColor(Theme.line);
        bar.addView(line, lp(-1, Math.max(1, dp(1))));
        return bar;
    }

    // 横幅卡（FA banner/projectsEntry 尺寸）：hero 柔和渐变 r20 pad 18/17
    static LinearLayout darkBanner(Context ctx, String title, String sub, String glyph) {
        LinearLayout banner = hbox(ctx);
        banner.setBackground(grad(Theme.heroGradA, Theme.heroGradB, R_HERO));
        banner.setPadding(dp(18), dp(17), dp(18), dp(17));
        LinearLayout texts = vbox(ctx);
        texts.addView(tvb(ctx, title, 15.5f, Theme.heroFg), lp(-1, -2));
        texts.addView(tv(ctx, sub, 12f, Theme.heroSub), lpm(-1, -2, 0, 4, 0, 0));
        banner.addView(texts, lp(0, -2, 1));
        String gn = "▤".equals(glyph) ? "book" : "sparkle";
        banner.addView(icon(ctx, gn, Theme.primary, 26), lp(dp(30), dp(30)));
        return banner;
    }

    static void add(ViewGroup parent, View child, ViewGroup.LayoutParams p) {
        parent.addView(child, p);
    }
}
