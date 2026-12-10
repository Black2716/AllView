package com.yg.moduread

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yg.moduread.data.DocRepository
import com.yg.moduread.data.ExternalOpen
import com.yg.moduread.md.MdBlock
import com.yg.moduread.md.MdInline
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SafOpenLocalFileTest {

    @Test
    fun acceptsOnlyViewIntentsWithLocalSchemes() {
        val contentUri = Uri.parse("content://com.android.providers.downloads.documents/document/sample.md")
        val fileUri = Uri.parse("file:///sdcard/Download/sample.md")

        assertEquals(contentUri, ExternalOpen.uriOf(Intent(Intent.ACTION_VIEW, contentUri)))
        assertEquals(fileUri, ExternalOpen.uriOf(Intent(Intent.ACTION_VIEW, fileUri)))
        assertNull(ExternalOpen.uriOf(Intent(Intent.ACTION_MAIN, contentUri)))
        assertNull(ExternalOpen.uriOf(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/a.md"))))
        assertNull(ExternalOpen.uriOf(Intent(Intent.ACTION_VIEW)))
    }

    @Test
    fun loadsMarkdownFromInstrumentationFixtureUri() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val fixture = installInstrumentationFixture(context, "allview-saf-open", "saf-open.md")
        val uri = Uri.parse("file://" + fixture.absolutePath)

        assertEquals(uri, ExternalOpen.uriOf(Intent(Intent.ACTION_VIEW, uri)))

        val loaded = DocRepository.load(context, uri)
        assertTrue(loaded.blocks.isNotEmpty())
        val heading = loaded.blocks.filterIsInstance<MdBlock.Heading>().firstOrNull()
            ?: error("Expected the fixture Markdown heading to be parsed")
        assertEquals("SAF 测试文档", heading.content.joinToString { (it as MdInline.Text).text })
    }

    private fun installInstrumentationFixture(context: Context, dirName: String, fileName: String): java.io.File {
        val dir = java.io.File(context.cacheDir, dirName).apply { mkdirs() }
        val file = java.io.File(dir, fileName)
        val input = InstrumentationRegistry.getInstrumentation()
            .context.assets.open("allview_fixtures/saf-open.md")
        input.use { source ->
            java.io.FileOutputStream(file).use { target -> source.copyTo(target) }
        }
        return file
    }
}
