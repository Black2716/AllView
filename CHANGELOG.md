# 更新日志

版本号唯一来源是 `app/build.gradle.kts` 的 `versionName`。
每次发版：改 `versionCode` + `versionName` → 提交 → 打 `v<版本>` tag → 推送 tag。

## 1.4.2

修复 PPTX 阅读中常见的文字错位、重叠和图片缺失问题，并补齐真实样本回归验证。

- 支持更多文本继承、内边距、段距、换行和显式自动缩放规则。
- 修复图片裁切、翻转、旋转、透明度、描边、图片填充及母版/布局图片继承。
- 修复主题色、表格透明度、连接线、虚线和端点标记的常见渲染问题。
- 增加 PPTX 解析、Android WebView 像素绘制及真实样本回归测试。
- 修正 Markdown 目录跳转和长按书签在不同标题结构下的块索引偏差，并覆盖仅含标题文档的导航。
- PPTX 仍为有限支持：字体替代、SmartArt、EMF/WMF、复杂几何效果和复合双/三线不保证完全保真。

## 1.4.1

修复阅读器底栏触控目标实测高度不足的问题，并同步相关尺寸回归基线与设计规范。

- 阅读器底栏高度从 58dp 调整为 59dp，底部留白从 96dp 调整为 97dp。
- 同步 UI token 回归基线与设计规范中的对应尺寸记录。

## 1.4.0

围绕首页启动、阅读续读、适配性与视觉体验完成产品打磨，并补强回归保障。

### 产品体验

- 冷启动默认进入首页，同时继续支持显式选择文件并直接打开阅读
- 最近文件可重新打开，并恢复到已保存的阅读位置
- 首页适配不同屏幕尺寸与大字号，保持内容可读、操作可用
- 更新液态玻璃（liquid-glass）界面，并修复无障碍语义与触控目标尺寸问题
- 为旧版 `.doc` / `.ppt` / `.xls` 文件提供对应的新格式转换建议

### 回归保障与文档

- 增加 UI 令牌源码回归检查，防止新增裸样式值
- 更新产品文档，并在 Android 与 Release 工作流中加入 API 34 插桩测试

### 验证

- JVM 单元测试：276 项通过
- API 34 插桩测试：13 项通过
- Release APK 将由打 tag 触发的工作流构建；本节不记录未经验证的 APK 体积或性能数据

## 1.3.2

按 Brooks 健康评分（综合 92）修复五项代码质量问题，**功能与数据零变更**：格式支持、解析结果、存储键、applicationId 均与 1.3.1 一致。

### 测试完整性
- 22 处真实文档测试的静默跳过改为显式 Assume.assumeTrue，跳过不再隐形
- 新增 TestFixtures.kt 收敛重复 helper，SyntheticDocumentTest 在 @Before 合成 PPTX/PDF，保证真实解析路径每次必跑
- 新增 4 个 androidTest：SAF 打开文件、目录跳转后可见块校验、PDF 页渲染

### 结构重构
- 按关注点拆分 PdfAdapter / PptxSvg / MdRenderer，拆出 14 个均小于 300 行的文件；public 契约不变
- 抽出 format/DocParserRegistry 统一 DocFormat -> parser 路由，DocRepository 只保留 SAF IO 与元数据
- 静默兜底改为可观测：LoadedDoc.parseWarnings + 阅读界面「解析提示」一行

### 验证
- 单测 264 -> 267，全部通过（0 failures / 0 errors / 0 skipped）
- :app:testDebugUnitTest :app:assembleRelease 均 BUILD SUCCESSFUL

## 1.3.1

界面收尾与两处真实缺陷修复，**功能与数据零变更**（格式支持、解析结果、存储键、`applicationId` 均与 1.3.0 一致）。

### 修复

- **搜索命中片段不再重复**：`SearchHit` 的上下文窗口原先从块首取 60 字，同一段落里出现多次关键词时，
  列表里几行片段完全一样，看不出该点哪一条。现在窗口围绕每一处命中各取两侧 40 字
  （`contextOffset` / `contextClippedEnd` 记录真实位置），省略号只在真正被裁切的一侧出现。
