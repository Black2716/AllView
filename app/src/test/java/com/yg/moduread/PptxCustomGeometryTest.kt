package com.yg.moduread

import com.yg.moduread.format.ContainerSupport
import com.yg.moduread.format.PptxSvg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

/** Geometry is exercised only through the public slide exporter, without layout/theme inheritance. */
class PptxCustomGeometryTest {
    @Test
    fun realDiSlideOneGraduationCapExportsItsCustomCurvesInsteadOfARectangle() {
        val bytes = TestFixtures.readFixtureBytes("sample/regress/DI20250076-何紫明.pptx")
        assumeTrue("Optional DI regression sample is absent", bytes != null)
        val zip = ContainerSupport.readZip(bytes!!)
        val slide = zip.text("ppt/slides/slide1.xml")
        assertNotNull("DI slide 1 must be present", slide)
        val svg = renderSlide(slide!!)
        val paths = elements(svg, "path")
        assertTrue("The graduation-cap custom geometry must export its paths", paths.isNotEmpty())
        assertTrue("DI custom geometry includes cubic curves", paths.any { it.getAttribute("d").contains('C') })
        assertTrue("DI custom geometry retains closed subpaths", paths.any { it.getAttribute("d").contains('Z') })
        val customShape = paths.first().parentNode as Element
        assertTrue("A custom path must replace, not accompany, a rectangular shape substitute",
            (0 until customShape.childNodes.length).mapNotNull { customShape.childNodes.item(it) as? Element }
                .none { it.localName == "rect" })
    }

    @Test
    fun customPathCoordinatesScaleIndependentlyIntoTheShapeBox() {
        val svg = render(shape(custom(path(
            "<a:moveTo><a:pt x=\"50\" y=\"100\"/></a:moveTo>" +
                "<a:lnTo><a:pt x=\"200\" y=\"300\"/></a:lnTo>" +
                "<a:lnTo><a:pt x=\"0\" y=\"0\"/></a:lnTo><a:close/>"
        ))))
        val output = elements(svg, "path").single()
        assertPath(output, "MLLZ", 35.0, 40.0, 110.0, 80.0, 10.0, 20.0)
        assertEquals("#224018", output.getAttribute("fill"))
        assertEquals("#123456", output.getAttribute("stroke"))
        assertEquals("Only the page background remains a rectangle", 1, elements(svg, "rect").size)
    }

    @Test
    fun customGeometrySupportsCubicQuadraticAndMultiplePathsWithPerPathFill() {
        val first = path(
            "<a:moveTo><a:pt x=\"0\" y=\"0\"/></a:moveTo>" +
                "<a:cubicBezTo><a:pt x=\"50\" y=\"0\"/><a:pt x=\"100\" y=\"50\"/>" +
                "<a:pt x=\"200\" y=\"100\"/></a:cubicBezTo><a:close/>"
        )
        val second = path(
            "<a:moveTo><a:pt x=\"0\" y=\"300\"/></a:moveTo>" +
                "<a:quadBezTo><a:pt x=\"100\" y=\"200\"/><a:pt x=\"200\" y=\"300\"/></a:quadBezTo>",
            "w=\"200\" h=\"300\" fill=\"none\""
        )
        val svg = render(shape(custom(first + second)))
        val paths = elements(svg, "path")
        assertEquals(2, paths.size)
        assertPath(paths[0], "MCZ", 10.0, 20.0, 35.0, 20.0, 60.0, 30.0, 110.0, 40.0)
        assertPath(paths[1], "MQ", 10.0, 80.0, 60.0, 60.0, 110.0, 80.0)
        assertEquals("none", paths[1].getAttribute("fill"))
        assertEquals("#123456", paths[1].getAttribute("stroke"))
    }

    @Test
    fun unsupportedPathCommandSkipsOnlyThatPathWithoutRectangleFallbackOrCrash() {
        val unsupported = path(
            "<a:moveTo><a:pt x=\"0\" y=\"0\"/></a:moveTo>" +
                "<a:arcTo wR=\"1\" hR=\"1\" stAng=\"0\" swAng=\"0\"/>"
        )
        val valid = path(
            "<a:moveTo><a:pt x=\"0\" y=\"0\"/></a:moveTo>" +
                "<a:lnTo><a:pt x=\"200\" y=\"300\"/></a:lnTo>")
        val svg = render(shape(custom(unsupported + valid), text = "Custom geometry"))
        assertEquals(1, elements(svg, "path").size)
        assertPath(elements(svg, "path").single(), "ML", 10.0, 20.0, 110.0, 80.0)
        assertEquals(1, elements(svg, "rect").size)
        assertTrue(svg.textContent.contains("Custom geometry"))
    }

