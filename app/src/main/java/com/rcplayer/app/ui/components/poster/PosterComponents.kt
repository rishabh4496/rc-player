package com.rcplayer.app.ui.components.poster

import androidx.compose.foundation.layout.fillMaxHeight
import com.rcplayer.app.ui.components.rcTilt3d
import androidx.compose.foundation.shape.CornerSize
import com.rcplayer.app.ui.components.rcSurface
import com.rcplayer.app.core.contracts.RcSurfaceKind
import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.video.videoFrameMillis
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.VideoItem
import com.rcplayer.app.ui.components.rcFocusableRing
import com.rcplayer.app.ui.theme.tabular
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A selectable movie or episode poster card clipped to a 16:9 cinema frame.
 *
 * When [thumbnail] is omitted, loads local video frames asynchronously via Coil 3 (`videoFrameMillis(2_000L)`)
 * and gracefully falls back to [thumbnailBytes] or a cinema placeholder for SMB/network items.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PosterCard(
    title: String,
    onPlay: () -> Unit,
    onQueue: () -> Unit,
    onRemoveFromLibrary: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleIsMetadata: Boolean = false,
    details: String? = null,
    duration: String? = null,
    progress: Float? = null,
    watched: Boolean = false,
    resolution: String? = null,
    hdr: Boolean = false,
    onDetails: (() -> Unit)? = null,
    video: VideoItem? = null,
    videoUri: String? = video?.uri,
    sourceType: MediaSourceType = video?.sourceType ?: MediaSourceType.LOCAL,
    thumbnailBytes: ByteArray? = null,
    thumbnail: (@Composable BoxScope.() -> Unit)? = null,
) {
    val palette = RcTheme.palette
    val style = RcTheme.style
    val shape = style.cardShape
    val posterLayout = when (style.surface) {
        RcSurfaceKind.CINEMA -> PosterLayout.OVERLAY
        RcSurfaceKind.FROSTED, RcSurfaceKind.LIQUID, RcSurfaceKind.NEUMORPHIC, RcSurfaceKind.HUD -> PosterLayout.FRAMED
        RcSurfaceKind.GROUPED, RcSurfaceKind.FLAT -> PosterLayout.BARE
        RcSurfaceKind.TONAL, RcSurfaceKind.ONE_UI, RcSurfaceKind.SOFT -> PosterLayout.FLUSH
    }
    val thumbShape = when (posterLayout) {
        PosterLayout.FRAMED, PosterLayout.BARE -> style.innerShape
        PosterLayout.OVERLAY -> shape
        PosterLayout.FLUSH -> shape.copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp))
    }
    val clampedProgress = progress?.coerceIn(0f, 1f)
    val density = LocalDensity.current.density
    var removeMenuExpanded by remember { mutableStateOf(false) }
    val hasMenu = onRemoveFromLibrary != null || onDetails != null
    // Measured inside the thumbnail. Tiles too narrow for the menu button open the menu by long press.
    var narrowTile by remember { mutableStateOf(false) }
    val longPressOpensMenu = narrowTile && hasMenu
    val interactionSource = remember { MutableInteractionSource() }
    val motion = modifier
        .rcTilt3d(interactionSource, maxDegrees = style.pressTiltDegrees.coerceAtLeast(6f))
        .graphicsLayer {
            if (style.cardElevation.value > 0f) {
                this.shape = shape
                shadowElevation = style.cardElevation.toPx()
            }
        }
    val press = Modifier
        .rcFocusableRing(style.cardCornerRadius, addFocusable = false)
        .combinedClickable(
            interactionSource = interactionSource,
            indication = null,
            role = Role.Button,
            onClickLabel = "Play $title",
            onLongClickLabel = if (longPressOpensMenu) "More options for $title" else "Add $title to queue",
            onClick = onPlay,
            onLongClick = if (longPressOpensMenu) { { removeMenuExpanded = true } } else onQueue,
        )
    val frame = if (posterLayout == PosterLayout.BARE) {
        motion.then(press)
    } else {
        motion.rcSurface(shape, interaction = press)
    }

    Column(frame.padding(if (posterLayout == PosterLayout.FRAMED) 7.dp else 0.dp)) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(if (posterLayout == PosterLayout.OVERLAY) 4f / 3f else 16f / 9f)
                .clip(thumbShape)
                .border(
                    width = 0.75.dp,
                    brush = Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.04f)),
                    ),
                    shape = thumbShape,
                ),
        ) {
            // Dense grids leave no room for overlay controls: long press queues or opens the menu.
            val tiny = maxWidth < 140.dp
            SideEffect { narrowTile = tiny }
            if (thumbnail != null) {
                thumbnail()
            } else {
                PosterVideoThumbnail(
                    videoUri = videoUri,
                    sourceType = sourceType,
                    thumbnailBytes = thumbnailBytes,
                    contentDescription = title,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // A restrained lower vignette keeps metadata legible while leaving the artwork open.
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(0.5f)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = if (posterLayout == PosterLayout.OVERLAY) 0.88f else 0.62f),
                            ),
                        ),
                    ),
            )

            Row(
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!duration.isNullOrBlank() && !tiny) {
                    PosterBadge(text = duration, color = Color.White, tabular = true)
                }
                if (watched && !tiny) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.68f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = "Watched",
                            tint = palette.success,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            if (!tiny) IconButton(
                onClick = onQueue,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(48.dp)
                    .rcFocusableRing(cornerRadius = 24.dp, addFocusable = false),
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.68f),
                    border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.22f)),
                    modifier = Modifier.size(34.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                            contentDescription = "Add $title to queue",
                            tint = Color.White,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }

            if (posterLayout != PosterLayout.OVERLAY && !tiny) Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 8.dp, bottom = if (clampedProgress != null) 10.dp else 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!resolution.isNullOrBlank()) PosterBadge(resolution, palette.accent)
                if (hdr) PosterBadge("HDR", palette.secondaryAccent)
            }

            if (hasMenu) {
                Box(
                    modifier = if (tiny) {
                        Modifier.align(Alignment.Center).size(1.dp)
                    } else {
                        Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = 3.dp)
                    },
                ) {
                    if (!tiny) IconButton(
                        onClick = { removeMenuExpanded = true },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.68f),
                            border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.22f)),
                            modifier = Modifier.size(32.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "More options for $title",
                                    tint = Color.White,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }
                    }
                    DropdownMenu(
                        expanded = removeMenuExpanded,
                        onDismissRequest = { removeMenuExpanded = false },
                    ) {
                        if (tiny) {
                            DropdownMenuItem(
                                text = { Text("Add to queue") },
                                onClick = {
                                    removeMenuExpanded = false
                                    onQueue()
                                },
                            )
                        }
                        if (onDetails != null) {
                            DropdownMenuItem(
                                text = { Text("View details") },
                                onClick = {
                                    removeMenuExpanded = false
                                    onDetails()
                                },
                            )
                        }
                        if (onRemoveFromLibrary != null) {
                            DropdownMenuItem(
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

            if (posterLayout == PosterLayout.OVERLAY && !tiny) {
                PosterCaption(
                    title,
                    subtitle,
                    // Muted text disappears over bright frames, so the overlay keeps full strength.
                    subtitleIsMetadata = false,
                    details = details,
                    overImage = true,
                    modifier = Modifier.align(Alignment.BottomStart)
                        .padding(end = if (onRemoveFromLibrary != null || onDetails != null) 56.dp else 0.dp),
                )
            }

            clampedProgress?.let { fraction ->
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                        .height(2.5.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.28f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .height(2.5.dp)
                            .clip(CircleShape)
                            .background(palette.accent),
                    )
                }
            }
        }

        // A small tile has no room for text over the picture, so it goes underneath.
        if (posterLayout != PosterLayout.OVERLAY || narrowTile) {
            PosterCaption(title, subtitle, subtitleIsMetadata, details)
        }
    }
}

