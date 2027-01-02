package com.rcplayer.app.ui.smb

import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Image
import com.rcplayer.app.ui.components.RcScreenHeader
import com.rcplayer.app.ui.components.rcSurface
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import com.rcplayer.app.ui.components.RcTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.ui.theme.interactiveBorderColor
import com.rcplayer.app.core.model.SmbEntry
import com.rcplayer.app.core.model.SmbShareConfig
import com.rcplayer.app.core.model.BrowserPresentationOrdering
import com.rcplayer.app.core.model.BrowserViewMode
import com.rcplayer.app.core.model.VideoItem
import com.rcplayer.app.ui.adaptive.rememberDeviceLayoutProfile
import com.rcplayer.app.ui.components.BrowserOptionsButton
import com.rcplayer.app.ui.components.BrowserResults
import com.rcplayer.app.ui.library.MediaCard
import com.rcplayer.app.ui.library.MediaFilter
import com.rcplayer.app.ui.library.VideoTitle
import java.util.UUID


@Composable
fun SmbBrowserScreen(
    viewModel: SmbBrowserViewModel,
    onOpenPlayer: () -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val p = RcTheme.palette
    val s = RcTheme.style
    val layout = rememberDeviceLayoutProfile()
    val pad = layout.contentHorizontalPadding

    var dialogOpen by rememberSaveable { mutableStateOf(false) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteShareId by rememberSaveable { mutableStateOf<String?>(null) }
    val deleteShare = remember(state.savedShares, state.activeShare, deleteShareId) {
        deleteShareId?.let { id ->
            state.activeShare?.takeIf { it.id == id } ?: state.savedShares.find { it.id == id }
        }
    }
    val active = state.activeShare
    val inFolder = state.currentPath.isNotEmpty()
    val back = { if (inFolder) viewModel.navigateUp() else onBack?.invoke() ?: Unit }
    val sortedEntries = remember(state.entries, state.presentation) {
        BrowserPresentationOrdering.sortSmbEntries(state.entries, state.presentation)
    }
    val groupedEntries = remember(sortedEntries, state.presentation.groupBy) {
        BrowserPresentationOrdering.groupSmbEntries(sortedEntries, state.presentation.groupBy)
    }
    BackHandler(enabled = inFolder || onBack != null, onBack = back)

    Column(
        modifier = modifier.fillMaxSize(),
    ) {
        RcScreenHeader(
            title = "SMB Shares",
            modifier = Modifier.padding(start = if (inFolder || onBack != null) 4.dp else pad, end = pad, top = 6.dp),
            leading = if (inFolder || onBack != null) {
                {
                    IconButton(onClick = back, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = p.textPrimary)
                    }
                }
            } else {
                null
            },
        ) {
            if (state.queueCount > 0) {
                Text(
                    text = "Q · ${state.queueCount}",
                    color = p.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                    modifier = Modifier
                        .clip(RcTheme.style.buttonShape)
                        .background(p.accent.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
            IconButton(
                onClick = {
                    editId = null
                    dialogOpen = true
                },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add SMB share", tint = p.accent)
            }
        }

        // Saved shares strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = pad, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            state.savedShares.forEach { share ->
                val selected = active?.id == share.id
                Row(
                    modifier = Modifier
                        .widthIn(max = 220.dp)
                        .heightIn(min = 48.dp)
                        .rcSurface(
                            RcTheme.style.buttonShape,
                            highlighted = selected,
                            interaction = Modifier.clickable { viewModel.selectShare(share) },
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (selected && state.isConnected) {
                        Box(Modifier.size(7.dp).background(p.success, CircleShape))
                    }
                    Text(
                        text = share.displayName,
                        modifier = Modifier.weight(1f, fill = false),
                        color = if (selected) p.accent else p.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (state.savedShares.isEmpty()) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .rcSurface(
                            RcTheme.style.buttonShape,
                            highlighted = true,
                            interaction = Modifier.clickable {
                                editId = null
                                dialogOpen = true
                            },
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = p.accent, modifier = Modifier.size(18.dp))
                    Text("Add SMB Share", color = p.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (active != null) {
            Box(Modifier.padding(horizontal = pad, vertical = 4.dp)) {
                MediaCard(highlighted = state.isConnected) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(end = 10.dp)
                                .size(8.dp)
                                .background(
                                    color = when {
                                        state.isConnected -> p.success
                                        state.isLoading -> p.accent
                                        else -> p.textMuted
                                    },
                                    shape = CircleShape,
                                ),
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            VideoTitle("${active.host} / ${active.shareName}")
                            Text(
                                text = when {
                                    state.isConnected -> "Connected"
                                    state.isLoading -> "Connecting…"
                                    else -> "Disconnected"
                                },
                                color = if (state.isConnected) p.success else p.textMuted,
                                fontSize = 12.sp,
                                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                            )
                        }
                        IconButton(
                            onClick = {
                                editId = active.id
                                dialogOpen = true
                            },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit share", tint = p.accent)
                        }
                        IconButton(
                            onClick = { deleteShareId = active.id },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Remove saved share", tint = p.textMuted)
                        }
                    }
                }
            }

            val breadcrumbScroll = rememberScrollState()
            LaunchedEffect(state.breadcrumbs, breadcrumbScroll.maxValue) {
                breadcrumbScroll.scrollTo(breadcrumbScroll.maxValue)
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(
                    start = pad,
                    end = (pad - 4.dp).coerceAtLeast(4.dp),
                    top = 2.dp,
                    bottom = 2.dp,
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(breadcrumbScroll),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    state.breadcrumbs.forEachIndexed { index, name ->
                        val isLast = index == state.breadcrumbs.lastIndex
                        if (index > 0) {
                            Text("›", color = p.textMuted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 4.dp))
                        }
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RcTheme.style.innerShape)
                                .clickable(enabled = !isLast) { viewModel.navigateToBreadcrumb(index) }
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = name,
                                color = if (isLast) p.textPrimary else p.accent,
                                fontSize = 13.sp,
                                fontWeight = if (isLast) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    }
                }
                BrowserOptionsButton(
                    presentation = state.presentation,
                    sortFields = BrowserPresentationOrdering.smbSortFields,
                    groupModes = BrowserPresentationOrdering.smbGroupModes,
                    contentDescription = "SMB browse options",
                    onSortSelected = { field, order ->
                        viewModel.setPresentation(state.presentation.copy(sortField = field, sortOrder = order))
                    },
                    onGroupModeSelected = { viewModel.setPresentation(state.presentation.copy(groupBy = it)) },
                    onViewModeSelected = { viewModel.setPresentation(state.presentation.copy(viewMode = it)) },
                )
            }

            Box(Modifier.padding(horizontal = pad, vertical = 4.dp)) {
                MediaFilter(state.searchQuery, "Filter folders or videos", viewModel::updateSearchQuery)
            }
        }

        if (state.isLoading) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .padding(horizontal = pad),
                color = p.accent,
                trackColor = p.border.copy(alpha = 0.4f),
            )
        }

        state.errorMessage?.let { message ->
            Box(Modifier.padding(horizontal = pad, vertical = 6.dp)) {
                MediaCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(message, Modifier.weight(1f), color = p.error, fontSize = 13.sp)
                        TextButton(
                            onClick = if (active != null) viewModel::retry else viewModel::dismissError,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(if (active != null) "Retry" else "Dismiss", color = p.accent, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (active == null && !state.isLoading && state.errorMessage == null) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(pad), contentAlignment = Alignment.TopCenter) {
                MediaCard(Modifier.fillMaxWidth()) {
                    Text(
                        text = if (state.savedShares.isEmpty()) "No saved SMB shares yet" else "Select a saved share above",
                        color = p.textMuted,
                        fontSize = 13.sp,
                    )
                }
            }
        } else if (active != null && state.entries.isEmpty() && !state.isLoading && state.errorMessage == null) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(pad), contentAlignment = Alignment.TopCenter) {
                MediaCard(Modifier.fillMaxWidth()) {
                    Text(
                        text = if (state.searchQuery.isNotBlank()) "No matching items" else "Empty folder",
                        color = p.textMuted,
                        fontSize = 13.sp,
                    )
                }
            }
        } else {
            BrowserResults(
                sections = groupedEntries,
                viewMode = state.presentation.viewMode,
                keyOf = { it.fullPath },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = pad, vertical = 8.dp),
                itemContent = { entry, viewMode ->
                    SmbEntryCard(
                        entry = entry,
                        viewMode = viewMode,
                        previewItem = viewModel.previewItem(state.activeShare, entry),
                        loadThumbnail = viewModel::getThumbnail,
                        onOpenFolder = { viewModel.openFolder(entry) },
                        onPlay = {
                            viewModel.playFile(entry)
                            onOpenPlayer()
                        },
                        onEnqueue = { viewModel.enqueueFile(entry) },
                    )
                },
            )
        }
    }

    deleteShare?.let { share ->
        AlertDialog(
            onDismissRequest = { deleteShareId = null },
            containerColor = p.card,
            title = { Text("Remove ${share.displayName}?", color = p.textPrimary) },
            text = {
                Text(
                    "${share.host} / ${share.shareName}",
                    color = p.textMuted,
                    fontSize = 13.sp,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                )
            },
            confirmButton = {
                TextButton(
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = {
                        viewModel.deleteShare(share.id)
                        deleteShareId = null
                    },
                ) { Text("Remove", color = p.error, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = { deleteShareId = null },
                ) { Text("Cancel", color = p.accent) }
            },
        )
    }

    if (dialogOpen) {
        val editingShare = editId?.let { id ->
            active?.takeIf { it.id == id } ?: state.savedShares.find { it.id == id }
        }
        ShareDialog(editingShare, { dialogOpen = false }) {
            viewModel.saveAndConnectShare(it)
            dialogOpen = false
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SmbEntryCard(
    entry: SmbEntry,
    viewMode: BrowserViewMode,
    previewItem: VideoItem?,
    loadThumbnail: suspend (VideoItem) -> ByteArray?,
    onOpenFolder: () -> Unit,
    onPlay: () -> Unit,
    onEnqueue: () -> Unit,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val open = if (entry.isDirectory) onOpenFolder else onPlay
    val tileMode = viewMode in setOf(
        BrowserViewMode.LARGE_ICONS,
        BrowserViewMode.MEDIUM_ICONS,
        BrowserViewMode.SMALL_ICONS,
        BrowserViewMode.TILES,
    )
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
                    modifier = Modifier.size(if (viewMode == BrowserViewMode.SMALL_ICONS) 34.dp else 48.dp)
                        .clip(RcTheme.style.innerShape)
                        .background((if (entry.isDirectory) p.accent else p.secondaryAccent).copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    SmbPreviewIcon(
                        entry,
                        previewItem,
                        loadThumbnail,
                        if (viewMode == BrowserViewMode.SMALL_ICONS) 18.dp else 24.dp,
                    )
                }
                VideoTitle(entry.name)
                SmbEntryDetail(entry, viewMode)
            }
        }
        return
    }
    val shape = s.cardShape
    val fill = p.card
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
            .rcSurface(shape, interaction = Modifier.clickable(onClick = open))
            .padding(start = 12.dp, end = if (entry.isDirectory) 12.dp else 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(if (contentMode) 52.dp else 38.dp)
                .clip(RcTheme.style.innerShape)
                .background((if (entry.isDirectory) p.accent else p.secondaryAccent).copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            SmbPreviewIcon(entry, previewItem, loadThumbnail, if (contentMode) 28.dp else 20.dp)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            VideoTitle(entry.name)
            SmbEntryDetail(entry, viewMode)
        }
        if (entry.isDirectory) {
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(20.dp))
        } else {
            IconButton(
                onClick = onEnqueue,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                    contentDescription = "Add ${entry.name} to queue",
                    tint = p.accent,
                )
            }
        }
    }
}

