package com.rcplayer.app.core.contracts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rcplayer.app.core.model.RcThemeId
import com.rcplayer.app.core.model.RcUiStyle

data class RcStyleTokens(
    val style: RcUiStyle,
    val cardCornerRadius: Dp,
    val buttonCornerRadius: Dp,
    val cardBorderWidth: Dp,
    val cardAlpha: Float,
    val borderHighlightAlpha: Float,
    val forceTrueBlackCanvas: Boolean,
    val largePosterThumbnails: Boolean,
    val compactDensity: Boolean,
)

fun styleTokensFor(style: RcUiStyle): RcStyleTokens = when (style) {
    RcUiStyle.GLASSMORPHISM -> RcStyleTokens(
        style = style,
        cardCornerRadius = 18.dp,
        buttonCornerRadius = 12.dp,
        cardBorderWidth = 1.dp,
        cardAlpha = 0.78f,
        borderHighlightAlpha = 0.42f,
        forceTrueBlackCanvas = false,
        largePosterThumbnails = false,
        compactDensity = false,
    )
    RcUiStyle.AMOLED_OBSIDIAN -> RcStyleTokens(
        style = style,
        cardCornerRadius = 14.dp,
        buttonCornerRadius = 10.dp,
        cardBorderWidth = 0.85.dp,
        cardAlpha = 1.0f,
        borderHighlightAlpha = 0.55f,
        forceTrueBlackCanvas = true,
        largePosterThumbnails = false,
        compactDensity = false,
    )
    RcUiStyle.CYBER_HUD -> RcStyleTokens(
        style = style,
        cardCornerRadius = 6.dp,
        buttonCornerRadius = 5.dp,
        cardBorderWidth = 1.25.dp,
        cardAlpha = 0.92f,
        borderHighlightAlpha = 0.65f,
        forceTrueBlackCanvas = false,
        largePosterThumbnails = false,
        compactDensity = true,
    )
    RcUiStyle.CINEMA_THEATER -> RcStyleTokens(
        style = style,
        cardCornerRadius = 20.dp,
        buttonCornerRadius = 14.dp,
        cardBorderWidth = 0.75.dp,
        cardAlpha = 0.90f,
        borderHighlightAlpha = 0.25f,
        forceTrueBlackCanvas = false,
        largePosterThumbnails = true,
        compactDensity = false,
    )
    RcUiStyle.MINIMAL_CLEAN -> RcStyleTokens(
        style = style,
        cardCornerRadius = 12.dp,
        buttonCornerRadius = 10.dp,
        cardBorderWidth = 0.5.dp,
        cardAlpha = 0.96f,
        borderHighlightAlpha = 0.18f,
        forceTrueBlackCanvas = false,
        largePosterThumbnails = false,
        compactDensity = false,
    )
}

data class RcPalette(
    val id: RcThemeId,
    val label: String,
    val canvasStart: Color,
    val canvasEnd: Color,
    val card: Color,
    val cardElevated: Color,
    val border: Color,
    val accent: Color,
    val onAccent: Color,
    val secondaryAccent: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val success: Color,
    val warning: Color,
    val error: Color,
)

val DefaultPulsePalette = RcPalette(
    id = RcThemeId.PULSE,
    label = "Pulse",
    canvasStart = Color(0xFF0C1420),
    canvasEnd = Color(0xFF080F19),
    card = Color(0xFF101927),
    cardElevated = Color(0xFF152234),
    border = Color(0xFF243449),
    accent = Color(0xFF5AE2D1),
    onAccent = Color(0xFF06141B),
    secondaryAccent = Color(0xFF63B3FF),
    textPrimary = Color(0xFFF0F6FF),
    textMuted = Color(0xFF8FA0B8),
    success = Color(0xFF6FE5AB),
    warning = Color(0xFFEFB96B),
    error = Color(0xFFFF7286),
)

val LocalRcPalette = staticCompositionLocalOf { DefaultPulsePalette }
val LocalRcStyle = staticCompositionLocalOf { styleTokensFor(RcUiStyle.GLASSMORPHISM) }

object RcTheme {
    val palette: RcPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalRcPalette.current

    val style: RcStyleTokens
        @Composable
        @ReadOnlyComposable
        get() = LocalRcStyle.current
}
