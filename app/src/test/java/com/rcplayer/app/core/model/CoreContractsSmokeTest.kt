package com.rcplayer.app.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreContractsSmokeTest {

    @Test
    fun aiCatalogHasPinnedVerifiedGpuShaderPacksAndStartsUninstalled() {
        assertEquals(12, AiModelCatalog.models.size)
        assertTrue(AiModelCatalog.models.all { it.downloadUrl.startsWith("https://") })
        assertTrue(AiModelCatalog.models.all { it.sha256.matches(Regex("[0-9a-f]{64}")) })
        assertTrue(AiModelCatalog.models.all { it.sizeBytes > 0L })
        assertTrue(AiModelCatalog.models.all { it.fileName.endsWith(".glsl") })
        assertEquals(AiModelCatalog.models.size, AiModelCatalog.models.map { it.id }.distinct().size)
        assertEquals(AiModelCatalog.models.size, AiModelCatalog.models.map { it.fileName }.distinct().size)
        assertTrue(AiModelCatalog.models.all {
            it.downloadUrl.endsWith("/${it.fileName}")
        })
        val anime4k = AiModelCatalog.models.filter { it.repoName.contains("Anime4K") }
        assertTrue(anime4k.isNotEmpty())
        assertTrue(anime4k.all { it.downloadUrl.contains("/v4.0.1/glsl/") })
        // The heavier packs are real 10-25 pass shaders and must remain part of the catalog.
        assertTrue(anime4k.any { it.sizeBytes > 100_000L })
        assertTrue(anime4k.any { it.sizeBytes > 200_000L })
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
