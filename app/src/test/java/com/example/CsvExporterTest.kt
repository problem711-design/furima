package com.example

import com.example.myapplication.data.CsvExporter
import com.example.myapplication.data.local.DefaultSettings
import com.example.myapplication.data.local.ItemEntity
import com.example.myapplication.data.local.ItemWithPhotos
import com.example.myapplication.data.local.PhotoEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import java.util.Calendar
import org.junit.Test

class CsvExporterTest {

    @Test
    fun generateCsvContent_includesDescription_checksIsPcSynced_andEscapesMultiline() {
        val item1 = ItemEntity(
            id = 1,
            title = "テスト \"限定\" 商品",
            description = "1行目\n2行目 \"引用\"",
            status = "LISTED",
            price = 3000,
            soldPrice = 0,
            createdAt = 1700000000000L,
            updatedAt = 1700001000000L
        )
        val photo1 = PhotoEntity(
            id = 10,
            itemId = 1,
            filePath = "/tmp/p1.jpg",
            thumbnailPath = "/tmp/t1.jpg",
            isOriginalDeleted = false,
            isPcSynced = true,
            md5Hash = "abc123",
            syncStatus = "PENDING"
        )

        val item2 = ItemEntity(
            id = 2,
            title = "売却テスト",
            description = "簡易説明",
            status = "SOLD",
            price = 5000,
            soldPrice = 4800,
            shippingCost = 450,
            feeRatePercent = 10,
            expenseCost = 100,
            useCustomSettings = true,
            createdAt = 1700000000000L,
            updatedAt = 1700002000000L,
            soldAt = 1700002000000L
        )
        val photo2 = PhotoEntity(
            id = 11,
            itemId = 2,
            filePath = "/tmp/t2.jpg",
            thumbnailPath = "/tmp/t2.jpg",
            isOriginalDeleted = true,
            isPcSynced = true,
            md5Hash = "def456",
            syncStatus = "PENDING"
        )
        val photo3 = PhotoEntity(
            id = 12,
            itemId = 2,
            filePath = "/tmp/p3.jpg",
            thumbnailPath = "/tmp/t3.jpg",
            isOriginalDeleted = false,
            isPcSynced = false,
            md5Hash = "ghi789",
            syncStatus = "PENDING"
        )

        val csv = CsvExporter.generateCsvContent(
            listOf(
                ItemWithPhotos(item1, listOf(photo1)),
                ItemWithPhotos(item2, listOf(photo2, photo3))
            ),
            DefaultSettings()
        )

        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(csv.contains("ID,商品名,商品説明,ステータス,"))
        assertTrue(csv.contains("\"テスト \"\"限定\"\" 商品\""))
        assertTrue(csv.contains("\"1行目\n2行目 \"\"引用\"\"\""))
        assertTrue(csv.contains(",PC同期済,"))
        assertTrue(csv.contains(",一部同期,"))
        assertTrue(csv.contains(",4800,10,480,450,100,3770,"))
    }

    @Test
    fun generateCsvContent_phase64_statusLabels() {
        fun item(id: Int, status: String, soldPrice: Int = 0, soldAt: Long? = null) = ItemEntity(
            id = id,
            title = "状態テスト$id",
            description = "",
            status = status,
            price = 2000,
            soldPrice = soldPrice,
            createdAt = 1700000000000L,
            updatedAt = 1700001000000L,
            soldAt = soldAt
        )
        val csv = CsvExporter.generateCsvContent(
            listOf(
                ItemWithPhotos(item(11, "DRAFT"), emptyList()),
                ItemWithPhotos(item(12, "DRAFT_DONE"), emptyList()),
                ItemWithPhotos(item(13, "SHIPPING", soldPrice = 1900, soldAt = 1700002000000L), emptyList()),
                ItemWithPhotos(item(14, "SOME_FUTURE_CODE"), emptyList())
            ),
            DefaultSettings()
        )
        assertTrue(csv.contains(",下書き中,"))
        assertTrue(csv.contains(",下書き済み,"))
        assertTrue(csv.contains(",発送準備中,"))
        // 不明なコードは出品中へ倒さず、コードそのものがステータス欄に出ること
        assertTrue(csv.contains(",SOME_FUTURE_CODE,"))
    }

