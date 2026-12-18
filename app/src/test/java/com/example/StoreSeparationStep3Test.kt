package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import com.example.myapplication.data.local.DefaultSettings
import com.example.myapplication.data.local.FeePreset
import com.example.myapplication.data.local.ItemEntity
import com.example.myapplication.data.local.ItemWithPhotos
import com.example.myapplication.data.local.StoreDefinition
import com.example.myapplication.data.local.alignPresetsWithStores
import com.example.myapplication.data.local.deleteStoreAndAlignPresets
import com.example.myapplication.ui.ItemFilterSorter
import com.example.myapplication.ui.STORE_FILTER_UNSET
import com.example.myapplication.ui.SalesFilterOptions
import com.example.myapplication.ui.SearchScope
import com.example.myapplication.ui.SortOption
import com.example.myapplication.ui.TimeRange
import com.example.myapplication.ui.components.StoreMultiSelectDropdown
import com.example.myapplication.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

/**
 * ストア分離ステップ3 (Android UI & ロジック) の検証:
 * - 一覧フィルタの状態連動・複数ストア判定と検索範囲
 * - 売上集計 (サマリー / ストア別内訳 / 月別) の複数ストア合算
 * - 選択トグル・削除済みストアID抽出
 * - ストア削除時のプリセット legacy 整合 (親参照掃除・復活防止・最後の1件保護)
 * - チェックボックス付きドロップダウンがチェックで閉じないこと
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StoreSeparationStep3Test {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun item(
        id: Int,
        title: String = "商品$id",
        description: String = "",
        status: String = "LISTED",
        price: Int = 1000,
        soldPrice: Int = 0,
        soldAt: Long? = null,
        soldStore: String = "",
        listedStores: String = "",
        externalOrderId: String = ""
    ): ItemWithPhotos = ItemWithPhotos(
        item = ItemEntity(
            id = id,
            title = title,
            description = description,
            status = status,
            price = price,
            soldPrice = soldPrice,
            createdAt = 1000L * id,
            soldAt = soldAt,
            soldStore = soldStore,
            listedStores = listedStores,
            externalOrderId = externalOrderId
        ),
        photos = emptyList()
    )

    private fun localMillis(year: Int, month: Int, day: Int): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day, 12, 0, 0)
        }.timeInMillis

    @Test
    fun listFilter_statusLinkedMultiStore() {
        val settings = DefaultSettings()
        val items = listOf(
            // 出品中: listedStores 基準
            item(id = 1, status = "LISTED", listedStores = "yahoo_furima,mercari"),
            item(id = 2, status = "LISTED", listedStores = "rakuma"),
            item(id = 3, status = "LISTED", listedStores = ""),
            // 発送準備中: soldStore 基準 (listedStores に yahoo があっても成約は mercari)
            item(id = 4, status = "SHIPPING", listedStores = "yahoo_furima,mercari", soldStore = "mercari"),
            item(id = 5, status = "SOLD", listedStores = "yahoo_furima", soldStore = "yahoo_furima"),
            item(id = 6, status = "DRAFT", listedStores = "mercari")
        )

        fun filtered(status: String, stores: Set<String>): List<Int> =
            ItemFilterSorter.filterAndSortItems(
                items, query = "", status = status,
                sort = SortOption.DATE_ASC, settings = settings,
                selectedStoreFilters = stores
            ).map { it.item.id }

        // 空集合 = 全ストア
        assertEquals(listOf(1, 2, 3), filtered("LISTED", emptySet()))
        // LISTED は listedStores の OR 判定
        assertEquals(listOf(1), filtered("LISTED", setOf("mercari")))
        assertEquals(listOf(1, 2), filtered("LISTED", setOf("mercari", "rakuma")))
        assertEquals(listOf(3), filtered("LISTED", setOf(STORE_FILTER_UNSET)))
        // SHIPPING / SOLD は soldStore 基準
        assertEquals(listOf(4), filtered("SHIPPING", setOf("mercari")))
        assertEquals(emptyList<Int>(), filtered("SHIPPING", setOf("yahoo_furima")))
        assertEquals(listOf(5), filtered("SOLD", setOf("yahoo_furima", "rakuma")))
        // DRAFT は listedStores 基準
        assertEquals(listOf(6), filtered("DRAFT", setOf("mercari")))
        // ALL はアイテムの状態で基準が切り替わる
        assertEquals(listOf(1, 4, 6), filtered("ALL", setOf("mercari")))
        assertEquals(listOf(3), filtered("ALL", setOf(STORE_FILTER_UNSET)))
    }

    @Test
    fun listFilter_searchScope() {
        val settings = DefaultSettings()
        val items = listOf(
            item(
                id = 1, title = "天然石ブレスレット",
                description = "浄化済みです", externalOrderId = "z111111111"
            ),
            item(id = 2, title = "ネックレス", description = "ブレスレットとセット")
        )

        fun filtered(query: String, scope: SearchScope): List<Int> =
            ItemFilterSorter.filterAndSortItems(
                items, query = query, status = "ALL",
                sort = SortOption.DATE_ASC, settings = settings,
                searchScope = scope
            ).map { it.item.id }

        // ALL はタイトル+本文+外部ID
        assertEquals(listOf(1, 2), filtered("ブレスレット", SearchScope.ALL))
        assertEquals(listOf(1), filtered("z111111111", SearchScope.ALL))
        // TITLE はタイトルのみ (本文・外部IDでは引けない)
        assertEquals(listOf(1), filtered("ブレスレット", SearchScope.TITLE))
        assertEquals(emptyList<Int>(), filtered("z111111111", SearchScope.TITLE))
        // DESCRIPTION は本文のみ
        assertEquals(listOf(2), filtered("ブレスレット", SearchScope.DESCRIPTION))
        assertEquals(listOf(1), filtered("浄化", SearchScope.DESCRIPTION))
    }

    @Test
    fun salesMultiStore_summaryBreakdownMonthlyAndListedCount() {
        val now = localMillis(2026, 6, 15)
        val settings = DefaultSettings()
        val items = listOf(
            item(
                id = 1, status = "SOLD", soldPrice = 1000,
                soldAt = localMillis(2026, 5, 10), soldStore = "yahoo_furima"
            ),
            item(
                id = 2, status = "SOLD", soldPrice = 2000,
                soldAt = localMillis(2026, 6, 10), soldStore = "mercari"
            ),
            item(
                id = 3, status = "SOLD", soldPrice = 4000,
                soldAt = localMillis(2026, 6, 11), soldStore = ""
            ),
            item(id = 4, status = "LISTED", listedStores = "mercari"),
            item(id = 5, status = "LISTED", listedStores = ""),
            item(id = 6, status = "LISTED", listedStores = "yahoo_furima")
        )
        val options = SalesFilterOptions(
            selectedStoreFilters = setOf("mercari", STORE_FILTER_UNSET)
        )

        val summary = ItemFilterSorter.computePeriodSalesSummary(
            items, settings = settings, range = TimeRange.ALL_TIME,
            nowMillis = now, options = options
        )
        assertEquals(2, summary.soldCount)
        assertEquals(6000, summary.totalSales)
        // 出品中件数も選択ストア (mercari + 未設定) に連動する
        assertEquals(2, summary.listedCount)

        // ストア別内訳は選択中の行だけを出す
        val storeRows = ItemFilterSorter.computeStoreBreakdown(
            items, settings = settings, range = TimeRange.ALL_TIME,
            nowMillis = now, options = options
        )
        assertEquals(setOf("mercari", STORE_FILTER_UNSET), storeRows.map { it.key }.toSet())
        assertEquals(2000, storeRows.first { it.key == "mercari" }.totalSales)
        assertEquals(1, storeRows.first { it.key == "mercari" }.listedCount)
        assertEquals(4000, storeRows.first { it.key == STORE_FILTER_UNSET }.totalSales)

        // 月別も合算に連動する
        val monthlyRows = ItemFilterSorter.computeMonthlyBreakdown(
            items, settings = settings, range = TimeRange.ALL_TIME,
            nowMillis = now, options = options
        )
        assertEquals(listOf("2026-06"), monthlyRows.map { it.key })
        assertEquals(6000, monthlyRows[0].totalSales)

        // 確定申告CSVの対象抽出 (filterSoldItemsForSales) も同じ集合で絞られる
        val csvTargets = ItemFilterSorter.filterSoldItemsForSales(
            items, range = TimeRange.ALL_TIME, options = options, nowMillis = now
        )
        assertEquals(listOf(2, 3), csvTargets.map { it.item.id }.sorted())
    }

    @Test
    fun salesSearchScope_linkage() {
        val now = localMillis(2026, 6, 15)
        val settings = DefaultSettings()
        val items = listOf(
            item(
                id = 1, title = "ブレスレット", description = "天然石",
                status = "SOLD", soldPrice = 1000, soldAt = now
            )
        )

        fun summary(scope: SearchScope) = ItemFilterSorter.computePeriodSalesSummary(
            items, settings = settings, range = TimeRange.ALL_TIME, nowMillis = now,
            options = SalesFilterOptions(linkSearchQuery = true, searchScope = scope),
            searchQuery = "天然石"
        )

        assertEquals(1, summary(SearchScope.ALL).soldCount)
        assertEquals(0, summary(SearchScope.TITLE).soldCount)
        assertEquals(1, summary(SearchScope.DESCRIPTION).soldCount)
    }

    @Test
    fun toggleAndUnknownStoreIds() {
        // トグル: 追加・解除・全解除で空集合 (全ストア) に戻る
        var selected = ItemFilterSorter.toggleStoreFilterSelection(emptySet(), "mercari")
        assertEquals(setOf("mercari"), selected)
        selected = ItemFilterSorter.toggleStoreFilterSelection(selected, STORE_FILTER_UNSET)
        assertEquals(setOf("mercari", STORE_FILTER_UNSET), selected)
        selected = ItemFilterSorter.toggleStoreFilterSelection(selected, "mercari")
        selected = ItemFilterSorter.toggleStoreFilterSelection(selected, STORE_FILTER_UNSET)
        assertEquals(emptySet<String>(), selected)
        // "ALL" / 空文字は要素にならない
        assertEquals(
            setOf("mercari"),
            ItemFilterSorter.toggleStoreFilterSelection(setOf("mercari"), "ALL")
        )

        val items = listOf(
            item(id = 1, status = "LISTED", listedStores = "yahoo_furima,old_shop"),
            item(id = 2, status = "SOLD", soldStore = "gone_store"),
            item(id = 3, status = "SOLD", soldStore = "mercari")
        )
        val registered = setOf("yahoo_furima", "mercari", "rakuma")
        // 一覧用: listed + sold の削除済みID
        assertEquals(
            listOf("gone_store", "old_shop"),
            ItemFilterSorter.unknownStoreIdsInItems(items, registered, includeListed = true)
        )
        // 売上用: soldStore のみ
        assertEquals(
            listOf("gone_store"),
            ItemFilterSorter.unknownStoreIdsInItems(items, registered, includeListed = false)
        )
        // 選択中の未登録IDも含める (外せるように)
        assertEquals(
            listOf("gone_store", "selected_old"),
            ItemFilterSorter.unknownStoreIdsInItems(
                items, registered,
                selectedStoreSet = setOf("selected_old", STORE_FILTER_UNSET),
                includeListed = false
            )
        )
    }

    @Test
    fun alignPresetsWithStores_parentAndLegacy() {
        val stores = DefaultSettings.defaultStores
        val presets = listOf(
            // 自身がストアの legacy プリセット
            FeePreset(
                id = "yahoo_furima", name = "Yahoo!フリマ (基本)",
                feeRatePercent = 5, shippingCost = 210, expenseCost = 55,
                isStore = false, storeId = "yahoo_furima"
            ),
            // 親ストアを持つ発送プリセット
            FeePreset(
                id = "yupaket_mini", name = "ゆうパケットポストmini",
                feeRatePercent = 5, shippingCost = 160, expenseCost = 20,
                isStore = false, storeId = "yahoo_furima"
            ),
            // 親を他ストアへ変更した同名IDプリセット (案A: 整合で戻される)
            FeePreset(
                id = "mercari", name = "メルカリ (ネコポス)",
                feeRatePercent = 10, shippingCost = 210, expenseCost = 55,
                isStore = false, storeId = "rakuma",
                storeColor = "#000000", csvFormatHint = "stale"
            ),
            // 他ストア配下の通常発送プリセット (同名でない)
            FeePreset(
                id = "rakuma_large", name = "ラクマ大型",
                feeRatePercent = 10, shippingCost = 750, expenseCost = 55,
                isStore = true, storeId = "rakuma",
                storeColor = "#2563EB", csvFormatHint = "rakuma"
            ),
            // 親なし
            FeePreset(
                id = "custom_1", name = "独自",
                feeRatePercent = 10, shippingCost = 500, expenseCost = 55
            )
        )

        val aligned = alignPresetsWithStores(presets, stores)
        val yahoo = aligned.first { it.id == "yahoo_furima" }
        assertTrue(yahoo.isStore)
        assertEquals("#EF4444", yahoo.storeColor)
        assertEquals("yahoo_furima", yahoo.csvFormatHint)

        val yupaket = aligned.first { it.id == "yupaket_mini" }
        assertFalse(yupaket.isStore)
        assertEquals("yahoo_furima", yupaket.storeId)

        // 同名IDプリセットは他ストア配下化できず、ストアプリセットに固定される
        // (色・CSVヒントもストア側の値へ揃う)
        val mercariPreset = aligned.first { it.id == "mercari" }
        assertTrue(mercariPreset.isStore)
        assertEquals("mercari", mercariPreset.storeId)
        assertEquals("#DC2626", mercariPreset.storeColor)
        assertEquals("", mercariPreset.csvFormatHint)
        // ストア自体は消えていない
        assertTrue(stores.any { it.id == "mercari" })

        // 同名でない通常プリセットは他ストア配下の発送プリセット化でき、
        // legacy を残さない (storeId は保持)
        val rakumaLarge = aligned.first { it.id == "rakuma_large" }
        assertFalse(rakumaLarge.isStore)
        assertEquals("rakuma", rakumaLarge.storeId)
        assertEquals("", rakumaLarge.storeColor)
        assertEquals("", rakumaLarge.csvFormatHint)

        val custom = aligned.first { it.id == "custom_1" }
        assertFalse(custom.isStore)
        assertEquals("", custom.storeId)
    }

    @Test
    fun alignPresetsWithStores_clearsDanglingParentStoreId() {
        val stores = DefaultSettings.defaultStores
        val presets = listOf(
            // 親ストアが削除済み (stores に存在しない) の発送プリセット
            FeePreset(
                id = "orphan_preset", name = "親なし化した発送",
                feeRatePercent = 10, shippingCost = 210, expenseCost = 55,
                isStore = false, storeId = "deleted_store"
            ),
            // 親ストアが実在する発送プリセット (保持される)
            FeePreset(
                id = "yupaket_mini", name = "ゆうパケットポストmini",
                feeRatePercent = 5, shippingCost = 160, expenseCost = 20,
                isStore = false, storeId = "yahoo_furima"
            )
        )

        val aligned = alignPresetsWithStores(presets, stores)
        val orphan = aligned.first { it.id == "orphan_preset" }
        assertFalse(orphan.isStore)
        assertEquals("", orphan.storeId)

        val yupaket = aligned.first { it.id == "yupaket_mini" }
        assertEquals("yahoo_furima", yupaket.storeId)
    }

    @Test
    fun deleteStore_cleansParentRefsAndProtectsLast() {
        val stores = DefaultSettings.defaultStores
        val presets = DefaultSettings.defaultPresets + FeePreset(
            id = "custom_1", name = "メルカリ大型",
            feeRatePercent = 10, shippingCost = 750, expenseCost = 55,
            isStore = false, storeId = "mercari"
        )

        val (nextStores, nextPresets) = deleteStoreAndAlignPresets(stores, presets, "mercari")
        assertEquals(listOf("yahoo_furima", "rakuma"), nextStores.map { it.id })
        // 自身が削除ストアだったプリセットは legacy を掃除して発送プリセットに戻る
        val mercariPreset = nextPresets.first { it.id == "mercari" }
        assertFalse(mercariPreset.isStore)
        assertEquals("", mercariPreset.storeId)
        assertEquals("", mercariPreset.storeColor)
        // 親参照も掃除される (削除済みストアの復活防止)
        assertEquals("", nextPresets.first { it.id == "custom_1" }.storeId)
        // 他ストアのプリセットはそのまま
        assertTrue(nextPresets.first { it.id == "yahoo_furima" }.isStore)
        assertEquals("yahoo_furima", nextPresets.first { it.id == "yupaket_mini" }.storeId)

        // 最後の1件は削除不可
        val single = listOf(StoreDefinition(id = "only", name = "唯一"))
        val (sameStores, samePresets) = deleteStoreAndAlignPresets(single, presets, "only")
        assertEquals(single, sameStores)
        assertEquals(presets, samePresets)

        // 存在しないIDも何もしない
        val (unchangedStores, unchangedPresets) =
            deleteStoreAndAlignPresets(stores, presets, "no_such_store")
        assertEquals(stores, unchangedStores)
        assertEquals(presets, unchangedPresets)
    }

    @Test
    fun storeMultiSelectDropdown_staysOpenOnCheckAndAllClears() {
        var selected by mutableStateOf<Set<String>>(emptySet())
        composeTestRule.setContent {
            MyApplicationTheme {
                StoreMultiSelectDropdown(
                    stores = DefaultSettings.defaultStores,
                    unknownStoreIds = listOf("old_shop"),
                    selectedStoreIds = selected,
                    onSelectionChange = { selected = it },
                    resolveStoreName = { storeId ->
                        DefaultSettings().resolveStoreName(storeId)
                    },
                    testTag = "test_store_dropdown"
                )
            }
        }

        // 閉じた表示は要約ラベル
        composeTestRule.onNodeWithText("全ストア").assertIsDisplayed()
        composeTestRule.onNodeWithTag("test_store_dropdown").performClick()

        // 最上段「すべて」+ 登録ストア + 削除済み + 未設定
        composeTestRule.onNodeWithText("すべて（制限なし）").assertIsDisplayed()
        composeTestRule.onNodeWithText("old_shop（削除済み）").assertIsDisplayed()
        composeTestRule.onNodeWithText("未設定").assertIsDisplayed()

        // チェックしてもメニューは閉じず、連続選択できる
        composeTestRule.onNodeWithTag("test_store_dropdown_option_mercari")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.runOnIdle { assertEquals(setOf("mercari"), selected) }
        composeTestRule.onNodeWithText("すべて（制限なし）").assertIsDisplayed()

        composeTestRule.onNodeWithTag("test_store_dropdown_option_rakuma")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.runOnIdle {
            assertEquals(setOf("mercari", "rakuma"), selected)
        }

        // 「すべて」で全解除 = 全ストア復帰
        composeTestRule.onNodeWithTag("test_store_dropdown_option_all")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.runOnIdle { assertEquals(emptySet<String>(), selected) }
    }
}
