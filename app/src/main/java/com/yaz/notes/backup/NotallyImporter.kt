package com.yaz.notes.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.yaz.notes.crypto.AttachmentStore
import com.yaz.notes.data.NoteRepository
import com.yaz.notes.diagnostics.Diagnostics
import com.yaz.notes.model.NotallyImport
import com.yaz.notes.model.NotallyRow
import com.yaz.notes.model.Note
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ImportReport(
    val notes: Int,
    val files: Int,
    val missingFiles: Int,
    val alreadyThere: Int,
    val millis: Long,
    /** Files the notes had that Notes does not take: sounds, drawings, what cannot be read. */
    val leftOut: Int = 0,
    /** A text was too long and lost its end. */
    val cut: Boolean = false,
)

/**
 * Reads a backup made by Notally: a zip holding its plain SQLite database and
 * the folders `Images` and `Audios`.
 *
 * Notes are added, never merged and never replacing anything; a note already
 * there is left out, so importing twice adds nothing. Media are re-encrypted into
 * this app's own store under new random names, and the clear copies pulled
 * out of the zip are deleted whatever happens.
 */
class NotallyImporter(
    context: Context,
    private val notes: NoteRepository,
    private val attachments: AttachmentStore,
) {
    private val appContext = context.applicationContext

    suspend fun importFrom(source: Uri): ImportReport = withContext(Dispatchers.IO) {
        val started = System.nanoTime()
        val work = File(appContext.cacheDir, CacheSweep.IMPORT_FOLDER)
        work.deleteRecursively()
        val media = File(work, "media")
        media.mkdirs()
        try {
            val database = unpack(source, work, media)
                ?: throw IllegalArgumentException("no Notally database in this file")
            val report = read(database, media)
            val millis = (System.nanoTime() - started) / 1_000_000
            Diagnostics.log.info(
                "import",
                "notally: ${report.notes} notes, ${report.files} files, " +
                    "${report.missingFiles} missing, $millis ms",
            )
            report.copy(millis = millis)
        } finally {
            work.deleteRecursively()
        }
    }

    /** Returns the database file, or null when the zip holds none. */
    private fun unpack(source: Uri, work: File, media: File): File? {
        var database: File? = null
        val input = appContext.contentResolver.openInputStream(source)
            ?: throw IllegalStateException("cannot read the chosen file")
        input.use { stream ->
            GuardedZip(stream, ZipLimits.NOTALLY).use { zip ->
                var entry = zip.nextEntry()
                while (entry != null) {
                    // A name that leaves the folder refuses the whole file
                    // (Android's zip path traversal recipe, see ZipNames);
                    // then only the last part is kept, the media being flat.
                    ZipNames.resolve(work, entry.name)
                    val name = File(entry.name).name
                    if (!entry.isDirectory && name.isNotEmpty()) {
                        val target = if (name == DATABASE_ENTRY) File(work, name) else File(media, name)
                        FileOutputStream(target).use { output -> zip.stream.copyTo(output) }
                        if (name == DATABASE_ENTRY) database = target
                    }
                    entry = zip.nextEntry()
                }
            }
        }
        return database
    }

    // The source's steps: read the notes, write their files into the app's store, then import everything into the
    // database in one call. Here a failure takes back the files written: all or nothing.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/utils/backup/ImportExtensions.kt#importZip
    private suspend fun read(database: File, media: File): ImportReport {
        val labels = ArrayList<String>()
        val baseNotes = ArrayList<Note>()
        // Read only: this file is never written back to.
        val sqlite = SQLiteDatabase.openDatabase(
            database.path,
            null,
            SQLiteDatabase.OPEN_READONLY,
        )
        sqlite.use { source ->
            // A database anyone may have written, before any query: SQLite's precautions for untrusted files.
            // https://sqlite.org/security.html (section 1.2, Untrusted SQLite Database Files)
            // A pragma that answers with a row needs rawQuery, and runs when its cursor is read.
            listOf("PRAGMA trusted_schema=OFF", "PRAGMA cell_size_check=ON", "PRAGMA mmap_size=0").forEach { pragma ->
                source.rawQuery(pragma, null).use { it.moveToFirst() }
            }
            source.rawQuery("PRAGMA quick_check", null).use { cursor ->
                require(cursor.moveToFirst() && cursor.getString(0) == "ok") { "the Notally database is damaged" }
            }
            source.rawQuery("SELECT value FROM Label", null).use { cursor ->
                while (cursor.moveToNext()) {
                    val label = cursor.getString(0)
                    if (label != null) labels.add(label)
                }
            }
            source.rawQuery("SELECT * FROM BaseNote", null).use { cursor ->
                val now = System.currentTimeMillis()
                while (cursor.moveToNext()) {
                    fun text(column: String, fallback: String = ""): String {
                        val index = cursor.getColumnIndex(column)
                        if (index < 0 || cursor.isNull(index)) return fallback
                        return cursor.getString(index) ?: fallback
                    }

                    fun number(column: String): Long {
                        val index = cursor.getColumnIndex(column)
                        if (index < 0 || cursor.isNull(index)) return 0
                        return cursor.getLong(index)
                    }

                    val row = NotallyRow(
                        type = text("type", "NOTE"),
                        folder = text("folder", "NOTES"),
                        color = text("color", "DEFAULT"),
                        title = text("title"),
                        pinned = number("pinned") != 0L,
                        timestamp = number("timestamp"),
                        labels = text("labels", "[]"),
                        body = text("body"),
                        spans = text("spans", "[]"),
                        items = text("items", "[]"),
                        images = text("images", "[]"),
                        audios = text("audios", "[]"),
                        reminder = text("reminder").ifBlank { null },
                    )
                    baseNotes.add(NotallyImport.toNote(row, now))
                }
            }
        }

        return importNotes(baseNotes, labels, media, notes, attachments)
    }

    private companion object {
        const val DATABASE_ENTRY = "NotallyDatabase"
    }
}
