package com.yg.moduread

import com.yg.moduread.format.PptxTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

class PptxThemeTest {
    private val drawing = "http://schemas.openxmlformats.org/drawingml/2006/main"
    private val presentation = "http://schemas.openxmlformats.org/presentationml/2006/main"
    private val palette = linkedMapOf(
        "dk1" to "000000", "lt1" to "FFFFFF", "dk2" to "203040", "lt2" to "EEECE1",
        "accent1" to "204060", "accent2" to "00FF00", "accent3" to "FF0000",
        "accent4" to "0000FF", "accent5" to "ABCDEF", "accent6" to "123456",
        "hlink" to "0000EE", "folHlink" to "800080"
    )

    private fun theme(entries: String = palette.entries.joinToString("") { (name, hex) ->
        "<a:$name><a:srgbClr val=\"$hex\"/></a:$name>"
    }): String = """
        <a:theme xmlns:a="$drawing" name="test">
          <a:themeElements><a:clrScheme name="test">$entries</a:clrScheme></a:themeElements>
        </a:theme>
    """.trimIndent()

    private fun slide(content: String): String =
        """<p:sld xmlns:p="$presentation" xmlns:a="$drawing"><p:cSld>$content</p:cSld></p:sld>"""

    private fun reference(name: String, transforms: String = ""): String =
        """<a:schemeClr val="$name">$transforms</a:schemeClr>"""

    private fun elements(xml: String, localName: String): List<Element> {
        val document = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(InputSource(StringReader(xml)))
        val matches = document.getElementsByTagNameNS("*", localName)
        return (0 until matches.length).map { matches.item(it) as Element }
    }

    private fun resolvedColor(name: String, transforms: String = "", themeXml: String = theme()): String {
        val resolved = PptxTheme.resolve(slide(reference(name, transforms)), themeXml)
        assertEquals("The supported reference must be materialized: $resolved", 0, elements(resolved, "schemeClr").size)
        return elements(resolved, "srgbClr").single().getAttribute("val")
    }

    @Test
    fun resolvesEveryThemeSlotFromAValidTheme() {
        val xml = slide(palette.keys.joinToString("") { reference(it) })
        val result = PptxTheme.resolve(xml, theme())
        assertEquals(palette.values.toList(), elements(result, "srgbClr").map { it.getAttribute("val") })
        assertTrue(elements(result, "schemeClr").isEmpty())
    }

    @Test
    fun defaultAliasesKeepWhiteBackgroundAndDarkText() {
        val xml = slide("""
            <p:bg><p:bgPr><a:solidFill>${reference("bg1")}</a:solidFill></p:bgPr></p:bg>
            <p:sp><p:txBody><a:p><a:r><a:rPr><a:solidFill>${reference("tx1")}</a:solidFill></a:rPr>
              <a:t>深色正文 &amp; 白色纸张</a:t></a:r></a:p></p:txBody></p:sp>
            <a:solidFill>${reference("bg2")}</a:solidFill><a:solidFill>${reference("tx2")}</a:solidFill>
        """.trimIndent())
        val result = PptxTheme.resolve(xml, theme())
        assertEquals(listOf("FFFFFF", "000000", "EEECE1", "203040"),
            elements(result, "srgbClr").map { it.getAttribute("val") })
        assertEquals("深色正文 & 白色纸张", elements(result, "t").single().textContent)
    }

    @Test
    fun explicitDefaultColorMapMatchesOmittedAndEmptyMapping() {
        val defaultMap = linkedMapOf("tx1" to "dk1", "bg1" to "lt1", "tx2" to "dk2", "bg2" to "lt2") +
            palette.keys.associateWith { it }
        val xml = slide(defaultMap.keys.joinToString("") { reference(it) })
        val expected = listOf("000000", "FFFFFF", "203040", "EEECE1") + palette.values.toList()
        val omitted = PptxTheme.resolve(xml, theme())
        assertEquals(omitted, PptxTheme.resolve(xml, theme(), emptyMap()))
        val explicit = PptxTheme.resolve(xml, theme(), defaultMap)
        assertEquals(omitted, explicit)
        assertEquals(expected, elements(explicit, "srgbClr").map { it.getAttribute("val") })
        assertTrue(elements(explicit, "schemeClr").isEmpty())
    }

