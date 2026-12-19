# OS4 状态栏跟随调研与 v3.7.7 改动（2026-11-28）

> 供后续会话/子代理直接接手。面向 Redmi K80 Pro / HyperOS 4（OS4.0.0.10）/ Android 17。

## 一、厂商原生实现（BarFollowAnimation）在 OS4 的真实状态

反编译 `research/miui-services_smali`、`research/services_smali` 得到的结论：

1. **原生状态栏跟随代码完整保留，并且自动初始化**：
   - `com.android.server.wm.Flags.miuiBarFollowAnimation()` 是方法，OS4 里**已经返回 true**（不是配置文件，是编译常量 `const/4 1`，但仍是可 hook 的方法）。
   - `WindowManagerService.systemReady` 里 `if (Flags.miuiBarFollowAnimation()) BarFollowAnimationStub.getInstance().systemReady(wms)` 每次开机都执行 →
     `BarFollowAnimationImpl.systemReady` → `initBarFollowAnimationController(dc)` → `MiuiStatusBarController.init(dc, handler)`。
   - `TransitionImpl` 里 `startBarAnimation(info)` / `resetBarState(transition)` 同样已由该 flag 放行。
   - `support_status_bar_follow`（MiuiSettings）只被一处 debug 日志读取，**不参与逻辑**，之前的 hook 是白费。
2. **缺的唯一一环：OS4 SystemUI 不再创建第二块状态栏窗口。**
   - WM 仍支持最多 3 块状态栏：`DisplayPolicy.mStatusBar[]`；`DisplayPolicy.addWindowLw` 按
     `LayoutParams.type ∈ {0x7d0=2000, 0x7f9=2041}` + **title 最后一个字符** 分槽：
     `...r` → mStatusBar[0]，`...1` → mStatusBar[1]，`...2` → mStatusBar[2]（`DisplayPolicy.smali:4836-4866`，switch 表 `:5049-5057`）。
   - `MiuiStatusBarController.getHomeTaskBar()` = `getStatusBar()` = mStatusBar[0]；
     `getAppTaskBar()` = `getStatusBar(1)` = mStatusBar[1]。
   - OS4 SystemUI 只创建了标题 `"StatusBar"`（末字符 `r`）的窗口 → mStatusBar[0]；
     **mStatusBar[1] 永远为 null**（systemui dex 字符串扫描确认没有 `StatusBar1` / `IBarFollowExecuteCallBack`）。
   - 因此 `startStatusBarAnimation` 在 `isTaskBarReady()` 处直接 return（`MiuiStatusBarController.smali:4415`），
     所有原生 follow 逻辑（`updateStatusBarAppOpen` / `animateStatusBarTo` / `reparentStausBarToAppTask`）
     全部进不去。这就是「打开原生 flag 也没用」的根本原因。
3. **手势状态流也基本废弃**：`TransitionController$FallbackPlayer.requestUpdateGestureState` 是空实现，
   OS4 SystemUI 也没有该 binder 回调 → `updateBarState` 状态机大概率不工作（`BarFollowAnimationImpl$2.onGestureStateUpdated` 不触发）。
4. **可用的现成资产**：`Task.setSurfaceControl` 会**无条件**调用
   `BarFollowAnimationStub.setSurfaceControl(...)` → `CreateBarRunnable` 为每个 Task 创建
   `"StatusBar Container of Task"`（layer `0x7ffffff4`）与 nav 容器，存于 `Task.mStatusBarParent` / `mNavBarParent`。
   `Task.getStatusBarParent()` 是 public 方法，返回该 SurfaceControl。
   → 这就是 v3.7.7「真实状态栏 reparent 实验」的落点。

## 二、外部参考实现（重要）

- **wxxsfxyzm/MiuiBackGestureHook**（GitHub，LSPosed API 102，持续维护）：
  release 0.12.1 起明确写了 "Bring back 'status bar follow' feature which was removed by xiaomi since OS4 (Requires Android 17+)"。
- 架构：SystemUI 侧新建真实窗口 `StatusBar1`（type 2041）+ 一整套 content binding
  （`hooks/systemui/barfollow/AppBar*`、`SystemUiBarFollowRuntime`），
  system_server 侧 `ServerBar*` 做窗口/生命周期桥接，并驱动 MIUI 原生
  `reparentStausBarToAppTask` / `animateStatusBarTo` 等。等于把 OS3 的 SystemUI 半边重写了。
- 它要求 LSPosed IT build（hyos native 相关），且会与我们模块的镜像条冲突，**不能同时开**。
- 完整源码已下载到工作区 `_ref_mbg/MiuiBackGestureHook-main`
  （通过 `ghproxy.net` 镜像下载，直连 raw.githubusercontent 不可用）。
- 结论：**纯 system_server 无法复活原生整机方案**；要么移植 SystemUI 第二状态栏窗口（工作量大），
  要么继续走「真实状态栏 token surface reparent 到 Task 容器」这条路（v3.7.7 实验开关）。

## 三、v3.7.7 改动（只动状态栏相关方法，小白条方法逐字节未动）

1. **真实状态栏隐藏 + 复制体挂载改为写 WM 的 pending transaction**（原来：隐藏用独立事务立即 apply、复制体另一个独立事务 apply）。
   WM 每帧提交自己的 pending transaction（`WindowAnimator.applyPendingTransaction`），
   同通道写入可保证「隐藏真栏」与「显示复制体」在同一帧生效，消除空白帧与 WM 写回竞态。
2. **隐藏期间 16ms 重写循环**（`startHiddenLayerLoop`）：持续把「移出屏幕 + alpha=1」写回 WM 事务，
   防止 WM 在过渡中把状态栏层级/位置写回导致真栏露出。
3. **恢复改为硬显示 alpha=1，删除 0→1 渐显**：复制体在状态栏窗口下方，渐显只会让顶部空一帧；
   恢复写进 WM 事务后，100ms 后再隐藏复制体（`hideCopyBounded`，忙时最多重试 10×100ms，
   隐藏与真栏可见性写进同一事务），消除「复制体已隐藏、真栏还不可见」的空档。
4. **恢复时重读最新 frame/layer**（`sStatusWindow`），不再用 attach 时快照，修复旋转/insets/分屏后位置错。
5. **接通原本是死代码的兜底**：`startSafetyWatchdog()` 在 hook 安装后启动，1.5s 周期在空闲时
   恢复被移出屏幕的真实状态栏（`restoreOutsideIfHidden`）、恢复被 reparent 的真实状态栏、
   隐藏残留复制体（`sCopyVisible` 标记）。
6. **diag() 改为异步写**：原来每条日志都在 system_server 主线程做 2 次文件写 + 1 次 Settings DB 写
   + 1 次 SystemProperties.set，160 个调用点正好堆在关键帧窗口里，本身就是掉帧来源；
   现在主线程只 `Log.i` + 入队，文件/DB 由 `hbf-diag` 后台线程批量写。
7. **新增实验开关 `hbf_sb_reparent`（默认关）**：App 设置页「真实状态栏跟随（实验）」。
   打开后，打开 App 时把真实状态栏 token surface reparent 到
   `Task.getStatusBarParent()`（系统无条件创建的 StatusBar 容器），不复制、不隐藏，
   跟随的是系统真实 Surface；失败自动回退镜像方案。恢复时 reparent 回
   `token.getParent().getSurfaceControl()` + 原 layer，并有看门狗兜底。

## 四、v3.7.7 验收关注点（日志关键字）

`/data/system/hbf_diag.log`（异步写入，可能少最后几行，可同时看 logcat -s HBF）：

- `wm tx queued copy=true hidden=true` → 打开时真栏隐藏+复制体同事务
- `hidden layer loop started` → 隐藏期间重写循环
- `STATUS BAR COPY attached(open) reparent=false hidden=true` → 镜像方案 attach
- `REAL BAR reparented` / `REAL BAR restored` → 实验开关（真实 reparent）路径
- `RESTORE t0 ...` / `RESTORE t1 bar queued alpha=1 ... fresh=1` → 恢复硬显示
- `copy hidden retry=0 busy=false` → 复制体已按时隐藏
- `RESTORE confirm300 reassert ...` → 300ms 复核
- `safety watchdog started` → 兜底已启动
- 若看到 `RESTORE ... attached=1` 反复出现或 `copy hidden retry=10 busy=true`，说明过渡被频繁打断，需要再看 next attach 日志。

