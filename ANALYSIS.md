# HyperBarFollow v4.7.1 源码分析

> **原作者：酷安 @l77333**。本仓库由 GitHub [@Yinqiu100102](https://github.com/Yinqiu100102) 协助上传。
>
> 分析对象：`HyperBarFollow-v4.7.1-source.zip`
> 分析方式：静态阅读源码、文档和构建脚本，并核对 APK 内 dex 大小与元数据。
> 未在 HyperOS 4 真机上运行，也未重新编译；涉及系统私有 API 的行为以源码注释和文档中的真机记录为准。

## 一、结论

HyperBarFollow 是一个针对 **HyperOS 4 / Android 17** 的 LSPosed 模块。它不绘制假状态栏，而是在
`system_server` 中拦截窗口过渡动画，把真实的系统状态栏表面复制到正在动画的应用窗口上，
必要时隐藏真实状态栏，等过渡结束后恢复；同时用一套独立的逻辑让手势导航条跟随过渡。

整个 APK 只有两个 dex：

- `classes.dex`：Hook，包名 `com.hbf.hook`，入口 `com.hbf.hook.ModernHook`；
- `classes2.dex`：原生 View 控制台，包名 `com.hbf.hyperui`，入口 `com.hbf.hyperui.MainActivity`。

它是一套**高度依赖 HyperOS 4 私有实现**的方案：核心逻辑依赖 `services.jar` 中的类名、方法签名、
字段名和 Surface 行为，通过 libxposed API 102、Java 反射和 `SurfaceControl` 完成。
优点是能做“真实状态栏跟随”的效果；代价是系统小版本更新后容易失效，且需要在 `system_server` 和
SystemUI 两个进程中同时运行 Hook。

## 二、仓库结构与规模

| 路径 | 作用 | 规模 |
|---|---|---:|
| `hook/src/com/hbf/hook/ModernHook.java` | 当前版本 Hook 主文件 | 4,861 行 |
| `hook/baseline-v4.0.4/ModernHook.java` | v4.0.4 原版 Hook，回滚基线 | 3,603 行 |
| `ui/src/com/hbf/hyperui/*.java` | 控制台界面，12 个类 | 2,812 行 |
| `hook/apistub/...` | libxposed API 102 最小编译桩 | 82 行 |
| `apk/` | apktool 解码后的清单、资源、Xposed 元数据 | — |
| `base/HyperBarFollow-v4.0.4-noReparent.apk` | 回滚用基准 APK | — |
| `dist/HyperBarFollow-v4.7.1.apk` | 成品 APK | — |
| `tools/` | Windows PowerShell 构建脚本与 dex 合并脚本 | — |
| `docs/` | 构建说明、Hook 改造记录、OS 4 跟随机制调研 | — |

界面部分采用 classic Android `View` 自绘，没有 Compose。12 个类大致分为：

- `MainActivity`：四个分页、开关绑定、弹窗、报告生成；
- `Settings`：通过 root shell 读写 `Settings.Global` 与标记文件；
- `Theme`、`Backdrop`、`TopBar`、`NavBar`、`PagerLayout`、`SwipeLayout`、`SwitchView`、
  `GlyphView`、`Icons`、`Root`：主题、模糊背景、分页器、导航栏、开关控件和异步 root 执行。

## 三、运行时架构

### 3.1 双进程分工

模块元数据声明作用域为 `system` 和 `com.android.systemui`。两个进程各做不同的事：

- **system_server**（Hook 主体）：接管 `Transition`、状态栏窗口和导航栏过渡，决定复制、隐藏、恢复；
- **SystemUI**（仅原生双状态栏模式）：在 `com.android.systemui` 进程里创建第二块状态栏窗口
  `StatusBar1`（`type=2041`），供系统原厂跟随逻辑使用。

`ModernHook` 继承 libxposed 的 `XposedModule`，通过 `onSystemServerStarting()` 安装
system_server Hook；通过 `onPackageReady()` 在 SystemUI 进程中安装界面侧 Hook。

### 3.2 主要 Hook 点

| 目标 | 作用 |
|---|---|
| `Transition.handleLegacyRecentsStartBehavior` | 过渡开始的唯一挂载入口，执行后追加 `onRecentsStart()` |
| `Transition.legacyRestoreNavigationBarFromApp` | 过渡恢复时先恢复状态栏 |
| `TransitionImpl$2.onGestureStateUpdated` | 读取手势状态，驱动“按住 / 最近任务隐藏状态栏” |
| `Transition.finishTransition` | 过渡结束兜底恢复 |
| `Transition.abort` | 过渡取消兜底恢复 |
| `DisplayPolicy.shouldAttachNavBarToAppDuringTransition` | 根据 `hbf_nav_follow` 让系统挂载导航条 |
| `BarFollowAnimationStub.initNavigationBarState` | 提前创建导航条镜像，减少打开应用时的空帧 |
| `BarFollowAnimationUtils.MULTIS_STATUSBAR_ENABLED` | 原生双状态栏模式下放开多状态栏门控 |
| `BarFollowAnimationImpl.getDisplayIdWithStatusIdBit` | 原生模式下的显示 ID 路由纠偏 |
| `MiuiStatusBarController` 相关方法 | 原生模式探针、状态栏准备和动画 |

### 3.3 状态栏跟随主流程

`onRecentsStart()` 是核心入口，实际流程如下：

1. 读取总开关；检查 `nativeFollowEnabled()`，原生模式就绪时交给系统，否则回退镜像方案；
2. 处理“手势隐藏 / 最近任务隐藏”状态，避免收尾过渡重新挂载；
3. 只处理任务级过渡，跳过应用内 Activity 过渡；
4. 取得状态栏窗口、WindowToken 和 `SurfaceControl`，跳过异步旋转等异常场景；
5. 找出目标 Task / leash，跳过 SystemUI、岛相关目标和异步旋转；
6. 调用 `skipFollowForFloatingOrIsland()`，小窗、顶部岛条或岛内应用命中时整段不跟随；
7. 用 `SurfaceControl.mirrorSurface` 复制真实状态栏表面；
8. 根据过渡类型走不同分支：
   - **应用切换**：按开关隐藏外部真栏，复制体跟随；
   - **返回 / 关闭**：按开关隐藏真栏，复制体跟随退出动画，结束时外部栏渐显；
   - **打开应用**：按开关把真栏移出屏幕、复制体覆盖到应用上，或保持原栏；
9. 把复制体 reparent 到目标 Task / leash，写入位置、层级、alpha 等 WM pending transaction；
10. 过渡结束时通过 `legacyRestoreNavigationBarFromApp`、`finishTransition`、`abort`
    和看门狗恢复真栏。

关键实现点：

- 隐藏真栏使用 `setPosition(-10000, -10000)` + `alpha=1`，并持续写回 WM 事务，避免系统布局把真栏露出来；
- 恢复时重新读取状态栏的最新 frame 和 layer，避免旋转、分屏或 insets 变化后使用旧快照；
- 使用 `WeakHashMap<Transition, Object[]>` 记录已挂载过渡，另有按 display 索引的
  `ACTIVE_BY_DISPLAY` / `NAV_BY_DISPLAY` 防止复制体残留；
- 内部维护多个看门狗、恢复循环和超时清理任务，用于处理过渡被合并、打断或异常结束。

### 3.4 导航条跟随

模块通过 Hook `DisplayPolicy.shouldAttachNavBarToAppDuringTransition` 返回 `true`，
替代原先的 KSU 动态 RRO。Hook 内部还维护一份导航条镜像，在“从桌面打开应用”以及
小窗退出 / 切换时复制导航条表面，并对原导航条做渐隐 / 恢复。

`hbf_nav_follow` 是总开关，`hbf_nav_anim` 控制打开应用时旧导航条渐隐、新导航条跟随的效果。
导航条相关代码包含大量 `ensureOriginals()`、`restoreNavInternal()`、`startNavGuard()`
和延迟清理逻辑，目标是避免快速连续过渡导致导航条镜像残留。

### 3.5 小窗 / 超级岛过滤

`skipFollowForFloatingOrIsland()` 的三条判据：

1. 目标 Task 的 `windowingMode` 为 `FREEFORM(4)` / `PINNED(2)` / `MULTI_WINDOW(5)`；
2. 本次过渡带 TaskInfo 的 change 的 `endAbsBounds` 不是全屏（小窗矩形或顶部岛条）；
3. 目标包名，或本次过渡任一 Task 的包名，出现在 `DynamicIslandService.mIslandApp` 中。

分屏（半屏宽、全屏高）不命中。任何反射或几何读取失败都返回 `false`，优先避免误跳过导致
“完全不跟随”。实现中使用 `SERVICES_CL` 加载 `DynamicIslandService`，修复了
`onRecentsStart` 线程上下文 ClassLoader 找不到系统类的问题。

### 3.6 手势按住 / 最近任务隐藏

`onGestureState()` 读取 `BarFollowAnimationImpl.STATE_*` 状态：

- 状态 `6/12/14/3` 开始一段手势；
- 按住超过 **260ms** 触发 `triggerGestureHide()`；
- 状态 `15` 表示进入最近任务，保持隐藏；
- 状态 `9/1/13/16` 进入收尾，等待恢复或延迟兜底；
- 若隐藏期间出现新过渡，根据是否处于收尾决定跳过挂载或先恢复再跟随。

v4.7.1 的关键修复是 `copiesOnly` 模式：

- 从桌面进最近任务时，新桌面集成最近任务，没有 Transition 事件；
- 如果此时把真栏移出屏幕，回桌面时没有任何事件能触发恢复，真栏会一直消失；
- 因此当没有跟随过渡在跑时，只隐藏模块自己的复制体，不动真实状态栏，让系统桌面负责隐藏和恢复；
- 从应用内上滑进入最近任务时仍有过渡，继续走“移真栏 + 收尾恢复”。

## 四、原生双状态栏模式（实验）

开关 `hbf_native_follow` 默认关闭，切换后需要重启手机。思路是“复活”HyperOS 原厂的多状态栏跟随：

1. **SystemUI 侧**：
   - 等待 `ActivityThread.currentApplication()`；
   - Hook `StatusBarWindowControllerImpl`，取得状态栏窗口实例；
   - 复制四个旋转方向的 `LayoutParams`，改成 `type=2041`、`title="StatusBar1"`、`alpha=0`、
     not-touchable / not-focusable；
   - 创建 `WindowContext` 并 `addView` 一个透明 View，2 秒后把 alpha 提升到 1。
2. **system_server 侧**：
   - Hook `MULTIS_STATUSBAR_ENABLED()` 返回 `true`；
   - Hook `getDisplayIdWithStatusIdBit()`，把 display 0 路由到 0；
   - 在 `onRecentsStart()` 中调用 `nativeFollowTransition()`，让 `MiuiStatusBarController`
     准备应用栏、隐藏原栏，并把 Home 栏镜像作为第二块栏的内容；
   - 第二块状态栏未就绪时自动回退到镜像方案。

该方法借鉴自 HyperStatus 项目，按本模块架构重写。因为会创建额外的系统窗口并改写系统门控，
可能与其它状态栏模块冲突，所以默认关闭并提示需要重启。

## 五、界面与配置

界面是 4 个 tab 的原生 View 控制台：

- **首页**：状态栏跟随总开关、小白条跟随、小白条渐隐跟随、生成报告日志；
- **功能**：切换 / 返回 / 打开时状态栏行为、小窗 / 超级岛跳过、原生跟随；
- **主题**：跟随系统 / 浅色 / 深色、悬浮导航栏、背景模糊；
- **关于**：版本、开发者、反馈与建议、HyperStatus / LSPosed / MiuiX / libxposed 致谢。

配置采用**双写**：

1. `Settings.Global` 中的 `hbf_*` 键；
2. `/data/adb/barfollow/` 下的标记文件。

Hook 侧读取时 `Settings.Global` 优先，标记文件兜底；界面通过 `su -c` 执行 `settings put global`
并维护标记文件。这个设计考虑了 system_server 在不同权限 / 组件状态下能否读到设置的问题，
但两边必须保持同步，否则可能出现“界面显示关、Hook 认为开”或相反的情况。

界面还包含一些没有直接 UI 入口的调试项，例如 `hbf_sb_reparent`、`hbf_nav_mirror_src`、
`hbf_nav_hide_src`、`hbf_nav_mirror_fresh`，以及 `isl_*` 系列标记。

## 六、构建与产物

构建流程见 `docs/BUILD.md`：

1. 用 JDK 17 编译 `hook/src` + `hook/apistub`，经 d8 得到 `classes.dex`；
2. 编译 `ui/src` 得到 `classes2.dex`；
3. 用 apktool 打包 `apk/`（清单、资源、Xposed 元数据，无 smali）；
4. `tools/merge_dex.py` 把两个 dex 注入 APK，替换已有 dex；
5. `zipalign` 对齐，`apksigner` 签名。

版本号规则为 `major*10000 + minor*100 + patch`，4.7.1 对应 40701。

源码包内的产物核对：

- `classes.dex`：97,260 B，SHA-256 `47cee6d74e23ce9da46ec53f6ed6dd90602db373e6caca6f2fb61155dfcd5593`；
- `classes2.dex`：69,192 B，SHA-256 `fa53992d212714db8705408d3529a6e00f7e69de04b75cdf1c658543d4711972`；
- 回滚基础包中的 `classes.dex`：133,824 B，SHA-256
  `d8467f802a68d11edc3ee137c91dc892ac021af4506c85783c441e9401913b3e`，与 README 记录一致。

## 七、风险与可改进点

### 高关注

1. **强耦合系统私有实现**：Hook 依赖 HyperOS 4 `services.jar` 的类名、方法签名和字段名，
   OS 更新后可能直接失效。代码大量使用反射并兜底，但兜底只能避免崩溃，不能保证功能仍正确。
2. **system_server 内的复杂状态机**：单文件近 4,900 行，使用大量静态可变字段、HashMap、
   WeakHashMap 和异步恢复循环。快速连续过渡、多显示器、旋转、小窗和过渡中断同时出现时，
   存在竞态和状态残留风险；现有的看门狗和强制恢复只能降低概率。
3. **双状态栏实验模式的风险**：会改写系统多状态栏门控、创建额外的 `StatusBar1` 窗口，
   与其他状态栏模块、系统更新和其他显示配置存在兼容性风险，默认关闭是合理选择。

### 中关注

4. **旧的宽泛过滤仍存在**：v4.6.2 引入了基于 `mIslandApp` 集合和几何的精确判据，
   但 `isSuperIslandTransition()`（leash / container 名称包含 `island` 或 `systemui`）和
   `isSystemUiOrIsland()` 仍保留在主流程中，且排在精确判据之前。它们可能在某些
   SystemUI / 桌面过渡中产生比预期更宽的跳过行为，值得用真机日志进一步收敛。
5. **包名匹配使用子串**：`islandHostsPackage()` 用包名 `contains` 匹配集合 key，
   在包名互为前缀时可能误命中；改为精确匹配或规范化 key 会更稳妥。
6. **诊断日志无轮转**：`/data/system/hbf_diag.log` 和 SystemUI 侧日志持续追加，
   长时间使用可能不断增长；同时每条批量日志还会写 `Settings.Global` 的 `hbf_diag`
   和系统属性。建议增加大小上限 / 轮转，并降低默认日志级别。
7. **root shell 依赖**：界面通过 `su -c` 读写系统设置和标记文件，普通 Magisk / KSU
   环境可用，但无 root 时所有设置和报告功能都会失败。当前命令均为硬编码字符串，
   未发现用户输入拼接到 shell 的明显注入点。
8. **报告文件权限**：报告写到 `/sdcard/hbf_report.txt`，内容包含应用包名、设置项和日志尾部，
   属于可被共享存储访问的隐私数据，反馈前应检查并脱敏。

### 低关注 / 工程化

9. **构建脚本平台限制**：`tools/build.ps1` 依赖 Windows PowerShell、`zipalign.exe` 和
   JDK / Android SDK 路径，不能在 Linux / macOS / CI 上直接复用；脚本默认版本仍写着 4.6.1。
   `apk/apktool.yml` 的 `apkFileName` 也仍是旧版 `v4.0.4-noReparent.apk` 的残留元数据。
10. **无自动化验证**：仓库没有单元测试、真机集成测试或 CI；核心逻辑只能靠真机日志验证。
    可以考虑把“日志判据”写成脚本，用于发布前检查，但无法替代真机验证。
11. **许可证归属**：原始源码包未附 LICENSE；本仓库现已补充 MIT License，
    版权归原作者 l77333 所有。
12. **死配置 / 调试项**：界面状态解析和写回代码中保留了若干没有 UI 的 `isl_*` 项，
    增加了状态同步的复杂度，可考虑清理或标记为实验调试项。

## 八、总体评价

这是一个目标非常聚焦、工程实现相当激进的系统级模块：它没有采用“画假状态栏”的取巧方式，
而是围绕真实 `SurfaceControl`、WM pending transaction 和系统过渡状态机做了大量适配，
并且通过多种兜底、阈值、看门狗和可回退分支解决真机上出现的闪、残留、不恢复等问题。

它的主要价值在于验证了 HyperOS 4 上“真实状态栏跟随应用过渡”的可行路径；
主要风险则来自对系统私有实现的强依赖、单文件状态机的复杂度和 system_server 内的高权限 Hook。
如果继续维护，优先事项应是：收敛旧的宽泛过滤、控制日志体积、把配置读写统一并减少隐藏调试项，
以及将构建流程迁移到可复现的跨平台脚本或 CI。
