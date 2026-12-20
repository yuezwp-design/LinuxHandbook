package com.yuez.linuxzs;

import java.util.ArrayList;
import java.util.List;

// VT100/xterm 子集终端模拟器（网格/解析逻辑）
// 支持: 光标定位/擦除/插删行列/滚动区/备用屏/16-256-真彩色/宽字符/DEC 图形字符
// 因此 vi / top / less / clear 都能正常显示。所有公开方法需在同一把锁下调用（Activity 持有）。
final class TermEmulator {

    interface Listener {
        void onResponse(String s);   // DA/DSR 应答，需写回 PTY
        void onTitle(String title);  // OSC 标题
        void onBell();
        void onClipboard(String text); // OSC 52 写入（查询不回读，防剪贴板泄漏）
    }

    static final class Span {
        int s, e, fg, bg, at; // s/e 为行内 UTF-16 偏移 [s,e)
        String link; // OSC 8 超链接目标（可空）
    }

    static final class Row {
        String[] ch;
        int[] fg, bg, at, ln; // ln=OSC8 链接下标，-1 无
        String str;
        List<Span> spans;
        boolean dirty = true;
        Row(int cols) {
            ch = new String[cols];
            fg = new int[cols];
            bg = new int[cols];
            at = new int[cols];
            ln = new int[cols];
            for (int i = 0; i < cols; i++) { ch[i] = " "; fg[i] = -1; bg[i] = -1; ln[i] = -1; }
        }
        boolean blank() {
            for (String c : ch) if (!c.isEmpty() && !c.equals(" ")) return false;
            return true;
        }
    }

    private static final int[] PAL = {
        0xFF000000, 0xFFCC0000, 0xFF4E9A06, 0xFFC4A000,
        0xFF3465A4, 0xFF75507B, 0xFF06989A, 0xFFD3D7CF,
        0xFF555753, 0xFFEF2929, 0xFF8AE234, 0xFFFCE94F,
        0xFF729FCF, 0xFFAD7FA8, 0xFF34E2E2, 0xFFEEEEEC
    };
    private static final int HIST_MAX = 600;

    int rows, cols;
    int version; // 内容版本：feed/resize/init 递增，渲染层据此跳过无变化重建
    Row[] grid;
    final List<Row> hist = new ArrayList<>();
    int curR = 0, curC = 0;               // 0-based
    private int saveR = 0, saveC = 0;
    private int stop = 0, sbot;           // 滚动区 [stop,sbot]
    private boolean wrap;
    boolean cursorVisible = true;
    boolean appCursor, bracketPaste;
    int mouseMode;
    boolean mouseSgr;
    boolean cursorBlink = true;
    boolean originMode, reverseScreen, focusReport, syncOutput;
    private final java.util.Map<Integer, Boolean> savedModes = new java.util.HashMap<>();
    private final List<String> links = new ArrayList<>();
    private int curLink = -1;
    private boolean oscOverflow;
    int cursorStyle;
    String title;

    private Row[] altGrid;   // alt 激活时保存的主屏
    private Row[] altBuf;    // 持久备用屏缓冲（47 模式内容保留）
    private int altMode;     // 0 无 / 47 / 1047 / 1049，进入方式决定退出语义
    private int altR, altC;
    private int lastCellR = -1, lastCellC = -1; // 组合字符吸附目标
    boolean altActive() { return altGrid != null; }

    // SGR 状态
    private int fgN = -1, fgRgb = -1, bgN = -1, bgRgb = -1;
    private boolean bold, dim, italic, underline, reverse, strike, invisible;
    private boolean insertMode, autowrap = true;
    private boolean g0Dec, g1Dec, activeDec;
    private String lastCh = " ";
    private int lastW = 1;

    // 解析状态
    private static final String[] ASCII = new String[128];
    static { for (int i = 0; i < 128; i++) ASCII[i] = String.valueOf((char) i); }
    private char pendingHigh; // feed 切分落在代理对中间时暂存高代理
    private int state; // 0 普通 1 ESC 2 CSI 3 OSC 4 charset 5 OSC-ESC
    private final StringBuilder csiBuf = new StringBuilder();
    private final StringBuilder oscBuf = new StringBuilder();
    private int escInt;

    private final Listener listener;
    int themeBg = 0xFF2A2A30, themeFg = 0xFFE8E2D4;

    TermEmulator(int rows, int cols, Listener listener) {
        this.listener = listener;
        initGrid(rows, cols);
    }

    void initGrid(int r, int c) {
        version++;
        rows = Math.max(3, Math.min(r, 300));
        cols = Math.max(10, Math.min(c, 500));
        grid = new Row[rows];
        for (int i = 0; i < rows; i++) grid[i] = new Row(cols);
        stop = 0; sbot = rows - 1;
        curR = 0; curC = 0; wrap = false;
        altGrid = null; altBuf = null; altMode = 0;
        lastCellR = lastCellC = -1;
        hist.clear();
        // 完整复位：旧全屏程序的模式不能残留到新 shell
        cursorVisible = true; appCursor = false; bracketPaste = false;
        mouseMode = 0; mouseSgr = false; insertMode = false; autowrap = true;
        originMode = reverseScreen = focusReport = syncOutput = false;
        savedModes.clear(); links.clear(); curLink = -1; oscOverflow = false;
        fgN = fgRgb = bgN = bgRgb = -1;
        bold = dim = italic = underline = reverse = strike = invisible = false;
        g0Dec = g1Dec = activeDec = false; title = null; state = 0;
        cursorStyle = 0; cursorBlink = true; ulRgb = -1;
        saveR = saveC = 0; lastCh = " "; lastW = 1; pendingHigh = 0;
    }

