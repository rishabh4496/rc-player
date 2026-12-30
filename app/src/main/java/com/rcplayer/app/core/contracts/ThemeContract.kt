package com.rcplayer.app.core.contracts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.rcplayer.app.core.model.RcThemeId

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

object RcTheme {
    val palette: RcPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalRcPalette.current
}
