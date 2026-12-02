package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import com.example.myapplication.ui.components.ListingValidationBanner
import com.example.myapplication.ui.components.ListingWarning
import com.example.myapplication.ui.theme.MyApplicationTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Batch A4e（その他ダイアログ・バナーのタイポグラフィ移行）の検証:
 * フォント拡大 1.5 倍相当でも、出品前チェックバナーの見出しと警告文が表示されること。
 * （ダイアログ群はエンティティ＋ViewModel 前提のものが多いため、単体で組めるバナーで代表させる）
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class A4OtherDialogUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `validation banner shows at font scale 1_5`() {
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                MyApplicationTheme {
                    ListingValidationBanner(
                        warnings = listOf(
                            ListingWarning("タイトルが Yahoo!フリマ上限 65文字超過です"),
                            ListingWarning("写真がありません", isCritical = false)
                        )
                    )
                }
            }
        }
        composeTestRule.onNodeWithText("出品前チェック（要確認 2件）").assertIsDisplayed()
        composeTestRule.onNodeWithText("・タイトルが Yahoo!フリマ上限 65文字超過です").assertIsDisplayed()
    }
}
