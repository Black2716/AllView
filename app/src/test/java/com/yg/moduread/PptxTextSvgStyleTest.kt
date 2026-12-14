package com.yg.moduread

import com.yg.moduread.format.PptxTextSvg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

/** 用最小 OOXML 片段验证文本样式，不依赖真实 PPTX 样本。 */
class PptxTextSvgStyleTest {

    @Test
    fun firstRunWithoutSizeInheritsParagraphDefaultSize() {
        val svg = render(
            """
            <a:p>
                <a:pPr><a:defRPr sz="4125"/></a:pPr>
                <a:r><a:rPr/><a:t>Inherited size</a:t></a:r>
            </a:p>
            """.trimIndent()
        )
        val run = renderedText(svg, "Inherited size")

        assertEquals("run 样式应输出在 tspan 上", "tspan", run.localName)
        // font-size 是以 pt 为单位的数值，不带单位后缀，也不能截成整数。
        assertEquals(
            "首个 run 应继承 a:defRPr 的 41.25pt",
            41.25, run.getAttribute("font-size").toDoubleOrNull() ?: Double.NaN, 0.0001
        )
    }

    @Test
    fun mixedRunStylesArePreservedOnIndividualTspans() {
        val svg = render(
            """
            <a:p>
                <a:r>
                    <a:rPr sz="1800" b="1"><a:solidFill><a:srgbClr val="AA1100"/></a:solidFill></a:rPr>
                    <a:t>Bold</a:t>
                </a:r>
                <a:r>
                    <a:rPr sz="2400" i="1"><a:solidFill><a:srgbClr val="0055CC"/></a:solidFill></a:rPr>
                    <a:t>Italic</a:t>
                </a:r>
                <a:r>
                    <a:rPr sz="3050" b="1" i="1"><a:solidFill><a:srgbClr val="228833"/></a:solidFill></a:rPr>
                    <a:t>Bold italic</a:t>
                </a:r>
                <a:r>
                    <a:rPr sz="1600"><a:solidFill><a:srgbClr val="333333"/></a:solidFill></a:rPr>
                    <a:t>Plain</a:t>
                </a:r>
            </a:p>
            """.trimIndent()
        )
        val spans = elements(svg, "tspan")

        assertEquals("每个 run 都应有独立的 tspan，不能合并样式", 4, spans.size)
        assertRunStyle(spans[0], "Bold", 18.0, "#aa1100", bold = true)
        assertRunStyle(spans[1], "Italic", 24.0, "#0055cc", italic = true)
        assertRunStyle(spans[2], "Bold italic", 30.5, "#228833", bold = true, italic = true)
        assertRunStyle(spans[3], "Plain", 16.0, "#333333")
    }

    @Test
    fun explicitBreakMovesFollowingRunToANewLine() {
        val svg = render(
            """
            <a:p>
                <a:r><a:rPr sz="2000"/><a:t>First line</a:t></a:r>
                <a:br/>
                <a:r><a:rPr sz="2000"/><a:t>Second line</a:t></a:r>
            </a:p>
            """.trimIndent()
        )
        val first = renderedText(svg, "First line")
        val second = renderedText(svg, "Second line")

        // 仅拆成两个 tspan 或插入普通换行字符，并不会让 SVG 实际换行。
        assertTrue("a:br 后的文字基线应低于前一行", baselineY(svg, second) > baselineY(svg, first))
    }

    private fun assertRunStyle(
        span: Element,
        text: String,
        size: Double,
        color: String,
        bold: Boolean = false,
        italic: Boolean = false
    ) {
        assertEquals(text, span.textContent)
        assertEquals(
            "$text 的字号应保留在 tspan 上",
            size, span.getAttribute("font-size").toDoubleOrNull() ?: Double.NaN, 0.0001
        )
        assertEquals("$text 的颜色应保留在 tspan 上", color, span.getAttribute("fill").lowercase())
        if (bold) {
            assertEquals("$text 应为粗体", "bold", span.getAttribute("font-weight"))
        } else {
            assertTrue("$text 不应继承其他 run 的粗体", span.getAttribute("font-weight") in listOf("", "normal"))
        }
        if (italic) {
            assertEquals("$text 应为斜体", "italic", span.getAttribute("font-style"))
        } else {
            assertTrue("$text 不应继承其他 run 的斜体", span.getAttribute("font-style") in listOf("", "normal"))
        }
    }

    private fun render(paragraph: String): Element {
        val shape = parse(
            """
            <p:sp xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                  xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                <p:txBody><a:bodyPr/><a:lstStyle/>$paragraph</p:txBody>
            </p:sp>
            """.trimIndent()
        )
        val svg = StringBuilder()
        PptxTextSvg.renderText(svg, shape, 10.0, 20.0, 600.0, 300.0) { null }
        return parse("<svg xmlns=\"http://www.w3.org/2000/svg\">$svg</svg>")
    }

    private fun parse(xml: String): Element = DocumentBuilderFactory.newInstance()
        .apply { isNamespaceAware = true }
        .newDocumentBuilder()
        .parse(InputSource(StringReader(xml)))
        .documentElement

    private fun elements(parent: Element, name: String): List<Element> {
        val nodes = parent.getElementsByTagNameNS("*", name)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun renderedText(svg: Element, text: String): Element {
        val match = elements(svg, "*").lastOrNull {
            it.localName in listOf("text", "tspan") && it.textContent == text
        }
        assertNotNull("SVG 应单独保留文字：$text，实际：${svg.textContent}", match)
        return match!!
    }

    private fun baselineY(svg: Element, target: Element): Double {
        var y = 0.0
        for (element in elements(svg, "*")) {
            if (element.localName !in listOf("text", "tspan")) continue
            if (element.localName == "text") y = 0.0
            element.getAttribute("y").toDoubleOrNull()?.let { y = it }
            // dy 相对当前文字位置累积；同时接受独立 text 或绝对 y 的换行。
            y += element.getAttribute("dy").toDoubleOrNull() ?: 0.0
            if (element === target) return y
        }
        throw AssertionError("未找到文字的 SVG 基线")
    }
}
