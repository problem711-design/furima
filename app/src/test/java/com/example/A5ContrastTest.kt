package com.example

import androidx.compose.ui.graphics.Color
import com.example.myapplication.ui.theme.AppSemanticColors
import com.example.myapplication.ui.theme.DarkAppSemanticColors
import com.example.myapplication.ui.theme.LightAppSemanticColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/**
 * Batch A5（色＋仕上げ）のコントラスト実測を固定するテスト:
 * A1 の意味色のうち「背景＋前景」のペア（バッジ対・出品前チェック）について、
 * ライト/ダーク両テーマで WCAG の相対輝度比 4.5:1 以上であることを担保する。
 *
 * ステータス/Muse ラベルのチップ背景（白文字）は両テーマ同値の飽和色で、
 * 実測では一部 3.2〜4.1:1 にとどまる。既存のラベル色体系（共有導出で固定）であり、
 * 色そのものの変更は見た目の同一性に関わるため本テストの対象外とし、
 * 実測値は PROGRESS.md の A5 記録に残す。
 */
class A5ContrastTest {

    private fun luminance(color: Color): Double {
        fun channel(v: Float): Double {
            val s = v.toDouble()
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    }

    private fun contrastRatio(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private fun assertPair(theme: String, name: String, bg: Color, fg: Color) {
        // 輝度計算は不透明色を前提とする。半透明色が混ざると下地との合成なしに
        // 意図しない値で通る/落ちるため、前提を明示的に検証する（レビュー第 1 回の指摘）
        assertEquals(1f, bg.alpha, 0f)
        assertEquals(1f, fg.alpha, 0f)
        val ratio = contrastRatio(bg, fg)
        assertTrue("$theme/$name のコントラスト比 $ratio が 4.5 未満です", ratio >= 4.5)
    }

    private fun checkAll(colors: AppSemanticColors, theme: String) {
        assertPair(theme, "badgeInfo", colors.badgeInfoBg, colors.badgeInfoFg)
        assertPair(theme, "badgeSky", colors.badgeSkyBg, colors.badgeSkyFg)
        assertPair(theme, "badgeError", colors.badgeErrorBg, colors.badgeErrorFg)
        assertPair(theme, "badgeSuccess", colors.badgeSuccessBg, colors.badgeSuccessFg)
        assertPair(theme, "badgeWarning", colors.badgeWarningBg, colors.badgeWarningFg)
        assertPair(theme, "validationAccent", colors.validationCriticalBg, colors.validationCriticalAccent)
        assertPair(theme, "validationText", colors.validationCriticalBg, colors.validationCriticalText)
    }

    @Test
    fun `light semantic pairs meet 4_5 contrast`() {
        checkAll(LightAppSemanticColors, "light")
    }

    @Test
    fun `dark semantic pairs meet 4_5 contrast`() {
        checkAll(DarkAppSemanticColors, "dark")
    }
}
