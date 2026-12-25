package com.yaz.notes.ui.notes

import androidx.compose.ui.text.TextRange
import com.yaz.notes.model.ListItem
import com.yaz.notes.model.NoteType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The checklist's rules, each with its undo and redo, as NotallyX's own tests of its ListManager: a list, one change,
 * the lines read back. A line is written `[x] words`, two spaces before it when it hangs.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListManager.kt#changeChecked
 * not ported: changeChecked (in app/src/main/java/com/yaz/notes/ui/notes/ListManager.kt#changeChecked)
 */
class ListManagerTest {
    private val changeHistory = ChangeHistory()
    private var listManager: ListManager

    init {
        listManager = ListManager(::getState, { listManager.submitList(it.items, it.focusedItem) }, changeHistory)
    }

    private fun getState() =
        NoteContent("", "", TextRange.Zero, emptyList(), listManager.cloneList(), listManager.focusedItem, NoteType.LIST)

    private fun open(vararg lines: String) {
        listManager.init(
            lines.map {
                val text = it.trimStart()
                ListItem(text.substring(4), text.startsWith("[x]"), if (it.startsWith("  ")) 1 else 0)
            },
        )
        changeHistory.reset()
    }

    private fun written(items: List<EditorItem>) =
        items.map { (if (it.isChild) "  " else "") + (if (it.checked) "[x] " else "[ ] ") + it.body }

    private fun assertOrder(vararg lines: String) = assertEquals(lines.toList(), written(listManager.cloneList()))

    private fun id(position: Int) = listManager.getItem(position).id

    /** One step of the history: undone it gives [before], done again what it gave. */
    private fun assertOneStep(vararg before: String) {
        val after = written(listManager.cloneList())
        changeHistory.undo()
        assertOrder(*before)
        assertFalse(changeHistory.canUndo)
        changeHistory.redo()
        assertEquals(after, written(listManager.cloneList()))
    }

    // Next, Backspace, paste.

    @Test
    fun `Next inside a line splits it and the cursor starts the new one`() {
        open("[ ] Olive oil", "[ ] Honey")
        listManager.add(1, " oil", bodyAbove = "Olive")
        assertOrder("[ ] Olive", "[ ]  oil", "[ ] Honey")
        assertEquals(FocusedItem(id(1), 0), listManager.focusRequest)
        assertOneStep("[ ] Olive oil", "[ ] Honey")
    }

    @Test
    fun `a line end typed splits the line too`() {
        open("[ ] Olive oil")
        listManager.changeText(0, "Olive\n oil", 6)
        assertOrder("[ ] Olive", "[ ]  oil")
        assertOneStep("[ ] Olive oil")
    }

    @Test
    fun `Next under a hung line hangs, and Add a line goes under those to do`() {
        open("[ ] Market", "  [ ] Honey", "[x] Dates")
        listManager.add(2)
        assertOrder("[ ] Market", "  [ ] Honey", "  [ ] ", "[x] Dates")
        open("[ ] Market", "[x] Dates")
        listManager.add()
        assertOrder("[ ] Market", "[ ] ", "[x] Dates")
        open()
        listManager.add()
        assertOrder("[ ] ")
    }

    @Test
    fun `Backspace in an empty line removes it and the cursor ends the one above`() {
        open("[ ] Market", "[ ] ", "  [ ] Honey")
        assertTrue(listManager.delete(1, force = false))
        assertOrder("[ ] Market", "  [ ] Honey")
        assertEquals(FocusedItem(id(0), 6), listManager.focusRequest)
        assertOneStep("[ ] Market", "[ ] ", "  [ ] Honey")
        open("[ ] ", "[ ] Honey")
        assertFalse(listManager.delete(0, force = false))
        assertOrder("[ ] ", "[ ] Honey")
    }

    @Test
    fun `the cross removes a line with what hangs under it`() {
        open("[ ] Market", "  [ ] Honey", "[ ] Post")
        listManager.delete(0)
        assertOrder("[ ] Post")
        assertOneStep("[ ] Market", "  [ ] Honey", "[ ] Post")
    }

    @Test
    fun `several lines pasted make several lines, the words around them kept`() {
        open("[ ] Buy (now)", "[ ] Post")
        listManager.changeText(0, "Buy - [ ] milk\n- [x] eggs\n- [ ] tea\n  - [ ] mint(now)", 45)
        assertOrder("[ ] Buy milk", "[x] eggs", "[ ] tea", "  [ ] mint(now)", "[ ] Post")
        assertOneStep("[ ] Buy (now)", "[ ] Post")
    }

    @Test
    fun `plain lines pasted make a line each`() {
        open("[ ] ")
        listManager.changeText(0, "one\r\ntwo\n\nthree".replace("\r\n", "\n"), 14)
        assertOrder("[ ] one", "[ ] two", "[ ] three")
        assertEquals(FocusedItem(id(2), 5), listManager.focusRequest)
    }

    @Test
    fun `letters typed in one go are one step`() {
        open("[ ] ")
        listManager.changeText(0, "t")
        listManager.changeText(0, "te")
        listManager.changeText(0, "tea")
        assertOneStep("[ ] ")
    }

    @Test
    fun `twenty thousand lines are pasted and ticked`() {
        open("[ ] ")
        listManager.changeText(0, (1..20_000).joinToString("\n") { "line $it" })
        assertEquals(20_000, listManager.items.size)
        listManager.changeCheckedForAll(true)
        assertEquals(20_000, listManager.shown.second.size)
    }

    // Ticks.

    @Test
    fun `a ticked line goes last and comes back to its place, both ways of the setting`() {
        open("[ ] Oil", "[ ] Honey", "[ ] Post")
        listManager.changeChecked(0, true)
        assertOrder("[x] Oil", "[ ] Honey", "[ ] Post")
        assertEquals(listOf("[ ] Honey", "[ ] Post"), written(listManager.shown.first))
        assertEquals(listOf("[x] Oil"), written(listManager.shown.second))
        listManager.autoSortByCheckedEnabled = false
        assertEquals(listOf("[x] Oil", "[ ] Honey", "[ ] Post"), written(listManager.shown.first))
        assertEquals(emptyList<String>(), written(listManager.shown.second))
        listManager.autoSortByCheckedEnabled = true
        listManager.changeChecked(0, false)
        assertEquals(listOf("[ ] Oil", "[ ] Honey", "[ ] Post"), written(listManager.shown.first))
    }

    @Test
    fun `a line ticks what hangs under it, and is ticked by the last of them`() {
        open("[ ] Market", "  [ ] Honey", "  [ ] Oil", "[ ] Post")
        listManager.changeChecked(0, true)
        assertOrder("[x] Market", "  [x] Honey", "  [x] Oil", "[ ] Post")
        assertOneStep("[ ] Market", "  [ ] Honey", "  [ ] Oil", "[ ] Post")
        listManager.changeChecked(2, false)
        assertOrder("[ ] Market", "  [x] Honey", "  [ ] Oil", "[ ] Post")
        assertEquals("the whole group stays until its last line", 4, listManager.shown.first.size)
        listManager.changeChecked(2, true)
        assertOrder("[x] Market", "  [x] Honey", "  [x] Oil", "[ ] Post")
        assertEquals(3, listManager.shown.second.size)
    }

    @Test
    fun `tick all, untick all, delete ticked`() {
        open("[x] Market", "  [ ] Honey", "[x] Post")
        listManager.changeCheckedForAll(true)
        assertOrder("[x] Market", "  [x] Honey", "[x] Post")
        assertOneStep("[x] Market", "  [ ] Honey", "[x] Post")
        listManager.changeCheckedForAll(false)
        assertOrder("[ ] Market", "  [ ] Honey", "[ ] Post")
        open("[x] Market", "  [ ] Honey", "[x] Post")
        listManager.deleteCheckedItems()
        assertOrder("[ ] Honey")
        assertOneStep("[x] Market", "  [ ] Honey", "[x] Post")
    }

    // The swipe.

    @Test
    fun `a line hangs under the one above with its own, and comes back`() {
        open("[ ] Market", "[ ] Honey", "  [ ] Two jars", "[ ] Post")
        listManager.changeIsChild(1, true)
        assertOrder("[ ] Market", "  [ ] Honey", "  [ ] Two jars", "[ ] Post")
        assertOneStep("[ ] Market", "[ ] Honey", "  [ ] Two jars", "[ ] Post")
        listManager.changeIsChild(1, false)
        assertOrder("[ ] Market", "[ ] Honey", "  [ ] Two jars", "[ ] Post")
    }

    @Test
    fun `the first line shown never hangs, nor a ticked one`() {
        open("[x] Dates", "[ ] Honey", "[ ] Post")
        listManager.changeIsChild(1, true)
        listManager.changeIsChild(0, true)
        assertOrder("[x] Dates", "[ ] Honey", "[ ] Post")
        assertFalse(changeHistory.canUndo)
    }

    @Test
    fun `a line hangs under the one shown above it, past the ticked ones`() {
        open("[ ] Market", "[x] Dates", "[ ] Honey")
        listManager.changeIsChild(2, true)
        assertEquals(listOf("[ ] Market", "  [ ] Honey"), written(listManager.shown.first))
        assertEquals(listOf("[x] Dates"), written(listManager.shown.second))
    }

    // The handle.

    @Test
    fun `a line moves with what hangs under it, in one step`() {
        open("[ ] Post", "[ ] Market", "  [ ] Honey", "[ ] Bread")
        listManager.onDragStart(id(1))
        assertEquals("its children leave the page", 3, listManager.shown.first.size)
        assertTrue(listManager.canMove(0))
        assertFalse("not under Add a line", listManager.canMove(3))
        listManager.move(0)
        listManager.move(1)
        listManager.move(2)
        listManager.finishMove()
        assertOrder("[ ] Post", "[ ] Bread", "[ ] Market", "  [ ] Honey")
        assertOneStep("[ ] Post", "[ ] Market", "  [ ] Honey", "[ ] Bread")
    }

    @Test
    fun `a line put down among hung ones hangs, one put down first does not`() {
        open("[ ] Market", "  [ ] Honey", "  [ ] Oil", "[ ] Post")
        listManager.onDragEnd(id(3), 2)
        assertOrder("[ ] Market", "  [ ] Honey", "  [ ] Post", "  [ ] Oil")
        listManager.onDragEnd(id(1), 0)
        assertOrder("[ ] Honey", "[ ] Market", "  [ ] Post", "  [ ] Oil")
    }

    @Test
    fun `a line put down where it was, or undone on the move, changes nothing`() {
        open("[ ] Post", "[ ] Market")
        listManager.onDragStart(id(0))
        listManager.move(1)
        listManager.move(0)
        listManager.finishMove()
        assertFalse(changeHistory.canUndo)
        assertNull(listManager.getPositionTo(id(0), up = true))
        assertEquals(1, listManager.getPositionTo(id(0), up = false))
    }

    @Test
    fun `moved without the finger, a line passes a whole neighbour`() {
        open("[ ] Post", "[ ] Market", "  [ ] Honey", "[ ] Bread")
        assertEquals(2, listManager.getPositionTo(id(0), up = false))
        listManager.onDragEnd(id(0), 2)
        assertOrder("[ ] Market", "  [ ] Honey", "[ ] Post", "[ ] Bread")
        listManager.onDragEnd(id(2), listManager.getPositionTo(id(2), up = true)!!)
        assertOrder("[ ] Post", "[ ] Market", "  [ ] Honey", "[ ] Bread")
    }
}
