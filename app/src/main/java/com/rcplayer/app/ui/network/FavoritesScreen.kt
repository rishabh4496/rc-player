package com.rcplayer.app.ui.network

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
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
import com.rcplayer.app.core.model.FavoriteFolderBookmark
import com.rcplayer.app.core.model.LocalShareServerState
import com.rcplayer.app.core.model.NetworkHostProfile
import com.rcplayer.app.core.model.NetworkProtocol
import com.rcplayer.app.core.model.NetworkTabState
import com.rcplayer.app.ui.adaptive.rememberDeviceLayoutProfile
import com.rcplayer.app.ui.library.MediaCard
import com.rcplayer.app.ui.library.MediaGrid
import com.rcplayer.app.ui.library.VideoTitle
import com.rcplayer.app.ui.library.fullRow
import java.util.UUID

@Composable
fun FavoritesScreen(
    viewModel: NetworkHubViewModel,
    onOpenHostInNetwork: () -> Unit,
    onOpenScanNetwork: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val p = RcTheme.palette
    val s = RcTheme.style
    val haptics = LocalHapticFeedback.current
    val layout = rememberDeviceLayoutProfile()

    val favoriteProfiles = remember(state.savedProfiles) {
        state.savedProfiles.filter { it.isFavorite }
    }
    val otherProfiles = remember(state.savedProfiles) {
        state.savedProfiles.filterNot { it.isFavorite }
    }
    val tabsByProfile = remember(state.tabs) {
        state.tabs.groupBy { it.profile.id }
    }

    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<NetworkHostProfile?>(null) }

    MediaGrid(modifier) {
        fullRow {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Favorites",
                    Modifier.weight(1f),
                    color = p.textPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 22.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                HeaderPillButton(
                    label = "Scan Wi-Fi",
                    icon = Icons.Default.Wifi,
                    containerColor = p.accent.copy(alpha = 0.14f),
                    contentColor = p.accent,
                    borderColor = p.accent.copy(alpha = s.borderHighlightAlpha),
                    onClick = onOpenScanNetwork,
                )
                HeaderPillButton(
                    label = "Add",
                    icon = Icons.Default.Add,
                    containerColor = p.accent,
                    contentColor = p.onAccent,
                    borderColor = p.accent,
                    onClick = { showAddDialog = true },
                )
            }
        }

        state.lastAutoMergeNotice?.let { notice ->
            fullRow {
                FavoriteMergeNoticeBanner(notice, viewModel::dismissMergeNotice)
            }
        }

        state.errorMessage?.let { errorText ->
            fullRow {
                MediaCard {
                    Text(errorText, color = p.error, fontSize = 13.sp)
                }
            }
        }

        if (state.savedProfiles.isEmpty()) {
            fullRow {
                EmptyFavoritesCard(
                    onScanWifi = onOpenScanNetwork,
                    onAddHost = { showAddDialog = true },
                )
            }
        }

        if (favoriteProfiles.isNotEmpty()) {
            fullRow {
                SectionHeader("Starred Devices", favoriteProfiles.size, p.warning)
            }
            items(favoriteProfiles, key = { "fav-${it.id}" }) { profile ->
                val profileTab = tabsByProfile[profile.id]?.firstOrNull { it.tabId == state.activeTabId }
                    ?: tabsByProfile[profile.id]?.firstOrNull()
                FavoriteDeviceCard(
                    profile = profile,
                    openTab = profileTab,
                    starred = true,
                    compactGrid = layout.gridColumns >= 2,
                    onOpen = {
                        viewModel.selectProfile(profile)
                        onOpenHostInNetwork()
                    },
                    onToggleFavorite = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        viewModel.toggleFavoriteHost(profile.id)
                    },
                    onCheckIp = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        viewModel.probeAndSwitchActiveIp(profile.id)
                    },
                    onNewTab = {
                        viewModel.openProfileInNewTab(profile)
                        onOpenHostInNetwork()
                    },
                    onDelete = { deleteCandidate = profile },
                )
            }
        }

        if (state.favoriteFolders.isNotEmpty()) {
            fullRow {
                SectionHeader("Pinned Folders", state.favoriteFolders.size, p.accent)
            }
            fullRow {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 2.dp),
                ) {
                    items(state.favoriteFolders, key = { it.id }) { bookmark ->
                        PinnedFolderChip(
                            bookmark = bookmark,
                            onOpen = {
                                viewModel.openFavoriteFolder(bookmark)
                                onOpenHostInNetwork()
                            },
                            onRemove = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                viewModel.deleteFavoriteFolder(bookmark.id)
                            },
                        )
                    }
                }
            }
        }

        if (otherProfiles.isNotEmpty()) {
            fullRow {
                SectionHeader(
                    title = if (favoriteProfiles.isEmpty()) "Saved Devices" else "Other Saved Devices",
                    count = otherProfiles.size,
                    badgeColor = p.secondaryAccent,
                )
            }
            items(otherProfiles, key = { "other-${it.id}" }) { profile ->
                val profileTab = tabsByProfile[profile.id]?.firstOrNull { it.tabId == state.activeTabId }
                    ?: tabsByProfile[profile.id]?.firstOrNull()
                FavoriteDeviceCard(
                    profile = profile,
                    openTab = profileTab,
                    starred = false,
                    compactGrid = layout.gridColumns >= 2,
                    onOpen = {
                        viewModel.selectProfile(profile)
                        onOpenHostInNetwork()
                    },
                    onToggleFavorite = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        viewModel.toggleFavoriteHost(profile.id)
                    },
                    onCheckIp = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        viewModel.probeAndSwitchActiveIp(profile.id)
                    },
                    onNewTab = {
                        viewModel.openProfileInNewTab(profile)
                        onOpenHostInNetwork()
                    },
                    onDelete = { deleteCandidate = profile },
                )
            }
        }

        fullRow {
            LocalShareCard(
                share = state.localShareState,
                onToggle = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    viewModel.toggleLocalSharing()
                },
            )
        }
    }

    deleteCandidate?.let { profile ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            containerColor = p.card,
            title = { Text("Delete ${profile.displayName}?", color = p.textPrimary) },
            text = {
                Text(
                    "${profile.protocol.badge} · ${profile.host}:${profile.port}",
                    color = p.textMuted,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteProfile(profile.id)
                    deleteCandidate = null
                }) { Text("Delete", color = p.error, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) {
                    Text("Cancel", color = p.accent)
                }
            },
        )
    }

    if (showAddDialog) {
        FavoriteHostEditorDialog(
            id = rememberSaveable { UUID.randomUUID().toString() },
            initial = null,
            onDismiss = { showAddDialog = false },
            onSave = { profile ->
                showAddDialog = false
                viewModel.saveAndConnectProfile(profile)
                onOpenHostInNetwork()
            },
        )
    }
}

