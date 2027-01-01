package com.rcplayer.app.di

import android.content.Context
import androidx.annotation.OptIn
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DataSpec
import com.rcplayer.app.core.model.AiModelCatalog
import com.rcplayer.app.core.model.AiModelRuntime
import com.rcplayer.app.core.model.HdrModePreference
import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.NetworkHostProfile
import com.rcplayer.app.core.model.NetworkProtocol
import com.rcplayer.app.core.model.SmbShareConfig
import com.rcplayer.app.core.model.VideoItem
import com.rcplayer.app.data.ai.AiModelManagerImpl
import com.rcplayer.app.data.library.LocalLibraryRepositoryImpl
import com.rcplayer.app.data.library.TmdbApiClient
import com.rcplayer.app.data.library.TmdbDiskCache
import com.rcplayer.app.data.library.TmdbLibraryService
import com.rcplayer.app.data.library.PlaylistManager
import com.rcplayer.app.data.network.HostEndpointResolverImpl
import com.rcplayer.app.data.network.NetworkProfileStoreImpl
import com.rcplayer.app.data.network.cache.NetworkDirectoryCacheImpl
import com.rcplayer.app.data.network.cast.CastMediaServer
import com.rcplayer.app.data.network.cast.DlnaCastController
import com.rcplayer.app.data.network.cast.DlnaRendererDiscovery
import com.rcplayer.app.data.network.discovery.LanDiscoveryServiceImpl
import com.rcplayer.app.data.network.protocols.UnifiedNetworkDataSourceFactory
import com.rcplayer.app.data.network.protocols.UnifiedNetworkRepository
import com.rcplayer.app.data.network.server.RcLocalShareServerImpl
import com.rcplayer.app.data.network.server.RangeStreamOpener
import com.rcplayer.app.data.preview.ThumbnailCacheManager
import com.rcplayer.app.data.settings.SettingsStoreImpl
import com.rcplayer.app.data.smb.SmbDataSourceFactory
import com.rcplayer.app.data.smb.SmbPrefetchCache
import com.rcplayer.app.data.smb.SmbRepositoryImpl
import com.rcplayer.app.data.smb.SmbjClientAdapter
import com.rcplayer.app.data.subtitles.OnlineSubtitleSearchClient
import com.rcplayer.app.platform.RcShortcutsManager
import com.rcplayer.app.player.AndroidHdrCapabilityChecker
import com.rcplayer.app.player.CastingService
import com.rcplayer.app.player.RcMediaSessionService
import com.rcplayer.app.player.RcPlaybackEngine
import com.rcplayer.app.player.ResumePolicy
import com.rcplayer.app.ui.lab.PictureLabViewModel
import com.rcplayer.app.ui.library.LibraryViewModel
import com.rcplayer.app.ui.network.NetworkHubViewModel
import com.rcplayer.app.ui.player.PlayerViewModel
import com.rcplayer.app.ui.smb.SmbBrowserViewModel
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.util.concurrent.atomic.AtomicReference

private data class PlaybackAudioSettings(
    val decoder: com.rcplayer.app.core.model.DecoderMode,
    val eqPreset: com.rcplayer.app.core.model.EqPreset,
    val eqBands: List<Int>,
    val audioBoostDb: Int,
)

private const val POSITION_SAVE_INTERVAL_MS = 3_000L

