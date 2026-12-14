package com.yg.moduread

import com.yg.moduread.format.PptxSvg
import com.yg.moduread.format.ContainerSupport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Assume.assumeTrue
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import java.util.Base64
import javax.xml.parsers.DocumentBuilderFactory

/** All fixtures enter through public toHtml; no Adapter, inherited layout or Android runtime. */
class PptxPictureLayoutTest {
    private val raster = "image/png" to
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aX1sAAAAASUVORK5CYII="
    private val vector = "image/svg+xml" to Base64.getEncoder().encodeToString(
        "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"2\" height=\"1\"><rect width=\"2\" height=\"1\"/></svg>"
            .toByteArray()
    )
    private val svgExtension =
        "<a:extLst><a:ext uri=\"{96DAC541-7B7A-43D3-8B79-37D633B846F1}\">" +
            "<asvg:svgBlip r:embed=\"rSvg\"/></a:ext></a:extLst>"

    @Test
    fun svgOnlyPicturesResolveWithoutAnOrdinaryBlipEmbed() {
        for (blips in listOf("<a:blip>$svgExtension</a:blip>", "<asvg:svgBlip r:embed=\"rSvg\"/>")) {
            val requested = mutableListOf<String>()
            val svg = render(picture(blips = blips)) { rid ->
                requested.add(rid)
                if (rid == "rSvg") vector else null
            }
            assertEquals(listOf("rSvg"), requested)
            assertEquals("data:${vector.first};base64,${vector.second}", images(svg).single().getAttribute("xlink:href"))
        }
    }

    @Test
    fun svgExtensionIsPreferredOverAvailableRaster() {
        val requested = mutableListOf<String>()
        val svg = render(picture(blips = "<a:blip r:embed=\"rRaster\">$svgExtension</a:blip>")) { rid ->
            requested.add(rid)
            if (rid == "rSvg") vector else raster
        }
        assertEquals(listOf("rSvg"), requested)
        assertTrue(images(svg).single().getAttribute("xlink:href").startsWith("data:image/svg+xml;"))
    }

    @Test
    fun missingSvgResourceFallsBackToOrdinaryRaster() {
        val requested = mutableListOf<String>()
        val svg = render(picture(blips = "<a:blip r:embed=\"rRaster\">$svgExtension</a:blip>")) { rid ->
            requested.add(rid)
            if (rid == "rRaster") raster else null
        }
        assertEquals(listOf("rSvg", "rRaster"), requested)
        assertEquals("data:${raster.first};base64,${raster.second}", images(svg).single().getAttribute("xlink:href"))
    }

    @Test
    fun unsupportedOrEmptyResourcesDoNotBecomePretendPngs() {
        for (resource in listOf("image/x-emf" to "ZW1m", "image/x-wmf" to "d21m", "image/png" to "")) {
            assertTrue(images(render(picture()) { resource }).isEmpty())
            val fallback = render(picture(blips = "<a:blip r:embed=\"rRaster\">$svgExtension</a:blip>")) {
                if (it == "rSvg") resource else raster
            }
            assertTrue(images(fallback).single().getAttribute("xlink:href").startsWith("data:image/png;"))
        }
        assertTrue(images(render(picture()) { null }).isEmpty())
        assertTrue(images(render(picture(blips = "<a:blip r:link=\"remote\"/>")) { raster }).isEmpty())
    }

    @Test
    fun ordinaryStretchPictureUsesItsWholeTargetBox() {
        val image = images(render(picture())).single()
        assertBox(image, 10.0, 20.0, 100.0, 60.0)
        assertEquals("none", image.getAttribute("preserveAspectRatio"))
        // Keep the existing aspect-ratio behavior when no DrawingML stretch was requested.
        val unstretched = images(render(picture(stretch = false))).single()
        assertEquals("xMidYMid meet", unstretched.getAttribute("preserveAspectRatio"))
    }

    @Test
    fun emptyOrZeroSourceRectangleDoesNotIntroduceCropping() {
        for (crop in listOf("l=\"0\" t=\"0\" r=\"0\" b=\"0\"", "")) {
            val content = picture(crop = crop).let {
                if (crop.isEmpty()) it.replace("<a:stretch>", "<a:srcRect/><a:stretch>") else it
            }
            val svg = render(content)
            assertBox(images(svg).single(), 10.0, 20.0, 100.0, 60.0)
            assertTrue(elements(svg, "clipPath").isEmpty())
        }
    }

