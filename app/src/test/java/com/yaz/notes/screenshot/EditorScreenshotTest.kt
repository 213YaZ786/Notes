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
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.TextRange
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

    @Test
    fun note() = editor("editor_note", "Garden plan", { it.colouredId }, NoteType.NOTE)

    @Test
    fun list() = editor("editor_list", "Groceries", { it.listId }, NoteType.LIST)

    // The dock's More open, in the menu's own window. As note() above, from Frontr's PostCardScreenshotTest
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostCardScreenshotTest.kt
    @Test
    fun more() {
        val shelf = Shelf.full(compose.activity.applicationContext)
        try {
            val interact = {
                compose.waitUntilAtLeastOneExists(hasText("Garden plan"), 10_000)
                compose.onNodeWithContentDescription("More").performClick()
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
