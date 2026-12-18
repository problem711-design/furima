package com.example.myapplication.data.local

/**
 * 売上集計サマリー。
 * [totalProfit] は仕入れ原価控除後の純利益 (netProfitRaw) の合計で、赤字は
 * マイナスのまま加算する (計画書 注記1: ダッシュボード統計は未クランプ)。
 * [missingSoldAtCount] は売却系だが売却日未設定のため期間集計に入れられなかった件数
 * (計画書 注記4: soldAt ?: createdAt フォールバック撤廃に伴う警告カウント)。
 */
data class SalesSummary(
    val totalSales: Int = 0,
    val totalProfit: Int = 0,
    val listedCount: Int = 0,
    val soldCount: Int = 0,
    val totalFees: Int = 0,
    val totalShipping: Int = 0,
    val totalExpenses: Int = 0,
    val totalCostPrice: Int = 0,
    val totalGrossProfit: Int = 0,
    val totalPayoutEstimate: Int = 0,
    val missingSoldAtCount: Int = 0
)