    @Test
    fun groupMapsPicturesShapesAndTextFromChildCoordinates() {
        val shape = "<p:sp><p:spPr><a:xfrm>${box(30.0, 40.0, 50.0, 20.0)}</a:xfrm>" +
            "<a:prstGeom prst=\"rect\"/></p:spPr><p:txBody><a:p><a:r><a:t>Grouped</a:t>" +
            "</a:r></a:p></p:txBody></p:sp>"
        val content = picture(x = 30.0, y = 40.0, w = 50.0, h = 20.0) + shape
        val grouped = render(group(content))
        val image = images(grouped).single()
        assertWorldPoint(image, 30.0, 40.0, 140.0, 260.0)
        assertWorldPoint(image, 80.0, 60.0, 240.0, 320.0)
        val shapeRect = elements(grouped, "rect").last()
        assertWorldPoint(shapeRect, 30.0, 40.0, 140.0, 260.0)
        val text = elements(grouped, "text").single()
        val localText = elements(render(content), "text").single()
        assertEquals("Grouped", text.textContent)
        assertWorldPoint(text, number(text, "x"), number(text, "y"),
            80.0 + 2 * number(localText, "x"), 140.0 + 3 * number(localText, "y"))
    }

    @Test
    fun nestedGroupsComposeWithoutTransformingOutsideSiblings() {
        val inner = group(picture(), x = 40.0, y = 50.0, w = 60.0, h = 120.0,
            childX = 10.0, childY = 20.0, childW = 100.0, childH = 60.0)
        val svg = render(group(inner) + picture())
        val pictures = images(svg)
        assertWorldPoint(pictures[0], 10.0, 20.0, 160.0, 290.0)
        assertWorldPoint(pictures[0], 110.0, 80.0, 280.0, 650.0)
        assertWorldPoint(pictures[1], 10.0, 20.0, 10.0, 20.0)
    }

    @Test
    fun diSampleGroupUsesFullPrecisionScaleAndOffset() {
        // DI slide 5: a nonuniform group transform, reduced to one child image.
        val xfrm = "<a:xfrm><a:off x=\"918771\" y=\"2206589\"/>" +
            "<a:ext cx=\"4353559\" cy=\"1397013\"/><a:chOff x=\"707140\" y=\"454639\"/>" +
            "<a:chExt cx=\"3132835\" cy=\"1468406\"/></a:xfrm>"
        val svg = render("<p:grpSp><p:grpSpPr>$xfrm</p:grpSpPr>" +
            picture(x = 100.0, y = 80.0) + "</p:grpSp>")
        val expectedX = (918771 + (1270000.0 - 707140) * 4353559 / 3132835) / 12700
        val expectedY = (2206589 + (1016000.0 - 454639) * 1397013 / 1468406) / 12700
        assertWorldPoint(images(svg).single(), 100.0, 80.0, expectedX, expectedY)
    }

    @Test
    fun groupRotationAndFlipApplyAroundDestinationCenterAfterCoordinateMapping() {
        val svg = render(group(picture(x = 10.0, y = 20.0, w = 200.0, h = 100.0),
            attrs = "rot=\"5400000\" flipH=\"1\""))
        // Destination box (100,200,400,300), center (300,350): flip, then rotate 90 degrees.
        assertWorldPoint(images(svg).single(), 10.0, 20.0, 450.0, 550.0)
        assertWorldPoint(images(svg).single(), 210.0, 120.0, 150.0, 150.0)
    }

    @Test
    fun absentGroupTransformDoesNotBorrowADescendantsTransform() {
        val svg = render("<p:grpSp><p:grpSpPr/>${picture()}</p:grpSp>")
        assertWorldPoint(images(svg).single(), 10.0, 20.0, 10.0, 20.0)
    }

    @Test
    fun degenerateGroupDoesNotEmitInvalidCoordinatesOrLoseOutsideSiblings() {
        val svg = render(group(picture(), childW = 0.0) + picture())
        assertEquals(2, images(svg).size)
        for (image in images(svg)) assertWorldPoint(image, 10.0, 20.0, 10.0, 20.0)
    }

