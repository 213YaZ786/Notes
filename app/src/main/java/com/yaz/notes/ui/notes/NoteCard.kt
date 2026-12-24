package com.yaz.notes.ui.notes

import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import com.yaz.notes.model.NoteColor
import com.yaz.notes.ui.glass.GlassLook
import com.yaz.notes.ui.glass.LocalGlass
import com.yaz.notes.ui.glass.glassZone
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import com.yaz.notes.model.ListItem
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import com.yaz.notes.R
import com.yaz.notes.model.AttachmentKind
import com.yaz.notes.model.Note
import com.yaz.notes.model.NoteTimestamp
import com.yaz.notes.model.NoteType
import com.yaz.notes.ui.component.rememberGroupLabelSize
import com.yaz.notes.ui.theme.noteContainerColor
import kotlinx.coroutines.launch

private const val PREVIEW_LINES = 8
private const val PREVIEW_ITEMS = 6

/** Far more than the preview's lines hold; the rest of a long text is never laid out on the wall. */
internal const val PREVIEW_CHARS = 4_000

/** How much of its colour a coloured note lays over the glass. */
internal const val NOTE_WASH = 0.6f
private val SELECTED_OUTLINE = 3.5.dp

@Composable
internal fun NoteCard(
    note: Note,
    timestamp: NoteTimestamp,
    selected: Boolean,
    modifier: Modifier = Modifier,
    // What a search found in this note, lit; null outside a search.
    found: NoteFound? = null,
) {
    // A word found, on the theme's own pair, which reads on every note colour.
    val highlight = SpanStyle(
        background = MaterialTheme.colorScheme.tertiaryContainer,
        color = MaterialTheme.colorScheme.onTertiaryContainer,
    )
    // No gesture lives here. The wall reads taps, long presses and the
    // selection sweep in one place, because a detector on the card would
    // race the one on the grid for the same long press.

    // A card answers being picked: it settles back a little and gives one
    // short shake, rather than wobbling for as long as it stays selected.
    // Scale and tilt are spatial, so they ride Material 3 Expressive's spatial springs (MotionScheme,
    // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/MotionScheme.kt#expressive):
    // the default one for the settle, the fast one for each step of the shake.
    // not ported: expressive (the theme already builds it, NotesTheme; the card reads it through MaterialTheme.motionScheme).
    val motion = MaterialTheme.motionScheme
    val settle = motion.defaultSpatialSpec<Float>()
    val shake = motion.fastSpatialSpec<Float>()
    val scale = remember { Animatable(1f) }
    val tilt = remember { Animatable(0f) }
    LaunchedEffect(selected) {
        if (selected) {
            launch { scale.animateTo(targetValue = 0.955f, animationSpec = settle) }
            tilt.animateTo(1.6f, shake)
            tilt.animateTo(-1.6f, shake)
            tilt.animateTo(0.8f, shake)
            tilt.animateTo(0f, shake)
        } else {
            launch { tilt.animateTo(0f, shake) }
            scale.animateTo(targetValue = 1f, animationSpec = settle)
        }
    }

    // No border at rest, by glass or without it: Material's filled card has none (Suite U19). The outline only
    // marks a selected card, its colour faded in and out on the effects spring, drawn through Card's own border
    // parameter because the card paints its background after the modifier chain and covers a stroke drawn there.
    val glass = LocalGlass.current
    val borderColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
        animationSpec = motion.defaultEffectsSpec(),
        label = "card outline colour",
    )
    val shape = MaterialTheme.shapes.largeIncreased
    // A coloured note is glass washed with its colour, a plain one is clear glass.
    val tint = noteContainerColor(note.color)
    val pane = when {
        glass == null -> Modifier
        note.color == NoteColor.DEFAULT -> Modifier.glassZone(shape, glass)
        else -> Modifier.glassZone(shape, glass).background(tint.copy(alpha = NOTE_WASH), shape)
    }
    // Every word, icon and box on the card takes the theme's text colour that stands out from the ground the card
    // really paints, by day and by night, glass on or off.
    val ground = noteGround(tint, plain = note.color == NoteColor.DEFAULT, look = glass)
    val font = getContrastFontColor(ground, MaterialTheme.colorScheme)
    Card(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                rotationZ = tilt.value
            }
            .then(pane),
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = if (glass != null) Color.Transparent else tint,
            contentColor = font,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(SELECTED_OUTLINE, borderColor),
    ) {
        val picture = note.attachments.firstOrNull { it.kind == AttachmentKind.IMAGE }
        if (picture != null) {
            AttachmentImage(
                name = picture.fileName,
                targetPx = 480,
                modifier = Modifier.fillMaxWidth().height(132.dp),
            )
        }
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            NoteStamp(at = note.createdAt, format = timestamp)
            if (note.title.isNotBlank()) {
                // The title takes the lines it needs and the card grows with it; a word too long for the line
                // shrinks, last, never under 14 sp.
                // Every text the user wrote takes its direction from its own first strong letter, paragraph by
                // paragraph, and the card's width so a right-to-left one starts at the right.
                // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/ui/ui-text/src/commonMain/kotlin/androidx/compose/ui/text/style/TextDirection.kt#TextDirection
                WrappedName(
                    text = note.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, textDirection = TextDirection.Content),
                    lit = found?.title.orEmpty(),
                    litStyle = highlight,
                )
            }
            when (note.type) {
                NoteType.NOTE -> if (note.body.isNotBlank()) {
                    Text(
                        // The preview carries the styles too, otherwise a
                        // note reads differently on the wall and in the
                        // editor. A link keeps its underline in the card's
                        // text colour, so it reads on every ground.
                        // Only what the preview can show is laid out; annotate clips the spans to it.
                        // In a search, the part around the word found, whole, as NotallyX's showSearchSnippet.
                        text = annotate(
                            text = found?.body ?: note.body.truncate(PREVIEW_CHARS).toString(),
                            spans = if (found?.body != null) found.spans else note.spans,
                            linkColor = font,
                        ).highlight(found?.bodyLit.orEmpty(), highlight),
                        style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                        maxLines = if (found?.body != null) Int.MAX_VALUE else PREVIEW_LINES,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                NoteType.LIST -> ListPreview(note, found, highlight)
            }
            if (note.labels.isNotEmpty()) {
                // A label's name is never cut: the names wrap under one another.
                WrappedName(
                    text = note.labels.joinToString(separator = "   "),
                    style = MaterialTheme.typography.labelSmall.copy(textDirection = TextDirection.Content),
                    lit = found?.labels.orEmpty(),
                    litStyle = highlight,
                )
            }
        }
    }
}

