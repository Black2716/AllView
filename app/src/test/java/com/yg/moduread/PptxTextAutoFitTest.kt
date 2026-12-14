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

class PptxTextAutoFitTest {
    @Test
    fun normAutoFitFontScaleScalesEveryRunAndAffectsWrapping() {
        val svg = render(
            paragraph(run("中文", 1000) + run("ABC", 2000)),
            normAutoFit = "fontScale=\"75.000%\"",
            width = 40,
            wrap = "square"
        )

        assertEquals(listOf(7.5, 15.0), textSpans(svg).map { it.getAttribute("font-size").toDouble() })
        assertEquals("Font scaling must happen before wrapping", listOf("中文", "ABC"),
            textSpans(svg).map { it.textContent })
        assertBaselines(svg, 15.0)
    }

    @Test
    fun integerFontScaleScalesExplicitAndInheritedFontSizesExactlyOnce() {
        val svg = render(paragraph(run("Scaled", 2000) + "<a:r><a:t>Inherited</a:t></a:r>"),
            normAutoFit = "fontScale=\"80000\"")

        assertEquals(listOf(16.0, 16.0), textSpans(svg).map { it.getAttribute("font-size").toDouble() })
        assertBaselines(svg, 16.0)
    }

    @Test
    fun normalAutoFitReducesOnlyPercentageLineSpacing() {
        val percent = render(
            paragraph(run("First") + "<a:br/>" + run("Second"),
                "<a:lnSpc><a:spcPct val=\"150000\"/></a:lnSpc>"),
            normAutoFit = "lnSpcReduction=\"20.000%\""
        )
        // 20pt × (150% - 20%) = 26pt，第二基线为 20 + 26 = 46pt。
        assertBaselines(percent, 20.0, 46.0)

        val integerReduction = render(
            paragraph(run("First") + "<a:br/>" + run("Second"),
                "<a:lnSpc><a:spcPct val=\"150000\"/></a:lnSpc>"),
            normAutoFit = "lnSpcReduction=\"20000\""
        )
        assertBaselines(integerReduction, 20.0, 46.0)

        val points = render(
            paragraph(run("First") + "<a:br/>" + run("Second"),
                "<a:lnSpc><a:spcPts val=\"1500\"/></a:lnSpc>"),
            normAutoFit = "lnSpcReduction=\"50.000%\""
        )
        assertBaselines(points, 20.0, 35.0)

        val scaledPoints = render(
            paragraph(run("First") + "<a:br/>" + run("Second"),
                "<a:lnSpc><a:spcPts val=\"1500\"/></a:lnSpc>"),
            normAutoFit = "fontScale=\"50000\" lnSpcReduction=\"50000\""
        )
        assertBaselines(scaledPoints, 10.0, 25.0)

        val spacedParagraph = paragraph(run("First") + "<a:br/>" + run("Second"), """
            <a:lnSpc><a:spcPct val="150000"/></a:lnSpc>
            <a:spcBef><a:spcPts val="200"/></a:spcBef>
            <a:spcAft><a:spcPts val="300"/></a:spcAft>
        """)
        for ((anchor, expected) in listOf(
            "t" to doubleArrayOf(12.0, 25.0),
            "ctr" to doubleArrayOf(46.5, 59.5),
            "b" to doubleArrayOf(81.0, 94.0)
        )) {
            assertBaselines(render(spacedParagraph, anchor = anchor, height = 100,
                normAutoFit = "fontScale=\"50000\" lnSpcReduction=\"20000\""), *expected)
        }

        // 减量可大于原行距，但不能形成负行高；无显式百分比行距时不猜测减量。
        val zero = render(paragraph(run("First") + "<a:br/>" + run("Second"),
            "<a:lnSpc><a:spcPct val=\"150000\"/></a:lnSpc>"),
            normAutoFit = "lnSpcReduction=\"200000\"")
        assertBaselines(zero, 20.0, 20.0)
        val implicit = render(paragraph(run("First") + "<a:br/>" + run("Second")),
            normAutoFit = "lnSpcReduction=\"20000\"")
        assertBaselines(implicit, 20.0, 45.0)
    }

