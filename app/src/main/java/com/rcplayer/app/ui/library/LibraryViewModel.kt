package com.rcplayer.app.ui.library

import android.net.Uri
import com.rcplayer.app.core.contracts.*
import com.rcplayer.app.core.model.SmbShareConfig
import com.rcplayer.app.core.model.VideoItem
import com.rcplayer.app.data.library.EpisodeOrdering
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class LocalFolderSummary(
    val path: String,
    val displayName: String,
    val videoCount: Int,
    val watchedCount: Int,
)

data class LibraryUiState(
    val localVideos: List<VideoItem> = emptyList(),
    val totalLocalVideoCount: Int = 0,
    val recentVideos: List<VideoItem> = emptyList(),
    val continueWatching: VideoItem? = null,
    val savedShares: List<SmbShareConfig> = emptyList(),
    val searchQuery: String = "",
    val sortByName: Boolean = false,
    val folderViewEnabled: Boolean = false,
    val selectedFolder: String? = null,
    val folders: List<LocalFolderSummary> = emptyList(),
    val resumePositions: Map<String, Long> = emptyMap(),
    val thumbnails: Map<String, ByteArray?> = emptyMap(),
    val isRefreshing: Boolean = false,
)

@OptIn(FlowPreview::class)
class LibraryViewModel(
    private val mediaLibraryRepository: MediaLibraryRepository,
    private val settingsStore: SettingsStore,
    private val playlistController: PlaylistController,
    private val thumbnailProvider: ThumbnailProvider,
    private val scope: CoroutineScope,
    private val computationDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private data class FilterOptions(
        val sortByName: Boolean = false,
        val folderViewEnabled: Boolean = false,
        val selectedFolder: String? = null,
    )

    private val state = MutableStateFlow(LibraryUiState())
    val uiState = state.asStateFlow()

    private val allVideos = MutableStateFlow(emptyList<VideoItem>())
    private val filterOptions = MutableStateFlow(FilterOptions())
    private val searchQuery = MutableStateFlow("")
    private val filteredSearchQuery = MutableStateFlow("")
    val localVideoCount get() = allVideos.value.size
    private val pending = mutableSetOf<String>()

    init {
        scope.launch {
            settingsStore.savedSharesFlow.collect { shares -> state.update { it.copy(savedShares = shares) } }
        }
        scope.launch {
            settingsStore.settingsFlow
                .map { it.homeFolderViewEnabled }
                .distinctUntilChanged()
                .collect { enabled ->
                    state.update {
                        it.copy(
                            folderViewEnabled = enabled,
                            selectedFolder = if (enabled) it.selectedFolder else null,
                        )
                    }
                    filterOptions.update {
                        it.copy(folderViewEnabled = enabled, selectedFolder = if (enabled) it.selectedFolder else null)
                    }
                }
        }
        scope.launch {
            combine(
                mediaLibraryRepository.localVideosFlow,
                mediaLibraryRepository.recentVideosFlow,
                settingsStore.resumePositionsFlow,
            ) { local, recent, positions ->
                fun VideoItem.withPosition() = positions[id]?.let { copy(lastPositionMs = it) } ?: this
                Triple(
                    local.map { it.withPosition() },
                    recent.map { it.withPosition() }.sortedByDescending { it.lastPlayedEpochMs },
                    positions,
                )
            }.flowOn(computationDispatcher).collect { (local, recent, positions) ->
                allVideos.value = local
                val resume = recent.firstOrNull {
                    it.lastPositionMs > 0 && (it.durationMs <= 0 || it.lastPositionMs < it.durationMs)
                }
                state.update {
                    it.copy(
                        recentVideos = recent,
                        continueWatching = resume,
                        resumePositions = positions,
                    )
                }
            }
        }
        scope.launch {
            searchQuery.drop(1).debounce(150).collect { filteredSearchQuery.value = it }
        }
        scope.launch {
            combine(allVideos, filterOptions, filteredSearchQuery) { videos, options, rawQuery ->
                deriveLibraryLists(videos, options, rawQuery)
            }.flowOn(computationDispatcher).collect { derived ->
                state.update {
                    it.copy(
                        localVideos = derived.localVideos,
                        totalLocalVideoCount = derived.totalLocalVideoCount,
                        folders = derived.folders,
                    )
                }
            }
        }
    }

    private data class DerivedLists(
        val localVideos: List<VideoItem>,
        val totalLocalVideoCount: Int,
        val folders: List<LocalFolderSummary>,
    )

    private fun deriveLibraryLists(videos: List<VideoItem>, options: FilterOptions, rawQuery: String): DerivedLists {
        val folderSummaries = videos
            .groupBy { normalizeFolderPath(it.folderPath) }
            .map { (path, items) ->
                LocalFolderSummary(
                    path = path,
                    displayName = folderDisplayName(path),
                    videoCount = items.size,
                    watchedCount = items.count { EpisodeOrdering.isWatched(it) },
                )
            }
            .sortedBy { it.displayName.lowercase() }
        val query = rawQuery.trim()
        val activeFolder = options.selectedFolder?.takeIf { options.folderViewEnabled && query.isEmpty() }
        val folderScoped = if (activeFolder != null) {
            videos.filter { normalizeFolderPath(it.folderPath) == activeFolder }
        } else {
            videos
        }
        val matches = folderScoped.filter { it.title.contains(query, ignoreCase = true) }
        return DerivedLists(
            localVideos = if (options.sortByName) matches.sortedBy { it.title.lowercase() } else matches,
            totalLocalVideoCount = videos.size,
            folders = folderSummaries,
        )
    }

    private fun normalizeFolderPath(raw: String?): String =
        raw?.trimEnd('/', '\\')?.takeIf { it.isNotBlank() }.orEmpty()

    private fun folderDisplayName(normalizedPath: String): String =
        normalizedPath.substringAfterLast('/').substringAfterLast('\\').ifBlank { "Root" }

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
        state.update { it.copy(searchQuery = query) }
        searchQuery.value = query
        if (query.isBlank()) filteredSearchQuery.value = query
    }

    fun toggleSort() {
        val next = !state.value.sortByName
        state.update { it.copy(sortByName = next) }
        filterOptions.update { it.copy(sortByName = next) }
    }

    fun toggleFolderView() {
        val next = !state.value.folderViewEnabled
        state.update {
            it.copy(
                folderViewEnabled = next,
                selectedFolder = if (next) it.selectedFolder else null,
            )
        }
        filterOptions.update { it.copy(folderViewEnabled = next, selectedFolder = if (next) it.selectedFolder else null) }
        scope.launch { settingsStore.setHomeFolderViewEnabled(next) }
    }

    fun openFolder(path: String) {
        val normalized = normalizeFolderPath(path)
        state.update { it.copy(selectedFolder = normalized) }
        filterOptions.update { it.copy(selectedFolder = normalized) }
    }

    fun closeFolder() {
        state.update { it.copy(selectedFolder = null) }
        filterOptions.update { it.copy(selectedFolder = null) }
    }

    fun playVideo(item: VideoItem, allVideos: List<VideoItem>) {
        val ordered = if (EpisodeOrdering.parseEpisodeKey(item.title) != null) {
            EpisodeOrdering.orderForNextEpisode(allVideos)
        } else {
            allVideos
        }
        val index = ordered.indexOfFirst { it.id == item.id }
        if (index < 0) playlistController.setQueue(listOf(item))
        else playlistController.setQueue(ordered.toMutableList().apply { set(index, item) }, index)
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
