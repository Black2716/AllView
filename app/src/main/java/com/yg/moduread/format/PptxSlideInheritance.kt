package com.yg.moduread.format

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.InputSource
import org.xml.sax.SAXParseException
import org.xml.sax.helpers.DefaultHandler
import java.io.StringReader
import java.io.StringWriter
import java.util.IdentityHashMap
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

/**
 * Materializes self-contained master/layout decorations for a slide-only renderer.
 * This is render input, not a rewritten PPTX: placeholder property chains, themes,
 * shape IDs are not resolved here. Relationship-backed media is opt-in, with the
 * owning part's validated media supplied by the adapter. Call once per slide.
 */
internal object PptxSlideInheritance {
    private val presentationNamespaces = setOf(
        "http://schemas.openxmlformats.org/presentationml/2006/main",
        "http://purl.oclc.org/ooxml/presentationml/main"
    )
    private val relationshipNamespaces = setOf(
        "http://schemas.openxmlformats.org/officeDocument/2006/relationships",
        "http://purl.oclc.org/ooxml/officeDocument/relationships"
    )
    private val drawableNames = setOf("sp", "grpSp", "cxnSp", "pic", "graphicFrame", "contentPart")
    private const val markupCompatibility = "http://schemas.openxmlformats.org/markup-compatibility/2006"
    private val drawingNamespaces = setOf(
        "http://schemas.openxmlformats.org/drawingml/2006/main",
        "http://purl.oclc.org/ooxml/drawingml/main"
    )
    private const val svgNamespace = "http://schemas.microsoft.com/office/drawing/2016/SVG/main"

    /** Values are package paths already checked for type, availability and size. */
    data class MediaRelationships(
        val layout: Map<String, String> = emptyMap(),
        val master: Map<String, String> = emptyMap(),
        val reservedSlideIds: Set<String> = emptySet()
    )

    data class MergeResult(val slideXml: String, val mediaRelationships: Map<String, String> = emptyMap())

    /** Compatibility entry point: unresolved relationship-backed objects stay excluded. */
    fun merge(slideXml: String, layoutXml: String?, masterXml: String?): String =
        mergeWithMedia(slideXml, layoutXml, masterXml).slideXml

    fun mergeWithMedia(
        slideXml: String,
        layoutXml: String?,
        masterXml: String?,
        media: MediaRelationships = MediaRelationships()
    ): MergeResult {
        if (layoutXml == null && masterXml == null) return MergeResult(slideXml)
        return try {
            // Validate every supplied part before changing anything: failure is atomic.
            val slide = parsePart(slideXml, "sld")
            val layout = layoutXml?.let { parsePart(it, "sldLayout") }
            val master = masterXml?.let { parsePart(it, "sldMaster") }
            var changed = false
            val usedIds = media.reservedSlideIds.toMutableSet()
            for (element in slide.root.selfAndDescendants()) {
                for (attribute in element.relationshipAttributes()) usedIds.add(attribute.nodeValue)
            }
            val relationships = linkedMapOf<String, String>()
            var nextId = 1
            val sourceIds = IdentityHashMap<Part, MutableMap<String, String>>()

            fun copy(source: Element, owner: Part, available: Map<String, String>): Element? {
                val copy = copyWithNamespaces(source, slide.document)
                // SVG and raster embeds on one p:pic are optional alternatives. Drop
                // only unavailable embeds in that pair, so an unusable fallback cannot
                // make an otherwise renderable picture fail closed as a whole.
                if (!copy.removeUnavailablePictureAlternatives(available) || !copy.safeToInherit(available)) {
                    return null
                }
                val remapped = sourceIds.getOrPut(owner) { mutableMapOf() }
                for (element in copy.selfAndDescendants()) {
                    for (attribute in element.relationshipAttributes()) {
                        val originalId = attribute.nodeValue
                        val newId = remapped.getOrPut(originalId) {
                            var candidate: String
                            do { candidate = "pptxInheritedMedia${nextId++}" } while (!usedIds.add(candidate))
                            relationships[candidate] = available.getValue(originalId)
                            candidate
                        }
                        // Keep the source's relationship namespace and qualified name.
                        // Rebinding a conventional `r` prefix can change QName-valued
                        // markup-compatibility attributes such as mc:Ignorable="r".
                        val qualifiedName = attribute.nodeName
                        val namespace = attribute.namespaceURI
                        element.removeAttributeNS(attribute.namespaceURI, attribute.localName)
                        element.setAttributeNS(namespace, qualifiedName, newId)
                    }
                }
                return copy
            }

            if (slide.background == null) {
                val background = layout?.background?.let { copy(it, layout, media.layout) }
                    ?: master?.background?.let { copy(it, master, media.master) }
                if (background != null) {
                    slide.common.insertBefore(background, slide.tree)
                    changed = true
                }
            }

            // A slide can hide all inherited graphics; a layout can hide its master's
            // graphics without hiding its own. Neither switch disables background fill.
            if (slide.root.showsMasterShapes()) {
                val inherited = buildList {
                    if (layout == null || layout.root.showsMasterShapes()) {
                        if (master != null) addAll(master.decorations().mapNotNull { copy(it, master, media.master) })
                    }
                    if (layout != null) addAll(layout.decorations().mapNotNull { copy(it, layout, media.layout) })
                }
                // Keep the slide's group metadata first, and its extLst last even
                // when there are no existing drawable children.
                val anchor = slide.tree.children().firstOrNull {
                    !it.isPresentation("nvGrpSpPr") && !it.isPresentation("grpSpPr")
                }
                for (decoration in inherited) {
                    slide.tree.insertBefore(decoration, anchor)
                    changed = true
                }
            }
            if (changed) MergeResult(serialize(slide.document), relationships) else MergeResult(slideXml)
        } catch (_: Exception) {
            // Corrupt, ambiguous or unsupported XML must not prevent opening a slide.
            MergeResult(slideXml)
        }
    }

