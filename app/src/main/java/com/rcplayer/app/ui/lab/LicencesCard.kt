package com.rcplayer.app.ui.lab

import android.content.res.AssetManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rcplayer.app.ui.components.rcOverlaySurface
import com.rcplayer.app.ui.components.rcSurface
import com.rcplayer.app.core.contracts.RcTheme

private const val NOTICES = "THIRD_PARTY_NOTICES.txt"

/** Asset path to title: the notices first, then the full licence texts. */
private fun licenceDocuments(assets: AssetManager): List<Pair<String, String>> =
    listOf(NOTICES to "Notices") +
        assets.list("licenses").orEmpty().sorted().map { "licenses/$it" to it.removeSuffix(".txt").replace('-', ' ') }

/** "Open source licences" entry in Settings, with a reader for the bundled texts. */
@Composable
internal fun LicencesCard(openState: MutableState<Boolean>, documentState: MutableState<String?>) {
    val p = RcTheme.palette
    val assets = LocalContext.current.assets
    var open by openState
    var document by documentState

    Column(
        Modifier
            .fillMaxWidth()
            .rcSurface(interaction = Modifier.clickable(onClickLabel = "Read the licences") { open = true })
            .padding(16.dp),
    ) {
        Text("Open source licences", color = p.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Text("RC Player is GPL-3.0. See everything it is built with.", color = p.textMuted, fontSize = 12.sp)
    }

    if (!open) return
    val close = {
        if (document != null) document = null else open = false
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .padding(horizontal = 16.dp)
                .rcOverlaySurface(RcTheme.style.corner(22.dp), backing = 0.97f)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val documents = remember { licenceDocuments(assets) }
            val shown = document
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    documents.firstOrNull { it.first == shown }?.second ?: "Open source licences",
                    Modifier.weight(1f),
                    p.textPrimary,
                    fontWeight = FontWeight.Bold,
                )
                TextButton(onClick = close) { Text(if (shown != null) "Back" else "Close") }
            }
            if (shown == null) {
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(documents, key = { it.first }) { (path, title) ->
                        Text(
                            title,
                            Modifier.fillMaxWidth().clickable { document = path }.heightIn(min = 48.dp).padding(vertical = 14.dp),
                            p.textPrimary,
                        )
                    }
                }
            } else {
                // Split into paragraphs so long licences scroll without one huge text layout.
                val paragraphs = remember(shown) {
                    runCatching {
                        assets.open(shown).bufferedReader().use { it.readText() }.replace("\r\n", "\n").split("\n\n")
                    }.getOrElse { listOf("Unable to load licence text.") }
                }
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(paragraphs) { Text(it, color = p.textMuted, fontSize = 12.sp, lineHeight = 17.sp) }
                }
            }
        }
    }
}
