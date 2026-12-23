package com.ace.keyring

import android.graphics.Color as AColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily

object C {
    val Bg = Color(0xFF050B18)
    val Bg2 = Color(0xFF081226)
    val Card = Color(0xFF0C1B35)
    val Card2 = Color(0xFF10243F)
    val Border = Color(0xFF1F3B60)
    val Emerald = Color(0xFF10B981)
    val Mint = Color(0xFF34D399)
    val Gold = Color(0xFFF4C95D)
    val Text = Color(0xFFEAF4FF)
    val Muted = Color(0xFF8CA3BF)
    val Dim = Color(0xFF4B6584)
    val Danger = Color(0xFFEF4444)
    val Orange = Color(0xFFF97316)
    val Blue = Color(0xFF3B82F6)
    val Cyan = Color(0xFF22D3EE)
    val Violet = Color(0xFFA78BFA)
    val Pink = Color(0xFFEC4899)
    val Lime = Color(0xFF84CC16)
    val Ink = Color(0xFF04130C)
    val Serif = FontFamily.Serif
    val AppColors = listOf(Emerald, Gold, Blue, Cyan, Violet, Orange, Pink, Lime)

    fun byIdx(i: Int): Color = AppColors[((i % AppColors.size) + AppColors.size) % AppColors.size]

    fun hex(h: String): Color = try {
        Color(AColor.parseColor(h))
    } catch (_: Throwable) {
        Emerald
    }
}
