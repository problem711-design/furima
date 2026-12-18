package com.example

import com.example.myapplication.data.local.DefaultSettings
import com.example.myapplication.data.local.FeePreset
import com.example.myapplication.data.local.ItemEntity
import com.example.myapplication.data.local.StoreDefinition
import com.example.myapplication.data.local.deriveLegacyPresetStoreFields
import com.example.myapplication.data.local.migrateStoresFromPresets
import com.example.myapplication.data.local.normalizeFeePresets
import com.example.myapplication.data.local.normalizeStores
import com.example.myapplication.data.local.syncStoresWithPresetChanges
import com.example.myapplication.data.server.SyncSettingsDto
import com.example.myapplication.ui.ItemFilterSorter
import com.example.myapplication.ui.STORE_FILTER_UNSET
import com.example.myapplication.ui.SearchScope
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ストア分離ステップ1 (基盤・同期・マイグレーション) の検証:
 * - stores 欠落旧データからのマイグレーション (既定3ストア名整理・独自ストア保持)
 * - stores 正規化の0件保護と legacy フィールド導出
 * - 既存 UI のプリセット操作 (isStore 切替・削除) の stores 反映
 * - 状態連動ストア判定 / 売上ストア判定 / 要約ラベル
 * - SyncSettingsDto の stores 欠落 (旧サーバー) 互換
 */
class StoreSeparationStep1Test {

    private fun item(
        status: String = "LISTED",
        listedStores: String = "",
        soldStore: String = ""
    ): ItemEntity = ItemEntity(
        id = 1,
        title = "テスト商品",
        status = status,
        listedStores = listedStores,
        soldStore = soldStore
    )

    @Test
    fun migration_renamesDefaultStoresAndKeepsCustomStore() {
        val presets = normalizeFeePresets(
            DefaultSettings.defaultPresets + FeePreset(
                id = "custom_shop",
                name = "自前ショップ (送料込み)",
                feeRatePercent = 0,
                shippingCost = 0,
                expenseCost = 0,
                isStore = true,
                storeId = "custom_shop",
                storeColor = "#123456",
                csvFormatHint = "custom"
            )
        )
        val stores = migrateStoresFromPresets(presets)
        assertEquals(
            listOf("yahoo_furima", "mercari", "rakuma", "custom_shop"),
            stores.map { it.id }
        )
        // 既定3ストアは純粋なサイト名へ整理、独自ストアは既存名称のまま
        assertEquals("Yahoo!フリマ", stores[0].name)
        assertEquals("メルカリ", stores[1].name)
        assertEquals("楽天ラクマ", stores[2].name)
        assertEquals("自前ショップ (送料込み)", stores[3].name)
        assertEquals("#123456", stores[3].storeColor)
        assertEquals("custom", stores[3].csvFormatHint)
        // yupaket_mini は発送プリセットなのでストア化されない
        assertFalse(stores.any { it.id == "yupaket_mini" })
    }

    @Test
    fun migration_fromLegacyPresetsWithoutStoreFields() {
        // isStore キーが無い旧JSON相当 (全て false / 空)
        val legacy = listOf(
            FeePreset(id = "yahoo_furima", name = "Yahoo!フリマ (基本)", feeRatePercent = 5, shippingCost = 210, expenseCost = 55),
            FeePreset(id = "yupaket_mini", name = "ゆうパケットポストmini", feeRatePercent = 5, shippingCost = 160, expenseCost = 20)
        )
        val stores = migrateStoresFromPresets(normalizeFeePresets(legacy))
        assertEquals(listOf("yahoo_furima"), stores.map { it.id })
        assertEquals("Yahoo!フリマ", stores[0].name)
    }

