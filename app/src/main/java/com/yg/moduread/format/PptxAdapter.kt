package com.yg.moduread.format

import com.yg.moduread.format.Base64Lite as B64
import com.yg.moduread.md.MdBlock
import com.yg.moduread.md.MdInline
import org.w3c.dom.Element

/**
 * PPTX 解析。
 *
 * PPTX 是 ZIP + XML 容器：
 *   ppt/slides/slide1.xml, slide2.xml …  每张幻灯片一个文件
 *   ppt/slides/_rels/slideN.xml.rels     幻灯片到图片的关系
 *   ppt/media 下的图片本体
 *
 * 同时提供有限的逐页版式预览与文本降级，不是完整的 DrawingML 排版引擎。
 */
/**
 * 一份 PPTX 的逐页 SVG。
 *
 * 为什么输出 SVG 而不是结构化文本：PPT 是固定版式文档，
 * 文字与形状都带绝对坐标；转成 SVG 才能保住版式，实现「整页」阅读。
 */
data class SlideDeck(
    /** 每页一个完整 HTML（内嵌 SVG）。 */
    val pages: List<String>,
    /** 页面宽高比（宽/高），用于界面按比例显示。 */
    val aspectRatio: Float
)

object PptxAdapter {

    /** 单张图片上限，避免内存被超大插图拖垮。 */
    private const val MAX_IMAGE_BYTES = 4 * 1024 * 1024

    /** 16:9 默认尺寸（EMU）。 */
    private const val DEFAULT_W = 12192000L
    private const val DEFAULT_H = 6858000L

    private const val PRESENTATION_NS = "http://schemas.openxmlformats.org/presentationml/2006/main"
    private const val STRICT_PRESENTATION_NS = "http://purl.oclc.org/ooxml/presentationml/main"
    private const val OFFICE_REL_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val STRICT_OFFICE_REL_NS = "http://purl.oclc.org/ooxml/officeDocument/relationships"

    private data class PartRelationship(val type: String, val path: String)
    private data class SlideInheritanceParts(
        val layoutPath: String? = null,
        val layoutXml: String? = null,
        val masterPath: String? = null,
        val masterXml: String? = null,
        val themeXml: String? = null
    )

    private fun PartRelationship.hasType(name: String): Boolean =
        type == "$OFFICE_REL_NS/$name" || type == "$STRICT_OFFICE_REL_NS/$name"

    /**
     * 把 PPTX 转成逐页 SVG。失败返回 null，调用方降级为文本解析。
     *
     * 尺寸取自 ppt/presentation.xml 的 sldSz；缺省按 16:9 的
     * 12192000 x 6858000 EMU（即 960x540 pt）。
     */
    fun toDeck(bytes: ByteArray): SlideDeck? {
        val zip = ContainerSupport.readZip(bytes)
        val paths = collectSlidePaths(zip)
        if (paths.isEmpty()) return null

        val size = readSlideSize(zip)
        val wEmu = size.first
        val hEmu = size.second

        val pages = ArrayList<String>(paths.size)
        for (path in paths) {
            // 页序已确定，任何缺页/坏页都整份降级，不能把后续页前移而破坏索引映射。
            val xml = zip.text(path) ?: return null
            val rels = readSlideRels(zip, path)
            val inheritance = readSlideInheritance(zip, path)
            val merged = PptxSlideInheritance.mergeWithMedia(
                slideXml = xml,
                layoutXml = inheritance.layoutXml,
                masterXml = inheritance.masterXml,
                media = PptxSlideInheritance.MediaRelationships(
                    layout = inheritance.layoutPath?.let { readAvailableMediaRels(zip, it) }.orEmpty(),
                    master = inheritance.masterPath?.let { readAvailableMediaRels(zip, it) }.orEmpty(),
                    reservedSlideIds = rels.keys
                )
            )
            val renderRels = rels + merged.mediaRelationships
            val html = PptxSvg.toHtml(
                slideXml = if (inheritance.themeXml == null) merged.slideXml
                    else PptxTheme.resolve(merged.slideXml, inheritance.themeXml,
                        readSlideColorMap(xml, inheritance.layoutXml, inheritance.masterXml)),
                widthEmu = wEmu,
                heightEmu = hEmu,
                imageResolver = { rid ->
                    val mediaPath = renderRels[rid] ?: return@toHtml null
                    val data = zip.get(mediaPath) ?: return@toHtml null
                    if (data.size > MAX_IMAGE_BYTES) return@toHtml null
                    val mime = imageMimeType(mediaPath) ?: return@toHtml null
                    mime to B64.encode(data)
                },
                // 图表不是图片：rels 指向 chartN.xml，取全文交给 ChartSvg 画。
                chartResolver = { rid ->
                    val path2 = renderRels[rid] ?: return@toHtml null
                    if (path2.contains("chart")) zip.text(path2) else null
                }
            ) ?: return null
            pages.add(html)
        }
        if (pages.isEmpty()) return null
        return SlideDeck(pages, wEmu.toFloat() / hEmu.toFloat())
    }

