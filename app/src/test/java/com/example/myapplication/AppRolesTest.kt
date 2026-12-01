package com.example.myapplication

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import com.example.myapplication.ui.theme.DarkAppSemanticColors
import com.example.myapplication.ui.theme.DefaultAppTextRoles
import com.example.myapplication.ui.theme.LightAppSemanticColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * Batch A1: 役割定義の形を固定するテスト。
 * 値そのものの妥当性（コントラスト等）は Batch A5 で両テーマ実測する。
 */
class AppRolesTest {

    @Test
    fun textRoles_followPlannedFloors() {
        val roles = DefaultAppTextRoles
        // 読む文字の下限は 12sp、補助・バッジは 11sp（計画 §9 の叩き台）
        assertEquals(12.sp, roles.bodySmall.fontSize)
        assertEquals(11.sp, roles.caption.fontSize)
        assertEquals(11.sp, roles.badge.fontSize)
        // 数値は桁揃え（tabular nums）を有効にする
        assertEquals("tnum", roles.metric.fontFeatureSettings)
    }

    @Test
    fun semanticColors_badgePairsDifferBetweenLightAndDark() {
        val light = LightAppSemanticColors
        val dark = DarkAppSemanticColors
        // 淡色バッジ対はダークでそのまま使うと読めないため、組で定義されていること
        assertNotEquals(light.badgeInfoBg, dark.badgeInfoBg)
        assertNotEquals(light.badgeInfoFg, dark.badgeInfoFg)
        assertNotEquals(light.badgeErrorBg, dark.badgeErrorBg)
        assertNotEquals(light.badgeSuccessFg, dark.badgeSuccessFg)
        assertNotEquals(light.badgeWarningBg, dark.badgeWarningBg)
        assertNotEquals(light.validationCriticalBg, dark.validationCriticalBg)
        assertNotEquals(light.validationCriticalAccent, dark.validationCriticalAccent)
    }

    @Test
    fun semanticColors_chipBackgroundsStartEqualAcrossThemes() {
        val light = LightAppSemanticColors
        val dark = DarkAppSemanticColors
        // チップ背景は A1 では両テーマ同値を初期値とする（A5 で実測して必要なら分ける）
        assertEquals(light.statusSold, dark.statusSold)
        assertEquals(light.statusListed, dark.statusListed)
        assertEquals(light.claudeError, dark.claudeError)
        assertEquals(light.claudeDone, dark.claudeDone)
    }

    @Test
    fun semanticColors_mirrorCurrentAppValues() {
        val light = LightAppSemanticColors
        // 移行前の各所の直書き値と一致していること（A4/A5 の移行で見た目が変わらない前提）。
        // Color 同士で比較する（Color.value の下位 32bit は色空間 ID 等で ARGB ではないため
        // value.toLong() and 0xFFFFFFFF では常に 0 になる）。
        assertEquals(Color(0xFFC62828), light.statusSold)
        assertEquals(Color(0xFF6A1B9A), light.statusMerged)
        assertEquals(Color(0xFF64748B), light.statusDraft)
        assertEquals(Color(0xFF0D9488), light.statusDraftDone)
        assertEquals(Color(0xFFD97706), light.statusShipping)
        assertEquals(Color(0xFF059669), light.statusListed)
        assertEquals(Color(0xFF334155), light.statusOther)
        assertEquals(Color(0xFFE11D48), light.claudeError)
        assertEquals(Color(0xFF2563EB), light.claudeProcessing)
        assertEquals(Color(0xFFFBBF24), light.claudeApproval)
        assertEquals(Color(0xFF0284C7), light.claudeStartWait)
        assertEquals(Color(0xFF64748B), light.claudeWaiting)
        assertEquals(Color(0xFF059669), light.claudeDone)
        assertEquals(Color(0xFF10B981), light.syncConnected)
        assertEquals(Color(0xFF94A3B8), light.syncDisconnected)
        assertEquals(Color(0xFF047857), light.syncText)
        assertEquals(Color(0xFFE0E7FF), light.badgeInfoBg)
        assertEquals(Color(0xFF3730A3), light.badgeInfoFg)
        assertEquals(Color(0xFFE0F2FE), light.badgeSkyBg)
        assertEquals(Color(0xFF075985), light.badgeSkyFg)
        assertEquals(Color(0xFFFEE2E2), light.badgeErrorBg)
        assertEquals(Color(0xFFB91C1C), light.badgeErrorFg)
        assertEquals(Color(0xFFD1FAE5), light.badgeSuccessBg)
        assertEquals(Color(0xFF065F46), light.badgeSuccessFg)
        assertEquals(Color(0xFFFEF3C7), light.badgeWarningBg)
        assertEquals(Color(0xFF92400E), light.badgeWarningFg)
        assertEquals(Color(0xFFFFF7ED), light.validationCriticalBg)
        assertEquals(Color(0xFFC2410C), light.validationCriticalAccent)
        assertEquals(Color(0xFF9A3412), light.validationCriticalText)
        assertEquals(Color(0xFF2E7D32), light.profit)
        assertEquals(Color(0xFF0284C7), light.accentInfo)
    }
}
