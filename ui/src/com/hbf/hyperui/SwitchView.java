package com.hbf.hyperui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;

/** MiuiX 规范开关：轨道 49x28dp、圆点 20dp，支持按住拖动。 */
public class SwitchView extends View {

    public interface OnCheckedChange {
        void onCheckedChanged(boolean checked);
    }

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF track = new RectF();

    private boolean checked;
    private boolean enabled = true;
    private float progress;
    private boolean dragging;
    private float dragStartX;
    private float dragStartProgress;
    private int touchSlop;
    private ValueAnimator animator;
    private OnCheckedChange listener;

    public SwitchView(Context c) {
        super(c);
        touchSlop = ViewConfiguration.get(c).getScaledTouchSlop();
        trackPaint.setStyle(Paint.Style.FILL);
        thumbPaint.setStyle(Paint.Style.FILL);
        thumbPaint.setColor(Theme.thumb());
        setClickable(true);
        setFocusable(true);
    }

    public void setOnCheckedChange(OnCheckedChange l) {
        listener = l;
    }

    public boolean isChecked() {
        return checked;
    }

    public void setChecked(boolean v) {
        setChecked(v, false);
    }

    public void setChecked(boolean v, boolean animate) {
        if (checked == v) {
            if (!animate) {
                progress = v ? 1f : 0f;
                invalidate();
            }
            return;
        }
        checked = v;
        final float from = progress;
        final float to = v ? 1f : 0f;
        if (!animate) {
            progress = to;
            invalidate();
            return;
        }
        if (animator != null) {
            animator.cancel();
        }
        animator = ValueAnimator.ofFloat(from, to);
        animator.setDuration(200);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                progress = (Float) a.getAnimatedValue();
                invalidate();
            }
        });
        animator.start();
    }

    @Override
    public void setEnabled(boolean e) {
        enabled = e;
        setAlpha(e ? 1f : 0.4f);
        invalidate();
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = Theme.dp(getContext(), 49);
        int h = Theme.dp(getContext(), 28);
        setMeasuredDimension(resolveSize(w, wSpec), resolveSize(h, hSpec));
    }

    private float travel() {
        return Theme.dp(getContext(), 21);
    }

    private void animateTo(float target, long duration) {
        if (animator != null) {
            animator.cancel();
        }
        animator = ValueAnimator.ofFloat(progress, target);
        animator.setDuration(duration);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                progress = (Float) a.getAnimatedValue();
                invalidate();
            }
        });
        animator.start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        Context c = getContext();
        float tw = Theme.dp(c, 49);
        float th = Theme.dp(c, 28);
        float left = (getWidth() - tw) / 2f;
        float top = (getHeight() - th) / 2f;
        track.set(left, top, left + tw, top + th);
        float radius = th / 2f;
        trackPaint.setColor(Theme.blend(Theme.trackOff(), Theme.primary(), progress));
        canvas.drawRoundRect(track, radius, radius, trackPaint);

        float thumbSize = Theme.dp(c, 20);
        float start = Theme.dp(c, 4);
        float x = left + start + travel() * progress;
        float y = top + (th - thumbSize) / 2f;
        thumbPaint.setColor(Theme.thumb());
        canvas.drawCircle(x + thumbSize / 2f, y + thumbSize / 2f, thumbSize / 2f, thumbPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!enabled) {
            return false;
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = false;
                dragStartX = e.getX();
                dragStartProgress = progress;
                if (animator != null) {
                    animator.cancel();
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = e.getX() - dragStartX;
                if (!dragging && Math.abs(dx) > touchSlop) {
                    dragging = true;
                }
                if (dragging) {
                    float p = dragStartProgress + dx / travel();
                    if (p < 0f) {
                        p = 0f;
                    }
                    if (p > 1f) {
                        p = 1f;
                    }
                    progress = p;
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (dragging) {
                    boolean target = progress >= 0.5f;
                    animateTo(target ? 1f : 0f, 140);
                    if (target != checked) {
                        checked = target;
                        if (listener != null) {
                            listener.onCheckedChanged(checked);
                        }
                    }
                    dragging = false;
                } else {
                    performClick();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    animateTo(checked ? 1f : 0f, 140);
                    dragging = false;
                }
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    @Override
    public boolean performClick() {
        if (!enabled) {
            return false;
        }
        setChecked(!checked, true);
        if (listener != null) {
            listener.onCheckedChanged(checked);
        }
        return true;
    }
}