## 五、v4.0.1 改动（基于 v3.7.7 用户实测反馈）

用户反馈（hbf_report(2).txt，v3.7.7）：状态栏不再闪（v3.7.7 的 WM 事务/硬恢复/异步 diag 生效），
但 (1)「真实状态栏跟随（实验）」开关开了跟没开一样；(2) 返回/退出时外部状态栏不隐藏。

诊断结论：
- (1) 不是 reparent 逻辑失败，而是开关门禁读到 false：日志里 open 分支打印 reparent=false，
  且当时只写了 /data/adb/barfollow/opt_sb_reparent，system_server 无法遍历 /data/adb，
  Settings.Global 又可能没写成 → 门禁永远 false。v4.0.1 改为三重兜底
  （Settings.Global → /data/system/hbf_sb_reparent（可读）→ /data/adb 标记），
  并新增 SB_REPARENT gate setting=… fileSys=… fileAdb=… on=… 日志。
- (2) v3.7.7 的 close 分支原本 statusHidden=false（历史设计：退出时不动外部栏），
  所以返回动画期间外栏一直在。v4.0.1 改为：exitHideOn 时把真实状态栏也移出屏幕
  （写 WM 事务）+ 复制体跟关闭窗口走，收尾硬恢复 + 300ms 复核；实验开关打开时 close 也走真实 reparent。

其他：
- 「真实状态栏跟随（实验）」开关从设置页移到首页「跟随开关」卡片；
- 「小白条渐隐跟随（实验）」去掉“（实验）”；
- reparent 路径补充诊断（容器/父 Surface 是否为空、是否 valid、layer），失败自动回退镜像；
- 版本 4.0.1（versionCode 40001）。

## 六、v4.0.2 改动（渐隐渐显回归）

用户反馈 v4.0.1：状态栏不闪了，但「渐隐渐显动画」没了；另反馈实验开关“开了跟没开一样”，要求解释其用途。

观察（hbf_report(3).txt）：v4.0.1 里实验开关机制其实已经跑通——
`SB_REPARENT gate setting=true fileSys=true on=true` → `REAL BAR reparented pkg=… layer=0 container=Surface(name=StatusBar Container of Task = 324#153)` → `REAL BAR restored`。
用户觉得“没区别”是因为两条引擎最终视觉接近，不是开关失效。

v4.0.2 改动：
1. 渐隐渐显回归：
   - 默认（镜像引擎）：打开时复制体 alpha 0→1（200ms 渐显）；返回时复制体 1→0（200ms 渐隐）。
   - 实验开关打开（真实栏引擎）：不再复制，直接对真实状态栏 alpha 做 0→1（打开）/ 1→0（返回）动画。
   - 收尾仍是硬恢复 alpha=1（避免旧版“先透明再淡入”的顶部空帧/闪），并在 onRestore/看门狗/hide 时 cancelFade，防止残留 alpha 写入。
   - 时长常量 SB_FADE_IN_MS / SB_FADE_OUT_MS（各 200ms），可调。
2. 「小白条跟随（LSPosed 内置）」改为「小白条跟随」；跟随状态文本同步去掉括号。
3. 版本 4.0.2（versionCode 40002）。

实验开关（真实状态栏跟随）定位说明（给用户的解释）：
- 默认方案 = 镜像副本：复制真实状态栏的渲染内容贴到 App 窗口，真栏移出屏幕；成熟、稳。
- 实验方案 = OS3 原机制：把真实状态栏 surface reparent 到系统为每个 Task 创建的 `StatusBar Container of Task` 上，真栏自己跟着窗口走。
- 差异不在“是否跟随”（两者都跟），而在保真度：真栏由系统渲染，超级岛/通知图标/隐私点/明暗切换/系统动画等不会滞后或缺失；复制条是 Surface 镜像，复杂状态栏状态可能有 1 帧级差异。真栏方案对系统其它模块（insets/旋转/分屏/SystemUI 重启）更敏感，故默认关闭，失败自动回退镜像。

## 七、v4.0.3 改动（渐隐渐显作用对象纠正为“外部状态栏”本身）

用户澄清：不是让复制条淡入淡出，而是**外部（真实）状态栏本身**在打开应用时渐隐、退出应用时渐显。
(hbf_report(4).txt 未能在 Downloads 找到，按需求文字实现。)

实现方式（不碰真栏 alpha，避免“alpha 影响 mirror 副本”的老坑）：
1. 新增 `sHeadFadeCopy`（外部栏专用镜像副本）：镜像真栏 token surface，挂在**真栏原来的父 Surface** 上，
   位置/层级取真栏的 pos/layer（`obtainHeadFadeCopy`），只在动画期间用于顶替显示。
2. 打开 App：真栏移出屏幕的**同一帧**（同一 WM pending transaction），headFadeCopy 以 alpha=1 顶到真栏原位置，
   随后 200ms `1→0` 淡出（外部状态栏渐隐）；跟随 App 窗口的复制体恒定 alpha=1，不再淡入。
3. 退出 App：动画期间外部栏保持隐藏；过渡结束（onRestore）时 headFadeCopy 在真栏位置 `0→1` 渐显 200ms，
   动画完成后同一帧隐藏 headFadeCopy 并把真栏硬接替（位置/内容一致，无跳变），随后隐藏跟随复制体。
4. 兜底：新过渡开始/看门狗空闲时 `abortExternalFadeIn()` 立即收尾并恢复真栏；恢复路径会 cancelFade。
5. 时长常量：`SB_FADE_OUT_MS` / `SB_FADE_IN_MS`（各 200ms）。
6. 版本 4.0.3（versionCode 40003）。实验开关（真实栏 reparent）路径保留自己的真栏淡入/淡出。

日志关键字：`head fade copy created pos=… layer=… parent=…`、`external bar fade-out …ms`、
`external bar fade-out finished`、`external bar fade-in …ms`、`external bar fade-in finished (done) real bar restored`。
若打开瞬间/退出完成时出现“跳一下”，把日志发回，可微调 headFadeCopy 的 parent/position/layer。

## 八、v4.0.4（排查“跟随不了了”+ 渐隐副本挂载方式加固）

用户反馈（hbf_report.txt，13:37）：v4.0.3 安装后“小白条跟状态栏都跟随不了了”。
诊断：报告 diag 里**完全没有 v4.0.3 的日志**（无 head fade copy / external bar fade-*），
反而有 v4.0.2 的 `status copy fade-in/out`；从 uptime 推算 system_server 仍是旧版本 →
**覆盖安装 APK 后没有重启手机，system_server 里仍是旧 hook（且可能被 LSPosed 重注入干扰），
必须重启动才会加载新 dex**（项目交接文档也强调：改 hook 后必须 安装→LSPosed 启用→重启）。

v4.0.4 改动：
1. 外部栏渐隐/渐显副本改为挂在 **display 根 Surface + 固定高层级 0x7ffffff0**（原来挂 WM 状态栏容器，
   层级=token lastLayer，存在被裁切/被 WM 管理的风险）。
2. `onModuleLoaded` 增加版本戳日志 `HBF BUILD v4.0.4 (40004) loaded`，以后报告首行即可确认实际加载的版本。
3. 其余保持 v4.0.3：打开 App 外部栏渐隐、退出 App 外部栏渐显（200ms），跟随复制体不淡入淡出。
4. 版本 4.0.4（versionCode 40004）。

排查口诀：报告里搜 `HBF BUILD v4.0.x`——若不是最新版本号，说明新 APK 没被 system_server 加载，
先重启手机再测。

## 九、v4.0.5：回滚高风险渐隐方案（桌面图标半透明 / 软重启）

