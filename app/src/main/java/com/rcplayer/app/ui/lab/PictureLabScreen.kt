package com.rcplayer.app.ui.lab

import android.content.res.Configuration
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.model.*
import kotlin.math.roundToInt

@Composable
fun SettingsPictureLabScreen(
    viewModel: PictureLabViewModel,
    onManageSmbShares: () -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val p = RcTheme.palette
    val wide = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    Column(
        modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(p.canvasStart, p.canvasEnd)))
            .padding(horizontal = 16.dp),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = p.textPrimary)
            }
            Text("Settings", color = p.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Tag(state.aiState.statusBadge, if (state.aiState.isProcessingActive) p.success else p.accent)
        }
        if (wide) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Options(state, viewModel, onManageSmbShares)
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    AiPanel(state.aiState, viewModel)
                }
            }
        } else {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Options(state, viewModel, onManageSmbShares)
                AiPanel(state.aiState, viewModel)
            }
        }
    }
}

@Composable
private fun Tag(text: String, color: Color = RcTheme.palette.accent) {
    Text(
        text,
        Modifier
            .background(color.copy(alpha = .14f), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 4.dp),
        color,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun Labels(title: String, detail: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(vertical = 8.dp)) {
        Text(title, color = RcTheme.palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(detail, color = RcTheme.palette.textMuted, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

private val swatches = mapOf(
    RcThemeId.PULSE to listOf(Color(0xFF5AE2D1), Color(0xFF0B1724)),
    RcThemeId.AURORA to listOf(Color(0xFFA99AFF), Color(0xFF15122B)),
    RcThemeId.EMBER to listOf(Color(0xFFEFB96B), Color(0xFF21170C)),
    RcThemeId.OLED_BLACK to listOf(Color(0xFF00E5FF), Color.Black),
    RcThemeId.GLACIER to listOf(Color(0xFF63B3FF), Color(0xFF111D2E)),
)

@Composable
private fun Options(state: SettingsLabUiState, vm: PictureLabViewModel, manage: () -> Unit) {
    val p = RcTheme.palette
    val settings = state.settings
    val shape = RoundedCornerShape(12.dp)
    Text("Themes (5)", Modifier.padding(vertical = 8.dp), p.textPrimary, fontWeight = FontWeight.Bold)
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        swatches.forEach { (theme, colors) ->
            val selected = settings.themeId == theme
            Column(
                Modifier
                    .weight(1f)
                    .clip(shape)
                    .background(p.card)
                    .border(1.dp, if (selected) p.accent else p.border, shape)
                    .selectable(selected, role = Role.RadioButton) { vm.selectTheme(theme) }
                    .padding(5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .background(Brush.linearGradient(colors), shape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        Box(
                            Modifier
                                .size(20.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.Black.copy(alpha = 0.6f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
                        }
                    }
                }
                Text(
                    theme.displayName,
                    color = if (selected) p.accent else p.textPrimary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    Text(
        "Playback & Network Options",
        Modifier.padding(top = 18.dp, bottom = 8.dp),
        p.textPrimary,
        fontWeight = FontWeight.Bold,
    )
    Column(Modifier.clip(shape).background(p.card).border(1.dp, p.border, shape)) {
        Choice(
            "Orientation Mode",
            settings.orientationPreference.label,
            OrientationPreference.entries,
            OrientationPreference::label,
            vm::selectOrientation,
        )
        val hdr = settings.defaultHdrPreference.takeIf { it in state.availableHdrModes } ?: state.availableHdrModes.first()
        Choice(
            "HDR Output Mode",
            hdr.label + " · " + state.hdrStatusSummary,
            state.availableHdrModes,
            HdrModePreference::label,
            vm::selectHdrPreference,
        )
        Toggle("SMB Next-Video Prefetch", "4 MB read-ahead buffer", settings.smbPrefetchEnabled, vm::setSmbPrefetchEnabled)
        Toggle("Timeline Scrub Previews", "Show a frame while dragging", settings.scrubPreviewEnabled, vm::setScrubPreviewEnabled)
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = manage)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Labels("Manage SMB Shares", "${state.savedSharesCount} saved", Modifier.weight(1f))
            Icon(Icons.Default.ChevronRight, null, tint = p.accent)
        }
    }
    Spacer(Modifier.height(16.dp))
}

@Composable
private fun <T> Choice(title: String, detail: String, items: List<T>, label: (T) -> String, select: (T) -> Unit) {
    val p = RcTheme.palette
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { expanded = true }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Labels(title, detail, Modifier.weight(1f))
            Icon(Icons.Default.ExpandMore, null, tint = p.accent)
        }
        DropdownMenu(expanded, { expanded = false }, containerColor = p.cardElevated) {
            items.forEach { item ->
                DropdownMenuItem(text = { Text(label(item), color = p.textPrimary) }, onClick = {
                    expanded = false
                    select(item)
                })
            }
        }
    }
    HorizontalDivider(color = p.border)
}

@Composable
private fun Toggle(title: String, detail: String, checked: Boolean, change: (Boolean) -> Unit) {
    val p = RcTheme.palette
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(checked, role = Role.Switch, onValueChange = change)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Labels(title, detail, Modifier.weight(1f))
        Switch(
            checked,
            null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = p.onAccent,
                checkedTrackColor = p.accent,
                uncheckedThumbColor = p.textMuted,
                uncheckedTrackColor = p.cardElevated,
                uncheckedBorderColor = p.border,
            ),
        )
    }
    HorizontalDivider(color = p.border)
}

@Composable
private fun AiPanel(ai: AiEnhancementUiState, vm: PictureLabViewModel) {
    val p = RcTheme.palette
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "AI Super-Resolution Models",
                Modifier.weight(1f),
                p.textPrimary,
                fontWeight = FontWeight.Bold,
            )
            Tag("${ai.installedModels.size}/${ai.models.size} INSTALLED", p.accent)
        }

        // Off option (always available)
        val offSelected = ai.activeModelId == null
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(if (offSelected) p.cardElevated else p.card)
                .border(1.dp, if (offSelected) p.accent else p.border, shape)
                .selectable(offSelected, role = Role.RadioButton) { vm.selectAiModel(null) }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RadioButton(offSelected, null, colors = RadioButtonDefaults.colors(p.accent, p.textMuted))
            Labels("Off (Native Video)", "Direct hardware decode without GPU neural shaders", Modifier.weight(1f))
            if (offSelected) Tag("ACTIVE", p.accent)
        }

        // Downloadable GitHub CNN Models
        ai.models.forEach { status ->
            AiModelRow(
                status = status,
                isActive = ai.activeModelId == status.spec.id && status.isInstalled,
                onSelect = { vm.selectAiModel(status.spec.id) },
                onDownload = { vm.downloadAiModel(status.spec.id) },
                onCancel = { vm.cancelAiDownload(status.spec.id) },
                onDelete = { vm.deleteAiModel(status.spec.id) },
            )
        }

        Row(
            Modifier.padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Enhancement Strength · ${ai.strengthPercent}%", Modifier.weight(1f), p.textPrimary, fontSize = 13.sp)
            Tag(if (ai.isProcessingActive) "LIVE GPU" else "SELECT MODEL", if (ai.isProcessingActive) p.success else p.textMuted)
        }
        Slider(
            value = ai.strengthPercent.toFloat(),
            onValueChange = { vm.setAiStrength(it.roundToInt()) },
            enabled = ai.isProcessingActive,
            valueRange = 0f..100f,
            colors = SliderDefaults.colors(
                thumbColor = p.accent,
                activeTrackColor = p.accent,
                inactiveTrackColor = p.border,
            ),
        )
    }
}

