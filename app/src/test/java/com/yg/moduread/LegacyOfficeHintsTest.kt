package com.yg.moduread.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyOfficeHintsTest {
    @Test
    fun docGuidanceRecommendsDocx() {
        val guidance = unsupportedFormatGuidance("report.doc")

        assertTrue(guidance.contains(".doc"))
        assertTrue(guidance.contains(".docx"))
        assertFalse(guidance.contains(".pptx"))
        assertFalse(guidance.contains(".xlsx"))
    }

    @Test
    fun pptGuidanceUsesPptxInLegacyParserHint() {
        val fileName = "slides.ppt"
        assertEquals(DocFormat.DOC_LEGACY, DocFormat.ofExtension(fileName))

        val hint = DocParserRegistry.parse(DocFormat.DOC_LEGACY, byteArrayOf(), fileName).plainText

        assertTrue(hint.contains(".ppt"))
        assertTrue(hint.contains(".pptx"))
        assertFalse(hint.contains(".docx"))
    }

    @Test
    fun xlsGuidanceRecommendsXlsx() {
        val guidance = unsupportedFormatGuidance("workbook.xls")

        assertTrue(guidance.contains(".xls"))
        assertTrue(guidance.contains(".xlsx"))
        assertFalse(guidance.contains(".docx"))
        assertFalse(guidance.contains(".pptx"))
    }

    @Test
    fun unknownMobiGuidanceIsNeutral() {
        val guidance = unsupportedFormatGuidance("book.mobi")

        assertEquals("AllView 暂不支持 .mobi 格式。", guidance)
        assertFalse(guidance.contains("另存为"))
        assertFalse(guidance.contains(".docx"))
        assertFalse(guidance.contains(".pptx"))
        assertFalse(guidance.contains(".xlsx"))

        val parsed = DocParserRegistry.parse(DocFormat.UNSUPPORTED, byteArrayOf(), "book.mobi")
        assertTrue(parsed.plainText.contains("AllView 暂不支持 .mobi 格式。"))
        assertFalse(parsed.plainText.contains("另存为"))
    }
}
