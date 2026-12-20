package com.yuez.linuxzs;

import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.text.method.LinkMovementMethod;
import android.text.style.URLSpan;
import android.text.style.UnderlineSpan;
import android.view.Gravity;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// 纯 Java Markdown 渲染（TextView spans，无第三方库）+ 动作标记解析。
// 支持：标题 / 加粗 / 斜体 / 删除线 / 行内代码 / 链接文字 / 列表 / 引用 /
// 分隔线 / 代码块（可复制）/ 表格（简化网格，列多时逐行展开）。
// 动作标记 [[cmd:命令名]] [[term:完整命令]] [[page:terminal|main]]：
// 校验后生成跳转按钮，标记从正文剥离；代码块内的标记不解析。
final class AiMarkdown {
    private AiMarkdown() {}

    static final class Action {
        final String kind; // cmd / term / page
        final String arg;
        Action(String kind, String arg) { this.kind = kind; this.arg = arg; }
        String label() {
            if ("cmd".equals(kind)) return "打开 " + arg + " 详情";
            if ("term".equals(kind)) {
                String s = arg.length() > 28 ? MdParse.cap(arg, 28) + "…" : arg;
                return "在终端预填 " + s;
            }
            return "terminal".equals(arg) ? "打开终端" : "回主页";
        }
    }

    static final class Parsed {
        String clean = "";
        final List<Action> actions = new ArrayList<>();
    }

    // 解析口径在 MdParse（纯逻辑可单测）；这里只注入命令库校验
    static Parsed parseActions(String text) {
        MdParse.Parsed mp = MdParse.parseActions(text,
                Data.loaded ? name -> Data.BY_NAME.containsKey(name) : null);
        Parsed p = new Parsed();
        p.clean = mp.clean;
        for (MdParse.Action a : mp.actions) p.actions.add(new Action(a.kind, a.arg));
        return p;
    }

    static String hidePartialMarker(String text) {
        return MdParse.hidePartialMarker(text);
    }


    // ---------------- 块级渲染（带解析缓存） ----------------
    // 长会话卡顿主因是每次进页/上滑都全量重解析 Markdown。解析结果
    // （块结构 + 行内 spans）按文本缓存 LRU 128，主题切换自动失效
    // （key 带深浅色）；视图本身不缓存（不能跨父容器复用），只做轻量组装。
    // prewarm 可在后台线程预解析更早的消息，上滑加载时直接命中缓存。
    static final class Block {
        int type; // 0 文本 1 代码 2 表格 3 分隔线
        CharSequence text;
        String lang = "", code = "";
        List<List<String>> rows;
        List<List<CharSequence>> cells;
        int truncatedRows; // 超过上限未渲染的数据行数
    }
    private static final java.util.LinkedHashMap<String, Object[]> CACHE =
            new java.util.LinkedHashMap<String, Object[]>(64, 0.75f, true) {
                @Override protected boolean removeEldestEntry(
                        java.util.Map.Entry<String, Object[]> e) {
                    return size() > 128;
                }
            };
    private static String cacheKey(String text) {
        return (Theme.dark ? "d" : "l") + text.length() + ":" + text.hashCode();
    }
    @SuppressWarnings("unchecked")
    static List<Block> blocksOf(String text) {
        if (text == null) text = "";
        String key = cacheKey(text);
        synchronized (CACHE) {
            Object[] hit = CACHE.get(key);
            if (hit != null && text.equals(hit[0])) return (List<Block>) hit[1];
        }
        List<Block> blocks = parseBlocks(text);
        synchronized (CACHE) {
            CACHE.put(key, new Object[]{text, blocks});
            // 内存封顶：条数 128 之外再限总字符 2M（单条可达 200K，
            // 只限条数时最坏缓存 25M 字符），超限从最旧淘汰
            int total = 0;
            for (Object[] v : CACHE.values()) total += ((String) v[0]).length();
            java.util.Iterator<String> it = CACHE.keySet().iterator();
            while (total > 2_000_000 && CACHE.size() > 1 && it.hasNext()) {
                String k = it.next();
                if (k.equals(key)) continue;
                total -= ((String) CACHE.get(k)[0]).length();
                it.remove();
            }
        }
        return blocks;
    }
    /** 后台预解析（不碰视图），供长会话上滑加载前预热。 */
    static void prewarm(String text) {
        try { blocksOf(text == null ? "" : text); } catch (Exception ignored) {}
    }

