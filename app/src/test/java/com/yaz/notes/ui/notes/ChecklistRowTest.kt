package com.yaz.notes.ui.notes

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.TextDecoration
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.NotesSurface
import com.yaz.notes.model.AppSettings
import com.yaz.notes.model.NoteTimestamp
import com.yaz.notes.model.NoteType
import com.yaz.notes.model.ThemeMode
import com.yaz.notes.screenshot.Shelf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A checklist's rows on the real editor over Shelf's list (three lines of eight ticked), as NotallyX shows them: the
 * cross on the ticked lines and on the line being written, its room kept, and a ticked line struck through.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/adapter/ListItemVH.kt#bind
 * The text's style read from its layout, as Compose's tests read it
 * (https://developer.android.com/develop/ui/compose/testing/apis).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
class ChecklistRowTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var shelf: Shelf? = null

    @After
    fun close() {
        shelf?.close()
    }

    private fun open(checkedLast: Boolean = true) {
        val opened = Shelf.full(compose.activity.applicationContext)
        shelf = opened
        compose.activity.setContent {
            NotesSurface(AppSettings(themeMode = ThemeMode.LIGHT), dynamicColor = false) {
                NoteEditorScreen(
                    noteId = opened.listId,
                    newType = NoteType.LIST,
                    timestamp = NoteTimestamp.DATE_TIME,
                    onClose = {},
                    repository = opened.notes,
                    checkedLast = checkedLast,
                )
            }
        }
        compose.waitUntilAtLeastOneExists(hasText("Groceries"), 10_000)
    }

    private fun line(words: String) = compose.onNode(hasText(words))

    private fun crosses() = compose.onAllNodesWithContentDescription("Remove this line").fetchSemanticsNodes().size

    private fun decoration(words: String): TextDecoration? {
        val results = mutableListOf<TextLayoutResult>()
        line(words).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.first().layoutInput.style.textDecoration
    }

    @Test
    fun theCrossIsOnTickedLinesAndOnTheLineBeingWritten() {
        open()
        assertEquals(3, crosses())
        val width = line("Semolina").fetchSemanticsNode().size.width
        line("Semolina").performSemanticsAction(SemanticsActions.RequestFocus)
        compose.waitForIdle()
        assertEquals(4, crosses())
        assertEquals(width, line("Semolina").fetchSemanticsNode().size.width)
    }

    @Test
    fun aTickedLineIsStruckThroughAndNotWrittenIn() {
        open()
        assertEquals(TextDecoration.LineThrough, decoration("Olive oil"))
        assertEquals(TextDecoration.None, decoration("Semolina"))
        compose.onNode(hasSetTextAction() and hasText("Semolina")).assertExists()
        compose.onNode(hasSetTextAction() and hasText("Olive oil")).assertDoesNotExist()
    }

    // The lines' words from the top of the page down, "Add a line" among them. Read as Compose's tests read nodes
    // (https://developer.android.com/develop/ui/compose/testing/apis).
    private fun order(): List<String> = (listOf("Add a line") + words)
        .flatMap { word -> compose.onAllNodes(hasText(word)).fetchSemanticsNodes().map { word to it.boundsInRoot.top } }
        .sortedBy { it.second }.map { it.first }

    private val words = listOf("Olive oil", "Dates", "Semolina", "Mint tea", "Lemons", "Flour", "Honey", "Almonds")

    private fun left(words: String) = line(words).fetchSemanticsNode().boundsInRoot.left

    private fun press(label: String) {
        compose.onNodeWithContentDescription(label).performClick()
        compose.waitForIdle()
    }

    private fun act(words: String, label: String) {
        val actions = line(words).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        compose.runOnUiThread { actions.first { it.label == label }.action() }
        compose.waitForIdle()
    }

    /** The middle of a line's handle, at the end of its row. */
    private fun handle(words: String): Offset {
        val density = compose.density.density
        val row = line(words).fetchSemanticsNode().boundsInRoot
        return Offset(compose.onRoot().fetchSemanticsNode().boundsInRoot.right - (16 + 12 + 24) * density, row.center.y)
    }

    private val todo = listOf("Semolina", "Mint tea", "Lemons", "Honey", "Almonds")

    @Test
    fun tickedLinesGoLastAndComeBackToTheirPlace() {
        open()
        assertEquals(todo + "Add a line" + listOf("Olive oil", "Dates", "Flour"), order())
        compose.onNodeWithContentDescription("Lemons").performClick()
        compose.waitForIdle()
        assertEquals(listOf("Semolina", "Mint tea", "Honey", "Almonds", "Add a line", "Olive oil", "Dates", "Lemons", "Flour"), order())
        compose.onNodeWithContentDescription("Flour").performClick()
        compose.onNodeWithContentDescription("Lemons").performClick()
        compose.waitForIdle()
        assertEquals(listOf("Semolina", "Mint tea", "Lemons", "Flour", "Honey", "Almonds", "Add a line", "Olive oil", "Dates"), order())
    }

    @Test
    fun tickedLinesStayInPlaceWhenTheSettingIsOff() {
        open(checkedLast = false)
        assertEquals(words + "Add a line", order())
    }

    @Test
    fun nextAddsALineAndBackspaceTakesItAway() {
        open()
        val field = compose.onNode(hasSetTextAction() and hasText("Mint tea"))
        field.performSemanticsAction(SemanticsActions.RequestFocus)
        field.performTextInputSelection(TextRange(4))
        field.performImeAction()
        compose.waitForIdle()
        val end = compose.onNode(hasSetTextAction() and hasText(" tea"))
        end.assertIsFocused()
        compose.onNode(hasSetTextAction() and hasText("Mint")).assertExists()
        end.performTextClearance()
        compose.waitForIdle()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.Backspace) }
        compose.waitForIdle()
        compose.onNode(hasSetTextAction() and hasText("Mint")).assertIsFocused()
        press("Undo")
        press("Undo")
        press("Undo")
        assertEquals(todo + "Add a line" + listOf("Olive oil", "Dates", "Flour"), order())
    }

    @Test
    fun aSwipeHangsALineAndUndoBringsItBack() {
        open()
        val start = left("Lemons")
        compose.onRoot().performTouchInput {
            swipe(Offset(width / 2f, line("Lemons").fetchSemanticsNode().boundsInRoot.center.y), Offset(width / 2f + 200f, line("Lemons").fetchSemanticsNode().boundsInRoot.center.y), 300)
        }
        compose.waitForIdle()
        assertEquals(start + 32 * compose.density.density, left("Lemons"), 2f)
        press("Undo")
        assertEquals(start, left("Lemons"), 2f)
        // The first line never hangs.
        compose.onRoot().performTouchInput {
            val y = line("Semolina").fetchSemanticsNode().boundsInRoot.center.y
            swipe(Offset(width / 2f, y), Offset(width / 2f + 200f, y), 300)
        }
        compose.waitForIdle()
        assertEquals(start, left("Semolina"), 2f)
    }

    @Test
    fun theHandleMovesALineAndUndoPutsItBack() {
        open()
        val from = handle("Semolina")
        val to = handle("Lemons")
        compose.onRoot().performTouchInput {
            down(from)
            val step = (to.y - from.y) / 10
            repeat(11) {
                moveBy(Offset(0f, step))
                advanceEventTime(16)
            }
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf("Mint tea", "Lemons", "Semolina", "Honey", "Almonds"), order().take(5))
        press("Undo")
        assertEquals(todo, order().take(5))
        compose.onNodeWithContentDescription("Undo").assertIsNotEnabled()
    }

    @Test
    fun talkBackMovesHangsAndRemovesALine() {
        open()
        act("Semolina", "Move down")
        assertEquals(listOf("Mint tea", "Semolina", "Lemons"), order().take(3))
        val start = left("Semolina")
        act("Semolina", "Hang under the line above")
        assertEquals(start + 32 * compose.density.density, left("Semolina"), 2f)
        act("Semolina", "Bring back")
        assertEquals(start, left("Semolina"), 2f)
        act("Semolina", "Move up")
        act("Semolina", "Remove this line")
        compose.onNode(hasText("Semolina")).assertDoesNotExist()
    }

    // Box, words, cross and handle side by side on the narrowest phone at the largest text, hung too.
    @Test
    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    fun nothingOverlapsOnANarrowPhoneAtTwoHundredPerCent() {
        RuntimeEnvironment.setFontScale(2f)
        open()
        act("Mint tea", "Hang under the line above")
        line("Mint tea").performSemanticsAction(SemanticsActions.RequestFocus)
        compose.waitForIdle()
        val dp = compose.density.density
        val box = compose.onNodeWithContentDescription("Mint tea").fetchSemanticsNode().boundsInRoot
        val text = line("Mint tea").fetchSemanticsNode().boundsInRoot
        val cross = compose.onAllNodesWithContentDescription("Remove this line").fetchSemanticsNodes().map { it.touchBoundsInRoot }
            .single { it.center.y > text.top && it.center.y < text.bottom }
        assertTrue("$box $text", box.right <= text.left + 1)
        assertTrue("$text $cross", text.right <= cross.left + 1)
        assertTrue("$cross", cross.right <= handle("Mint tea").x - 24 * dp + 1)
        assertTrue("$box $cross at $dp", box.left >= 16 * dp &&cross.width >= 48 * dp - 1 && box.width >= 48 * dp - 1)
    }
}