用户反馈（v4.0.4）：反复打开/退出应用后，桌面图标变半透明，甚至系统软重启；
另外状态栏并非完全不闪，只是比之前不明显。

回滚决定：
- v4.0.2~4.0.4 期间新增的“复制体 alpha 渐隐渐显”和“外部栏专用镜像副本（headFade，挂 display 根）”
  都涉及额外 SurfaceControl 层的创建/挂载/显隐/释放，怀疑在反复过渡下污染了 SurfaceFlinger 的
  层级合成（表现为桌面图标半透明）并最终导致 system_server/SF 重启。
- v4.0.5 用 `EXTERNAL_BAR_FADE=false` 常量整体关闭这套逻辑，行为回到 v4.0.1：
  打开/退出把真栏移出屏幕 + 复制体跟随 + 收尾硬恢复（用户此前确认：不闪、跟随正常）。
- 额外防御：`moveOutsideBar` / `startHiddenLayerLoop` / `obtainCopy` 增加 `surfaceValid` 校验，
  不再向已失效的 Surface 写事务。

遗留问题（v4.0.5 仍未解决）：
1. 状态栏“轻微闪”仍存在（用户：只是没那么明显）。怀疑是复制条首次镜像/帧边界导致的一帧空白，
   下一步可做“开机后预创建状态栏镜像”（类似小白条 initNavigationBarState 的 precreate），
   让复制条在第一次过渡前就有内容。
2. 外部栏渐隐渐显暂缺。下一步改用小白条同款方案：真栏 token surface 做 alpha 渐变（1→0 / 0→1），
   复制体镜像源改成 WindowState 内容层（避免祖先 alpha 影响镜像）——这条路线在当前设备上已被小白条验证，
   且不产生额外镜像层，风险最低。

## 十、v4.0.6：渐隐渐显改用“小白条同款”方案（无额外镜像层）

背景：v4.0.5 回滚后用户要求把渐隐渐显加回来。v4.0.2~4.0.4 用“额外镜像副本(headFade)挂 display 根”做渐变，
压测下出现桌面图标半透明/软重启，已废弃。v4.0.6 改为小白条已验证的同一套机制：

1. 复制体镜像源改为 **WindowState 窗口内容层**（`statusWindow.getSurfaceControl()`），
   和小白条 `src=window` 完全一致；拿不到时才退回 token 表面（此时不做 alpha 渐变）。
2. 真栏隐藏方式改为 **在 token 表面做 alpha 渐变**（位置不动）：
   - 打开应用：真栏 alpha `1→0` 渐隐 200ms，复制体照常跟随窗口；
   - 退出应用：关闭动画期间真栏保持 `alpha=0`，过渡收尾时 `0→1` 渐显 200ms，完成后硬置 1。
3. 完全不创建额外 Surface（删掉 headFade 那套），只复用原有的常驻复制体 + 真栏自身 alpha，
   规避了“反复挂载/显隐额外层”导致 SurfaceFlinger 合成异常的风险。
4. 兜底：若 WindowState 内容层不可用，自动退回 v4.0.5 的“移出屏幕”稳定隐藏（无渐变）。
5. 复制体记录数组扩展：rec[13] 保存真栏 token 表面（原 rec[2] 改为镜像源）；
   隐藏重写循环增加 alphaMode（alpha=0 + 原位）与“移出屏幕”两种模式。
6. 版本 4.0.6（40006）。日志关键字：`copy created for display 0 src=window`、
   `outside bar fade-out 200ms`、`hidden layer loop started alphaMode=true`、
   `outside bar fade-in finished, real bar restored`；若退回稳定路径会看到 `src=token` 与
   `hide outside bar (move), no fade`。

## 十一、v4.0.7 + v4.0.8：修复“手势来回滑状态栏闪一下”与“实验开关下应用内状态栏渐隐”

v4.0.7（打断/回退过渡的闪）：
1. 新过渡 attach 时先 `cancelFade(statusSurface)`：旧的真栏 alpha 渐变还在往同一表面写中间值，
   与新过渡的状态打架，是手势滑上去又滑回来那一下闪的直接来源。
2. 隐藏重写循环：`ATTACHED.size() > 1` 时停止——旧过渡的循环会不停把 alpha=0 写给新过渡正在显示的状态。
3. `onRestore` 延迟：若已有更新过渡且它要求真栏隐藏（`rec[11]==true`），旧过渡收尾时不再
   “硬显示真栏 + 隐藏共享复制体”，直接交给新过渡（否则会把新过渡画面打断）。
4. 打开分支：若 `sOutsideHidden`（真栏已被上一次过渡隐藏），保持 alpha=0，不再“亮回 1 再淡出”。

v4.0.8（reparent 实验模式下应用内状态栏渐隐/消失）：
- 原因：实验模式复用了 v4.0.6 的“真栏 alpha 渐变”（打开 0→1、退出 1→0），
  但 reparent 模式下真栏的 alpha 同时被 WM 过渡收尾事务写入，两个来源打架 → 应用内状态栏被渐渐淡掉。
- 修复：reparent 实验模式**不再对真栏做 alpha 动画**（reparent 时 alpha 恒为 1）；
  `onRestore` reparent 分支增加 `startReparentVisibleLoop`（8×50ms 重写 show/alpha=1/pos/layer），
  防止 WM 收尾事务把它改成透明；reparent 失败回退镜像时按 open/close 正确选择渐隐/渐显方向。
- 注意：镜像方案（默认关实验开关）的外部栏渐隐/渐显保持不变。

版本 4.0.8（40008）。日志关键字：`open: bar already hidden -> keep alpha 0 (no fade)`、
`RESTORE deferred: newer transition keeps bar hidden`、`REAL reparent: no alpha animation`、
`reparent visible loop started`、`outside bar fade-in finished, real bar restored`。

## 十二、v4.0.9：渐隐/渐显改用 16ms 逐帧重写循环（修复“代码跑了但看不到渐变”）

用户报告（hbf_report(1).txt）：软重启已修好、闪得没那么明显，但“渐显又没了”。
日志显示 fade-in 代码确实执行了（`fade 0.0->1.0 200ms` → `outside bar fade-in finished`），
但用户看不到渐变。判断为：fadeSurface 是 20ms 稀疏写入 WM pending transaction，
在过渡收尾阶段会被 WM 自己的收尾写入覆盖，导致 alpha 一直是 1（瞬间显示），渐变不可见。

v4.0.9 改动：
1. 增加 `startExternalFadeOutLoop` / `startExternalFadeInLoop`：16ms 逐帧循环，
   每帧把 `show + alpha + position + layer` 写进 WM pending transaction 并 `scheduleAnimationLocked()`，
   让我们的写入每帧都是最新值，渐变真正可见。
2. 渐显（退出收尾）：先在 64ms 内保持 alpha=0（避开 WM 过渡收尾的 alpha 写入），
   然后 200ms 0→1 淡入，结束后再写一次 alpha=1。
3. 渐隐（打开）：200ms 1→0，之后继续每帧写 alpha=0 直到过渡结束（替代原来的隐藏循环）。
4. 两个循环都注册到 FADE_TASKS：新过渡 attach 时 `cancelFade(statusSurface)` 会立即取消它们，
   不会和下一段动画打架（避免之前手势来回的闪）。
5. 行为不变：软重启修复（无额外镜像层）、reparent 实验开关修复均保留。
6. 版本 4.0.9（40009）。日志关键字：`outside bar fade-out loop started`、
   `outside bar fade-in loop started guard=64 fade=200`、`outside bar fade-in loop done, real bar restored`。

## 十三、v4.1.0：下线 reparent 实验模式 + 手势后不再触发渐显（修闪）

用户反馈：v4.0.9 后“滑动小白条又闪”；且“真实状态栏跟随（实验）”开启时状态栏渐隐消失、关闭后也不恢复。