    // ---- Phase 2 (Step 2-2): 確定申告用売上CSV ----

    private fun localMillis(year: Int, month: Int, day: Int): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day, 12, 0, 0)
        }.timeInMillis

    private fun taxItem(
        id: Int,
        title: String = "税務テスト$id",
        status: String = "SOLD",
        price: Int = 1000,
        soldPrice: Int = 1000,
        soldAt: Long? = localMillis(2026, 1, 15),
        soldStore: String = "yahoo_furima",
        costPrice: Int = 0,
        actualFeeCost: Int? = null,
        externalOrderId: String = "",
        deletedAt: Long? = null,
        mergedParentId: Int? = null,
        mergedChildTitles: String = "",
        mergedChildCount: Int = 0
    ): ItemWithPhotos = ItemWithPhotos(
        item = ItemEntity(
            id = id,
            title = title,
            description = "",
            status = status,
            price = price,
            soldPrice = soldPrice,
            shippingCost = 210,
            feeRatePercent = 5,
            expenseCost = 55,
            useCustomSettings = true,
            createdAt = localMillis(2026, 1, 1),
            updatedAt = localMillis(2026, 1, 2),
            soldAt = soldAt,
            syncUuid = "uuid-$id",
            deletedAt = deletedAt,
            mergedParentId = mergedParentId,
            mergedChildTitles = mergedChildTitles,
            mergedChildCount = mergedChildCount,
            soldStore = soldStore,
            costPrice = costPrice,
            actualFeeCost = actualFeeCost,
            externalOrderId = externalOrderId
        ),
        photos = emptyList()
    )

    @Test
    fun generateTaxCsvContent_header17_bom_crlf_and_soldOnlyVsIncludeShipping() {
        val items = listOf(
            taxItem(id = 1, title = "売却済み商品"),
            taxItem(id = 2, title = "発送準備中商品", status = "SHIPPING", soldAt = localMillis(2026, 1, 16)),
            taxItem(id = 3, title = "出品中商品", status = "LISTED", soldPrice = 0, soldAt = null)
        )

        val soldOnly = CsvExporter.generateTaxCsvContent(items, DefaultSettings(), includeShipping = false)
        assertTrue(soldOnly.startsWith("\uFEFF"))
        val header = soldOnly.removePrefix("\uFEFF").split("\r\n").first()
        assertEquals(17, header.split(",").size)
        assertTrue(header.startsWith("売却日,出品日,管理ID,同期UUID,外部商品ID,販売ストア,品名,ステータス,"))
        assertTrue(header.endsWith("手数料計上区分,摘要・要確認メモ"))
        // CRLF 以外の単独 LF が無いこと
        assertFalse(soldOnly.replace("\r\n", "").contains("\n"))
        assertTrue(soldOnly.contains("売却済み商品"))
        assertFalse(soldOnly.contains("発送準備中商品"))
        assertFalse(soldOnly.contains("出品中商品"))
        assertTrue(soldOnly.contains("2026/01/15,2026/01/01,1,uuid-1,"))
        assertTrue(soldOnly.contains(",売却済み,"))

        val withShipping = CsvExporter.generateTaxCsvContent(items, DefaultSettings(), includeShipping = true)
        assertTrue(withShipping.contains("売却済み商品"))
        assertTrue(withShipping.contains("発送準備中商品"))
        assertTrue(withShipping.contains(",発送準備中,"))
        assertFalse(withShipping.contains("出品中商品"))
    }

    @Test
    fun generateTaxCsvContent_excludesMergedChildrenAndTrash() {
        val csv = CsvExporter.generateTaxCsvContent(
            listOf(
                taxItem(id = 1, title = "通常売却"),
                taxItem(id = 2, title = "まとめ子MERGED", status = "MERGED", mergedParentId = 99),
                taxItem(id = 3, title = "まとめ子SOLD", status = "SOLD", mergedParentId = 99),
                taxItem(id = 4, title = "ゴミ箱売却", deletedAt = localMillis(2026, 2, 1))
            ),
            DefaultSettings(),
            includeShipping = true
        )
        assertTrue(csv.contains("通常売却"))
        assertFalse(csv.contains("まとめ子MERGED"))
        assertFalse(csv.contains("まとめ子SOLD"))
        assertFalse(csv.contains("ゴミ箱売却"))
    }

    @Test
    fun generateTaxCsvContent_actualFeeCostZeroAnd59_andRateCategory() {
        val csv = CsvExporter.generateTaxCsvContent(
            listOf(
                // 実績手数料 0円 (無料キャンペーン): 1200 - 0 - 210 = 990 / 純利益 935
                taxItem(id = 1, soldPrice = 1200, actualFeeCost = 0),
                // 実績手数料 59円: 1200 - 59 - 210 = 931 / 純利益 876
                taxItem(id = 2, soldPrice = 1200, actualFeeCost = 59, soldAt = localMillis(2026, 1, 16)),
                // 実績なし: 料率5% で 50円。1000 - 50 - 210 = 740 / 純利益 685
                taxItem(id = 3, soldPrice = 1000, actualFeeCost = null, soldAt = localMillis(2026, 1, 17))
            ),
            DefaultSettings(),
            includeShipping = false
        )
        assertTrue(csv.contains(",1200,0,210,990,55,0,935,実績固定,"))
        assertTrue(csv.contains(",1200,59,210,931,55,0,876,実績固定,"))
        assertTrue(csv.contains(",1000,50,210,740,55,0,685,料率(5%),"))
    }

    @Test
    fun generateTaxCsvContent_costPriceRedInkIsNegative() {
        // 1000 - 手数料50 - 送料210 - 資材55 - 原価2000 = -1315 (クランプしない)
        val csv = CsvExporter.generateTaxCsvContent(
            listOf(taxItem(id = 1, soldPrice = 1000, costPrice = 2000)),
            DefaultSettings(),
            includeShipping = false
        )
        assertTrue(csv.contains(",1000,50,210,740,55,2000,-1315,料率(5%),"))
    }

    @Test
    fun generateTaxCsvContent_missingSoldAtMemo_storeName_andSortNullLast() {
        val csv = CsvExporter.generateTaxCsvContent(
            listOf(
                taxItem(
                    id = 11,
                    title = "日付なし商品",
                    price = 800,
                    soldPrice = 0,
                    soldAt = null,
                    soldStore = "",
                    mergedChildTitles = "子A、子B",
                    mergedChildCount = 2
                ),
                taxItem(
                    id = 10,
                    title = "日付あり商品",
                    soldAt = localMillis(2026, 1, 15),
                    externalOrderId = "z732628626"
                )
            ),
            DefaultSettings(),
            includeShipping = false
        )
        // soldAt 昇順・未設定は末尾
        assertTrue(csv.indexOf("日付あり商品") < csv.indexOf("日付なし商品"))
        // ストア名解決と外部ID
        assertTrue(csv.contains("z732628626"))
        // ストア分離ステップ1: ストア名は stores の純粋名 (「Yahoo!フリマ」) で解決される
        assertTrue(csv.contains("z732628626,Yahoo!フリマ,日付あり商品"))
        // 未設定行: 売却日・販売ストアが「未設定」、メモに要確認箇所が並ぶ
        assertTrue(csv.contains("\r\n未設定,2026/01/01,11,uuid-11,,未設定,日付なし商品,売却済み,800,"))
        assertTrue(
            csv.contains(
                "売却日未設定; 実売却額未入力(出品額流用); 販売ストア未設定; まとめ同梱: 子A、子B"
            )
        )
    }

    @Test
    fun generateTaxCsvContent_escapesCommaAndQuoteInTitle() {
        val csv = CsvExporter.generateTaxCsvContent(
            listOf(taxItem(id = 1, title = "a,\"b\"")),
            DefaultSettings(),
            includeShipping = false
        )
        assertTrue(csv.contains("\"a,\"\"b\"\"\""))
    }
}
