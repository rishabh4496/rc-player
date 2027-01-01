package com.rcplayer.app.ui.player

import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.shape.CircleShape
import com.rcplayer.app.ui.components.rcOverlaySurface
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rcplayer.app.core.contracts.RcTheme
import kotlin.math.abs

private enum class Swipe { DOWN, RIGHT }

private fun Modifier.swipe(direction: Swipe, action: () -> Unit) =
    pointerInput(direction) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                if (!change.pressed || change.isConsumed) break
                val delta = change.position - down.position
                if (delta.getDistance() <= viewConfiguration.touchSlop) continue
                val matches = when (direction) {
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
internal fun PanelFrame(
    title: String,
    close: () -> Unit,
    modifier: Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = RcTheme.palette
    val shape = RcTheme.style.corner(24.dp)
    val closeFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { closeFocus.requestFocus() }
    Row(
        modifier
            .padding(vertical = 10.dp, horizontal = 8.dp)
            .rcOverlaySurface(shape, backing = 0.84f)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Vertical + WindowInsetsSides.End))
            .focusGroup()
            // Keep touches in blank panel space from hitting the video underneath.
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false).consume()
                    while (true) {
                        val event = awaitPointerEvent()
                        event.changes.forEach { it.consume() }
                        if (event.changes.none { it.pressed }) break
                    }
                }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Subtle vertical grabber pill cues swipe-right dismiss on floating glass panels.
        Box(
            Modifier
                .padding(start = 6.dp, end = 2.dp)
                .width(3.5.dp)
                .height(38.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.24f)),
        )
        Column(Modifier.weight(1f).fillMaxHeight().padding(start = 8.dp, end = 14.dp, top = 4.dp, bottom = 10.dp)) {
            Row(
                Modifier.fillMaxWidth().swipe(Swipe.RIGHT, action = close),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, Modifier.weight(1f), color = p.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                IconButton(onClick = close, modifier = Modifier.focusRequester(closeFocus)) {
                    Icon(Icons.Rounded.Close, "Close settings", tint = p.textPrimary)
                }
            }
            content()
        }
    }
}
