package com.yg.moduread.format

import com.yg.moduread.md.LatexText
import org.w3c.dom.Element

/** PPTX 文本与 OMML 公式渲染。 */
internal object PptxTextSvg {
    var currentBg: String = "#ffffff"
    var pageHeightPt: Double = 540.0

    private data class Box(val x: Double, val y: Double, val w: Double, val h: Double)

    private data class TextStyle(val fontSize: Double, val bold: Boolean, val italic: Boolean, val color: String)
    private data class TextRun(val text: String, val style: TextStyle)
    private data class TextGlyph(val codePoint: Int, val run: TextRun)
    private data class TextLine(val runs: List<TextRun>, val fontSize: Double) {
        val height: Double get() = fontSize * 1.25
    }
    private data class TextSpacing(val value: Double, val percentage: Boolean) {
        fun resolve(fontSize: Double): Double = if (percentage) fontSize * value else value
    }
    private data class TextAutoFit(val fontScale: Double = 1.0, val lineSpacingReduction: Double = 0.0) {
        fun scale(style: TextStyle): TextStyle = style.copy(fontSize = style.fontSize * fontScale)

        fun reduce(spacing: TextSpacing?): TextSpacing? = spacing?.let {
            // 百分比行距直接减去存储的减量：150% - 20% = 130%，不是 150% × 80%。
            // 点行距、段前/段后间距不适用 lnSpcReduction；不能产生负行高。
            if (it.percentage) it.copy(value = (it.value - lineSpacingReduction).coerceAtLeast(0.0)) else it
        }
    }
    private val autoFitPercentPattern = Regex("-?[0-9]+(?:\\.[0-9]+)?%")
    private data class ParagraphLayout(
        val source: Element,
        val style: TextStyle,
        val lines: List<TextLine>,
        val math: Element? = null,
        private val lineSpacing: TextSpacing? = null,
        val spaceBefore: Double = 0.0,
        val spaceAfter: Double = 0.0
    ) {
        fun lineHeight(line: TextLine): Double = lineSpacing?.resolve(line.fontSize) ?: line.height

        // 公式缺省继续保留原有的 1.5 行间距，不把 OMML 当普通字符测宽/折行。
        // 段前/段后不折叠；首末段也计入块高度，绘制和 t/ctr/b 对齐共用同一结果。
        val height: Double get() = spaceBefore + spaceAfter + if (math != null) {
            lineSpacing?.resolve(style.fontSize) ?: (style.fontSize * 1.25 * 1.5)
        } else lines.sumOf { lineHeight(it) }
    }

