package com.example.myapplication.ui

import com.example.myapplication.data.local.DefaultSettings
import com.example.myapplication.data.local.ItemEntity
import com.example.myapplication.data.local.ItemWithPhotos
import com.example.myapplication.data.local.SalesSummary
import com.example.myapplication.data.local.isSoldFamilyStatus
import java.util.Calendar
import java.util.Locale

enum class SortOption(val label: String) {
DATE_DESC("出品が新しい順"),
DATE_ASC("出品が古い順"),
SOLD_DATE_DESC("売却日が新しい順"),
PRICE_DESC("価格が高い順"),
PRICE_ASC("価格が安い順"),
PROFIT_DESC("純利益が高い順")
}

// Phase 2 (Step 2-1): 期間区分を拡張。CUSTOM は customStartMs / customEndMs で範囲指定する。
enum class TimeRange(val label: String) {
THIS_WEEK("今週"),
THIS_MONTH("今月"),
LAST_MONTH("先月"),
THIS_YEAR("今年"),
LAST_YEAR("去年"),
ALL_TIME("全期間"),
CUSTOM("任意期間")
}

/**
* Phase 2: 売上集計の絞り込みオプション一式 (ViewModel の状態として保持する)。
* ストア・外部IDは完全任意なので、未設定でもエラーにしない (計画書 注記8)。
*/
data class SalesFilterOptions(
// CUSTOM の開始・終了 (epoch ms、両端含む)。null は無制限側として扱う。
val customStartMs: Long? = null,
val customEndMs: Long? = null,
// true: SHIPPING (発送準備中) も売上に含める (従来動作)。false: SOLD のみ。
val includeShippingInSales: Boolean = true,
// ストア分離ステップ3: 複数ストア選択集合。空集合 = 全ストア (制限なし)。
// 要素はストアIDまたは "__UNSET__" (販売ストア未設定)。OR 判定。
val selectedStoreFilters: Set<String> = emptySet(),
// true のとき検索キーワードに一致する商品だけを集計する (既定 ON)。
val linkSearchQuery: Boolean = true,
// 検索キーワード連動時の検索対象 (一覧ヘッダーの検索範囲と共通)。
val searchScope: SearchScope = SearchScope.ALL
)

// ストア分離ステップ1: 検索対象の型定義 (UI 組み込みはステップ3)。
// ALL はタイトル+本文+外部商品ID、TITLE / DESCRIPTION はその範囲のみ。
enum class SearchScope(val label: String) {
ALL("全体"),
TITLE("タイトル"),
DESCRIPTION("本文")
}

const val STORE_FILTER_ALL = "ALL"
const val STORE_FILTER_UNSET = "__UNSET__"

/** ストア別・月別サマリーの1行分。金額はすべて未クランプ raw 値の合計 (注記1)。 */
data class SalesBreakdownRow(
val key: String,
val label: String,
val soldCount: Int = 0,
val listedCount: Int = 0,
val totalSales: Int = 0,
val totalFees: Int = 0,
val totalShipping: Int = 0,
val totalPayoutEstimate: Int = 0,
val totalExpenses: Int = 0,
val totalCostPrice: Int = 0,
val totalGrossProfit: Int = 0,
val totalNetProfit: Int = 0
) {
val profitMarginPercent: Int
get() = if (totalSales > 0) ((totalNetProfit.toDouble() / totalSales) * 100).toInt() else 0
}

data class GalleryExportResult(
val savedCount: Int = 0,
val fetchedFromServerCount: Int = 0,
val fallbackLocalCount: Int = 0,
val usedThumbnailOnlyCount: Int = 0
)

