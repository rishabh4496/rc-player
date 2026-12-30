package com.rcplayer.app.ui.network

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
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
    val sortedVisible = remember(state.entries, state.searchQuery) {
        val q = state.searchQuery.trim()
        state.entries
            .filter { q.isEmpty() || it.name.contains(q, ignoreCase = true) }
            .sortedBy { !it.isDirectory }
    }
    var dialogId by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var seed by remember { mutableStateOf<NetworkHostProfile?>(null) }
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
            MediaCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Column(Modifier.weight(1f)) {
                        VideoTitle(host.displayName)
                        Text("${host.host}:${host.port}", color = p.textMuted, fontSize = 12.sp)
                    }
                    BadgeText(host.protocol.badge)
                    TextButton(onClick = {
                        if (host.protocol.supportsCredentials) showEditor(host.toHostProfile(idOverride = UUID.randomUUID().toString()))
                        else viewModel.quickAddDiscoveredHost(host)
                    }) { Text("+ Save", color = p.accent) }
                }
            }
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
                    MediaCard(Modifier.widthIn(max = 240.dp).clickable { viewModel.selectProfile(profile) },
                        highlighted = active?.id == profile.id) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(1f, fill = false)) { VideoTitle(profile.displayName) }
                            BadgeText(profile.protocol.badge)
                        }
                    }
                }
            }
        }
        if (active != null) {
            fullRow { ActiveHostCard(active, state, viewModel) { showEditor(active, true) } }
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
    dialogId?.let { id ->
        HostEditor(id, seed, editing, { dialogId = null }) {
            viewModel.saveAndConnectProfile(it)
            dialogId = null
        }
    }
}

private val NetworkProtocol.badge get() = if (this == NetworkProtocol.DLNA) "DLNA" else label

@Composable
private fun BadgeText(text: String) {
    val p = RcTheme.palette
    Text(text, Modifier.background(p.accent.copy(alpha = .12f), CircleShape).padding(horizontal = 9.dp, vertical = 4.dp),
        color = p.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun Progress() {
    val p = RcTheme.palette
    LinearProgressIndicator(Modifier.fillMaxWidth(), color = p.accent, trackColor = p.border)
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
private fun ActiveHostCard(profile: NetworkHostProfile, state: NetworkHubUiState, vm: NetworkHubViewModel, edit: () -> Unit) {
    val p = RcTheme.palette
    var confirm by rememberSaveable(profile.id) { mutableStateOf(false) }
    val status = when {
        state.errorMessage != null -> "Error"
        state.isLoading -> "Loading"
        state.isFromCache -> "Cached"
        state.isConnected -> "Connected"
        else -> "Ready"
    }
    MediaCard(highlighted = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                VideoTitle(profile.displayName)
                Text("${profile.protocol.badge} · ${profile.host}:${profile.port}", color = p.textMuted, fontSize = 12.sp)
            }
            Text(status, color = when {
                state.errorMessage != null -> p.error
                state.isConnected -> p.success
                else -> p.accent
            }, fontSize = 13.sp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = vm::refreshCurrentDirectory, enabled = !state.isLoading) { Text("Refresh", color = p.accent) }
            TextButton(onClick = edit) { Text("Edit", color = p.secondaryAccent) }
            TextButton(onClick = { confirm = true }) { Text("Delete", color = p.error) }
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
    dismiss: () -> Unit,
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
    val web = protocol == NetworkProtocol.WEBDAV || protocol == NetworkProtocol.HTTP
    val smb = protocol.requiresShareName
    val credentials = protocol.supportsCredentials
    val valid = host.isNotBlank() && (port.toIntOrNull() ?: 0) in 1..65535 && (!smb || share.isNotBlank())
    Dialog(onDismissRequest = dismiss) {
        MediaCard(Modifier.fillMaxWidth().imePadding()) {
            Text(if (editing) "Edit Host" else "Add Host", color = p.textPrimary,
                fontWeight = FontWeight.Bold, fontSize = 19.sp)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NetworkProtocol.entries.forEach { option ->
                        FilterChip(selected = protocol == option, onClick = {
                            if (protocol != option) {
                                protocol = option
                                port = option.defaultPort.toString()
                            }
                        }, label = { Text(option.label) }, colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = p.accent, selectedLabelColor = p.onAccent, labelColor = p.textPrimary))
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
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = dismiss) { Text("Cancel", color = p.textMuted) }
                TextButton(enabled = valid, onClick = {
                    save(NetworkHostProfile(
                        id = id, displayName = name.trim().ifEmpty { host.trim() }, protocol = protocol,
                        host = host.trim(), port = port.toInt(),
                        shareName = if (smb) share.trim() else "",
                        basePath = if (!smb) path.trim() else "",
                        username = if (credentials) username.trim() else "",
                        password = if (credentials) password else "",
                        domain = if (smb) domain.trim() else "",
                        useHttps = web && https,
                        controlUrl = control.trim().takeIf { protocol == NetworkProtocol.DLNA && it.isNotEmpty() },
                    ))
                }) { Text("Save & Connect", color = if (valid) p.accent else p.textMuted) }
            }
        }
    }
}

@Composable
private fun HostField(label: String, value: String, type: KeyboardType = KeyboardType.Text, change: (String) -> Unit) {
    val p = RcTheme.palette
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        visualTransformation = if (type == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = p.textPrimary, unfocusedTextColor = p.textPrimary,
            focusedLabelColor = p.accent, unfocusedLabelColor = p.textMuted, cursorColor = p.accent,
            focusedBorderColor = p.accent, unfocusedBorderColor = p.border))
}
