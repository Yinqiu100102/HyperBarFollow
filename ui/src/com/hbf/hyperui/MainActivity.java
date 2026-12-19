package com.hbf.hyperui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.HashMap;
import java.util.Map;

/** HyperOS 4 / MiuiX 风格控制台。 */
public class MainActivity extends Activity {

    public interface Pick {
        void onPick(int index);
    }

    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    public static void post(Runnable r) {
        MAIN_HANDLER.post(r);
    }

    private static final String[] TAB_TITLES = {"首页", "功能", "主题", "关于"};

    private final Map<String, SwitchView> switches = new HashMap<String, SwitchView>();

    private FrameLayout root;
    private PagerLayout pages;
    private TopBar topBar;
    private NavBar navBar;
    private FrameLayout popupOverlay;
    private View themeModeRow;
    private int currentTab = 0;
    private Settings.State state = new Settings.State();
    private String versionName = "4.3.2";
    private boolean floatingNav;
    private boolean blurBars;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Theme.init(this);
        SharedPreferences prefs = getSharedPreferences("hyperui", Context.MODE_PRIVATE);
        floatingNav = prefs.getBoolean("nav_floating", true);
        blurBars = prefs.getBoolean("nav_blur", true);
        try {
            versionName = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        if (savedInstanceState != null) {
            currentTab = savedInstanceState.getInt("tab", 0);
        }
        setupWindow();
        buildUi();
        loadState();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("tab", currentTab);
    }

