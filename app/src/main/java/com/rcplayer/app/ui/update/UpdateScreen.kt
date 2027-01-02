package com.rcplayer.app.ui.update

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.model.AppVersion
import com.rcplayer.app.core.model.ReleaseNotes
import com.rcplayer.app.core.model.UpdatePhase
import com.rcplayer.app.core.model.UpdateState
import com.rcplayer.app.platform.unknownSourcesIntent
import com.rcplayer.app.ui.components.RcButton
import com.rcplayer.app.ui.components.RcOutlinedButton
import com.rcplayer.app.ui.components.RcScreenHeader
import com.rcplayer.app.ui.components.rcSurface
import java.util.Locale

private val MAX_TEXT_WIDTH = 760.dp

private fun megabytes(bytes: Long) = String.format(Locale.getDefault(), "%.1f MB", bytes / 1_048_576.0)

@Composable
fun UpdateScreen(
    state: UpdateState,
    onBack: () -> Unit,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstall: () -> Unit,
    onAutoCheckChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = RcTheme.palette
    // Versions the user has opened or closed by hand; newer and installed ones start open.
    var toggled by rememberSaveable { mutableStateOf("") }
    BackHandler(onBack = onBack)

    Column(modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        RcScreenHeader(
            title = "Updates",
            leading = {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = p.textPrimary)
                }
            },
        ) {
            IconButton(
                onClick = onCheck,
                enabled = state.phase != UpdatePhase.CHECKING,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Check for updates", tint = p.textPrimary)
            }
        }
        LazyColumn(
            modifier = Modifier.widthIn(max = MAX_TEXT_WIDTH).fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "status") {
                StatusCard(state, onCheck, onDownload, onCancelDownload, onInstall)
            }
            item(key = "auto") {
                Row(
                    Modifier.fillMaxWidth().rcSurface().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Check automatically", color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text("Asks GitHub when the app opens.", color = p.textMuted, fontSize = 12.sp)
                    }
                    Switch(checked = state.autoCheck, onCheckedChange = onAutoCheckChange)
                }
            }
            item(key = "history_title") {
                Text(
                    "Version history",
                    Modifier.padding(top = 8.dp).semantics { heading() },
                    color = p.textPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            items(state.history, key = { it.version.toString() }) { notes ->
                val id = "|${notes.version}|"
                val startsOpen = notes.version >= state.installed
                val open = startsOpen != (id in toggled)
                VersionCard(
                    notes = notes,
                    installed = state.installed,
                    open = open,
                    onToggle = { toggled = if (id in toggled) toggled.replace(id, "") else toggled + id },
                )
            }
        }
    }
}

@Composable
private fun StatusCard(
    state: UpdateState,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstall: () -> Unit,
) {
    val p = RcTheme.palette
    val context = LocalContext.current
    val release = state.release
    Column(
        Modifier.fillMaxWidth().rcSurface(highlighted = release != null).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            when {
                state.phase == UpdatePhase.CHECKING -> "Checking for updates…"
                release != null -> "Version ${release.version} is available"
                state.phase == UpdatePhase.UP_TO_DATE -> "You have the latest version"
                else -> "RC Player ${state.installed}"
            },
            color = p.textPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            if (release != null) {
                "You have ${state.installed} · ${release.notes.date} · ${megabytes(release.sizeBytes)}"
            } else {
                "Installed version ${state.installed}"
            },
            color = p.textMuted,
            fontSize = 13.sp,
        )
        state.error?.let { Text(it, color = p.error, fontSize = 13.sp) }

        if (release == null) {
            RcOutlinedButton(onClick = onCheck, enabled = state.phase != UpdatePhase.CHECKING) {
                Text("Check for updates")
            }
            return@Column
        }
        when (state.phase) {
            UpdatePhase.DOWNLOADING -> {
                val fraction = if (release.sizeBytes > 0) {
                    (state.downloadedBytes.toFloat() / release.sizeBytes).coerceIn(0f, 1f)
                } else {
                    0f
                }
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), color = p.accent)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Downloading ${(fraction * 100).toInt()}% · " +
                            "${megabytes(state.downloadedBytes)} of ${megabytes(release.sizeBytes)}",
                        Modifier.weight(1f),
                        color = p.textMuted,
                        fontSize = 12.sp,
                    )
                    TextButton(onClick = onCancelDownload) { Text("Cancel", color = p.accent) }
                }
            }
            UpdatePhase.NEEDS_PERMISSION -> {
                Text(
                    "Android needs your permission once: turn on \"Allow from this source\" for RC Player, " +
                        "then come back. Installation continues on its own.",
                    color = p.textPrimary,
                    fontSize = 13.sp,
                )
                RcButton(onClick = { runCatching { context.startActivity(unknownSourcesIntent(context)) } }) {
                    Text("Allow installing")
                }
            }
            UpdatePhase.INSTALLING -> {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = p.accent)
                Text(
                    "Installing… The app closes and opens again. If it does not open, tap the " +
                        "\"updated\" notification or the app icon.",
                    color = p.textMuted,
                    fontSize = 12.sp,
                )
                TextButton(onClick = onInstall) { Text("Show the install prompt again", color = p.accent) }
            }
            UpdatePhase.READY_TO_INSTALL -> RcButton(onClick = onInstall) { Text("Install ${release.version}") }
            else -> RcButton(onClick = onDownload, enabled = state.phase != UpdatePhase.CHECKING) {
                Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Download and install")
            }
        }
    }
}