    @Test
    fun triangleAdjustmentSetsApexAndKeepsShapeRotationOnItsGroup() {
        for ((adjustment, apexX) in listOf(0 to 10.0, 50000 to 60.0, 100000 to 110.0)) {
            val geom = "<a:prstGeom prst=\"triangle\"><a:avLst><a:gd name=\"adj\" " +
                "fmla=\"val $adjustment\"/></a:avLst></a:prstGeom>"
            val root = render(shape(geom, attrs = "rot=\"5400000\""))
            val triangle = elements(root, "polygon").single()
            assertCoordinates(triangle.getAttribute("points"), apexX, 20.0, 10.0, 80.0, 110.0, 80.0)
            assertEquals("rotate(90.00 60.00 50.00)", (triangle.parentNode as Element).getAttribute("transform"))
            assertEquals("#224018", triangle.getAttribute("fill"))
        }
    }

    @Test
    fun triangleDefaultsToCenteredApexAndInvalidAdjustmentDoesNotBecomeRectangle() {
        val default = render(shape("<a:prstGeom prst=\"triangle\"><a:avLst/></a:prstGeom>"))
        assertEquals("60.00,20.00 10.00,80.00 110.00,80.00",
            elements(default, "polygon").single().getAttribute("points"))
        val invalid = render(shape(
            "<a:prstGeom prst=\"triangle\"><a:avLst><a:gd name=\"adj\" fmla=\"bad\"/>" +
                "</a:avLst></a:prstGeom>"))
        assertTrue(elements(invalid, "polygon").isEmpty())
        assertEquals(1, elements(invalid, "rect").size)
    }

    private fun path(commands: String, attrs: String = "w=\"200\" h=\"300\""): String =
        "<a:path $attrs>$commands</a:path>"

    private fun custom(paths: String): String = "<a:custGeom><a:pathLst>$paths</a:pathLst></a:custGeom>"

    private fun shape(geometry: String, attrs: String = "", text: String = ""): String =
        "<p:sp><p:spPr><a:xfrm $attrs><a:off x=\"127000\" y=\"254000\"/>" +
            "<a:ext cx=\"1270000\" cy=\"762000\"/></a:xfrm>$geometry" +
            "<a:solidFill><a:srgbClr val=\"224018\"/></a:solidFill>" +
            "<a:ln><a:solidFill><a:srgbClr val=\"123456\"/></a:solidFill></a:ln></p:spPr>" +
            (if (text.isEmpty()) "" else "<p:txBody><a:bodyPr/><a:p><a:r><a:t>$text</a:t></a:r></a:p></p:txBody>") +
            "</p:sp>"

    private fun render(content: String): Element = renderSlide(
        "<p:sld xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\" " +
            "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" " +
            "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">" +
            "<p:cSld><p:spTree>$content</p:spTree></p:cSld></p:sld>"
    )

    private fun renderSlide(xml: String, widthEmu: Long, heightEmu: Long): Element {
        val html = PptxSvg.toHtml(xml, widthEmu, heightEmu, { null })
        assertNotNull("A valid slide must export", html)
        val svg = html!!.substring(html.indexOf("<svg"), html.lastIndexOf("</svg>") + 6)
        return DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(InputSource(StringReader(svg))).documentElement
    }

    private fun renderSlide(xml: String): Element {
        // The sample slide uses the deck's real 13.333 × 7.5 in canvas dimensions.
        return renderSlide(xml, 12192000L, 6858000L)
    }

    private fun elements(root: Element, tag: String): List<Element> {
        val nodes = root.getElementsByTagNameNS("http://www.w3.org/2000/svg", tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun assertPath(path: Element, commands: String, vararg coordinates: Double) {
        val data = path.getAttribute("d")
        assertEquals(commands, Regex("[MLCQZ]").findAll(data).joinToString("") { it.value })
        assertCoordinates(data, *coordinates)
    }

    private fun assertCoordinates(data: String, vararg coordinates: Double) {
        val numbers = Regex("[-+]?(?:\\d*\\.)?\\d+(?:[eE][-+]?\\d+)?").findAll(data)
            .map { it.value.toDouble() }.toList()
        assertEquals("Coordinate count: $data", coordinates.size, numbers.size)
        coordinates.forEachIndexed { index, expected -> assertEquals(data, expected, numbers[index], 0.02) }
        assertTrue("Only finite coordinates may be emitted", numbers.all { it.isFinite() })
    }
}
