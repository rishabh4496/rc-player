package com.rcplayer.app.ui.components

import android.graphics.BitmapFactory
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rcplayer.app.core.contracts.RcTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun RcTopBar(
    title: String = "RC Player",
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val p = RcTheme.palette
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RcBrandLogo(size = 36.dp)
        Text(title, Modifier.weight(1f), color = p.textPrimary, style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
fun RcPillBadge(text: String, modifier: Modifier = Modifier, color: Color = RcTheme.palette.accent) {
    Surface(modifier, shape = CircleShape, color = color.copy(alpha = .10f),
        contentColor = color, border = BorderStroke(1.dp, color.copy(alpha = .32f))) {
        Text(text, Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun RcSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    action: @Composable RowScope.() -> Unit = {},
) {
    Row(modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), color = RcTheme.palette.textPrimary,
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        action()
    }
}

fun Modifier.rcFocusableRing(
    cornerRadius: Dp = 12.dp,
    addFocusable: Boolean = true,
): Modifier = composed {
    var isFocused by remember { mutableStateOf(false) }
    val p = RcTheme.palette
    val shape = RoundedCornerShape(cornerRadius)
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

@Composable
fun RcGlassCard(
    modifier: Modifier = Modifier,
    focusable: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    Surface(
        modifier,
        shape = RoundedCornerShape(s.cardCornerRadius),
        color = p.card.copy(alpha = s.cardAlpha),
        contentColor = p.textPrimary,
        border = BorderStroke(s.cardBorderWidth, p.border),
    ) {
        Box(
            modifier = if (focusable) Modifier.rcFocusableRing(cornerRadius = s.cardCornerRadius) else Modifier,
            content = content,
        )
    }
}

@Composable
fun RcThumbnailFrame(
    bytes: ByteArray? = null,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val p = RcTheme.palette
    Box(
        modifier.aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp))
            .background(Brush.linearGradient(listOf(p.border, p.cardElevated, p.canvasEnd))),
    ) {
        if (bytes != null && bytes.isNotEmpty()) {
            key(bytes) {
                val bitmap by produceState<ImageBitmap?>(null) {
                    value = withContext(Dispatchers.Default) {
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                    }
                }
                bitmap?.let {
                    Image(it, contentDescription, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                }
            }
        }
        overlay()
    }
}

enum class RcDestination(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Outlined.Home),
    FAVORITES("Favorites", Icons.Outlined.StarOutline),
    LIBRARY("Network", Icons.Outlined.Lan),
    RECENT("Recent", Icons.Outlined.History),
    SETTINGS("Settings", Icons.Outlined.Settings),
}

@Composable
fun RcBottomNavBar(
    selected: RcDestination,
    onSelect: (RcDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = RcTheme.palette
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = p.cardElevated.copy(alpha = 0.94f),
        contentColor = p.textPrimary,
        border = BorderStroke(1.dp, p.border.copy(alpha = 0.85f)),
        shadowElevation = 6.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
                .padding(horizontal = 6.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RcDestination.entries.forEach { item ->
                RcNavItem(item, selected == item, onSelect, Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun RcNavRail(
    selected: RcDestination,
    onSelect: (RcDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = RcTheme.palette
    Surface(
        modifier = modifier.width(88.dp).fillMaxHeight(),
        shape = RoundedCornerShape(24.dp),
        color = p.cardElevated.copy(alpha = 0.94f),
        contentColor = p.textPrimary,
        border = BorderStroke(1.dp, p.border.copy(alpha = 0.85f)),
        shadowElevation = 6.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .selectableGroup()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            RcDestination.entries.forEach { item ->
                RcNavItem(item, selected == item, onSelect, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun RcNavItem(
    item: RcDestination,
    selected: Boolean,
    onSelect: (RcDestination) -> Unit,
    modifier: Modifier,
) {
    val p = RcTheme.palette
    val pillShape = RoundedCornerShape(18.dp)
    val pillColor by animateColorAsState(
        targetValue = if (selected) p.accent.copy(alpha = 0.16f) else Color.Transparent,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "nav item pill color",
    )
    val pillBorderColor by animateColorAsState(
        targetValue = if (selected) p.accent.copy(alpha = 0.48f) else Color.Transparent,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "nav item border color",
    )
    val tint by animateColorAsState(
        targetValue = if (selected) p.accent else p.textMuted,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "nav item tint",
    )
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.04f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "nav item scale",
    )
    Column(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(pillShape)
            .background(pillColor, pillShape)
            .border(1.dp, pillBorderColor, pillShape)
            .rcFocusableRing(cornerRadius = 18.dp, addFocusable = false)
            .selectable(selected, role = Role.Tab, onClick = { onSelect(item) })
            .heightIn(min = 56.dp)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        Icon(item.icon, contentDescription = null, tint = tint)
        Text(
            item.label,
            color = tint,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
