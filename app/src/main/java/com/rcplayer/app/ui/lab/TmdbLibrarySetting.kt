package com.rcplayer.app.ui.lab

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rcplayer.app.core.contracts.RcTheme

@Composable
internal fun TmdbLibrarySetting(
    enabled: Boolean,
    onSaveKey: (String) -> Unit,
    onRemoveKey: () -> Unit,
) {
    val p = RcTheme.palette
    var keyDraft by rememberSaveable { mutableStateOf("") }

    HorizontalDivider(color = p.border.copy(alpha = 0.6f))
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("TMDB Library Artwork", color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(
            "Optional movie and TV artwork and details. Paste your own TMDB API Key (the short one, not the Read Access Token) to enable it. Only cleaned file titles and years are sent to TMDB to find matches.",
            color = p.textMuted,
            fontSize = 12.sp,
        )
        OutlinedTextField(
            value = keyDraft,
            onValueChange = { keyDraft = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(if (enabled) "Replace TMDB API key" else "TMDB API key") },
            placeholder = { Text(if (enabled) "Key saved securely" else "Paste API key") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = p.textPrimary,
                unfocusedTextColor = p.textPrimary,
                focusedBorderColor = p.accent,
                unfocusedBorderColor = p.border,
                cursorColor = p.accent,
            ),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(
                onClick = {
                    onSaveKey(keyDraft.trim())
                    keyDraft = ""
                },
                enabled = keyDraft.isNotBlank(),
                modifier = Modifier.heightIn(min = 44.dp),
            ) {
                Text("Save key")
            }
            if (enabled) {
                TextButton(
                    onClick = {
                        onRemoveKey()
                        keyDraft = ""
                    },
                    modifier = Modifier.heightIn(min = 44.dp),
                ) {
                    Text("Remove key")
                }
            }
        }
        Text(
            "This product uses the TMDB API but is not endorsed or certified by TMDB.",
            color = p.textMuted,
            fontSize = 11.sp,
            modifier = Modifier.widthIn(max = 560.dp),
        )
    }
}
