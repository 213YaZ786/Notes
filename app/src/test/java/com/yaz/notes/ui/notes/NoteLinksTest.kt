package com.yaz.notes.ui.notes

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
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
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

/**
 * A link opens: the address each kind of words makes and the intent it is handed with, a hostile one never, the menu
 * on a tap on the link alone, and Remove link. The intent started is read with Robolectric's ShadowApplication
 * (https://robolectric.org/javadoc/latest/org/robolectric/shadows/ShadowInstrumentation.html).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
class NoteLinksTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var shelf: Shelf? = null

    @After
    fun close() {
        shelf?.close()
    }

    private val application get() = ApplicationProvider.getApplicationContext<android.app.Application>()

    private fun started(words: String): Intent {
        openLink(application, makeUrl(words)!!)
        return shadowOf(application).nextStartedActivity
    }

    @Test
    fun eachSchemeHasItsIntent() {
        val expected = mapOf(
            "example.org" to (Intent.ACTION_VIEW to "https://example.org"),
            "http://example.org/a?b=1" to (Intent.ACTION_VIEW to "http://example.org/a?b=1"),
            "HTTPS://example.org" to (Intent.ACTION_VIEW to "https://example.org"),
            "someone@example.org" to (Intent.ACTION_SENDTO to "mailto:someone@example.org"),
            "mailto:someone@example.org" to (Intent.ACTION_SENDTO to "mailto:someone@example.org"),
            "+33 6 12 34 56 78" to (Intent.ACTION_DIAL to "tel:+33 6 12 34 56 78"),
            "tel:0612345678" to (Intent.ACTION_DIAL to "tel:0612345678"),
        )
        for ((words, wanted) in expected) {
            val intent = started(words)
            assertEquals(words, wanted.first, intent.action)
            assertEquals(words, wanted.second, intent.data.toString())
            assertEquals(words, Intent.FLAG_ACTIVITY_NEW_TASK, intent.flags)
        }
    }

    @Test
    fun aHostileAddressIsNeverMade() {
        for (words in listOf(
            "javascript:alert(1)",
            "JavaScript://example.org/%0aalert(1)",
            "file:///sdcard/secret",
            "content://com.yaz.notes/notes",
            "intent://example.org#Intent;scheme=https;end",
            "ftp://example.org",
            "data:text/html,a",
            "the wall",
        )) {
            assertNull(words, makeUrl(words))
        }
    }

    @Test
    fun noAppToOpenItIsSaid() {
        shadowOf(application).checkActivities(true)
        openLink(application, makeUrl("example.org")!!)
        assertEquals("Nothing can open it", ShadowToast.getTextOfLatestToast())
    }

    private fun open(body: String, linked: String) {
        val opened = Shelf.empty(compose.activity.applicationContext)
        shelf = opened
        val start = body.indexOf(linked)
        val id = runBlocking {
            opened.notes.importNote(Note(title = "Links", body = body, spans = listOf(TextSpan(start, start + linked.length, link = true))))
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
        compose.waitUntilAtLeastOneExists(hasText("Links"), 10_000)
    }

    private fun field() = compose.onNode(hasSetTextAction() and hasText("See", substring = true))

    private fun layout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        field().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.first()
    }

    // The middle of the character [at], in the field: the text starts after the field's padding.
    private fun tapOn(at: Int, beside: Float = 0f) {
        val box = layout().getBoundingBox(at)
        field().performTouchInput { click(Offset(16.dp.toPx() + box.center.x + beside, 12.dp.toPx() + box.center.y)) }
        compose.waitForIdle()
    }

    @Test
    fun aTapOnTheLinkShowsItsChoices() {
        open("See example.org today", "example.org")
        tapOn(8)
        compose.onNodeWithText("Open").assertExists()
        compose.onNodeWithText("Copy").assertExists()
        compose.onNodeWithText("Remove link").assertExists()
        compose.onNodeWithText("Open").performClick()
        compose.waitForIdle()
        assertEquals("https://example.org", shadowOf(application).nextStartedActivity.data.toString())
    }

    @Test
    fun aTapBesideTheLinkShowsNothing() {
        open("See example.org today", "example.org")
        tapOn(1)
        compose.onAllNodesWithText("Remove link").fetchSemanticsNodes().also { assertEquals(0, it.size) }
        tapOn("See example.org today".lastIndex, beside = 200f)
        assertEquals(0, compose.onAllNodesWithText("Remove link").fetchSemanticsNodes().size)
        assertNull(shadowOf(application).nextStartedActivity)
    }

    @Test
    fun aHostileLinkOnlyCopiesAndGoes() {
        open("See javascript:alert(1) now", "javascript:alert(1)")
        tapOn(8)
        compose.onNodeWithText("Copy").assertExists()
        assertEquals(0, compose.onAllNodesWithText("Open").fetchSemanticsNodes().size)
        compose.onNodeWithText("Remove link").performClick()
        compose.waitForIdle()
        val underlined = layout().layoutInput.text.spanStyles.filter { it.item.textDecoration == TextDecoration.Underline }
        assertEquals(0, underlined.size)
    }
}
