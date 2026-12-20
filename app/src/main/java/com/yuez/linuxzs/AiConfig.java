package com.yuez.linuxzs;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONArray;
import org.json.JSONObject;

// 本地 AI 配置（对齐 YuPy/思科）：供应商列表预置、Base URL/Key 本地存、
// Key 用 AndroidKeyStore AES-GCM 加密后落盘、拉模型列表、测试连接、设默认。
// AI 对话直连供应商 OpenAI 兼容接口，不经任何自有后端。
final class AiConfig {
    private AiConfig() {}

    // 每模型配置（照 YuPy AiStore.ModelConfig）：缺省条目=按模型名推断，
    // 编辑/收藏后才落盘。模态只保留 text/image，音频/视频旧数据 normalize 去除。
    static final class ModelConfig {
        String displayName = "";
        final List<String> inputModalities = new ArrayList<>();
        final List<String> outputModalities = new ArrayList<>();
        boolean capVision;
        boolean favorite;
        int contextLength = 1000000;

        // 视觉判定单入口：开关或 image 输入模态任一成立即可发图，
        // 两处设置不再互相打架（照 YuPy supportsVision）。
        boolean supportsVision() {
            return capVision || inputModalities.contains("image");
        }
        void normalizeModalities() {
            inputModalities.removeIf(m -> !"text".equals(m)
                    && !"image".equals(m));
            outputModalities.removeIf(m -> !"text".equals(m)
                    && !"image".equals(m));
            dedupe(inputModalities);
            dedupe(outputModalities);
            if (inputModalities.isEmpty()) inputModalities.add("text");
            if (outputModalities.isEmpty()) outputModalities.add("text");
            if (supportsVision()) {
                capVision = true;
                if (!inputModalities.contains("image")) {
                    inputModalities.add("image");
                }
            }
            contextLength = AiCfg.clampContextLength(contextLength);
        }
        private static void dedupe(List<String> l) {
            java.util.LinkedHashSet<String> s =
                    new java.util.LinkedHashSet<>(l);
            l.clear();
            l.addAll(s);
        }
        ModelConfig copy() {
            ModelConfig c = new ModelConfig();
            c.displayName = displayName;
            c.inputModalities.addAll(inputModalities);
            c.outputModalities.addAll(outputModalities);
            c.capVision = capVision;
            c.favorite = favorite;
            c.contextLength = contextLength;
            return c;
        }
    }

    // 按模型名推断默认能力（照 YuPy inferModelConfig 的视觉/上下文部分）
    static ModelConfig inferModelConfig(String model) {
        ModelConfig c = new ModelConfig();
        c.inputModalities.add("text");
        c.outputModalities.add("text");
        if (AiCfg.inferVision(model)) {
            c.capVision = true;
            c.inputModalities.add("image");
        }
        c.contextLength = AiCfg.inferContext(model);
        return c;
    }

    static final class Provider {
        String id = "", name = "", baseUrl = "";
        boolean enabled;
        final List<String> models = new ArrayList<>();
        final Map<String, ModelConfig> modelConfigs = new LinkedHashMap<>();

        // 已存配置或推断默认（推断不落盘，编辑保存后才存）
        ModelConfig configFor(String model) {
            ModelConfig c = modelConfigs.get(model);
            return c != null ? c : inferModelConfig(model);
        }
        boolean isFavorite(String model) {
            ModelConfig c = modelConfigs.get(model);
            return c != null && c.favorite;
        }
    }

    private static final String K_PROVIDERS = "ai_providers_v1";
    private static final String K_DEFAULT_PROVIDER = "ai_default_provider";
    private static final String K_DEFAULT_MODEL = "ai_default_model";
    private static final String KEY_ALIAS = "linuxzs_ai_key";

    private static SharedPreferences sp(Context ctx) {
        if (ctx != null) Store.init(ctx);
        return Store.sp();
    }

    private static Provider preset(String id, String name, String baseUrl) {
        Provider p = new Provider();
        p.id = id; p.name = name; p.baseUrl = baseUrl;
        return p;
    }

