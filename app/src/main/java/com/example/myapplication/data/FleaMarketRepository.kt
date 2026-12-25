package com.example.myapplication.data

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.room.withTransaction
import com.example.myapplication.data.local.AppDatabase
import com.example.myapplication.data.local.DefaultSettings
import com.example.myapplication.data.local.ItemDao
import com.example.myapplication.data.local.ItemEntity
import com.example.myapplication.data.local.isSoldFamilyStatus
import com.example.myapplication.data.local.ItemWithPhotos
import com.example.myapplication.data.local.PhotoEntity
import com.example.myapplication.data.local.SalesSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

enum class BatchPriceMode {
    NONE,
    FIXED,
    DELTA_YEN,
    DELTA_PERCENT
}

data class BatchEditSpec(
    val newStatus: String? = null,
    val applyCostPreset: Boolean = false,
    val useCustomSettings: Boolean = false,
    val feeRatePercent: Int = 5,
    val shippingCost: Int = 210,
    val expenseCost: Int = 55,
    val priceMode: BatchPriceMode = BatchPriceMode.NONE,
    val priceValue: Int = 0,
    // Phase 1a (Step 1-3): enable* が true の項目だけ一括反映する (OFF は元の値を保持)。
    val soldAtMillis: Long? = null,
    val enableSoldAt: Boolean = false,
    val listedStores: String? = null,
    val enableListedStores: Boolean = false,
    val soldStore: String? = null,
    val enableSoldStore: Boolean = false,
    val costPrice: Int? = null,
    val enableCostPrice: Boolean = false
)

/**
 * 出品中ストアID (カンマ区切り) の正規化: 分割・trim・空除去・重複除去 (出現順維持) して再結合する。
 * 空入力は空文字になる (ストア未選択は完全任意でエラーにしない: 計画書 注記8)。
 */
internal fun normalizeListedStores(raw: String): String =
    raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(",")

class FleaMarketRepository(private val context: Context) {
    private val db = AppDatabase.getDatabase(context)
    private val dao = db.itemDao()
    private val photoStorageManager = PhotoStorageManager(context)
    private val defaultSettingsManager = DefaultSettingsManager(context)

    // DB読み書きの短いクリティカルセクション専用の排他ロック (画像I/O・ネットワーク通信では保持しない)
    private val dbMutationMutex = Mutex()
    private val editingItemCounts = ConcurrentHashMap<Int, Int>()

    val defaultSettings: StateFlow<DefaultSettings> = defaultSettingsManager.settings


    fun setItemEditingActive(itemId: Int, active: Boolean) {
        if (itemId <= 0) return
        if (active) {
            editingItemCounts.compute(itemId) { _, count -> (count ?: 0) + 1 }
        } else {
            editingItemCounts.computeIfPresent(itemId) { _, count ->
                val next = count - 1
                if (next > 0) next else null
            }
        }
    }

    fun isItemEditingActive(itemId: Int): Boolean = (editingItemCounts[itemId] ?: 0) > 0

    suspend fun <T> withDbMutationLock(block: suspend () -> T): T = dbMutationMutex.withLock {
        block()
    }

    suspend fun <T> withDbMutationTransaction(block: suspend () -> T): T = dbMutationMutex.withLock {
        db.withTransaction {
            block()
        }
    }

    suspend fun isFilePathProtectedByEditingOrDirty(filePath: String): Boolean {
        if (filePath.isBlank()) return false
        val refs = dao.getPhotosReferencingPath(filePath)
        for (ref in refs) {
            if (isItemEditingActive(ref.itemId)) return true
            val item = dao.getItemWithPhotosById(ref.itemId)?.item
            if (item == null || item.isDirty || item.deletedAt != null) return true
        }
        return false
    }


    private val tombstoneStore = SyncTombstoneStore(
        context = context,
        dao = dao,
        photoStorageManager = photoStorageManager,
        runInDbTransaction = { block -> withDbMutationTransaction(block) },
        isItemEditingActive = ::isItemEditingActive
    )

    private val trashAndMergeRepository = TrashAndMergeRepository(
        dao = dao,
        photoStorageManager = photoStorageManager,
        txRunner = object : TrashAndMergeRepository.DbTxRunner {
            override suspend fun <T> run(block: suspend () -> T): T = withDbMutationTransaction(block)
        },
        addPendingDeletedUuid = { uuid -> addPendingDeletedUuid(uuid) }
    )

    val lastGhostCleanupGhostCount: Int
        get() = tombstoneStore.lastGhostCleanupGhostCount
    val lastGhostCleanupUnrecoverableCount: Int
        get() = tombstoneStore.lastGhostCleanupUnrecoverableCount

    fun consumeGhostCleanupSummary(): Pair<Int, Int> = tombstoneStore.consumeGhostCleanupSummary()
    suspend fun cleanupGhostBlankMd5Photos(): Int = tombstoneStore.cleanupGhostBlankMd5Photos()
    suspend fun getUnsyncedPhotosCountAfterGhostCleanup(): Int = tombstoneStore.getUnsyncedPhotosCountAfterGhostCleanup()
    fun addPendingDeletedUuid(uuid: String) = tombstoneStore.addPendingDeletedUuid(uuid)
    fun getPendingDeletedUuids(): Set<String> = tombstoneStore.getPendingDeletedUuids()
    fun removePendingDeletedUuids(uuids: Collection<String>) = tombstoneStore.removePendingDeletedUuids(uuids)
    fun recordPendingPhotoDeletion(syncUuid: String, md5Hash: String) = tombstoneStore.recordPendingPhotoDeletion(syncUuid, md5Hash)
    fun getPendingPhotoDeletions(syncUuid: String): Set<String> = tombstoneStore.getPendingPhotoDeletions(syncUuid)
    fun getAllPendingPhotoDeletions(): Map<String, Set<String>> = tombstoneStore.getAllPendingPhotoDeletions()
    fun removePendingPhotoDeletions(recorded: Map<String, Set<String>>) = tombstoneStore.removePendingPhotoDeletions(recorded)
    fun releasePendingPhotoDeletion(syncUuid: String, md5Hash: String) = tombstoneStore.releasePendingPhotoDeletion(syncUuid, md5Hash)

