package com.dayvbrowser.app.ui

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

data class DayPalette(
    val isDark: Boolean,
    val bgBrush: Brush,
    val bg: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val border: Color,
    val gold: Color,
    val goldSoft: Color,
    val goldDeep: Color,
    val onGold: Color,
    val ink: Color,
    val muted: Color,
    val success: Color,
    val danger: Color,
    val shieldPurple: Color
)

object DayTheme {
    // Default: Royal Gold Dark ("Great Love Sovereign" aesthetic)
    val RoyalDark = DayPalette(
        isDark = true,
        bgBrush = Brush.verticalGradient(
            listOf(Color(0xFF0A0C12), Color(0xFF101420), Color(0xFF0B0D14))
        ),
        bg = Color(0xFF0B0D14),
        surface = Color(0xFF141826),
        surfaceElevated = Color(0xFF1B2033),
        border = Color(0x40F5C563),
        gold = Color(0xFFF5C563),
        goldSoft = Color(0x28F5C563),
        goldDeep = Color(0xFFD4AF37),
        onGold = Color(0xFF1A1200),
        ink = Color(0xFFF7F3E9),
        muted = Color(0xFF9EA0AC),
        success = Color(0xFF34D399),
        danger = Color(0xFFF87171),
        shieldPurple = Color(0xFFC084FC)
    )

    // Champagne Parchment Light
    val SovereignLight = DayPalette(
        isDark = false,
        bgBrush = Brush.verticalGradient(
            listOf(Color(0xFFFCF8EE), Color(0xFFF7F1E1), Color(0xFFFDFBF5))
        ),
        bg = Color(0xFFFAF6EC),
        surface = Color(0xFFFFFFFF),
        surfaceElevated = Color(0xFFF4ECDA),
        border = Color(0x45B8860B),
        gold = Color(0xFFB8860B),
        goldSoft = Color(0x20B8860B),
        goldDeep = Color(0xFF8C6200),
        onGold = Color.White,
        ink = Color(0xFF1E1910),
        muted = Color(0xFF706552),
        success = Color(0xFF059669),
        danger = Color(0xFFDC2626),
        shieldPurple = Color(0xFF7C3AED)
    )

    fun colorScheme(dark: Boolean) = if (dark) {
        darkColorScheme(
            primary = RoyalDark.gold,
            onPrimary = RoyalDark.onGold,
            background = RoyalDark.bg,
            onBackground = RoyalDark.ink,
            surface = RoyalDark.surface,
            onSurface = RoyalDark.ink
        )
    } else {
        lightColorScheme(
            primary = SovereignLight.gold,
            onPrimary = SovereignLight.onGold,
            background = SovereignLight.bg,
            onBackground = SovereignLight.ink,
            surface = SovereignLight.surface,
            onSurface = SovereignLight.ink
        )
    }
}