决策与修复：
1. **下线 reparent 实验模式**：
   - App 首页移除「真实状态栏跟随（实验）」开关；
   - hook 内 `reparentOn` 强制 false（Settings 里残留 hbf_sb_reparent=1 也无效，只打一行日志）。
   - 原因：该模式让真栏同时被 WM 管理，和 alpha 渐隐/渐显逻辑天然冲突（开启后渐隐消失），
     且切换过程中会残留状态（关闭后不恢复），收益不足以抵消风险。
2. **手势后不触发渐显**：`onRestore` 中若 `System.currentTimeMillis() - sLastGestureMs < 350`，
   说明是“滑上去又滑回来”这类手势刚结束，外部栏直接硬恢复、不跑渐显循环，
   避免渐变循环和回退手势画面打架（那一下闪）。
3. 其余保持 v4.0.9：16ms 逐帧渐隐/渐显循环、软重启修复（无额外镜像层）均保留。
4. 版本 4.1.0（versionCode 40100，注意 40100 比 40009 大，可直接覆盖升级）。

重启后 system_server 内存里的旧状态（含可能残留的 reparent 状态）会全部清除。
日志关键字：`SB_REPARENT setting is on, but feature is disabled in v4.1.0`（若 Settings 残留）、
`outside bar fade-out loop started`、`outside bar fade-in loop started guard=64 fade=200`。

## 十四、v4.1.1：修“上滑再返回状态栏闪一下”

用户反馈（v4.1.0，hbf_report(2).txt）：小白条上滑再返回，状态栏仍闪一下。

日志分析：
- 关闭动画开始时真栏是 **瞬间 alpha=0**（hideOutsideByAlphaTx），如果复制体在该帧有一点错位/延迟，
  顶部就是一帧空白 → 看起来“闪”。
- v4.1.0 为“手势刚结束”加的特判（<350ms 直接硬恢复真栏）会在过渡收尾时**瞬间**把
  alpha 从 0 跳到 1（日志表现为 RESTORE t0 后紧跟 RESTORE t1 bar queued alpha=1），
  这个瞬跳本身也像闪。

v4.1.1 修复：
1. 退出动画开始时不再瞬间置 0，而是真栏先保持可见、复制体挂上后做 **120ms 快速渐隐**，
   帧错位被渐变掩盖。
2. 删除“手势刚结束就硬恢复”的特判：所有关闭收尾统一走渐显（持有 alpha=0 64ms 躲开 WM 收尾写入，
   再 200ms 0→1 淡入），不再有 0→1 的瞬跳。
3. 打开应用仍保持 200ms 渐隐不变。
4. 版本 4.1.1（versionCode 40101）。

日志关键字：`exit: alpha fade-out then fade-in on finish`、`outside bar fade-out loop started 120ms`、
`outside bar fade-in loop started guard=64 fade=200`、`outside bar fade-in loop done`。

## 十五、v4.2.0：重新设计——真栏永不改 alpha，渐变全部做在“顶部副本”上

复盘所有版本的规律：
- 所有“闪”都出现在**对真栏 token 表面做 alpha 动画**的版本（v4.0.6~v4.1.1）；
- 唯一确认不闪的版本（v4.0.1 / v4.0.5）都是**把真栏移出屏幕 + 收尾硬恢复**。
→ 结论：真栏的 alpha 由 WM/SystemUI 自己管，我们每帧写 alpha 必然和它打架（表现为闪）。
v4.2.0 彻底换方案：

1. 真栏：永远用“移出屏幕(-10000,-10000)”隐藏（v4.0.1 验证不闪），收尾硬恢复；不再碰真栏 alpha。
2. 渐隐/渐显：全部做在一个专门的「顶部副本」上：
   - 只镜像**状态栏窗口内容**（WindowState surface，约 161px 高、状态栏大小），
     不是 token 容器（v4.0.3/4.0.4 的 headFade 镜像 token 容器 → 可能整屏尺寸，
     叠加后导致桌面图标半透明/软重启，这次从根源避免）。
   - 副本只创建一次、永不 release（避免反复创建/释放扰动 SurfaceFlinger），
     挂 display 根、层级 0x7ffffff0、位置=真栏 frame。
   - 打开应用：同一帧“真栏移出 + 副本 alpha=1 顶上”（视觉无跳变），随后副本 1→0 渐隐 200ms。
   - 退出收尾：隐藏跟随复制体，副本 0→1 渐显 200ms，完成后同一事务“真栏硬恢复 + 副本隐藏”。
3. 安全兜底：新过渡开始 abortBarFade 取消并隐藏副本；看门狗空闲时若副本还可见也会强制清理。
4. 版本 4.2.0（versionCode 40200）。

日志关键字：`bar fade copy created pos=…`、`bar copy fade-out loop started`、
`bar copy fade-in loop started guard=64 fade=200`、`bar copy fade-in done, real bar restored`、
`bar copy fade aborted (…)`。

## 十六、v4.0.4-noReparent（按用户要求：用回 v4.0.4，只删“真实状态栏跟随”）

用户明确要求：以 v4.0.4 为基准，“把该版本的真实状态栏跟随删掉，其他什么都不要动”。
因为没有保留 v4.0.4 的源码快照，本次**直接对原 APK（dist\HyperBarFollow-v4.0.4.apk）打补丁**，
这样能保证除删除项外“其他什么都不动”（不是重新编译源码）。

做法（apktool 3.0.3 反编译 → 改 smali → 重打包 → zipalign → 原签名证书重新签名）：
1. 删除首页「真实状态栏跟随（实验）」开关那一行（MSwitch 创建 + addSwitchRow + 监听类 MainActivity$9）。
2. `ModernHook.isSbReparentEnabled()` 方法体替换为 `return false` →
   真实栏 reparent 逻辑永远不会执行（即功能删除；相关死代码保留未动）。
3. versionCode 40004 → **40201**（否则无法覆盖安装更高版本；versionName 保持 4.0.4）。
4. 保留：META-INF/xposed 元数据、资源、图标、其余全部代码与原 v4.0.4 一致。

产物：dist\HyperBarFollow-v4.0.4-noReparent.apk
sha256: d6357b27ec20be0c7aad957bb43f844481611614f63fa2e436e67456159b2e5c
注意：v4.0.4 本身的外部栏渐变副本（headFade）逻辑原样保留，其已知风险（反复开关应用可能导致
桌面图标半透明/软重启）按用户要求未改动。

## 十七、v4.0.4-islandfix：修复“超级岛上出现复制状态栏”

基于 dist\HyperBarFollow-v4.0.4-noReparent.apk（= 原版 v4.0.4 删除真实栏跟随）继续做 smali 补丁：
versionCode 40202，versionName 4.0.4。

用户报的两个问题：
1. 应用退出进入小米超级岛时，状态栏复制条会跟到岛上；
2. 超级岛下拉变成小窗时，状态栏复制条会复制到小窗上。
两者本质相同：状态栏复制条被挂到“正在缩成/从超级岛展开”的任务窗口上，跟着窗口进入岛/小窗。

调查：用户提供的 `小米服务框架_7.5.99-C.apk` 实际是 split bundle（base.apk + split_*），
其 dex 中无 island/超级岛 相关字符串（岛很可能是 SystemUI/MiuiHome 实现），
因此改用**窗口几何识别**，在 hook 的 `isSuperIslandTransition()` 里增加判定：

- 新增 `isIslandLikeBounds(info)`：遍历 transition 的 changes，对 STANDARD task（activityType==1）
  取 `getStartAbsBounds()` / `getEndAbsBounds()`；只要任一矩形满足
  `0<width<800 && 0<height<600 && top<400`（1440x3200 屏幕下≈顶部小窗口/岛区域）→ 视为岛上过渡。
- `isSuperIslandTransition()` 开头调用它；命中则返回 true → 不挂状态栏复制条（也不做外部栏渐变），
  真实状态栏保持原样，避免复制条出现在岛/小窗上。
- 其他逻辑与 v4.0.4 完全一致（含其外部栏渐隐渐显 headFade 逻辑、跟随逻辑），未做其它改动。