    @Test
    fun malformedAutoFitValuesFallbackIndependentlyFromValidAttributes() {
        val paragraph = paragraph(run("First") + "<a:br/>" + run("Second"),
            "<a:lnSpc><a:spcPct val=\"150000\"/></a:lnSpc>")

        val validReduction = render(paragraph, normAutoFit =
            "fontScale=\"bad\" lnSpcReduction=\"20.000%\"")
        assertEquals(listOf(20.0), textSpans(validReduction).take(1)
            .map { it.getAttribute("font-size").toDouble() })
        assertBaselines(validReduction, 20.0, 46.0)

        for (invalidFont in listOf("", "bad", "0", "999", "100001", "-1", "0.5%", "101%",
            "NaN", "Infinity", "1e4", "12.5", "2147483648")) {
            val svg = render(paragraph,
                normAutoFit = "fontScale=\"$invalidFont\" lnSpcReduction=\"20000\"")
            assertEquals("Invalid fontScale=$invalidFont", listOf(20.0, 20.0),
                textSpans(svg).map { it.getAttribute("font-size").toDouble() })
            assertBaselines(svg, 20.0, 46.0)
        }

        for (invalidReduction in listOf("", "bad", "-1", "13200001", "13200.001%",
            "NaN", "Infinity", "1e4", "12.5", "2147483648")) {
            val svg = render(paragraph,
                normAutoFit = "fontScale=\"80000\" lnSpcReduction=\"$invalidReduction\"")
            assertEquals("Invalid lnSpcReduction=$invalidReduction", listOf(16.0, 16.0),
                textSpans(svg).map { it.getAttribute("font-size").toDouble() })
            assertBaselines(svg, 16.0, 40.0)
        }

        for (norm in listOf(null, "")) {
            val svg = render(paragraph, normAutoFit = norm, width = 1, height = 1)
            assertEquals(listOf(20.0), textSpans(svg).take(1)
                .map { it.getAttribute("font-size").toDouble() })
            assertBaselines(svg, 20.0, 50.0)
        }
    }

    @Test
    fun explicitFontScaleCoexistsWithWrappingAndVerticalTextLayout() {
        for (vertical in listOf("vert", "eaVert", "vert270")) {
            val svg = render(
                paragraph(run("CONTENT", 1000)),
                normAutoFit = "fontScale=\"50.000%\"",
                width = 20,
                height = 100,
                wrap = "square",
                vertical = vertical
            )

            assertEquals(listOf("CONTENT"), textSpans(svg).map { it.textContent })
            assertEquals(listOf(5.0), textSpans(svg).map { it.getAttribute("font-size").toDouble() })
            assertBaselines(svg, 5.0)
            val rotation = if (vertical == "vert270") "rotate(-90)" else "rotate(90)"
            assertTrue("normAutofit must not remove the existing vertical transform",
                svg.getElementsByTagNameNS("*", "g").let { nodes ->
                    (0 until nodes.length).any { (nodes.item(it) as Element).getAttribute("transform").endsWith(rotation) }
                })
        }
        val overflow = render(paragraph(run("CONTENT", 1000)),
            normAutoFit = "fontScale=\"50000\"", width = 1, height = 1)
        assertEquals(listOf(5.0), textSpans(overflow).map { it.getAttribute("font-size").toDouble() })
        assertFalse("Explicit font scaling does not enable guessed global fitting",
            textSpans(overflow).any { it.getAttribute("font-size").toDouble() < 5.0 })
    }

    private fun paragraph(content: String, paragraphProperties: String = ""): String = """
        <a:p><a:pPr>$paragraphProperties<a:defRPr sz="2000"/></a:pPr>$content</a:p>
    """.trimIndent()

    private fun run(text: String, size: Int = 2000): String =
        "<a:r><a:rPr sz=\"$size\"/><a:t>$text</a:t></a:r>"

    private fun render(
        paragraph: String,
        normAutoFit: String? = null,
        width: Long = 300,
        height: Long = 200,
        wrap: String = "none",
        vertical: String = "horz",
        anchor: String = "t"
    ): Element {
        val autoFitElement = normAutoFit?.let { "<a:normAutofit $it/>" }.orEmpty()
        val slideXml = """
            <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                   xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                <p:cSld><p:spTree><p:sp>
                    <p:spPr><a:xfrm><a:off x="0" y="0"/>
                        <a:ext cx="${width * 12700}" cy="${height * 12700}"/></a:xfrm></p:spPr>
                    <p:txBody><a:bodyPr anchor="$anchor" wrap="$wrap" vert="$vertical"
                        lIns="0" tIns="0" rIns="0" bIns="0">$autoFitElement</a:bodyPr>
                        <a:lstStyle/>$paragraph
                    </p:txBody>
                </p:sp></p:spTree></p:cSld></p:sld>
        """.trimIndent()
        val html = requireNotNull(PptxSvg.toHtml(slideXml, 12192000, 6858000, { null }))
        val svg = Regex("<svg\\b[\\s\\S]*?</svg>").find(html)?.value
        return DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(InputSource(StringReader(requireNotNull(svg)))).documentElement
    }

    private fun textSpans(svg: Element): List<Element> {
        val nodes = svg.getElementsByTagNameNS("*", "tspan")
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun assertBaselines(svg: Element, vararg expected: Double) {
        val actual = textSpans(svg).filter { it.hasAttribute("y") }
            .map { it.getAttribute("y").toDouble() }
        assertEquals("SVG baselines: $actual", expected.size, actual.size)
        expected.forEachIndexed { index, y -> assertEquals("baseline $index", y, actual[index], 0.01) }
    }
}
