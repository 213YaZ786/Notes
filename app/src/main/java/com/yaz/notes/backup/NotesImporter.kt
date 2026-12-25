package com.yaz.notes.backup

import android.content.Context
import android.net.Uri
import com.yaz.notes.R
import com.yaz.notes.core.printable
import com.yaz.notes.core.security.MediaCheck
import com.yaz.notes.core.wholeCharacters
import com.yaz.notes.crypto.AttachmentStore
import com.yaz.notes.data.NoteRepository
import com.yaz.notes.diagnostics.Diagnostics
import com.yaz.notes.model.Attachment
import com.yaz.notes.model.AttachmentKind
import com.yaz.notes.model.Note
import com.yaz.notes.model.NoteRules
import com.yaz.notes.model.TextSpan
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * The apps and files notes can come from, beside Notally's own backup. A zip is asked as any file: many file apps give
 * it another type.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/imports/NotesImporter.kt#ImportSource
 * not ported: getTextId, getIconId (platform: the dialog's rows are words)
 */
enum class ImportSource(val displayNameResId: Int, val mimeType: String) {
    GOOGLE_KEEP(R.string.import_google_keep, "*/*"),
    QUILLPAD(R.string.import_quillpad, "*/*"),
    PLAIN_TEXT(R.string.import_text_files, FOLDER_OR_FILE_MIMETYPE),
}

const val FOLDER_OR_FILE_MIMETYPE = "FOLDER_OR_FILE"

/**
 * The notes read from a file, their pictures named by their place in the folder unpacked; the files [leftOut] (sounds,
 * drawings, what could not be read) and the pictures [missing], counted; [cut] when a text was past the longest one.
 */
internal class ImportedNotes {
    val baseNotes = ArrayList<Note>()
    var leftOut = 0
    var missing = 0
    var cut = false

    /** The characters kept in all, at most those of the largest backup read. */
    private var total = 0L

    // The pictures already taken: one file is one note's.
    private val images = HashSet<String>()

    /** [note] within the longest text a row holds, counted with the others. */
    fun add(note: Note) {
        val max = NoteRules.MAX_BODY_CHAR_LENGTH
        var left = max
        val items = note.items.map { it.copy(body = it.body.printable()) }.takeWhile { item ->
            left -= item.body.length + 1
            left >= 0
        }
        val body = note.body.take(max).wholeCharacters()
        if (items.size < note.items.size || body.length < note.body.length) cut = true
        total += body.length + items.sumOf { it.body.length + 1L }
        if (total > BackupManager.MAX_JSON_BYTES) throw ZipRefusedException("too much text")
        baseNotes.add(note.copy(title = note.title.take(MAX_TITLE).wholeCharacters().printable(), body = body, items = items))
    }

    /** The picture [name] of the [folder] unpacked, if it is one by its own bytes, small enough and not taken yet. */
    fun getImage(folder: File, name: String, mimeType: String, timestamp: Long): Attachment? {
        val file = runCatching { ZipNames.resolve(folder, name) }.getOrNull()
        if (file == null || !file.isFile) {
            missing += 1
            return null
        }
        val head = file.inputStream().use { input -> ByteArray(64).let { it.copyOf(input.read(it).coerceAtLeast(0)) } }
        val picture = MediaCheck.kind(head) == MediaCheck.Kind.IMAGE && file.length() <= AttachmentStore.MAX_READ
        if (!picture || !images.add(file.canonicalPath)) {
            leftOut += 1
            return null
        }
        return Attachment(
            kind = AttachmentKind.IMAGE,
            fileName = name,
            mimeType = mimeType.takeIf { IMAGE_TYPE.matches(it) } ?: "image/*",
            sizeBytes = file.length(),
            createdAt = timestamp,
        )
    }

    private companion object {
        /** Keep's titles go to 999 characters. */
        const val MAX_TITLE = 1000
        val IMAGE_TYPE = Regex("image/[a-z0-9.+-]{1,40}")
    }
}

/** [parse] on [input], the raw text when it cannot be read as one, however deep it is nested. */
internal fun parseBodyAndSpans(input: String, fallback: String, parse: (String) -> Pair<String, List<TextSpan>>): Pair<String, List<TextSpan>> =
    try {
        parse(input)
    } catch (e: Exception) {
        Pair(fallback, emptyList())
    } catch (e: StackOverflowError) {
        Pair(fallback, emptyList())
    }

/**
 * NotallyX's import of another app's notes: read, their pictures taken in, what is already here left out, then all of
 * them in one write. Whole or not at all, one import at a time (AppGraph.jobs).
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/imports/NotesImporter.kt#import
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 */
class NotesImporter(
    context: Context,
    private val notes: NoteRepository,
    private val attachments: AttachmentStore,
) {
    private val app = context.applicationContext

    suspend fun import(uris: List<Uri>, importSource: ImportSource): ImportReport = withContext(Dispatchers.IO) {
        val tempDir = File(app.cacheDir, CacheSweep.IMPORT_FOLDER)
        tempDir.deleteRecursively()
        tempDir.mkdirs()
        try {
            val imported = when (importSource) {
                ImportSource.GOOGLE_KEEP -> GoogleKeepImporter().import(app, uris.first(), tempDir)
                ImportSource.QUILLPAD -> QuillpadImporter().import(app, uris.first(), tempDir)
                ImportSource.PLAIN_TEXT -> PlainTextImporter().import(app, uris)
            }
            require(imported.baseNotes.isNotEmpty()) { "no note in this file" }
            val report = importNotes(
                baseNotes = imported.baseNotes,
                labels = imported.baseNotes.flatMap { it.labels }.distinct().sorted(),
                media = tempDir,
                notes = notes,
                attachments = attachments,
                // A text file has no date of its own: the same words are the same note.
                sameDate = importSource != ImportSource.PLAIN_TEXT,
            )
            Diagnostics.log.info("import", "$importSource: ${report.notes} notes, ${report.files} files, ${imported.leftOut} left out")
            report.copy(missingFiles = imported.missing, leftOut = imported.leftOut, cut = imported.cut)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}

/**
 * The source's importFiles then importBackup: what is already there is decided before anything is written, on the files
 * each note can bring. A failure takes back the files written: all or nothing.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/utils/backup/ImportExtensions.kt#importZip
 * not ported: importZip (platform: its reading steps are each importer's own, its writing steps are here)
 */
internal suspend fun importNotes(
    baseNotes: List<Note>,
    labels: List<String>,
    media: File,
    notes: NoteRepository,
    attachments: AttachmentStore,
    sameDate: Boolean = true,
): ImportReport {
    var missing = 0
    var alreadyThere = 0
    val fresh = baseNotes.mapNotNull { baseNote ->
        val present = baseNote.attachments.filter { File(media, it.fileName).isFile }
        val sought = baseNote.copy(attachments = present, createdAt = if (sameDate) baseNote.createdAt else 0)
        if (notes.findDuplicateId(sought) != null) {
            alreadyThere += 1
            null
        } else {
            missing += baseNote.attachments.size - present.size
            baseNote.copy(attachments = present)
        }
    }
    val importFiles = ArrayList<String>()
    try {
        val restored = fresh.map { baseNote ->
            baseNote.copy(
                attachments = baseNote.attachments.map { file ->
                    val source = File(media, file.fileName)
                    val localName = source.inputStream().use { attachments.write(it) }
                    importFiles.add(localName)
                    file.copy(fileName = localName, sizeBytes = source.length())
                },
            )
        }
        // Committed means kept: nothing may cancel between the rows and the return.
        val total = withContext(NonCancellable) { notes.importBackup(restored, labels) }
        return ImportReport(
            notes = total,
            files = importFiles.size,
            missingFiles = missing,
            alreadyThere = alreadyThere,
            millis = 0,
        )
    } catch (e: Throwable) {
        withContext(NonCancellable) { importFiles.forEach { attachments.delete(it) } }
        throw e
    }
}

/**
 * A zip unpacked under its own names, each kept inside the folder, its entries counted and capped (GuardedZip). Keep's
 * second copy of each note, a page of HTML, is not written.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/imports/google/GoogleKeepImporter.kt#unzip
 */
internal fun unzip(destinationPath: File, inputStream: InputStream): File {
    GuardedZip(inputStream, ZipLimits.NOTALLY).use { zis ->
        var zipEntry = zis.nextEntry()
        while (zipEntry != null) {
            val newFile = ZipNames.resolve(destinationPath, zipEntry.name)
            if (!zipEntry.isDirectory && !newFile.extension.equals("html", ignoreCase = true)) {
                newFile.parentFile?.mkdirs()
                FileOutputStream(newFile).use { zis.stream.copyTo(it) }
            }
            zipEntry = zis.nextEntry()
        }
    }
    return destinationPath
}

/** A JSON file of the folder unpacked, refused past the size of the largest backup read. */
internal fun File.readJson(): String {
    if (length() > BackupManager.MAX_JSON_BYTES) throw ZipRefusedException("a file is bigger than ${BackupManager.MAX_JSON_BYTES} bytes")
    return readText()
}