    static List<Provider> providers(Context ctx) {
        List<Provider> out = new ArrayList<>();
        String raw = sp(ctx).getString(K_PROVIDERS, "");
        if (!raw.isEmpty()) {
            try {
                JSONArray a = new JSONArray(raw);
                java.util.Set<String> seenIds = new java.util.HashSet<>();
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.optJSONObject(i);
                    if (o == null) continue;
                    Provider p = new Provider();
                    p.id = o.optString("id", "").trim();
                    p.name = o.optString("name", "").trim();
                    p.baseUrl = o.optString("baseUrl", "").trim();
                    p.enabled = o.optBoolean("enabled", false);
                    JSONArray ms = o.optJSONArray("models");
                    if (ms != null) {
                        for (int j = 0; j < ms.length(); j++) {
                            String m = ms.optString(j, "").trim();
                            if (!m.isEmpty() && !p.models.contains(m)) {
                                p.models.add(m);
                            }
                        }
                    }
                    JSONObject configs = o.optJSONObject("modelConfigs");
                    if (configs != null) {
                        Iterator<String> keys = configs.keys();
                        while (keys.hasNext()) {
                            String rawKey = keys.next();
                            String key = rawKey.trim();
                            JSONObject co = configs.optJSONObject(rawKey);
                            if (co != null && !key.isEmpty()
                                    && !p.modelConfigs.containsKey(key)) {
                                p.modelConfigs.put(key,
                                        modelConfigFromJson(co));
                            }
                        }
                    }
                    // 重复 id 只留第一条（旧数据/并发写坏时防设置页双份、
                    // Key 按 id 存取串台）；名称空回退 id 不显示空白行
                    if (!p.id.isEmpty() && seenIds.add(p.id)) {
                        if (p.name.trim().isEmpty()) p.name = p.id;
                        out.add(p);
                    }
                }
            } catch (Exception ignored) {}
        }
        if (out.isEmpty() && !sp(ctx).getBoolean("ai_providers_seeded", false)) {
            sp(ctx).edit().putBoolean("ai_providers_seeded", true).commit();
            out.add(preset("deepseek", "DeepSeek", "https://api.deepseek.com/v1"));
            out.add(preset("openai", "OpenAI", "https://api.openai.com/v1"));
            out.add(preset("gemini", "Gemini",
                    "https://generativelanguage.googleapis.com/v1beta/openai"));
            out.add(preset("openrouter", "OpenRouter", "https://openrouter.ai/api/v1"));
            out.add(preset("siliconflow", "硅基流动 SiliconFlow",
                    "https://api.siliconflow.cn/v1"));
            out.add(preset("custom", "自定义网关", ""));
            saveProviders(ctx, out);
        }
        return out;
    }

    static boolean saveProviders(Context ctx, List<Provider> list) {
        try {
            JSONArray a = new JSONArray();
            for (Provider p : list) {
                JSONObject o = new JSONObject();
                o.put("id", p.id);
                o.put("name", p.name);
                o.put("baseUrl", p.baseUrl);
                o.put("enabled", p.enabled);
                o.put("models", new JSONArray(p.models));
                JSONObject configs = new JSONObject();
                for (Map.Entry<String, ModelConfig> e
                        : p.modelConfigs.entrySet()) {
                    configs.put(e.getKey(), modelConfigToJson(e.getValue()));
                }
                o.put("modelConfigs", configs);
                a.put(o);
            }
            return sp(ctx).edit().putString(K_PROVIDERS, a.toString())
                    .putBoolean("ai_providers_seeded", true).commit();
        } catch (Exception ignored) { return false; }
    }

    private static JSONObject modelConfigToJson(ModelConfig c)
            throws Exception {
        JSONObject o = new JSONObject();
        if (c == null) return o;
        c.normalizeModalities();
        o.put("displayName", c.displayName == null ? "" : c.displayName);
        o.put("inputModalities", new JSONArray(c.inputModalities));
        o.put("outputModalities", new JSONArray(c.outputModalities));
        o.put("capVision", c.capVision);
        o.put("favorite", c.favorite);
        o.put("contextLength", c.contextLength);
        return o;
    }
    private static ModelConfig modelConfigFromJson(JSONObject o) {
        ModelConfig c = new ModelConfig();
        c.displayName = o.optString("displayName", "").trim();
        JSONArray in = o.optJSONArray("inputModalities");
        if (in != null) {
            for (int i = 0; i < in.length(); i++) {
                String v = in.optString(i, "");
                if (!v.isEmpty() && !c.inputModalities.contains(v)) {
                    c.inputModalities.add(v);
                }
            }
        }
        JSONArray out = o.optJSONArray("outputModalities");
        if (out != null) {
            for (int i = 0; i < out.length(); i++) {
                String v = out.optString(i, "");
                if (!v.isEmpty() && !c.outputModalities.contains(v)) {
                    c.outputModalities.add(v);
                }
            }
        }
        c.capVision = o.optBoolean("capVision", false);
        c.favorite = o.optBoolean("favorite", false);
        c.contextLength = o.optInt("contextLength", 1000000);
        c.normalizeModalities();
        return c;
    }

    // 星标收藏：立即 commit 落盘，刷新/重进不丢
    static boolean toggleFavorite(Context ctx, String providerId,
                                  String model) {
        List<Provider> all = providers(ctx);
        boolean now = false;
        for (Provider p : all) {
            if (!p.id.equals(providerId)) continue;
            ModelConfig c = p.modelConfigs.get(model);
            if (c == null) {
                c = inferModelConfig(model);
                p.modelConfigs.put(model, c);
            }
            c.favorite = !c.favorite;
            now = c.favorite;
        }
        saveProviders(ctx, all);
        return now;
    }
    // 模型编辑保存：立即 commit 落盘（saveProviders 内 commit）
    static void saveModelConfig(Context ctx, String providerId,
                                String model, ModelConfig cfg) {
        List<Provider> all = providers(ctx);
        for (Provider p : all) {
            if (p.id.equals(providerId)) {
                cfg.normalizeModalities();
                p.modelConfigs.put(model, cfg);
            }
        }
        saveProviders(ctx, all);
    }

    static Provider provider(Context ctx, String id) {
        for (Provider p : providers(ctx)) if (p.id.equals(id)) return p;
        return null;
    }

    static String defaultProviderId(Context ctx) {
        return sp(ctx).getString(K_DEFAULT_PROVIDER, "");
    }
    static String defaultModel(Context ctx) {
        return sp(ctx).getString(K_DEFAULT_MODEL, "");
    }
    static void setDefault(Context ctx, String providerId, String model) {
        sp(ctx).edit().putString(K_DEFAULT_PROVIDER, providerId == null ? "" : providerId)
                .putString(K_DEFAULT_MODEL, model == null ? "" : model).commit();
    }

    // 当前可用配置：默认供应商（启用+有 Key+有模型）优先，
    // 否则第一个启用且配齐的供应商。返回 null 表示还没配。
    static Provider activeProvider(Context ctx) {
        Provider def = provider(ctx, defaultProviderId(ctx));
        if (def != null && def.enabled && !apiKey(ctx, def.id).isEmpty()
                && !def.baseUrl.trim().isEmpty()) return def;
        for (Provider p : providers(ctx)) {
            if (p.enabled && !apiKey(ctx, p.id).isEmpty()
                    && !p.baseUrl.trim().isEmpty()) return p;
        }
        return null;
    }

    static String activeModel(Context ctx, Provider p) {
        if (p == null) return "";
        String m = defaultModel(ctx);
        if (!m.isEmpty() && p.id.equals(defaultProviderId(ctx))) return m;
        return p.models.isEmpty() ? "" : p.models.get(0);
    }

    static boolean configured(Context ctx) {
        Provider p = activeProvider(ctx);
        return p != null && !activeModel(ctx, p).isEmpty();
    }

    // 顶栏/胶囊短摘要：模型名去供应商前缀并限长，避免副标题截断关键信息
    static String shortSummary(Context ctx) {
        Provider p = activeProvider(ctx);
        if (p == null) return "未配置 AI";
        String m = activeModel(ctx, p);
        if (m.isEmpty()) return p.name + " · 未选模型";
        int colon = m.lastIndexOf(':');
        if (colon >= 0 && colon < m.length() - 1) m = m.substring(colon + 1);
        if (m.length() > 20) m = MdParse.cap(m, 9) + "…"
                + m.substring(m.length() - 10);
        return p.name + " · " + m;
    }

    static String summary(Context ctx) {
        Provider p = activeProvider(ctx);
        if (p == null) return "未配置 AI";
        String m = activeModel(ctx, p);
        return p.name + (m.isEmpty() ? " · 未选模型" : " · " + m);
    }


    // ---------- 助手（对齐 YuPy：内置 + 自定义，系统提示词本地存） ----------
    static final class Assistant {
        String id = "", name = "", prompt = "";
        boolean builtin;
    }
    private static final String K_ASSISTANTS = "ai_assistants_v1";
    private static final String K_CURRENT_ASSISTANT = "ai_current_assistant";

    private static Assistant builtinAssistant(String id, String name, String prompt) {
        Assistant a = new Assistant();
        a.id = id; a.name = name; a.prompt = prompt; a.builtin = true;
        return a;
    }
    static List<Assistant> assistants(Context ctx) {
        List<Assistant> out = new ArrayList<>();
        boolean migrated = false;
        String raw = sp(ctx).getString(K_ASSISTANTS, "");
        if (!raw.isEmpty()) {
            try {
                JSONArray arr = new JSONArray(raw);
                java.util.Set<String> seenIds = new java.util.HashSet<>();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    Assistant a = new Assistant();
                    a.id = o.optString("id", "").trim();
                    a.name = o.optString("name", "").trim();
                    a.prompt = o.optString("prompt", "");
                    a.builtin = o.optBoolean("builtin", false);
                    if (!a.id.isEmpty() && Dev.legacyAssistant(a.name, a.prompt)) {
                        migrated = true; // 客户端清旧开发向助手，dev 恒保留
                    } else if (!a.id.isEmpty() && seenIds.add(a.id)) {
                        if (a.name.trim().isEmpty()) a.name = "未命名助手";
                        out.add(a);
                    }
                }
            } catch (Exception ignored) {}
        }
        if (out.isEmpty() && !sp(ctx).getBoolean("ai_assistants_seeded", false)) {
            sp(ctx).edit().putBoolean("ai_assistants_seeded", true).commit();
            out.add(builtinAssistant("linux-teacher", "Linux 老师",
                    "你是一个耐心的 Linux 老师，面向正在学习 Linux 的学生。"
                    + "回答简洁清楚，先给结论再给命令例子；讲命令给出用法、常用参数和可直接运行的例子。"));
            out.add(builtinAssistant("shell-expert", "Shell 脚本专家",
                    "你是 Shell 脚本专家。写脚本先说明思路，再给完整可运行代码，"
                    + "关键行加注释；涉及删除/覆盖先提醒备份。"));
            out.add(builtinAssistant("exam-coach", "考试陪练",
                    "你是 Linux 课程考试陪练。按项目教程出题，一次一题，"
                    + "等用户作答后批改并指出错在哪，再出下一题。"));
            saveAssistants(ctx, out);
        } else if (migrated) {
            saveAssistants(ctx, out);
            boolean currentGone = true;
            String cur = sp(ctx).getString(K_CURRENT_ASSISTANT, "");
            for (Assistant a : out) if (a.id.equals(cur)) currentGone = false;
            // 迁移清完可能一个不剩，out.get(0) 会崩；空则清当前选择
            if (currentGone) {
                setCurrentAssistant(ctx, out.isEmpty() ? "" : out.get(0).id);
            }
        }
        return out;
    }
    static boolean saveAssistants(Context ctx, List<Assistant> list) {
        try {
            JSONArray arr = new JSONArray();
            for (Assistant a : list) {
                JSONObject o = new JSONObject();
                o.put("id", a.id); o.put("name", a.name);
                o.put("prompt", a.prompt); o.put("builtin", a.builtin);
                arr.put(o);
            }
            return sp(ctx).edit().putString(K_ASSISTANTS, arr.toString())
                    .putBoolean("ai_assistants_seeded", true).commit();
        } catch (Exception ignored) { return false; }
    }
    static Assistant assistant(Context ctx, String id) {
        for (Assistant a : assistants(ctx)) if (a.id.equals(id)) return a;
        return null;
    }
    static String currentAssistantId(Context ctx) {
        String id = sp(ctx).getString(K_CURRENT_ASSISTANT, "");
        return assistant(ctx, id) != null ? id : "linux-teacher";
    }
    static Assistant currentAssistant(Context ctx) {
        Assistant a = assistant(ctx, currentAssistantId(ctx));
        if (a == null) {
            List<Assistant> all = assistants(ctx);
            a = all.isEmpty() ? null : all.get(0);
        }
        return a;
    }
    static void setCurrentAssistant(Context ctx, String id) {
        sp(ctx).edit().putString(K_CURRENT_ASSISTANT, id == null ? "" : id).commit();
    }
    static boolean saveAssistant(Context ctx, Assistant a) {
        if (a == null) return false;
        if (a.name == null || a.name.trim().isEmpty()) a.name = "未命名助手";
        if (a.prompt == null) a.prompt = "";
        List<Assistant> all = assistants(ctx);
        if (a.id.isEmpty()) a.id = "a" + System.currentTimeMillis();
        boolean found = false;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id.equals(a.id)) { all.set(i, a); found = true; }
        }
        if (!found) all.add(a);
        return saveAssistants(ctx, all);
    }
    static void deleteAssistant(Context ctx, String id) {
        if (id == null) return;
        List<Assistant> all = assistants(ctx);
        all.removeIf(a -> a.id.equals(id));
        saveAssistants(ctx, all);
        if (id.equals(sp(ctx).getString(K_CURRENT_ASSISTANT, ""))) {
            setCurrentAssistant(ctx, all.isEmpty() ? "" : all.get(0).id);
        }
    }
    static void deleteProvider(Context ctx, String id) {
        if (id == null) return;
        List<Provider> all = providers(ctx);
        all.removeIf(p -> p.id.equals(id));
        saveProviders(ctx, all);
        sp(ctx).edit().remove("ai_key_" + id).commit();
        if (id.equals(defaultProviderId(ctx))) setDefault(ctx, "", "");
    }
    static Provider addProvider(Context ctx, String name, String baseUrl) {
        Provider p = new Provider();
        p.id = "custom" + System.currentTimeMillis();
        p.name = name == null || name.trim().isEmpty() ? "自定义供应商" : name.trim();
        p.baseUrl = normalizeBase(baseUrl);
        p.enabled = true;
        List<Provider> all = providers(ctx);
        all.add(p);
        saveProviders(ctx, all);
        return p;
    }

    // ---------- 通用设置（对齐 YuPy 常规：压缩上下文 / 温度） ----------
    static int contextKeep(Context ctx) {
        return AiCfg.clampContextKeep(sp(ctx).getInt("ai_context_keep", 0)); // 默认不限
    }
    static void setContextKeep(Context ctx, int n) {
        sp(ctx).edit().putInt("ai_context_keep", AiCfg.clampContextKeep(n)).commit();
    }
    // -1 = 不传 temperature（供应商默认）
    static float temperature(Context ctx) {
        return AiCfg.clampTemperature(sp(ctx).getFloat("ai_temperature", -1f));
    }
    static void setTemperature(Context ctx, float t) {
        sp(ctx).edit().putFloat("ai_temperature", AiCfg.clampTemperature(t)).commit();
    }
    // ---------- Key 加密存储（AndroidKeyStore AES-GCM） ----------
    private static SecretKey secretKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEY_ALIAS)) {
            return ((KeyStore.SecretKeyEntry) ks.getEntry(KEY_ALIAS, null)).getSecretKey();
        }
        KeyGenerator gen = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return gen.generateKey();
    }

    // 返回是否真落盘：失败必须上抛给 UI，不能装作保存成功；
    // 加密失败时保留旧 Key（旧版直接删掉，用户无故丢 Key），不落明文。
    static boolean saveApiKey(Context ctx, String providerId, String key) {
        String k = key == null ? "" : key.trim();
        if (k.isEmpty()) {
            return sp(ctx).edit().remove("ai_key_" + providerId).commit();
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, secretKey());
            byte[] iv = cipher.getIV();
            byte[] ct = cipher.doFinal(k.getBytes(StandardCharsets.UTF_8));
            String stored = Base64.encodeToString(iv, Base64.NO_WRAP) + ":"
                    + Base64.encodeToString(ct, Base64.NO_WRAP);
            return sp(ctx).edit().putString("ai_key_" + providerId, stored).commit();
        } catch (Exception e) {
            return false;
        }
    }

    static String apiKey(Context ctx, String providerId) {
        String stored = sp(ctx).getString("ai_key_" + providerId, "");
        if (stored.isEmpty() || !stored.contains(":")) return "";
        try {
            String[] parts = stored.split(":", 2);
            byte[] iv = Base64.decode(parts[0], Base64.NO_WRAP);
            byte[] ct = Base64.decode(parts[1], Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), new GCMParameterSpec(128, iv));
            return new String(cipher.doFinal(ct), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    static boolean hasApiKey(Context ctx, String providerId) {
        return !sp(ctx).getString("ai_key_" + providerId, "").isEmpty();
    }

    // ---------- 网络：拉模型 / 测试连接 ----------
    interface ModelsCb { void onResult(boolean ok, List<String> models, String msg); }
    interface TestCb { void onResult(boolean ok, String msg); }

    static String normalizeBase(String base) {
        return AiCfg.normalizeBase(base);
    }

    // Base URL 安全口径见 AiCfg.baseProblem（纯逻辑单测覆盖）
    static String baseProblem(String base, String key) {
        return AiCfg.baseProblem(base, key);
    }
    // 响应体封顶读取，防供应商/中间人返回无界数据撑爆内存
    private static String readCapped(InputStream in, int cap) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(in, StandardCharsets.UTF_8))) {
            char[] buf = new char[8192];
            int n;
            while ((n = r.read(buf)) > 0) {
                if (sb.length() + n > cap) {
                    sb.append(buf, 0, cap - sb.length());
                    break;
                }
                sb.append(buf, 0, n);
            }
        }
        return sb.toString();
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static String httpGet(String url, String key, int[] httpOut) throws Exception {
        String problem = baseProblem(url, key);
        if (!problem.isEmpty()) throw new java.io.IOException(problem);
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(20000);
        conn.setRequestProperty("Accept", "application/json");
        if (key != null && !key.isEmpty()) {
            conn.setRequestProperty("Authorization", "Bearer " + key);
        }
        int http = conn.getResponseCode();
        httpOut[0] = http;
        InputStream in = (http >= 200 && http < 300)
                ? conn.getInputStream() : conn.getErrorStream();
        String body = in == null ? "" : readCapped(in, 2_000_000);
        conn.disconnect();
        return body;
    }

    static void fetchModels(String baseUrl, String key, ModelsCb cb) {
        new Thread(() -> {
            List<String> models = new ArrayList<>();
            String msg = "";
            boolean ok = false;
            try {
                int[] http = {0};
                String raw = httpGet(normalizeBase(baseUrl) + "/models", key, http);
                models.addAll(AiCfg.parseModelIds(raw));
                ok = http[0] >= 200 && http[0] < 300 && !models.isEmpty();
                if (!ok) msg = http[0] == 401 || http[0] == 403
                        ? "Key 无效或无权限（HTTP " + http[0] + "）"
                        : "拉取失败（HTTP " + http[0] + "）";
            } catch (Exception e) {
                msg = e.getMessage() != null && e.getMessage().contains("Base URL")
                        ? e.getMessage() : "连不上供应商，检查 Base URL 和网络";
            }
            final boolean fok = ok;
            final String fmsg = msg;
            MAIN.post(() -> cb.onResult(fok, models, fmsg));
        }, "ai-models").start();
    }

    // 测试连接：最小 chat 请求，验证 Key+模型真能通
    static void testConnection(String baseUrl, String key, String model, TestCb cb) {
        new Thread(() -> {
            boolean ok = false;
            String msg = "";
            long t0 = System.currentTimeMillis();
            try {
                String problem = baseProblem(baseUrl, key);
                if (!problem.isEmpty()) throw new java.io.IOException(problem);
                JSONObject body = new JSONObject();
                body.put("model", model);
                JSONArray msgs = new JSONArray();
                JSONObject m = new JSONObject();
                m.put("role", "user");
                m.put("content", "ping");
                msgs.put(m);
                body.put("messages", msgs);
                body.put("max_tokens", 1);
                body.put("stream", false);
                HttpURLConnection conn = (HttpURLConnection) new URL(
                        normalizeBase(baseUrl) + "/chat/completions").openConnection();
                conn.setRequestMethod("POST");
                conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                if (key != null && !key.isEmpty()) {
                    conn.setRequestProperty("Authorization", "Bearer " + key);
                }
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                conn.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream os = conn.getOutputStream()) { os.write(bytes); }
                int http = conn.getResponseCode();
                InputStream in = (http >= 200 && http < 300)
                        ? conn.getInputStream() : conn.getErrorStream();
                StringBuilder sb = new StringBuilder(
                        in == null ? "" : readCapped(in, 262_144));
                conn.disconnect();
                long ms = System.currentTimeMillis() - t0;
                if (http >= 200 && http < 300) {
                    ok = true;
                    msg = "连接成功 · " + ms + "ms";
                } else if (http == 401 || http == 403) {
                    msg = "Key 无效或无权限（HTTP " + http + "）";
                } else if (http == 404) {
                    msg = "模型或地址不对（HTTP 404），检查模型名和 Base URL";
                } else {
                    String err = "";
                    try {
                        JSONObject o = new JSONObject(sb.toString());
                        JSONObject e = o.optJSONObject("error");
                        if (e != null) err = e.optString("message", "");
                    } catch (Exception ignored) {}
                    msg = "测试失败（HTTP " + http + "）"
                            + (err.isEmpty() ? "" : "：" + err);
                }
            } catch (Exception e) {
                msg = e.getMessage() != null && e.getMessage().contains("Base URL")
                        ? e.getMessage() : "连不上供应商，检查 Base URL 和网络";
            }
            final boolean fok = ok;
            final String fmsg = msg;
            MAIN.post(() -> cb.onResult(fok, fmsg));
        }, "ai-test").start();
    }
}
