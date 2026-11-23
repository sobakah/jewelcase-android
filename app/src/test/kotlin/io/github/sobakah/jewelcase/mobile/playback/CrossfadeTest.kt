package io.github.sobakah.jewelcase.mobile.playback

import org.junit.Assert.assertEquals
import org.junit.Test

/** When library songs crossfade, and how loud each is meanwhile (Jewelcase's rules). */
class CrossfadeTest {
    private fun fade(
        seconds: Int = 6,
        currentMs: Long = 200_000,
        nextMs: Long = 200_000,
        sameSong: Boolean = false,
        albumInOrder: Boolean = false,
        withinAlbums: Boolean = false
    ) = Crossfade.fadeMs(seconds, currentMs, nextMs, sameSong, albumInOrder, withinAlbums)

    @Test
    fun whenSongsFade() {
        assertEquals(6_000L, fade())
        assertEquals(0L, fade(seconds = 0))
        assertEquals(12_000L, fade(seconds = 20))
        // Repeat One, an album in order (unless chosen), short songs: gapless.
        assertEquals(0L, fade(sameSong = true))
        assertEquals(0L, fade(albumInOrder = true))
        assertEquals(6_000L, fade(albumInOrder = true, withinAlbums = true))
        assertEquals(0L, fade(nextMs = 17_000))
        assertEquals(6_000L, fade(nextMs = 18_000))
        // A length not known yet isn't short.
        assertEquals(6_000L, fade(currentMs = 0))
    }

    @Test
    fun equalPower() {
        assertEquals(1f to 0f, Crossfade.levels(0f))
        val (out, inn) = Crossfade.levels(0.5f)
        assertEquals(1f, out * out + inn * inn, 1e-5f)
        assertEquals(out, inn, 1e-5f)
        assertEquals(0f, Crossfade.levels(1f).first, 1e-6f)
    }
}
