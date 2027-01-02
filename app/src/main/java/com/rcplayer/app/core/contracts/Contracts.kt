package com.rcplayer.app.core.contracts

import android.net.Uri
import com.rcplayer.app.core.model.AiModelSpec
import com.rcplayer.app.core.model.AiModelStatus
import com.rcplayer.app.core.model.BrowserGroupMode
import com.rcplayer.app.core.model.BrowserSortField
import com.rcplayer.app.core.model.BrowserSortOrder
import com.rcplayer.app.core.model.BrowserViewMode
import com.rcplayer.app.core.model.ComparisonMode
import com.rcplayer.app.core.model.DecoderMode
import com.rcplayer.app.core.model.DeviceHdrCapabilities
import com.rcplayer.app.core.model.EqPreset
import com.rcplayer.app.core.model.GestureSensitivity
import com.rcplayer.app.core.model.HdrModePreference
import com.rcplayer.app.core.model.OnlineSubtitleCandidate
import com.rcplayer.app.core.model.OrientationPreference
import com.rcplayer.app.core.model.PlaybackQueue
import com.rcplayer.app.core.model.PlaybackState
import com.rcplayer.app.core.model.PlayerSettings
import com.rcplayer.app.core.model.RcThemeId
import com.rcplayer.app.core.model.RcUiStyle
import com.rcplayer.app.core.model.RepeatMode
import com.rcplayer.app.core.model.ResizeMode
import com.rcplayer.app.core.model.SmbEntry
import com.rcplayer.app.core.model.SmbShareConfig
import com.rcplayer.app.core.model.SubtitleSizePreset
import com.rcplayer.app.core.model.TrackOption
import com.rcplayer.app.core.model.VideoItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import java.io.File

interface SettingsStore {
    val settingsFlow: Flow<PlayerSettings>
    val savedSharesFlow: Flow<List<SmbShareConfig>>
    val resumePositionsFlow: Flow<Map<String, Long>>

    suspend fun setTheme(themeId: RcThemeId)
    suspend fun setUiStyle(uiStyle: RcUiStyle)
    suspend fun setOrientationPreference(preference: OrientationPreference)
    suspend fun setDefaultHdrPreference(preference: HdrModePreference)
    suspend fun setHdrRemasterStrengthPercent(percent: Int) {}
    suspend fun setSdrAlwaysOn(enabled: Boolean)
    suspend fun setAiAlwaysOn(enabled: Boolean)
    suspend fun setVividEnabled(enabled: Boolean) {}
    suspend fun setSharpenEnabled(enabled: Boolean) {}
    suspend fun setSharpnessPercent(percent: Int) {}
    suspend fun setUpscaleEnabled(enabled: Boolean) {}
    suspend fun setSmbPrefetchEnabled(enabled: Boolean)
    suspend fun setScrubPreviewEnabled(enabled: Boolean)
    suspend fun setActiveAiModelId(modelId: String?)
    suspend fun clearActiveAiModelIf(modelId: String) {
        if (settingsFlow.first().activeAiModelId == modelId) setActiveAiModelId(null)
    }
    suspend fun setAiStrengthPercent(percent: Int)
    suspend fun setSubtitleSize(preset: SubtitleSizePreset) {}
    suspend fun setBackgroundAudioEnabled(enabled: Boolean) {}
    suspend fun setMatchRefreshRate(enabled: Boolean) {}
    suspend fun setDecoderMode(mode: DecoderMode) {}
    suspend fun setFfmpegVideoDecoderEnabled(enabled: Boolean) {}
    suspend fun setFfmpegAudioDecoderEnabled(enabled: Boolean) {}
    suspend fun setFfmpegReaderFallbackEnabled(enabled: Boolean) {}
    suspend fun setEngineLoggingEnabled(enabled: Boolean) {}
    suspend fun setEqPreset(preset: EqPreset, bandLevelsMb: List<Int> = preset.bandLevelsMb) {}
    suspend fun setAudioDelayMs(delayMs: Int) {}
    suspend fun setSubtitleDelayMs(delayMs: Int) {}
    suspend fun setSubtitleStyle(
        textColorArgb: Long,
        bgOpacity: Float,
        edgeOutline: Boolean,
        verticalOffsetFraction: Float,
    ) {}
    suspend fun setHomeFolderViewEnabled(enabled: Boolean) {}
    suspend fun setBrowserSorting(field: BrowserSortField, order: BrowserSortOrder) {}
    suspend fun setLibrarySorting(field: BrowserSortField, order: BrowserSortOrder) {
        setBrowserSorting(field, order)
    }
    suspend fun setNetworkSorting(field: BrowserSortField, order: BrowserSortOrder) {
        setBrowserSorting(field, order)
    }
    suspend fun setLibraryLayout(groupMode: BrowserGroupMode, viewMode: BrowserViewMode) {}
    suspend fun setAudioBoostDb(db: Int) {}
    suspend fun setGesturesEnabled(enabled: Boolean) {}
    suspend fun setResizeMode(mode: ResizeMode) {}
    suspend fun setBrightnessGestureEnabled(enabled: Boolean) {}
    suspend fun setVolumeGestureEnabled(enabled: Boolean) {}
    suspend fun setVolumeBoostGestureEnabled(enabled: Boolean) {}
    suspend fun setSeekGestureEnabled(enabled: Boolean) {}
    suspend fun setDoubleTapSeekEnabled(enabled: Boolean) {}
    suspend fun setPinchZoomEnabled(enabled: Boolean) {}
    suspend fun setLongPressSpeedEnabled(enabled: Boolean) {}
    suspend fun setDoubleTapSeekSeconds(seconds: Int) {}
    suspend fun setLongPressSpeed(speed: Float) {}
    suspend fun setSeekSensitivity(sensitivity: GestureSensitivity) {}
    suspend fun setSeekSensitivityPercent(percent: Int) {}
    fun getTmdbApiKey(): String? = null
    suspend fun setTmdbApiKey(apiKey: String?) {}
    suspend fun saveSmbShare(config: SmbShareConfig)
    suspend fun deleteSmbShare(shareId: String)
    suspend fun saveResumePosition(videoId: String, positionMs: Long)
    suspend fun getResumePosition(videoId: String): Long
}

