package com.yaz.notes.ui.notes

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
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
 * Three cases: day, night, and a dark theme over a day configuration (the night tints are chosen by the system's
 * night, the scheme by the theme); the first two are the app's and must read, the third is written down for the day
 * a theme setting differs from the system's. The table is written to build/note-contrast.txt.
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

    @Test
    fun everyNoteColourReadsByDayAndNightGlassOnAndOff() {
        val lines = mutableListOf("case | glass | colour | text | ground | contrast (lowest over the halos)")
        val failures = mutableListOf<String>()
        for ((case, dark, night) in listOf(Triple("day", false, false), Triple("night", true, true), Triple("dark theme, day tints", true, false))) {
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
                    // The third case is written down, not asserted: the app's theme follows the system's night, so a
                    // dark scheme over day tints is not drawn today (noteContainerColor reads isSystemInDarkTheme).
                    if (lowest < 4.5 && dark == night) failures += row
                }
            }
        }
        File("build/note-contrast.txt").writeText(lines.joinToString("\n") + "\n")
        println(lines.joinToString("\n"))
        assertTrue("Under 4.5:1:\n" + failures.joinToString("\n"), failures.isEmpty())
    }
}
