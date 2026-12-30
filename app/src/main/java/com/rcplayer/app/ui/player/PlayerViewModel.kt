package com.rcplayer.app.ui.player

import com.rcplayer.app.core.contracts.*
import com.rcplayer.app.core.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class PlayerUiState(
    val playback: PlaybackState,
    val queue: PlaybackQueue,
    val scrubPreviewEnabled: Boolean = false,
    val scrubPositionMs: Long? = null,
    val scrubPreviewBytes: ByteArray? = null,
    val isControlsLocked: Boolean = false,
    val isQueueDrawerOpen: Boolean = false,
    val upNextThumbnail: ByteArray? = null,
    val installedAiModels: List<AiModelStatus> = emptyList(),
    val activeAiModelId: String? = null,
    val aiStrengthPercent: Int = 80,
    val sleepTimerRemainingSec: Int? = null,
    val sleepTimerEndOfVideo: Boolean = false,
    val isSpeedBoosted: Boolean = false,
    val subtitleSize: SubtitleSizePreset = SubtitleSizePreset.MEDIUM,
    val backgroundAudioEnabled: Boolean = false,
)

class PlayerViewModel(
    private val playbackEngine: PlaybackEngine,
    private val playlistController: PlaylistController,
    private val thumbnailProvider: ThumbnailProvider,
    private val settingsStore: SettingsStore,
    private val scope: CoroutineScope,
    private val aiModelManager: AiModelManager? = null,
) {
    companion object {
        val speeds = listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f)
    }

    private val state = MutableStateFlow(PlayerUiState(playbackEngine.stateFlow.value, playlistController.queueFlow.value))
    val uiState = state.asStateFlow()
    private var sleepTimerJob: Job? = null
    private var preBoostSpeed = playbackEngine.stateFlow.value.speed
    @Volatile
    private var sdrAlwaysOn = true

    init {
        scope.launch {
            playbackEngine.stateFlow.collect { playback ->
                val id = playback.currentItem?.id
                val reason = playback.errorMessage
                val queue = playlistController.queueFlow.value
                if (id != null && reason != null && queue.currentItem?.id == id &&
                    queue.failedItemReasons[id] != reason
                ) {
                    playlistController.markItemFailed(id, reason)
                }
                val shouldFinishEndOfVideoTimer = state.value.sleepTimerEndOfVideo && (
                    playback.currentItem?.id != state.value.playback.currentItem?.id ||
                        playback.currentItem == null ||
                        (playback.durationMs > 0L && playback.positionMs >= playback.durationMs && !playback.isPlaying)
                    )
                if (shouldFinishEndOfVideoTimer) {
                    if (playback.isPlaying) playbackEngine.playPause()
                    sleepTimerJob?.cancel()
                }
                state.update {
                    if (playback.currentItem?.id != it.playback.currentItem?.id) {
                        it.copy(
                            playback = playback,
                            scrubPositionMs = null,
                            scrubPreviewBytes = null,
                            sleepTimerEndOfVideo = if (shouldFinishEndOfVideoTimer) false else it.sleepTimerEndOfVideo,
                        )
                    } else it.copy(
                        playback = playback,
                        sleepTimerEndOfVideo = if (shouldFinishEndOfVideoTimer) false else it.sleepTimerEndOfVideo,
                    )
                }
            }
        }
        val modelsSource = aiModelManager?.modelsFlow ?: MutableStateFlow(emptyList())
        scope.launch {
            combine(settingsStore.settingsFlow, modelsSource) { settings, models ->
                val installed = models.filter { it.isInstalled }
                val validActiveId = if (settings.aiAlwaysOn) {
                    settings.activeAiModelId?.takeIf { id -> installed.any { it.spec.id == id } }
                } else {
                    null
                }
                Triple(settings, installed, validActiveId)
            }.collect { (settings, installed, validActiveId) ->
                sdrAlwaysOn = settings.sdrAlwaysOn
                state.update {
                    val scrubChanged = it.scrubPreviewEnabled != settings.scrubPreviewEnabled
                    it.copy(
                        scrubPreviewEnabled = settings.scrubPreviewEnabled,
                        scrubPreviewBytes = if (scrubChanged) null else it.scrubPreviewBytes,
                        installedAiModels = installed,
                        activeAiModelId = validActiveId,
                        aiStrengthPercent = settings.aiStrengthPercent,
                        subtitleSize = settings.subtitleSize,
                        backgroundAudioEnabled = settings.backgroundAudioEnabled,
                    )
                }
            }
        }
        scope.launch {
            playlistController.queueFlow.onEach { queue ->
                state.update { previous ->
                    val thumbnail = previous.upNextThumbnail.takeIf { queue.nextItem == previous.queue.nextItem }
                    previous.copy(queue = queue, upNextThumbnail = thumbnail)
                }
            }.map { it.nextItem }.distinctUntilChanged().collectLatest { next ->
                if (next != null) {
                    val bytes = optionalImage { thumbnailProvider.getThumbnail(next) }
                    state.update { if (it.queue.nextItem == next) it.copy(upNextThumbnail = bytes) else it }
                }
            }
        }
        scope.launch {
            state.map { if (it.scrubPreviewEnabled && it.scrubPositionMs != null) it.playback.currentItem else null }
                .distinctUntilChanged().collectLatest { item ->
                    if (item == null) return@collectLatest
                    // Finish a frame during a continuous drag, skipping intermediate positions.
                    state.map { it.scrubPositionMs }.filterNotNull().distinctUntilChanged().collect { position ->
                        val bytes = optionalImage { thumbnailProvider.getScrubFrame(item, position) }
                        state.update {
                            if (it.playback.currentItem == item && it.scrubPreviewEnabled && it.scrubPositionMs != null)
                                it.copy(scrubPreviewBytes = bytes) else it
                        }
                    }
                }
        }
    }

    private suspend fun optionalImage(load: suspend () -> ByteArray?): ByteArray? = try {
        load().also { currentCoroutineContext().ensureActive() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    fun togglePlayPause() = playbackEngine.playPause()
    fun seekTo(positionMs: Long) = playbackEngine.seekTo(positionMs)
    fun seekBy(deltaMs: Long) = playbackEngine.seekBy(deltaMs)

    fun onScrubPreview(positionMs: Long) {
        state.update { it.copy(scrubPositionMs = positionMs) }
    }

    internal fun cancelScrub() {
        state.update { it.copy(scrubPositionMs = null, scrubPreviewBytes = null) }
    }

    fun onScrubFinished(positionMs: Long) {
        cancelScrub()
        seekTo(positionMs)
    }

    fun playNext() = playbackEngine.next()
    fun playPrevious() = playbackEngine.previous()

    fun selectQueueIndex(index: Int) {
        if (index !in playlistController.queueFlow.value.items.indices) return
        state.update { it.copy(isQueueDrawerOpen = false) }
        playbackEngine.selectQueueIndex(index)
    }

    fun cycleResizeMode() {
        val modes = ResizeMode.entries
        playbackEngine.setResizeMode(modes[(playbackEngine.stateFlow.value.resizeMode.ordinal + 1) % modes.size])
    }

    fun setResizeMode(mode: ResizeMode) = playbackEngine.setResizeMode(mode)

    fun cycleSpeed() = setSpeed(speeds[(speeds.indexOf(playbackEngine.stateFlow.value.speed) + 1) % speeds.size])
    fun setSpeed(speed: Float) = playbackEngine.setSpeed(speed)

    fun setSleepTimerMinutes(minutes: Int?) {
        sleepTimerJob?.cancel()
        if (minutes == null) {
            state.update { it.copy(sleepTimerRemainingSec = null, sleepTimerEndOfVideo = false) }
            return
        }
        val remaining = minutes.coerceIn(1, Int.MAX_VALUE / 60) * 60
        state.update { it.copy(sleepTimerRemainingSec = remaining, sleepTimerEndOfVideo = false) }
        sleepTimerJob = scope.launch {
            while (true) {
                delay(1_000)
                val next = (state.value.sleepTimerRemainingSec ?: break) - 1
                if (next <= 0) {
                    if (playbackEngine.stateFlow.value.isPlaying) playbackEngine.playPause()
                    state.update { it.copy(sleepTimerRemainingSec = null, sleepTimerEndOfVideo = false) }
                    break
                }
                state.update { it.copy(sleepTimerRemainingSec = next) }
            }
        }
    }

    fun setSleepTimerEndOfVideo() {
        sleepTimerJob?.cancel()
        val playback = playbackEngine.stateFlow.value
        val alreadyEnded = playback.currentItem == null ||
            (playback.durationMs > 0L && playback.positionMs >= playback.durationMs && !playback.isPlaying)
        if (alreadyEnded) {
            if (playback.isPlaying) playbackEngine.playPause()
            state.update { it.copy(sleepTimerRemainingSec = null, sleepTimerEndOfVideo = false) }
        } else {
            state.update { it.copy(sleepTimerRemainingSec = null, sleepTimerEndOfVideo = true) }
        }
    }

    fun startSpeedBoost() {
        if (!state.value.isSpeedBoosted) preBoostSpeed = playbackEngine.stateFlow.value.speed
        playbackEngine.setSpeed(2.0f)
        state.update { it.copy(isSpeedBoosted = true) }
    }

    fun stopSpeedBoost() {
        if (!state.value.isSpeedBoosted) return
        playbackEngine.setSpeed(preBoostSpeed)
        state.update { it.copy(isSpeedBoosted = false) }
    }

    fun cycleRepeatMode() {
        val modes = RepeatMode.entries
        val nextIndex = (playbackEngine.stateFlow.value.repeatMode.ordinal + 1) % modes.size
        setRepeatMode(modes[nextIndex])
    }

    fun setRepeatMode(mode: RepeatMode) = playbackEngine.setRepeatMode(mode)

    fun setAudioBoostDb(db: Int) = playbackEngine.setAudioBoostDb(db.coerceIn(0, 15))

    fun setAbLoopStart() = playbackEngine.setAbLoop(playbackEngine.stateFlow.value.positionMs, null)

    fun setAbLoopEnd() {
        val playback = playbackEngine.stateFlow.value
        val start = playback.abLoopStartMs ?: return
        if (playback.positionMs > start) playbackEngine.setAbLoop(start, playback.positionMs)
    }

    fun clearAbLoop() = playbackEngine.setAbLoop(null, null)

    fun setSubtitleSize(preset: SubtitleSizePreset) {
        scope.launch { settingsStore.setSubtitleSize(preset) }
    }

    fun setBackgroundAudioEnabled(enabled: Boolean) {
        scope.launch { settingsStore.setBackgroundAudioEnabled(enabled) }
    }

    fun loadExternalSubtitle(uri: String) = playbackEngine.loadExternalSubtitle(uri)
    fun selectAudioTrack(option: TrackOption) = playbackEngine.selectAudioTrack(option)
    fun selectSubtitleTrack(option: TrackOption?) = playbackEngine.selectSubtitleTrack(option)
    fun setHdrPreference(pref: HdrModePreference) {
        playbackEngine.setHdrPreference(pref)
        if (sdrAlwaysOn) {
            scope.launch { settingsStore.setDefaultHdrPreference(pref) }
        }
    }
    fun selectAiModel(modelId: String?) {
        if (modelId == null) {
            scope.launch { settingsStore.setActiveAiModelId(null) }
            return
        }
        if (state.value.installedAiModels.any { it.spec.id == modelId }) {
            scope.launch {
                settingsStore.setAiAlwaysOn(true)
                settingsStore.setActiveAiModelId(modelId)
            }
        }
    }
    fun setAiStrength(percent: Int) {
        scope.launch { settingsStore.setAiStrengthPercent(percent.coerceIn(0, 100)) }
    }
    fun retryPlayback() = playbackEngine.retryCurrent()

    fun toggleControlsLock() {
        state.update { it.copy(isControlsLocked = !it.isControlsLocked, isQueueDrawerOpen = false) }
    }

    fun toggleQueueDrawer() {
        state.update { if (it.isControlsLocked) it else it.copy(isQueueDrawerOpen = !it.isQueueDrawerOpen) }
    }
}
