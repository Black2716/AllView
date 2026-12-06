package com.yg.moduread.format

import com.yg.moduread.format.Base64Lite as B64
import org.w3c.dom.Element
import org.w3c.dom.Node

/**
 * 把一页 PPTX 的 DrawingML 转成 SVG。
 * 拆分为 shape/picture/table/text/chart 渲染器，公开契约保持不变。
 */
object PptxSvg {
    private var currentChartResolver: (String) -> String? = { null }

    /** 把一张幻灯片转成完整 HTML（内嵌 SVG）。 */
    fun toHtml(
        slideXml: String,
        widthEmu: Long,
        heightEmu: Long,
        imageResolver: (String) -> Pair<String, String>?,
        /** rId -> chartN.xml 全文。图表不是图片，必须取到数据自己画。 */
        chartResolver: (String) -> String? = { null }
    ): String? {
        val root = ContainerSupport.parseXml(slideXml) ?: return null
        val wPt = (widthEmu / PptxSvgUtil.EMU_PER_PT).toInt().coerceAtLeast(1)
        val hPt = (heightEmu / PptxSvgUtil.EMU_PER_PT).toInt().coerceAtLeast(1)

        val svg = StringBuilder(16 * 1024)
        svg.append("<svg xmlns=\"http://www.w3.org/2000/svg\" ")
        svg.append("xmlns:xlink=\"http://www.w3.org/1999/xlink\" ")
        svg.append("viewBox=\"0 0 ").append(wPt).append(' ').append(hPt).append("\" ")
        // 不要用 100% 宽高：WebView 里 html/body 的 height:100% 依赖父容器，
        // 在 AndroidView 的测量阶段常常解析为 0，SVG 高度塌成 0 就完全空白。
        // 直接给 pt 尺寸，由外层 CSS 的 aspect-ratio 控制缩放。
        svg.append("width=\"").append(wPt).append("\" height=\"").append(hPt)
            .append("\" preserveAspectRatio=\"xMidYMid meet\">")
        // 背景色必须取自文档本身。
        // 很多 PPT 是深色底 + 白色字，若写死白底，
        // 结果是「白字白底」完全看不见 —— 这正是「全部空白」的根因。
        val bgColor = PptxSvgUtil.readBackground(root) ?: "#ffffff"
        // 存起来给 renderText 用：文字颜色要按背景明暗推导
        PptxTableSvg.currentBg = bgColor
        PptxTextSvg.currentBg = bgColor
        PptxTextSvg.pageHeightPt = hPt.toDouble()
        currentChartResolver = chartResolver
        svg.append("<rect x=\"0\" y=\"0\" width=\"").append(wPt)
            .append("\" height=\"").append(hPt)
            .append("\" fill=\"").append(bgColor).append("\"/>")

        // sp 是形状+文本，pic 是图片，grpSp 是组合（递归）
        renderChildren(root, svg, imageResolver)

        svg.append("</svg>")
        return PptxSvgUtil.wrapHtml(svg.toString(), wPt, hPt)
    }

    /** 递归渲染容器子节点。 */
    private fun renderChildren(
        parent: Element,
        svg: StringBuilder,
        imageResolver: (String) -> Pair<String, String>?
    ) {
        val kids = parent.childNodes
        for (i in 0 until kids.length) {
            val n = kids.item(i)
            if (n.nodeType != Node.ELEMENT_NODE) continue
            val el = n as Element
            when (local(el)) {
                "sp" -> renderShape(el, svg, imageResolver)
                "pic" -> renderPicture(el, svg, imageResolver)
                // 注意：local() 会把标签名转小写，
                // 所以这里必须用小写形式，写 "cSld"/"grpSp" 永远匹配不上 —— 
                // 递归会在这里静默中断，整页只剩白底（实测踩过）。
                // mc:AlternateContent 是兼容层的包装：里面 mc:Choice 放新特性，
                // mc:Fallback 放旧版近似。不处理它会让整块内容（常见于公式）消失 ——
                // 本项目的公式就藏在这层里（实测踩过）。
                "alternatecontent" -> {
                    val choice = firstChild(el, "mc:choice") ?: firstChild(el, "choice")
                    val fallback = firstChild(el, "mc:fallback") ?: firstChild(el, "fallback")
                    val target = choice ?: fallback
                    if (target != null) renderChildren(target, svg, imageResolver)
                }
                "grpsp", "sptree", "csld", "sld" -> renderChildren(el, svg, imageResolver)
                // local() 返回小写标签名，"graphicFrame" 这种驼峰永远匹配不上 ——
                // 表格因此整块被跳过（这是表格不可见的真正原因）。
                "graphicframe" -> {
                    // graphicFrame 既能装表格也能装图表：
                    // 有 a:tbl 就是表格，有 c:chart 就是图表。
                    if (findDescendant(el, "a:tbl") != null) {
                        PptxTableSvg.renderTable(el, svg)
                    } else {
                        renderChart(el, svg)
                    }
                }
                else -> {}
            }
        }
    }