/**
 * NotallyX's truncate, without its "(n more characters)" words: the card's maxLines draws the ellipsis.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/utils/MiscExtensions.kt#truncate
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 */
private fun CharSequence.truncate(limit: Int): CharSequence {
    return if (length > limit) {
        take(limit)
    } else {
        this
    }
}

/**
 * The creation date, above everything else on the card. Nothing is drawn
 * when the format is off or the note carries no date. It wraps and is
 * never cut.
 */
@Composable
private fun NoteStamp(at: Long, format: NoteTimestamp) {
    val text = stampText(at = at, format = format) ?: return
    WrappedName(text = text, style = MaterialTheme.typography.labelSmall)
}

/**
 * NotallyX's highlight: the places of [occurrences] drawn over [style]'s ground, on the text as it is styled.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/misc/highlightableview/HighlightableTextView.kt#highlight
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 */
internal fun AnnotatedString.highlight(occurrences: List<Pair<Int, Int>>, style: SpanStyle): AnnotatedString {
    if (occurrences.isEmpty()) return this
    return buildAnnotatedString {
        append(this@highlight)
        for ((startIdx, endIdx) in occurrences) {
            if (startIdx < endIdx && endIdx <= this@highlight.length) addStyle(style, startIdx, endIdx)
        }
    }
}

