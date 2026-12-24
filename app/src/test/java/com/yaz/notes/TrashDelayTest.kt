package com.yaz.notes

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.data.NoteRepository
import com.yaz.notes.data.SettingsRepository
import com.yaz.notes.data.db.NotesDatabase
import com.yaz.notes.model.Folder
import com.yaz.notes.model.Note
import com.yaz.notes.model.SettingsCodec
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The trash's delay, NotallyX's autoRemoveDeletedNotesAfterDays: each choice read back and what it purges.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/utils/AutoRemoveDeletedNotesWorker.kt#removeOldDeletedNotes
 * https://developer.android.com/training/data-storage/room/testing-db
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [36])
class TrashDelayTest {

    private val day = 24L * 60 * 60 * 1000
    private val database = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext(),
        NotesDatabase::class.java,
    ).allowMainThreadQueries().build()
    private val settings = SettingsRepository(database)

    @After
    fun close() = database.close()

    // Notes put in the trash [ages] days ago.
    private fun trashed(vararg ages: Int): NoteRepository = runBlocking {
        val now = System.currentTimeMillis()
        var clock = now
        val notes = NoteRepository(database) { clock }
        for (age in ages) {
            clock = now - age * day
            val id = notes.importNote(Note(title = "$age"))
            notes.moveToTrash(listOf(id))
        }
        clock = now
        notes
    }

    private fun left(notes: NoteRepository) = runBlocking { notes.allNotes() }
        .filter { it.folder == Folder.DELETED }.map { it.title.toInt() }.sorted()

    @Test
    fun `each choice is read back, an unknown one is 30 days`() {
        assertEquals(30, runBlocking { settings.current() }.autoRemoveDeletedNotesAfterDays)
        for (days in listOf(7, 30, 90, 0)) {
            runBlocking { settings.save(days) }
            assertEquals(days, runBlocking { settings.current() }.autoRemoveDeletedNotesAfterDays)
        }
        for (raw in listOf("1", "-7", "3650", "seven", "")) {
            val read = SettingsCodec.decode(mapOf(SettingsCodec.AUTO_REMOVE_DELETED_NOTES to raw))
            assertEquals(raw, 30, read.autoRemoveDeletedNotesAfterDays)
        }
    }

    @Test
    fun `the purge takes what is older than the choice, never takes nothing`() {
        val notes = trashed(1, 8, 31, 91)
        runBlocking { notes.purgeTrash(0) }
        assertEquals(listOf(1, 8, 31, 91), left(notes))
        runBlocking { notes.purgeTrash(90) }
        assertEquals(listOf(1, 8, 31), left(notes))
        runBlocking { notes.purgeTrash(30) }
        assertEquals(listOf(1, 8), left(notes))
        runBlocking { notes.purgeTrash(7) }
        assertEquals(listOf(1), left(notes))
    }

    // Settings whose table cannot be read: the delay is read before the purge in AppGraph.startupCheck's one try, so
    // the read throwing leaves the trash as it is.
    @Test
    fun `unreadable settings purge nothing`() {
        val notes = trashed(91)
        database.openHelper.writableDatabase.execSQL("DROP TABLE settings")
        val failed = runCatching {
            runBlocking { notes.purgeTrash(settings.current().autoRemoveDeletedNotesAfterDays) }
        }
        assertEquals(true, failed.isFailure)
        assertEquals(listOf(91), left(notes))
    }
}