    @Test
    fun customColorMapOverridesAliasesAndThemeSlotsWithoutChaining() {
        val colorMap = mapOf(
            "tx1" to "lt1", "bg1" to "dk1", "accent1" to "accent2",
            "accent2" to "accent3", "hlink" to "folHlink"
        )
        val references = listOf("tx1", "bg1", "accent1", "accent2", "hlink", "tx2", "bg2", "accent5")
        val xml = slide(references.joinToString("") { reference(it) })
        val result = PptxTheme.resolve(xml, theme(), colorMap)
        assertEquals(listOf("FFFFFF", "000000", "00FF00", "FF0000", "800080", "203040", "EEECE1", "ABCDEF"),
            elements(result, "srgbClr").map { it.getAttribute("val") })
        assertTrue(elements(result, "schemeClr").isEmpty())
    }

    @Test
    fun mappedThemeColorIsSelectedBeforeApplyingReferenceTransforms() {
        val xml = slide(reference("tx1", """<a:lumMod val="50000"/>"""))
        val result = PptxTheme.resolve(xml, theme(), mapOf("tx1" to "accent1"))
        assertEquals("102030", elements(result, "srgbClr").single().getAttribute("val"))
        assertTrue(elements(result, "schemeClr").isEmpty())
    }

    @Test
    fun unknownOrMissingMappedTargetsKeepTheOriginalReference() {
        for (name in listOf("tx1", "bg1", "accent1", "hlink")) {
            val xml = slide(reference(name, """<a:lumMod val="50000"/>"""))
            for (target in listOf("unknown", "tx1", "")) {
                assertEquals("$name -> $target", xml, PptxTheme.resolve(xml, theme(), mapOf(name to target)))
            }
        }
        val sparse = theme("""<a:dk1><a:srgbClr val="000000"/></a:dk1>""")
        val xml = slide(reference("tx1"))
        assertEquals(xml, PptxTheme.resolve(xml, sparse, mapOf("tx1" to "accent2")))
    }

    @Test
    fun systemColorsUseLastClrRatherThanGuessingFromTheSystemName() {
        val xml = theme("""
            <a:dk1><a:sysClr val="windowText" lastClr="102030"/></a:dk1>
            <a:lt1><a:sysClr val="window" lastClr="f0f1f2"/></a:lt1>
        """.trimIndent())
        assertEquals("102030", resolvedColor("tx1", themeXml = xml))
        assertEquals("F0F1F2", resolvedColor("bg1", themeXml = xml))
    }

    @Test
    fun luminanceModulationAndOffsetUseHslNotRgbChannelMultiplication() {
        assertEquals("102030", resolvedColor("accent1", """<a:lumMod val="50000"/>"""))
        assertEquals("306090", resolvedColor("accent1", """<a:lumMod val="50000"/><a:lumOff val="25000"/>"""))
        // A red lightened by 25% has HSL L=.75: not channel-wise red + 25%.
        assertEquals("FF8080", resolvedColor("accent3", """<a:lumOff val="25000"/>"""))
        assertEquals("990000", resolvedColor("accent3", """<a:lumOff val="-20000"/>"""))
    }

    @Test
    fun luminanceTransformsFollowXmlOrderAndKeepHueAtIntermediateBlack() {
        assertEquals("FF0000", resolvedColor("accent3", """<a:lumMod val="50000"/><a:lumOff val="25000"/>"""))
        assertEquals("BF0000", resolvedColor("accent3", """<a:lumOff val="25000"/><a:lumMod val="50000"/>"""))
        assertEquals("FF0000", resolvedColor("accent3", """<a:lumMod val="0"/><a:lumOff val="50000"/>"""))
    }

    @Test
    fun luminanceSupportsPercentSyntaxAndClampsEachStep() {
        assertEquals("FFFFFF", resolvedColor("accent3", """<a:lumMod val="200000"/>"""))
        assertEquals("000000", resolvedColor("accent3", """<a:lumOff val="-100%"/>"""))
        assertEquals("306090", resolvedColor("accent1", """<a:lumMod val="50%"/><a:lumOff val="25.0%"/>"""))
        assertEquals("FF0000", resolvedColor("accent3", """<a:lumMod val="400000"/><a:lumOff val="-50000"/>"""))
    }

