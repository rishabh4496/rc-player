package com.rcplayer.app.ui.components.poster

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.ui.components.rcFocusableRing
import kotlin.math.floor

/** A selectable movie or episode card. The thumbnail slot is clipped to a 16:9 frame. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PosterCard(
    title: String,
    onPlay: () -> Unit,
    onQueue: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    duration: String? = null,
    progress: Float? = null,
    watched: Boolean = false,
    resolution: String? = null,
    hdr: Boolean = false,
    thumbnail: @Composable BoxScope.() -> Unit = {},
) {
    val palette = RcTheme.palette
    val style = RcTheme.style
    val shape = RoundedCornerShape(style.cardCornerRadius)

    Column(
        modifier = modifier
            .rcFocusableRing(style.cardCornerRadius, addFocusable = false)
            .clip(shape)
            .background(palette.card.copy(alpha = style.cardAlpha))
            .border(BorderStroke(style.cardBorderWidth, palette.border), shape)
            .combinedClickable(
                role = Role.Button,
                onClickLabel = "Play $title",
                onLongClickLabel = "Queue $title",
                onClick = onPlay,
                onLongClick = onQueue,
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(topStart = style.cardCornerRadius, topEnd = style.cardCornerRadius))
                .background(
                    Brush.linearGradient(listOf(palette.border, palette.cardElevated, palette.canvasEnd)),
                ),
        ) {
            thumbnail()

            Row(
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!duration.isNullOrBlank()) {
                    PosterBadge(text = duration, color = Color.White)
                }
            }

            if (watched) {
                Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = "Watched",
                    tint = palette.success,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 54.dp).size(22.dp),
                )
            }

            IconButton(
                onClick = onQueue,
                modifier = Modifier.align(Alignment.TopEnd).size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.MoreVert,
                    contentDescription = "Queue $title",
                    tint = Color.White,
                )
            }

            Row(
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!resolution.isNullOrBlank()) PosterBadge(resolution, palette.accent)
                if (hdr) PosterBadge("HDR", palette.secondaryAccent)
            }

            progress?.coerceIn(0f, 1f)?.let { fraction ->
                Box(
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp)
                        .background(Color.White.copy(alpha = 0.28f)),
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth(fraction).height(3.dp).background(palette.accent),
                    )
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                color = palette.textPrimary,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = palette.textMuted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PosterBadge(text: String, color: Color) {
    Surface(
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.68f),
        contentColor = color,
        border = BorderStroke(1.dp, color.copy(alpha = 0.4f)),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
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
