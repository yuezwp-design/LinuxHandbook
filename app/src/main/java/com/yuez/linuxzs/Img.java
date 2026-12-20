package com.yuez.linuxzs;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

// 头像加载：内存 + 磁盘缓存（QQ 头像 q.qlogo.cn 等），圆形裁剪。
// 规则：先放首字母占位，加载成功才替换；失败保留占位，永不空白。
final class Img {
    private Img() {}
    private static final Map<String, Bitmap> MEM = new ConcurrentHashMap<>();
    private static final Map<String, Bitmap> PLACEHOLDERS = new ConcurrentHashMap<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final java.util.concurrent.ExecutorService POOL =
            Executors.newFixedThreadPool(3);

    static void circle(ImageView iv) {
        iv.setClipToOutline(true);
        iv.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                int w = view.getWidth(), h = view.getHeight();
                if (w <= 0 || h <= 0) { outline.setEmpty(); return; }
                int d = Math.min(w, h);
                outline.setOval((w - d) / 2, (h - d) / 2, (w + d) / 2, (h + d) / 2);
            }
        });
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
    }

    // 首字母占位图：主色底 + 白字，加载失败/无头像时显示，不留空白圆。
    static Bitmap placeholder(String name) {
        String letter = "?";
        if (name != null) {
            String s = name.trim();
            if (!s.isEmpty()) {
                // 首字符按码点取，emoji/生僻字不切半个代理对出乱码
                int end = Character.charCount(s.codePointAt(0));
                letter = s.substring(0, end).toUpperCase(java.util.Locale.ROOT);
            }
        }
        String key = letter + (Theme.dark ? "|d" : "|l");
        Bitmap hit = PLACEHOLDERS.get(key);
        if (hit != null) return hit;
        int size = 140;
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bmp);
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(Theme.gradA);
        cv.drawCircle(size / 2f, size / 2f, size / 2f, bg);
        Paint tx = new Paint(Paint.ANTI_ALIAS_FLAG);
        tx.setColor(0xFFFFFFFF);
        tx.setTextSize(size * 0.44f);
        tx.setTypeface(Typeface.DEFAULT_BOLD);
        tx.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = tx.getFontMetrics();
        cv.drawText(letter, size / 2f, size / 2f - (fm.ascent + fm.descent) / 2f, tx);
        if (PLACEHOLDERS.size() >= 64) PLACEHOLDERS.clear();
        PLACEHOLDERS.put(key, bmp);
        return bmp;
    }

    static void load(Context ctx, ImageView iv, String url) {
        load(ctx, iv, url, null);
    }

    static void load(Context ctx, ImageView iv, String url, Bitmap placeholderBmp) {
        if (iv == null) return;
        String u = url == null ? "" : url.trim();
        iv.setTag(u);
        if (!u.isEmpty()) {
            Bitmap hit = MEM.get(u);
            if (hit != null) { iv.setImageBitmap(hit); return; }
        }
        if (placeholderBmp != null) iv.setImageBitmap(placeholderBmp);
        // 只拉 https 头像：http/file 等 scheme 一律保留占位，不发请求
        if (!u.startsWith("https://") || ctx == null) return;
        File dir = new File(ctx.getFilesDir(), "avatars");
        File f = new File(dir, md5(u) + ".v3.img");
        POOL.execute(() -> {
            Bitmap bmp = null;
            try {
                if (f.exists() && f.length() > 0
                        && System.currentTimeMillis() - f.lastModified() < 7L*24*3600*1000) {
                    bmp = decodeFileCapped(f);
                    if (bmp == null || bmp.getWidth() <= 0) {
                        // 缓存损坏（旧版并发写坏）删掉重拉，不拿坏缓存挡路
                        bmp = null;
                        try { f.delete(); } catch (Exception ignored2) {}
                    }
                }
                for (int attempt = 0; bmp == null && attempt < 3; attempt++) {
                    if (attempt > 0) { try { Thread.sleep(600L * attempt); } catch (Exception ignored2) {} }
                    HttpURLConnection conn = null;
                    try {
                        // 手动跟重定向且只跟 https：自动跟随会被 302
                        // 降级到 http 明文拉头像
                        String cur = u;
                        for (int hop = 0; hop < 4; hop++) {
                            conn = (HttpURLConnection) new URL(cur).openConnection();
                            conn.setConnectTimeout(10000);
                            conn.setReadTimeout(10000);
                            conn.setInstanceFollowRedirects(false);
                            conn.setRequestProperty("Accept", "image/*");
                            conn.setRequestProperty("User-Agent",
                                    "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/130 Mobile Safari/537.36");
                            int code = conn.getResponseCode();
                            if (code == 301 || code == 302 || code == 303
                                    || code == 307 || code == 308) {
                                String loc = conn.getHeaderField("Location");
                                conn.disconnect();
                                conn = null;
                                if (loc == null || !loc.startsWith("https://")) break;
                                cur = loc;
                                continue;
                            }
                            break;
                        }
                        if (conn == null) continue;
                        if (conn.getResponseCode() == 200) {
                            try (InputStream in = conn.getInputStream()) {
                                byte[] bytes = readAll(in);
                                if (bytes != null && bytes.length > 0) {
                                    Bitmap decoded = decodeCapped(bytes);
                                    if (decoded != null && decoded.getWidth() > 0) {
                                        bmp = decoded;
                                        if (!dir.exists()) dir.mkdirs();
                                        // 临时文件 + rename，避免多页并发写坏缓存
                                        File tmp = new File(dir, f.getName() + ".tmp"
                                                + Thread.currentThread().getId());
                                        try (FileOutputStream fos = new FileOutputStream(tmp)) {
                                            fos.write(bytes);
                                        }
                                        if (!tmp.renameTo(f)) {
                                            try { tmp.delete(); } catch (Exception ignored2) {}
                                        }
                                    }
                                }
                            }
                        }
                    } finally {
                        if (conn != null) conn.disconnect();
                    }
                }
            } catch (Exception ignored) {}
            if (bmp != null) {
                // 头像内存缓存设上限，防长会话/多头像无界增长（磁盘缓存仍在）
                if (MEM.size() >= 24) MEM.clear();
                MEM.put(u, bmp);
                final Bitmap fb = bmp;
                MAIN.post(() -> { if (u.equals(iv.getTag())) iv.setImageBitmap(fb); });
            }
            // 失败：占位图已在 ImageView 上，不动它，绝不空白
        });
    }

    // 头像上限 2MB、解码边长上限 512：防超大图/图片炸弹撑爆内存
    private static byte[] readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            if (out.size() + n > 2_000_000) return null;
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
    private static Bitmap decodeCapped(byte[] bytes) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight);
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
    }
    private static Bitmap decodeFileCapped(File f) {
        if (f.length() > 2_000_000) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight);
        return BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
    }
    private static int sampleSize(int w, int h) {
        int s = 1;
        while (w / (s * 2) >= 512 || h / (s * 2) >= 512) s *= 2;
        return s;
    }
    private static String md5(String s) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format(java.util.Locale.US, "%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(s.hashCode());
        }
    }
}
