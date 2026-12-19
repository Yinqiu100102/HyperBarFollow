# hook/ 目录说明

```
src/com/hbf/hook/ModernHook.java     ← 实际编译入口（= v4.7.1，libxposed API 102，单文件 ~4900 行）
baseline-v4.0.4/ModernHook.java      ← v4.0.4 原版（v4.0.4~v4.5.3 用的那个字节一致 dex 的源码），对比/回滚用
apistub/io/github/libxposed/api/*    ← 三个最小编译桩（接口/抽象类声明，运行时由 LSPosed 提供真实实现）
```

构建时 `tools/build_hook.ps1` 会把 `src/` 与 `apistub/` 一起交给 `javac`（`--release 8`），
只把 `com/` 打进 jar 再 d8 成 `classes.dex`（**apistub 不能进 dex**，否则会和 LSPosed 注入的 API 撞类）。

v4.7.1 的 Hook 里除跟随主流程外还包含（详见 `../docs/HOOK-4.7.1.md`）：

- 小窗 / 超级岛跳过判定（windowingMode + 过渡落点几何 + `DynamicIslandService.mIslandApp` 集合）；
- 手势状态机（`BarFollowAnimationImpl.STATE_*`）：按住 >260ms / 最近任务页隐藏状态栏，
  从桌面进的最近任务只隐藏复制体（`copiesOnly`）；
- 原生双状态栏跟随（开关 `hbf_native_follow`）：SystemUI 侧 `StatusBar1` 窗口 + `MULTIS_STATUSBAR_ENABLED` 放开
  + Home 栏镜像内容 + 路由纠偏；未就绪回退镜像方案。

注意事项：

- **文件名必须叫 `ModernHook.java`**：`ModernHook` 是 public class，javac 要求文件名与类名一致。
  `baseline-v4.0.4/` 里的历史文件同理，想编译它需要先改名/复制。
- 本项目大量使用反射访问 `com.android.server.wm.*` 私有 API，**只对 HyperOS 4 / Android 17 的
  `services.jar` 结构有效**。换 ROM 或大版本升级后，先看 `/data/system/hbf_diag.log` 里的
  `attach skip: …`、`hide: …`、`native: …` 与 `… fail` 行，再决定改哪个反射点。
- `onPackageReady` 在 `com.android.systemui` 进程也会被调用（真机日志确认），原生双栏的
  SystemUI 侧窗口创建走这里；system_server 侧的 hook 在 `onSystemServerStarting` 里装。
- 改完 Hook 必须重启手机才生效；界面改动重开 App 即可。
