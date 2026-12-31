package com.rcplayer.app.ui.lab

import com.rcplayer.app.core.contracts.*
import com.rcplayer.app.core.model.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

internal class MemorySettings : SettingsStore {
    override val settingsFlow = MutableStateFlow(PlayerSettings())
    override val savedSharesFlow = MutableStateFlow(emptyList<SmbShareConfig>())
    override val resumePositionsFlow = MutableStateFlow(emptyMap<String, Long>())
    var beforeActiveModelWrite: suspend (String?) -> Unit = {}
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
    override suspend fun setHdrRemasterStrengthPercent(percent: Int) {
        settingsFlow.value = settingsFlow.value.copy(hdrRemasterStrengthPercent = percent.coerceIn(0, 100))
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
        beforeActiveModelWrite(modelId)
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

        // After downloading, model can be selected/marked ready without claiming live GPU processing,
        // and strength is bounded.
        vm.downloadAiModel(targetId)
        vm.selectAiModel(targetId)
        vm.setAiStrength(120)
        runCurrent()
        val targetSpec = AiModelCatalog.models.first()
        assertEquals(targetId, vm.uiState.value.aiState.activeModelId)
        assertEquals(targetSpec, vm.uiState.value.aiState.activeModel)
        assertFalse(vm.uiState.value.aiState.isProcessingActive)
        assertEquals("AI · ${targetSpec.shortName} · READY · 100%", vm.uiState.value.aiState.statusBadge)
        assertEquals(100, vm.uiState.value.aiState.strengthPercent)

        // Deleting active model disables enhancement cleanly
        vm.deleteAiModel(targetId)
        runCurrent()
        assertNull(vm.uiState.value.aiState.activeModelId)
        assertFalse(vm.uiState.value.aiState.isProcessingActive)
        assertEquals("AI · OFF", vm.uiState.value.aiState.statusBadge)
    }

    @Test fun autoActivationOnlyAppliesToNewPictureLabDownloadsAndReplacesPreviousActive() = runTest {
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
        store.setAiAlwaysOn(false)

        vm.downloadAiModel(downloadId)
        runCurrent()
        assertEquals(downloadId, store.settingsFlow.value.activeAiModelId)
        assertTrue(store.settingsFlow.value.aiAlwaysOn)

        store.setAiAlwaysOn(false)
        vm.downloadAiModel(laterId)
        runCurrent()
        assertEquals(laterId, store.settingsFlow.value.activeAiModelId)
        assertTrue(store.settingsFlow.value.aiAlwaysOn)
    }

    @Test fun autoActivationPredicateRequiresAStartedAndFinishedDownload() {
        assertTrue(shouldAutoActivateDownloadedModel(true, true))
        assertFalse(shouldAutoActivateDownloadedModel(false, true))
        assertFalse(shouldAutoActivateDownloadedModel(true, false))
    }

