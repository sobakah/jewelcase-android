package io.github.sobakah.jewelcase.mobile.ui.playlists

import io.github.sobakah.jewelcase.mobile.library.db.PlaylistItemRow
import io.github.sobakah.jewelcase.mobile.matching.Source
import org.junit.Assert.assertEquals
import org.junit.Test

class LikelySongsTest {
    private fun song(position: Int, id: String, source: Source) = PlaylistSong(
        PlaylistItemRow(
            position = position, uri = "spotify:track:$id", title = id, artists = listOf("A"), album = null,
            durationMs = 1_000, imageUrl = null, isLocal = false, isPlayable = true, decision = null,
            matchSure = null, trackId = null, trackTitle = null, trackArtist = null, trackAlbum = null,
            trackDurationMs = null, trackCoverKey = null, trackFormat = null, albumKey = null
        ),
        source
    )

    /** The sheet lists them by URI: the same song twice ended the app. */
    @Test
    fun aSongThePlaylistHasTwiceIsAskedAboutOnce() {
        val songs = listOf(
            song(0, "a", Source.Likely(1)),
            song(1, "b", Source.Spotify(pinned = false)),
            song(2, "c", Source.Likely(2)),
            song(3, "a", Source.Likely(1))
        )
        assertEquals(listOf(0, 2), likelySongs(songs).map { it.row.position })
    }
}
