package com.yaz.notes.screenshot

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.model.NoteTimestamp
import com.yaz.notes.model.NoteType
import com.yaz.notes.ui.notes.NoteEditorScreen
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The editor drawn by the app's own NoteEditorScreen, the note read from Shelf's fixed notes through its real
 * repository: a coloured note with bold and italic words, and a checklist with ticked and unticked items.
 * Written as Frontr's PostCardScreenshotTest (fixed data handed to the real screen, the capture ScreenshotBase's)
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostCardScreenshotTest.kt
 * The picture waits for the note's title, read by the editor from Room's threads, with Compose's
 * waitUntilAtLeastOneExists (https://developer.android.com/develop/ui/compose/testing/synchronization).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class EditorScreenshotTest : ScreenshotBase() {

    private fun editor(name: String, ready: String, pick: (Shelf) -> Long, type: NoteType) {
        val shelf = Shelf.full(compose.activity.applicationContext)
        try {
            val id = pick(shelf)
            captureAll(name, interact = { compose.waitUntilAtLeastOneExists(hasText(ready), 10_000) }) {
                NoteEditorScreen(
                    noteId = id,
                    newType = type,
                    timestamp = NoteTimestamp.DATE_TIME,
                    onClose = {},
                    repository = shelf.notes,
                )
            }
        } finally {
            shelf.close()
        }
    }

    @Test
    fun note() = editor("editor_note", "Garden plan", { it.colouredId }, NoteType.NOTE)

    @Test
    fun list() = editor("editor_list", "Groceries", { it.listId }, NoteType.LIST)

    // The title of one word of 60 letters: it shrinks, never under 14 sp, then breaks; at 200 % and 360 dp too.
    // As note() above, from Frontr's PostCardScreenshotTest
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostCardScreenshotTest.kt
    @Test
    fun longWord() {
        val shelf = Shelf.colours(compose.activity.applicationContext)
        try {
            captureAll("editor_long_word", interact = { compose.waitUntilAtLeastOneExists(hasText(Shelf.LONG_WORD), 10_000) }) {
                NoteEditorScreen(
                    noteId = shelf.longWordId,
                    newType = NoteType.NOTE,
                    timestamp = NoteTimestamp.DATE_TIME,
                    onClose = {},
                    repository = shelf.notes,
                )
            }
        } finally {
            shelf.close()
        }
    }

    // The editor of a note of each colour, by day and by night, glass on and off: its text, date, title, boxes and
    // icons on the ground the zones really paint. As note() above, from Frontr's PostCardScreenshotTest
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostCardScreenshotTest.kt
    @Test
    fun colours() {
        val shelf = Shelf.colours(compose.activity.applicationContext)
        try {
            for ((colour, id) in shelf.colourIds) {
                val name = colour.name.lowercase().replaceFirstChar { it.uppercase() }
                val ready = { compose.waitUntilAtLeastOneExists(hasText(name), 10_000) }
                val body: @androidx.compose.runtime.Composable () -> Unit = {
                    NoteEditorScreen(
                        noteId = id,
                        newType = NoteType.NOTE,
                        timestamp = NoteTimestamp.DATE_TIME,
                        onClose = {},
                        repository = shelf.notes,
                    )
                }
                capture("editor_colour_${colour.name.lowercase()}", interact = ready, body = body)
                capture("editor_colour_${colour.name.lowercase()}", interact = ready, plain = true, body = body)
            }
        } finally {
            shelf.close()
        }
    }
}
