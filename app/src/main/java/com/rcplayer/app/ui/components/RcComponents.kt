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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.ui.theme.RcElevation
import com.rcplayer.app.ui.theme.RcSpacing
import com.rcplayer.app.ui.theme.tabular
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val OledChromeSurface = Color(0xFF080A0E)
private val ChromeHairlineColor = Color.White.copy(alpha = 0.14f)

@Composable
fun RcTopBar(
    title: String = "RC Player",
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    RcScreenTopBar(
        title = title,
        showBrandLogo = true,
        modifier = modifier,
        actions = actions,
    )
}

/**
 * Clean edge-to-edge True-Black OLED Cinema screen header with guaranteed 48.dp touch targets.
 */
@Composable
fun RcScreenTopBar(
    title: String,
    subtitle: String? = null,
    showBrandLogo: Boolean = false,
    onBack: (() -> Unit)? = null,
    statusBadge: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val p = RcTheme.palette
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
        horizontalArrangement = Arrangement.spacedBy(RcSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            RcIconButton(
                onClick = onBack,
                contentDescription = "Back",
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                tint = p.textPrimary,
            )
        }
        if (showBrandLogo) {
            RcBrandLogo(size = 34.dp)
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                color = p.textPrimary,
                style = if (subtitle.isNullOrBlank()) {
                    MaterialTheme.typography.headlineSmall
                } else {
                    MaterialTheme.typography.titleLarge
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = p.textMuted,
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (statusBadge != null) {
            statusBadge()
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(RcSpacing.xxs),
            verticalAlignment = Alignment.CenterVertically,
            content = actions,
        )
    }
}

/**
 * Icon button guaranteed to meet the 48.dp minimum accessible touch target.
 */
@Composable
fun RcIconButton(
    onClick: () -> Unit,
    contentDescription: String?,
    icon: ImageVector,
    tint: Color = RcTheme.palette.textPrimary,
    containerColor: Color = Color.Transparent,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    iconSize: Dp = 22.dp,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(48.dp)
            .rcFocusableRing(cornerRadius = 24.dp, addFocusable = false),
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = containerColor,
            contentColor = tint,
            disabledContainerColor = containerColor.copy(alpha = 0.4f),
            disabledContentColor = tint.copy(alpha = 0.38f),
        ),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else tint.copy(alpha = 0.38f),
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * Sleek OLED pill segmented switcher with subtle elevated active capsule and hairline border.
 */
@Composable
fun RcSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    equalWidth: Boolean = true,
) {
    if (options.isEmpty()) return
    val p = RcTheme.palette
    val trackShape = CircleShape
    Surface(
        modifier = modifier,
        shape = trackShape,
        color = p.card,
        border = BorderStroke(0.75.dp, p.border.copy(alpha = 0.72f)),
    ) {
        Row(
            modifier = Modifier
                .selectableGroup()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                val pillBackground by animateColorAsState(
                    targetValue = if (selected) p.cardElevated else Color.Transparent,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "segment bg",
                )
                val pillBorder by animateColorAsState(
                    targetValue = if (selected) Color.White.copy(alpha = 0.16f) else Color.Transparent,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "segment border",
                )
                val textColor by animateColorAsState(
                    targetValue = if (selected) p.textPrimary else p.textMuted,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "segment text",
                )
                Box(
                    modifier = (if (equalWidth) Modifier.weight(1f) else Modifier)
                        .heightIn(min = 38.dp)
                        .clip(CircleShape)
                        .background(pillBackground, CircleShape)
                        .border(0.75.dp, pillBorder, CircleShape)
                        .rcFocusableRing(cornerRadius = 20.dp, addFocusable = false)
                        .selectable(
                            selected = selected,
                            role = Role.Tab,
                            onClick = { onSelect(index) },
                        )
                        .padding(horizontal = RcSpacing.sm, vertical = RcSpacing.xs),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        color = textColor,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Crisp 11.sp tabular-numeral status pill for codec, HDR, AI, and network state indicators.
 */
@Composable
fun RcStatusPill(
    text: String,
    color: Color = RcTheme.palette.accent,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = color.copy(alpha = 0.14f),
        contentColor = color,
        border = BorderStroke(0.75.dp, color.copy(alpha = 0.42f)),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall.tabular(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun RcPillBadge(text: String, modifier: Modifier = Modifier, color: Color = RcTheme.palette.accent) {
    RcStatusPill(text = text, color = color, modifier = modifier)
}

@Composable
fun RcSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    action: @Composable RowScope.() -> Unit = {},
) {
    Row(modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            color = RcTheme.palette.textPrimary,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
            .background(Brush.linearGradient(listOf(p.cardElevated, p.card, p.canvasEnd))),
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

@Composable
fun RcBottomNavBar(
    selected: RcDestination,
    onSelect: (RcDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = RcTheme.palette
    val chromeColor = remember(p.canvasEnd, p.card) {
        if (p.canvasEnd == Color.Black) OledChromeSurface.copy(alpha = 0.94f)
        else p.card.copy(alpha = 0.94f)
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = chromeColor,
        contentColor = p.textPrimary,
        shadowElevation = RcElevation.chrome,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(ChromeHairlineColor),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .heightIn(min = 60.dp)
                    .selectableGroup()
                    .padding(horizontal = RcSpacing.xs, vertical = RcSpacing.xxs),
                horizontalArrangement = Arrangement.spacedBy(RcSpacing.xxs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RcDestination.entries.forEach { item ->
                    RcNavItem(
                        item = item,
                        selected = selected == item,
                        onSelect = onSelect,
                        modifier = Modifier.weight(1f),
                    )
                }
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
    val chromeColor = remember(p.canvasEnd, p.card) {
        if (p.canvasEnd == Color.Black) OledChromeSurface.copy(alpha = 0.94f)
        else p.card.copy(alpha = 0.94f)
    }
    Surface(
        modifier = modifier.fillMaxHeight(),
        color = chromeColor,
        contentColor = p.textPrimary,
        shadowElevation = RcElevation.chrome,
    ) {
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical),
                ),
        ) {
            Column(
                modifier = Modifier
                    .width(72.dp)
                    .fillMaxHeight()
                    .selectableGroup()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = RcSpacing.xxs, vertical = RcSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(RcSpacing.xs, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                RcDestination.entries.forEach { item ->
                    RcNavItem(
                        item = item,
                        selected = selected == item,
                        onSelect = onSelect,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(0.5.dp)
                    .background(ChromeHairlineColor),
            )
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
    val style = RcTheme.style
    val density = LocalDensity.current.density
    val indicatorColor by animateColorAsState(
        targetValue = if (selected) p.accent.copy(alpha = 0.16f) else Color.Transparent,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "nav indicator color",
    )
    val tint by animateColorAsState(
        targetValue = if (selected) p.accent else p.textMuted,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "nav item tint",
    )
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.03f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "nav item scale",
    )
    val rotationY by animateFloatAsState(
        targetValue = if (selected) -style.pressTiltDegrees * 0.22f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "nav item spatial turn",
    )
    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.rotationY = rotationY
                cameraDistance = 28f * density
                shadowElevation = if (selected) style.cardElevation.value * density else 0f
            }
            .clip(RoundedCornerShape(14.dp))
            .rcFocusableRing(cornerRadius = 14.dp, addFocusable = false)
            .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(item) })
            .heightIn(min = 52.dp)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        Box(
            modifier = Modifier
                .width(50.dp)
                .height(28.dp)
                .clip(CircleShape)
                .background(indicatorColor, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (selected) item.selectedIcon else item.icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(21.dp),
            )
        }
        Text(
            text = item.label,
            color = tint,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
