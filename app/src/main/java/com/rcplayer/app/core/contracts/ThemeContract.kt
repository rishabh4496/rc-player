package com.rcplayer.app.core.contracts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rcplayer.app.core.model.RcThemeId
import com.rcplayer.app.core.model.RcUiStyle

enum class RcSurfaceTreatment {
    GLASS,
    OBSIDIAN,
    HUD_GRID,
    CINEMA_VIGNETTE,
    MATTE,
    PRISMATIC,
    NEBULA,
    TITANIUM,
    FILM_REEL,
    HOLOGRAM,
    THERMAL,
    MONOLITH,
    SYNTHWAVE,
}

enum class RcMotionPreset {
    FLOAT,
    SNAP,
    SCAN,
    REEL,
    QUIET,
    REFRACT,
    ORBIT,
    BEVEL,
    TAPE,
    HOLOGRAPHIC,
    WAVE,
    PARALLAX,
    HORIZON,
}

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
    val surfaceTreatment: RcSurfaceTreatment = RcSurfaceTreatment.MATTE,
    val motionPreset: RcMotionPreset = RcMotionPreset.QUIET,
    val cardElevation: Dp = 0.dp,
    val pressTiltDegrees: Float = 0f,
    val glowAlpha: Float = 0f,
    val transitionDurationMillis: Int = 160,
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
        surfaceTreatment = RcSurfaceTreatment.GLASS,
        motionPreset = RcMotionPreset.FLOAT,
        cardElevation = 9.dp,
        pressTiltDegrees = 1.2f,
        glowAlpha = 0.22f,
        transitionDurationMillis = 220,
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
        surfaceTreatment = RcSurfaceTreatment.OBSIDIAN,
        motionPreset = RcMotionPreset.SNAP,
        cardElevation = 3.dp,
        pressTiltDegrees = 0.45f,
        glowAlpha = 0.12f,
        transitionDurationMillis = 150,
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
        surfaceTreatment = RcSurfaceTreatment.HUD_GRID,
        motionPreset = RcMotionPreset.SCAN,
        cardElevation = 6.dp,
        pressTiltDegrees = 0.8f,
        glowAlpha = 0.28f,
        transitionDurationMillis = 170,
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
        surfaceTreatment = RcSurfaceTreatment.CINEMA_VIGNETTE,
        motionPreset = RcMotionPreset.REEL,
        cardElevation = 11.dp,
        pressTiltDegrees = 1.25f,
        glowAlpha = 0.10f,
        transitionDurationMillis = 240,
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
        surfaceTreatment = RcSurfaceTreatment.MATTE,
        motionPreset = RcMotionPreset.QUIET,
        cardElevation = 0.dp,
        pressTiltDegrees = 0f,
        glowAlpha = 0f,
        transitionDurationMillis = 120,
    )
    RcUiStyle.PRISMATIC -> RcStyleTokens(
        style = style,
        cardCornerRadius = 22.dp,
        buttonCornerRadius = 16.dp,
        cardBorderWidth = 1.dp,
        cardAlpha = 0.84f,
        borderHighlightAlpha = 0.62f,
        forceTrueBlackCanvas = false,
        largePosterThumbnails = true,
        compactDensity = false,
        surfaceTreatment = RcSurfaceTreatment.PRISMATIC,
        motionPreset = RcMotionPreset.REFRACT,
        cardElevation = 12.dp,
        pressTiltDegrees = 1.7f,
        glowAlpha = 0.32f,
        transitionDurationMillis = 220,
    )
    RcUiStyle.NEBULA_DEPTH -> RcStyleTokens(
        style = style,
        cardCornerRadius = 24.dp,
        buttonCornerRadius = 16.dp,
        cardBorderWidth = 0.8.dp,
        cardAlpha = 0.82f,
        borderHighlightAlpha = 0.50f,
        forceTrueBlackCanvas = false,
        largePosterThumbnails = true,
        compactDensity = false,
        surfaceTreatment = RcSurfaceTreatment.NEBULA,
        motionPreset = RcMotionPreset.ORBIT,
        cardElevation = 14.dp,
        pressTiltDegrees = 1.8f,
        glowAlpha = 0.30f,
        transitionDurationMillis = 260,
    )
    RcUiStyle.TITANIUM_CONSOLE -> RcStyleTokens(
        style = style,
        cardCornerRadius = 10.dp,
        buttonCornerRadius = 7.dp,
        cardBorderWidth = 1.2.dp,
        cardAlpha = 0.96f,
        borderHighlightAlpha = 0.38f,
        forceTrueBlackCanvas = false,
        largePosterThumbnails = false,
        compactDensity = true,
        surfaceTreatment = RcSurfaceTreatment.TITANIUM,
        motionPreset = RcMotionPreset.BEVEL,
        cardElevation = 7.dp,
        pressTiltDegrees = 0.75f,
        glowAlpha = 0.12f,
        transitionDurationMillis = 180,
    )
    RcUiStyle.ANALOG_REEL -> RcStyleTokens(
        style = style,
        cardCornerRadius = 8.dp,
        buttonCornerRadius = 8.dp,
        cardBorderWidth = 1.dp,
        cardAlpha = 0.94f,
        borderHighlightAlpha = 0.42f,
        forceTrueBlackCanvas = false,
        largePosterThumbnails = true,
        compactDensity = false,
        surfaceTreatment = RcSurfaceTreatment.FILM_REEL,
        motionPreset = RcMotionPreset.TAPE,
        cardElevation = 4.dp,
        pressTiltDegrees = 0.6f,
        glowAlpha = 0.08f,
        transitionDurationMillis = 210,
    )
    RcUiStyle.HOLOGRAM -> RcStyleTokens(
        style = style,
        cardCornerRadius = 20.dp,
        buttonCornerRadius = 15.dp,
        cardBorderWidth = 1.dp,
        cardAlpha = 0.76f,
        borderHighlightAlpha = 0.58f,
        forceTrueBlackCanvas = false,
        largePosterThumbnails = false,
        compactDensity = false,
        surfaceTreatment = RcSurfaceTreatment.HOLOGRAM,
        motionPreset = RcMotionPreset.HOLOGRAPHIC,
        cardElevation = 10.dp,
        pressTiltDegrees = 1.5f,
        glowAlpha = 0.24f,
        transitionDurationMillis = 230,
    )
    RcUiStyle.THERMAL_WAVE -> RcStyleTokens(
        style = style,
        cardCornerRadius = 18.dp,
        buttonCornerRadius = 13.dp,
        cardBorderWidth = 1.dp,
        cardAlpha = 0.90f,
        borderHighlightAlpha = 0.48f,
        forceTrueBlackCanvas = false,
        largePosterThumbnails = false,
        compactDensity = false,
        surfaceTreatment = RcSurfaceTreatment.THERMAL,
        motionPreset = RcMotionPreset.WAVE,
        cardElevation = 8.dp,
        pressTiltDegrees = 1f,
        glowAlpha = 0.22f,
        transitionDurationMillis = 200,
    )
    RcUiStyle.MONOLITH -> RcStyleTokens(
        style = style,
        cardCornerRadius = 4.dp,
        buttonCornerRadius = 4.dp,
        cardBorderWidth = 1.4.dp,
        cardAlpha = 1f,
        borderHighlightAlpha = 0.28f,
        forceTrueBlackCanvas = true,
        largePosterThumbnails = false,
        compactDensity = true,
        surfaceTreatment = RcSurfaceTreatment.MONOLITH,
        motionPreset = RcMotionPreset.PARALLAX,
        cardElevation = 12.dp,
        pressTiltDegrees = 0.35f,
        glowAlpha = 0.06f,
        transitionDurationMillis = 180,
    )
    RcUiStyle.SYNTHWAVE -> RcStyleTokens(
        style = style,
        cardCornerRadius = 14.dp,
        buttonCornerRadius = 10.dp,
        cardBorderWidth = 1.dp,
        cardAlpha = 0.86f,
        borderHighlightAlpha = 0.54f,
        forceTrueBlackCanvas = false,
        largePosterThumbnails = true,
        compactDensity = false,
        surfaceTreatment = RcSurfaceTreatment.SYNTHWAVE,
        motionPreset = RcMotionPreset.HORIZON,
        cardElevation = 9.dp,
        pressTiltDegrees = 1.25f,
        glowAlpha = 0.26f,
        transitionDurationMillis = 210,
    )
}

