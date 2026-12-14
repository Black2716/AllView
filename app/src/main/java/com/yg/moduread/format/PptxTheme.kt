package com.yg.moduread.format

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.InputSource
import org.xml.sax.SAXParseException
import org.xml.sax.helpers.DefaultHandler
import java.io.StringReader
import java.io.StringWriter
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/** 将可确定的主题色物化为 SVG 读取器已支持的 srgbClr，不为缺失颜色猜默认值。 */
internal object PptxTheme {
    private val drawingNamespaces = setOf(
        "http://schemas.openxmlformats.org/drawingml/2006/main",
        "http://purl.oclc.org/ooxml/drawingml/main"
    )
    private val slots = setOf(
        "dk1", "lt1", "dk2", "lt2", "accent1", "accent2", "accent3",
        "accent4", "accent5", "accent6", "hlink", "folHlink"
    )
    private val aliases = mapOf("tx1" to "dk1", "bg1" to "lt1", "tx2" to "dk2", "bg2" to "lt2")
    private val hexColor = Regex("[0-9a-fA-F]{6}")
    private val decimal = Regex("[+-]?(?:[0-9]+(?:\\.[0-9]+)?|\\.[0-9]+)")

    fun resolve(
        slideXml: String,
        themeXml: String?,
        colorMap: Map<String, String> = emptyMap()
    ): String {
        if (themeXml.isNullOrBlank()) return slideXml
        return try {
            val colors = readTheme(parse(themeXml))
            if (colors.isEmpty()) return slideXml
            val slide = parse(slideXml)
            // Copy the live NodeList before replacing its members.
            val all = slide.getElementsByTagName("*")
            val references = (0 until all.length).map { all.item(it) as Element }
                .filter { it.isDrawing("schemeClr") }
            var changed = false
            for (reference in references) {
                val key = reference.getAttribute("val")
                // Map once into the theme palette. An explicit but unknown target
                // must retain the reference, not silently use the default alias.
                val slot = colorMap[key] ?: aliases[key] ?: key
                val base = colors[slot] ?: continue
                val color = transform(base, reference) ?: continue
                val name = reference.prefix?.takeIf { it.isNotEmpty() }?.let { "$it:srgbClr" }
                    ?: "srgbClr"
                val replacement = slide.createElementNS(reference.namespaceURI, name)
                for (i in 0 until reference.attributes.length) {
                    val attr = reference.attributes.item(i)
                    if (attr.nodeName != "val") {
                        replacement.setAttributeNS(attr.namespaceURI, attr.nodeName, attr.nodeValue)
                    }
                }
                replacement.setAttribute("val", color.hex())
                reference.parentNode.replaceChild(replacement, reference)
                changed = true
            }
            if (!changed) slideXml else serialize(slide)
        } catch (_: Exception) {
            // Bad/untrusted XML must not prevent opening the rest of the presentation.
            slideXml
        }
    }

    private fun readTheme(theme: Document): Map<String, Rgb> {
        val root = theme.documentElement
        if (!root.isDrawing("theme")) return emptyMap()
        val elements = root.children().singleOrNull { it.isDrawing("themeElements") }
            ?: return emptyMap()
        val scheme = elements.children().singleOrNull { it.isDrawing("clrScheme") }
            ?: return emptyMap()
        val colors = mutableMapOf<String, Rgb>()
        for ((name, entries) in scheme.children().groupBy { it.localName }) {
            // Duplicate or foreign-namespace entries are ambiguous, not fallback colors.
            val entry = entries.singleOrNull() ?: continue
            if (name !in slots || !entry.isDrawing(name)) continue
            val color = entry.children().singleOrNull() ?: continue
            val hex = when {
                color.isDrawing("srgbClr") -> color.getAttribute("val")
                color.isDrawing("sysClr") -> color.getAttribute("lastClr")
                else -> continue
            }
            if (!hexColor.matches(hex)) continue
            val base = Rgb(
                hex.substring(0, 2).toInt(16) / 255.0,
                hex.substring(2, 4).toInt(16) / 255.0,
                hex.substring(4, 6).toInt(16) / 255.0
            )
            colors[name] = transform(base, color) ?: continue
        }
        return colors
    }