private enum class PosterLayout { FLUSH, FRAMED, BARE, OVERLAY }

@Composable
private fun PosterCaption(
    title: String,
    subtitle: String?,
    subtitleIsMetadata: Boolean,
    details: String? = null,
    overImage: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val palette = RcTheme.palette
    val titleColor = if (overImage) Color.White else palette.textPrimary
    val secondaryColor = if (overImage) Color.White.copy(alpha = 0.88f) else palette.textMuted
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = title,
            color = titleColor,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                color = secondaryColor,
                style = MaterialTheme.typography.bodySmall.tabular(),
                fontSize = if (subtitleIsMetadata) 11.sp else maxOf(11f, MaterialTheme.typography.bodySmall.fontSize.value).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!details.isNullOrBlank()) {
            Text(
                text = details,
                color = secondaryColor,
                style = MaterialTheme.typography.bodySmall.tabular(),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Loads local video frames asynchronously via Coil 3 (`videoFrameMillis(2_000L)`) and falls back
 * cleanly to decoded [thumbnailBytes] or a sleek OLED cinema placeholder for SMB/network sources.
 */
@Composable
fun PosterVideoThumbnail(
    videoUri: String?,
    sourceType: MediaSourceType,
    thumbnailBytes: ByteArray? = null,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
    placeholderIcon: Boolean = true,
) {
    val palette = RcTheme.palette
    val context = LocalContext.current

    Box(
        modifier = modifier
            .background(
                Brush.linearGradient(
                    listOf(palette.cardElevated, palette.card, palette.canvasEnd),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (placeholderIcon) CinemaPosterPlaceholder(sourceType = sourceType)

        if (thumbnailBytes != null && thumbnailBytes.isNotEmpty()) {
            val bitmap by produceState<ImageBitmap?>(null, thumbnailBytes) {
                value = withContext(Dispatchers.Default) {
                    BitmapFactory.decodeByteArray(thumbnailBytes, 0, thumbnailBytes.size)
                        ?.asImageBitmap()
                }
            }
            bitmap?.let { image ->
                Image(
                    bitmap = image,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        if (sourceType == MediaSourceType.LOCAL && !videoUri.isNullOrBlank()) {
            val request = remember(context, videoUri) {
                ImageRequest.Builder(context)
                    .data(videoUri)
                    .videoFrameMillis(2_000L)
                    .size(720, 405)
                    .crossfade(true)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun CinemaPosterPlaceholder(sourceType: MediaSourceType) {
    val palette = RcTheme.palette
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(palette.cardElevated.copy(alpha = 0.85f))
            .border(0.75.dp, palette.border.copy(alpha = 0.55f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (sourceType == MediaSourceType.LOCAL) Icons.Rounded.Movie else Icons.Rounded.Lan,
            contentDescription = null,
            tint = palette.textMuted.copy(alpha = 0.72f),
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun PosterBadge(
    text: String,
    color: Color,
    tabular: Boolean = false,
) {
    Surface(
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.74f),
        contentColor = color,
        border = BorderStroke(0.75.dp, color.copy(alpha = 0.44f)),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = if (tabular) {
                MaterialTheme.typography.labelSmall.tabular()
            } else {
                MaterialTheme.typography.labelSmall
            },
            maxLines = 1,
        )
    }
}

/** A width-aware grid: one or two columns on phones, then more columns on Fold and tablet screens. */
@Composable
fun AdaptivePosterGrid(
    modifier: Modifier = Modifier,
    minCardWidth: Dp = 168.dp,
    maxColumns: Int = 6,
    spacing: Dp = 12.dp,
    content: LazyGridScope.() -> Unit,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val columns = floor((maxWidth.value + spacing.value) / (minCardWidth.value + spacing.value))
            .toInt()
            .coerceIn(1, maxColumns.coerceAtLeast(1))
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(0.dp),
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalArrangement = Arrangement.spacedBy(spacing),
            content = content,
        )
    }
}
