package com.example

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.myapplication.ui.screens.claudeLabelText
import com.example.myapplication.ui.theme.FurimaTheme
import com.example.myapplication.ui.theme.MyApplicationTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Batch A4c（詳細のタイポグラフィ移行）の検証:
 * フォント拡大 1.5 倍相当でも、詳細画面の主要な金額表示（価格=metric、純利益=title）と
 * 写真上の Muse ラベルチップ（8sp → badge）が表示されること。
 * 詳細全画面は ViewModel＋DB が必要なため対象外（一覧・編集と同じ理由）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class A4DetailUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `price and profit show at font scale 1_5`() {
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                MyApplicationTheme {
                    Row {
                        Text(
                            text = "¥12,000",
                            fontWeight = FontWeight.Bold,
                            style = FurimaTheme.textRoles.metric
                        )
                        Text(
                            text = "想定/確定純利益:",
                            fontWeight = FontWeight.Bold,
                            style = FurimaTheme.textRoles.body
                        )
                        Text(
                            text = "¥9,800",
                            fontWeight = FontWeight.Bold,
                            style = FurimaTheme.textRoles.title
                        )
                    }
                }
            }
        }
        composeTestRule.onNodeWithText("¥12,000").assertIsDisplayed()
        composeTestRule.onNodeWithText("想定/確定純利益:").assertIsDisplayed()
        composeTestRule.onNodeWithText("¥9,800").assertIsDisplayed()
    }

    @Test
    fun `photo label chip shows at font scale 1_5`() {
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                MyApplicationTheme {
                    Box(
                        modifier = Modifier
                            .background(Color.Black)
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = claudeLabelText("waiting"),
                            color = Color.White,
                            style = FurimaTheme.textRoles.badge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
        composeTestRule.onNodeWithText(claudeLabelText("waiting")).assertIsDisplayed()
    }
}
