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
    }

    suspend fun rename(id: Long, name: String) = dao.rename(id, name.trim(), clock())

    /** Gone here, and remembered as deleted so the desktop deletes it too (docs/SYNC.md). */
    suspend fun delete(id: Long) = dao.deleteRemembering(id, clock())

    /** The songs in this order (item ids); songs left out are removed. */
    suspend fun reorder(id: Long, itemIds: List<Long>) = dao.reorder(id, itemIds, clock())

    /** Its own cover ([name], a [PlaylistCovers] file), or the mosaic again (null). */
    suspend fun setCover(id: Long, name: String?) = dao.setCover(id, name)
}
