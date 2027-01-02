@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.rcplayer.app.ui.library

import android.net.Uri
import com.rcplayer.app.core.contracts.*
import com.rcplayer.app.core.model.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

internal class TestSettings : SettingsStore {
    override val settingsFlow = MutableStateFlow(PlayerSettings())
    override val savedSharesFlow = MutableStateFlow(emptyList<SmbShareConfig>())
    override val resumePositionsFlow = MutableStateFlow(emptyMap<String, Long>())
    override suspend fun saveSmbShare(config: SmbShareConfig) {
        savedSharesFlow.value = savedSharesFlow.value.filterNot { it.id == config.id } + config
    }
    override suspend fun deleteSmbShare(shareId: String) {
        savedSharesFlow.value = savedSharesFlow.value.filterNot { it.id == shareId }
    }
    override suspend fun saveResumePosition(videoId: String, positionMs: Long) {
        resumePositionsFlow.value += videoId to positionMs
    }
    override suspend fun getResumePosition(videoId: String) = resumePositionsFlow.value[videoId] ?: 0L
    override suspend fun setTheme(themeId: RcThemeId) = error("unused")
    override suspend fun setUiStyle(uiStyle: RcUiStyle) = error("unused")
    override suspend fun setOrientationPreference(preference: OrientationPreference) = error("unused")
    override suspend fun setDefaultHdrPreference(preference: HdrModePreference) = error("unused")
    override suspend fun setSdrAlwaysOn(enabled: Boolean) = error("unused")
    override suspend fun setAiAlwaysOn(enabled: Boolean) = error("unused")
    override suspend fun setSmbPrefetchEnabled(enabled: Boolean) = error("unused")
    override suspend fun setScrubPreviewEnabled(enabled: Boolean) = error("unused")
    override suspend fun setActiveAiModelId(modelId: String?) = error("unused")
    override suspend fun setAiStrengthPercent(percent: Int) = error("unused")
    override suspend fun setHomeFolderViewEnabled(enabled: Boolean) {
        settingsFlow.value = settingsFlow.value.copy(homeFolderViewEnabled = enabled)
    }
    override suspend fun setBrowserSorting(field: BrowserSortField, order: BrowserSortOrder) {
        settingsFlow.value = settingsFlow.value.copy(browserSortField = field, browserSortOrder = order)
    }
    override suspend fun setLibrarySorting(field: BrowserSortField, order: BrowserSortOrder) {
        settingsFlow.value = settingsFlow.value.copy(librarySortField = field, librarySortOrder = order)
    }
    override suspend fun setNetworkSorting(field: BrowserSortField, order: BrowserSortOrder) {
        settingsFlow.value = settingsFlow.value.copy(networkSortField = field, networkSortOrder = order)
    }
}

internal class TestPlaylist : PlaylistController {
    override val queueFlow = MutableStateFlow(PlaybackQueue())
    override fun setQueue(items: List<VideoItem>, startIndex: Int) {
        queueFlow.value = PlaybackQueue(items, startIndex)
    }
    override fun enqueue(item: VideoItem) {
        queueFlow.value = queueFlow.value.copy(items = queueFlow.value.items + item)
    }
    override fun removeAt(index: Int) = error("unused")
    override fun next() = error("unused")
    override fun previous() = error("unused")
    override fun selectIndex(index: Int) = error("unused")
    override fun markItemFailed(itemId: String, reason: String) = error("unused")
    override fun clearItemFailed(itemId: String) = error("unused")
    override fun peekNext() = queueFlow.value.nextItem
}