    private data class Part(val document: Document, val common: Element, val tree: Element) {
        val root: Element get() = document.documentElement
        val background: Element? get() = common.children().singleOrNull { it.isPresentation("bg") }

        fun decorations(): List<Element> = tree.children().filter {
            val drawable = (it.namespaceURI in presentationNamespaces && it.localName in drawableNames) ||
                (it.namespaceURI == markupCompatibility && it.localName == "AlternateContent")
            drawable
        }
    }

    private fun Element.showsMasterShapes(): Boolean = getAttribute("showMasterSp").trim() !in setOf("0", "false")

    private fun Element.isPresentation(name: String): Boolean =
        namespaceURI in presentationNamespaces && localName == name

    private fun Element.children(): List<Element> =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

    private fun Element.safeToInherit(media: Map<String, String>): Boolean =
        selfAndDescendants().all { element ->
            // Do not paint master/layout prompts as actual slide text. A group or
            // AlternateContent containing a placeholder is conservatively skipped whole.
            if (element.isPresentation("ph")) return@all false
            element.relationshipAttributes().all { attribute ->
                // Only embedded image references are eligible, never links, charts or hyperlinks.
                val imageBlip = (element.namespaceURI in drawingNamespaces && element.localName == "blip") ||
                    (element.namespaceURI == svgNamespace && element.localName == "svgBlip")
                imageBlip && attribute.localName == "embed" && media.containsKey(attribute.nodeValue)
            }
        }

