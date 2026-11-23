package io.github.sobakah.jewelcase.mobile.ui.playlists

import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistSongRow
import io.github.sobakah.jewelcase.mobile.library.db.MatchDecisionEntity
import io.github.sobakah.jewelcase.mobile.matching.Source
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import org.junit.Assert.assertEquals
import org.junit.Test

/** Where a local playlist's song plays from: the file, else Spotify as its match and the user's choice say. */
class LocalSongTest {
    private fun row(
        trackId: Long? = null,
        uri: String? = null,
        fileThere: Boolean = false,
        match: Long? = null,
        sure: Boolean? = null,
        decision: String? = null,
        decisionTrack: Long? = null
    ) = LocalPlaylistSongRow(
        id = 1, position = 0, trackId = trackId, spotifyUri = uri, title = "T", artists = listOf("A"), album = null,
        durationMs = 1000, imageUrl = null, fileTitle = if (fileThere) "T" else null, fileArtist = null,
        fileAlbum = null, fileDurationMs = if (fileThere) 1000 else null, coverKey = null, matchTrackId = match,
        matchSure = sure, decision = decision, decisionTrackId = decisionTrack
    )

    @Test
    fun theFileElseTheMatchElseSpotify() {
        assertEquals(Source.Library(5, chosen = false), LocalSong.of(row(trackId = 5, fileThere = true)).source)
        // The file gone: nothing to play.
        assertEquals(Source.Unavailable(false), LocalSong.of(row(trackId = 5)).source)
        val uri = "spotify:track:x"
        assertEquals(Source.Spotify(false), LocalSong.of(row(uri = uri)).source)
        assertEquals(Source.Library(7, chosen = false), LocalSong.of(row(uri = uri, match = 7, sure = true)).source)
        assertEquals(Source.Likely(7), LocalSong.of(row(uri = uri, match = 7, sure = false)).source)
        assertEquals(
            Source.Library(8, chosen = true),
            LocalSong.of(
                row(uri = uri, match = 7, sure = true, decision = MatchDecisionEntity.LIBRARY, decisionTrack = 8)
            )
                .source
        )
        assertEquals(
            Source.Spotify(true),
            LocalSong.of(row(uri = uri, match = 7, sure = true, decision = MatchDecisionEntity.SPOTIFY)).source
        )
        // A likely match streams until the user answers.
        assertEquals(
            QueueSong.Stream(uri, "T", listOf("A"), null, 1000, null),
            LocalSong.of(row(uri = uri, match = 7, sure = false)).queueSong
        )
    }
}
