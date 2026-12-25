package com.yaz.notes.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.yaz.notes.crypto.AttachmentStore
import com.yaz.notes.crypto.BackupCrypto
import com.yaz.notes.data.NoteRepository
import com.yaz.notes.diagnostics.Diagnostics
import com.yaz.notes.model.BackupContent
import com.yaz.notes.model.BackupFormat
import com.yaz.notes.model.Note
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.security.GeneralSecurityException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

data class BackupReport(val notes: Int, val files: Int, val missing: Int, val bytes: Long, val millis: Long)

data class RestoreReport(
    val notes: Int,
    val files: Int,
    val labels: Int,
    val alreadyThere: Int,
    val missing: Int,
    val millis: Long,
)

/**
 * One file, sealed with a password: a zip holding the notes as JSON and the
 * attachments in clear, wrapped in [BackupCrypto].
 *
 * The clear zip only ever exists inside the app cache, for the time of the
 * operation, and is deleted whatever happens. What the user sees on their
 * drive or memory card is the sealed file.
 */
class BackupManager(
    context: Context,
    private val notes: NoteRepository,
    private val attachments: AttachmentStore,
) {
    private val appContext = context.applicationContext

    suspend fun writeTo(target: Uri, password: CharArray, now: Long): BackupReport =
        withContext(Dispatchers.IO) {
            val started = System.nanoTime()
            val staging = File.createTempFile(CacheSweep.BACKUP_PREFIX, ".zip", appContext.cacheDir)
            try {
                val all = notes.allNotes()
                val labels = notes.allLabels()
                var files = 0
                val missingAttachments = ArrayList<String>()
                ZipOutputStream(FileOutputStream(staging)).use { zip ->
                    zip.putNextEntry(ZipEntry(BackupFormat.JSON_ENTRY))
                    val json = BackupFormat.encode(
                        BackupContent(createdAt = now, notes = all, labels = labels),
                    )
                    zip.write(json.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                    for (note in all) {
                        for (attachment in note.attachments) {
                            if (backupAttachmentFile(zip, attachment.fileName)) {
                                files += 1
                            } else {
                                missingAttachments.add(attachment.fileName)
                            }
                        }
                    }
                }
                val written = appContext.contentResolver.openOutputStream(target, "wt")
                    ?: throw IllegalStateException("cannot write to the chosen file")
                try {
                    written.use { output ->
                        staging.inputStream().use { input ->
                            BackupCrypto.encrypt(password, input, output)
                        }
                    }
                } catch (e: Exception) {
                    // Half a backup is not left behind to be taken for one.
                    deleteDocument(target)
                    throw e
                }
                val millis = (System.nanoTime() - started) / 1_000_000
                // The count goes to the screen's message, no notification.
                // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/utils/backup/ExportExtensions.kt#postSkippedAttachmentsNotification
                val missing = missingAttachments.size
                Diagnostics.log.info("backup", "written: ${all.size} notes, $files files, $missing missing, $millis ms")
                BackupReport(
                    notes = all.size,
                    files = files,
                    missing = missing,
                    bytes = staging.length(),
                    millis = millis,
                )
            } finally {
                staging.delete()
            }
        }

    /**
     * Adds one attachment to the zip, false when its file is missing or does not decrypt: one bad picture does not
     * stop the backup. It is decrypted to a plain temporary file first, so the zip only gets whole files. Any other
     * failure (a full disk) still stops everything.
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/utils/backup/ExportExtensions.kt#backupAttachmentFile
     */
    private suspend fun backupAttachmentFile(zipFile: ZipOutputStream, name: String): Boolean {
        // CacheSweep's prefix: a killed run's leftover is swept at the next start.
        val file = File.createTempFile(CacheSweep.BACKUP_PREFIX, ".zip", appContext.cacheDir)
        return try {
            FileOutputStream(file).use { attachments.copyTo(name, it) }
            zipFile.putNextEntry(ZipEntry(BackupFormat.MEDIA_PREFIX + name))
            file.inputStream().use { it.copyTo(zipFile) }
            zipFile.closeEntry()
            true
        } catch (e: FileNotFoundException) {
            Diagnostics.log.error("backup", "a file is missing", e)
            false
        } catch (e: GeneralSecurityException) {
            Diagnostics.log.error("backup", "a file does not decrypt", e)
            false
        } finally {
            file.delete()
        }
    }

    // https://developer.android.com/training/data-storage/shared/documents-files
    private fun deleteDocument(uri: Uri) {
        try {
            DocumentsContract.deleteDocument(appContext.contentResolver, uri)
        } catch (e: Exception) {
            Diagnostics.log.error("backup", "removing the half written file", e)
        }
    }

    /**
     * Adds the notes of a backup to what is already there. Nothing is
     * replaced and nothing is erased, so a restore can never cost notes.
     * All of them or none; a note already there is not added again.
     */
    suspend fun restoreFrom(source: Uri, password: CharArray): RestoreReport =
        withContext(Dispatchers.IO) {
            val started = System.nanoTime()
            val staging = File.createTempFile(CacheSweep.RESTORE_PREFIX, ".zip", appContext.cacheDir)
            try {
                val input = appContext.contentResolver.openInputStream(source)
                    ?: throw IllegalStateException("cannot read the chosen file")
                input.use { stream ->
                    FileOutputStream(staging).use { output ->
                        BackupCrypto.decrypt(password, stream, output)
                    }
                }
                val report = readZip(staging)
                val millis = (System.nanoTime() - started) / 1_000_000
                Diagnostics.log.info(
                    "backup",
                    "restored: ${report.notes} notes, ${report.files} files, $millis ms",
                )
                report.copy(millis = millis)
            } finally {
                staging.delete()
            }
        }

    private suspend fun readZip(staging: File): RestoreReport {
        // The source's steps: read the notes, write their files into the app's store, then import everything into
        // the database in one call. Here a failure takes back the files written: all or nothing.
        // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/utils/backup/ImportExtensions.kt#importZip
        var content: BackupContent? = null
        // The notes not already there, the files they wait for, and where each was written here.
        var baseNotes = emptyList<Note>()
        val wanted = HashSet<String>()
        val importFiles = HashMap<String, String>()

        try {
            // Entry names are only keys here, never paths, so no traversal; the
            // caps on count and inflated bytes are GuardedZip's.
            GuardedZip(staging.inputStream(), ZipLimits.BACKUP).use { zipFile ->
                var entry = zipFile.nextEntry()
                while (entry != null) {
                    val name = entry.name
                    when {
                        name == BackupFormat.JSON_ENTRY -> {
                            val decoded = BackupFormat.decode(
                                zipFile.readCapped(MAX_JSON_BYTES).toString(Charsets.UTF_8),
                            )
                            content = decoded
                            baseNotes = decoded.notes.filter { notes.findDuplicateId(it) == null }
                            baseNotes.forEach { baseNote -> baseNote.attachments.forEach { wanted.add(it.fileName) } }
                        }
                        name.startsWith(BackupFormat.MEDIA_PREFIX) -> {
                            val localName = name.removePrefix(BackupFormat.MEDIA_PREFIX)
                            // The stream is not closed here, the zip owns it.
                            if (wanted.remove(localName)) importFiles[localName] = attachments.write(zipFile.stream)
                        }
                    }
                    entry = zipFile.nextEntry()
                }
            }
            val known = content ?: throw IllegalArgumentException("this file holds no Notes backup")
            val unused = HashMap(importFiles)
            var missing = 0
            val restored = baseNotes.map { baseNote ->
                baseNote.copy(
                    attachments = baseNote.attachments.mapNotNull { file ->
                        val localName = unused.remove(file.fileName)
                        if (localName == null) missing += 1
                        localName?.let { file.copy(fileName = it) }
                    },
                )
            }
            // Committed means kept: nothing may cancel between the rows and the return.
            val total = withContext(NonCancellable) { notes.importBackup(restored, known.labels) }
            return RestoreReport(
                notes = total,
                files = restored.sumOf { it.attachments.size },
                labels = known.labels.size,
                alreadyThere = known.notes.size - baseNotes.size,
                missing = missing,
                millis = 0,
            )
        } catch (e: Throwable) {
            // Nothing restored means nothing: the files of this run go too.
            withContext(NonCancellable) { importFiles.values.forEach { attachments.delete(it) } }
            throw e
        }
    }

    internal companion object {
        /** The notes as JSON are read in memory: 32 MiB is far above any real vault's text. */
        const val MAX_JSON_BYTES = 32 * 1024 * 1024
    }
}
