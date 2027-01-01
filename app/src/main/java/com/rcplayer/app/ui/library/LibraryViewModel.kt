package com.rcplayer.app.ui.library

import android.net.Uri
import com.rcplayer.app.core.contracts.*
import com.rcplayer.app.core.model.BrowserPresentation
import com.rcplayer.app.core.model.BrowserSortField
import com.rcplayer.app.core.model.BrowserSortOrder
import com.rcplayer.app.core.model.BrowserPresentationOrdering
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
    val importedUris: Set<String> = emptySet(),
    val continueWatching: VideoItem? = null,
    val savedShares: List<SmbShareConfig> = emptyList(),
    val searchQuery: String = "",
    val presentation: BrowserPresentation = BrowserPresentation(
        sortField = BrowserSortField.DATE_ADDED,
        sortOrder = BrowserSortOrder.DESCENDING,
    ),
    val folderViewEnabled: Boolean = false,
    val tmdbArtworkEnabled: Boolean = false,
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
        val presentation: BrowserPresentation = BrowserPresentation(
            sortField = BrowserSortField.DATE_ADDED,
            sortOrder = BrowserSortOrder.DESCENDING,
        ),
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
                .map { it.homeFolderViewEnabled to it.tmdbArtworkEnabled }
                .distinctUntilChanged()
                .collect { (enabled, tmdbArtworkEnabled) ->
                    state.update {
                        it.copy(
                            folderViewEnabled = enabled,
                            tmdbArtworkEnabled = tmdbArtworkEnabled,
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
                        importedUris = (local + recent).map { video -> video.uri }
                            .filter(mediaLibraryRepository::isImportedUri).toSet(),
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
        val videosByFolder = videos.groupBy { normalizeFolderPath(it.folderPath) }
        val folderNames = BrowserPresentationOrdering.folderLabels(videosByFolder.keys)
        val folderSummaries = videosByFolder
            .entries
            .sortedWith(folderComparator(options.presentation))
            .map { (path, items) ->
                LocalFolderSummary(
                    path = path,
                    displayName = folderNames.getValue(path),
                    videoCount = items.size,
                    watchedCount = items.count { EpisodeOrdering.isWatched(it) },
                )
            }
        val query = rawQuery.trim()
        val activeFolder = options.selectedFolder?.takeIf { options.folderViewEnabled && query.isEmpty() }
        val folderScoped = if (activeFolder != null) {
            videos.filter { normalizeFolderPath(it.folderPath) == activeFolder }
        } else {
            videos
        }
        val matches = folderScoped.filter { it.title.contains(query, ignoreCase = true) }
        return DerivedLists(
            localVideos = BrowserPresentationOrdering.sortVideos(matches, options.presentation),
            totalLocalVideoCount = videos.size,
            folders = folderSummaries,
        )
    }

    private fun folderComparator(
        presentation: BrowserPresentation,
    ): Comparator<Map.Entry<String, List<VideoItem>>> {
        val byName = compareBy<Map.Entry<String, List<VideoItem>>> { folderDisplayName(it.key).lowercase() }
        val field: Comparator<Map.Entry<String, List<VideoItem>>> = when (presentation.sortField) {
            BrowserSortField.SIZE -> compareBy { folder -> folder.value.sumOf { it.sizeBytes } }
            BrowserSortField.DATE_ADDED -> compareBy { folder -> folder.value.maxOf { it.dateAddedEpochMs } }
            BrowserSortField.LAST_PLAYED -> compareBy { folder -> folder.value.maxOf { it.lastPlayedEpochMs } }
            BrowserSortField.DURATION -> compareBy { folder -> folder.value.sumOf { it.durationMs } }
            else -> byName
        }
        val directed = if (presentation.sortOrder == BrowserSortOrder.ASCENDING) field else field.reversed()
        return directed.then(byName)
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

    fun isImportedUri(uri: String): Boolean = mediaLibraryRepository.isImportedUri(uri)

    fun removeImportedUri(uri: String) {
        scope.launch { mediaLibraryRepository.removeImportedUri(uri) }
    }

    fun onSearchQueryChange(query: String) {
        state.update { it.copy(searchQuery = query) }
        searchQuery.value = query
        if (query.isBlank()) filteredSearchQuery.value = query
    }

    fun setPresentation(presentation: BrowserPresentation) {
        state.update { it.copy(presentation = presentation) }
        filterOptions.update { it.copy(presentation = presentation) }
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
