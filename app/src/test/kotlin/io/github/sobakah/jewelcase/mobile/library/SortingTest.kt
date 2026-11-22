package io.github.sobakah.jewelcase.mobile.library

import org.junit.Assert.assertEquals
import org.junit.Test

/** Jewelcase's sort orders (`app/src/sorting.rs`). */
class SortingTest {
    private val albums = listOf(
        AlbumSortKey("bts", "map of the soul", 2020, added = 3),
        AlbumSortKey("ive", "i've ive", 2023, added = 1),
        AlbumSortKey("bts", "butter", 2021, added = 2),
        AlbumSortKey("aespa", "savage", null, added = 4)
    )

    private fun sorted(sort: AlbumSort) = albums.sortedAlbums(sort) { it }.map { it.title }

    @Test
    fun albums() {
        // By artist, then year, then title.
        assertEquals(listOf("savage", "map of the soul", "butter", "i've ive"), sorted(AlbumSort.Artist))
        assertEquals(listOf("butter", "i've ive", "map of the soul", "savage"), sorted(AlbumSort.Title))
        // Newest first, no year last.
        assertEquals(listOf("i've ive", "butter", "map of the soul", "savage"), sorted(AlbumSort.Year))
        assertEquals(listOf("savage", "map of the soul", "butter", "i've ive"), sorted(AlbumSort.Added))
    }

    @Test
    fun artistsAndSpotifysOrderForDateAdded() {
        val artists = listOf(ArtistSortKey("txt", 5), ArtistSortKey("ive", 9), ArtistSortKey("aespa", 5))
        assertEquals(listOf("aespa", "ive", "txt"), artists.sortedArtists(ArtistSort.Name) { it }.map { it.name })
        // Newest first; the same time goes by name.
        assertEquals(listOf("ive", "aespa", "txt"), artists.sortedArtists(ArtistSort.Added) { it }.map { it.name })
        // A Spotify shelf: minus the place in Spotify's list (the most recently saved first).
        val shelf = listOf("first", "second", "third").mapIndexed { i, name -> ArtistSortKey(name, -i.toLong()) }
        assertEquals(listOf("first", "second", "third"), shelf.sortedArtists(ArtistSort.Added) { it }.map { it.name })
    }
}
