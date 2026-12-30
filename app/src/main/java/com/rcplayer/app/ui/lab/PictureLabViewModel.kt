package com.rcplayer.app.ui.lab

import com.rcplayer.app.core.contracts.AiModelManager
import com.rcplayer.app.core.contracts.HdrCapabilityChecker
import com.rcplayer.app.core.contracts.SettingsStore
import com.rcplayer.app.core.model.AiEnhancementUiState
import com.rcplayer.app.core.model.AiModelCatalog
import com.rcplayer.app.core.model.AiModelInstallState
import com.rcplayer.app.core.model.AiModelStatus
import com.rcplayer.app.core.model.DeviceHdrCapabilities
import com.rcplayer.app.core.model.HdrModePreference
import com.rcplayer.app.core.model.OrientationPreference
import com.rcplayer.app.core.model.PlayerSettings
import com.rcplayer.app.core.model.RcThemeId
import com.rcplayer.app.core.model.RcUiStyle
import com.rcplayer.app.core.model.SubtitleSizePreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

data class SettingsLabUiState(
    val settings: PlayerSettings,
    val deviceHdr: DeviceHdrCapabilities,
    val availableHdrModes: List<HdrModePreference>,
    val hdrStatusSummary: String,
    val aiState: AiEnhancementUiState,
    val savedSharesCount: Int,
)

private object EmptyAiModelManager : AiModelManager {
    override val modelsFlow: StateFlow<List<AiModelStatus>> =
        MutableStateFlow(AiModelCatalog.models.map { AiModelStatus(it) })
    override fun refreshInstalled() = Unit
    override fun downloadModel(modelId: String) = Unit
    override fun cancelDownload(modelId: String) = Unit
    override fun deleteModel(modelId: String) = Unit
    override fun getInstalledFile(modelId: String): File? = null
    override fun readInstalledShader(modelId: String): String? = null
}

