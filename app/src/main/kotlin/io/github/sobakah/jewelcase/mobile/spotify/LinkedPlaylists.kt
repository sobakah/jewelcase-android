package io.github.sobakah.jewelcase.mobile.spotify

import android.util.Log
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistDao
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistEntity
import io.github.sobakah.jewelcase.mobile.library.db.LocalPlaylistItemEntity
import io.github.sobakah.jewelcase.mobile.library.db.PlaylistItemEntity
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyDao
import io.github.sobakah.jewelcase.mobile.library.db.SpotifyPlaylistEntity
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What [LinkedPlaylists] reads and writes (Room in the app, memory in the tests). */
interface LinkStore {
    suspend fun localPlaylist(id: Long): LocalPlaylistEntity?
    suspend fun localItems(id: Long): List<LocalPlaylistItemEntity>
    suspend fun linked(): List<LocalPlaylistEntity>
    suspend fun setLink(id: Long, spotifyId: String?, snapshot: String?)
    suspend fun setItemUri(itemId: Long, uri: String)
    suspend fun replaceSongs(id: Long, items: List<LocalPlaylistItemEntity>)
    suspend fun touch(id: Long, at: Long)
    suspend fun rename(id: Long, name: String, at: Long)
    suspend fun spotifyPlaylist(id: String): SpotifyPlaylistEntity?
    suspend fun spotifyItems(id: String): List<PlaylistItemEntity>
    suspend fun replaceSpotifyItems(playlist: SpotifyPlaylistEntity, items: List<PlaylistItemEntity>)
    suspend fun pendingPlaylists(): List<String>

    /** Spotify playlist [id]'s songs read again at the next sync. */
    suspend fun forgetRead(id: String)
}

class RoomLinkStore(private val local: LocalPlaylistDao, private val spotify: SpotifyDao) : LinkStore {
    override suspend fun localPlaylist(id: Long) = local.playlistNow(id)
    override suspend fun localItems(id: Long) = local.itemsNow(id)
    override suspend fun linked() = local.linked()
    override suspend fun setLink(id: Long, spotifyId: String?, snapshot: String?) =
        local.setLink(id, spotifyId, snapshot)
    override suspend fun setItemUri(itemId: Long, uri: String) = local.setItemUri(itemId, uri)
    override suspend fun replaceSongs(id: Long, items: List<LocalPlaylistItemEntity>) = local.replaceSongs(id, items)
    override suspend fun touch(id: Long, at: Long) = local.touch(id, at)
    override suspend fun rename(id: Long, name: String, at: Long) = local.rename(id, name, at)
    override suspend fun spotifyPlaylist(id: String) = spotify.playlistNow(id)
    override suspend fun spotifyItems(id: String) = spotify.itemsNow(id)
    override suspend fun replaceSpotifyItems(playlist: SpotifyPlaylistEntity, items: List<PlaylistItemEntity>) =
        spotify.replaceItems(playlist, items)
    override suspend fun pendingPlaylists() = spotify.pendingPlaylists()
    override suspend fun forgetRead(id: String) = spotify.forgetRead(id)
}

/**
 * Local playlists linked with a Spotify playlist (DESIGN.md §5.5, stage 2; Jewelcase's published
 * playlists): *Create on Spotify…* makes the Spotify playlist from a local one, which stays the
 * playlist shown; its songs with a Spotify URI are the Spotify playlist's, in order, the others
 * are only on the phone. An edit here makes Spotify follow ([SpotifyEdits.follow]); a newer
 * version from Spotify (its snapshot changed) is taken in, songs only on the phone kept after the
 * song they followed (Jewelcase's `set_spotify_items`).
 */
