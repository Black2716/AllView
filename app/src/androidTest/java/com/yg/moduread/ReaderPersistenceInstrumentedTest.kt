package com.yg.moduread

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.yg.moduread.data.ExternalOpen
import com.yg.moduread.data.ProgressStore
import com.yg.moduread.data.RecentFiles
import com.yg.moduread.data.SessionUris
import com.yg.moduread.ui.ReaderViewModel
import java.io.File
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement

/**
 * End-to-end startup/resume regression using the app's real SharedPreferences stores,
 * FileProvider-backed document, Activity and Compose UI.
 */
@RunWith(AndroidJUnit4::class)
class ReaderPersistenceInstrumentedTest {

    private val activityRule = createAndroidComposeRule<MainActivity>()
    private lateinit var fixture: ReaderFixture

    // Seed before the Activity rule launches MainActivity, then restore only the touched
    // preference keys and remove the uniquely named cache directory after Activity teardown.
    @get:Rule
    val rules: TestRule = RuleChain.outerRule(
        TestRule { base, _: Description ->
            object : Statement() {
                override fun evaluate() {
                    val app = ApplicationProvider.getApplicationContext<Application>()
                    fixture = ReaderFixture(app)
                    try {
                        fixture.seed()
                        base.evaluate()
                    } finally {
                        fixture.cleanup()
                    }
                }
            }
        }
    ).around(activityRule)

    @Test
    fun coldStartStaysHomeAndExplicitRecentOpenRestoresPersistedPosition() {
        activityRule.waitForIdle()

        // No ACTION_VIEW URI: stale session metadata must not auto-open its old document.
        val launchIntent = activityRule.activity.intent
        assertNull(launchIntent.data)
        assertNull(ExternalOpen.uriOf(launchIntent))
        activityRule.onNodeWithText("继续阅读").assertIsDisplayed()
        activityRule.onNodeWithText(fixture.file.name).performScrollTo().assertIsDisplayed()

        val prefs = fixture.preferences
        assertFalse(prefs.contains(SessionUris.KEY_SESSION_URIS))
        assertFalse(prefs.contains(SessionUris.KEY_ACTIVE_URI))
        assertFalse(prefs.contains(SessionUris.KEY_LAST_URI))
        assertEquals(
            fixture.savedPosition,
            ProgressStore(prefs).read(fixture.uri.toString())
        )
        assertNotNull(RecentFiles(prefs).list().firstOrNull { it.uri == fixture.uri.toString() })

        // The Home recent card is the explicit user action that opens the document.
        activityRule.onNodeWithText(fixture.file.name).performScrollTo().performClick()
        activityRule.waitUntil(timeoutMillis = 15_000) {
            activityRule.onAllNodesWithText(fixture.targetParagraph).fetchSemanticsNodes().isNotEmpty()
        }
        activityRule.onNodeWithText(fixture.targetParagraph).assertIsDisplayed()

        // Recreate the real Activity. Android retains its ViewModel for this configuration
        // change; the document and restored viewport should remain visible afterward.
        activityRule.activityRule.scenario.recreate()
        activityRule.waitForIdle()
        activityRule.onNodeWithText(fixture.targetParagraph).assertIsDisplayed()
        // Let ReaderScreen's 1-second progress debounce settle after recreation.
        runBlocking { delay(1_200) }

        // Also create a genuinely fresh ViewModel over the same application preferences.
        // This covers the storage-backed re-open path independently of config-change retention.
        val persistedPosition = ProgressStore(prefs).read(fixture.uri.toString())
        assertTrue("saved reading index should remain non-zero", persistedPosition.first > 0)
        val viewModelStore = ViewModelStore()
        try {
            val freshViewModel = ViewModelProvider(
                viewModelStore,
                ViewModelProvider.AndroidViewModelFactory.getInstance(fixture.application)
            )[ReaderViewModel::class.java]

            freshViewModel.restoreLastIfNeeded()
            assertTrue(freshViewModel.sessions.value.isEmpty())
            assertNotNull(freshViewModel.recent.value.firstOrNull { it.uri == fixture.uri.toString() })
            freshViewModel.open(fixture.uri)

            val loadedSession = runBlocking {
                withTimeout(15_000) {
                    freshViewModel.sessions.first { sessions ->
                        sessions.any {
                            it.doc.docUri == fixture.uri.toString() &&
                                !it.doc.loading && it.doc.blocks.isNotEmpty()
                        }
                    }.first { it.doc.docUri == fixture.uri.toString() }
                }
            }
            assertEquals(persistedPosition.first, loadedSession.doc.restoreIndex)
            assertEquals(persistedPosition.second, loadedSession.doc.restoreOffset)
        } finally {
            viewModelStore.clear()
        }
    }

