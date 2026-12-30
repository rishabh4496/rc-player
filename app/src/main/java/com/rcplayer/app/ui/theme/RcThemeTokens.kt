package com.rcplayer.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.rcplayer.app.core.contracts.DefaultPulsePalette
import com.rcplayer.app.core.contracts.RcPalette
import com.rcplayer.app.core.model.RcThemeId

fun paletteFor(themeId: RcThemeId): RcPalette = when (themeId) {
    RcThemeId.PULSE -> DefaultPulsePalette
    RcThemeId.AURORA -> DefaultPulsePalette.copy(
        id = themeId, label = themeId.displayName,
        canvasStart = Color(0xFF121024), canvasEnd = Color(0xFF0A0917),
        card = Color(0xFF16142B), cardElevated = Color(0xFF211E3B),
        border = Color(0xFF393457), secondaryAccent = Color(0xFF78CAFF),
        accent = Color(0xFFA99AFF), onAccent = Color(0xFF0B071C),
    )
    RcThemeId.EMBER -> DefaultPulsePalette.copy(
        id = themeId, label = themeId.displayName,
        canvasStart = Color(0xFF1C150E), canvasEnd = Color(0xFF120D08),
        card = Color(0xFF201810), cardElevated = Color(0xFF302319),
        border = Color(0xFF493727), secondaryAccent = Color(0xFFFF927A),
        accent = Color(0xFFEFB96B), onAccent = Color(0xFF1B1206),
    )
    RcThemeId.OLED_BLACK -> DefaultPulsePalette.copy(
        id = themeId, label = themeId.displayName,
        canvasStart = Color.Black, canvasEnd = Color.Black,
        card = Color(0xFF090C12), cardElevated = Color(0xFF10151D),
        border = Color(0xFF222C38),
        accent = Color(0xFF00E5FF), onAccent = Color(0xFF001318),
    )
    RcThemeId.GLACIER -> DefaultPulsePalette.copy(
        id = themeId, label = themeId.displayName,
        canvasStart = Color(0xFF0E1826), canvasEnd = Color(0xFF08101B),
        card = Color(0xFF121E2E), cardElevated = Color(0xFF19293E),
        border = Color(0xFF29405B), secondaryAccent = Color(0xFF5AE2D1),
        accent = Color(0xFF63B3FF), onAccent = Color(0xFF051424),
    )
    RcThemeId.MATERIAL_YOU -> DefaultPulsePalette.copy(
        id = themeId, label = themeId.displayName,
        accent = Color(0xFF8BE9FD), secondaryAccent = Color(0xFFB39DFF),
    )
}

fun paletteFromDynamicScheme(scheme: ColorScheme): RcPalette {
    val accent = scheme.primary
    val onAccent = when {
        contrastRatio(scheme.onPrimary, accent) >= 4.5f -> scheme.onPrimary
        contrastRatio(Color.Black, accent) >= contrastRatio(Color.White, accent) -> Color.Black
        else -> Color.White
    }
    val secondaryAccent = if (scheme.tertiary != Color.Unspecified) scheme.tertiary else scheme.secondary
    return DefaultPulsePalette.copy(
        id = RcThemeId.MATERIAL_YOU,
        label = RcThemeId.MATERIAL_YOU.displayName,
        canvasStart = ensureDarkSurface(scheme.surfaceContainerLow, DefaultPulsePalette.canvasStart),
        canvasEnd = ensureDarkSurface(scheme.background, DefaultPulsePalette.canvasEnd),
        card = ensureDarkSurface(scheme.surfaceContainer, DefaultPulsePalette.card),
        cardElevated = ensureDarkSurface(scheme.surfaceContainerHigh, DefaultPulsePalette.cardElevated),
        border = scheme.outlineVariant,
        accent = accent,
        onAccent = onAccent,
        secondaryAccent = secondaryAccent,
        textPrimary = scheme.onSurface,
        textMuted = scheme.onSurfaceVariant,
        error = scheme.error,
    )
}

private fun ensureDarkSurface(color: Color, fallback: Color): Color =
    if (color != Color.Unspecified && color.luminance() < 0.1f) color else fallback

fun contrastRatio(fg: Color, bg: Color): Float {
    val a = fg.luminance()
    val b = bg.luminance()
    return (maxOf(a, b) + .05f) / (minOf(a, b) + .05f)
}
