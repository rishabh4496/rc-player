package com.rcplayer.app.ui.network

import com.rcplayer.app.core.contracts.*
import com.rcplayer.app.core.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class NetworkHubUiState(
    val savedProfiles: List<NetworkHostProfile> = emptyList(),
    val discoveredHosts: List<DiscoveredHost> = emptyList(),
    val isScanning: Boolean = false,
    val localShareState: LocalShareServerState = LocalShareServerState(),
    val activeProfile: NetworkHostProfile? = null,
    val currentPath: String = "",
    val breadcrumbs: List<String> = emptyList(),
    val entries: List<NetworkEntry> = emptyList(),
    val isFromCache: Boolean = false,
    val lastUpdatedEpochMs: Long? = null,
    val searchQuery: String = "",
    val queueCount: Int = 0,
    val isLoading: Boolean = false,
    val isConnected: Boolean = false,
    val errorMessage: String? = null,
)

class NetworkHubViewModel(
    private val profileStore: NetworkProfileStore,
    private val directoryCache: NetworkDirectoryCache,
    private val networkRepository: NetworkBrowserRepository,
    private val discoveryService: NetworkDiscoveryService,
    private val localShareServer: LocalShareServer,
    private val localVideosProvider: () -> List<VideoItem>,
    private val playlistController: PlaylistController,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val state = MutableStateFlow(NetworkHubUiState())
    val uiState = state.asStateFlow()

    // DLNA object IDs need not encode either the parent or the display name.
    private var folders = emptyList<NetworkEntry>()
    private var listingJob: Job? = null

    init {
        scope.launch { profileStore.profilesFlow.collect { profiles -> state.update { it.copy(savedProfiles = profiles) } } }
        scope.launch { discoveryService.discoveredHostsFlow.collect { hosts -> state.update { it.copy(discoveredHosts = hosts) } } }
        scope.launch { discoveryService.isScanningFlow.collect { scanning -> state.update { it.copy(isScanning = scanning) } } }
        scope.launch { localShareServer.stateFlow.collect { share -> state.update { it.copy(localShareState = share) } } }
        scope.launch { playlistController.queueFlow.collect { queue -> state.update { it.copy(queueCount = queue.items.size) } } }
    }

    fun toggleScan() {
        if (discoveryService.isScanningFlow.value) discoveryService.stopScan() else discoveryService.startScan()
    }

    fun toggleLocalSharing() {
        val running = localShareServer.stateFlow.value.isRunning
        scope.launch(ioDispatcher) {
            if (running) localShareServer.stop()
            else localShareServer.start(localVideosProvider)
        }
    }

    fun selectProfile(profile: NetworkHostProfile, forceRefresh: Boolean = false) {
        browse(profile, emptyList(), forceRefresh)
    }

    fun saveAndConnectProfile(profile: NetworkHostProfile) {
        val previous = state.value.savedProfiles.find { it.id == profile.id }
        scope.launch {
            try {
                if (previous != null && previous.copy(displayName = profile.displayName) != profile) {
                    if (state.value.activeProfile?.id == profile.id) listingJob?.cancel()
                    directoryCache.invalidateHost(profile.id)
                }
                profileStore.saveProfile(profile)
                selectProfile(profile)
            } catch (e: Exception) {
                ensureActive()
                state.update { it.copy(errorMessage = "Could not save host: ${e.message}", isLoading = false) }
            }
        }
    }

    fun quickAddDiscoveredHost(host: DiscoveredHost) {
        if (!host.protocol.supportsCredentials) saveAndConnectProfile(host.toHostProfile())
    }

    fun deleteProfile(profileId: String) {
        scope.launch {
            try {
                profileStore.deleteProfile(profileId)
                if (state.value.activeProfile?.id == profileId) {
                    listingJob?.cancel()
                    folders = emptyList()
                    state.update {
                        NetworkHubUiState(savedProfiles = it.savedProfiles, discoveredHosts = it.discoveredHosts,
                            isScanning = it.isScanning, localShareState = it.localShareState, queueCount = it.queueCount)
                    }
                }
                directoryCache.invalidateHost(profileId)
            } catch (e: Exception) {
                ensureActive()
                state.update { it.copy(errorMessage = "Could not remove host data: ${e.message}") }
            }
        }
    }

    fun openFolder(entry: NetworkEntry) {
        if (entry.isDirectory) state.value.activeProfile?.let { browse(it, folders + entry) }
    }

    fun navigateUp() = navigateToBreadcrumb(folders.size - 1)

    fun navigateToBreadcrumb(index: Int) {
        if (index in 0 until folders.size) state.value.activeProfile?.let { browse(it, folders.take(index)) }
    }

    fun refreshCurrentDirectory() {
        state.value.activeProfile?.let { browse(it, folders, forceRefresh = true) }
    }

    private fun browse(profile: NetworkHostProfile, trail: List<NetworkEntry>, forceRefresh: Boolean = false) {
        listingJob?.cancel()
        val path = trail.lastOrNull()?.fullPath.orEmpty()
        val crumbs = listOf(profile.displayName) + trail.map { it.name }
        fun showDirectory(cached: CachedDirectoryListing? = null) {
            folders = trail
            state.update {
                val keep = forceRefresh && it.activeProfile == profile && it.currentPath == path
                it.copy(
                    activeProfile = profile, currentPath = path, breadcrumbs = crumbs,
                    entries = if (keep) it.entries else cached?.entries.orEmpty(),
                    searchQuery = if (keep) it.searchQuery else "",
                    lastUpdatedEpochMs = if (keep) it.lastUpdatedEpochMs else cached?.updatedAtEpochMs,
                    isFromCache = if (keep) it.isFromCache else cached != null,
                    isLoading = cached == null, isConnected = false, errorMessage = null,
                )
            }
        }
        listingJob = scope.launch {
            try {
                val cached = if (forceRefresh) null else directoryCache.get(profile.id, path)
                ensureActive()
                showDirectory(cached)
                if (cached != null) return@launch
                val entries = networkRepository.listDirectory(profile, path).getOrThrow()
                ensureActive()
                directoryCache.put(profile.id, path, entries)
                ensureActive()
                state.update { it.copy(entries = entries, isFromCache = false, isConnected = true,
                    lastUpdatedEpochMs = System.currentTimeMillis(), isLoading = false) }
            } catch (e: Exception) {
                ensureActive()
                if (state.value.activeProfile != profile || state.value.currentPath != path) showDirectory()
                state.update { it.copy(isLoading = false,
                    errorMessage = "Cannot open ${profile.displayName}. ${e.message ?: "Check Wi-Fi and host settings."}") }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        state.update { it.copy(searchQuery = query) }
    }

    fun playEntry(entry: NetworkEntry) {
        val current = state.value
        val profile = current.activeProfile ?: return
        val videos = current.entries.filterNot { it.isDirectory }
        val index = videos.indexOf(entry)
        if (index >= 0) playlistController.setQueue(videos.map { networkRepository.toVideoItem(profile, it) }, index)
    }

    fun enqueueEntry(entry: NetworkEntry) {
        val profile = state.value.activeProfile ?: return
        if (!entry.isDirectory) playlistController.enqueue(networkRepository.toVideoItem(profile, entry))
    }
}
