package com.example.myapplication.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Wifi
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.myapplication.data.server.SyncPhase
import com.example.myapplication.ui.theme.FurimaTheme
import com.example.myapplication.ui.FleaMarketViewModel

@Composable
fun PcSyncScreen(
    viewModel: FleaMarketViewModel
) {
    val isServerRunning by viewModel.isWebServerRunning.collectAsState()
    val serverIp by viewModel.serverIpAddress.collectAsState()
    val serverLogs by viewModel.webServerLogs.collectAsState()
    val serverToken by viewModel.webServerToken.collectAsState()

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val snackbarScope = rememberCoroutineScope()

    var showLogsDialog by remember { mutableStateOf(false) }

    val serverUrl = remember(serverIp, viewModel.serverPort, serverToken) {
        if (!serverIp.isNullOrBlank()) "http://$serverIp:${viewModel.serverPort}/?token=$serverToken" else null
    }

    if (showLogsDialog) {
        AlertDialog(
            onDismissRequest = { showLogsDialog = false },
            icon = { Icon(Icons.Default.Dns, contentDescription = null) },
            title = { Text("Webサーバー アクセスログ", style = FurimaTheme.textRoles.title) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp)
                ) {
                    if (serverLogs.isEmpty()) {
                        Text(
                            text = "ログはまだありません",
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            style = FurimaTheme.textRoles.body
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(280.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(serverLogs.reversed()) { log ->
                                Text(
                                    text = log,
                                    style = FurimaTheme.textRoles.caption,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLogsDialog = false }) {
                    Text("閉じる")
                }
            }
        )
    }

    Scaffold(
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shadowElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Computer,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "PC連携・管理",
                        fontWeight = FontWeight.Bold,
                        style = FurimaTheme.textRoles.title,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxWidth()
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // PCブラウザ連携 (Webサーバー) カード
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (isServerRunning) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                ),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = androidx.compose.ui.graphics.SolidColor(
                        if (isServerRunning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                    )
                )
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .background(
                                        if (isServerRunning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                        CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Language,
                                    contentDescription = null,
                                    tint = if (isServerRunning) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "PCブラウザ連携",
                                    fontWeight = FontWeight.Bold,
                                    style = FurimaTheme.textRoles.title
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .background(
                                                if (isServerRunning) FurimaTheme.semanticColors.syncConnected else FurimaTheme.semanticColors.syncDisconnected,
                                                CircleShape
                                            )
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (isServerRunning) "Webサーバー稼働中" else "サーバー停止中",
                                        style = FurimaTheme.textRoles.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = if (isServerRunning) FurimaTheme.semanticColors.syncText else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        Switch(
                            checked = isServerRunning,
                            onCheckedChange = { enabled ->
                                viewModel.toggleWebServer(enabled)
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Spacer(modifier = Modifier.height(12.dp))

                    AnimatedVisibility(visible = isServerRunning) {
                        Column {
                            Text(
                                text = "PCのブラウザで以下のアドレスを開いてください：",
                                style = FurimaTheme.textRoles.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(6.dp))

                            // URL表示・コピーカード
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = serverUrl ?: "IPアドレスを取得中...",
                                        fontWeight = FontWeight.Bold,
                                        style = FurimaTheme.textRoles.body,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                    )

                                    Row {
                                        IconButton(
                                            onClick = { viewModel.refreshServerIp() },
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Refresh,
                                                contentDescription = "再取得",
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        if (serverUrl != null) {
                                            IconButton(
                                                onClick = {
                                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                    clipboard.setPrimaryClip(ClipData.newPlainText("PC Sync URL", serverUrl))
                                                    Toast.makeText(context, "URLをコピーしました", Toast.LENGTH_SHORT).show()
                                                },
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.ContentCopy,
                                                    contentDescription = "コピー",
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "認証コード: $serverToken",
                                style = FurimaTheme.textRoles.caption,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Wifi,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "※ スマホとPCが同一Wi-Fiまたはテザリング接続されている必要があります",
                                    style = FurimaTheme.textRoles.caption,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Spacer(modifier = Modifier.height(8.dp))
                            TextButton(
                                onClick = { showLogsDialog = true },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Dns,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("アクセスログを見る (${serverLogs.size}件)", style = FurimaTheme.textRoles.bodySmall)
                            }
                        }
                    }

                    AnimatedVisibility(visible = !isServerRunning) {
                        Text(
                            text = "スイッチをONにすると、スマホ内にWebサーバーが起動します。PCブラウザから商品の写真閲覧・新規出品・編集・説明文コピーが可能になります。",
                            style = FurimaTheme.textRoles.body,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        )
                    }
                }
            }

            // 母艦PCサーバーへの差分同期＆自動ストレージ解放カード
            val pcServerUrl by viewModel.pcServerUrl.collectAsState()
            val pcAuthToken by viewModel.pcAuthToken.collectAsState()
            val isPcConnected by viewModel.isPcServerConnected.collectAsState()
            val missingOriginalItems by viewModel.missingOriginalItems.collectAsState()
            val syncStatus by viewModel.syncStatusState.collectAsState()

            var inputUrl by remember(pcServerUrl) { mutableStateOf(pcServerUrl) }
            var inputToken by remember(pcAuthToken) { mutableStateOf(pcAuthToken) }
            var isSyncing by remember { mutableStateOf(false) }

            val isSyncBusy = isSyncing ||
                syncStatus.phase == SyncPhase.SYNCING_ITEMS ||
                syncStatus.phase == SyncPhase.UPLOADING_PHOTOS ||
                syncStatus.phase == SyncPhase.FETCHING_ITEMS

            // Batch A3: 同期の開始処理を一本化し、失敗時の Snackbar「再試行」からも呼べるようにする
            fun startSync() {
                // ガードはコンポーズ時点の isSyncBusy ではなく、その場の最新状態で判定する
                // （Snackbar の「再試行」が掴む古いクロージャでも正しく効くように）
                if (isSyncing ||
                    syncStatus.phase == SyncPhase.SYNCING_ITEMS ||
                    syncStatus.phase == SyncPhase.UPLOADING_PHOTOS ||
                    syncStatus.phase == SyncPhase.FETCHING_ITEMS
                ) return
                snackbarHostState.currentSnackbarData?.dismiss()
                isSyncing = true
                viewModel.syncDeltaToPcServer { result ->
                    isSyncing = false
                    if (result.isSuccess) {
                        val freedStr = if (result.freedMb > 0) " (${result.freedMb}MB空けました)" else ""
                        val missingStr = if (result.missingOriginalPhotosCount > 0) " (送信済み: ${result.missingOriginalPhotosCount}件)" else ""
                        snackbarScope.launch {
                            snackbarHostState.currentSnackbarData?.dismiss()
                            snackbarHostState.showSnackbar(
                                "同期成功: ${result.syncedItemsCount}件の商品メタデータ・${result.syncedPhotosCount}枚の新規写真をPCへ送信しました$freedStr$missingStr",
                                duration = SnackbarDuration.Long
                            )
                        }
                    } else {
                        snackbarScope.launch {
                            snackbarHostState.currentSnackbarData?.dismiss()
                            val snackbarResult = snackbarHostState.showSnackbar(
                                message = "同期失敗: ${result.errorMessage ?: "通信エラー"}",
                                actionLabel = "再試行",
                                duration = SnackbarDuration.Long
                            )
                            if (snackbarResult == SnackbarResult.ActionPerformed) {
                                startSync()
                            }
                        }
                    }
                }
            }

            var hasNotificationPermission by remember {
                mutableStateOf(
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) == PackageManager.PERMISSION_GRANTED
                )
            }
            val notificationPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { granted ->
                hasNotificationPermission = granted
                val msg = if (granted) {
                    "同期通知を許可しました。画面オフ中も通知バーで進捗を確認できます。"
                } else {
                    "通知はオフのままですが、バックグラウンド同期自体はそのまま利用できます。"
                }
                snackbarScope.launch { snackbarHostState.currentSnackbarData?.dismiss(); snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Long) }
            }

            val scanner = remember(context) {
                val options = GmsBarcodeScannerOptions.Builder()
                    .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                    .build()
                GmsBarcodeScanning.getClient(context, options)
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                border = CardDefaults.outlinedCardBorder()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Computer,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = "母艦PCサーバー連携 (第2世代)",
                                fontWeight = FontWeight.Bold,
                                style = FurimaTheme.textRoles.body
                            )
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(
                                        if (isPcConnected) FurimaTheme.semanticColors.syncConnected else FurimaTheme.semanticColors.syncDisconnected,
                                        CircleShape
                                    )
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (isPcConnected) "接続中" else "未接続",
                                style = FurimaTheme.textRoles.caption,
                                fontWeight = FontWeight.Medium,
                                color = if (isPcConnected) FurimaTheme.semanticColors.syncText else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "PC側画面のQRコードをスキャンするかアドレスを入力し、差分写真の高速送信とスマホ側の自動容量削減を行います。",
                        style = FurimaTheme.textRoles.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    androidx.compose.material3.Button(
                        onClick = {
                            scanner.startScan()
                                .addOnSuccessListener { barcode ->
                                    val rawValue = barcode.rawValue
                                    if (!rawValue.isNullOrBlank()) {
                                        val success = viewModel.parseQrCodeText(rawValue)
                                        if (success) {
                                            Toast.makeText(context, "QRコードから接続情報を読み込みました！", Toast.LENGTH_SHORT).show()
                                        } else {
                                            snackbarScope.launch { snackbarHostState.currentSnackbarData?.dismiss(); snackbarHostState.showSnackbar("フリマアプリ用のQRコード形式ではありませんでした", duration = SnackbarDuration.Long) }
                                        }
                                    }
                                }
                                .addOnFailureListener { e ->
                                    snackbarScope.launch { snackbarHostState.currentSnackbarData?.dismiss(); snackbarHostState.showSnackbar("QRコードの読み取りに失敗しました: ${e.message}", duration = SnackbarDuration.Long) }
                                }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.QrCodeScanner,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("QRコードを読み取る", fontWeight = FontWeight.Bold)
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    androidx.compose.material3.OutlinedTextField(
                        value = inputUrl,
                        onValueChange = {
                            inputUrl = it
                            viewModel.updatePcServerUrl(it)
                        },
                        label = { Text("PCサーバーURL") },
                        placeholder = { Text("http://192.168.1.10:8080 または https://...trycloudflare.com") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    androidx.compose.material3.OutlinedTextField(
                        value = inputToken,
                        onValueChange = {
                            inputToken = it
                            viewModel.updatePcAuthToken(it)
                        },
                        label = { Text("ワンタイム認証トークン (任意)") },
                        placeholder = { Text("QRスキャンで自動入力、または手入力") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (missingOriginalItems.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = FurimaTheme.semanticColors.badgeSkyBg),
                            border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(FurimaTheme.semanticColors.accentInfo))
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "送信済み写真一覧 (${missingOriginalItems.size}件)",
                                        fontWeight = FontWeight.Bold,
                                        style = FurimaTheme.textRoles.body,
                                        color = FurimaTheme.semanticColors.badgeSkyFg
                                    )
                                    IconButton(
                                        onClick = {
                                            val exportText = viewModel.getMissingOriginalExportText()
                                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            clipboard.setPrimaryClip(ClipData.newPlainText("Synced Photos", exportText))
                                            Toast.makeText(context, "送信済み一覧をコピーしました", Toast.LENGTH_SHORT).show()
                                        },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ContentCopy,
                                            contentDescription = "コピー",
                                            tint = FurimaTheme.semanticColors.accentInfo,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(100.dp)
                                        .background(Color.White, RoundedCornerShape(6.dp))
                                        .padding(8.dp)
                                        .verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    for (itemWithPhotos in missingOriginalItems) {
                                        Text(
                                            text = "• ${itemWithPhotos.item.title} (ID: ${itemWithPhotos.item.id})",
                                            style = FurimaTheme.textRoles.caption,
                                            fontFamily = FontFamily.Monospace,
                                            color = FurimaTheme.semanticColors.badgeSkyFg
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = "画面オフ中の同期進捗を通知バーに表示できます（未許可でも同期は実行されます）。",
                                    style = FurimaTheme.textRoles.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                FilledTonalButton(
                                    onClick = {
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("request_sync_notification_permission_button")
                                ) {
                                    Text("通知を許可", style = FurimaTheme.textRoles.bodySmall, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }

                    if (syncStatus.phase != SyncPhase.IDLE) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = if (syncStatus.phase == SyncPhase.ERROR) {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                            } else {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                            }
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = syncStatus.detailMessage.ifBlank { "同期処理中..." },
                                        style = FurimaTheme.textRoles.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = if (syncStatus.phase == SyncPhase.ERROR) {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        } else {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (syncStatus.phase == SyncPhase.SYNCING_ITEMS ||
                                        syncStatus.phase == SyncPhase.UPLOADING_PHOTOS ||
                                        syncStatus.phase == SyncPhase.FETCHING_ITEMS
                                    ) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "${syncStatus.progressPercent.coerceIn(0, 100)}%",
                                            style = FurimaTheme.textRoles.caption,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                if (syncStatus.phase == SyncPhase.SYNCING_ITEMS ||
                                    syncStatus.phase == SyncPhase.UPLOADING_PHOTOS ||
                                    syncStatus.phase == SyncPhase.FETCHING_ITEMS
                                ) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    LinearProgressIndicator(
                                        progress = { (syncStatus.progressPercent.coerceIn(0, 100)) / 100f },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                if (syncStatus.phase == SyncPhase.ERROR && !syncStatus.errorDetail.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = syncStatus.errorDetail.orEmpty(),
                                        style = FurimaTheme.textRoles.caption,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        androidx.compose.material3.OutlinedButton(
                            onClick = {
                                viewModel.testPcServerConnection { connected ->
                                    val msg = if (connected) "PCサーバーへの接続に成功しました！" else "PCサーバーへ接続できませんでした。"
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("test_pc_connection_button"),
                            contentPadding = PaddingValues(vertical = 12.dp)
                        ) {
                            Text("接続確認", style = FurimaTheme.textRoles.body, fontWeight = FontWeight.SemiBold)
                        }

                        androidx.compose.material3.Button(
                            onClick = { startSync() },
                            enabled = !isSyncBusy,
                            modifier = Modifier
                                .weight(1.4f)
                                .minimumInteractiveComponentSize()
                                .testTag("manual_sync_button"),
                            contentPadding = PaddingValues(vertical = 12.dp)
                        ) {
                            Text(
                                if (isSyncBusy) "同期中..." else "差分同期＆容量解放",
                                style = FurimaTheme.textRoles.body,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

