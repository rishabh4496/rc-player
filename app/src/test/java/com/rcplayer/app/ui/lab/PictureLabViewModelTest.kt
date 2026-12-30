package com.rcplayer.app.ui.lab

import com.rcplayer.app.core.contracts.*
import com.rcplayer.app.core.model.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

internal class MemorySettings : SettingsStore {
    override val settingsFlow = MutableStateFlow(PlayerSettings())
    override val savedSharesFlow = MutableStateFlow(emptyList<SmbShareConfig>())
    override val resumePositionsFlow = MutableStateFlow(emptyMap<String, Long>())
    override suspend fun setTheme(themeId: RcThemeId) {
        settingsFlow.value = settingsFlow.value.copy(themeId = themeId)
    }
    override suspend fun setUiStyle(uiStyle: RcUiStyle) {
        settingsFlow.value = settingsFlow.value.copy(uiStyle = uiStyle)
    }
    override suspend fun setOrientationPreference(preference: OrientationPreference) {
        settingsFlow.value = settingsFlow.value.copy(orientationPreference = preference)
    }
    override suspend fun setDefaultHdrPreference(preference: HdrModePreference) {
        settingsFlow.value = settingsFlow.value.copy(defaultHdrPreference = preference)
    }
    override suspend fun setSdrAlwaysOn(enabled: Boolean) {
        settingsFlow.value = settingsFlow.value.copy(sdrAlwaysOn = enabled)
    }
    override suspend fun setAiAlwaysOn(enabled: Boolean) {
        settingsFlow.value = settingsFlow.value.copy(aiAlwaysOn = enabled)
    }
    override suspend fun setVividEnabled(enabled: Boolean) {
        settingsFlow.value = settingsFlow.value.copy(vividEnabled = enabled)
    }
    override suspend fun setSharpenEnabled(enabled: Boolean) {
        settingsFlow.value = settingsFlow.value.copy(sharpenEnabled = enabled)
    }
    override suspend fun setSharpnessPercent(percent: Int) {
        settingsFlow.value = settingsFlow.value.copy(sharpnessPercent = percent.coerceIn(0, 100))
    }
    override suspend fun setUpscaleEnabled(enabled: Boolean) {
        settingsFlow.value = settingsFlow.value.copy(upscaleEnabled = enabled)
    }
    override suspend fun setSmbPrefetchEnabled(enabled: Boolean) {
        settingsFlow.value = settingsFlow.value.copy(smbPrefetchEnabled = enabled)
    }
    override suspend fun setScrubPreviewEnabled(enabled: Boolean) {
        settingsFlow.value = settingsFlow.value.copy(scrubPreviewEnabled = enabled)
    }
    override suspend fun setActiveAiModelId(modelId: String?) {
        settingsFlow.value = settingsFlow.value.copy(activeAiModelId = modelId)
    }
    override suspend fun setAiStrengthPercent(percent: Int) {
        settingsFlow.value = settingsFlow.value.copy(aiStrengthPercent = percent.coerceIn(0, 100))
    }
    override suspend fun saveSmbShare(config: SmbShareConfig) = error("unused")
    override suspend fun deleteSmbShare(shareId: String) = error("unused")
    override suspend fun saveResumePosition(videoId: String, positionMs: Long) = error("unused")
    override suspend fun getResumePosition(videoId: String): Long = error("unused")
}

