package com.yg.moduread.format

import org.w3c.dom.Element
import org.w3c.dom.Node

/**
 * 把一页 PPTX 的 DrawingML 转成 SVG。
 * 拆分为 shape/picture/table/text/chart 渲染器，公开契约保持不变。
 */
object PptxSvg {
    private val pictureMimeTypes = setOf(
        "image/png", "image/jpeg", "image/gif", "image/bmp", "image/webp", "image/svg+xml"
    )

    /** 把一张幻灯片转成完整 HTML；文本/表格仍共享颜色状态，单页生成需串行。 */
    @Synchronized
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
        svg.append("<rect x=\"0\" y=\"0\" width=\"").append(wPt)
            .append("\" height=\"").append(hPt)
            .append("\" fill=\"").append(bgColor).append("\"/>")
        val background = findDescendant(root, "bg")?.let { firstChild(it, "bgPr") }
        val backgroundFill = background?.takeIf { firstChild(it, "noFill") == null }
            ?.let { firstChild(it, "blipFill") }
        if (backgroundFill != null) {
            val paint = renderImagePattern(backgroundFill,
                PptxSvgUtil.Box(0.0, 0.0, wPt.toDouble(), hPt.toDouble()), svg, imageResolver)
            if (paint != null) {
                // A paint-server definition alone is invisible; paint it over the solid
                // fallback, before slide content. Missing images keep that fallback intact.
                svg.append("<rect x=\"0\" y=\"0\" width=\"").append(wPt)
                    .append("\" height=\"").append(hPt)
                    .append("\" fill=\"").append(paint).append("\"/>")
            }
        }

        // sp 是形状+文本，pic 是图片，grpSp 是组合（递归）
        renderChildren(root, svg, imageResolver, chartResolver)

