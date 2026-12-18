package com.example.myapplication.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.myapplication.data.local.FeePreset
import com.example.myapplication.ui.theme.FurimaTheme
import java.util.Calendar
import java.util.TimeZone

// Phase 1b (Step 1-5): ストア選択 UI の共有部品。
// ストアは完全任意 (未選択・空でもエラーにしない: 計画書 注記8)。

/**
 * プリセットの実効ストアID。storeId が入っていればそれ、空なら isStore の場合のみ自身の id。
 * DefaultSettings 内の private 実装と同じ判定 (Gson 旧JSON由来の実行時 null にも落ちない)。
 */
internal fun FeePreset.effectiveStoreIdOrEmpty(): String =
    if (storeId.isNullOrBlank()) {
        if (isStore) id.orEmpty() else ""
    } else {
        storeId
    }

/** "#EF4444" 形式の Hex 色を Color へ。空・不正形式は null (デフォルト色で表示)。 */
internal fun parseStoreColorOrNull(hex: String?): Color? {
    val raw = hex?.trim()?.removePrefix("#") ?: return null
    if (raw.length != 6) return null
    val value = raw.toLongOrNull(16) ?: return null
    return Color(0xFF000000L or value)
}

@Composable
private fun StoreColorDot(hex: String?) {
    val color = parseStoreColorOrNull(hex) ?: return
    Box(
        modifier = Modifier
            .size(10.dp)
            .clip(CircleShape)
            .background(color)
    )
    Spacer(modifier = Modifier.width(6.dp))
}

/**
 * 出品中ストアの複数選択チップ群 (ストアプリセットから生成)。
 * プリセットに無い選択済みID (削除済みストア等) もチップとして残し、外せるようにする。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ListedStoresFilterChips(
    storePresets: List<FeePreset>,
    selectedStoreIds: List<String>,
    onToggleStore: (String) -> Unit,
    testTagPrefix: String
) {
    val presetStoreIds = storePresets.map { it.effectiveStoreIdOrEmpty() }.filter { it.isNotBlank() }
    val unknownSelectedIds = selectedStoreIds.filter { it.isNotBlank() && it !in presetStoreIds }
    if (storePresets.isEmpty() && unknownSelectedIds.isEmpty()) {
        Text(
            text = "ストアとして登録されたプリセットがありません（設定画面で登録できます）",
            style = FurimaTheme.textRoles.caption,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        storePresets.forEach { preset ->
            val storeId = preset.effectiveStoreIdOrEmpty()
            if (storeId.isBlank()) return@forEach
            FilterChip(
                selected = storeId in selectedStoreIds,
                onClick = { onToggleStore(storeId) },
                label = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StoreColorDot(preset.storeColor)
                        Text(preset.name, style = FurimaTheme.textRoles.caption)
                    }
                },
                modifier = Modifier.testTag("${testTagPrefix}_$storeId")
            )
        }
        unknownSelectedIds.forEach { storeId ->
            FilterChip(
                selected = true,
                onClick = { onToggleStore(storeId) },
                label = { Text(storeId, style = FurimaTheme.textRoles.caption) },
                modifier = Modifier.testTag("${testTagPrefix}_$storeId")
            )
        }
    }
}

/**
 * 成約ストアの単一選択チップ群。「未選択」チップで空に戻せる (完全任意)。
 * プリセットに無い選択済みIDもチップとして残す。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SoldStoreFilterChips(
    storePresets: List<FeePreset>,
    selectedStoreId: String,
    onSelectStore: (String) -> Unit,
    testTagPrefix: String,
    // ダイアログ側が未知候補チップを別途描画する場合は false にして二重表示を防ぐ
    showUnknownSelectedChip: Boolean = true
) {
    val presetStoreIds = storePresets.map { it.effectiveStoreIdOrEmpty() }.filter { it.isNotBlank() }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        FilterChip(
            selected = selectedStoreId.isBlank(),
            onClick = { onSelectStore("") },
            label = { Text("未選択", style = FurimaTheme.textRoles.caption) },
            modifier = Modifier.testTag("${testTagPrefix}_none")
        )
        storePresets.forEach { preset ->
            val storeId = preset.effectiveStoreIdOrEmpty()
            if (storeId.isBlank()) return@forEach
            FilterChip(
                selected = selectedStoreId == storeId,
                onClick = { onSelectStore(storeId) },
                label = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StoreColorDot(preset.storeColor)
                        Text(preset.name, style = FurimaTheme.textRoles.caption)
                    }
                },
                modifier = Modifier.testTag("${testTagPrefix}_$storeId")
            )
        }
        if (showUnknownSelectedChip && selectedStoreId.isNotBlank() && selectedStoreId !in presetStoreIds) {
            FilterChip(
                selected = true,
                onClick = { onSelectStore(selectedStoreId) },
                label = { Text(selectedStoreId, style = FurimaTheme.textRoles.caption) },
                modifier = Modifier.testTag("${testTagPrefix}_$selectedStoreId")
            )
        }
    }
}

/**
 * 複数ストア出品中の商品を売却系へ変更する際の「成約したストアを選択」ダイアログ。
 * 選択は任意で、「未選択」のまま確定しても進める。キャンセル時はステータス変更自体を行わない。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SoldStoreSelectDialog(
    storePresets: List<FeePreset>,
    candidateStoreIds: List<String>,
    resolveStoreName: (String) -> String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedStoreId by remember { mutableStateOf("") }
    // 候補は出品中ストアに絞る (プリセットに無いIDは名前解決だけしてチップ表示する)
    val candidatePresets = storePresets.filter { it.effectiveStoreIdOrEmpty() in candidateStoreIds }
    val unknownCandidateIds = candidateStoreIds.filter { id ->
        candidatePresets.none { it.effectiveStoreIdOrEmpty() == id }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("成約したストアを選択", style = FurimaTheme.textRoles.title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "複数のストアに出品中です。成約したストアを選んでください（任意・未選択でも変更できます）。",
                    style = FurimaTheme.textRoles.body
                )
                SoldStoreFilterChips(
                    storePresets = candidatePresets,
                    selectedStoreId = selectedStoreId,
                    onSelectStore = { selectedStoreId = it },
                    testTagPrefix = "sold_store_select_chip",
                    // 未知候補は下の FlowRow で描画するためこちらでは出さない (二重表示防止)
                    showUnknownSelectedChip = false
                )
                if (unknownCandidateIds.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        unknownCandidateIds.forEach { storeId ->
                            FilterChip(
                                selected = selectedStoreId == storeId,
                                onClick = { selectedStoreId = storeId },
                                label = { Text(resolveStoreName(storeId), style = FurimaTheme.textRoles.caption) },
                                modifier = Modifier.testTag("sold_store_select_chip_$storeId")
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(selectedStoreId) },
                modifier = Modifier.testTag("sold_store_select_confirm")
            ) {
                Text("変更する")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("sold_store_select_cancel")
            ) {
                Text("キャンセル")
            }
        }
    )
}

/** ローカル日付 (年月日) を DatePicker の初期値形式 (UTC 0時) へ変換する。 */
internal fun utcMidnightMillisForLocalDate(millis: Long): Long {
    val local = Calendar.getInstance().apply { timeInMillis = millis }
    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
    }
    return utc.timeInMillis
}

