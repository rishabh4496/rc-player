package com.rcplayer.app.ui.lab

import androidx.compose.foundation.background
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.ui.theme.interactiveBorderColor

@Composable
internal fun TmdbLibrarySetting(
    enabled: Boolean,
    onSaveKey: (String) -> Unit,
    onRemoveKey: () -> Unit,
) {
    val p = RcTheme.palette
    // Plain remember: the draft is an API secret and must not be written into saved-instance state.
    var keyDraft by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "TMDB Library Artwork",
                modifier = Modifier.weight(1f),
                color = p.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
            val badgeColor = if (enabled) p.accent else p.textMuted
            Text(
                text = if (enabled) "ENABLED" else "OFF",
                modifier = Modifier
                    .clip(RcTheme.style.innerShape)
                    .background(badgeColor.copy(alpha = 0.14f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                color = badgeColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
        }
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
                unfocusedBorderColor = interactiveBorderColor(p),
                focusedLabelColor = p.accent,
                unfocusedLabelColor = p.textMuted,
                focusedPlaceholderColor = p.textMuted,
                unfocusedPlaceholderColor = p.textMuted,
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
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Save key")
            }
            if (enabled) {
                TextButton(
                    onClick = {
                        onRemoveKey()
                        keyDraft = ""
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Remove key")
                }
            }
        }
        Text(
            TmdbAttribution.NOTICE,
            color = p.textMuted,
            fontSize = 11.sp,
            modifier = Modifier.widthIn(max = 560.dp),
        )
    }
    HorizontalDivider(color = p.border.copy(alpha = 0.6f))
}
