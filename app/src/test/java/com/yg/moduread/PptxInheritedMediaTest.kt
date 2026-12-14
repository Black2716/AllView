package com.yg.moduread

import com.yg.moduread.format.PptxAdapter
import com.yg.moduread.format.PptxSlideInheritance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.util.Base64
import javax.xml.parsers.DocumentBuilderFactory

/** End-to-end ZIP fixtures for safely inheriting media from its owning package part. */
class PptxInheritedMediaTest {

    @Test
    fun slideLayoutAndMasterImagesWithCollidingIdsKeepTheirOwnMedia() {
        val fixture = packageWithImages()
        val html = page(fixture)

        assertEquals("slide, layout, and master pictures must all render", 3, imageUris(html).size)
        for (image in listOf(slideImage, layoutImage, masterImage)) {
            assertTrue("the image must resolve through the rels of its source part", html.contains(uri(image)))
        }
    }

    @Test
    fun inheritedMediaIdsAlsoAvoidIdsAlreadyDeclaredByTheSlide() {
        val html = page(packageWithImages(slidePictures = listOf("rId1", "pptxInheritedMedia1")))

        // The packed slide already uses the first generated ID. The first
        // generated ID must therefore be skipped instead of shadowing a slide picture.
        assertEquals(4, imageUris(html).size)
        assertTrue(html.contains(uri(layoutImage)))
        assertTrue(html.contains(uri(masterImage)))
        assertTrue(html.contains(uri(shadowImage)))
    }

    @Test
    fun slideAndLayoutVisibilityFlagsKeepTheirExistingMeaning() {
        val hiddenMasterAndLayout = page(packageWithImages(slideAttributes = "showMasterSp=\"0\""))
        assertEquals(1, imageUris(hiddenMasterAndLayout).size)
        assertTrue(hiddenMasterAndLayout.contains(uri(slideImage)))

        val hiddenMasterOnly = page(packageWithImages(layoutAttributes = "showMasterSp=\"0\""))
        assertEquals(2, imageUris(hiddenMasterOnly).size)
        assertTrue(hiddenMasterOnly.contains(uri(slideImage)))
        assertTrue(hiddenMasterOnly.contains(uri(layoutImage)))
        assertFalse(hiddenMasterOnly.contains(uri(masterImage)))
    }

    @Test
    fun placeholderPicturesAreNotInheritedButSiblingMediaStillIs() {
        val html = page(packageWithImages(masterPlaceholder = true))

        assertEquals(2, imageUris(html).size)
        assertTrue(html.contains(uri(slideImage)))
        assertTrue(html.contains(uri(layoutImage)))
        assertFalse(html.contains(uri(masterImage)))
    }

    @Test
    fun missingWrongTypeAndExternalRelationshipsAreSkippedWithoutDroppingValidPictures() {
        val html = page(packageWithImages(
            layoutPictures = listOf("rId1", "missing", "wrongType", "missingPart", "external", "remote")
        ))

        // The slide picture, valid layout picture, and valid master picture remain.
        assertEquals(3, imageUris(html).size)
        assertTrue(html.contains(uri(slideImage)))
        assertTrue(html.contains(uri(layoutImage)))
        assertTrue(html.contains(uri(masterImage)))
        assertFalse("external targets must never be turned into data or network URLs", html.contains("example.invalid"))
        assertFalse(html.contains(uri(decoyImage)))
    }

    @Test
    fun emptyUnsupportedAndOversizedInheritedImagesAreSkippedWithoutDroppingSiblings() {
        val html = page(packageWithImages(
            layoutPictures = listOf("rId1", "unsupported", "oversized", "empty"),
            extraMedia = mapOf(
                "ppt/media/unsupported.emf" to decoyImage,
                "ppt/media/oversized.png" to ByteArray(4 * 1024 * 1024 + 1),
                "ppt/media/empty.png" to byteArrayOf()
            )
        ))

        assertEquals(3, imageUris(html).size)
        assertTrue(html.contains(uri(slideImage)))
        assertTrue(html.contains(uri(layoutImage)))
        assertTrue(html.contains(uri(masterImage)))
        assertFalse(html.contains(uri(decoyImage)))
    }

