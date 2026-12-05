package com.yaz.notes.screenshot

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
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
 * A note held on the wall, as a finger does it: a real long press on the pinned note of the real NotesListScreen over
 * Shelf's notes opens HoldMenu, the wall blurred behind it, the note lifted crisp, its actions as GlassMenu's groups.
 * The menu is a Dialog, so the picture is the window's (captureScreenRoboImage). Pictures wall_menu on a phone and a
 * tablet by day and by night, then its 200 % text and 360 dp edges; wall_menu_trash the Trash's own actions.
 * Ported from Frontr's PostMenuScreenshotTest (holdPost: Compose's longClick, then frames for the lift, the blur and
 * the groups to settle; menu with window = true)
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostMenuScreenshotTest.kt#PostMenuScreenshotTest
 * not ported: menuFont200's own frame (ScreenshotBase's captureEdge takes the window too), Home, the posts and Koin
 * (the wall and Shelf here)
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class HoldMenuScreenshotTest : ScreenshotBase() {

    // PostMenuScreenshotTest's holdPost: the wall's first list arrives, then Compose's own longClick on the note's
    // title and frames for the menu to settle.
    private fun hold(title: String) = {
        compose.waitUntilAtLeastOneExists(hasText(title), 10_000)
        compose.onNodeWithText(title).performTouchInput { longClick() }
        repeat(30) { compose.mainClock.advanceTimeByFrame() }
        compose.waitForIdle()
    }

    private fun menu(name: String, title: String, folder: Folder) {
        val shelf = Shelf.full(compose.activity.applicationContext)
        try {
            val interact = hold(title)
            capture(name, interact = interact, window = true) { Wall(shelf, folder) }
            captureEdge(name, interact = interact, window = true) { Wall(shelf, folder) }
        } finally {
            shelf.close()
        }
    }

    @androidx.compose.runtime.Composable
    private fun Wall(shelf: Shelf, folder: Folder) {
        NotesListScreen(
            folder = folder,
            label = null,
            query = "",
            onQueryChange = {},
            columns = 2,
            onColumnsChange = {},
            labels = listOf("Family", "Ideas", "Travel", "Work"),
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

    @Test
    fun notes() = menu("wall_menu", "Passport renewal", Folder.NOTES)

    @Test
    fun trash() = menu("wall_menu_trash", "Meeting moved", Folder.DELETED)
}
