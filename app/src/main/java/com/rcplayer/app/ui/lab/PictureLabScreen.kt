package com.rcplayer.app.ui.lab

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import com.rcplayer.app.core.contracts.styleSurfaceBrush
import com.rcplayer.app.core.contracts.styleTokensFor
import com.rcplayer.app.core.model.AiEnhancementUiState
import com.rcplayer.app.core.model.AiModelInstallState
import com.rcplayer.app.core.model.AiModelRuntime
import com.rcplayer.app.core.model.totalArtifactBytes
import com.rcplayer.app.core.model.AiModelStatus
import com.rcplayer.app.core.model.GestureSensitivity
import com.rcplayer.app.core.model.HdrModePreference
import com.rcplayer.app.core.model.OrientationPreference
import com.rcplayer.app.core.model.PlayerSettings
import com.rcplayer.app.core.model.RcThemeId
import com.rcplayer.app.core.model.RcUiStyle
import com.rcplayer.app.core.model.SubtitleSizePreset
import com.rcplayer.app.ui.adaptive.DeviceLayoutClassifier
import com.rcplayer.app.ui.adaptive.rememberDeviceLayoutProfile
import com.rcplayer.app.ui.components.RcBrandLogo
import com.rcplayer.app.ui.theme.rememberThemePalette
import java.util.Locale
import kotlin.math.roundToInt

