package com.yaz.notes.screenshot

import androidx.activity.compose.setContent
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.TextUnit
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.NotesSurface
import com.yaz.notes.data.SettingsRepository
import com.yaz.notes.model.AppSettings
import com.yaz.notes.model.NoteColor
import com.yaz.notes.model.ThemeMode
import com.yaz.notes.ui.SettingsScreen
import com.yaz.notes.ui.component.LocalLeftHanded
import com.yaz.notes.ui.glass.GlassLook
import com.yaz.notes.ui.glass.LocalGlass
import com.yaz.notes.ui.theme.NotesTheme
import com.yaz.notes.ui.theme.noteContainerColor
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Appearance's settings turned one way, then the other, and their effect read where the user meets it (requests.md
 * point 7: "every setting tested both ways"), as our Contacts app's SettingsBothWaysTest reads its AppSurface. Each
 * change is written through the app's SettingsRepository into its database schema (Shelf, in memory), read back as
 * NotesApp reads it, and the app's own frame, NotesSurface, drawn from it; Settings' tiles found by their text and
 * tapped as Frontr's SettingsScreenshotTest opens a section
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/SettingsScreenshotTest.kt
 * The rows themselves: AppearanceCodecTest.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class, sdk = [36])
class SettingsBothWaysTest : ScreenshotBase() {

    private lateinit var shelf: Shelf

    // The settings NotesApp hands the frame, as its collect of the repository's Flow does.
    private val stored = mutableStateOf(AppSettings())

    @Before
    fun openShelf() {
        RuntimeEnvironment.setQualifiers("w411dp-h914dp-420dpi")
        shelf = Shelf.empty(compose.activity.applicationContext)
    }

    @After
    fun closeShelf() = shelf.close()

    // Written as Settings writes it, then read back from the database and the frame drawn again.
    private fun change(write: suspend SettingsRepository.() -> Unit) {
        runBlocking { shelf.settings.write() }
        stored.value = runBlocking { shelf.settings.current() }
        compose.waitForIdle()
    }

    private fun shows(text: String): Boolean = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private class Seen(
        var scheme: ColorScheme? = null,
        var glass: GlassLook? = null,
        var body: TextUnit = TextUnit.Unspecified,
        var label: TextUnit = TextUnit.Unspecified,
        var note: Color = Color.Unspecified,
    )

    // The app's frame as NotesApp draws every screen in it, and what it hands the screens: the scheme, the glass,
    // two text styles and a coloured note's ground.
    private fun surface(): Seen {
        val seen = Seen()
        compose.activity.setContent {
            NotesSurface(stored.value) {
                val scheme = MaterialTheme.colorScheme
                val glass = LocalGlass.current
                val body = MaterialTheme.typography.bodyLarge.fontSize
                val label = MaterialTheme.typography.labelLarge.fontSize
                val note = noteContainerColor(NoteColor.SAGE)
                SideEffect {
                    seen.scheme = scheme
                    seen.glass = glass
                    seen.body = body
                    seen.label = label
                    seen.note = note
                }
            }
        }
        compose.waitForIdle()
        return seen
    }

    private fun assertDark(seen: Seen) {
        assertTrue(seen.scheme!!.background.luminance() < 0.5f)
        assertTrue(seen.note.luminance() < 0.5f)
        assertEquals(true, seen.glass?.dark)
    }

    private fun assertLight(seen: Seen) {
        assertTrue(seen.scheme!!.background.luminance() > 0.5f)
        assertTrue(seen.note.luminance() > 0.5f)
        assertEquals(false, seen.glass?.dark)
    }

    // The phone by night: Same as the system is dark, Light is light (the notes' colours too), and back.
    @Test
    fun themeOverANightSystem() {
        RuntimeEnvironment.setQualifiers("+night")
        val seen = surface()
        assertDark(seen)
        change { setTheme(ThemeMode.LIGHT) }
        assertLight(seen)
        change { setTheme(ThemeMode.SYSTEM) }
        assertDark(seen)
    }

