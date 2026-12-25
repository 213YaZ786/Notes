package com.yaz.notes.ui.notes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import com.yaz.notes.model.NoteType
import com.yaz.notes.model.TextSpan

/** The note's content, as undo and redo put it back, and the line the cursor was in, as NotallyX's ListState. */
internal data class NoteContent(
    val title: String,
    val body: String,
    val selection: TextRange,
    val spans: List<TextSpan>,
    val items: List<EditorItem>,
    val focusedItem: FocusedItem?,
    val type: NoteType,
)

/** Where typing went: the body, the title, or a list line by its index. A step that is not typing has none. */
internal const val FIELD_NONE = -3
internal const val FIELD_TITLE = -2
internal const val FIELD_BODY = -1

/** One step of the history: the content before and after, and the typing it came from, if any. */
internal class Change(
    val before: NoteContent,
    val after: NoteContent,
    val field: Int,
    val typing: TextUndoOperation?,
    private val put: (NoteContent) -> Unit,
) {
    fun redo() = put(after)
    fun undo() = put(before)

    /** This step and the typing of [next] as one: this one's start, its end. */
    fun joined(next: Change, typed: TextUndoOperation) = Change(before, next.after, field, typed, put)
}

/**
 * NotallyX's ChangeHistory, its flows as Compose state so the dock reads them.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/utils/changehistory/ChangeHistory.kt#ChangeHistory
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 * not ported: TAG (platform: no note text logged)
 */
internal class ChangeHistory(
    /** Maximum number of changes to keep in memory. Oldest entries are evicted when full. */
    private val maxSize: Int = 1000,
) {
    private val changeStack = ArrayList<Change>()
    var stackPointer by mutableIntStateOf(-1)
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    // The last change typing may still join: none after an undo, a redo or a reset.
    private var mergeable: Change? = null

    init {
        updateStackPointer(-1)
    }

    fun push(change: Change) {
        // Drop all redo entries after current pointer
        popRedos()
        // If full, evict the oldest entry and shift the pointer accordingly
        var newStackPointer = stackPointer
        if (changeStack.size >= maxSize) {
            if (changeStack.isNotEmpty()) {
                changeStack.removeAt(0)
                // Shift pointer left because we removed the head
                newStackPointer = (newStackPointer - 1).coerceAtLeast(-1)
            }
        }
        changeStack.add(change)
        updateStackPointer(newStackPointer + 1)
        mergeable = change
    }

    /**
     * A change made by the user: typing that goes on from the last change, in the same field, joins it in one step
     * (androidx's merge rule); anything else is a step of its own.
     */
    fun record(change: Change) {
        val top = mergeable
        val typed = change.typing
        val merged = if (top != null && typed != null && top === lookUp() && top.field == change.field) {
            top.typing?.merge(typed)
        } else {
            null
        }
        if (top == null || merged == null) {
            push(change)
        } else {
            val joined = top.joined(change, merged)
            changeStack[stackPointer] = joined
            mergeable = joined
        }
    }

    fun redo() {
        val newPointer = stackPointer + 1
        if (newPointer >= changeStack.size) {
            throw ChangeHistoryException("There is no Change to redo!")
        }
        updateStackPointer(newPointer)
        mergeable = null
        val makeListAction = changeStack[stackPointer]
        makeListAction.redo()
    }

    fun redoAll() {
        while (stackPointer < changeStack.lastIndex) {
            redo()
        }
    }

    fun undo() {
        if (stackPointer < 0) {
            throw ChangeHistoryException("There is no Change to undo!")
        }
        val makeListAction = changeStack[stackPointer]
        mergeable = null
        makeListAction.undo()
        updateStackPointer(stackPointer - 1)
    }

    fun undoAll() {
        while (stackPointer >= 0) {
            undo()
        }
    }

    fun reset() {
        changeStack.clear()
        mergeable = null
        updateStackPointer(-1)
    }

    internal fun lookUp(position: Int = 0): Change {
        if (stackPointer - position < 0) {
            throw ChangeHistoryException("ChangeHistory only has ${stackPointer + 1} changes!")
        }
        return changeStack[stackPointer - position]
    }

    private fun popRedos() {
        while (changeStack.size > stackPointer + 1) {
            changeStack.removeAt(stackPointer + 1)
        }
        updateStackPointer(stackPointer)
    }

    private fun updateStackPointer(value: Int) {
        stackPointer = value
        canUndo = value > -1
        canRedo = value >= -1 && value < changeStack.size - 1
    }

    inner class ChangeHistoryException(message: String) :
        IllegalStateException("$message\nstackPointer: $stackPointer\nchanges: ${changeStack.size}")
}

/**
 * The typing that turned [pre] into [post], null when the text is the same. The common start and end are set aside,
 * the end no further than the cursor, so a letter typed beside its twin is placed where it was typed. Without a
 * selection (the title, a list line) the cursor is taken to stand after what was written. One keystroke may join its
 * neighbours; more at once (a paste, a word) stays alone.
 */
