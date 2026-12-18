package com.example.myapplication.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MonetizationOn
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.myapplication.ui.theme.FurimaTheme
import com.example.myapplication.data.local.ItemWithPhotos
import com.example.myapplication.data.local.statusLabelOf
import com.example.myapplication.ui.FleaMarketViewModel
import com.example.myapplication.ui.ItemFilterSorter
import com.example.myapplication.ui.STORE_FILTER_ALL
import com.example.myapplication.ui.STORE_FILTER_UNSET
import com.example.myapplication.ui.SalesBreakdownRow
import com.example.myapplication.ui.TimeRange
import com.example.myapplication.ui.components.SoldDatePickerDialog
import com.example.myapplication.ui.components.effectiveStoreIdOrEmpty
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class PriceTierStats(
    val label: String,
    val minPrice: Int,
    val maxPrice: Int,
    var count: Int = 0,
    var totalSales: Int = 0,
    var totalProfit: Int = 0,
    val leadTimeDaysList: MutableList<Double> = mutableListOf()
) {
    val avgPrice: Int get() = if (count > 0) totalSales / count else 0
    val profitMargin: Int get() = if (totalSales > 0) ((totalProfit.toDouble() / totalSales) * 100).toInt() else 0
    val avgLeadTimeDays: Double get() = if (leadTimeDaysList.isNotEmpty()) leadTimeDaysList.average() else 0.0
}

