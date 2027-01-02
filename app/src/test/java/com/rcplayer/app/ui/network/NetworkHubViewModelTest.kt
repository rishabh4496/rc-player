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

    @Test fun previewItemsAreLimitedToVideoEntriesFromTheRequestedTab() = runBlocking {
        vm.selectProfile(profile.copy(protocol = NetworkProtocol.PLEX))
        val tabId = state.activeTabId

        assertNotNull(vm.previewItem(tabId, first))
        assertNotNull(vm.previewItem(tabId, NetworkEntry("movie", "Movie without extension", "movie-id", false, durationMs = 30_000L)))
        assertNull(vm.previewItem(tabId, NetworkEntry("image", "cover.jpg", "cover.jpg", false)))
        assertNull(vm.previewItem(null, first))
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

    @Test fun queueFollowsOnScreenSortAndIgnoresSearch() {
        services.result = Result.success(listOf(first, folder, second))
        vm.selectProfile(profile)
        vm.setPresentation(BrowserPresentation(BrowserSortField.NAME, BrowserSortOrder.DESCENDING))
        vm.updateSearchQuery("one")
        vm.playEntry(first)
        assertEquals(listOf("2", "1"), playlist.queueFlow.value.items.map { it.id })
        assertEquals(1, playlist.queueFlow.value.currentIndex)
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

    @Test fun multiTabSwitchingPreservesIndependentFolderLocationsAndCaches() = runBlocking {
        val nasFilms = NetworkEntry("nas-films", "Films", "/Films", true)
        val nasMovie = NetworkEntry("nas-m1", "Heat.mp4", "/Films/Heat.mp4", false)
        val laptop = NetworkHostProfile("laptop", "Laptop", NetworkProtocol.SMB, "192.168.1.20", shareName = "Share")
        val laptopAnime = NetworkEntry("lap-anime", "Anime", "/Anime", true)
        val laptopEp = NetworkEntry("lap-e1", "Ep01.mp4", "/Anime/Ep01.mp4", false)

        services.put("nas", "", listOf(nasFilms))
        services.put("nas", "/Films", listOf(nasMovie))
        services.put("laptop", "", listOf(laptopAnime))
        services.put("laptop", "/Anime", listOf(laptopEp))

        vm.selectProfile(profile)
        val tabAId = state.activeTabId!!
        vm.openFolder(nasFilms)
        vm.updateSearchQuery("Heat")
        assertEquals("/Films", state.currentPath)
        assertEquals(listOf(nasMovie), state.entries)

        vm.openProfileInNewTab(laptop)
        val tabBId = state.activeTabId!!
        assertNotEquals(tabAId, tabBId)
        assertEquals(2, state.tabs.size)
        vm.openFolder(laptopAnime)
        assertEquals("/Anime", state.currentPath)
        assertEquals(listOf(laptopEp), state.entries)
        assertEquals("", state.searchQuery)

        // Switch back to Tab A: exact folder trail, cached listing, and search query preserved with ZERO reload
        vm.switchTab(tabAId)
        assertEquals(tabAId, state.activeTabId)
        assertEquals("nas", state.activeProfile?.id)
        assertEquals("/Films", state.currentPath)
        assertEquals(listOf("NAS", "Films"), state.breadcrumbs)
        assertEquals(listOf(nasMovie), state.entries)
        assertEquals("Heat", state.searchQuery)
        assertTrue(state.isFromCache)
        assertTrue(services.calls.isEmpty())

        // Closing Tab B keeps Tab A completely intact
        vm.closeTab(tabBId)
        assertEquals(1, state.tabs.size)
        assertEquals(tabAId, state.activeTabId)
        assertEquals("/Films", state.currentPath)
        assertEquals(listOf(nasMovie), state.entries)
    }

    @Test fun sortPreferencesAreSharedWhileOtherPresentationStaysWithNetworkTabWithoutRefreshing() = runBlocking {
        services.put("nas", "", listOf(folder, first))
        services.put("laptop", "", emptyList())
        val laptop = NetworkHostProfile("laptop", "Laptop", NetworkProtocol.SMB, "192.168.1.20", shareName = "Share")

        vm.selectProfile(profile)
        val nasTabId = state.activeTabId!!
        val nasPresentation = BrowserPresentation(
            sortField = BrowserSortField.SIZE,
            sortOrder = BrowserSortOrder.DESCENDING,
            groupBy = BrowserGroupMode.TYPE,
            viewMode = BrowserViewMode.DETAILS,
        )
        vm.setPresentation(nasPresentation)
        vm.openProfileInNewTab(laptop)
        assertEquals(
            BrowserPresentation(sortField = BrowserSortField.SIZE, sortOrder = BrowserSortOrder.DESCENDING),
            state.presentation,
        )

        vm.switchTab(nasTabId)
        assertEquals(nasPresentation, state.presentation)
        assertTrue(services.calls.isEmpty())
    }

    @Test fun dynamicIpDiscoveryAutoMergesSameDeviceAndPreservesCredentialsAndCache() = runBlocking {
        val pc = NetworkHostProfile(
            id = "pc",
            displayName = "RISHABH-PC",
            protocol = NetworkProtocol.SMB,
            host = "192.168.1.14",
            port = 445,
            shareName = "Videos",
            username = "user",
            password = "secret",
            knownHosts = listOf("192.168.1.14"),
            deviceFingerprint = "mac:AA:BB:CC:DD:EE:FF",
            lastActiveHost = "192.168.1.14",
        )
        services.saveProfile(pc)
        services.put("pc", "", listOf(folder))
        vm.selectProfile(pc)
        assertEquals(listOf(folder), state.entries)

        val rediscovered = DiscoveredHost(
            id = "disc-pc-new",
            displayName = "RISHABH-PC",
            host = "192.168.1.27",
            port = 445,
            protocol = NetworkProtocol.SMB,
            deviceFingerprint = "mac:AA:BB:CC:DD:EE:FF",
        )
        services.discoveredHostsFlow.value = listOf(rediscovered)

        // No duplicate profile created
        assertEquals(1, state.savedProfiles.size)
        val merged = state.savedProfiles.single()
        assertEquals("pc", merged.id)
        assertEquals("192.168.1.27", merged.host)
        assertEquals("192.168.1.27", merged.lastActiveHost)
        assertTrue(merged.knownHosts.containsAll(listOf("192.168.1.14", "192.168.1.27")))
        // Credentials preserved
        assertEquals("user", merged.username)
        assertEquals("secret", merged.password)
        assertEquals("Videos", merged.shareName)
        // Directory cache NOT invalidated
        assertEquals(listOf(folder), services.get("pc", "")?.entries)
        // Active tab updated + auto-merge notice set
        assertEquals("192.168.1.27", state.tabs.single().activeEndpointHost)
        assertNotNull(state.lastAutoMergeNotice)
        assertTrue(state.lastAutoMergeNotice!!.contains("192.168.1.27"))
    }

    @Test fun activeIpFailoverSwitchesToReachableKnownHost() = runBlocking {
        val multiIpProfile = NetworkHostProfile(
            id = "multi",
            displayName = "Studio PC",
            protocol = NetworkProtocol.SMB,
            host = "192.168.1.14",
            port = 445,
            shareName = "Media",
            knownHosts = listOf("192.168.1.14", "192.168.1.27"),
            lastActiveHost = "192.168.1.14",
        )
        val failoverServices = Services().apply {
            resultsByHost["192.168.1.14"] = Result.failure(IllegalStateException("Host unreachable"))
            resultsByHost["192.168.1.27"] = Result.success(listOf(first, second))
            resolvedIp = "192.168.1.27"
            saveProfile(multiIpProfile)
        }
        val failoverVm = NetworkHubViewModel(
            failoverServices, failoverServices, failoverServices, failoverServices, failoverServices,
            { emptyList() }, playlist, scope, Dispatchers.Unconfined, endpointResolver = failoverServices,
        )

        failoverVm.selectProfile(multiIpProfile)
        val s = failoverVm.uiState.value
        assertEquals(listOf(first, second), s.entries)
        assertTrue(s.isConnected)
        assertNull(s.errorMessage)
        assertEquals("192.168.1.27", s.activeProfile?.host)
        assertEquals("192.168.1.27", s.savedProfiles.single().lastActiveHost)
        assertEquals("192.168.1.27", s.tabs.single().activeEndpointHost)
        assertTrue(s.tabs.single().statusNotice.orEmpty().contains("192.168.1.27"))
        assertEquals(listOf("192.168.1.14", "192.168.1.27"), failoverServices.calledHosts)
    }

    @Test fun anAddressThatCannotListTheFolderIsNeitherSavedNorShown() = runBlocking {
        val profile = NetworkHostProfile(
            id = "multi", displayName = "Studio PC", protocol = NetworkProtocol.SMB,
            host = "192.168.1.14", port = 445, shareName = "Media",
            knownHosts = listOf("192.168.1.14", "192.168.1.27"), lastActiveHost = "192.168.1.14",
        )
        val services = Services().apply {
            resultsByHost["192.168.1.14"] = Result.failure(IllegalStateException("Host unreachable"))
            resultsByHost["192.168.1.27"] = Result.failure(IllegalStateException("Not that server"))
            resolvedIp = "192.168.1.27"
            saveProfile(profile)
        }
        val vm = NetworkHubViewModel(
            services, services, services, services, services,
            { emptyList() }, playlist, scope, Dispatchers.Unconfined, endpointResolver = services,
        )

        vm.selectProfile(profile)

        val state = vm.uiState.value
        assertEquals("192.168.1.14", state.savedProfiles.single().host)
        assertEquals("192.168.1.14", state.activeProfile?.host)
        assertFalse(state.tabs.single().statusNotice.orEmpty().contains("192.168.1.27"))
        assertNotNull(state.errorMessage)
    }

    @Test fun manualMergeCombinesKnownHostsAndDeletesDuplicate() = runBlocking {
        val primary = NetworkHostProfile(
            id = "primary",
            displayName = "Desktop",
            protocol = NetworkProtocol.SMB,
            host = "192.168.1.14",
            port = 445,
            shareName = "Movies",
            username = "admin",
            password = "pw",
            knownHosts = listOf("192.168.1.14"),
        )
        val duplicate = NetworkHostProfile(
            id = "dup",
            displayName = "Desktop (Wi-Fi)",
            protocol = NetworkProtocol.SMB,
            host = "192.168.1.27",
            port = 445,
            shareName = "Movies",
            knownHosts = listOf("192.168.1.27", "192.168.1.55"),
            macAddress = "AA:BB:CC:DD:EE:FF",
            deviceFingerprint = "mac:AA:BB:CC:DD:EE:FF",
        )
        services.saveProfile(primary)
        services.saveProfile(duplicate)
        services.put("primary", "", listOf(folder))
        services.put("dup", "", listOf(first))

        vm.mergeSavedProfiles("primary", "dup")

        assertEquals(1, state.savedProfiles.size)
        val merged = state.savedProfiles.single()
        assertEquals("primary", merged.id)
        assertEquals("admin", merged.username)
        assertEquals("pw", merged.password)
        assertTrue(merged.knownHosts.containsAll(listOf("192.168.1.14", "192.168.1.27", "192.168.1.55")))
        assertEquals("AA:BB:CC:DD:EE:FF", merged.macAddress)
        assertEquals("mac:AA:BB:CC:DD:EE:FF", merged.deviceFingerprint)
        assertEquals(listOf(folder), services.get("primary", "")?.entries)
        assertNull(services.get("dup", ""))
    }

    @Test fun manualMergeMovesPinnedFoldersToKeptHost() = runBlocking {
        val primary = NetworkHostProfile(
            id = "primary",
            displayName = "Desktop",
            protocol = NetworkProtocol.SMB,
            host = "192.168.1.14",
            port = 445,
            shareName = "Movies",
            knownHosts = listOf("192.168.1.14"),
        )
        val duplicate = NetworkHostProfile(
            id = "dup",
            displayName = "Desktop (Wi-Fi)",
            protocol = NetworkProtocol.SMB,
            host = "192.168.1.27",
            port = 445,
            shareName = "Movies",
            knownHosts = listOf("192.168.1.27"),
        )
        services.saveProfile(primary)
        services.saveProfile(duplicate)
        services.saveFavoriteFolder(
            FavoriteFolderBookmark(
                id = "dup:Films",
                hostId = "dup",
                hostDisplayName = "Desktop (Wi-Fi)",
                folderName = "Films",
                fullPath = "Films",
            ),
        )

        vm.mergeSavedProfiles("primary", "dup")

        val pin = services.favoriteFoldersFlow.value.single()
        assertEquals("primary:Films", pin.id)
        assertEquals("primary", pin.hostId)
        assertEquals("Desktop", pin.hostDisplayName)
        assertEquals("Films", pin.fullPath)
    }

    @Test fun aPinOnTheShareItselfFollowsWhenThatShareIsSet() = runBlocking {
        val open = NetworkHostProfile("pc", "PC", NetworkProtocol.SMB, "pc.local", port = 445)
        services.saveProfile(open)
        services.saveFavoriteFolder(
            FavoriteFolderBookmark(
                id = "pc:Media", hostId = "pc", hostDisplayName = "PC", folderName = "Media", fullPath = "Media",
            ),
        )

        vm.saveAndConnectProfile(open.copy(shareName = "Media"))

        val pin = services.favoriteFoldersFlow.value.single()
        assertEquals("pc:", pin.id)
        assertEquals("", pin.fullPath)
    }

    @Test fun toggleFavoriteHostPersistsAndUpdatesOpenTabsImmediately() = runBlocking {
        services.saveProfile(profile)
        services.put("nas", "", listOf(folder))
        vm.selectProfile(profile)
        assertFalse(state.savedProfiles.single().isFavorite)
        assertFalse(state.activeProfile!!.isFavorite)
        assertFalse(state.tabs.single().profile.isFavorite)

        vm.toggleFavoriteHost("nas")
        assertTrue(state.savedProfiles.single().isFavorite)
        assertTrue(state.activeProfile!!.isFavorite)
        assertTrue(state.tabs.single().profile.isFavorite)

        vm.toggleFavoriteHost("nas")
        assertFalse(state.savedProfiles.single().isFavorite)
        assertFalse(state.activeProfile!!.isFavorite)
        assertFalse(state.tabs.single().profile.isFavorite)
    }

    @Test fun toggleFavoriteHostRevertsOpenTabIfStoreThrows() = runBlocking {
        services.saveProfile(profile)
        services.put("nas", "", listOf(folder))
        vm.selectProfile(profile)
        services.failFavoriteOps = IllegalStateException("Disk full")

        vm.toggleFavoriteHost("nas")
        assertFalse(state.tabs.single().profile.isFavorite)
        assertFalse(state.activeProfile!!.isFavorite)
        assertTrue(state.errorMessage.orEmpty().contains("Disk full"))
    }

    @Test fun pinCurrentFolderAsFavoriteTogglesBookmarkAndActiveState() = runBlocking {
        services.saveProfile(profile)
        services.put("nas", "", listOf(folder))
        services.put("nas", "opaque:17", listOf(first))
        vm.selectProfile(profile)

        // Root path cannot be pinned
        assertFalse(vm.isCurrentFolderFavorited())
        assertFalse(state.isActiveFolderFavorited)
        vm.pinCurrentFolderAsFavorite()
        assertTrue(state.favoriteFolders.isEmpty())

        // Open nested folder and pin
        vm.openFolder(folder)
        assertEquals("opaque:17", state.currentPath)
        assertFalse(vm.isCurrentFolderFavorited())
        assertFalse(state.isActiveFolderFavorited)

        vm.pinCurrentFolderAsFavorite()
        assertEquals(1, state.favoriteFolders.size)
        val bookmark = state.favoriteFolders.single()
        assertEquals("nas:opaque:17", bookmark.id)
        assertEquals("nas", bookmark.hostId)
        assertEquals("NAS", bookmark.hostDisplayName)
        assertEquals("Films", bookmark.folderName)
        assertEquals("opaque:17", bookmark.fullPath)
        assertTrue(vm.isCurrentFolderFavorited())
        assertTrue(state.isActiveFolderFavorited)

        // Navigating back to root clears active favorited flag while keeping bookmark
        vm.navigateUp()
        assertFalse(vm.isCurrentFolderFavorited())
        assertFalse(state.isActiveFolderFavorited)
        assertEquals(1, state.favoriteFolders.size)

        // Navigating back to folder restores active favorited flag
        vm.openFolder(folder)
        assertTrue(vm.isCurrentFolderFavorited())
        assertTrue(state.isActiveFolderFavorited)

        // Pinning again unpins it
        vm.pinCurrentFolderAsFavorite()
        assertTrue(state.favoriteFolders.isEmpty())
        assertFalse(vm.isCurrentFolderFavorited())
        assertFalse(state.isActiveFolderFavorited)
    }

    @Test fun deleteFavoriteFolderRemovesBookmarkAndClearsActiveState() = runBlocking {
        services.saveProfile(profile)
        services.put("nas", "", listOf(folder))
        services.put("nas", "opaque:17", listOf(first))
        vm.selectProfile(profile)
        vm.openFolder(folder)
        vm.pinCurrentFolderAsFavorite()
        assertTrue(state.isActiveFolderFavorited)

        vm.deleteFavoriteFolder("nas:opaque:17")
        assertTrue(state.favoriteFolders.isEmpty())
        assertFalse(state.isActiveFolderFavorited)
        assertFalse(vm.isCurrentFolderFavorited())
    }

    @Test fun openFavoriteFolderOpensHostAtBookmarkedPathUsingCacheFirst() = runBlocking {
        services.saveProfile(profile)
        services.put("nas", "", listOf(folder))
        services.put("nas", "opaque:17", listOf(first, second))
        val bookmark = FavoriteFolderBookmark(
            id = "nas:opaque:17",
            hostId = "nas",
            hostDisplayName = "NAS",
            folderName = "Films",
            fullPath = "opaque:17",
        )
        services.saveFavoriteFolder(bookmark)

        vm.openFavoriteFolder(bookmark)

        assertEquals("nas", state.activeProfile?.id)
        assertEquals("opaque:17", state.currentPath)
        assertEquals(listOf("NAS", "Films"), state.breadcrumbs)
        assertEquals(listOf(first, second), state.entries)
        assertTrue(state.isFromCache)
        assertFalse(state.isLoading)
        assertTrue(state.isActiveFolderFavorited)
        assertTrue(services.calls.isEmpty())

        // Navigating up from bookmarked folder returns to root
        vm.navigateUp()
        assertEquals("", state.currentPath)
        assertEquals(listOf(folder), state.entries)
    }

    @Test fun openFavoriteFolderReusesExistingTabAndSwitchesToBookmarkedPath() = runBlocking {
        val otherFolder = NetworkEntry("b", "Series", "opaque:99", true)
        services.saveProfile(profile)
        services.put("nas", "", listOf(folder, otherFolder))
        services.put("nas", "opaque:99", listOf(second))
        vm.selectProfile(profile)
        val initialTabId = state.activeTabId!!
        val bookmark = FavoriteFolderBookmark(
            id = "nas:opaque:99",
            hostId = "nas",
            hostDisplayName = "NAS",
            folderName = "Series",
            fullPath = "opaque:99",
        )

        vm.openFavoriteFolder(bookmark)

        assertEquals(1, state.tabs.size)
        assertEquals(initialTabId, state.activeTabId)
        assertEquals("opaque:99", state.currentPath)
        assertEquals(listOf("NAS", "Series"), state.breadcrumbs)
        assertEquals(listOf(second), state.entries)
        assertTrue(state.isFromCache)
    }

    @Test fun probeAndSwitchActiveIpReportsNoticeWithoutOpenTab() = runBlocking {
        val multiIpProfile = NetworkHostProfile(
            id = "multi",
            displayName = "Studio PC",
            protocol = NetworkProtocol.SMB,
            host = "192.168.1.14",
            port = 445,
            shareName = "Media",
            knownHosts = listOf("192.168.1.14", "192.168.1.27"),
            lastActiveHost = "192.168.1.14",
        )
        val probeServices = Services().apply {
            resolvedIp = "192.168.1.27"
            saveProfile(multiIpProfile)
        }
        val probeVm = NetworkHubViewModel(
            probeServices, probeServices, probeServices, probeServices, probeServices,
            { emptyList() }, playlist, scope, Dispatchers.Unconfined, endpointResolver = probeServices,
        )

        probeVm.probeAndSwitchActiveIp("multi")

        assertTrue(probeVm.uiState.value.tabs.isEmpty())
        assertEquals("Switched to active IP 192.168.1.27", probeVm.uiState.value.hostStatusNotices["multi"])
        assertEquals("192.168.1.27", probeVm.uiState.value.savedProfiles.single().host)

        probeVm.dismissHostStatusNotice("multi")
        assertNull(probeVm.uiState.value.hostStatusNotices["multi"])
    }

    @Test fun toggleFavoriteHostUpdatesSavedProfilesOptimisticallyAndRevertsOnError() = runBlocking {
        services.saveProfile(profile)
        services.failFavoriteOps = IllegalStateException("Disk full")

        vm.toggleFavoriteHost("nas")

        assertFalse(state.savedProfiles.single().isFavorite)
        assertTrue(state.errorMessage.orEmpty().contains("Disk full"))

        vm.dismissError()
        assertNull(state.errorMessage)
    }

    @Test fun dismissErrorClearsActiveTabErrorMessage() = runBlocking {
        services.result = Result.failure(IllegalStateException("Offline"))
        vm.selectProfile(profile)
        assertNotNull(state.errorMessage)
        assertNotNull(state.tabs.single().errorMessage)

        vm.dismissError()

        assertNull(state.errorMessage)
        assertNull(state.tabs.single().errorMessage)
    }

    @Test fun dlnaFailoverAndProbeRewriteControlUrlHost() = runBlocking {
        val dlna = NetworkHostProfile(
            id = "dlna-1",
            displayName = "TV Box",
            protocol = NetworkProtocol.DLNA,
            host = "192.168.1.14",
            port = 8200,
            controlUrl = "http://192.168.1.14:8200/ctl?id=1",
            knownHosts = listOf("192.168.1.14", "192.168.1.27"),
            lastActiveHost = "192.168.1.14",
        )
        val failoverServices = Services().apply {
            resultsByHost["192.168.1.14"] = Result.failure(IllegalStateException("Host unreachable"))
            resultsByHost["192.168.1.27"] = Result.success(listOf(first))
            resolvedIp = "192.168.1.27"
            saveProfile(dlna)
        }
        val failoverVm = NetworkHubViewModel(
            failoverServices, failoverServices, failoverServices, failoverServices, failoverServices,
            { emptyList() }, playlist, scope, Dispatchers.Unconfined, endpointResolver = failoverServices,
        )

        failoverVm.selectProfile(dlna)
        assertEquals("http://192.168.1.27:8200/ctl?id=1", failoverVm.uiState.value.activeProfile?.controlUrl)

        failoverServices.resolvedIp = "192.168.1.40"
        failoverVm.probeAndSwitchActiveIp("dlna-1")
        assertEquals("http://192.168.1.40:8200/ctl?id=1", failoverVm.uiState.value.savedProfiles.single().controlUrl)
    }

    @Test fun aPinnedPlexFolderKeepsItsRequestAddress() = runBlocking {
        val plex = NetworkHostProfile("plex-1", "Plex", NetworkProtocol.PLEX, "plex.local")
        services.saveProfile(plex)
        services.put("plex-1", "/library/sections/1/all", listOf(first))
        val bookmark = FavoriteFolderBookmark(
            id = "plex-1:/library/sections/1/all",
            hostId = "plex-1",
            hostDisplayName = "Plex",
            folderName = "Movies",
            fullPath = "/library/sections/1/all",
        )
        services.saveFavoriteFolder(bookmark)

        vm.openFavoriteFolder(bookmark)

        assertEquals("/library/sections/1/all", state.currentPath)
        assertEquals(listOf("Plex", "Movies"), state.breadcrumbs)
        assertEquals(listOf(first), state.entries)
        assertTrue(state.isActiveFolderFavorited)
    }

    @Test fun openFavoriteFolderReconstructsPathBreadcrumbsForNonDlna() = runBlocking {
        val smb = NetworkHostProfile("smb-1", "PC", NetworkProtocol.SMB, "pc.local", shareName = "Media")
        services.saveProfile(smb)
        services.put("smb-1", "Movies/2026/Action", listOf(first))
        services.put("smb-1", "Movies/2026", emptyList())
        val bookmark = FavoriteFolderBookmark(
            id = "smb-1:Movies/2026/Action",
            hostId = "smb-1",
            hostDisplayName = "PC",
            folderName = "Action",
            fullPath = "Movies/2026/Action",
        )

        vm.openFavoriteFolder(bookmark)
        assertEquals(listOf("PC", "Movies", "2026", "Action"), state.breadcrumbs)
        vm.navigateUp()
        assertEquals("Movies/2026", state.currentPath)
    }

    @Test fun closingLastTabKeepsNetworkSortAndIgnoresLibrarySort() = runBlocking {
        val settings = com.rcplayer.app.ui.library.TestSettings()
        val hub = NetworkHubViewModel(
            services, services, services, services, services,
            { emptyList() }, playlist, scope, Dispatchers.Unconfined,
            settingsStore = settings,
        )
        services.put("nas", "", listOf(first, second))
        hub.selectProfile(profile)
        val tabId = hub.uiState.value.activeTabId!!
        hub.setPresentation(BrowserPresentation(BrowserSortField.SIZE, BrowserSortOrder.DESCENDING))
        assertEquals(BrowserSortField.SIZE, settings.settingsFlow.value.networkSortField)
        assertNull(settings.settingsFlow.value.librarySortField)

        settings.setLibrarySorting(BrowserSortField.DATE_ADDED, BrowserSortOrder.ASCENDING)
        assertEquals(BrowserSortField.SIZE, hub.uiState.value.presentation.sortField)
        assertEquals(BrowserSortOrder.DESCENDING, hub.uiState.value.presentation.sortOrder)

        hub.closeTab(tabId)
        assertTrue(hub.uiState.value.tabs.isEmpty())
        assertEquals(BrowserSortField.SIZE, hub.uiState.value.presentation.sortField)
        assertEquals(BrowserSortOrder.DESCENDING, hub.uiState.value.presentation.sortOrder)

        hub.selectProfile(profile)
        assertEquals(BrowserSortField.SIZE, hub.uiState.value.presentation.sortField)
        assertEquals(BrowserSortOrder.DESCENDING, hub.uiState.value.presentation.sortOrder)
    }

    @Test fun getThumbnailSkipsRemoteItemsOnMeteredNetwork() = runBlocking {
        var calls = 0
        val thumbnails = object : ThumbnailProvider {
            override suspend fun getThumbnail(item: VideoItem): ByteArray? {
                calls++
                return byteArrayOf(1, 2, 3)
            }
            override suspend fun getScrubFrame(item: VideoItem, positionMs: Long): ByteArray? = null
            override fun clear() = Unit
        }
        val meteredVm = NetworkHubViewModel(
            services, services, services, services, services,
            { emptyList() }, playlist, scope, Dispatchers.Unconfined,
            thumbnailProvider = thumbnails,
            isMeteredNetwork = { true },
        )

        val remote = VideoItem("r", "r.mp4", "rchttp://nas/r.mp4", MediaSourceType.NETWORK)
        val local = VideoItem("l", "l.mp4", "file:///l.mp4", MediaSourceType.LOCAL)
        assertNull(meteredVm.getThumbnail(remote))
        assertEquals(0, calls)
        assertNotNull(meteredVm.getThumbnail(local))
        assertEquals(1, calls)
    }

    private class Services : NetworkProfileStore, NetworkDirectoryCache, NetworkBrowserRepository,
        NetworkDiscoveryService, LocalShareServer, HostEndpointResolver {
        override val profilesFlow = MutableStateFlow(emptyList<NetworkHostProfile>())
        override val favoriteFoldersFlow = MutableStateFlow(emptyList<FavoriteFolderBookmark>())
        var failFavoriteOps: Exception? = null
        override suspend fun saveProfile(profile: NetworkHostProfile) {
            profilesFlow.value = profilesFlow.value.filterNot { it.id == profile.id } + profile
        }
        override suspend fun deleteProfile(profileId: String) {
            profilesFlow.value = profilesFlow.value.filterNot { it.id == profileId }
            // Like the real store, a deleted host takes its pinned folders with it.
            favoriteFoldersFlow.value = favoriteFoldersFlow.value.filterNot { it.hostId == profileId }
        }
        override suspend fun toggleFavoriteHost(profileId: String) {
            failFavoriteOps?.let { throw it }
            profilesFlow.value = profilesFlow.value.map {
                if (it.id == profileId) it.copy(isFavorite = !it.isFavorite) else it
            }
        }
        override suspend fun saveFavoriteFolder(bookmark: FavoriteFolderBookmark) {
            failFavoriteOps?.let { throw it }
            favoriteFoldersFlow.value = favoriteFoldersFlow.value.filterNot { it.id == bookmark.id } + bookmark
        }
        override suspend fun deleteFavoriteFolder(bookmarkId: String) {
            failFavoriteOps?.let { throw it }
            favoriteFoldersFlow.value = favoriteFoldersFlow.value.filterNot { it.id == bookmarkId }
        }

        private val cache = mutableMapOf<Pair<String, String>, CachedDirectoryListing>()
        override suspend fun get(hostId: String, path: String) = cache[hostId to path]
        override suspend fun put(hostId: String, path: String, entries: List<NetworkEntry>) {
            cache[hostId to path] = CachedDirectoryListing(hostId, path, entries, 123L)
        }
        override suspend fun invalidateHost(hostId: String) { cache.keys.removeAll { it.first == hostId } }
        override suspend fun clear() = cache.clear()

        val calls = mutableListOf<Pair<String, String>>()
        val calledHosts = mutableListOf<String>()
        val resultsByHost = mutableMapOf<String, Result<List<NetworkEntry>>>()
        var resolvedIp: String? = null
        var pending: CompletableDeferred<List<NetworkEntry>>? = null
        var result = Result.success(emptyList<NetworkEntry>())
        override suspend fun testConnection(profile: NetworkHostProfile) = error("No preflight")
        override suspend fun listDirectory(profile: NetworkHostProfile, path: String): Result<List<NetworkEntry>> {
            calls += profile.id to path
            calledHosts += profile.host
            return resultsByHost[profile.host] ?: pending?.let { Result.success(it.await()) } ?: result
        }
        override fun toVideoItem(profile: NetworkHostProfile, entry: NetworkEntry) =
            VideoItem(entry.id, entry.name, entry.fullPath, MediaSourceType.NETWORK)

        override suspend fun resolveActiveEndpoint(profile: NetworkHostProfile, timeoutMs: Int): String? = resolvedIp
        override fun findMatchingProfile(
            discovered: DiscoveredHost,
            savedProfiles: List<NetworkHostProfile>,
        ): NetworkHostProfile? = savedProfiles.firstOrNull { candidate ->
            candidate.protocol == discovered.protocol && (
                (!discovered.deviceFingerprint.isNullOrBlank() &&
                    candidate.deviceFingerprint.equals(discovered.deviceFingerprint, ignoreCase = true)) ||
                (!discovered.macAddress.isNullOrBlank() &&
                    candidate.macAddress.equals(discovered.macAddress, ignoreCase = true))
            )
        }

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
