package com.example.myapplication.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

@Entity(tableName = "items")
data class ItemEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val title: String,
    val description: String = "", // 商品説明文（任意）
    val status: String = "DRAFT", // "DRAFT" (下書き中), "DRAFT_DONE" (下書き済み), "LISTED" (出品中), "SHIPPING" (発送準備中), "SOLD" (売却済み), "MERGED" (まとめ子)
    val price: Int = 0, // 出品価格
    val soldPrice: Int = 0, // 実際の売却価格
    val shippingCost: Int = 210, // 個別送料 (円)
    val feeRatePercent: Int = 5, // 個別販売手数料 %
    val expenseCost: Int = 55, // 個別経費・梱包資材費 (円)
    val useCustomSettings: Boolean = false, // 個別費用設定を使用するかどうか
    val isShared: Boolean = false, // PC送信・共有済みフラグ
    val mergedParentId: Int? = null, // まとめ買いの親ID（nullなら通常表示、値があればまとめられた子商品）
    val mergedChildCount: Int = 0, // まとめ買い親商品の場合の同梱数
    val mergedChildTitles: String = "", // まとめ買い時の元の個別商品名リスト
    val originalTotalBundlePrice: Int = 0, // まとめ買い前の元商品合計額
    val discountAmount: Int = 0, // まとめ買い値引き額
    val bundleLevel: Int = 0, // まとめ階層（0: 単品, 1: まとめ商品, 2: まとめのまとめ）
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(), // 最終更新日時タイムスタンプ
    val soldAt: Long? = null, // 売却成立日時
    val syncUuid: String = java.util.UUID.randomUUID().toString(), // 端末・PC共通の一意同期UUID
    val deletedAt: Long? = null, // 非nullならゴミ箱入り日時 (論理削除)
    val isDirty: Boolean = true, // 未同期ローカル変更ありフラグ
    val listedStores: String = "", // 出品中ストアIDのカンマ区切り (例: "yahoo_furima,mercari")。完全任意
    val soldStore: String = "", // 実際に成約した単一ストアID。未売却・未設定時は ""
    val costPrice: Int = 0, // 仕入れ原価 (円)。未入力時は 0
    val actualFeeCost: Int? = null, // 実績販売手数料 (円固定)。null 時は料率から計算。無料キャンペーンは 0
    val externalOrderId: String = "", // 外部サイトの商品ID/取引ID (互換用の単方向派生値)。正本は externalOrderIds
    val externalOrderIds: String = "{}" // ストアID→商品ID の正規JSONオブジェクト文字列 (例: {"yahoo_furima":"z732628626"})
) {
    fun getEffectiveFeeRatePercent(defaultSettings: DefaultSettings): Int =
        if (useCustomSettings) feeRatePercent else defaultSettings.defaultFeeRatePercent

    fun getEffectiveShippingCost(defaultSettings: DefaultSettings): Int =
        if (useCustomSettings) shippingCost else defaultSettings.defaultShippingCost

    fun getEffectiveExpenseCost(defaultSettings: DefaultSettings): Int =
        if (useCustomSettings) expenseCost else defaultSettings.defaultExpenseCost

    // 利益計算の基準価格: 売却系かつ売却価格が入っていれば売却価格、それ以外は出品価格。
    private fun getBasePrice(): Int =
        if (isSoldFamilyStatus(status) && soldPrice > 0) soldPrice else price

    // 実効手数料: 実績手数料 (actualFeeCost) があればそれを優先し、null なら料率から計算する。
    fun getEffectiveFeeCost(defaultSettings: DefaultSettings): Int =
        actualFeeCost ?: ((getBasePrice() * getEffectiveFeeRatePercent(defaultSettings)) / 100)

    // 粗利益 (原価控除前・クランプなし)。ダッシュボード統計・確定申告CSVはこちらを使う。
    fun getGrossProfitRaw(defaultSettings: DefaultSettings): Int =
        getBasePrice() - getEffectiveFeeCost(defaultSettings) -
            getEffectiveShippingCost(defaultSettings) - getEffectiveExpenseCost(defaultSettings)

    // 純利益 (仕入れ原価控除後・クランプなし)。
    fun getNetProfitRaw(defaultSettings: DefaultSettings): Int =
        getGrossProfitRaw(defaultSettings) - costPrice

    // 受取予定額の見積り (サイト売上履歴の「売上」との突合用・クランプなし)。
    fun getPayoutEstimateRaw(defaultSettings: DefaultSettings): Int =
        getBasePrice() - getEffectiveFeeCost(defaultSettings) - getEffectiveShippingCost(defaultSettings)

    // 出品中ストアIDの一覧 (カンマ分割・空白除去・重複排除)。
    fun listedStoreList(): List<String> =
        listedStores.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    // ストア別商品IDマップ (正規JSON文字列が正本。旧形式のみ yahoo_furima フォールバック)。
    fun externalOrderIdMap(): Map<String, String> =
        ExternalOrderIdsCodec.parseWithLegacyFallback(externalOrderIds, externalOrderId)

    fun externalOrderIdForStore(storeId: String): String {
        val sid = storeId.trim()
        if (sid.isEmpty()) return ""
        return externalOrderIdMap()[sid].orEmpty()
    }

    fun allExternalOrderIdValues(): List<String> =
        externalOrderIdMap().values.filter { it.isNotBlank() }.distinct()

    fun primaryExternalOrderId(): String =
        ExternalOrderIdsCodec.derivePrimary(externalOrderIdMap(), soldStore)

    // 一覧・カード上の簡易利益表示。従来互換のため 0 円クランプし、costPrice は含めない
    // (actualFeeCost は反映する)。原価控除後の値は getNetProfitRaw を使うこと。
    fun getCalculatedProfit(defaultSettings: DefaultSettings): Int =
        getGrossProfitRaw(defaultSettings).coerceAtLeast(0)

    val calculatedProfit: Int
        get() = getCalculatedProfit(DefaultSettings())
}

