package com.hbf.hyperui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

/** 横向分页容器：所有页面并排，点击 tab 会依次滑过中间页；空白处可拖动翻页。 */
public class PagerLayout extends FrameLayout {

    public interface Callback {
        void onPageSettled(int index);

        void onScrollFraction(float position);
    }

    private Callback callback;
    private float position;
    private float downX;
    private float downY;
    private float dragStartPos;
    private boolean dragging;
    private int touchSlop;
    private boolean laidOut;
    private ValueAnimator animator;

    public PagerLayout(Context c) {
        super(c);
        touchSlop = ViewConfiguration.get(c).getScaledTouchSlop();
        setClipChildren(true);
        setClipToPadding(true);
    }

    public void setCallback(Callback cb) {
        callback = cb;
    }

    public int getCurrent() {
        return Math.round(position);
    }

    public void setCurrent(final int index, boolean animate) {
        final float target = Math.max(0, Math.min(index, getChildCount() - 1));
        if (animator != null) {
            animator.cancel();
        }
        if (!animate || !laidOut || Math.abs(target - position) < 0.01f) {
            position = target;
            updatePositions();
            notifyFraction();
            if (callback != null && laidOut) {
                callback.onPageSettled(index);
            }
            return;
        }
        animator = ValueAnimator.ofFloat(position, target);
        animator.setDuration(360);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                position = (Float) a.getAnimatedValue();
                updatePositions();
                notifyFraction();
            }
        });
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
            }
        });
        animator.start();
        postDelayed(new Runnable() {
            @Override
            public void run() {
                if (animator == null || !animator.isRunning()) {
                    position = target;
                    updatePositions();
                    notifyFraction();
                    if (callback != null) {
                        callback.onPageSettled(index);
                    }
                }
            }
        }, 380);
    }

    public void setCurrentInstant(int index) {
        position = Math.max(0, Math.min(index, getChildCount() - 1));
        updatePositions();
        notifyFraction();
    }

    private void notifyFraction() {
        if (callback != null) {
            callback.onScrollFraction(position);
        }
    }

    private void updatePositions() {
        int w = getWidth();
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            child.setTranslationX((i - position) * w);
        }
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        laidOut = true;
        updatePositions();
    }

    private boolean startOnSwitch(float x, float y) {
        View child = getChildAt(Math.round(position));
        if (child == null) {
            return false;
        }
        return hitSwitch(child, x, y);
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

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                dragging = false;
                if (animator != null) {
                    animator.cancel();
                }
                return false;
            case MotionEvent.ACTION_MOVE:
                float dx = e.getX() - downX;
                float dy = e.getY() - downY;
                if (!dragging && Math.abs(dx) > touchSlop * 1.5f
                        && Math.abs(dx) > Math.abs(dy) * 1.4f
                        && !startOnSwitch(downX, downY)) {
                    dragging = true;
                    dragStartPos = position;
                    return true;
                }
                return false;
            default:
                return false;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!dragging) {
            return super.onTouchEvent(e);
        }
        int count = getChildCount();
        int w = getWidth();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                if (w > 0) {
                    float delta = (downX - e.getX()) / w;
                    position = Math.max(0f, Math.min(count - 1f, dragStartPos + delta));
                    updatePositions();
                    notifyFraction();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                final int target = Math.round(position);
                final float from = position;
                if (Math.abs(position - target) > 0.01f) {
                    animator = ValueAnimator.ofFloat(from, target);
                    animator.setDuration(240);
                    animator.setInterpolator(new DecelerateInterpolator());
                    animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                        @Override
                        public void onAnimationUpdate(ValueAnimator a) {
                            position = (Float) a.getAnimatedValue();
                            updatePositions();
                            notifyFraction();
                        }
                    });
                    animator.start();
                }
                postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        position = target;
                        updatePositions();
                        notifyFraction();
                        if (callback != null) {
                            callback.onPageSettled(target);
                        }
                    }
                }, 260);
                return true;
            default:
                return true;
        }
    }
}