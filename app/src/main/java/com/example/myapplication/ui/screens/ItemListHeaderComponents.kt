package com.example.myapplication.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import com.example.myapplication.ui.theme.FurimaTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.myapplication.data.server.PcSyncProgress
import com.example.myapplication.data.server.SyncPhase
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun HeaderSyncStatusBadge(
    syncProgress: PcSyncProgress,
    isConnected: Boolean,
    unsyncedItemsCount: Int,
    onClick: () -> Unit
) {
    val isActiveSync = syncProgress.phase == SyncPhase.SYNCING_ITEMS ||
        syncProgress.phase == SyncPhase.UPLOADING_PHOTOS ||
        syncProgress.phase == SyncPhase.FETCHING_ITEMS

    val labelText: String
    val bgColor: Color
    val fgColor: Color
    when (syncProgress.phase) {
        SyncPhase.SYNCING_ITEMS -> {
            labelText = "同期 ${syncProgress.progressPercent}%"
            bgColor = FurimaTheme.semanticColors.badgeInfoBg
            fgColor = FurimaTheme.semanticColors.badgeInfoFg
        }
        SyncPhase.UPLOADING_PHOTOS -> {
            labelText = if (syncProgress.totalPhotoCount > 0) {
                "送信 ${syncProgress.progressPercent}% (${syncProgress.currentPhotoIndex}/${syncProgress.totalPhotoCount})"
            } else {
                "送信 ${syncProgress.progressPercent}%"
            }
            bgColor = FurimaTheme.semanticColors.badgeInfoBg
            fgColor = FurimaTheme.semanticColors.badgeInfoFg
        }
        SyncPhase.FETCHING_ITEMS -> {
            labelText = "取得 ${syncProgress.progressPercent}%"
            bgColor = FurimaTheme.semanticColors.badgeSkyBg
            fgColor = FurimaTheme.semanticColors.badgeSkyFg
        }
        SyncPhase.ERROR -> {
            labelText = "同期失敗 ⚠"
            bgColor = FurimaTheme.semanticColors.badgeErrorBg
            fgColor = FurimaTheme.semanticColors.badgeErrorFg
        }
        SyncPhase.SUCCESS -> {
            labelText = "同期済 ✓"
            bgColor = FurimaTheme.semanticColors.badgeSuccessBg
            fgColor = FurimaTheme.semanticColors.badgeSuccessFg
        }
        SyncPhase.IDLE -> {
            when {
                !isConnected -> {
                    labelText = "未接続"
                    bgColor = Color.White.copy(alpha = 0.20f)
                    fgColor = Color.White
                }
                unsyncedItemsCount > 0 -> {
                    labelText = "未同期 ${unsyncedItemsCount}件"
                    bgColor = FurimaTheme.semanticColors.badgeWarningBg
                    fgColor = FurimaTheme.semanticColors.badgeWarningFg
                }
                else -> {
                    labelText = "同期済"
                    bgColor = FurimaTheme.semanticColors.badgeSuccessBg
                    fgColor = FurimaTheme.semanticColors.badgeSuccessFg
                }
            }
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClickLabel = "同期状態の詳細を表示", onClick = onClick)
            .testTag("header_sync_status_badge")
    ) {
        Surface(
            color = bgColor,
            shape = RoundedCornerShape(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                if (isActiveSync) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(11.dp),
                        strokeWidth = 1.8.dp,
                        color = fgColor
                    )
                } else {
                    val iconVec = when {
                        syncProgress.phase == SyncPhase.ERROR -> Icons.Default.ErrorOutline
                        syncProgress.phase == SyncPhase.SUCCESS -> Icons.Default.CloudDone
                        !isConnected -> Icons.Default.CloudOff
                        unsyncedItemsCount > 0 -> Icons.Default.CloudSync
                        else -> Icons.Default.CloudDone
                    }
                    Icon(
                        imageVector = iconVec,
                        contentDescription = null,
                        tint = fgColor,
                        modifier = Modifier.size(13.dp)
                    )
                }
                Text(
                    text = labelText,
                    color = fgColor,
                    style = FurimaTheme.textRoles.badge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 128.dp)
                )
            }
        }
    }
}

@Composable
internal fun SyncStatusDetailDialog(
    syncProgress: PcSyncProgress,
    isConnected: Boolean,
    serverUrl: String,
    unsyncedItemsCount: Int,
    lastSyncSuccessAt: Long?,
    retryMessage: String? = null,
    retryIsError: Boolean = false,
    onRetrySync: () -> Unit,
    onDismiss: () -> Unit
) {
    val isActiveSync = syncProgress.phase == SyncPhase.SYNCING_ITEMS ||
        syncProgress.phase == SyncPhase.UPLOADING_PHOTOS ||
        syncProgress.phase == SyncPhase.FETCHING_ITEMS
    val timeFormatter = remember { SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.getDefault()) }
    val lastSyncText = lastSyncSuccessAt?.let { timeFormatter.format(Date(it)) } ?: "まだ同期されていません"

    fun formatByteSize(bytes: Long): String {
        if (bytes < 1024L) return "${bytes} B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.2f MB", mb)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("PCサーバー同期ステータス", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = when {
                        serverUrl.isBlank() -> "接続先PC: 未設定（PC連携タブからQR読取してください）"
                        isConnected -> "接続状態: 接続中\nURL: $serverUrl"
                        else -> "接続状態: 未接続\nURL: $serverUrl"
                    },
                    style = FurimaTheme.textRoles.bodySmall
                )
                Text(
                    text = "最終同期完了: $lastSyncText",
                    style = FurimaTheme.textRoles.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                // Batch A3: 「今すぐ再同期」の結果はダイアログ内に表示する（背後の Snackbar には流さない）
                if (!retryMessage.isNullOrBlank()) {
                    Text(
                        text = retryMessage,
                        style = FurimaTheme.textRoles.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = if (retryIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                }
                if (unsyncedItemsCount > 0) {
                    Text(
                        text = "未送信のローカル写真を含む商品: ${unsyncedItemsCount}件",
                        style = FurimaTheme.textRoles.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = FurimaTheme.semanticColors.badgeWarningFg
                    )
                }

                if (syncProgress.detailMessage.isNotBlank()) {
                    Text(
                        text = "状態: ${syncProgress.detailMessage}",
                        style = FurimaTheme.textRoles.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                }

                if (isActiveSync) {
                    LinearProgressIndicator(
                        progress = { (syncProgress.progressPercent / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    val progressSubText = buildString {
                        append("${syncProgress.progressPercent}%")
                        if (syncProgress.totalPhotoCount > 0) {
                            append(" (${syncProgress.currentPhotoIndex}/${syncProgress.totalPhotoCount}枚)")
                        }
                        if (syncProgress.totalBytes > 0L) {
                            append(" ・ ${formatByteSize(syncProgress.bytesSent)} / ${formatByteSize(syncProgress.totalBytes)}")
                        }
                    }
                    Text(
                        text = progressSubText,
                        style = FurimaTheme.textRoles.caption,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                if (!syncProgress.errorDetail.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "エラー詳細:\n${syncProgress.errorDetail}",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = FurimaTheme.textRoles.caption,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    // Batch A3 の仕様: 結果はこのダイアログ内に表示するため、押しても閉じない
                    onRetrySync()
                },
                enabled = serverUrl.isNotBlank() && !isActiveSync,
                modifier = Modifier.testTag("sync_status_retry_button")
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("今すぐ再同期")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("閉じる")
            }
        }
    )
}