private val NetworkProtocol.badge: String
    get() = if (this == NetworkProtocol.DLNA) "DLNA" else label

@Composable
private fun HeaderPillButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    containerColor: Color,
    contentColor: Color,
    borderColor: Color,
    onClick: () -> Unit,
) {
    val shape = CircleShape
    Row(
        Modifier
            .clip(shape)
            .background(containerColor)
            .border(RcTheme.style.cardBorderWidth, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(15.dp))
        Text(
            label,
            color = contentColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
private fun SectionHeader(title: String, count: Int, badgeColor: Color) {
    val p = RcTheme.palette
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            title,
            color = p.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            count.toString(),
            Modifier
                .background(badgeColor.copy(alpha = 0.14f), CircleShape)
                .padding(horizontal = 7.dp, vertical = 2.dp),
            color = badgeColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun FavoriteMergeNoticeBanner(notice: String, onDismiss: () -> Unit) {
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
private fun FavoriteDeviceCard(
    profile: NetworkHostProfile,
    openTab: NetworkTabState?,
    starred: Boolean,
    compactGrid: Boolean,
    onOpen: () -> Unit,
    onToggleFavorite: () -> Unit,
    onCheckIp: () -> Unit,
    onNewTab: () -> Unit,
    onDelete: () -> Unit,
) {
    val p = RcTheme.palette
    val activeIp = openTab?.activeEndpointHost?.takeIf { it.isNotBlank() } ?: profile.host
    val ipCount = profile.allCandidateHosts().size
    val dotColor = when {
        openTab?.errorMessage != null -> p.error
        openTab?.isLoading == true -> p.accent
        openTab?.isConnected == true -> p.success
        openTab != null -> p.secondaryAccent
        else -> p.textMuted.copy(alpha = 0.65f)
    }

    MediaCard(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
        highlighted = starred,
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    imageVector = if (starred) Icons.Default.Star else Icons.Default.StarBorder,
                    contentDescription = if (starred) "Unstar device" else "Star device",
                    tint = if (starred) p.warning else p.textMuted,
                    modifier = Modifier.size(21.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(7.dp).background(dotColor, CircleShape))
                    Box(Modifier.weight(1f, fill = false)) {
                        VideoTitle(profile.displayName)
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        "$activeIp:${profile.port}",
                        color = p.textMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (ipCount > 1) {
                        FavoriteStatusBadge("$ipCount IPs", p.secondaryAccent)
                    }
                }
            }
            FavoriteStatusBadge(profile.protocol.badge, p.accent)
        }

        openTab?.statusNotice?.let { notice ->
            Text(
                notice,
                color = p.accent,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp),
            )
        }

        if (starred || !compactGrid || ipCount > 1) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (starred || ipCount > 1) {
                    CompactActionChip(
                        label = "Check IP",
                        icon = Icons.Default.NetworkCheck,
                        tint = p.secondaryAccent,
                        onClick = onCheckIp,
                    )
                }
                CompactActionChip(
                    label = "New Tab",
                    icon = Icons.Default.Tab,
                    tint = p.accent,
                    onClick = onNewTab,
                )
                CompactActionChip(
                    label = "Delete",
                    icon = Icons.Default.DeleteOutline,
                    tint = p.error,
                    onClick = onDelete,
                )
            }
        }
    }
}

