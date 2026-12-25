package com.yaz.notes.data

import android.content.Context
import com.yaz.notes.R
import com.yaz.notes.crypto.AttachmentStore
import com.yaz.notes.data.db.NoteRows
import com.yaz.notes.data.db.NotesDatabase
import com.yaz.notes.data.db.AttachmentEntity
import com.yaz.notes.data.db.LabelEntity
import com.yaz.notes.model.Attachment
import com.yaz.notes.model.Folder
import com.yaz.notes.model.FtsQuery
import com.yaz.notes.model.ListItem
import com.yaz.notes.model.Note
import com.yaz.notes.model.NoteColor
import com.yaz.notes.model.NoteRules
import com.yaz.notes.model.NoteType
import com.yaz.notes.ui.notes.findAllOccurrences
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * The only door to the notes. Screens never see an entity.
 * Every call is main safe: Room moves the work to its own threads.
 */
class NoteRepository(
    database: NotesDatabase,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val notes = database.notes()
    private val labels = database.labels()

    // Reading

    fun observeFolder(folder: Folder): Flow<List<Note>> =
        notes.observeFolder(folder.name).map { rows -> rows.map { it.toModel() } }

    fun observeLabel(label: String): Flow<List<Note>> =
        notes.observeLabel(label).map { rows -> rows.map { it.toModel() } }

    fun observeNote(id: Long): Flow<Note?> =
        notes.observeNote(id).map { row -> row?.toModel() }

    suspend fun getNote(id: Long): Note? = notes.getNote(id)?.toModel()

    /**
     * Notes of the place shown matching every word typed, as prefixes: from the notes without a label, the notes and
     * the archive; with a label, that label outside the trash; from the archive or the trash, that place only.
     */
    fun search(text: String, folder: Folder = Folder.NOTES, label: String? = null): Flow<List<Note>> =
        getSearchResults(text.trim(), folder, label)

    /**
     * Quillpad's getSearchResults: a note is found by its words or by a label whose name holds what is typed. The
     * words are matched by the database's index; the names here, folded the same way.
     * https://raw.githubusercontent.com/quillpad/quillpad/master/app/src/main/java/org/qosp/notes/ui/search/SearchViewModel.kt#getSearchResults
     * (GPL-3.0, Quillpad's authors)
     * not ported: isList, taskList, content, title (platform: the database's full text index matches them)
     * not ported: attachments' description, notebooks (platform: Notes has neither of them)
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun getSearchResults(searchKey: String, folder: Folder, label: String?): Flow<List<Note>> {
        val match = FtsQuery.build(searchKey) ?: return flowOf(emptyList())
        val folders = if (folder == Folder.NOTES) listOf(Folder.NOTES, Folder.ARCHIVED) else listOf(folder)
        fun String.matches(): Boolean = findAllOccurrences(searchKey).isNotEmpty()
        return labels.observeAll()
            .map { tags -> tags.filter { it.matches() } }
            .distinctUntilChanged()
            .flatMapLatest { tags -> notes.getByKeyword(match, folders.map { it.name }, label, tags) }
            .map { rows -> rows.map { it.toModel() } }
    }

    /**
     * NotallyX's duplicateNotes: a copy of each note with its title marked and today's dates, all else kept. A note
     * owns its files and takes them with it when it is deleted, so each copy gets files of its own; the notes go in
     * whole or not at all, and on a failure the files already made are removed.
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/viewmodel/main/fragment/NotesFragmentViewModel.kt#duplicateNotes
     * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
     * not ported: deepCopy (platform: Kotlin's copy of immutable data)
     */
    suspend fun duplicateNotes(notes: Collection<Note>, app: Context, attachments: AttachmentStore): Int {
        val now = clock()
        val made = mutableListOf<String>()
        try {
            val copies: List<Note> = notes.map { original ->
                original.copy(
                    id = 0L,
                    title =
                        if (original.title.isNotEmpty()) {
                            app.getString(R.string.copy_of, original.title)
                        } else {
                            app.getString(R.string.copy_untitled)
                        },
                    createdAt = now,
                    modifiedAt = now,
                    attachments = original.attachments.map { file ->
                        val name = attachments.copy(file.fileName)
                        made.add(name)
                        file.copy(id = 0L, fileName = name, createdAt = now)
                    },
                )
            }
            return importBackup(copies, emptyList())
        } catch (e: Throwable) {
            withContext(NonCancellable) { made.forEach { attachments.delete(it) } }
            throw e
        }
    }

    suspend fun count(): Int = notes.count()

    /** Every note, for a backup. */
    suspend fun allNotes(): List<Note> = notes.allNotes().map { it.toModel() }

    suspend fun allLabels(): List<String> = labels.all()

    // Writing

    /**
     * Saves the whole note and returns its id. A new note with nothing in it
     * is not stored and 0 is returned, so opening the editor and leaving
     * does not litter the list.
     */
    suspend fun save(note: Note, force: Boolean = false): Long =
        write(note, keepDates = false, force = force)

    /** Restores a note as it was, with a new identifier and its original dates. */
    suspend fun importNote(note: Note): Long = write(note.copy(id = 0), keepDates = true, force = true)

    private suspend fun write(note: Note, keepDates: Boolean, force: Boolean = false): Long {
        val clean = NoteRules.sanitize(note)
        if (!force && clean.id == 0L && NoteRules.isEmpty(clean) && clean.attachments.isEmpty()) return 0
        return notes.saveFull(
            note = clean.toEntity(clock(), keepModified = keepDates),
            spans = clean.spanRows(),
            items = clean.itemRows(),
            labels = clean.labels,
            reminders = clean.reminderRows(),
        )
    }

    suspend fun setPinned(ids: List<Long>, pinned: Boolean) = notes.setPinned(ids, pinned)

    suspend fun setColor(ids: List<Long>, color: NoteColor) = notes.setColor(ids, color.name, clock())

    suspend fun archive(ids: List<Long>) = notes.moveTo(ids, Folder.ARCHIVED.name, null)

    suspend fun moveToTrash(ids: List<Long>) = notes.moveTo(ids, Folder.DELETED.name, clock())

    /** Back to the main list, from the archive or the trash. */
    suspend fun restore(ids: List<Long>) = notes.moveTo(ids, Folder.NOTES.name, null)

    /**
     * Each of [notes] back to the folder it is given with, the trash with the day it went in: NotallyX's moveBaseNotes
     * of the ids to the folder they came from, one call for each folder.
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/viewmodel/main/fragment/NotesFragmentViewModel.kt#moveBaseNotes
     * not ported: actionMode, callable (platform: no action mode here)
     */
    suspend fun moveBaseNotes(notes: List<Note>) {
        notes.groupBy { it.folder to it.deletedAt }.forEach { (place, moved) ->
            val ids = moved.map { it.id }
            val folder = place.first
            this.notes.moveTo(ids, folder.name, place.second)
        }
    }

    /** Deletes those of [ids] that are in the trash. Returns the attachment files that must now be deleted. */
    suspend fun deleteForever(ids: List<Long>): List<String> = notes.deleteForever(ids)

    /** Deletes everything in the trash, as the database has it now. Returns the attachment files to delete. */
    suspend fun emptyTrash(): List<String> = notes.emptyTrash()

    // A backup or an import

    /**
     * The id of a note already here that is [note]: same type, title, text, creation date and number of files,
     * outside the trash (or both in it, so a second restore adds nothing to the trash either). Null when there is
     * none. The source compares type, title and text.
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/imports/NotesImporter.kt#findDuplicateId
     */
    suspend fun findDuplicateId(note: Note): Long? {
        val clean = NoteRules.sanitize(note)
        val titleMatches = notes.getByTitle(clean.title, clean.folder == Folder.DELETED).map { it.toModel() }
        if (titleMatches.isEmpty()) return null
        val target = normalizeContent(clean)
        return titleMatches
            .firstOrNull { existing ->
                existing.type == clean.type &&
                    // A note that brings no date of its own (a text file) is known by its words alone.
                    (clean.createdAt <= 0 || existing.createdAt == clean.createdAt) &&
                    existing.attachments.size == clean.attachments.size &&
                    normalizeContent(existing) == target
            }
            ?.id
    }

    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/imports/NotesImporter.kt#normalizeContent
    private fun normalizeContent(note: Note): String {
        val raw = if (note.type == NoteType.NOTE) note.body else note.items.toText()
        return raw.replace("\r\n", "\n")
            .replace("\r", "\n")
            .trim()
            .replace("\n+".toRegex(), "\n")
            .replace("[\t ]+".toRegex(), " ")
    }

    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/model/ModelExtensions.kt#toText
    private fun List<ListItem>.toText() = buildString {
        for (item in this@toText) {
            val check = if (item.checked) "[\u2713]" else "[ ]"
            val childIndentation = "    ".repeat(item.indent)
            appendLine("$childIndentation$check ${item.body}")
        }
    }

    /**
     * Adds [baseNotes], each with its files already written to storage under the names it gives, and [labels], in one
     * transaction: all of them or none. Returns how many notes went in. Nothing is replaced.
     */
    suspend fun importBackup(baseNotes: List<Note>, labels: List<String>): Int = notes.importBackup(
        baseNotes.map { note ->
            val clean = NoteRules.sanitize(note.copy(id = 0))
            NoteRows(
                note = clean.toEntity(clock(), keepModified = true),
                spans = clean.spanRows(),
                items = clean.itemRows(),
                labels = clean.labels,
                reminders = clean.reminderRows(),
                files = clean.attachments.mapIndexed { position, attachment -> attachmentRow(0, attachment, position) },
            )
        },
        labels.mapNotNull { NoteRules.normalizeLabel(it) }.map { LabelEntity(it) },
    )

    /** Deletes notes in the trash for more than [days], none when [days] is 0, never. Returns their attachment files. */
    suspend fun purgeTrash(days: Int = NoteRules.TRASH_DAYS): PurgeResult {
        if (days <= 0) return PurgeResult(notes = 0, files = emptyList())
        val expired = notes.expiredTrash(NoteRules.trashCutoff(clock(), days))
        val files = notes.deleteForever(expired)
        return PurgeResult(notes = expired.size, files = files)
    }

    suspend fun addAttachment(noteId: Long, attachment: Attachment, position: Int): Long =
        notes.insertAttachment(attachmentRow(noteId, attachment, position))

    // The row addAttachment builds, shared with the import.
    private fun attachmentRow(noteId: Long, attachment: Attachment, position: Int) = AttachmentEntity(
        noteId = noteId,
        kind = attachment.kind,
        fileName = attachment.fileName,
        mimeType = attachment.mimeType,
        sizeBytes = attachment.sizeBytes,
        durationMs = attachment.durationMs,
        position = position,
        createdAt = if (attachment.createdAt > 0) attachment.createdAt else clock(),
    )

    /** Returns the file to delete, or null when the row did not exist. */
    suspend fun removeAttachment(id: Long): String? {
        val row = notes.getAttachment(id) ?: return null
        notes.deleteAttachment(id)
        return row.fileName
    }

    suspend fun allAttachmentFiles(): Set<String> = notes.allAttachmentFiles().toSet()

    // Labels

    fun observeLabels(): Flow<List<String>> = labels.observeAll()

    /** False when the name is blank or already taken. */
    suspend fun addLabel(raw: String): Boolean {
        val name = NoteRules.normalizeLabel(raw) ?: return false
        return labels.insert(LabelEntity(name)) != -1L
    }

    /**
     * False when the new name is blank or belongs to another label.
     * Changing only the case of a name is allowed.
     */
    suspend fun renameLabel(oldName: String, raw: String): Boolean {
        val name = NoteRules.normalizeLabel(raw) ?: return false
        val sameLabel = name.equals(oldName, ignoreCase = true)
        if (!sameLabel && labels.exists(name) > 0) return false
        return labels.rename(oldName, name) > 0
    }

    suspend fun deleteLabel(name: String): Boolean = labels.delete(name) > 0

    /** Adds or removes one label across several notes at once. */
    suspend fun setLabel(ids: List<Long>, raw: String, on: Boolean) {
        val name = NoteRules.normalizeLabel(raw) ?: return
        if (on) notes.setLabel(ids, name) else notes.unsetLabel(ids, name)
    }
}

data class PurgeResult(val notes: Int, val files: List<String>)
