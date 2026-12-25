package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.myapplication.data.FleaMarketRepository
import com.example.myapplication.data.local.AppDatabase
import com.example.myapplication.data.local.DefaultSettings
import com.example.myapplication.data.local.FeePreset
import com.example.myapplication.data.local.ItemEntity
import com.example.myapplication.data.local.normalizeFeePresets
import com.example.myapplication.data.server.PcServerClient
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Phase 1a (データ基盤) の検証:
 * - normalizeFeePresets の旧JSON互換 (isStore 自動昇格 / yupaket_mini 除外)
 * - ItemEntity の actualFeeCost / costPrice を含む利益計算 (注記1)
 * - duplicateItemForRelist / mergeItems の引き継ぎ＆リセット (注記9)
 * - ServerItemMergeEngine の updatedAt 比較による LWW (注記3)
 * - Room v7 で新フィールドを保存・読戻しできること
 *
 * 注意: MIGRATION_6_7 自体 (v6 テーブルへの ALTER 適用) はここでは検証していない。
 * room-testing 依存が無く、SupportSQLiteDatabase のラッパ
 * (androidx.sqlite.db.framework.FrameworkSQLiteDatabase) が既存依存の
 * 公開APIとして使える確証が持てなかったため、不確かなAPIは使わず
 * 「v7 で開ける / 新カラムが存在する / 値が往復する」確認に留める。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StoreAndProfitSyncTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: FleaMarketRepository
    private lateinit var pcServerClient: PcServerClient

    private fun resetDatabaseSingleton() {
        try {
            val instanceField = AppDatabase::class.java.getDeclaredField("INSTANCE")
            instanceField.isAccessible = true
            (instanceField.get(null) as? AppDatabase)?.close()
            instanceField.set(null, null)
        } catch (_: Exception) {
        }
    }

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("flea_market_settings", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("flea_market_sync_tombstones", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("pc_sync_prefs", Context.MODE_PRIVATE).edit().clear().commit()

        resetDatabaseSingleton()
        context.deleteDatabase("flea_market_database")

        db = AppDatabase.getDatabase(context)
        repository = FleaMarketRepository(context)
        pcServerClient = PcServerClient(context, repository)
    }

    @After
    fun tearDown() {
        resetDatabaseSingleton()
        context.deleteDatabase("flea_market_database")
    }

    // ------------------------------------------------------------------
    // 1. normalizeFeePresets 旧JSON互換
    // ------------------------------------------------------------------

    private fun legacyPreset(id: String, name: String, fee: Int, shipping: Int, expense: Int): FeePreset =
        FeePreset(
            id = id,
            name = name,
            feeRatePercent = fee,
            shippingCost = shipping,
            expenseCost = expense,
            isStore = false,
            storeId = "",
            storeColor = "",
            csvFormatHint = ""
        )

    @Test
    fun normalizeFeePresets_promotesLegacyPresetsExceptYupaketMini() {
        val legacy = listOf(
            legacyPreset("yahoo_furima", "Yahoo!フリマ (基本)", 5, 210, 55),
            legacyPreset("mercari", "メルカリ (ネコポス/ゆうパケット)", 10, 210, 55),
            legacyPreset("rakuma", "楽天ラクマ (かんたんラクマパック)", 10, 180, 55),
            legacyPreset("yupaket_mini", "ゆうパケットポストmini", 5, 160, 20)
        )

        val normalized = normalizeFeePresets(legacy)
        val byId = normalized.associateBy { it.id }

        for (storeId in listOf("yahoo_furima", "mercari", "rakuma")) {
            val preset = byId[storeId]
            assertNotNull("preset $storeId missing", preset)
            assertTrue("$storeId should be promoted to store", preset!!.isStore)
            assertEquals(storeId, preset.storeId)
        }
        val yupaket = byId["yupaket_mini"]
        assertNotNull(yupaket)
        assertFalse("yupaket_mini is a shipping preset, not a store", yupaket!!.isStore)
        assertEquals("", yupaket.storeId)
    }

    @Test
    fun normalizeFeePresets_doesNotPromoteWhenAStoreAlreadyExists() {
        val presets = listOf(
            legacyPreset("yahoo_furima", "Yahoo!フリマ (基本)", 5, 210, 55),
            FeePreset(
                id = "mercari",
                name = "メルカリ (ネコポス/ゆうパケット)",
                feeRatePercent = 10,
                shippingCost = 210,
                expenseCost = 55,
                isStore = true,
                storeId = "mercari",
                storeColor = "#DC2626",
                csvFormatHint = ""
            ),
            legacyPreset("custom_shop", "カスタム店", 8, 300, 40),
            legacyPreset("yupaket_mini", "ゆうパケットポストmini", 5, 160, 20)
        )

        val byId = normalizeFeePresets(presets).associateBy { it.id }

        assertTrue(byId["mercari"]!!.isStore)
        assertEquals("mercari", byId["mercari"]!!.storeId)
        assertEquals("#DC2626", byId["mercari"]!!.storeColor)
        // isStore=true が既に1件あるので、他のプリセットは昇格しない
        assertFalse(byId["yahoo_furima"]!!.isStore)
        assertFalse(byId["custom_shop"]!!.isStore)
        assertFalse(byId["yupaket_mini"]!!.isStore)
    }

    @Test
    fun normalizeFeePresets_fixesNullStringsFromLegacyGsonJson() {
        // 旧JSON (新フィールドのキーが無い) を Gson で読むと、Kotlin の
        // デフォルト値を通らず null / false が入る (注記5・6)。
        // その状態から正規化で復旧できることを確認する。
        val legacyJson = """
            [
              {"id":"yahoo_furima","name":"Yahoo!フリマ (基本)","feeRatePercent":5,"shippingCost":210,"expenseCost":55},
              {"id":"mercari","name":"メルカリ","feeRatePercent":10,"shippingCost":210,"expenseCost":55},
              {"id":"yupaket_mini","name":"ゆうパケットポストmini","feeRatePercent":5,"shippingCost":160,"expenseCost":20}
            ]
        """.trimIndent()
        val type = object : TypeToken<List<FeePreset>>() {}.type
        val parsed: List<FeePreset> = Gson().fromJson(legacyJson, type)

        val byId = normalizeFeePresets(parsed).associateBy { it.id }

        assertTrue(byId["yahoo_furima"]!!.isStore)
        assertEquals("yahoo_furima", byId["yahoo_furima"]!!.storeId)
        assertTrue(byId["mercari"]!!.isStore)
        assertEquals("mercari", byId["mercari"]!!.storeId)
        assertFalse(byId["yupaket_mini"]!!.isStore)
        // null 文字列は "" に補正される
        for (preset in byId.values) {
            assertEquals("", preset.storeColor)
            assertEquals("", preset.csvFormatHint)
            assertNotNull(preset.storeId)
        }
    }

    @Test
    fun defaultSettings_storeHelpersExposeDefaultStores() {
        val settings = DefaultSettings()
        val storeIds = settings.storePresets().map { it.storeId.ifBlank { it.id } }
        assertTrue(storeIds.contains("yahoo_furima"))
        assertTrue(storeIds.contains("mercari"))
        assertTrue(storeIds.contains("rakuma"))
        assertFalse(storeIds.contains("yupaket_mini"))
        assertTrue(settings.resolveStoreName("yahoo_furima").contains("Yahoo"))
        assertEquals("yahoo_furima", settings.activeStoreIdOrPreset())
    }

    // ------------------------------------------------------------------
    // 2. ItemEntity 計算 (注記1)
    // ------------------------------------------------------------------

    private fun soldItem(
        soldPrice: Int,
        actualFeeCost: Int?,
        costPrice: Int = 0,
        shippingCost: Int = 210,
        expenseCost: Int = 55,
        feeRatePercent: Int = 10
    ): ItemEntity = ItemEntity(
        title = "計算検証",
        status = "SOLD",
        price = 2000,
        soldPrice = soldPrice,
        shippingCost = shippingCost,
        feeRatePercent = feeRatePercent,
        expenseCost = expenseCost,
        useCustomSettings = true,
        soldAt = 1700000000000L,
        listedStores = "yahoo_furima",
        soldStore = "yahoo_furima",
        costPrice = costPrice,
        actualFeeCost = actualFeeCost,
        externalOrderId = "z732628626"
    )

    @Test
    fun itemEntity_actualFeeCostZeroOverridesRateCalculation() {
        val settings = DefaultSettings()
        // 売却額1200・料率10%なら手数料120だが、無料キャンペーン実績0が優先される
        val item = soldItem(soldPrice = 1200, actualFeeCost = 0)
        assertEquals(0, item.getEffectiveFeeCost(settings))
        assertEquals(1200 - 0 - 210 - 55, item.getGrossProfitRaw(settings))
        assertEquals(1200 - 0 - 210, item.getPayoutEstimateRaw(settings))
        assertEquals(1200 - 0 - 210 - 55, item.getCalculatedProfit(settings))
    }

    @Test
    fun itemEntity_actualFeeCost59IsReflected() {
        val settings = DefaultSettings()
        val item = soldItem(soldPrice = 1200, actualFeeCost = 59)
        assertEquals(59, item.getEffectiveFeeCost(settings))
        assertEquals(876, item.getGrossProfitRaw(settings))
        assertEquals(931, item.getPayoutEstimateRaw(settings))
        assertEquals(876, item.getCalculatedProfit(settings))
    }

    @Test
    fun itemEntity_nullActualFeeCostFallsBackToRate() {
        val settings = DefaultSettings()
        val item = soldItem(soldPrice = 1200, actualFeeCost = null)
        assertEquals(120, item.getEffectiveFeeCost(settings))
        assertEquals(1200 - 120 - 210 - 55, item.getGrossProfitRaw(settings))
    }

    @Test
    fun itemEntity_rawProfitsKeepNegativeAndCalculatedProfitClamps() {
        val settings = DefaultSettings()
        // 売却額300 - 実績手数料59 - 送料210 - 経費55 = -24 (赤字)
        val item = soldItem(soldPrice = 300, actualFeeCost = 59, costPrice = 500)
        assertEquals(-24, item.getGrossProfitRaw(settings))
        // 原価控除後はさらにマイナスをそのまま返す
        assertEquals(-524, item.getNetProfitRaw(settings))
        // 既存の簡易利益表示は0クランプ (actualFeeCost は反映済み)
        assertEquals(0, item.getCalculatedProfit(settings))
        // 振込目安は経費・原価を含まない: 300 - 59 - 210 = 31
        assertEquals(31, item.getPayoutEstimateRaw(settings))
    }

    @Test
    fun itemEntity_calculatedProfitExcludesCostPriceButNetIncludesIt() {
        val settings = DefaultSettings()
        val item = soldItem(soldPrice = 1200, actualFeeCost = 0, costPrice = 2000)
        assertEquals(935, item.getGrossProfitRaw(settings))
        assertEquals(-1065, item.getNetProfitRaw(settings))
        // getCalculatedProfit は従来互換で costPrice を含めない
        assertEquals(935, item.getCalculatedProfit(settings))
    }

    @Test
    fun itemEntity_listedStoreListTrimsAndDeduplicates() {
        val item = soldItem(soldPrice = 1200, actualFeeCost = null)
            .copy(listedStores = "yahoo_furima, mercari,,yahoo_furima ")
        assertEquals(listOf("yahoo_furima", "mercari"), item.listedStoreList())
        assertEquals(emptyList<String>(), item.copy(listedStores = "").listedStoreList())
    }

    // ------------------------------------------------------------------
    // 3. duplicateItemForRelist / mergeItems (注記9)
    // ------------------------------------------------------------------

    @Test
    fun duplicate_soldItemWithStoreFields_resetsSaleFieldsAndKeepsListedStoresAndCost() = runBlocking {
        val sourceId = db.itemDao().insertItem(
            ItemEntity(
                title = "サンキャッチャー 月",
                description = "手作りです",
                status = "SOLD",
                price = 2400,
                soldPrice = 2400,
                shippingCost = 210,
                feeRatePercent = 5,
                expenseCost = 55,
                useCustomSettings = true,
                soldAt = 1700000000000L,
                syncUuid = "store-source-uuid-1",
                isDirty = false,
                listedStores = "yahoo_furima,mercari",
                soldStore = "yahoo_furima",
                costPrice = 800,
                actualFeeCost = 59,
                externalOrderId = "z732628626"
            )
        ).toInt()

        val newId = repository.duplicateItemForRelist(sourceId)
        assertNotNull(newId)
        val copy = db.itemDao().getItemWithPhotosById(newId!!)!!.item

        // 引き継ぎ
        assertEquals("yahoo_furima,mercari", copy.listedStores)
        assertEquals(800, copy.costPrice)
        // リセット (注記9)
        assertEquals("DRAFT_DONE", copy.status)
        assertEquals(0, copy.soldPrice)
        assertNull(copy.soldAt)
        assertEquals("", copy.soldStore)
        assertNull(copy.actualFeeCost)
        assertEquals("", copy.externalOrderId)

        // 元商品は不変
        val source = db.itemDao().getItemWithPhotosById(sourceId)!!.item
        assertEquals("SOLD", source.status)
        assertEquals("yahoo_furima", source.soldStore)
        assertEquals(59, source.actualFeeCost)
        assertEquals("z732628626", source.externalOrderId)
        assertEquals(800, source.costPrice)
    }

    @Test
    fun mergeItems_parentInheritsCostSumAndListedStoresUnion() = runBlocking {
        val child1Id = db.itemDao().insertItem(
            ItemEntity(
                title = "子1",
                status = "LISTED",
                price = 1000,
                listedStores = "yahoo_furima,mercari",
                costPrice = 300,
                syncUuid = "merge-child-uuid-1",
                isDirty = false
            )
        ).toInt()
        val child2Id = db.itemDao().insertItem(
            ItemEntity(
                title = "子2",
                status = "LISTED",
                price = 1500,
                listedStores = "mercari,rakuma",
                costPrice = 200,
                syncUuid = "merge-child-uuid-2",
                isDirty = false
            )
        ).toInt()

        val parentId = repository.mergeItems(
            mergedTitle = "まとめ商品",
            mergedDescription = "2点まとめ",
            totalSoldPrice = 2300,
            newShippingCost = 210,
            newFeeRatePercent = 5,
            newExpenseCost = 55,
            childItemIds = listOf(child1Id, child2Id),
            asStatus = "LISTED"
        ).toInt()

        val parent = db.itemDao().getItemWithPhotosById(parentId)!!.item
        assertEquals(500, parent.costPrice)
        assertEquals(
            setOf("yahoo_furima", "mercari", "rakuma"),
            parent.listedStoreList().toSet()
        )
        assertEquals(3, parent.listedStoreList().size)
        assertEquals("", parent.soldStore)
        assertNull(parent.actualFeeCost)
        assertEquals("", parent.externalOrderId)
    }

    // ------------------------------------------------------------------
    // 4. ServerItemMergeEngine 競合解決 (注記3)
    // ------------------------------------------------------------------

    private val baseUpdatedAt = 1700000000000L
    private val baseSoldAt = 1699000000000L

    private fun insertExistingSoldItem(): Int = runBlocking {
        db.itemDao().insertItem(
            ItemEntity(
                title = "同期競合検証",
                description = "説明",
                status = "SOLD",
                price = 1200,
                soldPrice = 1200,
                shippingCost = 210,
                feeRatePercent = 5,
                expenseCost = 55,
                useCustomSettings = true,
                createdAt = baseUpdatedAt - 86400000L,
                updatedAt = baseUpdatedAt,
                soldAt = baseSoldAt,
                syncUuid = "lww-uuid-1",
                isDirty = false,
                listedStores = "yahoo_furima",
                soldStore = "yahoo_furima",
                costPrice = 100,
                actualFeeCost = 59,
                externalOrderId = "z111111111"
            )
        ).toInt()
    }

    private fun serverItemJson(
        itemId: Int,
        updatedAt: Long,
        soldAt: Long?,
        status: String = "SOLD",
        includeNewFields: Boolean = true,
        listedStores: String = "mercari,rakuma",
        soldStore: String = "mercari",
        costPrice: Int = 250,
        actualFeeCost: Int? = 0,
        externalOrderId: String = "z222222222",
        externalOrderIds: String = """{"$soldStore":"$externalOrderId"}"""
    ): JSONArray {
        val obj = JSONObject().apply {
            put("id", itemId)
            put("syncUuid", "lww-uuid-1")
            put("title", "同期競合検証")
            put("description", "説明")
            put("status", status)
            put("price", 1200)
            put("soldPrice", if (status == "SOLD" || status == "SHIPPING") 1200 else 0)
            put("shippingCost", 210)
            put("feeRatePercent", 5)
            put("expenseCost", 55)
            put("useCustomSettings", true)
            put("createdAt", baseUpdatedAt - 86400000L)
            put("updatedAt", updatedAt)
            if (soldAt != null) {
                put("soldAt", soldAt)
            } else {
                put("soldAt", JSONObject.NULL)
            }
            if (includeNewFields) {
                put("listedStores", listedStores)
                put("soldStore", soldStore)
                put("costPrice", costPrice)
                if (actualFeeCost != null) {
                    put("actualFeeCost", actualFeeCost)
                } else {
                    put("actualFeeCost", JSONObject.NULL)
                }
                put("externalOrderIds", externalOrderIds)
                put("externalOrderId", externalOrderId)
            }
            put("photos", JSONArray())
        }
        return JSONArray().apply { put(obj) }
    }

    @Test
    fun serverMerge_newerServerWinsSoldAtAndStoreFields() = runBlocking {
        val itemId = insertExistingSoldItem()
        val serverSoldAt = baseSoldAt + 3600000L

        pcServerClient.mergeServerItemsFromJson(
            jsonArray = serverItemJson(
                itemId = itemId,
                updatedAt = baseUpdatedAt + 60000L,
                soldAt = serverSoldAt
            ),
            permanentlyDeletedUuids = emptySet(),
            repairThumbnails = false
        )

        val merged = repository.getItemById(itemId)!!.item
        assertEquals(serverSoldAt, merged.soldAt)
        assertEquals("mercari,rakuma", merged.listedStores)
        assertEquals("mercari", merged.soldStore)
        assertEquals(250, merged.costPrice)
        // actualFeeCost=0 (無料キャンペーン) が null に潰れず保持される
        assertEquals(0, merged.actualFeeCost)
        assertEquals("z222222222", merged.externalOrderId)
    }

    @Test
    fun serverMerge_olderServerDoesNotOverwriteSoldAtAndStoreFields() = runBlocking {
        val itemId = insertExistingSoldItem()

        pcServerClient.mergeServerItemsFromJson(
            jsonArray = serverItemJson(
                itemId = itemId,
                updatedAt = baseUpdatedAt - 60000L,
                soldAt = baseSoldAt - 3600000L
            ),
            permanentlyDeletedUuids = emptySet(),
            repairThumbnails = false
        )

        val merged = repository.getItemById(itemId)!!.item
        assertEquals(baseSoldAt, merged.soldAt)
        assertEquals("yahoo_furima", merged.listedStores)
        assertEquals("yahoo_furima", merged.soldStore)
        assertEquals(100, merged.costPrice)
        assertEquals(59, merged.actualFeeCost)
        assertEquals("z111111111", merged.externalOrderId)
    }

    @Test
    fun serverMerge_missingNewFieldKeysKeepExistingValues() = runBlocking {
        val itemId = insertExistingSoldItem()
        val serverSoldAt = baseSoldAt + 3600000L

        // サーバーが新しくても、新フィールドのキー自体が無い旧JSONでは
        // 空上書きせず既存値を維持する (注記3)
        pcServerClient.mergeServerItemsFromJson(
            jsonArray = serverItemJson(
                itemId = itemId,
                updatedAt = baseUpdatedAt + 60000L,
                soldAt = serverSoldAt,
                includeNewFields = false
            ),
            permanentlyDeletedUuids = emptySet(),
            repairThumbnails = false
        )

        val merged = repository.getItemById(itemId)!!.item
        assertEquals(serverSoldAt, merged.soldAt)
        assertEquals("yahoo_furima", merged.listedStores)
        assertEquals("yahoo_furima", merged.soldStore)
        assertEquals(100, merged.costPrice)
        assertEquals(59, merged.actualFeeCost)
        assertEquals("z111111111", merged.externalOrderId)
    }

    @Test
    fun serverMerge_nonSoldStatusClearsActualFeeCost() = runBlocking {
        val itemId = insertExistingSoldItem()

        pcServerClient.mergeServerItemsFromJson(
            jsonArray = serverItemJson(
                itemId = itemId,
                updatedAt = baseUpdatedAt + 60000L,
                soldAt = null,
                status = "LISTED",
                actualFeeCost = 59
            ),
            permanentlyDeletedUuids = emptySet(),
            repairThumbnails = false
        )

        val merged = repository.getItemById(itemId)!!.item
        assertEquals("LISTED", merged.status)
        assertNull(merged.soldAt)
        assertNull(merged.actualFeeCost)
        // サーバーが soldStore を送ってきても非売却系ではクリアする (注記9)。
        // Build 13: externalOrderIds / 派生 externalOrderId は非売却系でも保持する。
        assertEquals("", merged.soldStore)
        assertEquals("""{"mercari":"z222222222"}""", merged.externalOrderIds)
        assertEquals("z222222222", merged.externalOrderId)
        // listedStores / costPrice は非売却系でも保持する
        assertEquals("mercari,rakuma", merged.listedStores)
        assertEquals(250, merged.costPrice)
    }

    @Test
    fun serverMerge_explicitNullActualFeeCostResetsExistingFee() = runBlocking {
        val itemId = insertExistingSoldItem()

        // SOLD のまま明示 null が届いたら「実績手数料リセット」として既存 59 を消す
        // (キー無し=既存維持、0=無料、とは区別する: 注記3)
        pcServerClient.mergeServerItemsFromJson(
            jsonArray = serverItemJson(
                itemId = itemId,
                updatedAt = baseUpdatedAt + 60000L,
                soldAt = baseSoldAt,
                actualFeeCost = null
            ),
            permanentlyDeletedUuids = emptySet(),
            repairThumbnails = false
        )

        val merged = repository.getItemById(itemId)!!.item
        assertEquals("SOLD", merged.status)
        assertNull(merged.actualFeeCost)
        assertEquals("mercari", merged.soldStore)
        assertEquals("z222222222", merged.externalOrderId)
    }

    @Test
    fun serverMerge_olderServerNonSoldStatusKeepsSoldFields() = runBlocking {
        val itemId = insertExistingSoldItem()

        // スマホ側が新しい売却状態のとき、古い非売却データで売却実績を消さない (注記3 LWW)
        pcServerClient.mergeServerItemsFromJson(
            jsonArray = serverItemJson(
                itemId = itemId,
                updatedAt = baseUpdatedAt - 60000L,
                soldAt = null,
                status = "LISTED"
            ),
            permanentlyDeletedUuids = emptySet(),
            repairThumbnails = false
        )

        val merged = repository.getItemById(itemId)!!.item
        assertEquals(baseSoldAt, merged.soldAt)
        assertEquals("yahoo_furima", merged.soldStore)
        assertEquals(59, merged.actualFeeCost)
        assertEquals("z111111111", merged.externalOrderId)
    }

    // ------------------------------------------------------------------
    // 4b. updateItemStatus の成約ストア自動セットと非売却戻し (注記9)
    // ------------------------------------------------------------------

    @Test
    fun updateItemStatus_singleListedStoreAutoSetsSoldStoreAndRevertClears() = runBlocking {
        val itemId = db.itemDao().insertItem(
            ItemEntity(
                title = "ステータス遷移検証",
                status = "LISTED",
                price = 1500,
                listedStores = "yahoo_furima",
                costPrice = 400,
                syncUuid = "status-uuid-1",
                isDirty = false
            )
        ).toInt()
        val listed = repository.getItemById(itemId)!!.item

        repository.updateItemStatus(listed, "SOLD")
        val sold = repository.getItemById(itemId)!!.item
        assertEquals("SOLD", sold.status)
        // 出品中ストアが1件だけなら成約ストアへ自動セット
        assertEquals("yahoo_furima", sold.soldStore)
        assertNotNull(sold.soldAt)

        repository.updateItemStatus(sold, "LISTED")
        val reverted = repository.getItemById(itemId)!!.item
        assertEquals("LISTED", reverted.status)
        assertEquals(0, reverted.soldPrice)
        assertNull(reverted.soldAt)
        assertEquals("", reverted.soldStore)
        assertNull(reverted.actualFeeCost)
        assertEquals("", reverted.externalOrderId)
        // listedStores / costPrice は残る
        assertEquals("yahoo_furima", reverted.listedStores)
        assertEquals(400, reverted.costPrice)
    }

    // ------------------------------------------------------------------
    // 5. Room v7: 新カラム存在と保存・読戻し
    //    (MIGRATION_6_7 の ALTER 適用自体は未検証。クラス冒頭コメント参照)
    // ------------------------------------------------------------------

    @Test
    fun roomV7_newColumnsExistAndValuesRoundTrip() = runBlocking {
        assertEquals(6, AppDatabase.MIGRATION_6_7.startVersion)
        assertEquals(7, AppDatabase.MIGRATION_6_7.endVersion)

        val columnNames = mutableSetOf<String>()
        db.openHelper.readableDatabase.query("PRAGMA table_info(items)").use { cursor ->
            val nameIndex = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                columnNames.add(cursor.getString(nameIndex))
            }
        }
        for (column in listOf("listedStores", "soldStore", "costPrice", "actualFeeCost", "externalOrderId")) {
            assertTrue("items.$column column missing: $columnNames", columnNames.contains(column))
        }

        val zeroFeeId = db.itemDao().insertItem(
            ItemEntity(
                title = "実績手数料0",
                status = "SOLD",
                price = 1200,
                soldPrice = 1200,
                soldAt = baseSoldAt,
                syncUuid = "roundtrip-uuid-zero",
                isDirty = false,
                listedStores = "yahoo_furima,mercari",
                soldStore = "mercari",
                costPrice = 300,
                actualFeeCost = 0,
                externalOrderId = "z732628626"
            )
        ).toInt()
        val nullFeeId = db.itemDao().insertItem(
            ItemEntity(
                title = "実績手数料なし",
                status = "LISTED",
                price = 900,
                syncUuid = "roundtrip-uuid-null",
                isDirty = false
            )
        ).toInt()

        val zeroFee = db.itemDao().getItemWithPhotosById(zeroFeeId)!!.item
        assertEquals("yahoo_furima,mercari", zeroFee.listedStores)
        assertEquals("mercari", zeroFee.soldStore)
        assertEquals(300, zeroFee.costPrice)
        assertEquals(0, zeroFee.actualFeeCost)
        assertEquals("z732628626", zeroFee.externalOrderId)

        val nullFee = db.itemDao().getItemWithPhotosById(nullFeeId)!!.item
        assertEquals("", nullFee.listedStores)
        assertEquals("", nullFee.soldStore)
        assertEquals(0, nullFee.costPrice)
        assertNull(nullFee.actualFeeCost)
        assertEquals("", nullFee.externalOrderId)
    }
}
