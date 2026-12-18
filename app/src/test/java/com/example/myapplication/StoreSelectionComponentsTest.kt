package com.example.myapplication

import com.example.myapplication.data.local.FeePreset
import com.example.myapplication.ui.components.effectiveStoreIdOrEmpty
import com.example.myapplication.ui.components.mergePickedDateKeepingTime
import com.example.myapplication.ui.components.parseStoreColorOrNull
import com.example.myapplication.ui.components.utcMidnightMillisForLocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * Phase 1b (Step 1-5): ストア選択 UI 共有ヘルパーの単体テスト。
 * 売却日ピッカーは「日付だけ変更し、時刻は既存値を保持」することが要点。
 */
class StoreSelectionComponentsTest {

    private fun withTokyoTimeZone(block: () -> Unit) {
        val original = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
        try {
            block()
        } finally {
            TimeZone.setDefault(original)
        }
    }

    private fun localMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day, hour, minute, second)
        }.timeInMillis

    @Test
    fun mergePickedDateKeepingTime_keepsExistingTimeOfDay() = withTokyoTimeZone {
        // 既存の売却日時: 2026/12/01 15:04:05 (JST)
        val existing = localMillis(2026, 12, 1, 15, 4, 5)
        // DatePicker が返す選択日: 2026/12/10 の UTC 0時
        val pickedUtc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(2026, 11, 10)
        }.timeInMillis

        val merged = mergePickedDateKeepingTime(existing, pickedUtc)

        // 日付だけ 12/10 に変わり、時刻 15:04:05 は保持される
        assertEquals(localMillis(2026, 12, 10, 15, 4, 5), merged)
    }

    @Test
    fun utcMidnightMillisForLocalDate_roundTripsThroughMerge() = withTokyoTimeZone {
        // JST 2026/12/10 00:30 は UTC では 12/09 15:30。初期表示はローカル日付 12/10 になること
        val local = localMillis(2026, 12, 10, 0, 30, 0)
        val utcMidnight = utcMidnightMillisForLocalDate(local)
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMidnight }
        assertEquals(2026, utc.get(Calendar.YEAR))
        assertEquals(11, utc.get(Calendar.MONTH))
        assertEquals(10, utc.get(Calendar.DAY_OF_MONTH))
        assertEquals(0, utc.get(Calendar.HOUR_OF_DAY))

        // そのまま確定すれば元の日時へ戻る
        assertEquals(local, mergePickedDateKeepingTime(local, utcMidnight))
    }

    @Test
    fun effectiveStoreIdOrEmpty_followsStoreRules() {
        val store = FeePreset("mercari", "メルカリ", 10, 210, 55, isStore = true, storeId = "mercari")
        assertEquals("mercari", store.effectiveStoreIdOrEmpty())

        // isStore で storeId 空なら自身の id
        val storeWithoutId = FeePreset("custom_1", "独自", 10, 210, 55, isStore = true, storeId = "")
        assertEquals("custom_1", storeWithoutId.effectiveStoreIdOrEmpty())

        // 配送プリセット (isStore=false) は親ストアIDを返す
        val shipping = FeePreset("yupaket_mini", "ゆうパケットポストmini", 5, 160, 20, isStore = false, storeId = "yahoo_furima")
        assertEquals("yahoo_furima", shipping.effectiveStoreIdOrEmpty())

        // 紐づけなしの通常プリセットは空
        val plain = FeePreset("custom_2", "通常", 10, 210, 55)
        assertEquals("", plain.effectiveStoreIdOrEmpty())
    }

    @Test
    fun parseStoreColorOrNull_acceptsHexAndRejectsOthers() {
        assertNotNull(parseStoreColorOrNull("#EF4444"))
        assertNotNull(parseStoreColorOrNull("2563EB"))
        assertNull(parseStoreColorOrNull(""))
        assertNull(parseStoreColorOrNull(null))
        assertNull(parseStoreColorOrNull("#XYZ"))
        assertNull(parseStoreColorOrNull("#12345"))
    }
}
