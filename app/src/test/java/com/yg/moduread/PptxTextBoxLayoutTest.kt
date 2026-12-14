package com.yg.moduread

import com.yg.moduread.format.PptxTextSvg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

/** 文本框先分行、再按内边距和 vertical anchor 放置，不依赖 Android 字体度量。 */
class PptxTextBoxLayoutTest {
    private val zeroInsets = "lIns=\"0\" tIns=\"0\" rIns=\"0\" bIns=\"0\""
    private val customInsets = "lIns=\"127000\" tIns=\"127000\" rIns=\"254000\" bIns=\"254000\""

    @Test
    fun explicitTopAnchorKeepsShortTextAtTopOfTallBox() {
        val line = lines(render(paragraph(run("Top anchored")), "anchor=\"t\" wrap=\"none\" $zeroInsets")).single()

        assertEquals(40.0, line.y, 0.01)
    }

    @Test
    fun allVerticalAnchorsUseTheInsetContentRectangle() {
        for ((anchor, expectedY) in listOf("t" to 50.0, "ctr" to 172.5, "b" to 295.0)) {
            val svg = render(paragraph(run("Short")), "anchor=\"$anchor\" wrap=\"none\" $customInsets")

            assertEquals(anchor, expectedY, lines(svg).single().y, 0.01)
            assertEquals(20.0, elements(svg, "text").single().getAttribute("x").toDouble(), 0.01)
        }
    }

    @Test
    fun omittedAnchorAndInsetsDefaultToTopWithDrawingMlMargins() {
        val svg = render(paragraph(run("Default")))

        assertEquals(43.6, lines(svg).single().y, 0.01)
        assertEquals(17.2, elements(svg, "text").single().getAttribute("x").toDouble(), 0.01)
    }

    @Test
    fun horizontalAlignmentAlsoUsesInsetWidth() {
        for ((align, expectedX) in listOf("l" to 20.0, "ctr" to 105.0, "r" to 190.0)) {
            val svg = render(paragraph(run("Short"), align), "anchor=\"t\" $customInsets", width = 200.0)

            assertEquals(align, expectedX, elements(svg, "text").single().getAttribute("x").toDouble(), 0.01)
        }
    }

    @Test
    fun bottomAnchorCountsConsecutiveAndTrailingHardBreaksBeforeFollowingParagraph() {
        val content = paragraph(run("First") + "<a:br/><a:br/>" + run("Second") + "<a:br/>") +
            paragraph(run("Last"))
        val rendered = lines(render(content, "anchor=\"b\" wrap=\"none\" $customInsets"))

        assertEquals(listOf("First", "Second", "Last"), rendered.map { it.text })
        assertEquals(195.0, rendered[0].y, 0.01)
        assertEquals(245.0, rendered[1].y, 0.01)
        assertEquals(295.0, rendered[2].y, 0.01)
    }

    @Test
    fun centerAnchorIncludesEmptyParagraphsInTotalHeight() {
        val content = paragraph(run("First")) + paragraph("") + paragraph(run("Last"))
        val rendered = lines(render(content, "anchor=\"ctr\" wrap=\"none\" $customInsets"))

        assertEquals(147.5, rendered.first().y, 0.01)
        assertEquals(197.5, rendered.last().y, 0.01)
    }

    @Test
    fun chineseSoftWrapUsesEffectiveWidthBeforeCenterOrBottomAnchoring() {
        // 72pt 框减去左右 10/20pt 内边距，仅剩 42pt；20pt 汉字每行约两个。
        for ((anchor, firstY) in listOf("ctr" to 147.5, "b" to 245.0)) {
            val rendered = lines(render(
                paragraph(run("中文文本布局")), "anchor=\"$anchor\" wrap=\"square\" $customInsets", width = 72.0
            ))

            assertEquals(listOf("中文", "文本", "布局"), rendered.map { it.text })
            assertEquals(anchor, firstY, rendered.first().y, 0.01)
            assertEquals(anchor, firstY + 50.0, rendered.last().y, 0.01)
        }
    }

    @Test
    fun softAndHardBreaksBothContributeToBottomAnchoredHeight() {
        val rendered = lines(render(
            paragraph(run("中文文本") + "<a:br/>" + run("结尾")),
            "anchor=\"b\" wrap=\"square\" $customInsets", width = 72.0
        ))

        assertEquals(listOf("中文", "文本", "结尾"), rendered.map { it.text })
        assertEquals(245.0, rendered.first().y, 0.01)
        assertEquals(295.0, rendered.last().y, 0.01)
    }

    @Test
    fun spaceWrappingKeepsWholeWordsAcrossRunsAndPreservesTheirStyles() {
        val content = paragraph(
            run("alpha be", "b=\"1\"", "AA1100") +
                run("ta", "sz=\"2400\" i=\"1\"", "0055CC") + run(" gamma")
        )
        val svg = render(content, "anchor=\"t\" wrap=\"square\" $customInsets", width = 110.0)
        val rendered = lines(svg)

        assertEquals(listOf("alpha ", "beta ", "gamma"), rendered.map { it.text })
        assertEquals("alpha beta gamma", svg.textContent)
        val be = elements(svg, "tspan").single { it.textContent == "be" }
        assertEquals("bold", be.getAttribute("font-weight"))
        assertEquals("#AA1100", be.getAttribute("fill"))
        val ta = elements(svg, "tspan").single { it.textContent == "ta" }
        assertEquals("italic", ta.getAttribute("font-style"))
        assertEquals("normal", ta.getAttribute("font-weight"))
        assertEquals("#0055CC", ta.getAttribute("fill"))
        assertEquals(24.0, ta.getAttribute("font-size").toDouble(), 0.01)
        assertEquals("preserve", elements(svg, "text").single().getAttribute("xml:space"))
    }

