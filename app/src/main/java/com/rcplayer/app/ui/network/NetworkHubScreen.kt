package com.rcplayer.app.ui.network

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.model.*
import com.rcplayer.app.ui.adaptive.rememberDeviceLayoutProfile
import com.rcplayer.app.ui.library.*
import java.util.UUID

@Composable
fun NetworkHubScreen(
    viewModel: NetworkHubViewModel,
    onOpenPlayer: () -> Unit,
    onBack: (() -> Unit)? = null,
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

    fun showEditor(profile: NetworkHostProfile?, edit: Boolean = false) {
        editing = edit
        seed = profile
        dialogId = profile?.id ?: UUID.randomUUID().toString()
    }

    val nested = state.breadcrumbs.size > 1
    BackHandler(enabled = nested) { viewModel.navigateUp() }

    MediaGrid(modifier) {
        fullRow {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (nested || onBack != null) IconButton(onClick = {
                    if (nested) viewModel.navigateUp() else onBack?.invoke()
                }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = p.textPrimary) }
                Text("Network", Modifier.weight(1f), color = p.textPrimary, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                BadgeText("QUEUE · ${state.queueCount}")
            }
        }
        state.lastAutoMergeNotice?.let { notice ->
            fullRow { AutoMergeBanner(notice, viewModel::dismissMergeNotice) }
        }
        fullRow { SharingCard(state.localShareState, viewModel::toggleLocalSharing) }
        fullRow {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("LAN discovery", Modifier.weight(1f), color = p.textPrimary, fontWeight = FontWeight.Bold)
                TextButton(onClick = viewModel::toggleScan) {
                    Text(if (state.isScanning) "Stop Scan" else "Scan Wi-Fi", color = p.accent)
                }
            }
        }
        if (state.isScanning) fullRow { Progress() }
        items(state.discoveredHosts, key = { it.id }) { host ->
            val matched = remember(host, state.savedProfiles) {
                viewModel.findMatchingSavedProfile(host, state.savedProfiles)
            }
            DiscoveredHostCard(
                host = host,
                matched = matched,
                mergeNotice = state.lastAutoMergeNotice,
                onOpenMatched = { if (matched != null) viewModel.selectProfile(matched) },
                onSave = {
                    if (host.protocol.supportsCredentials) {
                        showEditor(host.toHostProfile(idOverride = UUID.randomUUID().toString()))
                    } else {
                        viewModel.quickAddDiscoveredHost(host)
                    }
                },
            )
        }
        fullRow {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Saved hosts", Modifier.weight(1f), color = p.textPrimary, fontWeight = FontWeight.Bold)
                TextButton(onClick = { showEditor(null) }) { Text("+ Add Host", color = p.accent) }
            }
        }
        if (state.savedProfiles.isNotEmpty()) fullRow {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.savedProfiles, key = { it.id }) { profile ->
                    val ipCount = profile.allCandidateHosts().size
                    MediaCard(
                        Modifier.widthIn(min = 140.dp, max = 260.dp).clickable { viewModel.selectProfile(profile) },
                        highlighted = active?.id == profile.id,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(1f, fill = false)) { VideoTitle(profile.displayName) }
                            BadgeText(profile.protocol.badge)
                        }
                        Text(
                            if (ipCount > 1) "${profile.host} · $ipCount IPs" else profile.host,
                            color = p.textMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (state.tabs.isNotEmpty()) {
            fullRow {
                BrowserTabStrip(
                    tabs = state.tabs,
                    activeTabId = state.activeTabId,
                    onSelectTab = viewModel::switchTab,
                    onCloseTab = viewModel::closeTab,
                    onNewTab = { showNewTabPicker = true },
                )
            }
        }
        if (active != null) {
            fullRow {
                ActiveHostCard(
                    profile = active,
                    activeTab = activeTab,
                    state = state,
                    vm = viewModel,
                    edit = { showEditor(active, true) },
                )
            }
            fullRow {
                val scroll = rememberScrollState()
                LaunchedEffect(state.breadcrumbs, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
                Row(Modifier.horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
                    state.breadcrumbs.forEachIndexed { index, name ->
                        if (index > 0) Text("›", color = p.textMuted)
                        TextButton(onClick = { viewModel.navigateToBreadcrumb(index) }) {
                            Text(name, color = if (index == state.breadcrumbs.lastIndex) p.textPrimary else p.accent)
                        }
                    }
                }
            }
            fullRow { MediaFilter(state.searchQuery, "Filter folders and videos", viewModel::updateSearchQuery) }
            if (state.isLoading) fullRow { Progress() }
        }
        state.errorMessage?.let { message ->
            fullRow {
                MediaCard {
                    Text(message, color = p.error)
                    if (active != null) TextButton(onClick = viewModel::refreshCurrentDirectory) {
                        Text("Retry", color = p.accent)
                    }
                }
            }
        }
        if (active != null) {
            if (sortedVisible.isEmpty() && !state.isLoading && state.errorMessage == null) fullRow {
                Text(if (state.searchQuery.isBlank()) "Empty folder" else "No matches", color = p.textMuted)
            }
            items(sortedVisible, key = { "${it.isDirectory}:${it.fullPath}:${it.name}" }) { entry ->
                val action = if (entry.isDirectory) Modifier.clickable { viewModel.openFolder(entry) } else Modifier
                val compactGrid = layout.gridColumns >= 2
                MediaCard(action) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (entry.isDirectory) Icons.Default.Folder else Icons.Default.Videocam,
                            null, tint = if (entry.isDirectory) p.accent else p.textMuted)
                        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                            VideoTitle(entry.name)
                            entry.itemCountHint?.let { Text("$it items", color = p.textMuted, fontSize = 12.sp) }
                        }
                        if (!entry.isDirectory && !compactGrid) PlaybackActions({
                            viewModel.playEntry(entry)
                            onOpenPlayer()
                        }, { viewModel.enqueueEntry(entry) })
                    }
                    if (!entry.isDirectory && compactGrid) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            PlaybackActions({
                                viewModel.playEntry(entry)
                                onOpenPlayer()
                            }, { viewModel.enqueueEntry(entry) })
                        }
                    }
                }
            }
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
                savedProfiles = state.savedProfiles,
                dismiss = { dialogId = null },
                onMergeWith = { secondaryId ->
                    viewModel.mergeSavedProfiles(id, secondaryId)
                    dialogId = null
                },
                save = { updated ->
                    viewModel.saveAndConnectProfile(updated)
                    dialogId = null
                },
            )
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
private fun StatusBadge(text: String, tint: androidx.compose.ui.graphics.Color) {
    Text(
        text,
        Modifier
            .background(tint.copy(alpha = .14f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        color = tint,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun Progress() {
    val p = RcTheme.palette
    LinearProgressIndicator(Modifier.fillMaxWidth(), color = p.accent, trackColor = p.border)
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
        Icon(Icons.Default.Sync, contentDescription = null, tint = p.accent, modifier = Modifier.size(16.dp))
        Text(
            notice,
            Modifier.weight(1f),
            color = p.textPrimary,
            fontSize = 12.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = p.textMuted, modifier = Modifier.size(16.dp))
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
            add("${host.host}:${host.port}")
            host.hostname?.trim()?.takeIf {
                it.isNotEmpty() && !it.equals(host.displayName, ignoreCase = true) && !it.equals(host.host, ignoreCase = true)
            }?.let(::add)
            host.macAddress?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it.uppercase()) }
        }.joinToString(" · ")
    }
    val ipUpdated = matched != null && (
        !matched.host.equals(host.host, ignoreCase = true) ||
            (mergeNotice != null && mergeNotice.contains(matched.displayName) && mergeNotice.contains(host.host))
        )
    MediaCard(highlighted = matched != null) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Computer, contentDescription = null, tint = if (matched != null) p.success else p.accent, modifier = Modifier.size(20.dp))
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
                TextButton(onClick = onOpenMatched, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) {
                    Text("Open", color = p.accent, fontWeight = FontWeight.Bold)
                }
            } else {
                Spacer(Modifier.width(1.dp))
                TextButton(onClick = onSave, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) {
                    Text("+ Save", color = p.accent, fontWeight = FontWeight.Bold)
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
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val chipShape = RoundedCornerShape(s.buttonCornerRadius)
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(tabs, key = { it.tabId }) { tab ->
            val selected = tab.tabId == activeTabId
            val label = if (tab.breadcrumbs.size > 1) "${tab.profile.displayName} / ${tab.breadcrumbs.last()}"
            else tab.profile.displayName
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
                    .clickable { onSelectTab(tab.tabId) }
                    .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(Modifier.size(7.dp).background(dotColor, CircleShape))
                Text(
                    label,
                    Modifier.weight(1f, fill = false),
                    color = if (selected) p.textPrimary else p.textMuted,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    tab.profile.protocol.badge,
                    color = p.textMuted,
                    fontSize = 10.sp,
                    maxLines = 1,
                )
                Box(
                    Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .clickable { onCloseTab(tab.tabId) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close tab", tint = p.textMuted, modifier = Modifier.size(13.dp))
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
                    Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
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
private fun SharingCard(share: LocalShareServerState, toggle: () -> Unit) {
    val p = RcTheme.palette
    MediaCard(highlighted = share.isRunning) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Share This Device on Wi-Fi", Modifier.weight(1f), color = p.textPrimary, fontWeight = FontWeight.Bold)
            HubSwitch(share.isRunning) { toggle() }
        }
        if (share.isRunning) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(8.dp).background(p.success, CircleShape))
                Box(Modifier.weight(1f)) {
                    SelectionContainer { Text(share.shareUrl.orEmpty(), color = p.accent, fontSize = 14.sp) }
                }
                Text("${share.sharedVideoCount} videos", color = p.textMuted, fontSize = 12.sp)
            }
        }
        share.errorMessage?.let { Text(it, color = p.error) }
    }
}

