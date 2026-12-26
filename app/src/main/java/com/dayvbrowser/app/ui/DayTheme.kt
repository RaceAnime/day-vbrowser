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
    val gold: Color,        // Primary accent: Electric Cyan / Ocean Cyan
    val goldSoft: Color,    // Soft translucent accent tint
    val goldDeep: Color,    // Deep secondary accent: Emerald Teal / Deep Sky
    val onGold: Color,
    val ink: Color,
    val muted: Color,
    val success: Color,
    val danger: Color,
    val shieldPurple: Color
)

object DayTheme {
    // Default: Obsidian Cyber Cyan ("Day VBrowser" distinct identity)
    val RoyalDark = DayPalette(
        isDark = true,
        bgBrush = Brush.verticalGradient(
            listOf(Color(0xFF050A14), Color(0xFF0A1628), Color(0xFF060D19))
        ),
        bg = Color(0xFF060D19),
        surface = Color(0xFF0D192B),
        surfaceElevated = Color(0xFF132238),
        border = Color(0x3D22D3EE),
        gold = Color(0xFF22D3EE),
        goldSoft = Color(0x2422D3EE),
        goldDeep = Color(0xFF10B981),
        onGold = Color(0xFF03151F),
        ink = Color(0xFFF1F5F9),
        muted = Color(0xFF94A3B8),
        success = Color(0xFF10B981),
        danger = Color(0xFFFB7185),
        shieldPurple = Color(0xFFA78BFA)
    )

    // Light toggle: Arctic Frost Cyan
    val SovereignLight = DayPalette(
        isDark = false,
        bgBrush = Brush.verticalGradient(
            listOf(Color(0xFFF0F9FF), Color(0xFFE6F4FE), Color(0xFFF8FCFF))
        ),
        bg = Color(0xFFF0F9FF),
        surface = Color(0xFFFFFFFF),
        surfaceElevated = Color(0xFFE2F1FC),
        border = Color(0x3B0284C7),
        gold = Color(0xFF0284C7),
        goldSoft = Color(0x1D0284C7),
        goldDeep = Color(0xFF059669),
        onGold = Color.White,
        ink = Color(0xFF0F172A),
        muted = Color(0xFF475569),
        success = Color(0xFF059669),
        danger = Color(0xFFE11D48),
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
