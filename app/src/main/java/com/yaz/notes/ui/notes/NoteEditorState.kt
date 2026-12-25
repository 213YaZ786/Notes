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
import com.yaz.notes.backup.extractListItems
import com.yaz.notes.backup.findListSyntaxRegex
import com.yaz.notes.core.SharedNote
import com.yaz.notes.core.security.MediaCheck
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
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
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
            // The state still holds the text before this edit: both sides of the step are read from the buffer.
            val stateBefore = getState().copy(body = before.toString(), selection = originalSelection)
            spans = TextSpans.afterEdit(spans, stateBefore.body, after.toString(), pending)
            pending = -1
            val stateAfter = stateBefore.copy(body = after.toString(), selection = selection, spans = spans)
            val typing = typingOperation(stateBefore.body, stateAfter.body, stateBefore.selection, stateAfter.selection)
            changeHistory.record(Change(stateBefore, stateAfter, FIELD_BODY, typing, ::setState))
        }
    }

    /** One history over the whole note's content, retained with it. */
    val changeHistory = ChangeHistory()

    // NotallyX's getState: what one step of the history holds.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListManager.kt#getState
    // not ported: getFocusedPositionAndCursor (platform: the body's selection is the state's own)
    private fun getState(): NoteContent =
        NoteContent(title, bodyState.text.toString(), bodyState.selection, spans, lines.cloneList(), lines.focusedItem, type)

    // Text, styles, lines, cursor and type go back together, by a code edit, which the InputTransformation does not see.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListManager.kt#setState
    // not ported: focusItem (in app/src/main/java/com/yaz/notes/ui/notes/ListManager.kt#focusRequest)
    private fun setState(state: NoteContent) {
        title = state.title
        spans = state.spans
        type = state.type
        pending = -1
        lines.submitList(state.items, state.focusedItem)
        bodyState.edit {
            if (!asCharSequence().contentEquals(state.body)) replace(0, length, state.body)
            selection = state.selection
        }
        bodyState.undoState.clearHistory()
    }

    // A text typed outside the body, the title ([position] FIELD_TITLE) or a line.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListManager.kt#changeText
    // not ported: endSearch (platform: no search here)
    fun changeText(position: Int, value: String) {
        if (position != FIELD_TITLE) return lines.changeText(position, value)
        val stateBefore = getState()
        val old = title
        title = value
        val typing = typingOperation(old, value)
        if (typing != null) changeHistory.record(Change(stateBefore, getState(), position, typing, ::setState))
    }

    // A style put on or taken off: a step of its own, recorded as a change of text is.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListManager.kt#changeText
    fun changeStyles(styled: List<TextSpan>) {
        if (spans == styled) return
        val stateBefore = getState()
        spans = styled
        changeHistory.record(Change(stateBefore, getState(), FIELD_NONE, null, ::setState))
    }

    /** The checklist's lines, each change a step of the history. */
    val lines: ListManager = ListManager(::getState, ::setState, changeHistory)

    /**
     * NotallyX's convertTo: a note's lines made a list's, read as a list's text is (ticks, marks, indents), or a list's
     * lines one under the other as a note's text. One step of the history, which brings back the styles, the ticks and
     * the indents; saved as any change is. Labels and pictures stay.
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/viewmodel/edit/NoteModel.kt#convertTo
     * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
     */
    fun convertTo(noteType: NoteType) {
        if (type == noteType) return
        lines.finishMove()
        val stateBefore = getState()
        when (noteType) {
            NoteType.NOTE -> {
                val body = lines.items.joinToString(separator = "\n") { it.body }
                bodyState.edit {
                    replace(0, length, body)
                    placeCursorBeforeCharAt(0)
                }
                lines.init(emptyList())
            }
            NoteType.LIST -> {
                val text = bodyState.text.toString()
                val listSyntaxRegex = text.findListSyntaxRegex(checkContains = true, plainNewLineAllowed = true)
                if (listSyntaxRegex != null) {
                    lines.init(text.extractListItems(listSyntaxRegex))
                } else {
                    lines.init(text.lines().map { itemText -> ListItem(itemText) })
                }
                bodyState.edit { replace(0, length, "") }
            }
        }
        spans = emptyList()
        pending = -1
        type = noteType
        bodyState.undoState.clearHistory()
        changeHistory.record(Change(stateBefore, getState(), FIELD_NONE, null, ::setState))
    }

    // A line on the move is put down first.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/utils/changehistory/ChangeHistory.kt#undo
    fun undo() {
        lines.finishMove()
        if (changeHistory.canUndo) changeHistory.undo()
    }

    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/utils/changehistory/ChangeHistory.kt#redo
    fun redo() {
        lines.finishMove()
        if (changeHistory.canRedo) changeHistory.redo()
    }

    // Find in the note: the pane's words, what they found (position, start, end: FIELD_TITLE, FIELD_BODY or a
    // line's number) and the one shown. Here, so that a turn of the screen keeps them.
    var searching by mutableStateOf(false)
        private set
    var searchQuery by mutableStateOf("")
        private set
    var searchResults by mutableStateOf(emptyList<Triple<Int, Int, Int>>())
        private set
    var resultPos by mutableStateOf(0)
        private set

    /** Counts the times another result is to be brought into view. */
    var resultStep by mutableStateOf(0)
        private set

    /** The pane was opened by hand and waits for the keyboard. */
    var askKeyboard by mutableStateOf(false)

    // Words that came from the wall's search match at a word's start, as there; words typed in the note, anywhere.
    private var wordStart = false
    private var searched = ""

    /**
     * NotallyX's startSearch; [query] is what a note opened from a search starts with, then without the keyboard.
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/note/EditActivity.kt#startSearch
     * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
     * not ported: nextMenuItem, prevMenuItem, setNavigationIcon (in app/src/main/java/com/yaz/notes/ui/notes/NoteEditorScreen.kt#SearchPanel)
     * not ported: setControlsContrastColorForAllViews (platform: the pane takes the theme)
     */
    fun startSearch(query: String = "") {
        searching = true
        searchQuery = query
        wordStart = query.isNotEmpty()
        askKeyboard = query.isEmpty()
        searchResults = emptyList()
        resultPos = 0
        searched = ""
    }

    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/note/EditActivity.kt#endSearch
    // not ported: resetToolbars, navigationIcon (platform: the dock takes its place back)
    // not ported: setControlsContrastColorForAllViews (platform: the pane takes the theme)
    fun endSearch() {
        searching = false
        searchQuery = ""
        searchResults = emptyList()
    }

    // The search field's text changed, as NotallyX's listener on EnterSearchKeyword.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/note/EditActivity.kt#L693-L700
    fun changeSearch(query: String) {
        if (searchQuery == query) return
        searchQuery = query
        wordStart = false
    }

    // NotallyX's previous and next of startSearch, round from one end to the other.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/note/EditActivity.kt#L464-L482
    fun previousResult() {
        val pos = resultPos
        if (searchResults.isEmpty()) return
        if (pos > 0) setResultPos(pos - 1) else setResultPos(searchResults.size - 1)
    }

    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/note/EditActivity.kt#L464-L482
    fun nextResult() {
        val pos = resultPos
        if (searchResults.isEmpty()) return
        if (pos < searchResults.size - 1) setResultPos(pos + 1) else setResultPos(0)
    }

    // Each choice of a result brings it into view, the only one included.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/note/EditActivity.kt#L464-L482
    @JvmName("selectResultPos")
    private fun setResultPos(pos: Int) {
        resultPos = pos
        resultStep++
    }

    /**
     * NotallyX's updateSearchResults: the results read again, the place among them kept. Another word is brought into
     * view; a change of the note under the same word moves nothing.
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/note/EditActivity.kt#updateSearchResults
     * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
     * not ported: searchJob, cancel, lifecycleScope (platform: collectLatest cancels the one before)
     */
    suspend fun updateSearchResults(query: String) {
        val amountBefore = searchResults.size
        val texts = listOf(FIELD_TITLE to title) +
            if (type == NoteType.NOTE) {
                listOf(FIELD_BODY to bodyState.text.toString())
            } else {
                // In the order they are read on the page, the ticked ones last when they go last.
                val positions = lines.cloneList().withIndex().associate { (position, item) -> item.id to position }
                (lines.shown.first + lines.shown.second).mapNotNull { item -> positions[item.id]?.let { it to item.body } }
            }
        val results = highlightSearchResults(query, texts, wordStart)
        searchResults = results
        val amount = results.size
        if (amount > 0) {
            val pos = when {
                amountBefore < 1 -> 0
                resultPos >= amount -> amount - 1
                else -> resultPos
            }
            if (amountBefore < 1 || query != searched) setResultPos(pos) else resultPos = pos
            searched = query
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
    val items: List<ListItem> get() = lines.items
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

    // Left for good: only a picture still being read may write this note, once, if it was never written.
    private var gone = false

    // The user gave the note up, or archived or trashed it before it was ever written: no picture goes into it.
    private var dropped = false

    // NotallyX's attachmentMutex: the pictures one at a time, in the order asked.
    private val attachmentMutex = Mutex()

    // The reads of a share's pictures, which leaving the page waits for.
    private var sharedPictures = emptyList<Job>()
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
            lines.init(note.items)
            attachments.clear()
            attachments.addAll(note.attachments)
            changeHistory.reset()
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
        items = items,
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
        if (!loaded || (gone && !force)) return true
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

    /** [moved] is told the note as it was, so the wall can offer to bring it back. */
    fun archive(then: (Note) -> Unit = {}) = finish(then) { repository.archive(listOf(it)) }

    fun trash(then: (Note) -> Unit = {}) = finish(then) { repository.moveToTrash(listOf(it)) }

    // [then] is told the note as it was, so the wall can offer to bring it back.
    private fun finish(then: (Note) -> Unit = {}, move: (suspend (Long) -> Unit)?) {
        if (leaving || closed) return
        leaving = true
        lines.finishMove()
        scope.launch(Dispatchers.Main.immediate) {
            // Android takes a share's read permission back with the activity (cleanUp's removeUriPermissionsLocked),
            // which ends with this page: the text saved at once, the page is not left until the shared pictures are
            // read, ten seconds at most, the guide's timeout. The reads are joined, never cancelled; what is typed
            // meanwhile is saved by the write below.
            // https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/master/services/core/java/com/android/server/wm/ActivityRecord.java#removeUriPermissionsLocked
            // https://raw.githubusercontent.com/Kotlin/kotlinx.coroutines/master/docs/topics/coroutines-cancellation.md#withTimeoutOrNull
            // not ported: removeUriPermissionsLocked (platform: Android's own server)
            // not ported: slowOperation, fastOperation, main (platform: the guide's own operations)
            if (sharedPictures.any { !it.isCompleted }) {
                store(current())
                withTimeoutOrNull(10.seconds) { sharedPictures.joinAll() }
            }
            val done = saveLock.withLock {
                val saved = write(current(), force = false)
                val ended = saved && (move == null || savedId <= 0L || moved(move))
                if (ended) gone = true
                if (ended && move != null && savedId <= 0L) dropped = true
                ended
            }
            if (done) {
                if (move != null && savedId > 0L) then(original.copy(id = savedId))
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
        dropped = true
        closed = true
    }

    fun stay() {
        unsaved = false
    }

    /**
     * NotallyX's handleSharedNote: a new note filled with what was shared, then written as any note is.
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/note/EditActivity.kt#handleSharedNote
     * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
     * not ported: findWebUrls, setSpan, URLSpan (platform: no link spans here)
     * not ported: addFiles (platform: pictures and text only)
     */
    fun handleSharedNote(baseNote: SharedNote) {
        title = baseNote.title
        bodyState.edit {
            replace(0, length, baseNote.text)
            placeCursorBeforeCharAt(0)
        }
        bodyState.undoState.clearHistory()
        sharedPictures = baseNote.images.map { addPicture(it, shared = true) }
    }

    /**
     * NotallyX's addFiles: the file is read in first, outside the note's lock, then only its row goes in under it, so
     * a slow provider holds neither the save nor the page. [attachmentMutex] takes the pictures one after another, in
     * the order sent. A page left, archived or trashed meanwhile still gets its picture; a note given up does not.
     * [shared]: sent by another app, so kept only if its first bytes are a picture's, whatever it says it is.
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/viewmodel/edit/NoteModel.kt#addFiles
     * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
     * not ported: AddFilesProgress, FileError (platform: one picture per call)
     * The sealed file's name is kept in a variable and a file no row points at released in the finally, as the
     * coroutines guide's ScreenWithFileContents does its reader. The read is not cancellable too: the store's write
     * returns the name from a block of its own, which a cancellation would lose.
     * https://raw.githubusercontent.com/Kotlin/kotlinx.coroutines/master/docs/topics/coroutines-cancellation.md#ScreenWithFileContents
     * (Apache-2.0, JetBrains)
     * not ported: displayFile, updateUi, addOneLineToUi, leaveScreen (platform: the guide's own screen)
     */
    fun addPicture(uri: Uri, shared: Boolean = false): Job {
        return scope.launch(Dispatchers.Main.immediate) {
            ready.await()
            var stored: String? = null
            var attached = false
            try {
                attachmentMutex.withLock {
                    if (dropped) return@withLock
                    check(loaded) { "the note was not read" }
                    // Of a shared one, only what its bytes told: a picture.
                    var mimeType = "image/*"
                    withContext(NonCancellable + Dispatchers.IO) {
                        // The kit's reading of the first bytes, never the sender's word.
                        if (shared && MediaCheck.kind(application, uri) != MediaCheck.Kind.IMAGE) error("not a picture")
                        if (!shared) mimeType = application.contentResolver.getType(uri) ?: "image/jpeg"
                        stored = application.contentResolver.openInputStream(uri)?.use { input ->
                            attachmentStore.write(input, pictureLimit.toLong())
                        } ?: error("the picture could not be opened")
                    }
                    val fileName = checkNotNull(stored)
                    saveLock.withLock {
                        if (dropped) return@withLock
                        withContext(NonCancellable) {
                            // The note must exist before a row can point at the file, even once its page has closed.
                            if (savedId == 0L && !write(current(), force = true)) return@withContext
                            val attachment = Attachment(
                                kind = AttachmentKind.IMAGE,
                                fileName = fileName,
                                mimeType = mimeType,
                                sizeBytes = attachmentStore.sizeOf(fileName),
                                createdAt = System.currentTimeMillis(),
                            )
                            val rowId = repository.addAttachment(savedId, attachment, attachments.size)
                            attached = true
                            attachments.add(attachment.copy(id = rowId))
                        }
                    }
                }
            } catch (e: AttachmentStore.PastLimitException) {
                // Past what the app reads back, it could never be shown: stopped there, not kept, and said.
                say(R.string.attachment_too_big)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                // The kind of failure alone: its message may hold the sender's address of the file.
                Diagnostics.log.error("media", "adding a picture: ${e.javaClass.simpleName}")
                say(R.string.attachment_failed)
            } finally {
                // No row points at the file (a failure, a cancellation, the note given up or deleted): it goes.
                val unused = stored
                if (!attached && unused != null) withContext(NonCancellable) { attachmentStore.delete(unused) }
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
