package io.github.sobakah.jewelcase.mobile.spotify

import io.github.sobakah.jewelcase.mobile.library.db.PlaylistItemEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyDao
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyPlaylistEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyPlaylistEntity.Companion.LIKED_SONGS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where the sync keeps what it read (Room in the app, a fake in the tests). */
interface SpotifyStore {
    suspend fun playlists(): List<SpotifyPlaylistEntity>

    suspend fun savePlaylists(playlists: List<SpotifyPlaylistEntity>)

    suspend fun deletePlaylists(ids: List<String>)

    suspend fun replaceItems(playlist: SpotifyPlaylistEntity, items: List<PlaylistItemEntity>)

    /** Playlists with changes waiting to be sent (SpotifyEdits): not read again meanwhile. */
    suspend fun pendingChanges(): Set<String> = emptySet()
}

class RoomSpotifyStore(private val dao: SpotifyDao) : SpotifyStore {
    override suspend fun playlists() = dao.playlists()

    override suspend fun savePlaylists(playlists: List<SpotifyPlaylistEntity>) = dao.upsertPlaylists(playlists)

    override suspend fun deletePlaylists(ids: List<String>) = dao.deletePlaylists(ids)

    override suspend fun replaceItems(playlist: SpotifyPlaylistEntity, items: List<PlaylistItemEntity>) =
        dao.replaceItems(playlist, items)

    override suspend fun pendingChanges() = dao.pendingPlaylists().toSet()
}

/**
 * Reads the account's playlists and Liked Songs (DESIGN.md §5.3) with as few requests as
 * possible: the list of playlists (one page per 50), then the songs only of playlists whose
 * `snapshot_id` changed, and Liked Songs only when its first page (the newest songs and the
 * total) differs. Others' playlists answer 403 in Development Mode: asked once per snapshot,
 * then shown as hidden. A rate limit, a lost login or the network ends the sync; what was
 * read so far stays.
 */
