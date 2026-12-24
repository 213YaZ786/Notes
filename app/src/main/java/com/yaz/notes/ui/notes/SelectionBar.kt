package com.yaz.notes.ui.notes

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yaz.notes.R
import com.yaz.notes.model.Folder
import com.yaz.notes.ui.component.PageGutter

/**
 * What takes the dock's place while notes are selected.
 *
 * It sits where the dock sits, at the bottom, at the same height, because that
 * is where the hand already is once a note has been held down. Clear and the
 * count first, then the actions of the place shown, then what is behind More.
 */
@Composable
fun SelectionBar(
    count: Int,
    folder: Folder,
    onClose: () -> Unit,
    onPin: () -> Unit,
    onColor: () -> Unit,
    onLabels: () -> Unit,
    onArchive: () -> Unit,
    onTrash: () -> Unit,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit,
    onExport: () -> Unit,
    onDuplicate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val actions = buildList {
        add(Triple(R.drawable.ic_close, R.string.action_clear_selection, onClose))
        when (folder) {
            Folder.DELETED -> {
                add(Triple(R.drawable.ic_restore, R.string.action_restore, onRestore))
                add(
                    Triple(
                        R.drawable.ic_delete,
                        R.string.action_delete_forever,
                        onDeleteForever,
                    ),
                )
            }
            Folder.ARCHIVED -> {
                add(Triple(R.drawable.ic_unarchive, R.string.action_unarchive, onRestore))
                add(Triple(R.drawable.ic_palette, R.string.action_color, onColor))
                add(Triple(R.drawable.ic_label, R.string.action_labels, onLabels))
                add(Triple(R.drawable.ic_export, R.string.action_export, onExport))
                add(Triple(R.drawable.ic_content_copy, R.string.action_duplicate, onDuplicate))
                add(Triple(R.drawable.ic_delete, R.string.action_delete, onTrash))
            }
            Folder.NOTES -> {
                add(Triple(R.drawable.ic_pin, R.string.action_pin, onPin))
                add(Triple(R.drawable.ic_palette, R.string.action_color, onColor))
                add(Triple(R.drawable.ic_label, R.string.action_labels, onLabels))
                add(Triple(R.drawable.ic_export, R.string.action_export, onExport))
                add(Triple(R.drawable.ic_content_copy, R.string.action_duplicate, onDuplicate))
                add(Triple(R.drawable.ic_archive, R.string.action_archive, onArchive))
                add(Triple(R.drawable.ic_delete, R.string.action_delete, onTrash))
            }
        }
    }

    // Colour, Labels and Export are always behind More: they go last, past the row's maxItemCount.
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/samples/src/main/java/androidx/compose/material3/samples/AppBarSamples.kt#BottomAppBarWithOverflow
    // not ported: BottomAppBarWithOverflow (platform: a floating pill, no FlexibleBottomAppBar nor tooltip)
    val (behind, items) = actions.partition { it.first in ALWAYS_IN_MORE }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AppBarRow(
            modifier = Modifier.padding(horizontal = PageGutter, vertical = 12.dp),
            accent = true,
            // One more than the row's items, the count among them.
            maxItemCount = if (behind.isEmpty()) Int.MAX_VALUE else items.size + 2,
            slot = dockSlot(maxWidth),
        ) {
            (items + behind).forEachIndexed { index, item ->
                clickableItem(
                    onClick = item.third,
                    icon = item.first,
                    label = item.second,
                    danger = item.first == R.drawable.ic_delete,
                )
                // The count after the first button, measured, never cut.
                if (index == 0) {
                    customItem(appbarContent = {
                        Text(
                            text = count.toString(),
                            style = MaterialTheme.typography.titleMedium,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 5.dp),
                        )
                    })
                }
            }
        }
    }
}

private val ALWAYS_IN_MORE = setOf(R.drawable.ic_palette, R.drawable.ic_label, R.drawable.ic_export, R.drawable.ic_content_copy)
