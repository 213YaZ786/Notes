package com.yaz.notes.ui

import androidx.compose.runtime.Composable
import com.yaz.notes.ui.component.DropdownMenuGroup
import com.yaz.notes.ui.component.GlassMenu
import com.yaz.notes.ui.component.SelectableDropdownMenuItem

/**
 * The labels, in the kit's GlassMenu under their round pane at the top: Material 3 Expressive's grouped menu in a
 * window of its own, the labels one group, the label on screen selected (its check and the selected container), every
 * row centred; a tap outside or Back closes it. Called inside the pane's Box, its anchor, as Frontr's MutedWordsDialog
 * composes GlassMenu beside its MenuPill.
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/GlassMenu.kt#GlassMenu
 * not ported: GlassMenu (the kit's own copy in Notes, called as it is)
 */
@Composable
internal fun LabelMenu(
    open: Boolean,
    labels: List<String>,
    active: String,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    GlassMenu(expanded = open, onDismissRequest = onDismiss) {
        DropdownMenuGroup(index = 0, count = 1) {
            labels.forEach { label ->
                SelectableDropdownMenuItem(
                    selected = label == active,
                    onClick = { onPick(label) },
                    text = label,
                )
            }
        }
    }
}
