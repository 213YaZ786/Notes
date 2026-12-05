package com.yaz.notes.ui.notes

import com.yaz.notes.ui.component.BoldButton
import com.yaz.notes.ui.component.DialogNameField
import com.yaz.notes.ui.component.GlassCheck
import com.yaz.notes.ui.component.QuietButton
import com.yaz.notes.ui.component.ZoneAlertDialog
import com.yaz.notes.ui.component.rememberDialogNameState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.yaz.notes.R
import com.yaz.notes.model.NoteColor
import com.yaz.notes.ui.theme.noteContainerColor

/** The colour grid, shown for one or for many notes at once. */
@Composable
fun ColorDialog(onDismiss: () -> Unit, onPick: (NoteColor) -> Unit) {
    ZoneAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.action_color)) },
        text = {
            // Four to a row, laid out by hand rather than with FlowRow,
            // which is still an experimental layout.
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (row in NoteColor.entries.chunked(4)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        for (color in row) {
                            Surface(
                                shape = CircleShape,
                                color = noteContainerColor(color),
                                modifier = Modifier.size(44.dp).clickable { onPick(color) },
                            ) {
                                if (color == NoteColor.DEFAULT) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.fillMaxSize(),
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_close),
                                            contentDescription = stringResource(R.string.color_none),
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            QuietButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        },
    )
}

/**
 * Labels for the selected notes. A box that is ticked puts the label on every
 * one of them, unticked takes it off every one of them.
 *
 * The kit's controls, as Frontr's FolderDialog: each box a GlassCheck toggled by its whole row, New label a step of
 * its own with the kit's DialogNameField (Done adds it), the confirming action a filled BoldButton, Close and Back
 * QuietButtons.
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/ZoneDialog.kt#DialogNameField
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/FolderDialog.kt#FolderDialog
 * not ported: FolderDialog's Choice, everything and extras (labels are ticked, none is "all")
 */
@Composable
fun LabelDialog(
    labels: List<String>,
    checked: Set<String>,
    onToggle: (String, Boolean) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    // FolderDialog's two steps: the labels with New label under them, then New label's own step, the kit's
    // DialogNameField focused with its keyboard, the filled button adding the name and Back. Adding ticks the label on
    // the notes (onCreate), empties the field and goes back to the labels. The field no longer sits under the list:
    // it took focus at the dialog's opening, scrolled the list past its first labels and opened the keyboard.
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/FolderDialog.kt#FolderDialog
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/ZoneDialog.kt#DialogNameField
    // not ported: FolderDialog (this dialog is LabelDialog, its two steps taken above), DialogNameField (the kit's own
    // copy in Notes, called as it is), Choice (a label is ticked by a GlassCheck row, not chosen), the creating step's
    // line of text (ui-rules: no explanatory text)
    var creating by remember { mutableStateOf(false) }
    val nameState = rememberDialogNameState()
    val name = nameState.text.toString()
    val add = {
        if (name.isNotBlank()) {
            onCreate(name.trim())
            nameState.clearText()
            creating = false
        }
    }
    ZoneAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (creating) R.string.label_new else R.string.action_labels)) },
        text = {
            // Only the labels scroll: New label stays in sight under them however many there are. No height cap of
            // its own: ZoneAlertDialog's text slot is already weighted to the window's height, so a tablet shows every
            // label where a 380 dp cap hid the last one with no edge of it in sight.
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (creating) {
                    DialogNameField(nameState, stringResource(R.string.label_name), onDone = add)
                } else {
                    Column(
                        modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (label in labels) {
                            val on = label in checked
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .toggleable(value = on, role = Role.Checkbox, onValueChange = { onToggle(label, it) })
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // The row toggles it: GlassCheck with no handler of its own.
                                GlassCheck(checked = on, onCheckedChange = null)
                                Text(text = label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
                            }
                        }
                    }
                    QuietButton(onClick = { creating = true }) { Text(stringResource(R.string.label_new)) }
                }
            }
        },
        confirmButton = {
            if (creating) {
                BoldButton(onClick = add, enabled = name.isNotBlank(), filled = true) { Text(stringResource(R.string.label_add)) }
            } else {
                QuietButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
            }
        },
        // No slot at all on the labels' step: an empty one still takes half of ZoneAlertDialog's row and pushed Close
        // to the end.
        dismissButton = if (creating) {
            { QuietButton(onClick = { creating = false }) { Text(stringResource(R.string.action_back)) } }
        } else {
            null
        },
    )
}

/** Used for deleting for good, which nothing can undo. */
@Composable
fun ConfirmDialog(title: Int, message: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    ZoneAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(message)) },
        // The confirming action filled, Cancel quiet, as Frontr's FolderDialog.
        confirmButton = {
            BoldButton(onClick = onConfirm, filled = true) { Text(stringResource(R.string.action_continue)) }
        },
        dismissButton = {
            QuietButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
