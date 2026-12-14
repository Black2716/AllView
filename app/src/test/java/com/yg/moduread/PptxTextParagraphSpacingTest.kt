package com.yg.moduread

import com.yg.moduread.format.PptxSvg
import com.yg.moduread.format.PptxAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

/** 从原始 DrawingML 进入 SVG，断言实际基线而不是只检查 spacing 属性。 */
class PptxTextParagraphSpacingTest {
    @Test
    fun satpTitleStaysOnItsIntendedSingleLineInsteadOfOverlappingTheNextShape() {
        val bytes = TestFixtures.readFixtureBytes("sample/regress/SATP_数理逻辑论文汇报_西工大高清校徽版.pptx")
        assumeTrue("真实 SATP PPTX 样本缺失，跳过标题排版回归", bytes != null)
        val firstPage = PptxAdapter.toDeck(bytes!!)!!.pages.first()
        val svgText = firstPage.substringAfter("<svg").substringAfter('>').substringBeforeLast("</svg>")
        val root = parse(
            "<svg xmlns=\"http://www.w3.org/2000/svg\" " +
                "xmlns:xlink=\"http://www.w3.org/1999/xlink\">$svgText</svg>"
        )
        val title = elements(root, "text").single { it.textContent.startsWith("Steering Aesop") }

        assertEquals("Steering Aesop for Theorem Proving:", title.textContent)
        assertEquals("A one-line title must not wrap into the subtitle's fixed box", 1,
            elements(title, "tspan").count { it.hasAttribute("y") })
    }

    @Test
    fun pointLineSpacingAndParagraphBeforeUseHundredthsOfAPoint() {
        val svg = render(paragraph(
            run("First") + "<a:br/>" + run("Second"),
            """<a:lnSpc><a:spcPts val="1500"/></a:lnSpc>
                <a:spcBef><a:spcPts val="1200"/></a:spcBef>"""
        ))

        // 框顶 y=20；段前 12pt；字号 10pt；固定行距 15pt。
        assertBaselines(svg, 42.0, 57.0)
    }

    @Test
    fun percentLineSpacingUsesFontSizeNotTheDefaultLineHeight() {
        val svg = render(paragraph(
            run("First") + "<a:br/>" + run("Second"),
            "<a:lnSpc><a:spcPct val=\"150000\"/></a:lnSpc>"
        ))

        // 10pt × 150% = 15pt，不能把缺省 12.5pt 再乘 150%。
        assertBaselines(svg, 30.0, 45.0)
    }

    @Test
    fun fixedLineSpacingCanBeSmallerThanTheLargestRun() {
        val svg = render(paragraph(
            run("First", 1000) + run("Large", 2000) + "<a:br/>" + run("Second", 2000),
            "<a:lnSpc><a:spcPts val=\"1500\"/></a:lnSpc>"
        ))

        assertBaselines(svg, 40.0, 55.0)
    }

    @Test
    fun fractionalPointSpacingIsNotRoundedToWholePoints() {
        val svg = render(paragraph(
            run("First") + "<a:br/>" + run("Second"),
            """<a:lnSpc><a:spcPts val="1505"/></a:lnSpc>
                <a:spcBef><a:spcPts val="1250"/></a:spcBef>"""
        ))

        assertBaselines(svg, 42.5, 57.55)
    }

    @Test
    fun percentLineSpacingUsesEachLinesLargestRunRatherThanParagraphDefault() {
        val content = paragraph(
            run("Small", 1000) + run("Large", 2000) + "<a:br/>" + run("Small again", 1000),
            "<a:lnSpc><a:spcPct val=\"150000\"/></a:lnSpc>", size = 4000
        ) + paragraph(run("Next"))

        // 首行的最大 run 是 20pt，次行是 10pt；40pt 段落缺省不能覆盖实际 run。
        assertBaselines(render(content), 40.0, 60.0, 75.0)
    }

    @Test
    fun percentParagraphBeforeAndAfterUseTheLargestRun() {
        val content = paragraph(
            run("Small", 1000) + run("Large", 2000),
            """<a:lnSpc><a:spcPct val="150000"/></a:lnSpc>
                <a:spcBef><a:spcPct val="50000"/></a:spcBef>
                <a:spcAft><a:spcPct val="25000"/></a:spcAft>""", size = 4000
        ) + paragraph(run("Next"))

        // 最大 run 20pt：段前 10pt、行高 30pt、段后 5pt。
        assertBaselines(render(content), 50.0, 75.0)
    }

