package com.rcplayer.app.di

import android.os.Build
import android.content.pm.PackageManager
import android.Manifest
import android.content.Context
import android.net.ConnectivityManager
import androidx.annotation.OptIn
import android.net.Uri
import android.util.Log
import com.rcplayer.app.BuildConfig
import com.rcplayer.app.core.model.AppVersion
import com.rcplayer.app.data.update.GitHubReleaseFeed
import com.rcplayer.app.data.update.HttpUpdatePackageStore
import com.rcplayer.app.data.update.UpdateController
import com.rcplayer.app.data.update.parseChangelog
import com.rcplayer.app.platform.ApkInstaller
import com.rcplayer.app.platform.SharedUpdatePreferences
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DataSpec
import com.rcplayer.app.core.model.AiModelCatalog
import com.rcplayer.app.core.model.AiModelRuntime
import com.rcplayer.app.core.model.HdrModePreference
import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.NaturalNameOrder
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
import com.rcplayer.app.data.network.NetworkDataSourcePrefetchCache
import com.rcplayer.app.data.network.NetworkProfilePersistence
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
import com.rcplayer.app.data.settings.DataStoreSettingsPersistence
import com.rcplayer.app.data.settings.SettingsPersistence
import com.rcplayer.app.data.settings.SettingsStoreImpl
import com.rcplayer.app.data.smb.SmbDataSourceFactory
import com.rcplayer.app.data.smb.SmbPrefetchCache
import com.rcplayer.app.data.smb.SmbRepositoryImpl
import com.rcplayer.app.data.smb.SmbjClientAdapter
import com.rcplayer.app.data.subtitles.OnlineSubtitleSearchClient
import com.rcplayer.app.platform.RcShortcutsManager
import com.rcplayer.app.player.AndroidDecoderCapabilityInspector
import com.rcplayer.app.player.AndroidHdrCapabilityChecker
import com.rcplayer.app.player.CastingService
import com.rcplayer.app.player.PlaybackEngineLogger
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
    // The app stays up, but a failure in a collector must leave a trace in the log.
    private val exceptionHandler = CoroutineExceptionHandler { _, error ->
        Log.e("RcPlayer", "Uncaught error in the app scope", error)
    }
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + exceptionHandler)

    private val settingsPersistence = DataStoreSettingsPersistence(context)
    val settingsStore = SettingsStoreImpl(settingsPersistence)
    val tmdbLibraryService = TmdbLibraryService(
        TmdbApiClient(
            apiKeyProvider = settingsStore::getTmdbApiKey,
            cache = TmdbDiskCache(context.filesDir.resolve("tmdb_library")),
        ),
    )
    val networkProfileStore = NetworkProfileStoreImpl(
        persistence = object : NetworkProfilePersistence, SettingsPersistence by settingsPersistence {},
        legacySmbSharesFlow = settingsStore.savedSharesFlow,
        onDeleteLegacyShare = settingsStore::deleteSmbShare,
        legacyCredentialReentryIdsFlow = settingsStore.credentialReentryShareIds,
    )
    val networkDirectoryCache = NetworkDirectoryCacheImpl(context)

    private val savedSharesRef = AtomicReference<Map<String, SmbShareConfig>>(emptyMap())
    private val networkProfilesRef = AtomicReference<Map<String, NetworkHostProfile>>(emptyMap())
    @Volatile
    private var smbPrefetchEnabled = true
    @Volatile
    private var prefetchTargetSignature: String? = null
    private var prefetchJob: Job? = null

    val smbAdapter = SmbjClientAdapter()
    val smbPrefetchCache = SmbPrefetchCache()
    val networkPrefetchCache = NetworkDataSourcePrefetchCache()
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
    private val prefetchingDataSourceFactory = networkPrefetchCache.wrap(unifiedDataSourceFactory)

    val dlnaCastController = DlnaCastController(
        scanner = DlnaRendererDiscovery(context)::scan,
        mediaServer = CastMediaServer(
            context = context,
            sizeResolver = { video ->
                video.sizeBytes.takeIf { it > 0 } ?: runCatching {
                    val uri = Uri.parse(video.uri)
                    if (uri.scheme?.lowercase() in NETWORK_CAST_SCHEMES) {
                        val source = unifiedDataSourceFactory.createDataSource()
                        try {
                            source.open(DataSpec.Builder().setUri(uri).build()).takeIf { it > 0L }
                        } finally {
                            runCatching { source.close() }
                        }
                    } else {
                        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
                    }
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
        context.getSharedPreferences("rc_playhead", Context.MODE_PRIVATE),
        hasMediaAccess = { hasVideoMediaAccess(context) },
    )
    val thumbnailProvider = ThumbnailCacheManager(context, dataSourceFactory = unifiedDataSourceFactory)
    val hdrCapabilityChecker = AndroidHdrCapabilityChecker(context)
    val decoderCapabilityInspector = AndroidDecoderCapabilityInspector()
    val engineLogger = PlaybackEngineLogger()
    val aiModelManager = AiModelManagerImpl(context, appScope)
    val onlineSubtitleSearchService = OnlineSubtitleSearchClient(context)
    val apkInstaller = ApkInstaller(context)
    val updateController = UpdateController(
        installed = AppVersion.parse(BuildConfig.VERSION_NAME) ?: AppVersion(0, 0, 0),
        loadBundledNotes = {
            withContext(Dispatchers.IO) {
                parseChangelog(context.assets.open("changelog.md").bufferedReader().use { it.readText() })
            }
        },
        feed = GitHubReleaseFeed(),
        store = HttpUpdatePackageStore(context.cacheDir.resolve("updates")),
        installer = apkInstaller,
        preferences = SharedUpdatePreferences(context),
        scope = appScope,
    )

    val playlistManager = PlaylistManager(
        onNextItemChanged = { nextItem -> scheduleNextPrefetch(nextItem) },
    )

    val playbackEngine = RcPlaybackEngine(
        context = context,
        smbDataSourceFactory = smbDataSourceFactory,
        hdrChecker = hdrCapabilityChecker,
        isNextPrefetchedProvider = { uri -> uri != null && networkPrefetchCache.hasCachedPrefix(uri) },
        customMediaDataSourceFactory = prefetchingDataSourceFactory,
        engineLogger = engineLogger,
    )

    val libraryViewModel = LibraryViewModel(
        mediaLibraryRepository = mediaLibraryRepository,
        settingsStore = settingsStore,
        playlistController = playlistManager,
        thumbnailProvider = thumbnailProvider,
        scope = appScope,
        hostProfilesFlow = networkProfileStore.profilesFlow,
    )

    val smbBrowserViewModel = SmbBrowserViewModel(
        smbRepository = smbRepository,
        settingsStore = settingsStore,
        playlistController = playlistManager,
        scope = appScope,
        thumbnailProvider = thumbnailProvider,
        isMeteredNetwork = ::isMeteredNetwork,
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
        settingsStore = settingsStore,
        thumbnailProvider = thumbnailProvider,
        credentialReentryProfileIdsFlow = networkProfileStore.credentialReentryProfileIds,
        isMeteredNetwork = ::isMeteredNetwork,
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
        localSubtitleSidecarProvider = mediaLibraryRepository::findLocalSubtitleSidecar,
    )

    val pictureLabViewModel = PictureLabViewModel(
        settingsStore = settingsStore,
        hdrCapabilityChecker = hdrCapabilityChecker,
        scope = appScope,
        aiModelManager = aiModelManager,
        savedHostsCountFlow = networkProfileStore.profilesFlow.map { it.size },
        decoderCapabilityInspector = decoderCapabilityInspector,
        engineLogger = engineLogger,
    )

    private var lastLoadedQueueSignature: List<String> = emptyList()
    private var seenQueueReplacements = 0
    private var loadQueueJob: Job? = null
    private var lastSavedPositionItemId: String? = null
    private val unsavedItemIds: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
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
                val current = profiles.associateBy { it.id }
                val previous = networkProfilesRef.getAndSet(current)
                // Prefetched starts are keyed by address within a profile. If a profile now points
                // somewhere else, those bytes belong to the old server.
                val moved = previous.any { (id, old) -> current[id]?.servesSameFilesAs(old) != true }
                if (moved) dropPrefetched()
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
                        prefetchTargetSignature = null
                        smbPrefetchCache.clear()
                        networkPrefetchCache.clear()
                    } else {
                        scheduleNextPrefetch(playlistManager.peekNext())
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
                .map { Triple(it.ffmpegVideoDecoderEnabled, it.ffmpegAudioDecoderEnabled, it.ffmpegReaderFallbackEnabled) }
                .distinctUntilChanged()
                .collect { (ffVideo, ffAudio, ffReader) ->
                    playbackEngine.setDecoderOptions(ffVideo, ffAudio, ffReader)
                }
        }
        appScope.launch {
            settingsStore.settingsFlow
                .map { it.engineLoggingEnabled }
                .distinctUntilChanged()
                .collect(engineLogger::setEnabled)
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
                val replaced = playlistManager.replacements != seenQueueReplacements
                seenQueueReplacements = playlistManager.replacements
                if (signature.isNotEmpty() && signature != lastLoadedQueueSignature) {
                    if (!replaced) {
                        // An entry was added or removed. With nothing loaded there is nothing to
                        // change, and loading here would start playing behind the library screen.
                        val loaded = playbackEngine.stateFlow.value.currentItem != null
                        if (!loaded && loadQueueJob?.isActive != true) return@collect
                        if (loaded && playbackEngine.updateQueue(queue.items)) {
                            lastLoadedQueueSignature = signature
                            scheduleNextPrefetch(queue.nextItem)
                            return@collect
                        }
                    }
                    lastLoadedQueueSignature = signature
                    val target = queue.currentItem
                    loadQueueJob?.cancel()
                    loadQueueJob = appScope.launch {
                        val resumePos = target?.let { resumeStartFor(it) } ?: 0L
                        playbackEngine.loadQueue(queue.items, queue.currentIndex, resumePos)
                        scheduleNextPrefetch(queue.nextItem)
                    }
                }
            }
        }
        appScope.launch {
            playbackEngine.stateFlow
                .map { it.currentItem?.id to it.currentQueueIndex }
                .distinctUntilChanged()
                .collect { (activeId, playingIndex) ->
                    if (activeId == null) return@collect
                    val queue = playlistManager.queueFlow.value
                    val idx = playingQueueIndex(queue.items, queue.currentIndex, activeId, playingIndex)
                    if (idx >= 0 && idx != queue.currentIndex) {
                        playlistManager.selectIndex(idx)
                    }
                }
        }
        appScope.launch {
            playbackEngine.stateFlow.collect { state ->
                val item = state.currentItem ?: return@collect
                if (closingPlayer || item.id in unsavedItemIds) return@collect
                // state.positionMs only moves on player events, so ask the player where it is.
                val pos = playbackEngine.livePositionMs(item.id) ?: return@collect
                val itemChanged = item.id != lastSavedPositionItemId
                val delta = kotlin.math.abs(pos - lastSavedPositionMs)
                if (itemChanged || (!state.isPlaying && delta >= 500L)) {
                    savePosition(item, pos, state.durationMs)
                } else if (delta >= 3_000L) {
                    savePosition(item, pos, state.durationMs, stillPlaying = true)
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
                    if (item.id in unsavedItemIds) continue
                    val pos = playbackEngine.livePositionMs(item.id) ?: continue
                    savePosition(item, pos, state.durationMs, stillPlaying = true)
                }
            }
        }
    }

    /** [stillPlaying] saves only a checkpoint; the history is written when the video changes or stops. */
    private suspend fun savePosition(item: VideoItem, positionMs: Long, durationMs: Long, stillPlaying: Boolean = false) {
        lastSavedPositionItemId = item.id
        lastSavedPositionMs = positionMs
        val updatedItem = if (durationMs > 0L && item.durationMs <= 0L) item.copy(durationMs = durationMs) else item
        runCatching {
            if (stillPlaying) mediaLibraryRepository.checkpoint(updatedItem, positionMs)
            else mediaLibraryRepository.recordPlayback(updatedItem, positionMs)
        }
    }

    /**
     * Queues a video handed over by another app or a pasted link. [remember] is false when the
     * permission to read it ends with this session, so it must not appear in history.
     */
    fun queueExternalVideo(uri: String, title: String, sourceType: MediaSourceType, remember: Boolean) {
        if (remember) unsavedItemIds.remove(uri) else unsavedItemIds.add(uri)
        // Opening the same link again should play it, even if it is still loaded and paused.
        lastLoadedQueueSignature = emptyList()
        if (sourceType == MediaSourceType.LOCAL) {
            val localVideos = mediaLibraryRepository.localVideosFlow.value
            val matched = localVideos.firstOrNull { it.uri == uri || it.id == uri }
            if (matched != null) {
                val targetFolder = matched.folderPath.orEmpty().trim().trimEnd('/', '\\')
                val siblings = localVideos
                    .filter {
                        it.sourceType == matched.sourceType &&
                            it.smbShareId == matched.smbShareId &&
                            it.folderPath.orEmpty().trim().trimEnd('/', '\\') == targetFolder
                    }
                    .sortedWith(compareBy(NaturalNameOrder) { it.title })
                val index = siblings.indexOfFirst { it.id == matched.id }
                if (index >= 0) {
                    playlistManager.setQueue(siblings, index)
                    return
                }
            }
        }
        playlistManager.setQueue(listOf(VideoItem(id = uri, uri = uri, title = title, sourceType = sourceType)), 0)
    }

    /** Queues the entries of a playlist opened from an http(s) link, in file order. Such links are remembered. */
    fun queueExternalPlaylist(items: List<VideoItem>) {
        items.forEach { unsavedItemIds.remove(it.id) }
        lastLoadedQueueSignature = emptyList()
        playlistManager.setQueue(items, 0)
    }

    fun startPlaybackFromQueue() {
        val queue = playlistManager.queueFlow.value
        val current = queue.currentItem ?: return
        // Choosing the same video again leaves the queue equal, so nothing else records it.
        seenQueueReplacements = playlistManager.replacements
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
            scheduleNextPrefetch(queue.nextItem)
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
        prefetchTargetSignature = null
        networkPrefetchCache.clear()
        smbPrefetchCache.clear()
        val state = playbackEngine.stateFlow.value
        val current = state.currentItem
        if (current != null && current.id !in unsavedItemIds && playbackEngine.livePositionMs(current.id) != null) {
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

    private suspend fun resumeStartFor(item: VideoItem): Long {
        // A session that ended with the app being killed left its position in the checkpoint.
        runCatching { mediaLibraryRepository.commitCheckpoint() }
        // Network and shared links arrive without a length; history remembers it from last time,
        // which is what lets a finished one start over instead of reopening on its last frame.
        val durationMs = item.durationMs.takeIf { it > 0L }
            ?: mediaLibraryRepository.recentVideosFlow.value.firstOrNull { it.id == item.id }?.durationMs
            ?: 0L
        return ResumePolicy.startPosition(settingsStore.getResumePosition(item.id), durationMs)
    }

    private fun isMeteredNetwork(): Boolean = runCatching {
        context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == true
    }.getOrDefault(false)

    // A playlist such as .m3u8 changes on the server, so a cached copy would go stale.
    private fun isStreamingManifest(uri: String): Boolean =
        uri.substringBefore('?').substringBefore('#').lowercase().let { it.endsWith(".m3u8") || it.endsWith(".mpd") }

    @Synchronized
    private fun dropPrefetched() {
        prefetchJob?.cancel()
        prefetchTargetSignature = null
        networkPrefetchCache.clear()
        smbPrefetchCache.clear()
        scheduleNextPrefetch(playlistManager.peekNext())
    }

    @Synchronized
    private fun scheduleNextPrefetch(nextItem: VideoItem?) {
        val eligible = nextItem?.takeIf {
            smbPrefetchEnabled && !isMeteredNetwork() &&
                it.sourceType in setOf(MediaSourceType.NETWORK, MediaSourceType.SMB) &&
                !isStreamingManifest(it.uri)
        }
        val signature = eligible?.let { "${it.uri}\n${it.dateModifiedEpochMs}\n${it.sizeBytes}" }
        if (signature != null && signature == prefetchTargetSignature &&
            (prefetchJob?.isActive == true || networkPrefetchCache.hasCachedPrefix(eligible.uri))
        ) return
        prefetchJob?.cancel()
        if (signature != prefetchTargetSignature) {
            val queue = playlistManager.queueFlow.value
            networkPrefetchCache.clearPrefetchedPrefixes(keepUri = queue.items.getOrNull(queue.currentIndex)?.uri)
        }
        prefetchTargetSignature = signature
        if (eligible == null) return
        prefetchJob = appScope.launch(Dispatchers.IO) {
            if (networkPrefetchCache.prefetch(eligible.uri, unifiedDataSourceFactory)) {
                playbackEngine.refreshPrefetchState()
            }
        }
    }

    fun release() {
        prefetchJob?.cancel()
        discoveryService.stopScan()
        localShareServer.stop()
        dlnaCastController.close()
        RcMediaSessionService.stopIfIdle(context)
        appScope.cancel()
        prefetchTargetSignature = null
        smbPrefetchCache.clear()
        networkPrefetchCache.clear()
        playbackEngine.release()
    }

    private companion object {
        val NETWORK_CAST_SCHEMES = setOf("smb", "rchttp", "rcftp", "rcsftp", "http", "https")
    }
}

/**
 * Where the playing video sits in the queue. A queue may hold the same video twice, so the player's own
 * index wins, then the entry already selected; searching by id alone jumps back to the first copy.
 */
internal fun playingQueueIndex(items: List<VideoItem>, currentIndex: Int, activeId: String, playingIndex: Int): Int = when {
    items.getOrNull(playingIndex)?.id == activeId -> playingIndex
    items.getOrNull(currentIndex)?.id == activeId -> currentIndex
    else -> items.indexOfFirst { it.id == activeId }
}

/** Lightest installed shader first: a substitute is only useful if it certainly keeps up. */
internal fun liveStandInId(installedIds: Set<String>): String? = listOf(
    "fsrcnnx_x2_fast",
    "fsrcnn_s_x2_fast",
    "nnedi3_nns16_win8x6_x2",
    "anime4k_upscale_cnn_x2_s",
).firstOrNull { it in installedIds }

/** Whether MediaStore will list the device's videos, including Android 14's "selected videos only". */
private fun hasVideoMediaAccess(context: Context): Boolean {
    fun granted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    return if (Build.VERSION.SDK_INT >= 33) {
        granted(Manifest.permission.READ_MEDIA_VIDEO) ||
            Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    } else {
        granted(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
}
