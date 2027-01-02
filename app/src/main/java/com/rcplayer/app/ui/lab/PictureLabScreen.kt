package com.rcplayer.app.ui.lab

import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Canvas
import com.rcplayer.app.ui.theme.RcPlayerTheme
import com.rcplayer.app.ui.components.rcBackdrop
import com.rcplayer.app.ui.components.drawRcTrack
import com.rcplayer.app.ui.components.drawRcThumb
import com.rcplayer.app.core.contracts.RcNavStyle
import com.rcplayer.app.ui.components.RcScreenHeader
import com.rcplayer.app.ui.components.rcSurface
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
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
import com.rcplayer.app.ui.components.RcButton as Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rcplayer.app.ui.components.RcFilledTonalButton as FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import com.rcplayer.app.ui.components.RcSlider as Slider
import com.rcplayer.app.ui.components.RcSwitch as Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rcplayer.app.core.contracts.RcTheme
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
import com.rcplayer.app.ui.player.KeyboardHelpDialog
import com.rcplayer.app.ui.theme.interactiveBorderColor
import com.rcplayer.app.ui.theme.paletteFor
import com.rcplayer.app.ui.theme.rememberThemePalette
import java.util.Locale
import kotlin.math.roundToInt

private enum class SettingsTab(val label: String) {
    PICTURE_AI("Picture & AI"),
    DECODERS("Decoders"),
    APPEARANCE("Appearance"),
    GESTURES_PLAYBACK("Playback"),
}

