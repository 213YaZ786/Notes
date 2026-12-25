package com.yaz.notes.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.yaz.notes.core.printable
import com.yaz.notes.core.wholeCharacters
import com.yaz.notes.model.ListItem
import com.yaz.notes.model.Note
import com.yaz.notes.model.NoteRules
import com.yaz.notes.model.NoteType
import java.io.InputStream
import java.nio.charset.Charset

/**
 * NotallyX's PlainTextImporter: each text file chosen, or in the folder chosen and those inside it, is a note named by
 * the file, a list when it starts as one. A Markdown file's styles are read. Files that are no text are left out and
 * counted.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/imports/txt/PlainTextImporter.kt#PlainTextImporter
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 */
internal class PlainTextImporter {

    /** What theirs asks of androidx's DocumentFile. */
    private class DocumentFile(val uri: Uri, val name: String, val type: String?, val lastModified: Long) {
        val isDirectory: Boolean get() = type == DocumentsContract.Document.MIME_TYPE_DIR
    }

    fun import(app: Context, sources: List<Uri>): ImportedNotes {
        val imported = ImportedNotes()
        var files = 0
        fun readTxtFiles(file: DocumentFile, depth: Int) {
            files += 1
            if (files > ZipLimits.NOTALLY.maxEntries || depth > MAX_DEPTH) throw ZipRefusedException("too many files")
            when {
                file.isDirectory -> {
                    app.listFiles(file.uri).forEach { readTxtFiles(it, depth + 1) }
                }

                else -> {
                    if (file.type?.isTextMimeType() == false && !file.isMarkdownFile()) {
                        imported.leftOut += 1
                        return
                    }
                    var title = file.name.substringBeforeLast(".")
                    val read = app.readFileContents(file.uri)
                    if (read.length > NoteRules.MAX_BODY_CHAR_LENGTH) imported.cut = true
                    var content = read.take(NoteRules.MAX_BODY_CHAR_LENGTH).wholeCharacters()
                        .replace("\r\n", "\n").replace('\r', '\n').printable()
                    val listItems = mutableListOf<ListItem>()
                    // If content contains recognizable list syntax, prefer importing as LIST
                    // If its markdown there could only be a headerline, which is then the title of a LIST
                    val header = content.lineSequence().first().takeIf { file.isMarkdownFile() && it.startsWith("#") }
                    val listContent = if (header != null) content.substringAfter('\n', "").trimStart('\n') else content
                    listContent.findListSyntaxRegex()?.let { listSyntaxRegex ->
                        listItems.addAll(listContent.extractListItems(listSyntaxRegex))
                        if (listItems.isNotEmpty()) {
                            content = ""
                            header?.trimStart('#')?.trim()?.ifEmpty { null }?.let { title = it }
                        }
                    }

                    val (body, spans) =
                        if (file.isMarkdownFile() && listItems.isEmpty()) {
                            // Parse Markdown into body + spans, ignoring unsupported formatting
                            // Fallback to plain text if parser fails
                            parseBodyAndSpans(content, content) { parseBodyAndSpansFromMarkdown(it) }
                        } else Pair(content, emptyList())

                    imported.add(
                        Note(
                            type = if (listItems.isEmpty()) NoteType.NOTE else NoteType.LIST,
                            title = title,
                            createdAt = file.lastModified,
                            modifiedAt = file.lastModified,
                            body = body,
                            spans = spans,
                            items = listItems,
                        ),
                    )
                }
            }
        }
        sources.forEach { source ->
            val document = if (DocumentsContract.isTreeUri(source)) {
                DocumentsContract.buildDocumentUriUsingTree(source, DocumentsContract.getTreeDocumentId(source))
            } else {
                source
            }
            readTxtFiles(app.query(document), 0)
        }
        return imported
    }

    private fun String.isTextMimeType(): Boolean {
        return startsWith("text/") || this in APPLICATION_TEXT_MIME_TYPES
    }

    private fun DocumentFile.isMarkdownFile(): Boolean {
        return type.equals("text/markdown", ignoreCase = true) ||
            name.substringAfterLast('.', "").equals("md", ignoreCase = true)
    }

