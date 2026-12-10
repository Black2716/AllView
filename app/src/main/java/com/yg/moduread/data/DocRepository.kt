package com.yg.moduread.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.yg.moduread.format.DocFormat
import com.yg.moduread.format.DocParserRegistry
import com.yg.moduread.format.ParsedDoc
import com.yg.moduread.format.SlideDeck
import com.yg.moduread.format.unsupportedFormatGuidance
import com.yg.moduread.md.MdBlock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LoadedDoc(
    val title: String,
    val blocks: List<MdBlock>,
    val charCount: Int,
    val baseDir: String?,
    val docUri: String?,
    val format: DocFormat = DocFormat.MARKDOWN,
    val pageCount: Int = 0,
    val encrypted: Boolean = false,
    val hasTextLayer: Boolean = true,
    val outline: List<Triple<Int, Int, String>> = emptyList(),
    val slides: SlideDeck? = null,
    val parseWarnings: List<DocParseWarning> = emptyList()
)

/** SAF IO + 元数据组装；格式路由已抽到 DocParserRegistry。 */
object DocRepository {
    suspend fun load(context: Context, uri: Uri): LoadedDoc = withContext(Dispatchers.IO) {
        val docUri = uri.toString()
        val name = queryName(context, uri) ?: uri.lastPathSegment ?: "未命名.md"
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        val format = DocFormat.detect(name, mime)
        val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("无法打开该文件")
        val baseDir = if (uri.scheme == "file") uri.path?.substringBeforeLast('/') else null
        val title = sanitizeTitle(name.substringAfterLast('/'))
        val warnings = LinkedHashMap<String, DocParseWarning>()

        fun sink(code: String, detail: String) {
            warnings.putIfAbsent(code, DocParseWarning(code, detail, format))
        }

        fun finish(parsed: ParsedDoc, decorate: LoadedDoc.() -> LoadedDoc = { this }): LoadedDoc {
            val result = LoadedDoc(
                title, parsed.blocks, parsed.plainText.length, baseDir, docUri, format,
                parseWarnings = warnings.values.toList()
            ).decorate()
            DocParseWarnings.record(docUri, result.parseWarnings)
            return result
        }

        if (format == DocFormat.PDF) {
            val info = DocParserRegistry.inspectPdf(raw, ::sink)
            if (info.encrypted) sink("PDF_ENCRYPTED", "PDF 已加密，目录与文字层不可用")
            if (!info.hasTextLayer && !info.encrypted) sink("PDF_NO_TEXT_LAYER", "PDF 没有可用文字层，搜索与复制可能不可用")
            val parsed = DocParserRegistry.parsePdf(raw, info)
            return@withContext finish(parsed) {
                copy(pageCount = info.pageCount, encrypted = info.encrypted, hasTextLayer = info.hasTextLayer, outline = info.outline)
            }
        }

        if (format == DocFormat.UNSUPPORTED || format == DocFormat.DOC_LEGACY) {
            sink(
                if (format == DocFormat.DOC_LEGACY) "DOC_LEGACY_UNSUPPORTED" else "FORMAT_UNSUPPORTED",
                unsupportedFormatGuidance(name)
            )
            return@withContext finish(DocParserRegistry.parse(format, raw, name, ::sink)) { copy(hasTextLayer = false) }
        }

        val parsed = try {
            DocParserRegistry.parse(format, raw, name, ::sink)
        } catch (e: Throwable) {
            sink("PARSE_FALLBACK", listOfNotNull("解析失败，已降级为纯文本显示", e.message?.take(160)).joinToString("："))
            val text = DocParserRegistry.decode(raw, ::sink)
            ParsedDoc(DocParserRegistry.parse(DocFormat.TXT, text.toByteArray(), sink = ::sink).blocks, text)
        }
        val deck = if (format == DocFormat.PPTX) DocParserRegistry.pptxDeck(raw, ::sink) else null
        return@withContext finish(parsed) { copy(slides = deck) }
    }

    fun sanitizeTitle(raw: String): String {
        val cleaned = raw.filter { ch -> ch != '�' && !ch.isISOControl() && ch != '​' && ch != '‌' && ch != '‍' && ch != '﻿' }.trim()
        return cleaned.ifBlank { "未命名文档" }
    }

    private fun queryName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull()
}