    @Test
    fun shadeAndTintMatchEcmaLinearRgbExamples() {
        // ECMA-376-1 20.1.2.3.31/.34: 50% of linear green mixed with black/white.
        // 00BC00 / BCFFBC, NOT 008000 / 80FF80 (mixing encoded sRGB is wrong).
        assertEquals("00BC00", resolvedColor("accent2", """<a:shade val="50000"/>"""))
        assertEquals("BCFFBC", resolvedColor("accent2", """<a:tint val="50000"/>"""))
        assertEquals("E1FFE1", resolvedColor("accent2", """<a:tint val="25000"/>"""))
    }

    @Test
    fun tintAndShadePercentagesMeanRetainedInputNotAmountToAdd() {
        assertEquals("FFFFFF", resolvedColor("accent1", """<a:tint val="0"/>"""))
        assertEquals("204060", resolvedColor("accent1", """<a:tint val="100000"/>"""))
        assertEquals("000000", resolvedColor("accent1", """<a:shade val="0"/>"""))
        assertEquals("204060", resolvedColor("accent1", """<a:shade val="100%"/>"""))
    }

    @Test
    fun tintAndShadeAreAppliedInOrderWithoutIntermediateByteRounding() {
        assertEquals("898989", resolvedColor("dk1", """<a:tint val="50000"/><a:shade val="50000"/>"""))
        assertEquals("BCBCBC", resolvedColor("dk1", """<a:shade val="50000"/><a:tint val="50000"/>"""))
        assertEquals("00BC00", resolvedColor("accent2", """<a:lumMod val="100000"/><a:shade val="50000"/>"""))
    }

    @Test
    fun themeEntryTransformsAreAppliedBeforeSlideTransforms() {
        val xml = theme("""<a:accent1><a:srgbClr val="000000"><a:tint val="50000"/></a:srgbClr></a:accent1>""")
        assertEquals("898989", resolvedColor("accent1", """<a:shade val="50000"/>""", xml))
    }

    @Test
    fun noThemeOrNoResolvableReferencesReturnsTheExactInput() {
        val xml = slide(reference("accent1"))
        for (themeXml in listOf(null, "", "  ", "<broken", theme(""))) {
            assertEquals(xml, PptxTheme.resolve(xml, themeXml))
        }
        val direct = slide("""<a:srgbClr val='a1b2c3' />""")
        assertEquals(direct, PptxTheme.resolve(direct, theme()))
    }

    @Test
    fun missingThemeEntriesAndUnknownColorsAreNeverReplacedWithDefaults() {
        val sparse = theme("""<a:accent1><a:srgbClr val="123456"/></a:accent1>""")
        for (name in listOf("dk1", "lt1", "bg1", "tx1", "accent2", "unknown", "phClr")) {
            val xml = slide(reference(name))
            assertEquals(name, xml, PptxTheme.resolve(xml, sparse))
        }
    }

    @Test
    fun invalidAndAmbiguousThemeEntriesRemainUnresolved() {
        val entries = listOf(
            """<a:dk1><a:sysClr val="windowText"/></a:dk1>""",
            """<a:dk1><a:sysClr val="windowText" lastClr="broken"/></a:dk1>""",
            """<a:dk1><a:srgbClr val="#000000"/></a:dk1>""",
            """<a:dk1><a:srgbClr val="GGGGGG"/></a:dk1>""",
            """<a:dk1><a:prstClr val="black"/></a:dk1>""",
            """<a:dk1><a:srgbClr val="000000"/><a:srgbClr val="FFFFFF"/></a:dk1>""",
            """<a:dk1><a:srgbClr val="000000"/></a:dk1><a:dk1><a:srgbClr val="FFFFFF"/></a:dk1>""",
            """<a:dk1><a:srgbClr val="000000"><a:gamma/></a:srgbClr></a:dk1>"""
        )
        val xml = slide(reference("tx1"))
        for (entry in entries) assertEquals(entry, xml, PptxTheme.resolve(xml, theme(entry)))
    }