    /** 读 presentation.xml 的 sldSz；读不到按 16:9 默认值。 */
    private fun readSlideSize(zip: ContainerSupport.ZipBundle): Pair<Long, Long> {
        val xml = zip.text("ppt/presentation.xml") ?: return DEFAULT_W to DEFAULT_H
        val root = ContainerSupport.parseXml(xml) ?: return DEFAULT_W to DEFAULT_H
        if (!isPresentationElement(root, "presentation")) return DEFAULT_W to DEFAULT_H
        val el = presentationChild(root, "sldSz") ?: return DEFAULT_W to DEFAULT_H
        val cx = el.getAttribute("cx").toLongOrNull() ?: DEFAULT_W
        val cy = el.getAttribute("cy").toLongOrNull() ?: DEFAULT_H
        return if (cx > 0 && cy > 0) cx to cy else DEFAULT_W to DEFAULT_H
    }

    fun parse(bytes: ByteArray): ParsedDoc {
        val zip = ContainerSupport.readZip(bytes)
        val slidePaths = collectSlidePaths(zip)
        if (slidePaths.isEmpty()) {
            return ParsedDoc(
                listOf(MdBlock.Para(listOf(MdInline.Text("这份 PPTX 里没有找到幻灯片内容。")))),
                ""
            )
        }

        val blocks = ArrayList<MdBlock>()
        val plain = StringBuilder()

        slidePaths.forEachIndexed { index, path ->
            // 每张幻灯片一个二级标题，目录与进度都能据此定位
            val slideTitle = "第 " + (index + 1) + " 页"
            blocks.add(MdBlock.Heading(2, listOf(MdInline.Text(slideTitle))))
            plain.append(slideTitle).append('\n')
            val root = zip.text(path)?.let(ContainerSupport::parseXml)
            if (root == null) {
                val message = "此页内容缺失或损坏，无法读取。"
                blocks.add(MdBlock.Para(listOf(MdInline.Text(message))))
                plain.append(message).append('\n')
                return@forEachIndexed
            }

            // 文本：a:t 是 DrawingML 里所有可见文字的节点
            for (t in collectTexts(root)) {
                blocks.add(MdBlock.Para(listOf(MdInline.Text(t))))
                plain.append(t).append('\n')
            }

            // 图片：通过 slideN.xml.rels 找到 media 路径
            for (mediaPath in readSlideRels(zip, path).values) {
                if (!isImage(mediaPath)) continue
                val data = zip.get(mediaPath) ?: continue
                if (data.size > MAX_IMAGE_BYTES) continue
                blocks.add(MdBlock.EmbeddedImage(data, ""))
            }
        }

        if (blocks.isEmpty()) {
            blocks.add(MdBlock.Para(listOf(MdInline.Text("这份 PPTX 没有可显示的文本或图片。"))))
        }
        return ParsedDoc(blocks, plain.toString())
    }

    /** 按 presentation 的 sldIdLst 顺序收集页面；结构无效时按文件名数字回退。 */
    private fun collectSlidePaths(zip: ContainerSupport.ZipBundle): List<String> {
        readPresentationSlidePaths(zip)?.let { return it }
        return zip.names()
            .filter { it.startsWith("ppt/slides/slide") && it.endsWith(".xml") }
            .sortedBy { path ->
                path.removePrefix("ppt/slides/slide").removeSuffix(".xml").toIntOrNull()
                    ?: Int.MAX_VALUE
            }
    }

    /** 缺少结构/坏关系可回退；有序关系指向缺失部件仍保留路径，让整份 deck 降级。 */
    private fun readPresentationSlidePaths(zip: ContainerSupport.ZipBundle): List<String>? {
        val presentationXml = zip.text("ppt/presentation.xml") ?: return null
        val presentation = ContainerSupport.parseXml(presentationXml) ?: return null
        if (!isPresentationElement(presentation, "presentation")) return null
        val slideIdList = presentationChild(presentation, "sldIdLst") ?: return null
        val slideIds = elementChildren(slideIdList).filter { isPresentationElement(it, "sldId") }
        if (slideIds.isEmpty()) return null

        val slideRels = readPartRels(zip, "ppt/presentation.xml")
        val ordered = ArrayList<String>(slideIds.size)
        val seen = HashSet<String>()
        for (slideId in slideIds) {
            val relationshipId = relationshipId(slideId) ?: return null
            val rel = slideRels[relationshipId] ?: return null
            if (!rel.hasType("slide")) return null
            val path = rel.path
            if (!seen.add(path)) return null
            ordered.add(path)
        }
        return ordered
    }

