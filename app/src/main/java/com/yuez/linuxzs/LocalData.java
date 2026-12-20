package com.yuez.linuxzs;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONObject;

// 纯本地数据：命令库 229 条 + 项目教程 14 个打包在 assets/data，
// 断网全可用，不依赖任何后端。
final class LocalData {
    private LocalData() {}

    private static JSONArray commandsCache;
    private static JSONArray projectsCache;

    private static String readAsset(Context ctx, String path) {
        Context c = ctx == null ? Store.ctx() : ctx;
        try (InputStream in = c.getApplicationContext().getAssets().open(path)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            // 资产上限 4MB：数据文件异常膨胀时不无界读入内存
            while ((n = in.read(buf)) > 0) {
                if (out.size() + n > 4 * 1024 * 1024) return "";
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    static synchronized JSONArray commands(Context ctx) {
        if (commandsCache == null) {
            try {
                commandsCache = new JSONArray(readAsset(ctx, "data/commands.json"));
            } catch (Exception e) {
                commandsCache = new JSONArray();
            }
        }
        return commandsCache;
    }

    // 命令库解析成 Cmd 后原始 JSON 树不再常驻（与 Cmd 数据重复一份）；
    // 需要时 commands() 会重新解析
    static synchronized void releaseCommandsCache() { commandsCache = null; }

    static synchronized JSONArray projects(Context ctx) {
        if (projectsCache == null) {
            try {
                JSONObject o = new JSONObject(readAsset(ctx, "data/projects.json"));
                JSONArray a = o.optJSONArray("projects");
                projectsCache = a == null ? new JSONArray() : a;
            } catch (Exception e) {
                projectsCache = new JSONArray();
            }
        }
        return projectsCache;
    }

    // 教程列表形态与旧接口一致：带 step_count。
    // 顺序按 sort 字段排（同 sort 按 id），不依赖文件物理顺序——
    // 以前直接按数组顺序出列表，数据文件一重排教程顺序就乱。
    static JSONArray projectList(Context ctx) {
        JSONArray src = projects(ctx);
        java.util.List<JSONObject> sorted = new java.util.ArrayList<>();
        java.util.Set<Integer> seenIds = new java.util.HashSet<>();
        for (int i = 0; i < src.length(); i++) {
            JSONObject p = src.optJSONObject(i);
            // 重复 id 只留第一条：列表双份且点开进度 key 串台；
            // id<=0 脏条目直接跳过，不占去重位
            if (p != null && p.optInt("id", 0) > 0
                    && seenIds.add(p.optInt("id", 0))) sorted.add(p);
        }
        java.util.Collections.sort(sorted, (a, b) -> SortKey.compareProject(
                a.optInt("sort", a.optInt("id", 0)), a.optInt("id", 0),
                b.optInt("sort", b.optInt("id", 0)), b.optInt("id", 0)));
        // 不再逐条 toString 深拷贝整棵教程树：step_count 直接写回缓存对象
        // （幂等），列表只读引用
        JSONArray out = new JSONArray();
        for (JSONObject p : sorted) {
            try {
                JSONArray steps = p.optJSONArray("steps");
                p.put("step_count", steps == null ? 0 : steps.length());
            } catch (Exception ignored) {}
            out.put(p);
        }
        return out;
    }

    static JSONObject projectById(Context ctx, int id) {
        JSONArray src = projects(ctx);
        for (int i = 0; i < src.length(); i++) {
            JSONObject p = src.optJSONObject(i);
            if (p != null && p.optInt("id", 0) == id) return p;
        }
        return null;
    }

    static JSONObject projectBySlug(Context ctx, String slug) {
        JSONArray src = projects(ctx);
        for (int i = 0; i < src.length(); i++) {
            JSONObject p = src.optJSONObject(i);
            if (p != null && slug != null && slug.trim().equals(p.optString("slug", "").trim())) return p;
        }
        return null;
    }

    static JSONObject projectByTitle(Context ctx, String title) {
        JSONArray src = projects(ctx);
        for (int i = 0; i < src.length(); i++) {
            JSONObject p = src.optJSONObject(i);
            if (p != null && title != null && title.trim().equals(p.optString("title", "").trim())) return p;
        }
        return null;
    }
}
