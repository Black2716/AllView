package com.yg.moduread

import com.yg.moduread.format.PptxSlideInheritance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import java.util.zip.ZipFile
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

class PptxSlideInheritanceTest {
    private val presentation = "http://schemas.openxmlformats.org/presentationml/2006/main"
    private val drawing = "http://schemas.openxmlformats.org/drawingml/2006/main"
    private val relationships = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private val strictRelationships = "http://purl.oclc.org/ooxml/officeDocument/relationships"
    private val compatibility = "http://schemas.openxmlformats.org/markup-compatibility/2006"

    @Test
    fun decorationsFollowMasterLayoutSlideOrderWithoutCopyingGroupMetadataOrExtensions() {
        val extensions = """<p:extLst><p:ext uri="slide-extension"/></p:extLst>"""
        val slide = part("sld", shape("slide-one") + shape("slide-two") + extensions)
        val layout = part("sldLayout", shape("layout-one") + shape("layout-two") +
            """<p:extLst><p:ext uri="layout-extension"/></p:extLst>""")
        val master = part("sldMaster", shape("master-one") + shape("master-two"))
        val merged = parse(PptxSlideInheritance.merge(slide, layout, master))

        assertEquals(listOf("master-one", "master-two", "layout-one", "layout-two", "slide-one", "slide-two"), names(merged))
        assertEquals(listOf("nvGrpSpPr", "grpSpPr") + List(6) { "sp" } + "extLst",
            tree(merged).children().map { it.localName })
        assertEquals("slide-extension", elements(merged, presentation, "ext").single().getAttribute("uri"))
        assertEquals(fingerprint(tree(parse(slide)).children()[0]), fingerprint(tree(merged).children()[0]))
        assertEquals(fingerprint(tree(parse(slide)).children()[1]), fingerprint(tree(merged).children()[1]))
    }

    @Test
    fun missingOptionalPartsAndNoOpMergesPreserveOriginalSlide() {
        val slide = part("sld", shape("slide"))
        assertEquals(slide, PptxSlideInheritance.merge(slide, null, null))
        assertEquals(slide, PptxSlideInheritance.merge(slide, part("sldLayout"), part("sldMaster")))
        assertEquals(listOf("layout", "slide"), names(parse(PptxSlideInheritance.merge(
            slide, part("sldLayout", shape("layout")), null))))
        assertEquals(listOf("master", "slide"), names(parse(PptxSlideInheritance.merge(
            slide, null, part("sldMaster", shape("master"))))))
    }

    @Test
    fun decorationsAreInsertedBeforeExtLstOnAnOtherwiseEmptySlide() {
        val slide = part("sld", """<p:extLst><p:ext uri="keep"/></p:extLst>""")
        val result = parse(PptxSlideInheritance.merge(slide, part("sldLayout", shape("layout")), null))
        assertEquals(listOf("nvGrpSpPr", "grpSpPr", "sp", "extLst"), tree(result).children().map { it.localName })
        val withoutExtension = parse(PptxSlideInheritance.merge(part("sld"), null, part("sldMaster", shape("master"))))
        assertEquals(listOf("master"), names(withoutExtension))
    }

    @Test
    fun backgroundPriorityIsSlideThenLayoutThenMasterAndPrecedesShapeTree() {
        for (slideHasBg in listOf(false, true)) for (layoutHasBg in listOf(false, true)) for (masterHasBg in listOf(false, true)) {
            val slide = part("sld", shape("slide"), background = if (slideHasBg) bg("112233") else "")
            val layout = part("sldLayout", background = if (layoutHasBg) bg("445566") else "")
            val master = part("sldMaster", background = if (masterHasBg) bg("778899") else "")
            val result = parse(PptxSlideInheritance.merge(slide, layout, master))
            val background = elements(result, presentation, "bg")
            val expected = when {
                slideHasBg -> "112233"
                layoutHasBg -> "445566"
                masterHasBg -> "778899"
                else -> null
            }
            assertEquals(expected, background.singleOrNull()?.let { elements(it, drawing, "srgbClr").single().getAttribute("val") })
            assertEquals(if (expected == null) listOf("spTree") else listOf("bg", "spTree"), common(result).children().map { it.localName })
        }
    }

