package com.yaz.notes.backup

import android.app.Application
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.yaz.notes.crypto.AttachmentStore
import com.yaz.notes.crypto.BackupCrypto
import com.yaz.notes.crypto.KeyVault
import com.yaz.notes.data.NoteRepository
import com.yaz.notes.data.db.NotesDatabase
import com.yaz.notes.model.Attachment
import com.yaz.notes.model.AttachmentKind
import com.yaz.notes.model.BackupContent
import com.yaz.notes.model.BackupFormat
import com.yaz.notes.model.Folder
import com.yaz.notes.model.Note
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.lang.reflect.Modifier
import java.nio.file.Files
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * No note, picture or backup lost by the trash, the search, a backup, a restore or the start's sweep. The setup is
 * RestoreRoundTripTest's, itself NotallyX's importer test: Robolectric, an in-memory database, the import, then the
 * notes read back.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/test/kotlin/com/philkes/notallyx/data/imports/NotesImporterTest.kt#NotesImporterTest
 * not ported: `importFiles Google Keep`, `importFiles Google Keep german Takeout zip`, `importFiles Google Keep other
 * Takeout zip`, `importFiles Evernote`, `importFiles Quillpad` (in app/src/test/java/com/yaz/notes/backup/RestoreRoundTripTest.kt#RestoreRoundTripTest),
 * copyTestFilesToTempDir (in app/src/test/java/com/yaz/notes/backup/RestoreRoundTripTest.kt#prepareBackup)
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class NothingLostTest {
    private lateinit var application: Application
    private lateinit var database: NotesDatabase
    private lateinit var restored: NotesDatabase
    private lateinit var tempDir: File
    private lateinit var store: AttachmentStore
    private lateinit var vault: NoteRepository
    private lateinit var target: NoteRepository

    @Before
    fun setup() {
        application = ApplicationProvider.getApplicationContext()
        database = open()
        restored = open()
        tempDir = Files.createTempDirectory("nothing-lost").toFile()
        val field = KeyVault::class.java.getDeclaredField("mediaCache").apply { isAccessible = true }
        field.set(if (Modifier.isStatic(field.modifiers)) null else KeyVault, ByteArray(32) { (it * 11 + 5).toByte() })
        store = AttachmentStore(application)
        vault = NoteRepository(database, clock = { NOW })
        target = NoteRepository(restored, clock = { NOW })
    }

    @After
    fun close() {
        database.close()
        restored.close()
        KeyVault.forgetCache()
        tempDir.deleteRecursively()
    }

    // The trash and the search.

    @Test
    fun `each place searches itself only, and emptying the trash leaves the living notes`() = runBlocking {
        vault.importNote(note("living lantern"))
        val labelled = vault.importNote(note("labelled lantern", labels = listOf("Travel")))
        val archived = vault.importNote(note("archived lantern", labels = listOf("Travel")))
        val trashed = vault.importNote(note("trashed lantern", labels = listOf("Travel")))
        val picture = picture(trashed)
        vault.archive(listOf(archived))
        vault.moveToTrash(listOf(trashed))

        suspend fun found(folder: Folder, label: String? = null) =
            vault.search("lantern", folder, label).first().map { it.title }.sorted()

        assertEquals(listOf("archived lantern", "labelled lantern", "living lantern"), found(Folder.NOTES))
        assertEquals(listOf("archived lantern", "labelled lantern"), found(Folder.NOTES, "Travel"))
        assertEquals(listOf("archived lantern"), found(Folder.ARCHIVED))
        assertEquals(listOf("trashed lantern"), found(Folder.DELETED))

        // A living id given to "Delete for good" deletes nothing and gives no file.
        assertEquals(emptyList<String>(), vault.deleteForever(listOf(labelled, archived)))
        assertEquals(4, vault.count())

        // "Empty the trash" while a query's results are on the screen, and after.
        assertEquals(listOf(picture), vault.emptyTrash())
        assertEquals(emptyList<String>(), found(Folder.DELETED))
        assertEquals(listOf("archived lantern", "labelled lantern", "living lantern"), found(Folder.NOTES))
        assertEquals(emptyList<String>(), vault.emptyTrash())
        assertEquals(3, vault.count())
    }

    // The backup.

    @Test
    fun `a backup with a missing and a damaged file is written, counts them and restores`() = runBlocking {
        val whole = vault.importNote(note("whole"))
        picture(whole)
        val gone = picture(vault.importNote(note("gone")))
        val damaged = picture(vault.importNote(note("damaged")))
        store.delete(gone)
        File(File(application.filesDir, "media"), damaged).apply {
            val bytes = readBytes()
            bytes[bytes.size - 1] = (bytes[bytes.size - 1] + 1).toByte()
            writeBytes(bytes)
        }

        val (uri, file) = document("some.amb")
        val written = BackupManager(application, vault, store).writeTo(uri, PASSWORD.toCharArray(), NOW)
        assertEquals(listOf(3, 1, 2), listOf(written.notes, written.files, written.missing))
        assertTrue(file.length() > 0)
        assertEquals("no plain copy stays", emptyList<String>(), plainCopies())

        val report = BackupManager(application, target, store).restoreFrom(uri, PASSWORD.toCharArray())
        assertEquals(listOf(3, 1, 2, 0), listOf(report.notes, report.files, report.missing, report.alreadyThere))
        assertEquals(listOf("damaged", "gone", "whole"), target.allNotes().map { it.title }.sorted())
    }

    // The restore.

    @Test
    fun `restoring twice adds nothing the second time`() = runBlocking {
        picture(vault.importNote(note("with a picture")))
        vault.importNote(note("twin"))
        vault.importNote(note("twin"))
        vault.moveToTrash(listOf(vault.importNote(note("thrown away"))))
        val (uri, _) = document("twice.amb")
        BackupManager(application, vault, store).writeTo(uri, PASSWORD.toCharArray(), NOW)
        val manager = BackupManager(application, target, store)

        val first = manager.restoreFrom(uri, PASSWORD.toCharArray())
        assertEquals("two equal notes of one backup both come", listOf(4, 1, 0), listOf(first.notes, first.files, first.alreadyThere))
        val names = store.names().sorted()

        val second = manager.restoreFrom(uri, PASSWORD.toCharArray())
        assertEquals(listOf(0, 0, 4), listOf(second.notes, second.files, second.alreadyThere))
        assertEquals(4, target.count())
        assertEquals(names, store.names().sorted())
    }

    @Test
    fun `a note in the trash is restored`() = runBlocking {
        val id = vault.importNote(note("thrown away by mistake"))
        val (uri, _) = document("trash.amb")
        BackupManager(application, vault, store).writeTo(uri, PASSWORD.toCharArray(), NOW)
        vault.moveToTrash(listOf(id))

        val report = BackupManager(application, vault, store).restoreFrom(uri, PASSWORD.toCharArray())

        assertEquals(listOf(1, 0), listOf(report.notes, report.alreadyThere))
        assertEquals(listOf(Folder.DELETED, Folder.NOTES), vault.allNotes().map { it.folder })
    }

    @Test
    fun `a failure on the last file leaves no note and no file`() = runBlocking {
        fun file(name: String) = Attachment(kind = AttachmentKind.IMAGE, fileName = name, mimeType = "image/png")
        val content = BackupContent(
            createdAt = NOW,
            notes = listOf(
                note("first").copy(attachments = listOf(file("good"))),
                note("second").copy(attachments = listOf(file("bomb"))),
            ),
            labels = listOf("Travel"),
        )
        val plain = ByteArrayOutputStream()
        ZipOutputStream(plain).use { zip ->
            zip.putNextEntry(ZipEntry(BackupFormat.JSON_ENTRY))
            zip.write(BackupFormat.encode(content).toByteArray())
            zip.putNextEntry(ZipEntry(BackupFormat.MEDIA_PREFIX + "good"))
            zip.write(PICTURE)
            // 3 MiB of zeros: GuardedZip stops it while the store is writing it.
            zip.putNextEntry(ZipEntry(BackupFormat.MEDIA_PREFIX + "bomb"))
            zip.write(ByteArray(3 * 1024 * 1024))
        }
        val (uri, file) = document("bomb.amb")
        FileOutputStream(file).use {
            BackupCrypto.encrypt(PASSWORD.toCharArray(), ByteArrayInputStream(plain.toByteArray()), it)
        }
        val before = store.names().sorted()

        val failure = runCatching { BackupManager(application, target, store).restoreFrom(uri, PASSWORD.toCharArray()) }

        assertTrue("${failure.exceptionOrNull()}", failure.exceptionOrNull() is ZipRefusedException)
        assertEquals(0, target.count())
        assertEquals(emptyList<String>(), target.allLabels())
        assertEquals(before, store.names().sorted())
    }

    // The sweep at start.

    @Test
    fun `the sweep takes an old orphan and leaves one written after the process started`() = runBlocking {
        val old = store.write(ByteArrayInputStream(PICTURE))
        val fresh = store.write(ByteArrayInputStream(PICTURE))
        val directory = File(application.filesDir, "media")
        assertTrue(File(directory, old).setLastModified(NOW - 60_000))
        assertTrue(File(directory, fresh).setLastModified(NOW + 60_000))

        assertEquals(1, store.deleteOrphans(emptySet(), before = NOW))
        assertEquals(listOf(fresh), store.names())
    }

    private fun note(title: String, labels: List<String> = emptyList()) =
        Note(title = title, body = "Text of $title.", labels = labels, createdAt = NOW - 1000, modifiedAt = NOW - 1000)

    private suspend fun picture(noteId: Long): String {
        val name = store.write(ByteArrayInputStream(PICTURE))
        vault.addAttachment(
            noteId,
            Attachment(kind = AttachmentKind.IMAGE, fileName = name, mimeType = "image/png", createdAt = NOW),
            0,
        )
        return name
    }

    /** prepareImportSources: a document of a temporary folder the content resolver reads and writes. */
    private fun document(name: String): Pair<Uri, File> {
        val file = File(tempDir, name)
        val uri = Uri.parse("content://com.yaz.notes.test/$name")
        val resolver = shadowOf(application.contentResolver)
        resolver.registerOutputStreamSupplier(uri) { FileOutputStream(file) }
        resolver.registerInputStreamSupplier(uri) { FileInputStream(file) }
        return uri to file
    }

    private fun plainCopies(): List<String> =
        application.cacheDir.listFiles().orEmpty().filter { it.isFile }.map { it.name }

    private fun open(): NotesDatabase =
        Room.inMemoryDatabaseBuilder(application, NotesDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Executor { it.run() })
            .setTransactionExecutor(Executors.newSingleThreadExecutor())
            .build()

    private companion object {
        const val NOW = 1_764_000_000_000L
        const val PASSWORD = "correct horse battery"
        val PICTURE = ByteArray(4_096) { (it * 31 + 7).toByte() }
    }
}
