package com.rcplayer.app.di

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.rcplayer.app.core.model.AiModelCatalog
import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.SmbShareConfig
import com.rcplayer.app.core.model.VideoItem
import com.rcplayer.app.data.ai.AiModelManagerImpl
import com.rcplayer.app.data.library.LocalLibraryRepositoryImpl
import com.rcplayer.app.data.library.PlaylistManager
import com.rcplayer.app.data.preview.ThumbnailCacheManager
import com.rcplayer.app.data.settings.SettingsStoreImpl
import com.rcplayer.app.data.smb.SmbDataSourceFactory
import com.rcplayer.app.data.smb.SmbPrefetchCache
import com.rcplayer.app.data.smb.SmbRepositoryImpl
import com.rcplayer.app.data.smb.SmbjClientAdapter
import com.rcplayer.app.player.AndroidHdrCapabilityChecker
import com.rcplayer.app.player.RcPlaybackEngine
import com.rcplayer.app.ui.lab.PictureLabViewModel
import com.rcplayer.app.ui.library.LibraryViewModel
import com.rcplayer.app.ui.player.PlayerViewModel
import com.rcplayer.app.ui.smb.SmbBrowserViewModel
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
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference

@OptIn(UnstableApi::class)
class AppContainer(appContext: Context) {
    private val context = appContext.applicationContext
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val settingsStore = SettingsStoreImpl(context)
    private val savedSharesRef = AtomicReference<Map<String, SmbShareConfig>>(emptyMap())
    @Volatile
    private var smbPrefetchEnabled = true
    private var prefetchJob: Job? = null

    val smbAdapter = SmbjClientAdapter()
    val smbPrefetchCache = SmbPrefetchCache()
    val smbRepository = SmbRepositoryImpl(smbAdapter)
    val smbDataSourceFactory = SmbDataSourceFactory(
        shareResolver = { shareId -> savedSharesRef.get()[shareId] },
        adapter = smbAdapter,
        prefetchCache = smbPrefetchCache,
    )

    val mediaLibraryRepository = LocalLibraryRepositoryImpl(context.contentResolver, settingsStore)
    val thumbnailProvider = ThumbnailCacheManager(context)
    val hdrCapabilityChecker = AndroidHdrCapabilityChecker(context)
    val aiModelManager = AiModelManagerImpl(context, appScope)

    val playlistManager = PlaylistManager(
        onNextItemChanged = { nextItem -> scheduleNextSmbPrefetch(nextItem) },
    )