@Composable
private fun VersionCard(notes: ReleaseNotes, installed: AppVersion, open: Boolean, onToggle: () -> Unit) {
    val p = RcTheme.palette
    Column(
        Modifier
            .fillMaxWidth()
            .rcSurface(
                highlighted = notes.version == installed,
                interaction = Modifier.clickable(
                    onClickLabel = if (open) "Hide the notes" else "Show the notes",
                    role = Role.Button,
                    onClick = onToggle,
                ),
            )
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // The date sits under the version so neither is squeezed off the row at large font sizes.
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Version ${notes.version}", Modifier.weight(1f, fill = false), color = p.textPrimary,
                        fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    when {
                        notes.version > installed ->
                            Text("NEW", color = p.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        notes.version == installed ->
                            Text("INSTALLED", color = p.success, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Text(notes.date, color = p.textMuted, fontSize = 12.sp)
            }
            Icon(
                if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = p.textMuted,
                modifier = Modifier.size(20.dp),
            )
        }
        if (open) NoteSections(notes)
    }
}

@Composable
private fun NoteSections(notes: ReleaseNotes) {
    val p = RcTheme.palette
    notes.sections.forEach { section ->
        Text(section.title, color = p.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        section.points.forEach { point ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("•", color = p.textMuted, fontSize = 13.sp)
                Text(point, color = p.textPrimary, fontSize = 13.sp, lineHeight = 19.sp)
            }
        }
    }
}

/** The pop-up shown once for a newly found version, with everything it changes. */
@Composable
fun UpdateAnnouncement(state: UpdateState, onUpdate: () -> Unit, onLater: () -> Unit) {
    val p = RcTheme.palette
    val release = state.release ?: return
    // Someone who skipped versions gets the notes for each of them.
    val missed = state.history.filter { it.version > state.installed && it.version <= release.version }
        .ifEmpty { listOf(release.notes) }
    AlertDialog(
        onDismissRequest = onLater,
        containerColor = p.cardElevated,
        title = { Text("Version ${release.version} is available", color = p.textPrimary) },
        text = {
            Column(
                Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("You have ${state.installed}.", color = p.textMuted, fontSize = 13.sp)
                missed.forEach { notes ->
                    if (missed.size > 1) {
                        Text("Version ${notes.version}", color = p.textPrimary, fontWeight = FontWeight.Bold)
                    }
                    NoteSections(notes)
                }
            }
        },
        confirmButton = { RcButton(onClick = onUpdate) { Text("Update now") } },
        dismissButton = { TextButton(onClick = onLater) { Text("Later", color = p.textMuted) } },
    )
}

/** A slim reminder that stays on the Library tab while an update is waiting. */
@Composable
fun UpdateBanner(version: AppVersion, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = RcTheme.palette
    Row(
        modifier
            .fillMaxWidth()
            .rcSurface(highlighted = true, interaction = Modifier.clickable(role = Role.Button, onClick = onClick))
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = p.accent)
        Text("Version $version is available", Modifier.weight(1f), color = p.textPrimary, fontSize = 13.sp)
        Text("Update", color = p.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}