    fun updateDefaultSettings(
        newSettings: DefaultSettings,
        stampNow: Boolean = true,
        syncStoresFromPresetChanges: Boolean = true
    ) {
        defaultSettingsManager.updateSettings(newSettings, stampNow, syncStoresFromPresetChanges)
    }

    fun getAllActiveItemsWithPhotos(): Flow<List<ItemWithPhotos>> = dao.getAllActiveItemsWithPhotos()
    fun getAllItemsWithPhotos(): Flow<List<ItemWithPhotos>> = dao.getAllItemsWithPhotos()

    suspend fun getActiveItemsWithPhotosDirect(): List<ItemWithPhotos> = dao.getActiveItemsWithPhotosDirect()

    // フェーズ 6-2: 一括承認ダイアログのサムネイル解決用
    suspend fun getPhotoByMd5(md5: String): PhotoEntity? = dao.getPhotoByMd5(md5)

    suspend fun getItemWithPhotosBySyncUuid(syncUuid: String): ItemWithPhotos? = dao.getItemWithPhotosBySyncUuid(syncUuid)

    fun getTrashedItemsWithPhotos(): Flow<List<ItemWithPhotos>> = dao.getTrashedItemsWithPhotos()

    fun getTrashedCount(): Flow<Int> = dao.getTrashedCount()

    fun getAllItems(): Flow<List<ItemEntity>> = dao.getAllActiveItems()

    fun getSalesSummary(): Flow<SalesSummary> {
        return combine(dao.getAllActiveItems(), defaultSettings) { items, settings ->
            var totalSales = 0
            var totalProfit = 0
            var listedCount = 0
            var soldCount = 0
            var totalFees = 0
            var totalShipping = 0
            var totalExpenses = 0
            var totalCostPrice = 0
            var totalGrossProfit = 0
            var totalPayoutEstimate = 0
            var missingSoldAtCount = 0

            for (item in items) {
                if (item.status == "MERGED" || (item.mergedParentId ?: 0) > 0) continue
                if (isSoldFamilyStatus(item.status)) {
                    // 注記4: 売却日未設定は期間集計に入れず警告カウントへ回す。
                    if ((item.soldAt ?: 0L) <= 0L) {
                        missingSoldAtCount++
                        continue
                    }
                    soldCount++
                    val price = if (item.soldPrice > 0) item.soldPrice else item.price
                    totalSales += price
                    // 注記1: 統計は未クランプ raw 利益 (原価控除後の純利益) を使う。
                    totalProfit += item.getNetProfitRaw(settings)
                    totalFees += item.getEffectiveFeeCost(settings)
                    totalShipping += item.getEffectiveShippingCost(settings)
                    totalExpenses += item.getEffectiveExpenseCost(settings)
                    totalCostPrice += item.costPrice
                    totalGrossProfit += item.getGrossProfitRaw(settings)
                    totalPayoutEstimate += item.getPayoutEstimateRaw(settings)
                } else if (item.status == "LISTED") {
                    listedCount++
                }
            }
            SalesSummary(
                totalSales = totalSales,
                totalProfit = totalProfit,
                listedCount = listedCount,
                soldCount = soldCount,
                totalFees = totalFees,
                totalShipping = totalShipping,
                totalExpenses = totalExpenses,
                totalCostPrice = totalCostPrice,
                totalGrossProfit = totalGrossProfit,
                totalPayoutEstimate = totalPayoutEstimate,
                missingSoldAtCount = missingSoldAtCount
            )
        }
    }

    suspend fun getItemById(id: Int): ItemWithPhotos? {
        return dao.getItemWithPhotosById(id)
    }

    private sealed class PreparedSavePhoto {
        data class ExistingRef(
            val matchedPhotoId: Int,
            val origLookupPath: String,
            val resolvedMd5: String,
            val generatedThumbPath: String?,
            val fallbackEntity: PhotoEntity
        ) : PreparedSavePhoto()

        data class NewPhoto(
            val filePath: String,
            val thumbnailPath: String?,
            val md5Hash: String
        ) : PreparedSavePhoto()
    }

