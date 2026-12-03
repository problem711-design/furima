package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import com.example.myapplication.data.local.TextTemplate
import com.example.myapplication.data.server.ClaudeJobDto
import com.example.myapplication.data.server.ClaudeJobPhotoDto
import com.example.myapplication.data.server.ClaudeReferenceDto
import com.example.myapplication.ui.components.ClaudeApprovalDialog
import com.example.myapplication.ui.components.ClaudeCompletionDialog
import com.example.myapplication.ui.components.ClaudeJobCancelDialog
import com.example.myapplication.ui.components.ClaudeSendDialog
import com.example.myapplication.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Batch A4d（送信系ダイアログのタイポグラフィ移行）の検証:
 * フォント拡大 1.5 倍相当でも、取消・完了・承認・送信ダイアログの主要テキストが表示され、
 * 確定操作が効くこと。
 * A4d レビュー第 1 回の指摘（送信・承認ダイアログが未カバー [中]、完了ダイアログの
 * 操作が未検証 [低]）を受けて拡充した（是正バッチ Build 26）。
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
    fun `completion dialog acknowledges at font scale 1_5`() {
        var acknowledged = false
        val job = ClaudeJobDto(itemTitle = "テスト商品", templateName = "背景合成", status = "done")
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                MyApplicationTheme {
                    ClaudeCompletionDialog(
                        job = job,
                        remainingCount = 2,
                        onAcknowledge = { acknowledged = true },
                        onCloseForNow = {}
                    )
                }
            }
        }
        composeTestRule.onNodeWithText("テンプレート: 背景合成").assertIsDisplayed()
        composeTestRule.onNodeWithText("他に未確認の完了が 1 件あります。").assertIsDisplayed()
        composeTestRule.onNodeWithText("確認").performClick()
        assertTrue(acknowledged)
    }

    @Test
    fun `completion dialog closes for now at font scale 1_5`() {
        var closed = false
        val job = ClaudeJobDto(itemTitle = "テスト商品", templateName = "背景合成", status = "done")
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                MyApplicationTheme {
                    ClaudeCompletionDialog(
                        job = job,
                        remainingCount = 2,
                        onAcknowledge = {},
                        onCloseForNow = { closed = true }
                    )
                }
            }
        }
        composeTestRule.onNodeWithText("テンプレート: 背景合成").assertIsDisplayed()
        composeTestRule.onNodeWithText("いったん閉じる").performClick()
        assertTrue(closed)
    }

    @Test
    fun `approval dialog shows placeholder and approves at font scale 1_5`() {
        var responded: Pair<Set<String>, List<String>>? = null
        val job = ClaudeJobDto(
            jobId = "j1",
            itemTitle = "テスト商品タイトルが長い場合の折り返し確認用テキスト",
            photos = listOf(ClaudeJobPhotoDto(md5 = "p1"), ClaudeJobPhotoDto(md5 = "p2")),
            templateName = "背景合成",
            queue = "manual",
            origin = "phone",
            approvalRequestedAt = 0L
        )
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                MyApplicationTheme {
                    ClaudeApprovalDialog(
                        jobs = listOf(job),
                        totalPendingCount = 1,
                        thumbnails = emptyMap(),
                        onRespond = { checked, displayed -> responded = checked to displayed },
                        onCloseForNow = {}
                    )
                }
            }
        }
        composeTestRule.onNodeWithText("Muse実行の承認リクエスト").assertIsDisplayed()
        // サムネイル無し分岐: 48dp 固定枠の「写真」プレースホルダ（caption 11sp）
        composeTestRule.onNodeWithText("写真").assertIsDisplayed()
        // maxLines=2 の商品タイトルと副情報行
        composeTestRule.onNodeWithText("テスト商品タイトルが長い場合の折り返し確認用テキスト").assertIsDisplayed()
        composeTestRule.onNodeWithText("写真2枚・背景合成・手動").assertIsDisplayed()
        composeTestRule.onNodeWithText("承認する（1件）").performClick()
        assertEquals(setOf("j1"), responded?.first)
        assertEquals(listOf("j1"), responded?.second)
    }

    @Test
    fun `approval dialog closes for now at font scale 1_5`() {
        var closed = false
        val job = ClaudeJobDto(
            jobId = "j1",
            itemTitle = "テスト商品",
            templateName = "背景合成",
            queue = "manual",
            origin = "phone",
            approvalRequestedAt = 0L
        )
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                MyApplicationTheme {
                    ClaudeApprovalDialog(
                        jobs = listOf(job),
                        totalPendingCount = 1,
                        thumbnails = emptyMap(),
                        onRespond = { _, _ -> },
                        onCloseForNow = { closed = true }
                    )
                }
            }
        }
        composeTestRule.onNodeWithText("Muse実行の承認リクエスト").assertIsDisplayed()
        composeTestRule.onNodeWithText("いったん閉じる").performClick()
        assertTrue(closed)
    }

    @Test
    fun `send dialog shows and sends template at font scale 1_5`() {
        var sent: Triple<TextTemplate, String, Boolean>? = null
        val template = TextTemplate(id = "t1", name = "背景合成", content = "背景を合成します")
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                MyApplicationTheme {
                    ClaudeSendDialog(
                        templates = listOf(template),
                        photoCount = 2,
                        excludedCount = 0,
                        isConnected = true,
                        freeTextHistory = emptyList(),
                        onDismiss = {},
                        onSendTemplate = { tpl, queue, _, stamp -> sent = Triple(tpl, queue, stamp) },
                        onSendCustom = { _, _, _, _, _ -> }
                    )
                }
            }
        }
        composeTestRule.onNodeWithText("Museに送る").assertIsDisplayed()
        composeTestRule.onNodeWithText("背景合成").assertIsDisplayed()
        composeTestRule.onNodeWithText("送信する").performClick()
        assertEquals("t1", sent?.first?.id)
        assertEquals("patrol", sent?.second)
        assertTrue(sent?.third == true)
    }

    @Test
    fun `send dialog reference picker shows filename and sends with reference at font scale 1_5`() {
        var sentRefMd5: String? = null
        val template = TextTemplate(id = "t1", name = "背景合成", content = "背景を合成します")
        val refName = "参考サンプル画像の長いファイル名です.png"
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                MyApplicationTheme {
                    ClaudeSendDialog(
                        templates = listOf(template),
                        photoCount = 2,
                        excludedCount = 0,
                        isConnected = true,
                        freeTextHistory = emptyList(),
                        onDismiss = {},
                        onFetchReferences = {
                            listOf(
                                ClaudeReferenceDto(md5 = "m1", displayName = refName, fileName = "ref.png")
                            )
                        },
                        onSendTemplate = { _, _, ref, _ -> sentRefMd5 = ref?.md5 },
                        onSendCustom = { _, _, _, _, _ -> }
                    )
                }
            }
        }
        // 参考画像の添付チェック（行全体が clickable）→ ピッカーを開く
        // clickable は子をマージしないため、未マージのツリーで「クリック可能かつ子孫に当該文言を持つ」ノードを探す
        // 送信ダイアログ本体は縦スクロールで、この行は 1.5 倍フォントでは画面外にあり、
        // 座標クリックが届かない（CI #102・#103）。スクロール操作は Robolectric で
        // ハングしたため（CI #104）、座標を使わずセマンティクスのクリック動作を直接実行する
        composeTestRule.onNode(
            hasClickAction() and hasAnyDescendant(hasText("参考画像を添付する")),
            useUnmergedTree = true
        ).performSemanticsAction(SemanticsActions.OnClick)
        // ピッカーの取得は LaunchedEffect の非同期処理のため、グリッドにファイル名が
        // 現れるまで待つ（CI #102: waitForIdle だけでは取得完了前に進み失敗した）
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText(refName).fetchSemanticsNodes().isNotEmpty()
        }
        // グリッドのファイル名（caption 11sp・maxLines=1）が存在すること。
        // 表示位置ではなく存在で担保する（続くグリッド項目タップが実際の操作検証）
        composeTestRule.onNodeWithText(refName).assertExists()
        // グリッド項目をタップ → プレビュー → 「この画像にする」で確定
        composeTestRule.onNode(
            hasClickAction() and hasAnyDescendant(hasText(refName)),
            useUnmergedTree = true
        ).performClick()
        composeTestRule.onNodeWithText("この画像にする").performClick()
        composeTestRule.waitForIdle()
        // 選択済み行にファイル名があること（行はスクロール位置によっては画面外に出るため
        // 存在で担保する。未選択なら送信が無効化され、最後の送信結果の確認で検出できる）
        composeTestRule.onNodeWithText(refName).assertExists()
        composeTestRule.onNodeWithText("送信する").performClick()
        assertEquals("m1", sentRefMd5)
    }
}