- **单文档时章节名与状态栏时间重叠**：顶栏与正文原本没有为状态栏预留高度。
  现在 `ReaderScreen` 按 `reserveStatusBar` 计算 `topInset` 并加到 `contentPadding.top` 与 `TopBar` 上；
  多开时标签条已经吃过一次状态栏，传 `false` 避免双份留白。
- **首页底栏残留**：未打开文档时底下仍挂着目录/搜索/字号/更多四个图标，看起来可用其实无效。
  现在整组阅读器 chrome（顶栏、底栏、字号浮层）都由 `hasContent` 门控。

### 内务

- `MiIcons.Frame` 去掉从未使用的 `tint` 形参（Release 编译告警清零）
- 新增 `SearchSnippetTest`（6 条：窗口跟随每一处命中、两端省略号、块首不加前导省略号、空上下文、偏移与裁切标记、同块多处命中互不相同）
- 单测 258 → **264**，测试类 35 → **36**
- README 界面截图整章换成 1.3.1 实机拍摄的 16 张新图，替换 1.2.1 的旧截图

## 1.3.0

界面全面重塑，**功能与数据零变更**：格式支持、解析结果、交互路径、存储键、`applicationId` 全部与 1.2.1 一致。

设计约定与逐屏规范见 [docs/design-system.md](docs/design-system.md)。

### 设计系统

- 颜色、字阶、形状交给 `MaterialTheme`：新增 `AppTypography`（12 档）与 `AppShapes`，
  M3 组件的圆角与字阶和自绘组件统一（改造前是两套并存）
- 令牌补齐：`Radius.l`、`Type.heading`、`Elevation`、`Motion`、`Hairline`、`SheetListMaxHeight`，
  透明度收成 9 档语义令牌（`faint` / `disabled` / `selected` / `soft` / `decorative` / `hairline` / `progress` / `overlay` / `scrim`），
  组件里不再出现裸浮点数
- 纸张主题补齐：米黄与夜间两套现在覆盖 `primary` / `primaryContainer` / `outline` 系，
  深色模式不再在暖纸底上露出冷蓝
- 状态栏图标按背景亮度反色，修掉"浅色模式 + 夜间纸时图标看不见"

### 首页（新）

- `HomeScreen` 取代原空态页：品牌头 + 主操作 + 最近打开卡片列表 + 格式说明，整页可滚动
- 最近文件卡片带类型徽标（MD / PDF / PPT / XLS…）、格式名与相对时间，删除键 48dp
- 打开失败改为页内错误横幅（`errorContainer`），不再挤占主按钮位置

### 阅读器

- 进度线合并为一条：底栏顶部 2dp 轨道，带 `tween` 过渡；顶栏百分比与它同源
- `ReaderTopBarHeight` (56dp) / `BottomBarHeight` (52dp) / `ReaderBottomContentInset` (96dp) 三个常量统一各处的隐式契约
- 页首元信息新增格式名与字数（"PDF · 24 页" / "Markdown · 12,345 字"）
- 底栏活跃项加 `primaryContainer` 底色，字号浮层加 `A-` / `A+`（40dp）与当前值
- 加载态加文案（"正在解析文档"）

### 面板

- `AppSheet` 显式指定形状、容器色、遮罩透明度与拖拽条
- 四类面板统一结构：`SheetDragHandle` → `SheetHeader`（标题 + 计数 + 关闭）→ 内容
- 目录：行高 ≥ 48dp、当前项 `primaryContainer` 底 + "当前章节"语义、缩进改用令牌
- 搜索：命中片段关键词高亮（最多 20 处）、块号徽标、四类空态各有文案；输入框换成 `SearchField`
- 书签：卡片化、删除键 48dp 且带描述、左侧主色标记条
- 设置：三张 `SettingCard`（字号 / 外观 / 纸张），外观与纸张用带对勾的 `ChoiceChip`

### 标签条与浮层

- 标签高 30dp → 48dp，关闭键独立 48×48dp 命中区，激活态换 `primaryContainer`，加 `Role.Tab` 语义
- 幻灯片：留白与正文对齐、卡片改描边、页码做成胶囊
- PDF 全屏看图：顶部信息条 + 明确的关闭键

