package com.yaz.notes.ui.notes

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.crypto.KeyVault
import com.yaz.notes.model.AttachmentKind
import com.yaz.notes.crypto.AttachmentStore
import com.yaz.notes.model.AppSettings
import com.yaz.notes.model.Attachment
import com.yaz.notes.model.Folder
import com.yaz.notes.model.Note
import com.yaz.notes.model.NoteColor
import com.yaz.notes.model.NotesSort
import com.yaz.notes.model.NotesSortBy
import com.yaz.notes.model.SortDirection
import com.yaz.notes.model.comparator
import com.yaz.notes.screenshot.Shelf
import java.io.ByteArrayOutputStream
import java.lang.reflect.Modifier
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The order of the wall, the duplicate and the search by label: NotallyX's ItemSort and duplicateNotes and Quillpad's
 * getSearchResults as ported.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/main/sorting/ItemSort.kt#compare
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/viewmodel/main/fragment/NotesFragmentViewModel.kt#duplicateNotes
 * https://raw.githubusercontent.com/quillpad/quillpad/master/app/src/main/java/org/qosp/notes/ui/search/SearchViewModel.kt#getSearchResults
 */
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class, sdk = [36])
class SortDuplicateTest {

    private lateinit var app: Application
    private lateinit var shelf: Shelf
    private lateinit var store: AttachmentStore

    @Before
    fun open() {
        app = ApplicationProvider.getApplicationContext()
        shelf = Shelf.empty(app)
        val field = KeyVault::class.java.getDeclaredField("mediaCache").apply { isAccessible = true }
        field.set(if (Modifier.isStatic(field.modifiers)) null else KeyVault, ByteArray(32) { (it * 11 + 5).toByte() })
        store = AttachmentStore(app)
    }

    @After
    fun close() {
        shelf.close()
        store.names().forEach { runBlocking { store.delete(it) } }
        KeyVault.forgetCache()
    }

    private fun note(id: Long, title: String, created: Long, modified: Long, color: NoteColor = NoteColor.DEFAULT, pinned: Boolean = false) =
        Note(id = id, title = title, createdAt = created, modifiedAt = modified, color = color, pinned = pinned)

    private fun order(by: NotesSortBy, direction: SortDirection, notes: List<Note>): List<Long> =
        notes.sortedWith(NotesSort(by, direction).comparator(Locale.FRANCE)).map { it.id }

    @Test
    fun eachOrderPinnedFirst() {
        val notes = listOf(
            note(1, "zebra", created = 1, modified = 30, color = NoteColor.SAGE),
            note(2, "Étude", created = 3, modified = 10, color = NoteColor.CORAL),
            note(3, "eve", created = 2, modified = 20, color = NoteColor.CORAL),
            note(4, "pinned", created = 0, modified = 0, pinned = true),
        )
        assertEquals(listOf(4L, 1L, 3L, 2L), order(NotesSortBy.MODIFIED_DATE, SortDirection.DESC, notes))
        assertEquals(listOf(4L, 2L, 3L, 1L), order(NotesSortBy.MODIFIED_DATE, SortDirection.ASC, notes))
        assertEquals(listOf(4L, 2L, 3L, 1L), order(NotesSortBy.CREATION_DATE, SortDirection.DESC, notes))
        assertEquals(listOf(4L, 1L, 3L, 2L), order(NotesSortBy.CREATION_DATE, SortDirection.ASC, notes))
        assertEquals(listOf(4L, 2L, 3L, 1L), order(NotesSortBy.TITLE, SortDirection.ASC, notes))
        assertEquals(listOf(4L, 1L, 3L, 2L), order(NotesSortBy.TITLE, SortDirection.DESC, notes))
        // A colour's two notes: the last changed first.
        assertEquals(listOf(4L, 3L, 2L, 1L), order(NotesSortBy.COLOR, SortDirection.ASC, notes))
    }

    @Test
    fun anUntitledNoteGoesByItsFirstWordsAndATieByItsNumber() {
        val notes = listOf(
            note(3, "b", 1, 1),
            Note(id = 2, body = "a body", createdAt = 1, modifiedAt = 1),
            note(1, "b", 1, 1),
        )
        assertEquals(listOf(2L, 1L, 3L), order(NotesSortBy.TITLE, SortDirection.ASC, notes))
        assertEquals(listOf(1L, 2L, 3L), order(NotesSortBy.MODIFIED_DATE, SortDirection.DESC, notes))
    }

