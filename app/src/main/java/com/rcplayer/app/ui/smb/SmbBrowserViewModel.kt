package com.rcplayer.app.ui.smb

import com.rcplayer.app.core.contracts.PlaylistController
import com.rcplayer.app.core.contracts.SettingsStore
import com.rcplayer.app.core.contracts.SmbRepository
import com.rcplayer.app.core.contracts.ThumbnailProvider
import com.rcplayer.app.core.model.*
import com.rcplayer.app.data.preview.isPreviewableVideoName
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class SmbBrowserUiState(
    val savedShares: List<SmbShareConfig> = emptyList(),
    val activeShare: SmbShareConfig? = null,
    val currentPath: String = "",
    val breadcrumbs: List<String> = emptyList(),
    val entries: List<SmbEntry> = emptyList(),
    val searchQuery: String = "",
    val queueCount: Int = 0,
    val isLoading: Boolean = false,
    val isConnected: Boolean = false,
    val errorMessage: String? = null,
    val presentation: BrowserPresentation = BrowserPresentation(),
)

class SmbBrowserViewModel(
    private val smbRepository: SmbRepository,
    private val settingsStore: SettingsStore,
    private val playlistController: PlaylistController,
    private val scope: CoroutineScope,
    private val thumbnailProvider: ThumbnailProvider? = null,
    private val isMeteredNetwork: () -> Boolean = { false },
) {
    private val state = MutableStateFlow(SmbBrowserUiState())
    val uiState = state.asStateFlow()

    private var listing: Job? = null
    private var folder = emptyList<SmbEntry>()
    private val presentationByShareId = mutableMapOf<String, BrowserPresentation>()
    private var sharedSortField = BrowserSortField.NAME
    private var sharedSortOrder = BrowserSortOrder.ASCENDING

    init {
        scope.launch {
            settingsStore.savedSharesFlow.collect { shares -> state.update { it.copy(savedShares = shares) } }
        }
        scope.launch {
            settingsStore.settingsFlow
                .map { settings -> settings.browserSortField?.let { it to settings.browserSortOrder } }
                .distinctUntilChanged()
                .collect { sorting ->
                    if (sorting == null) return@collect
                    val (sortField, sortOrder) = sorting
                    sharedSortField = sortField
                    sharedSortOrder = sortOrder
                    presentationByShareId.replaceAll { _, presentation ->
                        presentation.copy(sortField = sortField, sortOrder = sortOrder)
                    }
                    state.update {
                        it.copy(presentation = it.presentation.copy(sortField = sortField, sortOrder = sortOrder))
                    }
                }
        }
        scope.launch {
            playlistController.queueFlow.collect { queue -> state.update { it.copy(queueCount = queue.items.size) } }
        }
    }

    fun selectShare(config: SmbShareConfig) = load(config, "", connect = true)

    fun saveAndConnectShare(config: SmbShareConfig) {
        scope.launch {
            try {
                settingsStore.saveSmbShare(config)
                selectShare(config)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                ensureActive()
                state.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "Could not save SMB share: ${failure.message ?: "check storage"}",
                    )
                }
            }
        }
    }

    fun deleteShare(shareId: String) {
        if (state.value.activeShare?.id == shareId) {
            listing?.cancel()
            folder = emptyList()
            state.update { SmbBrowserUiState(savedShares = it.savedShares, queueCount = it.queueCount) }
        }
        scope.launch {
            try {
                settingsStore.deleteSmbShare(shareId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                ensureActive()
                state.update {
                    it.copy(errorMessage = "Could not remove SMB share: ${failure.message ?: "check storage"}")
                }
            }
        }
    }

    fun openFolder(entry: SmbEntry) {
        if (entry.isDirectory && entry in folder) {
            state.value.activeShare?.let { load(it, entry.fullPath.replace('\\', '/').trim('/')) }
        }
    }

    fun navigateUp() = navigateToBreadcrumb(state.value.breadcrumbs.lastIndex - 1)

    fun navigateToBreadcrumb(index: Int) {
        val current = state.value
        val config = current.activeShare ?: return
        if (index !in current.breadcrumbs.indices) return
        load(config, current.breadcrumbs.drop(1).take(index).joinToString("/"))
    }

    fun updateSearchQuery(query: String) {
        state.update { it.copy(searchQuery = query, entries = filtered(query)) }
    }

    private fun filtered(query: String) = folder.filter { it.name.contains(query.trim(), ignoreCase = true) }

    fun setPresentation(presentation: BrowserPresentation) {
        val previous = state.value.presentation
        val shareId = state.value.activeShare?.id ?: return
        sharedSortField = presentation.sortField
        sharedSortOrder = presentation.sortOrder
        presentationByShareId[shareId] = presentation
        state.update { it.copy(presentation = presentation) }
        if (previous.sortField != presentation.sortField || previous.sortOrder != presentation.sortOrder) {
            scope.launch { settingsStore.setBrowserSorting(presentation.sortField, presentation.sortOrder) }
        }
    }

    fun playFile(entry: SmbEntry) {
        val config = state.value.activeShare ?: return
        // The queue is the whole folder in on-screen order; a search only picks where to start.
        val presentation = state.value.presentation
        val files = BrowserPresentationOrdering.groupSmbEntries(
            BrowserPresentationOrdering.sortSmbEntries(folder, presentation),
            presentation.groupBy,
        ).flatMap { it.items }.filterNot { it.isDirectory }
        val index = files.indexOf(entry)
        if (index >= 0) playlistController.setQueue(files.map { smbRepository.toVideoItem(config, it) }, index)
    }

    fun enqueueFile(entry: SmbEntry) {
        val config = state.value.activeShare ?: return
        if (!entry.isDirectory && entry in folder) playlistController.enqueue(smbRepository.toVideoItem(config, entry))
    }

    fun previewItem(config: SmbShareConfig?, entry: SmbEntry): VideoItem? {
        if (config == null || entry.isDirectory || !isPreviewableVideoName(entry.name)) return null
        return smbRepository.toVideoItem(config, entry)
    }

    suspend fun getThumbnail(item: VideoItem): ByteArray? =
        if (item.sourceType != MediaSourceType.LOCAL && isMeteredNetwork()) null
        else thumbnailProvider?.getThumbnail(item)

    fun dismissError() = state.update { it.copy(errorMessage = null) }

    fun retry() {
        val current = state.value
        current.activeShare?.let { load(it, current.currentPath, connect = true, preserveSearch = true) }
    }

    private fun load(config: SmbShareConfig, path: String, connect: Boolean = false, preserveSearch: Boolean = false) {
        listing?.cancel()
        folder = emptyList()
        val presentation = (presentationByShareId[config.id] ?: BrowserPresentation())
            .copy(sortField = sharedSortField, sortOrder = sharedSortOrder)
        presentationByShareId[config.id] = presentation
        state.update {
            it.copy(
                activeShare = config,
                presentation = presentation,
                currentPath = path,
                breadcrumbs = listOf(config.displayName) + path.split('/').filter(String::isNotEmpty),
                entries = emptyList(),
                searchQuery = if (preserveSearch) it.searchQuery else "",
                isLoading = true,
                isConnected = !connect && it.isConnected,
                errorMessage = null,
            )
        }
        listing = scope.launch {
            try {
                if (connect) smbRepository.testConnection(config).getOrThrow()
                val entries = smbRepository.listDirectory(config, path).getOrThrow()
                ensureActive()
                folder = entries
                state.update { it.copy(entries = filtered(it.searchQuery), isLoading = false, isConnected = true) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                ensureActive()
                val message = (failure as? SmbOperationException)?.error?.toUserMessage()
                    ?: "Cannot open SMB folder. Check the server and share name."
                state.update { it.copy(isLoading = false, isConnected = false, errorMessage = message) }
            }
        }
    }
}
