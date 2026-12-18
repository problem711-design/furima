package com.example.myapplication.data.local

data class FeePreset(
    val id: String,
    val name: String,
    val feeRatePercent: Int,
    val shippingCost: Int,
    val expenseCost: Int,
    // Phase 1a: ストア属性。旧JSON (Gson) ではキーが無く false/"" になるため、
    // ゼロ値が安全なデフォルトになる向きで定義し、読み込み時に normalizeFeePresets で補正する。
    val isStore: Boolean = false, // true なら「出品・成約ストア」選択肢に表示する
    val storeId: String = "", // 紐づくストアID。isStore かつ空なら自身の id とみなす
    val storeColor: String = "", // バッジ用 Hex 色 (例: "#EF4444")。空ならデフォルト色
    val csvFormatHint: String = "" // CSV突き合わせ用ヒント (例: "yahoo_furima")。空なら汎用
)

// Gson は Kotlin のデフォルトコンストラクタを通さず、旧JSONに無い String フィールドへ
// 実行時に null を入れ得る (型は非nullでも)。その null を空文字へ補正するための防御。
private fun String?.orEmptySafe(): String = this ?: ""

// プリセット一覧の正規化 (旧データ互換)。
// - storeId / storeColor / csvFormatHint の実行時 null を空文字に補正する。
// - isStore == true が1件も無い旧データでは、"yupaket_mini" 以外で storeId が空の
//   プリセットをストアへ自動昇格し、storeId に自身の id を補う。
fun normalizeFeePresets(presets: List<FeePreset>): List<FeePreset> {
    val sanitized = presets.map { preset ->
        preset.copy(
            storeId = preset.storeId.orEmptySafe(),
            storeColor = preset.storeColor.orEmptySafe(),
            csvFormatHint = preset.csvFormatHint.orEmptySafe()
        )
    }
    if (sanitized.any { it.isStore }) return sanitized
    return sanitized.map { preset ->
        if (preset.id != "yupaket_mini" && preset.storeId.isBlank()) {
            preset.copy(isStore = true, storeId = preset.id.orEmptySafe())
        } else {
            preset
        }
    }
}

// ストア分離ステップ1: 販路としての「ストア」独立エンティティ。
// 発送プリセット (FeePreset) とは別管理で、JSON キーは "stores"。
// 手数料率は持たない (確定決定2: 料率は発送プリセット単体で保持)。
data class StoreDefinition(
    val id: String,
    val name: String,
    val storeColor: String = "",
    val csvFormatHint: String = ""
)

// 初回マイグレーション時のみ既定3ストア名を純粋なサイト名へ整理する (確定決定3)。
private val pureStoreNames = mapOf(
    "yahoo_furima" to "Yahoo!フリマ",
    "mercari" to "メルカリ",
    "rakuma" to "楽天ラクマ"
)

private fun FeePreset.effectiveStoreIdSafe(): String =
    if (storeId.isNullOrBlank()) {
        if (isStore) id.orEmptySafe() else ""
    } else {
        storeId
    }

// 旧形式 (stores 欠落) からのマイグレーション。isStore プリセットの実効ストアIDを
// そのまま stores[].id へ継承し、既定3ストアだけ純粋なサイト名へ整理する。
// ユーザー独自追加ストアは既存の名称・ID・色・ヒントのまま移行する。
// listedStores / soldStore は書き換えない (ID 継承のため無破壊)。
fun migrateStoresFromPresets(presets: List<FeePreset>): List<StoreDefinition> {
    val seen = mutableSetOf<String>()
    val result = mutableListOf<StoreDefinition>()
    for (preset in presets) {
        if (!preset.isStore) continue
        val storeId = preset.effectiveStoreIdSafe()
        if (storeId.isBlank() || !seen.add(storeId)) continue
        result.add(
            StoreDefinition(
                id = storeId,
                name = pureStoreNames[storeId]
                    ?: preset.name.orEmptySafe().ifEmpty { storeId },
                storeColor = preset.storeColor.orEmptySafe(),
                csvFormatHint = preset.csvFormatHint.orEmptySafe()
            )
        )
    }
    return result
}

// stores の正規化。
// - 実行時 null / 空ID / 重複ID を除去する。
// - マイグレーション復元は stores が欠落 (空) のときのみ行う。stores が存在する
//   場合は stores を正とし、isStore プリセットが残っていても削除済みストアを
//   復活させない (プリセットからの新規追加は syncStoresWithPresetChanges が担う)。
// - それでも0件なら既定ストアへ戻す
//   (最後の1件のストアは消えない、という保護を基盤側でも維持する)。
fun normalizeStores(
    stores: List<StoreDefinition>,
    presets: List<FeePreset>
): List<StoreDefinition> {
    val seen = mutableSetOf<String>()
    val result = mutableListOf<StoreDefinition>()
    for (store in stores) {
        val id = store.id.orEmptySafe()
        if (id.isBlank() || !seen.add(id)) continue
        result.add(
            store.copy(
                id = id,
                name = store.name.orEmptySafe().ifBlank { id },
                storeColor = store.storeColor.orEmptySafe(),
                csvFormatHint = store.csvFormatHint.orEmptySafe()
            )
        )
    }
    if (result.isEmpty()) {
        result.addAll(migrateStoresFromPresets(presets))
    }
    if (result.isEmpty()) return DefaultSettings.defaultStores
    return result
}

