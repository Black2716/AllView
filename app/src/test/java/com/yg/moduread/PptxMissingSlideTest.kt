package com.yg.moduread

import com.yg.moduread.format.PptxAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PptxMissingSlideTest {
    @Test
    fun missingReferencedSlideDoesNotShiftTheFollowingPageForward() {
        val deck = PptxAdapter.toDeck(bytes())
        assertNull("A missing middle part must degrade the entire preview", deck)
    }

    @Test
    fun textFallbackRetainsTheMissingPagesNumberAndExplainsTheGap() {
        val plain = PptxAdapter.parse(bytes()).plainText
        assertTrue(plain.contains("第 2 页\n此页内容缺失或损坏，无法读取。\n第 3 页\nThird slide"))
        assertEquals(3, Regex("第 \\d 页").findAll(plain).count())
    }

    private fun bytes(): ByteArray = TestFixtures.zipOfStrings(linkedMapOf(
        "ppt/presentation.xml" to """<p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
            xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><p:sldIdLst>
            <p:sldId id="1" r:id="r1"/><p:sldId id="2" r:id="r2"/><p:sldId id="3" r:id="r3"/>
            </p:sldIdLst></p:presentation>""",
        "ppt/_rels/presentation.xml.rels" to """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
            ${ (1..3).joinToString("") { "<Relationship Id=\"r$it\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide\" Target=\"slides/slide$it.xml\"/>" } }
            </Relationships>""",
        "ppt/slides/slide1.xml" to slide("First slide"),
        "ppt/slides/slide3.xml" to slide("Third slide")
    ))

    private fun slide(text: String): String = """<p:sld><p:cSld><p:spTree><p:sp><p:txBody>
        <a:p><a:r><a:t>$text</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld></p:sld>"""
}
