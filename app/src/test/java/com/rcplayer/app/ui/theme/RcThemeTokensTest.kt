package com.rcplayer.app.ui.theme

import com.rcplayer.app.ui.components.brightestFills
import com.rcplayer.app.ui.components.backdropGlows
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.sp
import com.rcplayer.app.core.contracts.adaptedTo
import com.rcplayer.app.core.contracts.styleTokensFor
import com.rcplayer.app.core.model.RcUiStyle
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
            RcThemeId.OLED_BLACK to listOf(0xFF000000, 0xFF000000, 0xFF0D0F14, 0xFF3EE8E0, 0xFF001417),
            RcThemeId.GLACIER to listOf(0xFF0E1826, 0xFF08101B, 0xFF121E2E, 0xFF63B3FF, 0xFF051424),
            RcThemeId.MATERIAL_YOU to listOf(0xFF0C1420, 0xFF080F19, 0xFF101927, 0xFF8BE9FD, 0xFF06141B),
        )
        assertEquals(RcThemeId.entries.toSet(), expected.keys)
        expected.forEach { (id, colors) ->
            val p = paletteFor(id)
            assertEquals(id, p.id)
            assertEquals(
                id.name,
                colors.map { Color(it) },
                listOf(p.canvasStart, p.canvasEnd, p.card, p.accent, p.onAccent),
            )
            assertTrue(id.name, p.canvasStart.luminance() < 0.1f && p.canvasEnd.luminance() < 0.1f)
            assertTrue(id.name, contrastRatio(p.onAccent, p.accent) >= 4.5f)
        }
        val oled = paletteFor(RcThemeId.OLED_BLACK)
        assertEquals(Color.Black, oled.canvasStart)
        assertEquals(Color.Black, oled.canvasEnd)
        assertEquals(Color(0xFF0D0F14), oled.card)
        assertEquals(Color(0xFF161A22), oled.cardElevated)
        assertEquals(Color(0xFFF5B841), oled.secondaryAccent)
        assertEquals(Color(0xFFF5F7FA), oled.textPrimary)
        assertEquals(Color(0xFFA6B5C9), oled.textMuted)
        assertTrue(
            "OLED border should meet >= 3.0:1 non-text contrast against card",
            contrastRatio(oled.border, oled.card) >= 3.0f,
        )
    }

    @Test fun tenUiStylesDifferInStructureNotOnlyColor() {
        val styles = RcUiStyle.entries
        val tokens = styles.map(::styleTokensFor)

        assertEquals(10, styles.size)
        assertEquals(styles.size, styles.map { it.displayName }.toSet().size)
        assertEquals(styles.size, tokens.map { it.surface }.toSet().size)
        assertEquals(styles.size, tokens.map { it.nav }.toSet().size)
        assertEquals(styles.size, tokens.map { it.header }.toSet().size)
        assertEquals(styles.size, tokens.map { it.seek }.toSet().size)
        tokens.forEach { preset ->
            assertTrue(preset.style.displayName, preset.cardElevation.value >= 0f)
            assertTrue(preset.style.displayName, preset.pressTiltDegrees in 0f..2.5f)
            assertTrue(preset.style.displayName, preset.transitionDurationMillis in 100..300)
        }
    }

    @Test fun everyThemeStaysReadableUnderEveryStyle() {
        RcThemeId.entries.forEach { id ->
            RcUiStyle.entries.forEach { style ->
                val p = paletteFor(id).adaptedTo(styleTokensFor(style))
                val name = "${id.name} / ${style.name}"
                listOf(p.canvasStart, p.canvasEnd, p.card, p.cardElevated).forEach { surface ->
                    assertTrue("$name textPrimary", contrastRatio(p.textPrimary, surface) >= 4.5f)
                    assertTrue("$name textMuted", contrastRatio(p.textMuted, surface) >= 4.5f)
                }
            }
        }
    }

    /** Error text is drawn on raised cards and selected rows too, so it must clear AA on every surface. */
    @Test fun errorTextStaysReadableOnEverySurfaceOfEveryStyle() {
        RcThemeId.entries.forEach { id ->
            RcUiStyle.entries.forEach { style ->
                val p = paletteFor(id).adaptedTo(styleTokensFor(style)).withReadableErrorText()
                val name = "${id.name} / ${style.name}"
                listOf(p.canvasStart, p.canvasEnd, p.card, p.cardElevated).forEach { surface ->
                    assertTrue("$name error", contrastRatio(p.error, surface) >= 4.5f)
                }
            }
        }
    }

    /** Glass styles draw see-through cards over coloured glows, which solid palette checks miss. */
    @Test fun mutedTextStaysReadableOnGlassOverItsGlows() {
        val failures = mutableListOf<String>()
        RcThemeId.entries.forEach { id ->
            listOf(RcUiStyle.GLASSMORPHISM, RcUiStyle.LIQUID_GLASS).forEach { style ->
                val tokens = styleTokensFor(style)
                val p = paletteFor(id).adaptedTo(tokens)
                listOf(false, true).forEach { highlighted ->
                    backdropGlows(tokens.surface, p).forEachIndexed { index, glow ->
                        var surface = glow.color.compositeOver(p.canvasStart)
                        brightestFills(tokens.surface, p, highlighted).forEach { surface = it.compositeOver(surface) }
                        val ratio = contrastRatio(p.textMuted, surface)
                        if (ratio < 4.5f) {
                            failures += "${id.name}/${style.name} glow $index highlighted=$highlighted: %.2f".format(ratio)
                        }
                    }
                }
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun savedStylesFromEarlierBuildsStillResolve() {
        val default = RcUiStyle.CINEMA_THEATER
        val legacy = listOf(
            "PRISMATIC", "NEBULA_DEPTH", "HOLOGRAM", "THERMAL_WAVE", "MINIMAL_CLEAN",
            "MONOLITH", "TITANIUM_CONSOLE", "SYNTHWAVE", "ANALOG_REEL",
        )
        // None of the retired names may silently fall back to the default, except the reel theme.
        legacy.dropLast(1).forEach { name ->
            assertTrue(name, RcUiStyle.fromStored(name, default) != default)
        }
        RcUiStyle.entries.forEach { assertEquals(it, RcUiStyle.fromStored(it.name, default)) }
        assertEquals(default, RcUiStyle.fromStored("ANALOG_REEL", default))
        assertEquals(default, RcUiStyle.fromStored("NOT_A_STYLE", default))
        assertEquals(default, RcUiStyle.fromStored(null, default))
    }

    @Test fun allPresetsMeetWcagAaTextAndBorderContrast() {
        RcThemeId.entries.forEach { id ->
            val p = paletteFor(id)
            assertTrue("${id.name} textPrimary on card", contrastRatio(p.textPrimary, p.card) >= 4.5f)
            assertTrue("${id.name} textPrimary on cardElevated", contrastRatio(p.textPrimary, p.cardElevated) >= 4.5f)
            assertTrue("${id.name} textMuted on card", contrastRatio(p.textMuted, p.card) >= 4.5f)
            assertTrue("${id.name} textMuted on cardElevated", contrastRatio(p.textMuted, p.cardElevated) >= 4.5f)
            assertTrue("${id.name} onAccent on accent", contrastRatio(p.onAccent, p.accent) >= 4.5f)
            assertTrue("${id.name} border on card", contrastRatio(p.border, p.card) >= 2.0f)

            val controlBorder = interactiveBorderColor(p)
            assertTrue("${id.name} interactiveBorder on card", contrastRatio(controlBorder, p.card) >= 3.0f)
            assertTrue(
                "${id.name} interactiveBorder on cardElevated",
                contrastRatio(controlBorder, p.cardElevated) >= 3.0f,
            )
        }
    }

    @Test fun typographyEnforces11SpFloorAndTabularNumerals() {
        val styles = listOf(
            RcMaterialTypography.displaySmall,
            RcMaterialTypography.headlineLarge,
            RcMaterialTypography.headlineMedium,
            RcMaterialTypography.headlineSmall,
            RcMaterialTypography.titleLarge,
            RcMaterialTypography.titleMedium,
            RcMaterialTypography.titleSmall,
            RcMaterialTypography.bodyLarge,
            RcMaterialTypography.bodyMedium,
            RcMaterialTypography.bodySmall,
            RcMaterialTypography.labelLarge,
            RcMaterialTypography.labelMedium,
            RcMaterialTypography.labelSmall,
        )
        styles.forEach { style ->
            assertTrue("Font size ${style.fontSize} must be in sp", style.fontSize.isSp)
            assertTrue("Font size ${style.fontSize} must be >= 11.sp", style.fontSize.value >= 11f)
        }
        assertEquals(11.sp, RcMaterialTypography.labelSmall.fontSize)
        assertEquals("tnum", RcNumericStyle.fontFeatureSettings)
        assertEquals("tnum", RcMaterialTypography.labelSmall.tabular().fontFeatureSettings)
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
        assertTrue(contrastRatio(palette.textPrimary, palette.card) >= 4.5f)
        assertTrue(contrastRatio(palette.textMuted, palette.cardElevated) >= 4.5f)
        val controlBorder = interactiveBorderColor(palette)
        assertTrue(contrastRatio(controlBorder, palette.card) >= 3.0f)
        assertTrue(contrastRatio(controlBorder, palette.cardElevated) >= 3.0f)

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
