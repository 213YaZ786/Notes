package com.yaz.notes.ui

import android.content.Context
import android.widget.Toast
import com.yaz.notes.R
import com.yaz.notes.diagnostics.Diagnostics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A write the user asked for, on the caller's scope: a full disk or a database that refuses is logged and said, and
 * never closes the app. The UI layer handles what a suspend call of the data layer throws, with try/catch.
 * https://developer.android.com/topic/architecture/data-layer#expose-errors
 * not ported: alities (platform: a word of the guide's page, no code)
 */
internal fun CoroutineScope.userWrite(context: Context, write: suspend () -> Unit) {
    val application = context.applicationContext
    launch {
        try {
            write()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            Diagnostics.log.error("notes", "a write the user asked for", e)
            withContext(Dispatchers.Main) { Toast.makeText(application, R.string.note_not_saved, Toast.LENGTH_SHORT).show() }
        }
    }
}
