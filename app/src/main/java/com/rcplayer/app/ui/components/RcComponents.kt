package com.rcplayer.app.ui.components

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rcplayer.app.core.contracts.RcNavStyle
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.ui.theme.RcSpacing
import java.util.Locale

enum class RcDestination(
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
) {
    LIBRARY("Library", Icons.Outlined.VideoLibrary, Icons.Rounded.VideoLibrary),
    NETWORK("Network", Icons.Outlined.Lan, Icons.Rounded.Lan),
    FAVORITES("Favorites", Icons.Outlined.StarOutline, Icons.Rounded.Star),
    LAB("Lab", Icons.Outlined.Tune, Icons.Rounded.Tune),
}

/** Bottom navigation. Each UI style lays it out differently, not just in different colours. */
@Composable
fun RcBottomNavBar(
    selected: RcDestination,
    onSelect: (RcDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val items: @Composable RowScope.() -> Unit = {
        RcDestination.entries.forEach { item ->
            val width = when {
                s.nav != RcNavStyle.FLOATING_CAPSULE -> Modifier.weight(1f)
                // The labelled capsule is measured last, so it shrinks before a neighbour is pushed off screen.
                selected == item -> Modifier.weight(1f, fill = false)
                else -> Modifier
            }
            RcNavItem(item, selected == item, onSelect, width)
        }
    }
    @Composable
    fun Tabs(rowModifier: Modifier, spacing: Dp = 4.dp) {
        Row(
            modifier = rowModifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalAlignment = Alignment.CenterVertically,
            content = items,
        )
    }
    val full = modifier.fillMaxWidth()
    when (s.nav) {
        RcNavStyle.FLOATING_DOCK -> Box(full.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Tabs(Modifier.fillMaxWidth().rcSurface(s.corner(28.dp)).heightIn(min = 60.dp).padding(horizontal = 8.dp, vertical = 4.dp))
        }

        RcNavStyle.FLOATING_CAPSULE -> Box(
            full.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Tabs(Modifier.rcSurface(s.corner(34.dp)).padding(6.dp), 6.dp)
        }

        RcNavStyle.PILL_INDICATOR -> Box(full.background(p.cardElevated)) {
            Tabs(Modifier.fillMaxWidth().navigationBarsPadding().heightIn(min = 76.dp))
        }

        RcNavStyle.TEXT_TABS, RcNavStyle.TOP_TABS -> Box(full.background(p.canvasEnd)) {
            Tabs(Modifier.fillMaxWidth().navigationBarsPadding().heightIn(min = 58.dp).padding(horizontal = 8.dp))
        }

        RcNavStyle.SOFT_DOCK -> Box(full.navigationBarsPadding().padding(start = 10.dp, end = 10.dp, bottom = 6.dp, top = 4.dp)) {
            Tabs(Modifier.fillMaxWidth().rcSurface(s.corner(26.dp)).heightIn(min = 66.dp))
        }

        RcNavStyle.TAB_BAR -> Column(full.background(p.card.copy(alpha = 0.96f))) {
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(p.border))
            Tabs(Modifier.fillMaxWidth().navigationBarsPadding().heightIn(min = 52.dp))
        }

        RcNavStyle.ICON_ONLY -> Column(full.background(Color.Black)) {
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(p.border))
            Tabs(Modifier.fillMaxWidth().navigationBarsPadding().heightIn(min = 52.dp))
        }

        RcNavStyle.HUD_SEGMENTS -> Box(full.background(Color.Black).navigationBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp)) {
            Tabs(Modifier.fillMaxWidth())
        }

        RcNavStyle.NEU_DOCK -> Box(full.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Tabs(Modifier.fillMaxWidth().rcSurface(s.corner(30.dp)).padding(8.dp), 8.dp)
        }
    }
}

