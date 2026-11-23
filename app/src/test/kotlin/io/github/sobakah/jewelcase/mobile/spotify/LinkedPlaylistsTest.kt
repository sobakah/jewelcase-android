package io.github.sobakah.jewelcase.mobile.spotify

import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistItemEntity
import io.github.sobakah.jewelcase.mobile.library.db.PlaylistItemEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/** A linked playlist taking Spotify's newer version in (DESIGN.md §5.5, stage 2). */
class LinkedPlaylistsTest {
    private fun mine(id: Long, uri: String?, title: String = uri ?: "only-$id") = LocalPlaylistItemEntity(
        id = id, playlistId = 1, position = 0, trackId = id, spotifyUri = uri, title = title, artists = emptyList(),
        album = null, durationMs = 1, imageUrl = null, added = 1
    )

    private fun theirs(position: Int, uri: String) = PlaylistItemEntity(
        "s", position, uri, "Spotify $uri", listOf("A"), null, 2, null, null, null, false, true
    )

    private fun names(list: List<LocalPlaylistItemEntity>) = list.map { it.spotifyUri ?: it.title }

    @Test
    fun spotifysOrderWithSongsOnlyHereAfterTheSongTheyFollowed() {
        val here = listOf(
            mine(1, null, "first"),
            mine(2, "a"),
            mine(3, null, "after-a"),
            mine(4, "b"),
            mine(5, "a"),
            mine(6, null, "after-second-a"),
            mine(7, "gone"),
            mine(8, null, "after-gone")
        )
        // On Spotify: b moved to the front, "gone" removed, x added at the end.
        val spotify = listOf(theirs(0, "b"), theirs(1, "a"), theirs(2, "a"), theirs(3, "x"))
        val merged = LinkedPlaylists.merged(here, spotify, now = 9)
        assertEquals(
            listOf("first", "b", "a", "after-a", "a", "after-second-a", "x", "after-gone"),
            names(merged)
        )
        // The phone's own rows are kept (their files), a new song comes with Spotify's details.
        assertEquals(listOf(4L, 2L, 5L), merged.filter { it.spotifyUri in setOf("a", "b") }.map { it.trackId })
        assertEquals("Spotify x", merged.single { it.spotifyUri == "x" }.title)
    }
}