    private static List<Block> parseBlocks(String text) {
        List<Block> out = new ArrayList<>();
        for (MdParse.Block mb : MdParse.parseBlocks(text)) {
            Block b = new Block();
            b.type = mb.type; b.lang = mb.lang; b.code = mb.code;
            b.rows = mb.rows; b.truncatedRows = mb.truncatedRows;
            if (mb.type == 0) b.text = renderInline(mb.raw);
            if (mb.type == 2) {
                b.cells = new ArrayList<>();
                for (List<String> row : mb.rows) {
                    List<CharSequence> cr = new ArrayList<>();
                    for (String c : row) cr.add(renderInline(c));
                    b.cells.add(cr);
                }
            }
            out.add(b);
        }
        return out;
    }


    // 流式增量渲染状态：上一帧块列表，未变前缀块的视图原样保留，
    // 只重建第一个变化块之后的部分；且不走 blocksOf 缓存，
    // 流式中间快照不再污染 LRU 把历史消息的解析挤出去。
    static final class StreamState {
        List<Block> blocks;
        boolean dark;
    }

    private static boolean sameBlock(Block a, Block b) {
        if (a.type != b.type) return false;
        if (a.type == 1) return a.lang.equals(b.lang) && a.code.equals(b.code);
        if (a.type == 2) return String.valueOf(a.rows).equals(String.valueOf(b.rows))
                && a.truncatedRows == b.truncatedRows;
        if (a.type == 3) return true;
        return String.valueOf(a.text).equals(String.valueOf(b.text));
    }

    static void renderStream(Context ctx, LinearLayout parent, String text,
                             StreamState st) {
        List<Block> blocks = parseBlocks(text == null ? "" : text);
        int keep = 0;
        if (st.blocks != null && st.dark == Theme.dark
                && parent.getChildCount() == st.blocks.size()) {
            while (keep < Math.min(st.blocks.size(), blocks.size())
                    && sameBlock(st.blocks.get(keep), blocks.get(keep))) keep++;
        }
        while (parent.getChildCount() > keep) {
            parent.removeViewAt(parent.getChildCount() - 1);
        }
        for (int i = keep; i < blocks.size(); i++) addBlock(ctx, parent, blocks.get(i));
        if (parent.getChildCount() == 0) {
            parent.addView(Ui.tv(ctx, "…", 15f, Theme.hint), Ui.lp(-1, -2));
            st.blocks = null; // 占位视图不是块视图，下帧全量
        } else {
            st.blocks = blocks;
        }
        st.dark = Theme.dark;
    }

    static void render(Context ctx, LinearLayout parent, String text) {
        parent.removeAllViews();
        for (Block b : blocksOf(text)) addBlock(ctx, parent, b);
        if (parent.getChildCount() == 0) {
            parent.addView(Ui.tv(ctx, "…", 15f, Theme.hint), Ui.lp(-1, -2));
        }
    }

    private static void addBlock(Context ctx, LinearLayout parent, Block b) {
        {
            if (b.type == 1) {
                parent.addView(codeBlock(ctx, b.lang, b.code),
                        Ui.lpm(-1, -2, 0, 8, 0, 8));
            } else if (b.type == 3) {
                parent.addView(Ui.divider(ctx),
                        Ui.lpm(-1, Math.max(1, Ui.dp(0.7f)), 0, 12, 0, 12));
            } else if (b.type == 2) {
                parent.addView(tableBlock(ctx, b), Ui.lpm(-1, -2, 0, 8, 0, 8));
            } else {
                TextView t = Ui.tv(ctx, "", 15f, Theme.text);
                Ui.lineHeight(t, 1.55f);
                t.setText(b.text);
                // 长按走消息菜单（复制/选择文本/引用），原生选区只留代码块
                t.setTextIsSelectable(false);
                t.setMovementMethod(LinkMovementMethod.getInstance());
                parent.addView(t, Ui.lp(-1, -2));
            }
        }
    }

    private static String stripCr(String s) { return MdParse.stripCr(s); }

    private static LinearLayout codeBlock(Context ctx, String lang, String code) {
        LinearLayout card = Ui.vbox(ctx);
        card.setTag("keepSelectable");
        card.setBackground(Ui.round(Theme.codeBg, 10));
        card.setPadding(Ui.dp(14), Ui.dp(9), Ui.dp(10), Ui.dp(12));
        LinearLayout head = Ui.hbox(ctx);
        head.addView(Ui.mono(ctx, lang.isEmpty() ? "code" : lang, 12f,
                Theme.codeKey, true), Ui.lp(0, -2, 1));
        TextView copy = Ui.tvb(ctx, "复制", 11.5f, Theme.codeKey);
        copy.setGravity(android.view.Gravity.CENTER);
        copy.setMinHeight(Ui.dp(40));
        copy.setMinWidth(Ui.dp(44));
        copy.setPadding(Ui.dp(10), Ui.dp(4), Ui.dp(6), Ui.dp(4));
        final String codeText = code;
        copy.setOnClickListener(v -> Ui.copy(ctx, codeText, "代码已复制"));
        head.addView(copy, Ui.lp(-2, -2));
        card.addView(head, Ui.lp(-1, -2));
        HorizontalScrollView hs = new HorizontalScrollView(ctx);
        hs.setHorizontalScrollBarEnabled(false);
        TextView body = Ui.mono(ctx, code, 13f, Theme.codeFg, false);
        Ui.lineHeight(body, 1.5f);
        body.setTextIsSelectable(true);
        body.setHighlightColor(0x8C2470E0);
        body.setPadding(0, Ui.dp(6), Ui.dp(8), 0);
        hs.addView(body, Ui.lp(-2, -2));
        card.addView(hs, Ui.lp(-1, -2));
        return card;
    }