    fun renderText(
        svg: StringBuilder,
        sp: Element,
        x: Double,
        y: Double,
        w: Double,
        h: Double,
        imageResolver: (String) -> Pair<String, String>?
    ) {
        val body = findDescendant(sp, "a:txBody") ?: return
        val paras = directChildren(body, "p")
        if (paras.isEmpty()) return

        val bodyPr = firstChild(body, "bodyPr")
        val autoFit = readAutoFit(bodyPr)
        // DrawingML 缺省内边距：左右 0.1in，上下 0.05in；属性单位为 EMU。
        val left = readInset(bodyPr, "lIns", 7.2)
        val right = readInset(bodyPr, "rIns", 7.2)
        val top = readInset(bodyPr, "tIns", 3.6)
        val bottom = readInset(bodyPr, "bIns", 3.6)
        // 外层未取得框坐标时，仍从页内安全位置开始，不能因负的居中偏移消失。
        val safeX = if (w > 0) x else 40.0
        val safeW = if (w > 0) w else 880.0
        val safeH = if (h > 0) h else pageHeightPt * 0.8
        val contentX = safeX + left
        val contentY = if (h > 0) y + top else pageHeightPt * 0.18
        val contentW = (safeW - left - right).coerceAtLeast(0.0)
        val contentH = (safeH - top - bottom).coerceAtLeast(0.0)
        // 有限竖排：先在交换宽高的内框横排，再局部旋转；shape 的 xfrm 旋转仍由上层负责。
        // eaVert 近似为整行顺时针旋转，保留拉丁词（如 CONTENT），不实现 CJK 逐字直立/标点 shaping。
        // wordArtVert/mongolianVert 等其他模式、或没有有效框尺寸时，安全回退为现有横排。
        val rotation = if (w > 0 && h > 0) when (bodyPr?.getAttribute("vert")) {
            "vert", "eaVert" -> 90
            "vert270" -> -90
            else -> 0
        } else 0
        val layoutX = if (rotation == 0) contentX else 0.0
        val layoutY = if (rotation == 0) contentY else 0.0
        val layoutW = if (rotation == 0) contentW else contentH
        val layoutH = if (rotation == 0) contentH else contentW
        val wrap = bodyPr?.getAttribute("wrap") != "none"
        val listStyle = firstChild(body, "lstStyle")
        // 必须先完成硬换行和软换行，再按实际行数/字号决定整个文本块的位置。
        val layouts = paras.map { layoutParagraph(it, layoutW, wrap, listStyle, autoFit) }
        val totalH = layouts.sumOf { it.height }
        // 内容溢出时从顶部开始，不让 ctr/b 把开头推到上内边距之外。
        val spareH = (layoutH - totalH).coerceAtLeast(0.0)
        val offsetY = if (h > 0) when (bodyPr?.getAttribute("anchor")) {
            "ctr" -> spareH / 2
            "b" -> spareH
            else -> 0.0 // 包括 anchor=t 和 DrawingML 缺省值 t。
        } else 0.0
        var cy = layoutY + offsetY

        if (rotation != 0) {
            val translateX = contentX + if (rotation == 90) contentW else 0.0
            val translateY = contentY + if (rotation == -90) contentH else 0.0
            svg.append("<g transform=\"translate(").append(fmt(translateX)).append(',')
                .append(fmt(translateY)).append(") rotate(").append(rotation).append(")\">")
        }

        layouts.forEach { layout ->
            val textTop = cy + layout.spaceBefore
            // 公式优先：m:oMath 是结构化数学标记，不是文本。
            // 若只走 collectText，取到的是零散字符，公式会彻底变形或空白。
            val oMath = layout.math
            if (oMath != null) {
                val fontSize = layout.style.fontSize
                // 公式走「OMML → LaTeX → Unicode 线性文本」。
                //
                // 为什么不再手绘 SVG：布局引擎的基线、字宽、嵌套变换
                // 无法靠单测验证，只能肉眼试错，反复失败。
                // 项目里 Latex 已能正确线性化上下标、求和上下限、根号、定界符，
                // 直接复用它的成果远比另写一套可靠。
                val latex = OmmlToLatex.convert(oMath)
                if (latex.isNotEmpty()) {
                    // 在 Latex.parse 的语法树上直接画 SVG。
                    // 不用 LatexText.unicode：它对分式、大运算符上下限返回 null，
                    // 正是这两类让公式显示为空（实测踩过）。
                    runCatching {
                        val box = LatexSvg.render(latex, fontSize, readTextColor(layout.source, currentBg))
                        if (box.svg.isNotEmpty()) {
                            svg.append("<g transform=\"translate(")
                                .append(fmt(layoutX)).append(',').append(fmt(textTop + fontSize)).append(")\">")
                                .append(box.svg)
                                .append("</g>")
                        }
                    }
                }
                cy += layout.height
                return@forEach
            }
            if (layout.lines.any { it.runs.isNotEmpty() }) {
                val defaultStyle = layout.style
                val align = readAlign(layout.source)
                val anchorX = when (align) {
                    "ctr" -> layoutX + layoutW / 2
                    "r" -> layoutX + layoutW
                    else -> layoutX
                }
                val anchor = when (align) {
                    "ctr" -> "middle"
                    "r" -> "end"
                    else -> "start"
                }
                svg.append("<text x=\"").append(fmt(anchorX))
                    .append("\" y=\"").append(fmt(textTop + layout.lines.first().fontSize))
                    .append("\" font-size=\"").append(fmt(defaultStyle.fontSize)).append('"')
                    .append(" text-anchor=\"").append(anchor).append('"')
                    .append(" fill=\"").append(defaultStyle.color).append('"')
                    .append(" font-family=\"sans-serif\" xml:space=\"preserve\">")
                var lineTop = textTop
                for (line in layout.lines) {
                    line.runs.forEachIndexed { index, run ->
                        svg.append("<tspan")
                        if (index == 0) {
                            svg.append(" x=\"").append(fmt(anchorX))
                                .append("\" y=\"").append(fmt(lineTop + line.fontSize)).append('"')
                        }
                        svg.append(" font-size=\"").append(fmt(run.style.fontSize)).append('"')
                            .append(" font-weight=\"").append(if (run.style.bold) "bold" else "normal").append('"')
                            .append(" font-style=\"").append(if (run.style.italic) "italic" else "normal").append('"')
                            .append(" fill=\"").append(run.style.color).append("\">")
                            .append(escape(run.text)).append("</tspan>")
                    }
                    lineTop += layout.lineHeight(line)
                }
                svg.append("</text>")
            }
            cy += layout.height
        }
        if (rotation != 0) svg.append("</g>")
    }