@Composable
private fun SmbPreviewIcon(
    entry: SmbEntry,
    item: VideoItem?,
    loadThumbnail: suspend (VideoItem) -> ByteArray?,
    iconSize: androidx.compose.ui.unit.Dp,
) {
    val bytes by produceState<ByteArray?>(null, item?.id, item?.dateModifiedEpochMs, item?.sizeBytes) {
        value = if (item == null) null else try {
            loadThumbnail(item)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }
    val bitmap = remember(bytes) {
        bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
    }
    if (bitmap == null) {
        Icon(
            imageVector = if (entry.isDirectory) Icons.Default.Folder else Icons.Default.Movie,
            contentDescription = null,
            tint = if (entry.isDirectory) RcTheme.palette.accent else RcTheme.palette.secondaryAccent,
            modifier = Modifier.size(iconSize),
        )
    } else {
        Image(bitmap, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
private fun SmbEntryDetail(entry: SmbEntry, viewMode: BrowserViewMode) {
    val p = RcTheme.palette
    val detail = when {
        entry.isDirectory -> entry.itemCountHint?.let { "$it items" }
        else -> listOfNotNull(
            BrowserPresentationOrdering.fileType(entry.name).takeIf { it != "Other" },
            entry.sizeBytes.takeIf { it > 0L }?.let { Formatter.formatShortFileSize(LocalContext.current, it) },
        ).joinToString(" · ").takeIf(String::isNotBlank)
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

@Composable
private fun ShareDialog(existing: SmbShareConfig?, dismiss: () -> Unit, connect: (SmbShareConfig) -> Unit) {
    val p = RcTheme.palette
    var name by rememberSaveable(existing?.id) { mutableStateOf(existing?.displayName.orEmpty()) }
    var host by rememberSaveable(existing?.id) { mutableStateOf(existing?.host.orEmpty()) }
    var share by rememberSaveable(existing?.id) { mutableStateOf(existing?.shareName.orEmpty()) }
    var port by rememberSaveable(existing?.id) { mutableStateOf((existing?.port ?: 445).toString()) }
    var username by rememberSaveable(existing?.id) { mutableStateOf(existing?.username.orEmpty()) }
    // Plain remember, as in the TMDb key field: the password must not be written into saved-instance state.
    var password by remember(existing?.id) { mutableStateOf(existing?.password.orEmpty()) }
    var domain by rememberSaveable(existing?.id) { mutableStateOf(existing?.domain.orEmpty()) }
    val valid = name.isNotBlank() && host.isNotBlank() && share.isNotBlank() && (port.toIntOrNull() ?: 0) in 1..65535
    AlertDialog(
        onDismissRequest = dismiss,
        containerColor = p.card,
        title = { Text(if (existing == null) "Add SMB Share" else "Edit SMB Share", color = p.textPrimary) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareField("Display Name", name) { name = it }
                ShareField("Host / IP", host) { host = it }
                ShareField("Share Name", share) { share = it }
                ShareField("Port", port, KeyboardType.Number) { port = it.filter(Char::isDigit).take(5) }
                ShareField("Username (blank for guest)", username) { username = it }
                ShareField("Password (optional)", password, KeyboardType.Password) { password = it }
                ShareField("Domain (optional)", domain) { domain = it }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                modifier = Modifier.heightIn(min = 48.dp),
                onClick = {
                    connect(
                        SmbShareConfig(
                            id = existing?.id ?: UUID.randomUUID().toString(),
                            displayName = name.trim(),
                            host = host.trim(),
                            shareName = share.trim(),
                            port = port.toInt(),
                            username = username.trim(),
                            password = password,
                            domain = domain.trim(),
                        ),
                    )
                },
            ) { Text("Save & Connect", color = if (valid) p.accent else p.textMuted, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(
                onClick = dismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Cancel", color = p.textMuted) }
        },
    )
}

@Composable
private fun ShareField(label: String, value: String, type: KeyboardType = KeyboardType.Text, change: (String) -> Unit) {
    val p = RcTheme.palette
    OutlinedTextField(
        value = value,
        onValueChange = change,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text(label, color = p.textMuted) },
        keyboardOptions = KeyboardOptions(keyboardType = type),
        visualTransformation = if (type == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
        shape = RcTheme.style.innerShape,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = p.textPrimary,
            unfocusedTextColor = p.textPrimary,
            focusedBorderColor = p.accent,
            unfocusedBorderColor = interactiveBorderColor(p),
            cursorColor = p.accent,
        ),
    )
}