/** Navigation for wide screens: the same style language, stacked vertically. */
@Composable
fun RcNavRail(
    selected: RcDestination,
    onSelect: (RcDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val floating = s.nav in setOf(RcNavStyle.FLOATING_DOCK, RcNavStyle.FLOATING_CAPSULE, RcNavStyle.NEU_DOCK, RcNavStyle.SOFT_DOCK)
    val width = when (s.nav) {
        RcNavStyle.HUD_SEGMENTS -> 96.dp
        RcNavStyle.TEXT_TABS -> 88.dp
        else -> 76.dp
    }
    val chrome = when (s.nav) {
        RcNavStyle.PILL_INDICATOR -> p.cardElevated
        RcNavStyle.TAB_BAR -> p.card
        else -> Color.Transparent
    }
    Box(
        modifier
            .fillMaxHeight()
            .background(chrome)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
            .then(if (floating) Modifier.padding(start = 8.dp, top = 8.dp, bottom = 8.dp) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(width)
                .then(if (floating) Modifier.rcSurface(s.corner(30.dp)) else Modifier.fillMaxHeight())
                .selectableGroup()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(RcSpacing.xs, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            RcDestination.entries.forEach { item ->
                RcNavItem(item, selected == item, onSelect, Modifier.fillMaxWidth(), inRail = true)
            }
        }
    }
}

/** Television-style tabs across the top of the screen. */
@Composable
fun RcTopTabs(
    selected: RcDestination,
    onSelect: (RcDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().selectableGroup().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        RcDestination.entries.forEach { item ->
            val active = selected == item
            val p = RcTheme.palette
            val tint by animateColorAsState(if (active) p.textPrimary else p.textMuted, label = "top tab tint")
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .rcFocusableRing(cornerRadius = 6.dp, addFocusable = false)
                    .selectable(selected = active, role = Role.Tab, onClick = { onSelect(item) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    item.label.uppercase(Locale.getDefault()),
                    color = tint,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (active) {
                    Box(Modifier.align(Alignment.BottomCenter).width(32.dp).height(3.dp).background(p.accent))
                }
            }
        }
    }
}

@Composable
private fun NavIcon(item: RcDestination, selected: Boolean, tint: Color, size: Dp = 22.dp, label: String? = null) {
    Icon(
        imageVector = if (selected) item.selectedIcon else item.icon,
        contentDescription = label,
        tint = tint,
        modifier = Modifier.size(size),
    )
}

/**
 * Text size for fixed-size chrome such as tab labels and player badges. It follows the system font
 * size up to [maxScale]; beyond that these labels truncate or cover the controls around them.
 */
@Composable
fun chromeSp(size: Float, maxScale: Float = 1.3f): TextUnit =
    with(LocalDensity.current) { (size * minOf(fontScale, maxScale)).dp.toSp() }

@Composable
private fun NavLabel(text: String, color: Color, selected: Boolean, size: TextUnit = 11.sp) {
    Text(
        text = text,
        color = color,
        style = MaterialTheme.typography.labelSmall,
        fontSize = chromeSp(size.value),
        lineHeight = chromeSp(size.value * 1.45f),
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun RcNavItem(
    item: RcDestination,
    selected: Boolean,
    onSelect: (RcDestination) -> Unit,
    modifier: Modifier,
    inRail: Boolean = false,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val tint by animateColorAsState(
        targetValue = if (selected) p.accent else p.textMuted,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "nav item tint",
    )
    val glow by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "nav item indicator",
    )
    val tab = Modifier
        .rcFocusableRing(cornerRadius = 16.dp, addFocusable = false)
        .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(item) })

    @Composable
    fun Stacked(
        itemModifier: Modifier = Modifier,
        height: Dp = 54.dp,
        content: @Composable ColumnScope.() -> Unit,
    ) {
        Column(
            modifier = itemModifier.heightIn(min = height).padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            content = content,
        )
    }

    when (s.nav) {
        RcNavStyle.FLOATING_DOCK -> Stacked(
            modifier
                .clip(RoundedCornerShape(22.dp))
                .then(tab)
                .background(p.accent.copy(alpha = 0.14f * glow), RoundedCornerShape(22.dp)),
            height = 50.dp,
        ) {
            NavIcon(item, selected, tint, size = 22.dp)
            NavLabel(item.label, tint, selected)
        }

        RcNavStyle.FLOATING_CAPSULE -> {
            val shape = s.corner(26.dp)
            if (inRail) {
                Stacked(
                    modifier
                        .clip(shape)
                        .then(tab)
                        .background(Color.White.copy(alpha = 0.17f * glow), shape),
                    height = 50.dp,
                ) {
                    NavIcon(item, selected, if (selected) Color.White else p.textMuted)
                    NavLabel(item.label, if (selected) Color.White else p.textMuted, selected)
                }
            } else {
                // Four full-size capsules need about 280dp; narrower split-screen windows drop the label.
                val narrow = LocalConfiguration.current.screenWidthDp < 300
                Row(
                    modifier = modifier
                        .clip(shape)
                        .then(tab)
                        .background(Color.White.copy(alpha = 0.17f * glow), shape)
                        .heightIn(min = 48.dp)
                        .widthIn(min = if (narrow) 48.dp else 56.dp)
                        .animateContentSize()
                        .padding(horizontal = if (narrow) 0.dp else 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                ) {
                    val showLabel = selected && !narrow
                    NavIcon(item, selected, if (selected) Color.White else p.textMuted, label = if (showLabel) null else item.label)
                    if (showLabel) NavLabel(item.label, Color.White, true, 13.sp)
                }
            }
        }

        RcNavStyle.PILL_INDICATOR -> Stacked(modifier.then(tab), 68.dp) {
            Box(
                Modifier.size(width = 62.dp, height = 32.dp).background(p.accent.copy(alpha = 0.26f * glow), CircleShape),
                contentAlignment = Alignment.Center,
            ) { NavIcon(item, selected, if (selected) p.textPrimary else p.textMuted) }
            NavLabel(item.label, if (selected) p.textPrimary else p.textMuted, selected, 12.sp)
        }

        RcNavStyle.TEXT_TABS, RcNavStyle.TOP_TABS -> Stacked(modifier.then(tab)) {
            val color = if (selected) p.textPrimary else p.textMuted
            NavLabel(item.label, color, selected, 14.sp)
            Box(Modifier.size(width = 26.dp, height = 3.dp).background(p.textPrimary.copy(alpha = glow), CircleShape))
        }

        RcNavStyle.SOFT_DOCK -> Stacked(modifier.then(tab)) {
            NavIcon(item, selected, tint, 27.dp)
            NavLabel(item.label, tint, selected)
        }

        RcNavStyle.TAB_BAR -> Stacked(modifier.then(tab), 50.dp) {
            NavIcon(item, selected, tint, 25.dp)
            NavLabel(item.label, tint, selected, 11.sp)
        }

        RcNavStyle.ICON_ONLY -> Stacked(modifier.then(tab), 50.dp) {
            NavIcon(item, selected, tint, 24.dp, label = item.label)
            Box(Modifier.size(4.dp).background(p.accent.copy(alpha = glow), CircleShape))
        }

        RcNavStyle.HUD_SEGMENTS -> {
            val shape = s.corner(10.dp)
            val color = if (selected) p.onAccent else p.textMuted
            Stacked(
                modifier
                    .clip(shape)
                    .then(tab)
                    .background(if (selected) p.accent else p.card, shape)
                    .border(1.dp, p.accent.copy(alpha = if (selected) 1f else 0.35f), shape),
                52.dp,
            ) {
                NavIcon(item, selected, color, 20.dp)
                NavLabel(item.label.uppercase(Locale.getDefault()), color, selected, 11.sp)
            }
        }

        RcNavStyle.NEU_DOCK -> {
            val shape = s.corner(22.dp)
            Stacked(
                if (selected) modifier.rcSurface(shape, highlighted = true, interaction = tab) else modifier.clip(shape).then(tab),
                54.dp,
            ) {
                NavIcon(item, selected, tint)
                NavLabel(item.label, tint, selected)
            }
        }
    }
}

fun Modifier.rcFocusableRing(
    cornerRadius: Dp = 12.dp,
    addFocusable: Boolean = true,
): Modifier = composed {
    var isFocused by remember { mutableStateOf(false) }
    val p = RcTheme.palette
    // Follows the style's corners, so the ring matches cut-corner cards too.
    val shape = RcTheme.style.corner(cornerRadius)
    this
        .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
        .then(if (addFocusable) Modifier.focusable() else Modifier)
        .then(
            if (isFocused) {
                Modifier
                    .background(p.accent.copy(alpha = 0.14f), shape)
                    .border(2.dp, p.accent, shape)
            } else {
                Modifier
            },
        )
}
