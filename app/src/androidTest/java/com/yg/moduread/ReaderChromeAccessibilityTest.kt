package com.yg.moduread

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yg.moduread.md.MdBlock
import com.yg.moduread.md.MdInline
import com.yg.moduread.ui.AppTheme
import com.yg.moduread.ui.DocumentState
import com.yg.moduread.ui.ReaderPrefs
import com.yg.moduread.ui.ReaderScreen
import com.yg.moduread.ui.ThemeMode
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderChromeAccessibilityTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun documentToolbarActionsExposeAccessibleLabelsAndAtLeast48DpTargets() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val density = context.resources.displayMetrics.density

        composeRule.setContent {
            CompositionLocalProvider(LocalContext provides context) {
                AppTheme(mode = ThemeMode.LIGHT) {
                    ReaderScreen(
                        doc = DocumentState(
                            title = "工具栏无障碍测试",
                            docUri = "file:///sdcard/reader-chrome-accessibility.md",
                            blocks = listOf(
                                MdBlock.Heading(
                                    level = 1,
                                    content = listOf(MdInline.Text("工具栏无障碍测试"))
                                ),
                                MdBlock.Para(
                                    content = listOf(MdInline.Text("用于验证阅读工具栏。"))
                                )
                            )
                        ),
                        prefs = ReaderPrefs(),
                        onPickFile = {},
                        onFontChange = {},
                        onOpenSettings = {},
                        onOpenToc = {},
                        onOpenSearch = {},
                        onOpenBookmarks = {},
                        reserveStatusBar = false
                    )
                }
            }
        }

        composeRule.waitForIdle()

        listOf("目录", "搜索", "字号", "更多").forEach { label ->
            val node = composeRule
                .onNodeWithContentDescription(label)
                .assertIsDisplayed()
                .assertHasClickAction()
                .fetchSemanticsNode()
            val bounds = node.boundsInRoot
            val widthDp = bounds.width / density
            val heightDp = bounds.height / density

            assertTrue("$label target width must be at least 48dp; was ${widthDp}dp", widthDp >= 48f)
            assertTrue("$label target height must be at least 48dp; was ${heightDp}dp", heightDp >= 48f)
        }
    }
}