    private fun readInset(bodyPr: Element?, name: String, defaultPt: Double): Double =
        bodyPr?.getAttribute(name)?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
            ?.let { it / PptxSvgUtil.EMU_PER_PT } ?: defaultPt

    private fun readAutoFit(bodyPr: Element?): TextAutoFit {
        val normal = bodyPr?.let { firstChild(it, "normAutofit") } ?: return TextAutoFit()
        // 仅使用文件显式保存的比例；不按溢出推算缩字，也不实现 spAutoFit 的扩框。
        // DrawingML 的 fontScale 为 1%..100%，lnSpcReduction 为 0%..13200%。
        return TextAutoFit(
            readAutoFitPercentage(normal, "fontScale", 0.01..1.0, 1.0),
            readAutoFitPercentage(normal, "lnSpcReduction", 0.0..132.0, 0.0)
        )
    }

    /** 兼容 80000 与 80.000% 两种存储形式；非法值逐属性回退，不能影响另一合法属性。 */
    private fun readAutoFitPercentage(
        normal: Element,
        name: String,
        range: ClosedFloatingPointRange<Double>,
        default: Double
    ): Double {
        val raw = normal.getAttribute(name).trim()
        val ratio = if (autoFitPercentPattern.matches(raw)) {
            raw.dropLast(1).toDoubleOrNull()?.div(100.0)
        } else {
            raw.toIntOrNull()?.div(100000.0)
        }
        return ratio?.takeIf { it.isFinite() && it in range } ?: default
    }

    /** DrawingML 百分比单位为 1/1000%，固定间距单位为 1/100 pt；非法值按缺省处理。 */
    private fun readSpacing(pPr: Element?, name: String): TextSpacing? {
        val spacing = pPr?.let { firstChild(it, name) } ?: return null
        val percent = firstChild(spacing, "spcPct")
        val value = percent ?: firstChild(spacing, "spcPts") ?: return null
        val amount = value.getAttribute("val").toIntOrNull()?.takeIf { it >= 0 } ?: return null
        return if (percent != null) TextSpacing(amount / 100000.0, percentage = true)
        else TextSpacing(amount / 100.0, percentage = false)
    }

