package com.example.myapplication.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.PhotoSizeSelectLarge
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Store
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.myapplication.BuildConfig
import com.example.myapplication.ui.theme.FurimaTheme
import com.example.myapplication.data.PhotoStorageManager
import com.example.myapplication.data.ThumbnailCompressionEstimate
import com.example.myapplication.data.ThumbnailStorageStats
import com.example.myapplication.data.local.DefaultSettings
import com.example.myapplication.data.local.FeePreset
import com.example.myapplication.data.local.StoreDefinition
import com.example.myapplication.data.local.TextTemplate
import com.example.myapplication.data.local.alignPresetsWithStores
import com.example.myapplication.data.local.deleteStoreAndAlignPresets
import com.example.myapplication.ui.FleaMarketViewModel
import com.example.myapplication.ui.components.DropdownOption
import com.example.myapplication.ui.components.SingleSelectDropdown
import com.example.myapplication.ui.components.parseStoreColorOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SettingsStorageScreen(
    viewModel: FleaMarketViewModel
) {
    val context = LocalContext.current
    val currentSettings by viewModel.defaultSettings.collectAsState()
    val itemsWithPhotos by viewModel.itemsWithPhotos.collectAsState()
    val storageManager = remember(context) { PhotoStorageManager(context) }

    var activePresetId by remember(currentSettings) { mutableStateOf(currentSettings.activePresetId) }
    val presetsList = remember(currentSettings) {
        mutableStateListOf<FeePreset>().apply { addAll(currentSettings.presets) }
    }
    // ストア分離ステップ3: 独立ストア一覧 (設定画面が正として編集する)
    val storesList = remember(currentSettings) {
        mutableStateListOf<StoreDefinition>().apply { addAll(currentSettings.stores) }
    }
    var selectedStoreId by remember { mutableStateOf<String?>(null) }
    var selectedPresetId by remember { mutableStateOf<String?>(null) }
    val titleTemplatesList = remember(currentSettings) {
        mutableStateListOf<TextTemplate>().apply { addAll(currentSettings.titleTemplates) }
    }
    val descriptionTemplatesList = remember(currentSettings) {
        mutableStateListOf<TextTemplate>().apply { addAll(currentSettings.descriptionTemplates) }
    }
    val promptTemplatesList = remember(currentSettings) {
        mutableStateListOf<TextTemplate>().apply { addAll(currentSettings.promptTemplates) }
    }

    var feeRateText by remember(currentSettings) { mutableStateOf(currentSettings.defaultFeeRatePercent.toString()) }
    var shippingCostText by remember(currentSettings) { mutableStateOf(currentSettings.defaultShippingCost.toString()) }
    var expenseCostText by remember(currentSettings) { mutableStateOf(currentSettings.defaultExpenseCost.toString()) }

    var thumbQuality by remember(currentSettings) { mutableFloatStateOf(currentSettings.thumbnailQuality.toFloat()) }
    var thumbDim by remember(currentSettings) { mutableIntStateOf(currentSettings.thumbnailMaxDimension) }
    var cleanupDays by remember(currentSettings) { mutableIntStateOf(currentSettings.autoCleanupSoldDays) }

    var storageStats by remember { mutableStateOf(ThumbnailStorageStats()) }
    var compressionEstimate by remember { mutableStateOf(ThumbnailCompressionEstimate()) }

    var showAddPresetDialog by remember { mutableStateOf(false) }
    var presetToEdit by remember { mutableStateOf<FeePreset?>(null) }
    var presetToDelete by remember { mutableStateOf<FeePreset?>(null) }

    var showAddStoreDialog by remember { mutableStateOf(false) }
    var storeToEdit by remember { mutableStateOf<StoreDefinition?>(null) }
    var storeToDelete by remember { mutableStateOf<StoreDefinition?>(null) }

    var editingTemplateCategory by remember { mutableStateOf<TemplateCategory?>(null) }
    var templateToEdit by remember { mutableStateOf<TextTemplate?>(null) }
    var templateToDelete by remember { mutableStateOf<Pair<TemplateCategory, TextTemplate>?>(null) }

    var selectedTitleTemplateId by remember(titleTemplatesList) {
        mutableStateOf(titleTemplatesList.firstOrNull()?.id)
    }
    var selectedDescTemplateId by remember(descriptionTemplatesList) {
        mutableStateOf(descriptionTemplatesList.firstOrNull()?.id)
    }
    var selectedPromptTemplateId by remember(promptTemplatesList) {
        mutableStateOf(promptTemplatesList.firstOrNull()?.id)
    }

    fun persistSettingsNow(
        targetPresets: List<FeePreset> = presetsList.toList(),
        targetStores: List<StoreDefinition> = storesList.toList(),
        targetActiveId: String = activePresetId,
        targetFee: Int = feeRateText.toIntOrNull() ?: currentSettings.defaultFeeRatePercent,
        targetShipping: Int = shippingCostText.toIntOrNull() ?: currentSettings.defaultShippingCost,
        targetExpense: Int = expenseCostText.toIntOrNull() ?: currentSettings.defaultExpenseCost,
        targetTitleTemplates: List<TextTemplate> = titleTemplatesList.toList(),
        targetDescTemplates: List<TextTemplate> = descriptionTemplatesList.toList(),
        targetPromptTemplates: List<TextTemplate> = promptTemplatesList.toList()
    ) {
        val safeFee = targetFee.coerceAtLeast(0)
        val safeShip = targetShipping.coerceAtLeast(0)
        val safeExp = targetExpense.coerceAtLeast(0)
        val syncedPresets = targetPresets.map { p ->
            if (p.id == targetActiveId) {
                p.copy(feeRatePercent = safeFee, shippingCost = safeShip, expenseCost = safeExp)
            } else {
                p
            }
        }.ifEmpty { DefaultSettings.defaultPresets }
        // ストア分離ステップ3: ストア一覧を正とし、プリセットの legacy
        // フィールド (isStore/色/CSVヒント) をストアから導出して整合させる。
        val alignedPresets = alignPresetsWithStores(syncedPresets, targetStores)

        viewModel.updateDefaultSettings(
            DefaultSettings(
                defaultFeeRatePercent = safeFee,
                defaultShippingCost = safeShip,
                defaultExpenseCost = safeExp,
                thumbnailQuality = thumbQuality.toInt(),
                thumbnailMaxDimension = thumbDim,
                autoCleanupSoldDays = cleanupDays,
                activePresetId = targetActiveId,
                presets = alignedPresets,
                stores = targetStores,
                titleTemplates = targetTitleTemplates,
                descriptionTemplates = targetDescTemplates,
                promptTemplates = targetPromptTemplates
            ),
            // ストア管理UIが stores を正として渡すため、プリセット変化からの
            // 逆同期はしない (削除済みストアの復活防止)
            syncStoresFromPresetChanges = false
        )
    }

    // アプリバージョン情報の取得 (BuildConfig優先)
    val versionName = remember { BuildConfig.VERSION_NAME }
    val versionCode = remember { BuildConfig.VERSION_CODE }

    LaunchedEffect(itemsWithPhotos) {
        val allPhotos = itemsWithPhotos.flatMap { it.photos }
        storageStats = withContext(Dispatchers.IO) {
            storageManager.measureLocalStorageStats(allPhotos)
        }
    }

    LaunchedEffect(thumbQuality, thumbDim, itemsWithPhotos) {
        delay(250)
        val candidatePaths = itemsWithPhotos.flatMap { it.photos }
            .filter { !it.isOriginalDeleted && it.filePath.isNotBlank() }
            .map { it.filePath }
        compressionEstimate = withContext(Dispatchers.IO) {
            storageManager.estimateCompressedThumbnail(
                maxDim = thumbDim,
                quality = thumbQuality.toInt(),
                candidatePaths = candidatePaths
            )
        }
    }

    // ストア追加ダイアログ (ストア分離ステップ3)
    if (showAddStoreDialog) {
        var newStoreName by remember { mutableStateOf("") }
        var newStoreColor by remember { mutableStateOf("") }
        var newStoreCsvHint by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showAddStoreDialog = false },
            title = { Text("新しいストアを追加", style = FurimaTheme.textRoles.title) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newStoreName,
                        onValueChange = { newStoreName = it },
                        label = { Text("ストア名 (例: メルカリ)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("store_add_name_input")
                    )
                    StoreColorSelector(
                        storeColor = newStoreColor,
                        onStoreColorChange = { newStoreColor = it },
                        testTagPrefix = "store_add"
                    )
                    OutlinedTextField(
                        value = newStoreCsvHint,
                        onValueChange = { newStoreCsvHint = it },
                        label = { Text("CSV形式ヒント (任意・例: yahoo_furima)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("store_add_csv_hint_input")
                    )
                    Text(
                        text = "手数料率は発送プリセット側で保持します。ストアは販路・売上集計の単位です。",
                        style = FurimaTheme.textRoles.caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newStoreName.isNotBlank()) {
                            val newStore = StoreDefinition(
                                id = "store_${System.currentTimeMillis()}",
                                name = newStoreName.trim(),
                                storeColor = newStoreColor,
                                csvFormatHint = newStoreCsvHint.trim()
                            )
                            storesList.add(newStore)
                            selectedStoreId = newStore.id
                            showAddStoreDialog = false
                            persistSettingsNow(targetStores = storesList.toList())
                            Toast.makeText(context, "ストア「${newStore.name}」を追加しました", Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = newStoreName.isNotBlank(),
                    modifier = Modifier.testTag("confirm_add_store_button")
                ) {
                    Text("追加する")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddStoreDialog = false }) {
                    Text("キャンセル")
                }
            }
        )
    }

    // ストア編集ダイアログ (名前・色・CSVヒント。IDは商品参照のため変更不可)
    storeToEdit?.let { target ->
        var editStoreName by remember(target.id) { mutableStateOf(target.name) }
        var editStoreColor by remember(target.id) { mutableStateOf(target.storeColor.orEmpty()) }
        var editStoreCsvHint by remember(target.id) { mutableStateOf(target.csvFormatHint.orEmpty()) }

        AlertDialog(
            onDismissRequest = { storeToEdit = null },
            title = { Text("ストアを編集", style = FurimaTheme.textRoles.title) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "ストアID: ${target.id}（商品の出品・成約参照のため変更できません）",
                        style = FurimaTheme.textRoles.caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = editStoreName,
                        onValueChange = { editStoreName = it },
                        label = { Text("ストア名") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("store_edit_name_input")
                    )
                    StoreColorSelector(
                        storeColor = editStoreColor,
                        onStoreColorChange = { editStoreColor = it },
                        testTagPrefix = "store_edit"
                    )
                    OutlinedTextField(
                        value = editStoreCsvHint,
                        onValueChange = { editStoreCsvHint = it },
                        label = { Text("CSV形式ヒント (任意)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("store_edit_csv_hint_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (editStoreName.isNotBlank()) {
                            val updatedStore = target.copy(
                                name = editStoreName.trim(),
                                storeColor = editStoreColor,
                                csvFormatHint = editStoreCsvHint.trim()
                            )
                            val idx = storesList.indexOfFirst { it.id == target.id }
                            if (idx >= 0) {
                                storesList[idx] = updatedStore
                            }
                            storeToEdit = null
                            persistSettingsNow(targetStores = storesList.toList())
                            Toast.makeText(context, "ストアを更新しました", Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = editStoreName.isNotBlank(),
                    modifier = Modifier.testTag("confirm_edit_store_button")
                ) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { storeToEdit = null }) {
                    Text("キャンセル")
                }
            }
        )
    }

    // ストア削除ダイアログ (最後の1件は削除不可。プリセットの親参照も掃除する)
    storeToDelete?.let { store ->
        val isLastStore = storesList.size <= 1
        AlertDialog(
            onDismissRequest = { storeToDelete = null },
            icon = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("ストアの削除", style = FurimaTheme.textRoles.title) },
            text = {
                Text(
                    text = if (isLastStore) {
                        "最後の1件のストアは削除できません。別のストアを追加してから削除してください。"
                    } else {
                        "「${store.name}」ストアを削除しますか？（元に戻せません）" +
                            "このストアを親に持つ発送プリセットの紐づけは解除されます。" +
                            "過去の商品に残るストアIDは削除済みとして表示されます。"
                    },
                    style = FurimaTheme.textRoles.body
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (!isLastStore) {
                            val (nextStores, nextPresets) = deleteStoreAndAlignPresets(
                                stores = storesList.toList(),
                                presets = presetsList.toList(),
                                storeId = store.id
                            )
                            storesList.clear()
                            storesList.addAll(nextStores)
                            presetsList.clear()
                            presetsList.addAll(nextPresets)
                            if (selectedStoreId == store.id) {
                                selectedStoreId = nextStores.firstOrNull()?.id
                            }
                            persistSettingsNow(
                                targetPresets = nextPresets,
                                targetStores = nextStores
                            )
                            Toast.makeText(context, "ストアを削除しました", Toast.LENGTH_SHORT).show()
                        }
                        storeToDelete = null
                    },
                    enabled = !isLastStore,
                    modifier = Modifier.testTag("confirm_delete_store_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("削除する")
                }
            },
            dismissButton = {
                TextButton(onClick = { storeToDelete = null }) { Text("キャンセル") }
            }
        )
    }

    // プリセット追加ダイアログ
    if (showAddPresetDialog) {
        var newName by remember { mutableStateOf("") }
        var newFeeText by remember { mutableStateOf("10") }
        var newShippingText by remember { mutableStateOf("210") }
        var newExpenseText by remember { mutableStateOf("55") }
        // 親ストアの初期値は現在のデフォルトプリセットの親ストア (登録済みの場合のみ)
        var newParentStoreId by remember {
            mutableStateOf(
                currentSettings.activePreset.storeId.orEmpty()
                    .takeIf { parentId -> storesList.any { it.id == parentId } } ?: ""
            )
        }

        AlertDialog(
            onDismissRequest = { showAddPresetDialog = false },
            title = { Text("新しい費用プリセットを追加", style = FurimaTheme.textRoles.title) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("プリセット名 (例: メルカリ大型)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("preset_add_name_input")
                    )
                    OutlinedTextField(
                        value = newFeeText,
                        onValueChange = { newFeeText = it },
                        label = { Text("販売手数料率 (%)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("preset_add_fee_input")
                    )
                    OutlinedTextField(
                        value = newShippingText,
                        onValueChange = { newShippingText = it },
                        label = { Text("送料 (円)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("preset_add_shipping_input")
                    )
                    OutlinedTextField(
                        value = newExpenseText,
                        onValueChange = { newExpenseText = it },
                        label = { Text("梱包資材費・経費 (円)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("preset_add_expense_input")
                    )
                    // ストア分離ステップ3: 親ストア選択 (任意)
                    ParentStoreField(
                        stores = storesList.toList(),
                        selectedStoreId = newParentStoreId,
                        onSelectStoreId = { newParentStoreId = it },
                        testTagPrefix = "preset_add"
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newName.isNotBlank()) {
                            val newPresetId = "custom_${System.currentTimeMillis()}"
                            val newPreset = FeePreset(
                                id = newPresetId,
                                name = newName.trim(),
                                feeRatePercent = (newFeeText.toIntOrNull() ?: 10).coerceAtLeast(0),
                                shippingCost = (newShippingText.toIntOrNull() ?: 210).coerceAtLeast(0),
                                expenseCost = (newExpenseText.toIntOrNull() ?: 55).coerceAtLeast(0),
                                // ストア分離ステップ3: 発送プリセットとして保存し、
                                // 親ストアだけを紐づける (isStore は legacy 導出に任せる)
                                isStore = false,
                                storeId = newParentStoreId,
                                storeColor = "",
                                csvFormatHint = ""
                            )
                            presetsList.add(newPreset)
                            activePresetId = newPreset.id
                            feeRateText = newPreset.feeRatePercent.toString()
                            shippingCostText = newPreset.shippingCost.toString()
                            expenseCostText = newPreset.expenseCost.toString()
                            showAddPresetDialog = false
                            persistSettingsNow(
                                targetPresets = presetsList.toList(),
                                targetActiveId = newPreset.id,
                                targetFee = newPreset.feeRatePercent,
                                targetShipping = newPreset.shippingCost,
                                targetExpense = newPreset.expenseCost
                            )
                            Toast.makeText(context, "「${newPreset.name}」を追加しデフォルトに設定しました", Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = newName.isNotBlank(),
                    modifier = Modifier.testTag("confirm_add_preset_button")
                ) {
                    Text("追加してデフォルトにする")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddPresetDialog = false }) {
                    Text("キャンセル")
                }
            }
        )
    }

    // プリセット編集ダイアログ
    presetToEdit?.let { target ->
        var editName by remember(target.id) { mutableStateOf(target.name) }
        var editFeeText by remember(target.id) { mutableStateOf(target.feeRatePercent.toString()) }
        var editShippingText by remember(target.id) { mutableStateOf(target.shippingCost.toString()) }
        var editExpenseText by remember(target.id) { mutableStateOf(target.expenseCost.toString()) }
        // 自身の id が登録ストアと一致するプリセットは親ストア変更不可 (PC と統一)。
        // 「なし」を選べても保存時に deriveLegacy で黙って戻る状態を UI で塞ぐ。
        val isOwnStorePreset = storesList.any { it.id == target.id }
        // 親ストア (legacy ストアプリセットでは自身のストアIDが入っている)
        var editParentStoreId by remember(target.id) {
            mutableStateOf(
                target.storeId.orEmpty()
                    .ifBlank { if (isOwnStorePreset) target.id else "" }
            )
        }

        AlertDialog(
            onDismissRequest = { presetToEdit = null },
            title = { Text("プリセットを編集", style = FurimaTheme.textRoles.title) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = editName,
                        onValueChange = { editName = it },
                        label = { Text("プリセット名") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("preset_edit_name_input")
                    )
                    OutlinedTextField(
                        value = editFeeText,
                        onValueChange = { editFeeText = it },
                        label = { Text("販売手数料率 (%)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("preset_edit_fee_input")
                    )
                    OutlinedTextField(
                        value = editShippingText,
                        onValueChange = { editShippingText = it },
                        label = { Text("送料 (円)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("preset_edit_shipping_input")
                    )
                    OutlinedTextField(
                        value = editExpenseText,
                        onValueChange = { editExpenseText = it },
                        label = { Text("梱包資材費・経費 (円)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("preset_edit_expense_input")
                    )
                    // ストア分離ステップ3: 親ストア選択 (任意、ストア自身のプリセットは変更不可)
                    ParentStoreField(
                        stores = storesList.toList(),
                        selectedStoreId = editParentStoreId,
                        onSelectStoreId = { editParentStoreId = it },
                        testTagPrefix = "preset_edit",
                        enabled = !isOwnStorePreset
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (editName.isNotBlank()) {
                            // ストア分離ステップ3: 親ストアだけを更新する。
                            // isStore / 色 / CSVヒントは保存時にストア一覧から導出される
                            // (alignPresetsWithStores)。親を自身のストアに戻せば
                            // legacy ストアプリセットとして復帰する。
                            val updatedPreset = target.copy(
                                name = editName.trim(),
                                feeRatePercent = (editFeeText.toIntOrNull() ?: target.feeRatePercent).coerceAtLeast(0),
                                shippingCost = (editShippingText.toIntOrNull() ?: target.shippingCost).coerceAtLeast(0),
                                expenseCost = (editExpenseText.toIntOrNull() ?: target.expenseCost).coerceAtLeast(0),
                                isStore = false,
                                storeId = editParentStoreId,
                                storeColor = "",
                                csvFormatHint = ""
                            )
                            val idx = presetsList.indexOfFirst { it.id == target.id }
                            if (idx >= 0) {
                                presetsList[idx] = updatedPreset
                            }
                            if (activePresetId == target.id) {
                                feeRateText = updatedPreset.feeRatePercent.toString()
                                shippingCostText = updatedPreset.shippingCost.toString()
                                expenseCostText = updatedPreset.expenseCost.toString()
                            }
                            presetToEdit = null
                            persistSettingsNow(targetPresets = presetsList.toList())
                            Toast.makeText(context, "プリセットを更新しました", Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = editName.isNotBlank(),
                    modifier = Modifier.testTag("confirm_edit_preset_button")
                ) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { presetToEdit = null }) {
                    Text("キャンセル")
                }
            }
        )
    }

    // プリセット削除ダイアログ
    presetToDelete?.let { preset ->
        AlertDialog(
            onDismissRequest = { presetToDelete = null },
            icon = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("プリセットの削除", style = FurimaTheme.textRoles.title) },
            text = { Text("「${preset.name}」プリセットを削除しますか？（元に戻せません。ストア自体は削除されません）", style = FurimaTheme.textRoles.body) },
            confirmButton = {
                Button(
                    onClick = {
                        // ストア分離ステップ3: プリセット削除ではストアを消さない。
                        // 最後の1件のプリセットだけは残す (従来どおり)。
                        if (presetsList.size > 1) {
                            presetsList.removeAll { it.id == preset.id }
                            if (selectedPresetId == preset.id) {
                                selectedPresetId = presetsList.firstOrNull()?.id
                            }
                            if (activePresetId == preset.id) {
                                val fallback = presetsList.first()
                                activePresetId = fallback.id
                                feeRateText = fallback.feeRatePercent.toString()
                                shippingCostText = fallback.shippingCost.toString()
                                expenseCostText = fallback.expenseCost.toString()
                            }
                            persistSettingsNow(targetPresets = presetsList.toList())
                            Toast.makeText(context, "プリセットを削除しました", Toast.LENGTH_SHORT).show()
                        }
                        presetToDelete = null
                    },
                    modifier = Modifier.testTag("confirm_delete_preset_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("削除する")
                }
            },
            dismissButton = {
                TextButton(onClick = { presetToDelete = null }) { Text("キャンセル") }
            }
        )
    }

    // テンプレート追加・編集フルウィンドウダイアログ
    val activeTplCategory = editingTemplateCategory
    if (activeTplCategory != null) {
        val editing = templateToEdit
        var tplName by remember(activeTplCategory, editing?.id) { mutableStateOf(editing?.name ?: "") }
        var tplContent by remember(activeTplCategory, editing?.id) { mutableStateOf(editing?.content ?: "") }
        val isTitleCategory = (activeTplCategory == TemplateCategory.TITLE)
        val isPromptCategory = (activeTplCategory == TemplateCategory.PROMPT)

        Dialog(
            onDismissRequest = {
                editingTemplateCategory = null
                templateToEdit = null
            },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            Scaffold(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding(),
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                text = when {
                                    editing != null && isTitleCategory -> "タイトルテンプレート編集"
                                    editing != null && isPromptCategory -> "画像加工プロンプトテンプレート編集"
                                    editing != null -> "商品説明テンプレート編集"
                                    isTitleCategory -> "タイトルテンプレート追加"
                                    isPromptCategory -> "画像加工プロンプトテンプレート追加"
                                    else -> "商品説明テンプレート追加"
                                },
                                style = FurimaTheme.textRoles.title,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        navigationIcon = {
                            IconButton(
                                onClick = {
                                    editingTemplateCategory = null
                                    templateToEdit = null
                                }
                            ) {
                                Icon(imageVector = Icons.Default.Close, contentDescription = "閉じる")
                            }
                        },
                        actions = {
                            Button(
                                onClick = {
                                    if (tplName.isNotBlank() && tplContent.isNotEmpty()) {
                                        val targetList = if (isTitleCategory) titleTemplatesList else if (isPromptCategory) promptTemplatesList else descriptionTemplatesList
                                        if (editing != null) {
                                            val updated = editing.copy(name = tplName.trim(), content = tplContent)
                                            val idx = targetList.indexOfFirst { it.id == editing.id }
                                            if (idx >= 0) targetList[idx] = updated
                                        } else {
                                            targetList.add(
                                                TextTemplate(
                                                    id = "tpl_${System.currentTimeMillis()}",
                                                    name = tplName.trim(),
                                                    content = tplContent
                                                )
                                            )
                                        }
                                        editingTemplateCategory = null
                                        templateToEdit = null
                                        persistSettingsNow(
                                            targetTitleTemplates = titleTemplatesList.toList(),
                                            targetDescTemplates = descriptionTemplatesList.toList(),
                                            targetPromptTemplates = promptTemplatesList.toList()
                                        )
                                        Toast.makeText(context, "テンプレートを保存・同期しました", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                enabled = tplName.isNotBlank() && tplContent.isNotEmpty(),
                                modifier = Modifier
                                    .padding(end = 8.dp)
                                    .testTag("confirm_save_template_button")
                            ) {
                                Text("保存")
                            }
                        }
                    )
                }
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(16.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = tplName,
                        onValueChange = { tplName = it },
                        label = { Text("表示名 (例：美品タグ / 発送定型文)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("template_name_input")
                    )

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "変数挿入：",
                            style = FurimaTheme.textRoles.caption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        AssistChip(
                            onClick = { tplContent += "{title}" },
                            label = { Text("+ {title} 商品名", style = FurimaTheme.textRoles.caption) }
                        )
                        AssistChip(
                            onClick = { tplContent += "{price}" },
                            label = { Text("+ {price} 価格", style = FurimaTheme.textRoles.caption) }
                        )
                    }

                    OutlinedTextField(
                        value = tplContent,
                        onValueChange = { tplContent = it },
                        label = { Text(if (isTitleCategory) "挿入するタイトル文字列" else "挿入する説明文本文 (${tplContent.length}文字)") },
                        singleLine = false,
                        minLines = 8,
                        maxLines = 20,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("template_content_input")
                    )
                }
            }
        }
    }

    // テンプレート削除ダイアログ
    templateToDelete?.let { (category, tpl) ->
        AlertDialog(
            onDismissRequest = { templateToDelete = null },
            icon = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("テンプレートの削除", style = FurimaTheme.textRoles.title) },
            text = { Text("「${tpl.name}」を削除しますか？（元に戻せません）", style = FurimaTheme.textRoles.body) },
            confirmButton = {
                Button(
                    onClick = {
                        if (category == TemplateCategory.TITLE) {
                            titleTemplatesList.removeAll { it.id == tpl.id }
                        } else if (category == TemplateCategory.PROMPT) {
                            promptTemplatesList.removeAll { it.id == tpl.id }
                        } else {
                            descriptionTemplatesList.removeAll { it.id == tpl.id }
                        }
                        templateToDelete = null
                        persistSettingsNow(
                            targetTitleTemplates = titleTemplatesList.toList(),
                            targetDescTemplates = descriptionTemplatesList.toList(),
                            targetPromptTemplates = promptTemplatesList.toList()
                        )
                        Toast.makeText(context, "テンプレートを削除しました", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.testTag("confirm_delete_template_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("削除する")
                }
            },
            dismissButton = {
                TextButton(onClick = { templateToDelete = null }) { Text("キャンセル") }
            }
        )
    }

    Scaffold(
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.primary,
                shadowElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "設定 & ストレージ管理",
                        fontWeight = FontWeight.Bold,
                        style = FurimaTheme.textRoles.title,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(14.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. ストア管理 (ストア分離ステップ3: ドロップダウン選択 + サマリー)
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(imageVector = Icons.Default.Store, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("ストア管理", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
                        }

                        OutlinedButton(
                            onClick = { showAddStoreDialog = true },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("add_store_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("追加", style = FurimaTheme.textRoles.bodySmall)
                        }
                    }

                    Text(
                        text = "販路・売上集計の単位です。手数料率は発送プリセット側で保持します（変更すると即座にPCへ同期されます）。",
                        style = FurimaTheme.textRoles.caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        modifier = Modifier.padding(top = 4.dp, bottom = 10.dp)
                    )

                    val selectedStore = storesList.find { it.id == selectedStoreId }
                        ?: storesList.firstOrNull()
                    SingleSelectDropdown(
                        options = storesList.map { store ->
                            DropdownOption(store.id, store.name.ifBlank { store.id }, store.storeColor)
                        },
                        selectedValue = selectedStore?.id ?: "",
                        onSelect = { selectedStoreId = it },
                        testTag = "settings_store_dropdown",
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (selectedStore != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    val dotColor = parseStoreColorOrNull(selectedStore.storeColor)
                                    if (dotColor != null) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(dotColor)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    Text(
                                        text = selectedStore.name.ifBlank { selectedStore.id },
                                        style = FurimaTheme.textRoles.body,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                }
                                Text(
                                    text = "ID: ${selectedStore.id} / CSVヒント: " +
                                        selectedStore.csvFormatHint.orEmpty().ifBlank { "未設定" },
                                    style = FurimaTheme.textRoles.caption,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TextButton(
                                        onClick = { storeToEdit = selectedStore },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("edit_store_${selectedStore.id}")
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(2.dp))
                                        Text("編集", style = FurimaTheme.textRoles.caption)
                                    }
                                    if (storesList.size <= 1) {
                                        Text(
                                            text = "最後の1件のため削除できません",
                                            style = FurimaTheme.textRoles.caption,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        TextButton(
                                            onClick = { storeToDelete = selectedStore },
                                            colors = ButtonDefaults.textButtonColors(
                                                contentColor = MaterialTheme.colorScheme.error
                                            ),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("delete_store_${selectedStore.id}")
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(2.dp))
                                            Text("削除", style = FurimaTheme.textRoles.caption)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2. 発送プリセット (ドロップダウン選択 + サマリー + デフォルト費用)
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(imageVector = Icons.Default.Settings, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("基本費用設定 & プリセット", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
                        }

                        OutlinedButton(
                            onClick = { showAddPresetDialog = true },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("add_preset_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("追加", style = FurimaTheme.textRoles.bodySmall)
                        }
                    }

                    Text(
                        text = "発送・手数料プリセットです。親ストアを紐づけると適用時に出品ストアへ連動します（変更すると即座にPCへ同期されます）。",
                        style = FurimaTheme.textRoles.caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        modifier = Modifier.padding(top = 4.dp, bottom = 10.dp)
                    )

                    val selectedPreset = presetsList.find { it.id == selectedPresetId }
                        ?: presetsList.find { it.id == activePresetId }
                        ?: presetsList.firstOrNull()
                    SingleSelectDropdown(
                        options = presetsList.map { preset ->
                            val parentColor = storesList
                                .find { it.id == preset.storeId.orEmpty() }?.storeColor
                            DropdownOption(preset.id, preset.name, parentColor)
                        },
                        selectedValue = selectedPreset?.id ?: "",
                        onSelect = { selectedPresetId = it },
                        testTag = "settings_preset_dropdown",
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (selectedPreset != null) {
                        val isActivePreset = (activePresetId == selectedPreset.id)
                        val parentStoreId = selectedPreset.storeId.orEmpty()
                        val parentStoreLabel = when {
                            parentStoreId.isBlank() -> "なし"
                            else -> storesList.find { it.id == parentStoreId }?.name
                                ?: "$parentStoreId（削除済み）"
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = if (isActivePreset) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            border = BorderStroke(
                                width = if (isActivePreset) 1.5.dp else 1.dp,
                                color = if (isActivePreset) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                }
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (isActivePreset) {
                                        Icon(
                                            imageVector = Icons.Default.Star,
                                            contentDescription = "現在のデフォルト",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                    }
                                    Text(
                                        text = selectedPreset.name,
                                        style = FurimaTheme.textRoles.body,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (isActivePreset) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Surface(
                                            color = MaterialTheme.colorScheme.primary,
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = "デフォルト",
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                style = FurimaTheme.textRoles.badge,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "手数料 ${selectedPreset.feeRatePercent}% / 送料 ¥${selectedPreset.shippingCost} / " +
                                        "経費 ¥${selectedPreset.expenseCost} / 親ストア: $parentStoreLabel",
                                    style = FurimaTheme.textRoles.caption,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (!isActivePreset) {
                                        TextButton(
                                            onClick = {
                                                activePresetId = selectedPreset.id
                                                selectedPresetId = selectedPreset.id
                                                feeRateText = selectedPreset.feeRatePercent.toString()
                                                shippingCostText = selectedPreset.shippingCost.toString()
                                                expenseCostText = selectedPreset.expenseCost.toString()
                                                persistSettingsNow(
                                                    targetActiveId = selectedPreset.id,
                                                    targetFee = selectedPreset.feeRatePercent,
                                                    targetShipping = selectedPreset.shippingCost,
                                                    targetExpense = selectedPreset.expenseCost
                                                )
                                                Toast.makeText(context, "「${selectedPreset.name}」をデフォルトに変更しました", Toast.LENGTH_SHORT).show()
                                            },
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("set_default_preset_${selectedPreset.id}")
                                        ) {
                                            Text("標準にする", style = FurimaTheme.textRoles.caption, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    TextButton(
                                        onClick = { presetToEdit = selectedPreset },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("edit_preset_${selectedPreset.id}")
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(2.dp))
                                        Text("編集", style = FurimaTheme.textRoles.caption)
                                    }
                                    if (presetsList.size > 1) {
                                        TextButton(
                                            onClick = { presetToDelete = selectedPreset },
                                            colors = ButtonDefaults.textButtonColors(
                                                contentColor = MaterialTheme.colorScheme.error
                                            ),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("delete_preset_${selectedPreset.id}")
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(2.dp))
                                            Text("削除", style = FurimaTheme.textRoles.caption)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "デフォルト（標準）プリセットの費用（下の保存ボタンで反映）",
                        style = FurimaTheme.textRoles.caption,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = feeRateText,
                            onValueChange = { feeRateText = it },
                            label = { Text("手数料率 (%)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = shippingCostText,
                            onValueChange = { shippingCostText = it },
                            label = { Text("送料 (円)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = expenseCostText,
                            onValueChange = { expenseCostText = it },
                            label = { Text("梱包資材費 (円)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 3. タイトル・商品説明テンプレート管理
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(imageVector = Icons.Default.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("タイトル・商品説明テンプレート", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
                    }
                    Text(
                        text = "出品編集画面やまとめ買い作成画面でカーソル位置へワンタップ挿入できる定型文を管理します（PC管理画面とも自動同期）。",
                        style = FurimaTheme.textRoles.caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                    )

                    // タイトル用テンプレート（プルダウン式）
                    val selectedTitleTemplate = titleTemplatesList.find { it.id == selectedTitleTemplateId } ?: titleTemplatesList.firstOrNull()
                    SectionTemplateDropdown(
                        title = "タイトル用テンプレート",
                        templates = titleTemplatesList,
                        selectedTemplate = selectedTitleTemplate,
                        onSelectTemplate = { selectedTitleTemplateId = it?.id },
                        onAddClick = {
                            templateToEdit = null
                            editingTemplateCategory = TemplateCategory.TITLE
                        },
                        onEditClick = { tpl ->
                            templateToEdit = tpl
                            editingTemplateCategory = TemplateCategory.TITLE
                        },
                        onDeleteClick = { tpl ->
                            templateToDelete = Pair(TemplateCategory.TITLE, tpl)
                        }
                    )

                    // 商品説明用テンプレート（プルダウン式）
                    val selectedDescTemplate = descriptionTemplatesList.find { it.id == selectedDescTemplateId } ?: descriptionTemplatesList.firstOrNull()
                    SectionTemplateDropdown(
                        title = "商品説明用テンプレート",
                        templates = descriptionTemplatesList,
                        selectedTemplate = selectedDescTemplate,
                        onSelectTemplate = { selectedDescTemplateId = it?.id },
                        onAddClick = {
                            templateToEdit = null
                            editingTemplateCategory = TemplateCategory.DESCRIPTION
                        },
                        onEditClick = { tpl ->
                            templateToEdit = tpl
                            editingTemplateCategory = TemplateCategory.DESCRIPTION
                        },
                        onDeleteClick = { tpl ->
                            templateToDelete = Pair(TemplateCategory.DESCRIPTION, tpl)
                        }
                    )

                    // 画像加工プロンプト用テンプレート（プルダウン式）
                    val selectedPromptTemplate = promptTemplatesList.find { it.id == selectedPromptTemplateId } ?: promptTemplatesList.firstOrNull()
                    SectionTemplateDropdown(
                        title = "画像加工プロンプト用テンプレート",
                        templates = promptTemplatesList,
                        selectedTemplate = selectedPromptTemplate,
                        onSelectTemplate = { selectedPromptTemplateId = it?.id },
                        onAddClick = {
                            templateToEdit = null
                            editingTemplateCategory = TemplateCategory.PROMPT
                        },
                        onEditClick = { tpl ->
                            templateToEdit = tpl
                            editingTemplateCategory = TemplateCategory.PROMPT
                        },
                        onDeleteClick = { tpl ->
                            templateToDelete = Pair(TemplateCategory.PROMPT, tpl)
                        }
                    )
                }
            }

            // 4. 売上データのエクスポート
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(imageVector = Icons.Default.FileDownload, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("売上データのCSVエクスポート", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
                    }
                    Text(
                        text = "出品商品・売却履歴・利益計算の全データをCSV形式で出力し、ExcelやGoogleスプレッドシート等で管理できます。",
                        style = FurimaTheme.textRoles.caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
                    )

                    Button(
                        onClick = { viewModel.exportAllToCsv(context) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(imageVector = Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("売上CSVファイルを出力・共有")
                    }
                }
            }

            // 5. 写真ストレージ管理（PC母艦同期連携）
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(imageVector = Icons.Default.CleaningServices, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("写真ストレージ管理方針", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
                    }
                    Text(
                        text = "PCへ同期が完了した出品写真は、スマホ端末内では自動的に軽量サムネイルに切り替わり、スマホの空き容量を最大化します。高画質原本の長期保存や売却済み写真のデータクリーンアップは、PC母艦ブラウザ管理画面からワンクリックで安全に実行できます。",
                        style = FurimaTheme.textRoles.caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }

            // 6. サムネイル圧縮率・画質設定
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(imageVector = Icons.Default.PhotoSizeSelectLarge, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("サムネイル保存画質設定", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
                    }
                    Text(
                        text = "一覧表示用サムネイルの保存品質を調整できます。スマホの容量やカメラ性能に合わせて選択してください。",
                        style = FurimaTheme.textRoles.caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
                    )

                    Text("JPEG圧縮品質: ${thumbQuality.toInt()}%", fontWeight = FontWeight.SemiBold, style = FurimaTheme.textRoles.bodySmall)
                    Slider(
                        value = thumbQuality,
                        onValueChange = { thumbQuality = it },
                        valueRange = 40f..95f,
                        steps = 10,
                        modifier = Modifier.fillMaxWidth()
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = (thumbQuality.toInt() == 50), onClick = { thumbQuality = 50f }, label = { Text("軽量 (50%)", style = FurimaTheme.textRoles.caption) })
                        FilterChip(selected = (thumbQuality.toInt() == 75), onClick = { thumbQuality = 75f }, label = { Text("標準 (75%)", style = FurimaTheme.textRoles.caption) })
                        FilterChip(selected = (thumbQuality.toInt() == 90), onClick = { thumbQuality = 90f }, label = { Text("高画質 (90%)", style = FurimaTheme.textRoles.caption) })
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text("サムネイル最大解像度", fontWeight = FontWeight.SemiBold, style = FurimaTheme.textRoles.bodySmall)
                    Spacer(modifier = Modifier.height(4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = (thumbDim == 320), onClick = { thumbDim = 320 }, label = { Text("小 (320px)", style = FurimaTheme.textRoles.caption) })
                        FilterChip(selected = (thumbDim == 480), onClick = { thumbDim = 480 }, label = { Text("中 (480px・推奨)", style = FurimaTheme.textRoles.caption) })
                        FilterChip(selected = (thumbDim == 640), onClick = { thumbDim = 640 }, label = { Text("大 (640px)", style = FurimaTheme.textRoles.caption) })
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "容量シミュレーション & 端末内使用量",
                                fontWeight = FontWeight.Bold,
                                style = FurimaTheme.textRoles.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "現在の端末内サムネイル: ${storageStats.thumbnailCount}枚 (${formatStorageBytes(storageStats.thumbnailTotalBytes)}) / 原本: ${storageStats.originalCount}枚 (${formatStorageBytes(storageStats.originalTotalBytes)})",
                                style = FurimaTheme.textRoles.caption,
                                modifier = Modifier.testTag("thumbnail_storage_usage_text")
                            )
                            val estKb = String.format(Locale.JAPAN, "%.1f", compressionEstimate.estimatedBytes / 1024.0)
                            val baseKb = String.format(Locale.JAPAN, "%.1f", compressionEstimate.baselineBytes / 1024.0)
                            val sourceLabel = if (compressionEstimate.usedExistingPhoto) "端末内写真試算" else "標準テスト画像試算"
                            Text(
                                text = "現在設定での1枚あたり目安サイズ (${sourceLabel}): 約 ${estKb} KB（高画質 ${baseKb} KB 比 ${compressionEstimate.reductionPercent}%削減）",
                                style = FurimaTheme.textRoles.caption,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.testTag("thumbnail_estimated_size_text")
                            )
                            Text(
                                text = "※設定変更は「設定を保存する」後に新しく登録・撮影する写真から適用されます",
                                style = FurimaTheme.textRoles.caption,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                            )
                        }
                    }
                }
            }

            // 設定保存ボタン
            Button(
                onClick = {
                    val fee = (feeRateText.toIntOrNull() ?: 5).coerceAtLeast(0)
                    val shipping = (shippingCostText.toIntOrNull() ?: 210).coerceAtLeast(0)
                    val expense = (expenseCostText.toIntOrNull() ?: 55).coerceAtLeast(0)

                    persistSettingsNow(
                        targetPresets = presetsList.toList(),
                        targetActiveId = activePresetId,
                        targetFee = fee,
                        targetShipping = shipping,
                        targetExpense = expense,
                        targetTitleTemplates = titleTemplatesList.toList(),
                        targetDescTemplates = descriptionTemplatesList.toList()
                    )
                    Toast.makeText(context, "設定を保存しました", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("save_settings_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("設定を保存する", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
            }

            // 最下部：Android Studio同期バージョン表記
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "Remix フリマ出品・売上管理",
                        style = FurimaTheme.textRoles.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                    Text(
                        // AUDIT-015: Build 100 到達時の % 100 桁戻りを防ぐため versionCode をそのまま表示する
                        text = "バージョン $versionName (Build $versionCode)",
                        style = FurimaTheme.textRoles.caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    )
                }
            }
        }
    }
}
