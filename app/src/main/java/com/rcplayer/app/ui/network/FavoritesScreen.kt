package com.rcplayer.app.ui.network

import com.rcplayer.app.ui.components.RcScreenHeader
import com.rcplayer.app.ui.components.rcSurface
import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiFind
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.AlertDialog
import com.rcplayer.app.ui.components.RcButton as Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import com.rcplayer.app.ui.components.RcOutlinedButton as OutlinedButton
import com.rcplayer.app.ui.components.RcSwitch as Switch
import androidx.compose.material3.Text
import com.rcplayer.app.ui.components.RcTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.model.FavoriteFolderBookmark
import com.rcplayer.app.core.model.LocalShareServerState
import com.rcplayer.app.core.model.NetworkHostProfile
import com.rcplayer.app.core.model.NetworkProtocol
import com.rcplayer.app.core.model.NetworkTabState
import com.rcplayer.app.ui.library.MediaCard
import com.rcplayer.app.ui.library.MediaGrid
import com.rcplayer.app.ui.library.VideoTitle
import com.rcplayer.app.ui.library.fullRow
import java.util.UUID
import kotlinx.coroutines.delay


@Composable
fun FavoritesScreen(
    viewModel: NetworkHubViewModel,
    onOpenHostInNetwork: () -> Unit,
    onOpenScanNetwork: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val p = RcTheme.palette
    val haptics = LocalHapticFeedback.current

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
    var editingProfileId by rememberSaveable { mutableStateOf<String?>(null) }
    val editingProfile = remember(state.savedProfiles, editingProfileId) {
        editingProfileId?.let { id -> state.savedProfiles.find { it.id == id } }
    }
    var deleteCandidateId by rememberSaveable { mutableStateOf<String?>(null) }
    val deleteCandidate = remember(state.savedProfiles, deleteCandidateId) {
        deleteCandidateId?.let { id -> state.savedProfiles.find { it.id == id } }
    }

    MediaGrid(modifier) {
        fullRow {
            RcScreenHeader(title = "Favorites") {
                IconButton(onClick = onOpenScanNetwork, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.WifiFind, contentDescription = "Scan Wi-Fi", tint = p.textPrimary)
                }
                IconButton(onClick = { showAddDialog = true }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Add, contentDescription = "Add host", tint = p.accent)
                }
            }
        }

        // Prominent Share This Device (RC Share) banner card
        fullRow {
            LocalShareCard(
                share = state.localShareState,
                onToggle = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    viewModel.toggleLocalSharing()
                },
            )
        }

        state.lastAutoMergeNotice?.let { notice ->
            fullRow {
                FavoriteMergeNoticeBanner(notice, viewModel::dismissMergeNotice)
            }
        }

        state.errorMessage?.let { errorText ->
            fullRow {
                MediaCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(errorText, modifier = Modifier.weight(1f), color = p.error, fontSize = 13.sp)
                        IconButton(onClick = viewModel::dismissError, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Dismiss error", tint = p.textMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        // Pinned Folders horizontal strip
        if (state.favoriteFolders.isNotEmpty()) {
            fullRow {
                SectionHeader("Pinned Folders", state.favoriteFolders.size, p.accent)
            }
            fullRow {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 2.dp),
                ) {
                    items(state.favoriteFolders, key = { it.id }) { bookmark ->
                        PinnedFolderChip(
                            bookmark = bookmark,
                            onOpen = {
                                if (bookmark.hostId in state.credentialReentryProfileIds) {
                                    editingProfileId = bookmark.hostId
                                } else {
                                    viewModel.openFavoriteFolder(bookmark)
                                    onOpenHostInNetwork()
                                }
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
                    statusNotice = profileTab?.statusNotice ?: state.hostStatusNotices[profile.id],
                    starred = true,
                    needsReentry = profile.id in state.credentialReentryProfileIds,
                    onOpen = {
                        if (profile.id in state.credentialReentryProfileIds) {
                            editingProfileId = profile.id
                        } else {
                            viewModel.selectProfile(profile)
                            onOpenHostInNetwork()
                        }
                    },
                    onToggleFavorite = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        viewModel.toggleFavoriteHost(profile.id)
                    },
                    onCheckIp = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        viewModel.probeAndSwitchActiveIp(profile.id)
                    },
                    onDismissNotice = {
                        if (profileTab != null) viewModel.dismissTabStatusNotice(profileTab.tabId)
                        else viewModel.dismissHostStatusNotice(profile.id)
                    },
                    onEdit = { editingProfileId = profile.id },
                    onNewTab = {
                        if (profile.id in state.credentialReentryProfileIds) {
                            editingProfileId = profile.id
                        } else {
                            viewModel.openProfileInNewTab(profile)
                            onOpenHostInNetwork()
                        }
                    },
                    onDelete = { deleteCandidateId = profile.id },
                )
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
                    statusNotice = profileTab?.statusNotice ?: state.hostStatusNotices[profile.id],
                    starred = false,
                    needsReentry = profile.id in state.credentialReentryProfileIds,
                    onOpen = {
                        if (profile.id in state.credentialReentryProfileIds) {
                            editingProfileId = profile.id
                        } else {
                            viewModel.selectProfile(profile)
                            onOpenHostInNetwork()
                        }
                    },
                    onToggleFavorite = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        viewModel.toggleFavoriteHost(profile.id)
                    },
                    onCheckIp = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        viewModel.probeAndSwitchActiveIp(profile.id)
                    },
                    onDismissNotice = {
                        if (profileTab != null) viewModel.dismissTabStatusNotice(profileTab.tabId)
                        else viewModel.dismissHostStatusNotice(profile.id)
                    },
                    onEdit = { editingProfileId = profile.id },
                    onNewTab = {
                        if (profile.id in state.credentialReentryProfileIds) {
                            editingProfileId = profile.id
                        } else {
                            viewModel.openProfileInNewTab(profile)
                            onOpenHostInNetwork()
                        }
                    },
                    onDelete = { deleteCandidateId = profile.id },
                )
            }
        }
    }

    deleteCandidate?.let { profile ->
        AlertDialog(
            onDismissRequest = { deleteCandidateId = null },
            containerColor = p.card,
            title = { Text("Delete ${profile.displayName}?", color = p.textPrimary) },
            text = {
                Text(
                    "${profile.protocol.badge} · ${profile.host}:${profile.port}",
                    color = p.textMuted,
                    fontSize = 13.sp,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                )
            },
            confirmButton = {
                TextButton(
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = {
                        viewModel.deleteProfile(profile.id)
                        deleteCandidateId = null
                    },
                ) { Text("Delete", color = p.error, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = { deleteCandidateId = null },
                ) {
                    Text("Cancel", color = p.accent)
                }
            },
        )
    }

    editingProfile?.let { profile ->
        HostEditor(
            id = profile.id,
            initial = profile,
            editing = true,
            loginOnly = profile.id in state.credentialReentryProfileIds,
            savedProfiles = state.savedProfiles,
            dismiss = { editingProfileId = null },
            onMergeWith = { secondaryId ->
                editingProfileId = null
                viewModel.mergeSavedProfiles(profile.id, secondaryId)
            },
            onDelete = {
                editingProfileId = null
                viewModel.deleteProfile(profile.id)
            },
            save = { updated ->
                editingProfileId = null
                viewModel.saveAndConnectProfile(updated)
                onOpenHostInNetwork()
            },
        )
    }

    if (showAddDialog) {
        HostEditor(
            id = rememberSaveable { UUID.randomUUID().toString() },
            initial = null,
            editing = false,
            savedProfiles = state.savedProfiles,
            dismiss = { showAddDialog = false },
            onMergeWith = {},
            save = { profile ->
                showAddDialog = false
                viewModel.saveAndConnectProfile(profile.copy(isFavorite = true))
                onOpenHostInNetwork()
            },
        )
    }
}

