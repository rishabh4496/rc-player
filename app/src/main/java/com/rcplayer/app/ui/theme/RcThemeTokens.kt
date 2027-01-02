package com.rcplayer.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.rcplayer.app.core.contracts.DefaultPulsePalette
import com.rcplayer.app.core.contracts.RcPalette
import com.rcplayer.app.core.model.RcThemeId

fun paletteFor(themeId: RcThemeId): RcPalette = when (themeId) {
    RcThemeId.PULSE -> DefaultPulsePalette.copy(
        border = Color(0xFF405675),
        textMuted = Color(0xFFA2B4CC),
    )
    RcThemeId.AURORA -> DefaultPulsePalette.copy(
        id = themeId,
        label = themeId.displayName,
        canvasStart = Color(0xFF121024),
        canvasEnd = Color(0xFF0A0917),
        card = Color(0xFF16142B),
        cardElevated = Color(0xFF211E3B),
        border = Color(0xFF534C7D),
        secondaryAccent = Color(0xFF78CAFF),
        accent = Color(0xFFA99AFF),
        onAccent = Color(0xFF0B071C),
        textPrimary = Color(0xFFF2F0FF),
        textMuted = Color(0xFFAEA8CC),
    )
    RcThemeId.EMBER -> DefaultPulsePalette.copy(
        id = themeId,
        label = themeId.displayName,
        canvasStart = Color(0xFF1C150E),
        canvasEnd = Color(0xFF120D08),
        card = Color(0xFF201810),
        cardElevated = Color(0xFF302319),
        border = Color(0xFF66503D),
        secondaryAccent = Color(0xFFFF927A),
        accent = Color(0xFFEFB96B),
        onAccent = Color(0xFF1B1206),
        textPrimary = Color(0xFFFFF5EB),
        textMuted = Color(0xFFC2B09E),
    )
    RcThemeId.OLED_BLACK -> DefaultPulsePalette.copy(
        id = themeId,
        label = themeId.displayName,
        canvasStart = Color.Black,
        canvasEnd = Color.Black,
        card = Color(0xFF0D0F14),
        cardElevated = Color(0xFF161A22),
        border = Color(0xFF54627D),
        accent = Color(0xFF3EE8E0),
        onAccent = Color(0xFF001417),
        secondaryAccent = Color(0xFFF5B841),
        textPrimary = Color(0xFFF5F7FA),
        textMuted = Color(0xFFA6B5C9),
    )
    RcThemeId.GLACIER -> DefaultPulsePalette.copy(
        id = themeId,
        label = themeId.displayName,
        canvasStart = Color(0xFF0E1826),
        canvasEnd = Color(0xFF08101B),
        card = Color(0xFF121E2E),
        cardElevated = Color(0xFF19293E),
        border = Color(0xFF425D7D),
        secondaryAccent = Color(0xFF5AE2D1),
        accent = Color(0xFF63B3FF),
        onAccent = Color(0xFF051424),
        textPrimary = Color(0xFFF0F7FF),
        textMuted = Color(0xFFA3B8D1),
    )
    RcThemeId.MATERIAL_YOU -> DefaultPulsePalette.copy(
        id = themeId,
        label = themeId.displayName,
        border = Color(0xFF405675),
        textMuted = Color(0xFFA2B4CC),
        accent = Color(0xFF8BE9FD),
        secondaryAccent = Color(0xFFB39DFF),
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
    val card = ensureDarkSurface(scheme.surfaceContainer, DefaultPulsePalette.card)
    val cardElevated = ensureDarkSurface(scheme.surfaceContainerHigh, DefaultPulsePalette.cardElevated)
    val textPrimary = ensureTextContrast(scheme.onSurface, card, cardElevated, fallback = Color(0xFFF5F7FA))
    val textMuted = ensureTextContrast(scheme.onSurfaceVariant, card, cardElevated, fallback = Color(0xFFA6B5C9))
    return DefaultPulsePalette.copy(
        id = RcThemeId.MATERIAL_YOU,
        label = RcThemeId.MATERIAL_YOU.displayName,
        canvasStart = ensureDarkSurface(scheme.surfaceContainerLow, DefaultPulsePalette.canvasStart),
        canvasEnd = ensureDarkSurface(scheme.background, DefaultPulsePalette.canvasEnd),
        card = card,
        cardElevated = cardElevated,
        border = scheme.outlineVariant,
        accent = accent,
        onAccent = onAccent,
        secondaryAccent = secondaryAccent,
        textPrimary = textPrimary,
        textMuted = textMuted,
        error = scheme.error,
    )
}

/**
 * Returns a border color calibrated to at least [minContrast] (WCAG 3.0:1 non-text AA by default)
 * against both [RcPalette.card] and [RcPalette.cardElevated] for outlined interactive controls.
 */
fun interactiveBorderColor(palette: RcPalette, minContrast: Float = 3.0f): Color {
    val current = palette.border
    if (contrastRatio(current, palette.card) >= minContrast &&
        contrastRatio(current, palette.cardElevated) >= minContrast
    ) {
        return current
    }
    val target = if (
        contrastRatio(palette.textPrimary, palette.card) >= minContrast &&
        contrastRatio(palette.textPrimary, palette.cardElevated) >= minContrast
    ) {
        palette.textPrimary
    } else {
        Color.White
    }
    var low = 0f
    var high = 1f
    var best = target
    repeat(12) {
        val mid = (low + high) * 0.5f
        val candidate = lerp(current, target, mid)
        val passes = contrastRatio(candidate, palette.card) >= minContrast &&
            contrastRatio(candidate, palette.cardElevated) >= minContrast
        if (passes) {
            best = candidate
            high = mid
        } else {
            low = mid
        }
    }
    return best
}

/**
 * Error text is drawn on raised cards and selected rows as well as the canvas, so the red is lifted
 * toward white until it reaches [minContrast] (WCAG AA for normal text) on every one of those surfaces.
 */
fun RcPalette.withReadableErrorText(minContrast: Float = 4.5f): RcPalette {
    val surfaces = listOf(canvasStart, canvasEnd, card, cardElevated)
    fun readable(color: Color) = surfaces.all { contrastRatio(color, it) >= minContrast }
    if (readable(error)) return this
    var low = 0f
    var high = 1f
    var best = Color.White
    repeat(12) {
        val mid = (low + high) * 0.5f
        val candidate = lerp(error, Color.White, mid)
        if (readable(candidate)) {
            best = candidate
            high = mid
        } else {
            low = mid
        }
    }
    return copy(error = best)
}

private fun ensureDarkSurface(color: Color, fallback: Color): Color =
    if (color != Color.Unspecified && color.luminance() < 0.1f) color else fallback

private fun ensureTextContrast(
    candidate: Color,
    card: Color,
    cardElevated: Color,
    fallback: Color,
    minContrast: Float = 4.5f,
): Color {
    if (candidate != Color.Unspecified &&
        contrastRatio(candidate, card) >= minContrast &&
        contrastRatio(candidate, cardElevated) >= minContrast
    ) {
        return candidate
    }
    return fallback
}

fun contrastRatio(fg: Color, bg: Color): Float {
    val a = fg.luminance()
    val b = bg.luminance()
    return (maxOf(a, b) + .05f) / (minOf(a, b) + .05f)
}
