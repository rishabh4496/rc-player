package com.rcplayer.app.ui.network

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.graphics.ImageBitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import com.rcplayer.app.ui.components.RcScreenHeader
import com.rcplayer.app.ui.components.rcSurface
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import com.rcplayer.app.ui.components.RcButton as Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import com.rcplayer.app.ui.components.RcFilterChip as FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ModalBottomSheet
import com.rcplayer.app.ui.components.RcOutlinedButton as OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import com.rcplayer.app.ui.components.RcSwitch as Switch
import androidx.compose.material3.Text
import com.rcplayer.app.ui.components.RcTextButton as TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.model.DiscoveredHost
import com.rcplayer.app.core.model.BrowserPresentationOrdering
import com.rcplayer.app.core.model.BrowserViewMode
import com.rcplayer.app.core.model.NetworkEntry
import com.rcplayer.app.core.model.NetworkAuthMode
import com.rcplayer.app.core.model.NetworkHostProfile
import com.rcplayer.app.core.model.NetworkProtocol
import com.rcplayer.app.core.model.NetworkTabState
import com.rcplayer.app.core.model.VideoItem
import com.rcplayer.app.ui.adaptive.rememberDeviceLayoutProfile
import com.rcplayer.app.ui.components.BrowserMenuAction
import com.rcplayer.app.ui.components.BrowserOptionsButton
import com.rcplayer.app.ui.components.BrowserResults
import com.rcplayer.app.ui.library.MediaCard
import com.rcplayer.app.ui.library.MediaFilter
import com.rcplayer.app.ui.library.VideoTitle
import java.util.UUID
import kotlinx.coroutines.delay


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetworkHubScreen(
    viewModel: NetworkHubViewModel,
    onOpenPlayer: () -> Unit,
    onBack: (() -> Unit)? = null,
    onOpenFavorites: () -> Unit = {},
    onToggleFavoriteHost: ((String) -> Unit)? = null,
    onTogglePinFolder: (() -> Unit)? = null,
    isCurrentFolderPinned: Boolean = false,
    openDiscoverySheetInitially: Boolean = false,
    onDiscoverySheetConsumed: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val p = RcTheme.palette
    val s = RcTheme.style
    val layout = rememberDeviceLayoutProfile()
    val active = state.activeProfile
    val activeTab = remember(state.tabs, state.activeTabId) {
        state.tabs.firstOrNull { it.tabId == state.activeTabId }
    }
    val sortedVisible = remember(state.entries, state.searchQuery, state.presentation) {
        val q = state.searchQuery.trim()
        BrowserPresentationOrdering.sortNetworkEntries(
            state.entries.filter { q.isEmpty() || it.name.contains(q, ignoreCase = true) },
            state.presentation,
        )
    }

    var dialogId by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var seed by rememberSaveable(stateSaver = NullableHostProfileSaver) { mutableStateOf<NetworkHostProfile?>(null) }
    var showNewTabPicker by rememberSaveable { mutableStateOf(false) }
    var pickerSwitchesExistingTab by rememberSaveable { mutableStateOf(false) }
    var showDiscoverySheet by rememberSaveable { mutableStateOf(false) }
    var isPullRefreshing by remember { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(state.searchQuery.isNotEmpty()) }
    var focusSearch by remember { mutableStateOf(false) }
    var loginOnly by rememberSaveable { mutableStateOf(false) }
    val searchExpanded = active != null && (searching || state.searchQuery.isNotEmpty())

    fun showEditor(profile: NetworkHostProfile?, edit: Boolean = false, login: Boolean = false) {
        loginOnly = login
        editing = edit
        seed = profile
        dialogId = profile?.id ?: UUID.randomUUID().toString()
    }

    fun openDiscoverySheet() {
        showDiscoverySheet = true
        if (!viewModel.uiState.value.isScanning) {
            viewModel.toggleScan()
        }
    }

    // The scan was started when the sheet opened; stop it rather than let it run in the background.
    fun closeDiscoverySheet() {
        showDiscoverySheet = false
        if (viewModel.uiState.value.isScanning) viewModel.toggleScan()
    }

    LaunchedEffect(openDiscoverySheetInitially) {
        if (openDiscoverySheetInitially) {
            openDiscoverySheet()
            onDiscoverySheetConsumed()
        }
    }

    LaunchedEffect(isPullRefreshing, state.isLoading) {
        if (!isPullRefreshing) return@LaunchedEffect
        if (!state.isLoading) {
            delay(180)
            if (!viewModel.uiState.value.isLoading) {
                isPullRefreshing = false
            }
        }
    }

    val nested = state.breadcrumbs.size > 1
    BackHandler(enabled = searchExpanded || nested) {
        if (searchExpanded) {
            searching = false
            viewModel.updateSearchQuery("")
        } else {
            viewModel.navigateUp()
        }
    }

    val horizontalPad = layout.contentHorizontalPadding

    Column(
        modifier = modifier.fillMaxSize(),
    ) {
        // ROW 1: Unified Top Bar (Back/Host switcher pill + Active Host title + 48dp Scan Wi-Fi + 48dp Add Host)
        NetworkTopBar(
            activeProfile = active,
            queueCount = state.queueCount,
            showBack = nested || onBack != null,
            isScanning = state.isScanning,
            onBack = { if (nested) viewModel.navigateUp() else onBack?.invoke() },
            onSwitchHostClick = {
                pickerSwitchesExistingTab = true
                showNewTabPicker = true
            },
            onScanClick = ::openDiscoverySheet,
            onAddHostClick = { showEditor(null) },
            modifier = Modifier.padding(
                start = if (nested || onBack != null) 4.dp else horizontalPad,
                end = (horizontalPad - 4.dp).coerceAtLeast(4.dp),
                top = 6.dp,
            ),
        )

        // Show slim multi-tab strip ONLY when tabs.size > 1
        if (state.tabs.size > 1) {
            BrowserTabStrip(
                tabs = state.tabs,
                activeTabId = state.activeTabId,
                onSelectTab = viewModel::switchTab,
                onCloseTab = viewModel::closeTab,
                onNewTab = {
                    pickerSwitchesExistingTab = false
                    showNewTabPicker = true
                },
                contentPadding = PaddingValues(horizontal = horizontalPad, vertical = 4.dp),
            )
        }

        // Optional Auto-Merge notice banner
        state.lastAutoMergeNotice?.let { notice ->
            Box(Modifier.padding(horizontal = horizontalPad, vertical = 3.dp)) {
                AutoMergeBanner(notice, viewModel::dismissMergeNotice)
            }
        }

        if (active == null) {
            state.errorMessage?.let { errorText ->
                Box(Modifier.padding(horizontal = horizontalPad, vertical = 6.dp)) {
                    MediaCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(errorText, modifier = Modifier.weight(1f), color = p.error, fontSize = 13.sp)
                            IconButton(onClick = viewModel::dismissError, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "Dismiss error", tint = p.textMuted, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
            EmptyNetworkState(
                savedProfiles = state.savedProfiles,
                credentialReentryProfileIds = state.credentialReentryProfileIds,
                onScanWifi = ::openDiscoverySheet,
                onOpenFavorites = onOpenFavorites,
                onAddHost = { showEditor(null) },
                onOpenProfile = { profile ->
                    if (profile.id in state.credentialReentryProfileIds) showEditor(profile, edit = true, login = true)
                    else viewModel.selectProfile(profile)
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPad),
            )
        } else {
            if (active.id in state.credentialReentryProfileIds) {
                NetworkCredentialRecoveryBanner(
                    profileName = active.displayName,
                    onSignInAgain = { showEditor(active, edit = true, login = true) },
                    modifier = Modifier.padding(horizontal = horizontalPad, vertical = 4.dp),
                )
            }
            // ROW 2: Unified Utility Bar (connection status dot + scrollable Breadcrumbs + 48dp Search + 48dp MoreVert overflow)
            UtilityBreadcrumbBar(
                profile = active,
                activeTab = activeTab,
                state = state,
                searching = searchExpanded,
                isCurrentFolderPinned = isCurrentFolderPinned,
                presentation = state.presentation,
                onNavigateBreadcrumb = viewModel::navigateToBreadcrumb,
                onPresentationChange = viewModel::setPresentation,
                onToggleSearch = {
                    if (searchExpanded) {
                        searching = false
                        viewModel.updateSearchQuery("")
                    } else {
                        searching = true
                        focusSearch = true
                    }
                },
                onToggleFavoriteHost = onToggleFavoriteHost,
                onTogglePinFolder = onTogglePinFolder,
                onCheckIp = { viewModel.probeAndSwitchActiveIp(active.id) },
                onEditHost = { showEditor(active, edit = true) },
                onRefresh = viewModel::refreshCurrentDirectory,
                onNewTab = {
                    pickerSwitchesExistingTab = false
                    showNewTabPicker = true
                },
                modifier = Modifier.padding(start = horizontalPad, end = (horizontalPad - 4.dp).coerceAtLeast(4.dp)),
            )

            // Expandable Search bar
            AnimatedVisibility(
                visible = searchExpanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Box(Modifier.padding(horizontal = horizontalPad, vertical = 4.dp)) {
                    MediaFilter(
                        value = state.searchQuery,
                        hint = "Filter folders & videos",
                        change = viewModel::updateSearchQuery,
                        takeFocus = focusSearch,
                        onFocusTaken = { focusSearch = false },
                    )
                }
            }

            // Optional per-tab status notice
            activeTab?.statusNotice?.let { notice ->
                TabNoticeBanner(
                    notice = notice,
                    onDismiss = { viewModel.dismissTabStatusNotice(activeTab.tabId) },
                    modifier = Modifier.padding(horizontal = horizontalPad, vertical = 2.dp),
                )
            }

            if (state.isLoading && !isPullRefreshing) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .padding(horizontal = horizontalPad),
                    color = p.accent,
                    trackColor = p.border.copy(alpha = 0.4f),
                )
            }

            // Spacious single-column list on phones (< 600dp), multi-column grid on tablets
            val pullState = rememberPullToRefreshState()
            PullToRefreshBox(
                isRefreshing = isPullRefreshing,
                onRefresh = {
                    isPullRefreshing = true
                    viewModel.refreshCurrentDirectory()
                },
                state = pullState,
                indicator = {
                    PullToRefreshDefaults.Indicator(
                        state = pullState,
                        isRefreshing = isPullRefreshing,
                        containerColor = p.cardElevated,
                        color = p.accent,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                if (sortedVisible.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        state.errorMessage?.let { message ->
                            Box(Modifier.padding(horizontal = horizontalPad, vertical = 6.dp)) {
                                NetworkErrorCard(
                                    message = message,
                                    onRetry = viewModel::refreshCurrentDirectory,
                                    onEditHost = { showEditor(active, edit = true) },
                                )
                            }
                        }
                        if (!state.isLoading && state.errorMessage == null) {
                            EmptyFolderMessage(isSearching = state.searchQuery.isNotBlank())
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize()) {
                        state.errorMessage?.let { message ->
                            Box(Modifier.padding(horizontal = horizontalPad, vertical = 6.dp)) {
                                NetworkErrorCard(
                                    message = message,
                                    onRetry = viewModel::refreshCurrentDirectory,
                                    onEditHost = { showEditor(active, edit = true) },
                                )
                            }
                        }
                        val sections = remember(sortedVisible, state.presentation) {
                            BrowserPresentationOrdering.groupNetworkEntries(
                                sortedVisible, state.presentation.groupBy, state.presentation,
                            )
                        }
                        BrowserResults(
                            sections = sections,
                            viewMode = state.presentation.viewMode,
                            keyOf = { it.streamUri?.takeIf(String::isNotBlank) ?: it.fullPath },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = horizontalPad, vertical = 8.dp),
                            itemSpacing = if (s.compactDensity) 8.dp else 10.dp,
                            itemContent = { entry, mode ->
                                NetworkEntryRow(
                                    entry = entry,
                                    viewMode = mode,
                                    previewItem = viewModel.previewItem(activeTab?.tabId, entry),
                                    loadThumbnail = viewModel::getThumbnail,
                                    onOpenFolder = { viewModel.openFolder(entry) },
                                    onPlay = {
                                        viewModel.playEntry(entry)
                                        onOpenPlayer()
                                    },
                                    onEnqueue = { viewModel.enqueueEntry(entry) },
                                )
                            },
                        )
                    }
                }
            }
        }
    }

    if (showDiscoverySheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = ::closeDiscoverySheet,
            sheetState = sheetState,
            containerColor = p.card,
            contentColor = p.textPrimary,
            shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        ) {
            DiscoverySheetContent(
                discoveredHosts = state.discoveredHosts,
                savedProfiles = state.savedProfiles,
                isScanning = state.isScanning,
                lastAutoMergeNotice = state.lastAutoMergeNotice,
                findMatchingProfile = viewModel::findMatchingSavedProfile,
                onToggleScan = viewModel::toggleScan,
                onOpenMatched = { matched ->
                    closeDiscoverySheet()
                    viewModel.selectProfile(matched)
                },
                onSaveHost = { host ->
                    val draft = host.toHostProfile(idOverride = UUID.randomUUID().toString())
                    val needsTransportConsent = host.protocol == NetworkProtocol.RC_SHARE &&
                        !draft.useHttps && !draft.allowInsecureTransport
                    if (host.protocol.supportsCredentials || needsTransportConsent) {
                        closeDiscoverySheet()
                        showEditor(draft)
                    } else {
                        viewModel.quickAddDiscoveredHost(host)
                        closeDiscoverySheet()
                    }
                },
                onAddManual = {
                    closeDiscoverySheet()
                    showEditor(null)
                },
            )
        }
    }

    if (showNewTabPicker) {
        NewTabPickerDialog(
            savedProfiles = state.savedProfiles,
            switchExisting = pickerSwitchesExistingTab,
            onOpenHost = { profile ->
                showNewTabPicker = false
                when {
                    profile.id in state.credentialReentryProfileIds -> showEditor(profile, edit = true, login = true)
                    pickerSwitchesExistingTab -> viewModel.selectProfile(profile)
                    else -> viewModel.openProfileInNewTab(profile)
                }
            },
            onAddNewHost = {
                showNewTabPicker = false
                showEditor(null)
            },
            onDismiss = { showNewTabPicker = false },
        )
    }

    dialogId?.let { id ->
        val resolvedInitial = seed ?: state.savedProfiles.find { it.id == id }
        key(id, editing, loginOnly) {
            HostEditor(
                id = id,
                initial = resolvedInitial,
                editing = editing,
                loginOnly = loginOnly,
                savedProfiles = state.savedProfiles,
                dismiss = { dialogId = null },
                onMergeWith = { secondaryId ->
                    viewModel.mergeSavedProfiles(id, secondaryId)
                    dialogId = null
                },
                onDelete = if (editing && resolvedInitial != null) {
                    {
                        viewModel.deleteProfile(id)
                        dialogId = null
                    }
                } else {
                    null
                },
                save = { updated ->
                    viewModel.saveAndConnectProfile(updated)
                    dialogId = null
                },
            )
        }
    }
}

@Composable
private fun NetworkTopBar(
    activeProfile: NetworkHostProfile?,
    queueCount: Int,
    showBack: Boolean,
    isScanning: Boolean,
    onBack: () -> Unit,
    onSwitchHostClick: () -> Unit,
    onScanClick: () -> Unit,
    onAddHostClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = RcTheme.palette
    RcScreenHeader(
        title = activeProfile?.displayName ?: "Network",
        modifier = modifier,
        onTitleClick = if (activeProfile != null) onSwitchHostClick else null,
        leading = if (showBack) {
            {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = p.textPrimary)
                }
            }
        } else {
            null
        },
    ) {
        if (queueCount > 0) {
            Text(
                text = "Q·$queueCount",
                modifier = Modifier
                    .padding(end = 2.dp)
                    .clip(RcTheme.style.buttonShape)
                    .background(p.accent.copy(alpha = 0.14f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                color = p.accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
            )
        }
        IconButton(
            onClick = onScanClick,
            modifier = Modifier.size(48.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.WifiFind,
                    contentDescription = "Scan Wi-Fi",
                    tint = if (isScanning) p.accent else p.textPrimary,
                )
                if (isScanning) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(7.dp)
                            .background(p.accent, CircleShape),
                    )
                }
            }
        }
        IconButton(
            onClick = onAddHostClick,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = "Add host",
                tint = p.accent,
            )
        }
    }
}

