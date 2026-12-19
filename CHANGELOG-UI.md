# 界面（classes2.dex）变更记录

## 4.7.1
- 底部导航栏灰色选中底：按下时不再把宽度拉到 1.25×，改为宽高一起等比缩小 8%（原来观感是上下压扁、左右拉长）；
- 退出到桌面的状态栏渐显 200ms → 120ms；
- 修「最近任务隐藏后回桌面状态栏不恢复」：从桌面进的最近任务只隐藏复制体、不动真栏（真栏交还新桌面自己隐藏/恢复）；
- Hook 97,260 B；界面 69,192 B；versionCode 40701。

## 4.7.0
- 功能页新增「原生跟随」分区：开关 **恢复原生澎湃 3 的状态栏跟随**，副文案「可能会导致与其他状态栏模块不兼容」
  （`hbf_native_follow`，默认关，写入 Settings.Global + `/data/adb/barfollow/native_follow` 标记）；
- 关于页致谢新增 **HyperStatus**（状态栏跟随方案致谢，点击跳转 GitHub）；
- 报告日志 settings 段加入 `hbf_native_follow`；
- **Hook**：
  - 手势按住（>260ms）/ 最近任务页隐藏状态栏，修「应用内上滑再下滑闪一下」（用户方案）；
  - 原生双状态栏跟随开关：SystemUI 建 `StatusBar1`(type 2041) + 放开 `MULTIS_STATUSBAR_ENABLED` +
    Home 栏镜像作内容 + 路由纠偏；未就绪回退镜像方案。
- classes.dex 96,836 B；classes2.dex 69,192 B；versionCode 40700。

## 4.6.2
- 界面无改动；Hook 增加「岛内应用集合命中」判据：本次过渡涉及的任一任务包名出现在
  `DynamicIslandService.mIslandApp` → 整段不跟随（上岛方向无论退出还是打开都覆盖）；
  日志新增 `island busy size=… keys=…`、`skipGate pass mode=… navAttached=…`。

## 4.6.1
- 界面无改动（classes2.dex 与 4.6.0 相同）；Hook 判定改为几何判据 + `SERVICES_CL`，
  修 4.6.0 里「进小窗/上岛的后一次过渡仍跟随」和「mIslandApp 反射 ClassNotFound」两个问题。
- `HBF BUILD` 日志行改为 v4.6.1 (40601)。

## 4.6.0
- 功能页新增「小窗/超级岛时不跟随」开关（`hbf_opt_skip_island`，默认开）；
- 报告日志头部带 app 版本号，settings 段加入 `hbf_opt_skip_island`；
- **Hook 侧改动（经用户批准解冻）**：`onRecentsStart` 增加目标任务判定
  （windowingMode 4/2/5 或包名在 `DynamicIslandService.mIslandApp` 集合里 → 整段不跟随），
  日志 `skipGate mode=… pkg=… island=…`；classes.dex 不再与 v4.0.4 字节一致（74,872 B）。
  旧版 v4.5.3（原版 Hook）保留在 dist 供回滚。

## 4.5.3
- 关于页移除「项目仓库」行（GitHub · HyperBarFollow），保留「版本 / 开发者 / 反馈与建议 / 致谢」；
- 跟随 Hook 未改动：classes.dex 仍为 v4.0.4-noReparent 原版（sha256 d8467f80…13b3e）。

## 4.5.2
- 底部导航栏灰色底：拖拽拉伸上限限制为原宽度的 1.5 倍；长按保持 1.25 倍拉伸、松手回弹；
- 跟随 Hook 恢复为 v4.0.4-noReparent 原版 classes.dex（字节一致）；
- 移除界面里的超级岛实验过滤入口（v4.0.4 Hook 不支持）。

## 4.5.1
- 底部导航栏动画恢复 v4.4.7 行为：按下/长按 tab 时灰底弹性滑到按下的 tab（带拉伸），松手回弹；
  不再由页面滚动位置驱动。

## 4.5.0
- 修复除首页外页面空白（页面可见性 bug）；
- 修复跟随失效：移除过宽的岛过滤（岛窗口可见/过渡含岛 → 会误伤普通过渡），仅保留按应用匹配；
- 灰色底改为速度拉伸+回弹。

## 4.4.9
- 调整灰色底由分页位置驱动（后被 4.5.1 撤销）。

## 4.4.8
- 页面切换改为完整横向分页器（点击 tab 会依次滑过中间页；空白区域左右拖动翻页）。

## 4.4.7
- 旧控制台删除，新增「生成报告日志」；小白条渐隐跟随移到首页；
- 二级菜单按 MIUIX ListPopup 规范（200~288dp、右对齐锚点、行高 44dp、弹性展开动画）；
- 底部导航栏纯白、按压缩小、灰色底拉伸回弹；底部渐进遮罩改为从导航栏顶开始；顶部分界线修复。

## 4.4.3 ~ 4.4.6
- 主题模式菜单、悬浮导航栏/背景模糊、深色模式；底部导航栏纯白与按压效果；
- 关于页改为 版本/开发者(l77333)；移除多余三个点按钮。

## 4.3.0 ~ 4.3.5
- 全新 MiuiX 风格界面：底部 4 tab、卡片式设置、主题模式弹窗、深浅色；
- 通过 classes2.dex 注入到 v4.0.4 稳定版 APK 的方式发布。