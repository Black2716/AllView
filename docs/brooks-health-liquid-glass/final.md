# AllView Liquid Glass 重构 — Brooks Health 报告

## 评估范围与方法

评估范围为 AllView Android Kotlin/Jetpack Compose 项目，重点覆盖本次 UI 变更及其既有架构、测试、相关 bug 路径。项目仅包含 Gradle 模块 `:app`（`settings.gradle.kts`），未配置 `.brooks-lint.yaml`，采用 Brooks Health `balanced` 预设。完整诊断先检查模块/包依赖、变更范围、单元与 instrumentation 测试，再结合独立 UI 复核和实际构建结果；本报告不把未运行的设备测试当作通过。

## Brooks Health Dashboard

**Composite Score:** 99/100

| Dimension | Score | Deduction | Retained findings |
|-----------|-------|-----------|-------------------|
| Code Quality | 100/100 | 0 | None |
| Architecture | 100/100 | 0 | None |
| Tech Debt | 99/100 | 1 | DEBT-01 (R3, suggestion) |
| Test Quality | 98/100 | 2 | TEST-01 (T5, suggestion); TEST-02 (T5, suggestion) |

Preset: `balanced`.
Weighted sum: `25 × 100 + 30 × 100 + 25 × 99 + 20 × 98 = 9935`; retained weight: `100`.
Half-up rounding is applied once to `9935/100`.

## 证据概览

- **代码质量：** 当前变更限于 UI 层共用设计令牌、玻璃表面和既有 Compose 页面/控件。独立复核覆盖共享玻璃基础层、ReaderChrome、DocTabs、PDF overlay、SlideDeck、首页与 Sheet；已暴露的问题均已修复并在后续当前字节复核中验证。未发现业务/数据/导航逻辑变化或新增依赖。
- **架构：** 单一 Gradle 模块。包依赖方向为 `MainActivity → ui/data`、`ui → data/format/md`、`data → format/md`、`format → md`；未发现 `md → ui/data` 反向依赖或循环。架构边界保持稳定。
- **技术债：** 有一处局部文档契约不一致，见 `DEBT-01`。
- **测试：** 最新单元测试命令完成，37 个 XML suite 报告合计 267 项测试，0 失败/错误/跳过。Compose 可访问性语义与实际 clickable bounds 缺少直接 UI 回归断言，且书签创建到跳转路径未由现有测试端到端覆盖，见 `TEST-01/02`。四个 instrumentation 源文件存在，但 connected test runner 启动时因路径错误退出，未执行任何 instrumentation 方法。

### 依赖关系图

```mermaid
graph TD
  MainActivity --> UI
  MainActivity --> Data
  UI --> Data
  UI --> Format
  UI --> Markdown
  Data --> Format
  Data --> Markdown
  Format --> Markdown
```

## 发现与建议

### DEBT-01 — R3 Suggestion：格式回退注释与实现/测试不一致

- **Symptom：** 文件注释描述缺少扩展名与 MIME 时回退到 Markdown；实际代码和单元测试契约是返回 `UNSUPPORTED`。
- **Source：** `AllView/app/src/main/java/com/yg/moduread/format/DocFormat.kt:116-121`；`AllView/app/src/test/java/com/yg/moduread/DocFormatTest.kt:61-65`。这属于文档与可执行契约重复且漂移（Hunt & Thomas，《The Pragmatic Programmer》，DRY）。
- **Consequence：** 维护者会依据过期注释推断错误的格式选择行为，并可能在扩展格式匹配时改错分支。
- **Remedy：** 按当前实现与测试，将注释更新为“缺少扩展名和 MIME 时返回 UNSUPPORTED”；若产品确需 Markdown 回退，则反向调整实现与测试并明确契约。

### TEST-01 — T5 Suggestion：Compose 语义与触摸边界缺少直接回归测试

- **Symptom：** 设计令牌测试验证最小触摸尺寸常量为 48dp，但未查询实际 clickable 节点的大小、disabled 状态或 selected 语义。
- **Source：** `AllView/app/src/test/java/com/yg/moduread/DesignTokensTest.kt:71-74` 只验证 token；`AllView/app/src/androidTest/java/com/yg/moduread/TocJumpVisibleBlockTest.kt:33-69` 直接注入阅读位置跳转，并未断言 ReaderChrome 搜索禁用语义、BarIcon 实际 bounds 或目录 Role.Tab 的 selected 状态。此次审查曾发现搜索控件仍对辅助技术呈现可点击、目录 Tab 未标注当前 selected，以及 44dp 内层点击区；实现现已修复。按 Meszaros《xUnit Test Patterns》的测试契约原则，常量/状态测试未覆盖 Compose 组合节点的可观察行为。
- **Consequence：** 常量测试和状态逻辑测试仍可能全部通过，而触摸区或辅助技术语义回退；当前 267 项单元测试本身并不覆盖 Compose 节点契约。
- **Remedy：** 使用 Compose UI test 查询禁用搜索节点不可执行点击且带 disabled semantics，当前目录项带 selected，BarIcon clickable bounds 达到 48dp，并覆盖启用搜索回调。

