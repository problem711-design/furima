package com.example

import com.example.myapplication.data.local.ExternalOrderIdsCodec
import com.example.myapplication.data.local.ItemEntity
import com.example.myapplication.ui.SearchScope
import com.example.myapplication.ui.ItemFilterSorter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerStoreOrderIdsTest {

    @Test
    fun codec_parseSerializeNormalizeAndSet() {
        assertEquals("{}", ExternalOrderIdsCodec.normalize(null))
        assertEquals("{}", ExternalOrderIdsCodec.normalize(""))
        assertEquals("{}", ExternalOrderIdsCodec.normalize("invalid-json"))

        val normalized = ExternalOrderIdsCodec.normalize(
            """{ "yahoo_furima": " z123 ", "mercari": "m456", "empty": "   ", "nil": null }"""
        )
        assertEquals("""{"mercari":"m456","yahoo_furima":"z123"}""", normalized)

        val updated = ExternalOrderIdsCodec.setStoreId(normalized, "rakuma", "r789")
        assertEquals("""{"mercari":"m456","rakuma":"r789","yahoo_furima":"z123"}""", updated)

        val removed = ExternalOrderIdsCodec.setStoreId(updated, "yahoo_furima", "  ")
        assertEquals("""{"mercari":"m456","rakuma":"r789"}""", removed)
    }

    @Test
    fun codec_legacyFallbackAndDerivePrimary() {
        val migrated = ExternalOrderIdsCodec.parseWithLegacyFallback("{}", "z-legacy")
        assertEquals(mapOf("yahoo_furima" to "z-legacy"), migrated)

        val kept = ExternalOrderIdsCodec.parseWithLegacyFallback("""{"mercari":"m-1"}""", "z-legacy")
        assertEquals(mapOf("mercari" to "m-1"), kept)

        val multi = """{"mercari":"m-1","yahoo_furima":"z-1"}"""
        assertEquals("m-1", ExternalOrderIdsCodec.derivePrimary(multi, "mercari"))
        assertEquals("z-1", ExternalOrderIdsCodec.derivePrimary(multi, ""))
        assertEquals("r-1", ExternalOrderIdsCodec.derivePrimary("""{"rakuma":"r-1"}""", ""))
        assertEquals("", ExternalOrderIdsCodec.derivePrimary("{}", "mercari"))
    }

    @Test
    fun itemEntity_helpersAndSearchScopeAll() {
        val item = ItemEntity(
            id = 1,
            title = "天然石ブレス",
            description = "説明文",
            price = 1500,
            shippingCost = 210,
            feeRatePercent = 5,
            expenseCost = 55,
            status = "LISTED",
            soldStore = "",
            externalOrderIds = """{"mercari":"m-999","yahoo_furima":"z-111"}""",
            externalOrderId = "z-111"
        )
        assertEquals("m-999", item.externalOrderIdForStore("mercari"))
        assertEquals("z-111", item.externalOrderIdForStore("yahoo_furima"))
        assertEquals("", item.externalOrderIdForStore("rakuma"))
        assertEquals(listOf("m-999", "z-111"), item.allExternalOrderIdValues())
        assertEquals("z-111", item.primaryExternalOrderId())

        val allText = ItemFilterSorter.searchableText(item, SearchScope.ALL)
        assertTrue(allText.contains("m-999"))
        assertTrue(allText.contains("z-111"))

        val titleText = ItemFilterSorter.searchableText(item, SearchScope.TITLE)
        assertFalse(titleText.contains("m-999"))
    }
}
