package io.github.sobakah.jewelcase.mobile.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** The time after the player's seek bar (Jewelcase's `end_time`). */
class EndTimeTest {
    @Test
    fun theLengthOrWhatIsLeft() {
        assertEquals("3:41", endTime(23_000, 221_000, remaining = false))
        assertEquals("−3:18", endTime(23_000, 221_000, remaining = true))
        // Past the end (a length read short): nothing left, not a negative time.
        assertEquals("−0:00", endTime(230_000, 221_000, remaining = true))
    }
}
