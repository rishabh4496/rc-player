package com.rcplayer.app.ui.library

import android.content.res.Configuration
import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.model.SmbShareConfig
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.VideoItem
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun MediaGrid(modifier: Modifier, content: LazyGridScope.() -> Unit) {
    val config = LocalConfiguration.current
    val wide = config.orientation == Configuration.ORIENTATION_LANDSCAPE || config.screenWidthDp >= 600
    val p = RcTheme.palette
    LazyVerticalGrid(
        columns = GridCells.Fixed(if (wide) 2 else 1),
        modifier = modifier.fillMaxSize().background(Brush.verticalGradient(listOf(p.canvasStart, p.canvasEnd))),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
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
    val shape = RoundedCornerShape(15.dp)
    val border = if (highlighted) p.accent.copy(alpha = .45f) else p.border
    Column(
        modifier.clip(shape).background(if (highlighted) p.cardElevated else p.card)
            .border(1.dp, border, shape).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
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
    var searching by rememberSaveable { mutableStateOf(state.searchQuery.isNotEmpty()) }
    LaunchedEffect(viewModel) { viewModel.refresh() }
    MediaGrid(modifier) {
        fullRow {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("RC", Modifier.background(p.accent, RoundedCornerShape(10.dp)).padding(9.dp),
                    color = p.onAccent, fontWeight = FontWeight.Black)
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
                    TextButton(onClick = { onOpenSmbBrowser(null) }) { Text("+ ADD SMB", color = p.accent) }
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
                            VideoTitle(share?.displayName ?: "SMB Shares")
                        }
                        Text(if (share == null) "+ Add SMB Share" else "SMB · ${state.savedShares.size} saved",
                            color = p.textMuted, fontSize = 12.sp)
                    }
                }
            }
        }
        fullRow {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Videos", Modifier.weight(1f), color = p.textPrimary, fontWeight = FontWeight.Bold)
                TextButton(onClick = viewModel::toggleSort) {
                    Text(if (state.sortByName) "SORT · A–Z" else "SORT ▾", color = p.accent)
                }
            }
        }
        if (state.localVideos.isEmpty() && !state.isRefreshing) {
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

private fun LazyGridScope.videoRows(
    videos: List<VideoItem>,
    state: LibraryUiState,
    viewModel: LibraryViewModel,
    onOpenPlayer: () -> Unit,
    recent: Boolean,
) {
    items(videos, key = { it.id }) { video ->
        val p = RcTheme.palette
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
                PlaybackActions({
                    viewModel.playVideo(video, videos)
                    onOpenPlayer()
                }, { viewModel.enqueueVideo(video) })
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
    Box(Modifier.width(if (large) 104.dp else 72.dp).aspectRatio(1.55f)
        .clip(RoundedCornerShape(9.dp)).background(Brush.linearGradient(listOf(p.border, p.cardElevated))),
        contentAlignment = Alignment.Center) {
        bitmap?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (large || bitmap == null) Icon(Icons.Default.PlayArrow, null, tint = p.textPrimary)
        if (video.isHdrCandidate) Text("HDR?", Modifier.align(Alignment.BottomEnd).background(p.accent)
            .padding(horizontal = 3.dp), color = p.onAccent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
    }
}

private fun timestamp(ms: Long): String {
    val seconds = ms / 1000
    return String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
}