    @Test
    fun normalizeStores_neverReturnsEmpty() {
        // stores 空 + プリセットもストア無し → 既定ストアへ戻る (0件保護)
        val stores = normalizeStores(emptyList(), emptyList())
        assertEquals(DefaultSettings.defaultStores.map { it.id }, stores.map { it.id })
        // 空ID・重複は除去される
        val deduped = normalizeStores(
            listOf(
                StoreDefinition(id = "", name = "空"),
                StoreDefinition(id = "mercari", name = "メルカリ"),
                StoreDefinition(id = "mercari", name = "重複")
            ),
            emptyList()
        )
        assertEquals(listOf("mercari"), deduped.map { it.id })
        assertEquals("メルカリ", deduped[0].name)
    }

    @Test
    fun normalizeStores_existingStoresDoNotResurrectDeletedStore() {
        // stores が存在する場合は stores を正とし、isStore プリセットが
        // 残っていても削除済みストア (rakuma) を復活させない
        val presets = normalizeFeePresets(DefaultSettings.defaultPresets)
        val stores = normalizeStores(
            listOf(StoreDefinition(id = "mercari", name = "メルカリ", storeColor = "#DC2626")),
            presets
        )
        assertEquals(listOf("mercari"), stores.map { it.id })
        // legacy 導出で rakuma プリセットは発送プリセットへ戻る
        val derived = deriveLegacyPresetStoreFields(presets, stores)
        val rakuma = derived.first { it.id == "rakuma" }
        assertFalse(rakuma.isStore)
        assertEquals("", rakuma.storeId)
        assertEquals("", rakuma.storeColor)
        // stores が空のときだけマイグレーション復元する
        val restored = normalizeStores(emptyList(), presets)
        assertEquals(listOf("yahoo_furima", "mercari", "rakuma"), restored.map { it.id })
    }

    @Test
    fun deriveLegacyFields_storeIsAuthoritative() {
        val stores = listOf(
            StoreDefinition(id = "mercari", name = "メルカリ", storeColor = "#DC2626")
        )
        val presets = listOf(
            // stores にあるのに isStore=false → true へ導出、色もストア側
            FeePreset(id = "mercari", name = "メルカリ便", feeRatePercent = 10, shippingCost = 210, expenseCost = 55),
            // stores に無いのに isStore=true → 発送プリセットへ戻す
            FeePreset(
                id = "rakuma", name = "楽天ラクマ便", feeRatePercent = 10, shippingCost = 180,
                expenseCost = 55, isStore = true, storeId = "rakuma", storeColor = "#2563EB"
            ),
            // 他ストア紐づけの発送プリセットはそのまま
            FeePreset(
                id = "yupaket_mini", name = "ゆうパケットポストmini", feeRatePercent = 5,
                shippingCost = 160, expenseCost = 20, isStore = false, storeId = "mercari"
            )
        )
        val derived = deriveLegacyPresetStoreFields(presets, stores)
        assertTrue(derived[0].isStore)
        assertEquals("mercari", derived[0].storeId)
        assertEquals("#DC2626", derived[0].storeColor)
        assertFalse(derived[1].isStore)
        assertEquals("", derived[1].storeId)
        assertEquals("", derived[1].storeColor)
        assertFalse(derived[2].isStore)
        assertEquals("mercari", derived[2].storeId)
    }

    @Test
    fun syncStoresWithPresetChanges_toggleOffAndDeleteRemoveStore() {
        val previous = normalizeFeePresets(DefaultSettings.defaultPresets)
        val stores = migrateStoresFromPresets(previous)
        // メルカリの isStore を OFF にする (既存 UI 操作)
        val toggledOff = previous.map {
            if (it.id == "mercari") it.copy(isStore = false, storeId = "", storeColor = "") else it
        }
        val afterToggle = syncStoresWithPresetChanges(previous, toggledOff, stores)
        assertEquals(listOf("yahoo_furima", "rakuma"), afterToggle.map { it.id })

        // ラクマプリセットを削除する
        val deleted = previous.filter { it.id != "rakuma" }
        val afterDelete = syncStoresWithPresetChanges(previous, deleted, stores)
        assertEquals(listOf("yahoo_furima", "mercari"), afterDelete.map { it.id })

        // 新規ストアプリセット追加でストアも増える
        val added = previous + FeePreset(
            id = "custom_1", name = "新規ストア", feeRatePercent = 5, shippingCost = 200,
            expenseCost = 50, isStore = true, storeId = "custom_1", storeColor = "#000000"
        )
        val afterAdd = syncStoresWithPresetChanges(previous, added, stores)
        assertTrue(afterAdd.any { it.id == "custom_1" && it.name == "新規ストア" })

        // 既存 isStore プリセットに対応ストアが無いだけでは復活させない
        // (ストアだけ削除した後のプリセット保存を想定)
        val withoutRakuma = stores.filter { it.id != "rakuma" }
        val afterUnchangedSave = syncStoresWithPresetChanges(previous, previous, withoutRakuma)
        assertEquals(listOf("yahoo_furima", "mercari"), afterUnchangedSave.map { it.id })
    }