@Composable
private fun HubSwitch(checked: Boolean, change: (Boolean) -> Unit) {
    val p = RcTheme.palette
    Switch(checked, change, colors = SwitchDefaults.colors(checkedTrackColor = p.accent,
        checkedThumbColor = p.onAccent, uncheckedTrackColor = p.border, uncheckedThumbColor = p.textMuted))
}

@Composable
private fun ActiveHostCard(
    profile: NetworkHostProfile,
    activeTab: NetworkTabState?,
    state: NetworkHubUiState,
    vm: NetworkHubViewModel,
    edit: () -> Unit,
) {
    val p = RcTheme.palette
    var confirm by rememberSaveable(profile.id) { mutableStateOf(false) }
    val activeIp = activeTab?.activeEndpointHost?.takeIf { it.isNotBlank() } ?: profile.host
    val candidateCount = profile.allCandidateHosts().size
    val status = when {
        state.errorMessage != null -> "Error"
        state.isLoading -> "Loading"
        state.isFromCache -> "Cached"
        state.isConnected -> "Connected"
        else -> "Ready"
    }
    val statusColor = when {
        state.errorMessage != null -> p.error
        state.isConnected -> p.success
        else -> p.accent
    }
    MediaCard(highlighted = true) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                VideoTitle(profile.displayName)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(7.dp).background(statusColor, CircleShape))
                    Text(
                        "${profile.protocol.badge} · $activeIp:${profile.port}",
                        color = p.textMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (candidateCount > 1) {
                        StatusBadge("$candidateCount IPs", p.secondaryAccent)
                    }
                }
            }
            Text(status, color = statusColor, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
        activeTab?.statusNotice?.let { notice ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(p.accent.copy(alpha = 0.1f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(notice, Modifier.weight(1f), color = p.accent, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(
                    Modifier.size(20.dp).clip(CircleShape).clickable { vm.dismissTabStatusNotice(activeTab.tabId) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = p.textMuted, modifier = Modifier.size(12.dp))
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = vm::refreshCurrentDirectory,
                enabled = !state.isLoading,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            ) { Text("Refresh", color = p.accent, fontSize = 13.sp) }
            if (candidateCount > 1) {
                TextButton(
                    onClick = { vm.probeAndSwitchActiveIp(profile.id) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Icon(Icons.Default.NetworkCheck, contentDescription = null, tint = p.secondaryAccent, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Check IP", color = p.secondaryAccent, fontSize = 13.sp)
                }
            }
            TextButton(
                onClick = edit,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            ) { Text("Edit", color = p.secondaryAccent, fontSize = 13.sp) }
            TextButton(
                onClick = { confirm = true },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            ) { Text("Delete", color = p.error, fontSize = 13.sp) }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        containerColor = p.card,
        title = { Text("Delete ${profile.displayName}?", color = p.textPrimary) },
        confirmButton = { TextButton(onClick = { confirm = false; vm.deleteProfile(profile.id) }) { Text("Delete", color = p.error) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel", color = p.accent) } },
    )
}

@Composable
private fun HostEditor(
    id: String,
    initial: NetworkHostProfile?,
    editing: Boolean,
    savedProfiles: List<NetworkHostProfile>,
    dismiss: () -> Unit,
    onMergeWith: (secondaryId: String) -> Unit,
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
    var username by rememberSaveable { mutableStateOf(initial?.username.orEmpty()) }
    var password by rememberSaveable { mutableStateOf(initial?.password.orEmpty()) }
    var domain by rememberSaveable { mutableStateOf(initial?.domain.orEmpty()) }
    var control by rememberSaveable { mutableStateOf(initial?.controlUrl.orEmpty()) }
    var knownIps by rememberSaveable {
        mutableStateOf(
            ArrayList(
                (listOfNotNull(initial?.host?.trim()?.takeIf { it.isNotEmpty() }) +
                    initial?.knownHosts.orEmpty().map { it.trim() }.filter { it.isNotEmpty() })
                    .distinct()
            )
        )
    }
    var newAltIp by rememberSaveable { mutableStateOf("") }
    var showMergeList by rememberSaveable { mutableStateOf(false) }

    val mergeCandidates = remember(savedProfiles, id, protocol, editing) {
        if (!editing) emptyList()
        else savedProfiles.filter { it.id != id && it.protocol == protocol }
    }
    val web = protocol == NetworkProtocol.WEBDAV || protocol == NetworkProtocol.HTTP
    val smb = protocol.requiresShareName
    val credentials = protocol.supportsCredentials
    val valid = host.isNotBlank() && (port.toIntOrNull() ?: 0) in 1..65535 && (!smb || share.isNotBlank())

    Dialog(onDismissRequest = dismiss) {
        MediaCard(Modifier.fillMaxWidth().imePadding()) {
            Text(
                if (editing) "Edit Host" else "Add Host",
                color = p.textPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 19.sp,
            )
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                if (smb) HostField("Share Name", share) { share = it }
                if (credentials && !smb) HostField("Base Path", path) { path = it }
                if (protocol == NetworkProtocol.DLNA) HostField("Control URL", control, KeyboardType.Uri) { control = it }
                if (web) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("HTTPS", Modifier.weight(1f), color = p.textPrimary)
                    HubSwitch(https) { https = it }
                }
                if (credentials) {
                    HostField("Username (optional)", username) { username = it }
                    HostField("Password (optional)", password, KeyboardType.Password) { password = it }
                    if (smb) HostField("Domain (optional)", domain) { domain = it }
                }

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
                                        Icon(Icons.Default.Close, contentDescription = "Remove IP", tint = p.textMuted, modifier = Modifier.size(14.dp))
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
                        Icon(Icons.AutoMirrored.Filled.MergeType, contentDescription = null, tint = p.secondaryAccent, modifier = Modifier.size(16.dp))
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
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = dismiss) { Text("Cancel", color = p.textMuted) }
                TextButton(enabled = valid, onClick = {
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
                        )
                    )
                }) { Text("Save & Connect", color = if (valid) p.accent else p.textMuted) }
            }
        }
    }
}

@Composable
private fun HostField(label: String, value: String, type: KeyboardType = KeyboardType.Text, change: (String) -> Unit) {
    val p = RcTheme.palette
    OutlinedTextField(
        value,
        change,
        Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        visualTransformation = if (type == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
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
