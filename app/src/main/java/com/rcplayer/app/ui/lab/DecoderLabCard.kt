package com.rcplayer.app.ui.lab

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.model.DecoderEngineSnapshot
import com.rcplayer.app.core.model.DecoderMode
import com.rcplayer.app.core.model.EngineLogEntry
import com.rcplayer.app.core.model.EngineLogLevel
import com.rcplayer.app.ui.components.RcOutlinedButton
import com.rcplayer.app.ui.components.RcSwitch
import com.rcplayer.app.ui.components.rcSurface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DecoderLabSection(
    state: SettingsLabUiState,
    vm: PictureLabViewModel,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val settings = state.settings
    val snapshot = state.decoderSnapshot
    val logs = state.engineLogs
    var inventoryExpanded by rememberSaveable { mutableStateOf(false) }
    var copiedNotice by remember { mutableStateOf(false) }
    val context = LocalContext.current

    LaunchedEffect(copiedNotice) {
        if (copiedNotice) {
            delay(1_800)
            copiedNotice = false
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 1. Built-in Decoders & Engines card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .rcSurface(s.cardShape)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(s.buttonShape)
                        .background(p.accent.copy(alpha = 0.14f))
                        .border(1.dp, p.accent.copy(alpha = 0.3f), s.buttonShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Memory,
                        contentDescription = null,
                        tint = p.accent,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Decoders & Codecs",
                        color = p.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Built into RC Player · no separate plugin APK needed",
                        color = p.textMuted,
                        fontSize = 11.5.sp,
                    )
                }
                val engineBadge = when {
                    !snapshot.ffmpegAvailable -> "HW ONLY"
                    !snapshot.ffmpegVersion.isNullOrBlank() -> "FFMPEG ${snapshot.ffmpegVersion}"
                    else -> "FFMPEG READY"
                }
                val badgeColor = if (snapshot.ffmpegAvailable) p.success else p.warning
                Box(
                    modifier = Modifier
                        .clip(s.buttonShape)
                        .background(badgeColor.copy(alpha = 0.14f))
                        .border(1.dp, badgeColor.copy(alpha = 0.45f), s.buttonShape)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = engineBadge,
                        color = badgeColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Decoder mode segmented selector
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Decoder Priority",
                        modifier = Modifier.weight(1f),
                        color = p.textPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = settings.decoderMode.label,
                        color = p.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    DecoderMode.entries.forEach { mode ->
                        val selected = mode == settings.decoderMode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp)
                                .rcSurface(s.buttonShape, highlighted = selected)
                                .selectable(selected, role = Role.RadioButton) { vm.setDecoderMode(mode) }
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = mode.label,
                                color = if (selected) p.accent else p.textPrimary,
                                fontSize = 11.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 2,
                                textAlign = TextAlign.Center,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = p.border.copy(alpha = 0.6f))

            // Individual built-in FFmpeg engine toggles
            val ffmpegVideoToggleEnabled = snapshot.ffmpegAvailable && settings.decoderMode != DecoderMode.HARDWARE
            DecoderToggleRow(
                title = "FFmpeg Video Decoders",
                detail = if (settings.decoderMode == DecoderMode.HARDWARE) {
                    "Switch Decoder Priority to Auto or Software to enable FFmpeg video."
                } else {
                    "${snapshot.availableVideoDecoders} built-in video decoders (MPEG-2, DivX, WMV, VC-1, RealVideo, ProRes, 10-bit)"
                },
                checked = settings.ffmpegVideoDecoderEnabled && settings.decoderMode != DecoderMode.HARDWARE,
                enabled = ffmpegVideoToggleEnabled,
                onCheckedChange = vm::setFfmpegVideoDecoderEnabled,
            )
            HorizontalDivider(color = p.border.copy(alpha = 0.5f))

            DecoderToggleRow(
                title = "FFmpeg Audio Decoders",
                detail = "${snapshot.availableAudioDecoders} built-in audio decoders (AC3, E-AC3, DTS, TrueHD, WMA, FLAC, Opus, PCM)",
                checked = settings.ffmpegAudioDecoderEnabled,
                enabled = snapshot.ffmpegAvailable,
                onCheckedChange = vm::setFfmpegAudioDecoderEnabled,
            )
            HorizontalDivider(color = p.border.copy(alpha = 0.5f))

            DecoderToggleRow(
                title = "FFmpeg Container Reader",
                detail = "Automatic fallback demuxer for TS, M2TS, MTS, MKV, AVI, WMV, FLV, VOB, and RM files",
                checked = settings.ffmpegReaderFallbackEnabled,
                enabled = snapshot.ffmpegAvailable,
                onCheckedChange = vm::setFfmpegReaderFallbackEnabled,
            )

            HorizontalDivider(color = p.border.copy(alpha = 0.5f))

            // Expandable built-in codec inventory
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(s.buttonShape)
                    .clickable(role = Role.Button) { inventoryExpanded = !inventoryExpanded }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Built-in Codec Inventory",
                        color = p.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Hardware MediaCodec vs built-in FFmpeg decoders & containers",
                        color = p.textMuted,
                        fontSize = 11.sp,
                    )
                }
                Icon(
                    imageVector = Icons.Default.ExpandMore,
                    contentDescription = if (inventoryExpanded) "Collapse codec inventory" else "Expand codec inventory",
                    tint = p.textMuted,
                    modifier = Modifier
                        .size(20.dp)
                        .rotate(if (inventoryExpanded) 180f else 0f),
                )
            }

            if (inventoryExpanded) {
                DecoderInventoryDetails(snapshot)
            }
        }

        // 2. Engine & Decoder Logging card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .rcSurface(s.cardShape)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(s.buttonShape)
                        .background(p.accent.copy(alpha = 0.14f))
                        .border(1.dp, p.accent.copy(alpha = 0.3f), s.buttonShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Terminal,
                        contentDescription = null,
                        tint = p.accent,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Engine Logging",
                        color = p.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Live decoder init, FFmpeg fallback retries, and playback errors",
                        color = p.textMuted,
                        fontSize = 11.5.sp,
                    )
                }
                RcSwitch(
                    checked = settings.engineLoggingEnabled,
                    onCheckedChange = vm::setEngineLoggingEnabled,
                )
            }

            if (settings.engineLoggingEnabled || logs.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "${logs.size} event${if (logs.size == 1) "" else "s"} captured",
                        modifier = Modifier.weight(1f),
                        color = p.textMuted,
                        fontSize = 11.5.sp,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                    )
                    RcOutlinedButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("RC Player Engine Log", vm.exportEngineLogs()))
                            copiedNotice = true
                        },
                        enabled = logs.isNotEmpty(),
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(if (copiedNotice) "Copied" else "Copy", fontSize = 12.sp)
                    }
                    RcOutlinedButton(
                        onClick = vm::clearEngineLogs,
                        enabled = logs.isNotEmpty(),
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.size(4.dp))
                        Text("Clear", fontSize = 12.sp)
                    }
                }

                EngineLogConsole(logs)
            }
        }
    }
}