    @Test
    fun paragraphAfterAndFollowingBeforeAreBothAppliedWithoutCollapsing() {
        assertBaselines(render(spacedParagraphs()), 42.0, 57.0, 81.0)
    }

    @Test
    fun allVerticalAnchorsIncludeSpacingAndInsetsInTotalBlockHeight() {
        // 段落总高 67.5pt；200pt 框减去上下 5/15pt 内边距，还剩 112.5pt。
        val insets = "lIns=\"0\" tIns=\"63500\" rIns=\"0\" bIns=\"190500\""
        for ((anchor, expected) in listOf(
            "t" to doubleArrayOf(47.0, 62.0, 86.0),
            "ctr" to doubleArrayOf(103.25, 118.25, 142.25),
            "b" to doubleArrayOf(159.5, 174.5, 198.5)
        )) {
            val svg = render(spacedParagraphs(), anchor = anchor, insets = insets)
            assertBaselines(svg, *expected)
        }
    }

    @Test
    fun softWrappedLinesUseSpacingBeforeBottomAnchoring() {
        val content = paragraph(
            run("中文文本布局"),
            """<a:lnSpc><a:spcPct val="150000"/></a:lnSpc>
                <a:spcBef><a:spcPts val="1200"/></a:spcBef>
                <a:spcAft><a:spcPts val="300"/></a:spcAft>"""
        ) + paragraph(run("End"))
        val svg = render(content, anchor = "b", wrap = "square", width = 20)

        assertEquals(listOf("中文", "文本", "布局", "End"), elements(svg, "tspan").map { it.textContent })
        assertBaselines(svg, 169.5, 184.5, 199.5, 217.5)
    }

    @Test
    fun emptyLinesTrailingBreaksAndEmptyParagraphsStillConsumeSpacing() {
        val content = paragraph(
            run("First") + "<a:br/><a:br/>" + run("Second") + "<a:br/>",
            """<a:lnSpc><a:spcPts val="1500"/></a:lnSpc>
                <a:spcBef><a:spcPts val="200"/></a:spcBef>
                <a:spcAft><a:spcPts val="400"/></a:spcAft>"""
        ) + paragraph("", """
            <a:lnSpc><a:spcPts val="1200"/></a:lnSpc>
            <a:spcBef><a:spcPts val="300"/></a:spcBef>
            <a:spcAft><a:spcPts val="500"/></a:spcAft>
        """) + paragraph(run("Last"))

        // 20 + (2 + 4×15 + 4) + (3 + 12 + 5) + 10 = 116pt.
        assertBaselines(render(content), 32.0, 62.0, 116.0)
    }

    @Test
    fun percentSpacingOnEmptyParagraphUsesItsDefaultFontSize() {
        val content = paragraph("", """
            <a:spcBef><a:spcPct val="100000"/></a:spcBef>
            <a:spcAft><a:spcPct val="50000"/></a:spcAft>
        """) + paragraph(run("Next"))

        assertBaselines(render(content), 57.5)
    }

    @Test
    fun overflowingSpacingDoesNotPushCenterOrBottomAnchoredStartAboveTheBox() {
        val content = paragraph(
            run("First") + "<a:br/>" + run("Second"),
            """<a:lnSpc><a:spcPts val="1500"/></a:lnSpc>
                <a:spcBef><a:spcPts val="1200"/></a:spcBef>"""
        )
        for (anchor in listOf("t", "ctr", "b")) {
            assertBaselines(render(content, anchor = anchor, height = 20), 42.0, 57.0)
        }
    }

    @Test
    fun omittedOrMalformedSpacingKeepsTheExistingLineHeightAndZeroParagraphGaps() {
        val invalid = listOf("-1", "", "bad", "NaN", "Infinity", "2147483648", "12.5")
        val spacings = listOf("", "<a:lnSpc/><a:spcBef/><a:spcAft/>") + invalid.map { value ->
            """<a:lnSpc><a:spcPts val="$value"/></a:lnSpc>
                <a:spcBef><a:spcPct val="$value"/></a:spcBef>
                <a:spcAft><a:spcPts val="$value"/></a:spcAft>"""
        }
        for (spacing in spacings) {
            val content = paragraph(run("First") + "<a:br/>" + run("Second"), spacing) +
                paragraph(run("Next"))
            assertBaselines(render(content), 30.0, 42.5, 55.0)
        }
    }

