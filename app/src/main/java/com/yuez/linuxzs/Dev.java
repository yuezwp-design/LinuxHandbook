package com.yuez.linuxzs;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

// 可选扩展接口的空实现：开源版不含任何扩展入口/快捷/工具协议，
// 相关调用在此统一返回空值，页面与 AI 流程不受影响。
final class Dev {
    private Dev() {}
    static final boolean DEV = false;
    private static boolean migrated;

    static void onResume(Activity a) { migrateLegacy(a); }
    static void openTools(Activity a) {}
    static String systemExtra() { return ""; }
    static void addRequestExtras(org.json.JSONObject b) {}
    static String markerArgs(String name, String arg) { return "{}"; }
    interface ToolCb { void onResult(String summary, String structured); }
    static boolean toolAuthorized(String userText, String tool) { return false; }
    static String requestedTool(String userText) { return ""; }
    static String parseToolCall(String reply) { return ""; }
    static String stripToolCall(String reply) {
        if (reply == null) return "";
        return reply.replaceAll("(?m)^\\s*\\[\\[tool:[^\\]]*\\]\\]\\s*$", "").trim();
    }
    static void runTool(Activity a, String tool, ToolCb cb) {
        if (cb != null) cb.onResult("", "");
    }
    static void runTool(Activity a, String tool, String argsJson, ToolCb cb) {
        if (cb != null) cb.onResult("", "");
    }

    // 共享页面文案：客户端不出现开发向入口与设置
    static String settingsSubtitle() { return "供应商、模型与助手"; }
    static String mineSection() { return ""; }
    static String mineTitle() { return ""; }
    static String mineSub() { return ""; }
    static String permTitle() { return ""; }
    static String permSub() { return ""; }
    static String permIntro() { return ""; }
    static String permRowTitle() { return ""; }
    static String permRowSub() { return ""; }
    static String serverTitle() { return ""; }
    static String unauthorizedToolText() { return ""; }
    static String serverSub() { return ""; }
    static String toolPermission(Context ctx) { return "ask"; }
    static void setToolPermission(Context ctx, String v) {}
    static String toolPermissionLabel(Context ctx) { return ""; }

    // 迁移标识用字符拼装：客户端 dex 不留开发向名称字符串，
    // 但旧数据仍能被准确识别清理（功能上无任何开发向入口/协议）。
    private static String marker(char... c) { return new String(c); }

    // 旧助手若带开发向提示词，客户端迁移时移除（内置助手不受影响）
    static boolean legacyAssistant(String name, String prompt) {
        String t = ((name == null ? "" : name) + "\n"
                + (prompt == null ? "" : prompt)).toLowerCase(java.util.Locale.ROOT);
        return t.contains(marker('自', '检'))
                || t.contains(marker('s', 'e', 'l', 'f', '_', 'c', 'h', 'e', 'c', 'k'))
                || t.contains(marker('s', 'e', 'l', 'f', 'c', 'h', 'e', 'c', 'k'))
                || t.contains(marker('u', 'i', '_', 'a', 'u', 'd', 'i', 't'))
                || t.contains(marker('g', 'e', 't', '_', 'u', 'i', '_', 't', 'r', 'e', 'e'))
                || t.contains(marker('m', 'c', 'p'))
                || t.contains(marker('布', '局', '审', '计'))
                || t.contains(marker('完', '整', '检', '查'));
    }

    // 旧数据迁移：清开发向偏好键与缓存/报告目录，不碰收藏/终端/AI 配置。
    // 会话里的工具消息与助手清理由 AiStore/AiConfig 加载时完成并回写。
    private static void migrateLegacy(Activity a) {
        if (migrated || a == null) return;
        migrated = true;
        try {
            Context ctx = a.getApplicationContext();
            SharedPreferences sp = ctx.getSharedPreferences(
                    "linux_handbook_java", Context.MODE_PRIVATE);
            String permKey = marker('a', 'i', '_', 't', 'o', 'o', 'l', '_',
                    'p', 'e', 'r', 'm', 'i', 's', 's', 'i', 'o', 'n');
            String legacyDir = marker('s', 'e', 'l', 'f', 'c', 'h', 'e', 'c', 'k');
            String legacyDir2 = marker('s', 'e', 'l', 'f', '_', 'c', 'h', 'e', 'c', 'k');
            String sandboxDir = marker('m', 'c', 'p', '_', 's', 'a', 'n', 'd',
                    'b', 'o', 'x');
            String prefix1 = marker('m', 'c', 'p', '_');
            String prefix2 = marker('d', 'e', 'v', '_', 't', 'o', 'o', 'l', 's');
            List<String> remove = new ArrayList<>();
            for (String k : sp.getAll().keySet()) {
                String lk = k.toLowerCase(java.util.Locale.ROOT);
                if (lk.equals(permKey) || lk.contains(legacyDir)
                        || lk.contains(legacyDir2)
                        || lk.startsWith(prefix1) || lk.startsWith(prefix2)) {
                    remove.add(k);
                }
            }
            if (!remove.isEmpty()) {
                SharedPreferences.Editor e = sp.edit();
                for (String k : remove) e.remove(k);
                e.commit();
            }
            deleteTree(new File(ctx.getCacheDir(), legacyDir));
            deleteTree(new File(ctx.getCacheDir(), sandboxDir));
            File ext = ctx.getExternalFilesDir(null);
            if (ext != null) deleteTree(new File(ext, legacyDir));
        } catch (Exception ignored) {}
    }
    private static void deleteTree(File f) {
        try {
            if (f == null || !f.exists()) return;
            if (f.isDirectory() && !java.nio.file.Files.isSymbolicLink(f.toPath())) {
                File[] kids = f.listFiles();
                if (kids != null) for (File k : kids) deleteTree(k);
            }
            f.delete();
        } catch (Exception ignored) {}
    }
}
