package com.yuez.linuxzs;

// 终端按键/鼠标/粘贴编码纯逻辑（无 Android 依赖，可 JVM 单测）：
// xterm 序列口径收口一处，TerminalActivity 只做事件分发。
final class TermKeys {
    private TermKeys() {}

    // 修饰参数：1+(Shift?1:0)+(Alt?2:0)+(Ctrl?4:0)
    static int modParam(boolean shift, boolean alt, boolean ctrl) {
        return 1 + (shift ? 1 : 0) + (alt ? 2 : 0) + (ctrl ? 4 : 0);
    }

    static String cursorSeq(char fin, boolean appCursor) {
        // fin 白名单 ABCDHF：脏值不拼出非法 CSI 喂给 shell
        if ("ABCDHF".indexOf(fin) < 0) return "";
        return appCursor ? "\u001bO" + fin : "\u001b[" + fin;
    }

    // 修饰参数合法域 1..8（Shift/Alt/Ctrl 三位组合），脏值钳制
    private static int clampMod(int mod) {
        return Math.max(1, Math.min(8, mod));
    }

    static String cursorSeqMod(char fin, int mod, boolean appCursor) {
        if ("ABCDHF".indexOf(fin) < 0) return "";
        mod = clampMod(mod);
        if (mod <= 1) return cursorSeq(fin, appCursor);
        return "\u001b[1;" + mod + fin; // 带修饰一律 CSI（Ctrl-← 跳词等）
    }

    static String tildeSeq(int n, int mod) {
        if (n < 1 || n > 99) return "";
        mod = clampMod(mod);
        return mod <= 1 ? "\u001b[" + n + "~"
                : "\u001b[" + n + ";" + mod + "~";
    }

    // F1-F4 SS3（带修饰 CSI 1;mod），F5-F12 CSI n~（16/22 跳号）
    static String fKeySeq(int n, int mod) {
        mod = clampMod(mod);
        if (n >= 1 && n <= 4) {
            char fin = "PQRS".charAt(n - 1);
            return mod <= 1 ? "\u001bO" + fin : "\u001b[1;" + mod + fin;
        }
        int[] codes = {15, 17, 18, 19, 20, 21, 23, 24};
        if (n >= 5 && n <= 12) return tildeSeq(codes[n - 5], mod);
        return "";
    }

    // 鼠标报告：SGR 1006 用 CSI <b;x;y M/m；X10 用 CSI M 三字节，
    // 释放按钮码 3，坐标钳到 191（32+191=223 上限）
    static String mouseSeq(int button, int col, int row,
                           boolean release, boolean sgr) {
        // SGR 坐标同样钳制：触摸滑出终端区时 col/row 可为 0/负数，
        // 发出 CSI <0;0;-3M 这类非法序列会让 vim/less 鼠标解析错位
        int cCol = Math.max(1, Math.min(col, 9999)), cRow = Math.max(1, Math.min(row, 9999));
        int cBtn = Math.max(0, Math.min(button, 127));
        if (sgr) {
            return "\u001b[<" + cBtn + ";" + cCol + ";" + cRow
                    + (release ? "m" : "M");
        }
        int b = release ? 3 : cBtn;
        return "\u001b[M" + (char) (32 + b)
                + (char) (32 + Math.min(Math.max(col, 1), 191))
                + (char) (32 + Math.min(Math.max(row, 1), 191));
    }

    // 粘贴清洗：剥 ESC/C0 控制符（保留 \t\n\r），防 bracketed paste 逃逸执行；统一换行、去尾部空行、8000 字上限
    static String cleanPaste(String txt) {
        if (txt == null) return "";
        StringBuilder sb = new StringBuilder(txt.length());
        for (int i = 0; i < txt.length(); i++) {
            char c = txt.charAt(i);
            // C1 控制符 0x80-0x9F 一并剥：UTF-8 编码后部分终端仍会当控制序列
            if (c == '\t' || c == '\n' || c == '\r'
                    || (c >= 0x20 && c != 0x7F && (c < 0x80 || c > 0x9F))) {
                sb.append(c);
            }
        }
        String s = sb.toString().replace("\r\n", "\n").replace('\r', '\n');
        int end = s.length();
        while (end > 0 && s.charAt(end - 1) == '\n') end--;
        s = s.substring(0, end);
        if (s.length() <= 8000) return s;
        int cut = 8000;
        // 封顶截断不切碎代理对（emoji 粘贴尾部变 �）
        if (Character.isHighSurrogate(s.charAt(cut - 1))) cut--;
        return s.substring(0, cut);
    }
}
