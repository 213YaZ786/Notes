package com.yaz.notes.ui.notes

import com.yaz.notes.ui.component.QuietButton
import com.yaz.notes.ui.component.ZoneAlertDialog
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yaz.notes.AppGraph
import com.yaz.notes.R
import com.yaz.notes.diagnostics.Diagnostics
import com.yaz.notes.model.ExportFormat
import com.yaz.notes.model.Note
import com.yaz.notes.model.NoteExport
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Export, from the open note or from a selection on the wall.
 *
 * The file is created through the system picker, so nothing leaves the app
 * unless the person points at a place to put it, and no permission is
 * needed. One launcher per format rather than one for all, because the type
 * of file a picker creates is fixed when the launcher is built.
 *
 * The notes are read at the moment a format is chosen, not when the write
 * lands, so a note edited while the picker is open exports as it was.
 */
@Composable
fun ExportControl(visible: Boolean, notes: () -> List<Note>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var chosen by remember { mutableStateOf<Pair<ExportFormat, List<Note>>?>(null) }

    // Declared above its callers on purpose: a local function is only
    // visible after its declaration.
    fun write(target: Uri) {
        val work = chosen ?: return
        chosen = null
        val app = context.applicationContext
        // appScope, so leaving the screen does not cancel a write already
        // under way.
        AppGraph.appScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val stream = app.contentResolver.openOutputStream(target)
                        ?: error("no stream for $target")
                    stream.use { out ->
                        val body = when (work.first) {
                            ExportFormat.TXT -> NoteExport.text(work.second)
                            ExportFormat.MARKDOWN -> NoteExport.markdown(work.second)
                        }
                        out.write(body.toByteArray())
                    }
                }
                // A Toast has to be built on a thread with a looper. This
                // one runs on appScope, which is Dispatchers.Default, and
                // building it there threw and took the app down.
                withContext(Dispatchers.Main) {
                    Toast.makeText(app, R.string.export_done, Toast.LENGTH_SHORT).show()
                }
            } catch (cancel: CancellationException) {
                // CancellationException is an Exception. Caught below it
                // would be reported as a failure and would break the
                // cancellation.
                throw cancel
            } catch (e: Exception) {
                Diagnostics.log.error("export", "writing an export", e)
                withContext(Dispatchers.Main) {
                    Toast.makeText(app, R.string.export_failed, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val txt = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ExportFormat.TXT.mimeType),
    ) { uri -> if (uri != null) write(uri) else chosen = null }

    val markdown = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ExportFormat.MARKDOWN.mimeType),
    ) { uri -> if (uri != null) write(uri) else chosen = null }

    if (!visible) return

    ZoneAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.export_title)) },
        // The kit's QuietButton for the only button, which closes, as Frontr's FolderDialog closes.
        confirmButton = {
            QuietButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
        // Each format a QuietButton the dialog's width, centred, as FolderDialog's New folder: a tap on a word that
        // had no zone of its own (ui-rules 4) is now the kit's button.
        // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/FolderDialog.kt#FolderDialog
        // not ported: FolderDialog (its Column and QuietButton taken here, its folders and name step are not export's)
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (format in ExportFormat.entries) {
                    QuietButton(
                        onClick = {
                            val list = notes()
                            chosen = format to list
                            onDismiss()
                            val stamp = LocalDate.now()
                                .format(DateTimeFormatter.ofPattern("yyyyMMdd"))
                            val name = NoteExport.fileName(list, format, stamp)
                            when (format) {
                                ExportFormat.TXT -> txt.launch(name)
                                ExportFormat.MARKDOWN -> markdown.launch(name)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(text = stringResource(formatLabel(format)), textAlign = TextAlign.Center)
                    }
                }
            }
        },
    )
}

private fun formatLabel(format: ExportFormat): Int = when (format) {
    ExportFormat.TXT -> R.string.export_txt
    ExportFormat.MARKDOWN -> R.string.export_markdown
}
