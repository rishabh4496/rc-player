package com.rcplayer.app.ui.components.toolbar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rcplayer.app.core.contracts.RcTheme

data class PlayerTool(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val selected: Boolean = false,
)

/** A compact, horizontally scrollable dock with a full 48 dp hit target per action. */
@Composable
fun FloatingPlayerToolbar(
    tools: List<PlayerTool>,
    onToolSelected: (String) -> Unit,
    overflowExpanded: Boolean,
    onOverflowExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    toolWidth: Dp = 64.dp,
    spacing: Dp = 2.dp,
) {
    if (tools.isEmpty()) return
    val palette = RcTheme.palette
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        color = Color(0xFF0D0F14).copy(alpha = .94f),
        contentColor = palette.textPrimary,
        border = BorderStroke(1.dp, palette.border.copy(alpha = .72f)),
    ) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .selectableGroup().padding(horizontal = 4.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tools.forEach { tool ->
                val color = if (tool.selected) palette.accent else palette.textMuted
                Column(
                    Modifier.widthInAtLeast(toolWidth).heightIn(min = 48.dp)
                        .selectable(tool.selected, role = Role.Button) { onToolSelected(tool.id) }
                        .padding(horizontal = 4.dp, vertical = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(tool.icon, contentDescription = tool.label, modifier = Modifier.size(20.dp), tint = color)
                    Text(
                        tool.label,
                        color = color,
                        fontSize = 9.sp,
                        fontWeight = if (tool.selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun Modifier.widthInAtLeast(width: Dp): Modifier =
    this.then(Modifier.size(width = width, height = 48.dp))
