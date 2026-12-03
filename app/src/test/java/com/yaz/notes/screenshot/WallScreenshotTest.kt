package com.yaz.notes.screenshot

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.model.DockItem
import com.yaz.notes.model.Folder
import com.yaz.notes.model.NoteTimestamp
import com.yaz.notes.ui.notes.NotesListScreen
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The wall of notes drawn by the app's own NotesListScreen over Shelf's fixed notes, read through its real
 * repository: Notes, Archive, Trash, one label and a search, each full and empty, in the grid and in the list.
 * Written as Frontr's PostCardScreenshotTest (fixed data handed to the real screen, the capture ScreenshotBase's)
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostCardScreenshotTest.kt
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class WallScreenshotTest : ScreenshotBase() {

    // Room hands the first list over from its own threads, after the frame waitForIdle sees: the picture waits
    // until the page shows [ready], a word of its notes or of its empty state, with Compose's
    // waitUntilAtLeastOneExists (https://developer.android.com/develop/ui/compose/testing/synchronization).
    private fun shows(ready: String) = {
        compose.waitUntilAtLeastOneExists(hasText(ready, substring = true), 10_000)
    }

    private fun wall(
        name: String,
        ready: String,
        full: Boolean = true,
        folder: Folder = Folder.NOTES,
        label: String? = null,
        query: String = "",
        columns: Int = 2,
        colours: Boolean = false,
    ) {
        val context = compose.activity.applicationContext
        val shelf = when {
            colours -> Shelf.colours(context)
            full -> Shelf.full(context)
            else -> Shelf.empty(context)
        }
        try {
            captureAll(name, interact = shows(ready)) {
                NotesListScreen(
                    folder = folder,
                    label = label,
                    query = query,
                    onQueryChange = {},
                    columns = columns,
                    onColumnsChange = {},
                    labels = if (full) listOf("Family", "Ideas", "Travel", "Work") else emptyList(),
                    onFolder = {},
                    onLabel = {},
                    dockOrder = DockItem.entries.toList(),
                    timestamp = NoteTimestamp.DATE_TIME,
                    onDockReorder = {},
                    onHome = {},
                    onSettings = {},
                    onOpen = {},
                    onCreate = {},
                    repository = shelf.notes,
                )
            }
        } finally {
            shelf.close()
        }
    }

    @Test
    fun notes() = wall("wall_notes", "Passport renewal")

    @Test
    fun notesList() = wall("wall_notes_list", "Passport renewal", columns = 1)

    @Test
    fun notesEmpty() = wall("wall_notes_empty", "No notes yet", full = false)

    @Test
    fun archive() = wall("wall_archive", "Old address", folder = Folder.ARCHIVED)

    @Test
    fun archiveEmpty() = wall("wall_archive_empty", "Nothing archived", full = false, folder = Folder.ARCHIVED)

    @Test
    fun trash() = wall("wall_trash", "Meeting moved", folder = Folder.DELETED)

    @Test
    fun trashEmpty() = wall("wall_trash_empty", "The trash is empty", full = false, folder = Folder.DELETED)

    @Test
    fun label() = wall("wall_label", "Short body", label = "Work")

    // A label no note carries yet: the page shows the label's own empty state.
    @Test
    fun labelEmpty() = wall("wall_label_empty", "No note with this label", label = "Ideas")

    // One note of each colour, by day and by night, glass on and off, at 200 % and 360 dp, the 60-letter one-word
    // title first. As Frontr's PostCardScreenshotTest, fixed data handed to the real screen
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostCardScreenshotTest.kt
    @Test
    fun colours() = wall("wall_colours", "Coral", colours = true)

    // The same notes in one column, each card the window's width.
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostCardScreenshotTest.kt
    @Test
    fun coloursList() = wall("wall_colours_list", "Coral", colours = true, columns = 1)

    @Test
    fun search() = wall("wall_search", "Garden plan", query = "garden")

    @Test
    fun searchNone() = wall("wall_search_none", "Nothing found", query = "zebra")
}
