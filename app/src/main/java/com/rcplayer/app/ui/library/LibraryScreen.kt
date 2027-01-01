package com.rcplayer.app.ui.library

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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.UploadFile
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.rcplayer.app.platform.parseVideoLink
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
import coil3.video.VideoFrameDecoder
import coil3.video.videoFrameMillis
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.model.BrowserGroupMode
import com.rcplayer.app.core.model.BrowserPresentation
import com.rcplayer.app.core.model.BrowserPresentationOrdering
import com.rcplayer.app.core.model.BrowserSection
import com.rcplayer.app.core.model.BrowserViewMode
import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.SmbShareConfig
import com.rcplayer.app.core.model.VideoItem
import com.rcplayer.app.data.library.EpisodeOrdering
import com.rcplayer.app.data.library.TmdbLibraryService
import com.rcplayer.app.ui.adaptive.rememberDeviceLayoutProfile
import com.rcplayer.app.ui.components.RcBrandLogo
import com.rcplayer.app.ui.components.BrowserOptionsButton
import com.rcplayer.app.ui.components.poster.PosterCard
import com.rcplayer.app.ui.components.rcFocusableRing
import java.text.DateFormat
import java.util.Date
import java.util.Locale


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
            imageVector = Icons.Default.PlayArrow,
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
            imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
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
    onOpenSmbBrowser: (SmbShareConfig?) -> Unit,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenLink: (String) -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val p = RcTheme.palette
    val haptics = LocalHapticFeedback.current
    val pullToRefreshState = rememberPullToRefreshState()
    var searching by rememberSaveable { mutableStateOf(state.searchQuery.isNotEmpty()) }
    var showLinkDialog by rememberSaveable { mutableStateOf(false) }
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

    val sections = rememberVideoSections(state.localVideos, state.presentation.groupBy)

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
            // 1. Header
            fullRow {
                RcScreenHeader(
                    title = "RC Player",
                    leading = { RcBrandLogo(size = 34.dp) },
                ) {
                    IconButton(
                        onClick = {
                            searching = !searching
                            if (!searching) viewModel.onSearchQueryChange("")
                        },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = if (searching) Icons.Default.Close else Icons.Default.Search,
                            contentDescription = if (searching) "Close search" else "Search library",
                            tint = if (searching) p.accent else p.textPrimary,
                        )
                    }
                    IconButton(
                        onClick = onPickLocalFiles,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add local videos",
                            tint = p.accent,
                        )
                    }
                    IconButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            viewModel.refresh()
                        },
                        enabled = !state.isRefreshing,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh library",
                            tint = if (state.isRefreshing) p.textMuted.copy(alpha = 0.4f) else p.textPrimary,
                        )
                    }
                }
            }

            fullRow {
                AnimatedVisibility(
                    visible = searching,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Box(Modifier.padding(bottom = 2.dp)) {
                        MediaFilter(state.searchQuery, "Search videos & titles", viewModel::onSearchQueryChange)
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

            // Keep the home focused on browsing; recent playback stays as small item metadata.
            if (!searching) {
                // 2. Slim Quick Sources Strip
                fullRow {
                    QuickSourcesStrip(
                        localCount = state.totalLocalVideoCount,
                        savedShares = state.savedShares,
                        onOpenLocal = onPickLocalFiles,
                        onOpenNetwork = { onOpenSmbBrowser(state.savedShares.firstOrNull()) },
                        onImportVideo = onPickLocalFiles,
                        onOpenLink = { showLinkDialog = true },
                    )
                }
            }

            // 3. Compact Library Controls
            fullRow {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (state.folderViewEnabled && state.selectedFolder == null && !searching) "Folders" else "Library",
                        color = p.textPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    BrowserOptionsButton(
                        presentation = state.presentation,
                        sortFields = BrowserPresentationOrdering.localSortFields,
                        groupModes = BrowserPresentationOrdering.localGroupModes,
                        folderViewEnabled = state.folderViewEnabled,
                        onToggleFolderView = viewModel::toggleFolderView,
                        onSortFieldSelected = { viewModel.setPresentation(state.presentation.copy(sortField = it)) },
                        onSortOrderSelected = { viewModel.setPresentation(state.presentation.copy(sortOrder = it)) },
                        onGroupModeSelected = { viewModel.setPresentation(state.presentation.copy(groupBy = it)) },
                        onViewModeSelected = { viewModel.setPresentation(state.presentation.copy(viewMode = it)) },
                    )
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
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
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
                            message = "No local folders yet. Tap + to add videos.",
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
                        message = if (state.searchQuery.isNotBlank()) "No matching videos found." else "No local videos yet. Tap + to add files.",
                        onPickLocalFiles = onPickLocalFiles,
                    )
                }
            } else {
                videoRows(
                    sections,
                    viewModel,
                    onOpenPlayer,
                    recent = false,
                    importedUris = state.importedUris,
                    presentation = state.presentation,
                    tmdbLibraryService = tmdbLibraryService,
                    tmdbArtworkEnabled = state.tmdbArtworkEnabled,
                )
            }
        }
    }
}