// 既存 UI (ステップ3で刷新予定) はプリセットの isStore 切替・削除でストアを操作するため、
// 保存時にプリセット側の変化を stores へ反映する互換層。
// - isStore を OFF にした / 削除したストアプリセットのストアは取り除く
//   (同じ実効IDの isStore プリセットが他に残っていれば残す)。
// - 新しく追加された / 新しく isStore になったプリセットのストアだけを明示追加する
//   (既存 isStore プリセットに対応ストアが無いだけでは復活させない)。
// - 色・CSVヒントをプリセット側で変更したらストア側へも反映する。名称は、
//   既定3ストアは純粋名を保護して追随させず、独自ストアだけプリセット側の
//   リネームに追随させる (ストア専用編集 UI が無い間、表示名が食い違わないため)。
fun syncStoresWithPresetChanges(
    previousPresets: List<FeePreset>,
    nextPresets: List<FeePreset>,
    stores: List<StoreDefinition>
): List<StoreDefinition> {
    val nextStoreIds = nextPresets.filter { it.isStore }
        .map { it.effectiveStoreIdSafe() }
        .filter { it.isNotBlank() }
        .toSet()
    val removedIds = mutableSetOf<String>()
    for (prev in previousPresets) {
        if (!prev.isStore) continue
        val prevStoreId = prev.effectiveStoreIdSafe()
        if (prevStoreId.isBlank() || prevStoreId in nextStoreIds) continue
        removedIds.add(prevStoreId)
    }
    var result = stores.filter { it.id.orEmptySafe() !in removedIds }
    // 名称 (独自ストアのみ)・色・ヒントの変更追随 (プリセット側で変わった場合のみ)
    val prevById = previousPresets.associateBy { it.id.orEmptySafe() }
    result = result.map { store ->
        val preset = nextPresets.firstOrNull {
            it.isStore && it.effectiveStoreIdSafe() == store.id
        } ?: return@map store
        val prev = prevById[preset.id.orEmptySafe()]
        var updated = store
        if (prev != null && store.id.orEmptySafe() !in pureStoreNames &&
            preset.name.orEmptySafe() != prev.name.orEmptySafe() &&
            preset.name.orEmptySafe().isNotBlank()
        ) {
            updated = updated.copy(name = preset.name.orEmptySafe())
        }
        if (prev != null && preset.storeColor.orEmptySafe() != prev.storeColor.orEmptySafe()) {
            updated = updated.copy(storeColor = preset.storeColor.orEmptySafe())
        }
        if (prev != null && preset.csvFormatHint.orEmptySafe() != prev.csvFormatHint.orEmptySafe()) {
            updated = updated.copy(csvFormatHint = preset.csvFormatHint.orEmptySafe())
        }
        updated
    }
    // 新規追加 / 新規 isStore 化したプリセットのストアだけを明示追加する。
    val existingIds = result.map { it.id.orEmptySafe() }.toMutableSet()
    val added = mutableListOf<StoreDefinition>()
    for (preset in nextPresets) {
        if (!preset.isStore) continue
        val storeId = preset.effectiveStoreIdSafe()
        if (storeId.isBlank() || storeId in existingIds) continue
        val prev = prevById[preset.id.orEmptySafe()]
        val newlyStore = prev == null || !prev.isStore ||
            prev.effectiveStoreIdSafe() != storeId
        if (!newlyStore) continue
        val migrated = migrateStoresFromPresets(listOf(preset)).firstOrNull() ?: continue
        existingIds.add(migrated.id)
        added.add(migrated)
    }
    return normalizeStores(result + added, nextPresets)
}