internal fun typingOperation(
    pre: String,
    post: String,
    preSelection: TextRange? = null,
    postSelection: TextRange? = null,
): TextUndoOperation? {
    if (pre == post) return null
    val shortest = minOf(pre.length, post.length)
    var suffix = 0
    var prefix = 0
    if (postSelection != null) {
        val afterCursor = (post.length - postSelection.max).coerceIn(0, shortest)
        while (suffix < afterCursor && pre[pre.length - 1 - suffix] == post[post.length - 1 - suffix]) suffix++
        while (prefix < shortest - suffix && pre[prefix] == post[prefix]) prefix++
    } else {
        while (prefix < shortest && pre[prefix] == post[prefix]) prefix++
        while (suffix < shortest - prefix && pre[pre.length - 1 - suffix] == post[post.length - 1 - suffix]) suffix++
    }
    val preText = pre.substring(prefix, pre.length - suffix)
    val postText = post.substring(prefix, post.length - suffix)
    return TextUndoOperation(
        index = prefix,
        preText = preText,
        postText = postText,
        preSelection = preSelection ?: TextRange(prefix + preText.length),
        postSelection = postSelection ?: TextRange(prefix + postText.length),
        // androidx marks a cut or a paste as never merged; an InputTransformation is not told which edit that is.
        canMerge = preText.codePointCount(0, preText.length) <= 1 && postText.codePointCount(0, postText.length) <= 1,
    )
}

/**
 * One atomic change of a text.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/text/input/internal/undo/TextUndoOperation.kt#TextUndoOperation
 * (Apache-2.0, Copyright 2023 The Android Open Source Project)
 * not ported: Saver, save, restore (platform: retained, never saved)
 * not ported: undo, redo (platform: the whole note is put back)
 * not ported: TextFieldEditUndoBehavior (platform: canMerge says the same here)
 */
internal class TextUndoOperation(
    val index: Int,
    val preText: String,
    val postText: String,
    val preSelection: TextRange,
    val postSelection: TextRange,
    val timeInMillis: Long = System.currentTimeMillis(),
    val canMerge: Boolean = true,
) {

    /** What kind of edit this is, in the forward direction (pre to post). */
    val textEditType: TextEditType =
        when {
            preText.isEmpty() && postText.isEmpty() ->
                throw IllegalArgumentException("Either pre or post text must not be empty")
            preText.isEmpty() && postText.isNotEmpty() -> TextEditType.Insert
            preText.isNotEmpty() && postText.isEmpty() -> TextEditType.Delete
            else -> TextEditType.Replace
        }

    /** Only required while deciding whether to merge two deletion type undo operations. */
    val deletionType: TextDeleteType
        get() {
            if (textEditType != TextEditType.Delete) return TextDeleteType.NotByUser
            if (!postSelection.collapsed) return TextDeleteType.NotByUser
            if (preSelection.collapsed) {
                return if (preSelection.start > postSelection.start) {
                    TextDeleteType.Start
                } else {
                    TextDeleteType.End
                }
            } else if (preSelection.min == postSelection.start && preSelection.min == index) {
                return TextDeleteType.Inner
            }
            return TextDeleteType.NotByUser
        }
}

internal enum class TextEditType {
    Insert,
    Delete,
    Replace,
}

internal enum class TextDeleteType {
    Start,
    End,
    Inner,
    NotByUser,
}

// https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/text/UndoManager.kt#SNAPSHOTS_INTERVAL_MILLIS
private const val SNAPSHOTS_INTERVAL_MILLIS = 5000

/**
 * This operation merged with [next], or null: same type, touching, no line break, under the interval.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/text/input/TextUndoManager.kt#merge
 * (Apache-2.0, Copyright 2024 The Android Open Source Project)
 */
internal fun TextUndoOperation.merge(next: TextUndoOperation): TextUndoOperation? {
    if (!canMerge || !next.canMerge) return null
    // Do not merge if [other] came before this op, or if certain amount of time has passed
    // between these ops
    if (
        next.timeInMillis < timeInMillis ||
            next.timeInMillis - timeInMillis >= SNAPSHOTS_INTERVAL_MILLIS
    )
        return null
    // Do not merge undo history when one of the ops is a new line insertion
    if (isNewLineInsert || next.isNewLineInsert) return null
    // Only same type of ops can be merged together
    if (textEditType != next.textEditType) return null

    // only merge insertions if the chronologically next one continuous from the end of
    // this previous insertion
    if (textEditType == TextEditType.Insert && index + postText.length == next.index) {
        return TextUndoOperation(
            index = index,
            preText = "",
            postText = postText + next.postText,
            preSelection = this.preSelection,
            postSelection = next.postSelection,
            timeInMillis = timeInMillis,
        )
    } else if (textEditType == TextEditType.Delete) {
        // only merge consecutive deletions if both have the same directionality
        if (
            deletionType == next.deletionType &&
                (deletionType == TextDeleteType.Start || deletionType == TextDeleteType.End)
        ) {
            // This op deletes
            if (index == next.index + next.preText.length) {
                return TextUndoOperation(
                    index = next.index,
                    preText = next.preText + preText,
                    postText = "",
                    preSelection = preSelection,
                    postSelection = next.postSelection,
                    timeInMillis = timeInMillis,
                )
            } else if (index == next.index) {
                return TextUndoOperation(
                    index = index,
                    preText = preText + next.preText,
                    postText = "",
                    preSelection = preSelection,
                    postSelection = next.postSelection,
                    timeInMillis = timeInMillis,
                )
            }
        }
    }
    return null
}

private val TextUndoOperation.isNewLineInsert
    get() = this.postText == "\n" || this.postText == "\r\n"
