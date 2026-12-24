package com.yaz.notes.ui.notes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yaz.notes.R
import com.yaz.notes.data.NoteRepository
import com.yaz.notes.model.Folder
import com.yaz.notes.model.Note
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The last move to the trash, the archive or back, kept for a few seconds so Undo can take it back: Dialer's
 * UndoDelete, the move done at once. A second move replaces the first.
 * https://raw.githubusercontent.com/213YaZ786/Dialer/main/app/src/main/java/com/yaz/dialer/feature/recents/UndoDelete.kt#UndoDelete
 * not ported: delete, hidden (platform: the move is done at once)
 */
class NoteMoves(private val scope: CoroutineScope) {
    /** The move the bar can take back: the notes as they were and where they went; null when the bar is down. */
    var waiting by mutableStateOf<Moved?>(null)
        private set

    private var timer: Job? = null

    class Moved(val repository: NoteRepository, val notes: List<Note>, val folderTo: Folder)

    fun offer(repository: NoteRepository, notes: List<Note>, folderTo: Folder) {
        if (notes.isEmpty()) return
        commit()
        waiting = Moved(repository, notes, folderTo)
        timer = scope.launch(Dispatchers.Main) {
            delay(UNDO_MS)
            commit()
        }
    }

    suspend fun undo() {
        timer?.cancel()
        val moved = waiting ?: return
        waiting = null
        moved.repository.moveBaseNotes(moved.notes)
    }

    /** The move stays (a second move, the bar's time). */
    fun commit() {
        timer?.cancel()
        waiting = null
    }

    private companion object {
        const val UNDO_MS = 5000L
    }
}

/**
 * NotallyX's moveNotes: the notes go to [folderTo] at once, then Undo is offered with the folders they came from.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/main/ModelFolderObserver.kt#moveNotes
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 * not ported: setLoading, isLoading (platform: no action mode here)
 * not ported: Snackbar (in app/src/main/java/com/yaz/notes/ui/notes/UndoPane.kt#UndoPane)
 */
internal suspend fun NoteMoves.moveNotes(
    model: NoteRepository,
    selectedNotes: List<Note>,
    folderTo: Folder,
) {
    if (selectedNotes.isEmpty()) return
    val ids = selectedNotes.map { it.id }
    when (folderTo) {
        Folder.ARCHIVED -> model.archive(ids)
        Folder.DELETED -> model.moveToTrash(ids)
        Folder.NOTES -> model.restore(ids)
    }
    offer(model, selectedNotes, folderTo)
}

// NotallyX's movedToResId: what was done to the notes moved, with their number when there are several.
// https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/UiExtensions.kt#movedToResId
internal fun Folder.movedToResId(): Int {
    return when (this) {
        Folder.DELETED -> R.plurals.deleted_selected_notes
        Folder.ARCHIVED -> R.plurals.archived_selected_notes
        Folder.NOTES -> R.plurals.restored_selected_notes
    }
}