    suspend fun saveItem(
        id: Int = 0,
        title: String,
        description: String = "",
        status: String,
        price: Int,
        soldPrice: Int,
        shippingCost: Int,
        feeRatePercent: Int,
        expenseCost: Int,
        useCustomSettings: Boolean,
        imageUris: List<Uri>,
        existingFilePaths: List<String> = emptyList(),
        onSkippedInvalidPhotos: (Int) -> Unit = {},
        // Phase 1a (Step 1-3): 以下はすべてデフォルト値付き追加 (既存呼び出し互換)。
        // null = 未指定 (既存値維持)。actualFeeCost だけは null 明示リセットと区別するため
        // updateActualFeeCost = true のときだけ actualFeeCost (null 含む) を反映する。
        soldAtOverride: Long? = null,
        listedStores: String? = null,
        soldStore: String? = null,
        costPrice: Int? = null,
        actualFeeCost: Int? = null,
        updateActualFeeCost: Boolean = false,
        externalOrderId: String? = null,
        externalOrderIds: String? = null
    ): Long = withContext(Dispatchers.IO) {
        // 1. 重いファイルI/O（画像コピー・リサイズ・サムネ生成・MD5計算）を DB トランザクションの前に完了させる
        val currentSettings = defaultSettings.value
        val existingPhotosSnapshot = if (id != 0) dao.getPhotosByItemId(id) else emptyList()
        val snapByFilePath = existingPhotosSnapshot.filter { it.filePath.isNotBlank() }.associateBy { it.filePath }
        val snapByThumbPath = existingPhotosSnapshot.filter { !it.thumbnailPath.isNullOrBlank() }.associateBy { it.thumbnailPath!! }
        val snapByThumbName = existingPhotosSnapshot.filter { !it.thumbnailPath.isNullOrBlank() }
            .associateBy { File(it.thumbnailPath!!).name }

        val preparedPhotos = mutableListOf<PreparedSavePhoto>()
        var skippedInvalidCount = 0

        for (path in existingFilePaths) {
            if (path.isBlank()) {
                skippedInvalidCount++
                continue
            }
            val thumbFallbackName = "THUMB_${File(path).name}"
            val existing = snapByFilePath[path] ?: snapByThumbPath[path] ?: snapByThumbName[thumbFallbackName]
            if (existing != null) {
                var resolvedMd5 = existing.md5Hash.trim()
                val readableFile = existing.displayFile
                    ?: File(path).takeIf { it.exists() && it.isFile && it.length() > 0L }
                if (resolvedMd5.isBlank() && readableFile != null) {
                    resolvedMd5 = photoStorageManager.calculateMd5(readableFile)
                }
                if (resolvedMd5.isBlank()) {
                    Log.w("PHOTO_INTEGRITY", "saveItem: skipped existing photo with blank MD5 & missing file (id=${existing.id}, path=$path)")
                    skippedInvalidCount++
                    continue
                }
                val generatedThumb = if (existing.thumbnailPath.isNullOrBlank() && readableFile != null) {
                    photoStorageManager.createThumbnail(
                        readableFile,
                        currentSettings.thumbnailMaxDimension,
                        currentSettings.thumbnailQuality
                    )
                } else {
                    null
                }
                preparedPhotos.add(
                    PreparedSavePhoto.ExistingRef(
                        matchedPhotoId = existing.id,
                        origLookupPath = path,
                        resolvedMd5 = resolvedMd5,
                        generatedThumbPath = generatedThumb,
                        fallbackEntity = existing
                    )
                )
            } else {
                val file = File(path)
                if (!file.exists() || !file.isFile || file.length() <= 0L) {
                    Log.w("PHOTO_INTEGRITY", "saveItem: skipped missing/empty existingFilePath=$path")
                    skippedInvalidCount++
                    continue
                }
                val md5 = photoStorageManager.calculateMd5(file)
                if (md5.isBlank()) {
                    Log.w("PHOTO_INTEGRITY", "saveItem: skipped existingFilePath with blank MD5=$path")
                    skippedInvalidCount++
                    continue
                }
                val thumb = photoStorageManager.createThumbnail(
                    file,
                    currentSettings.thumbnailMaxDimension,
                    currentSettings.thumbnailQuality
                )
                preparedPhotos.add(
                    PreparedSavePhoto.NewPhoto(
                        filePath = path,
                        thumbnailPath = thumb,
                        md5Hash = md5
                    )
                )
            }
        }

        for (uri in imageUris) {
            val savedResult = photoStorageManager.savePhotoFromUri(
                title,
                uri,
                thumbQuality = currentSettings.thumbnailQuality,
                thumbMaxDim = currentSettings.thumbnailMaxDimension
            )
            if (savedResult != null) {
                val origFile = File(savedResult.first)
                val md5 = if (origFile.exists() && origFile.isFile && origFile.length() > 0L) {
                    photoStorageManager.calculateMd5(origFile)
                } else {
                    ""
                }
                if (md5.isBlank()) {
                    Log.w("PHOTO_INTEGRITY", "saveItem: URI save yielded empty/unreadable file, discarding ${savedResult.first}")
                    try { origFile.delete() } catch (_: Exception) {}
                    try { savedResult.second?.let { File(it).delete() } } catch (_: Exception) {}
                    skippedInvalidCount++
                    continue
                }
                preparedPhotos.add(
                    PreparedSavePhoto.NewPhoto(
                        filePath = savedResult.first,
                        thumbnailPath = savedResult.second,
                        md5Hash = md5
                    )
                )
            } else {
                skippedInvalidCount++
                Log.w("PHOTO_INTEGRITY", "saveItem: savePhotoFromUri returned null for uri=$uri")
            }
        }

        // 2. DB 読み書きは dbMutationMutex + Room Transaction で原子的に実行
        val filesToDeleteAfterTx = mutableListOf<File>()
        val removedMd5sToRecord = mutableListOf<String>()
        val savedMd5sToRelease = mutableListOf<String>()
        lateinit var preservedUuid: String

        val resolvedItemId = withDbMutationTransaction {
            val existingItem = if (id != 0) dao.getItemWithPhotosById(id)?.item else null
            val now = System.currentTimeMillis()
            val inSoldFamily = isSoldFamilyStatus(status)
            val soldAt = if (inSoldFamily) {
                soldAtOverride?.takeIf { it > 0 } ?: existingItem?.soldAt ?: now
            } else {
                null
            }
            // listedStores: 未指定なら既存値維持、新規作成ならアクティブストアを初期値にする。
            // 明示指定 (空文字含む) はそのまま正規化して使う。非売却系でも保持する (注記9)。
            val resolvedListedStores = normalizeListedStores(
                listedStores ?: existingItem?.listedStores
                    ?: defaultSettings.value.activeStoreIdOrPreset()
            )
            // 非売却系で保存する場合は売却実績系をクリアする (注記9)。listedStores/costPrice は残す。
            val resolvedSoldStore = if (!inSoldFamily) "" else
                soldStore?.trim() ?: existingItem?.soldStore ?: ""
            val resolvedCostPrice = (costPrice ?: existingItem?.costPrice ?: 0).coerceAtLeast(0)
            val resolvedActualFeeCost = when {
                !inSoldFamily -> null
                updateActualFeeCost -> actualFeeCost?.coerceAtLeast(0)
                else -> existingItem?.actualFeeCost
            }
            val resolvedExternalOrderIds = when {
                externalOrderIds != null -> com.example.myapplication.data.local.ExternalOrderIdsCodec.normalize(externalOrderIds)
                externalOrderId != null -> {
                    val baseMap = existingItem?.externalOrderIdMap().orEmpty().toMutableMap()
                    val targetStore = resolvedSoldStore.ifBlank { "yahoo_furima" }
                    val trimmed = externalOrderId.trim()
                    if (trimmed.isEmpty()) baseMap.remove(targetStore) else baseMap[targetStore] = trimmed
                    com.example.myapplication.data.local.ExternalOrderIdsCodec.serialize(baseMap)
                }
                else -> com.example.myapplication.data.local.ExternalOrderIdsCodec.serialize(
                    existingItem?.externalOrderIdMap().orEmpty()
                )
            }
            val resolvedExternalOrderId = com.example.myapplication.data.local.ExternalOrderIdsCodec.derivePrimary(
                resolvedExternalOrderIds,
                resolvedSoldStore
            )
            preservedUuid = existingItem?.syncUuid?.takeIf { it.isNotBlank() }
                ?: java.util.UUID.randomUUID().toString()

            val item = ItemEntity(
                id = id,
                title = title,
                description = description,
                status = status,
                price = price,
                soldPrice = if (inSoldFamily) soldPrice else 0,
                shippingCost = shippingCost,
                feeRatePercent = feeRatePercent,
                expenseCost = expenseCost,
                useCustomSettings = useCustomSettings,
                isShared = existingItem?.isShared ?: false,
                mergedParentId = existingItem?.mergedParentId,
                mergedChildCount = existingItem?.mergedChildCount ?: 0,
                mergedChildTitles = existingItem?.mergedChildTitles ?: "",
                originalTotalBundlePrice = existingItem?.originalTotalBundlePrice ?: 0,
                discountAmount = existingItem?.discountAmount ?: 0,
                bundleLevel = existingItem?.bundleLevel ?: 0,
                createdAt = existingItem?.createdAt ?: now,
                updatedAt = now,
                soldAt = soldAt,
                syncUuid = preservedUuid,
                deletedAt = existingItem?.deletedAt,
                isDirty = true,
                listedStores = resolvedListedStores,
                soldStore = resolvedSoldStore,
                costPrice = resolvedCostPrice,
                actualFeeCost = resolvedActualFeeCost,
                externalOrderId = resolvedExternalOrderId,
                externalOrderIds = resolvedExternalOrderIds
            )

            val itemId = if (id == 0) {
                dao.insertItem(item).toInt()
            } else {
                dao.updateItem(item)
                id
            }

            val latestExistingPhotos = if (id != 0) dao.getPhotosByItemId(itemId) else emptyList()
            val latestById = latestExistingPhotos.associateBy { it.id }
            val latestByFilePath = latestExistingPhotos.filter { it.filePath.isNotBlank() }.associateBy { it.filePath }
            val latestByThumbPath = latestExistingPhotos.filter { !it.thumbnailPath.isNullOrBlank() }.associateBy { it.thumbnailPath!! }
            val latestByThumbName = latestExistingPhotos.filter { !it.thumbnailPath.isNullOrBlank() }
                .associateBy { File(it.thumbnailPath!!).name }

            val newPhotoEntities = mutableListOf<PhotoEntity>()
            var orderIndex = 0
            for (prepared in preparedPhotos) {
                when (prepared) {
                    is PreparedSavePhoto.ExistingRef -> {
                        val thumbFallbackName = "THUMB_${File(prepared.origLookupPath).name}"
                        val latest = latestById[prepared.matchedPhotoId]
                            ?: latestByFilePath[prepared.origLookupPath]
                            ?: latestByThumbPath[prepared.origLookupPath]
                            ?: latestByThumbName[thumbFallbackName]
                            ?: prepared.fallbackEntity
                        val finalMd5 = latest.md5Hash.trim().ifBlank { prepared.resolvedMd5 }
                        val finalThumb = latest.thumbnailPath?.takeIf { it.isNotBlank() } ?: prepared.generatedThumbPath
                        newPhotoEntities.add(
                            latest.copy(
                                itemId = itemId,
                                thumbnailPath = finalThumb,
                                md5Hash = finalMd5,
                                displayOrder = orderIndex++,
                                updatedAt = now
                            )
                        )
                    }
                    is PreparedSavePhoto.NewPhoto -> {
                        newPhotoEntities.add(
                            PhotoEntity(
                                itemId = itemId,
                                filePath = prepared.filePath,
                                thumbnailPath = prepared.thumbnailPath,
                                md5Hash = prepared.md5Hash,
                                displayOrder = orderIndex++,
                                updatedAt = now
                            )
                        )
                    }
                }
            }

            if (id != 0 && latestExistingPhotos.isNotEmpty()) {
                val keptIds = newPhotoEntities.mapNotNull { it.id.takeIf { pid -> pid != 0 } }.toSet()
                val keptPaths = newPhotoEntities.flatMap {
                    listOfNotNull(
                        it.filePath.takeIf { p -> p.isNotBlank() },
                        it.thumbnailPath?.takeIf { p -> p.isNotBlank() }
                    )
                }.toSet()
                val removedPhotos = latestExistingPhotos.filter { old ->
                    !keptIds.contains(old.id) && (
                        (old.filePath.isNotBlank() && !keptPaths.contains(old.filePath)) ||
                            (!old.thumbnailPath.isNullOrBlank() && !keptPaths.contains(old.thumbnailPath))
                        )
                }
                if (removedPhotos.isNotEmpty()) {
                    for (removed in removedPhotos) {
                        if (removed.md5Hash.isNotBlank()) {
                            removedMd5sToRecord.add(removed.md5Hash)
                        }
                    }
                    val otherReferencedPaths = dao.getPhotosExcludingItem(itemId).flatMap {
                        listOfNotNull(
                            it.filePath.takeIf { p -> p.isNotBlank() },
                            it.thumbnailPath?.takeIf { p -> p.isNotBlank() }
                        )
                    }.toSet()
                    for (removed in removedPhotos) {
                        if (removed.filePath.isNotBlank() &&
                            !keptPaths.contains(removed.filePath) &&
                            !otherReferencedPaths.contains(removed.filePath)
                        ) {
                            filesToDeleteAfterTx.add(File(removed.filePath))
                        }
                        if (!removed.thumbnailPath.isNullOrBlank() &&
                            !keptPaths.contains(removed.thumbnailPath) &&
                            !otherReferencedPaths.contains(removed.thumbnailPath)
                        ) {
                            filesToDeleteAfterTx.add(File(removed.thumbnailPath))
                        }
                    }
                }
            }

            dao.deletePhotosByItemId(itemId)
            if (newPhotoEntities.isNotEmpty()) {
                dao.insertPhotos(newPhotoEntities)
            }
            for (savedPhoto in newPhotoEntities) {
                if (savedPhoto.md5Hash.isNotBlank()) {
                    savedMd5sToRelease.add(savedPhoto.md5Hash)
                }
            }
            itemId
        }

        // 3. トランザクション確定後の tombstone 更新・未参照ファイル削除・異常スキップ通知
        for (md5 in removedMd5sToRecord) {
            recordPendingPhotoDeletion(preservedUuid, md5)
        }
        for (md5 in savedMd5sToRelease) {
            releasePendingPhotoDeletion(preservedUuid, md5)
        }
        for (f in filesToDeleteAfterTx) {
            try {
                if (f.exists()) f.delete()
            } catch (_: Exception) {
            }
        }
        if (skippedInvalidCount > 0) {
            onSkippedInvalidPhotos(skippedInvalidCount)
        }

        return@withContext resolvedItemId.toLong()
    }

