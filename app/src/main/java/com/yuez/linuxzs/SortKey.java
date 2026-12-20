package com.yuez.linuxzs;

// 排序纯逻辑（无 Android 依赖，JVM 单测覆盖）：分类序/难度序/教程序。
// 比较一律 Integer.compare，防 sort/id 极端值相减溢出把顺序排反。
final class SortKey {
    private SortKey() {}

    private static final String[] CAT_ORDER = {
        "文件目录", "文本处理", "编辑器", "权限用户", "进程作业", "系统信息",
        "网络工具", "压缩归档", "软件包管理", "系统运维", "开发工具", "Shell", "Shell语法", "其他",
    };

    static int catRank(String c) {
        if (c != null) {
            c = c.trim();
            for (int i = 0; i < CAT_ORDER.length; i++) {
                if (CAT_ORDER[i].equals(c)) return i;
            }
        }
        return 99;
    }

    static int levelRank(String l) {
        if (l != null) l = l.trim();
        return "基础".equals(l) ? 1 : "进阶".equals(l) ? 2 : 3;
    }

    static int compareProject(int sortA, int idA, int sortB, int idB) {
        int c = Integer.compare(sortA, sortB);
        return c != 0 ? c : Integer.compare(idA, idB);
    }

    static int compareCmd(String catA, String levelA, int orderA,
                          String catB, String levelB, int orderB) {
        int c = Integer.compare(catRank(catA), catRank(catB));
        if (c != 0) return c;
        c = Integer.compare(levelRank(levelA), levelRank(levelB));
        if (c != 0) return c;
        return Integer.compare(orderA, orderB);
    }
}