class LibraryViewModelTest {
    private val first = VideoItem("1", "Zoom", "file:///1", MediaSourceType.LOCAL, 10000)
    private val second = first.copy(id = "2", title = "Arc", uri = "file:///2")
    private val settings = TestSettings()
    private val playlist = TestPlaylist()
    private val library = object : MediaLibraryRepository {
        override val localVideosFlow = MutableStateFlow(emptyList<VideoItem>())
        override val recentVideosFlow = MutableStateFlow(emptyList<VideoItem>())
        override suspend fun refreshLocalVideos() {
            localVideosFlow.value = listOf(first, second)
        }
        override suspend fun importLocalUris(uris: List<Uri>) = error("unused")
        override suspend fun recordPlayback(item: VideoItem, positionMs: Long) = error("unused")
    }
    private val thumbnails = object : ThumbnailProvider {
        var requests = 0
        override suspend fun getThumbnail(item: VideoItem): ByteArray {
            requests++
            if (item.id == "2") throw java.io.IOException("Unreadable file")
            return byteArrayOf(42)
        }
        override suspend fun getScrubFrame(item: VideoItem, positionMs: Long) = error("unused")
        override fun clear() = Unit
    }

    private fun TestScope.libraryVm() = LibraryViewModel(
        library, settings, playlist, thumbnails, backgroundScope, StandardTestDispatcher(testScheduler),
    )

    @Test fun configuredSortAndSearchPreserveOriginalOrderForDateTies() = runTest {
        val vm = libraryVm()
        vm.refresh()
        testScheduler.runCurrent()
        assertEquals(listOf(first, second), vm.uiState.value.localVideos)
        vm.setPresentation(vm.uiState.value.presentation.copy(sortField = BrowserSortField.NAME, sortOrder = BrowserSortOrder.ASCENDING))
        runCurrent()
        assertEquals(BrowserSortField.NAME, settings.settingsFlow.value.librarySortField)
        assertEquals(BrowserSortOrder.ASCENDING, settings.settingsFlow.value.librarySortOrder)
        assertNull(settings.settingsFlow.value.networkSortField)
        assertEquals(listOf(second, first), vm.uiState.value.localVideos)
        vm.onSearchQueryChange("oO")
        advanceTimeBy(150)
        runCurrent()
        assertEquals(listOf(first), vm.uiState.value.localVideos)
        vm.onSearchQueryChange("")
        runCurrent()
        vm.setPresentation(vm.uiState.value.presentation.copy(sortField = BrowserSortField.DATE_ADDED, sortOrder = BrowserSortOrder.DESCENDING))
        runCurrent()
        assertEquals(listOf(first, second), vm.uiState.value.localVideos)
    }

    @Test fun resumeSkipsCompletedAndTracksStoredPosition() = runTest {
        library.recentVideosFlow.value = listOf(
            second.copy(lastPlayedEpochMs = 3, lastPositionMs = 10000),
            first.copy(lastPlayedEpochMs = 2, lastPositionMs = 2000),
        )
        val vm = libraryVm()
        testScheduler.runCurrent()
        assertEquals("1", vm.uiState.value.continueWatching?.id)
        settings.saveResumePosition("1", 5000)
        testScheduler.runCurrent()
        assertEquals(5000L, vm.uiState.value.continueWatching?.lastPositionMs)
        settings.saveResumePosition("1", 0)
        testScheduler.runCurrent()
        assertNull(vm.uiState.value.continueWatching)
    }

    @Test fun playSelectsByIdAndEnqueueAppends() = runTest {
        val vm = libraryVm()
        vm.playVideo(second.copy(lastPositionMs = 300), listOf(first, second))
        assertEquals(1, playlist.queueFlow.value.currentIndex)
        vm.enqueueVideo(first)
        assertEquals(listOf("1", "2", "1"), playlist.queueFlow.value.items.map { it.id })
    }

    @Test fun unreadableThumbnailLeavesFallbackAndOtherVideosAvailable() = runTest {
        val vm = libraryVm()
        vm.requestThumbnail(second)
        vm.requestThumbnail(first)
        testScheduler.runCurrent()
        assertTrue(second.id in vm.uiState.value.thumbnails)
        assertNull(vm.uiState.value.thumbnails[second.id])
        assertArrayEquals(byteArrayOf(42), vm.uiState.value.thumbnails[first.id])
    }

