package com.yuez.linuxzs;

import java.io.BufferedReader;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.TreeMap;
import org.json.JSONArray;
import org.json.JSONObject;

// AI 流式响应纯逻辑（无 Android 依赖，可 JVM 单测）：
// SSE 事件读取 / usage 解析 / tool_calls 分片拼接 / 重试等待 / 错误人话化。
// AiActivity 只做网络与 UI，解析口径全部收口到这里，改一处两端一致。
final class AiStream {
    private AiStream() {}

    // SSE 事件读取：一个事件可由多行 data: 组成（规范以空行分发，
    // 多行以 \n 拼接）。兼容不发空行的供应商：已积累成完整 JSON 时，
    // 下一条 data: 开新事件先把上一条分发出去。
    // 注释行(:开头)/event:/id:/retry: 忽略；单事件超上限整条丢弃防 OOM。
    static final class SseReader {
        private final BufferedReader r;
        private final StringBuilder raw;
        private final int rawCap;
        private final ArrayDeque<String> queue = new ArrayDeque<>();
        private final StringBuilder buf = new StringBuilder();
        private boolean eof;
        private boolean overflow;

        SseReader(BufferedReader r, StringBuilder raw, int rawCap) {
            this.r = r; this.raw = raw; this.rawCap = rawCap;
        }

        String next() throws java.io.IOException {
            while (queue.isEmpty() && !eof) {
                String line = r.readLine();
                // 个别供应商/网关在流首带 UTF-8 BOM，不剥则首条 data: 被整行忽略
                if (line != null && line.startsWith("\uFEFF")) line = line.substring(1);
                if (line == null) {
                    eof = true;
                    flush();
                    break;
                }
                if (raw != null && raw.length() < rawCap) {
                    int room = rawCap - raw.length();
                    raw.append(line.length() + 1 <= room ? line + "\n"
                            : line.substring(0, Math.max(0, room - 1)) + "\n");
                }
                if (line.isEmpty()) { flush(); continue; }
                if (line.startsWith(":")) continue;
                if (!line.startsWith("data:")) continue;
                String v = line.substring(5);
                if (v.startsWith(" ")) v = v.substring(1);
                String vt = v.trim();
                if (buf.length() > 0 && completeJson(buf.toString())
                        && (vt.startsWith("{") || "[DONE]".equals(vt))) {
                    flush();
                }
                if (overflow) {
                    // 已超限事件只等空行/新事件边界，不再积累
                    if (vt.startsWith("{") || "[DONE]".equals(vt)) {
                        overflow = false;
                        buf.setLength(0);
                    } else {
                        continue;
                    }
                }
                if (buf.length() + v.length() + 1 > rawCap) {
                    overflow = true;
                    buf.setLength(0);
                    continue;
                }
                if (buf.length() > 0) buf.append('\n');
                buf.append(v);
            }
            return queue.poll();
        }

        private void flush() {
            overflow = false;
            if (buf.length() == 0) return;
            queue.add(buf.toString().trim());
            buf.setLength(0);
        }

        private static boolean completeJson(String t) {
            t = t.trim();
            if (!t.startsWith("{") || !t.endsWith("}")) return false;
            try { new JSONObject(t); return true; }
            catch (Exception e) { return false; }
        }
    }

    // tool_calls 分片拼接：index -> [id, name, arguments]。
    // arguments 分片只追加；id/name 后到覆盖先到（空不覆盖）。
    // index 畸形（负数/过大）钳制，防供应商脏数据撑爆 TreeMap 键空间展示顺序。
    static void mergeToolCallParts(TreeMap<Integer, String[]> parts, JSONArray tcs) {
        if (parts == null || tcs == null) return;
        for (int i = 0; i < tcs.length(); i++) {
            JSONObject tc = tcs.optJSONObject(i);
            if (tc == null) continue;
            int idx = tc.optInt("index", i);
            if (idx < 0) idx = i;
            if (idx > 64) continue;
            String[] cur = parts.get(idx);
            if (cur == null) { cur = new String[]{"", "", ""}; parts.put(idx, cur); }
            String id = tc.optString("id", "");
            // id/name 封顶防脏供应商塞超长串撑爆会话存储
            if (!id.isEmpty() && id.length() <= 128) cur[0] = id;
            JSONObject fn = tc.optJSONObject("function");
            if (fn != null) {
                String nm = fn.optString("name", "");
                if (!nm.isEmpty() && nm.length() <= 128) cur[1] = nm;
                String args = fn.optString("arguments", "");
                // 单个调用参数上限 200K，防无界拼接
                if (cur[2].length() < 200_000) {
                    cur[2] += args.length() > 200_000 - cur[2].length()
                            ? args.substring(0, 200_000 - cur[2].length()) : args;
                }
            }
        }
    }

