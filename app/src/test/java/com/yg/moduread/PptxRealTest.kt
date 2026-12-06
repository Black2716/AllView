package com.yg.moduread

import com.yg.moduread.format.PptxAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 用真实 PPTX 验证转换结果。文件名含中文，samples 随仓库提交。 */
class PptxRealTest {

    private fun real(): ByteArray {
        val bytes = TestFixtures.readFixtureBytes(
            "sample/regress/SATP_数理逻辑论文汇报_西工大高清校徽版.pptx"
        )
        assumeTrue("真实 PPTX 样本缺失，跳过 PptxRealTest", bytes != null)
        return bytes!!
    }

    @Test
    fun realDeckParsesAllPages() {
        val deck = PptxAdapter.toDeck(real())
        assertTrue("应解析出页面", deck != null)
        assertTrue("页数应大于 20，实际 " + deck!!.pages.size, deck.pages.size > 20)
    }

    @Test
    fun pagesContainTextElements() {
        val deck = PptxAdapter.toDeck(real())
        assertTrue("toDeck 不能返回 null：静默跳过会掩盖真实故障", deck != null)
        val withText = deck!!.pages.count { it.contains("<text") }
        assertTrue(
            "多数页应有 text 元素，实际 " + withText + "/" + deck.pages.size,
            withText > deck.pages.size / 2
        )
    }

    @Test
    fun firstPageHasRealContent() {
        val deck = PptxAdapter.toDeck(real())
        assertTrue("toDeck 不能返回 null", deck != null)
        val first = deck!!.pages.first()
        assertTrue("首页应有 rect", first.contains("<rect"))
        assertTrue("首页应有 text", first.contains("<text"))
    }
}