    @Test fun simultaneousThumbnailRequestsShareWork() = runTest {
        val vm = libraryVm()
        repeat(2) { vm.requestThumbnail(first) }
        testScheduler.runCurrent()
        assertArrayEquals(byteArrayOf(42), vm.uiState.value.thumbnails["1"])
        assertEquals(1, thumbnails.requests)
    }

    @Test fun refreshShowsPermissionFailureAndStopsLoading() = runTest {
        val deniedLibrary = object : MediaLibraryRepository by library {
            override suspend fun refreshLocalVideos() = throw SecurityException("permission denied")
        }
        val vm = LibraryViewModel(
            deniedLibrary, settings, playlist, thumbnails, backgroundScope, StandardTestDispatcher(testScheduler),
        )

        vm.refresh()
        testScheduler.runCurrent()

        assertFalse(vm.uiState.value.isRefreshing)
        assertTrue(vm.uiState.value.refreshErrorMessage.orEmpty().contains("Video access is blocked"))
        assertTrue(vm.uiState.value.refreshAccessDenied)
    }

    @Test fun folderGroupingTracksCountsAndWatchedStatusLive() = runTest {
        val animeEp1 = first.copy(id = "a1", title = "Show.S01E01.mkv", folderPath = "/storage/Anime/")
        val animeEp2 = first.copy(id = "a2", title = "Show.S01E02.mkv", folderPath = "/storage/Anime")
        val movie = first.copy(id = "m1", title = "Movie.mkv", folderPath = "/storage/Movies")
        val unfiled = first.copy(id = "u1", title = "Clip.mkv", folderPath = null)
        library.localVideosFlow.value = listOf(animeEp1, animeEp2, movie, unfiled)
        settings.saveResumePosition("a1", 9_000L)
        settings.saveResumePosition("a2", 4_000L)

        val vm = libraryVm()
        testScheduler.runCurrent()

        val folders = vm.uiState.value.folders
        assertEquals(listOf("Anime", "Movies", "Root"), folders.map { it.displayName })
        val animeFolder = folders.first { it.displayName == "Anime" }
        assertEquals(2, animeFolder.videoCount)
        assertEquals(1, animeFolder.watchedCount)
        assertEquals(9_000L, vm.uiState.value.resumePositions["a1"])

        settings.saveResumePosition("a2", 9_500L)
        testScheduler.runCurrent()
        assertEquals(2, vm.uiState.value.folders.first { it.displayName == "Anime" }.watchedCount)
    }

    @Test fun foldersSortByLatestModifiedVideo() = runTest {
        library.localVideosFlow.value = listOf(
            first.copy(folderPath = "A", dateModifiedEpochMs = 100L),
            second.copy(folderPath = "B", dateModifiedEpochMs = 200L),
        )
        val vm = libraryVm()
        testScheduler.runCurrent()

        vm.setPresentation(vm.uiState.value.presentation.copy(
            sortField = BrowserSortField.DATE_MODIFIED,
            sortOrder = BrowserSortOrder.DESCENDING,
        ))
        testScheduler.runCurrent()

        assertEquals(listOf("B", "A"), vm.uiState.value.folders.map { it.displayName })
    }