/**
 * DatePicker で選んだ日付 (UTC 0時) と、既存値の時刻 (時分秒) を合成する。
 * 既存値が無い (null / 0以下) 場合は現在時刻の時分秒を使う。
 */
internal fun mergePickedDateKeepingTime(baseMillis: Long?, pickedUtcMillis: Long): Long {
    val pickedUtc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        timeInMillis = pickedUtcMillis
    }
    val base = Calendar.getInstance().apply {
        timeInMillis = if (baseMillis != null && baseMillis > 0L) baseMillis else System.currentTimeMillis()
    }
    val merged = Calendar.getInstance().apply {
        clear()
        set(
            pickedUtc.get(Calendar.YEAR),
            pickedUtc.get(Calendar.MONTH),
            pickedUtc.get(Calendar.DAY_OF_MONTH),
            base.get(Calendar.HOUR_OF_DAY),
            base.get(Calendar.MINUTE),
            base.get(Calendar.SECOND)
        )
        set(Calendar.MILLISECOND, base.get(Calendar.MILLISECOND))
    }
    return merged.timeInMillis
}

/**
 * 売却日選択ダイアログ (Material 3 DatePicker)。日付だけを選び、時刻は既存値を保持する。
 * [initialMillis] が null / 0以下なら今日を初期表示し、確定時は現在時刻を合成する。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SoldDatePickerDialog(
    initialMillis: Long?,
    onDateSelected: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val initial = if (initialMillis != null && initialMillis > 0L) initialMillis else System.currentTimeMillis()
    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = utcMidnightMillisForLocalDate(initial)
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val picked = datePickerState.selectedDateMillis
                    if (picked != null) {
                        onDateSelected(mergePickedDateKeepingTime(initialMillis, picked))
                    } else {
                        onDismiss()
                    }
                },
                modifier = Modifier.testTag("sold_date_picker_confirm")
            ) {
                Text("決定")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("sold_date_picker_cancel")
            ) {
                Text("キャンセル")
            }
        }
    ) {
        DatePicker(state = datePickerState, showModeToggle = false)
    }
}
