package com.rcplayer.app.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreContractsSmokeTest {

    @Test
    fun aiCatalogHasPinnedVerifiedModelsAndStartsUninstalled() {
        assertEquals(18, AiModelCatalog.models.size)
        assertTrue(AiModelCatalog.models.all { it.downloadUrl.startsWith("https://") })
        assertTrue(AiModelCatalog.models.all { it.sha256.matches(Regex("[0-9a-f]{64}")) })
        assertTrue(AiModelCatalog.models.all { it.sizeBytes > 0L })
        assertEquals(AiModelCatalog.models.size, AiModelCatalog.models.map { it.id }.distinct().size)
        assertEquals(AiModelCatalog.models.size, AiModelCatalog.models.map { it.fileName }.distinct().size)
        assertTrue(AiModelCatalog.models.filter { it.runtime == AiModelRuntime.GLSL_SHADER }.all {
            (it.fileName.endsWith(".glsl") || it.fileName.endsWith(".hook")) && it.additionalArtifacts.isEmpty()
        })
        assertTrue(AiModelCatalog.models.all { model ->
            model.downloadUrl.endsWith("/${model.fileName}") &&
            model.artifacts.all { artifact ->
                artifact.downloadUrl.startsWith("https://") &&
                    artifact.downloadUrl.endsWith("/${artifact.fileName}") &&
                    artifact.sha256.matches(Regex("[0-9a-f]{64}")) && artifact.sizeBytes > 0L
            }
        })
        val anime4k = AiModelCatalog.models.filter { it.repoName.contains("Anime4K") }
        assertTrue(anime4k.isNotEmpty())
        assertTrue(anime4k.all { it.downloadUrl.contains("/v4.0.1/glsl/") })
        // The heavier packs are real 10-25 pass shaders and must remain part of the catalog.
        assertTrue(anime4k.any { it.sizeBytes > 100_000L })
        assertTrue(anime4k.any { it.sizeBytes > 200_000L })
        val animeDenoiseS = AiModelCatalog.models.single { it.id == "anime4k_upscale_denoise_cnn_x2_s" }
        assertEquals("Anime4K_Upscale_Denoise_CNN_x2_S.glsl", animeDenoiseS.fileName)
        assertEquals(18_667L, animeDenoiseS.sizeBytes)
        assertEquals("1a45ad3aa20d8368399f2fd46791deed957c2fd0a4afd131cc92516827abab93", animeDenoiseS.sha256)
        assertEquals(2, animeDenoiseS.scaleFactor)
        val animeRestoreSoftM = AiModelCatalog.models.single { it.id == "anime4k_restore_cnn_soft_m" }
        assertEquals("Anime4K_Restore_CNN_Soft_M.glsl", animeRestoreSoftM.fileName)
        assertEquals(36_016L, animeRestoreSoftM.sizeBytes)
        assertEquals("a78a2c76898e08e09e442a9628c64208c26e8e15789649b8755223f009794c02", animeRestoreSoftM.sha256)
        assertEquals(1, animeRestoreSoftM.scaleFactor)
        val fsrcnnS = AiModelCatalog.models.single { it.id == "fsrcnn_s_x2_fast" }
        assertEquals("FSRCNN_x2_r2_8-0-2.glsl", fsrcnnS.fileName)
        assertEquals("GPL-3.0", fsrcnnS.license)
        assertEquals(58_882L, fsrcnnS.sizeBytes)
        val nnedi3 = AiModelCatalog.models.single { it.id == "nnedi3_nns16_win8x6_x2" }
        assertEquals("LGPL-3.0", nnedi3.license)
        assertEquals(48_421L, nnedi3.sizeBytes)
        assertEquals("cf0b9febc11d172b4db97a5159c4dc7d4316f4bca64e028516e951e07f5b9ae8", nnedi3.sha256)
        assertEquals(
            "bf086c1738d0d1d222bb327c0881383b4e4df5e0e719402152925a9aa3f3d213",
            fsrcnnS.sha256,
        )
        assertEquals(AiHookTarget.LUMA, fsrcnnS.hookTarget)
        assertEquals(2, fsrcnnS.scaleFactor)
        val ncnn = AiModelCatalog.models.filter { it.runtime == AiModelRuntime.NCNN }.associateBy { it.id }
        val animeVideo = ncnn.getValue("realesr_animevideov3_ncnn_x2")
        assertEquals(listOf("realesr-animevideov3-x2.param", "realesr-animevideov3-x2.bin"), animeVideo.artifacts.map { it.fileName })
        assertEquals(1_250_541L, animeVideo.totalArtifactBytes)
        val realCugan = ncnn.getValue("realcugan_up2x_conservative_ncnn")
        assertEquals(listOf("up2x-conservative.param", "up2x-conservative.bin"), realCugan.artifacts.map { it.fileName })
        assertEquals("in0", realCugan.ncnnInputBlob)
        assertEquals("out0", realCugan.ncnnOutputBlob)
        assertEquals(18, realCugan.ncnnTilePadding)
        assertEquals(18, realCugan.ncnnOutputCrop)
        assertEquals(256, realCugan.ncnnTileSize)
        assertEquals(2_578_409L, realCugan.totalArtifactBytes)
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
