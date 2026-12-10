package com.yg.moduread

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yg.moduread.data.ExternalOpen
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** SAF/external VIEW open regression: requires a real Android Context/Intent. */
@RunWith(AndroidJUnit4::class)
class SafOpenInstrumentedTest {

    @Test
    fun externalOpenParsesRealViewIntent() {
        val uri = Uri.parse("content://com.yg.moduread.test/document/sample.md")
        val intent = Intent(Intent.ACTION_VIEW, uri)

        assertEquals(uri, ExternalOpen.uriOf(intent))
        assertNull(ExternalOpen.uriOf(Intent(Intent.ACTION_MAIN, uri)))
        assertNull(ExternalOpen.uriOf(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/a.md"))))
    }

    @Test
    fun fileProviderUriOpensReaderActivity() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testCacheDir = File(context.cacheDir, "saf-open-test")
        check(testCacheDir.mkdirs() || testCacheDir.isDirectory)
        val file = File(testCacheDir, "saf-open-instrumented.md")
        file.writeText("# SAF instrumented\n\nReal Uri load path.\n")
        val authority = context.packageName + ".fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setClassName(context.packageName, MainActivity::class.java.name)
            data = uri
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                assertNotNull(activity)
                assertEquals(uri, ExternalOpen.uriOf(activity.intent))
            }
        }
    }
}