    /** 尺寸变化：保留左上内容与回滚，光标钳制到新网格内 */
    void resize(int r, int c) {
        r = Math.max(3, Math.min(r, 300));
        c = Math.max(10, Math.min(c, 500));
        if (r == rows && c == cols) return;
        grid = resized(grid, r, c);
        if (altGrid != null) altGrid = resized(altGrid, r, c);
        if (altBuf != null && altGrid == null) altBuf = resized(altBuf, r, c);
        else if (altBuf != null) altBuf = grid; // alt 激活时 grid 即 altBuf
        boolean fullRegion = stop == 0 && sbot == rows - 1;
        rows = r; cols = c;
        if (fullRegion) { stop = 0; sbot = rows - 1; }
        else {
            stop = Math.min(stop, rows - 1);
            sbot = Math.max(stop, Math.min(sbot, rows - 1));
        }
        curR = Math.min(curR, rows - 1);
        curC = Math.min(curC, cols - 1);
        saveR = Math.min(saveR, rows - 1);
        saveC = Math.min(saveC, cols - 1);
        wrap = false;
        version++;
        for (Row row : grid) row.dirty = true;
    }

    private Row[] resized(Row[] old, int r, int c) {
        Row[] out = new Row[r];
        for (int i = 0; i < r; i++) {
            out[i] = new Row(c);
            if (i < old.length) {
                int n = Math.min(c, old[i].ch.length);
                System.arraycopy(old[i].ch, 0, out[i].ch, 0, n);
                System.arraycopy(old[i].fg, 0, out[i].fg, 0, n);
                System.arraycopy(old[i].bg, 0, out[i].bg, 0, n);
                System.arraycopy(old[i].at, 0, out[i].at, 0, n);
            }
        }
        return out;
    }

    static int c256(int n) {
        if (n < 16) return PAL[Math.max(0, n)];
        if (n < 232) {
            int i = n - 16;
            return 0xFF000000 + v(i / 36) * 65536 + v((i % 36) / 6) * 256 + v(i % 6);
        }
        int g = 8 + (Math.min(255, n) - 232) * 10;
        return 0xFF000000 + g * 65536 + g * 256 + g;
    }
    private static int v(int x) { return x == 0 ? 0 : 55 + x * 40; }

    private int curColor() {
        if (fgRgb != -1) return fgRgb;
        if (fgN < 0) return -1;
        int n = fgN;
        if (bold && n < 8) n += 8;
        return PAL[n];
    }
    private int curBgColor() {
        if (bgRgb != -1) return bgRgb;
        if (bgN < 0) return -1;
        return PAL[bgN];
    }
    private int curAttr() {
        int a = 0;
        if (bold) a |= 1;
        if (dim) a |= 2;
        if (italic) a |= 4;
        if (underline) a |= 8;
        if (reverse) a |= 16;
        if (strike) a |= 32;
        if (invisible) a |= 64;
        return a;
    }

    private void scrollUp(int n) {
        if (n < 1) return;
        n = Math.min(n, sbot - stop + 1);
        boolean full = stop == 0 && sbot == rows - 1 && altGrid == null;
        if (full) {
            for (int k = 0; k < n; k++) hist.add(grid[stop + k]);
            while (hist.size() > HIST_MAX) hist.remove(0);
        }
        System.arraycopy(grid, stop + n, grid, stop, sbot - stop - n + 1);
        for (int i = sbot - n + 1; i <= sbot; i++) grid[i] = new Row(cols);
    }

    private void scrollDown(int n) {
        if (n < 1) return;
        n = Math.min(n, sbot - stop + 1);
        System.arraycopy(grid, stop, grid, stop + n, sbot - stop - n + 1);
        for (int i = stop; i < stop + n; i++) grid[i] = new Row(cols);
    }

    private void lineFeed() {
        if (curR == sbot) scrollUp(1);
        else if (curR < rows - 1) curR++;
        wrap = false;
    }
    private void reverseIndex() {
        if (curR == stop) scrollDown(1);
        else if (curR > 0) curR--;
    }

    private void putChar(String ch, int w) {
        if (wrap) {
            if (autowrap) { curC = 0; lineFeed(); } else curC = cols - 1;
            wrap = false;
        }
        if (curC + w > cols) {
            if (autowrap) { curC = 0; lineFeed(); } else curC = cols - w;
        }
        Row row = grid[curR];
        if (!insertMode) clearWidePartner(row, curC);
        if (w == 1 && curC + 1 < cols) clearWidePartner(row, curC + 1);
        if (insertMode) {
            for (int k = 0; k < w; k++) {
                System.arraycopy(row.ch, curC, row.ch, curC + 1, cols - curC - 1);
                System.arraycopy(row.fg, curC, row.fg, curC + 1, cols - curC - 1);
                System.arraycopy(row.bg, curC, row.bg, curC + 1, cols - curC - 1);
                System.arraycopy(row.at, curC, row.at, curC + 1, cols - curC - 1);
                System.arraycopy(row.ln, curC, row.ln, curC + 1, cols - curC - 1);
                row.ch[curC] = " "; row.fg[curC] = -1;
                row.bg[curC] = curBgColor(); row.at[curC] = 0; row.ln[curC] = -1;
            }
        }
        row.ch[curC] = ch;
        row.fg[curC] = curColor();
        row.bg[curC] = curBgColor();
        row.at[curC] = curAttr();
        row.ln[curC] = curLink;
        row.dirty = true;
        lastCh = ch; lastW = w;
        if (w == 2 && curC + 1 < cols) {
            row.ch[curC + 1] = "";
            row.fg[curC + 1] = -1;
            row.bg[curC + 1] = curBgColor();
            row.at[curC + 1] = curAttr();
            row.ln[curC + 1] = curLink;
        }
        lastCellR = curR; lastCellC = curC;
        curC += w;
        if (curC >= cols) { curC = cols - 1; wrap = true; }
    }

