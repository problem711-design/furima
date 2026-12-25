package com.example.myapplication.ui.screens

import android.widget.Toast
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import com.example.myapplication.ui.theme.FurimaTheme
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.myapplication.data.local.ItemWithPhotos
import com.example.myapplication.data.local.statusLabelOf
import com.example.myapplication.ui.FleaMarketViewModel
import com.example.myapplication.ui.ItemFilterSorter
import com.example.myapplication.ui.SearchScope
import com.example.myapplication.ui.SortOption
import com.example.myapplication.ui.TimeRange
import com.example.myapplication.ui.components.DropdownOption
import com.example.myapplication.ui.components.SingleSelectDropdown
import com.example.myapplication.ui.components.StoreMultiSelectDropdown
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.OutlinedButton
import com.example.myapplication.ui.components.BatchEditDialog
import com.example.myapplication.ui.components.ItemQuickActionDialog
import com.example.myapplication.ui.components.MergeItemsDialog
import java.text.NumberFormat
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemListScreen(
    viewModel: FleaMarketViewModel,
    onNavigateToDetail: (Int) -> Unit,
    onNavigateToAdd: () -> Unit,
    onNavigateToEdit: (Int) -> Unit = {},
    onNavigateToTrash: () -> Unit = {}
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val allActiveItems by viewModel.itemsWithPhotos.collectAsState()
    val filteredItems by viewModel.filteredItems.collectAsState()
    val periodSummary by viewModel.periodSalesSummary.collectAsState()
    val defaultSettings by viewModel.defaultSettings.collectAsState()
    val timeRange by viewModel.timeRange.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val statusFilter by viewModel.statusFilter.collectAsState()
    val listStoreFilters by viewModel.listStoreFilters.collectAsState()
    val searchScope by viewModel.searchScope.collectAsState()
    val sortOption by viewModel.sortOption.collectAsState()
    val isSelectionMode by viewModel.isSelectionMode.collectAsState()
    val selectedItemIds by viewModel.selectedItemIds.collectAsState()
    val trashCount by viewModel.trashCount.collectAsState()
    val syncStatusState by viewModel.syncStatusState.collectAsState()
    val isPcServerConnected by viewModel.isPcServerConnected.collectAsState()
    val unsyncedItemsCount by viewModel.unsyncedItemsCount.collectAsState()
    val pcServerUrl by viewModel.pcServerUrl.collectAsState()
    val lastSyncSuccessAt by viewModel.lastSyncSuccessAt.collectAsState()
    val claudeItemLabels by viewModel.claudeItemLabelSummaries.collectAsState()

    var showSortMenu by remember { mutableStateOf(false) }
    var showMergeDialog by remember { mutableStateOf(false) }
    var showBatchEditDialog by remember { mutableStateOf(false) }
    var showBatchTrashConfirmDialog by remember { mutableStateOf(false) }
    var showSyncStatusDialog by remember { mutableStateOf(false) }
    var quickActionItem by remember { mutableStateOf<ItemWithPhotos?>(null) }
    var duplicatingItemId by remember { mutableStateOf<Int?>(null) }

    // Batch A3: 画面内通知の受け皿（ゴミ箱移動の「元に戻す」導線）と、同期詳細ダイアログ内の再試行結果表示
    val snackbarHostState = remember { SnackbarHostState() }
    val snackbarScope = rememberCoroutineScope()
    var syncRetryMessage by remember { mutableStateOf<String?>(null) }
    var syncRetryIsError by remember { mutableStateOf(false) }

    // 表示件数リミット（デフォルト20件、10件ずつ追加可能。詳細/編集から戻った再コンポーズでは維持する）
    var displayLimit by rememberSaveable { mutableIntStateOf(20) }
    var lastFilterKey by rememberSaveable {
        mutableStateOf("$searchQuery|$statusFilter|${sortOption.name}|$listStoreFilters|${searchScope.name}")
    }

    // 検索語やフィルターが前回値から実際に変化した時のみ表示件数をリセット
    LaunchedEffect(searchQuery, statusFilter, sortOption, listStoreFilters, searchScope) {
        val currentKey = "$searchQuery|$statusFilter|${sortOption.name}|$listStoreFilters|${searchScope.name}"
        if (currentKey != lastFilterKey) {
            lastFilterKey = currentKey
            displayLimit = 20
        }
    }

    // フェーズ 6-9 (Build 14): 一覧への復帰時に Muse ラベル集約を現在時刻で再導出する (3 日窓の自然消滅への追随)
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) viewModel.refreshClaudeItemLabels()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val visibleItems = remember(filteredItems, displayLimit) {
        filteredItems.take(displayLimit)
    }

    val formatter = remember { NumberFormat.getCurrencyInstance(Locale.JAPAN) }

    // 長押しクイックアクションダイアログ
    quickActionItem?.let { itemWithPhotos ->
        ItemQuickActionDialog(
            itemWithPhotos = itemWithPhotos,
            onDismiss = { quickActionItem = null },
            onToggleStatus = {
                val newStatus = when (itemWithPhotos.item.status) {
                    "SOLD", "DRAFT", "DRAFT_DONE" -> "LISTED"
                    else -> "SOLD"
                }
                viewModel.updateItemStatus(itemWithPhotos.item, newStatus)
                Toast.makeText(context, "「${statusLabelOf(newStatus)}」に変更しました", Toast.LENGTH_SHORT).show()
            },
            onSelectStatus = { newStatus ->
                viewModel.updateItemStatus(itemWithPhotos.item, newStatus)
                Toast.makeText(context, "「${statusLabelOf(newStatus)}」に変更しました", Toast.LENGTH_SHORT).show()
            },
            // Phase 1b: 複数ストア出品中は成約ストア選択ダイアログを経由する
            defaultSettings = defaultSettings,
            onSelectStatusWithStore = { newStatus, soldStore ->
                viewModel.updateItemStatusWithStore(itemWithPhotos.item, newStatus, soldStore)
                Toast.makeText(context, "「${statusLabelOf(newStatus)}」に変更しました", Toast.LENGTH_SHORT).show()
            },
            onNavigateToEdit = {
                // サムネ長押し→編集選択時にダイレクトに商品編集画面へ遷移
                onNavigateToEdit(itemWithPhotos.item.id)
            },
            onDuplicate = {
                // 複製の非同期完了前にダイアログを開き直しても二重実行しないよう、呼び出し側で実行中 ID を保持する
                val srcId = itemWithPhotos.item.id
                if (duplicatingItemId != srcId) {
                    duplicatingItemId = srcId
                    viewModel.duplicateItemForRelist(srcId) { newId ->
                        duplicatingItemId = null
                        if (newId != null) {
                            Toast.makeText(context, "複製しました（下書き済み）", Toast.LENGTH_SHORT).show()
                            onNavigateToEdit(newId)
                        } else {
                            Toast.makeText(context, "複製できませんでした", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            },
            onCopyText = {
                viewModel.copyListingTemplate(context, itemWithPhotos)
            },
            onUnmerge = {
                quickActionItem = null
                viewModel.unmergeItem(itemWithPhotos.item.id) {
                    Toast.makeText(context, "まとめ買い出品を解除し、元の個別出品を復元しました", Toast.LENGTH_SHORT).show()
                }
            },
            onDelete = {
                quickActionItem = null
                val trashedItemId = itemWithPhotos.item.id
                viewModel.deleteItem(itemWithPhotos) {
                    // Batch A3: 完了通知に「元に戻す」導線を付ける（既存の復元をその場で呼ぶ）
                    snackbarScope.launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        val result = snackbarHostState.showSnackbar(
                            message = "ゴミ箱へ移動しました",
                            actionLabel = "元に戻す",
                            duration = SnackbarDuration.Long
                        )
                        if (result == SnackbarResult.ActionPerformed) {
                            viewModel.restoreFromTrash(trashedItemId)
                        }
                    }
                }
            }
        )
    }

    // 複数選択時の一括編集ダイアログ
    if (showBatchEditDialog && selectedItemIds.isNotEmpty()) {
        val selectedItems = allActiveItems.filter { selectedItemIds.contains(it.item.id) }
        if (selectedItems.isNotEmpty()) {
            BatchEditDialog(
                selectedItems = selectedItems,
                defaultSettings = defaultSettings,
                onDismiss = { showBatchEditDialog = false },
                onConfirm = { spec ->
                    showBatchEditDialog = false
                    viewModel.batchUpdateItems(selectedItems.map { it.item.id }, spec) { updatedCount ->
                        Toast.makeText(context, "${updatedCount}件を一括更新しました", Toast.LENGTH_SHORT).show()
                    }
                }
            )
        }
    }

    // 複数選択時の一括ゴミ箱移動確認ダイアログ
    if (showBatchTrashConfirmDialog && selectedItemIds.isNotEmpty()) {
        val selectedIdsList = selectedItemIds.toList()
        AlertDialog(
            onDismissRequest = { showBatchTrashConfirmDialog = false },
            icon = { Icon(imageVector = Icons.Default.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("選択した商品をゴミ箱へ移動") },
            text = { Text("選択中の ${selectedIdsList.size}件の商品をゴミ箱へ移動しますか？（30日間保持され、いつでも元に戻せます）") },
            confirmButton = {
                Button(
                    onClick = {
                        showBatchTrashConfirmDialog = false
                        viewModel.batchMoveToTrash(selectedIdsList) { movedCount ->
                            // Batch A3: 完了通知に「元に戻す」導線を付ける
                            snackbarScope.launch {
                                snackbarHostState.currentSnackbarData?.dismiss()
                                val result = snackbarHostState.showSnackbar(
                                    message = "${movedCount}件をゴミ箱へ移動しました",
                                    actionLabel = "元に戻す",
                                    duration = SnackbarDuration.Long
                                )
                                if (result == SnackbarResult.ActionPerformed) {
                                    viewModel.batchRestoreFromTrash(selectedIdsList)
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_batch_trash_button")
                ) {
                    Text("ゴミ箱へ移動")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchTrashConfirmDialog = false }) {
                    Text("キャンセル")
                }
            }
        )
    }

    // 複数選択時のまとめ買いダイアログ
    if (showMergeDialog && selectedItemIds.size >= 2) {
        val selectedItems = allActiveItems.filter { selectedItemIds.contains(it.item.id) }
        MergeItemsDialog(
            selectedItems = selectedItems,
            defaultSettings = defaultSettings,
            onDismiss = { showMergeDialog = false },
            onConfirm = { title, desc, price, shipping, feeRate, expense, itemIds ->
                viewModel.mergeSelectedItems(
                    mergedTitle = title,
                    mergedDescription = desc,
                    totalSoldPrice = price,
                    newShippingCost = shipping,
                    newFeeRatePercent = feeRate,
                    newExpenseCost = expense,
                    childItemIds = itemIds,
                    asStatus = "LISTED"
                ) { _ ->
                    showMergeDialog = false
                    Toast.makeText(context, "まとめ出品を作成しました！", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    if (showSyncStatusDialog) {
        SyncStatusDetailDialog(
            syncProgress = syncStatusState,
            isConnected = isPcServerConnected,
            serverUrl = pcServerUrl,
            unsyncedItemsCount = unsyncedItemsCount,
            lastSyncSuccessAt = lastSyncSuccessAt,
            retryMessage = syncRetryMessage,
            retryIsError = syncRetryIsError,
            onRetrySync = {
                syncRetryMessage = null
                viewModel.syncDeltaToPcServer { res ->
                    // Batch A3: ダイアログが開いたままの結果はダイアログ内に返す
                    syncRetryIsError = !res.isSuccess
                    syncRetryMessage = if (res.isSuccess) "同期完了 (${res.syncedItemsCount}件)" else "同期失敗: ${res.errorMessage ?: "エラー"}"
                }
            },
            onDismiss = { showSyncStatusDialog = false; syncRetryMessage = null }
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets(0),
        topBar = {
            // スリム化したTopAppBar + 同期ステータスバッジ
            Surface(
                color = MaterialTheme.colorScheme.primary,
                shadowElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (isSelectionMode) "選択中 (${selectedItemIds.size}件)" else "フリマ出品・売上管理",
                        fontWeight = FontWeight.Bold,
                        style = FurimaTheme.textRoles.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.weight(1f, fill = false)
                    )

                    if (isSelectionMode) {
                        val selectableIds = filteredItems
                            .asSequence()
                            .filter { it.item.status != "MERGED" && it.item.deletedAt == null }
                            .map { it.item.id }
                            .toList()
                        val allDisplayedSelected = selectableIds.isNotEmpty() && selectableIds.all { it in selectedItemIds }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = {
                                    if (allDisplayedSelected) viewModel.clearSelection()
                                    else viewModel.selectAllItems(selectableIds)
                                },
                                enabled = selectableIds.isNotEmpty(),
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onPrimary),
                                modifier = Modifier.testTag("select_all_visible_button")
                            ) {
                                Text(if (allDisplayedSelected) "全解除" else "全選択", fontWeight = FontWeight.Bold)
                            }
                            TextButton(
                                onClick = { viewModel.clearSelection() },
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onPrimary)
                            ) {
                                Text("完了", fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            HeaderSyncStatusBadge(
                                syncProgress = syncStatusState,
                                isConnected = isPcServerConnected,
                                unsyncedItemsCount = unsyncedItemsCount,
                                onClick = { syncRetryMessage = null; showSyncStatusDialog = true }
                            )

                            IconButton(
                                onClick = onNavigateToTrash,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("open_trash_button")
                            ) {
                                BadgedBox(
                                    badge = {
                                        if (trashCount > 0) {
                                            Badge(
                                                containerColor = MaterialTheme.colorScheme.error,
                                                contentColor = MaterialTheme.colorScheme.onError
                                            ) {
                                                Text(if (trashCount > 99) "99+" else trashCount.toString())
                                            }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = "ゴミ箱を開く",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        floatingActionButton = {
            if (!isSelectionMode) {
                FloatingActionButton(
                    onClick = onNavigateToAdd,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.testTag("add_item_fab")
                ) {
                    Icon(imageVector = Icons.Default.Add, contentDescription = "新規追加")
                }
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            // ① スリム化された上部サマリーバー
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 期間トグル [ 今週 | 今月 | 全期間 ] (先月/今年/去年/任意期間は売上分析画面で選択)
                    // 狭幅・大きいフォントでも右側集計を圧迫しないよう横スクロール可にする (レビュー是正)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .horizontalScroll(rememberScrollState())
                            .selectableGroup()
                    ) {
                        val quickRanges = listOf(TimeRange.THIS_WEEK, TimeRange.THIS_MONTH, TimeRange.ALL_TIME)
                        val displayedRanges = if (timeRange in quickRanges) quickRanges else quickRanges + timeRange
                        displayedRanges.forEach { range ->
                            val isSelected = timeRange == range
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clickable(role = Role.RadioButton) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        viewModel.setTimeRange(range)
                                    }
                                    // Batch A2: 選択状態を色だけでなく semantics でも表す
                                    .semantics { selected = isSelected },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent)
                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = range.label,
                                        style = FurimaTheme.textRoles.caption,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    // 1行集計（売上と純利益）
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.End,
                        modifier = Modifier.weight(1f, fill = false).padding(start = 8.dp)
                    ) {
                        Text(
                            text = "売上: ${formatter.format(periodSummary.totalSales)}",
                            style = FurimaTheme.textRoles.caption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Text(
                            text = " | 利益: ",
                            style = FurimaTheme.textRoles.caption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        Text(
                            text = formatter.format(periodSummary.totalProfit),
                            style = FurimaTheme.textRoles.bodySmall,
                            fontWeight = FontWeight.Bold,
                            // 赤字は売上分析画面・PC と揃えてエラー色にする (レビュー是正)
                            color = if (periodSummary.totalProfit < 0) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // ② 検索バー & ソートメニュー & 表示切り替え
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { viewModel.setSearchQuery(it) },
                    placeholder = {
                        Text(
                            when (searchScope) {
                                SearchScope.TITLE -> "タイトルを検索 (スペースでAND, OR)"
                                SearchScope.DESCRIPTION -> "本文を検索 (スペースでAND, OR)"
                                SearchScope.ALL -> "検索 (スペースでAND, OR, \"完全一致\")"
                            },
                            style = FurimaTheme.textRoles.bodySmall
                        )
                    },
                    textStyle = LocalTextStyle.current.merge(FurimaTheme.textRoles.bodySmall),
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                Icon(Icons.Default.Clear, contentDescription = "クリア", modifier = Modifier.size(14.dp))
                            }
                        }
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("search_input")
                )

                Spacer(modifier = Modifier.width(4.dp))

                // まとめ買い選択ボタントグル
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        viewModel.toggleSelectionMode()
                    },
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = if (isSelectionMode) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                    ),
                    modifier = Modifier
                        // Batch A2: .size(38.dp) を外し、標準 IconButton のタップ領域（48dp）に委ねる。
                        // 選択時の背景は containerColor で塗る（外側 background だと 48dp に膨らみリップルとずれるため）
                        .semantics { selected = isSelectionMode }
                        .testTag("search_merge_toggle")
                ) {
                    Icon(
                        imageVector = Icons.Default.MergeType,
                        contentDescription = "まとめ買い選択切替",
                        tint = if (isSelectionMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }

                // ソートボタンドロップダウン
                Box {
                    IconButton(
                        onClick = { showSortMenu = true },
                        modifier = Modifier // Batch A2: .size(38.dp) を外し、標準 IconButton のタップ領域（48dp）に委ねる
                    ) {
                        Icon(
                            imageVector = Icons.Default.Sort,
                            contentDescription = "ソート",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    DropdownMenu(
                        expanded = showSortMenu,
                        onDismissRequest = { showSortMenu = false }
                    ) {
                        SortOption.values().forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = option.label,
                                        fontWeight = if (sortOption == option) FontWeight.Bold else FontWeight.Normal,
                                        color = if (sortOption == option) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        style = FurimaTheme.textRoles.body
                                    )
                                },
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewModel.setSortOption(option)
                                    showSortMenu = false
                                }
                            )
                        }
                    }
                }
            }

            // ③ 絞り込みドロップダウン (ストア複数選択 / ステータス / 検索範囲)
            // ストア分離ステップ3: 状態連動マッチング (SHIPPING/SOLD は成約ストア、
            // DRAFT/LISTED は出品ストア基準) は ViewModel 側フィルタで適用する。
            val unknownListStoreIds = remember(allActiveItems, defaultSettings.stores, listStoreFilters) {
                ItemFilterSorter.unknownStoreIdsInItems(
                    items = allActiveItems,
                    registeredStoreIds = defaultSettings.stores.map { it.id }.toSet(),
                    selectedStoreSet = listStoreFilters,
                    includeListed = true
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StoreMultiSelectDropdown(
                    stores = defaultSettings.stores,
                    unknownStoreIds = unknownListStoreIds,
                    selectedStoreIds = listStoreFilters,
                    onSelectionChange = { viewModel.setListStoreFilters(it) },
                    resolveStoreName = { storeId -> defaultSettings.resolveStoreName(storeId) },
                    testTag = "list_store_filter_dropdown",
                    modifier = Modifier.weight(1.1f)
                )
                SingleSelectDropdown(
                    options = listOf(
                        DropdownOption("ALL", "すべて"),
                        DropdownOption("DRAFT", "下書き"),
                        DropdownOption("LISTED", "出品中"),
                        DropdownOption("SHIPPING", "発送準備中"),
                        DropdownOption("SOLD", "売却済")
                    ),
                    selectedValue = statusFilter,
                    onSelect = { status ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.setStatusFilter(status)
                    },
                    testTag = "list_status_filter_dropdown",
                    modifier = Modifier.weight(1f)
                )
                SingleSelectDropdown(
                    options = SearchScope.values().map { DropdownOption(it.name, it.label) },
                    selectedValue = searchScope.name,
                    onSelect = { scopeName ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.setSearchScope(SearchScope.valueOf(scopeName))
                    },
                    testTag = "list_search_scope_dropdown",
                    modifier = Modifier.weight(0.9f)
                )
                Text(
                    text = "${visibleItems.size} / ${filteredItems.size}件",
                    style = FurimaTheme.textRoles.caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    maxLines = 1
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            // ④ 一覧表示（コンパクトな2列グリッド ＆ 折りたたみボタン）
            if (filteredItems.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("該当する商品がありません", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Box(modifier = Modifier.weight(1f)) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        contentPadding = PaddingValues(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(visibleItems, key = { it.item.id }) { itemWithPhotos ->
                            val isSelected = selectedItemIds.contains(itemWithPhotos.item.id)
                            CompactItemCard(
                                itemWithPhotos = itemWithPhotos,
                                claudeLabel = claudeItemLabels[itemWithPhotos.item.id],
                                defaultFeePercent = defaultSettings.defaultFeeRatePercent,
                                defaultShipping = defaultSettings.defaultShippingCost,
                                defaultExpense = defaultSettings.defaultExpenseCost,
                                isSelectionMode = isSelectionMode,
                                isSelected = isSelected,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    if (isSelectionMode) {
                                        if (itemWithPhotos.item.status != "MERGED" && itemWithPhotos.item.deletedAt == null) {
                                            viewModel.toggleItemSelection(itemWithPhotos.item.id)
                                        }
                                    } else {
                                        onNavigateToDetail(itemWithPhotos.item.id)
                                    }
                                },
                                onLongClick = {
                                    if (!isSelectionMode) {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        quickActionItem = itemWithPhotos
                                    }
                                }
                            )
                        }

                        // 表示件数が全件未満の場合の「さらに10件表示」ボタン
                        if (filteredItems.size > displayLimit) {
                            item(span = { GridItemSpan(2) }) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = { displayLimit += 10 },
                                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer),
                                            shape = RoundedCornerShape(20.dp)
                                        ) {
                                            Icon(Icons.Default.ExpandMore, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("さらに10件表示 (${displayLimit}/${filteredItems.size}件)", style = FurimaTheme.textRoles.bodySmall, fontWeight = FontWeight.SemiBold)
                                        }

                                        OutlinedButton(
                                            onClick = { displayLimit = filteredItems.size },
                                            shape = RoundedCornerShape(20.dp)
                                        ) {
                                            Text("全件表示", style = FurimaTheme.textRoles.bodySmall)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 複数選択時の下部一括操作アクションバー (1件以上で一括編集・ゴミ箱／2件以上かつ未売却でまとめ)
                    if (isSelectionMode && selectedItemIds.isNotEmpty()) {
                        val selectedItemsList = allActiveItems.filter { selectedItemIds.contains(it.item.id) }
                        val selectedSubItemCount = selectedItemsList.sumOf { if (it.item.mergedChildCount > 0) it.item.mergedChildCount else 1 }
                        val canMerge = selectedItemsList.size >= 2 && selectedItemsList.all {
                            it.item.status == "LISTED" || it.item.status == "DRAFT" || it.item.status == "DRAFT_DONE"
                        }
                        Surface(
                            shadowElevation = 8.dp,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomCenter)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${selectedItemsList.size}件 (${selectedSubItemCount}点) 選択中",
                                        fontWeight = FontWeight.Bold,
                                        style = FurimaTheme.textRoles.body,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    if (selectedItemsList.size >= 2 && !canMerge) {
                                        Text(
                                            text = "※売却済・発送準備中を含むためまとめ不可",
                                            style = FurimaTheme.textRoles.caption,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Button(
                                        onClick = { showBatchEditDialog = true },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("batch_edit_action_button")
                                    ) {
                                        Icon(imageVector = Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("一括編集", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.bodySmall, maxLines = 1)
                                    }
                                    Button(
                                        onClick = { showBatchTrashConfirmDialog = true },
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("batch_trash_action_button")
                                    ) {
                                        Icon(imageVector = Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("ゴミ箱へ", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.bodySmall, maxLines = 1)
                                    }
                                    Button(
                                        onClick = { showMergeDialog = true },
                                        enabled = canMerge,
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("merge_action_button")
                                    ) {
                                        Icon(imageVector = Icons.Default.MergeType, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("まとめる", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.bodySmall, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
