package io.github.sobakah.jewelcase.mobile.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaIdsTest {
    @Test
    fun streamsAndLibrarySongsApart() {
        val stream = MediaIds.stream("spotify:track:abc", "playlist:p1")
        assertEquals("stream:spotify:track:abc@playlist:p1", stream)
        assertEquals("spotify:track:abc", MediaIds.streamUri(stream))
        assertEquals("playlist:p1", MediaIds.origin(stream))
        // A stream isn't a library song, and the other way round.
        assertNull(MediaIds.parse(stream))
        assertNull(MediaIds.streamUri(MediaIds.track(7, "album:x")))
        assertEquals("spotify:track:abc", MediaIds.streamUri(MediaIds.stream("spotify:track:abc", null)))
        assertNull(MediaIds.origin(MediaIds.stream("spotify:track:abc", null)))
    }
}