    @Test
    fun pictureRotationAndBothFlipFlagsUseTheTargetBoxCenter() {
        val cases = listOf(
            Triple("rot=\"5400000\"", 90.0, 0.0),
            Triple("flipH=\"1\"", 110.0, 20.0),
            Triple("flipV=\"true\"", 10.0, 80.0),
            Triple("rot=\"5400000\" flipH=\"true\" flipV=\"1\"", 30.0, 100.0)
        )
        for ((attrs, x, y) in cases) {
            assertWorldPoint(images(render(picture(attrs = attrs))).single(), 10.0, 20.0, x, y)
        }
    }

    @Test
    fun srcRectCropsSourcePixelsAndClipsToTheTargetBox() {
        val svg = render(picture(crop = "l=\"25000\" t=\"10000\" r=\"25000\" b=\"40000\""))
        val image = images(svg).single()
        assertBox(image, -40.0, 8.0, 200.0, 120.0)
        assertEquals("none", image.getAttribute("preserveAspectRatio"))
        val clip = elements(svg, "clipPath").single()
        assertEquals("userSpaceOnUse", clip.getAttribute("clipPathUnits"))
        assertBox(elements(clip, "rect").single(), 10.0, 20.0, 100.0, 60.0)
        assertEquals("url(#${clip.getAttribute("id")})", (image.parentNode as Element).getAttribute("clip-path"))
    }

    @Test
    fun negativeAndPercentageCropValuesPreserveOutsetPadding() {
        val image = images(render(picture(crop = "l=\"-25%\" r=\"25000\""))).single()
        assertBox(image, 35.0, 20.0, 100.0, 60.0)
    }

    @Test
    fun diSampleCropAnd270DegreeRotationTransformTheClipTogether() {
        // DI slide 9, rId4: keep the four source percentages and the actual picture geometry.
        val x = 7341675 / 12700.0
        val y = 3250025 / 12700.0
        val w = 2453692 / 12700.0
        val h = 3704972 / 12700.0
        val svg = render(picture(x = x, y = y, w = w, h = h, attrs = "rot=\"16200000\"",
            crop = "l=\"9909\" t=\"8763\" r=\"11078\" b=\"10704\""))
        val image = images(svg).single()
        val clipRect = elements(elements(svg, "clipPath").single(), "rect").single()
        val rotatedX = x + w / 2 - h / 2
        val rotatedY = y + h / 2 + w / 2
        assertWorldPoint(clipRect, number(clipRect, "x"), number(clipRect, "y"), rotatedX, rotatedY)
        assertWorldPoint(image, number(image, "x") + number(image, "width") * 0.09909,
            number(image, "y") + number(image, "height") * 0.08763, rotatedX, rotatedY)
    }

    @Test
    fun multipleCropsHaveDistinctLocalClipsAndStillComposeInsideGroups() {
        val content = group(picture(crop = "l=\"25000\"") + picture(crop = "t=\"10000\""))
        val svg = render(content)
        val clips = elements(svg, "clipPath")
        assertEquals(2, clips.size)
        assertEquals(2, clips.map { it.getAttribute("id") }.toSet().size)
        for (image in images(svg)) {
            val clipId = (image.parentNode as Element).getAttribute("clip-path")
                .removePrefix("url(#").removeSuffix(")")
            val rect = elements(clips.single { it.getAttribute("id") == clipId }, "rect").single()
            assertWorldPoint(rect, 10.0, 20.0, 100.0, 200.0)
        }
        assertEquals(2, elements(render(content), "clipPath").size)
    }

    @Test
    fun invalidCropOrPictureSizeIsSkippedWithoutBreakingValidSiblings() {
        for (crop in listOf("l=\"100000\"", "t=\"70000\" b=\"30000\"", "r=\"NaN\"", "b=\"bad\"")) {
            val svg = render(picture(crop = crop) + picture())
            assertEquals(1, images(svg).size)
            assertBox(images(svg).single(), 10.0, 20.0, 100.0, 60.0)
        }
        assertEquals(1, images(render(picture(w = 0.0) + picture())).size)
    }

    @Test
    fun realDiSlidesRetainEveryPictureAndEmitAllNonzeroCropsAndRotations() {
        val pages = samplePages("DI20250076-何紫明.pptx")
        assertEquals(15, pages.size)
        assertEquals(18, pages.sumOf { images(it).size })
        assertEquals(8, pages.sumOf { elements(it, "clipPath").size })
        assertEquals(8, pages.flatMap { images(it) }.count { image ->
            generateSequence<Node>(image) { it.parentNode }.filterIsInstance<Element>()
                .any { it.getAttribute("transform").contains("rotate(") }
        })
    }

