package com.yaz.notes.diagnostics

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yaz.notes.BuildConfigInfo
import com.yaz.notes.R
import com.yaz.notes.navigation.LocalReadableInset
import com.yaz.notes.ui.component.BoldButton
import com.yaz.notes.ui.component.FloatingFrame
import com.yaz.notes.ui.component.FloatingTop
import com.yaz.notes.ui.component.PageGutter
import com.yaz.notes.ui.glass.LocalGlass
import java.time.ZoneId

/**
 * The log of errors, for reporting a problem. "Diagnostics" bare and pinned at the top, no bar and no back arrow
 * (the system back returns to Settings, NotesRoot's BackHandler); the log scrolls under the title and fades out
 * (FloatingFrame's softEdge, as Settings), its actions the first row of the list, Clear in the error colour.
 * As Frontr's SearchScreen: the list a LazyColumn on listState, its content padded by the readable inset and the
 * header's padding, its first row the page's controls (item "field" there, "actions" here), one line for a state
 * (the hint) centred under it, then the rows.
 * Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/search/SearchScreen.kt#SearchScreen
 * not ported: SearchScreen's view model, downloader and settings, FloatingTopBar and its scroll behaviour (the bare
 * pinned FloatingTop instead, the user 2026-12-02), GlassSearchField and its Clear, the media viewer, the count of
 * results and the PostCards (Frontr's search of saved posts, which Diagnostics has none of).
 */
@Composable
fun DiagnosticsScreen() {
    val context = LocalContext.current
    var entries by remember { mutableStateOf(Diagnostics.log.snapshot()) }
    val refresh = { entries = Diagnostics.log.snapshot() }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri -> if (uri != null) saveTo(context, uri) }

    val listState = rememberLazyListState()
    FloatingFrame(
        bottom = 0.dp,
        scroll = listState,
        softEdge = true,
        top = { FloatingTop(stringResource(R.string.diagnostics_title)) },
    ) { padding ->
        // One line, only for a state: nothing logged.
        val hint = if (entries.isEmpty()) stringResource(R.string.diagnostics_empty) else null
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            // Horizontal padding rather than a narrower list, so a drag in the margins of a wide window scrolls
            // too; the list starts 16 dp under the title, as Settings' sections.
            contentPadding = PaddingValues(
                start = LocalReadableInset.current,
                end = LocalReadableInset.current,
                top = padding.calculateTopPadding() + 16.dp,
            ),
        ) {
            // The actions are the first row of the list, centred, wrapping on a narrow phone or at 200 %.
            item(key = "actions") {
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = PageGutter),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BoldButton(onClick = refresh) { Text(stringResource(R.string.action_refresh)) }
                    BoldButton(onClick = { copyAll(context) }) { Text(stringResource(R.string.action_copy_all)) }
                    BoldButton(onClick = { saveLauncher.launch(FILE_NAME) }) { Text(stringResource(R.string.action_save_txt)) }
                    // Clear wipes the log: the destructive one, in the error colour.
                    BoldButton(onClick = {
                        Diagnostics.log.clear()
                        refresh()
                    }) {
                        Text(stringResource(R.string.action_clear), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (hint != null) {
                item(key = "status") {
                    Text(
                        hint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                    )
                }
            }
            val zone = ZoneId.systemDefault()
            // Lines set apart by space, never a separator line.
            items(entries.asReversed()) { entry ->
                Text(
                    text = DiagnosticLog.formatEntry(entry, zone),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = if (entry.level == Level.INFO) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        LocalGlass.current?.errorTint ?: MaterialTheme.colorScheme.error
                    },
                    modifier = Modifier.padding(horizontal = PageGutter, vertical = 8.dp),
                )
            }
            item(key = "bottom") { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
        }
    }
}

private const val FILE_NAME = "notes-diagnostics.txt"

private fun exportText(): String = Diagnostics.log.export(BuildConfigInfo.header())

private fun copyAll(context: Context) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("Notes diagnostics", exportText()))
    // Android 13 and later show their own confirmation.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(context, R.string.diagnostics_copied, Toast.LENGTH_SHORT).show()
    }
}

private fun saveTo(context: Context, uri: Uri) {
    val appContext = context.applicationContext
    val text = exportText()
    Diagnostics.io.execute {
        val ok = try {
            appContext.contentResolver.openOutputStream(uri, "wt")?.use { stream ->
                stream.write(text.toByteArray(Charsets.UTF_8))
                true
            } ?: false
        } catch (e: Exception) {
            Diagnostics.log.error("diagnostics", "saving log", e)
            false
        }
        appContext.mainExecutor.execute {
            val message = if (ok) R.string.diagnostics_saved else R.string.diagnostics_save_failed
            Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
        }
    }
}