    @Test
    fun syncStoresWithPresetChanges_customStoreRenameFollowsPreset() {
        val custom = FeePreset(
            id = "custom_shop", name = "自前ショップ", feeRatePercent = 0,
            shippingCost = 0, expenseCost = 0, isStore = true,
            storeId = "custom_shop", storeColor = "#123456"
        )
        val previous = normalizeFeePresets(DefaultSettings.defaultPresets + custom)
        val stores = migrateStoresFromPresets(previous)
        // 独自ストアはプリセット側リネームに追随し、既定ストアは純粋名を保護する
        val renamed = previous.map {
            when (it.id) {
                "custom_shop" -> it.copy(name = "自前ショップ改")
                "yahoo_furima" -> it.copy(name = "Yahoo!フリマ (改名)")
                else -> it
            }
        }
        val after = syncStoresWithPresetChanges(previous, renamed, stores)
        assertEquals("自前ショップ改", after.first { it.id == "custom_shop" }.name)
        assertEquals("Yahoo!フリマ", after.first { it.id == "yahoo_furima" }.name)
    }

    @Test
    fun matchesStoreSetByStatus_statusLinkedBasis() {
        val listed = item(status = "LISTED", listedStores = "yahoo_furima,mercari")
        val sold = item(status = "SOLD", listedStores = "yahoo_furima,mercari", soldStore = "mercari")
        val unsetListed = item(status = "LISTED", listedStores = "")
        val unsetSold = item(status = "SHIPPING", listedStores = "yahoo_furima", soldStore = "")

        // 空集合 = 全ストア
        assertTrue(ItemFilterSorter.matchesStoreSetByStatus(listed, "LISTED", emptySet()))
        assertTrue(ItemFilterSorter.matchesStoreSetByStatus(sold, "SOLD", emptySet()))
        // LISTED は listedStores 基準 (複数選択は OR)
        assertTrue(ItemFilterSorter.matchesStoreSetByStatus(listed, "LISTED", setOf("mercari")))
        assertFalse(ItemFilterSorter.matchesStoreSetByStatus(listed, "LISTED", setOf("rakuma")))
        // SOLD / SHIPPING は soldStore 基準 (listedStores にあっても成約先で判定)
        assertTrue(ItemFilterSorter.matchesStoreSetByStatus(sold, "SOLD", setOf("mercari")))
        assertFalse(ItemFilterSorter.matchesStoreSetByStatus(sold, "SOLD", setOf("yahoo_furima")))
        // ALL はアイテムのステータスで基準を切り替える
        assertTrue(ItemFilterSorter.matchesStoreSetByStatus(listed, "ALL", setOf("yahoo_furima")))
        assertFalse(ItemFilterSorter.matchesStoreSetByStatus(sold, "ALL", setOf("yahoo_furima")))
        // 未設定判定
        assertTrue(ItemFilterSorter.matchesStoreSetByStatus(unsetListed, "LISTED", setOf(STORE_FILTER_UNSET)))
        assertFalse(ItemFilterSorter.matchesStoreSetByStatus(unsetListed, "LISTED", setOf("mercari")))
        assertTrue(ItemFilterSorter.matchesStoreSetByStatus(unsetSold, "SHIPPING", setOf(STORE_FILTER_UNSET)))
        // 未設定 + 特定ストアの複合選択
        assertTrue(
            ItemFilterSorter.matchesStoreSetByStatus(
                unsetListed, "LISTED", setOf(STORE_FILTER_UNSET, "mercari")
            )
        )
    }

