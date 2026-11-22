package io.github.sobakah.jewelcase.mobile.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayGainTest {
    @Test
    fun theModesPickTrackOrAlbumGainPlusThePreamp() {
        assertNull(ReplayGain.gainDb(ReplayGainMode.Off, true, -7.0, -8.0))
        assertEquals(-3.0, ReplayGain.gainDb(ReplayGainMode.Track, true, -7.0, -8.0)!!, 1e-9)
        assertEquals(-4.0, ReplayGain.gainDb(ReplayGainMode.Album, false, -7.0, -8.0)!!, 1e-9)
        assertEquals(-4.0, ReplayGain.gainDb(ReplayGainMode.Auto, true, -7.0, -8.0)!!, 1e-9)
        assertEquals(-3.0, ReplayGain.gainDb(ReplayGainMode.Auto, false, -7.0, -8.0)!!, 1e-9)
        // The other gain when one is missing; nothing when neither is there.
        assertEquals(-3.0, ReplayGain.gainDb(ReplayGainMode.Album, true, -7.0, null)!!, 1e-9)
        assertNull(ReplayGain.gainDb(ReplayGainMode.Track, false, null, null))
    }

    @Test
    fun volumesAttenuateOnly() {
        assertEquals(1f, ReplayGain.volume(null))
        assertEquals(0.5f, ReplayGain.volume(-6.0206), 1e-4f)
        assertEquals(1f, ReplayGain.volume(3.5))
    }

    @Test
    fun albumInOrderMeansOneAlbumUnshuffled() {
        val a = MediaIds.album("k")
        assertTrue(MediaIds.albumInOrder(listOf(a, a), shuffled = false))
        assertFalse(MediaIds.albumInOrder(listOf(a, a), shuffled = true))
        assertFalse(MediaIds.albumInOrder(listOf(a, MediaIds.album("other")), shuffled = false))
        assertFalse(MediaIds.albumInOrder(listOf("songs", "songs"), shuffled = false))
        assertFalse(MediaIds.albumInOrder(emptyList(), shuffled = false))
    }

    @Test
    fun mediaIdsCarryTheOrigin() {
        assertEquals(MediaIds.Parsed(12, "album:a@b"), MediaIds.parse(MediaIds.track(12, "album:a@b")))
        assertEquals(MediaIds.Parsed(3, null), MediaIds.parse(MediaIds.track(3, null)))
        assertNull(MediaIds.parse("spotify:track:x"))
    }
}