    @Test
    fun zeroSpacingIsNotTreatedAsMissing() {
        val content = paragraph(run("First") + "<a:br/>" + run("Second"), """
            <a:lnSpc><a:spcPct val="0"/></a:lnSpc>
            <a:spcBef><a:spcPts val="0"/></a:spcBef>
            <a:spcAft><a:spcPct val="0"/></a:spcAft>
        """) + paragraph(run("Next"))

        assertBaselines(render(content), 30.0, 30.0, 30.0)
    }

    @Test
    fun paragraphLevelsSelectTheirOwnListDefaultRunStyle() {
        val listStyle = """
            <a:lvl1pPr><a:defRPr sz="1000"/></a:lvl1pPr>
            <a:lvl2pPr><a:defRPr sz="2000"/></a:lvl2pPr>
            <a:lvl9pPr><a:defRPr sz="3000"/></a:lvl9pPr>
        """
        val paragraphs = """
            <a:p><a:r><a:t>Level zero</a:t></a:r></a:p>
            <a:p><a:pPr lvl="1"/><a:r><a:t>Level one</a:t></a:r></a:p>
            <a:p><a:pPr lvl="8"/><a:r><a:t>Level eight</a:t></a:r></a:p>
        """
        val svg = render(paragraphs, listStyle = listStyle)

        assertEquals(listOf(10.0, 20.0, 30.0),
            elements(svg, "tspan").map { it.getAttribute("font-size").toDouble() })
        assertBaselines(svg, 30.0, 52.5, 87.5)
    }

    @Test
    fun runThenParagraphThenListStylesCascadePerAttribute() {
        val listStyle = """
            <a:lvl1pPr><a:defRPr sz="2800" b="1" i="1">
                <a:solidFill><a:srgbClr val="AA1100"/></a:solidFill>
            </a:defRPr></a:lvl1pPr>
        """
        val content = """
            <a:p><a:pPr><a:defRPr sz="2000" b="0"/></a:pPr>
                <a:r><a:rPr i="0"/><a:t>Paragraph size</a:t></a:r>
                <a:r><a:rPr sz="2400"><a:solidFill><a:srgbClr val="0055CC"/></a:solidFill></a:rPr>
                    <a:t>Run size</a:t></a:r>
            </a:p>
            <a:p><a:r><a:t>List size</a:t></a:r></a:p>
        """
        val svg = render(content, listStyle = listStyle)
        val spans = elements(svg, "tspan")

        assertEquals(listOf(20.0, 24.0, 28.0), spans.map { it.getAttribute("font-size").toDouble() })
        assertEquals(listOf("normal", "normal", "bold"), spans.map { it.getAttribute("font-weight") })
        assertEquals(listOf("normal", "italic", "italic"), spans.map { it.getAttribute("font-style") })
        assertEquals(listOf("#AA1100", "#0055CC", "#AA1100"), spans.map { it.getAttribute("fill") })
        assertBaselines(svg, 44.0, 78.0)
    }

    @Test
    fun listDefaultSizeAlsoDrivesPercentSpacingAndEmptyParagraphHeight() {
        val content = """
            <a:p><a:pPr><a:lnSpc><a:spcPct val="150000"/></a:lnSpc>
                <a:spcBef><a:spcPct val="50000"/></a:spcBef></a:pPr>
                <a:r><a:t>First</a:t></a:r><a:br/><a:r><a:t>Second</a:t></a:r>
            </a:p><a:p/>
            <a:p><a:r><a:t>After empty paragraph</a:t></a:r></a:p>
        """
        val svg = render(content, listStyle = "<a:lvl1pPr><a:defRPr sz=\"1000\"/></a:lvl1pPr>")

        assertBaselines(svg, 35.0, 50.0, 77.5)
    }

    @Test
    fun invalidLevelsUseLevelZeroButMissingValidLevelDoesNotBorrowOtherLevels() {
        val listStyle = "<a:lvl1pPr><a:defRPr sz=\"1000\"/></a:lvl1pPr>"
        for (level in listOf("-1", "9", "bad")) {
            val svg = render("<a:p><a:pPr lvl=\"$level\"/>${run("Fallback")}</a:p>", listStyle = listStyle)
            assertBaselines(svg, 30.0)
        }
        val missing = render("<a:p><a:pPr lvl=\"2\"/>${run("No level three style")}</a:p>", listStyle = listStyle)
        assertBaselines(missing, 38.0)
    }

