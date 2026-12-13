package io.github.sobakah.jewelcase.mobile.ui.stats

import io.github.sobakah.jewelcase.mobile.library.db.PlayLogEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/** The songs that find a statistics artist's Spotify page: theirs only, as the statistics count them. */
class SongsCreditedTest {
    private fun play(uri: String?, artist: String?, albumArtist: String? = null) = PlayLogEntity(
        played = 1, msPlayed = 30_000, durationMs = 180_000, trackId = null, spotifyUri = uri, title = "T",
        artist = artist, album = null, albumArtist = albumArtist, genre = null, imageUrl = null
    )

    @Test
    fun wholeCreditedNamesOnlyMostPlayedFirst() {
        val plays = listOf(
            play("spotify:track:julius", "Julius"),
            play("spotify:track:julius", "Julius"),
            play("spotify:track:julius", "Julius"),
            play("spotify:track:feat", "Someone (feat. IU)"),
            play("spotify:track:own", "IU"),
            play("spotify:track:own", "iu"),
            play("spotify:track:album", null, albumArtist = "IU"),
            play(null, "IU"),
            play("spotify:local:a:b:c:1", "IU")
        )
        assertEquals(
            listOf("spotify:track:own", "spotify:track:feat", "spotify:track:album"),
            songsCreditedTo("IU", plays, emptyList())
        )
    }

    @Test
    fun aKnownBandStaysWhole() {
        val plays = listOf(play("spotify:track:band", "Mumford & Sons"), play("spotify:track:duo", "Mumford & IU"))
        assertEquals(listOf("spotify:track:duo"), songsCreditedTo("Mumford", plays, listOf("mumford & sons")))
    }
}
