package com.yaz.notes.ui.notes

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.NotesSurface
import com.yaz.notes.model.AppSettings
import com.yaz.notes.model.Note
import com.yaz.notes.model.NoteTimestamp
import com.yaz.notes.model.NoteType
import com.yaz.notes.model.TextSpan
import com.yaz.notes.model.ThemeMode
import com.yaz.notes.screenshot.Shelf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Undo and redo over the whole note, on the real editor: the words and their styles go back together, by the keys and
 * by the dock's buttons, and words typed in one go are one step. Keys sent as Compose's tests send them
 * (https://developer.android.com/develop/ui/compose/testing/apis).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
class UndoRedoTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var shelf: Shelf? = null

    @After
    fun close() {
        shelf?.close()
    }

    // A note whose first word is bold, open in the editor.
    private fun open() {
        val opened = Shelf.empty(compose.activity.applicationContext)
        shelf = opened
        val id = runBlocking {
            opened.notes.importNote(
                Note(title = "Garden", body = "Tomatoes along the wall", spans = listOf(TextSpan(0, 8, bold = true))),
            )
        }
        compose.activity.setContent {
            NotesSurface(AppSettings(themeMode = ThemeMode.LIGHT), dynamicColor = false) {
                NoteEditorScreen(
                    noteId = id,
                    newType = NoteType.NOTE,
                    timestamp = NoteTimestamp.DATE_TIME,
                    onClose = {},
                    repository = opened.notes,
                )
            }
        }
        compose.waitUntilAtLeastOneExists(hasText("Garden"), 10_000)
    }

    private fun body() = compose.onNode(hasSetTextAction() and hasText("along", substring = true))

    private fun title() = compose.onNode(hasSetTextAction() and hasText("Garden", substring = true))

    private fun layoutOf(node: SemanticsNodeInteraction): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.first()
    }

    private fun words() = layoutOf(body()).layoutInput.text.text

    private fun bold(): String {
        val text = layoutOf(body()).layoutInput.text
        return text.spanStyles.filter { it.item.fontWeight == FontWeight.Bold }
            .joinToString("|") { text.text.substring(it.start, it.end) }
    }

    private fun press(label: String) {
        compose.onNodeWithContentDescription(label).performClick()
        compose.waitForIdle()
    }

    private fun type(node: SemanticsNodeInteraction, text: String) {
        node.performTextInput(text)
        compose.waitForIdle()
    }

    @Test
    fun undoByKeyAndByButtonKeepsTheBoldOnItsWord() {
        open()
        compose.onNodeWithContentDescription("Undo").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Redo").assertIsNotEnabled()
        body().performSemanticsAction(SemanticsActions.RequestFocus)
        type(body(), "Grow ")
        assertEquals("Grow Tomatoes along the wall", words())
        assertEquals("Tomatoes", bold())
        body().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) } }
        compose.waitForIdle()
        assertEquals("Tomatoes along the wall", words())
        assertEquals("Tomatoes", bold())
        body().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Y) } }
        compose.waitForIdle()
        assertEquals("Grow Tomatoes along the wall", words())
        assertEquals("Tomatoes", bold())
        press("Undo")
        assertEquals("Tomatoes along the wall", words())
        assertEquals("Tomatoes", bold())
        compose.onNodeWithContentDescription("Redo").assertIsEnabled()
        body().performKeyInput { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.Z) } } }
        compose.waitForIdle()
        assertEquals("Grow Tomatoes along the wall", words())
        assertEquals("Tomatoes", bold())
    }

    @Test
    fun lettersTypedInOneGoAreOneStepInTheBodyAndTheTitle() {
        open()
        body().performSemanticsAction(SemanticsActions.RequestFocus)
        for (letter in "My ") type(body(), letter.toString())
        press("Undo")
        assertEquals("Tomatoes along the wall", words())
        compose.onNodeWithContentDescription("Undo").assertIsNotEnabled()
        title().performSemanticsAction(SemanticsActions.RequestFocus)
        for (letter in "ab") type(title(), letter.toString())
        press("Undo")
        assertEquals("Garden", layoutOf(title()).layoutInput.text.text)
        compose.onNodeWithContentDescription("Undo").assertIsNotEnabled()
    }

    @Test
    fun aLineBreakAndAStyleAreStepsOfTheirOwn() {
        open()
        body().performSemanticsAction(SemanticsActions.RequestFocus)
        type(body(), "a")
        type(body(), "\n")
        type(body(), "b")
        press("Undo")
        assertEquals("a\nTomatoes along the wall", words())
        press("Undo")
        assertEquals("aTomatoes along the wall", words())
        press("Undo")
        assertEquals("Tomatoes along the wall", words())
    }
}
