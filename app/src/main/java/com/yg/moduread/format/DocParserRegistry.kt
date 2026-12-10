package com.yg.moduread.format

import com.yg.moduread.md.MdBlock
import com.yg.moduread.md.MdInline
import com.yg.moduread.md.MdParser

/** DocFormat → parser 的唯一路由表。新格式只改这里，DocRepository 只负责 SAF IO 与元数据。 */
typealias ParseWarningSink = (code: String, detail: String) -> Unit
val SilentSink: ParseWarningSink = { _, _ -> Unit }

object DocParserRegistry {
    fun parse(format: DocFormat, raw: ByteArray, fileName: String? = null, sink: ParseWarningSink = SilentSink): ParsedDoc = when (format) {
        DocFormat.MARKDOWN -> { val text = decode(raw, sink); ParsedDoc(MdParser.shared.parse(text), text) }
        DocFormat.TXT -> TextAdapters.txt(decode(raw, sink))
        DocFormat.LOG -> TextAdapters.log(decode(raw, sink))
        DocFormat.CSV -> {
            val text = decode(raw, sink)
            val delimiter = if (text.lineSequence().firstOrNull()?.contains('	') == true) '	' else ','
            TextAdapters.csv(text, delimiter)
        }
        DocFormat.JSON -> TextAdapters.json(decode(raw, sink), sink)
        DocFormat.YAML -> TextAdapters.yaml(decode(raw, sink))
        DocFormat.INI -> TextAdapters.ini(decode(raw, sink))
        DocFormat.SUBTITLE -> TextAdapters.subtitle(decode(raw, sink))
        DocFormat.RTF -> TextAdapters.rtf(decode(raw, sink))
        DocFormat.XML, DocFormat.HTML -> ContainerAdapters.html(decode(raw, sink))
        DocFormat.CODE -> TextAdapters.source(decode(raw, sink), fileName)
        DocFormat.XLSX -> XlsxAdapter.parse(raw)
        DocFormat.PPTX -> PptxAdapter.parse(raw)
        DocFormat.EPUB -> ContainerAdapters.epub(raw)
        DocFormat.DOCX -> ContainerAdapters.docx(raw)
        DocFormat.ODT -> ContainerAdapters.odt(raw)
        DocFormat.PDF -> ParsedDoc(emptyList(), "")
        DocFormat.DOC_LEGACY -> {
            val hint = unsupportedFormatGuidance(fileName)
            ParsedDoc(listOf(MdBlock.Para(listOf(MdInline.Text(hint)))), hint)
        }
        DocFormat.UNSUPPORTED -> {
            val supportedFormats = """
                当前支持：Markdown、TXT、LOG、CSV、JSON、YAML、INI、SRT/VTT、RTF、
                HTML、EPUB、DOCX、ODT、XLSX、PDF，以及常见源码文件。
            """.trimIndent()
            val hint = "${unsupportedFormatGuidance(fileName)}\n\n$supportedFormats"
            ParsedDoc(listOf(MdBlock.Para(listOf(MdInline.Text(hint)))), hint)
        }
    }

    fun parsePdf(raw: ByteArray, known: PdfAdapter.PdfResult, pageSizes: List<Pair<Int, Int>>? = null): ParsedDoc =
        PdfAdapter.parse(raw, pageSizes, known)

    fun inspectPdf(raw: ByteArray, sink: ParseWarningSink = SilentSink): PdfAdapter.PdfResult = try {
        PdfAdapter.inspect(raw, withText = false, sink)
    } catch (e: Throwable) {
        sink("PDF_INSPECT_FAILED", listOfNotNull("PDF 结构解析失败，按 1 页空白页显示", e.message?.take(160)).joinToString("："))
        PdfAdapter.PdfResult(1, emptyList(), listOf(""), false)
    }

    fun pptxDeck(raw: ByteArray, sink: ParseWarningSink = SilentSink): SlideDeck? = try {
        PptxAdapter.toDeck(raw)
    } catch (e: Throwable) {
        sink("PPTX_DECK_FAILED", listOfNotNull("PPTX 逐页图生成失败，已降级为文本渲染", e.message?.take(160)).joinToString("："))
        null
    }

    fun decode(raw: ByteArray, sink: ParseWarningSink = SilentSink): String {
        val utf8 = runCatching { String(raw, Charsets.UTF_8) }.getOrNull()
        if (utf8 != null && !utf8.contains('�')) return utf8.removePrefix("﻿")
        val gb = runCatching { String(raw, charset("GB18030")) }.getOrNull()
        if (gb != null && !gb.contains('�')) {
            sink("ENCODING_FALLBACK", "UTF-8 解码失败，已按 GB18030 读取")
            return gb.removePrefix("﻿")
        }
        sink("ENCODING_LOSSY", "编码无法识别，已按 Latin-1 读取，可能出现乱码")
        return String(raw, Charsets.ISO_8859_1).removePrefix("﻿")
    }

    fun safeDecode(raw: ByteArray): String = decode(raw)
}

/** Filename-specific help for unsupported legacy Office formats; unknown types stay neutral. */
internal fun unsupportedFormatGuidance(fileName: String?): String {
    val extension = fileName
        ?.substringAfterLast('/')
        ?.substringAfterLast('\\')
        ?.substringAfterLast('.', "")
        ?.lowercase()
        .orEmpty()

    return when (extension) {
        "doc" -> """
            这个文件是 Office 97-2003 的旧格式（.doc），不是 .docx。

            它是二进制复合文档，与 .docx 的 ZIP+XML 结构完全不同，当前版本没有解析它。

            解决办法：用 Word / WPS 打开后「另存为 .docx」，再用 AllView 打开即可。
        """.trimIndent()
        "ppt" -> """
            AllView 暂不支持旧版 .ppt 格式。

            请用 PowerPoint / WPS 打开后「另存为 .pptx」，再用 AllView 打开即可。
        """.trimIndent()
        "xls" -> """
            AllView 暂不支持旧版 .xls 格式。

            请用 Excel / WPS 打开后「另存为 .xlsx」，再用 AllView 打开即可。
        """.trimIndent()
        else -> {
            val shown = if (extension.isNotBlank()) ".$extension" else "该格式"
            "AllView 暂不支持 $shown 格式。"
        }
    }
}

internal fun ParseWarningSink.report(code: String, message: String, cause: Throwable? = null) {
    val summary = cause?.let { e -> listOfNotNull(e.message?.take(160), e.javaClass.simpleName).joinToString(" · ") }
    this(code, if (summary.isNullOrEmpty()) message else "$message（$summary）")
}
