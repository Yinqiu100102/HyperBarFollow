package com.hbf.hyperui;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/** 导航栏图标。 */
public final class Icons {

    private Icons() {
    }

    public static void draw(Canvas canvas, int index, float cx, float cy, float size, int color, Paint p) {
        p.reset();
        p.setAntiAlias(true);
        p.setColor(color);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        float s = size / 2f;
        switch (index) {
            case 0:
                home(canvas, cx, cy, s, p);
                break;
            case 1:
                tune(canvas, cx, cy, s, p);
                break;
            case 2:
                hex(canvas, cx, cy, s, p);
                break;
            default:
                info(canvas, cx, cy, s, p);
                break;
        }
    }

    private static void home(Canvas canvas, float cx, float cy, float s, Paint p) {
        Path path = new Path();
        float w = s * 0.92f;
        float bottom = cy + s * 0.82f;
        float roof = cy - s * 0.86f;
        float bodyTop = cy - s * 0.02f;
        path.moveTo(cx, roof);
        path.lineTo(cx + w, bodyTop + s * 0.12f);
        path.lineTo(cx + w, bottom - s * 0.16f);
        path.quadTo(cx + w, bottom, cx + w - s * 0.16f, bottom);
        path.lineTo(cx - w + s * 0.16f, bottom);
        path.quadTo(cx - w, bottom, cx - w, bottom - s * 0.16f);
        path.lineTo(cx - w, bodyTop + s * 0.12f);
        path.close();
        p.setStyle(Paint.Style.FILL);
        canvas.drawPath(path, p);
        // 门
        p.setColor(0x00000000);
        p.setStyle(Paint.Style.FILL);
    }

    private static void tune(Canvas canvas, float cx, float cy, float s, Paint p) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(sizeStroke(s));
        float left = cx - s * 0.88f;
        float right = cx + s * 0.88f;
        float y1 = cy - s * 0.44f;
        float y2 = cy + s * 0.44f;
        canvas.drawLine(left, y1, right, y1, p);
        canvas.drawLine(left, y2, right, y2, p);
        p.setStyle(Paint.Style.FILL);
        float knob = s * 0.24f;
        canvas.drawCircle(left + (right - left) * 0.68f, y1, knob, p);
        canvas.drawCircle(left + (right - left) * 0.32f, y2, knob, p);
    }

    private static void hex(Canvas canvas, float cx, float cy, float s, Paint p) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(sizeStroke(s));
        Path path = new Path();
        for (int i = 0; i < 6; i++) {
            double a = Math.toRadians(60 * i - 90);
            float x = cx + (float) Math.cos(a) * s * 0.86f;
            float y = cy + (float) Math.sin(a) * s * 0.86f;
            if (i == 0) {
                path.moveTo(x, y);
            } else {
                path.lineTo(x, y);
            }
        }
        path.close();
        canvas.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
        canvas.drawCircle(cx, cy, s * 0.18f, p);
    }

    private static void info(Canvas canvas, float cx, float cy, float s, Paint p) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(sizeStroke(s));
        canvas.drawCircle(cx, cy, s * 0.88f, p);
        p.setStyle(Paint.Style.FILL);
        canvas.drawCircle(cx, cy - s * 0.44f, s * 0.1f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(s * 0.18f);
        canvas.drawLine(cx, cy - s * 0.1f, cx, cy + s * 0.46f, p);
    }

    private static float sizeStroke(float s) {
        return s * 0.17f;
    }
}