        svg.append("</svg>")
        return PptxSvgUtil.wrapHtml(svg.toString(), wPt, hPt)
    }

    /** 递归渲染容器子节点。 */
    private fun renderChildren(
        parent: Element,
        svg: StringBuilder,
        imageResolver: (String) -> Pair<String, String>?,
        chartResolver: (String) -> String?
    ) {
        val kids = parent.childNodes
        for (i in 0 until kids.length) {
            val n = kids.item(i)
            if (n.nodeType != Node.ELEMENT_NODE) continue
            val el = n as Element
            when (local(el)) {
                "sp", "cxnsp" -> renderShape(el, svg, imageResolver)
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
                    if (target != null) renderChildren(target, svg, imageResolver, chartResolver)
                }
                "grpsp" -> renderGroup(el, svg, imageResolver, chartResolver)
                "sptree", "csld", "sld" -> renderChildren(el, svg, imageResolver, chartResolver)
                // local() 返回小写标签名，"graphicFrame" 这种驼峰永远匹配不上 ——
                // 表格因此整块被跳过（这是表格不可见的真正原因）。
                "graphicframe" -> {
                    // graphicFrame 既能装表格也能装图表：
                    // 有 a:tbl 就是表格，有 c:chart 就是图表。
                    if (findDescendant(el, "a:tbl") != null) {
                        PptxTableSvg.renderTable(el, svg)
                    } else {
                        renderChart(el, svg, chartResolver)
                    }
                }
                else -> {}
            }
        }
    }

    /** 组合的子坐标系先映射到 off/ext，再绕目标框中心翻转、旋转。 */
    private fun renderGroup(
        group: Element,
        svg: StringBuilder,
        imageResolver: (String) -> Pair<String, String>?,
        chartResolver: (String) -> String?
    ) {
        // 只读组自己的属性，不能误取某个子图片/子形状的 xfrm。
        val xfrm = firstChild(group, "grpSpPr")?.let { firstChild(it, "xfrm") }
        val box = PptxSvgUtil.readBox(xfrm)
        val childOff = xfrm?.let { firstChild(it, "chOff") }
        val childExt = xfrm?.let { firstChild(it, "chExt") }
        if (box == null || childOff == null || childExt == null) {
            renderChildren(group, svg, imageResolver, chartResolver)
            return
        }
        val childX = emuAttribute(childOff, "x")
        val childY = emuAttribute(childOff, "y")
        val childW = emuAttribute(childExt, "cx")
        val childH = emuAttribute(childExt, "cy")
        if (childX == null || childY == null || childW == null || childH == null ||
            !validBox(box) || childW <= 0 || childH <= 0
        ) {
            renderChildren(group, svg, imageResolver, chartResolver)
            return
        }
        val scaleX = box.w / childW
        val scaleY = box.h / childH
        val translateX = box.x - childX * scaleX
        val translateY = box.y - childY * scaleY
        if (!scaleX.isFinite() || !scaleY.isFinite() || !translateX.isFinite() || !translateY.isFinite()) {
            renderChildren(group, svg, imageResolver, chartResolver)
            return
        }

        val groupTransform = boxTransform(xfrm, box)
        svg.append("<g transform=\"")
        if (groupTransform.isNotEmpty()) svg.append(groupTransform).append(' ')
        // 比例和矩阵偏移不能用两位小数的 fmt；组坐标常有较大偏移，舍入会积累误差。
        svg.append("matrix(").append(scaleX).append(" 0 0 ").append(scaleY)
            .append(' ').append(translateX).append(' ').append(translateY).append(")\">")
        renderChildren(group, svg, imageResolver, chartResolver)
        svg.append("</g>")
    }

    /** 形状：先画几何体，再叠文本。 */
    private fun renderShape(
        sp: Element,
        svg: StringBuilder,
        imageResolver: (String) -> Pair<String, String>?
    ) {
        val properties = firstChild(sp, "spPr")
        val xfrm = properties?.let { firstChild(it, "xfrm") }
        val box = PptxSvgUtil.readBox(xfrm)
        if (box == null) {
            PptxTextSvg.renderText(svg, sp, 0.0, 0.0, 0.0, 0.0, imageResolver)
            return
        }
        val (x, y, w, h) = box
        val rot = PptxSvgUtil.readRotation(xfrm)

        // 自定义路径不能落入预设形状的默认矩形分支。
        val custom = properties?.let { firstChild(it, "custGeom") }
        val preset = properties?.let { firstChild(it, "prstGeom") }
        val connector = local(sp) == "cxnsp"
        val prst = preset
            ?.getAttribute("prst").orEmpty().ifEmpty { if (connector) "line" else "rect" }
        val lineShape = custom == null && (connector || prst == "line" || prst == "straightConnector1")
        val valid = if (lineShape) {
            x.isFinite() && y.isFinite() && w.isFinite() && h.isFinite() &&
                w >= 0 && h >= 0 && (w > 0 || h > 0)
        } else validBox(box)
        if (!valid) {
            PptxTextSvg.renderText(svg, sp, x, y, w, h, imageResolver)
            return
        }
        val line = PptxSvgUtil.readLine(sp, if (lineShape) "#888888" else null)

        svg.append("<g")
        if (xfrm?.getAttribute("flipH") in listOf("1", "true") ||
            xfrm?.getAttribute("flipV") in listOf("1", "true")) {
            svg.append(" transform=\"").append(boxTransform(xfrm, box)).append('"')
        } else if (rot != 0.0) {
            val cx = x + w / 2
            val cy = y + h / 2
            svg.append(" transform=\"rotate(").append(fmt(rot))
                .append(' ').append(fmt(cx)).append(' ').append(fmt(cy)).append(")\"")
        }
        svg.append('>')
        val stroke = strokeAttributes(line, svg)

        if (lineShape) {
            svg.append("<line x1=\"").append(fmt(x)).append("\" y1=\"").append(fmt(y))
                .append("\" x2=\"").append(fmt(x + w)).append("\" y2=\"").append(fmt(y + h))
                .append("\" fill=\"none\"")
                .append(stroke.ifEmpty { " stroke=\"none\"" }).append("/>")
            PptxTextSvg.renderText(svg, sp, x, y, w, h, imageResolver)
            svg.append("</g>")
            return
        }

        val imageFill = properties?.takeIf { firstChild(it, "noFill") == null }
            ?.let { firstChild(it, "blipFill") }
        val fill = imageFill?.let { renderImagePattern(it, box, svg, imageResolver) }
            ?: PptxSvgUtil.readFill(sp)

        if (custom != null) {
            renderCustomGeometry(custom, box, fill, stroke, svg)
            PptxTextSvg.renderText(svg, sp, x, y, w, h, imageResolver)
            svg.append("</g>")
            return
        }

        when (prst) {
            "triangle" -> {
                val adjustment = triangleAdjustment(preset)
                if (adjustment == null || !validBox(box)) {
                    PptxTextSvg.renderText(svg, sp, x, y, w, h, imageResolver)
                    svg.append("</g>")
                    return
                }
                svg.append("<polygon points=\"").append(fmt(x + w * adjustment)).append(',').append(fmt(y))
                    .append(' ').append(fmt(x)).append(',').append(fmt(y + h))
                    .append(' ').append(fmt(x + w)).append(',').append(fmt(y + h)).append('"')
            }
            "ellipse" -> svg.append("<ellipse cx=\"").append(fmt(x + w / 2))
                .append("\" cy=\"").append(fmt(y + h / 2))
                .append("\" rx=\"").append(fmt(w / 2))
                .append("\" ry=\"").append(fmt(h / 2)).append('"')
            "roundRect" -> svg.append("<rect x=\"").append(fmt(x))
                .append("\" y=\"").append(fmt(y))
                .append("\" width=\"").append(fmt(w))
                .append("\" height=\"").append(fmt(h))
                .append("\" rx=\"").append(fmt(minOf(w, h) * 0.12)).append('"')
            else -> svg.append("<rect x=\"").append(fmt(x))
                .append("\" y=\"").append(fmt(y))
                .append("\" width=\"").append(fmt(w))
                .append("\" height=\"").append(fmt(h)).append('"')
        }

        svg.append(" fill=\"").append(fill ?: "none").append('"').append(stroke).append("/>")
        PptxTextSvg.renderText(svg, sp, x, y, w, h, imageResolver)
        svg.append("</g>")
    }

    /** 仅支持 triangle 的常量 adj；无法求值的公式不伪装成矩形或其他几何体。 */
    private fun triangleAdjustment(preset: Element?): Double? {
        val guides = preset?.let { firstChild(it, "avLst") }
        val adjustment = guides?.let { PptxSvgUtil.directChildren(it, "gd") }
            ?.firstOrNull { it.getAttribute("name") == "adj" } ?: return 0.5
        val formula = adjustment.getAttribute("fmla").trim().split(Regex("\\s+"))
        if (formula.size != 2 || formula[0] != "val") return null
        val value = formula[1].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
        return value.coerceIn(0.0, 100000.0) / 100000.0
    }

    private fun renderCustomGeometry(
        geometry: Element,
        box: PptxSvgUtil.Box,
        fill: String?,
        stroke: String,
        svg: StringBuilder
    ) {
        if (!validBox(box)) return
        val paths = firstChild(geometry, "pathLst") ?: return
        for (path in PptxSvgUtil.directChildren(paths, "path")) {
            val pathFill = when (path.getAttribute("fill")) {
                "", "norm" -> fill ?: "none"
                "none" -> "none"
                // 渐亮/渐暗等模式尚未实现；不要以错误的实心填充冒充。
                else -> continue
            }
            val pathStroke = when (path.getAttribute("stroke")) {
                "", "1", "true" -> stroke.ifEmpty { " stroke=\"none\"" }
                "0", "false" -> " stroke=\"none\""
                else -> continue
            }
            val data = customPathData(path, box) ?: continue
            svg.append("<path d=\"").append(data).append("\" fill=\"").append(pathFill)
                .append('"').append(pathStroke).append("/>")
        }
    }

    /** 整条 path 验证成功后才输出；不支持的命令/guide 坐标不应留下半截实心路径。 */
    private fun customPathData(path: Element, box: PptxSvgUtil.Box): String? {
        val width = path.getAttribute("w").toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: return null
        val height = path.getAttribute("h").toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: return null
        val data = StringBuilder()
        var moved = false
        val commands = path.childNodes
        for (i in 0 until commands.length) {
            val command = commands.item(i) as? Element ?: continue
            val (letter, count) = when (local(command)) {
                "moveto" -> 'M' to 1
                "lnto" -> 'L' to 1
                "cubicbezto" -> 'C' to 3
                "quadbezto" -> 'Q' to 2
                "close" -> 'Z' to 0
                else -> return null
            }
            if (!moved && letter != 'M') return null
            val points = command.childNodes
            val coordinates = ArrayList<Double>(count * 2)
            for (p in 0 until points.length) {
                val point = points.item(p) as? Element ?: continue
                if (local(point) != "pt") return null
                val px = point.getAttribute("x").toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
                val py = point.getAttribute("y").toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
                val x = box.x + (px / width) * box.w
                val y = box.y + (py / height) * box.h
                if (!x.isFinite() || !y.isFinite()) return null
                coordinates.add(x)
                coordinates.add(y)
            }
            if (coordinates.size != count * 2) return null
            if (data.isNotEmpty()) data.append(' ')
            data.append(letter)
            for (coordinate in coordinates) data.append(' ').append(fmt(coordinate))
            if (letter == 'M') moved = true
        }
        return data.toString().takeIf { moved }
    }

    /** 图片：优先 SVG 扩展；源裁剪在目标框内完成，再应用图片自身的翻转/旋转。 */
    private fun renderPicture(
        pic: Element,
        svg: StringBuilder,
        imageResolver: (String) -> Pair<String, String>?
    ) {
        val fill = firstChild(pic, "blipFill") ?: return
        val ordinaryBlip = firstChild(fill, "blip")
        val resolved = resolvePicture(findDescendant(fill, "svgBlip"), imageResolver)
            ?: resolvePicture(ordinaryBlip, imageResolver)
            ?: return
        val img = resolved.image

        val xfrm = firstChild(pic, "spPr")?.let { firstChild(it, "xfrm") }
        val box = PptxSvgUtil.readBox(xfrm) ?: return
        if (!validBox(box)) return
        val (x, y, w, h) = box
        val source = firstChild(fill, "srcRect")
        val left = cropFraction(source, "l") ?: return
        val top = cropFraction(source, "t") ?: return
        val right = cropFraction(source, "r") ?: return
        val bottom = cropFraction(source, "b") ?: return
        val remainingW = 1 - (left + right)
        val remainingH = 1 - (top + bottom)
        if (remainingW <= 0 || remainingH <= 0) return
        val imageBox = PptxSvgUtil.Box(
            x - w * left / remainingW, y - h * top / remainingH,
            w / remainingW, h / remainingH
        )
        if (!validBox(imageBox)) return
        val cropped = left != 0.0 || top != 0.0 || right != 0.0 || bottom != 0.0
        val transform = boxTransform(xfrm, box)
        if (transform.isNotEmpty()) svg.append("<g transform=\"").append(transform).append("\">")
        if (cropped) {
            // 输出位置在本页内单调递增，保证多图/嵌套组的 clip id 唯一，无需全局计数器。
            val clipId = "pptx-picture-${svg.length}"
            svg.append("<defs><clipPath id=\"").append(clipId).append("\" clipPathUnits=\"userSpaceOnUse\">")
                .append("<rect x=\"").append(fmt(x)).append("\" y=\"").append(fmt(y))
                .append("\" width=\"").append(fmt(w)).append("\" height=\"").append(fmt(h))
                .append("\"/></clipPath></defs><g clip-path=\"url(#").append(clipId).append(")\">")
        }

        svg.append("<image x=\"").append(fmt(imageBox.x))
            .append("\" y=\"").append(fmt(imageBox.y))
            .append("\" width=\"").append(fmt(imageBox.w))
            .append("\" height=\"").append(fmt(imageBox.h))
            .append("\" preserveAspectRatio=\"")
            .append(if (cropped || firstChild(fill, "stretch") != null) "none" else "xMidYMid meet").append('"')
            .append(" xlink:href=\"data:").append(img.first)
            .append(";base64,").append(img.second).append('"')
        (PptxSvgUtil.readImageOpacity(resolved.blip)
            ?: PptxSvgUtil.readImageOpacity(ordinaryBlip))?.let { opacity ->
            if (opacity.isFinite()) svg.append(" opacity=\"").append(opacity).append('"')
        }
        svg.append("/>")
        if (cropped) svg.append("</g>")
        val pictureLine = PptxSvgUtil.readLine(pic)
        if (pictureLine != null) {
            // strokeAttributes may emit marker <defs>; finish those before opening rect.
            val pictureStroke = strokeAttributes(pictureLine, svg)
            svg.append("<rect x=\"").append(fmt(x)).append("\" y=\"").append(fmt(y))
                .append("\" width=\"").append(fmt(w)).append("\" height=\"").append(fmt(h))
                .append("\" fill=\"none\"").append(pictureStroke).append("/>")
        }
        if (transform.isNotEmpty()) svg.append("</g>")
    }

    private data class ResolvedPicture(val image: Pair<String, String>, val blip: Element)

    private fun resolvePicture(
        blip: Element?,
        imageResolver: (String) -> Pair<String, String>?
    ): ResolvedPicture? {
        if (blip == null) return null
        // r:link uses the same namespace-aware lookup but is external and intentionally
        // not fetched; only an embedded relationship can resolve to package image data.
        val rid = PptxSvgUtil.relationshipAttribute(blip, "embed") ?: return null
        val image = imageResolver(rid) ?: return null
        // Resolver 负责真实 MIME；不把 EMF/WMF 等不可直接显示的资源改名成 PNG。
        if (image.first.lowercase() !in pictureMimeTypes || image.second.isBlank()) return null
        return ResolvedPicture(image, blip)
    }

    /** Emits only supported, local pattern references after the image relation resolves. */
    private fun renderImagePattern(
        fill: Element,
        box: PptxSvgUtil.Box,
        svg: StringBuilder,
        imageResolver: (String) -> Pair<String, String>?
    ): String? {
        if (!validBox(box)) return null
        val id = "pptx-pattern-${svg.length}"
        val imageSvg = imageFillSvg(fill, box, imageResolver, id, stretchToBox = true) ?: return null
        svg.append(imageSvg)
        return "url(#$id)"
    }

    /** Static crop/fit approximation shared by picture fills and slide backgrounds. */
    private fun imageFillSvg(
        fill: Element,
        box: PptxSvgUtil.Box,
        imageResolver: (String) -> Pair<String, String>?,
        id: String,
        stretchToBox: Boolean
    ): String? {
        val blip = firstChild(fill, "blip") ?: return null
        val resolved = resolvePicture(blip, imageResolver) ?: return null
        val source = firstChild(fill, "srcRect")
        val left = cropFraction(source, "l") ?: return null
        val top = cropFraction(source, "t") ?: return null
        val right = cropFraction(source, "r") ?: return null
        val bottom = cropFraction(source, "b") ?: return null
        val remainingW = 1 - left - right
        val remainingH = 1 - top - bottom
        if (remainingW <= 0.0 || remainingH <= 0.0) return null
        val imageBox = PptxSvgUtil.Box(box.x - box.w * left / remainingW,
            box.y - box.h * top / remainingH, box.w / remainingW, box.h / remainingH)
        if (!validBox(imageBox)) return null
        val imageId = "$id-image"
        val output = StringBuilder()
        // Pattern content uses tile-local coordinates. An explicit matching viewBox
        // makes that origin unambiguous while x/y place the tile in slide coordinates.
        output.append("<defs><pattern id=\"").append(id)
            .append("\" patternUnits=\"userSpaceOnUse\" x=\"").append(fmt(box.x))
            .append("\" y=\"").append(fmt(box.y)).append("\" width=\"").append(fmt(box.w))
            .append("\" height=\"").append(fmt(box.h))
            .append("\" viewBox=\"0 0 ").append(fmt(box.w)).append(' ').append(fmt(box.h))
            .append("\" preserveAspectRatio=\"none\"><image id=\"").append(imageId)
            .append("\" x=\"").append(fmt(imageBox.x - box.x))
            .append("\" y=\"").append(fmt(imageBox.y - box.y))
            .append("\" width=\"").append(fmt(imageBox.w)).append("\" height=\"").append(fmt(imageBox.h))
            .append("\" preserveAspectRatio=\"")
            .append(if (stretchToBox || left != 0.0 || top != 0.0 || right != 0.0 || bottom != 0.0)
                "none" else "xMidYMid meet")
            .append("\" xlink:href=\"data:").append(resolved.image.first).append(";base64,")
            .append(resolved.image.second).append('"')
        PptxSvgUtil.readImageOpacity(resolved.blip)?.let { opacity ->
            if (opacity.isFinite()) output.append(" opacity=\"").append(opacity).append('"')
        }
        output.append("/></pattern></defs>")
        return output.toString()
    }

    /** Emits line styling and bounded, static marker definitions. */
    private fun strokeAttributes(line: PptxSvgUtil.LineStyle?, svg: StringBuilder): String {
        if (line == null) return ""
        return buildString {
            append(" stroke=\"").append(line.color).append("\" stroke-width=\"")
                .append(fmt(line.width)).append('"')
            if (line.dash.isNotEmpty()) append(" stroke-dasharray=\"")
                .append(line.dash.joinToString(" ") { fmt(it) }).append('"')
            line.head?.let { end ->
                append(" marker-start=\"url(#").append(appendMarker(svg, line, end)).append(")\"")
            }
            line.tail?.let { end ->
                append(" marker-end=\"url(#").append(appendMarker(svg, line, end)).append(")\"")
            }
        }
    }

    private fun appendMarker(svg: StringBuilder, line: PptxSvgUtil.LineStyle, end: PptxSvgUtil.LineEnd): String {
        val id = "pptx-marker-${svg.length}-${end.type}"
        val width = end.width
        val length = end.length
        val shape = when (end.type) {
            "oval" -> "<ellipse cx=\"2.5\" cy=\"2.5\" rx=\"2\" ry=\"2\"/>"
            "diamond" -> "<path d=\"M 0 2.5 L 2.5 0 L 5 2.5 L 2.5 5 Z\"/>"
            "stealth" -> "<path d=\"M 0 0 L 5 2.5 L 0 5 L 1.5 2.5 Z\"/>"
            else -> "<path d=\"M 0 0 L 5 2.5 L 0 5 Z\"/>"
        }
        svg.append("<defs><marker id=\"").append(id)
            .append("\" markerUnits=\"strokeWidth\" markerWidth=\"").append(fmt(width))
            .append("\" markerHeight=\"").append(fmt(length)).append("\" viewBox=\"0 0 5 5\" refX=\"2.5\" refY=\"2.5\" orient=\"auto-start-reverse\" overflow=\"visible\"><g fill=\"")
            .append(line.color).append("\">").append(shape).append("</g></marker></defs>")
        return id
    }

    private fun cropFraction(rect: Element?, side: String): Double? {
        val value = rect?.getAttribute(side).orEmpty()
        if (value.isEmpty()) return 0.0
        val fraction = if (value.endsWith('%')) value.dropLast(1).toDoubleOrNull()?.div(100.0)
            else value.toDoubleOrNull()?.div(100000.0)
        return fraction?.takeIf { it.isFinite() }
    }

    private fun emuAttribute(element: Element, name: String): Double? =
        element.getAttribute(name).toDoubleOrNull()?.div(PptxSvgUtil.EMU_PER_PT)?.takeIf { it.isFinite() }

    private fun validBox(box: PptxSvgUtil.Box): Boolean =
        box.x.isFinite() && box.y.isFinite() && box.w.isFinite() && box.h.isFinite() && box.w > 0 && box.h > 0

    /** SVG 从右往左应用：先绕中心翻转，再顺时针旋转（DrawingML 为 1/60000 度）。 */
    private fun boxTransform(xfrm: Element?, box: PptxSvgUtil.Box): String {
        val rotation = PptxSvgUtil.readRotation(xfrm)
        val flipH = xfrm?.getAttribute("flipH") in listOf("1", "true")
        val flipV = xfrm?.getAttribute("flipV") in listOf("1", "true")
        if (rotation == 0.0 && !flipH && !flipV) return ""
        val cx = box.x + box.w / 2
        val cy = box.y + box.h / 2
        return buildString {
            append("translate(").append(cx).append(' ').append(cy).append(')')
            if (rotation != 0.0) append(" rotate(").append(rotation).append(')')
            if (flipH || flipV) append(" scale(").append(if (flipH) -1 else 1)
                .append(' ').append(if (flipV) -1 else 1).append(')')
            append(" translate(").append(-cx).append(' ').append(-cy).append(')')
        }
    }

    /**
     * 图表：从 graphicFrame 找到 c:chart 的 rId，取 chartN.xml 后画成 SVG。
     *
     * 图表在 PPTX 里不是图片，而是「数据 + 样式」的结构化描述，
     * 没有可直接渲染的位图，必须按数据自己画。
     */
    private fun renderChart(frame: Element, svg: StringBuilder, chartResolver: (String) -> String?) {
        val chartEl = findDescendant(frame, "c:chart") ?: return
        val rid = chartEl.getAttribute("r:id").ifEmpty { chartEl.getAttribute("id") }
        if (rid.isEmpty()) return
        val xml = chartResolver(rid) ?: return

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
