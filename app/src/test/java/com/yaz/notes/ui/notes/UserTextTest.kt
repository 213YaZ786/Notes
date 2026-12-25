package com.yaz.notes.ui.notes

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.NotesSurface
import com.yaz.notes.model.AppSettings
import com.yaz.notes.model.Folder
import com.yaz.notes.model.ListItem
import com.yaz.notes.model.Note
import com.yaz.notes.model.NoteTimestamp
import com.yaz.notes.model.NoteType
import com.yaz.notes.model.DockItem
import com.yaz.notes.screenshot.Shelf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The user's words as the card, the editor and the wall draw them: each text reads by its own first strong letter,
 * whatever the page's direction, a chosen label names its wall and a huge text is cut before the card lays it out.
 * The drawn layout is read with Compose's GetTextLayoutResult
 * (https://developer.android.com/develop/ui/compose/testing/apis), the wall set up as NoteHoldTest's.
 */
@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
class UserTextTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var shelf: Shelf

    @Before
    fun open() {
        shelf = Shelf.empty(compose.activity.applicationContext)
    }

    @After
    fun close() = shelf.close()

    private fun page(direction: LayoutDirection, content: @Composable () -> Unit) {
        compose.setContent {
            NotesSurface(AppSettings(), dynamicColor = false) {
                CompositionLocalProvider(LocalLayoutDirection provides direction, content = content)
            }
        }
    }

    private fun layout(text: String): TextLayoutResult {
        compose.waitUntilAtLeastOneExists(hasText(text), 10_000)
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single()
    }

    private fun direction(text: String): ResolvedTextDirection = layout(text).getParagraphDirection(0)

    private fun note(body: String) = Note(title = "$body!", body = body, createdAt = 1_000L, modifiedAt = 1_000L)

    private fun checklist(line: String) =
        Note(type = NoteType.LIST, title = "List", items = listOf(ListItem(line)), createdAt = 1_000L, modifiedAt = 1_000L)

    private fun card(note: Note, page: LayoutDirection) =
        page(page) { NoteCard(note = note, timestamp = NoteTimestamp.DATE_TIME, selected = false) }

    private fun editor(note: Note, page: LayoutDirection) {
        val id = runBlocking { shelf.notes.importNote(note) }
        page(page) {
            NoteEditorScreen(noteId = id, newType = note.type, timestamp = NoteTimestamp.DATE_TIME, onClose = {}, repository = shelf.notes)
        }
    }

    @Test
    fun anArabicCardReadsFromTheRightOnALeftToRightPage() {
        card(note(ARABIC), LayoutDirection.Ltr)
        assertEquals(ResolvedTextDirection.Rtl, direction(ARABIC))
        assertEquals(ResolvedTextDirection.Rtl, direction("$ARABIC!"))
    }

    @Test
    fun anEnglishCardReadsFromTheLeftOnAnArabicPage() {
        card(note(ENGLISH), LayoutDirection.Rtl)
        assertEquals(ResolvedTextDirection.Ltr, direction(ENGLISH))
        assertEquals(ResolvedTextDirection.Ltr, direction("$ENGLISH!"))
    }

    @Test
    fun aChecklistRowOnTheCardReadsByItsOwnLetters() {
        card(checklist(ARABIC), LayoutDirection.Ltr)
        assertEquals(ResolvedTextDirection.Rtl, direction(ARABIC))
    }

    @Test
    fun anArabicNoteInTheEditorReadsFromTheRight() {
        editor(note(ARABIC), LayoutDirection.Ltr)
        assertEquals(ResolvedTextDirection.Rtl, direction(ARABIC))
        assertEquals(ResolvedTextDirection.Rtl, direction("$ARABIC!"))
    }

    @Test
    fun anEnglishNoteInTheEditorReadsFromTheLeftOnAnArabicPage() {
        editor(note(ENGLISH), LayoutDirection.Rtl)
        assertEquals(ResolvedTextDirection.Ltr, direction(ENGLISH))
        assertEquals(ResolvedTextDirection.Ltr, direction("$ENGLISH!"))
    }

    @Test
    fun aChecklistRowInTheEditorTakesTheWidthAndItsOwnDirection() {
        // A short line: the handle and the cross leave the words less room than ARABIC's sentence and a quarter.
        val line = "عمل"
        editor(checklist(line), LayoutDirection.Ltr)
        val row = layout(line)
        assertEquals(ResolvedTextDirection.Rtl, row.getParagraphDirection(0))
        // At the right of its line, not at the left of a field as wide as its words.
        assertEquals(row.size.width.toFloat(), row.getLineRight(0), 2f)
        assert(row.getLineLeft(0) > row.size.width / 4f) { "the row starts at ${row.getLineLeft(0)} of ${row.size.width}" }
    }

    @Test
    fun aMillionCharactersAreCutBeforeTheCardLaysThemOut() {
        val huge = "word ".repeat(200_000)
        card(Note(body = huge, createdAt = 1_000L, modifiedAt = 1_000L), LayoutDirection.Ltr)
        assertEquals(PREVIEW_CHARS, layout(huge.take(PREVIEW_CHARS)).layoutInput.text.length)
    }

    private fun wall(label: String?, query: String = "", ready: String) {
        page(LayoutDirection.Ltr) {
            NotesListScreen(
                folder = Folder.NOTES,
                label = label,
                query = query,
                onQueryChange = {},
                columns = 2,
                onColumnsChange = {},
                labels = listOf("Travel"),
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
        compose.waitUntilAtLeastOneExists(hasText(ready), 10_000)
    }

    private fun labelled() = runBlocking {
        shelf.notes.importNote(Note(title = "Ferry", labels = listOf("Travel", "Family"), pinned = true, createdAt = 2_000L, modifiedAt = 2_000L))
        shelf.notes.importNote(Note(title = "Train", labels = listOf("Travel", "Family"), createdAt = 1_000L, modifiedAt = 1_000L))
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun top(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top

    @Test
    fun theChosenLabelNamesItsNotesAbovePinnedAndOthers() {
        labelled()
        wall("Travel", ready = "Ferry")
        assertEquals(1, count("Travel"))
        assert(top("Travel") < top("Pinned"))
        assert(top("Pinned") < top("Others"))
    }

    @Test
    fun aSearchInsideALabelNamesNone() {
        labelled()
        wall("Travel", query = "Ferry", ready = "Ferry")
        assertEquals(0, count("Travel"))
    }

    @Test
    fun anEmptyLabelSaysSoAndNamesNothingMore() {
        wall("Travel", ready = "No note with this label")
        assertEquals(0, count("Travel"))
    }

    private companion object {
        const val ARABIC = "نناقش جدول الأعمال يوم الأحد."
        const val ENGLISH = "Call the plumber."
    }
}
