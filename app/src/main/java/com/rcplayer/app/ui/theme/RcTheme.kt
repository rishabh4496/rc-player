package com.rcplayer.app.ui.theme

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.rcplayer.app.core.contracts.LocalRcPalette
import com.rcplayer.app.core.contracts.LocalRcStyle
import com.rcplayer.app.core.contracts.RcPalette
import com.rcplayer.app.core.contracts.styleTokensFor
import com.rcplayer.app.core.model.RcThemeId
import com.rcplayer.app.core.model.RcUiStyle

@Composable
fun rememberThemePalette(themeId: RcThemeId): RcPalette {
    val context = LocalContext.current
    val uiMode = LocalConfiguration.current.uiMode
    return remember(themeId, context, uiMode) {
        if (themeId == RcThemeId.MATERIAL_YOU && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            paletteFromDynamicScheme(dynamicDarkColorScheme(context))
        } else {
            paletteFor(themeId)
        }
    }
}

@Composable
fun RcPlayerTheme(
    themeId: RcThemeId,
    uiStyle: RcUiStyle = RcUiStyle.GLASSMORPHISM,
    content: @Composable () -> Unit,
) {
    val styleTokens = remember(uiStyle) { styleTokensFor(uiStyle) }
    val basePalette = rememberThemePalette(themeId)
    val palette = remember(basePalette, styleTokens) {
        if (styleTokens.forceTrueBlackCanvas) {
            basePalette.copy(
                canvasStart = Color.Black,
                canvasEnd = Color.Black,
                card = Color(0xFF0D0F14),
                cardElevated = Color(0xFF161A22),
            )
        } else {
            basePalette
        }
    }
    val colors = remember(palette) {
        val controlOutline = interactiveBorderColor(palette)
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
                outline = controlOutline, outlineVariant = border,
                error = error, onError = onAccent,
            )
        }
    }
    CompositionLocalProvider(
        LocalRcPalette provides palette,
        LocalRcStyle provides styleTokens,
    ) {
        MaterialTheme(
            colorScheme = colors,
            typography = RcMaterialTypography,
            content = content,
        )
    }
}
