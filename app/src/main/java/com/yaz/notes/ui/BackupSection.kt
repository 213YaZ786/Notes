package com.yaz.notes.ui

import android.app.Activity.RESULT_OK
import android.content.Intent
import android.content.res.Resources
import com.yaz.notes.backup.FOLDER_OR_FILE_MIMETYPE
import com.yaz.notes.backup.ImportReport
import com.yaz.notes.backup.ImportSource
import com.yaz.notes.backup.PlainTextImporter
import com.yaz.notes.ui.component.BoldButton
import com.yaz.notes.ui.component.ChoiceDialog
import com.yaz.notes.ui.component.QuietButton
import com.yaz.notes.ui.component.ReadableMinSize
import com.yaz.notes.ui.component.ZoneAlertDialog
import com.yaz.notes.ui.component.focusedLabelColor
import com.yaz.notes.ui.component.rememberDialogNameState
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import com.yaz.notes.ui.component.SettingsActionTile
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import com.yaz.notes.AppGraph
import com.yaz.notes.R
import com.yaz.notes.crypto.BackupCrypto
import com.yaz.notes.diagnostics.Diagnostics
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface Ask {
    data class Export(val target: Uri) : Ask

    data class Restore(val source: Uri) : Ask
}

/**
 * Backup and restore, both manual. The password never leaves this screen and
 * is not stored anywhere: a backup nobody can open is the point.
 *
 * Scheduled backups are the next task.
 *
 * Returns the actions as tiles for Settings and emits the password dialogs, so it is called once, at the
 * top of the screen, where its state outlives a section being folded. Taken from SMS's Settings, which keeps
 * its dialogs outside the tiles' grid (`when (dialog)`) and lists its tiles as SettingsActionTile:
 * SMS/app/src/main/java/com/yaz/sms/feature/settings/SettingsScreen.kt
 * (repo 213YaZ786/SMS, app/src/main/java/com/yaz/sms/feature/settings/SettingsScreen.kt,
 * https://github.com/213YaZ786/SMS/blob/main/app/src/main/java/com/yaz/sms/feature/settings/SettingsScreen.kt).
 */