/**
 * NotallyX's bindListSearch: which lines of a list a card shows, those around the first one that holds a word of
 * [keywords]; null when none does, the list then shown from its start.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/main/BaseNoteVH.kt#bindListSearch
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 * not ported: bindList, bindItemsRemaining, handleChecked (in app/src/main/java/com/yaz/notes/ui/notes/NoteCard.kt#ListPreview)
 * not ported: highlight (in app/src/main/java/com/yaz/notes/ui/notes/NoteSearch.kt#bind)
 * not ported: updateLayoutParams (platform: Compose padding on the row)
 */
internal fun bindListSearch(initializedItems: List<ListItem>, keywords: List<String>): IntRange? {
    val keywordItemIdx = initializedItems.indexOfFirst {
        it.body.findAllOccurrences(keywords, wordStart = true).isNotEmpty()
    }
    if (keywordItemIdx == -1) return null
    val startItemIdx = (keywordItemIdx - SEARCH_SNIPPET_ITEM_LINES).coerceAtLeast(0)
    val endItemIdx = (keywordItemIdx + SEARCH_SNIPPET_ITEM_LINES).coerceAtMost(initializedItems.lastIndex)
    return startItemIdx..endItemIdx
}

/**
 * The first lines of a checklist, an empty box or a ticked one before each, as tall as a line of its text and in the
 * note's text colour, an indented line pushed in; then how many are left.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/main/BaseNoteVH.kt#bindList
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 * not ported: bindListSearch (in app/src/main/java/com/yaz/notes/ui/notes/NoteCard.kt#bindListSearch)
 * not ported: bindItemsRemaining (platform: the line below the list)
 * not ported: forceShowFirstItem (platform: the constant is never below one)
 * not ported: setTextSizeSp, updatePadding (platform: theme styles and Compose spacing)
 * not ported: updateLayoutParams (platform: Compose padding on the row)
 */
