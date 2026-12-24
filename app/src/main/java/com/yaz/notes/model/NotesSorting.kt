package com.yaz.notes.model

import android.icu.text.Collator
import java.util.Locale

/**
 * The order of the wall's notes.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/viewmodel/preference/NotesSorting.kt#SortDirection
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 * not ported: textResId, iconResId (platform: Settings names each order)
 */
enum class SortDirection { ASC, DESC }

/**
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/viewmodel/preference/NotesSorting.kt#NotesSortBy
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 * not ported: textResId, iconResId (platform: Settings names each order)
 */
enum class NotesSortBy(val value: String) {
    TITLE("autoSortByTitle"),
    CREATION_DATE("autoSortByCreationDate"),
    MODIFIED_DATE("autoSortByModifiedDate"),
    COLOR("autoSortByColor");

    companion object {
        fun fromValue(value: String): NotesSortBy? {
            return entries.find { it.value == value }
        }
    }
}

/**
 * The last changed first until the user asks otherwise, where the source starts with the newest.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/viewmodel/preference/NotesSorting.kt#NotesSort
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 * not ported: getText (platform: Settings names each order)
 */
data class NotesSort(
    val sortedBy: NotesSortBy = NotesSortBy.MODIFIED_DATE,
    val sortDirection: SortDirection = SortDirection.DESC,
)

// An untitled note is placed by its first words.
private fun sortTitle(note: Note): String =
    note.title.ifBlank {
        if (note.type == NoteType.LIST) note.items.joinToString(" ") { it.body } else note.body
    }.take(100).trim()

/**
 * NotallyX's ItemSort: pinned notes first whatever the order, then by what is chosen, either way. Titles are compared
 * as the language of the phone orders them, two notes of one colour by their last change, and every tie by the note's
 * number so that the order never dances.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/main/sorting/ItemSort.kt#compare
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 */
fun NotesSort.comparator(locale: Locale): Comparator<Note> {
    val collator = Collator.getInstance(locale)
    fun compare(note1: Note, note2: Note): Int {
        val sort = when (sortedBy) {
            NotesSortBy.TITLE -> collator.compare(sortTitle(note1), sortTitle(note2))
            NotesSortBy.CREATION_DATE -> note1.createdAt.compareTo(note2.createdAt)
            NotesSortBy.MODIFIED_DATE -> note1.modifiedAt.compareTo(note2.modifiedAt)
            NotesSortBy.COLOR -> note1.color.compareTo(note2.color)
        }
        if (sort == 0) {
            if (sortedBy == NotesSortBy.COLOR) {
                val modified = note2.modifiedAt.compareTo(note1.modifiedAt)
                if (modified != 0) return modified
            }
            return note1.id.compareTo(note2.id)
        }
        return if (sortDirection == SortDirection.ASC) sort else -1 * sort
    }
    return Comparator { item1, item2 ->
        val pinnedCompare = item1.pinned.compareTo(item2.pinned) * -1
        if (pinnedCompare != 0) pinnedCompare else compare(item1, item2)
    }
}