// フェーズ 6-4: 売却系ステータス {SOLD, SHIPPING} の共通判定。
// 売却価格・売却日時の保持、利益計算、売上集計はすべてこの所属判定に揃える。
fun isSoldFamilyStatus(status: String): Boolean = status == "SOLD" || status == "SHIPPING"

// フェーズ 6-4: ステータス表示名の統一表。不明なコードは出品中へ倒さずコードそのものを返す。
// MERGED は親ステータスから決まるため、ここでは扱わない (mergedChildStatusLabelOf を使う)。
// ストア別商品IDマップ (JSONオブジェクト文字列) の正規化・単方向派生ヘルパー。
object ExternalOrderIdsCodec {
    private val gson = Gson()
    private val mapType = object : TypeToken<Map<String, Any?>>() {}.type

    fun parse(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val parsed: Map<String, Any?>? = gson.fromJson(raw, mapType)
            if (parsed == null) return emptyMap()
            val sorted = sortedMapOf<String, String>()
            for ((k, v) in parsed) {
                val key = k.trim()
                val value = v?.toString()?.trim().orEmpty()
                if (key.isNotEmpty() && value.isNotEmpty()) {
                    sorted[key] = value
                }
            }
            sorted
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun parseWithLegacyFallback(rawJson: String?, legacyExternalOrderId: String?): Map<String, String> {
        val map = parse(rawJson)
        if (map.isNotEmpty()) return map
        val legacy = legacyExternalOrderId?.trim().orEmpty()
        return if (legacy.isNotEmpty()) mapOf("yahoo_furima" to legacy) else emptyMap()
    }

    fun serialize(map: Map<String, String>): String {
        val sorted = sortedMapOf<String, String>()
        for ((k, v) in map) {
            val key = k.trim()
            val value = v.trim()
            if (key.isNotEmpty() && value.isNotEmpty()) {
                sorted[key] = value
            }
        }
        return gson.toJson(sorted)
    }

    fun normalize(raw: String?): String = serialize(parse(raw))

    fun setStoreId(rawJson: String?, storeId: String, orderId: String): String {
        val sid = storeId.trim()
        if (sid.isEmpty()) return normalize(rawJson)
        val mutable = parse(rawJson).toMutableMap()
        val oid = orderId.trim()
        if (oid.isEmpty()) mutable.remove(sid) else mutable[sid] = oid
        return serialize(mutable)
    }

    fun derivePrimary(map: Map<String, String>, soldStore: String?): String {
        val sid = soldStore?.trim().orEmpty()
        if (sid.isNotEmpty() && !map[sid].isNullOrBlank()) return map[sid]!!
        if (!map["yahoo_furima"].isNullOrBlank()) return map["yahoo_furima"]!!
        return map.entries.sortedBy { it.key }.firstOrNull { it.value.isNotBlank() }?.value.orEmpty()
    }

    fun derivePrimary(rawJson: String?, soldStore: String?): String =
        derivePrimary(parse(rawJson), soldStore)
}

fun statusLabelOf(status: String): String = when (status) {
    "DRAFT" -> "下書き中"
    "DRAFT_DONE" -> "下書き済み"
    "LISTED" -> "出品中"
    "SHIPPING" -> "発送準備中"
    "SOLD" -> "売却済み"
    else -> status
}

// フェーズ 6-4: まとめ子商品の表示名は親のステータスから決める。
fun mergedChildStatusLabelOf(parentStatus: String): String = when (parentStatus) {
    "DRAFT" -> "まとめ下書き中"
    "DRAFT_DONE" -> "まとめ下書き済み"
    "SHIPPING" -> "まとめ発送準備中"
    "SOLD" -> "まとめ売却済"
    else -> "まとめ出品中"
}
