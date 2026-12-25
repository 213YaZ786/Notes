package com.yaz.notes.backup

import com.yaz.notes.model.TextSpan
import org.commonmark.Extension
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.CustomNode
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.Parser
import org.commonmark.renderer.markdown.MarkdownRenderer

/**
 * NotallyX's reading of Markdown into a plain text and its styles: bold, italic, monospace, strikethrough and links;
 * any other formatting stays as it is written. Theirs drops blocks of code and HTML, which are kept here, and keeps a
 * link's address in the span: Notes' spans have none, so an address that is not the words themselves follows them.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/imports/markdown/MarkdownUtils.kt#parseBodyAndSpansFromMarkdown
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 */
internal fun parseBodyAndSpansFromMarkdown(input: String): Pair<String, List<TextSpan>> {
    val extensions: List<Extension> = listOf(StrikethroughExtension.create())
    // Prepare renderer with GFM strikethrough
    val renderer = MarkdownRenderer.builder().extensions(extensions).build()
    val parser: Parser = Parser.builder().extensions(extensions).build()
    val document: Node = parser.parse(input)

    val sb = StringBuilder()
    val spans = mutableListOf<TextSpan>()

    // Visitor that builds text and collects spans based on the node ranges in the built text
    document.accept(
        object : AbstractVisitor() {
            override fun visit(text: Text) {
                sb.append(text.literal)
            }

            override fun visit(softLineBreak: SoftLineBreak) {
                sb.append('\n')
            }

            override fun visit(hardLineBreak: HardLineBreak) {
                sb.append('\n')
            }

            override fun visit(paragraph: Paragraph) {
                visitChildren(paragraph)
                if (sb.isNotEmpty() && (sb.last() != '\n')) sb.append('\n')
            }

            override fun visit(code: Code) {
                val start = sb.length
                sb.append(code.literal)
                val end = sb.length
                spans.add(TextSpan(start, end, monospace = true))
            }

            override fun visit(emphasis: Emphasis) {
                val start = sb.length
                visitChildren(emphasis)
                val end = sb.length
                if (start != end) spans.add(TextSpan(start, end, italic = true))
            }

            override fun visit(strongEmphasis: StrongEmphasis) {
                val start = sb.length
                visitChildren(strongEmphasis)
                val end = sb.length
                if (start != end) spans.add(TextSpan(start, end, bold = true))
            }

            override fun visit(customNode: CustomNode) {
                if (customNode is Strikethrough) {
                    val start = sb.length
                    visitChildren(customNode)
                    val end = sb.length
                    if (start != end) spans.add(TextSpan(start, end, strikethrough = true))
                } else {
                    render(customNode)
                }
            }

            override fun visit(link: Link) {
                val start = sb.length
                visitChildren(link)
                sb.appendLink(start, link.destination, spans)
            }

            override fun visit(codeBlock: FencedCodeBlock) = appendCode(codeBlock.literal)

            override fun visit(codeBlock: IndentedCodeBlock) = appendCode(codeBlock.literal)

            override fun visit(htmlInline: HtmlInline) {
                sb.append(htmlInline.literal)
            }

            override fun visit(htmlBlock: HtmlBlock) {
                sb.append(htmlBlock.literal)
                if (sb.isNotEmpty() && sb.last() != '\n') sb.append('\n')
            }

            // For other blocks (Headings, Lists, etc.), just add raw markdown
            override fun visit(heading: Heading) = render(heading)

            override fun visit(blockQuote: BlockQuote) = render(blockQuote)

            override fun visit(bulletList: BulletList) = render(bulletList)

            override fun visit(orderedList: OrderedList) = render(orderedList)

            override fun visit(listItem: ListItem) = render(listItem)

            override fun visit(thematicBreak: ThematicBreak) = render(thematicBreak)

            override fun visit(image: Image) = render(image)

            private fun appendCode(literal: String) {
                val start = sb.length
                sb.append(literal.trimEnd('\n'))
                val end = sb.length
                if (start != end) spans.add(TextSpan(start, end, monospace = true))
                sb.append('\n')
            }

            private fun render(node: Node) {
                sb.append(renderer.render(node))
                if (sb.isNotEmpty() && sb.last() != '\n') sb.append('\n')
            }
        },
    )

    // Trim a final single trailing newline introduced by paragraph/list handling
    val body = if (sb.endsWith("\n")) sb.trimEnd('\n').toString() else sb.toString()
    return Pair(body, spans.map { it.copy(end = it.end.coerceAtMost(body.length)) })
}

/** The words from [start] made a link. An address that is not those words is written after them and is the link. */
internal fun StringBuilder.appendLink(start: Int, destination: String, spans: MutableList<TextSpan>) {
    val text = substring(start).trim().trimEnd('/')
    val address = destination.trim().trimEnd('/')
    val same = address.isEmpty() || address == text || address.substringAfter("://") == text || address.removePrefix("mailto:") == text
    if (same) {
        if (length > start) spans.add(TextSpan(start, length, link = true))
        return
    }
    if (text.isNotEmpty()) append(" (")
    val end = length + destination.length
    spans.add(TextSpan(length, end, link = true))
    append(destination)
    if (text.isNotEmpty()) append(")")
}
