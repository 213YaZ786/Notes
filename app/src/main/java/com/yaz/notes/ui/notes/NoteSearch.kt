package com.yaz.notes.ui.notes

import android.icu.text.Collator
import android.icu.text.RuleBasedCollator
import android.icu.text.StringSearch
import com.yaz.notes.model.FtsQuery
import com.yaz.notes.model.ListItem
import com.yaz.notes.model.Note
import com.yaz.notes.model.NoteType
import com.yaz.notes.model.TextSpan
import java.text.StringCharacterIterator
import java.util.Locale

/*
 * Where the words searched are, for the wall's cards and for Find in a note.
 */

/**
 * NotallyX's findAllOccurrences, its loop and its limit, with accents and case folded as the search's own table folds
 * them: Android's ICU StringSearch at PRIMARY strength in place of indexOf, whose match may be longer or shorter than
 * what was typed, so its own length is read. With [wordStart] only a match at a word's start is kept, as the search's
 * prefix terms match; an accent written apart belongs to the word it follows. Each pair is the start and the end,
 * excluded.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/utils/MiscExtensions.kt#findAllOccurrences
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 */
internal fun String.findAllOccurrences(search: String, wordStart: Boolean = false): List<Pair<Int, Int>> {
    val limit = 20_000
    if (search.isEmpty() || isEmpty()) return emptyList()
    val collator = Collator.getInstance(Locale.ROOT) as RuleBasedCollator
    collator.strength = Collator.PRIMARY
    val matches = StringSearch(search, StringCharacterIterator(this), collator)
    val result = mutableListOf<Pair<Int, Int>>()
    var startIndex = matches.first()
    while (startIndex != StringSearch.DONE) {
        val index = startIndex
        val inWord = index > 0 && codePointBefore(index).let {
            Character.isLetterOrDigit(it) || Character.getType(it) == Character.NON_SPACING_MARK.toInt()
        }
        if (matches.matchLength > 0 && !(wordStart && inWord)) {
            result.add(index to (index + matches.matchLength))
            if (result.size >= limit) break
        }
        startIndex = matches.next()
    }
    return result
}

/**
 * findAllOccurrences for each of several words: every place one of them is found, in order, those that overlap joined.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/utils/MiscExtensions.kt#findAllOccurrences
 */
internal fun String.findAllOccurrences(search: List<String>, wordStart: Boolean): List<Pair<Int, Int>> {
    val result = mutableListOf<Pair<Int, Int>>()
    for ((startIndex, end) in search.flatMap { findAllOccurrences(it, wordStart) }.sortedBy { it.first }) {
        val last = result.lastOrNull()
        if (last != null && startIndex < last.second) {
            result[result.lastIndex] = last.first to maxOf(last.second, end)
        } else {
            result.add(startIndex to end)
        }
    }
    return result
}

/** Amount of lines to show for a search snippet on top and below the keyword line */
internal const val SEARCH_SNIPPET_ITEM_LINES = 2
internal const val SEARCH_SNIPPET_SIZE = 100
private const val ELLIPSED_TEXT = "\u2026"

/**
 * NotallyX's Snippet; [start] is where it begins in the whole text, to move the styles with their words.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/misc/highlightableview/HighlightableTextView.kt#Snippet
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 */
internal data class Snippet(
    val text: String,
    val keyword: String,
    val keywordIdx: Int,
    val includesFirstLine: Boolean,
    val includesLastLine: Boolean,
    val start: Int,
)

/**
 * NotallyX's extractSearchSnippet, around the first place one of [keywords] is found, never through the middle of a
 * character written on two.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/misc/highlightableview/HighlightableTextView.kt#extractSearchSnippet
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 */
internal fun extractSearchSnippet(text: String, keywords: List<String>): Snippet? {
    val match = text.findAllOccurrences(keywords, wordStart = true).firstOrNull() ?: return null
    val keywordIndex = match.first
    val keyword = text.substring(match.first, match.second)
    if (text.length <= (2 * SEARCH_SNIPPET_SIZE) + keyword.length) {
        return Snippet(text, keyword, keywordIndex, true, true, 0)
    }
    var start = (keywordIndex - SEARCH_SNIPPET_SIZE).coerceAtLeast(0)
    var end = (keywordIndex + keyword.length + SEARCH_SNIPPET_SIZE).coerceAtMost(text.lastIndex)
    if (start > 0 && text[start].isLowSurrogate()) start--
    if (end < text.lastIndex && text[end].isHighSurrogate()) end++
    val snippetText = text.substring(start, end + 1)
    val keywordIdxInSnippet = keywordIndex - start
    return Snippet(snippetText, keyword, keywordIdxInSnippet, start == 0, end == text.lastIndex, start)
}

