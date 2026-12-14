package com.yg.moduread.format

import org.w3c.dom.Element
import java.util.Locale

/** PPTX SVG 共享工具。 */
internal object PptxSvgUtil {
    const val EMU_PER_PT = 12700.0
    const val MAX_IMAGE_BYTES = 3 * 1024 * 1024
    private val relationshipNamespaces = setOf(
        "http://schemas.openxmlformats.org/officeDocument/2006/relationships",
        "http://purl.oclc.org/ooxml/officeDocument/relationships"
    )
    private val hexColor = Regex("[0-9a-fA-F]{6}")

    fun firstChild(parent: Element, name: String): Element? = PptxXml.firstChild(parent, name)
    fun directChildren(parent: Element, name: String): List<Element> = PptxXml.directChildren(parent, name)
    fun findDescendant(parent: Element, name: String): Element? = PptxXml.findDescendant(parent, name)
    fun collectText(el: Element): String = PptxXml.collectText(el)
    /** SVG numbers always use an ASCII decimal point, independent of device locale. */
    fun fmt(v: Double): String = String.format(Locale.ROOT, "%.2f", v)
    fun escape(s: String): String = buildString(s.length + 16) {
        for (c in s) when (c) {
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '&' -> append("&amp;")
            else -> append(c)
        }
    }

    data class Box(val x: Double, val y: Double, val w: Double, val h: Double)

    data class LineEnd(val type: String, val width: Double, val length: Double)
    data class LineStyle(
        val color: String,
        val width: Double,
        val dash: List<Double>,
        val head: LineEnd?,
        val tail: LineEnd?
    )

    /**
     * ContainerSupport also supplies namespace-unaware DOMs. Resolve declarations in
     * scope in that case; accepting a literal r: prefix would misread rebound prefixes.
     * Unqualified attributes remain a compatibility path for older minimal fixtures.
     */
    fun relationshipAttribute(element: Element, name: String): String? {
        for (namespace in relationshipNamespaces) {
            element.getAttributeNS(namespace, name).takeIf { it.isNotEmpty() }?.let { return it }
        }
        val attributes = element.attributes
        for (i in 0 until attributes.length) {
            val attribute = attributes.item(i)
            val qualified = attribute.nodeName
            if (!qualified.contains(':') || qualified.substringAfter(':') != name) continue
            if (attribute.namespaceURI != null) continue
            val prefix = qualified.substringBefore(':')
            var ancestor: Element? = element
            while (ancestor != null) {
                val declaration = "xmlns:$prefix"
                if (ancestor.hasAttribute(declaration)) {
                    if (ancestor.getAttribute(declaration) in relationshipNamespaces) {
                        return attribute.nodeValue.takeIf { it.isNotEmpty() }
                    }
                    break
                }
                ancestor = ancestor.parentNode as? Element
            }
        }
        return element.getAttribute(name).takeIf { it.isNotEmpty() }
    }

    fun readBox(xfrm: Element?): Box? {
        if (xfrm == null) return null
        val off = firstChild(xfrm, "off") ?: return null
        val ext = firstChild(xfrm, "ext") ?: return null
        val x = off.getAttribute("x").toDoubleOrNull() ?: return null
        val y = off.getAttribute("y").toDoubleOrNull() ?: return null
        val w = ext.getAttribute("cx").toDoubleOrNull() ?: return null
        val h = ext.getAttribute("cy").toDoubleOrNull() ?: return null
        return Box(x / EMU_PER_PT, y / EMU_PER_PT, w / EMU_PER_PT, h / EMU_PER_PT)
    }

    fun readRotation(xfrm: Element?): Double {
        val v = xfrm?.getAttribute("rot").orEmpty()
        return if (v.isEmpty()) 0.0 else (v.toLongOrNull() ?: 0L) / 60000.0
    }

    fun readBackground(root: Element): String? {
        val bg = findDescendant(root, "p:bg") ?: return null
        val solid = findDescendant(bg, "a:solidFill") ?: return null
        val clr = firstChild(solid, "a:srgbClr") ?: return null
        val v = clr.getAttribute("val")
        return if (v.length == 6) "#" + v else null
    }

    fun contrastOn(bg: String): String {
        val hex = bg.removePrefix("#")
        if (hex.length != 6) return "#1b1b1f"
        val r = hex.substring(0,2).toIntOrNull(16) ?: 255
        val g = hex.substring(2,4).toIntOrNull(16) ?: 255
        val b = hex.substring(4,6).toIntOrNull(16) ?: 255
        val luminance = (r * 299 + g * 587 + b * 114) / 1000
        return if (luminance < 128) "#ffffff" else "#1b1b1f"
    }