    @Test
    fun explicitSlideNoFillDoesNotFallThroughToParentBackground() {
        val noFill = "<p:bg><p:bgPr><a:noFill/></p:bgPr></p:bg>"
        val result = parse(PptxSlideInheritance.merge(part("sld", background = noFill),
            part("sldLayout", shape("layout"), bg("445566")), part("sldMaster", background = bg("778899"))))
        assertEquals(1, elements(result, drawing, "noFill").size)
        assertTrue(elements(result, drawing, "srgbClr").isEmpty())
    }

    @Test
    fun slideCanHideAllInheritedShapesWithoutHidingBackgroundOrItsOwnShapes() {
        for (flag in listOf("0", "false")) {
            val slide = part("sld", shape("slide"), attributes = """showMasterSp="$flag"""")
            val result = parse(PptxSlideInheritance.merge(slide, part("sldLayout", shape("layout"), bg("445566")),
                part("sldMaster", shape("master"), bg("778899"))))
            assertEquals(listOf("slide"), names(result))
            assertEquals("445566", elements(result, drawing, "srgbClr").single().getAttribute("val"))
            assertEquals(flag, result.getAttribute("showMasterSp"))
        }
    }

    @Test
    fun layoutCanHideMasterShapesButRetainsItsOwnDecorationsAndMasterBackground() {
        for (flag in listOf("0", "false")) {
            val layout = part("sldLayout", shape("layout"), attributes = """showMasterSp="$flag"""")
            val result = parse(PptxSlideInheritance.merge(part("sld", shape("slide")), layout,
                part("sldMaster", shape("master"), bg("778899"))))
            assertEquals(listOf("layout", "slide"), names(result))
            assertEquals("778899", elements(result, drawing, "srgbClr").single().getAttribute("val"))
        }
        for (flag in listOf("1", "true")) {
            val result = parse(PptxSlideInheritance.merge(part("sld", attributes = """showMasterSp="$flag""""),
                part("sldLayout", shape("layout"), attributes = """showMasterSp="$flag""""), part("sldMaster", shape("master"))))
            assertEquals(listOf("master", "layout"), names(result))
        }
    }

    @Test
    fun parentPlaceholdersAreIgnoredButSlidePlaceholderContentIsUntouched() {
        val slide = part("sld", shape("slide-title", text = "Actual title", placeholder = true))
        val layout = part("sldLayout", shape("layout-prompt", "Click to edit layout", placeholder = true) + shape("layout-decoration"))
        val master = part("sldMaster", shape("master-prompt", "Click to edit master", placeholder = true) + shape("master-decoration"))
        val result = parse(PptxSlideInheritance.merge(slide, layout, master))
        assertEquals(listOf("master-decoration", "layout-decoration", "slide-title"), names(result))
        assertEquals("Actual title", result.textContent.trim())
        assertEquals(1, elements(result, presentation, "ph").size)
        assertEquals(fingerprint(drawables(parse(slide)).single()), fingerprint(drawables(result).last()))
    }

    @Test
    fun groupsRetainTheirTransformAndOrderButUnsafeGroupsAreSkippedWhole() {
        val safeGroup = group("decoration-group", shape("inside-one") + shape("inside-two"))
        val placeholderGroup = group("prompt-group", shape("prompt", "Do not paint", placeholder = true))
        val relatedGroup = group("related-group", shape("linked", details = """<a:blipFill><a:blip r:embed="rId1"/></a:blipFill>"""))
        val result = parse(PptxSlideInheritance.merge(part("sld", shape("slide")),
            part("sldLayout", safeGroup + placeholderGroup + relatedGroup), null))
        assertEquals(listOf("decoration-group", "slide"), names(result))
        assertEquals(fingerprint(drawables(parse(part("sldLayout", safeGroup))).single()),
            fingerprint(drawables(result).first()))
        assertFalse(result.textContent.contains("Do not paint"))
    }

    @Test
    fun inheritedRelationshipAttributesAreRejectedByNamespaceNotPrefix() {
        for (namespace in listOf(relationships, strictRelationships)) for (attribute in listOf("id", "embed", "link")) {
            val conflict = shape("inherited-conflict", details = """<a:blipFill><a:blip rel:$attribute="rId1"/></a:blipFill>""")
            val slide = part("sld", shape("slide-related", details = """<a:blipFill><a:blip r:embed="rId1"/></a:blipFill>"""))
            val namespaces = """xmlns:rel="$namespace""""
            val result = parse(PptxSlideInheritance.merge(slide,
                part("sldLayout", conflict + shape("layout-safe"), namespaces = namespaces),
                part("sldMaster", conflict + shape("master-safe"), namespaces = namespaces)))
            assertEquals(listOf("master-safe", "layout-safe", "slide-related"), names(result))
            assertEquals(listOf("rId1"), elements(result, drawing, "blip").map { it.getAttributeNS(relationships, "embed") })
            assertEquals(fingerprint(drawables(parse(slide)).single()), fingerprint(drawables(result).last()))
        }
    }

    @Test
    fun topLevelReferencesAndNestedHyperlinksAreAlsoRejected() {
        val content = """<p:contentPart r:id="rId1"/>""" +
            shape("hyperlink", text = "link").replace("<a:r>", """<a:r><a:rPr><a:hlinkClick r:id="rId1"/></a:rPr>""") + shape("safe")
        val result = parse(PptxSlideInheritance.merge(part("sld"), part("sldLayout", content), null))
        assertEquals(listOf("safe"), names(result))
    }

    @Test
    fun relatedInheritedBackgroundIsSkippedButSlideRelationshipIsNotRemoved() {
        val relatedBg = """<p:bg><p:bgPr><a:blipFill><a:blip r:embed="rId1"/></a:blipFill></p:bgPr></p:bg>"""
        val result = parse(PptxSlideInheritance.merge(part("sld"), part("sldLayout", background = relatedBg),
            part("sldMaster", background = bg("778899"))))
        assertTrue(elements(result, drawing, "blip").isEmpty())
        assertEquals("778899", elements(result, drawing, "srgbClr").single().getAttribute("val"))
        val noSafeBg = part("sld")
        assertEquals(noSafeBg, PptxSlideInheritance.merge(noSafeBg, part("sldLayout", background = relatedBg),
            part("sldMaster", background = relatedBg)))
        val withSlideBg = parse(PptxSlideInheritance.merge(part("sld", background = relatedBg),
            part("sldLayout", shape("layout"), bg("445566")), null))
        assertEquals("rId1", elements(withSlideBg, drawing, "blip").single().getAttributeNS(relationships, "embed"))
        assertTrue(elements(withSlideBg, drawing, "srgbClr").isEmpty())
    }

    @Test
    fun inheritedNamespacesRemainScopedEvenWithConflictingPrefixesAndQNameValues() {
        val payload = """<a:extLst><a:ext uri="test"><stamp:payload stamp:value="kept" mc:Ignorable="decor">
            <mc:AlternateContent><mc:Choice Requires="decor"><decor:item/></mc:Choice><mc:Fallback/></mc:AlternateContent>
            </stamp:payload></a:ext></a:extLst>""".trimIndent()
        val namespaces = """xmlns:stamp="urn:layout" xmlns:mc="$compatibility" xmlns:decor="urn:decoration""""
        val layout = part("sldLayout", shape("layout", details = payload), bg("445566"), namespaces = namespaces)
            .replace("<p:cSld>", """<p:cSld xmlns:decor="urn:local-decoration">""")
        val slide = part("sld", shape("slide", details = """<a:extLst><a:ext uri="slide"><stamp:payload/></a:ext></a:extLst>"""),
            namespaces = """xmlns:stamp="urn:slide"""")
        val result = parse(PptxSlideInheritance.merge(slide, layout, null))
        assertEquals(listOf("layout", "slide"), names(result))
        assertEquals("urn:slide", result.lookupNamespaceURI("stamp"))
        assertEquals(1, elements(result, "urn:slide", "payload").size)
        val imported = elements(result, "urn:layout", "payload").single()
        assertEquals("kept", imported.getAttributeNS("urn:layout", "value"))
        val choice = elements(imported, compatibility, "Choice").single()
        assertEquals("urn:local-decoration", choice.lookupNamespaceURI(choice.getAttribute("Requires")))
        assertEquals("urn:local-decoration", elements(choice, "urn:local-decoration", "item").single().namespaceURI)
        assertEquals("urn:layout", elements(result, presentation, "bg").single().lookupNamespaceURI("stamp"))
    }

    @Test
    fun strictNamespacesAndDefaultPresentationNamespaceAreAccepted() {
        val strict = "http://purl.oclc.org/ooxml/presentationml/main"
        val strictDrawing = "http://purl.oclc.org/ooxml/drawingml/main"
        val layout = part("sldLayout", shape("layout")).replace(presentation, strict).replace(drawing, strictDrawing)
            .replace("xmlns:p=", "xmlns=").replace("<p:", "<").replace("</p:", "</")
        val slide = part("sld", shape("slide")).replace(presentation, strict).replace(drawing, strictDrawing)
        val result = parse(PptxSlideInheritance.merge(slide, layout, null))
        assertEquals(listOf("layout", "slide"), names(result))
        assertEquals(listOf(strict, strict), drawables(result).map { it.namespaceURI })
    }

    @Test
    fun malformedOrUnexpectedPartsReturnTheOriginalSlideAtomically() {
        val slide = part("sld", shape("slide"))
        val layout = part("sldLayout", shape("layout"))
        val master = part("sldMaster", shape("master"))
        val invalid = listOf("", " ", "<broken", "<other/>", part("sld"),
            part("sldLayout").replace("<p:spTree>", "<p:wrong>").replace("</p:spTree>", "</p:wrong>"),
            part("sldLayout").replace("</p:cSld>", "<p:spTree/></p:cSld>"),
            part("sldLayout", background = bg("112233") + bg("445566")),
            layout.replace(presentation, "urn:foreign"), layout.replace("xmlns:a=", "xmlns:unrelated="),
            "<!DOCTYPE p:sldLayout [<!ENTITY external SYSTEM 'file:///must-not-be-read'>]>$layout")
        for (bad in invalid) assertEquals(bad, slide, PptxSlideInheritance.merge(slide, bad, master))
        for (bad in invalid + layout) assertEquals(bad, slide, PptxSlideInheritance.merge(slide, layout, bad))
        for (bad in listOf("<broken", "<other/>", layout, slide.replace(presentation, "urn:foreign"))) {
            assertEquals(bad, PptxSlideInheritance.merge(bad, layout, master))
        }
    }

    @Test
    fun realDiLayoutsRestoreFiveOrSevenDecorationsAheadOfEverySlidesOwnShapes() {
        val file = TestFixtures.findFixture("sample/regress/DI20250076-何紫明.pptx")
        assumeTrue("Optional DI PPTX fixture is absent", file != null)
        ZipFile(file!!).use { zip ->
            val master = zip.xml("ppt/slideMasters/slideMaster1.xml")
            assertTrue(drawables(parse(master)).isEmpty())
            val layouts = mapOf("slideLayout1.xml" to 5, "slideLayout2.xml" to 7)
            for ((name, count) in layouts) {
                val layout = zip.xml("ppt/slideLayouts/$name")
                assertEquals(name, count, drawables(parse(layout)).size)
                assertTrue(elements(parse(layout), presentation, "ph").isEmpty())
                assertTrue(elements(parse(layout), presentation, "pic").isEmpty())
                val merged = parse(PptxSlideInheritance.merge(part("sld"), layout, master))
                assertEquals(name, drawables(parse(layout)).map(::fingerprint), drawables(merged).map(::fingerprint))
                assertEquals(fingerprint(elements(parse(master), presentation, "bg").single()),
                    fingerprint(elements(merged, presentation, "bg").single()))
            }
            val paths = zip.entries().asSequence().map { it.name }
                .filter { Regex("ppt/slides/slide\\d+\\.xml").matches(it) }.toList()
            assertEquals(15, paths.size)
            val seenLayouts = mutableSetOf<String>()
            for (path in paths) {
                val rels = parse(zip.xml("ppt/slides/_rels/${path.substringAfterLast('/')}.rels"))
                val relation = rels.children().single { it.getAttribute("Type").endsWith("/slideLayout") }
                val layoutName = relation.getAttribute("Target").substringAfterLast('/')
                seenLayouts.add(layoutName)
                val layout = zip.xml("ppt/slideLayouts/$layoutName")
                val slide = zip.xml(path)
                val result = parse(PptxSlideInheritance.merge(slide, layout, master))
                val inherited = drawables(parse(layout))
                assertEquals(layouts.getValue(layoutName), inherited.size)
                assertEquals(path, (inherited + drawables(parse(slide))).map(::fingerprint), drawables(result).map(::fingerprint))
            }
            assertEquals(layouts.keys, seenLayouts)
        }
    }

    private fun part(
        kind: String,
        content: String = "",
        background: String = "",
        attributes: String = "",
        namespaces: String = ""
    ): String = """<p:$kind xmlns:p="$presentation" xmlns:a="$drawing" xmlns:r="$relationships" $namespaces $attributes>
        <p:cSld>$background<p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name="slide-tree"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>
        <p:grpSpPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/><a:chOff x="0" y="0"/><a:chExt cx="0" cy="0"/></a:xfrm></p:grpSpPr>
        $content</p:spTree></p:cSld></p:$kind>""".trimIndent()

    private fun shape(name: String, text: String = "", placeholder: Boolean = false, details: String = ""): String =
        """<p:sp><p:nvSpPr><p:cNvPr id="2" name="$name"/><p:cNvSpPr/><p:nvPr>${if (placeholder) "<p:ph type=\"title\"/>" else ""}</p:nvPr></p:nvSpPr>
        <p:spPr>$details</p:spPr><p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r><a:t>$text</a:t></a:r></a:p></p:txBody></p:sp>""".trimIndent()

    private fun group(name: String, content: String): String =
        """<p:grpSp><p:nvGrpSpPr><p:cNvPr id="3" name="$name"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>
        <p:grpSpPr><a:xfrm rot="5400000"><a:off x="10" y="20"/><a:ext cx="300" cy="400"/>
        <a:chOff x="1" y="2"/><a:chExt cx="30" cy="40"/></a:xfrm></p:grpSpPr>$content</p:grpSp>""".trimIndent()

    private fun bg(color: String): String = """<p:bg><p:bgPr><a:solidFill><a:srgbClr val="$color"/></a:solidFill></p:bgPr></p:bg>"""

    private fun parse(xml: String): Element = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        .newDocumentBuilder().parse(InputSource(StringReader(xml))).documentElement

    private fun common(root: Element): Element = root.children().single { it.localName == "cSld" }
    private fun tree(root: Element): Element = common(root).children().single { it.localName == "spTree" }
    private fun drawables(root: Element): List<Element> = tree(root).children()
        .filter { it.localName !in setOf("nvGrpSpPr", "grpSpPr", "extLst") }

    private fun names(root: Element): List<String> = drawables(root).map { shape ->
        val properties = shape.getElementsByTagNameNS(shape.namespaceURI, "cNvPr")
        (properties.item(0) as Element).getAttribute("name")
    }

    private fun elements(root: Element, namespace: String, name: String): List<Element> {
        val nodes = root.getElementsByTagNameNS(namespace, name)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun Element.children(): List<Element> =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

    /** Compare content/geometry without being sensitive to added xmlns declarations. */
    private fun fingerprint(element: Element): String = buildString {
        append("{${element.namespaceURI}}${element.localName}")
        val attributes = (0 until element.attributes.length).map { element.attributes.item(it) }
            .filter { it.namespaceURI != XMLConstants.XMLNS_ATTRIBUTE_NS_URI }
            .map { "{${it.namespaceURI}}${it.localName}=${it.nodeValue}" }.sorted()
        append(attributes)
        for (index in 0 until element.childNodes.length) {
            val child = element.childNodes.item(index)
            if (child is Element) append(fingerprint(child))
            else if (child.nodeType == Node.TEXT_NODE || child.nodeType == Node.CDATA_SECTION_NODE) {
                if (child.nodeValue.isNotBlank()) append(child.nodeValue)
            }
        }
    }

    private fun ZipFile.xml(path: String): String = getInputStream(requireNotNull(getEntry(path)) { path })
        .bufferedReader(Charsets.UTF_8).use { it.readText() }
}