    @Test
    fun duplicateRelationshipIdsAreAmbiguousEvenWhenOneTargetIsExternal() {
        for (external in listOf(false, true)) {
            val html = page(packageWithImages(
                layoutRelationshipSuffix = relationship("rId1", "image", "../media/decoy.png", external)
            ))

            assertEquals("only the slide and master pictures have unambiguous relationships", 2, imageUris(html).size)
            assertTrue(html.contains(uri(slideImage)))
            assertTrue(html.contains(uri(masterImage)))
            assertFalse(html.contains(uri(layoutImage)))
            assertFalse(html.contains(uri(decoyImage)))
        }
    }

    @Test
    fun targetsEscapingThePackageRootCannotAliasAnExistingImage() {
        val html = page(packageWithImages(
            layoutPictures = listOf("rId1", "escaped", "absoluteEscaped"),
            layoutRelationshipSuffix = relationship("escaped", "image", "../../../ppt/media/decoy.png") +
                relationship("absoluteEscaped", "image", "/../ppt/media/decoy.png")
        ))

        assertEquals("malformed targets must not be clamped back into the package", 3, imageUris(html).size)
        assertTrue(html.contains(uri(layoutImage)))
        assertFalse(html.contains(uri(decoyImage)))
    }

    @Test
    fun inheritedRelationshipPrefixesResolveWithoutRebindingSlidePrefixes() {
        val html = page(packageWithImages(layoutPrefix = "rel"))

        assertEquals(3, imageUris(html).size)
        assertTrue(html.contains(uri(slideImage)))
        assertTrue(html.contains(uri(layoutImage)))
        assertTrue(html.contains(uri(masterImage)))
    }

