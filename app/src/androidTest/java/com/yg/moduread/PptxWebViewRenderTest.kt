package com.yg.moduread

import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yg.moduread.format.PptxAdapter
import com.yg.moduread.ui.AppTheme
import com.yg.moduread.ui.SlideDeckView
import com.yg.moduread.ui.ThemeMode
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The real visible WebView must decode embedded images, not merely contain an image tag. */
@RunWith(AndroidJUnit4::class)
class PptxWebViewRenderTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun embeddedRasterAndSvgActuallyPaintAndSwitchWithoutStaleImages() {
        val green = Color.rgb(21, 180, 90)
        val blue = Color.rgb(21, 100, 222)
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        val png = ByteArrayOutputStream()
        try {
            bitmap.eraseColor(green)
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, png)
        } finally {
            bitmap.recycle()
        }
        val rasterDeck = PptxAdapter.toDeck(deck(png.toByteArray(), "png"))!!
        val svgDeck = PptxAdapter.toDeck(deck(
            "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"8\" height=\"8\">" +
                "<rect width=\"8\" height=\"8\" fill=\"#1564de\"/></svg>",
            "svg"
        ))!!
        val pages = mutableStateOf(rasterDeck.pages)
        composeRule.setContent {
            AppTheme(mode = ThemeMode.LIGHT) {
                SlideDeckView(pages = pages.value, aspectRatio = rasterDeck.aspectRatio, topInset = 0.dp)
            }
        }
        assertPainted(green)
        composeRule.runOnIdle { pages.value = svgDeck.pages }
        assertPainted(blue)
    }

    private fun assertPainted(color: Int) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = SystemClock.uptimeMillis() + 15_000
        var paintedFraction = 0.0
        while (SystemClock.uptimeMillis() < deadline) {
            composeRule.waitForIdle()
            val screenshot = automation.takeScreenshot()
            if (screenshot != null) {
                try {
                    var matched = 0
                    var sampled = 0
                    for (y in 0 until screenshot.height step 4) {
                        for (x in 0 until screenshot.width step 4) {
                            val pixel = screenshot.getPixel(x, y)
                            if (kotlin.math.abs(Color.red(pixel) - Color.red(color)) < 8 &&
                                kotlin.math.abs(Color.green(pixel) - Color.green(color)) < 8 &&
                                kotlin.math.abs(Color.blue(pixel) - Color.blue(color)) < 8) matched++
                            sampled++
                        }
                    }
                    paintedFraction = matched.toDouble() / sampled
                    if (paintedFraction > 0.02) return
                } finally {
                    screenshot.recycle()
                }
            }
            SystemClock.sleep(100)
        }
        assertTrue("Embedded image color was not painted by WebView (fraction=$paintedFraction)",
            paintedFraction > 0.02)
    }

    private fun deck(svg: String, extension: String): ByteArray = deck(svg.toByteArray(), extension)

    private fun deck(image: ByteArray, extension: String): ByteArray {
        val xml = """
            <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
              xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
              xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <p:cSld><p:spTree><p:pic><p:blipFill><a:blip r:embed="image"/>
                <a:stretch><a:fillRect/></a:stretch></p:blipFill><p:spPr>
                <a:xfrm><a:off x="0" y="0"/><a:ext cx="12192000" cy="6858000"/></a:xfrm>
              </p:spPr></p:pic></p:spTree></p:cSld>
            </p:sld>
        """.trimIndent()
        val rels = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="image" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image"
                Target="../media/image.$extension"/>
            </Relationships>
        """.trimIndent()
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            for ((name, data) in mapOf(
                "ppt/slides/slide1.xml" to xml.toByteArray(),
                "ppt/slides/_rels/slide1.xml.rels" to rels.toByteArray(),
                "ppt/media/image.$extension" to image
            )) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }
}