@Composable
private fun UtilityBreadcrumbBar(
    profile: NetworkHostProfile,
    activeTab: NetworkTabState?,
    state: NetworkHubUiState,
    searching: Boolean,
    isCurrentFolderPinned: Boolean,
    presentation: com.rcplayer.app.core.model.BrowserPresentation,
    onNavigateBreadcrumb: (Int) -> Unit,
    onPresentationChange: (com.rcplayer.app.core.model.BrowserPresentation) -> Unit,
    onToggleSearch: () -> Unit,
    onToggleFavoriteHost: ((String) -> Unit)?,
    onTogglePinFolder: (() -> Unit)?,
    onCheckIp: () -> Unit,
    onEditHost: () -> Unit,
    onRefresh: () -> Unit,
    onNewTab: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val scroll = rememberScrollState()
    LaunchedEffect(state.breadcrumbs, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }

    val statusColor = when {
        state.errorMessage != null -> p.error
        state.isLoading -> p.accent
        state.isConnected -> p.success
        state.isFromCache -> p.warning
        else -> p.textMuted
    }
    val activeIp = activeTab?.activeEndpointHost?.takeIf { it.isNotBlank() } ?: profile.host
    val candidateCount = profile.allCandidateHosts().size
    val actions = buildList {
        // A host's root is not a folder to pin; starring the host covers it.
        if (onTogglePinFolder != null && !activeTab?.currentPath.isNullOrBlank()) add(
            BrowserMenuAction(if (isCurrentFolderPinned) "Unpin folder" else "Pin folder") { onTogglePinFolder() },
        )
        if (onToggleFavoriteHost != null) add(
            BrowserMenuAction(if (profile.isFavorite) "Unstar host" else "Star host") { onToggleFavoriteHost(profile.id) },
        )
        if (candidateCount > 1) add(BrowserMenuAction("Check IP ($candidateCount IPs)", onCheckIp))
        add(BrowserMenuAction("Edit login / host", onEditHost))
        add(BrowserMenuAction("Refresh", onRefresh))
        add(BrowserMenuAction("Open in new tab", onNewTab))
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .padding(end = 8.dp)
                .size(8.dp)
                .background(statusColor, CircleShape),
        )
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(scroll),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.breadcrumbs.size <= 1) {
                Text(
                    text = activeIp,
                    color = p.textMuted,
                    fontSize = 12.sp,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                )
            } else {
                state.breadcrumbs.forEachIndexed { index, name ->
                    val isLast = index == state.breadcrumbs.lastIndex
                    if (index > 0) {
                        Text("›", color = p.textMuted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 3.dp))
                    }
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RcTheme.style.innerShape)
                            .clickable(enabled = !isLast) { onNavigateBreadcrumb(index) }
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = name,
                            color = if (isLast) p.textPrimary else p.accent,
                            fontSize = 12.sp,
                            fontWeight = if (isLast) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        IconButton(
            onClick = onToggleSearch,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                imageVector = if (searching) Icons.Rounded.Close else Icons.Rounded.Search,
                contentDescription = if (searching) "Close search" else "Search folder",
                tint = if (searching) p.accent else p.textPrimary,
            )
        }
        BrowserOptionsButton(
            presentation = presentation,
            sortFields = BrowserPresentationOrdering.networkSortFields,
            groupModes = BrowserPresentationOrdering.networkGroupModes,
            actions = actions,
            contentDescription = "Network browse options",
            onSortSelected = { field, order ->
                onPresentationChange(presentation.copy(sortField = field, sortOrder = order))
            },
            onGroupModeSelected = { onPresentationChange(presentation.copy(groupBy = it)) },
            onViewModeSelected = { onPresentationChange(presentation.copy(viewMode = it)) },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NetworkEntryRow(
    entry: NetworkEntry,
    viewMode: BrowserViewMode,
    previewItem: VideoItem?,
    loadThumbnail: suspend (VideoItem) -> ByteArray?,
    onOpenFolder: () -> Unit,
    onPlay: () -> Unit,
    onEnqueue: () -> Unit,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val tileMode = viewMode in setOf(
        BrowserViewMode.LARGE_ICONS,
        BrowserViewMode.MEDIUM_ICONS,
        BrowserViewMode.SMALL_ICONS,
        BrowserViewMode.TILES,
    )
    val open = if (entry.isDirectory) onOpenFolder else onPlay
    if (tileMode) {
        MediaCard(
            Modifier.fillMaxWidth(),
            interaction = Modifier.combinedClickable(
                onClick = open,
                onLongClickLabel = if (entry.isDirectory) null else "Add ${entry.name} to queue",
                onLongClick = if (entry.isDirectory) null else onEnqueue,
            ),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(min = if (viewMode == BrowserViewMode.SMALL_ICONS) 92.dp else 126.dp)
                    .padding(if (viewMode == BrowserViewMode.SMALL_ICONS) 8.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier.size(if (viewMode == BrowserViewMode.SMALL_ICONS) 34.dp else 44.dp)
                        .clip(CircleShape)
                        .background((if (entry.isDirectory) p.accent else p.secondaryAccent).copy(alpha = 0.10f)),
                    contentAlignment = Alignment.Center,
                ) {
                    NetworkPreviewIcon(
                        entry,
                        previewItem,
                        loadThumbnail,
                        if (viewMode == BrowserViewMode.SMALL_ICONS) 18.dp else 24.dp,
                    )
                }
                VideoTitle(entry.name)
                NetworkEntryDetail(entry, viewMode)
            }
        }
        return
    }
    val shape = s.cardShape
    val contentMode = viewMode == BrowserViewMode.CONTENT
    val detailsMode = viewMode == BrowserViewMode.DETAILS

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = when {
                contentMode -> 84.dp
                detailsMode -> 72.dp
                else -> 58.dp
            })
            .clip(shape)
            .clickable(onClick = open)
            .border(0.5.dp, p.border.copy(alpha = 0.28f), shape)
            .padding(start = 12.dp, end = if (entry.isDirectory) 12.dp else 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(if (contentMode) 44.dp else 36.dp)
                .clip(CircleShape)
                .background((if (entry.isDirectory) p.accent else p.secondaryAccent).copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center,
        ) {
            NetworkPreviewIcon(entry, previewItem, loadThumbnail, if (contentMode) 24.dp else 19.dp)
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            VideoTitle(entry.name)
            NetworkEntryDetail(entry, viewMode)
        }
        if (entry.isDirectory) {
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(20.dp))
        } else {
            IconButton(
                onClick = onEnqueue,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                    contentDescription = "Add ${entry.name} to queue",
                    tint = p.accent,
                )
            }
        }
    }
}

