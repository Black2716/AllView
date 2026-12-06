package com.yg.moduread

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yg.moduread.ui.AppTheme
import com.yg.moduread.ui.PdfRenderSize
import com.yg.moduread.ui.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PdfPageRenderTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var pdfFile: java.io.File

    @Before
    fun createPdfFixture() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        pdfFile = java.io.File(context.cacheDir, "allview-pdf-render/sample.pdf")
        pdfFile.parentFile?.mkdirs()
        val document = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(300, 420, 1).create()
        val page = document.startPage(pageInfo)
        val canvas: Canvas = page.canvas
        canvas.drawColor(Color.WHITE)
        document.finishPage(page)
        java.io.FileOutputStream(pdfFile).use { document.writeTo(it) }
        document.close()
        assertTrue(pdfFile.exists())
        assertTrue(pdfFile.length() > 0L)
    }

    @Test
    fun rendererOpensFixtureAndComputesBoundedBitmapSize() {
        val descriptor = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
        descriptor.use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                assertEquals(1, renderer.pageCount)
                renderer.openPage(0).use { page ->
                    val size = PdfRenderSize.compute(page.width, page.height, 1080)
                    val width = size[0]
                    val height = size[1]
                    assertTrue(width > 0 && height > 0)
                    assertTrue((width.toLong() * height.toLong()) <= PdfRenderSize.MAX_PIXELS)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    assertEquals(Color.WHITE, bitmap.getPixel(bitmap.width / 2, bitmap.height / 2))
                    bitmap.recycle()
                }
            }
        }
    }

    @Test
    fun renderedPageBitmapIsDisplayedInCompose() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val bitmap = mutableStateOf<Bitmap?>(null)
        val descriptor = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
        descriptor.use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                renderer.openPage(0).use { page ->
                    val size = PdfRenderSize.compute(page.width, page.height, 1080)
                    val rendered = Bitmap.createBitmap(size[0], size[1], Bitmap.Config.ARGB_8888)
                    rendered.eraseColor(Color.WHITE)
                    page.render(rendered, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap.value = rendered
                }
            }
        }
        assertNotNull(bitmap.value)

        composeRule.setContent {
            CompositionLocalProvider(LocalContext provides context) {
                AppTheme(mode = ThemeMode.LIGHT) {
                    val bmp = bitmap.value
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "pdf-page-1",
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }

        composeRule.onNodeWithContentDescription("pdf-page-1").assertIsDisplayed()
    }
}