internal object ItemFilterSorter {
fun matchesSearchQuery(text: String, query: String): Boolean {
val q = query.trim()
if (q.isBlank()) return true
val lowerText = text.lowercase()

// 1. 完全一致フレーズ検索: "..." で囲まれている場合
if (q.startsWith("\"") && q.endsWith("\"") && q.length > 2) {
val exactPhrase = q.substring(1, q.length - 1).lowercase()
return lowerText.contains(exactPhrase)
}

// 2. OR 検索: 大文字の " OR " または " | " で区切られている場合
if (q.contains(" OR ") || q.contains(" | ")) {
val terms = q.split(Regex(" OR | \\| ")).map { it.trim().lowercase()}.filter { it.isNotBlank()}
return terms.any { lowerText.contains(it)}
}

// 3. AND 検索: 半角または全角スペースで区切られた全単語を含む
val words = q.split(Regex("[\\s　]+")).map { it.trim().lowercase()}.filter { it.isNotBlank()}
return words.all { lowerText.contains(it)}
}

// Phase 2: 検索対象テキスト。外部商品ID (externalOrderId) でも引けるようにする。
fun searchableText(item: ItemEntity): String = searchableText(item, SearchScope.ALL)

// ストア分離ステップ3: 検索範囲別の検索対象テキスト。
// ALL はタイトル+本文+外部商品ID、TITLE / DESCRIPTION はその範囲のみ。
fun searchableText(item: ItemEntity, scope: SearchScope): String = when (scope) {
SearchScope.ALL -> "${item.title} ${item.description} ${item.allExternalOrderIdValues().joinToString(" ")}"
SearchScope.TITLE -> item.title
SearchScope.DESCRIPTION -> item.description
}

fun filterAndSortItems(
items: List<ItemWithPhotos>,
query: String,
status: String,
sort: SortOption,
settings: DefaultSettings,
selectedStoreFilters: Set<String> = emptySet(),
searchScope: SearchScope = SearchScope.ALL
): List<ItemWithPhotos> {
return items.filter { itemWithPhotos ->
val item = itemWithPhotos.item
val matchesQuery = matchesSearchQuery(searchableText(item, searchScope), query)
// ストア分離ステップ3: 状態連動の複数ストア判定 (確定決定4)。
val matchesStore = matchesStoreSetByStatus(item, status, selectedStoreFilters)

val matchesStatus = when (status) {
"LISTED" -> item.status == "LISTED"
"SOLD" -> item.status == "SOLD"
"SHIPPING" -> item.status == "SHIPPING"
"DRAFT" -> item.status == "DRAFT" || item.status == "DRAFT_DONE"
else -> true
}

matchesQuery && matchesStatus && matchesStore
}.sortedWith { a, b ->
when (sort) {
SortOption.DATE_DESC -> b.item.createdAt.compareTo(a.item.createdAt)
SortOption.DATE_ASC -> a.item.createdAt.compareTo(b.item.createdAt)
// 一覧ソートの soldAt?: 0L は維持する (注記4: 撤廃するのは期間集計のみ)
SortOption.SOLD_DATE_DESC -> (b.item.soldAt?: 0L).compareTo(a.item.soldAt?: 0L)
SortOption.PRICE_DESC -> {
val pB = if (isSoldFamilyStatus(b.item.status) && b.item.soldPrice > 0) b.item.soldPrice else b.item.price
val pA = if (isSoldFamilyStatus(a.item.status) && a.item.soldPrice > 0) a.item.soldPrice else a.item.price
pB.compareTo(pA)
}
SortOption.PRICE_ASC -> {
val pB = if (isSoldFamilyStatus(b.item.status) && b.item.soldPrice > 0) b.item.soldPrice else b.item.price
val pA = if (isSoldFamilyStatus(a.item.status) && a.item.soldPrice > 0) a.item.soldPrice else a.item.price
pA.compareTo(pB)
}
SortOption.PROFIT_DESC -> {
b.item.getCalculatedProfit(settings).compareTo(a.item.getCalculatedProfit(settings))
}
}
}
}

/**
* 期間の [開始, 終了) 境界を返す。CUSTOM の customEndMs は「その時刻まで含む」
* 指定として扱い、終了境界は +1ms する (画面側は終了日の 23:59:59.999 を渡す)。
* customStartMs / customEndMs が null の側は無制限。開始 > 終了の場合は入れ替える。
*/
fun periodBounds(
range: TimeRange,
nowMillis: Long = System.currentTimeMillis(),
customStartMs: Long? = null,
customEndMs: Long? = null
): Pair<Long, Long> {
fun startOfDay(cal: Calendar): Calendar = cal.apply {
set(Calendar.HOUR_OF_DAY, 0)
set(Calendar.MINUTE, 0)
set(Calendar.SECOND, 0)
set(Calendar.MILLISECOND, 0)
}
return when (range) {
TimeRange.THIS_WEEK -> {
// PC ダッシュボードと揃えて月曜始まりに固定する (ロケール依存にしない、レビュー是正)
val start = startOfDay(Calendar.getInstance().apply {
timeInMillis = nowMillis
firstDayOfWeek = Calendar.MONDAY
set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
})
val end = (start.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 7)}
start.timeInMillis to end.timeInMillis
}
TimeRange.THIS_MONTH -> {
val start = startOfDay(Calendar.getInstance().apply {
timeInMillis = nowMillis
set(Calendar.DAY_OF_MONTH, 1)
})
val end = (start.clone() as Calendar).apply { add(Calendar.MONTH, 1)}
start.timeInMillis to end.timeInMillis
}
TimeRange.LAST_MONTH -> {
val end = startOfDay(Calendar.getInstance().apply {
timeInMillis = nowMillis
set(Calendar.DAY_OF_MONTH, 1)
})
val start = (end.clone() as Calendar).apply { add(Calendar.MONTH, -1)}
start.timeInMillis to end.timeInMillis
}
TimeRange.THIS_YEAR -> {
val start = startOfDay(Calendar.getInstance().apply {
timeInMillis = nowMillis
set(Calendar.DAY_OF_YEAR, 1)
})
val end = (start.clone() as Calendar).apply { add(Calendar.YEAR, 1)}
start.timeInMillis to end.timeInMillis
}
TimeRange.LAST_YEAR -> {
val end = startOfDay(Calendar.getInstance().apply {
timeInMillis = nowMillis
set(Calendar.DAY_OF_YEAR, 1)
})
val start = (end.clone() as Calendar).apply { add(Calendar.YEAR, -1)}
start.timeInMillis to end.timeInMillis
}
TimeRange.ALL_TIME -> 0L to Long.MAX_VALUE
TimeRange.CUSTOM -> {
var start = customStartMs?: 0L
var endInclusive = customEndMs?: Long.MAX_VALUE
if (start > endInclusive) {
val tmp = start
start = endInclusive
endInclusive = tmp
}
val endExclusive = if (endInclusive == Long.MAX_VALUE) Long.MAX_VALUE else endInclusive + 1L
start to endExclusive
}
}
}