    /**
     * Remove unavailable r:embed attributes only for the standard raster/SVG pair
     * inside a picture. All remaining relationships still pass safeToInherit, which
     * continues to reject links, hyperlinks, charts, and unresolved required media.
     */
    private fun Element.removeUnavailablePictureAlternatives(media: Map<String, String>): Boolean {
        val pictures = selfAndDescendants().filter { it.isPresentation("pic") }
        for (picture in pictures) {
            val blips = picture.selfAndDescendants().filter { it.isDrawing("blip") }
            if (blips.size != 1) continue
            val raster = blips.single()
            val svgBlips = raster.selfAndDescendants().filter {
                it.namespaceURI == svgNamespace && it.localName == "svgBlip"
            }
            if (svgBlips.size != 1) continue
            val svg = svgBlips.single()
            val rasterEmbeds = raster.relationshipAttributes().filter { it.localName == "embed" }
            val svgEmbeds = svg.relationshipAttributes().filter { it.localName == "embed" }
            val candidates = rasterEmbeds + svgEmbeds
            if (candidates.size < 2 ||
                raster.relationshipAttributes().size != rasterEmbeds.size ||
                svg.relationshipAttributes().size != svgEmbeds.size ||
                candidates.none { media.containsKey(it.nodeValue) }
            ) {
                continue
            }

            for (attribute in candidates.filterNot { media.containsKey(it.nodeValue) }) {
                val embed = attribute as? org.w3c.dom.Attr ?: return false
                val owner = embed.ownerElement ?: return false
                owner.removeAttributeNS(embed.namespaceURI, embed.localName)
            }
        }
        return true
    }

    private fun Element.isDrawing(name: String): Boolean =
        namespaceURI in drawingNamespaces && localName == name

    private fun Element.selfAndDescendants(): List<Element> {
        val descendants = getElementsByTagName("*")
        return listOf(this) + (0 until descendants.length).map { descendants.item(it) as Element }
    }

    private fun Element.relationshipAttributes(): List<org.w3c.dom.Node> =
        (0 until attributes.length).map { attributes.item(it) }
            .filter { it.namespaceURI in relationshipNamespaces }

    private fun copyWithNamespaces(source: Element, destination: Document): Element {
        val copy = destination.importNode(source, true) as Element
        val seen = mutableSetOf<String>()
        var ancestor: Element? = source
        while (ancestor != null) {
            val attributes = ancestor.attributes
            for (i in 0 until attributes.length) {
                val attribute = attributes.item(i)
                if (attribute.namespaceURI == XMLConstants.XMLNS_ATTRIBUTE_NS_URI && seen.add(attribute.nodeName)) {
                    // importNode does not copy declarations inherited from ancestors.
                    // Keep them local to the copy to avoid rebinding slide prefixes,
                    // also retaining prefixes used only in QName values (e.g. Requires).
                    copy.setAttributeNS(attribute.namespaceURI, attribute.nodeName, attribute.nodeValue)
                }
            }
            ancestor = ancestor.parentNode as? Element
        }
        return copy
    }

    private fun parsePart(xml: String, name: String): Part {
        require(!xml.contains("<!DOCTYPE")) { "DTD is not supported" }
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
        }
        // Android and desktop JAXP providers support different subsets of these.
        for ((feature, value) in listOf(
            XMLConstants.FEATURE_SECURE_PROCESSING to true,
            "http://apache.org/xml/features/disallow-doctype-decl" to true,
            "http://xml.org/sax/features/external-general-entities" to false,
            "http://xml.org/sax/features/external-parameter-entities" to false,
            "http://apache.org/xml/features/nonvalidating/load-external-dtd" to false
        )) {
            runCatching { factory.setFeature(feature, value) }
        }
        val document = factory.newDocumentBuilder().apply {
            setEntityResolver { _, _ -> InputSource(StringReader("")) }
            setErrorHandler(object : DefaultHandler() {
                override fun error(e: SAXParseException) { throw e }
                override fun fatalError(e: SAXParseException) { throw e }
            })
        }.parse(InputSource(StringReader(xml)))
        val root = document.documentElement
        require(root.isPresentation(name)) { "Unexpected part root" }
        val common = requireNotNull(root.children().singleOrNull { it.isPresentation("cSld") })
        val tree = requireNotNull(common.children().singleOrNull { it.isPresentation("spTree") })
        require(common.children().count { it.isPresentation("bg") } <= 1) { "Ambiguous background" }
        return Part(document, common, tree)
    }

    private fun serialize(document: Document): String {
        val factory = TransformerFactory.newInstance()
        runCatching { factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
        val writer = StringWriter()
        factory.newTransformer().apply {
            setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes")
            setOutputProperty(OutputKeys.INDENT, "no")
        }.transform(DOMSource(document), StreamResult(writer))
        return writer.toString()
    }
}
