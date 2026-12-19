package com.hbf.hyperui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ScrollView;

import java.util.WeakHashMap;

/**
 * 内容层缓存位图 + 模糊绘制（只给底部导航栏做实时高斯模糊）。
 * 每个页面只在页面切换/内容变化时抓一次，滚动时只改变绘制偏移，
 * 因此不会在滚动过程中抓帧，能跟满高刷新率。
 */
public final class Backdrop {

    private static final Backdrop INSTANCE = new Backdrop();
    private static final int SCALE = 5;

    public static Backdrop get() {
        return INSTANCE;
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final WeakHashMap<View, Bitmap> cache = new WeakHashMap<View, Bitmap>();
    private final WeakHashMap<View, int[]> sizes = new WeakHashMap<View, int[]>();
    private final Paint blurPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    private View currentPage;
    private float appliedRadius = -1f;

    private Backdrop() {
    }

    public void setCurrentPage(View pageScroll) {
        if (pageScroll != null) {
            currentPage = pageScroll;
            captureLater(pageScroll, 60);
        }
    }

    /** 内容变化（开关状态等）后重新抓取。 */
    public void invalidateCurrent() {
        if (currentPage != null) {
            cache.remove(currentPage);
            captureLater(currentPage, 80);
        }
    }

    public void invalidateAll() {
        cache.clear();
        if (currentPage != null) {
            captureLater(currentPage, 80);
        }
    }

    private void captureLater(final View scroll, long delay) {
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                capture(scroll);
            }
        }, delay);
    }

    private void capture(View scroll) {
        if (!(scroll instanceof ScrollView)) {
            return;
        }
        ScrollView sv = (ScrollView) scroll;
        if (sv.getWidth() <= 0 || sv.getHeight() <= 0) {
            return;
        }
        View child = sv.getChildAt(0);
        if (child == null || child.getWidth() <= 0 || child.getHeight() <= 0) {
            return;
        }
        try {
            int w = child.getWidth();
            int h = child.getHeight();
            int bw = Math.max(1, w / SCALE);
            int bh = Math.max(1, h / SCALE);
            Bitmap bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            c.drawColor(Theme.background());
            c.scale(1f / SCALE, 1f / SCALE);
            child.draw(c);
            Bitmap old = cache.put(scroll, bmp);
            sizes.put(scroll, new int[]{w, h});
            if (old != null) {
                old.recycle();
            }
            if (scroll == currentPage) {
                currentPage.invalidate();
            }
        } catch (Throwable ignored) {
        }
    }

    public boolean hasBitmap() {
        return currentPage != null && cache.get(currentPage) != null;
    }

    /** 在 bar 本地坐标里绘制整屏模糊内容（调用方负责裁剪）。 */
    public void drawBlur(Canvas canvas, View bar, float radiusDp) {
        if (currentPage == null || !(currentPage instanceof ScrollView)) {
            return;
        }
        ScrollView sv = (ScrollView) currentPage;
        Bitmap bmp = cache.get(sv);
        int[] size = sizes.get(sv);
        if (bmp == null || size == null || bmp.isRecycled()) {
            return;
        }
        int contentW = size[0];
        int contentH = size[1];
        float left = sv.getLeft();
        float top = sv.getTop() - sv.getScrollY();
        src.set(0, 0, bmp.getWidth(), bmp.getHeight());
        dst.set(left, top, left + contentW, top + contentH);
        float r = Math.max(1f, radiusDp * bar.getResources().getDisplayMetrics().density);
        if (Build.VERSION.SDK_INT >= 31 && Math.abs(r - appliedRadius) > 0.5f) {
            appliedRadius = r;
            try {
                Object effect = RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP);
                java.lang.reflect.Method m = Paint.class.getMethod("setRenderEffect",
                        Class.forName("android.graphics.RenderEffect"));
                m.invoke(blurPaint, effect);
            } catch (Throwable ignored) {
            }
        }
        int save = canvas.save();
        canvas.translate(-bar.getLeft(), -bar.getTop());
        canvas.drawBitmap(bmp, src, dst, blurPaint);
        canvas.restoreToCount(save);
    }
}