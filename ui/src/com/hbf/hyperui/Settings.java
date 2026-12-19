package com.hbf.hyperui;

/** 与 Hook 共享的开关读写（Settings.Global + /data/adb/barfollow 标记文件）。 */
public final class Settings {

    public static final String DIR = "/data/adb/barfollow";

    public static final String KEY_ENABLED = "hbf_enabled";
    public static final String KEY_SWITCH_HIDE = "hbf_opt_switch_hide";
    public static final String KEY_EXIT_HIDE = "hbf_opt_exit_hide";
    public static final String KEY_OPEN_COVER = "hbf_opt_open_cover";
    public static final String KEY_NAV_FOLLOW = "hbf_nav_follow";
    public static final String KEY_NAV_ANIM = "hbf_nav_anim";
    public static final String KEY_SKIP_ISLAND = "hbf_opt_skip_island";
    /** 恢复原生澎湃 3 的状态栏跟随（双状态栏）；默认关，可能与其它状态栏模块冲突。 */
    public static final String KEY_NATIVE_FOLLOW = "hbf_native_follow";

    public static final String FILE_DISABLED = DIR + "/hook.disabled";
    public static final String FILE_SWITCH_HIDE = DIR + "/opt_switch_hide";
    public static final String FILE_EXIT_HIDE = DIR + "/opt_exit_hide";
    public static final String FILE_OPEN_COVER = DIR + "/opt_open_cover";
    public static final String FILE_NAV_FOLLOW = DIR + "/opt_nav_follow";
    public static final String FILE_NAV_ANIM = DIR + "/opt_nav_anim";
    /** 反向标记：文件存在 = 关闭「小窗/超级岛不跟随」。 */
    public static final String FILE_SKIP_ISLAND = DIR + "/skip_island.disabled";
    /** 正向标记：文件存在 = 开启「恢复原生澎湃 3 的状态栏跟随」。 */
    public static final String FILE_NATIVE_FOLLOW = DIR + "/native_follow";

    public static final String ISL_PKG = DIR + "/isl_pkg";
    public static final String ISL_WIN = DIR + "/isl_win";
    public static final String ISL_CHG = DIR + "/isl_chg";
    public static final String ISL_BND = DIR + "/isl_bnd";
    public static final String ISL_FADE = DIR + "/isl_fade";

    public interface StateListener {
        void onState(State s);
    }

    public interface Done {
        void onDone(boolean ok);
    }

    public static final class State {
        public boolean enabled = true;
        public boolean switchHide = true;
        public boolean exitHide = true;
        public boolean openCover = true;
        public boolean navFollow = true;
        public boolean navAnim = true;
        public boolean skipIsland = true;
        public boolean nativeFollow = false;
        public boolean islPkg = false;
        public boolean islWin = false;
        public boolean islChg = false;
        public boolean islBnd = false;
        public boolean islFade = false;
    }

    private Settings() {
    }

    private static String readCmd() {
        StringBuilder sb = new StringBuilder();
        sb.append("mkdir -p ").append(DIR).append("; ");
        appendSetting(sb, "enabled", KEY_ENABLED);
        appendSetting(sb, "switchHide", KEY_SWITCH_HIDE);
        appendSetting(sb, "exitHide", KEY_EXIT_HIDE);
        appendSetting(sb, "openCover", KEY_OPEN_COVER);
        appendSetting(sb, "navFollow", KEY_NAV_FOLLOW);
        appendSetting(sb, "navAnim", KEY_NAV_ANIM);
        appendSetting(sb, "skipIsland", KEY_SKIP_ISLAND);
        appendSetting(sb, "nativeFollow", KEY_NATIVE_FOLLOW);
        appendFile(sb, "file.enabled", FILE_DISABLED);
        appendFile(sb, "file.switchHide", FILE_SWITCH_HIDE);
        appendFile(sb, "file.exitHide", FILE_EXIT_HIDE);
        appendFile(sb, "file.openCover", FILE_OPEN_COVER);
        appendFile(sb, "file.navFollow", FILE_NAV_FOLLOW);
        appendFile(sb, "file.navAnim", FILE_NAV_ANIM);
        appendFile(sb, "file.skipIsland", FILE_SKIP_ISLAND);
        appendFile(sb, "file.nativeFollow", FILE_NATIVE_FOLLOW);
        appendFile(sb, "isl.pkg", ISL_PKG);
        appendFile(sb, "isl.win", ISL_WIN);
        appendFile(sb, "isl.chg", ISL_CHG);
        appendFile(sb, "isl.bnd", ISL_BND);
        appendFile(sb, "isl.fade", ISL_FADE);
        sb.append("echo END");
        return sb.toString();
    }

    private static void appendSetting(StringBuilder sb, String tag, String key) {
        sb.append("echo ").append(tag).append("=$(settings get global ").append(key).append(" 2>/dev/null); ");
    }

    private static void appendFile(StringBuilder sb, String tag, String path) {
        sb.append("echo ").append(tag).append("=$([ -f ").append(path).append(" ] && echo 1 || echo 0); ");
    }

    private static Boolean parseSetting(String raw) {
        if (raw == null) {
            return null;
        }
        String v = raw.trim();
        if (v.isEmpty() || "null".equalsIgnoreCase(v)) {
            return null;
        }
        if ("1".equals(v) || "true".equalsIgnoreCase(v) || "on".equalsIgnoreCase(v)) {
            return Boolean.TRUE;
        }
        if ("0".equals(v) || "false".equalsIgnoreCase(v) || "off".equalsIgnoreCase(v)) {
            return Boolean.FALSE;
        }
        return null;
    }

