package io.github.sobakah.jewelcase.mobile.ui.components

import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    /** A cover page's list, 2400 px: its first 300 px behind the bar (content padding). */
    private val coverList = object : LazyListLayoutInfo {
        override val visibleItemsInfo: List<LazyListItemInfo> = emptyList()
        override val viewportStartOffset = -300
        override val viewportEndOffset = 2100
        override val totalItemsCount = 40
        override val beforeContentPadding = 300
    }

    @Test
    fun aRowDraggedUpScrollsTheListOnceNearTheBarNotOnlyBehindIt() {
        // Just below the bar's lower edge (offset 0 is where the padding ends): it scrolls up.
        assertTrue(edgeStep(top = 40f, size = 150, info = coverList, edge = 150f) < 0f)
        // In the middle it doesn't; near the lower end it scrolls down.
        assertEquals(0f, edgeStep(top = 900f, size = 150, info = coverList, edge = 150f))
        assertTrue(edgeStep(top = 1900f, size = 150, info = coverList, edge = 150f) > 0f)
    }
}