class LinkedPlaylists(
    private val store: LinkStore,
    private val api: SpotifyApi,
    private val edits: SpotifyEdits,
    private val versions: SpotifyVersions,
    /** The account's id and name. */
    private val user: suspend () -> Pair<String, String>?,
    private val clock: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = { Log.i(TAG, it) }
) {
    /** A song of the playlist and its Spotify version. */
    data class Found(val itemId: Long, val item: PlaylistItemEntity)

    /** What *Create on Spotify…* would put there: found surely, likely (to tick), and how many aren't on Spotify. */
    data class Plan(val sure: List<Found>, val likely: List<Found>, val missing: Int, val total: Int)

    /** Edits here and Spotify's versions taken in, one at a time (one mustn't undo the other). */
    private val linking = Mutex()

    /** Each song's Spotify version (its own URI, else found). Throws [IOException]. */
    suspend fun plan(localId: Long): Plan {
        val items = store.localItems(localId)
        val sure = mutableListOf<Found>()
        val likely = mutableListOf<Found>()
        var missing = 0
        for (item in items) {
            val uri = item.spotifyUri
            when {
                uri != null -> sure += Found(item.id, item.asSpotify(uri))

                item.trackId != null -> when (val version = versions.find(item.trackId)) {
                    null -> missing++
                    else -> (if (version.sure) sure else likely) += Found(item.id, version.item)
                }

                else -> missing++
            }
        }
        return Plan(sure, likely, missing, items.size)
    }

    /**
     * Creates the Spotify playlist and links the local playlist with it; [plan]'s sure songs and
     * the likely ones [chosen] (item ids), in the playlist's order, go there through the outbox
     * (they wait when offline, as any change). Throws [IOException].
     */
    suspend fun publish(localId: Long, plan: Plan, chosen: Set<Long>): String = withContext(Dispatchers.IO) {
        val playlist = store.localPlaylist(localId) ?: throw IOException("the playlist is gone")
        val (userId, userName) = user() ?: throw SpotifyException.LoggedOut()
        val found = (plan.sure + plan.likely.filter { it.itemId in chosen }).associateBy { it.itemId }
        val order = store.localItems(localId).mapNotNull { found[it.id] }
        val (id, created) = api.createPlaylist(playlist.name)
        // It exists on Spotify now: linked, also when the page was left meanwhile.
        withContext(NonCancellable) {
            linking.withLock {
                order.forEach { store.setItemUri(it.itemId, it.item.uri) }
                store.replaceSpotifyItems(
                    SpotifyPlaylistEntity(
                        id = id, name = playlist.name, ownerName = userName, owned = true, collaborative = false,
                        snapshotId = created, readSnapshotId = created, total = 0, imageUrl = null,
                        itemsHidden = false, position = 0, ownerId = userId
                    ),
                    emptyList()
                )
                store.setLink(localId, id, created)
                edits.follow(id, order.map { it.item })
            }
        }
        log("created ${playlist.name} on Spotify: ${order.size} of ${plan.total} songs to go there")
        id
    }

    /** Linked no more (*Stop Syncing With Spotify*): both stay, apart. */
    suspend fun unlink(localId: Long) = store.setLink(localId, null, null)

    /**
     * After an edit here: Spotify follows (its name, and its songs: library songs added since are
     * looked for first, surely found ones going along; the rest stay only on the phone). While
     * the playlist's changes go out, it waits for them, so Spotify's version read back doesn't
     * undo this edit.
     */
    suspend fun localChanged(localId: Long) = linking.withLock {
        val playlist = store.localPlaylist(localId) ?: return@withLock
        val spotifyId = playlist.spotifyId ?: return@withLock
        if (store.spotifyPlaylist(spotifyId) == null) return@withLock
        for (item in store.localItems(localId)) {
            if (item.spotifyUri != null || item.trackId == null) continue
            val version = try {
                versions.find(item.trackId)
            } catch (e: IOException) {
                log("not looked for on Spotify now: $e")
                break
            }
            if (version?.sure == true) store.setItemUri(item.id, version.item.uri)
        }
        while (true) {
            val mirror = store.spotifyPlaylist(spotifyId) ?: return@withLock
            if (playlist.name != mirror.name && mirror.ownerId != null &&
                edits.rename(spotifyId, playlist.name) == SpotifyEdits.Edit.Busy
            ) {
                edits.sending.first { it != spotifyId }
                continue
            }
            val target = store.localItems(localId).mapNotNull { item -> item.spotifyUri?.let { item.asSpotify(it) } }
            if (edits.follow(spotifyId, target) != SpotifyEdits.Edit.Busy) break
            edits.sending.first { it != spotifyId }
        }
    }

    /**
     * Linked playlists whose Spotify playlist has a newer snapshot take it in (no changes
     * waiting). A link from the desktop (no snapshot followed yet) waits for its songs read
     * again: the ones stored may be older than the desktop's version.
     */
    suspend fun refresh() = linking.withLock {
        val pending = store.pendingPlaylists().toSet()
        for (playlist in store.linked()) {
            val spotifyId = playlist.spotifyId ?: continue
            if (spotifyId in pending) continue
            val mirror = store.spotifyPlaylist(spotifyId) ?: continue
            if (playlist.spotifySnapshot == null) {
                store.forgetRead(spotifyId)
                store.setLink(playlist.id, spotifyId, AWAITING_READ)
                continue
            }
            val snapshot = mirror.readSnapshotId ?: continue
            if (snapshot == playlist.spotifySnapshot) continue
            take(playlist, mirror, store.spotifyItems(spotifyId))
            store.setLink(playlist.id, spotifyId, snapshot)
        }
    }

    private suspend fun take(
        playlist: LocalPlaylistEntity,
        mirror: SpotifyPlaylistEntity,
        theirs: List<PlaylistItemEntity>
    ) {
        val mine = store.localItems(playlist.id)
        val songs = merged(mine, theirs, clock())
        if (songs.map { it.spotifyUri to it.trackId } != mine.map { it.spotifyUri to it.trackId }) {
            store.replaceSongs(playlist.id, songs)
            store.touch(playlist.id, clock())
            log("${playlist.name}: Spotify's newer version taken")
        }
        if (mirror.name != playlist.name) store.rename(playlist.id, mirror.name, clock())
    }

    private fun LocalPlaylistItemEntity.asSpotify(uri: String) = PlaylistItemEntity(
        playlistId = "", position = 0, uri = uri, title = title, artists = artists, album = album,
        durationMs = durationMs, isrc = isrc, imageUrl = imageUrl, addedAt = null, isLocal = false, isPlayable = true
    )

    companion object {
        private const val TAG = "JcLinked"

        /** A link's snapshot while its Spotify playlist waits to be read again (see [refresh]). */
        const val AWAITING_READ = ""

        /**
         * Spotify's songs [theirs] in its order, each this playlist's own row where it has one
         * (by URI and which copy), songs only here ([mine] without a URI) after the song they
         * followed: before any, at the start; their song gone, at the end.
         */
        fun merged(
            mine: List<LocalPlaylistItemEntity>,
            theirs: List<PlaylistItemEntity>,
            now: Long
        ): List<LocalPlaylistItemEntity> {
            val after = linkedMapOf<Pair<String, Int>?, MutableList<LocalPlaylistItemEntity>>()
            val own = mutableMapOf<Pair<String, Int>, LocalPlaylistItemEntity>()
            val seen = mutableMapOf<String, Int>()
            var previous: Pair<String, Int>? = null
            for (item in mine) {
                val uri = item.spotifyUri
                if (uri == null) {
                    after.getOrPut(previous) { mutableListOf() } += item
                } else {
                    val copy = uri to (seen[uri] ?: 0).also { seen[uri] = it + 1 }
                    own[copy] = item
                    previous = copy
                }
            }
            val result = after.remove(null).orEmpty().toMutableList()
            val counted = mutableMapOf<String, Int>()
            for (song in theirs.sortedBy { it.position }) {
                val copy = song.uri to (counted[song.uri] ?: 0).also { counted[song.uri] = it + 1 }
                result += own[copy] ?: LocalPlaylistItemEntity(
                    playlistId = 0, position = 0, trackId = null, spotifyUri = song.uri, title = song.title,
                    artists = song.artists, album = song.album, durationMs = song.durationMs,
                    imageUrl = song.imageUrl, added = now
                )
                result += after.remove(copy).orEmpty()
            }
            after.values.forEach { result += it }
            return result
        }
    }
}
