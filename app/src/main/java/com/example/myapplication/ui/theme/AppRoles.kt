package com.example.myapplication.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Android UI 改善 Batch A1（テーマの土台）で新設した、アプリ独自の役割定義。
 *
 * - MaterialTheme.typography の標準スロットは変更しない（標準部品や未指定テキストが
 *   一斉に変わるのを避けるため）。画面側は今後この役割定義へ明示的に移行する（Batch A4/A5）。
 * - 本バッチでは定義と供給の仕組みのみを追加し、既存画面の見た目は一切変更しない。
 * - 意味色はライト/ダークの組で定義し、Theme.kt 経由の CompositionLocal で供給する
 *   （利用側で isSystemInDarkTheme() を直接参照しない。テーマ切替やテストでの
 *   ライト/ダーク差し替えに追従させるため）。
 */

/** 文字の役割。サイズは A0 棚卸しの実測分布（11sp 補助・12〜13sp 本文が中心）に合わせた。 */
@Immutable
data class AppTextRoles(
    /** 画面・ダイアログのタイトル */
    val title: TextStyle,
    /** 読む文字の標準 */
    val body: TextStyle,
    /** 読む文字の下限（これより小さい読む文字は作らない） */
    val bodySmall: TextStyle,
    /** 補助ラベル（状態は文字ラベル併記が前提） */
    val caption: TextStyle,
    /** バッジ・チップ内の短い状態語 */
    val badge: TextStyle,
    /** 数値（桁を揃える tabular nums） */
    val metric: TextStyle,
    /** カメラ専門表示（拡大制限側。扱いはカメラバッチで最終判断） */
    val hud: TextStyle
)

val DefaultAppTextRoles = AppTextRoles(
    title = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    body = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Normal),
    caption = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Normal),
    badge = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium),
    metric = TextStyle(
        fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium,
        fontFeatureSettings = "tnum"
    ),
    // hud はカメラプレビュー重畳 UI 専用。badge と仕様は同一だが、カメラ側は一括調整できるよう
    // あえて hud で統一する（A4j レビューでの明記指示、2026-12-02）。通常画面のピルは badge を使う
    hud = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium)
)

/**
 * 意味色。写真上の色と中性色（colorScheme の役割が担う）は含めない。
 * チップ背景（ステータス / Muse ラベル）は彩度の高い背景＋白文字で両テーマとも
 * 現在の見た目が成立しているため、A1 ではライト/ダーク同値を初期値とし、
 * Batch A5 で両テーマを実測して必要なら分ける。
 */
@Immutable
data class AppSemanticColors(
    // 商品ステータスチップ背景
    val statusSold: Color,
    val statusMerged: Color,
    val statusDraft: Color,
    val statusDraftDone: Color,
    val statusShipping: Color,
    val statusListed: Color,
    val statusOther: Color,
    // Muse ラベルチップ背景（claudeLabelColor の移行先）
    val claudeError: Color,
    val claudeProcessing: Color,
    val claudeApproval: Color,
    val claudeStartWait: Color,
    val claudeWaiting: Color,
    val claudeDone: Color,
    // 同期状態（ドット色とテキスト色）
    val syncConnected: Color,
    val syncDisconnected: Color,
    val syncText: Color,
    // バッジ対（背景 / 前景）
    val badgeInfoBg: Color,
    val badgeInfoFg: Color,
    val badgeSkyBg: Color,
    val badgeSkyFg: Color,
    val badgeErrorBg: Color,
    val badgeErrorFg: Color,
    val badgeSuccessBg: Color,
    val badgeSuccessFg: Color,
    val badgeWarningBg: Color,
    val badgeWarningFg: Color,
    // 出品前チェック（重大な警告）
    val validationCriticalBg: Color,
    val validationCriticalAccent: Color,
    val validationCriticalText: Color,
    // 利益などの数値色
    val profit: Color,
    // 情報アクセント
    val accentInfo: Color
)