    @Test
    fun realSatpSvgBlipExtensionsProduceSvgDataUris() {
        val pages = samplePages("SATP_数理逻辑论文汇报_西工大高清校徽版.pptx")
        assertTrue(pages.flatMap { images(it) }
            .any { it.getAttribute("xlink:href").startsWith("data:image/svg+xml;base64,") })
    }

    /** Real slide XML only: deliberately bypass Adapter/layout/master inheritance. */
    private fun samplePages(name: String): List<Element> {
        val bytes = TestFixtures.readFixtureBytes("sample/regress/$name")
        assumeTrue("Optional real PPTX sample is absent: $name", bytes != null)
        val zip = ContainerSupport.readZip(bytes!!)
        val presentation = ContainerSupport.parseXml(zip.text("ppt/presentation.xml")!!)!!
        val size = presentation.getElementsByTagName("p:sldSz").item(0) as Element
        return zip.names().filter { Regex("ppt/slides/slide\\d+\\.xml").matches(it) }.map { path ->
            val relXml = zip.text("ppt/slides/_rels/${path.substringAfterLast('/')}.rels")
            val relations = mutableMapOf<String, String>()
            val rels = relXml?.let { ContainerSupport.parseXml(it) }?.getElementsByTagName("Relationship")
            if (rels != null) for (i in 0 until rels.length) {
                val rel = rels.item(i) as Element
                if (rel.getAttribute("TargetMode") == "External") continue
                relations[rel.getAttribute("Id")] = ContainerSupport.siblingPath(path, rel.getAttribute("Target"))
            }
            val html = PptxSvg.toHtml(zip.text(path)!!, size.getAttribute("cx").toLong(),
                size.getAttribute("cy").toLong(), { rid ->
                    val target = relations[rid]
                    val data = target?.let { zip.get(it) }
                    val mime = when (target?.substringAfterLast('.')?.lowercase()) {
                        "png" -> "image/png"
                        "jpg", "jpeg" -> "image/jpeg"
                        "svg" -> "image/svg+xml"
                        else -> null
                    }
                    if (data != null && mime != null) mime to Base64.getEncoder().encodeToString(data) else null
                })
            assertNotNull(path, html)
            parseSvg(html!!)
        }
    }

    private fun picture(
        blips: String = "<a:blip r:embed=\"rRaster\"/>",
        crop: String = "",
        attrs: String = "",
        x: Double = 10.0, y: Double = 20.0, w: Double = 100.0, h: Double = 60.0,
        stretch: Boolean = true
    ): String = "<p:pic><p:blipFill>$blips" +
        (if (crop.isEmpty()) "" else "<a:srcRect $crop/>") +
        (if (stretch) "<a:stretch><a:fillRect/></a:stretch>" else "") +
        "</p:blipFill><p:spPr><a:xfrm $attrs>${box(x, y, w, h)}</a:xfrm></p:spPr></p:pic>"

    private fun group(
        children: String,
        x: Double = 100.0, y: Double = 200.0, w: Double = 400.0, h: Double = 300.0,
        childX: Double = 10.0, childY: Double = 20.0, childW: Double = 200.0, childH: Double = 100.0,
        attrs: String = ""
    ): String = "<p:grpSp><p:grpSpPr><a:xfrm $attrs>${box(x, y, w, h)}" +
        "<a:chOff x=\"${emu(childX)}\" y=\"${emu(childY)}\"/>" +
        "<a:chExt cx=\"${emu(childW)}\" cy=\"${emu(childH)}\"/>" +
        "</a:xfrm></p:grpSpPr>$children</p:grpSp>"

    private fun box(x: Double, y: Double, w: Double, h: Double): String =
        "<a:off x=\"${emu(x)}\" y=\"${emu(y)}\"/><a:ext cx=\"${emu(w)}\" cy=\"${emu(h)}\"/>"

    private fun emu(pt: Double): Long = kotlin.math.round(pt * 12700).toLong()

    private fun render(
        content: String,
        resolver: (String) -> Pair<String, String>? = { if (it == "rRaster") raster else null }
    ): Element {
        val xml = "<p:sld xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\" " +
            "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" " +
            "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" " +
            "xmlns:asvg=\"http://schemas.microsoft.com/office/drawing/2016/SVG/main\">" +
            "<p:cSld><p:spTree>$content</p:spTree></p:cSld></p:sld>"
        val html = PptxSvg.toHtml(xml, 12192000L, 6858000L, resolver)
        assertNotNull("A valid minimal slide must render", html)
        return parseSvg(html!!)
    }

