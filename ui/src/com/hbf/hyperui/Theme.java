package com.hbf.hyperui;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.util.TypedValue;

/** MiuiX 设计令牌（颜色 / 字号 / 间距）。 */
public final class Theme {

    public static final int MODE_SYSTEM = 0;
    public static final int MODE_LIGHT = 1;
    public static final int MODE_DARK = 2;

    // 字号（MiuiX TextStyles）
    public static final float TITLE1 = 32f;   // 页面大标题
    public static final float TITLE2 = 24f;   // Hero 名称
    public static final float HEADLINE1 = 17f;// 行标题 / 值
    public static final float FOOTNOTE1 = 13f;// 说明文字
    public static final float SUBTITLE = 14f; // Hero 副标题

    // 尺寸
    public static final int RADIUS_CARD = 16;
    public static final int RADIUS_DIALOG = 24;
    public static final int ROW_MIN_HEIGHT = 60;
    public static final int PAGE_H = 16;
    public static final int CARD_H = 20;

    private static boolean sDark;
    private static int sMode = MODE_SYSTEM;

    private Theme() {
    }

    public static void init(Context c) {
        SharedPreferences sp = c.getSharedPreferences("hyperui", Context.MODE_PRIVATE);
        sMode = sp.getInt("theme_mode", MODE_SYSTEM);
        sDark = resolveDark(c);
    }

    public static int getMode() {
        return sMode;
    }

    public static void setMode(Context c, int mode) {
        sMode = mode;
        c.getSharedPreferences("hyperui", Context.MODE_PRIVATE).edit().putInt("theme_mode", mode).apply();
        sDark = resolveDark(c);
    }

    private static boolean resolveDark(Context c) {
        if (sMode == MODE_LIGHT) {
            return false;
        }
        if (sMode == MODE_DARK) {
            return true;
        }
        int ui = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return ui == Configuration.UI_MODE_NIGHT_YES;
    }

    public static boolean isDark() {
        return sDark;
    }

    public static int background() {
        return sDark ? 0xFF000000 : 0xFFF2F3F5;
    }

    public static int card() {
        return sDark ? 0xFF242424 : 0xFFFFFFFF;
    }

    public static int dialog() {
        return sDark ? 0xFF2B2B2B : 0xFFFFFFFF;
    }

    public static int textPrimary() {
        return sDark ? 0xE6FFFFFF : 0xFF000000;
    }

    public static int textSecondary() {
        return sDark ? 0xFF9A9A9E : 0xFF8E8E93;
    }

    public static int divider() {
        return sDark ? 0x1AFFFFFF : 0xFFEDEDEE;
    }

    public static int primary() {
        return sDark ? 0xFF277AF7 : 0xFF3482FF;
    }

    public static int trackOff() {
        return sDark ? 0xFF505050 : 0xFFE6E6E6;
    }

    public static int navBackground(boolean blur) {
        if (sDark) {
            return blur ? 0xE6242424 : 0xFF1A1A1A;
        }
        return blur ? 0xE8FFFFFF : 0xFFFFFFFF;
    }

    public static int thumb() {
        return 0xFFFFFFFF;
    }

    public static int pressedOverlay() {
        return sDark ? 0x14FFFFFF : 0x0D000000;
    }

    // 玻璃材质（HyperOS 4 / MiuiX Glass）
    public static final int TOPBAR_H = 56;
    public static final int NAV_H = 56;
    public static final int NAV_MARGIN = 18;
    public static final int TOP_FADE = 28;
    public static final int BOTTOM_FADE = 36;

    public static int blurStroke() {
        return sDark ? 0x26FFFFFF : 0x33FFFFFF;
    }

    public static int blurFill() {
        return sDark ? 0xB3242424 : 0xCCFFFFFF;
    }

    public static int navIndicator() {
        return sDark ? 0x1FFFFFFF : 0x14000000;
    }

    public static int circleButtonFill() {
        return sDark ? 0x1FFFFFFF : 0x0F000000;
    }

    public static int topbarScrim() {
        return sDark ? 0xE6000000 : 0xE6FFFFFF;
    }
    public static int navIndicatorPressed() {
        return sDark ? 0x3DFFFFFF : 0x2E000000;
    }

    public static int rimStart() {
        return sDark ? 0x59FFFFFF : 0x8CFFFFFF;
    }

    public static int rimEnd() {
        return sDark ? 0x0DFFFFFF : 0x0DFFFFFF;
    }

    public static int navGlassFill() {
        return sDark ? 0x8C000000 : 0x8CFFFFFF;
    }

    public static int topBandFade() {
        return sDark ? 0xE6000000 : 0xE6F2F3F5;
    }
    public static int navMaskTop() {
        return sDark ? 0x59000000 : 0x59FFFFFF;
    }

    public static int navMaskBottom() {
        return sDark ? 0xF7000000 : 0xF7FFFFFF;
    }

    public static int navSolid() {
        return sDark ? 0xFF1A1A1A : 0xFFFFFFFF;
    }
    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    public static float sp(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, c.getResources().getDisplayMetrics());
    }

    public static Typeface regular() {
        return Typeface.create("sans-serif", Typeface.NORMAL);
    }

    public static Typeface medium() {
        return Typeface.create("sans-serif-medium", Typeface.NORMAL);
    }

    public static Typeface bold() {
        return Typeface.create("sans-serif", Typeface.BOLD);
    }

    public static int statusBarHeight(Context c) {
        int id = c.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? c.getResources().getDimensionPixelSize(id) : dp(c, 28);
    }

    public static int navigationBarHeight(Context c) {
        int id = c.getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return id > 0 ? c.getResources().getDimensionPixelSize(id) : dp(c, 24);
    }

    public static int blend(int from, int to, float f) {
        float inv = 1f - f;
        return Color.argb(
                Math.round(Color.alpha(from) * inv + Color.alpha(to) * f),
                Math.round(Color.red(from) * inv + Color.red(to) * f),
                Math.round(Color.green(from) * inv + Color.green(to) * f),
                Math.round(Color.blue(from) * inv + Color.blue(to) * f));
    }
}