    // The phone by day: Same as the system is light, Dark is dark (the notes' colours too), and back.
    @Test
    fun themeOverADaySystem() {
        RuntimeEnvironment.setQualifiers("+notnight")
        val seen = surface()
        assertLight(seen)
        change { setTheme(ThemeMode.DARK) }
        assertDark(seen)
        change { setTheme(ThemeMode.SYSTEM) }
        assertLight(seen)
    }

    // At night the ground turns black, and back; by day it changes nothing.
    @Test
    fun pureBlack() {
        val seen = surface()
        change {
            setTheme(ThemeMode.DARK)
            setPureBlack(true)
        }
        assertEquals(Color.Black, seen.scheme!!.background)
        assertEquals(Color.Black, seen.scheme!!.surface)
        change { setPureBlack(false) }
        assertNotEquals(Color.Black, seen.scheme!!.background)
        change {
            setTheme(ThemeMode.LIGHT)
            setPureBlack(true)
        }
        assertNotEquals(Color.Black, seen.scheme!!.background)
        assertTrue(seen.scheme!!.background.luminance() > 0.5f)
    }

    // NotesTheme alone, with Notes' own palette as with the wallpaper's: black only when dark.
    @Test
    fun pureBlackOnlyInTheDarkScheme() {
        val grounds = mutableMapOf<String, Color>()
        compose.activity.setContent {
            for (dynamic in listOf(false, true)) {
                for (dark in listOf(false, true)) {
                    for (black in listOf(false, true)) {
                        NotesTheme(darkTheme = dark, dynamicColor = dynamic, pureBlack = black) {
                            val ground = MaterialTheme.colorScheme.background
                            SideEffect { grounds["$dynamic $dark $black"] = ground }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        for (dynamic in listOf(false, true)) {
            assertEquals(Color.Black, grounds.getValue("$dynamic true true"))
            assertNotEquals(Color.Black, grounds.getValue("$dynamic true false"))
            assertNotEquals(Color.Black, grounds.getValue("$dynamic false true"))
            assertNotEquals(Color.Black, grounds.getValue("$dynamic false false"))
        }
    }

    // Every text style grows or shrinks by the step chosen, on top of Android's font size, and comes back.
    @Test
    fun textScale() {
        val seen = surface()
        val body = seen.body.value
        val label = seen.label.value
        change { setTextScale(1.3f) }
        assertEquals(body * 1.3f, seen.body.value, 0.01f)
        assertEquals(label * 1.3f, seen.label.value, 0.01f)
        change { setTextScale(1.15f) }
        assertEquals(body * 1.15f, seen.body.value, 0.01f)
        change { setTextScale(1f) }
        assertEquals(body, seen.body.value, 0.01f)
        assertEquals(label, seen.label.value, 0.01f)
    }

    // requests.md point 10: a text with no colour of its own (Settings > Troubleshooting's "Notes 2026.12.0", the kit's
    // SettingsTileText) reads the night's text colour under the app's frame, never Material's default black, glass on
    // and off, as Material's Surface provides its content colour to what it holds:
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/Surface.kt#Surface
    // The colour Material's Text draws with is its layout's style colour (Text merges LocalContentColor into the style
    // it hands BasicText), read back from onTextLayout, as this file reads the frame's scheme (surface above).
    @Test
    fun textWithoutColourAtNight() {
        for (glass in listOf(true, false)) {
            change {
                setTheme(ThemeMode.DARK)
                setGlass(glass)
            }
            var drawn = Color.Unspecified
            var onBackground = Color.Unspecified
            compose.activity.setContent {
                NotesSurface(stored.value) {
                    val ground = MaterialTheme.colorScheme.onBackground
                    SideEffect { onBackground = ground }
                    Text("Notes 2026.12.0", onTextLayout = { drawn = it.layoutInput.style.color })
                }
            }
            compose.waitForIdle()
            assertEquals(onBackground, drawn)
            assertNotEquals(Color.Black, drawn)
            assertTrue(drawn.luminance() > 0.5f)
        }
    }

    // Off: no glass look reaches the controls, so they draw Material's own; on: back.
    @Test
    fun glass() {
        val seen = surface()
        assertNotNull(seen.glass)
        change { setGlass(false) }
        assertNull(seen.glass)
        change { setGlass(true) }
        assertNotNull(seen.glass)
    }

    // Left-handed reaches the screens through the app's frame, and comes back: the CompositionLocal's current value,
    // https://developer.android.com/develop/ui/compose/compositionlocal
    @Test
    fun leftHanded() {
        var given = false
        compose.activity.setContent {
            NotesSurface(stored.value) {
                val side = LocalLeftHanded.current
                SideEffect { given = side }
            }
        }
        compose.waitForIdle()
        assertFalse(given)
        change { setLeftHanded(true) }
        assertTrue(given)
        change { setLeftHanded(false) }
        assertFalse(given)
    }

    private fun settingsPage() {
        compose.activity.setContent {
            NotesSurface(stored.value) {
                SettingsScreen(settings = stored.value, onDiagnostics = {}, repository = shelf.settings)
            }
        }
        compose.waitForIdle()
        compose.onAllNodesWithText("Appearance").onFirst().performClick()
        compose.waitForIdle()
    }

    // Pure black is no tile while Light is chosen, and comes back with the system's theme or Dark.
    @Test
    fun pureBlackTileHiddenUnderLight() {
        settingsPage()
        assertTrue(shows("Pure black"))
        change { setTheme(ThemeMode.LIGHT) }
        assertFalse(shows("Pure black"))
        change { setTheme(ThemeMode.DARK) }
        assertTrue(shows("Pure black"))
        change { setTheme(ThemeMode.SYSTEM) }
        assertTrue(shows("Pure black"))
    }

    // "Ticked lines last" is a switch: tapped it is off, tapped again on, each written to the database. As
    // choicesAreStored below, from Frontr's SettingsScreenshotTest
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/SettingsScreenshotTest.kt
    @Test
    fun tickedLinesLastIsStored() {
        compose.activity.setContent {
            NotesSurface(stored.value) {
                SettingsScreen(settings = stored.value, onDiagnostics = {}, repository = shelf.settings)
            }
        }
        compose.waitForIdle()
        compose.onAllNodesWithText("Notes").onFirst().performClick()
        compose.waitForIdle()
        for (on in listOf(false, true)) {
            compose.onAllNodesWithText("Ticked lines last").onFirst().performScrollTo().performClick()
            compose.waitUntil(5_000) { runBlocking { shelf.settings.current() }.autoSortByChecked == on }
            change { }
        }
    }

    // Theme and Text size open their choice; a choice is written to the database.
    @Test
    fun choicesAreStored() {
        settingsPage()
        compose.onAllNodesWithText("Theme").onFirst().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Dark").onFirst().performClick()
        compose.waitUntil(5_000) { runBlocking { shelf.settings.current() }.themeMode == ThemeMode.DARK }
        compose.onAllNodesWithText("Text size").onFirst().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Largest").onFirst().performClick()
        compose.waitUntil(5_000) { runBlocking { shelf.settings.current() }.textScale == 1.3f }
        // The page reads what was stored: the tiles' values (their state for TalkBack) now say Dark and Largest.
        change { }
        assertTrue(compose.onAllNodes(hasStateDescription("Dark")).fetchSemanticsNodes().isNotEmpty())
        assertTrue(compose.onAllNodes(hasStateDescription("Largest")).fetchSemanticsNodes().isNotEmpty())
        compose.onAllNodesWithText("Theme").onFirst().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Same as the system").onFirst().performClick()
        compose.waitUntil(5_000) { runBlocking { shelf.settings.current() }.themeMode == ThemeMode.SYSTEM }
    }
}
