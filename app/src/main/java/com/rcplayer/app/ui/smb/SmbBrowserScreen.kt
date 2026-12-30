package com.rcplayer.app.ui.smb

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.model.SmbShareConfig
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.rcplayer.app.ui.library.*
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
    var dialogOpen by rememberSaveable { mutableStateOf(false) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    val active = state.activeShare
    val inFolder = state.currentPath.isNotEmpty()
    val back = { if (inFolder) viewModel.navigateUp() else onBack?.invoke() ?: Unit }
    BackHandler(enabled = inFolder || onBack != null, onBack = back)
    MediaGrid(modifier) {
        fullRow {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (inFolder || onBack != null) IconButton(onClick = back) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = p.textPrimary)
                }
                Text("SMB Shares", Modifier.weight(1f), color = p.textPrimary,
                    fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("QUEUE · ${state.queueCount}", Modifier.background(p.cardElevated, RoundedCornerShape(50))
                    .padding(horizontal = 12.dp, vertical = 6.dp), color = p.accent,
                    fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        fullRow {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { editId = null; dialogOpen = true }) {
                    Text("+ Add SMB Share", color = p.accent)
                }
                state.savedShares.forEach { share ->
                    val selected = active?.id == share.id
                    OutlinedButton(onClick = { viewModel.selectShare(share) },
                        border = BorderStroke(1.dp, if (selected) p.accent else p.border)) {
                        Text(share.displayName, color = if (selected) p.accent else p.textPrimary)
                    }
                }
            }
        }
        if (active != null) {
            fullRow {
                MediaCard(highlighted = state.isConnected) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            VideoTitle("${active.host} / ${active.shareName}")
                            val status = when {
                                state.isConnected -> "● Connected"
                                state.isLoading -> "Connecting…"
                                else -> "Disconnected"
                            }
                            Text(status, color = if (state.isConnected) p.success else p.textMuted, fontSize = 12.sp)
                        }
                        IconButton(onClick = { editId = active.id; dialogOpen = true }) {
                            Icon(Icons.Default.Edit, "Edit share", tint = p.accent)
                        }
                        IconButton(onClick = { viewModel.deleteShare(active.id) }) {
                            Icon(Icons.Default.Delete, "Remove saved share", tint = p.textMuted)
                        }
                    }
                }
            }
            fullRow {
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    state.breadcrumbs.forEachIndexed { index, name ->
                        if (index > 0) Text("/", color = p.textMuted)
                        TextButton(onClick = { viewModel.navigateToBreadcrumb(index) }) {
                            Text(name, color = if (index == state.breadcrumbs.lastIndex) p.textPrimary else p.accent)
                        }
                    }
                }
            }
            fullRow { MediaFilter(state.searchQuery, "Filter folders or videos", viewModel::updateSearchQuery) }
        }
        if (state.isLoading) fullRow { LinearProgressIndicator(Modifier.fillMaxWidth(), color = p.accent, trackColor = p.border) }
        state.errorMessage?.let { message ->
            fullRow {
                MediaCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(message, Modifier.weight(1f), color = p.error)
                        TextButton(onClick = viewModel::retry) { Text("Retry", color = p.accent) }
                    }
                }
            }
        }
        if (active != null && state.entries.isEmpty() && !state.isLoading && state.errorMessage == null) {
            fullRow {
                MediaCard {
                    Text(
                        if (state.searchQuery.isNotBlank()) "No matching items" else "Empty folder",
                        color = p.textMuted,
                        fontSize = 13.sp,
                    )
                }
            }
        }
        items(state.entries, key = { it.fullPath }) { entry ->
            val action = if (entry.isDirectory) Modifier.clickable { viewModel.openFolder(entry) } else Modifier
            MediaCard(action) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (entry.isDirectory) Icons.Default.Folder else Icons.Default.Movie,
                        null, tint = if (entry.isDirectory) p.accent else p.secondaryAccent)
                    Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                        VideoTitle(entry.name)
                        val detail = if (entry.isDirectory) entry.itemCountHint?.let { "$it items" }
                            else Formatter.formatShortFileSize(LocalContext.current, entry.sizeBytes)
                        if (detail != null) Text(detail, color = p.textMuted, fontSize = 12.sp)
                    }
                    if (entry.isDirectory) Text("›", color = p.textMuted, fontSize = 22.sp)
                    else PlaybackActions({
                        viewModel.playFile(entry)
                        onOpenPlayer()
                    }, { viewModel.enqueueFile(entry) })
                }
            }
        }
    }
    if (dialogOpen) ShareDialog(active?.takeIf { it.id == editId }, { dialogOpen = false }) {
        viewModel.saveAndConnectShare(it)
        dialogOpen = false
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
        containerColor = p.card,
        title = { Text(if (existing == null) "Add SMB Share" else "Edit SMB Share", color = p.textPrimary) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareField("Display Name", name) { name = it }
                ShareField("Host/IP", host) { host = it }
                ShareField("Share Name", share) { share = it }
                ShareField("Port", port, KeyboardType.Number) { port = it.filter(Char::isDigit).take(5) }
                ShareField("Username (blank for guest)", username) { username = it }
                ShareField("Password (optional)", password, KeyboardType.Password) { password = it }
                ShareField("Domain (optional)", domain) { domain = it }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                connect(SmbShareConfig(
                    id = existing?.id ?: UUID.randomUUID().toString(),
                    displayName = name.trim(),
                    host = host.trim(),
                    shareName = share.trim(),
                    port = port.toInt(),
                    username = username.trim(),
                    password = password,
                    domain = domain.trim(),
                ))
            }) { Text("Save & Connect", color = if (valid) p.accent else p.textMuted) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel", color = p.textMuted) } },
    )
}

@Composable
private fun ShareField(label: String, value: String, type: KeyboardType = KeyboardType.Text, change: (String) -> Unit) {
    val p = RcTheme.palette
    OutlinedTextField(
        value, change, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(label, color = p.textMuted) },
        keyboardOptions = KeyboardOptions(keyboardType = type),
        visualTransformation = if (type == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = p.textPrimary, unfocusedTextColor = p.textPrimary,
            focusedBorderColor = p.accent, unfocusedBorderColor = p.border, cursorColor = p.accent,
        ),
    )
}