    private void setupWindow() {
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Theme.background());
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
        if (!Theme.isDark()) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | 0x10;
        }
        getWindow().getDecorView().setSystemUiVisibility(flags);
        if (getActionBar() != null) {
            getActionBar().hide();
        }
    }

    private void saveFlag(String key, boolean value) {
        getSharedPreferences("hyperui", Context.MODE_PRIVATE).edit().putBoolean(key, value).apply();
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Theme.background());

        pages = new PagerLayout(this);
        root.addView(pages, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        buildPages();
        pages.setCallback(new PagerLayout.Callback() {
            @Override
            public void onPageSettled(int index) {
                currentTab = index;
                if (topBar != null) {
                    topBar.setTitle(TAB_TITLES[index]);
                }
                if (navBar != null) {
                    navBar.setSelected(index, false);
                }
            }

            @Override
            public void onScrollFraction(float pos) {
            }
        });

        topBar = new TopBar(this);
        topBar.setTitle(TAB_TITLES[currentTab]);
        topBar.setBlur(blurBars);

        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        topLp.gravity = Gravity.TOP;
        root.addView(topBar, topLp);

        navBar = new NavBar(this);
        navBar.setStyle(floatingNav, blurBars);
        navBar.setOnTabSelected(new NavBar.OnTabSelected() {
            @Override
            public void onTabSelected(int index) {
                showTab(index);
            }
        });

        FrameLayout.LayoutParams navLp;
        if (floatingNav) {
            int side = Theme.dp(this, 16);
            navLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            navLp.gravity = Gravity.BOTTOM;
            navLp.leftMargin = side;
            navLp.rightMargin = side;
        } else {
            navLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            navLp.gravity = Gravity.BOTTOM;
        }
        root.addView(navBar, navLp);

        setContentView(root);
        showTab(currentTab);
    }

    private void showTab(int index) {
        if (index < 0 || index >= pages.getChildCount()) {
            return;
        }
        currentTab = index;
        topBar.setTitle(TAB_TITLES[index]);
        navBar.setSelected(index, true);
        pages.setCurrent(index, true);
    }
    // ---------------- 通用组件 ----------------

    private int contentTopPadding() {
        return Theme.statusBarHeight(this) + Theme.dp(this, Theme.TOPBAR_H) + Theme.dp(this, 10);
    }

    private int contentBottomPadding() {
        if (floatingNav) {
            return Theme.dp(this, Theme.BOTTOM_FADE) + Theme.dp(this, Theme.NAV_H)
                + Theme.dp(this, Theme.NAV_MARGIN) * 2 + Theme.dp(this, 20);
        }
        return Theme.dp(this, Theme.BOTTOM_FADE) + Theme.dp(this, Theme.NAV_H)
                + Theme.navigationBarHeight(this) + Theme.dp(this, 20);
    }

    private ScrollView newPage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setClipToPadding(false);
        scroll.setBackgroundColor(Theme.background());
        return scroll;
    }

    private LinearLayout pageContent(ScrollView scroll) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Theme.dp(this, Theme.PAGE_H), contentTopPadding(),
                Theme.dp(this, Theme.PAGE_H), contentBottomPadding());
        scroll.addView(col, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return col;
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.card());
        bg.setCornerRadius(Theme.dp(this, Theme.RADIUS_CARD));
        card.setBackground(bg);
        card.setElevation(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Theme.dp(this, 12);
        parent.addView(card, lp);
        return card;
    }

    private void addCaption(LinearLayout parent, String caption) {
        TextView tv = new TextView(this);
        tv.setText(caption);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, Theme.FOOTNOTE1);
        tv.setTextColor(Theme.textSecondary());
        tv.setIncludeFontPadding(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Theme.dp(this, 22);
        lp.leftMargin = Theme.dp(this, 8);
        parent.addView(tv, lp);
    }

    private void addNote(LinearLayout card, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, Theme.FOOTNOTE1);
        tv.setTextColor(Theme.textSecondary());
        tv.setLineSpacing(Theme.dp(this, 3), 1f);
        tv.setPadding(Theme.dp(this, 20), Theme.dp(this, 16), Theme.dp(this, 20), Theme.dp(this, 16));
        card.addView(tv);
    }

    private void addHero(LinearLayout parent, String subtitle) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = Theme.dp(this, 6);
        rowLp.leftMargin = Theme.dp(this, 4);
        parent.addView(row, rowLp);

        final float radius = Theme.dp(this, 18);
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(getApplicationInfo().loadIcon(getPackageManager()));
        icon.setClipToOutline(true);
        icon.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
        row.addView(icon, new LinearLayout.LayoutParams(Theme.dp(this, 64), Theme.dp(this, 64)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textsLp.leftMargin = Theme.dp(this, 16);
        row.addView(texts, textsLp);

        TextView name = new TextView(this);
        name.setText("HyperBarFollow");
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, Theme.TITLE2);
        name.setTypeface(Theme.bold());
        name.setTextColor(Theme.textPrimary());
        name.setIncludeFontPadding(false);
        texts.addView(name);

        TextView sub = new TextView(this);
        sub.setText(subtitle);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, Theme.FOOTNOTE1);
        sub.setTextColor(Theme.textSecondary());
        sub.setIncludeFontPadding(false);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = Theme.dp(this, 4);
        texts.addView(sub, subLp);
    }

    private void addRowBackground(View row) {
        android.util.TypedValue tv = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        if (tv.resourceId != 0) {
            row.setBackground(getDrawable(tv.resourceId));
        }
    }    private SwitchView addSwitchRow(LinearLayout card, final String title, String summary, final String key) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Theme.dp(this, Theme.CARD_H), Theme.dp(this, 14),
                Theme.dp(this, Theme.CARD_H), Theme.dp(this, 14));
        row.setClickable(true);
        addRowBackground(row);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, Theme.HEADLINE1);
        t.setTextColor(Theme.textPrimary());
        t.setIncludeFontPadding(false);
        texts.addView(t);

        TextView s = new TextView(this);
        s.setText(summary);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, Theme.FOOTNOTE1);
        s.setTextColor(Theme.textSecondary());
        s.setIncludeFontPadding(false);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Theme.dp(this, 3);
        texts.addView(s, slp);

        final SwitchView sw = new SwitchView(this);
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swLp.leftMargin = Theme.dp(this, 16);
        row.addView(sw, swLp);
        sw.setOnCheckedChange(new SwitchView.OnCheckedChange() {
            @Override
            public void onCheckedChanged(boolean checked) {
                onSwitchChanged(key, checked, sw);
            }
        });
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sw.performClick();
            }
        });
        card.addView(row);
        switches.put(key, sw);
        return sw;
    }

    private void addInfoRow(LinearLayout card, String title, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Theme.dp(this, Theme.CARD_H), Theme.dp(this, 16),
                Theme.dp(this, Theme.CARD_H), Theme.dp(this, 16));

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, Theme.HEADLINE1);
        t.setTextColor(Theme.textPrimary());
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, Theme.HEADLINE1);
        v.setTextColor(Theme.textSecondary());
        row.addView(v);
        card.addView(row);
    }

    private void addLinkRow(LinearLayout card, String title, String summary, final Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(Theme.dp(this, Theme.CARD_H), Theme.dp(this, 15),
                Theme.dp(this, Theme.CARD_H), Theme.dp(this, 15));
        row.setClickable(action != null);
        addRowBackground(row);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, Theme.HEADLINE1);
        t.setTextColor(Theme.textPrimary());
        t.setIncludeFontPadding(false);
        row.addView(t);

        TextView s = new TextView(this);
        s.setText(summary);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, Theme.FOOTNOTE1);
        s.setTextColor(Theme.textSecondary());
        s.setIncludeFontPadding(false);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Theme.dp(this, 3);
        row.addView(s, slp);

        if (action != null) {
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    action.run();
                }
            });
        }
        card.addView(row);
    }

    private View addModeRow(LinearLayout card) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Theme.dp(this, Theme.CARD_H), Theme.dp(this, 20),
                Theme.dp(this, Theme.CARD_H), Theme.dp(this, 20));
        row.setClickable(true);
        addRowBackground(row);

        TextView t = new TextView(this);
        t.setText("主题模式");
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, Theme.HEADLINE1);
        t.setTextColor(Theme.textPrimary());
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView v = new TextView(this);
        v.setText(modeLabel(Theme.getMode()));
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, Theme.HEADLINE1);
        v.setTextColor(Theme.textSecondary());
        row.addView(v);

        GlyphView glyph = new GlyphView(this, GlyphView.UP_DOWN, Theme.textSecondary());
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.leftMargin = Theme.dp(this, 4);
        row.addView(glyph, glp);

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showModeMenu(themeModeRow);
            }
        });
        card.addView(row);
        return row;
    }

    private String modeLabel(int mode) {
        if (mode == Theme.MODE_LIGHT) {
            return "浅色";
        }
        if (mode == Theme.MODE_DARK) {
            return "深色";
        }
        return "跟随系统";
    }
    // ---------------- 页面 ----------------

    private void buildPages() {
        pages.addView(buildHomePage(), fullLp());
        pages.addView(buildFeaturesPage(), fullLp());
        pages.addView(buildThemePage(), fullLp());
        pages.addView(buildAboutPage(), fullLp());
        for (int i = 0; i < pages.getChildCount(); i++) {
            pages.getChildAt(i).setVisibility(View.VISIBLE);
        }
        pages.setCurrentInstant(currentTab);
    }

    private FrameLayout.LayoutParams fullLp() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private View buildHomePage() {
        ScrollView scroll = newPage();
        LinearLayout col = pageContent(scroll);
        addHero(col, "v" + versionName + " · 状态栏跟随 · LSPosed 模块");

        LinearLayout main = card(col);
        addSwitchRow(main, "状态栏跟随", "总开关：关闭后状态栏与小白条都不再跟随", "hbf_enabled");
        addSwitchRow(main, "小白条跟随", "手势导航条跟随应用过渡动画", "hbf_nav_follow");
        addSwitchRow(main, "小白条渐隐跟随", "打开应用时旧小白条渐隐、新小白条跟随", "hbf_nav_anim");

        LinearLayout tools = card(col);
        addLinkRow(tools, "生成报告日志", "写入 /sdcard/hbf_report.txt，供反馈与排查", new Runnable() {
            @Override
            public void run() {
                generateReport();
            }
        });

        LinearLayout tip = card(col);
        addNote(tip, "安装或更新模块后，Hook 运行在系统服务中，需要重启手机才会生效；仅界面更新无需重启。");
        return scroll;
    }

    private View buildFeaturesPage() {
        ScrollView scroll = newPage();
        LinearLayout col = pageContent(scroll);

        addCaption(col, "状态栏");
        LinearLayout sb = card(col);
        addSwitchRow(sb, "切换时隐藏状态栏", "左右切换应用时隐藏系统状态栏", "hbf_opt_switch_hide");
        addSwitchRow(sb, "返回时隐藏状态栏", "返回桌面时由跟随副本过渡", "hbf_opt_exit_hide");
        addSwitchRow(sb, "打开时覆盖状态栏", "打开应用时状态栏覆盖在应用上", "hbf_opt_open_cover");
        addSwitchRow(sb, "小窗/超级岛时不跟随", "应用挂小窗或上超级岛时，状态栏保持原位",
                "hbf_opt_skip_island");

        addCaption(col, "原生跟随");
        LinearLayout nativeCard = card(col);
        addSwitchRow(nativeCard, "恢复原生澎湃 3 的状态栏跟随", "可能会导致与其他状态栏模块不兼容",
                "hbf_native_follow");



        return scroll;
    }

    private View buildThemePage() {
        ScrollView scroll = newPage();
        LinearLayout col = pageContent(scroll);

        LinearLayout card = card(col);
        themeModeRow = addModeRow(card);
        addSwitchRow(card, "悬浮导航栏", "使用悬浮样式的底部导航栏", "ui_floating");
        addSwitchRow(card, "背景模糊", "顶栏和导航栏的渐进模糊背景", "ui_blur");
        return scroll;
    }

    private View buildAboutPage() {
        ScrollView scroll = newPage();
        LinearLayout col = pageContent(scroll);
        addHero(col, "v" + versionName + " · 状态栏跟随 · LSPosed 模块");

        addCaption(col, "模块");
        LinearLayout module = card(col);
        addInfoRow(module, "版本", versionName);
        addInfoRow(module, "开发者", "l77333");

        addCaption(col, "关于");
        LinearLayout about = card(col);
        addLinkRow(about, "反馈与建议", "生成报告日志：/sdcard/hbf_report.txt", new Runnable() {
            @Override
            public void run() {
                generateReport();
            }
        });

        addCaption(col, "致谢");
        LinearLayout thanks = card(col);
        addLinkRow(thanks, "HyperStatus", "状态栏跟随方案致谢 · https://github.com/Yinqiu100102/HyperStatus", new Runnable() {
            @Override
            public void run() {
                openUrl("https://github.com/Yinqiu100102/HyperStatus");
            }
        });
        addLinkRow(thanks, "LSPosed", "https://github.com/LSPosed/LSPosed", new Runnable() {
            @Override
            public void run() {
                openUrl("https://github.com/LSPosed/LSPosed");
            }
        });
        addLinkRow(thanks, "MiuiX", "https://github.com/compose-miuix-ui/miuix", new Runnable() {
            @Override
            public void run() {
                openUrl("https://github.com/compose-miuix-ui/miuix");
            }
        });
        addLinkRow(thanks, "libxposed", "https://github.com/libxposed", new Runnable() {
            @Override
            public void run() {
                openUrl("https://github.com/libxposed");
            }
        });
        return scroll;
    }
    // ---------------- MiuiX 风格展开菜单 ----------------

    private void showModeMenu(View anchor) {
        if (anchor == null) {
            return;
        }
        final int[] modes = {Theme.MODE_SYSTEM, Theme.MODE_LIGHT, Theme.MODE_DARK};
        String[] labels = {"跟随系统", "浅色", "深色"};
        int selected = 0;
        for (int i = 0; i < modes.length; i++) {
            if (modes[i] == Theme.getMode()) {
                selected = i;
            }
        }
        showPopup(anchor, labels, selected, new Pick() {
            @Override
            public void onPick(int index) {
                Theme.setMode(MainActivity.this, modes[index]);
                MAIN_HANDLER.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        recreate();
                    }
                }, 170);
            }
        });
    }

    private void showPopup(View anchor, String[] labels, int selectedIndex, final Pick pick) {
        dismissPopup(false);
        popupOverlay = new FrameLayout(this);
        popupOverlay.setElevation(Theme.dp(this, 34));
        popupOverlay.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        final View dim = new View(this);
        dim.setBackgroundColor(0xFF000000);
        dim.setAlpha(0f);
        popupOverlay.addView(dim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        dim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismissPopup(true);
            }
        });

        // MiuiX ListPopup：宽度 200~288dp（自动取内容宽度），右对齐锚点，行高 44dp
        int width = Math.min(Math.max(anchor.getWidth() / 2, Theme.dp(this, 200)), Theme.dp(this, 288));
        final LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.dialog());
        bg.setCornerRadius(Theme.dp(this, 16));
        card.setBackground(bg);
        card.setElevation(Theme.dp(this, 10));
        card.setPadding(0, Theme.dp(this, 6), 0, Theme.dp(this, 6));

        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            boolean selected = i == selectedIndex;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Theme.dp(this, 16), 0, Theme.dp(this, 16), 0);
            row.setMinimumHeight(Theme.dp(this, 44));
            row.setClickable(true);
            addRowBackground(row);

            TextView t = new TextView(this);
            t.setText(labels[i]);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
            t.setTextColor(selected ? Theme.primary() : Theme.textPrimary());
            t.setTypeface(selected ? Theme.medium() : Theme.regular());
            row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (selected) {
                row.addView(new GlyphView(this, GlyphView.CHECK, Theme.primary()));
            }
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dismissPopup(true);
                    if (pick != null) {
                        pick.onPick(index);
                    }
                }
            });
            card.addView(row);
        }

        card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int cardH = card.getMeasuredHeight();

        int[] a = new int[2];
        int[] r = new int[2];
        anchor.getLocationInWindow(a);
        root.getLocationInWindow(r);
        int ax = a[0] - r[0];
        int ay = a[1] - r[1];
        int margin = Theme.dp(this, 8);
        int left = ax + anchor.getWidth() - width;
        int rootW = root.getWidth();
        int rootH = root.getHeight();
        left = Math.max(Theme.dp(this, 12), Math.min(left, rootW - width - Theme.dp(this, 12)));
        int top = ay + anchor.getHeight() + margin;
        if (top + cardH > rootH - Theme.dp(this, 16)) {
            top = ay - cardH - margin;
        }
        top = Math.max(Theme.dp(this, 8), top);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.leftMargin = left;
        lp.topMargin = top;
        popupOverlay.addView(card, lp);
        root.addView(popupOverlay);

        card.setPivotX(width);
        card.setPivotY(0f);
        card.setScaleX(0.86f);
        card.setScaleY(0.72f);
        card.setAlpha(0f);
        card.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(300)
                .setInterpolator(new OvershootInterpolator(0.6f))
                .start();
        dim.animate().alpha(0.28f).setDuration(300)
                .setInterpolator(new DecelerateInterpolator()).start();
    }

    private void dismissPopup(boolean animate) {
        if (popupOverlay == null) {
            return;
        }
        final FrameLayout overlay = popupOverlay;
        popupOverlay = null;
        if (!animate || overlay.getChildCount() < 2) {
            if (root != null) {
                root.removeView(overlay);
            }
            return;
        }
        View dim = overlay.getChildAt(0);
        View card = overlay.getChildAt(1);
        dim.animate().alpha(0f).setDuration(150).start();
        card.animate().alpha(0f).scaleY(0.9f).setDuration(150)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (root != null) {
                            root.removeView(overlay);
                        }
                    }
                }).start();
    }

    // ---------------- 状态与交互 ----------------

    private void onSwitchChanged(final String key, final boolean checked, final SwitchView sw) {
        if ("ui_floating".equals(key)) {
            saveFlag("nav_floating", checked);
            recreate();
            return;
        }
        if ("ui_blur".equals(key)) {
            saveFlag("nav_blur", checked);
            recreate();
            return;
        }
        Settings.Done done = new Settings.Done() {
            @Override
            public void onDone(boolean ok) {
                if (!ok) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            sw.setChecked(!checked, true);
                            Toast.makeText(MainActivity.this, "写入失败：需要 root 权限（su）", Toast.LENGTH_SHORT).show();
                        }
                    });
                } else {
                    applyLocalState(key, checked);
                }
            }
        };
        if ("hbf_enabled".equals(key)) {
            Settings.setEnabledAsync(checked, done);
        } else if ("hbf_opt_switch_hide".equals(key)) {
            Settings.setFlagAsync(Settings.KEY_SWITCH_HIDE, Settings.FILE_SWITCH_HIDE, checked, done);
        } else if ("hbf_opt_exit_hide".equals(key)) {
            Settings.setFlagAsync(Settings.KEY_EXIT_HIDE, Settings.FILE_EXIT_HIDE, checked, done);
        } else if ("hbf_opt_open_cover".equals(key)) {
            Settings.setFlagAsync(Settings.KEY_OPEN_COVER, Settings.FILE_OPEN_COVER, checked, done);
        } else if ("hbf_nav_follow".equals(key)) {
            Settings.setFlagAsync(Settings.KEY_NAV_FOLLOW, Settings.FILE_NAV_FOLLOW, checked, done);
        } else if ("hbf_nav_anim".equals(key)) {
            Settings.setFlagAsync(Settings.KEY_NAV_ANIM, Settings.FILE_NAV_ANIM, checked, done);
        } else if ("hbf_opt_skip_island".equals(key)) {
            Settings.setFlagAsync(Settings.KEY_SKIP_ISLAND, Settings.FILE_SKIP_ISLAND, checked, done);
        } else if ("hbf_native_follow".equals(key)) {
            Settings.setNativeAsync(checked, new Settings.Done() {
                @Override
                public void onDone(final boolean ok) {
                    done.onDone(ok);
                    if (ok) {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                Toast.makeText(MainActivity.this,
                                        "已保存；切换原生跟随需重启手机后生效", Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                }
            });
        } else if ("isl_pkg".equals(key)) {
            Settings.setIslandAsync(Settings.ISL_PKG, checked, done);
        } else if ("isl_win".equals(key)) {
            Settings.setIslandAsync(Settings.ISL_WIN, checked, done);
        } else if ("isl_chg".equals(key)) {
            Settings.setIslandAsync(Settings.ISL_CHG, checked, done);
        } else if ("isl_bnd".equals(key)) {
            Settings.setIslandAsync(Settings.ISL_BND, checked, done);
        } else if ("isl_fade".equals(key)) {
            Settings.setIslandAsync(Settings.ISL_FADE, checked, done);
        }
    }

    private void applyLocalState(String key, boolean v) {
        if ("hbf_enabled".equals(key)) {
            state.enabled = v;
        } else if ("hbf_opt_switch_hide".equals(key)) {
            state.switchHide = v;
        } else if ("hbf_opt_exit_hide".equals(key)) {
            state.exitHide = v;
        } else if ("hbf_opt_open_cover".equals(key)) {
            state.openCover = v;
        } else if ("hbf_nav_follow".equals(key)) {
            state.navFollow = v;
        } else if ("hbf_nav_anim".equals(key)) {
            state.navAnim = v;
        } else if ("hbf_opt_skip_island".equals(key)) {
            state.skipIsland = v;
        } else if ("hbf_native_follow".equals(key)) {
            state.nativeFollow = v;
        } else if ("isl_pkg".equals(key)) {
            state.islPkg = v;
        } else if ("isl_win".equals(key)) {
            state.islWin = v;
        } else if ("isl_chg".equals(key)) {
            state.islChg = v;
        } else if ("isl_bnd".equals(key)) {
            state.islBnd = v;
        } else if ("isl_fade".equals(key)) {
            state.islFade = v;
        }
    }

    private void loadState() {
        Settings.loadAsync(new Settings.StateListener() {
            @Override
            public void onState(final Settings.State s) {
                if (s == null) {
                    return;
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        state = s;
                        setSwitch("hbf_enabled", s.enabled);
                        setSwitch("hbf_opt_switch_hide", s.switchHide);
                        setSwitch("hbf_opt_exit_hide", s.exitHide);
                        setSwitch("hbf_opt_open_cover", s.openCover);
                        setSwitch("hbf_nav_follow", s.navFollow);
                        setSwitch("hbf_nav_anim", s.navAnim);
                        setSwitch("hbf_opt_skip_island", s.skipIsland);
                        setSwitch("hbf_native_follow", s.nativeFollow);
                        setSwitch("isl_pkg", s.islPkg);
                        setSwitch("isl_win", s.islWin);
                        setSwitch("isl_chg", s.islChg);
                        setSwitch("isl_bnd", s.islBnd);
                        setSwitch("isl_fade", s.islFade);
                        SwitchView floating = switches.get("ui_floating");
                        if (floating != null) {
                            floating.setChecked(floatingNav, true);
                        }
                        SwitchView blur = switches.get("ui_blur");
                        if (blur != null) {
                            blur.setChecked(blurBars, true);
                        }
                    }
                });
            }
        });
    }

    private void setSwitch(String key, boolean value) {
        SwitchView sw = switches.get(key);
        if (sw != null) {
            sw.setChecked(value, true);
        }
    }

    private void generateReport() {
        final String cmd = "{ echo \"=== HBF report $(date '+%Y-%m-%d %H:%M:%S') app=" + versionName
                + " ===\"; "
                + "echo '-- settings --'; for k in hbf_enabled hbf_opt_switch_hide hbf_opt_exit_hide "
                + "hbf_opt_open_cover hbf_opt_skip_island hbf_native_follow hbf_nav_follow hbf_nav_anim hbf_sb_reparent; do "
                + "echo \"$k=$(settings get global $k)\"; done; "
                + "echo '-- markers --'; ls -l /data/adb/barfollow 2>/dev/null; "
                + "echo '-- diag log --'; tail -n 1200 /data/system/hbf_diag.log 2>/dev/null; "
                + "echo '-- systemui diag --'; tail -n 600 /data/user_de/0/com.android.systemui/files/hbf_diag.log 2>/dev/null; "
                + "} > /sdcard/hbf_report.txt 2>/dev/null; echo DONE";
        Toast.makeText(this, "正在生成报告…", Toast.LENGTH_SHORT).show();
        Root.runAsync(cmd, new Root.Callback() {
            @Override
            public void onResult(boolean ok, String output) {
                if (ok && output != null && output.contains("DONE")) {
                    Toast.makeText(MainActivity.this, "报告已生成：/sdcard/hbf_report.txt", Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(MainActivity.this, "生成失败，请确认已授予 root 权限", Toast.LENGTH_LONG).show();
                }
            }
        });
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable t) {
            Toast.makeText(this, "无法打开链接", Toast.LENGTH_SHORT).show();
        }
    }
}
