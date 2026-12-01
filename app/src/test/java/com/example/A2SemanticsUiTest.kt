package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.myapplication.data.local.ItemEntity
import com.example.myapplication.data.local.ItemWithPhotos
import com.example.myapplication.data.server.PcSyncProgress
import com.example.myapplication.ui.screens.CompactItemCard
import com.example.myapplication.ui.screens.HeaderSyncStatusBadge
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Batch A2（操作・a11y 基礎）の検証:
 * - 商品カードの選択状態が semantics の selected で表されること
 * - 同期バッジがクリックラベルを持ち、タップ領域 48dp 以上であること
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class A2SemanticsUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun makeItem(id: Int): ItemWithPhotos = ItemWithPhotos(
        item = ItemEntity(id = id, title = "テスト商品$id", status = "LISTED", price = 1000),
        photos = emptyList()
    )

    @Test
    fun `card exposes selected state in selection mode only`() {
        composeTestRule.setContent {
            MaterialTheme {
                Column(modifier = Modifier.width(200.dp)) {
                    CompactItemCard(
                        itemWithPhotos = makeItem(1),
                        defaultFeePercent = 5,
                        defaultShipping = 210,
                        defaultExpense = 55,
                        isSelectionMode = true,
                        isSelected = true,
                        onSelectToggle = {},
                        onClick = {}
                    )
                    CompactItemCard(
                        itemWithPhotos = makeItem(2),
                        defaultFeePercent = 5,
                        defaultShipping = 210,
                        defaultExpense = 55,
                        isSelectionMode = true,
                        isSelected = false,
                        onSelectToggle = {},
                        onClick = {}
                    )
                    CompactItemCard(
                        itemWithPhotos = makeItem(3),
                        defaultFeePercent = 5,
                        defaultShipping = 210,
                        defaultExpense = 55,
                        isSelectionMode = false,
                        isSelected = false,
                        onSelectToggle = {},
                        onClick = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("item_card_1").assertIsSelected()
        composeTestRule.onNodeWithTag("item_card_2").assertIsNotSelected()
        // 選択モード外では selected 自体を持たない（色・枠線のみの従来表示）
        composeTestRule.onNodeWithTag("item_card_3")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
    }

    @Test
    fun `sync badge has click label and at least 48dp touch target`() {
        var density: Density? = null
        composeTestRule.setContent {
            density = LocalDensity.current
            MaterialTheme {
                HeaderSyncStatusBadge(
                    syncProgress = PcSyncProgress(),
                    isConnected = true,
                    unsyncedItemsCount = 0,
                    onClick = {}
                )
            }
        }

        val node = composeTestRule.onNodeWithTag("header_sync_status_badge")
        node.assertHasClickAction()
        // クリックラベルは SemanticsActions.OnClick の AccessibilityAction.label に格納される
        node.assert(
            SemanticsMatcher("onClick label is 同期状態の詳細を表示") { semanticsNode ->
                semanticsNode.config.getOrNull(SemanticsActions.OnClick)?.label == "同期状態の詳細を表示"
            }
        )
        // タップ領域はタッチ境界（minimumInteractiveComponentSize の拡張を含む）で検証する
        // ※ assertTouchWidthIsAtLeast 等は本プロジェクトの ui-test 版に無いため、タッチ境界から直接測る
        val touchBounds = node.fetchSemanticsNode().touchBoundsInRoot
        with(checkNotNull(density)) {
            assertTrue(touchBounds.width.toDp() >= 48.dp)
            assertTrue(touchBounds.height.toDp() >= 48.dp)
        }
    }
}
