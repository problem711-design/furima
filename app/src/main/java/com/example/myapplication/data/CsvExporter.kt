package com.example.myapplication.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.myapplication.data.local.DefaultSettings
import com.example.myapplication.data.local.ItemWithPhotos
import com.example.myapplication.data.local.isSoldFamilyStatus
import com.example.myapplication.data.local.mergedChildStatusLabelOf
import com.example.myapplication.data.local.statusLabelOf
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CsvExporter {

    fun generateCsvContent(
        itemsWithPhotos: List<ItemWithPhotos>,
        defaultSettings: DefaultSettings
    ): String {
        val sb = StringBuilder()
        // UTF-8 BOM for Microsoft Excel compatibility
        sb.append('\uFEFF')

        // Header
        sb.append("ID,商品名,商品説明,ステータス,出品価格(円),実売却価格(円),手数料率(%),販売手数料(円),送料(円),梱包経費(円),想定/確定利益(円),写真枚数,同期ステータス,出品日,最終更新日,売却日,写真ハッシュ一覧,まとめ同梱内訳\n")

        val dateFormat = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.JAPAN)

        val statusByIdForCsv = itemsWithPhotos.associate { it.item.id to it.item.status }
        for (itemWithPhotos in itemsWithPhotos) {
            val item = itemWithPhotos.item
            val photos = itemWithPhotos.photos

            val statusText = when (item.status) {
                "MERGED" -> mergedChildStatusLabelOf(
                    item.mergedParentId?.let { statusByIdForCsv[it] } ?: "LISTED"
                )
                else -> statusLabelOf(item.status)
            }

            val syncedCount = photos.count { it.isPcSynced || it.syncStatus == "SYNCED" || it.isOriginalDeleted }
            val syncStatusText = when {
                photos.isNotEmpty() && syncedCount == photos.size ->
                    if (photos.any { it.isOriginalDeleted }) "サムネイル化済" else "PC同期済"
                syncedCount > 0 -> "一部同期"
                else -> "未送信"
            }

            val feePercent = item.getEffectiveFeeRatePercent(defaultSettings)
            val shipping = item.getEffectiveShippingCost(defaultSettings)
            val expense = item.getEffectiveExpenseCost(defaultSettings)
            val basePrice = if (isSoldFamilyStatus(item.status) && item.soldPrice > 0) item.soldPrice else item.price
            val fee = (basePrice * feePercent) / 100
            val profit = item.getCalculatedProfit(defaultSettings)

            val safeTitle = "\"" + item.title.replace("\"", "\"\"") + "\""
            val safeDescription = "\"" + item.description.replace("\"", "\"\"") + "\""
            val createdStr = dateFormat.format(Date(item.createdAt))
            val updatedStr = dateFormat.format(Date(item.updatedAt))
            val soldStr = item.soldAt?.let { dateFormat.format(Date(it)) } ?: ""
            val hashesStr = "\"" + photos.mapNotNull { it.md5Hash.takeIf { h -> h.isNotBlank() } }.joinToString(";") + "\""
            val mergedStr = "\"" + item.mergedChildTitles.replace("\"", "\"\"") + "\""

            sb.append("${item.id},$safeTitle,$safeDescription,$statusText,${item.price},${item.soldPrice},$feePercent,$fee,$shipping,$expense,$profit,${photos.size},$syncStatusText,$createdStr,$updatedStr,$soldStr,$hashesStr,$mergedStr\n")
        }

        return sb.toString()
    }

    /**
     * Phase 2 (Step 2-2): 確定申告向け売上台帳 CSV (17列)。
     * 既存の管理用 CSV [generateCsvContent] (18列契約) とは別関数で、そちらは変更しない。
     * UTF-8 BOM + CRLF + RFC4180 エスケープ。ゴミ箱とまとめ子は除外し、
     * SOLD (includeShipping 時は SHIPPING も) のみを soldAt 昇順 (未設定は末尾) で出す。
     * 金額は未クランプ raw 値 (赤字はマイナスのまま: 計画書 注記1)。
     * ストア・外部ID・売却日が未設定でもエラーにせず、摘要メモで要確認箇所を知らせる (注記8)。
     */
    fun generateTaxCsvContent(
        itemsWithPhotos: List<ItemWithPhotos>,
        defaultSettings: DefaultSettings,
        includeShipping: Boolean
    ): String {
        val dateFormat = SimpleDateFormat("yyyy/MM/dd", Locale.JAPAN)

        fun escape(field: String): String =
            if (field.any { it == ',' || it == '"' || it == '\r' || it == '\n' }) {
                "\"" + field.replace("\"", "\"\"") + "\""
            } else {
                field
            }

        val targets = itemsWithPhotos
            .filter { itemWithPhotos ->
                val item = itemWithPhotos.item
                item.deletedAt == null &&
                    item.status != "MERGED" &&
                    (item.mergedParentId ?: 0) <= 0 &&
                    (item.status == "SOLD" || (includeShipping && item.status == "SHIPPING"))
            }
            .sortedWith(
                compareBy<ItemWithPhotos> { (it.item.soldAt ?: 0L) <= 0L }
                    .thenBy { it.item.soldAt ?: Long.MAX_VALUE }
                    .thenBy { it.item.id }
            )

        val sb = StringBuilder()
        // UTF-8 BOM for Microsoft Excel compatibility
        sb.append('\uFEFF')
        sb.append(
            "売却日,出品日,管理ID,同期UUID,外部商品ID,販売ストア,品名,ステータス," +
                "売上金額(税込),販売手数料,送料,振込対象額目安,梱包・資材経費,仕入れ原価," +
                "差引純利益,手数料計上区分,摘要・要確認メモ\r\n"
        )

        for (itemWithPhotos in targets) {
            val item = itemWithPhotos.item
            val soldAt = item.soldAt
            val soldDateText = if (soldAt != null && soldAt > 0L) dateFormat.format(Date(soldAt)) else "未設定"
            val createdDateText = if (item.createdAt > 0L) dateFormat.format(Date(item.createdAt)) else "未設定"
            val storeText = if (item.soldStore.isBlank()) {
                "未設定"
            } else {
                defaultSettings.resolveStoreName(item.soldStore).ifBlank { "未設定" }
            }
            val basePrice = if (isSoldFamilyStatus(item.status) && item.soldPrice > 0) item.soldPrice else item.price
            val fee = item.getEffectiveFeeCost(defaultSettings)
            val shipping = item.getEffectiveShippingCost(defaultSettings)
            val expense = item.getEffectiveExpenseCost(defaultSettings)
            val payoutEstimate = item.getPayoutEstimateRaw(defaultSettings)
            val netProfit = item.getNetProfitRaw(defaultSettings)
            val feeCategory = if (item.actualFeeCost != null) {
                "実績固定"
            } else {
                "料率(${item.getEffectiveFeeRatePercent(defaultSettings)}%)"
            }

            val memoParts = mutableListOf<String>()
            if (soldAt == null || soldAt <= 0L) memoParts.add("売却日未設定")
            if (item.soldPrice <= 0) memoParts.add("実売却額未入力(出品額流用)")
            if (item.soldStore.isBlank()) memoParts.add("販売ストア未設定")
            if (item.mergedChildTitles.isNotBlank()) {
                memoParts.add("まとめ同梱: ${item.mergedChildTitles}")
            } else if (item.mergedChildCount > 0) {
                memoParts.add("まとめ同梱: ${item.mergedChildCount}点")
            }

            val columns = listOf(
                soldDateText,
                createdDateText,
                item.id.toString(),
                escape(item.syncUuid),
                escape(item.primaryExternalOrderId()),
                escape(storeText),
                escape(item.title),
                escape(statusLabelOf(item.status)),
                basePrice.toString(),
                fee.toString(),
                shipping.toString(),
                payoutEstimate.toString(),
                expense.toString(),
                item.costPrice.toString(),
                netProfit.toString(),
                escape(feeCategory),
                escape(memoParts.joinToString("; "))
            )
            sb.append(columns.joinToString(","))
            sb.append("\r\n")
        }

        return sb.toString()
    }

    /**
     * CSVを端末の共有フォルダ（Downloads/FleaMarket）へ保存し、
     * 外部アプリ（Excel, スプレッドシート, ドライブ等）で開く／共有できるIntentを生成する
     */
    fun exportAndShareCsv(
        context: Context,
        itemsWithPhotos: List<ItemWithPhotos>,
        defaultSettings: DefaultSettings
    ): Intent? = exportAndShare(
        context = context,
        csvData = generateCsvContent(itemsWithPhotos, defaultSettings),
        fileNamePrefix = "flea_market_sales",
        subjectPrefix = "フリマ売上・商品データ"
    )

    /** Phase 2: 確定申告用売上CSVを保存・共有する Intent を生成する。 */
    fun exportAndShareTaxCsv(
        context: Context,
        itemsWithPhotos: List<ItemWithPhotos>,
        defaultSettings: DefaultSettings,
        includeShipping: Boolean
    ): Intent? = exportAndShare(
        context = context,
        csvData = generateTaxCsvContent(itemsWithPhotos, defaultSettings, includeShipping),
        fileNamePrefix = "flea_market_tax_sales",
        subjectPrefix = "確定申告用売上データ"
    )

    private fun exportAndShare(
        context: Context,
        csvData: String,
        fileNamePrefix: String,
        subjectPrefix: String
    ): Intent? {
        try {
            val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
            val fileName = "${fileNamePrefix}_$timeStamp.csv"

            // 1. ファイルプロバイダ用のキャッシュファイル作成
            val cacheDir = File(context.cacheDir, "exports")
            if (!cacheDir.exists()) cacheDir.mkdirs()
            val exportFile = File(cacheDir, fileName)
            FileOutputStream(exportFile).use { it.write(csvData.toByteArray(Charsets.UTF_8)) }

            // 2. 端末のダウンロード共有フォルダにも保存（外部ファイルマネージャーやPCからいつでも取り出し可能）
            saveToPublicDownloads(context, fileName, csvData)

            // 3. 共有Intent作成
            val authority = "${context.packageName}.fileprovider"
            val fileUri = FileProvider.getUriForFile(context, authority, exportFile)

            return Intent(Intent.ACTION_SEND).apply {
                type = "text/comma-separated-values"
                putExtra(Intent.EXTRA_SUBJECT, "$subjectPrefix ($fileName)")
                putExtra(Intent.EXTRA_STREAM, fileUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            return null
        }
    }

    private fun saveToPublicDownloads(context: Context, fileName: String, csvContent: String) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "text/csv")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/FleaMarket")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(csvContent.toByteArray(Charsets.UTF_8))
                    }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    context.contentResolver.update(uri, values, null, null)
                }
            } else {
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val targetDir = File(downloadsDir, "FleaMarket").apply { mkdirs() }
                val targetFile = File(targetDir, fileName)
                FileOutputStream(targetFile).use { it.write(csvContent.toByteArray(Charsets.UTF_8)) }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