// stores を正として、プリセットの legacy フィールド (isStore / storeColor /
// csvFormatHint) を導出する。旧クライアント・既存 UI が isStore 前提でも壊れないための互換層。
// プリセット自身の id と一致するストアがあり、storeId が空か自身の id の場合だけ isStore。
// storeId が他ストアを指すプリセットは発送プリセットとして isStore=false のまま。
fun deriveLegacyPresetStoreFields(
    presets: List<FeePreset>,
    stores: List<StoreDefinition>
): List<FeePreset> {
    val storeById = stores.associateBy { it.id.orEmptySafe() }
    return presets.map { preset ->
        val presetId = preset.id.orEmptySafe()
        val store = storeById[presetId]
        val storeId = preset.storeId.orEmptySafe()
        if (store != null && (storeId.isBlank() || storeId == presetId)) {
            preset.copy(
                isStore = true,
                storeId = presetId,
                storeColor = store.storeColor.orEmptySafe(),
                csvFormatHint = store.csvFormatHint.orEmptySafe()
            )
        } else if (preset.isStore && store == null && (storeId.isBlank() || storeId == presetId)) {
            // ストアが消えたプリセットは発送プリセットへ戻す (色・ヒントも残さない)
            preset.copy(isStore = false, storeId = "", storeColor = "", csvFormatHint = "")
        } else {
            preset
        }
    }
}

// ストア分離ステップ3: ストア一覧を正としてプリセット側を整合させる。
// - 自身の id が登録ストアと一致するプリセットは常にストアプリセットとし、
//   isStore=true / storeId=自身の id に固定する (案A「親ストア変更不可」を
//   UI だけでなくデータ整合でも担保。他ストア配下への変更はここで戻す)。
//   色・CSVヒントは derive 側でストアから導出される。
// - それ以外で親ストア (storeId) が自身の id でないプリセットは発送プリセット
//   扱いにし、legacy の isStore / storeColor / csvFormatHint を残さない
//   (deriveLegacyPresetStoreFields は「自身の id と一致するストアがあるが
//   storeId が他を指す」ケースでは何もしないため、ここで先に掃除する)。
fun alignPresetsWithStores(
    presets: List<FeePreset>,
    stores: List<StoreDefinition>
): List<FeePreset> {
    val storeIds = stores.map { it.id.orEmptySafe() }.toSet()
    val cleaned = presets.map { preset ->
        val presetId = preset.id.orEmptySafe()
        val storeId = preset.storeId.orEmptySafe()
        if (presetId.isNotBlank() && presetId in storeIds) {
            // 同名IDプリセットはストアプリセットに固定 (他ストア配下化を戻す)
            preset.copy(isStore = true, storeId = presetId)
        } else if (storeId.isNotBlank() && storeId != presetId) {
            if (storeId in storeIds) {
                // 親ストアを持つ発送プリセット (storeId は保持する)
                preset.copy(isStore = false, storeColor = "", csvFormatHint = "")
            } else {
                // 親ストアが存在しない (削除済み等) ダングリング参照は掃除する
                preset.copy(isStore = false, storeId = "", storeColor = "", csvFormatHint = "")
            }
        } else if (stores.none { it.id.orEmptySafe() == presetId }) {
            // 自身と一致するストアが無い (削除済み含む) なら自己参照も残さない
            preset.copy(isStore = false, storeId = "", storeColor = "", csvFormatHint = "")
        } else {
            preset
        }
    }
    return deriveLegacyPresetStoreFields(cleaned, stores)
}

// ストア分離ステップ3: ストア削除時の整合。
// - 最後の1件は削除しない (入力をそのまま返す)。
// - 削除ストアを親に持つプリセットの storeId を掃除し、legacy フィールドも
//   alignPresetsWithStores で整合させる (削除済みストアの復活防止)。
// 商品側の listedStores / soldStore は書き換えない (削除済みIDとして残し、
// フィルタ・編集UIで識別可能にする)。
fun deleteStoreAndAlignPresets(
    stores: List<StoreDefinition>,
    presets: List<FeePreset>,
    storeId: String
): Pair<List<StoreDefinition>, List<FeePreset>> {
    if (stores.size <= 1 || stores.none { it.id.orEmptySafe() == storeId }) {
        return stores to presets
    }
    val nextStores = stores.filter { it.id.orEmptySafe() != storeId }
    val cleanedPresets = presets.map { preset ->
        if (preset.storeId.orEmptySafe() == storeId && preset.id.orEmptySafe() != storeId) {
            preset.copy(storeId = "")
        } else {
            preset
        }
    }
    return nextStores to alignPresetsWithStores(cleanedPresets, nextStores)
}

data class TextTemplate(
    val id: String,
    val name: String,
    val content: String
)

