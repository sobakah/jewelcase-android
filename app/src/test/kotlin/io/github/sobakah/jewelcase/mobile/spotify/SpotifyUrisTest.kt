package io.github.sobakah.jewelcase.mobile.spotify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpotifyUrisTest {
    private val id = "4uLU6hMCjMI75M1A2tKUQC"

    @Test
    fun urisPassThrough() {
        assertEquals("spotify:track:$id", SpotifyUris.parse(" spotify:track:$id "))
        assertEquals("spotify:playlist:$id", SpotifyUris.parse("spotify:playlist:$id"))
    }

    @Test
    fun linksBecomeUris() {
        assertEquals("spotify:track:$id", SpotifyUris.parse("https://open.spotify.com/track/$id?si=abc123"))
        assertEquals("spotify:album:$id", SpotifyUris.parse("https://open.spotify.com/intl-de/album/$id"))
    }

    @Test
    fun anythingElseIsNull() {
        assertNull(SpotifyUris.parse("hello"))
        assertNull(SpotifyUris.parse("spotify:track:short"))
        assertNull(SpotifyUris.parse("https://open.spotify.com/user/someone"))
        assertNull(SpotifyUris.parse("https://example.com/track/$id"))
    }

    @Test
    fun webPagesForOpenInSpotify() {
        assertEquals("https://open.spotify.com/track/$id", SpotifyUris.webUrl("spotify:track:$id"))
        assertEquals("https://open.spotify.com/playlist/$id", SpotifyUris.webUrl("spotify:playlist:$id"))
        assertNull(SpotifyUris.webUrl("spotify:local:Artist:Album:Title:200"))
    }
}