fun styleSurfaceBrush(style: RcStyleTokens, palette: RcPalette): Brush {
    val base = if (style.forceTrueBlackCanvas) Color.Black else palette.card
    val cool = palette.accent.copy(alpha = style.glowAlpha.coerceIn(0f, 0.38f))
    val warm = palette.secondaryAccent.copy(alpha = (style.glowAlpha * 0.72f).coerceIn(0f, 0.28f))
    val raised = palette.cardElevated
    val colors = when (style.surfaceTreatment) {
        RcSurfaceTreatment.GLASS -> listOf(base.copy(alpha = 0.90f), raised.copy(alpha = 0.86f), base)
        RcSurfaceTreatment.OBSIDIAN -> listOf(Color.Black, base, Color(0xFF10141B))
        RcSurfaceTreatment.HUD_GRID -> listOf(base, raised.copy(alpha = 0.94f), base)
        RcSurfaceTreatment.CINEMA_VIGNETTE -> listOf(palette.canvasStart, base, Color.Black)
        RcSurfaceTreatment.MATTE -> listOf(base, base)
        RcSurfaceTreatment.PRISMATIC -> listOf(base, cool, raised, warm, base)
        RcSurfaceTreatment.NEBULA -> listOf(palette.canvasEnd, cool, base, warm, palette.canvasEnd)
        RcSurfaceTreatment.TITANIUM -> listOf(Color(0xFF2A3038), raised, Color(0xFF15191F))
        RcSurfaceTreatment.FILM_REEL -> listOf(Color(0xFF161514), base, warm, Color(0xFF0C0B0B))
        RcSurfaceTreatment.HOLOGRAM -> listOf(base.copy(alpha = 0.82f), cool, warm, raised)
        RcSurfaceTreatment.THERMAL -> listOf(Color(0xFF22141B), base, warm, cool)
        RcSurfaceTreatment.MONOLITH -> listOf(Color.Black, base, Color(0xFF181C23))
        RcSurfaceTreatment.SYNTHWAVE -> listOf(Color(0xFF171024), base, cool, Color(0xFF101727))
    }
    return Brush.linearGradient(colors)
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
