package com.yuez.linuxzs;

import android.content.SharedPreferences;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

// AI 会话本地存储：prefs ai_sessions / ai_current / ai_deleted_ids / ai_synced_ids。
// 主聊天 id=main、普通会话 kind=chat、终端会话 kind=terminal；全部只存本地。
// 消息带 display（气泡短标题，如「分析命令 ls」）。
final class AiStore {
    private AiStore() {}

    static final class Msg {
        String role;
        String content;
        String display; // 可空：气泡显示文案，空则显示 content
        String toolCalls = ""; // assistant 的 tool_calls JSON（本地存）
        String toolCallId = ""; // role=tool 对应的 tool_call_id
        String reasoning = ""; // 思考过程（默认收起显示）
        long thinkMs = 0;
        boolean interrupted = false; // 生成/工具中断后恢复的未完成消息
        // 本轮 token 统计（真 usage，随消息持久化，历史恢复一致显示）：
        // steps=请求数+工具调用数；prompt/cached=末次请求上下文/缓存；
        // completion/genMs=本轮合计（tok/s 分子/分母）。usageKnown=false
        // 表示供应商没返回 usage，显示 — 不编造。旧消息 steps=0 不显示。
        int usageSteps = 0;
        long usagePrompt = 0;
        long usageCompletion = 0;
        long usageCached = -1; // -1=缓存字段未返回
        long usageGenMs = 0;
        boolean usageKnown = false;
        Msg(String role, String content, String display) {
            this.role = role;
            this.content = content == null ? "" : content;
            this.display = display == null ? "" : display;
        }
        String bubbleText() {
            if (!display.isEmpty()) return display;
            return deriveDisplay(content);
        }
    }

    static final class Sess {
        String id = "";
        String title = "新对话";
        String kind = ""; // main / chat / terminal
        long ts = 0;      // 秒
        final List<Msg> messages = new ArrayList<>();
        boolean isTerminal() {
            return "terminal".equals(kind) || "terminal".equals(id)
                    || id.startsWith("terminal_");
        }
        boolean isMain() { return "main".equals(id); }
    }

    // 分析类长提示词首行形如【分析命令 ls】，据此还原短气泡
    static String deriveDisplay(String content) {
        if (content == null) return "";
        String first = content;
        int nl = content.indexOf('\n');
        // nl==0（首行空）时旧写法 first=全文，【标题】在第二行识别不到
        String trimmed = content.trim();
        int tnl = trimmed.indexOf('\n');
        first = tnl >= 0 ? trimmed.substring(0, tnl) : trimmed;
        first = first.trim();
        if (first.startsWith("【") && first.endsWith("】") && first.length() <= 60) {
            return first.substring(1, first.length() - 1);
        }
        return content;
    }

    private static List<Sess> cache;
    // 增量存储：每会话一条 ai_sess_<id> + ai_sess_index 顺序表。
    // 旧版 saveAll 每次把全部 50 条会话序列化成一个大字符串 commit，
    // 长历史下每轮回复都全量重写；现在只写变化的那条。
    private static final java.util.Map<String, String> savedJson =
            new java.util.HashMap<>();

