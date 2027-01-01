package com.rcplayer.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.BoxWithConstraints
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.model.BrowserSection
import com.rcplayer.app.core.model.BrowserViewMode
import com.rcplayer.app.ui.adaptive.rememberDeviceLayoutProfile

@Composable
fun <T> BrowserResults(
    sections: List<BrowserSection<T>>,
    viewMode: BrowserViewMode,
    keyOf: (T) -> Any,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    itemSpacing: Dp = 8.dp,
    autoGridOnPhone: Boolean = false,
    itemContent: @Composable (T, BrowserViewMode) -> Unit,
) {
    val layout = rememberDeviceLayoutProfile()
    val p = RcTheme.palette
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val columns = when (viewMode) {
            BrowserViewMode.ADAPTIVE -> if (maxWidth >= 600.dp) layout.gridColumns.coerceAtLeast(2) else if (autoGridOnPhone) 2 else 1
            BrowserViewMode.LARGE_ICONS -> iconColumns(maxWidth.value.toInt(), fit = 200, preferred = 2, smallest = 140)
            BrowserViewMode.MEDIUM_ICONS -> iconColumns(maxWidth.value.toInt(), fit = 150, preferred = 3, smallest = 100)
            BrowserViewMode.SMALL_ICONS -> iconColumns(maxWidth.value.toInt(), fit = 118, preferred = 4, smallest = 80)
            BrowserViewMode.TILES -> iconColumns(maxWidth.value.toInt(), fit = 230, preferred = 2, smallest = 150)
            BrowserViewMode.LIST, BrowserViewMode.DETAILS, BrowserViewMode.CONTENT -> 1
        }
        val grid = viewMode in setOf(
            BrowserViewMode.LARGE_ICONS,
            BrowserViewMode.MEDIUM_ICONS,
            BrowserViewMode.SMALL_ICONS,
            BrowserViewMode.TILES,
        ) || (viewMode == BrowserViewMode.ADAPTIVE && (maxWidth >= 600.dp || autoGridOnPhone))

        if (grid) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = Modifier.fillMaxSize(),
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(itemSpacing),
                horizontalArrangement = Arrangement.spacedBy(itemSpacing),
            ) {
                sections.forEachIndexed { sectionIndex, section ->
                    section.title?.let { title ->
                        item(key = "browser-group-$sectionIndex-$title", span = { GridItemSpan(maxLineSpan) }) {
                            BrowserGroupHeader(title, p.textPrimary, Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp))
                        }
                    }
                    items(section.items, key = keyOf) { item -> itemContent(item, viewMode) }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(itemSpacing),
            ) {
                sections.forEachIndexed { sectionIndex, section ->
                    section.title?.let { title ->
                        item(key = "browser-group-$sectionIndex-$title") {
                            BrowserGroupHeader(title, p.textPrimary, Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp))
                        }
                    }
                    items(section.items, key = keyOf) { item -> itemContent(item, viewMode) }
                }
            }
        }
    }
}

/**
 * Columns for a [widthDp]-wide pane. Keeps at least [preferred] columns, unless that would make
 * cells narrower than [smallest] dp, as in a narrow split-screen window.
 */
internal fun iconColumns(widthDp: Int, fit: Int, preferred: Int, smallest: Int): Int =
    maxOf(widthDp / fit, minOf(preferred, widthDp / smallest), 1)

@Composable
private fun BrowserGroupHeader(title: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Text(
        text = title,
        modifier = modifier.padding(horizontal = 4.dp),
        color = color,
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
    )
}
