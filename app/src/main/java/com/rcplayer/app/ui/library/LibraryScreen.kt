package com.rcplayer.app.ui.library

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
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.SmbShareConfig
import com.rcplayer.app.core.model.VideoItem
import com.rcplayer.app.data.library.EpisodeOrdering
import com.rcplayer.app.ui.adaptive.rememberDeviceLayoutProfile
import com.rcplayer.app.ui.components.RcBrandLogo
import com.rcplayer.app.ui.components.poster.PosterCard
import com.rcplayer.app.ui.components.rcFocusableRing
import java.util.Locale

private val OledHairlineSurface = Color(0xFF0D0F14)

@Composable
internal fun MediaGrid(modifier: Modifier, content: LazyGridScope.() -> Unit) {
    MediaGrid(modifier, posters = false, content = content)
}

@Composable
private fun MediaGrid(modifier: Modifier, posters: Boolean, content: LazyGridScope.() -> Unit) {
    val layout = rememberDeviceLayoutProfile()
    val p = RcTheme.palette
    val s = RcTheme.style
    // Leave space for two 168.dp posters on a 360.dp phone.
    val narrow = posters && layout.widthDp < 380
    LazyVerticalGrid(
        columns = if (posters) GridCells.Adaptive(minSize = 168.dp) else GridCells.Fixed(layout.gridColumns),
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(p.canvasStart, p.canvasEnd))),
        contentPadding = PaddingValues(
            start = if (narrow) 10.dp else layout.contentHorizontalPadding,
            end = if (narrow) 10.dp else layout.contentHorizontalPadding,
            top = 6.dp,
            bottom = 20.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(if (s.compactDensity) 8.dp else 12.dp),
        horizontalArrangement = Arrangement.spacedBy(if (narrow || s.compactDensity) 8.dp else 12.dp),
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
    val border = if (highlighted) p.accent.copy(alpha = 0.42f) else p.border.copy(alpha = 0.7f)
    val baseFill = if (s.forceTrueBlackCanvas) OledHairlineSurface else p.card
    val fill = (if (highlighted) p.cardElevated else baseFill).copy(alpha = s.cardAlpha)
    Column(
        modifier
            .rcFocusableRing(s.cardCornerRadius, addFocusable = false)
            .clip(shape)
            .background(fill)
            .border(0.75.dp, border, shape)
            .padding(if (s.compactDensity) 10.dp else 12.dp),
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
        MediaGrid(Modifier.fillMaxSize(), posters = true) {
            // 1. Clean Cinema Header
            fullRow {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RcBrandLogo(size = 34.dp)
                    Text(
                        text = "RC Player",
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 10.dp),
                        color = p.textPrimary,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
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

            // 2. Editorial 16:9 Hero Continue Watching Card
            if (!searching) {
                state.continueWatching?.let { heroVideo ->
                    fullRow {
                        HeroContinueWatchingCard(
                            video = heroVideo,
                            state = state,
                            onResume = {
                                viewModel.playVideo(heroVideo, state.recentVideos)
                                onOpenPlayer()
                            },
                        )
                    }
                }

                // 3. Integrated Horizontal Recent Watch History Rail
                if (state.recentVideos.isNotEmpty()) {
                    fullRow {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Recent",
                                color = p.textPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(end = 4.dp),
                            ) {
                                items(state.recentVideos, key = { it.id }) { item ->
                                    RecentRailCard(
                                        video = item,
                                        onPlay = {
                                            viewModel.playVideo(item, state.recentVideos)
                                            onOpenPlayer()
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                // 4. Slim Quick Sources Strip
                fullRow {
                    QuickSourcesStrip(
                        localCount = state.totalLocalVideoCount,
                        savedShares = state.savedShares,
                        onOpenLocal = onPickLocalFiles,
                        onOpenNetwork = { onOpenSmbBrowser(state.savedShares.firstOrNull()) },
                        onImportVideo = onPickLocalFiles,
                    )
                }
            }

            // 5. Clean Library Controls: All / Folders toggle + Sort chip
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
                    ViewModePill(
                        folderViewEnabled = state.folderViewEnabled,
                        onToggle = viewModel::toggleFolderView,
                    )
                    SortChip(
                        sortByName = state.sortByName,
                        onToggle = viewModel::toggleSort,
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
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (RcTheme.style.forceTrueBlackCanvas) OledHairlineSurface else p.card)
                            .border(0.75.dp, p.border.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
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
                    folderRows(state.folders, onOpenFolder = viewModel::openFolder)
                }
            } else if (state.localVideos.isEmpty() && !state.isRefreshing) {
                fullRow {
                    EmptyLibraryCard(
                        message = if (state.searchQuery.isNotBlank()) "No matching videos found." else "No local videos yet. Tap + to add files.",
                        onPickLocalFiles = onPickLocalFiles,
                    )
                }
            } else {
                videoRows(state.localVideos, viewModel, onOpenPlayer, recent = false)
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
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = p.textPrimary,
            unfocusedTextColor = p.textPrimary,
            focusedContainerColor = if (RcTheme.style.forceTrueBlackCanvas) OledHairlineSurface else p.card,
            unfocusedContainerColor = if (RcTheme.style.forceTrueBlackCanvas) OledHairlineSurface else p.card,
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
    MediaGrid(modifier, posters = true) {
        fullRow {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Recent",
                    color = p.textPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        if (state.recentVideos.isEmpty()) {
            fullRow {
                MediaCard {
                    Text("Nothing watched recently.", color = p.textMuted, fontSize = 13.sp)
                }
            }
        } else {
            videoRows(state.recentVideos, viewModel, onOpenPlayer, recent = true)
        }
    }
}

@Composable
private fun HeroContinueWatchingCard(
    video: VideoItem,
    state: LibraryUiState,
    onResume: () -> Unit,
) {
    val p = RcTheme.palette
    val wide = rememberDeviceLayoutProfile().widthDp >= 600
    val progress = EpisodeOrdering.watchProgressFraction(video).coerceIn(0f, 1f)
    val remainingLabel = remember(video.durationMs, video.lastPositionMs) {
        when {
            video.durationMs > video.lastPositionMs && video.durationMs > 0L ->
                "${timestamp(video.durationMs - video.lastPositionMs)} left"
            video.lastPositionMs > 0L ->
                "At ${timestamp(video.lastPositionMs)}"
            else -> "Ready to play"
        }
    }
    val sourceLabel = if (video.sourceType == MediaSourceType.LOCAL) {
        "Device"
    } else {
        state.savedShares.find { it.id == video.smbShareId }?.displayName ?: "Network"
    }
    val shape = RoundedCornerShape(20.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(if (wide) 21f / 9f else 16f / 9f)
            .rcFocusableRing(20.dp, addFocusable = false)
            .clip(shape)
            .background(Color(0xFF0A0C10))
            .border(0.75.dp, p.border.copy(alpha = 0.65f), shape)
            .clickable(onClick = onResume),
    ) {
        CoilVideoBackdrop(video = video, placeholderIconSize = 44.dp)

        // Smooth cinema bottom black scrim for high-contrast typography
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.08f),
                        0.42f to Color.Black.copy(alpha = 0.25f),
                        0.72f to Color.Black.copy(alpha = 0.72f),
                        1.0f to Color.Black.copy(alpha = 0.94f),
                    ),
                ),
        )

        // Subtle metadata badges at top-left
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeroBadge(sourceLabel, Color.White.copy(alpha = 0.92f))
            video.resolutionLabel?.takeIf { it.isNotBlank() }?.let {
                HeroBadge(it, p.accent)
            }
            if (video.isHdrCandidate) {
                HeroBadge("HDR", p.secondaryAccent)
            }
        }

        // Bottom editorial block
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = "CONTINUE WATCHING",
                        color = p.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.1.sp,
                        maxLines = 1,
                    )
                    Text(
                        text = video.title,
                        color = Color.White,
                        fontSize = if (wide) 22.sp else 18.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = if (wide) 26.sp else 22.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = remainingLabel,
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 12.sp,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                    )
                }

                // Tactile Play pill CTA
                Surface(
                    onClick = onResume,
                    shape = CircleShape,
                    color = p.accent,
                    contentColor = p.onAccent,
                    modifier = Modifier.heightIn(min = 44.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Play",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }

            if (video.durationMs > 0L && progress > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.22f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progress)
                            .background(p.accent, CircleShape),
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroBadge(text: String, tint: Color) {
    Text(
        text = text,
        color = tint,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.58f))
            .border(0.5.dp, tint.copy(alpha = 0.35f), CircleShape)
            .padding(horizontal = 9.dp, vertical = 3.dp),
    )
}

@Composable
private fun RecentRailCard(
    video: VideoItem,
    onPlay: () -> Unit,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val progress = EpisodeOrdering.watchProgressFraction(video).takeIf { it > 0.02f }
    val shape = RoundedCornerShape(14.dp)
    val baseFill = if (s.forceTrueBlackCanvas) OledHairlineSurface else p.card

    Column(
        modifier = Modifier
            .width(196.dp)
            .rcFocusableRing(14.dp, addFocusable = false)
            .clip(shape)
            .background(baseFill.copy(alpha = s.cardAlpha))
            .border(0.75.dp, p.border.copy(alpha = 0.65f), shape)
            .clickable(onClick = onPlay),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Color(0xFF0A0C10)),
        ) {
            CoilVideoBackdrop(video = video, placeholderIconSize = 26.dp)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.5f to Color.Transparent,
                            1.0f to Color.Black.copy(alpha = 0.72f),
                        ),
                    ),
            )
            if (video.lastPositionMs > 0L) {
                Text(
                    text = timestamp(video.lastPositionMs),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(horizontal = 7.dp, vertical = 6.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            if (progress != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.White.copy(alpha = 0.24f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progress)
                            .background(p.accent),
                    )
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = video.title,
                color = p.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (video.durationMs > 0L) timestamp(video.durationMs) else "Video",
                color = p.textMuted,
                fontSize = 11.sp,
                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun QuickSourcesStrip(
    localCount: Int,
    savedShares: List<SmbShareConfig>,
    onOpenLocal: () -> Unit,
    onOpenNetwork: () -> Unit,
    onImportVideo: () -> Unit,
) {
    val p = RcTheme.palette
    val share = savedShares.firstOrNull()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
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
            label = "Import Video",
            icon = Icons.Default.UploadFile,
            tint = p.accent,
            highlighted = false,
            onClick = onImportVideo,
        )
    }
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
    val s = RcTheme.style
    val fill = if (highlighted) p.accent.copy(alpha = 0.12f)
    else if (s.forceTrueBlackCanvas) OledHairlineSurface else p.card
    val border = if (highlighted) p.accent.copy(alpha = 0.45f) else p.border.copy(alpha = 0.7f)
    Row(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(fill)
            .border(0.75.dp, border, CircleShape)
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
private fun ViewModePill(folderViewEnabled: Boolean, onToggle: () -> Unit) {
    val p = RcTheme.palette
    val shape = CircleShape
    val fill = if (RcTheme.style.forceTrueBlackCanvas) OledHairlineSurface else p.card
    Row(
        modifier = Modifier
            .clip(shape)
            .background(fill)
            .border(0.75.dp, p.border.copy(alpha = 0.7f), shape)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ViewModeSegment("All", selected = !folderViewEnabled) { if (folderViewEnabled) onToggle() }
        ViewModeSegment("Folders", selected = folderViewEnabled) { if (!folderViewEnabled) onToggle() }
    }
}

@Composable
private fun ViewModeSegment(label: String, selected: Boolean, onClick: () -> Unit) {
    val p = RcTheme.palette
    Box(
        modifier = Modifier
            .heightIn(min = 38.dp)
            .clip(CircleShape)
            .background(if (selected) p.accent.copy(alpha = 0.18f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) p.accent else p.textMuted,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun SortChip(sortByName: Boolean, onToggle: () -> Unit) {
    val p = RcTheme.palette
    val fill = if (RcTheme.style.forceTrueBlackCanvas) OledHairlineSurface else p.card
    Box(
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .background(fill)
            .border(0.75.dp, p.border.copy(alpha = 0.7f), CircleShape)
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (sortByName) "A–Z" else "Recent",
            color = p.accent,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun EmptyLibraryCard(message: String, onPickLocalFiles: () -> Unit) {
    val p = RcTheme.palette
    MediaCard(modifier = Modifier.clickable(onClick = onPickLocalFiles)) {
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

private fun LazyGridScope.folderRows(
    folders: List<LocalFolderSummary>,
    onOpenFolder: (String) -> Unit,
) {
    items(folders, key = { "folder:${it.path}" }) { folder ->
        val p = RcTheme.palette
        val videoLabel = if (folder.videoCount == 1) "1 video" else "${folder.videoCount} videos"
        MediaCard(Modifier.clickable { onOpenFolder(folder.path) }) {
            Row(
                modifier = Modifier.heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(RcTheme.style.buttonCornerRadius))
                        .background(p.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.Folder, contentDescription = null, tint = p.accent, modifier = Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f)) {
                    VideoTitle(folder.displayName)
                    Text(
                        text = "$videoLabel · ${folder.watchedCount} watched",
                        color = p.textMuted,
                        fontSize = 12.sp,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(Icons.Default.ChevronRight, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(20.dp))
            }
        }
    }
}

private fun LazyGridScope.videoRows(
    videos: List<VideoItem>,
    viewModel: LibraryViewModel,
    onOpenPlayer: () -> Unit,
    recent: Boolean,
) {
    items(videos, key = { it.id }) { video ->
        PosterCard(
            title = video.title,
            subtitle = if (recent && video.lastPositionMs > 0L) "Resume · ${timestamp(video.lastPositionMs)}" else null,
            duration = video.durationMs.takeIf { it > 0L }?.let(::timestamp),
            progress = EpisodeOrdering.watchProgressFraction(video).takeIf { it > 0.02f },
            watched = EpisodeOrdering.isWatched(video),
            resolution = video.resolutionLabel,
            hdr = video.isHdrCandidate,
            onPlay = {
                viewModel.playVideo(video, videos)
                onOpenPlayer()
            },
            onQueue = { viewModel.enqueueVideo(video) },
            thumbnail = {
                CoilVideoBackdrop(video = video, placeholderIconSize = 28.dp)
            },
        )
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