private val NetworkProtocol.badge: String
    get() = if (this == NetworkProtocol.DLNA) "DLNA" else label

@Composable
private fun SectionHeader(title: String, count: Int, badgeColor: Color) {
    val p = RcTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            color = p.textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = count.toString(),
            modifier = Modifier
                .background(badgeColor.copy(alpha = 0.14f), CircleShape)
                .padding(horizontal = 8.dp, vertical = 2.dp),
            color = badgeColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
        )
    }
}

@Composable
private fun FavoriteMergeNoticeBanner(notice: String, onDismiss: () -> Unit) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val shape = s.buttonShape
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .rcSurface(shape, highlighted = true)
            .padding(start = 12.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Default.Sync, contentDescription = null, tint = p.accent, modifier = Modifier.size(16.dp))
        Text(
            text = notice,
            modifier = Modifier.weight(1f),
            color = p.textPrimary,
            fontSize = 12.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = p.textMuted, modifier = Modifier.size(18.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FavoriteDeviceCard(
    profile: NetworkHostProfile,
    openTab: NetworkTabState?,
    statusNotice: String?,
    starred: Boolean,
    needsReentry: Boolean,
    onOpen: () -> Unit,
    onToggleFavorite: () -> Unit,
    onCheckIp: () -> Unit,
    onDismissNotice: () -> Unit,
    onEdit: () -> Unit,
    onNewTab: () -> Unit,
    onDelete: () -> Unit,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val activeIp = openTab?.activeEndpointHost?.takeIf { it.isNotBlank() } ?: profile.host
    val ipCount = profile.allCandidateHosts().size
    val dotColor = when {
        openTab?.errorMessage != null -> p.error
        openTab?.isLoading == true -> p.accent
        openTab?.isConnected == true -> p.success
        openTab != null -> p.secondaryAccent
        else -> p.textMuted.copy(alpha = 0.65f)
    }
    var menuExpanded by remember { mutableStateOf(false) }
    val shape = s.cardShape

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .rcSurface(shape, interaction = Modifier.clickable(onClick = onOpen))
            .padding(start = 14.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(dotColor, CircleShape),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                VideoTitle(profile.displayName)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "$activeIp:${profile.port}",
                        color = p.textMuted,
                        fontSize = 12.sp,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FavoriteStatusBadge(profile.protocol.badge, p.accent)
                    if (needsReentry) {
                        FavoriteStatusBadge("Sign in again", p.error)
                    }
                    if (ipCount > 1) {
                        FavoriteStatusBadge("$ipCount IPs", p.secondaryAccent)
                    }
                }
            }
            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = if (starred) Icons.Default.Star else Icons.Default.StarBorder,
                    contentDescription = if (starred) "Unstar ${profile.displayName}" else "Star ${profile.displayName}",
                    tint = if (starred) p.warning else p.textMuted,
                    modifier = Modifier.size(22.dp),
                )
            }
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Options for ${profile.displayName}",
                        tint = p.textMuted,
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = p.cardElevated,
                ) {
                    DropdownMenuItem(
                        text = { Text("Open in New Tab", color = p.textPrimary) },
                        leadingIcon = { Icon(Icons.Default.Tab, null, tint = p.accent) },
                        onClick = {
                            menuExpanded = false
                            onNewTab()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Edit Host", color = p.textPrimary) },
                        leadingIcon = { Icon(Icons.Default.Edit, null, tint = p.accent) },
                        onClick = {
                            menuExpanded = false
                            onEdit()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Check IP", color = p.textPrimary) },
                        leadingIcon = { Icon(Icons.Default.NetworkCheck, null, tint = p.secondaryAccent) },
                        onClick = {
                            menuExpanded = false
                            onCheckIp()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Delete", color = p.error) },
                        leadingIcon = { Icon(Icons.Default.DeleteOutline, null, tint = p.error) },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        },
                    )
                }
            }
        }
        statusNotice?.let { notice ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = notice,
                    modifier = Modifier.weight(1f),
                    color = p.accent,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = onDismissNotice, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Dismiss status",
                        tint = p.textMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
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
    val shape = RcTheme.style.buttonShape
    val fill = p.cardElevated
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .widthIn(min = 160.dp, max = 260.dp)
            .heightIn(min = 56.dp)
            .rcSurface(shape, interaction = Modifier.clickable(onClick = onOpen))
            .padding(start = 12.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Default.Folder,
            contentDescription = null,
            tint = p.accent,
            modifier = Modifier.size(20.dp),
        )
        Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = bookmark.folderName,
                color = p.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = bookmark.hostDisplayName,
                color = p.textMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = "Folder options",
                    tint = p.textMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                containerColor = p.cardElevated,
            ) {
                DropdownMenuItem(
                    text = { Text("Open Folder", color = p.textPrimary) },
                    leadingIcon = { Icon(Icons.Default.Folder, null, tint = p.accent) },
                    onClick = {
                        menuExpanded = false
                        onOpen()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Unpin", color = p.error) },
                    leadingIcon = { Icon(Icons.Default.Close, null, tint = p.error) },
                    onClick = {
                        menuExpanded = false
                        onRemove()
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyFavoritesCard(
    onScanWifi: () -> Unit,
    onAddHost: () -> Unit,
) {
    val p = RcTheme.palette
    MediaCard(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 20.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .background(p.accent.copy(alpha = 0.12f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Wifi, contentDescription = null, tint = p.accent, modifier = Modifier.size(24.dp))
            }
            Text(
                text = "No saved devices yet",
                color = p.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onScanWifi,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.WifiFind, contentDescription = null, tint = p.accent, modifier = Modifier.size(18.dp))
                    Text(
                        "  Scan Wi-Fi",
                        color = p.accent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Button(
                    onClick = onAddHost,
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = p.accent,
                        contentColor = p.onAccent,
                    ),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(
                        "  Add Host",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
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
    val s = RcTheme.style
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1800)
            copied = false
        }
    }

    val shape = s.cardShape
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .rcSurface(shape, highlighted = share.isRunning)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RcTheme.style.innerShape)
                    .background((if (share.isRunning) p.success else p.accent).copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.WifiTethering,
                    contentDescription = null,
                    tint = if (share.isRunning) p.success else p.accent,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Share This Device (RC Share)",
                    color = p.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .background(if (share.isRunning) p.success else p.textMuted.copy(alpha = 0.6f), CircleShape),
                    )
                    Text(
                        text = if (share.isRunning) "Live · ${share.sharedVideoCount} videos" else "Off · Stream to nearby devices",
                        color = if (share.isRunning) p.success else p.textMuted,
                        fontSize = 12.sp,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Switch(
                checked = share.isRunning,
                onCheckedChange = { onToggle() },
            )
        }

        if (share.isRunning && !share.shareUrl.isNullOrBlank()) {
            val url = share.shareUrl.orEmpty()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RcTheme.style.innerShape)
                    .background(Color.Black.copy(alpha = 0.45f))
                    .border(0.75.dp, p.accent.copy(alpha = 0.35f), RcTheme.style.innerShape)
                    .clickable {
                        clipboardManager.setText(AnnotatedString(url))
                        val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                        cm?.setPrimaryClip(ClipData.newPlainText("RC Share URL", url))
                        copied = true
                    }
                    .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.weight(1f)) {
                    SelectionContainer {
                        Text(
                            text = url,
                            color = p.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background((if (copied) p.success else p.accent).copy(alpha = 0.16f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
                        contentDescription = "Copy URL",
                        tint = if (copied) p.success else p.accent,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = if (copied) "Copied" else "Copy",
                        color = if (copied) p.success else p.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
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
        text = text,
        modifier = Modifier
            .background(tint.copy(alpha = 0.14f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        color = tint,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
        maxLines = 1,
        softWrap = false,
    )
}
