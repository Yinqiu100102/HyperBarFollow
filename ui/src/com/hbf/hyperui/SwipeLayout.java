package com.hbf.hyperui;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

/** 页面容器：按住空白区域左右拖动切换页面。 */
public class SwipeLayout extends FrameLayout {

    public interface Callback {
        void onPageSettled(int index);
    }

    private Callback callback;
    private int current;
    private float startX;
    private float startY;
    private float dx;
    private boolean swiping;
    private int neighbor = -1;
    private View currentView;
    private View neighborView;
    private int touchSlop;

    public SwipeLayout(Context c) {
        super(c);
        touchSlop = ViewConfiguration.get(c).getScaledTouchSlop();
    }

    public void setCallback(Callback cb) {
        callback = cb;
    }

    public int getCurrent() {
        return current;
    }

    public void setCurrent(int index) {
        current = index;
    }

    public void cancelSwipe() {
        if (swiping) {
            swiping = false;
            if (currentView != null) {
                currentView.setTranslationX(0f);
            }
            if (neighborView != null) {
                neighborView.setVisibility(View.GONE);
                neighborView.setTranslationX(0f);
            }
            neighbor = -1;
        }
    }

    private boolean hitSwitch(View v, float x, float y) {
        if (v == null || v.getVisibility() != View.VISIBLE) {
            return false;
        }
        if (v instanceof SwitchView) {
            return true;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View child = g.getChildAt(i);
                if (hitSwitch(child, x - child.getLeft(), y - child.getTop())) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean startOnSwitch(float x, float y) {
        View child = getChildAt(current);
        if (child == null) {
            return false;
        }
        return hitSwitch(child, x - child.getLeft(), y - child.getTop());
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                startX = e.getX();
                startY = e.getY();
                dx = 0f;
                swiping = false;
                neighbor = -1;
                return false;
            case MotionEvent.ACTION_MOVE:
                if (swiping) {
                    return true;
                }
                dx = e.getX() - startX;
                float dy = e.getY() - startY;
                if (Math.abs(dx) > touchSlop * 1.5f && Math.abs(dx) > Math.abs(dy) * 1.4f
                        && !startOnSwitch(startX, startY)) {
                    int target = current + (dx > 0 ? -1 : 1);
                    if (target < 0 || target >= getChildCount()) {
                        return false;
                    }
                    neighbor = target;
                    currentView = getChildAt(current);
                    neighborView = getChildAt(target);
                    if (currentView == null || neighborView == null) {
                        return false;
                    }
                    neighborView.setVisibility(View.VISIBLE);
                    neighborView.setTranslationX(target > current ? getWidth() : -getWidth());
                    neighborView.animate().cancel();
                    currentView.animate().cancel();
                    swiping = true;
                    return true;
                }
                return false;
            default:
                return false;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!swiping) {
            return super.onTouchEvent(e);
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                dx = e.getX() - startX;
                float limit = getWidth() * 0.92f;
                if (dx > limit) {
                    dx = limit;
                }
                if (dx < -limit) {
                    dx = -limit;
                }
                currentView.setTranslationX(dx);
                float base = neighbor > current ? getWidth() : -getWidth();
                neighborView.setTranslationX(base + dx);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                boolean commit = Math.abs(dx) > getWidth() * 0.26f
                        && e.getActionMasked() == MotionEvent.ACTION_UP;
                final View oldView = currentView;
                final View newView = neighborView;
                final int target = neighbor;
                final boolean commitFinal = commit;
                final float startDx = dx;
                if (commitFinal) {
                    oldView.animate().translationX(startDx > 0 ? getWidth() : -getWidth())
                            .setDuration(220).setInterpolator(new DecelerateInterpolator()).start();
                    newView.animate().translationX(0f)
                            .setDuration(240).setInterpolator(new DecelerateInterpolator())
                            .withEndAction(new Runnable() {
                                @Override
                                public void run() {
                                    oldView.setVisibility(View.GONE);
                                    oldView.setTranslationX(0f);
                                    newView.setTranslationX(0f);
                                    current = target;
                                    swiping = false;
                                    neighbor = -1;
                                    if (callback != null) {
                                        callback.onPageSettled(target);
                                    }
                                }
                            }).start();
                } else {
                    oldView.animate().translationX(0f)
                            .setDuration(200).setInterpolator(new DecelerateInterpolator()).start();
                    newView.animate().translationX(neighbor > current ? getWidth() : -getWidth())
                            .setDuration(200).setInterpolator(new DecelerateInterpolator())
                            .withEndAction(new Runnable() {
                                @Override
                                public void run() {
                                    newView.setVisibility(View.GONE);
                                    newView.setTranslationX(0f);
                                    swiping = false;
                                    neighbor = -1;
                                }
                            }).start();
                }
                return true;
            default:
                return true;
        }
    }
}