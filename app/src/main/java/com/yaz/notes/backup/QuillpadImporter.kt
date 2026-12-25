package com.yaz.notes.backup

import android.content.Context
import android.net.Uri
import com.yaz.notes.core.printable
import com.yaz.notes.model.Folder
import com.yaz.notes.model.Json
import com.yaz.notes.model.JsonValue
import com.yaz.notes.model.ListItem
import com.yaz.notes.model.Note
import com.yaz.notes.model.NoteType
import com.yaz.notes.model.Reminder
import com.yaz.notes.model.asArray
import com.yaz.notes.model.asBool
import com.yaz.notes.model.asLong
import com.yaz.notes.model.asObject
import com.yaz.notes.model.asString
import com.yaz.notes.model.get
import java.io.File
import java.io.FileOutputStream

/**
 * NotallyX's QuillpadImporter: Quillpad's backup, a zip with backup.json and its media, or that JSON alone. Sounds and
 * other files are left out and counted.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/imports/quillpad/QuillpadImporter.kt#QuillpadImporter
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 * not ported: unzip, newFile (in app/src/main/java/com/yaz/notes/backup/NotesImporter.kt#unzip)
 */
internal class QuillpadImporter {

    fun import(app: Context, source: Uri, destination: File): ImportedNotes {
        val head = ByteArray(2)
        checkNotNull(app.contentResolver.openInputStream(source)).use { it.read(head) }
        val backupFile = File(destination, "backup.json")
        checkNotNull(app.contentResolver.openInputStream(source)).use { input ->
            if (String(head, Charsets.ISO_8859_1) == "PK") {
                unzip(destination, input)
            } else {
                // The JSON alone, no longer than the largest backup read.
                FileOutputStream(backupFile).use { output ->
                    val buffer = ByteArray(8192)
                    var len: Int
                    while (input.read(buffer).also { length -> len = length } > 0) {
                        output.write(buffer, 0, len)
                        if (output.channel.position() > BackupManager.MAX_JSON_BYTES) throw ZipRefusedException("too much text")
                    }
                }
            }
        }
        require(backupFile.isFile) { "backup.json not found in ZIP" }

        val quillpadBackup = requireNotNull(Json.parse(backupFile.readJson()).asObject()) { "not a Quillpad backup" }
        fun names(field: String) = quillpadBackup.get(field).asArray().mapNotNull { it.asObject() }
            .associate { it.get("id").asLong() to it.get("name").asString() }
        val notebookMap = names("notebooks")
        val tags = names("tags")
        val joins = quillpadBackup.get("joins").asArray().mapNotNull { it.asObject() }
            .groupBy({ it.get("noteId").asLong() }, { tags[it.get("tagId").asLong()].orEmpty() })
        val reminders = quillpadBackup.get("reminders").asArray().mapNotNull { it.asObject() }
            .groupBy { it.get("noteId").asLong() }

        val imported = ImportedNotes()
        quillpadBackup.get("notes").asArray().mapNotNull { it.asObject() }.forEach { quillpadNote ->
            val id = quillpadNote.get("id").asLong()
            val note = quillpadNote.toBaseNote(notebookMap, joins[id].orEmpty(), reminders[id].orEmpty(), destination, imported)
            imported.add(note)
        }
        return imported
    }

    private fun JsonValue.Obj.toBaseNote(
        notebookMap: Map<Long, String>,
        joins: List<String>,
        allReminders: List<JsonValue.Obj>,
        dataFolder: File,
        imported: ImportedNotes,
    ): Note {
        val isList = get("isList").asBool()
        val content = get("content").asString().printable()
        val (body, spans) =
            if (!isList && content.isNotEmpty()) {
                parseBodyAndSpans(content, content) { parseBodyAndSpansFromMarkdown(it) }
            } else {
                Pair("", emptyList())
            }

        val items = get("taskList").asArray().mapNotNull { it.asObject() }.map { task ->
            ListItem(body = task.get("content").asString(), checked = task.get("isDone").asBool())
        }
        val creationDate = get("creationDate").asLong()
        val modifiedDate = get("modifiedDate").asLong()

        val images = get("attachments").asArray().mapNotNull { it.asObject() }.mapNotNull { attachment ->
            when (attachment.get("type").asString()) {
                "AUDIO", "VIDEO" -> {
                    imported.leftOut += 1
                    null
                }
                else -> {
                    // The media are in their folder, or beside backup.json.
                    val fileName = attachment.get("fileName").asString()
                    val media = runCatching { ZipNames.resolve(dataFolder, "media/$fileName") }.getOrNull()
                    imported.getImage(dataFolder, if (media?.isFile == true) "media/$fileName" else fileName, "image/*", modifiedDate.toMillis())
                }
            }
        }

        val labels = mutableSetOf<String>()
        notebookMap[get("notebookId").asLong(-1)]?.let { labels.add(it) }
        get("tags").asArray().forEach { labels.add(it.asObject()?.get("name").asString()) }
        labels.addAll(joins)

        val reminders = (get("reminders").asArray().mapNotNull { it.asObject() } + allReminders)
            .mapNotNull { reminder -> reminder.get("date").asLong().takeIf { it > 0 }?.let { Reminder(atMillis = it.toMillis()) } }
        val isDeleted = get("isDeleted").asBool()

        return Note(
            type = if (isList) NoteType.LIST else NoteType.NOTE,
            folder =
                when {
                    isDeleted -> Folder.DELETED
                    get("isArchived").asBool() -> Folder.ARCHIVED
                    else -> Folder.NOTES
                },
            title = get("title").asString(),
            pinned = get("isPinned").asBool(),
            createdAt = creationDate.toMillis(),
            modifiedAt = modifiedDate.toMillis(),
            deletedAt = if (isDeleted) System.currentTimeMillis() else null,
            labels = labels.filter { it.isNotBlank() }.sorted(),
            body = body,
            spans = spans,
            items = items,
            attachments = images,
            reminders = reminders.distinct(),
        )
    }

    // Quillpad's seconds; a date already in milliseconds stays (theirs reads a reminder's seconds as milliseconds).
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/utils/MiscExtensions.kt#toMillis
    private fun Long.toMillis(): Long = if (this in 1..99_999_999_999) this * 1000 else coerceIn(0, 99_999_999_999_999)
}