@Composable
private fun ListPreview(note: Note, found: NoteFound?, style: SpanStyle) {
    // In a search, the lines around the one found, each shown whole.
    val filteredList = found?.items ?: note.items.take(PREVIEW_ITEMS)
    val box = with(LocalDensity.current) { MaterialTheme.typography.bodyMedium.lineHeight.toDp() }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        filteredList.forEachIndexed { index, item ->
            Row(modifier = Modifier.padding(start = if (item.indent > 0) 20.dp else 0.dp)) {
                Icon(
                    painter = painterResource(handleChecked(item.checked)),
                    // A ticked box is said, an empty one nothing.
                    contentDescription = if (item.checked) stringResource(R.string.item_ticked) else null,
                    modifier = Modifier.size(box),
                    tint = LocalContentColor.current,
                )
                Text(
                    text = AnnotatedString(item.body.truncate(PREVIEW_CHARS).toString())
                        .highlight(found?.itemsLit?.getOrNull(index).orEmpty(), style),
                    style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                    fontFamily = FontFamily.Default,
                    maxLines = if (found?.items != null) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                )
            }
        }
        val rest = note.items.size - filteredList.size
        if (rest > 0) {
            Text(
                text = pluralStringResource(R.plurals.more_items, rest, rest),
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

// NotallyX's handleChecked: its checkbox_16 or checkbox_outline_16.
// https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/main/BaseNoteVH.kt#handleChecked
private fun handleChecked(checked: Boolean): Int =
    if (checked) R.drawable.checkbox_16 else R.drawable.checkbox_outline_16

/**
 * The colour of everything written on a note: the theme's text colour that stands out from the note's ground,
 * as NotallyX's getContrastFontColor picks R.color.TextDark on a light ground and R.color.TextLight on a dark one.
 * Here both colours come from the theme, never a fixed black or white: onSurface and inverseOnSurface, one dark and
 * one light in either scheme (Material pairs inverseOnSurface with inverseSurface, the other scheme's ground), so a
 * light note by night takes the night scheme's dark text and a dark note by day its light one.
 * Ported from https://github.com/PhilKes/NotallyX/blob/main/app/src/main/java/com/philkes/notallyx/presentation/UiExtensions.kt#getContrastFontColor
 * not ported: Context and ContextCompat.getColor (the colours are the Compose theme's), getSlightContrastColor (no
 * tinted outline on a card here).
 */
internal fun getContrastFontColor(backgroundColor: Color, scheme: ColorScheme): Color {
    val textDark = if (scheme.onSurface.luminanceOf() <= scheme.inverseOnSurface.luminanceOf()) scheme.onSurface else scheme.inverseOnSurface
    val textLight = if (textDark == scheme.onSurface) scheme.inverseOnSurface else scheme.onSurface
    return if (isLightColor(backgroundColor, textDark, textLight)) textDark else textLight
}

/**
 * NotallyX's isLightColor, analysed and improved: NotallyX calls a ground light above a luminance of 0.5
 * (ColorUtils.calculateLuminance), which gives light text on a mid ground near 0.3 at under 2:1 (a pale note washed
 * over the night's glass). Here a ground is light when the dark text reads better on it than the light text,
 * measured by ColorUtils.calculateContrast, the WCAG 2 ratio.
 * Ported from https://github.com/PhilKes/NotallyX/blob/main/app/src/main/java/com/philkes/notallyx/presentation/UiExtensions.kt#isLightColor
 */
internal fun isLightColor(backgroundColor: Color, textDark: Color, textLight: Color): Boolean =
    contrastOf(textDark, backgroundColor) >= contrastOf(textLight, backgroundColor)

/** The WCAG 2 contrast of [text] on an opaque [backgroundColor], androidx core's ColorUtils.calculateContrast. */
internal fun contrastOf(text: Color, backgroundColor: Color): Double =
    ColorUtils.calculateContrast(text.toArgb(), backgroundColor.copy(alpha = 1f).toArgb())

private fun Color.luminanceOf(): Double = ColorUtils.calculateLuminance(toArgb())

/**
 * The ground a note's words sit on, as the card and the editor's zones paint it, the colour NotallyX hands to
 * getContrastFontColor (the note's own background). Glass off: the note's colour itself. Quiet glass on: the zone's
 * tint over the page's ground, then the note's colour washed over it at [NOTE_WASH] ([plain]: a note with no colour
 * keeps the clear zone). The halos of the page are left out; the contrast test checks the text over each of them too.
 */
internal fun noteGround(tint: Color, plain: Boolean, look: GlassLook?): Color {
    if (look == null) return tint.copy(alpha = 1f)
    val zone = look.zoneTint.compositeOver(look.ground)
    return if (plain) zone else tint.copy(alpha = NOTE_WASH).compositeOver(zone)
}

/**
 * A name that wraps between words and is never cut: its one word too long for the line shrinks, last, to the size
 * at which it fits, never under ReadableMinSize (the kit's rememberGroupLabelSize asked of one label), and only then
 * breaks. Frontr's folder rows draw the folder's name as a Text with no maxLines, so a long name takes the lines it
 * needs and the row grows with it (FolderBody's name); the shrinking of a single long word is the kit's ladder.
 * Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/accounts/FoldersScreen.kt#FoldersScreen
 * not ported: FoldersScreen, FoldersContent, FolderZone and the rest of FolderBody (the chevron, the count of
 * subreddits, the folder's accounts), NameDialog (Reddit folders, which Notes has none of).
 */
@Composable
internal fun WrappedName(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    textAlign: TextAlign? = null,
    lit: List<Pair<Int, Int>> = emptyList(),
    litStyle: SpanStyle = SpanStyle(),
) {
    BoxWithConstraints(modifier) {
        val size = rememberGroupLabelSize(listOf(text), style, maxWidth)
        // The line height follows the size, or a shrunk name keeps the gaps of the larger one between its lines.
        val lineHeight = if (style.lineHeight.isSp && style.fontSize.isSp && size.isSp) style.lineHeight * (size.value / style.fontSize.value) else style.lineHeight
        // A user's name takes the width, so its own direction decides its side.
        val width = if (style.textDirection == TextDirection.Content) Modifier.fillMaxWidth() else Modifier
        Text(AnnotatedString(text).highlight(lit, litStyle), modifier = width, style = style.copy(fontSize = size, lineHeight = lineHeight), color = color, textAlign = textAlign)
    }
}