    val playbackEngine = RcPlaybackEngine(
        context = context,
        smbDataSourceFactory = smbDataSourceFactory,
        hdrChecker = hdrCapabilityChecker,
        isNextPrefetchedProvider = { uri -> uri != null && smbPrefetchCache.hasCachedPrefix(uri) },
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

    val playerViewModel = PlayerViewModel(
        playbackEngine = playbackEngine,
        playlistController = playlistManager,
        thumbnailProvider = thumbnailProvider,
        settingsStore = settingsStore,
        scope = appScope,
        aiModelManager = aiModelManager,
    )

    val pictureLabViewModel = PictureLabViewModel(
        settingsStore = settingsStore,
        hdrCapabilityChecker = hdrCapabilityChecker,
        scope = appScope,
        aiModelManager = aiModelManager,
    )

    private var lastLoadedQueueSignature: List<String> = emptyList()
    private var lastSavedPositionItemId: String? = null
    private var lastSavedPositionMs: Long = -1L

    init {
        appScope.launch {
            settingsStore.savedSharesFlow.collect { shares ->
                savedSharesRef.set(shares.associateBy { it.id })
            }
        }
        appScope.launch {
            settingsStore.settingsFlow.collect { settings ->
                smbPrefetchEnabled = settings.smbPrefetchEnabled
                if (!settings.smbPrefetchEnabled) {
                    prefetchJob?.cancel()
                    smbPrefetchCache.clear()
                } else {
                    scheduleNextSmbPrefetch(playlistManager.peekNext())
                }
                playbackEngine.setHdrPreference(settings.defaultHdrPreference)
            }
        }
        // Bind installed AI models + strength slider directly to Media3 GPU shader pipeline.
        // Cache loaded shader text so live strength ticks never touch disk I/O.
        appScope.launch {
            var cachedId: String? = null
            var cachedShader: String? = null
            combine(
                settingsStore.settingsFlow.map { it.activeAiModelId to it.aiStrengthPercent }.distinctUntilChanged(),
                aiModelManager.modelsFlow.map { list -> list.filter { it.isInstalled }.map { it.spec.id }.toSet() }.distinctUntilChanged(),
            ) { (activeId, strength), installedIds ->
                Triple(activeId, strength, installedIds)
            }.collectLatest { (activeId, strength, installedIds) ->
                if (activeId == null || activeId !in installedIds) {
                    cachedId = null
                    cachedShader = null
                    playbackEngine.setAiEnhancement(null, null, strength)
                } else {
                    val spec = AiModelCatalog.findById(activeId)
                    val shader = if (cachedId == activeId && cachedShader != null) {
                        cachedShader
                    } else {
                        runCatching {
                            withContext(Dispatchers.IO) { aiModelManager.readInstalledShader(activeId) }
                        }.getOrNull().also {
                            cachedId = activeId
                            cachedShader = it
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
        // Load freshly queued playlists into Media3 ExoPlayer with saved resume position.
        appScope.launch {
            playlistManager.queueFlow.collect { queue ->
                val signature = queue.items.map { it.id }
                if (signature.isNotEmpty() && signature != lastLoadedQueueSignature) {
                    lastLoadedQueueSignature = signature
                    val target = queue.currentItem
                    val resumePos = target?.let { settingsStore.getResumePosition(it.id) } ?: 0L
                    playbackEngine.loadQueue(queue.items, queue.currentIndex, resumePos)
                    scheduleNextSmbPrefetch(queue.nextItem)
                }
            }
        }
        // Keep PlaylistManager currentIndex synchronized when Media3 advances items.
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
        // Persist resume positions and recent history during playback.
        appScope.launch {
            playbackEngine.stateFlow.collect { state ->
                val item = state.currentItem ?: return@collect
                val pos = state.positionMs
                val itemChanged = item.id != lastSavedPositionItemId
                val delta = kotlin.math.abs(pos - lastSavedPositionMs)
                if (itemChanged || (!state.isPlaying && delta >= 500L) || delta >= 3_000L) {
                    lastSavedPositionItemId = item.id
                    lastSavedPositionMs = pos
                    val updatedItem = if (state.durationMs > 0L && item.durationMs <= 0L) {
                        item.copy(durationMs = state.durationMs)
                    } else {
                        item
                    }
                    mediaLibraryRepository.recordPlayback(updatedItem, pos)
                }
            }
        }
    }

    fun startPlaybackFromQueue() {
        val queue = playlistManager.queueFlow.value
        val current = queue.currentItem ?: return
        lastLoadedQueueSignature = queue.items.map { it.id }
        appScope.launch {
            val resumePos = settingsStore.getResumePosition(current.id)
            playbackEngine.loadQueue(queue.items, queue.currentIndex, resumePos)
            scheduleNextSmbPrefetch(queue.nextItem)
        }
    }

    private fun scheduleNextSmbPrefetch(nextItem: VideoItem?) {
        prefetchJob?.cancel()
        if (!smbPrefetchEnabled || nextItem == null || nextItem.sourceType != MediaSourceType.SMB) return
        val shareId = nextItem.smbShareId ?: return
        val config = savedSharesRef.get()[shareId] ?: return
        val parsed = SmbRepositoryImpl.parseSmbUri(nextItem.uri) ?: return
        prefetchJob = appScope.launch(Dispatchers.IO) {
            smbPrefetchCache.prefetch(nextItem.uri) {
                smbAdapter.openFile(config, parsed.second)
            }
        }
    }

    fun release() {
        prefetchJob?.cancel()
        appScope.cancel()
        smbPrefetchCache.clear()
        playbackEngine.release()
    }
}
