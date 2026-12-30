package com.rcplayer.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.rcplayer.app.core.model.RcThemeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RcThemeTokensTest {
    @Test fun approvedColorsAndContrast() {
        val expected = mapOf(
            RcThemeId.PULSE to listOf(0xFF0C1420, 0xFF080F19, 0xFF101927, 0xFF5AE2D1, 0xFF06141B),
            RcThemeId.AURORA to listOf(0xFF121024, 0xFF0A0917, 0xFF16142B, 0xFFA99AFF, 0xFF0B071C),
            RcThemeId.EMBER to listOf(0xFF1C150E, 0xFF120D08, 0xFF201810, 0xFFEFB96B, 0xFF1B1206),
            RcThemeId.OLED_BLACK to listOf(0xFF000000, 0xFF000000, 0xFF090C12, 0xFF00E5FF, 0xFF001318),
            RcThemeId.GLACIER to listOf(0xFF0E1826, 0xFF08101B, 0xFF121E2E, 0xFF63B3FF, 0xFF051424),
            RcThemeId.MATERIAL_YOU to listOf(0xFF0C1420, 0xFF080F19, 0xFF101927, 0xFF8BE9FD, 0xFF06141B),
        )
        assertEquals(RcThemeId.entries.toSet(), expected.keys)
        expected.forEach { (id, colors) ->
            val p = paletteFor(id)
            assertEquals(id, p.id)
            assertEquals(id.name, colors.map { Color(it) },
                listOf(p.canvasStart, p.canvasEnd, p.card, p.accent, p.onAccent))
            assertTrue(id.name, p.canvasStart.luminance() < .1f && p.canvasEnd.luminance() < .1f)
            assertTrue(id.name, contrastRatio(p.onAccent, p.accent) >= 4.5f)
        }
        assertEquals(Color.Black, paletteFor(RcThemeId.OLED_BLACK).canvasStart)
    }

    @Test fun contrastIsSymmetricAndNormalized() {
        assertEquals(21f, contrastRatio(Color.Black, Color.White), .001f)
        assertEquals(21f, contrastRatio(Color.White, Color.Black), .001f)
        assertEquals(1f, contrastRatio(Color.Red, Color.Red), .001f)
    }

    @Test fun paletteFromDynamicSchemeProducesDarkCanvasAndAccessibleContrast() {
        val scheme = darkColorScheme(
            primary = Color(0xFFB4C5FF),
            onPrimary = Color(0xFF002A78),
            secondary = Color(0xFFC1C6DD),
            tertiary = Color(0xFFE5BAD8),
            background = Color(0xFF121318),
            surfaceContainerLow = Color(0xFF1A1B21),
            surfaceContainer = Color(0xFF1E1F25),
            surfaceContainerHigh = Color(0xFF282A2F),
            outlineVariant = Color(0xFF45464F),
        )
        val palette = paletteFromDynamicScheme(scheme)
        assertEquals(RcThemeId.MATERIAL_YOU, palette.id)
        assertEquals(RcThemeId.MATERIAL_YOU.displayName, palette.label)
        assertEquals(scheme.primary, palette.accent)
        assertEquals(scheme.onPrimary, palette.onAccent)
        assertEquals(scheme.tertiary, palette.secondaryAccent)
        assertEquals(scheme.surfaceContainerLow, palette.canvasStart)
        assertEquals(scheme.background, palette.canvasEnd)
        assertEquals(scheme.surfaceContainer, palette.card)
        assertEquals(scheme.surfaceContainerHigh, palette.cardElevated)
        assertEquals(scheme.outlineVariant, palette.border)
        assertTrue(palette.canvasStart.luminance() < 0.1f && palette.canvasEnd.luminance() < 0.1f)
        assertTrue(contrastRatio(palette.onAccent, palette.accent) >= 4.5f)

        val lowContrastLightAccent = paletteFromDynamicScheme(
            darkColorScheme(primary = Color(0xFF888888), onPrimary = Color(0xFF777777)),
        )
        assertTrue(contrastRatio(lowContrastLightAccent.onAccent, lowContrastLightAccent.accent) >= 4.5f)

        val lowContrastDarkAccent = paletteFromDynamicScheme(
            darkColorScheme(primary = Color(0xFF222222), onPrimary = Color(0xFF333333)),
        )
        assertTrue(contrastRatio(lowContrastDarkAccent.onAccent, lowContrastDarkAccent.accent) >= 4.5f)

        val brightCanvasScheme = paletteFromDynamicScheme(
            darkColorScheme(
                background = Color.White,
                surfaceContainerLow = Color.White,
                surfaceContainer = Color.LightGray,
                surfaceContainerHigh = Color.LightGray,
            ),
        )
        assertTrue(brightCanvasScheme.canvasStart.luminance() < 0.1f)
        assertTrue(brightCanvasScheme.canvasEnd.luminance() < 0.1f)
        assertTrue(brightCanvasScheme.card.luminance() < 0.1f)
        assertTrue(brightCanvasScheme.cardElevated.luminance() < 0.1f)
    }
}