产物：dist\HyperBarFollow-v4.0.4-islandfix.apk
sha256: a81f9b33b032f58ef8022b20f1e762ee8660093fe01c09f5276da806c1615e5b
若仍复现，需要看报告里是否有 `detected island-like bounds (collapse/small window)`：
有则该场景被识别但阈值/时机不对，没有则说明该过渡的 task bounds 不是小窗口，需要加 bounds 日志再分析。

## 十八、v4.0.5：修“状态栏完全不跟随”的误判（上版岛上识别过宽）+ 版本号 4.0.5

用户反馈（hbf_report(3).txt）：装了 islandfix（40202）后状态栏**完全不跟随**。
日志显示每次过渡都打印 `detected island-like bounds` → 说明几何判定误命中。

根因：`TransitionInfo.Change.getStartAbsBounds/getEndAbsBounds` 在某些 change 上返回**退化矩形**
（很小/近零尺寸），上一版只排除了 0 尺寸（width>0/height>0），导致所有过渡都被当成“岛上过渡”，
复制条一次都没挂上。

v4.0.5 修复：
1. `isIslandRect` 增加**最小尺寸 + 位置限制**：宽度 100..800、高度 40..600、top 0..300
   （不再命中近零尺寸的退化矩形；只有真正“屏幕顶部小窗口/岛”才会命中）。
2. 命中时打印实际数值：`island-like rect w=… h=… top=…`，方便下一次按真机数据微调阈值。
3. **版本号推进到 4.0.5**：APK versionName=4.0.5、versionCode=40205（保持可覆盖安装），
   App 内关于页/首页 chips 同步改为 v4.0.5 / 4.0.5 (40205)，hook 启动日志 `HBF BUILD v4.0.5 (40205) loaded`。
4. 其余仍是 v4.0.4-noReparent 的行为（真实栏跟随已删，未做其它功能改动）。

产物：dist\HyperBarFollow-v4.0.5.apk
sha256: a3abadf740a7372d1d0bf751a3ae8d5f1b60898dddfd79ab9c04bc30cf42ed90

## 十九、v4.0.6：修岛上识别的类型过滤写反（这才是“完全不跟随”的真凶）

用户报告（hbf_report(4).txt，15:47:16）显示：装的仍是 islandfix（40202）——日志里没有
`island-like rect w=…` 这行（40205 才加），且每次过渡都 `detected island-like bounds`。

复查 v4.0.4-islandfix（40202）新增的 `isIslandLikeBounds` smali，发现两个 bug：
1. **activityType 过滤写反**：`if-eq type, 1, :loop` → 跳过了 STANDARD(1) 任务，
   实际却去检查 HOME(2)/系统任务 change 的 bounds；
2. 40202 没有最小尺寸限制，退化矩形（≈0 尺寸）也命中。
两 bug 叠加 → 所有过渡都判定为“岛上过渡” → 复制条从不挂载 → 状态栏完全不跟随。

v4.0.5 已修 #2（最小 100x40、top<300，并打 `island-like rect w/h/top` 日志）；
v4.0.6 继续修 #1：`if-ne type, 1, :loop` → **只检查 STANDARD 应用任务的 start/end bounds**。
版本号 4.0.6（versionCode 40206，App 内显示与 hook BUILD 日志同步更新）。

产物：dist\HyperBarFollow-v4.0.6.apk
sha256: 341e5f7605c1c2c28386ea856b739923b2c03412743ad1ad37cd2e3b6e91cae5

## 二十、v4.0.7：整段删除岛上识别（回到能跟随的 v4.0.4-noReparent 逻辑）

用户反馈（无报告）：v4.0.6 后状态栏仍不跟随。复盘：v4.0.5/v4.0.6 的岛上识别即使改了类型过滤，
仍可能在普通过渡上误命中（并且手写 smali 也有运行时风险），导致复制条被跳过。

处理：**把 4.0.5/4.0.6 加的岛上识别整段删除**（isIslandLikeBounds / isIslandRect 两个方法 +
isSuperIslandTransition 里的入口调用），恢复到 v4.0.4-noReparent 的原始逻辑；
只更新版本号为 4.0.7（versionCode 40207，App 显示与 BUILD 日志同步）。

验证：把当前 smali 与 dist\HyperBarFollow-v4.0.4-noReparent.apk（用户确认能跟随的版本）反编译对比：
- 文件列表完全一致；
- ModernHook.smali 仅 versionCode/BUILD 日志字符串不同（19269 -> 19271 行，差 2 空行）；
- MainActivity.smali 仅版本字符串不同。
即 v4.0.7 的 hook 行为 = 那个能跟随的版本。

产物：dist\HyperBarFollow-v4.0.7.apk
sha256: bfb7c874b48a6199c3ff2a57e878fa0efc01806181ca09fcef29105b0c0a680a

下一步（岛上复制条）：不再用“拦截跟随”方式，改为只处理“顶部渐变副本 / 显示层”，
需要用户在 v4.0.7 上复现岛上复制那一刻的报告，确认当时是否有 external fade / head fade 在跑。

## 二十一、v4.0.8：把“外部栏渐变副本”在超级岛显示时关掉（只动渐变副本，不动跟随）

用户确认 v4.0.7 状态栏跟随已恢复；仍存在“状态栏复制到岛上/岛下拉小窗上”。

hbf_report(5).txt 分析：
- 每次打开应用（cover=true）日志出现 `fade 1.0->0.0 200ms` + `external bar fade-out 200ms`；
  返回时 `external bar fade-in 200ms`；这些是 v4.0.4 的“外部状态栏渐变副本”（headFade copy）。
- 该副本在 display 根最顶层（layer 0x7ffffff0）、位置正好覆盖状态栏区域；
  超级岛/岛下拉小窗也在顶部同一区域 → 副本显示时就会盖在岛/小窗上，
  即用户看到的“状态栏复制在岛上/小窗上”（不是跟随复制条本身）。

v4.0.8 修改（只这一处）：
1. 新增 `islandActive()`：`sNavDc.getDisplayPolicy().mDynamicIslandWindow`（DisplayPolicy 中
   标记超级岛窗口的字段）存在且 `isVisible()` 为 true → 判定“超级岛正在显示”。
2. `obtainHeadFadeCopy()` 开头调用之：岛显示时直接返回 null → 该次不做外部栏渐隐/渐显副本
   （startExternalFadeOut / restoreWithExternalFadeIn 均有 null 回退，会走硬恢复）。
3. 跟随复制条逻辑完全未改。
失败模式安全：误判为“岛可见”最多让那段时间外部栏渐隐渐显不生效；跟随不会消失。
日志关键字：`island window visible -> skip external bar fade copy`。

版本 4.0.8（versionCode 40208）。
产物：dist\HyperBarFollow-v4.0.8.apk
sha256: 47107f68b435ba844048b0fd16d9265ed98b61c7705494ad6f6fb4790a1c85a3

## 二十二、v4.0.9：用 MIUI 的 DynamicIslandService 判断超级岛是否在显示（再试一次，仍只动渐变副本）

hbf_report(6).txt：v4.0.8 后问题依旧，且日志里没有 `island window visible...` 行、external fade 仍照常执行
→ v4.0.8 用的 `DisplayPolicy.mDynamicIslandWindow` 在该 ROM 上没有作为“岛激活”信号（可能为 null/不更新），
或者报告来自旧版本（报告头此前不含版本号，无法区分）。

在 research\miui-services_smali 里找到 MIUI 超级岛的系统实现：
- `com.android.server.wm.DynamicIslandService`（binder 名 "dynamic_island"，`sInstance` 静态单例）；
- `mIslandApp` Map：**当前正在超级岛上显示的应用集合**（notifyIslandInfoAdd/Del 维护）；
- `TransitionImpl` / `WindowManagerServiceImpl` 会对岛上任务调用 `setElementTransitionForTask(Task)`。
这比 DisplayPolicy 字段可靠。

v4.0.9 修改：
1. `islandActive()` 改为：
   - 主判据：`DynamicIslandService.sInstance.mIslandApp` 非空 → 岛正在显示；
   - 回退：`DisplayPolicy.mDynamicIslandWindow.isVisible()`（v4.0.8 逻辑）；
   - 整个方法用 try/catch 包住，异常时返回 false（不会影响主流程）。