/**
* ストア分離ステップ1: 複数ストア選択集合の正規化。
* 空集合 = 全ストア (制限なし)。"" / "ALL" は制限なしとして取り除く。
* "__UNSET__" (未設定) は要素として保持する。
*/
fun normalizeSelectedStoreFilters(selectedStoreSet: Set<String>): Set<String> =
selectedStoreSet.map { it.trim() }
.filter { it.isNotEmpty() && it != STORE_FILTER_ALL }
.toSet()

/**
* ストア分離ステップ1: 一覧絞り込みの状態連動ストア判定 (確定決定4)。
* - 集合が空なら常に真 (全ストア)。
* - SHIPPING / SOLD 絞り込み、または ALL かつ売却系アイテムは soldStore 基準。
* - DRAFT / LISTED 絞り込み、または ALL かつ未成約アイテムは listedStores 基準。
* - 基準側が空のときは "__UNSET__" が集合に含まれる場合のみ一致。
*/
fun matchesStoreSetByStatus(
item: ItemEntity,
statusFilter: String,
selectedStoreSet: Set<String>
): Boolean {
val selected = normalizeSelectedStoreFilters(selectedStoreSet)
if (selected.isEmpty()) return true
val soldBasis = when (statusFilter) {
"SHIPPING", "SOLD" -> true
"DRAFT", "LISTED" -> false
else -> isSoldFamilyStatus(item.status)
}
return if (soldBasis) {
if (item.soldStore.isBlank()) {
STORE_FILTER_UNSET in selected
} else {
item.soldStore in selected
}
} else {
val listed = item.listedStoreList()
if (listed.isEmpty()) {
STORE_FILTER_UNSET in selected
} else {
listed.any { it in selected }
}
}
}

