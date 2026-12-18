package com.example

import com.example.myapplication.data.local.DefaultSettings
import com.example.myapplication.data.local.ItemEntity
import com.example.myapplication.data.local.ItemWithPhotos
import com.example.myapplication.ui.ItemFilterSorter
import com.example.myapplication.ui.STORE_FILTER_UNSET
import com.example.myapplication.ui.SalesFilterOptions
import com.example.myapplication.ui.SortOption
import com.example.myapplication.ui.TimeRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class ItemFilterSorterTest {

    private fun item(
        id: Int,
        title: String,
        description: String = "",
        status: String = "LISTED",
        price: Int = 1000,
        soldPrice: Int = 0,
        shippingCost: Int = 210,
        feeRatePercent: Int = 5,
        expenseCost: Int = 55,
        useCustomSettings: Boolean = false,
        createdAt: Long = 1000L * id,
        soldAt: Long? = null,
        soldStore: String = "",
        listedStores: String = "",
        costPrice: Int = 0,
        actualFeeCost: Int? = null,
        externalOrderId: String = ""
    ): ItemWithPhotos = ItemWithPhotos(
        item = ItemEntity(
            id = id,
            title = title,
            description = description,
            status = status,
            price = price,
            soldPrice = soldPrice,
            shippingCost = shippingCost,
            feeRatePercent = feeRatePercent,
            expenseCost = expenseCost,
            useCustomSettings = useCustomSettings,
            createdAt = createdAt,
            soldAt = soldAt,
            soldStore = soldStore,
            listedStores = listedStores,
            costPrice = costPrice,
            actualFeeCost = actualFeeCost,
            externalOrderId = externalOrderId
        ),
        photos = emptyList()
    )

    @Test
    fun `matchesSearchQuery supports blank exact OR and mixed space AND queries`() {
        val text = "Nintendo Switch 有機EL 本体 美品"
        assertTrue(ItemFilterSorter.matchesSearchQuery(text, "   "))
        assertTrue(ItemFilterSorter.matchesSearchQuery(text, "\"Switch 有機EL\""))
        assertFalse(ItemFilterSorter.matchesSearchQuery(text, "\"Switch Lite\""))
        assertTrue(ItemFilterSorter.matchesSearchQuery(text, "PS5 OR switch"))
        assertTrue(ItemFilterSorter.matchesSearchQuery(text, "PS5 | 本体"))
        assertFalse(ItemFilterSorter.matchesSearchQuery(text, "PS5 OR Xbox"))
        assertTrue(ItemFilterSorter.matchesSearchQuery(text, "nintendo　有機el 美品"))
        assertFalse(ItemFilterSorter.matchesSearchQuery(text, "nintendo ジャンク"))
    }

    @Test
    fun `filterAndSortItems recalculates PROFIT_DESC when DefaultSettings changes`() {
        val highFeeCustom = item(
            id = 1,
            title = "Custom High Shipping",
            price = 2000,
            shippingCost = 850,
            feeRatePercent = 10,
            expenseCost = 100,
            useCustomSettings = true
        )
        val defaultItem = item(
            id = 2,
            title = "Default Item",
            price = 2000,
            useCustomSettings = false
        )

        val lowDefaultFee = DefaultSettings(defaultFeeRatePercent = 5, defaultShippingCost = 160, defaultExpenseCost = 20)
        val sortedWithLowFee = ItemFilterSorter.filterAndSortItems(
            listOf(highFeeCustom, defaultItem),
            query = "",
            status = "ALL",
            sort = SortOption.PROFIT_DESC,
            settings = lowDefaultFee
        )
        assertEquals(listOf(2, 1), sortedWithLowFee.map { it.item.id })

        val hugeDefaultFee = DefaultSettings(defaultFeeRatePercent = 50, defaultShippingCost = 750, defaultExpenseCost = 200)
        val sortedWithHighFee = ItemFilterSorter.filterAndSortItems(
            listOf(highFeeCustom, defaultItem),
            query = "",
            status = "ALL",
            sort = SortOption.PROFIT_DESC,
            settings = hugeDefaultFee
        )
        assertEquals(listOf(1, 2), sortedWithHighFee.map { it.item.id })
    }

    @Test
    fun `filterAndSortItems handles DRAFT_DONE under DRAFT filter and soldPrice in PRICE_DESC`() {
        val draft = item(id = 1, title = "下書き", status = "DRAFT", price = 500)
        val draftDone = item(id = 2, title = "撮影済み", status = "DRAFT_DONE", price = 900)
        val listed = item(id = 3, title = "出品品", status = "LISTED", price = 1500)
        val soldHigher = item(id = 4, title = "売却品", status = "SOLD", price = 1000, soldPrice = 2200)

        val settings = DefaultSettings()
        val draftOnly = ItemFilterSorter.filterAndSortItems(
            listOf(draft, draftDone, listed, soldHigher),
            query = "",
            status = "DRAFT",
            sort = SortOption.DATE_ASC,
            settings = settings
        )
        assertEquals(listOf(1, 2), draftOnly.map { it.item.id })

        val byPriceDesc = ItemFilterSorter.filterAndSortItems(
            listOf(draft, listed, soldHigher),
            query = "",
            status = "ALL",
            sort = SortOption.PRICE_DESC,
            settings = settings
        )
        assertEquals(listOf(4, 3, 1), byPriceDesc.map { it.item.id })
    }

    @Test
    fun `computePeriodSalesSummary counts SOLD and SHIPPING family items`() {
        val now = 1_700_000_000_000L
        val settings = DefaultSettings(defaultFeeRatePercent = 10, defaultShippingCost = 200, defaultExpenseCost = 50)
        val sold = item(id = 1, title = "A", status = "SOLD", price = 1000, soldPrice = 1200, soldAt = now)
        val shipping = item(id = 2, title = "B", status = "SHIPPING", price = 1000, soldPrice = 1000, soldAt = now)
        val listed = item(id = 3, title = "C", status = "LISTED", price = 500, createdAt = now)

        val summary = ItemFilterSorter.computePeriodSalesSummary(
            listOf(sold, shipping, listed),
            settings = settings,
            range = TimeRange.ALL_TIME,
            nowMillis = now
        )
        assertEquals(2, summary.soldCount)
        assertEquals(1, summary.listedCount)
        assertEquals(2200, summary.totalSales)
    }

    // ---- Phase 2 (Step 2-1): 期間・検索連動・ストア絞り込み ----

    private fun localMillis(year: Int, month: Int, day: Int): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day, 12, 0, 0)
        }.timeInMillis

    @Test
    fun `computePeriodSalesSummary LAST_MONTH THIS_YEAR and CUSTOM boundaries`() {
        val now = localMillis(2026, 6, 15)
        val settings = DefaultSettings()
        val april = item(id = 1, title = "4月", status = "SOLD", soldPrice = 4000, soldAt = localMillis(2026, 4, 10))
        val may = item(id = 2, title = "5月", status = "SOLD", soldPrice = 2000, soldAt = localMillis(2026, 5, 10))
        val june = item(id = 3, title = "6月", status = "SOLD", soldPrice = 3000, soldAt = localMillis(2026, 6, 10))
        val january = item(id = 4, title = "1月", status = "SOLD", soldPrice = 1000, soldAt = localMillis(2026, 1, 10))
        val lastDecember = item(id = 5, title = "昨年12月", status = "SOLD", soldPrice = 5000, soldAt = localMillis(2025, 12, 10))
        val items = listOf(april, may, june, january, lastDecember)

        val lastMonth = ItemFilterSorter.computePeriodSalesSummary(
            items, settings = settings, range = TimeRange.LAST_MONTH, nowMillis = now
        )
        assertEquals(1, lastMonth.soldCount)
        assertEquals(2000, lastMonth.totalSales)

        val thisYear = ItemFilterSorter.computePeriodSalesSummary(
            items, settings = settings, range = TimeRange.THIS_YEAR, nowMillis = now
        )
        assertEquals(4, thisYear.soldCount)
        assertEquals(10000, thisYear.totalSales)

        // CUSTOM は両端含む。終了時刻ちょうどの売却も入る。
        val customEnd = localMillis(2026, 5, 31)
        val atEnd = item(id = 6, title = "境界", status = "SOLD", soldPrice = 700, soldAt = customEnd)
        val custom = ItemFilterSorter.computePeriodSalesSummary(
            items + atEnd,
            settings = settings,
            range = TimeRange.CUSTOM,
            nowMillis = now,
            options = SalesFilterOptions(
                customStartMs = localMillis(2026, 5, 1),
                customEndMs = customEnd
            )
        )
        assertEquals(2, custom.soldCount)
        assertEquals(2700, custom.totalSales)
    }

    @Test
    fun `THIS_WEEK starts on Monday even on Sunday and LAST_YEAR boundaries`() {
        // 2026-06-14 は日曜日。月曜始まり (PC と統一) なら今週は 6/8(月)〜6/15(月)。
        val sunday = localMillis(2026, 6, 14)
        val (weekStart, weekEnd) = ItemFilterSorter.periodBounds(TimeRange.THIS_WEEK, sunday)
        fun startOfDayMillis(year: Int, month: Int, day: Int): Long =
            Calendar.getInstance().apply {
                clear()
                set(year, month - 1, day, 0, 0, 0)
            }.timeInMillis
        assertEquals(startOfDayMillis(2026, 6, 8), weekStart)
        assertEquals(startOfDayMillis(2026, 6, 15), weekEnd)
        // 月曜日当日はその日から始まる
        val (mondayStart, _) = ItemFilterSorter.periodBounds(TimeRange.THIS_WEEK, localMillis(2026, 6, 15))
        assertEquals(startOfDayMillis(2026, 6, 15), mondayStart)

        // 去年 (LAST_YEAR) は前年 1/1〜今年 1/1
        val now = localMillis(2026, 6, 15)
        val settings = DefaultSettings()
        val lastYearItems = listOf(
            item(id = 1, title = "昨年12月", status = "SOLD", soldPrice = 5000, soldAt = localMillis(2025, 12, 10)),
            item(id = 2, title = "今年1月", status = "SOLD", soldPrice = 1000, soldAt = localMillis(2026, 1, 10)),
            item(id = 3, title = "一昨年12月", status = "SOLD", soldPrice = 9000, soldAt = localMillis(2024, 12, 10))
        )
        val lastYear = ItemFilterSorter.computePeriodSalesSummary(
            lastYearItems, settings = settings, range = TimeRange.LAST_YEAR, nowMillis = now
        )
        assertEquals(1, lastYear.soldCount)
        assertEquals(5000, lastYear.totalSales)

        // listedCount は現在の出品中在庫数 (期間不問)。期間外に作成された出品中も数える。
        val oldListed = item(
            id = 4, title = "古い出品中", status = "LISTED", price = 1500,
            createdAt = localMillis(2025, 1, 10), listedStores = "yahoo_furima"
        )
        val thisMonth = ItemFilterSorter.computePeriodSalesSummary(
            listOf(oldListed), settings = settings, range = TimeRange.THIS_MONTH, nowMillis = now
        )
        assertEquals(1, thisMonth.listedCount)
    }

    @Test
    fun `soldAt null is excluded from period summary and counted as missing`() {
        val now = localMillis(2026, 6, 15)
        val settings = DefaultSettings()
        val dated = item(id = 1, title = "日付あり", status = "SOLD", soldPrice = 1000, soldAt = now)
        // createdAt が期間内でも soldAt 未設定は集計に混入しない (注記4)
        val undatedSold = item(
            id = 2, title = "日付なし売却", status = "SOLD",
            soldPrice = 9000, createdAt = now, soldAt = null
        )
        val undatedShipping = item(
            id = 3, title = "日付なし発送中", status = "SHIPPING",
            soldPrice = 8000, createdAt = now, soldAt = null
        )
        val items = listOf(dated, undatedSold, undatedShipping)

        val allTime = ItemFilterSorter.computePeriodSalesSummary(
            items, settings = settings, range = TimeRange.ALL_TIME, nowMillis = now
        )
        assertEquals(1, allTime.soldCount)
        assertEquals(1000, allTime.totalSales)
        assertEquals(2, allTime.missingSoldAtCount)

        val soldOnly = ItemFilterSorter.computePeriodSalesSummary(
            items,
            settings = settings,
            range = TimeRange.ALL_TIME,
            nowMillis = now,
            options = SalesFilterOptions(includeShippingInSales = false)
        )
        assertEquals(1, soldOnly.soldCount)
        assertEquals(1, soldOnly.missingSoldAtCount)
    }

    @Test
    fun `search query linked summary and externalOrderId search`() {
        val now = localMillis(2026, 6, 15)
        val settings = DefaultSettings()
        val bracelet = item(
            id = 1, title = "天然石ブレスレット", status = "SOLD",
            soldPrice = 2000, soldAt = now, externalOrderId = "z111111111"
        )
        val necklace = item(
            id = 2, title = "ネックレス", status = "SOLD",
            soldPrice = 3000, soldAt = now, externalOrderId = "z999999999"
        )
        val items = listOf(bracelet, necklace)

        val linked = ItemFilterSorter.computePeriodSalesSummary(
            items,
            settings = settings,
            range = TimeRange.ALL_TIME,
            nowMillis = now,
            options = SalesFilterOptions(linkSearchQuery = true),
            searchQuery = "ブレスレット"
        )
        assertEquals(1, linked.soldCount)
        assertEquals(2000, linked.totalSales)

        val unlinked = ItemFilterSorter.computePeriodSalesSummary(
            items,
            settings = settings,
            range = TimeRange.ALL_TIME,
            nowMillis = now,
            options = SalesFilterOptions(linkSearchQuery = false),
            searchQuery = "ブレスレット"
        )
        assertEquals(2, unlinked.soldCount)
        assertEquals(5000, unlinked.totalSales)

        // 外部商品IDでも集計・一覧検索の両方で引ける
        val byExternalId = ItemFilterSorter.computePeriodSalesSummary(
            items,
            settings = settings,
            range = TimeRange.ALL_TIME,
            nowMillis = now,
            options = SalesFilterOptions(linkSearchQuery = true),
            searchQuery = "z999999999"
        )
        assertEquals(1, byExternalId.soldCount)
        assertEquals(3000, byExternalId.totalSales)

        val listFiltered = ItemFilterSorter.filterAndSortItems(
            items,
            query = "z999999999",
            status = "ALL",
            sort = SortOption.DATE_DESC,
            settings = settings
        )
        assertEquals(listOf(2), listFiltered.map { it.item.id })
    }

    @Test
    fun `soldStore filter empty specific UNSET and multi`() {
        val now = localMillis(2026, 6, 15)
        val settings = DefaultSettings()
        val items = listOf(
            item(id = 1, title = "Yahoo", status = "SOLD", soldPrice = 1000, soldAt = now, soldStore = "yahoo_furima"),
            item(id = 2, title = "Mercari", status = "SOLD", soldPrice = 2000, soldAt = now, soldStore = "mercari"),
            item(id = 3, title = "未設定", status = "SOLD", soldPrice = 4000, soldAt = now, soldStore = "")
        )

        fun summaryFor(filter: Set<String>) = ItemFilterSorter.computePeriodSalesSummary(
            items,
            settings = settings,
            range = TimeRange.ALL_TIME,
            nowMillis = now,
            options = SalesFilterOptions(selectedStoreFilters = filter)
        )

        // 空集合 = 全ストア (制限なし)
        assertEquals(3, summaryFor(emptySet()).soldCount)
        assertEquals(7000, summaryFor(emptySet()).totalSales)
        assertEquals(1, summaryFor(setOf("yahoo_furima")).soldCount)
        assertEquals(1000, summaryFor(setOf("yahoo_furima")).totalSales)
        assertEquals(1, summaryFor(setOf(STORE_FILTER_UNSET)).soldCount)
        assertEquals(4000, summaryFor(setOf(STORE_FILTER_UNSET)).totalSales)
        // 複数ストア合算 (OR)
        assertEquals(2, summaryFor(setOf("yahoo_furima", "mercari")).soldCount)
        assertEquals(3000, summaryFor(setOf("yahoo_furima", "mercari")).totalSales)
        assertEquals(2, summaryFor(setOf("mercari", STORE_FILTER_UNSET)).soldCount)
        assertEquals(6000, summaryFor(setOf("mercari", STORE_FILTER_UNSET)).totalSales)
    }

    @Test
    fun `includeShipping false and raw negative profit with actualFeeCost zero`() {
        val now = localMillis(2026, 6, 15)
        val settings = DefaultSettings()
        // 1000 - 実績手数料0 - 送料210 - 資材55 - 原価2000 = -1265 (未クランプ)
        val sold = item(
            id = 1, title = "赤字", status = "SOLD", soldPrice = 1000, soldAt = now,
            useCustomSettings = true, actualFeeCost = 0, costPrice = 2000
        )
        val shipping = item(
            id = 2, title = "発送中", status = "SHIPPING", soldPrice = 5000, soldAt = now
        )

        val soldOnly = ItemFilterSorter.computePeriodSalesSummary(
            listOf(sold, shipping),
            settings = settings,
            range = TimeRange.ALL_TIME,
            nowMillis = now,
            options = SalesFilterOptions(includeShippingInSales = false)
        )
        assertEquals(1, soldOnly.soldCount)
        assertEquals(1000, soldOnly.totalSales)
        assertEquals(0, soldOnly.totalFees)
        assertEquals(790, soldOnly.totalPayoutEstimate)
        assertEquals(735, soldOnly.totalGrossProfit)
        assertEquals(-1265, soldOnly.totalProfit)
        assertEquals(2000, soldOnly.totalCostPrice)
    }

    @Test
    fun `store and monthly breakdowns`() {
        val now = localMillis(2026, 6, 15)
        val settings = DefaultSettings()
        val items = listOf(
            item(
                id = 1, title = "Yahoo5月", status = "SOLD", soldPrice = 1000,
                soldAt = localMillis(2026, 5, 10), soldStore = "yahoo_furima"
            ),
            item(
                id = 2, title = "Yahoo6月", status = "SOLD", soldPrice = 2000,
                soldAt = localMillis(2026, 6, 10), soldStore = "yahoo_furima"
            ),
            item(
                id = 3, title = "Mercari6月", status = "SOLD", soldPrice = 4000,
                soldAt = localMillis(2026, 6, 11), soldStore = "mercari"
            ),
            item(
                id = 4, title = "出品中", status = "LISTED", price = 1500,
                createdAt = now, listedStores = "yahoo_furima"
            )
        )

        val storeRows = ItemFilterSorter.computeStoreBreakdown(
            items, settings = settings, range = TimeRange.ALL_TIME, nowMillis = now
        )
        val yahoo = storeRows.first { it.key == "yahoo_furima" }
        assertEquals(2, yahoo.soldCount)
        assertEquals(3000, yahoo.totalSales)
        assertEquals(1, yahoo.listedCount)
        val mercari = storeRows.first { it.key == "mercari" }
        assertEquals(1, mercari.soldCount)
        assertEquals(4000, mercari.totalSales)

        val monthlyRows = ItemFilterSorter.computeMonthlyBreakdown(
            items, settings = settings, range = TimeRange.ALL_TIME, nowMillis = now
        )
        assertEquals(listOf("2026-06", "2026-05"), monthlyRows.map { it.key })
        assertEquals(2, monthlyRows[0].soldCount)
        assertEquals(6000, monthlyRows[0].totalSales)
        assertEquals(1, monthlyRows[1].soldCount)
        assertEquals(1000, monthlyRows[1].totalSales)
    }
}
