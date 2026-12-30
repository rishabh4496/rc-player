package com.rcplayer.app.ui.lab

import com.rcplayer.app.core.contracts.HdrCapabilityChecker
import com.rcplayer.app.core.contracts.SettingsStore
import com.rcplayer.app.core.model.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class SettingsLabUiState(
    val settings: PlayerSettings,
    val deviceHdr: DeviceHdrCapabilities,
    val availableHdrModes: List<HdrModePreference>,
    val hdrStatusSummary: String,
    val aiState: AiEnhancementUiState,
    val savedSharesCount: Int,
)

class PictureLabViewModel(
    private val settingsStore: SettingsStore,
    private val hdrCapabilityChecker: HdrCapabilityChecker,
    private val scope: CoroutineScope,
) {
    private val device = hdrCapabilityChecker.inspectDeviceCapabilities()
    private val modes = if (device.supportsAnyHdr) HdrModePreference.entries
        else listOf(HdrModePreference.SDR_TONE_MAP)
    private val summary = if (device.supportsAnyHdr) {
        "Supported · " + device.effectiveSupportedHdrFormats.joinToString { it.label }
    } else "SDR only · HDR unavailable"
    private val ai = MutableStateFlow(AiEnhancementUiState())
    private val initial = SettingsLabUiState(PlayerSettings(), device, modes, summary, ai.value, 0)

    val uiState = combine(settingsStore.settingsFlow, settingsStore.savedSharesFlow, ai) { settings, shares, state ->
        initial.copy(settings = settings, savedSharesCount = shares.size, aiState = state)
    }.stateIn(scope, SharingStarted.Eagerly, initial)

    fun selectTheme(themeId: RcThemeId) {
        scope.launch { settingsStore.setTheme(themeId) }
    }

    fun selectOrientation(pref: OrientationPreference) {
        scope.launch { settingsStore.setOrientationPreference(pref) }
    }

    fun selectHdrPreference(pref: HdrModePreference) {
        if (pref in modes) scope.launch { settingsStore.setDefaultHdrPreference(pref) }
    }

    fun setSmbPrefetchEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setSmbPrefetchEnabled(enabled) }
    }

    fun setScrubPreviewEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setScrubPreviewEnabled(enabled) }
    }

    fun selectAiPreset(preset: AiModelPreset) {
        ai.update { it.copy(selectedPreset = preset, isProcessingActive = false) }
    }

    fun setAiStrength(percent: Int) {
        ai.update { it.copy(strengthPercent = percent.coerceIn(0, 100), isProcessingActive = false) }
    }
}
