package com.rcplayer.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.model.BrowserGroupMode
import com.rcplayer.app.core.model.BrowserPresentation
import com.rcplayer.app.core.model.BrowserSortField
import com.rcplayer.app.core.model.BrowserSortOrder
import com.rcplayer.app.core.model.BrowserViewMode

data class BrowserMenuAction(val label: String, val onClick: () -> Unit)

private enum class BrowserMenuPage { ROOT, SORT, GROUP, VIEW, ACTIONS }

@Composable
fun BrowserOptionsButton(
    presentation: BrowserPresentation,
    sortFields: List<BrowserSortField>,
    groupModes: List<BrowserGroupMode>,
    folderViewEnabled: Boolean? = null,
    onToggleFolderView: (() -> Unit)? = null,
    actions: List<BrowserMenuAction> = emptyList(),
    onSortSelected: (BrowserSortField, BrowserSortOrder) -> Unit,
    onGroupModeSelected: (BrowserGroupMode) -> Unit,
    onViewModeSelected: (BrowserViewMode) -> Unit,
    contentDescription: String = "Browse options",
) {
    val p = RcTheme.palette
    var expanded by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf(BrowserMenuPage.ROOT) }
    val effectiveSortField = presentation.sortField.takeIf { it in sortFields } ?: sortFields.firstOrNull()
    val activeDirection = effectiveSortField?.let { sortDirectionLabel(it, presentation.sortOrder) }.orEmpty()

    Box(contentAlignment = Alignment.TopEnd) {
        IconButton(
            onClick = {
                page = BrowserMenuPage.ROOT
                expanded = true
            },
            modifier = Modifier.size(48.dp),
        ) {
            Icon(Icons.Default.MoreVert, contentDescription = contentDescription, tint = p.textPrimary)
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = {
                // Back from a sub-page (Sort, Group, View) returns to the menu first, as on other screens.
                if (page != BrowserMenuPage.ROOT) {
                    page = BrowserMenuPage.ROOT
                } else {
                    expanded = false
                }
            },
            modifier = Modifier.heightIn(max = 560.dp).widthIn(max = 360.dp),
            containerColor = p.cardElevated,
        ) {
            if (page != BrowserMenuPage.ROOT) {
                DropdownMenuItem(
                    text = { Text("Browse options", color = p.textPrimary) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = p.accent) },
                    onClick = { page = BrowserMenuPage.ROOT },
                )
            }

            when (page) {
                BrowserMenuPage.ROOT -> {
                    pageItem(
                        "Sort · ${effectiveSortField?.label ?: presentation.sortField.label} · $activeDirection",
                        Icons.Default.ChevronRight,
                    ) {
                        page = BrowserMenuPage.SORT
                    }
                    pageItem("Group by · ${presentation.groupBy.label}", Icons.Default.ChevronRight) {
                        page = BrowserMenuPage.GROUP
                    }
                    pageItem("View · ${presentation.viewMode.label}", Icons.Default.ChevronRight) {
                        page = BrowserMenuPage.VIEW
                    }
                    if (folderViewEnabled != null && onToggleFolderView != null) {
                        DropdownMenuItem(
                            text = { Text(if (folderViewEnabled) "Browse videos" else "Browse folders", color = p.textPrimary) },
                            onClick = {
                                expanded = false
                                onToggleFolderView()
                            },
                        )
                    }
                    if (actions.isNotEmpty()) {
                        pageItem("Network actions", Icons.Default.ChevronRight) {
                            page = BrowserMenuPage.ACTIONS
                        }
                    }
                }

                BrowserMenuPage.SORT -> sortFields.distinct().forEach { field ->
                    BrowserSortOrder.entries.forEach { order ->
                        choiceItem(
                            "${field.label} · ${sortDirectionLabel(field, order)}",
                            field == effectiveSortField && order == presentation.sortOrder,
                        ) {
                            onSortSelected(field, order)
                            page = BrowserMenuPage.ROOT
                        }
                    }
                }

                BrowserMenuPage.GROUP -> groupModes.forEach { mode ->
                    choiceItem(mode.label, mode == presentation.groupBy) {
                        onGroupModeSelected(mode)
                        page = BrowserMenuPage.ROOT
                    }
                }

                BrowserMenuPage.VIEW -> BrowserViewMode.entries.forEach { mode ->
                    choiceItem(mode.label, mode == presentation.viewMode) {
                        onViewModeSelected(mode)
                        page = BrowserMenuPage.ROOT
                    }
                }

                BrowserMenuPage.ACTIONS -> actions.forEach { action ->
                    DropdownMenuItem(
                        text = { Text(action.label, color = p.textPrimary) },
                        onClick = {
                            expanded = false
                            page = BrowserMenuPage.ROOT
                            action.onClick()
                        },
                    )
                }
            }
        }
    }
}

private fun sortDirectionLabel(field: BrowserSortField, order: BrowserSortOrder): String = when (field) {
    BrowserSortField.NAME, BrowserSortField.TYPE -> if (order == BrowserSortOrder.ASCENDING) "A to Z" else "Z to A"
    BrowserSortField.SIZE -> if (order == BrowserSortOrder.ASCENDING) "Smallest first" else "Largest first"
    BrowserSortField.DATE_ADDED, BrowserSortField.DATE_MODIFIED ->
        if (order == BrowserSortOrder.ASCENDING) "Oldest first" else "Newest first"
    BrowserSortField.LAST_PLAYED -> if (order == BrowserSortOrder.ASCENDING) "Least recent first" else "Most recent first"
    BrowserSortField.DURATION -> if (order == BrowserSortOrder.ASCENDING) "Shortest first" else "Longest first"
    BrowserSortField.RESOLUTION -> if (order == BrowserSortOrder.ASCENDING) "Lowest first" else "Highest first"
}

@Composable
private fun pageItem(label: String, icon: ImageVector, onClick: () -> Unit) {
    val p = RcTheme.palette
    DropdownMenuItem(
        text = { Text(label, color = p.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingIcon = { Icon(icon, null, tint = p.textMuted) },
        onClick = onClick,
    )
}

@Composable
private fun choiceItem(label: String, selected: Boolean, onClick: () -> Unit) {
    val p = RcTheme.palette
    DropdownMenuItem(
        text = { Text(label, color = if (selected) p.accent else p.textPrimary) },
        // Unselected rows keep the icon's space, so every label starts at the same edge.
        leadingIcon = {
            if (selected) Icon(Icons.Default.Check, null, tint = p.accent) else Spacer(Modifier.size(24.dp))
        },
        onClick = onClick,
    )
}
