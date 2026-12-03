package com.yaz.notes.screenshot

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.MessageScreen
import com.yaz.notes.diagnostics.Diagnostics
import com.yaz.notes.diagnostics.DiagnosticsScreen
import com.yaz.notes.model.LockMethod
import com.yaz.notes.ui.LockScreen
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The pages around the notes, drawn by the app's own composables: Diagnostics over a fixed log, the lock page, and
 * NotesApp's opening and failed pages (MessageScreen with the app's own strings). The opening and failed pages hold
 * the clock: their progress mark turns for ever. Written as Frontr's PostCardScreenshotTest (fixed data handed to the
 * real screen, the capture ScreenshotBase's)
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostCardScreenshotTest.kt
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class PagesScreenshotTest : ScreenshotBase() {

    @Test
    fun diagnostics() {
        // The lines the app writes itself at start, then one failure, as the log holds them.
        Diagnostics.log.clear()
        Diagnostics.log.info("start", "process to activity 412 ms")
        Diagnostics.log.info("database", "opened encrypted in 380 ms, 8 notes, schema 1")
        Diagnostics.log.info("insets", "safe drawing top 63 px")
        Diagnostics.log.error("backup", "reading the backup", IllegalStateException())
        try {
            captureAll("diagnostics") { DiagnosticsScreen(onBack = {}) }
        } finally {
            Diagnostics.log.clear()
        }
    }

    @Test
    fun diagnosticsEmpty() {
        Diagnostics.log.clear()
        captureAll("diagnostics_empty") { DiagnosticsScreen(onBack = {}) }
    }

    @Test
    fun lock() = captureAll("lock") { LockScreen(method = LockMethod.BIOMETRIC, onUnlocked = {}) }

    @Test
    fun opening() = captureAll("opening", held = true) { MessageScreen("Opening") }

    @Test
    fun failed() = captureAll("failed", held = true) { MessageScreen("Notes cannot open its data on this device.") }
}
