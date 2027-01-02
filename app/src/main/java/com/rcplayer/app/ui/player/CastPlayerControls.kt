package com.rcplayer.app.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rcplayer.app.data.network.cast.DlnaCastState
import com.rcplayer.app.data.network.cast.DlnaRenderer
import com.rcplayer.app.ui.components.RcOutlinedButton
import com.rcplayer.app.ui.components.RcSlider
import com.rcplayer.app.ui.components.rcOverlaySurface
import com.rcplayer.app.core.contracts.RcTheme

@Composable
internal fun CastAction(enabled: Boolean = true, onClick: () -> Unit) {
    val palette = RcTheme.palette
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        val tint = if (enabled) palette.textPrimary else palette.textMuted.copy(alpha = .45f)
        Icon(Icons.Default.Cast, contentDescription = "Cast", tint = tint)
    }
}

internal fun shouldShowCastErrorBanner(
    isCasting: Boolean,
    errorMessage: String?,
    dismissedError: String?,
): Boolean = !isCasting && !errorMessage.isNullOrBlank() && errorMessage != dismissedError

@Composable
internal fun CastControlBar(
    state: DlnaCastState,
    onTogglePlayback: () -> Unit,
    onSeek: (Long) -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var dismissedError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state.isCasting, state.isConnecting, state.errorMessage) {
        if (state.isCasting || state.isConnecting || state.errorMessage == null) dismissedError = null
    }
    val palette = RcTheme.palette
    if (!state.isCasting) {
        val error = state.errorMessage
        if (!shouldShowCastErrorBanner(state.isCasting, error, dismissedError)) return
        Row(
            modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)
                .rcOverlaySurface(RcTheme.style.cardShape).padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                error.orEmpty(),
                color = palette.error,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { dismissedError = error }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Dismiss cast error", tint = palette.textPrimary)
            }
        }
        return
    }
    val maximum = state.durationMs.coerceAtLeast(1L)
    var seekPosition by remember { mutableFloatStateOf(state.positionMs.coerceIn(0, maximum).toFloat()) }
    var seeking by remember { mutableStateOf(false) }
    LaunchedEffect(state.positionMs, state.durationMs, seeking) {
        if (!seeking) seekPosition = state.positionMs.coerceIn(0, maximum).toFloat()
    }
    Row(
        modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)
            .rcOverlaySurface(RcTheme.style.cardShape).padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        IconButton(onClick = onTogglePlayback, modifier = Modifier.size(48.dp)) {
            Icon(if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (state.isPlaying) "Pause casting" else "Resume casting", tint = palette.textPrimary)
        }
        Column(Modifier.weight(1f)) {
            Text(state.errorMessage ?: "Casting to ${state.renderer?.name.orEmpty()}",
                color = if (state.errorMessage == null) palette.textPrimary else palette.error, fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(formatCastTime(seekPosition.toLong()), color = palette.textMuted, fontSize = 10.sp)
                RcSlider(
                    value = seekPosition,
                    onValueChange = { seekPosition = it; seeking = true },
                    onValueChangeFinished = { onSeek(seekPosition.toLong()); seeking = false },
                    valueRange = 0f..maximum.toFloat(),
                    enabled = state.durationMs > 0,
                    modifier = Modifier.weight(1f).height(28.dp),
                )
                Text(formatCastTime(state.durationMs), color = palette.textMuted, fontSize = 10.sp)
            }
        }
        IconButton(onClick = onStop, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Stop casting", tint = palette.textPrimary)
        }
    }
}

@Composable
internal fun CastDevicePickerDialog(
    state: DlnaCastState,
    onDismiss: () -> Unit,
    onScan: () -> Unit,
    onSelect: (DlnaRenderer) -> Unit,
) {
    LaunchedEffect(Unit) { if (!state.isScanning && state.devices.isEmpty() && state.errorMessage == null) onScan() }
    val palette = RcTheme.palette
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.safeDrawingPadding().widthIn(min = 280.dp, max = 420.dp).fillMaxWidth(0.9f)
                .rcOverlaySurface(RcTheme.style.cardShape).padding(20.dp),
        ) {
            Text("Cast to TV", color = palette.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            when {
                state.isConnecting -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = palette.accent)
                    Text("Connecting to ${state.renderer?.name.orEmpty()}…", color = palette.textMuted, fontSize = 13.sp)
                }
                state.isScanning -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = palette.accent)
                    Text("Searching for TVs on your network…", color = palette.textMuted, fontSize = 13.sp)
                }
                state.errorMessage != null -> Text(state.errorMessage, color = palette.error, fontSize = 13.sp)
                state.devices.isEmpty() && state.hasScanned -> Text("No compatible TVs found. Make sure the TV and phone are on the same network.", color = palette.textMuted, fontSize = 13.sp)
                else -> Text("Choose a DLNA / UPnP TV on your network.", color = palette.textMuted, fontSize = 13.sp)
            }
            // The TVs scroll on their own, so a long list never pushes Close and Scan off a landscape screen.
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                state.devices.forEach { renderer ->
                    RcOutlinedButton(
                        onClick = { onSelect(renderer) },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        enabled = !state.isConnecting,
                    ) {
                        Icon(Icons.Default.Cast, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(renderer.name, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            state.errorMessage?.takeIf { state.devices.isNotEmpty() }?.let {
                Text(it, color = palette.error, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                RcOutlinedButton(onClick = onDismiss) { Text("Close") }
                Spacer(Modifier.width(8.dp))
                RcOutlinedButton(onClick = onScan, enabled = !state.isScanning && !state.isConnecting) { Text("Scan again") }
            }
        }
    }
}

private fun formatCastTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds.coerceAtLeast(0) / 1_000)
    return "%d:%02d:%02d".format(totalSeconds / 3_600, (totalSeconds / 60) % 60, totalSeconds % 60)
}
