package com.yg.moduread

import com.yg.moduread.format.PptxAdapter
import com.yg.moduread.md.MdBlock
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.Base64
import java.util.zip.ZipInputStream

/** 在公开解析入口验证图片、尺寸、页序和主题关系，不依赖 Android 位图解码。 */
class PptxImageCompatibilityTest {

    @Test
    fun slideSizeUsesLocalNameInsteadOfAssumingThePptPrefix() {
        val presentations = listOf(
            """
                <show:presentation xmlns:show="http://schemas.openxmlformats.org/presentationml/2006/main">
                    <show:sldSz cx="9144000" cy="6858000"/>
                </show:presentation>
            """.trimIndent(),
            """
                <presentation xmlns="http://schemas.openxmlformats.org/presentationml/2006/main">
                    <sldSz cx="9144000" cy="6858000"/>
                </presentation>
            """.trimIndent()
        )
        for (presentation in presentations) {
            val deck = PptxAdapter.toDeck(presentationPptx(
                slideTitles = mapOf("slide1.xml" to "4:3 slide"),
                presentationXml = presentation
            ))

            assertNotNull("非 p 前缀的 presentation 仍应转换", deck)
            assertEquals("应读取 4:3 幻灯片尺寸", 4f / 3f, deck!!.aspectRatio, 0.0001f)
            assertTrue("实际 SVG 也应使用 720 × 540 pt", deck.pages.single().contains("viewBox=\"0 0 720 540\""))
        }
    }

    @Test
    fun deckAndTextParseFollowPresentationSlideRelationshipOrder() {
        val bytes = presentationPptx(
            slideTitles = linkedMapOf("slide1.xml" to "First slide", "slide2.xml" to "Second slide"),
            presentationXml = """
                <show:presentation
                    xmlns:show="http://schemas.openxmlformats.org/presentationml/2006/main"
                    xmlns:rel="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                    <show:sldIdLst>
                        <show:sldId id="258" rel:id="rIdSecond"/>
                        <show:sldId id="257" rel:id="rIdFirst"/>
                    </show:sldIdLst>
                </show:presentation>
            """.trimIndent(),
            presentationRelsXml = """
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                    <Relationship Id="rIdFirst"
                        Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide"
                        Target="slides/slide1.xml"/>
                    <Relationship Id="rIdSecond"
                        Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide"
                        Target="slides/slide2.xml"/>
                </Relationships>
            """.trimIndent()
        )
        val deck = PptxAdapter.toDeck(bytes)

        assertNotNull("presentation 顺序有效时应转换", deck)
        assertEquals(2, deck!!.pages.size)
        assertTrue("第一页应由 rIdSecond 指向 slide2", deck.pages[0].contains("Second slide"))
        assertTrue("第二页应由 rIdFirst 指向 slide1", deck.pages[1].contains("First slide"))

        val plainText = PptxAdapter.parse(bytes).plainText
        assertEquals("文本解析也应按 presentation 顺序", "第 1 页\nSecond slide\n第 2 页\nFirst slide\n", plainText)
    }

    @Test
    fun invalidPresentationSlideOrderFallsBackToNumericOrder() {
        val deck = PptxAdapter.toDeck(
            presentationPptx(
                slideTitles = linkedMapOf("slide1.xml" to "First slide", "slide2.xml" to "Second slide"),
                presentationXml = """
                    <show:presentation
                        xmlns:show="http://schemas.openxmlformats.org/presentationml/2006/main"
                        xmlns:rel="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                        <show:sldIdLst><show:sldId id="258" rel:id="missingRelationship"/></show:sldIdLst>
                    </show:presentation>
                """.trimIndent(),
                presentationRelsXml = """
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                        <Relationship Id="rIdFirst"
                            Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide"
                            Target="slides/slide1.xml"/>
                        <Relationship Id="rIdSecond"
                            Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide"
                            Target="slides/slide2.xml"/>
                    </Relationships>
                """.trimIndent()
            )
        )

        assertNotNull("坏 presentation 顺序应降级而非丢页", deck)
        assertTrue("坏关系时按文件名数字回退", deck!!.pages[0].contains("First slide"))
        assertTrue("坏关系时按文件名数字回退", deck.pages[1].contains("Second slide"))
    }

