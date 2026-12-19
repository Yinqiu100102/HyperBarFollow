# Hook 改造记录：v4.0.4 → v4.7.1

> v4.0.4 ~ v4.5.3 的 `classes.dex` 一直保持为 v4.0.4 原版字节（sha256 `d8467f80…13b3e`）。
> v4.6.0 起为支持「小窗 / 超级岛不跟随」，必须在唯一入口 `onRecentsStart()` 里加判定，Hook 被重新编译；
> v4.7.0 起又加入「手势按住 / 最近任务隐藏状态栏」和「原生双状态栏跟随开关」。
> 跟随主流程（复制状态栏、隐藏真栏、恢复）仍按 v4.0.4 的行为，只在入口加判定。
> 详细真机迭代记录见 `OS4-BAR-FOLLOW-RESEARCH.md`（§二十七 ~ §三十一）。

## 入口与跟随流程

```
Transition.handleLegacyRecentsStartBehavior(displayContent, info)
        │  ← 唯一挂复制体的入口（hook 点）
        ▼
onRecentsStart(transition, dc, info)
        ├─ featureEnabled("hbf_enabled") …
        ├─ 【v4.7.0 原生双栏开关：nativeFollowTransition() → 原厂跟随，return】
        ├─ 【v4.7.0 手势/最近任务隐藏中：跳过挂载或先恢复】
        ├─ isTaskLevelTransition(info)
        ├─ isSuperIslandTransition(info)           ← 老判据：leash/container 名字含 island/systemui
        ├─ findTarget(info, displayId, modes)
        ├─ 【v4.6.x 小窗/超级岛判定 → 直接 return】
        ├─ obtainCopy(...)                          ← mirrorSurface 复制状态栏
        ├─ 分支：open / close / switch → hide 真栏 or reparent
        └─ 挂复制体到 targetSurface，等过渡结束恢复
```

**为什么判定必须在 `obtainCopy()` 之前**：复制体一旦创建并 attach 到 App 任务窗口，就会跟着窗口一起缩放/位移。
「保持原位」= 不创建复制体、不隐藏真栏，整段过渡对状态栏零改动。

## 一、小窗 / 超级岛不跟随（v4.6.0 ~ v4.6.2）

任何一条命中即整段不跟随：

1. **小窗（windowingMode）**：目标 Task 的 `getWindowingMode()` ∈ `FREEFORM(4)` / `PINNED(2)` / `MULTI_WINDOW(5)`；
   分屏 `SPLIT_SCREEN(3)` 不算。
2. **过渡落点（几何）**：本次过渡中任一**带 TaskInfo** 的 change，其 `getEndAbsBounds()` 满足
   `w ≤ 屏宽×0.90 && h ≤ 屏高×0.85`（小窗矩形）或 `top ≤ 屏高×0.10 && h ≤ 屏高×0.55`（贴顶岛条）。
3. **任务自身 bounds**：目标 Task 的 `getBounds()` 命中上面两条之一。
4. **超级岛（集合命中）**：目标包名，或本次过渡任一 Task change 的包名
   （`TaskInfo.topActivity/baseActivity/origActivity`）出现在
   `com.android.server.wm.DynamicIslandService.sInstance.mIslandApp` 里（用 `SERVICES_CL` 加载）。

开关 `hbf_opt_skip_island`（`Settings.Global` 优先，`/data/adb/barfollow/skip_island.disabled` 存在=关），默认开。
任何反射/几何读取失败都返回 `false`（不改动原行为）——宁可漏判，不能因为反射失败变成完全不跟随。

**踩过的坑**：
- v4.6.0 只用 windowingMode + mIslandApp：`onRecentsStart` 线程的 context ClassLoader 看不到 `DynamicIslandService`
  （60+ 次 `ClassNotFoundException`），且进小窗的后一次过渡 windowingMode 仍读到 1 → 改用 `SERVICES_CL` + 几何判据；
- v4.6.2：用户澄清「上岛也可能发生在打开方向」→ 岛判据改为方向无关的「集合命中」，
  避免「岛上挂着音乐、开关别的 App 被误跳过」；
- 绝不沿用 v4.0.9~v4.5.0 的老判据（`DisplayPolicy.mDynamicIslandWindow` 恒 false、leash 名字含 island/systemui 过宽）。

## 二、手势按住 / 最近任务隐藏状态栏（v4.7.0，v4.7.1 修正）

**目的**：修「应用内拖动小白条上滑再下滑，状态栏闪一下」；并让最近任务页不显示状态栏
（用户方案：上滑超过一定时间后隐藏；最近任务页也隐藏，与 HyperOS 4 新桌面一致）。

**手势状态常量**（来自 services.jar `BarFollowAnimationImpl.STATE_*`）：
`0=DEFAULT_TO_ELEMENT/TO_RECENTS 1=EXECUTE_TO_ELEMENT 3=CROSS_SAFE_AREA 6=TASK_SNAPSHOT
9=TO_CURRENT_APP 12=TOUCH_TRIGGER_GESTURE 13=RECENTS_CARD_TO_APP 14=WALLPAPER_BLUR_READY
15=TO_RECENTS_STACKED 16=OS4.0.3 新增取消态`

