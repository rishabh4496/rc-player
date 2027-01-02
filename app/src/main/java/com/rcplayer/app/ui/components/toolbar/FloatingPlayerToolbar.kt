package com.rcplayer.app.ui.components.toolbar

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.platform.LocalDensity
import com.rcplayer.app.ui.components.chromeSp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
    /** Listed in a menu on long press; picking one reports its id like any tool. */
    val choices: List<PlayerTool> = emptyList(),
)

/** A floating smoked-glass spatial player dock for primary playback tools. */
@Composable
fun FloatingPlayerToolbar(
    tools: List<PlayerTool>,
    onToolSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    overflowTools: List<PlayerTool> = emptyList(),
    overflowExpanded: Boolean = false,
    onOverflowExpandedChange: (Boolean) -> Unit = {},
    spacing: Dp = 4.dp,
    onChoicesOpenChange: (Boolean) -> Unit = {},
) {
    if (tools.isEmpty()) return
    val palette = RcTheme.palette
    val style = RcTheme.style
    val pillShape = style.corner(24.dp)
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        BoxWithConstraints(
            Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .rcOverlaySurface(pillShape, backing = 0.72f),
        ) {
            // Narrow portrait or split-screen: keep every tool at a 48dp touch target and scroll horizontally.
            val fits = maxWidth >= (52.dp + spacing) * tools.size + 12.dp
            Row(
                Modifier
                    .then(if (fits) Modifier.fillMaxWidth() else Modifier.horizontalScroll(rememberScrollState()))
                    .selectableGroup()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(spacing),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tools.forEach { tool ->
                    val color = if (tool.selected) palette.accent else Color.White.copy(alpha = 0.78f)
                    val scale by animateFloatAsState(
                        targetValue = if (tool.selected) 1.05f else 1f,
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
                        label = "player tool scale",
                    )
                    val itemShape = style.corner(18.dp)
                    var choicesOpen by remember { mutableStateOf(false) }
                    fun showChoices(open: Boolean) {
                        choicesOpen = open
                        onChoicesOpenChange(open)
                    }
                    val press = if (tool.choices.isEmpty()) {
                        Modifier.selectable(tool.selected, role = Role.Button) {
                            if (tool.id == "more" && overflowTools.isNotEmpty()) {
                                onOverflowExpandedChange(!overflowExpanded)
                            } else {
                                onToolSelected(tool.id)
                            }
                        }
                    } else {
                        Modifier.combinedClickable(
                            role = Role.Button,
                            onLongClickLabel = "All choices",
                            onLongClick = { showChoices(true) },
                            onClick = { onToolSelected(tool.id) },
                        ).semantics { selected = tool.selected }
                    }
                    Box(if (fits) Modifier.weight(1f) else Modifier.width(60.dp)) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(itemShape)
                                .background(
                                    if (tool.selected) palette.accent.copy(alpha = 0.14f) else Color.Transparent,
                                    itemShape,
                                )
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                }
                                .then(press)
                                .padding(horizontal = 1.dp, vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            // The text below names the tool; a description here would be read twice.
                            Icon(tool.icon, contentDescription = null, modifier = Modifier.size(19.dp), tint = color)
                            // Six tools share a phone's width, so a long label steps down instead of truncating.
                            BasicText(
                                tool.label,
                                style = LocalTextStyle.current.copy(
                                    color = color,
                                    fontWeight = if (tool.selected) FontWeight.SemiBold else FontWeight.Medium,
                                    textAlign = TextAlign.Center,
                                    lineHeight = chromeSp(14f),
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                autoSize = TextAutoSize.StepBased(
                                    // The floor ignores the font scale, or "Compare" could not shrink to fit.
                                    minFontSize = with(LocalDensity.current) { 8.dp.toSp() },
                                    maxFontSize = chromeSp(11f),
                                    stepSize = 0.5.sp,
                                ),
                            )
                            Spacer(Modifier.height(2.dp))
                            Box(
                                Modifier
                                    .size(width = 12.dp, height = 2.dp)
                                    .clip(CircleShape)
                                    .background(if (tool.selected) palette.accent else Color.Transparent),
                            )
                        }
                        if (tool.choices.isNotEmpty()) {
                            DropdownMenu(
                                expanded = choicesOpen,
                                onDismissRequest = { showChoices(false) },
                                containerColor = palette.cardElevated,
                            ) {
                                tool.choices.forEach { choice ->
                                    DropdownMenuItem(
                                        text = { Text(choice.label, color = if (choice.selected) palette.accent else Color.Unspecified) },
                                        onClick = {
                                            showChoices(false)
                                            onToolSelected(choice.id)
                                        },
                                    )
                                }
                            }
                        }
                        if (tool.id == "more" && overflowTools.isNotEmpty()) {
                            DropdownMenu(
                                expanded = overflowExpanded,
                                onDismissRequest = { onOverflowExpandedChange(false) },
                                containerColor = palette.cardElevated,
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
}