interface SmbRepository {
    suspend fun testConnection(config: SmbShareConfig): Result<Unit>
    suspend fun listDirectory(config: SmbShareConfig, relativePath: String = ""): Result<List<SmbEntry>>
    fun buildSmbUri(shareId: String, relativePath: String): String
    fun toVideoItem(config: SmbShareConfig, entry: SmbEntry): VideoItem
}

interface MediaLibraryRepository {
    val localVideosFlow: StateFlow<List<VideoItem>>
    val recentVideosFlow: StateFlow<List<VideoItem>>

    suspend fun refreshLocalVideos()
    suspend fun importLocalUris(uris: List<Uri>): List<VideoItem>
    suspend fun findLocalSubtitleSidecar(item: VideoItem): String? = null
    suspend fun grantLocalSubtitleFolder(uri: Uri, item: VideoItem): String? = null
    fun isImportedUri(uri: String): Boolean = false
    suspend fun removeImportedUri(uri: String): Boolean = false
    /** Saves the position into the watch history and the resume positions. */
    suspend fun recordPlayback(item: VideoItem, positionMs: Long)

    /**
     * Cheap save for a video that is still playing. Only [commitCheckpoint], or recording any
     * video, moves it into the history, so this never makes the library redraw.
     */
    suspend fun checkpoint(item: VideoItem, positionMs: Long) = recordPlayback(item, positionMs)

    /** Moves a checkpoint left behind, for example by a killed app, into the history. */
    suspend fun commitCheckpoint() = Unit
}

interface ThumbnailProvider {
    suspend fun getThumbnail(item: VideoItem): ByteArray?
    suspend fun getScrubFrame(item: VideoItem, positionMs: Long): ByteArray?
    fun clear()
}

interface HdrCapabilityChecker {
    fun inspectDeviceCapabilities(): DeviceHdrCapabilities
}

interface PlaybackEngine {
    val stateFlow: StateFlow<PlaybackState>
    val positionMsFlow: StateFlow<Long>
        get() = kotlinx.coroutines.flow.MutableStateFlow(stateFlow.value.positionMs)

    /**
     * Where the player is in [itemId] right now, or null when it is on another video. [stateFlow]
     * and [positionMsFlow] can each be a step behind during a change of video. Main thread only.
     */
    fun livePositionMs(itemId: String): Long? = positionMsFlow.value

