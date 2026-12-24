package com.yaz.notes.ui.notes

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.AppGraph
import com.yaz.notes.NotesSurface
import com.yaz.notes.model.AppSettings
import com.yaz.notes.model.DockItem
import com.yaz.notes.model.Folder
import com.yaz.notes.model.Note
import com.yaz.notes.model.NoteTimestamp
import com.yaz.notes.model.NoteType
import com.yaz.notes.model.ThemeMode
import com.yaz.notes.screenshot.Shelf
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Undo after Move to trash, Archive and their way back, on the real wall and editor over Shelf's fixed notes. The bar's
 * five seconds pass on Robolectric's paused looper clock (https://robolectric.org/blog/2019/06/04/paused-looper-mode/).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
class MoveUndoTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var shelf: Shelf? = null
    private val moves = NoteMoves(AppGraph.appScope)

    @After
    fun close() {
        moves.commit()
        shelf?.close()
    }

    private fun note(title: String): Note = runBlocking { shelf!!.notes.allNotes() }.first { it.title == title }

    @androidx.compose.runtime.Composable
    private fun Wall(opened: Shelf) {
        NotesListScreen(
            folder = Folder.NOTES,
            label = null,
            query = "",
            onQueryChange = {},
            columns = 2,
            onColumnsChange = {},
            labels = emptyList(),
            onFolder = {},
            onLabel = {},
            dockOrder = DockItem.entries.toList(),
            timestamp = NoteTimestamp.DATE_TIME,
            onDockReorder = {},
            onHome = {},
            onSettings = {},
            onOpen = {},
            onCreate = {},
            repository = opened.notes,
            moves = moves,
        )
    }

    private fun wall() {
        val opened = Shelf.full(compose.activity.applicationContext).also { shelf = it }
        compose.activity.setContent {
            NotesSurface(AppSettings(themeMode = ThemeMode.LIGHT), dynamicColor = false) { Wall(opened) }
        }
        compose.waitUntilAtLeastOneExists(hasText("Passport renewal"), 10_000)
    }

    private fun trashByTheMenu() {
        compose.onNodeWithText("Passport renewal").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Move to trash").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Moved to trash"), 10_000)
    }

    @Test
    fun undoBringsTheNoteBackToItsFolderWithItsPin() {
        wall()
        val before = note("Passport renewal")
        trashByTheMenu()
        assertEquals(Folder.DELETED, note("Passport renewal").folder)
        compose.onNodeWithText("Undo").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Passport renewal"), 10_000)
        assertEquals(before, note("Passport renewal"))
    }

    @Test
    fun notesFromTwoFoldersGoBackEachToItsOwn() {
        wall()
        val ids = runBlocking { shelf!!.notes.allNotes() }
        val chosen = listOf(ids.first { it.folder == Folder.NOTES }, ids.first { it.folder == Folder.ARCHIVED })
        compose.runOnUiThread { runBlocking { moves.moveNotes(shelf!!.notes, chosen, Folder.DELETED) } }
        compose.waitUntilAtLeastOneExists(hasText("2 moved to trash"), 10_000)
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        compose.waitUntil(10_000) { note(chosen[1].title).folder == Folder.ARCHIVED }
        for (one in chosen) assertEquals(one, note(one.title))
    }

    @Test
    fun theBarIsGoneAfterFiveSeconds() {
        wall()
        trashByTheMenu()
        shadowOf(Looper.getMainLooper()).idleFor(4, TimeUnit.SECONDS)
        compose.waitForIdle()
        compose.onNodeWithText("Undo").assertExists()
        shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS)
        compose.waitForIdle()
        assertNull(moves.waiting)
        assertEquals(0, compose.onAllNodesWithText("Undo").fetchSemanticsNodes().size)
        assertEquals(Folder.DELETED, note("Passport renewal").folder)
    }

    @Test
    fun archiveFromTheEditorCanBeUndoneOnTheWall() {
        val opened = Shelf.full(compose.activity.applicationContext).also { shelf = it }
        var editing by mutableStateOf(true)
        compose.activity.setContent {
            NotesSurface(AppSettings(themeMode = ThemeMode.LIGHT), dynamicColor = false) {
                if (editing) {
                    NoteEditorScreen(
                        noteId = opened.colouredId,
                        newType = NoteType.NOTE,
                        timestamp = NoteTimestamp.DATE_TIME,
                        onClose = { editing = false },
                        repository = opened.notes,
                        moves = moves,
                    )
                } else {
                    Wall(opened)
                }
            }
        }
        compose.waitUntilAtLeastOneExists(hasText("Garden plan"), 10_000)
        compose.onNodeWithContentDescription("More").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Archive").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Archived"), 10_000)
        assertEquals(Folder.ARCHIVED, note("Garden plan").folder)
        compose.onNodeWithText("Undo").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Garden plan"), 10_000)
        assertEquals(Folder.NOTES, note("Garden plan").folder)
    }
}