@Composable
private fun PinnedFolderChip(
    bookmark: FavoriteFolderBookmark,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val shape = RoundedCornerShape(s.buttonCornerRadius)
    Row(
        Modifier
            .widthIn(min = 132.dp, max = 240.dp)
            .clip(shape)
            .background(p.cardElevated.copy(alpha = s.cardAlpha))
            .border(s.cardBorderWidth, p.accent.copy(alpha = s.borderHighlightAlpha), shape)
            .clickable(onClick = onOpen)
            .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            Icons.Default.Folder,
            contentDescription = null,
            tint = p.accent,
            modifier = Modifier.size(18.dp),
        )
        Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                bookmark.folderName,
                color = p.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                bookmark.hostDisplayName,
                color = p.textMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            Modifier
                .size(26.dp)
                .clip(CircleShape)
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Default.Close,
                contentDescription = "Unpin folder",
                tint = p.textMuted,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
private fun EmptyFavoritesCard(
    onScanWifi: () -> Unit,
    onAddHost: () -> Unit,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    MediaCard(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 18.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(48.dp)
                    .background(p.accent.copy(alpha = 0.12f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Wifi, contentDescription = null, tint = p.accent, modifier = Modifier.size(24.dp))
            }
            Text(
                "No saved local devices",
                color = p.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HeaderPillButton(
                    label = "Scan Wi-Fi",
                    icon = Icons.Default.Wifi,
                    containerColor = p.accent.copy(alpha = 0.14f),
                    contentColor = p.accent,
                    borderColor = p.accent.copy(alpha = s.borderHighlightAlpha),
                    onClick = onScanWifi,
                )
                HeaderPillButton(
                    label = "Add Host",
                    icon = Icons.Default.Add,
                    containerColor = p.accent,
                    contentColor = p.onAccent,
                    borderColor = p.accent,
                    onClick = onAddHost,
                )
            }
        }
    }
}

@Composable
private fun LocalShareCard(
    share: LocalShareServerState,
    onToggle: () -> Unit,
) {
    val p = RcTheme.palette
    MediaCard(Modifier.fillMaxWidth(), highlighted = share.isRunning) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                Icons.Default.WifiTethering,
                contentDescription = null,
                tint = if (share.isRunning) p.success else p.accent,
                modifier = Modifier.size(19.dp),
            )
            Text(
                "Share This Device on Wi-Fi",
                Modifier.weight(1f),
                color = p.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Switch(
                checked = share.isRunning,
                onCheckedChange = { onToggle() },
                colors = SwitchDefaults.colors(
                    checkedTrackColor = p.accent,
                    checkedThumbColor = p.onAccent,
                    uncheckedTrackColor = p.border,
                    uncheckedThumbColor = p.textMuted,
                ),
            )
        }
        if (share.isRunning) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.size(8.dp).background(p.success, CircleShape))
                Box(Modifier.weight(1f)) {
                    SelectionContainer {
                        Text(
                            share.shareUrl.orEmpty(),
                            color = p.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                FavoriteStatusBadge("${share.sharedVideoCount} videos", p.textMuted)
            }
        }
        share.errorMessage?.let { error ->
            Text(error, color = p.error, fontSize = 12.sp)
        }
    }
}