    @Test
    fun deckUsesEachSlidesOwnLayoutMasterThemeAndAppliesColorTransforms() {
        val deck = PptxAdapter.toDeck(themedPptx())
        assertNotNull("应沿关系链找到各页主题", deck)
        assertEquals(2, deck!!.pages.size)
        val first = deck.pages[0].lowercase()
        val second = deck.pages[1].lowercase()

        assertTrue("第一页背景 bg1 应来自 paletteA", first.contains("fill=\"#f0f1f2\""))
        assertTrue("第一页形状应使用 accent1 的 50% HSL 亮度", first.contains("fill=\"#102030\""))
        assertTrue("第二页背景 bg1 应来自 paletteB", second.contains("fill=\"#fff4e0\""))
        assertTrue("第二页形状应使用另一主题及相同亮度变换", second.contains("fill=\"#203040\""))
        assertTrue("不能串用第一页主题", !second.contains("fill=\"#102030\""))
        assertTrue("不能猜用包内未被引用的 theme1", !first.contains("#ff00ff") && !second.contains("#ff00ff"))
    }

    @Test
    fun missingOrExternalThemeChainPreservesOriginalSlideRendering() {
        val original = page(pptx(extraEntries = mapOf(
            "ppt/slides/slide1.xml" to themedSlide("Theme one").toByteArray(Charsets.UTF_8)
        )))
        val chain = listOf(
            Triple("ppt/slides/_rels/slide1.xml.rels", "slideLayout", "../slideLayouts/layoutA.xml"),
            Triple("ppt/slideLayouts/_rels/layoutA.xml.rels", "slideMaster", "../slideMasters/masterA.xml"),
            Triple("ppt/slideMasters/_rels/masterA.xml.rels", "theme", "../theme/paletteA.xml")
        )
        for ((relsPath, type, target) in chain) {
            val deck = PptxAdapter.toDeck(themedPptx(overrides = mapOf(
                relsPath to relationshipTo(type, target, external = true)
            )))
            assertNotNull(relsPath, deck)
            assertEquals("关系链中的任意外部 Target 都应被拒绝：$relsPath", original, deck!!.pages[0])
        }
        val missingParts = chain.map { it.first } + listOf(
            "ppt/slideLayouts/layoutA.xml", "ppt/slideMasters/masterA.xml", "ppt/theme/paletteA.xml"
        )
        for (missing in missingParts) {
            val deck = PptxAdapter.toDeck(themedPptx(missingEntries = setOf(missing)))
            assertNotNull(missing, deck)
            assertEquals("缺少主题链部件时保留原页：$missing", original, deck!!.pages[0])
        }
    }

    @Test
    fun unrenderableMiddleSlideDegradesTheWholeDeckInsteadOfShiftingPageIndexes() {
        val entries = zipEntries(presentationPptx(
            slideTitles = linkedMapOf(
                "slide1.xml" to "First slide", "slide2.xml" to "Broken slide", "slide3.xml" to "Third slide"
            ),
            presentationXml = """
                <p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"/>
            """.trimIndent()
        )).toMutableMap()
        entries["ppt/slides/slide2.xml"] = "<p:sld><broken>".toByteArray(Charsets.UTF_8)
        val bytes = TestFixtures.zipOf(entries)

        assertNull("第二页无法渲染时不得返回只有第一/三页的 deck", PptxAdapter.toDeck(bytes))
        val fallbackText = PptxAdapter.parse(bytes).plainText
        assertTrue("仍可通过文本降级读取有效页面", fallbackText.contains("First slide"))
        assertTrue("文本降级仍可读取原第三页", fallbackText.contains("Third slide"))
    }

    @Test
    fun deckEmbedsSvgWithCorrectMimeAndUnchangedUtf8Bytes() {
        for (name in listOf("logo.svg", "logo.SVG")) {
            val html = page(pptx(Picture("rId1", name, svg)))
            assertImage(imageUris(html).single(), "image/svg+xml", svg)
        }
    }