    // One document's row; a file whose provider tells nothing keeps the end of its address for a name.
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/documentfile/documentfile/src/main/java/androidx/documentfile/provider/TreeDocumentFile.java#getName
    private fun Context.query(uri: Uri): DocumentFile = runCatching {
        contentResolver.query(uri, COLUMNS, null, null, null)?.use { c ->
            if (!c.moveToNext()) return@use null
            DocumentFile(uri, c.getString(1).orEmpty(), c.getString(2), if (c.isNull(3)) 0 else c.getLong(3).coerceAtLeast(0))
        }
    }.getOrNull() ?: DocumentFile(uri, uri.lastPathSegment.orEmpty().substringAfterLast('/'), contentResolver.getType(uri), 0)

    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/documentfile/documentfile/src/main/java/androidx/documentfile/provider/TreeDocumentFile.java#listFiles
    // not ported: closeQuietly (platform: Kotlin's use closes the cursor)
    private fun Context.listFiles(uri: Uri): List<DocumentFile> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(uri, DocumentsContract.getDocumentId(uri))
        val results = ArrayList<DocumentFile>()
        checkNotNull(contentResolver.query(childrenUri, COLUMNS, null, null, null)).use { c ->
            while (c.moveToNext()) {
                val documentId = c.getString(0)
                val documentUri = DocumentsContract.buildDocumentUriUsingTree(uri, documentId)
                results.add(DocumentFile(documentUri, c.getString(1).orEmpty(), c.getString(2), if (c.isNull(3)) 0 else c.getLong(3).coerceAtLeast(0)))
            }
        }
        return results.sortedBy { it.name }
    }

    // As a share's text is read, at most the longest text and one character more; UTF-16 when the file says so.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/model/ModelExtensions.kt#generateBaseNote
    // not ported: generateBaseNote (in app/src/main/java/com/yaz/notes/core/SharedNote.kt#readText)
    private fun Context.readFileContents(uri: Uri): String = checkNotNull(contentResolver.openInputStream(uri)).buffered().use { inputStream ->
        val reader = inputStream.reader(inputStream.readBomAsCharset(Charsets.UTF_8))
        val text = StringBuilder()
        val buffer = CharArray(8 * 1024)
        while (text.length <= NoteRules.MAX_BODY_CHAR_LENGTH) {
            val n = reader.read(buffer, 0, minOf(buffer.size, NoteRules.MAX_BODY_CHAR_LENGTH + 1 - text.length))
            if (n < 0) break
            text.append(buffer, 0, n)
        }
        text.toString()
    }

    // The mark a text file starts with tells its encoding and is no part of the text.
    // https://raw.githubusercontent.com/square/okhttp/master/okhttp/src/commonJvmAndroid/kotlin/okhttp3/internal/-UtilJvm.kt#readBomAsCharset
    private fun InputStream.readBomAsCharset(default: Charset): Charset {
        for ((bom, charset) in UNICODE_BOMS) {
            mark(bom.size)
            val start = ByteArray(bom.size) { read().toByte() }
            if (start.contentEquals(bom)) return charset
            reset()
        }
        return default
    }

    companion object {
        /** Folders inside the folder chosen, no deeper. */
        private const val MAX_DEPTH = 32

        private val COLUMNS = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )

        // In okhttp's order: UTF-32's little mark starts as UTF-16's.
        private val UNICODE_BOMS = listOf(
            byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) to Charsets.UTF_8,
            byteArrayOf(0xFE.toByte(), 0xFF.toByte()) to Charsets.UTF_16BE,
            byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0, 0) to Charsets.UTF_32LE,
            byteArrayOf(0xFF.toByte(), 0xFE.toByte()) to Charsets.UTF_16LE,
            byteArrayOf(0, 0, 0xFE.toByte(), 0xFF.toByte()) to Charsets.UTF_32BE,
        )

        /** Texts whose type does not say so. */
        val APPLICATION_TEXT_MIME_TYPES =
            arrayOf(
                "application/json",
                "application/xml",
                "application/javascript",
                "application/xhtml+xml",
                "application/yaml",
            )
    }
}
