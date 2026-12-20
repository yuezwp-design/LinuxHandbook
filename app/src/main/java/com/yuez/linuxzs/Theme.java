package com.yuez.linuxzs;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;

// 配色对齐 Yu云签 Java 用户端（ui/Ui.java）：浅色清爽蓝系 + 白卡细边框，
// 深色 #10121A/#1A1D29；主色 #2470E0/#1B6FE0，accent 文字 #1663C7/#7FB0FF
final class Theme {
    private Theme() {}

    static boolean dark;
    static int bg, surface, card, text, sub, hint, line, chip, chipText;
    static int primary, gold, primarySoft, primarySoft2, onPrimary, codeBg, codeFg, codeKey;
    static int amber, amberSoft, star, gradA, gradB;
    static int tipBg, tipFg, warnBg, warnFg, ok, okSoft, navBg, heroBg, heroFg, heroSub;
    static int heroGradA, heroGradB, onGold;
    // 白字按钮底色：深色 primary 是浅蓝文字色（白字仅2.20），按钮必须用深蓝/深绿
    static int primaryBtnBg, okBtnBg;

    static void apply(Context ctx) {
        String mode = Store.themeMode();
        if ("dark".equals(mode)) dark = true;
        else if ("auto".equals(mode)) {
            int night = ctx.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK;
            dark = night == Configuration.UI_MODE_NIGHT_YES;
        } else dark = false;
        if (dark) {
            bg = c("#0F1118"); surface = c("#151824"); card = c("#191C27");
            text = c("#F2F3F8"); sub = c("#A8B0C2"); hint = c("#9AA3B8");
            line = c("#2E3448"); chip = c("#222637"); chipText = c("#A8B0C2");
            primary = c("#7FB0FF"); gold = c("#2470E0"); primarySoft = c("#1C2C47"); primarySoft2 = c("#24365A");
            onPrimary = c("#FFFFFF"); onGold = c("#FFFFFF");
            primaryBtnBg = c("#2470E0"); okBtnBg = c("#15803D");
            codeBg = c("#161926"); codeFg = c("#E8EEF7"); codeKey = c("#9CC2F5");
            tipBg = c("#1C2C47"); tipFg = c("#7FB0FF");
            warnBg = c("#3A1F28"); warnFg = c("#FF8A8E");
            ok = c("#4ADE80"); okSoft = c("#12332E"); navBg = c("#161926");
            amber = c("#FFB84D"); amberSoft = c("#382A14"); star = c("#FFC53D");
            gradA = c("#2470E0"); gradB = c("#1B6FE0");
            heroBg = c("#16233D"); heroFg = c("#F2F3F8"); heroSub = c("#A8B0C2");
            heroGradA = c("#16233D"); heroGradB = c("#12332E");
        } else {
            bg = c("#F3F5F8"); surface = c("#FFFFFF"); card = c("#FFFFFF");
            text = c("#1B2432"); sub = c("#5F6B7D"); hint = c("#5F6B7D");
            line = c("#C9D4E6"); chip = c("#EEF2F7"); chipText = c("#5F6B7D");
            primary = c("#1663C7"); gold = c("#1B6FE0"); primarySoft = c("#EAF2FE"); primarySoft2 = c("#D6E6FD");
            onPrimary = c("#FFFFFF"); onGold = c("#FFFFFF");
            primaryBtnBg = c("#1663C7"); okBtnBg = c("#0E7A3E");
            codeBg = c("#232B3A"); codeFg = c("#E8EEF7"); codeKey = c("#9CC2F5");
            tipBg = c("#EAF2FE"); tipFg = c("#1663C7");
            warnBg = c("#FDECEC"); warnFg = c("#C62F35");
            ok = c("#0E7A3E"); okSoft = c("#E2F5EE"); navBg = c("#FFFFFF");
            amber = c("#9A5B00"); amberSoft = c("#FFF1DE"); star = c("#8A5A00");
            gradA = c("#2470E0"); gradB = c("#1B6FE0");
            heroBg = c("#E8F1FE"); heroFg = c("#1B2432"); heroSub = c("#5F6B7D");
            heroGradA = c("#E8F1FE"); heroGradB = c("#E4F6EE");
        }
    }

    static int c(String hex) { return Color.parseColor(hex); }

    static String modeLabel() {
        String m = Store.themeMode();
        return "dark".equals(m) ? "深色" : "auto".equals(m) ? "跟随系统" : "浅色";
    }
    static String nextMode() {
        String m = Store.themeMode();
        return "light".equals(m) ? "dark" : "dark".equals(m) ? "auto" : "light";
    }
}
