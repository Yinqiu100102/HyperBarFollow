package com.hbf.hyperui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

/** 澎湃 4 风格底部导航栏：纯白胶囊 + 底部渐进遮罩 + 跟手/拉伸灰色指示器。 */
public class NavBar extends View {

    public interface OnTabSelected {
        void onTabSelected(int index);
    }

    private static final String[] LABELS = {"首页", "功能", "主题", "关于"};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF capsule = new RectF();
    private final RectF indicator = new RectF();
    private final Path capsulePath = new Path();

    private int selected;
    private boolean floating = true;
    private boolean blur = true;
    private float indLeft = -1f;
    private float indRight = -1f;
    private float restWidth;
    private float pressedAmount;
    private boolean moved;
    private float downX;
    private float downY;
    private int touchSlop;
    private int capsuleTop;
    private int capsuleH;
    private float itemW;
    private ValueAnimator indAnimator;
    private ValueAnimator indAnimator2;
    private ValueAnimator pressAnimator;
    private OnTabSelected listener;

    public NavBar(Context c) {
        super(c);
        textPaint.setTypeface(Theme.medium());
        textPaint.setTextAlign(Paint.Align.CENTER);
        touchSlop = ViewConfiguration.get(c).getScaledTouchSlop();
        setClickable(true);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                if (floating && capsule.right > capsule.left) {
                    outline.setRoundRect((int) capsule.left, (int) capsule.top,
                            (int) capsule.right, (int) capsule.bottom, capsuleH / 2f);
                } else {
                    outline.setRect(0, 0, view.getWidth(), view.getHeight());
                    outline.setAlpha(0f);
                }
            }
        });
    }

    public void setStyle(boolean floating, boolean blur) {
        this.floating = floating;
        this.blur = blur;
        setElevation(floating ? Theme.dp(getContext(), 5) : 0);
        indLeft = -1f;
        indRight = -1f;
        requestLayout();
        invalidate();
    }

    public void setOnTabSelected(OnTabSelected l) {
        listener = l;
    }

    public int getSelected() {
        return selected;
    }

    private float itemCenter(int index) {
        return itemW * index + itemW / 2f;
    }

    private float minEdge() {
        return Theme.dp(getContext(), 6);
    }

    private float maxEdge() {
        return getWidth() - Theme.dp(getContext(), 6);
    }

    private float clampCenter(float c) {
        float half = restWidth / 2f;
        float min = minEdge() + half;
        float max = maxEdge() - half;
        if (max < min) {
            return getWidth() / 2f;
        }
        return c < min ? min : (c > max ? max : c);
    }

    private void computeGeometry() {
        capsuleH = Theme.dp(getContext(), Theme.NAV_H);
        capsuleTop = floating ? Theme.dp(getContext(), Theme.NAV_MARGIN) : 0;
        int w = getWidth();
        capsule.set(0, capsuleTop, w, capsuleTop + capsuleH);
        capsulePath.reset();
        if (floating) {
            float r = capsuleH / 2f;
            capsulePath.addRoundRect(capsule, r, r, Path.Direction.CW);
        } else {
            capsulePath.addRect(capsule, Path.Direction.CW);
        }
        itemW = w / (float) LABELS.length;
        restWidth = Math.max(1f, itemW - Theme.dp(getContext(), 8));
        if (indLeft < 0) {
            float c = itemCenter(selected);
            indLeft = c - restWidth / 2f;
            indRight = c + restWidth / 2f;
        }
    }

    private void cancelIndicatorAnim() {
        if (indAnimator != null) {
            indAnimator.cancel();
        }
        if (indAnimator2 != null) {
            indAnimator2.cancel();
        }
    }

    /** 切换时前缘先冲、后缘后追，产生拉伸，落位时有回弹。 */
    private void animateEdgesTo(float targetL, float targetR, long duration) {
        cancelIndicatorAnim();
        final float fromL = indLeft;
        final float fromR = indRight;
        boolean moveRight = (targetL + targetR) > (fromL + fromR);
        final boolean right = moveRight;
        final float leadFrom = moveRight ? fromR : fromL;
        final float leadTo = moveRight ? targetR : targetL;
        final float trailFrom = moveRight ? fromL : fromR;
        final float trailTo = moveRight ? targetL : targetR;

        indAnimator = ValueAnimator.ofFloat(leadFrom, leadTo);
        indAnimator.setDuration((long) (duration * 0.80f));
        indAnimator.setInterpolator(new OvershootInterpolator(0.95f));
        indAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                float v = (Float) a.getAnimatedValue();
                if (right) {
                    indRight = Math.min(v, maxEdge());
                } else {
                    indLeft = Math.max(v, minEdge());
                }
                clampWidthLimit(1.5f);
                invalidate();
            }
        });

        indAnimator2 = ValueAnimator.ofFloat(trailFrom, trailTo);
        indAnimator2.setDuration((long) (duration * 1.20f));
        indAnimator2.setInterpolator(new OvershootInterpolator(0.45f));
        indAnimator2.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                float v = (Float) a.getAnimatedValue();
                if (right) {
                    indLeft = Math.max(v, minEdge());
                } else {
                    indRight = Math.min(v, maxEdge());
                }
                clampWidthLimit(1.5f);
                invalidate();
            }
        });

        indAnimator.start();
        indAnimator2.start();
    }

    public void setSelected(int index, boolean animate) {
        if (selected == index && indLeft > 0) {
            return;
        }
        selected = index;
        float c = clampCenter(itemCenter(index));
        float targetL = c - restWidth / 2f;
        float targetR = c + restWidth / 2f;
        if (!animate || indLeft < 0) {
            indLeft = targetL;
            indRight = targetR;
            invalidate();
        } else {
            animateEdgesTo(targetL, targetR, 300);
        }
    }

    private void animatePressed(final boolean down) {
        if (pressAnimator != null) {
            pressAnimator.cancel();
        }
        pressAnimator = ValueAnimator.ofFloat(pressedAmount, down ? 1f : 0f);
        pressAnimator.setDuration(down ? 110 : 190);
        pressAnimator.setInterpolator(new DecelerateInterpolator());
        pressAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                pressedAmount = (Float) a.getAnimatedValue();
                invalidate();
            }
        });
        pressAnimator.start();
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        Context c = getContext();
        int h = floating
                ? Theme.dp(c, Theme.NAV_H) + Theme.dp(c, Theme.NAV_MARGIN) * 2
                : Theme.dp(c, Theme.NAV_H) + Theme.navigationBarHeight(c);
        setMeasuredDimension(MeasureSpec.getSize(wSpec), resolveSize(h, hSpec));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        computeGeometry();
        invalidateOutline();
    }

    private int indexAt(float x) {
        if (itemW <= 0) {
            return 0;
        }
        int i = (int) (x / itemW);
        return i < 0 ? 0 : (i >= LABELS.length ? LABELS.length - 1 : i);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        Context c = getContext();
        int w = getWidth();
        if (w <= 0) {
            return;
        }
        if (capsule.right <= capsule.left) {
            computeGeometry();
        }

        // 底部渐进遮罩：从导航栏顶部开始向下盖住内容
        if (blur && floating) {
            int bg = Theme.background();
            fadePaint.setShader(new LinearGradient(0, capsuleTop, 0, getHeight(),
                    bg & 0x00FFFFFF, bg, Shader.TileMode.CLAMP));
            canvas.drawRect(0, capsuleTop, w, getHeight(), fadePaint);
        }

        fillPaint.setColor(Theme.navSolid());
        if (floating) {
            canvas.drawPath(capsulePath, fillPaint);
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(Theme.dp(c, 0.9f));
            rimPaint.setShader(new LinearGradient(0, capsuleTop, w, capsuleTop + capsuleH,
                    Theme.rimStart(), Theme.rimEnd(), Shader.TileMode.CLAMP));
            canvas.drawPath(capsulePath, rimPaint);
            rimPaint.setShader(null);

            float ih = capsuleH - Theme.dp(c, 8);
            float iy = capsuleTop + (capsuleH - ih) / 2f;
            float shrink = 1f - 0.08f * pressedAmount;
            float center = (indLeft + indRight) / 2f;
            float iw = (indRight - indLeft) * shrink;
            float ihh = ih * shrink;
            float icy = iy + (ih - ihh) / 2f;
            indicator.set(center - iw / 2f, icy, center + iw / 2f, icy + ihh);
            int indColor = Theme.blend(Theme.navIndicator(), Theme.navIndicatorPressed(), pressedAmount);
            fillPaint.setColor(indColor);
            canvas.drawRoundRect(indicator, ihh / 2f, ihh / 2f, fillPaint);
        } else {
            canvas.drawRect(0, capsuleTop, w, getHeight(), fillPaint);
        }

        textPaint.setTextSize(Theme.sp(c, 10f));
        float iconSize = Theme.dp(c, 22);
        float iconCy = capsuleTop + capsuleH / 2f - Theme.dp(c, 7);
        for (int i = 0; i < LABELS.length; i++) {
            float cx = itemCenter(i);
            boolean active = i == selected;
            int color = active ? Theme.textPrimary() : Theme.textSecondary();
            paint.setColor(color);
            Icons.draw(canvas, i, cx, iconCy, iconSize, color, paint);
            textPaint.setColor(color);
            float labelY = iconCy + iconSize / 2f + Theme.dp(c, 16);
            canvas.drawText(LABELS[i], cx, labelY, textPaint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (capsule.right <= capsule.left) {
            computeGeometry();
        }
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN && e.getY() < capsuleTop - Theme.dp(getContext(), 4)) {
            return false;
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                moved = false;
                animatePressed(true);
                if (floating) {
                    // 按下：灰底整体等比缩小（宽高都由 onDraw 的 pressedAmount 一起缩），
                    // 不再把宽度拉到 1.25 倍——那样是「上下压扁、左右拉长」的观感。
                    float c = clampCenter(itemCenter(indexAt(e.getX())));
                    animateEdgesTo(c - restWidth / 2f, c + restWidth / 2f, 320);
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!moved) {
                    float dx = Math.abs(e.getX() - downX);
                    float dy = Math.abs(e.getY() - downY);
                    if (dx > touchSlop || dy > touchSlop) {
                        moved = true;
                        cancelIndicatorAnim();
                    }
                }
                if (moved && floating) {
                    float c = clampCenter(e.getX());
                    float targetL = c - restWidth / 2f;
                    float targetR = c + restWidth / 2f;
                    float dir = e.getX() - downX;
                    if (dir > 0) {
                        indRight = targetR;
                        indLeft += (targetL - indLeft) * 0.35f;
                    } else if (dir < 0) {
                        indLeft = targetL;
                        indRight += (targetR - indRight) * 0.35f;
                    } else {
                        indLeft = targetL;
                        indRight = targetR;
                    }
                    clampWidthLimit(1.5f);
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                animatePressed(false);
                int target = e.getActionMasked() == MotionEvent.ACTION_UP
                        ? indexAt(e.getX()) : selected;
                if (e.getActionMasked() == MotionEvent.ACTION_UP && target != selected) {
                    selected = target;
                    if (listener != null) {
                        listener.onTabSelected(target);
                    }
                }
                if (floating) {
                    float c = clampCenter(itemCenter(selected));
                    animateEdgesTo(c - restWidth / 2f, c + restWidth / 2f, 340);
                }
                moved = false;
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    private float indWidthMax() {
        return restWidth * 1.5f;
    }

    private void clampWidthLimit(float maxFactor) {
        float max = restWidth * maxFactor;
        float center = (indLeft + indRight) / 2f;
        if (indRight - indLeft > max) {
            indLeft = center - max / 2f;
            indRight = center + max / 2f;
        }
        if (indLeft < minEdge()) {
            indLeft = minEdge();
        }
        if (indRight > maxEdge()) {
            indRight = maxEdge();
        }
    }
}