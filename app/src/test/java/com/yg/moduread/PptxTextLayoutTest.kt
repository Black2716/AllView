package com.yg.moduread

import com.yg.moduread.format.PptxSvg
import org.junit.Assert.assertTrue
import org.junit.Test

class PptxTextLayoutTest {
    @Test
    fun topAnchoredTextDoesNotDriftToMiddleOfTallBox() {
        val html = PptxSvg.toHtml(
            """<p:sld><p:cSld><p:spTree><p:sp>
                <p:spPr><a:xfrm><a:off x="127000" y="254000"/>
                    <a:ext cx="3810000" cy="3810000"/></a:xfrm></p:spPr>
                <p:txBody><a:bodyPr anchor="t" wrap="none" lIns="0" tIns="0" rIns="0" bIns="0"/>
                <a:p><a:r><a:rPr sz="2000"/><a:t>Top anchored</a:t></a:r></a:p></p:txBody>
            </p:sp></p:spTree></p:cSld></p:sld>""",
            12192000, 6858000, { null }
        )!!
        val baseline = Regex("<text[^>]* y=\"([0-9.]+)\"").find(html)
            ?.groupValues?.get(1)?.toDouble()
        assertTrue("Top-anchored baseline must stay near y=20, not middle of 300pt box: $html",
            baseline != null && baseline in 20.0..45.0)
    }
}
