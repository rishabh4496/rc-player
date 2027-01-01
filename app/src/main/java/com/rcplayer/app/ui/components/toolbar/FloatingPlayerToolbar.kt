package com.rcplayer.app.ui.components.toolbar

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.BoxWithConstraints
import com.rcplayer.app.ui.components.rcOverlaySurface
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalDensity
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

/** A compact player dock with an overflow menu for secondary actions. */
@Composable
fun FloatingPlayerToolbar(
    tools: List<PlayerTool>,
    overflowTools: List<PlayerTool>,
    onToolSelected: (String) -> Unit,
    overflowExpanded: Boolean,
    onOverflowExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    spacing: Dp = 2.dp,
) {
    if (tools.isEmpty()) return
    val palette = RcTheme.palette
    val style = RcTheme.style
    val density = LocalDensity.current.density
    BoxWithConstraints(modifier.rcOverlaySurface(style.cardShape)) {
        // Narrow split-screen: keep every tool at a 48dp touch target and scroll instead.
        val fits = maxWidth >= (48.dp + spacing) * tools.size + 8.dp
        Row(
            Modifier
                .then(if (fits) Modifier.fillMaxWidth() else Modifier.horizontalScroll(rememberScrollState()))
                .selectableGroup()
                .padding(horizontal = 4.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tools.forEach { tool ->
                val color = if (tool.selected) palette.accent else palette.textMuted
                val scale by animateFloatAsState(
                    targetValue = if (tool.selected) 1.045f else 1f,
                    animationSpec = tween(style.transitionDurationMillis),
                    label = "player tool scale",
                )
                val tilt by animateFloatAsState(
                    targetValue = if (tool.selected) style.pressTiltDegrees * -0.35f else 0f,
                    animationSpec = tween(style.transitionDurationMillis),
                    label = "player tool depth tilt",
                )
                Box(if (fits) Modifier.weight(1f) else Modifier.width(56.dp)) {
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                rotationY = tilt
                                cameraDistance = 24f * density
                            }
                            .selectable(tool.selected, role = Role.Button) {
                                if (tool.id == "more" && overflowTools.isNotEmpty()) {
                                    onOverflowExpandedChange(!overflowExpanded)
                                } else {
                                    onToolSelected(tool.id)
                                }
                            }
                            .padding(horizontal = 2.dp, vertical = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        // The text below names the tool; a description here would be read twice.
                        Icon(tool.icon, contentDescription = null, modifier = Modifier.size(19.dp), tint = color)
                        Text(
                            tool.label,
                            color = color,
                            fontSize = 11.sp,
                            fontWeight = if (tool.selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (tool.id == "more" && overflowTools.isNotEmpty()) {
                        DropdownMenu(
                            expanded = overflowExpanded,
                            onDismissRequest = { onOverflowExpandedChange(false) },
                        ) {
                            overflowTools.forEach { overflowTool ->
                                DropdownMenuItem(
                                    text = { Text(overflowTool.label) },
                                    leadingIcon = { Icon(overflowTool.icon, contentDescription = null) },
                                    onClick = {
                                        onOverflowExpandedChange(false)
                                        onToolSelected(overflowTool.id)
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