    private fun layoutParagraph(
        p: Element,
        width: Double,
        wrap: Boolean,
        listStyle: Element?,
        autoFit: TextAutoFit
    ): ParagraphLayout {
        val pPr = firstChild(p, "pPr")
        // 逐属性回退：run rPr > pPr/defRPr > lstStyle/lvl{lvl+1}pPr/defRPr。
        // DrawingML 级别 0..8；缺省/非法值用 0，不把某级缺失的样式误借自另一有效级别。
        val level = pPr?.getAttribute("lvl")?.toIntOrNull()?.takeIf { it in 0..8 } ?: 0
        val levelRPr = listStyle?.let { firstChild(it, "lvl${level + 1}pPr") }?.let { firstChild(it, "defRPr") }
        val listDefault = readStyle(levelRPr, TextStyle(18.0, false, false, PptxSvgUtil.contrastOn(currentBg)))
        // 先在原始字号上完成继承，再对每个最终样式缩放一次，避免 run 回退时被重复缩字。
        val sourceDefaultStyle = readStyle(pPr?.let { firstChild(it, "defRPr") }, listDefault)
        val defaultStyle = autoFit.scale(sourceDefaultStyle)
        val math = findDescendant(p, "m:oMath")
        if (math != null) {
            val size = readFontSize(findDescendant(p, "a:rPr"), sourceDefaultStyle.fontSize) * autoFit.fontScale
            return createParagraphLayout(p, defaultStyle.copy(fontSize = size), emptyList(), autoFit, math)
        }

        val hardLines = mutableListOf(mutableListOf<TextGlyph>())
        val children = p.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i) as? Element ?: continue
            when (local(child)) {
                "br" -> hardLines.add(mutableListOf())
                "r", "fld" -> {
                    val run = TextRun(collectText(child), autoFit.scale(readStyle(firstChild(child, "rPr"), sourceDefaultStyle)))
                    var offset = 0
                    while (offset < run.text.length) {
                        val cp = run.text.codePointAt(offset)
                        offset += Character.charCount(cp)
                        if (cp == '\r'.code || cp == '\n'.code) {
                            if (cp == '\r'.code && offset < run.text.length && run.text[offset] == '\n') offset++
                            hardLines.add(mutableListOf())
                        } else {
                            hardLines.last().add(TextGlyph(cp, run))
                        }
                    }
                }
            }
        }
        val lines = hardLines.flatMap { wrapLine(it, width, wrap, defaultStyle.fontSize) }
        return createParagraphLayout(p, defaultStyle, lines, autoFit)
    }

    private fun createParagraphLayout(
        p: Element,
        style: TextStyle,
        lines: List<TextLine>,
        autoFit: TextAutoFit,
        math: Element? = null
    ): ParagraphLayout {
        val pPr = firstChild(p, "pPr")
        // 百分比段距以本段最大 run 字号为基准，空段落则回退到段落默认字号。
        val fontSize = lines.maxOfOrNull { it.fontSize } ?: style.fontSize
        return ParagraphLayout(
            p,
            style,
            lines,
            math,
            autoFit.reduce(readSpacing(pPr, "lnSpc")),
            readSpacing(pPr, "spcBef")?.resolve(fontSize) ?: 0.0,
            readSpacing(pPr, "spcAft")?.resolve(fontSize) ?: 0.0
        )
    }

    private fun readStyle(rPr: Element?, fallback: TextStyle): TextStyle = TextStyle(
        readFontSize(rPr, fallback.fontSize),
        readRunFlag(rPr, "b", fallback.bold),
        readRunFlag(rPr, "i", fallback.italic),
        readRunColor(rPr) ?: fallback.color
    )

    private fun wrapLine(glyphs: List<TextGlyph>, width: Double, wrap: Boolean, defaultSize: Double): List<TextLine> {
        if (!wrap || glyphs.isEmpty()) return listOf(textLine(glyphs, defaultSize))
        val lines = ArrayList<TextLine>()
        var start = 0
        while (start < glyphs.size) {
            var end = start
            var used = 0.0
            var breakAt = start
            var hasVisible = false
            while (end < glyphs.size) {
                val glyph = glyphs[end]
                val space = Character.isWhitespace(glyph.codePoint)
                val advance = approximateAdvance(glyph.codePoint, glyph.run.style.fontSize)
                // 行尾空格保留在原行，即使其空白宽度溢出；不制造仅含分隔空格的软换行。
                // 单个字宽超过框宽时仍消费一个码点，确保极窄框不会死循环。
                if (!space && hasVisible && advance > 0.0 && used + advance > width + 0.001) break
                used += advance
                end++
                if (!space) hasVisible = true
                if ((space && hasVisible) || isWide(glyph.codePoint) || (advance == 0.0 && breakAt == end - 1)) {
                    breakAt = end
                }
            }
            val lineEnd = if (end < glyphs.size && breakAt > start) breakAt else end
            lines.add(textLine(glyphs.subList(start, lineEnd), defaultSize))
            start = lineEnd
        }
        return lines
    }

    private fun textLine(glyphs: List<TextGlyph>, defaultSize: Double): TextLine {
        val runs = ArrayList<TextRun>()
        var source: TextRun? = null
        val text = StringBuilder()
        for (glyph in glyphs) {
            // 仅合并同一个源 run 的连续字符，跨行拆分后仍保留字号、颜色和粗斜体。
            if (source !== glyph.run) {
                source?.let { runs.add(it.copy(text = text.toString())) }
                text.setLength(0)
                source = glyph.run
            }
            text.appendCodePoint(glyph.codePoint)
        }
        source?.let { runs.add(it.copy(text = text.toString())) }
        return TextLine(runs, runs.maxOfOrNull { it.style.fontSize } ?: defaultSize)
    }

    /**
     * 确定性的谨慎近似测宽，不是完整字体度量：全角约 1em，普通字符约 0.55em，空格约 0.33em。
     * 不模拟字体 shaping、字偶距；仅支持上述整行竖排旋转，列布局、bullets 和 autofit 未完整支持。
     * 实际字体可能有不同字宽/基线；不能把本近似当成完整的 PowerPoint 排版引擎。
     */
    private fun approximateAdvance(cp: Int, fontSize: Double): Double {
        val type = Character.getType(cp)
        val em = when {
            type == Character.NON_SPACING_MARK.toInt() || type == Character.ENCLOSING_MARK.toInt() -> 0.0
            isWide(cp) -> 1.0
            cp == '\t'.code -> 1.32
            Character.isWhitespace(cp) -> 0.33
            else -> 0.55
        }
        return fontSize * em
    }

    private fun isWide(cp: Int): Boolean = cp in 0x2E80..0xA4CF || cp in 0xAC00..0xD7AF ||
        cp in 0xF900..0xFAFF || cp in 0xFE10..0xFE6F || cp in 0xFF01..0xFF60 ||
        cp in 0xFFE0..0xFFE6 || cp in 0x1F000..0x1FAFF || cp in 0x20000..0x3FFFD

    private fun readFontSize(rPr: Element?, defaultSize: Double): Double =
        rPr?.getAttribute("sz")?.toIntOrNull()?.takeIf { it > 0 }?.let { it / 100.0 } ?: defaultSize

    private fun readRunFlag(rPr: Element?, name: String, defaultValue: Boolean): Boolean =
        when (rPr?.getAttribute(name)) {
            "1", "true", "on" -> true
            "0", "false", "off" -> false
            else -> defaultValue
        }

    private fun readRunColor(rPr: Element?): String? {
        val solid = rPr?.let { firstChild(it, "solidFill") } ?: return null
        val value = firstChild(solid, "srgbClr")?.getAttribute("val").orEmpty()
        return if (value.length == 6) "#$value" else null
    }

    private fun readBox(xfrm: Element?): Box? {
        if (xfrm == null) return null
        // 注意：graphicFrame 的变换在 p:xfrm（presentation 命名空间），
        // 形状在 a:xfrm。调用方应按类型取对应的那个。
        val off = firstChild(xfrm, "off") ?: return null
        val ext = firstChild(xfrm, "ext") ?: return null
        val x = off.getAttribute("x").toDoubleOrNull() ?: return null
        val y = off.getAttribute("y").toDoubleOrNull() ?: return null
        val w = ext.getAttribute("cx").toDoubleOrNull() ?: return null
        val h = ext.getAttribute("cy").toDoubleOrNull() ?: return null
        return Box(x / PptxSvgUtil.EMU_PER_PT, y / PptxSvgUtil.EMU_PER_PT, w / PptxSvgUtil.EMU_PER_PT, h / PptxSvgUtil.EMU_PER_PT)
    }

    private fun readBackground(root: Element): String? {
        val bg = findDescendant(root, "p:bg") ?: return null
        val solid = findDescendant(bg, "a:solidFill") ?: return null
        val clr = firstChild(solid, "a:srgbClr") ?: return null
        val v = clr.getAttribute("val")
        return if (v.length == 6) "#" + v else null
    }

    /** 文字颜色：取 run 的 rPr/solidFill；读不到时按背景明暗自动给出对比色。 */
    fun readTextColor(run: Element?, bgColor: String): String {
        val rPr = run?.let { findDescendant(it, "a:rPr") }
        if (rPr != null) {
            val solid = firstChild(rPr, "a:solidFill")
            if (solid != null) {
                val clr = firstChild(solid, "a:srgbClr")
                val v = clr?.getAttribute("val").orEmpty()
                if (v.length == 6) return "#" + v
            }
        }
        return PptxSvgUtil.contrastOn(bgColor)
    }

    /** 深色底给浅色字，浅色底给深色字。 */
        private fun readAlign(p: Element): String {
        val pPr = firstChild(p, "pPr") ?: return "l"
        return pPr.getAttribute("algn").ifEmpty { "l" }
    }

    /**
     * LaTeX 无法完全线性化时的兜底：去掉命令保留可见字符。
     *
     * 分式、大型运算符上下限这类结构 Latex.unicode 会返回 null，
     * 此时退化为「尽量可读」的纯文本，至少不出现反斜杠命令。
     */
    private fun linearizeFallback(latex: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < latex.length) {
            val c = latex[i]
            when {
                c == '\\' -> {
                    // 跳过命令名，保留其后的内容
                    var j = i + 1
                    while (j < latex.length && latex[j].isLetter()) j++
                    i = j
                }
                c == '{' || c == '}' -> i++
                else -> { sb.append(c); i++ }
            }
        }
        return sb.toString().replace("  ", " ").trim()
    }

    private fun collectText(el: Element): String {
        val sb = StringBuilder()
        val ts = el.getElementsByTagName("a:t")
        for (i in 0 until ts.length) {
            sb.append((ts.item(i) as? Element)?.textContent.orEmpty())
        }
        return sb.toString()
    }

    private fun local(el: Element): String = PptxXml.local(el)
    private fun directChildren(parent: Element, name: String): List<Element> = PptxXml.directChildren(parent, name)
    private fun firstChild(parent: Element, name: String): Element? = PptxXml.firstChild(parent, name)
    private fun findDescendant(parent: Element, name: String): Element? = PptxXml.findDescendant(parent, name)
    private fun fmt(v: Double): String = PptxSvgUtil.fmt(v)
    private fun escape(s: String): String = PptxSvgUtil.escape(s)
}