    static List<Sess> load() {
        if (cache != null) return cache;
        List<Sess> out = new ArrayList<>();
        boolean[] migrated = {false};
        String index = Store.sp().getString("ai_sess_index", "");
        if (index != null && !index.isEmpty()) {
            try {
                JSONArray ids = new JSONArray(index);
                java.util.Set<String> seenIds = new HashSet<>();
                for (int i = 0; i < ids.length(); i++) {
                    String id = ids.optString(i, "");
                    // 索引损坏出现重复 id 时只载一次，防历史列表双份
                    if (id.isEmpty() || !seenIds.add(id)) continue;
                    String raw = Store.sp().getString("ai_sess_" + id, "");
                    if (raw == null || raw.isEmpty()) continue;
                    Sess sess = parseSess(new JSONObject(raw), migrated);
                    if (sess != null) {
                        out.add(sess);
                        savedJson.put(id, raw);
                    }
                }
            } catch (Exception ignored) {}
            cache = out;
            if (migrated[0]) saveAll(out);
            return out;
        }
        String raw = Store.sp().getString("ai_sessions", "");
        if (raw == null || raw.isEmpty()) { cache = out; return out; }
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Sess sess = parseSess(o, migrated);
                if (sess != null) out.add(sess);
            }
        } catch (Exception ignored) {}
        cache = out;
        saveAll(out); // 迁移到增量格式（saveAll 成功后清旧键）
        return out;
    }

    static Sess parseSess(JSONObject o, boolean[] migrated) {
        Sess s = new Sess();
        s.id = o.optString("id", "");
        s.title = o.optString("title", "新对话");
        s.kind = o.optString("kind", "");
        s.ts = o.optLong("ts", 0);
        JSONArray ms = o.optJSONArray("messages");
        if (ms != null) {
            for (int j = 0; j < ms.length(); j++) {
                JSONObject m = ms.optJSONObject(j);
                if (m == null) continue;
                String rawRole = m.optString("role", "");
                String role = "assistant".equals(rawRole) ? "assistant"
                        : "tool".equals(rawRole) ? "tool" : "user";
                String content = m.optString("content", "");
                String tc = m.optString("tool_calls", "");
                String display = m.optString("display", "");
                if (!Dev.DEV) {
                    if ("tool".equals(role)) { migrated[0] = true; continue; }
                    if (!tc.isEmpty() || !m.optString("tool_call_id", "").isEmpty()) {
                        migrated[0] = true; tc = "";
                    }
                    String stripped = Dev.stripToolCall(content);
                    if (!stripped.equals(content)) migrated[0] = true;
                    content = stripped;
                    display = Dev.stripToolCall(display);
                }
                if (content.isEmpty() && tc.isEmpty()
                        && m.optInt("usage_steps", 0) <= 0
                        && m.optString("reasoning", "").isEmpty()) {
                    if (!Dev.DEV) migrated[0] = true;
                    continue;
                }
                Msg msg = new Msg(role, content, display);
                msg.toolCalls = tc;
                msg.toolCallId = Dev.DEV ? m.optString("tool_call_id", "") : "";
                msg.reasoning = m.optString("reasoning", "");
                msg.thinkMs = m.optLong("think_ms", 0);
                msg.interrupted = m.optBoolean("interrupted", false);
                msg.usageSteps = m.optInt("usage_steps", 0);
                msg.usagePrompt = m.optLong("usage_prompt", 0);
                msg.usageCompletion = m.optLong("usage_completion", 0);
                msg.usageCached = m.optLong("usage_cached", -1);
                msg.usageGenMs = m.optLong("usage_gen_ms", 0);
                msg.usageKnown = m.optBoolean("usage_known", false);
                s.messages.add(msg);
            }
        }
        if (s.id.isEmpty()) return null;
        if (!Dev.DEV && s.messages.isEmpty() && !s.isMain()) {
            migrated[0] = true;
            return null;
        }
        return s;
    }

    static String sessJson(Sess s) throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", s.id);
        o.put("title", s.title);
        o.put("kind", s.kind);
        o.put("ts", s.ts);
        JSONArray ms = new JSONArray();
        for (Msg m : s.messages) {
            if (!Dev.DEV && "tool".equals(m.role)) continue;
            JSONObject mo = new JSONObject();
            mo.put("role", m.role);
            mo.put("content", m.content);
            if (!m.display.isEmpty()) mo.put("display", m.display);
            if (Dev.DEV && !m.toolCalls.isEmpty()) mo.put("tool_calls", m.toolCalls);
            if (Dev.DEV && !m.toolCallId.isEmpty()) mo.put("tool_call_id", m.toolCallId);
            if (!m.reasoning.isEmpty()) mo.put("reasoning", m.reasoning);
            if (m.thinkMs > 0) mo.put("think_ms", m.thinkMs);
            if (m.interrupted) mo.put("interrupted", true);
            if (m.usageSteps > 0) {
                mo.put("usage_steps", m.usageSteps);
                mo.put("usage_prompt", m.usagePrompt);
                mo.put("usage_completion", m.usageCompletion);
                mo.put("usage_cached", m.usageCached);
                mo.put("usage_gen_ms", m.usageGenMs);
                mo.put("usage_known", m.usageKnown);
            }
            ms.put(mo);
        }
        o.put("messages", ms);
        return o.toString();
    }

    static void saveAll(List<Sess> sessions) {
        try {
            SharedPreferences.Editor e = Store.sp().edit();
            JSONArray ids = new JSONArray();
            java.util.Set<String> keep = new HashSet<>();
            for (Sess s : sessions) {
                ids.put(s.id);
                keep.add(s.id);
                String json = sessJson(s);
                if (!json.equals(savedJson.get(s.id))) {
                    e.putString("ai_sess_" + s.id, json); // 只写变化的会话
                    savedJson.put(s.id, json);
                }
            }
            for (String oldId : new ArrayList<>(savedJson.keySet())) {
                if (!keep.contains(oldId)) {
                    e.remove("ai_sess_" + oldId);
                    savedJson.remove(oldId);
                }
            }
            e.putString("ai_sess_index", ids.toString());
            e.remove("ai_sessions"); // 旧全量键迁移后清除
            e.commit(); // 实时落盘：杀进程不丢
            cache = sessions;
        } catch (Exception ignored) {}
    }

    static Sess find(List<Sess> sessions, String id) {
        if (id == null || sessions == null) return null;
        for (Sess s : sessions) if (id.equals(s.id)) return s;
        return null;
    }

    /** 写入/更新一条会话（置顶逻辑由排序决定），空消息不落盘，保留最近 50 条。 */
    static void upsert(Sess sess) { upsert(sess, true); }

    static void upsert(Sess sess, boolean setCurrent) {
        if (sess == null || sess.id.isEmpty() || sess.messages.isEmpty()) return;
        List<Sess> list = load();
        Sess old = find(list, sess.id);
        if (old != null) list.remove(old);
        sess.ts = System.currentTimeMillis() / 1000;
        sess.title = titleOf(sess);
        list.add(0, sess);
        while (list.size() > 50) list.remove(list.size() - 1);
        saveAll(list);
        if (setCurrent) {
            Store.sp().edit().putString("ai_current", sess.id).commit();
        }
    }

    /** 清空当前对话：保留会话本身（id/kind/标题），只清消息落盘。 */
    static void upsertEmpty(Sess sess) {
        if (sess == null || sess.id.isEmpty()) return;
        List<Sess> list = load();
        Sess old = find(list, sess.id);
        if (old != null) list.remove(old);
        sess.ts = System.currentTimeMillis() / 1000;
        list.add(0, sess);
        while (list.size() > 50) list.remove(list.size() - 1);
        saveAll(list);
        Store.sp().edit().putString("ai_current", sess.id).apply();
    }

    static void removeLocal(String id) {
        clearDraft(id);
        List<Sess> list = load();
        Sess s = find(list, id);
        if (s != null) {
            list.remove(s);
            saveAll(list);
        }
    }

    static String titleOf(Sess s) {
        if (s == null) return "新对话";
        if (s.isMain()) return "主聊天";
        if (s.isTerminal()) return terminalTitle(s.id);
        for (Msg m : s.messages) {
            if ("user".equals(m.role)) {
                String t = m.bubbleText().replaceAll("[\\u0000-\\u001F\\u007F-\\u009F]+", " ").trim();
                if (!t.isEmpty()) {
                    if (t.length() <= 40) return t;
                    int cut = Character.isHighSurrogate(t.charAt(39)) ? 39 : 40;
                    return t.substring(0, cut);
                }
            }
        }
        return "新对话";
    }

    static String terminalTitle(String id) {
        long sec = 0;
        if (id != null && id.startsWith("terminal_")) {
            String rest = id.substring("terminal_".length());
            int us = rest.indexOf('_');
            if (us > 0) rest = rest.substring(0, us);
            try { sec = Long.parseLong(rest); } catch (Exception ignored) {}
            if (sec > 100000000000L) sec = sec / 1000; // 毫秒时间戳
        }
        // 脏 id 时间戳超 2100 年回当前时间，防 sec*1000 溢出显示假日期
        if (sec <= 0 || sec > 4102444800L) {
            sec = System.currentTimeMillis() / 1000;
        }
        String when = new SimpleDateFormat("MM月dd日 HH:mm", Locale.CHINA)
                .format(new Date(sec * 1000));
        return "终端协助 " + when;
    }

    static String fmtTime(long sec) {
        // 毫秒时间戳误存时先换算（与 terminalTitle 同口径），
        // sec*1000 溢出/脏数据时不显示 1970 类假时间
        if (sec > 100000000000L && sec <= 4102444800000L) sec = sec / 1000;
        if (sec <= 0 || sec > 4102444800L) return ""; // 2100-01-01
        return new SimpleDateFormat("MM月dd日 HH:mm", Locale.CHINA)
                .format(new Date(sec * 1000));
    }

    /** 历史排序：主聊天置顶，其次普通对话，最后终端归档；组内按时间倒序。 */
    static void sortForHistory(List<Sess> list) {
        if (list == null) return;
        list.removeIf(java.util.Objects::isNull);
        Collections.sort(list, (a, b) -> {
            int ra = rank(a), rb = rank(b);
            if (ra != rb) return ra - rb;
            return Long.compare(b.ts, a.ts);
        });
    }
    private static int rank(Sess s) {
        if (s.isMain()) return 0;
        if (s.isTerminal()) return 2;
        return 1;
    }

    // ---------- 已删 id 集 ----------
    static Set<String> idSet(String key) {
        Set<String> set = new HashSet<>();
        String raw = Store.sp().getString(key, "");
        if (raw == null || raw.isEmpty()) return set;
        try {
            JSONArray a = new JSONArray(raw);
            for (int i = 0; i < a.length(); i++) {
                String v = a.optString(i, "");
                if (!v.isEmpty()) set.add(v);
            }
        } catch (Exception ignored) {}
        return set;
    }
    static void saveIdSet(String key, Set<String> set) {
        if (key == null || set == null) return;
        List<String> list = new ArrayList<>();
        for (String v : set) if (v != null && !v.isEmpty()) list.add(v);
        while (list.size() > 200) list.remove(0);
        Store.sp().edit().putString(key, new JSONArray(list).toString()).apply();
    }
    static void markDeleted(List<String> ids) {
        if (ids == null || ids.isEmpty()) return;
        Set<String> set = idSet("ai_deleted_ids");
        for (String id : ids) if (id != null && !id.isEmpty()) set.add(id);
        saveIdSet("ai_deleted_ids", set);
    }
    static void unmarkDeleted(String id) {
        Set<String> set = idSet("ai_deleted_ids");
        if (set.remove(id)) saveIdSet("ai_deleted_ids", set);
    }
    // ---------- 未完成轮次草稿（流式/工具执行中实时落盘） ----------
    // 独立于会话消息：生成中节流同步写入，正常完成即清除；意外中断/
    // 杀进程后打开会话时由 AiActivity 恢复成未完成消息。
    static final class Draft {
        String state = ""; // waiting / streaming / tool
        String content = "";
        String reasoning = "";
        String tool = "";
        long thinkMs = 0;
        long ts = 0;
    }
    static void saveDraft(String sessId, String state, String content,
                          String reasoning, long thinkMs, String tool) {
        if (sessId == null || sessId.isEmpty()) return;
        if (!Dev.DEV) { // 客户端草稿不存工具态
            if ("tool".equals(state)) state = "streaming";
            tool = "";
        }
        try {
            JSONObject o = new JSONObject();
            o.put("state", state == null ? "" : state);
            o.put("content", content == null ? "" : content);
            o.put("reasoning", reasoning == null ? "" : reasoning);
            o.put("think_ms", thinkMs);
            o.put("tool", tool == null ? "" : tool);
            o.put("ts", System.currentTimeMillis());
            Store.sp().edit().putString("ai_draft_" + sessId, o.toString())
                    .commit(); // 同步落盘，杀进程可恢复
        } catch (Exception ignored) {}
    }
    static Draft loadDraft(String sessId) {
        if (sessId == null || sessId.isEmpty()) return null;
        String raw = Store.sp().getString("ai_draft_" + sessId, "");
        if (raw == null || raw.isEmpty()) return null;
        try {
            JSONObject o = new JSONObject(raw);
            Draft d = new Draft();
            d.state = o.optString("state", "");
            d.content = o.optString("content", "");
            d.reasoning = o.optString("reasoning", "");
            d.tool = o.optString("tool", "");
            if (!Dev.DEV && ("tool".equals(d.state) || !d.tool.isEmpty())) {
                d.tool = "";
                if (d.content.isEmpty() && d.reasoning.isEmpty()) {
                    clearDraft(sessId);
                    return null;
                }
                d.state = "streaming";
                saveDraft(sessId, d.state, d.content, d.reasoning,
                        o.optLong("think_ms", 0), "");
            }
            d.thinkMs = o.optLong("think_ms", 0);
            d.ts = o.optLong("ts", 0);
            return d;
        } catch (Exception e) { return null; }
    }
    static void clearDraft(String sessId) {
        if (sessId == null || sessId.isEmpty()) return;
        Store.sp().edit().remove("ai_draft_" + sessId).commit();
    }

    static String newChatId() {
        return "c" + System.currentTimeMillis()
                + (1000 + (int) (Math.random() * 9000));
    }
    static String newTerminalId() {
        return "terminal_" + (System.currentTimeMillis() / 1000)
                + "_" + (1000 + (int) (Math.random() * 9000));
    }
}
