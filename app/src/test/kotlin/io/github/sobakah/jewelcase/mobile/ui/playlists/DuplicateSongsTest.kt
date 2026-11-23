package io.github.sobakah.jewelcase.mobile.ui.playlists

import io.github.sobakah.jewelcase.mobile.library.PlaylistSongSort
import io.github.sobakah.jewelcase.mobile.library.db.PlaylistItemRow
import io.github.sobakah.jewelcase.mobile.matching.Source
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import org.junit.Assert.assertEquals
import org.junit.Test

class DuplicateSongsTest {
    private fun row(uri: String, isLocal: Boolean = false, position: Int = 0) = PlaylistItemRow(
        position = position, uri = uri, title = "T $uri", artists = listOf("A"), album = "Al", durationMs = 1_000,
        imageUrl = "img", isLocal = isLocal, isPlayable = !isLocal, decision = null, matchSure = null,
        trackId = null, trackTitle = null, trackArtist = null, trackAlbum = null, trackDurationMs = null,
        trackCoverKey = null, trackFormat = null, albumKey = null
    )

    @Test
    fun spotifySongsStayThemselvesAndLocalFilesBecomeTheirLibraryFileOrGo() {
        val songs = listOf(
            // Played from the library, but copied as the Spotify song (its match decides later).
            PlaylistSong(row("spotify:track:a"), Source.Library(7, chosen = false)),
            PlaylistSong(row("spotify:track:b"), Source.Spotify(pinned = false)),
            PlaylistSong(row("spotify:local:x", isLocal = true), Source.Library(9, chosen = false)),
            PlaylistSong(row("spotify:local:y", isLocal = true), Source.Unavailable(false))
        )
        assertEquals(
            listOf(
                QueueSong.Stream("spotify:track:a", "T spotify:track:a", listOf("A"), "Al", 1_000, "img"),
                QueueSong.Stream("spotify:track:b", "T spotify:track:b", listOf("A"), "Al", 1_000, "img"),
                QueueSong.Library(9)
            ),
            duplicateSongs(songs)
        )
    }

    @Test
    fun arrangingShowsEverySongInSpotifysOrderWhateverTheSortAndFilter() {
        // Spotify's order: z, a, m; z alone plays from the library.
        val songs = listOf(
            PlaylistSong(row("spotify:track:z", position = 0), Source.Library(1, chosen = false)),
            PlaylistSong(row("spotify:track:a", position = 1), Source.Spotify(pinned = false)),
            PlaylistSong(row("spotify:track:m", position = 2), Source.Spotify(pinned = false))
        )
        fun shown(arranging: Boolean) =
            shownSongs(songs, arranging, libraryOnly = true, PlaylistSongSort.Title, search = "spotify:track:a")
                .map { it.row.position }
        assertEquals(emptyList<Int>(), shown(arranging = false))
        assertEquals(listOf(0, 1, 2), shown(arranging = true))
        assertEquals(
            listOf(1, 2, 0),
            shownSongs(songs, arranging = false, libraryOnly = false, PlaylistSongSort.Title, null).map {
                it.row.position
            }
        )
    }
}