    static int wcwidth(int cp) {
        // 零宽：组合记号/变体选择符/ZWJ/ZWNJ/零宽空格/词连接符/BOM。
        // 占一格会把 e+U+0301、旗帜/家庭 emoji、泰文元音全部错位。
        if ((cp >= 0x0300 && cp <= 0x036F) || (cp >= 0x0483 && cp <= 0x0489)
                || (cp >= 0x0591 && cp <= 0x05BD) || cp == 0x05BF
                || (cp >= 0x05C1 && cp <= 0x05C2) || (cp >= 0x05C4 && cp <= 0x05C7)
                || (cp >= 0x0610 && cp <= 0x061A) || (cp >= 0x064B && cp <= 0x065F)
                || cp == 0x0670 || (cp >= 0x06D6 && cp <= 0x06DC)
                || cp == 0x0E31 || (cp >= 0x0E34 && cp <= 0x0E3A)
                || (cp >= 0x0E47 && cp <= 0x0E4E)
                || (cp >= 0x1AB0 && cp <= 0x1AFF) || (cp >= 0x1DC0 && cp <= 0x1DFF)
                || (cp >= 0x20D0 && cp <= 0x20FF) || (cp >= 0xFE00 && cp <= 0xFE0F)
                || (cp >= 0xFE20 && cp <= 0xFE2F)
                || (cp >= 0x200B && cp <= 0x200F) || cp == 0x2060 || cp == 0xFEFF
                || (cp >= 0xE0100 && cp <= 0xE01EF)) {
            return 0;
        }
        if (cp < 0x1100) return 1;
        if ((cp >= 0x1100 && cp <= 0x115F) || (cp >= 0x2E80 && cp <= 0xA4CF)
                || (cp >= 0xAC00 && cp <= 0xD7A3) || (cp >= 0xF900 && cp <= 0xFAFF)
                || (cp >= 0xFE30 && cp <= 0xFE6F) || (cp >= 0xFF00 && cp <= 0xFF60)
                || (cp >= 0xFFE0 && cp <= 0xFFE6) || (cp >= 0xA960 && cp <= 0xA97F)
                || (cp >= 0x16FE0 && cp <= 0x16FE4)
                || (cp >= 0x1F000 && cp <= 0x1FAFF)
                || (cp >= 0x20000 && cp <= 0x2FFFD)
                || (cp >= 0x30000 && cp <= 0x3FFFD)) {
            return 2;
        }
        return 1;
    }

    // 写新字前清掉被覆盖宽字符的另一半，避免留半个字/空洞
    private void clearWidePartner(Row row, int c) {
        if (c < 0 || c >= cols) return;
        if (row.ch[c].isEmpty()) { // 本格是宽字右半
            if (c > 0) { row.ch[c - 1] = " "; row.dirty = true; }
        } else if (c + 1 < cols && row.ch[c + 1].isEmpty()) { // 本格是宽字左半
            row.ch[c + 1] = " "; row.bg[c + 1] = -1; row.dirty = true;
        }
    }

    // 零宽字符吸附到上一格（组合记号/VS/ZWJ），不推进光标；
    // ZWJ 后的 emoji 也并入同一格（家庭/职业 emoji 只占两列）
    private boolean attachZeroWidth(String ch, int cp) {
        if (lastCellR < 0 || lastCellR >= rows || lastCellC < 0 || lastCellC >= cols) {
            return false;
        }
        Row row = grid[lastCellR];
        if (row.ch[lastCellC].isEmpty() || row.ch[lastCellC].equals(" ")) return false;
        row.ch[lastCellC] = row.ch[lastCellC] + ch;
        row.dirty = true;
        lastCh = row.ch[lastCellC];
        return true;
    }
    private boolean prevEndsWithZwj() {
        return lastCellR >= 0 && lastCellR < rows && lastCellC >= 0
                && lastCellC < cols
                && grid[lastCellR].ch[lastCellC].endsWith("\u200D");
    }

    private static String decMap(char c) {
        switch (c) {
            case '`': return "◆"; case 'a': return "▒"; case 'b': return "␉";
            case 'c': return "␌"; case 'd': return "␍"; case 'e': return "␊";
            case 'f': return "°"; case 'g': return "±"; case 'h': return "␤";
            case 'i': return "␋"; case 'j': return "┘"; case 'k': return "┐";
            case 'l': return "┌"; case 'm': return "└"; case 'n': return "┼";
            case 'o': return "⎺"; case 'p': return "⎻"; case 'q': return "─";
            case 'r': return "⎼"; case 's': return "⎽"; case 't': return "├";
            case 'u': return "┤"; case 'v': return "┴"; case 'w': return "┬";
            case 'x': return "│"; case 'y': return "≤"; case 'z': return "≥";
            case '{': return "π"; case '|': return "≠"; case '}': return "£";
            case '~': return "·"; case '_': return " ";
            default: return null;
        }
    }

    private void eraseCells(int r, int c1, int c2) {
        if (r < 0 || r >= rows) return;
        c1 = Math.max(0, c1); c2 = Math.min(cols - 1, c2);
        Row row = grid[r];
        int ebg = curBgColor();
        for (int c = c1; c <= c2; c++) {
            row.ch[c] = " "; row.fg[c] = -1; row.bg[c] = ebg; row.at[c] = 0; row.ln[c] = -1;
        }
        row.dirty = true;
    }