实测序列：快速回桌面 `6,12,14,3,1`(~80ms)；按住进最近任务 `6,12,14,3,0,15`(~270ms)；
上滑再下滑取消 `6,12,14,3,9` 或 `6,12,14,3,16`(~440-980ms)；桌面进最近任务 `3,0,15`（无过渡）。

**实现**：
- `onGestureState`：`6/12/14/3` 开手势（有跟随过渡时按住 > **260ms** → `triggerGestureHide`）；
  `15` → 最近任务模式保持隐藏；`9/1/13/16` → 收尾（等 `onRestore` 恢复，550/800ms 定时兜底）。
- `triggerGestureHide`：隐藏复制体（`ACTIVE_BY_DISPLAY` + 头渐隐副本）；真栏是否一起移出屏幕见下；
  独立隐藏循环（16ms×2s 后 100ms），不再受 `ATTACHED` 生命周期限制。
- `onRestore` 前置分支 `handleHiddenRestore`：最近任务期间过渡收尾 → 保持隐藏；收尾态 → 渐显恢复。
- `onRecentsStart`：隐藏中处于收尾 → 跳过本次挂载；隐藏中在最近任务内出现新过渡 → 先恢复再跟随。
- 看门狗 / `restoreOutsideIfHidden` 在隐藏期间不抢恢复；20s 超时兜底。

**v4.7.1 的修正（回桌面不恢复）**：HyperOS 4 新桌面集成最近任务——
从**桌面**进最近任务不产生 Transition（只有 `3,0,15`），从最近任务**回桌面**更是没有任何事件
（无 Transition、无手势状态）。v4.7.0 把真栏移到 `(-10000,-10000)` 后回桌面无人恢复 → 状态栏一直不回来。
修法：`triggerGestureHide` 时若 `ATTACHED.isEmpty() && !sOutsideHidden`（无跟随过渡在跑，即在桌面/最近任务里触发）
→ `copiesOnly=true`：**只隐藏复制体、不动真栏**（真栏由新桌面自己隐藏/恢复）；隐藏循环不写真栏位置；
恢复只清状态。从应用上滑进最近任务（有过渡）仍走「移真栏 + 过渡收尾恢复」。

## 三、原生澎湃 3 双状态栏跟随（v4.7.0，开关 `hbf_native_follow`，默认关）

**背景**：OS4 的 SystemUI 只创建一块状态栏窗口（`"StatusBar"` → `mStatusBar[0]`），原厂
`MiuiStatusBarController` / `BarFollowAnimationImpl` 因 `mStatusBar[1]` 恒 null 而整段 return。
方法借鉴自 **HyperStatus** 项目（未复制其源码，按本模块架构重写）：

1. **SystemUI 侧**（`onPackageReady pkg=com.android.systemui` → `installSystemUiHooks`）：
   等 `ActivityThread.currentApplication()` → hook `StatusBarWindowControllerImpl` 构造/方法拿实例 →
   `getBarLayoutParamsForRotation(i)` 复制 4 个旋转的成品 LP → 改 `type=2041`、`title="StatusBar1"`、
   `alpha=0`、not-touchable/not-focusable → 写回 `paramsForRotation` → `createWindowContext(display,2041)`
   → `WindowManager.addView(透明 View)` → 2s 后 `updateViewLayout(alpha=1)`；
2. **system_server 侧**：
   - hook `BarFollowAnimationUtils.MULTIS_STATUSBAR_ENABLED()`：开关开 → 返回 true；
   - hook `BarFollowAnimationImpl.getDisplayIdWithStatusIdBit(WindowState,int)`：display 0 → 返回 0；
   - `onRecentsStart`：`nativeFollowTransition()`——取 `MiuiStatusBarController.getAppTaskBar()`，
     首次 `updateStatusBar()` + `enableStatusBarVisibility(1)` + `appBar.show(false,true)` +
     `DisplayPolicy.updateSystemBarAttributes()`；把 Home 栏窗口表面镜像后 reparent 进第二块栏窗口表面作像素内容；
     成功后直接 return，不再挂镜像复制体；第二块栏没建起来 → 自动回退镜像方案。
3. 开关默认关；**切换后需重启**（第二块窗口在 SystemUI 启动时创建）。原生模式下不做手势隐藏。

## 四、其它

- `SB_FADE_IN_MS` 200ms → **120ms**（v4.7.1，退出应用回桌面的外部栏渐显；渐隐仍 200ms）。
- 关于页致谢 **HyperStatus**（<https://github.com/Yinqiu100102/HyperStatus>）。

## 调试关键字（`/data/system/hbf_diag.log`）

```
HBF BUILD v4.7.1 (40701) loaded
skipGate pass mode=… pkg=… navAttached=…
rect[end] WxH@T screen=WxH small=… topStrip=…
skip follow: floating window mode=… / transition ends floating/island / app on super island
hide: status bar hidden for hold 260ms recents=… copiesOnly=…
hide: transition end -> keep hidden (recents) / restore (returning=…)
hide: restored (…, fade=… / copies-only)
native: transition -> ok / no-app-bar / no-controller
native: app bar prepared / content attached
native ui: StatusBar1 added / promoted
```