2. 岛显示时 `obtainHeadFadeCopy()` 返回 null → 本次不创建“外部栏渐变副本”（其位于最顶层、
   正好盖住顶部岛区域，是“复制到岛上”的最可能来源）。跟随逻辑未改。
3. 报告头部脚本加入 `app=4.0.9`，用于确认报告对应的 App 版本。
4. 版本 4.0.9（versionCode 40209）。

产物：dist\HyperBarFollow-v4.0.9.apk
sha256: 2b13a12915463ee3cbc6d318c5ed43c8e3b4e40cef366765675063a8b0623d4c
日志：`island active -> skip external bar fade copy`（出现=岛被识别）。

## 二十三、v4.1.0：修 islandActive 的类加载问题 + 增加 islandState 状态日志

hbf_report(7).txt：app=4.0.9 确认已安装，但日志没有 “island window visible.../island active...” 行，
external fade 仍照常 → 两条检测路径都返回 false。

分析：`Class.forName("com.android.server.wm.DynamicIslandService")` 用当前（模块）类加载器
在 system_server 里可能看不到 services 的类；本项目其它探测（如 WindowContainer）都是显式传
`Thread.currentThread().getContextClassLoader()`。v4.1.0 改为同样方式。

v4.1.0 修改：
1. `islandActive()`：
   - 用 `Class.forName(name, false, Thread.currentThread().getContextClassLoader())` 取
     `DynamicIslandService.sInstance.mIslandApp` 大小作为主判据（>0 表示有应用在岛上）；
   - 回退 `DisplayPolicy.mDynamicIslandWindow.isVisible()`；
   - 每次调用输出一行紧凑状态：`islandState ds=<size| -1> win=<0|1> active=<0|1>`
     （ds=-1 表示反射失败），便于报告定位；
   - 整个 DS 段用 try/catch 包住，异常时 ds=-1 并继续走 win 判据。
2. 仍只在“岛活跃”时跳过外部栏渐变副本；跟随逻辑未改。
3. 版本 4.1.0（versionCode 40210），报告头 app=4.1.0。

产物：dist\HyperBarFollow-v4.1.0.apk
sha256: ad7edab2ce26af96f44d8c2b66125633f03e59cf9510fe328a2125b2126ed6fa

## 二十四、v4.1.1：把“跟随情况”变成连续日志（解决进岛时无法点报告的问题）

用户反馈：进超级岛时点不到“生成报告”按钮，报告尾部覆盖不到岛上那一刻；岛复制问题仍在。

为此 v4.1.1 做三件事（只加日志/保留量，不改跟随逻辑）：
1. diag 写盘缓冲 0x4000(16KB) → **0xc000(48KB)**：日志历史约 3 倍；
2. 报告脚本：`tail -n 200` → **`tail -n 1200`**（主日志），systemui 日志 `tail -n 100` → 600；
3. 看门狗（每 1.5s）新增 `logFollowTick()`，持续记录：
   - `followTick copy=<0/1> hidden=<0/1> attached=<n> fades=<n>`：复制条可见性/真栏隐藏状态/进行中的过渡数；
   - 同时调用 `islandActive()` 输出 `islandState ds=<mIslandApp大小| -1> win=<0/1> active=<0/1>`：
     超级岛是否被识别、DynamicIslandService 反射是否成功、DisplayPolicy 岛窗口是否可见。
   两行合起来就是一段时间轴：即使无法在岛上点报告，事后打开 App 生成的报告也能看到岛上那几秒的完整状态。
4. 版本 4.1.1（versionCode 40211），报告头 app=4.1.1。

产物：dist\HyperBarFollow-v4.1.1.apk
sha256: d17bd24dfbf067d42339996ada218d2705540a45a2ab1d1147489850d10b7bdf

## 二十五、v4.1.2：定位到“盖岛上的是跟随复制条”，改为按任务 bounds 跳过该次跟随

hbf_report(8) 分析（重点在重启后的日志段）：
- 重启后 `HBF BUILD v4.1.1` 生效，每次 headFade 创建时 islandActive 都让 gate 生效
  （日志出现 `islandState ... active=1`，且重启后完全没有 `external bar fade-out/in` 行）
  → 外部栏渐变副本其实已被全部跳过；
- 但用户仍然看到“状态栏复制到超级岛上” → 说明元凶不是顶部渐变副本，而是
  **跟随复制条（STATUS BAR COPY）本身**：应用退出缩进超级岛时，复制条挂在 App 的任务窗口上，
  跟着窗口一起缩到岛上。

v4.1.2 修改（以 v4.1.1 APK 为干净基线重新打补丁）：
1. 移除 obtainHeadFadeCopy 里不可靠的 islandActive gate → 恢复 v4.0.4 的外部栏渐隐渐显。
2. 把判定放到过渡入口 `isTaskLevelTransition()`：遍历本次过渡所有带 TaskInfo 的 change，
   取 `getEndAbsBounds()` / `getStartAbsBounds()`，若任一矩形满足
   `宽 100~800、高 40~600、top 0~300`（顶部小矩形＝超级岛/岛下拉小窗）→ 返回 false，
   整次过渡不挂任何复制条，真实状态栏保持原位 → 覆盖“应用→岛”和“岛→小窗”两个场景。
3. 普通过渡（fullscreen/图标区 bounds）不受影响。
4. 日志：`island-like task change: skip follow for this transition`。
5. 版本 4.1.2（versionCode 40212）。

产物：dist\HyperBarFollow-v4.1.2.apk
sha256: 1f32a317923670b9add0fa3092606af94048760e0448558dc155c3d88cc2e77b

## 二十六、v4.1.3：修 v4.1.2 阈值判断写错导致“完全不跟随”

用户反馈 v4.1.2 状态栏完全不跟随。复盘 v4.1.2 新增的 `isIslandRect()`：最大尺寸判断写反了
（`if-ge width,800` 跳到了“继续判断”分支而不是“返回否”），结果 **全屏 bounds（1440 宽）也被当成岛上矩形**，
`isTaskLevelTransition()` 对所有过渡返回 false → 一次都不挂复制条 → 完全不跟随。

v4.1.3 修复（在干净基线上重写 isIslandRect）：
- 正确逻辑：宽 100~800、高 40~600、top 0~300 才算岛上矩形；全屏/分屏/图标区都不命中；
- 命中时打日志：`islandRect w=… h=… top=…`，便于后续按真机数据校准；
- 通过 dexdump 反查编译后的字节码逐条确认阈值比较方向正确后才出包；
- 版本 4.1.3（versionCode 40213）。

产物：dist\HyperBarFollow-v4.1.3.apk
sha256: 7d4b425233746c0d8106030ef27a086cd4d46d4b5285c6ae9583e87de043cbf3

## 二十七、v4.6.0：小窗 / 超级岛 → 状态栏整段不跟随（经用户批准解冻 Hook）

用户要求：应用挂小窗、上超级岛时状态栏不跟随。v4.0.4 原版只有两个粗判据
（`isSuperIslandTransition` 靠 leash 名字含 island/systemui、`isSystemUiOrIsland` 靠包名），
没有小窗判定，`inMultiWindowMode` 只写进 `sTargetMultiWindow` 用来改 reparent 分支，不会“不跟随”。

处理（用户明确选择 A：允许改 Hook，判定默认开）：
1. `onRecentsStart` 找到 target 后、`obtainCopy()` 之前插入判定，命中直接 `return`
   —— 不建复制体、不隐藏真栏、不挂小白条，整段过渡零改动（状态栏保持原位）。
2. 判定只看「本次过渡的目标任务」：
   - 小窗：`windowingModeOf(target)` = FREEFORM(4) / PINNED(2) / MULTI_WINDOW(5)；
     分屏(3) 不算，保持原行为。
   - 超级岛：`DynamicIslandService.sInstance.mIslandApp` 里出现 target 包名
     （`staticField` 读静态单例，`Thread.currentThread().getContextClassLoader()` 加载系统类）。
