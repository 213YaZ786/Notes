package com.yaz.notes.screenshot

import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOff
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.yaz.notes.model.ListItem
import com.yaz.notes.model.Note
import com.yaz.notes.model.TextSpan
import kotlinx.coroutines.runBlocking
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.NotesSurface
import com.yaz.notes.model.AppSettings
import com.yaz.notes.model.NoteTimestamp
import com.yaz.notes.model.NoteType
import com.yaz.notes.model.ThemeMode
import com.yaz.notes.ui.notes.NoteEditorScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    // A new note filled by a share. As editor() above, from Frontr's PostCardScreenshotTest
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostCardScreenshotTest.kt
    @Test
    fun shared() {
        val shelf = Shelf.empty(compose.activity.applicationContext)
        try {
            val filled = {
                compose.waitUntilAtLeastOneExists(hasText("Fig tree", substring = true), 10_000)
            }
            captureAll("editor_shared", interact = filled) {
                NoteEditorScreen(
                    noteId = 0L,
                    newType = NoteType.NOTE,
                    timestamp = NoteTimestamp.DATE_TIME,
                    onClose = {},
                    repository = shelf.notes,
                    shared = com.yaz.notes.core.SharedNote(
                        title = "Pruning",
                        text = "Fig tree in February, after the last frost.\nhttps://example.org/fig",
                        images = emptyList(),
                    ),
                )
            }
        } finally {
            shelf.close()
        }
    }

    // Words typed, so Undo is lit and Redo dimmed, the clock stopped for the focused field's cursor. As styles()
    // below, from Frontr's PostCardScreenshotTest
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostCardScreenshotTest.kt
    @Test
    fun undo() {
        val shelf = Shelf.full(compose.activity.applicationContext)
        try {
            val typed = {
                compose.waitUntilAtLeastOneExists(hasText("Garden plan"), 10_000)
                compose.mainClock.autoAdvance = false
                val body = compose.onNode(hasSetTextAction() and hasText("Tomatoes along", substring = true))
                body.performSemanticsAction(SemanticsActions.RequestFocus)
                body.performTextInput("Spring ")
                compose.mainClock.advanceTimeBy(500)
            }
            captureAll("editor_undo", interact = typed) {
                NoteEditorScreen(
                    noteId = shelf.colouredId,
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

    // A link touched, its menu open in its own window. As more() above, from Frontr's PostCardScreenshotTest
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostCardScreenshotTest.kt
    @Test
    fun link() {
        val shelf = Shelf.empty(compose.activity.applicationContext)
        try {
            val id = runBlocking {
                shelf.notes.importNote(
                    Note(title = "Links", body = "example.org", spans = listOf(TextSpan(0, 11, link = true))),
                )
            }
            val touched = {
                compose.waitUntilAtLeastOneExists(hasText("Links"), 10_000)
                compose.onNode(hasSetTextAction() and hasText("example.org"))
                    .performTouchInput { click(Offset(48.dp.toPx(), 22.dp.toPx())) }
                compose.waitForIdle()
            }
            captureAll("editor_link", interact = touched, window = true) {
                NoteEditorScreen(
                    noteId = id,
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

    // A list with a hung line and its ticked ones last, on every variant, in Arabic and on a 320 dp phone; then one
    // line held by its handle over the others, the clock stopped while the finger is down. As shared() above, from
    // Frontr's PostCardScreenshotTest
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostCardScreenshotTest.kt
    private fun errands(draw: (interact: () -> Unit, body: @androidx.compose.runtime.Composable () -> Unit) -> Unit) {
        val shelf = Shelf.empty(compose.activity.applicationContext)
        try {
            val id = runBlocking {
                shelf.notes.importNote(
                    Note(
                        type = NoteType.LIST,
                        title = "Errands",
                        items = listOf(
                            ListItem("Dates", checked = true),
                            ListItem("Market"),
                            ListItem("Two jars of honey", indent = 1),
                            ListItem("Olive oil", checked = true, indent = 1),
                            ListItem("Send the parcel before the office closes at noon"),
                            ListItem("Bread", checked = true),
                            ListItem("Fig tree"),
                        ),
                        createdAt = FIXED_NOW,
                        modifiedAt = FIXED_NOW,
                    ),
                )
            }
            draw({ compose.waitUntilAtLeastOneExists(hasText("Errands"), 10_000) }) {
                NoteEditorScreen(
                    noteId = id,
                    newType = NoteType.LIST,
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
    fun hungLines() = errands { interact, body ->
        captureAll("editor_list_hung", interact = interact, body = body)
        captureArabic("editor_list_hung", interact = interact, body = body)
        captureEdge("editor_list_hung", interact = interact, small = true, body = body)
    }

    @Test
    fun lineOnTheMove() = errands { interact, body ->
        val held = {
            interact()
            compose.mainClock.autoAdvance = false
            val density = compose.density.density
            val row = compose.onNode(hasSetTextAction() and hasText("Fig tree")).fetchSemanticsNode().boundsInRoot
            val gutter = (16 + 12 + 24) * density
            compose.onRoot().performTouchInput {
                down(Offset(width - gutter, row.center.y))
                repeat(6) { moveBy(Offset(0f, -12 * density)) }
            }
            compose.mainClock.advanceTimeBy(500)
        }
        capture("editor_list_moved", interact = held, plain = true, body = body)
    }

    // More open on a list: its ticks all at once, then the way to a note. As more() above, from Frontr's
    // PostCardScreenshotTest
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostCardScreenshotTest.kt
    @Test
    fun moreOfAList() = errands { interact, body ->
        val open = {
            interact()
            compose.onNodeWithContentDescription("More").performClick()
            compose.waitForIdle()
        }
        captureAll("editor_more_list", interact = open, window = true, body = body)
    }

    @Test
    fun note() = editor("editor_note", "Garden plan", { it.colouredId }, NoteType.NOTE)

    @Test
    fun list() = editor("editor_list", "Groceries", { it.listId }, NoteType.LIST)

    // Find open on the words a note was chosen with: a note, a list, nothing found. As note() above, from Frontr's
    // PostCardScreenshotTest https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostCardScreenshotTest.kt
    private fun find(name: String, words: String, count: String, pick: (Shelf) -> Long, type: NoteType) {
        val shelf = Shelf.full(compose.activity.applicationContext)
        try {
            val id = pick(shelf)
            captureAll(name, interact = { compose.waitUntilAtLeastOneExists(hasText(count), 10_000) }) {
                NoteEditorScreen(
                    noteId = id,
                    newType = type,
                    timestamp = NoteTimestamp.DATE_TIME,
                    onClose = {},
                    repository = shelf.notes,
                    initialSearch = words,
                )
            }
        } finally {
            shelf.close()
        }
    }

    @Test
    fun findInNote() = find("editor_find", "in", "1/3", { it.colouredId }, NoteType.NOTE)

    @Test
    fun findInList() = find("editor_find_list", "o", "1/2", { it.listId }, NoteType.LIST)

    @Test
    fun findNothing() = find("editor_find_none", "zebra", "0", { it.colouredId }, NoteType.NOTE)

    // The dock's More open, in the menu's own window. As note() above, from Frontr's PostCardScreenshotTest
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostCardScreenshotTest.kt
    @Test
    fun more() {
        val shelf = Shelf.full(compose.activity.applicationContext)
        try {
            val interact = {
                compose.waitUntilAtLeastOneExists(hasText("Garden plan"), 10_000)
                // A wide window holds every action: no More there.
                if (compose.onAllNodesWithContentDescription("More").fetchSemanticsNodes().isNotEmpty()) {
                    compose.onNodeWithContentDescription("More").performClick()
                }
                compose.waitForIdle()
            }
            captureAll("editor_more", interact = interact, window = true) {
                NoteEditorScreen(
                    noteId = shelf.colouredId,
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

    // requests.md point 11: the dock's Aa opened over the coloured note, its bold first word selected, so Bold shows
    // on. Once the note is drawn the clock is stopped (the focused field's cursor would keep waitForIdle busy,
    // ScreenshotBase's held), the Aa tapped, the body focused and the word selected through the field's own semantics,
    // and the clock moved by hand: Compose's mainClock and text actions
    // (https://developer.android.com/develop/ui/compose/testing/synchronization,
    // https://developer.android.com/develop/ui/compose/testing/apis). As note() above, from Frontr's
    // PostCardScreenshotTest https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostCardScreenshotTest.kt
    @Test
    fun styles() {
        val shelf = Shelf.full(compose.activity.applicationContext)
        try {
            val selected = {
                compose.waitUntilAtLeastOneExists(hasText("Garden plan"), 10_000)
                compose.mainClock.autoAdvance = false
                compose.onNodeWithContentDescription("Text styles").performClick()
                val body = compose.onNode(hasSetTextAction() and hasText("Tomatoes along", substring = true))
                body.performSemanticsAction(SemanticsActions.RequestFocus)
                body.performTextInputSelection(TextRange(0, "Tomatoes".length))
                compose.mainClock.advanceTimeBy(500)
            }
            val body: @androidx.compose.runtime.Composable () -> Unit = {
                NoteEditorScreen(
                    noteId = shelf.colouredId,
                    newType = NoteType.NOTE,
                    timestamp = NoteTimestamp.DATE_TIME,
                    onClose = {},
                    repository = shelf.notes,
                )
            }
            captureAll("editor_styles", interact = selected, body = body)
            captureArabic("editor_styles", interact = selected, body = body)
        } finally {
            shelf.close()
        }
    }

    // The bar on a 320 dp phone, too narrow for the six toggles in one line: two balanced rows of three, every toggle
    // inside the window. The same steps as styles() above, the bounds read as Compose's tests read a node's
    // (https://developer.android.com/develop/ui/compose/testing/apis).
    @Test
    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    fun stylesWrapInBalancedRowsWhenNarrow() {
        val shelf = Shelf.full(compose.activity.applicationContext)
        try {
            compose.activity.setContent {
                // The app's own root, so the editor is drawn as on the phone: look, ground and content colour.
                NotesSurface(AppSettings(themeMode = ThemeMode.LIGHT), dynamicColor = false) {
                    NoteEditorScreen(
                        noteId = shelf.colouredId,
                        newType = NoteType.NOTE,
                        timestamp = NoteTimestamp.DATE_TIME,
                        onClose = {},
                        repository = shelf.notes,
                    )
                }
            }
            compose.waitUntilAtLeastOneExists(hasText("Garden plan"), 10_000)
            compose.mainClock.autoAdvance = false
            compose.onNodeWithContentDescription("Text styles").performClick()
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(500)
            val width = compose.onRoot().fetchSemanticsNode().boundsInRoot.right
            val names = listOf("Link", "Bold", "Italic", "Strikethrough", "Monospace", "Clear formatting")
            val bounds = names.map { compose.onNodeWithContentDescription(it).fetchSemanticsNode().boundsInRoot }
            assertTrue("a toggle out of the window: $bounds", bounds.all { it.left >= 0f && it.right <= width })
            assertEquals(listOf(3, 3), bounds.groupBy { it.top }.values.map { it.size })
        } finally {
            shelf.close()
        }
    }

    // The bar's toggles in TextFormattingAdapter's order, each named for TalkBack, a checkbox with its state (Clear
    // formatting a button); over the bold word Bold is on; Clear formatting takes it off and the raw tap keeps the
    // selection; Link then makes the same word a link. The same steps as styles() above, without a picture, the
    // states read as Compose's tests read a toggle (isOn, isOff,
    // https://developer.android.com/develop/ui/compose/testing/apis). On the phone of the pictures, where they make one
    // line (Robolectric's own 320 dp screen makes two, stylesWrapInBalancedRowsWhenNarrow below).
    @Test
    @Config(qualifiers = "w411dp-h914dp-420dpi")
    fun stylesToggleOverTheSelection() {
        val shelf = Shelf.full(compose.activity.applicationContext)
        try {
            compose.activity.setContent {
                // The app's own root, so the editor is drawn as on the phone: look, ground and content colour.
                NotesSurface(AppSettings(themeMode = ThemeMode.LIGHT), dynamicColor = false) {
                    NoteEditorScreen(
                        noteId = shelf.colouredId,
                        newType = NoteType.NOTE,
                        timestamp = NoteTimestamp.DATE_TIME,
                        onClose = {},
                        repository = shelf.notes,
                    )
                }
            }
            compose.waitUntilAtLeastOneExists(hasText("Garden plan"), 10_000)
            compose.mainClock.autoAdvance = false
            compose.onNodeWithContentDescription("Text styles").performClick()
            val body = compose.onNode(hasSetTextAction() and hasText("Tomatoes along", substring = true))
            body.performSemanticsAction(SemanticsActions.RequestFocus)
            body.performTextInputSelection(TextRange(0, "Tomatoes".length))
            compose.mainClock.advanceTimeBy(500)
            val names = listOf("Link", "Bold", "Italic", "Strikethrough", "Monospace", "Clear formatting")
            val starts = names.map { compose.onNodeWithContentDescription(it).fetchSemanticsNode().boundsInRoot.left }
            assertEquals(starts.sorted(), starts)
            compose.onNodeWithContentDescription("Bold").assert(isOn())
            compose.onNodeWithContentDescription("Link").assert(isOff())
            compose.onNodeWithContentDescription("Clear formatting")
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            compose.onNodeWithContentDescription("Clear formatting").performClick()
            compose.mainClock.advanceTimeBy(500)
            compose.onNodeWithContentDescription("Bold").assert(isOff())
            compose.onNodeWithContentDescription("Link").performClick()
            compose.mainClock.advanceTimeBy(500)
            compose.onNodeWithContentDescription("Link").assert(isOn())
            compose.onNodeWithContentDescription("Bold").assert(isOff())
        } finally {
            shelf.close()
        }
    }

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
