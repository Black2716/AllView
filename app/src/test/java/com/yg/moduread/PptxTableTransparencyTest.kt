package com.yg.moduread

import com.yg.moduread.format.PptxSvg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

/** Opacity stays in SVG so cells composite over the actual shapes beneath them, not the page color. */
class PptxTableTransparencyTest {
    @Test
    fun translucentCellRetainsSourceColorAndOpacityOverAGrayShapeOnAWhitePage() {
        val svg = render(fill("20000"))
        val cell = cellRect(svg)

        assertEquals("#36503E", cell.getAttribute("fill"))
        assertEquals(0.20, cell.getAttribute("fill-opacity").toDouble(), 0.00001)
        assertFalse("opacity must not also fade text or borders", cell.hasAttribute("opacity"))
        val rects = elements(svg, "rect")
        assertEquals("#FFFFFF", rects.first().getAttribute("fill"))
        assertEquals("#F2F2F2", rects[1].getAttribute("fill"))
        assertEquals("explicit run color is preserved", "#AA1100",
            elements(svg, "tspan").single().getAttribute("fill"))
    }

    @Test
    fun missingAndOpaqueAlphaRetainSourceColorWithFullOpacity() {
        for (alpha in listOf(null, "100000")) {
            val cell = cellRect(render(fill(alpha)))
            assertEquals("#36503E", cell.getAttribute("fill"))
            assertEquals(1.0, cell.getAttribute("fill-opacity").toDouble(), 0.00001)
        }
    }

    @Test
    fun fullyTransparentFillStillRetainsItsSourceColor() {
        val cell = cellRect(render(fill("0")))
        assertEquals("#36503E", cell.getAttribute("fill"))
        assertEquals(0.0, cell.getAttribute("fill-opacity").toDouble(), 0.00001)
    }

    @Test
    fun missingAndNoFillDoNotPaintAnOpaqueBackground() {
        for (properties in listOf("", "<a:noFill/>")) {
            val cell = cellRect(render(properties))
            assertEquals("none", cell.getAttribute("fill"))
            assertFalse(cell.hasAttribute("fill-opacity"))
        }
    }

    @Test
    fun invalidAlphaDefaultsToOpaqueAndNumericAlphaIsClamped() {
        for ((alpha, opacity) in listOf("bad" to 1.0, "NaN" to 1.0, "-1" to 0.0, "120000" to 1.0)) {
            val cell = cellRect(render(fill(alpha)))
            assertEquals("#36503E", cell.getAttribute("fill"))
            assertEquals(opacity, cell.getAttribute("fill-opacity").toDouble(), 0.00001)
        }
    }

    private fun fill(alpha: String?): String = """
        <a:solidFill><a:srgbClr val="36503E">${alpha?.let { "<a:alpha val=\"$it\"/>" }.orEmpty()}</a:srgbClr></a:solidFill>
    """.trimIndent()

    private fun cellRect(svg: Element): Element = elements(svg, "rect").last()

    private fun elements(svg: Element, name: String): List<Element> {
        val nodes = svg.getElementsByTagNameNS("*", name)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun render(properties: String): Element {
        val html = requireNotNull(PptxSvg.toHtml(
            slideXml = """
                <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                    xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                    <p:cSld><p:bg><p:bgPr><a:solidFill><a:srgbClr val="FFFFFF"/></a:solidFill></p:bgPr></p:bg>
                    <p:spTree>
                        <p:sp><p:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="1270000" cy="1270000"/></a:xfrm>
                            <a:prstGeom prst="rect"/><a:solidFill><a:srgbClr val="F2F2F2"/></a:solidFill>
                        </p:spPr></p:sp>
                        <p:graphicFrame><p:xfrm><a:off x="0" y="0"/><a:ext cx="1270000" cy="1270000"/></p:xfrm>
                            <a:graphic><a:graphicData><a:tbl><a:tblGrid><a:gridCol w="1270000"/></a:tblGrid>
                                <a:tr h="1270000"><a:tc><a:txBody><a:bodyPr/><a:lstStyle/><a:p>
                                    <a:r><a:rPr sz="1600"><a:solidFill><a:srgbClr val="AA1100"/></a:solidFill></a:rPr><a:t>Readable</a:t></a:r>
                                </a:p></a:txBody><a:tcPr>$properties</a:tcPr></a:tc></a:tr>
                            </a:tbl></a:graphicData></a:graphic>
                        </p:graphicFrame>
                    </p:spTree></p:cSld>
                </p:sld>
            """.trimIndent(),
            widthEmu = 12192000L,
            heightEmu = 6858000L,
            imageResolver = { null }
        ))
        val svg = requireNotNull(Regex("<svg\\b[\\s\\S]*?</svg>").find(html)).value
        return DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(InputSource(StringReader(svg))).documentElement
    }
}
