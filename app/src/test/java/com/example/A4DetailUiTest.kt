package com.example

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
 * A4c レビュー第 1 回 [低] を受け、価格・純利益行は実画面と同じ 2 つの SpaceBetween 行で組み、
 * チップは実画面に近いサムネイル枠（3 列グリッドの 1 セル相当）内に配置した。
 * なお Text を直書きしているため、ItemDetailScreen 側の style 指定誤りはこのテストでは
 * 検知できない（残存する限界）。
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
                    // 実画面の売上・利益サマリーカードと同じ構造: 幅 360.dp の狭幅端末想定で
                    // 価格行と純利益行を別々の SpaceBetween 行に分ける
                    Column(modifier = Modifier.width(360.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "出品設定価格:",
                                style = FurimaTheme.textRoles.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "¥12,000",
                                fontWeight = FontWeight.Bold,
                                style = FurimaTheme.textRoles.metric
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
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
                    // 実画面の写真リスト 3 列グリッドの 1 セル相当（約 104.dp の正方形）内に
                    // Muse ラベルチップを BottomStart 配置する
                    Box(
                        modifier = Modifier
                            .width(104.dp)
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black)
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(3.dp)
                                .background(Color.Black, RoundedCornerShape(4.dp))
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
        }
        composeTestRule.onNodeWithText(claudeLabelText("waiting")).assertIsDisplayed()
    }
}
