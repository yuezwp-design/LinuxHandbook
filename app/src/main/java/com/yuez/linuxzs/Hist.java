package com.yuez.linuxzs;

import java.util.ArrayList;
import java.util.List;

// 搜索历史/最近浏览纯逻辑（无 Android 依赖，JVM 单测覆盖）。
// 搜索历史以 \u0001 分隔落 SharedPreferences：查询里若混入该分隔符或
// 控制字符（粘贴带入），旧实现会把一条历史拆成多条假记录；超长粘贴
// 还会把整段文本塞进偏好文件。统一在这里清洗/封顶/去重。
final class Hist {
    private Hist() {}

    static final int SEARCH_MAX = 8;
    static final int SEARCH_LEN_MAX = 64;
    static final int RECENT_MAX = 10;
    private static final String SEP = "\u0001";

    // 清洗一条查询：去控制字符（含分隔符）、收拢空白、封顶长度。
    // 清洗后不足 2 字返回空串（不入历史，与旧口径一致）。
    static String sanitizeQuery(String q) {
        if (q == null) return "";
        StringBuilder sb = new StringBuilder(Math.min(q.length(), SEARCH_LEN_MAX));
        boolean pendingSpace = false;
        for (int i = 0; i < q.length() && sb.length() < SEARCH_LEN_MAX; i++) {
            char c = q.charAt(i);
            if (c <= 0x20 || c == 0x7f || (c >= 0x80 && c <= 0x9f)) { // C1 控制符一并收拢
                pendingSpace = sb.length() > 0;
            } else {
                if (pendingSpace) { sb.append(' '); pendingSpace = false; }
                if (sb.length() < SEARCH_LEN_MAX) sb.append(c);
            }
        }
        String out = sb.toString().trim();
        // 64 字封顶不切碎代理对（emoji 查询尾部变替换符）
        if (!out.isEmpty()
                && Character.isHighSurrogate(out.charAt(out.length() - 1))) {
            out = out.substring(0, out.length() - 1).trim();
        }
        return out.length() < 2 ? "" : out;
    }

    static List<String> parseSearchHistory(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String part : raw.split(SEP, -1)) {
            String q = sanitizeQuery(part);
            if (!q.isEmpty() && !out.contains(q)) out.add(q);
            if (out.size() >= SEARCH_MAX) break;
        }
        return out;
    }

    static String serializeSearchHistory(List<String> history) {
        if (history == null || history.isEmpty()) return "";
        List<String> clean = new ArrayList<>();
        for (String h : history) {
            String q = sanitizeQuery(h);
            if (!q.isEmpty() && !clean.contains(q)) clean.add(q);
            if (clean.size() >= SEARCH_MAX) break;
        }
        return String.join(SEP, clean);
    }

    // 新查询置顶、去重、封顶；返回新列表（不改入参）
    static List<String> pushSearch(List<String> history, String query) {
        List<String> out = new ArrayList<>();
        String q = sanitizeQuery(query);
        if (!q.isEmpty()) out.add(q);
        if (history != null) {
            for (String h : history) {
                String s = sanitizeQuery(h);
                if (!s.isEmpty() && !out.contains(s)) out.add(s);
                if (out.size() >= SEARCH_MAX) break;
            }
        }
        return out;
    }

    // 最近浏览：置顶去重封顶；name 为空原样返回清洗后的旧列表
    static List<String> pushRecent(List<String> recent, String name) {
        List<String> out = new ArrayList<>();
        // 命令名最长 15 字，脏存档超长名截断防撑爆最近浏览行
        if (name != null && !name.trim().isEmpty()) {
            String n = name.trim();
            out.add(n.length() > 32 ? n.substring(0, 32) : n);
        }
        if (recent != null) {
            for (String r : recent) {
                if (r == null) continue;
                String s = r.trim();
                if (!s.isEmpty() && !out.contains(s)) out.add(s);
                if (out.size() >= RECENT_MAX) break;
            }
        }
        return out;
    }
}