    suspend fun removePhotoFromItem(itemId: Int, photoId: Int): Boolean {
        val filesToDelete = mutableListOf<File>()
        var targetMd5 = ""
        var itemUuid = ""
        val removed = withDbMutationTransaction {
            val itemWithPhotos = dao.getItemWithPhotosById(itemId) ?: return@withDbMutationTransaction false
            val targetPhoto = itemWithPhotos.photos.firstOrNull { it.id == photoId } ?: return@withDbMutationTransaction false
            val remaining = itemWithPhotos.photos.filter { it.id != photoId }

            val keptPaths = remaining.flatMap {
                listOfNotNull(
                    it.filePath.takeIf { p -> p.isNotBlank() },
                    it.thumbnailPath?.takeIf { p -> p.isNotBlank() }
                )
            }.toSet()
            val otherReferencedPaths = dao.getPhotosExcludingItem(itemId).flatMap {
                listOfNotNull(
                    it.filePath.takeIf { p -> p.isNotBlank() },
                    it.thumbnailPath?.takeIf { p -> p.isNotBlank() }
                )
            }.toSet()

            if (targetPhoto.filePath.isNotBlank() &&
                !keptPaths.contains(targetPhoto.filePath) &&
                !otherReferencedPaths.contains(targetPhoto.filePath)
            ) {
                filesToDelete.add(File(targetPhoto.filePath))
            }
            if (!targetPhoto.thumbnailPath.isNullOrBlank() &&
                !keptPaths.contains(targetPhoto.thumbnailPath) &&
                !otherReferencedPaths.contains(targetPhoto.thumbnailPath)
            ) {
                filesToDelete.add(File(targetPhoto.thumbnailPath))
            }

            targetMd5 = targetPhoto.md5Hash
            itemUuid = itemWithPhotos.item.syncUuid
            val now = System.currentTimeMillis()
            val reindexed = remaining.mapIndexed { idx, photo ->
                photo.copy(displayOrder = idx, updatedAt = now)
            }
            dao.deletePhotosByItemId(itemId)
            if (reindexed.isNotEmpty()) {
                dao.insertPhotos(reindexed)
            }
            dao.updateItem(itemWithPhotos.item.copy(updatedAt = now, isDirty = true))
            true
        }
        if (removed) {
            if (targetMd5.isNotBlank()) {
                recordPendingPhotoDeletion(itemUuid, targetMd5)
            }
            for (f in filesToDelete) {
                try {
                    if (f.exists()) f.delete()
                } catch (_: Exception) {
                }
            }
        }
        return removed
    }