class PictureLabViewModel(
    private val settingsStore: SettingsStore,
    private val hdrCapabilityChecker: HdrCapabilityChecker,
    private val scope: CoroutineScope,
    private val aiModelManager: AiModelManager = EmptyAiModelManager,
) {
    private val downloadsStartedHere = mutableSetOf<String>()
    private val device = hdrCapabilityChecker.inspectDeviceCapabilities()
    private val modes = listOf(HdrModePreference.AUTO, HdrModePreference.SDR_TONE_MAP)
    private val summary = if (device.supportsAnyHdr) {
        "Supported · " + device.effectiveSupportedHdrFormats.joinToString { it.label }
    } else {
        "SDR display · Auto uses SDR output"
    }
    private val initial = SettingsLabUiState(
        settings = PlayerSettings(),
        deviceHdr = device,
        availableHdrModes = modes,
        hdrStatusSummary = summary,
        aiState = AiEnhancementUiState(),
        savedSharesCount = 0,
    )

    val uiState = combine(
        settingsStore.settingsFlow,
        settingsStore.savedSharesFlow,
        aiModelManager.modelsFlow,
    ) { settings, shares, models ->
        val activeInstalled = if (settings.aiAlwaysOn) {
            settings.activeAiModelId?.let { id ->
                models.firstOrNull { it.spec.id == id && it.isInstalled }
            }
        } else {
            null
        }
        val activeId = activeInstalled?.spec?.id
        val badge = when {
            !settings.aiAlwaysOn -> "AI · ALWAYS OFF"
            activeInstalled != null -> "AI · ${activeInstalled.spec.shortName} · ${settings.aiStrengthPercent}%"
            else -> "AI · OFF"
        }
        initial.copy(
            settings = settings,
            savedSharesCount = shares.size,
            aiState = AiEnhancementUiState(
                models = models,
                activeModelId = activeId,
                strengthPercent = settings.aiStrengthPercent,
                isProcessingActive = activeInstalled != null,
                statusBadge = badge,
            ),
        )
    }.stateIn(scope, SharingStarted.Eagerly, initial)

    init {
        scope.launch {
            aiModelManager.modelsFlow.collect { models ->
                val finished = downloadsStartedHere.filter { id ->
                    models.any { it.spec.id == id && it.isInstalled }
                }
                for (id in finished) {
                    downloadsStartedHere.remove(id)
                    val settings = uiState.value.settings
                    val activeModelInstalled = settings.activeAiModelId?.let { activeId ->
                        models.any { it.spec.id == activeId && it.isInstalled }
                    } == true
                    if (shouldAutoActivateDownloadedModel(
                            downloadStartedHere = true,
                            downloadFinishedInstalled = true,
                            hasActiveModel = activeModelInstalled,
                        )
                    ) {
                        settingsStore.setActiveAiModelId(id)
                    }
                }
                downloadsStartedHere.removeAll { id ->
                    models.any {
                        it.spec.id == id && it.installState in setOf(
                            AiModelInstallState.NOT_INSTALLED,
                            AiModelInstallState.FAILED,
                        )
                    }
                }
            }
        }
    }

    fun selectTheme(themeId: RcThemeId) {
        scope.launch { settingsStore.setTheme(themeId) }
    }

    fun selectUiStyle(uiStyle: RcUiStyle) {
        scope.launch { settingsStore.setUiStyle(uiStyle) }
    }

    fun setSdrAlwaysOn(enabled: Boolean) {
        scope.launch { settingsStore.setSdrAlwaysOn(enabled) }
    }

    fun setAiAlwaysOn(enabled: Boolean) {
        scope.launch { settingsStore.setAiAlwaysOn(enabled) }
    }

    fun setVividEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setVividEnabled(enabled) }
    }

    fun setSharpenEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setSharpenEnabled(enabled) }
    }

    fun setSharpnessPercent(percent: Int) {
        scope.launch { settingsStore.setSharpnessPercent(percent.coerceIn(0, 100)) }
    }

    fun setUpscaleEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setUpscaleEnabled(enabled) }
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

    fun selectSubtitleSize(preset: SubtitleSizePreset) {
        scope.launch { settingsStore.setSubtitleSize(preset) }
    }

    fun setBackgroundAudioEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setBackgroundAudioEnabled(enabled) }
    }

    fun selectAiModel(modelId: String?) {
        if (modelId == null) {
            scope.launch { settingsStore.setActiveAiModelId(null) }
            return
        }
        val status = aiModelManager.modelsFlow.value.firstOrNull { it.spec.id == modelId }
        if (status?.isInstalled == true) {
            scope.launch { settingsStore.setActiveAiModelId(modelId) }
        }
    }

    fun setAiStrength(percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        scope.launch { settingsStore.setAiStrengthPercent(clamped) }
    }

    fun downloadAiModel(modelId: String) {
        val status = aiModelManager.modelsFlow.value.firstOrNull { it.spec.id == modelId }
        if (status?.installState == AiModelInstallState.NOT_INSTALLED ||
            status?.installState == AiModelInstallState.FAILED
        ) {
            downloadsStartedHere.add(modelId)
        }
        aiModelManager.downloadModel(modelId)
    }

    fun cancelAiDownload(modelId: String) {
        downloadsStartedHere.remove(modelId)
        aiModelManager.cancelDownload(modelId)
    }

    fun deleteAiModel(modelId: String) {
        downloadsStartedHere.remove(modelId)
        aiModelManager.deleteModel(modelId)
        if (uiState.value.settings.activeAiModelId == modelId) {
            scope.launch { settingsStore.setActiveAiModelId(null) }
        }
    }
}

internal fun shouldAutoActivateDownloadedModel(
    downloadStartedHere: Boolean,
    downloadFinishedInstalled: Boolean,
    hasActiveModel: Boolean,
): Boolean = downloadStartedHere && downloadFinishedInstalled && !hasActiveModel
