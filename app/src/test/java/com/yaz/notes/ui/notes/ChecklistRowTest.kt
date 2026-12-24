package com.yaz.notes.ui.notes

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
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

    private fun open() {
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
}
