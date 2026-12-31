package com.rcplayer.app.ui.lab

import com.rcplayer.app.core.model.AiModelCatalog
import com.rcplayer.app.core.model.AiModelInstallState
import com.rcplayer.app.core.model.AiModelStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiModelGroupsTest {
    private val statuses = AiModelCatalog.models.map { AiModelStatus(it) }

    @Test
    fun catalogIsGroupedByFamilyInStableOrder() {
        val groups = groupAiModels(statuses)

        assertEquals(
            listOf(
                AiModelFamily.ANIME4K,
                AiModelFamily.FSRCNN,
                AiModelFamily.NNEDI3,
                AiModelFamily.REAL_ESRGAN,
                AiModelFamily.REAL_CUGAN,
            ),
            groups.map { it.family },
        )
        assertEquals(12, groups.single { it.family == AiModelFamily.ANIME4K }.models.size)
        assertEquals(3, groups.single { it.family == AiModelFamily.FSRCNN }.models.size)
    }

    @Test
    fun familySearchShowsAllVariantsAndSpecificSearchNarrowsRows() {
        val familyResults = groupAiModels(statuses, "anime 4k")
        val specificResults = groupAiModels(statuses, "restore soft m")

        assertEquals(1, familyResults.size)
        assertEquals(AiModelFamily.ANIME4K, familyResults.single().family)
        assertEquals(12, familyResults.single().models.size)
        assertEquals(1, specificResults.size)
        assertEquals(1, specificResults.single().models.size)
        assertEquals("anime4k_restore_cnn_soft_m", specificResults.single().models.single().spec.id)
    }

    @Test
    fun groupingKeepsDownloadAndSelectionStatusForVisibleRows() {
        val installed = statuses.map { status ->
            if (status.spec.id == "fsrcnnx_x2_fast") {
                status.copy(installState = AiModelInstallState.INSTALLED, localFilePath = "model.glsl")
            } else {
                status
            }
        }

        val groupedStatus = groupAiModels(installed, "fsrcnn").single().models

        assertTrue(groupedStatus.single { it.spec.id == "fsrcnnx_x2_fast" }.isInstalled)
        assertEquals("model.glsl", groupedStatus.single { it.spec.id == "fsrcnnx_x2_fast" }.localFilePath)
        assertEquals(3, groupedStatus.size)
    }
}
