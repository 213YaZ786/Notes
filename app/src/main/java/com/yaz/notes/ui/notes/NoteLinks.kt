package com.yaz.notes.ui.notes

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Patterns
import android.widget.Toast
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.yaz.notes.R
import com.yaz.notes.model.NoteStyle
import com.yaz.notes.model.TextSpan
import com.yaz.notes.model.TextSpans
import com.yaz.notes.ui.component.DropdownMenuGroup
import com.yaz.notes.ui.component.DropdownMenuItem
import com.yaz.notes.ui.component.GlassMenu

/**
 * The address the words of a link are, or null. Words are an address when Android's own patterns (WEB_URL,
 * EMAIL_ADDRESS, PHONE) match them whole; without a scheme they take https, mailto or tel, as LinkifyCompat's makeUrl
 * adds its first prefix. Only http, https, mailto and tel are ever given back, so nothing else is opened.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/core/core/src/main/java/androidx/core/text/util/LinkifyCompat.java#makeUrl
 * (Apache-2.0, The Android Open Source Project)
 * not ported: addLinks, gatherLinks, applyLink, pruneOverlaps (platform: no spans added here)
 * not ported: addLinkMovementMethod, shouldAddLinksFallbackToFramework (platform: a Compose field)
 * not ported: gatherMapLinks, findAddress (platform: no street addresses)
 */
internal fun makeUrl(words: String): Uri? {
    val url = words.trim()
    val prefixes = listOf("https://", "http://", "mailto:", "tel:")
    val prefix = prefixes.firstOrNull { url.regionMatches(0, it, 0, it.length, ignoreCase = true) }
    val rest = url.substring(prefix?.length ?: 0)
    val matcher = when (prefix) {
        "mailto:" -> Patterns.EMAIL_ADDRESS.takeIf { it.matcher(rest).matches() }
        "tel:" -> Patterns.PHONE.takeIf { it.matcher(rest).matches() }
        else -> listOf(Patterns.EMAIL_ADDRESS, Patterns.WEB_URL, Patterns.PHONE)
            .firstOrNull { it.matcher(url).matches() }
    } ?: return null
    // A web address written with another scheme (ftp, rtsp) keeps it, and is refused below.
    val hasPrefix = prefix != null || (matcher == Patterns.WEB_URL && "://" in url)
    val made = when {
        hasPrefix -> url
        matcher == Patterns.EMAIL_ADDRESS -> "mailto:$url"
        matcher == Patterns.PHONE -> "tel:$url"
        else -> "https://$url"
    }
    return Uri.parse(made).normalizeScheme().takeIf { it.scheme in listOf("http", "https", "mailto", "tel") }
}

/**
 * NotallyX's openLink: the address handed to Android's own app for it, a page shown, a mail begun, a number only
 * dialled; when none can, it is said.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/note/EditNoteActivity.kt#openLink
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 * not ported: wrapWithChooser (platform: the phone's default app)
 * not ported: navigateToNote, isNoteUrl (platform: no links between notes)
 */