data class DefaultSettings(
    val defaultFeeRatePercent: Int = 5,
    val defaultShippingCost: Int = 210,
    val defaultExpenseCost: Int = 55,
    val thumbnailQuality: Int = 75, // サムネイルJPEG圧縮品質 (50=軽量, 75=標準, 90=高画質)
    val thumbnailMaxDimension: Int = 480, // サムネイル最大解像度 (320, 480, 640px)
    val autoCleanupSoldDays: Int = 30, // 売却済みから写真削除までの日数
    val activePresetId: String = "yahoo_furima",
    val presets: List<FeePreset> = defaultPresets,
    // ストア分離ステップ1: 独立ストア一覧 (JSON キー "stores")。
    val stores: List<StoreDefinition> = defaultStores,
    val titleTemplates: List<TextTemplate> = emptyList(),
    val descriptionTemplates: List<TextTemplate> = emptyList(),
    val promptTemplates: List<TextTemplate> = emptyList(),
    val settingsUpdatedAt: Long = 0L
) {
    companion object {
        val defaultStores = listOf(
            StoreDefinition(id = "yahoo_furima", name = "Yahoo!フリマ", storeColor = "#EF4444", csvFormatHint = "yahoo_furima"),
            StoreDefinition(id = "mercari", name = "メルカリ", storeColor = "#DC2626"),
            StoreDefinition(id = "rakuma", name = "楽天ラクマ", storeColor = "#2563EB")
        )

        val defaultPresets = listOf(
            FeePreset(
                id = "yahoo_furima",
                name = "Yahoo!フリマ (基本)",
                feeRatePercent = 5,
                shippingCost = 210,
                expenseCost = 55,
                isStore = true,
                storeId = "yahoo_furima",
                storeColor = "#EF4444",
                csvFormatHint = "yahoo_furima"
            ),
            FeePreset(
                id = "mercari",
                name = "メルカリ (ネコポス/ゆうパケット)",
                feeRatePercent = 10,
                shippingCost = 210,
                expenseCost = 55,
                isStore = true,
                storeId = "mercari",
                storeColor = "#DC2626"
            ),
            FeePreset(
                id = "rakuma",
                name = "楽天ラクマ (かんたんラクマパック)",
                feeRatePercent = 10,
                shippingCost = 180,
                expenseCost = 55,
                isStore = true,
                storeId = "rakuma",
                storeColor = "#2563EB"
            ),
            FeePreset(
                id = "yupaket_mini",
                name = "ゆうパケットポストmini",
                feeRatePercent = 5,
                shippingCost = 160,
                expenseCost = 20,
                isStore = false,
                storeId = "yahoo_furima"
            )
        )
    }

    val activePreset: FeePreset
        get() = presets.find { it.id == activePresetId } ?: presets.firstOrNull() ?: FeePreset(
            id = "custom",
            name = "カスタム",
            feeRatePercent = defaultFeeRatePercent,
            shippingCost = defaultShippingCost,
            expenseCost = defaultExpenseCost
        )

    // プリセットの実効ストアID: storeId が入っていればそれ、空なら isStore の場合のみ自身の id。
    // (Gson 旧JSON由来の実行時 null にも落ちないよう orEmptySafe / isNullOrBlank で防御する)
    private fun FeePreset.effectiveStoreId(): String =
        if (storeId.isNullOrBlank()) {
            if (isStore) id.orEmptySafe() else ""
        } else {
            storeId
        }

    // ストアとして扱うプリセット一覧 (出品・成約ストア選択肢用)。
    fun storePresets(): List<FeePreset> = presets.filter { it.isStore }

    // ストアIDから表示名を引く。見つからなければ引数の storeId をそのまま返す。
    fun resolveStoreName(storeId: String): String {
        if (storeId.isBlank()) return ""
        // ストア分離ステップ1: 独立ストア一覧を正とし、無ければ legacy プリセットへ落とす。
        val store = stores.firstOrNull { it.id.orEmptySafe() == storeId }
        if (store != null) return store.name.orEmptySafe().ifEmpty { storeId }
        val found = presets.firstOrNull { it.isStore && it.effectiveStoreId() == storeId }
            ?: return storeId
        return found.name.orEmptySafe().ifEmpty { storeId }
    }

    // ストアIDから色を引く (独立ストア一覧優先、無ければ legacy プリセット)。
    fun resolveStoreColor(storeId: String): String {
        if (storeId.isBlank()) return ""
        val store = stores.firstOrNull { it.id.orEmptySafe() == storeId }
        if (store != null) return store.storeColor.orEmptySafe()
        val found = presets.firstOrNull { it.isStore && it.effectiveStoreId() == storeId }
        return found?.storeColor.orEmptySafe() ?: ""
    }

    // 現在のアクティブプリセットに紐づくストアID。
    // アクティブプリセットの storeId (空なら isStore の場合のみ自身の id) を優先し、
    // それが空なら最初のストアプリセットのストアID、ストアが1件も無ければ "" を返す。
    fun activeStoreIdOrPreset(): String {
        val fromActive = presets.find { it.id == activePresetId }?.effectiveStoreId() ?: ""
        if (fromActive.isNotBlank()) return fromActive
        return storePresets().firstOrNull()?.effectiveStoreId()
            ?: stores.firstOrNull()?.id.orEmptySafe() ?: ""
    }
}
