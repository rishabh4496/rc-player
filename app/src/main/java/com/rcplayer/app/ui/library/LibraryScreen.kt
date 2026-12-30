package com.rcplayer.app.ui.library

import android.content.res.Configuration
import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.model.SmbShareConfig
import com.rcplayer.app.data.library.EpisodeOrdering
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.VideoItem
import com.rcplayer.app.ui.adaptive.rememberDeviceLayoutProfile
import com.rcplayer.app.ui.components.RcBrandLogo
import com.rcplayer.app.ui.components.rcFocusableRing
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun MediaGrid(modifier: Modifier, content: LazyGridScope.() -> Unit) {
    val layout = rememberDeviceLayoutProfile()
    val p = RcTheme.palette
    val s = RcTheme.style
    LazyVerticalGrid(
        columns = GridCells.Fixed(layout.gridColumns),
        modifier = modifier.fillMaxSize().background(Brush.verticalGradient(listOf(p.canvasStart, p.canvasEnd))),
        contentPadding = PaddingValues(layout.contentHorizontalPadding),
        verticalArrangement = Arrangement.spacedBy(if (s.compactDensity) 7.dp else layout.cardSpacing),
        horizontalArrangement = Arrangement.spacedBy(if (s.compactDensity) 8.dp else layout.cardSpacing),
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
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val shape = RoundedCornerShape(s.cardCornerRadius)
    val border = if (highlighted) p.accent.copy(alpha = s.borderHighlightAlpha) else p.border
    val fill = (if (highlighted) p.cardElevated else p.card).copy(alpha = s.cardAlpha)
    Column(
        modifier
            .rcFocusableRing(s.cardCornerRadius, addFocusable = false)
            .clip(shape)
            .background(fill)
            .border(s.cardBorderWidth, border, shape)
            .padding(if (s.compactDensity) 8.dp else 10.dp),
        verticalArrangement = Arrangement.spacedBy(if (s.compactDensity) 5.dp else 8.dp),
        content = content,
    )
}

@Composable
internal fun PlaybackActions(play: () -> Unit, enqueue: () -> Unit) {
    val p = RcTheme.palette
    TextButton(onClick = play, contentPadding = PaddingValues(6.dp), modifier = Modifier.widthIn(48.dp, 56.dp)) {
        Text("PLAY", color = p.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
    TextButton(onClick = enqueue, contentPadding = PaddingValues(4.dp), modifier = Modifier.width(48.dp)) {
        Text("+ Q", color = p.secondaryAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeLibraryScreen(
    viewModel: LibraryViewModel,
    onPickLocalFiles: () -> Unit,
    onOpenSmbBrowser: (SmbShareConfig?) -> Unit,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val p = RcTheme.palette
    val haptics = LocalHapticFeedback.current
    val pullToRefreshState = rememberPullToRefreshState()
    var searching by rememberSaveable { mutableStateOf(state.searchQuery.isNotEmpty()) }
    LaunchedEffect(viewModel) { viewModel.refresh() }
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
        MediaGrid(Modifier.fillMaxSize()) {
        fullRow {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RcBrandLogo(size = 38.dp)
                Text("RC Player", Modifier.weight(1f).padding(start = 10.dp), color = p.textPrimary,
                    fontSize = 21.sp, fontWeight = FontWeight.Bold)
                IconButton(onClick = {
                    searching = !searching
                    if (!searching) viewModel.onSearchQueryChange("")
                }) {
                    Icon(if (searching) Icons.Default.Close else Icons.Default.Search,
                        if (searching) "Close search" else "Search", tint = p.textPrimary)
                }
                IconButton(onClick = onPickLocalFiles) {
                    Icon(Icons.Default.Add, "Pick local files", tint = p.accent)
                }
            }
        }
        if (searching) fullRow {
            MediaFilter(state.searchQuery, "Search videos", viewModel::onSearchQueryChange)
        }
        if (state.isRefreshing) fullRow { LinearProgressIndicator(Modifier.fillMaxWidth(), color = p.accent, trackColor = p.border) }
        if (!searching) {
            state.continueWatching?.let { video ->
                fullRow {
                    MediaCard(Modifier.clickable {
                        viewModel.playVideo(video, state.recentVideos)
                        onOpenPlayer()
                    }, highlighted = true) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Thumbnail(video, state.thumbnails[video.id], viewModel, large = true)
                            Column(Modifier.weight(1f)) {
                                Text("RESUME · ${timestamp(video.lastPositionMs)}", color = p.accent,
                                    fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                VideoTitle(video.title)
                                val source = if (video.sourceType == MediaSourceType.LOCAL) "Device Storage"
                                    else state.savedShares.find { it.id == video.smbShareId }?.displayName ?: "SMB"
                                Text(source, color = p.textMuted, fontSize = 12.sp)
                            }
                        }
                        if (video.durationMs > 0) LinearProgressIndicator(
                            progress = { video.lastPositionMs.toFloat() / video.durationMs },
                            modifier = Modifier.fillMaxWidth(), color = p.accent, trackColor = p.border,
                        )
                    }
                }
            }
            fullRow {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Sources", Modifier.weight(1f), color = p.textPrimary, fontWeight = FontWeight.Bold)
                    TextButton(onClick = { onOpenSmbBrowser(null) }) { Text("SCAN LAN", color = p.accent) }
                }
            }
            fullRow {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.height(IntrinsicSize.Min)) {
                    MediaCard(Modifier.weight(1f).fillMaxHeight().clickable(onClick = onPickLocalFiles)) {
                        VideoTitle("Device Storage")
                        Text("${state.totalLocalVideoCount} videos · Pick files", color = p.textMuted, fontSize = 12.sp)
                    }
                    val share = state.savedShares.firstOrNull()
                    MediaCard(Modifier.weight(1f).fillMaxHeight().clickable { onOpenSmbBrowser(share) }, share != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (share != null) Text("●  ", color = p.success, fontSize = 11.sp)
                            VideoTitle(share?.displayName ?: "Local Network")
                        }
                        Text(if (share == null) "SMB · DLNA · FTP · Wi-Fi" else "Network · ${state.savedShares.size} saved",
                            color = p.textMuted, fontSize = 12.sp)
                    }
                }
            }
        }
        fullRow {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Videos", Modifier.weight(1f), color = p.textPrimary, fontWeight = FontWeight.Bold)
                ViewModePill(
                    folderViewEnabled = state.folderViewEnabled,
                    onToggle = viewModel::toggleFolderView,
                )
                TextButton(onClick = viewModel::toggleSort, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                    Text(if (state.sortByName) "SORT · A–Z" else "SORT ▾", color = p.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(p.card.copy(alpha = RcTheme.style.cardAlpha))
                        .border(RcTheme.style.cardBorderWidth, p.border, RoundedCornerShape(10.dp))
                        .clickable(onClick = viewModel::closeFolder)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "All Folders", tint = p.accent, modifier = Modifier.size(16.dp))
                    Text("All Folders / $folderName", color = p.textPrimary, fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (showFolders) {
            if (state.folders.isEmpty() && !state.isRefreshing) {
                fullRow {
                    MediaCard(Modifier.clickable(onClick = onPickLocalFiles)) {
                        Text("No local videos · Tap + to pick files", color = p.textMuted, fontSize = 13.sp)
                    }
                }
            } else {
                folderRows(state.folders, onOpenFolder = viewModel::openFolder)
            }
        } else if (state.localVideos.isEmpty() && !state.isRefreshing) {
            fullRow {
                MediaCard(Modifier.clickable(onClick = onPickLocalFiles)) {
                    Text(
                        if (state.searchQuery.isNotBlank()) "No matching videos" else "No local videos · Tap + to pick files",
                        color = p.textMuted,
                        fontSize = 13.sp,
                    )
                }
            }
        } else {
            videoRows(state.localVideos, state, viewModel, onOpenPlayer, recent = false)
        }
        }
    }
}

@Composable
internal fun MediaFilter(value: String, hint: String, change: (String) -> Unit) {
    val p = RcTheme.palette
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), singleLine = true,
        placeholder = { Text(hint, color = p.textMuted) },
        leadingIcon = { Icon(Icons.Default.Search, null, tint = p.textMuted) },
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = p.textPrimary, unfocusedTextColor = p.textPrimary,
            focusedBorderColor = p.accent, unfocusedBorderColor = p.border, cursorColor = p.accent,
        ))
}

