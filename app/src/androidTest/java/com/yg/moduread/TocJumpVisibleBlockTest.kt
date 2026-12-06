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
                            ),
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
        composeRule.waitUntil { visible.value == 1 && consumed.value }
        assertEquals(1, visible.value)
    }
}