@Composable
fun rememberBackupTiles(): List<SettingsActionTile> {
    val context = LocalContext.current
    // Resources read through LocalResources (https://github.com/androidx/androidx/blob/androidx-main/compose/ui/ui-lint/src/main/java/androidx/compose/ui/lint/LocalContextResourcesConfigurationReadDetector.kt).
    val resources = androidx.compose.ui.platform.LocalResources.current
    // The jobs outlive this screen, so their state is the process's, not the screen's.
    // https://developer.android.com/topic/architecture/data-layer#make_an_operation_live_longer_than_the_screen
    val working by AppGraph.jobs.isWorking.collectAsState()
    // Retained: coming back from Android's file picker through the lock still asks the password.
    var ask by retain { mutableStateOf<Ask?>(null) }

    // A local function is only visible after its declaration, so this one
    // stays above every caller. Moving it down broke the build. The closing
    // message may come after the screen is gone: the application context shows it.
    val application = context.applicationContext
    fun toast(message: String) = Toast.makeText(application, message, Toast.LENGTH_LONG).show()

    val exportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri -> if (uri != null) ask = Ask.Export(uri) }

    val restorePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) ask = Ask.Restore(uri) }

    // On the process's job; its message is the import's, or one line when nothing came.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/viewmodel/main/fragment/SettingsViewModel.kt#importFromOtherApp
    fun importFromOtherApp(uris: List<Uri>, importSource: ImportSource) {
        AppGraph.jobs.launch {
            val result = try {
                resources.toMessage(AppGraph.notesImport.import(uris, importSource))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (throwable: Exception) {
                Diagnostics.log.error("import", "reading $importSource", throwable)
                resources.getString(R.string.import_failed)
            }
            withContext(Dispatchers.Main) { toast(result) }
        }
    }

    // Notally's own backup carries no password, so this one needs no dialog.
    val notallyPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            // https://developer.android.com/topic/architecture/data-layer#make_an_operation_live_longer_than_the_screen
            AppGraph.jobs.launch {
                val message = try {
                    resources.toMessage(AppGraph.notallyImport.importFrom(uri))
                } catch (cancel: CancellationException) {
                    // CancellationException is an Exception. Caught below it would
                    // be reported as a failure and would break the cancellation.
                    throw cancel
                } catch (e: Exception) {
                    Diagnostics.log.error("import", "reading a Notally backup", e)
                    resources.getString(R.string.notally_failed)
                }
                withContext(Dispatchers.Main) { toast(message) }
            }
        }
    }

    // Another app's notes, its choice kept while the picker is open.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/main/fragment/settings/SettingsFragment.kt#L161-L169
    var selectedImportSource by retain { mutableStateOf<ImportSource?>(null) }
    val importOtherActivityResultLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val importSource = selectedImportSource
                val data = result.data
                // Several files come in the clip, one alone or a folder as the data.
                val uris = data?.clipData?.let { clip -> List(clip.itemCount) { clip.getItemAt(it).uri } }
                    ?: listOfNotNull(data?.data)
                if (importSource != null && uris.isNotEmpty()) importFromOtherApp(uris, importSource)
            }
        }
    var chooseOtherApp by retain { mutableStateOf(false) }
    if (chooseOtherApp) {
        ImportFromOtherApp(
            onNotally = { notallyPicker.launch(arrayOf("*/*")) },
            onDismiss = { chooseOtherApp = false },
            onLaunch = { source, intent ->
                selectedImportSource = source
                importOtherActivityResultLauncher.launch(intent)
            },
        )
    }

    // The three actions as tiles of Settings (Modules' SettingsTiles, SMS's Settings): a tap starts the
    // action, a long press shows the full text. While one runs, the tiles say so and a tap does nothing;
    // the long press then reads the slow password note instead of the usual summary.
    val busy = stringResource(R.string.backup_working_short)
    val busySummary = stringResource(R.string.backup_working)
    val tiles = listOf(
        SettingsActionTile(
            id = "export",
            name = stringResource(R.string.backup_export_name),
            title = stringResource(R.string.backup_export),
            icon = ImageVector.vectorResource(R.drawable.ic_export),
            value = if (working) busy else stringResource(R.string.backup_export_value),
            summary = if (working) busySummary else stringResource(R.string.backup_export_summary),
            onClick = {
                if (!working) {
                    val stamp = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"))
                    exportPicker.launch("notes-$stamp.amb")
                }
            },
        ),
        SettingsActionTile(
            id = "restore",
            name = stringResource(R.string.backup_restore_name),
            title = stringResource(R.string.backup_restore),
            icon = ImageVector.vectorResource(R.drawable.ic_restore),
            value = if (working) busy else stringResource(R.string.backup_restore_value),
            summary = if (working) busySummary else stringResource(R.string.backup_restore_summary),
            onClick = { if (!working) restorePicker.launch(arrayOf("*/*")) },
        ),
        SettingsActionTile(
            id = "notally",
            name = stringResource(R.string.notally_import_name),
            title = stringResource(R.string.notally_import),
            icon = ImageVector.vectorResource(R.drawable.ic_note),
            value = if (working) busy else stringResource(R.string.notally_import_value),
            summary = if (working) busySummary else stringResource(R.string.notally_import_summary),
            onClick = { if (!working) chooseOtherApp = true },
        ),
    )

    // No password is saved or retained: with no registry for the fields' saveable state, what is typed goes with the
    // dialog.
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) { when (val current = ask) {
        null -> Unit
        is Ask.Export -> PasswordDialog(
            title = stringResource(R.string.backup_export),
            description = stringResource(R.string.backup_password_new),
            confirmField = true,
            onDismiss = { ask = null },
        ) { password ->
            ask = null
            // https://developer.android.com/topic/architecture/data-layer#make_an_operation_live_longer_than_the_screen
            AppGraph.jobs.launch {
                val message = try {
                    val report = AppGraph.backup.writeTo(
                        current.target,
                        password.toCharArray(),
                        System.currentTimeMillis(),
                    )
                    listOfNotNull(
                        resources.getString(
                            R.string.backup_saved,
                            resources.getQuantityString(R.plurals.count_notes, report.notes, report.notes),
                            resources.getQuantityString(R.plurals.count_files, report.files, report.files),
                        ),
                        report.missing.takeIf { it > 0 }
                            ?.let { resources.getQuantityString(R.plurals.count_missing, it, it) },
                    ).joinToString(", ")
                } catch (cancel: CancellationException) {
                    // CancellationException is an Exception. Caught below it would
                    // be reported as a failure and would break the cancellation.
                    throw cancel
                } catch (e: Exception) {
                    Diagnostics.log.error("backup", "writing the backup", e)
                    resources.getString(R.string.backup_failed)
                }
                withContext(Dispatchers.Main) { toast(message) }
            }
        }
        is Ask.Restore -> PasswordDialog(
            title = stringResource(R.string.backup_restore),
            description = stringResource(R.string.backup_password_open),
            confirmField = false,
            onDismiss = { ask = null },
        ) { password ->
            ask = null
            // On the process's scope; its message counts what was left out, as NotallyX's.
            // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/utils/AndroidExtensions.kt#toMessage
            AppGraph.jobs.launch {
                val message = try {
                    val report = AppGraph.backup.restoreFrom(current.source, password.toCharArray())
                    listOfNotNull(
                        resources.getString(
                            R.string.backup_restored,
                            resources.getQuantityString(R.plurals.count_notes, report.notes, report.notes),
                            resources.getQuantityString(R.plurals.count_files, report.files, report.files),
                        ),
                        report.alreadyThere.takeIf { it > 0 }
                            ?.let { resources.getString(R.string.count_already_there, it) },
                        report.missing.takeIf { it > 0 }
                            ?.let { resources.getQuantityString(R.plurals.count_missing, it, it) },
                    ).joinToString(", ")
                } catch (cancel: CancellationException) {
                    // CancellationException is an Exception. Caught below it would
                    // be reported as a failure and would break the cancellation.
                    throw cancel
                } catch (e: Exception) {
                    // A wrong password and a damaged file look the same, on purpose.
                    Diagnostics.log.error("backup", "reading the backup", e)
                    resources.getString(R.string.restore_failed)
                }
                withContext(Dispatchers.Main) { toast(message) }
            }
        }
    } }
    return tiles
}