    @Test
    fun matchesSalesTargetStores_soldStoreBasis() {
        val sold = item(status = "SOLD", soldStore = "rakuma")
        val unset = item(status = "SOLD", soldStore = "")
        assertTrue(ItemFilterSorter.matchesSalesTargetStores(sold, emptySet()))
        assertTrue(ItemFilterSorter.matchesSalesTargetStores(sold, setOf("mercari", "rakuma")))
        assertFalse(ItemFilterSorter.matchesSalesTargetStores(sold, setOf("mercari")))
        assertTrue(ItemFilterSorter.matchesSalesTargetStores(unset, setOf(STORE_FILTER_UNSET)))
        assertFalse(ItemFilterSorter.matchesSalesTargetStores(unset, setOf("rakuma")))
    }

    @Test
    fun storeFilterSummaryLabel_formats() {
        val resolve: (String) -> String = { id ->
            DefaultSettings().resolveStoreName(id)
        }
        assertEquals("全ストア", ItemFilterSorter.storeFilterSummaryLabel(emptySet(), resolve))
        assertEquals("メルカリ", ItemFilterSorter.storeFilterSummaryLabel(setOf("mercari"), resolve))
        assertEquals(
            "Yahoo!フリマ・メルカリ",
            ItemFilterSorter.storeFilterSummaryLabel(linkedSetOf("yahoo_furima", "mercari"), resolve)
        )
        assertEquals(
            "Yahoo!フリマ ほか2件",
            ItemFilterSorter.storeFilterSummaryLabel(
                linkedSetOf("yahoo_furima", "mercari", "rakuma"), resolve
            )
        )
        assertEquals(
            "未設定",
            ItemFilterSorter.storeFilterSummaryLabel(setOf(STORE_FILTER_UNSET), resolve)
        )
    }

    @Test
    fun searchScope_typeDefined() {
        assertEquals(
            listOf(SearchScope.ALL, SearchScope.TITLE, SearchScope.DESCRIPTION),
            SearchScope.values().toList()
        )
    }

    @Test
    fun syncSettingsDto_missingStoresKeyIsNullForMigration() {
        val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
        val adapter = moshi.adapter(SyncSettingsDto::class.java)
        // 旧サーバー応答 (stores キー無し)
        val legacyJson = """
            {"defaultFeeRatePercent":5,"defaultShippingCost":210,"defaultExpenseCost":55,
             "activePresetId":"yahoo_furima",
             "presets":[{"id":"yahoo_furima","name":"Yahoo!フリマ (基本)","feeRatePercent":5,
               "shippingCost":210,"expenseCost":55,"isStore":true,"storeId":"yahoo_furima",
               "storeColor":"#EF4444","csvFormatHint":"yahoo_furima"}],
             "settingsUpdatedAt":123}
        """.trimIndent()
        val legacy = adapter.fromJson(legacyJson)
        assertNull(legacy?.stores)

        // 新形式 (stores あり) はそのまま読める
        val newJson = """
            {"defaultFeeRatePercent":5,"defaultShippingCost":210,"defaultExpenseCost":55,
             "activePresetId":"yahoo_furima","presets":[],
             "stores":[{"id":"mercari","name":"メルカリ","storeColor":"#DC2626","csvFormatHint":""}],
             "settingsUpdatedAt":456}
        """.trimIndent()
        val parsed = adapter.fromJson(newJson)
        assertEquals(1, parsed?.stores?.size)
        assertEquals("mercari", parsed?.stores?.firstOrNull()?.id)
        assertEquals("メルカリ", parsed?.stores?.firstOrNull()?.name)
    }
}