class SpotifySync(
    private val api: SpotifyApi,
    private val store: SpotifyStore,
    private val clock: () -> Long = System::currentTimeMillis
) {
    /** Playlists just removed from Spotify (until when): its list may still name them for a while. */
    private val removed = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun removedJustNow(id: String) {
        removed[id] = clock() + REMOVED_GRACE_MS
    }

    data class Result(val playlists: Int, val read: Int, val hidden: Int, val likedRead: Boolean)

    suspend fun sync(userId: String?): Result = withContext(Dispatchers.IO) {
        val known = store.playlists().associateBy { it.id }
        val pending = store.pendingChanges()
        var listedCount = 0
        var read = 0
        // Spotify blocks a kind of request: a wait on the playlists (the list or one playlist's
        // songs) still reads Liked Songs, another kind, and is passed on after it (Jewelcase's
        // d358022); skipping them left Liked Songs unread as long as the block lasted.
        val waited = try {
            val listed = api.playlists().distinctBy { it.id }
                .filter { (removed[it.id] ?: 0) < clock() }
                .mapIndexed { position, p ->
                    val before = known[p.id]
                    // Changes wait to be sent: the stored playlist (its name, songs and snapshot) stays,
                    // or reading it would undo them (Jewelcase's rule).
                    if (before != null && p.id in pending) return@mapIndexed before.copy(position = position)
                    SpotifyPlaylistEntity(
                        id = p.id,
                        name = p.name,
                        ownerName = p.ownerName,
                        owned = p.collaborative || (userId != null && p.ownerId == userId),
                        collaborative = p.collaborative,
                        snapshotId = p.snapshotId,
                        readSnapshotId = before?.readSnapshotId,
                        total = p.total ?: before?.total ?: 0,
                        imageUrl = p.imageUrl,
                        itemsHidden = before?.itemsHidden ?: false,
                        position = position,
                        ownerId = p.ownerId
                    )
                }
            // Not listed: gone (but one with changes waiting, which may be too new for the list).
            val gone = known.keys - listed.map { it.id }.toSet() - LIKED_SONGS - pending
            if (gone.isNotEmpty()) store.deletePlaylists(gone.toList())
            store.savePlaylists(listed)
            listedCount = listed.size

            for (playlist in listed.filter { it.readSnapshotId != it.snapshotId }) {
                val entries = try {
                    api.playlistItems(playlist.id)
                } catch (e: SpotifyException.Status) {
                    when (e.status) {
                        403 -> {
                            store.replaceItems(
                                playlist.copy(readSnapshotId = playlist.snapshotId, itemsHidden = true),
                                emptyList()
                            )
                            continue
                        }

                        // Gone since it was listed: the next sync drops it.
                        404 -> continue

                        else -> throw e
                    }
                }
                if (changedHere(playlist.id, known[playlist.id])) continue
                val items = entries.toItems(playlist.id)
                store.replaceItems(
                    playlist.copy(readSnapshotId = playlist.snapshotId, itemsHidden = false, total = entries.size),
                    items
                )
                read++
            }
            null
        } catch (e: SpotifyException.RateLimited) {
            e
        }

        // Songs liked here and not sent yet stay, as in the playlists.
        val likedRead = LIKED_SONGS !in pending && readLiked(known[LIKED_SONGS])
        waited?.let { throw it }
        Result(listedCount, read, hidden = store.playlists().count { it.itemsHidden }, likedRead = likedRead)
    }

    /** Liked Songs: the first page, and the rest only if that changed; whether it had. */
    private suspend fun readLiked(before: SpotifyPlaylistEntity?): Boolean {
        val first = api.likedFirstPage()
        val snapshot = likedSnapshot(first)
        val liked = SpotifyPlaylistEntity(
            id = LIKED_SONGS,
            name = "",
            ownerName = null,
            owned = true,
            collaborative = false,
            snapshotId = snapshot,
            readSnapshotId = before?.readSnapshotId,
            total = first.total,
            imageUrl = null,
            itemsHidden = false,
            position = -1
        )
        if (liked.readSnapshotId == snapshot) {
            if (!changedHere(LIKED_SONGS, before)) store.savePlaylists(listOf(liked))
            return false
        }
        val entries = first.items + api.likedRest(first)
        if (changedHere(LIKED_SONGS, before)) return false
        store.replaceItems(liked.copy(readSnapshotId = snapshot), entries.toItems(LIKED_SONGS))
        return true
    }

    /**
     * Whether playlist [id] was changed here while it was being read ([before]: as it was then).
     * That wins: a change waiting is followed by a read-back, one sent already had its own.
     */
    private suspend fun changedHere(id: String, before: SpotifyPlaylistEntity?) = id in store.pendingChanges() ||
        store.playlists().firstOrNull { it.id == id }?.readSnapshotId != before?.readSnapshotId

    companion object {
        const val REMOVED_GRACE_MS = 10 * 60 * 1000L

        /** Liked Songs have no snapshot of Spotify's: their number and the newest song tell. */
        fun likedSnapshot(first: Page<PlaylistEntry>): String = listOf(
            first.total.toString(),
            first.items.firstOrNull()?.addedAt?.toString().orEmpty(),
            first.items.firstOrNull()?.song?.uri.orEmpty()
        ).joinToString(":")

        /** Spotify's rows as stored: songs only (other kinds leave gaps in the positions). */
        fun List<PlaylistEntry>.toItems(playlistId: String) = mapNotNull { entry ->
            val song = entry.song ?: return@mapNotNull null
            PlaylistItemEntity(
                playlistId = playlistId,
                position = entry.position,
                uri = song.uri,
                title = song.title,
                artists = song.artists,
                album = song.album,
                durationMs = song.durationMs,
                isrc = song.isrc,
                imageUrl = song.imageUrl,
                addedAt = entry.addedAt,
                isLocal = song.isLocal,
                isPlayable = song.isPlayable
            )
        }
    }
}
