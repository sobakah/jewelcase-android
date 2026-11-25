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

    /** Jewelcase's `the_picker_keeps_playlists_with_the_songs_first`. */
    @Test
    fun thePickerKeepsPlaylistsWithTheSongsFirst() {
        val list = listOf(
            PickerKey(false, "b", 30),
            PickerKey(true, "z", 10),
            PickerKey(false, "A", 20),
            PickerKey(true, "c", 40)
        )
        fun sorted(sort: PickerSort) = list.sortedWith(pickerComparator(sort)).map { it.name }
        assertEquals(listOf("c", "z", "b", "A"), sorted(PickerSort.Changed))
        assertEquals(listOf("z", "c", "A", "b"), sorted(PickerSort.ChangedReversed))
        assertEquals(listOf("c", "z", "A", "b"), sorted(PickerSort.Name))
        assertEquals(listOf("z", "c", "b", "A"), sorted(PickerSort.NameReversed))
    }
}
