package io.github.sobakah.jewelcase.mobile.spotify

import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistEntity
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistItemEntity
import io.github.sobakah.jewelcase.mobile.library.db.PlaylistItemEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyOutboxEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyPlaylistEntity

/**
 * Room's part for [SpotifyEdits] and [LinkedPlaylists], in memory. [onQueue] and [onDelete] run
 * inside those calls (a suspension where Room's would be: a test makes something happen then).
 */
class MemoryStore :
    EditStore,
    LinkStore {
    val playlists = mutableMapOf<String, SpotifyPlaylistEntity>()
    val items = mutableMapOf<String, List<PlaylistItemEntity>>()
    val outbox = mutableListOf<SpotifyOutboxEntity>()
    val local = mutableMapOf<Long, LocalPlaylistEntity>()
    val localSongs = mutableMapOf<Long, List<LocalPlaylistItemEntity>>()
    var onQueue: suspend () -> Unit = {}
    var onDelete: suspend () -> Unit = {}
    private var nextId = 1L
    private var nextItem = 1L

    // EditStore --------------------------------------------------------------------------------

    override suspend fun playlist(id: String) = playlists[id]
    override suspend fun items(playlistId: String) = items[playlistId].orEmpty().sortedBy { it.position }
    override suspend fun replaceItems(playlist: SpotifyPlaylistEntity, items: List<PlaylistItemEntity>) {
        playlists[playlist.id] = playlist
        this.items[playlist.id] = items
    }
    override suspend fun ops(playlistId: String) =
        synchronized(outbox) { outbox.filter { it.playlistId == playlistId } }
    override suspend fun queue(op: SpotifyOutboxEntity): Long {
        onQueue()
        return synchronized(outbox) { (nextId++).also { outbox += op.copy(id = it) } }
    }
    override suspend fun updateOp(id: Long, op: String) {
        synchronized(outbox) { outbox.replaceAll { if (it.id == id) it.copy(op = op) else it } }
    }
    override suspend fun deleteOps(ids: List<Long>) {
        onDelete()
        synchronized(outbox) { outbox.removeAll { it.id in ids } }
    }
    override suspend fun pending() = synchronized(outbox) { outbox.map { it.playlistId }.distinct() }

    // LinkStore --------------------------------------------------------------------------------

    /** A local playlist with [songs] (their ids given here). */
    fun addLocal(playlist: LocalPlaylistEntity, songs: List<LocalPlaylistItemEntity>) {
        local[playlist.id] = playlist
        localSongs[playlist.id] = songs.map { it.copy(id = nextItem++, playlistId = playlist.id) }
    }

    override suspend fun localPlaylist(id: Long) = local[id]
    override suspend fun localItems(id: Long) = localSongs[id].orEmpty()
    override suspend fun linked() = local.values.filter { it.spotifyId != null }
    override suspend fun setLink(id: Long, spotifyId: String?, snapshot: String?) {
        local[id] = local.getValue(id).copy(spotifyId = spotifyId, spotifySnapshot = snapshot)
    }
    override suspend fun setItemUri(itemId: Long, uri: String) {
        localSongs.replaceAll { _, songs -> songs.map { if (it.id == itemId) it.copy(spotifyUri = uri) else it } }
    }
    override suspend fun replaceSongs(id: Long, items: List<LocalPlaylistItemEntity>) {
        localSongs[id] = items.map { if (it.id == 0L) it.copy(id = nextItem++, playlistId = id) else it }
    }
    override suspend fun touch(id: Long, at: Long) {
        local[id] = local.getValue(id).copy(modified = at)
    }
    override suspend fun rename(id: Long, name: String, at: Long) {
        local[id] = local.getValue(id).copy(name = name, modified = at)
    }
    override suspend fun spotifyPlaylist(id: String) = playlists[id]
    override suspend fun spotifyItems(id: String) = items(id)
    override suspend fun replaceSpotifyItems(playlist: SpotifyPlaylistEntity, items: List<PlaylistItemEntity>) =
        replaceItems(playlist, items)
    override suspend fun pendingPlaylists() = pending()
    override suspend fun forgetRead(id: String) {
        playlists[id] = playlists.getValue(id).copy(readSnapshotId = null)
    }
}
