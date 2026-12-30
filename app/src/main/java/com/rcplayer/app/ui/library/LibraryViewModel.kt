package com.rcplayer.app.ui.library

import android.net.Uri
import com.rcplayer.app.core.contracts.*
import com.rcplayer.app.core.model.SmbShareConfig
import com.rcplayer.app.core.model.VideoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class LibraryUiState(
    val localVideos: List<VideoItem> = emptyList(),
    val totalLocalVideoCount: Int = 0,
    val recentVideos: List<VideoItem> = emptyList(),
    val continueWatching: VideoItem? = null,
    val savedShares: List<SmbShareConfig> = emptyList(),
    val searchQuery: String = "",
    val sortByName: Boolean = false,
    val thumbnails: Map<String, ByteArray?> = emptyMap(),
    val isRefreshing: Boolean = false,
)

class LibraryViewModel(
    private val mediaLibraryRepository: MediaLibraryRepository,
    private val settingsStore: SettingsStore,
    private val playlistController: PlaylistController,
    private val thumbnailProvider: ThumbnailProvider,
    private val scope: CoroutineScope,
) {
    private val state = MutableStateFlow(LibraryUiState())
    val uiState = state.asStateFlow()

    private var videos = emptyList<VideoItem>()
    val localVideoCount get() = videos.size
    private val pending = mutableSetOf<String>()

    init {
        scope.launch {
            settingsStore.savedSharesFlow.collect { shares -> state.update { it.copy(savedShares = shares) } }
        }
        scope.launch {
            combine(
                mediaLibraryRepository.localVideosFlow,
                mediaLibraryRepository.recentVideosFlow,
                settingsStore.resumePositionsFlow,
            ) { local, recent, positions ->
                fun VideoItem.withPosition() = positions[id]?.let { copy(lastPositionMs = it) } ?: this
                local.map { it.withPosition() } to recent.map { it.withPosition() }
                    .sortedByDescending { it.lastPlayedEpochMs }
            }.collect { (local, recent) ->
                videos = local
                val resume = recent.firstOrNull {
                    it.lastPositionMs > 0 && (it.durationMs <= 0 || it.lastPositionMs < it.durationMs)
                }
                state.update { it.copy(recentVideos = recent, continueWatching = resume).filtered() }
            }
        }
    }

    private fun LibraryUiState.filtered(): LibraryUiState {
        val matches = videos.filter { it.title.contains(searchQuery.trim(), ignoreCase = true) }
        return copy(
            localVideos = if (sortByName) matches.sortedBy { it.title.lowercase() } else matches,
            totalLocalVideoCount = videos.size,
        )
    }

    fun refresh() {
        if (state.value.isRefreshing) return
        state.update { it.copy(isRefreshing = true) }
        scope.launch {
            try {
                mediaLibraryRepository.refreshLocalVideos()
            } finally {
                state.update { it.copy(isRefreshing = false) }
            }
        }
    }

    fun onPickLocalUris(uris: List<Uri>) {
        if (uris.isNotEmpty()) scope.launch { mediaLibraryRepository.importLocalUris(uris) }
    }

    fun onSearchQueryChange(query: String) {
        state.update { it.copy(searchQuery = query).filtered() }
    }

    fun toggleSort() {
        state.update { it.copy(sortByName = !it.sortByName).filtered() }
    }

    fun playVideo(item: VideoItem, allVideos: List<VideoItem>) {
        val index = allVideos.indexOfFirst { it.id == item.id }
        if (index < 0) playlistController.setQueue(listOf(item))
        else playlistController.setQueue(allVideos.toMutableList().apply { set(index, item) }, index)
    }

    fun enqueueVideo(item: VideoItem) = playlistController.enqueue(item)

    fun requestThumbnail(item: VideoItem) {
        if (item.id in state.value.thumbnails || !pending.add(item.id)) return
        scope.launch {
            try {
                val bytes = try {
                    thumbnailProvider.getThumbnail(item)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // A missing preview should leave the video playable.
                    null
                }
                state.update {
                    val cache = LinkedHashMap(it.thumbnails)
                    cache[item.id] = bytes
                    if (cache.size > 48) cache.remove(cache.keys.first())
                    it.copy(thumbnails = cache)
                }
            } finally {
                pending.remove(item.id)
            }
        }
    }
}
