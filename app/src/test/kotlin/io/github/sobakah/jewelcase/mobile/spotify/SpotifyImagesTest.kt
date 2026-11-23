package io.github.sobakah.jewelcase.mobile.spotify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The full player's cover for Spotify songs: the 640 px copy of the stored 300 px image. */
class SpotifyImagesTest {
    @Test
    fun theLargeCopyOfASmallAlbumImage() {
        val hash = "4f2c7ba1c3a0b2d1e9f8a7b6c5d4e3f2a1b0c9d8"
        assertEquals(
            "https://i.scdn.co/image/ab67616d0000b273$hash",
            SpotifyImages.large("https://i.scdn.co/image/ab67616d00001e02$hash")
        )
        assertEquals(
            "https://i.scdn.co/image/ab67616d0000b273$hash",
            SpotifyImages.large("https://i.scdn.co/image/ab67616d00004851$hash")
        )
        // Already large, another kind of image, another host, nothing: no guess.
        assertNull(SpotifyImages.large("https://i.scdn.co/image/ab67616d0000b273$hash"))
        assertNull(SpotifyImages.large("https://i.scdn.co/image/ab6761610000e5eb$hash"))
        assertNull(SpotifyImages.large("http://10.0.2.2:8975/img/ab67616d00001e02$hash"))
        assertNull(SpotifyImages.large(null))
    }
}
