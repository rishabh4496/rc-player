package com.rcplayer.app.ui.library

import android.net.Uri
import com.rcplayer.app.core.contracts.*
import com.rcplayer.app.core.model.NaturalNameOrder
import com.rcplayer.app.core.model.BrowserPresentation
import com.rcplayer.app.core.model.BrowserSortField
import com.rcplayer.app.core.model.BrowserSortOrder
import com.rcplayer.app.core.model.BrowserPresentationOrdering
import com.rcplayer.app.core.model.BrowserSection
import com.rcplayer.app.core.model.NetworkHostProfile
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
    // [localVideos] under the chosen grouping, computed off the main thread.
    val localSections: List<BrowserSection<VideoItem>> = emptyList(),
    val importErrorMessage: String? = null,
    val continueWatching: VideoItem? = null,
    val savedHosts: List<NetworkHostProfile> = emptyList(),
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
    val refreshErrorMessage: String? = null,
    // True when the media permission was refused, so the screen offers "Allow access" and app settings.
    val refreshAccessDenied: Boolean = false,
)

@OptIn(FlowPreview::class)
class LibraryViewModel(
    private val mediaLibraryRepository: MediaLibraryRepository,
    private val settingsStore: SettingsStore,
    private val playlistController: PlaylistController,
    private val thumbnailProvider: ThumbnailProvider,
    private val scope: CoroutineScope,
    private val computationDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val hostProfilesFlow: Flow<List<NetworkHostProfile>> = emptyFlow(),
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
            hostProfilesFlow.collect { hosts -> state.update { it.copy(savedHosts = hosts) } }
        }
        scope.launch {
            settingsStore.settingsFlow
                .map { it.libraryGroupMode to it.libraryViewMode }
                .distinctUntilChanged()
                .collect { (groupMode, viewMode) ->
                    state.update { current ->
                        current.copy(presentation = current.presentation.copy(groupBy = groupMode, viewMode = viewMode))
                    }
                    filterOptions.update { it.copy(presentation = state.value.presentation) }
                }
        }
        scope.launch {
            settingsStore.settingsFlow
                .map {
                    Triple(
                        it.homeFolderViewEnabled,
                        it.tmdbArtworkEnabled,
                        it.librarySortField?.let { field -> field to it.librarySortOrder },
                    )
                }
                .distinctUntilChanged()
                .collect { (enabled, tmdbArtworkEnabled, sorting) ->
                    state.update { current ->
                        current.copy(
                            folderViewEnabled = enabled,
                            tmdbArtworkEnabled = tmdbArtworkEnabled,
                            selectedFolder = if (enabled) current.selectedFolder else null,
                            presentation = sorting?.let { (field, order) ->
                                current.presentation.copy(sortField = field, sortOrder = order)
                            } ?: current.presentation,
                        )
                    }
                    filterOptions.update { options ->
                        options.copy(
                            folderViewEnabled = enabled,
                            selectedFolder = if (enabled) options.selectedFolder else null,
                            presentation = sorting?.let { (field, order) ->
                                options.presentation.copy(sortField = field, sortOrder = order)
                            } ?: options.presentation,
                        )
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
                val shownLocal = local.map { it.withPosition() }
                val shownRecent = dropDeletedVideos(recent, local).map { it.withPosition() }
                    .sortedByDescending { it.lastPlayedEpochMs }
                val imported = (shownLocal + shownRecent).map { it.uri }
                    .filter(mediaLibraryRepository::isImportedUri).toSet()
                HistorySnapshot(shownLocal, shownRecent, positions, imported)
            }.flowOn(computationDispatcher).collect { (local, recent, positions, imported) ->
                allVideos.value = local
                val resume = continueWatchingCandidate(recent)
                state.update {
                    it.copy(
                        recentVideos = recent,
                        importedUris = imported,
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
                // Removing a folder's last video removes the folder; close it instead of showing it empty.
                val open = state.value.selectedFolder
                if (open != null && state.value.folders.any { it.path == open } && derived.folders.none { it.path == open }) {
                    closeFolder()
                }
                state.update {
                    it.copy(
                        localVideos = derived.localVideos,
                        localSections = derived.sections,
                        totalLocalVideoCount = derived.totalLocalVideoCount,
                        folders = derived.folders,
                    )
                }
            }
        }
    }

    private data class HistorySnapshot(
        val local: List<VideoItem>,
        val recent: List<VideoItem>,
        val positions: Map<String, Long>,
        val importedUris: Set<String>,
    )

    private data class DerivedLists(
        val localVideos: List<VideoItem>,
        val sections: List<BrowserSection<VideoItem>>,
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
        val sorted = BrowserPresentationOrdering.sortVideos(matches, options.presentation)
        return DerivedLists(
            localVideos = sorted,
            sections = BrowserPresentationOrdering.groupVideos(
                sorted, options.presentation.groupBy, sort = options.presentation,
            ),
            totalLocalVideoCount = videos.size,
            folders = folderSummaries,
        )
    }

    private fun folderComparator(
        presentation: BrowserPresentation,
    ): Comparator<Map.Entry<String, List<VideoItem>>> {
        val byName = compareBy<Map.Entry<String, List<VideoItem>>, String>(NaturalNameOrder) { folderDisplayName(it.key) }
        val field: Comparator<Map.Entry<String, List<VideoItem>>> = when (presentation.sortField) {
            BrowserSortField.SIZE -> compareBy { folder -> folder.value.sumOf { it.sizeBytes } }
            BrowserSortField.DATE_ADDED -> compareBy { folder -> folder.value.maxOf { it.dateAddedEpochMs } }
            BrowserSortField.DATE_MODIFIED -> compareBy { folder -> folder.value.maxOf { it.dateModifiedEpochMs } }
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

    private var refreshAgain = false

    fun refresh() {
        if (state.value.isRefreshing) {
            // Asked for while a scan is running, as when permission is granted mid-scan.
            refreshAgain = true
            return
        }
        state.update { it.copy(isRefreshing = true) }
        scope.launch {
            try {
                do {
                    refreshAgain = false
                    mediaLibraryRepository.refreshLocalVideos()
                } while (refreshAgain)
                state.update { it.copy(refreshErrorMessage = null, refreshAccessDenied = false) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                state.update {
                    it.copy(
                        refreshErrorMessage = if (failure is SecurityException) {
                            "Video access is blocked. Allow access to the videos on this device, or import files to browse them here."
                        } else {
                            failure.message ?: "Unable to refresh local videos."
                        },
                        refreshAccessDenied = failure is SecurityException,
                    )
                }
            } finally {
                state.update { it.copy(isRefreshing = false) }
            }
        }
    }

    fun onPickLocalUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            val requested = uris.distinct().size
            val added = try {
                mediaLibraryRepository.importLocalUris(uris).size
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                0
            }
            val failed = requested - added
            state.update {
                it.copy(
                    importErrorMessage = when {
                        failed <= 0 -> null
                        requested == 1 -> "That file couldn't be opened."
                        else -> "$failed of $requested files couldn't be opened."
                    },
                )
            }
        }
    }

    fun dismissImportError() = state.update { it.copy(importErrorMessage = null) }

    /**
     * Resuming from Continue watching queues what tapping the video in the library would, so the next
     * episode follows it. Only a video that is not in the library falls back to the history.
     */
    fun resumeVideo(item: VideoItem) {
        val library = allVideos.value
        val current = state.value
        playVideo(item, if (library.any { it.id == item.id }) current.localVideos else current.recentVideos)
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
        val previous = state.value.presentation
        state.update { it.copy(presentation = presentation) }
        filterOptions.update { it.copy(presentation = presentation) }
        if (previous.sortField != presentation.sortField || previous.sortOrder != presentation.sortOrder) {
            scope.launch { settingsStore.setLibrarySorting(presentation.sortField, presentation.sortOrder) }
        }
        if (previous.groupBy != presentation.groupBy || previous.viewMode != presentation.viewMode) {
            scope.launch { settingsStore.setLibraryLayout(presentation.groupBy, presentation.viewMode) }
        }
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
        val targetFolder = normalizeFolderPath(item.folderPath)
        val sameFolder: (VideoItem) -> Boolean = { candidate ->
            candidate.sourceType == item.sourceType &&
                candidate.smbShareId == item.smbShareId &&
                normalizeFolderPath(candidate.folderPath) == targetFolder
        }
        val libraryMatches = this.allVideos.value.filter(sameFolder)
        val folderVideos = if (libraryMatches.any { it.id == item.id }) {
            BrowserPresentationOrdering.sortVideos(libraryMatches, state.value.presentation)
        } else {
            allVideos.filter(sameFolder)
        }
        val ordered = if (EpisodeOrdering.parseEpisodeKey(item.title) != null) {
            EpisodeOrdering.orderForNextEpisode(folderVideos)
        } else {
            folderVideos
        }
        val index = ordered.indexOfFirst { it.id == item.id }
        if (index < 0) playlistController.setQueue(listOf(item))
        else playlistController.setQueue(ordered.toMutableList().apply { set(index, item) }, index)
    }

    fun enqueueVideo(item: VideoItem) = playlistController.enqueue(item)

    fun requestThumbnail(item: VideoItem) {
        // A failed preview is asked for again: the server may be back, and the cache paces the retries.
        if (state.value.thumbnails[item.id] != null || !pending.add(item.id)) return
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

/**
 * The most recent video that was started but not finished, judged by the same rule as the watched badge,
 * so a video shown as watched is never offered as "Resume".
 */
internal fun continueWatchingCandidate(recent: List<VideoItem>): VideoItem? =
    recent.firstOrNull { it.lastPositionMs > 0L && !EpisodeOrdering.isWatched(it) }

/**
 * History entries for videos deleted from the device are hidden rather than offered and failing to
 * play. An empty scan hides nothing: it means not scanned yet, no permission or storage removed.
 */
internal fun dropDeletedVideos(recent: List<VideoItem>, scanned: List<VideoItem>): List<VideoItem> {
    if (scanned.isEmpty()) return recent
    val present = scanned.mapTo(HashSet()) { it.id }
    return recent.filter { !it.uri.startsWith("content://media/") || it.id in present }
}
