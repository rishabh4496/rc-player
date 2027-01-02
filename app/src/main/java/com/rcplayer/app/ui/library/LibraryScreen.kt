package com.rcplayer.app.ui.library

import androidx.activity.compose.BackHandler
import com.rcplayer.app.ui.components.rememberRcRichMotion
import com.rcplayer.app.ui.components.rememberRcEntrance
import com.rcplayer.app.ui.components.rcTilt3d
import com.rcplayer.app.ui.components.rcSheenOnce
import com.rcplayer.app.ui.components.rcEnter
import com.rcplayer.app.ui.components.RcEntrance
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.LocalIndication
import androidx.compose.ui.platform.LocalConfiguration
import com.rcplayer.app.ui.components.iconColumns
import com.rcplayer.app.ui.components.RcScreenHeader
import com.rcplayer.app.ui.components.rcSurface
import android.text.format.Formatter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.rcplayer.app.ui.components.chromeSp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.rcplayer.app.platform.parseVideoLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.model.BrowserGroupMode
import com.rcplayer.app.core.model.BrowserPresentation
import com.rcplayer.app.core.model.BrowserPresentationOrdering
import com.rcplayer.app.core.model.BrowserSection
import com.rcplayer.app.core.model.BrowserViewMode
import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.NetworkHostProfile
import com.rcplayer.app.core.model.VideoItem
import com.rcplayer.app.data.library.EpisodeOrdering
import com.rcplayer.app.data.library.TmdbLibraryService
import com.rcplayer.app.ui.adaptive.rememberDeviceLayoutProfile
import com.rcplayer.app.ui.components.RcBrandLogo
import com.rcplayer.app.ui.components.BrowserOptionsButton
import com.rcplayer.app.ui.components.poster.PosterCard
import com.rcplayer.app.ui.components.poster.PosterVideoThumbnail
import com.rcplayer.app.ui.components.rcFocusableRing
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription


@Composable
internal fun MediaGrid(modifier: Modifier, content: LazyGridScope.() -> Unit) {
    MediaGrid(modifier, posters = false, fixedColumns = null, content = content)
}

@Composable
private fun MediaGrid(
    modifier: Modifier,
    posters: Boolean,
    fixedColumns: Int? = null,
    content: LazyGridScope.() -> Unit,
) {
    val layout = rememberDeviceLayoutProfile()
    val p = RcTheme.palette
    val s = RcTheme.style
    // Leave space for two 168.dp posters on a 360.dp phone.
    val narrow = posters && layout.widthDp < 380
    LazyVerticalGrid(
        columns = when {
            fixedColumns != null -> GridCells.Fixed(fixedColumns.coerceAtLeast(1))
            posters -> GridCells.Adaptive(minSize = 168.dp)
            else -> GridCells.Fixed(layout.gridColumns)
        },
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = if (narrow) 10.dp else layout.contentHorizontalPadding,
            end = if (narrow) 10.dp else layout.contentHorizontalPadding,
            top = 6.dp,
            bottom = 20.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(s.itemSpacing),
        horizontalArrangement = Arrangement.spacedBy(if (narrow) s.itemSpacing.coerceAtMost(10.dp) else s.itemSpacing),
        content = content,
    )
}

internal fun LazyGridScope.fullRow(content: @Composable () -> Unit) {
    item(span = { GridItemSpan(maxLineSpan) }) { content() }
}

@Composable
internal fun MediaCard(
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    // Clicks go here so their ripple is clipped to the card; layout goes in [modifier].
    interaction: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val s = RcTheme.style
    Column(
        modifier
            .rcSurface(
                highlighted = highlighted,
                interaction = interaction.rcFocusableRing(s.cardCornerRadius, addFocusable = false),
            )
            .padding(s.cardPadding),
        verticalArrangement = Arrangement.spacedBy(if (s.compactDensity) 6.dp else 8.dp),
        content = content,
    )
}

