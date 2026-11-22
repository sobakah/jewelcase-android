package io.github.sobakah.jewelcase.mobile.library

/**
 * The sort orders of the album and artist grids (Jewelcase's `album-sort`, `artist-sort`,
 * `app/src/sorting.rs`). The library and its Spotify shelf are each sorted by the same rule, on
 * their own; for "date added" Spotify's order counts (the most recently saved or followed first).
 */
enum class AlbumSort(val key: String) {
    /** By artist, then year, then title. */
    Artist("artist"),
    Title("title"),

    /** Newest first. */
    Year("year"),

    /** Most recently added first. */
    Added("added")
    ;

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: Artist
    }
}

enum class ArtistSort(val key: String) {
    Name("name"),
    Added("added")
    ;

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: Name
    }
}

/** The Playlists tab: Spotify's order (as in the Spotify app) or by name. */
enum class PlaylistsSort(val key: String) {
    Spotify("spotify"),
    Name("name")
    ;

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: Spotify
    }
}

/** What an album sorts by; [added] larger is newer (a Spotify album's: minus its place). */
data class AlbumSortKey(val artist: String, val title: String, val year: Int?, val added: Long)

/** What an artist sorts by; [added] larger is newer. */
data class ArtistSortKey(val name: String, val added: Long)

private val byArtist = compareBy<AlbumSortKey>({ it.artist }, { it.year }, { it.title })

/** Jewelcase's `compare_albums`. */
fun albumComparator(sort: AlbumSort): Comparator<AlbumSortKey> = when (sort) {
    AlbumSort.Artist -> byArtist
    AlbumSort.Title -> compareBy<AlbumSortKey> { it.title }.then(byArtist)
    AlbumSort.Year -> compareByDescending<AlbumSortKey, Int?>(nullsFirst()) { it.year }.then(byArtist)
    AlbumSort.Added -> compareByDescending<AlbumSortKey> { it.added }.then(byArtist)
}

/** Jewelcase's `compare_artists`. */
fun artistComparator(sort: ArtistSort): Comparator<ArtistSortKey> = when (sort) {
    ArtistSort.Name -> compareBy { it.name }
    ArtistSort.Added -> compareByDescending<ArtistSortKey> { it.added }.thenBy { it.name }
}

fun <T> List<T>.sortedAlbums(sort: AlbumSort, key: (T) -> AlbumSortKey): List<T> =
    sortedWith(compareBy(albumComparator(sort), key))

fun <T> List<T>.sortedArtists(sort: ArtistSort, key: (T) -> ArtistSortKey): List<T> =
    sortedWith(compareBy(artistComparator(sort), key))
