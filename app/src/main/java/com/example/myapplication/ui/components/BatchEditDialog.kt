package com.example.myapplication.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.myapplication.data.BatchEditSpec
import com.example.myapplication.ui.theme.FurimaTheme
import com.example.myapplication.data.BatchPriceMode
import com.example.myapplication.data.local.DefaultSettings
import com.example.myapplication.data.local.ItemWithPhotos
import com.example.myapplication.data.local.statusLabelOf
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BatchEditDialog(
    selectedItems: List<ItemWithPhotos>,
    defaultSettings: DefaultSettings,
    onDismiss: () -> Unit,
    onConfirm: (BatchEditSpec) -> Unit
) {
    var enableStatus by remember { mutableStateOf(false) }
    var selectedStatus by remember { mutableStateOf("LISTED") }

    var enableCostPreset by remember { mutableStateOf(false) }
    var useDefaultSettings by remember { mutableStateOf(true) }
    var selectedPresetId by remember { mutableStateOf(defaultSettings.activePresetId) }

    var enablePrice by remember { mutableStateOf(false) }
    var priceMode by remember { mutableStateOf(BatchPriceMode.DELTA_YEN) }
    var isNegativeDelta by remember { mutableStateOf(true) }
    var priceValueText by remember { mutableStateOf("100") }

    // Phase 1b (Step 1-5): 売却日・出品ストア・成約ストア・原価の一括変更 (すべて完全任意)
    var enableSoldAt by remember { mutableStateOf(false) }
    var batchSoldAtMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    var showBatchSoldDatePicker by remember { mutableStateOf(false) }
    var enableListedStores by remember { mutableStateOf(false) }
    var batchListedStoreIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var enableSoldStore by remember { mutableStateOf(false) }
    var batchSoldStore by remember { mutableStateOf("") }
    var enableCostPrice by remember { mutableStateOf(false) }
    var batchCostPriceText by remember { mutableStateOf("") }

    val formatter = remember { NumberFormat.getCurrencyInstance(Locale.JAPAN) }
    val selectedPreset = defaultSettings.presets.firstOrNull { it.id == selectedPresetId }
        ?: defaultSettings.presets.firstOrNull()

    val parsedAbsValue = priceValueText.toIntOrNull()?.coerceAtLeast(0) ?: 0
    val signedPriceValue = when (priceMode) {
        BatchPriceMode.NONE -> 0
        BatchPriceMode.FIXED -> parsedAbsValue
        BatchPriceMode.DELTA_YEN, BatchPriceMode.DELTA_PERCENT -> if (isNegativeDelta) -parsedAbsValue else parsedAbsValue
    }

    val effectiveSpec = BatchEditSpec(
        newStatus = if (enableStatus) selectedStatus else null,
        applyCostPreset = enableCostPreset,
        useCustomSettings = if (enableCostPreset) !useDefaultSettings else false,
        feeRatePercent = if (!useDefaultSettings && selectedPreset != null) selectedPreset.feeRatePercent else defaultSettings.defaultFeeRatePercent,
        shippingCost = if (!useDefaultSettings && selectedPreset != null) selectedPreset.shippingCost else defaultSettings.defaultShippingCost,
        expenseCost = if (!useDefaultSettings && selectedPreset != null) selectedPreset.expenseCost else defaultSettings.defaultExpenseCost,
        priceMode = if (enablePrice) priceMode else BatchPriceMode.NONE,
        priceValue = signedPriceValue,
        // Phase 1b: enable* が true の項目だけ反映される (売却日・成約ストアは売却系アイテムのみ)
        soldAtMillis = if (enableSoldAt) batchSoldAtMillis else null,
        enableSoldAt = enableSoldAt,
        listedStores = if (enableListedStores) batchListedStoreIds.joinToString(",") else null,
        enableListedStores = enableListedStores,
        soldStore = if (enableSoldStore) batchSoldStore else null,
        enableSoldStore = enableSoldStore,
        costPrice = if (enableCostPrice) {
            batchCostPriceText.trim().toIntOrNull()?.coerceAtLeast(0) ?: 0
        } else {
            null
        },
        enableCostPrice = enableCostPrice
    )

    val hasAnyChange = enableStatus || enableCostPreset || enablePrice ||
        enableSoldAt || enableListedStores || enableSoldStore || enableCostPrice
    val sampleItem = selectedItems.firstOrNull()?.item

    // Phase 1b: 一括売却日の選択 (日付だけ選び、時刻は現在の選択値を保持する)
    if (showBatchSoldDatePicker) {
        SoldDatePickerDialog(
            initialMillis = batchSoldAtMillis,
            onDateSelected = { picked ->
                batchSoldAtMillis = picked
                showBatchSoldDatePicker = false
            },
            onDismiss = { showBatchSoldDatePicker = false }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "一括編集 (${selectedItems.size}件)",
                fontWeight = FontWeight.Bold,
                style = FurimaTheme.textRoles.title
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "ONにした項目だけを上書きします（OFFの項目は元の値を保持）。",
                    style = FurimaTheme.textRoles.caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // 1. ステータス変更
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("ステータスを変更", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
                            Switch(
                                checked = enableStatus,
                                onCheckedChange = { enableStatus = it },
                                modifier = Modifier.testTag("batch_edit_status_switch")
                            )
                        }
                        if (enableStatus) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf("LISTED" to "出品中", "DRAFT" to "下書き中", "DRAFT_DONE" to "下書き済み", "SHIPPING" to "発送準備中", "SOLD" to "売却済").forEach { (code, label) ->
                                    FilterChip(
                                        selected = selectedStatus == code,
                                        onClick = { selectedStatus = code },
                                        label = { Text(label, style = FurimaTheme.textRoles.caption) }
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. 送料・手数料プリセット適用
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("費用プリセットを適用", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
                            Switch(
                                checked = enableCostPreset,
                                onCheckedChange = { enableCostPreset = it },
                                modifier = Modifier.testTag("batch_edit_preset_switch")
                            )
                        }
                        if (enableCostPreset) {
                            Spacer(modifier = Modifier.height(6.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                FilterChip(
                                    selected = useDefaultSettings,
                                    onClick = { useDefaultSettings = true },
                                    label = { Text("基本設定に従う", style = FurimaTheme.textRoles.caption) }
                                )
                                defaultSettings.presets.forEach { preset ->
                                    FilterChip(
                                        selected = !useDefaultSettings && selectedPresetId == preset.id,
                                        onClick = {
                                            useDefaultSettings = false
                                            selectedPresetId = preset.id
                                        },
                                        label = {
                                            Text(
                                                "${preset.name} (${preset.feeRatePercent}%/¥${preset.shippingCost})",
                                                style = FurimaTheme.textRoles.caption
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // 3. 販売価格調整 (0円未満クランプ)
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("価格を一括変更", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
                            Switch(
                                checked = enablePrice,
                                onCheckedChange = { enablePrice = it },
                                modifier = Modifier.testTag("batch_edit_price_switch")
                            )
                        }
                        if (enablePrice) {
                            Spacer(modifier = Modifier.height(6.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(
                                    selected = priceMode == BatchPriceMode.DELTA_YEN,
                                    onClick = { priceMode = BatchPriceMode.DELTA_YEN },
                                    label = { Text("±金額 (円)", style = FurimaTheme.textRoles.caption) }
                                )
                                FilterChip(
                                    selected = priceMode == BatchPriceMode.DELTA_PERCENT,
                                    onClick = { priceMode = BatchPriceMode.DELTA_PERCENT },
                                    label = { Text("±割合 (%)", style = FurimaTheme.textRoles.caption) }
                                )
                                FilterChip(
                                    selected = priceMode == BatchPriceMode.FIXED,
                                    onClick = { priceMode = BatchPriceMode.FIXED },
                                    label = { Text("固定額に設定", style = FurimaTheme.textRoles.caption) }
                                )
                            }
                            if (priceMode != BatchPriceMode.FIXED) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FilterChip(
                                        selected = isNegativeDelta,
                                        onClick = { isNegativeDelta = true },
                                        label = { Text("値下げ (-)", style = FurimaTheme.textRoles.caption) }
                                    )
                                    FilterChip(
                                        selected = !isNegativeDelta,
                                        onClick = { isNegativeDelta = false },
                                        label = { Text("値上げ (+)", style = FurimaTheme.textRoles.caption) }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedTextField(
                                value = priceValueText,
                                onValueChange = { input ->
                                    if (input.all { it.isDigit() }) priceValueText = input
                                },
                                label = {
                                    Text(
                                        when (priceMode) {
                                            BatchPriceMode.FIXED -> "統一価格 (円)"
                                            BatchPriceMode.DELTA_PERCENT -> if (isNegativeDelta) "値下げ率 (%)" else "値上げ率 (%)"
                                            else -> if (isNegativeDelta) "値下げ額 (円)" else "値上げ額 (円)"
                                        }
                                    )
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("batch_edit_price_input")
                            )
                            Text(
                                text = "※ 変更後の価格が 0円未満になる場合は 0円に自動調整されます",
                                style = FurimaTheme.textRoles.caption,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // 4. Phase 1b: 売却日一括変更 (売却系アイテムのみ反映)
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("売却日を変更", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
                            Switch(
                                checked = enableSoldAt,
                                onCheckedChange = { enableSoldAt = it },
                                modifier = Modifier.testTag("batch_edit_sold_at_switch")
                            )
                        }
                        if (enableSoldAt) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.JAPAN)
                                        .format(Date(batchSoldAtMillis)),
                                    style = FurimaTheme.textRoles.body,
                                    modifier = Modifier.testTag("batch_edit_sold_at_value")
                                )
                                OutlinedButton(
                                    onClick = { showBatchSoldDatePicker = true },
                                    modifier = Modifier.testTag("batch_edit_sold_at_button")
                                ) {
                                    Text("売却日を選択", style = FurimaTheme.textRoles.bodySmall)
                                }
                            }
                            Text(
                                text = "※ 売却済み・発送準備中の商品にのみ反映されます",
                                style = FurimaTheme.textRoles.caption,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // 5. Phase 1b: 出品ストア一括変更 (複数選択・未選択で適用すると空になる)
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("出品ストアを変更", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
                            Switch(
                                checked = enableListedStores,
                                onCheckedChange = { enableListedStores = it },
                                modifier = Modifier.testTag("batch_edit_listed_stores_switch")
                            )
                        }
                        if (enableListedStores) {
                            Spacer(modifier = Modifier.height(6.dp))
                            ListedStoresFilterChips(
                                storePresets = defaultSettings.storePresets(),
                                selectedStoreIds = batchListedStoreIds,
                                onToggleStore = { storeId ->
                                    batchListedStoreIds = if (storeId in batchListedStoreIds) {
                                        batchListedStoreIds - storeId
                                    } else {
                                        batchListedStoreIds + storeId
                                    }
                                },
                                testTagPrefix = "batch_edit_listed_store_chip"
                            )
                            Text(
                                text = "※ 未選択のまま適用すると全商品の出品ストアが空になります",
                                style = FurimaTheme.textRoles.caption,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // 6. Phase 1b: 成約ストア一括変更 (売却系アイテムのみ反映・未選択はクリア)
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("成約ストアを変更", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
                            Switch(
                                checked = enableSoldStore,
                                onCheckedChange = { enableSoldStore = it },
                                modifier = Modifier.testTag("batch_edit_sold_store_switch")
                            )
                        }
                        if (enableSoldStore) {
                            Spacer(modifier = Modifier.height(6.dp))
                            SoldStoreFilterChips(
                                storePresets = defaultSettings.storePresets(),
                                selectedStoreId = batchSoldStore,
                                onSelectStore = { batchSoldStore = it },
                                testTagPrefix = "batch_edit_sold_store_chip"
                            )
                            Text(
                                text = "※ 売却済み・発送準備中の商品にのみ反映されます（未選択はクリア）",
                                style = FurimaTheme.textRoles.caption,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // 7. Phase 1b: 仕入れ原価一括変更 (空欄は 0 円)
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("仕入れ原価を変更", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
                            Switch(
                                checked = enableCostPrice,
                                onCheckedChange = { enableCostPrice = it },
                                modifier = Modifier.testTag("batch_edit_cost_price_switch")
                            )
                        }
                        if (enableCostPrice) {
                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedTextField(
                                value = batchCostPriceText,
                                onValueChange = { input ->
                                    if (input.all { it.isDigit() }) batchCostPriceText = input
                                },
                                label = { Text("仕入れ原価 (円・空欄は0)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("batch_edit_cost_price_input")
                            )
                        }
                    }
                }

                // 適用前サンプルプレビュー
                if (sampleItem != null && hasAnyChange) {
                    val previewNewPrice = when (effectiveSpec.priceMode) {
                        BatchPriceMode.NONE -> sampleItem.price
                        BatchPriceMode.FIXED -> effectiveSpec.priceValue.coerceAtLeast(0)
                        BatchPriceMode.DELTA_YEN -> (sampleItem.price + effectiveSpec.priceValue).coerceAtLeast(0)
                        BatchPriceMode.DELTA_PERCENT -> (sampleItem.price + (sampleItem.price * effectiveSpec.priceValue) / 100).coerceAtLeast(0)
                    }
                    val beforeStatus = statusLabelOf(sampleItem.status)
                    val afterStatus = statusLabelOf(effectiveSpec.newStatus ?: sampleItem.status)
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "変更サンプル（先頭1件：${sampleItem.title.ifBlank { "無題" }}）",
                                style = FurimaTheme.textRoles.caption,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "状態：$beforeStatus ➔ $afterStatus ／ 価格：${formatter.format(sampleItem.price)} ➔ ${formatter.format(previewNewPrice)}",
                                style = FurimaTheme.textRoles.caption,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(effectiveSpec) },
                enabled = hasAnyChange,
                modifier = Modifier.testTag("confirm_batch_edit_button")
            ) {
                Text("${selectedItems.size}件に適用")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("キャンセル")
            }
        }
    )
}