### TEST-02 — T5 Suggestion：书签创建到定位的交互链未被端到端锁定

- **Symptom：** 书签单元测试覆盖存储/恢复；阅读器跳转测试直接设置跳转目标，没有走真实的长按文本、创建书签、从书签列表跳回内容的完整路径。
- **Source：** `AllView/app/src/test/java/com/yg/moduread/BookmarksTest.kt:56-121`；`AllView/app/src/androidTest/java/com/yg/moduread/TocJumpVisibleBlockTest.kt:33-69`。审查读取的实现链为 `MdTextRenderer → ReaderScreen → ReaderRoot/ViewModel.addBookmark → ReaderRoot/ViewModel.jumpToBookmark`，未发现当前静态 off-by-one 或失效链接。按 Freeman & Pryce《Growing Object-Oriented Software Guided by Tests》的端到端可观察行为原则，分开的存储测试与直接跳转测试没有验证组合工作流。
- **Consequence：** 手势到持久化再到章节/摘录恢复的映射若发生回归，单独的存储测试和直接跳转测试仍可能通过。
- **Remedy：** 增加一条 Compose/instrumentation 级交互测试，实际创建书签、从书签列表选择并断言恢复到预期摘录/位置。

## 改动文件与组件 API

| 文件 | 改动说明 |
|---|---|
| `AllView/app/src/main/java/com/yg/moduread/ui/GlassComponents.kt`（新增） | 定义唯一 `GlassTone` 与 `Modifier.glassSurface(...)` 表面实现，并以内部 `glassFillColor(...)` 统一 Material 3 Sheet 与玻璃面的颜色分支。 |
| `AllView/app/src/main/java/com/yg/moduread/ui/Design.kt` | 新增 `GlassTokens` 并沿用现有间距、圆角、字号、透明度、层级、动效和 48dp 触摸令牌。 |
| `AllView/app/src/main/java/com/yg/moduread/ui/Components.kt` | 将现有 `SettingCard`、主/次按钮等基础件扩展为共享玻璃风格，没有另建平行卡片/按钮体系。 |
| `AllView/app/src/main/java/com/yg/moduread/ui/AppSheet.kt` | 现有统一 Sheet 使用共享形状、Glass fill、内容对比色和拖拽手柄。 |
| `AllView/app/src/main/java/com/yg/moduread/ui/ReaderChrome.kt` | 顶/底栏、活动按钮、字号面板使用共享玻璃；Search disabled 同步禁用激活与无障碍状态；所有 BarIcon clickable 区域统一为48dp。 |
| `AllView/app/src/main/java/com/yg/moduread/ui/DocTabs.kt` | 标签栏与选中态使用共享材质，保留标签顺序、切换/关闭回调及 Role.Tab 语义。 |
| `AllView/app/src/main/java/com/yg/moduread/ui/PdfFullscreenOverlay.kt` | PDF 顶部控制 Chrome 使用共享玻璃，保留遮罩、位图、缩放和关闭逻辑。 |
| `AllView/app/src/main/java/com/yg/moduread/ui/SlideDeckView.kt` | 页码徽标使用共享玻璃，不改变幻灯片 WebView 与页面绘制。 |
| `AllView/app/src/main/java/com/yg/moduread/ui/HomeScreen.kt` | 最近文件卡片与格式支持提示复用玻璃表面。 |
| `AllView/app/src/main/java/com/yg/moduread/ui/BookmarkSheet.kt` | 书签行使用共享表面，不改数据与点击行为。 |
| `AllView/app/src/main/java/com/yg/moduread/ui/SearchSheet.kt` | 搜索命中行使用共享表面，不改搜索状态和回调。 |
| `AllView/app/src/main/java/com/yg/moduread/ui/TocSheet.kt` | 活动目录行采用共享表面并设置 `Role.Tab selected = active`，保留目录定位行为。 |

唯一可复用玻璃 API：

```kotlin
@Composable
fun Modifier.glassSurface(
    shape: RoundedCornerShape = Shapes.card,
    elevation: Dp = GlassTokens.surfaceElevation,
    tone: GlassTone = GlassTone.Surface
): Modifier

enum class GlassTone { Surface, Accent }
```

用法示例：`Modifier.glassSurface(shape = Shapes.card, elevation = GlassTokens.controlElevation)`；强调控件传 `tone = GlassTone.Accent`。Sheet 使用内部 `glassFillColor()` 与同一 Surface 令牌。该扩展按顺序应用 shadow、clip、主题色填充和细描边；不执行 backdrop blur。

## 改造与设计系统结果

本次实现使用 `Design.kt` 和现有 Material 3 主题，不新建平行组件体系。新增唯一玻璃材质入口 `GlassComponents.kt` 中的 `GlassTone`、`glassSurface(...)` 与内部 `glassFillColor(...)`；已有 `SettingCard`、`PrimaryAction`、`SecondaryAction`、`AppSheet` 和页面容器直接复用。

