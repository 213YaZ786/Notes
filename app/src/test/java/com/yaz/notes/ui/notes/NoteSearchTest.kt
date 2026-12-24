package com.yaz.notes.ui.notes

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.model.TextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Where the words searched are: NotallyX's findAllOccurrences and extractSearchSnippet as ported, under Robolectric
 * for Android's ICU.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/utils/MiscExtensions.kt#findAllOccurrences
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/misc/highlightableview/HighlightableTextView.kt#extractSearchSnippet
 */
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class, sdk = [36])
class NoteSearchTest {

    private fun String.found(search: String, wordStart: Boolean = false): List<String> =
        findAllOccurrences(search, wordStart).map { (startIndex, end) -> substring(startIndex, end) }

    @Test
    fun accentsAndCaseAreFolded() {
        assertEquals(listOf("Été", "ete"), "Été comme ete".found("ete"))
        assertEquals(listOf("Ete"), "Ete".found("ÉTÉ"))
        // An accent written apart is part of its match.
        assertEquals(listOf("éte\u0301"), "éte\u0301".found("ete"))
    }

    @Test
    fun arabicIsFoundWithAndWithoutItsVowels() {
        assertEquals(listOf("كَتَبَ"), "ثم كَتَبَ".found("كتب", wordStart = true))
        assertEquals(listOf("العصر"), "بعد صلاة العصر".found("العصر"))
    }

    @Test
    fun wordStartKeepsOnlyTheStartOfAWord() {
        val text = "lundi, plus, (lu) élu"
        assertEquals(3 + 1, text.found("lu").size)
        assertEquals(listOf(0 to 2, 13 + 1 to 16), text.findAllOccurrences("lu", wordStart = true))
    }

    @Test
    fun theLimitIsTwentyThousand() {
        assertEquals(20_000, "a ".repeat(20_050).findAllOccurrences("a").size)
        assertEquals(emptyList<Pair<Int, Int>>(), "abc".findAllOccurrences(""))
    }

    @Test
    fun placesAreCountedAfterAnEmoji() {
        val text = "\uD83C\uDF34 dates"
        assertEquals(listOf(3 to 8), text.findAllOccurrences("dates", wordStart = true))
    }

    @Test
    fun theSnippetAtTheStartTheMiddleAndTheEnd() {
        val filler = "x ".repeat(200)
        val atStart = showSearchSnippet(extractSearchSnippet("needle $filler", listOf("needle"))!!, emptyList()).first
        assertTrue(atStart.startsWith("needle") && atStart.endsWith("\u2026"))
        val inMiddle = showSearchSnippet(extractSearchSnippet("$filler needle $filler", listOf("needle"))!!, emptyList()).first
        assertTrue(inMiddle.startsWith("\u2026") && inMiddle.endsWith("\u2026") && "needle" in inMiddle)
        val atEnd = showSearchSnippet(extractSearchSnippet("$filler needle", listOf("needle"))!!, emptyList()).first
        assertTrue(atEnd.startsWith("\u2026") && atEnd.endsWith("needle"))
        assertNull(extractSearchSnippet(filler, listOf("needle")))
    }

    @Test
    fun theStylesStayOnTheirWords() {
        val text = "x ".repeat(200) + "needle bold " + "x ".repeat(200)
        val bold = text.indexOf("bold")
        val snippet = extractSearchSnippet(text, listOf("needle"))!!
        val (shown, spans) = showSearchSnippet(snippet, listOf(TextSpan(bold, bold + 4, bold = true), TextSpan(0, 2, italic = true)))
        assertEquals(1, spans.size)
        assertEquals("bold", shown.substring(spans[0].start, spans[0].end))
    }
}