    private class ReaderFixture(val application: Application) {
        val preferences = application.getSharedPreferences("moduread", Context.MODE_PRIVATE)
        private val id = UUID.randomUUID().toString()
        private val directory = File(application.cacheDir, "saf-open-test/reader-persistence-$id")
        val file = File(directory, "resume-$id.md")
        val uri: Uri
        val targetParagraph = "PERSISTENCE-TARGET-$id"
        val savedPosition = 8 to 37

        private val progressIndexKey: String
        private val progressOffsetKey: String
        private val touchedKeys: List<String>
        private val originalValues: Map<String, PreferenceValue>

        init {
            check(directory.mkdirs()) { "Could not create isolated fixture directory: $directory" }
            file.writeText(buildString {
                appendLine("# Persistence fixture")
                repeat(24) { index ->
                    appendLine()
                    appendLine(if (index == savedPosition.first) targetParagraph else "FIXTURE-PARAGRAPH-$id-$index")
                }
            })
            uri = FileProvider.getUriForFile(
                application,
                application.packageName + ".fileprovider",
                file
            )
            val progressKey = uri.toString().hashCode().toString()
            progressIndexKey = "progress_index_$progressKey"
            progressOffsetKey = "progress_offset_$progressKey"
            check(!preferences.contains(progressIndexKey) && !preferences.contains(progressOffsetKey)) {
                "Generated fixture unexpectedly collides with existing progress keys"
            }
            check(RecentFiles(preferences).list().none { it.uri == uri.toString() }) {
                "Generated fixture URI is already in recent history"
            }

            touchedKeys = listOf(
                "recent_files",
                SessionUris.KEY_SESSION_URIS,
                SessionUris.KEY_ACTIVE_URI,
                SessionUris.KEY_LAST_URI,
                progressIndexKey,
                progressOffsetKey
            )
            originalValues = touchedKeys.associateWith { key ->
                PreferenceValue(preferences.contains(key), preferences.all[key])
            }
        }

        fun seed() {
            RecentFiles(preferences).remember(uri.toString(), file.name)
            ProgressStore(preferences).save(uri.toString(), savedPosition.first, savedPosition.second)
            preferences.edit()
                .putString(
                    SessionUris.KEY_SESSION_URIS,
                    "content://expired-$id.invalid/old-a\ncontent://expired-$id.invalid/old-b"
                )
                .putString(SessionUris.KEY_ACTIVE_URI, "content://expired-$id.invalid/old-b")
                .putString(SessionUris.KEY_LAST_URI, "content://expired-$id.invalid/old-a")
                .commit()
            // commit() also waits for prior apply() writes, so the Activity sees the full fixture.
            check(preferences.getInt(progressIndexKey, 0) == savedPosition.first)
            check(preferences.getInt(progressOffsetKey, 0) == savedPosition.second)
        }

        fun cleanup() {
            val editor = preferences.edit()
            touchedKeys.forEach { key ->
                val original = originalValues.getValue(key)
                if (!original.present) {
                    editor.remove(key)
                } else {
                    when (val value = original.value) {
                        is String -> editor.putString(key, value)
                        is Int -> editor.putInt(key, value)
                        else -> error("Unexpected preference type for isolated key $key: ${value?.javaClass}")
                    }
                }
            }
            check(editor.commit()) { "Could not restore app preferences after fixture" }
            check(directory.deleteRecursively() || !directory.exists()) {
                "Could not remove isolated fixture directory: $directory"
            }
        }

        private data class PreferenceValue(val present: Boolean, val value: Any?)
    }
}
