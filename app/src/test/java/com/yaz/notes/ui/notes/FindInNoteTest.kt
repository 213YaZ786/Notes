package com.yaz.notes.ui.notes

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import com.yaz.notes.model.ListItem
import org.junit.Assert.assertTrue
import org.robolectric.annotation.GraphicsMode
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.AppGraph
import com.yaz.notes.NotesSurface
import com.yaz.notes.model.AppSettings
import com.yaz.notes.model.Note
import com.yaz.notes.model.NoteTimestamp
import com.yaz.notes.model.NoteType
import com.yaz.notes.model.ThemeMode
import com.yaz.notes.screenshot.Shelf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Find in a note, on the real editor over Shelf's fixed notes: NotallyX's startSearch and updateSearchResults as
 * ported.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/note/EditActivity.kt#startSearch
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
class FindInNoteTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var shelf: Shelf? = null
    private val moves = NoteMoves(AppGraph.appScope)
    private var closed = false

    @After
    fun close() {
        moves.commit()
        shelf?.close()
    }

    private fun open(): Shelf = Shelf.full(compose.activity.applicationContext).also { shelf = it }

    @androidx.compose.runtime.Composable
    private fun Editor(opened: Shelf, id: Long, type: NoteType, initialSearch: String) {
        NotesSurface(AppSettings(themeMode = ThemeMode.LIGHT), dynamicColor = false) {
            NoteEditorScreen(
                noteId = id,
                newType = type,
                timestamp = NoteTimestamp.DATE_TIME,
                onClose = { closed = true },
                repository = opened.notes,
                moves = moves,
                initialSearch = initialSearch,
            )
        }
    }

    private fun editor(id: (Shelf) -> Long, type: NoteType, initialSearch: String = "", ready: String): Shelf {
        val opened = open()
        compose.activity.setContent { Editor(opened, id(opened), type, initialSearch) }
        compose.waitUntilAtLeastOneExists(hasText(ready), 10_000)
        return opened
    }

    private fun count(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), 10_000)

    private fun note(opened: Shelf, title: String): Note = runBlocking { opened.notes.allNotes() }.first { it.title == title }

    private fun panes(): Int = compose.onAllNodesWithContentDescription("Next").fetchSemanticsNodes().size

    private fun find() {
        compose.onNodeWithContentDescription("More").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Find").performClick()
        compose.waitForIdle()
    }

    private fun type(words: String) {
        compose.onNode(hasSetTextAction() and hasText("Find")).performTextInput(words)
        compose.waitForIdle()
    }

    @Test
    fun theCountAndNextGoRound() {
        // "in pots", "in February", "in the morning".
        editor({ it.colouredId }, NoteType.NOTE, initialSearch = "in", ready = "Garden plan")
        count("1/3")
        for (expected in listOf("2/3", "3/3", "1/3")) {
            compose.onNodeWithContentDescription("Next").performClick()
            count(expected)
        }
        compose.onNodeWithContentDescription("Previous").performClick()
        count("3/3")
        compose.onNodeWithText("in").performImeAction()
        count("1/3")
    }

    @Test
    fun nothingFoundSaysZeroAndTheButtonsRest() {
        editor({ it.colouredId }, NoteType.NOTE, initialSearch = "zebra", ready = "Garden plan")
        count("0")
        compose.onNodeWithContentDescription("Next").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Previous").assertIsNotEnabled()
    }

    @Test
    fun backClosesFindThenLeavesTheNote() {
        editor({ it.colouredId }, NoteType.NOTE, ready = "Garden plan")
        find()
        assertEquals(1, panes())
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.waitUntil(10_000) { panes() == 0 }
        assertFalse(closed)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.waitUntil(10_000) { closed }
    }

    @Test
    fun openedFromASearchNothingIsWritten() {
        val opened = editor({ it.colouredId }, NoteType.NOTE, initialSearch = "garden", ready = "Garden plan")
        val before = note(opened, "Garden plan")
        count("1/1")
        compose.onNodeWithContentDescription("Next").performClick()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.waitUntil(10_000) { closed }
        assertEquals(before, note(opened, "Garden plan"))
    }

    @Test
    fun whatIsTypedInTheNoteIsFoundAsTheNoteChanges() {
        editor({ it.colouredId }, NoteType.NOTE, ready = "Garden plan")
        find()
        type("fig")
        count("1/1")
        compose.onNode(hasSetTextAction() and hasText("Garden plan")).performTextInput("fig ")
        count("1/2")
    }

    @Test
    fun theLinesOfAListAreSearched() {
        // "Olive" and "oil" of the first line.
        editor({ it.listId }, NoteType.LIST, initialSearch = "o", ready = "Groceries")
        count("1/2")
        compose.onNodeWithContentDescription("Next").performClick()
        count("2/2")
    }

    // A note of its own, open with Find on [words]; [tertiary] receives the colour of the word shown.
    private fun own(note: Note, words: String, tertiary: (Color) -> Unit = {}) {
        val opened = open()
        val id = runBlocking { opened.notes.importNote(note) }
        compose.activity.setContent {
            tertiary(shownColour())
            Editor(opened, id, note.type, words)
        }
        compose.waitUntilAtLeastOneExists(hasText(note.title), 10_000)
    }

    @androidx.compose.runtime.Composable
    private fun shownColour(): Color {
        var colour = Color.Unspecified
        NotesSurface(AppSettings(themeMode = ThemeMode.LIGHT), dynamicColor = false) {
            colour = MaterialTheme.colorScheme.tertiary
        }
        return colour
    }

    // The word shown is drawn: its ground's colour is among the field's pixels, so the body scrolled to it.
    // https://developer.android.com/develop/ui/compose/testing/apis
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun theWordShownIsScrolledToInALongBody() {
        var tertiary = Color.Unspecified
        val body = (1..200).joinToString("\n") { "line $it" } + "\nzebra"
        own(Note(title = "Long one", body = body), "zebra") { tertiary = it }
        count("1/1")
        compose.waitForIdle()
        val drawn = compose.onNode(hasSetTextAction() and hasText("line 1", substring = true)).captureToImage()
        val pixels = IntArray(drawn.width * drawn.height).also { drawn.readPixels(it) }
        assertTrue(pixels.any { it == tertiary.toArgb() })
    }

    // A list's lines off the screen are not composed: the line found being there is the list scrolled to it.
    @Test
    fun theLineShownIsScrolledToInALongList() {
        own(Note(type = NoteType.LIST, title = "Long list", items = (1..80).map { ListItem("line $it") } + ListItem("zebra")), "zebra")
        count("1/1")
        compose.waitForIdle()
        // The Find field and the line.
        compose.onAllNodes(hasSetTextAction() and hasText("zebra")).assertCountEquals(2)
    }

    // Undo and redo on the state the open editor holds (the owner of the pending write), as NoteKeptTest does.
    @Test
    fun undoAndRedoWhileFindIsOpenFollowTheNote() {
        editor({ it.colouredId }, NoteType.NOTE, ready = "Garden plan")
        find()
        type("fig")
        count("1/1")
        compose.onNode(hasSetTextAction() and hasText("Garden plan")).performTextInput("fig ")
        count("1/2")
        val owner = AppGraph::class.java.getDeclaredField("pendingOwner").apply { isAccessible = true }.get(AppGraph)
        compose.runOnUiThread { (owner as NoteEditorState).undo() }
        count("1/1")
        compose.runOnUiThread { (owner as NoteEditorState).redo() }
        count("1/2")
        assertEquals(1, panes())
    }

    @Test
    fun aTurnOfTheScreenKeepsFind() {
        val opened = open()
        val tester = StateRestorationTester(compose)
        tester.setContent { Editor(opened, opened.colouredId, NoteType.NOTE, "in") }
        compose.waitUntilAtLeastOneExists(hasText("Garden plan"), 10_000)
        count("1/3")
        compose.onNodeWithContentDescription("Next").performClick()
        count("2/3")
        compose.onNodeWithContentDescription("Close").performClick()
        compose.waitUntil(10_000) { panes() == 0 }
        tester.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        // Closed by hand, the pane does not come back.
        assertEquals(0, panes())
    }
}
