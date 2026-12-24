package com.yaz.notes.model

/**
 * Turns what the user typed into a safe FTS4 MATCH expression.
 *
 * Every word becomes a quoted prefix term, so "réunion lu" finds
 * "Réunion lundi". Quoting keeps AND, OR, NOT and NEAR from acting as
 * operators, and only letters and digits survive, so no user input can
 * change the shape of the query. Accents and case are folded by the
 * unicode61 tokenizer of the table, not here.
 */
object FtsQuery {
    const val MAX_TERMS = 10
    const val MAX_TERM_LENGTH = 64

    fun build(input: String): String? {
        val terms = splitIntoFtsTokens(input)
        if (terms.isEmpty()) return null
        return terms.joinToString(separator = " ") { term -> "\"$term*\"" }
    }

    /**
     * The words of [s], what [build] asks the index for and what is lit where they are found: ContactsProvider's
     * splitIntoFtsTokens, split on everything but letters and digits, and capped.
     * https://raw.githubusercontent.com/aosp-mirror/platform_packages_providers_contactsprovider/master/src/com/android/providers/contacts/SearchIndexManager.java#splitIntoFtsTokens
     * (Apache-2.0, The Android Open Source Project)
     */
    fun splitIntoFtsTokens(s: String): List<String> {
        val ret = ArrayList<String>()
        val token = StringBuilder()
        fun flush() {
            if (token.isNotEmpty() && ret.size < MAX_TERMS) {
                ret.add(token.toString().take(MAX_TERM_LENGTH))
            }
            token.setLength(0)
        }
        for (char in s) {
            if (char.isLetterOrDigit()) token.append(char) else flush()
        }
        flush()
        return ret
    }
}