/**
 * NotallyX's showSearchSnippet: the ellipsis where the text goes on, the styles moved with their words.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/misc/highlightableview/HighlightableTextView.kt#showSearchSnippet
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 * not ported: highlight, isVisible, maxLines (in app/src/main/java/com/yaz/notes/ui/notes/NoteCard.kt#NoteCard)
 */
internal fun showSearchSnippet(snippet: Snippet, spans: List<TextSpan>): Pair<String, List<TextSpan>> {
    val displayedText = buildString {
        if (!snippet.includesFirstLine) append(ELLIPSED_TEXT)
        append(snippet.text)
        if (!snippet.includesLastLine) append(ELLIPSED_TEXT)
    }
    val displayKeywordIdx = if (snippet.includesFirstLine) 0 else ELLIPSED_TEXT.length
    val moved = spans.mapNotNull { span ->
        val start = (span.start - snippet.start).coerceIn(0, snippet.text.length)
        val end = (span.end - snippet.start).coerceIn(0, snippet.text.length)
        if (start < end) span.copy(start = start + displayKeywordIdx, end = end + displayKeywordIdx) else null
    }
    return displayedText to moved
}

/** What a card shows of a search: the places lit in each of its texts, and what of a long one is shown. */
internal data class NoteFound(
    val title: List<Pair<Int, Int>> = emptyList(),
    /** The body as the card shows it, null when the word is not in it. */
    val body: String? = null,
    val spans: List<TextSpan> = emptyList(),
    val bodyLit: List<Pair<Int, Int>> = emptyList(),
    /** The list's lines around the one found, null when none holds it, and what is lit in each. */
    val items: List<ListItem>? = null,
    val itemsLit: List<List<Pair<Int, Int>>> = emptyList(),
    val labels: List<Pair<Int, Int>> = emptyList(),
)

/**
 * NotallyX's bind with its search keyword: what of the title, the body, the lines and the labels the card shows lit,
 * worked out off the main thread with the search itself. What is looked for is the whole of what is typed; when the
 * note holds it nowhere, each of its words. A label is found by any part of its name.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/main/BaseNoteVH.kt#bind
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 * not ported: updateCheck, setSearchKeyword (in app/src/main/java/com/yaz/notes/ui/notes/NoteCard.kt#NoteCard)
 */
internal fun Note.bind(searchKeyword: String): NoteFound {
    val keyword = searchKeyword.trim()
    val texts = listOf(title) + labels + if (type == NoteType.NOTE) listOf(body) else items.map { it.body }
    val search = if (texts.any { it.findAllOccurrences(keyword, wordStart = true).isNotEmpty() }) {
        listOf(keyword)
    } else {
        FtsQuery.splitIntoFtsTokens(keyword)
    }
    val names = labels.joinToString(separator = "   ")
    val snippet = if (type == NoteType.NOTE) extractSearchSnippet(body, search) else null
    val shown = snippet?.let { showSearchSnippet(it, spans) }
    val window = if (type == NoteType.LIST) bindListSearch(items, search) else null
    // A long line is cut around its word as a long body is.
    val initializedItems = window?.map { index ->
        val item = items[index]
        val line = extractSearchSnippet(item.body, search)
        if (line == null) item else item.copy(body = showSearchSnippet(line, emptyList()).first)
    }
    return NoteFound(
        title = title.findAllOccurrences(search, wordStart = true),
        body = shown?.first,
        spans = shown?.second.orEmpty(),
        bodyLit = shown?.first?.findAllOccurrences(search, wordStart = true).orEmpty(),
        items = initializedItems,
        itemsLit = initializedItems.orEmpty().map { it.body.findAllOccurrences(search, wordStart = true) },
        labels = names.findAllOccurrences(search, wordStart = true) + names.findAllOccurrences(keyword),
    )
}
