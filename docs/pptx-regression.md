# PPTX 回归验证

此文记录验证方法，不增加产品承诺或长期 UI 规则。能力边界以 [格式支持矩阵](format-support-matrix.md) 为准。

## 三层信号

1. **ZIP → SVG 的行为回归**：`Pptx*Test` 使用最小打包夹具，断言页序、文本基线、样式、关系来源、图片数据、坐标、裁切和继承规则。不要把“含有 image 标签”等同于能显示图片。
2. **可见 Android WebView 像素回归**：`PptxWebViewRenderTest` 经过真实 `PptxAdapter.toDeck` 和 `SlideDeckView`，检查 PNG 与 SVG 是否真正绘出，以及相同页数的内容切换是否仍保留旧图。不用离屏 WebView 截图充当渲染成功。
3. **真实样本对照**：重新从当前生产 class 导出 HTML，按同一画幅查看整页。可用 LibreOffice 导出的 PDF 作为差分参考，但它不是 PowerPoint 真值。对照必须绑定代码版本/构建时间，不能拿旧截图验收新代码。

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --no-daemon
.\gradlew.bat :app:connectedDebugAndroidTest '-Pandroid.testInstrumentationRunnerArguments.class=com.yg.moduread.PptxWebViewRenderTest' --no-daemon
```

## 私有样本

`sample/regress/` 中的用户文档保持忽略，不加入 Git；衍生 HTML、PDF 和截图写到 `app/build/pptx-qa/`，同样不提交。

- `DI20250076-何紫明.pptx`：15 页，重点检查 1/2/4/5/9 页的标题与目录、头像、透明表格、证书图片，以及组合图形与连接线。该样本的 18 个页面图片实例有自动化回归，但数量不能代替目检。
- `SATP_数理逻辑论文汇报_西工大高清校徽版.pptx`：30 页，重点检查 1/5/10 页的 SVG 校徽、水印透明度、标题换行与复杂正文。封面标题应保持单行，不能压住固定位置的副标题。
- 私有样本不存在时相关测试会显式跳过；CI 必须仍运行不依赖这些样本的最小夹具测试。记录跳过数量，不把跳过当作样本验收通过。

## 仍需人工验证

- 在目标 Android 设备上通过系统文件选择器打开原文件；检查真实 WebView 字体替代、缩放、滚动、目录/书签/续读与多文档切换。
- 特别检查不支持的内容是否造成误导：超限图片、EMF/WMF、外链媒体、SmartArt、占位符继承和复杂图形效果。
- 对仍有排版差异的文档，使用 PDF 转换结果阅读是临时替代，不代表 PPTX 渲染已实现完全保真。
