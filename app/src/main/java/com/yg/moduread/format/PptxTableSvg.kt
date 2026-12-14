package com.yg.moduread.format

import org.w3c.dom.Element

/** PPTX 表格渲染。 */
internal object PptxTableSvg {
    private const val EMU_PER_PT = 12700.0
    var currentBg: String = "#ffffff"

    private data class Box(val x: Double, val y: Double, val w: Double, val h: Double)
    private data class Fill(val color: String, val opacity: Double)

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
        val requiredCols = rows.maxOfOrNull { tr ->
            val cells = directChildren(tr, "tc")
            val declaredColumns = cells.filterNot { it.getAttribute("hMerge") in listOf("1", "true") }
                .sumOf { it.getAttribute("gridSpan").toIntOrNull()?.takeIf { span -> span > 0 } ?: 1 }
            maxOf(cells.size, declaredColumns)
        } ?: 0
        val maxCols = (colWidths.size.takeIf { it > 0 } ?: requiredCols).coerceAtLeast(1)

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

        // Advance in grid coordinates: gridSpan covers columns; hMerge/vMerge cells are placeholders.
        val covered = Array(rows.size) { BooleanArray(maxCols) }
        var cy = y
        rows.forEachIndexed { ri, tr ->
            val rh = rowHeights.getOrElse(ri) { h / rows.size }
            var gridColumn = 0
            directChildren(tr, "tc").forEach cell@ { tc ->
                if (gridColumn >= maxCols) return@cell
                val colSpan = readSpan(tc, "gridSpan", maxCols - gridColumn)
                val cellX = x + widths.take(gridColumn).sum()
                val cellW = widths.subList(gridColumn, gridColumn + colSpan).sum()
                val cellColumn = gridColumn
                gridColumn += colSpan
                if (tc.getAttribute("hMerge") in listOf("1", "true") ||
                    tc.getAttribute("vMerge") in listOf("1", "true") || covered[ri][cellColumn]) {
                    return@cell
                }
                val rowSpan = readSpan(tc, "rowSpan", rows.size - ri)
                val cellH = rowHeights.subList(ri, ri + rowSpan).sum()
                for (r in ri until ri + rowSpan) {
                    for (c in cellColumn until cellColumn + colSpan) covered[r][c] = true
                }
                val fill = readCellFill(tc)
                svg.append("<rect x=\"").append(fmt(cellX))
                    .append("\" y=\"").append(fmt(cy))
                    .append("\" width=\"").append(fmt(cellW))
                    .append("\" height=\"").append(fmt(cellH))
                    .append("\" fill=\"").append(fill?.color ?: "none").append('"')
                if (fill != null) svg.append(" fill-opacity=\"").append(fmt(fill.opacity)).append('"')
                svg.append("/>")
                renderBorders(tc, svg, Box(cellX, cy, cellW, cellH))
                PptxTextSvg.renderText(svg, textCell(tc), cellX, cy, cellW, cellH) { null }
            }
            cy += rh
        }
    }
    private fun readSpan(tc: Element, name: String, remaining: Int): Int =
        (tc.getAttribute(name).toIntOrNull()?.takeIf { it > 0 } ?: 1).coerceAtMost(remaining)

    /** Map table-specific margins/anchor on a clone; preserve paragraphs, runs and the source DOM. */
    private fun textCell(tc: Element): Element {
        val clone = tc.cloneNode(true) as Element
        val body = firstChild(clone, "txBody") ?: return clone
        val bodyPr = firstChild(body, "bodyPr") ?: clone.ownerDocument.createElement("a:bodyPr")
            .also { body.insertBefore(it, body.firstChild) }
        val pr = firstChild(tc, "tcPr")
        for ((cellAttr, bodyAttr) in listOf(
            "anchor" to "anchor", "marL" to "lIns", "marT" to "tIns",
            "marR" to "rIns", "marB" to "bIns"
        )) {
            if (pr?.hasAttribute(cellAttr) == true) bodyPr.setAttribute(bodyAttr, pr.getAttribute(cellAttr))
        }
        return clone
    }

    /** Keep source color and opacity separate: the actual backdrop may be a shape, not the page. */
    private fun readCellFill(tc: Element): Fill? {
        val pr = firstChild(tc, "tcPr") ?: return null
        return readSolidFill(pr)
    }

    private fun readSolidFill(pr: Element): Fill? {
        if (firstChild(pr, "noFill") != null) return null
        val solid = firstChild(pr, "solidFill") ?: return null
        val clr = firstChild(solid, "srgbClr") ?: return null
        val v = clr.getAttribute("val")
        if (!v.matches(Regex("[0-9a-fA-F]{6}"))) return null
        val alpha = firstChild(clr, "alpha")?.getAttribute("val")?.toDoubleOrNull()
            ?.div(100000.0)?.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0) ?: 1.0
        return Fill("#$v", alpha)
    }

    /** Explicit cell edges only; do not invent a grid or attempt full table-style inheritance. */
    private fun renderBorders(tc: Element, svg: StringBuilder, box: Box) {
        val pr = firstChild(tc, "tcPr") ?: return
        val (x, y, w, h) = box
        for ((side, points) in listOf(
            "lnL" to doubleArrayOf(x, y, x, y + h),
            "lnR" to doubleArrayOf(x + w, y, x + w, y + h),
            "lnT" to doubleArrayOf(x, y, x + w, y),
            "lnB" to doubleArrayOf(x, y + h, x + w, y + h)
        )) {
            val line = firstChild(pr, side) ?: continue
            val fill = readSolidFill(line) ?: continue
            val width = line.getAttribute("w").toDoubleOrNull()
                ?.takeIf { it.isFinite() && it >= 0.0 }?.div(EMU_PER_PT) ?: 1.0
            svg.append("<line x1=\"").append(fmt(points[0])).append("\" y1=\"").append(fmt(points[1]))
                .append("\" x2=\"").append(fmt(points[2])).append("\" y2=\"").append(fmt(points[3]))
                .append("\" stroke=\"").append(fill.color).append("\" stroke-opacity=\"").append(fmt(fill.opacity))
                .append("\" stroke-width=\"").append(fmt(width)).append("\"/>")
        }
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
    private fun fmt(v: Double): String = PptxSvgUtil.fmt(v)
}