@Composable
internal fun MediaFilter(value: String, hint: String, change: (String) -> Unit) {
    val p = RcTheme.palette
    OutlinedTextField(
        value = value,
        onValueChange = change,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        placeholder = { Text(hint, color = p.textMuted, fontSize = 13.sp) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = p.textMuted) },
        trailingIcon = if (value.isNotEmpty()) {
            {
                IconButton(onClick = { change("") }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Clear search", tint = p.textMuted)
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
    MediaGrid(modifier, posters = true) {
        fullRow { RcScreenHeader(title = "Recent") }
        if (state.recentVideos.isEmpty()) {
            fullRow {
                MediaCard {
                    Text("Nothing watched recently.", color = p.textMuted, fontSize = 13.sp)
                }
            }
        } else {
            videoRows(sections, viewModel, onOpenPlayer, recent = true, importedUris = state.importedUris)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickSourcesStrip(
    localCount: Int,
    savedShares: List<SmbShareConfig>,
    onOpenLocal: () -> Unit,
    onOpenNetwork: () -> Unit,
    onImportVideo: () -> Unit,
    onOpenLink: () -> Unit,
) {
    val p = RcTheme.palette
    val share = savedShares.firstOrNull()
    // Wraps rather than scrolls, so no source is hidden off the edge of a narrow screen.
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SourcePill(
            label = "Device ($localCount)",
            icon = Icons.Default.Smartphone,
            tint = p.textPrimary,
            highlighted = false,
            onClick = onOpenLocal,
        )
        SourcePill(
            label = share?.displayName ?: "Network Shares",
            icon = Icons.Default.Lan,
            tint = if (share != null) p.accent else p.textPrimary,
            highlighted = share != null,
            showLiveDot = share != null,
            onClick = onOpenNetwork,
        )
        SourcePill(
            label = "Files & Cloud",
            icon = Icons.Default.UploadFile,
            tint = p.accent,
            highlighted = false,
            onClick = onImportVideo,
        )
        SourcePill(
            label = "Open Link",
            icon = Icons.Default.Link,
            tint = p.textPrimary,
            highlighted = false,
            onClick = onOpenLink,
        )
    }
}

@Composable
private fun OpenLinkDialog(onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val link = parseVideoLink(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Open a video link") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("http or https link") },
                supportingText = {
                    Text("Direct video files, HLS streams (.m3u8), or .m3u playlists of video links.")
                },
                singleLine = true,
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
    highlighted: Boolean,
    showLiveDot: Boolean = false,
    onClick: () -> Unit,
) {
    val p = RcTheme.palette
    Row(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .rcSurface(RcTheme.style.buttonShape, highlighted = highlighted)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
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
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = label,
            color = tint,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
    }
}

@Composable
private fun EmptyLibraryCard(message: String, onPickLocalFiles: () -> Unit) {
    val p = RcTheme.palette
    MediaCard(interaction = Modifier.clickable(onClick = onPickLocalFiles)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Default.Movie, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(22.dp))
            Text(message, color = p.textMuted, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Icon(Icons.Default.Add, contentDescription = "Add videos", tint = p.accent, modifier = Modifier.size(20.dp))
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
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(20.dp))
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
        Icon(Icons.Default.Folder, contentDescription = null, tint = p.accent, modifier = Modifier.size(if (large) 26.dp else 22.dp))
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
    presentation: BrowserPresentation = BrowserPresentation(),
    tmdbLibraryService: TmdbLibraryService? = null,
    tmdbArtworkEnabled: Boolean = false,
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
                        { viewModel.removeImportedUri(video.uri) }
                    } else null,
                )
            }
        } else {
            items(section.items, key = { it.id }, contentType = { effective.viewMode }) { video ->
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
                            { viewModel.removeImportedUri(video.uri) }
                        } else null,
                    )
                } else {
                    TmdbLibraryArtwork(video, tmdbLibraryService, tmdbArtworkEnabled) { posterUrl, onDetails, onPosterError ->
                        PosterCard(
                            title = video.title,
                            subtitle = if (recent && video.lastPositionMs > 0L) {
                                "Resume ${timestamp(video.lastPositionMs)}"
                            } else recentlyPlayedLabel(video),
                            subtitleIsMetadata = !(recent && video.lastPositionMs > 0L),
                            duration = video.durationMs.takeIf { it > 0L }?.let(::timestamp),
                            progress = EpisodeOrdering.watchProgressFraction(video).takeIf { it > 0.02f },
                            watched = EpisodeOrdering.isWatched(video),
                            resolution = video.resolutionLabel,
                            hdr = video.isHdrCandidate,
                            onPlay = onPlay,
                            onQueue = onQueue,
                            onDetails = onDetails,
                            onRemoveFromLibrary = if (video.uri in importedUris) {
                                { viewModel.removeImportedUri(video.uri) }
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
                                    CoilVideoBackdrop(video = video, placeholderIconSize = 28.dp)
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
                CoilVideoBackdrop(video, placeholderIconSize = 22.dp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                VideoTitle(video.title)
                Text(
                    text = listOfNotNull(
                        video.durationMs.takeIf { it > 0L }?.let(::timestamp),
                        video.resolutionLabel,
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
                Icon(Icons.AutoMirrored.Filled.PlaylistAdd, "Add ${video.title} to queue", tint = p.textMuted, modifier = Modifier.size(18.dp))
            }
            if (onRemoveFromLibrary != null) {
                Box {
                    IconButton(
                        onClick = { removeMenuExpanded = true },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(Icons.Default.MoreVert, "More options for ${video.title}", tint = p.textMuted, modifier = Modifier.size(18.dp))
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
        ?.let { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it)) }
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
                    CoilVideoBackdrop(video = video, placeholderIconSize = 24.dp)
                }
            } else {
                Box(
                    modifier = Modifier.size(42.dp)
                        .clip(RcTheme.style.innerShape)
                        .background(p.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.Movie, null, tint = p.accent, modifier = Modifier.size(22.dp))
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
                Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = "Add ${video.title} to queue", tint = p.textMuted)
            }
            if (onRemoveFromLibrary != null) {
                Box {
                    IconButton(
                        onClick = { removeMenuExpanded = true },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(Icons.Default.MoreVert, contentDescription = "More options for ${video.title}", tint = p.textMuted)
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
    placeholderIconSize: androidx.compose.ui.unit.Dp,
) {
    val p = RcTheme.palette
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF141922), Color(0xFF0A0D12)),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Default.Movie,
            contentDescription = null,
            tint = p.textMuted.copy(alpha = 0.42f),
            modifier = Modifier.size(placeholderIconSize),
        )
    }
    if (video.sourceType == MediaSourceType.LOCAL && video.uri.isNotBlank()) {
        val context = LocalContext.current
        val request = remember(context, video.uri) {
            ImageRequest.Builder(context)
                .data(video.uri)
                .videoFrameMillis(2_000L)
                .decoderFactory(VideoFrameDecoder.Factory())
                .crossfade(true)
                .build()
        }
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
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
