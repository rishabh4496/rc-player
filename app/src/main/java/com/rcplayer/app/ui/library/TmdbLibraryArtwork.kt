package com.rcplayer.app.ui.library

import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.model.VideoItem
import com.rcplayer.app.data.library.TmdbLibraryService
import com.rcplayer.app.data.library.TmdbMetadata

@Composable
internal fun TmdbLibraryArtwork(
    video: VideoItem,
    service: TmdbLibraryService?,
    enabled: Boolean,
    // Bumped when the user hides or restores hidden artwork so visible cards re-read cache.
    restoreRevision: Int = 0,
    onHideArtwork: ((VideoItem) -> Unit)? = null,
    onArtworkHidden: () -> Unit = {},
    content: @Composable (posterUrl: String?, onDetails: (() -> Unit)?, onPosterError: () -> Unit) -> Unit,
) {
    var metadata by remember(video.id) { mutableStateOf<TmdbMetadata?>(null) }
    var detailsOpen by remember(video.id) { mutableStateOf(false) }
    var failedPosterPath by remember(video.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(video.id, video.title, enabled, service, restoreRevision) {
        detailsOpen = false
        failedPosterPath = null
        // The old answer stays up while the cache is re-read, so hiding one title does not blink the rest.
        metadata = if (enabled && service != null) service.lookup(video) else null
    }

    val artworkScope = rememberCoroutineScope()
    val posterPath = metadata?.posterPath
    val posterUrl = posterPath
        ?.takeUnless { it == failedPosterPath }
        ?.let { "https://image.tmdb.org/t/p/w500/${it.removePrefix("/")}" }
    val onDetails = if (metadata != null) ({ detailsOpen = true }) else null
    content(posterUrl, onDetails) { failedPosterPath = posterPath }

    metadata?.takeIf { detailsOpen }?.let { match ->
        TmdbDetailsDialog(
            metadata = match,
            onDismiss = { detailsOpen = false },
            onClearMatch = {
                if (onHideArtwork != null) {
                    onHideArtwork(video)
                } else {
                    // Fallback when no screen-level scope is provided.
                    artworkScope.launch {
                        withContext(Dispatchers.IO) { service?.clearMatch(video) }
                        onArtworkHidden()
                    }
                }
                metadata = null
                detailsOpen = false
            },
        )
    }
}

@Composable
private fun TmdbDetailsDialog(
    metadata: TmdbMetadata,
    onDismiss: () -> Unit,
    onClearMatch: () -> Unit,
) {
    val p = RcTheme.palette
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(metadata.title, color = p.textPrimary, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    metadata.year?.let { Text(it.toString(), color = p.textMuted, fontSize = 13.sp) }
                    Text("TMDB rating ${"%.1f".format(metadata.rating)} / 10", color = p.accent, fontSize = 13.sp)
                }
                if (metadata.genres.isNotEmpty()) {
                    Text(metadata.genres.joinToString(" · "), color = p.textMuted, fontSize = 13.sp)
                }
                if (metadata.overview.isNotBlank()) {
                    Text(metadata.overview, color = p.textPrimary, fontSize = 14.sp)
                } else {
                    Text("No synopsis is available.", color = p.textMuted, fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClearMatch) { Text("Hide artwork") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
        containerColor = p.cardElevated,
        modifier = Modifier.padding(8.dp),
    )
}
