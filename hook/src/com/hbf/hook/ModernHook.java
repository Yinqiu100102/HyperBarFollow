package com.hbf.hook;

import java.io.File;
import java.io.FileWriter;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam;
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam;

/**
 * HyperBarFollow —— 状态栏跟随（libxposed API 102，适用于 LSPosed 2.x / Android 14-17）
 *
 * 按 HyperOS 4 services.jar 官方「导航栏跟随」实现复刻，只把对象换成状态栏窗口。
 */
public class ModernHook extends XposedModule {

    private static final String TAG = "HBF";
    /** 状态栏跟随的渐隐/渐显时长（ms）：打开时外部栏渐隐，退出时外部栏渐显。 */
    private static final int SB_FADE_IN_MS = 120;
    private static final int SB_FADE_OUT_MS = 200;
    /** 外部栏渐隐/渐显副本用的层级（挂在 display 根下，高于 App 任务，低于跟随复制体）。 */
    private static final int SB_HEAD_FADE_LAYER = 0x7ffffff0;
    /** transition -> {dc, token, statusSurface, parentSurface, lastLayer(int)} */
    private static final Map<Object, Object[]> ATTACHED = new WeakHashMap<>();
    private static volatile boolean INSTALLED = false;
    /** 最近一次手势状态更新时间 */
    private static volatile long sLastGestureMs = 0;
    /** 退出过渡中：等松手（手势状态结束）后再恢复外部状态栏 */
    private static volatile boolean sShowOutsideOnRelease = false;
    /** 当前过渡命中的 Change（用于读起止 bounds） */
    private Object lastChange = null;
    /** 每个显示当前活动的复制体记录，防止泄漏/残留导致下一次过渡不跟随 */
    private static final Map<Integer, Object[]> ACTIVE_BY_DISPLAY = new java.util.HashMap<>();
    /** 每个显示当前活动的小白条（导航栏）复制体记录 */
    private static final Map<Integer, Object[]> NAV_BY_DISPLAY = new java.util.HashMap<>();
    /** true=使用我们手工 reparent 的方案；false=启用 MIUI 原生 BarFollowAnimation（多状态栏） */
    private static final boolean MANUAL_ATTACH = true;
    /** MIUI 原生 BarFollowAnimation 实验开关（OS4 上无效，保留代码便于以后排查） */
    private static final boolean NATIVE_BARFOLLOW = false;
    /** 小白条复制实验：默认关闭；系统原生 RRO 已经会跟随动画，复制条反而会盖住动画 */
    private static final boolean NAV_COPY = true;
    private static volatile boolean sTargetMultiWindow = false;
    private static volatile boolean sOutsideHidden = false;
    private static volatile Object sLastStatusDc = null;
    private static volatile Object sLastStatusSurface = null;
    /** 真实状态栏 WindowState（恢复时用它重新读取最新 frame / layer，避免旧快照过期）。 */
    private static volatile Object sStatusWindow = null;
    private static volatile Object sOutsideDc = null;
    private static volatile Object sOutsideSurface = null;
    private static volatile int sOutsideX = 0;
    private static volatile int sOutsideY = 0;
    private static volatile int sOutsideLayer = 0;
    /** system_server 的 PathClassLoader（含 services.jar），用于加载 WindowContainer 等服务端类 */
    private static volatile ClassLoader SERVICES_CL = null;
    private static volatile Object sNavDc = null;
    private static volatile Object sNavWindow = null;
    /** 创建镜像所使用的“内容层” source（优先 WindowState 自带 surface）。 */
    private static volatile Object sNavSurface = null;
    /** 预创建并复用的导航栏镜像（SurfaceControl.mirrorSurface 结果）。 */
    private static volatile Object sNavMirror = null;
    /** 当前全局镜像所镜像的 source surface（用于判断 SystemUI 重启后是否失效）。 */
    private static volatile Object sNavMirrorSource = null;
    private static volatile Object sNavToken = null;
    private static volatile Object sNavWinSurface = null;
    private static volatile Object sNavTokenSurface = null;
    /** 镜像来源类型：0=未知 1=WindowState surface（内容层） 2=WindowToken surface（容器） */
    private static volatile int sNavSourceKind = 0;
    /** 预创建镜像是否已确认“有内容”（窗口已可见/animator 已有 surface），未确认的镜像 attach 时会重建 */
    private static volatile boolean sNavMirrorReady = false;
    private static volatile long sNavMirrorCreatedMs = 0L;
    private static volatile boolean sNavRetryActive = false;
    private static volatile int sNavW = 0;
    private static volatile int sNavH = 0;
    /** 每个显示延迟确认恢复任务（避免同一次过渡结束重复堆叠） */
    private static final Map<Integer, Runnable> NAV_RESTORE_TASKS = new java.util.HashMap<>();
    /** 导航栏专用安全看门狗（只负责真实导航栏可见性，不碰状态栏） */
    private static volatile boolean sNavGuardStarted = false;
    // ===== v3.7.7：真实状态栏 reparent（OS3 原生方案）=====
    /** 是否已把真实状态栏 token surface 挂到 App Task 的 StatusBar 容器上。 */
    private static volatile boolean sReparented = false;
    private static volatile Object sReparentDc = null;
    private static volatile Object sReparentSurface = null;
    private static volatile Object sReparentBirthParent = null;
    private static volatile int sReparentBirthLayer = 0;
    private static volatile boolean sWatchdogStarted = false;
    /** 复制体当前可能可见（看门狗据此隐藏残留复制体）。 */
    private static volatile boolean sCopyVisible = false;
    // ===== v4.0.3：外部（真实）状态栏本身的渐隐/渐显 =====
    /** 外部栏渐隐/渐显专用的常驻镜像副本（放在真栏原位置，只用于 alpha 动画）。 */
    private static volatile Object sHeadFadeCopy = null;
    private static volatile Object sHeadFadeSource = null;
    private static volatile boolean sHeadFadeVisible = false;
    /** 退出应用后的“外部栏渐显”是否正在进行。 */
    private static volatile boolean sExternalFadingIn = false;
    private static volatile Object sExternalFadeDc = null;
    private static volatile Object sExternalFadeBar = null;
    private static volatile Object sExternalFadeCopy = null;
    private static volatile int sExternalFadePosX = 0;
    private static volatile int sExternalFadePosY = 0;
    private static volatile int sExternalFadeLayer = 0;
    /** 诊断日志后台写线程队列（主线程只入队，避免文件/DB 写卡住过渡关键帧）。 */
    private static volatile java.util.concurrent.LinkedBlockingQueue<String> sDiagQueue = null;

    // ===== v4.7.0：手势按住 / 最近任务期间隐藏状态栏（修「应用内上滑再下滑闪一下」）=====
    /** 小白条上滑超过这么久仍按住 → 隐藏状态栏（用户方案；来自 HyperOS 手势状态流） */
    private static final long HOLD_HIDE_MS = 260L;
    /** 手势进行中（state 6/12/14/3 开始，9/1/13/16 结束） */
    private static volatile boolean sGestureDown = false;
    private static volatile long sGestureBeganMs = 0L;
    private static volatile long sLastGestureEvtMs = 0L;
    /** 当前状态栏被整体隐藏（真栏移出屏幕 + 复制体隐藏，屏幕上不显示任何状态栏） */
    private static volatile boolean sHideForGesture = false;
    /** 最近任务页（后台管理）显示中，保持隐藏 */
    private static volatile boolean sRecentsMode = false;
    /** 手势已进入收尾（松手回应用 / 回桌面 / 点卡片开应用），下一次收尾时恢复 */
    private static volatile boolean sGestureReturning = false;
    private static volatile int sGestureGen = 0;
    private static volatile int sHideLoopGen = 0;
    private static volatile Object sHideDc = null;
    private static volatile Object sHideSurface = null;
    private static volatile int sHideX = 0;
    private static volatile int sHideY = 0;
    private static volatile int sHideLayer = 0;
    private static volatile long sHideSinceMs = 0L;
    /**
     * 只隐藏「我们的复制体」，不移动真实状态栏。
     * 从桌面进最近任务（新桌面自带最近任务，无过渡）时，真栏由系统自己隐藏/恢复；
     * 我们若把真栏移出屏幕，回桌面时没有任何事件能触发恢复 → 状态栏回不来（v4.7.0 bug）。
     */
    private static volatile boolean sHideOnlyCopies = false;

    // ===== v4.7.0：原生澎湃 3 双状态栏跟随（开关 hbf_native_follow，默认关）=====
    /** SystemUI 进程里的 Application（建第二块状态栏窗口用） */
    private static volatile Object sSysUiApp = null;
    private static volatile boolean sUiHooked = false;
    private static volatile boolean sUiBarCreated = false;
    private static volatile Object sUiBarRoot = null;
    private static volatile Object sUiBarLp = null;
    private static volatile Object sUiBarWm = null;
    private static volatile Object sUiController = null;
    /** type=2041 / title="StatusBar1" 的第二块状态栏窗口（应用栏） */
    private static volatile Object sAppBarWin = null;
    private static volatile Object sHomeBarWin = null;
    private static volatile boolean sNativePrepared = false;
    private static volatile Object sNativePreparedWin = null;
    private static volatile Object sNativeContent = null;
    private static volatile Object sNativeContentSrc = null;
    private static volatile Object sNativeContentParent = null;
    private static volatile Object sNativeDc = null;
    private static volatile String sNativeLast = "-";
    private static volatile int sNativeGate = 0;
    private static volatile int sNativeRoute = 0;
    private static volatile int sNativeAnimTo = 0;

    // ------------------------------------------------------------------
    // libxposed 生命周期
    // ------------------------------------------------------------------

    @Override
    public void onModuleLoaded(io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam param) {
        diag("HBF BUILD v4.7.1 (40701) loaded");
        diag("onModuleLoaded process=" + param.getProcessName() + " systemServer=" + param.isSystemServer());
    }

    @Override
    public void onPackageReady(PackageReadyParam param) {
        try {
            String pkg = param.getPackageName();
            if (param.isFirstPackage()) {
                diag("onPackageReady pkg=" + pkg);
            }
            // v4.7.0：原生双状态栏跟随需要在 SystemUI 进程里建第二块状态栏窗口（StatusBar1）
            if ("com.android.systemui".equals(pkg)) {
                diag("onPackageReady systemui -> native ui hooks");
                installSystemUiHooks(param.getClassLoader());
            }
        } catch (Throwable t) {
            diag("onPackageReady error: " + t);
        }
    }

    @Override
    public void onSystemServerStarting(SystemServerStartingParam param) {
        ClassLoader cl = param.getClassLoader();
        diag("onSystemServerStarting");
        installHooks(cl, "systemServerStarting");
    }

