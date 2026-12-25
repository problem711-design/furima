package com.example.myapplication.ui.screens

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.example.myapplication.data.PhotoStorageManager
import com.example.myapplication.data.local.ItemEntity
import com.example.myapplication.data.local.isSoldFamilyStatus
import com.example.myapplication.data.local.PhotoEntity
import com.example.myapplication.ui.FleaMarketViewModel
import com.example.myapplication.ui.theme.FurimaTheme
import com.example.myapplication.data.server.ClaudeJobDto
import com.example.myapplication.ui.components.CameraXCaptureDialog
import com.example.myapplication.ui.components.ClaudeJobCancelDialog
import com.example.myapplication.ui.components.ClaudeSendDialog
import com.example.myapplication.ui.components.ListingValidationBanner
import com.example.myapplication.ui.components.evaluateListingWarnings
import com.example.myapplication.data.local.ExternalOrderIdsCodec
import com.example.myapplication.ui.components.ListedStoresFilterChips
import com.example.myapplication.ui.components.PhotoPreviewDialog
import com.example.myapplication.ui.components.SoldDatePickerDialog
import com.example.myapplication.ui.components.SoldStoreFilterChips
import com.example.myapplication.ui.components.effectiveStoreIdOrEmpty
import com.example.myapplication.ui.components.PreviewPhotoItem
import com.example.myapplication.ui.components.toPreviewPhotoItem
import java.io.File
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun ItemEditScreen(
    itemId: Int,
    viewModel: FleaMarketViewModel,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val defaultSettings by viewModel.defaultSettings.collectAsState()
    val isPcServerConnected by viewModel.isPcServerConnected.collectAsState()
    val lastSyncSuccessAt by viewModel.lastSyncSuccessAt.collectAsState()
    // フェーズ 6-2 (6-2-7): 編集画面の承認待ちの帯表示用
    val pendingClaudeApprovals by viewModel.pendingClaudeApprovals.collectAsState()

    var titleFieldValue by rememberSaveable(itemId, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(""))
    }
    var descriptionFieldValue by rememberSaveable(itemId, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(""))
    }
    val title = titleFieldValue.text
    val description = descriptionFieldValue.text
    var priceText by rememberSaveable(itemId) { mutableStateOf("") }
    var soldPriceText by rememberSaveable(itemId) { mutableStateOf("") }
    var status by rememberSaveable(itemId) { mutableStateOf("DRAFT") }

    // 費用設定
    var useCustomSettings by rememberSaveable(itemId) { mutableStateOf(false) }
    var feeRatePercentText by rememberSaveable(itemId) { mutableStateOf("") }
    var shippingCostText by rememberSaveable(itemId) { mutableStateOf("") }
    var expenseCostText by rememberSaveable(itemId) { mutableStateOf("") }

    // Phase 1b (Step 1-5): ストア・売却実績系 (すべて完全任意。空・未選択でもエラーにしない)
    var listedStoresCsv by rememberSaveable(itemId) { mutableStateOf("") }
    var soldStore by rememberSaveable(itemId) { mutableStateOf("") }
    var soldAtMillis by rememberSaveable(itemId) { mutableStateOf(0L) } // 0 = 未設定 (保存時は既存値/現在時刻)
    var actualFeeCostText by rememberSaveable(itemId) { mutableStateOf("") } // 空 = 料率自動計算
    var externalOrderIdsJson by rememberSaveable(itemId) { mutableStateOf("{}") }
    var costPriceText by rememberSaveable(itemId) { mutableStateOf("") }
    var showSoldDatePicker by remember { mutableStateOf(false) }

    val newImageUris = rememberSaveable(
        itemId,
        saver = listSaver<SnapshotStateList<Uri>, String>(
            save = { list -> list.map { it.toString() } },
            restore = { list -> list.map { Uri.parse(it) }.toMutableStateList() }
        )
    ) { mutableStateListOf() }
    val existingFilePaths = rememberSaveable(
        itemId,
        saver = listSaver<SnapshotStateList<String>, String>(
            save = { it.toList() },
            restore = { it.toMutableStateList() }
        )
    ) { mutableStateListOf() }
    val createdTempCameraPaths = rememberSaveable(
        itemId,
        saver = listSaver<SnapshotStateList<String>, String>(
            save = { it.toList() },
            restore = { it.toMutableStateList() }
        )
    ) { mutableStateListOf() }

    var tempCameraPath by rememberSaveable(itemId) { mutableStateOf<String?>(null) }
    var showCameraXDialog by rememberSaveable(itemId) { mutableStateOf(false) }
    var showCameraPermissionDeniedDialog by rememberSaveable(itemId) { mutableStateOf(false) }

    var initialTitle by rememberSaveable(itemId) { mutableStateOf("") }
    var initialDescription by rememberSaveable(itemId) { mutableStateOf("") }
    var initialPriceText by rememberSaveable(itemId) { mutableStateOf("") }
    var initialSoldPriceText by rememberSaveable(itemId) { mutableStateOf("") }
    var initialStatus by rememberSaveable(itemId) { mutableStateOf("DRAFT") }
    var initialUseCustomSettings by rememberSaveable(itemId) { mutableStateOf(false) }
    var initialFeeRatePercentText by rememberSaveable(itemId) { mutableStateOf("") }
    var initialShippingCostText by rememberSaveable(itemId) { mutableStateOf("") }
    var initialExpenseCostText by rememberSaveable(itemId) { mutableStateOf("") }
    var initialListedStoresCsv by rememberSaveable(itemId) { mutableStateOf("") }
    var initialSoldStore by rememberSaveable(itemId) { mutableStateOf("") }
    var initialSoldAtMillis by rememberSaveable(itemId) { mutableStateOf(0L) }
    var initialActualFeeCostText by rememberSaveable(itemId) { mutableStateOf("") }
    var initialExternalOrderIdsJson by rememberSaveable(itemId) { mutableStateOf("{}") }
    var initialCostPriceText by rememberSaveable(itemId) { mutableStateOf("") }
    var initialExistingFilePaths by rememberSaveable(
        itemId,
        stateSaver = listSaver<List<String>, String>(
            save = { it },
            restore = { it }
        )
    ) { mutableStateOf(emptyList()) }
    val loadedPhotosByPath = remember(itemId) { mutableStateMapOf<String, PhotoEntity>() }
    var previewStartIndex by remember(itemId) { mutableStateOf<Int?>(null) }
    var lastDeletedPreviewPhoto by remember(itemId) { mutableStateOf<DeletedEditPhoto?>(null) }
    var isInitialized by rememberSaveable(itemId) { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }

    // フェーズ 5-3: サムネイル複数選択 (一括削除 / Museに送る)
    var loadedItem by remember(itemId) { mutableStateOf<ItemEntity?>(null) }
    var photoSelectionMode by remember(itemId) { mutableStateOf(false) }
    val selectedPhotoKeys = remember(itemId) { mutableStateListOf<String>() }
    var showBulkDeleteConfirmDialog by remember { mutableStateOf(false) }
    var showClaudeSendDialog by remember { mutableStateOf(false) }

    // Batch A3: 画面内通知の受け皿（送信・保存の失敗、送信前ガイダンス）
    val snackbarHostState = remember { SnackbarHostState() }
    val snackbarScope = rememberCoroutineScope()
    var isSendingToClaude by remember { mutableStateOf(false) }

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        uris.forEach { uri ->
            if (!newImageUris.contains(uri)) {
                newImageUris.add(uri)
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val path = tempCameraPath
        if (success && path != null) {
            if (!existingFilePaths.contains(path)) {
                existingFilePaths.add(path)
            }
            if (!createdTempCameraPaths.contains(path)) {
                createdTempCameraPaths.add(path)
            }
        } else if (path != null) {
            try {
                File(path).delete()
            } catch (_: Exception) {}
        }
        tempCameraPath = null
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showCameraXDialog = true
        } else {
            showCameraPermissionDeniedDialog = true
        }
    }

    // フェーズ 6-5 (是正 Build 8): 加工ラベル表示のためのジョブ状態購読と閲覧セッション開始
    // フェーズ 6-10 (§37.4): ラベルチップ / プレビューからの取消対象 (ジョブと、その写真の md5)
    var claudeCancelTarget by remember(itemId) { mutableStateOf<Pair<ClaudeJobDto, String>?>(null) }
    val claudeJobsForLabels by viewModel.claudeJobsForLabels.collectAsState()
    val claudeLabelSeenAt by viewModel.claudeLabelSeenAt.collectAsState()
    val labelVisitSnapshot by viewModel.labelVisitSnapshot.collectAsState()
    val labelBundleUuids by viewModel.labelBundleUuids.collectAsState()
    LaunchedEffect(loadedItem?.syncUuid) {
        loadedItem?.let { item -> if (item.syncUuid.isNotBlank()) viewModel.beginLabelVisit(item.id, item.syncUuid) }
    }

    LaunchedEffect(itemId) {
        val alreadyInitialized = isInitialized
        if (itemId != 0) {
            val itemWithPhotos = viewModel.getItemById(itemId)
            if (itemWithPhotos != null) {
                val item = itemWithPhotos.item
                loadedItem = item
                loadedPhotosByPath.clear()
                val resolvedPairs = withContext(Dispatchers.IO) {
                    itemWithPhotos.photos.mapNotNull { photo ->
                        val displayPath = photo.displayFile?.absolutePath ?: photo.filePath
                        val targetPath = if (File(photo.filePath).exists()) photo.filePath else displayPath
                        if (targetPath.isNotBlank()) targetPath to photo else null
                    }
                }
                resolvedPairs.forEach { (targetPath, photo) ->
                    loadedPhotosByPath[targetPath] = photo
                }
                if (!alreadyInitialized) {
                    titleFieldValue = TextFieldValue(item.title, TextRange(item.title.length))
                    descriptionFieldValue = TextFieldValue(item.description, TextRange(item.description.length))
                    priceText = if (item.price > 0) item.price.toString() else ""
                    soldPriceText = if (item.soldPrice > 0) item.soldPrice.toString() else ""
                    status = item.status
                    useCustomSettings = item.useCustomSettings
                    feeRatePercentText = item.feeRatePercent.toString()
                    shippingCostText = item.shippingCost.toString()
                    expenseCostText = item.expenseCost.toString()
                    listedStoresCsv = item.listedStores
                    soldStore = item.soldStore
                    soldAtMillis = item.soldAt ?: 0L
                    actualFeeCostText = item.actualFeeCost?.toString() ?: ""
                    externalOrderIdsJson = ExternalOrderIdsCodec.serialize(item.externalOrderIdMap())
                    costPriceText = if (item.costPrice > 0) item.costPrice.toString() else ""
                    existingFilePaths.clear()
                    resolvedPairs.forEach { (targetPath, _) ->
                        if (!existingFilePaths.contains(targetPath)) {
                            existingFilePaths.add(targetPath)
                        }
                    }
                }
            }
        } else if (!alreadyInitialized) {
            feeRatePercentText = defaultSettings.defaultFeeRatePercent.toString()
            shippingCostText = defaultSettings.defaultShippingCost.toString()
            expenseCostText = defaultSettings.defaultExpenseCost.toString()
            // 新規作成時はアクティブストアを出品ストアの初期値にする (Repository の既定と同じ。
            // ユーザーが外せば空のまま保存される: 完全任意)
            listedStoresCsv = defaultSettings.activeStoreIdOrPreset()
        }
        if (!alreadyInitialized) {
            initialTitle = titleFieldValue.text
            initialDescription = descriptionFieldValue.text
            initialPriceText = priceText
            initialSoldPriceText = soldPriceText
            initialStatus = status
            initialUseCustomSettings = useCustomSettings
            initialFeeRatePercentText = feeRatePercentText
            initialShippingCostText = shippingCostText
            initialExpenseCostText = expenseCostText
            initialListedStoresCsv = listedStoresCsv
            initialSoldStore = soldStore
            initialSoldAtMillis = soldAtMillis
            initialActualFeeCostText = actualFeeCostText
            initialExternalOrderIdsJson = externalOrderIdsJson
            initialCostPriceText = costPriceText
            initialExistingFilePaths = existingFilePaths.toList()
            isInitialized = true
        }
    }

    DisposableEffect(itemId) {
        if (itemId != 0) {
            viewModel.setItemEditingActive(itemId, true)
        }
        onDispose {
            if (itemId != 0) {
                viewModel.setItemEditingActive(itemId, false)
            }
        }
    }

    // Build 13 (13-5) ＆ Build 17: 同期完了時に写真エンティティと実体パスを再照合し、
    // Step 3 で原本からサムネイルパスへ切り替わった場合も画面側リストを追従させる。
    LaunchedEffect(lastSyncSuccessAt) {
        if (itemId != 0 && lastSyncSuccessAt != null && isInitialized) {
            val itemWithPhotos = viewModel.getItemById(itemId)
            if (itemWithPhotos != null) {
                loadedItem = itemWithPhotos.item
                val reloadedPhotos = itemWithPhotos.photos
                val existingSnapshot = existingFilePaths.toList()
                val loadedSnapshot = loadedPhotosByPath.toMap()
                val initSnapshot = initialExistingFilePaths.toList()
                val syncResolution = withContext(Dispatchers.IO) {
                    val photosById = reloadedPhotos.associateBy { it.id }

                    fun resolveMatchingPhoto(oldPath: String): PhotoEntity? {
                        val prevEntity = loadedSnapshot[oldPath]
                        if (prevEntity != null) {
                            photosById[prevEntity.id]?.let { return it }
                            if (prevEntity.md5Hash.isNotBlank()) {
                                reloadedPhotos.firstOrNull { it.md5Hash == prevEntity.md5Hash }?.let { return it }
                            }
                        }
                        val oldName = File(oldPath).name
                        val thumbName = "THUMB_$oldName"
                        return reloadedPhotos.firstOrNull {
                            it.filePath == oldPath ||
                                it.thumbnailPath == oldPath ||
                                File(it.filePath).name == thumbName ||
                                (it.thumbnailPath != null && File(it.thumbnailPath).name == oldName)
                        }
                    }

                    val pathReplacements = mutableMapOf<String, String>()
                    val updatedExisting = existingSnapshot.toMutableList()
                    val loadedUpdates = mutableMapOf<String, PhotoEntity>()
                    for (i in existingSnapshot.indices) {
                        val oldPath = existingSnapshot[i]
                        val matched = resolveMatchingPhoto(oldPath) ?: continue
                        val displayPath = matched.displayFile?.absolutePath ?: matched.filePath
                        val targetPath = if (File(matched.filePath).exists()) matched.filePath else displayPath
                        if (targetPath.isNotBlank()) {
                            loadedUpdates[targetPath] = matched
                            if (targetPath != oldPath) {
                                updatedExisting[i] = targetPath
                                pathReplacements[oldPath] = targetPath
                            }
                        }
                    }

                    reloadedPhotos.forEach { photo ->
                        val displayPath = photo.displayFile?.absolutePath ?: photo.filePath
                        val targetPath = if (File(photo.filePath).exists()) photo.filePath else displayPath
                        if (targetPath.isNotBlank()) {
                            loadedUpdates[targetPath] = photo
                        }
                    }

                    val updatedInit = initSnapshot.map { initPath ->
                        pathReplacements[initPath] ?: run {
                            val matched = resolveMatchingPhoto(initPath)
                            val displayPath = matched?.displayFile?.absolutePath ?: matched?.filePath
                            val targetPath = if (matched != null && File(matched.filePath).exists()) matched.filePath else displayPath
                            if (!targetPath.isNullOrBlank()) targetPath else initPath
                        }
                    }
                    Triple(updatedExisting, loadedUpdates, Pair(pathReplacements, updatedInit))
                }
                val (updatedExisting, loadedUpdates, pairRest) = syncResolution
                val (pathReplacements, updatedInit) = pairRest
                for (i in updatedExisting.indices) {
                    if (i < existingFilePaths.size && existingFilePaths[i] != updatedExisting[i]) {
                        existingFilePaths[i] = updatedExisting[i]
                    }
                }
                loadedPhotosByPath.putAll(loadedUpdates)
                initialExistingFilePaths = updatedInit

                if (pathReplacements.isNotEmpty()) {
                    for (idx in selectedPhotoKeys.indices) {
                        val key = selectedPhotoKeys[idx]
                        if (key.startsWith("path:")) {
                            val oldP = key.removePrefix("path:")
                            val newP = pathReplacements[oldP]
                            if (newP != null) {
                                selectedPhotoKeys[idx] = "path:$newP"
                            }
                        }
                    }
                    val deletedPreview = lastDeletedPreviewPhoto
                    if (deletedPreview is DeletedEditPhoto.Existing) {
                        val newP = pathReplacements[deletedPreview.path]
                        if (newP != null) {
                            lastDeletedPreviewPhoto = deletedPreview.copy(path = newP)
                        }
                    }
                    pathReplacements.keys.forEach { oldP ->
                        if (!existingFilePaths.contains(oldP)) {
                            loadedPhotosByPath.remove(oldP)
                        }
                    }
                }
            }
        }
    }

    val hasUnsavedChanges = isInitialized && (
        title != initialTitle ||
            description != initialDescription ||
            priceText != initialPriceText ||
            soldPriceText != initialSoldPriceText ||
            status != initialStatus ||
            useCustomSettings != initialUseCustomSettings ||
            feeRatePercentText != initialFeeRatePercentText ||
            shippingCostText != initialShippingCostText ||
            expenseCostText != initialExpenseCostText ||
            listedStoresCsv != initialListedStoresCsv ||
            soldStore != initialSoldStore ||
            soldAtMillis != initialSoldAtMillis ||
            actualFeeCostText != initialActualFeeCostText ||
            externalOrderIdsJson != initialExternalOrderIdsJson ||
            costPriceText != initialCostPriceText ||
            existingFilePaths.toList() != initialExistingFilePaths ||
            newImageUris.isNotEmpty()
        )

    // フェーズ 5-3: 選択キー (既存写真はパス、新規写真はURIで識別) と派生リスト
    fun togglePhotoSelection(key: String) {
        if (selectedPhotoKeys.contains(key)) {
            selectedPhotoKeys.remove(key)
        } else {
            selectedPhotoKeys.add(key)
        }
        if (selectedPhotoKeys.isEmpty()) {
            photoSelectionMode = false
        }
    }

    fun exitPhotoSelectionMode() {
        selectedPhotoKeys.clear()
        photoSelectionMode = false
    }

    val selectedExistingPaths = existingFilePaths.filter { selectedPhotoKeys.contains("path:$it") }
    val selectedNewUris = newImageUris.filter { selectedPhotoKeys.contains("uri:$it") }
    val selectedPhotoCount = selectedExistingPaths.size + selectedNewUris.size
    // Muse送信の対象は PC 同期済み (md5Hash 確定) の既存写真のみ (Q2)
    // フェーズ 6-14 (§48/§48.5): 送信順はタップ順 = selectedPhotoKeys の順序とする
    // (§46 の番号スタンプは受け取った順で振られるため、写真一覧の順序で組み立ててはならない)
    val claudeEligiblePhotos: List<Pair<String, String>> = selectedPhotoKeys.mapNotNull { key ->
        if (!key.startsWith("path:")) {
            null
        } else {
            val path = key.removePrefix("path:")
            val entity = loadedPhotosByPath[path]
            if (entity != null && entity.md5Hash.isNotBlank() && entity.isPcSynced) {
                entity.md5Hash to File(path).name
            } else {
                null
            }
        }
    }
    val claudeExcludedCount = selectedPhotoCount - claudeEligiblePhotos.size

    // フェーズ 6-9 是正 (Build 14 / 61-1): グリッド側ボタンとプレビュー側ボタンで共用する送信前ガード。
    // 検証を通過した場合のみ送信ダイアログを開き true を返す (未達時は既存と同じ Toast で案内する)。
    fun tryOpenClaudeSendDialog(): Boolean {
        return when {
            itemId == 0 || hasUnsavedChanges -> {
                snackbarScope.launch { snackbarHostState.currentSnackbarData?.dismiss(); snackbarHostState.showSnackbar("保存してからMuseに送ってください") }
                false
            }
            (loadedItem?.mergedChildCount ?: 0) > 0 -> {
                snackbarScope.launch { snackbarHostState.currentSnackbarData?.dismiss(); snackbarHostState.showSnackbar("まとめ商品は個別の子商品から送信してください") }
                false
            }
            claudeEligiblePhotos.isEmpty() -> {
                snackbarScope.launch { snackbarHostState.currentSnackbarData?.dismiss(); snackbarHostState.showSnackbar("PC同期済みの写真が選択されていません") }
                false
            }
            isSendingToClaude -> false
            else -> {
                showClaudeSendDialog = true
                true
            }
        }
    }

    fun cleanupUnsavedTempCameraFiles(keepPaths: Set<String> = emptySet()) {
        val toDelete = createdTempCameraPaths.filter { it !in keepPaths }
        createdTempCameraPaths.clear()
        if (toDelete.isNotEmpty()) {
            CoroutineScope(Dispatchers.IO + NonCancellable).launch {
                toDelete.forEach { path ->
                    try {
                        val f = File(path)
                        if (f.exists()) f.delete()
                    } catch (_: Exception) {}
                }
            }
        }
    }

    val handleBackRequest: () -> Unit = {
        if (!isSaving) {
            if (hasUnsavedChanges) {
                showDiscardDialog = true
            } else {
                cleanupUnsavedTempCameraFiles()
                onNavigateBack()
            }
        }
    }

    BackHandler(enabled = hasUnsavedChanges || isSaving || createdTempCameraPaths.isNotEmpty()) {
        handleBackRequest()
    }

    if (showBulkDeleteConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showBulkDeleteConfirmDialog = false },
            title = { Text("写真の一括削除") },
            text = {
                Text("選択した ${selectedPhotoCount}枚の写真を編集リストから除外します。「保存する」を押すまで確定しません（取り消しはできません）。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        existingFilePaths.removeAll(selectedExistingPaths.toSet())
                        newImageUris.removeAll(selectedNewUris.toSet())
                        showBulkDeleteConfirmDialog = false
                        exitPhotoSelectionMode()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("除外する")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBulkDeleteConfirmDialog = false }) {
                    Text("キャンセル")
                }
            }
        )
    }

    if (showClaudeSendDialog) {
        ClaudeSendDialog(
            templates = defaultSettings.promptTemplates,
            photoCount = claudeEligiblePhotos.size,
            excludedCount = claudeExcludedCount,
            isConnected = isPcServerConnected,
            freeTextHistory = viewModel.claudeFreeTextHistory(),
            onDismiss = { showClaudeSendDialog = false },
            onFetchReferences = { viewModel.fetchClaudeReferences() },
            referenceImageUrl = { md5, thumb -> viewModel.claudeReferenceImageUrl(md5, thumb) },
            onSendTemplate = { tpl, queue, reference ->
                showClaudeSendDialog = false
                isSendingToClaude = true
                viewModel.sendPhotosToClaude(
                    itemId = itemId,
                    itemUuid = loadedItem?.syncUuid ?: "",
                    photos = claudeEligiblePhotos,
                    templateId = tpl.id,
                    queue = queue,
                    referenceMd5 = reference?.md5 ?: "",
                    referenceFileName = reference?.displayName ?: "",
                    onError = { msg ->
                        isSendingToClaude = false
                        snackbarScope.launch {
                            snackbarHostState.currentSnackbarData?.dismiss()
                            val result = snackbarHostState.showSnackbar(
                                message = "送信エラー: $msg",
                                actionLabel = "再送する",
                                duration = SnackbarDuration.Long
                            )
                            if (result == SnackbarResult.ActionPerformed) {
                                showClaudeSendDialog = true
                            }
                        }
                    },
                    onSuccess = {
                        isSendingToClaude = false
                        Toast.makeText(
                            context,
                            if (queue == "waiting") "待機リストへ送りました" else "Museジョブを作成しました（承認リクエストを送信しました）",
                            Toast.LENGTH_LONG
                        ).show()
                        exitPhotoSelectionMode()
                    }
                )
            },
            onSendCustom = { text, queue, registerName, reference ->
                showClaudeSendDialog = false
                isSendingToClaude = true
                viewModel.sendPhotosToClaude(
                    itemId = itemId,
                    itemUuid = loadedItem?.syncUuid ?: "",
                    photos = claudeEligiblePhotos,
                    templateId = "",
                    queue = queue,
                    promptText = text,
                    registerTemplateName = registerName,
                    referenceMd5 = reference?.md5 ?: "",
                    referenceFileName = reference?.displayName ?: "",
                    onError = { msg ->
                        isSendingToClaude = false
                        snackbarScope.launch {
                            snackbarHostState.currentSnackbarData?.dismiss()
                            val result = snackbarHostState.showSnackbar(
                                message = "送信エラー: $msg",
                                actionLabel = "再送する",
                                duration = SnackbarDuration.Long
                            )
                            if (result == SnackbarResult.ActionPerformed) {
                                showClaudeSendDialog = true
                            }
                        }
                    },
                    onSuccess = { result ->
                        isSendingToClaude = false
                        var msg = if (queue == "waiting") "待機リストへ送りました" else "Museジョブを作成しました（承認リクエストを送信しました）"
                        if (result.templateRegistered) msg += "（テンプレートに登録しました）"
                        if (result.templateRegisterError != null) msg += "（テンプレート登録は失敗: ${result.templateRegisterError}）"
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        exitPhotoSelectionMode()
                    }
                )
            }
        )
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text("変更を保存せずに戻りますか？") },
            text = { Text("入力した内容や追加した写真は保存されません。変更を破棄して前の画面に戻りますか？") },
            confirmButton = {
                Button(
                    onClick = {
                        cleanupUnsavedTempCameraFiles()
                        showDiscardDialog = false
                        onNavigateBack()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_discard_edit_button")
                ) {
                    Text("破棄して戻る")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDiscardDialog = false },
                    modifier = Modifier.testTag("cancel_discard_edit_button")
                ) {
                    Text("編集を続ける")
                }
            }
        )
    }

    // Phase 1b: 売却日変更 (日付だけ選び、時刻は既存値を保持する)
    if (showSoldDatePicker) {
        SoldDatePickerDialog(
            initialMillis = soldAtMillis.takeIf { it > 0L },
            onDateSelected = { picked ->
                soldAtMillis = picked
                showSoldDatePicker = false
            },
            onDismiss = { showSoldDatePicker = false }
        )
    }

    val formatter = NumberFormat.getCurrencyInstance(Locale.JAPAN)
    val inputPrice = priceText.toIntOrNull() ?: 0
    val inputSoldPrice = soldPriceText.toIntOrNull() ?: inputPrice
    val basePrice = if (isSoldFamilyStatus(status) && inputSoldPrice > 0) inputSoldPrice else inputPrice

    val effectiveFeePercent = if (useCustomSettings) {
        feeRatePercentText.toIntOrNull() ?: defaultSettings.defaultFeeRatePercent
    } else {
        defaultSettings.defaultFeeRatePercent
    }

    val effectiveShipping = if (useCustomSettings) {
        shippingCostText.toIntOrNull() ?: defaultSettings.defaultShippingCost
    } else {
        defaultSettings.defaultShippingCost
    }

    val effectiveExpense = if (useCustomSettings) {
        expenseCostText.toIntOrNull() ?: defaultSettings.defaultExpenseCost
    } else {
        defaultSettings.defaultExpenseCost
    }

    // Phase 1b: 実績手数料が入力されていれば料率計算より優先する (空欄時は料率自動)
    val inputActualFeeCost = if (isSoldFamilyStatus(status)) {
        actualFeeCostText.trim().toIntOrNull()?.coerceAtLeast(0)
    } else {
        null
    }
    val calculatedFee = inputActualFeeCost ?: ((basePrice * effectiveFeePercent) / 100)
    val estimatedProfit = (basePrice - calculatedFee - effectiveShipping - effectiveExpense).coerceAtLeast(0)

    val startPreviewIdx = previewStartIndex
    if (startPreviewIdx != null) {
        val existingSnap = existingFilePaths.toList()
        val loadedSnap = loadedPhotosByPath.toMap()
        val newUrisSnap = newImageUris.toList()
        val previewItems by produceState<List<PreviewPhotoItem>>(emptyList(), existingSnap, loadedSnap, newUrisSnap) {
            value = withContext(Dispatchers.IO) {
                buildList {
                    existingSnap.forEach { path ->
                        val entity = loadedSnap[path]
                        if (entity != null) {
                            add(entity.toPreviewPhotoItem().copy(photoKey = "path:$path"))
                        } else {
                            add(PreviewPhotoItem(model = File(path), hasLocalOriginal = true, photoKey = "path:$path"))
                        }
                    }
                    newUrisSnap.forEach { uri ->
                        add(PreviewPhotoItem(model = uri, hasLocalOriginal = true, photoKey = "uri:$uri"))
                    }
                }
            }
        }
        if (previewItems.isNotEmpty()) {
            PhotoPreviewDialog(
                photos = previewItems,
                initialIndex = startPreviewIdx,
                isPcServerConnected = isPcServerConnected,
                onFindCachedOriginal = { hash -> viewModel.findCachedOriginalPhotoFile(hash) },
                onFetchOriginal = { hash -> viewModel.fetchOriginalPhotoCacheFile(hash) },
                confirmBeforeDelete = false,
                // フェーズ 6-9 (Build 14): プレビューとグリッドで Muse 送信用の選択状態を共有する
                selectionKeys = selectedPhotoKeys.toSet(),
                onToggleSelection = { key ->
                    // プレビューで最初の 1 枚を ON にしたらグリッド側の選択モードも立てる (§41.2)
                    if (!selectedPhotoKeys.contains(key)) photoSelectionMode = true
                    togglePhotoSelection(key)
                },
                selectedCount = selectedPhotoCount,
                onSendToClaude = {
                    // フェーズ 6-9 是正 (61-1): グリッド側と同じ送信前ガードを通す。通過時のみプレビューを閉じてダイアログを開く
                    if (tryOpenClaudeSendDialog()) {
                        previewStartIndex = null
                    }
                },
                onDeletePhoto = { deleteIdx ->
                    var removedKey: String? = null
                    if (deleteIdx in existingFilePaths.indices) {
                        val removedPath = existingFilePaths.removeAt(deleteIdx)
                        lastDeletedPreviewPhoto = DeletedEditPhoto.Existing(deleteIdx, removedPath)
                        removedKey = "path:$removedPath"
                    } else {
                        val newIdx = deleteIdx - existingFilePaths.size
                        if (newIdx in newImageUris.indices) {
                            val removedUri = newImageUris.removeAt(newIdx)
                            lastDeletedPreviewPhoto = DeletedEditPhoto.NewUri(newIdx, removedUri)
                            removedKey = "uri:$removedUri"
                        }
                    }
                    // フェーズ 6-9 (Build 14): プレビューで削除した写真は選択からも外す (元に戻しても選択は戻らない)
                    if (removedKey != null) {
                        selectedPhotoKeys.remove(removedKey)
                        if (selectedPhotoKeys.isEmpty()) photoSelectionMode = false
                    }
                    if (existingFilePaths.isEmpty() && newImageUris.isEmpty()) {
                        previewStartIndex = null
                    }
                },
                onUndoDelete = {
                    val deleted = lastDeletedPreviewPhoto ?: return@PhotoPreviewDialog
                    lastDeletedPreviewPhoto = null
                    when (deleted) {
                        is DeletedEditPhoto.Existing -> {
                            existingFilePaths.add(
                                deleted.index.coerceIn(0, existingFilePaths.size),
                                deleted.path
                            )
                        }
                        is DeletedEditPhoto.NewUri -> {
                            newImageUris.add(
                                deleted.index.coerceIn(0, newImageUris.size),
                                deleted.uri
                            )
                        }
                    }
                },
                onResolvePhotoLabel = { hash ->
                    viewModel.claudePhotoLabelKey(loadedItem?.syncUuid ?: "", labelBundleUuids, hash, claudeJobsForLabels, claudeLabelSeenAt, labelVisitSnapshot)
                },
                onResolveLabelSourceJob = { hash ->
                    viewModel.claudePhotoLabelSourceJob(loadedItem?.syncUuid ?: "", labelBundleUuids, hash, claudeJobsForLabels)
                },
                onCancelLabelJob = { job, hash -> claudeCancelTarget = job to hash },
                onDismiss = { previewStartIndex = null }
            )
        }
    }

    // フェーズ 6-10 (§37.4): ジョブ取消ダイアログ (グリッドのチップ / プレビュー共通)
    claudeCancelTarget?.let { (job, md5) ->
        ClaudeJobCancelDialog(
            job = job,
            onConfirm = {
                claudeCancelTarget = null
                viewModel.cancelClaudeJobFromLabel(loadedItem?.syncUuid ?: "", labelBundleUuids, md5, job.jobId)
            },
            onDismiss = { claudeCancelTarget = null }
        )
    }

    if (showCameraPermissionDeniedDialog) {
        AlertDialog(
            onDismissRequest = { showCameraPermissionDeniedDialog = false },
            title = { Text("カメラ権限が必要です") },
            text = {
                Text("アプリ内カメラを使用するにはカメラへのアクセス許可が必要です。許可しない場合でも、右側の「標準カメラ」や下の「端末のギャラリーから写真を選択」から写真を追加できます。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCameraPermissionDeniedDialog = false
                        val settingsIntent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null)
                        )
                        try {
                            context.startActivity(settingsIntent)
                        } catch (_: Exception) {
                        }
                    }
                ) {
                    Text("アプリ設定を開く")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCameraPermissionDeniedDialog = false }) {
                    Text("閉じる")
                }
            }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(if (itemId == 0) "新規出品登録" else "出品情報編集") },
                navigationIcon = {
                    IconButton(
                        enabled = !isSaving,
                        onClick = handleBackRequest,
                        modifier = Modifier.testTag("edit_back_button")
                    ) {
                        Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る")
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
            // フェーズ 6-2 (6-2-7): 承認待ちがある間は帯で知らせる (ダイアログは編集画面では画面連動で抑止される)。
            // タップすると抑止が解除され、アプリレベルの一括承認ダイアログが開く。
            if (pendingClaudeApprovals.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable(role = Role.Button, onClickLabel = "承認待ちを確認") { viewModel.requestClaudeApprovalPeek() }
                ) {
                    Text(
                        text = "Muse承認待ち ${pendingClaudeApprovals.size} 件（タップで確認）",
                        style = FurimaTheme.textRoles.body,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            // ① 写真セクション（動線改善：撮影ボタンをメイン・大ボタンに配置）
            Text(
                text = "📸 商品写真 (${existingFilePaths.size + newImageUris.size}枚)",
                style = FurimaTheme.textRoles.title,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))

            // メインの撮影ボタン（高さ 52.dp を維持したまま横並び 2 分割）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) {
                            showCameraXDialog = true
                        } else {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .semantics(mergeDescendants = true) {}
                        .testTag("take_photo_camerax_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.CameraAlt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "アプリ内カメラ",
                        style = FurimaTheme.textRoles.body,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                FilledTonalButton(
                    onClick = {
                        val stillIntent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
                        val launchedStandard = try {
                            if (stillIntent.resolveActivity(context.packageManager) != null) {
                                context.startActivity(stillIntent)
                                Toast.makeText(
                                    context,
                                    "標準カメラを起動しました（プロモード可）。撮影後は下の「端末のギャラリーから写真を選択」で取り込めます",
                                    Toast.LENGTH_LONG
                                ).show()
                                true
                            } else {
                                false
                            }
                        } catch (_: ActivityNotFoundException) {
                            false
                        } catch (_: Exception) {
                            false
                        }
                        if (!launchedStandard) {
                            val manager = PhotoStorageManager(context)
                            val pair = manager.createTempCameraPhotoUri(title.ifBlank { "Unassigned" })
                            if (pair != null) {
                                tempCameraPath = pair.second
                                cameraLauncher.launch(pair.first)
                            } else {
                                snackbarScope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    snackbarHostState.showSnackbar(
                                        "カメラ起動用のURI作成に失敗しました (FileProviderの設定をご確認ください)",
                                        duration = SnackbarDuration.Long
                                    )
                                }
                            }
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .semantics(mergeDescendants = true) {}
                        .testTag("launch_standard_camera_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.AddAPhoto,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "標準カメラ",
                        style = FurimaTheme.textRoles.body,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // サブアクション：ギャラリーから選択
            OutlinedButton(
                onClick = {
                    pickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("pick_images_button")
            ) {
                Icon(imageVector = Icons.Default.PhotoLibrary, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("端末のギャラリーから写真を選択", style = FurimaTheme.textRoles.body)
            }

            Spacer(modifier = Modifier.height(12.dp))

            // フェーズ 5-3: 複数選択モードのアクションバー
            if (photoSelectionMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${selectedPhotoCount}枚選択中",
                        fontWeight = FontWeight.Bold,
                        style = FurimaTheme.textRoles.body
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Button(
                        onClick = { showBulkDeleteConfirmDialog = true },
                        enabled = selectedPhotoCount > 0,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("削除", style = FurimaTheme.textRoles.bodySmall)
                    }
                    Button(
                        onClick = { tryOpenClaudeSendDialog() },
                        enabled = selectedPhotoCount > 0 && !isSendingToClaude
                    ) {
                        Text("Museに送る", style = FurimaTheme.textRoles.bodySmall)
                    }
                    OutlinedButton(onClick = { exitPhotoSelectionMode() }) {
                        Text("解除", style = FurimaTheme.textRoles.bodySmall)
                    }
                }
            }

            // 選択された写真のサムネイル一覧
            if (existingFilePaths.isNotEmpty() || newImageUris.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    itemsIndexed(existingFilePaths, key = { _, path -> "existing:$path" }) { index, path ->
                        val photoEntity = loadedPhotosByPath[path]
                        val displayModel = photoEntity?.displayFile ?: File(path)
                        val photoKey = "path:$path"
                        val isPhotoSelected = selectedPhotoKeys.contains(photoKey)
                        Box(
                            modifier = Modifier
                                .size(90.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .then(
                                    if (isPhotoSelected) Modifier.border(
                                        2.dp,
                                        MaterialTheme.colorScheme.primary,
                                        RoundedCornerShape(8.dp)
                                    ) else Modifier
                                )
                                .combinedClickable(
                                    onClickLabel = if (photoSelectionMode) "選択を切り替える" else "写真をプレビュー",
                                    onLongClickLabel = if (photoSelectionMode) "写真をプレビュー" else "写真の選択を開始",
                                    onClick = {
                                        if (photoSelectionMode) {
                                            togglePhotoSelection(photoKey)
                                        } else {
                                            previewStartIndex = index
                                        }
                                    },
                                    onLongClick = {
                                        if (!photoSelectionMode) {
                                            photoSelectionMode = true
                                            if (!selectedPhotoKeys.contains(photoKey)) {
                                                selectedPhotoKeys.add(photoKey)
                                            }
                                        } else {
                                            // フェーズ 6-9 (Build 14): 選択モード中は長押しでプレビューを開く (§41.2 / 55-3)
                                            previewStartIndex = index
                                        }
                                    }
                                )
                                // Batch A2: タップ対象に名前と選択状態の semantics を持たせる
                                .semantics {
                                    contentDescription = "商品写真 ${index + 1}"
                                    if (photoSelectionMode) selected = isPhotoSelected
                                }
                                .testTag("edit_existing_photo_$index")
                        ) {
                            AsyncImage(
                                model = remember(displayModel) {
                                    ImageRequest.Builder(context)
                                        .data(displayModel)
                                        .size(360)
                                        .precision(Precision.INEXACT)
                                        .build()
                                },
                                contentDescription = null, // Batch A2: 名前はタップ対象（親）側の semantics に寄せた
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            // フェーズ 6-5: 加工ラベルチップ (左下)
                            val claudeLabelKey = photoEntity?.md5Hash?.takeIf { it.isNotBlank() }?.let { md5 ->
                                viewModel.claudePhotoLabelKey(
                                    loadedItem?.syncUuid ?: "",
                                    labelBundleUuids,
                                    md5,
                                    claudeJobsForLabels,
                                    claudeLabelSeenAt,
                                    labelVisitSnapshot
                                )
                            }
                            // フェーズ 6-10 (§37.4 / §40.3): アクティブなラベルはタップで取消ダイアログを開く。
                            // 選択モード中はサムネイル全体タップが選択トグル優先のため、チップタップは置かない
                            val claudeSourceJob = if (!photoSelectionMode && (claudeLabelKey == "processing" || claudeLabelKey == "approval" || claudeLabelKey == "startwait" || claudeLabelKey == "waiting")) {
                                photoEntity?.md5Hash?.takeIf { it.isNotBlank() }?.let { md5 ->
                                    viewModel.claudePhotoLabelSourceJob(loadedItem?.syncUuid ?: "", labelBundleUuids, md5, claudeJobsForLabels)
                                }
                            } else {
                                null
                            }
                            // フェーズ 6-14 (§48.5-4 任意): Muse 送信順番号の表示 (送信対象の写真のみ、§46 の番号スタンプと一致)
                            val sendOrderNumber = if (photoSelectionMode && isPhotoSelected) {
                                val md5 = photoEntity?.md5Hash?.takeIf { it.isNotBlank() }
                                if (md5 != null && photoEntity?.isPcSynced == true) {
                                    claudeEligiblePhotos.indexOfFirst { it.first == md5 }.takeIf { it >= 0 }?.plus(1)
                                } else {
                                    null
                                }
                            } else {
                                null
                            }
                            EditPhotoOverlayBadges(
                                claudeLabelKey = claudeLabelKey,
                                sendOrderNumber = sendOrderNumber,
                                onCancelClaudeLabel = claudeSourceJob?.let { job ->
                                    { claudeCancelTarget = job to (photoEntity?.md5Hash ?: "") }
                                }
                            )
                            if (photoSelectionMode) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .toggleable(value = isPhotoSelected, role = Role.Checkbox) { togglePhotoSelection(photoKey) }
                                        .align(Alignment.TopEnd),
                                    contentAlignment = Alignment.TopEnd
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .background(Color.Black.copy(alpha = 0.65f))
                                    ) {
                                        Checkbox(
                                            checked = isPhotoSelected,
                                            onCheckedChange = null,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .semantics { contentDescription = "写真を削除" }
                                        .clickable(role = Role.Button, onClickLabel = "写真を削除") { existingFilePaths.remove(path) }
                                        .align(Alignment.TopEnd)
                                        .testTag("remove_existing_photo_$index"),
                                    contentAlignment = Alignment.TopEnd
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .background(Color.Black.copy(alpha = 0.65f))
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = null, // Batch A2: 名前はタップ領域（親 Box）側の semantics に寄せた
                                            tint = Color.White,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    itemsIndexed(newImageUris, key = { _, uri -> "new:$uri" }) { index, uri ->
                        val photoKey = "uri:$uri"
                        val isPhotoSelected = selectedPhotoKeys.contains(photoKey)
                        Box(
                            modifier = Modifier
                                .size(90.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .then(
                                    if (isPhotoSelected) Modifier.border(
                                        2.dp,
                                        MaterialTheme.colorScheme.primary,
                                        RoundedCornerShape(8.dp)
                                    ) else Modifier
                                )
                                .combinedClickable(
                                    onClickLabel = if (photoSelectionMode) "選択を切り替える" else "写真をプレビュー",
                                    onLongClickLabel = if (photoSelectionMode) "写真をプレビュー" else "写真の選択を開始",
                                    onClick = {
                                        if (photoSelectionMode) {
                                            togglePhotoSelection(photoKey)
                                        } else {
                                            previewStartIndex = existingFilePaths.size + index
                                        }
                                    },
                                    onLongClick = {
                                        if (!photoSelectionMode) {
                                            photoSelectionMode = true
                                            if (!selectedPhotoKeys.contains(photoKey)) {
                                                selectedPhotoKeys.add(photoKey)
                                            }
                                        } else {
                                            // フェーズ 6-9 (Build 14): 選択モード中は長押しでプレビューを開く (§41.2 / 55-3)
                                            previewStartIndex = existingFilePaths.size + index
                                        }
                                    }
                                )
                                // Batch A2: タップ対象に名前と選択状態の semantics を持たせる
                                .semantics {
                                    contentDescription = "追加写真 ${index + 1}"
                                    if (photoSelectionMode) selected = isPhotoSelected
                                }
                                .testTag("edit_new_photo_$index")
                        ) {
                            AsyncImage(
                                model = remember(uri) {
                                    ImageRequest.Builder(context)
                                        .data(uri)
                                        .size(360)
                                        .precision(Precision.INEXACT)
                                        .build()
                                },
                                contentDescription = null, // Batch A2: 名前はタップ対象（親）側の semantics に寄せた
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (photoSelectionMode) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .toggleable(value = isPhotoSelected, role = Role.Checkbox) { togglePhotoSelection(photoKey) }
                                        .align(Alignment.TopEnd),
                                    contentAlignment = Alignment.TopEnd
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .background(Color.Black.copy(alpha = 0.65f))
                                    ) {
                                        Checkbox(
                                            checked = isPhotoSelected,
                                            onCheckedChange = null,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .semantics { contentDescription = "写真を削除" }
                                        .clickable(role = Role.Button, onClickLabel = "写真を削除") { newImageUris.remove(uri) }
                                        .align(Alignment.TopEnd)
                                        .testTag("remove_new_photo_$index"),
                                    contentAlignment = Alignment.TopEnd
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .background(Color.Black.copy(alpha = 0.65f))
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = null, // Batch A2: 名前はタップ領域（親 Box）側の semantics に寄せた
                                            tint = Color.White,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = "※ 写真を追加すると、PC送信時（無圧縮ZIP）にまとめて転送できます",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = FurimaTheme.textRoles.bodySmall
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            // ② 商品基本情報
            Text(
                text = "📝 商品基本情報",
                style = FurimaTheme.textRoles.title,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = titleFieldValue,
                onValueChange = { titleFieldValue = it },
                label = { Text("商品名・出品フォルダ名 (必須)") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("item_title_input")
            )

            if (defaultSettings.titleTemplates.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                TemplateInsertDropdown(
                    placeholder = "タイトル定型文を選択して挿入 (${defaultSettings.titleTemplates.size}件)",
                    templates = defaultSettings.titleTemplates,
                    dropdownTag = "title_template_dropdown",
                    itemTagPrefix = "insert_title_template_",
                    onTemplateSelected = { tpl ->
                        val expanded = expandTemplatePlaceholders(tpl.content, title, priceText)
                        titleFieldValue = insertTemplateAtCursor(titleFieldValue, expanded)
                    }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 商品説明文（任意入力・PC送信ZIPに同梱）
            OutlinedTextField(
                value = descriptionFieldValue,
                onValueChange = { descriptionFieldValue = it },
                label = { Text("商品説明文 (任意・PC送信時にテキスト同梱)") },
                placeholder = { Text("商品の状態、サイズ、購入時期、注意事項など\n記述がある場合、PC送信時に『商品説明.txt』としてZIPに同梱されます") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("item_description_input")
            )

            if (defaultSettings.descriptionTemplates.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                TemplateInsertDropdown(
                    placeholder = "説明文定型文を選択して挿入 (${defaultSettings.descriptionTemplates.size}件)",
                    templates = defaultSettings.descriptionTemplates,
                    dropdownTag = "desc_template_dropdown",
                    itemTagPrefix = "insert_desc_template_",
                    onTemplateSelected = { tpl ->
                        val expanded = expandTemplatePlaceholders(tpl.content, title, priceText)
                        descriptionFieldValue = insertTemplateAtCursor(descriptionFieldValue, expanded)
                    }
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // ステータス選択
            Text(text = "ステータス", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = (status == "LISTED"),
                    onClick = { status = "LISTED" },
                    label = { Text("出品中") },
                    modifier = Modifier.testTag("status_listed_chip")
                )
                FilterChip(
                    selected = (status == "SOLD"),
                    onClick = { status = "SOLD" },
                    label = { Text("売却済み") },
                    modifier = Modifier.testTag("status_sold_chip")
                )
                FilterChip(
                    selected = (status == "SHIPPING"),
                    onClick = { status = "SHIPPING" },
                    label = { Text("発送準備中") },
                    modifier = Modifier.testTag("status_shipping_chip")
                )
                FilterChip(
                    selected = (status == "DRAFT"),
                    onClick = { status = "DRAFT" },
                    label = { Text("下書き中") },
                    modifier = Modifier.testTag("status_draft_chip")
                )
                FilterChip(
                    selected = (status == "DRAFT_DONE"),
                    onClick = { status = "DRAFT_DONE" },
                    label = { Text("下書き済み") },
                    modifier = Modifier.testTag("status_draft_done_chip")
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Phase 1b: 出品中のストア (複数選択・完全任意)
            Text(text = "出品中のストア（複数選択・任意）", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
            Spacer(modifier = Modifier.height(4.dp))
            ListedStoresFilterChips(
                stores = defaultSettings.stores,
                selectedStoreIds = listedStoresCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() },
                onToggleStore = { storeId ->
                    val current = listedStoresCsv.split(",").map { it.trim() }
                        .filter { it.isNotEmpty() }.distinct().toMutableList()
                    if (storeId in current) current.remove(storeId) else current.add(storeId)
                    listedStoresCsv = current.joinToString(",")
                },
                testTagPrefix = "edit_listed_store_chip"
            )
            // Build 13: 選択ストア数分の商品ID入力欄を自動表示（外しても値は保持）。
            val selectedListedStoreIds = listedStoresCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            val currentExternalOrderIdMap = ExternalOrderIdsCodec.parse(externalOrderIdsJson)
            if (selectedListedStoreIds.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "ストア別 商品ID / 取引ID（任意・外しても保持）",
                    style = FurimaTheme.textRoles.caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                selectedListedStoreIds.forEach { sid ->
                    val storeLabel = defaultSettings.resolveStoreName(sid).ifBlank { sid }
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = currentExternalOrderIdMap[sid].orEmpty(),
                        onValueChange = { nextVal ->
                            externalOrderIdsJson = ExternalOrderIdsCodec.setStoreId(externalOrderIdsJson, sid, nextVal)
                        },
                        label = { Text("$storeLabel の商品ID (任意)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_external_order_id_input_$sid")
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 価格入力
            OutlinedTextField(
                value = priceText,
                onValueChange = { priceText = it },
                label = { Text("出品価格 (円)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("item_price_input")
            )

            if (isSoldFamilyStatus(status)) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = soldPriceText,
                    onValueChange = { soldPriceText = it },
                    label = { Text("実際の売却価格 (値引き等があれば入力、空欄時は出品価格)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("item_sold_price_input")
                )

                // Phase 1b: 売却日 (任意変更。未設定のまま保存すると既存値/現在時刻になる)
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "売却日", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
                        Text(
                            text = if (soldAtMillis > 0L) {
                                SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.JAPAN).format(Date(soldAtMillis))
                            } else {
                                "未設定（保存時に現在時刻になります）"
                            },
                            style = FurimaTheme.textRoles.caption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("edit_sold_at_value")
                        )
                    }
                    OutlinedButton(
                        onClick = { showSoldDatePicker = true },
                        modifier = Modifier.testTag("edit_sold_at_button")
                    ) {
                        Text("売却日を変更", style = FurimaTheme.textRoles.bodySmall)
                    }
                }

                // Phase 1b: 成約したストア (単一選択・完全任意)
                Spacer(modifier = Modifier.height(10.dp))
                Text(text = "成約したストア（任意）", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
                Spacer(modifier = Modifier.height(4.dp))
                SoldStoreFilterChips(
                    stores = defaultSettings.stores,
                    selectedStoreId = soldStore,
                    onSelectStore = { soldStore = it },
                    testTagPrefix = "edit_sold_store_chip"
                )

                // Phase 1b: 実績手数料 (空欄時は料率自動計算、無料キャンペーンは 0)
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = actualFeeCostText,
                    onValueChange = { actualFeeCostText = it },
                    label = { Text("実績手数料 (円・空欄時は料率で自動計算、無料なら0)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_actual_fee_input")
                )

                // Build 13: 成約ストアの商品ID（登録済みIDの候補選択＋直接入力に対応）
                if (soldStore.isNotBlank()) {
                    val soldStoreName = defaultSettings.resolveStoreName(soldStore).ifBlank { soldStore }
                    val soldIdMap = ExternalOrderIdsCodec.parse(externalOrderIdsJson)
                    val registeredChoices = soldIdMap.entries.sortedBy { it.key }.distinctBy { it.value }
                    Spacer(modifier = Modifier.height(10.dp))
                    if (registeredChoices.isNotEmpty()) {
                        Text(
                            text = "登録済みIDから選択（または下で直接入力）",
                            style = FurimaTheme.textRoles.caption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            registeredChoices.forEach { (choiceStoreId, choiceVal) ->
                                val choiceStoreName = defaultSettings.resolveStoreName(choiceStoreId).ifBlank { choiceStoreId }
                                FilterChip(
                                    selected = soldIdMap[soldStore] == choiceVal,
                                    onClick = {
                                        externalOrderIdsJson = ExternalOrderIdsCodec.setStoreId(externalOrderIdsJson, soldStore, choiceVal)
                                    },
                                    label = { Text("$choiceStoreName: $choiceVal") }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = soldIdMap[soldStore].orEmpty(),
                        onValueChange = { nextVal ->
                            externalOrderIdsJson = ExternalOrderIdsCodec.setStoreId(externalOrderIdsJson, soldStore, nextVal)
                        },
                        label = { Text("$soldStoreName の成約商品ID (任意)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_external_order_id_input")
                    )
                }

                // Phase 1b: 仕入れ原価 (完全任意。空欄は 0)
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = costPriceText,
                    onValueChange = { costPriceText = it },
                    label = { Text("仕入れ原価 (円・任意)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_cost_price_input")
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // ③ 費用設定アコーディオン
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("個別費用設定 (カスタマイズ)", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
                            Text(
                                if (useCustomSettings) "個別設定を適用中" else "デフォルト設定 (手数料${defaultSettings.defaultFeeRatePercent}% / 送料${defaultSettings.defaultShippingCost}円 / 経費${defaultSettings.defaultExpenseCost}円)",
                                style = FurimaTheme.textRoles.caption,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = useCustomSettings,
                            onCheckedChange = { useCustomSettings = it },
                            modifier = Modifier.testTag("custom_settings_switch")
                        )
                    }

                    if (useCustomSettings) {
                        Spacer(modifier = Modifier.height(12.dp))

                        if (defaultSettings.presets.isNotEmpty()) {
                            Text(
                                text = "プリセットから一括反映",
                                style = FurimaTheme.textRoles.caption,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                defaultSettings.presets.forEach { preset ->
                                    val matchesPreset = feeRatePercentText == preset.feeRatePercent.toString() &&
                                        shippingCostText == preset.shippingCost.toString() &&
                                        expenseCostText == preset.expenseCost.toString()
                                    FilterChip(
                                        selected = matchesPreset,
                                        onClick = {
                                            feeRatePercentText = preset.feeRatePercent.toString()
                                            shippingCostText = preset.shippingCost.toString()
                                            expenseCostText = preset.expenseCost.toString()
                                            // Phase 1b: 対応ストアを出品ストアへ自動追加し、
                                            // 実績手数料入力をクリアして料率計算へ戻す
                                            val presetStoreId = preset.effectiveStoreIdOrEmpty()
                                            if (presetStoreId.isNotBlank()) {
                                                val current = listedStoresCsv.split(",").map { it.trim() }
                                                    .filter { it.isNotEmpty() }.distinct().toMutableList()
                                                if (presetStoreId !in current) {
                                                    current.add(presetStoreId)
                                                    listedStoresCsv = current.joinToString(",")
                                                }
                                                // 売却系で成約ストア未選択なら補完する (PC側と揃える)
                                                if (isSoldFamilyStatus(status) && soldStore.isBlank()) {
                                                    soldStore = presetStoreId
                                                }
                                            }
                                            actualFeeCostText = ""
                                        },
                                        label = {
                                            Text(
                                                "${preset.name} (${preset.feeRatePercent}%/¥${preset.shippingCost})",
                                                style = FurimaTheme.textRoles.caption
                                            )
                                        },
                                        modifier = Modifier.testTag("edit_apply_preset_${preset.id}")
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                        }

                        OutlinedTextField(
                            value = feeRatePercentText,
                            onValueChange = { feeRatePercentText = it },
                            label = { Text("販売手数料率 (%)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = (feeRatePercentText == "5"), onClick = { feeRatePercentText = "5" }, label = { Text("5% (PayPay等)", style = FurimaTheme.textRoles.caption) })
                            FilterChip(selected = (feeRatePercentText == "10"), onClick = { feeRatePercentText = "10" }, label = { Text("10% (メルカリ等)", style = FurimaTheme.textRoles.caption) })
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = shippingCostText,
                            onValueChange = { shippingCostText = it },
                            label = { Text("送料 (円)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = (shippingCostText == "210"), onClick = { shippingCostText = "210" }, label = { Text("210円 (ネコポス/ゆうパケ)", style = FurimaTheme.textRoles.caption) })
                            FilterChip(selected = (shippingCostText == "450"), onClick = { shippingCostText = "450" }, label = { Text("450円 (コンパクト)", style = FurimaTheme.textRoles.caption) })
                            FilterChip(selected = (shippingCostText == "750"), onClick = { shippingCostText = "750" }, label = { Text("750円 (60サイズ)", style = FurimaTheme.textRoles.caption) })
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = expenseCostText,
                            onValueChange = { expenseCostText = it },
                            label = { Text("経費・梱包資材費 (円)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // リアルタイム利益シミュレーション
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        ),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "🧮 利益シミュレーション",
                                style = FurimaTheme.textRoles.bodySmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (inputActualFeeCost != null) {
                                    "売価 ${formatter.format(basePrice)} - 手数料(実績) ${formatter.format(calculatedFee)} - 送料 ${formatter.format(effectiveShipping)} - 経費 ${formatter.format(effectiveExpense)}"
                                } else {
                                    "売価 ${formatter.format(basePrice)} - 手数料(${effectiveFeePercent}%) ${formatter.format(calculatedFee)} - 送料 ${formatter.format(effectiveShipping)} - 経費 ${formatter.format(effectiveExpense)}"
                                },
                                style = FurimaTheme.textRoles.caption,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "純利益: ${formatter.format(estimatedProfit)}",
                                style = FurimaTheme.textRoles.metric,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            val editWarnings = evaluateListingWarnings(
                title = title,
                description = description,
                photoCount = existingFilePaths.size + newImageUris.size,
                price = priceText.toIntOrNull() ?: 0,
                estimatedProfit = estimatedProfit,
                status = status
            )
            if (editWarnings.isNotEmpty()) {
                ListingValidationBanner(warnings = editWarnings)
                Spacer(modifier = Modifier.height(14.dp))
            }

            Button(
                onClick = {
                    if (isSaving) return@Button
                    val price = priceText.toIntOrNull() ?: 0
                    val soldPrice = if (isSoldFamilyStatus(status)) (soldPriceText.toIntOrNull() ?: price) else 0
                    val shippingCost = if (useCustomSettings) {
                        shippingCostText.toIntOrNull() ?: defaultSettings.defaultShippingCost
                    } else {
                        defaultSettings.defaultShippingCost
                    }
                    val feeRatePercent = if (useCustomSettings) {
                        feeRatePercentText.toIntOrNull() ?: defaultSettings.defaultFeeRatePercent
                    } else {
                        defaultSettings.defaultFeeRatePercent
                    }
                    val expenseCost = if (useCustomSettings) {
                        expenseCostText.toIntOrNull() ?: defaultSettings.defaultExpenseCost
                    } else {
                        defaultSettings.defaultExpenseCost
                    }

                    if (title.isNotBlank()) {
                        isSaving = true
                        viewModel.saveItem(
                            id = itemId,
                            title = title,
                            description = description,
                            status = status,
                            price = price,
                            soldPrice = soldPrice,
                            shippingCost = shippingCost,
                            feeRatePercent = feeRatePercent,
                            expenseCost = expenseCost,
                            useCustomSettings = useCustomSettings,
                            imageUris = newImageUris.toList(),
                            existingFilePaths = existingFilePaths.toList(),
                            // Phase 1b: ストア・売却実績系をすべて渡す (完全任意・空でもエラーにしない)。
                            // actualFeeCost は updateActualFeeCost = true のときだけ反映されるため必ず立てる
                            // (空欄 = null = 料率自動計算へ戻す)。
                            soldAtOverride = soldAtMillis.takeIf { it > 0L },
                            listedStores = listedStoresCsv,
                            soldStore = soldStore,
                            costPrice = costPriceText.trim().toIntOrNull()?.coerceAtLeast(0) ?: 0,
                            actualFeeCost = actualFeeCostText.trim().toIntOrNull()?.coerceAtLeast(0),
                            updateActualFeeCost = true,
                            externalOrderId = ExternalOrderIdsCodec.derivePrimary(externalOrderIdsJson, soldStore),
                            externalOrderIds = ExternalOrderIdsCodec.normalize(externalOrderIdsJson),
                            onSkippedInvalidPhotos = { skippedCount ->
                                Toast.makeText(
                                    context,
                                    "読み込めない空の写真 ${skippedCount}枚を除外して保存しました",
                                    Toast.LENGTH_LONG
                                ).show()
                            },
                            onError = { msg ->
                                isSaving = false
                                snackbarScope.launch { snackbarHostState.currentSnackbarData?.dismiss(); snackbarHostState.showSnackbar("保存エラー: $msg", duration = SnackbarDuration.Long) }
                            },
                            onSuccess = {
                                isSaving = false
                                cleanupUnsavedTempCameraFiles(keepPaths = existingFilePaths.toSet())
                                onNavigateBack()
                            }
                        )
                    }
                },
                enabled = title.isNotBlank() && !isSaving,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("save_item_button")
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("写真処理・保存中...", style = FurimaTheme.textRoles.body, fontWeight = FontWeight.Bold)
                } else {
                    Text("保存する", style = FurimaTheme.textRoles.title, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (showCameraXDialog) {
        CameraXCaptureDialog(
            itemTitle = title.ifBlank { "Unassigned" },
            onPhotosCaptured = { paths ->
                paths.forEach { path ->
                    if (!existingFilePaths.contains(path)) {
                        existingFilePaths.add(path)
                    }
                    if (!createdTempCameraPaths.contains(path)) {
                        createdTempCameraPaths.add(path)
                    }
                }
                showCameraXDialog = false
            },
            onDismiss = { showCameraXDialog = false }
        )
    }
    }
}
