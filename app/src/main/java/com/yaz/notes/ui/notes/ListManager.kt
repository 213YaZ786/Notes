package com.yaz.notes.ui.notes

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yaz.notes.backup.extractListItems
import com.yaz.notes.backup.findListSyntaxRegex
import com.yaz.notes.model.ListItem

/** A line of the list on the page: the note's own line with an [id] that stays its own wherever the line goes. */
internal data class EditorItem(
    val id: Int,
    val body: String,
    val checked: Boolean = false,
    val indent: Int = 0,
) {
    val isChild: Boolean get() = indent > 0
}

/** The line written in and where its cursor stands: NotallyX's focusedItemPos and cursorPos. */
internal data class FocusedItem(val id: Int, val cursorPos: Int)

/**
 * NotallyX's ListManager: every change of the list's lines, each a step of the note's one history. The lines stay in
 * their stored order, as NotallyX's order field keeps them; [shown] is that order with the ticked lines last. A line's
 * children are the hung lines that follow it.
 * https://github.com/PhilKes/NotallyX (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 */
internal class ListManager(
    private val getState: () -> NoteContent,
    private val setState: (NoteContent) -> Unit,
    private val changeHistory: ChangeHistory,
) {
    private val listItems = mutableStateListOf<EditorItem>()
    private var nextItemId: Int = 0

    /** The lines as the note keeps them. */
    val items: List<ListItem> by derivedStateOf { cloneList().map { ListItem(it.body, it.checked, it.indent) } }

    /** The setting "Ticked lines last", NotallyX's autoSortByCheckedEnabled. */
    var autoSortByCheckedEnabled by mutableStateOf(true)

    /** The lines shown above "Add a line", then the ticked ones shown under it when they go last. */
    val shown: Pair<List<EditorItem>, List<EditorItem>> by derivedStateOf { splitByChecked() }

    /** The line to be written in next, until its row has taken the focus. */
    var focusRequest by mutableStateOf<FocusedItem?>(null)

    /** The line being written in, null when the cursor is elsewhere. */
    var focusedItem: FocusedItem? = null

    private var drag by mutableStateOf<Drag?>(null)

    /** A line on the move: what it carries, the lines that stay under "Add a line", its parent and the list before. */
    private class Drag(
        val id: Int,
        val children: Set<Int>,
        val checkedItems: Set<Int>,
        val parentBefore: Int?,
        val stateBefore: NoteContent,
    )

    /** The lines of a note read from the disk, each given its id. */
    fun init(list: List<ListItem>) {
        drag = null
        focusRequest = null
        focusedItem = null
        listItems.clear()
        listItems.addAll(list.map { EditorItem(nextItemId++, it.body, it.checked, it.indent) })
    }

    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListItemCollectionExtensions.kt#L80-L87
    fun cloneList(): List<EditorItem> = listItems.toList()

    /** Undo's and redo's way back, the cursor put back in its line. */
    fun submitList(state: List<EditorItem>, focused: FocusedItem?) {
        drag = null
        if (cloneList() != state) {
            listItems.clear()
            listItems.addAll(state)
        }
        focusedItem = focused
        focusRequest = focused
    }

    fun getPosition(id: Int): Int = listItems.indexOfFirst { it.id == id }

    fun getItem(position: Int): EditorItem = listItems[position]

    // One change as one step of the history, the cursor sent to the line returned.
    private fun batchChange(block: () -> FocusedItem?) {
        finishMove()
        val stateBefore = getState()
        val focused = block()
        // The first line never hangs.
        listItems.firstOrNull()?.let { if (it.isChild) listItems[0] = it.copy(indent = 0) }
        if (focused != null) {
            focusedItem = focused
            focusRequest = focused
        }
        val stateAfter = getState()
        if (stateAfter.items != stateBefore.items) {
            changeHistory.record(Change(stateBefore, stateAfter, FIELD_NONE, null, setState))
        }
    }

    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListManager.kt#defaultNewItem
    private fun defaultNewItem(position: Int, body: String = "") =
        EditorItem(
            nextItemId++,
            body,
            false,
            if (
                shown.first.isNotEmpty() &&
                ((position < listItems.size && listItems[position].isChild) ||
                    (position > 0 && listItems[position - 1].isChild))
            ) 1 else 0,
        )

    /**
     * A new line at [position], after the last line not ticked when none is asked, with the cursor in it. [body] is
     * what the line above gives it when Next is pressed inside its words; [bodyAbove] is what stays there.
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListManager.kt#add
     */
    fun add(
        position: Int = shown.first.lastOrNull()?.let { getPosition(it.id) + 1 } ?: listItems.size,
        body: String = "",
        bodyAbove: String? = null,
    ) = batchChange {
        val item = defaultNewItem(position, body)
        if (bodyAbove != null) listItems[position - 1] = listItems[position - 1].copy(body = bodyAbove)
        listItems.add(position, item)
        updateParentChecked(position)
        FocusedItem(item.id, 0)
    }

    /**
     * The line at [position] goes. With [force], its cross, what hangs under it goes with it. Without, Backspace in an
     * empty line: the first line shown stays, what hung under it hangs under the line above, whose end takes the
     * cursor (theirs deletes those lines with it).
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListManager.kt#delete
     * @return false when nothing was deleted
     */
    fun delete(position: Int = listItems.lastIndex, force: Boolean = true): Boolean {
        if (position.isValidPosition()) return false
        val item = getItem(position)
        val above = shown.first.takeWhile { it.id != item.id }
        if (!force && (item.checked || above.isEmpty())) return false
        batchChange {
            val parent = findParentPosition(position)?.let { getItem(it).id }
            val children = if (isParent(position)) listItems.findChildrenPositions(position).map { listItems[it] } else emptyList()
            repeat(1 + children.size) { listItems.removeAt(position) }
            if (force) {
                parent?.let { updateParentChecked(getPosition(it)) }
                null
            } else {
                val insertPos = getPosition(above.last().id) + 1
                listItems.addAll(insertPos, children)
                updateParentChecked(insertPos - 1)
                moveFocusToNext(above)
            }
        }
        return true
    }

    // The nearest line above that can be written in.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListManager.kt#moveFocusToNext
    private fun moveFocusToNext(above: List<EditorItem>): FocusedItem? =
        above.lastOrNull { !it.checked }?.let { FocusedItem(it.id, it.body.length) }

    /**
     * The words of a line typed. A line end typed splits the line in two, several lines pasted make several lines.
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListManager.kt#changeText
     * not ported: endSearch (platform: Find reads the changed note again)
     */
    fun changeText(position: Int, value: String, cursorPos: Int = value.length) {
        if (position.isValidPosition()) return
        val item = getItem(position)
        val typing = typingOperation(item.body, value) ?: return
        val start = typing.index
        val end = start + typing.postText.length
        if (checkListPasted(position, value, start, typing.postText.length)) return
        if (typing.postText.contains('\n')) {
            add(position + 1, value.substring(end), bodyAbove = value.substring(0, start))
            return
        }
        finishMove()
        val stateBefore = getState()
        focusedItem = FocusedItem(item.id, cursorPos)
        listItems[position] = item.copy(body = value)
        changeHistory.record(Change(stateBefore, getState(), position, typing, setState))
    }

    /**
     * What was pasted, several lines of it: its first line joins the words before the cursor, the others follow, and
     * the words after the cursor end the last one (theirs loses them).
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/adapter/ListItemVH.kt#checkListPasted
     */
    private fun checkListPasted(position: Int, text: String, start: Int, count: Int): Boolean {
        val changedText = text.substring(start, start + count)
        val containsLines = changedText.isNotBlank() && changedText.contains("\n")
        if (!containsLines) return false
        val listSyntaxRegex = changedText.findListSyntaxRegex(checkContains = true, plainNewLineAllowed = true) ?: return false
        val pasted = changedText.extractListItems(listSyntaxRegex)
        if (pasted.isEmpty()) return false
        batchChange {
            val item = getItem(position)
            val textBefore = text.substring(0, start)
            val textAfter = text.substring(start + count)
            val itemHadTextBefore = (textBefore + textAfter).isNotBlank()
            val lines = pasted.mapIndexed { index, it ->
                if (index == 0) {
                    item.copy(body = textBefore + it.body, checked = if (itemHadTextBefore) item.checked else it.checked)
                } else {
                    EditorItem(nextItemId++, it.body, it.checked, it.indent)
                }
            }.toMutableList()
            val last = lines.last()
            lines[lines.lastIndex] = last.copy(body = last.body + textAfter)
            listItems.removeAt(position)
            listItems.addAll(position, lines)
            for (parent in position + lines.lastIndex downTo position) updateParentChecked(parent)
            if (getItem(getPosition(last.id)).checked) null else FocusedItem(last.id, last.body.length)
        }
        return true
    }

    /**
     * A box ticked or not. A line ticks and unticks what hangs under it; one that hangs unticks its parent, and ticks
     * it when it was the last.
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListManager.kt#changeChecked
     */
    fun changeChecked(position: Int, checked: Boolean) {
        if (position.isValidPosition() || getItem(position).checked == checked) return
        batchChange {
            if (isParent(position)) changeCheckedParent(position, checked) else changeCheckedChild(position, checked)
            null
        }
    }

    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListManager.kt#changeCheckedParent
    private fun changeCheckedParent(parent: Int, checked: Boolean) {
        for (position in listOf(parent) + listItems.findChildrenPositions(parent)) {
            listItems[position] = listItems[position].copy(checked = checked)
        }
    }

    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListManager.kt#changeCheckedChild
    private fun changeCheckedChild(position: Int, checked: Boolean) {
        listItems[position] = listItems[position].copy(checked = checked)
        updateParentChecked(position)
    }

    /**
     * Every line ticked, or none.
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListManager.kt#changeCheckedForAll
     */
    fun changeCheckedForAll(checked: Boolean) = batchChange {
        val itemsUpdated = cloneList().map { it.copy(checked = checked) }
        listItems.clear()
        listItems.addAll(itemsUpdated)
        null
    }

    /**
     * The line at [position] hung under the one shown above it, with what hangs under it, or brought back: the hung
     * lines that follow it are then its own. The first line shown and a ticked one stay as they are.
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListManager.kt#changeIsChild
     */
    fun changeIsChild(position: Int, isChild: Boolean) {
        if (position.isValidPosition()) return
        val item = getItem(position)
        if (item.isChild == isChild || !canSwipe(item.id)) return
        val above = shown.first.takeWhile { it.id != item.id }.last()
        batchChange {
            val nearestParent = findParentPosition(position)?.let { getItem(it).id }
            if (isChild) {
                val children = listItems.findChildrenPositions(position).map { listItems[it] }
                repeat(1 + children.size) { listItems.removeAt(position) }
                listItems.addAll(getPosition(above.id) + 1, listOf(item.copy(indent = 1)) + children)
            } else {
                listItems[position] = item.copy(indent = 0)
            }
            updateParentChecked(getPosition(item.id))
            nearestParent?.let { updateParentChecked(getPosition(it)) }
            null
        }
    }

    /** Any line shown but the first and the ticked ones, as NotallyX's bind tells updateSwipe. */
    fun canSwipe(id: Int): Boolean =
        shown.first.firstOrNull()?.id != id && shown.first.any { it.id == id && !it.checked }

    /**
     * The ticked lines go. One not ticked that hung under a ticked line no longer hangs.
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListManager.kt#deleteCheckedItems
     */
    fun deleteCheckedItems() = batchChange {
        val itemsUpdated = cloneList().toMutableList()
        listItems.indices.filter { isParent(it) && listItems[it].checked }.forEach { parentPos ->
            listItems.findChildrenPositions(parentPos).forEach { itemsUpdated[it] = itemsUpdated[it].copy(indent = 0) }
        }
        itemsUpdated.removeAll { it.checked }
        listItems.clear()
        listItems.addAll(itemsUpdated)
        null
    }

    /**
     * A line is taken by its handle: what hangs under it leaves the page until it is put down, as theirs fades out.
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListItemDragCallback.kt#onDragStart
     */
    fun onDragStart(id: Int) {
        finishMove()
        val position = getPosition(id)
        if (position.isValidPosition()) return
        val children = if (isParent(position)) listItems.findChildrenPositions(position).map { listItems[it].id } else emptyList()
        drag = Drag(
            id = id,
            children = children.toSet(),
            checkedItems = shown.second.map { it.id }.toSet(),
            parentBefore = findParentPosition(position)?.let { listItems[it].id },
            stateBefore = getState(),
        )
    }

    /** The places the line on the move can take: those above "Add a line". */
    fun canMove(position: Int): Boolean = drag != null && position in shown.first.indices

    /**
     * The line on the move takes the place [positionTo] among those shown, with what hangs under it.
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListManager.kt#move
     */
    fun move(positionTo: Int) {
        val moving = drag ?: return
        val movedItem = listItems.filter { it.id == moving.id || it.id in moving.children }
        val list = listItems.filter { it.id != moving.id && it.id !in moving.children }.toMutableList()
        val others = shown.first.filter { it.id != moving.id }
        val insertIdx = if (positionTo > 0 && others.isNotEmpty()) {
            list.indexOfFirst { it.id == others[(positionTo - 1).coerceAtMost(others.lastIndex)].id } + 1
        } else {
            list.indexOfFirst { it.id == others.firstOrNull()?.id }.coerceAtLeast(0)
        }
        list.addAll(insertIdx, movedItem)
        for (index in list.indices) if (listItems[index] != list[index]) listItems[index] = list[index]
    }

    /**
     * The line is put down: above a line that hangs it hangs too, first it never does, and the parents it left and
     * found are ticked or not by their lines. The whole movement is one step of the history.
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListManager.kt#finishMove
     */
    fun finishMove() {
        val moving = drag ?: return
        val position = getPosition(moving.id)
        val positionTo = shown.first.indexOfFirst { it.id == moving.id }
        val itemBelow = listItems.getOrNull(position + 1 + moving.children.size)
        drag = null
        // Put down where it was, nothing changed.
        if (position.isValidPosition() || cloneList() == moving.stateBefore.items) return
        val item = listItems[position]
        val forceIsChild = itemBelow?.isChild == true && !item.isChild
        if (positionTo == 0) {
            listItems[position] = item.copy(indent = 0)
        } else if (forceIsChild) {
            listItems[position] = item.copy(indent = 1)
        }
        updateParentChecked(position)
        moving.parentBefore?.let { updateParentChecked(getPosition(it)) }
        changeHistory.record(Change(moving.stateBefore, getState(), FIELD_NONE, null, setState))
    }

    /** The place one step [up] or down for TalkBack, a whole neighbour with what hangs under it; null at the end. */
    fun getPositionTo(id: Int, up: Boolean): Int? {
        val items = shown.first
        val positionFrom = items.indexOfFirst { it.id == id }
        if (positionFrom < 0) return null
        val item = items[positionFrom]
        val itemBelow = positionFrom + 1 + if (item.isChild) 0 else items.findChildrenPositions(positionFrom).size
        return when {
            up && positionFrom == 0 -> null
            up && item.isChild -> positionFrom - 1
            up -> (positionFrom - 1 downTo 0).firstOrNull { !items[it].isChild } ?: 0
            itemBelow > items.lastIndex -> null
            item.isChild -> positionFrom + 1
            else -> positionFrom + 1 + items.findChildrenPositions(itemBelow).size
        }
    }

    /**
     * The same movement without the finger.
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListItemDragCallback.kt#onDragEnd
     */
    fun onDragEnd(id: Int, positionTo: Int) {
        onDragStart(id)
        move(positionTo)
        finishMove()
    }

    // The parent of the line at [position], or that line itself, ticked when all its lines are, not when one is not.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListManager.kt#updateParentChecked
    private fun updateParentChecked(position: Int) {
        if (position.isValidPosition()) return
        val parentPos = if (isParent(position)) position else findParentPosition(position) ?: return
        val children = listItems.findChildrenPositions(parentPos)
        if (children.isEmpty()) return
        val checked = children.all { listItems[it].checked }
        if (listItems[parentPos].checked != checked) listItems[parentPos] = listItems[parentPos].copy(checked = checked)
    }

    private fun isParent(position: Int): Boolean = position == 0 || !listItems[position].isChild

    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListItemCollectionExtensions.kt#L239-L246
    private fun findParentPosition(childPosition: Int): Int? {
        if (isParent(childPosition)) return null
        for (position in childPosition - 1 downTo 0) {
            if (isParent(position)) {
                return position
            }
        }
        return null
    }

    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListItemCollectionExtensions.kt#L227-L237
    private fun List<EditorItem>.findChildrenPositions(parentPosition: Int): List<Int> {
        val childrenPositions = mutableListOf<Int>()
        for (position in parentPosition + 1 until this.size) {
            if (this[position].isChild) {
                childrenPositions.add(position)
            } else {
                break
            }
        }
        return childrenPositions
    }

    // The lines apart: a line goes last with what hangs under it once all of them are ticked. While one is on the move
    // none changes side.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListItemCollectionExtensions.kt#L145-L147
    private fun splitByChecked(): Pair<List<EditorItem>, List<EditorItem>> {
        val items = cloneList()
        val moving = drag
        if (moving != null) {
            return items.filter { it.id !in moving.children }.partition { it.id !in moving.checkedItems }
        }
        if (!autoSortByCheckedEnabled) return Pair(items, emptyList())
        val unchecked = mutableListOf<EditorItem>()
        val checked = mutableListOf<EditorItem>()
        var parentPos = 0
        while (parentPos < items.size) {
            val next = parentPos + 1 + items.findChildrenPositions(parentPos).size
            val group = items.subList(parentPos, next)
            if (group.areAllChecked()) checked.addAll(group) else unchecked.addAll(group)
            parentPos = next
        }
        return Pair(unchecked, checked)
    }

    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListItemCollectionExtensions.kt#L215-L217
    private fun List<EditorItem>.areAllChecked(): Boolean = none { !it.checked }

    // True when there is no such line, as theirs.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListManager.kt#isValidPosition
    private fun Int.isValidPosition(): Boolean = this < 0 || this > listItems.lastIndex
}
