package com.rcplayer.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import com.rcplayer.app.core.contracts.LocalRcPalette
import com.rcplayer.app.core.model.RcThemeId

@Composable
fun RcPlayerTheme(themeId: RcThemeId, content: @Composable () -> Unit) {
    val palette = remember(themeId) { paletteFor(themeId) }
    val colors = remember(palette) {
        with(palette) {
            darkColorScheme(
                primary = accent, onPrimary = onAccent,
                primaryContainer = cardElevated, onPrimaryContainer = accent,
                secondary = secondaryAccent, onSecondary = onAccent,
                secondaryContainer = cardElevated, onSecondaryContainer = textPrimary,
                background = canvasEnd, onBackground = textPrimary,
                surface = card, onSurface = textPrimary,
                surfaceVariant = cardElevated, onSurfaceVariant = textMuted,
                surfaceContainer = card, surfaceContainerHigh = cardElevated,
                surfaceContainerLowest = canvasEnd, surfaceContainerLow = canvasStart,
                surfaceContainerHighest = cardElevated,
                outline = textMuted, outlineVariant = border,
                error = error, onError = onAccent,
            )
        }
    }
    CompositionLocalProvider(LocalRcPalette provides palette) {
        MaterialTheme(colorScheme = colors, content = content)
    }
}
