package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.myapplication.data.local.TextTemplate
import com.example.myapplication.ui.screens.EditPhotoOverlayBadges
import com.example.myapplication.ui.screens.TemplateInsertDropdown
import com.example.myapplication.ui.screens.claudeLabelText
import com.example.myapplication.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Batch A4b（編集のタイポグラフィ移行）の検証:
 * フォント拡大 1.5 倍相当でも、テンプレート選択ドロップダウンの表示と選択が保たれること、
 * および実コンポーザブル EditPhotoOverlayBadges（90dp サムネイル枠）で Muse ラベル／送信順番号
 * （8sp → badge へ下限是正）と取消タップ領域（56dp 以上＋チップ幅追従）が正しく動作すること。
 * 編集全画面は ViewModel＋DB が必要なため対象外（一覧・A3 と同じ理由）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class A4EditUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `template dropdown selects template at font scale 1_5`() {
        val templates = listOf(
            TextTemplate(id = "t1", name = "定型文A", content = "本文Aです"),
            TextTemplate(id = "t2", name = "定型文B", content = "本文Bです")
        )
        var selected: TextTemplate? = null
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                MyApplicationTheme {
                    TemplateInsertDropdown(
                        placeholder = "テンプレートを選ぶ",
                        templates = templates,
                        dropdownTag = "template_dropdown",
                        itemTagPrefix = "template_item",
                        onTemplateSelected = { selected = it }
                    )
                }
            }
        }
        composeTestRule.onNodeWithTag("template_dropdown").assertIsDisplayed()
        composeTestRule.onNodeWithTag("template_dropdown").performClick()
        composeTestRule.onNodeWithText("定型文A").assertIsDisplayed()
        composeTestRule.onNodeWithText("本文Bです").assertIsDisplayed()
        composeTestRule.onNodeWithText("定型文B").performClick()
        assertEquals("t2", selected?.id)
    }

    @Test
    fun `photo overlay chips and cancel overlay work in 90dp cell at font scale 1_5`() {
        val testDensity = Density(1f, 1.5f)
        var cancelClicks = 0
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides testDensity) {
                MyApplicationTheme {
                    Box(modifier = Modifier.size(90.dp).testTag("photo_cell_box")) {
                        EditPhotoOverlayBadges(
                            claudeLabelKey = "processing",
                            sendOrderNumber = 1,
                            onCancelClaudeLabel = { cancelClicks++ },
                            cancelOverlayTag = "photo_cancel_overlay"
                        )
                    }
                }
            }
        }
        composeTestRule.onNodeWithText(claudeLabelText("processing")).assertIsDisplayed()
        composeTestRule.onNodeWithText("#1").assertIsDisplayed()
        val cancelNode = composeTestRule.onNodeWithTag("photo_cancel_overlay")
        cancelNode.assertIsDisplayed()
        cancelNode.assertHasClickAction()
        val cancelBounds = cancelNode.fetchSemanticsNode().boundsInRoot
        val cellBounds = composeTestRule.onNodeWithTag("photo_cell_box").fetchSemanticsNode().boundsInRoot
        with(testDensity) {
            assertTrue(
                "Cancel overlay width should be at least 56dp (was ${cancelBounds.width.toDp()})",
                cancelBounds.width.toDp() >= 56.dp
            )
            assertTrue(
                "Cancel overlay should stay within 90dp cell height (was ${cancelBounds.height.toDp()})",
                cancelBounds.height.toDp() <= cellBounds.height.toDp() + 0.5.dp
            )
        }
        cancelNode.performClick()
        assertEquals(1, cancelClicks)
    }
}