### 图标

- 自绘图标 6 → 20 个（`Back`/`Chevron`/`Check`/`Tune`/`Bookmark`/`File`/`Folder`/`Sun`/`Moon`/`Paper`/`FontMinus`/`FontPlus`/`Trash`/`Stack`/`SearchOff` 等），仍是 `Canvas` 直绘
- `IconAction` 把 `contentDescription` 变成必填参数

### 内务

- 测试 249 → **258**（新增 `DesignTokensTest`：令牌单调性、透明度区间、48dp 触摸目标、相对时间与字数文案、格式名覆盖）
- 新增 [docs/design-system.md](docs/design-system.md)

## 1.2.1

结构重构与 UI 缺陷修复，**对外行为零变更**：接口、配置键、输入输出、边界与异常行为全部与 1.2.0 一致。

### 结构（不改行为）

- `ReaderViewModel` 435 → 347 行：编解码、进度、偏好、会话 uri、错误文案、加载态映射各自独立成文件
- `ReaderScreen` 720 → 339 行：只留滚动编排，浮层与底栏拆到 `ReaderChrome`，空态拆到 `EmptyView`
- 4 处 `ModalBottomSheet` 样板收敛为 `AppSheet`；2 份测试用 `FakePrefs` 合并为一份
- 新增 44 条回归测试，钉住重构前行为；原有 198 条一条未改

### 修复（UI）

- 大图按屏幕宽度采样解码，4000×3000 照片不再整图入堆（原约 48 MB，滚动即可能 OOM）
- 标签关闭 ×、最近文件 ×、字号浮层 × 三处命中区放大到 48dp，并补 `contentDescription`
- 空态页支持滚动，横屏/分屏不再裁掉"最近打开"末尾条目
- 切换标签时目录高亮首帧即落在正确位置
- 底栏高度从三处硬编码收敛为 `BottomBarHeight` / `ReaderBottomContentInset`

### 内务

- 测试 242 → **249**（新增 7 条覆盖采样算法）
- 分析报告：[docs/refactor-report.md](docs/refactor-report.md)

## 1.2.0

PPTX 渲染链路与 PDF 解析重做。

### PPTX

- 表格：单元格按列宽折行（中文 1em / 英文 0.55em 估宽），长文本不再溢出到相邻单元格
- 公式：改为 OMML → LaTeX → 复用已有的 LaTeX 语法树渲染，替换原先手绘 SVG 的方案
- 数学字符按码点遍历：U+1D400 以上是代理对，逐 `Char` 读取只能拿到半个
- 新增柱状图渲染，识别 `graphicFrame` 里的 `c:chart` 引用
- 角标固定排在右上/右下，超长脚本缩字号而不是居中

### PDF

- 加载从 43 秒降到约 0.1 秒：去掉 `/Parent` 链里的全量正则、`estimatePages` 的重复全文转换、跨行非贪婪回溯
- 目录按 `/First` + `/Next` 树序遍历，修正三处结构误判：`/Dest` 在 `/Title` 之前、根对象需从 Catalog 取引用、对象号要跳过 generation 号
- 标题解码先撤销 PDF 转义再按 UTF-16BE 解，消除混排乱码
- 目录标题不再插入正文，改由 `outline` 单独承载
- 修正列表项与正文块的索引差一格（目录跳转、恢复进度、高亮三处）
- 同页多条目时高亮该页首个条目

### 其他

- 移除已被 `LatexSvg` 取代的 `OmmlRenderer.kt`
- 大体积测试样本移出版本控制（`sample/regress/*.pdf|docx|pptx`），本地保留即可，测试对缺失样本容错

## 1.1.0

- 多文件多开（标签页）与 SAF 回退
- UI 重做：纸张主题（纸白 / 米黄 / 夜间）、目录抽屉、搜索面板、字号浮层

## 1.0.0

- 首个版本：本地 Markdown 阅读器，支持标题、段落、列表、引用、代码块、表格、链接、图片
- 原生 LaTeX 公式（`$$…$$` 块级、`$…$` 行内）
- 目录、全文搜索、代码高亮、最近文件、外部打开