    @Test
    fun wrapNoneStillHonorsHardBreaksButNeverAddsSoftBreaks() {
        val rendered = lines(render(
            paragraph(run("中文文本布局") + "<a:br/>" + run("Second")),
            "anchor=\"t\" wrap=\"none\" $zeroInsets", width = 10.0
        ))

        assertEquals(listOf("中文文本布局", "Second"), rendered.map { it.text })
        assertEquals(25.0, rendered[1].y - rendered[0].y, 0.01)
    }

    @Test
    fun omittedWrapEnablesDeterministicWrappingAndLongWordFallback() {
        val content = paragraph(run("ABCDEFGHI"))
        val properties = "anchor=\"t\" $zeroInsets"
        val first = render(content, properties, width = 25.0)
        val second = render(content, properties, width = 25.0)

        assertEquals(listOf("AB", "CD", "EF", "GH", "I"), lines(first).map { it.text })
        assertEquals(first.textContent, second.textContent)
        assertEquals(lines(first).map { it.y }, lines(second).map { it.y })
    }

    @Test
    fun narrowContentWidthNeverSplitsSurrogatePairsOrCombiningMarks() {
        val cjk = "\uD840\uDC00中\uD840\uDC01文"
        val rendered = lines(render(paragraph(run(cjk)), "anchor=\"t\" $zeroInsets", width = 20.0))
        assertEquals(listOf("\uD840\uDC00", "中", "\uD840\uDC01", "文"), rendered.map { it.text })

        val accents = lines(render(paragraph(run("A\u0301B\u0301")), "anchor=\"t\" $zeroInsets", width = 13.0))
        assertEquals(listOf("A\u0301", "B\u0301"), accents.map { it.text })
    }

    @Test
    fun exhaustedInsetWidthAndVerticalOverflowKeepAStableTopStart() {
        val rendered = lines(render(
            paragraph(run("中文文")), "anchor=\"b\" $customInsets", width = 20.0, height = 40.0
        ))

        assertEquals(listOf("中", "文", "文"), rendered.map { it.text })
        assertEquals(50.0, rendered.first().y, 0.01)
        assertTrue(rendered.all { it.y.isFinite() })
    }

    @Test
    fun lineHeightUsesItsLargestRunRatherThanTheFirstParagraphSize() {
        val content = paragraph(run("Big", "sz=\"4000\"") + "<a:br/>" + run("Small", "sz=\"1000\"")) +
            paragraph(run("Last"))
        val rendered = lines(render(content, "anchor=\"b\" wrap=\"none\" $customInsets"))

        assertEquals(252.5, rendered[0].y, 0.01)
        assertEquals(272.5, rendered[1].y, 0.01)
        assertEquals(295.0, rendered[2].y, 0.01)
    }

    @Test
    fun ommlFractionStillUsesStructuredLatexSvgAndIsNotSoftWrapped() {
        val content = paragraph("""
            <m:oMath><m:f>
                <m:num><m:r><m:t>x</m:t></m:r></m:num>
                <m:den><m:r><m:t>y</m:t></m:r></m:den>
            </m:f></m:oMath>
        """.trimIndent())
        val narrow = render(content, "anchor=\"t\" $zeroInsets", width = 5.0)
        val wide = render(content, "anchor=\"t\" $zeroInsets", width = 300.0)

        assertEquals(listOf("x", "y"), elements(narrow, "text").map { it.textContent })
        assertTrue("分式横线不能退化为拼接字符", elements(narrow, "rect").isNotEmpty())
        assertEquals(0, elements(narrow, "tspan").size)
        assertEquals(narrow.textContent, wide.textContent)
        assertEquals(elements(narrow, "g").first().getAttribute("transform"),
            elements(wide, "g").first().getAttribute("transform"))
    }

    private fun paragraph(content: String, align: String = "l"): String =
        "<a:p><a:pPr algn=\"$align\"><a:defRPr sz=\"2000\"/></a:pPr>$content</a:p>"

    private fun run(text: String, properties: String = "", color: String? = null): String {
        val fill = color?.let { "<a:solidFill><a:srgbClr val=\"$it\"/></a:solidFill>" }.orEmpty()
        return "<a:r><a:rPr $properties>$fill</a:rPr><a:t>$text</a:t></a:r>"
    }

    private fun render(
        paragraphs: String,
        properties: String = "",
        width: Double = 300.0,
        height: Double = 300.0
    ): Element {
        val shape = parse("""
            <p:sp xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                  xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                  xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math">
                <p:txBody><a:bodyPr $properties/>$paragraphs</p:txBody>
            </p:sp>
        """.trimIndent())
        val svg = StringBuilder()
        PptxTextSvg.renderText(svg, shape, 10.0, 20.0, width, height) { null }
        return parse("<svg xmlns=\"http://www.w3.org/2000/svg\">$svg</svg>")
    }

    private data class Line(val y: Double, val text: String)

    private fun lines(svg: Element): List<Line> {
        val byBaseline = linkedMapOf<Double, StringBuilder>()
        for (text in elements(svg, "text")) {
            var baseline = text.getAttribute("y").toDouble()
            for (span in elements(text, "tspan")) {
                span.getAttribute("y").toDoubleOrNull()?.let { baseline = it }
                byBaseline.getOrPut(baseline) { StringBuilder() }.append(span.textContent)
            }
        }
        return byBaseline.map { (y, text) -> Line(y, text.toString()) }
    }

    private fun elements(parent: Element, name: String): List<Element> {
        val nodes = parent.getElementsByTagNameNS("*", name)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun parse(xml: String): Element = DocumentBuilderFactory.newInstance()
        .apply { isNamespaceAware = true }
        .newDocumentBuilder()
        .parse(InputSource(StringReader(xml)))
        .documentElement
}
