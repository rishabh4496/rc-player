package com.rcplayer.app.ui.theme

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.rcplayer.app.core.contracts.LocalRcPalette
import com.rcplayer.app.core.contracts.LocalRcStyle
import com.rcplayer.app.core.contracts.RcPalette
import com.rcplayer.app.core.contracts.adaptedTo
import com.rcplayer.app.core.contracts.styleTokensFor
import com.rcplayer.app.core.model.RcThemeId
import com.rcplayer.app.core.model.RcUiStyle

@Composable
fun rememberThemePalette(themeId: RcThemeId): RcPalette {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val uiMode = configuration.uiMode
    val dynamicAccentSeed = if (themeId == RcThemeId.MATERIAL_YOU && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        runCatching { context.getColor(android.R.color.system_accent1_200) }.getOrDefault(0)
    } else {
        0
    }
    return remember(themeId, context, uiMode, dynamicAccentSeed) {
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
        basePalette.adaptedTo(styleTokens).withReadableErrorText()
    }
    val colors = remember(palette) {
        val controlOutline = interactiveBorderColor(palette)
        val onErrorColor = if (contrastRatio(Color.Black, palette.error) >= contrastRatio(Color.White, palette.error)) {
            Color.Black
        } else {
            Color.White
        }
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
                error = error, onError = onErrorColor,
            )
        }
    }
    CompositionLocalProvider(
        LocalRcPalette provides palette,
        LocalRcStyle provides styleTokens,
    ) {
        MaterialTheme(
            colorScheme = colors,
            typography = remember(styleTokens) { rcTypography(styleTokens) },
            shapes = remember(styleTokens) {
                Shapes(
                    extraSmall = styleTokens.corner(styleTokens.buttonCornerRadius.coerceAtMost(12.dp)),
                    small = styleTokens.corner(styleTokens.buttonCornerRadius.coerceAtMost(16.dp)),
                    medium = styleTokens.cardShape,
                    large = styleTokens.cardShape,
                    extraLarge = styleTokens.corner(styleTokens.cardCornerRadius.coerceAtMost(28.dp)),
                )
            },
            content = content,
        )
    }
}
