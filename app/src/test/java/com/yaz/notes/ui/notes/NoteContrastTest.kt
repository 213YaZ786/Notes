package com.yaz.notes.ui.notes

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.AppGraph
import com.yaz.notes.NotesSurface
import com.yaz.notes.model.AppSettings
import com.yaz.notes.model.NoteTimestamp
import com.yaz.notes.model.NoteType
import com.yaz.notes.model.ThemeMode
import com.yaz.notes.screenshot.Shelf
import org.junit.Assert.assertEquals
import com.yaz.notes.model.NoteColor
import com.yaz.notes.ui.glass.GlassLook
import com.yaz.notes.ui.glass.glassLookOf
import com.yaz.notes.ui.theme.NotesTheme
import com.yaz.notes.ui.theme.noteContainerColor
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * The words of a note against its ground, for each note colour, by day and by night, with Glass effects on and off:
 * WCAG 2's contrast minimum for text, 4.5:1 (https://www.w3.org/TR/WCAG21/#contrast-minimum, the suite's ui-rules 12
 * from Android's core app quality), measured as the app measures it (contrastOf, androidx core's
 * ColorUtils.calculateContrast) on the ground the card and the editor paint (noteGround) with the text colour they
 * choose (getContrastFontColor). With glass on, the ground is checked over the page alone and over each of its halos
 * at full strength, the darkest and the brightest the glass can show through. The colours come from the app's own
 * theme and its noteContainerColor, read in a composition as the screens read them.
 * Four cases: day, night, Dark chosen over a day system and Light chosen over a night one (Settings > Theme, requests.md
 * point 7: the tints follow the theme chosen, not the system's night); all four must read. The table is written to
 * build/note-contrast.txt.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class, sdk = [36])
class NoteContrastTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private class Read(val scheme: ColorScheme, val tints: Map<NoteColor, Color>)

    private fun read(dark: Boolean, systemNight: Boolean): Read {
        RuntimeEnvironment.setQualifiers(if (systemNight) "+night" else "+notnight")
        var read: Read? = null
        compose.activity.setContent {
            NotesTheme(darkTheme = dark, dynamicColor = false) {
                read = Read(MaterialTheme.colorScheme, NoteColor.entries.associateWith { noteContainerColor(it) })
            }
        }
        compose.waitForIdle()
        return checkNotNull(read)
    }

    // The ground with the page under the zone replaced by [page] (a halo over the page's ground).
    private fun groundOver(tint: Color, plain: Boolean, look: GlassLook, page: Color): Color =
        noteGround(tint, plain, GlassLook(look.dark, page, look.halos, look.zoneTint, look.floatTint, look.accentTint, look.quiet))

    // A ticked line of a checklist, its words at CHECKED_ALPHA over the ground: still WCAG 2's 4.5:1.
    // https://www.w3.org/TR/WCAG21/#contrast-minimum
    @Test
    fun aTickedLineStillReads() {
        val failures = mutableListOf<String>()
        for ((dark, night) in listOf(false to false, true to true)) {
            val read = read(dark, night)
            for (glassOn in listOf(true, false)) {
                val look = if (glassOn) glassLookOf(read.scheme, quiet = true) else null
                for (colour in NoteColor.entries) {
                    val tint = read.tints.getValue(colour)
                    val plain = colour == NoteColor.DEFAULT
                    val ground = noteGround(tint, plain, look)
                    val font = getContrastFontColor(ground, read.scheme).copy(alpha = CHECKED_ALPHA)
                    val grounds = listOf(ground) + look?.halos.orEmpty().map { halo ->
                        groundOver(tint, plain, look!!, halo.color.compositeOver(look.ground))
                    }
                    val lowest = grounds.minOf { contrastOf(font.compositeOver(it), it) }
                    if (lowest < 4.5) failures += "dark $dark, glass $glassOn, ${colour.name}: $lowest"
                }
            }
        }
        assertTrue("Under 4.5:1:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    // A word found on a ticked line is drawn with its own pair's colour, without the line's dimming, on the real list:
    // the one shown and the others.
    // https://www.w3.org/TR/WCAG21/#contrast-minimum
    @Test
    fun aWordFoundOnATickedLineIsNotDimmed() {
        val shelf = Shelf.full(compose.activity.applicationContext)
        val moves = NoteMoves(AppGraph.appScope)
        var scheme: ColorScheme? = null
        compose.activity.setContent {
            NotesSurface(AppSettings(themeMode = ThemeMode.LIGHT), dynamicColor = false) {
                scheme = MaterialTheme.colorScheme
                NoteEditorScreen(
                    noteId = shelf.listId,
                    newType = NoteType.LIST,
                    timestamp = NoteTimestamp.DATE_TIME,
                    onClose = {},
                    repository = shelf.notes,
                    moves = moves,
                    initialSearch = "o",
                )
            }
        }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("1/2")).fetchSemanticsNodes().isNotEmpty() }
        val results = mutableListOf<TextLayoutResult>()
        // A ticked line is read only, so it has no set text action.
        compose.onNode(hasText("Olive oil"))
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val lit = results.first().layoutInput.text.spanStyles.filter { it.item.background != Color.Unspecified }
        val colours = checkNotNull(scheme)
        assertEquals(
            setOf(colours.onTertiary to colours.tertiary, colours.onTertiaryContainer to colours.tertiaryContainer),
            lit.map { it.item.color to it.item.background }.toSet(),
        )
        assertTrue(lit.all { it.item.color.alpha == 1f })
        moves.commit()
        shelf.close()
    }

    // A word found, and the one Find shows: the theme's opaque pairs, so their own ground on every note colour.
    // https://www.w3.org/TR/WCAG21/#contrast-minimum
    @Test
    fun aWordFoundReads() {
        for ((dark, night) in listOf(false to false, true to true)) {
            val scheme = read(dark, night).scheme
            assertTrue(contrastOf(scheme.onTertiaryContainer, scheme.tertiaryContainer) >= 4.5)
            assertTrue(contrastOf(scheme.onTertiary, scheme.tertiary) >= 4.5)
        }
    }

    @Test
    fun everyNoteColourReadsByDayAndNightGlassOnAndOff() {
        val lines = mutableListOf("case | glass | colour | text | ground | contrast (lowest over the halos)")
        val failures = mutableListOf<String>()
        val cases = listOf(
            Triple("day", false, false),
            Triple("night", true, true),
            Triple("dark theme, day system", true, false),
            Triple("light theme, night system", false, true),
        )
        for ((case, dark, night) in cases) {
            val read = read(dark, night)
            for (glassOn in listOf(true, false)) {
                val look = if (glassOn) glassLookOf(read.scheme, quiet = true) else null
                for (colour in NoteColor.entries) {
                    val tint = read.tints.getValue(colour)
                    val plain = colour == NoteColor.DEFAULT
                    val ground = noteGround(tint, plain, look)
                    val font = getContrastFontColor(ground, read.scheme)
                    var lowest = contrastOf(font, ground)
                    if (look != null) {
                        for (halo in look.halos) {
                            val page = halo.color.compositeOver(look.ground)
                            lowest = minOf(lowest, contrastOf(font, groundOver(tint, plain, look, page)))
                        }
                    }
                    val row = "%s | %s | %s | #%08X | #%08X | %.2f".format(
                        case, if (glassOn) "on" else "off", colour.name, font.toArgb(), ground.toArgb(), lowest,
                    )
                    lines += row
                    if (lowest < 4.5) failures += row
                }
            }
        }
        File("build/note-contrast.txt").writeText(lines.joinToString("\n") + "\n")
        println(lines.joinToString("\n"))
        assertTrue("Under 4.5:1:\n" + failures.joinToString("\n"), failures.isEmpty())
    }
}
