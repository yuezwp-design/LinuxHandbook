package com.yuez.linuxzs;

import java.util.ArrayList;
import java.util.Locale;

// AI 配置纯逻辑（无 Android 依赖，JVM 单测覆盖）：Base URL 归一/安全口径、
// 模型名能力推断。AiConfig 只做存储与网络，口径全部走这里，防两处漂移。
final class AiCfg {
    private AiCfg() {}

    // 归一：去空白/尾斜杠；用户误粘完整端点（.../chat/completions 或
    // .../models）时剥掉端点段，否则拼 /models 会变成双段 404。
    static String normalizeBase(String base) {
        String b = base == null ? "" : base.trim();
        // 循环剥：误粘 .../v1/models/chat/completions 这类叠段也要剥干净
        for (int i = 0; i < 4; i++) {
            while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
            String low = b.toLowerCase(Locale.US);
            if (low.endsWith("/chat/completions")) {
                b = b.substring(0, b.length() - "/chat/completions".length());
            } else if (low.endsWith("/models")) {
                b = b.substring(0, b.length() - "/models".length());
            } else {
                break;
            }
        }
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        return b;
    }

    // Base URL 口径：只认 http/https 且主机名必填。公网 http 不拦截
    // （Yue 2026-12-20 令），只经 baseWarning 给不阻断提示。返回空串=可用。
    static String baseProblem(String base, String key) {
        String b = normalizeBase(base);
        if (b.isEmpty()) return "Base URL 还没填";
        java.net.URI uri;
        try { uri = new java.net.URI(b); }
        catch (Exception e) { return "Base URL 格式不对"; }
        String scheme = uri.getScheme() == null ? ""
                : uri.getScheme().toLowerCase(Locale.US);
        if (!"https".equals(scheme) && !"http".equals(scheme)) {
            return "Base URL 只支持 http/https";
        }
        String host = uri.getHost() == null ? ""
                : uri.getHost().toLowerCase(Locale.US);
        // URI.getHost() 对 IPv6 带方括号（[::1]），剥掉再判本机/局域网，
        // 否则 IPv6 本地模型 http 带 Key 会被误拦
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        if (host.isEmpty()) return "Base URL 缺主机名";
        if (uri.getRawQuery() != null || uri.getRawFragment() != null) {
            return "Base URL 不要带 ?参数或 #片段，只填到 /v1 这类路径";
        }
        if (uri.getRawUserInfo() != null) {
            return "Base URL 不要带账号密码，Key 填在 API Key 框里";
        }
        return "";
    }

    // 不阻断提示：公网 http 带 Key 会明文传输，但保存/拉模型/聊天照常放行。
    static String baseWarning(String base, String key) {
        if (key == null || key.trim().isEmpty()) return "";
        try {
            java.net.URI uri = new java.net.URI(normalizeBase(base));
            String scheme = uri.getScheme() == null ? ""
                    : uri.getScheme().toLowerCase(Locale.US);
            if (!"http".equals(scheme)) return "";
            String host = uri.getHost() == null ? ""
                    : uri.getHost().toLowerCase(Locale.US);
            if (host.startsWith("[") && host.endsWith("]")) {
                host = host.substring(1, host.length() - 1);
            }
            if (host.isEmpty() || isLocalHost(host)) return "";
            return "提示：公网 http 会明文传 API Key（不拦截）";
        } catch (Exception e) {
            return "";
        }
    }

    // Base URL 是否本机/局域网（无 Key 拉模型等场景共用，严格解析主机，
    // 不用 contains("://192.168.") 子串判断防伪装域名）
    static boolean isLocalBase(String base) {
        try {
            java.net.URI uri = new java.net.URI(normalizeBase(base));
            String host = uri.getHost() == null ? ""
                    : uri.getHost().toLowerCase(Locale.US);
            if (host.startsWith("[") && host.endsWith("]")) {
                host = host.substring(1, host.length() - 1);
            }
            return isLocalHost(host);
        } catch (Exception e) {
            return false;
        }
    }

    static boolean isLocalHost(String host) {
        if (host == null || host.isEmpty()) return false;
        String h = host.endsWith(".") ? host.substring(0, host.length() - 1) : host;
        if (h.equals("localhost") || h.endsWith(".localhost")
                || h.endsWith(".local")) return true;
        // IPv6：回环/链路本地 fe80::/10/唯一本地 fc00::/7/IPv4 映射回环
        if (h.contains(":")) {
            if (h.equals("::1") || h.equals("::")) return true;
            if (h.startsWith("::ffff:")) return isLocalHost(h.substring(7));
            String first = h.split(":", 2)[0];
            // 首 hextet 必须完整 4 位十六进制再判网段：旧写法把
            // fc::1（00fc::，非 ULA）与 fczz::1 这类脏主机误判本机，
            // 会漏掉公网 http 明文提示
            if (first.length() != 4) return false;
            int hextet;
            try { hextet = Integer.parseInt(first, 16); }
            catch (NumberFormatException e) { return false; }
            if (hextet >= 0xfe80 && hextet <= 0xfebf) return true; // fe80::/10
            return hextet >= 0xfc00 && hextet <= 0xfdff; // fc00::/7 ULA
        }
        // IPv4 必须严格四段十进制：旧写法 startsWith("127.") 会把
        // 127.evil.com / 192.168.evil.com 这类公网域名误判本机，
        // 会漏掉公网 http 明文提示
        int[] ip = parseIpv4(h);
        if (ip == null) return false;
        if (ip[0] == 127 || ip[0] == 10) return true;
        if (ip[0] == 192 && ip[1] == 168) return true;
        if (ip[0] == 172 && ip[1] >= 16 && ip[1] <= 31) return true;
        if (ip[0] == 169 && ip[1] == 254) return true; // 链路本地
        return ip[0] == 0 && ip[1] == 0 && ip[2] == 0 && ip[3] == 0;
    }

