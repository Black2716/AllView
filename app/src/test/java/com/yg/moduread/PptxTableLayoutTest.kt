package com.yg.moduread

import com.yg.moduread.format.PptxSvg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

/** Public slide-to-SVG regressions for merged table geometry and shared text layout. */
class PptxTableLayoutTest {
    @Test
    fun horizontalMergeSpansGridColumnsAndRetainsTypographyAndCellAnchor() {
        val svg = render(table(
            columns = "<a:gridCol w=\"127000\"/><a:gridCol w=\"254000\"/><a:gridCol w=\"381000\"/><a:gridCol w=\"508000\"/>",
            rows = """
                <a:tr h="508000"><a:tc gridSpan="4">
                    ${cellText("主修课程", size = 2000, bold = true, align = "ctr")}
                    <a:tcPr anchor="ctr" marL="0" marR="0" marT="0" marB="0">
                        <a:lnT w="25400"><a:solidFill><a:srgbClr val="224018"/></a:solidFill></a:lnT>
                    </a:tcPr>
                </a:tc>
                <a:tc hMerge="1"><a:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r><a:t>ignored-h</a:t></a:r></a:p></a:txBody><a:tcPr/></a:tc>
                <a:tc hMerge="1"><a:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r><a:t>ignored-h</a:t></a:r></a:p></a:txBody><a:tcPr/></a:tc>
                <a:tc hMerge="1"><a:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r><a:t>ignored-h</a:t></a:r></a:p></a:txBody><a:tcPr/></a:tc>
                </a:tr>
            """
        ))
        val rect = elements(svg, "rect").last()
        val text = elements(svg, "text").single()
        val run = elements(svg, "tspan").single()
        val border = elements(svg, "line").single()

        assertEquals(100.0, rect.getAttribute("width").toDouble(), 0.01)
        assertEquals(20.0, run.getAttribute("font-size").toDouble(), 0.01)
        assertEquals("bold", run.getAttribute("font-weight"))
        assertEquals("middle", text.getAttribute("text-anchor"))
        assertEquals(60.0, text.getAttribute("x").toDouble(), 0.01)
        assertEquals("#224018", border.getAttribute("stroke"))
        assertEquals(2.0, border.getAttribute("stroke-width").toDouble(), 0.01)
        assertTrue(svg.textContent.contains("主修课程"))
        assertFalse(svg.textContent.contains("ignored-h"))
    }

    @Test
    fun tableCellAnchorMarginsAndParagraphSpacingReachSharedTextRenderer() {
        val svg = render(table(
            columns = "<a:gridCol w=\"1270000\"/>",
            rows = """
                <a:tr h="1270000"><a:tc>
                    <a:txBody><a:bodyPr/><a:lstStyle/><a:p><a:pPr algn="l"><a:spcBef><a:spcPts val="500"/></a:spcBef></a:pPr>
                        <a:r><a:rPr sz="1600"><a:solidFill><a:srgbClr val="AA1100"/></a:solidFill></a:rPr><a:t>Styled</a:t></a:r>
                    </a:p></a:txBody>
                    <a:tcPr anchor="ctr" marL="127000" marR="254000" marT="127000" marB="254000"/>
                </a:tc></a:tr>
            """
        ))
        val text = elements(svg, "text").single()
        val run = elements(svg, "tspan").single()

        assertEquals("start", text.getAttribute("text-anchor"))
        assertEquals(20.0, text.getAttribute("x").toDouble(), 0.01)
        // Cell anchor centers the complete block after its 5pt paragraph-before spacing.
        assertEquals(73.5, run.getAttribute("y").toDouble(), 0.01)
        assertEquals(16.0, run.getAttribute("font-size").toDouble(), 0.01)
        assertEquals("#AA1100", run.getAttribute("fill"))
    }

    @Test
    fun rowSpanCoversContinuationGeometryWithoutDrawingContinuationTextOrCell() {
        val svg = render(table(
            columns = "<a:gridCol w=\"635000\"/><a:gridCol w=\"635000\"/>",
            rows = """
                <a:tr h="254000"><a:tc rowSpan="2">
                    ${cellText("vertical", size = 1000, align = "l")}
                    <a:tcPr anchor="t" marL="0" marR="0" marT="0" marB="0"/>
                </a:tc><a:tc>${cellText("top", size = 1000, align = "l")}<a:tcPr/></a:tc></a:tr>
                <a:tr h="254000"><a:tc vMerge="1"><a:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r><a:t>ignored-v</a:t></a:r></a:p></a:txBody><a:tcPr/></a:tc>
                    <a:tc>${cellText("bottom", size = 1000, align = "l")}<a:tcPr marL="0" marR="0" marT="0" marB="0"/></a:tc></a:tr>
            """
        ))
        val rects = elements(svg, "rect").drop(1)

        assertEquals(3, rects.size)
        assertEquals(40.0, rects.first().getAttribute("height").toDouble(), 0.01)
        assertEquals(listOf("vertical", "top", "bottom"), elements(svg, "tspan").map { it.textContent })
        assertFalse(svg.textContent.contains("ignored-v"))
    }

    private fun cellText(text: String, size: Int, bold: Boolean = false, align: String): String = """
        <a:txBody><a:bodyPr/><a:lstStyle/><a:p><a:pPr algn="$align"/>
            <a:r><a:rPr sz="$size"${if (bold) " b=\"1\"" else ""}/><a:t>$text</a:t></a:r>
        </a:p></a:txBody>
    """.trimIndent()

    private fun table(columns: String, rows: String): String = """
        <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
            xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
            <p:cSld><p:spTree><p:graphicFrame>
                <p:xfrm><a:off x="127000" y="254000"/><a:ext cx="1270000" cy="2540000"/></p:xfrm>
                <a:graphic><a:graphicData><a:tbl><a:tblGrid>$columns</a:tblGrid>$rows</a:tbl></a:graphicData></a:graphic>
            </p:graphicFrame></p:spTree></p:cSld>
        </p:sld>
    """.trimIndent()

    private fun render(slide: String): Element {
        val html = requireNotNull(PptxSvg.toHtml(slide, 12192000L, 6858000L, { null }))
        val svg = requireNotNull(Regex("<svg\\b[\\s\\S]*?</svg>").find(html)).value
        return DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(InputSource(StringReader(svg))).documentElement
    }

    private fun elements(svg: Element, name: String): List<Element> {
        val nodes = svg.getElementsByTagNameNS("*", name)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }
}
