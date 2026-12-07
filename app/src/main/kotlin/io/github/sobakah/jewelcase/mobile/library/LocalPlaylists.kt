package io.github.sobakah.jewelcase.mobile.library

import io.github.sobakah.jewelcase.mobile.library.db.LibraryDao
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistDao
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistEntity
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistItemEntity
import io.github.sobakah.jewelcase.mobile.playback.QueueSong
import java.util.UUID

/**
 * Playlists kept on the phone (the owner's choice, 2026-11-23: local ones first; Spotify's stay
 * read-only): library files and Spotify songs mixed, as Jewelcase's local playlists. A Spotify
 * song plays from the file when it has a sure match or the user chose one, as in Spotify's.
 */
class LocalPlaylists(
    val dao: LocalPlaylistDao,
    private val library: LibraryDao,
    private val clock: () -> Long = System::currentTimeMillis
) {
    /** Told after an edit made here (a linked playlist's Spotify playlist follows, DESIGN.md §5.5). */
    var afterEdit: suspend (Long) -> Unit = {}

    suspend fun create(name: String, songs: List<QueueSong> = emptyList()): Long {
        val now = clock()
        val id = dao.insert(
            LocalPlaylistEntity(
                name = name.trim(),
                created = now,
                modified = now,
                syncId = UUID.randomUUID().toString()
            )
        )
        if (songs.isNotEmpty()) add(id, songs)
        return id
    }

    /** At the end, with what they are copied in. */
    suspend fun add(id: Long, songs: List<QueueSong>) {
        val now = clock()
        val tracks = library.tracksById(songs.filterIsInstance<QueueSong.Library>().map { it.trackId })
            .associateBy { it.id }
        val items = songs.mapNotNull { song ->
            when (song) {
                is QueueSong.Library -> tracks[song.trackId]?.let { t ->
                    LocalPlaylistItemEntity(
                        playlistId = id, position = 0, trackId = t.id, spotifyUri = null,
                        title = t.title ?: t.relativePath.substringAfterLast('/'),
                        artists = listOfNotNull(t.artist), album = t.album, durationMs = t.durationMs,
                        imageUrl = null, added = now, path = t.relativePath, isrc = t.isrc
                    )
                }

                is QueueSong.Stream -> LocalPlaylistItemEntity(
                    playlistId = id, position = 0, trackId = null, spotifyUri = song.uri, title = song.title,
                    artists = song.artists, album = song.album, durationMs = song.durationMs,
                    imageUrl = song.imageUrl, added = now
                )
            }
        }
        dao.append(id, items, now)
        afterEdit(id)
    }

    suspend fun rename(id: Long, name: String) {
        dao.rename(id, name.trim(), clock())
        afterEdit(id)
    }

    /** Gone here, and remembered as deleted so the desktop deletes it too (docs/SYNC.md). */
    suspend fun delete(id: Long) = dao.deleteRemembering(id, clock())

    /**
     * These songs taken out, every copy (what *Add to Playlist…* counts as holding them: a library
     * song by its file, a Spotify song by its URI). False when it had none of them.
     */
    suspend fun remove(id: Long, songs: List<QueueSong>): Boolean {
        val trackIds = songs.filterIsInstance<QueueSong.Library>().map { it.trackId }.toSet()
        val uris = songs.filterIsInstance<QueueSong.Stream>().map { it.uri }.toSet()
        val items = dao.itemsNow(id).sortedBy { it.position }
        val kept = items.filterNot { it.trackId in trackIds || it.spotifyUri in uris }
        if (kept.size == items.size) return false
        reorder(id, kept.map { it.id })
        return true
    }

    /** The songs in this order (item ids); songs left out are removed. */
    suspend fun reorder(id: Long, itemIds: List<Long>) {
        dao.reorder(id, itemIds, clock())
        afterEdit(id)
    }

    /**
     * A playlist file's songs as a new playlist (Jewelcase's import): each a library file by its
     * path (the one its location ends with), else by title, artist and length (within 3 s, when
     * only one fits); else a Spotify song by its URI (XSPF), else kept as unavailable, as the
     * file names it. Its id, and how many songs are in the library.
     */
    suspend fun import(name: String, entries: List<PlaylistFiles.Entry>): Pair<Long, Int> {
        val paths = library.trackPaths().associate { it.id to it.relativePath }
        val now = clock()
        val id = dao.insert(
            LocalPlaylistEntity(
                name = name.trim(),
                created = now,
                modified = now,
                syncId = UUID.randomUUID().toString()
            )
        )
        var matched = 0
        val items = entries.map { entry ->
            val byPath = entry.location?.let { PlaylistFiles.matchPath(it, paths) }
            val track = byPath?.let { library.tracksById(listOf(it)).firstOrNull() }
                ?: if (entry.title != null && entry.artist != null) {
                    library.tracksNamed(entry.title, entry.artist).filter { t ->
                        entry.durationMs == null || kotlin.math.abs(t.durationMs - entry.durationMs) <= SAME_LENGTH_MS
                    }.singleOrNull()
                } else {
                    null
                }
            if (track != null) {
                matched++
                LocalPlaylistItemEntity(
                    playlistId = id, position = 0, trackId = track.id, spotifyUri = entry.spotifyUri,
                    title = track.title ?: track.relativePath.substringAfterLast('/'),
                    artists = listOfNotNull(track.artist), album = track.album, durationMs = track.durationMs,
                    imageUrl = null, added = now, path = track.relativePath, isrc = track.isrc
                )
            } else {
                LocalPlaylistItemEntity(
                    playlistId = id, position = 0, trackId = null, spotifyUri = entry.spotifyUri,
                    title = entry.title ?: entry.location?.substringAfterLast('/').orEmpty(),
                    artists = listOfNotNull(entry.artist), album = entry.album, durationMs = entry.durationMs ?: 0,
                    imageUrl = null, added = now
                )
            }
        }
        dao.append(id, items, now)
        return id to matched
    }

    /** Its own cover ([name], a [PlaylistCovers] file), or the mosaic again (null). */
    suspend fun setCover(id: Long, name: String?) = dao.setCover(id, name)

    private companion object {
        const val SAME_LENGTH_MS = 3_000L
    }
}
