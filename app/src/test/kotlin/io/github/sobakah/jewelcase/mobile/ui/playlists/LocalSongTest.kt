package io.github.sobakah.jewelcase.mobile.ui.playlists

import io.github.sobakah.jewelcase.mobile.library.PlaylistSongSort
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

    /** The phone's playlists sort as Spotify's do: the file's tags, an album in its order, ties by place. */
    @Test
    fun sortedAsSpotifysPlaylists() {
        fun song(id: Long, title: String, album: String?, disc: Int?, number: Int?, added: Long, ms: Long) =
            LocalSong.of(
                LocalPlaylistSongRow(
                    id = id, position = id.toInt(), trackId = id, spotifyUri = null, title = "tag-less",
                    artists = listOf("A"), album = null, durationMs = 1, imageUrl = null, fileTitle = title,
                    fileArtist = "A", fileAlbum = album, fileDurationMs = ms, coverKey = null, matchTrackId = null,
                    matchSure = null, decision = null, decisionTrackId = null, fileDisc = disc, fileNumber = number,
                    added = added
                )
            )
        val songs = listOf(
            song(0, "c", "Y", 1, 2, added = 30, ms = 300),
            song(1, "a", "X", 1, 1, added = 10, ms = 100),
            song(2, "b", "Y", 1, 1, added = 20, ms = 200)
        )
        fun titles(sort: PlaylistSongSort) = sortedLocalSongs(songs, sort).map { it.title }
        assertEquals(listOf("c", "a", "b"), titles(PlaylistSongSort.Custom))
        assertEquals(listOf("a", "b", "c"), titles(PlaylistSongSort.Title))
        // Album Y in its order: track 1 (b) before track 2 (c).
        assertEquals(listOf("a", "b", "c"), titles(PlaylistSongSort.Album))
        assertEquals(
            listOf("c", "b", "a"),
            titles(PlaylistSongSort.AddedReversed)
        )
        assertEquals(
            listOf("a", "b", "c"),
            titles(PlaylistSongSort.Duration)
        )
    }

    /**
     * A sorted playlist's places aren't its own: moving a song there would save the sorted order
     * as the playlist's (the bug in the first build of sorting). Moves only in its own order.
     */
    @Test
    fun songsMoveOnlyInTheirOwnOrder() {
        assertEquals(1, moveTarget(PlaylistSongSort.Custom, 2, -1, lastIndex = 4))
        assertEquals(3, moveTarget(PlaylistSongSort.Custom, 2, 1, lastIndex = 4))
        assertEquals(null, moveTarget(PlaylistSongSort.Custom, 0, -1, lastIndex = 4))
        assertEquals(null, moveTarget(PlaylistSongSort.Custom, 4, 1, lastIndex = 4))
        assertEquals(null, moveTarget(PlaylistSongSort.Title, 2, -1, lastIndex = 4))
        assertEquals(null, moveTarget(PlaylistSongSort.AddedReversed, 2, 1, lastIndex = 4))
    }

    /** Removing keeps the playlist's own order, also while the page lists the songs sorted. */
    @Test
    fun removingKeepsTheOwnOrder() {
        fun song(id: Long, title: String) =
            LocalSong.of(row(trackId = id, fileThere = true).copy(id = id, fileTitle = title))
        val own = listOf(song(1, "c"), song(2, "a"), song(3, "b"))
        // Shown by title (a, b, c); song 3 removed: the rest stay as the playlist had them.
        assertEquals(listOf(2L, 3L, 1L), sortedLocalSongs(own, PlaylistSongSort.Title).map { it.row.id })
        assertEquals(listOf(1L, 2L), withoutSongs(own, setOf(3L)))
        assertEquals(listOf(2L), withoutSongs(own, setOf(1L, 3L)))
    }

    @Test
    fun aSongThePlaylistHasTwicePlaysFromThePlaceTapped() {
        val song = LocalSong.of(row(trackId = 5, fileThere = true))
        val gone = LocalSong.of(row(trackId = 6))
        val other = LocalSong.of(row(uri = "spotify:track:x"))
        val list = listOf(song, gone, other, song)
        assertEquals(listOf(0, null, 1, 2), list.indices.map(list::playPlace))
    }
}