    suspend fun updateItemStatus(item: ItemEntity, newStatus: String) {
        updateItemStatusInternal(item, newStatus, explicitSoldStore = null)
    }

    /**
     * [updateItemStatus] の成約ストア明示指定版 (複数ストア出品中の成約ダイアログ用)。
     * 売却系へ入る場合、[soldStore] をそのまま成約ストアにする (空文字なら未設定のまま)。
     * 非売却系へ戻す場合は指定によらず注記9のリセットを行う。
     */
    suspend fun updateItemStatusWithStore(item: ItemEntity, newStatus: String, soldStore: String) {
        updateItemStatusInternal(item, newStatus, explicitSoldStore = soldStore)
    }

    private suspend fun updateItemStatusInternal(
        item: ItemEntity,
        newStatus: String,
        explicitSoldStore: String?
    ) {
        withDbMutationTransaction {
            val fresh = dao.getItemWithPhotosById(item.id)?.item ?: item
            val now = System.currentTimeMillis()
            // レビュー §30.4-3: 売却系の出入りを他経路 (保存・一括編集) と揃える。
            // 売却系から外れたら売却価格・日時を消し、入った場合は未設定の売却価格を出品価格で補う。
            val inFamily = isSoldFamilyStatus(newStatus)
            val soldAt = if (inFamily) (fresh.soldAt ?: now) else null
            val soldPrice = when {
                !inFamily -> 0
                fresh.soldPrice > 0 -> fresh.soldPrice
                else -> fresh.price
            }
            // 成約ストア: 明示指定があればそれを使い、無ければ既存値を維持し、
            // 未設定で出品中ストアが1件だけならその1件を自動セットする (注記8: 未設定でもエラーなし)。
            // 非売却系へ戻す場合は注記9に従い売却実績系をリセットする
            // (listedStores と costPrice は copy でそのまま残る)。
            val resolvedSoldStore = when {
                !inFamily -> ""
                explicitSoldStore != null -> explicitSoldStore.trim()
                fresh.soldStore.isNotBlank() -> fresh.soldStore
                else -> fresh.listedStoreList().singleOrNull() ?: ""
            }
            val updated = fresh.copy(
                status = newStatus,
                soldPrice = soldPrice,
                soldAt = soldAt,
                soldStore = resolvedSoldStore,
                actualFeeCost = if (inFamily) fresh.actualFeeCost else null,
                externalOrderId = com.example.myapplication.data.local.ExternalOrderIdsCodec.derivePrimary(
                    com.example.myapplication.data.local.ExternalOrderIdsCodec.parseWithLegacyFallback(fresh.externalOrderIds, fresh.externalOrderId),
                    resolvedSoldStore
                ),
                externalOrderIds = com.example.myapplication.data.local.ExternalOrderIdsCodec.serialize(
                    com.example.myapplication.data.local.ExternalOrderIdsCodec.parseWithLegacyFallback(fresh.externalOrderIds, fresh.externalOrderId)
                ),
                updatedAt = now,
                isDirty = true
            )
            dao.updateItem(updated)
        }
    }

