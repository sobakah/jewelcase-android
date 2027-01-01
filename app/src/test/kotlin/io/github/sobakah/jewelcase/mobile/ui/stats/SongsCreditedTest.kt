package io.github.sobakah.jewelcase.mobile.ui.stats

import io.github.sobakah.jewelcase.mobile.library.db.PlayLogEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/** The songs that find a statistics artist's Spotify page: theirs only, as the statistics count them. */
class SongsCreditedTest {
    private fun play(uri: String?, vararg artists: String, artist: String? = artists.joinToString(", ")) =
        PlayLogEntity(
            played = 1, msPlayed = 30_000, durationMs = 180_000, trackId = null, spotifyUri = uri, title = "T",
            artist = artist, album = null, albumArtist = "IU", genre = null, imageUrl = null, artists = artists.toList()
        )

    @Test
    fun wholeNamesOnlyMostPlayedFirst() {
        val plays = listOf(
            play("spotify:track:julius", "Julius"),
            play("spotify:track:julius", "Julius"),
            play("spotify:track:julius", "Julius"),
            play("spotify:track:guest", "Someone", "IU"),
            play("spotify:track:own", "IU"),
            play("spotify:track:own", "iu"),
            play("spotify:track:album", artist = null),
            play("spotify:track:band", "Mumford & IU"),
            play(null, "IU"),
            play("spotify:local:a:b:c:1", "IU")
        )
        assertEquals(
            listOf("spotify:track:own", "spotify:track:guest", "spotify:track:album"),
            songsCreditedTo("IU", plays)
        )
    }
}
