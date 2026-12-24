package com.yaz.notes.backup

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.yaz.notes.crypto.AttachmentStore
import com.yaz.notes.crypto.KeyVault
import com.yaz.notes.data.NoteRepository
import com.yaz.notes.data.db.NotesDatabase
import com.yaz.notes.model.NoteType
import com.yaz.notes.ui.notes.NoteEditorState
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.lang.reflect.Modifier
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * What comes from outside too big or damaged: a stored file past the limit is never read into memory, a picked picture
 * past it is not kept, and a damaged Notally database is refused with nothing written. Set up as NothingLostTest.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class HostileSizeTest {
    private lateinit var application: Application
    private lateinit var database: NotesDatabase
    private lateinit var notes: NoteRepository
    private lateinit var store: AttachmentStore
    private lateinit var media: File

    @Before
    fun setup() {
        application = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(application, NotesDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Executor { it.run() })
            .setTransactionExecutor(Executors.newSingleThreadExecutor())
            .build()
        val key = KeyVault::class.java.getDeclaredField("mediaCache").apply { isAccessible = true }
        key.set(if (Modifier.isStatic(key.modifiers)) null else KeyVault, ByteArray(32) { (it * 13 + 1).toByte() })
        notes = NoteRepository(database, clock = { 1_764_000_000_000L })
        store = AttachmentStore(application)
        media = File(application.filesDir, "media").apply { deleteRecursively() }
    }

    @After
    fun close() {
        database.close()
        KeyVault.forgetCache()
    }

    private fun bytes(size: Int) = ByteArray(size) { (it * 31 + 7).toByte() }

    @Test
    fun `the clear size is told from the sealed file, chunk edges included`() = runBlocking {
        for (size in listOf(0, 1, 65_535, 65_536, 65_537, 200_000)) {
            assertEquals(size.toLong(), store.plaintextSize(store.write(ByteArrayInputStream(bytes(size)))))
        }
    }

    @Test
    fun `a stored file past the limit is refused and one at the limit is read`() = runBlocking {
        val name = store.write(ByteArrayInputStream(bytes(200_000)))
        assertArrayEquals(bytes(200_000), store.read(name, 200_000))
        assertThrows(IOException::class.java) { runBlocking { store.read(name, 199_999) } }
        Unit
    }

    private fun pick(size: Int, limit: Int): NoteEditorState {
        val uri = Uri.parse("content://pictures/one")
        shadowOf(application.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(bytes(size)) }
        val state = NoteEditorState(0L, NoteType.NOTE, notes, store, CoroutineScope(Dispatchers.Main), application, limit)
        state.addPicture(uri)
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        return state
    }

    @Test
    fun `a picked picture past the limit leaves no row and no file`() {
        val state = pick(size = 5_000, limit = 1_000)
        assertEquals(0, state.attachments.size)
        // Not even an empty note for it.
        assertEquals(0, runBlocking { notes.count() })
        assertEquals(emptyList<String>(), media.listFiles().orEmpty().map { it.name })
        assertEquals("Picture too big", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `a picked picture at the limit is kept`() {
        val state = pick(size = 1_000, limit = 1_000)
        assertEquals(1, state.attachments.size)
        assertEquals(1, media.listFiles().orEmpty().size)
    }

    /** A Notally backup holding one note and one label, its database damaged or not. */
    private fun notally(damaged: Boolean): Uri {
        val file = File(application.cacheDir, "NotallyDatabase").apply { delete() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use {
            it.execSQL("CREATE TABLE Label (value TEXT)")
            it.execSQL("CREATE TABLE BaseNote (type TEXT, folder TEXT, title TEXT, body TEXT, timestamp INTEGER)")
            it.execSQL("INSERT INTO Label VALUES ('Travel')")
            it.execSQL("INSERT INTO BaseNote VALUES ('NOTE', 'NOTES', 'Ferry', 'At eight.', 1000)")
        }
        // The header's count of free pages (offset 36) says five where there is none: the rows still read, quick_check
        // does not answer "ok" (https://sqlite.org/fileformat2.html#the_database_header).
        if (damaged) {
            RandomAccessFile(file, "rw").use {
                it.seek(36)
                it.writeInt(5)
            }
        }
        val zip = File(application.cacheDir, "backup-under-test.zip")
        ZipOutputStream(zip.outputStream()).use { out ->
            out.putNextEntry(ZipEntry("NotallyDatabase"))
            out.write(file.readBytes())
            out.closeEntry()
        }
        val uri = Uri.parse("content://com.yaz.notes.test/notally.zip")
        shadowOf(application.contentResolver).registerInputStreamSupplier(uri) { FileInputStream(zip) }
        return uri
    }

    @Test
    fun `a sound Notally database is imported`() = runBlocking {
        assertEquals(1, NotallyImporter(application, notes, store).importFrom(notally(damaged = false)).notes)
        assertEquals(1, notes.count())
    }

    @Test
    fun `a damaged Notally database is refused and nothing is written`() = runBlocking {
        val uri = notally(damaged = true)
        assertThrows(Exception::class.java) {
            runBlocking { NotallyImporter(application, notes, store).importFrom(uri) }
        }
        assertEquals(0, notes.count())
        assertEquals(emptyList<String>(), notes.observeLabels().first())
    }
}