/**
 * What an import brought, then what it left, each only when there is some.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/utils/AndroidExtensions.kt#toMessage
 */
internal fun Resources.toMessage(importResult: ImportReport): String {
    val inserted = importResult.notes
    val duplicates = importResult.alreadyThere
    val corruptedNotes = importResult.leftOut
    return StringBuilder()
        .apply {
            val files = getQuantityString(R.plurals.count_files, importResult.files, importResult.files)
            append(getString(R.string.notally_imported, getQuantityString(R.plurals.count_notes, inserted, inserted), files))
            if (duplicates > 0) {
                append(", ")
                append(getString(R.string.count_already_there, duplicates))
            }
            if (importResult.missingFiles > 0) {
                append(", ")
                append(getQuantityString(R.plurals.count_missing, importResult.missingFiles, importResult.missingFiles))
            }
            if (corruptedNotes > 0) {
                append(", ")
                append(getQuantityString(R.plurals.count_left_out, corruptedNotes, corruptedNotes))
            }
            if (importResult.cut) {
                append("\n")
                append(getString(R.string.share_too_long))
            }
        }
        .toString()
}

/**
 * The apps notes can come from, then the intent of the choice; text files ask first for a folder or files. Notally's row
 * opens its backup at once, where theirs sends to another button. Internal so the screenshot tests draw it.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/main/fragment/settings/SettingsFragment.kt#importFromOtherApp
 * not ported: getTextId, getIconId (platform: the dialog's rows are words)
 */
@Composable
internal fun ImportFromOtherApp(onNotally: () -> Unit, onDismiss: () -> Unit, onLaunch: (ImportSource, Intent) -> Unit) {
    var folderOrFile by remember { mutableStateOf<ImportSource?>(null) }
    val selectedImportSource = folderOrFile
    if (selectedImportSource != null) {
        ChoiceDialog(
            title = stringResource(selectedImportSource.displayNameResId),
            options = listOf(0 to stringResource(R.string.folder), 1 to stringResource(R.string.files)),
            onPick = { which ->
                when (which) {
                    0 -> onLaunch(selectedImportSource, Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply { addCategory(Intent.CATEGORY_DEFAULT) })
                    1 -> onLaunch(
                        selectedImportSource,
                        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            type = "*/*"
                            addCategory(Intent.CATEGORY_OPENABLE)
                            // A Markdown file often has no type of its own.
                            putExtra(
                                Intent.EXTRA_MIME_TYPES,
                                arrayOf("text/*", "application/octet-stream") + PlainTextImporter.APPLICATION_TEXT_MIME_TYPES,
                            )
                            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                        },
                    )
                }
            },
            onDismiss = onDismiss,
        )
        return
    }
    val notallyItems = listOf(null to stringResource(R.string.import_notally))
    ChoiceDialog(
        title = stringResource(R.string.import_from),
        options = notallyItems + ImportSource.entries.map { it to stringResource(it.displayNameResId) },
        onPick = { which ->
            when (which?.mimeType) {
                null -> onNotally()
                FOLDER_OR_FILE_MIMETYPE -> folderOrFile = which
                else -> onLaunch(
                    which,
                    Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        type = which.mimeType
                        addCategory(Intent.CATEGORY_OPENABLE)
                    },
                )
            }
        },
        // The kit closes after a pick: the folder or files question then takes its place.
        onDismiss = { if (folderOrFile == null) onDismiss() },
    )
}

