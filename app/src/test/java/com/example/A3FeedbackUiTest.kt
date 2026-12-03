package com.example

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.myapplication.data.server.PcSyncProgress
import com.example.myapplication.ui.components.PhotoPreviewDialog
import com.example.myapplication.ui.components.PreviewPhotoItem
import com.example.myapplication.ui.screens.SyncStatusDetailDialog
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Batch A3（文言・フィードバック）の部品単位の検証:
 * - 同期詳細ダイアログ内の再試行結果表示と、再同期ボタンの呼び出し
 * - 写真プレビューで原本取得に失敗したときのダイアログ内エラー表示
 * （画面単位の Snackbar 遷移はフル画面コンポーズが必要なため対象外）
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class A3FeedbackUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `sync detail dialog shows retry result inside the dialog and retry button invokes callback`() {
        var retryCalls = 0
        var dismissCalls = 0
        composeTestRule.setContent {
            MaterialTheme {
                SyncStatusDetailDialog(
                    syncProgress = PcSyncProgress(),
                    isConnected = true,
                    serverUrl = "http://192.168.0.10:8080",
                    unsyncedItemsCount = 0,
                    lastSyncSuccessAt = null,
                    retryMessage = "同期失敗: 通信エラー",
                    retryIsError = true,
                    onRetrySync = { retryCalls++ },
                    onDismiss = { dismissCalls++ }
                )
            }
        }

        composeTestRule.onNodeWithText("同期失敗: 通信エラー").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sync_status_retry_button").performClick()
        assertEquals(1, retryCalls)
        // 再同期ボタンは結果表示のためダイアログを閉じない（最終再レビュー高指摘の回帰防止）
        assertEquals(0, dismissCalls)
    }

    @Test
    fun `photo preview shows fetch error inside the dialog when original cannot be fetched`() {
        composeTestRule.setContent {
            MaterialTheme {
                PhotoPreviewDialog(
                    photos = listOf(
                        PreviewPhotoItem(model = null, md5Hash = "abc123", hasLocalOriginal = false)
                    ),
                    isPcServerConnected = true,
                    onFetchOriginal = { null },
                    onDismiss = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("fetch_original_preview_button").performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithTag("fetch_original_error_text")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("PCサーバーから原本を取得できませんでした").assertIsDisplayed()
    }
}
