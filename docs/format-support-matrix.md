# AllView 格式支持矩阵

本文按当前格式识别、解析路由与阅读界面实现整理，描述的是 **本地只读阅读** 能力，不代表完整实现任何文件格式规范，也不承诺与 Word、Excel、PowerPoint 或浏览器原版式完全一致。表中“基础支持”表示常见内容有明确解析路径；内容、文件结构或编码不符合预期时，结果仍可能不完整。本文补充 README 的格式摘要，不修改其余产品文档。

## 状态说明

- **基础支持**：有明确解析路径，适合读取常见内容；并非完整格式规范实现。
- **有限 / 依赖文件内容**：只提取或重建实现认识的结构；目录、图片、文本层等能力可能因具体文件而缺失。
- **不支持**：没有可用解析路径；不会把不认识的二进制文件当作 Markdown 静默读取。

扩展名大小写不敏感。文件名扩展名优先于 MIME；扩展名无法识别时才尝试有限的 MIME 映射。实际打开还需要 Android 文件提供方授予可读访问权限。

## 格式矩阵

| 格式 / 扩展名 | 状态 | 当前可读内容 | 实际限制与用户提示 | 主要实现 |
|---|---|---|---|---|
| Markdown：`.md`、`.markdown`、`.mdown`、`.mkd` | 基础支持 | CommonMark 常用结构及 GFM 表格；标题、段落、列表、引用、代码块、链接等转换为阅读块。 | 不等于完整 Markdown 扩展集：任务列表、脚注、删除线未启用；原始 HTML 按文本处理，不执行。相对图片是否能显示取决于文件提供方和本地路径。 | [`DocFormat.kt`](../app/src/main/java/com/yg/moduread/format/DocFormat.kt)、[`MdParser.kt`](../app/src/main/java/com/yg/moduread/md/MdParser.kt) |
| 纯文本：`.txt`、`.text`；日志：`.log` | 基础支持 | 文本按段落阅读；日志按非空行逐行显示。 | 编码按 UTF-8、GB18030、Latin-1 顺序尝试，不提供手动选择编码；不常见编码可能乱码。TXT 会合并段内换行并用启发式识别少量章节标题；LOG 单行超过 2,000 字符会截断。 | [`DocParserRegistry.kt`](../app/src/main/java/com/yg/moduread/format/DocParserRegistry.kt)、[`TextAdapters.kt`](../app/src/main/java/com/yg/moduread/format/TextAdapters.kt) |
| CSV / TSV：`.csv`、`.tsv` | 基础支持 | 引号包裹、引号内分隔符/换行和双引号转义可转换为表格。 | 第一行固定作为表头；分隔符仅根据首行是否含 Tab 判断为 TSV 或 CSV，不做完整方言识别。无表头文件也会把首行显示为表头。 | [`DocParserRegistry.kt`](../app/src/main/java/com/yg/moduread/format/DocParserRegistry.kt)、[`TextAdapters.kt`](../app/src/main/java/com/yg/moduread/format/TextAdapters.kt) |
| JSON：`.json` | 基础支持 | 解析后缩进呈现，内容可作为文本搜索。 | 这是阅读呈现，不是校验工具；解析失败时回退显示原始文本，并可能附带解析提示。 | [`TextAdapters.kt`](../app/src/main/java/com/yg/moduread/format/TextAdapters.kt) |
| YAML：`.yaml`、`.yml` | 基础支持 | 保留原始文本与缩进，以等宽文本阅读。 | 不做 YAML 语义解析、校验或折叠。 | [`TextAdapters.kt`](../app/src/main/java/com/yg/moduread/format/TextAdapters.kt) |
| INI 系：`.ini`、`.conf`、`.cfg`、`.properties` | 基础支持 | 按简单的 `[section]` 标记分段阅读。 | 不做完整配置语法解析；注释、转义、多种 properties 语法不会被解释成可编辑键值模型。 | [`TextAdapters.kt`](../app/src/main/java/com/yg/moduread/format/TextAdapters.kt) |
| XML / XHTML：`.xml`、`.xhtml` | 有限 / 依赖内容 | 复用 HTML 转阅读块的路径，可提取部分标签中的文本、标题和列表项。 | 不是通用 XML 树浏览器；结构语义与属性不会完整保留，CSS 不应用，脚本不执行。格式不规整时可能降级为简单文本提取。 | [`DocParserRegistry.kt`](../app/src/main/java/com/yg/moduread/format/DocParserRegistry.kt)、[`ContainerSupport.kt`](../app/src/main/java/com/yg/moduread/format/ContainerSupport.kt) |
| 字幕：`.srt`、`.vtt` | 基础支持 | 按时间轴分块读取字幕文本。 | 只阅读文本，不播放音视频，也不保证所有非标准时间戳或字幕扩展语法都能正确识别。 | [`TextAdapters.kt`](../app/src/main/java/com/yg/moduread/format/TextAdapters.kt) |
| RTF：`.rtf` | 有限 / 依赖内容 | 剥离常见控制字后读取文字和段落。 | 是有限的文本提取，不还原完整字体、颜色、分页、表格或嵌入对象；图片等内容可能不显示。 | [`TextAdapters.kt`](../app/src/main/java/com/yg/moduread/format/TextAdapters.kt) |
| 源码：`.kt`、`.kts`、`.java`、`.py`、`.js`、`.ts`、`.jsx`、`.tsx`、`.c`、`.h`、`.cpp`、`.cc`、`.hpp`、`.cs`、`.go`、`.rs`、`.rb`、`.php`、`.swift`、`.m`、`.scala`、`.lua`、`.pl`、`.r`、`.sql`、`.sh`、`.bash`、`.zsh`、`.ps1`、`.bat`、`.cmd`、`.gradle`、`.groovy`、`.css`、`.scss`、`.less`、`.vue`、`.toml` | 基础支持（源码按文本） | 整份文件以连续代码块阅读，可搜索。 | 语法着色仅覆盖 Kotlin、Python、Shell 变体和 JSON；其他已识别源码扩展名仍可读，但按普通等宽文本显示。 | [`DocFormat.kt`](../app/src/main/java/com/yg/moduread/format/DocFormat.kt)、[`TextAdapters.kt`](../app/src/main/java/com/yg/moduread/format/TextAdapters.kt) |
| HTML：`.html`、`.htm` | 有限 / 依赖内容 | 提取常见标题、文字和列表项为阅读块。 | 不是浏览器：不应用 CSS、不执行 JavaScript；外部网络图片不会加载，普通单文件 HTML 的相对图片也不保证显示；HTML 排版与交互不会保留。 | [`ContainerAdapters.kt`](../app/src/main/java/com/yg/moduread/format/ContainerAdapters.kt)、[`ContainerSupport.kt`](../app/src/main/java/com/yg/moduread/format/ContainerSupport.kt) |
| EPUB：`.epub` | 有限 / 依赖内容 | 按书籍 spine 顺序提取章节 HTML；包内能识别的图片可随内容显示。 | EPUB 阅读是内容提取而非原版式排版；CSS 不应用、脚本不执行。目录依赖可解析的 NCX；缺少或损坏时仍可按正文顺序打开，但可能没有可用目录。 | [`ContainerAdapters.kt`](../app/src/main/java/com/yg/moduread/format/ContainerAdapters.kt)、[`ContainerSupport.kt`](../app/src/main/java/com/yg/moduread/format/ContainerSupport.kt) |
| Word Open XML：`.docx`；OpenDocument 文本：`.odt` | 有限 / 依赖内容 | DOCX 提取常见段落、标题、列表、表格及可识别的内嵌图片；ODT 提取常见段落、标题和图片。 | 都转换为阅读块，不还原分页和完整样式。DOCX 列表的编号/层级不保证保留；ODT 表格和列表不会按原结构完整重建。损坏或特殊容器结构可能只能读到部分内容。 | [`ContainerAdapters.kt`](../app/src/main/java/com/yg/moduread/format/ContainerAdapters.kt)、[`ContainerSupport.kt`](../app/src/main/java/com/yg/moduread/format/ContainerSupport.kt) |
| Excel Open XML：`.xlsx`、`.xlsm` | 有限 / 依赖内容 | 将识别到的工作表单元格内容转为表格；大表分块呈现。`.xlsm` 走同一数据读取路径。 | 不还原样式或合并单元格、不执行 VBA，也不计算公式；读取的是容器中可用的单元格值/缓存值。工作表名称可能显示为内部文件名；缺少共享字符串等结构时，部分文本可能为空。 | [`DocFormat.kt`](../app/src/main/java/com/yg/moduread/format/DocFormat.kt)、[`XlsxAdapter.kt`](../app/src/main/java/com/yg/moduread/format/XlsxAdapter.kt) |
| PowerPoint Open XML：`.pptx` | 有限 / 依赖内容 | 按演示顺序重建逐页预览；支持常见文本样式、显式保存的 `normAutofit` 缩放/行距减量、内边距/左中右对齐/段距、组合坐标变换、位图与包内 SVG 图片、裁切/翻转/旋转、有限图片透明度/轮廓、简单直线连接符及虚线/端点、静态图片填充与图片背景、可解析的主题色，以及可安全重映射包内图片关系的母版/布局装饰。另有逐页文本提取路径。 | 不是完整 PowerPoint 渲染器：字体替代与近似测宽仍可能改变换行；占位符属性链、带超链接等非图片关系的继承对象、SmartArt、复杂几何公式、根据运行时溢出猜测的自动缩字、复合双线/三线笔画、两端对齐及分栏未完整支持。图片填充按静态拉伸近似，不完整还原平铺或复杂图片效果；`vert`/`vert270`/`eaVert` 仅作旋转近似，不保证东亚逐字竖排。单张超过 4 MiB 的图片会跳过，EMF/WMF 不伪装成位图，外链图片不加载。坏页导致整份预览降级为文本，避免后续页前移；幻灯片比例读取文件设置，缺失时才使用 16:9 默认值。 | [`PptxAdapter.kt`](../app/src/main/java/com/yg/moduread/format/PptxAdapter.kt)、[`PptxSvg.kt`](../app/src/main/java/com/yg/moduread/format/PptxSvg.kt)、[`DocParserRegistry.kt`](../app/src/main/java/com/yg/moduread/format/DocParserRegistry.kt) |
| PDF：`.pdf` | 有限 / 依赖内容 | 使用 Android PDF 页面渲染器查看页面；有 `/Outlines` 时可读取目录。 | 目录取决于文件是否包含可解析的 outline。PDF 搜索目前在阅读界面禁用；扫描件无 OCR，无法搜索其图片文字。加密文件的目录和文本提取不可用；PDF 结构/文字提取为尽力处理，不保证适用于所有生成器；结构扫描有 40 MiB 上限，超大文件可能无法识别可用页信息。 | [`PdfAdapter.kt`](../app/src/main/java/com/yg/moduread/format/PdfAdapter.kt)、[`DocRepository.kt`](../app/src/main/java/com/yg/moduread/data/DocRepository.kt)、[`ReaderScreen.kt`](../app/src/main/java/com/yg/moduread/ui/ReaderScreen.kt) |
| 旧版 Office 二进制：`.doc`、`.ppt`、`.xls` | 不支持 | `.doc`、`.ppt` 被识别为旧版二进制并显示不支持提示；`.xls` 路由到不支持格式处理，但会根据文件扩展名显示旧版 Office 专属恢复说明，并建议另存为 `.xlsx`。 | 不会按 `.docx`、`.pptx` 或 `.xlsx` 方式解析。提示分别建议在兼容的 Office 应用中将 `.doc` 另存为 `.docx`、`.ppt` 另存为 `.pptx`、`.xls` 另存为 `.xlsx` 后再打开。 | [`DocFormat.kt`](../app/src/main/java/com/yg/moduread/format/DocFormat.kt)、[`DocParserRegistry.kt`](../app/src/main/java/com/yg/moduread/format/DocParserRegistry.kt) |
| 其他未知扩展名 / 不可识别 MIME | 不支持 | 显示格式暂不支持的说明。 | `.xls` 以外的未注册格式（例如 MOBI）也不会自动尝试按文本解析；扩展名与 MIME 均无法识别时无法路由到解析器。 | [`DocFormat.kt`](../app/src/main/java/com/yg/moduread/format/DocFormat.kt)、[`DocParserRegistry.kt`](../app/src/main/java/com/yg/moduread/format/DocParserRegistry.kt) |