    private fun parseSvg(html: String): Element {
        val svgXml = html.substring(html.indexOf("<svg"), html.lastIndexOf("</svg>") + 6)
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val root = factory.newDocumentBuilder().parse(InputSource(StringReader(svgXml))).documentElement
        val nodes = root.getElementsByTagName("*")
        val geometryAttributes = listOf("x", "y", "width", "height", "cx", "cy", "rx", "ry", "x1", "y1", "x2", "y2")
        for (index in 0 until nodes.length) {
            val element = nodes.item(index) as? Element ?: continue
            for (attribute in geometryAttributes) {
                if (element.hasAttribute(attribute)) {
                    val value = element.getAttribute(attribute).toDoubleOrNull()
                    assertTrue("Non-finite $attribute='${element.getAttribute(attribute)}'", value?.isFinite() == true)
                }
            }
            val transform = element.getAttribute("transform")
            for (match in Regex("[-+]?(?:\\d*\\.)?\\d+(?:[eE][-+]?\\d+)?|NaN|Infinity").findAll(transform)) {
                assertTrue("Non-finite transform '${match.value}' in $transform", match.value.toDoubleOrNull()?.isFinite() == true)
            }
        }
        return root
    }

    private fun images(root: Element): List<Element> = elements(root, "image")

    private fun elements(root: Element, tag: String): List<Element> {
        val nodes = root.getElementsByTagNameNS("http://www.w3.org/2000/svg", tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun number(element: Element, name: String): Double = element.getAttribute(name).toDouble()

    private fun assertBox(element: Element, x: Double, y: Double, w: Double, h: Double) {
        for ((name, value) in listOf("x" to x, "y" to y, "width" to w, "height" to h)) {
            assertEquals(name, value, number(element, name), 0.02)
        }
    }

    /** Evaluate the emitted SVG transform stack, independently of production geometry helpers. */
    private fun assertWorldPoint(element: Element, x: Double, y: Double, expectedX: Double, expectedY: Double) {
        var transform = doubleArrayOf(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
        val ancestors = generateSequence<Node>(element) { it.parentNode }.filterIsInstance<Element>().toList().asReversed()
        for (ancestor in ancestors) {
            for (match in Regex("([a-zA-Z]+)\\(([^)]*)\\)").findAll(ancestor.getAttribute("transform"))) {
                val values = match.groupValues[2].trim().split(Regex("[,\\s]+")).map { it.toDouble() }
                val next = when (match.groupValues[1]) {
                    "matrix" -> values.toDoubleArray().also { require(it.size == 6) }
                    "translate" -> doubleArrayOf(1.0, 0.0, 0.0, 1.0, values[0], values.getOrElse(1) { 0.0 })
                    "scale" -> doubleArrayOf(values[0], 0.0, 0.0, values.getOrElse(1) { values[0] }, 0.0, 0.0)
                    "rotate" -> {
                        val angle = Math.toRadians(values[0])
                        val cosine = kotlin.math.cos(angle)
                        val sine = kotlin.math.sin(angle)
                        val cx = values.getOrElse(1) { 0.0 }
                        val cy = values.getOrElse(2) { 0.0 }
                        doubleArrayOf(cosine, sine, -sine, cosine,
                            cx - cosine * cx + sine * cy, cy - sine * cx - cosine * cy)
                    }
                    else -> error("Unexpected transform: ${match.value}")
                }
                transform = multiply(transform, next)
            }
        }
        assertEquals("world x", expectedX, transform[0] * x + transform[2] * y + transform[4], 0.02)
        assertEquals("world y", expectedY, transform[1] * x + transform[3] * y + transform[5], 0.02)
    }

    /** Six SVG coefficients [a,b,c,d,e,f], composed as left * right. */
    private fun multiply(left: DoubleArray, right: DoubleArray): DoubleArray = doubleArrayOf(
        left[0] * right[0] + left[2] * right[1],
        left[1] * right[0] + left[3] * right[1],
        left[0] * right[2] + left[2] * right[3],
        left[1] * right[2] + left[3] * right[3],
        left[0] * right[4] + left[2] * right[5] + left[4],
        left[1] * right[4] + left[3] * right[5] + left[5]
    )
}
