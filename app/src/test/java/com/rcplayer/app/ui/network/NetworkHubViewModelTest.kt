package com.rcplayer.app.ui.network

import com.rcplayer.app.core.contracts.*
import com.rcplayer.app.core.model.*
import com.rcplayer.app.data.library.PlaylistManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class NetworkHubViewModelTest {
    private val profile = NetworkHostProfile("nas", "NAS", NetworkProtocol.FTP, "nas.local")
    private val folder = NetworkEntry("a", "Films", "opaque:17", true)
    private val first = NetworkEntry("1", "One.mp4", "1", false)
    private val second = NetworkEntry("2", "Two.mp4", "2", false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val services = Services()
    private val playlist = PlaylistManager()
    private val vm = NetworkHubViewModel(services, services, services, services, services,
        { listOf(VideoItem("local", "Local", "file:///local", MediaSourceType.LOCAL)) }, playlist, scope, Dispatchers.Unconfined)
    private val state get() = vm.uiState.value

    @After fun close() = scope.cancel()

    @Test fun cachedRootAndFolderAreImmediateUntilExplicitRefresh() = runBlocking {
        val loading = mutableListOf<Boolean>()
        scope.launch { vm.uiState.collect { loading += it.isLoading } }
        services.put("nas", "", listOf(folder))
        services.put("nas", "opaque:17", listOf(first))
        vm.selectProfile(profile)
        assertEquals(listOf(folder), state.entries)
        assertTrue(state.isFromCache)
        assertFalse(state.isLoading)
        vm.openFolder(folder)
        assertEquals(listOf(first), state.entries)
        assertTrue(state.isFromCache)
        assertFalse(state.isLoading)
        assertTrue(services.calls.isEmpty())
        assertFalse(loading.contains(true))

        services.result = Result.success(listOf(second))
        vm.refreshCurrentDirectory()
        assertEquals(listOf("nas" to "opaque:17"), services.calls)
        assertEquals(listOf(second), services.get("nas", "opaque:17")?.entries)
        assertFalse(state.isFromCache)
        assertTrue(state.isConnected)
        vm.navigateUp()
        assertEquals(listOf(folder), state.entries)
        vm.openFolder(folder)
        assertEquals(listOf(second), state.entries)
        vm.navigateToBreadcrumb(0)
        assertEquals("", state.currentPath)
        assertEquals(1, services.calls.size)
    }

    @Test fun emptyCacheHitAndLateResponseCannotReplaceSelectedHost() = runBlocking {
        services.pending = CompletableDeferred()
        vm.selectProfile(profile)
        assertTrue(state.isLoading)
        services.put("other", "", emptyList())
        vm.selectProfile(profile.copy(id = "other"))
        services.pending!!.complete(listOf(first))
        assertTrue(state.entries.isEmpty())
        assertTrue(state.isFromCache)
        assertEquals(listOf("nas" to ""), services.calls)
    }

    @Test fun discoveryAndQuickSavePreserveServerDetails() {
        vm.toggleScan()
        assertTrue(state.isScanning)
        for (protocol in listOf(NetworkProtocol.DLNA, NetworkProtocol.RC_SHARE)) {
            val host = DiscoveredHost(protocol.name, "TV", "tv.local", 8090, protocol,
                controlUrl = "http://tv.local/control", basePath = "/movies")
            services.discoveredHostsFlow.value = listOf(host)
            vm.quickAddDiscoveredHost(state.discoveredHosts.single())
            assertEquals(host.toHostProfile(), state.activeProfile)
            assertTrue(host.toHostProfile() in state.savedProfiles)
            assertEquals(host.id to "", services.calls.last())
        }
        vm.toggleScan()
        assertFalse(state.isScanning)
    }

    @Test fun sharingUsesDeviceVideosAndStops() {
        vm.toggleLocalSharing()
        assertTrue(state.localShareState.isRunning)
        assertEquals(1, state.localShareState.sharedVideoCount)
        vm.toggleLocalSharing()
        assertFalse(state.localShareState.isRunning)
    }

    @Test fun playUsesWholeFolderEvenWhenFiltered() {
        services.result = Result.success(listOf(first, folder, second))
        vm.selectProfile(profile)
        vm.updateSearchQuery("Two")
        vm.playEntry(second)
        assertEquals(listOf("1", "2"), playlist.queueFlow.value.items.map { it.id })
        assertEquals(1, playlist.queueFlow.value.currentIndex)
        assertEquals(2, state.queueCount)
        vm.enqueueEntry(first)
        assertEquals(3, state.queueCount)
        assertEquals("1", playlist.queueFlow.value.items.last().id)
    }

    @Test fun failedListingCanBeRetried() {
        services.result = Result.failure(IllegalStateException("Offline"))
        vm.selectProfile(profile)
        assertTrue(state.errorMessage.orEmpty().contains("Offline"))
        assertFalse(state.isLoading)
        services.result = Result.success(listOf(first))
        vm.refreshCurrentDirectory()
        assertEquals(2, services.calls.size)
        assertNull(state.errorMessage)
        assertEquals(listOf(first), state.entries)
    }

    @Test fun editingEndpointAndDeletingProfileInvalidateOldListings() = runBlocking {
        vm.saveAndConnectProfile(profile)
        services.result = Result.success(listOf(second))
        vm.saveAndConnectProfile(profile.copy(host = "new.local"))
        assertEquals(listOf(second), state.entries)
        vm.deleteProfile("nas")
        assertNull(state.activeProfile)
        assertTrue(state.savedProfiles.isEmpty())
        assertNull(services.get("nas", ""))
    }

    private class Services : NetworkProfileStore, NetworkDirectoryCache, NetworkBrowserRepository,
        NetworkDiscoveryService, LocalShareServer {
        override val profilesFlow = MutableStateFlow(emptyList<NetworkHostProfile>())
        override suspend fun saveProfile(profile: NetworkHostProfile) {
            profilesFlow.value = profilesFlow.value.filterNot { it.id == profile.id } + profile
        }
        override suspend fun deleteProfile(profileId: String) {
            profilesFlow.value = profilesFlow.value.filterNot { it.id == profileId }
        }

        private val cache = mutableMapOf<Pair<String, String>, CachedDirectoryListing>()
        override suspend fun get(hostId: String, path: String) = cache[hostId to path]
        override suspend fun put(hostId: String, path: String, entries: List<NetworkEntry>) {
            cache[hostId to path] = CachedDirectoryListing(hostId, path, entries, 123L)
        }
        override suspend fun invalidateHost(hostId: String) { cache.keys.removeAll { it.first == hostId } }
        override suspend fun clear() = cache.clear()

        val calls = mutableListOf<Pair<String, String>>()
        var pending: CompletableDeferred<List<NetworkEntry>>? = null
        var result = Result.success(emptyList<NetworkEntry>())
        override suspend fun testConnection(profile: NetworkHostProfile) = error("No preflight")
        override suspend fun listDirectory(profile: NetworkHostProfile, path: String): Result<List<NetworkEntry>> {
            calls += profile.id to path
            return pending?.let { Result.success(it.await()) } ?: result
        }
        override fun toVideoItem(profile: NetworkHostProfile, entry: NetworkEntry) =
            VideoItem(entry.id, entry.name, entry.fullPath, MediaSourceType.NETWORK)

        override val discoveredHostsFlow = MutableStateFlow(emptyList<DiscoveredHost>())
        override val isScanningFlow = MutableStateFlow(false)
        override fun startScan() { isScanningFlow.value = true }
        override fun stopScan() { isScanningFlow.value = false }
        override val stateFlow = MutableStateFlow(LocalShareServerState())
        override fun start(videosProvider: () -> List<VideoItem>) {
            stateFlow.value = LocalShareServerState(isRunning = true, sharedVideoCount = videosProvider().size)
        }
        override fun stop() { stateFlow.value = LocalShareServerState() }
    }
}
