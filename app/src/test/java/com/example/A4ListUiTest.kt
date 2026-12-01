package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.myapplication.data.local.ItemEntity
import com.example.myapplication.data.local.ItemWithPhotos
import com.example.myapplication.data.local.PhotoEntity
import com.example.myapplication.data.server.PcSyncProgress
import com.example.myapplication.ui.FleaMarketViewModel
import com.example.myapplication.ui.screens.CompactItemCard
import com.example.myapplication.ui.screens.HeaderSyncStatusBadge
import com.example.myapplication.ui.screens.SyncStatusDetailDialog
import com.example.myapplication.ui.theme.FurimaTheme
import com.example.myapplication.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Batch A4a（一覧のタイポグラフィ移行）の検証:
 * フォント拡大 1.5 倍相当（Density の fontScale 差し替え）でも、カードと同期バッジの
 * 主要な表示と操作が保たれること。
 * （レビュー第 1 回の指摘を受けて拡充: バッジ全種つきのカードを 165dp 幅で検証、
 * 未同期バッジ、FilterChip の高さの伸び、同期詳細ダイアログを追加）
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class A4ListUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun makeItem(id: Int): ItemWithPhotos = ItemWithPhotos(
        item = ItemEntity(id = id, title = "テスト商品$id", status = "LISTED", price = 1000),
        photos = emptyList()
    )

    private fun makeRichItem(id: Int): ItemWithPhotos = ItemWithPhotos(
        item = ItemEntity(
            id = id,
            title = "テスト商品$id",
            status = "LISTED",
            price = 1000,
            useCustomSettings = true,
            feeRatePercent = 10,
            shippingCost = 300,
            expenseCost = 100,
            mergedChildCount = 3
        ),
        photos = listOf(
            PhotoEntity(itemId = id, filePath = "/nonexistent/a4a-1.jpg", isPcSynced = true),
            PhotoEntity(itemId = id, filePath = "/nonexistent/a4a-2.jpg", isPcSynced = true)
        )
    )

    @Test
    fun `item card stays usable at font scale 1_5`() {
        var clicks = 0
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                MyApplicationTheme {
                    Column(modifier = Modifier.width(200.dp)) {
                        CompactItemCard(
                            itemWithPhotos = makeItem(1),
                            defaultFeePercent = 5,
                            defaultShipping = 210,
                            defaultExpense = 55,
                            isSelectionMode = false,
                            isSelected = false,
                            onSelectToggle = {},
                            onClick = { clicks++ },
                            onLongClick = {}
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithText("テスト商品1").assertIsDisplayed()
        composeTestRule.onNodeWithTag("item_card_1").performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun `rich item card shows all badges and amounts at font scale 1_5 in narrow width`() {
        // 2 カラム表示の実幅（約 165dp）で、9sp/10sp → 11sp へ引き上げたバッジ類と
        // 個別設定注記、価格（metric）・利益がすべて表示されること。
        // 利益 = 1000 - 100 (手数料10%) - 300 (送料) - 100 (経費) = 500
        var clicks = 0
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                MyApplicationTheme {
                    Column(modifier = Modifier.width(165.dp)) {
                        CompactItemCard(
                            itemWithPhotos = makeRichItem(2),
                            claudeLabel = FleaMarketViewModel.ClaudeItemLabelSummary("processing", 1),
                            defaultFeePercent = 5,
                            defaultShipping = 210,
                            defaultExpense = 55,
                            isSelectionMode = false,
                            isSelected = false,
                            onSelectToggle = {},
                            onClick = { clicks++ },
                            onLongClick = {}
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithText("テスト商品2").assertIsDisplayed()
        composeTestRule.onNodeWithText("出品中").assertIsDisplayed()
        composeTestRule.onNodeWithText("送信済み").assertIsDisplayed()
        composeTestRule.onNodeWithText("まとめ (3点)").assertIsDisplayed()
        composeTestRule.onNodeWithText("2枚").assertIsDisplayed()
        composeTestRule.onNodeWithText("加工中").assertIsDisplayed()
        composeTestRule.onNodeWithText("個別設定: 手数料10% / 送料300円").assertIsDisplayed()
        composeTestRule.onNodeWithText("1,000", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("利益:", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("500", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("item_card_2").performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun `unsynced badge shows at font scale 1_5`() {
        // 実在する未同期写真があるカードでは「未同期」バッジが出ること。
        val tmp = File.createTempFile("a4a-unsynced", ".jpg")
        try {
            composeTestRule.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                    MyApplicationTheme {
                        Column(modifier = Modifier.width(200.dp)) {
                            CompactItemCard(
                                itemWithPhotos = ItemWithPhotos(
                                    item = ItemEntity(id = 3, title = "テスト商品3", status = "DRAFT", price = 500),
                                    photos = listOf(PhotoEntity(itemId = 3, filePath = tmp.absolutePath, isPcSynced = false))
                                ),
                                defaultFeePercent = 5,
                                defaultShipping = 210,
                                defaultExpense = 55,
                                isSelectionMode = false,
                                isSelected = false,
                                onSelectToggle = {},
                                onClick = {},
                                onLongClick = {}
                            )
                        }
                    }
                }
            }

            // hasUnsynced は produceState + Dispatchers.IO で判定されるため、表示されるまで待つ
            composeTestRule.waitUntil(timeoutMillis = 10_000) {
                composeTestRule.onAllNodesWithText("未同期").fetchSemanticsNodes().size == 1
            }
            composeTestRule.onNodeWithText("下書き中").assertIsDisplayed()
            composeTestRule.onNodeWithText("未同期").assertIsDisplayed()
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `filter chip grows beyond 28dp at font scale 1_5`() {
        // FilterChip は height(28.dp) 固定だと 1.5 倍で文字が切れるため heightIn(min = 28.dp) とした。
        // 固定高さのままなら高さは 28dp ちょうどになるので、28dp を超えることで伸びを検証する。
        // （比較する px はコンポーズ時と同じ Density で算出する。composeTestRule.density は
        // 実行環境の既定密度のため使わない）
        val testDensity = Density(1f, 1.5f)
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides testDensity) {
                MyApplicationTheme {
                    FilterChip(
                        selected = false,
                        onClick = {},
                        label = { Text("すべて (12)", style = FurimaTheme.textRoles.caption) },
                        modifier = Modifier.heightIn(min = 28.dp).testTag("filter_chip_probe")
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("すべて (12)").assertIsDisplayed()
        val heightPx = composeTestRule.onNodeWithTag("filter_chip_probe")
            .fetchSemanticsNode().boundsInRoot.height
        val minPx = with(testDensity) { 28.dp.toPx() }
        assertTrue("FilterChip should grow beyond 28dp at font scale 1.5 (was $heightPx px, min $minPx px)", heightPx > minPx)
    }

    @Test
    fun `sync detail dialog stays usable at font scale 1_5`() {
        var retryCalls = 0
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                MyApplicationTheme {
                    SyncStatusDetailDialog(
                        syncProgress = PcSyncProgress(),
                        isConnected = true,
                        serverUrl = "http://192.168.0.10:8080",
                        unsyncedItemsCount = 3,
                        lastSyncSuccessAt = null,
                        retryMessage = "同期失敗: 通信エラー",
                        retryIsError = true,
                        onRetrySync = { retryCalls++ },
                        onDismiss = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("PCサーバー同期ステータス").assertIsDisplayed()
        composeTestRule.onNodeWithText("未送信のローカル写真を含む商品: 3件").assertIsDisplayed()
        composeTestRule.onNodeWithText("同期失敗: 通信エラー").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sync_status_retry_button").performClick()
        assertEquals(1, retryCalls)
    }

    @Test
    fun `sync badge stays usable at font scale 1_5`() {
        var clicks = 0
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                MyApplicationTheme {
                    HeaderSyncStatusBadge(
                        syncProgress = PcSyncProgress(),
                        isConnected = true,
                        unsyncedItemsCount = 0,
                        onClick = { clicks++ }
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("header_sync_status_badge").assertIsDisplayed()
        composeTestRule.onNodeWithTag("header_sync_status_badge").performClick()
        assertEquals(1, clicks)
    }
}
