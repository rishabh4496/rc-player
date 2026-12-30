package com.rcplayer.app.ui.components.toolbar

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rcplayer.app.core.contracts.RcTheme
import kotlin.math.floor

data class PlayerTool(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val selected: Boolean = false,
)

/** A controlled floating tool strip with an overflow menu when its available width is small. */
@Composable
fun FloatingPlayerToolbar(
    tools: List<PlayerTool>,
    onToolSelected: (String) -> Unit,
    overflowExpanded: Boolean,
    onOverflowExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    toolWidth: Dp = 104.dp,
    spacing: Dp = 4.dp,
) {
    if (tools.isEmpty()) return

    val palette = RcTheme.palette
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = palette.cardElevated.copy(alpha = 0.96f),
        contentColor = palette.textPrimary,
        border = BorderStroke(1.dp, palette.border.copy(alpha = 0.85f)),
    ) {
        BoxWithConstraints(modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
            val itemWidth = toolWidth.coerceAtLeast(48.dp)
            val totalWidth = itemWidth * tools.size + spacing * (tools.size - 1).coerceAtLeast(0)
            val visibleCount = if (totalWidth <= maxWidth) {
                tools.size
            } else {
                val available = (maxWidth - 48.dp - spacing).coerceAtLeast(0.dp)
                floor((available.value + spacing.value) / (itemWidth.value + spacing.value))
                    .toInt()
                    .coerceIn(0, tools.size)
            }
            val visibleTools = tools.take(visibleCount)
            val overflowTools = tools.drop(visibleCount)

            Row(
                modifier = Modifier.selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(spacing),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                visibleTools.forEach { tool ->
                    PlayerToolItem(tool = tool, width = itemWidth, onClick = { onToolSelected(tool.id) })
                }
                if (overflowTools.isNotEmpty()) {
                    Box {
                        IconButton(
                            onClick = { onOverflowExpandedChange(!overflowExpanded) },
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MoreVert,
                                contentDescription = "More player tools",
                                tint = palette.textPrimary,
                            )
                        }
                        DropdownMenu(
                            expanded = overflowExpanded,
                            onDismissRequest = { onOverflowExpandedChange(false) },
                        ) {
                            overflowTools.forEach { tool ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = tool.label,
                                            fontWeight = if (tool.selected) FontWeight.SemiBold else FontWeight.Normal,
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = tool.icon,
                                            contentDescription = null,
                                            tint = if (tool.selected) palette.accent else palette.textMuted,
                                        )
                                    },
                                    onClick = {
                                        onOverflowExpandedChange(false)
                                        onToolSelected(tool.id)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.PlayerToolItem(tool: PlayerTool, width: Dp, onClick: () -> Unit) {
    val palette = RcTheme.palette
    var focused by remember(tool.id) { mutableStateOf(false) }
    val background by animateColorAsState(
        targetValue = if (tool.selected) palette.accent.copy(alpha = 0.18f) else Color.Transparent,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "player tool selection color",
    )
    val scale by animateFloatAsState(
        targetValue = if (tool.selected) 1.035f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "player tool selection scale",
    )
    val contentColor = if (tool.selected) palette.accent else palette.textMuted

    Surface(
        modifier = Modifier
            .width(width)
            .heightIn(min = 48.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .selectable(selected = tool.selected, role = Role.Tab, onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = background,
        contentColor = contentColor,
        border = if (focused) BorderStroke(2.dp, palette.accent)
        else if (tool.selected) BorderStroke(1.dp, palette.accent.copy(alpha = 0.55f)) else null,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = tool.icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = contentColor,
            )
            Text(
                text = tool.label,
                modifier = Modifier.weight(1f),
                color = contentColor,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (tool.selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