@Composable
internal fun PlaybackActions(play: () -> Unit, enqueue: () -> Unit) {
    val p = RcTheme.palette
    IconButton(
        onClick = play,
        modifier = Modifier.size(48.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.PlayArrow,
            contentDescription = "Play",
            tint = p.accent,
            modifier = Modifier.size(22.dp),
        )
    }
    IconButton(
        onClick = enqueue,
        modifier = Modifier.size(48.dp),
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
            contentDescription = "Add to queue",
            tint = p.secondaryAccent,
            modifier = Modifier.size(22.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeLibraryScreen(
    viewModel: LibraryViewModel,
    tmdbLibraryService: TmdbLibraryService? = null,
    onPickLocalFiles: () -> Unit,
    onOpenNetwork: (NetworkHostProfile?) -> Unit,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenLink: (String) -> Unit = {},
    onRequestMediaPermission: () -> Unit = {},
    onOpenAppSettings: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val p = RcTheme.palette
    val haptics = LocalHapticFeedback.current
    val pullToRefreshState = rememberPullToRefreshState()
    var searching by rememberSaveable { mutableStateOf(state.searchQuery.isNotEmpty()) }
    // Only a tap on the search button asks for the keyboard, not returning to an open search.
    var focusSearch by remember { mutableStateOf(false) }
    // Back closes search or the open folder; without these it leaves the app.
    BackHandler(enabled = state.folderViewEnabled && state.selectedFolder != null && !searching) {
        viewModel.closeFolder()
    }
    BackHandler(enabled = searching) {
        searching = false
        viewModel.onSearchQueryChange("")
    }
    var showLinkDialog by rememberSaveable { mutableStateOf(false) }
    var pendingRemovalUri by rememberSaveable { mutableStateOf<String?>(null) }
    RemoveVideoDialog(pendingRemovalUri, viewModel) { pendingRemovalUri = null }
    if (showLinkDialog) {
        OpenLinkDialog(
            onDismiss = { showLinkDialog = false },
            onOpen = { link ->
                showLinkDialog = false
                onOpenLink(link)
            },
        )
    }

    LaunchedEffect(viewModel) { viewModel.refresh() }
    // Back from the app settings page with access now allowed: rescan without needing a manual refresh.
    val lifecycleOwner = LocalLifecycleOwner.current
    val accessDenied by rememberUpdatedState(state.refreshAccessDenied)
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && accessDenied) viewModel.refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val sections = state.localSections
    // Restarts once the first videos arrive, so a cold start animates them too.
    val entrance = rememberRcEntrance(state.localVideos.isNotEmpty())

    // A hidden title has no details button left, so the library offers the undo itself.
    val artworkScope = rememberCoroutineScope()
    var hiddenArtworkCount by remember { mutableIntStateOf(0) }
    var artworkRestoreRevision by remember { mutableIntStateOf(0) }
    val recountHiddenArtwork: () -> Unit = {
        artworkScope.launch {
            hiddenArtworkCount = withContext(Dispatchers.IO) {
                if (tmdbLibraryService != null && state.tmdbArtworkEnabled) tmdbLibraryService.hiddenArtworkCount() else 0
            }
        }
    }
    LaunchedEffect(tmdbLibraryService, state.tmdbArtworkEnabled) { recountHiddenArtwork() }
    val restoreHiddenArtwork: () -> Unit = {
        tmdbLibraryService?.let { service ->
            artworkScope.launch {
                withContext(Dispatchers.IO) { service.restoreHiddenArtwork() }
                hiddenArtworkCount = 0
                artworkRestoreRevision++
            }
        }
    }
    val hideArtwork: (VideoItem) -> Unit = { video ->
        tmdbLibraryService?.let { service ->
            artworkScope.launch {
                withContext(Dispatchers.IO) { service.clearMatch(video) }
                artworkRestoreRevision++
                recountHiddenArtwork()
            }
        }
    }

    PullToRefreshBox(
        isRefreshing = state.isRefreshing,
        onRefresh = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            viewModel.refresh()
        },
        modifier = modifier.fillMaxSize(),
        state = pullToRefreshState,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = pullToRefreshState,
                isRefreshing = state.isRefreshing,
                modifier = Modifier.align(Alignment.TopCenter),
                containerColor = p.cardElevated,
                color = p.accent,
            )
        },
    ) {
        MediaGrid(
            Modifier.fillMaxSize(),
            posters = true,
            fixedColumns = libraryColumnsFor(state.presentation.viewMode, LocalConfiguration.current.screenWidthDp),
        ) {
            // 1. Header: brand, quick sources and actions share one row.
            fullRow {
                val screenWidthDp = LocalConfiguration.current.screenWidthDp
                // A phone has no room for the other actions beside an open search field.
                val allActions = !searching || screenWidthDp >= 600
                RcScreenHeader(
                    title = "RC Player",
                    leading = {
                        RcBrandLogo(
                            size = 28.dp,
                            modifier = Modifier.semantics { contentDescription = "RC Player" },
                        )
                    },
                    content = {
                        if (searching) {
                            MediaFilter(state.searchQuery, "Search videos & titles", viewModel::onSearchQueryChange,
                                takeFocus = focusSearch, onFocusTaken = { focusSearch = false })
                        } else {
                            QuickSourcesStrip(
                                modifier = Modifier.rcEnter(entrance, 0),
                                compact = screenWidthDp < 700,
                                localCount = state.totalLocalVideoCount,
                                savedHostCount = state.savedHosts.size,
                                onOpenLocal = onPickLocalFiles,
                                onOpenNetwork = { onOpenNetwork(state.savedHosts.firstOrNull()) },
                                onImportVideo = onPickLocalFiles,
                                onOpenLink = { showLinkDialog = true },
                            )
                        }
                    },
                ) {
                    IconButton(
                        onClick = {
                            searching = !searching
                            focusSearch = searching
                            if (!searching) viewModel.onSearchQueryChange("")
                        },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = if (searching) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = if (searching) "Close search" else "Search library",
                            tint = if (searching) p.accent else p.textPrimary,
                        )
                    }
                    if (allActions) {
                        IconButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                viewModel.refresh()
                            },
                            enabled = !state.isRefreshing,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh library",
                                tint = if (state.isRefreshing) p.textMuted.copy(alpha = 0.4f) else p.textPrimary,
                            )
                        }
                        BrowserOptionsButton(
                            presentation = state.presentation,
                            sortFields = BrowserPresentationOrdering.localSortFields,
                            groupModes = BrowserPresentationOrdering.localGroupModes,
                            folderViewEnabled = state.folderViewEnabled,
                            onToggleFolderView = viewModel::toggleFolderView,
                            onSortSelected = { field, order ->
                                viewModel.setPresentation(state.presentation.copy(sortField = field, sortOrder = order))
                            },
                            onGroupModeSelected = { viewModel.setPresentation(state.presentation.copy(groupBy = it)) },
                            onViewModeSelected = { viewModel.setPresentation(state.presentation.copy(viewMode = it)) },
                        )
                    }
                }
            }

            if (state.isRefreshing) {
                fullRow {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .clip(CircleShape),
                        color = p.accent,
                        trackColor = p.border.copy(alpha = 0.4f),
                    )
                }
            }

            state.refreshErrorMessage?.let { message ->
                fullRow {
                    if (state.refreshAccessDenied) {
                        // A refused permission cannot be retried by tapping the card: offer the system prompt and the settings page.
                        MediaCard(Modifier.fillMaxWidth()) {
                            Text(message, color = p.error, fontSize = 13.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(
                                    onClick = onRequestMediaPermission,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("Allow access", color = p.accent, fontWeight = FontWeight.SemiBold)
                                }
                                TextButton(
                                    onClick = onOpenAppSettings,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("Open settings", color = p.accent, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    } else {
                        MediaCard(
                            Modifier.fillMaxWidth(),
                            interaction = Modifier.clickable(onClick = viewModel::refresh),
                        ) {
                            Text(message, color = p.error, fontSize = 13.sp)
                            Text("Tap to retry", color = p.textMuted, fontSize = 12.sp)
                        }
                    }
                }
            }

            state.importErrorMessage?.let { message ->
                fullRow {
                    MediaCard(
                        Modifier.fillMaxWidth(),
                        interaction = Modifier.clickable(onClick = viewModel::dismissImportError),
                    ) {
                        Text(message, color = p.error, fontSize = 13.sp)
                        Text("Tap to dismiss", color = p.textMuted, fontSize = 12.sp)
                    }
                }
            }

            if (!searching && hiddenArtworkCount > 0) {
                fullRow {
                    MediaCard(
                        Modifier.fillMaxWidth(),
                        interaction = Modifier.clickable(onClick = restoreHiddenArtwork),
                    ) {
                        Text(
                            text = "Show artwork again for $hiddenArtworkCount hidden " +
                                if (hiddenArtworkCount == 1) "title" else "titles",
                            color = p.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            if (!searching) {
                // The view model picks the latest partly watched video; the most recent one may be finished.
                val resumeVideo = state.continueWatching
                if (resumeVideo != null && state.selectedFolder == null) {
                    fullRow {
                        // Network videos have no file for the image loader to read a frame from.
                        if (resumeVideo.sourceType != MediaSourceType.LOCAL) {
                            LaunchedEffect(resumeVideo.id) { viewModel.requestThumbnail(resumeVideo) }
                        }
                        ContinueWatchingHero(
                            entrance = entrance,
                            video = resumeVideo,
                            thumbnailBytes = state.thumbnails[resumeVideo.id],
                            onResume = {
                                viewModel.resumeVideo(resumeVideo)
                                onOpenPlayer()
                            },
                        )
                    }
                }
            }

            val activeFolder = state.selectedFolder
            val showFolders = !searching && state.folderViewEnabled && activeFolder == null

            if (!searching && state.folderViewEnabled && activeFolder != null) {
                val folderName = state.folders.firstOrNull { it.path == activeFolder }?.displayName
                    ?: activeFolder.substringAfterLast('/').substringAfterLast('\\').ifBlank { "Root" }
                fullRow {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .rcSurface(RcTheme.style.buttonShape)
                            .clickable(onClick = viewModel::closeFolder)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "All folders",
                            tint = p.accent,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Folders / $folderName",
                            color = p.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (showFolders) {
                if (state.folders.isEmpty() && !state.isRefreshing) {
                    fullRow {
                        EmptyLibraryCard(
                            message = "No local folders yet. Tap here to add videos.",
                            onPickLocalFiles = onPickLocalFiles,
                        )
                    }
                } else {
                    folderRows(
                        state.folders,
                        onOpenFolder = viewModel::openFolder,
                        viewMode = state.presentation.viewMode,
                    )
                }
            } else if (state.localVideos.isEmpty() && !state.isRefreshing) {
                fullRow {
                    EmptyLibraryCard(
                        message = if (state.refreshErrorMessage != null) {
                            "Tap here to choose video files."
                        } else if (state.searchQuery.isNotBlank()) {
                            "No matching videos found."
                        } else {
                            "No local videos yet. Tap here to add files."
                        },
                        // A search with no matches is not a reason to open the file picker.
                        onPickLocalFiles = onPickLocalFiles.takeIf {
                            state.refreshErrorMessage != null || state.searchQuery.isBlank()
                        },
                    )
                }
            } else {
                videoRows(
                    sections,
                    viewModel,
                    onOpenPlayer,
                    recent = false,
                    entrance = entrance,
                    importedUris = state.importedUris,
                    onRequestRemove = { pendingRemovalUri = it },
                    presentation = state.presentation,
                    tmdbLibraryService = tmdbLibraryService,
                    tmdbArtworkEnabled = state.tmdbArtworkEnabled,
                    artworkRestoreRevision = artworkRestoreRevision,
                    onHideArtwork = hideArtwork,
                    onArtworkHidden = recountHiddenArtwork,
                )
            }
        }
    }
}

@Composable
internal fun MediaFilter(
    value: String,
    hint: String,
    change: (String) -> Unit,
    takeFocus: Boolean = false,
    onFocusTaken: () -> Unit = {},
) {
    val p = RcTheme.palette
    val focus = remember { FocusRequester() }
    LaunchedEffect(takeFocus) {
        if (takeFocus) {
            focus.requestFocus()
            onFocusTaken()
        }
    }
    OutlinedTextField(
        value = value,
        onValueChange = change,
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
        singleLine = true,
        placeholder = { Text(hint, color = p.textMuted, fontSize = 13.sp) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = p.textMuted) },
        trailingIcon = if (value.isNotEmpty()) {
            {
                IconButton(onClick = { change("") }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Clear search", tint = p.textMuted)
                }
            }
        } else {
            null
        },
        shape = RcTheme.style.buttonShape,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = p.textPrimary,
            unfocusedTextColor = p.textPrimary,
            focusedContainerColor = p.card,
            unfocusedContainerColor = p.card,
            focusedBorderColor = p.accent.copy(alpha = 0.7f),
            unfocusedBorderColor = p.border.copy(alpha = 0.7f),
            cursorColor = p.accent,
        ),
    )
}

@Composable
fun RecentScreen(
    viewModel: LibraryViewModel,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val p = RcTheme.palette
    val sections = rememberVideoSections(state.recentVideos, BrowserGroupMode.NONE)
    var pendingRemovalUri by rememberSaveable { mutableStateOf<String?>(null) }
    RemoveVideoDialog(pendingRemovalUri, viewModel) { pendingRemovalUri = null }
    MediaGrid(modifier, posters = true) {
        fullRow { RcScreenHeader(title = "Recent") }
        if (state.recentVideos.isEmpty()) {
            fullRow {
                MediaCard {
                    Text("Nothing watched recently.", color = p.textMuted, fontSize = 13.sp)
                }
            }
        } else {
            videoRows(
                sections,
                viewModel,
                onOpenPlayer,
                recent = true,
                importedUris = state.importedUris,
                onRequestRemove = { pendingRemovalUri = it },
            )
        }
    }
}

/** Removal also drops the resume position, so it is confirmed first. */
@Composable
private fun RemoveVideoDialog(uri: String?, viewModel: LibraryViewModel, onDismiss: () -> Unit) {
    if (uri == null) return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Remove from library?") },
        text = { Text("It stays hidden until you import it again, and your place in it is forgotten. The file itself is not deleted.") },
        confirmButton = {
            TextButton(onClick = {
                viewModel.removeImportedUri(uri)
                onDismiss()
            }) { Text("Remove") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun QuickSourcesStrip(
    localCount: Int,
    savedHostCount: Int,
    onOpenLocal: () -> Unit,
    onOpenNetwork: () -> Unit,
    onImportVideo: () -> Unit,
    onOpenLink: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val p = RcTheme.palette
    val hasHosts = savedHostCount > 0
    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!compact) {
            SourcePill(
                label = "Device",
                count = localCount,
                icon = Icons.Rounded.Smartphone,
                tint = p.textPrimary,
                highlighted = false,
                onClick = onOpenLocal,
            )
        }
        SourcePill(
            compact = compact,
            label = "Network",
            count = savedHostCount,
            icon = Icons.Rounded.Lan,
            tint = if (hasHosts) p.accent else p.textPrimary,
            highlighted = hasHosts,
            showLiveDot = hasHosts,
            onClick = onOpenNetwork,
        )
        SourcePill(
            compact = compact,
            label = "Import",
            icon = Icons.Rounded.UploadFile,
            tint = p.accent,
            highlighted = false,
            onClick = onImportVideo,
        )
        SourcePill(
            compact = compact,
            label = "Open Link",
            icon = Icons.Rounded.Link,
            tint = p.textPrimary,
            highlighted = false,
            onClick = onOpenLink,
        )
    }
}

@Composable
private fun ContinueWatchingHero(
    video: VideoItem,
    thumbnailBytes: ByteArray?,
    entrance: RcEntrance,
    onResume: () -> Unit,
) {
    val p = RcTheme.palette
    val progress = EpisodeOrdering.watchProgressFraction(video).coerceIn(0f, 1f)
    val remainingMs = (video.durationMs - video.lastPositionMs).coerceAtLeast(0L)
    val interactions = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .rcEnter(entrance, 1)
            .rcTilt3d(interactions, maxDegrees = 4f, pressedScale = 0.98f)
            .rcSurface(
                RcTheme.style.cardShape,
                interaction = Modifier.clickable(
                    interactionSource = interactions,
                    indication = LocalIndication.current,
                    onClick = onResume,
                ),
            )
            .rcSheenOnce(rememberRcRichMotion(), p.accent)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // A phone has no room for the pill beside the title; the whole card and its play arrow resume.
        val narrow = LocalConfiguration.current.screenWidthDp < 400
        Box(
            modifier = Modifier
                .size(width = if (narrow) 96.dp else 112.dp, height = if (narrow) 54.dp else 63.dp)
                .clip(RcTheme.style.innerShape),
        ) {
            PosterVideoThumbnail(
                videoUri = video.uri,
                sourceType = video.sourceType,
                thumbnailBytes = thumbnailBytes,
                contentDescription = video.title,
                modifier = Modifier.fillMaxSize(),
                // The play arrow sits where the source icon would be.
                placeholderIcon = false,
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.24f))),
                ),
            )
            Icon(
                Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.align(Alignment.Center).size(24.dp),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("CONTINUE WATCHING", color = p.accent, fontSize = chromeSp(10f), fontWeight = FontWeight.Bold,
                letterSpacing = 0.7.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                video.title,
                color = p.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (remainingMs > 0L) "${timestamp(remainingMs)} remaining" else "Resume playback",
                color = p.textMuted,
                fontSize = 11.sp,
                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(2.dp).clip(CircleShape),
                color = p.accent,
                trackColor = p.border.copy(alpha = 0.55f),
            )
        }
        if (!narrow) Text(
            "Resume",
            modifier = Modifier
                .rcSurface(RcTheme.style.buttonShape, highlighted = true)
                .clickable(onClick = onResume)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            color = p.accent,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun OpenLinkDialog(onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val link = parseVideoLink(text)
    val invalid = text.isNotBlank() && link == null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Open a video link") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("http or https link") },
                supportingText = {
                    Text(
                        if (invalid) "Not a valid http or https video link."
                        else "Direct video files, HLS streams (.m3u8), or .m3u playlists of video links.",
                    )
                },
                isError = invalid,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { link?.let(onOpen) }),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { link?.let(onOpen) }, enabled = link != null) { Text("Play") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun SourcePill(
    label: String,
    icon: ImageVector,
    tint: Color,
    count: Int? = null,
    highlighted: Boolean,
    showLiveDot: Boolean = false,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val p = RcTheme.palette
    Row(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .rcSurface(RcTheme.style.buttonShape, highlighted = highlighted)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (showLiveDot) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(p.success, CircleShape),
            )
        }
        Icon(
            imageVector = icon,
            contentDescription = if (compact) label else null,
            tint = tint,
            modifier = Modifier.size(if (compact) 18.dp else 16.dp),
        )
        if (compact) return@Row
        Text(
            text = label,
            color = tint,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
        if (count != null) {
            Text(
                text = count.toString(),
                color = p.textMuted,
                fontSize = 11.sp,
                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
            )
        }
    }
}

@Composable
private fun EmptyLibraryCard(message: String, onPickLocalFiles: (() -> Unit)?) {
    val p = RcTheme.palette
    // Without a picker action the card is plain text, so it does not look tappable.
    MediaCard(interaction = if (onPickLocalFiles != null) Modifier.clickable(onClick = onPickLocalFiles) else Modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Rounded.Movie, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(22.dp))
            Text(message, color = p.textMuted, fontSize = 13.sp, modifier = Modifier.weight(1f))
            if (onPickLocalFiles != null) {
                Icon(Icons.Rounded.Add, contentDescription = "Add videos", tint = p.accent, modifier = Modifier.size(20.dp))
            }
        }
    }
}

internal fun libraryColumnsFor(viewMode: BrowserViewMode, widthDp: Int): Int? = when (viewMode) {
    BrowserViewMode.ADAPTIVE -> null
    BrowserViewMode.LARGE_ICONS -> iconColumns(widthDp, fit = 260, preferred = 2, smallest = 140)
    BrowserViewMode.MEDIUM_ICONS -> iconColumns(widthDp, fit = 180, preferred = 3, smallest = 100)
    BrowserViewMode.SMALL_ICONS -> iconColumns(widthDp, fit = 140, preferred = 4, smallest = 80)
    BrowserViewMode.TILES -> maxOf(1, widthDp / 340)
    BrowserViewMode.LIST, BrowserViewMode.DETAILS, BrowserViewMode.CONTENT -> 1
}

private fun LazyGridScope.folderRows(
    folders: List<LocalFolderSummary>,
    onOpenFolder: (String) -> Unit,
    viewMode: BrowserViewMode,
) {
    val rowMode = viewMode in setOf(BrowserViewMode.LIST, BrowserViewMode.DETAILS, BrowserViewMode.CONTENT)
    val render: @Composable (LocalFolderSummary) -> Unit = { folder ->
        val p = RcTheme.palette
        val videoLabel = if (folder.videoCount == 1) "1 video" else "${folder.videoCount} videos"
        MediaCard(interaction = Modifier.clickable { onOpenFolder(folder.path) }) {
            if (rowMode) {
                Row(
                    modifier = Modifier.heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FolderIcon()
                    Column(Modifier.weight(1f)) {
                        VideoTitle(folder.displayName)
                        FolderDetails(videoLabel, folder.watchedCount)
                    }
                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(20.dp))
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 118.dp).padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FolderIcon(large = true)
                    VideoTitle(folder.displayName)
                    FolderDetails(videoLabel, folder.watchedCount)
                }
            }
        }
    }
    if (rowMode) {
        items(folders, key = { "folder:${it.path}" }, span = { GridItemSpan(maxLineSpan) }, contentType = { "folder" }) { render(it) }
    } else {
        items(folders, key = { "folder:${it.path}" }, contentType = { "folder" }) { render(it) }
    }
}

