package com.rcplayer.app.ui.lab

import com.rcplayer.app.core.contracts.AiModelManager
import com.rcplayer.app.core.contracts.HdrCapabilityChecker
import com.rcplayer.app.core.contracts.SettingsStore
import com.rcplayer.app.core.model.AiEnhancementUiState
import com.rcplayer.app.core.model.AiModelCatalog
import com.rcplayer.app.core.model.AiModelInstallState
import com.rcplayer.app.core.model.AiModelStatus
import com.rcplayer.app.core.model.DecoderEngineSnapshot
import com.rcplayer.app.core.model.DecoderMode
import com.rcplayer.app.core.model.DeviceHdrCapabilities
import com.rcplayer.app.core.model.EngineLogEntry
import com.rcplayer.app.core.model.HdrModePreference
import com.rcplayer.app.core.model.OrientationPreference
import com.rcplayer.app.core.model.PlayerSettings
import com.rcplayer.app.core.model.RcThemeId
import com.rcplayer.app.core.model.RcUiStyle
import com.rcplayer.app.core.model.SubtitleSizePreset
import com.rcplayer.app.player.DecoderCapabilityInspector
import com.rcplayer.app.player.PlaybackEngineLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import java.io.File

data class SettingsLabUiState(
    val settings: PlayerSettings,
    val deviceHdr: DeviceHdrCapabilities,
    val availableHdrModes: List<HdrModePreference>,
    val hdrStatusSummary: String,
    val aiState: AiEnhancementUiState,
    val savedSharesCount: Int,
    val tmdbArtworkEnabled: Boolean = false,
    val decoderSnapshot: DecoderEngineSnapshot = DecoderEngineSnapshot(),
    val engineLogs: List<EngineLogEntry> = emptyList(),
)

