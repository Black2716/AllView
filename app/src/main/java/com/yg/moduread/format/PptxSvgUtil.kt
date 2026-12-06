package com.yg.moduread.format

import org.w3c.dom.Element

/** PPTX SVG 共享工具。 */
internal object PptxSvgUtil {
    const val EMU_PER_PT = 12700.0
    const val MAX_IMAGE_BYTES = 3 * 1024 * 1024

    fun firstChild(parent: Element, name: String): Element? = PptxXml.firstChild(parent, name)
    fun directChildren(parent: Element, name: String): List<Element> = PptxXml.directChildren(parent, name)
    fun findDescendant(parent: Element, name: String): Element? = PptxXml.findDescendant(parent, name)
    fun collectText(el: Element): String = PptxXml.collectText(el)
    fun fmt(v: Double): String = String.format("%.2f", v)
    fun escape(s: String): String = buildString(s.length + 16) {
        for (c in s) when (c) {
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '&' -> append("&amp;")
            else -> append(c)
        }
    }

    data class Box(val x: Double, val y: Double, val w: Double, val h: Double)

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
        val spPr = firstChild(sp, "spPr") ?: return null
        val ln = firstChild(spPr, "ln") ?: return null
        val solid = firstChild(ln, "solidFill") ?: return null
        val clr = firstChild(solid, "srgbClr") ?: return null
        val v = clr.getAttribute("val")
        return if (v.length == 6) "#" + v else null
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