/**
* ストア分離ステップ1: 売上集計・確定申告 CSV 用の複数ストア判定 (soldStore 基準)。
* 集合が空なら常に真。soldStore が空なら "__UNSET__" 判定。
*/
fun matchesSalesTargetStores(item: ItemEntity, selectedStoreSet: Set<String>): Boolean {
val selected = normalizeSelectedStoreFilters(selectedStoreSet)
if (selected.isEmpty()) return true
if (item.soldStore.isBlank()) return STORE_FILTER_UNSET in selected
return item.soldStore in selected
}

/**
* ストア分離ステップ1: 複数ストア選択の要約ラベル。
* 空 = "全ストア"、1件 = ストア名 (未設定は "未設定")、2件 = "A・B"、
* 3件以上 = "A ほかN件" (N は残り件数)。
*/
fun storeFilterSummaryLabel(
selectedStoreSet: Set<String>,
resolveStoreName: (String) -> String
): String {
val selected = normalizeSelectedStoreFilters(selectedStoreSet).toList()
if (selected.isEmpty()) return "全ストア"
fun labelOf(storeId: String): String =
if (storeId == STORE_FILTER_UNSET) "未設定"
else resolveStoreName(storeId).ifBlank { storeId }
return when {
selected.size == 1 -> labelOf(selected[0])
selected.size == 2 -> labelOf(selected[0]) + "・" + labelOf(selected[1])
else -> labelOf(selected[0]) + " ほか" + (selected.size - 1) + "件"
}
}

/**
* ストア分離ステップ3: 複数ストア選択のトグル。
* 全解除で空集合 (= 全ストア制限なし) に戻る。"" / "ALL" は要素として残さない。
*/
fun toggleStoreFilterSelection(selectedStoreSet: Set<String>, storeId: String): Set<String> {
val current = normalizeSelectedStoreFilters(selectedStoreSet).toMutableSet()
val target = storeId.trim()
if (target.isEmpty() || target == STORE_FILTER_ALL) return current
if (target in current) current.remove(target) else current.add(target)
return current
}

/**
* ストア分離ステップ3: 商品データ中に残る削除済み (未登録) ストアID一覧。
* フィルタメニュー末尾に表示して識別・選択可能にするため。
* [includeListed] が true なら listedStores も、false なら soldStore のみ見る。
* 選択中の未登録IDも含める (選択を外せるように)。
*/
fun unknownStoreIdsInItems(
items: List<ItemWithPhotos>,
registeredStoreIds: Set<String>,
selectedStoreSet: Set<String> = emptySet(),
includeListed: Boolean = true
): List<String> {
val unknown = sortedSetOf<String>()
for (itemWithPhotos in items) {
val item = itemWithPhotos.item
if (item.soldStore.isNotBlank() && item.soldStore !in registeredStoreIds) {
unknown.add(item.soldStore)
}
if (includeListed) {
for (storeId in item.listedStoreList()) {
if (storeId !in registeredStoreIds) unknown.add(storeId)
}
}
}
for (storeId in normalizeSelectedStoreFilters(selectedStoreSet)) {
if (storeId != STORE_FILTER_UNSET && storeId !in registeredStoreIds) {
unknown.add(storeId)
}
}
return unknown.toList()
}