    private static int[] parseIpv4(String h) {
        String[] parts = h.split("\\.", -1);
        if (parts.length != 4) return null;
        int[] ip = new int[4];
        for (int i = 0; i < 4; i++) {
            String part = parts[i];
            if (part.isEmpty() || part.length() > 3) return null;
            for (int j = 0; j < part.length(); j++) {
                char c = part.charAt(j);
                if (c < '0' || c > '9') return null;
            }
            ip[i] = Integer.parseInt(part);
            if (ip[i] > 255) return null;
        }
        return ip;
    }

    // /models 响应解析：data[].id 或 data[] 字符串两种形态；去重保序、
    // trim、丢空/超长/带控制字符的脏 id，总数封顶防供应商脏数据撑爆列表。
    // 返回空列表表示没解析到（调用方按失败提示），不抛异常。
    static java.util.List<String> parseModelIds(String rawJson) {
        java.util.List<String> out = new ArrayList<>();
        if (rawJson == null || rawJson.isEmpty()) return out;
        try {
            org.json.JSONArray data =
                    new org.json.JSONObject(rawJson).optJSONArray("data");
            if (data == null) return out;
            java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<>();
            for (int i = 0; i < data.length() && out.size() < 1000; i++) {
                org.json.JSONObject m = data.optJSONObject(i);
                String id = (m == null ? data.optString(i, "")
                        : m.optString("id", "")).trim();
                if (id.isEmpty() || id.length() > 200) continue;
                boolean dirty = false;
                for (int j = 0; j < id.length(); j++) {
                    char c = id.charAt(j);
                    if (c < 0x20 || c == 0x7f) { dirty = true; break; }
                }
                if (!dirty && seen.add(id)) out.add(id);
            }
        } catch (Exception ignored) {}
        return out;
    }

    // 温度口径：-1=不传（供应商默认），其余钳到 [0,2]；NaN/无穷
    // （偏好损坏/旧版本脏值）回 -1，避免把 NaN 塞进请求 JSON 被供应商拒
    static float clampTemperature(float t) {
        if (Float.isNaN(t) || Float.isInfinite(t) || t < 0) return -1f;
        return Math.min(t, 2f);
    }

    // 上下文保留条数：0=不限，负数回 0，上限 10000 防脏值让截断逻辑失效
    static int clampContextKeep(int n) {
        if (n < 0) return 0;
        return Math.min(n, 10000);
    }

    // 模型上下文长度：<=0 回默认 1M，上限 10M 防脏值原样显示/落盘
    static int clampContextLength(int n) {
        if (n <= 0) return 1000000;
        return Math.min(n, 10000000);
    }

    // 上下文截断：从最旧丢起直到总字符 <= limit，至少保留最后一条；
    // 截断后头部若是孤儿 tool 消息一并丢（供应商会整轮拒绝）。
    // lengths/roles 与消息一一对应，systemLen 计入总量。返回丢弃条数。
    static int contextDrop(int[] lengths, String[] roles,
                           int systemLen, int limit) {
        if (lengths == null || lengths.length == 0) return 0;
        long total = Math.max(0, systemLen);
        for (int len : lengths) total += Math.max(0, len);
        int drop = 0;
        while (total > limit && lengths.length - drop > 1) {
            total -= Math.max(0, lengths[drop]);
            drop++;
        }
        if (roles != null) {
            // 至少留最后一条：全是孤儿 tool 时也不能把请求丢空
            while (drop < lengths.length - 1 && drop < roles.length
                    && "tool".equals(roles[drop])) drop++;
        }
        return drop;
    }

    // 按模型名推断视觉能力（与 AiConfig.inferModelConfig 同口径）
    static boolean inferVision(String model) {
        String m = model == null ? "" : model.toLowerCase(Locale.US);
        return m.contains("vision") || m.contains("-vl") || m.contains("vl-")
                || m.contains("gpt-4o") || m.contains("gpt-4.1")
                || m.contains("gpt-5") || m.contains("claude")
                || m.contains("gemini") || m.contains("qwen2.5-vl")
                || m.contains("qwen3-vl") || m.contains("glm-4v");
    }

    // 按模型名推断上下文长度，识别不了回默认 1M
    static int inferContext(String model) {
        String m = model == null ? "" : model.toLowerCase(Locale.US);
        // 按 token 边界匹配：旧子串写法会把 132k 误判 32k、21m 误判 1m
        java.util.regex.Matcher mt = java.util.regex.Pattern
                .compile("(?<![0-9.])(\\d+(?:\\.\\d+)?)(k|m)(?![a-z0-9])")
                .matcher(m);
        int best = 0;
        while (mt.find()) {
            double n = Double.parseDouble(mt.group(1));
            int v = (int) Math.round(n * ("m".equals(mt.group(2)) ? 1000000 : 1000));
            if (v >= 4000 && v <= 10000000) best = Math.max(best, v);
        }
        return best == 0 ? 1000000 : best;
    }
}