    @Test
    fun verticalModesSwapInsetDimensionsBeforeWrappingAndRotateOnlyText() {
        val insets = "lIns=\"12700\" tIns=\"25400\" rIns=\"38100\" bIns=\"50800\""
        for ((vertical, transform) in listOf(
            "vert" to "translate(27.00,22.00) rotate(90)",
            "eaVert" to "translate(27.00,22.00) rotate(90)",
            "vert270" to "translate(11.00,116.00) rotate(-90)"
        )) {
            val svg = render(paragraph(run("CONTENT")), wrap = "square", width = 20, height = 100,
                insets = insets, vertical = vertical)

            assertEquals("$vertical must keep CONTENT on one line", listOf("CONTENT"),
                elements(svg, "tspan").map { it.textContent })
            assertBaselines(svg, 10.0)
            assertEquals(transform, elements(svg, "text").single().parentElement().getAttribute("transform"))
            assertEquals(0.0, elements(svg, "text").single().getAttribute("x").toDouble(), 0.01)
        }
    }

    @Test
    fun verticalAnchorAndParagraphSpacingUseTheSwappedHeight() {
        for ((anchor, expectedY) in listOf("t" to 12.0, "ctr" to 19.5, "b" to 27.0)) {
            val svg = render(paragraph(run("CONTENT"), """
                <a:lnSpc><a:spcPts val="1500"/></a:lnSpc>
                <a:spcBef><a:spcPts val="200"/></a:spcBef>
                <a:spcAft><a:spcPts val="300"/></a:spcAft>
            """), anchor = anchor, wrap = "square", width = 35, height = 100, vertical = "vert")

            assertBaselines(svg, expectedY)
            assertEquals("translate(45.00,20.00) rotate(90)",
                elements(svg, "text").single().parentElement().getAttribute("transform"))
        }
    }

    @Test
    fun unsupportedVerticalModesDegradeToHorizontalWithoutDroppingText() {
        val horizontal = render(paragraph(run("ABC")), wrap = "square", width = 10, height = 100)
        for (mode in listOf("wordArtVert", "mongolianVert", "unknown")) {
            val fallback = render(paragraph(run("ABC")), wrap = "square", width = 10, height = 100, vertical = mode)
            assertEquals(horizontal.textContent, fallback.textContent)
            assertEquals(elements(horizontal, "tspan").map { it.getAttribute("y") },
                elements(fallback, "tspan").map { it.getAttribute("y") })
            assertFalse(elements(fallback, "g").any { it.getAttribute("transform").contains("rotate(") })
        }
    }

    @Test
    fun missingBoxDimensionsKeepVerticalTextAtTheExistingSafeHorizontalStart() {
        val svg = render(paragraph(run("CONTENT")), width = 0, height = 0, vertical = "vert")

        assertEquals(listOf("CONTENT"), elements(svg, "tspan").map { it.textContent })
        assertBaselines(svg, 107.2)
        assertFalse(elements(svg, "g").any { it.getAttribute("transform").contains("rotate(") })
    }

    @Test
    fun eastAsianVerticalKeepsMixedTextAsARotatedRunNotUprightGlyphShaping() {
        val svg = render(paragraph(run("中文AB")), width = 20, height = 100, vertical = "eaVert")

        assertEquals(listOf("中文AB"), elements(svg, "tspan").map { it.textContent })
        assertTrue(elements(svg, "text").single().parentElement().getAttribute("transform").endsWith("rotate(90)"))
    }

    @Test
    fun realDiSlide2ContentIsOneLocallyRotatedLineInsideTheOriginalShapeRotation() {
        val svg = realDiSlide(2)
        val content = elements(svg, "text").single { it.textContent == "CONTENT" }

        assertEquals(listOf("CONTENT"), elements(content, "tspan").map { it.textContent })
        assertBaselines(content, 18.0)
        assertEquals(18.0, elements(content, "tspan").single().getAttribute("font-size").toDouble(), 0.01)
        assertEquals("italic", elements(content, "tspan").single().getAttribute("font-style"))
        assertEquals("#224018", elements(content, "tspan").single().getAttribute("fill"))
        val textGroup = content.parentElement()
        assertTrue(textGroup.getAttribute("transform").endsWith("rotate(90)"))
        assertTrue("shape rotation must remain owned by PptxSvg",
            textGroup.parentElement().getAttribute("transform").startsWith("rotate(270.00 "))
    }