val LightAppSemanticColors = AppSemanticColors(
    statusSold = Color(0xFFC62828),
    statusMerged = Color(0xFF6A1B9A),
    statusDraft = Color(0xFF64748B),
    statusDraftDone = Color(0xFF0D9488),
    statusShipping = Color(0xFFD97706),
    statusListed = Color(0xFF059669),
    statusOther = Color(0xFF334155),
    claudeError = Color(0xFFE11D48),
    claudeProcessing = Color(0xFF2563EB),
    claudeApproval = Color(0xFFFBBF24),
    claudeStartWait = Color(0xFF0284C7),
    claudeWaiting = Color(0xFF64748B),
    claudeDone = Color(0xFF059669),
    syncConnected = Color(0xFF10B981),
    syncDisconnected = Color(0xFF94A3B8),
    syncText = Color(0xFF047857),
    badgeInfoBg = Color(0xFFE0E7FF),
    badgeInfoFg = Color(0xFF3730A3),
    badgeSkyBg = Color(0xFFE0F2FE),
    badgeSkyFg = Color(0xFF075985),
    badgeErrorBg = Color(0xFFFEE2E2),
    badgeErrorFg = Color(0xFFB91C1C),
    badgeSuccessBg = Color(0xFFD1FAE5),
    badgeSuccessFg = Color(0xFF065F46),
    badgeWarningBg = Color(0xFFFEF3C7),
    badgeWarningFg = Color(0xFF92400E),
    validationCriticalBg = Color(0xFFFFF7ED),
    validationCriticalAccent = Color(0xFFC2410C),
    validationCriticalText = Color(0xFF9A3412),
    profit = Color(0xFF2E7D32),
    accentInfo = Color(0xFF0284C7)
)

val DarkAppSemanticColors = AppSemanticColors(
    statusSold = Color(0xFFC62828),
    statusMerged = Color(0xFF6A1B9A),
    statusDraft = Color(0xFF64748B),
    statusDraftDone = Color(0xFF0D9488),
    statusShipping = Color(0xFFD97706),
    statusListed = Color(0xFF059669),
    statusOther = Color(0xFF334155),
    claudeError = Color(0xFFE11D48),
    claudeProcessing = Color(0xFF2563EB),
    claudeApproval = Color(0xFFFBBF24),
    claudeStartWait = Color(0xFF0284C7),
    claudeWaiting = Color(0xFF64748B),
    claudeDone = Color(0xFF059669),
    syncConnected = Color(0xFF10B981),
    syncDisconnected = Color(0xFF94A3B8),
    syncText = Color(0xFF34D399),
    badgeInfoBg = Color(0xFF312E81),
    badgeInfoFg = Color(0xFFC7D2FE),
    badgeSkyBg = Color(0xFF0C4A6E),
    badgeSkyFg = Color(0xFFBAE6FD),
    badgeErrorBg = Color(0xFF7F1D1D),
    badgeErrorFg = Color(0xFFFECACA),
    badgeSuccessBg = Color(0xFF064E3B),
    badgeSuccessFg = Color(0xFFA7F3D0),
    badgeWarningBg = Color(0xFF78350F),
    badgeWarningFg = Color(0xFFFDE68A),
    validationCriticalBg = Color(0xFF431407),
    validationCriticalAccent = Color(0xFFFB923C),
    validationCriticalText = Color(0xFFFDBA74),
    profit = Color(0xFF81C784),
    accentInfo = Color(0xFF38BDF8)
)

val LocalAppSemanticColors = staticCompositionLocalOf { LightAppSemanticColors }
val LocalAppTextRoles = staticCompositionLocalOf { DefaultAppTextRoles }

/** 画面側からの役割定義へのアクセス口。 */
object FurimaTheme {
    val semanticColors: AppSemanticColors
        @Composable
        @ReadOnlyComposable
        get() = LocalAppSemanticColors.current

    val textRoles: AppTextRoles
        @Composable
        @ReadOnlyComposable
        get() = LocalAppTextRoles.current
}
