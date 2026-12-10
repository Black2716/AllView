package com.yg.moduread

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yg.moduread.md.MdBlock
import com.yg.moduread.md.MdInline
import com.yg.moduread.md.SearchIndex
import com.yg.moduread.md.TocEntry
import com.yg.moduread.ui.AppTheme
import com.yg.moduread.ui.SearchSheet
import com.yg.moduread.ui.ThemeMode
import com.yg.moduread.ui.TocSheet
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SheetTouchTargetTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun tocRowClickableBoundsAreAtLeast48DpHigh() {
        val context: Context = ApplicationProvider.getApplicationContext()
        composeRule.setContent {
            CompositionLocalProvider(LocalContext provides context) {
                AppTheme(mode = ThemeMode.LIGHT) {
                    TocSheet(
                        entries = listOf(
                            TocEntry(
                                level = 1,
                                text = "Fixture chapter",
                                blockIndex = 0,
                                slug = "fixture-chapter"
                            )
                        ),
                        currentIndex = 0,
                        onSelect = {},
                        onDismiss = {}
                    )
                }
            }
        }

        val clickableBounds = composeRule.onNodeWithText("Fixture chapter")
            .assertHasClickAction()
            .fetchSemanticsNode()
            .boundsInRoot
        val heightDp = clickableBounds.height / context.resources.displayMetrics.density
        assertTrue(
            "TOC row clickable height must be at least 48dp; was ${heightDp}dp",
            heightDp >= 48f
        )
    }

    @Test
    fun searchHitClickableBoundsAreAtLeast48DpHigh() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val index = SearchIndex.build(
            listOf(
                MdBlock.Para(
                    content = listOf(MdInline.Text("A fixture phrase for touch target."))
                )
            )
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalContext provides context) {
                AppTheme(mode = ThemeMode.LIGHT) {
                    SearchSheet(index = index, onSelect = {}, onDismiss = {})
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNode(hasSetTextAction()).performTextInput("fixture")
        composeRule.waitForIdle()

        val clickableBounds = composeRule
            .onNodeWithText("A fixture phrase for touch target.")
            .assertHasClickAction()
            .fetchSemanticsNode()
            .boundsInRoot
        val heightDp = clickableBounds.height / context.resources.displayMetrics.density
        assertTrue(
            "Search hit clickable height must be at least 48dp; was ${heightDp}dp",
            heightDp >= 48f
        )
    }
}