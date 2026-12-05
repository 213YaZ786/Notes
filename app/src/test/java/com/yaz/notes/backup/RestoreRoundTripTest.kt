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
import com.yaz.notes.model.ListItem
import com.yaz.notes.model.Note
import com.yaz.notes.model.NoteColor
import com.yaz.notes.model.NoteType
import com.yaz.notes.model.Reminder
import com.yaz.notes.model.Repeat
import com.yaz.notes.model.TextSpan
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.lang.reflect.Modifier
import java.nio.file.Files
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
 * requests.md point 8: a backup written by 0.25.2 restored by 2026.12.0, every note read back. Ported from NotallyX's
 * importer test (GPL-3.0, as Notes): its Robolectric setup, an in-memory database, the import, then every note read
 * back and compared
 * https://github.com/PhilKes/NotallyX/blob/main/app/src/test/kotlin/com/philkes/notallyx/data/imports/NotesImporterTest.kt#NotesImporterTest
 * Its setup() builds the in-memory database, testImport() imports then reads getAll() back and checks each note's
 * files under the media root, prepareImportSources() lays the file to import in a temporary folder. Here the file is
 * Notes' sealed backup, written by 0.25.2's writer: `git diff v0.25.2 main` over backup/, model/BackupFormat.kt,
 * model/Json.kt, data/ (settings aside) and crypto/ is empty, so main's BackupManager.writeTo is 0.25.2's, line for
 * line. The database is Notes' own schema in memory with Shelf.open's executors (screenshot/Shelf.kt); the backup's
 * streams are handed over by Robolectric's ShadowContentResolver (registerOutputStreamSupplier,
 * registerInputStreamSupplier).
 * not ported: `importFiles Google Keep`, `importFiles Google Keep german Takeout zip`, `importFiles Google Keep other
 * Takeout zip`, `importFiles Evernote`, `importFiles Quillpad` (NotallyX's importers of other apps; Notes' own backup
 * is the format under test); copyTestFilesToTempDir (no resource files: the backup is written by the app's writer);
 * the bitmap size condition (decoding is the isolated decoder's, not the restore's: the bytes are compared instead);
 * AssertJ (Notes' tests use JUnit's asserts).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class RestoreRoundTripTest {
    private lateinit var application: Application

    // 0.25.2's vault, the one the backup is written from.
    private lateinit var database: NotesDatabase

    // 2026.12.0's vault, empty, the one the backup is restored into.
    private lateinit var restored: NotesDatabase
    private lateinit var tempDir: File

    @Before
    fun setup() {
        application = ApplicationProvider.getApplicationContext()
        database = open(application)
        restored = open(application)
        tempDir = Files.createTempDirectory("restore-roundtrip").toFile()
        // The media key is wrapped by the Android Keystore, which the JVM has not: its cache is filled instead, so
        // AttachmentStore seals and opens the files with FileCrypto exactly as on the phone.
        val field = KeyVault::class.java.getDeclaredField("mediaCache").apply { isAccessible = true }
        field.set(if (Modifier.isStatic(field.modifiers)) null else KeyVault, ByteArray(32) { (it * 11 + 5).toByte() })
    }

    @After
    fun close() {
        database.close()
        restored.close()
        KeyVault.forgetCache()
        tempDir.deleteRecursively()
    }

    @Test
    fun `the backup 0_25_2 writes holds every note and every pin`() {
        val vault = NoteRepository(database, clock = { NOW })
        val store = AttachmentStore(application)
        runBlocking { seed(vault, store) }
        val written = runBlocking { vault.allNotes() }
        assertEquals("the seed's pinned notes on the Notes wall", PINNED_ON_WALL, pinnedOnWall(vault, Folder.NOTES).size)

        val backup = prepareBackup(vault, store)
        val (content, media) = readBackup(backup.file)

        assertEquals(written.size, content.notes.size)
        assertEquals(written.count { it.pinned }, content.notes.count { it.pinned })
        assertEquals(
            written.map { "${it.shown()}|${it.folder}|pinned ${it.pinned}" },
            content.notes.map { "${it.shown()}|${it.folder}|pinned ${it.pinned}" },
        )
        assertEquals(written.sumOf { it.attachments.size }, media.size)
        assertEquals(written.flatMap { n -> n.attachments.map { it.fileName } }.sorted(), media.sorted())
        println("0.25.2 backup: ${content.notes.size} notes, ${content.notes.count { it.pinned }} pinned, ${media.size} files")
    }

    @Test
    fun `every note restored into an empty vault comes back field by field`() {
        val vault = NoteRepository(database, clock = { NOW })
        val target = NoteRepository(restored, clock = { NOW })
        val store = AttachmentStore(application)
        runBlocking { seed(vault, store) }
        val written = runBlocking { vault.allNotes() }
        val backup = prepareBackup(vault, store)

        val report = testImport(backup.uri, target, store)

        val actual = runBlocking { target.allNotes() }
        val found = differences(written, actual, store)
        println("restore: report ${report.notes} notes, ${report.files} files, ${report.labels} labels; read back ${actual.size}")
        found.forEach { println("  differs: $it") }
        assertEquals(written.size, report.notes)
        assertEquals(written.sumOf { it.attachments.size }, report.files)
        assertTrue(found.joinToString("\n"), found.isEmpty())
        assertEquals(runBlocking { vault.allLabels() }, runBlocking { target.allLabels() })
        // NotallyX's check that each file landed under the media root: every restored file is there.
        val importOutputFolder = File(application.filesDir, "media")
        actual.forEach { note ->
            note.attachments.forEach { assertTrue(File(importOutputFolder, it.fileName).isFile) }
        }
    }

    @Test
    fun `the notes list shows every pinned note after the restore`() {
        val vault = NoteRepository(database, clock = { NOW })
        val target = NoteRepository(restored, clock = { NOW })
        val store = AttachmentStore(application)
        runBlocking { seed(vault, store) }
        val backup = prepareBackup(vault, store)
        testImport(backup.uri, target, store)

        for (folder in Folder.entries) {
            val before = pinnedOnWall(vault, folder).map { it.shown() }.sorted()
            val after = pinnedOnWall(target, folder).map { it.shown() }.sorted()
            println("pinned on the ${folder.name} wall: 0.25.2 ${before.size}, restored ${after.size}")
            assertEquals("pinned on the ${folder.name} wall", before, after)
        }
        assertEquals(PINNED_ON_WALL, pinnedOnWall(target, Folder.NOTES).size)
        // A label's page: NotesListScreen.kt:171 observeLabel, the same pinned split.
        val labelled = runBlocking { withTimeout(TIMEOUT) { target.observeLabel("Travel").first() } }
        assertEquals(listOf("Trip to Bejaia"), labelled.filter { it.pinned }.map { it.title })

        // The next start's check, AppGraph.startupCheck: the trash purged of notes deleted 30 days ago, a day later.
        val purge = runBlocking { NoteRepository(restored, clock = { NOW + DAY }).purgeTrash() }
        assertEquals(0, purge.notes)
        assertEquals(PINNED_ON_WALL, pinnedOnWall(target, Folder.NOTES).size)
        assertEquals(listOf("Draft"), pinnedOnWall(target, Folder.DELETED).map { it.title })
        assertEquals(listOf("Old address"), pinnedOnWall(target, Folder.ARCHIVED).map { it.title })
    }

    @Test
    fun `a second restore on top adds every note again under new ids`() {
        val vault = NoteRepository(database, clock = { NOW })
        val target = NoteRepository(restored, clock = { NOW })
        val store = AttachmentStore(application)
        runBlocking { seed(vault, store) }
        val written = runBlocking { vault.allNotes() }
        val backup = prepareBackup(vault, store)

        testImport(backup.uri, target, store)
        val first = runBlocking { target.allNotes() }
        val labels = runBlocking { target.allLabels() }
        val second = testImport(backup.uri, target, store)
        val both = runBlocking { target.allNotes() }

        val firstIds = first.map { it.id }
        val newIds = both.map { it.id } - firstIds.toSet()
        println(
            "second restore: report ${second.notes} notes; ${first.size} then ${both.size} notes; " +
                "ids ${firstIds.minOrNull()}..${firstIds.maxOrNull()} then ${newIds.minOrNull()}..${newIds.maxOrNull()}; " +
                "pinned on the wall ${pinnedOnWall(target, Folder.NOTES).size}; labels ${labels.size} then " +
                "${runBlocking { target.allLabels() }.size}",
        )
        // Nothing replaced, nothing erased (BackupManager.restoreFrom): every note a second time, a new id each.
        assertEquals(written.size, second.notes)
        assertEquals(2 * written.size, both.size)
        assertEquals(firstIds, both.take(first.size).map { it.id })
        assertEquals(written.size, newIds.size)
        assertTrue(newIds.all { it > firstIds.max() })
        assertTrue(differences(written, both.drop(first.size), store).isEmpty())
        // The labels are names, kept once.
        assertEquals(labels, runBlocking { target.allLabels() })
        // Each restored file is its own copy.
        val files = both.flatMap { n -> n.attachments.map { it.fileName } }
        assertEquals(2 * written.sumOf { it.attachments.size }, files.size)
        assertEquals(files.size, files.toSet().size)
        // The wall shows each pinned note twice.
        val wall = pinnedOnWall(target, Folder.NOTES).groupingBy { it.shown() }.eachCount()
        val once = pinnedOnWall(vault, Folder.NOTES).groupingBy { it.shown() }.eachCount()
        assertEquals(once.mapValues { it.value * 2 }, wall)
    }

    // The backup, sealed, and where the content resolver finds it.
    private class Backup(val uri: Uri, val file: File)

    /** prepareImportSources: the file in a temporary folder, written by 0.25.2's writer, BackupManager.writeTo. */
    private fun prepareBackup(notes: NoteRepository, store: AttachmentStore): Backup {
        val file = File(tempDir, "notes-0.25.2.backup")
        val uri = Uri.parse("content://com.yaz.notes.test/${file.name}")
        // Robolectric's ShadowContentResolver hands its registered streams to openOutputStream and openInputStream.
        val resolver = shadowOf(application.contentResolver)
        resolver.registerOutputStreamSupplier(uri) { FileOutputStream(file) }
        resolver.registerInputStreamSupplier(uri) { FileInputStream(file) }
        runBlocking { BackupManager(application, notes, store).writeTo(uri, PASSWORD.toCharArray(), NOW) }
        println("Input file: ${file.length()} bytes")
        return Backup(uri, file)
    }

    /** testImport: 2026.12.0's restore, BackupManager.restoreFrom, into [notes]. */
    private fun testImport(source: Uri, notes: NoteRepository, store: AttachmentStore): RestoreReport =
        runBlocking { BackupManager(application, notes, store).restoreFrom(source, PASSWORD.toCharArray()) }

    /** The backup opened by hand: its JSON as BackupFormat reads it, and the names of its media entries. */
    private fun readBackup(file: File): Pair<BackupContent, List<String>> {
        val plain = ByteArrayOutputStream()
        FileInputStream(file).use { BackupCrypto.decrypt(PASSWORD.toCharArray(), it, plain) }
        var content: BackupContent? = null
        val media = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(plain.toByteArray())).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                when {
                    entry.name == BackupFormat.JSON_ENTRY ->
                        content = BackupFormat.decode(zip.readBytes().toString(Charsets.UTF_8))
                    entry.name.startsWith(BackupFormat.MEDIA_PREFIX) ->
                        media += entry.name.removePrefix(BackupFormat.MEDIA_PREFIX)
                }
                entry = zip.nextEntry
            }
        }
        return requireNotNull(content) { "no ${BackupFormat.JSON_ENTRY} in the backup" } to media
    }

    /** What NotesListScreen shows under "Pinned": observeFolder when no search and no label (:169-176), its pinned (:225). */
    private fun pinnedOnWall(notes: NoteRepository, folder: Folder): List<Note> =
        runBlocking { withTimeout(TIMEOUT) { notes.observeFolder(folder).first() } }.filter { it.pinned }

    /** Every field of each note written beside the one read back, in the same order (both by id). */
    private fun differences(expected: List<Note>, actual: List<Note>, store: AttachmentStore): List<String> {
        val found = mutableListOf<String>()
        if (expected.size != actual.size) found += "${expected.size} notes written, ${actual.size} read back"
        expected.zip(actual).forEach { (want, got) ->
            val name = "\"${want.title.take(30)}\" (${want.folder}, pinned ${want.pinned})"
            fun check(field: String, a: Any?, b: Any?) {
                if (a != b) found += "$name: $field ${a.toString().take(80)} became ${b.toString().take(80)}"
            }
            check("type", want.type, got.type)
            check("folder", want.folder, got.folder)
            check("pinned", want.pinned, got.pinned)
            check("colour", want.color, got.color)
            check("title", want.title, got.title)
            check("body", want.body, got.body)
            check("spans", want.spans, got.spans)
            check("items", want.items, got.items)
            check("labels", want.labels, got.labels)
            check("reminders", want.reminders, got.reminders)
            check("createdAt", want.createdAt, got.createdAt)
            check("modifiedAt", want.modifiedAt, got.modifiedAt)
            check("deletedAt", want.deletedAt, got.deletedAt)
            check(
                "attachments",
                want.attachments.map { it.copy(id = 0, fileName = "") },
                got.attachments.map { it.copy(id = 0, fileName = "") },
            )
            want.attachments.zip(got.attachments).forEach { (a, b) ->
                val same = runBlocking { store.read(a.fileName).contentEquals(store.read(b.fileName)) }
                if (!same) found += "$name: the ${a.kind} file's content changed"
            }
        }
        return found
    }

    // What a card shows, to tell notes apart without their ids.
    private fun Note.shown() =
        "$title|${body.take(40)}|$type|$color|$createdAt|$modifiedAt|${attachments.size}|${items.size}"

    /**
     * 0.25.2's vault: pinned notes of every kind, through the repository calls its screens make (the editor's save
     * and attachments, the list's Pin, Archive, Move to trash and Put back), and unpinned ones.
     */
    private suspend fun seed(notes: NoteRepository, store: AttachmentStore) {
        // Pinned, plain text.
        notes.importNote(
            Note(title = "Passport renewal", body = "Photos, the old passport and the form.", pinned = true,
                createdAt = at(30), modifiedAt = at(1)),
        )
        // Pinned checklist, ticked, indented and an emoji in the title.
        notes.importNote(
            Note(
                type = NoteType.LIST, title = "Groceries 🛒", pinned = true,
                items = listOf(ListItem("Olive oil", checked = true), ListItem("Dates", indent = 1), ListItem("Mint tea")),
                createdAt = at(2), modifiedAt = at(2),
            ),
        )
        // Pinned, a picture only: no title, no text.
        val picture = notes.importNote(Note(pinned = true, createdAt = at(3), modifiedAt = at(3)))
        notes.addAttachment(
            picture,
            Attachment(kind = AttachmentKind.IMAGE, fileName = store.write(ByteArrayInputStream(PICTURE)),
                mimeType = "image/png", sizeBytes = PICTURE.size.toLong(), createdAt = at(3)),
            0,
        )
        // Pinned, an empty title.
        notes.importNote(
            Note(body = "Call the plumber about the kitchen sink.", pinned = true, createdAt = at(4), modifiedAt = at(4)),
        )
        // Pinned, a long body with spans.
        val long = buildString { while (length < 6_000) append("The river runs past the old mill where we read. ") }
        notes.importNote(
            Note(
                title = "Reading notes", body = long, pinned = true,
                spans = listOf(
                    TextSpan(0, 9, bold = true),
                    TextSpan(10, 30, italic = true),
                    TextSpan(100, 160, link = true),
                    TextSpan(5_000, 5_100, monospace = true, strikethrough = true),
                ),
                createdAt = at(5), modifiedAt = at(5),
            ),
        )
        // Pinned, coloured.
        notes.importNote(
            Note(title = "Garden plan", body = "Tomatoes along the south wall.", color = NoteColor.SAGE, pinned = true,
                createdAt = at(6), modifiedAt = at(6)),
        )
        // Pinned, labelled.
        notes.importNote(
            Note(title = "Trip to Bejaia", body = "Train at 7:40.", labels = listOf("Travel", "Family"), pinned = true,
                createdAt = at(7), modifiedAt = at(7)),
        )
        // Two pinned with the same title, text and dates.
        repeat(2) {
            notes.importNote(
                Note(title = "Meeting", body = "Room 4 at ten.", pinned = true, createdAt = at(8), modifiedAt = at(8)),
            )
        }
        // Pinned, with reminders.
        notes.importNote(
            Note(
                title = "Dentist", body = "Bring the card.", pinned = true,
                reminders = listOf(Reminder(NOW + 2 * DAY), Reminder(NOW + 9 * DAY, Repeat.WEEKLY)),
                createdAt = at(9), modifiedAt = at(9),
            ),
        )
        // Pinned by the list's Pin after it was written (NotesListScreen.kt:413, setPinned).
        val later = notes.importNote(
            Note(title = "Pinned from the list", body = "Held, then Pin.", createdAt = at(10), modifiedAt = at(10)),
        )
        notes.setPinned(listOf(later), true)
        // Pinned, moved to the trash, then put back.
        val back = notes.importNote(
            Note(title = "Back from the trash", body = "Put back.", pinned = true, createdAt = at(11), modifiedAt = at(11)),
        )
        notes.moveToTrash(listOf(back))
        notes.restore(listOf(back))
        // Pinned, a recording and a picture beside its text.
        val memo = notes.importNote(
            Note(title = "Voice memo", body = "Said on the way.", pinned = true, createdAt = at(12), modifiedAt = at(12)),
        )
        notes.addAttachment(
            memo,
            Attachment(kind = AttachmentKind.AUDIO, fileName = store.write(ByteArrayInputStream(AUDIO)),
                mimeType = "audio/mp4", sizeBytes = AUDIO.size.toLong(), durationMs = 12_345, createdAt = at(12)),
            0,
        )
        notes.addAttachment(
            memo,
            Attachment(kind = AttachmentKind.IMAGE, fileName = store.write(ByteArrayInputStream(PICTURE)),
                mimeType = "image/jpeg", sizeBytes = PICTURE.size.toLong(), createdAt = at(12)),
            1,
        )
        // Pinned, then archived (the list's Archive keeps the pin).
        val archived = notes.importNote(
            Note(title = "Old address", body = "12 rue des Oliviers.", pinned = true, createdAt = at(40), modifiedAt = at(40)),
        )
        notes.archive(listOf(archived))
        // Pinned, then moved to the trash.
        val trashed = notes.importNote(
            Note(title = "Draft", body = "Nothing worth keeping.", pinned = true, createdAt = at(20), modifiedAt = at(20)),
        )
        notes.moveToTrash(listOf(trashed))

        // Unpinned: a note, a list, an archived, a trashed and a labelled one.
        notes.importNote(Note(title = "Shopping later", body = "Bread.", createdAt = at(13), modifiedAt = at(13)))
        notes.importNote(
            Note(type = NoteType.LIST, title = "Packing", items = listOf(ListItem("Charger")),
                createdAt = at(14), modifiedAt = at(14)),
        )
        val boxes = notes.importNote(Note(title = "Moving boxes", body = "Books.", createdAt = at(60), modifiedAt = at(60)))
        notes.archive(listOf(boxes))
        val gone = notes.importNote(Note(title = "Nothing", body = "Old.", createdAt = at(25), modifiedAt = at(25)))
        notes.moveToTrash(listOf(gone))
        notes.importNote(
            Note(title = "Work plan", body = "Monday.", labels = listOf("Work"), createdAt = at(15), modifiedAt = at(15)),
        )
        // A label no note carries.
        notes.addLabel("Ideas")
    }

    private fun at(daysAgo: Long) = NOW - daysAgo * DAY

    private companion object {
        const val NOW = 1_764_000_000_000L
        const val DAY = 24L * 3600 * 1000
        const val TIMEOUT = 30_000L
        const val PASSWORD = "correct horse battery"

        // Pinned notes the seed leaves in the Notes folder: plain, checklist, picture, empty title, long, coloured,
        // labelled, the two alike, reminders, pinned from the list, put back, the memo.
        const val PINNED_ON_WALL = 13

        val PICTURE = ByteArray(4_096) { (it * 31 + 7).toByte() }.also {
            byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A).copyInto(it)
        }
        val AUDIO = ByteArray(8_192) { (it * 17 + 3).toByte() }

        // Shelf.open: Room's queries run where they are asked, its transactions on a thread of their own.
        private val direct = Executor { it.run() }

        fun open(application: Application): NotesDatabase =
            Room.inMemoryDatabaseBuilder(application, NotesDatabase::class.java)
                .allowMainThreadQueries()
                .setQueryExecutor(direct)
                .setTransactionExecutor(Executors.newSingleThreadExecutor())
                .build()
    }
}
