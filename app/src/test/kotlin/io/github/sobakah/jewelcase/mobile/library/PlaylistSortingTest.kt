package io.github.sobakah.jewelcase.mobile.library

import io.github.sobakah.jewelcase.mobile.library.db.PlaylistItemRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A playlist's sorts and search (Jewelcase's `sort_entries` and `search_text`). */
class PlaylistSortingTest {
    private fun row(
        position: Int,
        title: String,
        artist: String,
        album: String?,
        added: Long? = null,
        ms: Long = 1000,
        file: Triple<String, Int, Int>? = null
    ) = PlaylistItemRow(
        position = position, uri = "spotify:track:$position", title = title, artists = listOf(artist),
        album = album, durationMs = ms, imageUrl = null, isLocal = false, isPlayable = true, decision = null,
        matchSure = file?.let { true }, trackId = file?.let { position.toLong() }, trackTitle = file?.first,
        trackArtist = null, trackAlbum = null, trackDurationMs = null, trackCoverKey = null, trackFormat = null,
        albumKey = null, addedAt = added, trackDisc = file?.second, trackNumber = file?.third
    )

    private val rows = listOf(
        row(0, "Wildflower", "IU", "Love Poem", added = 300, ms = 200),
        row(1, "Blueming", "IU", "Love Poem", added = 100, ms = 300, file = Triple("blueming", 1, 3)),
        row(2, "Love Poem", "IU", "Love Poem", added = null, ms = 100, file = Triple("Love poem", 1, 1)),
        row(3, "Growl", "EXO", "XOXO", added = 200, ms = 250)
    )

    private fun order(sort: PlaylistSongSort) = sortedPlaylistSongs(rows, sort).map { it.position }

    @Test
    fun sortsAsOnTheDesktop() {
        assertEquals(listOf(0, 1, 2, 3), order(PlaylistSongSort.Custom))
        assertEquals(listOf(1, 3, 2, 0), order(PlaylistSongSort.Title))
        // An album's songs in album order (the files' numbers), songs without one first.
        assertEquals(listOf(3, 0, 2, 1), order(PlaylistSongSort.Artist))
        assertEquals(listOf(0, 2, 1, 3), order(PlaylistSongSort.Album))
        // No date first, oldest first; reversed, newest first.
        assertEquals(listOf(2, 1, 3, 0), order(PlaylistSongSort.Added))
        assertEquals(listOf(0, 3, 1, 2), order(PlaylistSongSort.AddedReversed))
        assertEquals(listOf(2, 0, 3, 1), order(PlaylistSongSort.Duration))
    }

    @Test
    fun searchFindsEveryWordInTitleArtistOrAlbum() {
        assertTrue(matchesPlaylistSearch(rows[0], "iu wild"))
        assertTrue(matchesPlaylistSearch(rows[3], "  xoxo "))
        assertFalse(matchesPlaylistSearch(rows[3], "exo poem"))
        assertTrue(matchesPlaylistSearch(rows[1], ""))
    }

    @Test
    fun theLibrarysSearchNeedsEveryWordSomewhere() {
        assertEquals(true, matchesWords("dawn north", listOf("Dawn Chorus", "Northern Lights")))
        assertEquals(false, matchesWords("dawn quiet", listOf("Dawn Chorus", "Northern Lights")))
        assertEquals(true, matchesWords("  ", listOf("anything")))
        assertEquals(true, matchesWords("ive", listOf(null, "I've IVE")))
    }

    @Test
    fun aChosenSortIsKeptUnlessItIsTheDefault() {
        val kept = setOf("a=title", "b=duration")
        // Another sort than the default's: kept, replacing the playlist's earlier one.
        assertEquals(
            setOf("a=artist", "b=duration"),
            withPlaylistSort(kept, "a", PlaylistSongSort.Artist, PlaylistSongSort.Custom)
        )
        // The default's: the playlist follows the default again.
        assertEquals(setOf("b=duration"), withPlaylistSort(kept, "a", PlaylistSongSort.Title, PlaylistSongSort.Title))
        // Spotify's order is kept when another default is set.
        assertEquals(
            setOf("a=title", "b=duration", "c=custom"),
            withPlaylistSort(kept, "c", PlaylistSongSort.Custom, PlaylistSongSort.Added)
        )
    }
}