    fun loadQueue(items: List<VideoItem>, startIndex: Int, startPositionMs: Long = 0L)
    /** Applies an added or removed entry without restarting playback; false if it cannot. */
    fun updateQueue(items: List<VideoItem>): Boolean = false
    fun playPause()
    fun seekTo(positionMs: Long)
    fun seekBy(deltaMs: Long)
    fun beginScrub() {}
    fun updateScrub(positionMs: Long) { seekTo(positionMs) }
    fun endScrub(positionMs: Long) { seekTo(positionMs) }
    fun cancelScrub() {}
    fun next()
    fun previous()
    fun selectQueueIndex(index: Int)
    /** Pauses, and does nothing if already paused; [playPause] would resume instead. */
    fun pause() { if (stateFlow.value.isPlaying) playPause() }
    /** Stops playback completely and clears active media so audio and video cannot continue in the background. */
    fun stopPlayback() { pause() }
    fun setSpeed(speed: Float)
    fun setResizeMode(mode: ResizeMode)
    fun selectAudioTrack(option: TrackOption)
    fun selectSubtitleTrack(option: TrackOption?)
    fun setHdrPreference(preference: HdrModePreference)
    fun setHdrRemasterStrength(percent: Int) {}
    fun setAiEnhancement(model: AiModelSpec?, shaderSource: String?, strengthPercent: Int)
    fun setAiEnhancementNative(model: AiModelSpec?, modelFiles: List<String>, strengthPercent: Int) {
        setAiEnhancement(model, null, strengthPercent)
    }
    /** The real-time shader that takes over when the selected neural model cannot keep up with playback. */
    fun setAiLiveStandIn(model: AiModelSpec?, shaderSource: String?) {}
    fun setVideoEnhancements(vividEnabled: Boolean, sharpenEnabled: Boolean, sharpnessPercent: Int, upscaleEnabled: Boolean) {}
    fun setComparisonDivider(position: Float) {}
    fun setComparisonMode(mode: ComparisonMode) {}
    fun setComparisonDividerY(position: Float) {}
    fun setComparisonScrollVertical(vertical: Boolean) {}
    fun setRepeatMode(mode: RepeatMode) {}
    /** Holds playback at the end of the current video instead of moving to the next or repeating. */
    fun setPauseAtEndOfItem(enabled: Boolean) {}
    fun setAudioBoostDb(db: Int) {}
    fun setAbLoop(startMs: Long?, endMs: Long?) {}
    fun loadExternalSubtitle(uri: String, mimeType: String? = null) {}
    fun setDecoderMode(mode: DecoderMode) {}
    fun setDecoderOptions(
        ffmpegVideoEnabled: Boolean,
        ffmpegAudioEnabled: Boolean,
        ffmpegReaderEnabled: Boolean,
    ) {}
    fun setEqPreset(preset: EqPreset, bandLevelsMb: List<Int> = preset.bandLevelsMb) {}
    fun setAudioDelayMs(delayMs: Int) {}
    fun setSubtitleDelayMs(delayMs: Int) {}
    fun retryCurrent()
    fun release()
}

interface AiModelManager {
    val modelsFlow: StateFlow<List<AiModelStatus>>

    fun refreshInstalled()
    fun downloadModel(modelId: String)
    fun cancelDownload(modelId: String)
    fun deleteModel(modelId: String)
    fun getInstalledFile(modelId: String): File?
    fun getInstalledModelFiles(modelId: String): List<File>? = getInstalledFile(modelId)?.let(::listOf)
    fun readInstalledShader(modelId: String): String?
}

interface PlaylistController {
    val queueFlow: StateFlow<PlaybackQueue>

    fun setQueue(items: List<VideoItem>, startIndex: Int = 0)
    fun enqueue(item: VideoItem)
    fun removeAt(index: Int)
    fun next(): VideoItem?
    fun previous(): VideoItem?
    fun selectIndex(index: Int): VideoItem?
    fun markItemFailed(itemId: String, reason: String)
    fun clearItemFailed(itemId: String)
    fun peekNext(): VideoItem?
}

interface OnlineSubtitleSearchService {
    suspend fun search(query: String, language: String = "en"): Result<List<OnlineSubtitleCandidate>>
    suspend fun downloadToCache(candidate: OnlineSubtitleCandidate): Result<File>
}