internal fun openLink(context: Context, uri: Uri) {
    val action = when (uri.scheme) {
        "mailto" -> Intent.ACTION_SENDTO
        "tel" -> Intent.ACTION_DIAL
        else -> Intent.ACTION_VIEW
    }
    val intent = Intent(action, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (exception: ActivityNotFoundException) {
        Toast.makeText(context, R.string.link_no_app, Toast.LENGTH_SHORT).show()
    }
}

// https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/utils/AndroidExtensions.kt#copyToClipBoard
private fun copyToClipBoard(context: Context, text: CharSequence) {
    context.getSystemService(ClipboardManager::class.java)?.let {
        val clip = ClipData.newPlainText("label", text)
        it.setPrimaryClip(clip)
    }
}

/**
 * The linked run of characters under the finger in the body's layout, or null: NotallyX's findLinkSpanUnderTouch, on
 * the line touched and within its bounds. A span that ends at the offset is touched too, as getSpans at one point.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/utils/LinkMovementMethod.kt#findLinkSpanUnderTouch
 */
internal fun findLinkSpanUnderTouch(layout: TextLayoutResult, spans: List<TextSpan>, at: Offset): IntRange? {
    val touchX = at.x
    val touchY = at.y
    val touchedLine = layout.getLineForVerticalPosition(touchY)
    val touchOffset = layout.getOffsetForPosition(Offset(touchX, touchY))
    val touchedLineBounds = Rect(
        left = layout.getLineLeft(touchedLine),
        top = layout.getLineTop(touchedLine),
        right = layout.getLineRight(touchedLine),
        bottom = layout.getLineBottom(touchedLine),
    )
    if (!touchedLineBounds.contains(Offset(touchX, touchY))) return null
    val masks = TextSpans.explode(spans, layout.layoutInput.text.length)
    val urlSpan = listOf(touchOffset, touchOffset - 1)
        .firstOrNull { it in masks.indices && masks[it] and NoteStyle.LINK.bit != 0 } ?: return null
    var spanStart = urlSpan
    while (spanStart > 0 && masks[spanStart - 1] and NoteStyle.LINK.bit != 0) spanStart--
    var spanEnd = urlSpan + 1
    while (spanEnd < masks.size && masks[spanEnd] and NoteStyle.LINK.bit != 0) spanEnd++
    return spanStart until spanEnd
}

/**
 * NotallyX's onTouchEvent: the finger down on a link and up on the same one is a click; moved away or held, it is not.
 * Watched before the field, which is told only of a click on a link (the up consumed), so every other tap still moves
 * the cursor and a long press still selects.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/utils/LinkMovementMethod.kt#onTouchEvent
 * not ported: highlightUrl, removeUrlHighlightColor, cleanupOnTouchUp (platform: nothing is drawn while pressed)
 */
internal suspend fun PointerInputScope.onTouchEvent(
    findLinkSpanUnderTouch: (Offset) -> IntRange?,
    dispatchUrlClick: (IntRange, Offset) -> Unit,
) {
    awaitEachGesture {
        val event = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val clickableSpanUnderTouchOnActionDown = findLinkSpanUnderTouch(event.position) ?: return@awaitEachGesture
        withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val touch = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == event.id }
                if (touch == null || (touch.position - event.position).getDistance() > viewConfiguration.touchSlop) break
                if (!touch.pressed) {
                    val linkSpanUnderTouch = findLinkSpanUnderTouch(touch.position)
                    if (linkSpanUnderTouch == clickableSpanUnderTouchOnActionDown) {
                        touch.consume()
                        dispatchUrlClick(clickableSpanUnderTouchOnActionDown, touch.position)
                    }
                    break
                }
            }
        }
    }
}

/**
 * NotallyX's choices on a link, titled by its address: Open (for an address Android may be handed), Copy, Remove link.
 * In the kit's menu, anchored where the finger was.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/note/EditNoteActivity.kt#setupMovementMethod
 * not ported: open_note, change_note, isNoteUrl (platform: no links between notes)
 * not ported: edit, editLink (platform: the words are the link)
 */
@Composable
internal fun setupMovementMethod(span: String, expanded: Boolean, onDismiss: () -> Unit, removeLink: () -> Unit) {
    val context = LocalContext.current
    val url = makeUrl(span)
    GlassMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuGroup(0, 1) {
            Text(
                text = span,
                style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Content),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            )
            if (url != null) {
                DropdownMenuItem(text = stringResource(R.string.link_open), onClick = {
                    onDismiss()
                    openLink(context, url)
                })
            }
            DropdownMenuItem(text = stringResource(R.string.link_copy), onClick = {
                onDismiss()
                copyToClipBoard(context, span)
            })
            DropdownMenuItem(text = stringResource(R.string.link_remove), onClick = {
                onDismiss()
                removeLink()
            })
        }
    }
}