@Composable
fun SettingsPictureLabScreen(
    viewModel: PictureLabViewModel,
    onManageSmbShares: () -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    onOpenUpdates: () -> Unit = {},
    updateAvailable: Boolean = false,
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

    // Rotating swaps the one and two column layouts, which rebuilds every card. What the person has
    // open is held here, above that switch, so it stays open.
    val showStylePicker = rememberSaveable { mutableStateOf(false) }
    val deviceDetailsOpen = rememberSaveable { mutableStateOf(false) }
    val keyboardHelpOpen = rememberSaveable { mutableStateOf(false) }
    val licencesOpen = rememberSaveable { mutableStateOf(false) }
    val licenceDocument = rememberSaveable { mutableStateOf<String?>(null) }
    val modelPendingDelete = rememberSaveable { mutableStateOf<String?>(null) }

    if (keyboardHelpOpen.value) {
        KeyboardHelpDialog(onDismiss = { keyboardHelpOpen.value = false })
    }

    // Opened from the player, Back returns to the video instead of leaving the app.
    BackHandler(enabled = onBack != null) { onBack?.invoke() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = layout.contentHorizontalPadding),
    ) {
        RcScreenHeader(
            title = "Settings",
            leading = onBack?.let { goBack ->
                {
                    IconButton(onClick = goBack, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = p.textPrimary)
                    }
                }
            },
        ) {
            // Capped so a long model name cannot squeeze the screen title at large font sizes. A wide
            // screen has room for the whole status.
            Tag(
                modifier = Modifier.widthIn(max = if (layout.widthDp >= 600) 360.dp else 180.dp),
                text = state.aiState.statusBadge,
                color = if (state.aiState.isProcessingActive) p.success else p.accent,
            )
            IconButton(onClick = onOpenUpdates, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.Rounded.SystemUpdate,
                    contentDescription = if (updateAvailable) "Updates, new version available" else "Updates",
                    tint = if (updateAvailable) p.accent else p.textPrimary,
                )
            }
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
                            StyleAndThemeStudio(state, viewModel, showStylePicker)
                        }
                        item(key = "section_gestures_card") {
                            GestureModeSettingsCard(state.settings, viewModel)
                        }
                        item(key = "section_playback_options") {
                            PlaybackAndNetworkCard(
                                state = state,
                                vm = viewModel,
                                manage = onManageSmbShares,
                                onOpenKeyboardShortcuts = { keyboardHelpOpen.value = true },
                            )
                        }
                        item(key = "section_device_adaptation") {
                            DeviceAdaptationCard(deviceDetailsOpen)
                        }
                        item(key = "section_tmdb_credits") { TmdbCreditsCard() }
                        item(key = "section_licences") { LicencesCard(licencesOpen, licenceDocument) }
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
                            pendingDelete = modelPendingDelete,
                            includeDecoders = true,
                        )
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    SettingsSegmentedTabs(
                        selected = selectedTab,
                        onSelect = { selectedTab = it },
                        modifier = Modifier.padding(top = 10.dp, bottom = 10.dp),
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
                                pendingDelete = modelPendingDelete,
                                includeDecoders = false,
                            )

                            SettingsTab.DECODERS -> {
                                item(key = "tab_decoders_engine") {
                                    DecoderLabSection(state, viewModel)
                                }
                            }

                            SettingsTab.APPEARANCE -> {
                                item(key = "tab_appearance_studio") {
                                    StyleAndThemeStudio(state, viewModel, showStylePicker)
                                }
                                item(key = "tab_device_adaptation") {
                                    DeviceAdaptationCard(deviceDetailsOpen)
                                }
                            }

                            SettingsTab.GESTURES_PLAYBACK -> {
                                item(key = "tab_gestures_card") {
                                    GestureModeSettingsCard(state.settings, viewModel)
                                }
                                item(key = "tab_playback_options") {
                                    PlaybackAndNetworkCard(
                                        state = state,
                                        vm = viewModel,
                                        manage = onManageSmbShares,
                                        onOpenKeyboardShortcuts = { keyboardHelpOpen.value = true },
                                    )
                                }
                                item(key = "tab_tmdb_credits") { TmdbCreditsCard() }
                                item(key = "tab_licences") { LicencesCard(licencesOpen, licenceDocument) }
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
    pendingDelete: MutableState<String?>,
    includeDecoders: Boolean = false,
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
                        vm.selectAiModel(status.spec.id)
                    },
                    onDownload = { vm.downloadAiModel(status.spec.id) },
                    onCancel = { vm.cancelAiDownload(status.spec.id) },
                    onDelete = { vm.deleteAiModel(status.spec.id) },
                    pendingDelete = pendingDelete,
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

    if (includeDecoders) {
        item(key = "lab_decoders_engine_section") {
            DecoderLabSection(state, vm)
        }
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
    val fill = p.card
    Row(
        modifier = modifier
            .fillMaxWidth()
            .rcSurface(RcTheme.style.buttonShape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        SettingsTab.entries.forEach { tab ->
            val isSelected = tab == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(s.buttonShape)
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
                    // Wide faces such as the HUD mono need a second line for the longest label.
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun Tag(text: String, color: Color = RcTheme.palette.accent, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier
            .clip(RcTheme.style.innerShape)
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
    val shape = s.cardShape
    val fill = p.card
    Column(
        modifier = modifier
            .fillMaxWidth()
            .rcSurface(shape, highlighted = highlighted),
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
                selected = hdr,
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
                    onValueChangeFinished = { vm.commitSharpnessPercent(localSharpness.roundToInt()) },
                    enabled = settings.sharpenEnabled,
                    valueRange = 0f..100f,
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
    val shape = s.cardShape
    val fill = p.card

    Column(
        modifier = Modifier.padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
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
            text = "Anime4K, FSRCNNX, FSRCNN-s & NNEDI3 are GPU shader models and are usually the best choice for live playback. Real-ESRGAN and Real-CUGAN use NCNN weight files in the background; they can pause when a device cannot keep up. All models are SDR-only.",
            color = p.textMuted,
            fontSize = 12.sp,
            lineHeight = 16.sp,
        )

        val offSelected = ai.activeModelId == null
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 54.dp)
                .rcSurface(shape, highlighted = offSelected)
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
            shape = RcTheme.style.buttonShape,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = p.accent,
                unfocusedBorderColor = interactiveBorderColor(p),
                focusedContainerColor = fill,
                unfocusedContainerColor = fill,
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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

            Column {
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

                var localSeekSensitivity by remember(settings.seekSensitivityPercent) {
                    mutableFloatStateOf(settings.seekSensitivityPercent.toFloat())
                }
                SegmentedSelectorRow(
                    title = "Seek Sensitivity",
                    valueLabel = "${localSeekSensitivity.roundToInt()}%",
                    options = GestureSensitivity.entries,
                    selected = GestureSensitivity.nearestForPercent(localSeekSensitivity.roundToInt()),
                    optionLabel = { sensitivity ->
                        when (sensitivity) {
                            GestureSensitivity.LOW -> "Fine 50%"
                            GestureSensitivity.NORMAL -> "Balanced 100%"
                            GestureSensitivity.HIGH -> "Fast 200%"
                        }
                    },
                    enabled = true,
                    showDivider = false,
                    onSelect = { sensitivity ->
                        localSeekSensitivity = sensitivity.defaultPercent.toFloat()
                        vm.setSeekSensitivity(sensitivity)
                    },
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Slider(
                        value = localSeekSensitivity,
                        onValueChange = { raw ->
                            localSeekSensitivity = ((raw / 5f).roundToInt() * 5).coerceIn(25, 300).toFloat()
                        },
                        onValueChangeFinished = {
                            vm.setSeekSensitivityPercent(localSeekSensitivity.roundToInt())
                        },
                        valueRange = 25f..300f,
                    )
                    Text(
                        text = "Controls finger-drag scrub speed, held skip buttons, and keyboard arrow acceleration (25% – 300%).",
                        color = p.textMuted,
                        fontSize = 11.5.sp,
                        lineHeight = 15.sp,
                    )
                }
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
    val pillShape = s.buttonShape
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                color = if (enabled) p.textPrimary else p.textMuted,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = valueLabel,
                color = if (enabled) p.accent else p.textMuted,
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
                        .rcSurface(pillShape, highlighted = isSelected)
                        .selectable(selected = isSelected, enabled = enabled, role = Role.RadioButton) {
                            onSelect(option)
                        }
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = optionLabel(option),
                        color = when {
                            !enabled -> p.textMuted
                            isSelected -> p.accent
                            else -> p.textPrimary
                        },
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                        maxLines = 2,
                        textAlign = TextAlign.Center,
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

internal fun themeSwatchColors(
    theme: RcThemeId,
    dynamicPalette: com.rcplayer.app.core.contracts.RcPalette,
): List<Color> = if (theme == RcThemeId.MATERIAL_YOU) {
    listOf(dynamicPalette.accent, dynamicPalette.secondaryAccent)
} else {
    val palette = paletteFor(theme)
    listOf(palette.accent, palette.canvasStart)
}

@Composable
private fun StyleAndThemeStudio(
    state: SettingsLabUiState,
    vm: PictureLabViewModel,
    stylePickerOpen: MutableState<Boolean>,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val settings = state.settings
    val dynamicPalette = rememberThemePalette(RcThemeId.MATERIAL_YOU)
    var showStylePicker by stylePickerOpen

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .rcSurface(interaction = Modifier.clickable { showStylePicker = true })
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "App style",
                    modifier = Modifier.weight(1f),
                    color = p.textPrimary,
                    style = MaterialTheme.typography.titleMedium,
                )
                Tag("Change", p.accent)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        settings.uiStyle.displayName,
                        color = p.accent,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        settings.uiStyle.subtitle,
                        color = p.textMuted,
                        fontSize = 12.sp,
                    )
                }
                Icon(Icons.Default.ChevronRight, contentDescription = "Choose app style", tint = p.textMuted)
            }
        }

        Text("Accent colour", color = p.textPrimary, style = MaterialTheme.typography.titleSmall)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            RcThemeId.entries.chunked(3).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowItems.forEach { theme ->
                        val colors = themeSwatchColors(theme, dynamicPalette)
                        val selected = settings.themeId == theme
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 64.dp)
                                .rcSurface(
                                    highlighted = selected,
                                    interaction = Modifier.selectable(selected, role = Role.RadioButton) { vm.selectTheme(theme) },
                                )
                                .padding(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(30.dp)
                                    .background(Brush.linearGradient(colors), s.innerShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) {
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.65f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(13.dp))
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

    if (showStylePicker) {
        Dialog(
            onDismissRequest = { showStylePicker = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.96f)
                    .fillMaxHeight(0.94f)
                    .background(p.canvasStart, s.cardShape)
                    .rcSurface(s.cardShape, highlighted = true)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { showStylePicker = false }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Settings", tint = p.textPrimary)
                    }
                    Text(
                        "Choose App style",
                        modifier = Modifier.weight(1f),
                        color = p.textPrimary,
                        style = MaterialTheme.typography.titleLarge,
                    )
                    IconButton(onClick = { showStylePicker = false }) {
                        Icon(Icons.Default.Close, contentDescription = "Close style picker", tint = p.textMuted)
                    }
                }
                Text(
                    "Preview each style and tap one to apply it. Your selection is saved automatically.",
                    color = p.textMuted,
                    fontSize = 13.sp,
                )
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                    val columns = (maxWidth / 225.dp).toInt().coerceIn(1, 5)
                    Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        RcUiStyle.entries.chunked(columns).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                row.forEach { option ->
                                    StyleTile(
                                        option = option,
                                        themeId = settings.themeId,
                                        selected = settings.uiStyle == option,
                                        onSelect = { vm.selectUiStyle(option) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A miniature of the app drawn with [option]'s own components, so the choice is visible up front. */
@Composable
private fun StyleTile(
    option: RcUiStyle,
    themeId: RcThemeId,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val outer = RcTheme.palette
    val outerShape = RcTheme.style.innerShape
    Column(
        modifier = modifier
            .clip(outerShape)
            .border(if (selected) 2.dp else 1.dp, if (selected) outer.accent else outer.border, outerShape)
            .selectable(selected, role = Role.RadioButton, onClick = onSelect)
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        RcPlayerTheme(themeId = themeId, uiStyle = option) { StyleMiniature() }
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                option.displayName,
                Modifier.weight(1f),
                color = if (selected) outer.accent else outer.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (selected) Icon(Icons.Default.Check, "Selected", tint = outer.accent, modifier = Modifier.size(16.dp))
        }
        Text(
            option.subtitle,
            Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp),
            color = outer.textMuted,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun StyleMiniature() {
    val p = RcTheme.palette
    val s = RcTheme.style
    val title = if (s.uppercaseTitles) "LIBRARY" else "Library"
    Column(
        Modifier
            .fillMaxWidth()
            .height(132.dp)
            .clip(s.innerShape)
            .rcBackdrop()
            .clearAndSetSemantics {},
    ) {
        if (s.nav == RcNavStyle.TOP_TABS) MiniNav()
        Column(
            Modifier.weight(1f).fillMaxWidth().padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                title,
                color = p.textPrimary,
                style = MaterialTheme.typography.titleSmall,
                fontSize = 13.sp,
                maxLines = 1,
            )
            Row(
                Modifier.fillMaxWidth().rcSurface().padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier
                        .size(width = 34.dp, height = 24.dp)
                        .background(Brush.linearGradient(listOf(p.accent.copy(alpha = 0.8f), p.secondaryAccent.copy(alpha = 0.5f))), s.innerShape),
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.width(52.dp).height(4.dp).background(p.textPrimary.copy(alpha = 0.9f), s.innerShape))
                    Box(Modifier.width(34.dp).height(4.dp).background(p.textMuted.copy(alpha = 0.7f), s.innerShape))
                }
            }
            Canvas(Modifier.fillMaxWidth().height(14.dp)) {
                val inset = 8.dp.toPx()
                val end = size.width - inset
                val thumb = inset + (end - inset) * 0.55f
                drawRcTrack(s.seek, p, inset, end, thumb, size.height / 2f, grow = 0f)
                drawRcThumb(s.seek, p, Offset(thumb, size.height / 2f), active = false)
            }
        }
        if (s.nav != RcNavStyle.TOP_TABS) MiniNav()
    }
}

@Composable
private fun MiniNav() {
    val p = RcTheme.palette
    val s = RcTheme.style
    val floating = s.nav in setOf(RcNavStyle.FLOATING_DOCK, RcNavStyle.FLOATING_CAPSULE, RcNavStyle.SOFT_DOCK, RcNavStyle.NEU_DOCK)
    val frame = when (s.nav) {
        RcNavStyle.FLOATING_DOCK, RcNavStyle.SOFT_DOCK, RcNavStyle.NEU_DOCK ->
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp).rcSurface(s.corner(12.dp))
        RcNavStyle.FLOATING_CAPSULE -> Modifier.padding(vertical = 5.dp).rcSurface(s.corner(12.dp)).padding(horizontal = 6.dp)
        RcNavStyle.PILL_INDICATOR, RcNavStyle.TAB_BAR -> Modifier.fillMaxWidth().background(p.cardElevated)
        else -> Modifier.fillMaxWidth()
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(
            frame.height(if (floating) 24.dp else 26.dp),
            horizontalArrangement = if (s.nav == RcNavStyle.FLOATING_CAPSULE) Arrangement.spacedBy(8.dp) else Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(4) { index ->
                val on = index == 0
                val color = if (on) p.accent else p.textMuted.copy(alpha = 0.6f)
                when (s.nav) {
                    RcNavStyle.TEXT_TABS, RcNavStyle.TOP_TABS -> Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Box(Modifier.width(18.dp).height(4.dp).background(if (on) p.textPrimary else p.textMuted.copy(alpha = 0.6f)))
                        Box(Modifier.width(12.dp).height(2.dp).background(if (on) p.accent else Color.Transparent))
                    }
                    RcNavStyle.HUD_SEGMENTS -> Box(
                        Modifier.width(26.dp).height(16.dp).background(if (on) p.accent else p.cardElevated, s.corner(5.dp)),
                    )
                    RcNavStyle.PILL_INDICATOR -> Box(
                        Modifier.width(26.dp).height(14.dp).background(if (on) p.accent.copy(alpha = 0.3f) else Color.Transparent, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { Box(Modifier.size(7.dp).background(color, CircleShape)) }
                    RcNavStyle.FLOATING_CAPSULE -> Box(
                        Modifier.width(if (on) 30.dp else 9.dp).height(if (on) 15.dp else 9.dp)
                            .background(if (on) Color.White.copy(alpha = 0.3f) else color, CircleShape),
                    )
                    RcNavStyle.SOFT_DOCK, RcNavStyle.NEU_DOCK -> Box(Modifier.size(10.dp).background(color, s.corner(3.dp)))
                    RcNavStyle.ICON_ONLY -> Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Box(Modifier.size(9.dp).background(color, CircleShape))
                        Box(Modifier.size(3.dp).background(if (on) p.accent else Color.Transparent, CircleShape))
                    }
                    else -> Box(Modifier.size(9.dp).background(color, CircleShape))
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
    onOpenKeyboardShortcuts: () -> Unit,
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
                detail = orientationPreferenceDetail(settings.orientationPreference),
                items = OrientationPreference.entries,
                selected = settings.orientationPreference,
                label = OrientationPreference::label,
                select = vm::selectOrientation,
            )
            Toggle(
                title = "Network Next-Video Prefetch",
                detail = "Reads up to 16 MB ahead of the next video from network sources",
                checked = settings.smbPrefetchEnabled,
                change = vm::setSmbPrefetchEnabled,
            )
            Toggle(
                title = "Timeline Scrub Previews",
                detail = "Show a frame while dragging",
                checked = settings.scrubPreviewEnabled,
                change = vm::setScrubPreviewEnabled,
            )
            Toggle(
                title = "Match Screen Refresh Rate",
                detail = "Smoother motion; some TVs blink while switching",
                checked = settings.matchRefreshRate,
                change = vm::setMatchRefreshRate,
            )
            SubtitleSizeRow(settings.subtitleSize, vm::selectSubtitleSize)
            Toggle(
                title = "Background Audio Playback",
                detail = "Keep audio playing when minimized",
                checked = settings.backgroundAudioEnabled,
                change = vm::setBackgroundAudioEnabled,
            )
            TmdbLibrarySetting(
                enabled = state.tmdbArtworkEnabled,
                onSaveKey = vm::setTmdbApiKey,
                onRemoveKey = { vm.setTmdbApiKey(null) },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clickable(onClick = onOpenKeyboardShortcuts)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Labels(
                    title = "Keyboard Shortcuts",
                    detail = "View physical keyboard controls for playback, seeking, and tracks",
                    modifier = Modifier.weight(1f),
                )
                Icon(Icons.Default.ChevronRight, null, tint = p.accent)
            }
            HorizontalDivider(color = p.border.copy(alpha = 0.6f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clickable(onClick = manage)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Labels(
                    title = "Local Network & Sharing",
                    detail = savedHostsDetail(state.savedSharesCount),
                    modifier = Modifier.weight(1f),
                )
                Icon(Icons.Default.ChevronRight, null, tint = p.accent)
            }
        }
    }
}

@Composable
private fun DeviceAdaptationCard(detailsOpen: MutableState<Boolean>) {
    val p = RcTheme.palette
    val layout = rememberDeviceLayoutProfile()
    var expanded by detailsOpen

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
            Icon(
                Icons.Default.ExpandMore,
                contentDescription = if (expanded) "Collapse device support" else "Expand device support",
                tint = p.accent,
                modifier = Modifier.rotate(if (expanded) 180f else 0f),
            )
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

internal fun orientationPreferenceDetail(preference: OrientationPreference): String = when (preference) {
    OrientationPreference.AUTO -> "Auto · Follow device rotation"
    OrientationPreference.PORTRAIT -> "Portrait · Lock player to portrait"
    OrientationPreference.LANDSCAPE -> "Landscape · Lock player to landscape"
}

internal fun savedHostsDetail(count: Int): String =
    "$count saved ${if (count == 1) "host" else "hosts"} · LAN Scan & Share"

@Composable
private fun <T> Choice(
    title: String,
    detail: String,
    items: List<T>,
    selected: T,
    label: (T) -> String,
    select: (T) -> Unit,
) {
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
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Labels(title, detail, Modifier.weight(1f))
            Icon(
                Icons.Default.ExpandMore,
                contentDescription = null,
                tint = p.accent,
                modifier = Modifier.rotate(if (expanded) 180f else 0f),
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = p.cardElevated,
        ) {
            items.forEach { item ->
                val isSelected = item == selected
                DropdownMenuItem(
                    text = {
                        Text(
                            label(item),
                            color = if (isSelected) p.accent else p.textPrimary,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        )
                    },
                    trailingIcon = if (isSelected) {
                        { Icon(Icons.Default.Check, contentDescription = "Selected", tint = p.accent, modifier = Modifier.size(18.dp)) }
                    } else {
                        null
                    },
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
    val pillShape = s.buttonShape
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        .rcSurface(pillShape, highlighted = isSelected)
                        .selectable(isSelected, role = Role.RadioButton) { onSelect(preset) }
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = preset.label,
                        color = if (isSelected) p.accent else p.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 2,
                        textAlign = TextAlign.Center,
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
            .alpha(if (enabled) 1f else 0.45f)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = change)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Labels(title, detail, Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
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
    pendingDelete: MutableState<String?>,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val shape = s.cardShape
    val spec = status.spec
    val runtimeSize = if (spec.runtime == AiModelRuntime.NCNN) {
        String.format(Locale.ROOT, "%.2f MiB · weights + config", spec.totalArtifactBytes / (1024.0 * 1024.0))
    } else {
        String.format(Locale.ROOT, "%.1f KiB · shader source", spec.sizeBytes / 1024.0)
    }
    var deleting by pendingDelete
    if (deleting == spec.id) {
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${spec.displayName}?") },
            text = { Text("The downloaded model is removed from this device. You can download it again later.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    onDelete()
                }) { Text("Delete", color = p.warning) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
    val rowModifier = Modifier
        .fillMaxWidth()
        .padding(start = 10.dp)
        .rcSurface(
            shape,
            highlighted = isSelected,
            interaction = if (status.isInstalled) {
                Modifier.selectable(isSelected, role = Role.RadioButton, onClick = onSelect)
            } else {
                Modifier
            },
        )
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
                }
                if (status.isInstalled) {
                    Text(
                        text = when {
                            isSelected && spec.runtime == AiModelRuntime.NCNN -> "Selected · background inference; may pause during playback"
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
                        IconButton(onClick = { deleting = spec.id }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete ${spec.displayName}", tint = p.textMuted, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
        Text(
            text = "${spec.scaleFactor}× · $runtimeSize · ${spec.license}",
            color = p.textMuted,
            fontSize = 11.sp,
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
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
