package com.hbf.hyperui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

/** 顶部导航栏：居中标题 + 白色渐进遮罩（渐变区域包含在自身范围内，避免截断出线）。 */
public class TopBar extends View {

    private final Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private String title = "";
    private boolean blur = true;

    public TopBar(Context c) {
        super(c);
        titlePaint.setTypeface(Theme.medium());
        titlePaint.setTextAlign(Paint.Align.CENTER);
    }

    public void setTitle(String t) {
        title = t;
        invalidate();
    }

    public void setBlur(boolean b) {
        blur = b;
        invalidate();
    }

    private int statusBar() {
        return Theme.statusBarHeight(getContext());
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int h = statusBar() + Theme.dp(getContext(), Theme.TOPBAR_H)
                + Theme.dp(getContext(), Theme.TOP_FADE);
        setMeasuredDimension(MeasureSpec.getSize(wSpec), resolveSize(h, hSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        Context c = getContext();
        int w = getWidth();
        int h = getHeight();
        int bg = Theme.background();
        int barH = statusBar() + Theme.dp(c, Theme.TOPBAR_H);

        if (blur) {
            fadePaint.setShader(new LinearGradient(0, 0, 0, h,
                    bg, bg & 0x00FFFFFF, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, fadePaint);
        } else {
            fadePaint.setShader(null);
            bgPaint.setColor(bg);
            canvas.drawRect(0, 0, w, barH, bgPaint);
        }

        titlePaint.setTextSize(Theme.sp(c, Theme.HEADLINE1));
        titlePaint.setColor(Theme.textPrimary());
        float cy = statusBar() + Theme.dp(c, Theme.TOPBAR_H) / 2f;
        canvas.drawText(title, w / 2f, cy + titlePaint.getTextSize() * 0.36f, titlePaint);
    }
}