// 出品中件数のストア判定: soldStore は未成約では空なので listedStores で見る。
private fun matchesListedStoreSet(item: ItemEntity, selectedStoreSet: Set<String>): Boolean {
val selected = normalizeSelectedStoreFilters(selectedStoreSet)
if (selected.isEmpty()) return true
val listed = item.listedStoreList()
return if (listed.isEmpty()) {
STORE_FILTER_UNSET in selected
} else {
listed.any { it in selected }
}
}

private fun isExcludedFromSales(item: ItemEntity): Boolean =
item.deletedAt!= null || item.status == "MERGED" || (item.mergedParentId?: 0) > 0

// 期間判定を除く売上対象判定 (ステータス・ストア・検索連動)。
private fun matchesSalesTarget(
item: ItemEntity,
includeShipping: Boolean,
selectedStoreFilters: Set<String>,
searchQuery: String,
linkSearchQuery: Boolean,
searchScope: SearchScope = SearchScope.ALL
): Boolean {
if (isExcludedFromSales(item)) return false
val statusOk = item.status == "SOLD" || (includeShipping && item.status == "SHIPPING")
if (!statusOk) return false
if (!matchesSalesTargetStores(item, selectedStoreFilters)) return false
if (linkSearchQuery &&!matchesSearchQuery(searchableText(item, searchScope), searchQuery)) return false
return true
}

/**
* 期間内の売上対象商品 (soldAt 設定済みのみ)。
* 注記4: soldAt?: createdAt フォールバックは使わない。soldAt 未設定は
* [missingSoldAtItems] 側で別枠警告として扱う。
*/
fun filterSoldItemsForSales(
items: List<ItemWithPhotos>,
range: TimeRange,
options: SalesFilterOptions = SalesFilterOptions(),
searchQuery: String = "",
nowMillis: Long = System.currentTimeMillis()
): List<ItemWithPhotos> {
val (start, endExclusive) = periodBounds(range, nowMillis, options.customStartMs, options.customEndMs)
return items.filter { itemWithPhotos ->
val item = itemWithPhotos.item
val soldAt = item.soldAt
soldAt!= null && soldAt > 0L && soldAt >= start && soldAt < endExclusive &&
matchesSalesTarget(
item,
options.includeShippingInSales,
options.selectedStoreFilters,
searchQuery,
options.linkSearchQuery,
options.searchScope
)
}
}

/** 売却系だが売却日未設定で期間集計に入れられない商品 (警告表示用)。期間は問わない。 */
fun missingSoldAtItems(
items: List<ItemWithPhotos>,
options: SalesFilterOptions = SalesFilterOptions(),
searchQuery: String = ""
): List<ItemWithPhotos> = items.filter { itemWithPhotos ->
val item = itemWithPhotos.item
((item.soldAt ?: 0L) <= 0L) &&
matchesSalesTarget(
item,
options.includeShippingInSales,
options.selectedStoreFilters,
searchQuery,
options.linkSearchQuery,
options.searchScope
)
}

private fun basePriceOf(item: ItemEntity): Int =
if (isSoldFamilyStatus(item.status) && item.soldPrice > 0) item.soldPrice else item.price

