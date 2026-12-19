# HyperBarFollow v4.7.1

> **原作者：酷安 @l77333**。本仓库由 GitHub [@Yinqiu100102](https://github.com/Yinqiu100102) 协助整理和上传，
> 仅用于源码分享；项目版权归原作者所有。
>
> 在 **HyperOS 4（Android 17）** 上让系统**真实状态栏**、手势小白条跟随应用过渡动画的 **LSPosed 模块**，
> 附带一个 MiuiX 风格的控制台界面（classic Android View 自绘，无 Compose）。
> 当前源码对应装机版本 **v4.7.1（versionCode 40701）**。
>
> 源码结构与实现分析见 [ANALYSIS.md](ANALYSIS.md)。

## 下载安装

- [下载安装包 HyperBarFollow-v4.7.1.apk](https://github.com/Yinqiu100102/HyperBarFollow/releases/download/v4.7.1/HyperBarFollow-v4.7.1.apk)
- [查看 v4.7.1 Release](https://github.com/Yinqiu100102/HyperBarFollow/releases/tag/v4.7.1)

## 它做什么

系统在应用打开/切换/返回时不会有「状态栏跟着窗口走」的动画。这个模块在 `system_server` 里 hook
`Transition.handleLegacyRecentsStartBehavior()`，把状态栏窗口（和小白条）复制一份挂到正在动画的 App 窗口上，
同时把真实状态栏隐藏（WM pending transaction 里一起提交），过渡结束时再恢复——效果接近 HyperOS 官方给导航栏做的
BarFollowAnimation，只不过对象是状态栏。

**不是**自绘假状态栏：跟随的是真实 `SurfaceControl`（`mirrorSurface` 复制体），能跟着系统过渡动画一起缩放/位移/淡出。

## 版本要点（v4.7.1）

| 项 | 说明 |
|---|---|
| `classes.dex` | Hook，包名 `com.hbf.hook`，入口 `com.hbf.hook.ModernHook`（libxposed API 102），约 97 KB |
| `classes2.dex` | 界面，包名 `com.hbf.hyperui`，唯一启动页 `com.hbf.hyperui.MainActivity`，约 69 KB |
| 模块元数据 | `META-INF/xposed/{module.prop,scope.list,java_init.list}` |
| 作用域 | `system`、`com.android.systemui` |
| minSdk / targetSdk | 31 / 35 |

> ⚠️ **v4.6.0 起 Hook 不再是 v4.0.4 的字节一致副本**（为了小窗/超级岛跳过、手势隐藏、原生跟随开关）；
> 跟随主流程（复制状态栏、隐藏真栏、恢复）仍按 v4.0.4 的行为，只在入口加判定。
> 想回退到「跟随逻辑 = v4.0.4 原版」的版本，用 `base/HyperBarFollow-v4.0.4-noReparent.apk`
> 里的 `classes.dex` 直接替换即可（sha256 `d8467f802a68d11edc3ee137c91dc892ac021af4506c85783c441e9401913b3e`）。

## 功能

- **状态栏跟随**：打开应用（覆盖在应用上）、返回桌面（渐显收尾，120ms）、左右切换应用；
- **小白条跟随**：内置替代 KSU 的 RRO 覆盖层（hook `shouldAttachNavBarToAppTransition`）；
- **小窗 / 超级岛不跟随**：应用挂小窗、上超级岛时状态栏保持原位（`windowingMode` 4/2/5 + 过渡落点几何 +
  `DynamicIslandService.mIslandApp` 集合命中，任一命中整段不跟随，可开关）；
- **手势按住 / 最近任务隐藏状态栏**：小白条上滑按住超过 260ms 或进入最近任务页时隐藏状态栏
  （解决「上滑再下滑状态栏闪一下」，并让最近任务页不显示状态栏）；从桌面进的最近任务只隐藏复制体、
  真栏交还新桌面自己隐藏/恢复；
- **原生澎湃 3 双状态栏跟随（实验，开关 `hbf_native_follow`，默认关）**：SystemUI 建第二块状态栏窗口
  `StatusBar1`（type 2041）+ 放开 `MULTIS_STATUSBAR_ENABLED` + Home 栏镜像作内容 + 路由纠偏；
  第二块栏未就绪自动回退镜像方案。**可能与其它状态栏模块冲突，切换后需重启**；
- 控制台界面（4 个分页）：首页（三个跟随开关 + 生成报告日志）、
  功能（状态栏 4 开关 + 原生跟随）、主题（跟随系统/浅色/深色、悬浮导航栏、背景模糊）、
  关于（版本/开发者/反馈与建议/致谢：HyperStatus、LSPosed、MiuiX、libxposed）。

## 目录结构

```
ui/src/com/hbf/hyperui/*.java     界面全部源码（12 个类，classic View 自绘）
hook/src/com/hbf/hook/ModernHook.java   Hook 源码（= v4.7.1，实际编译入口）
hook/baseline-v4.0.4/ModernHook.java    v4.0.4 原版 Hook（对比/回滚用）
hook/apistub/io/github/libxposed/api/*  libxposed API 102 的最小编译桩（运行时由 LSPosed 提供实现）
apk/                              apktool 已解码工程（清单 + 资源 + unknown/META-INF/xposed）
base/HyperBarFollow-v4.0.4-noReparent.apk  v4.0.4 原版 APK（回滚用 dex 来源）
dist/HyperBarFollow-v4.7.1.apk    本包对应的成品 APK
tools/build_hook.ps1              编译 Hook -> classes.dex
tools/build_ui.ps1                编译界面 -> classes2.dex
tools/merge_dex.py                base.apk + 两个 dex -> merged.apk
tools/build.ps1                   一条命令全流程（含 zipalign + 签名）
docs/                             构建说明、Hook 改造记录、OS4 跟随机制调研
```

## 构建

前置：**JDK 17**、**Android SDK**（`platforms/android-35/android.jar` + 任意 `build-tools`）、
**apktool 3.x**、**Python 3**、你自己的签名密钥。

```powershell
$env:JAVA_HOME    = "C:\Program Files\Java\jdk-17"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"

pwsh -File tools\build.ps1 -Version 4.7.1 `
  -ApktoolJar   C:\tools\apktool.jar `
  -FrameworkDir C:\tools\framework `
  -Keystore     C:\keys\hbf.pfx -KeyPass 你的口令
```

产物：`dist\HyperBarFollow-v4.7.1.apk`。更多细节见 `docs/BUILD.md`。

> 没有签名密钥时可以先只做前四步（`build/hook/classes.dex`、`build/ui/classes2.dex`、
> `build/base.apk`、`build/merged.apk`），签名交给 CI 或 `apksigner` 手动完成。

## 安装

1. 装上 APK，在 **LSPosed** 里启用本模块，作用域勾选 **系统框架（system）** 与 **com.android.systemui**；
2. **重启手机**（Hook 跑在 system_server，不重启不生效）；
3. 打开 App，首页三个开关默认开启；改动开关不需要重启（下一次过渡即生效），
   但 **「恢复原生澎湃 3 的状态栏跟随」切换后需要重启**（第二块状态栏窗口在 SystemUI 启动时创建）。

设置项与标记文件：

| 开关 | Settings.Global | 标记文件 |
|---|---|---|
| 状态栏跟随（总开关） | `hbf_enabled` | `/data/adb/barfollow/hook.disabled`（存在=关） |
| 切换时隐藏状态栏 | `hbf_opt_switch_hide` | `/data/adb/barfollow/opt_switch_hide`（存在=关） |
| 返回时隐藏状态栏 | `hbf_opt_exit_hide` | `/data/adb/barfollow/opt_exit_hide`（存在=关） |
| 打开时覆盖状态栏 | `hbf_opt_open_cover` | `/data/adb/barfollow/opt_open_cover`（存在=关） |
| 小白条跟随 | `hbf_nav_follow` | `/data/adb/barfollow/opt_nav_follow`（存在=关） |
| 小白条渐隐跟随 | `hbf_nav_anim` | `/data/adb/barfollow/opt_nav_anim`（存在=关） |
| 小窗/超级岛时不跟随 | `hbf_opt_skip_island` | `/data/adb/barfollow/skip_island.disabled`（存在=关） |
| 恢复原生澎湃 3 的状态栏跟随 | `hbf_native_follow` | `/data/adb/barfollow/native_follow`（存在=开，默认关） |

## 日志与反馈

- Hook 日志：`/data/system/hbf_diag.log`（需 root）；SystemUI 侧：`/data/user_de/0/com.android.systemui/files/hbf_diag.log`
- 首页「生成报告日志」→ `/sdcard/hbf_report.txt`（打包 settings、标记文件、两处日志尾部）
- 关键行：`HBF BUILD v4.7.1 (40701) loaded`、`hooks installed`、`attach skip: …`、
  `skipGate pass mode=… pkg=… navAttached=…`、`skip follow: …`、`rect[end] …`、
  `hide: status bar hidden for … copiesOnly=…`、`hide: restored (…)`、`native: …`、`native ui: …`

## 已知限制

- 只针对 **HyperOS 4 / Android 17** 的 `services.jar` 结构编写，其它 ROM/版本不保证；
- 状态栏复制体依赖 `SurfaceControl.mirrorSurface` 与 WM 私有字段（大量反射），系统小版本更新可能失效；
- 「小窗/超级岛不跟随」与「手势按住 / 最近任务隐藏」基于 `windowingMode`、过渡落点 bounds、
  `DynamicIslandService.mIslandApp` 与 `BarFollowAnimationImpl.STATE_*` 手势状态，仍可能有漏判/误判，可用界面开关关闭；
- 「原生澎湃 3 双状态栏跟随」为实验功能：依赖 SystemUI 侧自建 `StatusBar1` 窗口，未在全部机型验证；
- 界面只用原生 View 自绘，未做横屏/平板适配。

## 许可证

本项目采用 [MIT License](LICENSE) 开源，版权归原作者 l77333 所有。

## 致谢

- **HyperStatus**（<https://github.com/Yinqiu100102/HyperStatus>）—— 「原生澎湃 3 双状态栏跟随」与
  「最近任务不跟随」的方法借鉴（第二块状态栏窗口 `StatusBar1`、`MULTIS_STATUSBAR_ENABLED` 门控、
  Home 栏镜像作内容、`mRecentsDisplayId`）；未复制其源码，按本模块架构重写；关于页亦以致谢。
- [LSPosed](https://github.com/LSPosed/LSPosed) —— libxposed API 与加载框架
- [MiuiX (compose-miuix-ui)](https://github.com/compose-miuix-ui/miuix) —— 界面设计规范参考
- [libxposed](https://github.com/libxposed) —— API 与文档
