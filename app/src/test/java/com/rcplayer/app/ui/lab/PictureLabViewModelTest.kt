package com.rcplayer.app.ui.lab

import com.rcplayer.app.core.contracts.*
import com.rcplayer.app.core.model.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

internal class MemorySettings : SettingsStore {
    override val settingsFlow = MutableStateFlow(PlayerSettings())
    override val savedSharesFlow = MutableStateFlow(emptyList<SmbShareConfig>())
    override val resumePositionsFlow = MutableStateFlow(emptyMap<String, Long>())
    override suspend fun setTheme(themeId: RcThemeId) {
        settingsFlow.value = settingsFlow.value.copy(themeId = themeId)
    }
    override suspend fun setOrientationPreference(preference: OrientationPreference) {
        settingsFlow.value = settingsFlow.value.copy(orientationPreference = preference)
    }
    override suspend fun setDefaultHdrPreference(preference: HdrModePreference) {
        settingsFlow.value = settingsFlow.value.copy(defaultHdrPreference = preference)
    }
    override suspend fun setSmbPrefetchEnabled(enabled: Boolean) {
        settingsFlow.value = settingsFlow.value.copy(smbPrefetchEnabled = enabled)
    }
    override suspend fun setScrubPreviewEnabled(enabled: Boolean) {
        settingsFlow.value = settingsFlow.value.copy(scrubPreviewEnabled = enabled)
    }
    override suspend fun saveSmbShare(config: SmbShareConfig) = error("unused")
    override suspend fun deleteSmbShare(shareId: String) = error("unused")
    override suspend fun saveResumePosition(videoId: String, positionMs: Long) = error("unused")
    override suspend fun getResumePosition(videoId: String): Long = error("unused")
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PictureLabViewModelTest {
    private val store = MemorySettings()
    private fun TestScope.lab(device: DeviceHdrCapabilities = DeviceHdrCapabilities()) =
        PictureLabViewModel(store, object : HdrCapabilityChecker {
            override fun inspectDeviceCapabilities() = device
        }, backgroundScope)

    @Test fun aiNeverProcessesAndStrengthIsBounded() = runTest {
        val vm = lab()
        for (preset in AiModelPreset.entries) {
            vm.selectAiPreset(preset)
            runCurrent()
            assertEquals(preset, vm.uiState.value.aiState.selectedPreset)
            assertFalse(vm.uiState.value.aiState.isProcessingActive)
            for ((input, expected) in listOf(-5 to 0, 35 to 35, 101 to 100)) {
                vm.setAiStrength(input)
                runCurrent()
                val ai = vm.uiState.value.aiState
                assertEquals(expected, ai.strengthPercent)
                assertFalse(ai.isProcessingActive)
                assertEquals("NOT ACTIVE", ai.badgeText)
                assertEquals("UI ONLY", ai.itemBadgeText)
            }
        }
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
        assertEquals(listOf(HdrModePreference.SDR_TONE_MAP), vm.uiState.value.availableHdrModes)
        assertEquals(HdrModePreference.SDR_TONE_MAP, store.settingsFlow.value.defaultHdrPreference)
    }

    @Test fun capabilityRequiresBothDecoderAndDisplay() = runTest {
        val vm = lab(DeviceHdrCapabilities(setOf(HdrFormat.HDR10, HdrFormat.HLG), setOf(HdrFormat.HLG)))
        runCurrent()
        assertTrue(vm.uiState.value.hdrStatusSummary.contains("HLG"))
        assertFalse(vm.uiState.value.hdrStatusSummary.contains("HDR10"))
        assertTrue(HdrModePreference.HDR_PASSTHROUGH in vm.uiState.value.availableHdrModes)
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
}
