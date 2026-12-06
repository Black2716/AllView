package com.yg.moduread.format

import org.w3c.dom.Element

/** PPTX 表格渲染。 */
internal object PptxTableSvg {
    private const val EMU_PER_PT = 12700.0
    var currentBg: String = "#ffffff"

    private data class Box(val x: Double, val y: Double, val w: Double, val h: Double)

    fun renderTable(frame: Element, svg: StringBuilder) {
        val tbl = findDescendant(frame, "a:tbl") ?: return
        val rows = directChildren(tbl, "tr")
        if (rows.isEmpty()) return

        val xfrm = firstChild(frame, "p:xfrm")
            ?: firstChild(frame, "xfrm")
            ?: findDescendant(frame, "a:xfrm")
            ?: findDescendant(frame, "xfrm")
        val box = readBox(xfrm) ?: return
        val (x, y, w, h) = box

        val grid = findDescendant(tbl, "a:tblGrid")
        val colWidths = ArrayList<Double>()
        if (grid != null) {
            for (gc in directChildren(grid, "gridCol")) {
                val raw = gc.getAttribute("w").toDoubleOrNull() ?: 0.0
                if (raw > 0) colWidths.add(raw / EMU_PER_PT)
            }
        }
        val maxCols = maxOf(
            colWidths.size,
            rows.maxOfOrNull { directChildren(it, "tc").size } ?: 0
        ).coerceAtLeast(1)

        val gridSum = colWidths.sum()
        val scale = if (gridSum > 0 && w > 0) (w / gridSum).coerceIn(0.2, 5.0) else 1.0
        val widths: List<Double> = if (colWidths.isEmpty()) {
            List(maxCols) { w / maxCols }
        } else {
            val scaled = colWidths.map { it * scale }
            if (scaled.size >= maxCols) scaled
            else scaled + List(maxCols - scaled.size) { w / maxCols }
        }

        val rowHeights = rows.map { tr ->
            val raw = tr.getAttribute("h").toDoubleOrNull() ?: 0.0
            if (raw > 0) raw / EMU_PER_PT else h / rows.size
        }

        var cy = y
        rows.forEachIndexed { ri, tr ->
            val rh = rowHeights.getOrElse(ri) { h / rows.size }
            var cx = x
            directChildren(tr, "tc").forEachIndexed { ci, tc ->
                val cw = widths.getOrElse(ci) { w / maxCols }
                val fill = readCellFill(tc)
                svg.append("<rect x=\"").append(fmt(cx))
                    .append("\" y=\"").append(fmt(cy))
                    .append("\" width=\"").append(fmt(cw))
                    .append("\" height=\"").append(fmt(rh))
                if (fill != null) {
                    svg.append("\" fill=\"").append(fill)
                } else {
                    svg.append("\" fill=\"none")
                }
                svg.append("\" stroke=\"").append(tableLineColor(tc, currentBg))
                    .append("\" stroke-width=\"0.7\"/>")

                val text = collectText(tc).trim()
                if (text.isNotEmpty()) {
                    val fs = minOf(rh * 0.45, 13.0).coerceAtLeast(6.0)
                    // 按单元格可用宽度折行。
                    // 之前把整格文字塞进一个 <text>，SVG 不会自动换行，
                    // 长文本会溢出到相邻单元格（实测踩过）。
                    val lines = wrapCellText(text, cw - 6.0, fs)
                    val lineH = fs * 1.32
                    var ty = cy + fs * 1.05
                    for (ln in lines) {
                        if (ty > cy + rh - 1.0) break
                        svg.append("<text x=\"").append(fmt(cx + 3))
                            .append("\" y=\"").append(fmt(ty))
                            .append("\" font-size=\"").append(fmt(fs))
                            .append("\" fill=\"").append(PptxTextSvg.readTextColor(tc, currentBg))
                            .append("\" font-family=\"sans-serif\">")
                            .append(escape(ln))
                            .append("</text>")
                        ty += lineH
                    }
                }
                cx += cw
            }
            cy += rh
        }
    }



    /**
     * 按可用宽度把文字折成多行。
     *
     * 宽度按「中日韩字符 1.0 em、其他 0.55 em」估算 ——
     * 比统一算 0.55 准，中文表格才不会一排只放两三个字。
     */
    private fun wrapCellText(text: String, maxWidth: Double, fontSize: Double): List<String> {
        if (maxWidth <= 0 || text.isEmpty()) return listOf(text)
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var w = 0.0
        for (ch in text) {
            val cw = if (isWide(ch)) fontSize else fontSize * 0.55
            if (w + cw > maxWidth && sb.isNotEmpty()) {
                out.add(sb.toString())
                sb.setLength(0)
                w = 0.0
            }
            sb.append(ch)
            w += cw
        }
        if (sb.isNotEmpty()) out.add(sb.toString())
        return if (out.isEmpty()) listOf(text) else out
    }

    /** 全角字符判定：CJK、全角标点、中文标点区间。 */
    private fun isWide(ch: Char): Boolean {
        val c = ch.code
        return (c in 0x4E00..0x9FFF) ||
            (c in 0x3000..0x303F) ||
            (c in 0xFF00..0xFFEF) ||
            (c in 0x3400..0x4DBF)
    }

    /** 单元格底色：a:tcPr 下的 solidFill。 */
    private fun readCellFill(tc: Element): String? {
        val pr = firstChild(tc, "tcPr") ?: return null
        val solid = firstChild(pr, "solidFill") ?: return null
        val clr = firstChild(solid, "srgbClr") ?: return null
        val v = clr.getAttribute("val")
        return if (v.length == 6) "#" + v else null
    }

    /** 表格线颜色：优先取单元格边框色，否则按背景明暗给对比色。 */
    private fun tableLineColor(tc: Element, bg: String): String {
        val pr = firstChild(tc, "tcPr")
        if (pr != null) {
            for (side in listOf("lnL", "lnR", "lnT", "lnB")) {
                val ln = firstChild(pr, side) ?: continue
                val solid = firstChild(ln, "solidFill") ?: continue
                val clr = firstChild(solid, "srgbClr") ?: continue
                val v = clr.getAttribute("val")
                if (v.length == 6) return "#" + v
            }
        }
        return if (PptxSvgUtil.contrastOn(bg) == "#ffffff") "#666666" else "#bbbbbb"
    }

    private fun readBox(xfrm: Element?): Box? {
        if (xfrm == null) return null
        val off = firstChild(xfrm, "off") ?: return null
        val ext = firstChild(xfrm, "ext") ?: return null
        val x = off.getAttribute("x").toDoubleOrNull() ?: return null
        val y = off.getAttribute("y").toDoubleOrNull() ?: return null
        val w = ext.getAttribute("cx").toDoubleOrNull() ?: return null
        val h = ext.getAttribute("cy").toDoubleOrNull() ?: return null
        return Box(x / EMU_PER_PT, y / EMU_PER_PT, w / EMU_PER_PT, h / EMU_PER_PT)
    }

    private fun firstChild(parent: Element, name: String): Element? = PptxXml.firstChild(parent, name)
    private fun findDescendant(parent: Element, name: String): Element? = PptxXml.findDescendant(parent, name)
    private fun directChildren(parent: Element, name: String): List<Element> = PptxXml.directChildren(parent, name)
    private fun collectText(el: Element): String = PptxXml.collectText(el)
    private fun fmt(v: Double): String = String.format("%.2f", v)
    private fun escape(s: String): String = PptxSvgUtil.escape(s)
}