    fun readFill(sp: Element): String? {
        val spPr = firstChild(sp, "spPr") ?: return null
        val solid = firstChild(spPr, "solidFill") ?: return null
        val clr = firstChild(solid, "srgbClr") ?: return null
        val v = clr.getAttribute("val")
        return if (v.length == 6) "#" + v else null
    }

    fun readStroke(sp: Element): String? {
        return readLine(sp)?.color
    }

    /** Width and dash lengths are SVG user-space points, not raw DrawingML EMU. */
    fun readLine(sp: Element, defaultColor: String? = null): LineStyle? {
        val line = firstChild(sp, "spPr")?.let { firstChild(it, "ln") }
        if (line != null && firstChild(line, "noFill") != null) return null
        val solid = line?.let { firstChild(it, "solidFill") }
        val value = solid?.let { firstChild(it, "srgbClr") }?.getAttribute("val").orEmpty()
        val color = if (hexColor.matches(value)) "#$value" else defaultColor ?: return null
        val width = line?.getAttribute("w")?.toDoubleOrNull()
            ?.takeIf { it.isFinite() && it >= 0.0 }?.div(EMU_PER_PT) ?: 1.0
        if (width == 0.0) return null
        val dash = when (line?.let { firstChild(it, "prstDash") }?.getAttribute("val")) {
            "dot" -> listOf(1.0, 3.0)
            "dash" -> listOf(4.0, 3.0)
            "lgDash" -> listOf(8.0, 3.0)
            "dashDot" -> listOf(4.0, 3.0, 1.0, 3.0)
            "lgDashDot" -> listOf(8.0, 3.0, 1.0, 3.0)
            "lgDashDotDot" -> listOf(8.0, 3.0, 1.0, 3.0, 1.0, 3.0)
            "sysDash" -> listOf(3.0, 1.0)
            "sysDot" -> listOf(1.0, 1.0)
            "sysDashDot" -> listOf(3.0, 1.0, 1.0, 1.0)
            "sysDashDotDot" -> listOf(3.0, 1.0, 1.0, 1.0, 1.0, 1.0)
            else -> emptyList()
        }.map { it * width }
        return LineStyle(color, width, dash,
            line?.let { readLineEnd(firstChild(it, "headEnd")) },
            line?.let { readLineEnd(firstChild(it, "tailEnd")) })
    }

    private fun readLineEnd(end: Element?): LineEnd? {
        if (end == null) return null
        val type = end.getAttribute("type")
        if (type !in setOf("triangle", "stealth", "diamond", "oval", "arrow")) return null
        fun size(attribute: String): Double = when (end.getAttribute(attribute)) {
            "sm" -> 3.0
            "lg" -> 7.0
            else -> 5.0
        }
        return LineEnd(type, size("w"), size("len"))
    }

    /**
     * A bounded uniform-opacity approximation, in document order. alphaMod with an
     * effect container and per-pixel alpha arithmetic cannot be represented by this
     * scalar and are deliberately not evaluated. Invalid amounts are ignored.
     */
    fun readImageOpacity(blip: Element?): Double? {
        if (blip == null) return null
        var opacity = 1.0
        var applied = false
        val children = blip.childNodes
        for (i in 0 until children.length) {
            val effect = children.item(i) as? Element ?: continue
            val kind = PptxXml.local(effect)
            if (kind !in setOf("alphamodfix", "alphamod", "alphaoff")) continue
            if ((0 until effect.childNodes.length).any { effect.childNodes.item(it) is Element }) continue
            val raw = effect.getAttribute("amt").ifEmpty { effect.getAttribute("val") }.trim()
            val amount = if (raw.endsWith('%')) raw.dropLast(1).toDoubleOrNull()?.div(100.0)
                else raw.toDoubleOrNull()?.div(100000.0)
            if (amount == null || !amount.isFinite()) continue
            opacity = (if (kind == "alphaoff") opacity + amount else opacity * amount).coerceIn(0.0, 1.0)
            applied = true
        }
        return opacity.takeIf { applied }
    }

    fun wrapHtml(svg: String, wPt: Int, hPt: Int): String = buildString {
        append("<!DOCTYPE html><html><head><meta charset=\"utf-8\"/>")
        append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"/>")
        append("<style>html,body{margin:0;padding:0;background:#fff;overflow:hidden}")
        append("svg{display:block;width:100%;height:auto;")
        append("aspect-ratio:").append(wPt).append("/").append(hPt).append("}</style>")
        append("</head><body>").append(svg).append("</body></html>")
    }
}
