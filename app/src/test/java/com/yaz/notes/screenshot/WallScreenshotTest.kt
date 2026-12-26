package com.yaz.notes.screenshot

import android.os.Looper
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import com.yaz.notes.ui.component.LocalLeftHanded
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.model.DockItem
import com.yaz.notes.model.Folder
import com.yaz.notes.model.NoteTimestamp
import com.yaz.notes.ui.notes.NotesListScreen
import com.yaz.notes.ui.notes.NoteMoves
import com.yaz.notes.AppGraph
import com.yaz.notes.model.Note
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowViewRootImpl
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

    // requests.md point 9: the search opened by its magnifier, focused and empty. Once the notes are drawn the clock
    // is stopped, so the field's blinking cursor does not keep waitForIdle busy (ScreenshotBase's held), the magnifier
    // tapped and the clock moved by hand while the cursor is shown: Compose's mainClock, autoAdvance off and
    // advanceTimeBy (https://developer.android.com/develop/ui/compose/testing/synchronization). With the clock
    // stopped, waitForIdle hands the tap's state change to the recomposer, advanceTimeBy then draws the field, and
    // once more the focus its LaunchedEffect asks for, with the cursor: 200 ms in all, inside the cursor's first
    // half second shown (foundation's CursorAnimationState blinks 500 ms on, 500 ms off).
    private fun opensEmpty(ready: String) = {
        shows(ready)()
        windowFocusChanged(true)
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("Search").performClick()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(100)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(100)
    }

    // The activity's window given focus as Robolectric's ActivityController does after a recreate: its setup, the one
    // ActivityScenario runs, leaves the window unfocused, and Compose's text field draws its cursor only in a focused
    // window (CoreTextField's showCursor reads windowInfo.isWindowFocused).
    // https://github.com/robolectric/robolectric/blob/master/shadows/framework/src/main/java/org/robolectric/android/controller/ActivityController.java#windowFocusChanged
    private fun windowFocusChanged(hasFocus: Boolean) {
        val shadowMainLooper = shadowOf(Looper.getMainLooper())
        var root = getViewRoot()
        if (root == null) {
            // root can be null if the looper was paused while the window was attached: flushed, then tried again.
            shadowMainLooper.idle()
            root = requireNotNull(getViewRoot())
            Shadow.extract<ShadowViewRootImpl>(root).callDispatchResized()
        }
        Shadow.extract<ShadowViewRootImpl>(root).callWindowFocusChanged(hasFocus)
        shadowMainLooper.idleIfPaused()
    }

    // ActivityController#getViewRoot: the decor view's ViewRootImpl, a hidden method on the SDK's stubs, so reached
    // by reflection.
    private fun getViewRoot(): Any? =
        View::class.java.getMethod("getViewRootImpl").invoke(compose.activity.window.decorView)

    // [open] draws the search opened and empty; [arabic] adds the right-to-left pictures.
    private fun wall(
        name: String,
        ready: String,
        full: Boolean = true,
        folder: Folder = Folder.NOTES,
        label: String? = null,
        query: String = "",
        columns: Int = 2,
        colours: Boolean = false,
        open: Boolean = false,
        arabic: Boolean = false,
        leftHanded: Boolean = false,
        select: Boolean = false,
        more: Boolean = false,
        moved: Boolean = false,
        phone: Boolean = false,
    ) {
        val context = compose.activity.applicationContext
        val shelf = when {
            colours -> Shelf.colours(context)
            full -> Shelf.full(context)
            else -> Shelf.empty(context)
        }
        // A move just made, its Undo pane up; the notes themselves stay, so every picture draws the same wall.
        val moves = NoteMoves(AppGraph.appScope)
        if (moved) moves.offer(shelf.notes, listOf(Note(id = -1)), Folder.DELETED)
        val selects = {
            shows(ready)()
            compose.onNodeWithText(ready).performTouchInput { longClick() }
            compose.waitForIdle()
            compose.onNodeWithText("Select").performClick()
            compose.waitForIdle()
            if (more) compose.onNodeWithContentDescription("More").performClick()
        }
        val interact = if (open) opensEmpty(ready) else if (select) selects else shows(ready)
        val page: @Composable () -> Unit = {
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
                moves = moves,
            )
        }
        val body: @Composable () -> Unit = {
            CompositionLocalProvider(LocalLeftHanded provides leftHanded) { page() }
        }
        try {
            // Under the phone's own schemes (PhoneSchemes), the phone alone, as Dialer's Scheme2026ScreenshotTest.
            // https://raw.githubusercontent.com/213YaZ786/Dialer/main/app/src/test/java/com/yaz/dialer/screenshot/Scheme2026ScreenshotTest.kt#both
            if (phone) {
                captureScheme("scheme2026_${name}_light_seed_night", Scheme2026LightSeedNight, true, interact, body)
                captureScheme("scheme2026_${name}_dark_seed_day", Scheme2026DarkSeedDay, false, interact, body)
                return
            }
            captureAll(name, interact = interact, window = more, body = body)
            if (arabic) captureArabic(name, interact = interact, body = body)
        } finally {
            shelf.close()
        }
    }

    @Test
    fun notes() = wall("wall_notes", "Passport renewal")

    // The wall with its dock, then the archive (its round pane on), the wall in choosing mode, on the phone's schemes,
    // where a container's ink is not what the app's own palette shows (requests.md point 38).
    // https://raw.githubusercontent.com/213YaZ786/Dialer/main/app/src/test/java/com/yaz/dialer/screenshot/Scheme2026ScreenshotTest.kt#tabsDialpadButton
    @Test
    fun notesOnThePhone() = wall("wall_notes", "Passport renewal", phone = true)

    @Test
    fun archiveOnThePhone() = wall("wall_archive", "Old address", folder = Folder.ARCHIVED, phone = true)

    @Test
    fun selectionOnThePhone() = wall("wall_selection", "Passport renewal", select = true, phone = true)

    // The wall left-handed: the top row and the dock from the other end. As notes() above, from Frontr's
    // PostCardScreenshotTest https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostCardScreenshotTest.kt
    @Test
    fun leftHanded() = wall("wall_left_handed", "Passport renewal", leftHanded = true)

    // The selection bar, then its More open (the menu's own window): a note held, "Select", then More. As notes()
    // above, from Frontr's PostCardScreenshotTest
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostCardScreenshotTest.kt
    @Test
    fun selection() = wall("wall_selection", "Passport renewal", select = true)

    @Test
    fun selectionMore() = wall("wall_selection_more", "Passport renewal", select = true, more = true)

    // Just after a move to the trash: the Undo pane over the dock. As notes() above, from Frontr's
    // PostCardScreenshotTest https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostCardScreenshotTest.kt
    @Test
    fun undoPane() = wall("wall_undo", "Passport renewal", moved = true)

    @Test
    fun notesList() =wall("wall_notes_list", "Passport renewal", columns = 1)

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

    // A word of a list's line, then a label's name, lit. As search() above, from Frontr's PostCardScreenshotTest
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostCardScreenshotTest.kt
    @Test
    fun searchList() = wall("wall_search_list", "Groceries", query = "mint")

    @Test
    fun searchLabel() = wall("wall_search_label", "Trip to Bejaia", query = "travel")

    @Test
    fun searchNone() = wall("wall_search_none", "Nothing found", query = "zebra")

    // The field opened by the magnifier, focused and empty: the hint from the start, the cursor before it (point 9),
    // right to left too. As search() above, from Frontr's PostCardScreenshotTest
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostCardScreenshotTest.kt
    @Test
    fun searchOpen() = wall("wall_search_open", "Passport renewal", open = true, arabic = true)
}
