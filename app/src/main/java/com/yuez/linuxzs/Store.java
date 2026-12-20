package com.yuez.linuxzs;

import android.content.Context;
import android.content.SharedPreferences;

// 本地存储：纯本地版无账号/同步，只存主题与本地状态。
// 旧版登录态（auth_token/auth_user）首次启动清理，收藏/已掌握/最近/AI 历史保留。
final class Store {
    private Store() {}
    private static SharedPreferences sp;
    private static Context appCtx;

    static void init(Context ctx) {
        if (sp == null) {
            appCtx = ctx.getApplicationContext();
            sp = appCtx.getSharedPreferences("linux_handbook_java", Context.MODE_PRIVATE);
            if (sp.contains("auth_token") || sp.contains("auth_user")
                    || sp.contains("announcement_read_version")) {
                sp.edit().remove("auth_token").remove("auth_user")
                        .remove("announcement_read_version").apply();
            }
        }
    }
    static SharedPreferences sp() { return sp; }
    static Context ctx() { return appCtx; }

    // 主题：light / dark / auto
    // 搜索历史：最近 8 条，\u0001 分隔
    static java.util.List<String> searchHistory() {
        return Hist.parseSearchHistory(sp.getString("search_history", ""));
    }
    static void addSearchHistory(String q) {
        if (Hist.sanitizeQuery(q).isEmpty()) return;
        java.util.List<String> h = Hist.pushSearch(searchHistory(), q);
        sp.edit().putString("search_history", Hist.serializeSearchHistory(h)).apply();
    }
    static void clearSearchHistory() {
        sp.edit().remove("search_history").apply();
    }

    static String themeMode() {
        String m = sp.getString("theme_mode", "light");
        // 脏值回退浅色，防 Theme/modeLabel/nextMode 口径不一致
        return "dark".equals(m) || "auto".equals(m) ? m : "light";
    }
    static void setThemeMode(String m) {
        String v = "dark".equals(m) || "auto".equals(m) ? m : "light";
        sp.edit().putString("theme_mode", v).apply();
    }
}
