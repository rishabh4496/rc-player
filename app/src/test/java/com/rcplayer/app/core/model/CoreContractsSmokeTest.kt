package com.rcplayer.app.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreContractsSmokeTest {

    @Test
    fun aiEnhancementDefaultsToPrototypeUiOnly() {
        val state = AiEnhancementUiState()
        assertFalse(state.isProcessingActive)
        assertEquals("NOT ACTIVE", state.badgeText)
        assertEquals("UI ONLY", state.itemBadgeText)
    }

    @Test
    fun allFiveApprovedThemesExist() {
        assertEquals(
            listOf(
                RcThemeId.PULSE,
                RcThemeId.AURORA,
                RcThemeId.EMBER,
                RcThemeId.OLED_BLACK,
                RcThemeId.GLACIER,
            ),
            RcThemeId.entries,
        )
    }

    @Test
    fun defaultPlayerSettingsMatchApprovedDefaults() {
        val settings = PlayerSettings()
        assertEquals(RcThemeId.PULSE, settings.themeId)
        assertEquals(OrientationPreference.AUTO, settings.orientationPreference)
        assertEquals(HdrModePreference.AUTO, settings.defaultHdrPreference)
        assertTrue(settings.smbPrefetchEnabled)
        assertTrue(settings.scrubPreviewEnabled)
    }
}
