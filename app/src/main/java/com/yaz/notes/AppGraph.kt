package com.yaz.notes

import android.app.Application
import android.os.Process
import android.os.SystemClock
import com.yaz.notes.backup.BackupManager
import com.yaz.notes.backup.CacheSweep
import com.yaz.notes.backup.NotallyImporter
import com.yaz.notes.backup.NotesImporter
import com.yaz.notes.core.StoreDoor
import com.yaz.notes.crypto.AttachmentStore
import com.yaz.notes.crypto.KeyVault
import com.yaz.notes.data.NoteRepository
import com.yaz.notes.data.SettingsRepository
import com.yaz.notes.data.db.NotesDatabase
import com.yaz.notes.diagnostics.Diagnostics
import com.yaz.notes.security.AppLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * An operation that lives longer than the screen: run on [externalScope], not on the caller's, so leaving Settings
 * or turning the screen neither stops it nor frees its tiles. [isWorking] is read by the tiles and by Store's door.
 * https://developer.android.com/topic/architecture/data-layer#make_an_operation_live_longer_than_the_screen
 */
class LongJob(private val externalScope: CoroutineScope, private val ended: () -> Unit) {
    private val working = MutableStateFlow(false)
    val isWorking: StateFlow<Boolean> = working.asStateFlow()

    /** Starts [operation] unless one already runs: then nothing is started and the result is false. */
    fun launch(operation: suspend () -> Unit): Boolean {
        if (!working.compareAndSet(false, true)) return false
        externalScope.launch {
            try {
                operation()
            } finally {
                working.value = false
                ended()
            }
        }
        return true
    }
}

/**
 * Hand made dependency graph. Small enough that a DI library would add more
 * than it saves. Everything is created on first use.
 */
object AppGraph {

    private lateinit var app: Application

    /**
     * Lives as long as the process. Work that must outlive a screen goes here. What a job lets through is logged and
     * closes nothing.
     * https://kotlinlang.org/docs/exception-handling.html#coroutineexceptionhandler
     */
    val appScope: CoroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default +
            CoroutineExceptionHandler { _, exception -> Diagnostics.log.error("app", "background work", exception) },
    )

    /** The backup, restore and import, one at a time; Store is told at the end when the app is out of sight. */
    val jobs = LongJob(appScope) { StoreDoor.leave(app) }

    val database: NotesDatabase by lazy { NotesDatabase.build(app) }

    val notes: NoteRepository by lazy { NoteRepository(database) }

    val attachments: AttachmentStore by lazy { AttachmentStore(app) }

    val settings: SettingsRepository by lazy { SettingsRepository(database) }

    val backup: BackupManager by lazy { BackupManager(app, notes, attachments) }

    val notallyImport: NotallyImporter by lazy { NotallyImporter(app, notes, attachments) }

    val notesImport: NotesImporter by lazy { NotesImporter(app, notes, attachments) }

    /** Locked until the settings say otherwise. */
    val lock: AppLock = AppLock()

    /**
     * Work that must reach the disk before the app goes to the background.
     * The open editor puts its note here. Written from the main thread and
     * read from it as well, but volatile costs nothing and removes the doubt.
     */
    @Volatile
    private var pendingWrite: (suspend () -> Unit)? = null

    private var pendingOwner: Any? = null

    /**
     * Called by the editor when it opens, with null when it closes. Only the [owner] that set the pending write takes
     * it away: the editor fading out leaves the new one's alone.
     */
    fun onPendingWrite(owner: Any, block: (suspend () -> Unit)?) {
        if (block == null && pendingOwner !== owner) return
        pendingOwner = owner
        pendingWrite = block
    }

    /**
     * Runs that work on the process scope. Called from onStop, which is the
     * last moment the system guarantees before it is free to kill the app.
     * A failure there reaches appScope's exception handler, which logs it.
     */
    fun flushPendingWrite() {
        val block = pendingWrite ?: return
        appScope.launch { block() }
    }

    fun init(application: Application) {
        app = application
    }

    /**
     * Opens the database off the main thread, reports what it found, empties
     * the trash after 30 days, drops media files no note points at, and wipes
     * the clear text cache left by a previous session. Counts only, never
     * content.
     */
    fun startupCheck() {
        appScope.launch {
            val log = Diagnostics.log
            // Plain copies a killed backup or import left in the cache: what is
            // older than this process cannot belong to a run of this process.
            // Android's guidance on cache files:
            // https://developer.android.com/training/data-storage/app-specific#internal-cache-create
            val processStart = System.currentTimeMillis() -
                (SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime())
            val swept = CacheSweep.sweep(app.cacheDir, processStart)
            if (swept > 0) log.info("backup", "$swept plain leftovers removed")
            val databaseFile = app.getDatabasePath(NotesDatabase.NAME)
            if (databaseFile.exists() && !KeyVault.exists(app)) {
                // Either a database from before encryption, or a restored
                // folder whose keys stayed on the other device.
                log.error("database", "the database file has no key on this device")
                return@launch
            }
            try {
                val started = System.nanoTime()
                val count = notes.count()
                val elapsedMs = (System.nanoTime() - started) / 1_000_000
                log.info("database", "opened encrypted in $elapsedMs ms, $count notes, schema 1")

                // The delay chosen in Settings, 0 for never. Settings that cannot be read throw here: nothing is
                // purged. Only now, at the start: nothing runs in the background.
                // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/viewmodel/preference/NotallyXPreferences.kt#autoRemoveDeletedNotesAfterDays
                val purge = notes.purgeTrash(settings.current().autoRemoveDeletedNotesAfterDays)
                if (purge.notes > 0) {
                    log.info("database", "trash purged: ${purge.notes} notes")
                }
                attachments.clearCache()
                val orphans = attachments.deleteOrphans(notes.allAttachmentFiles(), before = processStart)
                if (orphans > 0) log.info("media", "$orphans orphan files removed")
            } catch (cancel: CancellationException) {
                // Leaving the screen cancels the coroutine, and
                // CancellationException is an Exception. Caught below it would
                // be reported as a failure and would break the cancellation.
                throw cancel
            } catch (e: Exception) {
                log.error("database", "startup check", e)
            }
        }
    }
}
