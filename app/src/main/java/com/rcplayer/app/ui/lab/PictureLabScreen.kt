package com.rcplayer.app.ui.lab

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.contracts.styleTokensFor
import com.rcplayer.app.core.model.*
import com.rcplayer.app.ui.adaptive.DeviceLayoutClassifier
import com.rcplayer.app.ui.adaptive.rememberDeviceLayoutProfile
import com.rcplayer.app.ui.components.RcBrandLogo
import com.rcplayer.app.ui.theme.rememberThemePalette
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
    val layout = rememberDeviceLayoutProfile()
    Column(
        modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(p.canvasStart, p.canvasEnd)))
            .padding(horizontal = layout.contentHorizontalPadding),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = p.textPrimary)
            }
            Text("Settings", color = p.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Tag(state.aiState.statusBadge, if (state.aiState.isProcessingActive) p.success else p.accent)
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            if (maxWidth >= 700.dp) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        StyleAndThemeStudio(state, viewModel)
                        Options(state, viewModel, onManageSmbShares)
                        DeviceAdaptationCard()
                    }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        AiPanel(state.settings, state.aiState, viewModel)
                    }
                }
            } else {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    StyleAndThemeStudio(state, viewModel)
                    Options(state, viewModel, onManageSmbShares)
                    AiPanel(state.settings, state.aiState, viewModel)
                    DeviceAdaptationCard()
                }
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
    RcThemeId.MATERIAL_YOU to listOf(Color(0xFF8BE9FD), Color(0xFFB39DFF)),
)

