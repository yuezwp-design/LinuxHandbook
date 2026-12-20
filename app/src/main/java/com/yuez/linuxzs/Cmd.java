package com.yuez.linuxzs;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

final class Cmd {
    String name = "", alias = "", cat = "其他", level = "进阶";
    String desc = "", usage = "", ex = "", tip = "", warn = "", scene = "";
    String term = "ok", termNote = "";
    final List<String[]> syn = new ArrayList<>(); // {选项, 说明}
    final List<String> rel = new ArrayList<>();
    int order;
    // 搜索缓存：fromJson 时预计算，逐字输入不再每条重拼 haystack/转小写/切别名
    String nameLower = "", aliasLower = "", haystackCache = "";
    String[] aliasParts = new String[0];

    static Cmd fromJson(JSONObject o, int order) {
        Cmd c = new Cmd();
        c.order = order;
        c.name = o.optString("name", "?").trim();
        c.alias = o.optString("alias", "").trim();
        c.cat = o.optString("cat", "其他").trim();
        if (c.cat.isEmpty()) c.cat = "其他";
        c.level = o.optString("level", "进阶").trim();
        c.desc = o.optString("desc", "");
        c.usage = o.optString("usage", "");
        c.ex = o.optString("ex", "");
        c.tip = o.optString("tip", "");
        c.warn = o.optString("warn", "");
        c.scene = o.optString("scene", "");
        c.term = o.optString("term", "ok").trim();
        c.termNote = o.optString("termNote", o.optString("term_note", ""));
        // 数据把 vi/vim 标成不可用；终端实际有 busybox vi 且 vim->vi，
        // App 内映射兜底，避免详情误导。基本编辑可用，高级 vim 功能受限。
        if ("vi/vim".equals(c.name) || "vim".equals(c.name) || "vi".equals(c.name)) {
            c.term = "part";
            c.termNote = "终端可用 busybox vi（vim 已别名到 vi），基本编辑可用；插件、分屏、:set 等高级功能不可用";
        }
        JSONArray syn = o.optJSONArray("syn");
        if (syn != null) {
            for (int i = 0; i < syn.length(); i++) {
                JSONObject s = syn.optJSONObject(i);
                if (s != null) {
                    String opt = s.optString("o", s.optString("opt", s.optString("flag", "")));
                    String d = s.optString("d", s.optString("desc", ""));
                    if (!opt.isEmpty() || !d.isEmpty()) c.syn.add(new String[]{opt, d});
                } else {
                    String s2 = syn.optString(i, "");
                    if (!s2.isEmpty()) c.syn.add(new String[]{s2, ""});
                }
            }
        }
        c.nameLower = c.name.toLowerCase(Locale.ROOT);
        c.aliasLower = c.alias.toLowerCase(Locale.ROOT);
        // 空别名 split 会得到 [""]，精确别名比较时徒增一次无意义命中检查
        c.aliasParts = c.aliasLower.isEmpty() ? new String[0]
                : c.aliasLower.split("[,，/\\s]+");
        JSONArray rel = o.optJSONArray("rel");
        if (rel != null) {
            for (int i = 0; i < rel.length(); i++) {
                String r = rel.optString(i, "").trim();
                // 去重 + 不指向自己：相关命令 chip 双份/点自己没意义
                if (!r.isEmpty() && !r.equals(c.name) && !c.rel.contains(r)) {
                    c.rel.add(r);
                }
            }
        }
        return c;
    }

