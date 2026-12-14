package com.yg.moduread

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yg.moduread.md.MdBlock
import com.yg.moduread.md.MdInline
import com.yg.moduread.ui.AppTheme
import com.yg.moduread.ui.DocumentState
import com.yg.moduread.ui.ReaderPrefs
import com.yg.moduread.ui.ReaderScreen
import com.yg.moduread.ui.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TocJumpVisibleBlockTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun directoryJumpScrollsToRequestedBlockAndReportsVisibleBlock() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val visible = mutableStateOf(-1)
        val consumed = mutableStateOf(false)

        composeRule.setContent {
            CompositionLocalProvider(LocalContext provides context) {
                AppTheme(mode = ThemeMode.LIGHT, readingTheme = com.yg.moduread.ui.ReadingTheme.PAPER) {
                    ReaderScreen(
                        doc = DocumentState(
                            title = "目录跳转测试",
                            docUri = "file:///sdcard/toc.md",
                            blocks = listOf(
                                MdBlock.Heading(1, listOf(MdInline.Text("目录跳转测试"))),
                                MdBlock.Heading(2, listOf(MdInline.Text("目标章节"))),
                                MdBlock.Para(listOf(MdInline.Text("目标正文")))
                            ) + List(20) {
                                MdBlock.Para(listOf(MdInline.Text("用于提供可滚动空间的后续段落内容。")))
                            },
                            restoreIndex = 0
                        ),
                        prefs = ReaderPrefs(),
                        onPickFile = {},
                        onFontChange = {},
                        onOpenSettings = {},
                        onVisibleBlock = { index -> visible.value = index },
                        jumpTarget = 1,
                        onJumpConsumed = { consumed.value = true },
                        reserveStatusBar = false
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("目标正文").assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 5_000) { consumed.value }
        composeRule.runOnIdle { assertEquals("目录跳转后的可见块索引", 1, visible.value) }
        assertEquals(1, visible.value)
    }

    @Test
    fun headingOnlyDocumentCanRestoreAndConsumeDirectoryJump() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val visible = mutableStateOf(-1)
        val consumed = mutableStateOf(false)

        composeRule.setContent {
            CompositionLocalProvider(LocalContext provides context) {
                AppTheme(mode = ThemeMode.LIGHT, readingTheme = com.yg.moduread.ui.ReadingTheme.PAPER) {
                    ReaderScreen(
                        doc = DocumentState(
                            title = "仅标题文档",
                            docUri = "file:///sdcard/title-only.md",
                            blocks = listOf(MdBlock.Heading(1, listOf(MdInline.Text("仅标题文档"))))
                        ),
                        prefs = ReaderPrefs(),
                        onPickFile = {},
                        onFontChange = {},
                        onOpenSettings = {},
                        onVisibleBlock = { visible.value = it },
                        jumpTarget = 0,
                        onJumpConsumed = { consumed.value = true },
                        reserveStatusBar = false
                    )
                }
            }
        }

        composeRule.onNodeWithText("仅标题文档").assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 5_000) { consumed.value }
        composeRule.runOnIdle { assertEquals("仅标题文档的可见块索引", 0, visible.value) }
    }
}
