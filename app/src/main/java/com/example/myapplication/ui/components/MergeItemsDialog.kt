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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.example.myapplication.data.local.DefaultSettings
import com.example.myapplication.ui.theme.FurimaTheme
import com.example.myapplication.data.local.ItemWithPhotos
import java.text.NumberFormat
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MergeItemsDialog(
    selectedItems: List<ItemWithPhotos>,
    defaultSettings: DefaultSettings,
    onDismiss: () -> Unit,
    onConfirm: (title: String, desc: String, price: Int, shipping: Int, feeRate: Int, expense: Int, itemIds: List<Int>) -> Unit
) {
    // ユーザーがダイアログ内で同梱品目を調整（削除）できるように管理
    val itemsList = remember { mutableStateListOf<ItemWithPhotos>().apply { addAll(selectedItems) } }

    val totalOriginalPrice = itemsList.sumOf { it.item.price }
    val totalChildCount = itemsList.sumOf { if (it.item.mergedChildCount > 0) it.item.mergedChildCount else 1 }
    val defaultTitle = "【まとめ買い】" + itemsList.joinToString("＋") { it.item.title }
    val defaultDesc = buildString {
        appendLine("まとめ買いご依頼品 (${totalChildCount}点) です。")
        appendLine("-------------------------")
        for (item in itemsList) {
            appendLine("・${item.item.title} (通常価格: ¥${item.item.price})")
        }
        appendLine("-------------------------")
        appendLine("よろしくお願いいたします。")
    }

    val defaultExpenseStr = (defaultSettings.defaultExpenseCost * itemsList.size).coerceAtLeast(100).toString()
    val initialCandidateIds = remember(selectedItems) { selectedItems.map { it.item.id } }

    var isTitleManuallyEdited by remember { mutableStateOf(false) }
    var isDescriptionManuallyEdited by remember { mutableStateOf(false) }
    var isPriceManuallyEdited by remember { mutableStateOf(false) }
    var isExpenseManuallyEdited by remember { mutableStateOf(false) }

    var titleFieldValue by remember { mutableStateOf(TextFieldValue(defaultTitle, TextRange(defaultTitle.length))) }
    var descriptionFieldValue by remember { mutableStateOf(TextFieldValue(defaultDesc, TextRange(defaultDesc.length))) }
    val title = titleFieldValue.text
    val description = descriptionFieldValue.text
    var priceText by remember { mutableStateOf(totalOriginalPrice.toString()) }
    var shippingText by remember { mutableStateOf("750") } // まとめて箱で送る想定
    var feeRateText by remember { mutableStateOf(defaultSettings.defaultFeeRatePercent.toString()) }
    var expenseText by remember { mutableStateOf(defaultExpenseStr) }

    val currentCandidateIds = itemsList.map { it.item.id }
    LaunchedEffect(currentCandidateIds) {
        if (!isTitleManuallyEdited) {
            titleFieldValue = TextFieldValue(defaultTitle, TextRange(defaultTitle.length))
        }
        if (!isDescriptionManuallyEdited) {
            descriptionFieldValue = TextFieldValue(defaultDesc, TextRange(defaultDesc.length))
        }
        if (!isPriceManuallyEdited) {
            priceText = totalOriginalPrice.toString()
        }
        if (!isExpenseManuallyEdited) {
            expenseText = defaultExpenseStr
        }
    }

    val candidateChanged = currentCandidateIds != initialCandidateIds
    val anyManualEdited = isTitleManuallyEdited || isDescriptionManuallyEdited || isPriceManuallyEdited || isExpenseManuallyEdited

    val formatter = NumberFormat.getCurrencyInstance(Locale.JAPAN)
    val inputPrice = priceText.toIntOrNull() ?: totalOriginalPrice
    val feeRate = feeRateText.toIntOrNull() ?: defaultSettings.defaultFeeRatePercent
    val shipping = shippingText.toIntOrNull() ?: 0
    val expense = expenseText.toIntOrNull() ?: 0

    val fee = (inputPrice * feeRate) / 100
    val finalProfit = (inputPrice - fee - shipping - expense).coerceAtLeast(0)

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(imageVector = Icons.Default.MergeType, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        },
        title = {
            Text(
                text = "選択した出品をまとめる (${totalChildCount}点)",
                fontWeight = FontWeight.Bold,
                style = FurimaTheme.textRoles.title
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "個別出品を1つのまとめ出品に統合します。作成されたまとめ商品は『出品中』として一覧に表示され、元の個別出品は履歴として保持され必要に応じて後からバラす（解除）ことも可能です。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(10.dp))

                // 同梱対象の商品リストカード
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text("📦 まとめ対象の商品一覧", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.bodySmall)
                        Spacer(modifier = Modifier.height(4.dp))
                        itemsList.forEach { itemWithPhotos ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "・${itemWithPhotos.item.title}",
                                    style = FurimaTheme.textRoles.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = formatter.format(itemWithPhotos.item.price),
                                    style = FurimaTheme.textRoles.bodySmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (itemsList.size > 2) {
                                    IconButton(
                                        onClick = { itemsList.remove(itemWithPhotos) },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = "削除", modifier = Modifier.size(16.dp), tint = Color.Gray)
                                    }
                                }
                            }
                        }
                        if (candidateChanged && anyManualEdited) {
                            Spacer(modifier = Modifier.height(4.dp))
                            TextButton(
                                onClick = {
                                    isTitleManuallyEdited = false
                                    isDescriptionManuallyEdited = false
                                    isPriceManuallyEdited = false
                                    isExpenseManuallyEdited = false
                                    titleFieldValue = TextFieldValue(defaultTitle, TextRange(defaultTitle.length))
                                    descriptionFieldValue = TextFieldValue(defaultDesc, TextRange(defaultDesc.length))
                                    priceText = totalOriginalPrice.toString()
                                    expenseText = defaultExpenseStr
                                },
                                modifier = Modifier.testTag("merge_regenerate_button")
                            ) {
                                Text("候補が変わったためテキスト・金額を再生成", style = FurimaTheme.textRoles.bodySmall)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // まとめ商品名
                OutlinedTextField(
                    value = titleFieldValue,
                    onValueChange = {
                        isTitleManuallyEdited = true
                        titleFieldValue = it
                    },
                    label = { Text("まとめ出品タイトル (必須)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("merge_title_input")
                )

                if (defaultSettings.titleTemplates.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        defaultSettings.titleTemplates.forEach { tpl ->
                            AssistChip(
                                onClick = {
                                    isTitleManuallyEdited = true
                                    titleFieldValue = insertMergeTemplateAtCursor(titleFieldValue, tpl.content)
                                },
                                label = { Text(tpl.name, style = FurimaTheme.textRoles.caption) },
                                modifier = Modifier.testTag("merge_insert_title_template_${tpl.id}")
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // まとめ商品説明文（自動生成テンプレート・編集可能）
                OutlinedTextField(
                    value = descriptionFieldValue,
                    onValueChange = {
                        isDescriptionManuallyEdited = true
                        descriptionFieldValue = it
                    },
                    label = { Text("まとめ商品説明文 (任意・自動生成テンプレート)") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth().testTag("merge_description_input")
                )

                if (defaultSettings.descriptionTemplates.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        defaultSettings.descriptionTemplates.forEach { tpl ->
                            AssistChip(
                                onClick = {
                                    isDescriptionManuallyEdited = true
                                    descriptionFieldValue = insertMergeTemplateAtCursor(descriptionFieldValue, tpl.content)
                                },
                                label = { Text(tpl.name, style = FurimaTheme.textRoles.caption) },
                                modifier = Modifier.testTag("merge_insert_desc_template_${tpl.id}")
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                val discount = (totalOriginalPrice - inputPrice).coerceAtLeast(0)
                // まとめ出品価格（手動自由入力）
                OutlinedTextField(
                    value = priceText,
                    onValueChange = {
                        isPriceManuallyEdited = true
                        priceText = it
                    },
                    label = { Text("まとめ出品価格 (円)") },
                    supportingText = {
                        Text(
                            text = "元商品の合計: ${formatter.format(totalOriginalPrice)}" +
                                    if (discount > 0) " (値引き額: -${formatter.format(discount)})" else ""
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("merge_price_input")
                )

                Spacer(modifier = Modifier.height(10.dp))

                // 送料の手動入力 ＆ ショートカットチップ
                OutlinedTextField(
                    value = shippingText,
                    onValueChange = { shippingText = it },
                    label = { Text("まとめ後の送料 (円 - 手動入力可)") },
                    supportingText = { Text("任意の送料を直接入力できます（チップでクイック入力）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("merge_shipping_input")
                )
                Spacer(modifier = Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = (shippingText == "210"), onClick = { shippingText = "210" }, label = { Text("210円 (ネコポス/ゆうパケ)", style = FurimaTheme.textRoles.caption) })
                    FilterChip(selected = (shippingText == "450"), onClick = { shippingText = "450" }, label = { Text("450円 (コンパクト)", style = FurimaTheme.textRoles.caption) })
                    FilterChip(selected = (shippingText == "750"), onClick = { shippingText = "750" }, label = { Text("750円 (60サイズ箱)", style = FurimaTheme.textRoles.caption) })
                    FilterChip(selected = (shippingText == "850"), onClick = { shippingText = "850" }, label = { Text("850円 (80サイズ箱)", style = FurimaTheme.textRoles.caption) })
                }

                Spacer(modifier = Modifier.height(10.dp))

                // 経費・梱包資材費の手動入力 ＆ ショートカットチップ
                OutlinedTextField(
                    value = expenseText,
                    onValueChange = {
                        isExpenseManuallyEdited = true
                        expenseText = it
                    },
                    label = { Text("梱包資材費・経費 (円 - 手動入力可)") },
                    supportingText = { Text("ダンボール代や緩衝材等の経費を直接入力できます") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("merge_expense_input")
                )
                Spacer(modifier = Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = (expenseText == "0"), onClick = { isExpenseManuallyEdited = true; expenseText = "0" }, label = { Text("0円", style = FurimaTheme.textRoles.caption) })
                    FilterChip(selected = (expenseText == "55"), onClick = { isExpenseManuallyEdited = true; expenseText = "55" }, label = { Text("55円", style = FurimaTheme.textRoles.caption) })
                    FilterChip(selected = (expenseText == "100"), onClick = { isExpenseManuallyEdited = true; expenseText = "100" }, label = { Text("100円 (箱代)", style = FurimaTheme.textRoles.caption) })
                    FilterChip(selected = (expenseText == "150"), onClick = { isExpenseManuallyEdited = true; expenseText = "150" }, label = { Text("150円 (箱+緩衝材)", style = FurimaTheme.textRoles.caption) })
                }

                Spacer(modifier = Modifier.height(10.dp))

                // 販売手数料率の手動入力 ＆ ショートカットチップ
                OutlinedTextField(
                    value = feeRateText,
                    onValueChange = { feeRateText = it },
                    label = { Text("販売手数料率 (%) - 手動入力可") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = (feeRateText == "5"), onClick = { feeRateText = "5" }, label = { Text("5% (PayPayフリマ等)", style = FurimaTheme.textRoles.caption) })
                    FilterChip(selected = (feeRateText == "10"), onClick = { feeRateText = "10" }, label = { Text("10% (メルカリ等)", style = FurimaTheme.textRoles.caption) })
                }

                Spacer(modifier = Modifier.height(14.dp))

                // 統合後利益プレビューカード
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "💰 まとめ売却の確定利益シミュレーション",
                            style = FurimaTheme.textRoles.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "売価 ${formatter.format(inputPrice)} - 手数料(${feeRate}%) ${formatter.format(fee)} - 送料 ${formatter.format(shipping)} - 経費 ${formatter.format(expense)}",
                            style = FurimaTheme.textRoles.caption,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "確定純利益: ${formatter.format(finalProfit)}",
                            style = FurimaTheme.textRoles.metric,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isNotBlank() && inputPrice > 0 && itemsList.isNotEmpty()) {
                        onConfirm(
                            title,
                            description,
                            inputPrice,
                            shipping,
                            feeRate,
                            expense,
                            itemsList.map { it.item.id }
                        )
                    }
                },
                enabled = title.isNotBlank() && inputPrice > 0 && itemsList.isNotEmpty(),
                modifier = Modifier.testTag("confirm_merge_button")
            ) {
                Text("統合して1ページにまとめる")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("キャンセル")
            }
        }
    )
}

private fun insertMergeTemplateAtCursor(current: TextFieldValue, insertText: String): TextFieldValue {
    val start = current.selection.min.coerceIn(0, current.text.length)
    val end = current.selection.max.coerceIn(0, current.text.length)
    val updatedText = current.text.substring(0, start) + insertText + current.text.substring(end)
    val newCursor = start + insertText.length
    return TextFieldValue(text = updatedText, selection = TextRange(newCursor))
}