    // syn 条目类型：数据里混排选项/子命令/按键/参数占位/格式表达式，
    // 详情页标注类型，学习者不用猜 "-l" 和 "status"、"Ctrl+O" 的区别
    static String synType(String cmdName, String o) {
        if (o == null || o.isEmpty()) return "要点";
        if (o.startsWith("-")) return "选项";
        if (o.startsWith("Ctrl+") || o.startsWith("Alt+") || o.equals("Esc")
                || o.equals("Enter") || o.equals("Tab") || o.equals("空格")
                || isFKey(o)) return "按键";
        if (o.startsWith("（") || (hasCjk(o)
                && !o.contains("=") && !o.contains("/"))) return "参数";
        if (o.contains(" ")) return "用法";
        if (isWord(o)) {
            // 必须精确匹配命令名：旧写法 contains(cmdName) 会把 es/to/im
            // 这类子串误判成 less/top/vim 的按键语境，cmdName 为 null 还会 NPE
            if (o.length() == 1 && isKeyContext(cmdName)) return "按键";
            return "子命令";
        }
        return "格式";
    }
    private static boolean isKeyContext(String cmdName) {
        if (cmdName == null) return false;
        switch (cmdName) {
            case "less": case "more": case "top": case "htop": case "fdisk":
            case "man": case "vim": case "nvim": case "vi/vim": case "vi":
            case "watch":
                return true;
            default:
                return false;
        }
    }
    private static boolean isFKey(String o) {
        if (o.length() < 2 || o.length() > 3 || o.charAt(0) != 'F') return false;
        for (int i = 1; i < o.length(); i++)
            if (!Character.isDigit(o.charAt(i))) return false;
        int n = Integer.parseInt(o.substring(1));
        return n >= 1 && n <= 12;
    }
    private static boolean hasCjk(String o) {
        for (int i = 0; i < o.length(); i++) {
            char c = o.charAt(i);
            if (c >= '\u4e00' && c <= '\u9fff') return true;
        }
        return false;
    }
    private static boolean isWord(String o) {
        char c0 = o.charAt(0);
        if (!((c0 >= 'A' && c0 <= 'Z') || (c0 >= 'a' && c0 <= 'z'))) return false;
        for (int i = 1; i < o.length(); i++) {
            char c = o.charAt(i);
            if (!((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9') || c == '_' || c == '-')) return false;
        }
        return true;
    }

    // 搜索排序：精确名 > 别名精确 > 名前缀 > 名包含 > 别名包含 > 正文包含，
    // 避免搜 git 时正文含 git 的条目排在 git 本条前面。
    int searchScore(String q) {
        if (q == null || q.isEmpty()) return 9;
        if (q.contains(" ")) {
            int best = 9;
            for (String tok : q.split(" ")) {
                if (!tok.isEmpty()) best = Math.min(best, searchScore(tok));
            }
            return best;
        }
        if (nameLower.equals(q)) return 0;
        for (String part : aliasParts) if (part.equals(q)) return 1;
        if (nameLower.startsWith(q)) return 2;
        if (nameLower.contains(q)) return 3;
        if (aliasLower.contains(q)) return 4;
        return 5;
    }

    // 查询归一：全角转半角（中文输入法误打 ｌｓ／－ｌ）、小写、空白收拢。
    // 首页/分类等处搜索共用，防口径漂移。
    static String normalizeQuery(String q) {
        if (q == null) return "";
        StringBuilder sb = new StringBuilder(q.length());
        for (int i = 0; i < q.length(); i++) {
            char c = q.charAt(i);
            if (c == '\u3000') c = ' ';
            else if (c >= '\uff01' && c <= '\uff5e') c = (char) (c - 0xfee0);
            sb.append(c);
        }
        // Locale.ROOT：土耳其语等 locale 下 I->ı 会让搜 IP/IF 失效；
        // 空白收拢手写，避免逐字输入每键编译正则
        String t = sb.toString().toLowerCase(Locale.ROOT);
        StringBuilder out = new StringBuilder(t.length());
        boolean pendingSpace = false;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c <= ' ' || c == '\u00a0' || c == 0x7f || (c >= 0x80 && c <= 0x9f)) {
                pendingSpace = out.length() > 0;
            } else {
                if (pendingSpace) { out.append(' '); pendingSpace = false; }
                out.append(c);
            }
        }
        return out.toString();
    }

    // 多词 AND 匹配：空格分词，每词都须在 haystack 出现（"压缩 tar"、
    // "ls 长格式" 这类组合此前按整串匹配必然搜不到）。单词与旧行为一致。
    boolean matchesQuery(String normalizedQ) {
        if (normalizedQ == null || normalizedQ.isEmpty()) return true;
        return matchesTokens(normalizedQ.split(" "));
    }

    // 词表版：列表过滤时查询只 split 一次，229 条共用（逐字输入热路径）
    boolean matchesTokens(String[] tokens) {
        if (tokens == null || tokens.length == 0) return true;
        String h = haystack();
        for (String tok : tokens) {
            if (!tok.isEmpty() && !h.contains(tok)) return false;
        }
        return true;
    }

    static String[] queryTokens(String normalizedQ) {
        if (normalizedQ == null || normalizedQ.isEmpty()) return new String[0];
        return normalizedQ.split(" ");
    }

    String haystack() {
        if (!haystackCache.isEmpty()) return haystackCache;
        StringBuilder sb = new StringBuilder();
        sb.append(name).append(' ').append(alias).append(' ').append(cat).append(' ').append(level)
                .append(' ').append(desc).append(' ').append(usage).append(' ')
                .append(ex).append(' ').append(tip).append(' ').append(scene)
                .append(' ').append(warn).append(' ').append(termNote);
        for (String[] s : syn) sb.append(' ').append(s[0]).append(' ').append(s[1]);
        haystackCache = sb.toString().toLowerCase(Locale.ROOT);
        return haystackCache;
    }
}
