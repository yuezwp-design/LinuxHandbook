package com.yuez.linuxzs;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

// 统一自绘图标：24 网格、1.8 线宽、圆头圆角，全页同一绘制风格（替代字形图标，
// 避免不同字体字形大小/基线不一致）。尺寸由布局决定，图标在视图内居中缩放。
final class IconView extends View {
    private String name;
    private int color;
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);

    IconView(Context ctx, String name, int color) {
        super(ctx);
        this.name = name;
        this.color = color;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        fill.setStyle(Paint.Style.FILL);
    }

    void setIcon(String name, int color) {
        this.name = name;
        this.color = color;
        invalidate();
    }

    @Override protected void onDraw(Canvas cv) {
        super.onDraw(cv);
        float size = Math.min(getWidth(), getHeight());
        if (size <= 0) return;
        float ox = (getWidth() - size) / 2f;
        float oy = (getHeight() - size) / 2f;
        float u = size / 24f;
        // 光学归一：满格/实心图标视觉偏大，绕中心微缩；描边线宽反补偿，
        // 保证所有图标实际线宽一致（1.8 网格单位），不因缩放变细。
        float opt = opticalScale(name);
        if (opt != 1f) {
            cv.save();
            cv.scale(opt, opt, getWidth() / 2f, getHeight() / 2f);
        }
        stroke.setColor(color);
        stroke.setStrokeWidth(1.8f * u / opt);
        fill.setColor(color);
        switch (name == null ? "" : name) {
            case "home": {
                cv.drawPath(path(u, ox, oy, 3.5f, 10.5f, 12, 3.5f, 20.5f, 10.5f), stroke);
                cv.drawPath(path(u, ox, oy, 5.5f, 8.8f, 5.5f, 20.5f, 18.5f, 20.5f, 18.5f, 8.8f), stroke);
                cv.drawPath(path(u, ox, oy, 9.5f, 20.5f, 9.5f, 14.5f, 14.5f, 14.5f, 14.5f, 20.5f), stroke);
                break;
            }
            case "grid": {
                roundRect(cv, u, ox, oy, 4, 4, 10.5f, 10.5f);
                roundRect(cv, u, ox, oy, 13.5f, 4, 20, 10.5f);
                roundRect(cv, u, ox, oy, 4, 13.5f, 10.5f, 20);
                roundRect(cv, u, ox, oy, 13.5f, 13.5f, 20, 20);
                break;
            }
            case "book": {
                Path p = new Path();
                p.moveTo(ox + 12 * u, oy + 6.5f * u);
                p.cubicTo(ox + 10.2f * u, oy + 5 * u, ox + 7.4f * u, oy + 4.4f * u,
                        ox + 4.5f * u, oy + 4.4f * u);
                p.lineTo(ox + 4.5f * u, oy + 18.8f * u);
                p.cubicTo(ox + 7.4f * u, oy + 18.8f * u, ox + 10.2f * u, oy + 19.4f * u,
                        ox + 12 * u, oy + 20.5f * u);
                p.cubicTo(ox + 13.8f * u, oy + 19.4f * u, ox + 16.6f * u, oy + 18.8f * u,
                        ox + 19.5f * u, oy + 18.8f * u);
                p.lineTo(ox + 19.5f * u, oy + 4.4f * u);
                p.cubicTo(ox + 16.6f * u, oy + 4.4f * u, ox + 13.8f * u, oy + 5 * u,
                        ox + 12 * u, oy + 6.5f * u);
                cv.drawPath(p, stroke);
                line(cv, u, ox, oy, 12, 6.5f, 12, 20.5f);
                break;
            }
            case "star": case "starFill": {
                Path p = starPath(u, ox, oy);
                cv.drawPath(p, "starFill".equals(name) ? fill : stroke);
                break;
            }
            case "user": {
                cv.drawCircle(ox + 12 * u, oy + 8 * u, 3.8f * u, stroke);
                Path p = new Path();
                p.arcTo(new RectF(ox + 4.5f * u, oy + 13.5f * u,
                        ox + 19.5f * u, oy + 26 * u), 180, 180, false);
                cv.drawPath(p, stroke);
                break;
            }
            case "terminal": {
                roundRect(cv, u, ox, oy, 3, 4.5f, 21, 19.5f);
                cv.drawPath(path(u, ox, oy, 6.5f, 9, 10, 12, 6.5f, 15), stroke);
                line(cv, u, ox, oy, 12.5f, 15.5f, 17.5f, 15.5f);
                break;
            }
            case "moon": {
                // Feather moon 双圆弧：外圆心(12,12)r9，内圆心(16,8)r7
                Path p = new Path();
                p.arcTo(new RectF(ox + 3 * u, oy + 3 * u, ox + 21 * u, oy + 21 * u),
                        5, 260, false);
                p.arcTo(new RectF(ox + 9 * u, oy + 1 * u, ox + 23 * u, oy + 15 * u),
                        226, -182, false);
                p.close();
                cv.drawPath(p, stroke);
                break;
            }
            case "sun": {
                cv.drawCircle(ox + 12 * u, oy + 12 * u, 3.8f * u, stroke);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI * i / 4;
                    float x1 = 12 + (float) (6.2 * Math.cos(a));
                    float y1 = 12 + (float) (6.2 * Math.sin(a));
                    float x2 = 12 + (float) (8.4 * Math.cos(a));
                    float y2 = 12 + (float) (8.4 * Math.sin(a));
                    line(cv, u, ox, oy, x1, y1, x2, y2);
                }
                break;
            }
            case "shuffle": {
                // Feather shuffle：两条交叉箭头，间断处留白避免糊成一团
                cv.drawPath(path(u, ox, oy, 16, 3.5f, 20.5f, 3.5f, 20.5f, 8), stroke);
                line(cv, u, ox, oy, 4, 20, 20.5f, 3.5f);
                cv.drawPath(path(u, ox, oy, 20.5f, 16, 20.5f, 20.5f, 16, 20.5f), stroke);
                line(cv, u, ox, oy, 15, 15, 20.5f, 20.5f);
                line(cv, u, ox, oy, 4, 4, 9, 9);
                break;
            }
            case "search": {
                cv.drawCircle(ox + 10.5f * u, oy + 10.5f * u, 6 * u, stroke);
                line(cv, u, ox, oy, 15, 15, 20.5f, 20.5f);
                break;
            }
            case "sparkle": {
                Path p = new Path();
                p.moveTo(ox + 12 * u, oy + 3 * u);
                p.lineTo(ox + 13.9f * u, oy + 10.1f * u);
                p.lineTo(ox + 21 * u, oy + 12 * u);
                p.lineTo(ox + 13.9f * u, oy + 13.9f * u);
                p.lineTo(ox + 12 * u, oy + 21 * u);
                p.lineTo(ox + 10.1f * u, oy + 13.9f * u);
                p.lineTo(ox + 3 * u, oy + 12 * u);
                p.lineTo(ox + 10.1f * u, oy + 10.1f * u);
                p.close();
                cv.drawPath(p, fill);
                break;
            }
            case "chevL":
                cv.drawPath(path(u, ox, oy, 14.5f, 5, 8, 12, 14.5f, 19), stroke);
                break;
            case "chevR":
                cv.drawPath(path(u, ox, oy, 9.5f, 5, 16, 12, 9.5f, 19), stroke);
                break;
            case "close":
                line(cv, u, ox, oy, 6, 6, 18, 18);
                line(cv, u, ox, oy, 18, 6, 6, 18);
                break;
            case "check":
                cv.drawPath(path(u, ox, oy, 5, 12.5f, 10, 17.5f, 19, 7), stroke);
                break;
            case "info": {
                cv.drawCircle(ox + 12 * u, oy + 12 * u, 8.5f * u, stroke);
                line(cv, u, ox, oy, 12, 11, 12, 16.5f);
                cv.drawCircle(ox + 12 * u, oy + 7.8f * u, 1.05f * u, fill);
                break;
            }
            case "copy": {
                roundRect(cv, u, ox, oy, 9, 9, 20, 20);
                Path p = new Path();
                p.moveTo(ox + 15 * u, oy + 9 * u);
                p.lineTo(ox + 15 * u, oy + 6.5f * u);
                p.quadTo(ox + 15 * u, oy + 4 * u, ox + 12.5f * u, oy + 4 * u);
                p.lineTo(ox + 6.5f * u, oy + 4 * u);
                p.quadTo(ox + 4 * u, oy + 4 * u, ox + 4 * u, oy + 6.5f * u);
                p.lineTo(ox + 4 * u, oy + 15 * u);
                cv.drawPath(p, stroke);
                break;
            }
            case "quote": {
                // 引用：左竖条 + 两行文字
                line(cv, u, ox, oy, 5, 5, 5, 19);
                line(cv, u, ox, oy, 10, 9, 19, 9);
                line(cv, u, ox, oy, 10, 15, 16, 15);
                break;
            }
            case "play": {
                Path p = path(u, ox, oy, 8, 5.5f, 18.5f, 12, 8, 18.5f);
                p.close();
                cv.drawPath(p, fill);
                break;
            }
            case "send": {
                Path p = path(u, ox, oy, 3.5f, 11.5f, 20.5f, 4, 16.5f, 20, 12, 14.5f, 3.5f, 11.5f);
                p.close();
                cv.drawPath(p, stroke);
                line(cv, u, ox, oy, 12, 14.5f, 20.5f, 4);
                break;
            }
            case "stop":
                cv.drawRoundRect(new RectF(ox + 7 * u, oy + 7 * u, ox + 17 * u, oy + 17 * u),
                        2 * u, 2 * u, fill);
                break;
            case "history": {
                Path p = new Path();
                p.arcTo(new RectF(ox + 4.5f * u, oy + 4.5f * u, ox + 19.5f * u, oy + 19.5f * u),
                        -115, 300, false);
                cv.drawPath(p, stroke);
                cv.drawPath(path(u, ox, oy, 4, 4.5f, 4.2f, 9, 8.8f, 8.6f), stroke);
                cv.drawPath(path(u, ox, oy, 12, 8, 12, 12.5f, 15.5f, 14.5f), stroke);
                break;
            }
            case "plus":
                line(cv, u, ox, oy, 12, 5, 12, 19);
                line(cv, u, ox, oy, 5, 12, 19, 12);
                break;
            case "trash": {
                cv.drawPath(path(u, ox, oy, 5, 7, 6.5f, 20, 17.5f, 20, 19, 7), stroke);
                line(cv, u, ox, oy, 4, 7, 20, 7);
                cv.drawPath(path(u, ox, oy, 9.5f, 7, 9.5f, 4.5f, 14.5f, 4.5f, 14.5f, 7), stroke);
                line(cv, u, ox, oy, 10, 11, 10.5f, 16.5f);
                line(cv, u, ox, oy, 14, 11, 13.5f, 16.5f);
                break;
            }
            case "alert": {
                Path p = path(u, ox, oy, 12, 4, 21, 19.5f, 3, 19.5f);
                p.close();
                cv.drawPath(p, stroke);
                line(cv, u, ox, oy, 12, 10, 12, 14.5f);
                cv.drawCircle(ox + 12 * u, oy + 17.2f * u, 1.15f * u, fill);
                break;
            }
            case "dots": {
                cv.drawCircle(ox + 5.5f * u, oy + 12 * u, 1.6f * u, fill);
                cv.drawCircle(ox + 12 * u, oy + 12 * u, 1.6f * u, fill);
                cv.drawCircle(ox + 18.5f * u, oy + 12 * u, 1.6f * u, fill);
                break;
            }
            case "keyboard": {
                roundRect(cv, u, ox, oy, 3, 7, 21, 17);
                for (int r = 0; r < 2; r++) {
                    for (int c = 0; c < 4; c++) {
                        cv.drawCircle(ox + (7 + c * 3.4f) * u, oy + (10.5f + r * 3.4f) * u,
                                0.78f * u, fill);
                    }
                }
                break;
            }
            case "paste": {
                roundRect(cv, u, ox, oy, 6, 5, 18, 20.5f);
                roundRect(cv, u, ox, oy, 9.5f, 3, 14.5f, 7);
                line(cv, u, ox, oy, 9.5f, 12, 14.5f, 12);
                line(cv, u, ox, oy, 9.5f, 15.5f, 14.5f, 15.5f);
                break;
            }
            case "expand": {
                // 全屏编辑：四角外扩箭头
                cv.drawPath(path(u, ox, oy, 4, 9, 4, 4, 9, 4), stroke);
                cv.drawPath(path(u, ox, oy, 15, 4, 20, 4, 20, 9), stroke);
                cv.drawPath(path(u, ox, oy, 20, 15, 20, 20, 15, 20), stroke);
                cv.drawPath(path(u, ox, oy, 9, 20, 4, 20, 4, 15), stroke);
                break;
            }
            case "square": {
                roundRect(cv, u, ox, oy, 5, 5, 19, 19);
                break;
            }
            case "checkSquare": {
                roundRect(cv, u, ox, oy, 5, 5, 19, 19);
                cv.drawPath(path(u, ox, oy, 8.5f, 12.5f, 11, 15.5f, 16, 9), stroke);
                break;
            }
            case "select": {
                line(cv, u, ox, oy, 8, 4.5f, 8, 19.5f);
                line(cv, u, ox, oy, 5.5f, 4.5f, 10.5f, 4.5f);
                line(cv, u, ox, oy, 5.5f, 19.5f, 10.5f, 19.5f);
                line(cv, u, ox, oy, 13.5f, 8, 19, 8);
                line(cv, u, ox, oy, 13.5f, 12, 19, 12);
                line(cv, u, ox, oy, 13.5f, 16, 17, 16);
                break;
            }
            case "server": {
                roundRect(cv, u, ox, oy, 4, 4, 20, 10);
                roundRect(cv, u, ox, oy, 4, 14, 20, 20);
                cv.drawCircle(ox + 7.5f * u, oy + 7 * u, 1.05f * u, fill);
                cv.drawCircle(ox + 7.5f * u, oy + 17 * u, 1.05f * u, fill);
                line(cv, u, ox, oy, 11, 7, 16.5f, 7);
                line(cv, u, ox, oy, 11, 17, 16.5f, 17);
                break;
            }
            case "bot": {
                roundRect(cv, u, ox, oy, 4.5f, 8, 19.5f, 20);
                line(cv, u, ox, oy, 12, 8, 12, 4.5f);
                cv.drawCircle(ox + 12 * u, oy + 4 * u, 1.2f * u, fill);
                cv.drawCircle(ox + 9 * u, oy + 13.5f * u, 1.25f * u, fill);
                cv.drawCircle(ox + 15 * u, oy + 13.5f * u, 1.25f * u, fill);
                line(cv, u, ox, oy, 9.5f, 17.5f, 14.5f, 17.5f);
                break;
            }
            case "shield": {
                Path p = new Path();
                p.moveTo(ox + 12 * u, oy + 3.5f * u);
                p.lineTo(ox + 19 * u, oy + 6 * u);
                p.lineTo(ox + 19 * u, oy + 11.5f * u);
                p.cubicTo(ox + 19 * u, oy + 16.5f * u, ox + 16 * u, oy + 19.2f * u,
                        ox + 12 * u, oy + 20.5f * u);
                p.cubicTo(ox + 8 * u, oy + 19.2f * u, ox + 5 * u, oy + 16.5f * u,
                        ox + 5 * u, oy + 11.5f * u);
                p.lineTo(ox + 5 * u, oy + 6 * u);
                p.close();
                cv.drawPath(p, stroke);
                cv.drawPath(path(u, ox, oy, 9, 12, 11.2f, 14.2f, 15.2f, 9.8f), stroke);
                break;
            }
            case "plug": {
                line(cv, u, ox, oy, 9, 3.5f, 9, 8);
                line(cv, u, ox, oy, 15, 3.5f, 15, 8);
                cv.drawPath(path(u, ox, oy, 6.5f, 8, 17.5f, 8, 17.5f, 12,
                        12, 15.5f, 6.5f, 12, 6.5f, 8), stroke);
                line(cv, u, ox, oy, 12, 15.5f, 12, 20.5f);
                break;
            }
            case "folder": {
                Path p = new Path();
                p.moveTo(ox + 3.5f * u, oy + 6.5f * u);
                p.lineTo(ox + 9.5f * u, oy + 6.5f * u);
                p.lineTo(ox + 11.5f * u, oy + 9 * u);
                p.lineTo(ox + 20.5f * u, oy + 9 * u);
                p.lineTo(ox + 20.5f * u, oy + 18.5f * u);
                p.lineTo(ox + 3.5f * u, oy + 18.5f * u);
                p.close();
                cv.drawPath(p, stroke);
                break;
            }
            case "fileText": {
                cv.drawPath(path(u, ox, oy, 6, 3.5f, 14, 3.5f, 18.5f, 8,
                        18.5f, 20.5f, 6, 20.5f, 6, 3.5f), stroke);
                cv.drawPath(path(u, ox, oy, 14, 3.5f, 14, 8, 18.5f, 8), stroke);
                line(cv, u, ox, oy, 9, 12.5f, 15.5f, 12.5f);
                line(cv, u, ox, oy, 9, 16.5f, 15.5f, 16.5f);
                break;
            }
            case "pen": {
                cv.drawPath(path(u, ox, oy, 4.5f, 19.5f, 5.8f, 15.2f,
                        16.8f, 4.2f, 19.8f, 7.2f, 8.8f, 18.2f, 4.5f, 19.5f), stroke);
                line(cv, u, ox, oy, 14.5f, 6.5f, 17.5f, 9.5f);
                break;
            }
            case "cpu": {
                roundRect(cv, u, ox, oy, 7, 7, 17, 17);
                roundRect(cv, u, ox, oy, 10.5f, 10.5f, 13.5f, 13.5f);
                for (int i = 0; i < 3; i++) {
                    float o = 9 + i * 3;
                    line(cv, u, ox, oy, o, 3.5f, o, 7);
                    line(cv, u, ox, oy, o, 17, o, 20.5f);
                    line(cv, u, ox, oy, 3.5f, o, 7, o);
                    line(cv, u, ox, oy, 17, o, 20.5f, o);
                }
                break;
            }
            case "activity": {
                cv.drawPath(path(u, ox, oy, 3.5f, 12, 8, 12, 10.5f, 5.5f,
                        14, 18.5f, 16.5f, 12, 20.5f, 12), stroke);
                break;
            }
            case "network": {
                cv.drawCircle(ox + 12 * u, oy + 12 * u, 8.5f * u, stroke);
                Path p = new Path();
                p.moveTo(ox + 12 * u, oy + 3.5f * u);
                p.cubicTo(ox + 8.5f * u, oy + 7 * u, ox + 8.5f * u, oy + 17 * u,
                        ox + 12 * u, oy + 20.5f * u);
                p.cubicTo(ox + 15.5f * u, oy + 17 * u, ox + 15.5f * u, oy + 7 * u,
                        ox + 12 * u, oy + 3.5f * u);
                cv.drawPath(p, stroke);
                line(cv, u, ox, oy, 4, 9, 20, 9);
                line(cv, u, ox, oy, 4, 15, 20, 15);
                break;
            }
            case "archive": {
                roundRect(cv, u, ox, oy, 3.5f, 4.5f, 20.5f, 9);
                cv.drawPath(path(u, ox, oy, 5.5f, 9, 5.5f, 19.5f, 18.5f, 19.5f, 18.5f, 9), stroke);
                line(cv, u, ox, oy, 9.5f, 13, 14.5f, 13);
                break;
            }
            case "package": {
                cv.drawPath(path(u, ox, oy, 12, 3.5f, 20, 8, 20, 16.5f,
                        12, 20.5f, 4, 16.5f, 4, 8, 12, 3.5f), stroke);
                cv.drawPath(path(u, ox, oy, 4, 8, 12, 12, 20, 8), stroke);
                line(cv, u, ox, oy, 12, 12, 12, 20.5f);
                break;
            }
            case "wrench": {
                Path p = new Path();
                p.arcTo(new RectF(ox + 4 * u, oy + 3.5f * u, ox + 15 * u, oy + 14.5f * u),
                        -50, 250, false);
                p.lineTo(ox + 19.5f * u, oy + 19.5f * u);
                cv.drawPath(p, stroke);
                line(cv, u, ox, oy, 10.5f, 12.5f, 16, 18);
                break;
            }
            case "code": {
                cv.drawPath(path(u, ox, oy, 8.5f, 7, 4, 12, 8.5f, 17), stroke);
                cv.drawPath(path(u, ox, oy, 15.5f, 7, 20, 12, 15.5f, 17), stroke);
                line(cv, u, ox, oy, 13.5f, 5, 10.5f, 19);
                break;
            }
            case "braces": {
                cv.drawPath(path(u, ox, oy, 9.5f, 4, 7.5f, 5.5f, 7.5f, 10,
                        5, 12, 7.5f, 14, 7.5f, 18.5f, 9.5f, 20), stroke);
                cv.drawPath(path(u, ox, oy, 14.5f, 4, 16.5f, 5.5f, 16.5f, 10,
                        19, 12, 16.5f, 14, 16.5f, 18.5f, 14.5f, 20), stroke);
                break;
            }
            case "settings": {
                cv.drawCircle(ox + 12 * u, oy + 12 * u, 3.2f * u, stroke);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI * i / 4;
                    float x1 = 12 + (float) (6.0 * Math.cos(a));
                    float y1 = 12 + (float) (6.0 * Math.sin(a));
                    float x2 = 12 + (float) (8.6 * Math.cos(a));
                    float y2 = 12 + (float) (8.6 * Math.sin(a));
                    line(cv, u, ox, oy, x1, y1, x2, y2);
                }
                break;
            }
            default: {
                cv.drawCircle(ox + 12 * u, oy + 12 * u, 7 * u, stroke);
                break;
            }
        }
        if (opt != 1f) cv.restore();
    }

    // 各图标光学缩放：sparkle 实心满格最显大；keyboard 横宽；copy/paste/select 线条密
    private static float opticalScale(String name) {
        if (name == null) return 1f;
        switch (name) {
            case "sparkle": return 0.80f;
            case "home": case "grid": case "book": case "user": return 0.94f;
            case "star": case "starFill": return 0.92f;
            case "moon": case "sun": case "shuffle": return 0.94f;
            case "folder": case "archive": case "package": return 0.95f;
            case "keyboard": return 0.92f;
            case "copy": case "paste": case "select": return 0.94f;
            case "terminal": return 0.94f;
            case "chevL": case "chevR": return 0.92f;
            default: return 1f;
        }
    }

    private Path path(float u, float ox, float oy, float... pts) {
        Path p = new Path();
        for (int i = 0; i + 1 < pts.length; i += 2) {
            float x = ox + pts[i] * u;
            float y = oy + pts[i + 1] * u;
            if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
        }
        return p;
    }

    private void line(Canvas cv, float u, float ox, float oy,
                      float x1, float y1, float x2, float y2) {
        cv.drawLine(ox + x1 * u, oy + y1 * u, ox + x2 * u, oy + y2 * u, stroke);
    }

    private void roundRect(Canvas cv, float u, float ox, float oy,
                           float l, float t, float r, float b) {
        cv.drawRoundRect(new RectF(ox + l * u, oy + t * u, ox + r * u, oy + b * u),
                2.4f * u, 2.4f * u, stroke);
    }

    private Path starPath(float u, float ox, float oy) {
        float[][] pts = {{12, 2.8f}, {14.9f, 8.7f}, {21.2f, 9.6f}, {16.6f, 14},
                {17.7f, 20.2f}, {12, 17.2f}, {6.3f, 20.2f}, {7.4f, 14}, {2.8f, 9.6f}, {9.1f, 8.7f}};
        Path p = new Path();
        for (int i = 0; i < pts.length; i++) {
            float x = ox + pts[i][0] * u;
            float y = oy + pts[i][1] * u;
            if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
        }
        p.close();
        return p;
    }
}
