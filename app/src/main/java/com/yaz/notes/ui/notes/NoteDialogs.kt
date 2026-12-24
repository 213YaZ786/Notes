package com.yaz.notes.ui.notes

import com.yaz.notes.ui.component.BoldButton
import com.yaz.notes.ui.component.DialogNameField
import com.yaz.notes.ui.component.GlassCheck
import com.yaz.notes.ui.component.QuietButton
import com.yaz.notes.ui.component.ZoneAlertDialog
import com.yaz.notes.ui.component.rememberDialogNameState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.yaz.notes.R
import com.yaz.notes.model.NoteColor
import com.yaz.notes.ui.theme.noteContainerColor

/**
 * The name of each colour, for TalkBack.
 * https://raw.githubusercontent.com/OmGodse/Notally/master/app/src/main/java/com/omgodse/notally/miscellaneous/Operations.kt#extractColor
 * (GPL-3.0, Om Godse)
 * not ported: ContextCompat.getColor (platform: the caller reads a string resource)
 */
private fun extractColor(color: NoteColor): Int {
    val id = when (color) {
        NoteColor.DEFAULT -> R.string.color_none
        NoteColor.CORAL -> R.string.color_coral
        NoteColor.ORANGE -> R.string.color_orange
        NoteColor.SAND -> R.string.color_sand
        NoteColor.STORM -> R.string.color_storm
        NoteColor.FOG -> R.string.color_fog
        NoteColor.SAGE -> R.string.color_sage
        NoteColor.MINT -> R.string.color_mint
        NoteColor.DUSK -> R.string.color_dusk
        NoteColor.FLOWER -> R.string.color_flower
        NoteColor.BLOSSOM -> R.string.color_blossom
        NoteColor.CLAY -> R.string.color_clay
    }
    return id
}

/**
 * The colours, four to a row, shown for one or for many notes at once. [selected] is the note's colour, null when the
 * notes picked do not share one.
 */
@Composable
fun ColorDialog(selected: NoteColor?, onDismiss: () -> Unit, onPick: (NoteColor) -> Unit) {
    ZoneAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.action_color)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (row in NoteColor.entries.chunked(4)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (color in row) {
                            bind(color, isSelected = color == selected, onClick = { onPick(color) })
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
 * One colour: the letter A in the text colour a note of that colour takes, a check in its place on the chosen one, both
 * in the colour that stands out from it. The default colour, the page's own tone, shows a cross instead of the letter.
 * A radio button for TalkBack, named by its colour.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/main/ColorVH.kt#bind
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 * not ported: showAddIcon (platform: no custom colours here)
 * not ported: strokeWidth, strokeColor, dashed_background (platform: no ring drawn, the content tells them apart)
 */
@Composable
private fun bind(color: NoteColor, isSelected: Boolean, onClick: () -> Unit) {
    val isNoteDefault = color == NoteColor.DEFAULT
    val value = noteContainerColor(color)
    val controlsColor = getContrastFontColor(value, MaterialTheme.colorScheme)
    val contentDescription = stringResource(extractColor(color))
    // NotallyX's CardView, its CardIcon and DefaultColorIcon.
    Surface(
        shape = CircleShape,
        color = value,
        contentColor = controlsColor,
        modifier = Modifier
            .clip(CircleShape)
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp).clearAndSetSemantics {},
        ) {
            when {
                isSelected -> Icon(painter = painterResource(R.drawable.ic_check), contentDescription = null)
                isNoteDefault -> Icon(painter = painterResource(R.drawable.ic_close), contentDescription = null)
                else -> Text("A", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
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
                                    .heightIn(min = 48.dp)
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // The row toggles it: GlassCheck with no handler of its own.
                                GlassCheck(checked = on, onCheckedChange = null)
                                // A label's name, the user's own, reads by its first strong letter.
                                // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/ui/ui-text/src/commonMain/kotlin/androidx/compose/ui/text/style/TextDirection.kt#TextDirection
                                Text(text = label, style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content), modifier = Modifier.padding(start = 12.dp))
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