    // SGR：分号与冒号子参数分开解析。冒号真彩色有
    // 38:2::r:g:b（空色彩空间，ITU T.416）与 38:2:r:g:b 两式，
    // 混成一列会把空段当 0 使红色分量错位；4:3 是下划线样式、
    // 58 是下划线颜色，都不能按普通参数逐个误读。
    private int ulRgb = -1;
    private void applySGR(String p) {
        if (p.isEmpty()) p = "0";
        String[] toks = p.split(";", -1);
        int i = 0;
        while (i < toks.length) {
            String tok = toks[i];
            String[] sub = tok.split(":", -1);
            int v = parseNum(sub[0], 0);
            if (v == 38 || v == 48 || v == 58) {
                int col = -1;
                if (sub.length > 1) { // 冒号式
                    int kind = parseNum(sub[1], -1);
                    if (kind == 5 && sub.length > 2) {
                        col = c256(clamp(parseNum(sub[2], 0), 0, 255));
                    } else if (kind == 2) {
                        // [38,2,r,g,b] 或 [38,2,cs,r,g,b]（cs 可空）
                        int base = sub.length >= 6 ? 3 : 2;
                        if (sub.length >= base + 3) {
                            col = rgb(parseNum(sub[base], 0),
                                    parseNum(sub[base + 1], 0),
                                    parseNum(sub[base + 2], 0));
                        }
                    }
                } else if (i + 1 < toks.length) { // 分号式 38;5;n / 38;2;r;g;b
                    int kind = parseNum(toks[i + 1].split(":", -1)[0], -1);
                    if (kind == 5 && i + 2 < toks.length) {
                        col = c256(clamp(parseNum(toks[i + 2], 0), 0, 255));
                        i += 2;
                    } else if (kind == 2 && i + 4 < toks.length) {
                        col = rgb(parseNum(toks[i + 2], 0),
                                parseNum(toks[i + 3], 0),
                                parseNum(toks[i + 4], 0));
                        i += 4;
                    }
                }
                if (col != -1) {
                    if (v == 38) { fgN = -1; fgRgb = col; }
                    else if (v == 48) { bgN = -1; bgRgb = col; }
                    else ulRgb = col;
                }
                i++;
                continue;
            }
            if (v == 4 && sub.length > 1) { // 4:0 关 / 4:1-5 各式下划线
                underline = parseNum(sub[1], 1) != 0;
                i++;
                continue;
            }
            if (v == 0) {
                fgN = -1; fgRgb = -1; bgN = -1; bgRgb = -1; ulRgb = -1;
                bold = dim = italic = underline = reverse = strike = invisible = false;
            } else if (v == 1) bold = true;
            else if (v == 2) dim = true;
            else if (v == 3) italic = true;
            else if (v == 4) underline = true;
            else if (v == 7) reverse = true;
            else if (v == 8) invisible = true;
            else if (v == 9) strike = true;
            else if (v == 22) { bold = false; dim = false; }
            else if (v == 23) italic = false;
            else if (v == 24) underline = false;
            else if (v == 27) reverse = false;
            else if (v == 28) invisible = false;
            else if (v == 29) strike = false;
            else if (v >= 30 && v <= 37) { fgN = v - 30; fgRgb = -1; }
            else if (v == 39) { fgN = -1; fgRgb = -1; }
            else if (v >= 40 && v <= 47) { bgN = v - 40; bgRgb = -1; }
            else if (v == 49) { bgN = -1; bgRgb = -1; }
            else if (v == 59) ulRgb = -1;
            else if (v >= 90 && v <= 97) { fgN = v - 90 + 8; fgRgb = -1; }
            else if (v >= 100 && v <= 107) { bgN = v - 100 + 8; bgRgb = -1; }
            i++;
        }
    }
    private static int parseNum(String t, int d) {
        if (t == null || t.isEmpty()) return d;
        try { return clamp(Integer.parseInt(t), 0, 10000); }
        catch (NumberFormatException e) { return d; }
    }
    private static int rgb(int r, int g, int b) {
        return 0xFF000000 + (r & 0xFF) * 65536 + (g & 0xFF) * 256 + (b & 0xFF);
    }

    /** 解析 CSI 参数；空段记为 -1（SGR 时当 0） */
    private static List<Integer> parseParams(String buf, boolean sgr) {
        List<Integer> out = new ArrayList<>();
        if (buf.isEmpty()) {
            if (sgr) out.add(0);
            return out;
        }
        int start = 0;
        for (int i = 0; i <= buf.length(); i++) {
            if (i == buf.length() || buf.charAt(i) == ';' || buf.charAt(i) == ':') {
                String seg = buf.substring(start, i);
                if (seg.isEmpty()) out.add(sgr ? 0 : -1);
                else {
                    try { out.add(Math.min(10000, Math.max(0, Integer.parseInt(seg)))); }
                    catch (NumberFormatException e) { out.add(sgr ? 0 : -1); }
                }
                start = i + 1;
            }
        }
        return out;
    }

