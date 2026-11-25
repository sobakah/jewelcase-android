package io.github.sobakah.jewelcase.mobile.library

import io.github.sobakah.jewelcase.mobile.library.db.PlaylistItemRow

/**
 * How a playlist's songs are listed (Jewelcase's playlist sorts): Spotify's order, by title,
 * artist, album, date added (oldest or newest first) or length. Chosen per playlist.
 */
enum class PlaylistSongSort(val key: String) {
    Custom("custom"),
    Title("title"),
    Artist("artist"),
    Album("album"),
    Added("added"),
    AddedReversed("added-reversed"),
    Duration("duration");

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: Custom
    }
}

/**
 * The kept sort choices (`id=key`) once [sort] is chosen for [playlistId]: the [default]'s sort
 * isn't kept, so that playlist follows the default from then on, also when it changes.
 */
fun withPlaylistSort(
    kept: Set<String>,
    playlistId: String,
    sort: PlaylistSongSort,
    default: PlaylistSongSort
): Set<String> {
    val others = kept.filterNot { it.substringBeforeLast('=') == playlistId }.toSet()
    return if (sort == default) others else others + "$playlistId=${sort.key}"
}

/** What a playlist's song sorts by: the file's tags where it plays from a file, else Spotify's. */
data class SongSortFields(
    val title: String,
    val artist: String?,
    val album: String?,
    val disc: Int?,
    val number: Int?,
    val position: Int,
    val added: Long?,
    val durationMs: Long
)

/**
 * [rows] in [sort]'s order (Jewelcase's `sort_entries`): an album's songs in album order; ties
 * in the playlist's order; songs without a date first when oldest first. Spotify's playlists
 * and the phone's alike.
 */
fun <T> sortedSongs(rows: List<T>, sort: PlaylistSongSort, fields: (T) -> SongSortFields): List<T> {
    val keyed = rows.map { it to fields(it) }
    fun title(f: SongSortFields) = f.title.lowercase()
    fun artist(f: SongSortFields) = f.artist.orEmpty().lowercase()
    fun album(f: SongSortFields) = f.album.orEmpty().lowercase()
    val place = compareBy<SongSortFields>({ it.disc ?: 1 }, { it.number ?: 0 })
    val byPosition = compareBy<SongSortFields> { it.position }
    val order: Comparator<SongSortFields> = when (sort) {
        PlaylistSongSort.Custom -> byPosition

        PlaylistSongSort.Title -> compareBy<SongSortFields> { title(it) }.then(byPosition)

        PlaylistSongSort.Artist -> compareBy<SongSortFields>({ artist(it) }, { album(it) }).then(place).then(byPosition)

        PlaylistSongSort.Album -> compareBy<SongSortFields> { album(it) }.then(place).then(byPosition)

        PlaylistSongSort.Added, PlaylistSongSort.AddedReversed ->
            compareBy<SongSortFields> { it.added ?: 0L }.then(byPosition)

        PlaylistSongSort.Duration -> compareBy<SongSortFields> { it.durationMs }.then(byPosition)
    }
    val sorted = keyed.sortedWith(compareBy(order) { it.second }).map { it.first }
    return if (sort == PlaylistSongSort.AddedReversed) sorted.reversed() else sorted
}

/** A Spotify playlist's songs in [sort]'s order ([sortedSongs]). */
fun sortedPlaylistSongs(rows: List<PlaylistItemRow>, sort: PlaylistSongSort): List<PlaylistItemRow> =
    sortedSongs(rows, sort) { r ->
        SongSortFields(
            title = r.trackTitle ?: r.title,
            artist = r.trackArtist ?: r.artists.firstOrNull(),
            album = r.trackAlbum ?: r.album,
            disc = r.trackDisc,
            number = r.trackNumber,
            position = r.position,
            added = r.addedAt,
            durationMs = r.trackDurationMs ?: r.durationMs
        )
    }

/**
 * Whether a song matches a playlist's search (Jewelcase's): every word of [query] in its
 * title, artists or album, the file's or Spotify's, case aside.
 */
fun matchesPlaylistSearch(row: PlaylistItemRow, query: String): Boolean = matchesWords(
    query,
    listOf(row.trackTitle, row.trackArtist, row.trackAlbum, row.title, row.album) + row.artists
)

/**
 * Whether every word of [query] is somewhere in [texts], case aside: the playlist's search and
 * the Library's (Albums by title and artist, Artists by name).
 */
fun matchesWords(query: String, texts: List<String?>): Boolean {
    val words = query.lowercase().split(' ', '\t').filter { it.isNotEmpty() }
    if (words.isEmpty()) return true
    val text = texts.filterNotNull().joinToString("\n").lowercase()
    return words.all { it in text }
}
