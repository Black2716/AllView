package com.yg.moduread

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yg.moduread.data.RecentFile
import com.yg.moduread.ui.AppTheme
import com.yg.moduread.ui.HomeScreen
import com.yg.moduread.ui.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeScreenProductTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun recentDocumentExplainsResumeAndOpensSavedDocument() {
        val openedUri = mutableStateOf<String?>(null)
        val documentUri = "content://example/resume.md"

        composeRule.setContent {
            AppTheme(mode = ThemeMode.LIGHT) {
                HomeScreen(
                    error = null,
                    recent = listOf(RecentFile(documentUri, "resume.md", System.currentTimeMillis())),
                    onPickFile = {},
                    onOpenRecent = { openedUri.value = it },
                    onForgetRecent = {}
                )
            }
        }

        composeRule
            .onNodeWithText("\u70b9\u6309\u6587\u6863\uff0c\u4ece\u4e0a\u6b21\u4fdd\u5b58\u7684\u4f4d\u7f6e\u7ee7\u7eed\u9605\u8bfb\u3002")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("resume.md").performScrollTo().performClick()

        assertEquals(documentUri, openedUri.value)
    }

    @Test
    fun openFileActionRemainsReachableWithShortScreenAndLargeSystemText() {
        val pickedFile = mutableStateOf(false)

        composeRule.setContent {
            val configuration = Configuration(LocalConfiguration.current).apply {
                screenHeightDp = 600
                fontScale = 1.3f
            }
            val currentDensity = LocalDensity.current
            val enlargedDensity = Density(currentDensity.density, 1.3f)

            CompositionLocalProvider(
                LocalConfiguration provides configuration,
                LocalDensity provides enlargedDensity
            ) {
                AppTheme(mode = ThemeMode.LIGHT) {
                    HomeScreen(
                        error = null,
                        recent = emptyList(),
                        onPickFile = { pickedFile.value = true },
                        onOpenRecent = {},
                        onForgetRecent = {}
                    )
                }
            }
        }

        composeRule.onNodeWithText("\u6253\u5f00\u6587\u4ef6").performScrollTo().performClick()

        assertEquals(true, pickedFile.value)
    }
}
