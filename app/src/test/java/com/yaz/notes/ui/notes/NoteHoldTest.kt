package com.yaz.notes.ui.notes

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isSelected
import com.yaz.notes.model.NoteColor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.NotesSurface
import com.yaz.notes.model.AppSettings
import com.yaz.notes.model.DockItem
import com.yaz.notes.model.Folder
import com.yaz.notes.model.NoteTimestamp
import com.yaz.notes.model.ThemeMode
import com.yaz.notes.screenshot.Shelf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A long press on a note, on the real wall over Shelf's fixed notes: held still it opens the note's menu (HoldMenu)
 * with the selection bar's actions in their order and no selection; held then dragged it sweeps the selection exactly
 * as before, and no menu opens. The press is Compose's own longClick, as Frontr's PostMenuScreenshotTest holds a post
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostMenuScreenshotTest.kt#PostMenuScreenshotTest
 * and the drag the same down, wait past the long press timeout and move, written with Compose's touch injection
 * (down, advanceEventTime, moveBy, up; https://developer.android.com/develop/ui/compose/testing/apis).
 */
@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
class NoteHoldTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var shelf: Shelf? = null

    @After
    fun close() {
        shelf?.close()
    }

    // The real wall of Notes over the fixed notes, as WallScreenshotTest draws it.
    private fun wall(folder: Folder = Folder.NOTES, ready: String = "Passport renewal") {
        val notes = Shelf.full(compose.activity.applicationContext).also { shelf = it }
        compose.setContent {
            // The app's own root, so the wall is drawn as on the phone: look, ground and content colour.
            NotesSurface(AppSettings(themeMode = ThemeMode.LIGHT), dynamicColor = false) {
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
                    repository = notes.notes,
                )
            }
        }
        compose.waitUntilAtLeastOneExists(hasText(ready), 10_000)
    }

    // Each row's top in the menu's window, in the order given: they must rise from first to last.
    private fun assertInOrder(rows: List<String>) {
        val tops = rows.map { compose.onNodeWithText(it).fetchSemanticsNode().boundsInRoot.top }
        assertEquals(tops.sorted(), tops)
        assertTrue("two rows at the same height: $tops", tops.toSet().size == tops.size)
    }

    @Test
    fun heldStillOpensTheMenuInOrder() {
        wall()
        compose.onNodeWithText("Passport renewal").performTouchInput { longClick() }
        compose.waitForIdle()
        // The pinned note: Select, Unpin, Archive, Colour, Labels, Export; then Move to trash, alone in the last group.
        assertInOrder(listOf("Select", "Unpin", "Archive", "Colour", "Labels", "Export", "Move to trash"))
        // A hold selects nothing: no selection bar under the menu.
        compose.onAllNodesWithContentDescription("Clear the selection").assertCountEquals(0)
        // Select is the menu's first action: the menu closes and the note is the selection.
        compose.onNodeWithText("Select").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Unpin").assertCountEquals(0)
        compose.onNodeWithContentDescription("Clear the selection").assertExists()
        compose.onNodeWithText("1").assertExists()
    }

    @Test
    fun heldStillInTheTrashOffersItsActions() {
        wall(folder = Folder.DELETED, ready = "Meeting moved")
        compose.onNodeWithText("Meeting moved").performTouchInput { longClick() }
        compose.waitForIdle()
        assertInOrder(listOf("Select", "Put back", "Delete for good"))
        compose.onAllNodesWithText("Colour").assertCountEquals(0)
        // Delete for good goes through the existing confirm, aimed at the note held.
        compose.onNodeWithText("Delete for good").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Continue").assertExists()
    }

    private fun idOf(title: String): Long = runBlocking { shelf!!.notes.allNotes() }.first { it.title == title }.id

    // The card is drawn where its title is: the pixels under the title are not all one colour, where a card left at
    // alpha 0 shows the page alone. Compose's captureToImage of the node, read with toPixelMap
    // (https://developer.android.com/develop/ui/compose/testing/apis).
    private fun assertDrawn(title: String) {
        val pixels = compose.onNodeWithText(title).captureToImage().toPixelMap()
        val colours = HashSet<Color>()
        for (x in 0 until pixels.width) {
            for (y in 0 until pixels.height) colours.add(pixels[x, y])
        }
        assertTrue("the card of \"$title\" is not drawn", colours.size > 1)
    }

    // requests.md point 8: an action of the menu takes the note out of the list (Archive, Move to trash); put back as
    // the archive's Unarchive and the trash's Put back do it (the repository's restore), its card is drawn again.
    private fun outByTheMenuThenBack(action: String) {
        wall()
        val id = idOf("Passport renewal")
        compose.onNodeWithText("Passport renewal").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText(action).performClick()
        compose.waitUntilDoesNotExist(hasText("Passport renewal"), 10_000)
        runBlocking { shelf!!.notes.restore(listOf(id)) }
        compose.waitUntilAtLeastOneExists(hasText("Passport renewal"), 10_000)
        compose.waitForIdle()
        assertDrawn("Passport renewal")
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun archivedFromTheMenuComesBackDrawn() = outByTheMenuThenBack("Archive")

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun trashedFromTheMenuComesBackDrawn() = outByTheMenuThenBack("Move to trash")

    // A held note taken out of the list from elsewhere while its menu is open is let go with it; back, it is drawn.
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun takenOutWhileHeldComesBackDrawn() {
        wall()
        val id = idOf("Passport renewal")
        compose.onNodeWithText("Passport renewal").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Unpin").assertExists()
        runBlocking { shelf!!.notes.archive(listOf(id)) }
        compose.waitUntilDoesNotExist(hasText("Passport renewal"), 10_000)
        runBlocking { shelf!!.notes.restore(listOf(id)) }
        compose.waitUntilAtLeastOneExists(hasText("Passport renewal"), 10_000)
        compose.waitForIdle()
        assertDrawn("Passport renewal")
    }

    // The dock's "Notes" is lit on the notes, never in the trash or the archive: Compose's assertIsSelected.
    // https://developer.android.com/develop/ui/compose/testing/apis
    @Test
    fun notesLitOnTheNotes() {
        wall()
        compose.onNodeWithContentDescription("Notes").assertIsSelected()
    }

    // https://developer.android.com/develop/ui/compose/testing/apis
    @Test
    fun notesUnlitInTheTrash() {
        wall(folder = Folder.DELETED, ready = "Meeting moved")
        compose.onNodeWithContentDescription("Notes").assertIsNotSelected()
    }

    // Unpinned, the note goes to the other part and its card is the same one, under the same key: the node keeps its
    // semantics id (fetchSemanticsNode, https://developer.android.com/develop/ui/compose/testing/apis).
    @Test
    fun aNoteChangingPartKeepsItsCard() {
        wall()
        val card = compose.onNodeWithText("Passport renewal").fetchSemanticsNode().id
        compose.onNodeWithText("Passport renewal").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Unpin").performClick()
        compose.waitUntilDoesNotExist(hasText("Pinned"), 10_000)
        compose.waitForIdle()
        assertEquals(card, compose.onNodeWithText("Passport renewal").fetchSemanticsNode().id)
    }

    // The top row and the open search field are one height: the wall does not move under them. The clock moved by
    // hand, as WallScreenshotTest opens the search (https://developer.android.com/develop/ui/compose/testing/synchronization).
    @Test
    fun theSearchFieldLeavesTheWallInPlace() {
        wall()
        val top = { compose.onNodeWithText("Passport renewal").fetchSemanticsNode().positionInRoot.y }
        val closed = top()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("Search").performClick()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(500)
        compose.onAllNodesWithContentDescription("Settings").assertCountEquals(0)
        assertEquals(closed, top())
    }

    // The colour grid checks a colour only when every note picked has it: two mint notes, then one of them fog. Compose's
    // assertIsSelected and touch injection, as the tests above.
    // https://developer.android.com/develop/ui/compose/testing/apis
    @Test
    fun colourCheckedOnlyWhenAllTheSelectionSharesIt() {
        wall()
        val first = idOf("Passport renewal")
        val second = runBlocking { shelf!!.notes.allNotes() }.first { it.title.startsWith("A very long title") }.id
        runBlocking { shelf!!.notes.setColor(listOf(first, second), NoteColor.MINT) }
        compose.onNodeWithText("Passport renewal").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Select").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("A very long title", substring = true).performTouchInput { click() }
        compose.waitForIdle()
        compose.onNodeWithText("2").assertExists()
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Colour").performClick()
        compose.waitUntilAtLeastOneExists(hasContentDescription("Mint") and isSelected(), 10_000)

        runBlocking { shelf!!.notes.setColor(listOf(second), NoteColor.FOG) }
        compose.waitUntilDoesNotExist(hasContentDescription("Mint") and isSelected(), 10_000)
        for (name in listOf("No colour", "Coral", "Orange", "Sand", "Storm", "Fog", "Sage", "Mint", "Dusk", "Flower", "Blossom", "Clay")) {
            compose.onNodeWithContentDescription(name).assertIsNotSelected()
        }
    }

    @Test
    fun heldThenDraggedSweepsWithoutMenu() {
        wall()
        val from = compose.onNodeWithText("Passport renewal").fetchSemanticsNode().boundsInRoot
        val to = compose.onNodeWithText("A very long title", substring = true).fetchSemanticsNode().boundsInRoot
        compose.onNodeWithText("Passport renewal").performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            moveBy(Offset(to.center.x - from.center.x, to.center.y - from.center.y))
            up()
        }
        compose.waitForIdle()
        // The sweep took the note held and the one under the finger; the menu never opened.
        compose.onAllNodesWithText("Select").assertCountEquals(0)
        compose.onNodeWithContentDescription("Clear the selection").assertExists()
        compose.onNodeWithText("2").assertExists()
    }
}
