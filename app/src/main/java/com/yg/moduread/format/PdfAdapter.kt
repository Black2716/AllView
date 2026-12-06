package com.yg.moduread.format

import com.yg.moduread.md.MdBlock


/**
 * PDF 解析：页面结构、/Outlines 目录、文字层提取。
 *
 * 全部零依赖：只用 JDK 的 Inflater 解压、正则与字节扫描解析 PDF 对象结构。
 * 不生成位图 —— 页面位图由界面层用 PdfRenderer 按需渲染（见 PdfPageView 的调用方）。
 */
object PdfAdapter {
    private const val MAX_STREAM_SCAN = 40 * 1024 * 1024

    /** 解析结果中的附加信息。 */
    /** 解析结果中的附加信息。 */
    data class PdfResult(
        val pageCount: Int,
        val outline: List<Triple<Int, Int, String>>,
        val textByPage: List<String>,
        val encrypted: Boolean
    ) {
        /** 文字层是否可用（有任意一页能抽出文字）。 */
        val hasTextLayer: Boolean get() = textByPage.any { it.isNotBlank() }
    }

    /** 解析 PDF。页数与每页尺寸以 [PdfRenderer] 为准。 */
    fun parse(
        bytes: ByteArray,
        pageSizes: List<Pair<Int, Int>>? = null,
        /** 已有元信息时直接复用，避免重复解压与正则扫描（大文件会慢十倍）。 */
        known: PdfResult? = null
    ): ParsedDoc {
        // 不要在这里重新 inspect：DocRepository 已经取过一次元信息，
        // 再取一次等于把「解压所有流 + 全文正则」重跑一遍，
        // 这是大 PDF「一直转圈」的主因。
        val info = known ?: inspect(bytes, withText = false)
        val blocks = ArrayList<MdBlock>()

        // 不在正文里插入目录标题。
        //
        // PDF 目录（/Outlines）是导航索引，页面本身已经把标题画进内容了；
        // 再插一遍会让正文开头出现一大段重复标题（用户实测反馈）。
        // 目录抽屉直接读 info.outline，不依赖这些块。

        val count = pageSizes?.size ?: info.pageCount
        for (i in 0 until count) {
            val size = pageSizes?.getOrNull(i)
            blocks.add(MdBlock.PdfPage(i, size?.first ?: 595, size?.second ?: 842))
        }

        return ParsedDoc(blocks, info.textByPage.joinToString(" "))
    }

    /**
     * 只取元信息，不构造块。
     *
     * [withText] 为 false 时跳过全文提取 —— 这一步要对每个 stream 做 Inflate + 正则，
     * 大 PDF 上要几秒甚至十几秒。打开文档只需要页数与目录，
     * 文字层留给搜索时再按需提取，否则用户会看到长时间的「加载中」。
     */
    fun inspect(bytes: ByteArray, withText: Boolean = false): PdfResult =
        inspect(bytes, withText, SilentSink)

    fun inspect(bytes: ByteArray, withText: Boolean, sink: ParseWarningSink): PdfResult {
        val text = if (bytes.size <= MAX_STREAM_SCAN) String(bytes, Charsets.ISO_8859_1) else ""

        val encrypted = text.contains("/Encrypt")
        val pageCount = PdfOutline.countPages(text)
        val outline = if (encrypted) {
            emptyList()
        } else {
            runCatching { PdfOutline.parseOutline(bytes, text) }.getOrDefault(emptyList()).also {
                if (it.isEmpty()) sink("PDF_OUTLINE_EMPTY", "未找到 PDF 目录，按正文顺序显示")
            }
        }
        val texts = if (!withText || encrypted) {
            List(pageCount) { "" }
        } else {
            val extracted = runCatching { extractText(bytes, text, sink) }.getOrDefault(List(pageCount) { "" })
            if (extracted.none { it.isNotBlank() }) sink("PDF_TEXT_EMPTY", "PDF 文字层抽取为空，页面内容仍可查看")
            extracted
        }

        return PdfResult(pageCount, outline, texts, encrypted)
    }

    fun decodePdfString(raw: String): String {
        return PdfTextExtractor.decodePdfString(raw)
    }

    private fun extractText(bytes: ByteArray, text: String, sink: ParseWarningSink = SilentSink): List<String> {
        val pageCount = PdfOutline.countPages(text)
        val decoded = PdfByteStreams.decodeAllStreams(bytes)
        val cmap = runCatching { PdfCMap.mergeToUnicode(decoded) }.getOrDefault(emptyMap()).also {
            if (it.isEmpty()) sink("PDF_CMAP_EMPTY", "未找到 PDF CMap，文字编码可能不准确")
        }
        val pages = MutableList(pageCount) { "" }
        for ((index, content) in decoded.withIndex()) {
            val extracted = PdfTextExtractor.extractStringsFromContent(content, cmap)
            if (extracted.isBlank()) continue
            val target = index.coerceAtMost(pageCount - 1)
            pages[target] = (pages[target] + " " + extracted).trim()
        }
        return pages
    }

    /** 调试：暴露流数量与 CMap 规模（测试用）。 */
    fun dbgStreams(bytes: ByteArray): Pair<Int, Int> {
        val d = PdfByteStreams.decodeAllStreams(bytes)
        val c = PdfCMap.mergeToUnicode(d)
        return d.size to c.size
    }

    fun extractStringsFromContent(content: String, cmap: Map<Int, String> = emptyMap()): String =
        PdfTextExtractor.extractStringsFromContent(content, cmap)

    fun decodeText(raw: String, cmap: Map<Int, String>): String =
        PdfTextExtractor.decodeText(raw, cmap)

    fun mergeToUnicode(streams: List<String>): Map<Int, String> = PdfCMap.mergeToUnicode(streams)

    fun parseToUnicode(cmap: String): Map<Int, String> = PdfCMap.parseToUnicode(cmap)
}