    private void installHooks(ClassLoader cl, String from) {
        if (INSTALLED) {
            diag("installHooks skipped (already installed), from=" + from);
            return;
        }
        diag("installHooks from=" + from);
        SERVICES_CL = cl;
        try {
            Class<?> transition = Class.forName("com.android.server.wm.Transition", false, cl);
            Class<?> displayContent = Class.forName("com.android.server.wm.DisplayContent", false, cl);
            Class<?> transitionInfo = Class.forName("android.window.TransitionInfo", false, cl);

            Method attach = transition.getDeclaredMethod("handleLegacyRecentsStartBehavior",
                    displayContent, transitionInfo);
            attach.setAccessible(true);
            hook(attach).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    onRecentsStart(chain.getThisObject(), chain.getArgs().get(0), chain.getArgs().get(1));
                } catch (Throwable t) {
                    diag("attach error: " + t);
                }
                return result;
            });

            Method restore = transition.getDeclaredMethod("legacyRestoreNavigationBarFromApp");
            restore.setAccessible(true);
            hook(restore).intercept(chain -> {
                // 先还原状态栏，再让官方 restore / finishTransition 的可见性处理跑完
                try {
                    onRestore(chain.getThisObject());
                } catch (Throwable t) {
                    diag("restore error: " + t);
                }
                return chain.proceed();
            });

            try {
                Class<?> cb = Class.forName("com.android.server.wm.TransitionImpl$2", false, cl);
                Method onState = cb.getDeclaredMethod("onGestureStateUpdated", int.class);
                onState.setAccessible(true);
                hook(onState).intercept(chain -> {
                    Object result = chain.proceed();
                    try {
                        sLastGestureMs = System.currentTimeMillis();
                        int state = ((Integer) chain.getArgs().get(0)).intValue();
                        diag("gestureStateUpdated=" + state);
                        try {
                            onGestureState(state);
                        } catch (Throwable th) {
                            diag("gesture hide state error: " + th);
                        }
                        boolean releaseLike = (state == 1);
                        if (sShowOutsideOnRelease && releaseLike) {
                            // 退出动画在松手后还会继续，这里先保持隐藏，等 onRestore 再恢复，
                            // 否则会出现“App 内复制条 + 外面真实状态栏”同时可见。
                            sShowOutsideOnRelease = false;
                            diag("release: keep outside hidden until transition end");
                        }
                    } catch (Throwable t) {
                        diag("gestureState hook error: " + t);
                    }
                    return result;
                });
                diag("gestureState hook ok");
            } catch (Throwable t) {
                diag("gestureState hook failed: " + t);
            }
            try {
                Class<?> actionChain = Class.forName("com.android.server.wm.ActionChain", false, cl);
                Method finish = transition.getDeclaredMethod("finishTransition", actionChain);
                finish.setAccessible(true);
                hook(finish).intercept(chain -> {
                    Object r = chain.proceed();
                    try {
                        onRestore(chain.getThisObject());
                    } catch (Throwable t) {
                        diag("finishTransition restore error: " + t);
                    }
                    return r;
                });
                diag("finishTransition hook ok");
            } catch (Throwable t) {
                diag("finishTransition hook failed: " + t);
            }
            try {
                Method abort = transition.getDeclaredMethod("abort");
                abort.setAccessible(true);
                hook(abort).intercept(chain -> {
                    Object r = chain.proceed();
                    try {
                        final Object tr = chain.getThisObject();
                        if (sShowOutsideOnRelease) {
                            new android.os.Handler(android.os.Looper.getMainLooper())
                                    .postDelayed(new Runnable() {
                                        @Override
                                        public void run() {
                                            try {
                                                onRestore(tr);
                                            } catch (Throwable t) {
                                                diag("abort delayed restore error: " + t);
                                            }
                                        }
                                    }, 450);
                            diag("abort: outside bar restore delayed 450ms");
                        } else {
                            onRestore(tr);
                        }
                    } catch (Throwable t) {
                        diag("abort cleanup error: " + t);
                    }
                    return r;
                });
            } catch (Throwable t) {
                diag("abort hook failed: " + t);
            }
            // ===== 小白条跟随内置到 LSPosed：替代 KSU 模块的动态 RRO =====
            // 系统只有 Transition 会调用 shouldAttachNavBarToAppDuringTransition()，
            // 这里直接在运行时返回 true，相当于 config_attachNavBarToAppDuringTransition=true，
            // 不需要再装 KSU 模块/覆盖层。
            try {
                Class<?> policy = Class.forName("com.android.server.wm.DisplayPolicy", false, cl);
                Method should = policy.getDeclaredMethod("shouldAttachNavBarToAppDuringTransition");
                should.setAccessible(true);
                hook(should).intercept(chain -> {
                    boolean navFollow = featureEnabled("hbf_nav_follow",
                            "/data/adb/barfollow/opt_nav_follow");
                    Object r = chain.proceed();
                    diag("shouldAttachNavBar orig=" + r + " navFollow=" + navFollow);
                    return navFollow ? Boolean.TRUE : r;
                });
                diag("nav follow hook installed (LSPosed built-in)");
            } catch (Throwable t) {
                diag("policy hook failed: " + t);
            }

            // ===== v4.7.0：原生澎湃 3 双状态栏跟随（开关 hbf_native_follow 打开时生效）=====
            // 方法借鉴自 HyperStatus 项目（双状态栏思路）：OS4 的 SystemUI 只建一块状态栏窗口，
            // 原厂 BarFollowAnimation 因 mStatusBar[1] == null 直接 return；开关打开后由 SystemUI
            // 侧补一块 StatusBar1（type 2041），这里把原厂门控放开、并把路由/内容补齐。
            try {
                Class<?> utils = Class.forName("com.android.server.wm.BarFollowAnimationUtils", false, cl);
                Method multis = utils.getDeclaredMethod("MULTIS_STATUSBAR_ENABLED");
                multis.setAccessible(true);
                hook(multis).intercept(chain -> {
                    sNativeGate++;
                    Object r = chain.proceed();
                    if (nativeFollowEnabled()) {
                        return Boolean.TRUE;
                    }
                    return r;
                });
                diag("native: MULTIS_STATUSBAR_ENABLED hook ok");
            } catch (Throwable t) {
                diag("native: MULTIS hook failed: " + t);
            }
            try {
                Class<?> impl = Class.forName("com.android.server.wm.BarFollowAnimationImpl", false, cl);
                Class<?> ws = Class.forName("com.android.server.wm.WindowState", false, cl);
                Method route = impl.getDeclaredMethod("getDisplayIdWithStatusIdBit", ws, int.class);
                route.setAccessible(true);
                hook(route).intercept(chain -> {
                    if (nativeFollowEnabled() && chain.getArgs().size() > 1) {
                        Object a = chain.getArgs().get(1);
                        if (a instanceof Integer && ((Integer) a).intValue() == 0) {
                            sNativeRoute++;
                            return Integer.valueOf(0);
                        }
                    }
                    return chain.proceed();
                });
                diag("native: route hook ok");
            } catch (Throwable t) {
                diag("native: route hook failed: " + t);
            }
            try {
                Class<?> impl = Class.forName("com.android.server.wm.BarFollowAnimationImpl", false, cl);
                Class<?> ctl = Class.forName("com.android.server.wm.MiuiStatusBarController", false, cl);
                for (final String mn : new String[]{"animateStatusBarTo", "reparentStausBarToAppTask"}) {
                    try {
                        for (Method m : ctl.getDeclaredMethods()) {
                            if (!m.getName().equals(mn)) continue;
                            m.setAccessible(true);
                            hook(m).intercept(chain -> {
                                sNativeAnimTo++;
                                return chain.proceed();
                            });
                            break;
                        }
                    } catch (Throwable ignored) {
                    }
                }
                diag("native: controller probe hooks ok");
            } catch (Throwable t) {
                diag("native: controller probe hooks failed: " + t);
            }

            // ===== 启用 MIUI 原生 BarFollowAnimation（OS3 的多状态栏跟随实现）=====
            if (NATIVE_BARFOLLOW) {
            try {
                Class<?> utils = Class.forName("com.android.server.wm.BarFollowAnimationUtils", false, cl);
                Method multis = utils.getDeclaredMethod("MULTIS_STATUSBAR_ENABLED");
                multis.setAccessible(true);
                hook(multis).intercept(chain -> {
                    Object r = chain.proceed();
                    diag("MULTIS_STATUSBAR_ENABLED orig=" + r + " -> true");
                    return Boolean.TRUE;
                });
            } catch (Throwable t) {
                diag("multis hook failed: " + t);
            }
            try {
                Class<?> miuiSettings = Class.forName("android.provider.MiuiSettings$Global", false, cl);
                for (Method m : miuiSettings.getDeclaredMethods()) {
                    if (!m.getName().equals("getBoolean") || m.getParameterTypes().length != 2) {
                        continue;
                    }
                    m.setAccessible(true);
                    hook(m).intercept(chain -> {
                        Object key = chain.getArgs().size() > 1 ? chain.getArgs().get(1) : null;
                        if ("support_status_bar_follow".equals(String.valueOf(key))) {
                            diag("support_status_bar_follow -> true");
                            return Boolean.TRUE;
                        }
                        return chain.proceed();
                    });
                    diag("MiuiSettings.getBoolean hook ok");
                    break;
                }
            } catch (Throwable t) {
                diag("miuiSettings hook failed: " + t);
            }
            try {
                Class<?> infoCls = Class.forName("android.window.TransitionInfo", false, cl);
                Class<?> impl = Class.forName("com.android.server.wm.BarFollowAnimationImpl", false, cl);
                Method startBar = impl.getDeclaredMethod("startBarAnimation", infoCls);
                startBar.setAccessible(true);
                hook(startBar).intercept(chain -> {
                    diag("native startBarAnimation");
                    return chain.proceed();
                });
                Method startSb = impl.getDeclaredMethod("startStatusBarAnimation", infoCls);
                startSb.setAccessible(true);
                hook(startSb).intercept(chain -> {
                    diag("native startStatusBarAnimation");
                    return chain.proceed();
                });
                diag("native barFollow hooks ok");
            } catch (Throwable t) {
                diag("native barFollow hooks failed: " + t);
            }
            try {
                Class<?> sbc = Class.forName("com.android.server.wm.MiuiStatusBarController", false, cl);
                Method upd = sbc.getDeclaredMethod("updateStatusBarAppOpen");
                upd.setAccessible(true);
                hook(upd).intercept(chain -> {
                    diag("native updateStatusBarAppOpen");
                    return chain.proceed();
                });
                Class<?> createBar = Class.forName("com.android.server.wm.BarFollowAnimationImpl$CreateBarRunnable", false, cl);
                Method run = createBar.getDeclaredMethod("run");
                run.setAccessible(true);
                hook(run).intercept(chain -> {
                    diag("native CreateBarRunnable.run");
                    return chain.proceed();
                });
                diag("statusBarController hooks ok");
            } catch (Throwable t) {
                diag("statusBarController hooks failed: " + t);
            }

            }
            // ===== 提前创建导航栏复制体（避免打开应用时来不及复制） =====
            try {
                Class<?> stub = Class.forName("com.android.server.wm.BarFollowAnimationStub", false, cl);
                Class<?> dcCls = Class.forName("com.android.server.wm.DisplayContent", false, cl);
                Class<?> wsCls = Class.forName("com.android.server.wm.WindowState", false, cl);
                java.lang.reflect.Method init = stub.getDeclaredMethod("initNavigationBarState", dcCls, wsCls);
                init.setAccessible(true);
                hook(init).intercept(chain -> {
                    Object r = chain.proceed();
                    try {
                        Object dc = chain.getArgs().get(0);
                        Object navWindow = chain.getArgs().get(1);
                        precreateNavCopy(dc, navWindow);
                    } catch (Throwable t) {
                        diag("precreate nav copy error: " + t);
                    }
                    return r;
                });
                diag("initNavigationBarState precreate hook ok");
            } catch (Throwable t) {
                diag("precreate hook failed: " + t);
            }

            INSTALLED = true;
            diag("hooks installed (from " + from + ")");
            // v3.7.7：兜底看门狗，过渡异常中断时把被移出屏幕/被 reparent 的真实状态栏恢复回来
            startSafetyWatchdog();
        } catch (Throwable t) {
            diag("hook install failed from=" + from + ": " + t);
        }
    }

    // ------------------------------------------------------------------
    // attach
    // ------------------------------------------------------------------

    /** 读取开关：优先 Settings.Global（system_server 可读），再退回标记文件。 */
    private static boolean featureEnabled(String key, String fileOff) {
        try {
            Object ctx = systemContext();
            if (ctx != null) {
                Class<?> global = Class.forName("android.provider.Settings$Global");
                Class<?> crCls = Class.forName("android.content.ContentResolver");
                Method get = global.getMethod("getString", crCls, String.class);
                Object cr = ctx.getClass().getMethod("getContentResolver").invoke(ctx);
                Object v = get.invoke(null, cr, key);
                if (v instanceof String) {
                    String s = (String) v;
                    if ("1".equals(s) || "true".equalsIgnoreCase(s) || "on".equalsIgnoreCase(s)) {
                        return true;
                    }
                    if ("0".equals(s) || "false".equalsIgnoreCase(s) || "off".equalsIgnoreCase(s)) {
                        return false;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return !new File(fileOff).exists();
    }

    /**
     * 「真实状态栏跟随（实验）」总开关：Settings.Global 优先，其次 /data/system 标记文件
     * （system_server 一定能读），最后 /data/adb/barfollow 标记文件。状态写进日志便于排查。
     */
    private static boolean isSbReparentEnabled() {
        Boolean setting = null;
        try {
            Object ctx = systemContext();
            if (ctx != null) {
                Class<?> global = Class.forName("android.provider.Settings$Global");
                Class<?> crCls = Class.forName("android.content.ContentResolver");
                Method get = global.getMethod("getString", crCls, String.class);
                Object cr = ctx.getClass().getMethod("getContentResolver").invoke(ctx);
                Object v = get.invoke(null, cr, "hbf_sb_reparent");
                if (v instanceof String) {
                    String s = (String) v;
                    if ("1".equals(s) || "true".equalsIgnoreCase(s) || "on".equalsIgnoreCase(s)) {
                        setting = Boolean.TRUE;
                    } else if ("0".equals(s) || "false".equalsIgnoreCase(s)
                            || "off".equalsIgnoreCase(s)) {
                        setting = Boolean.FALSE;
                    }
                }
            }
        } catch (Throwable t) {
            diag("SB_REPARENT setting read error: " + t);
        }
        boolean fileSys = false;
        boolean fileAdb = false;
        try {
            fileSys = new File("/data/system/hbf_sb_reparent").exists();
            fileAdb = new File("/data/adb/barfollow/opt_sb_reparent").exists();
        } catch (Throwable ignored) {
        }
        boolean on = setting != null ? setting.booleanValue() : (fileSys || fileAdb);
        diag("SB_REPARENT gate setting=" + setting + " fileSys=" + fileSys
                + " fileAdb=" + fileAdb + " on=" + on);
        return on;
    }

    private void onRecentsStart(Object transition, Object dc, Object info) {
        Object controller = field(transition, "mController");
        boolean navAttached = bool(controller, "mNavigationBarAttachedToApp");
        int displayId = intField(dc, "mDisplayId");
        diag("recentsStart navAttached=" + navAttached + " display=" + displayId
                + " changes=" + describeChanges(info));
        if (!MANUAL_ATTACH) {
            return;
        }
        if (!featureEnabled("hbf_enabled", "/data/adb/barfollow/hook.disabled")) {
            diag("hook disabled by app setting");
            return;
        }
        if (ATTACHED.containsKey(transition)) {
            return;
        }

        // ===== v4.7.0：原生澎湃 3 双状态栏跟随（开关 hbf_native_follow）=====
        // 开关打开且第二块状态栏窗口就绪 → 交给原厂 MiuiStatusBarController 跟随，
        // 本 hook 不再挂镜像复制体（否则同一时刻两块栏）；未就绪则自动退回镜像方案。
        if (nativeFollowEnabled()) {
            try {
                String nr = nativeFollowTransition(transition, dc, info);
                diag("native: transition -> " + nr);
                if ("ok".equals(nr)) {
                    return;
                }
            } catch (Throwable t) {
                diag("native: transition error " + t);
            }
        }
        // ===== v4.7.0：手势按住 / 最近任务期间保持隐藏 =====
        if (sHideForGesture) {
            if (sGestureReturning || !sRecentsMode) {
                // 收尾过渡：状态栏保持隐藏，等 onRestore 统一恢复（避免又在半路闪一下）
                diag("hide: transition while gesture-hidden -> skip attach");
                return;
            }
            diag("hide: transition in recents -> restore then follow");
            restoreAfterGestureHide("recents-transition", false);
        }

        Object policy = call(dc, "getDisplayPolicy");
        if (policy == null) {
            diag("attach skip: policy null");
            return;
        }
        if (!isTaskLevelTransition(info)) {
            diag("attach skip: in-app activity transition (no Task container)");
            return;
        }
        if (isSuperIslandTransition(info)) {
            diag("attach skip: super island transition");
            return;
        }
        Object statusWindow = call(policy, "getStatusBar");
        if (statusWindow == null) {
            Object arr = field(policy, "mStatusBar");
            if (arr instanceof Object[] && ((Object[]) arr).length > 0) {
                statusWindow = ((Object[]) arr)[0];
            }
        }
        if (statusWindow == null) {
            diag("attach skip: statusBar window null");
            return;
        }
        Object token = field(statusWindow, "mToken");
        if (token == null) {
            diag("attach skip: statusBar token null");
            return;
        }
        sStatusWindow = statusWindow;

        Object asyncRotation = call(dc, "getAsyncRotationController");
        if (asyncRotation != null) {
            diag("attach skip: asyncRotation active");
            return;
        }

        int recentsDisplayId = intField(transition, "mRecentsDisplayId");
        if (recentsDisplayId < 0) {
            recentsDisplayId = displayId;
        }

        // 官方只在「回桌面/关闭」时挂导航栏（navAttached=true, mode 2/4）；
        // navAttached=false 时说明是「打开 App」（mode 1/3），我们主动把状态栏挂到正在打开的 Task。
        int[] modes = navAttached ? new int[]{2, 4} : new int[]{1, 2, 3, 4};
        String tag = navAttached ? "close" : "open";
        Object target = findTarget(info, recentsDisplayId, modes);
        if (target != null && isSystemUiOrIsland(target)) {
            diag("attach skip: target is systemui/super island package=" + taskPackageName(target));
            return;
        }
        // ===== v4.6.0：小窗 / 超级岛 → 状态栏保持原位，本次过渡整段不跟随 =====
        // 只按「本次目标任务的 windowingMode / 是否在超级岛 mIslandApp 集合里」判定，
        // 不做“leash 名字含 island/systemui”这类宽泛过滤，避免普通过渡被误跳过。
        if (skipFollowForFloatingOrIsland(target, info, navAttached)) {
            return;
        }
        boolean targetMultiWindow = target != null
                && Boolean.TRUE.equals(call(target, "inMultiWindowMode"));
        if (!targetMultiWindow && lastChange != null) {
            try {
                Object b = call(lastChange, "getStartAbsBounds");
                targetMultiWindow = rectTop(b) > 0;
            } catch (Throwable ignored) {
            }
        }
        sTargetMultiWindow = targetMultiWindow;
        diag("targetMultiWindow=" + targetMultiWindow);
        Object targetSurface = null;
        if (target != null) {
            targetSurface = call(target, "getSurfaceControl");
        }
        if (targetSurface == null) {
            // 某些“返回/回退”动画里 WindowContainer.fromBinder 解析不到 Task，
            // 直接拿 TransitionInfo.Change 的 leash（动画实际作用的 Surface）挂复制条，
            // 这样返回动画期间状态栏也能跟着 App 走。
            if (countStandardChanges(info) == 0) {
                diag("attach skip(" + tag + "): no STANDARD change (system window/super island?)");
                return;
            }
            Object[] leashTarget = findLeashTarget(info, recentsDisplayId);
            if (leashTarget == null) {
                diag("attach skip(" + tag + "): target task/leash null (display=" + recentsDisplayId + ")");
                return;
            }
            lastChange = leashTarget[0];
            targetSurface = leashTarget[1];
            diag("fallback leash target(" + tag + ")");
        }

        if (navAttached) {
            Object[] closeLeash = findChangeLeash(info, recentsDisplayId, new int[]{2, 4});
            if (closeLeash != null && closeLeash[1] != null) {
                targetSurface = closeLeash[1];
                lastChange = closeLeash[0];
                diag("close leash target");
            }
        }

        Object statusSurface = call(token, "getSurfaceControl");
        if (statusSurface == null || targetSurface == null) {
            diag("attach skip(" + tag + "): surface null status=" + (statusSurface != null)
                    + " target=" + (targetSurface != null));
            return;
        }

        // 模仿 OS3：不搬动真实状态栏，复制一条（mirrorSurface）跟随动画。
        // 复制体按显示常驻复用：打断/快速连续过渡时不会因为反复创建/销毁而闪一下。
        Object mirror = obtainCopy(dc, token, statusSurface, targetSurface);
        if (mirror == null) {
            diag("copy bar(" + tag + "): mirrorSurface failed");
            return;
        }
        Object layerObj = call(token, "getLastLayer");
        int lastLayer = layerObj instanceof Integer ? ((Integer) layerObj).intValue() : 0;
        Object t = call(dc, "getPendingTransaction");
        if (t == null) {
            diag("attach skip(" + tag + "): pendingTransaction null");
            return;
        }
        boolean appSwitch = false;
        if (!navAttached) {
            try {
                Object barFrame = call(statusWindow, "getFrame");
                int barBottom = rectBottom(barFrame);
                Object startBounds = lastChange == null ? null : call(lastChange, "getStartAbsBounds");
                int startTop = rectTop(startBounds);
                appSwitch = barBottom > 0 && startTop >= 0 && startTop <= barBottom;
                diag("coverAtStart=" + appSwitch + " startTop=" + startTop + " barBottom=" + barBottom);
            } catch (Throwable t2) {
                diag("coverAtStart error: " + t2);
            }
        }
        int posX = 0;
        int posY = 0;
        try {
            Object frame = call(statusWindow, "getFrame");
            posX = rectLeft(frame);
            posY = rectTop(frame);
        } catch (Throwable ignored) {
        }
        boolean exitHideOn = featureEnabled("hbf_opt_exit_hide", "/data/adb/barfollow/opt_exit_hide");
        boolean switchHideOn = featureEnabled("hbf_opt_switch_hide", "/data/adb/barfollow/opt_switch_hide");
        boolean openCoverOn = featureEnabled("hbf_opt_open_cover", "/data/adb/barfollow/opt_open_cover");
        int stdCount = countStandardChanges(info);
        if (stdCount >= 2) {
            appSwitch = true;
        }
        diag("switches: exit=" + exitHideOn + " switch=" + switchHideOn
                + " openCover=" + openCoverOn + " stdCount=" + stdCount
                + " appSwitch=" + appSwitch);
        boolean hasMode1 = countModes(info, new int[]{1}) > 0; // OPEN：从应用内打开/切换
        boolean hasMode3 = countModes(info, new int[]{3}) > 0; // TO_FRONT：从桌面打开
        boolean hasMode2 = countModes(info, new int[]{2}) > 0; // CLOSE：退出
        boolean hasMode4 = countModes(info, new int[]{4}) > 0; // TO_BACK：旧任务后退
        boolean switchTransition;
        boolean closeTransition;
        boolean openTransition;
        if (navAttached) {
            // 退出到桌面：官方把导航栏挂到 App 上
            closeTransition = true;
            switchTransition = false;
            openTransition = false;
        } else if (appSwitch && countStandardChanges(info) >= 2) {
            // 真正的 App 间切换（两个 STANDARD 任务），走“左右切换”开关
            switchTransition = true;
            closeTransition = false;
            openTransition = false;
        } else if (hasMode3 || hasMode1) {
            // 从桌面打开应用，走“打开时盖住外部状态栏”开关
            openTransition = true;
            switchTransition = false;
            closeTransition = false;
        } else {
            // 快速打断/异常过渡兜底
            closeTransition = hasMode2 || hasMode4;
            openTransition = !closeTransition;
            switchTransition = false;
        }
        diag("modes: m1=" + hasMode1 + " m2=" + hasMode2 + " m3=" + hasMode3
                + " m4=" + hasMode4);
        diag("branch: switch=" + switchTransition + " close=" + closeTransition
                + " open=" + openTransition);
        boolean wantCopy = true;
        boolean wantReparent = false;
        boolean statusHidden = false;
        boolean externalFadeOut = false;   // 打开应用：外部（真）状态栏渐隐
        boolean externalFadeIn = false;    // 退出应用：外部（真）状态栏渐显
        float reparentStartAlpha = 1f;
        // 新过渡开始前，先把上一轮没跑完的“外部栏渐显”收尾，避免两条流程打架
        abortExternalFadeIn("new transition starts");
        // 「真实状态栏跟随（实验）」开关：打开后打开/返回都把真实状态栏挂到 App 窗口上，
        // 跟随的是系统真实 Surface；不可用（拿不到容器/父 Surface）自动退回镜像复制方案。
        boolean reparentOn = isSbReparentEnabled();
        // v3.7.7：真实状态栏的隐藏与复制体的挂载全部写进 WM 的 pending transaction，
        // 由 WM 在本次布局/动画帧里与自己的写入一起提交（不再用独立事务 apply），
        // 从而消除“真栏已移出但复制体还没出现”的空白帧和 WM 写回竞态。
        if (switchTransition) {
            if (switchHideOn) {
                moveOutsideBar(t, statusSurface);
                markOutsideHidden(dc, statusSurface, posX, posY, lastLayer);
                statusHidden = true;
                wantCopy = true;
                sShowOutsideOnRelease = false;
                diag("app switch: hide outside bar (wm-tx)");
            } else {
                restoreOutsideNormal(t, statusSurface, posX, posY, lastLayer);
                wantCopy = false;
                sShowOutsideOnRelease = false;
                diag("app switch: switch OFF -> outside bar normal, no copy");
            }
        } else if (closeTransition || navAttached) {
            if (reparentOn && target != null && !sTargetMultiWindow) {
                wantReparent = true;
                wantCopy = false;
                statusHidden = false;
                reparentStartAlpha = 1f;
                sShowOutsideOnRelease = false;
                diag("exit: try REAL reparent + fade-out (pkg="
                        + taskPackageName(target) + ")");
            } else if (exitHideOn) {
                // 返回/退出动画：真栏移出屏幕，复制体跟着关闭窗口走；收尾时外部栏 0→1 渐显
                moveOutsideBar(t, statusSurface);
                markOutsideHidden(dc, statusSurface, posX, posY, lastLayer);
                statusHidden = true;
                wantCopy = true;
                externalFadeIn = true;
                sShowOutsideOnRelease = false;
                diag("exit: hide outside bar, external fade-in on finish (navAttached="
                        + navAttached + ")");
            } else {
                restoreOutsideNormal(t, statusSurface, posX, posY, lastLayer);
                sShowOutsideOnRelease = false;
                diag("exit: switch OFF -> outside bar normal");
            }
        } else {
            if (openCoverOn) {
                if (reparentOn && target != null && !sTargetMultiWindow) {
                    wantReparent = true;
                    wantCopy = false;
                    statusHidden = false;
                    reparentStartAlpha = 0f;
                    diag("open: try REAL reparent + fade-in (pkg="
                            + taskPackageName(target) + ")");
                } else {
                    moveOutsideBar(t, statusSurface);
                    markOutsideHidden(dc, statusSurface, posX, posY, lastLayer);
                    statusHidden = true;
                    wantCopy = true;
                    externalFadeOut = true;
                }
            } else {
                restoreOutsideNormal(t, statusSurface, posX, posY, lastLayer);
                startNormalLayerLoop(dc, transition, statusSurface, lastLayer, posX, posY);
                wantCopy = false;
            }
            sShowOutsideOnRelease = false;
            diag("open: cover=" + openCoverOn + " openTransition=" + openTransition
                    + " reparent=" + wantReparent + " extFadeOut=" + externalFadeOut);
        }

        if (wantReparent) {
            boolean ok = attachRealReparent(dc, target, token, statusSurface, mirror,
                    lastLayer, reparentStartAlpha);
            if (!ok) {
                wantReparent = false;
                wantCopy = true;
                moveOutsideBar(t, statusSurface);
                markOutsideHidden(dc, statusSurface, posX, posY, lastLayer);
                statusHidden = true;
                if (reparentStartAlpha < 1f) {
                    externalFadeOut = true;
                } else {
                    externalFadeIn = true;
                }
                diag("REAL reparent unavailable -> fallback mirror");
            }
        }
        if (!wantCopy && !wantReparent) {
            Object root = call(dc, "getSurfaceControl");
            if (root != null) {
                call(t, "reparent", new Object[]{mirror, root});
            }
            call(t, "hide", new Object[]{mirror});
            diag("copy skipped: toggle OFF");
            return;
        }
        if (wantCopy) {
            if (statusSurface != null && !statusHidden) {
                call(t, "setAlpha", new Object[]{statusSurface, Float.valueOf(1f)});
            }
            call(t, "reparent", new Object[]{mirror, targetSurface});
            call(t, "show", new Object[]{mirror});
            call(t, "setAlpha", new Object[]{mirror, Float.valueOf(1f)});
            call(t, "setLayer", new Object[]{mirror, Integer.valueOf(0x7fffffff)});
            call(t, "setPosition", new Object[]{mirror, Float.valueOf(0f), Float.valueOf(0f)});
            sCopyVisible = true;
        }
        if (externalFadeOut) {
            // 外部状态栏渐隐：真栏移出屏幕的同帧，把一份“真栏副本”顶到原位置，再 1→0 淡出
            startExternalFadeOut(dc, t, token, statusSurface, posX, posY, lastLayer);
        }
        diag("wm tx queued copy=" + wantCopy + " reparent=" + wantReparent
                + " hidden=" + statusHidden
                + " t=" + android.os.SystemClock.uptimeMillis());
        Object wm = field(dc, "mWmService");
        if (wm != null) {
            call(wm, "scheduleAnimationLocked");
        }
        Object[] aRec = ACTIVE_BY_DISPLAY.get(Integer.valueOf(displayId));
        if (aRec != null) {
            aRec[0] = dc;
            aRec[2] = statusSurface;
            aRec[3] = Integer.valueOf(lastLayer);
            aRec[4] = targetSurface;
            aRec[5] = transition;
            if (aRec.length > 9) {
                aRec[8] = Integer.valueOf(posX);
                aRec[9] = Integer.valueOf(posY);
            }
        }
        if (aRec != null) {
            if (aRec.length > 11) {
                aRec[11] = Boolean.valueOf(statusHidden);
            }
            if (wantReparent && aRec.length > 12) {
                aRec[12] = sReparentBirthParent;
            }
            if (aRec.length > 10) {
                // 记录本次过渡收尾时是否要做“外部状态栏渐显”
                aRec[10] = Integer.valueOf(externalFadeIn ? 1 : 0);
            }
            aRec[5] = transition;
        }
        ATTACHED.put(transition, aRec);
        diag("STATUS BAR COPY attached(" + tag + ") display=" + displayId
                + " reparent=" + wantReparent + " hidden=" + statusHidden
                + " t=" + android.os.SystemClock.uptimeMillis());
        if (statusHidden) {
            // 隐藏期间持续把“移出屏幕 + alpha=1”写回 WM 事务，防止 WM 的层级/位置写回把真栏露出来。
            startHiddenLayerLoop(dc, transition, statusSurface, posX, posY, lastLayer);
        }
        // 实验开关（真实状态栏 reparent）时，跟随的就是真栏本身，直接对真栏做渐隐/渐显。
        if (wantReparent) {
            if (reparentStartAlpha < 1f) {
                fadeSurface(dc, statusSurface, 0f, 1f, SB_FADE_IN_MS);
                diag("status bar fade-in on REAL bar " + SB_FADE_IN_MS + "ms");
            } else {
                fadeSurface(dc, statusSurface, 1f, 0f, SB_FADE_OUT_MS);
                diag("status bar fade-out on REAL bar " + SB_FADE_OUT_MS + "ms");
            }
        }
        scheduleCopyCleanup();

        // ===== 小白条跟随：只在“从桌面打开应用”时复制一条；退出/切换交给系统原生挂载 =====
        if (openTransition
                || ((closeTransition || switchTransition) && sTargetMultiWindow)) {
            try {
                attachNavCopy(dc, policy, targetSurface, t, displayId, aRec);
            } catch (Throwable t3) {
                diag("nav copy error: " + t3);
            }
        }
    }

    /**
     * 从 TransitionInfo.Change 里取 leash（动画实际作用的 Surface），
     * 用于 WindowContainer.fromBinder 解析不到 Task 的“返回动画”。
     * 返回 [change, leash]，没有则 null。
     */
    /** 按指定 mode 取 change 的 leash。 */
    private Object[] findChangeLeash(Object info, int displayId, int[] modes) {
        try {
            Object changes = call(info, "getChanges");
            if (!(changes instanceof List)) {
                return null;
            }
            for (Object c : (List<?>) changes) {
                if (c == null) {
                    continue;
                }
                Object ti = call(c, "getTaskInfo");
                if (ti != null) {
                    int disp = intField(ti, "displayId");
                    if (disp >= 0 && disp != displayId) {
                        continue;
                    }
                    Object typeObj = call(ti, "getActivityType");
                    int type = typeObj instanceof Integer ? ((Integer) typeObj).intValue() : -1;
                    if (type != 1) {
                        continue;
                    }
                }
                Object modeObj = call(c, "getMode");
                int mode = modeObj instanceof Integer ? ((Integer) modeObj).intValue() : -1;
                boolean modeOk = false;
                for (int m : modes) {
                    if (m == mode) {
                        modeOk = true;
                        break;
                    }
                }
                if (!modeOk) {
                    continue;
                }
                Object leash = call(c, "getLeash");
                if (leash != null) {
                    return new Object[]{c, leash};
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private Object[] findLeashTarget(Object info, int displayId) {
        try {
            Object changes = call(info, "getChanges");
            if (!(changes instanceof List)) {
                return null;
            }
            List<?> list = (List<?>) changes;
            Object fallbackChange = null;
            Object fallbackLeash = null;
            for (Object c : list) {
                if (c == null) {
                    continue;
                }
                Object ti = call(c, "getTaskInfo");
                int disp = ti == null ? displayId : intField(ti, "displayId");
                if (ti != null && disp >= 0 && disp != displayId) {
                    continue;
                }
                Object leash = call(c, "getLeash");
                if (leash == null) {
                    continue;
                }
                Object modeObj = call(c, "getMode");
                int mode = modeObj instanceof Integer ? ((Integer) modeObj).intValue() : -1;
                Object typeObj = ti == null ? null : call(ti, "getActivityType");
                int type = typeObj instanceof Integer ? ((Integer) typeObj).intValue() : -1;
                if (type == 1) {
                    return new Object[]{c, leash};
                }
                if (fallbackChange == null) {
                    fallbackChange = c;
                    fallbackLeash = leash;
                }
            }
            if (fallbackChange != null) {
                return new Object[]{fallbackChange, fallbackLeash};
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 统计过渡中指定 mode 的 change 数。 */
    private int countModes(Object info, int[] modes) {
        int n = 0;
        try {
            Object changes = call(info, "getChanges");
            if (!(changes instanceof List)) {
                return 0;
            }
            for (Object c : (List<?>) changes) {
                if (c == null) {
                    continue;
                }
                Object modeObj = call(c, "getMode");
                int mode = modeObj instanceof Integer ? ((Integer) modeObj).intValue() : -1;
                for (int m : modes) {
                    if (m == mode) {
                        n++;
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return n;
    }

    // ------------------------------------------------------------------
    // 方案 A：预创建导航栏镜像（mirror）+ 真实导航栏 alpha 渐隐
    //   · 真实导航栏（WindowToken 容器 surface）只做 alpha 1→0 / 0→1，绝不挪位置
    //   · 打开 App 时把预创建的镜像 reparent 到 App Task surface 底部跟随动画
    //   · 过渡结束交叉淡出，400ms 后镜像挂回 display root 隐藏
    // ------------------------------------------------------------------

    private void attachNavCopy(Object dc, Object policy, Object targetSurface, Object t,
                               int displayId, Object[] aRec) {
        if (!NAV_COPY) {
            return;
        }
        if (!featureEnabled("hbf_nav_anim", "/data/adb/barfollow/opt_nav_anim")) {
            diag("nav follow disabled by switch");
            return;
        }
        if (dc == null || targetSurface == null) {
            diag("nav attach skip: dc/target null");
            return;
        }
        if (displayId < 0) {
            displayId = intField(dc, "mDisplayId");
        }
        Object navWindow = policy == null ? null : call(policy, "getNavigationBar");
        if (navWindow == null) {
            navWindow = sNavWindow;
        }
        if (navWindow == null) {
            diag("nav attach skip: nav window null");
            return;
        }
        sNavDc = dc;
        sNavWindow = navWindow;
        Object token = field(navWindow, "mToken");
        if (token != null) {
            sNavToken = token;
        }
        Object winSurface = call(navWindow, "getSurfaceControl");
        Object tokenSurface = token == null ? null : call(token, "getSurfaceControl");
        boolean winValid = isValidSurface(winSurface);
        boolean tokenValid = isValidSurface(tokenSurface);
        diag("nav attach probe: winValid=" + winValid + " tokenValid=" + tokenValid
                + " win=" + surfaceInfo(winSurface) + " token=" + surfaceInfo(tokenSurface));
        if (!winValid && !tokenValid) {
            diag("nav attach skip: no valid nav surface");
            return;
        }
        // 镜像来源：优先 WindowState surface（真正画内容的层）；可用 hbf_nav_mirror_src=token 回退
        boolean preferTokenMirror = "token".equals(navStringSetting("hbf_nav_mirror_src", ""));
        Object mirrorSource;
        int sourceKind;
        if (winValid && !preferTokenMirror) {
            mirrorSource = winSurface;
            sourceKind = NAV_SRC_WINDOW;
        } else if (tokenValid) {
            mirrorSource = tokenSurface;
            sourceKind = NAV_SRC_TOKEN;
        } else {
            mirrorSource = winSurface;
            sourceKind = NAV_SRC_WINDOW;
        }
        // 隐藏真实导航栏的 surface：默认 WindowToken 容器，避免动到镜像 source 自身的 alpha
        boolean preferWinHide = "win".equals(navStringSetting("hbf_nav_hide_src", ""));
        Object hideSurface;
        if (preferWinHide) {
            hideSurface = winValid ? winSurface : tokenSurface;
        } else {
            hideSurface = tokenValid ? tokenSurface : winSurface;
        }
        if (hideSurface == null) {
            diag("nav attach skip: hide surface null");
            return;
        }
        Object frame = call(navWindow, "getFrame");
        int navX = rectLeft(frame);
        int navY = rectTop(frame);
        int navH = rectBottom(frame) - rectTop(frame);
        if (navH <= 0) {
            navH = sNavH;
        }
        if (navY < 0 || navH <= 0) {
            diag("nav attach skip: bad nav frame navY=" + navY + " navH=" + navH);
            return;
        }
        Object startBounds = lastChange == null ? null : call(lastChange, "getStartAbsBounds");
        if (sTargetMultiWindow && lastChange != null) {
            try {
                Object endB = call(lastChange, "getEndAbsBounds");
                if (endB != null && rectBottom(endB) > rectTop(endB)) {
                    startBounds = endB;
                    diag("nav attach: use end bounds for split screen bottom=" + rectBottom(endB));
                }
            } catch (Throwable ignored) {
            }
        }
        int appLeft = rectLeft(startBounds);
        int appTop = rectTop(startBounds);
        if (appLeft < 0) {
            appLeft = 0;
        }
        if (appTop < 0) {
            appTop = 0;
        }
        int copyX = navX - appLeft;
        if (copyX < 0) {
            copyX = 0;
        }
        int appBottomForNav = rectBottom(startBounds);
        int copyY;
        if (appBottomForNav > appTop && appBottomForNav - appTop >= navH) {
            // 任务自身高度 - 导航栏高度：全屏时等于 navY-appTop，分屏时贴分屏区域底部
            copyY = appBottomForNav - appTop - navH;
        } else {
            copyY = navY - appTop;
        }
        if (copyY < 0) {
            copyY = 0;
        }
        Object layerObj = token == null ? null : call(token, "getLastLayer");
        int navLayer = layerObj instanceof Integer ? ((Integer) layerObj).intValue() : 0;
        Integer key = Integer.valueOf(displayId);
        Object[] old = NAV_BY_DISPLAY.get(key);
        boolean wasHidden = old != null && isRealHidden(old);
        boolean sameHideSurface = old != null && old.length > 2 && old[2] == hideSurface;
        boolean mirrorVisible = old != null && isNavActive(old)
                && old.length > 1 && old[1] != null;
        Object oldMirror = (old != null && old.length > 1) ? old[1] : null;
        Object mirror = ensureAttachMirror(dc, navWindow, displayId, mirrorSource);
        if (mirror == null) {
            diag("nav attach skip: mirrorSurface failed src="
                    + (sourceKind == NAV_SRC_WINDOW ? "window" : "token"));
            return;
        }
        if (oldMirror != null && oldMirror != mirror && oldMirror != sNavMirror) {
            diag("nav attach: swap mirror, detach old one");
            detachAndDiscardMirror(dc, oldMirror);
        }
        int gen = 1;
        if (old != null && old.length > 16 && old[16] instanceof Integer) {
            gen = ((Integer) old[16]).intValue() + 1;
        }
        Object[] nrec = new Object[18];
        nrec[0] = dc;
        nrec[1] = mirror;
        nrec[2] = hideSurface;
        nrec[3] = Integer.valueOf(navLayer);
        nrec[4] = targetSurface;
        nrec[5] = (aRec != null && aRec.length > 5) ? aRec[5] : null;
        nrec[6] = Integer.valueOf(displayId);
        nrec[7] = Integer.valueOf(navX);
        nrec[8] = Integer.valueOf(navY);
        nrec[9] = Integer.valueOf(navH);
        nrec[10] = navWindow;
        nrec[11] = mirrorSource;
        nrec[12] = Boolean.TRUE;
        nrec[13] = Long.valueOf(System.currentTimeMillis());
        nrec[14] = Boolean.FALSE;
        nrec[15] = Integer.valueOf(Math.max(0, rectRight(frame) - rectLeft(frame)));
        nrec[16] = Integer.valueOf(gen);
        nrec[17] = Integer.valueOf(sourceKind);
        NAV_BY_DISPLAY.put(key, nrec);
        Object tx = newTransaction();
        if (tx == null) {
            // 拿不到事务时宁可不隐藏真实导航栏，保证“没有过渡时一定可见”
            diag("nav attach skip: transaction null");
            nrec[12] = Boolean.FALSE;
            return;
        }
        // 1) 真实导航栏渐隐（旧条淡出）
        call(tx, "setAlpha", new Object[]{hideSurface, Float.valueOf(1f)});
        // 2) 镜像：挂到 App Task surface 底部、最高层
        call(tx, "reparent", new Object[]{mirror, targetSurface});
        call(tx, "setPosition", new Object[]{mirror,
                Float.valueOf(copyX), Float.valueOf(copyY)});
        call(tx, "setLayer", new Object[]{mirror, Integer.valueOf(0x7fffffff)});
        call(tx, "setAlpha", new Object[]{mirror, Float.valueOf(mirrorVisible ? 1f : 0f)});
        call(tx, "show", new Object[]{mirror});
        call(tx, "apply");
        fadeSurface(dc, hideSurface, 1f, 0f, 160);
        nrec[14] = Boolean.TRUE;
        fadeSurface(dc, mirror, 0f, 1f, 200);
        Object wm = field(dc, "mWmService");
        if (wm != null) {
            call(wm, "scheduleAnimationLocked");
        }
        if (aRec != null && aRec.length > 10) {
            aRec[10] = Integer.valueOf(displayId);
        }
        diag("NAV MIRROR attached(open) display=" + displayId
                + " src=" + (sourceKind == NAV_SRC_WINDOW ? "window" : "token")
                + " hide=" + (hideSurface == tokenSurface ? "token" : "window")
                + " navX=" + navX + " navY=" + navY + " navH=" + navH
                + " appTop=" + appTop + " copyX=" + copyX + " copyY=" + copyY
                + " wasHidden=" + wasHidden + " mirrorVisible=" + mirrorVisible
                + " gen=" + gen);
    }

    private Object obtainNavCopy(Object dc, Object token, Object navSurface, Object targetSurface) {
        // 方案 A 的镜像由 precreateNavCopy/ensureAttachMirror 统一管理；
        // 这里保留旧调用点的兼容语义：确保存在可用 mirror 并返回。
        try {
            Object source = navSurface;
            if (!isValidSurface(source) && token != null) {
                source = call(token, "getSurfaceControl");
            }
            if (!isValidSurface(source)) {
                return null;
            }
            if (sNavMirror != null && isValidSurface(sNavMirror) && sNavMirrorSource == source) {
                return sNavMirror;
            }
            Object mirror = createMirror(source);
            if (mirror != null) {
                parkMirror(dc, mirror);
                sNavMirror = mirror;
                sNavMirrorSource = source;
                sNavSurface = source;
                sNavMirrorReady = true;
                sNavMirrorCreatedMs = System.currentTimeMillis();
                diag("nav copy created (compat) display=" + intField(dc, "mDisplayId"));
            }
            return mirror;
        } catch (Throwable t) {
            diag("obtainNavCopy error: " + t);
            return null;
        }
    }

    /** 过渡结束后延迟确认：没有活动过渡时，强制把状态栏/小白条恢复为可见。 */
    private void scheduleEnsureOriginals(final int displayId) {
        try {
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (!ATTACHED.isEmpty()) {
                            return;
                        }
                        ensureOriginals(displayId);
                    } catch (Throwable ignored) {
                    }
                }
            }, 2200);
        } catch (Throwable ignored) {
        }
    }

    /** 兜底恢复：防止某个过渡异常导致状态栏/小白条永久消失。 */
    private void ensureOriginals(int displayId) {
        try {
            Object[] rec = ACTIVE_BY_DISPLAY.get(Integer.valueOf(displayId));
            if (rec != null) {
                Object dc = rec[0];
                Object original = rec[2];
                Object mirror = rec[1];
                int lastLayer = rec.length > 3 && rec[3] instanceof Integer
                        ? ((Integer) rec[3]).intValue() : 0;
                int posX = rec.length > 8 && rec[8] instanceof Integer
                        ? ((Integer) rec[8]).intValue() : 0;
                int posY = rec.length > 9 && rec[9] instanceof Integer
                        ? ((Integer) rec[9]).intValue() : 0;
                Object t = call(dc, "getPendingTransaction");
                if (t != null) {
                    if (original != null) {
                        call(t, "setAlpha", new Object[]{original, Float.valueOf(1f)});
                        call(t, "setPosition", new Object[]{original,
                                Float.valueOf(posX), Float.valueOf(posY)});
                        call(t, "setLayer", new Object[]{original, Integer.valueOf(lastLayer)});
                    }
                    if (mirror != null) {
                        Object root = call(dc, "getSurfaceControl");
                        if (root != null) {
                            call(t, "reparent", new Object[]{mirror, root});
                        }
                        call(t, "hide", new Object[]{mirror});
                    }
                }
                Object wm = field(dc, "mWmService");
                if (wm != null) {
                    call(wm, "scheduleAnimationLocked");
                }
                diag("ensureOriginals(status) display=" + displayId);
            }
            Object[] nrec = NAV_BY_DISPLAY.get(Integer.valueOf(displayId));
            if (nrec != null) {
                Object dc = nrec[0];
                Object original = nrec[2];
                Object mirror = nrec[1];
                int lastLayer = nrec[3] instanceof Integer ? ((Integer) nrec[3]).intValue() : 0;
                int navX = nrec[7] instanceof Integer ? ((Integer) nrec[7]).intValue() : 0;
                int navY = nrec[8] instanceof Integer ? ((Integer) nrec[8]).intValue() : 0;
                Object t = call(dc, "getPendingTransaction");
                if (t != null) {
                    if (original != null) {
                        call(t, "setAlpha", new Object[]{original, Float.valueOf(1f)});
                        call(t, "setPosition", new Object[]{original,
                                Float.valueOf(navX), Float.valueOf(navY)});
                        call(t, "setLayer", new Object[]{original, Integer.valueOf(lastLayer)});
                    }
                    if (mirror != null) {
                        Object root = call(dc, "getSurfaceControl");
                        if (root != null) {
                            call(t, "reparent", new Object[]{mirror, root});
                        }
                        call(t, "hide", new Object[]{mirror});
                    }
                }
                Object wm = field(dc, "mWmService");
                if (wm != null) {
                    call(wm, "scheduleAnimationLocked");
                }
                diag("ensureOriginals(nav) display=" + displayId);
            }
        } catch (Throwable t) {
            diag("ensureOriginals error: " + t);
        }
    }

    /** 过渡结束：真实导航栏淡回、镜像交叉淡出（onRestore / finishTransition 每条过渡结束都会走到）。 */
    private void restoreNav(int displayId) {
        restoreNavInternal(displayId, false);
    }

    private void scheduleNavRestore(final int displayId, final long delayMs) {
        try {
            final Integer key = Integer.valueOf(displayId);
            final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            Runnable pending = NAV_RESTORE_TASKS.get(key);
            if (pending != null) {
                h.removeCallbacks(pending);
            }
            final Runnable[] self = new Runnable[1];
            self[0] = new Runnable() {
                @Override
                public void run() {
                    try {
                        if (NAV_RESTORE_TASKS.get(key) == self[0]) {
                            NAV_RESTORE_TASKS.remove(key);
                        }
                        Object[] nrec = NAV_BY_DISPLAY.get(key);
                        if (nrec == null) {
                            return;
                        }
                        if (isNavActive(nrec)) {
                            diag("NAV restore confirm skipped (attach still active) display="
                                    + displayId);
                            return;
                        }
                        Object dc = nrec[0];
                        Object mirror = nrec.length > 1 ? nrec[1] : null;
                        Object realSurface = nrec.length > 2 ? nrec[2] : null;
                        Object tx = newTransaction();
                        if (tx != null) {
                            if (isValidSurface(realSurface)) {
                                call(tx, "setAlpha", new Object[]{realSurface, Float.valueOf(1f)});
                            }
                            if (isValidSurface(mirror)) {
                                Object root = dc == null ? null : call(dc, "getSurfaceControl");
                                if (root != null) {
                                    call(tx, "reparent", new Object[]{mirror, root});
                                }
                                call(tx, "setAlpha", new Object[]{mirror, Float.valueOf(1f)});
                                call(tx, "hide", new Object[]{mirror});
                            }
                            call(tx, "apply");
                        }
                        Object wm = dc == null ? null : field(dc, "mWmService");
                        if (wm != null) {
                            call(wm, "scheduleAnimationLocked");
                        }
                        diag("NAV restore confirm display=" + displayId + " delay=" + delayMs);
                    } catch (Throwable t) {
                        diag("NAV restore confirm error: " + t);
                    }
                }
            };
            NAV_RESTORE_TASKS.put(key, self[0]);
            h.postDelayed(self[0], delayMs);
        } catch (Throwable t) {
            diag("scheduleNavRestore error: " + t);
        }
    }

    private void showNavOriginal() {
        // 真实导航栏从未被移动，这里只需确保 alpha 回到 1、镜像不残留
        try {
            for (Integer id : new java.util.ArrayList<>(NAV_BY_DISPLAY.keySet())) {
                restoreNavForced(id.intValue());
            }
        } catch (Throwable ignored) {
        }
    }

    // ----- 方案 A 的导航栏辅助方法 -----

    private static final int NAV_SRC_NONE = 0;
    private static final int NAV_SRC_WINDOW = 1;
    private static final int NAV_SRC_TOKEN = 2;

    private static boolean isValidSurface(Object surface) {
        if (surface == null) {
            return false;
        }
        try {
            Object v = call(surface, "isValid");
            if (v instanceof Boolean) {
                return ((Boolean) v).booleanValue();
            }
        } catch (Throwable ignored) {
        }
        // 拿不到 isValid（ROM 改了实现）时按“非 null 即可用”处理
        return true;
    }

    private static String surfaceInfo(Object surface) {
        if (surface == null) {
            return "null";
        }
        try {
            Object v = call(surface, "isValid");
            String name = String.valueOf(call(surface, "toString"));
            return "{valid=" + v + ",name=" + name + "}";
        } catch (Throwable t) {
            return "{err=" + t + "}";
        }
    }

    private static boolean navSurfaceReady(Boolean visible, Boolean animHasSurface) {
        if (Boolean.TRUE.equals(visible) || Boolean.TRUE.equals(animHasSurface)) {
            return true;
        }
        // 两个信号都拿不到（ROM 改了字段/方法）时退回“surface 有效即可”
        return visible == null && animHasSurface == null;
    }

    /** 读一个字符串开关（Settings.Global），失败返回默认值。仅导航栏方案 A 使用。 */
    private static String navStringSetting(String key, String def) {
        try {
            Object ctx = systemContext();
            if (ctx != null) {
                Class<?> global = Class.forName("android.provider.Settings$Global");
                Class<?> crCls = Class.forName("android.content.ContentResolver");
                Method get = global.getMethod("getString", crCls, String.class);
                Object cr = ctx.getClass().getMethod("getContentResolver").invoke(ctx);
                Object v = get.invoke(null, cr, key);
                if (v instanceof String && ((String) v).length() > 0) {
                    return (String) v;
                }
            }
        } catch (Throwable ignored) {
        }
        return def;
    }

    private static boolean isNavActive(Object[] nrec) {
        return nrec != null && nrec.length > 12 && Boolean.TRUE.equals(nrec[12]);
    }

    private static boolean isRealHidden(Object[] nrec) {
        return nrec != null && nrec.length > 14 && Boolean.TRUE.equals(nrec[14]);
    }

    private static boolean isMirrorReferenced(Object mirror) {
        if (mirror == null) {
            return false;
        }
        try {
            for (Object[] rec : NAV_BY_DISPLAY.values()) {
                if (rec != null && rec.length > 1 && rec[1] == mirror) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static void migrateMirrorRefs(Object oldMirror, Object newMirror) {
        if (oldMirror == null || newMirror == null) {
            return;
        }
        try {
            for (Object[] rec : NAV_BY_DISPLAY.values()) {
                if (rec != null && rec.length > 1 && rec[1] == oldMirror) {
                    rec[1] = newMirror;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /** 把镜像挂到 display root、alpha 0、隐藏（空闲状态，避免残影/被合成）。 */
    private static void parkMirror(Object dc, Object mirror) {
        if (mirror == null) {
            return;
        }
        try {
            Object tx = newTransaction();
            if (tx == null) {
                return;
            }
            Object root = call(dc, "getSurfaceControl");
            if (root != null) {
                call(tx, "reparent", new Object[]{mirror, root});
            }
            call(tx, "setPosition", new Object[]{mirror, Float.valueOf(0f), Float.valueOf(0f)});
            call(tx, "setAlpha", new Object[]{mirror, Float.valueOf(1f)});
            call(tx, "hide", new Object[]{mirror});
            call(tx, "apply");
        } catch (Throwable t) {
            diag("park nav mirror error: " + t);
        }
    }

    private static void discardMirrorNow(Object mirror) {
        if (mirror == null) {
            return;
        }
        try {
            Object tx = newTransaction();
            if (tx != null) {
                call(tx, "remove", new Object[]{mirror});
                call(tx, "apply");
            }
        } catch (Throwable ignored) {
        }
        try {
            call(mirror, "release");
        } catch (Throwable ignored) {
        }
    }

    private static void discardMirrorLater(final Object mirror, final long delayMs) {
        if (mirror == null) {
            return;
        }
        try {
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    discardMirrorNow(mirror);
                }
            }, delayMs);
        } catch (Throwable ignored) {
        }
    }

    private static void detachAndDiscardMirror(Object dc, Object mirror) {
        if (mirror == null) {
            return;
        }
        try {
            Object tx = newTransaction();
            if (tx != null) {
                Object root = dc == null ? null : call(dc, "getSurfaceControl");
                if (root != null) {
                    call(tx, "reparent", new Object[]{mirror, root});
                }
                call(tx, "setAlpha", new Object[]{mirror, Float.valueOf(1f)});
                call(tx, "hide", new Object[]{mirror});
                call(tx, "apply");
            }
        } catch (Throwable ignored) {
        }
        discardMirrorLater(mirror, 2000L);
    }

    /**
     * 预创建/刷新导航栏镜像。
     * mirror 来源优先 WindowState 自身 surface（真正画小白条的内容层），
     * WindowToken surface 只是容器，仅在内容层拿不到（或被 hbf_nav_mirror_src=token 强制）时回退。
     * ready=true 表示创建那一刻导航栏窗口已可见/已有 surface，镜像可信；否则 attach 时会重建。
     */
    private static Object ensureNavMirror(Object dc, Object navWindow, String tag, boolean force) {
        try {
            if (dc == null || navWindow == null) {
                return null;
            }
            Object token = field(navWindow, "mToken");
            Object winSurface = call(navWindow, "getSurfaceControl");
            Object tokenSurface = token == null ? null : call(token, "getSurfaceControl");
            boolean winValid = isValidSurface(winSurface);
            boolean tokenValid = isValidSurface(tokenSurface);
            Object animator = field(navWindow, "mWinAnimator");
            Object hasSurfaceObj = animator == null ? null : call(animator, "hasSurface");
            Boolean animHasSurface = hasSurfaceObj instanceof Boolean
                    ? (Boolean) hasSurfaceObj : null;
            Object visibleObj = call(navWindow, "isVisible");
            Boolean visible = visibleObj instanceof Boolean ? (Boolean) visibleObj : null;
            Object frame = call(navWindow, "getFrame");
            int navW = Math.max(0, rectRight(frame) - rectLeft(frame));
            int navH = Math.max(0, rectBottom(frame) - rectTop(frame));
            boolean preferToken = "token".equals(navStringSetting("hbf_nav_mirror_src", ""));
            Object source = null;
            int kind = NAV_SRC_NONE;
            boolean ready = false;
            if (winValid && !preferToken) {
                source = winSurface;
                kind = NAV_SRC_WINDOW;
                ready = navSurfaceReady(visible, animHasSurface);
            } else if (tokenValid) {
                source = tokenSurface;
                kind = NAV_SRC_TOKEN;
                ready = false;
            } else if (winValid) {
                source = winSurface;
                kind = NAV_SRC_WINDOW;
                ready = navSurfaceReady(visible, animHasSurface);
            }
            diag("NAV MIRROR probe tag=" + tag + " force=" + force
                    + " winValid=" + winValid + " tokenValid=" + tokenValid
                    + " animHasSurface=" + animHasSurface + " visible=" + visible
                    + " src=" + (kind == NAV_SRC_WINDOW ? "window"
                            : kind == NAV_SRC_TOKEN ? "token" : "none")
                    + " w=" + navW + " h=" + navH + " ready=" + ready);
            if (source == null) {
                return null;
            }
            if (!force && sNavMirror != null && isValidSurface(sNavMirror)
                    && sNavMirrorSource == source) {
                if (ready && !sNavMirrorReady) {
                    sNavMirrorReady = true;
                }
                return sNavMirror;
            }
            Object oldMirror = sNavMirror;
            Object mirror = createMirror(source);
            if (mirror == null) {
                diag("NAV MIRROR mirrorSurface failed tag=" + tag);
                return null;
            }
            parkMirror(dc, mirror);
            if (oldMirror != null && oldMirror != mirror) {
                boolean referenced = isMirrorReferenced(oldMirror);
                migrateMirrorRefs(oldMirror, mirror);
                if (!referenced) {
                    discardMirrorNow(oldMirror);
                } else {
                    detachAndDiscardMirror(dc, oldMirror);
                }
            }
            sNavDc = dc;
            sNavWindow = navWindow;
            sNavToken = token;
            sNavWinSurface = winValid ? winSurface : null;
            sNavTokenSurface = tokenValid ? tokenSurface : null;
            sNavSurface = source;
            sNavMirror = mirror;
            sNavMirrorSource = source;
            sNavSourceKind = kind;
            sNavMirrorReady = ready;
            sNavMirrorCreatedMs = System.currentTimeMillis();
            sNavW = navW;
            sNavH = navH;
            diag("NAV MIRROR created tag=" + tag + " src="
                    + (kind == NAV_SRC_WINDOW ? "window" : "token")
                    + " ready=" + ready + " w=" + navW + " h=" + navH
                    + " mirror=" + surfaceInfo(mirror));
            return mirror;
        } catch (Throwable t) {
            diag("ensureNavMirror error: " + t);
            return null;
        }
    }

    /** attach 时取镜像：优先复用本显示记录 / 预创建缓存，都没有就现场创建（并 park 好）。 */
    private Object ensureAttachMirror(Object dc, Object navWindow, int displayId, Object mirrorSource) {
        try {
            Integer key = Integer.valueOf(displayId);
            Object[] old = NAV_BY_DISPLAY.get(key);
            boolean fresh = featureEnabled("hbf_nav_mirror_fresh",
                    "/data/adb/barfollow/opt_nav_fresh_mirror");
            if (!fresh && old != null && old.length > 1
                    && old[1] != null && isValidSurface(old[1])) {
                diag("nav attach: reuse display mirror");
                return old[1];
            }
            if (!fresh && displayId == 0 && sNavMirror != null && isValidSurface(sNavMirror)) {
                diag("nav attach: reuse precreated mirror");
                return sNavMirror;
            }
            if (displayId == 0) {
                Object mirror = ensureNavMirror(dc, navWindow, "attach", !sNavMirrorReady || fresh);
                if (mirror != null) {
                    return mirror;
                }
            }
            Object mirror = createMirror(mirrorSource);
            if (mirror == null) {
                diag("nav attach: createMirror failed");
                return null;
            }
            parkMirror(dc, mirror);
            diag("nav attach: created fallback mirror display=" + displayId);
            if (displayId == 0) {
                Object oldGlobal = sNavMirror;
                if (oldGlobal != null && oldGlobal != mirror) {
                    migrateMirrorRefs(oldGlobal, mirror);
                    detachAndDiscardMirror(dc, oldGlobal);
                }
                sNavMirror = mirror;
                sNavMirrorSource = mirrorSource;
                sNavSourceKind = 0;
                sNavMirrorReady = true;
                sNavMirrorCreatedMs = System.currentTimeMillis();
            }
            return mirror;
        } catch (Throwable t) {
            diag("ensureAttachMirror error: " + t);
            return null;
        }
    }

    /** 预创建失败（此时导航栏窗口 surface 还没创建好）时延迟重试，直到拿到“有内容”的镜像。 */
    private static void scheduleNavPrecreateRetry(final Object dc, final Object navWindow,
                                                  final int attempt) {
        if (attempt > 10) {
            sNavRetryActive = false;
            diag("precreate nav mirror give up attempt=" + attempt);
            return;
        }
        if (attempt == 0) {
            if (sNavRetryActive) {
                diag("precreate nav mirror retry already active");
                return;
            }
            sNavRetryActive = true;
        }
        long delay = attempt <= 1 ? 300L : (attempt <= 4 ? 700L : 1500L);
        try {
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (sNavMirrorReady) {
                            sNavRetryActive = false;
                            return;
                        }
                        Object policy = call(dc, "getDisplayPolicy");
                        Object cur = policy == null ? null : call(policy, "getNavigationBar");
                        Object nw = cur != null ? cur : navWindow;
                        if (nw == null) {
                            scheduleNavPrecreateRetry(dc, navWindow, attempt + 1);
                            return;
                        }
                        sNavDc = dc;
                        sNavWindow = nw;
                        Object mirror = ensureNavMirror(dc, nw, "retry" + attempt,
                                !sNavMirrorReady);
                        if (mirror != null && sNavMirrorReady) {
                            sNavRetryActive = false;
                            diag("precreate nav mirror ready attempt=" + attempt);
                            return;
                        }
                        diag("precreate nav mirror retry pending attempt=" + attempt
                                + " mirror=" + (mirror != null)
                                + " ready=" + sNavMirrorReady);
                        scheduleNavPrecreateRetry(dc, nw, attempt + 1);
                    } catch (Throwable t) {
                        scheduleNavPrecreateRetry(dc, navWindow, attempt + 1);
                    }
                }
            }, delay);
        } catch (Throwable ignored) {
        }
    }

    /** attach 后延迟兜底：即使 onRestore / finishTransition hook 没跑到，也在过渡结束后恢复真实导航栏。 */
    private void startNavRestoreWatchdog(final int displayId, final int attempt) {
        try {
            Object[] nrec = NAV_BY_DISPLAY.get(Integer.valueOf(displayId));
            if (nrec == null) {
                return;
            }
            final int gen = nrec.length > 16 && nrec[16] instanceof Integer
                    ? ((Integer) nrec[16]).intValue() : 0;
            long delay = attempt == 0 ? 700L : 500L;
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                    new Runnable() {
                        @Override
                        public void run() {
                            try {
                                Object[] r = NAV_BY_DISPLAY.get(Integer.valueOf(displayId));
                                if (r == null) {
                                    return;
                                }
                                int curGen = r.length > 16 && r[16] instanceof Integer
                                        ? ((Integer) r[16]).intValue() : 0;
                                if (curGen != gen) {
                                    return;
                                }
                                if (!isNavActive(r)) {
                                    return;
                                }
                                long now = System.currentTimeMillis();
                                boolean transitionRunning = !ATTACHED.isEmpty();
                                boolean gestureRecent = now - sLastGestureMs < 1200;
                                if ((transitionRunning || gestureRecent) && attempt < 16) {
                                    startNavRestoreWatchdog(displayId, attempt + 1);
                                    return;
                                }
                                diag("NAV watchdog restore display=" + displayId
                                        + " attempt=" + attempt + " attached=" + ATTACHED.size()
                                        + " gestureRecent=" + gestureRecent);
                                restoreNavInternal(displayId, false);
                            } catch (Throwable t) {
                                diag("nav watchdog error: " + t);
                            }
                        }
                    }, delay);
        } catch (Throwable ignored) {
        }
    }

    /** 导航栏专用安全看门狗：异常导致真实导航栏 alpha 停在 0 时强制恢复。 */
    private void startNavGuard() {
        if (sNavGuardStarted) {
            return;
        }
        sNavGuardStarted = true;
        try {
            final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            h.postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        long now = System.currentTimeMillis();
                        for (Integer id : new java.util.ArrayList<>(NAV_BY_DISPLAY.keySet())) {
                            Object[] nrec = NAV_BY_DISPLAY.get(id);
                            if (nrec == null || !isNavActive(nrec)) {
                                continue;
                            }
                            long since = nrec.length > 13 && nrec[13] instanceof Long
                                    ? ((Long) nrec[13]).longValue() : 0L;
                            if (now - since > 3000 && ATTACHED.isEmpty()
                                    && now - sLastGestureMs > 1500) {
                                diag("NAV guard: stale attach -> force restore display=" + id);
                                forceRestoreAllNavBars();
                                break;
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                    h.postDelayed(this, 2000);
                }
            }, 2000);
            diag("nav guard started");
        } catch (Throwable ignored) {
        }
    }

    private void forceRestoreAllNavBars() {
        try {
            for (Integer id : new java.util.ArrayList<>(NAV_BY_DISPLAY.keySet())) {
                restoreNavForced(id.intValue());
            }
        } catch (Throwable t) {
            diag("forceRestoreAllNavBars error: " + t);
        }
    }

    /** 强制恢复某显示的真实导航栏（幂等；兜底/安全路径使用）。 */
    private void restoreNavForced(int displayId) {
        restoreNavInternal(displayId, true);
    }

    /**
     * 恢复单个显示：真实导航栏 alpha 0→1 淡入（同时镜像 1→0 交叉淡出），400ms 后确认复位。
     * 真实导航栏只改 alpha，不移动位置。
     */
    private void restoreNavInternal(final int displayId, boolean force) {
        try {
            Integer key = Integer.valueOf(displayId);
            Object[] nrec = NAV_BY_DISPLAY.get(key);
            if (nrec == null) {
                return;
            }
            boolean active = isNavActive(nrec);
            boolean hidden = isRealHidden(nrec);
            if (!force && !active && !hidden) {
                return;
            }
            Object dc = nrec[0];
            Object mirror = nrec.length > 1 ? nrec[1] : null;
            Object realSurface = nrec.length > 2 ? nrec[2] : null;
            boolean mirrorValid = isValidSurface(mirror);
            boolean realValid = isValidSurface(realSurface);
            Object tx = newTransaction();
            if (tx != null) {
                if (realValid) {
                    call(tx, "setAlpha", new Object[]{realSurface, Float.valueOf(1f)});
                }
                if (mirrorValid) {
                    Object root = dc == null ? null : call(dc, "getSurfaceControl");
                    if (root != null) {
                        call(tx, "reparent", new Object[]{mirror, root});
                    }
                    call(tx, "setAlpha", new Object[]{mirror, Float.valueOf(1f)});
                }
                call(tx, "apply");
            }
            if (mirrorValid) {
                fadeSurface(dc, mirror, 1f, 0f, 100);
                final Object mirrorForHide = mirror;
                final Object dcForHide = dc;
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                        new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    Object tx2 = newTransaction();
                                    if (tx2 != null && isValidSurface(mirrorForHide)) {
                                        call(tx2, "hide", new Object[]{mirrorForHide});
                                        call(tx2, "apply");
                                    }
                                } catch (Throwable ignored) {
                                }
                            }
                        }, 140);
            }
            nrec[12] = Boolean.FALSE;
            nrec[14] = Boolean.FALSE;
            Object wm = dc == null ? null : field(dc, "mWmService");
            if (wm != null) {
                call(wm, "scheduleAnimationLocked");
            }
            diag("NAV MIRROR released display=" + displayId + " active=" + active
                    + " hidden=" + hidden
                    + " force=" + force);
            // 400ms 后延迟确认：把镜像挂回 display root 隐藏，真实导航栏 alpha 强制 1
            scheduleNavRestore(displayId, 400L);
        } catch (Throwable t) {
            diag("restoreNav error: " + t);
        }
    }

    /** openCover 关闭时：过渡期间每 16ms 把状态栏强制拉回正常层级，防止被系统压到 App 下面。 */
    private void startNormalLayerLoop(final Object dc, final Object transition,
                                      final Object statusSurface, final int lastLayer,
                                      final int posX, final int posY) {
        try {
            final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            final int[] n = {0};
            Runnable r = new Runnable() {
                @Override
                public void run() {
                    try {
                        if (!ATTACHED.containsKey(transition) || n[0]++ > 120) {
                            return;
                        }
                        Object t = call(dc, "getPendingTransaction");
                        if (t != null) {
                            call(t, "setAlpha", new Object[]{statusSurface, Float.valueOf(1f)});
                            call(t, "setPosition", new Object[]{statusSurface,
                                    Float.valueOf(posX), Float.valueOf(posY)});
                            call(t, "setLayer", new Object[]{statusSurface,
                                    Integer.valueOf(lastLayer)});
                        }
                        Object wm = field(dc, "mWmService");
                        if (wm != null) {
                            call(wm, "scheduleAnimationLocked");
                        }
                    } catch (Throwable ignored) {
                    }
                    h.postDelayed(this, 16);
                }
            };
            h.postDelayed(r, 16);
            diag("normal layer loop started lastLayer=" + lastLayer);
        } catch (Throwable t) {
            diag("normal layer loop error: " + t);
        }
    }

    /** 新建一个独立的 SurfaceControl.Transaction（不污染 WM 的 pending transaction）。 */
    private static Object newTransaction() {
        try {
            ClassLoader cl = SERVICES_CL;
            if (cl == null) {
                cl = Thread.currentThread().getContextClassLoader();
            }
            Class<?> tx = Class.forName("android.view.SurfaceControl$Transaction", true, cl);
            return tx.getConstructor().newInstance();
        } catch (Throwable t) {
            return null;
        }
    }

    /** 取消某个 Surface 上正在进行的渐变动画（避免残留 alpha 写入盖掉新状态）。 */
    private static void cancelFade(Object surface) {
        if (surface == null) {
            return;
        }
        try {
            Runnable old = FADE_TASKS.remove(surface);
            if (old != null) {
                new android.os.Handler(android.os.Looper.getMainLooper()).removeCallbacks(old);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 正在执行的透明度动画：surface -> Runnable（同一个 surface 重复调用会取消上一次） */
    private static final Map<Object, Runnable> FADE_TASKS = new java.util.HashMap<>();

    /**
     * 透明度渐变：直接 apply() transaction（不走 WM 每帧动画），
     * 同一 Surface 的旧动画会被取消，避免快速连续过渡时堆积事务导致 SystemUI/系统软重启。
     */
    private void fadeSurface(final Object dc, final Object surface,
                             final float from, final float to, final int durationMs) {
        fadeSurface(dc, surface, from, to, durationMs, null);
    }

    /** 带完成回调的透明度渐变（onDone 在动画正常跑完后回调，被取消则不回调）。 */
    private void fadeSurface(final Object dc, final Object surface,
                             final float from, final float to, final int durationMs,
                             final Runnable onDone) {
        if (surface == null) {
            return;
        }
        try {
            final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            Runnable old = FADE_TASKS.remove(surface);
            if (old != null) {
                h.removeCallbacks(old);
            }
            final int steps = Math.max(2, durationMs / 20);
            final float delta = (to - from) / steps;
            final Runnable[] self = new Runnable[1];
            self[0] = new Runnable() {
                int i = 0;
                float alpha = from;

                @Override
                public void run() {
                    try {
                        Object t = call(dc, "getPendingTransaction");
                        if (t != null) {
                            call(t, "setAlpha", new Object[]{surface, Float.valueOf(alpha)});
                        }
                        Object wm = field(dc, "mWmService");
                        if (wm != null) {
                            call(wm, "scheduleAnimationLocked");
                        }
                    } catch (Throwable ignored) {
                    }
                    i++;
                    alpha = from + delta * i;
                    if (i <= steps && FADE_TASKS.get(surface) == self[0]) {
                        h.postDelayed(this, 20);
                    } else if (FADE_TASKS.get(surface) == self[0]) {
                        FADE_TASKS.remove(surface);
                        if (onDone != null) {
                            h.post(onDone);
                        }
                    }
                }
            };
            FADE_TASKS.put(surface, self[0]);
            h.post(self[0]);
            diag("fade " + from + "->" + to + " " + durationMs + "ms");
        } catch (Throwable ignored) {
        }
    }

    /** 恢复外部状态栏为正常位置/透明度/层级（开关关闭时使用）。 */    /** 恢复外部状态栏为正常位置/透明度/层级（开关关闭时使用）。 */
    private static void restoreOutsideNormal(Object t, Object statusSurface, int posX, int posY,
                                             int lastLayer) {
        try {
            call(t, "setAlpha", new Object[]{statusSurface, Float.valueOf(1f)});
            call(t, "setPosition", new Object[]{statusSurface,
                    Float.valueOf(posX), Float.valueOf(posY)});
            call(t, "setLayer", new Object[]{statusSurface, Integer.valueOf(lastLayer)});
        } catch (Throwable ignored) {
        }
    }

    /** 统计过渡中 STANDARD activity 的任务数（>=2 视为应用间切换）。 */
    private int countStandardChanges(Object info) {
        int n = 0;
        try {
            Object changes = call(info, "getChanges");
            if (!(changes instanceof List)) {
                return 0;
            }
            for (Object c : (List<?>) changes) {
                if (c == null) {
                    continue;
                }
                Object ti = call(c, "getTaskInfo");
                if (ti == null) {
                    continue;
                }
                Object typeObj = call(ti, "getActivityType");
                int type = typeObj instanceof Integer ? ((Integer) typeObj).intValue() : -1;
                Object modeObj = call(c, "getMode");
                int mode = modeObj instanceof Integer ? ((Integer) modeObj).intValue() : -1;
                if (type == 1 && mode >= 1 && mode <= 4) {
                    n++;
                }
            }
        } catch (Throwable ignored) {
        }
        return n;
    }

    /** 按官方 handleLegacyRecentsStartBehavior 的筛选找目标 Task。 */
    private String taskPackageName(Object task) {
        try {
            Object cn = field(task, "realActivity");
            if (cn == null) {
                cn = call(task, "getRealActivity");
            }
            if (cn != null) {
                Object pkg = call(cn, "getPackageName");
                if (pkg instanceof String) {
                    return (String) pkg;
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            Object intent = call(task, "getBaseIntent");
            if (intent == null) {
                intent = call(task, "getIntent");
            }
            if (intent != null) {
                Object comp = call(intent, "getComponent");
                if (comp != null) {
                    Object pkg = call(comp, "getPackageName");
                    if (pkg instanceof String) {
                        return (String) pkg;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private boolean isSystemUiOrIsland(Object task) {
        String pkg = taskPackageName(task);
        if (pkg == null || pkg.isEmpty()) {
            return false;
        }
        String p = pkg.toLowerCase();
        return p.contains("systemui") || p.contains("island") || p.contains("miui.home");
    }

    private boolean isSuperIslandTransition(Object info) {
        try {
            Object changes = call(info, "getChanges");
            if (!(changes instanceof List)) {
                return false;
            }
            for (Object c : (List<?>) changes) {
                if (c == null) {
                    continue;
                }
                try {
                    Object leash = call(c, "getLeash");
                    String s1 = String.valueOf(leash).toLowerCase();
                    if (s1.contains("island") || s1.contains("superisland")) {
                        diag("detected super island leash: " + s1);
                        return true;
                    }
                } catch (Throwable ignored) {
                }
                try {
                    Object token = call(c, "getContainer");
                    Object binder = token == null ? null : call(token, "asBinder");
                    if (binder == null) {
                        continue;
                    }
                    Class<?> wc = Class.forName("com.android.server.wm.WindowContainer", false,
                            Thread.currentThread().getContextClassLoader());
                    Object container = wc.getMethod("fromBinder", android.os.IBinder.class)
                            .invoke(null, binder);
                    String s2 = String.valueOf(container).toLowerCase();
                    if (s2.contains("island") || s2.contains("systemui")) {
                        diag("detected system/super island container: " + s2);
                        return true;
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    // ------------------------------------------------------------------
    // v4.6.x：小窗 / 超级岛识别
    //
    // v4.6.0 只用 windowingMode + mIslandApp，真机日志（hbf_report 4.6.0）显示：
    //   a) 进小窗那一串过渡里，后一次过渡的 target windowingMode 仍读到 1（全屏），
    //      于是照旧 attach 复制条 → 状态栏仍跟着缩进小窗；
    //   b) mIslandApp 反射在 onRecentsStart 的线程上 ClassNotFoundException
    //      （该线程 context CL 看不到 services 类）。
    // v4.6.1 因此改为几何判据 + SERVICES_CL：
    //   - 扫描本次过渡所有 Task change 的 end bounds，只要有一个不是全屏
    //     （小窗矩形 / 顶部小条 = 超级岛）→ 整段不跟随；
    //   - DynamicIslandService 用 system_server 的 ClassLoader（SERVICES_CL）加载。
    // ------------------------------------------------------------------

    /**
     * 「小窗 / 超级岛不跟随」判定（三条判据，任一命中即整段不跟随）。
     *
     * <p>1) 目标 Task 的 windowingMode 为 FREEFORM(4) / PINNED(2) / MULTI_WINDOW(5)；<br>
     * 2) 目标包名出现在 {@code DynamicIslandService.sInstance.mIslandApp}；<br>
     * 3) 本次过渡里任一 Task change 的 end bounds 不是全屏（小窗/顶部岛条）。<br>
     * 分屏（宽半屏、高全屏）不算，保持原来的跟随行为。
     *
     * <p>开关 {@code hbf_opt_skip_island}：Settings.Global 优先，标记文件
     * {@code /data/adb/barfollow/skip_island.disabled} 存在表示关闭。默认开启。<br>
     * 任何反射/几何读取失败都返回 false（不改动原有行为），保证不会因此变成“完全不跟随”。
     */
    private boolean skipFollowForFloatingOrIsland(Object target, Object info, boolean navAttached) {
        if (!featureEnabled("hbf_opt_skip_island",
                "/data/adb/barfollow/skip_island.disabled")) {
            return false;
        }
        String pkg = taskPackageName(target);
        int mode = target == null ? -1 : windowingModeOf(target);
        if (mode == 4 || mode == 2 || mode == 5) {
            diag("skip follow: floating window mode=" + mode + " pkg=" + pkg);
            return true;
        }
        if (transitionEndsFloating(info)) {
            diag("skip follow: transition ends floating/island pkg=" + pkg);
            return true;
        }
        if (target != null && rectIsFloating(call(target, "getBounds"), "task")) {
            diag("skip follow: target task bounds floating pkg=" + pkg);
            return true;
        }
        // 「上岛」可能在退出方向，也可能在打开方向（真机反馈两种都出现过）：
        // 只要本次过渡涉及的任务正在超级岛上（mIslandApp 命中），就整段不跟随；
        // 用「集合命中」而不是「岛有人就跳过」，避免岛上挂着音乐时普通过渡被误跳过。
        boolean islandHit = islandHostsPackage(pkg) || islandHostsAnyTask(info);
        if (islandHit) {
            diag("skip follow: app on super island pkg=" + pkg + " navAttached=" + navAttached);
            return true;
        }
        diag("skipGate pass mode=" + mode + " pkg=" + pkg + " navAttached=" + navAttached);
        return false;
    }

    /** 本次过渡里任一 Task change 的包名是否正在超级岛上（退出方向判定用）。 */
    private static boolean islandHostsAnyTask(Object info) {
        try {
            Object changes = call(info, "getChanges");
            if (!(changes instanceof List)) {
                return false;
            }
            for (Object c : (List<?>) changes) {
                if (c == null) {
                    continue;
                }
                Object ti = call(c, "getTaskInfo");
                if (ti == null) {
                    continue;
                }
                String p = taskInfoPackage(ti);
                if (p != null && islandHostsPackage(p)) {
                    return true;
                }
            }
        } catch (Throwable t) {
            diag("island task probe failed: " + t);
        }
        return false;
    }

    /** TaskInfo 里取包名（topActivity / baseActivity / origActivity 兜底）。 */
    private static String taskInfoPackage(Object ti) {
        try {
            Object cmp = field(ti, "topActivity");
            if (cmp == null) {
                cmp = field(ti, "baseActivity");
            }
            if (cmp == null) {
                cmp = field(ti, "origActivity");
            }
            if (cmp != null) {
                Object p = call(cmp, "getPackageName");
                if (p instanceof String) {
                    return (String) p;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** WindowContainer.windowingMode：1=FULLSCREEN 2=PINNED 3=SPLIT 4=FREEFORM 5=MULTI_WINDOW；-1=未知。 */
    private static int windowingModeOf(Object wc) {
        try {
            Object v = call(wc, "getWindowingMode");
            if (v instanceof Integer) {
                return ((Integer) v).intValue();
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    /**
     * 本次过渡里有任务窗口停在非全屏位置？（小窗矩形 / 顶部岛条）
     *
     * <p>只看带 TaskInfo 的 change（应用内 Activity 过渡、系统窗口不算），
     * 只看 end bounds（落点），避免“从图标位置起跳”的 start bounds 误判。
     */
    private static boolean transitionEndsFloating(Object info) {
        try {
            Object changes = call(info, "getChanges");
            if (!(changes instanceof List)) {
                return false;
            }
            for (Object c : (List<?>) changes) {
                if (c == null || call(c, "getTaskInfo") == null) {
                    continue;
                }
                if (rectIsFloating(call(c, "getEndAbsBounds"), "end")) {
                    return true;
                }
            }
        } catch (Throwable t) {
            diag("bounds probe failed: " + t);
        }
        return false;
    }

    /**
     * 矩形是否“非全屏”：小窗矩形（宽、高都比屏幕小）或顶部岛条（贴顶且很扁）。
     * 分屏（宽半屏、高全屏）不命中。读不到屏幕尺寸时返回 false（不改原行为）。
     */
    private static boolean rectIsFloating(Object rect, String tag) {
        try {
            int sw = screenDim(true);
            int sh = screenDim(false);
            if (sw <= 0 || sh <= 0 || rect == null) {
                return false;
            }
            int w = rectRight(rect) - rectLeft(rect);
            int h = rectBottom(rect) - rectTop(rect);
            int t = rectTop(rect);
            if (w <= 0 || h <= 0 || t < 0) {
                return false;
            }
            boolean small = w <= (int) (sw * 0.90f) && h <= (int) (sh * 0.85f);
            boolean topStrip = t <= (int) (sh * 0.10f) && h <= (int) (sh * 0.55f);
            diag("rect[" + tag + "] " + w + "x" + h + "@" + t + " screen=" + sw + "x" + sh
                    + " small=" + small + " topStrip=" + topStrip);
            return small || topStrip;
        } catch (Throwable t) {
            diag("rect probe failed: " + t);
            return false;
        }
    }

    /** 屏幕宽/高（px），读不到返回 -1。 */
    private static int screenDim(boolean width) {
        try {
            Object ctx = systemContext();
            if (ctx == null) {
                return -1;
            }
            Object res = call(ctx, "getResources");
            if (res == null) {
                return -1;
            }
            Object dm = call(res, "getDisplayMetrics");
            if (dm == null) {
                return -1;
            }
            return width ? intField(dm, "widthPixels") : intField(dm, "heightPixels");
        } catch (Throwable t) {
            return -1;
        }
    }

    /** 目标包名是否正在超级岛上显示（DynamicIslandService.mIslandApp）。 */
    private static boolean islandHostsPackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return false;
        }
        try {
            ClassLoader cl = SERVICES_CL != null ? SERVICES_CL
                    : Thread.currentThread().getContextClassLoader();
            Class<?> ds = Class.forName("com.android.server.wm.DynamicIslandService", false, cl);
            Object instance = staticField(ds, "sInstance");
            if (instance == null) {
                return false;
            }
            Object raw = field(instance, "mIslandApp");
            if (!(raw instanceof Map)) {
                return false;
            }
            Map<?, ?> apps = (Map<?, ?>) raw;
            String needle = pkg.toLowerCase();
            for (Object key : apps.keySet()) {
                String s = String.valueOf(key).toLowerCase();
                if (s.contains(needle)) {
                    diag("island app hit: " + s + " size=" + apps.size());
                    return true;
                }
            }
            if (!apps.isEmpty()) {
                StringBuilder sb = new StringBuilder();
                for (Object k : apps.keySet()) {
                    sb.append(k).append(';');
                }
                diag("island busy size=" + apps.size() + " keys=" + sb + " target=" + pkg);
            }
        } catch (Throwable t) {
            diag("island probe failed: " + t);
        }
        return false;
    }

    /** 读静态字段（DynamicIslandService.sInstance 这类单例）。 */
    private static Object staticField(Class<?> c, String name) {
        try {
            java.lang.reflect.Field f = c.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private boolean isTaskLevelTransition(Object info) {
        try {
            Object changes = call(info, "getChanges");
            if (!(changes instanceof List)) {
                return false;
            }
            for (Object c : (List<?>) changes) {
                if (c == null) {
                    continue;
                }
                // TaskInfo 非空说明该 change 关联真实任务（二级菜单/应用内 Activity 的 TaskInfo 为 null）
                Object ti = call(c, "getTaskInfo");
                if (ti != null) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private Object findTarget(Object info, int displayId, int[] modes) {
        Object changes = call(info, "getChanges");
        if (!(changes instanceof List)) {
            diag("findTarget: changes not a list");
            return null;
        }
        for (Object change : (List<?>) changes) {
            if (change == null) {
                continue;
            }
            Object ti = call(change, "getTaskInfo");
            if (ti == null) {
                continue;
            }
            if (intField(ti, "displayId") != displayId) {
                continue;
            }
            Object typeObj = call(ti, "getActivityType");
            int type = typeObj instanceof Integer ? ((Integer) typeObj).intValue() : -1;
            if (type != 1) {
                continue;
            }
            Object modeObj = call(change, "getMode");
            int mode = modeObj instanceof Integer ? ((Integer) modeObj).intValue() : -1;
            boolean modeOk = false;
            for (int m : modes) {
                if (m == mode) {
                    modeOk = true;
                    break;
                }
            }
            if (!modeOk) {
                continue;
            }
            Object token = call(change, "getContainer");
            if (token == null) {
                diag("findTarget: change container null");
                continue;
            }
            Object binder = call(token, "asBinder");
            if (binder == null) {
                diag("findTarget: container asBinder null");
                continue;
            }
            lastChange = change;
            Object wc = invokeFromBinder(info, binder);
            if (wc != null) {
                diag("findTarget: got " + wc.getClass().getSimpleName() + " mode=" + mode);
                return wc;
            }
            diag("findTarget: fromBinder returned null");
        }
        return null;
    }

    private Object invokeFromBinder(Object info, Object binder) {
        try {
            ClassLoader cl = SERVICES_CL;
            if (cl == null) {
                cl = Thread.currentThread().getContextClassLoader();
            }
            if (cl == null) {
                cl = ModernHook.class.getClassLoader();
            }
            Class<?> wc = Class.forName("com.android.server.wm.WindowContainer", true, cl);
            Class<?> ibinder = Class.forName("android.os.IBinder", true, cl);
            Method m = wc.getDeclaredMethod("fromBinder", ibinder);
            m.setAccessible(true);
            return m.invoke(null, binder);
        } catch (Throwable t) {
            diag("fromBinder error: " + t);
            return null;
        }
    }

    // ------------------------------------------------------------------
    // restore
    // ------------------------------------------------------------------

    /** 关闭过渡被快速打断：等其它过渡结束（最多 ~2.5s）后再恢复外部状态栏。 */
    private void scheduleAbortRestore(final Object transition, final int attempt) {
        try {
            long delay = attempt == 0 ? 550 : 250;
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                    new Runnable() {
                        @Override
                        public void run() {
                            try {
                                if (hasOtherTransition(transition) && attempt < 8) {
                                    diag("abort restore wait, attempt=" + attempt);
                                    scheduleAbortRestore(transition, attempt + 1);
                                    return;
                                }
                                diag("abort restore now, attempt=" + attempt);
                                onRestore(transition);
                            } catch (Throwable t) {
                                diag("abort delayed restore error: " + t);
                            }
                        }
                    }, delay);
        } catch (Throwable ignored) {
        }
    }

    /** 是否还有除 transition 之外的过渡在进行。 */
    private static boolean hasOtherTransition(Object transition) {
        try {
            for (Object key : ATTACHED.keySet()) {
                if (key != transition) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** 兜底：没有活动过渡/手势时，把被移出屏幕/被 reparent 的真实状态栏恢复回来。 */
    private void startSafetyWatchdog() {
        if (sWatchdogStarted) {
            return;
        }
        sWatchdogStarted = true;
        try {
            final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            h.postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        long now = System.currentTimeMillis();
                        if (ATTACHED.isEmpty() && now - sLastGestureMs > 1500) {
                            if (sHideForGesture) {
                                // v4.7.0：手势/最近任务隐藏中，交给隐藏循环，看门狗不碰
                            } else {
                                if (sOutsideHidden) {
                                    restoreOutsideIfHidden();
                                }
                                if (sReparented) {
                                    restoreReparentIfNeeded();
                                }
                                if (sExternalFadingIn) {
                                    abortExternalFadeIn("watchdog idle");
                                }
                                if (sCopyVisible) {
                                    hideStaleCopiesNow();
                                }
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                    h.postDelayed(this, 1500);
                }
            }, 1500);
            diag("safety watchdog started");
        } catch (Throwable ignored) {
        }
    }

    /** 恢复真实小白条位置/透明度并隐藏复制体（每个过渡结束都做，避免小白条消失）。 */
    private void restoreAllNavOriginals() {
        restoreAllNavOriginalsOnly();
    }

    /** 只处理导航栏、不碰状态栏：任一过渡结束/兜底路径都可以安全调用。 */
    private void restoreAllNavOriginalsOnly() {
        try {
            for (Integer id : new java.util.ArrayList<>(NAV_BY_DISPLAY.keySet())) {
                restoreNavForced(id.intValue());
            }
        } catch (Throwable t) {
            diag("restoreAllNavOriginalsOnly error: " + t);
        }
    }

    /** 恢复所有显示的真实状态栏 + 真实导航栏（并隐藏复制体）。 */
    private void restoreAllOriginals() {
        try {
            for (Object[] rec : ACTIVE_BY_DISPLAY.values()) {
                if (rec == null) {
                    continue;
                }
                Object dc = rec[0];
                Object original = rec[2];
                Object mirror = rec[1];
                int lastLayer = rec[3] instanceof Integer ? ((Integer) rec[3]).intValue() : 0;
                int posX = rec.length > 8 && rec[8] instanceof Integer
                        ? ((Integer) rec[8]).intValue() : 0;
                int posY = rec.length > 9 && rec[9] instanceof Integer
                        ? ((Integer) rec[9]).intValue() : 0;
                Object tx = newTransaction();
                if (tx != null) {
                    if (original != null) {
                        call(tx, "setAlpha", new Object[]{original, Float.valueOf(1f)});
                        call(tx, "setPosition", new Object[]{original,
                                Integer.valueOf(posX), Integer.valueOf(posY)});
                        call(tx, "setLayer", new Object[]{original, Integer.valueOf(lastLayer)});
                    }
                    if (mirror != null) {
                        Object root = call(dc, "getSurfaceControl");
                        if (root != null) {
                            call(tx, "reparent", new Object[]{mirror, root});
                        }
                        call(tx, "hide", new Object[]{mirror});
                    }
                    call(tx, "apply");
                }
                Object wm = field(dc, "mWmService");
                if (wm != null) {
                    call(wm, "scheduleAnimationLocked");
                }
            }
            for (Integer id : new java.util.ArrayList<>(NAV_BY_DISPLAY.keySet())) {
                restoreNav(id.intValue());
            }
        } catch (Throwable t) {
            diag("restoreAllOriginals error: " + t);
        }
    }

    // ------------------------------------------------------------------
    // v4.0.3：外部（真实）状态栏本身的渐隐 / 渐显
    // ------------------------------------------------------------------

    /**
     * 取得「外部状态栏渐隐/渐显」专用副本：镜像真栏内容，挂在 display 根 Surface 上、
     * 用固定高层级和真栏坐标显示（真栏被移出屏幕后由它顶替，只用来做 alpha 动画）。
     */
    private Object obtainHeadFadeCopy(Object dc, Object token, Object statusSurface,
                                      int posX, int posY, int lastLayer) {
        try {
            if (dc == null || statusSurface == null) {
                return null;
            }
            Object copy = sHeadFadeCopy;
            if (copy != null && sHeadFadeSource == statusSurface) {
                return copy;
            }
            if (copy != null) {
                try {
                    call(copy, "release");
                } catch (Throwable ignored) {
                }
            }
            Object mirror = createMirror(statusSurface);
            if (mirror == null) {
                diag("head fade copy: mirrorSurface failed");
                return null;
            }
            Object root = call(dc, "getSurfaceControl");
            if (root == null) {
                diag("head fade copy: display root null");
                return null;
            }
            Object tx = newTransaction();
            if (tx != null) {
                call(tx, "reparent", new Object[]{mirror, root});
                call(tx, "setPosition", new Object[]{mirror,
                        Integer.valueOf(posX), Integer.valueOf(posY)});
                call(tx, "setLayer", new Object[]{mirror,
                        Integer.valueOf(SB_HEAD_FADE_LAYER)});
                call(tx, "setAlpha", new Object[]{mirror, Float.valueOf(0f)});
                call(tx, "hide", new Object[]{mirror});
                call(tx, "apply");
            }
            sHeadFadeCopy = mirror;
            sHeadFadeSource = statusSurface;
            diag("head fade copy created pos=" + posX + "," + posY
                    + " layer=" + SB_HEAD_FADE_LAYER + " root=" + (root != null));
            return mirror;
        } catch (Throwable t) {
            diag("head fade copy error: " + t);
            return null;
        }
    }

    /** 打开应用：外部状态栏副本顶到真栏位置（与真栏移出写在同一事务），然后 1→0 渐隐。 */
    private void startExternalFadeOut(Object dc, Object tx, Object token, Object statusSurface,
                                      int posX, int posY, int lastLayer) {
        try {
            Object copy = obtainHeadFadeCopy(dc, token, statusSurface, posX, posY, lastLayer);
            if (copy == null) {
                return;
            }
            cancelFade(copy);
            if (tx != null) {
                call(tx, "show", new Object[]{copy});
                call(tx, "setAlpha", new Object[]{copy, Float.valueOf(1f)});
                call(tx, "setPosition", new Object[]{copy,
                        Integer.valueOf(posX), Integer.valueOf(posY)});
                call(tx, "setLayer", new Object[]{copy,
                        Integer.valueOf(SB_HEAD_FADE_LAYER)});
                sHeadFadeVisible = true;
            }
            final Object copyFinal = copy;
            fadeSurface(dc, copyFinal, 1f, 0f, SB_FADE_OUT_MS, new Runnable() {
                @Override
                public void run() {
                    try {
                        Object wmt = call(dc, "getPendingTransaction");
                        if (wmt != null) {
                            call(wmt, "hide", new Object[]{copyFinal});
                        }
                        Object wm = field(dc, "mWmService");
                        if (wm != null) {
                            call(wm, "scheduleAnimationLocked");
                        }
                        sHeadFadeVisible = false;
                        diag("external bar fade-out finished");
                    } catch (Throwable ignored) {
                    }
                }
            });
            diag("external bar fade-out " + SB_FADE_OUT_MS + "ms");
        } catch (Throwable t) {
            diag("external fade-out error: " + t);
        }
    }

    /** 退出应用收尾：外部状态栏 0→1 渐显，结束后真栏硬接替（同位置同内容，无跳变）。 */
    private void restoreWithExternalFadeIn(final Object dc, final Object original,
                                           final Object copy, final int posX,
                                           final int posY, final int lastLayer) {
        try {
            cancelFade(copy);
            if (copy != null) {
                Object wmt0 = call(dc, "getPendingTransaction");
                if (wmt0 != null) {
                    call(wmt0, "hide", new Object[]{copy});
                }
                sCopyVisible = false;
            }
            Object headCopy = obtainHeadFadeCopy(dc, field(sStatusWindow, "mToken"), original,
                    posX, posY, lastLayer);
            if (headCopy == null || original == null) {
                sOutsideHidden = false;
                showBarHard(dc, original, posX, posY, lastLayer);
                return;
            }
            cancelFade(headCopy);
            Object wmt = call(dc, "getPendingTransaction");
            if (wmt != null) {
                call(wmt, "show", new Object[]{headCopy});
                call(wmt, "setAlpha", new Object[]{headCopy, Float.valueOf(0f)});
                call(wmt, "setPosition", new Object[]{headCopy,
                        Integer.valueOf(posX), Integer.valueOf(posY)});
                call(wmt, "setLayer", new Object[]{headCopy,
                        Integer.valueOf(SB_HEAD_FADE_LAYER)});
            }
            Object wm = field(dc, "mWmService");
            if (wm != null) {
                call(wm, "scheduleAnimationLocked");
            }
            sHeadFadeVisible = true;
            sExternalFadingIn = true;
            sExternalFadeDc = dc;
            sExternalFadeBar = original;
            sExternalFadeCopy = headCopy;
            sExternalFadePosX = posX;
            sExternalFadePosY = posY;
            sExternalFadeLayer = lastLayer;
            sOutsideHidden = false;
            fadeSurface(dc, headCopy, 0f, 1f, SB_FADE_IN_MS, new Runnable() {
                @Override
                public void run() {
                    finishExternalFadeIn("done");
                }
            });
            diag("external bar fade-in " + SB_FADE_IN_MS + "ms");
        } catch (Throwable t) {
            diag("external fade-in restore error: " + t);
            sExternalFadingIn = false;
            sHeadFadeVisible = false;
            sOutsideHidden = false;
            showBarHard(dc, original, posX, posY, lastLayer);
        }
    }

    /** 真栏硬显示（写 WM pending 事务）。 */
    private void showBarHard(Object dc, Object bar, int posX, int posY, int layer) {
        try {
            if (dc == null || bar == null) {
                return;
            }
            Object wmt = call(dc, "getPendingTransaction");
            if (wmt != null) {
                call(wmt, "show", new Object[]{bar});
                call(wmt, "setAlpha", new Object[]{bar, Float.valueOf(1f)});
                call(wmt, "setPosition", new Object[]{bar,
                        Integer.valueOf(posX), Integer.valueOf(posY)});
                call(wmt, "setLayer", new Object[]{bar, Integer.valueOf(layer)});
            }
            Object wm = field(dc, "mWmService");
            if (wm != null) {
                call(wm, "scheduleAnimationLocked");
            }
        } catch (Throwable ignored) {
        }
    }

    /** 结束“外部栏渐显”：隐藏副本，真栏硬接替。 */
    private void finishExternalFadeIn(String why) {
        boolean was = sExternalFadingIn;
        Object dc = sExternalFadeDc;
        Object bar = sExternalFadeBar;
        Object headCopy = sExternalFadeCopy;
        int posX = sExternalFadePosX;
        int posY = sExternalFadePosY;
        int layer = sExternalFadeLayer;
        sExternalFadingIn = false;
        sHeadFadeVisible = false;
        cancelFade(headCopy);
        if (!was || dc == null) {
            return;
        }
        try {
            Object tx = newTransaction();
            if (tx != null) {
                if (bar != null) {
                    call(tx, "show", new Object[]{bar});
                    call(tx, "setAlpha", new Object[]{bar, Float.valueOf(1f)});
                    call(tx, "setPosition", new Object[]{bar,
                            Integer.valueOf(posX), Integer.valueOf(posY)});
                    call(tx, "setLayer", new Object[]{bar, Integer.valueOf(layer)});
                }
                if (headCopy != null) {
                    call(tx, "hide", new Object[]{headCopy});
                }
                call(tx, "apply");
            }
            Object wm = field(dc, "mWmService");
            if (wm != null) {
                call(wm, "scheduleAnimationLocked");
            }
            diag("external bar fade-in finished (" + why + ") real bar restored");
        } catch (Throwable t) {
            diag("external fade-in finish error: " + t);
        }
    }

    /** 新过渡开始/看门狗兜底：取消没跑完的“外部栏渐显”，立即恢复真栏。 */
    private void abortExternalFadeIn(String why) {
        if (!sExternalFadingIn) {
            return;
        }
        finishExternalFadeIn(why);
    }

    private void onRestore(Object transition) {
        // v4.7.0：手势按住 / 最近任务隐藏期间，过渡收尾不渐显真栏（避免「上滑再下滑闪一下」）
        if (sHideForGesture) {
            handleHiddenRestore(transition);
            return;
        }
        Object[] rec = ATTACHED.remove(transition);
        if (rec == null) {
            // 没有记录：过渡可能被合并/打断，若真实状态栏还在屏幕外/还挂在 App 上就恢复回来。
            if (ATTACHED.isEmpty()) {
                restoreOutsideIfHidden();
                restoreReparentIfNeeded();
            }
            return;
        }
        try {
            Object dc = rec[0];
            Object copy = rec.length > 1 ? rec[1] : null;
            Object original = rec.length > 2 ? rec[2] : null;
            int lastLayer = rec.length > 3 && rec[3] instanceof Integer
                    ? ((Integer) rec[3]).intValue() : 0;
            boolean mine = rec.length > 5 && rec[5] == transition;
            int posX = rec.length > 8 && rec[8] instanceof Integer
                    ? ((Integer) rec[8]).intValue() : 0;
            int posY = rec.length > 9 && rec[9] instanceof Integer
                    ? ((Integer) rec[9]).intValue() : 0;
            boolean statusWasHidden = rec.length > 11 && Boolean.TRUE.equals(rec[11]);
            boolean externalFadeIn = rec.length > 10 && rec[10] instanceof Integer
                    && ((Integer) rec[10]).intValue() == 1;
            Object birthParent = rec.length > 12 ? rec[12] : null;
            boolean reparentMode = birthParent != null && !(birthParent instanceof Boolean);
            // 过渡结束时取消还没跑完的渐变动画，避免残留的 alpha 写入盖掉恢复值
            cancelFade(original);
            cancelFade(copy);
            if (!mine) {
                // 仍然恢复真实状态栏；否则被接管/打断的过渡会把状态栏永久留在屏幕外
                diag("restore (newer transition active, restore original anyway)");
            }
            // 用最新 frame / layer 恢复：rotation、insets、分屏切换后旧快照可能过期
            Object sw = sStatusWindow;
            if (sw != null && original != null) {
                Object f = call(sw, "getFrame");
                if (f != null) {
                    posX = rectLeft(f);
                    posY = rectTop(f);
                }
                Object tok = field(sw, "mToken");
                Object lyr = tok == null ? null : call(tok, "getLastLayer");
                if (lyr instanceof Integer) {
                    lastLayer = ((Integer) lyr).intValue();
                }
            }
            diag("RESTORE t0 hidden=" + statusWasHidden + " reparent=" + reparentMode
                    + " externalFadeIn=" + externalFadeIn
                    + " mine=" + mine + " attached=" + ATTACHED.size()
                    + " t=" + android.os.SystemClock.uptimeMillis());
            if (externalFadeIn && !reparentMode) {
                // 退出应用收尾：外部状态栏 0→1 渐显，结束后真栏硬接替
                restoreWithExternalFadeIn(dc, original, copy, posX, posY, lastLayer);
                for (Integer id : new java.util.ArrayList<>(NAV_BY_DISPLAY.keySet())) {
                    restoreNav(id.intValue());
                }
                diag("STATUS BAR COPY released (external fade-in) t="
                        + android.os.SystemClock.uptimeMillis());
                return;
            }
            if (reparentMode) {
                restoreRealReparent(dc, original, birthParent, posX, posY, lastLayer);
            }
            // 恢复真实状态栏：写进 WM 的 pending transaction，硬显示 alpha=1。
            // 复制体在状态栏窗口下面，所以收尾用硬恢复 + 副本渐隐/隐藏配合，不会出现顶部空帧。
            Object wmt = call(dc, "getPendingTransaction");
            if (wmt != null && original != null) {
                call(wmt, "show", new Object[]{original});
                call(wmt, "setAlpha", new Object[]{original, Float.valueOf(1f)});
                call(wmt, "setPosition", new Object[]{original,
                        Integer.valueOf(posX), Integer.valueOf(posY)});
                call(wmt, "setLayer", new Object[]{original, Integer.valueOf(lastLayer)});
                if (sHeadFadeVisible) {
                    // 打开时的外部栏渐隐还没跑完就收尾了：这里一次性清理
                    cancelFade(sHeadFadeCopy);
                    if (sHeadFadeCopy != null) {
                        call(wmt, "hide", new Object[]{sHeadFadeCopy});
                    }
                    sHeadFadeVisible = false;
                }
                diag("RESTORE t1 bar queued alpha=1 pos=" + posX + "," + posY
                        + " layer=" + lastLayer + " fresh=1");
            }
            sOutsideHidden = false;
            Object wm0 = field(dc, "mWmService");
            if (wm0 != null) {
                call(wm0, "scheduleAnimationLocked");
            }
            if (copy != null) {
                // 真栏先恢复可见，再隐藏复制体（隐藏时把真栏可见性写进同一事务）
                hideCopyBounded(dc, copy, original, posX, posY, lastLayer, 0);
            }
            confirmStatusRestore(dc, original, posX, posY, lastLayer);
            for (Integer id : new java.util.ArrayList<>(NAV_BY_DISPLAY.keySet())) {
                restoreNav(id.intValue());
            }
            diag("STATUS BAR COPY released t=" + android.os.SystemClock.uptimeMillis());
        } catch (Throwable t) {
            diag("restore error: " + t);
            if (ATTACHED.isEmpty()) {
                restoreOutsideIfHidden();
                restoreReparentIfNeeded();
            }
        }
    }

    private void startUnderlayLoop(final Object dc, final Object transition,
                                   final Object originalSurface, final Object targetSurface) {
        try {
            final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            final int[] n = {0};
            Runnable r = new Runnable() {
                @Override
                public void run() {
                    try {
                        if (!ATTACHED.containsKey(transition) || n[0]++ > 120) {
                            return;
                        }
                        Object t = call(dc, "getPendingTransaction");
                        if (t != null) {
                            call(t, "setRelativeLayer",
                                    new Object[]{originalSurface, targetSurface, Integer.valueOf(-1)});
                        }
                        Object wm = field(dc, "mWmService");
                        if (wm != null) {
                            call(wm, "scheduleAnimationLocked");
                        }
                    } catch (Throwable ignored) {
                    }
                    h.postDelayed(this, 16);
                }
            };
            h.postDelayed(r, 16);
        } catch (Throwable t) {
            diag("underlay loop error: " + t);
        }
    }

    /** 把真实状态栏压到目标 App 表面之下（App 动画盖住它），不做位移，避免过渡结束时闪烁。 */
    private static void hideOutsideUnderApp(Object t, Object statusSurface, Object targetSurface,
                                            int posX, int posY) {
        try {
            call(t, "setAlpha", new Object[]{statusSurface, Float.valueOf(1f)});
            call(t, "setPosition", new Object[]{statusSurface,
                    Float.valueOf(posX), Float.valueOf(posY)});
            call(t, "setRelativeLayer",
                    new Object[]{statusSurface, targetSurface, Integer.valueOf(-1)});
        } catch (Throwable ignored) {
        }
    }

    /** 导航栏窗口初始化时提前创建 mirror（此时 surface 可能还没创建，失败会自动延迟重试）。 */
    private static void precreateNavCopy(Object dc, Object navWindow) {
        try {
            if (dc == null || navWindow == null) {
                return;
            }
            int displayId = intField(dc, "mDisplayId");
            if (displayId > 0) {
                diag("precreate nav mirror skip: non-main display=" + displayId);
                return;
            }
            sNavDc = dc;
            sNavWindow = navWindow;
            Object mirror = ensureNavMirror(dc, navWindow, "init", false);
            if (mirror != null && sNavMirrorReady) {
                diag("precreate nav mirror ok src="
                        + (sNavSourceKind == NAV_SRC_WINDOW ? "window" : "token")
                        + " w=" + sNavW + " h=" + sNavH);
                return;
            }
            diag("precreate nav mirror pending (mirror=" + (mirror != null)
                    + " ready=" + sNavMirrorReady + ")");
            scheduleNavPrecreateRetry(dc, navWindow, 0);
        } catch (Throwable t) {
            diag("precreateNavCopy error: " + t);
        }
    }

    private static int rectRight(Object rect) {
        Object v = field(rect, "right");
        return v instanceof Integer ? ((Integer) v).intValue() : 0;
    }

    /** 用 alpha=0 隐藏真实状态栏：位置不动，恢复时可以真正 0->1 渐显。 */
    private void markOutsideHidden(Object dc, Object surface, int x, int y, int layer) {
        sOutsideHidden = true;
        sLastStatusDc = dc;
        sLastStatusSurface = surface;
        sOutsideDc = dc;
        sOutsideSurface = surface;
        sOutsideX = x;
        sOutsideY = y;
        sOutsideLayer = layer;
    }

    /** 打断/异常路径下的兜底：把被 alpha=0 隐藏的真实状态栏恢复可见。 */
    private void restoreOutsideIfHidden() {
        if (!sOutsideHidden) {
            return;
        }
        if (sHideForGesture) {
            // v4.7.0：手势/最近任务隐藏中，由隐藏循环维持，不在这里恢复
            return;
        }
        if (!ATTACHED.isEmpty()) {
            diag("outside bar safety skipped (active transition)");
            return;
        }
        Object dc = sOutsideDc;
        Object surface = sOutsideSurface;
        if (dc == null || surface == null) {
            sOutsideHidden = false;
            return;
        }
        cancelFade(surface);
        try {
            Object tx = newTransaction();
            if (tx != null) {
                call(tx, "show", new Object[]{surface});
                call(tx, "setAlpha", new Object[]{surface, Float.valueOf(1f)});
                call(tx, "setPosition", new Object[]{surface,
                        Integer.valueOf(sOutsideX), Integer.valueOf(sOutsideY)});
                call(tx, "setLayer", new Object[]{surface, Integer.valueOf(sOutsideLayer)});
                call(tx, "apply");
            }
            sOutsideHidden = false;
            diag("outside bar safety restored");
        } catch (Throwable t) {
            sOutsideHidden = false;
            diag("outside bar safety restore error: " + t);
        }
    }

    /** 1 秒后如果没有任何活动过渡，但复制条还显示着，就把它隐藏（防止复制条粘在超级岛/桌面上）。 */
    private void scheduleCopyCleanup() {
        try {
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                    new Runnable() {
                        @Override
                        public void run() {
                            try {
                                if (!ATTACHED.isEmpty()) {
                                    return;
                                }
                                for (Object[] rec : ACTIVE_BY_DISPLAY.values()) {
                                    Object dc0 = rec[0];
                                    Object copy0 = rec[1];
                                    if (dc0 == null || copy0 == null) {
                                        continue;
                                    }
                                    Object tx0 = newTransaction();
                                    if (tx0 != null) {
                                        cancelFade(copy0);
                                        call(tx0, "hide", new Object[]{copy0});
                                        call(tx0, "apply");
                                    }
                                }
                                diag("copy cleanup: idle hides copy");
                            } catch (Throwable ignored) {
                            }
                        }
                    }, 1000);
        } catch (Throwable ignored) {
        }
    }

    /** v3.7.6 风格：用 WM pending 事务把真实状态栏移出屏幕（不动 alpha）。 */
    private void hideStatusOwn(Object dc, Object statusSurface) {
        try {
            Object tx = call(dc, "getPendingTransaction");
            if (tx != null) {
                call(tx, "setAlpha", new Object[]{statusSurface, Float.valueOf(1f)});
                call(tx, "setPosition", new Object[]{statusSurface,
                        Float.valueOf(-10000f), Float.valueOf(-10000f)});
            }
        } catch (Throwable ignored) {
        }
    }

    private static final java.util.HashMap<Integer, Object> STATUS_MIRROR2 =
            new java.util.HashMap<Integer, Object>();

    private Object obtainStatusMirror2(Object dc, Object original) {
        int displayId = intField(dc, "mDisplayId");
        Object m2 = STATUS_MIRROR2.get(Integer.valueOf(displayId));
        if (m2 != null) {
            return m2;
        }
        m2 = createMirror(original);
        if (m2 == null) {
            return null;
        }
        try {
            Object tx = newTransaction();
            if (tx != null) {
                Object root = call(dc, "getSurfaceControl");
                if (root != null) {
                    call(tx, "reparent", new Object[]{m2, root});
                }
                call(tx, "setPosition", new Object[]{m2,
                        Float.valueOf(0f), Float.valueOf(0f)});
                call(tx, "setLayer", new Object[]{m2, Integer.valueOf(0x7fffffff)});
                call(tx, "setAlpha", new Object[]{m2, Float.valueOf(0f)});
                call(tx, "hide", new Object[]{m2});
                call(tx, "apply");
            }
        } catch (Throwable ignored) {
        }
        STATUS_MIRROR2.put(Integer.valueOf(displayId), m2);
        diag("status mirror2 created display=" + displayId);
        return m2;
    }

    private static void hideOutsideByAlpha(Object t, Object statusSurface) {
        try {
            call(t, "setAlpha", new Object[]{statusSurface, Float.valueOf(0f)});
        } catch (Throwable ignored) {
        }
    }

    /** 把真实状态栏移出屏幕：写进 WM 的 pending transaction，由 WM 随本帧一起提交。 */
    private static void moveOutsideBar(Object t, Object statusSurface) {
        try {
            if (t == null || statusSurface == null) {
                return;
            }
            call(t, "setAlpha", new Object[]{statusSurface, Float.valueOf(1f)});
            call(t, "setPosition", new Object[]{statusSurface,
                    Float.valueOf(-10000f), Float.valueOf(-10000f)});
        } catch (Throwable ignored) {
        }
    }

    /**
     * v3.7.7 实验：把真实状态栏 token surface reparent 到 App Task 的 StatusBar 容器
     * （Task.getStatusBarParent()，系统在 Task.setSurfaceControl 时无条件创建）。
     * 成功返回 true 并记录恢复所需原始父 Surface 与层级；失败返回 false 由调用方退回镜像方案。
     */
    private boolean attachRealReparent(Object dc, Object target, Object token,
                                       Object statusSurface, Object mirror, int lastLayer,
                                       float startAlpha) {
        try {
            if (dc == null || target == null || token == null || statusSurface == null) {
                diag("reparent skip: null arg dc=" + (dc != null) + " task=" + (target != null)
                        + " token=" + (token != null) + " surface=" + (statusSurface != null));
                return false;
            }
            Object container = call(target, "getStatusBarParent");
            if (container == null) {
                diag("reparent: task StatusBar container null (pkg="
                        + taskPackageName(target) + ")");
                return false;
            }
            Object tokenParent = call(token, "getParent");
            Object birthParent = tokenParent == null ? null : call(tokenParent, "getSurfaceControl");
            if (birthParent == null) {
                diag("reparent: birth parent surface null (tokenParent="
                        + (tokenParent != null) + ")");
                return false;
            }
            if (!surfaceValid(statusSurface) || !surfaceValid(container)
                    || !surfaceValid(birthParent)) {
                diag("reparent: invalid surface status=" + surfaceValid(statusSurface)
                        + " container=" + surfaceValid(container)
                        + " birth=" + surfaceValid(birthParent));
                return false;
            }
            Object tx = newTransaction();
            if (tx == null) {
                diag("reparent: transaction null");
                return false;
            }
            call(tx, "setAlpha", new Object[]{statusSurface, Float.valueOf(startAlpha)});
            call(tx, "setLayer", new Object[]{statusSurface, Integer.valueOf(0x7fffffff)});
            call(tx, "reparent", new Object[]{statusSurface, container});
            call(tx, "show", new Object[]{statusSurface});
            if (mirror != null) {
                call(tx, "hide", new Object[]{mirror});
            }
            call(tx, "apply");
            int birthLayer = lastLayer;
            try {
                Object layerObj = call(statusSurface, "getLayer");
                if (layerObj instanceof Integer) {
                    int v = ((Integer) layerObj).intValue();
                    if (v > 0 && v != 0x7fffffff) {
                        birthLayer = v;
                    }
                }
            } catch (Throwable ignored) {
            }
            sReparented = true;
            sReparentDc = dc;
            sReparentSurface = statusSurface;
            sReparentBirthParent = birthParent;
            sReparentBirthLayer = birthLayer;
            diag("REAL BAR reparented pkg=" + taskPackageName(target) + " layer=" + birthLayer
                    + " container=" + container + " t="
                    + android.os.SystemClock.uptimeMillis());
            return true;
        } catch (Throwable t) {
            diag("reparent error: " + t);
            return false;
        }
    }

    private static boolean surfaceValid(Object surface) {
        if (surface == null) {
            return false;
        }
        try {
            Object v = call(surface, "isValid");
            return !(v instanceof Boolean) || ((Boolean) v).booleanValue();
        } catch (Throwable ignored) {
            return true;
        }
    }

    /** 把真实状态栏 reparent 回原来的父 Surface（过渡结束/兜底）。 */
    private void restoreRealReparent(Object dc, Object surface, Object birthParent,
                                     int posX, int posY, int lastLayer) {
        if (surface == null || birthParent == null) {
            sReparented = false;
            return;
        }
        cancelFade(surface);
        try {
            Object tx = newTransaction();
            if (tx != null) {
                call(tx, "reparent", new Object[]{surface, birthParent});
                call(tx, "setLayer", new Object[]{surface, Integer.valueOf(lastLayer)});
                call(tx, "setPosition", new Object[]{surface,
                        Integer.valueOf(posX), Integer.valueOf(posY)});
                call(tx, "setAlpha", new Object[]{surface, Float.valueOf(1f)});
                call(tx, "show", new Object[]{surface});
                call(tx, "apply");
            }
            if (sReparentSurface == surface) {
                sReparented = false;
            }
            diag("REAL BAR restored t=" + android.os.SystemClock.uptimeMillis());
        } catch (Throwable t) {
            sReparented = false;
            diag("REAL BAR restore error: " + t);
        }
    }

    /** 看门狗兜底：过渡异常中断、真实状态栏还挂在 App Task 上时，恢复回原来的父 Surface。 */
    private void restoreReparentIfNeeded() {
        if (!sReparented) {
            return;
        }
        Object dc = sReparentDc;
        Object surface = sReparentSurface;
        Object parent = sReparentBirthParent;
        if (dc == null || surface == null || parent == null) {
            sReparented = false;
            return;
        }
        cancelFade(surface);
        try {
            Object tx = newTransaction();
            if (tx != null) {
                call(tx, "reparent", new Object[]{surface, parent});
                call(tx, "setLayer", new Object[]{surface,
                        Integer.valueOf(sReparentBirthLayer)});
                call(tx, "setAlpha", new Object[]{surface, Float.valueOf(1f)});
                call(tx, "show", new Object[]{surface});
                call(tx, "apply");
            }
            Object wm = field(dc, "mWmService");
            if (wm != null) {
                call(wm, "scheduleAnimationLocked");
            }
            sReparented = false;
            diag("REAL BAR safety restored");
        } catch (Throwable t) {
            sReparented = false;
            diag("REAL BAR safety restore error: " + t);
        }
    }

    /** 隐藏真实状态栏期间每 16ms 把“移出屏幕 + alpha=1”写回 WM 事务，防止被 WM 写回露出真栏。 */
    private void startHiddenLayerLoop(final Object dc, final Object transition,
                                      final Object statusSurface, final int posX,
                                      final int posY, final int lastLayer) {
        try {
            final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            final int[] n = {0};
            Runnable r = new Runnable() {
                @Override
                public void run() {
                    try {
                        if (!ATTACHED.containsKey(transition) || n[0]++ > 120) {
                            return;
                        }
                        Object t = call(dc, "getPendingTransaction");
                        if (t != null) {
                            call(t, "setAlpha", new Object[]{statusSurface, Float.valueOf(1f)});
                            call(t, "setPosition", new Object[]{statusSurface,
                                    Float.valueOf(-10000f), Float.valueOf(-10000f)});
                        }
                        Object wm = field(dc, "mWmService");
                        if (wm != null) {
                            call(wm, "scheduleAnimationLocked");
                        }
                    } catch (Throwable ignored) {
                    }
                    h.postDelayed(this, 16);
                }
            };
            h.postDelayed(r, 16);
            diag("hidden layer loop started");
        } catch (Throwable t) {
            diag("hidden layer loop error: " + t);
        }
    }

    /** 恢复后隐藏复制体：最多重试 10 次×100ms，隐藏时与真栏可见性写入同一事务，避免露出空白。 */
    private void hideCopyBounded(final Object dc, final Object copy, final Object original,
                                 final int posX, final int posY, final int lastLayer,
                                 final int attempt) {
        if (copy == null || dc == null) {
            return;
        }
        cancelFade(copy);
        try {
            final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            Runnable r = new Runnable() {
                @Override
                public void run() {
                    try {
                        boolean busy = !ATTACHED.isEmpty();
                        if (busy && attempt < 10) {
                            h.postDelayed(this, 100);
                            return;
                        }
                        Object wmt = call(dc, "getPendingTransaction");
                        if (wmt != null) {
                            if (original != null) {
                                call(wmt, "show", new Object[]{original});
                                call(wmt, "setAlpha", new Object[]{original, Float.valueOf(1f)});
                                call(wmt, "setPosition", new Object[]{original,
                                        Integer.valueOf(posX), Integer.valueOf(posY)});
                                call(wmt, "setLayer", new Object[]{original,
                                        Integer.valueOf(lastLayer)});
                            }
                            call(wmt, "hide", new Object[]{copy});
                        }
                        sCopyVisible = false;
                        Object wm = field(dc, "mWmService");
                        if (wm != null) {
                            call(wm, "scheduleAnimationLocked");
                        }
                        diag("copy hidden retry=" + attempt + " busy=" + busy
                                + " t=" + android.os.SystemClock.uptimeMillis());
                    } catch (Throwable t) {
                        diag("copy hide error: " + t);
                    }
                }
            };
            h.postDelayed(r, 100);
        } catch (Throwable t) {
            diag("hideCopyBounded error: " + t);
        }
    }

    /** 过渡结束后 300ms 复核真实状态栏位置/层级（不强制 alpha，避免打扰沉浸式全屏）。 */
    private void confirmStatusRestore(final Object dc, final Object original,
                                      final int posX, final int posY, final int lastLayer) {
        if (original == null || dc == null) {
            return;
        }
        try {
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                    new Runnable() {
                        @Override
                        public void run() {
                            try {
                                if (!ATTACHED.isEmpty()) {
                                    return;
                                }
                                Object wmt = call(dc, "getPendingTransaction");
                                if (wmt != null) {
                                    call(wmt, "show", new Object[]{original});
                                    call(wmt, "setPosition", new Object[]{original,
                                            Integer.valueOf(posX), Integer.valueOf(posY)});
                                    call(wmt, "setLayer", new Object[]{original,
                                            Integer.valueOf(lastLayer)});
                                }
                                Object wm = field(dc, "mWmService");
                                if (wm != null) {
                                    call(wm, "scheduleAnimationLocked");
                                }
                                diag("RESTORE confirm300 reassert pos=" + posX + "," + posY
                                        + " layer=" + lastLayer);
                            } catch (Throwable ignored) {
                            }
                        }
                    }, 300);
        } catch (Throwable ignored) {
        }
    }

    /** 空闲时隐藏残留的镜像（复制体只应该在过渡期间可见）。 */
    private void hideStaleCopiesNow() {
        try {
            java.util.ArrayList<Object[]> list =
                    new java.util.ArrayList<>(ACTIVE_BY_DISPLAY.values());
            for (Object[] rec : list) {
                if (rec == null || rec[1] == null) {
                    continue;
                }
                Object dc = rec[0];
                Object copy = rec[1];
                cancelFade(copy);
                Object wmt = call(dc, "getPendingTransaction");
                if (wmt != null) {
                    call(wmt, "hide", new Object[]{copy});
                }
                Object wm = field(dc, "mWmService");
                if (wm != null) {
                    call(wm, "scheduleAnimationLocked");
                }
            }
            sCopyVisible = false;
        } catch (Throwable t) {
            diag("hideStaleCopies error: " + t);
        }
    }

    private static int rectLeft(Object rect) {
        Object v = field(rect, "left");
        return v instanceof Integer ? ((Integer) v).intValue() : 0;
    }

    private static int rectTop(Object rect) {
        Object v = field(rect, "top");
        return v instanceof Integer ? ((Integer) v).intValue() : -1;
    }

    private static int rectBottom(Object rect) {
        Object v = field(rect, "bottom");
        return v instanceof Integer ? ((Integer) v).intValue() : -1;
    }

    /** 按被打开 App 主窗口请求的 appearance，强制刷新状态栏图标明暗（浅色页面用深色图标）。 */
    private void forceStatusBarAppearance(Object dc, Object target, int displayId) {
        try {
            Object task = call(target, "asTask");
            if (task == null) {
                task = target;
            }
            Object ar = call(task, "getTopVisibleActivity");
            if (ar == null) {
                ar = call(task, "topRunningActivity");
            }
            Object win = null;
            if (ar != null) {
                win = call(ar, "getMainWindow");
                if (win == null) {
                    win = call(ar, "findMainWindow", new Object[]{Boolean.FALSE});
                }
            }
            int appearance = 0;
            if (win != null) {
                Object attrs = field(win, "mAttrs");
                Object flags = field(attrs, "insetsFlags");
                appearance = intField(flags, "appearance");
            }
            Object policy = call(dc, "getDisplayPolicy");
            Object sbmi = policy == null ? null : call(policy, "getStatusBarManagerInternal");
            if (sbmi != null) {
                call(sbmi, "onSystemBarAttributesChanged", new Object[]{Integer.valueOf(displayId),
                        Integer.valueOf(appearance), null, Boolean.FALSE, Integer.valueOf(0),
                        Integer.valueOf(0), null, null});
                diag("statusBar appearance forced=" + appearance);
            } else {
                diag("statusBar appearance: sbmi null");
            }
        } catch (Throwable t) {
            diag("appearance force error: " + t);
        }
    }

    /** 取得该显示的常驻复制体；不存在则创建。 */
    private Object obtainCopy(Object dc, Object token, Object statusSurface, Object targetSurface) {
        int displayId = intField(dc, "mDisplayId");
        Object[] rec = ACTIVE_BY_DISPLAY.get(Integer.valueOf(displayId));
        if (rec != null && rec[1] != null) {
            boolean sameSurface = rec.length > 2 && rec[2] == statusSurface;
            if (sameSurface) {
                return rec[1];
            }
            // StatusUI 重启后状态栏 Surface 会重建，旧复制体随之失效：释放后重新创建
            diag("status surface changed (SystemUI restart?) -> recreate copy");
            try {
                Object t = call(dc, "getPendingTransaction");
                if (t != null) {
                    call(t, "remove", new Object[]{rec[1]});
                }
                call(rec[1], "release");
            } catch (Throwable ignored) {
            }
            ACTIVE_BY_DISPLAY.remove(Integer.valueOf(displayId));
        }
        Object mirror = createMirror(statusSurface);
        if (mirror == null) {
            return null;
        }
        rec = new Object[]{dc, mirror, statusSurface, Integer.valueOf(0), targetSurface, null,
                Integer.valueOf(displayId), Integer.valueOf(displayId),
                Integer.valueOf(0), Integer.valueOf(0), Integer.valueOf(-1),
                Boolean.FALSE, Boolean.FALSE};
        ACTIVE_BY_DISPLAY.put(Integer.valueOf(displayId), rec);
        diag("copy created for display " + displayId);
        return mirror;
    }

    /** 松手后把外部状态栏恢复显示（不销毁复制条，动画继续跟随）。 */
    private void showOutsideBar() {
        try {
            Object[] rec = ACTIVE_BY_DISPLAY.get(Integer.valueOf(0));
            if (rec == null || rec.length < 4) {
                return;
            }
            Object dc = rec[0];
            Object original = rec[2];
            int lastLayer = rec[3] instanceof Integer ? ((Integer) rec[3]).intValue() : 0;
            if (original == null) {
                return;
            }
            Object tx = newTransaction();
            if (tx != null) {
                call(tx, "setAlpha", new Object[]{original, Float.valueOf(1f)});
                call(tx, "setPosition", new Object[]{original,
                        Integer.valueOf(rec.length > 8 && rec[8] instanceof Integer
                                ? ((Integer) rec[8]).intValue() : 0),
                        Integer.valueOf(rec.length > 9 && rec[9] instanceof Integer
                                ? ((Integer) rec[9]).intValue() : 0)});
                call(tx, "setLayer", new Object[]{original, Integer.valueOf(lastLayer)});
                call(tx, "apply");
            }
            Object wm = field(dc, "mWmService");
            if (wm != null) {
                call(wm, "scheduleAnimationLocked");
            }
            diag("outside bar shown after release");
        } catch (Throwable t) {
            diag("showOutsideBar error: " + t);
        }
    }

    private static void cleanupCopy(Object[] rec) {
        try {
            Object dc = rec[0];
            Object copy = rec[2];
            Object original = rec[3];
            int lastLayer = ((Integer) rec[4]).intValue();
            Object t = call(dc, "getPendingTransaction");
            if (t != null && copy != null) {
                call(t, "remove", new Object[]{copy});
                if (original != null) {
                    call(t, "setLayer", new Object[]{original, Integer.valueOf(lastLayer)});
                }
            }
            Object wm = field(dc, "mWmService");
            if (wm != null) {
                call(wm, "scheduleAnimationLocked");
            }
            diag("cleanupCopy done");
        } catch (Throwable t) {
            diag("cleanupCopy error: " + t);
        }
    }

    private static Object createMirror(Object src) {
        try {
            Class<?> sc = Class.forName("android.view.SurfaceControl", false, SERVICES_CL);
            Method m = sc.getDeclaredMethod("mirrorSurface", sc);
            m.setAccessible(true);
            return m.invoke(null, src);
        } catch (Throwable t) {
            diag("mirrorSurface error: " + t);
            return null;
        }
    }

    private static void scheduleLayerRestore(final Object dc, final Object statusSurface, final int lastLayer) {
        try {
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        Object t = call(dc, "getPendingTransaction");
                        if (t != null) {
                            call(t, "setLayer", new Object[]{statusSurface, Integer.valueOf(lastLayer)});
                        }
                        Object wm = field(dc, "mWmService");
                        if (wm != null) {
                            call(wm, "scheduleAnimationLocked");
                        }
                        diag("delayed layer restore -> " + lastLayer);
                    } catch (Throwable t) {
                        diag("delayed restore error: " + t);
                    }
                }
            }, 1200);
        } catch (Throwable t) {
            diag("scheduleLayerRestore error: " + t);
        }
    }

    // ------------------------------------------------------------------
    // 诊断
    // ------------------------------------------------------------------

    /**
     * 诊断日志：主线程只做 Log.i 和入队，文件 / Settings.Global 写入交给后台线程。
     * （原来每条日志都在 system_server 主线程做两次文件写 + 一次 Settings DB 写，
     *  160 个调用点堆在“隐藏真栏→显示复制体”的窗口里，本身就会造成掉帧/闪烁。）
     */
    // ==================================================================
    // v4.7.0：手势按住 / 最近任务期间隐藏状态栏（解决「应用内上滑再下滑闪一下」）
    //
    // 用户方案：小白条上滑超过一定时间仍按住（准备进最近任务）→ 隐藏状态栏；
    // 最近任务（后台管理）页面里也保持隐藏；回应用/开应用时再恢复。
    // 用到的手势状态常量来自 services.jar BarFollowAnimationImpl.STATE_*：
    //   6=TASK_SNAPSHOT 12=TOUCH_TRIGGER_GESTURE 14=WALLPAPER_BLUR_READY 3=CROSS_SAFE_AREA
    //   0/15=TO_RECENTS(_STACKED) 9=TO_CURRENT_APP(下滑取消) 13=RECENTS_CARD_TO_APP
    //   1=EXECUTE_TO_ELEMENT(松手执行) 16=OS4.0.3 新增的取消态
    // ==================================================================

    private void onGestureState(int state) {
        long now = System.currentTimeMillis();
        try {
            boolean startState = (state == 6 || state == 12 || state == 14 || state == 3);
            boolean stale = now - sLastGestureEvtMs > 800L;
            sLastGestureEvtMs = now;
            if (startState && (!sGestureDown || stale)) {
                sGestureDown = true;
                sGestureBeganMs = now;
                sGestureReturning = false;
                final int gen = ++sGestureGen;
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                        new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    if (gen != sGestureGen || !sGestureDown) return;
                                    if (sHideForGesture) return;
                                    if (ATTACHED.isEmpty() && !sRecentsMode) {
                                        sGestureDown = false;
                                        return;
                                    }
                                    triggerGestureHide("hold " + HOLD_HIDE_MS + "ms");
                                } catch (Throwable ignored) {
                                }
                            }
                        }, HOLD_HIDE_MS);
            }
            if (state == 15) {
                sGestureReturning = false;
                sRecentsMode = true;
                if (!sHideForGesture) triggerGestureHide("recents");
            } else if (state == 13 || state == 9 || state == 1 || state == 16) {
                sGestureDown = false;
                if (sHideForGesture) {
                    sGestureReturning = true;
                    scheduleGestureRestore(state == 1 ? 800L : 550L, "state" + state);
                }
            }
        } catch (Throwable t) {
            diag("hide: onGestureState error " + t);
        }
    }

    /** 开始隐藏：真栏移出屏幕 + 复制体隐藏，屏幕上不显示任何状态栏。 */
    private void triggerGestureHide(String why) {
        try {
            if (!featureEnabled("hbf_enabled", "/data/adb/barfollow/hook.disabled")) {
                return;
            }
            if (sHideForGesture) {
                ensureGestureHideLoop();
                return;
            }
            if (nativeFollowEnabled() && sAppBarWin != null) {
                sRecentsMode = false;
                sGestureReturning = false;
                diag("hide: skipped (native follow active)");
                return;
            }
            // 正在渐显时又要隐藏：先把渐显收尾（真栏回位），再走隐藏逻辑
            if (sExternalFadingIn) {
                abortExternalFadeIn("gesture hide");
            }
            Object dc = sOutsideDc != null ? sOutsideDc : sLastStatusDc;
            Object surface = sOutsideSurface != null ? sOutsideSurface : sLastStatusSurface;
            Object[] rec = ACTIVE_BY_DISPLAY.get(Integer.valueOf(0));
            if (dc == null && rec != null) {
                dc = rec[0];
            }
            if (surface == null && rec != null && rec.length > 2) {
                surface = rec[2];
            }
            if (dc == null || surface == null) {
                diag("hide: no target dc/surface (" + why + ")");
                return;
            }
            // 没有任何跟随过渡在跑 → 本次隐藏发生在桌面/最近任务里（新桌面自带最近任务）：
            // 真栏交给系统（新桌面自己会隐藏/恢复），我们只负责别让复制体露出来。
            boolean copiesOnly = ATTACHED.isEmpty() && !sOutsideHidden;
            sHideForGesture = true;
            sHideOnlyCopies = copiesOnly;
            sHideDc = dc;
            sHideSurface = surface;
            if (sOutsideHidden) {
                sHideX = sOutsideX;
                sHideY = sOutsideY;
                sHideLayer = sOutsideLayer;
            } else {
                Object f = sStatusWindow == null ? null : call(sStatusWindow, "getFrame");
                if (f != null) {
                    sHideX = rectLeft(f);
                    sHideY = rectTop(f);
                }
                Object tok = sStatusWindow == null ? null : field(sStatusWindow, "mToken");
                Object lyr = tok == null ? null : call(tok, "getLastLayer");
                if (lyr instanceof Integer) {
                    sHideLayer = ((Integer) lyr).intValue();
                }
            }
            sHideSinceMs = System.currentTimeMillis();
            hideCopiesForGesture();
            if (!copiesOnly) {
                hideRealBarForGesture();
            }
            ensureGestureHideLoop();
            diag("hide: status bar hidden for " + why + " recents=" + sRecentsMode
                    + " copiesOnly=" + copiesOnly + " pos=" + sHideX + "," + sHideY);
        } catch (Throwable t) {
            diag("hide: trigger error " + t);
        }
    }

    /** 隐藏跟随复制体（状态栏镜像）与外部渐隐副本。 */
    private void hideCopiesForGesture() {
        try {
            for (Object[] rec : new java.util.ArrayList<>(ACTIVE_BY_DISPLAY.values())) {
                if (rec == null || rec[1] == null) {
                    continue;
                }
                Object dc = rec[0];
                Object copy = rec[1];
                cancelFade(copy);
                Object t = dc == null ? null : call(dc, "getPendingTransaction");
                if (t != null) {
                    call(t, "hide", new Object[]{copy});
                }
                Object wm = dc == null ? null : field(dc, "mWmService");
                if (wm != null) {
                    call(wm, "scheduleAnimationLocked");
                }
            }
            if (sHeadFadeCopy != null) {
                cancelFade(sHeadFadeCopy);
                Object tx = newTransaction();
                if (tx != null) {
                    call(tx, "hide", new Object[]{sHeadFadeCopy});
                    call(tx, "apply");
                }
                sHeadFadeVisible = false;
            }
            sCopyVisible = false;
        } catch (Throwable ignored) {
        }
    }

    /** 把真实状态栏移出屏幕（与现有「真栏只挪位置」的做法一致）。 */
    private void hideRealBarForGesture() {
        try {
            Object dc = sHideDc;
            Object surface = sHideSurface;
            if (dc == null || surface == null) {
                return;
            }
            Object t = call(dc, "getPendingTransaction");
            if (t != null) {
                call(t, "setAlpha", new Object[]{surface, Float.valueOf(1f)});
                call(t, "setPosition", new Object[]{surface,
                        Float.valueOf(-10000f), Float.valueOf(-10000f)});
            } else {
                Object tx = newTransaction();
                if (tx != null) {
                    call(tx, "setAlpha", new Object[]{surface, Float.valueOf(1f)});
                    call(tx, "setPosition", new Object[]{surface,
                            Float.valueOf(-10000f), Float.valueOf(-10000f)});
                    call(tx, "apply");
                }
            }
            sOutsideHidden = true;
            sOutsideDc = dc;
            sOutsideSurface = surface;
            sOutsideX = sHideX;
            sOutsideY = sHideY;
            sOutsideLayer = sHideLayer;
            Object wm = field(dc, "mWmService");
            if (wm != null) {
                call(wm, "scheduleAnimationLocked");
            }
        } catch (Throwable ignored) {
        }
    }

    /** 隐藏期间持续把真栏按住（16ms 一次，2 秒后降到 100ms），直到恢复。 */
    private void ensureGestureHideLoop() {
        final int gen = ++sHideLoopGen;
        try {
            final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            h.postDelayed(new Runnable() {
                int n = 0;

                @Override
                public void run() {
                    try {
                        if (!sHideForGesture || gen != sHideLoopGen) {
                            return;
                        }
                        Object dc = sHideDc;
                        Object surface = sHideSurface;
                        if (!sHideOnlyCopies && dc != null && surface != null) {
                            Object t = call(dc, "getPendingTransaction");
                            if (t != null) {
                                call(t, "setAlpha", new Object[]{surface, Float.valueOf(1f)});
                                call(t, "setPosition", new Object[]{surface,
                                        Float.valueOf(-10000f), Float.valueOf(-10000f)});
                            }
                            Object wm = field(dc, "mWmService");
                            if (wm != null) {
                                call(wm, "scheduleAnimationLocked");
                            }
                        }
                        if ((n % 8) == 0) {
                            hideCopiesForGesture();
                        }
                        n++;
                        if (System.currentTimeMillis() - sHideSinceMs > 20000L
                                && !sRecentsMode && !sGestureReturning) {
                            diag("hide: timeout -> restore");
                            restoreAfterGestureHide("timeout", true);
                            return;
                        }
                        h.postDelayed(this, n < 120 ? 16L : 100L);
                    } catch (Throwable ignored) {
                    }
                }
            }, 16L);
        } catch (Throwable ignored) {
        }
    }

    /** 收尾状态后延迟兜底恢复（onRestore 一般会先到）。 */
    private void scheduleGestureRestore(final long delay, final String why) {
        final int gen = sGestureGen;
        try {
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                    new Runnable() {
                        @Override
                        public void run() {
                            try {
                                if (!sHideForGesture || gen != sGestureGen) return;
                                if (sRecentsMode) return;
                                if (!ATTACHED.isEmpty() && delay < 2000L) {
                                    // 还有过渡在跑：交给它的 onRestore 收尾，2s 后再兜底
                                    scheduleGestureRestore(2000L, why + "-retry");
                                    return;
                                }
                                restoreAfterGestureHide("timer:" + why, true);
                            } catch (Throwable ignored) {
                            }
                        }
                    }, delay);
        } catch (Throwable ignored) {
        }
    }

    /** 恢复状态栏：fade=true 走现有「外部状态栏 0→1 渐显」；false 直接硬恢复。 */
    private void restoreAfterGestureHide(String why, boolean fade) {
        try {
            if (!sHideForGesture) {
                return;
            }
            sHideForGesture = false;
            sRecentsMode = false;
            sGestureReturning = false;
            sHideLoopGen++;
            boolean onlyCopies = sHideOnlyCopies;
            sHideOnlyCopies = false;
            if (onlyCopies) {
                // 从桌面进的最近任务：真栏一直没被我们动过（由系统隐藏/恢复），无需写回
                diag("hide: restored (" + why + ", copies-only)");
                return;
            }
            Object dc = sHideDc;
            Object surface = sHideSurface;
            int x = sHideX;
            int y = sHideY;
            int layer = sHideLayer;
            Object sw = sStatusWindow;
            if (sw != null) {
                Object f = call(sw, "getFrame");
                if (f != null) {
                    x = rectLeft(f);
                    y = rectTop(f);
                }
                Object tok = field(sw, "mToken");
                Object lyr = tok == null ? null : call(tok, "getLastLayer");
                if (lyr instanceof Integer) {
                    layer = ((Integer) lyr).intValue();
                }
            }
            if (dc == null || surface == null) {
                diag("hide: restore (" + why + ") no target");
                return;
            }
            if (fade) {
                restoreWithExternalFadeIn(dc, surface, null, x, y, layer);
            } else {
                showBarHard(dc, surface, x, y, layer);
                sOutsideHidden = false;
            }
            diag("hide: restored (" + why + ", fade=" + fade + ")");
        } catch (Throwable t) {
            sHideForGesture = false;
            diag("hide: restore error " + t);
        }
    }

    /** 隐藏期间过渡收尾：保持隐藏（最近任务）或按手势收尾恢复。 */
    private void handleHiddenRestore(Object transition) {
        try {
            Object[] rec = ATTACHED.remove(transition);
            hideCopiesForGesture();
            restoreAllNavOriginalsOnly();
            if (rec != null && (sHideDc == null || sHideSurface == null)) {
                Object dc = rec[0];
                Object original = rec.length > 2 ? rec[2] : null;
                if (dc != null && original != null) {
                    sHideDc = dc;
                    sHideSurface = original;
                }
            }
            boolean returning = sGestureReturning || !sRecentsMode;
            if (returning) {
                diag("hide: transition end -> restore (returning=" + sGestureReturning
                        + " recents=" + sRecentsMode + ")");
                restoreAfterGestureHide("onRestore", true);
            } else {
                diag("hide: transition end -> keep hidden (recents)");
                ensureGestureHideLoop();
            }
        } catch (Throwable t) {
            diag("hide: hiddenRestore error " + t);
        }
    }

    // ==================================================================
    // v4.7.0：原生澎湃 3 双状态栏跟随（开关 hbf_native_follow，默认关）
    //
    // 方法借鉴自 HyperStatus 项目（不复制其源码）：
    //   OS4 的 SystemUI 只创建一块状态栏窗口（"StatusBar"，mStatusBar[0]），
    //   原厂 MiuiStatusBarController / BarFollowAnimationImpl 因为 mStatusBar[1] 恒为 null
    //   而整段 return。开关打开后：
    //     1) SystemUI 侧照 Home 栏的成品 LayoutParams 复制一份，改 type=2041 / title="StatusBar1"
    //        挂进 2041 的 WindowContext（wm.mStatusBar[1] 占位）；
    //     2) system_server 侧放开 BarFollowAnimationUtils.MULTIS_STATUSBAR_ENABLED()，
    //        并补 updateStatusBar / enableStatusBarVisibility(1) / show / 属性刷新；
    //     3) 第二块栏的像素由 Home 栏表面 mirror 后挂进它的窗口表面；
    //     4) 路由纠偏 getDisplayIdWithStatusIdBit → 0。
    //   本 hook 的镜像复制跟随在该模式下让位；任一环不就绪自动回退镜像方案。
    //   开关切换后需重启 SystemUI / 手机才生效（第二块窗口在 SystemUI 启动时创建）。
    // ==================================================================

    private static boolean nativeFollowEnabled() {
        try {
            Object ctx = systemContext();
            if (ctx == null) {
                ctx = sSysUiApp;
            }
            if (ctx != null) {
                Class<?> global = Class.forName("android.provider.Settings$Global");
                Class<?> crCls = Class.forName("android.content.ContentResolver");
                Method get = global.getMethod("getString", crCls, String.class);
                Object cr = ctx.getClass().getMethod("getContentResolver").invoke(ctx);
                Object v = get.invoke(null, cr, "hbf_native_follow");
                if (v instanceof String) {
                    String s = (String) v;
                    if ("1".equals(s) || "true".equalsIgnoreCase(s) || "on".equalsIgnoreCase(s)) {
                        return true;
                    }
                    if ("0".equals(s) || "false".equalsIgnoreCase(s) || "off".equalsIgnoreCase(s)) {
                        return false;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return new File("/data/adb/barfollow/native_follow").exists();
    }

    /** system_server 侧：每次过渡调用；成功返回 "ok"（交给原厂跟随），否则回退镜像。 */
    private String nativeFollowTransition(Object transition, Object dc, Object info) {
        try {
            Object controller = statusBarController();
            if (controller == null) {
                return "no-controller";
            }
            Object appBar = call(controller, "getAppTaskBar");
            if (appBar == null) {
                appBar = sAppBarWin;
            }
            if (appBar == null) {
                return "no-app-bar";
            }
            sAppBarWin = appBar;
            sNativeDc = dc;
            Object homeBar = call(controller, "getHomeTaskBar");
            if (homeBar != null) {
                sHomeBarWin = homeBar;
            }
            if (!sNativePrepared || sNativePreparedWin != appBar) {
                Object upd = call(controller, "updateStatusBar");
                call(controller, "enableStatusBarVisibility", Integer.valueOf(1));
                call(appBar, "show", Boolean.FALSE, Boolean.TRUE);
                Object policy = call(dc, "getDisplayPolicy");
                if (policy != null) {
                    call(policy, "updateSystemBarAttributes");
                }
                sNativePrepared = true;
                sNativePreparedWin = appBar;
                diag("native: app bar prepared upd=" + (upd != null)
                        + " home=" + (sHomeBarWin != null));
            }
            boolean content = attachNativeContent();
            sNativeLast = "ok content=" + content;
            return "ok";
        } catch (Throwable t) {
            sNativeLast = "err:" + t;
            return "err:" + t;
        }
    }

    /** 把 Home 状态栏表面的镜像挂进第二块状态栏窗口的表面，作为它的像素内容。 */
    private boolean attachNativeContent() {
        try {
            Object appBar = sAppBarWin;
            Object homeBar = sHomeBarWin;
            if (appBar == null || homeBar == null) {
                return false;
            }
            Object appSurface = call(appBar, "getSurfaceControl");
            Object homeSurface = call(homeBar, "getSurfaceControl");
            if (appSurface == null || homeSurface == null) {
                return false;
            }
            if (sNativeContentParent == appSurface && sNativeContent != null
                    && sNativeContentSrc == homeSurface) {
                return true;
            }
            Object mirror = sNativeContent;
            if (mirror == null || sNativeContentSrc != homeSurface) {
                if (mirror != null) {
                    try {
                        call(mirror, "release");
                    } catch (Throwable ignored) {
                    }
                }
                mirror = createMirror(homeSurface);
                if (mirror == null) {
                    return false;
                }
                sNativeContent = mirror;
                sNativeContentSrc = homeSurface;
            }
            Object tx = newTransaction();
            if (tx == null) {
                return false;
            }
            call(tx, "reparent", new Object[]{mirror, appSurface});
            call(tx, "show", new Object[]{mirror});
            call(tx, "setAlpha", new Object[]{mirror, Float.valueOf(1f)});
            call(tx, "setLayer", new Object[]{mirror, Integer.valueOf(0x7fffffff)});
            call(tx, "setPosition", new Object[]{mirror, Float.valueOf(0f), Float.valueOf(0f)});
            call(tx, "apply");
            sNativeContentParent = appSurface;
            diag("native: content attached");
            return true;
        } catch (Throwable t) {
            diag("native: content error " + t);
            return false;
        }
    }

    private static Object statusBarController() {
        try {
            ClassLoader cl = SERVICES_CL != null ? SERVICES_CL
                    : Thread.currentThread().getContextClassLoader();
            Class<?> stub = Class.forName("com.android.server.wm.BarFollowAnimationStub", false, cl);
            Object impl = staticCall(stub, "getInstance");
            Object ctl = field(impl, "mStatusBarController");
            if (ctl != null) {
                return ctl;
            }
            Class<?> ctlCls = Class.forName("com.android.server.wm.MiuiStatusBarController", false, cl);
            return staticField(ctlCls, "sInstance");
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object staticCall(Class<?> c, String name, Object... args) {
        if (c == null) {
            return null;
        }
        try {
            for (Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals(name) || m.getParameterTypes().length != args.length) {
                    continue;
                }
                m.setAccessible(true);
                return m.invoke(null, args);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Object currentApplication() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object thread = at.getMethod("currentActivityThread").invoke(null);
            if (thread == null) {
                return null;
            }
            return at.getMethod("getApplication").invoke(thread);
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------------- SystemUI 侧：创建第二块状态栏窗口 StatusBar1 ----------------

    private void installSystemUiHooks(final ClassLoader cl) {
        try {
            if (sUiHooked) {
                return;
            }
            sUiHooked = true;
            final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            h.postDelayed(new Runnable() {
                int attempt = 0;

                @Override
                public void run() {
                    try {
                        Object app = currentApplication();
                        if (app == null) {
                            if (attempt++ < 30) {
                                h.postDelayed(this, 500L);
                            } else {
                                diag("native ui: application unavailable");
                            }
                            return;
                        }
                        sSysUiApp = app;
                        diag("native ui: start native=" + nativeFollowEnabled());
                        hookUiController(cl);
                    } catch (Throwable t) {
                        diag("native ui: error " + t);
                    }
                }
            }, 600L);
        } catch (Throwable t) {
            diag("native ui: install error " + t);
        }
    }

    private void hookUiController(final ClassLoader cl) {
        try {
            final Class<?> impl = Class.forName(
                    "com.android.systemui.statusbar.window.StatusBarWindowControllerImpl", false, cl);
            for (final java.lang.reflect.Constructor<?> ctor : impl.getDeclaredConstructors()) {
                try {
                    ctor.setAccessible(true);
                    hook(ctor).intercept(chain -> {
                        Object r = chain.proceed();
                        onUiController(chain.getThisObject(), "ctor");
                        return r;
                    });
                } catch (Throwable ignored) {
                }
            }
            for (final String mn : new String[]{"attach", "apply", "refreshStatusBarHeight",
                    "calculateStatusBarLocationsForAllRotations", "updateStatusBarHeight"}) {
                try {
                    for (Method m : impl.getDeclaredMethods()) {
                        if (!m.getName().equals(mn)) {
                            continue;
                        }
                        m.setAccessible(true);
                        hook(m).intercept(chain -> {
                            Object r = chain.proceed();
                            onUiController(chain.getThisObject(), mn);
                            return r;
                        });
                        break;
                    }
                } catch (Throwable ignored) {
                }
            }
            diag("native ui: controller hooks installed");
        } catch (Throwable t) {
            diag("native ui: controller hook failed " + t);
        }
    }

    private void onUiController(Object controller, String from) {
        try {
            if (controller == null) {
                return;
            }
            sUiController = controller;
            if (sUiBarCreated) {
                return;
            }
            if (!nativeFollowEnabled()) {
                if (!"off-logged".equals(sNativeLast)) {
                    sNativeLast = "off-logged";
                    diag("native ui: controller seen (" + from + "), feature off");
                }
                return;
            }
            final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            h.postDelayed(new Runnable() {
                int attempt = 0;

                @Override
                public void run() {
                    if (sUiBarCreated) {
                        return;
                    }
                    attempt++;
                    try {
                        createUiAppBar();
                    } catch (Throwable t) {
                        diag("native ui: create error " + t);
                    }
                    if (!sUiBarCreated && attempt < 10) {
                        h.postDelayed(this, 1500L);
                    }
                }
            }, 1200L);
        } catch (Throwable t) {
            diag("native ui: onController error " + t);
        }
    }

    private void createUiAppBar() {
        try {
            Object controller = sUiController;
            Object app = sSysUiApp;
            if (controller == null || app == null || sUiBarCreated) {
                return;
            }
            if (!nativeFollowEnabled()) {
                diag("native ui: feature off, skip create");
                return;
            }
            android.content.Context base = (android.content.Context) app;
            android.view.Display display = base.getDisplay();
            android.content.Context winCtx = createWindowContext(base, display, 2041);
            if (winCtx == null) {
                diag("native ui: no window context");
                return;
            }
            int theme = winCtx.getResources().getIdentifier(
                    "Theme.SystemUI", "style", "com.android.systemui");
            if (theme != 0) {
                try {
                    winCtx.setTheme(theme);
                } catch (Throwable ignored) {
                }
            }
            android.view.WindowManager wm = (android.view.WindowManager)
                    winCtx.getSystemService(android.content.Context.WINDOW_SERVICE);
            if (wm == null) {
                diag("native ui: no window manager");
                return;
            }
            android.view.WindowManager.LayoutParams[] rotations =
                    new android.view.WindowManager.LayoutParams[4];
            boolean nativeLp = true;
            for (int i = 0; i < 4; i++) {
                android.view.WindowManager.LayoutParams src = uiBarParams(controller, i);
                if (src == null) {
                    nativeLp = false;
                    break;
                }
                rotations[i] = src;
            }
            if (!nativeLp) {
                int hgt = uiStatusBarHeight(winCtx);
                for (int i = 0; i < 4; i++) {
                    rotations[i] = uiHandLp(winCtx, hgt);
                }
                diag("native ui: hand lp h=" + hgt);
            }
            int rot = display.getRotation();
            android.view.WindowManager.LayoutParams main =
                    uiDetachLp(rotations[rot >= 0 && rot < 4 ? rot : 0]);
            try {
                java.lang.reflect.Field pf = android.view.WindowManager.LayoutParams.class
                        .getField("paramsForRotation");
                pf.set(main, rotations);
            } catch (Throwable t) {
                diag("native ui: paramsForRotation " + t);
            }
            android.view.View root = new android.view.View(winCtx);
            root.setBackgroundColor(android.graphics.Color.TRANSPARENT);
            sUiBarRoot = root;
            sUiBarLp = main;
            sUiBarWm = wm;
            wm.addView(root, main);
            sUiBarCreated = true;
            sNativeLast = "ui-bar-added";
            diag("native ui: StatusBar1 added type=2041 title=StatusBar1 alpha=" + main.alpha);
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                    new Runnable() {
                        @Override
                        public void run() {
                            uiPromote();
                        }
                    }, 2000L);
            try {
                Method m = controller.getClass().getDeclaredMethod(
                        "calculateStatusBarLocationsForAllRotations");
                m.setAccessible(true);
                m.invoke(controller);
            } catch (Throwable ignored) {
            }
        } catch (Throwable t) {
            diag("native ui: createUiAppBar error " + t);
        }
    }

    private static android.view.WindowManager.LayoutParams uiBarParams(Object controller,
                                                                       int rotation) {
        try {
            Method m = controller.getClass().getDeclaredMethod(
                    "getBarLayoutParamsForRotation", int.class);
            m.setAccessible(true);
            Object r = m.invoke(controller, Integer.valueOf(rotation));
            if (!(r instanceof android.view.WindowManager.LayoutParams)) {
                return null;
            }
            android.view.WindowManager.LayoutParams out =
                    uiDetachLp((android.view.WindowManager.LayoutParams) r);
            out.type = 2041;
            out.setTitle("StatusBar1");
            out.alpha = 0f;
            out.flags |= android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    private static android.view.WindowManager.LayoutParams uiDetachLp(
            android.view.WindowManager.LayoutParams src) {
        android.view.WindowManager.LayoutParams copy =
                new android.view.WindowManager.LayoutParams();
        copy.copyFrom(src);
        try {
            java.lang.reflect.Field pf = android.view.WindowManager.LayoutParams.class
                    .getField("paramsForRotation");
            pf.set(copy, null);
        } catch (Throwable ignored) {
        }
        return copy;
    }

    private static android.view.WindowManager.LayoutParams uiHandLp(
            android.content.Context ctx, int height) {
        android.view.WindowManager.LayoutParams lp =
                new android.view.WindowManager.LayoutParams();
        lp.type = 2041;
        lp.setTitle("StatusBar1");
        lp.width = android.view.WindowManager.LayoutParams.MATCH_PARENT;
        lp.height = height > 0 ? height : android.view.WindowManager.LayoutParams.MATCH_PARENT;
        lp.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
        lp.format = android.graphics.PixelFormat.TRANSLUCENT;
        lp.flags = android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | android.view.WindowManager.LayoutParams.FLAG_SPLIT_TOUCH;
        lp.alpha = 0f;
        try {
            lp.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams
                    .LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        } catch (Throwable ignored) {
        }
        lp.packageName = "com.android.systemui";
        return lp;
    }

    private void uiPromote() {
        try {
            Object root = sUiBarRoot;
            Object wm = sUiBarWm;
            Object lp = sUiBarLp;
            if (root == null || wm == null || lp == null) {
                return;
            }
            android.view.WindowManager.LayoutParams copy =
                    new android.view.WindowManager.LayoutParams();
            copy.copyFrom((android.view.WindowManager.LayoutParams) lp);
            copy.alpha = 1f;
            try {
                java.lang.reflect.Field pf = android.view.WindowManager.LayoutParams.class
                        .getField("paramsForRotation");
                pf.set(copy, null);
            } catch (Throwable ignored) {
            }
            ((android.view.WindowManager) wm).updateViewLayout(
                    (android.view.View) root, copy);
            sUiBarLp = copy;
            diag("native ui: StatusBar1 promoted alpha=1");
        } catch (Throwable t) {
            diag("native ui: promote error " + t);
        }
    }

    private static android.content.Context createWindowContext(android.content.Context base,
                                                               android.view.Display display,
                                                               int type) {
        try {
            Method m = android.content.Context.class.getMethod("createWindowContext",
                    android.view.Display.class, int.class, android.os.Bundle.class);
            return (android.content.Context) m.invoke(base, display, Integer.valueOf(type), null);
        } catch (Throwable t) {
            return null;
        }
    }

    private static int uiStatusBarHeight(android.content.Context ctx) {
        try {
            int id = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (id > 0) {
                return ctx.getResources().getDimensionPixelSize(id);
            }
        } catch (Throwable ignored) {
        }
        try {
            return (int) (28 * ctx.getResources().getDisplayMetrics().density);
        } catch (Throwable t) {
            return 0;
        }
    }

    private static void diag(String msg) {
        final long ts = System.currentTimeMillis();
        try {
            android.util.Log.i("HBF", msg);
        } catch (Throwable ignored) {
        }
        try {
            java.util.concurrent.LinkedBlockingQueue<String> q = sDiagQueue;
            if (q == null) {
                synchronized (ModernHook.class) {
                    if (sDiagQueue == null) {
                        final java.util.concurrent.LinkedBlockingQueue<String> nq =
                                new java.util.concurrent.LinkedBlockingQueue<String>(4096);
                        Thread th = new Thread(new Runnable() {
                            @Override
                            public void run() {
                                diagWriter(nq);
                            }
                        }, "hbf-diag");
                        th.setDaemon(true);
                        th.start();
                        sDiagQueue = nq;
                    }
                    q = sDiagQueue;
                }
            }
            if (q.size() < 4096) {
                q.offer(ts + " " + msg + "\n");
            }
        } catch (Throwable ignored) {
        }
    }

    /** 后台写线程：批量合并同一批日志，减少文件打开次数。 */
    private static void diagWriter(java.util.concurrent.LinkedBlockingQueue<String> q) {
        for (;;) {
            try {
                String first = q.take();
                StringBuilder sb = new StringBuilder(first);
                String extra;
                while (sb.length() < 16384 && (extra = q.poll()) != null) {
                    sb.append(extra);
                }
                writeFile("/data/system/hbf_diag.log", sb.toString());
                writeFile("/data/user_de/0/com.android.systemui/files/hbf_diag.log",
                        sb.toString());
                String last = first.trim();
                try {
                    Class<?> sp = Class.forName("android.os.SystemProperties");
                    sp.getMethod("set", String.class, String.class)
                            .invoke(null, "sys.hbf_diag", last);
                } catch (Throwable ignored) {
                }
                try {
                    Object ctx = systemContext();
                    if (ctx != null) {
                        Class<?> global = Class.forName("android.provider.Settings$Global");
                        Method put = global.getMethod("putString",
                                Class.forName("android.content.ContentResolver"),
                                String.class, String.class);
                        Object cr = ctx.getClass().getMethod("getContentResolver").invoke(ctx);
                        put.invoke(null, cr, "hbf_diag", last);
                    }
                } catch (Throwable ignored) {
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static void writeFile(String path, String line) {
        try {
            FileWriter w = new FileWriter(new File(path), true);
            w.write(line);
            w.close();
        } catch (Throwable ignored) {
        }
    }

    private static Object systemContext() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object thread = at.getMethod("currentActivityThread").invoke(null);
            if (thread == null) {
                thread = at.getMethod("systemMain").invoke(null);
            }
            if (thread == null) {
                return null;
            }
            return at.getMethod("getSystemContext").invoke(thread);
        } catch (Throwable t) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // 反射工具
    // ------------------------------------------------------------------

    private static Object field(Object o, String name) {
        if (o == null) {
            return null;
        }
        try {
            Class<?> c = o.getClass();
            while (c != null) {
                try {
                    java.lang.reflect.Field f = c.getDeclaredField(name);
                    f.setAccessible(true);
                    return f.get(o);
                } catch (NoSuchFieldException e) {
                    c = c.getSuperclass();
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static int intField(Object o, String name) {
        Object v = field(o, name);
        return v instanceof Integer ? ((Integer) v).intValue() : -1;
    }

    private static boolean bool(Object o, String name) {
        Object v = field(o, name);
        return v instanceof Boolean && ((Boolean) v).booleanValue();
    }

    private static Object call(Object o, String name, Object... args) {
        if (o == null) {
            return null;
        }
        try {
            Class<?> c = o.getClass();
            while (c != null) {
                for (Method m : c.getDeclaredMethods()) {
                    if (!m.getName().equals(name) || m.getParameterTypes().length != args.length) {
                        continue;
                    }
                    try {
                        m.setAccessible(true);
                        return m.invoke(o, args);
                    } catch (Throwable t) {
                        return null;
                    }
                }
                c = c.getSuperclass();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String describeChanges(Object info) {
        try {
            Object changes = call(info, "getChanges");
            if (!(changes instanceof List)) {
                return "?";
            }
            List<?> list = (List<?>) changes;
            StringBuilder sb = new StringBuilder("[");
            int n = Math.min(list.size(), 12);
            for (int i = 0; i < n; i++) {
                Object c = list.get(i);
                int mode = -1;
                Object modeObj = c == null ? null : call(c, "getMode");
                if (modeObj instanceof Integer) {
                    mode = ((Integer) modeObj).intValue();
                }
                Object ti = c == null ? null : call(c, "getTaskInfo");
                if (ti == null) {
                    sb.append("{mode=").append(mode).append(",task=null}");
                } else {
                    sb.append("{mode=").append(mode)
                      .append(",type=").append(call(ti, "getActivityType"))
                      .append(",disp=").append(intField(ti, "displayId")).append("}");
                }
                if (i < n - 1) {
                    sb.append(",");
                }
            }
            if (list.size() > n) {
                sb.append(",+").append(list.size() - n);
            }
            return sb.append("]").toString();
        } catch (Throwable t) {
            return "err:" + t;
        }
    }
}