private fun startOfDayMillis(millis: Long): Long = Calendar.getInstance().apply {
    timeInMillis = millis
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

private fun endOfDayMillis(millis: Long): Long = Calendar.getInstance().apply {
    timeInMillis = millis
    set(Calendar.HOUR_OF_DAY, 23)
    set(Calendar.MINUTE, 59)
    set(Calendar.SECOND, 59)
    set(Calendar.MILLISECOND, 999)
}.timeInMillis

private fun formatDateMillis(millis: Long?): String =
    if (millis == null || millis <= 0L) "未指定"
    else SimpleDateFormat("yyyy/MM/dd", Locale.JAPAN).format(Date(millis))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SalesAnalysisScreen(
    viewModel: FleaMarketViewModel,
    onNavigateToEdit: (Int) -> Unit = {},
    onNavigateToList: () -> Unit = {}
) {
    val context = LocalContext.current
    val itemsWithPhotos by viewModel.itemsWithPhotos.collectAsState()
    val defaultSettings by viewModel.defaultSettings.collectAsState()
    val timeRange by viewModel.timeRange.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val salesOptions by viewModel.salesFilterOptions.collectAsState()

    val formatter = remember { NumberFormat.getCurrencyInstance(Locale.JAPAN) }

    var showCustomStartPicker by remember { mutableStateOf(false) }
    var showCustomEndPicker by remember { mutableStateOf(false) }
    var showMissingSoldAtList by remember { mutableStateOf(false) }
    var showTaxCsvDialog by remember { mutableStateOf(false) }

    data class SalesSummaryComputed(
        val soldItems: List<ItemWithPhotos>,
        val missingSoldAtItems: List<ItemWithPhotos>,
        val totalSales: Int,
        val totalProfit: Int,
        val totalGrossProfit: Int,
        val totalFees: Int,
        val totalShipping: Int,
        val totalExpenses: Int,
        val totalCostPrice: Int,
        val totalPayoutEstimate: Int,
        val storeRows: List<SalesBreakdownRow>,
        val monthlyRows: List<SalesBreakdownRow>,
        val bundleItemCount: Int,
        val totalBundleDiscount: Int,
        val totalEstimatedShippingSaved: Int,
        val speedUnder1Day: Int,
        val speed1to3Days: Int,
        val speed4to7Days: Int,
        val speedOver8Days: Int,
        val tiers: List<PriceTierStats>,
        val overallAvgLeadDays: Double,
        val overallProfitMargin: Int,
        val mostPopularTier: PriceTierStats?,
        val highestRevenueTier: PriceTierStats?
    )

    val computed = remember(itemsWithPhotos, defaultSettings, timeRange, searchQuery, salesOptions) {
        // 集計は ItemFilterSorter に一元化する (注記1: raw利益 / 注記4: soldAt未設定は集計外)。
        val summary = ItemFilterSorter.computePeriodSalesSummary(
            items = itemsWithPhotos,
            settings = defaultSettings,
            range = timeRange,
            options = salesOptions,
            searchQuery = searchQuery
        )
        val sold = ItemFilterSorter.filterSoldItemsForSales(
            items = itemsWithPhotos,
            range = timeRange,
            options = salesOptions,
            searchQuery = searchQuery
        )
        val missing = ItemFilterSorter.missingSoldAtItems(
            items = itemsWithPhotos,
            options = salesOptions,
            searchQuery = searchQuery
        )
        val storeRows = ItemFilterSorter.computeStoreBreakdown(
            items = itemsWithPhotos,
            settings = defaultSettings,
            range = timeRange,
            options = salesOptions,
            searchQuery = searchQuery
        )
        val monthlyRows = ItemFilterSorter.computeMonthlyBreakdown(
            items = itemsWithPhotos,
            settings = defaultSettings,
            range = timeRange,
            options = salesOptions,
            searchQuery = searchQuery
        )

        var bCount = 0
        var bDiscount = 0
        var bShipSaved = 0
        val leadList = mutableListOf<Double>()
        var sUnder1 = 0
        var s1to3 = 0
        var s4to7 = 0
        var sOver8 = 0

        val tierList = listOf(
            PriceTierStats("〜¥999 (低価格)", 0, 999),
            PriceTierStats("¥1,000〜¥2,999 (ボリューム)", 1000, 2999),
            PriceTierStats("¥3,000〜¥4,999 (ミドル)", 3000, 4999),
            PriceTierStats("¥5,000〜¥9,999 (高価格)", 5000, 9999),
            PriceTierStats("¥10,000〜 (プレミアム)", 10000, Int.MAX_VALUE)
        )

        for (itemWithPhotos in sold) {
            val item = itemWithPhotos.item
            val price = if (item.soldPrice > 0) item.soldPrice else item.price
            val shipping = item.getEffectiveShippingCost(defaultSettings)
            // 価格帯の利益も原価控除後の純利益 (未クランプ) で揃える。
            val profit = item.getNetProfitRaw(defaultSettings)

            if (item.mergedChildCount > 1 || item.bundleLevel > 0) {
                bCount++
                bDiscount += item.discountAmount
                val estOriginalShipping = defaultSettings.defaultShippingCost * item.mergedChildCount
                val savedShipping = (estOriginalShipping - shipping).coerceAtLeast(0)
                bShipSaved += savedShipping
            }

            val soldTime = item.soldAt ?: continue
            val leadTimeMillis = (soldTime - item.createdAt).coerceAtLeast(0)
            val leadTimeDays = leadTimeMillis.toDouble() / (1000.0 * 60 * 60 * 24)
            leadList.add(leadTimeDays)

            if (leadTimeDays < 1.0) sUnder1++
            else if (leadTimeDays <= 3.0) s1to3++
            else if (leadTimeDays <= 7.0) s4to7++
            else sOver8++

            val matchedTier = tierList.find { price in it.minPrice..it.maxPrice }
            if (matchedTier != null) {
                matchedTier.count++
                matchedTier.totalSales += price
                matchedTier.totalProfit += profit
                matchedTier.leadTimeDaysList.add(leadTimeDays)
            }
        }

        val avgLead = if (leadList.isNotEmpty()) leadList.average() else 0.0
        val margin = if (summary.totalSales > 0) {
            ((summary.totalProfit.toDouble() / summary.totalSales) * 100).toInt()
        } else {
            0
        }
        val popular = tierList.filter { it.count > 0 }.maxByOrNull { it.count }
        val highestRev = tierList.filter { it.totalSales > 0 }.maxByOrNull { it.totalSales }

        SalesSummaryComputed(
            soldItems = sold,
            missingSoldAtItems = missing,
            totalSales = summary.totalSales,
            totalProfit = summary.totalProfit,
            totalGrossProfit = summary.totalGrossProfit,
            totalFees = summary.totalFees,
            totalShipping = summary.totalShipping,
            totalExpenses = summary.totalExpenses,
            totalCostPrice = summary.totalCostPrice,
            totalPayoutEstimate = summary.totalPayoutEstimate,
            storeRows = storeRows,
            monthlyRows = monthlyRows,
            bundleItemCount = bCount,
            totalBundleDiscount = bDiscount,
            totalEstimatedShippingSaved = bShipSaved,
            speedUnder1Day = sUnder1,
            speed1to3Days = s1to3,
            speed4to7Days = s4to7,
            speedOver8Days = sOver8,
            tiers = tierList,
            overallAvgLeadDays = avgLead,
            overallProfitMargin = margin,
            mostPopularTier = popular,
            highestRevenueTier = highestRev
        )
    }

    val soldItems = computed.soldItems
    val missingSoldAtItems = computed.missingSoldAtItems
    val totalSales = computed.totalSales
    val totalProfit = computed.totalProfit
    val tiers = computed.tiers
    val overallProfitMargin = computed.overallProfitMargin

    // ストア絞り込みチップ: 全ストア + 登録ストア + データ中にある未登録ID + 未設定
    val storeFilterChoices = remember(itemsWithPhotos, defaultSettings) {
        val choices = mutableListOf(STORE_FILTER_ALL to "全ストア")
        val presetIds = mutableSetOf<String>()
        for (preset in defaultSettings.storePresets()) {
            val storeId = preset.effectiveStoreIdOrEmpty()
            if (storeId.isNotBlank() && presetIds.add(storeId)) {
                choices.add(storeId to preset.name)
            }
        }
        val unknownIds = itemsWithPhotos
            .map { it.item.soldStore }
            .filter { it.isNotBlank() && it !in presetIds }
            .distinct()
            .sorted()
        for (storeId in unknownIds) {
            choices.add(storeId to defaultSettings.resolveStoreName(storeId).ifBlank { storeId })
        }
        choices.add(STORE_FILTER_UNSET to "未設定")
        choices.toList()
    }
    val selectedStoreLabel = storeFilterChoices
        .firstOrNull { it.first == salesOptions.selectedStoreFilter }?.second
        ?: salesOptions.selectedStoreFilter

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
                        text = "売上 & 価格帯・日数分析",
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
                .verticalScroll(rememberScrollState())
        ) {
            // 期間選択チップ (横スクロール可)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TimeRange.values().forEach { range ->
                    FilterChip(
                        selected = (timeRange == range),
                        onClick = {
                            if (range == TimeRange.CUSTOM &&
                                salesOptions.customStartMs == null && salesOptions.customEndMs == null
                            ) {
                                // 初回は今月1日〜今日を初期範囲にする
                                val now = System.currentTimeMillis()
                                val monthStart = Calendar.getInstance().apply {
                                    timeInMillis = now
                                    set(Calendar.DAY_OF_MONTH, 1)
                                }.timeInMillis
                                viewModel.setCustomRange(startOfDayMillis(monthStart), endOfDayMillis(now))
                            }
                            viewModel.setTimeRange(range)
                        },
                        label = {
                            Text(
                                range.label,
                                fontWeight = FontWeight.Bold,
                                style = FurimaTheme.textRoles.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier.testTag("sales_range_chip_${range.name}")
                    )
                }
            }

            if (timeRange == TimeRange.CUSTOM) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { showCustomStartPicker = true },
                        modifier = Modifier.weight(1f).testTag("sales_custom_start_button")
                    ) {
                        Text("開始: ${formatDateMillis(salesOptions.customStartMs)}", style = FurimaTheme.textRoles.bodySmall)
                    }
                    Text("〜", style = FurimaTheme.textRoles.body)
                    OutlinedButton(
                        onClick = { showCustomEndPicker = true },
                        modifier = Modifier.weight(1f).testTag("sales_custom_end_button")
                    ) {
                        Text("終了: ${formatDateMillis(salesOptions.customEndMs)}", style = FurimaTheme.textRoles.bodySmall)
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // ストア絞り込みチップ (横スクロール可)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                storeFilterChoices.forEach { (storeId, label) ->
                    FilterChip(
                        selected = (salesOptions.selectedStoreFilter == storeId),
                        onClick = { viewModel.setSelectedStoreFilter(storeId) },
                        label = {
                            Text(
                                label,
                                style = FurimaTheme.textRoles.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier.testTag("sales_store_chip_$storeId")
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            SalesToggleRow(
                label = "発送準備中も売上に含める",
                description = if (salesOptions.includeShippingInSales) {
                    "売却済み + 発送準備中で集計中"
                } else {
                    "売却済み (SOLD) のみで集計中"
                },
                checked = salesOptions.includeShippingInSales,
                onCheckedChange = { viewModel.setIncludeShippingInSales(it) },
                testTag = "sales_include_shipping_switch"
            )
            SalesToggleRow(
                label = "検索キーワードと連動",
                description = "一覧の検索ワードに一致する商品だけを集計します",
                checked = salesOptions.linkSearchQuery,
                onCheckedChange = { viewModel.setLinkSearchQueryToSales(it) },
                testTag = "sales_link_search_switch"
            )

            // キーワード連動インジケータ (誤認防止)
            if (searchQuery.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (salesOptions.linkSearchQuery) {
                                FurimaTheme.semanticColors.badgeInfoBg
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        )
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("sales_keyword_indicator"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (salesOptions.linkSearchQuery) {
                            FurimaTheme.semanticColors.badgeInfoFg
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (salesOptions.linkSearchQuery) {
                            "\"$searchQuery\" で集計中"
                        } else {
                            "検索ワード \"$searchQuery\" は集計に連動していません"
                        },
                        style = FurimaTheme.textRoles.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = if (salesOptions.linkSearchQuery) {
                            FurimaTheme.semanticColors.badgeInfoFg
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            // 売却日未設定の警告カード (注記4: 期間集計には含めていない)
            if (missingSoldAtItems.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showMissingSoldAtList = !showMissingSoldAtList }
                        .testTag("sales_missing_sold_at_card"),
                    colors = CardDefaults.cardColors(
                        containerColor = FurimaTheme.semanticColors.badgeWarningBg
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.WarningAmber,
                                contentDescription = null,
                                tint = FurimaTheme.semanticColors.badgeWarningFg,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "売却日未設定 ${missingSoldAtItems.size}件",
                                fontWeight = FontWeight.Bold,
                                style = FurimaTheme.textRoles.body,
                                color = FurimaTheme.semanticColors.badgeWarningFg
                            )
                        }
                        Text(
                            text = "売却日が未設定のため期間集計に含まれていません。タップで対象商品を表示します。",
                            style = FurimaTheme.textRoles.caption,
                            color = FurimaTheme.semanticColors.badgeWarningFg
                        )
                        if (showMissingSoldAtList) {
                            Spacer(modifier = Modifier.height(8.dp))
                            missingSoldAtItems.forEach { itemWithPhotos ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        // タッチターゲット 48dp 以上を確保する (レビュー是正)
                                        .heightIn(min = 48.dp)
                                        .clickable { onNavigateToEdit(itemWithPhotos.item.id) }
                                        .padding(vertical = 6.dp)
                                        .testTag("sales_missing_sold_at_item_${itemWithPhotos.item.id}"),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = itemWithPhotos.item.title.ifBlank { "(無題)" },
                                        style = FurimaTheme.textRoles.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${statusLabelOf(itemWithPhotos.item.status)} / 編集",
                                        style = FurimaTheme.textRoles.caption,
                                        color = FurimaTheme.semanticColors.badgeWarningFg
                                    )
                                }
                            }
                            TextButton(
                                onClick = { onNavigateToList() },
                                modifier = Modifier.testTag("sales_missing_sold_at_to_list")
                            ) {
                                Text("商品一覧で確認する")
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // ① 主要サマリーカード
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "📊 ${timeRange.label}の実績サマリー",
                            fontWeight = FontWeight.Bold,
                            style = FurimaTheme.textRoles.body,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.primary)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "利益率: $overallProfitMargin%",
                                color = MaterialTheme.colorScheme.onPrimary,
                                fontWeight = FontWeight.Bold,
                                style = FurimaTheme.textRoles.badge
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("総売上金額", style = FurimaTheme.textRoles.caption, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f))
                            Text(formatter.format(totalSales), style = FurimaTheme.textRoles.title, fontWeight = FontWeight.Bold)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("総純利益額 (原価控除後)", style = FurimaTheme.textRoles.caption, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f))
                            Text(
                                formatter.format(totalProfit),
                                style = FurimaTheme.textRoles.title,
                                fontWeight = FontWeight.Bold,
                                color = if (totalProfit < 0) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.2f))
                    Spacer(modifier = Modifier.height(8.dp))

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                        Text("売却点数: ${soldItems.size}点", fontWeight = FontWeight.SemiBold, style = FurimaTheme.textRoles.bodySmall)
                        Text(
                            "平均単価: ${if (soldItems.isNotEmpty()) formatter.format(totalSales / soldItems.size) else "¥0"}",
                            fontWeight = FontWeight.SemiBold,
                            style = FurimaTheme.textRoles.bodySmall
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.2f))
                    Spacer(modifier = Modifier.height(8.dp))

                    // 経費・手数料内訳の詳細 (手数料は実績優先の effectiveFee 合計)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("手数料合計: ${formatter.format(computed.totalFees)}", style = FurimaTheme.textRoles.metric, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                        Text("送料合計: ${formatter.format(computed.totalShipping)}", style = FurimaTheme.textRoles.metric, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                        Text("資材費合計: ${formatter.format(computed.totalExpenses)}", style = FurimaTheme.textRoles.metric, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("振込対象額目安: ${formatter.format(computed.totalPayoutEstimate)}", style = FurimaTheme.textRoles.metric, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                        Text("仕入れ原価: ${formatter.format(computed.totalCostPrice)}", style = FurimaTheme.textRoles.metric, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                        Text("粗利益: ${formatter.format(computed.totalGrossProfit)}", style = FurimaTheme.textRoles.metric, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // ② ストア別内訳カード
            Text("🏪 ストア別内訳", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "行をタップするとそのストアに絞り込みます。出品中は現在の在庫数です。",
                style = FurimaTheme.textRoles.caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    if (computed.storeRows.isEmpty()) {
                        Text(
                            "ストアの登録も売却データもまだありません。",
                            style = FurimaTheme.textRoles.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        computed.storeRows.forEachIndexed { index, row ->
                            SalesBreakdownRowView(
                                row = row,
                                formatter = formatter,
                                showListedCount = true,
                                selected = salesOptions.selectedStoreFilter == row.key,
                                onClick = { viewModel.setSelectedStoreFilter(row.key) }
                            )
                            if (index < computed.storeRows.size - 1) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 6.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // ③ 月別サマリーカード
            Text("🗓 月別サマリー", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
            Spacer(modifier = Modifier.height(8.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    if (computed.monthlyRows.isEmpty()) {
                        Text(
                            "対象期間の売却データがまだありません。",
                            style = FurimaTheme.textRoles.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        val visibleRows = computed.monthlyRows.take(12)
                        visibleRows.forEachIndexed { index, row ->
                            SalesBreakdownRowView(
                                row = row,
                                formatter = formatter,
                                showListedCount = false,
                                selected = false,
                                onClick = null
                            )
                            if (index < visibleRows.size - 1) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 6.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant
                                )
                            }
                        }
                        if (computed.monthlyRows.size > visibleRows.size) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                "全${computed.monthlyRows.size}ヶ月中、直近${visibleRows.size}ヶ月を表示しています。",
                                style = FurimaTheme.textRoles.caption,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

// ④ スマート・インサイト（人気ライン・売上No.1・平均日数・まとめ買い節約）
Text("💡 分析ハイライト", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
Spacer(modifier = Modifier.height(8.dp))

if (soldItems.isEmpty()) {
Card(
modifier = Modifier.fillMaxWidth(),
colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
) {
Text(
text = "${timeRange.label}の売却データがまだありません。売却済み商品が登録されると自動分析が表示されます。",
style = FurimaTheme.textRoles.bodySmall,
color = MaterialTheme.colorScheme.onSurfaceVariant,
modifier = Modifier.padding(14.dp)
)
}
} else {
if (computed.bundleItemCount > 0) {
InsightItemCard(
icon = Icons.Default.Star,
iconTint = MaterialTheme.colorScheme.primary,
title = "まとめ買い効果分析",
headline = "まとめ取引 ${computed.bundleItemCount}件 (送料節約: 推定${formatter.format(computed.totalEstimatedShippingSaved)})",
description = "まとめ値引き総額: ${formatter.format(computed.totalBundleDiscount)} / 配送をおまとめしたことで推定${formatter.format(computed.totalEstimatedShippingSaved)}の送料が節約されました"
)
Spacer(modifier = Modifier.height(8.dp))
}

val mostPopularTier = computed.mostPopularTier
if (mostPopularTier!= null) {
val countShare = if (soldItems.isNotEmpty()) (mostPopularTier.count * 100) / soldItems.size else 0
InsightItemCard(
icon = Icons.Default.LocalFireDepartment,
iconTint = FurimaTheme.semanticColors.statusShipping,
title = "一番人気（販売点数 No.1）",
headline = "",
description = "全体の ${countShare}%（${mostPopularTier.count}点）がこの価格帯で売れています"
)
Spacer(modifier = Modifier.height(8.dp))
}

val highestRevenueTier = computed.highestRevenueTier
if (highestRevenueTier!= null) {
val salesShare = if (totalSales > 0) ((highestRevenueTier.totalSales.toDouble() / totalSales) * 100).toInt() else 0
InsightItemCard(
icon = Icons.Default.MonetizationOn,
iconTint = FurimaTheme.semanticColors.profit,
title = "売上貢献度 No.1（総売上トップ）",
headline = "",
description = "売上 ${formatter.format(highestRevenueTier.totalSales)}（全体の ${salesShare}%）を稼ぎ出しています"
)
Spacer(modifier = Modifier.height(8.dp))
}

InsightItemCard(
icon = Icons.Default.Schedule,
iconTint = FurimaTheme.semanticColors.accentInfo,
title = "売却リードタイム（出品から成約まで）",
headline = String.format(Locale.JAPAN, "平均 %.1f 日", computed.overallAvgLeadDays),
description = "24時間以内の即売れ: ${computed.speedUnder1Day}件 (${if (soldItems.isNotEmpty()) (computed.speedUnder1Day * 100) / soldItems.size else 0}%) / 3日以内: ${computed.speed1to3Days}件"
)
}

Spacer(modifier = Modifier.height(18.dp))

// ⑤ 価格帯別の詳細分析テーブル ＆ 構成比バー
Text("🎯 価格帯別の売上・点数内訳", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
Spacer(modifier = Modifier.height(8.dp))

Card(
modifier = Modifier.fillMaxWidth(),
colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
shape = RoundedCornerShape(14.dp)
) {
Column(modifier = Modifier.padding(14.dp)) {
tiers.forEachIndexed { index, tier ->
val salesShare = if (totalSales > 0) tier.totalSales.toFloat() / totalSales.toFloat() else 0f
val countShare = if (soldItems.isNotEmpty()) (tier.count * 100) / soldItems.size else 0

Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
Row(
modifier = Modifier.fillMaxWidth(),
horizontalArrangement = Arrangement.SpaceBetween,
verticalAlignment = Alignment.CenterVertically
) {
Text(tier.label, fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.bodySmall)
Text(
"${tier.count}点 (${countShare}%)",
fontWeight = FontWeight.SemiBold,
style = FurimaTheme.textRoles.bodySmall,
color = MaterialTheme.colorScheme.primary
)
}

Spacer(modifier = Modifier.height(3.dp))

LinearProgressIndicator(
progress = { salesShare},
modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
color = MaterialTheme.colorScheme.primary,
trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f)
)

Spacer(modifier = Modifier.height(4.dp))

Row(
modifier = Modifier.fillMaxWidth(),
horizontalArrangement = Arrangement.SpaceBetween
) {
Text("売上: ${formatter.format(tier.totalSales)}", style = FurimaTheme.textRoles.metric, color = MaterialTheme.colorScheme.onSurfaceVariant)
Text(
"利益: ${formatter.format(tier.totalProfit)} (利益率 ${tier.profitMargin}%)",
style = FurimaTheme.textRoles.metric,
color = if (tier.totalProfit < 0) {
MaterialTheme.colorScheme.error
} else {
MaterialTheme.colorScheme.onSurface
}
)
Text(
"平均: ${if (tier.count > 0) String.format(Locale.JAPAN, "%.1f日", tier.avgLeadTimeDays) else "-"}",
style = FurimaTheme.textRoles.metric,
color = MaterialTheme.colorScheme.onSurfaceVariant
)
}
}

if (index < tiers.size - 1) {
HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
}
}
}
}

Spacer(modifier = Modifier.height(18.dp))

// ⑥ 売却スピード（日数）の内訳
Text("⚡ 売却スピードの内訳", fontWeight = FontWeight.Bold, style = FurimaTheme.textRoles.body)
Spacer(modifier = Modifier.height(8.dp))

Card(
modifier = Modifier.fillMaxWidth(),
colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
shape = RoundedCornerShape(14.dp)
) {
Column(modifier = Modifier.padding(14.dp)) {
SpeedRow(label = "🚀 即日 (24時間以内)", count = computed.speedUnder1Day, total = soldItems.size)
Spacer(modifier = Modifier.height(6.dp))
SpeedRow(label = "⚡ 1〜3日以内", count = computed.speed1to3Days, total = soldItems.size)
Spacer(modifier = Modifier.height(6.dp))
SpeedRow(label = "📦 4〜7日以内 (1週間)", count = computed.speed4to7Days, total = soldItems.size)
Spacer(modifier = Modifier.height(6.dp))
SpeedRow(label = "⏳ 8日以上 (長期)", count = computed.speedOver8Days, total = soldItems.size)
}
}

Spacer(modifier = Modifier.height(24.dp))

// Phase 2: 確定申告用売上CSVボタン (出力範囲ダイアログ付き)
Button(
onClick = { showTaxCsvDialog = true},
modifier = Modifier
.fillMaxWidth()
.heightIn(min = 50.dp)
.testTag("export_tax_csv_button"),
shape = RoundedCornerShape(12.dp)
) {
Icon(imageVector = Icons.Default.FileDownload, contentDescription = null)
Spacer(modifier = Modifier.width(8.dp))
Text("確定申告用売上CSV出力", style = FurimaTheme.textRoles.body, fontWeight = FontWeight.Bold)
}

Spacer(modifier = Modifier.height(12.dp))

// 既存の管理用CSVエクスポートボタン
OutlinedButton(
onClick = { viewModel.exportAllToCsv(context)},
modifier = Modifier
.fillMaxWidth()
.heightIn(min = 50.dp)
.testTag("export_csv_full_button"),
shape = RoundedCornerShape(12.dp)
) {
Icon(imageVector = Icons.Default.FileDownload, contentDescription = null)
Spacer(modifier = Modifier.width(8.dp))
Text("全売上データをCSVで出力 (Excel/共有)", style = FurimaTheme.textRoles.body, fontWeight = FontWeight.Bold)
}

Spacer(modifier = Modifier.height(24.dp))
}
}

// 任意期間ピッカー (Phase 1b の SoldDatePickerDialog ラッパーを再利用)
if (showCustomStartPicker) {
SoldDatePickerDialog(
initialMillis = salesOptions.customStartMs,
onDateSelected = { picked ->
val start = startOfDayMillis(picked)
val end = salesOptions.customEndMs
viewModel.setCustomRange(
start,
if (end == null || end < start) endOfDayMillis(picked) else end
)
showCustomStartPicker = false
},
onDismiss = { showCustomStartPicker = false}
)
}
if (showCustomEndPicker) {
SoldDatePickerDialog(
initialMillis = salesOptions.customEndMs,
onDateSelected = { picked ->
val end = endOfDayMillis(picked)
val start = salesOptions.customStartMs
viewModel.setCustomRange(
if (start == null || start > end) startOfDayMillis(picked) else start,
end
)
showCustomEndPicker = false
},
onDismiss = { showCustomEndPicker = false}
)
}

// 確定申告CSVの出力範囲ダイアログ (誤出力防止)
if (showTaxCsvDialog) {
val periodText = if (timeRange == TimeRange.CUSTOM) {
"任意期間 (${formatDateMillis(salesOptions.customStartMs)} 〜 ${formatDateMillis(salesOptions.customEndMs)})"
} else {
timeRange.label
}
val keywordText = when {
searchQuery.isBlank() -> "なし"
salesOptions.linkSearchQuery -> "\"$searchQuery\" で絞り込み中"
else -> "連動OFF (絞り込みなし)"
}
val statusText = if (salesOptions.includeShippingInSales) {
"売却済み + 発送準備中"
} else {
"売却済みのみ"
}
Dialog(onDismissRequest = { showTaxCsvDialog = false}) {
Card(shape = RoundedCornerShape(16.dp)) {
Column(modifier = Modifier.padding(20.dp)) {
Text(
"確定申告用売上CSV出力",
fontWeight = FontWeight.Bold,
style = FurimaTheme.textRoles.title
)
Spacer(modifier = Modifier.height(12.dp))
Text(
"現在の絞り込み条件:\n" +
"・期間: $periodText\n" +
"・ストア: $selectedStoreLabel\n" +
"・キーワード: $keywordText\n" +
"・対象: $statusText",
style = FurimaTheme.textRoles.bodySmall
)
Spacer(modifier = Modifier.height(8.dp))
Text(
"全期間で出力する場合は期間・ストア・キーワードの絞り込みを外します" +
" (対象ステータスの設定はそのまま)。売却日未設定の商品は" +
"「売却日未設定」メモ付きで出力されます。",
style = FurimaTheme.textRoles.caption,
color = MaterialTheme.colorScheme.onSurfaceVariant
)
Spacer(modifier = Modifier.height(16.dp))
Button(
onClick = {
showTaxCsvDialog = false
viewModel.exportTaxCsv(context, useCurrentFilters = true)
},
modifier = Modifier.fillMaxWidth().testTag("tax_csv_current_button")
) {
Text("現在の絞り込み条件で出力")
}
Spacer(modifier = Modifier.height(8.dp))
OutlinedButton(
onClick = {
showTaxCsvDialog = false
viewModel.exportTaxCsv(context, useCurrentFilters = false)
},
modifier = Modifier.fillMaxWidth().testTag("tax_csv_all_button")
) {
Text("全期間で出力")
}
Spacer(modifier = Modifier.height(4.dp))
TextButton(
onClick = { showTaxCsvDialog = false},
modifier = Modifier.fillMaxWidth().testTag("tax_csv_cancel_button")
) {
Text("キャンセル")
}
}
}
}
}
}

@Composable
private fun SalesToggleRow(
label: String,
description: String,
checked: Boolean,
onCheckedChange: (Boolean) -> Unit,
testTag: String
) {
Row(
modifier = Modifier
.fillMaxWidth()
.padding(vertical = 2.dp),
horizontalArrangement = Arrangement.SpaceBetween,
verticalAlignment = Alignment.CenterVertically
) {
Column(modifier = Modifier.weight(1f)) {
Text(label, style = FurimaTheme.textRoles.bodySmall, fontWeight = FontWeight.SemiBold)
Text(
description,
style = FurimaTheme.textRoles.caption,
color = MaterialTheme.colorScheme.onSurfaceVariant
)
}
Switch(
checked = checked,
onCheckedChange = onCheckedChange,
modifier = Modifier.testTag(testTag)
)
}
}

@Composable
private fun SalesBreakdownRowView(
row: SalesBreakdownRow,
formatter: NumberFormat,
showListedCount: Boolean,
selected: Boolean,
onClick: (() -> Unit)?
) {
val contentModifier = if (onClick!= null) {
Modifier.fillMaxWidth().clickable { onClick()}.padding(vertical = 4.dp)
} else {
Modifier.fillMaxWidth().padding(vertical = 4.dp)
}
Column(modifier = contentModifier) {
Row(
modifier = Modifier.fillMaxWidth(),
horizontalArrangement = Arrangement.SpaceBetween,
verticalAlignment = Alignment.CenterVertically
) {
Text(
text = row.label,
fontWeight = FontWeight.Bold,
style = FurimaTheme.textRoles.bodySmall,
color = if (selected) {
MaterialTheme.colorScheme.primary
} else {
MaterialTheme.colorScheme.onSurface
},
maxLines = 1,
overflow = TextOverflow.Ellipsis,
modifier = Modifier.weight(1f)
)
Text(
text = if (showListedCount) {
"売却${row.soldCount}件 / 出品中${row.listedCount}件"
} else {
"売却${row.soldCount}件"
},
style = FurimaTheme.textRoles.bodySmall,
fontWeight = FontWeight.SemiBold,
color = MaterialTheme.colorScheme.primary
)
}
Spacer(modifier = Modifier.height(3.dp))
Row(
modifier = Modifier.fillMaxWidth(),
horizontalArrangement = Arrangement.SpaceBetween
) {
Text(
"売上: ${formatter.format(row.totalSales)}",
style = FurimaTheme.textRoles.metric,
color = MaterialTheme.colorScheme.onSurfaceVariant
)
Text(
"純利益: ${formatter.format(row.totalNetProfit)} (利益率 ${row.profitMarginPercent}%)",
style = FurimaTheme.textRoles.metric,
fontWeight = FontWeight.SemiBold,
color = if (row.totalNetProfit < 0) {
MaterialTheme.colorScheme.error
} else {
MaterialTheme.colorScheme.onSurface
}
)
}
Spacer(modifier = Modifier.height(2.dp))
Text(
"手数料 ${formatter.format(row.totalFees)} / 送料 ${formatter.format(row.totalShipping)} / " +
"振込目安 ${formatter.format(row.totalPayoutEstimate)} / 資材費 ${formatter.format(row.totalExpenses)} / " +
"原価 ${formatter.format(row.totalCostPrice)}",
style = FurimaTheme.textRoles.metric,
color = MaterialTheme.colorScheme.onSurfaceVariant
)
}
}

@Composable
fun InsightItemCard(
icon: ImageVector,
iconTint: Color,
title: String,
headline: String,
description: String
) {
Card(
modifier = Modifier.fillMaxWidth(),
colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
shape = RoundedCornerShape(12.dp),
elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
) {
Row(
modifier = Modifier.padding(12.dp),
verticalAlignment = Alignment.CenterVertically
) {
Box(
modifier = Modifier
.size(38.dp)
.clip(CircleShape)
.background(iconTint.copy(alpha = 0.15f)),
contentAlignment = Alignment.Center
) {
Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
}

Spacer(modifier = Modifier.width(12.dp))

Column {
Text(text = title, style = FurimaTheme.textRoles.caption, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Medium)
Text(text = headline, style = FurimaTheme.textRoles.body, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
Text(text = description, style = FurimaTheme.textRoles.caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
}
}
}

@Composable
fun SpeedRow(label: String, count: Int, total: Int) {
val percent = if (total > 0) (count * 100) / total else 0
Row(
modifier = Modifier.fillMaxWidth(),
horizontalArrangement = Arrangement.SpaceBetween,
verticalAlignment = Alignment.CenterVertically
) {
Text(text = label, style = FurimaTheme.textRoles.bodySmall, fontWeight = FontWeight.Medium)
Row(verticalAlignment = Alignment.CenterVertically) {
Text(text = "${count}件", style = FurimaTheme.textRoles.metric, fontWeight = FontWeight.Bold)
Spacer(modifier = Modifier.width(6.dp))
Text(text = "(${percent}%)", style = FurimaTheme.textRoles.metric, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
}
}