@Composable
private fun FolderIcon(large: Boolean = false) {
    val p = RcTheme.palette
    Box(
        modifier = Modifier
            .size(if (large) 48.dp else 42.dp)
            .clip(RcTheme.style.innerShape)
            .background(p.accent.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Folder, contentDescription = null, tint = p.accent, modifier = Modifier.size(if (large) 26.dp else 22.dp))
    }
}

@Composable
private fun FolderDetails(videoLabel: String, watchedCount: Int) {
    val p = RcTheme.palette
    Text(
        text = "$videoLabel · $watchedCount watched",
        color = p.textMuted,
        fontSize = 12.sp,
        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun rememberVideoSections(videos: List<VideoItem>, mode: BrowserGroupMode) =
    remember(videos, mode) { BrowserPresentationOrdering.groupVideos(videos, mode) }

private fun LazyGridScope.videoRows(
    sections: List<BrowserSection<VideoItem>>,
    viewModel: LibraryViewModel,
    onOpenPlayer: () -> Unit,
    recent: Boolean,
    importedUris: Set<String>,
    onRequestRemove: (String) -> Unit,
    presentation: BrowserPresentation = BrowserPresentation(),
    tmdbLibraryService: TmdbLibraryService? = null,
    tmdbArtworkEnabled: Boolean = false,
    artworkRestoreRevision: Int = 0,
    onHideArtwork: ((VideoItem) -> Unit)? = null,
    onArtworkHidden: () -> Unit = {},
    entrance: RcEntrance? = null,
) {
    val effective = if (recent) {
        BrowserPresentation(viewMode = BrowserViewMode.ADAPTIVE)
    } else presentation
    val onScreen by lazy { sections.flatMap { it.items } }
    val rowMode = effective.viewMode in setOf(BrowserViewMode.LIST, BrowserViewMode.DETAILS, BrowserViewMode.CONTENT)
    sections.forEachIndexed { sectionIndex, section ->
        section.title?.let { title ->
            fullRow {
                Text(
                    text = "$title · ${section.items.size}",
                    color = RcTheme.palette.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth().padding(top = 9.dp, bottom = 2.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (rowMode) {
            items(section.items, key = { it.id }, span = { GridItemSpan(maxLineSpan) }, contentType = { effective.viewMode }) { video ->
                VideoBrowseRow(
                    video = video,
                    viewMode = effective.viewMode,
                    recent = recent,
                    onPlay = {
                        viewModel.playVideo(video, onScreen)
                        onOpenPlayer()
                    },
                    onQueue = { viewModel.enqueueVideo(video) },
                    onRemoveFromLibrary = if (video.uri in importedUris) {
                        { onRequestRemove(video.uri) }
                    } else null,
                )
            }
        } else {
            itemsIndexed(section.items, key = { _, it -> it.id }, contentType = { _, _ -> effective.viewMode }) { index, video ->
                val rise = entrance?.let { Modifier.rcEnter(it, index + 2) } ?: Modifier
                val onPlay = {
                    viewModel.playVideo(video, onScreen)
                    onOpenPlayer()
                }
                val onQueue = { viewModel.enqueueVideo(video) }
                if (effective.viewMode == BrowserViewMode.TILES) {
                    VideoTileCard(
                        video,
                        recent,
                        onPlay,
                        onQueue,
                        onRemoveFromLibrary = if (video.uri in importedUris) {
                            { onRequestRemove(video.uri) }
                        } else null,
                    )
                } else {
                    TmdbLibraryArtwork(
                        video = video,
                        service = tmdbLibraryService,
                        enabled = tmdbArtworkEnabled,
                        restoreRevision = artworkRestoreRevision,
                        onHideArtwork = onHideArtwork,
                        onArtworkHidden = onArtworkHidden,
                    ) { posterUrl, onDetails, onPosterError ->
                        val context = LocalContext.current
                        val cardDetails = listOfNotNull(
                            video.sizeBytes.takeIf { it > 0L }
                                ?.let { Formatter.formatShortFileSize(context, it) },
                            video.dateAddedEpochMs.takeIf { it > 0L }
                                ?.let { "Added ${DateFormat.getDateInstance(DateFormat.SHORT).format(Date(it))}" },
                        ).joinToString(" · ").ifBlank { null }
                        PosterCard(
                            modifier = rise,
                            title = video.title,
                            subtitle = if (recent && video.lastPositionMs > 0L) {
                                "Resume ${timestamp(video.lastPositionMs)}"
                            } else recentlyPlayedLabel(video),
                            subtitleIsMetadata = !(recent && video.lastPositionMs > 0L),
                            duration = video.durationMs.takeIf { it > 0L }?.let(::timestamp),
                            details = cardDetails,
                            progress = EpisodeOrdering.watchProgressFraction(video).takeIf { it > 0.02f },
                            watched = EpisodeOrdering.isWatched(video),
                            resolution = video.resolutionLabel,
                            hdr = video.isHdrCandidate,
                            onPlay = onPlay,
                            onQueue = onQueue,
                            onDetails = onDetails,
                            onRemoveFromLibrary = if (video.uri in importedUris) {
                                { onRequestRemove(video.uri) }
                            } else null,
                            thumbnail = {
                                if (posterUrl != null) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(LocalContext.current)
                                            .data(posterUrl)
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = video.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                        onError = { onPosterError() },
                                    )
                                } else {
                                    CoilVideoBackdrop(video = video)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoTileCard(
    video: VideoItem,
    recent: Boolean,
    onPlay: () -> Unit,
    onQueue: () -> Unit,
    onRemoveFromLibrary: (() -> Unit)? = null,
) {
    val p = RcTheme.palette
    val context = LocalContext.current
    var removeMenuExpanded by remember { mutableStateOf(false) }
    MediaCard(interaction = Modifier.clickable(onClick = onPlay)) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 78.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier.size(width = 62.dp, height = 58.dp).clip(RcTheme.style.innerShape),
            ) {
                CoilVideoBackdrop(video)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                VideoTitle(video.title)
                Text(
                    text = listOfNotNull(
                        video.durationMs.takeIf { it > 0L }?.let(::timestamp),
                        video.resolutionLabel,
                        video.sizeBytes.takeIf { it > 0L }?.let { Formatter.formatShortFileSize(context, it) },
                        video.dateAddedEpochMs.takeIf { it > 0L }
                            ?.let { "Added ${DateFormat.getDateInstance(DateFormat.SHORT).format(Date(it))}" },
                        if (recent && video.lastPositionMs > 0L) "Resume" else null,
                    ).joinToString(" · "),
                    color = p.textMuted,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                recentlyPlayedLabel(video)?.let { played ->
                    Text(
                        text = played,
                        color = p.textMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onQueue, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add ${video.title} to queue", tint = p.textMuted, modifier = Modifier.size(18.dp))
            }
            if (onRemoveFromLibrary != null) {
                Box {
                    IconButton(
                        onClick = { removeMenuExpanded = true },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(Icons.Rounded.MoreVert, "More options for ${video.title}", tint = p.textMuted, modifier = Modifier.size(18.dp))
                    }
                    androidx.compose.material3.DropdownMenu(
                        expanded = removeMenuExpanded,
                        onDismissRequest = { removeMenuExpanded = false },
                    ) {
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text("Remove from library") },
                            onClick = {
                                removeMenuExpanded = false
                                onRemoveFromLibrary()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoBrowseRow(
    video: VideoItem,
    viewMode: BrowserViewMode,
    recent: Boolean,
    onPlay: () -> Unit,
    onQueue: () -> Unit,
    onRemoveFromLibrary: (() -> Unit)? = null,
) {
    val p = RcTheme.palette
    val context = LocalContext.current
    var removeMenuExpanded by remember { mutableStateOf(false) }
    val duration = video.durationMs.takeIf { it > 0L }?.let(::timestamp)
    val size = video.sizeBytes.takeIf { it > 0L }?.let { Formatter.formatShortFileSize(context, it) }
    val added = video.dateAddedEpochMs.takeIf { it > 0L }
        ?.let { "Added ${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it))}" }
    val detail = listOfNotNull(
        duration,
        video.resolutionLabel,
        size,
        added,
        if (video.isHdrCandidate) "HDR" else null,
    )
        .joinToString(" · ")
    val showPreview = viewMode == BrowserViewMode.CONTENT

    MediaCard(interaction = Modifier.clickable(onClick = onPlay)) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = if (showPreview) 88.dp else 60.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (showPreview) {
                Box(
                    modifier = Modifier.size(width = 112.dp, height = 72.dp)
                        .clip(RcTheme.style.innerShape),
                ) {
                    CoilVideoBackdrop(video = video)
                }
            } else {
                Box(
                    modifier = Modifier.size(42.dp)
                        .clip(RcTheme.style.innerShape)
                        .background(p.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Movie, null, tint = p.accent, modifier = Modifier.size(22.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                VideoTitle(video.title)
                Text(
                    text = when {
                        recent && video.lastPositionMs > 0L -> "Resume · ${timestamp(video.lastPositionMs)}${if (detail.isNotBlank()) " · $detail" else ""}"
                        viewMode == BrowserViewMode.DETAILS -> listOfNotNull(detail, video.folderPath?.substringAfterLast('/')?.substringAfterLast('\\')).joinToString(" · ")
                        else -> detail.ifBlank { "Local video" }
                    },
                    color = p.textMuted,
                    fontSize = if (viewMode == BrowserViewMode.DETAILS || showPreview) 12.sp else 11.sp,
                    maxLines = if (viewMode == BrowserViewMode.DETAILS || showPreview) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                recentlyPlayedLabel(video)?.let { played ->
                    Text(
                        text = played,
                        color = p.textMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onQueue, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = "Add ${video.title} to queue", tint = p.textMuted)
            }
            if (onRemoveFromLibrary != null) {
                Box {
                    IconButton(
                        onClick = { removeMenuExpanded = true },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "More options for ${video.title}", tint = p.textMuted)
                    }
                    androidx.compose.material3.DropdownMenu(
                        expanded = removeMenuExpanded,
                        onDismissRequest = { removeMenuExpanded = false },
                    ) {
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text("Remove from library") },
                            onClick = {
                                removeMenuExpanded = false
                                onRemoveFromLibrary()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun VideoTitle(title: String) {
    Text(
        text = title,
        color = RcTheme.palette.textPrimary,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun BoxScope.CoilVideoBackdrop(
    video: VideoItem,
) {
    PosterVideoThumbnail(
        videoUri = video.uri,
        sourceType = video.sourceType,
        contentDescription = null,
        modifier = Modifier.fillMaxSize(),
    )
}

private fun timestamp(ms: Long): String {
    val seconds = (ms / 1000L).coerceAtLeast(0L)
    if (seconds < 3600L) return String.format(Locale.ROOT, "%02d:%02d", seconds / 60L, seconds % 60L)
    return String.format(
        Locale.ROOT,
        "%02d:%02d:%02d",
        seconds / 3600L,
        (seconds / 60L) % 60L,
        seconds % 60L,
    )
}

private fun recentlyPlayedLabel(video: VideoItem): String? = video.lastPlayedEpochMs.takeIf { it > 0L }
    ?.let { "Played ${DateFormat.getDateInstance(DateFormat.SHORT).format(Date(it))}" }