@OptIn(UnstableApi::class)
class AppContainer(appContext: Context) {
    private val context = appContext.applicationContext
    private val exceptionHandler = CoroutineExceptionHandler { _, _ -> }
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + exceptionHandler)

    val settingsStore = SettingsStoreImpl(context)
    val tmdbLibraryService = TmdbLibraryService(
        TmdbApiClient(
            apiKeyProvider = settingsStore::getTmdbApiKey,
            cache = TmdbDiskCache(context.filesDir.resolve("tmdb_library")),
        ),
    )
    val networkProfileStore = NetworkProfileStoreImpl(
        context = context,
        legacySmbSharesFlow = settingsStore.savedSharesFlow,
        onDeleteLegacyShare = settingsStore::deleteSmbShare,
    )
    val networkDirectoryCache = NetworkDirectoryCacheImpl(context)

    private val savedSharesRef = AtomicReference<Map<String, SmbShareConfig>>(emptyMap())
    private val networkProfilesRef = AtomicReference<Map<String, NetworkHostProfile>>(emptyMap())
    @Volatile
    private var smbPrefetchEnabled = true
    private var prefetchJob: Job? = null

    val smbAdapter = SmbjClientAdapter()
    val smbPrefetchCache = SmbPrefetchCache()
    val smbRepository = SmbRepositoryImpl(smbAdapter)
    val hostEndpointResolver = HostEndpointResolverImpl()
    // Failover & profile saving are coordinated by NetworkHubViewModel (single owner; avoids double failover/save).
    val unifiedNetworkRepository = UnifiedNetworkRepository(smbRepository = smbRepository)
    val discoveryService = LanDiscoveryServiceImpl(context)
    val localShareServer = RcLocalShareServerImpl(context)

    val smbDataSourceFactory = SmbDataSourceFactory(
        shareResolver = { shareId ->
            networkProfilesRef.get()[shareId]
                ?.takeIf { it.protocol == NetworkProtocol.SMB }
                ?.toSmbShareConfig()
                ?: savedSharesRef.get()[shareId]
        },
        adapter = smbAdapter,
        prefetchCache = smbPrefetchCache,
    )

    val unifiedDataSourceFactory = UnifiedNetworkDataSourceFactory(
        profileResolver = { id -> networkProfilesRef.get()[id] },
        smbDataSourceFactory = smbDataSourceFactory,
        defaultDataSourceFactory = DefaultDataSource.Factory(context),
    )

    val dlnaCastController = DlnaCastController(
        scanner = DlnaRendererDiscovery(context)::scan,
        mediaServer = CastMediaServer(
            context = context,
            sizeResolver = { video ->
                video.sizeBytes.takeIf { it > 0 } ?: runCatching {
                    context.contentResolver.openAssetFileDescriptor(Uri.parse(video.uri), "r")?.use { it.length }
                }.getOrNull() ?: 0L
            },
            streamOpener = RangeStreamOpener { video, position, length ->
                val source = unifiedDataSourceFactory.createDataSource()
                try {
                    source.open(DataSpec.Builder().setUri(Uri.parse(video.uri))
                        .setPosition(position).setLength(length).build())
                    object : InputStream() {
                        private val buffer = ByteArray(1)
                        private var closed = false
                        override fun read(): Int {
                            val count = read(buffer, 0, 1)
                            return if (count < 0) -1 else buffer[0].toInt() and 0xff
                        }
                        override fun read(bytes: ByteArray, offset: Int, count: Int): Int =
                            if (closed) -1 else source.read(bytes, offset, count)
                        override fun close() {
                            if (closed) return
                            closed = true
                            source.close()
                        }
                    }
                } catch (error: Exception) {
                    runCatching { source.close() }
                    throw error
                }
            },
        ),
    )

    val mediaLibraryRepository = LocalLibraryRepositoryImpl(
        context.contentResolver,
        settingsStore,
        context.getSharedPreferences("rc_library", Context.MODE_PRIVATE),
    )
    val thumbnailProvider = ThumbnailCacheManager(context)
    val hdrCapabilityChecker = AndroidHdrCapabilityChecker(context)
    val aiModelManager = AiModelManagerImpl(context, appScope)
    val onlineSubtitleSearchService = OnlineSubtitleSearchClient(context)

    val playlistManager = PlaylistManager(
        onNextItemChanged = { nextItem -> scheduleNextSmbPrefetch(nextItem) },
    )

    val playbackEngine = RcPlaybackEngine(
        context = context,
        smbDataSourceFactory = smbDataSourceFactory,
        hdrChecker = hdrCapabilityChecker,
        isNextPrefetchedProvider = { uri -> uri != null && smbPrefetchCache.hasCachedPrefix(uri) },
        customMediaDataSourceFactory = unifiedDataSourceFactory,
    )

    val libraryViewModel = LibraryViewModel(
        mediaLibraryRepository = mediaLibraryRepository,
        settingsStore = settingsStore,
        playlistController = playlistManager,
        thumbnailProvider = thumbnailProvider,
        scope = appScope,
    )

    val smbBrowserViewModel = SmbBrowserViewModel(
        smbRepository = smbRepository,
        settingsStore = settingsStore,
        playlistController = playlistManager,
        scope = appScope,
    )

    val networkHubViewModel = NetworkHubViewModel(
        profileStore = networkProfileStore,
        directoryCache = networkDirectoryCache,
        networkRepository = unifiedNetworkRepository,
        discoveryService = discoveryService,
        localShareServer = localShareServer,
        localVideosProvider = { mediaLibraryRepository.localVideosFlow.value },
        playlistController = playlistManager,
        scope = appScope,
        endpointResolver = hostEndpointResolver,
    )

    val playerViewModel = PlayerViewModel(
        playbackEngine = playbackEngine,
        playlistController = playlistManager,
        thumbnailProvider = thumbnailProvider,
        settingsStore = settingsStore,
        scope = appScope,
        aiModelManager = aiModelManager,
        onlineSubtitleService = onlineSubtitleSearchService,
        castController = dlnaCastController,
    )

    val pictureLabViewModel = PictureLabViewModel(
        settingsStore = settingsStore,
        hdrCapabilityChecker = hdrCapabilityChecker,
        scope = appScope,
        aiModelManager = aiModelManager,
    )

    private var lastLoadedQueueSignature: List<String> = emptyList()
    private var loadQueueJob: Job? = null
    private var lastSavedPositionItemId: String? = null
    private var unsavedItemId: String? = null
    private var lastSavedPositionMs: Long = -1L
    private var closingPlayer = false

    init {
        appScope.launch {
            dlnaCastController.state.map { it.isConnecting || it.isCasting }.distinctUntilChanged()
                .collect { CastingService.setRunning(context, it) }
        }
        appScope.launch {
            settingsStore.savedSharesFlow.collect { shares ->
                savedSharesRef.set(shares.associateBy { it.id })
            }
        }
        appScope.launch {
            networkProfileStore.profilesFlow.collect { profiles ->
                networkProfilesRef.set(profiles.associateBy { it.id })
                withContext(Dispatchers.IO) {
                    RcShortcutsManager.syncDynamicShortcuts(context, profiles)
                }
            }
        }
        appScope.launch {
            settingsStore.settingsFlow
                .map { it.smbPrefetchEnabled }
                .distinctUntilChanged()
                .collect { enabled ->
                    smbPrefetchEnabled = enabled
                    if (!enabled) {
                        prefetchJob?.cancel()
                        smbPrefetchCache.clear()
                    } else {
                        scheduleNextSmbPrefetch(playlistManager.peekNext())
                    }
                }
        }
        appScope.launch {
            settingsStore.settingsFlow
                .map { PlaybackAudioSettings(it.decoderMode, it.eqPreset, it.eqBandLevelsMb, it.audioBoostDb) }
                .distinctUntilChanged()
                .collect { audioSettings ->
                    playbackEngine.setDecoderMode(audioSettings.decoder)
                    playbackEngine.setEqPreset(audioSettings.eqPreset, audioSettings.eqBands)
                    playbackEngine.setAudioBoostDb(audioSettings.audioBoostDb)
                }
        }
        appScope.launch {
            settingsStore.settingsFlow
                .map { Pair(it.audioDelayMs, it.subtitleDelayMs) }
                .distinctUntilChanged()
                .collect { (audioDelay, subDelay) ->
                    playbackEngine.setAudioDelayMs(audioDelay)
                    playbackEngine.setSubtitleDelayMs(subDelay)
                }
        }
        appScope.launch {
            settingsStore.settingsFlow
                .map { Triple(it.vividEnabled to it.sharpenEnabled, it.sharpnessPercent, it.upscaleEnabled) }
                .distinctUntilChanged()
                .collect { (toggles, sharpness, upscale) ->
                    playbackEngine.setVideoEnhancements(toggles.first, toggles.second, sharpness, upscale)
                }
        }
        appScope.launch {
            settingsStore.settingsFlow
                .map { it.defaultHdrPreference }
                .distinctUntilChanged()
                .collect(playbackEngine::setHdrPreference)
        }
        appScope.launch {
            settingsStore.settingsFlow
                .map { it.hdrRemasterStrengthPercent }
                .distinctUntilChanged()
                .collect { playbackEngine.setHdrRemasterStrength(it) }
        }
        // Keep a real-time shader ready to stand in for a neural model that cannot keep up.
        appScope.launch {
            aiModelManager.modelsFlow
                .map { list ->
                    val installed = list.filter { it.isInstalled }.map { it.spec.id }.toSet()
                    liveStandInId(installed)
                }
                .distinctUntilChanged()
                .collectLatest { id ->
                    val shader = id?.let {
                        runCatching { withContext(Dispatchers.IO) { aiModelManager.readInstalledShader(it) } }.getOrNull()
                    }
                    playbackEngine.setAiLiveStandIn(id?.let(AiModelCatalog::findById), shader)
                }
        }
        // Bind the selected model and live strength provider to RcPlaybackEngine's combined effects list.
        // The engine omits all enhancement effects for HDR source tracks.
        appScope.launch {
            var cachedId: String? = null
            var cachedShader: String? = null
            var cachedNativeFiles: List<String>? = null
            combine(
                settingsStore.settingsFlow
                    .map { Triple(it.aiAlwaysOn, it.activeAiModelId, it.aiStrengthPercent) }
                    .distinctUntilChanged(),
                aiModelManager.modelsFlow
                    .map { list -> list.filter { it.isInstalled }.map { it.spec.id }.toSet() }
                    .distinctUntilChanged(),
            ) { (alwaysOn, activeId, strength), installedIds ->
                Pair(Triple(alwaysOn, activeId, strength), installedIds)
            }.collectLatest { (cfg, installedIds) ->
                val (alwaysOn, activeId, strength) = cfg
                if (!alwaysOn || activeId == null) {
                    cachedId = null
                    cachedShader = null
                    cachedNativeFiles = null
                    playbackEngine.setAiEnhancement(null, null, strength)
                } else if (activeId !in installedIds) {
                    cachedId = activeId
                    cachedShader = null
                    cachedNativeFiles = null
                    when (val spec = AiModelCatalog.findById(activeId)) {
                        null -> playbackEngine.setAiEnhancement(null, null, strength)
                        else -> if (spec.runtime == AiModelRuntime.NCNN) {
                            playbackEngine.setAiEnhancementNative(spec, emptyList(), strength)
                        } else {
                            playbackEngine.setAiEnhancement(spec, null, strength)
                        }
                    }
                } else {
                    val spec = AiModelCatalog.findById(activeId)
                    if (spec?.runtime == AiModelRuntime.NCNN) {
                        val nativeFiles = if (cachedId == activeId && cachedNativeFiles != null) {
                            cachedNativeFiles
                        } else {
                            runCatching {
                                withContext(Dispatchers.IO) {
                                    aiModelManager.getInstalledModelFiles(activeId)?.map { it.absolutePath }
                                }
                            }.getOrNull().also {
                                cachedId = activeId
                                cachedShader = null
                                cachedNativeFiles = it
                            }
                        }
                        if (nativeFiles == null) {
                            withContext(Dispatchers.IO) { aiModelManager.refreshInstalled() }
                            playbackEngine.setAiEnhancementNative(spec, emptyList(), strength)
                        } else {
                            playbackEngine.setAiEnhancementNative(spec, nativeFiles, strength)
                        }
                    } else {
                        val shader = if (cachedId == activeId && cachedShader != null) {
                            cachedShader
                        } else {
                            runCatching {
                                withContext(Dispatchers.IO) { aiModelManager.readInstalledShader(activeId) }
                            }.getOrNull().also {
                                cachedId = activeId
                                cachedShader = it
                                cachedNativeFiles = null
                            }
                        }
                        if (shader == null) {
                            withContext(Dispatchers.IO) { aiModelManager.refreshInstalled() }
                            settingsStore.setActiveAiModelId(null)
                            playbackEngine.setAiEnhancement(spec, null, strength)
                        } else {
                            playbackEngine.setAiEnhancement(spec, shader, strength)
                        }
                    }
                }
            }
        }
        appScope.launch {
            playlistManager.queueFlow.collect { queue ->
                val signature = queue.items.map { it.id }
                if (signature.isNotEmpty() && signature != lastLoadedQueueSignature) {
                    lastLoadedQueueSignature = signature
                    val target = queue.currentItem
                    loadQueueJob?.cancel()
                    loadQueueJob = appScope.launch {
                        val resumePos = target?.let { resumeStartFor(it) } ?: 0L
                        playbackEngine.loadQueue(queue.items, queue.currentIndex, resumePos)
                        scheduleNextSmbPrefetch(queue.nextItem)
                    }
                }
            }
        }
        appScope.launch {
            playbackEngine.stateFlow
                .map { it.currentItem?.id }
                .distinctUntilChanged()
                .collect { activeId ->
                    if (activeId == null) return@collect
                    val queue = playlistManager.queueFlow.value
                    val idx = queue.items.indexOfFirst { it.id == activeId }
                    if (idx >= 0 && idx != queue.currentIndex) {
                        playlistManager.selectIndex(idx)
                    }
                }
        }
        appScope.launch {
            playbackEngine.stateFlow.collect { state ->
                val item = state.currentItem ?: return@collect
                if (closingPlayer || item.id == unsavedItemId) return@collect
                // state.positionMs only moves on player events, so ask the player where it is.
                val pos = playbackEngine.livePositionMs(item.id) ?: return@collect
                val itemChanged = item.id != lastSavedPositionItemId
                val delta = kotlin.math.abs(pos - lastSavedPositionMs)
                if (itemChanged || (!state.isPlaying && delta >= 500L) || delta >= 3_000L) {
                    savePosition(item, pos, state.durationMs)
                }
            }
        }
        // Steady playback raises no state changes, so the position is also saved on a timer.
        appScope.launch {
            playbackEngine.stateFlow.map { it.isPlaying }.distinctUntilChanged().collectLatest { playing ->
                while (playing) {
                    delay(POSITION_SAVE_INTERVAL_MS)
                    val state = playbackEngine.stateFlow.value
                    val item = state.currentItem ?: continue
                    if (item.id == unsavedItemId) continue
                    val pos = playbackEngine.livePositionMs(item.id) ?: continue
                    savePosition(item, pos, state.durationMs)
                }
            }
        }
    }

    private suspend fun savePosition(item: VideoItem, positionMs: Long, durationMs: Long) {
        lastSavedPositionItemId = item.id
        lastSavedPositionMs = positionMs
        val updatedItem = if (durationMs > 0L && item.durationMs <= 0L) item.copy(durationMs = durationMs) else item
        runCatching { mediaLibraryRepository.recordPlayback(updatedItem, positionMs) }
    }

    /**
     * Queues a video handed over by another app or a pasted link. [remember] is false when the
     * permission to read it ends with this session, so it must not appear in history.
     */
    fun queueExternalVideo(uri: String, title: String, sourceType: MediaSourceType, remember: Boolean) {
        unsavedItemId = uri.takeUnless { remember }
        playlistManager.setQueue(listOf(VideoItem(id = uri, uri = uri, title = title, sourceType = sourceType)), 0)
    }

    /** Queues the entries of a playlist opened from an http(s) link, in file order. Such links are remembered. */
    fun queueExternalPlaylist(items: List<VideoItem>) {
        unsavedItemId = null
        playlistManager.setQueue(items, 0)
    }

    fun startPlaybackFromQueue() {
        val queue = playlistManager.queueFlow.value
        val current = queue.currentItem ?: return
        val signature = queue.items.map { it.id }
        val state = playbackEngine.stateFlow.value
        // Opening a video that has run to its end plays it again rather than showing its last frame.
        val finished = !state.isPlaying && !state.isBuffering &&
            ResumePolicy.isFinished(state.positionMs, state.durationMs)
        val alreadyLoadingSame = signature == lastLoadedQueueSignature &&
            (loadQueueJob?.isActive == true || (state.currentItem?.id == current.id && !finished))
        if (alreadyLoadingSame) return
        lastLoadedQueueSignature = signature
        loadQueueJob?.cancel()
        loadQueueJob = appScope.launch {
            val resumePos = resumeStartFor(current)
            playbackEngine.loadQueue(queue.items, queue.currentIndex, resumePos)
            scheduleNextSmbPrefetch(queue.nextItem)
        }
    }

    /**
     * Stops playback completely when leaving the player screen, persists the final resume
     * position, clears the loaded-queue signature so selecting any video starts cleanly, and
     * dismisses the playback notification service.
     */
    fun stopPlayback() {
        loadQueueJob?.cancel()
        loadQueueJob = null
        prefetchJob?.cancel()
        val state = playbackEngine.stateFlow.value
        val current = state.currentItem
        if (current != null && current.id != unsavedItemId && playbackEngine.livePositionMs(current.id) != null) {
            // The position flow, unlike the player, already shows where a pending tap seek lands.
            val pos = playbackEngine.positionMsFlow.value.coerceAtLeast(0L)
            appScope.launch { savePosition(current, pos, state.durationMs) }
        }
        lastLoadedQueueSignature = emptyList()
        // Tearing the player down emits states that must not overwrite the position just saved.
        closingPlayer = true
        playbackEngine.stopPlayback()
        closingPlayer = false
        RcMediaSessionService.stopNow(context)
    }

    private suspend fun resumeStartFor(item: VideoItem): Long =
        ResumePolicy.startPosition(settingsStore.getResumePosition(item.id), item.durationMs)

    private fun scheduleNextSmbPrefetch(nextItem: VideoItem?) {
        prefetchJob?.cancel()
        if (!smbPrefetchEnabled || nextItem == null || nextItem.sourceType != MediaSourceType.SMB) return
        val shareId = nextItem.smbShareId ?: return
        val config = networkProfilesRef.get()[shareId]
            ?.takeIf { it.protocol == NetworkProtocol.SMB }
            ?.toSmbShareConfig()
            ?: savedSharesRef.get()[shareId]
            ?: return
        val parsed = SmbRepositoryImpl.parseSmbUri(nextItem.uri) ?: return
        prefetchJob = appScope.launch(Dispatchers.IO) {
            smbPrefetchCache.prefetch(nextItem.uri) {
                smbAdapter.openFile(config, parsed.second)
            }
        }
    }

    fun release() {
        prefetchJob?.cancel()
        discoveryService.stopScan()
        localShareServer.stop()
        RcMediaSessionService.stopIfIdle(context)
        appScope.cancel()
        smbPrefetchCache.clear()
        playbackEngine.release()
    }
}

/** Lightest installed shader first: a substitute is only useful if it certainly keeps up. */
internal fun liveStandInId(installedIds: Set<String>): String? = listOf(
    "fsrcnnx_x2_fast",
    "fsrcnn_s_x2_fast",
    "nnedi3_nns16_win8x6_x2",
    "anime4k_upscale_cnn_x2_s",
).firstOrNull { it in installedIds }