internal class FakeAiModelManager : AiModelManager {
    override val modelsFlow = MutableStateFlow(AiModelCatalog.models.map { AiModelStatus(it) })
    override fun refreshInstalled() = Unit
    override fun downloadModel(modelId: String) {
        modelsFlow.value = modelsFlow.value.map {
            if (it.spec.id == modelId) it.copy(
                installState = AiModelInstallState.INSTALLED,
                downloadProgress = 1f,
                localFilePath = "/tmp/${it.spec.fileName}",
            ) else it
        }
    }
    override fun cancelDownload(modelId: String) = Unit
    override fun deleteModel(modelId: String) {
        modelsFlow.value = modelsFlow.value.map {
            if (it.spec.id == modelId) it.copy(
                installState = AiModelInstallState.NOT_INSTALLED,
                downloadProgress = 0f,
                localFilePath = null,
            ) else it
        }
    }
    override fun getInstalledFile(modelId: String): File? = null
    override fun readInstalledShader(modelId: String): String? = null
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PictureLabViewModelTest {
    private val store = MemorySettings()
    private val aiManager = FakeAiModelManager()
    private fun TestScope.lab(device: DeviceHdrCapabilities = DeviceHdrCapabilities()) =
        PictureLabViewModel(
            settingsStore = store,
            hdrCapabilityChecker = object : HdrCapabilityChecker {
                override fun inspectDeviceCapabilities() = device
            },
            scope = backgroundScope,
            aiModelManager = aiManager,
        )

    @Test fun onlyInstalledAiModelsCanBeActivatedAndDeleteClearsActive() = runTest {
        val vm = lab()
        val targetId = AiModelCatalog.models.first().id

        // Uninstalled model cannot be activated
        vm.selectAiModel(targetId)
        runCurrent()
        assertNull(vm.uiState.value.aiState.activeModelId)
        assertFalse(vm.uiState.value.aiState.isProcessingActive)
        assertEquals("AI · OFF", vm.uiState.value.aiState.statusBadge)

        // After downloading, model can be activated and strength is bounded
        vm.downloadAiModel(targetId)
        vm.selectAiModel(targetId)
        vm.setAiStrength(120)
        runCurrent()
        assertEquals(targetId, vm.uiState.value.aiState.activeModelId)
        assertTrue(vm.uiState.value.aiState.isProcessingActive)
        assertEquals(100, vm.uiState.value.aiState.strengthPercent)

        // Deleting active model disables enhancement cleanly
        vm.deleteAiModel(targetId)
        runCurrent()
        assertNull(vm.uiState.value.aiState.activeModelId)
        assertFalse(vm.uiState.value.aiState.isProcessingActive)
        assertEquals("AI · OFF", vm.uiState.value.aiState.statusBadge)
    }

    @Test fun autoActivationOnlyAppliesToNewPictureLabDownloadsWithoutAnActiveModel() = runTest {
        val startupId = AiModelCatalog.models[0].id
        val downloadId = AiModelCatalog.models[1].id
        val laterId = AiModelCatalog.models[2].id
        aiManager.modelsFlow.value = aiManager.modelsFlow.value.map { status ->
            if (status.spec.id == startupId) status.copy(
                installState = AiModelInstallState.INSTALLED,
                downloadProgress = 1f,
                localFilePath = "/tmp/${status.spec.fileName}",
            ) else status
        }

        val vm = lab()
        runCurrent()
        assertNull(vm.uiState.value.aiState.activeModelId)

        vm.downloadAiModel(downloadId)
        runCurrent()
        assertEquals(downloadId, store.settingsFlow.value.activeAiModelId)

        vm.downloadAiModel(laterId)
        runCurrent()
        assertEquals(downloadId, store.settingsFlow.value.activeAiModelId)
    }

    @Test fun autoActivationPredicateRequiresAStartedInstalledDownloadAndNoActiveModel() {
        assertTrue(shouldAutoActivateDownloadedModel(true, true, false))
        assertFalse(shouldAutoActivateDownloadedModel(false, true, false))
        assertFalse(shouldAutoActivateDownloadedModel(true, false, false))
        assertFalse(shouldAutoActivateDownloadedModel(true, true, true))
    }

    @Test fun persistsEveryTheme() = runTest {
        val vm = lab()
        for (theme in RcThemeId.entries.reversed()) {
            vm.selectTheme(theme)
            runCurrent()
            assertEquals(theme, store.settingsFlow.value.themeId)
            assertEquals(theme, vm.uiState.value.settings.themeId)
        }
    }

    @Test fun sdrOnlyRejectsPassthrough() = runTest {
        val vm = lab()
        vm.selectHdrPreference(HdrModePreference.SDR_TONE_MAP)
        vm.selectHdrPreference(HdrModePreference.HDR_PASSTHROUGH)
        runCurrent()
        assertEquals(
            listOf(HdrModePreference.AUTO, HdrModePreference.SDR_TONE_MAP),
            vm.uiState.value.availableHdrModes,
        )
        assertEquals(HdrModePreference.SDR_TONE_MAP, store.settingsFlow.value.defaultHdrPreference)
    }

    @Test fun capabilityRequiresBothDecoderAndDisplay() = runTest {
        val vm = lab(DeviceHdrCapabilities(setOf(HdrFormat.HDR10, HdrFormat.HLG), setOf(HdrFormat.HLG)))
        runCurrent()
        assertTrue(vm.uiState.value.hdrStatusSummary.contains("HLG"))
        assertFalse(vm.uiState.value.hdrStatusSummary.contains("HDR10"))
        assertTrue(HdrModePreference.AUTO in vm.uiState.value.availableHdrModes)
        assertFalse(HdrModePreference.HDR_PASSTHROUGH in vm.uiState.value.availableHdrModes)
    }

    @Test fun persistsOrientationAndNetworkAndPreviewOptions() = runTest {
        val vm = lab()
        vm.selectOrientation(OrientationPreference.LANDSCAPE)
        vm.setSmbPrefetchEnabled(false)
        vm.setScrubPreviewEnabled(false)
        runCurrent()
        val saved = store.settingsFlow.value
        assertEquals(OrientationPreference.LANDSCAPE, saved.orientationPreference)
        assertFalse(saved.smbPrefetchEnabled)
        assertFalse(saved.scrubPreviewEnabled)
        assertEquals(saved, vm.uiState.value.settings)
    }

    @Test fun persistsPictureEnhancementsAndClampsSharpness() = runTest {
        val vm = lab()
        vm.setVividEnabled(true)
        vm.setSharpenEnabled(true)
        vm.setSharpnessPercent(140)
        vm.setUpscaleEnabled(true)
        runCurrent()
        assertTrue(store.settingsFlow.value.vividEnabled)
        assertTrue(store.settingsFlow.value.sharpenEnabled)
        assertEquals(100, store.settingsFlow.value.sharpnessPercent)
        assertTrue(store.settingsFlow.value.upscaleEnabled)
        assertEquals(store.settingsFlow.value, vm.uiState.value.settings)
    }

    @Test fun persistsUiStylesAndPermanentAlwaysOnOffLocks() = runTest {
        val vm = lab()
        val targetId = AiModelCatalog.models.first().id
        vm.downloadAiModel(targetId)
        vm.selectAiModel(targetId)
        runCurrent()
        assertTrue(vm.uiState.value.aiState.isProcessingActive)

        for (style in RcUiStyle.entries.reversed()) {
            vm.selectUiStyle(style)
            runCurrent()
            assertEquals(style, store.settingsFlow.value.uiStyle)
            assertEquals(style, vm.uiState.value.settings.uiStyle)
        }

        vm.setAiAlwaysOn(false)
        vm.setSdrAlwaysOn(false)
        runCurrent()
        assertFalse(store.settingsFlow.value.aiAlwaysOn)
        assertFalse(store.settingsFlow.value.sdrAlwaysOn)
        assertFalse(vm.uiState.value.aiState.isProcessingActive)
        assertEquals("AI · ALWAYS OFF", vm.uiState.value.aiState.statusBadge)

        vm.setAiAlwaysOn(true)
        vm.setSdrAlwaysOn(true)
        runCurrent()
        assertTrue(vm.uiState.value.aiState.isProcessingActive)
    }
}
