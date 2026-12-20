package com.yuez.linuxzs;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

// 命令库（assets 本地内置 229 条）+ 收藏/已掌握/最近（纯本地）
final class Data {
    private Data() {}

    static final List<Cmd> COMMANDS = new ArrayList<>();
    static final Map<String, Cmd> BY_NAME = new HashMap<>();
    static final List<String> CATS = new ArrayList<>();
    static final Map<String, Integer> CAT_COUNT = new HashMap<>();
    static boolean loaded = false;
    static boolean loading = false;
    static String version = "";

    static final Set<String> FAV = new HashSet<>();
    static final Set<String> LEARNED = new HashSet<>();
    static final List<String> RECENT = new ArrayList<>();

    interface Done { void onDone(boolean ok, String msg); }
    private static final List<Done> waiters = new ArrayList<>();

    /** 进程被杀后从详情/分类恢复时确保命令库已加载（同步解析 assets） */
    static void ensureLoaded() { if (!loaded) loadCommands(null); }

    static void loadCommands(Done done) {
        if (loaded) { if (done != null) done.onDone(true, ""); return; }
        if (done != null) waiters.add(done);
        if (loading) return;
        loading = true;
        // 纯本地：assets/data/commands.json 同步解析（约 240KB，主线程可接受；
        // 首次在启动页完成，之后全程内存）
        boolean good = false;
        try {
            JSONArray arr = LocalData.commands(Store.ctx());
            if (arr.length() > 0) {
                fill(arr);
                LocalData.releaseCommandsCache();
                version = "local-" + arr.length();
                loaded = true;
                good = true;
            }
        } catch (Exception ignored) {}
        loading = false;
        List<Done> ws = new ArrayList<>(waiters);
        waiters.clear();
        for (Done w : ws) w.onDone(good, good ? "" : "本地命令库加载失败");
    }

    private static void fill(JSONArray arr) {
        COMMANDS.clear(); BY_NAME.clear(); CATS.clear(); CAT_COUNT.clear();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Cmd c = Cmd.fromJson(o, i);
            // 空名/重名条目跳过：BY_NAME 覆盖会让详情跳错、分类计数虚高
            if (c.name == null || c.name.trim().isEmpty()
                    || BY_NAME.containsKey(c.name)) continue;
            COMMANDS.add(c);
            BY_NAME.put(c.name, c);
            Integer n = CAT_COUNT.get(c.cat);
            CAT_COUNT.put(c.cat, n == null ? 1 : n + 1);
        }
        CATS.addAll(CAT_COUNT.keySet());
        Collections.sort(CATS, (a, b) -> {
            int ra = SortKey.catRank(a), rb = SortKey.catRank(b);
            return ra != rb ? ra - rb : a.compareTo(b);
        });
        Collections.sort(COMMANDS, (a, b) -> SortKey.compareCmd(
                a.cat, a.level, a.order, b.cat, b.level, b.order));
        loadLocalSets();
    }

    // ---------- 本地状态 ----------
    static void loadLocalSets() {
        SharedPreferences sp = Store.sp();
        FAV.clear(); LEARNED.clear();
        for (Cmd c : COMMANDS) {
            if (sp.getBoolean("F:" + c.name, false)) FAV.add(c.name);
            if (sp.getBoolean("L:" + c.name, false)) LEARNED.add(c.name);
        }
        RECENT.clear();
        try {
            JSONArray a = new JSONArray(sp.getString("recent", "[]"));
            for (int i = 0; i < a.length() && RECENT.size() < Hist.RECENT_MAX; i++) {
                String s = a.optString(i, "");
                // 去重 + 只留命令库里还存在的（旧数据/改名残留不占位）
                if (!s.isEmpty() && BY_NAME.containsKey(s) && !RECENT.contains(s)) {
                    RECENT.add(s);
                }
            }
        } catch (Exception ignored) {}
    }

    static boolean isFav(String name) {
        return name != null && FAV.contains(name.trim());
    }
    static boolean isLearned(String name) {
        return name != null && LEARNED.contains(name.trim());
    }

    static void setFav(String name, boolean v) {
        if (name == null || name.trim().isEmpty()) return;
        name = name.trim();
        // 不存在的命令不落盘，防脏调用在偏好里堆 F:/L: 残留键
        if (v && !BY_NAME.isEmpty() && !BY_NAME.containsKey(name)) return;
        if (v) FAV.add(name); else FAV.remove(name);
        SharedPreferences.Editor e = Store.sp().edit();
        if (v) e.putBoolean("F:" + name, true); else e.remove("F:" + name);
        e.apply();
    }
    static void setLearned(String name, boolean v) {
        if (name == null || name.trim().isEmpty()) return;
        name = name.trim();
        if (v && !BY_NAME.isEmpty() && !BY_NAME.containsKey(name)) return;
        if (v) LEARNED.add(name); else LEARNED.remove(name);
        SharedPreferences.Editor e = Store.sp().edit();
        if (v) e.putBoolean("L:" + name, true); else e.remove("L:" + name);
        e.apply();
    }
    static void pushRecent(String name) {
        if (name == null || name.trim().isEmpty()) return;
        name = name.trim(); // 带空白的名字此前过不了 BY_NAME 校验被静默丢
        if (!BY_NAME.isEmpty() && !BY_NAME.containsKey(name)) return;
        java.util.List<String> next = Hist.pushRecent(RECENT, name);
        RECENT.clear();
        RECENT.addAll(next);
        Store.sp().edit().putString("recent", new JSONArray(RECENT).toString()).apply();
    }

}