    @Test
    fun remappingDoesNotRebindPrefixesUsedByMarkupCompatibilityValues() {
        val source = picture("rId1", false, "rel").replace(
            """<a:blip rel:embed="rId1"/>""",
            """<a:blip xmlns:mc="http://schemas.openxmlformats.org/markup-compatibility/2006"
                xmlns:r="urn:layout-metadata" mc:Ignorable="r" rel:embed="rId1"/>""".trimIndent()
        )
        val result = PptxSlideInheritance.mergeWithMedia(
            slideXml = part("sld", emptyList()).toString(Charsets.UTF_8),
            layoutXml = part("sldLayout", emptyList(), relationshipPrefix = "rel", decorations = source)
                .toString(Charsets.UTF_8),
            masterXml = null,
            media = PptxSlideInheritance.MediaRelationships(layout = mapOf("rId1" to "ppt/media/layout.png"))
        )
        val root = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(result.slideXml.byteInputStream()).documentElement
        val blip = root.getElementsByTagNameNS("http://schemas.openxmlformats.org/drawingml/2006/main", "blip")
            .item(0) as Element

        assertEquals("urn:layout-metadata", blip.lookupNamespaceURI("r"))
        assertEquals("r", blip.getAttributeNS("http://schemas.openxmlformats.org/markup-compatibility/2006", "Ignorable"))
        val remappedId = blip.getAttributeNS("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "embed")
        assertEquals("ppt/media/layout.png", result.mediaRelationships[remappedId])
    }

    @Test
    fun supportedSvgMediaCanBeInheritedFromItsOwningLayoutPart() {
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" width="1" height="1"><path d="M0 0"/></svg>"""
            .toByteArray(Charsets.UTF_8)
        val html = page(packageWithImages(
            layoutPictures = listOf("rId1", "svg"),
            extraMedia = mapOf("ppt/media/layout.svg" to svg)
        ))

        assertEquals(4, imageUris(html).size)
        assertTrue(html.contains("data:image/svg+xml;base64,${Base64.getEncoder().encodeToString(svg)}"))
    }

    @Test
    fun svgExtensionAndRasterFallbackAreBothRemappedBeforeSelectingTheSvg() {
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" width="1" height="1"><path d="M0 0"/></svg>"""
            .toByteArray(Charsets.UTF_8)
        val picture = picture("rId1", false, "r").replace(
            """<a:blip r:embed="rId1"/>""",
            """<a:blip r:embed="rId1"><a:extLst><a:ext uri="svg">
                <asvg:svgBlip xmlns:asvg="http://schemas.microsoft.com/office/drawing/2016/SVG/main" r:embed="svg"/>
                </a:ext></a:extLst></a:blip>""".trimIndent()
        )
        val html = page(packageWithImages(
            layoutPictures = emptyList(),
            layoutDecorations = picture,
            extraMedia = mapOf("ppt/media/layout.svg" to svg)
        ))

        assertEquals(3, imageUris(html).size)
        assertTrue(html.contains("data:image/svg+xml;base64,${Base64.getEncoder().encodeToString(svg)}"))
        assertFalse("the SVG must not resolve through the slide's colliding rId", html.contains(uri(layoutImage)))
        assertTrue(html.contains(uri(slideImage)))
        assertTrue(html.contains(uri(masterImage)))
    }

    @Test
    fun inheritedPictureKeepsSvgWhenItsRasterFallbackIsUnavailable() {
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" width="1" height="1"><path d="M0 0"/></svg>"""
            .toByteArray(Charsets.UTF_8)
        val svgUri = "data:image/svg+xml;base64,${Base64.getEncoder().encodeToString(svg)}"
        val media = mapOf(
            "ppt/media/layout.svg" to svg,
            // rId1 collides with a valid slide image but is unusable in the layout.
            "ppt/media/layout.png" to byteArrayOf(),
            "ppt/media/unsupported.emf" to decoyImage,
            "ppt/media/oversized.png" to ByteArray(4 * 1024 * 1024 + 1),
            "ppt/media/empty.png" to byteArrayOf()
        )
        for (rasterId in listOf("rId1", "missingPart", "wrongType", "unsupported", "oversized", "empty",
            "external", "remote")) {
            val html = page(packageWithImages(
                layoutPictures = emptyList(),
                layoutDecorations = pictureWithSvg(rasterId, "svg"),
                extraMedia = media
            ))

            assertEquals("unavailable raster $rasterId must not discard the SVG", 3, imageUris(html).size)
            assertTrue(html.contains(svgUri))
            assertTrue(html.contains(uri(slideImage)))
            assertTrue(html.contains(uri(masterImage)))
            assertFalse(html.contains(uri(layoutImage)))
            assertFalse(html.contains(uri(decoyImage)))
        }
        assertPictureCandidatesRemapped(pictureWithSvg("rId1", "svg"), mapOf("svg" to "ppt/media/layout.svg"))
    }

    @Test
    fun inheritedPictureKeepsRasterWhenItsSvgAlternativeIsUnavailable() {
        val media = mapOf(
            "ppt/media/unsupported.emf" to decoyImage,
            "ppt/media/oversized.png" to ByteArray(4 * 1024 * 1024 + 1),
            "ppt/media/empty.png" to byteArrayOf()
        )
        for (svgId in listOf("svg", "missingPart", "wrongType", "unsupported", "oversized", "empty",
            "pptxInheritedMedia1", "external", "remote")) {
            val html = page(packageWithImages(
                layoutPictures = emptyList(),
                layoutDecorations = pictureWithSvg("rId1", svgId),
                extraMedia = media
            ))

            assertEquals("unavailable SVG $svgId must not discard the raster", 3, imageUris(html).size)
            assertTrue(html.contains(uri(layoutImage)))
            assertTrue(html.contains(uri(slideImage)))
            assertTrue(html.contains(uri(masterImage)))
            assertFalse("an unavailable source rId must not resolve through the slide", html.contains(uri(shadowImage)))
            assertFalse(html.contains(uri(decoyImage)))
        }
        assertPictureCandidatesRemapped(pictureWithSvg("rId1", "svg"), mapOf("rId1" to "ppt/media/layout.png"))

        val withoutEitherCandidate = page(packageWithImages(
            layoutPictures = emptyList(),
            layoutDecorations = pictureWithSvg("missingPart", "pptxInheritedMedia1")
        ))
        assertEquals("a picture with no usable candidate must still be skipped", 2, imageUris(withoutEitherCandidate).size)
        assertFalse(withoutEitherCandidate.contains(uri(shadowImage)))
    }

    @Test
    fun groupedPicturesReuseTheirOwningRelationshipAndKeepValidSiblings() {
        val html = page(packageWithImages(
            layoutPictures = emptyList(),
            layoutDecorations = group(picture("rId1", false, "r") + picture("rId1", false, "r"))
        ))

        assertEquals(4, imageUris(html).size)
        assertEquals("repeated source references must both keep the layout image", 2,
            imageUris(html).count { it == uri(layoutImage) })
        assertTrue(html.contains(uri(slideImage)))
        assertTrue(html.contains(uri(masterImage)))
    }

    @Test
    fun linkedHyperlinkedAndPlaceholderGroupsStayExcludedEvenWithUsableMedia() {
        val linked = picture("rId1", false, "r").replace("r:embed=", "r:link=")
        val hyperlinked = picture("rId1", false, "r").replace(
            """<p:cNvPr id="1" name="inherited image"/>""",
            """<p:cNvPr id="1" name="inherited image"><a:hlinkClick r:id="rId1"/></p:cNvPr>"""
        )
        val placeholderGroup = group(picture("rId1", false, "r") + picture("rId1", true, "r"))
        val unavailableGroup = group(picture("rId1", false, "r") + picture("missingPart", false, "r"))
        val fallback = pictureWithSvg("missingPart", "svg")
        val linkedFallback = pictureWithSvg("missingPart", "svg")
            .replace("r:embed=\"svg\"", "r:link=\"svg\"")
        val hyperlinkedFallback = fallback.replace(
            """<p:cNvPr id="1" name="inherited image"/>""",
            """<p:cNvPr id="1" name="inherited image"><a:hlinkClick r:id="svg"/></p:cNvPr>"""
        )
        val placeholderFallback = fallback.replace("<p:nvPr>", "<p:nvPr><p:ph type=\"pic\"/>")
        val unavailableFallbackGroup = group(fallback + picture("missingPart", false, "r"))
        val html = page(packageWithImages(
            layoutDecorations = linked + hyperlinked + placeholderGroup + unavailableGroup +
                linkedFallback + hyperlinkedFallback + placeholderFallback + unavailableFallbackGroup,
            extraMedia = mapOf("ppt/media/layout.svg" to "<svg/>".toByteArray(Charsets.UTF_8))
        ))

        assertEquals("unsafe objects must not drop the valid sibling picture", 3, imageUris(html).size)
        assertEquals(1, imageUris(html).count { it == uri(layoutImage) })
        assertTrue(html.contains(uri(slideImage)))
        assertTrue(html.contains(uri(masterImage)))
    }

    @Test
    fun legacyMergeWithoutAMediaResolverStillSkipsRelationshipBackedDecorations() {
        val result = PptxSlideInheritance.merge(
            slideXml = part("sld", emptyList()).toString(Charsets.UTF_8),
            layoutXml = part("sldLayout", listOf("rId1")).toString(Charsets.UTF_8),
            masterXml = null
        )

        assertFalse("the compatibility overload must not copy an unresolved rId", result.contains("<p:pic"))
    }

    @Test
    fun inheritedBackgroundMediaIsRemappedFromTheMasterRelationshipTable() {
        val masterBackground = """
            <p:bg><p:bgPr><a:blipFill><a:blip r:embed="rId1"/></a:blipFill></p:bgPr></p:bg>
        """.trimIndent()
        val result = PptxSlideInheritance.mergeWithMedia(
            slideXml = part("sld", emptyList()).toString(Charsets.UTF_8),
            layoutXml = null,
            masterXml = part("sldMaster", emptyList(), background = masterBackground)
                .toString(Charsets.UTF_8),
            media = PptxSlideInheritance.MediaRelationships(
                master = mapOf("rId1" to "ppt/media/master.png")
            )
        )

        assertTrue(result.slideXml.contains("pptxInheritedMedia"))
        assertEquals(listOf("ppt/media/master.png"), result.mediaRelationships.values.toList())
        assertFalse(result.slideXml.contains("r:embed=\"rId1\""))
    }

    private fun packageWithImages(
        slideAttributes: String = "",
        layoutAttributes: String = "",
        masterPlaceholder: Boolean = false,
        layoutPictures: List<String> = listOf("rId1"),
        slidePictures: List<String> = listOf("rId1"),
        layoutPrefix: String = "r",
        layoutRelationshipSuffix: String = "",
        layoutDecorations: String = "",
        extraMedia: Map<String, ByteArray> = emptyMap()
    ): ByteArray {
        val layoutRels = buildString {
            append(relationship("rId1", "image", "../media/layout.png"))
            append(relationship("rIdMaster", "slideMaster", "../slideMasters/master.xml"))
            append(relationship("wrongType", "notesSlide", "../media/decoy.png"))
            append(relationship("missingPart", "image", "../media/not-in-zip.png"))
            append(relationship("external", "image", "../media/decoy.png", external = true))
            append(relationship("remote", "image", "https://example.invalid/picture.png"))
            append(relationship("unsupported", "image", "../media/unsupported.emf"))
            append(relationship("oversized", "image", "../media/oversized.png"))
            append(relationship("svg", "image", "../media/layout.svg"))
            append(relationship("empty", "image", "../media/empty.png"))
            append(layoutRelationshipSuffix)
        }
        val entries = linkedMapOf(
            "ppt/slides/slide1.xml" to part("sld", slidePictures, attributes = slideAttributes),
            "ppt/slides/_rels/slide1.xml.rels" to relationships(
                relationship("rId1", "image", "../media/slide.png") +
                    relationship("rIdLayout", "slideLayout", "../slideLayouts/layout.xml") +
                    relationship("pptxInheritedMedia1", "image", "../media/shadow.png")
            ),
            "ppt/slideLayouts/layout.xml" to part("sldLayout", layoutPictures, attributes = layoutAttributes,
                relationshipPrefix = layoutPrefix, decorations = layoutDecorations),
            "ppt/slideLayouts/_rels/layout.xml.rels" to relationships(layoutRels),
            "ppt/slideMasters/master.xml" to part(
                "sldMaster", listOf("rId1"), placeholderIds = if (masterPlaceholder) setOf("rId1") else emptySet()
            ),
            "ppt/slideMasters/_rels/master.xml.rels" to relationships(
                relationship("rId1", "image", "../media/master.png")
            ),
            "ppt/media/slide.png" to slideImage,
            "ppt/media/layout.png" to layoutImage,
            "ppt/media/master.png" to masterImage,
            "ppt/media/decoy.png" to decoyImage,
            "ppt/media/shadow.png" to shadowImage
        )
        entries.putAll(extraMedia)
        return TestFixtures.zipOf(entries)
    }

    private fun part(
        kind: String,
        imageIds: List<String>,
        attributes: String = "",
        placeholderIds: Set<String> = emptySet(),
        background: String = "",
        relationshipPrefix: String = "r",
        decorations: String = ""
    ): ByteArray = """
        <p:$kind xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
            xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
            xmlns:$relationshipPrefix="http://schemas.openxmlformats.org/officeDocument/2006/relationships" $attributes>
          <p:cSld>$background<p:spTree><p:nvGrpSpPr/><p:grpSpPr/>
            ${imageIds.joinToString("") { id -> picture(id, placeholderIds.contains(id), relationshipPrefix) }}
            $decorations
          </p:spTree></p:cSld>
        </p:$kind>
    """.trimIndent().toByteArray(Charsets.UTF_8)

    private fun pictureWithSvg(rasterId: String, svgId: String): String = picture(rasterId, false, "r").replace(
        """<a:blip r:embed="$rasterId"/>""",
        """<a:blip r:embed="$rasterId"><a:extLst><a:ext uri="svg">
            <asvg:svgBlip xmlns:asvg="http://schemas.microsoft.com/office/drawing/2016/SVG/main" r:embed="$svgId"/>
            </a:ext></a:extLst></a:blip>""".trimIndent()
    )

    private fun assertPictureCandidatesRemapped(picture: String, available: Map<String, String>) {
        for (owner in listOf("layout", "master")) {
            val result = PptxSlideInheritance.mergeWithMedia(
                slideXml = part("sld", emptyList()).toString(Charsets.UTF_8),
                layoutXml = if (owner == "layout") part("sldLayout", emptyList(), decorations = picture)
                    .toString(Charsets.UTF_8) else null,
                masterXml = if (owner == "master") part("sldMaster", emptyList(), decorations = picture)
                    .toString(Charsets.UTF_8) else null,
                media = PptxSlideInheritance.MediaRelationships(
                    layout = if (owner == "layout") available else emptyMap(),
                    master = if (owner == "master") available else emptyMap(),
                    reservedSlideIds = setOf("rId1", "svg", "pptxInheritedMedia1")
                )
            )
            val root = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
                .newDocumentBuilder().parse(result.slideXml.byteInputStream()).documentElement
            val descendants = root.getElementsByTagName("*")
            val embeds = (0 until descendants.length).flatMap { index ->
                val attributes = descendants.item(index).attributes
                (0 until attributes.length).map { attributes.item(it) }
            }.filter {
                it.namespaceURI == "http://schemas.openxmlformats.org/officeDocument/2006/relationships" &&
                    it.localName == "embed"
            }

            assertEquals("only the usable $owner candidate must survive", 1, embeds.size)
            assertEquals(available.values.toSet(), result.mediaRelationships.values.toSet())
            assertEquals(available.values.single(), result.mediaRelationships[embeds.single().nodeValue])
            assertFalse("the source rId must be remapped", embeds.single().nodeValue in setOf("rId1", "svg"))
        }
    }

    private fun picture(id: String, placeholder: Boolean, relationshipPrefix: String): String = """
        <p:pic>
          <p:nvPicPr><p:cNvPr id="1" name="inherited image"/><p:cNvPicPr/><p:nvPr>
            ${if (placeholder) "<p:ph type=\"pic\"/>" else ""}
          </p:nvPr></p:nvPicPr>
          <p:blipFill><a:blip $relationshipPrefix:embed="$id"/><a:stretch><a:fillRect/></a:stretch></p:blipFill>
          <p:spPr><a:xfrm><a:off x="12700" y="12700"/><a:ext cx="127000" cy="127000"/></a:xfrm>
            <a:prstGeom prst="rect"><a:avLst/></a:prstGeom>
          </p:spPr>
        </p:pic>
    """.trimIndent()

    private fun group(pictures: String): String = """
        <p:grpSp><p:nvGrpSpPr/><p:grpSpPr><a:xfrm>
          <a:off x="127000" y="254000"/><a:ext cx="254000" cy="381000"/>
          <a:chOff x="0" y="0"/><a:chExt cx="127000" cy="127000"/>
        </a:xfrm></p:grpSpPr>$pictures</p:grpSp>
    """.trimIndent()

    private fun relationship(id: String, type: String, target: String, external: Boolean = false): String =
        """<Relationship Id="$id" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/$type" Target="$target"${if (external) " TargetMode=\"External\"" else ""}/>
        """.trimIndent()

    private fun relationships(children: String): ByteArray =
        """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">$children</Relationships>"""
            .toByteArray(Charsets.UTF_8)

    private fun page(bytes: ByteArray): String {
        val deck = PptxAdapter.toDeck(bytes)
        assertNotNull("the packed presentation should produce a deck", deck)
        return deck!!.pages.single()
    }

    private fun imageUris(html: String): List<String> =
        Regex("""<image\b[^>]*\b(?:xlink:)?href="([^"]+)"""")
            .findAll(html).map { it.groupValues[1] }.toList()

    private fun uri(bytes: ByteArray): String =
        "data:image/png;base64,${Base64.getEncoder().encodeToString(bytes)}"

    private companion object {
        // Valid one-pixel PNGs; distinct payloads make cross-part rId collisions observable.
        val slideImage = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGN47+ICAAOdAXjp4MHSAAAAAElFTkSuQmCC"
        )
        val layoutImage = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGNQOhoHAAJSAUZ6RtevAAAAAElFTkSuQmCC"
        )
        val masterImage = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGOwbvoGAAKvAbS3T615AAAAAElFTkSuQmCC"
        )
        val shadowImage = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGNgYmICAAAQAAecKSGTAAAAAElFTkSuQmCC"
        )
        val decoyImage = "decoy media that must not be resolved".toByteArray(Charsets.UTF_8)
    }
}