    public static void loadAsync(final StateListener listener) {
        Root.runAsync(readCmd(), new Root.Callback() {
            @Override
            public void onResult(boolean ok, String output) {
                State s = new State();
                if (ok && output != null) {
                    Boolean enabled = null;
                    Boolean switchHide = null;
                    Boolean exitHide = null;
                    Boolean openCover = null;
                    Boolean navFollow = null;
                    Boolean navAnim = null;
                    Boolean skipIsland = null;
                    Boolean nativeFollow = null;
                    boolean fileEnabled = true;
                    boolean fileSwitch = true;
                    boolean fileExit = true;
                    boolean fileOpen = true;
                    boolean fileNav = true;
                    boolean fileNavAnim = true;
                    boolean fileSkipOff = false;
                    boolean fileNative = false;
                    for (String line : output.split("\n")) {
                        int eq = line.indexOf('=');
                        if (eq <= 0) {
                            continue;
                        }
                        String k = line.substring(0, eq).trim();
                        String v = line.substring(eq + 1).trim();
                        if ("enabled".equals(k)) enabled = parseSetting(v);
                        else if ("switchHide".equals(k)) switchHide = parseSetting(v);
                        else if ("exitHide".equals(k)) exitHide = parseSetting(v);
                        else if ("openCover".equals(k)) openCover = parseSetting(v);
                        else if ("navFollow".equals(k)) navFollow = parseSetting(v);
                        else if ("navAnim".equals(k)) navAnim = parseSetting(v);
                        else if ("skipIsland".equals(k)) skipIsland = parseSetting(v);
                        else if ("nativeFollow".equals(k)) nativeFollow = parseSetting(v);
                        else if ("file.enabled".equals(k)) fileEnabled = "1".equals(v);
                        else if ("file.switchHide".equals(k)) fileSwitch = "1".equals(v);
                        else if ("file.exitHide".equals(k)) fileExit = "1".equals(v);
                        else if ("file.openCover".equals(k)) fileOpen = "1".equals(v);
                        else if ("file.navFollow".equals(k)) fileNav = "1".equals(v);
                        else if ("file.navAnim".equals(k)) fileNavAnim = "1".equals(v);
                        else if ("file.skipIsland".equals(k)) fileSkipOff = "1".equals(v);
                        else if ("file.nativeFollow".equals(k)) fileNative = "1".equals(v);
                        else if ("isl.pkg".equals(k)) s.islPkg = "1".equals(v);
                        else if ("isl.win".equals(k)) s.islWin = "1".equals(v);
                        else if ("isl.chg".equals(k)) s.islChg = "1".equals(v);
                        else if ("isl.bnd".equals(k)) s.islBnd = "1".equals(v);
                        else if ("isl.fade".equals(k)) s.islFade = "1".equals(v);
                    }
                    s.enabled = enabled != null ? enabled : fileEnabled;
                    s.switchHide = switchHide != null ? switchHide : fileSwitch;
                    s.exitHide = exitHide != null ? exitHide : fileExit;
                    s.openCover = openCover != null ? openCover : fileOpen;
                    s.navFollow = navFollow != null ? navFollow : fileNav;
                    s.navAnim = navAnim != null ? navAnim : fileNavAnim;
                    s.skipIsland = skipIsland != null ? skipIsland : !fileSkipOff;
                    s.nativeFollow = nativeFollow != null ? nativeFollow : fileNative;
                }
                if (listener != null) {
                    listener.onState(s);
                }
            }
        });
    }

    /** 主开关：Settings.Global + hook.disabled 反向标记。 */
    public static void setEnabledAsync(final boolean on, final Done done) {
        String cmd = "mkdir -p " + DIR
                + " && " + (on ? "rm -f " + FILE_DISABLED : "touch " + FILE_DISABLED)
                + " && settings put global " + KEY_ENABLED + " " + (on ? "1" : "0")
                + " && echo ok";
        runDone(cmd, done);
    }

    public static void setFlagAsync(String key, String marker, final boolean on, final Done done) {
        String cmd = "mkdir -p " + DIR
                + " && " + (on ? "rm -f " + marker : "echo 0 > " + marker)
                + " && settings put global " + key + " " + (on ? "1" : "0")
                + " && echo ok";
        runDone(cmd, done);
    }

    public static void setIslandAsync(String path, final boolean on, final Done done) {
        runDone("mkdir -p " + DIR + " && " + (on ? "touch " + path : "rm -f " + path) + " && echo ok", done);
    }

    /** 原生跟随开关（默认关）：Settings.Global + 正向标记文件（存在=开）。 */
    public static void setNativeAsync(final boolean on, final Done done) {
        String cmd = "mkdir -p " + DIR
                + " && " + (on ? "touch " + FILE_NATIVE_FOLLOW : "rm -f " + FILE_NATIVE_FOLLOW)
                + " && settings put global " + KEY_NATIVE_FOLLOW + " " + (on ? "1" : "0")
                + " && echo ok";
        runDone(cmd, done);
    }

    private static void runDone(String cmd, final Done done) {
        Root.runAsync(cmd, new Root.Callback() {
            @Override
            public void onResult(boolean ok, String output) {
                if (done != null) {
                    done.onDone(ok);
                }
            }
        });
    }
}