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

/**
 * [rows] in [sort]'s order (Jewelcase's `sort_entries`): the file's tags where the song plays
 * from a file, else Spotify's; an album's songs in album order; ties in the playlist's order;
 * songs without a date first when oldest first.
 */
fun sortedPlaylistSongs(rows: List<PlaylistItemRow>, sort: PlaylistSongSort): List<PlaylistItemRow> {
    fun title(r: PlaylistItemRow) = (r.trackTitle ?: r.title).lowercase()
    fun artist(r: PlaylistItemRow) = (r.trackArtist ?: r.artists.firstOrNull()).orEmpty().lowercase()
    fun album(r: PlaylistItemRow) = (r.trackAlbum ?: r.album).orEmpty().lowercase()
    val place = compareBy<PlaylistItemRow>({ it.trackDisc ?: 1 }, { it.trackNumber ?: 0 })
    val byPosition = compareBy<PlaylistItemRow> { it.position }
    return when (sort) {
        PlaylistSongSort.Custom -> rows.sortedWith(byPosition)

        PlaylistSongSort.Title -> rows.sortedWith(compareBy<PlaylistItemRow> { title(it) }.then(byPosition))

        PlaylistSongSort.Artist -> rows.sortedWith(
            compareBy<PlaylistItemRow>({ artist(it) }, { album(it) }).then(place).then(byPosition)
        )

        PlaylistSongSort.Album -> rows.sortedWith(compareBy<PlaylistItemRow> { album(it) }.then(place).then(byPosition))

        PlaylistSongSort.Added -> rows.sortedWith(compareBy<PlaylistItemRow> { it.addedAt ?: 0L }.then(byPosition))

        PlaylistSongSort.AddedReversed ->
            rows.sortedWith(compareBy<PlaylistItemRow> { it.addedAt ?: 0L }.then(byPosition)).reversed()

        PlaylistSongSort.Duration ->
            rows.sortedWith(compareBy<PlaylistItemRow> { it.trackDurationMs ?: it.durationMs }.then(byPosition))
    }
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
