package com.yuez.linuxzs;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.TextView;

abstract class BaseActivity extends Activity {
    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Store.init(this);
        Ui.init(this);
        Theme.apply(this);
        Window w = getWindow();
        // 状态栏 / 导航栏与页面同色；内容不侵入系统栏（安全区统一，非 edge-to-edge）
        w.setStatusBarColor(Theme.bg);
        w.setNavigationBarColor(Theme.navBg);
        if (Build.VERSION.SDK_INT >= 30) w.setDecorFitsSystemWindows(true);
        int flags = w.getDecorView().getSystemUiVisibility();
        if (!Theme.dark) {
            if (Build.VERSION.SDK_INT >= 23)
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 27)
                flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        } else {
            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 27)
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        w.getDecorView().setSystemUiVisibility(flags);
    }

    // AI/终端已有自己的 inset 处理（输入区/键盘），不叠加全局安全区。
    boolean applyBottomSafeInset() { return true; }

    @Override public void setContentView(View view) {
        if (applyBottomSafeInset() && Build.VERSION.SDK_INT >= 30) {
            int left = view.getPaddingLeft(), top = view.getPaddingTop();
            int right = view.getPaddingRight(), bottom = view.getPaddingBottom();
            view.setOnApplyWindowInsetsListener((v, insets) -> {
                int nav = insets.getInsets(
                        WindowInsets.Type.navigationBars()).bottom;
                int gesture = insets.getInsets(
                        WindowInsets.Type.systemGestures()).bottom;
                // 手势条覆盖内容时把根视图底边抬到安全区之上，
                // 滚动卡片最后一行不再被手势条挡住下半截。
                v.setPadding(left, top, right,
                        bottom + Math.max(nav, gesture));
                return insets;
            });
        }
        super.setContentView(view);
    }

    /** 子页顶栏：高 56，页边距 20，返回 40 圆钮，标题占剩余宽度，可选右侧按钮 */
    LinearLayout topBar(String title, String rightText, Runnable rightAction) {
        LinearLayout bar = Ui.hbox(this);
        bar.setBackgroundColor(Theme.bg);
        bar.setPadding(Ui.dp(20), Ui.dp(8), Ui.dp(20), Ui.dp(8));
        bar.setMinimumHeight(Ui.dp(56));
        android.widget.FrameLayout back =
                Ui.iconCircle(this, "chevL", Theme.primary, Theme.primarySoft, 44, Ui.ICON);
        back.setOnClickListener(v -> finish());
        bar.addView(back, Ui.lp(Ui.dp(44), Ui.dp(44)));
        TextView t = Ui.tvb(this, title, 18f, Theme.text);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        bar.addView(t, Ui.lpmw(0, -2, 1, 12, 0, 0, 0));
        if (rightText != null) {
            TextView r = Ui.tvb(this, rightText, 13f, Theme.primary);
            r.setGravity(Gravity.CENTER);
            r.setSingleLine(true);
            r.setPadding(Ui.dp(12), 0, Ui.dp(12), 0);
            Ui.ripple(r, Theme.primarySoft, 20);
            if (rightAction != null) r.setOnClickListener(v -> rightAction.run());
            bar.addView(r, Ui.lpm(-2, Ui.dp(40), 12, 0, 0, 0));
        }
        return bar;
    }

    @Override protected void onResume() {
        super.onResume();
        Dev.onResume(this);
    }

    private int animId(String name) {
        return getResources().getIdentifier(name, "anim", getPackageName());
    }
    private long lastOpenAt;
    private Class<?> lastOpenCls;
    private String lastCmdName;
    void open(Class<?> cls) {
        if (cls == null || isFinishing() || isDestroyed()) return;
        long now = System.currentTimeMillis();
        if (cls == lastOpenCls && now - lastOpenAt < 700) return;
        lastOpenAt = now; lastOpenCls = cls;
        startActivity(new Intent(this, cls));
        overridePendingTransition(animId("fade_slide_in"), animId("fade_out"));
    }
    @Override public void finish() {
        super.finish();
        overridePendingTransition(animId("fade_in"), animId("fade_slide_out"));
    }
    void openCmd(String name) {
        if (name == null || name.trim().isEmpty()
                || isFinishing() || isDestroyed()) return;
        long now = System.currentTimeMillis();
        if (CommandDetailActivity.class == lastOpenCls && now - lastOpenAt < 700
                && name != null && name.equals(lastCmdName)) return;
        lastOpenAt = now; lastOpenCls = CommandDetailActivity.class;
        lastCmdName = name;
        Intent i = new Intent(this, CommandDetailActivity.class);
        i.putExtra("name", name);
        // 详情跳详情（相关/上一条/下一条）：先退出上一个再跳转，不叠栈，
        // 返回直接回来源页（AI 对话/首页），对话不中断
        boolean replace = this instanceof CommandDetailActivity;
        startActivity(i);
        overridePendingTransition(animId("fade_slide_in"), animId("fade_out"));
        if (replace) super.finish();
    }
}
