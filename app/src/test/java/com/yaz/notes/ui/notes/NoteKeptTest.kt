package com.yaz.notes.ui.notes

import android.app.Application
import androidx.activity.ComponentActivity
import android.net.Uri
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import com.yaz.notes.crypto.AttachmentStore
import com.yaz.notes.crypto.KeyVault
import java.io.ByteArrayInputStream
import java.io.File
import java.lang.reflect.Modifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.robolectric.Shadows.shadowOf
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.AppGraph
import com.yaz.notes.MainActivity
import com.yaz.notes.NotesSurface
import com.yaz.notes.data.NoteRepository
import com.yaz.notes.data.SettingsRepository
import com.yaz.notes.data.db.NotesDatabase
import com.yaz.notes.model.AppSettings
import com.yaz.notes.model.Note
import com.yaz.notes.model.NoteTimestamp
import com.yaz.notes.model.NoteType
import com.yaz.notes.model.ThemeMode
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A note being written is never lost, doubled or overwritten: the real activity and the real editor over Room's
 * in-memory database, the screen recreated as Anki's editor test recreates its own.
 * https://raw.githubusercontent.com/ankidroid/Anki-Android/main/AnkiDroid/src/test/java/com/ichi2/anki/NoteEditorTest.kt
 * https://developer.android.com/develop/ui/compose/testing/common-patterns
 * https://developer.android.com/training/data-storage/room/testing-db
 */
@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
class NoteKeptTest {

    // An empty activity of the test's own; the app's MainActivity is launched over it where a test needs the whole app.
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** Room's executor, which a test can hold to keep a read waiting. */
    private class Gate : Executor {
        private val thread = Executors.newSingleThreadExecutor()
        private val held = ArrayDeque<Runnable>()
        private var closed = false

        @Synchronized
        override fun execute(command: Runnable) {
            if (closed) held.add(command) else thread.execute(command)
        }

        @Synchronized
        fun close() {
            closed = true
        }

        @Synchronized
        fun open() {
            closed = false
            while (held.isNotEmpty()) thread.execute(held.removeFirst())
        }
    }

    private val gate = Gate()
    private lateinit var database: NotesDatabase
    private lateinit var notes: NoteRepository
    private val putBack = mutableListOf<() -> Unit>()

