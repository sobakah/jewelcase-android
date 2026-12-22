package io.github.sobakah.jewelcase.mobile.playback

import org.junit.Assert.assertEquals
import org.junit.Test

/** The queue after a restart when some of its songs are gone. */
class KeptQueueTest {
    private fun at(index: Int, vararg entries: String?) =
        KeptQueue.of(entries.toList(), index, 90_000, shuffle = false, repeatMode = 0).let {
            Triple(it.items, it.items.getOrNull(it.index), it.positionMs)
        }

    @Test
    fun anEarlierSongGoneLeavesTheCurrentOne() {
        assertEquals(Triple(listOf("b", "c", "d"), "c", 90_000L), at(2, null, "b", "c", "d"))
        assertEquals(Triple(listOf("a", "c"), "c", 90_000L), at(2, "a", null, "c", null))
    }

    @Test
    fun theCurrentSongGoneStartsTheNextFromItsBeginning() {
        assertEquals(Triple(listOf("a", "c"), "c", 0L), at(1, "a", null, "c"))
        assertEquals(Triple(listOf("a", "b"), "b", 0L), at(2, "a", "b", null))
    }

    @Test
    fun nothingLeft() {
        assertEquals(Triple(emptyList<String>(), null, 0L), at(1, null, null))
    }
}