    /** 形状：先画几何体，再叠文本。 */
    private fun renderShape(
        sp: Element,
        svg: StringBuilder,
        imageResolver: (String) -> Pair<String, String>?
    ) {
        val xfrm = findDescendant(sp, "a:xfrm") ?: findDescendant(sp, "xfrm")
        val box = PptxSvgUtil.readBox(xfrm)
        if (box == null) {
            PptxTextSvg.renderText(svg, sp, 0.0, 0.0, 0.0, 0.0, imageResolver)
            return
        }
        val (x, y, w, h) = box
        val rot = PptxSvgUtil.readRotation(xfrm)

        // 几何类型：prstGeom 的 prst 属性，默认矩形
        val prst = findDescendant(sp, "a:prstGeom")
            ?.getAttribute("prst").orEmpty().ifEmpty { "rect" }
        val fill = PptxSvgUtil.readFill(sp)
        val stroke = PptxSvgUtil.readStroke(sp)

        svg.append("<g")
        if (rot != 0.0) {
            val cx = x + w / 2
            val cy = y + h / 2
            svg.append(" transform=\"rotate(").append(fmt(rot))
                .append(' ').append(fmt(cx)).append(' ').append(fmt(cy)).append(")\"")
        }
        svg.append('>')

        when (prst) {
            "ellipse" -> svg.append("<ellipse cx=\"").append(fmt(x + w / 2))
                .append("\" cy=\"").append(fmt(y + h / 2))
                .append("\" rx=\"").append(fmt(w / 2))
                .append("\" ry=\"").append(fmt(h / 2)).append('"')
            "roundRect" -> svg.append("<rect x=\"").append(fmt(x))
                .append("\" y=\"").append(fmt(y))
                .append("\" width=\"").append(fmt(w))
                .append("\" height=\"").append(fmt(h))
                .append("\" rx=\"").append(fmt(minOf(w, h) * 0.12)).append('"')
            "line" -> svg.append("<line x1=\"").append(fmt(x))
                .append("\" y1=\"").append(fmt(y))
                .append("\" x2=\"").append(fmt(x + w))
                .append("\" y2=\"").append(fmt(y + h)).append('"')
                .append(" stroke=\"").append(stroke ?: "#888888").append('"')
                .append(" stroke-width=\"1\" fill=\"none\"/></g>")
                .also { PptxTextSvg.renderText(svg, sp, x, y, w, h, imageResolver); return }
            else -> svg.append("<rect x=\"").append(fmt(x))
                .append("\" y=\"").append(fmt(y))
                .append("\" width=\"").append(fmt(w))
                .append("\" height=\"").append(fmt(h)).append('"')
        }

        // 填充与描边
        if (prst == "line") {
            // 上面已闭合
        } else {
            svg.append(" fill=\"").append(fill ?: "none").append('"')
            if (stroke != null) {
                svg.append(" stroke=\"").append(stroke).append("\" stroke-width=\"1\"")
            }
            svg.append("/>")
            PptxTextSvg.renderText(svg, sp, x, y, w, h, imageResolver)
            svg.append("</g>")
        }
    }

    /** 图片：按目标框缩放，保持比例。 */
    private fun renderPicture(
        pic: Element,
        svg: StringBuilder,
        imageResolver: (String) -> Pair<String, String>?
    ) {
        val blip = findDescendant(pic, "a:blip") ?: return
        val rid = blip.getAttribute("r:embed").ifEmpty { blip.getAttribute("embed") }
        if (rid.isEmpty()) return
        val img = imageResolver(rid) ?: return

        val xfrm = findDescendant(pic, "a:xfrm") ?: findDescendant(pic, "xfrm")
        val box = PptxSvgUtil.readBox(xfrm)
        if (box == null) return
        val (x, y, w, h) = box

        svg.append("<image x=\"").append(fmt(x))
            .append("\" y=\"").append(fmt(y))
            .append("\" width=\"").append(fmt(w))
            .append("\" height=\"").append(fmt(h))
            .append("\" preserveAspectRatio=\"xMidYMid meet\"")
            .append(" xlink:href=\"data:").append(img.first)
            .append(";base64,").append(img.second).append("\"/>")
    }

    /**
     * 图表：从 graphicFrame 找到 c:chart 的 rId，取 chartN.xml 后画成 SVG。
     *
     * 图表在 PPTX 里不是图片，而是「数据 + 样式」的结构化描述，
     * 没有可直接渲染的位图，必须按数据自己画。
     */
    private fun renderChart(frame: Element, svg: StringBuilder) {
        val chartEl = findDescendant(frame, "c:chart") ?: return
        val rid = chartEl.getAttribute("r:id").ifEmpty { chartEl.getAttribute("id") }
        if (rid.isEmpty()) return
        val xml = currentChartResolver.invoke(rid) ?: return

        val xfrm = firstChild(frame, "p:xfrm")
            ?: firstChild(frame, "xfrm")
            ?: findDescendant(frame, "a:xfrm")
            ?: findDescendant(frame, "xfrm")
        val box = PptxSvgUtil.readBox(xfrm) ?: return
        val x = box.x
        val y = box.y
        val w = box.w
        val h = box.h
        if (w <= 0 || h <= 0) return

        val inner = ChartSvg.render(xml, w, h, PptxSvgUtil.contrastOn(PptxTableSvg.currentBg))
        if (inner.isEmpty()) return
        svg.append("<g transform=\"translate(").append(fmt(x)).append(",").append(fmt(y)).append(")\">")
        svg.append(inner)
        svg.append("</g>")
    }

    private fun local(el: Element): String = PptxXml.local(el)
    private fun firstChild(parent: Element, name: String): Element? = PptxXml.firstChild(parent, name)
    private fun findDescendant(parent: Element, name: String): Element? = PptxXml.findDescendant(parent, name)
    private fun fmt(v: Double): String = PptxSvgUtil.fmt(v)
    private fun escape(s: String): String = PptxSvgUtil.escape(s)
}
