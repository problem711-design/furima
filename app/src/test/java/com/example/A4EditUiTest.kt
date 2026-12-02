package com.example

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.myapplication.data.local.TextTemplate
import com.example.myapplication.ui.screens.TemplateInsertDropdown
import com.example.myapplication.ui.screens.claudeLabelText
import com.example.myapplication.ui.theme.FurimaTheme
import com.example.myapplication.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Batch A4b（編集のタイポグラフィ移行）の検証:
 * フォント拡大 1.5 倍相当でも、テンプレート選択ドロップダウンの表示と選択が保たれること、
 * および写真上の Muse ラベル／送信順番号チップ（8sp → badge へ下限是正）が表示されること。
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
        composeTestRule.onNodeWithTag("template_dropdown").performClick()
        composeTestRule.onNodeWithText("定型文A").assertIsDisplayed()
        composeTestRule.onNodeWithText("本文Bです").assertIsDisplayed()
        composeTestRule.onNodeWithText("定型文B").performClick()
        assertEquals("t2", selected?.id)
    }

    @Test
    fun `photo overlay chips show at font scale 1_5`() {
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                MyApplicationTheme {
                    Box {
                        Box(
                            modifier = Modifier
                                .background(Color.Black)
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = claudeLabelText("processing"),
                                color = Color.White,
                                style = FurimaTheme.textRoles.badge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Box(
                            modifier = Modifier
                                .background(Color.Black)
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = "#1",
                                color = Color.White,
                                style = FurimaTheme.textRoles.badge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.onNodeWithText(claudeLabelText("processing")).assertIsDisplayed()
        composeTestRule.onNodeWithText("#1").assertIsDisplayed()
    }
}
