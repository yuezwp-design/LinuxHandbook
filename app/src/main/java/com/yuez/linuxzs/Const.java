package com.yuez.linuxzs;

public final class Const {
    private Const() {}
    public static final String VERSION_NAME = "3.20.3";
    public static final int VERSION_CODE = 403;
    public static final String AUTHOR = "yue";
    public static final String AUTHOR_QQ = "3988965606";
    public static final String GROUP_QQ = "565310763";
    public static String qqAvatar(String qq) {
        // 只保留数字：QQ 号拼进 URL 查询串，防参数注入（当前仅常量调用，
        // 仍按不可信输入口径净化）
        String digits = qq == null ? "" : qq.replaceAll("[^0-9]", "");
        if (digits.length() < 5 || digits.length() > 12) return "";
        return "https://q.qlogo.cn/headimg_dl?dst_uin=" + digits
                + "&spec=140&img_type=jpg";
    }
}
