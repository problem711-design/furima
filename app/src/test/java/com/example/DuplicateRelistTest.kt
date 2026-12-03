package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.myapplication.data.FleaMarketRepository
import com.example.myapplication.data.local.AppDatabase
import com.example.myapplication.data.local.ItemEntity
import com.example.myapplication.data.local.PhotoEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 「もう一度出品する」(商品複製) のリポジトリ検証。
 * 引き継ぎ・リセット規則と複製不可条件を確認する。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DuplicateRelistTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: FleaMarketRepository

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
        resetDatabaseSingleton()
        context.deleteDatabase("flea_market_database")
        db = AppDatabase.getDatabase(context)
        repository = FleaMarketRepository(context)
    }

    @After
    fun tearDown() {
        resetDatabaseSingleton()
        context.deleteDatabase("flea_market_database")
    }

    private fun insertSoldItem(): Int = runBlocking {
        val id = db.itemDao().insertItem(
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
                isShared = true,
                soldAt = 1700000000000L,
                syncUuid = "source-uuid-1",
                isDirty = false
            )
        ).toInt()
        db.itemDao().insertPhotos(
            listOf(
                PhotoEntity(itemId = id, filePath = "/tmp/a.jpg", md5Hash = "aaa", syncStatus = "SYNCED", isPcSynced = true, displayOrder = 0),
                PhotoEntity(itemId = id, filePath = "/tmp/b.jpg", md5Hash = "bbb", syncStatus = "SYNCED", isPcSynced = true, displayOrder = 1)
            )
        )
        id
    }

    @Test
    fun duplicate_soldItem_createsDraftDoneCopyAndKeepsSource() = runBlocking {
        val sourceId = insertSoldItem()
        val sourcePhotoIdsBefore = db.itemDao().getItemWithPhotosById(sourceId)!!.photos.map { it.id }.toSet()
        assertTrue(sourcePhotoIdsBefore.size == 2)

        val newId = repository.duplicateItemForRelist(sourceId)

        assertTrue(newId != null && newId != sourceId)
        val copy = db.itemDao().getItemWithPhotosById(newId!!)!!
        // 引き継ぎ
        assertEquals("サンキャッチャー 月", copy.item.title)
        assertEquals("手作りです", copy.item.description)
        assertEquals(2400, copy.item.price)
        assertEquals(210, copy.item.shippingCost)
        assertEquals(5, copy.item.feeRatePercent)
        assertEquals(55, copy.item.expenseCost)
        assertTrue(copy.item.useCustomSettings)
        // リセット
        assertEquals("DRAFT_DONE", copy.item.status)
        assertEquals(0, copy.item.soldPrice)
        assertNull(copy.item.soldAt)
        assertTrue(!copy.item.isShared)
        assertTrue(copy.item.isDirty)
        assertNotEquals("source-uuid-1", copy.item.syncUuid)
        assertNull(copy.item.deletedAt)
        // 写真: 件数・順序・MD5 を引き継ぎ、同期状態はリセット
        assertEquals(2, copy.photos.size)
        val sorted = copy.photos.sortedBy { it.displayOrder }
        assertEquals("aaa", sorted[0].md5Hash)
        assertEquals("bbb", sorted[1].md5Hash)
        assertTrue(sorted.all { it.itemId == newId && it.syncStatus == "PENDING" && !it.isPcSynced })

        // 写真の実ファイル共有と別レコード化、まとめ関連のリセット
        assertEquals("/tmp/a.jpg", sorted[0].filePath)
        assertTrue(sorted.all { it.id != 0 })
        assertTrue(copy.photos.map { it.id }.intersect(sourcePhotoIdsBefore).isEmpty())
        assertNull(copy.item.mergedParentId)
        assertEquals(0, copy.item.mergedChildCount)
        assertEquals(0, copy.item.bundleLevel)

        // 元商品は不変
        val source = db.itemDao().getItemWithPhotosById(sourceId)!!
        assertEquals("SOLD", source.item.status)
        assertEquals(2400, source.item.soldPrice)
        assertEquals(1700000000000L, source.item.soldAt)
        assertEquals("source-uuid-1", source.item.syncUuid)
        assertTrue(!source.item.isDirty)
        assertEquals(2, source.photos.size)
    }


    @Test
    fun duplicate_mergedChild_returnsNull() = runBlocking {
        val id = db.itemDao().insertItem(
            ItemEntity(title = "子", status = "MERGED", price = 800, mergedParentId = 42)
        ).toInt()
        assertNull(repository.duplicateItemForRelist(id))
    }

    @Test
    fun duplicate_noPhotos_createsCopyWithoutPhotos() = runBlocking {
        val id = db.itemDao().insertItem(
            ItemEntity(title = "写真なし", status = "LISTED", price = 500)
        ).toInt()
        val newId = repository.duplicateItemForRelist(id)
        assertTrue(newId != null)
        val copy = db.itemDao().getItemWithPhotosById(newId!!)!!
        assertEquals("DRAFT_DONE", copy.item.status)
        assertTrue(copy.photos.isEmpty())
    }

    @Test
    fun duplicate_bundleParent_returnsNull() = runBlocking {
        val id = db.itemDao().insertItem(
            ItemEntity(title = "まとめ", status = "LISTED", price = 3000, mergedChildCount = 2, bundleLevel = 1)
        ).toInt()
        assertNull(repository.duplicateItemForRelist(id))
    }

    @Test
    fun duplicate_trashedOrMissing_returnsNull() = runBlocking {
        val id = db.itemDao().insertItem(
            ItemEntity(title = "ゴミ箱", status = "LISTED", price = 1000, deletedAt = 1700000000000L)
        ).toInt()
        assertNull(repository.duplicateItemForRelist(id))
        assertNull(repository.duplicateItemForRelist(99999))
    }
}