    private static LinearLayout tableBlock(Context ctx, Block blk) {
        List<List<String>> rows = blk.rows;
        LinearLayout box = Ui.vbox(ctx);
        Ui.cardBg(box, 10);
        box.setPadding(Ui.dp(14), Ui.dp(4), Ui.dp(14), Ui.dp(4));
        int cols = 0;
        for (List<String> r : rows) cols = Math.max(cols, r.size());
        if (cols <= 4) {
            for (int ri = 0; ri < rows.size(); ri++) {
                LinearLayout row = Ui.hbox(ctx);
                row.setGravity(Gravity.TOP);
                row.setPadding(0, Ui.dp(9), 0, Ui.dp(9));
                for (int ci = 0; ci < cols; ci++) {
                    String cell = ci < rows.get(ri).size()
                            ? rows.get(ri).get(ci) : "";
                    TextView t = Ui.tv(ctx, "", 13.5f,
                            ri == 0 ? Theme.primary : Theme.text);
                    if (ri == 0) t.setTypeface(Typeface.DEFAULT_BOLD);
                    Ui.lineHeight(t, 1.45f);
                    t.setText(ci < blk.cells.get(ri).size() ? blk.cells.get(ri).get(ci) : "");
                    t.setTextIsSelectable(false);
                    t.setMovementMethod(LinkMovementMethod.getInstance());
                    t.setPadding(ci == 0 ? 0 : Ui.dp(10), 0, Ui.dp(4), 0);
                    row.addView(t, Ui.lp(0, -2, 1));
                }
                box.addView(row, Ui.lp(-1, -2));
                if (ri < rows.size() - 1) box.addView(Ui.divider(ctx));
            }
            if (blk.truncatedRows > 0) {
                TextView note = Ui.tv(ctx, "表格过长，已截断显示前 100 行（另有 "
                        + blk.truncatedRows + " 行未显示）", 12f, Theme.hint);
                note.setPadding(0, Ui.dp(8), 0, Ui.dp(8));
                box.addView(note, Ui.lp(-1, -2));
            }
        } else {
            // 列太多：逐行展开为「表头：值」，避免挤成一团
            List<String> head = rows.get(0);
            for (int ri = 1; ri < rows.size(); ri++) {
                StringBuilder sb = new StringBuilder();
                for (int ci = 0; ci < cols; ci++) {
                    String v = ci < rows.get(ri).size()
                            ? rows.get(ri).get(ci) : "";
                    if (v.isEmpty()) continue;
                    if (sb.length() > 0) sb.append('\n');
                    String h = ci < head.size() ? head.get(ci) : "";
                    sb.append(h.isEmpty() ? v : "**" + h + "**：" + v);
                }
                TextView t = Ui.tv(ctx, "", 13.5f, Theme.text);
                Ui.lineHeight(t, 1.5f);
                t.setText(renderInline(sb.toString()));
                t.setTextIsSelectable(false);
                t.setMovementMethod(LinkMovementMethod.getInstance());
                t.setPadding(0, Ui.dp(9), 0, Ui.dp(9));
                box.addView(t, Ui.lp(-1, -2));
                if (ri < rows.size() - 1) box.addView(Ui.divider(ctx));
            }
            if (blk.truncatedRows > 0) {
                TextView note = Ui.tv(ctx, "表格过长，已截断显示前 100 行（另有 "
                        + blk.truncatedRows + " 行未显示）", 12f, Theme.hint);
                note.setPadding(0, Ui.dp(8), 0, Ui.dp(8));
                box.addView(note, Ui.lp(-1, -2));
            }
        }
        return box;
    }