    @Test
    fun theOrderIsKeptAndAnUnknownValueIsTheDefault() = runBlocking {
        assertEquals(NotesSort(), AppSettings().notesSort)
        val chosen = NotesSort(NotesSortBy.TITLE, SortDirection.ASC)
        shelf.settings.setNotesSort(chosen)
        assertEquals(chosen, shelf.settings.current().notesSort)
        shelf.database.openHelper.writableDatabase.execSQL("UPDATE settings SET value = 'bogus'")
        assertEquals(NotesSort(), shelf.settings.current().notesSort)
    }

    @Test
    fun aLabelIsFoundInItsPlaceOnceAndNotOnceDeleted() = runBlocking {
        val notes = shelf.notes
        notes.importNote(Note(title = "voyage", labels = listOf("Été"), createdAt = 1, modifiedAt = 1))
        notes.importNote(Note(title = "ete too", labels = listOf("Été"), createdAt = 2, modifiedAt = 2))
        notes.importNote(Note(title = "binned", labels = listOf("Été"), folder = Folder.DELETED, createdAt = 3, modifiedAt = 3))

        suspend fun found(folder: Folder) = notes.search("ete", folder, null).first().map { it.title }.sorted()

        assertEquals(listOf("ete too", "voyage"), found(Folder.NOTES))
        assertEquals(listOf("binned"), found(Folder.DELETED))
        notes.deleteLabel("Été")
        assertEquals(listOf("ete too"), found(Folder.NOTES))
    }

    private suspend fun read(name: String): ByteArray = ByteArrayOutputStream().also { store.copyTo(name, it) }.toByteArray()

    // The note and its files' rows, as a restore writes them; its id.
    private suspend fun withPicture(title: String, vararg names: String): Long {
        val note = Note(
            title = title,
            labels = listOf("Travel"),
            color = NoteColor.SAGE,
            pinned = true,
            attachments = names.map { Attachment(kind = AttachmentKind.IMAGE, fileName = it, mimeType = "image/png", createdAt = 1) },
            createdAt = 1,
            modifiedAt = 1,
        )
        shelf.notes.importBackup(listOf(note), emptyList())
        return shelf.notes.allNotes().single().id
    }

    @Test
    fun theCopyHasItsOwnFiles() = runBlocking {
        val picture = ByteArray(70_000) { (it % 251).toByte() }
        val id = withPicture("Trip", store.write(picture.inputStream()))
        val original = shelf.notes.allNotes().single()

        assertEquals(1, shelf.notes.duplicateNotes(listOf(original), app, store))

        val copy = shelf.notes.allNotes().single { it.id != id }
        assertEquals("Trip (copy)", copy.title)
        assertEquals(listOf(original.labels, original.color, original.pinned), listOf(copy.labels, copy.color, copy.pinned))
        assertNotEquals(original.attachments[0].fileName, copy.attachments[0].fileName)
        shelf.notes.moveToTrash(listOf(id))
        shelf.notes.deleteForever(listOf(id)).forEach { store.delete(it) }
        assertArrayEquals(picture, read(copy.attachments[0].fileName))
    }

    @Test
    fun anUntitledNoteIsNamedCopy() = runBlocking {
        shelf.notes.importNote(Note(body = "words", createdAt = 1, modifiedAt = 1))
        shelf.notes.duplicateNotes(shelf.notes.allNotes(), app, store)
        assertTrue(shelf.notes.allNotes().any { it.title == "Copy" })
    }

    @Test
    fun aFailureLeavesNothing() = runBlocking {
        val whole = store.write(byteArrayOf(1, 2, 3).inputStream())
        withPicture("Trip", whole, "missing")
        val notes = shelf.notes.allNotes()

        val failed = runCatching { shelf.notes.duplicateNotes(notes, app, store) }.isFailure

        assertTrue(failed)
        assertEquals(1, shelf.notes.count())
        assertEquals(listOf(whole), store.names())
    }
}
