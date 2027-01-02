package com.rcplayer.app.ui.network

import com.rcplayer.app.core.contracts.*
import com.rcplayer.app.core.model.*
import com.rcplayer.app.data.preview.isPreviewableVideoName
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

data class NetworkHubUiState(
    val savedProfiles: List<NetworkHostProfile> = emptyList(),
    val credentialReentryProfileIds: Set<String> = emptySet(),
    val profilesLoaded: Boolean = false,
    val favoriteFolders: List<FavoriteFolderBookmark> = emptyList(),
    val isActiveFolderFavorited: Boolean = false,
    val discoveredHosts: List<DiscoveredHost> = emptyList(),
    val isScanning: Boolean = false,
    val localShareState: LocalShareServerState = LocalShareServerState(),
    val tabs: List<NetworkTabState> = emptyList(),
    val activeTabId: String? = null,
    val lastAutoMergeNotice: String? = null,
    val hostStatusNotices: Map<String, String> = emptyMap(),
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
    val presentation: BrowserPresentation = BrowserPresentation(),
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
    private val endpointResolver: HostEndpointResolver? = null,
    private val settingsStore: SettingsStore? = null,
    private val thumbnailProvider: ThumbnailProvider? = null,
    private val credentialReentryProfileIdsFlow: Flow<Set<String>>? = null,
    private val isMeteredNetwork: () -> Boolean = { false },
) {
    private val state = MutableStateFlow(NetworkHubUiState())
    val uiState = state.asStateFlow()

    // Per-tab folder trails (DLNA object IDs need not encode parent or display name) and listing jobs.
    private val tabTrails = mutableMapOf<String, List<NetworkEntry>>()
    private val tabJobs = mutableMapOf<String, Job>()
    private val lastAutoMergedByProfile = mutableMapOf<String, NetworkHostProfile>()
    private var reconciling = false
    private var reconcilePending = false
    private var savedSortField: BrowserSortField? = null
    private var savedSortOrder: BrowserSortOrder = BrowserSortOrder.ASCENDING

    init {
        credentialReentryProfileIdsFlow?.let { recoveryIds ->
            scope.launch {
                recoveryIds.collect { ids ->
                    state.update { it.copy(credentialReentryProfileIds = ids) }
                }
            }
        }
        scope.launch {
            profileStore.profilesFlow.collect { profiles ->
                state.update { current ->
                    val byId = profiles.associateBy { it.id }
                    var changed = false
                    val updatedTabs = current.tabs.map { tab ->
                        val latest = byId[tab.profile.id]
                        if (latest != null && latest != tab.profile) {
                            changed = true
                            tab.copy(
                                profile = latest,
                                breadcrumbs = if (latest.displayName != tab.profile.displayName) {
                                    replaceRootBreadcrumb(tab.breadcrumbs, latest.displayName)
                                } else tab.breadcrumbs,
                            )
                        } else tab
                    }
                    if (changed) current.copy(savedProfiles = profiles, profilesLoaded = true).withTabs(updatedTabs, current.activeTabId)
                    else current.copy(savedProfiles = profiles, profilesLoaded = true)
                }
                val hosts = state.value.discoveredHosts
                if (hosts.isNotEmpty() && profiles.isNotEmpty()) {
                    reconcileDiscoveredHosts(hosts)
                }
            }
        }
        scope.launch {
            profileStore.favoriteFoldersFlow.collect { folders ->
                state.update { current ->
                    current.copy(
                        favoriteFolders = folders,
                        isActiveFolderFavorited = isFolderFavorited(current.activeProfile, current.currentPath, folders),
                    )
                }
            }
        }
        scope.launch {
            discoveryService.discoveredHostsFlow.collect { hosts ->
                state.update { it.copy(discoveredHosts = hosts) }
                val profiles = state.value.savedProfiles
                if (hosts.isNotEmpty() && profiles.isNotEmpty()) {
                    reconcileDiscoveredHosts(hosts)
                }
            }
        }
        scope.launch { discoveryService.isScanningFlow.collect { scanning -> state.update { it.copy(isScanning = scanning) } } }
        scope.launch { localShareServer.stateFlow.collect { share -> state.update { it.copy(localShareState = share) } } }
        scope.launch { playlistController.queueFlow.collect { queue -> state.update { it.copy(queueCount = queue.items.size) } } }
        settingsStore?.let { store ->
            scope.launch {
                store.settingsFlow
                    .map { settings -> settings.networkSortField?.let { it to settings.networkSortOrder } }
                    .distinctUntilChanged()
                    .collect { sorting ->
                        if (sorting == null) return@collect
                        val (sortField, sortOrder) = sorting
                        savedSortField = sortField
                        savedSortOrder = sortOrder
                        state.update { current ->
                            val updatedTabs = current.tabs.map { tab ->
                                tab.copy(presentation = tab.presentation.copy(sortField = sortField, sortOrder = sortOrder))
                            }
                            val updated = current.withTabs(updatedTabs, current.activeTabId)
                            updated.copy(presentation = updated.presentation.copy(sortField = sortField, sortOrder = sortOrder))
                        }
                    }
            }
        }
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

    fun findMatchingSavedProfile(
        discovered: DiscoveredHost,
        savedProfiles: List<NetworkHostProfile> = state.value.savedProfiles,
    ): NetworkHostProfile? = endpointResolver?.findMatchingProfile(discovered, savedProfiles)
        ?: matchProfileFallback(discovered, savedProfiles)

    fun selectProfile(profile: NetworkHostProfile, forceRefresh: Boolean = false) {
        val existing = state.value.tabs.firstOrNull { it.profile.id == profile.id }
        if (existing != null) {
            if (!forceRefresh) {
                switchTab(existing.tabId)
                return
            }
            updateTab(existing.tabId) {
                it.copy(
                    profile = profile,
                    activeEndpointHost = profile.host,
                    breadcrumbs = replaceRootBreadcrumb(it.breadcrumbs, profile.displayName),
                )
            }
            state.update { it.withTabs(it.tabs, existing.tabId) }
            browse(existing.tabId, profile, emptyList(), forceRefresh = true)
            return
        }
        openProfileInNewTab(profile, forceRefresh = forceRefresh)
    }

    fun openProfileInNewTab(profile: NetworkHostProfile) {
        openProfileInNewTab(profile, forceRefresh = false)
    }

    private fun openProfileInNewTab(profile: NetworkHostProfile, forceRefresh: Boolean) {
        val tabId = "tab-${profile.id}-${UUID.randomUUID()}"
        val newTab = NetworkTabState(
            tabId = tabId,
            profile = profile,
            activeEndpointHost = profile.host,
            presentation = BrowserPresentation(
                sortField = state.value.presentation.sortField,
                sortOrder = state.value.presentation.sortOrder,
            ),
        )
        tabTrails[tabId] = emptyList()
        state.update { current -> current.withTabs(current.tabs + newTab, tabId) }
        browse(tabId, profile, emptyList(), forceRefresh = forceRefresh)
    }

    fun switchTab(tabId: String) {
        state.update { current ->
            if (current.tabs.none { it.tabId == tabId }) current
            else current.withTabs(current.tabs, tabId)
        }
    }

    fun closeTab(tabId: String) {
        tabJobs.remove(tabId)?.cancel()
        tabTrails.remove(tabId)
        state.update { current ->
            val idx = current.tabs.indexOfFirst { it.tabId == tabId }
            if (idx < 0) return@update current
            val remaining = current.tabs.filterNot { it.tabId == tabId }
            val nextActive = if (current.activeTabId == tabId) {
                remaining.getOrNull(idx.coerceAtMost(remaining.lastIndex))?.tabId
            } else {
                current.activeTabId
            }
            current.withTabs(remaining, nextActive)
        }
    }

    fun saveAndConnectProfile(profile: NetworkHostProfile) {
        scope.launch {
            try {
                // Jellyfin username/password sign-in is exchanged before persistence. Only the
                // returned access token reaches the encrypted profile credential store.
                val prepared = networkRepository.prepareProfile(profile).getOrThrow()
                val previous = state.value.savedProfiles.find { it.id == prepared.id }
                val metadataOnly = previous != null && previous.copy(
                    displayName = prepared.displayName,
                    knownHosts = prepared.knownHosts,
                    deviceFingerprint = prepared.deviceFingerprint,
                    hostname = prepared.hostname,
                    macAddress = prepared.macAddress,
                    lastActiveHost = prepared.lastActiveHost,
                    isFavorite = prepared.isFavorite,
                ) == prepared
                if (previous != null && !metadataOnly) {
                    state.value.tabs
                        .filter { it.profile.id == prepared.id }
                        .forEach { tabJobs.remove(it.tabId)?.cancel() }
                    directoryCache.invalidateHost(prepared.id)
                }
                profileStore.saveProfile(prepared)
                if (previous != null) movePinnedFolders(previous, prepared)
                updateTabsForProfile(prepared.id) { tab ->
                    tab.copy(
                        profile = prepared,
                        activeEndpointHost = prepared.host,
                        breadcrumbs = replaceRootBreadcrumb(tab.breadcrumbs, prepared.displayName),
                    )
                }
                if (previous != null && metadataOnly) {
                    selectProfile(prepared, forceRefresh = false)
                } else {
                    selectProfile(prepared, forceRefresh = previous != null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                state.update { it.copy(errorMessage = "Could not save host: ${e.message}", isLoading = false) }
            }
        }
    }

    /** Pinned paths are relative to the configured share, or start with the share when none is set. */
    private suspend fun movePinnedFolders(old: NetworkHostProfile, new: NetworkHostProfile) {
        if (old.protocol != NetworkProtocol.SMB || old.shareName == new.shareName) return
        for (folder in state.value.favoriteFolders.filter { it.hostId == old.id }) {
            val full = if (old.shareName.isBlank()) folder.fullPath else "${old.shareName}/${folder.fullPath}"
            val path = when {
                new.shareName.isBlank() -> full
                full.equals(new.shareName, ignoreCase = true) -> ""
                full.startsWith(new.shareName + "/", ignoreCase = true) -> full.substring(new.shareName.length + 1)
                else -> continue // another share: leave the pin as it is
            }
            profileStore.deleteFavoriteFolder(folder.id)
            profileStore.saveFavoriteFolder(folder.copy(id = "${old.id}:$path", fullPath = path))
        }
    }

    fun quickAddDiscoveredHost(host: DiscoveredHost) {
        val matched = findMatchingSavedProfile(host)
        if (matched != null) {
            scope.launch {
                try {
                    val merged = mergeIfNeeded(matched, host)
                    val target = merged?.first ?: matched
                    if (merged != null) {
                        profileStore.saveProfile(target)
                        updateTabsForProfile(target.id) { tab ->
                            tab.copy(
                                profile = target,
                                activeEndpointHost = target.host,
                                breadcrumbs = replaceRootBreadcrumb(tab.breadcrumbs, target.displayName),
                                statusNotice = if (merged.second) "Updated IP → ${target.host}" else tab.statusNotice,
                            )
                        }
                        if (merged.second) {
                            state.update {
                                it.copy(lastAutoMergeNotice = "Updated ${target.displayName} IP → ${target.host} (credentials preserved)")
                            }
                        }
                    }
                    selectProfile(target)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ensureActive()
                    state.update { it.copy(errorMessage = "Could not connect host: ${e.message}", isLoading = false) }
                }
            }
            return
        }
        if (!host.protocol.supportsCredentials) saveAndConnectProfile(host.toHostProfile())
    }

    fun deleteProfile(profileId: String) {
        scope.launch {
            try {
                // Stopped first: a listing still failing over could save the host again.
                val removedTabIds = state.value.tabs.filter { it.profile.id == profileId }.map { it.tabId }.toSet()
                removedTabIds.forEach { tabJobs.remove(it)?.cancel() }
                profileStore.deleteProfile(profileId)
                removedTabIds.forEach(tabTrails::remove)
                state.update { current ->
                    val firstRemovedIdx = current.tabs.indexOfFirst { it.tabId in removedTabIds }
                    val remaining = current.tabs.filterNot { it.tabId in removedTabIds }
                    val nextActive = if (current.activeTabId in removedTabIds) {
                        remaining.getOrNull(firstRemovedIdx.coerceAtLeast(0).coerceAtMost(remaining.lastIndex))?.tabId
                    } else {
                        current.activeTabId
                    }
                    current
                        .copy(hostStatusNotices = current.hostStatusNotices - profileId)
                        .withTabs(remaining, nextActive)
                }
                directoryCache.invalidateHost(profileId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                updateTabsForProfile(profileId) { it.copy(isLoading = false) }
                state.update { it.copy(errorMessage = "Could not remove host data: ${e.message}") }
            }
        }
    }

    fun mergeSavedProfiles(primaryId: String, secondaryId: String) {
        if (primaryId == secondaryId) return
        val profiles = state.value.savedProfiles
        val primary = profiles.find { it.id == primaryId } ?: return
        val secondary = profiles.find { it.id == secondaryId } ?: return
        val combinedHosts = (listOf(primary.host, secondary.host) + primary.knownHosts + secondary.knownHosts)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val merged = primary.copy(
            knownHosts = combinedHosts,
            deviceFingerprint = primary.deviceFingerprint?.takeIf { it.isNotBlank() }
                ?: secondary.deviceFingerprint?.takeIf { it.isNotBlank() },
            hostname = primary.hostname?.takeIf { it.isNotBlank() }
                ?: secondary.hostname?.takeIf { it.isNotBlank() },
            macAddress = primary.macAddress?.takeIf { it.isNotBlank() }
                ?: secondary.macAddress?.takeIf { it.isNotBlank() },
            controlUrl = primary.controlUrl?.takeIf { it.isNotBlank() }
                ?: secondary.controlUrl?.takeIf { it.isNotBlank() },
            lastActiveHost = primary.lastActiveHost?.takeIf { it.isNotBlank() } ?: primary.host,
        )
        scope.launch {
            try {
                // Cancel in-flight jobs for secondaryId before deleting so stale failover cannot resurrect it.
                state.value.tabs
                    .filter { it.profile.id == secondaryId }
                    .forEach { tabJobs.remove(it.tabId)?.cancel() }
                profileStore.saveProfile(merged)
                // Pinned folders belong to a host; move them to the kept host before the other one is deleted.
                profileStore.favoriteFoldersFlow.first()
                    .filter { it.hostId == secondaryId }
                    .forEach {
                        // The bookmark id is "<host>:<path>", so it is rebuilt for the kept host.
                        profileStore.saveFavoriteFolder(
                            it.copy(id = "$primaryId:${it.fullPath}", hostId = primaryId, hostDisplayName = merged.displayName),
                        )
                    }
                profileStore.deleteProfile(secondaryId)
                directoryCache.invalidateHost(secondaryId)
                state.update { current ->
                    val updatedTabs = current.tabs.map { tab ->
                        if (tab.profile.id == primaryId || tab.profile.id == secondaryId) {
                            tab.copy(
                                profile = merged,
                                activeEndpointHost = merged.host,
                                breadcrumbs = replaceRootBreadcrumb(tab.breadcrumbs, merged.displayName),
                                statusNotice = "Merged ${secondary.displayName} (${merged.knownHosts.size} IPs)",
                            )
                        } else tab
                    }
                    current
                        .withTabs(updatedTabs, current.activeTabId)
                        .copy(lastAutoMergeNotice = "Merged ${secondary.displayName} into ${merged.displayName} (${merged.knownHosts.size} IPs)")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                state.update { it.copy(errorMessage = "Could not merge hosts: ${e.message}") }
            }
        }
    }

    fun addAlternateIpToProfile(profileId: String, alternateHost: String) {
        val clean = alternateHost.trim()
        if (clean.isEmpty()) return
        val profile = findProfile(profileId) ?: return
        val mergedHosts = (profile.knownHosts + listOf(profile.host, clean))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (mergedHosts == profile.knownHosts) return
        val updated = profile.copy(knownHosts = mergedHosts)
        scope.launch {
            try {
                profileStore.saveProfile(updated)
                updateTabsForProfile(profileId) { it.copy(profile = updated) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                state.update { it.copy(errorMessage = "Could not add alternate IP: ${e.message}") }
            }
        }
    }

    fun removeAlternateIpFromProfile(profileId: String, hostToRemove: String) {
        val clean = hostToRemove.trim()
        if (clean.isEmpty()) return
        val profile = findProfile(profileId) ?: return
        val remaining = profile.knownHosts
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals(clean, ignoreCase = true) }
            .distinct()
        if (remaining.isEmpty()) return
        val nextActive = if (profile.host.equals(clean, ignoreCase = true)) remaining.first() else profile.host
        val nextLastActive = if (profile.lastActiveHost?.equals(clean, ignoreCase = true) == true) nextActive
            else profile.lastActiveHost
        val updated = profile.copy(
            host = nextActive,
            knownHosts = remaining,
            lastActiveHost = nextLastActive,
        )
        scope.launch {
            try {
                profileStore.saveProfile(updated)
                updateTabsForProfile(profileId) {
                    it.copy(profile = updated, activeEndpointHost = updated.host)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                state.update { it.copy(errorMessage = "Could not remove IP: ${e.message}") }
            }
        }
    }

    fun detectActiveIpForActiveTab() {
        state.value.activeProfile?.let { probeAndSwitchActiveIp(it.id) }
    }

    fun probeAndSwitchActiveIp(profileId: String) {
        val profile = findProfile(profileId) ?: return
        val resolver = endpointResolver ?: run {
            setHostStatusNotice(profileId, "IP check unavailable")
            return
        }
        val candidates = profile.allCandidateHosts()
        scope.launch {
            try {
                setHostStatusNotice(profileId, "Checking ${candidates.size} IPs...")
                val activeIp = resolver.resolveActiveEndpoint(profile)
                ensureActive()
                // Read again: the host may have been edited while the probe was running.
                val fresh = findProfile(profileId) ?: return@launch
                if (!activeIp.isNullOrBlank()) {
                    val changed = !activeIp.equals(fresh.host, ignoreCase = true) ||
                        fresh.lastActiveHost?.equals(activeIp, ignoreCase = true) != true
                    val updated = fresh.withActiveEndpointHost(activeIp)
                    if (changed) {
                        profileStore.saveProfile(updated)
                    }
                    val notice = if (changed) "Switched to active IP $activeIp"
                        else "Active IP confirmed: $activeIp"
                    state.update { current ->
                        val updatedTabs = current.tabs.map { tab ->
                            if (tab.profile.id == profileId) {
                                tab.copy(
                                    profile = updated,
                                    activeEndpointHost = activeIp,
                                    statusNotice = notice,
                                )
                            } else tab
                        }
                        current
                            .copy(hostStatusNotices = current.hostStatusNotices + (profileId to notice))
                            .withTabs(updatedTabs, current.activeTabId)
                    }
                } else {
                    setHostStatusNotice(profileId, "No reachable IP (${candidates.size} checked)")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                setHostStatusNotice(profileId, "IP check failed: ${e.message ?: "unreachable"}")
            }
        }
    }

    fun dismissMergeNotice() {
        state.update { it.copy(lastAutoMergeNotice = null) }
    }

    fun dismissError() {
        val activeId = state.value.activeTabId
        state.update { current ->
            if (activeId == null) {
                current.copy(errorMessage = null)
            } else {
                val updatedTabs = current.tabs.map { tab ->
                    if (tab.tabId == activeId) tab.copy(errorMessage = null) else tab
                }
                current.withTabs(updatedTabs, activeId).copy(errorMessage = null)
            }
        }
    }

    fun dismissTabStatusNotice(tabId: String) {
        val profileId = state.value.tabs.firstOrNull { it.tabId == tabId }?.profile?.id
        state.update { current ->
            val updatedTabs = current.tabs.map { tab ->
                if (tab.tabId == tabId) tab.copy(statusNotice = null) else tab
            }
            val notices = if (profileId != null) current.hostStatusNotices - profileId else current.hostStatusNotices
            current.copy(hostStatusNotices = notices).withTabs(updatedTabs, current.activeTabId)
        }
    }

    fun dismissHostStatusNotice(profileId: String) {
        state.update { current ->
            val updatedTabs = current.tabs.map { tab ->
                if (tab.profile.id == profileId) tab.copy(statusNotice = null) else tab
            }
            current
                .copy(hostStatusNotices = current.hostStatusNotices - profileId)
                .withTabs(updatedTabs, current.activeTabId)
        }
    }

    private fun setHostStatusNotice(profileId: String, notice: String) {
        state.update { current ->
            val updatedTabs = current.tabs.map { tab ->
                if (tab.profile.id == profileId) tab.copy(statusNotice = notice) else tab
            }
            current
                .copy(hostStatusNotices = current.hostStatusNotices + (profileId to notice))
                .withTabs(updatedTabs, current.activeTabId)
        }
    }

    fun toggleFavoriteHost(profileId: String) {
        val current = findProfile(profileId) ?: return
        val previousFavorite = current.isFavorite
        val toggled = !previousFavorite
        state.update { ui ->
            val updatedProfiles = ui.savedProfiles.map { profile ->
                if (profile.id == profileId) profile.copy(isFavorite = toggled) else profile
            }
            val updatedTabs = ui.tabs.map { tab ->
                if (tab.profile.id == profileId) tab.copy(profile = tab.profile.copy(isFavorite = toggled)) else tab
            }
            ui.copy(savedProfiles = updatedProfiles).withTabs(updatedTabs, ui.activeTabId)
        }
        scope.launch {
            try {
                profileStore.toggleFavoriteHost(profileId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                state.update { ui ->
                    val revertedProfiles = ui.savedProfiles.map { profile ->
                        if (profile.id == profileId) profile.copy(isFavorite = previousFavorite) else profile
                    }
                    val revertedTabs = ui.tabs.map { tab ->
                        if (tab.profile.id == profileId) {
                            tab.copy(profile = tab.profile.copy(isFavorite = previousFavorite))
                        } else tab
                    }
                    ui.copy(savedProfiles = revertedProfiles)
                        .withTabs(revertedTabs, ui.activeTabId, fallbackError = "Could not update favorite: ${e.message}")
                }
            }
        }
    }

    fun pinCurrentFolderAsFavorite() {
        val tab = activeTab() ?: return
        val path = tab.currentPath
        if (path.isBlank()) return
        val bookmarkId = "${tab.profile.id}:$path"
        if (state.value.favoriteFolders.any { it.id == bookmarkId }) {
            deleteFavoriteFolder(bookmarkId)
            return
        }
        val folderName = tab.breadcrumbs.lastOrNull()?.takeIf { it.isNotBlank() }
            ?: path.substringAfterLast('/').ifBlank { tab.profile.displayName }
        val bookmark = FavoriteFolderBookmark(
            id = bookmarkId,
            hostId = tab.profile.id,
            hostDisplayName = tab.profile.displayName,
            folderName = folderName,
            fullPath = path,
        )
        scope.launch {
            try {
                profileStore.saveFavoriteFolder(bookmark)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                state.update { it.copy(errorMessage = "Could not pin folder: ${e.message}") }
            }
        }
    }

    fun isCurrentFolderFavorited(): Boolean {
        val tab = activeTab() ?: return false
        return isFolderFavorited(tab.profile, tab.currentPath, state.value.favoriteFolders)
    }

    fun deleteFavoriteFolder(bookmarkId: String) {
        scope.launch {
            try {
                profileStore.deleteFavoriteFolder(bookmarkId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                state.update { it.copy(errorMessage = "Could not remove favorite folder: ${e.message}") }
            }
        }
    }

    fun openFavoriteFolder(bookmark: FavoriteFolderBookmark) {
        val profile = state.value.savedProfiles.find { it.id == bookmark.hostId }
            ?: state.value.tabs.firstOrNull { it.profile.id == bookmark.hostId }?.profile
            ?: return
        val trail = if (bookmark.fullPath.isBlank()) {
            emptyList()
        } else if (profile.protocol == NetworkProtocol.DLNA || profile.protocol == NetworkProtocol.PLEX) {
            // These paths are opaque request addresses, not folder names joined by slashes.
            listOf(
                NetworkEntry(
                    id = "fav-${bookmark.id}",
                    name = bookmark.folderName,
                    fullPath = bookmark.fullPath,
                    isDirectory = true,
                )
            )
        } else {
            val segments = bookmark.fullPath.replace('\\', '/').trim('/').split('/').filter(String::isNotBlank)
            if (segments.isEmpty()) emptyList()
            else segments.indices.map { idx ->
                val path = segments.take(idx + 1).joinToString("/")
                val label = if (idx == segments.lastIndex) bookmark.folderName.ifBlank { segments[idx] } else segments[idx]
                NetworkEntry(
                    id = "fav-${profile.id}:$path",
                    name = label,
                    fullPath = path,
                    isDirectory = true,
                )
            }
        }
        val existing = state.value.tabs.firstOrNull { it.profile.id == profile.id }
        val tabId = if (existing != null) {
            switchTab(existing.tabId)
            existing.tabId
        } else {
            val newTabId = "tab-${profile.id}-${UUID.randomUUID()}"
            val newTab = NetworkTabState(
                tabId = newTabId,
                profile = profile,
                activeEndpointHost = profile.host,
                presentation = BrowserPresentation(
                    sortField = state.value.presentation.sortField,
                    sortOrder = state.value.presentation.sortOrder,
                ),
            )
            tabTrails[newTabId] = trail
            state.update { current -> current.withTabs(current.tabs + newTab, newTabId) }
            newTabId
        }
        browse(tabId, profile, trail, forceRefresh = false)
    }

    fun openFolder(entry: NetworkEntry) {
        if (!entry.isDirectory) return
        val tab = activeTab() ?: return
        val trail = tabTrails[tab.tabId].orEmpty()
        browse(tab.tabId, tab.profile, trail + entry)
    }

    fun navigateUp() {
        val tab = activeTab() ?: return
        val trail = tabTrails[tab.tabId].orEmpty()
        navigateToBreadcrumb(trail.size - 1)
    }

    fun navigateToBreadcrumb(index: Int) {
        val tab = activeTab() ?: return
        val trail = tabTrails[tab.tabId].orEmpty()
        if (index in 0 until trail.size) browse(tab.tabId, tab.profile, trail.take(index))
    }

    fun refreshCurrentDirectory() {
        val tab = activeTab() ?: return
        val trail = tabTrails[tab.tabId].orEmpty()
        browse(tab.tabId, tab.profile, trail, forceRefresh = true)
    }

    private fun browse(
        tabId: String,
        profile: NetworkHostProfile,
        trail: List<NetworkEntry>,
        forceRefresh: Boolean = false,
    ) {
        tabJobs.remove(tabId)?.cancel()
        val path = trail.lastOrNull()?.fullPath.orEmpty()
        val crumbs = listOf(profile.displayName) + trail.map { it.name }
        tabTrails[tabId] = trail

        fun showDirectory(cached: CachedDirectoryListing? = null) {
            updateTab(tabId) { tab ->
                val keep = forceRefresh && tab.profile == profile && tab.currentPath == path
                tab.copy(
                    profile = profile,
                    currentPath = path,
                    breadcrumbs = crumbs,
                    entries = if (keep) tab.entries else cached?.entries.orEmpty(),
                    searchQuery = if (keep) tab.searchQuery else "",
                    lastUpdatedEpochMs = if (keep) tab.lastUpdatedEpochMs else cached?.updatedAtEpochMs,
                    isFromCache = if (keep) tab.isFromCache else cached != null,
                    isLoading = cached == null,
                    isConnected = false,
                    activeEndpointHost = profile.host,
                    errorMessage = null,
                )
            }
        }

        tabJobs[tabId] = scope.launch {
            var activeProfile = profile
            try {
                val cached = if (forceRefresh) null else directoryCache.get(activeProfile.id, path)
                ensureActive()
                if (state.value.tabs.none { it.tabId == tabId }) return@launch
                showDirectory(cached)
                if (cached != null) return@launch

                val entries = try {
                    networkRepository.listDirectory(activeProfile, path).getOrThrow()
                } catch (e: CancellationException) {
                    throw e
                } catch (initialError: Exception) {
                    val resolver = endpointResolver
                    if (resolver != null && activeProfile.allCandidateHosts().size > 1) {
                        val activeIp = try {
                            resolver.resolveActiveEndpoint(activeProfile)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Exception) {
                            null
                        }
                        ensureActive()
                        if (!activeIp.isNullOrBlank() && !activeIp.equals(activeProfile.host, ignoreCase = true)) {
                            // An open port is not proof this is the server, so the address is saved and shown
                            // only once it has listed the folder.
                            val listed = networkRepository.listDirectory(
                                activeProfile.withActiveEndpointHost(activeIp), path,
                            ).getOrThrow()
                            ensureActive()
                            // Re-read fresh profile from savedProfiles so failover never overwrites edited passwords
                            // or resurrects a deleted profile.
                            val fresh = state.value.savedProfiles.find { it.id == activeProfile.id }
                            val switched = (fresh ?: activeProfile).withActiveEndpointHost(activeIp)
                            activeProfile = switched
                            if (fresh != null) {
                                profileStore.saveProfile(switched)
                            }
                            updateTabsForProfile(switched.id) { tab ->
                                tab.copy(
                                    profile = switched,
                                    activeEndpointHost = activeIp,
                                    statusNotice = if (tab.tabId == tabId) "Switched to active IP $activeIp" else tab.statusNotice,
                                )
                            }
                            listed
                        } else {
                            throw initialError
                        }
                    } else {
                        throw initialError
                    }
                }
                ensureActive()
                directoryCache.put(activeProfile.id, path, entries)
                ensureActive()
                updateTab(tabId) { tab ->
                    tab.copy(
                        entries = entries,
                        isFromCache = false,
                        isConnected = true,
                        lastUpdatedEpochMs = System.currentTimeMillis(),
                        isLoading = false,
                        errorMessage = null,
                        activeEndpointHost = activeProfile.host,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                updateTab(tabId) { tab ->
                    val needsReset = tab.currentPath != path
                    tab.copy(
                        currentPath = if (needsReset) path else tab.currentPath,
                        breadcrumbs = if (needsReset) crumbs else tab.breadcrumbs,
                        entries = if (needsReset) emptyList() else tab.entries,
                        isLoading = false,
                        errorMessage = "Cannot open ${activeProfile.displayName}. ${e.message ?: "Check Wi-Fi and host settings."}",
                    )
                }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        val tab = activeTab() ?: return
        updateTab(tab.tabId) { it.copy(searchQuery = query) }
    }

    fun setPresentation(presentation: BrowserPresentation) {
        val tab = activeTab() ?: return
        val sortChanged = tab.presentation.sortField != presentation.sortField ||
            tab.presentation.sortOrder != presentation.sortOrder
        if (sortChanged) {
            savedSortField = presentation.sortField
            savedSortOrder = presentation.sortOrder
        }
        updateTab(tab.tabId) { it.copy(presentation = presentation) }
        if (sortChanged) {
            scope.launch { settingsStore?.setNetworkSorting(presentation.sortField, presentation.sortOrder) }
        }
    }

    fun previewItem(tabId: String?, entry: NetworkEntry): VideoItem? {
        if (tabId == null || entry.isDirectory) return null
        val tab = state.value.tabs.firstOrNull { it.tabId == tabId } ?: return null
        val mediaServerVideo = tab.profile.protocol in setOf(NetworkProtocol.JELLYFIN, NetworkProtocol.PLEX) &&
            entry.durationMs > 0L
        val videoEntry = isPreviewableVideoName(entry.name) ||
            entry.mimeType?.startsWith("video/", ignoreCase = true) == true || mediaServerVideo
        if (!videoEntry) return null
        return networkRepository.toVideoItem(tab.profile, entry)
    }

    suspend fun getThumbnail(item: VideoItem): ByteArray? =
        if (item.sourceType != MediaSourceType.LOCAL && isMeteredNetwork()) null
        else thumbnailProvider?.getThumbnail(item)

    fun playEntry(entry: NetworkEntry) {
        val tab = activeTab() ?: return
        // The queue is the whole folder in on-screen order; a search only picks where to start.
        val videos = BrowserPresentationOrdering.groupNetworkEntries(
            BrowserPresentationOrdering.sortNetworkEntries(tab.entries, tab.presentation),
            tab.presentation.groupBy,
            tab.presentation,
        ).flatMap { it.items }.filterNot { it.isDirectory }
        val index = videos.indexOf(entry)
        if (index >= 0) playlistController.setQueue(videos.map { networkRepository.toVideoItem(tab.profile, it) }, index)
    }

    fun enqueueEntry(entry: NetworkEntry) {
        val tab = activeTab() ?: return
        if (!entry.isDirectory) playlistController.enqueue(networkRepository.toVideoItem(tab.profile, entry))
    }

    private suspend fun reconcileDiscoveredHosts(
        discoveredHosts: List<DiscoveredHost>,
    ) {
        if (reconciling) {
            reconcilePending = true
            return
        }
        reconciling = true
        try {
            var hostsToProcess = discoveredHosts
            while (true) {
                reconcilePending = false
                for (discovered in hostsToProcess) {
                    // Read for every host: the user can edit or delete one while another is being saved.
                    val saved = profileStore.profilesFlow.first()
                    val matched = findMatchingSavedProfile(discovered, saved) ?: continue
                    val result = mergeIfNeeded(matched, discovered) ?: continue
                    val (merged, ipChanged) = result
                    if (lastAutoMergedByProfile[merged.id] == merged) continue
                    try {
                        profileStore.saveProfile(merged)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        continue
                    }
                    lastAutoMergedByProfile[merged.id] = merged
                    updateTabsForProfile(merged.id) { tab ->
                        tab.copy(
                            profile = merged,
                            activeEndpointHost = merged.host,
                            breadcrumbs = replaceRootBreadcrumb(tab.breadcrumbs, merged.displayName),
                            statusNotice = if (ipChanged) "Updated IP → ${merged.host}" else tab.statusNotice,
                        )
                    }
                    if (ipChanged) {
                        state.update {
                            it.copy(lastAutoMergeNotice = "Updated ${merged.displayName} IP → ${merged.host} (credentials preserved)")
                        }
                    }
                }
                if (!reconcilePending) break
                hostsToProcess = state.value.discoveredHosts
            }
        } finally {
            reconciling = false
            reconcilePending = false
        }
    }

    private fun mergeIfNeeded(
        matched: NetworkHostProfile,
        discovered: DiscoveredHost,
    ): Pair<NetworkHostProfile, Boolean>? {
        if (matched.hasConflictingIdentity(discovered.deviceFingerprint, discovered.macAddress)) return null
        val cleanHost = discovered.host.trim()
        val ipChanged = cleanHost.isNotEmpty() && !matched.host.equals(cleanHost, ignoreCase = true)
        val newKnownIp = cleanHost.isNotEmpty() && matched.knownHosts.none { it.equals(cleanHost, ignoreCase = true) }
        val addsMetadata = (matched.macAddress.isNullOrBlank() && !discovered.macAddress.isNullOrBlank()) ||
            (matched.deviceFingerprint.isNullOrBlank() && !discovered.deviceFingerprint.isNullOrBlank()) ||
            (matched.hostname.isNullOrBlank() && !discovered.hostname.isNullOrBlank())
        if (!ipChanged && !newKnownIp && !addsMetadata) return null
        val merged = matched.withMergedEndpoint(
            newHost = cleanHost.ifEmpty { matched.host },
            newFingerprint = discovered.deviceFingerprint,
            newHostname = discovered.hostname,
            newMac = discovered.macAddress,
            newDisplayName = discovered.displayName,
            newControlUrl = discovered.controlUrl,
        )
        return if (merged == matched) null else merged to ipChanged
    }

    private fun matchProfileFallback(
        discovered: DiscoveredHost,
        savedProfiles: List<NetworkHostProfile>,
    ): NetworkHostProfile? {
        val sameProtocol = savedProfiles.filter {
            it.protocol == discovered.protocol &&
                !it.hasConflictingIdentity(discovered.deviceFingerprint, discovered.macAddress)
        }
        if (sameProtocol.isEmpty()) return null

        val fp = discovered.deviceFingerprint?.trim()?.takeIf { it.isNotEmpty() }
        if (fp != null) {
            sameProtocol.firstOrNull { it.deviceFingerprint?.trim().equals(fp, ignoreCase = true) }?.let { return it }
        }

        val mac = normalizeMac(discovered.macAddress)
        if (mac != null) {
            sameProtocol.firstOrNull { normalizeMac(it.macAddress) == mac }?.let { return it }
        }

        val hostname = normalizeHostname(discovered.hostname)
        if (hostname != null) {
            sameProtocol.firstOrNull { normalizeHostname(it.hostname) == hostname }?.let { return it }
        }

        val host = discovered.host.trim()
        if (host.isNotEmpty()) {
            sameProtocol.firstOrNull { candidate ->
                candidate.port == discovered.port &&
                    candidate.allCandidateHosts().any { it.equals(host, ignoreCase = true) }
            }?.let { return it }
        }
        return null
    }

    private fun activeTab(): NetworkTabState? {
        val current = state.value
        val activeId = current.activeTabId ?: return null
        return current.tabs.firstOrNull { it.tabId == activeId }
    }

    private fun findProfile(profileId: String): NetworkHostProfile? =
        state.value.savedProfiles.find { it.id == profileId }
            ?: state.value.tabs.firstOrNull { it.profile.id == profileId }?.profile

    private fun updateTab(tabId: String, transform: (NetworkTabState) -> NetworkTabState) {
        state.update { current ->
            val idx = current.tabs.indexOfFirst { it.tabId == tabId }
            if (idx < 0) return@update current
            val updated = current.tabs.toMutableList()
            updated[idx] = transform(updated[idx])
            current.withTabs(updated, current.activeTabId)
        }
    }

    private fun updateTabsForProfile(profileId: String, transform: (NetworkTabState) -> NetworkTabState) {
        state.update { current ->
            var changed = false
            val updated = current.tabs.map { tab ->
                if (tab.profile.id == profileId) {
                    changed = true
                    transform(tab)
                } else tab
            }
            if (!changed) current else current.withTabs(updated, current.activeTabId)
        }
    }

    private fun replaceRootBreadcrumb(breadcrumbs: List<String>, newRoot: String): List<String> =
        if (breadcrumbs.isEmpty()) listOf(newRoot) else listOf(newRoot) + breadcrumbs.drop(1)

    private fun NetworkHostProfile.withActiveEndpointHost(activeIp: String): NetworkHostProfile =
        withActiveHost(activeIp).let { active ->
            if (active.protocol != NetworkProtocol.DLNA || active.controlUrl.isNullOrBlank()) active
            else rewriteUrlHost(active.controlUrl, activeIp)?.let { active.copy(controlUrl = it) } ?: active
        }

    private fun rewriteUrlHost(value: String, host: String): String? = runCatching {
        val uri = java.net.URI(value)
        val rawAuthority = uri.rawAuthority ?: return null
        val userInfo = uri.rawUserInfo?.let { "$it@" }.orEmpty()
        val port = uri.port.takeIf { it >= 0 }?.let { ":$it" }.orEmpty()
        val replacementHost = host.trim().removePrefix("[").removeSuffix("]")
            .let { if (':' in it) "[$it]" else it }
        val newAuthority = userInfo + replacementHost + port
        val prefix = "${uri.scheme}://$rawAuthority"
        if (value.startsWith(prefix, ignoreCase = true)) {
            "${uri.scheme}://$newAuthority${value.substring(prefix.length)}"
        } else {
            java.net.URI(uri.scheme, newAuthority, uri.path, uri.query, uri.fragment).toASCIIString()
        }
    }.getOrNull()

    private fun normalizeMac(raw: String?): String? =
        raw?.trim()?.uppercase()?.replace('-', ':')?.takeIf { it.isNotEmpty() }

    private fun normalizeHostname(raw: String?): String? =
        raw?.trim()?.trimEnd('.')?.lowercase()?.takeIf { it.isNotEmpty() }

    private fun isFolderFavorited(
        profile: NetworkHostProfile?,
        currentPath: String,
        favoriteFolders: List<FavoriteFolderBookmark>,
    ): Boolean {
        if (profile == null || currentPath.isBlank()) return false
        val bookmarkId = "${profile.id}:$currentPath"
        return favoriteFolders.any { it.id == bookmarkId }
    }

    private fun NetworkHubUiState.withTabs(
        tabs: List<NetworkTabState>,
        activeTabId: String?,
        fallbackError: String? = null,
    ): NetworkHubUiState {
        val resolvedActiveId = activeTabId?.takeIf { id -> tabs.any { it.tabId == id } }
            ?: tabs.lastOrNull()?.tabId
        val active = resolvedActiveId?.let { id -> tabs.find { it.tabId == id } }
        // A hub-wide failure (saving or removing a host) stays until dismissed; a tab's own error follows its tab.
        val hubError = errorMessage?.takeIf { shown ->
            shown != this.tabs.find { it.tabId == this.activeTabId }?.errorMessage
        }
        return copy(
            tabs = tabs,
            activeTabId = resolvedActiveId,
            activeProfile = active?.profile,
            currentPath = active?.currentPath.orEmpty(),
            breadcrumbs = active?.breadcrumbs.orEmpty(),
            entries = active?.entries.orEmpty(),
            isFromCache = active?.isFromCache ?: false,
            lastUpdatedEpochMs = active?.lastUpdatedEpochMs,
            searchQuery = active?.searchQuery.orEmpty(),
            presentation = active?.presentation ?: BrowserPresentation(
                sortField = savedSortField ?: BrowserSortField.NAME,
                sortOrder = savedSortOrder,
            ),
            isLoading = active?.isLoading ?: false,
            isConnected = active?.isConnected ?: false,
            isActiveFolderFavorited = isFolderFavorited(active?.profile, active?.currentPath.orEmpty(), favoriteFolders),
            errorMessage = active?.errorMessage ?: fallbackError ?: hubError,
        )
    }
}