    /**
     * 「もう一度出品する」: 既存商品を丸ごと複製して下書き済み (DRAFT_DONE) の新規商品を作る。
     * 元商品 (売却データ含む) には一切触れない。写真はレコードを新規複製し、実ファイルは元商品と
     * 共有する (まとめ機能の写真引き継ぎと同じ方式)。同期状態は新規商品としてリセットする。
     * まとめ商品・まとめの子・ゴミ箱内・存在しない商品は複製できず null を返す。
     * 戻り値: 新規商品の ID (失敗時 null)
     */
    suspend fun duplicateItemForRelist(sourceItemId: Int): Int? {
        return withDbMutationTransaction {
            val source = dao.getItemWithPhotosById(sourceItemId) ?: return@withDbMutationTransaction null
            val src = source.item
            if (src.deletedAt != null) return@withDbMutationTransaction null
            if (src.mergedParentId != null || src.status == "MERGED") return@withDbMutationTransaction null
            if (src.mergedChildCount > 0 || src.bundleLevel > 0) return@withDbMutationTransaction null
            val now = System.currentTimeMillis()
            val newItem = ItemEntity(
                title = src.title,
                description = src.description,
                status = "DRAFT_DONE",
                price = src.price,
                soldPrice = 0,
                shippingCost = src.shippingCost,
                feeRatePercent = src.feeRatePercent,
                expenseCost = src.expenseCost,
                useCustomSettings = src.useCustomSettings,
                isShared = false,
                createdAt = now,
                updatedAt = now,
                soldAt = null,
                syncUuid = java.util.UUID.randomUUID().toString(),
                deletedAt = null,
                isDirty = true,
                // 注記9: 出品中ストア・原価・費用プリセット設定 (上記 shipping/fee/expense/
                // useCustomSettings) は引き継ぎ、売却実績系はリセットする。
                listedStores = normalizeListedStores(src.listedStores),
                soldStore = "",
                costPrice = src.costPrice.coerceAtLeast(0),
                actualFeeCost = null,
                externalOrderId = "",
                externalOrderIds = "{}"
            )
            val newId = dao.insertItem(newItem).toInt()
            val newPhotos = source.photos.sortedBy { it.displayOrder }.map { p ->
                p.copy(
                    id = 0,
                    itemId = newId,
                    isPcSynced = false,
                    syncStatus = "PENDING",
                    createdAt = now,
                    updatedAt = now
                )
            }
            if (newPhotos.isNotEmpty()) {
                dao.insertPhotos(newPhotos)
            }
            newId
        }
    }

