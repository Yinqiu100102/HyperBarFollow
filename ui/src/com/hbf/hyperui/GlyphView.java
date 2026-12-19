package com.hbf.hyperui;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** 小图标：上下箭头 / 对勾。 */
public class GlyphView extends View {

    public static final int UP_DOWN = 0;
    public static final int CHECK = 1;

    private final int type;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public GlyphView(android.content.Context c, int type, int color) {
        super(c);
        this.type = type;
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int s = Theme.dp(getContext(), type == CHECK ? 22 : 16);
        setMeasuredDimension(resolveSize(s, wSpec), resolveSize(s, hSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (type == CHECK) {
            paint.setStrokeWidth(Theme.dp(getContext(), 2.2f));
            Path p = new Path();
            p.moveTo(w * 0.18f, h * 0.52f);
            p.lineTo(w * 0.42f, h * 0.76f);
            p.lineTo(w * 0.84f, h * 0.26f);
            canvas.drawPath(p, paint);
        } else {
            paint.setStrokeWidth(Theme.dp(getContext(), 1.8f));
            float cx = w / 2f;
            float top = h * 0.10f;
            float mid = h * 0.50f;
            float bottom = h * 0.90f;
            canvas.drawLine(cx - w * 0.22f, top + h * 0.14f, cx, top, paint);
            canvas.drawLine(cx + w * 0.22f, top + h * 0.14f, cx, top, paint);
            canvas.drawLine(cx - w * 0.22f, bottom - h * 0.14f, cx, bottom, paint);
            canvas.drawLine(cx + w * 0.22f, bottom - h * 0.14f, cx, bottom, paint);
            if (Math.abs(mid) < 1) {
                // 上下箭头中间留白
            }
        }
    }
}