    @Before
    fun open() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), NotesDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(gate)
            .setTransactionExecutor(gate)
            .build()
        notes = NoteRepository(database)
        give("database", database)
        give("notes", notes)
        give("settings", SettingsRepository(database))
    }

    @After
    fun close() {
        gate.open()
        putBack.forEach { it() }
        database.close()
    }

    // The app's graph hands the test's database to the screens: the value of its lazy property is set, then put back,
    // as ArasClient's TestSettings does.
    // https://raw.githubusercontent.com/ArasTey/ArasClient/HEAD/app/src/test/java/com/aras/client/core/TestSettings.kt#install
    private fun give(name: String, value: Any) {
        val delegateField = AppGraph::class.java.getDeclaredField("$name\$delegate")
        delegateField.isAccessible = true
        val lazy = delegateField.get(AppGraph)!!
        val stored = lazy.javaClass.getDeclaredField("_value").apply { isAccessible = true }
        val before = stored.get(lazy)
        stored.set(lazy, value)
        putBack.add { stored.set(lazy, before) }
    }

    private fun stored(): List<Note> = runBlocking { notes.allNotes() }

    private fun field(index: Int): SemanticsNodeInteraction = compose.onAllNodes(hasSetTextAction())[index]

    /** The words of every text field, in the page's order: date, text, title. */
    private fun written(): List<String> = compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes()
        .map { it.config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty() }

    private fun shown(label: String) = compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()

    /** Frames drawn by hand while the app's own threads work, until [done]. */
    private fun frames(done: () -> Boolean) {
        repeat(500) {
            if (done()) return
            compose.mainClock.advanceTimeByFrame()
            Thread.sleep(2)
        }
        check(done()) { "never happened" }
    }

    /** Lets the writes started by a screen end. */
    private fun settle() {
        repeat(50) {
            compose.waitForIdle()
            Thread.sleep(10)
        }
    }

    private var closed = false

    /** The editor alone, on a note of the test's database. */
    @androidx.compose.runtime.Composable
    private fun Editor(id: Long) {
        NotesSurface(AppSettings(themeMode = ThemeMode.LIGHT), dynamicColor = false) {
            NoteEditorScreen(
                noteId = id,
                newType = NoteType.NOTE,
                timestamp = NoteTimestamp.DATE_TIME,
                onClose = { closed = true },
                repository = notes,
            )
        }
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    /** Past the autosave's pause, the write ended. */
    private fun pause() {
        compose.mainClock.advanceTimeBy(1_500)
        settle()
    }

    // The field's own undo, on the state the open editor holds (the owner of the pending write). Not Ctrl+Z as
    // androidx's TextFieldKeyEventTest presses it: Robolectric's key map gives the chord a letter, which is typed.
    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    private fun undo() {
        val owner = AppGraph::class.java.getDeclaredField("pendingOwner").apply { isAccessible = true }.get(AppGraph)
        compose.runOnUiThread { (owner as NoteEditorState).bodyState.undoState.undo() }
        compose.waitForIdle()
    }

    private fun waitForText(text: String) = compose.waitUntil(10_000) { there(text) }

    private fun there(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    /** Whether the activity's next frame is held back, as its splash screen's listener answers it. */
    private fun held(scenario: ActivityScenario<MainActivity>): Boolean {
        var held = false
        scenario.onActivity { held = it.findViewById<View>(android.R.id.content).viewTreeObserver.dispatchOnPreDraw() }
        return held
    }

    // The splash screen stays while the settings are read and leaves once they are. The listeners are asked as a frame
    // asks them: https://developer.android.com/reference/android/view/ViewTreeObserver#dispatchOnPreDraw()
    @Test
    fun theSplashStaysUntilTheSettingsAreRead() {
        gate.close()
        compose.mainClock.autoAdvance = false
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        frames { shown("Opening") }
        assertTrue(held(scenario))
        gate.open()
        frames { shown("New note") }
        assertFalse(held(scenario))
    }

    // Settings that cannot be read (their table gone) release the splash screen too, on the failed page.
    // https://developer.android.com/reference/android/view/ViewTreeObserver#dispatchOnPreDraw()
    @Test
    fun aFailedReadLeavesTheSplashForTheFailedPage() {
        database.openHelper.writableDatabase.execSQL("DROP TABLE settings")
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        waitForText("Try again")
        assertFalse(held(scenario))
    }

    @Test
    fun aTurnOfTheScreenKeepsTheNoteAndItsUndo() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(10_000) { shown("New note") }
        compose.onNodeWithContentDescription("New note").performClick()
        compose.waitForIdle()
        field(1).performTextInput("These words")
        compose.waitForIdle()
        scenario.recreate()
        compose.waitForIdle()
        assertEquals("These words", written()[1])
        pause()
        undo()
        assertEquals("", written()[1])
        field(1).performTextInput("Again")
        pause()
        assertEquals(listOf("Again"), stored().map { it.body })
    }

    @Test
    fun aKilledProcessReadsTheSameNoteAgain() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Editor(0L) }
        field(2).performTextInput("First")
        pause()
        val id = stored().single().id
        restoration.emulateSavedInstanceStateRestore()
        waitForText("First")
        field(2).performTextReplacement("First and more")
        pause()
        assertEquals(listOf(id to "First and more"), stored().map { it.id to it.title })
    }

    @Test
    fun backBeforeTheLoadEndsLeavesTheNoteAsItWas() {
        val id = runBlocking { notes.save(Note(title = "Kept", body = "These words stay.")) }
        gate.close()
        compose.setContent { Editor(id) }
        compose.waitForIdle()
        back()
        gate.open()
        settle()
        assertEquals(true, closed)
        val note = stored().single()
        assertEquals("Kept", note.title)
        assertEquals("These words stay.", note.body)
    }

    // A full disk, made of SQLite's own refusal: a trigger that raises on every write of a note.
    // https://www.sqlite.org/lang_createtrigger.html#the_raise_function
    @Test
    fun aWriteThatFailsKeepsThePageAndTheNextChangeSavesIt() {
        val sql = database.openHelper.writableDatabase
        for (verb in listOf("INSERT", "UPDATE")) {
            sql.execSQL("CREATE TRIGGER full_$verb BEFORE $verb ON notes BEGIN SELECT RAISE(ABORT, 'disk full'); END")
        }
        compose.setContent { Editor(0L) }
        field(2).performTextInput("Held")
        pause()
        back()
        settle()
        compose.onNodeWithText("Your last changes will be lost").assertExists()
        assertEquals(false, closed)
        compose.onNodeWithText("Cancel").performClick()
        for (verb in listOf("INSERT", "UPDATE")) sql.execSQL("DROP TRIGGER full_$verb")
        field(2).performTextReplacement("Held and saved")
        pause()
        assertEquals(listOf("Held and saved"), stored().map { it.title })
    }

    @Test
    fun aPictureAddedDuringAnAutosaveMakesOneNoteAndOneFile() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        // The media key without Android's Keystore, as NothingLostTest sets it.
        val key = KeyVault::class.java.getDeclaredField("mediaCache").apply { isAccessible = true }
        key.set(if (Modifier.isStatic(key.modifiers)) null else KeyVault, ByteArray(32) { (it * 7 + 3).toByte() })
        val media = File(application.filesDir, "media").apply { deleteRecursively() }
        val uri = Uri.parse("content://pictures/one")
        shadowOf(application.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(ByteArray(64)) }
        val scope = CoroutineScope(Dispatchers.Main)
        val state = NoteEditorState(0L, NoteType.NOTE, notes, AttachmentStore(application), scope, application)
        state.title = "With a picture"
        try {
            gate.close()
            scope.launch { state.store(state.current()) }
            state.addPicture(uri)
            shadowOf(Looper.getMainLooper()).idle()
            gate.open()
            repeat(200) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(5)
            }
            assertEquals(1, stored().size)
            assertEquals(1, stored().single().attachments.size)
            assertEquals(1, media.listFiles().orEmpty().size)
        } finally {
            KeyVault.forgetCache()
        }
    }

    @Test
    fun theWallComesBackWhereItWasInItsFirstFrame() {
        runBlocking {
            for (i in 1..60) notes.importNote(Note(title = "Note $i", createdAt = 1_000L * i, modifiedAt = 1_000L * i))
        }
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        waitForText("Note 60")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Note 20"))
        compose.waitForIdle()
        val card = { compose.onNode(hasText("Note 20") and !hasSetTextAction()) }
        val place = card().fetchSemanticsNode().positionInRoot
        card().performTouchInput { click() }
        compose.waitUntil(10_000) { shown("Pin") }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        frames { shown("New note") }
        card().assertExists()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(place, card().fetchSemanticsNode().positionInRoot)
    }

    @Test
    fun lockedOverANoteThenUnlockedTheNoteIsBack() {
        val settings = SettingsRepository(database)
        runBlocking { settings.setLockEnabled(true) }
        ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(10_000) { there("Unlock") || shown("New note") }
        compose.runOnUiThread { AppGraph.lock.unlock() }
        compose.waitUntil(10_000) { shown("New note") }
        compose.onNodeWithContentDescription("New note").performClick()
        compose.waitForIdle()
        field(1).performTextInput("Secret words")
        compose.waitForIdle()
        compose.runOnUiThread { AppGraph.lock.lockNow() }
        waitForText("Unlock")
        compose.waitForIdle()
        compose.onAllNodesWithText("Secret words").assertCountEquals(0)
        compose.runOnUiThread { AppGraph.lock.unlock() }
        waitForText("Secret words")
        compose.waitForIdle()
        undo()
        assertEquals("", written()[1])
    }

    @Test
    fun aNewNoteRightAfterANewNoteIsBlank() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(10_000) { shown("New note") }
        compose.onNodeWithContentDescription("New note").performClick()
        compose.waitForIdle()
        field(2).performTextInput("First")
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        // The wall is coming back while the editor still fades.
        frames { shown("New note") }
        compose.onNodeWithContentDescription("New note").performClick()
        compose.mainClock.autoAdvance = true
        settle()
        assertEquals(listOf("", ""), written().takeLast(2))
        assertEquals(listOf("First"), stored().map { it.title })
    }
}
