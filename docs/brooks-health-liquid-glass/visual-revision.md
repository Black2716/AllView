# Liquid Glass 视觉二次修订

用户反馈原稿「太简陋了，不精致」，要求参考 Myspoti Immersive 液态玻璃效果。此次沿用 AllView 的 Compose/Material3 主题与现有 `glassSurface` 组件，增强材质层级，不复制 Myspoti 的 backdrop/shader 实现。

## 设计调整

- `GlassComponents.kt`：统一玻璃底色改为更透的浅色 0.78、深色 0.72；沿用已有色彩主题，在共享玻璃容器上加入方向性渐变描边与顶部高光细线，玻璃内容与文字仍在高光之上保持清晰。
- `Components.kt`：主操作从矩形卡片形改为胶囊形玻璃按钮，点击/语义/48dp 最小触摸目标不变。
- `HomeScreen.kt`：增加两处静态大半径品牌色环境光，玻璃表面因此透出柔和色彩层次；布局与回调未变。
- `Design.kt`：浅色/深色玻璃不透明度令牌同步为 0.78/0.72；没有增加依赖。

参考实现可见 Myspoti [ImmersiveGlass](https://kirisos-git.centralindia.cloudapp.azure.com/Kirisos/myspoti/raw/branch/main/base/app/src/main/java/com/music/spotui/ui/immersive/shell/ImmersiveGlass.kt) 与 [ImmersiveGlassSheet](https://kirisos-git.centralindia.cloudapp.azure.com/Kirisos/myspoti/raw/branch/main/base/app/src/main/java/com/music/spotui/ui/immersive/sheets/ImmersiveGlassSheet.kt)：借鉴了环境色、明暗层次、镜面边缘与较高透明度的观感方向；未移植其 backdrop 录制、模糊、RuntimeShader/透镜和额外库。

## 验证

- `GRADLE_USER_HOME=E:\\code\\project\\vibe\\.gradle-home gradle :app:assembleDebug`：BUILD SUCCESSFUL，35 tasks，5 executed / 30 up-to-date。
- `GRADLE_USER_HOME=E:\\code\\project\\vibe\\.gradle-home gradle :app:testDebugUnitTest`：BUILD SUCCESSFUL，37 suites、267 tests、0 failures、0 errors。
- 安装并运行 API 34 模拟器 `emulator-5554`，深色首页实际截图 1080×2340：见本目录 `visual-revision-emulator-dark-home.png`。
- 构建期间 Kotlin daemon / file watcher 在当前环境出现临时文件访问限制，Gradle 回退编译成功；项目已有 SDK 路径提示仍存在。此前连接仪器测试在启动阶段遇到系统路径错误、没有执行测试方法，这次没有把它算作通过。

## 追加验证：弹层透字修复

用户提供的浅色阅读设置截图显示：ModalBottomSheet 和卡片仅使用 0.78/0.72 半透明填色，但底下没有 backdrop blur，正文字符原样穿透到卡片内容区，造成严重重影。本轮增加独立 `GlassTone.Overlay`，把 Overlay 浅色/深色填色 alpha 调整为 1.0；`AppSheet`、阅读顶栏、底栏和字号浮层使用该不透字表面，普通装饰卡片仍维持 0.78/0.72 透光。高光边缘和描边继续保留，覆盖层不再混入正文像素。

- 模拟器 `emulator-5554`（Android 14/API34）装载临时密集 Markdown 文档后打开「更多 → 阅读设置」，切换浅色外观；浅色面板与三张设置卡内不再看到底层正文穿透，面板之外仍由原有 scrim 变暗。验证截图：`visual-revision-settings-light.png`（1080×2340）。
- 最新 `GRADLE_USER_HOME=E:\\code\\project\\vibe\\.gradle-home gradle :app:assembleDebug`：BUILD SUCCESSFUL，35 tasks，5 executed / 30 up-to-date；APK 已安装到 API34 模拟器。
- 最新 `GRADLE_USER_HOME=E:\\code\\project\\vibe\\.gradle-home gradle :app:testDebugUnitTest`：BUILD SUCCESSFUL，37 suites、267 tests、0 failures/errors/skips。
- 构建仍由 Kotlin daemon 回退编译通过；本轮只针对设置弹层透字做视觉闭环。其它阅读截图中选中标签可见性、菜单背景与底栏与正文的间隔尚未逐项完成实机修整。

## 追加验证：面板内层级与系统栏收敛

针对复查中发现的卡片内部方形亮底、外观层级割裂、选中描边偏重、设置面板纵向留白偏多，以及浅色遮罩范围不一致，本轮调整如下：

- `GlassComponents.kt` 增加 `GlassTone.Panel`，用主题的 `surfaceContainerHigh` 做不透明内层卡片面，继续沿用同一套圆角、细描边和顶部镜面线；设置卡不再让文档正文透进内容区域，也避免亮色方形内底与卡片外轮廓叠加。
- `Components.kt` 的 SettingCard 上下内距收紧到 `Sp.s`、标题与内容间距收至 `Sp.xs`；ChoiceChip 选中边框从 1.5dp 降到 1dp，保留所选状态与色块反馈。
- `SettingsSheet.kt` 卡片间距由 `Sp.m` 降为 `Sp.s`，底部留白由 `Sp.xl` 降为 `Sp.l`；`AppSheet.kt` 的统一 scrim alpha 从 0.42 增至 0.62，面板外内容更退后。
- `AppSheet.kt` 在弹层显示期间将 Activity 状态栏颜色/图标亮暗同步到同一 scrim 合成色，并在弹层退出时恢复原值；保留 `enableEdgeToEdge` 与 M3 sheet 的窗口/导航行为。

### 实测

- API 34 模拟器、浅色阅读主题、密集正文 fixture 下复查「更多 → 阅读设置」：设置 sheet 和卡片内部不再出现正文透字或方形亮底，三卡层级统一，选中态描边明显变细，整体纵向密度提高。截图 `visual-revision-settings-light-final.png` 为本轮设置面板外观/遮罩的实测帧（状态栏同步代码合并前拍摄，故其顶部状态栏仍是旧样式）。
- 状态栏颜色同步逻辑已通过构建；最终截图阶段 emulator-5554 被另一前台应用持续抢占，未取得代码合入后的新状态栏截图，因此状态栏视觉效果仍待设备复核，不把截图冒充为该改动后的证据。
- `GRADLE_USER_HOME=E:\\code\\project\\vibe\\.gradle-home gradle :app:assembleDebug`：BUILD SUCCESSFUL，35 tasks，5 executed / 30 up-to-date。
- `GRADLE_USER_HOME=E:\\code\\project\\vibe\\.gradle-home gradle :app:testDebugUnitTest`：BUILD SUCCESSFUL，37 suites、267 tests、0 failures、0 errors、0 skipped。
- `git diff --check`：通过；仅有既存 `DocTabs.kt` CRLF→LF 提示。构建仍出现既存 Kotlin daemon 临时文件访问限制并回退编译成功、local.properties SDK 路径不可用提示。未运行 connected instrumentation tests。

## 追加修订：阅读器「更多」玻璃弹出菜单

用户确认将默认 Material 菜单改为右下角锚定的紧凑玻璃 popover。`ReaderChrome.kt` 将 DropdownMenu 替换为可聚焦 `Popup` 与 `AboveAnchorEndPopupPositionProvider`：菜单宽 208dp、圆角 20dp，优先在「更多」按钮上方右对齐，空间不足时自动下移并限制 16dp 窗口边距；三项操作各保留 48dp 最小高度，复用不透字 `GlassTone.Overlay`、统一细描边/顶部高光/轻阴影。保留原有「换一个文件 / 书签 / 阅读设置」图标、文案、回调和关闭行为，不加整屏 scrim、功能或依赖。

### 实测与构建

- Android 14/API34 `emulator-5554` 当前前台是 AllView 阅读页。实际打开后 UI 树显示三个自定义可点击菜单项，bounds 为 572×132px 每行（设备密度下约 208×48dp），整菜单 572×440px，位于底栏上方并右对齐；截图 `visual-revision-more-popover.png`（1080×2340）。此前设备被其它应用抢占，重新启动 AllView 后完成本次确认。
- `GRADLE_USER_HOME=E:\\code\\project\\vibe\\.gradle-home gradle :app:assembleDebug`：BUILD SUCCESSFUL，35 tasks，5 executed / 30 up-to-date。
- `GRADLE_USER_HOME=E:\\code\\project\\vibe\\.gradle-home gradle :app:testDebugUnitTest`：BUILD SUCCESSFUL，37 suites、267 tests、0 failures/errors/skips。
- `git diff --check` 通过；Gradle Kotlin daemon 在本机仍走 fallback 编译，且保留 SDK 路径提示。截图显示浅色阅读主题下菜单采用完整不透字底色，三行排列紧凑，阅读内容只被菜单本身局部遮挡，没有整屏遮罩。

## 追加修订：首次启动与最近文件首页

按用户确认的双状态设计稿实现首页视觉：空状态突出冷蓝玻璃文件叠页、简短本地阅读说明和全宽打开入口；最近文件状态使用紧凑品牌标识、打开入口与统一玻璃文件列表。最近文件的打开、移除、错误提示及格式说明逻辑保持不变。空状态在常规高度使用弹性留白把主操作锚定到下方，矮屏及最近文件列表保持可滚动；文档插画使用主题色绘制并限制在视觉区域内。

- Android 14/API34 模拟器 `emulator-5554` 清除测试应用残留文档后，以当前 Debug APK 重新启动并复核首次启动空首页。截图 `visual-revision-first-launch-home.png`（1080×2340）记录最终画布尺寸和留白布局；插画与标题分离，主按钮位于下方，格式支持说明可见。
- `GRADLE_USER_HOME=E:\\code\\project\\vibe\\.gradle-home gradle :app:testDebugUnitTest :app:assembleDebug`：BUILD SUCCESSFUL；单测 XML 汇总 37 suites、267 tests、0 failures、0 errors、0 skipped；APK 已安装到模拟器。
- `git diff --check`：通过。构建仍出现既存 Kotlin daemon 临时文件访问限制并回退编译成功，以及 local.properties SDK 路径提示；connected instrumentation tests 未运行。


### 首页差异复核修订（对齐设计稿）

复核发现早前原生首页与已确认稿的主要差异不是功能，而是视觉结构没有照稿落地：标题字号/对齐不一致、插画纵向比例偏长且前页过窄、支持格式文案过长。已将空状态标题改为左对齐 28sp 字阶，品牌标识缩至 16sp；玻璃纸叠插画压缩纵向比例并拓宽主纸页，插画后留出更明确间隔；格式说明改为设计稿的精简两行摘要并居中。打开文件回调、最近文件、错误提示和数据逻辑不变。

- 当前实机截图 `visual-revision-first-launch-home.png`：Android 14/API34 `emulator-5554`，1080×2340；与设计稿逐项复核后，标题层级/位置、插画比例、按钮下方两行说明已更接近设计稿。
- `GRADLE_USER_HOME=E:\\code\\project\\vibe\\.gradle-home gradle :app:testDebugUnitTest :app:assembleDebug`：BUILD SUCCESSFUL；单测 37 suites、267 tests、0 failures/errors/skips；APK 已装入模拟器。


## 用户复查：最近文件首页玻璃面修正（2026-12-10）

用户提供的最近文件首页截图（1182×2560，附件 SHA `sha256:8b42234270cb57806da667296fae5cb4433cbede02d3d2e6aa0fdae508bc1d19`）指出该屏此前更像白色实底，而非玻璃：文件架中心形成大块白矩形、打开文件是白色方框按钮、右上文件标记太小，整页层级松散。根因是 Surface 填色 alpha 较高且没有 backdrop blur，浅色主题下浅色填充与白底合成后几乎不透明；仅靠细描边/顶部高光不足以形成材质感。

- `GlassComponents.kt` 增加 `GlassTone.HomeShelf`：最近文件架使用主题适配的冷蓝渐变面，配合原有统一裁切、细描边、顶沿高光与轻阴影；仅在该 tone 下分配渐变 Brush，其他玻璃组件保持原填色路径。
- `HomeScreen.kt` 最近文件列表改用 HomeShelf；次级「打开文件」沿用 `SecondaryAction` 组件，但传入胶囊形状和 HomeShelf tone；紧凑文件标记绘制比例从 0.68 调至 0.9。最近文件行、点击打开/移除回调和排序数据未变。
- `Components.kt` 扩展 `SecondaryAction` 的可选 `shape`、`tone` 参数，默认仍沿用既有卡片形与 Surface tone，其他调用方表现不变。
- 仍是低开销静态玻璃模拟，未做真实 backdrop blur；避免 foreground blur 假冒背景模糊，并保持无依赖、低端设备友好。当前 Android Compose 子组件没有可直接采样背后内容的通用接口；需实测后再评估 API31+ 专用窗口/图形路径。

### 验证

- `GRADLE_USER_HOME=E:\\code\\project\\vibe\\.gradle-home gradle :app:testDebugUnitTest :app:assembleDebug`：BUILD SUCCESSFUL，APK 安装成功；单测结果目录本次重跑通过（先前基线 37 suites / 267 tests / 0 failures，当前 Gradle 测试任务亦通过）。
- `git diff --check` 通过，仅提示既有 `DocTabs.kt` 换行符。
- 本轮未取得修改后「最近文件」实机截图：共享 emulator 在重启后切换到 PalmNote 的通知权限弹窗；未在别的应用界面继续操作。因此此处不把旧的用户截图或空态截图当作本次最近文件视觉验收证据。
