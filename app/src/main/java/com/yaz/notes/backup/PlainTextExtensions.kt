package com.yaz.notes.backup

import com.yaz.notes.model.ListItem

/**
 * The lines of a text as a list's lines, their ticks and their one level of indent read from [regex]; blank lines are
 * left out and the first line never hangs.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/imports/txt/PlainTextExtensions.kt#extractListItems
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 */
internal fun CharSequence.extractListItems(regex: Regex): List<ListItem> {
    return regex
        .findAll(this)
        .mapNotNull { matchResult ->
            val isChild = matchResult.groupValues[1] != ""
            val isChecked = matchResult.groupValues[2] != ""
            val itemText = matchResult.groupValues[3]
            if (itemText.isNotBlank()) {
                ListItem(itemText.trim(), isChecked, if (isChild) 1 else 0)
            } else null
        }
        .toList()
        .mapIndexed { idx, item -> if (idx == 0) item.copy(indent = 0) else item }
}

/**
 * How the lines of a text are read, null when it is no list. Theirs takes the blanks and line ends before a line for
 * its indent, any first x for a tick and any first dash or star for a mark: here one line is read at a time, a tick
 * needs its brackets and a mark its space, so "-5", "**bold**" and "xylophone" stay whole.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/imports/txt/PlainTextExtensions.kt#findListSyntaxRegex
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 */
internal fun CharSequence.findListSyntaxRegex(
    checkContains: Boolean = false,
    plainNewLineAllowed: Boolean = false,
): Regex? {
    val checkCallback: (String) -> Boolean =
        if (checkContains) {
            { string -> contains(string, ignoreCase = true) }
        } else {
            { string -> startsWith(string, ignoreCase = true) }
        }
    if (checkCallback("- [ ]") || checkCallback("- [x]") || checkCallback("* [ ]") || checkCallback("* [x]")) {
        return "(?m)^([ \\t]*)(?:[-*] )?(?:\\[ ?([xX]?) ?\\])?(.*)$".toRegex()
    }
    if (checkCallback("[ ]") || checkCallback("[✓]") || checkCallback("[x]")) {
        return "(?m)^([ \\t]*)(?:\\[ ?([✓xX]?) ?\\])?(.*)$".toRegex()
    }
    if (checkCallback("- ") || checkCallback("* ")) {
        return "(?m)^([ \\t]*)(?:[-*] )?()(.*)$".toRegex()
    }
    if (plainNewLineAllowed && contains("\n")) {
        return "(?m)^([ \\t]*)()(.*)$".toRegex()
    }
    return null
}
