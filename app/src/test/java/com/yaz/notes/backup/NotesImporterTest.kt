package com.yaz.notes.backup

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.DocumentsContract
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.yaz.notes.crypto.AttachmentStore
import com.yaz.notes.crypto.KeyVault
import com.yaz.notes.data.NoteRepository
import com.yaz.notes.data.db.NotesDatabase
import com.yaz.notes.model.Folder
import com.yaz.notes.model.ListItem
import com.yaz.notes.model.Note
import com.yaz.notes.model.NoteRules
import com.yaz.notes.model.NoteType
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.reflect.Modifier
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

/**
 * Google Keep's, Quillpad's and text files' notes imported as NotallyX's own tests import them (Robolectric, an
 * in-memory database, the import, the notes read back), then damaged and hostile files: nothing is written.
 * The setup is NothingLostTest's.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/test/kotlin/com/philkes/notallyx/data/imports/google/GoogleKeepImporterTest.kt#createBaseNote
 * not ported: createBaseNote (platform: the expected note is written with Note's defaults)
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class NotesImporterTest {
    private lateinit var application: Application
    private lateinit var database: NotesDatabase
    private lateinit var notes: NoteRepository
    private lateinit var store: AttachmentStore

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
        notes = NoteRepository(database, clock = { NOW })
        store = AttachmentStore(application)
        File(application.filesDir, "media").deleteRecursively()
    }

    @After
    fun close() {
        database.close()
        KeyVault.forgetCache()
    }

    private fun document(name: String, bytes: ByteArray): Uri {
        val uri = Uri.parse("content://com.yaz.notes.test/$name")
        shadowOf(application.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(bytes) }
        return uri
    }

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun import(source: ImportSource, vararg uris: Uri): ImportReport =
        runBlocking { NotesImporter(application, notes, store).import(uris.toList(), source) }

    private fun stored(): List<Note> = runBlocking { notes.allNotes() }

    /** The import refused, with no note, label or file left, and no plain copy in the cache. */
    private fun assertRefused(source: ImportSource, vararg uris: Uri) {
        val failure = runCatching { import(source, *uris) }.exceptionOrNull()
        assertNotNull("$source took a bad file", failure)
        assertEquals(0, stored().size)
        assertEquals(emptyList<String>(), runBlocking { notes.allLabels() })
        assertEquals(emptyList<String>(), store.names())
        assertFalse(File(application.cacheDir, CacheSweep.IMPORT_FOLDER).exists())
    }

    // Google Keep.

    private val keepNote = """
        {"color":"MINT","isTrashed":false,"isPinned":true,"isArchived":false,
         "textContent":"Fig tree in February\nWater early",
         "textContentHtml":"<p dir=\"ltr\" style=\"margin:0\"><span style=\"font-weight:700\">Fig tree</span><span style=\"font-weight:400\"> in February</span></p><p dir=\"ltr\">Water early</p>",
         "title":"Garden","userEditedTimestampUsec":1729518341059120,"createdTimestampUsec":1729518000000000,
         "labels":[{"name":"Home"},{"name":"Plants"}],
         "attachments":[{"filePath":"fig.jpeg","mimetype":"image/jpeg"},{"filePath":"voice.3gp","mimetype":"audio/3gp"},{"filePath":"lost.png","mimetype":"image/png"}]}
    """.trimIndent()

    private val takeout = zip(
        "Takeout/Keep/Garden.json" to keepNote.toByteArray(),
        "Takeout/Keep/Garden.html" to "<html>Garden</html>".toByteArray(),
        "Takeout/Keep/fig.jpg" to JPEG,
        "Takeout/Keep/voice.3gp" to ByteArray(64),
        "Takeout/Keep/List.json" to """{"title":"Market","isArchived":true,"listContent":[{"text":"Oil","isChecked":true},{"text":"Honey","isChecked":false}],"userEditedTimestampUsec":1729518341059120}""".toByteArray(),
        "Takeout/Keep/Old.json" to """{"title":"Old","isTrashed":true,"textContent":"Gone","userEditedTimestampUsec":1729518341059120}""".toByteArray(),
        "Takeout/Keep/Labels.txt" to "Home\nPlants".toByteArray(),
        "Takeout/Settings.json" to """{"theme":"dark"}""".toByteArray(),
    )

    @Test
    fun `a Takeout zip gives its notes, lists, dates, labels, places and pictures`() {
        val report = import(ImportSource.GOOGLE_KEEP, document("takeout.zip", takeout))
        assertEquals(listOf(3, 1, 1, 0, 1), listOf(report.notes, report.files, report.missingFiles, report.alreadyThere, report.leftOut))
        val byTitle = stored().associateBy { it.title }
        val garden = byTitle.getValue("Garden")
        assertEquals("Fig tree in February\nWater early", garden.body)
        assertEquals(listOf(0 to 8), garden.spans.filter { it.bold }.map { it.start to it.end })
        assertEquals(listOf("Home", "Plants"), garden.labels.sorted())
        assertEquals(listOf(1729518000000L, 1729518341059L), listOf(garden.createdAt, garden.modifiedAt))
        assertTrue(garden.pinned)
        assertEquals(1, garden.attachments.size)
        assertEquals(JPEG.size.toLong(), garden.attachments.single().sizeBytes)
        val market = byTitle.getValue("Market")
        assertEquals(NoteType.LIST to Folder.ARCHIVED, market.type to market.folder)
        assertEquals(listOf(ListItem("Oil", checked = true), ListItem("Honey")), market.items)
        assertEquals(Folder.DELETED, byTitle.getValue("Old").folder)
        assertFalse(File(application.cacheDir, CacheSweep.IMPORT_FOLDER).exists())
    }

    @Test
    fun `the same Takeout twice brings nothing new`() {
        val uri = document("takeout.zip", takeout)
        import(ImportSource.GOOGLE_KEEP, uri)
        val names = store.names().sorted()
        val second = import(ImportSource.GOOGLE_KEEP, uri)
        assertEquals(listOf(0, 0, 3), listOf(second.notes, second.files, second.alreadyThere))
        assertEquals(3, stored().size)
        assertEquals(names, store.names().sorted())
    }

    @Test
    fun `wrong types and a damaged file in a Takeout leave the rest whole`() {
        val report = import(
            ImportSource.GOOGLE_KEEP,
            document(
                "odd.zip",
                zip(
                    "Keep/a.json" to """{"title":7,"textContent":["x"],"labels":"Home","attachments":{"a":1},"listContent":null,"isPinned":"yes","userEditedTimestampUsec":"now"}""".toByteArray(),
                    "Keep/b.json" to """{"title":"Cut","textCont""".toByteArray(),
                    "Keep/c.json" to """{"title":"Whole","textContent":"Words"}""".toByteArray(),
                ),
            ),
        )
        assertEquals(1, report.leftOut)
        assertEquals("Words", stored().single { it.title == "Whole" }.body)
    }

    @Test
    fun `a hostile zip writes nothing`() {
        for (source in listOf(ImportSource.GOOGLE_KEEP, ImportSource.QUILLPAD)) {
            assertRefused(source, document("cut.zip", takeout.copyOf(takeout.size / 3)))
            assertRefused(source, document("path.zip", zip("../../databases/notes.json" to keepNote.toByteArray())))
            assertRefused(source, document("bomb.zip", zip("Keep/a.json" to ByteArray(40 * 1024 * 1024))))
            assertRefused(source, document("empty.zip", ByteArray(0)))
            assertRefused(source, document("other.zip", zip("readme.txt" to "Hello".toByteArray())))
        }
    }

    @Test
    fun `a picture's name cannot lead outside the folder, nor a file that is no picture come in`() {
        val note = """{"title":"Out","textContent":"x","attachments":[{"filePath":"../../../secret.png","mimetype":"image/png"},{"filePath":"fake.png","mimetype":"image/png"}]}"""
        val report = import(ImportSource.GOOGLE_KEEP, document("out.zip", zip("Keep/a.json" to note.toByteArray(), "Keep/fake.png" to "<svg/>".toByteArray())))
        assertEquals(listOf(1, 0, 1, 1), listOf(report.notes, report.files, report.missingFiles, report.leftOut))
        assertEquals(emptyList<String>(), store.names())
    }

    // Quillpad.

    private val quillpad = """
        {"version":1,
         "notes":[
          {"id":4,"title":"Garden","content":"**Fig tree** in February","creationDate":1729518341,"modifiedDate":1729518400,"notebookId":2,"isPinned":true,
           "tags":[{"id":1,"name":"Plants"}],"attachments":[{"type":"IMAGE","fileName":"fig.jpg"},{"type":"AUDIO","fileName":"voice.mp3"}],
           "reminders":[{"id":1,"noteId":4,"name":"Water","date":1929518341}]},
          {"id":5,"title":"Market","isList":true,"taskList":[{"id":1,"content":"Oil","isDone":true},{"id":2,"content":"Honey","isDone":false}],"isArchived":true,"creationDate":1729518341,"modifiedDate":1729518341},
          {"id":6,"title":"Old","content":"Gone","isDeleted":true,"creationDate":1729518341,"modifiedDate":1729518341}],
         "notebooks":[{"id":2,"name":"Home"}]}
    """.trimIndent()

    @Test
    fun `a Quillpad zip gives its notes, tasks, notebooks, tags, reminders and pictures`() {
        val uri = document("quillpad.zip", zip("backup.json" to quillpad.toByteArray(), "media/fig.jpg" to JPEG, "media/voice.mp3" to ByteArray(32)))
        val report = import(ImportSource.QUILLPAD, uri)
        assertEquals(listOf(3, 1, 0, 1), listOf(report.notes, report.files, report.missingFiles, report.leftOut))
        val byTitle = stored().associateBy { it.title }
        val garden = byTitle.getValue("Garden")
        assertEquals("Fig tree in February", garden.body)
        assertEquals(listOf(0 to 8), garden.spans.filter { it.bold }.map { it.start to it.end })
        assertEquals(listOf("Home", "Plants"), garden.labels.sorted())
        assertEquals(1729518341000L, garden.createdAt)
        assertEquals(listOf(1929518341000L), garden.reminders.map { it.atMillis })
        assertEquals(listOf(ListItem("Oil", checked = true), ListItem("Honey")), byTitle.getValue("Market").items)
        assertEquals(Folder.DELETED, byTitle.getValue("Old").folder)
        assertEquals(listOf(0, 3), import(ImportSource.QUILLPAD, uri).let { listOf(it.notes, it.alreadyThere) })
    }

    @Test
    fun `a Quillpad JSON alone is read, a damaged or strange one refused`() {
        assertRefused(ImportSource.QUILLPAD, document("cut.json", quillpad.toByteArray().copyOf(200)))
        assertRefused(ImportSource.QUILLPAD, document("types.json", """{"notes":{"title":"x"}}""".toByteArray()))
        assertRefused(ImportSource.QUILLPAD, document("array.json", "[1,2]".toByteArray()))
        val report = import(ImportSource.QUILLPAD, document("quillpad.json", quillpad.toByteArray()))
        assertEquals(listOf(3, 0, 1, 1), listOf(report.notes, report.files, report.missingFiles, report.leftOut))
    }

    // Text files.

    private fun text(name: String, bytes: ByteArray) = import(ImportSource.PLAIN_TEXT, document(name, bytes))

    @Test
    fun `text and Markdown files are notes, or lists when they start as one`() {
        val report = import(
            ImportSource.PLAIN_TEXT,
            document("Garden.txt", "Fig tree\r\n**in February**".toByteArray()),
            document("Post.md", "Send the **parcel** and see [the office](https://example.org/post)".toByteArray()),
            document("market.md", "# Market\n\n- [ ] Dairy\n  - [x] Milk\n- [ ] Oil".toByteArray()),
        )
        assertEquals(3, report.notes)
        val byTitle = stored().associateBy { it.title }
        assertEquals("Fig tree\n**in February**", byTitle.getValue("Garden").body)
        val post = byTitle.getValue("Post")
        assertEquals("Send the parcel and see the office (https://example.org/post)", post.body)
        assertEquals("parcel", post.spans.single { it.bold }.let { post.body.substring(it.start, it.end) })
        val market = byTitle.getValue("Market")
        assertEquals(NoteType.LIST, market.type)
        assertEquals(listOf(ListItem("Dairy"), ListItem("Milk", checked = true, indent = 1), ListItem("Oil")), market.items)
    }

    @Test
    fun `the same text twice brings nothing new`() {
        text("Garden.txt", "Fig tree".toByteArray())
        assertEquals(1, text("Garden.txt", "Fig tree".toByteArray()).alreadyThere)
        assertEquals(1, stored().size)
    }

    @Test
    fun `UTF-16 and a marked UTF-8 are read, damaged bytes do not stop the import`() {
        text("le.txt", byteArrayOf(-1, -2) + "Tiẓri عمل".toByteArray(Charsets.UTF_16LE))
        text("be.txt", byteArrayOf(-2, -1) + "Tiẓri عمل".toByteArray(Charsets.UTF_16BE))
        text("bom.txt", byteArrayOf(-17, -69, -65) + "Tiẓri عمل".toByteArray())
        assertEquals(setOf("Tiẓri عمل"), stored().map { it.body }.toSet())
        text("damaged.txt", byteArrayOf(65, -61, 40, 0, 66))
        assertEquals(4, stored().size)
        assertFalse(stored().single { it.title == "damaged" }.body.contains('\u0000'))
    }

    /**
     * A folder as Android's picker gives it, [files] by their paths in it, answered as a provider of documents answers:
     * https://developer.android.com/guide/topics/providers/create-document-provider#queryChildDocuments
     */
    private class Documents(private val files: Map<String, String>) : ContentProvider() {
        override fun onCreate() = true

        override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?): Cursor {
            val columns = projection!!
            val id = DocumentsContract.getDocumentId(uri)
            val ids = if (uri.lastPathSegment == "children") files.keys.filter { it.substringBeforeLast('/', "") == id } else listOf(id)
            return MatrixCursor(columns).apply { ids.forEach { addRow(arrayOf<Any>(it, it.substringAfterLast('/'), files.getValue(it), 1_700_000_000_000L)) } }
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
    }

    @Test
    fun `a folder gives the text files in it and in its folders, the others left out`() {
        val authority = "com.yaz.notes.test.folder"
        val folder = DocumentsContract.Document.MIME_TYPE_DIR
        val files = mapOf(
            "root" to folder, "root/a.txt" to "text/plain", "root/b.jpg" to "image/jpeg",
            "root/in" to folder, "root/in/c.md" to "application/octet-stream",
        )
        ShadowContentResolver.registerProviderInternal(authority, Documents(files))
        val tree = DocumentsContract.buildTreeDocumentUri(authority, "root")
        for (id in listOf("root/a.txt", "root/in/c.md")) {
            shadowOf(application.contentResolver).registerInputStreamSupplier(DocumentsContract.buildDocumentUriUsingTree(tree, id)) {
                ByteArrayInputStream("Words of **$id**".toByteArray())
            }
        }
        val report = import(ImportSource.PLAIN_TEXT, tree)
        assertEquals(listOf(2, 1), listOf(report.notes, report.leftOut))
        assertEquals(mapOf("a" to "Words of **root/a.txt**", "c" to "Words of root/in/c.md"), stored().associate { it.title to it.body })
        assertEquals(setOf(1_700_000_000_000L), stored().map { it.createdAt }.toSet())
    }

    @Test
    fun `an empty file is a note of its name alone, or none`() {
        runCatching { text("Empty.txt", ByteArray(0)) }
        assertTrue(stored().all { it.title == "Empty" && it.body.isEmpty() })
    }

    @Test
    fun `a list of twenty thousand lines and a text too long keep to the longest text`() {
        val list = text("Long.txt", (1..20_000).joinToString("\n") { "- [ ] line $it" }.toByteArray())
        assertEquals(1, list.notes)
        assertEquals("line 1", stored().single().items.first().body)
        assertEquals(20_000, stored().single().items.size)
        val huge = text("Huge.txt", ByteArray(NoteRules.MAX_BODY_CHAR_LENGTH * 2) { 'a'.code.toByte() })
        assertTrue(huge.cut)
        assertEquals(NoteRules.MAX_BODY_CHAR_LENGTH, stored().single { it.title == "Huge" }.body.length)
    }

    private companion object {
        const val NOW = 1_764_000_000_000L
        val JPEG = byteArrayOf(-1, -40, -1, -32, 0, 16, 'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 0) + ByteArray(200) { it.toByte() }
    }
}