    @Test
    fun realDiSlide4Keeps150PercentLineHeightAnd12PointParagraphBefore() {
        val svg = realDiSlide(4)
        val paragraphs = listOf("家庭地址：", "出生日期：", "政治面貌", "专       业：").map { label ->
            elements(svg, "text").single { it.textContent.startsWith(label) }
        }

        // 原框 y=2295633 EMU，缺省上内边距 3.6pt，字号 20pt。
        // 首基线 = 180.7585… + 3.6 + 12 + 20；后续每段前移 30 + 12 = 42pt。
        for ((paragraph, expectedY) in paragraphs.zip(listOf(216.36, 258.36, 300.36, 342.36))) {
            assertBaselines(paragraph, expectedY)
            assertEquals(20.0, elements(paragraph, "tspan").first().getAttribute("font-size").toDouble(), 0.01)
        }
    }

    private fun spacedParagraphs(): String = paragraph(
        run("First") + "<a:br/>" + run("Second"),
        """<a:lnSpc><a:spcPts val="1500"/></a:lnSpc>
            <a:spcBef><a:spcPts val="1200"/></a:spcBef>
            <a:spcAft><a:spcPts val="600"/></a:spcAft>"""
    ) + paragraph(run("Next"), """
        <a:spcBef><a:spcPts val="300"/></a:spcBef>
        <a:spcAft><a:spcPts val="400"/></a:spcAft>
    """)

    private fun paragraph(content: String, spacing: String = "", size: Int = 1000): String =
        "<a:p><a:pPr>$spacing<a:defRPr sz=\"$size\"/></a:pPr>$content</a:p>"

    private fun run(text: String, size: Int? = null): String {
        val properties = size?.let { "<a:rPr sz=\"$it\"/>" }.orEmpty()
        return "<a:r>$properties<a:t>$text</a:t></a:r>"
    }

    private fun render(
        paragraphs: String,
        anchor: String = "t",
        wrap: String = "none",
        width: Long = 300,
        height: Long = 200,
        insets: String = "lIns=\"0\" tIns=\"0\" rIns=\"0\" bIns=\"0\"",
        listStyle: String = "",
        vertical: String = "horz"
    ): Element = renderSlide("""
        <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
               xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
            <p:cSld><p:spTree><p:sp>
                <p:spPr><a:xfrm><a:off x="127000" y="254000"/>
                    <a:ext cx="${width * 12700}" cy="${height * 12700}"/></a:xfrm></p:spPr>
                <p:txBody><a:bodyPr anchor="$anchor" wrap="$wrap" vert="$vertical" $insets/>
                    <a:lstStyle>$listStyle</a:lstStyle>$paragraphs</p:txBody>
            </p:sp></p:spTree></p:cSld>
        </p:sld>
    """.trimIndent())

    private fun renderSlide(xml: String, width: Long = 12192000L, height: Long = 6858000L): Element {
        val html = requireNotNull(PptxSvg.toHtml(xml, width, height, { null }))
        val svg = Regex("<svg\\b[\\s\\S]*?</svg>").find(html)?.value
        return parse(requireNotNull(svg))
    }

    private fun realDiSlide(number: Int): Element {
        val fixture = TestFixtures.findFixture("sample/regress/DI20250076-何紫明.pptx")
        assumeTrue("真实 DI PPTX 样本缺失，跳过原始 XML 回归", fixture != null)
        return ZipFile(fixture!!).use { zip ->
            val slideXml = zip.getInputStream(zip.getEntry("ppt/slides/slide$number.xml"))
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val presentation = zip.getInputStream(zip.getEntry("ppt/presentation.xml"))
                .bufferedReader(Charsets.UTF_8).use { parse(it.readText()) }
            val size = elements(presentation, "sldSz").single()
            // 原始 slide XML 直接进入 toHtml，不经 Adapter 的继承/预处理。
            renderSlide(slideXml, size.getAttribute("cx").toLong(), size.getAttribute("cy").toLong())
        }
    }

    private fun Element.parentElement(): Element = parentNode as Element

    private fun assertBaselines(svg: Element, vararg expected: Double) {
        val actual = elements(svg, "tspan").filter { it.hasAttribute("y") }
            .map { it.getAttribute("y").toDouble() }
        assertEquals("SVG baselines: $actual", expected.size, actual.size)
        expected.forEachIndexed { index, y ->
            assertEquals("baseline $index", y, actual[index], 0.01)
        }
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