private class BreakdownAccumulator(val key: String, val label: String) {
var soldCount = 0
var totalSales = 0
var totalFees = 0
var totalShipping = 0
var totalPayoutEstimate = 0
var totalExpenses = 0
var totalCostPrice = 0
var totalGrossProfit = 0
var totalNetProfit = 0

fun addSold(item: ItemEntity, settings: DefaultSettings) {
soldCount++
totalSales += salesBasePriceOf(item)
// 注記1: effectiveFee = actualFeeCost?: calculatedFee、利益は未クランプ raw。
totalFees += item.getEffectiveFeeCost(settings)
totalShipping += item.getEffectiveShippingCost(settings)
totalPayoutEstimate += item.getPayoutEstimateRaw(settings)
totalExpenses += item.getEffectiveExpenseCost(settings)
totalCostPrice += item.costPrice
totalGrossProfit += item.getGrossProfitRaw(settings)
totalNetProfit += item.getNetProfitRaw(settings)
}

fun toRow(listedCount: Int = 0): SalesBreakdownRow = SalesBreakdownRow(
key = key,
label = label,
soldCount = soldCount,
listedCount = listedCount,
totalSales = totalSales,
totalFees = totalFees,
totalShipping = totalShipping,
totalPayoutEstimate = totalPayoutEstimate,
totalExpenses = totalExpenses,
totalCostPrice = totalCostPrice,
totalGrossProfit = totalGrossProfit,
totalNetProfit = totalNetProfit
)
}

fun computePeriodSalesSummary(
items: List<ItemWithPhotos>,
settings: DefaultSettings,
range: TimeRange,
nowMillis: Long = System.currentTimeMillis(),
options: SalesFilterOptions = SalesFilterOptions(),
searchQuery: String = ""
): SalesSummary {
val soldItems = filterSoldItemsForSales(items, range, options, searchQuery, nowMillis)
val acc = BreakdownAccumulator(key = "", label = "")
for (itemWithPhotos in soldItems) {
acc.addSold(itemWithPhotos.item, settings)
}

// listedCount は現在の出品中在庫数 (期間不問)。PC ダッシュボードの出品中件数・
// computeStoreBreakdown と定義を揃える (ストア絞り込み・検索連動のみ反映、レビュー是正)。
var listedCount = 0
for (itemWithPhotos in items) {
val item = itemWithPhotos.item
if (item.status!= "LISTED" || isExcludedFromSales(item)) continue
if (!matchesListedStoreSet(item, options.selectedStoreFilters)) continue
if (options.linkSearchQuery &&!matchesSearchQuery(searchableText(item, options.searchScope), searchQuery)) continue
listedCount++
}

return SalesSummary(
totalSales = acc.totalSales,
totalProfit = acc.totalNetProfit,
listedCount = listedCount,
soldCount = acc.soldCount,
totalFees = acc.totalFees,
totalShipping = acc.totalShipping,
totalExpenses = acc.totalExpenses,
totalCostPrice = acc.totalCostPrice,
totalGrossProfit = acc.totalGrossProfit,
totalPayoutEstimate = acc.totalPayoutEstimate,
missingSoldAtCount = missingSoldAtItems(items, options, searchQuery).size
)
}