3. 不做「leash 名字含 island」「岛窗口可见」「过渡包含岛」这类宽泛过滤（v4.0.9~v4.5.0 的教训：
   会误伤普通过渡 → 完全不跟随）。
4. 开关 `hbf_opt_skip_island`（Settings.Global 优先，`/data/adb/barfollow/skip_island.disabled`
   存在=关闭），**默认开**；界面「功能」页第 4 行可关。反射失败一律返回 false，不会因此停止跟随。
5. 日志：每次任务级过渡一行 `skipGate mode=<m> pkg=<pkg> island=<0/1>`；命中额外打
   `skip follow: floating window mode=…` / `skip follow: app on super island pkg=…`。
6. 构建：`classes.dex` 由 `_hook460\src` 用 ecj+d8 重新编译（74,872 B，不再含旧控制台类）；
   `classes2.dex` 为新界面（含开关）。版本 4.6.0（versionCode 40600）。

产物：dist\HyperBarFollow-v4.6.0.apk
sha256: 719615ce97b3ef7e7cb458a5f4cb80177e7fcd4cc7d5ec1b67e51987144cdb22

待真机确认：进岛那一刻 `mIslandApp` 是否已更新；若进岛过渡没被拦住（日志无 skip follow），
下一步在 change 的 `getEndAbsBounds()` 上加“顶部小矩形”判据（v4.1.3 已修正过阈值方向的那套）。

### 真机反馈（v4.6.0 报告，2026-12-12 16:59）

用户：上超级岛、挂小窗时状态栏仍跟随。报告 `hbf_report.txt` 显示门是活的（有 `skipGate` 行），
但暴露出两个问题：

1. **`island probe failed: ClassNotFoundException: com.android.server.wm.DynamicIslandService`**
   —— `onRecentsStart` 的执行线程 context CL 看不到 services 类（只有 1 次侥幸成功，
   打出 `island active size=1 target=com.tencent.mm no hit`）。必须用 `SERVICES_CL`。
2. **进小窗/上岛不是一次过渡就结束**：日志里 16:59:45.219 那次 `windowingMode=5` 被正确跳过，
   2.8 秒后又来一次 `changes=[{mode=4,type=1}]`，target 的 windowingMode 已是 1（全屏），
   于是照旧 `STATUS BAR COPY attached` → 用户看到的“跟随”就是这一次。
   上岛同理：`changes=[{mode=1,type=1},{mode=2,type=1}]`，target=微信、windowingMode=1，
   走了 `app switch: hide outside bar` → 复制条跟着窗口缩进岛。
   **结论：过渡开始时的 windowingMode 不可靠，几何（落点 bounds）才可靠。**

## 二十八、v4.6.1：改几何判据 + SERVICES_CL

1. `islandHostsPackage` 改用 `SERVICES_CL`（system_server 的 ClassLoader）加载
   `DynamicIslandService`，取 `sInstance.mIslandApp`；失败回退线程 CL。
2. 新增 `transitionEndsFloating(info)`：扫描本次过渡所有带 TaskInfo 的 change，
   取 `getEndAbsBounds()`，满足任一即判为小窗/岛：
   - `w <= 屏幕宽*0.90 && h <= 屏幕高*0.85`（小窗矩形）
   - `top <= 屏幕高*0.10 && h <= 屏幕高*0.55`（贴顶岛条）
   分屏（宽半屏、高全屏）两条件都不命中，保持原跟随行为。
3. 新增 `rectIsFloating(target.getBounds())`：目标任务自身落点 bounds 也做同样判定。
4. 判据顺序：windowingMode(4/2/5) → mIslandApp 命中 → 过渡落点 → 任务 bounds，
   任一命中即整段不跟随。
5. 日志：`rect[end] WxH@T screen=WxH small=… topStrip=…`、`skipGate pass mode=… pkg=…`，
   下次报告可据此校准阈值。
6. `HBF BUILD v4.6.1 (40601) loaded`（v4.6.0 忘了改这行，报告里一直显示 v4.0.4）。
7. 版本 4.6.1（versionCode 40601）。

产物：dist\HyperBarFollow-v4.6.1.apk
sha256: 37bd075e61f6ebf06ffd8eba5dd53f1ab25f30dc66f10bf119bba45ce43737d9

## 二十九、v4.6.2：按「方向」修正岛判据（用户澄清：上岛不一定在退出方向）

用户澄清：「上岛的时候是退出不上岛，然后打开时可以上岛」——即 **上岛可以发生在打开方向**，
之前只按「退出方向 + 岛」设计会漏。因此改为方向无关、只认「集合命中」：

1. 岛判据改为 `islandHostsPackage(target包名) || islandHostsAnyTask(info)`：
   扫描本次过渡所有 Task change，用 `TaskInfo.topActivity/baseActivity/origActivity` 取包名，
   任一包名出现在 `DynamicIslandService.mIslandApp` → 整段不跟随。
   这样「岛上挂着音乐 + 用户打开/关闭别的应用」不会误跳过（音乐包名不在本次过渡里）。
2. 方向只用于日志（`skipGate pass mode=… navAttached=…`，命中时
   `skip follow: app on super island pkg=… navAttached=…`），便于下次报告区分方向。
3. 岛探针日志升级：`island busy size=N keys=<mIslandApp 全部 key>`，
   下次能直接看到岛里到底记的是包名还是 ComponentName/uid。
4. 保留 4.6.1 的几何判据（过渡落点 end bounds、目标任务 bounds）与小窗 windowingMode 判据。
5. `HBF BUILD v4.6.2 (40602)`；versionCode 40602。

产物：dist\HyperBarFollow-v4.6.2.apk
sha256: cc5b23cdeda741de362377b2571f9d8d19a6baa975e1fe6e5532d482cd824ba4

## 三十、v4.7.0：手势按住/最近任务隐藏状态栏（修上滑再下滑闪一下）+ 原生双状态栏开关

用户反馈（2026-12-19，OS4.0.3.0）：
1. 应用内拖动小白条上滑再下滑，状态栏会闪一下；
2. 想让「上滑超过一定时间」和「最近任务页」都隐藏状态栏（像 HyperOS 4 新桌面的方案）；
3. 朋友 HyperStatus 项目（0.1.1-rc01）用「第二块状态栏窗口 StatusBar1 + 放开 MULTIS_STATUSBAR_ENABLED」
   恢复了澎湃 3 原生跟随，但状态栏内容还是红色占位符；用户要求：**不抄源码**，只借鉴方法修 bug；
   另加开关「恢复原生澎湃 3 的状态栏跟随」，副文案「可能会导致与其他状态栏模块不兼容」，关于页致谢 HyperStatus。

### 真机日志分析（/data/system/hbf_diag.log，OS4.0.3.0）

手势状态值来自 `BarFollowAnimationImpl.STATE_*`（services.jar dump 查得）：
`0=DEFAULT_TO_ELEMENT/TO_RECENTS 1=EXECUTE_TO_ELEMENT 3=CROSS_SAFE_AREA 6=TASK_SNAPSHOT
9=TO_CURRENT_APP 12=TOUCH_TRIGGER_GESTURE 13=RECENTS_CARD_TO_APP 14=WALLPAPER_BLUR_READY
15=TO_RECENTS_STACKED 16=OS4.0.3 新增取消态`

实测序列（10:25~10:50 多次）：
- 快速上滑回桌面：`6,12,14,3,1`（~80ms，1=EXECUTE_TO_ELEMENT）
- 上滑按住进最近任务：`6,12,14,3,0,15,(7|13)`（~270ms 到 15；15=TO_RECENTS_STACKED）
- **上滑再下滑取消**：`6,12,14,3,9` 或 `6,12,14,3,16`（~440-980ms）
- 慢速上滑回桌面：`6,12,14,3,…,3,1`（1~2s）

