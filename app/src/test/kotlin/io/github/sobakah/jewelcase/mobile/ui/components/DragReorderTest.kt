package io.github.sobakah.jewelcase.mobile.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A drop as a move in the screen's list, also when that list changed during the drag. */
class DragReorderTest {
    private fun move(source: List<String>, moved: List<String>, key: String) =
        DragReorder.moveIn(source, moved, key) { it }

    @Test
    fun aDropMovesTheRowToAfterTheRowItWasDroppedAfter() {
        assertEquals(0 to 2, move(listOf("a", "b", "c", "d"), listOf("b", "c", "a", "d"), "a"))
        assertEquals(3 to 0, move(listOf("a", "b", "c", "d"), listOf("d", "a", "b", "c"), "d"))
        assertNull(move(listOf("a", "b"), listOf("a", "b"), "a"))
    }

    @Test
    fun theQueuesFirstSongEndingDuringTheDragDoesntShiftTheDrop() {
        // Dragged in [x, a, b, c, d]: d dropped after a. Meanwhile x played and left the list.
        val dragged = listOf("x", "a", "d", "b", "c")
        assertEquals(3 to 1, move(listOf("a", "b", "c", "d"), dragged, "d"))
    }
}