@Composable
private fun StyleAndThemeStudio(state: SettingsLabUiState, vm: PictureLabViewModel) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val settings = state.settings
    val shape = RoundedCornerShape(s.cardCornerRadius)

    var previewStyle by rememberSaveable(settings.uiStyle) { mutableStateOf(settings.uiStyle) }
    var previewTheme by rememberSaveable(settings.themeId) { mutableStateOf(settings.themeId) }
    val hasPendingStyleChange = previewStyle != settings.uiStyle || previewTheme != settings.themeId

    Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("UI Style & Theme Studio", Modifier.weight(1f), p.textPrimary, fontWeight = FontWeight.Bold)
        Tag("${previewStyle.displayName} · ${previewTheme.displayName}", p.accent)
    }

    // Interactive Live Preview BEFORE applying!
    LiveStylePreviewCard(
        style = previewStyle,
        themeId = previewTheme,
        hasPendingChange = hasPendingStyleChange,
        onApply = {
            vm.selectUiStyle(previewStyle)
            vm.selectTheme(previewTheme)
        },
    )

    Spacer(Modifier.height(10.dp))

    // 5 Visual Layout Styles (Glassmorphism, AMOLED Dark, Cyber HUD, Cinema Theater, Minimal Clean)
    Text("Layout Styles (5)", Modifier.padding(bottom = 6.dp), p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RcUiStyle.entries.forEach { style ->
            val selected = previewStyle == style
            val applied = settings.uiStyle == style
            Column(
                Modifier
                    .width(138.dp)
                    .clip(shape)
                    .background(if (selected) p.cardElevated else p.card.copy(alpha = s.cardAlpha))
                    .border(
                        if (selected) 1.5.dp else s.cardBorderWidth,
                        if (selected) p.accent else p.border,
                        shape,
                    )
                    .selectable(selected, role = Role.RadioButton) { previewStyle = style }
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        style.displayName,
                        Modifier.weight(1f),
                        color = if (selected) p.accent else p.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (applied) {
                        Icon(Icons.Default.Check, null, tint = p.success, modifier = Modifier.size(14.dp))
                    }
                }
                Text(
                    style.subtitle,
                    color = p.textMuted,
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    // 6 Color Palettes (tap previews in LiveStylePreviewCard before committing via Apply Style)
    val dynamicPalette = rememberThemePalette(RcThemeId.MATERIAL_YOU)
    Text("Themes (6)", Modifier.padding(top = 12.dp, bottom = 6.dp), p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        swatches.entries.chunked(3).forEach { rowItems ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                rowItems.forEach { (theme, defaultColors) ->
                    val colors = if (theme == RcThemeId.MATERIAL_YOU) {
                        listOf(dynamicPalette.accent, dynamicPalette.secondaryAccent)
                    } else {
                        defaultColors
                    }
                    val selected = previewTheme == theme
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(shape)
                            .background(p.card.copy(alpha = s.cardAlpha))
                            .border(1.dp, if (selected) p.accent else p.border, shape)
                            .selectable(selected, role = Role.RadioButton) {
                                previewTheme = theme
                            }
                            .padding(5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(34.dp)
                                .background(Brush.linearGradient(colors), RoundedCornerShape(s.buttonCornerRadius)),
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
        }
    }
}

@Composable
private fun LiveStylePreviewCard(
    style: RcUiStyle,
    themeId: RcThemeId,
    hasPendingChange: Boolean,
    onApply: () -> Unit,
) {
    val tokens = remember(style) { styleTokensFor(style) }
    val rawPalette = rememberThemePalette(themeId)
    val previewPalette = remember(rawPalette, tokens) {
        if (tokens.forceTrueBlackCanvas) {
            rawPalette.copy(
                canvasStart = Color.Black,
                canvasEnd = Color.Black,
                card = Color(0xFF07090D),
                cardElevated = Color(0xFF0E121A),
            )
        } else {
            rawPalette
        }
    }
    val outerShape = RoundedCornerShape(tokens.cardCornerRadius)
    val innerShape = RoundedCornerShape(tokens.buttonCornerRadius)

    Column(
        Modifier
            .fillMaxWidth()
            .clip(outerShape)
            .background(Brush.linearGradient(listOf(previewPalette.canvasStart, previewPalette.canvasEnd)))
            .border(
                tokens.cardBorderWidth,
                previewPalette.accent.copy(alpha = tokens.borderHighlightAlpha),
                outerShape,
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RcBrandLogo(
                size = 26.dp,
                accentOverride = previewPalette.accent,
                secondaryOverride = previewPalette.secondaryAccent,
            )
            Column(Modifier.weight(1f)) {
                Text(
                    "LIVE PREVIEW · ${style.displayName.uppercase()}",
                    color = previewPalette.textPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(style.subtitle, color = previewPalette.textMuted, fontSize = 10.sp, maxLines = 1)
            }
            if (hasPendingChange) {
                Button(
                    onClick = onApply,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    shape = innerShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = previewPalette.accent,
                        contentColor = previewPalette.onAccent,
                    ),
                ) {
                    Text("Apply Style", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                Text(
                    "APPLIED",
                    Modifier
                        .background(previewPalette.success.copy(alpha = 0.18f), innerShape)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    color = previewPalette.success,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // Miniature Player & Media Card preview reflecting exact corner radius, glass alpha, border & density
        Row(
            Modifier
                .fillMaxWidth()
                .clip(outerShape)
                .background(previewPalette.card.copy(alpha = tokens.cardAlpha))
                .border(tokens.cardBorderWidth, previewPalette.border, outerShape)
                .padding(if (tokens.compactDensity) 7.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .width(if (tokens.largePosterThumbnails) 84.dp else 64.dp)
                    .height(if (tokens.largePosterThumbnails) 48.dp else 40.dp)
                    .clip(innerShape)
                    .background(Brush.linearGradient(listOf(previewPalette.accent.copy(alpha = 0.4f), previewPalette.cardElevated))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("4K Stream · Home NAS", color = previewPalette.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(innerShape)
                        .background(previewPalette.border),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(0.62f)
                            .fillMaxHeight()
                            .background(previewPalette.accent),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        "AI · 2×",
                        Modifier
                            .background(previewPalette.accent.copy(alpha = 0.16f), innerShape)
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                        color = previewPalette.accent,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "SDR / HDR",
                        Modifier
                            .background(previewPalette.secondaryAccent.copy(alpha = 0.16f), innerShape)
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                        color = previewPalette.secondaryAccent,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun Options(state: SettingsLabUiState, vm: PictureLabViewModel, manage: () -> Unit) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val settings = state.settings
    val shape = RoundedCornerShape(s.cardCornerRadius)
    Text(
        "Playback & Network Options",
        Modifier.padding(top = 18.dp, bottom = 8.dp),
        p.textPrimary,
        fontWeight = FontWeight.Bold,
    )
    Column(Modifier.clip(shape).background(p.card.copy(alpha = s.cardAlpha)).border(s.cardBorderWidth, p.border, shape)) {
        Choice(
            "Orientation Mode",
            settings.orientationPreference.label,
            OrientationPreference.entries,
            OrientationPreference::label,
            vm::selectOrientation,
        )
        val hdr = settings.defaultHdrPreference.normalized()
            .takeIf { it in state.availableHdrModes } ?: state.availableHdrModes.first()
        val hdrDetail = when (hdr) {
            HdrModePreference.HDR_REMASTER -> "Real-time SDR → HLG when supported · SDR fallback · real HDR untouched"
            else -> "Auto passthrough for HDR · SDR fallback only when unsupported"
        }
        Choice(
            "HDR / SDR Output Mode",
            "${hdr.label} · $hdrDetail · ${state.hdrStatusSummary}",
            state.availableHdrModes,
            HdrModePreference::label,
            vm::selectHdrPreference,
        )
        if (hdr == HdrModePreference.HDR_REMASTER) {
            var hdrRemasterStrength by remember(settings.hdrRemasterStrengthPercent) {
                mutableFloatStateOf(settings.hdrRemasterStrengthPercent.toFloat())
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text(
                    "HDR Remaster strength · ${hdrRemasterStrength.roundToInt()}%",
                    color = p.textPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                )
                Slider(
                    value = hdrRemasterStrength,
                    onValueChange = { hdrRemasterStrength = it },
                    onValueChangeFinished = { vm.setHdrRemasterStrength(hdrRemasterStrength.roundToInt()) },
                    valueRange = 0f..100f,
                    colors = SliderDefaults.colors(
                        thumbColor = p.accent,
                        activeTrackColor = p.accent,
                        inactiveTrackColor = p.border,
                    ),
                )
                Text(
                    "Requests real-time HLG output from the decoder when it and the display support HLG. Otherwise this strength controls the SDR GPU remaster. HDR source tracks stay untouched.",
                    color = p.textMuted,
                    fontSize = 10.5.sp,
                    lineHeight = 14.sp,
                )
            }
            HorizontalDivider(color = p.border)
        }
        Toggle(
            "Vivid Enhancement",
            "Boost color on SDR video; this is not HDR",
            settings.vividEnabled,
            vm::setVividEnabled,
        )
        Toggle(
            "Sharpen",
            "Add edge detail to SDR video",
            settings.sharpenEnabled,
            vm::setSharpenEnabled,
        )
        Text(
            "Sharpen strength · ${settings.sharpnessPercent}%",
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
            p.textPrimary,
            fontSize = 12.sp,
        )
        Slider(
            value = settings.sharpnessPercent.toFloat(),
            onValueChange = { vm.setSharpnessPercent(it.roundToInt()) },
            enabled = settings.sharpenEnabled,
            valueRange = 0f..100f,
            colors = SliderDefaults.colors(
                thumbColor = p.accent,
                activeTrackColor = p.accent,
                inactiveTrackColor = p.border,
            ),
            modifier = Modifier.padding(horizontal = 14.dp),
        )
        Toggle(
            "Upscale",
            "Render video at a higher output resolution",
            settings.upscaleEnabled,
            vm::setUpscaleEnabled,
        )
        Toggle(
            "AI Enhancement Master Switch",
            if (settings.aiAlwaysOn) "Enabled across video changes when the selected model is supported" else "Disabled; turn on to use the selected AI model",
            settings.aiAlwaysOn,
            vm::setAiAlwaysOn,
        )
        Toggle("SMB Next-Video Prefetch", "4 MB read-ahead buffer", settings.smbPrefetchEnabled, vm::setSmbPrefetchEnabled)
        Toggle("Timeline Scrub Previews", "Show a frame while dragging", settings.scrubPreviewEnabled, vm::setScrubPreviewEnabled)
        SubtitleSizeRow(settings.subtitleSize, vm::selectSubtitleSize)
        Toggle(
            "Background Audio Playback",
            "Keep audio playing when minimized",
            settings.backgroundAudioEnabled,
            vm::setBackgroundAudioEnabled,
        )
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = manage)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Labels("Local Network & Sharing", "${state.savedSharesCount} saved hosts · LAN Scan & Share", Modifier.weight(1f))
            Icon(Icons.Default.ChevronRight, null, tint = p.accent)
        }
    }
    Spacer(Modifier.height(16.dp))
}

@Composable
private fun DeviceAdaptationCard() {
    val p = RcTheme.palette
    val s = RcTheme.style
    val layout = rememberDeviceLayoutProfile()
    val shape = RoundedCornerShape(s.cardCornerRadius)
    var expanded by rememberSaveable { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 24.dp)
            .clip(shape)
            .background(p.card.copy(alpha = s.cardAlpha))
            .border(s.cardBorderWidth, p.border, shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Adaptive Display & Device Support", color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(
                    "${layout.formFactor.displayName} · ${layout.widthDp}×${layout.heightDp}dp (${layout.aspectRatioLabel}) · ${layout.gridColumns}-col",
                    color = p.accent,
                    fontSize = 11.5.sp,
                )
            }
            Icon(Icons.Default.ExpandMore, null, tint = p.accent)
        }
        if (expanded) {
            HorizontalDivider(color = p.border)
            val devices = DeviceLayoutClassifier.supportedDeviceCatalog +
                ("Android TV / Google TV (D-Pad Remote)" to "16:9 / 4K TV · D-Pad focus rings & 5-tab rail navigation")
            devices.forEach { (device, spec) ->
                Column(Modifier.padding(vertical = 2.dp)) {
                    Text(device, color = p.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(spec, color = p.textMuted, fontSize = 10.5.sp)
                }
            }
        }
    }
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
private fun SubtitleSizeRow(selected: SubtitleSizePreset, onSelect: (SubtitleSizePreset) -> Unit) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val pillShape = RoundedCornerShape(s.buttonCornerRadius)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Subtitle Size",
                Modifier.weight(1f),
                color = p.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "${selected.label} · ${selected.textSizeSp.roundToInt()}sp",
                color = p.accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SubtitleSizePreset.entries.forEach { preset ->
                val isSelected = preset == selected
                Box(
                    Modifier
                        .weight(1f)
                        .clip(pillShape)
                        .background(if (isSelected) p.accent.copy(alpha = 0.16f) else p.cardElevated)
                        .border(
                            if (isSelected) 1.25.dp else s.cardBorderWidth,
                            if (isSelected) p.accent else p.border,
                            pillShape,
                        )
                        .selectable(isSelected, role = Role.RadioButton) { onSelect(preset) }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        preset.label,
                        color = if (isSelected) p.accent else p.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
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
private fun AiPanel(settings: PlayerSettings, ai: AiEnhancementUiState, vm: PictureLabViewModel) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val shape = RoundedCornerShape(s.cardCornerRadius)
    var strengthPercent by remember(ai.strengthPercent) { mutableIntStateOf(ai.strengthPercent) }
    var modelSearch by rememberSaveable { mutableStateOf("") }
    var expandedFamilyKeys by rememberSaveable { mutableStateOf("") }
    val expandedFamilies = remember(expandedFamilyKeys) {
        expandedFamilyKeys.split('|').filter(String::isNotBlank).toSet()
    }
    val modelGroups = remember(ai.models, modelSearch) { groupAiModels(ai.models, modelSearch) }
    Column(Modifier.padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "AI Enhancement Models",
                Modifier.weight(1f),
                p.textPrimary,
                fontWeight = FontWeight.Bold,
            )
            Tag("${ai.installedModels.size}/${ai.models.size} INSTALLED", p.accent)
        }
        Text(
            "Anime4K, FSRCNNX, FSRCNN-s, and NNEDI3 NNS16 run as GPU GLSL shaders. Real-ESRGAN AnimeVideo-v3 and Real-CUGAN use genuine NCNN weights. NCNN inference runs in the background; if it falls behind, AI pauses and original frames stay visible. GPU readback can briefly stall. AI enhancement is SDR-only.",
            color = p.textMuted,
            fontSize = 11.5.sp,
            lineHeight = 15.sp,
        )

        val offSelected = ai.activeModelId == null
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background((if (offSelected) p.cardElevated else p.card).copy(alpha = s.cardAlpha))
                .border(s.cardBorderWidth, if (offSelected) p.accent else p.border, shape)
                .selectable(offSelected, role = Role.RadioButton) { vm.selectAiModel(null) }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RadioButton(offSelected, null, colors = RadioButtonDefaults.colors(p.accent, p.textMuted))
            Labels(
                "Off (Native Video)",
                if (!settings.aiAlwaysOn) "AI enhancement is disabled in Settings" else "Direct hardware decode without GPU neural shaders",
                Modifier.weight(1f),
            )
            if (offSelected) Tag("SELECTED", p.accent)
        }

        OutlinedTextField(
            value = modelSearch,
            onValueChange = { modelSearch = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("Search models or families", color = p.textMuted) },
            leadingIcon = { Icon(Icons.Default.Search, null, tint = p.textMuted) },
            trailingIcon = if (modelSearch.isNotEmpty()) {
                {
                    IconButton(onClick = { modelSearch = "" }) {
                        Icon(Icons.Default.Close, "Clear model search", tint = p.textMuted)
                    }
                }
            } else null,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = p.accent,
                unfocusedBorderColor = p.border,
                focusedContainerColor = p.card.copy(alpha = s.cardAlpha),
                unfocusedContainerColor = p.card.copy(alpha = s.cardAlpha),
                focusedTextColor = p.textPrimary,
                unfocusedTextColor = p.textPrimary,
                cursorColor = p.accent,
            ),
        )

        modelGroups.forEach { group ->
            val familyKey = group.family.name
            val isExpanded = modelSearch.isNotBlank() || familyKey in expandedFamilies
            val installedCount = group.models.count { it.isInstalled }
            val hasSelection = group.models.any {
                it.spec.id == ai.activeModelId && it.isInstalled && settings.aiAlwaysOn
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .animateContentSize(animationSpec = tween(180))
                    .clip(shape)
                    .background(p.card.copy(alpha = s.cardAlpha))
                    .border(s.cardBorderWidth, if (hasSelection) p.accent else p.border, shape),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) {
                            val next = if (familyKey in expandedFamilies) {
                                expandedFamilies - familyKey
                            } else {
                                expandedFamilies + familyKey
                            }
                            expandedFamilyKeys = next.joinToString("|")
                        }
                        .padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        if (isExpanded) Icons.Default.ExpandMore else Icons.Default.ChevronRight,
                        contentDescription = if (isExpanded) "Collapse ${group.family.title}" else "Expand ${group.family.title}",
                        tint = if (hasSelection) p.accent else p.textMuted,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(group.family.title, color = p.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                        Text(
                            buildString {
                                append("${group.models.size} ${if (group.models.size == 1) "model" else "models"}")
                                if (installedCount > 0) append(" · $installedCount installed")
                            },
                            color = p.textMuted,
                            fontSize = 10.5.sp,
                        )
                    }
                    if (hasSelection) Tag("SELECTED", p.accent)
                    Text(
                        "${group.models.size}",
                        Modifier
                            .background(p.cardElevated, RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        color = p.textMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (isExpanded) {
                    Column(
                        Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        group.models.forEach { status ->
                            AiModelRow(
                                status = status,
                                isSelected = ai.activeModelId == status.spec.id && status.isInstalled && settings.aiAlwaysOn,
                                onSelect = {
                                    if (!settings.aiAlwaysOn) vm.setAiAlwaysOn(true)
                                    vm.selectAiModel(status.spec.id)
                                },
                                onDownload = { vm.downloadAiModel(status.spec.id) },
                                onCancel = { vm.cancelAiDownload(status.spec.id) },
                                onDelete = { vm.deleteAiModel(status.spec.id) },
                            )
                        }
                    }
                }
            }
        }
        if (modelGroups.isEmpty()) {
            Text(
                "No models match “$modelSearch”. Try a family name such as Anime4K or Real-ESRGAN.",
                Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                color = p.textMuted,
                fontSize = 12.sp,
            )
        }

        val hasSelectedModel = isAiStrengthControlEnabled(ai, settings.aiAlwaysOn)
        Row(
            Modifier.padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Enhancement Strength · ${strengthPercent}%", Modifier.weight(1f), p.textPrimary, fontSize = 13.sp)
            Tag(
                text = aiStrengthSelectionTag(ai, settings.aiAlwaysOn),
                color = if (hasSelectedModel) p.accent else p.textMuted,
            )
        }
        Slider(
            value = strengthPercent.toFloat(),
            onValueChange = { strengthPercent = it.roundToInt() },
            onValueChangeFinished = { vm.setAiStrength(strengthPercent) },
            enabled = hasSelectedModel,
            valueRange = 0f..100f,
            colors = SliderDefaults.colors(
                thumbColor = p.accent,
                activeTrackColor = p.accent,
                inactiveTrackColor = p.border,
            ),
        )
    }
}

internal fun isAiStrengthControlEnabled(
    ai: AiEnhancementUiState,
    aiAlwaysOn: Boolean,
): Boolean = aiAlwaysOn && ai.activeModel != null

internal fun aiStrengthSelectionTag(
    ai: AiEnhancementUiState,
    aiAlwaysOn: Boolean,
): String = when {
    !aiAlwaysOn -> "AI ALWAYS OFF"
    ai.activeModel != null -> "READY FOR PLAYBACK"
    else -> "SELECT MODEL"
}

internal fun aiModelRowStatusTag(isSelected: Boolean): String =
    if (isSelected) "SELECTED" else "READY"

@Composable
private fun AiModelRow(
    status: AiModelStatus,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val shape = RoundedCornerShape(s.cardCornerRadius)
    val spec = status.spec
    val runtimeSize = if (spec.runtime == AiModelRuntime.NCNN) String.format(java.util.Locale.ROOT, "%.2f MiB weights", spec.totalArtifactBytes / (1024.0 * 1024.0)) else "${(spec.sizeBytes / 1024L).coerceAtLeast(1L)} KB shader"
    val runtimeLabel = if (spec.runtime == AiModelRuntime.NCNN) "NCNN inference" else "GPU shader"
    // Keep offscreen catalog rows cheap to compose. Animate progress only while a download is active.
    val animatedProgress = if (status.installState == AiModelInstallState.DOWNLOADING) {
        animateFloatAsState(
            targetValue = status.downloadProgress.coerceIn(0f, 1f),
            animationSpec = tween(180),
            label = "aiModelDownloadProgress",
        ).value
    } else {
        status.downloadProgress.coerceIn(0f, 1f)
    }
    val rowBackground = (if (isSelected) p.cardElevated else p.card).copy(alpha = s.cardAlpha)
    val rowBorder = if (isSelected) p.accent else p.border
    val rowModifier = Modifier
        .fillMaxWidth()
        .clip(shape)
        .background(rowBackground)
        .border(s.cardBorderWidth, rowBorder, shape)
        .let { base ->
            if (status.isInstalled) base.selectable(isSelected, role = Role.RadioButton, onClick = onSelect)
            else base
        }
        .padding(horizontal = 12.dp, vertical = 8.dp)

    Column(rowModifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (status.isInstalled) {
                RadioButton(isSelected, null, colors = RadioButtonDefaults.colors(p.accent, p.textMuted))
            }
            Column(Modifier.weight(1f)) {
                Text(spec.displayName, color = p.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                Text(spec.subtitle, color = p.textMuted, fontSize = 11.5.sp, lineHeight = 15.sp)
                Text(
                    "${spec.repoName} · ${spec.scaleFactor}× · $runtimeLabel · $runtimeSize · ${spec.license}",
                    color = p.textMuted.copy(alpha = 0.8f),
                    fontSize = 10.5.sp,
                )
                if (status.isInstalled) {
                    Text(
                        if (isSelected && spec.runtime == AiModelRuntime.NCNN) "Selected · background SDR inference; enhancement depends on device speed"
                        else if (isSelected) "Selected · ready for SDR playback"
                        else "Downloaded · tap this row to select for SDR playback",
                        color = p.accent,
                        fontSize = 10.5.sp,
                    )
                }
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
                        Tag(aiModelRowStatusTag(isSelected), if (isSelected) p.accent else p.textMuted)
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
                    progress = { animatedProgress },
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
