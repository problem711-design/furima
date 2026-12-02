package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.example.myapplication.data.server.ClaudeJobDto
import com.example.myapplication.ui.components.ClaudeCompletionDialog
import com.example.myapplication.ui.components.ClaudeJobCancelDialog
import com.example.myapplication.ui.theme.MyApplicationTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Batch A4d（送信系ダイアログのタイポグラフィ移行）の検証:
 * フォント拡大 1.5 倍相当でも、取消・完了ダイアログの主要テキストが表示され、
 * 確定操作が効くこと。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class A4DialogUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `job cancel dialog shows and confirms at font scale 1_5`() {
        var confirmed = false
        val job = ClaudeJobDto(templateName = "背景合成", status = "queued")
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                MyApplicationTheme {
                    ClaudeJobCancelDialog(
                        job = job,
                        onConfirm = { confirmed = true },
                        onDismiss = {}
                    )
                }
            }
        }
        composeTestRule.onNodeWithText("ジョブの取り消し").assertIsDisplayed()
        composeTestRule.onNodeWithText("テンプレート「背景合成」").assertIsDisplayed()
        composeTestRule.onNodeWithText("ジョブを取り消す").performClick()
        assertTrue(confirmed)
    }

    @Test
    fun `completion dialog shows at font scale 1_5`() {
        val job = ClaudeJobDto(templateName = "背景合成", status = "done")
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                MyApplicationTheme {
                    ClaudeCompletionDialog(
                        job = job,
                        remainingCount = 2,
                        onAcknowledge = {},
                        onCloseForNow = {}
                    )
                }
            }
        }
        composeTestRule.onNodeWithText("テンプレート: 背景合成").assertIsDisplayed()
        composeTestRule.onNodeWithText("他に未確認の完了が 1 件あります。").assertIsDisplayed()
    }
}
