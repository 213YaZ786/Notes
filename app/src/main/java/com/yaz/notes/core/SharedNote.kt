package com.yaz.notes.core

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.yaz.notes.R
import com.yaz.notes.core.security.MediaCheck
import com.yaz.notes.model.NoteRules

/** The most pictures one share brings in. */
internal const val MAX_SHARED_PICTURES = 30

/** The longest title a share gives. */
internal const val MAX_SHARED_TITLE = 200

/**
 * NotallyX's SharedNote: what another app shared, read and checked, nothing written yet. [images] are other apps'
 * content Uris whose first bytes are a picture's.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/model/ModelExtensions.kt#SharedNote
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 * not ported: files, FileAttachment (platform: pictures and text only)
 */
data class SharedNote(
    val title: String,
    val text: String,
    val images: List<Uri>,
) {
    val isEmpty: Boolean get() = title.isBlank() && text.isBlank() && images.isEmpty()
}

/**
 * NotallyX's generateBaseNote, the share read as hostile: an extra of the wrong type or of a class unknown here is
 * nothing, a stream is another app's content alone, the text and the pictures are bounded and a picture's type is
 * read in its bytes; what is left out is said. Reads streams: off the main thread.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/model/ModelExtensions.kt#generateBaseNote
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 * not ported: getFileName, data, cant_load_file (platform: no VIEW taken)
 * not ported: files, FileAttachment, getMimeType, isImageMimeType (platform: pictures and text only)
 */
internal fun Intent.generateBaseNote(context: Context): SharedNote {
    // Reading an extra unparcels what the sender wrote: whatever it throws, the extra is nothing.
    val title = runCatching { getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString() }.getOrNull().orEmpty()
    val intentFiles: List<Uri> =
        runCatching {
            IntentCompat.getParcelableArrayListExtra(this, Intent.EXTRA_STREAM, Uri::class.java)
                ?.let { list -> (list as List<*>).filterIsInstance<Uri>() }
        }.getOrNull()
            ?: listOfNotNull(
                runCatching { IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java) }.getOrNull(),
            )
    val textType = type?.startsWith("text/") == true
    var refused = false
    var text = runCatching { getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() }.getOrNull()
    if (text == null && textType) {
        intentFiles.firstOrNull()?.let { uri ->
            text = if (context.belongsToAnotherApplication(uri)) context.readText(uri) else null
            if (text == null) refused = true
        }
    }
    val body = text.orEmpty()
    if (body.length > NoteRules.MAX_BODY_CHAR_LENGTH) {
        context.showToast(context.getString(R.string.share_too_long))
    }
    val streams = if (textType) emptyList() else intentFiles
    val images = streams.take(MAX_SHARED_PICTURES).filter { uri ->
        val picture = context.belongsToAnotherApplication(uri) && MediaCheck.kind(context, uri) == MediaCheck.Kind.IMAGE
        if (!picture) refused = true
        picture
    }
    if (streams.size > MAX_SHARED_PICTURES) {
        context.showToast(context.getString(R.string.share_too_many_pictures, MAX_SHARED_PICTURES))
    }
    if (refused) context.showToast(context.getString(R.string.attachment_failed))
    val note = SharedNote(
        title = title.map { if (it == '\n' || it == '\t') ' ' else it }.joinToString("").printable()
            .trim().take(MAX_SHARED_TITLE).wholeCharacters(),
        text = body.take(NoteRules.MAX_BODY_CHAR_LENGTH).wholeCharacters().printable(),
        images = images,
    )
    if (note.isEmpty && !refused) context.showToast(context.getString(R.string.share_nothing))
    return note
}

/**
 * NotallyX's showToast, what a share left out said with it.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/UiExtensions.kt#L1012-L1015
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 */
internal fun Context.showToast(message: CharSequence) =
    ContextCompat.getMainExecutor(this).execute {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

/**
 * Android's belongsToCurrentApplication, asked the other way: content only, its provider resolved and not of our own
 * package. The authority's "user@" is left out, as the platform leaves it out; a provider not found is refused.
 * https://developer.android.com/privacy-and-security/risks/content-resolver
 */
internal fun Context.belongsToAnotherApplication(uri: Uri): Boolean {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT) return false
    val authority: String = uri.authority?.substringAfterLast('@') ?: return false
    val info = packageManager.resolveContentProvider(authority, 0) ?: return false
    return packageName != info.packageName
}

// NotallyX's reading of the stream in generateBaseNote, bounded: at most MAX_BODY_CHAR_LENGTH characters and one
// more, which tells that there is more. Bytes that are not UTF-8 read as the replacement character. Null when the
// stream cannot be read.
// https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/model/ModelExtensions.kt#generateBaseNote
private fun Context.readText(uri: Uri): String? = runCatching {
    contentResolver.openInputStream(uri)?.use { inputStream ->
        val reader = inputStream.bufferedReader()
        val text = StringBuilder()
        val buffer = CharArray(8 * 1024)
        while (text.length <= NoteRules.MAX_BODY_CHAR_LENGTH) {
            val n = reader.read(buffer, 0, minOf(buffer.size, NoteRules.MAX_BODY_CHAR_LENGTH + 1 - text.length))
            if (n < 0) break
            text.append(buffer, 0, n)
        }
        text.toString()
    }
}.getOrNull()

// NotallyX takes the text as it is; control characters other than a new line and a tab are left out of a stranger's.
// https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/model/ModelExtensions.kt#generateBaseNote
internal fun String.printable(): String = filter { it == '\n' || it == '\t' || !it.isISOControl() }

// A cut never leaves one half of a character.
// https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/model/ModelExtensions.kt#generateBaseNote
internal fun String.wholeCharacters(): String = if (lastOrNull()?.isHighSurrogate() == true) dropLast(1) else this