    private void doCSI(String buf, char fin) {
        String rawBuf = buf;
        char priv = 0;
        if (!buf.isEmpty() && "?<=>".indexOf(buf.charAt(0)) >= 0) {
            priv = buf.charAt(0);
            buf = buf.substring(1);
        }
        if (fin == 'm' && priv == 0) { applySGR(buf); return; }
        boolean decscusr = fin == 'q' && buf.endsWith(" ");
        while (!buf.isEmpty() && " $!\"'".indexOf(buf.charAt(buf.length() - 1)) >= 0)
            buf = buf.substring(0, buf.length() - 1);
        boolean decrqm = fin == 'p' && rawBuf.endsWith("$");
        List<Integer> ps = parseParams(buf, false);
        if (decrqm && listener != null) { // DECRQM 模式查询应答
            int mode = pi(ps, 0, 0);
            int val = modeValue(priv == '?', mode);
            listener.onResponse("\u001b[" + (priv == '?' ? "?" : "")
                    + mode + ";" + val + "$y");
            return;
        }
        if (priv == '?') {
            if (fin == 's' || fin == 'r') { // XTSAVE/XTRESTORE 存恢复 DEC 私有模式
                for (int k = 0; k < ps.size(); k++) {
                    int mode = pi(ps, k, 0);
                    if (fin == 's') savedModes.put(mode, modeValue(true, mode) == 1);
                    else if (savedModes.containsKey(mode)) {
                        doCSI("?" + mode, savedModes.get(mode) ? 'h' : 'l');
                    }
                }
                return;
            }
            if (fin == 'h' || fin == 'l') {
                boolean on = fin == 'h';
                for (int k = 0; k < Math.max(1, ps.size()); k++) {
                    int mode = pi(ps, k, 0);
                    switch (mode) {
                        case 1: appCursor = on; break;
                        case 5: // DECSCNM 全屏反显
                            if (reverseScreen != on) {
                                reverseScreen = on;
                                for (Row r : grid) r.dirty = true;
                                for (Row r : hist) r.dirty = true;
                            }
                            break;
                        case 6: // DECOM origin：CUP 以滚动区左上为原点，切换时光标回原点
                            originMode = on;
                            curR = on ? stop : 0; curC = 0; wrap = false;
                            break;
                        case 7: autowrap = on; break;
                        case 12: cursorBlink = on; break;
                        case 25: cursorVisible = on; break;
                        case 47: case 1047: case 1049:
                            if (on) enterAlt(mode); else leaveAlt();
                            break;
                        case 1048: // 只存/恢复光标，不切屏
                            if (on) { altR = curR; altC = curC; }
                            else {
                                curR = Math.min(altR, rows - 1);
                                curC = Math.min(altC, cols - 1);
                                wrap = false;
                            }
                            break;
                        case 1000: case 1002: case 1003:
                            mouseMode = on ? mode : 0; break;
                        case 1006: mouseSgr = on; break;
                        case 1004: focusReport = on; break; // 焦点进出报 CSI I/O
                        case 2026: syncOutput = on; break; // 同步输出：攒帧防撕裂
                        case 2004: bracketPaste = on; break;
                        default: break;
                    }
                }
            }
            return;
        }
        if (priv == '>') {
            if (fin == 'c' && listener != null) listener.onResponse("\u001b[>0;276;0c");
            return;
        }
        if (priv != 0) return;
        switch (fin) {
            case 'c':
                if (listener != null) listener.onResponse("\u001b[?62;22c");
                return;
            case 'h': case 'l':
                if (pi(ps, 0, 0) == 4) insertMode = fin == 'h';
                return;
            case 'b':
                for (int k = 0; k < Math.min(pi(ps, 0, 1), cols * 2); k++) putChar(lastCh, lastW);
                return;
            case 'q':
                if (decscusr) cursorStyle = pi(ps, 0, 0);
                return;
            case 'Z':
                curC = Math.max(0, ((curC - 1) / 8) * 8);
                wrap = false;
                return;
            case 'H': case 'f':
                curR = originMode
                        ? clamp(stop + pi(ps, 0, 1) - 1, stop, sbot)
                        : clamp(pi(ps, 0, 1) - 1, 0, rows - 1);
                curC = clamp(pi(ps, 1, 1) - 1, 0, cols - 1);
                wrap = false;
                break;
            // CUU/CUD/CNL/CPL：区内停在滚动区边，区外停在屏边（旧写法区外会被钳回区内跳行）
            case 'A': curR = Math.max(curR >= stop && curR <= sbot ? stop : 0, curR - Math.max(1, pi(ps, 0, 1))); wrap = false; break;
            case 'B': curR = Math.min(curR >= stop && curR <= sbot ? sbot : rows - 1, curR + Math.max(1, pi(ps, 0, 1))); wrap = false; break;
            case 'C': curC = Math.min(cols - 1, curC + Math.max(1, pi(ps, 0, 1))); wrap = false; break;
            case 'D': curC = Math.max(0, curC - Math.max(1, pi(ps, 0, 1))); wrap = false; break;
            case 'E':
                curR = Math.min(curR >= stop && curR <= sbot ? sbot : rows - 1, curR + Math.max(1, pi(ps, 0, 1))); curC = 0; wrap = false;
                break;
            case 'F':
                curR = Math.max(curR >= stop && curR <= sbot ? stop : 0, curR - Math.max(1, pi(ps, 0, 1))); curC = 0; wrap = false;
                break;
            case 'G': curC = clamp(pi(ps, 0, 1) - 1, 0, cols - 1); wrap = false; break;
            case 'd': curR = originMode ? clamp(stop + pi(ps, 0, 1) - 1, stop, sbot)
                    : clamp(pi(ps, 0, 1) - 1, 0, rows - 1); wrap = false; break;
            case 'J': {
                int m = pi(ps, 0, 0);
                if (m == 2 || m == 3) {
                    for (int r = 0; r < rows; r++) eraseCells(r, 0, cols - 1);
                } else if (m == 0) {
                    eraseCells(curR, curC, cols - 1);
                    for (int r = curR + 1; r < rows; r++) eraseCells(r, 0, cols - 1);
                } else {
                    eraseCells(curR, 0, curC);
                    for (int r = 0; r < curR; r++) eraseCells(r, 0, cols - 1);
                }
                if (m == 3 && altGrid == null) hist.clear();
                break;
            }
            case 'K': {
                int m = pi(ps, 0, 0);
                if (m == 2) eraseCells(curR, 0, cols - 1);
                else if (m == 0) eraseCells(curR, curC, cols - 1);
                else eraseCells(curR, 0, curC);
                break;
            }
            case 'L':
                if (curR < stop || curR > sbot) break;
                for (int k = 0; k < Math.min(pi(ps, 0, 1), sbot - curR + 1); k++) {
                    System.arraycopy(grid, curR, grid, curR + 1, sbot - curR);
                    grid[curR] = new Row(cols);
                }
                break;
            case 'M':
                if (curR < stop || curR > sbot) break;
                for (int k = 0; k < Math.min(pi(ps, 0, 1), sbot - curR + 1); k++) {
                    System.arraycopy(grid, curR + 1, grid, curR, sbot - curR);
                    grid[sbot] = new Row(cols);
                }
                break;
            case 'P': {
                Row row = grid[curR];
                for (int k = 0; k < Math.min(pi(ps, 0, 1), cols - curC); k++) {
                    System.arraycopy(row.ch, curC + 1, row.ch, curC, cols - curC - 1);
                    System.arraycopy(row.fg, curC + 1, row.fg, curC, cols - curC - 1);
                    System.arraycopy(row.bg, curC + 1, row.bg, curC, cols - curC - 1);
                    System.arraycopy(row.at, curC + 1, row.at, curC, cols - curC - 1);
                    System.arraycopy(row.ln, curC + 1, row.ln, curC, cols - curC - 1);
                    row.ch[cols - 1] = " "; row.fg[cols - 1] = -1;
                    row.bg[cols - 1] = curBgColor(); row.at[cols - 1] = 0; row.ln[cols - 1] = -1;
                }
                row.dirty = true;
                break;
            }
            case '@': {
                Row row = grid[curR];
                for (int k = 0; k < Math.min(pi(ps, 0, 1), cols - curC); k++) {
                    System.arraycopy(row.ch, curC, row.ch, curC + 1, cols - curC - 1);
                    System.arraycopy(row.fg, curC, row.fg, curC + 1, cols - curC - 1);
                    System.arraycopy(row.bg, curC, row.bg, curC + 1, cols - curC - 1);
                    System.arraycopy(row.at, curC, row.at, curC + 1, cols - curC - 1);
                System.arraycopy(row.ln, curC, row.ln, curC + 1, cols - curC - 1);
                    row.ch[curC] = " "; row.fg[curC] = -1;
                    row.bg[curC] = curBgColor(); row.at[curC] = 0; row.ln[curC] = -1;
                }
                row.dirty = true;
                break;
            }
            case 'X':
                eraseCells(curR, curC, curC + Math.max(1, pi(ps, 0, 1)) - 1);
                break;
            case 'S': scrollUp(pi(ps, 0, 1)); break;
            case 'T': scrollDown(pi(ps, 0, 1)); break;
            case 'r':
                stop = clamp(pi(ps, 0, 1) - 1, 0, rows - 1);
                sbot = clamp(pi(ps, 1, rows) - 1, 0, rows - 1);
                if (sbot < stop) sbot = stop;
                curR = 0; curC = 0;
                break;
            case 's': saveR = curR; saveC = curC; break;
            case 'u': curR = saveR; curC = saveC; break;
            case 'n':
                if (listener != null) {
                    if (pi(ps, 0, 0) == 5) listener.onResponse("\u001b[0n");
                    else if (pi(ps, 0, 0) == 6) {
                        listener.onResponse("\u001b[" + (curR + 1) + ";" + (curC + 1) + "R");
                    }
                }
                break;
            default: break;
        }
    }