@Composable
private fun FavoriteStatusBadge(text: String, tint: Color) {
    Text(
        text,
        Modifier
            .background(tint.copy(alpha = 0.14f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        color = tint,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
    )
}

@Composable
private fun CompactActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(RcTheme.style.buttonCornerRadius)
    Row(
        Modifier
            .clip(shape)
            .background(tint.copy(alpha = 0.10f))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
        Text(
            label,
            color = tint,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun FavoriteHostEditorDialog(
    id: String,
    initial: NetworkHostProfile?,
    onDismiss: () -> Unit,
    onSave: (NetworkHostProfile) -> Unit,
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
    var starOnSave by rememberSaveable { mutableStateOf(initial?.isFavorite ?: true) }

    val web = protocol == NetworkProtocol.WEBDAV || protocol == NetworkProtocol.HTTP
    val smb = protocol.requiresShareName
    val credentials = protocol.supportsCredentials
    val valid = host.isNotBlank() && (port.toIntOrNull() ?: 0) in 1..65535 && (!smb || share.isNotBlank())

    Dialog(onDismissRequest = onDismiss) {
        MediaCard(Modifier.fillMaxWidth().imePadding()) {
            Text(
                "Add Host",
                color = p.textPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 19.sp,
            )
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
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
                FavoriteHostField("Display Name", name) { name = it }
                FavoriteHostField("Host / IP", host) { host = it }
                FavoriteHostField("Port", port, KeyboardType.Number) { port = it.filter(Char::isDigit).take(5) }
                if (smb) FavoriteHostField("Share Name", share) { share = it }
                if (credentials && !smb) FavoriteHostField("Base Path", path) { path = it }
                if (protocol == NetworkProtocol.DLNA) {
                    FavoriteHostField("Control URL", control, KeyboardType.Uri) { control = it }
                }
                if (web) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("HTTPS", Modifier.weight(1f), color = p.textPrimary)
                        Switch(
                            checked = https,
                            onCheckedChange = { https = it },
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = p.accent,
                                checkedThumbColor = p.onAccent,
                                uncheckedTrackColor = p.border,
                                uncheckedThumbColor = p.textMuted,
                            ),
                        )
                    }
                }
                if (credentials) {
                    FavoriteHostField("Username (optional)", username) { username = it }
                    FavoriteHostField("Password (optional)", password, KeyboardType.Password) { password = it }
                    if (smb) FavoriteHostField("Domain (optional)", domain) { domain = it }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (starOnSave) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = null,
                        tint = if (starOnSave) p.warning else p.textMuted,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Pin to Starred", Modifier.weight(1f), color = p.textPrimary, fontSize = 13.sp)
                    Switch(
                        checked = starOnSave,
                        onCheckedChange = { starOnSave = it },
                        colors = SwitchDefaults.colors(
                            checkedTrackColor = p.warning,
                            checkedThumbColor = p.onAccent,
                            uncheckedTrackColor = p.border,
                            uncheckedThumbColor = p.textMuted,
                        ),
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = p.textMuted)
                }
                TextButton(
                    enabled = valid,
                    onClick = {
                        val primaryHost = host.trim()
                        onSave(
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
                                knownHosts = listOf(primaryHost),
                                deviceFingerprint = initial?.deviceFingerprint,
                                hostname = initial?.hostname,
                                macAddress = initial?.macAddress,
                                lastActiveHost = primaryHost,
                                isFavorite = starOnSave,
                            )
                        )
                    },
                ) {
                    Text("Save & Connect", color = if (valid) p.accent else p.textMuted)
                }
            }
        }
    }
}

@Composable
private fun FavoriteHostField(
    label: String,
    value: String,
    type: KeyboardType = KeyboardType.Text,
    onChange: (String) -> Unit,
) {
    val p = RcTheme.palette
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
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