    @Test fun toggleFolderViewPersistsAndOpenCloseFolderFilterVideos() = runTest {
        val animeEp1 = first.copy(id = "a1", title = "Show.S01E01.mkv", folderPath = "/storage/Anime")
        val movie = first.copy(id = "m1", title = "Movie.mkv", folderPath = "/storage/Movies")
        library.localVideosFlow.value = listOf(animeEp1, movie)

        val vm = libraryVm()
        testScheduler.runCurrent()
        assertFalse(vm.uiState.value.folderViewEnabled)

        vm.toggleFolderView()
        testScheduler.runCurrent()
        assertTrue(vm.uiState.value.folderViewEnabled)
        assertTrue(settings.settingsFlow.value.homeFolderViewEnabled)

        vm.openFolder("/storage/Anime")
        testScheduler.runCurrent()
        assertEquals("/storage/Anime", vm.uiState.value.selectedFolder)
        assertEquals(listOf("a1"), vm.uiState.value.localVideos.map { it.id })

        vm.closeFolder()
        testScheduler.runCurrent()
        assertNull(vm.uiState.value.selectedFolder)
        assertEquals(listOf("a1", "m1"), vm.uiState.value.localVideos.map { it.id })

        vm.openFolder("/storage/Movies")
        vm.toggleFolderView()
        testScheduler.runCurrent()
        assertFalse(vm.uiState.value.folderViewEnabled)
        assertFalse(settings.settingsFlow.value.homeFolderViewEnabled)
        assertNull(vm.uiState.value.selectedFolder)
    }

    @Test fun networkSortChangeDoesNotChangeLibrarySort() = runTest {
        val vm = libraryVm()
        vm.refresh()
        runCurrent()
        vm.setPresentation(vm.uiState.value.presentation.copy(
            sortField = BrowserSortField.DURATION,
            sortOrder = BrowserSortOrder.DESCENDING,
        ))
        runCurrent()

        settings.setNetworkSorting(BrowserSortField.SIZE, BrowserSortOrder.ASCENDING)
        runCurrent()

        assertEquals(BrowserSortField.DURATION, vm.uiState.value.presentation.sortField)
        assertEquals(BrowserSortOrder.DESCENDING, vm.uiState.value.presentation.sortOrder)
    }

    @Test fun playVideoOrdersEpisodesSequentiallyForAutoNext() = runTest {
        val ep10 = first.copy(id = "10", title = "Show.S01E10.mkv")
        val ep2 = first.copy(id = "2", title = "Show.S01E02.mkv")
        val ep1 = first.copy(id = "1", title = "Show.S01E01.mkv")
        val vm = libraryVm()

        vm.playVideo(ep1, listOf(ep10, ep2, ep1))

        assertEquals(listOf("1", "2", "10"), playlist.queueFlow.value.items.map { it.id })
        assertEquals(0, playlist.queueFlow.value.currentIndex)
        assertEquals("2", playlist.peekNext()?.id)
    }

    @Test fun playVideoAndResumeKeepPlaylistStrictlyInsideVideoFolder() = runTest {
        val anime1 = first.copy(id = "a1", title = "Ep1.mkv", folderPath = "/storage/Movies/Anime/")
        val anime2 = first.copy(id = "a2", title = "Ep2.mkv", folderPath = "/storage/Movies/Anime")
        val download1 = first.copy(id = "d1", title = "Clip.mp4", folderPath = "/storage/Download")
        val dcim1 = first.copy(id = "c1", title = "Cam.mp4", folderPath = "/storage/DCIM/Camera")
        library.localVideosFlow.value = listOf(anime1, download1, anime2, dcim1)
        val vm = libraryVm()
        testScheduler.runCurrent()

        // Playing from All Videos (mixed folders) must only include the Anime folder.
        vm.playVideo(anime1, vm.uiState.value.localVideos)
        assertEquals(listOf("a1", "a2"), playlist.queueFlow.value.items.map { it.id })
        assertEquals(0, playlist.queueFlow.value.currentIndex)

        // Playing a single search hit still pulls all siblings from that same folder only.
        vm.playVideo(anime2, listOf(anime2))
        assertEquals(listOf("a1", "a2"), playlist.queueFlow.value.items.map { it.id })
        assertEquals(1, playlist.queueFlow.value.currentIndex)

        // Resuming from Continue Watching stays strictly in the Download folder.
        vm.resumeVideo(download1.copy(lastPositionMs = 3_000L))
        assertEquals(listOf("d1"), playlist.queueFlow.value.items.map { it.id })
        assertEquals(0, playlist.queueFlow.value.currentIndex)
    }
}
