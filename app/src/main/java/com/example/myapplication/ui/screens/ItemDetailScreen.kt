package com.example.myapplication.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.example.myapplication.data.local.ItemWithPhotos
import com.example.myapplication.data.local.isSoldFamilyStatus
import com.example.myapplication.data.local.mergedChildStatusLabelOf
import com.example.myapplication.data.local.statusLabelOf
import com.example.myapplication.ui.FleaMarketViewModel
import com.example.myapplication.ui.theme.FurimaTheme
import com.example.myapplication.data.server.ClaudeJobDto
import com.example.myapplication.ui.components.ClaudeJobCancelDialog
import com.example.myapplication.ui.components.ListingValidationBanner
import com.example.myapplication.ui.components.PhotoPreviewDialog
import com.example.myapplication.ui.components.evaluateListingWarnings
import com.example.myapplication.ui.components.toPreviewPhotoItem
import java.io.File
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemDetailScreen(
    itemId: Int,
    viewModel: FleaMarketViewModel,
    onNavigateToEdit: (Int) -> Unit,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val defaultSettings by viewModel.defaultSettings.collectAsState()
    val isPcServerConnected by viewModel.isPcServerConnected.collectAsState()

    val allItemsForDetail by viewModel.itemsWithPhotos.collectAsState()
    var fallbackItemWithPhotos by remember(itemId) { mutableStateOf<ItemWithPhotos?>(null) }
    val itemWithPhotos = remember(allItemsForDetail, fallbackItemWithPhotos, itemId) {
        allItemsForDetail.firstOrNull { it.item.id == itemId } ?: fallbackItemWithPhotos
    }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var isDuplicating by remember(itemId) { mutableStateOf(false) }
    var showGallerySelectDialog by remember { mutableStateOf(false) }
    var showPcOriginalConfirmDialog by remember { mutableStateOf(false) }
    var selectedPhotoIdsForGallery by remember(itemId) { mutableStateOf<Set<Int>>(emptySet()) }
    var isExportingGallery by remember { mutableStateOf(false) }
    var previewStartIndex by remember { mutableStateOf<Int?>(null) }

    val formatter = NumberFormat.getCurrencyInstance(Locale.JAPAN)
    val dateFormat = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.JAPAN)

    LaunchedEffect(itemId, isPcServerConnected) {
        val loaded = viewModel.getItemById(itemId)
        fallbackItemWithPhotos = loaded
        if (loaded != null && isPcServerConnected) {
            val repaired = viewModel.repairItemPhotosIfNeeded(itemId)
            if (repaired) {
                fallbackItemWithPhotos = viewModel.getItemById(itemId)
            }
        }
    }

    if (itemWithPhotos == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("読み込み中...")
        }
        return
    }

    val currentItem = itemWithPhotos!!.item
    val photos = itemWithPhotos!!.photos

    // フェーズ 6-10 (§37.4): ラベルチップ / プレビューからの取消対象 (ジョブと、その写真の md5)
    var claudeCancelTarget by remember { mutableStateOf<Pair<ClaudeJobDto, String>?>(null) }

    // フェーズ 6-5 (是正 Build 8): 加工ラベル表示のためのジョブ状態購読と閲覧セッション開始
    val detailClaudeJobs by viewModel.claudeJobsForLabels.collectAsState()
    val detailClaudeSeenAt by viewModel.claudeLabelSeenAt.collectAsState()
    val detailVisitSnapshot by viewModel.labelVisitSnapshot.collectAsState()
    val detailBundleUuids by viewModel.labelBundleUuids.collectAsState()
    LaunchedEffect(currentItem.syncUuid) {
        if (currentItem.syncUuid.isNotBlank()) viewModel.beginLabelVisit(currentItem.id, currentItem.syncUuid)
    }

    // フェーズ 6-4: まとめ子商品の表示名は親のステータスから決める
    val parentStatusForDetail = currentItem.mergedParentId?.let { pid ->
        allItemsForDetail.firstOrNull { it.item.id == pid }?.item?.status
    }

    val effectiveFeePercent = currentItem.getEffectiveFeeRatePercent(defaultSettings)
    val effectiveShipping = currentItem.getEffectiveShippingCost(defaultSettings)
    val effectiveExpense = currentItem.getEffectiveExpenseCost(defaultSettings)
    // Phase 1b: 実績手数料があればそれを表示する (利益計算 getCalculatedProfit と一致させる)
    val calculatedFee = currentItem.getEffectiveFeeCost(defaultSettings)
    val calculatedProfit = currentItem.getCalculatedProfit(defaultSettings)

    val startIdx = previewStartIndex
    if (startIdx != null && photos.isNotEmpty()) {
        val previewPhotos by produceState(initialValue = emptyList(), photos) {
            value = withContext(Dispatchers.IO) { photos.map { it.toPreviewPhotoItem() } }
        }
        if (previewPhotos.isNotEmpty()) PhotoPreviewDialog(
            photos = previewPhotos,
            initialIndex = startIdx,
            isPcServerConnected = isPcServerConnected,
            onFindCachedOriginal = { hash -> viewModel.findCachedOriginalPhotoFile(hash) },
            onFetchOriginal = { hash -> viewModel.fetchOriginalPhotoCacheFile(hash) },
            confirmBeforeDelete = true,
            onDeletePhoto = { deleteIdx ->
                val targetPhoto = photos.getOrNull(deleteIdx) ?: return@PhotoPreviewDialog
                viewModel.removePhotoFromItem(currentItem.id, targetPhoto.id) { removed ->
                    if (removed) {
                        scope.launch {
                            val refreshed = viewModel.getItemById(currentItem.id)
                            fallbackItemWithPhotos = refreshed
                            if (refreshed == null || refreshed.photos.isEmpty()) {
                                previewStartIndex = null
                            }
                            Toast.makeText(context, "写真を削除しました", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            },
            onResolvePhotoLabel = { hash ->
                viewModel.claudePhotoLabelKey(currentItem.syncUuid, detailBundleUuids, hash, detailClaudeJobs, detailClaudeSeenAt, detailVisitSnapshot)
            },
            onResolveLabelSourceJob = { hash ->
                viewModel.claudePhotoLabelSourceJob(currentItem.syncUuid, detailBundleUuids, hash, detailClaudeJobs)
            },
            onCancelLabelJob = { job, hash -> claudeCancelTarget = job to hash },
            onDismiss = { previewStartIndex = null }
        )
    }

    // フェーズ 6-10 (§37.4): ジョブ取消ダイアログ (グリッドのチップ / プレビュー共通)
    claudeCancelTarget?.let { (job, md5) ->
        ClaudeJobCancelDialog(
            job = job,
            onConfirm = {
                claudeCancelTarget = null
                viewModel.cancelClaudeJobFromLabel(currentItem.syncUuid, detailBundleUuids, md5, job.jobId)
            },
            onDismiss = { claudeCancelTarget = null }
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("ゴミ箱へ移動", style = FurimaTheme.textRoles.title) },
            text = { Text("「${currentItem.title}」をゴミ箱へ移動しますか？（ゴミ箱内で30日間保管され、いつでも元に戻せます）") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteItem(itemWithPhotos!!) {
                            showDeleteDialog = false
                            Toast.makeText(context, "ゴミ箱へ移動しました", Toast.LENGTH_SHORT).show()
                            onNavigateBack()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_delete_button")
                ) {
                    Text("ゴミ箱へ移動")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("キャンセル")
                }
            }
        )
    }

    val runGalleryExport: (Boolean) -> Unit = { fetchOriginalsFromPc ->
        val selectedPhotos = photos.filter { it.id in selectedPhotoIdsForGallery }
        if (selectedPhotos.isNotEmpty() && !isExportingGallery) {
            isExportingGallery = true
            viewModel.exportSelectedPhotosToGallery(
                itemTitle = currentItem.title,
                selectedPhotos = selectedPhotos,
                fetchOriginalsFromPc = fetchOriginalsFromPc
            ) { result ->
                isExportingGallery = false
                val msg = buildString {
                    append("写真 ${result.savedCount}枚を「Pictures/FleaMarket」に保存しました")
                    if (result.fetchedFromServerCount > 0) {
                        append("\n（うちPCから高画質原本を ${result.fetchedFromServerCount}枚取得）")
                    }
                    if (result.usedThumbnailOnlyCount > 0) {
                        append("\n（※原本なし ${result.usedThumbnailOnlyCount}枚は端末内サムネイルを保存）")
                    }
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    if (showGallerySelectDialog) {
        AlertDialog(
            onDismissRequest = { showGallerySelectDialog = false },
            title = { Text("ギャラリーに保存する写真を選択", style = FurimaTheme.textRoles.title) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "選択中: ${selectedPhotoIdsForGallery.size} / ${photos.size}枚",
                            style = FurimaTheme.textRoles.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(
                                onClick = { selectedPhotoIdsForGallery = photos.map { it.id }.toSet() },
                                modifier = Modifier.testTag("gallery_select_all_button")
                            ) {
                                Text("全選択", style = FurimaTheme.textRoles.bodySmall)
                            }
                            TextButton(
                                onClick = { selectedPhotoIdsForGallery = emptySet() },
                                modifier = Modifier.testTag("gallery_clear_all_button")
                            ) {
                                Text("解除", style = FurimaTheme.textRoles.bodySmall)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(240.dp)
                    ) {
                        items(photos, key = { it.id }) { photo ->
                            val isSelected = photo.id in selectedPhotoIdsForGallery
                            Box(
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(
                                        width = if (isSelected) 3.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable {
                                        selectedPhotoIdsForGallery = if (isSelected) {
                                            selectedPhotoIdsForGallery - photo.id
                                        } else {
                                            selectedPhotoIdsForGallery + photo.id
                                        }
                                    }
                                    .testTag("gallery_photo_choice_${photo.id}")
                            ) {
                                AsyncImage(
                                    model = remember(photo.displayFile) {
                                        ImageRequest.Builder(context)
                                            .data(photo.displayFile)
                                            .size(480)
                                            .precision(Precision.INEXACT)
                                            .build()
                                    },
                                    contentDescription = "ギャラリー保存候補写真 ${photo.displayOrder + 1}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isSelected) MaterialTheme.colorScheme.primary
                                            else Color.Black.copy(alpha = 0.45f)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "選択済み",
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = selectedPhotoIdsForGallery.isNotEmpty(),
                    onClick = {
                        showGallerySelectDialog = false
                        val selectedList = photos.filter { it.id in selectedPhotoIdsForGallery }
                        scope.launch {
                            val needsServerFetch = withContext(Dispatchers.IO) {
                                selectedList.any {
                                    it.isOriginalDeleted || !File(it.filePath).exists() ||
                                        it.filePath.equals(it.thumbnailPath, ignoreCase = true)
                                }
                            }
                            if (isPcServerConnected && needsServerFetch) {
                                showPcOriginalConfirmDialog = true
                            } else {
                                runGalleryExport(false)
                            }
                        }
                    },
                    modifier = Modifier.testTag("gallery_select_confirm_button")
                ) {
                    Text(if (isPcServerConnected) "次へ (${selectedPhotoIdsForGallery.size}枚)" else "端末内から保存 (${selectedPhotoIdsForGallery.size}枚)")
                }
            },
            dismissButton = {
                TextButton(onClick = { showGallerySelectDialog = false }) {
                    Text("キャンセル")
                }
            }
        )
    }

    if (showPcOriginalConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showPcOriginalConfirmDialog = false },
            title = { Text("PCから高画質原本を取得しますか？", style = FurimaTheme.textRoles.title) },
            text = {
                Text(
                    "PCサーバーに接続中です。選択した写真について、PC側に保存されているオリジナル高画質画像を取得してギャラリーへ保存しますか？\n（取得した画像はアプリ内ストレージを消費せず直接ギャラリーに書き出されます）"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPcOriginalConfirmDialog = false
                        runGalleryExport(true)
                    },
                    modifier = Modifier.testTag("fetch_pc_originals_button")
                ) {
                    Text("PCから高画質を取得して保存")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            showPcOriginalConfirmDialog = false
                            runGalleryExport(false)
                        },
                        modifier = Modifier.testTag("use_local_photos_button")
                    ) {
                        Text("端末内のみで保存")
                    }
                    TextButton(onClick = { showPcOriginalConfirmDialog = false }) {
                        Text("キャンセル")
                    }
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(currentItem.title, style = FurimaTheme.textRoles.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { onNavigateToEdit(currentItem.id) },
                        modifier = Modifier.testTag("edit_item_button")
                    ) {
                        Icon(imageVector = Icons.Default.Edit, contentDescription = "編集")
                    }
                    IconButton(
                        onClick = { showDeleteDialog = true },
                        modifier = Modifier.testTag("delete_item_button")
                    ) {
                        Icon(imageVector = Icons.Default.Delete, contentDescription = "削除", tint = MaterialTheme.colorScheme.error)
                    }
                }
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // ステータス & PC送信済みバッジ
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SuggestionChip(
                        onClick = {},
                        label = {
                            Text(
                                when (currentItem.status) {
                                    "MERGED" -> mergedChildStatusLabelOf(parentStatusForDetail ?: "LISTED")
                                    else -> statusLabelOf(currentItem.status)
                                }
                            )
                        },
                        colors = SuggestionChipDefaults.suggestionChipColors(
                            containerColor = when (currentItem.status) {
                                "SOLD", "SHIPPING", "MERGED" -> MaterialTheme.colorScheme.tertiaryContainer
                                "DRAFT", "DRAFT_DONE" -> MaterialTheme.colorScheme.surfaceVariant
                                else -> MaterialTheme.colorScheme.primaryContainer
                            }
                        )
                    )

                    if (currentItem.isShared) {
                        SuggestionChip(
                            onClick = {},
                            label = { Text("PC送信済") },
                            icon = { Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            colors = SuggestionChipDefaults.suggestionChipColors(
                                containerColor = FurimaTheme.semanticColors.badgeSuccessBg,
                                labelColor = FurimaTheme.semanticColors.badgeSuccessFg
                            )
                        )
                    }
                }

                Text(
                    text = "登録: ${dateFormat.format(Date(currentItem.createdAt))}",
                    style = FurimaTheme.textRoles.caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // メインアクション：他アプリでZIP共有 (LocalSend / QuickShare 等)
            Button(
                onClick = {
                    viewModel.shareItemWithZip(context, itemWithPhotos!!)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("share_photos_button")
            ) {
                Icon(imageVector = Icons.Default.FolderZip, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("他アプリでZIP共有 (LocalSend / QuickShare等)", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
            }

            // もう一度出品する (商品複製): まとめ商品・まとめの子・ゴミ箱内以外で表示。複製後は新しい商品の編集画面へ
            if (currentItem.mergedChildCount == 0 && currentItem.bundleLevel == 0 &&
                currentItem.mergedParentId == null && currentItem.status != "MERGED" && currentItem.deletedAt == null
            ) {
                Spacer(modifier = Modifier.height(8.dp))

                OutlinedButton(
                    enabled = !isDuplicating,
                    onClick = {
                        isDuplicating = true
                        viewModel.duplicateItemForRelist(currentItem.id) { newId ->
                            if (newId != null) {
                                Toast.makeText(context, "複製しました（下書き済み）", Toast.LENGTH_SHORT).show()
                                onNavigateToEdit(newId)
                                isDuplicating = false
                            } else {
                                isDuplicating = false
                                Toast.makeText(context, "複製できませんでした", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("duplicate_relist_button")
                ) {
                    Icon(imageVector = Icons.Default.RestartAlt, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("もう一度出品する（複製して下書きを作成）", style = FurimaTheme.textRoles.body, fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // サブアクション：ギャラリー保存 & 出品文コピー
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    enabled = !isExportingGallery,
                    onClick = {
                        if (photos.isNotEmpty()) {
                            selectedPhotoIdsForGallery = photos.map { it.id }.toSet()
                            showGallerySelectDialog = true
                        } else {
                            Toast.makeText(context, "保存対象の写真がありません", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("export_to_gallery_button")
                ) {
                    Icon(imageVector = Icons.Default.PhotoLibrary, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        if (isExportingGallery) "保存中..." else "ギャラリーに保存",
                        style = FurimaTheme.textRoles.caption,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                OutlinedButton(
                    onClick = {
                        viewModel.copyListingTemplate(context, itemWithPhotos!!)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("copy_listing_text_button")
                ) {
                    Icon(imageVector = Icons.Default.ContentCopy, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("出品文をコピー", style = FurimaTheme.textRoles.caption, fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // まとめ買い同梱情報（親商品の場合）
            if (currentItem.mergedChildCount > 0 && currentItem.mergedChildTitles.isNotBlank()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "🎁 まとめ買い同梱商品 (${currentItem.mergedChildCount}点)",
                            fontWeight = FontWeight.Bold,
                            style = FurimaTheme.textRoles.body,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = currentItem.mergedChildTitles,
                            style = FurimaTheme.textRoles.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }

            // 商品説明文カード（ある場合）
            if (currentItem.description.isNotBlank()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("📝 商品説明文", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = currentItem.description,
                            style = FurimaTheme.textRoles.body
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }

            val detailWarnings = evaluateListingWarnings(
                title = currentItem.title,
                description = currentItem.description,
                photoCount = photos.size,
                price = currentItem.price,
                estimatedProfit = calculatedProfit,
                status = currentItem.status
            )
            if (detailWarnings.isNotEmpty()) {
                ListingValidationBanner(warnings = detailWarnings)
                Spacer(modifier = Modifier.height(14.dp))
            }

            // 売上・利益サマリーカード
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("出品設定価格:", color = MaterialTheme.colorScheme.onSurfaceVariant, style = FurimaTheme.textRoles.bodySmall)
                        Text(formatter.format(currentItem.price), fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.metric)
                    }
                    // Phase 1b: 出品ストア (設定時のみ)
                    if (currentItem.listedStoreList().isNotEmpty()) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("出品ストア:", color = MaterialTheme.colorScheme.onSurfaceVariant, style = FurimaTheme.textRoles.bodySmall)
                            Text(
                                text = currentItem.listedStoreList()
                                    .joinToString("、") { defaultSettings.resolveStoreName(it) },
                                style = FurimaTheme.textRoles.bodySmall,
                                textAlign = TextAlign.End,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 12.dp)
                                    .testTag("detail_listed_stores")
                            )
                        }
                    }
                    if (isSoldFamilyStatus(currentItem.status)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("実際の売却価格:", color = MaterialTheme.colorScheme.onSurfaceVariant, style = FurimaTheme.textRoles.bodySmall)
                            Text(formatter.format(currentItem.soldPrice), fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.metric)
                        }
                        if (currentItem.soldAt != null) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("売却成立日時:", color = MaterialTheme.colorScheme.onSurfaceVariant, style = FurimaTheme.textRoles.bodySmall)
                                Text(dateFormat.format(Date(currentItem.soldAt)), style = FurimaTheme.textRoles.bodySmall)
                            }
                        }
                        // Phase 1b: 成約ストア・外部ID (設定時のみ)
                        if (currentItem.soldStore.isNotBlank()) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("成約ストア:", color = MaterialTheme.colorScheme.onSurfaceVariant, style = FurimaTheme.textRoles.bodySmall)
                                Text(
                                    text = defaultSettings.resolveStoreName(currentItem.soldStore),
                                    style = FurimaTheme.textRoles.bodySmall,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(start = 12.dp)
                                        .testTag("detail_sold_store")
                                )
                            }
                        }
                        val storeIdEntries = currentItem.externalOrderIdMap().entries.sortedBy { it.key }
                        if (storeIdEntries.isNotEmpty()) {
                            storeIdEntries.forEachIndexed { idx, entry ->
                                val storeName = defaultSettings.resolveStoreName(entry.key).ifBlank { entry.key }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("商品ID ($storeName):", color = MaterialTheme.colorScheme.onSurfaceVariant, style = FurimaTheme.textRoles.bodySmall)
                                    Text(
                                        text = entry.value,
                                        style = FurimaTheme.textRoles.bodySmall,
                                        textAlign = TextAlign.End,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(start = 12.dp)
                                            .testTag(if (idx == 0) "detail_external_order_id" else "detail_external_order_id_${entry.key}")
                                    )
                                }
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        // Phase 1b: 実績手数料が設定されていれば「実績」と明示する
                        Text(
                            if (currentItem.actualFeeCost != null) "販売手数料 (実績):" else "販売手数料 (${effectiveFeePercent}%):",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = FurimaTheme.textRoles.bodySmall
                        )
                        Text(
                            formatter.format(calculatedFee),
                            style = FurimaTheme.textRoles.metric,
                            modifier = if (currentItem.actualFeeCost != null) {
                                Modifier.testTag("detail_actual_fee")
                            } else {
                                Modifier
                            }
                        )
                    }
                    // Phase 1b: 仕入れ原価 (> 0 のときのみ)
                    if (currentItem.costPrice > 0) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("仕入れ原価:", color = MaterialTheme.colorScheme.onSurfaceVariant, style = FurimaTheme.textRoles.bodySmall)
                            Text(
                                formatter.format(currentItem.costPrice),
                                style = FurimaTheme.textRoles.metric,
                                modifier = Modifier.testTag("detail_cost_price")
                            )
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("送料:", color = MaterialTheme.colorScheme.onSurfaceVariant, style = FurimaTheme.textRoles.bodySmall)
                        Text(formatter.format(effectiveShipping), style = FurimaTheme.textRoles.metric)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("梱包材・経費:", color = MaterialTheme.colorScheme.onSurfaceVariant, style = FurimaTheme.textRoles.bodySmall)
                        Text(formatter.format(effectiveExpense), style = FurimaTheme.textRoles.metric)
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider()
                    Spacer(modifier = Modifier.height(10.dp))

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("想定/確定純利益:", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
                        Text(
                            formatter.format(calculatedProfit),
                            fontWeight = FontWeight.Bold,
                            style = FurimaTheme.textRoles.title,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "🖼 写真リスト (${photos.size}枚)",
                style = FurimaTheme.textRoles.title,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))

            if (photos.isEmpty()) {
                Text("写真がありません", color = MaterialTheme.colorScheme.onSurfaceVariant, style = FurimaTheme.textRoles.body)
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                ) {
                    itemsIndexed(photos, key = { _, photo -> photo.id }) { index, photo ->
                        val displayFile = photo.displayFile
                        Box(
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .clickable { previewStartIndex = index }
                                .testTag("detail_photo_${photo.id}")
                        ) {
                            AsyncImage(
                                model = remember(displayFile) {
                                    ImageRequest.Builder(context)
                                        .data(displayFile)
                                        .size(480)
                                        .precision(Precision.INEXACT)
                                        .build()
                                },
                                contentDescription = "商品写真 ${index + 1}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            // フェーズ 6-5 是正: 詳細画面でも加工ラベルチップを表示する (§33.2)
                            val claudeLabelKey = photo.md5Hash.takeIf { it.isNotBlank() }?.let { md5 ->
                                viewModel.claudePhotoLabelKey(
                                    currentItem.syncUuid,
                                    detailBundleUuids,
                                    md5,
                                    detailClaudeJobs,
                                    detailClaudeSeenAt,
                                    detailVisitSnapshot
                                )
                            }
                            if (claudeLabelKey != null) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(3.dp)
                                        .background(claudeLabelColor(claudeLabelKey), RoundedCornerShape(4.dp))
                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = claudeLabelText(claudeLabelKey),
                                        color = if (claudeLabelKey == "approval") Color.Black else Color.White,
                                        style = FurimaTheme.textRoles.badge,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            // フェーズ 6-10 (§37.4 / §40.3): アクティブなラベルのチップには余白つきのタップ領域を重ね、源泉ジョブの取消ダイアログを開く
                            if (claudeLabelKey == "processing" || claudeLabelKey == "approval" || claudeLabelKey == "startwait" || claudeLabelKey == "waiting") {
                                val claudeSourceJob = photo.md5Hash.takeIf { it.isNotBlank() }?.let { md5 ->
                                    viewModel.claudePhotoLabelSourceJob(currentItem.syncUuid, detailBundleUuids, md5, detailClaudeJobs)
                                }
                                if (claudeSourceJob != null) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .size(width = 56.dp, height = 48.dp)
                                            .clickable(role = Role.Button, onClickLabel = "加工を取り消す") { claudeCancelTarget = claudeSourceJob to photo.md5Hash }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
