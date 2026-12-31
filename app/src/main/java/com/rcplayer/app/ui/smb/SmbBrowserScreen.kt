package com.rcplayer.app.ui.smb

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.rcplayer.app.core.model.SmbEntry
import com.rcplayer.app.core.model.SmbShareConfig
import com.rcplayer.app.ui.adaptive.rememberDeviceLayoutProfile
import com.rcplayer.app.ui.library.MediaCard
import com.rcplayer.app.ui.library.MediaFilter
import com.rcplayer.app.ui.library.VideoTitle
import java.util.UUID

private val SmbOledSurface = Color(0xFF0D0F14)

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
    val active = state.activeShare
    val inFolder = state.currentPath.isNotEmpty()
    val back = { if (inFolder) viewModel.navigateUp() else onBack?.invoke() ?: Unit }
    BackHandler(enabled = inFolder || onBack != null, onBack = back)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(p.canvasStart, p.canvasEnd))),
    ) {
        // Unified OLED Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 54.dp)
                .padding(start = if (inFolder || onBack != null) 4.dp else pad, end = pad, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (inFolder || onBack != null) {
                IconButton(onClick = back, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = p.textPrimary)
                }
            }
            Text(
                text = "SMB Shares",
                modifier = Modifier.weight(1f),
                color = p.textPrimary,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (state.queueCount > 0) {
                Text(
                    text = "Q · ${state.queueCount}",
                    color = p.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                    modifier = Modifier
                        .clip(CircleShape)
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
                val fill = if (selected) p.accent.copy(alpha = 0.14f)
                else if (s.forceTrueBlackCanvas) SmbOledSurface else p.card
                Row(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .background(fill)
                        .border(
                            0.75.dp,
                            if (selected) p.accent.copy(alpha = 0.65f) else p.border.copy(alpha = 0.7f),
                            CircleShape,
                        )
                        .clickable { viewModel.selectShare(share) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (selected && state.isConnected) {
                        Box(Modifier.size(7.dp).background(p.success, CircleShape))
                    }
                    Text(
                        text = share.displayName,
                        color = if (selected) p.accent else p.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
            if (state.savedShares.isEmpty()) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .background(p.accent.copy(alpha = 0.14f))
                        .border(0.75.dp, p.accent.copy(alpha = 0.5f), CircleShape)
                        .clickable {
                            editId = null
                            dialogOpen = true
                        }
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
                            onClick = { viewModel.deleteShare(active.id) },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Remove saved share", tint = p.textMuted)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = pad, vertical = 2.dp),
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
                            .clip(RoundedCornerShape(8.dp))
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
                            onClick = viewModel::retry,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("Retry", color = p.accent, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val useGrid = maxWidth >= 600.dp
            if (active != null && state.entries.isEmpty() && !state.isLoading && state.errorMessage == null) {
                Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.TopCenter) {
                    MediaCard(Modifier.fillMaxWidth()) {
                        Text(
                            text = if (state.searchQuery.isNotBlank()) "No matching items" else "Empty folder",
                            color = p.textMuted,
                            fontSize = 13.sp,
                        )
                    }
                }
            } else if (useGrid) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(layout.gridColumns.coerceAtLeast(2)),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = pad, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.entries, key = { it.fullPath }) { entry ->
                        SmbEntryCard(
                            entry = entry,
                            onOpenFolder = { viewModel.openFolder(entry) },
                            onPlay = {
                                viewModel.playFile(entry)
                                onOpenPlayer()
                            },
                            onEnqueue = { viewModel.enqueueFile(entry) },
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = pad, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.entries, key = { it.fullPath }) { entry ->
                        SmbEntryCard(
                            entry = entry,
                            onOpenFolder = { viewModel.openFolder(entry) },
                            onPlay = {
                                viewModel.playFile(entry)
                                onOpenPlayer()
                            },
                            onEnqueue = { viewModel.enqueueFile(entry) },
                        )
                    }
                }
            }
        }
    }

    if (dialogOpen) {
        ShareDialog(active?.takeIf { it.id == editId }, { dialogOpen = false }) {
            viewModel.saveAndConnectShare(it)
            dialogOpen = false
        }
    }
}

@Composable
private fun SmbEntryCard(
    entry: SmbEntry,
    onOpenFolder: () -> Unit,
    onPlay: () -> Unit,
    onEnqueue: () -> Unit,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val shape = RoundedCornerShape(s.cardCornerRadius)
    val fill = if (s.forceTrueBlackCanvas) SmbOledSurface else p.card
    val detail = if (entry.isDirectory) {
        entry.itemCountHint?.let { "$it items" }
    } else {
        Formatter.formatShortFileSize(LocalContext.current, entry.sizeBytes)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .clip(shape)
            .background(fill.copy(alpha = s.cardAlpha))
            .border(0.75.dp, p.border.copy(alpha = 0.65f), shape)
            .clickable(onClick = if (entry.isDirectory) onOpenFolder else onPlay)
            .padding(start = 12.dp, end = if (entry.isDirectory) 12.dp else 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background((if (entry.isDirectory) p.accent else p.secondaryAccent).copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (entry.isDirectory) Icons.Default.Folder else Icons.Default.Movie,
                contentDescription = null,
                tint = if (entry.isDirectory) p.accent else p.secondaryAccent,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            VideoTitle(entry.name)
            if (detail != null) {
                Text(
                    text = detail,
                    color = p.textMuted,
                    fontSize = 12.sp,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                )
            }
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
private fun ShareDialog(existing: SmbShareConfig?, dismiss: () -> Unit, connect: (SmbShareConfig) -> Unit) {
    val p = RcTheme.palette
    var name by rememberSaveable(existing?.id) { mutableStateOf(existing?.displayName.orEmpty()) }
    var host by rememberSaveable(existing?.id) { mutableStateOf(existing?.host.orEmpty()) }
    var share by rememberSaveable(existing?.id) { mutableStateOf(existing?.shareName.orEmpty()) }
    var port by rememberSaveable(existing?.id) { mutableStateOf((existing?.port ?: 445).toString()) }
    var username by rememberSaveable(existing?.id) { mutableStateOf(existing?.username.orEmpty()) }
    var password by rememberSaveable(existing?.id) { mutableStateOf(existing?.password.orEmpty()) }
    var domain by rememberSaveable(existing?.id) { mutableStateOf(existing?.domain.orEmpty()) }
    val valid = name.isNotBlank() && host.isNotBlank() && share.isNotBlank() && (port.toIntOrNull() ?: 0) in 1..65535
    AlertDialog(
        onDismissRequest = dismiss,
        containerColor = if (RcTheme.style.forceTrueBlackCanvas) SmbOledSurface else p.card,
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
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = p.textPrimary,
            unfocusedTextColor = p.textPrimary,
            focusedBorderColor = p.accent,
            unfocusedBorderColor = p.border.copy(alpha = 0.7f),
            cursorColor = p.accent,
        ),
    )
}
