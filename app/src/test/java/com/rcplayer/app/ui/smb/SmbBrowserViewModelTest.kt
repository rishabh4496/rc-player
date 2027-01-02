package com.rcplayer.app.ui.smb

import com.rcplayer.app.core.contracts.SmbRepository
import com.rcplayer.app.core.model.*
import com.rcplayer.app.ui.library.TestPlaylist
import com.rcplayer.app.ui.library.TestSettings
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class SmbBrowserViewModelTest {
    private val share = SmbShareConfig("s", "NAS", "server", "media")
    private val folder = SmbEntry("Movies", "Movies", true)
    private val subfolder = SmbEntry("HD", "Movies/HD", true)
    private val files = listOf("One.mkv", "Two.mp4", "Three.MOV").map { SmbEntry(it, it, false) }
    private val settings = TestSettings()
    private val playlist = TestPlaylist()
    private val repository = object : SmbRepository {
        var failure: SmbError? = null
        override suspend fun testConnection(config: SmbShareConfig): Result<Unit> =
            failure?.let { Result.failure(SmbOperationException(it)) } ?: Result.success(Unit)
        override suspend fun listDirectory(config: SmbShareConfig, relativePath: String) =
            Result.success(when (relativePath) {
                "" -> listOf(folder) + files
                "Movies" -> listOf(subfolder)
                else -> emptyList()
            })
        override fun buildSmbUri(shareId: String, relativePath: String) = "smb://$shareId/$relativePath"
        override fun toVideoItem(config: SmbShareConfig, entry: SmbEntry) =
            VideoItem(entry.fullPath, entry.name, buildSmbUri(config.id, entry.fullPath), MediaSourceType.SMB)
    }

    private fun TestScope.browser() = SmbBrowserViewModel(repository, settings, playlist, backgroundScope)

    @Test fun saveBrowseAndDeleteActiveShare() = runTest {
        val vm = browser()
        vm.saveAndConnectShare(share)
        testScheduler.runCurrent()
        assertTrue(vm.uiState.value.isConnected)
        assertEquals(listOf(share), vm.uiState.value.savedShares)
        vm.openFolder(folder)
        testScheduler.runCurrent()
        assertEquals(listOf(subfolder), vm.uiState.value.entries)
        vm.openFolder(subfolder)
        testScheduler.runCurrent()
        assertEquals(listOf("NAS", "Movies", "HD"), vm.uiState.value.breadcrumbs)
        vm.navigateUp()
        testScheduler.runCurrent()
        assertEquals("Movies", vm.uiState.value.currentPath)
        vm.navigateToBreadcrumb(0)
        testScheduler.runCurrent()
        assertEquals("", vm.uiState.value.currentPath)
        vm.deleteShare(share.id)
        testScheduler.runCurrent()
        assertNull(vm.uiState.value.activeShare)
        assertTrue(vm.uiState.value.savedShares.isEmpty())
        assertTrue(vm.uiState.value.entries.isEmpty())
    }

    @Test fun queueFollowsOnScreenSortAndIgnoresSearch() = runTest {
        val vm = browser()
        vm.selectShare(share)
        testScheduler.runCurrent()
        vm.setPresentation(BrowserPresentation(BrowserSortField.NAME, BrowserSortOrder.DESCENDING))
        vm.updateSearchQuery("two")
        vm.playFile(files[1])
        assertEquals(listOf("Two.mp4", "Three.MOV", "One.mkv"), playlist.queueFlow.value.items.map { it.title })
        assertEquals(0, playlist.queueFlow.value.currentIndex)
    }

    @Test fun onlySupportedVideoEntriesProducePreviewItems() = runTest {
        val vm = browser()
        assertNotNull(vm.previewItem(share, files.first()))
        assertNull(vm.previewItem(share, SmbEntry("poster.jpg", "poster.jpg", false)))
        assertNull(vm.previewItem(null, files.first()))
    }

    @Test fun searchDoesNotRemoveNextVideoFromQueue() = runTest {
        val vm = browser()
        vm.selectShare(share)
        testScheduler.runCurrent()
        vm.updateSearchQuery("THREE")
        assertEquals(listOf(files[2]), vm.uiState.value.entries)
        vm.playFile(files[2])
        assertEquals(listOf("One.mkv", "Three.MOV", "Two.mp4"), playlist.queueFlow.value.items.map { it.title })
        assertEquals(1, playlist.queueFlow.value.currentIndex)
        assertEquals("Two.mp4", playlist.peekNext()?.title)
        vm.enqueueFile(files[1])
        testScheduler.runCurrent()
        assertEquals(4, vm.uiState.value.queueCount)
    }

    @Test fun authenticationFailureCanRetry() = checkRetry(SmbError.AuthFailed, "password")
    @Test fun unreachableHostCanRetry() = checkRetry(SmbError.HostUnreachable, "IP")

    @Test fun retryPreservesSearchQuery() = runTest {
        val vm = browser()
        vm.selectShare(share)
        testScheduler.runCurrent()
        vm.updateSearchQuery("Two")
        repository.failure = SmbError.HostUnreachable
        vm.retry()
        testScheduler.runCurrent()
        assertEquals("Two", vm.uiState.value.searchQuery)
        repository.failure = null
        vm.retry()
        testScheduler.runCurrent()
        assertEquals("Two", vm.uiState.value.searchQuery)
        assertEquals(listOf(files[1]), vm.uiState.value.entries)
    }

    @Test fun getThumbnailSkipsSmbItemsOnMeteredNetwork() = runTest {
        var calls = 0
        val thumbnails = object : com.rcplayer.app.core.contracts.ThumbnailProvider {
            override suspend fun getThumbnail(item: VideoItem): ByteArray? {
                calls++
                return byteArrayOf(1)
            }
            override suspend fun getScrubFrame(item: VideoItem, positionMs: Long): ByteArray? = null
            override fun clear() = Unit
        }
        val vm = SmbBrowserViewModel(repository, settings, playlist, backgroundScope, thumbnails) { true }
        val smbItem = VideoItem("s", "a.mp4", "smb://s/a.mp4", MediaSourceType.SMB)
        assertNull(vm.getThumbnail(smbItem))
        assertEquals(0, calls)
    }

    private fun checkRetry(error: SmbError, advice: String) = runTest {
        val vm = browser()
        repository.failure = error
        vm.selectShare(share)
        testScheduler.runCurrent()
        assertTrue(vm.uiState.value.errorMessage.orEmpty().contains(advice))
        assertFalse(vm.uiState.value.isConnected)
        repository.failure = null
        vm.retry()
        testScheduler.runCurrent()
        assertNull(vm.uiState.value.errorMessage)
        assertTrue(vm.uiState.value.isConnected)
        assertEquals(listOf(folder) + files, vm.uiState.value.entries)
    }
}
