package com.rcplayer.app.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rcplayer.app.core.contracts.RcTheme

@Composable
internal fun KeyboardHelpDialog(onDismiss: () -> Unit) {
    val p = RcTheme.palette
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.onPreviewKeyEvent { event ->
            // The same keys that close a panel close this: its focused button would eat Escape.
            val closes = event.key == Key.Escape || event.key == Key.Backspace
            if (closes && event.type == KeyEventType.KeyUp) onDismiss()
            closes
        },
        title = { Text("Keyboard controls") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                KeyboardHelp.forEach { (keys, action) ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(keys, Modifier.weight(1f), color = p.accent, fontWeight = FontWeight.SemiBold)
                        Text(action, Modifier.weight(1f))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
