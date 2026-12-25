package com.yaz.notes.backup

import android.content.Context
import android.net.Uri
import com.yaz.notes.diagnostics.Diagnostics
import com.yaz.notes.model.Folder
import com.yaz.notes.model.Json
import com.yaz.notes.model.ListItem
import com.yaz.notes.model.Note
import com.yaz.notes.model.NoteType
import com.yaz.notes.model.asArray
import com.yaz.notes.model.asBool
import com.yaz.notes.model.asLong
import com.yaz.notes.model.asObject
import com.yaz.notes.model.asString
import com.yaz.notes.model.get
import com.yaz.notes.core.printable
import java.io.File

/**
 * NotallyX's GoogleKeepImporter: Google Takeout's zip, one JSON file per note with its pictures beside it. Sounds and
 * other files are left out and counted, as a JSON file that cannot be read; one that is no note is passed over. Keep's
 * colours are not mapped, as theirs.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/imports/google/GoogleKeepImporter.kt#GoogleKeepImporter
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 * not ported: unzip, newFile (in app/src/main/java/com/yaz/notes/backup/NotesImporter.kt#unzip)
 */
internal class GoogleKeepImporter {

    fun import(app: Context, source: Uri, destination: File): ImportedNotes {
        val dataFolder = checkNotNull(app.contentResolver.openInputStream(source)).use { unzip(destination, it) }
        val noteFiles =
            dataFolder
                .walkTopDown()
                .filter { file -> file.isFile && file.extension.equals("json", ignoreCase = true) }
                .toList()
        val imported = ImportedNotes()
        noteFiles.forEach { file ->
            val googleKeepNote =
                try {
                    file.readJson().let { Json.parse(it) }.asObject()
                } catch (e: IllegalArgumentException) {
                    if (e is ZipRefusedException) throw e
                    Diagnostics.log.error("import", "Could not parse a note from JSON: ${e.javaClass.simpleName}")
                    imported.leftOut += 1
                    null
                }
            // Takeout holds other apps' files too.
            val isNote = googleKeepNote != null && NOTE_FIELDS.any { it in googleKeepNote.fields }
            if (isNote) {
                val relativePath = file.parentFile!!.toRelativeString(dataFolder)
                imported.add(googleKeepNote.parseToBaseNote(relativePath, dataFolder, imported))
            }
        }
        return imported
    }

    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/imports/google/GoogleKeepNote.kt#GoogleKeepNote
    private fun com.yaz.notes.model.JsonValue.Obj.parseToBaseNote(relativePath: String, dataFolder: File, imported: ImportedNotes): Note {
        val textContent = get("textContent").asString().printable()
        val textContentHtml = get("textContentHtml").asString().printable()
        val (body, spans) =
            parseBodyAndSpans(textContentHtml, textContent) { html ->
                parseBodyAndSpansFromHtml(
                    html,
                    paragraphsAsNewLine = true,
                    brTagsAsNewLine = true,
                )
            }.let { if (it.first.isBlank()) Pair(textContent, emptyList()) else it }

        val userEditedTimestampUsec = get("userEditedTimestampUsec").asLong().coerceAtLeast(0)
        val createdTimestampUsec = get("createdTimestampUsec").asLong().coerceAtLeast(0)
        val timestamp = (if (createdTimestampUsec > 0) createdTimestampUsec else userEditedTimestampUsec) / 1000
        val (pictures, files) = get("attachments").asArray().mapNotNull { it.asObject() }
            .partition { it.get("mimetype").asString().startsWith("image") }
        imported.leftOut += files.size
        val images =
            pictures.mapNotNull { attachment ->
                val filePath = attachment.get("filePath").asString()
                val localName = "${relativePath.ifEmpty { null }?.let { "$it/" } ?: ""}$filePath"
                // Takeout names a picture .jpeg in the note and .jpg in the zip.
                val jpg = localName.removeSuffix(".jpeg") + ".jpg"
                val present = localName.endsWith(".jpeg") && !File(dataFolder, localName).isFile &&
                    runCatching { ZipNames.resolve(dataFolder, jpg) }.getOrNull()?.isFile == true
                imported.getImage(dataFolder, if (present) jpg else localName, attachment.get("mimetype").asString(), timestamp)
            }
        val items =
            get("listContent").asArray().mapNotNull { it.asObject() }.map { item ->
                // Google Keep doesn't have explicit child/indentation info
                ListItem(body = item.get("text").asString(), checked = item.get("isChecked").asBool())
            }
        val isTrashed = get("isTrashed").asBool()

        return Note(
            type = if (items.isNotEmpty()) NoteType.LIST else NoteType.NOTE,
            folder =
                when {
                    isTrashed -> Folder.DELETED
                    get("isArchived").asBool() -> Folder.ARCHIVED
                    else -> Folder.NOTES
                },
            title = get("title").asString(),
            pinned = get("isPinned").asBool(),
            createdAt = timestamp,
            modifiedAt = userEditedTimestampUsec / 1000,
            deletedAt = if (isTrashed) System.currentTimeMillis() else null,
            labels = get("labels").asArray().mapNotNull { it.asObject()?.get("name").asString().ifBlank { null } },
            body = body,
            spans = spans,
            items = items,
            attachments = images,
        )
    }

    private companion object {
        val NOTE_FIELDS = listOf("textContent", "listContent", "userEditedTimestampUsec")
    }
}
