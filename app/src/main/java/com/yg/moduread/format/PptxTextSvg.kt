package com.yg.moduread.format

import com.yg.moduread.md.LatexText
import org.w3c.dom.Element

/** PPTX 文本与 OMML 公式渲染。 */
internal object PptxTextSvg {
    var currentBg: String = "#ffffff"
    var pageHeightPt: Double = 540.0

    private data class Box(val x: Double, val y: Double, val w: Double, val h: Double)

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

        // 首个段落的字号决定行高；缺省按框高的 1/6 估
        var fontSize = 18.0
        val firstSz = findDescendant(paras.first(), "a:rPr")
            ?.getAttribute("sz").orEmpty()
        if (firstSz.isNotEmpty()) {
            firstSz.toIntOrNull()?.let { fontSize = it / 100.0 }   // sz 单位是 1/100 pt
        }
        val lineH = fontSize * 1.25

        // 垂直居中：PPT 默认文本框内容居中偏上，这里做居中近似。
        // 若外层没拿到坐标（w/h 为 0），必须给一个安全起点，
        // 否则 (0 - totalH)/2 得到负值，整段文字被画到页面外（实测踩过）。
        val safeX = if (w > 0) x else 40.0
        val safeW = if (w > 0) w else 880.0
        val safeH = if (h > 0) h else pageHeightPt * 0.8
        val totalH = lineH * paras.size
        var cy = if (h > 0) y + (safeH - totalH) / 2 + fontSize else pageHeightPt * 0.18
        if (cy < fontSize) cy = fontSize

        paras.forEach { p ->
            // 调试计数（供测试观察）
            // 公式优先：m:oMath 是结构化数学标记，不是文本。
            // 若只走 collectText，取到的是零散字符，公式会彻底变形或空白。
            val oMath = findDescendant(p, "m:oMath")
            if (oMath != null) {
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
                        val box = LatexSvg.render(latex, fontSize, readTextColor(p, currentBg))
                        if (box.svg.isNotEmpty()) {
                            svg.append("<g transform=\"translate(")
                                .append(fmt(safeX)).append(',').append(fmt(cy)).append(")\">")
                                .append(box.svg)
                                .append("</g>")
                        }
                    }
                }
                cy += lineH * 1.5
                return@forEach
            }
            val text = collectText(p)
            if (text.isNotEmpty()) {
                val align = readAlign(p)
                val anchorX = when (align) {
                    "ctr" -> safeX + safeW / 2
                    "r" -> safeX + safeW
                    else -> safeX
                }
                val anchor = when (align) {
                    "ctr" -> "middle"
                    "r" -> "end"
                    else -> "start"
                }
                // 折行会改变 cy，使后续形状的定位偏移、内容错位甚至消失，
                // 因此这里保持单行输出：文字位置由 PPT 自身的文本框坐标决定。
                svg.append("<text x=\"").append(fmt(anchorX))
                    .append("\" y=\"").append(fmt(cy))
                    .append("\" font-size=\"").append(fmt(fontSize)).append('"')
                    .append(" text-anchor=\"").append(anchor).append('"')
                    .append(" fill=\"").append(readTextColor(p, currentBg)).append('"')
                    .append(" font-family=\"sans-serif\">")
                    .append(escape(text)).append("</text>")
            }
            cy += lineH
        }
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
    private fun fmt(v: Double): String = String.format("%.2f", v)
    private fun escape(s: String): String = PptxSvgUtil.escape(s)
}