    /**
     * ECMA-376-1 / ISO 29500-1, 20.1.2.3.20/.21/.31/.34:
     * lumMod: L *= p; lumOff: L += p (HSL, keeping H and S, clamped after each step).
     * shade: C *= p; tint: C = C*p + (1-p), in LINEAR RGB, not encoded sRGB.
     * In particular tint=100000 is unchanged, tint=0 is white; shade=0 is black.
     * Apply children in document order; round to 8-bit only when writing the final color.
     *
     * Primary specification (shade 50%: 00FF00 -> 00BC00; tint 50% -> BCFFBC):
     * https://www.ecma-international.org/publications-and-standards/standards/ecma-376/
     * sRGB transfer functions: https://www.w3.org/TR/css-color-4/#color-conversion-code
     */
    private fun transform(base: Rgb, source: Element): Rgb? {
        var rgb = base
        var hsl: Hsl? = null
        for (step in source.children()) {
            if (step.namespaceURI !in drawingNamespaces) return null
            val kind = step.localName
            if (kind !in setOf("lumMod", "lumOff", "tint", "shade")) return null
            if (step.children().isNotEmpty()) return null
            val amount = percentage(step.getAttribute("val")) ?: return null
            if (kind == "lumMod" && amount < 0.0) return null
            when (kind) {
                "lumMod", "lumOff" -> {
                    val current = hsl ?: rgb.toHsl()
                    val lightness = if (kind == "lumMod") current.l * amount else current.l + amount
                    // Retain H/S even if an intermediate lightness reaches black or white.
                    hsl = current.copy(l = lightness.coerceIn(0.0, 1.0))
                }
                else -> {
                    if (amount !in 0.0..1.0) return null
                    rgb = (hsl?.toRgb() ?: rgb).map { channel ->
                        val linear = toLinear(channel)
                        toSrgb(if (kind == "shade") linear * amount else linear * amount + 1 - amount)
                    }
                    hsl = null
                }
            }
        }
        // Unsupported transforms (including alpha) leave schemeClr intact, not a wrong opaque RGB.
        return hsl?.toRgb() ?: rgb
    }

    private fun percentage(value: String): Double? {
        val result = if (value.endsWith('%')) {
            val number = value.dropLast(1)
            if (!decimal.matches(number)) return null
            number.toDoubleOrNull()?.div(100.0)
        } else {
            value.toIntOrNull()?.div(100000.0)
        }
        return result?.takeIf { it.isFinite() }
    }

    private data class Rgb(val r: Double, val g: Double, val b: Double) {
        fun map(f: (Double) -> Double) = Rgb(f(r), f(g), f(b))

        fun hex(): String = listOf(r, g, b).joinToString("") {
            (it.coerceIn(0.0, 1.0) * 255).roundToInt().toString(16).padStart(2, '0')
        }.uppercase(java.util.Locale.ROOT)

        fun toHsl(): Hsl {
            val high = maxOf(r, g, b)
            val low = minOf(r, g, b)
            val delta = high - low
            val lightness = (high + low) / 2
            if (delta == 0.0) return Hsl(0.0, 0.0, lightness)
            val hue = when (high) {
                r -> ((g - b) / delta + 6) % 6
                g -> (b - r) / delta + 2
                else -> (r - g) / delta + 4
            }
            return Hsl(hue, delta / (1 - abs(2 * lightness - 1)), lightness)
        }
    }

    private data class Hsl(val h: Double, val s: Double, val l: Double) {
        fun toRgb(): Rgb {
            val c = (1 - abs(2 * l - 1)) * s
            val x = c * (1 - abs(h % 2 - 1))
            val m = l - c / 2
            val color = when (h.toInt()) {
                0 -> Rgb(c, x, 0.0)
                1 -> Rgb(x, c, 0.0)
                2 -> Rgb(0.0, c, x)
                3 -> Rgb(0.0, x, c)
                4 -> Rgb(x, 0.0, c)
                else -> Rgb(c, 0.0, x)
            }
            return color.map { it + m }
        }
    }

    private fun toLinear(c: Double): Double =
        if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)

    private fun toSrgb(c: Double): Double =
        if (c <= 0.0031308) c * 12.92 else 1.055 * c.pow(1 / 2.4) - 0.055

    private fun Element.isDrawing(name: String): Boolean =
        namespaceURI in drawingNamespaces && localName == name

    private fun Element.children(): List<Element> =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

    private fun parse(xml: String): Document {
        require(!xml.contains("<!DOCTYPE")) { "DTD is not supported" }
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
        }
        // Android and desktop JAXP providers support different subsets of these features.
        for ((feature, value) in listOf(
            XMLConstants.FEATURE_SECURE_PROCESSING to true,
            "http://apache.org/xml/features/disallow-doctype-decl" to true,
            "http://xml.org/sax/features/external-general-entities" to false,
            "http://xml.org/sax/features/external-parameter-entities" to false,
            "http://apache.org/xml/features/nonvalidating/load-external-dtd" to false
        )) {
            runCatching { factory.setFeature(feature, value) }
        }
        return factory.newDocumentBuilder().apply {
            setEntityResolver { _, _ -> InputSource(StringReader("")) }
            setErrorHandler(object : DefaultHandler() {
                override fun error(e: SAXParseException) { throw e }
                override fun fatalError(e: SAXParseException) { throw e }
            })
        }.parse(InputSource(StringReader(xml)))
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
