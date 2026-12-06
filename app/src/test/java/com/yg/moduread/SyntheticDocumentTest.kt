package com.yg.moduread

import com.yg.moduread.format.PdfAdapter
import com.yg.moduread.format.PptxAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 合成真实文档夹具：在 @Before 中构造最小但结构完整的 PPTX / PDF，
 * 保证「真实文档解析路径」必定执行一次，不依赖仓库里的大样本文件。
 */
class SyntheticDocumentTest {

    private lateinit var pptx: ByteArray
    private lateinit var pdf: ByteArray

    @Before
    fun setUp() {
        pptx = buildPptx()
        pdf = buildPdf()
    }

    @Test
    fun syntheticPptxDeckRendersBackgroundAndText() {
        val deck = PptxAdapter.toDeck(pptx) ?: error("合成 PPTX 必须能转成逐页 SVG")
        assertEquals(1, deck.pages.size)
        val first = deck.pages.first()
        assertTrue("应保留深底 #064C89", first.contains("#064c89") || first.contains("#064C89"))
        assertTrue("应有背景矩形", first.contains("<rect"))
        assertTrue("应有文字元素", first.contains("<text"))
        assertTrue("深底上文字应为浅色 #ffffff", first.contains("#ffffff") || first.contains("#FFFFFF"))
    }

    @Test
    fun syntheticPdfInspectReadsOutlineAndText() {
        val info = PdfAdapter.inspect(pdf, withText = true)
        assertEquals(2, info.pageCount)
        assertTrue("应解析出目录", info.outline.isNotEmpty())
        assertEquals("Chapter One", info.outline.first().third)
        assertTrue("显式请求后应有文字层", info.hasTextLayer)
        assertTrue("应抽出内容流文字", info.textByPage.any { it.contains("Synthetic PDF text") })
    }

    @Test
    fun syntheticPdfQuickInspectSkipsText() {
        val quick = PdfAdapter.inspect(pdf)
        assertEquals(2, quick.pageCount)
        assertTrue("默认不提取文字层", !quick.hasTextLayer)
    }

    private fun buildPptx(): ByteArray {
        val slide = (
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
            "<p:sld xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" " +
            "xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\">" +
            "<p:cSld><p:bg><p:bgPr><a:solidFill><a:srgbClr val=\"064C89\"/></a:solidFill>" +
            "</p:bgPr></p:bg><p:spTree>" +
            "<p:sp><p:spPr><a:xfrm><a:off x=\"914400\" y=\"914400\"/>" +
            "<a:ext cx=\"3657600\" cy=\"914400\"/></a:xfrm></p:spPr>" +
            "<p:txBody><a:p><a:r><a:t>Synthetic Title</a:t></a:r></a:p></p:txBody></p:sp>" +
            "</p:spTree></p:cSld></p:sld>"
            )
        val presentation = (
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
            "<p:presentation xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\">" +
            "<p:sldSz cx=\"12192000\" cy=\"6858000\"/></p:presentation>"
            )
        return TestFixtures.zipOf(
            mapOf(
                "ppt/presentation.xml" to presentation.toByteArray(Charsets.UTF_8),
                "ppt/slides/slide1.xml" to slide.toByteArray(Charsets.UTF_8)
            )
        )
    }

    private fun buildPdf(): ByteArray {
        val content = "BT (Synthetic PDF text) Tj ET"
        val pdfText = (
            "%PDF-1.4\n" +
            "1 0 obj <</Type /Catalog /Pages 2 0 R /Outlines 3 0 R>> endobj\n" +
            "2 0 obj <</Type /Pages /Kids [6 0 R 7 0 R] /Count 2>> endobj\n" +
            "3 0 obj <</Type /Outlines /First 4 0 R /Count 2>> endobj\n" +
            "4 0 obj <</Title <FEFF00430068006100700074006500720020004F006E0065> " +
            "/Dest [6 0 R /XYZ 0 700 0] /Next 5 0 R /Parent 3 0 R>> endobj\n" +
            "5 0 obj <</Title <FEFF0043006800610070007400650072002000540077006F> " +
            "/Dest [7 0 R /XYZ 0 700 0] /Parent 3 0 R>> endobj\n" +
            "6 0 obj <</Type /Page /Parent 2 0 R /Contents 8 0 R>> endobj\n" +
            "7 0 obj <</Type /Page /Parent 2 0 R /Contents 8 0 R>> endobj\n" +
            "8 0 obj <</Length 29>>\nstream\n" + content + "\nendstream endobj\n" +
            "%%EOF"
            )
        return pdfText.toByteArray(Charsets.ISO_8859_1)
    }
}