@Composable
private fun NetworkPreviewIcon(
    entry: NetworkEntry,
    item: VideoItem?,
    loadThumbnail: suspend (VideoItem) -> ByteArray?,
    iconSize: androidx.compose.ui.unit.Dp,
) {
    val decoded by produceState<ImageBitmap?>(null, item?.id, item?.dateModifiedEpochMs, item?.sizeBytes) {
        value = if (item == null) null else try {
            loadThumbnail(item)?.let { bytes ->
                withContext(Dispatchers.Default) {
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }
    val bitmap = decoded
    if (bitmap == null) {
        Icon(
            imageVector = if (entry.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Videocam,
            contentDescription = null,
            tint = if (entry.isDirectory) RcTheme.palette.accent else RcTheme.palette.secondaryAccent,
            modifier = Modifier.size(iconSize),
        )
    } else {
        Image(bitmap, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
private fun NetworkEntryDetail(entry: NetworkEntry, viewMode: BrowserViewMode) {
    val p = RcTheme.palette
    val detail = when {
        entry.isDirectory -> entry.itemCountHint?.let { if (it == 1) "1 item" else "$it items" }
        else -> buildList {
            entry.mimeType?.substringAfter('/')?.uppercase()?.takeIf(String::isNotBlank)?.let(::add)
            BrowserPresentationOrdering.fileType(entry.name).takeIf { it != "Other" }?.let { type ->
                if (type !in this) add(type)
            }
            entry.sizeBytes.takeIf { it > 0L }?.let { add(formatBytes(it)) }
            entry.durationMs.takeIf { it > 0L }?.let { add(formatMediaDuration(it)) }
        }.joinToString(" · ").takeIf(String::isNotBlank)
    }
    if (detail != null) {
        Text(
            text = detail,
            color = p.textMuted,
            fontSize = if (viewMode == BrowserViewMode.DETAILS || viewMode == BrowserViewMode.CONTENT) 12.sp else 11.sp,
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
            maxLines = if (viewMode == BrowserViewMode.DETAILS || viewMode == BrowserViewMode.CONTENT) 2 else 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NetworkErrorCard(
    message: String,
    onRetry: () -> Unit,
    onEditHost: () -> Unit,
) {
    val p = RcTheme.palette
    MediaCard {
        Text(message, color = p.error, fontSize = 13.sp)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TextButton(
                onClick = onRetry,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Retry", color = p.accent, fontWeight = FontWeight.Bold)
            }
            TextButton(
                onClick = onEditHost,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Edit host", color = p.accent, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun NetworkCredentialRecoveryBanner(
    profileName: String,
    onSignInAgain: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = RcTheme.palette
    MediaCard(modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Saved credentials for $profileName are unavailable. Sign in again.",
                modifier = Modifier.weight(1f),
                color = p.error,
                fontSize = 12.sp,
            )
            TextButton(onClick = onSignInAgain, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Sign in", color = p.accent, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun EmptyFolderMessage(isSearching: Boolean) {
    val p = RcTheme.palette
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 44.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (isSearching) "No matching items" else "Empty folder",
            color = p.textMuted,
            fontSize = 13.sp,
        )
    }
}

private fun formatBytes(bytes: Long): String {
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format(java.util.Locale.ROOT, "%.1f GB", bytes / gb)
        bytes >= mb -> String.format(java.util.Locale.ROOT, "%.0f MB", bytes / mb)
        bytes >= kb -> String.format(java.util.Locale.ROOT, "%.0f KB", bytes / kb)
        else -> "$bytes B"
    }
}

private fun formatMediaDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1_000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds / 60L) % 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(java.util.Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(java.util.Locale.ROOT, "%d:%02d", minutes, seconds)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyNetworkState(
    savedProfiles: List<NetworkHostProfile>,
    credentialReentryProfileIds: Set<String>,
    onScanWifi: () -> Unit,
    onOpenFavorites: () -> Unit,
    onAddHost: () -> Unit,
    onOpenProfile: (NetworkHostProfile) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = RcTheme.palette
    Box(
        modifier = modifier.verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center,
    ) {
        MediaCard(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 440.dp)
                .padding(vertical = 20.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(p.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WifiFind,
                        contentDescription = null,
                        tint = p.accent,
                        modifier = Modifier.size(26.dp),
                    )
                }
                Text(
                    text = "No open network tab",
                    color = p.textPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                )
                Text(
                    text = "SMB · DLNA · WebDAV · FTP · SFTP · RC Share",
                    color = p.textMuted,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onScanWifi,
                        modifier = Modifier.heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = p.accent,
                            contentColor = p.onAccent,
                        ),
                    ) {
                        Icon(Icons.Rounded.WifiFind, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Scan Wi-Fi",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenFavorites,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            "Favorites",
                            color = p.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                TextButton(
                    onClick = onAddHost,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = p.accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add Host", color = p.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }

                if (savedProfiles.isNotEmpty()) {
                    HorizontalDivider(color = p.border.copy(alpha = 0.6f), modifier = Modifier.padding(top = 4.dp))
                    Text(
                        text = "Quick Open",
                        color = p.textMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        savedProfiles.take(4).forEach { profile ->
                            Row(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .rcSurface(
                                        RcTheme.style.buttonShape,
                                        interaction = Modifier.clickable { onOpenProfile(profile) },
                                    )
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = profile.displayName,
                                    modifier = Modifier.weight(1f, fill = false),
                                    color = p.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (profile.id in credentialReentryProfileIds) "Sign in again" else profile.protocol.badge,
                                    color = if (profile.id in credentialReentryProfileIds) p.error else p.accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoverySheetContent(
    discoveredHosts: List<DiscoveredHost>,
    savedProfiles: List<NetworkHostProfile>,
    isScanning: Boolean,
    lastAutoMergeNotice: String?,
    findMatchingProfile: (DiscoveredHost, List<NetworkHostProfile>) -> NetworkHostProfile?,
    onToggleScan: () -> Unit,
    onOpenMatched: (NetworkHostProfile) -> Unit,
    onSaveHost: (DiscoveredHost) -> Unit,
    onAddManual: () -> Unit,
) {
    val p = RcTheme.palette
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Wi-Fi LAN Discovery",
                modifier = Modifier.weight(1f),
                color = p.textPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
            )
            OutlinedButton(
                onClick = onToggleScan,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    text = if (isScanning) "Stop" else "Scan",
                    color = if (isScanning) p.error else p.accent,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                )
            }
        }

        if (isScanning) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .clip(CircleShape),
                color = p.accent,
                trackColor = p.border.copy(alpha = 0.5f),
            )
        }

        if (discoveredHosts.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.WifiFind,
                    contentDescription = null,
                    tint = p.textMuted,
                    modifier = Modifier.size(32.dp),
                )
                Text(
                    text = if (isScanning) {
                        "Looking for PCs, NAS & RC Share devices on this Wi-Fi..."
                    } else {
                        "No devices found yet. Tap Scan to search this Wi-Fi."
                    },
                    color = p.textMuted,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                )
                TextButton(
                    onClick = onAddManual,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("+ Add Host Manually", color = p.accent, fontWeight = FontWeight.Bold)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(discoveredHosts, key = { it.id }) { host ->
                    val matched = remember(host, savedProfiles) {
                        findMatchingProfile(host, savedProfiles)
                    }
                    DiscoveredHostCard(
                        host = host,
                        matched = matched,
                        mergeNotice = lastAutoMergeNotice,
                        onOpenMatched = { if (matched != null) onOpenMatched(matched) },
                        onSave = { onSaveHost(host) },
                    )
                }
            }
        }
    }
}

private val NetworkProtocol.badge get() = if (this == NetworkProtocol.DLNA) "DLNA" else label

@Composable
private fun BadgeText(text: String) {
    val p = RcTheme.palette
    Text(
        text = text,
        modifier = Modifier
            .background(p.accent.copy(alpha = 0.14f), CircleShape)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        color = p.accent,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
        maxLines = 1,
        softWrap = false,
    )
}

@Composable
private fun StatusBadge(text: String, tint: Color) {
    Text(
        text = text,
        modifier = Modifier
            .background(tint.copy(alpha = 0.14f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        color = tint,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
        maxLines = 1,
        softWrap = false,
    )
}

@Composable
private fun TabNoticeBanner(
    notice: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = RcTheme.palette
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RcTheme.style.innerShape)
            .background(p.accent.copy(alpha = 0.10f))
            .padding(start = 12.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = notice,
            modifier = Modifier.weight(1f),
            color = p.accent,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = p.textMuted, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun AutoMergeBanner(notice: String, onDismiss: () -> Unit) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val shape = s.buttonShape
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.accent.copy(alpha = 0.12f))
            .border(0.75.dp, p.accent.copy(alpha = 0.36f), shape)
            .padding(start = 12.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Rounded.Sync, contentDescription = null, tint = p.accent, modifier = Modifier.size(16.dp))
        Text(
            text = notice,
            modifier = Modifier.weight(1f),
            color = p.textPrimary,
            fontSize = 12.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = p.textMuted, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun DiscoveredHostCard(
    host: DiscoveredHost,
    matched: NetworkHostProfile?,
    mergeNotice: String?,
    onOpenMatched: () -> Unit,
    onSave: () -> Unit,
) {
    val p = RcTheme.palette
    val subtitle = remember(host) {
        buildList {
            host.deviceTypeHint.trim().takeIf { it.isNotEmpty() }?.let(::add)
            add(host.host)
        }.joinToString(" · ")
    }
    val ipUpdated = matched != null && (
        !matched.host.equals(host.host, ignoreCase = true) ||
            (mergeNotice != null && mergeNotice.contains(matched.displayName) && mergeNotice.contains(host.host))
        )
    MediaCard(highlighted = matched != null) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(
                imageVector = Icons.Rounded.Computer,
                contentDescription = null,
                tint = if (matched != null) p.success else p.accent,
                modifier = Modifier.size(22.dp),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                VideoTitle(host.displayName.ifBlank { host.hostname ?: host.host })
                Text(
                    text = subtitle,
                    color = p.textMuted,
                    fontSize = 12.sp,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BadgeText(host.protocol.badge)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (matched != null) {
                StatusBadge(
                    text = if (ipUpdated) "IP Updated" else "Linked",
                    tint = if (ipUpdated) p.accent else p.success,
                )
                TextButton(
                    onClick = onOpenMatched,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = if (ipUpdated) "Open Updated" else "Open",
                        color = p.accent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                    )
                }
            } else {
                Spacer(Modifier.width(1.dp))
                TextButton(
                    onClick = onSave,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Connect", color = p.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun BrowserTabStrip(
    tabs: List<NetworkTabState>,
    activeTabId: String?,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onNewTab: () -> Unit,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val haptic = LocalHapticFeedback.current
    val chipShape = s.buttonShape
    LazyRow(
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(tabs, key = { it.tabId }) { tab ->
            val selected = tab.tabId == activeTabId
            val label = if (tab.breadcrumbs.size > 1) {
                "${tab.profile.displayName} / ${tab.breadcrumbs.last()}"
            } else {
                tab.profile.displayName
            }
            val dotColor = when {
                tab.errorMessage != null -> p.error
                tab.isLoading -> p.accent
                tab.isConnected -> p.success
                else -> p.secondaryAccent
            }
            Row(
                modifier = Modifier
                    .widthIn(max = 220.dp)
                    .heightIn(min = 48.dp)
                    .rcSurface(
                        chipShape,
                        highlighted = selected,
                        interaction = Modifier.clickable {
                            if (!selected) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectTab(tab.tabId)
                            }
                        },
                    )
                    .padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .background(dotColor, CircleShape),
                )
                Text(
                    text = label,
                    modifier = Modifier.weight(1f, fill = false),
                    color = if (selected) p.textPrimary else p.textMuted,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(
                    onClick = { onCloseTab(tab.tabId) },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close tab",
                        tint = p.textMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        item(key = "new-tab-button") {
            IconButton(
                onClick = onNewTab,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(p.accent.copy(alpha = 0.12f))
                    .border(0.75.dp, p.accent.copy(alpha = 0.4f), CircleShape),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "New tab", tint = p.accent, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun NewTabPickerDialog(
    savedProfiles: List<NetworkHostProfile>,
    switchExisting: Boolean,
    onOpenHost: (NetworkHostProfile) -> Unit,
    onAddNewHost: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = RcTheme.palette
    Dialog(onDismissRequest = onDismiss) {
        MediaCard(Modifier.fillMaxWidth().background(p.card, RcTheme.style.cardShape)) {
            Text(
                if (switchExisting) "Switch or Open Host" else "Open Host in New Tab",
                color = p.textPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
            )
            if (savedProfiles.isEmpty()) {
                Text("No saved hosts yet", color = p.textMuted, fontSize = 13.sp)
            } else {
                Column(
                    modifier = Modifier
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    savedProfiles.forEach { profile ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clip(RoundedCornerShape(RcTheme.style.buttonCornerRadius))
                                .background(p.cardElevated)
                                .clickable { onOpenHost(profile) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                VideoTitle(profile.displayName)
                                val count = profile.allCandidateHosts().size
                                Text(
                                    text = if (count > 1) "${profile.host} · $count IPs" else profile.host,
                                    color = p.textMuted,
                                    fontSize = 12.sp,
                                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BadgeText(profile.protocol.badge)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(
                    onClick = onAddNewHost,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("+ Add Host", color = p.accent, fontWeight = FontWeight.Bold) }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Close", color = p.textMuted) }
            }
        }
    }
}

@Composable
private fun HubSwitch(checked: Boolean, change: (Boolean) -> Unit) {
    val p = RcTheme.palette
    Switch(
        checked = checked,
        onCheckedChange = change,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HostEditor(
    id: String,
    initial: NetworkHostProfile?,
    editing: Boolean,
    loginOnly: Boolean = false,
    savedProfiles: List<NetworkHostProfile>,
    dismiss: () -> Unit,
    onMergeWith: (secondaryId: String) -> Unit,
    onDelete: (() -> Unit)? = null,
    save: (NetworkHostProfile) -> Unit,
) {
    val p = RcTheme.palette
    var protocol by rememberSaveable { mutableStateOf(initial?.protocol ?: NetworkProtocol.SMB) }
    var authMode by rememberSaveable { mutableStateOf(initial?.authMode ?: NetworkAuthMode.USER_PASSWORD) }
    var name by rememberSaveable { mutableStateOf(initial?.displayName.orEmpty()) }
    var host by rememberSaveable { mutableStateOf(initial?.host.orEmpty()) }
    var port by rememberSaveable { mutableStateOf((initial?.port ?: protocol.defaultPort).toString()) }
    var share by rememberSaveable { mutableStateOf(initial?.shareName.orEmpty()) }
    var path by rememberSaveable { mutableStateOf(initial?.basePath.orEmpty()) }
    var https by rememberSaveable { mutableStateOf(initial?.useHttps ?: false) }
    var allowInsecureTransport by rememberSaveable { mutableStateOf(initial?.allowInsecureTransport ?: false) }
    var trustedSshHostKeyFingerprint by rememberSaveable {
        mutableStateOf(initial?.trustedSshHostKeyFingerprint.orEmpty())
    }
    var username by rememberSaveable { mutableStateOf(initial?.username.orEmpty()) }
    val stored = savedProfiles.find { it.id == id }
    // What the editor opened with: discovery can move the host to a new address while it is open.
    val opened = remember(id) { stored ?: initial }
    // Not saveable, so it never lands in the saved-state bundle; it is read back from the profile.
    var password by remember(id, stored?.password) {
        mutableStateOf(stored?.password ?: initial?.password.orEmpty())
    }
    var domain by rememberSaveable { mutableStateOf(initial?.domain.orEmpty()) }
    var control by rememberSaveable { mutableStateOf(initial?.controlUrl.orEmpty()) }
    var knownIps by rememberSaveable {
        mutableStateOf(
            ArrayList(
                (listOfNotNull(initial?.host?.trim()?.takeIf { it.isNotEmpty() }) +
                    initial?.knownHosts.orEmpty().map { it.trim() }.filter { it.isNotEmpty() })
                    .distinct(),
            ),
        )
    }
    var newAltIp by rememberSaveable { mutableStateOf("") }
    var showMergeList by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var advanced by rememberSaveable {
        mutableStateOf(
            !loginOnly && (
                editing || initial == null ||
                    (initial.protocol == NetworkProtocol.RC_SHARE && !initial.useHttps && !initial.allowInsecureTransport)
                ),
        )
    }

    val mergeCandidates = remember(savedProfiles, id, protocol, editing) {
        if (!editing) emptyList()
        else savedProfiles.filter { it.id != id && it.protocol == protocol }
    }
    val web = protocol in setOf(
        NetworkProtocol.WEBDAV, NetworkProtocol.HTTP, NetworkProtocol.RC_SHARE,
        NetworkProtocol.JELLYFIN, NetworkProtocol.PLEX,
    )
    val supportsTls = web || protocol == NetworkProtocol.FTP
    val plainTransportSelected = when (protocol) {
        NetworkProtocol.FTP -> !https
        NetworkProtocol.WEBDAV, NetworkProtocol.HTTP, NetworkProtocol.RC_SHARE,
        NetworkProtocol.JELLYFIN, NetworkProtocol.PLEX -> !https
        else -> false
    }
    val smb = protocol.requiresShareName
    val credentials = protocol.supportsCredentials
    val valid = host.isNotBlank() && (port.toIntOrNull() ?: 0) in 1..65535

    Dialog(onDismissRequest = dismiss) {
        MediaCard(
            Modifier
                .fillMaxWidth()
                .imePadding()
                // Glass and flat styles are see-through; a dialog needs a solid base.
                .background(p.card, RcTheme.style.cardShape),
        ) {
            Text(
                when {
                    !advanced -> "Sign in to ${initial?.displayName.orEmpty()}"
                    editing -> "Edit Host"
                    else -> "Add Host"
                },
                color = p.textPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 19.sp,
            )
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (advanced) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        NetworkProtocol.entries.forEach { option ->
                            FilterChip(
                                selected = protocol == option,
                                onClick = {
                                    if (protocol != option) {
                                        protocol = option
                                        port = option.defaultPort.toString()
                                        allowInsecureTransport = false
                                        authMode = if (option == NetworkProtocol.PLEX) NetworkAuthMode.TOKEN
                                            else NetworkAuthMode.USER_PASSWORD
                                    }
                                },
                                label = { Text(option.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = p.accent,
                                    selectedLabelColor = p.onAccent,
                                    labelColor = p.textPrimary,
                                ),
                            )
                        }
                    }
                    HostField("Display Name", name) { name = it }
                    HostField("Host / IP", host) { host = it }
                    HostField("Port", port, KeyboardType.Number) { port = it.filter(Char::isDigit).take(5) }
                    if (smb) HostField("Share (optional, blank lists all)", share) { share = it }
                    if (credentials && !smb) HostField("Base Path", path) { path = it }
                    if (protocol == NetworkProtocol.DLNA) HostField("Control URL", control, KeyboardType.Uri) { control = it }
                    if (supportsTls) Row(
                        modifier = Modifier.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(if (protocol == NetworkProtocol.FTP) "Use FTPS" else "Use HTTPS", Modifier.weight(1f), color = p.textPrimary)
                        HubSwitch(https) { https = it }
                    }
                    if (plainTransportSelected) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (protocol == NetworkProtocol.FTP) "Allow plaintext FTP" else "Allow unencrypted HTTP",
                                    color = p.textPrimary,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    "The server can read credentials and media on this network.",
                                    color = p.textMuted,
                                    fontSize = 11.sp,
                                )
                            }
                            HubSwitch(allowInsecureTransport) { allowInsecureTransport = it }
                        }
                    }
                    if (protocol == NetworkProtocol.SFTP) {
                        HostField(
                            "Trusted SSH SHA-256 fingerprint",
                            trustedSshHostKeyFingerprint,
                        ) { trustedSshHostKeyFingerprint = it }
                        Text(
                            "A new or changed SSH key is rejected. The first failed connection shows its fingerprint; verify it with the server administrator before entering it here.",
                            color = p.textMuted,
                            fontSize = 11.sp,
                        )
                    }
                }
                if (credentials) {
                    if (protocol == NetworkProtocol.JELLYFIN) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            FilterChip(
                                selected = authMode == NetworkAuthMode.USER_PASSWORD,
                                onClick = { authMode = NetworkAuthMode.USER_PASSWORD },
                                label = { Text("Username + password", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = p.accent, selectedLabelColor = p.onAccent,
                                    labelColor = p.textPrimary,
                                ),
                            )
                            FilterChip(
                                selected = authMode == NetworkAuthMode.TOKEN,
                                onClick = { authMode = NetworkAuthMode.TOKEN },
                                label = { Text("API key", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = p.accent, selectedLabelColor = p.onAccent,
                                    labelColor = p.textPrimary,
                                ),
                            )
                        }
                    }
                    if (protocol != NetworkProtocol.PLEX &&
                        !(protocol == NetworkProtocol.JELLYFIN && authMode == NetworkAuthMode.TOKEN)
                    ) HostField("Username", username) { username = it }
                    val secretLabel = when (protocol) {
                        NetworkProtocol.JELLYFIN -> if (authMode == NetworkAuthMode.TOKEN) "API key / access token" else "Password"
                        NetworkProtocol.PLEX -> "X-Plex-Token"
                        else -> "Password"
                    }
                    HostField(secretLabel, password, KeyboardType.Password) { password = it }
                    if (protocol == NetworkProtocol.JELLYFIN && authMode == NetworkAuthMode.USER_PASSWORD) {
                        Text("RC Player stores the access token returned by Jellyfin.", color = p.textMuted, fontSize = 11.sp)
                    }
                    if (smb && advanced) HostField("Domain (optional)", domain) { domain = it }
                }
                if (!advanced) {
                    val hint = if (initial?.protocol == NetworkProtocol.SMB) {
                        initial.host + " · leave both blank for guest access"
                    } else {
                        initial?.host.orEmpty()
                    }
                    if (hint.isNotBlank()) {
                        Text(
                            text = hint,
                            color = p.textMuted,
                            fontSize = 12.sp,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                        )
                    }
                    TextButton(
                        onClick = { advanced = true },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Advanced options", color = p.accent, fontSize = 12.sp)
                    }
                } else {
                    HorizontalDivider(color = p.border.copy(alpha = 0.6f), modifier = Modifier.padding(vertical = 4.dp))
                    Text(
                        "Alternate IPs (Dynamic IP / Multi-NIC)",
                        color = p.textPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                    )
                    val displayIps = (listOfNotNull(host.trim().takeIf { it.isNotEmpty() }) + knownIps).distinct()
                    if (displayIps.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            displayIps.forEach { ip ->
                                val isActive = ip.equals(host.trim(), ignoreCase = true) ||
                                    (host.isBlank() && ip.equals(initial?.lastActiveHost, ignoreCase = true))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clip(RcTheme.style.innerShape)
                                        .background(if (isActive) p.accent.copy(alpha = 0.12f) else p.cardElevated)
                                        .padding(start = 12.dp, end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(Modifier.size(7.dp).background(if (isActive) p.success else p.textMuted, CircleShape))
                                    Text(
                                        text = ip,
                                        modifier = Modifier.weight(1f),
                                        color = if (isActive) p.textPrimary else p.textMuted,
                                        fontSize = 12.sp,
                                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (isActive) {
                                        StatusBadge("Active", p.success)
                                    }
                                    if (displayIps.size > 1 && !isActive) {
                                        IconButton(
                                            onClick = { knownIps = ArrayList(knownIps.filterNot { it.equals(ip, ignoreCase = true) }) },
                                            modifier = Modifier.size(48.dp),
                                        ) {
                                            Icon(
                                                Icons.Rounded.Close,
                                                contentDescription = "Remove IP",
                                                tint = p.textMuted,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(Modifier.weight(1f)) {
                            HostField("Add alternate IP", newAltIp) { newAltIp = it }
                        }
                        TextButton(
                            enabled = newAltIp.isNotBlank(),
                            modifier = Modifier.heightIn(min = 48.dp),
                            onClick = {
                                val clean = newAltIp.trim()
                                if (clean.isNotEmpty() && knownIps.none { it.equals(clean, ignoreCase = true) }) {
                                    knownIps = ArrayList(knownIps + clean)
                                }
                                newAltIp = ""
                            },
                        ) { Text("Add", color = if (newAltIp.isNotBlank()) p.accent else p.textMuted) }
                    }

                    if (mergeCandidates.isNotEmpty()) {
                        HorizontalDivider(color = p.border.copy(alpha = 0.6f), modifier = Modifier.padding(vertical = 4.dp))
                        TextButton(
                            onClick = { showMergeList = !showMergeList },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.MergeType,
                                contentDescription = null,
                                tint = p.secondaryAccent,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Merge another saved host into this device",
                                color = p.secondaryAccent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        if (showMergeList) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                mergeCandidates.forEach { other ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .clip(RcTheme.style.innerShape)
                                            .background(p.cardElevated)
                                            .clickable { onMergeWith(other.id) }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                other.displayName,
                                                color = p.textPrimary,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = other.host,
                                                color = p.textMuted,
                                                fontSize = 11.sp,
                                                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Text("Merge", color = p.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (onDelete != null) {
                    TextButton(
                        onClick = { confirmDelete = true },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Delete", color = p.error, maxLines = 1, softWrap = false)
                    }
                }
                TextButton(
                    onClick = dismiss,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Cancel", color = p.textMuted, maxLines = 1, softWrap = false) }
                TextButton(
                    enabled = valid,
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = {
                        val primaryHost = valueToSave(host.trim(), opened?.host, stored?.host)
                        val controlAddress = valueToSave(
                            control.trim(), opened?.controlUrl.orEmpty(), stored?.controlUrl.orEmpty(),
                        )
                        val foundSinceOpen = stored?.knownHosts.orEmpty() - opened?.knownHosts.orEmpty().toSet()
                        val current = stored ?: initial
                        val mergedKnown = (listOf(primaryHost) + knownIps + foundSinceOpen + listOfNotNull(newAltIp.trim().takeIf { it.isNotEmpty() }))
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .distinct()
                        save(
                            NetworkHostProfile(
                                id = id,
                                displayName = name.trim().ifEmpty { primaryHost },
                                protocol = protocol,
                                host = primaryHost,
                                port = port.toInt(),
                                shareName = if (smb) share.trim() else "",
                                basePath = if (!smb) path.trim() else "",
                                username = if (credentials) username.trim() else "",
                                password = if (credentials) password else "",
                                domain = if (smb) domain.trim() else "",
                                useHttps = supportsTls && https,
                                controlUrl = controlAddress.takeIf { protocol == NetworkProtocol.DLNA && it.isNotEmpty() },
                                knownHosts = mergedKnown,
                                deviceFingerprint = current?.deviceFingerprint,
                                hostname = current?.hostname,
                                macAddress = current?.macAddress,
                                lastActiveHost = primaryHost,
                                isFavorite = current?.isFavorite ?: false,
                                authMode = authMode,
                                allowInsecureTransport = allowInsecureTransport,
                                trustedSshHostKeyFingerprint = trustedSshHostKeyFingerprint.trim()
                                    .takeIf(String::isNotEmpty),
                            ),
                        )
                    },
                ) { Text("Connect", color = if (valid) p.accent else p.textMuted, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
            }
        }
    }

    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = p.card,
            title = { Text("Delete ${initial?.displayName ?: host}?", color = p.textPrimary) },
            confirmButton = {
                TextButton(
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = { confirmDelete = false; onDelete() },
                ) {
                    Text("Delete", color = p.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = { confirmDelete = false },
                ) {
                    Text("Cancel", color = p.accent)
                }
            },
        )
    }
}

@Composable
private fun HostField(label: String, value: String, type: KeyboardType = KeyboardType.Text, change: (String) -> Unit) {
    val p = RcTheme.palette
    val secret = type == KeyboardType.Password
    var reveal by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = change,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        visualTransformation = if (secret && !reveal) PasswordVisualTransformation() else VisualTransformation.None,
        shape = RcTheme.style.innerShape,
        trailingIcon = if (!secret) null else {
            {
                IconButton(onClick = { reveal = !reveal }, modifier = Modifier.size(48.dp)) {
                    Icon(
                        if (reveal) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (reveal) "Hide password" else "Show password",
                        tint = p.textMuted,
                    )
                }
            }
        },
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = p.textPrimary,
            unfocusedTextColor = p.textPrimary,
            focusedLabelColor = p.accent,
            unfocusedLabelColor = p.textMuted,
            cursorColor = p.accent,
            focusedBorderColor = p.accent,
            unfocusedBorderColor = p.border.copy(alpha = 0.7f),
        ),
    )
}

/** Keeps a value that changed in storage while the editor was open, unless the user typed another. */
internal fun valueToSave(typed: String, openedWith: String?, storedNow: String?): String =
    if (storedNow != null && typed == openedWith) storedNow else typed

private val NullableHostProfileSaver: Saver<NetworkHostProfile?, Any> = listSaver(
    save = { profile ->
        if (profile == null) {
            emptyList()
        } else {
            listOf(
                profile.id,
                profile.displayName,
                profile.protocol.name,
                profile.host,
                profile.port.toString(),
                profile.shareName,
                profile.basePath,
                profile.useHttps.toString(),
                profile.controlUrl.orEmpty(),
                profile.knownHosts.joinToString("\n"),
                profile.deviceFingerprint.orEmpty(),
                profile.hostname.orEmpty(),
                profile.macAddress.orEmpty(),
                profile.lastActiveHost.orEmpty(),
                profile.isFavorite.toString(),
                profile.authMode.name,
                profile.allowInsecureTransport.toString(),
                profile.trustedSshHostKeyFingerprint.orEmpty(),
            )
        }
    },
    restore = { list ->
        val items = list.filterIsInstance<String>()
        if (items.size < 18) {
            null
        } else {
            val protocol = NetworkProtocol.entries.find { it.name == items[2] } ?: NetworkProtocol.SMB
            val authMode = NetworkAuthMode.entries.find { it.name == items[15] } ?: NetworkAuthMode.USER_PASSWORD
            NetworkHostProfile(
                id = items[0],
                displayName = items[1],
                protocol = protocol,
                host = items[3],
                port = items[4].toIntOrNull() ?: protocol.defaultPort,
                shareName = items[5],
                basePath = items[6],
                useHttps = items[7].toBooleanStrictOrNull() ?: false,
                controlUrl = items[8].takeIf(String::isNotEmpty),
                knownHosts = items[9].split('\n').filter(String::isNotBlank).ifEmpty { listOf(items[3]) },
                deviceFingerprint = items[10].takeIf(String::isNotEmpty),
                hostname = items[11].takeIf(String::isNotEmpty),
                macAddress = items[12].takeIf(String::isNotEmpty),
                lastActiveHost = items[13].takeIf(String::isNotEmpty),
                isFavorite = items[14].toBooleanStrictOrNull() ?: false,
                authMode = authMode,
                allowInsecureTransport = items[16].toBooleanStrictOrNull() ?: false,
                trustedSshHostKeyFingerprint = items[17].takeIf(String::isNotEmpty),
            )
        }
    },
)
