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
    val titleTemplates: List<TextTemplate> = emptyList(),
    val descriptionTemplates: List<TextTemplate> = emptyList(),
    val promptTemplates: List<TextTemplate> = emptyList(),
    val settingsUpdatedAt: Long = 0L
) {
    companion object {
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
        val found = presets.firstOrNull { it.isStore && it.effectiveStoreId() == storeId }
            ?: return storeId
        return found.name.orEmptySafe().ifEmpty { storeId }
    }

    // 現在のアクティブプリセットに紐づくストアID。
    // アクティブプリセットの storeId (空なら isStore の場合のみ自身の id) を優先し、
    // それが空なら最初のストアプリセットのストアID、ストアが1件も無ければ "" を返す。
    fun activeStoreIdOrPreset(): String {
        val fromActive = presets.find { it.id == activePresetId }?.effectiveStoreId() ?: ""
        if (fromActive.isNotBlank()) return fromActive
        return storePresets().firstOrNull()?.effectiveStoreId() ?: ""
    }
}
