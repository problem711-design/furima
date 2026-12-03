package com.example.myapplication.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.myapplication.data.server.ClaudeJobDto
import com.example.myapplication.ui.theme.FurimaTheme

/**
 * 「Museに送る」完了通知ダイアログ (フェーズ 5-5)。
 * MainActivity のアプリレベルオーバーレイから表示される。
 * 「確認」を押すとサーバーへ ack が送られ、PC・スマホ・全端末の未確認表示が同時に消える。
 * 返却された写真そのものは既存のデータPullで自動的に届く。
 */
@Composable
fun ClaudeCompletionDialog(
    job: ClaudeJobDto,
    remainingCount: Int,
    isProcessing: Boolean = false,
    onAcknowledge: () -> Unit,
    onCloseForNow: () -> Unit = {}
) {
    AlertDialog(
        onDismissRequest = { /* 外側タップでは閉じない。「確認」か「いったん閉じる」の明示操作でのみ閉じる */ },
        title = { Text("画像加工が完了しました", style = FurimaTheme.textRoles.title) },
        text = {
            Column {
                Text("商品: ${job.itemTitle}", fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(6.dp))
                Text("成功: ${job.results.size}枚")
                if (job.errors.isNotEmpty()) {
                    Text("失敗: ${job.errors.size}枚")
                }
                Text("テンプレート: ${job.templateName}", style = FurimaTheme.textRoles.bodySmall)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "加工済みの写真は元の商品フォルダへ返却され、同期でこの端末にも届きます。",
                    style = FurimaTheme.textRoles.bodySmall
                )
                if (remainingCount > 1) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("他に未確認の完了が ${remainingCount - 1} 件あります。", style = FurimaTheme.textRoles.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = onAcknowledge, enabled = !isProcessing) {
                Text(if (isProcessing) "送信中…" else "確認")
            }
        },
        dismissButton = {
            TextButton(onClick = onCloseForNow, enabled = !isProcessing) {
                Text("いったん閉じる")
            }
        }
    )
}
