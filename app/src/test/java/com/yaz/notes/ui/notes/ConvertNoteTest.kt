package com.yaz.notes.ui.notes

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.yaz.notes.crypto.AttachmentStore
import com.yaz.notes.data.NoteRepository
import com.yaz.notes.data.db.NotesDatabase
import com.yaz.notes.model.Attachment
import com.yaz.notes.model.AttachmentKind
import com.yaz.notes.model.ListItem
import com.yaz.notes.model.Note
import com.yaz.notes.model.NoteType
import com.yaz.notes.model.TextSpan
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A note made a list and a list a note, then undone, saved and read again through the app's own repository, over
 * Room's in-memory database for tests (https://developer.android.com/training/data-storage/room/testing-db).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class ConvertNoteTest {
    private lateinit var application: Application
    private lateinit var database: NotesDatabase
    private lateinit var notes: NoteRepository

    @Before
    fun setup() {
        application = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(application, NotesDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Executor { it.run() })
            .setTransactionExecutor(Executors.newSingleThreadExecutor())
            .build()
        notes = NoteRepository(database, clock = { LATER })
    }

    @After
    fun close() = database.close()

    private fun state(id: Long) =
        NoteEditorState(id, NoteType.NOTE, notes, AttachmentStore(application), CoroutineScope(Dispatchers.Main), application)

    private val picture = Attachment(kind = AttachmentKind.IMAGE, fileName = "garden", mimeType = "image/png", createdAt = DAY)

    @Test
    fun `a note made a list and back by Undo keeps its styles, labels and pictures`() = runBlocking {
        val spans = listOf(TextSpan(0, 5, bold = true))
        val id = notes.importNote(
            Note(
                title = "Market",
                body = "Honey\n- [x] Olive oil\n\n  Mint",
                spans = spans,
                labels = listOf("Family"),
                createdAt = DAY,
                modifiedAt = DAY,
            ),
        )
        notes.addAttachment(id, picture, 0)
        val state = state(id)
        state.load()
        state.convertTo(NoteType.LIST)
        assertEquals(listOf(ListItem("Honey"), ListItem("Olive oil", checked = true), ListItem("Mint", indent = 1)), state.items)
        state.store(state.current())
        val list = notes.getNote(id)!!
        assertEquals(NoteType.LIST, list.type)
        assertEquals("", list.body)
        assertEquals(listOf("Family"), list.labels)
        assertEquals(listOf("garden"), list.attachments.map { it.fileName })

        state.undo()
        assertFalse(state.changeHistory.canUndo)
        state.store(state.current())
        val back = notes.getNote(id)!!
        assertEquals(NoteType.NOTE, back.type)
        assertEquals("Honey\n- [x] Olive oil\n\n  Mint", back.body)
        assertEquals(spans, back.spans)
        assertEquals(emptyList<ListItem>(), back.items)
        assertEquals(listOf("garden"), back.attachments.map { it.fileName })
    }

    @Test
    fun `a list made a note and back by Undo keeps its ticks and indents`() = runBlocking {
        val items = listOf(ListItem("Market"), ListItem("Honey", checked = true, indent = 1), ListItem("Post", checked = true))
        val id = notes.importNote(Note(type = NoteType.LIST, title = "Errands", items = items, createdAt = DAY, modifiedAt = DAY))
        val state = state(id)
        state.load()
        state.convertTo(NoteType.NOTE)
        assertEquals("Market\nHoney\nPost", state.bodyState.text.toString())
        state.store(state.current())
        assertEquals(NoteType.NOTE to "Market\nHoney\nPost", notes.getNote(id)!!.let { it.type to it.body })
        state.undo()
        state.store(state.current())
        assertEquals(items, notes.getNote(id)!!.items)
        state.redo()
        assertEquals(NoteType.NOTE, state.type)
        assertEquals(emptyList<ListItem>(), state.items)
    }

    @Test
    fun `an old list with ticked lines among the others is not written when left unchanged`() = runBlocking {
        val items = listOf(ListItem("Oil", checked = true), ListItem("Honey"), ListItem("Post", checked = true), ListItem("Mint"))
        val id = notes.importNote(Note(type = NoteType.LIST, title = "Errands", items = items, createdAt = DAY, modifiedAt = DAY))
        val state = state(id)
        state.load()
        state.store(state.current())
        val note = notes.getNote(id)!!
        assertEquals(DAY, note.modifiedAt)
        assertEquals(items, note.items)
    }

    private companion object {
        const val DAY = 1_700_000_000_000L
        const val LATER = 1_764_000_000_000L
    }
}