@Composable
private fun DecoderToggleRow(
    title: String,
    detail: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val p = RcTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .alpha(if (enabled) 1f else 0.48f)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = p.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            Text(detail, color = p.textMuted, fontSize = 11.5.sp, lineHeight = 15.sp)
        }
        RcSwitch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DecoderInventoryDetails(snapshot: DecoderEngineSnapshot) {
    val p = RcTheme.palette
    val s = RcTheme.style
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(s.buttonShape)
            .background(p.card.copy(alpha = 0.72f))
            .border(1.dp, p.border.copy(alpha = 0.6f), s.buttonShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (snapshot.hardwareCodecs.isNotEmpty()) {
            Text(
                text = "DEVICE HARDWARE VIDEO DECODERS",
                color = p.accent,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                snapshot.hardwareCodecs.forEach { codec ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = codec.label,
                            modifier = Modifier.weight(1f),
                            color = p.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        val (tag, tint) = when {
                            codec.hasHardware -> "HW · ${codec.hardwareDecoderName?.substringAfterLast('.') ?: "MediaCodec"}" to p.success
                            codec.ffmpegAvailable -> "SW · FFmpeg" to p.accent
                            else -> "SW · System" to p.textMuted
                        }
                        Text(
                            text = tag,
                            color = tint,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        if (snapshot.videoFamilies.isNotEmpty()) {
            HorizontalDivider(color = p.border.copy(alpha = 0.5f))
            Text(
                text = "BUILT-IN FFMPEG VIDEO FAMILIES",
                color = p.accent,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
            )
            snapshot.videoFamilies.forEach { family ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(family.title, color = p.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(family.codecsLabel, color = p.textMuted, fontSize = 11.sp, lineHeight = 14.sp)
                    }
                    Text(
                        text = "${family.availableCount}/${family.totalCount}",
                        color = if (family.availableCount > 0) p.success else p.textMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        if (snapshot.audioFamilies.isNotEmpty()) {
            HorizontalDivider(color = p.border.copy(alpha = 0.5f))
            Text(
                text = "BUILT-IN FFMPEG AUDIO FAMILIES",
                color = p.accent,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
            )
            snapshot.audioFamilies.forEach { family ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(family.title, color = p.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(family.codecsLabel, color = p.textMuted, fontSize = 11.sp, lineHeight = 14.sp)
                    }
                    Text(
                        text = "${family.availableCount}/${family.totalCount}",
                        color = if (family.availableCount > 0) p.success else p.textMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        HorizontalDivider(color = p.border.copy(alpha = 0.5f))
        Text(
            text = "CONTAINERS & DEMUXERS",
            color = p.accent,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            snapshot.supportedContainers.forEach { ext ->
                Box(
                    modifier = Modifier
                        .clip(s.buttonShape)
                        .background(p.cardElevated.copy(alpha = 0.85f))
                        .border(1.dp, p.border.copy(alpha = 0.6f), s.buttonShape)
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                ) {
                    Text(ext, color = p.textPrimary, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun EngineLogConsole(logs: List<EngineLogEntry>) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.ROOT) }
    val scroll = rememberScrollState()
    LaunchedEffect(logs.lastOrNull()) {
        if (logs.isNotEmpty()) scroll.scrollTo(scroll.maxValue)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 76.dp, max = 220.dp)
            .clip(s.buttonShape)
            .background(Color(0xFF0A0D12))
            .border(1.dp, p.border.copy(alpha = 0.65f), s.buttonShape)
            .verticalScroll(scroll)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (logs.isEmpty()) {
            Text(
                text = "Waiting for playback events. Play any video to see decoder selection and fallback telemetry.",
                color = p.textMuted,
                fontSize = 11.5.sp,
                fontFamily = FontFamily.Monospace,
            )
        } else {
            logs.forEach { entry ->
                val levelColor = when (entry.level) {
                    EngineLogLevel.INFO -> p.accent
                    EngineLogLevel.FALLBACK -> p.warning
                    EngineLogLevel.WARN -> p.warning
                    EngineLogLevel.ERROR -> Color(0xFFFF6B6B)
                }
                Text(
                    text = "${timeFormat.format(Date(entry.timestampMs))} [${entry.level.tag}] ${entry.category}: ${entry.message}",
                    color = levelColor,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}