private object EmptyDecoderCapabilityInspector : DecoderCapabilityInspector {
    override fun inspect(): DecoderEngineSnapshot = DecoderEngineSnapshot()
}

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
    private val savedHostsCountFlow: Flow<Int> = settingsStore.savedSharesFlow.map { it.size },
    private val decoderCapabilityInspector: DecoderCapabilityInspector = EmptyDecoderCapabilityInspector,
    private val engineLogger: PlaybackEngineLogger = PlaybackEngineLogger(emitToLogcat = false),
) {
    private val downloadsStartedHere = mutableSetOf<String>()
    private val activeAiModelMutation = Mutex()
    private var sharpnessPersistJob: Job? = null
    private val device = hdrCapabilityChecker.inspectDeviceCapabilities()
    private val decoderSnapshotFlow = MutableStateFlow(DecoderEngineSnapshot())
    private val modes = listOf(HdrModePreference.AUTO, HdrModePreference.HDR_REMASTER)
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
        savedHostsCountFlow,
        aiModelManager.modelsFlow,
        decoderSnapshotFlow,
        engineLogger.entries,
    ) { settings, savedHostsCount, models, decoderSnapshot, engineLogs ->
        val selectedInstalled = if (settings.aiAlwaysOn) {
            settings.activeAiModelId?.let { id ->
                models.firstOrNull { it.spec.id == id && it.isInstalled }
            }
        } else {
            null
        }
        val selectedId = selectedInstalled?.spec?.id
        val badge = when {
            !settings.aiAlwaysOn -> "AI · ALWAYS OFF"
            selectedInstalled != null -> "AI · ${selectedInstalled.spec.shortName} · READY · ${settings.aiStrengthPercent}%"
            else -> "AI · OFF"
        }
        initial.copy(
            settings = settings,
            savedSharesCount = savedHostsCount,
            tmdbArtworkEnabled = settings.tmdbArtworkEnabled,
            decoderSnapshot = decoderSnapshot,
            engineLogs = engineLogs,
            aiState = AiEnhancementUiState(
                models = models,
                activeModelId = selectedId,
                strengthPercent = settings.aiStrengthPercent,
                // Settings/PictureLab has no playback engine observation, so never claim live GPU processing.
                isProcessingActive = false,
                statusBadge = badge,
            ),
        )
    }.stateIn(scope, SharingStarted.Eagerly, initial)

    init {
        scope.launch(kotlinx.coroutines.Dispatchers.Default) {
            decoderSnapshotFlow.value = runCatching { decoderCapabilityInspector.inspect() }
                .getOrDefault(DecoderEngineSnapshot())
        }
        scope.launch {
            aiModelManager.modelsFlow.collect { models ->
                val finished = downloadsStartedHere.filter { id ->
                    models.any { it.spec.id == id && it.isInstalled }
                }
                if (finished.isNotEmpty()) {
                    downloadsStartedHere.removeAll(finished.toSet())
                    val activateId = finished.last()
                    if (shouldAutoActivateDownloadedModel(
                            downloadStartedHere = true,
                            downloadFinishedInstalled = true,
                        )
                    ) {
                        activeAiModelMutation.withLock {
                            // Deletion and selection share this lock. Recheck after acquiring it so
                            // a completed download that was deleted while waiting cannot be revived.
                            val stillInstalled = aiModelManager.modelsFlow.value.any {
                                it.spec.id == activateId && it.isInstalled
                            }
                            if (stillInstalled) {
                                // The user explicitly downloaded this shader pack, so make it the
                                // active one and guarantee the master switch is on.
                                settingsStore.setAiAlwaysOn(true)
                                settingsStore.setActiveAiModelId(activateId)
                            }
                        }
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
        val bounded = percent.coerceIn(0, 100)
        sharpnessPersistJob?.cancel()
        sharpnessPersistJob = scope.launch {
            delay(250)
            settingsStore.setSharpnessPercent(bounded)
        }
    }

    fun commitSharpnessPercent(percent: Int) {
        sharpnessPersistJob?.cancel()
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

    fun setHdrRemasterStrength(percent: Int) {
        scope.launch { settingsStore.setHdrRemasterStrengthPercent(percent.coerceIn(0, 100)) }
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

    fun setMatchRefreshRate(enabled: Boolean) {
        scope.launch { settingsStore.setMatchRefreshRate(enabled) }
    }

    fun setBackgroundAudioEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setBackgroundAudioEnabled(enabled) }
    }

    fun setTmdbApiKey(apiKey: String?) {
        scope.launch { settingsStore.setTmdbApiKey(apiKey) }
    }

    fun setGesturesEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setGesturesEnabled(enabled) }
    }

    fun setBrightnessGestureEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setBrightnessGestureEnabled(enabled) }
    }

    fun setVolumeGestureEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setVolumeGestureEnabled(enabled) }
    }

    fun setVolumeBoostGestureEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setVolumeBoostGestureEnabled(enabled) }
    }

    fun setSeekGestureEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setSeekGestureEnabled(enabled) }
    }

    fun setDoubleTapSeekEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setDoubleTapSeekEnabled(enabled) }
    }

    fun setPinchZoomEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setPinchZoomEnabled(enabled) }
    }

    fun setLongPressSpeedEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setLongPressSpeedEnabled(enabled) }
    }

    fun setDoubleTapSeekSeconds(seconds: Int) {
        scope.launch { settingsStore.setDoubleTapSeekSeconds(seconds.coerceIn(1, 120)) }
    }

    fun setLongPressSpeed(speed: Float) {
        scope.launch { settingsStore.setLongPressSpeed(speed.coerceIn(1f, 4f)) }
    }

    fun setSeekSensitivity(sensitivity: com.rcplayer.app.core.model.GestureSensitivity) {
        scope.launch { settingsStore.setSeekSensitivity(sensitivity) }
    }

    fun setSeekSensitivityPercent(percent: Int) {
        scope.launch { settingsStore.setSeekSensitivityPercent(percent.coerceIn(25, 300)) }
    }

    fun setDecoderMode(mode: DecoderMode) {
        scope.launch { settingsStore.setDecoderMode(mode) }
    }

    fun setFfmpegVideoDecoderEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setFfmpegVideoDecoderEnabled(enabled) }
    }

    fun setFfmpegAudioDecoderEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setFfmpegAudioDecoderEnabled(enabled) }
    }

    fun setFfmpegReaderFallbackEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setFfmpegReaderFallbackEnabled(enabled) }
    }

    fun setEngineLoggingEnabled(enabled: Boolean) {
        engineLogger.setEnabled(enabled)
        scope.launch { settingsStore.setEngineLoggingEnabled(enabled) }
    }

    fun clearEngineLogs() {
        engineLogger.clear()
    }

    fun exportEngineLogs(): String {
        val snap = uiState.value.decoderSnapshot
        val settings = uiState.value.settings
        val header = buildString {
            append("RC Player Engine Log · mode=${settings.decoderMode.label}")
            append(" · ffVideo=${settings.ffmpegVideoDecoderEnabled}")
            append(" · ffAudio=${settings.ffmpegAudioDecoderEnabled}")
            append(" · ffReader=${settings.ffmpegReaderFallbackEnabled}")
            if (snap.ffmpegAvailable) {
                append(" · FFmpeg ${snap.ffmpegVersion ?: "built-in"}")
            }
        }
        return engineLogger.exportText(header)
    }

    fun selectAiModel(modelId: String?) {
        if (modelId == null) {
            scope.launch {
                activeAiModelMutation.withLock { settingsStore.setActiveAiModelId(null) }
            }
            return
        }
        scope.launch {
            activeAiModelMutation.withLock {
                val status = aiModelManager.modelsFlow.value.firstOrNull { it.spec.id == modelId }
                if (status?.isInstalled == true) {
                    // Selecting a shader pack always guarantees the master switch is on.
                    settingsStore.setAiAlwaysOn(true)
                    settingsStore.setActiveAiModelId(modelId)
                }
            }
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
        scope.launch {
            activeAiModelMutation.withLock {
                downloadsStartedHere.remove(modelId)
                aiModelManager.deleteModel(modelId)
                settingsStore.clearActiveAiModelIf(modelId)
            }
        }
    }
}

internal fun shouldAutoActivateDownloadedModel(
    downloadStartedHere: Boolean,
    downloadFinishedInstalled: Boolean,
): Boolean = downloadStartedHere && downloadFinishedInstalled