    /** 逐个 a:t 取文字，跳过空白。 */
    private fun collectTexts(root: Element): List<String> {
        val out = ArrayList<String>()
        val els = root.getElementsByTagName("a:t")
        for (i in 0 until els.length) {
            val el = els.item(i) as? Element ?: continue
            val t = (el.textContent ?: "").trim()
            if (t.isNotEmpty()) out.add(t)
        }
        return out
    }

    /** slideN.xml.rels：rId -> media 路径。 */
    private fun readSlideRels(
        zip: ContainerSupport.ZipBundle,
        slidePath: String
    ): Map<String, String> = readPartRels(zip, slidePath).mapValues { it.value.path }

    /** 按当前页的实际 slide → layout → master → theme 关系链读取继承部件。 */
    private fun readSlideInheritance(
        zip: ContainerSupport.ZipBundle,
        slidePath: String
    ): SlideInheritanceParts {
        val layoutPath = readRelatedPartPath(zip, slidePath, "slideLayout")
            ?: return SlideInheritanceParts()
        val layoutXml = zip.text(layoutPath) ?: return SlideInheritanceParts()

        val masterPath = readRelatedPartPath(zip, layoutPath, "slideMaster")
            ?: return SlideInheritanceParts(layoutPath = layoutPath, layoutXml = layoutXml)
        val masterXml = zip.text(masterPath)
            ?: return SlideInheritanceParts(layoutPath = layoutPath, layoutXml = layoutXml, masterPath = masterPath)

        val themePath = readRelatedPartPath(zip, masterPath, "theme")
        val themeXml = themePath?.let(zip::text)
        return SlideInheritanceParts(layoutPath, layoutXml, masterPath, masterXml, themeXml)
    }

    /** Only package-local, usable image parts may enter inherited render input. */
    private fun readAvailableMediaRels(zip: ContainerSupport.ZipBundle, sourcePath: String): Map<String, String> =
        readPartRels(zip, sourcePath).mapNotNull { (id, relationship) ->
            if (!relationship.hasType("image")) return@mapNotNull null
            val bytes = zip.get(relationship.path) ?: return@mapNotNull null
            if (bytes.isEmpty() || bytes.size > MAX_IMAGE_BYTES || imageMimeType(relationship.path) == null) {
                return@mapNotNull null
            }
            id to relationship.path
        }.toMap()

