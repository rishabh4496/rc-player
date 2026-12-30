package com.rcplayer.app.ui.network

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.WifiFind
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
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
import com.rcplayer.app.core.model.NetworkHostProfile
import com.rcplayer.app.core.model.NetworkProtocol
import com.rcplayer.app.core.model.NetworkTabState
import com.rcplayer.app.ui.adaptive.rememberDeviceLayoutProfile
import com.rcplayer.app.ui.library.MediaCard
import com.rcplayer.app.ui.library.PlaybackActions
import com.rcplayer.app.ui.library.VideoTitle
import com.rcplayer.app.ui.library.fullRow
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
    val layout = rememberDeviceLayoutProfile()
    val active = state.activeProfile
    val activeTab = remember(state.tabs, state.activeTabId) {
        state.tabs.firstOrNull { it.tabId == state.activeTabId }
    }
    val sortedVisible = remember(state.entries, state.searchQuery) {
        val q = state.searchQuery.trim()
        state.entries
            .filter { q.isEmpty() || it.name.contains(q, ignoreCase = true) }
            .sortedBy { !it.isDirectory }
    }

    var dialogId by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var seed by remember { mutableStateOf<NetworkHostProfile?>(null) }
    var showNewTabPicker by rememberSaveable { mutableStateOf(false) }
    var showDiscoverySheet by rememberSaveable { mutableStateOf(false) }
    var isPullRefreshing by remember { mutableStateOf(false) }

    var loginOnly by rememberSaveable { mutableStateOf(false) }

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
    BackHandler(enabled = nested) { viewModel.navigateUp() }

    val horizontalPad = layout.contentHorizontalPadding

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(p.canvasStart, p.canvasEnd))),
    ) {
        // 1. Sleek Top Bar (single compact row)
        NetworkTopBar(
            showBack = nested || onBack != null,
            isScanning = state.isScanning,
            queueCount = state.queueCount,
            onBack = { if (nested) viewModel.navigateUp() else onBack?.invoke() },
            onScanClick = ::openDiscoverySheet,
            onAddHostClick = { showEditor(null) },
            modifier = Modifier.padding(
                start = if (nested || onBack != null) 4.dp else horizontalPad,
                end = horizontalPad,
                top = 8.dp,
                bottom = 4.dp,
            ),
        )

        // 2. Browser-Style Multi-Tab Strip
        if (state.tabs.isNotEmpty()) {
            BrowserTabStrip(
                tabs = state.tabs,
                activeTabId = state.activeTabId,
                onSelectTab = viewModel::switchTab,
                onCloseTab = viewModel::closeTab,
                onNewTab = { showNewTabPicker = true },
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
            // 3. Clean Empty State when no tab is open
            EmptyNetworkState(
                savedProfiles = state.savedProfiles,
                onScanWifi = ::openDiscoverySheet,
                onOpenFavorites = onOpenFavorites,
                onAddHost = { showEditor(null) },
                onOpenProfile = viewModel::selectProfile,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPad),
            )
        } else {
            // 4. Ultra-Compact Single-Line Active Host Header
            ActiveHostHeader(
                profile = active,
                activeTab = activeTab,
                state = state,
                isCurrentFolderPinned = isCurrentFolderPinned,
                onToggleFavoriteHost = onToggleFavoriteHost,
                onTogglePinFolder = onTogglePinFolder,
                onCheckIp = { viewModel.probeAndSwitchActiveIp(active.id) },
                onEdit = { showEditor(active, true) },
                onRefresh = viewModel::refreshCurrentDirectory,
                modifier = Modifier.padding(horizontal = horizontalPad, vertical = 3.dp),
            )

            // Optional per-tab status notice
            activeTab?.statusNotice?.let { notice ->
                TabNoticeBanner(
                    notice = notice,
                    onDismiss = { viewModel.dismissTabStatusNotice(activeTab.tabId) },
                    modifier = Modifier.padding(horizontal = horizontalPad, vertical = 2.dp),
                )
            }

            // Slim Breadcrumbs
            BreadcrumbBar(
                breadcrumbs = state.breadcrumbs,
                onNavigate = viewModel::navigateToBreadcrumb,
                horizontalPadding = horizontalPad,
            )

            // Slim Search Filter
            CompactSearchBar(
                value = state.searchQuery,
                placeholder = "Filter folders & videos",
                onValueChange = viewModel::updateSearchQuery,
                modifier = Modifier.padding(horizontal = horizontalPad, vertical = 4.dp),
            )

            // Thin linear progress bar when loading (not overlapping pull spinner)
            if (state.isLoading && !isPullRefreshing) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .padding(horizontal = horizontalPad),
                    color = p.accent,
                    trackColor = p.border.copy(alpha = 0.5f),
                )
            }

            // 5. Material 3 PullToRefreshBox wrapping the full-height folder & video grid
            val pullState = rememberPullToRefreshState()
            val spacing = if (RcTheme.style.compactDensity) 7.dp else layout.cardSpacing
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
                LazyVerticalGrid(
                    columns = GridCells.Fixed(layout.gridColumns),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = horizontalPad,
                        end = horizontalPad,
                        top = 6.dp,
                        bottom = 16.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(spacing),
                    horizontalArrangement = Arrangement.spacedBy(spacing),
                ) {
                    state.errorMessage?.let { message ->
                        fullRow {
                            MediaCard {
                                Text(message, color = p.error, fontSize = 13.sp)
                                TextButton(
                                    onClick = viewModel::refreshCurrentDirectory,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                ) {
                                    Text("Retry", color = p.accent, fontWeight = FontWeight.Bold)
                                }
                                if (active.protocol.supportsCredentials) {
                                    TextButton(onClick = { showEditor(active, edit = true, login = true) }) {
                                        Text("Edit login", color = p.accent)
                                    }
                                }
                            }
                        }
                    }

                    if (sortedVisible.isEmpty() && !state.isLoading && state.errorMessage == null) {
                        fullRow {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 36.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (state.searchQuery.isBlank()) "Empty folder" else "No matches",
                                    color = p.textMuted,
                                    fontSize = 13.sp,
                                )
                            }
                        }
                    }

                    itemsIndexed(sortedVisible, key = { index, entry -> "${index}_${entry.id}" }) { _, entry ->
                        val action = if (entry.isDirectory) {
                            Modifier.clickable { viewModel.openFolder(entry) }
                        } else {
                            Modifier
                        }
                        val compactGrid = layout.gridColumns >= 2
                        MediaCard(action) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (entry.isDirectory) Icons.Default.Folder else Icons.Default.Videocam,
                                    contentDescription = null,
                                    tint = if (entry.isDirectory) p.accent else p.textMuted,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(
                                    Modifier
                                        .weight(1f)
                                        .padding(horizontal = 8.dp),
                                ) {
                                    VideoTitle(entry.name)
                                    entry.itemCountHint?.let {
                                        Text("$it items", color = p.textMuted, fontSize = 11.sp)
                                    }
                                }
                                if (!entry.isDirectory && !compactGrid) {
                                    PlaybackActions(
                                        play = {
                                            viewModel.playEntry(entry)
                                            onOpenPlayer()
                                        },
                                        enqueue = { viewModel.enqueueEntry(entry) },
                                    )
                                }
                            }
                            if (!entry.isDirectory && compactGrid) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    PlaybackActions(
                                        play = {
                                            viewModel.playEntry(entry)
                                            onOpenPlayer()
                                        },
                                        enqueue = { viewModel.enqueueEntry(entry) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 6. Material 3 ModalBottomSheet for Wi-Fi LAN Discovery
    if (showDiscoverySheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showDiscoverySheet = false },
            sheetState = sheetState,
            containerColor = p.card,
            contentColor = p.textPrimary,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        ) {
            DiscoverySheetContent(
                discoveredHosts = state.discoveredHosts,
                savedProfiles = state.savedProfiles,
                isScanning = state.isScanning,
                lastAutoMergeNotice = state.lastAutoMergeNotice,
                findMatchingProfile = viewModel::findMatchingSavedProfile,
                onToggleScan = viewModel::toggleScan,
                onOpenMatched = { matched ->
                    showDiscoverySheet = false
                    viewModel.selectProfile(matched)
                },
                onSaveHost = { host ->
                    if (host.protocol.supportsCredentials) {
                        showDiscoverySheet = false
                        showEditor(host.toHostProfile(idOverride = UUID.randomUUID().toString()))
                    } else {
                        viewModel.quickAddDiscoveredHost(host)
                        showDiscoverySheet = false
                    }
                },
                onAddManual = {
                    showDiscoverySheet = false
                    showEditor(null)
                },
            )
        }
    }

    if (showNewTabPicker) {
        NewTabPickerDialog(
            savedProfiles = state.savedProfiles,
            onOpenInNewTab = { profile ->
                showNewTabPicker = false
                viewModel.openProfileInNewTab(profile)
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
        key(id, editing) {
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
    showBack: Boolean,
    isScanning: Boolean,
    queueCount: Int,
    onBack: () -> Unit,
    onScanClick: () -> Unit,
    onAddHostClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = RcTheme.palette
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (showBack) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = p.textPrimary,
                )
            }
        }
        Text(
            text = "Network",
            modifier = Modifier.weight(1f),
            color = p.textPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (queueCount > 0) {
            BadgeText("Q · $queueCount")
        }
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(if (isScanning) p.accent.copy(alpha = 0.2f) else p.cardElevated)
                .border(
                    width = 1.dp,
                    color = if (isScanning) p.accent.copy(alpha = 0.6f) else p.border,
                    shape = CircleShape,
                )
                .clickable(onClick = onScanClick)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = Icons.Default.WifiFind,
                contentDescription = "Scan Wi-Fi",
                tint = p.accent,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = if (isScanning) "Scanning" else "Scan Wi-Fi",
                color = p.accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(p.cardElevated)
                .border(1.dp, p.border, CircleShape)
                .clickable(onClick = onAddHostClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = "Add Host",
                tint = p.textPrimary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun ActiveHostHeader(
    profile: NetworkHostProfile,
    activeTab: NetworkTabState?,
    state: NetworkHubUiState,
    isCurrentFolderPinned: Boolean,
    onToggleFavoriteHost: ((String) -> Unit)?,
    onTogglePinFolder: (() -> Unit)?,
    onCheckIp: () -> Unit,
    onEdit: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val shape = RoundedCornerShape(s.buttonCornerRadius)
    val activeIp = activeTab?.activeEndpointHost?.takeIf { it.isNotBlank() } ?: profile.host
    val candidateCount = profile.allCandidateHosts().size
    val statusLabel = when {
        state.errorMessage != null -> "Error"
        state.isLoading -> "Loading"
        state.isFromCache -> "Cached"
        state.isConnected -> "Connected"
        else -> "Ready"
    }
    val statusColor = when {
        state.errorMessage != null -> p.error
        state.isConnected -> p.success
        state.isFromCache -> p.warning
        else -> p.accent
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.card.copy(alpha = s.cardAlpha))
            .border(s.cardBorderWidth, p.border, shape)
            .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            Modifier
                .size(7.dp)
                .background(statusColor, CircleShape),
        )
        Text(
            text = activeIp,
            modifier = Modifier.weight(1f, fill = true),
            color = p.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        StatusBadge(statusLabel, statusColor)
        if (candidateCount > 1) {
            StatusBadge("$candidateCount IPs", p.secondaryAccent)
        }
        if (onToggleFavoriteHost != null) {
            CompactHeaderIcon(
                icon = if (profile.isFavorite) Icons.Default.Star else Icons.Default.StarOutline,
                contentDescription = if (profile.isFavorite) "Unstar host" else "Star host",
                tint = if (profile.isFavorite) p.warning else p.textMuted,
                onClick = { onToggleFavoriteHost(profile.id) },
            )
        }
        if (onTogglePinFolder != null) {
            CompactHeaderIcon(
                icon = if (isCurrentFolderPinned) Icons.Default.PushPin else Icons.Outlined.PushPin,
                contentDescription = if (isCurrentFolderPinned) "Unpin folder" else "Pin folder",
                tint = if (isCurrentFolderPinned) p.accent else p.textMuted,
                onClick = onTogglePinFolder,
            )
        }
        if (candidateCount > 1) {
            CompactHeaderIcon(
                icon = Icons.Default.NetworkCheck,
                contentDescription = "Check IP",
                tint = p.secondaryAccent,
                onClick = onCheckIp,
            )
        }
        CompactHeaderIcon(
            icon = Icons.Default.Edit,
            contentDescription = "Edit host",
            tint = p.textMuted,
            onClick = onEdit,
        )
        CompactHeaderIcon(
            icon = Icons.Default.Refresh,
            contentDescription = "Refresh directory",
            tint = if (state.isLoading) p.textMuted.copy(alpha = 0.4f) else p.accent,
            enabled = !state.isLoading,
            onClick = onRefresh,
        )
    }
}

@Composable
private fun CompactHeaderIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun BreadcrumbBar(
    breadcrumbs: List<String>,
    onNavigate: (Int) -> Unit,
    horizontalPadding: androidx.compose.ui.unit.Dp,
) {
    val p = RcTheme.palette
    val scroll = rememberScrollState()
    LaunchedEffect(breadcrumbs, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(scroll)
            .padding(horizontal = horizontalPadding, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        breadcrumbs.forEachIndexed { index, name ->
            val isLast = index == breadcrumbs.lastIndex
            if (index > 0) {
                Text("›", color = p.textMuted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 2.dp))
            }
            Text(
                text = name,
                color = if (isLast) p.textPrimary else p.accent,
                fontSize = 12.sp,
                fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(enabled = !isLast) { onNavigate(index) }
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
private fun CompactSearchBar(
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = RcTheme.palette
    val shape = RoundedCornerShape(RcTheme.style.buttonCornerRadius)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(shape)
            .background(p.card.copy(alpha = RcTheme.style.cardAlpha))
            .border(1.dp, p.border, shape)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Default.Search,
            contentDescription = null,
            tint = p.textMuted,
            modifier = Modifier.size(16.dp),
        )
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) {
                Text(placeholder, color = p.textMuted, fontSize = 12.sp, maxLines = 1)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(color = p.textPrimary, fontSize = 12.sp),
                cursorBrush = SolidColor(p.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .clickable { onValueChange("") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Clear filter",
                    tint = p.textMuted,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyNetworkState(
    savedProfiles: List<NetworkHostProfile>,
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
                        .size(50.dp)
                        .clip(CircleShape)
                        .background(p.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.WifiFind,
                        contentDescription = null,
                        tint = p.accent,
                        modifier = Modifier.size(26.dp),
                    )
                }
                Text(
                    text = "No open network tab",
                    color = p.textPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                )
                Text(
                    text = "SMB · DLNA · WebDAV · FTP · SFTP · RC Share",
                    color = p.textMuted,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                ) {
                    Button(
                        onClick = onScanWifi,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = p.accent,
                            contentColor = p.onAccent,
                        ),
                        shape = RoundedCornerShape(RcTheme.style.buttonCornerRadius),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Default.WifiFind, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Scan Wi-Fi", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    OutlinedButton(
                        onClick = onOpenFavorites,
                        shape = RoundedCornerShape(RcTheme.style.buttonCornerRadius),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text("Open Favorites", color = p.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }
                }

                TextButton(
                    onClick = onAddHost,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = p.accent, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add Host", color = p.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }

                if (savedProfiles.isNotEmpty()) {
                    HorizontalDivider(color = p.border.copy(alpha = 0.7f), modifier = Modifier.padding(top = 4.dp))
                    Text(
                        text = "Quick open",
                        color = p.textMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        savedProfiles.take(4).forEach { profile ->
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(p.cardElevated)
                                    .border(1.dp, p.border, CircleShape)
                                    .clickable { onOpenProfile(profile) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = profile.displayName,
                                    color = p.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = profile.protocol.badge,
                                    color = p.accent,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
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
                shape = RoundedCornerShape(RcTheme.style.buttonCornerRadius),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
            ) {
                Text(
                    text = if (isScanning) "Stop" else "Scan",
                    color = if (isScanning) p.error else p.accent,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                )
            }
        }

        if (isScanning) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = p.accent,
                trackColor = p.border,
            )
        }

        if (discoveredHosts.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.WifiFind,
                    contentDescription = null,
                    tint = p.textMuted,
                    modifier = Modifier.size(30.dp),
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
                TextButton(onClick = onAddManual) {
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
        text,
        Modifier
            .background(p.accent.copy(alpha = .12f), CircleShape)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        color = p.accent,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun StatusBadge(text: String, tint: Color) {
    Text(
        text,
        Modifier
            .background(tint.copy(alpha = .14f), CircleShape)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        color = tint,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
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
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(p.accent.copy(alpha = 0.1f))
            .padding(start = 8.dp, end = 2.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            notice,
            Modifier.weight(1f),
            color = p.accent,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            Modifier
                .size(20.dp)
                .clip(CircleShape)
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = p.textMuted, modifier = Modifier.size(12.dp))
        }
    }
}

@Composable
private fun AutoMergeBanner(notice: String, onDismiss: () -> Unit) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val shape = RoundedCornerShape(s.buttonCornerRadius)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.accent.copy(alpha = 0.14f))
            .border(s.cardBorderWidth, p.accent.copy(alpha = s.borderHighlightAlpha), shape)
            .padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Default.Sync, contentDescription = null, tint = p.accent, modifier = Modifier.size(15.dp))
        Text(
            notice,
            Modifier.weight(1f),
            color = p.textPrimary,
            fontSize = 11.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = p.textMuted, modifier = Modifier.size(15.dp))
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
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                imageVector = Icons.Default.Computer,
                contentDescription = null,
                tint = if (matched != null) p.success else p.accent,
                modifier = Modifier.size(20.dp),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                VideoTitle(host.displayName.ifBlank { host.hostname ?: host.host })
                Text(subtitle, color = p.textMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BadgeText(host.protocol.badge)
        }
        Row(
            Modifier.fillMaxWidth(),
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
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = if (ipUpdated) "IP Updated · Open" else "Linked · Open",
                        color = p.accent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                    )
                }
            } else {
                Spacer(Modifier.width(1.dp))
                TextButton(
                    onClick = onSave,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                ) {
                    Text("Connect", color = p.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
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
    val chipShape = RoundedCornerShape(s.buttonCornerRadius)
    LazyRow(
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                Modifier
                    .widthIn(max = 220.dp)
                    .clip(chipShape)
                    .background((if (selected) p.cardElevated else p.card).copy(alpha = s.cardAlpha))
                    .border(
                        width = if (selected) 1.25.dp else s.cardBorderWidth,
                        color = if (selected) p.accent else p.border,
                        shape = chipShape,
                    )
                    .clickable {
                        if (!selected) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectTab(tab.tabId)
                        }
                    }
                    .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier
                        .size(7.dp)
                        .background(dotColor, CircleShape),
                )
                Text(
                    label,
                    Modifier.weight(1f, fill = false),
                    color = if (selected) p.textPrimary else p.textMuted,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(
                    Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .clickable { onCloseTab(tab.tabId) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Close tab",
                        tint = p.textMuted,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }
        item(key = "new-tab-button") {
            Row(
                Modifier
                    .clip(chipShape)
                    .background(p.accent.copy(alpha = 0.12f))
                    .border(s.cardBorderWidth, p.accent.copy(alpha = s.borderHighlightAlpha), chipShape)
                    .clickable(onClick = onNewTab)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.Default.Add, contentDescription = "New tab", tint = p.accent, modifier = Modifier.size(14.dp))
                Text("Tab", color = p.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun NewTabPickerDialog(
    savedProfiles: List<NetworkHostProfile>,
    onOpenInNewTab: (NetworkHostProfile) -> Unit,
    onAddNewHost: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = RcTheme.palette
    Dialog(onDismissRequest = onDismiss) {
        MediaCard(Modifier.fillMaxWidth()) {
            Text("Open in New Tab", color = p.textPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            if (savedProfiles.isEmpty()) {
                Text("No saved hosts yet", color = p.textMuted, fontSize = 13.sp)
            } else {
                Column(
                    Modifier
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    savedProfiles.forEach { profile ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(RcTheme.style.buttonCornerRadius))
                                .background(p.cardElevated)
                                .clickable { onOpenInNewTab(profile) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                VideoTitle(profile.displayName)
                                val count = profile.allCandidateHosts().size
                                Text(
                                    if (count > 1) "${profile.host} · $count IPs" else profile.host,
                                    color = p.textMuted,
                                    fontSize = 11.sp,
                                )
                            }
                            BadgeText(profile.protocol.badge)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onAddNewHost) { Text("+ Add Host", color = p.accent) }
                TextButton(onClick = onDismiss) { Text("Close", color = p.textMuted) }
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
        colors = SwitchDefaults.colors(
            checkedTrackColor = p.accent,
            checkedThumbColor = p.onAccent,
            uncheckedTrackColor = p.border,
            uncheckedThumbColor = p.textMuted,
        ),
    )
}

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
    var name by rememberSaveable { mutableStateOf(initial?.displayName.orEmpty()) }
    var host by rememberSaveable { mutableStateOf(initial?.host.orEmpty()) }
    var port by rememberSaveable { mutableStateOf((initial?.port ?: protocol.defaultPort).toString()) }
    var share by rememberSaveable { mutableStateOf(initial?.shareName.orEmpty()) }
    var path by rememberSaveable { mutableStateOf(initial?.basePath.orEmpty()) }
    var https by rememberSaveable { mutableStateOf(initial?.useHttps ?: false) }
    var username by remember { mutableStateOf(initial?.username.orEmpty()) }
    var password by remember { mutableStateOf(initial?.password.orEmpty()) }
    var domain by remember { mutableStateOf(initial?.domain.orEmpty()) }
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
    // A device picked from the scan, or "Edit login", only needs a username and password.
    var advanced by rememberSaveable { mutableStateOf(!loginOnly && (editing || initial == null)) }

    val mergeCandidates = remember(savedProfiles, id, protocol, editing) {
        if (!editing) emptyList()
        else savedProfiles.filter { it.id != id && it.protocol == protocol }
    }
    val web = protocol == NetworkProtocol.WEBDAV || protocol == NetworkProtocol.HTTP
    val smb = protocol.requiresShareName
    val credentials = protocol.supportsCredentials
    val valid = host.isNotBlank() && (port.toIntOrNull() ?: 0) in 1..65535

    Dialog(onDismissRequest = dismiss) {
        MediaCard(Modifier.fillMaxWidth().imePadding().background(p.card, RoundedCornerShape(RcTheme.style.cardCornerRadius))) {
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
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (advanced) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        NetworkProtocol.entries.forEach { option ->
                            FilterChip(
                                selected = protocol == option,
                                onClick = {
                                    if (protocol != option) {
                                        protocol = option
                                        port = option.defaultPort.toString()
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
                    if (web) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("HTTPS", Modifier.weight(1f), color = p.textPrimary)
                        HubSwitch(https) { https = it }
                    }
                }
                if (credentials) {
                    HostField("Username", username) { username = it }
                    HostField("Password", password, KeyboardType.Password) { password = it }
                    if (smb && advanced) HostField("Domain (optional)", domain) { domain = it }
                }
                if (!advanced) {
                    Text(initial?.host.orEmpty() + " · leave both blank for guest access", color = p.textMuted, fontSize = 12.sp)
                    TextButton(onClick = { advanced = true }, contentPadding = PaddingValues(0.dp)) {
                        Text("Advanced options", color = p.accent, fontSize = 12.sp)
                    }
                } else {
                    HorizontalDivider(color = p.border, modifier = Modifier.padding(vertical = 4.dp))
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
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isActive) p.accent.copy(alpha = 0.12f) else p.cardElevated)
                                        .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(Modifier.size(7.dp).background(if (isActive) p.success else p.textMuted, CircleShape))
                                    Text(
                                        ip,
                                        Modifier.weight(1f),
                                        color = if (isActive) p.textPrimary else p.textMuted,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (isActive) {
                                        StatusBadge("Active", p.success)
                                    }
                                    if (displayIps.size > 1 && !isActive) {
                                        IconButton(
                                            onClick = { knownIps = ArrayList(knownIps.filterNot { it.equals(ip, ignoreCase = true) }) },
                                            modifier = Modifier.size(26.dp),
                                        ) {
                                            Icon(
                                                Icons.Default.Close,
                                                contentDescription = "Remove IP",
                                                tint = p.textMuted,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(Modifier.weight(1f)) {
                            HostField("Add alternate IP", newAltIp) { newAltIp = it }
                        }
                        TextButton(
                            enabled = newAltIp.isNotBlank(),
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
                        HorizontalDivider(color = p.border, modifier = Modifier.padding(vertical = 4.dp))
                        TextButton(
                            onClick = { showMergeList = !showMergeList },
                            contentPadding = PaddingValues(0.dp),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.MergeType,
                                contentDescription = null,
                                tint = p.secondaryAccent,
                                modifier = Modifier.size(16.dp),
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
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                mergeCandidates.forEach { other ->
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(p.cardElevated)
                                            .clickable { onMergeWith(other.id) }
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(other.displayName, color = p.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                            Text(other.host, color = p.textMuted, fontSize = 11.sp)
                                        }
                                        Text("Merge", color = p.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (onDelete != null) {
                    TextButton(onClick = { confirmDelete = true }) {
                        Text("Delete", color = p.error)
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    TextButton(onClick = dismiss) { Text("Cancel", color = p.textMuted) }
                    TextButton(
                        enabled = valid,
                        onClick = {
                            val primaryHost = host.trim()
                            val mergedKnown = (listOf(primaryHost) + knownIps + listOfNotNull(newAltIp.trim().takeIf { it.isNotEmpty() }))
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
                                    useHttps = web && https,
                                    controlUrl = control.trim().takeIf { protocol == NetworkProtocol.DLNA && it.isNotEmpty() },
                                    knownHosts = mergedKnown,
                                    deviceFingerprint = initial?.deviceFingerprint,
                                    hostname = initial?.hostname,
                                    macAddress = initial?.macAddress,
                                    lastActiveHost = primaryHost,
                                    isFavorite = initial?.isFavorite ?: false,
                                ),
                            )
                        },
                    ) { Text("Connect", color = if (valid) p.accent else p.textMuted) }
                }
            }
        }
    }

    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = p.card,
            title = { Text("Delete ${initial?.displayName ?: host}?", color = p.textPrimary) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) {
                    Text("Delete", color = p.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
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
        value,
        change,
        Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        visualTransformation = if (secret && !reveal) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = if (!secret) null else {
            {
                IconButton(onClick = { reveal = !reveal }) {
                    Icon(
                        if (reveal) Icons.Default.VisibilityOff else Icons.Default.Visibility,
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
            unfocusedBorderColor = p.border,
        ),
    )
}
