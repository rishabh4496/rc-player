package com.rcplayer.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.rcplayer.app.core.contracts.LocalRcPalette
import com.rcplayer.app.core.contracts.LocalRcStyle
import com.rcplayer.app.core.contracts.styleTokensFor
import com.rcplayer.app.core.model.RcThemeId
import com.rcplayer.app.core.model.RcUiStyle

@Composable
fun RcPlayerTheme(
    themeId: RcThemeId,
    uiStyle: RcUiStyle = RcUiStyle.GLASSMORPHISM,
    content: @Composable () -> Unit,
) {
    val styleTokens = remember(uiStyle) { styleTokensFor(uiStyle) }
    val palette = remember(themeId, styleTokens) {
        val base = paletteFor(themeId)
        if (styleTokens.forceTrueBlackCanvas) {
            base.copy(
                canvasStart = Color.Black,
                canvasEnd = Color.Black,
                card = Color(0xFF07090D),
                cardElevated = Color(0xFF0E121A),
            )
        } else {
            base
        }
    }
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
    CompositionLocalProvider(
        LocalRcPalette provides palette,
        LocalRcStyle provides styleTokens,
    ) {
        MaterialTheme(colorScheme = colors, content = content)
    }
}