    private fun imageMimeType(path: String): String? = when (path.substringAfterLast('.', "").lowercase()) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        "webp" -> "image/webp"
        "svg" -> "image/svg+xml"
        else -> null
    }

    /** 只返回当前 source part 中唯一、包内且类型匹配的关系目标。 */
    private fun readRelatedPartPath(
        zip: ContainerSupport.ZipBundle,
        sourcePath: String,
        relationshipType: String
    ): String? = readPartRels(zip, sourcePath).values
        .singleOrNull { it.hasType(relationshipType) }
        ?.path
        ?.takeIf { zip.get(it) != null }

    /** 颜色角色由母版定义；布局/页面可覆盖，masterClrMapping 明确退回母版映射。 */
    private fun readSlideColorMap(slideXml: String, layoutXml: String?, masterXml: String?): Map<String, String> {
        fun mapping(element: Element?): Map<String, String> {
            if (element == null) return emptyMap()
            val roles = listOf("bg1", "tx1", "bg2", "tx2", "accent1", "accent2", "accent3",
                "accent4", "accent5", "accent6", "hlink", "folHlink")
            return roles.mapNotNull { role -> element.getAttribute(role).takeIf { it.isNotBlank() }?.let { role to it } }.toMap()
        }
        val masterRoot = masterXml?.let(ContainerSupport::parseXml)
        val master = mapping(masterRoot?.let { root -> elementChildren(root).singleOrNull { localName(it) == "clrMap" } })
        fun overridden(xml: String?, inherited: Map<String, String>): Map<String, String> {
            val root = xml?.let(ContainerSupport::parseXml) ?: return inherited
            val override = elementChildren(root).singleOrNull { localName(it) == "clrMapOvr" } ?: return inherited
            val children = elementChildren(override)
            if (children.any { localName(it) == "masterClrMapping" }) return master
            val colorMap = children.singleOrNull { localName(it) == "overrideClrMapping" } ?: return inherited
            return mapping(colorMap)
        }
        return overridden(slideXml, overridden(layoutXml, master))
    }

    /** 所有部件共用安全的包内 Target 解析，rId 只在所属部件内有效。 */
    private fun readPartRels(
        zip: ContainerSupport.ZipBundle,
        sourcePath: String
    ): Map<String, PartRelationship> {
        val dir = sourcePath.substringBeforeLast('/', "")
        val fileName = sourcePath.substringAfterLast('/')
        val relsPath = dir + "/_rels/" + fileName + ".rels"
        val xml = zip.text(relsPath) ?: return emptyMap()
        val root = ContainerSupport.parseXml(xml) ?: return emptyMap()
        if (localName(root) != "Relationships") return emptyMap()
        val out = HashMap<String, PartRelationship>()
        val seenIds = HashSet<String>()
        for (el in elementChildren(root).filter { localName(it) == "Relationship" }) {
            val id = el.getAttribute("Id")
            val target = el.getAttribute("Target")
            if (id.isEmpty()) continue
            // Never choose between duplicate IDs, including duplicates rejected below.
            if (!seenIds.add(id)) {
                out.remove(id)
                continue
            }
            if (target.isEmpty()) continue
            val mode = el.getAttribute("TargetMode").trim()
            if (mode.isNotEmpty() && !mode.equals("Internal", ignoreCase = true)) continue
            val path = resolvePackageTarget(sourcePath, target) ?: continue
            out[id] = PartRelationship(el.getAttribute("Type"), path)
        }
        return out
    }

    /** 绝对路径从 ZIP 根解析；拒绝 URL、UNC、盘符以及越过包根的 Target。 */
    private fun resolvePackageTarget(sourcePath: String, rawTarget: String): String? {
        val target = rawTarget.replace('\\', '/')
        if (target.isEmpty() || target.startsWith("//") || ':' in target.substringBefore('/')) return null
        val dir = sourcePath.substringBeforeLast('/', "")
        val combined = if (target.startsWith('/')) target else "$dir/$target"
        val segments = ArrayDeque<String>()
        for (segment in combined.split('/')) {
            when (segment) {
                "", "." -> Unit
                ".." -> {
                    // normalizePath clamps excess '..' segments; a relationship must
                    // instead fail closed rather than alias a different package part.
                    if (segments.isEmpty()) return null
                    segments.removeLast()
                }
                else -> segments.addLast(segment)
            }
        }
        return segments.joinToString("/").takeIf { it.isNotEmpty() }
    }

    private fun relationshipId(element: Element): String? {
        val attributes = element.attributes
        for (i in 0 until attributes.length) {
            val attribute = attributes.item(i)
            val name = attribute.localName ?: attribute.nodeName.substringAfter(':', "")
            if (name != "id" || ':' !in attribute.nodeName) continue
            val prefix = attribute.nodeName.substringBefore(':')
            val namespace = attribute.namespaceURI ?: namespaceForPrefix(element, prefix)
            if (namespace == OFFICE_REL_NS || namespace == STRICT_OFFICE_REL_NS) return attribute.nodeValue
        }
        return null
    }

    private fun presentationChild(root: Element, name: String): Element? =
        elementChildren(root).singleOrNull { isPresentationElement(it, name) }

    private fun isPresentationElement(element: Element, name: String): Boolean {
        if (localName(element) != name) return false
        val prefix = element.tagName.substringBefore(':', "")
        val namespace = element.namespaceURI ?: namespaceForPrefix(element, prefix)
        return namespace == PRESENTATION_NS || namespace == STRICT_PRESENTATION_NS || namespace.isNullOrEmpty()
    }

    /** ContainerSupport 的 DOM 非 namespace-aware，需从祖先 xmlns 声明还原前缀绑定。 */
    private fun namespaceForPrefix(element: Element, prefix: String): String? {
        val declaration = if (prefix.isEmpty()) "xmlns" else "xmlns:$prefix"
        var parent: Element? = element
        while (parent != null) {
            if (parent.hasAttribute(declaration)) return parent.getAttribute(declaration)
            parent = parent.parentNode as? Element
        }
        return null
    }

    private fun elementChildren(parent: Element): List<Element> {
        val children = parent.childNodes
        return (0 until children.length).mapNotNull { children.item(it) as? Element }
    }

    private fun localName(element: Element): String =
        element.localName ?: element.tagName.substringAfter(':')

    /** 文本模式的 EmbeddedImage 由 Android 位图解码器消费，不能包含 SVG。 */
    private fun isImage(path: String): Boolean =
        when (path.substringAfterLast('.', "").lowercase()) {
            "png", "jpg", "jpeg", "gif", "bmp", "webp" -> true
            else -> false
        }
}
