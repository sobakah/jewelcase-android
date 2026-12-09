package io.github.sobakah.jewelcase.mobile.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChoiceTest {
    /** Right after a song change the last song's choice is still there: it mustn't read the new song. */
    @Test
    fun aChoiceCountsOnlyForItsOwnSong() {
        val cantonese = Choice("track:1", "file:a.flac", "yue")
        assertEquals(cantonese, cantonese.forSong("track:1"))
        assertNull(cantonese.forSong("track:2"))
        assertNull(cantonese.forSong("track:1@playlist:x"))
        assertNull((null as Choice?).forSong("track:1"))
    }
}
