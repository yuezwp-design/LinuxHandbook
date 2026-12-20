package com.yuez.linuxzs;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Markdown 纯解析层（无 Android 依赖，可 JVM 单测）：动作标记、块切分、表格。
// AiMarkdown 只做 spans/视图渲染；解析口径收口到这里。
final class MdParse {
    private MdParse() {}

    interface CmdExists { boolean exists(String name); }

    static final class Action {
        final String kind; // cmd / term / page
        final String arg;
        Action(String kind, String arg) { this.kind = kind; this.arg = arg; }
    }

    static final class Parsed {
        String clean = "";
        final List<Action> actions = new ArrayList<>();
    }

    // arg 用非贪婪 .+? 而非 [^\[\]]+：term 动作常带 shell 测试括号
    // [[term:test [ -f x ]]]，旧正则匹配不上会把标记原文漏给用户看
    private static final Pattern MARKER =
            Pattern.compile("\\[\\[(cmd|term|page):(.+?)\\]\\]");
    private static final Pattern TRAIL_PUNCT =
            Pattern.compile("[。．.，,；;：:！!？?、]+$");
    private static final Pattern BLANK_RUN = Pattern.compile("\n{3,}");
    private static final Pattern CMD_NAME =
            Pattern.compile("^[A-Za-z0-9._+\\-/\\u4e00-\\u9fff]{1,32}$");

    static boolean validAction(String kind, String arg, CmdExists cmds) {
        if (arg == null) return false;
        arg = arg.trim();
        if ("cmd".equals(kind)) {
            if (arg.isEmpty() || arg.length() > 32) return false;
            if (cmds != null) return cmds.exists(arg);
            return CMD_NAME.matcher(arg).matches();
        }
        if ("page".equals(kind)) {
            return "terminal".equals(arg) || "main".equals(arg);
        }
        if ("term".equals(kind)) {
            if (arg.isEmpty() || arg.length() > 300) return false;
            for (int i = 0; i < arg.length(); i++) {
                char c = arg.charAt(i);
                if (c < 0x20 || c == 0x7f) return false;
            }
            return true;
        }
        return false;
    }

