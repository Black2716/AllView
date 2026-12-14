package com.yg.moduread

import com.yg.moduread.format.PptxSvg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

class PptxDrawingEffectsTest {
    private val image = "image/png" to
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aX1sAAAAASUVORK5CYII="
    private val transform = "<a:xfrm><a:off x=\"127000\" y=\"254000\"/>" +
        "<a:ext cx=\"1270000\" cy=\"762000\"/></a:xfrm>"
    private val fill = "<a:blipFill><a:blip r:embed=\"image\"/><a:stretch><a:fillRect/></a:stretch></a:blipFill>"

    @Test
    fun connectorsKeepZeroHeightDashedLinesAndTheirOvalEndings() {
        val root = render("""
            <p:cxnSp><p:spPr>
              <a:xfrm><a:off x="127000" y="254000"/><a:ext cx="1270000" cy="0"/></a:xfrm>
              <a:prstGeom prst="line"/><a:ln w="25400"><a:solidFill><a:srgbClr val="224422"/></a:solidFill>
                <a:prstDash val="dash"/><a:tailEnd type="oval"/></a:ln>
            </p:spPr></p:cxnSp>
        """)
        val line = elements(root, "line").single()
        assertEquals("20.00", line.getAttribute("y1"))
        assertEquals("20.00", line.getAttribute("y2"))
        assertEquals("#224422", line.getAttribute("stroke"))
        assertEquals("2.00", line.getAttribute("stroke-width"))
        assertTrue(line.getAttribute("stroke-dasharray").isNotEmpty())
        assertTrue(line.getAttribute("marker-end").startsWith("url(#"))
        assertEquals(1, elements(root, "marker").size)
    }

    @Test
    fun imageEffectsKeepTheStoredWatermarkOpacityAndPictureOutline() {
        val root = render("""
            <p:pic><p:blipFill><a:blip r:embed="image"><a:alphaModFix amt="7500"/></a:blip>
              <a:stretch><a:fillRect/></a:stretch></p:blipFill><p:spPr>$transform
              <a:ln w="12700"><a:solidFill><a:srgbClr val="005544"/></a:solidFill></a:ln>
            </p:spPr></p:pic>
        """)
        assertEquals(0.075, elements(root, "image").single().getAttribute("opacity").toDouble(), 0.0001)
        val border = elements(root, "rect").single { it.getAttribute("stroke") == "#005544" }
        assertEquals("none", border.getAttribute("fill"))
    }

    @Test
    fun relationshipPrefixDoesNotHaveToBeTheLiteralLetterR() {
        val root = render("""
            <p:pic><p:blipFill><a:blip xmlns:rel="http://schemas.openxmlformats.org/officeDocument/2006/relationships"
              rel:embed="image"/></p:blipFill><p:spPr>$transform</p:spPr></p:pic>
        """)
        assertEquals(1, elements(root, "image").size)
    }

    @Test
    fun imageFilledShapesAndSlideBackgroundsAreNotSilentlyDiscarded() {
        val root = render("<p:sp><p:spPr>$transform<a:prstGeom prst=\"ellipse\"/>$fill</p:spPr></p:sp>",
            background = "<p:bg><p:bgPr>$fill</p:bgPr></p:bg>")
        assertEquals(2, elements(root, "image").size)
        assertTrue("A background image definition must actually be painted",
            elements(root, "rect").any { it.getAttribute("fill").startsWith("url(#") })
        val ellipse = elements(root, "ellipse").single()
        assertTrue(ellipse.getAttribute("fill").startsWith("url(#"))
        assertEquals(2, elements(root, "pattern").size)
        val shapePattern = elements(root, "pattern").single { it.getAttribute("x") == "10.00" }
        val shapeImage = elements(shapePattern, "image").single()
        assertEquals("0.00", shapeImage.getAttribute("x"))
        assertEquals("0.00", shapeImage.getAttribute("y"))
        assertEquals("0 0 100.00 60.00", shapePattern.getAttribute("viewBox"))
    }

    @Test
    fun missingImageFillFallsBackWithoutLeavingAnUnresolvedPaintServer() {
        val root = render("<p:sp><p:spPr>$transform<a:prstGeom prst=\"rect\"/>$fill</p:spPr></p:sp>",
            resolver = { null })
        assertTrue(elements(root, "image").isEmpty())
        assertTrue(elements(root, "pattern").isEmpty())
        assertTrue(elements(root, "rect").none { it.getAttribute("fill").startsWith("url(#") })
    }

    @Test
    fun malformedOpacityFallsBackAndExplicitNoLineNeverDrawsABorder() {
        val root = render("""
            <p:pic><p:blipFill><a:blip r:embed="image"><a:alphaModFix amt="NaN"/></a:blip></p:blipFill>
              <p:spPr>$transform<a:ln><a:noFill/></a:ln></p:spPr></p:pic>
        """)
        assertEquals("", elements(root, "image").single().getAttribute("opacity"))
        assertTrue(elements(root, "rect").none { it.hasAttribute("stroke") })
    }

    private fun render(
        content: String,
        background: String = "",
        resolver: (String) -> Pair<String, String>? = { image }
    ): Element {
        val html = PptxSvg.toHtml("""
            <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
              xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
              xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <p:cSld>$background<p:spTree>$content</p:spTree></p:cSld>
            </p:sld>
        """, 12192000, 6858000, resolver)!!
        val svg = html.substring(html.indexOf("<svg"), html.lastIndexOf("</svg>") + 6)
        return DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(InputSource(StringReader(svg))).documentElement
    }

    private fun elements(parent: Element, name: String): List<Element> {
        val nodes = parent.getElementsByTagNameNS("*", name)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }
}