    @Test
    fun deckPreservesRasterMimeAndRawBytes() {
        // 最小签名字节仅用于验证容器搬运；位图是否可解码不属于 Adapter 的职责。
        val cases = listOf(
            Triple("png", "image/png", byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47)),
            Triple("jpg", "image/jpeg", byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte())),
            Triple("JPEG", "image/jpeg", byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte())),
            Triple("gif", "image/gif", "GIF89a".toByteArray()),
            Triple("bmp", "image/bmp", "BM".toByteArray()),
            Triple("webp", "image/webp", "RIFF0000WEBP".toByteArray())
        )
        for ((extension, mime, bytes) in cases) {
            val html = page(pptx(Picture("rId1", "image.$extension", bytes)))
            assertImage(imageUris(html).single(), mime, bytes)
        }
    }

    @Test
    fun unknownImageFormatsAreNotMislabelledAsPng() {
        for (name in listOf("image.emf", "image.wmf", "image.bin", "image")) {
            val bytes = pptx(Picture("rId1", name, byteArrayOf(1, 2, 3)))
            assertTrue(name, imageUris(page(bytes)).isEmpty())
            assertTrue(name, PptxAdapter.parse(bytes).blocks.none { it is MdBlock.EmbeddedImage })
        }
    }

    @Test
    fun packageRootAndRelativeTargetsResolveToTheSameImage() {
        for (target in listOf(
            "../media/logo.svg", "/ppt/media/logo.svg", "./../media/./logo.svg",
            "..\\media\\logo.svg", "\\ppt\\media\\logo.svg"
        )) {
            val bytes = pptx(Picture("rId1", "logo.svg", svg, target))
            assertImage(imageUris(page(bytes)).single(), "image/svg+xml", svg)
        }
    }

    @Test
    fun textParseKeepsRootAbsoluteRasterButNeverPassesSvgToBitmapDecoder() {
        val png = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a6ioAAAAASUVORK5CYII="
        )
        val bytes = pptx(
            Picture("rId1", "logo.SVG", svg),
            Picture("rId2", "image.png", png, "/ppt/media/image.png")
        )
        val parsed = PptxAdapter.parse(bytes)
        assertTrue(parsed.plainText.contains("Image compatibility"))
        val images = parsed.blocks.filterIsInstance<MdBlock.EmbeddedImage>()
        assertEquals("SVG 不得交给 Android bitmap decoder", 1, images.size)
        assertArrayEquals(png, images.single().bytes)

        val uris = imageUris(page(bytes))
        assertEquals(2, uris.size)
        assertImage(uris[0], "image/svg+xml", svg)
        assertImage(uris[1], "image/png", png)
    }

    @Test
    fun externalTargetsAreRejectedEvenWhenZipContainsMatchingDecoys() {
        val cases = listOf(
            Triple("../media/image.png", "External", "ppt/media/image.png"),
            Triple("/ppt/media/image.png", "external", "ppt/media/image.png"),
            Triple("https://example.invalid/image.png", null, "https:/example.invalid/image.png"),
            Triple("//example.invalid/image.png", null, "example.invalid/image.png"),
            Triple("file:///tmp/image.png", null, "file:/tmp/image.png"),
            Triple("data:image/png;base64,AQ==", null, "data:image/png;base64,AQ=="),
            Triple("C:\\outside\\image.png", null, "C:/outside/image.png"),
            Triple("\\\\server\\share\\image.png", null, "server/share/image.png")
        )
        val data = byteArrayOf(1, 2, 3)
        for ((target, mode, alias) in cases) {
            val bytes = pptx(
                Picture("rId1", "image.png", data, target, mode),
                // 同时布置根路径与错误相对拼接路径，不能靠「资源恰好不存在」通过测试。
                extraEntries = mapOf(alias to data, "ppt/slides/$alias" to data)
            )
            assertTrue(target, imageUris(page(bytes)).isEmpty())
            val parsed = PptxAdapter.parse(bytes)
            assertTrue(target, parsed.blocks.none { it is MdBlock.EmbeddedImage })
            assertTrue(target, parsed.plainText.contains("Image compatibility"))
        }
    }

    @Test
    fun oversizedImagesAreSkippedWithoutLosingSlideText() {
        val tooLarge = ByteArray(4 * 1024 * 1024 + 1)
        for (extension in listOf("svg", "png")) {
            val bytes = pptx(Picture("rId1", "image.$extension", tooLarge))
            val html = page(bytes)
            assertTrue(imageUris(html).isEmpty())
            assertTrue(html.contains("Image compatibility"))
            val parsed = PptxAdapter.parse(bytes)
            assertTrue(parsed.blocks.none { it is MdBlock.EmbeddedImage })
            assertTrue(parsed.plainText.contains("Image compatibility"))
        }
    }

    @Test
    fun realMainSampleRetainsEverySlideImageWithCorrectMimeAndBytes() {
        val bytes = realSample("DI20250076-何紫明.pptx")
        val entries = zipEntries(bytes)
        val deck = PptxAdapter.toDeck(bytes)
        assertNotNull("主样本应可转换", deck)
        assertEquals(15, deck!!.pages.size)
        val filesByPage = mapOf(
            4 to listOf("image1.jpg"),
            5 to listOf("image2.png"),
            6 to listOf("image3.png", "image4.png", "image5.png"),
            8 to listOf("image6.jpeg", "image7.jpeg"),
            9 to listOf("image8.jpeg", "image9.jpeg", "image10.jpeg", "image11.jpeg"),
            10 to listOf("image12.jpeg", "image13.jpeg", "image14.jpeg", "image15.jpeg"),
            12 to listOf("image16.png"),
            13 to listOf("image17.png"),
            14 to listOf("image18.png")
        )
        assertEquals(18, deck.pages.sumOf { imageUris(it).size })
        deck.pages.forEachIndexed { index, html ->
            val files = filesByPage[index + 1].orEmpty()
            val uris = imageUris(html)
            assertEquals("第 ${index + 1} 页图片数", files.size, uris.size)
            files.forEachIndexed { imageIndex, name ->
                val mime = if (name.endsWith(".png")) "image/png" else "image/jpeg"
                assertImage(uris[imageIndex], mime, entries.getValue("ppt/media/$name"))
            }
        }
    }

    @Test
    fun realSatpSvgResourcesKeepTheirMimeWhenDirectlyReferenced() {
        val entries = zipEntries(realSample("SATP_数理逻辑论文汇报_西工大高清校徽版.pptx"))
        // 原包使用 asvg:svgBlip（由渲染 worker 处理）。直接引用真实 SVG，隔离验证 Adapter。
        for (name in listOf("image1.svg", "image4.svg")) {
            val data = entries.getValue("ppt/media/$name")
            assertTrue("真实 SVG 资源不能为空", data.isNotEmpty())
            val html = page(pptx(Picture("rId1", name, data)))
            assertImage(imageUris(html).single(), "image/svg+xml", data)
        }
    }

    private data class Picture(
        val id: String,
        val name: String,
        val bytes: ByteArray,
        val target: String = "../media/$name",
        val targetMode: String? = null
    )

    private val svg = (
        """<svg xmlns="http://www.w3.org/2000/svg" width="10" height="10">""" +
            """<title>矢量图片</title><rect width="10" height="10" fill="#123456"/></svg>"""
        ).toByteArray(Charsets.UTF_8)

    private fun pptx(vararg pictures: Picture, extraEntries: Map<String, ByteArray> = emptyMap()): ByteArray {
        val pics = pictures.joinToString("") { picture ->
            """
            <p:pic>
                <p:blipFill><a:blip r:embed="${picture.id}"/></p:blipFill>
                <p:spPr><a:xfrm><a:off x="12700" y="12700"/>
                    <a:ext cx="127000" cy="127000"/></a:xfrm></p:spPr>
            </p:pic>
            """.trimIndent()
        }
        val rels = pictures.joinToString("") { picture ->
            val mode = picture.targetMode?.let { " TargetMode=\"$it\"" }.orEmpty()
            """<Relationship Id="${picture.id}" Target="${picture.target}"$mode
                Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image"/>"""
        }
        val entries = linkedMapOf(
            "ppt/slides/slide1.xml" to """
                <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                    xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                    xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                    <p:cSld><p:spTree>
                        <p:sp><p:txBody><a:p><a:r><a:t>Image compatibility</a:t></a:r></a:p></p:txBody></p:sp>
                        $pics
                    </p:spTree></p:cSld>
                </p:sld>
            """.trimIndent().toByteArray(Charsets.UTF_8),
            "ppt/slides/_rels/slide1.xml.rels" to (
                """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
                    rels + "</Relationships>"
                ).toByteArray(Charsets.UTF_8)
        )
        for (picture in pictures) entries["ppt/media/${picture.name}"] = picture.bytes
        entries.putAll(extraEntries)
        return TestFixtures.zipOf(entries)
    }

    private fun presentationPptx(
        slideTitles: Map<String, String>,
        presentationXml: String,
        presentationRelsXml: String? = null
    ): ByteArray {
        val entries = linkedMapOf(
            "ppt/presentation.xml" to presentationXml.toByteArray(Charsets.UTF_8)
        )
        if (presentationRelsXml != null) {
            entries["ppt/_rels/presentation.xml.rels"] = presentationRelsXml.toByteArray(Charsets.UTF_8)
        }
        for ((fileName, title) in slideTitles) {
            entries["ppt/slides/$fileName"] = """
                <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                    xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                    <p:cSld><p:spTree>
                        <p:sp><p:txBody><a:p><a:r><a:t>$title</a:t></a:r></a:p></p:txBody></p:sp>
                    </p:spTree></p:cSld>
                </p:sld>
            """.trimIndent().toByteArray(Charsets.UTF_8)
        }
        return TestFixtures.zipOf(entries)
    }

    private fun themedPptx(
        overrides: Map<String, String> = emptyMap(),
        missingEntries: Set<String> = emptySet()
    ): ByteArray {
        val entries = linkedMapOf(
            "ppt/slides/slide1.xml" to themedSlide("Theme one"),
            "ppt/slides/slide2.xml" to themedSlide("Theme two"),
            "ppt/slides/_rels/slide1.xml.rels" to relationshipTo("slideLayout", "../slideLayouts/layoutA.xml"),
            "ppt/slides/_rels/slide2.xml.rels" to relationshipTo("slideLayout", "/ppt/slideLayouts/layoutB.xml"),
            "ppt/slideLayouts/layoutA.xml" to "<layout/>",
            "ppt/slideLayouts/layoutB.xml" to "<layout/>",
            "ppt/slideLayouts/_rels/layoutA.xml.rels" to relationshipTo("slideMaster", "../slideMasters/masterA.xml"),
            "ppt/slideLayouts/_rels/layoutB.xml.rels" to relationshipTo("slideMaster", "/ppt/slideMasters/masterB.xml"),
            "ppt/slideMasters/masterA.xml" to "<master/>",
            "ppt/slideMasters/masterB.xml" to "<master/>",
            "ppt/slideMasters/_rels/masterA.xml.rels" to relationshipTo("theme", "../theme/paletteA.xml"),
            "ppt/slideMasters/_rels/masterB.xml.rels" to relationshipTo("theme", "/ppt/theme/paletteB.xml"),
            "ppt/theme/theme1.xml" to theme("FF00FF", "FF00FF"),
            "ppt/theme/paletteA.xml" to theme("F0F1F2", "204060"),
            "ppt/theme/paletteB.xml" to theme("FFF4E0", "406080")
        )
        entries.putAll(overrides)
        for (path in missingEntries) entries.remove(path)
        return TestFixtures.zipOfStrings(entries)
    }

    private fun relationshipTo(type: String, target: String, external: Boolean = false): String {
        val mode = if (external) " TargetMode=\"External\"" else ""
        // 每个部件都重用 rId1，验证关系 ID 不跨部件串用；前缀也不固定为默认命名空间。
        return """
            <rel:Relationships xmlns:rel="http://schemas.openxmlformats.org/package/2006/relationships">
                <rel:Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/$type"
                    Target="$target"$mode/>
            </rel:Relationships>
        """.trimIndent()
    }

    private fun themedSlide(title: String): String = """
        <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
            xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
            <p:cSld>
                <p:bg><p:bgPr><a:solidFill><a:schemeClr val="bg1"/></a:solidFill></p:bgPr></p:bg>
                <p:spTree><p:sp>
                    <p:spPr>
                        <a:xfrm><a:off x="12700" y="12700"/><a:ext cx="127000" cy="127000"/></a:xfrm>
                        <a:prstGeom prst="rect"/>
                        <a:solidFill><a:schemeClr val="accent1"><a:lumMod val="50000"/></a:schemeClr></a:solidFill>
                    </p:spPr>
                    <p:txBody><a:p><a:r><a:t>$title</a:t></a:r></a:p></p:txBody>
                </p:sp></p:spTree>
            </p:cSld>
        </p:sld>
    """.trimIndent()

    private fun theme(background: String, accent: String): String = """
        <a:theme xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" name="test">
            <a:themeElements><a:clrScheme name="test">
                <a:lt1><a:srgbClr val="$background"/></a:lt1>
                <a:accent1><a:srgbClr val="$accent"/></a:accent1>
            </a:clrScheme></a:themeElements>
        </a:theme>
    """.trimIndent()

    private fun page(bytes: ByteArray): String {
        val deck = PptxAdapter.toDeck(bytes)
        assertNotNull("即使图片不可用也应保留幻灯片", deck)
        return deck!!.pages.single()
    }

    private fun imageUris(html: String): List<String> =
        Regex("""<image\b[^>]*\b(?:xlink:)?href="([^"]+)"""")
            .findAll(html).map { it.groupValues[1] }.toList()

    private fun assertImage(uri: String, mime: String, bytes: ByteArray) {
        assertEquals("data:$mime;base64", uri.substringBefore(','))
        assertArrayEquals("图片字节必须原样保留", bytes, Base64.getDecoder().decode(uri.substringAfter(',')))
    }

    private fun realSample(name: String): ByteArray {
        val bytes = TestFixtures.readFixtureBytes("sample/regress/$name")
        assumeTrue("本机真实 PPTX 样本 $name 缺失，显式跳过", bytes != null)
        return bytes!!
    }

    private fun zipEntries(bytes: ByteArray): Map<String, ByteArray> {
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory) entries[entry.name] = zip.readBytes()
            }
        }
        return entries
    }
}
