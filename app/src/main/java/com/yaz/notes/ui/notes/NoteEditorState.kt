package com.yaz.notes.ui.notes

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yaz.notes.R
import com.yaz.notes.crypto.AttachmentStore
import com.yaz.notes.data.NoteRepository
import com.yaz.notes.diagnostics.Diagnostics
import com.yaz.notes.model.Attachment
import com.yaz.notes.model.AttachmentKind
import com.yaz.notes.model.ListItem
import com.yaz.notes.model.Note
import com.yaz.notes.model.NoteColor
import com.yaz.notes.model.NoteType
import com.yaz.notes.model.TextSpan
import com.yaz.notes.model.TextSpans
import com.yaz.notes.ui.media.ImageLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Everything the editor keeps about one note, in one plain holder that the screen retains: a turn of the screen or
 * the app lock gives the same object back, its text, undo and cursor with it. It holds no Activity, only the
 * application's context, and writes on [scope], which outlives the screen.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/runtime/runtime-retain/src/commonMain/kotlin/androidx/compose/runtime/retain/Retain.kt#retain
 * https://developer.android.com/topic/architecture/data-layer#make_an_operation_live_longer_than_the_screen
 * not ported: retain (platform: the library's own function, called by NoteEditorScreen)
 * not ported: alities (platform: a word of the guide's page, no code)
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal class NoteEditorState(
    private val noteId: Long,
    newType: NoteType,
    private val repository: NoteRepository,
    private val attachmentStore: AttachmentStore,
    private val scope: CoroutineScope,
    private val application: Context,
    private val pictureLimit: Int = AttachmentStore.MAX_READ,
) {
    var loaded by mutableStateOf(noteId == 0L)
        private set
    private var original by mutableStateOf(Note(type = newType))

    var title by mutableStateOf("")
    // The body state carries its selection, because styling applies to whatever is
    // selected and the field is the only place that knows. State-based text field, as
    // Compose's guide on migrating to it (androidx compose foundation text/input/TextFieldState.kt).
    val bodyState = TextFieldState()
    var spans by mutableStateOf(emptyList<TextSpan>())
    // A style asked for with nothing selected, waiting for the next
    // characters. -1 means nothing is waiting.
    var pending by mutableStateOf(-1)

    // Spans follow the text in the same edit, as the field commits it.
    // Port of androidx text/input/InputTransformation.kt (originalText against
    // asCharSequence() in TextFieldBuffer), replacing the old onValueChange that
    // compared the previous and the next TextFieldValue.
    // https://android.googlesource.com/platform/frameworks/support/+/refs/heads/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/text/input/InputTransformation.kt#transformInput
    // not ported: transformInput (platform: the interface's one method, which the lambda below implements)
    // Edits made in code (loading the note) do not pass through it.
    val spansFollowText = InputTransformation {
        val before = originalText
        val after = asCharSequence()
        if (!before.contentEquals(after)) {
            spans = TextSpans.afterEdit(spans, before.toString(), after.toString(), pending)
            pending = -1
        }
    }

    // The creation date is the note's own, editable in place. While the
    // field has the focus it holds whatever is being typed, which is often
    // not a date yet, so the moment itself only moves when the text parses.
    // A new note is dated the moment it is opened, so the date zone is never
    // empty and the note never starts flush against the top of the screen.
    var createdAt by mutableStateOf(if (noteId == 0L) System.currentTimeMillis() else 0L)
    var dateText by mutableStateOf("")
    var editingDate by mutableStateOf(false)
    var color by mutableStateOf(NoteColor.DEFAULT)
    var pinned by mutableStateOf(false)
    var type by mutableStateOf(newType)
    val items = mutableStateListOf<ListItem>()
    val attachments = mutableStateListOf<Attachment>()

    // The bars open over the note.
    var showStyles by mutableStateOf(false)
    var showExport by mutableStateOf(false)

    // The identifier the note ends up with. A picture cannot be attached to
    // a note that does not exist yet, so adding one saves it first.
    var savedId by mutableStateOf(noteId)
        private set
    // What is already on disk, identifier stripped, so an autosave that would
    // rewrite the same thing is skipped.
    var lastWritten by mutableStateOf<Note?>(null)
        private set
    private val saveLock = Mutex()

    /** True once the page is to close: the note is stored and moved, or given up by the user. */
    var closed by mutableStateOf(false)
        private set

    /** The note could not be written while leaving: the page stays and asks. */
    var unsaved by mutableStateOf(false)
        private set
    private var leaving = false

    // Left for good: nothing writes this note any more.
    private var gone = false
    private var failed = false

    // Ends with the load, so a picture picked before it waits for the note.
    private val ready = CompletableDeferred<Unit>().apply { if (noteId == 0L) complete(Unit) }

    /** Reads the note once. A note gone from the database leaves a new note's page. */
    suspend fun load() {
        if (loaded) return
        val note = try {
            repository.getNote(noteId)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            Diagnostics.log.error("editor", "reading the note", e)
            say(R.string.note_not_opened)
            ready.complete(Unit)
            return
        }
        if (note != null) {
            original = note
            title = note.title
            // The text goes in with the cursor at 0, as TextFieldValue(note.body) did.
            // TextFieldState.edit is a code edit: it bypasses the InputTransformation,
            // so the load is not a user edit. Undo history cleared so undo cannot
            // return to the empty field (androidx text/input/TextFieldState.kt, UndoState).
            bodyState.edit {
                replace(0, length, note.body)
                placeCursorBeforeCharAt(0)
            }
            bodyState.undoState.clearHistory()
            spans = note.spans
            color = note.color
            createdAt = note.createdAt
            pinned = note.pinned
            type = note.type
            items.clear()
            items.addAll(note.items)
            attachments.clear()
            attachments.addAll(note.attachments)
            savedId = note.id
            lastWritten = note.copy(id = 0L)
        } else {
            savedId = 0L
            createdAt = System.currentTimeMillis()
        }
        loaded = true
        ready.complete(Unit)
    }

    /** The note as it stands on screen. */
    fun current(): Note = Note(
        id = savedId,
        type = type,
        folder = original.folder,
        color = color,
        title = title,
        body = bodyState.text.toString(),
        spans = spans,
        items = items.toList(),
        labels = original.labels,
        attachments = attachments.toList(),
        reminders = original.reminders,
        pinned = pinned,
        createdAt = createdAt,
        modifiedAt = original.modifiedAt,
        deletedAt = original.deletedAt,
    )

    // Every write goes through this one function, under a lock. Without the
    // lock, two writes that overlap while the note still has no identifier
    // would each insert a row, and one note would become two.
    suspend fun store(note: Note, force: Boolean = false): Boolean = saveLock.withLock { write(note, force) }

    // Under saveLock. Not cancellable: an autosave overtaken by the next keystroke after its insert would lose the
    // identifier, and the next write would insert the note again.
    // https://developer.android.com/topic/architecture/data-layer#expose-errors
    private suspend fun write(note: Note, force: Boolean): Boolean {
        // Nothing before the load: the blank page would replace the note.
        if (!loaded || gone) return true
        // A note opened and left as it was keeps its date and its place in
        // the list: written only when modified, as NotallyX's
        // EditActivity.checkSave (isModified) does (github.com/Crustack/NotallyX).
        if (!force && note.copy(id = 0L) == lastWritten) return true
        return withContext(NonCancellable) {
            try {
                val target = if (savedId != 0L) note.copy(id = savedId) else note
                val id = repository.save(target, force)
                if (id > 0) {
                    savedId = id
                    lastWritten = target.copy(id = 0L)
                }
                failed = false
                true
            } catch (e: Exception) {
                Diagnostics.log.error("editor", "saving the note", e)
                if (!failed) say(R.string.note_not_saved)
                failed = true
                false
            }
        }
    }

    /**
     * NotallyX's finish: the note is saved, then the page closes; on [scope], so it ends even if the screen goes.
     * When the write fails the page stays and asks.
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/note/EditActivity.kt#finish
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/note/EditActivity.kt#checkSave
     * not ported: deleteBaseNote (in app/src/main/java/com/yaz/notes/data/NoteRepository.kt#save)
     * not ported: checkBackupOnSave (platform: no automatic backup here)
     */
    fun leave() = finish(move = null)

    fun archive() = finish { repository.archive(listOf(it)) }

    fun trash() = finish { repository.moveToTrash(listOf(it)) }

    private fun finish(move: (suspend (Long) -> Unit)?) {
        if (leaving || closed) return
        leaving = true
        scope.launch(Dispatchers.Main.immediate) {
            val done = saveLock.withLock {
                val saved = write(current(), force = false)
                val moved = saved && (move == null || savedId <= 0L || moved(move))
                if (moved) gone = true
                moved
            }
            if (done) {
                closed = true
            } else if (move == null) {
                unsaved = true
            } else {
                say(R.string.note_not_saved)
            }
            leaving = false
        }
    }

    private suspend fun moved(move: suspend (Long) -> Unit): Boolean = try {
        move(savedId)
        true
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (e: Exception) {
        Diagnostics.log.error("editor", "moving the note", e)
        false
    }

    /** The user leaves a note that cannot be written. */
    fun giveUp() {
        unsaved = false
        gone = true
        closed = true
    }

    fun stay() {
        unsaved = false
    }

    fun addPicture(uri: Uri) {
        scope.launch(Dispatchers.Main.immediate) {
            ready.await()
            try {
                saveLock.withLock {
                    if (gone) return@withLock
                    check(loaded) { "the note was not read" }
                    val stored = withContext(Dispatchers.IO) {
                        application.contentResolver.openInputStream(uri)?.use { input -> attachmentStore.write(input) }
                    } ?: error("the picture could not be opened")
                    // Past what the app reads back, it could never be shown: not kept, and said.
                    if (attachmentStore.plaintextSize(stored) > pictureLimit) {
                        attachmentStore.delete(stored)
                        say(R.string.attachment_too_big)
                        return@withLock
                    }
                    try {
                        // The note must exist before a row can point at the file.
                        if (savedId == 0L && !write(current(), force = true)) {
                            attachmentStore.delete(stored)
                            return@withLock
                        }
                        val attachment = Attachment(
                            kind = AttachmentKind.IMAGE,
                            fileName = stored,
                            mimeType = application.contentResolver.getType(uri) ?: "image/jpeg",
                            sizeBytes = attachmentStore.sizeOf(stored),
                            createdAt = System.currentTimeMillis(),
                        )
                        val rowId = repository.addAttachment(savedId, attachment, attachments.size)
                        attachments.add(attachment.copy(id = rowId))
                    } catch (e: Exception) {
                        // No row points at the file: it goes.
                        attachmentStore.delete(stored)
                        throw e
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                Diagnostics.log.error("media", "adding a picture", e)
                say(R.string.attachment_failed)
            }
        }
    }

    fun removeAttachment(attachment: Attachment) {
        attachments.remove(attachment)
        scope.launch(Dispatchers.Main.immediate) {
            try {
                saveLock.withLock {
                    val file = repository.removeAttachment(attachment.id) ?: return@withLock
                    ImageLoader.forget(file)
                    attachmentStore.delete(file)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                Diagnostics.log.error("media", "removing a picture", e)
                if (attachment !in attachments) attachments.add(attachment)
                say(R.string.note_not_saved)
            }
        }
    }

    private fun say(message: Int) {
        scope.launch(Dispatchers.Main) { Toast.makeText(application, message, Toast.LENGTH_SHORT).show() }
    }
}