@Composable
fun RecentScreen(
    viewModel: LibraryViewModel,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    MediaGrid(modifier) {
        fullRow { Text("Recent", color = RcTheme.palette.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
        if (state.recentVideos.isEmpty()) {
            fullRow {
                MediaCard {
                    Text("No recent videos", color = RcTheme.palette.textMuted, fontSize = 13.sp)
                }
            }
        } else {
            videoRows(state.recentVideos, state, viewModel, onOpenPlayer, recent = true)
        }
    }
}

@Composable
private fun ViewModePill(folderViewEnabled: Boolean, onToggle: () -> Unit) {
    val p = RcTheme.palette
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier
            .clip(shape)
            .background(p.card)
            .border(1.dp, p.border, shape)
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ViewModeSegment("Folders", selected = folderViewEnabled) { if (!folderViewEnabled) onToggle() }
        ViewModeSegment("List", selected = !folderViewEnabled) { if (folderViewEnabled) onToggle() }
    }
}

@Composable
private fun ViewModeSegment(label: String, selected: Boolean, onClick: () -> Unit) {
    val p = RcTheme.palette
    Text(
        label,
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) p.accent.copy(alpha = 0.2f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        color = if (selected) p.accent else p.textMuted,
        fontSize = 11.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
    )
}

private fun LazyGridScope.folderRows(
    folders: List<LocalFolderSummary>,
    onOpenFolder: (String) -> Unit,
) {
    items(folders, key = { "folder:${it.path}" }) { folder ->
        val p = RcTheme.palette
        val videoLabel = if (folder.videoCount == 1) "1 video" else "${folder.videoCount} videos"
        MediaCard(Modifier.clickable { onOpenFolder(folder.path) }) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(RcTheme.style.buttonCornerRadius))
                        .background(p.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.Folder, null, tint = p.accent, modifier = Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f)) {
                    VideoTitle(folder.displayName)
                    Text("$videoLabel · ${folder.watchedCount} watched", color = p.textMuted, fontSize = 12.sp)
                }
                Icon(Icons.Default.ChevronRight, null, tint = p.textMuted, modifier = Modifier.size(18.dp))
            }
        }
    }
}