private enum class SettingsTab(val label: String) {
    PICTURE_AI("Picture & AI"),
    APPEARANCE("Appearance"),
    GESTURES_PLAYBACK("Gestures & Playback"),
}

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
    var selectedTab by rememberSaveable { mutableStateOf(SettingsTab.PICTURE_AI) }

    // AI catalog search & expansion state hoisted so LazyColumn virtualizes every row cleanly
    var modelSearch by rememberSaveable { mutableStateOf("") }
    var expandedFamilyKeys by rememberSaveable { mutableStateOf("") }
    val expandedFamilies = remember(expandedFamilyKeys) {
        expandedFamilyKeys.split('|').filter(String::isNotBlank).toSet()
    }
    val modelGroups = remember(state.aiState.models, modelSearch) {
        groupAiModels(state.aiState.models, modelSearch)
    }

    val toggleFamily: (String) -> Unit = { key ->
        val next = if (key in expandedFamilies) expandedFamilies - key else expandedFamilies + key
        expandedFamilyKeys = next.joinToString("|")
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(p.canvasStart, p.canvasEnd)))
            .padding(horizontal = layout.contentHorizontalPadding),
    ) {
        // Unified OLED Settings Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = p.textPrimary)
                }
            }
            Text(
                text = "Settings",
                color = p.textPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.weight(1f))
            Tag(
                text = state.aiState.statusBadge,
                color = if (state.aiState.isProcessingActive) p.success else p.accent,
            )
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            if (maxWidth >= 700.dp) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item(key = "section_appearance_studio") {
                            StyleAndThemeStudio(state, viewModel)
                        }
                        item(key = "section_gestures_card") {
                            GestureModeSettingsCard(state.settings, viewModel)
                        }
                        item(key = "section_playback_options") {
                            PlaybackAndNetworkCard(state, viewModel, onManageSmbShares)
                        }
                        item(key = "section_device_adaptation") {
                            DeviceAdaptationCard()
                        }
                    }
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        pictureAndAiItems(
                            state = state,
                            vm = viewModel,
                            modelSearch = modelSearch,
                            onModelSearchChange = { modelSearch = it },
                            modelGroups = modelGroups,
                            expandedFamilies = expandedFamilies,
                            onToggleFamily = toggleFamily,
                        )
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    SettingsSegmentedTabs(
                        selected = selectedTab,
                        onSelect = { selectedTab = it },
                        modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        when (selectedTab) {
                            SettingsTab.PICTURE_AI -> pictureAndAiItems(
                                state = state,
                                vm = viewModel,
                                modelSearch = modelSearch,
                                onModelSearchChange = { modelSearch = it },
                                modelGroups = modelGroups,
                                expandedFamilies = expandedFamilies,
                                onToggleFamily = toggleFamily,
                            )

                            SettingsTab.APPEARANCE -> {
                                item(key = "tab_appearance_studio") {
                                    StyleAndThemeStudio(state, viewModel)
                                }
                                item(key = "tab_device_adaptation") {
                                    DeviceAdaptationCard()
                                }
                            }

                            SettingsTab.GESTURES_PLAYBACK -> {
                                item(key = "tab_gestures_card") {
                                    GestureModeSettingsCard(state.settings, viewModel)
                                }
                                item(key = "tab_playback_options") {
                                    PlaybackAndNetworkCard(state, viewModel, onManageSmbShares)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.pictureAndAiItems(
    state: SettingsLabUiState,
    vm: PictureLabViewModel,
    modelSearch: String,
    onModelSearchChange: (String) -> Unit,
    modelGroups: List<AiModelFamilyGroup>,
    expandedFamilies: Set<String>,
    onToggleFamily: (String) -> Unit,
) {
    val settings = state.settings
    val ai = state.aiState

    item(key = "picture_tuning_card") {
        PictureEnhancementCard(state, vm)
    }

    item(key = "ai_catalog_header") {
        AiCatalogHeader(
            settings = settings,
            ai = ai,
            modelSearch = modelSearch,
            onModelSearchChange = onModelSearchChange,
            onSelectOff = { vm.selectAiModel(null) },
        )
    }

    modelGroups.forEach { group ->
        val familyKey = group.id
        val isExpanded = modelSearch.isNotBlank() || familyKey in expandedFamilies
        val installedCount = group.models.count { it.isInstalled }
        val hasSelection = group.models.any {
            it.spec.id == ai.activeModelId && it.isInstalled && settings.aiAlwaysOn
        }
        item(key = "family_${group.id}") {
            AiFamilyHeaderRow(
                group = group,
                isExpanded = isExpanded,
                installedCount = installedCount,
                hasSelection = hasSelection,
                onToggle = { onToggleFamily(familyKey) },
            )
        }
        if (isExpanded) {
            items(
                items = group.models,
                key = { status -> "model_${status.spec.id}" },
            ) { status ->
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

    if (modelGroups.isEmpty()) {
        item(key = "ai_empty_search") {
            Text(
                text = "No models match “$modelSearch”. Try Anime4K, FSRCNN, or Real-ESRGAN.",
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                color = RcTheme.palette.textMuted,
                fontSize = 12.sp,
            )
        }
    }

    item(key = "ai_strength_slider_card") {
        AiStrengthCard(ai = ai, aiAlwaysOn = settings.aiAlwaysOn, onChangeFinished = vm::setAiStrength)
    }
}

@Composable
private fun SettingsSegmentedTabs(
    selected: SettingsTab,
    onSelect: (SettingsTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val fill = if (s.forceTrueBlackCanvas) AiOledSurface else p.card
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(fill)
            .border(0.75.dp, p.border.copy(alpha = 0.7f), CircleShape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        SettingsTab.entries.forEach { tab ->
            val isSelected = tab == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) p.accent.copy(alpha = 0.18f) else Color.Transparent)
                    .selectable(isSelected, role = Role.Tab) { onSelect(tab) }
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = tab.label,
                    color = if (isSelected) p.accent else p.textMuted,
                    fontSize = 11.5.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun Tag(text: String, color: Color = RcTheme.palette.accent) {
    Text(
        text = text,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        color = color,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun Labels(title: String, detail: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, color = RcTheme.palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(detail, color = RcTheme.palette.textMuted, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

@Composable
private fun SettingsSurfaceCard(
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val shape = RoundedCornerShape(s.cardCornerRadius)
    val fill = if (s.forceTrueBlackCanvas) AiOledSurface else p.card
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(fill.copy(alpha = s.cardAlpha))
            .border(0.75.dp, if (highlighted) p.accent.copy(alpha = 0.45f) else p.border.copy(alpha = 0.7f), shape),
        content = content,
    )
}

@Composable
private fun PictureEnhancementCard(state: SettingsLabUiState, vm: PictureLabViewModel) {
    val p = RcTheme.palette
    val settings = state.settings
    val hdr = settings.defaultHdrPreference.normalized()
        .takeIf { it in state.availableHdrModes } ?: state.availableHdrModes.first()
    val hdrDetail = when (hdr) {
        HdrModePreference.HDR_REMASTER -> "Real-time SDR → HLG when supported · real HDR untouched"
        else -> "Auto passthrough for HDR · SDR fallback when unsupported"
    }

    var localSharpness by remember(settings.sharpnessPercent) {
        mutableFloatStateOf(settings.sharpnessPercent.toFloat())
    }
    var localHdrRemaster by remember(settings.hdrRemasterStrengthPercent) {
        mutableFloatStateOf(settings.hdrRemasterStrengthPercent.toFloat())
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Picture Processing", color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        SettingsSurfaceCard {
            Choice(
                title = "HDR / SDR Output Mode",
                detail = "${hdr.label} · $hdrDetail · ${state.hdrStatusSummary}",
                items = state.availableHdrModes,
                label = HdrModePreference::label,
                select = vm::selectHdrPreference,
            )
            if (hdr == HdrModePreference.HDR_REMASTER) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "HDR Remaster strength",
                            modifier = Modifier.weight(1f),
                            color = p.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "${localHdrRemaster.roundToInt()}%",
                            color = p.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                        )
                    }
                    Slider(
                        value = localHdrRemaster,
                        onValueChange = { localHdrRemaster = it },
                        onValueChangeFinished = { vm.setHdrRemasterStrength(localHdrRemaster.roundToInt()) },
                        valueRange = 0f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = p.accent,
                            activeTrackColor = p.accent,
                            inactiveTrackColor = p.border,
                        ),
                    )
                    Text(
                        text = "Requests real-time HLG output when supported; otherwise controls the SDR GPU remaster.",
                        color = p.textMuted,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                    )
                }
                HorizontalDivider(color = p.border.copy(alpha = 0.6f))
            }
            Toggle(
                title = "Vivid Enhancement",
                detail = "Boost color on SDR video; this is not HDR",
                checked = settings.vividEnabled,
                change = vm::setVividEnabled,
            )
            Toggle(
                title = "Sharpen",
                detail = "Add edge detail to SDR video",
                checked = settings.sharpenEnabled,
                change = vm::setSharpenEnabled,
            )
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Sharpen strength",
                        modifier = Modifier.weight(1f),
                        color = if (settings.sharpenEnabled) p.textPrimary else p.textMuted,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "${localSharpness.roundToInt()}%",
                        color = if (settings.sharpenEnabled) p.accent else p.textMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                    )
                }
                Slider(
                    value = localSharpness,
                    onValueChange = { localSharpness = it },
                    onValueChangeFinished = { vm.setSharpnessPercent(localSharpness.roundToInt()) },
                    enabled = settings.sharpenEnabled,
                    valueRange = 0f..100f,
                    colors = SliderDefaults.colors(
                        thumbColor = p.accent,
                        activeTrackColor = p.accent,
                        inactiveTrackColor = p.border,
                    ),
                )
            }
            HorizontalDivider(color = p.border.copy(alpha = 0.6f))
            Toggle(
                title = "Upscale",
                detail = "Render video at a higher output resolution",
                checked = settings.upscaleEnabled,
                change = vm::setUpscaleEnabled,
            )
            Toggle(
                title = "AI Enhancement Master Switch",
                detail = if (settings.aiAlwaysOn) "Enabled across video changes for supported models" else "Disabled; turn on to run the selected AI model",
                checked = settings.aiAlwaysOn,
                showDivider = false,
                change = vm::setAiAlwaysOn,
            )
        }
    }
}

@Composable
private fun AiCatalogHeader(
    settings: PlayerSettings,
    ai: AiEnhancementUiState,
    modelSearch: String,
    onModelSearchChange: (String) -> Unit,
    onSelectOff: () -> Unit,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val shape = RoundedCornerShape(s.cardCornerRadius)
    val fill = if (s.forceTrueBlackCanvas) AiOledSurface else p.card

    Column(
        modifier = Modifier.padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "AI Enhancement Models",
                modifier = Modifier.weight(1f),
                color = p.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
            Tag("${ai.installedModels.size}/${ai.models.size} INSTALLED", p.accent)
        }
        Text(
            text = "Anime4K, FSRCNNX, FSRCNN-s & NNEDI3 run as GPU GLSL shaders. Real-ESRGAN and Real-CUGAN use NCNN neural inference in the background. SDR-only.",
            color = p.textMuted,
            fontSize = 12.sp,
            lineHeight = 16.sp,
        )

        val offSelected = ai.activeModelId == null
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 54.dp)
                .clip(shape)
                .background((if (offSelected) p.cardElevated else fill).copy(alpha = s.cardAlpha))
                .border(0.75.dp, if (offSelected) p.accent.copy(alpha = 0.7f) else p.border.copy(alpha = 0.7f), shape)
                .selectable(offSelected, role = Role.RadioButton, onClick = onSelectOff)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RadioButton(offSelected, null, colors = RadioButtonDefaults.colors(p.accent, p.textMuted))
            Labels(
                title = "Off (Native Video)",
                detail = if (!settings.aiAlwaysOn) "AI enhancement is disabled" else "Direct hardware decode without shaders",
                modifier = Modifier.weight(1f),
            )
            if (offSelected) Tag("SELECTED", p.accent)
        }

        OutlinedTextField(
            value = modelSearch,
            onValueChange = onModelSearchChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("Search models or families", color = p.textMuted, fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = p.textMuted) },
            trailingIcon = if (modelSearch.isNotEmpty()) {
                {
                    IconButton(onClick = { onModelSearchChange("") }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Clear model search", tint = p.textMuted)
                    }
                }
            } else {
                null
            },
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = p.accent,
                unfocusedBorderColor = p.border.copy(alpha = 0.7f),
                focusedContainerColor = fill.copy(alpha = s.cardAlpha),
                unfocusedContainerColor = fill.copy(alpha = s.cardAlpha),
                focusedTextColor = p.textPrimary,
                unfocusedTextColor = p.textPrimary,
                cursorColor = p.accent,
            ),
        )
    }
}