    @Test fun deletingDuringAutoActivationCannotLeaveDeletedModelSelected() = runTest {
        val targetId = AiModelCatalog.models.first().id
        val activationStarted = CompletableDeferred<Unit>()
        val finishActivation = CompletableDeferred<Unit>()
        store.beforeActiveModelWrite = { requestedId ->
            if (requestedId == targetId && !activationStarted.isCompleted) {
                activationStarted.complete(Unit)
                finishActivation.await()
            }
        }

        val vm = lab()
        vm.downloadAiModel(targetId)
        runCurrent()
        assertTrue(activationStarted.isCompleted)
        assertTrue(aiManager.modelsFlow.value.any { it.spec.id == targetId && it.isInstalled })

        // The delete waits behind the active-model update, then removes the model and clears its ID.
        vm.deleteAiModel(targetId)
        runCurrent()
        finishActivation.complete(Unit)
        runCurrent()

        assertFalse(aiManager.modelsFlow.value.any { it.spec.id == targetId && it.isInstalled })
        assertNull(store.settingsFlow.value.activeAiModelId)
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

    @Test fun sdrOnlyRejectsLegacyPassthroughAndOffersHdrRemaster() = runTest {
        val vm = lab()
        vm.selectHdrPreference(HdrModePreference.HDR_REMASTER)
        vm.selectHdrPreference(HdrModePreference.HDR_PASSTHROUGH)
        vm.setHdrRemasterStrength(140)
        runCurrent()
        assertEquals(
            listOf(HdrModePreference.AUTO, HdrModePreference.HDR_REMASTER),
            vm.uiState.value.availableHdrModes,
        )
        assertEquals(HdrModePreference.HDR_REMASTER, store.settingsFlow.value.defaultHdrPreference)
        assertEquals(100, store.settingsFlow.value.hdrRemasterStrengthPercent)
        assertEquals(store.settingsFlow.value, vm.uiState.value.settings)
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
        advanceTimeBy(250)
        runCurrent()
        assertTrue(store.settingsFlow.value.vividEnabled)
        assertTrue(store.settingsFlow.value.sharpenEnabled)
        assertEquals(100, store.settingsFlow.value.sharpnessPercent)
        assertTrue(store.settingsFlow.value.upscaleEnabled)
        assertEquals(store.settingsFlow.value, vm.uiState.value.settings)
    }

    @Test fun persistsUiStylesAndPermanentAlwaysOnOffLocks() = runTest {
        val vm = lab()
        val targetSpec = AiModelCatalog.models.first()
        val targetId = targetSpec.id
        vm.downloadAiModel(targetId)
        vm.selectAiModel(targetId)
        runCurrent()
        assertEquals(targetId, vm.uiState.value.aiState.activeModelId)
        assertFalse(vm.uiState.value.aiState.isProcessingActive)
        assertEquals("AI · ${targetSpec.shortName} · READY · 80%", vm.uiState.value.aiState.statusBadge)

        for (style in RcUiStyle.entries.reversed()) {
            vm.selectUiStyle(style)
            runCurrent()
            assertEquals(style, store.settingsFlow.value.uiStyle)
            assertEquals(style, vm.uiState.value.settings.uiStyle)
        }

        vm.setAiAlwaysOn(false)
        runCurrent()
        assertFalse(store.settingsFlow.value.aiAlwaysOn)
        assertNull(vm.uiState.value.aiState.activeModelId)
        assertFalse(vm.uiState.value.aiState.isProcessingActive)
        assertEquals("AI · ALWAYS OFF", vm.uiState.value.aiState.statusBadge)

        vm.setAiAlwaysOn(true)
        runCurrent()
        assertEquals(targetId, vm.uiState.value.aiState.activeModelId)
        assertFalse(vm.uiState.value.aiState.isProcessingActive)
        assertEquals("AI · ${targetSpec.shortName} · READY · 80%", vm.uiState.value.aiState.statusBadge)
    }

    @Test fun aiSelectionLabelsDescribeReadySelectionWithoutClaimingLiveGpu() = runTest {
        val vm = lab()
        val targetSpec = AiModelCatalog.models.first()

        // Idle unselected state
        runCurrent()
        assertFalse(isAiStrengthControlEnabled(vm.uiState.value.aiState, vm.uiState.value.settings.aiAlwaysOn))
        assertEquals("SELECT MODEL", aiStrengthSelectionTag(vm.uiState.value.aiState, vm.uiState.value.settings.aiAlwaysOn))
        assertEquals("READY", aiModelRowStatusTag(isSelected = false))

        // Installed & selected state keeps strength slider usable while reporting ready/selected, not live GPU
        vm.downloadAiModel(targetSpec.id)
        vm.selectAiModel(targetSpec.id)
        vm.setAiStrength(65)
        runCurrent()
        val selectedAi = vm.uiState.value.aiState
        assertFalse(selectedAi.isProcessingActive)
        assertEquals("AI · ${targetSpec.shortName} · READY · 65%", selectedAi.statusBadge)
        assertFalse(selectedAi.statusBadge.contains("ACTIVE"))
        assertFalse(selectedAi.statusBadge.contains("LIVE"))
        assertTrue(isAiStrengthControlEnabled(selectedAi, vm.uiState.value.settings.aiAlwaysOn))
        assertEquals("READY FOR PLAYBACK", aiStrengthSelectionTag(selectedAi, vm.uiState.value.settings.aiAlwaysOn))
        assertEquals("SELECTED", aiModelRowStatusTag(isSelected = true))

        // AI Always Off disables strength control and labels cleanly
        vm.setAiAlwaysOn(false)
        runCurrent()
        val disabledAi = vm.uiState.value.aiState
        assertFalse(disabledAi.isProcessingActive)
        assertFalse(isAiStrengthControlEnabled(disabledAi, vm.uiState.value.settings.aiAlwaysOn))
        assertEquals("AI ALWAYS OFF", aiStrengthSelectionTag(disabledAi, vm.uiState.value.settings.aiAlwaysOn))
    }
}