private fun LazyGridScope.videoRows(
    videos: List<VideoItem>,
    state: LibraryUiState,
    viewModel: LibraryViewModel,
    onOpenPlayer: () -> Unit,
    recent: Boolean,
) {
    items(videos, key = { it.id }) { video ->
        val p = RcTheme.palette
        val compactGrid = rememberDeviceLayoutProfile().gridColumns >= 2
        MediaCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Thumbnail(video, state.thumbnails[video.id], viewModel)
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    VideoTitle(video.title)
                    val details = listOfNotNull(video.resolutionLabel,
                        video.durationMs.takeIf { it > 0 }?.let(::timestamp)).joinToString(" · ")
                    if (details.isNotEmpty()) Text(details, color = p.textMuted, fontSize = 11.sp)
                    if (recent && video.lastPositionMs > 0) {
                        Text(timestamp(video.lastPositionMs), Modifier.background(p.cardElevated, RoundedCornerShape(5.dp))
                            .padding(horizontal = 5.dp), color = p.accent, fontSize = 11.sp)
                    }
                }
                if (!compactGrid) {
                    PlaybackActions({
                        viewModel.playVideo(video, videos)
                        onOpenPlayer()
                    }, { viewModel.enqueueVideo(video) })
                }
            }
            if (compactGrid) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    PlaybackActions({
                        viewModel.playVideo(video, videos)
                        onOpenPlayer()
                    }, { viewModel.enqueueVideo(video) })
                }
            }
        }
    }
}

@Composable
internal fun VideoTitle(title: String) {
    Text(title, color = RcTheme.palette.textPrimary, fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Thumbnail(video: VideoItem, bytes: ByteArray?, vm: LibraryViewModel, large: Boolean = false) {
    val p = RcTheme.palette
    LaunchedEffect(vm, video.id) { vm.requestThumbnail(video) }
    val bitmap by produceState<ImageBitmap?>(null, bytes) {
        value = bytes?.let { withContext(Dispatchers.Default) {
            BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap()
        } }
    }
    val thumbWidth = when {
        large -> 108.dp
        RcTheme.style.largePosterThumbnails -> 96.dp
        else -> 72.dp
    }
    val progress = EpisodeOrdering.watchProgressFraction(video)
    val watched = EpisodeOrdering.isWatched(video)
    Box(Modifier.width(thumbWidth).aspectRatio(1.55f)
        .clip(RoundedCornerShape(RcTheme.style.buttonCornerRadius))
        .background(Brush.linearGradient(listOf(p.border, p.cardElevated))),
        contentAlignment = Alignment.Center) {
        bitmap?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (large || bitmap == null) Icon(Icons.Default.PlayArrow, null, tint = p.textPrimary)
        if (watched) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(p.success),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Check, "Watched", tint = p.onAccent, modifier = Modifier.size(12.dp))
            }
        }
        if (video.isHdrCandidate) Text(
            "HDR?",
            Modifier
                .align(Alignment.BottomEnd)
                .padding(bottom = if (progress > 0.02f) 3.dp else 0.dp)
                .background(p.accent)
                .padding(horizontal = 3.dp),
            color = p.onAccent,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
        )
        if (progress > 0.02f) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color.Black.copy(alpha = 0.5f)),
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progress)
                        .background(p.accent),
                )
            }
        }
    }
}

private fun timestamp(ms: Long): String {
    val seconds = ms / 1000
    return String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
}
