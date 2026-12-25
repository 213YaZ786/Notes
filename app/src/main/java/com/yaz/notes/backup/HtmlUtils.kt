package com.yaz.notes.backup

import androidx.core.util.PatternsCompat
import com.yaz.notes.model.TextSpan
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode

/**
 * NotallyX's reading of a note's HTML into a plain text and its styles.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/imports/HtmlUtils.kt#parseBodyAndSpansFromHtml
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 */
internal fun parseBodyAndSpansFromHtml(
    html: String,
    brTagsAsNewLine: Boolean = true,
    paragraphsAsNewLine: Boolean = false,
): Pair<String, List<TextSpan>> {
    val document: Document = Jsoup.parse(html)
    val rootElement = document.body()
    val bodyText = StringBuilder()
    val spans = mutableListOf<TextSpan>()
    processElement(
        rootElement,
        bodyText,
        spans,
        brTagsAsNewLine = brTagsAsNewLine,
        paragraphsAsNewLine = paragraphsAsNewLine,
    )
    val body = bodyText.trimEnd().toString()
    return Pair(body, spans.map { it.copy(end = it.end.coerceAtMost(body.length)) })
}

/**
 * Adds plain text to [bodyText] and adds its styles to [spans]: `b` or a font weight over 400 is bold, `i` or an italic
 * font italic, `s` strikethrough, `a` or a text starting with `http` a link, a `span` in a monospace font monospace.
 * Theirs takes a styled element's own words alone, trimmed, and drops the space between two of them: here the
 * elements inside it and the spaces are read too.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/imports/HtmlUtils.kt#processElement
 */
private fun processElement(
    element: Element,
    bodyText: StringBuilder,
    spans: MutableList<TextSpan>,
    brTagsAsNewLine: Boolean,
    paragraphsAsNewLine: Boolean,
) {
    val process: (Element) -> Unit = { processElement(it, bodyText, spans, brTagsAsNewLine, paragraphsAsNewLine) }
    for (child in element.childNodes()) {
        when (child) {
            is TextNode -> {
                // If the child is a text node, append its text and update the offset
                val text = child.text()
                if (text != " " || (bodyText.isNotEmpty() && !bodyText.last().isWhitespace())) {
                    bodyText.appendWithUrlCheck(text, spans)
                }
            }

            is Element -> {
                when (child.tagName()) {
                    "b", "strong" -> handleTextSpan(child, bodyText, spans, process, bold = true)

                    "i", "em" -> handleTextSpan(child, bodyText, spans, process, italic = true)

                    "s", "strike", "del" -> handleTextSpan(child, bodyText, spans, process, strikethrough = true)

                    "span" -> {
                        handleTextSpan(
                            child,
                            bodyText,
                            spans,
                            process,
                            monospace = child.isMonospaceFont(),
                            bold = child.isBold(),
                            italic = child.isItalic(),
                            strikethrough = child.attr("style").contains("line-through"),
                        )
                    }

                    "a" -> {
                        val spanStart = bodyText.length
                        bodyText.append(child.text())
                        bodyText.appendLink(spanStart, child.attr("href"), spans)
                    }

                    "div" -> {
                        // div always means new-line, except for first
                        if (bodyText.isNotEmpty()) {
                            bodyText.append("\n")
                        }
                        process(child)
                    }

                    "br" -> {
                        if (brTagsAsNewLine) {
                            bodyText.append("\n")
                        }
                    }

                    else -> {
                        process(child)
                        if (
                            paragraphsAsNewLine &&
                                (child.tagName().startsWith("h") || child.tagName() == "p" || child.tagName() == "li")
                        ) {
                            bodyText.append("\n")
                        }
                    }
                }
            }
        }
    }
}

// https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/imports/HtmlUtils.kt#handleTextSpan
private fun handleTextSpan(
    element: Element,
    bodyText: StringBuilder,
    spans: MutableList<TextSpan>,
    process: (Element) -> Unit,
    bold: Boolean = false,
    italic: Boolean = false,
    strikethrough: Boolean = false,
    monospace: Boolean = false,
) {
    val spanStart = bodyText.length
    process(element)
    if ((bold || italic || strikethrough || monospace) && bodyText.length > spanStart) {
        spans.add(
            TextSpan(
                start = spanStart,
                end = bodyText.length,
                bold = bold,
                italic = italic,
                monospace = monospace,
                strikethrough = strikethrough,
            ),
        )
    }
}

// https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/imports/HtmlUtils.kt#appendWithUrlCheck
private fun StringBuilder.appendWithUrlCheck(text: String, spans: MutableList<TextSpan>) {
    checkForUrlSpan(text, spans, length)
    append(text)
}

// Every address of the text, theirs the first one.
// https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/imports/HtmlUtils.kt#checkForUrlSpan
private fun checkForUrlSpan(
    text: String,
    spans: MutableList<TextSpan>,
    elementOffset: Int,
) {
    if (!text.contains("http")) return
    val matcher = PatternsCompat.WEB_URL.matcher(text)
    while (matcher.find()) {
        if (matcher.group().startsWith("http")) {
            spans.add(TextSpan(start = elementOffset + matcher.start(), end = elementOffset + matcher.end(), link = true))
        }
    }
}

// https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/imports/HtmlUtils.kt#isMonospaceFont
private fun Element.isMonospaceFont(): Boolean {
    val fontFamily = attr("style")
    return fontFamily.contains("monospace", ignoreCase = true) ||
        fontFamily.contains("Source Code Pro", ignoreCase = true)
}

// https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/imports/HtmlUtils.kt#isBold
private fun Element.isBold(): Boolean {
    val style = attr("style")
    return if (style.contains("font-weight:")) {
        val fontWeight: String = style.split("font-weight:")[1].split(";")[0].trim()
        fontWeight == "bold" || (fontWeight.toIntOrNull() ?: 400) > 400 // Google Keep normal text has fontWeight 400
    } else false
}

// https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/imports/HtmlUtils.kt#isItalic
private fun Element.isItalic(): Boolean {
    val style = attr("style")
    return style.contains("font-style:italic")
}