| 令牌 | 当前值 | 用途 |
|---|---:|---|
| 玻璃面填充 | light `.88` / dark `.84` | `surfaceContainerLow` 的主题着色透明面 |
| 强调填充 | `1.0` alpha | primary 色实填，避免浅色主按钮文字对比不足 |
| 细描边 alpha | light `.52` / dark `.26` | 发丝描边与边缘分层 |
| 边缘高光 alpha | light `.42` / dark `.12` | 玻璃轮廓的克制高光 |
| 模糊预留 | radius `16`；`blurMinApi=31`；核心开关 `false` | 不在当前渲染路径启用 backdrop blur 或离屏着色器 |
| 玻璃层级 | surface `2dp` / control `1dp` / sheet `8dp` | 卡片、控件、底部面板层级 |
| 通用层级 | flat `0dp` / card `1dp` / sheet `8dp` / overlay `12dp` | 既有组件 elevation token |
| 圆角 | small `6dp` / medium `12dp` / large `28dp` / pill `999dp` | chip、card、sheet、胶囊 |
| 间距 | `4, 8, 12, 16, 24, 32dp` | 4dp 栅格与现有留白体系 |
| 字阶 | `11, 12, 13, 14, 16, 20, 28sp` | label、caption、body、bodyLarge、title、heading、display |
| 动效 | `120 / 180 / 260ms` | fast / base / slow，沿用已有短动效档 |
| 触摸目标 | 最小 `48dp` | ReaderChrome 内所有 BarIcon clickable 节点一致使用该令牌 |

浅色强调色 `#2F6FEB` 与白色文字经修复后对比度为 4.5709:1；深色 `#7AA2F7` 与 `#0B1220` 文字对比度为 8.592:1。现有 `Theme.kt` 已提供 light/dark 与阅读纸张主题，因此没有并行增加 Theme 或新的深色体系。

## 性能与降级策略

核心 API 只做主题着色填充、1dp 轮廓和克制阴影；`Modifier.blur` 会模糊前景层而非背后内容，因此未将它冒充 backdrop blur，也未开启离屏渲染、AGSL 着色器或新增图形依赖。API 24 及低端设备与新设备使用相同的低成本填充/描边路径；Sheet 使用现有 Material 3 tonal elevation。滚动列表玻璃卡片使用低/平 elevation，阅读正文、PDF bitmap/zoom、幻灯片 WebView 均保持原绘制路径。未采集帧时间/功耗基准，性能结论限定为实现没有加入 blur/shader/offscreen 负载，而非声称做过设备级基准。

## 验证结果与限制

- `gradle :app:assembleDebug`：通过，35 个 actionable tasks（5 executed、30 up-to-date），最新 ReaderChrome 48dp 修改已参与构建。
- `gradle :app:testDebugUnitTest`：通过，23 个 actionable tasks（5 executed、18 up-to-date）；结果 XML 聚合为 37 suites、267 tests、0 failed、0 errors、0 skipped。
- `gradle :app:connectedDebugAndroidTest`：未通过启动阶段。测试 APK 编译/安装后，Gradle 报 `Execution failed for task ':app:connectedDebugAndroidTest'. > java.util.concurrent.ExecutionException: java.io.IOException: ϵͳ�Ҳ���ָ����·����`；没有 instrumentation 方法运行。临时将 `local.properties` 的 SDK 路径更正为环境实际 SDK 后错误仍相同，原配置已恢复；将其列为当前 runner 环境限制，不当作测试通过。
- Gradle 8.7 Kotlin daemon 与文件 watcher 出现临时访问问题，fallback compilation 通过。环境同时提示 `AllView/local.properties` 中 `sdk.dir=D:/androidsdk` 不存在、Android analytics 设置路径不可写；构建仍成功。已有 Kotlin warning 位于 PdfPageSizes.kt、ChartSvg.kt、PdfOutline.kt、PptxTextSvg.kt、Latex.kt。
- Android 14 模拟器上检查了暗色首页：文字层级、主按钮、格式说明卡可读，无明显叠字/裁切；当时无最近文件数据，未实机覆盖最近文件卡、阅读器页面或 Sheet 内所有状态。

## Bug 检查与未覆盖项

- 本次发现并修复：强调按钮浅色对比不足、AppSheet 与玻璃表面的填色规则重复、禁用搜索仍暴露为可点击、目录当前 Tab 缺少 selected 语义、ReaderChrome 内层 BarIcon 点击高度低于 48dp。
- Brooks 审查发现的 DocFormat 注释错位作为 `DEBT-01` 保留建议；运行时解析代码会正确插值 `$shown`，旧 `AllView/docs/refactor-report.md` 中“字面插值”描述与当前源代码不符，未当作当前 bug。unsupported-format 提示是否要改成错误 UI 没有已确认的产品预期，因此列为待产品确认观察，不计分。
- 未修改 Theme、ReaderScreen 阅读正文、业务/数据层、导航、状态持久化、搜索/目录/书签回调、PDF/Slide 内容绘制或依赖配置。没有做 connected instrumentation、真实长文滚动帧率或功耗基准。