// Internal so the screenshot tests draw it (the dialog opens only after the system's file picker answers).
@Composable
internal fun PasswordDialog(
    title: String,
    description: String,
    confirmField: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    // The dialog as it was, its two value fields now the kit's: each field's state the kit's, read as text, and its
    // field called as Frontr's FolderDialog calls DialogNameField.
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/FolderDialog.kt#FolderDialog
    // not ported: FolderDialog (this dialog keeps its own steps; only the state and the field's call come over)
    val passwordState = rememberDialogNameState()
    val againState = rememberDialogNameState()
    val password = passwordState.text.toString()
    val again = againState.text.toString()
    val longEnough = password.length >= BackupCrypto.MIN_PASSWORD
    val matching = !confirmField || password == again
    val ready = longEnough && matching

    ZoneAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            // Centred as the kit's dialogs centre their message (ui-rules 3); the fields keep their text at the start.
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(description, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                // With a second field the keyboard's Next moves to it, the action's own default.
                DialogPasswordField(
                    state = passwordState,
                    label = stringResource(R.string.backup_password),
                    onDone = if (confirmField) null else ({ if (ready) onConfirm(password) }),
                    imeAction = if (confirmField) ImeAction.Next else ImeAction.Done,
                    modifier = Modifier.padding(top = 16.dp),
                )
                if (confirmField) {
                    DialogPasswordField(
                        state = againState,
                        label = stringResource(R.string.backup_password_again),
                        onDone = { if (ready) onConfirm(password) },
                        takeFocus = false,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                // The error's line keeps its place, as high as the longest one, so no field moves when it comes: every
                // possible line is laid out unseen and unread under the one shown.
                val short = stringResource(R.string.backup_password_short, BackupCrypto.MIN_PASSWORD)
                val mismatch = stringResource(R.string.backup_password_mismatch)
                val shown = when {
                    !longEnough && password.isNotEmpty() -> short
                    !matching && again.isNotEmpty() -> mismatch
                    else -> null
                }
                Box(modifier = Modifier.padding(top = 8.dp), contentAlignment = Alignment.TopCenter) {
                    for (line in listOfNotNull(short, mismatch.takeIf { confirmField })) {
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.alpha(0f).clearAndSetSemantics {},
                        )
                    }
                    if (shown != null) {
                        Text(
                            text = shown,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        },
        // The confirming action filled, Cancel quiet, as Frontr's FolderDialog.
        confirmButton = {
            BoldButton(onClick = { onConfirm(password) }, enabled = ready, filled = true) {
                Text(stringResource(R.string.action_continue))
            }
        },
        dismissButton = {
            QuietButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

/**
 * A password field for a dialog: the kit's DialogNameField, its outlined field the dialog's width, text and cursor
 * at the start, its [label] rising onto the outline in one line that shrinks first, focused with the keyboard open
 * when the dialog opens ([takeFocus], the first field only), the keyboard action calling [onDone] (null: the
 * action's own default, Next moving to the following field). The password's visual transformation is Material's own
 * state-based one: OutlinedSecureTextField, the OutlinedTextField of a password (the characters masked, copy and cut
 * off, the password keyboard), where the value-based field took PasswordVisualTransformation.
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/ZoneDialog.kt#DialogNameField
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/SecureTextField.kt#OutlinedSecureTextField
 * not ported: OutlinedSecureTextField (Material's, called as it is), DialogNameField's lineLimits (a secure field is
 * one line by itself), its capitalization (none in a password), its 255 characters cap (no cap on a passphrase)
 */
@Composable
private fun DialogPasswordField(
    state: TextFieldState,
    label: String,
    onDone: (() -> Unit)?,
    modifier: Modifier = Modifier,
    imeAction: ImeAction = ImeAction.Done,
    takeFocus: Boolean = true,
) {
    val requester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    // CreateDirectoryFragment's mEditText.requestFocus(): in a dialog window the first frame must pass first.
    LaunchedEffect(Unit) {
        if (!takeFocus) return@LaunchedEffect
        withFrameNanos { }
        requester.requestFocus()
        keyboard?.show()
    }
    OutlinedSecureTextField(
        // the kit's label colour, readable on the dialog's pane at its worst (DialogNameField's)
        colors = OutlinedTextFieldDefaults.colors(focusedLabelColor = focusedLabelColor()),
        state = state,
        // The kit's label: one line, shrinking first, never under ReadableMinSize, then an ellipsis.
        label = {
            val labelStyle = LocalTextStyle.current
            val labelSize = if (labelStyle.fontSize.isSpecified && labelStyle.fontSize > ReadableMinSize) labelStyle.fontSize else ReadableMinSize
            Text(
                label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(minFontSize = ReadableMinSize, maxFontSize = labelSize, stepSize = 0.5.sp)
            )
        },
        textStyle = LocalTextStyle.current.copy(textAlign = TextAlign.Start),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = imeAction),
        onKeyboardAction = onDone?.let { done -> KeyboardActionHandler { done() } },
        modifier = modifier.fillMaxWidth().focusRequester(requester)
    )
}