    suspend fun markItemShared(itemId: Int) {
        withDbMutationLock {
            val itemWithPhotos = dao.getItemWithPhotosById(itemId) ?: return@withDbMutationLock
            val updated = itemWithPhotos.item.copy(isShared = true)
            dao.updateItem(updated)
        }
    }


    suspend fun mergeItems(
        mergedTitle: String,
        mergedDescription: String,
        totalSoldPrice: Int,
        newShippingCost: Int,
        newFeeRatePercent: Int,
        newExpenseCost: Int,
        childItemIds: List<Int>,
        asStatus: String = "LISTED"
    ): Long = trashAndMergeRepository.mergeItems(
        mergedTitle, mergedDescription, totalSoldPrice, newShippingCost,
        newFeeRatePercent, newExpenseCost, childItemIds, asStatus
    )

    suspend fun unmergeItem(parentId: Int) = trashAndMergeRepository.unmergeItem(parentId)
    suspend fun getMergedChildItemsWithPhotos(parentId: Int): List<ItemWithPhotos> =
        trashAndMergeRepository.getMergedChildItemsWithPhotos(parentId)
    suspend fun moveToTrash(itemWithPhotos: ItemWithPhotos) = trashAndMergeRepository.moveToTrash(itemWithPhotos)
    suspend fun deleteItem(itemWithPhotos: ItemWithPhotos) = trashAndMergeRepository.deleteItem(itemWithPhotos)

    /**
     * 写真を1枚単位で削除（残存PhotoEntityのID再採番を行わず、対象のみ削除＋未参照ファイル整理＋isDirty更新）
     */
    suspend fun deletePhotoById(photoId: Int): Boolean {
        return deletePhotosByIds(listOf(photoId)) > 0
    }

    /**
     * 複数写真を一括削除（残存PhotoEntityのID・md5Hash・isOriginalDeletedを保持したまま対象のみ削除）
     */
    suspend fun deletePhotosByIds(photoIds: List<Int>): Int {
        if (photoIds.isEmpty()) return 0
        val filesToDelete = mutableListOf<File>()
        val pendingDeletes = mutableListOf<Pair<String, String>>()

        val count = withDbMutationTransaction {
            val photos = photoIds.distinct().mapNotNull { dao.getPhotoById(it) }
            if (photos.isEmpty()) return@withDbMutationTransaction 0
            val groupedByItem = photos.groupBy { it.itemId }
            val now = System.currentTimeMillis()
            var removedTotal = 0

            for ((itemId, photoGroup) in groupedByItem) {
                val itemWithPhotos = dao.getItemWithPhotosById(itemId) ?: continue
                val removeSet = photoGroup.map { it.id }.toSet()
                val toRemove = itemWithPhotos.photos.filter { it.id in removeSet }
                if (toRemove.isEmpty()) continue
                val remaining = itemWithPhotos.photos.filter { it.id !in removeSet }

                val keptPaths = remaining.flatMap {
                    listOfNotNull(
                        it.filePath.takeIf { p -> p.isNotBlank() },
                        it.thumbnailPath?.takeIf { p -> p.isNotBlank() }
                    )
                }.toSet()
                val otherReferencedPaths = dao.getPhotosExcludingItem(itemId).flatMap {
                    listOfNotNull(
                        it.filePath.takeIf { p -> p.isNotBlank() },
                        it.thumbnailPath?.takeIf { p -> p.isNotBlank() }
                    )
                }.toSet()

                for (targetPhoto in toRemove) {
                    if (targetPhoto.filePath.isNotBlank() &&
                        !keptPaths.contains(targetPhoto.filePath) &&
                        !otherReferencedPaths.contains(targetPhoto.filePath)
                    ) {
                        filesToDelete.add(File(targetPhoto.filePath))
                    }
                    if (!targetPhoto.thumbnailPath.isNullOrBlank() &&
                        !keptPaths.contains(targetPhoto.thumbnailPath) &&
                        !otherReferencedPaths.contains(targetPhoto.thumbnailPath)
                    ) {
                        filesToDelete.add(File(targetPhoto.thumbnailPath))
                    }
                    if (targetPhoto.md5Hash.isNotBlank()) {
                        pendingDeletes.add(itemWithPhotos.item.syncUuid to targetPhoto.md5Hash)
                    }
                }

                dao.deletePhotosByIds(toRemove.map { it.id })
                if (remaining.isNotEmpty()) {
                    val reindexed = remaining.mapIndexed { idx, photo ->
                        photo.copy(displayOrder = idx, updatedAt = now)
                    }
                    dao.updatePhotos(reindexed)
                }
                dao.updateItem(itemWithPhotos.item.copy(updatedAt = now, isDirty = true))
                removedTotal += toRemove.size
            }
            removedTotal
        }

        for ((uuid, md5) in pendingDeletes) {
            recordPendingPhotoDeletion(uuid, md5)
        }
        for (f in filesToDelete) {
            try {
                if (f.exists()) f.delete()
            } catch (_: Exception) {
            }
        }
        return count
    }


