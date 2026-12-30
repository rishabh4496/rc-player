package com.rcplayer.app.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreContractsSmokeTest {

    @Test
    fun aiCatalogHasSixVerifiedGithubModelsAndStartsUninstalled() {
        assertEquals(6, AiModelCatalog.models.size)
        assertTrue(AiModelCatalog.models.all { it.downloadUrl.startsWith("https://") })
        assertTrue(AiModelCatalog.models.all { it.sha256.length == 64 })
        val state = AiEnhancementUiState()
        assertFalse(state.isProcessingActive)
        assertEquals("AI · OFF", state.statusBadge)
        assertTrue(state.installedModels.isEmpty())
        assertNull(state.activeModel)
    }

    @Test
    fun allSixApprovedThemesExist() {
        assertEquals(
            listOf(
                RcThemeId.PULSE,
                RcThemeId.AURORA,
                RcThemeId.EMBER,
                RcThemeId.OLED_BLACK,
                RcThemeId.GLACIER,
                RcThemeId.MATERIAL_YOU,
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
        assertNull(settings.activeAiModelId)
        assertEquals(80, settings.aiStrengthPercent)
    }
}
