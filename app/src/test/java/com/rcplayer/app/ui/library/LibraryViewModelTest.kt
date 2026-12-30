package com.rcplayer.app.ui.library

import android.net.Uri
import com.rcplayer.app.core.contracts.*
import com.rcplayer.app.core.model.*
import kotlinx.coroutines.flow.MutableStateFlow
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

    @Test fun refreshSortAndSearchPreserveOriginalOrder() = runTest {
        val vm = LibraryViewModel(library, settings, playlist, thumbnails, backgroundScope)
        vm.refresh()
        testScheduler.runCurrent()
        assertEquals(listOf(first, second), vm.uiState.value.localVideos)
        vm.toggleSort()
        assertEquals(listOf(second, first), vm.uiState.value.localVideos)
        vm.onSearchQueryChange("oO")
        assertEquals(listOf(first), vm.uiState.value.localVideos)
        vm.onSearchQueryChange("")
        vm.toggleSort()
        assertEquals(listOf(first, second), vm.uiState.value.localVideos)
    }

    @Test fun resumeSkipsCompletedAndTracksStoredPosition() = runTest {
        library.recentVideosFlow.value = listOf(
            second.copy(lastPlayedEpochMs = 3, lastPositionMs = 10000),
            first.copy(lastPlayedEpochMs = 2, lastPositionMs = 2000),
        )
        val vm = LibraryViewModel(library, settings, playlist, thumbnails, backgroundScope)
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
        val vm = LibraryViewModel(library, settings, playlist, thumbnails, backgroundScope)
        vm.playVideo(second.copy(lastPositionMs = 300), listOf(first, second))
        assertEquals(1, playlist.queueFlow.value.currentIndex)
        vm.enqueueVideo(first)
        assertEquals(listOf("1", "2", "1"), playlist.queueFlow.value.items.map { it.id })
    }

    @Test fun unreadableThumbnailLeavesFallbackAndOtherVideosAvailable() = runTest {
        val vm = LibraryViewModel(library, settings, playlist, thumbnails, backgroundScope)
        vm.requestThumbnail(second)
        vm.requestThumbnail(first)
        testScheduler.runCurrent()
        assertTrue(second.id in vm.uiState.value.thumbnails)
        assertNull(vm.uiState.value.thumbnails[second.id])
        assertArrayEquals(byteArrayOf(42), vm.uiState.value.thumbnails[first.id])
    }

    @Test fun simultaneousThumbnailRequestsShareWork() = runTest {
        val vm = LibraryViewModel(library, settings, playlist, thumbnails, backgroundScope)
        repeat(2) { vm.requestThumbnail(first) }
        testScheduler.runCurrent()
        assertArrayEquals(byteArrayOf(42), vm.uiState.value.thumbnails["1"])
        assertEquals(1, thumbnails.requests)
    }
}