@Composable
private fun AiStrengthCard(
    ai: AiEnhancementUiState,
    aiAlwaysOn: Boolean,
    onChangeFinished: (Int) -> Unit,
) {
    val p = RcTheme.palette
    var localStrength by remember(ai.strengthPercent) {
        mutableFloatStateOf(ai.strengthPercent.toFloat())
    }
    val hasSelectedModel = isAiStrengthControlEnabled(ai, aiAlwaysOn)
    SettingsSurfaceCard(modifier = Modifier.padding(top = 4.dp)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Enhancement Strength · ${localStrength.roundToInt()}%",
                    modifier = Modifier.weight(1f),
                    color = p.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                )
                Tag(
                    text = aiStrengthSelectionTag(ai, aiAlwaysOn),
                    color = if (hasSelectedModel) p.accent else p.textMuted,
                )
            }
            Slider(
                value = localStrength,
                onValueChange = { localStrength = it },
                onValueChangeFinished = { onChangeFinished(localStrength.roundToInt()) },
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
}

@Composable
private fun GestureModeSettingsCard(
    settings: PlayerSettings,
    vm: PictureLabViewModel,
) {
    val p = RcTheme.palette
    val masterOn = settings.gesturesEnabled

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.TouchApp, contentDescription = null, tint = p.accent, modifier = Modifier.size(18.dp))
            Text("Gesture Mode", color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Tag(if (masterOn) "ENABLED" else "DISABLED", if (masterOn) p.accent else p.textMuted)
        }
        SettingsSurfaceCard(highlighted = masterOn) {
            Toggle(
                title = "Gesture Mode",
                detail = "Enable touch gestures across the video player",
                checked = masterOn,
                change = vm::setGesturesEnabled,
            )

            Column(modifier = Modifier.alpha(if (masterOn) 1f else 0.45f)) {
                Toggle(
                    title = "Left Brightness Swipe",
                    detail = "Swipe vertically on the left side for brightness",
                    checked = settings.brightnessGestureEnabled,
                    enabled = masterOn,
                    change = vm::setBrightnessGestureEnabled,
                )
                Toggle(
                    title = "Right Volume Swipe",
                    detail = "Swipe vertically on the right side for volume",
                    checked = settings.volumeGestureEnabled,
                    enabled = masterOn,
                    change = vm::setVolumeGestureEnabled,
                )
                Toggle(
                    title = "Volume Boost (100% → 200%)",
                    detail = "Keep swiping up past 100% to boost quiet audio",
                    checked = settings.volumeBoostGestureEnabled,
                    enabled = masterOn && settings.volumeGestureEnabled,
                    change = vm::setVolumeBoostGestureEnabled,
                )
                Toggle(
                    title = "Horizontal Seek Scrub",
                    detail = "Swipe left or right anywhere to scrub timeline",
                    checked = settings.seekGestureEnabled,
                    enabled = masterOn,
                    change = vm::setSeekGestureEnabled,
                )
                Toggle(
                    title = "Double-Tap Seek",
                    detail = "Double-tap left or right edge to skip backward or forward",
                    checked = settings.doubleTapSeekEnabled,
                    enabled = masterOn,
                    change = vm::setDoubleTapSeekEnabled,
                )
                Toggle(
                    title = "Pinch-to-Zoom & Pan",
                    detail = "Two-finger pinch to zoom and drag to pan",
                    checked = settings.pinchZoomEnabled,
                    enabled = masterOn,
                    change = vm::setPinchZoomEnabled,
                )
                Toggle(
                    title = "Long-Press Speed Boost",
                    detail = "Press and hold to temporarily speed up playback",
                    checked = settings.longPressSpeedEnabled,
                    enabled = masterOn,
                    change = vm::setLongPressSpeedEnabled,
                )

                // Segmented selectors
                SegmentedSelectorRow(
                    title = "Double-Tap Step",
                    valueLabel = "${settings.doubleTapSeekSeconds}s",
                    options = listOf(5, 10, 15, 30),
                    selected = settings.doubleTapSeekSeconds,
                    optionLabel = { "${it}s" },
                    enabled = masterOn && settings.doubleTapSeekEnabled,
                    onSelect = vm::setDoubleTapSeekSeconds,
                )

                SegmentedSelectorRow(
                    title = "Long-Press Speed",
                    valueLabel = String.format(Locale.ROOT, "%.1f×", settings.longPressSpeed),
                    options = listOf(1.5f, 2.0f, 2.5f, 3.0f),
                    selected = settings.longPressSpeed,
                    optionLabel = { String.format(Locale.ROOT, "%.1f×", it) },
                    enabled = masterOn && settings.longPressSpeedEnabled,
                    onSelect = vm::setLongPressSpeed,
                )

                SegmentedSelectorRow(
                    title = "Scrub Sensitivity",
                    valueLabel = settings.seekSensitivity.label,
                    options = GestureSensitivity.entries,
                    selected = settings.seekSensitivity,
                    optionLabel = { sensitivity ->
                        when (sensitivity) {
                            GestureSensitivity.LOW -> "Fine 45s"
                            GestureSensitivity.NORMAL -> "Balanced 90s"
                            GestureSensitivity.HIGH -> "Fast 180s"
                        }
                    },
                    enabled = masterOn && settings.seekGestureEnabled,
                    showDivider = false,
                    onSelect = vm::setSeekSensitivity,
                )
            }
        }
    }
}

