package com.rcplayer.app.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.ui.components.toolbar.PlayerTool
import kotlin.math.abs

private enum class Swipe { UP, DOWN, RIGHT }

internal fun Modifier.videoEdgeSwipe(enabled: Boolean, open: () -> Unit): Modifier =
    if (enabled) swipe(Swipe.UP, bottomOnly = true, action = open) else this

// Resolve direction before children start a seek, scroll, or brightness/volume drag.
private fun Modifier.swipe(direction: Swipe, bottomOnly: Boolean = false, action: () -> Unit) =
    pointerInput(direction, bottomOnly) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (bottomOnly && down.position.y < size.height * 0.82f) return@awaitEachGesture
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                if (!change.pressed || change.isConsumed) break
                val delta = change.position - down.position
                if (delta.getDistance() <= viewConfiguration.touchSlop) continue
                val matches = when (direction) {
                    Swipe.UP -> -delta.y > abs(delta.x)
                    Swipe.DOWN -> delta.y > abs(delta.x)
                    Swipe.RIGHT -> delta.x > abs(delta.y)
                }
                if (matches) {
                    change.consume()
                    action()
                }
                break
            }
        }
    }

@Composable
internal fun PerksTray(
    open: Boolean,
    setOpen: (Boolean) -> Unit,
    tools: List<PlayerTool>,
    select: (String) -> Unit,
) {
    val p = RcTheme.palette
    val shape = RoundedCornerShape(24.dp)
    Box(Modifier.fillMaxWidth().padding(vertical = 3.dp), contentAlignment = Alignment.Center) {
        if (!open) {
            Row(
                Modifier.clip(shape).background(p.card.copy(alpha = .78f)).border(1.dp, p.border, shape)
                    .swipe(Swipe.UP) { setOpen(true) }.clickable { setOpen(true) }
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.Default.KeyboardArrowUp, null, tint = p.accent)
                Text("Tools", color = p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        // The whole HUD can be mounted by the same swipe that opens the tray.
        val tray = remember { MutableTransitionState(false) }
        tray.targetState = open
        AnimatedVisibility(tray, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            val firstTool = remember { FocusRequester() }
            LaunchedEffect(Unit) { firstTool.requestFocus() }
            Row(
                Modifier.widthIn(max = 960.dp).fillMaxWidth().clip(shape)
                    .background(p.card.copy(alpha = .86f)).border(1.dp, p.border, shape)
                    .swipe(Swipe.DOWN) { setOpen(false) }.padding(4.dp).focusGroup(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                    tools.forEachIndexed { index, tool ->
                        val tint = if (tool.selected) p.accent else p.textPrimary
                        Column(
                            Modifier.then(if (index == 0) Modifier.focusRequester(firstTool) else Modifier)
                                .widthIn(min = 68.dp).clip(RoundedCornerShape(18.dp))
                                .background(p.accent.copy(alpha = if (tool.selected) .16f else 0f))
                                .clickable { select(tool.id) }.padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(tool.icon, null, Modifier.size(22.dp), tint = tint)
                            Text(tool.label, color = tint, fontSize = 11.sp, maxLines = 1)
                        }
                    }
                }
                IconButton(onClick = { setOpen(false) }) {
                    Icon(Icons.Default.KeyboardArrowDown, "Collapse tools", tint = p.accent)
                }
            }
        }
    }
}

@Composable
internal fun PanelFrame(
    title: String,
    close: () -> Unit,
    modifier: Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = RcTheme.palette
    val shape = RoundedCornerShape(20.dp)
    val closeFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { closeFocus.requestFocus() }
    Column(
        modifier.clip(shape).background(p.card.copy(alpha = .84f)).border(1.dp, p.border, shape)
            .displayCutoutPadding().padding(horizontal = 14.dp).focusGroup()
            // Keep touches in blank panel space from hitting the video underneath.
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } },
    ) {
        Row(Modifier.fillMaxWidth().swipe(Swipe.RIGHT, action = close),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), color = p.textPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            IconButton(onClick = close, modifier = Modifier.focusRequester(closeFocus)) {
                Icon(Icons.Default.Close, "Close settings", tint = p.textPrimary)
            }
        }
        content()
    }
}