/**
* ストア別内訳。ストア分離ステップ3: 複数ストア選択に連動し、選択集合が
* 空でなければ選択中のストア行だけを出す (空 = 全ストア)。
* 出品中件数は現在の在庫数 (期間不問、listedStores に複数あれば各ストアに数える)。
*/
fun computeStoreBreakdown(
items: List<ItemWithPhotos>,
settings: DefaultSettings,
range: TimeRange,
nowMillis: Long = System.currentTimeMillis(),
options: SalesFilterOptions = SalesFilterOptions(),
searchQuery: String = ""
): List<SalesBreakdownRow> {
val selected = normalizeSelectedStoreFilters(options.selectedStoreFilters)
fun isRowVisible(storeKey: String): Boolean = selected.isEmpty() || storeKey in selected
val soldItems = filterSoldItemsForSales(items, range, options, searchQuery, nowMillis)

val accumulators = linkedMapOf<String, BreakdownAccumulator>()
fun accumulatorFor(storeId: String): BreakdownAccumulator {
val key = storeId.ifBlank { STORE_FILTER_UNSET}
return accumulators.getOrPut(key) {
BreakdownAccumulator(
key = key,
label = if (key == STORE_FILTER_UNSET) "未設定" else settings.resolveStoreName(key).ifBlank { key}
)
}
}
// 登録済みストアは売上ゼロでも行を出す (見落とし防止)。
// ストア分離ステップ3: プリセットではなく独立ストア一覧を正とする。
for (store in settings.stores) {
val storeId = store.id.orEmpty()
if (storeId.isNotBlank() && isRowVisible(storeId)) accumulatorFor(storeId)
}
for (itemWithPhotos in soldItems) {
accumulatorFor(itemWithPhotos.item.soldStore).addSold(itemWithPhotos.item, settings)
}

val listedCounts = mutableMapOf<String, Int>()
for (itemWithPhotos in items) {
val item = itemWithPhotos.item
if (item.status!= "LISTED" || isExcludedFromSales(item)) continue
if (options.linkSearchQuery &&!matchesSearchQuery(searchableText(item, options.searchScope), searchQuery)) continue
val stores = item.listedStoreList()
if (stores.isEmpty()) {
if (isRowVisible(STORE_FILTER_UNSET)) {
listedCounts[STORE_FILTER_UNSET] = (listedCounts[STORE_FILTER_UNSET]?: 0) + 1
}
} else {
for (storeId in stores) {
if (isRowVisible(storeId)) {
listedCounts[storeId] = (listedCounts[storeId]?: 0) + 1
}
}
}
}
// 出品中だけあるストア (未登録ID含む) も行を作る。
for (storeId in listedCounts.keys) {
accumulatorFor(if (storeId == STORE_FILTER_UNSET) "" else storeId)
}

return accumulators.values
.map { it.toRow(listedCount = listedCounts[it.key]?: 0)}
.sortedWith(
compareBy<SalesBreakdownRow> { it.key == STORE_FILTER_UNSET}
.thenByDescending { it.totalSales}
.thenByDescending { it.soldCount}
.thenBy { it.label}
)
}

/** 月別サマリー (新しい月が先)。ストア・検索などの絞り込みはそのまま反映する。 */
fun computeMonthlyBreakdown(
items: List<ItemWithPhotos>,
settings: DefaultSettings,
range: TimeRange,
nowMillis: Long = System.currentTimeMillis(),
options: SalesFilterOptions = SalesFilterOptions(),
searchQuery: String = ""
): List<SalesBreakdownRow> {
val soldItems = filterSoldItemsForSales(items, range, options, searchQuery, nowMillis)
val accumulators = linkedMapOf<String, BreakdownAccumulator>()
val cal = Calendar.getInstance()
for (itemWithPhotos in soldItems) {
val item = itemWithPhotos.item
val soldAt = item.soldAt?: continue
cal.timeInMillis = soldAt
val year = cal.get(Calendar.YEAR)
val month = cal.get(Calendar.MONTH) + 1
val key = String.format(Locale.US, "%04d-%02d", year, month)
val acc = accumulators.getOrPut(key) {
BreakdownAccumulator(key = key, label = "${year}年${month}月")
}
acc.addSold(item, settings)
}
return accumulators.values.map { it.toRow()}.sortedByDescending { it.key}
}

fun buildMissingOriginalExportText(items: List<ItemWithPhotos>): String {
val sb = StringBuilder()
sb.append("\n")
for (itemWithPhotos in items) {
sb.append("- 商品ID: ${itemWithPhotos.item.id} | タイトル: ${itemWithPhotos.item.title}\n")
for (photo in itemWithPhotos.photos) {
if (photo.isOriginalDeleted) {
sb.append(" 写真ID: ${photo.id}, MD5: ${photo.md5Hash.ifBlank { "なし"}}\n")
}
}
}
return sb.toString()
}
}

// 売上金額の基準価格: 売却系かつ売却価格が入っていれば売却価格、それ以外は出品価格 (注記1)。
private fun salesBasePriceOf(item: ItemEntity): Int =
    if (isSoldFamilyStatus(item.status) && item.soldPrice > 0) item.soldPrice else item.price