    static String toolCallsJson(TreeMap<Integer, String[]> parts) {
        if (parts == null || parts.isEmpty()) return "";
        try {
            JSONArray arr = new JSONArray();
            for (Map.Entry<Integer, String[]> e : parts.entrySet()) {
                String[] v = e.getValue();
                if (v == null || v.length < 3 || v[1] == null
                        || v[1].isEmpty()) continue;
                if (v[0] == null) v[0] = "";
                if (v[2] == null) v[2] = "";
                JSONObject tc = new JSONObject();
                tc.put("id", v[0].isEmpty() ? "call_" + e.getKey() : v[0]);
                tc.put("type", "function");
                JSONObject fn = new JSONObject();
                fn.put("name", v[1]);
                fn.put("arguments", v[2].isEmpty() ? "{}" : v[2]);
                tc.put("function", fn);
                arr.put(tc);
            }
            return arr.length() == 0 ? "" : arr.toString();
        } catch (Exception e) { return ""; }
    }

    // token 只认供应商真 usage（请求 include_usage）：解析
    // prompt/completion/total + 缓存字段（DeepSeek hit/miss、OpenAI
    // prompt_tokens_details.cached_tokens、cache_read_input_tokens 等）。
    // 无 usage 返回 false 标 —，绝不按字数估算冒充。
    // out = {prompt, completion, total, cached(-1 未返回)}
    static boolean parseUsage(String usageJson, long[] out) {
        if (out == null || out.length < 4) return false;
        out[0] = 0; out[1] = 0; out[2] = 0; out[3] = -1;
        if (usageJson == null || usageJson.isEmpty()) return false;
        try {
            JSONObject u = new JSONObject(usageJson);
            long prompt = u.optLong("prompt_tokens", -1);
            boolean anthropicStyle = false;
            if (prompt < 0) {
                prompt = u.optLong("input_tokens", -1);
                anthropicStyle = prompt >= 0;
            }
            long completion = u.optLong("completion_tokens", -1);
            if (completion < 0) completion = u.optLong("output_tokens", -1);
            if (prompt < 0 && completion < 0 && !u.has("total_tokens")) return false;
            long cached = -1;
            String[] cacheKeys = {"prompt_cache_hit_tokens",
                    "cache_read_input_tokens", "cached_tokens",
                    "prompt_cache_hit", "cache_hit_tokens"};
            for (String k : cacheKeys) {
                if (u.has(k)) { cached = u.optLong(k, -1); break; }
            }
            if (cached < 0) {
                JSONObject det = u.optJSONObject("prompt_tokens_details");
                if (det == null) det = u.optJSONObject("input_tokens_details");
                if (det != null && det.has("cached_tokens")) {
                    cached = det.optLong("cached_tokens", -1);
                }
            }
            if (cached < 0 && u.has("prompt_cache_miss_tokens") && prompt >= 0) {
                cached = Math.max(0,
                        prompt - u.optLong("prompt_cache_miss_tokens", 0));
            }
            long cacheCreate = u.optLong("cache_creation_input_tokens", 0);
            if (anthropicStyle) {
                prompt = Math.max(0, prompt)
                        + Math.max(0, cached) + Math.max(0, cacheCreate);
            }
            // 脏 usage 钳到 1 亿防相加溢出/显示荒谬数（真值远小于此）
            out[0] = Math.min(100_000_000L, Math.max(0, prompt));
            out[1] = Math.min(100_000_000L, Math.max(0, completion));
            out[2] = Math.min(200_000_000L, u.optLong("total_tokens", 0));
            if (out[2] <= 0 || out[2] < Math.max(out[0], out[1])) {
                out[2] = out[0] + out[1];
            }
            out[3] = cached < 0 ? -1 : Math.min(cached, out[0]);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // Retry-After 秒数优先，封顶 20s、下限 500ms；无头/日期格式则 2s/4s 退避
    static long retryWaitMs(String retryAfter, int attempt) {
        if (retryAfter != null) {
            try {
                long sec = Long.parseLong(retryAfter.trim());
                // 先钳秒数再乘：sec 极大时 sec*1000 溢出成负数会误落 500ms 下限
                if (sec >= 0) return Math.max(500L, Math.min(20L, sec) * 1000L);
            } catch (NumberFormatException ignored) {}
        }
        return attempt <= 1 ? 2000L : 4000L; // attempt 脏值(0/负)按首次退避
    }

    static String humanError(String msg, int http) {
        String m = msg == null ? "" : msg.trim();
        if (m.contains("UnknownHost") || m.contains("Unable to resolve")) {
            return "网络解析失败，检查网络后重试";
        }
        if (m.isEmpty() || m.length() > 120 || m.contains("<")
                || m.contains("Exception")) {
            if (http == 429) return "问得太频繁了，稍等一会儿再试";
            if (http == 401 || http == 403) return "API Key 无效或无权限，检查 AI 设置";
            if (http == 404) return "接口或模型不存在，检查 Base URL 与模型名";
            if (http == 400) return "请求参数不被供应商接受，检查模型与设置";
            if (http >= 500 && http < 600) {
                return "供应商服务异常（" + http + "），稍后再试";
            }
            return "AI 服务暂时不可用，稍后再试";
        }
        // 供应商短消息原样透传前压掉换行/控制字符，防多行脏文本撑爆提示区
        return m.replaceAll("[\\u0000-\\u001F\\u007F-\\u009F]+", " ").trim();
    }
}