    // ---------------- 行内渲染 ----------------
    private static final Pattern HEAD_NUM =
            Pattern.compile("^\\d+[.、)]\\s*");
    private static final Pattern HEADING =
            Pattern.compile("^(#{1,6})\\s+(.*)$");
    private static final Pattern BULLET =
            Pattern.compile("^(\\s*)[-*+]\\s+(.*)$");
    private static final Pattern ORDERED =
            Pattern.compile("^(\\s*)(\\d{1,3})[.、)]\\s+(.*)$");
    private static final Pattern QUOTE =
            Pattern.compile("^>\\s?(.*)$");

    static CharSequence renderInline(String text) {
        if (text == null) text = "";
        SpannableStringBuilder sb = new SpannableStringBuilder();
        String[] lines = text.split("\n", -1);
        boolean first = true;
        for (String raw : lines) {
            String line = stripCr(raw);
            if (!first) sb.append('\n');
            first = false;
            Matcher h = HEADING.matcher(line);
            Matcher b = BULLET.matcher(line);
            Matcher o = ORDERED.matcher(line);
            Matcher q = QUOTE.matcher(line);
            if (h.matches()) {
                String head = HEAD_NUM.matcher(h.group(2)).replaceAll("");
                int start = sb.length();
                appendInline(sb, head);
                int end = sb.length();
                if (end > start) {
                    float scale = h.group(1).length() == 1 ? 1.45f
                            : h.group(1).length() == 2 ? 1.3f : 1.18f;
                    sb.setSpan(new StyleSpan(Typeface.BOLD), start, end,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    sb.setSpan(new ForegroundColorSpan(Theme.primary),
                            start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    sb.setSpan(new RelativeSizeSpan(scale), start, end,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            } else if (b.matches()) {
                int indent = Math.min(3, b.group(1).length() / 2);
                for (int k = 0; k < indent; k++) sb.append("    ");
                int start = sb.length();
                sb.append("•  ");
                sb.setSpan(new ForegroundColorSpan(Theme.gold), start,
                        sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                appendInline(sb, b.group(2));
            } else if (o.matches()) {
                int indent = Math.min(3, o.group(1).length() / 2);
                for (int k = 0; k < indent; k++) sb.append("    ");
                int start = sb.length();
                sb.append(o.group(2)).append(".  ");
                sb.setSpan(new ForegroundColorSpan(Theme.gold), start,
                        sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new StyleSpan(Typeface.BOLD), start, sb.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                appendInline(sb, o.group(3));
            } else if (q.matches()) {
                int start = sb.length();
                sb.append("│  ");
                appendInline(sb, q.group(1));
                sb.setSpan(new ForegroundColorSpan(Theme.sub), start,
                        sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                appendInline(sb, line);
            }
        }
        return sb;
    }

    private static final Pattern INLINE = Pattern.compile(
            "\\*\\*(.+?)\\*\\*"          // **加粗**
            + "|`([^`]+)`"               // `代码`
            + "|~~(.+?)~~"               // ~~删除线~~
            + "|\\*([^\\*\\n]+?)\\*"     // *斜体*
            + "|\\[([^\\]]+)\\]\\(([^)]+)\\)"); // [文字](链接)

    private static void appendInline(SpannableStringBuilder sb, String line) {
        if (sb == null || line == null) return;
        Matcher m = INLINE.matcher(line);
        int pos = 0;
        while (m.find()) {
            if (m.start() > pos) sb.append(line.substring(pos, m.start()));
            int start = sb.length();
            if (m.group(1) != null) {
                appendInline(sb, m.group(1));
                sb.setSpan(new StyleSpan(Typeface.BOLD), start, sb.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new ForegroundColorSpan(Theme.primary), start,
                        sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (m.group(2) != null) {
                sb.append(m.group(2));
                sb.setSpan(new TypefaceSpan("monospace"), start, sb.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new ForegroundColorSpan(Theme.primary), start,
                        sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new BackgroundColorSpan(Theme.primarySoft), start,
                        sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new RelativeSizeSpan(0.92f), start, sb.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (m.group(3) != null) {
                appendInline(sb, m.group(3));
                sb.setSpan(new StrikethroughSpan(), start, sb.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (m.group(4) != null) {
                appendInline(sb, m.group(4));
                sb.setSpan(new StyleSpan(Typeface.ITALIC), start, sb.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (m.group(5) != null) {
                sb.append(m.group(5));
                // 只给 http/https 链接加可点 URLSpan；javascript:/file:
                // 等只显示文字，不带下划线假装可点
                if (MdParse.validLinkUrl(m.group(6))) {
                    sb.setSpan(new URLSpan(m.group(6).trim()), start,
                            sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    sb.setSpan(new ForegroundColorSpan(Theme.primary), start,
                            sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    sb.setSpan(new UnderlineSpan(), start, sb.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            pos = m.end();
        }
        if (pos < line.length()) sb.append(line.substring(pos));
    }
}