@Composable
private fun AiModelRow(
    status: AiModelStatus,
    isActive: Boolean,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val p = RcTheme.palette
    val shape = RoundedCornerShape(12.dp)
    val spec = status.spec
    val sizeKb = (spec.sizeBytes / 1024L).coerceAtLeast(1L)
    val rowModifier = Modifier
        .fillMaxWidth()
        .clip(shape)
        .background(if (isActive) p.cardElevated else p.card)
        .border(1.dp, if (isActive) p.accent else p.border, shape)
        .let { base ->
            if (status.isInstalled) base.selectable(isActive, role = Role.RadioButton, onClick = onSelect)
            else base
        }
        .padding(horizontal = 12.dp, vertical = 8.dp)

    Column(rowModifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (status.isInstalled) {
                RadioButton(isActive, null, colors = RadioButtonDefaults.colors(p.accent, p.textMuted))
            }
            Column(Modifier.weight(1f)) {
                Text(spec.displayName, color = p.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                Text(spec.subtitle, color = p.textMuted, fontSize = 11.5.sp, lineHeight = 15.sp)
                Text(
                    "${spec.repoName} · ${spec.scaleFactor}× · ${sizeKb} KB · ${spec.license}",
                    color = p.textMuted.copy(alpha = 0.8f),
                    fontSize = 10.5.sp,
                )
            }
            when (status.installState) {
                AiModelInstallState.NOT_INSTALLED, AiModelInstallState.FAILED -> {
                    FilledTonalButton(
                        onClick = onDownload,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = p.accent.copy(alpha = 0.16f),
                            contentColor = p.accent,
                        ),
                    ) {
                        Icon(Icons.Default.Download, null, Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (status.installState == AiModelInstallState.FAILED) "Retry" else "Download", fontSize = 11.sp)
                    }
                }
                AiModelInstallState.DOWNLOADING -> {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Default.Close, "Cancel download", tint = p.warning)
                    }
                }
                AiModelInstallState.INSTALLED -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Tag(if (isActive) "ACTIVE" else "READY", if (isActive) p.success else p.accent)
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Default.Delete, "Delete ${spec.displayName}", tint = p.textMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
        if (status.installState == AiModelInstallState.DOWNLOADING) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LinearProgressIndicator(
                    progress = { status.downloadProgress.coerceIn(0f, 1f) },
                    modifier = Modifier.weight(1f),
                    color = p.accent,
                    trackColor = p.border,
                )
                Text("${(status.downloadProgress * 100).roundToInt()}%", color = p.accent, fontSize = 11.sp)
            }
        }
        status.errorMessage?.let { err ->
            Text(err, color = p.error, fontSize = 11.sp)
        }
    }
}