@Composable
private fun <T> SegmentedSelectorRow(
    title: String,
    valueLabel: String,
    options: List<T>,
    selected: T,
    optionLabel: (T) -> String,
    enabled: Boolean,
    showDivider: Boolean = true,
    onSelect: (T) -> Unit,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val pillShape = RoundedCornerShape(s.buttonCornerRadius)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                color = p.textPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = valueLabel,
                color = p.accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(pillShape)
                        .background(if (isSelected) p.accent.copy(alpha = 0.16f) else p.cardElevated)
                        .border(
                            width = if (isSelected) 1.dp else 0.75.dp,
                            color = if (isSelected) p.accent else p.border.copy(alpha = 0.7f),
                            shape = pillShape,
                        )
                        .selectable(selected = isSelected, enabled = enabled, role = Role.RadioButton) {
                            onSelect(option)
                        }
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = optionLabel(option),
                        color = if (isSelected) p.accent else p.textPrimary,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
    if (showDivider) {
        HorizontalDivider(color = p.border.copy(alpha = 0.6f))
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
    val fill = if (s.forceTrueBlackCanvas) AiOledSurface else p.card

    var previewStyle by rememberSaveable(settings.uiStyle) { mutableStateOf(settings.uiStyle) }
    var previewTheme by rememberSaveable(settings.themeId) { mutableStateOf(settings.themeId) }
    val hasPendingStyleChange = previewStyle != settings.uiStyle || previewTheme != settings.themeId

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "UI Style & Theme Studio",
                modifier = Modifier.weight(1f),
                color = p.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
            Tag("${previewStyle.displayName} · ${previewTheme.displayName}", p.accent)
        }

        LiveStylePreviewCard(
            style = previewStyle,
            themeId = previewTheme,
            hasPendingChange = hasPendingStyleChange,
            onApply = {
                vm.selectUiStyle(previewStyle)
                vm.selectTheme(previewTheme)
            },
        )

        Text("Layout Styles", color = p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RcUiStyle.entries.forEach { style ->
                val selected = previewStyle == style
                val applied = settings.uiStyle == style
                val optionTokens = remember(style) { styleTokensFor(style) }
                val optionShape = RoundedCornerShape(optionTokens.cardCornerRadius)
                Column(
                    modifier = Modifier
                        .width(148.dp)
                        .heightIn(min = 68.dp)
                        .clip(optionShape)
                        .background(styleSurfaceBrush(optionTokens, p))
                        .border(
                            if (selected) optionTokens.cardBorderWidth + 0.5.dp else optionTokens.cardBorderWidth,
                            if (selected) p.accent else p.border.copy(alpha = optionTokens.borderHighlightAlpha),
                            optionShape,
                        )
                        .selectable(selected, role = Role.RadioButton) { previewStyle = style }
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = style.displayName,
                            modifier = Modifier.weight(1f),
                            color = if (selected) p.accent else p.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (applied) {
                            Icon(Icons.Default.Check, null, tint = p.success, modifier = Modifier.size(16.dp))
                        }
                    }
                    Text(
                        text = style.subtitle,
                        color = p.textMuted,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        val dynamicPalette = rememberThemePalette(RcThemeId.MATERIAL_YOU)
        Text("Themes", color = p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            swatches.entries.chunked(3).forEach { rowItems ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowItems.forEach { (theme, defaultColors) ->
                        val colors = if (theme == RcThemeId.MATERIAL_YOU) {
                            listOf(dynamicPalette.accent, dynamicPalette.secondaryAccent)
                        } else {
                            defaultColors
                        }
                        val selected = previewTheme == theme
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 64.dp)
                                .clip(shape)
                                .background(fill.copy(alpha = s.cardAlpha))
                                .border(
                                    if (selected) 1.25.dp else 0.75.dp,
                                    if (selected) p.accent else p.border.copy(alpha = 0.7f),
                                    shape,
                                )
                                .selectable(selected, role = Role.RadioButton) { previewTheme = theme }
                                .padding(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(36.dp)
                                    .background(Brush.linearGradient(colors), RoundedCornerShape(s.buttonCornerRadius)),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) {
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.65f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                            Text(
                                text = theme.displayName,
                                color = if (selected) p.accent else p.textPrimary,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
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
                card = AiOledSurface,
                cardElevated = Color(0xFF12161F),
            )
        } else {
            rawPalette
        }
    }
    val outerShape = RoundedCornerShape(tokens.cardCornerRadius)
    val innerShape = RoundedCornerShape(tokens.buttonCornerRadius)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(outerShape)
            .background(Brush.linearGradient(listOf(previewPalette.canvasStart, previewPalette.canvasEnd)))
            .border(
                tokens.cardBorderWidth,
                previewPalette.accent.copy(alpha = tokens.borderHighlightAlpha),
                outerShape,
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RcBrandLogo(
                size = 28.dp,
                accentOverride = previewPalette.accent,
                secondaryOverride = previewPalette.secondaryAccent,
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = "LIVE PREVIEW · ${style.displayName.uppercase(Locale.ROOT)} · ${tokens.surfaceTreatment.name.replace('_', ' ')}",
                    color = previewPalette.textPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "${style.subtitle} · ${tokens.motionPreset.name.lowercase(Locale.ROOT)} motion",
                    color = previewPalette.textMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (hasPendingChange) {
                Button(
                    onClick = onApply,
                    modifier = Modifier.heightIn(min = 44.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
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
                    text = "APPLIED",
                    modifier = Modifier
                        .background(previewPalette.success.copy(alpha = 0.18f), innerShape)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    color = previewPalette.success,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(outerShape)
                .background(styleSurfaceBrush(tokens, previewPalette))
                .border(tokens.cardBorderWidth, previewPalette.border, outerShape)
                .padding(if (tokens.compactDensity) 8.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(if (tokens.largePosterThumbnails) 84.dp else 64.dp)
                    .height(if (tokens.largePosterThumbnails) 48.dp else 40.dp)
                    .clip(innerShape)
                    .background(Brush.linearGradient(listOf(previewPalette.accent.copy(alpha = 0.4f), previewPalette.cardElevated))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("4K Stream · Home NAS", color = previewPalette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(innerShape)
                        .background(previewPalette.border),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.62f)
                            .fillMaxHeight()
                            .background(previewPalette.accent),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "AI · 2×",
                        modifier = Modifier
                            .background(previewPalette.accent.copy(alpha = 0.16f), innerShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        color = previewPalette.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "SDR / HDR",
                        modifier = Modifier
                            .background(previewPalette.secondaryAccent.copy(alpha = 0.16f), innerShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        color = previewPalette.secondaryAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaybackAndNetworkCard(
    state: SettingsLabUiState,
    vm: PictureLabViewModel,
    manage: () -> Unit,
) {
    val p = RcTheme.palette
    val settings = state.settings
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Playback & Network",
            color = p.textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
        )
        SettingsSurfaceCard {
            Choice(
                title = "Orientation Mode",
                detail = settings.orientationPreference.label,
                items = OrientationPreference.entries,
                label = OrientationPreference::label,
                select = vm::selectOrientation,
            )
            Toggle(
                title = "SMB Next-Video Prefetch",
                detail = "4 MB read-ahead buffer",
                checked = settings.smbPrefetchEnabled,
                change = vm::setSmbPrefetchEnabled,
            )
            Toggle(
                title = "Timeline Scrub Previews",
                detail = "Show a frame while dragging",
                checked = settings.scrubPreviewEnabled,
                change = vm::setScrubPreviewEnabled,
            )
            SubtitleSizeRow(settings.subtitleSize, vm::selectSubtitleSize)
            Toggle(
                title = "Background Audio Playback",
                detail = "Keep audio playing when minimized",
                checked = settings.backgroundAudioEnabled,
                change = vm::setBackgroundAudioEnabled,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clickable(onClick = manage)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Labels(
                    title = "Local Network & Sharing",
                    detail = "${state.savedSharesCount} saved hosts · LAN Scan & Share",
                    modifier = Modifier.weight(1f),
                )
                Icon(Icons.Default.ChevronRight, null, tint = p.accent)
            }
        }
    }
}

@Composable
private fun DeviceAdaptationCard() {
    val p = RcTheme.palette
    val layout = rememberDeviceLayoutProfile()
    var expanded by rememberSaveable { mutableStateOf(false) }

    SettingsSurfaceCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable { expanded = !expanded }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Adaptive Display & Device Support", color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = "${layout.formFactor.displayName} · ${layout.widthDp}×${layout.heightDp}dp (${layout.aspectRatioLabel}) · ${layout.gridColumns}-col",
                    color = p.accent,
                    fontSize = 12.sp,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                )
            }
            Icon(Icons.Default.ExpandMore, null, tint = p.accent)
        }
        if (expanded) {
            HorizontalDivider(color = p.border.copy(alpha = 0.6f))
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val devices = DeviceLayoutClassifier.supportedDeviceCatalog +
                    ("Android TV / Google TV (D-Pad Remote)" to "16:9 / 4K TV · D-Pad focus rings & rail navigation")
                devices.forEach { (device, spec) ->
                    Column(Modifier.padding(vertical = 2.dp)) {
                        Text(device, color = p.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(spec, color = p.textMuted, fontSize = 11.sp)
                    }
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
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable { expanded = true }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Labels(title, detail, Modifier.weight(1f))
            Icon(Icons.Default.ExpandMore, null, tint = p.accent)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = if (RcTheme.style.forceTrueBlackCanvas) Color(0xFF141820) else p.cardElevated,
        ) {
            items.forEach { item ->
                DropdownMenuItem(
                    text = { Text(label(item), color = p.textPrimary) },
                    onClick = {
                        expanded = false
                        select(item)
                    },
                )
            }
        }
    }
    HorizontalDivider(color = p.border.copy(alpha = 0.6f))
}

@Composable
private fun SubtitleSizeRow(selected: SubtitleSizePreset, onSelect: (SubtitleSizePreset) -> Unit) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val pillShape = RoundedCornerShape(s.buttonCornerRadius)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Subtitle Size",
                modifier = Modifier.weight(1f),
                color = p.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "${selected.label} · ${selected.textSizeSp.roundToInt()}sp",
                color = p.accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SubtitleSizePreset.entries.forEach { preset ->
                val isSelected = preset == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(pillShape)
                        .background(if (isSelected) p.accent.copy(alpha = 0.16f) else p.cardElevated)
                        .border(
                            if (isSelected) 1.dp else 0.75.dp,
                            if (isSelected) p.accent else p.border.copy(alpha = 0.7f),
                            pillShape,
                        )
                        .selectable(isSelected, role = Role.RadioButton) { onSelect(preset) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = preset.label,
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
    HorizontalDivider(color = p.border.copy(alpha = 0.6f))
}

@Composable
private fun Toggle(
    title: String,
    detail: String,
    checked: Boolean,
    enabled: Boolean = true,
    showDivider: Boolean = true,
    change: (Boolean) -> Unit,
) {
    val p = RcTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = change)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Labels(title, detail, Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = p.onAccent,
                checkedTrackColor = p.accent,
                uncheckedThumbColor = p.textMuted,
                uncheckedTrackColor = p.cardElevated,
                uncheckedBorderColor = p.border,
            ),
        )
    }
    if (showDivider) {
        HorizontalDivider(color = p.border.copy(alpha = 0.6f))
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
    val runtimeSize = if (spec.runtime == AiModelRuntime.NCNN) {
        String.format(Locale.ROOT, "%.2f MiB", spec.totalArtifactBytes / (1024.0 * 1024.0))
    } else {
        "${(spec.sizeBytes / 1024L).coerceAtLeast(1L)} KB"
    }
    val fill = if (s.forceTrueBlackCanvas) AiOledSurface else p.card
    val rowBackground = (if (isSelected) p.cardElevated else fill).copy(alpha = s.cardAlpha)
    val rowBorder = if (isSelected) p.accent.copy(alpha = 0.75f) else p.border.copy(alpha = 0.65f)
    val rowModifier = Modifier
        .fillMaxWidth()
        .padding(start = 10.dp)
        .clip(shape)
        .background(rowBackground)
        .border(0.75.dp, rowBorder, shape)
        .let { base ->
            if (status.isInstalled) base.selectable(isSelected, role = Role.RadioButton, onClick = onSelect)
            else base
        }
        .padding(horizontal = 12.dp, vertical = 10.dp)

    Column(rowModifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (status.isInstalled) {
                RadioButton(isSelected, null, colors = RadioButtonDefaults.colors(p.accent, p.textMuted))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(spec.displayName, color = p.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                Text(spec.subtitle, color = p.textMuted, fontSize = 11.5.sp, lineHeight = 15.sp)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AiRuntimeBadge(runtime = spec.runtime)
                    Text(
                        text = "${spec.scaleFactor}× · $runtimeSize · ${spec.license}",
                        color = p.textMuted,
                        fontSize = 11.sp,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (status.isInstalled) {
                    Text(
                        text = when {
                            isSelected && spec.runtime == AiModelRuntime.NCNN -> "Selected · background SDR inference"
                            isSelected -> "Selected · ready for SDR playback"
                            else -> "Downloaded · tap row to select"
                        },
                        color = p.accent,
                        fontSize = 11.sp,
                    )
                }
            }
            when (status.installState) {
                AiModelInstallState.NOT_INSTALLED, AiModelInstallState.FAILED -> {
                    FilledTonalButton(
                        onClick = onDownload,
                        modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = p.accent.copy(alpha = 0.16f),
                            contentColor = p.accent,
                        ),
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (status.installState == AiModelInstallState.FAILED) "Retry" else "Get", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

                AiModelInstallState.DOWNLOADING -> {
                    IconButton(onClick = onCancel, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Cancel download", tint = p.warning)
                    }
                }

                AiModelInstallState.INSTALLED -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Tag(aiModelRowStatusTag(isSelected), if (isSelected) p.accent else p.textMuted)
                        IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete ${spec.displayName}", tint = p.textMuted, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
        if (status.installState == AiModelInstallState.DOWNLOADING) {
            AiDownloadProgressBar(
                progress = status.downloadProgress,
                isActive = true,
            )
        }
        status.errorMessage?.let { err ->
            Text(err, color = p.error, fontSize = 11.sp)
        }
    }
}