    suspend fun restoreFromTrash(itemId: Int) = trashAndMergeRepository.restoreFromTrash(itemId)
    suspend fun moveItemsToTrash(itemIds: List<Int>): Int = trashAndMergeRepository.moveItemsToTrash(itemIds)
    suspend fun restoreItemsFromTrash(itemIds: List<Int>): Int = trashAndMergeRepository.restoreItemsFromTrash(itemIds)
    suspend fun permanentlyDeleteItemsFromTrash(itemIds: List<Int>): Int =
        trashAndMergeRepository.permanentlyDeleteItemsFromTrash(itemIds)
    suspend fun batchUpdateItems(itemIds: List<Int>, spec: BatchEditSpec): Int =
        trashAndMergeRepository.batchUpdateItems(itemIds, spec)
    suspend fun permanentlyDeleteItem(itemWithPhotos: ItemWithPhotos, recordTombstoneForSync: Boolean = true) =
        trashAndMergeRepository.permanentlyDeleteItem(itemWithPhotos, recordTombstoneForSync)
    suspend fun emptyTrash(): Int = trashAndMergeRepository.emptyTrash()
    suspend fun purgeExpiredTrash(retentionDays: Int = 30): Int = trashAndMergeRepository.purgeExpiredTrash(retentionDays)

    fun getPhotoStorageManager(): PhotoStorageManager = photoStorageManager
    fun getDao(): ItemDao = dao

    private fun isEmulator(): Boolean {
        return (android.os.Build.FINGERPRINT.startsWith("generic")
                || android.os.Build.FINGERPRINT.startsWith("unknown")
                || android.os.Build.MODEL.contains("google_sdk")
                || android.os.Build.MODEL.contains("Emulator")
                || android.os.Build.MODEL.contains("Android SDK built for x86")
                || android.os.Build.MANUFACTURER.contains("Genymotion")
                || (android.os.Build.BRAND.startsWith("generic") && android.os.Build.DEVICE.startsWith("generic"))
                || android.os.Build.PRODUCT.contains("sdk")
                || android.os.Build.PRODUCT.contains("google_sdk")
                || android.os.Build.PRODUCT.contains("sdk_gphone")
                || android.os.Build.HARDWARE.contains("goldfish")
                || android.os.Build.HARDWARE.contains("ranchu")
                || android.os.Build.HARDWARE.contains("vbox86"))
    }

    suspend fun seedInitialTestDataIfNeeded() {
        if (!isEmulator()) return
        val count = dao.getActiveItemsWithPhotosDirect().size
        if (count == 0) {
            val testItems = listOf(
                ItemEntity(title = "ヴィンテージ デニムジャケット", description = "美品のヴィンテージGジャンです。サイズM。", price = 8500, status = "LISTED"),
                ItemEntity(title = "レトロ スニーカー 27cm", description = "80年代風デザインの限定スニーカー。", price = 5400, status = "LISTED"),
                ItemEntity(title = "本革 レザーハンドバッグ", description = "上質な牛革を使用した高級バッグ。", price = 12800, status = "LISTED"),
                ItemEntity(title = "北欧風 チタン製マグカップ", description = "軽量でキャンプや登山に最適です。", price = 2200, status = "LISTED"),
                ItemEntity(title = "ワイヤレス ノイズキャンセリングイヤホン", description = "高音質でバッテリー長持ちモデル。", price = 7900, status = "LISTED"),
                ItemEntity(title = "ストリート系 キャップ 黒", description = "シンプルでどんな服装にも合わせやすい帽子。", price = 1800, status = "LISTED"),
                ItemEntity(title = "アンティーク 真鍮製卓上ランプ", description = "温かみのある光のインテリアランプ。", price = 4500, status = "LISTED"),
                ItemEntity(title = "ウール混 ざっくりニットセーター", description = "これからの季節にぴったりの暖かいセーター。", price = 3900, status = "LISTED"),
                ItemEntity(title = "クリア スマホショルダーポーチ", description = "お出かけに便利なクリアスマホポシェット。", price = 1500, status = "LISTED"),
                ItemEntity(title = "フレグランス オーデコロン 50ml", description = "爽やかなシトラス系の香水です。", price = 3200, status = "LISTED")
            )

            val colors = arrayOf("#4F46E5", "#059669", "#D97706", "#DC2626", "#7C3AED", "#2563EB", "#0D9488", "#CA8A04", "#475569", "#DB2777")

            for ((index, item) in testItems.withIndex()) {
                val itemId = dao.insertItem(item).toInt()
                val photoFile = File(context.filesDir, "test_seed_${itemId}.jpg")

                var success = false
                try {
                    val url = java.net.URL("https://picsum.photos/seed/item$index/300/300")
                    val connection = url.openConnection() as java.net.HttpURLConnection
                    connection.connectTimeout = 3000
                    connection.readTimeout = 3000
                    connection.inputStream.use { input ->
                        photoFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                    if (photoFile.exists() && photoFile.length() > 0) {
                        success = true
                    }
                } catch (e: Exception) {}

                if (!success) {
                    val bitmap = android.graphics.Bitmap.createBitmap(300, 300, android.graphics.Bitmap.Config.RGB_565)
                    val canvas = android.graphics.Canvas(bitmap)
                    canvas.drawColor(android.graphics.Color.parseColor(colors[index % colors.size]))
                    try {
                        photoFile.outputStream().use { out ->
                            bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
                        }
                    } catch (e: Exception) {}
                }

                val md5 = photoStorageManager.calculateMd5(photoFile)
                val settings = defaultSettings.value
                val thumbPath = photoStorageManager.createThumbnail(
                    photoFile,
                    settings.thumbnailMaxDimension,
                    settings.thumbnailQuality
                )

                val photo = com.example.myapplication.data.local.PhotoEntity(
                    itemId = itemId,
                    filePath = photoFile.absolutePath,
                    thumbnailPath = thumbPath ?: photoFile.absolutePath,
                    md5Hash = md5,
                    displayOrder = 0,
                    syncStatus = "PENDING"
                )
                dao.insertPhotos(listOf(photo))
            }
        }
    }
}
