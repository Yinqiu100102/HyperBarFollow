# MIUIX 设计参考

本工程界面按 MIUIX（compose-miuix-ui）规范手工实现，参考参数：

- 浅色：背景 `#FFFFFF`（本工程页面使用 `#F2F3F5` 更接近 HyperOS 文件管理器）、卡片 `surfaceContainer` 白、
  主色 `#3482FF`、未选中轨道 `#E6E6E6`；
- 深色：背景 `#000000`、卡片 `#242424`、主色 `#277AF7`、轨道 `#505050`；
- 字体：Title1 32sp、Title2 24sp、Headline1 17sp、Footnote1 13sp；
- 卡片圆角 16dp；开关轨道 49x28dp、圆点 20dp、行程 21dp；
- 底部导航（GlassNavigationBar）：最小高度 54dp、图标 25dp、标签 11sp、胶囊 50% 圆角；
- 顶部（GlassTopAppBar）：水平 12dp、按钮 44dp、渐进模糊半径 32dp / 渐变 48dp；
- 二级菜单（ListPopup/SuperDialog）：宽 200~288dp、右对齐锚点、行高约 44dp、
  展开弹簧 damping 0.82 / stiffness 362.5、淡入 200ms、遮罩 300ms。

MIUIX 0.9.5-rc06 源码解压在工作区的 `_miuix/miuix-0.9.5-rc06` 目录。

本工程是 classic Android View 实现（不用 Compose），效果为近似实现：
- 顶部/底部渐进遮罩用白色 LinearGradient 绘制；
- 底部导航栏为纯白胶囊 + 渐变高光环 + 灰色指示器（无实时高斯模糊）。