    // DECRQM/XTSAVE 用：1=已设置 2=已重置 0=不识别
    private int modeValue(boolean dec, int mode) {
        if (!dec) return mode == 4 ? (insertMode ? 1 : 2) : 0;
        switch (mode) {
            case 1: return appCursor ? 1 : 2;
            case 5: return reverseScreen ? 1 : 2;
            case 6: return originMode ? 1 : 2;
            case 7: return autowrap ? 1 : 2;
            case 12: return cursorBlink ? 1 : 2;
            case 25: return cursorVisible ? 1 : 2;
            case 47: case 1047: case 1049: return altGrid != null ? 1 : 2;
            case 1000: case 1002: case 1003: return mouseMode == mode ? 1 : 2;
            case 1004: return focusReport ? 1 : 2;
            case 1006: return mouseSgr ? 1 : 2;
            case 2004: return bracketPaste ? 1 : 2;
            case 2026: return syncOutput ? 1 : 2;
            default: return 0;
        }
    }

    private static int pi(List<Integer> ps, int k, int d) {
        if (k < ps.size() && ps.get(k) >= 0) return ps.get(k);
        return d;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    // alt 屏分模式（xterm）：47 只切屏（内容保留、不清、不存光标）；
    // 1047 切屏并清备用屏（退出时也清）；1049 存光标+切屏+清屏，
    // 退出清屏并恢复光标。三者混为一谈会让 less/vi 退出后光标跳位、
    // 或 47 程序的画面被无故清掉。
    private void enterAlt(int mode) {
        if (altGrid != null) { // 已在 alt：1047/1049 重入只清屏
            if (mode != 47) clearGrid(grid);
            altMode = mode;
            return;
        }
        if (mode == 1049) { altR = curR; altC = curC; }
        altGrid = grid;
        if (altBuf == null || altBuf.length != rows
                || altBuf[0].ch.length != cols) {
            altBuf = new Row[rows];
            for (int i = 0; i < rows; i++) altBuf[i] = new Row(cols);
        }
        grid = altBuf;
        altMode = mode;
        if (mode != 47) clearGrid(grid);
        if (mode == 1049) { curR = 0; curC = 0; }
        wrap = false;
        lastCellR = lastCellC = -1;
        for (Row row : grid) row.dirty = true;
    }
    private void leaveAlt() {
        if (altGrid == null) return;
        int mode = altMode;
        if (mode != 47) clearGrid(grid); // 1047/1049 退出清备用屏
        grid = altGrid;
        altGrid = null;
        altMode = 0;
        if (mode == 1049) {
            curR = Math.min(altR, rows - 1);
            curC = Math.min(altC, cols - 1);
        }
        wrap = false;
        lastCellR = lastCellC = -1;
        for (Row row : grid) row.dirty = true;
    }
    private void clearGrid(Row[] g) {
        for (int i = 0; i < g.length; i++) g[i] = new Row(cols);
    }

    private void applyOsc() {
        String s = oscBuf.toString();
        oscBuf.setLength(0);
        if (oscOverflow) { oscOverflow = false; return; } // 超长截断的 OSC 整条丢弃，不半截执行
        int semi = s.indexOf(';');
        if (semi > 0) {
            String code = s.substring(0, semi);
            String t = s.substring(semi + 1);
            if ((code.equals("0") || code.equals("1") || code.equals("2"))
                    && !t.isEmpty()) {
                t = t.replaceAll("[\\u0000-\\u001F\\u007F\\u202A-\\u202E\\u2066-\\u2069]", "");
                title = t.length() > 40 ? t.substring(0, Character.isHighSurrogate(t.charAt(39)) ? 39 : 40) : t;
                if (listener != null) listener.onTitle(title);
            } else if (code.equals("8")) { // OSC 8 超链接：params;uri，uri 空=结束
                int semi2 = t.indexOf(';');
                String uri = semi2 >= 0 ? t.substring(semi2 + 1) : "";
                if (uri.isEmpty()) curLink = -1;
                else if (uri.length() <= 2048 && !hasControl(uri)
                        && (uri.startsWith("http://")
                        || uri.startsWith("https://") || uri.startsWith("mailto:"))) {
                    int idx = links.indexOf(uri);
                    if (idx < 0 && links.size() < 512) {
                        links.add(uri); idx = links.size() - 1;
                    }
                    curLink = idx; // 链接表封顶 512，防恶意输出无界增长
                } else curLink = -1; // 非白名单 scheme 不做链接，防 javascript:/file: 诱导
            } else if (code.equals("52")) { // OSC 52 剪贴板写：pc;base64，? 查询不回读
                int semi2 = t.indexOf(';');
                String data = semi2 >= 0 ? t.substring(semi2 + 1) : "";
                if (!data.isEmpty() && !data.equals("?") && data.length() <= 65536
                        && listener != null) {
                    try {
                        byte[] raw = java.util.Base64.getDecoder().decode(data);
                        if (raw.length <= 32768) {
                            listener.onClipboard(new String(raw,
                                    java.nio.charset.StandardCharsets.UTF_8));
                        }
                    } catch (IllegalArgumentException ignored) {}
                }
            }
        }
    }

    private static boolean hasControl(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c <= 0x20 || c == 0x7f) return true;
        }
        return false;
    }

    /** 喂入 PTY 输出（已解码 UTF-8 的文本） */
    void feed(String text) {
        if (pendingHigh != 0) {
            text = pendingHigh + text;
            pendingHigh = 0;
        }
        if (!text.isEmpty()
                && Character.isHighSurrogate(text.charAt(text.length() - 1))) {
            pendingHigh = text.charAt(text.length() - 1);
            text = text.substring(0, text.length() - 1);
            if (text.isEmpty()) return;
        }
        int i = 0, n = text.length();
        while (i < n) {
            if (state == 0) {
                int cp = text.codePointAt(i);
                if (cp == 0x1B) { state = 1; i++; }
                else if (cp == '\r') { curC = 0; wrap = false; lastCellR = -1; i++; }
                else if (cp == '\n' || cp == 0x0B || cp == 0x0C) { lineFeed(); i++; }
                else if (cp == 0x08) { if (curC > 0) curC--; wrap = false; i++; }
                else if (cp == '\t') {
                    int nx = (curC / 8 + 1) * 8;
                    curC = Math.min(nx, cols - 1);
                    i++;
                } else if (cp == 0x0E) { activeDec = g1Dec; i++; }
                else if (cp == 0x0F) { activeDec = g0Dec; i++; }
                else if (cp == 0x07) { if (listener != null) listener.onBell(); i++; }
                else if (cp < 0x20 || cp == 0x7F) { i++; }
                else {
                    String ch = cp < 128 ? ASCII[cp]
                            : new String(Character.toChars(cp));
                    if (activeDec && cp < 0x80) {
                        String mapped = decMap((char) cp);
                        if (mapped != null) ch = mapped;
                    }
                    int w = wcwidth(cp);
                    if (w == 0) {
                        if (!attachZeroWidth(ch, cp)) putChar(" " + ch, 1);
                    } else if (prevEndsWithZwj() && attachZeroWidth(ch, cp)) {
                        // ZWJ 序列并入上一格，不另占列
                    } else {
                        putChar(ch, w);
                    }
                    i += Character.charCount(cp);
                }
            } else {
                char b = text.charAt(i);
                if (state == 1) {
                    if (b == '[') { state = 2; csiBuf.setLength(0); }
                    else if (b == ']') { state = 3; oscBuf.setLength(0); oscOverflow = false; }
                    else if (b == 'Z') {
                        if (listener != null) listener.onResponse("\u001b[?62;22c");
                        state = 0;
                    } else if (b == '7') { saveR = curR; saveC = curC; state = 0; }
                    else if (b == '8') { curR = saveR; curC = saveC; state = 0; }
                    else if (b == 'M') { reverseIndex(); state = 0; }
                    else if (b == 'D') { lineFeed(); state = 0; }
                    else if (b == 'E') { curC = 0; lineFeed(); state = 0; }
                    else if (b == 'c') { initGrid(rows, cols); state = 0; }
                    else if (b == '(' || b == ')' || b == '*' || b == '+' || b == '#') {
                        escInt = b; state = 4;
                    } else if (b == 'P' || b == 'X' || b == '^' || b == '_') {
                        state = 6; // DCS/SOS/PM/APC：吞到 ST
                    } else state = 0;
                } else if (state == 2) {
                    if (b >= 0x40 && b <= 0x7E) { doCSI(csiBuf.toString(), b); state = 0; }
                    else if (csiBuf.length() < 128) csiBuf.append(b);
                } else if (state == 3) {
                    if (b == 0x07) { applyOsc(); state = 0; }
                    else if (b == 0x1B) state = 5;
                    else if (oscBuf.length() < 70000) oscBuf.append(b);
                    else oscOverflow = true;
                } else if (state == 5) {
                    applyOsc(); state = 0;
                } else if (state == 6) {
                    if (b == 0x07) state = 0;
                    else if (b == 0x1B) state = 7;
                } else if (state == 7) {
                    state = 0;
                } else if (state == 4) {
                    if (escInt == '(') { g0Dec = b == '0'; activeDec = g0Dec; }
                    else if (escInt == ')') g1Dec = b == '0';
                    state = 0;
                }
                i++;
            }
        }
        if (!text.isEmpty()) version++;
    }

    // ---------- 渲染辅助 ----------

    /** 构建一行文本+颜色段（UTF-16 偏移），结果缓存在 Row 上 */
    void buildRow(Row row) {
        if (!row.dirty && row.str != null) return;
        // PS1 已去掉颜色转义，这里把开头的 ➜ 手动染成亮绿
        if (row.ch.length > 0 && "➜".equals(row.ch[0]) && row.fg[0] == -1) {
            row.fg[0] = 0xFF8AE234;
        }
        StringBuilder sb = new StringBuilder();
        List<Span> spans = new ArrayList<>();
        Span cur = null;
        for (int c = 0; c < row.ch.length; c++) {
            String ch = row.ch[c];
            if (ch.isEmpty()) continue; // 宽字符占位格
            int fg = row.fg[c], bg = row.bg[c], at = row.at[c];
            if ((at & 16) != 0) {
                int nfg = bg >= 0 ? bg : themeBg;
                int nbg = fg >= 0 ? fg : themeFg;
                fg = nfg; bg = nbg;
            }
            if ((at & 64) != 0) fg = bg >= 0 ? bg : themeBg;
            if (reverseScreen) { // DECSCNM：整屏前景背景互换
                int nfg = bg >= 0 ? bg : themeBg;
                int nbg = fg >= 0 ? fg : themeFg;
                fg = nfg; bg = nbg;
            }
            if ((at & 2) != 0 && fg >= 0) fg = (fg & 0x00FFFFFF) | 0x8C000000;
            String link = row.ln[c] >= 0 && row.ln[c] < links.size()
                    ? links.get(row.ln[c]) : null;
            if (cur == null || cur.fg != fg || cur.bg != bg || cur.at != at
                    || (link == null ? cur.link != null : !link.equals(cur.link))) {
                cur = new Span();
                cur.s = sb.length();
                cur.fg = fg; cur.bg = bg; cur.at = at; cur.link = link;
                spans.add(cur);
            }
            sb.append(ch);
            cur.e = sb.length();
        }
        row.str = sb.toString();
        row.spans = spans;
        row.dirty = false;
    }

    int histCount() { return altGrid != null ? 0 : hist.size(); }

    Row lineAt(int idx) {
        int hn = histCount();
        if (idx < 0 || idx >= hn + rows) return null;
        Row row = idx < hn ? hist.get(idx) : grid[idx - hn];
        buildRow(row);
        return row;
    }

    /** 最后一行需渲染的行号（0-based，网格内）：光标行或其下方最后一个非空行 */
    int lastRenderRow() {
        if (altGrid != null) return rows - 1;
        for (int r = rows - 1; r > curR; r--) {
            if (!grid[r].blank()) return r;
        }
        return curR;
    }

    boolean isFullScreenApp() {
        if (altGrid != null) return true;
        if (curR >= rows - 1) return false;
        return !grid[rows - 1].blank();
    }

    /** 光标在当前行文本中的 UTF-16 偏移 */
    int cursorOffsetInRow() {
        Row row = grid[curR];
        int n = 0;
        for (int c = 0; c < curC && c < row.ch.length; c++) n += row.ch[c].length();
        return n;
    }

    String rowText(int r) {
        if (r < 0 || r >= rows) return "";
        buildRow(grid[r]);
        return grid[r].str == null ? "" : grid[r].str;
    }

    /** 全部文本（回滚+屏幕），尾部空行裁掉；maxLines>0 时只取最后 maxLines 行 */
    String allText(int maxLines) {
        List<String> lines = new ArrayList<>();
        int hn = histCount();
        for (int i = 0; i < hn; i++) {
            buildRow(hist.get(i));
            lines.add(rtrim(hist.get(i).str));
        }
        for (int r = 0; r < rows; r++) lines.add(rtrim(rowText(r)));
        while (!lines.isEmpty() && lines.get(lines.size() - 1).trim().isEmpty()) {
            lines.remove(lines.size() - 1);
        }
        if (maxLines > 0 && lines.size() > maxLines) {
            lines = lines.subList(lines.size() - maxLines, lines.size());
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(lines.get(i));
        }
        return sb.toString();
    }

    private static String rtrim(String s) {
        if (s == null) return "";
        int e = s.length();
        while (e > 0 && s.charAt(e - 1) == ' ') e--;
        return s.substring(0, e);
    }
}
