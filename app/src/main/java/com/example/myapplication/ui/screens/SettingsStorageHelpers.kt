package com.example.myapplication.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.myapplication.data.local.TextTemplate
import com.example.myapplication.ui.components.parseStoreColorOrNull
import com.example.myapplication.ui.theme.FurimaTheme
import java.util.Locale

internal enum class TemplateCategory { TITLE, DESCRIPTION, PROMPT }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SectionTemplateDropdown(
    title: String,
    templates: List<TextTemplate>,
    selectedTemplate: TextTemplate?,
    onSelectTemplate: (TextTemplate?) -> Unit,
    onAddClick: () -> Unit,
    onEditClick: (TextTemplate) -> Unit,
    onDeleteClick: (TextTemplate) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("$title (${templates.size}件)", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
            OutlinedButton(
                onClick = onAddClick,
                modifier = Modifier.testTag("add_${title}_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("追加", style = FurimaTheme.textRoles.bodySmall)
            }
        }

        if (templates.isEmpty()) {
            Text(
                text = "※ 未登録です",
                style = FurimaTheme.textRoles.caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
            )
        } else {
            ExposedDropdownMenuBox(
                expanded = expanded,
                onExpandedChange = { expanded = !expanded },
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = selectedTemplate?.name ?: "テンプレートを選択...",
                    onValueChange = {},
                    readOnly = true,
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor()
                )
                ExposedDropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false }
                ) {
                    templates.forEach { tpl ->
                        DropdownMenuItem(
                            text = { Text(tpl.name, style = FurimaTheme.textRoles.bodySmall) },
                            onClick = {
                                onSelectTemplate(tpl)
                                expanded = false
                            }
                        )
                    }
                }
            }

            if (selectedTemplate != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = selectedTemplate.content,
                            style = FurimaTheme.textRoles.caption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = { onEditClick(selectedTemplate) }) {
                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(2.dp))
                                Text("編集", style = FurimaTheme.textRoles.caption)
                            }
                            TextButton(
                                onClick = { onDeleteClick(selectedTemplate) },
                                colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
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

internal fun formatStorageBytes(bytes: Long): String {
    return when {
        bytes >= 1024L * 1024L -> String.format(Locale.JAPAN, "%.2f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.JAPAN, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}

// Phase 1b (Step 1-5): プリセット追加・編集ダイアログのストア属性フィールド。
// ストアカラーの候補 (空 = なし)。既存プリセットの色 (#EF4444 等) も候補に含める。
internal val storeColorOptions: List<Pair<String, String>> = listOf(
    "" to "なし",
    "#EF4444" to "赤",
    "#2563EB" to "青",
    "#059669" to "緑",
    "#EA580C" to "橙",
    "#7C3AED" to "紫",
    "#DB2777" to "桃",
    "#64748B" to "灰"
)

/**
 * 「出品・成約ストアとして使用」Switch と任意カラー選択チップ。
 * [isLastStore] が true のとき (他にストアが無い) は Switch を無効化しヒントを出す。
 * 全ストアOFFで保存すると正規化 (normalizeFeePresets) で自動昇格して戻ってしまうため。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PresetStoreFields(
    isStore: Boolean,
    onIsStoreChange: (Boolean) -> Unit,
    isLastStore: Boolean,
    storeColor: String,
    onStoreColorChange: (String) -> Unit,
    testTagPrefix: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("出品・成約ストアとして使用", style = FurimaTheme.textRoles.body)
            Text(
                text = "ONにすると商品の出品ストア・成約ストアの選択肢に表示されます",
                style = FurimaTheme.textRoles.caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = isStore,
            onCheckedChange = { checked ->
                // 最後の1件のストアは外せない (保存時正規化で自動昇格して戻るため)
                if (checked || !isLastStore) onIsStoreChange(checked)
            },
            enabled = !isLastStore,
            modifier = Modifier.testTag("${testTagPrefix}_is_store_switch")
        )
    }
    if (isLastStore) {
        Text(
            text = "※ 最後のストアのため外せません（ストアが0件になると保存時に自動で戻ります）",
            style = FurimaTheme.textRoles.caption,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag("${testTagPrefix}_last_store_hint")
        )
    }
    if (isStore) {
        Text(
            text = "ストアカラー (任意)",
            style = FurimaTheme.textRoles.caption,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // 候補に無い既存色 (PC側で設定された色など) も選択中として残し、落とさない
            val options = if (storeColor.isNotBlank() && storeColorOptions.none { it.first.equals(storeColor, ignoreCase = true) }) {
                storeColorOptions + (storeColor to storeColor)
            } else {
                storeColorOptions
            }
            options.forEach { (hex, label) ->
                FilterChip(
                    selected = hex.equals(storeColor, ignoreCase = true),
                    onClick = { onStoreColorChange(hex) },
                    label = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val dotColor = parseStoreColorOrNull(hex)
                            if (dotColor != null) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(label, style = FurimaTheme.textRoles.caption)
                        }
                    },
                    modifier = Modifier.testTag("${testTagPrefix}_store_color_${hex.ifBlank { "none" }}")
                )
            }
        }
    }
}