「闪一下」的成因：手势一开始就 attach 了复制体并隐藏真栏；取消时（state 9/16）系统再起一次
`modes=[{mode=6,type=1}]` 的 `recentsStart`（attach skip），随后旧过渡 `RESTORE → external fade-in 200ms`，
复制体被释放、真栏在 App 回流途中渐显 → 视觉上闪一下。
另外「最近任务页里状态栏还在」：进最近任务后旧过渡一直不收尾，复制体仍挂在 App 卡片上。

### v4.7.0 改动：手势隐藏 / 最近任务隐藏（原镜像方案）

1. 新增手势状态机（`onGestureState`）：
   - `6/12/14/3` 视为手势开始；若存在跟随过渡，**按住超过 260ms** → `triggerGestureHide`；
   - `15`（TO_RECENTS_STACKED）→ 最近任务模式，保持隐藏；
   - `9/1/13/16` → 收尾：等本次过渡 `onRestore` 恢复（550/800ms 定时兜底）。
2. `triggerGestureHide`：隐藏所有复制体（`ACTIVE_BY_DISPLAY` + 头渐隐副本），把真栏移到
   `(-10000,-10000)`，启动独立隐藏循环（16ms×2s 后降 100ms），不再受 `ATTACHED` 生命周期限制。
3. `onRestore` 新增前置分支 `handleHiddenRestore`：
   - 最近任务期间过渡收尾 → 保持隐藏（不渐显）；
   - 收尾态（回应用/回桌面/开应用）→ 走现有 `external fade-in` 恢复。
4. `onRecentsStart`：隐藏中且处于收尾 → 跳过本次挂载；隐藏中在最近任务内出现新过渡 → 先恢复再跟随。
5. 看门狗 / `restoreOutsideIfHidden` 在 `sHideForGesture` 期间不抢恢复；20s 超时兜底。
6. 隐藏与原生模式互斥：`hbf_native_follow` 生效且第二块栏就绪时不做手势隐藏（交给原生）。

### v4.7.0 改动：原生双状态栏跟随（开关 hbf_native_follow，默认关）

自己实现，未复制 HyperStatus 源码，只借鉴其方法（API 用法）：
1. SystemUI 进程（`onPackageReady pkg=com.android.systemui`，真机日志确认该回调有触发）：
   等 `ActivityThread.currentApplication()` 就绪 → hook `StatusBarWindowControllerImpl` 构造/方法拿实例 →
   `getBarLayoutParamsForRotation(i)` 复制 4 个旋转的成品 LP → 改 `type=2041`、`title="StatusBar1"`、
   `alpha=0`、加 not-touchable/not-focusable → 写回 `paramsForRotation` → `createWindowContext(display,2041)`
   → `WindowManager.addView(透明 View)` → 2s 后 `updateViewLayout(alpha=1)`；
2. system_server 侧：
   - hook `BarFollowAnimationUtils.MULTIS_STATUSBAR_ENABLED()`：开关开 → 返回 true；
   - hook `BarFollowAnimationImpl.getDisplayIdWithStatusIdBit(WindowState,int)`：display 0 → 返回 0（路由纠偏）；
   - `onRecentsStart`：开关开时 `nativeFollowTransition`——取 `MiuiStatusBarController` 的 `getAppTaskBar()`；
     首次 `updateStatusBar()` + `enableStatusBarVisibility(1)` + `appBar.show(false,true)` +
     `DisplayPolicy.updateSystemBarAttributes()`；把 Home 栏窗口表面镜像后 reparent 进第二块栏窗口表面
     （提供像素内容）；成功后直接 return，**不挂镜像复制体**（避免双栏）；第二块栏没建起来 → 自动回退镜像方案。
3. 开关默认关；切换后需重启（SystemUI 启动时才会建第二块窗口）。关于页致谢 HyperStatus（链接其 GitHub）。

### 产物

dist\HyperBarFollow-v4.7.0.apk
sha256: 8e98f91444466727083b7527856a07fcf76962b11a22e489c5ca9fe914be4c08
（Hook dex 96,836 B；界面 dex 69,192 B；versionCode 40700 / 4.7.0）

### 待真机验证（重启后）

- 镜像模式（开关关）：上滑再下滑 / 按住进最近任务 / 最近任务页 → 状态栏应隐藏不闪；
  看日志 `hide: status bar hidden for hold 260ms` / `hide: restored (…)`。
- 原生模式（开关开 + 重启）：看 SystemUI 日志 `native ui: StatusBar1 added` / `promoted`、
  主日志 `native: app bar prepared` / `native: content attached` / `native: transition -> ok`；
  若报 `no-app-bar`/`no-controller` 会自动回退镜像并在日志里打出原因。

## 三十一、v4.7.1：修「最近任务隐藏后回桌面不恢复」+ 渐显缩短 + 导航灰底按压改等比缩小

用户真机反馈（v4.7.0，OS4.0.3.0）：
1. 在任务后台（最近任务）隐藏状态栏后，**返回桌面时状态栏没显示回来**；
2. 应用退出到桌面后，状态栏**渐显太长**，缩短一点；
3. 底部导航栏灰色选中底按下去时是「上下缩小、左右拉长（1.25×）」，应改为**左右一起缩小**（等比缩小）。

### 问题 1 根因（日志证据）

HyperOS 4 新桌面把最近任务集成在桌面里：
- 从**桌面**上滑进最近任务：只发手势状态 `3,0,15`，**没有 Transition**、不经过 `handleLegacyRecentsStartBehavior`；
- 从最近任务**回桌面**：**既没有 Transition 也没有手势状态**（日志 11:13:56.618 `hide: status bar hidden for recents` 之后直到
  11:13:59.402 才出现下一次手势事件，中间无任何 `recentsStart`/`RESTORE`）。
v4.7.0 在这个场景把真栏移到了 `(-10000,-10000)`，回桌面后没有任何事件能触发 `onRestore` → 真栏一直留在屏幕外。

### v4.7.1 修法

`triggerGestureHide()` 判定：`copiesOnly = ATTACHED.isEmpty() && !sOutsideHidden`
（没有任何跟随过渡在跑 → 隐藏是在桌面/最近任务里触发的，真栏本来就归系统管）。
- copiesOnly：只隐藏我们的复制体，**不动真栏**（新桌面自己会隐藏/恢复状态栏）；隐藏循环不再写真栏位置；
  `restoreAfterGestureHide` 只清状态、不写回真栏。日志：`hide: ... copiesOnly=true` / `hide: restored (..., copies-only)`。
- 从应用上滑进最近任务（有跟随过渡）：仍沿用 v4.7.0 的「移真栏 + 过渡收尾恢复」逻辑（回桌面/开应用都有 Transition 可触发恢复）。
- 其它：`triggerGestureHide` 增加 `hbf_enabled` 门禁；隐藏前若正在渐显先 `abortExternalFadeIn` 收尾。

> 待验证：若实测「从桌面进最近任务」时状态栏还在（说明新桌面并没有自己隐藏真栏），
> 需要改回「移真栏」，并补焦点/窗口轮询来识别「回桌面」；v4.7.1 先按新桌面原生行为处理。

### 问题 2：渐显时长

`SB_FADE_IN_MS` 200ms → **120ms**（`restoreWithExternalFadeIn` 的 0→1 渐显；打开应用时的渐隐仍为 200ms）。

### 问题 3：导航栏灰底按压观感

`NavBar` 原逻辑：`ACTION_DOWN` 把指示器宽度拉到 `restWidth * 1.25`，`onDraw` 又按 `pressedAmount` 把宽高各缩 8%
→ 实际效果是「上下压扁 + 左右拉长」。v4.7.1 改为：按下时宽度保持 `restWidth`（只随按下移动到按下的 tab），
宽高都由 `pressedAmount` 统一缩 8% → 等比缩小；松手回弹。拖动拉伸（上限 1.5×）保持不变。

### 产物

dist\HyperBarFollow-v4.7.1.apk
sha256: 9849cb88374999e9532a7b9de6748a394618cd58ce2655985aecfbe2e288b760
（Hook dex 97,260 B；界面 dex 69,192 B；versionCode 40701 / 4.7.1）