    /** 剥离动作标记并收集校验通过的动作（去重，最多 3 个）。代码块内不解析；
     *  未闭合代码块之后同样不解析（流式中途防误触发）。 */
    static Parsed parseActions(String text, CmdExists cmds) {
        Parsed p = new Parsed();
        if (text == null) return p;
        Set<String> seen = new HashSet<>();
        StringBuilder out = new StringBuilder();
        String[] lines = text.split("\n", -1);
        boolean inCode = false;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            boolean fence = line.trim().startsWith("```");
            if (fence) inCode = !inCode;
            // 围栏行本身不解析标记：闭合围栏行带 [[cmd:..]] 此前会被误触发
            // 快路径：绝大多数行没有标记，不跑正则（长回复逐行 parseActions
            // 此前每行建 Matcher，Bench 实测为主要开销）
            if (!inCode && !fence && line.contains("[[")) {
                Matcher m = MARKER.matcher(line);
                StringBuffer sb = new StringBuffer();
                while (m.find()) {
                    String kind = m.group(1);
                    String arg = m.group(2).trim();
                    if (!"term".equals(kind)) {
                        arg = TRAIL_PUNCT.matcher(arg).replaceAll("").trim();
                    }
                    String key = kind + ":" + arg;
                    if (validAction(kind, arg, cmds) && !seen.contains(key)
                            && p.actions.size() < 3) {
                        seen.add(key);
                        p.actions.add(new Action(kind, arg));
                    }
                    m.appendReplacement(sb, "");
                }
                m.appendTail(sb);
                line = sb.toString();
            }
            out.append(line);
            if (i < lines.length - 1) out.append('\n');
        }
        String joined = out.toString();
        p.clean = (joined.contains("\n\n\n")
                ? BLANK_RUN.matcher(joined).replaceAll("\n\n") : joined).trim();
        return p;
    }

    // Markdown 链接目标校验：只认 http/https 且主机像样，javascript:/
    // file:/intent: 等一律不当链接（渲染层只给通过的加 URLSpan 可点，
    // 其余只显示文字不带下划线假 affordance）
    static boolean validLinkUrl(String url) {
        if (url == null) return false;
        String u = url.trim();
        if (u.length() < 10 || u.length() > 2048) return false;
        String low = u.toLowerCase(java.util.Locale.ROOT);
        if (!low.startsWith("https://") && !low.startsWith("http://")) return false;
        for (int i = 0; i < u.length(); i++) {
            char c = u.charAt(i);
            if (c <= 0x20 || c == 0x7f || c == '"' || c == '<' || c == '>') return false;
        }
        String rest = u.substring(low.indexOf("://") + 3);
        int slash = rest.indexOf('/');
        String hostPort = slash >= 0 ? rest.substring(0, slash) : rest;
        String host = hostPort;
        if (host.startsWith("[")) { // IPv6 字面量 [::1]:8080
            int rb = host.indexOf(']');
            if (rb < 0) return false;
            String port = host.substring(rb + 1);
            if (!port.isEmpty() && !validPort(port)) return false;
            return host.substring(1, rb).contains(":");
        }
        int colon = host.indexOf(':');
        if (colon >= 0) {
            if (!validPort(host.substring(colon))) return false;
            host = host.substring(0, colon);
        }
        if (host.contains("_")) return false; // 下划线主机名非法，不做可点链接
        // userinfo 伪装（example.com@evil.com 实际去 evil）与空标签
        // （a..b/.a.com/a.com.）一律不做可点链接，只显示原文
        if (host.contains("@") || host.startsWith(".")
                || host.endsWith(".") || host.contains("..")) return false;
        return host.equals("localhost") || host.contains(".");
    }

    private static boolean validPort(String colonPort) {
        if (colonPort.length() < 2 || colonPort.length() > 6) return false;
        try {
            int p = Integer.parseInt(colonPort.substring(1));
            return p >= 1 && p <= 65535;
        } catch (NumberFormatException e) { return false; }
    }

    /** 流式渲染前隐藏末尾未闭合的标记残片，避免 [[cmd:ls 闪现。
     *  已闭合的 [[...]] 不动；残片过长（>320）视为正文不隐藏。 */
    static String hidePartialMarker(String text) {
        if (text == null) return "";
        int idx = text.lastIndexOf("[[");
        if (idx >= 0 && text.indexOf("]]", idx) < 0
                && text.length() - idx <= 320) {
            return text.substring(0, idx);
        }
        return text;
    }

    // ---------------- 块切分 ----------------
    static final class Block {
        int type; // 0 文本 1 代码 2 表格 3 分隔线
        String raw = ""; // 文本块原文（渲染层做行内 spans）
        String lang = "", code = "";
        List<List<String>> rows;
        int truncatedRows;
    }

    // 分隔线 ---/***/___：手写判断，避免每行 trim.matches 现编译正则
    static boolean isHr(String t) {
        if (t == null || t.length() < 3) return false;
        char c = t.charAt(0);
        if (c != '-' && c != '*' && c != '_') return false;
        for (int i = 1; i < t.length(); i++) if (t.charAt(i) != c) return false;
        return true;
    }

    static String stripCr(String s) {
        if (s == null) return "";
        return s.endsWith("\r") ? s.substring(0, s.length() - 1) : s;
    }

    static boolean isTableSep(String line) {
        if (line == null) return false;
        String t = line.trim();
        if (!t.contains("-")) return false;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c != '|' && c != ':' && c != '-' && c != ' ' && c != '\t') return false;
        }
        return true;
    }

    static List<String> splitCells(String line) {
        if (line == null) return new ArrayList<>();
        String t = line.trim();
        if (t.startsWith("|")) t = t.substring(1);
        if (t.endsWith("|") && t.length() > 1) t = t.substring(0, t.length() - 1);
        List<String> cells = new ArrayList<>();
        // 列上限 12、单格上限 500 字，防畸形表格撑爆布局；
        // \| 转义竖线不切列，还原为 |
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '\\' && i + 1 < t.length() && t.charAt(i + 1) == '|') {
                cur.append('|'); i++; continue;
            }
            if (c == '|') {
                if (cells.size() >= 12) break;
                cells.add(capCell(cur.toString().trim()));
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        if (cells.size() < 12) cells.add(capCell(cur.toString().trim()));
        return cells;
    }

    // 截断到 max 字且不切碎代理对（标题/引用/按钮文案共用）
    static String cap(String s, int max) {
        if (s == null) return "";
        if (s.length() <= max) return s;
        int cut = max > 0 && Character.isHighSurrogate(s.charAt(max - 1))
                ? max - 1 : max;
        return s.substring(0, cut);
    }

    private static String capCell(String v) {
        if (v.length() <= 500) return v;
        int cut = Character.isHighSurrogate(v.charAt(499)) ? 499 : 500;
        return v.substring(0, cut) + "…";
    }

    static List<Block> parseBlocks(String text) {
        if (text == null) text = "";
        List<Block> out = new ArrayList<>();
        String[] lines = text.split("\n", -1);
        List<String> buf = new ArrayList<>();
        int i = 0;
        while (i < lines.length) {
            String line = stripCr(lines[i]);
            String trim = line.trim();
            if (trim.startsWith("```")) {
                flushBuf(out, buf);
                Block b = new Block(); b.type = 1;
                b.lang = trim.substring(3).trim();
                b.lang = cap(b.lang, 20);
                StringBuilder code = new StringBuilder();
                i++;
                boolean firstCodeLine = true;
                while (i < lines.length
                        && !stripCr(lines[i]).trim().startsWith("```")) {
                    // 用标志位而非 length>0：首行空白时旧写法吞掉换行
                    if (!firstCodeLine) code.append('\n');
                    firstCodeLine = false;
                    code.append(stripCr(lines[i]));
                    i++;
                }
                i++; // 跳过闭合围栏（未闭合时 i 越界自然结束）
                b.code = code.toString();
                out.add(b);
            } else if (isHr(trim)) {
                flushBuf(out, buf);
                Block b = new Block(); b.type = 3; out.add(b);
                i++;
            } else if (trim.startsWith("|") && i + 1 < lines.length
                    && isTableSep(stripCr(lines[i + 1]))) {
                flushBuf(out, buf);
                Block b = new Block(); b.type = 2;
                b.rows = new ArrayList<>();
                b.rows.add(splitCells(line));
                i += 2;
                while (i < lines.length
                        && stripCr(lines[i]).trim().startsWith("|")) {
                    if (b.rows.size() <= 100) {
                        b.rows.add(splitCells(stripCr(lines[i])));
                    } else {
                        b.truncatedRows++;
                    }
                    i++;
                }
                out.add(b);
            } else {
                buf.add(line);
                i++;
            }
        }
        flushBuf(out, buf);
        return out;
    }

    private static void flushBuf(List<Block> out, List<String> buf) {
        if (buf.isEmpty()) return;
        StringBuilder joined = new StringBuilder();
        for (String l : buf) {
            if (joined.length() > 0) joined.append('\n');
            joined.append(l);
        }
        buf.clear();
        String s = joined.toString().trim();
        if (s.isEmpty()) return;
        Block b = new Block(); b.type = 0; b.raw = s;
        out.add(b);
    }
}
