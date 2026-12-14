package com.yg.moduread

import com.yg.moduread.format.PptxAdapter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Public ZIP → deck seam: inheritance must happen before theme resolution. */
class PptxDeckInheritanceIntegrationTest {
    @Test
    fun inheritedBackgroundAndDecorationsUseTheCurrentSlideTheme() {
        val html = page()
        assertTrue("Master background must survive the adapter", html.contains("fill=\"#F0F1F2\""))
        assertTrue("Layout decoration must resolve its theme color", html.contains("fill=\"#126834\""))
        assertTrue("Layout text must precede slide text", html.indexOf("Layout decoration") in 0 until html.indexOf("Slide text"))
        assertFalse("Placeholder prompts are not slide content", html.contains("Master prompt"))
    }

    @Test
    fun slideCanHideInheritedDecorationsWithoutLosingItsBackground() {
        val html = page("showMasterSp=\"0\"")
        assertTrue(html.contains("fill=\"#F0F1F2\""))
        assertFalse(html.contains("Layout decoration"))
        assertTrue(html.contains("Slide text"))
    }

    @Test
    fun colorMapUsesMasterLayoutAndSlideOverridePrecedence() {
        assertTrue(page(colorMap = "<p:clrMap accent1=\"accent2\"/>")
            .contains("fill=\"#A02030\""))
        val layoutOverride = "<p:clrMapOvr><a:overrideClrMapping accent1=\"accent3\"/></p:clrMapOvr>"
        assertTrue(page(colorMap = "<p:clrMap accent1=\"accent2\"/>", layoutOverride = layoutOverride)
            .contains("fill=\"#2040A0\""))
        assertTrue(page(colorMap = "<p:clrMap accent1=\"accent2\"/>", layoutOverride = layoutOverride,
            slideOverride = "<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr>")
            .contains("fill=\"#A02030\""))
    }

    private fun page(attributes: String = "", colorMap: String = "", layoutOverride: String = "", slideOverride: String = ""): String {
        val deck = PptxAdapter.toDeck(TestFixtures.zipOfStrings(linkedMapOf(
            "ppt/slides/slide1.xml" to part("sld", shape("Slide text"), attributes = attributes, suffix = slideOverride),
            "ppt/slides/_rels/slide1.xml.rels" to relation("slideLayout", "../slideLayouts/layout.xml"),
            "ppt/slideLayouts/layout.xml" to part("sldLayout", shape("Layout decoration", color = "accent1"), suffix = layoutOverride),
            "ppt/slideLayouts/_rels/layout.xml.rels" to relation("slideMaster", "../slideMasters/master.xml"),
            "ppt/slideMasters/master.xml" to part("sldMaster", shape("Master prompt", placeholder = true),
                background = "<p:bg><p:bgPr><a:solidFill><a:schemeClr val=\"bg1\"/></a:solidFill></p:bgPr></p:bg>", suffix = colorMap),
            "ppt/slideMasters/_rels/master.xml.rels" to relation("theme", "../theme/palette.xml"),
            "ppt/theme/palette.xml" to """<a:theme xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                <a:themeElements><a:clrScheme name="test"><a:lt1><a:srgbClr val="F0F1F2"/></a:lt1>
                <a:accent1><a:srgbClr val="126834"/></a:accent1><a:accent2><a:srgbClr val="A02030"/></a:accent2>
                <a:accent3><a:srgbClr val="2040A0"/></a:accent3></a:clrScheme></a:themeElements></a:theme>"""
        )))
        assertNotNull(deck)
        return deck!!.pages.single()
    }

    private fun relation(type: String, target: String): String = """
        <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
        <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/$type" Target="$target"/>
        </Relationships>""".trimIndent()

    private fun part(kind: String, shapes: String, background: String = "", attributes: String = "", suffix: String = ""): String = """
        <p:$kind xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
            xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" $attributes>
        <p:cSld>$background<p:spTree>$shapes</p:spTree></p:cSld>$suffix</p:$kind>""".trimIndent()

    private fun shape(text: String, color: String = "", placeholder: Boolean = false): String = """
        <p:sp><p:nvSpPr><p:cNvPr id="2" name="$text"/><p:cNvSpPr/><p:nvPr>
        ${if (placeholder) "<p:ph type=\"title\"/>" else ""}</p:nvPr></p:nvSpPr>
        <p:spPr><a:xfrm><a:off x="127000" y="127000"/><a:ext cx="3810000" cy="635000"/></a:xfrm>
        <a:prstGeom prst="rect"/>${if (color.isNotEmpty()) "<a:solidFill><a:schemeClr val=\"$color\"/></a:solidFill>" else ""}</p:spPr>
        <p:txBody><a:bodyPr/><a:p><a:r><a:t>$text</a:t></a:r></a:p></p:txBody></p:sp>""".trimIndent()
}