    @Test
    fun unknownOrInvalidTransformsKeepTheWholeReferenceUnchanged() {
        for (transforms in listOf(
            """<a:gamma/>""", """<a:alpha val="50000"/>""", """<a:hueMod val="50000"/>""",
            """<a:lumMod/>""", """<a:lumOff val="NaN"/>""", """<a:lumMod val="0.5"/>""",
            """<a:shade val="-1"/>""", """<a:tint val="100001"/>""",
            """<a:lumMod val="50000"/><a:unsupported/>"""
        )) {
            val xml = slide(reference("accent1", transforms))
            assertEquals(transforms, xml, PptxTheme.resolve(xml, theme()))
        }
    }

    @Test
    fun knownReferencesResolveWithoutChangingUnknownReferencesOrExistingRgb() {
        val xml = slide(reference("phClr", """<a:tint val="25000"/>""") + reference("accent1") +
            """<a:srgbClr val="abcdef"><a:lumMod val="50000"/></a:srgbClr>""")
        val result = PptxTheme.resolve(xml, theme())
        val unknown = elements(result, "schemeClr").single()
        assertEquals("phClr", unknown.getAttribute("val"))
        assertEquals("25000", (unknown.firstChild as Element).getAttribute("val"))
        assertEquals(listOf("204060", "abcdef"), elements(result, "srgbClr").map { it.getAttribute("val") })
        assertEquals(1, elements(result, "lumMod").size)
        assertEquals("Materializing twice must not apply transforms again", result, PptxTheme.resolve(result, theme()))
    }

    @Test
    fun namespacePrefixesAreNotHardcodedAndForeignLookalikesAreIgnored() {
        val renamedTheme = theme().replace("a:", "d:").replace("xmlns:a=", "xmlns:d=")
        val renamedSlide = slide(reference("accent1")).replace("a:", "d:").replace("xmlns:a=", "xmlns:d=")
        val result = PptxTheme.resolve(renamedSlide, renamedTheme)
        assertEquals("204060", elements(result, "srgbClr").single().getAttribute("val"))
        assertTrue(result.contains("d:srgbClr"))
        val defaultNamespace = """<sld xmlns="$drawing"><schemeClr val="accent1"/></sld>"""
        assertEquals("204060", elements(PptxTheme.resolve(defaultNamespace, renamedTheme), "srgbClr").single().getAttribute("val"))
        val foreign = slide("""<z:schemeClr xmlns:z="urn:not-drawingml" val="accent1"/>""")
        assertEquals(foreign, PptxTheme.resolve(foreign, theme()))
        assertEquals(renamedSlide, PptxTheme.resolve(renamedSlide, theme().replace(drawing, "urn:not-drawingml")))
    }

    @Test
    fun malformedXmlAndDtdReturnTheOriginalWithoutResolvingEntities() {
        val broken = slide(reference("accent1")).dropLast(4)
        assertEquals(broken, PptxTheme.resolve(broken, theme()))
        val xml = slide(reference("accent1"))
        val dtd = """<!DOCTYPE a:theme [<!ENTITY external SYSTEM "file:///nonexistent-pptx-theme">]>"""
        assertEquals(xml, PptxTheme.resolve(xml, dtd + theme()))
        val hostileSlide = dtd.replace("a:theme", "p:sld") + xml
        assertEquals(hostileSlide, PptxTheme.resolve(hostileSlide, theme()))
    }

    @Test
    fun realRegressionDeckMaterializesAll249ThemeColorReferences() {
        val fixture = TestFixtures.findFixture("sample/regress/DI20250076-何紫明.pptx")
        assumeTrue("真实 PPTX 样本缺失，跳过主题色回归", fixture != null)
        ZipFile(fixture!!).use { zip ->
            fun read(name: String): String = zip.getInputStream(zip.getEntry(name)).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val themeXml = read("ppt/theme/theme1.xml")
            val slideNames = zip.entries().asSequence().map { it.name }
                .filter { Regex("ppt/slides/slide[0-9]+\\.xml").matches(it) }.toList()
            var references = 0
            for (name in slideNames) {
                val original = read(name)
                val count = elements(original, "schemeClr").size
                references += count
                val result = PptxTheme.resolve(original, themeXml)
                assertEquals(name, 0, elements(result, "schemeClr").size)
                assertEquals(name, elements(original, "srgbClr").size + count, elements(result, "srgbClr").size)
                assertFalse(name, result.contains("<a:schemeClr"))
            }
            assertEquals("Lock the failing user's theme-color corpus", 249, references)
        }
    }
}