## 阅读能力的格式依赖

- **搜索**：对有文本层且支持索引的解析结果按已提取文字搜索；图片中的文字和解析器未提取的隐藏内容不可搜索。PDF 在当前界面禁用搜索，即使文件可能含文字层。搜索至少需要两个字符，结果有数量上限。见 [`DocFormat.kt`](../app/src/main/java/com/yg/moduread/format/DocFormat.kt)、[`SearchIndex.kt`](../app/src/main/java/com/yg/moduread/md/SearchIndex.kt)、[`ReaderScreen.kt`](../app/src/main/java/com/yg/moduread/ui/ReaderScreen.kt)。
- **目录**：通常由解析器输出的标题块生成，不保证每份文件都有目录。PDF 依赖 `/Outlines`；EPUB 依赖 NCX；纯文本目录来自章节标题启发式。见 [`DocumentStateMappers.kt`](../app/src/main/java/com/yg/moduread/ui/DocumentStateMappers.kt)、[`ContainerAdapters.kt`](../app/src/main/java/com/yg/moduread/format/ContainerAdapters.kt)、[`PdfAdapter.kt`](../app/src/main/java/com/yg/moduread/format/PdfAdapter.kt)。
- **书签与阅读进度**：定位到 AllView 解析出的阅读块或页面位置，不是对源文件写入标注；文件内容变动后原位置未必仍对应原段落。见 [`ReaderViewModel.kt`](../app/src/main/java/com/yg/moduread/ui/ReaderViewModel.kt) 与 [`ProgressStore.kt`](../app/src/main/java/com/yg/moduread/data/ProgressStore.kt)。

## 维护依据

扩展名映射以 [`DocFormat.kt`](../app/src/main/java/com/yg/moduread/format/DocFormat.kt) 为准，解析分发以 [`DocParserRegistry.kt`](../app/src/main/java/com/yg/moduread/format/DocParserRegistry.kt) 为准，具体能力以对应 adapter 与阅读界面实现为准。README 的概览未逐项列出全部别名，也不应把“支持”理解为完整标准兼容或原版式复刻。
